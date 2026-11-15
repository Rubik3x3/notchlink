// LocalSend HTTPS server: RECEIVES files and text from the phone.
// Serves /register (discovery), /prepare-upload (the request; the UI asks whether to accept),
// /upload (each file's bytes, straight to disk) and /cancel. Started by AppModel.
import CryptoKit
import Foundation
import Network

/// Incoming file request, so the UI can ask "Accept?".
public struct IncomingRequest: Sendable {
    public let sender: Peer
    public let files: [FileInfo]
    public var totalSize: Int64 { files.reduce(0) { $0 + $1.size } }
}

public enum ReceiveEvent: Sendable {
    case progress(received: Int64, total: Int64)
    /// `complete` is false if the sender cancelled or the connection dropped; `saved` are the files that did
    /// arrive.
    case finished(saved: [URL], complete: Bool)
}

public actor LocalSendServer {
    /// What the server needs from the app. All are called off the main thread.
    public struct Handlers: Sendable {
        public var info: @Sendable () -> DeviceInfo
        public var destination: @Sendable () -> URL
        public var peerSeen: @Sendable (Peer) -> Void
        /// Ask the user; true = accept.
        public var ask: @Sendable (IncomingRequest) async -> Bool
        public var text: @Sendable (String, Peer) -> Void
        public var event: @Sendable (ReceiveEvent) -> Void
        public var failed: @Sendable (String) -> Void
        /// Whether to serve the device with this fingerprint (its TLS certificate's, not the one the JSON claims).
        public var allow: @Sendable (String) -> Bool
        /// NotchLink message (notification or command). The Peer carries the certificate's fingerprint.
        public var notchlink: @Sendable (NotchLinkMessage, Peer) -> Void = { _, _ in }

        public init(info: @escaping @Sendable () -> DeviceInfo,
                    destination: @escaping @Sendable () -> URL,
                    peerSeen: @escaping @Sendable (Peer) -> Void,
                    ask: @escaping @Sendable (IncomingRequest) async -> Bool,
                    text: @escaping @Sendable (String, Peer) -> Void,
                    event: @escaping @Sendable (ReceiveEvent) -> Void,
                    failed: @escaping @Sendable (String) -> Void,
                    allow: @escaping @Sendable (String) -> Bool = { _ in true }) {
            self.info = info
            self.destination = destination
            self.peerSeen = peerSeen
            self.ask = ask
            self.text = text
            self.event = event
            self.failed = failed
            self.allow = allow
        }
    }

    private struct Session {
        let id: String
        let senderIP: String
        let files: [String: (info: FileInfo, token: String)]
        let total: Int64
        var started: Set<String> = []
        var done: Set<String> = []
        var saved: [URL] = []
        var received: Int64 = 0
        var reported: Int64 = 0
    }

    private struct Reply {
        var status: Int
        var body = Data()
        var keepAlive = true
    }

    private let handlers: Handlers
    private var listener: NWListener?
    private var session: Session?
    private var asking = false

    public init(handlers: Handlers) {
        self.handlers = handlers
    }

    public func start(port: UInt16, identity: Identity) throws {
        let tls = NWProtocolTLS.Options()
        let tlsOptions = tls.securityProtocolOptions
        sec_protocol_options_set_local_identity(tlsOptions, sec_identity_create(identity.secIdentity)!)
        sec_protocol_options_set_min_tls_protocol_version(tlsOptions, .TLSv12)
        // Require a certificate from the connecting side: its fingerprint is the sender's real identity
        // (the JSON can be faked). Any certificate is accepted here because they are self-signed;
        // `handlers.allow` decides who gets through, by fingerprint.
        sec_protocol_options_set_peer_authentication_required(tlsOptions, true)
        sec_protocol_options_set_verify_block(tlsOptions, { _, _, complete in complete(true) }, .global())
        let parameters = NWParameters(tls: tls)
        parameters.allowLocalEndpointReuse = true
        let listener = try NWListener(using: parameters, on: NWEndpoint.Port(rawValue: port)!)
        let failed = handlers.failed
        listener.stateUpdateHandler = { state in
            if case .failed(let error) = state {
                // Line continuation keeps the localization key identical to the one on a single line.
                failed(String(localized: """
                    Port \(Int(port)) is in use (\(String(describing: error))). \
                    Quit LocalSend or any other app using it, then reopen NotchLink.
                    """, bundle: .main))
            }
        }
        listener.newConnectionHandler = { [weak self] connection in
            connection.start(queue: .global())
            Task { await self?.serve(connection) }
        }
        listener.start(queue: .global())
        self.listener = listener
    }

    private func serve(_ connection: NWConnection) async {
        defer { connection.cancel() }
        let ip = Self.ip(of: connection)
        let reader = HTTPReader { try await connection.receiveChunk() }
        do {
            while let head = try await reader.readHead() {
                // TLS handshake is done: without a certificate or permission, nothing is answered (not even /info).
                guard let sender = Self.fingerprint(of: connection), handlers.allow(sender) else {
                    try await connection.sendAll(HTTPResponse.encode(status: 403, body: Data(), keepAlive: false))
                    return
                }
                let reply = await route(head, reader, ip, sender)
                let clientWantsClose = head.headers["connection"]?.lowercased() == "close"
                let keepAlive = reply.keepAlive && reader.bodyFinished && !clientWantsClose
                let response = HTTPResponse.encode(status: reply.status, body: reply.body, keepAlive: keepAlive)
                try await connection.sendAll(response)
                if !keepAlive { return }
            }
        } catch {}
    }

    /// SHA-256 fingerprint of the certificate the other side presented in the TLS handshake.
    private static func fingerprint(of connection: NWConnection) -> String? {
        let metadata = connection.metadata(definition: NWProtocolTLS.definition)
        guard let tlsMetadata = metadata as? NWProtocolTLS.Metadata else { return nil }
        var leafCertificate: SecCertificate?
        sec_protocol_metadata_access_peer_certificate_chain(tlsMetadata.securityProtocolMetadata) { certificate in
            if leafCertificate == nil { leafCertificate = sec_certificate_copy_ref(certificate).takeRetainedValue() }
        }
        guard let leafCertificate else { return nil }
        return Identity.fingerprint(of: leafCertificate)
    }

    private func route(_ head: HTTPRequestHead, _ reader: HTTPReader, _ ip: String, _ sender: String) async -> Reply {
        let api = "/api/localsend/v2/"
        guard head.path.hasPrefix(api) else { return Reply(status: 404, keepAlive: false) }
        switch (head.method, String(head.path.dropFirst(api.count))) {
        case ("POST", "register"):
            guard var info: DeviceInfo = await json(reader, limit: 64 * 1024) else {
                return Reply(status: 400, keepAlive: false)
            }
            info.fingerprint = sender
            handlers.peerSeen(Peer(info: info, ip: ip))
            return Reply(status: 200, body: encode(handlers.info()))
        case ("POST", "notchlink"):
            guard let message: NotchLinkMessage = await json(reader, limit: 64 * 1024) else {
                return Reply(status: 400, keepAlive: false)
            }
            // Only the fingerprint matters to the receiver; the other fields are placeholders.
            let info = DeviceInfo(alias: "", deviceModel: nil, deviceType: "mobile", fingerprint: sender,
                                  port: nil, protocol: nil)
            handlers.notchlink(message, Peer(info: info, ip: ip))
            return Reply(status: 204)
        case ("GET", "info"):
            return Reply(status: 200, body: encode(handlers.info()))
        case ("POST", "prepare-upload"):
            return await prepare(reader, ip, sender)
        case ("POST", "upload"):
            return await upload(head.query, reader, ip)
        case ("POST", "cancel"):
            _ = try? await reader.readBody(limit: 64 * 1024)
            if let current = session, current.id == head.query["sessionId"], current.senderIP == ip {
                end(complete: false)
            }
            return Reply(status: 200)
        default:
            return Reply(status: 404, keepAlive: false)
        }
    }

    private func prepare(_ reader: HTTPReader, _ ip: String, _ fingerprint: String) async -> Reply {
        // 64 MB: requests carry the file list and sometimes thumbnails in `preview`.
        guard let request: PrepareUploadRequest = await json(reader, limit: 64 << 20), !request.files.isEmpty
        else { return Reply(status: 400, keepAlive: false) }
        var info = request.info
        info.fingerprint = fingerprint  // identity comes from the certificate, not from what the request says
        let sender = Peer(info: info, ip: ip)
        handlers.peerSeen(sender)
        let files = Array(request.files.values)
        // A text message arrives as a single text/plain with the content in preview: nothing to upload.
        if files.count == 1, let text = files[0].preview, files[0].fileType.hasPrefix("text/") {
            handlers.text(text, sender)
            return Reply(status: 204)
        }
        // If the same sender asks again, its previous session was left dangling (dropped without /cancel).
        if let previous = session, previous.senderIP == ip { end(complete: false) }
        guard session == nil, !asking else { return Reply(status: 409) }
        asking = true
        let accepted = await handlers.ask(IncomingRequest(sender: sender, files: files))
        asking = false
        guard accepted else { return Reply(status: 403) }
        var filesWithTokens: [String: (info: FileInfo, token: String)] = [:]
        for file in files { filesWithTokens[file.id] = (file, UUID().uuidString) }
        let totalSize = files.reduce(0) { $0 + $1.size }
        let newSession = Session(id: UUID().uuidString, senderIP: ip, files: filesWithTokens, total: totalSize)
        session = newSession
        handlers.event(.progress(received: 0, total: newSession.total))
        let tokens = filesWithTokens.mapValues { $0.token }
        return Reply(status: 200, body: encode(PrepareUploadResponse(sessionId: newSession.id, files: tokens)))
    }

    private func upload(_ query: [String: String], _ reader: HTTPReader, _ ip: String) async -> Reply {
        guard let current = session, current.id == query["sessionId"], current.senderIP == ip,
              let fileId = query["fileId"], let entry = current.files[fileId], entry.token == query["token"],
              !current.started.contains(fileId)
        else { return Reply(status: 403, keepAlive: false) }
        session?.started.insert(fileId)

        // No `await` between picking the name and creating the file: the actor guarantees two uploads never
        // pick the same one.
        let destination = uniqueDestination(for: entry.info.fileName, in: handlers.destination())
        let handle: FileHandle
        do {
            let folder = destination.deletingLastPathComponent()
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            let created = FileManager.default.createFile(atPath: destination.path, contents: nil)
            guard created else { throw CocoaError(.fileWriteUnknown) }
            handle = try FileHandle(forWritingTo: destination)
        } catch {
            return Reply(status: 500, keepAlive: false)
        }

        var hasher = SHA256()
        do {
            while let chunk = try await reader.nextBodyChunk() {
                guard session?.id == current.id else { throw CancellationError() }  // cancelled mid-upload
                try handle.write(contentsOf: chunk)
                hasher.update(data: chunk)
                addProgress(chunk.count)
            }
            try handle.close()
        } catch {
            try? handle.close()
            try? FileManager.default.removeItem(at: destination)
            // Connection dropped mid-file: close the session so it doesn't block the next ones.
            if session?.id == current.id { end(complete: false) }
            return Reply(status: 500, keepAlive: false)
        }
        guard session?.id == current.id else {
            try? FileManager.default.removeItem(at: destination)
            return Reply(status: 409)
        }

        var status = 200
        let actualHash = hexString(hasher.finalize())
        let hashMismatch = entry.info.sha256.map { actualHash.caseInsensitiveCompare($0) != .orderedSame } ?? false
        if hashMismatch {
            try? FileManager.default.removeItem(at: destination)
            status = 422
        } else {
            if let modifiedText = entry.info.metadata?.modified, let date = Self.parseDate(modifiedText) {
                try? FileManager.default.setAttributes([.modificationDate: date], ofItemAtPath: destination.path)
            }
            session?.saved.append(destination)
        }
        session?.done.insert(fileId)
        if let updated = session, updated.done.count == updated.files.count { end(complete: true) }
        return Reply(status: status)
    }

    private func addProgress(_ byteCount: Int) {
        guard var current = session else { return }
        current.received += Int64(byteCount)
        // Report every ~0.5 % so the UI isn't flooded with thousands of events.
        let reportStep = max(current.total / 200, 1)
        let isDue = current.received - current.reported >= reportStep || current.received >= current.total
        if isDue {
            current.reported = current.received
            handlers.event(.progress(received: current.received, total: current.total))
        }
        session = current
    }

    private func end(complete: Bool) {
        guard let finishedSession = session else { return }
        session = nil
        handlers.event(.finished(saved: finishedSession.saved, complete: complete))
    }

    private func json<T: Decodable>(_ reader: HTTPReader, limit: Int) async -> T? {
        guard let data = try? await reader.readBody(limit: limit) else { return nil }
        return try? JSONDecoder().decode(T.self, from: data)
    }

    private func encode<T: Encodable>(_ value: T) -> Data {
        (try? JSONEncoder().encode(value)) ?? Data()
    }

    static func ip(of connection: NWConnection) -> String {
        guard case .hostPort(let host, _) = connection.endpoint else { return "" }
        var address = "\(host)"
        if let percent = address.firstIndex(of: "%") { address = String(address[..<percent]) }  // "192.168.0.5%en0"
        if address.hasPrefix("::ffff:") { address.removeFirst(7) }  // IPv4 seen as IPv6
        return address
    }

    static func parseDate(_ text: String) -> Date? {
        let formatter = ISO8601DateFormatter()
        if let date = formatter.date(from: text) { return date }
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return formatter.date(from: text)
    }
}

extension NWConnection {
    /// Next bytes received, or nil when the other side closed.
    func receiveChunk() async throws -> Data? {
        try await withCheckedThrowingContinuation { continuation in
            receive(minimumIncompleteLength: 1, maximumLength: 1 << 20) { data, _, isComplete, error in
                if let error {
                    continuation.resume(throwing: error)
                } else if let data, !data.isEmpty {
                    continuation.resume(returning: data)
                } else {
                    continuation.resume(returning: isComplete ? nil : Data())
                }
            }
        }
    }

    func sendAll(_ data: Data) async throws {
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            send(content: data, completion: .contentProcessed { error in
                if let error { continuation.resume(throwing: error) } else { continuation.resume() }
            })
        }
    }
}
