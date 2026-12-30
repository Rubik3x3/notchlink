// What NotchLink needs to know about macOS that has no public API: who is viewing this Mac through Screen Sharing and
// which settings are on. Reads the output of system tools. Used by AppModel.
import ApplicationServices
import Foundation
import LocalSendKit

/// What is enabled on the Mac. SetupView shows each one with a button to turn it on.
struct Setup: Equatable {
    /// Accessibility: the phone controls music, volume and lock by simulating key presses.
    var accessibility = true
    /// Screen Sharing (VNC on port 5900): the phone views and controls the Mac.
    var screenSharing = true
    /// "Wake for network access" (womp): the phone wakes the sleeping Mac.
    var wakeOnLAN = true
    /// Homebrew's scrcpy: window with the phone's screen and camera.
    var scrcpy = true
    /// Tailscale is connected: the phone and the Mac find each other from different networks.
    var tailscale = true
}

enum SystemStatus {
    /// Current settings. Blocks: call it off the main thread.
    static func setup() -> Setup {
        let isListeningOnVNCPort = output("/usr/sbin/netstat", ["-anp", "tcp"]).split(separator: "\n").contains {
            $0.contains(".5900 ") && $0.contains("LISTEN")
        }
        let isWakeForNetworkOn = output("/usr/bin/pmset", ["-g"]).split(separator: "\n").contains {
            $0.split(separator: " ") == ["womp", "1"]
        }
        return Setup(accessibility: AXIsProcessTrusted(), screenSharing: isListeningOnVNCPort,
                     wakeOnLAN: isWakeForNetworkOn, scrcpy: PhoneTools.path("scrcpy") != nil,
                     tailscale: MulticastDiscovery.vpnAddresses()?.contains(where: isTailscale) == true)
    }

    /// Tailscale gives out addresses from 100.64.0.0 to 100.127.255.255. Other VPNs work too, but many can't reach
    /// the phone, so only this one counts as set up.
    static func isTailscale(_ address: String) -> Bool {
        let parts = address.split(separator: ".").compactMap { Int($0) }
        return parts.count == 4 && parts[0] == 100 && (64...127).contains(parts[1])
    }

    /// IPs viewing this Mac through Screen Sharing. Cheap when there are none, which is nearly always: macOS only runs
    /// `screensharingd` while someone is connected. Blocks: call it off the main thread.
    static func viewers() -> Set<String> {
        guard isRunning("screensharingd") else { return [] }
        return parseViewers(output("/usr/sbin/netstat", ["-anp", "tcp"]))
    }

    /// From `netstat -anp tcp` output: remote IPs of ESTABLISHED connections to local port 5900.
    static func parseViewers(_ netstat: String) -> Set<String> {
        var ips = Set<String>()
        for line in netstat.split(separator: "\n") {
            // Columns: proto, recv-q, send-q, local (ip.port), remote (ip.port), state.
            let columns = line.split(separator: " ")
            guard columns.count >= 6, columns[5] == "ESTABLISHED", columns[3].hasSuffix(".5900") else { continue }
            let remote = columns[4]
            guard let lastDot = remote.lastIndex(of: ".") else { continue }
            ips.insert(String(remote[..<lastDot]))
        }
        return ips
    }

    /// Whether a process with this name exists, whoever owns it. Asks the kernel, without starting `ps`.
    static func isRunning(_ name: String) -> Bool {
        var query = [CTL_KERN, KERN_PROC, KERN_PROC_ALL]
        var size = 0
        guard sysctl(&query, 3, nil, &size, nil, 0) == 0 else { return false }
        // Some room for processes started between the two calls.
        var processes = [kinfo_proc](repeating: kinfo_proc(), count: size / MemoryLayout<kinfo_proc>.stride + 32)
        size = processes.count * MemoryLayout<kinfo_proc>.stride
        guard sysctl(&query, 3, &processes, &size, nil, 0) == 0 else { return false }
        return processes.prefix(size / MemoryLayout<kinfo_proc>.stride).contains { process in
            withUnsafeBytes(of: process.kp_proc.p_comm) { bytes in
                String(decoding: bytes.prefix { $0 != 0 }, as: UTF8.self) == name
            }
        }
    }

    /// Output of a system tool, or "" if it couldn't run.
    private static func output(_ tool: String, _ args: [String]) -> String {
        let process = Process()
        process.executableURL = URL(fileURLWithPath: tool)
        process.arguments = args
        let pipe = Pipe()
        process.standardOutput = pipe
        guard (try? process.run()) != nil else { return "" }
        let data = pipe.fileHandleForReading.readDataToEndOfFile()
        process.waitUntilExit()
        return String(decoding: data, as: UTF8.self)
    }
}
