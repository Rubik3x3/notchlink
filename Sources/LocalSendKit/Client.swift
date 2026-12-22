// LocalSend client: SENDS files and text to the phone and answers its announcements (/register).
// Presents the Mac's certificate (LocalSend 1.19 requires it) and only trusts the other side's certificate if its
// SHA-256 matches the fingerprint it announced. Used by AppModel.
import CryptoKit
import Foundation
import UniformTypeIdentifiers

public enum SendError: LocalizedError {
    case rejected, busy, pinRequired, http(Int)

    public var errorDescription: String? {
        switch self {
        case .rejected: String(localized: "Declined on the other device", bundle: .main)
        case .busy: String(localized: "The other device is busy with another transfer", bundle: .main)
        case .pinRequired:
            String(localized: "The other device requires a PIN: turn it off in LocalSend settings", bundle: .main)
        case .http(let code): String(localized: "The other device returned error \(code)", bundle: .main)
        }
    }
}

/// Something to send: a file on disk, or a text (`url` nil, text in `info.preview`).
public struct OutgoingFile: Sendable {
    public var info: FileInfo
    public var url: URL?

    /// Expands folders: each file inside keeps its relative path ("Folder/sub/a.jpg"), which LocalSend honors.
    public static func from(_ urls: [URL]) -> [OutgoingFile] {
        var outgoing: [OutgoingFile] = []
        for url in urls {
            let isFolder = (try? url.resourceValues(forKeys: [.isDirectoryKey]).isDirectory) == true
            guard isFolder else {
                outgoing.append(make(url, name: url.lastPathComponent))
                continue
            }
            // Paths inside the folder are made relative to the folder's parent, so the folder name is kept.
            let parentPath = url.deletingLastPathComponent().path + "/"
            let walker = FileManager.default.enumerator(at: url, includingPropertiesForKeys: [.isRegularFileKey],
                                                         options: [.skipsHiddenFiles])
            while let file = walker?.nextObject() as? URL {
                let isRegularFile = (try? file.resourceValues(forKeys: [.isRegularFileKey]).isRegularFile) == true
                guard isRegularFile else { continue }
                outgoing.append(make(file, name: String(file.path.dropFirst(parentPath.count))))
            }
        }
        return outgoing
    }

    public static func text(_ text: String) -> OutgoingFile {
        let id = UUID().uuidString
        let info = FileInfo(id: id, fileName: "\(id).txt", size: Int64(text.utf8.count),
                            fileType: "text/plain", preview: text)
        return OutgoingFile(info: info, url: nil)
    }

    private static func make(_ url: URL, name: String) -> OutgoingFile {
        let values = try? url.resourceValues(forKeys: [.fileSizeKey, .contentModificationDateKey])
        let mime = UTType(filenameExtension: url.pathExtension)?.preferredMIMEType ?? "application/octet-stream"
        let modified = values?.contentModificationDate.map { ISO8601DateFormatter().string(from: $0) }
        let info = FileInfo(id: UUID().uuidString, fileName: name, size: Int64(values?.fileSize ?? 0),
                            fileType: mime, metadata: FileMetadata(modified: modified))
        return OutgoingFile(info: info, url: url)
    }
}

public final class LocalSendClient: NSObject, URLSessionDelegate, @unchecked Sendable {
    private let identity: Identity
    private let lock = NSLock()
    private var pins: [String: String] = [:]  // host → expected fingerprint
    private lazy var session: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        // prepare-upload doesn't reply until the person taps "Accept" on the phone.
        config.timeoutIntervalForRequest = 120
        config.timeoutIntervalForResource = 24 * 60 * 60
        return URLSession(configuration: config, delegate: self, delegateQueue: nil)
    }()

    public init(identity: Identity) {
        self.identity = identity
    }

    /// Reply to an announcement: introduce ourselves over HTTP so the other side adds us to its list.
    /// Returns its full details (name, battery…). The fingerprint is the one verified by TLS.
    @discardableResult
    public func register(_ me: DeviceInfo, with peer: Peer) async throws -> DeviceInfo {
        let (data, status) = try await post(peer, "register", json: me, timeout: 5)
        guard status == 200 else { throw SendError.http(status) }
        var info = try JSONDecoder().decode(DeviceInfo.self, from: data)
        info.fingerprint = peer.info.fingerprint  // the TLS pin already verified this is the certificate
        return info
    }

    /// Runs a NotchLink command on the phone, such as "ring". LocalSend phones answer 404, which throws.
    public func command(_ message: NotchLinkMessage, to peer: Peer) async throws {
        let (_, status) = try await post(peer, "notchlink", json: message, timeout: 5)
        guard (200..<300).contains(status) else { throw SendError.http(status) }
    }

    /// Sends files or text. `progress` receives 0 to 1. If the calling task is cancelled, /cancel is sent to the other side.
    public func send(_ files: [OutgoingFile], from me: DeviceInfo, to peer: Peer,
                     progress: @escaping @Sendable (Double) -> Void) async throws {
        let filesById = Dictionary(uniqueKeysWithValues: files.map { ($0.info.id, $0.info) })
        let request = PrepareUploadRequest(info: me, files: filesById)
        let (data, status) = try await post(peer, "prepare-upload", json: request, timeout: 120)
        switch status {
        case 200: break
        case 204: progress(1); return  // text, or nothing to upload
        case 401: throw SendError.pinRequired
        case 403: throw SendError.rejected
        case 409, 429: throw SendError.busy
        default: throw SendError.http(status)
        }
        let answer = try JSONDecoder().decode(PrepareUploadResponse.self, from: data)
        let totalBytes = files.map(\.info.size).reduce(0, +)
        let counter = ProgressCounter(total: max(totalBytes, 1), report: progress)
        do {
            for file in files {
                // The other side may accept only some of the files.
                guard let url = file.url, let token = answer.files[file.info.id] else { continue }
                let query = ["sessionId": answer.sessionId, "fileId": file.info.id, "token": token]
                var offset: Int64? = 0
                while let start = offset {
                    counter.startFile(at: start)
                    do {
                        try await upload(url, size: file.info.size, from: start, to: peer, query: query, counter: counter)
                        offset = nil
                    } catch let error as URLError where error.code != .cancelled {
                        offset = try await resumeOffset(peer, query: query, after: error)
                    }
                }
                counter.finishFile(file.info.size)
            }
        } catch {
            // Tell the other side to release the session; if it doesn't answer, no harm done.
            let noBody = [String: String]()
            _ = try? await post(peer, "cancel", query: ["sessionId": answer.sessionId], json: noBody, timeout: 3)
            throw error
        }
        progress(1)
    }

    /// Uploads a file, skipping the first `start` bytes if part of it already arrived.
    private func upload(_ url: URL, size: Int64, from start: Int64, to peer: Peer, query: [String: String],
                        counter: ProgressCounter) async throws {
        var query = query
        query["resume"] = "1"
        if start > 0 { query["offset"] = String(start) }
        // The timeout counts time without progress, so a dead connection is noticed soon enough to resume.
        var request = URLRequest(url: peer.url("upload", query: query), timeoutInterval: 20)
        request.httpMethod = "POST"
        request.setValue("application/octet-stream", forHTTPHeaderField: "Content-Type")
        pin(peer)
        let response: URLResponse
        if start == 0 {
            (_, response) = try await session.upload(for: request, fromFile: url, delegate: counter)
        } else {
            guard let stream = InputStream(url: url) else { throw CocoaError(.fileReadUnknown) }
            stream.setProperty(NSNumber(value: start), forKey: .fileCurrentOffsetKey)
            request.httpBodyStream = stream
            request.setValue(String(size - start), forHTTPHeaderField: "Content-Length")
            (_, response) = try await session.data(for: request, delegate: counter)
        }
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard code == 200 else { throw SendError.http(code) }
    }

    /// After a dropped connection, asks how much of the file arrived; nil if it was all of it. Tries for half a minute,
    /// enough for Wi-Fi to come back, and then throws `error`. LocalSend apps can't resume, so there it throws at once.
    private func resumeOffset(_ peer: Peer, query: [String: String], after error: URLError) async throws -> Int64? {
        for _ in 0..<10 {
            var request = URLRequest(url: peer.url("resume", query: query), timeoutInterval: 5)
            request.httpMethod = "GET"
            pin(peer)
            if let (data, response) = try? await session.data(for: request) {
                guard (response as? HTTPURLResponse)?.statusCode == 200,
                      let answer = try? JSONDecoder().decode(ResumeResponse.self, from: data) else { throw error }
                return answer.done ? nil : answer.offset
            }
            try await Task.sleep(for: .seconds(3))
        }
        throw error
    }

    func post<T: Encodable>(_ peer: Peer, _ endpoint: String, query: [String: String] = [:], json: T,
                                    timeout: TimeInterval) async throws -> (Data, Int) {
        var request = URLRequest(url: peer.url(endpoint, query: query), timeoutInterval: timeout)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONEncoder().encode(json)
        pin(peer)
        do {
            let (data, response) = try await session.data(for: request)
            return (data, (response as? HTTPURLResponse)?.statusCode ?? 0)
        } catch let error as URLError where error.code == .clientCertificateRequired {
            // URLSession reads a 403 as "wrong client certificate" and hides the answer. Here it just means "no".
            return (Data(), 403)
        }
    }

    private func pin(_ peer: Peer) {
        lock.withLock { pins[peer.ip] = peer.info.fingerprint }
    }

    public func urlSession(_ session: URLSession, didReceive challenge: URLAuthenticationChallenge,
                           completionHandler: @escaping (URLSession.AuthChallengeDisposition, URLCredential?) -> Void) {
        let space = challenge.protectionSpace
        switch space.authenticationMethod {
        case NSURLAuthenticationMethodServerTrust:
            // Self-signed certificate: no authority can validate it, so compare against the announced fingerprint.
            guard let trust = space.serverTrust,
                  let certificates = SecTrustCopyCertificateChain(trust) as? [SecCertificate],
                  let leaf = certificates.first,
                  let expected = lock.withLock({ pins[space.host] })
            else { return completionHandler(.cancelAuthenticationChallenge, nil) }
            let matches = Identity.fingerprint(of: leaf).caseInsensitiveCompare(expected) == .orderedSame
            guard matches else { return completionHandler(.cancelAuthenticationChallenge, nil) }
            completionHandler(.useCredential, URLCredential(trust: trust))
        case NSURLAuthenticationMethodClientCertificate:
            let credential = URLCredential(identity: identity.secIdentity, certificates: nil, persistence: .forSession)
            completionHandler(.useCredential, credential)
        default:
            completionHandler(.performDefaultHandling, nil)
        }
    }
}

/// Sums what was sent across all files into a single 0 to 1 progress.
private final class ProgressCounter: NSObject, URLSessionTaskDelegate, @unchecked Sendable {
    private let total: Int64
    private let report: @Sendable (Double) -> Void
    private var finished: Int64 = 0
    /// Bytes of the current file that had arrived before this connection.
    private var resumed: Int64 = 0

    init(total: Int64, report: @escaping @Sendable (Double) -> Void) {
        self.total = total
        self.report = report
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didSendBodyData bytesSent: Int64,
                    totalBytesSent: Int64, totalBytesExpectedToSend: Int64) {
        report(min(Double(finished + resumed + totalBytesSent) / Double(total), 1))
    }

    func startFile(at offset: Int64) {
        resumed = offset
    }

    func finishFile(_ size: Int64) {
        finished += size
        resumed = 0
    }
}
