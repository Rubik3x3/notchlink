// Remote control from the phone without streaming the screen: media keys (play, volume), lock and sleep.
// Also provides the Wi-Fi MAC address so the phone can wake the Mac (Wake-on-LAN).
// Used by AppModel when a NotchLinkMessage with a `command` arrives.
import AppKit
import ApplicationServices

enum RemoteControl {
    /// Runs a command from the phone. Returns an error to show in the notch, or nil on success.
    /// Commands: playpause, next, previous, volumeup, volumedown, mute, lock, sleep.
    static func run(_ command: String) -> String? {
        // System keys (NX_KEYTYPE_* codes from IOKit/hidsystem/ev_keymap.h).
        let media: [String: Int32] = ["playpause": 16, "next": 17, "previous": 18,
                                      "volumeup": 0, "volumedown": 1, "mute": 7]
        switch command {
        case "sleep":
            let process = Process()
            process.executableURL = URL(fileURLWithPath: "/usr/bin/pmset")
            process.arguments = ["sleepnow"]
            do {
                try process.run()
                return nil
            } catch {
                return String(localized: "Couldn't put the Mac to sleep")
            }
        case "lock":
            guard requestAccessibility() else { return accessibilityHint }
            // ⌃⌘Q: the macOS shortcut to lock the screen. 12 = the Q key.
            for down in [true, false] {
                let event = CGEvent(keyboardEventSource: nil, virtualKey: 12, keyDown: down)
                event?.flags = [.maskCommand, .maskControl]
                event?.post(tap: .cghidEventTap)
            }
            return nil
        default:
            guard let key = media[command] else { return nil }
            guard requestAccessibility() else { return accessibilityHint }
            for down in [true, false] {
                // "systemDefined" event, subtype 8: this is how the keyboard's volume and playback keys arrive,
                // and macOS shows its volume HUD as if the key had been pressed.
                let flags = NSEvent.ModifierFlags(rawValue: down ? 0xA00 : 0xB00)
                let data1 = Int((key << 16) | ((down ? 0xA : 0xB) << 8))
                let keyEvent = NSEvent.otherEvent(with: .systemDefined, location: .zero, modifierFlags: flags,
                                                  timestamp: 0, windowNumber: 0, context: nil, subtype: 8,
                                                  data1: data1, data2: -1)
                keyEvent?.cgEvent?.post(tap: .cghidEventTap)
            }
            return nil
        }
    }

    private static let accessibilityHint = String(localized: """
        Turn on NotchLink in System Settings → Privacy & Security → Accessibility
        """)

    /// true if the app can simulate key presses (Accessibility permission). If not, macOS shows the prompt and
    /// adds the app to the Accessibility list, switched off, so the user only has to enable it.
    @discardableResult
    static func requestAccessibility() -> Bool {
        let promptOption = kAXTrustedCheckOptionPrompt.takeUnretainedValue()
        return AXIsProcessTrustedWithOptions([promptOption: true] as CFDictionary)
    }

    /// Wi-Fi MAC address (en0) as "aa:bb:cc:dd:ee:ff", for Wake-on-LAN.
    static func wakeAddress() -> String? {
        var list: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&list) == 0 else { return nil }
        defer { freeifaddrs(list) }
        var cursor = list
        while let entry = cursor {
            let isWiFiLink = String(cString: entry.pointee.ifa_name) == "en0"
            if isWiFiLink, let address = entry.pointee.ifa_addr, address.pointee.sa_family == sa_family_t(AF_LINK) {
                return address.withMemoryRebound(to: sockaddr_dl.self, capacity: 1) { linkAddress -> String? in
                    var link = linkAddress.pointee
                    guard link.sdl_alen == 6 else { return nil }
                    // sdl_data holds the interface name first, then the 6 address bytes.
                    let macStart = Int(link.sdl_nlen)
                    let bytes = withUnsafeBytes(of: &link.sdl_data) { Array($0[macStart..<macStart + 6]) }
                    return bytes.map { String(format: "%02x", $0) }.joined(separator: ":")
                }
            }
            cursor = entry.pointee.ifa_next
        }
        return nil
    }
}
