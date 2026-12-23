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
    model.explain("Title", "Detail")
    model.timeUp()
    #expect(model.island.kind == "notice")
    model.hovering = false
    #expect(model.island.kind == "idle")
}
