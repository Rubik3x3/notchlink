// Minimal HTTP/1.1 for the LocalSend server: reads requests (body by Content-Length or "chunked")
// from any byte source, and builds responses. Used by LocalSendServer; tested without a network.
import Foundation

public struct HTTPRequestHead: Sendable {
    public var method: String
    public var path: String
    public var query: [String: String]
    /// Keys are lowercased.
    public var headers: [String: String]
}

public enum HTTPError: Error {
    case malformed, tooLarge, closed
}

/// Reads HTTP requests one after another (keep-alive) from `source`, which returns bytes or nil when the
/// connection closes.
/// Usage: `while let head = try await reader.readHead() { while let chunk = try await reader.nextBodyChunk() {…} }`.
/// The body is delivered in chunks so large files can be saved without holding them entirely in memory.
public final class HTTPReader {
    private let source: () async throws -> Data?
    private var buffer = Data()

    private enum Body {
        case done
        case length(Int)
        /// Bytes left in the current chunk; 0 = the next chunk's size line still has to be read.
        case chunked(Int)
    }
    private var body = Body.done

    public init(source: @escaping () async throws -> Data?) {
        self.source = source
    }

    /// true once the whole body of the current request has been consumed (required to read the next one on the
    /// same connection).
    public var bodyFinished: Bool {
        if case .done = body { return true }
        return false
    }

    /// Reads the next request's head. Returns nil if the connection closed cleanly before one started.
    public func readHead(maxSize: Int = 64 * 1024) async throws -> HTTPRequestHead? {
        let separator = Data("\r\n\r\n".utf8)
        while true {
            if let separatorRange = buffer.range(of: separator) {
                let raw = buffer[..<separatorRange.lowerBound]
                buffer = Data(buffer[separatorRange.upperBound...])
                let head = try Self.parse(String(decoding: raw, as: UTF8.self))
                body = try Self.bodyKind(head)
                return head
            }
            if buffer.count > maxSize { throw HTTPError.tooLarge }
            guard let data = try await source() else {
                if buffer.isEmpty { return nil }
                throw HTTPError.closed
            }
            buffer.append(data)
        }
    }

    /// Next chunk of the current request's body, or nil when finished.
    public func nextBodyChunk() async throws -> Data? {
        switch body {
        case .done:
            return nil
        case .length(let left):
            let data = try await take(upTo: left)
            body = data.count == left ? .done : .length(left - data.count)
            return data
        case .chunked(var left):
            if left == 0 {
                let line = try await readLine()
                // The size may be followed by extensions after a ";" (ignored).
                let sizeField = line.split(separator: ";", maxSplits: 1).first ?? ""
                let sizeText = sizeField.trimmingCharacters(in: .whitespaces)
                guard let size = Int(sizeText, radix: 16), size >= 0 else { throw HTTPError.malformed }
                if size == 0 {
                    // Skip the optional trailers up to the empty line.
                    while try await !readLine().isEmpty {}
                    body = .done
                    return nil
                }
                left = size
            }
            let data = try await take(upTo: left)
            left -= data.count
            if left == 0 {
                // Each chunk ends in CRLF, so the rest of that line must be empty.
                let rest = try await readLine()
                if !rest.isEmpty { throw HTTPError.malformed }
            }
            body = .chunked(left)
            return data
        }
    }

    /// Reads the whole body (for JSON). Fails if it exceeds `limit` bytes.
    public func readBody(limit: Int) async throws -> Data {
        var out = Data()
        while let chunk = try await nextBodyChunk() {
            guard out.count + chunk.count <= limit else { throw HTTPError.tooLarge }
            out.append(chunk)
        }
        return out
    }

    private func fill() async throws {
        guard let data = try await source() else { throw HTTPError.closed }
        buffer.append(data)
    }

    private func take(upTo maxBytes: Int) async throws -> Data {
        while buffer.isEmpty { try await fill() }
        if buffer.count <= maxBytes {
            defer { buffer = Data() }
            return buffer
        }
        let part = Data(buffer.prefix(maxBytes))
        buffer = Data(buffer.dropFirst(maxBytes))
        return part
    }

    private func readLine() async throws -> String {
        let crlf = Data("\r\n".utf8)
        while true {
            if let crlfRange = buffer.range(of: crlf) {
                let line = String(decoding: buffer[..<crlfRange.lowerBound], as: UTF8.self)
                buffer = Data(buffer[crlfRange.upperBound...])
                return line
            }
            if buffer.count > 8 * 1024 { throw HTTPError.tooLarge }
            try await fill()
        }
    }

    static func parse(_ text: String) throws -> HTTPRequestHead {
        let lines = text.components(separatedBy: "\r\n")
        let requestLine = lines[0].split(separator: " ")  // "METHOD /path?query HTTP/1.1"
        guard requestLine.count == 3, let components = URLComponents(string: String(requestLine[1])) else {
            throw HTTPError.malformed
        }
        var headers: [String: String] = [:]
        for line in lines.dropFirst() {
            guard let colon = line.firstIndex(of: ":") else { continue }
            let name = line[..<colon].trimmingCharacters(in: .whitespaces).lowercased()
            let value = line[line.index(after: colon)...].trimmingCharacters(in: .whitespaces)
            headers[name] = value
        }
        var query: [String: String] = [:]
        for item in components.queryItems ?? [] { query[item.name] = item.value ?? "" }
        return HTTPRequestHead(method: String(requestLine[0]), path: components.path, query: query, headers: headers)
    }

    private static func bodyKind(_ head: HTTPRequestHead) throws -> Body {
        let transferEncoding = head.headers["transfer-encoding"]?.lowercased() ?? ""
        if transferEncoding.contains("chunked") { return .chunked(0) }
        guard let value = head.headers["content-length"] else { return .done }
        guard let length = Int(value), length >= 0 else { throw HTTPError.malformed }
        return length == 0 ? .done : .length(length)
    }
}

public enum HTTPResponse {
    /// Bytes of a complete response. An empty `body` sends no Content-Type.
    public static func encode(status: Int, body: Data = Data(), keepAlive: Bool = true) -> Data {
        var head = "HTTP/1.1 \(status) \(reason(status))\r\nContent-Length: \(body.count)\r\n"
        if !body.isEmpty { head += "Content-Type: application/json\r\n" }
        head += keepAlive ? "Connection: keep-alive\r\n\r\n" : "Connection: close\r\n\r\n"
        return Data(head.utf8) + body
    }

    static func reason(_ status: Int) -> String {
        switch status {
        case 200: "OK"
        case 204: "No Content"
        case 400: "Bad Request"
        case 401: "Unauthorized"
        case 403: "Forbidden"
        case 404: "Not Found"
        case 409: "Conflict"
        case 422: "Unprocessable Entity"
        default: "Error"
        }
    }
}

/// Path where a received file is saved inside `dir`.
/// `fileName` comes from the other device: it may carry subfolders ("Photos/a.jpg") but must never escape
/// `dir`, so "..", "." and leading slashes are dropped. If it already exists, appends " (1)", " (2)"… like Finder.
public func uniqueDestination(for fileName: String, in dir: URL, fileManager: FileManager = .default) -> URL {
    var parts = fileName.replacingOccurrences(of: "\\", with: "/")
        .split(separator: "/")
        .map { $0.replacingOccurrences(of: ":", with: "_") }  // ":" is a path separator in old macOS APIs
        .filter { $0 != "." && $0 != ".." && !$0.trimmingCharacters(in: .whitespaces).isEmpty }
    if parts.isEmpty { parts = ["file"] }
    let folder = parts.dropLast().reduce(dir) { $0.appendingPathComponent($1, isDirectory: true) }
    let name = parts.last!
    let base = (name as NSString).deletingPathExtension
    let ext = (name as NSString).pathExtension
    var candidate = folder.appendingPathComponent(name)
    var copyNumber = 1
    while fileManager.fileExists(atPath: candidate.path) {
        let numberedName = ext.isEmpty ? "\(base) (\(copyNumber))" : "\(base) (\(copyNumber)).\(ext)"
        candidate = folder.appendingPathComponent(numberedName)
        copyNumber += 1
    }
    return candidate
}
