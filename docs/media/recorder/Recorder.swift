// Records the README clips and the still pictures of the store: the app's real IslandView, driven by a script, inside a window with a drawn desktop.
// Built and run by record.sh, never part of the app. It captures only its own window, by number, and refuses to start
// with the user's real home folder, so nothing personal can end up in a clip.
import AppKit
@testable import LocalSendKit
import SwiftUI
import UniformTypeIdentifiers

private let sceneSize = CGSize(width: 800, height: 450)

// MARK: Clock

/// Ticks with the display. macOS groups the timers of low-priority processes, which made both the pointer and the
/// capture stutter; the display's clock isn't affected.
@MainActor
private final class Clock: NSObject {
    /// Called on every other tick: 30 times per second on a 60 Hz display.
    var onFrame: (() -> Void)?
    private var waiting: [CheckedContinuation<Void, Never>] = []
    private var link: CADisplayLink?
    private var ticks = 0

    init(window: NSWindow) {
        super.init()
        link = window.displayLink(target: self, selector: #selector(tick))
        link?.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 60, preferred: 60)
        link?.add(to: .main, forMode: .common)
    }

    /// Waits for the next tick.
    func next() async { await withCheckedContinuation { waiting.append($0) } }

    @objc private func tick() {
        ticks += 1
        if ticks % 2 == 0 { onFrame?() }
        let resumed = waiting
        waiting = []
        resumed.forEach { $0.resume() }
    }
}

// MARK: Stage

/// What the drawn desktop shows, and the pointer. Coordinates are in points from the top left of the scene.
@MainActor @Observable
final class Stage {
    enum Desk { case folder, note, empty }
    var desk = Desk.folder
    var cursor = CGPoint(x: 640, y: 400)
    var pressed = false
    /// File under the pointer during a drag.
    var dragged: URL?
    var selected: URL?
    /// The photo already dropped into the note.
    var pasted: URL?
    /// The note is under a drag.
    var noteTargeted = false
    var files: [URL] = []
    /// 24 on Macs without a notch.
    var menuBarHeight: CGFloat = 32
}

/// Where things are in the scene, to aim the pointer at them.
private enum Spot {
    static let rest = CGPoint(x: 640, y: 400)
    static let photoInFolder = CGPoint(x: 238, y: 350)
    static let phoneRow = CGPoint(x: 330, y: 92)
    static let accept = CGPoint(x: 560, y: 116)
    static let insideCard = CGPoint(x: 470, y: 72)
    static let receivedThumbnail = CGPoint(x: 205, y: 62)
    static let photoInNote = CGPoint(x: 400, y: 355)
    static let replyField = CGPoint(x: 330, y: 121)
    static let sendReply = CGPoint(x: 596, y: 118)
    static let silence = CGPoint(x: 590, y: 60)
}

// MARK: Drawn desktop

/// Hills in layers. Serves as wallpaper and, in other colors, as the sample photos.
struct Landscape: View {
    let sky: [Color]
    let hills: [Color]
    var sun = Color.white.opacity(0.85)
    var seed = 0.0

    var body: some View {
        Canvas { context, size in
            context.fill(Path(CGRect(origin: .zero, size: size)),
                         with: .linearGradient(Gradient(colors: sky), startPoint: .zero, endPoint: CGPoint(x: 0, y: size.height * 0.75)))
            let radius = size.height * 0.09
            context.fill(Path(ellipseIn: CGRect(x: size.width * 0.72 - radius, y: size.height * 0.36 - radius,
                                                width: radius * 2, height: radius * 2)), with: .color(sun))
            for (index, color) in hills.enumerated() {
                let depth = Double(index)
                let base = size.height * (0.52 + 0.13 * depth)
                var path = Path()
                path.move(to: CGPoint(x: 0, y: size.height))
                for step in 0...80 {
                    let x = Double(step) / 80
                    let wave = sin(x * (4.2 + depth) + seed + depth * 1.9) + 0.45 * sin(x * (9 + depth * 2) + seed * 2 + depth)
                    path.addLine(to: CGPoint(x: x * size.width, y: base - wave * size.height * 0.055))
                }
                path.addLine(to: CGPoint(x: size.width, y: size.height))
                context.fill(path, with: .color(color))
            }
        }
    }
}

private func rgb(_ hex: UInt32) -> Color {
    Color(red: Double(hex >> 16 & 0xFF) / 255, green: Double(hex >> 8 & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
}

private let wallpaper = Landscape(sky: [rgb(0x2F6F8F), rgb(0x8FBFC4), rgb(0xF3D9B1)],
                                  hills: [rgb(0x7FA79B), rgb(0x4E8079), rgb(0x2C5A5C), rgb(0x173A40)], seed: 0.6)
private let photos: [(String, Landscape)] = [
    ("Sunset.jpg", Landscape(sky: [rgb(0x3B2A4A), rgb(0xD9654B), rgb(0xFFC271)],
                             hills: [rgb(0xA8483F), rgb(0x6B2F3A), rgb(0x32202E)], sun: rgb(0xFFE9B8), seed: 2.2)),
    ("Lake.jpg", Landscape(sky: [rgb(0x4C9BD1), rgb(0xCDE9F2)],
                           hills: [rgb(0x7E9DB5), rgb(0x3F7D58), rgb(0x2A5B45)], seed: 4.1)),
    ("Dunes.jpg", Landscape(sky: [rgb(0x79B7C9), rgb(0xFBE8C8)],
                            hills: [rgb(0xE8B878), rgb(0xD2935A), rgb(0xA96A3F)], seed: 5.4)),
]

private struct Desktop: View {
    let stage: Stage

    var body: some View {
        ZStack(alignment: .topLeading) {
            wallpaper
            menuBar
            switch stage.desk {
            case .folder: folder.offset(x: 90, y: 246)
            case .note: note.offset(x: 130, y: 232)
            case .empty: EmptyView()
            }
        }
        .frame(width: sceneSize.width, height: sceneSize.height)
        .clipped()
        .environment(\.colorScheme, .light)
    }

    private var menuBar: some View {
        HStack(spacing: 18) {
            Image(systemName: "apple.logo").font(.system(size: 14))
            Text("Finder").fontWeight(.bold)
            ForEach(["File", "Edit", "View"], id: \.self) { Text($0) }
            Spacer()
            Image(systemName: "wifi")
            Image(systemName: "battery.100percent")
            Text("Thu 9:41 AM")
        }
        .font(.system(size: 13, weight: .medium))
        .foregroundStyle(.white)
        .padding(.horizontal, 16)
        .frame(width: sceneSize.width, height: stage.menuBarHeight)
    }

    private func window(_ title: String, width: CGFloat, height: CGFloat, @ViewBuilder content: () -> some View) -> some View {
        VStack(spacing: 0) {
            ZStack {
                HStack(spacing: 8) {
                    ForEach([0xFF5F57, 0xFEBC2E, 0x28C840] as [UInt32], id: \.self) { Circle().fill(rgb($0)).frame(width: 12, height: 12) }
                    Spacer()
                }
                Text(title).font(.system(size: 13, weight: .semibold)).foregroundStyle(.black.opacity(0.75))
            }
            .padding(.horizontal, 14).frame(height: 38)
            content().frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
        .frame(width: width, height: height)
        .background(rgb(0xFBFBFC))
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .shadow(color: .black.opacity(0.35), radius: 24, y: 10)
    }

    private var folder: some View {
        window("Trip", width: 620, height: 260) {
            HStack(alignment: .top, spacing: 26) {
                ForEach(stage.files, id: \.self) { file in
                    VStack(spacing: 7) {
                        Thumbnail(url: file, side: 78)
                            .padding(5)
                            .background(RoundedRectangle(cornerRadius: 10).fill(.black.opacity(stage.selected == file ? 0.1 : 0)))
                        Text(file.lastPathComponent)
                            .font(.system(size: 12))
                            .foregroundStyle(stage.selected == file ? .white : .black.opacity(0.85))
                            .padding(.horizontal, 6).padding(.vertical, 1)
                            .background(RoundedRectangle(cornerRadius: 4).fill(stage.selected == file ? Color.accentColor : .clear))
                    }
                    .frame(width: 112)
                    .opacity(stage.dragged == file ? 0.45 : 1)
                }
            }
            .padding(.horizontal, 35).padding(.top, 14)
        }
    }

    private var note: some View {
        window("Travel journal", width: 540, height: 270) {
            VStack(alignment: .leading, spacing: 8) {
                Text("Day 3").font(.system(size: 22, weight: .bold))
                Text("We got to the viewpoint just in time.").font(.system(size: 14)).foregroundStyle(.black.opacity(0.7))
                if let pasted = stage.pasted, let image = NSImage(contentsOf: pasted) {
                    Image(nsImage: image).resizable().frame(width: 484, height: 363).offset(y: 45)
                        .frame(width: 484, height: 112)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                        .transition(.scale(scale: 0.5, anchor: .top).combined(with: .opacity))
                } else if stage.noteTargeted {
                    Capsule().fill(Color.accentColor).frame(width: 484, height: 3).padding(.top, 4)
                }
            }
            .foregroundStyle(.black)
            .padding(.horizontal, 28).padding(.top, 6)
        }
    }
}

/// The pointer and the file it carries, above everything else.
private struct PointerLayer: View {
    let stage: Stage

    var body: some View {
        ZStack(alignment: .topLeading) {
            Color.clear
            ZStack {
                if let dragged = stage.dragged {
                    Thumbnail(url: dragged, side: 58)
                        .shadow(color: .black.opacity(0.35), radius: 8, y: 4)
                        .transition(.scale(scale: 0.4).combined(with: .opacity))
                }
            }
            .frame(width: 58, height: 58)
            .offset(x: stage.cursor.x - 29, y: stage.cursor.y - 29)
            Image(nsImage: NSCursor.arrow.image)
                .scaleEffect(stage.pressed ? 0.88 : 1, anchor: .topLeading)
                .animation(.easeOut(duration: 0.1), value: stage.pressed)
                .offset(x: stage.cursor.x - NSCursor.arrow.hotSpot.x, y: stage.cursor.y - NSCursor.arrow.hotSpot.y)
        }
        .frame(width: sceneSize.width, height: sceneSize.height)
    }
}

// MARK: Window

/// Never takes the keyboard: what the user types elsewhere while recording must not land in the reply field.
private final class SceneWindow: NSPanel {
    override var canBecomeKey: Bool { false }
}

/// Deaf to the real mouse, which may cross the scene while recording. Clicks and drags from the script still arrive.
private final class SceneView<Content: View>: NSHostingView<Content> {
    override func updateTrackingAreas() { trackingAreas.forEach(removeTrackingArea) }
    override func mouseEntered(with event: NSEvent) {}
    override func mouseMoved(with event: NSEvent) {}
    override func mouseExited(with event: NSEvent) {}
}

/// A drag that exists only for the island: the real drop code runs without touching the user's mouse or drag pasteboard.
private final class ScriptedDrag: NSObject, NSDraggingInfo {
    let draggingPasteboard = NSPasteboard(name: .init("ar.talarico.notchlink.recorder"))
    var draggingLocation = NSPoint.zero
    weak var draggingDestinationWindow: NSWindow?
    var draggingSourceOperationMask: NSDragOperation { .copy }
    var draggedImageLocation: NSPoint { draggingLocation }
    var draggedImage: NSImage? { nil }
    var draggingSource: Any? { nil }
    let draggingSequenceNumber = Int.random(in: 1...100_000)
    var draggingFormation = NSDraggingFormation.default
    var animatesToDestination = false
    var numberOfValidItemsForDrop = 1
    var springLoadingHighlight: NSSpringLoadingHighlight { .none }

    init(_ file: URL, window: NSWindow) {
        draggingDestinationWindow = window
        draggingPasteboard.clearContents()
        draggingPasteboard.writeObjects([file as NSURL])
    }

    /// NSView asks its own drags for this private value; without it the drop throws.
    @objc(_lastDragDestinationOperation) var lastOperation: NSDragOperation = .copy

    func slideDraggedImage(to screenPoint: NSPoint) {}
    func resetSpringLoading() {}
    func enumerateDraggingItems(options: NSDraggingItemEnumerationOptions, for view: NSView?, classes: [AnyClass],
                                searchOptions: [NSPasteboard.ReadingOptionKey: Any],
                                using block: (NSDraggingItem, Int, UnsafeMutablePointer<ObjCBool>) -> Void) {
        var stop = ObjCBool(false)
        for (index, item) in (draggingPasteboard.pasteboardItems ?? []).enumerated() where !stop.boolValue {
            block(NSDraggingItem(pasteboardWriter: item), index, &stop)
        }
    }
}

// MARK: Capture

/// Takes frames of one window. The window number is the only thing it can see.
private final class Capture: @unchecked Sendable {
    private typealias CreateImage = @convention(c) (CGRect, UInt32, UInt32, UInt32) -> Unmanaged<CGImage>?
    /// Swift no longer exposes this call. ScreenCaptureKit, its replacement, asks for permission to record the whole
    /// screen; this one needs none for a window of the same process.
    private static let createImage: CreateImage = {
        guard let symbol = dlsym(UnsafeMutableRawPointer(bitPattern: -2), "CGWindowListCreateImage") else {
            fatalError("This macOS no longer has CGWindowListCreateImage")
        }
        return unsafeBitCast(symbol, to: CreateImage.self)
    }()

    private let window: UInt32
    private let start = CACurrentMediaTime()
    private var frames: [(time: Double, pixels: NSData)] = []
    /// Copying and packing a frame takes longer than the time between two, so other threads do it.
    private let packing = DispatchQueue(label: "packing", attributes: .concurrent)
    private let packed = DispatchGroup()
    private let lock = NSLock()
    private let width = Int(sceneSize.width) * 2
    private let height = Int(sceneSize.height) * 2

    init(window: Int) { self.window = UInt32(window) }

    private func context(_ data: UnsafeMutableRawPointer?) -> CGContext {
        CGContext(data: data, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                  space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
    }

    func takeFrame() {
        let time = CACurrentMediaTime() - start
        // 8 = only this window; 1 | 8 = without its frame, at Retina resolution.
        guard let image = Self.createImage(.null, 8, window, 1 | 8)?.takeRetainedValue() else { return }
        packing.async(group: packed) { [self] in
            let canvas = context(nil)
            canvas.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            let raw = NSData(bytesNoCopy: canvas.data!, length: width * height * 4, freeWhenDone: false)
            guard let small = try? raw.compressed(using: .lz4) else { return }
            lock.withLock { frames.append((time, small)) }
        }
    }

    /// Writes one PNG per frame, plus `frames.txt` with "name milliseconds" lines for img2webp.
    func finish(in folder: URL) throws {
        packed.wait()
        frames.sort { $0.time < $1.time }
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        var list = ""
        var pending: (name: String, time: Double, pixels: NSData)?
        for (index, frame) in frames.enumerated() {
            // Identical frames become one that lasts longer.
            if let last = pending, last.pixels.isEqual(to: frame.pixels as Data) { continue }
            if let last = pending { list += "\(last.name) \(Int(((frame.time - last.time) * 1000).rounded()))\n" }
            let name = String(format: "%04d.png", index)
            try autoreleasepool {
                let raw = NSMutableData(data: try frame.pixels.decompressed(using: .lz4) as Data)
                let image = context(raw.mutableBytes).makeImage()!
                try NSBitmapImageRep(cgImage: image).representation(using: .png, properties: [:])!
                    .write(to: folder.appending(path: name))
            }
            pending = (name, frame.time, frame.pixels)
        }
        if let last = pending { list += "\(last.name) \(max(33, Int((frames.last!.time - last.time) * 1000)))\n" }
        try list.write(to: folder.appending(path: "frames.txt"), atomically: true, encoding: .utf8)
        print("\(folder.lastPathComponent): \(frames.count) frames in \(String(format: "%.1f", frames.last?.time ?? 0)) s")
    }
}

// MARK: Director

@MainActor
private final class Director {
    let model = AppModel()
    let stage = Stage()
    private let window: SceneWindow
    private var island: NSView!
    private var clock: Clock!
    private var islandSize = CGSize.zero
    private var hoverTarget = false
    private var drag: ScriptedDrag?
    private var overIsland = false
    private let output: URL
    private let phone: Peer

    init(output: URL) throws {
        self.output = output
        var info = DeviceInfo(alias: "Pixel 9", deviceModel: "Pixel 9", deviceType: "mobile",
                              fingerprint: String(repeating: "A7", count: 32), port: nil, protocol: "https")
        info.battery = 82
        phone = Peer(info: info, ip: "192.0.2.10")  // address reserved for documentation

        let screen = NSScreen.screens.first { $0.backingScaleFactor == 2 }
        guard let screen else { fatalError("Recording needs a Retina display") }
        window = SceneWindow(contentRect: CGRect(origin: CGPoint(x: screen.frame.minX + 40, y: screen.frame.minY + 100), size: sceneSize),
                             styleMask: [.borderless, .nonactivatingPanel], backing: .buffered, defer: false)
        window.level = .floating
        window.ignoresMouseEvents = true
        window.hasShadow = false
        window.colorSpace = .sRGB
        window.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary]

        model.notch = NotchGeometry(screen: nil, width: 179, height: 32)  // MacBook Air
        model.peers = [phone]
        stage.files = try Self.makeFiles(in: output.appending(path: "files"))

        let content = NSView(frame: CGRect(origin: .zero, size: sceneSize))
        let canvas = IslandPanel.canvas
        let host = SceneView(rootView: IslandView(model: model) { [weak self] in self?.islandSize = $0 })
        host.sizingOptions = []
        host.frame = CGRect(x: (sceneSize.width - canvas.width) / 2, y: sceneSize.height - canvas.height,
                            width: canvas.width, height: canvas.height)
        for view in [SceneView(rootView: Desktop(stage: stage)), host, SceneView(rootView: PointerLayer(stage: stage))] {
            if view !== host { view.frame = content.bounds }
            content.addSubview(view)
        }
        island = host
        window.contentView = content
        window.orderFrontRegardless()
        clock = Clock(window: window)
    }

    /// Sample files, drawn here so no real photo or document is ever involved.
    private static func makeFiles(in folder: URL) throws -> [URL] {
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        var files = try photos.map { name, landscape in
            let renderer = ImageRenderer(content: landscape.frame(width: 1200, height: 900))
            let url = folder.appending(path: name)
            try NSBitmapImageRep(cgImage: renderer.cgImage!).representation(using: .jpeg, properties: [.compressionFactor: 0.9])!.write(to: url)
            return url
        }
        let pdf = folder.appending(path: "Itinerary.pdf")
        var page = CGRect(x: 0, y: 0, width: 420, height: 420)
        let context = CGContext(pdf as CFURL, mediaBox: &page, nil)!
        context.beginPDFPage(nil)
        context.setFillColor(CGColor(gray: 1, alpha: 1))
        context.fill(page)
        context.setFillColor(CGColor(red: 0.17, green: 0.35, blue: 0.36, alpha: 1))
        context.fill(CGRect(x: 40, y: 340, width: 200, height: 30))
        context.setFillColor(CGColor(gray: 0.78, alpha: 1))
        for line in 0..<7 { context.fill(CGRect(x: 40, y: 290 - line * 38, width: line % 3 == 2 ? 220 : 340, height: 13)) }
        context.endPDFPage()
        context.closePDF()
        files.append(pdf)
        return files
    }

    // MARK: Pointer

    private func pause(_ seconds: Double) async { try? await Task.sleep(for: .seconds(seconds)) }

    /// Moves the pointer along a slight curve, slowing down at the end like a hand does.
    private func move(to end: CGPoint, _ seconds: Double) async {
        let start = stage.cursor
        let bend = CGPoint(x: (start.x + end.x) / 2 + (end.y - start.y) * 0.12, y: (start.y + end.y) / 2 - (end.x - start.x) * 0.12)
        let began = CACurrentMediaTime()
        while true {
            let t = min(1, (CACurrentMediaTime() - began) / seconds)
            let e = t < 0.5 ? 4 * t * t * t : 1 - pow(-2 * t + 2, 3) / 2
            let (a, b, c) = ((1 - e) * (1 - e), 2 * e * (1 - e), e * e)
            stage.cursor = CGPoint(x: a * start.x + b * bend.x + c * end.x, y: a * start.y + b * bend.y + c * end.y)
            track()
            if t >= 1 { return }
            await clock.next()
        }
    }

    /// The view where SwiftUI's `onDrop` listens: one it creates inside the island.
    private var dropArea: NSView {
        func search(_ view: NSView) -> NSView? {
            view.registeredDraggedTypes.isEmpty ? view.subviews.lazy.compactMap(search).first : view
        }
        guard let area = search(island) else { fatalError("The island no longer accepts files") }
        return area
    }

    /// The pointer in window coordinates, which AppKit counts from the bottom.
    private var windowPoint: NSPoint { NSPoint(x: stage.cursor.x, y: sceneSize.height - stage.cursor.y) }

    /// What IslandPanel does with the real mouse: opens the island with some slack, more while a file is dragged.
    private func track() {
        var hit = CGRect(x: sceneSize.width / 2 - islandSize.width / 2 - 8, y: 0,
                         width: islandSize.width + 16, height: islandSize.height + 8)
        if let drag {
            let over = hit.contains(stage.cursor)
            drag.draggingLocation = windowPoint
            if over, !overIsland { _ = dropArea.draggingEntered(drag) }
            if over { _ = dropArea.draggingUpdated(drag) }
            if !over, overIsland { dropArea.draggingExited(drag) }
            overIsland = over
            hit = hit.insetBy(dx: -150, dy: 0).union(hit.offsetBy(dx: 0, dy: 120).insetBy(dx: -150, dy: 0))
        }
        let inside = hit.contains(stage.cursor)
        guard inside != hoverTarget, !model.draggingOut else { return }
        hoverTarget = inside
        Task {
            await pause(inside ? 0.02 : 0.3)
            if hoverTarget == inside { model.hovering = inside }
        }
    }

    /// A real click, delivered to the scene's window only.
    private func click() async {
        stage.pressed = true
        send(.leftMouseDown)
        await pause(0.12)
        send(.leftMouseUp)
        stage.pressed = false
    }

    /// Puts the caret in the reply field. A click there would block, waiting for the real mouse button to be released.
    private func focusReplyField() {
        func search(_ view: NSView) -> NSTextField? {
            (view as? NSTextField).flatMap { $0.isEditable ? $0 : nil } ?? view.subviews.lazy.compactMap(search).first
        }
        guard let field = search(island), window.makeFirstResponder(field) else { fatalError("No reply field to type in") }
    }

    private func send(_ type: NSEvent.EventType) {
        let event = NSEvent.mouseEvent(with: type, location: windowPoint, modifierFlags: [], timestamp: ProcessInfo.processInfo.systemUptime,
                                       windowNumber: window.windowNumber, context: nil, eventNumber: 0, clickCount: 1, pressure: 1)
        if let event { window.sendEvent(event) }
    }

    /// Fills the bar with the small irregularities of a real connection.
    private func transfer(_ title: String, sending: Bool, bytes: Int64, seconds: Double) async {
        var transfer = AppModel.Transfer(title: title, sending: sending, progress: 0, totalBytes: bytes)
        model.show(.transfer(transfer))
        let steps = Int(seconds / 0.12)
        for step in 1...steps {
            await pause(0.12)
            let t = Double(step) / Double(steps)
            transfer.progress = min(1, t + 0.018 * sin(t * 19) * (1 - t))
            model.show(.transfer(transfer))
        }
    }

    // MARK: Clips

    private func record(_ name: String, _ desk: Stage.Desk, _ script: () async -> Void) async throws {
        stage.desk = desk
        stage.cursor = Spot.rest
        model.show(.idle)
        await pause(1.2)  // thumbnails load
        let capture = Capture(window: window.windowNumber)
        // If the script gets stuck, stop instead of filling the memory with frames.
        let limit = DispatchWorkItem { fatalError("\(name) took too long") }
        DispatchQueue.global().asyncAfter(deadline: .now() + 30, execute: limit)
        clock.onFrame = capture.takeFrame
        await pause(0.5)
        await script()
        await pause(0.7)
        clock.onFrame = nil
        limit.cancel()
        try capture.finish(in: output.appending(path: name))
    }

    /// Drag a file from a folder onto the phone in the notch.
    private func sendClip() async {
        let photo = stage.files[0]
        await move(to: Spot.photoInFolder, 0.8)
        stage.pressed = true
        stage.selected = photo
        await pause(0.2)
        withAnimation(.spring(response: 0.25)) { stage.dragged = photo }
        drag = ScriptedDrag(photo, window: window)
        await move(to: Spot.phoneRow, 1.5)
        await pause(0.55)
        if let drag { _ = dropArea.prepareForDragOperation(drag); _ = dropArea.performDragOperation(drag) }
        drag = nil
        overIsland = false
        stage.pressed = false
        withAnimation(.easeIn(duration: 0.18)) { stage.dragged = nil }
        async let sending: Void = transfer("Sunset.jpg → Pixel 9", sending: true, bytes: 48_600_000, seconds: 3.6)
        await pause(1.6)
        stage.selected = nil
        await move(to: Spot.rest, 0.9)  // the card tucks into the ears of the notch
        await sending
        model.show(.done(title: "Sent to Pixel 9", detail: "Sunset.jpg", files: []))
        await pause(2)
        model.show(.idle)
    }

    /// Accept a photo from the phone and drag it from the notch into a document.
    private func receiveClip() async {
        let photo = stage.files[0]
        let file = FileInfo(id: "1", fileName: "Sunset.jpg", size: 48_600_000, fileType: "image/jpeg")
        model.show(.incoming(IncomingRequest(sender: phone, files: [file])))
        await pause(0.9)
        await move(to: Spot.accept, 0.9)
        await click()
        async let receiving: Void = transfer("From Pixel 9", sending: false, bytes: 48_600_000, seconds: 2.4)
        await move(to: Spot.insideCard, 0.5)  // the card is shorter now; outside it, it would close
        await receiving
        model.shelf.add([photo])
        model.show(.done(title: "Received", detail: "Sunset.jpg", files: [photo]))
        await pause(0.7)
        await move(to: Spot.receivedThumbnail, 0.8)
        stage.pressed = true
        await pause(0.15)
        model.draggingOut = true
        withAnimation(.spring(response: 0.25)) { stage.dragged = photo }
        await move(to: CGPoint(x: 330, y: 300), 0.9)
        withAnimation(.easeOut(duration: 0.15)) { stage.noteTargeted = true }
        await move(to: Spot.photoInNote, 0.4)
        await pause(0.25)
        stage.pressed = false
        withAnimation(.spring(response: 0.4, dampingFraction: 0.8)) {
            stage.dragged = nil
            stage.noteTargeted = false
            stage.pasted = photo
        }
        model.draggingOut = false
        track()
        await move(to: Spot.rest, 0.9)
        await pause(1.6)
    }

    /// Answer a message, then silence a call.
    private func replyClip() async {
        model.notifications.add(PhoneNotification(id: "1", app: "Messages", title: "Ana",
                                                  text: "Dinner at 8? I got us a table by the river", canReply: true))
        model.show(.idle)
        await pause(1)
        await move(to: Spot.replyField, 0.9)
        focusReplyField()
        await pause(0.3)
        for letter in "Perfect, see you there!" {
            (window.firstResponder as? NSTextView)?.insertText(String(letter), replacementRange: NSRange(location: NSNotFound, length: 0))
            await pause(0.055)
        }
        await pause(0.25)
        await move(to: Spot.sendReply, 0.5)
        await click()
        model.notifications.next()
        model.show(.done(title: "Reply sent", detail: "Perfect, see you there!", files: []))
        await move(to: Spot.rest, 0.8)
        await pause(1.1)
        model.show(.idle)
        await pause(0.9)
        model.callSilenced = false
        model.show(.call(PhoneCall(id: "1", name: "Leo", ringing: true)))
        await pause(1.1)
        await move(to: Spot.silence, 0.8)
        await click()
        await pause(1)
        await move(to: Spot.rest, 0.8)
        await pause(0.4)
        model.show(.idle)
    }

    // MARK: Stills

    /// One picture of the notch as `setUp` leaves it, in `<name>/0000.png`, without a pointer.
    private func still(_ name: String, setUp: () -> Void) async throws {
        stage.desk = .empty
        stage.cursor = CGPoint(x: -100, y: 440)
        model.hovering = false
        setUp()
        await pause(1.5)  // animations and thumbnails settle
        let capture = Capture(window: window.windowNumber)
        capture.takeFrame()
        try capture.finish(in: output.appending(path: name))
    }

    private func stills() async throws {
        var half = AppModel.Transfer(title: "Sunset.jpg → Pixel 9", sending: true, progress: 0.62, totalBytes: 48_600_000)
        half.started = .now - 3
        model.shelf.add(stage.files)
        try await still("devices") { model.show(.idle); model.hovering = true }
        try await still("notification") {
            model.notifications.add(PhoneNotification(id: "1", app: "Messages", title: "Ana",
                                                      text: "Dinner at 8? I got us a table by the river", canReply: true))
            model.show(.idle)
        }
        model.notifications.next()
        try await still("call") { model.show(.call(PhoneCall(id: "1", name: "Leo", ringing: true))) }

        model.notch = NotchGeometry(screen: nil, width: 120, height: 24, drawn: true)  // iMac
        stage.menuBarHeight = 24
        try await still("drawn-idle") { model.show(.idle) }
        try await still("drawn-transfer") { model.show(.transfer(half)) }
        try await still("drawn-devices") { model.show(.idle); model.hovering = true }
    }

    func run(_ names: [String]) async throws {
        if names.contains("stills") { try await stills() }
        if names.contains("send") { try await record("send", .folder, sendClip) }
        if names.contains("receive") { try await record("receive", .note, receiveClip) }
        if names.contains("reply") { try await record("reply", .empty, replyClip) }
    }
}

// MARK: Entry point

@main
private struct Recorder {
    /// Usage: Recorder <output folder> <clip>…
    @MainActor static func main() {
        let output = URL(fileURLWithPath: CommandLine.arguments[1])
        // AppModel reads the notification history and the shelf at launch: they must be the empty ones of a scratch home.
        let realHome = String(cString: getpwuid(getuid()).pointee.pw_dir)
        guard !URL.applicationSupportDirectory.path.hasPrefix(realHome), !URL.cachesDirectory.path.hasPrefix(realHome) else {
            fatalError("Run it with record.sh, which sets an empty home folder")
        }
        // Preferences ignore the scratch home: they go by the program's name, so record.sh gives it one of its own.
        guard ProcessInfo.processInfo.processName == "NotchLinkRecorder" else { fatalError("Run it with record.sh") }
        UserDefaults.standard.removePersistentDomain(forName: "NotchLinkRecorder")
        UserDefaults.standard.register(defaults: [
            "macModel": "MacBook Air",
            "NSApplicationCrashOnExceptions": true,  // AppKit would swallow it and leave the script waiting forever
        ])
        setbuf(stdout, nil)
        let app = NSApplication.shared
        app.setActivationPolicy(.accessory)
        Task { @MainActor in
            do {
                let director = try Director(output: output)
                guard director.model.history.entries.isEmpty, director.model.shelf.files.isEmpty,
                      director.model.lastPhone == nil else { fatalError("Personal data found: not recording") }
                try await director.run(Array(CommandLine.arguments.dropFirst(2).prefix { !$0.hasPrefix("-") }))
                exit(0)
            } catch {
                print(error)
                exit(1)
            }
        }
        app.run()
    }
}
