// Phone screen and camera on the Mac over USB or Wi-Fi, using scrcpy and adb (Homebrew: `brew install scrcpy`).
// scrcpy opens a window with the phone's screen (or camera) and lets you use it with mouse and keyboard.
// Over Wi-Fi it uses Android's "Wireless debugging" (TLS, only computers paired with a code): the phone app turns it
// on by itself when it sees the Mac, and adb finds it via mDNS (Bonjour). Used by AppModel.
import Foundation

enum PhoneTools {
    enum ToolError: LocalizedError {
        case missing(String)
        case needsPairing
        case pairingNotOpen
        case failed(String)

        var errorDescription: String? {
            switch self {
            case .missing(let tool): String(localized: "\(tool) is missing: install it with \"brew install scrcpy\"")
            case .needsPairing:
                String(localized: """
                    Plug in the cable, or pair the phone over Wi-Fi from the NotchLink menu (one time only)
                    """)
            case .pairingNotOpen:
                String(localized: "On the phone, open Developer options → Wireless debugging → Pair with code")
            case .failed(let message): message
            }
        }
    }

    /// Path of a Homebrew tool; apps don't inherit the terminal's PATH.
    static func path(_ tool: String) -> String? {
        let candidates = ["/opt/homebrew/bin", "/usr/local/bin"].map { "\($0)/\(tool)" }
        return candidates.first { FileManager.default.isExecutableFile(atPath: $0) }
    }

    /// Opens the phone's screen, or its camera if `camera` is non-nil ("front" / "back").
    /// Prefers the cable, falling back to wireless debugging. Blocks for a few seconds: call off the main thread.
    /// Returns the scrcpy process, which stays alive while its window is open.
    static func open(ip: String?, title: String, camera: String? = nil) throws -> Process {
        guard let scrcpy = path("scrcpy") else { throw ToolError.missing("scrcpy") }
        let target = try connect(ip: ip)
        var args = [target, "--window-title", title, "--stay-awake"]
        if let camera {
            // No audio: with the camera, scrcpy would capture the phone's microphone, which is rarely wanted.
            args += ["--video-source=camera", "--camera-facing=\(camera)", "--no-audio",
                     "--camera-size=1920x1080"]
        }
        let process = Process()
        process.executableURL = URL(fileURLWithPath: scrcpy)
        process.arguments = args
        process.environment = environment()
        let errorPipe = Pipe()
        process.standardError = errorPipe
        process.standardOutput = FileHandle.nullDevice
        try process.run()
        // If scrcpy fails it does so right away (phone locked, debugging not authorized, camera busy…).
        Thread.sleep(forTimeInterval: 2.5)
        if !process.isRunning, process.terminationStatus != 0 {
            let text = String(decoding: errorPipe.fileHandleForReading.availableData, as: UTF8.self)
            let errorLine = text.split(separator: "\n").last { $0.contains("ERROR") }
            let message = errorLine.map(String.init) ?? String(localized: "scrcpy couldn't open the phone")
            throw ToolError.failed(message.replacingOccurrences(of: "ERROR: ", with: ""))
        }
        return process
    }

    /// Asks the phone, over USB or wireless debugging, to start NotchLink in the background. For when the system closed
    /// the app and it can't hear us over the network. Nothing opens on the phone's screen.
    /// Returns false if adb isn't installed or can't reach a phone. Blocks: call off the main thread.
    static func wake() -> Bool {
        if serials().isEmpty {
            // `connect` only succeeds with phones paired to this Mac.
            for address in mdnsAddresses(service: "_adb-tls-connect._tcp") { _ = try? adb(["connect", address]) }
        }
        let reachable = serials()
        // Phones without NotchLink ignore it.
        for serial in reachable {
            _ = try? adb(["-s", serial, "shell", "am", "broadcast", "-a", "ar.talarico.notchlink.WAKE",
                          "-n", "ar.talarico.notchlink/.BootReceiver"])
        }
        return !reachable.isEmpty
    }

    /// Pairs the Mac with the phone's wireless debugging using the 6-digit code shown by "Pair with code".
    /// Done once: the pairing survives a phone restart.
    static func pair(code: String) throws {
        // The phone advertises the pairing service over mDNS only while that screen is open.
        guard let address = mdnsAddresses(service: "_adb-tls-pairing._tcp").last else {
            throw ToolError.pairingNotOpen
        }
        let output = try adb(["pair", address, code])
        guard output.contains("Successfully paired") else {
            let reason = output.trimmingCharacters(in: .whitespacesAndNewlines)
            throw ToolError.failed(String(localized: "Couldn't pair, check the code: \(reason)"))
        }
    }

    /// Picks how to talk to the phone: `-d` if on USB, otherwise wireless debugging.
    private static func connect(ip: String?) throws -> String {
        if usbSerial() != nil { return "-d" }
        // The phone app turns on wireless debugging when it sees the Mac; it can take a few seconds to advertise.
        for _ in 0..<8 {
            if let serial = wirelessSerial(ip: ip) { return "--serial=\(serial)" }
            // mDNS remembers stale ports (they change every time it's turned on): try newest to oldest.
            for address in mdnsAddresses(service: "_adb-tls-connect._tcp", ip: ip).reversed() {
                let connectOutput = (try? adb(["connect", address])) ?? ""
                if connectOutput.contains("connected to"), wirelessSerial(ip: ip) != nil {
                    return "--serial=\(address)"
                }
            }
            Thread.sleep(forTimeInterval: 1)
        }
        throw ToolError.needsPairing
    }

    /// Serial of the phone connected by cable, if any.
    private static func usbSerial() -> String? {
        guard let list = try? adb(["devices", "-l"]) else { return nil }
        let usbLine = list.split(separator: "\n").first { $0.contains(" device ") && $0.contains("usb:") }
        return usbLine.map { String($0.split(separator: " ")[0]) }
    }

    /// Phone already connected over wireless debugging (adb sometimes connects by itself when it sees it via mDNS).
    private static func wirelessSerial(ip: String?) -> String? {
        serials().first { serial in
            serial.contains("_adb-tls-connect") || ip.map { serial.hasPrefix("\($0):") } ?? false
        }
    }

    /// Phones adb can talk to now, by cable or Wi-Fi.
    private static func serials() -> [String] {
        guard let list = try? adb(["devices"]) else { return [] }
        return list.split(separator: "\n").compactMap { line in
            let parts = line.split(separator: "\t")
            guard parts.count == 2, parts[1] == "device" else { return nil }
            // Old `adb tcpip` connections (port 5555, unencrypted) don't count.
            return parts[0].hasSuffix(":5555") ? nil : String(parts[0])
        }
    }

    /// "ip:port" addresses of an adb service advertised over mDNS (only the phone with that IP if given), in adb's order.
    private static func mdnsAddresses(service: String, ip: String? = nil) -> [String] {
        guard let list = try? adb(["mdns", "services"]) else { return [] }
        let serviceLines = list.split(separator: "\n").filter { $0.contains(service) }
        // The address is the last column of each line.
        let addresses = serviceLines.compactMap { line in
            line.split(whereSeparator: { $0 == " " || $0 == "\t" }).last.map(String.init)
        }
        guard let ip else { return addresses }
        return addresses.filter { $0.hasPrefix("\(ip):") }
    }

    @discardableResult
    private static func adb(_ args: [String]) throws -> String {
        guard let adb = path("adb") else { throw ToolError.missing("adb") }
        let process = Process()
        process.executableURL = URL(fileURLWithPath: adb)
        process.arguments = args
        process.environment = environment()
        let outputPipe = Pipe()
        process.standardOutput = outputPipe
        process.standardError = outputPipe
        try process.run()
        let data = outputPipe.fileHandleForReading.readDataToEndOfFile()
        process.waitUntilExit()
        return String(decoding: data, as: UTF8.self)
    }

    private static func environment() -> [String: String] {
        var environment = ProcessInfo.processInfo.environment
        environment["PATH"] = "/opt/homebrew/bin:/usr/local/bin:" + (environment["PATH"] ?? "/usr/bin:/bin")
        if let adb = path("adb") { environment["ADB"] = adb }  // scrcpy uses this adb instead of its own
        return environment
    }
}
