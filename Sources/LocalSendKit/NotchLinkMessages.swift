// NotchLink's own extension to LocalSend: what the two apps say to each other besides files. LocalSend apps never
// call these endpoints. Field names are shared with the Android app (NotificationForwarder, Server, PairLink).
import Foundation

/// Body of POST /notchlink. From the phone: a notification, a call, or a remote-control command for the Mac (see
/// RemoteControl). From the Mac: `ring`, `stopring`, `scan`, `silence`, `reply` or `dismiss`.
public struct NotchLinkMessage: Codable, Sendable {
    public var notification: PhoneNotification?
    public var call: PhoneCall?
    public var command: String?
    /// Notification the command is about (`reply`, `dismiss`).
    public var id: String?
    /// What to answer (`reply`).
    public var text: String?

    public init(command: String, id: String? = nil, text: String? = nil) {
        self.command = command
        self.id = id
        self.text = text
    }
}

/// A notification from the phone, shown in the notch.
public struct PhoneNotification: Codable, Equatable, Sendable {
    /// Android's key for it. The same key again means the notification was updated.
    public var id: String?
    public var app: String
    public var title: String
    public var text: String
    /// Verification code the phone found in the text, if any.
    public var code: String?
    /// The app lets you answer from the notification, as chats do.
    public var canReply: Bool?
}

/// A phone call. Sent with `ringing` true when it comes in and false once it is answered, declined or missed.
public struct PhoneCall: Codable, Equatable, Sendable {
    public var id: String
    /// Contact name or number, as the phone shows it.
    public var name: String
    public var ringing: Bool
}

/// What the Mac's QR code says. The phone scans it, checks the Mac's certificate against `fingerprint` and proves it
/// saw the code by sending `key` back, so one scan makes both sides trust each other.
public struct PairLink: Equatable, Sendable {
    public var addresses: [String]
    public var fingerprint: String
    /// One-time secret: it only works while the code is on screen.
    public var key: String

    /// New link with a random 128-bit key.
    public init(addresses: [String], fingerprint: String) {
        self.addresses = addresses
        self.fingerprint = fingerprint
        // SystemRandomNumberGenerator is cryptographically secure on Apple platforms.
        key = hexString((0..<16).map { _ in UInt8.random(in: 0...255) })
    }

    /// Text for the QR code: `notchlink:pair?ip=…&fp=…&key=…`, with every address the Mac has.
    public var text: String {
        let addressItems = addresses.map { "ip=\($0)" }.joined(separator: "&")
        return "notchlink:pair?\(addressItems)&fp=\(fingerprint)&key=\(key)"
    }
}

struct PairRequest: Codable {
    var info: DeviceInfo
    var key: String
}

/// Answer to GET /resume: how much of a file arrived before the connection dropped.
struct ResumeResponse: Codable {
    var offset: Int64
    var done: Bool
}
