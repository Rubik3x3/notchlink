// Phone notifications waiting for their turn in the notch, so one doesn't hide the previous. Used by AppModel.
import LocalSendKit

struct NotificationQueue {
    private(set) var items: [PhoneNotification] = []
    /// The one to show now.
    var current: PhoneNotification? { items.first }

    /// Adds `notification` at the end. An update of one already here (same id, e.g. another message in the same chat)
    /// replaces it in place. Past 20, the oldest waiting one is dropped.
    mutating func add(_ notification: PhoneNotification) {
        if let id = notification.id, let index = items.firstIndex(where: { $0.id == id }) {
            items[index] = notification
            return
        }
        items.append(notification)
        if items.count > 20 { items.remove(at: 1) }
    }

    /// Done with the current one.
    mutating func next() {
        if !items.isEmpty { items.removeFirst() }
    }

    /// It was dismissed or read on the phone.
    mutating func remove(id: String) {
        items.removeAll { $0.id == id }
    }
}
