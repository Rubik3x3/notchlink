// Tests for the logic behind the island: the notification queue, the pairing code and what is read from macOS tools.
import CoreImage
import LocalSendKit
import SwiftUI
import Testing
@testable import NotchLink

private func notification(_ id: String, _ text: String = "") throws -> PhoneNotification {
    try JSONDecoder().decode(PhoneNotification.self,
                             from: Data(#"{"id":"\#(id)","app":"Chat","title":"","text":"\#(text)"}"#.utf8))
}

@Test func updatedNotificationKeepsItsPlace() throws {
    var queue = NotificationQueue()
    for id in ["a", "b", "c"] { queue.add(try notification(id)) }
    queue.add(try notification("b", "second message"))
    #expect(queue.items.map(\.id) == ["a", "b", "c"])
    #expect(queue.items[1].text == "second message")
    queue.next()
    queue.remove(id: "c")
    #expect(queue.items.map(\.id) == ["b"])
}

@Test func fullQueueNeverDropsTheOneOnScreen() throws {
    var queue = NotificationQueue()
    for number in 0..<30 { queue.add(try notification("\(number)")) }
    #expect(queue.items.count == 20)
    #expect(queue.current?.id == "0")
    #expect(queue.items.last?.id == "29")
}

/// The dots, the rounded corners and the mark in the middle must not stop a scanner from reading the code.
@MainActor @Test func styledCodeCanBeScanned() throws {
    let link = PairLink(addresses: ["192.168.100.143", "172.20.10.2", "10.0.0.7"], fingerprint: String(repeating: "A7", count: 32))
    let renderer = ImageRenderer(content: QRCode(text: link.text).frame(width: 168, height: 168).padding(12).background(.black))
    renderer.scale = 2
    let image = CIImage(cgImage: try #require(renderer.cgImage))
    let detector = try #require(CIDetector(ofType: CIDetectorTypeQRCode, context: nil))
    let codes = detector.features(in: image).compactMap { ($0 as? CIQRCodeFeature)?.messageString }
    #expect(codes == [link.text])
}

@Test func onlyConnectedScreenSharingCounts() {
    let netstat = """
        Proto Recv-Q Send-Q  Local Address          Foreign Address        (state)
        tcp4       0      0  192.168.0.43.5900      192.168.0.44.51000     ESTABLISHED
        tcp4       0      0  192.168.0.43.51234     192.168.0.9.5900       ESTABLISHED
        tcp4       0      0  *.5900                 *.*                    LISTEN
        """
    #expect(SystemStatus.parseViewers(netstat) == ["192.168.0.44"])
}

@Test func findsProcessesOfOtherUsers() {
    #expect(SystemStatus.isRunning("launchd"))
    #expect(!SystemStatus.isRunning("no-such-process"))
}

/// Whoever clicks in the island has the mouse on it, so its answer always runs out of time under the mouse.
@MainActor @Test func noticeThatRanOutUnderTheMouseClosesWhenItLeaves() {
    let model = AppModel()
    model.hovering = true
    model.show(.notice(icon: "info", title: "Title", detail: "Detail"))
    model.timeUp()
    #expect(model.island.kind == "notice")
    model.hovering = false
    #expect(model.island.kind == "idle")
}

private func temporaryDefaults() -> UserDefaults { UserDefaults(suiteName: "test-\(UUID().uuidString)")! }

@MainActor @Test func historyKeepsWhatMattersAndForgetsTheRest() throws {
    let file = FileManager.default.temporaryDirectory.appending(path: "\(UUID().uuidString)/history.json")
    defer { try? FileManager.default.removeItem(at: file.deletingLastPathComponent()) }
    let defaults = temporaryDefaults()
    let history = NotificationHistory(file: file, defaults: defaults)
    history.add(try notification("old", "last week"), at: .now.addingTimeInterval(-8 * 24 * 60 * 60))
    history.add(try notification("a", "first"))
    history.add(try notification("a", "first"))
    history.add(try notification("a", "second"))
    var code = try notification("b", "Your code is 123456")
    code.code = "123456"
    history.add(code)
    #expect(history.entries.map(\.text) == ["second", "first"])
    #expect(NotificationHistory(file: file, defaults: defaults).entries == history.entries)
    let permissions = try FileManager.default.attributesOfItem(atPath: file.path)[.posixPermissions] as? Int
    #expect(permissions == 0o600)
    history.enabled = false
    history.add(try notification("c", "third"))
    #expect(history.entries.isEmpty)
    #expect(!FileManager.default.fileExists(atPath: file.path))
}

@MainActor @Test func shortcutsAreSavedAndNeverShared() {
    let defaults = temporaryDefaults()
    let shortcuts = Shortcuts(defaults: defaults)
    let combo = shortcuts.combos[.open]!
    #expect(combo.label == "⌃⌥N")
    shortcuts.set(combo, for: .ring)
    shortcuts.set(nil, for: .history)
    let saved = Shortcuts(defaults: defaults).combos
    #expect(saved[.ring] == combo)
    #expect(saved[.open] == nil && saved[.history] == nil && saved[.clipboard] != nil)
}

@MainActor @Test func openingWithTheKeyboardDoesNotHideATransfer() {
    let model = AppModel()
    model.show(.transfer(.init(title: "", sending: true, progress: 0.5, totalBytes: 1)))
    model.perform(.open)
    #expect(model.expanded)
    model.timeUp()
    #expect(!model.expanded)
    #expect(model.island.kind == "transfer")
}

/// A tilted white sheet with a line of text on a dark table comes out straight, with the proportions of the sheet.
@Test func scanStraightensThePage() throws {
    let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
    try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    defer { try? FileManager.default.removeItem(at: folder) }
    let context = CGContext(data: nil, width: 1500, height: 2000, bitsPerComponent: 8, bytesPerRow: 0,
                            space: CGColorSpace(name: CGColorSpace.sRGB)!,
                            bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
    context.setFillColor(CGColor(red: 0.25, green: 0.17, blue: 0.1, alpha: 1))
    context.fill(CGRect(x: 0, y: 0, width: 1500, height: 2000))
    context.translateBy(x: 750, y: 1000)
    context.rotate(by: 0.15)
    context.setFillColor(CGColor(gray: 0.93, alpha: 1))
    context.fill(CGRect(x: -450, y: -636, width: 900, height: 1272))
    context.setFillColor(CGColor(gray: 0.1, alpha: 1))
    for line in 0..<16 { context.fill(CGRect(x: -360, y: 500 - line * 60, width: line % 4 == 3 ? 400 : 720, height: 18)) }
    let photo = folder.appending(path: "1.jpg")
    try CIContext().writeJPEGRepresentation(of: CIImage(cgImage: context.makeImage()!), to: photo,
                                            colorSpace: CGColorSpace(name: CGColorSpace.sRGB)!)
    let pdf = folder.appending(path: "scan.pdf")
    try Scan.makePDF(from: [photo, photo], to: pdf)
    let document = try #require(CGPDFDocument(pdf as CFURL))
    #expect(document.numberOfPages == 2)
    let box = try #require(document.page(at: 1)).getBoxRect(.mediaBox)
    #expect(abs(box.height / box.width - 1272.0 / 900) < 0.05)
    let broken = folder.appending(path: "2.jpg")
    try Data("not a photo".utf8).write(to: broken)
    #expect(throws: (any Error).self) { try Scan.makePDF(from: [photo, broken], to: folder.appending(path: "b.pdf")) }
    #expect(!FileManager.default.fileExists(atPath: folder.appending(path: "b.pdf").path))
}

/// What can be typed in the timer: plain minutes, hours:minutes and units, with or without spaces.
@Test func timerReadsWhatIsTyped() {
    let cases: [String: Int?] = ["25": 1500, "1:30": 5400, "3:25": 12300, "2h": 7200, "1h30": 5400, "2h 15m": 8100,
                                 "45m": 2700, "5min": 300, "90s": 90, "0": nil, "": nil, "1:75": nil, "abc": nil, "h": nil]
    for (text, seconds) in cases { #expect(Countdown.seconds(from: text) == seconds, "\(text)") }
}

@Test func timerWritesWhatIsLeft() {
    #expect(Countdown.text(12427) == "3:27:07")
    #expect(Countdown.text(12427, short: true) == "3h27")
    #expect(Countdown.text(1499, short: true) == "24:59")
    #expect(Countdown.text(5) == "0:05")
}

@Test func recognizesTailscale() {
    #expect(SystemStatus.isTailscale("100.64.0.7"))
    #expect(!SystemStatus.isTailscale("100.128.0.1"))
    #expect(!SystemStatus.isTailscale("10.8.0.2"))
}
