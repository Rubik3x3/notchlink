// JSON types of the LocalSend v2 protocol (https://github.com/localsend/protocol).
// Used by the server (receive), the client (send) and multicast discovery.
import Foundation

/// Protocol version we announce; the same as LocalSend 1.19.
public let protocolVersion = "2.2"
public let defaultPort: UInt16 = 53317

/// How a device introduces itself: in the multicast announcement, in /register and inside prepare-upload.
public struct DeviceInfo: Codable, Hashable, Sendable {
    public var alias: String
    public var version: String
    public var deviceModel: String?
    /// mobile | desktop | web | headless | server. Only used to pick the icon.
    public var deviceType: String?
    /// Over HTTPS this is the SHA-256 (uppercase hex) of the device's TLS certificate.
    /// Used to recognize devices, ignore ourselves and verify who we connect to.
    public var fingerprint: String
    public var port: Int?
    public var `protocol`: String?
    public var download: Bool?
    /// true in the initial announcement (asks others to reply), false in the replies.
    public var announce: Bool?
    /// NotchLink extension (LocalSend ignores unknown fields): phone battery in % and whether it is charging.
    public var battery: Int?
    public var charging: Bool?
    /// NotchLink extension: the Mac's displays as [x, y, width, height, scale] in points, with the origin at the
    /// top left of the whole desktop (scale 2 = Retina). The phone uses them to show one display at a time over VNC.
    public var screens: [[Double]]?
    /// NotchLink extension: the Mac's Wi-Fi MAC address, to wake it with Wake-on-LAN.
    public var wake: String?
    /// NotchLink extension: its addresses on a VPN such as Tailscale, where it can be reached from another network.
    public var vpn: [String]?

    public init(alias: String, version: String = protocolVersion, deviceModel: String?, deviceType: String?,
                fingerprint: String, port: Int?, protocol: String?, download: Bool? = false, announce: Bool? = nil) {
        self.alias = alias
        self.version = version
        self.deviceModel = deviceModel
        self.deviceType = deviceType
        self.fingerprint = fingerprint
        self.port = port
        self.protocol = `protocol`
        self.download = download
        self.announce = announce
    }
}

public struct FileMetadata: Codable, Hashable, Sendable {
    public var modified: String?
    public var accessed: String?
    public init(modified: String?, accessed: String? = nil) {
        self.modified = modified
        self.accessed = accessed
    }
}

/// A file in a transfer. Text messages travel as a text/plain file with the text in `preview`.
public struct FileInfo: Codable, Hashable, Sendable {
    public var id: String
    public var fileName: String
    public var size: Int64
    public var fileType: String
    public var sha256: String?
    public var preview: String?
    public var metadata: FileMetadata?
    /// NotchLink extension: a photo of a page, which the Mac turns into a PDF with the others of the transfer.
    public var scan: Bool?

    public init(id: String, fileName: String, size: Int64, fileType: String,
                sha256: String? = nil, preview: String? = nil, metadata: FileMetadata? = nil) {
        self.id = id
        self.fileName = fileName
        self.size = size
        self.fileType = fileType
        self.sha256 = sha256
        self.preview = preview
        self.metadata = metadata
    }
}

public struct PrepareUploadRequest: Codable, Sendable {
    public var info: DeviceInfo
    public var files: [String: FileInfo]
}

public struct PrepareUploadResponse: Codable, Sendable {
    public var sessionId: String
    /// fileId → token to send when uploading that file.
    public var files: [String: String]
}

/// A device found on the network, with the IP we saw it from.
public struct Peer: Identifiable, Hashable, Sendable {
    public var info: DeviceInfo
    public var ip: String

    public init(info: DeviceInfo, ip: String) {
        self.info = info
        self.ip = ip
    }

    public var id: String { info.fingerprint }
    public var isMobile: Bool { info.deviceType == "mobile" }

    /// false if we reach it through a VPN: it may be far away.
    public var isNearby: Bool { !(info.vpn ?? []).contains(ip) }

    /// The same device at each address it may answer at: where it was last seen, then its VPN.
    public var everywhere: [Peer] {
        // Only a few: each one that doesn't answer costs a wait.
        let others = (info.vpn ?? []).filter { $0 != ip && inet_addr($0) != INADDR_NONE }.prefix(4)
        return [self] + others.map { Peer(info: info, ip: $0) }
    }

    /// URL of an endpoint of this device's v2 API, e.g. `url("prepare-upload")`.
    public func url(_ endpoint: String, query: [String: String] = [:]) -> URL {
        var components = URLComponents()
        components.scheme = info.protocol ?? "https"
        components.host = ip.contains(":") ? "[\(ip)]" : ip  // IPv6 goes in brackets in a URL
        components.port = info.port ?? Int(defaultPort)
        components.path = "/api/localsend/v2/\(endpoint)"
        if !query.isEmpty {
            let sortedQuery = query.sorted { $0.key < $1.key }
            components.queryItems = sortedQuery.map { URLQueryItem(name: $0.key, value: $0.value) }
        }
        return components.url!
    }
}

/// Hex of a hash/bytes, as LocalSend uses for the fingerprint.
func hexString<S: Sequence>(_ bytes: S) -> String where S.Element == UInt8 {
    bytes.map { String(format: "%02X", $0) }.joined()
}
