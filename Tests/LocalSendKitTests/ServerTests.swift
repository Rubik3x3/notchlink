// The real server and client talking over TLS on localhost: pairing, permissions, and transfers that survive a dropped
// connection. `Cutter` stands in for bad Wi-Fi.
import Foundation
import Network
import os
import Testing
@testable import LocalSendKit

/// Forwards connections to `target` and drops the first one that carries more than `limit` bytes.
private final class Cutter: @unchecked Sendable {
    private let listener: NWListener
    private let target: NWEndpoint.Port
    private let limit: Int
    private let cut = OSAllocatedUnfairLock(initialState: false)
    var wasCut: Bool { cut.withLock { $0 } }

    init(port: UInt16, target: UInt16, limit: Int) throws {
        listener = try NWListener(using: .tcp, on: NWEndpoint.Port(rawValue: port)!)
        self.target = NWEndpoint.Port(rawValue: target)!
        self.limit = limit
        listener.newConnectionHandler = { [self] client in
            let server = NWConnection(host: "127.0.0.1", port: self.target, using: .tcp)
            for connection in [client, server] { connection.start(queue: .global()) }
            Task { await pump(client, server, counting: true) }
            Task { await pump(server, client, counting: false) }
        }
        listener.start(queue: .global())
    }

    private func pump(_ from: NWConnection, _ to: NWConnection, counting: Bool) async {
        var total = 0
        while let data = try? await from.receiveChunk() {
            total += data.count
            if counting, total > limit, cut.withLock({ done in defer { done = true }; return !done }) { break }
            guard (try? await to.sendAll(data)) != nil else { break }
        }
        from.cancel()
        to.cancel()
    }
}

private struct Fixture {
    let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    let server: LocalSendServer
    let client: LocalSendClient
    let peer: Peer
    let me: DeviceInfo
    let trusted = OSAllocatedUnfairLock(initialState: Set<String>())
    let finished = OSAllocatedUnfairLock<Bool?>(initialState: nil)
    var inbox: URL { folder.appendingPathComponent("inbox") }

    /// Starts a server on `port`. The client connects to `via` if given (a Cutter), and is trusted unless told otherwise.
    init(port: UInt16, via: UInt16? = nil, trustClient: Bool = true, resumeWindow: Duration = .seconds(300)) async throws {
        let mac = try Identity.loadOrCreate(in: folder.appendingPathComponent("mac"))
        let phone = try Identity.loadOrCreate(in: folder.appendingPathComponent("phone"))
        func info(_ identity: Identity, _ port: UInt16) -> DeviceInfo {
            DeviceInfo(alias: "Test", deviceModel: nil, deviceType: "mobile", fingerprint: identity.fingerprint,
                       port: Int(port), protocol: "https")
        }
        me = info(phone, port)
        peer = Peer(info: info(mac, via ?? port), ip: "127.0.0.1")
        client = LocalSendClient(identity: phone)
        if trustClient { trusted.withLock { _ = $0.insert(phone.fingerprint) } }
        let (inbox, trusted, finished, macInfo) = (folder.appendingPathComponent("inbox"), trusted, finished, info(mac, port))
        var handlers = LocalSendServer.Handlers(
            info: { macInfo }, destination: { inbox }, peerSeen: { _ in }, ask: { _ in true }, text: { _, _ in },
            event: { if case .finished(_, let complete) = $0 { finished.withLock { $0 = complete } } },
            failed: { _ in }, allow: { id in trusted.withLock { $0.contains(id) } })
        handlers.trusted = handlers.allow
        handlers.photoFolder = { inbox }
        handlers.pair = { key, peer in
            guard key == "right" else { return false }
            trusted.withLock { _ = $0.insert(peer.id) }
            return true
        }
        server = LocalSendServer(handlers: handlers, resumeWindow: resumeWindow)
        try await server.start(port: port, identity: mac)
        // Any answer will do, even a 404. On a busy computer the port can take a while to open.
        for _ in 0..<100 {
            if (try? await client.post(peer, "ready", json: me, timeout: 1)) != nil { break }
            try await Task.sleep(for: .milliseconds(50))
        }
    }

    func randomFile(_ name: String, size: Int) throws -> URL {
        let url = folder.appendingPathComponent(name)
        var data = Data(count: size)
        data.withUnsafeMutableBytes { arc4random_buf($0.baseAddress, size) }
        try data.write(to: url)
        return url
    }
}

@Test func transferContinuesAfterADroppedConnection() async throws {
    let cutter = try Cutter(port: 53991, target: 53990, limit: 6_000_000)
    let fixture = try await Fixture(port: 53990, via: 53991)
    let file = try fixture.randomFile("video.bin", size: 20_000_000)
    let last = OSAllocatedUnfairLock(initialState: 0.0)
    try await fixture.client.send(OutgoingFile.from([file]), from: fixture.me, to: fixture.peer) { value in
        last.withLock { $0 = value }
    }
    #expect(cutter.wasCut)
    #expect(try Data(contentsOf: fixture.inbox.appendingPathComponent("video.bin")) == Data(contentsOf: file))
    #expect(try FileManager.default.contentsOfDirectory(atPath: fixture.inbox.path) == ["video.bin"])
    #expect(fixture.finished.withLock { $0 } == true)
    #expect(last.withLock { $0 } == 1)
}

@Test func cancellingRemovesOnlyTheHalfReceivedFile() async throws {
    let fixture = try await Fixture(port: 53992)
    let files = [try fixture.randomFile("small.bin", size: 1000), try fixture.randomFile("big.bin", size: 60_000_000)]
    let server = fixture.server
    let once = OSAllocatedUnfairLock(initialState: false)
    await #expect(throws: (any Error).self) {
        try await fixture.client.send(OutgoingFile.from(files), from: fixture.me, to: fixture.peer) { value in
            guard value > 0.05, once.withLock({ done in defer { done = true }; return !done }) else { return }
            Task { await server.cancelReceiving() }
        }
    }
    #expect(fixture.finished.withLock { $0 } == false)
    #expect(try FileManager.default.contentsOfDirectory(atPath: fixture.inbox.path) == ["small.bin"])
}

/// A phone killed between two files: its connection is gone and it never says /cancel.
@Test func aSenderThatNeverComesBackDoesNotHoldTheTransferOpen() async throws {
    let fixture = try await Fixture(port: 53994, resumeWindow: .seconds(1))
    let file = OutgoingFile.from([try fixture.randomFile("a.bin", size: 1000)])[0].info
    let request = PrepareUploadRequest(info: fixture.me, files: [file.id: file])
    let (_, status) = try await fixture.client.post(fixture.peer, "prepare-upload", json: request, timeout: 5)
    #expect(status == 200)
    #expect(fixture.finished.withLock { $0 } == nil)
    try await Task.sleep(for: .seconds(2))
    #expect(fixture.finished.withLock { $0 } == false)
}

@Test func pairingNeedsTheKeyOnScreen() async throws {
    let fixture = try await Fixture(port: 53993, trustClient: false)
    await #expect(throws: (any Error).self) { try await fixture.client.register(fixture.me, with: fixture.peer) }
    let wrong = try await fixture.client.pairForTesting(key: "wrong", me: fixture.me, peer: fixture.peer)
    #expect(wrong == 403)
    await #expect(throws: (any Error).self) { try await fixture.client.register(fixture.me, with: fixture.peer) }
    let right = try await fixture.client.pairForTesting(key: "right", me: fixture.me, peer: fixture.peer)
    #expect(right == 200)
    try await fixture.client.register(fixture.me, with: fixture.peer)
}

extension LocalSendClient {
    /// What the phone does after scanning; only Android pairs this way, so the Mac client has no public method for it.
    func pairForTesting(key: String, me: DeviceInfo, peer: Peer) async throws -> Int {
        try await post(peer, "pair", json: PairRequest(info: me, key: key), timeout: 5).1
    }
}
