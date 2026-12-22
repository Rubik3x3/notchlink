// Files at hand in the notch: what arrived lately and the phone's latest photos. Survives a relaunch. Owned by
// AppModel, shown by ShelfView.
import AppKit
import LocalSendKit
import Observation
import Vision

@MainActor @Observable
final class Shelf {
    private static let key = "shelf"
    private static let limit = 12

    /// Newest first.
    private(set) var files: [URL] {
        didSet { UserDefaults.standard.set(files.map(\.path), forKey: Self.key) }
    }

    /// The phone's latest photos live here, not in Downloads, until the user drags or saves them somewhere.
    nonisolated static let photoFolder = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
        .appendingPathComponent("NotchLink/Photos")

    init() {
        Self.deleteOldPhotos()
        let saved = UserDefaults.standard.stringArray(forKey: Self.key) ?? []
        files = saved.filter { FileManager.default.fileExists(atPath: $0) }.map { URL(fileURLWithPath: $0) }
    }

    /// Puts `new` at the front, in the order given.
    func add(_ new: [URL]) {
        files = Array((new + files.filter { !new.contains($0) }).prefix(Self.limit))
    }

    /// Takes a file off the shelf. It isn't deleted.
    func remove(_ url: URL) {
        files.removeAll { $0 == url }
    }

    /// Forgets files that were moved or deleted. Call it before showing the shelf.
    func refresh() {
        let existing = files.filter { FileManager.default.fileExists(atPath: $0.path) }
        if existing != files { files = existing }
    }

    static func isPhoto(_ url: URL) -> Bool { url.path.hasPrefix(photoFolder.path) }

    private static func deleteOldPhotos() {
        let manager = FileManager.default
        let photos = try? manager.contentsOfDirectory(at: photoFolder, includingPropertiesForKeys: [.creationDateKey])
        for photo in photos ?? [] {
            let created = (try? photo.resourceValues(forKeys: [.creationDateKey]))?.creationDate ?? .distantPast
            if Date.now.timeIntervalSince(created) > 7 * 24 * 60 * 60 { try? manager.removeItem(at: photo) }
        }
    }
}

/// Quick things to do with a received file without opening it. Used by the shelf's menu and the buttons in the island.
enum FileActions {
    static func isImage(_ url: URL) -> Bool {
        (try? url.resourceValues(forKeys: [.contentTypeKey]).contentType?.conforms(to: .image)) ?? false
    }

    /// Copies the files so ⌘V works in Finder, chats and editors. A single image is also copied as a picture.
    @MainActor static func copy(_ urls: [URL]) {
        let pasteboard = NSPasteboard.general
        pasteboard.clearContents()
        // One item with both forms: an app takes the file or the picture, never both.
        if urls.count == 1, isImage(urls[0]), let tiff = NSImage(contentsOf: urls[0])?.tiffRepresentation {
            let item = NSPasteboardItem()
            item.setString(urls[0].absoluteString, forType: .fileURL)
            item.setData(tiff, forType: .tiff)
            pasteboard.writeObjects([item])
        } else {
            pasteboard.writeObjects(urls as [NSURL])
        }
    }

    /// Text recognized in an image, on this Mac, line by line; "" if there is none. Slow: call it off the main thread.
    static func text(in image: URL) -> String {
        let request = VNRecognizeTextRequest()
        request.automaticallyDetectsLanguage = true
        try? VNImageRequestHandler(url: image).perform([request])
        return (request.results ?? []).compactMap { $0.topCandidates(1).first?.string }.joined(separator: "\n")
    }

    /// Copies a file to Downloads without overwriting anything. Returns where it ended up.
    static func saveToDownloads(_ url: URL) throws -> URL {
        let downloads = FileManager.default.urls(for: .downloadsDirectory, in: .userDomainMask)[0]
        let destination = uniqueDestination(for: url.lastPathComponent, in: downloads)
        try FileManager.default.copyItem(at: url, to: destination)
        return destination
    }
}
