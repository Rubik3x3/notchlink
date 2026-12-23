// The phone's notifications of the last days, to find one that already left the notch. Kept in a file only this user can
// read. Owned by AppModel, shown by HistoryCard.
import Foundation
import LocalSendKit
import Observation

@MainActor @Observable
final class NotificationHistory {
    struct Entry: Codable, Equatable, Identifiable {
        var id = UUID()
        /// Android's key for the notification, to recognize a repeated one.
        var key: String?
        var app: String
        var title: String
        var text: String
        var date: Date
    }

    static let limit = 200
    static let days = 7

    /// Newest first.
    private(set) var entries: [Entry] = []
    /// The user wants a history. Turning it off deletes what was saved.
    var enabled: Bool {
        didSet {
            defaults.set(enabled, forKey: "keepHistory")
            if !enabled { clear() }
        }
    }

    private let file: URL
    private let defaults: UserDefaults

    init(file: URL = URL.applicationSupportDirectory.appending(path: "NotchLink/history.json"),
         defaults: UserDefaults = .standard) {
        self.file = file
        self.defaults = defaults
        enabled = defaults.object(forKey: "keepHistory") as? Bool ?? true
        if let data = try? Data(contentsOf: file) {
            entries = (try? JSONDecoder().decode([Entry].self, from: data)) ?? []
            dropOld()
        }
    }

    /// Saves a notification. Ignores the ones with a verification code, which shouldn't outlive their use, and updates
    /// that repeat what was already saved (Android posts the same notification again for any change).
    func add(_ notification: PhoneNotification, at date: Date = .now) {
        guard enabled, notification.code == nil else { return }
        let entry = Entry(key: notification.id, app: notification.app, title: notification.title,
                          text: notification.text, date: date)
        if let key = entry.key, let last = entries.first(where: { $0.key == key }),
           last.title == entry.title, last.text == entry.text { return }
        entries.insert(entry, at: 0)
        dropOld()
        save()
    }

    func clear() {
        entries = []
        try? FileManager.default.removeItem(at: file)
    }

    private func dropOld() {
        let oldest = Date.now.addingTimeInterval(-Double(Self.days) * 24 * 60 * 60)
        entries = Array(entries.filter { $0.date > oldest }.prefix(Self.limit))
    }

    private func save() {
        guard let data = try? JSONEncoder().encode(entries) else { return }
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: file, options: .atomic)
        try? FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: file.path)
    }
}
