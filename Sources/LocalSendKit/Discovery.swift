// LocalSend discovery over UDP multicast (224.0.0.167:53317): announces the Mac and listens for the phones'
// announcements. Uses BSD sockets to join the group on ALL interfaces (Wi-Fi, hotspot, USB tethering),
// not just the default outbound one. Used by AppModel.
import Darwin
import Foundation
import os

/// For debugging: `log stream --predicate 'subsystem == "ar.talarico.notchlink"'`.
let log = Logger(subsystem: "ar.talarico.notchlink", category: "discovery")

public final class MulticastDiscovery: @unchecked Sendable {
    public static let group = "224.0.0.167"

    /// Called (on a background queue) with each announcement received and the sender's IP. Includes our own.
    public var onMessage: (@Sendable (DeviceInfo, String) -> Void)?

    /// Called (on a background queue) after each announcement. false: macOS blocked it, because the Local Network
    /// permission is off or not answered yet.
    public var onAnnounced: (@Sendable (Bool) -> Void)?

    private let port: UInt16
    private let queue = DispatchQueue(label: "notchlink.discovery")
    private var fd: Int32 = -1
    private var source: DispatchSourceRead?

    public init(port: UInt16 = defaultPort) {
        self.port = port
    }

    public func start() throws {
        let fd = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP)
        guard fd >= 0 else { throw POSIXError(POSIXErrorCode(rawValue: errno) ?? .EIO) }
        var yes: Int32 = 1
        let size = socklen_t(MemoryLayout<Int32>.size)
        // REUSEPORT: lets another LocalSend app listen on the same multicast port at the same time.
        setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &yes, size)
        setsockopt(fd, SOL_SOCKET, SO_REUSEPORT, &yes, size)
        var addr = sockaddr_in()
        addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = port.bigEndian
        addr.sin_addr.s_addr = INADDR_ANY
        let addrSize = socklen_t(MemoryLayout<sockaddr_in>.size)
        let bound = withUnsafePointer(to: &addr) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { bind(fd, $0, addrSize) }
        }
        guard bound == 0 else {
            let code = errno
            close(fd)
            throw POSIXError(POSIXErrorCode(rawValue: code) ?? .EIO)
        }
        self.fd = fd
        joinGroup()
        let source = DispatchSource.makeReadSource(fileDescriptor: fd, queue: queue)
        source.setEventHandler { [weak self] in self?.receive() }
        source.resume()
        self.source = source
    }

    /// Sends `info` to the group on every interface. Rejoins the group in case a new interface appeared
    /// (e.g. USB tethering was turned on).
    public func announce(_ info: DeviceInfo) {
        guard let data = try? JSONEncoder().encode(info) else { return }
        queue.async { [self] in
            guard fd >= 0 else { return }
            joinGroup()
            var dest = sockaddr_in()
            dest.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
            dest.sin_family = sa_family_t(AF_INET)
            dest.sin_port = port.bigEndian
            dest.sin_addr.s_addr = inet_addr(Self.group)
            let destSize = socklen_t(MemoryLayout<sockaddr_in>.size)
            var allowed = true
            for var iface in Self.interfaces() {
                setsockopt(fd, IPPROTO_IP, IP_MULTICAST_IF, &iface, socklen_t(MemoryLayout<in_addr>.size))
                data.withUnsafeBytes { buffer in
                    withUnsafePointer(to: &dest) {
                        $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                            let sent = sendto(fd, buffer.baseAddress, buffer.count, 0, $0, destSize)
                            if sent < 0 {
                                if errno == EHOSTUNREACH { allowed = false }
                                log.error("announcement not sent: \(String(cString: strerror(errno)), privacy: .public)")
                            }
                        }
                    }
                }
            }
            onAnnounced?(allowed)
        }
    }

    private func joinGroup() {
        for iface in Self.interfaces() {
            var mreq = ip_mreq(imr_multiaddr: in_addr(s_addr: inet_addr(Self.group)), imr_interface: iface)
            // Fails with EADDRINUSE if we had already joined on that interface: harmless.
            setsockopt(fd, IPPROTO_IP, IP_ADD_MEMBERSHIP, &mreq, socklen_t(MemoryLayout<ip_mreq>.size))
        }
    }

    private func receive() {
        var buffer = [UInt8](repeating: 0, count: 65536)
        var from = sockaddr_in()
        var len = socklen_t(MemoryLayout<sockaddr_in>.size)
        let byteCount = buffer.withUnsafeMutableBytes { raw in
            withUnsafeMutablePointer(to: &from) {
                $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                    recvfrom(fd, raw.baseAddress, raw.count, 0, $0, &len)
                }
            }
        }
        guard byteCount > 0 else { return }
        guard let info = try? JSONDecoder().decode(DeviceInfo.self, from: Data(buffer[0..<byteCount])) else { return }
        var ip = [CChar](repeating: 0, count: Int(INET_ADDRSTRLEN))
        var addr = from.sin_addr
        inet_ntop(AF_INET, &addr, &ip, socklen_t(INET_ADDRSTRLEN))
        log.debug("announcement from \(info.alias, privacy: .public) at \(String(cString: ip), privacy: .public)")
        onMessage?(info, String(cString: ip))
    }

    /// This Mac's addresses on every network it is on, as text ("192.168.0.5"). For the pairing code.
    public static func addresses() -> [String] {
        interfaces().map { String(cString: inet_ntoa($0)) }
    }

    /// This Mac's addresses on a VPN such as Tailscale, which macOS shows as a "utun" interface; nil if there is none.
    public static func vpnAddresses() -> [String]? {
        let addresses = interfaces(named: "utun").map { String(cString: inet_ntoa($0)) }
        return addresses.isEmpty ? nil : addresses
    }

    /// IPv4 addresses of active multicast-capable interfaces (no loopback) whose name starts with `prefix`.
    static func interfaces(named prefix: String = "") -> [in_addr] {
        var list: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&list) == 0 else { return [] }
        defer { freeifaddrs(list) }
        var out: [in_addr] = []
        var cursor = list
        while let entry = cursor {
            let flags = Int32(entry.pointee.ifa_flags)
            let isUsable = flags & IFF_UP != 0 && flags & IFF_MULTICAST != 0 && flags & IFF_LOOPBACK == 0
            if isUsable, String(cString: entry.pointee.ifa_name).hasPrefix(prefix),
               let address = entry.pointee.ifa_addr, address.pointee.sa_family == sa_family_t(AF_INET) {
                out.append(address.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { $0.pointee.sin_addr })
            }
            cursor = entry.pointee.ifa_next
        }
        return out
    }
}
