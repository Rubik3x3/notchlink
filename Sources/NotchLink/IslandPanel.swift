// Fixed-size transparent window at the top center of the screen, above the menu bar, where the island is drawn.
// It never resizes (that made the animation jump); instead it lets clicks through when the mouse is outside the
// island, and decides whether the mouse is "over" it to open it.
// Created by AppDelegate; IslandView reports the island's current size through `islandSize`.
import AppKit
import SwiftUI

/// Notch size and screen. Macs without a notch get a drawn one, the height of the menu bar. No camera covers its middle,
/// so it also shows the phone's battery and the progress of transfers there (see IslandView.middle).
struct NotchGeometry: Equatable {
    var screen: NSScreen?
    var width: CGFloat
    var height: CGFloat
    /// The notch is drawn by us, not part of the screen.
    var drawn = false

    @MainActor static func current() -> NotchGeometry {
        let screen = NSScreen.screens.first { $0.safeAreaInsets.top > 0 } ?? NSScreen.screens.first  // the one with the menu bar
        if let screen, screen.safeAreaInsets.top > 0,
           let left = screen.auxiliaryTopLeftArea, let right = screen.auxiliaryTopRightArea {
            return NotchGeometry(screen: screen, width: screen.frame.width - left.width - right.width,
                                 height: screen.safeAreaInsets.top)
        }
        // Narrower than a real one: macOS doesn't move the menus out of its way.
        return NotchGeometry(screen: screen, width: 120, height: NSStatusBar.system.thickness, drawn: true)
    }
}

final class IslandPanel: NSPanel {
    /// Room for the expanded island plus its shadow.
    static let canvas = CGSize(width: 680, height: 340)

    private let model: AppModel
    /// Current island size (reported by the view). Outside that rectangle clicks pass through to what's below.
    var islandSize = CGSize.zero {
        didSet { track() }
    }
    private var monitors: [Any] = []
    private var timer: Timer?
    private var hoverTarget = false
    /// Drag pasteboard change count at mouse-down: if it changes, a file is being dragged.
    private var dragCount = NSPasteboard(name: .drag).changeCount
    private var hoverWork: DispatchWorkItem?

    init(model: AppModel) {
        self.model = model
        super.init(contentRect: .zero, styleMask: [.borderless, .nonactivatingPanel],
                   backing: .buffered, defer: false)
        isOpaque = false
        backgroundColor = .clear
        hasShadow = false
        isMovable = false
        hidesOnDeactivate = false
        ignoresMouseEvents = true
        // Above the menu bar, so it can sit "inside" the notch.
        level = NSWindow.Level(rawValue: NSWindow.Level.mainMenu.rawValue + 2)
        let host = FirstClickHostingView(rootView: IslandView(model: model) { [weak self] size in
            self?.islandSize = size
        })
        host.sizingOptions = []
        contentView = host
        // Only a text field takes the keyboard, so clicking a button doesn't interrupt typing in another app.
        becomesKeyOnlyIfNeeded = true
        model.onWriting = { [weak self] writing in
            guard let self, !writing, self.isKeyWindow else { return }
            // Closing a panel is the only way to return the keyboard to the app in front.
            self.orderOut(nil)
            self.orderFrontRegardless()
        }
        place()

        let events: NSEvent.EventTypeMask = [.mouseMoved, .leftMouseDragged, .leftMouseDown, .leftMouseUp]
        let globalMonitor = NSEvent.addGlobalMonitorForEvents(matching: events) { [weak self] event in
            self?.handle(event)
        }
        if let globalMonitor { monitors.append(globalMonitor) }
        let localMonitor = NSEvent.addLocalMonitorForEvents(matching: events) { [weak self] event in
            self?.handle(event)
            return event
        }
        if let localMonitor { monitors.append(localMonitor) }
    }

    // Borderless panels refuse the keyboard by default; the reply field needs it.
    override var canBecomeKey: Bool { true }

    private func handle(_ event: NSEvent) {
        track()
        // Events don't always arrive during a drag from another app: poll the mouse with a timer, but only while
        // the button is down (a permanent timer would drain battery).
        switch event.type {
        case .leftMouseDown:
            dragCount = NSPasteboard(name: .drag).changeCount
            timer?.invalidate()
            timer = Timer.scheduledTimer(withTimeInterval: 0.08, repeats: true) { [weak self] timer in
                MainActor.assumeIsolated {
                    self?.track()
                    // The drop of a Finder drag sometimes never arrives: stop once no button is pressed.
                    if NSEvent.pressedMouseButtons == 0 { timer.invalidate() }
                }
            }
        case .leftMouseUp:
            timer?.invalidate()
            timer = nil
        default:
            break
        }
    }

    func screenChanged() {
        model.notch = .current()
        place()
    }

    private func place() {
        guard let screen = model.notch.screen else { return }
        // A real notch is always there. A drawn one would cover part of a full-screen video, so it stays out.
        collectionBehavior = [.canJoinAllSpaces, .stationary, .ignoresCycle,
                              model.notch.drawn ? .fullScreenNone : .fullScreenAuxiliary]
        let size = Self.canvas
        setFrame(NSRect(x: screen.frame.midX - size.width / 2, y: screen.frame.maxY - size.height,
                        width: size.width, height: size.height), display: true)
    }

    /// Enables clicks only over the island and tells the model whether the mouse entered or left.
    private func track() {
        guard !model.draggingOut else { return }
        // A few extra points around the island make the notch easy to hit.
        var hit = CGRect(x: frame.midX - islandSize.width / 2 - 8, y: frame.maxY - islandSize.height - 8,
                         width: islandSize.width + 16, height: islandSize.height + 8)
        // While dragging a file: open before reaching the top, since touching the top edge opens Mission Control.
        let isDraggingFile = NSEvent.pressedMouseButtons != 0 && NSPasteboard(name: .drag).changeCount != dragCount
        if isDraggingFile {
            let widened = hit.insetBy(dx: -150, dy: 0)
            let lowered = hit.offsetBy(dx: 0, dy: -120).insetBy(dx: -150, dy: 0)
            hit = widened.union(lowered)
        }
        let inside = hit.contains(NSEvent.mouseLocation)
        if ignoresMouseEvents == inside { ignoresMouseEvents = !inside }
        guard inside != hoverTarget else { return }
        hoverTarget = inside
        hoverWork?.cancel()
        let work = DispatchWorkItem { [weak self] in self?.model.hovering = inside }
        hoverWork = work
        // Open almost instantly and close with some slack, so it doesn't flicker when grazing the edge.
        DispatchQueue.main.asyncAfter(deadline: .now() + (inside ? 0.02 : 0.3), execute: work)
    }
}

/// Without this, the first click on an inactive panel only activates it, so every button needs two clicks.
private final class FirstClickHostingView<Content: View>: NSHostingView<Content> {
    override func acceptsFirstMouse(for event: NSEvent?) -> Bool { true }
}
