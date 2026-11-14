// Tests for the HTTP parser (Content-Length and chunked bodies, keep-alive) and for file name sanitizing.
import Foundation
import Testing
@testable import LocalSendKit

/// Source that delivers `text` in pieces of `size` bytes, as it would arrive over the network.
private func reader(_ text: String, size: Int) -> HTTPReader {
    var rest = Data(text.utf8)
    return HTTPReader {
        guard !rest.isEmpty else { return nil }
        let part = rest.prefix(size)
        rest = Data(rest.dropFirst(size))
        return Data(part)
    }
}

private func body(_ httpReader: HTTPReader) async throws -> String {
    String(decoding: try await httpReader.readBody(limit: 1 << 20), as: UTF8.self)
}

@Test(arguments: [1, 3, 1000])
func contentLengthAndKeepAlive(size: Int) async throws {
    let requests = "POST /api/localsend/v2/upload?sessionId=s1&fileId=a%20b HTTP/1.1\r\nContent-Length: 5\r\n\r\nhello"
        + "GET /api/localsend/v2/info HTTP/1.1\r\nHost: x\r\n\r\n"
    let httpReader = reader(requests, size: size)
    let first = try #require(try await httpReader.readHead())
    #expect(first.method == "POST")
    #expect(first.path == "/api/localsend/v2/upload")
    #expect(first.query == ["sessionId": "s1", "fileId": "a b"])
    #expect(try await body(httpReader) == "hello")
    #expect(httpReader.bodyFinished)
    let second = try #require(try await httpReader.readHead())
    #expect(second.path == "/api/localsend/v2/info")
    #expect(second.headers["host"] == "x")
    #expect(try await body(httpReader) == "")
    #expect(try await httpReader.readHead() == nil)
}

@Test(arguments: [1, 4, 1000])
func chunkedBody(size: Int) async throws {
    let request = "POST /x HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n"
        + "5;ext=1\r\nhello\r\nB\r\n, chunked!!\r\n0\r\nX-Trailer: y\r\n\r\n"
    let httpReader = reader(request, size: size)
    _ = try #require(try await httpReader.readHead())
    #expect(try await body(httpReader) == "hello, chunked!!")
    #expect(try await httpReader.readHead() == nil)
}

@Test func truncatedBodyThrows() async throws {
    let httpReader = reader("POST /x HTTP/1.1\r\nContent-Length: 10\r\n\r\nabc", size: 100)
    _ = try #require(try await httpReader.readHead())
    await #expect(throws: HTTPError.self) { try await httpReader.readBody(limit: 100) }
}

@Test func bodyOverLimitThrows() async throws {
    let httpReader = reader("POST /x HTTP/1.1\r\nContent-Length: 10\r\n\r\n0123456789", size: 100)
    _ = try #require(try await httpReader.readHead())
    await #expect(throws: HTTPError.self) { try await httpReader.readBody(limit: 5) }
}

@Test func destinationStaysInsideFolderAndAvoidsOverwrite() throws {
    let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
    defer { try? FileManager.default.removeItem(at: dir) }

    func saved(_ name: String) -> String { uniqueDestination(for: name, in: dir).path }
    func inside(_ path: String) -> String { dir.appendingPathComponent(path).path }
    #expect(saved("../../etc/passwd") == inside("etc/passwd"))
    #expect(saved("/abs/a.jpg") == inside("abs/a.jpg"))
    #expect(uniqueDestination(for: "..", in: dir).lastPathComponent == "file")
    #expect(saved("Fotos\\b.png") == inside("Fotos/b.png"))

    FileManager.default.createFile(atPath: dir.appendingPathComponent("a.jpg").path, contents: nil)
    FileManager.default.createFile(atPath: dir.appendingPathComponent("a (1).jpg").path, contents: nil)
    #expect(uniqueDestination(for: "a.jpg", in: dir).lastPathComponent == "a (2).jpg")
}
