// Lets files be dragged out of the notch into any app: Finder, a chat, a browser upload box. SwiftUI's `onDrag` hands
// over a promise that many apps ignore; AppKit's drag carries the file's real path, as Finder does, and can take
// several files at once. Used by ShelfView, TransferCard and PhotoCard.
import AppKit
import SwiftUI

struct FileDrag: NSViewRepresentable {
    let urls: [URL]
    let model: AppModel

    func makeNSView(context: Context) -> DragView { DragView() }

    func updateNSView(_ view: DragView, context: Context) {
        view.urls = urls
        view.model = model
    }

    final class DragView: NSView, NSDraggingSource {
        var urls: [URL] = []
        weak var model: AppModel?
        private var pressed: NSPoint?

        // Without this the first click on an inactive app would be swallowed.
        override func acceptsFirstMouse(for event: NSEvent?) -> Bool { true }

        override func mouseDown(with event: NSEvent) { pressed = event.locationInWindow }

        override func mouseDragged(with event: NSEvent) {
            guard let start = pressed, !urls.isEmpty else { return }
            let distance = hypot(event.locationInWindow.x - start.x, event.locationInWindow.y - start.y)
            guard distance > 3 else { return }  // a shaky click isn't a drag
            pressed = nil
            let items = urls.enumerated().map { index, url in
                let item = NSDraggingItem(pasteboardWriter: url as NSURL)
                let icon = FileActions.isImage(url) ? NSImage(contentsOf: url) : nil
                let shift = CGFloat(min(index, 3)) * 4  // several files look like a small pile
                item.setDraggingFrame(bounds.offsetBy(dx: shift, dy: -shift),
                                      contents: icon.map(thumbnail) ?? NSWorkspace.shared.icon(forFile: url.path))
                return item
            }
            model?.draggingOut = true
            beginDraggingSession(with: items, event: event, source: self)
        }

        override func mouseUp(with event: NSEvent) {
            guard pressed != nil else { return }
            pressed = nil
            urls.forEach { model?.open($0) }
        }

        override func menu(for event: NSEvent) -> NSMenu? { model.map { FileMenu(urls: urls, model: $0) } }

        /// The image cropped to this view's shape, so it doesn't look stretched while dragging.
        private func thumbnail(_ image: NSImage) -> NSImage {
            let side = min(image.size.width, image.size.height)
            let crop = NSRect(x: (image.size.width - side) / 2, y: (image.size.height - side) / 2, width: side, height: side)
            return NSImage(size: bounds.size, flipped: false) { rect in
                NSBezierPath(roundedRect: rect, xRadius: 9, yRadius: 9).addClip()
                image.draw(in: rect, from: crop, operation: .copy, fraction: 1)
                return true
            }
        }

        func draggingSession(_ session: NSDraggingSession,
                             sourceOperationMaskFor context: NSDraggingContext) -> NSDragOperation {
            context == .outsideApplication ? .copy : []
        }

        func draggingSession(_ session: NSDraggingSession, endedAt point: NSPoint, operation: NSDragOperation) {
            model?.draggingOut = false
        }
    }
}

/// Right-click menu of a file in the notch.
@MainActor
private final class FileMenu: NSMenu {
    private let urls: [URL]
    private let model: AppModel

    init(urls: [URL], model: AppModel) {
        self.urls = urls
        self.model = model
        super.init(title: "")
        add(String(localized: "Open"), #selector(openFiles))
        add(String(localized: "Copy"), #selector(copyFiles))
        if let url = urls.first, urls.count == 1 {
            if FileActions.isImage(url) { add(String(localized: "Copy Text in Image"), #selector(copyText)) }
            if Shelf.isPhoto(url) { add(String(localized: "Save to Downloads"), #selector(save)) }
        }
        add(String(localized: "Send with AirDrop"), #selector(airDrop))
        add(String(localized: "Show in Finder"), #selector(reveal))
        addItem(.separator())
        add(String(localized: "Remove from Shelf"), #selector(remove))
    }

    required init(coder: NSCoder) { fatalError("not used from a nib") }

    private func add(_ title: String, _ action: Selector) {
        addItem(withTitle: title, action: action, keyEquivalent: "").target = self
    }

    @objc private func openFiles() { urls.forEach(model.open) }
    @objc private func copyFiles() { model.copy(urls) }
    @objc private func copyText() { model.copyText(in: urls[0]) }
    @objc private func save() { model.save(urls[0]) }
    @objc private func airDrop() { NSSharingService(named: .sendViaAirDrop)?.perform(withItems: urls) }
    @objc private func reveal() { model.reveal(urls) }
    @objc private func remove() { urls.forEach(model.shelf.remove) }
}
