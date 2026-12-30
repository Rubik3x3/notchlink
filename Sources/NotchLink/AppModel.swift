// App state: discovered devices, what the island shows, and the actions (send, accept, cancel).
// Ties LocalSendKit (server, client, discovery) to the UI. Created by NotchLinkApp and read by the views.
import AppKit
import SwiftUI
import LocalSendKit
import Network
import Observation
import os

private let log = Logger(subsystem: "ar.talarico.notchlink", category: "app")

@MainActor @Observable
final class AppModel {
    /// What the island shows. `idle` = tucked behind the notch (expands on mouse hover).
    enum Island {
        case idle
        case choose([URL])
        case incoming(IncomingRequest)
        case transfer(Transfer)
        /// `partial`: the transfer was cut short and `files` are the ones that did arrive; the user keeps or deletes them.
        case done(title: String, detail: String?, files: [URL], partial: Bool = false)
        case text(String, from: String)
        /// The QR code to pair a phone.
        case pairing(PairLink)
        case notification(PhoneNotification)
        case call(PhoneCall)
        /// This phone is ringing because the Mac asked it to.
        case ringing(Peer)
        /// The notifications of the last days.
        case history
        /// The timer: choose how long, what is left, or that it went off. The state is in `countdown`.
        case timer
        /// The phone's latest photo or screenshot.
        case photo(URL)
        case failure(String)
        /// Notice with its own icon (e.g. phone battery low).
        case notice(icon: String, title: String, detail: String)

        /// Identifies the state type, ignoring fast-changing data (progress), so only real state changes animate.
        var kind: String {
            switch self {
            case .idle: "idle"
            case .choose: "choose"
            case .incoming: "incoming"
            case .transfer: "transfer"
            case .done: "done"
            case .text: "text"
            case .pairing: "pairing"
            case .notification(let notification): "notification-\(notification.id ?? notification.title)"
            case .call: "call"
            case .ringing: "ringing"
            case .history: "history"
            case .timer: "timer"
            case .photo(let url): "photo-\(url.lastPathComponent)"
            case .failure: "failure"
            case .notice: "notice"
            }
        }
    }

    struct Transfer {
        var title: String
        var sending: Bool
        var progress: Double {
            didSet { updated = .now }
        }
        var totalBytes: Int64
        var started = Date.now
        private var updated = Date.now

        init(title: String, sending: Bool, progress: Double, totalBytes: Int64) {
            self.title = title
            self.sending = sending
            self.progress = progress
            self.totalBytes = totalBytes
        }

        /// Nothing has moved for a while: the other device left the network or its app was closed. It may come back.
        var stalled: Bool { progress > 0 && Date.now.timeIntervalSince(updated) > 5 }

        /// Bytes per second since the start; nil in the first moments, while the figure is still unreliable.
        var speed: Double? {
            let elapsed = Date.now.timeIntervalSince(started)
            guard elapsed > 0.5, progress > 0 else { return nil }
            return progress * Double(totalBytes) / elapsed
        }

        var secondsLeft: Double? {
            guard let speed, speed > 0 else { return nil }
            return (1 - progress) * Double(totalBytes) / speed
        }
    }

    private(set) var island = Island.idle
    private(set) var peers: [Peer] = []
    let shelf = Shelf()
    let history = NotificationHistory()
    let countdown = Countdown()
    let shortcuts = Shortcuts()
    /// Brief alert in the "ears" of the closed island (like iPhone Live Activities).
    struct Pulse: Equatable {
        enum Trailing: Equatable { case dot(Color), text(String, Color) }
        var icon: String
        var tint: Color = .white
        var trailing: Trailing
    }
    private(set) var pulse: Pulse?
    /// Phone screen or camera windows currently open (a red dot shows in the notch while any exist).
    private(set) var live: [String] = []
    /// The mouse is over the island (set by IslandPanel).
    var hovering = false {
        didSet {
            if hovering, !oldValue {
                shelf.refresh()
                reconnect()
            }
            // Notices don't auto-dismiss while hovered; they close as soon as the mouse leaves.
            guard oldValue, !hovering, !writing else { return }
            if pinned { return unpin() }
            switch island {
            case .done, .text, .photo, .notification, .history: advance()
            case .timer where !countdown.ringing: advance()
            default: if overdue { advance() }
            }
        }
    }
    /// Opened with the keyboard: stays open without the mouse on it.
    private(set) var pinned = false
    /// Files are being dragged over the island.
    var dragging = false
    /// Files are being dragged out of the island: it stays open until they are dropped.
    var draggingOut = false
    /// The reply field has the keyboard: the notification stays until it is sent or left.
    var writing = false {
        didSet {
            guard writing != oldValue else { return }
            onWriting?(writing)
            if !writing, !hovering, case .notification = island { scheduleDismiss(after: 2) }
        }
    }
    /// Lets IslandPanel take and give back the keyboard.
    var onWriting: ((Bool) -> Void)?
    var notch = NotchGeometry.current()
    var autoAccept = UserDefaults.standard.bool(forKey: "autoAccept") {
        didSet { UserDefaults.standard.set(autoAccept, forKey: "autoAccept") }
    }
    /// Fingerprints of devices whose transfers are accepted without asking ("Always").
    private(set) var trusted = Set(UserDefaults.standard.stringArray(forKey: "trusted") ?? []) {
        didSet { updateAllowed() }
    }

    var expanded: Bool {
        switch island {
        case .idle, .transfer: hovering || pinned || dragging || draggingOut
        default: true
        }
    }

    private let alias = Host.current().localizedName ?? "Mac"
    private var identity: Identity?
    private var server: LocalSendServer?
    private var client: LocalSendClient?
    private let discovery = MulticastDiscovery()
    private let network = NWPathMonitor()
    private var lastSeen: [String: Date] = [:]
    /// Direct calls in a row each device failed to answer (see `checkPeers`).
    private var misses: [String: Int] = [:]
    private var lastWake = Date.distantPast
    private var decision: CheckedContinuation<Bool, Never>?
    private var sendTask: Task<Void, Never>?
    private var dismissTask: Task<Void, Never>?
    /// What is on screen ran out of time while the mouse held it open: it closes when the mouse leaves.
    private var overdue = false
    private var pulseTask: Task<Void, Never>?
    private var timerSilence: Task<Void, Never>?
    private var receivingFrom = ""
    private var receivingCount = 0
    /// The user cancelled the transfer being received, so its end isn't an error.
    private var receiveCancelled = false
    /// What is being received are photos of pages, to turn into a PDF.
    private var receivingScan = false
    private(set) var notifications = NotificationQueue()
    private(set) var callSilenced = false

    /// Private mode: only trusted devices are served, and the network announcement carries no name or model.
    /// Everyone else can neither see nor send anything.
    var privateMode = UserDefaults.standard.object(forKey: "privateMode") as? Bool ?? true {
        didSet {
            UserDefaults.standard.set(privateMode, forKey: "privateMode")
            updateAllowed()
        }
    }
    /// Copies for the server, which runs off the main thread. `allowed`: nil = serve everyone.
    private let allowed = OSAllocatedUnfairLock<Set<String>?>(initialState: nil)
    private let trustedCopy = OSAllocatedUnfairLock<Set<String>>(initialState: [])

    private func updateAllowed() {
        let (current, limit) = (trusted, privateMode ? trusted : nil)
        trustedCopy.withLock { $0 = current }
        allowed.withLock { $0 = limit }
    }

    /// What goes out over multicast, readable by anyone on the network: no personal data in private mode.
    private var announcement: DeviceInfo {
        guard privateMode else { return me }
        return DeviceInfo(alias: "Mac", deviceModel: nil, deviceType: "desktop", fingerprint: me.fingerprint,
                          port: Int(defaultPort), protocol: "https")
    }

    var me: DeviceInfo {
        var info = DeviceInfo(alias: alias, deviceModel: Self.model, deviceType: "desktop",
                              fingerprint: identity?.fingerprint ?? "", port: Int(defaultPort), protocol: "https")
        info.screens = Self.screenLayout()
        info.wake = RemoteControl.wakeAddress()
        info.vpn = MulticastDiscovery.vpnAddresses()
        return info
    }

    /// What the server returns on /register; refreshed when displays change and on each announcement.
    private let published = OSAllocatedUnfairLock<DeviceInfo?>(initialState: nil)

    /// Marketing name and chip, such as "MacBook Air M4", shown under this Mac's name on the phone. Read once from
    /// system_profiler (hw.model only gives a code like "Mac16,12") and cached, because the call takes about
    /// half a second.
    private static let model: String = {
        if let cached = UserDefaults.standard.string(forKey: "macModel") { return cached }
        let process = Process()
        process.executableURL = URL(fileURLWithPath: "/usr/sbin/system_profiler")
        process.arguments = ["-json", "SPHardwareDataType"]
        let pipe = Pipe()
        process.standardOutput = pipe
        guard (try? process.run()) != nil else { return "Mac" }
        let data = pipe.fileHandleForReading.readDataToEndOfFile()
        process.waitUntilExit()
        guard let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let hardwareList = json["SPHardwareDataType"] as? [[String: Any]],
              let hardware = hardwareList.first,
              let name = hardware["machine_name"] as? String else { return "Mac" }
        let chipType = hardware["chip_type"] as? String ?? ""
        let chip = chipType.replacingOccurrences(of: "Apple ", with: "")
        let model = chip.isEmpty ? name : "\(name) \(chip)"
        UserDefaults.standard.set(model, forKey: "macModel")
        return model
    }()

    /// Displays in points with their scale factor, origin at the top left of the whole desktop. macOS measures from
    /// the bottom of the main display, hence the Y flip.
    private static func screenLayout() -> [[Double]] {
        let desktop = NSScreen.screens.reduce(CGRect.null) { $0.union($1.frame) }
        return NSScreen.screens.map { screen in
            let frame = screen.frame
            return [frame.minX - desktop.minX, desktop.maxY - frame.maxY, frame.width, frame.height,
                    screen.backingScaleFactor]
        }
    }

    /// Starts looking for the phone and listening to it. The first time, macOS asks for the Local Network permission here.
    func start() {
        guard identity == nil else { return }
        do {
            let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            let identity = try Identity.loadOrCreate(in: support.appendingPathComponent("NotchLink"))
            self.identity = identity
            client = LocalSendClient(identity: identity)
            updateAllowed()
            startServer(identity)
            discovery.onMessage = { [weak self] info, ip in
                Task { @MainActor in self?.announcement(info, from: ip) }
            }
            discovery.onAnnounced = { [weak self] allowed in Task { @MainActor in self?.localNetwork = allowed } }
            try discovery.start()
        } catch {
            show(.failure(error.localizedDescription))
            return
        }
        // Phones only reply when someone announces, so announce often to keep the list fresh.
        Task { [weak self] in
            while let self {
                self.announce()
                await self.checkPeers()
                try? await Task.sleep(for: .seconds(20))
            }
        }
        // After boot or wake, Wi-Fi takes a few seconds: the first announcement goes out with no network and the next
        // only 20 s later. Announcing as soon as a network appears cuts that down to the connection time.
        network.pathUpdateHandler = { [weak self] path in
            guard path.status == .satisfied else { return }
            Task { @MainActor in self?.reconnect() }
        }
        network.start(queue: .main)
        Task { [weak self] in
            while let self {
                self.updateViewers(await Task.detached { SystemStatus.viewers() }.value)
                try? await Task.sleep(for: .seconds(3))
            }
        }
        shortcuts.onPress = { [weak self] in self?.perform($0) }
        shortcuts.resume()
    }

    private func startServer(_ identity: Identity) {
        let me = self.me
        published.withLock { $0 = me }
        NotificationCenter.default.addObserver(forName: NSApplication.didChangeScreenParametersNotification, object: nil,
                                               queue: .main) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self else { return }
                let refreshed = self.me
                self.published.withLock { $0 = refreshed }
            }
        }
        let downloads = FileManager.default.urls(for: .downloadsDirectory, in: .userDomainMask)[0]
        var handlers = LocalSendServer.Handlers(
            info: { [published] in published.withLock { $0 } ?? me },
            destination: { downloads },
            peerSeen: { [weak self] peer in Task { @MainActor in self?.seen(peer) } },
            ask: { [weak self] request in await self?.ask(request) ?? false },
            text: { [weak self] text, peer in Task { @MainActor in self?.received(text: text, from: peer) } },
            event: { [weak self] event in Task { @MainActor in self?.receiveEvent(event) } },
            failed: { [weak self] message in Task { @MainActor in self?.show(.failure(message)) } },
            allow: { [allowed] fingerprint in allowed.withLock { $0?.contains(fingerprint) ?? true } }
        )
        handlers.notchlink = { [weak self] message, peer in
            Task { @MainActor in self?.received(message, from: peer) }
        }
        handlers.pair = { [weak self] key, peer in await self?.pair(key: key, with: peer) ?? false }
        handlers.trusted = { [trustedCopy] fingerprint in trustedCopy.withLock { $0.contains(fingerprint) } }
        handlers.photoFolder = { Shelf.photoFolder }
        handlers.photo = { [weak self] url in Task { @MainActor in self?.received(photo: url) } }
        let server = LocalSendServer(handlers: handlers)
        self.server = server
        Task {
            do {
                try await server.start(port: defaultPort, identity: identity)
            } catch {
                show(.failure(error.localizedDescription))
            }
        }
    }

    func announce() {
        let me = self.me
        published.withLock { $0 = me }  // the VPN may have been turned on or off
        var info = announcement
        info.announce = true
        discovery.announce(info)
    }

    // MARK: Discovery

    private func announcement(_ info: DeviceInfo, from ip: String) {
        guard info.fingerprint != identity?.fingerprint else { return }
        if privateMode, !trusted.contains(info.fingerprint) { return }
        let peer = Peer(info: info, ip: ip)
        // In private mode the announcement has no name or battery: the real data arrives over HTTPS on /register.
        if privateMode, let index = peers.firstIndex(where: { $0.id == peer.id }) {
            lastSeen[peer.id] = .now
            misses[peer.id] = nil
            peers[index].ip = ip
        } else if !privateMode {
            seen(peer)
        }
        guard info.announce == true, let client else { return }
        // Reply over HTTP as the protocol requires; if that fails (firewall, etc.) reply over multicast.
        let me = self.me
        var fallback = announcement
        Task {
            do {
                let full = try await client.register(me, with: peer)
                seen(Peer(info: full, ip: ip))
            } catch {
                fallback.announce = false
                discovery.announce(fallback)
            }
        }
    }

    /// The last phone seen, kept across launches: where to look for it, and what to show while it is offline.
    private(set) var lastPhone = SavedPhone.load() {
        didSet { lastPhone?.save() }
    }

    /// The last phone, if it isn't connected now and is still a trusted device.
    var missingPhone: SavedPhone? {
        guard let lastPhone, phone == nil, trusted.contains(lastPhone.peer.id) else { return nil }
        return lastPhone
    }
    /// A search for `missingPhone` is in progress.
    private(set) var reconnecting = false

    /// Calls `peer` directly over HTTPS, at its last address and then over its VPN. true if it answered, in which case
    /// its details are now up to date.
    /// Unlike multicast, this reaches a phone in the background: it doesn't listen for announcements there.
    private func call(_ peer: Peer) async -> Bool {
        guard let client else { return false }
        for candidate in peer.everywhere {
            guard let full = try? await client.register(me, with: candidate) else { continue }
            seen(Peer(info: full, ip: candidate.ip))
            return true
        }
        return false
    }

    /// Looks for the last phone: announces, calls it at its last address and, if the app was closed by the system,
    /// asks adb to start it. Runs when the island opens or a network appears; does nothing if the phone is connected.
    func reconnect() {
        announce()
        guard let missing = missingPhone, !reconnecting else { return }
        reconnecting = true
        Task {
            defer { reconnecting = false }
            if await call(missing.peer) { return }
            // Starting adb is costly: at most once a minute.
            guard Date.now.timeIntervalSince(lastWake) > 60 else { return }
            lastWake = .now
            guard await Task.detached(operation: { PhoneTools.wake() }).value else { return }
            // The app greets this Mac as soon as it starts; keep the search visible meanwhile.
            for _ in 0..<10 where missingPhone != nil { try? await Task.sleep(for: .milliseconds(500)) }
        }
    }

    /// Keeps the list honest. With its screen off the phone's timers freeze, so silence doesn't mean it left: call it,
    /// and only drop it after three calls in a row without an answer.
    private func checkPeers() async {
        for peer in peers where Date.now.timeIntervalSince(lastSeen[peer.id] ?? .distantPast) > 60 {
            if await call(peer) { continue }
            misses[peer.id, default: 0] += 1
            guard misses[peer.id, default: 0] >= 3 else { continue }
            peers.removeAll { $0.id == peer.id }
            if peer.isMobile { reconnect() }
        }
        if let missing = missingPhone, !reconnecting { _ = await call(missing.peer) }
    }

    private func seen(_ peer: Peer) {
        guard peer.id != identity?.fingerprint else { return }
        lastSeen[peer.id] = .now
        misses[peer.id] = nil
        if peer.isMobile { lastPhone = SavedPhone(peer: peer, seen: .now) }
        if let index = peers.firstIndex(where: { $0.id == peer.id }) {
            batteryPulse(old: peers[index], new: peer)
            peers[index] = peer
            return
        }
        peers.append(peer)
        peers.sort { $0.info.alias.localizedCompare($1.info.alias) == .orderedAscending }
        flash(Pulse(icon: peer.symbol, trailing: .dot(.green)))
    }

    /// Shows `pulse` in the notch for a few seconds.
    private func flash(_ pulse: Pulse) {
        self.pulse = pulse
        pulseTask?.cancel()
        pulseTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(3))
            if !Task.isCancelled { self?.pulse = nil }
        }
    }

    /// Flashes in the notch when the phone is plugged in or unplugged, and once when it drops to 20 % while not charging.
    private func batteryPulse(old: Peer, new: Peer) {
        guard let level = new.info.battery else { return }
        let charging = new.info.charging == true
        if let wasCharging = old.info.charging, wasCharging != charging {
            if charging {
                flash(Pulse(icon: "bolt.fill", tint: .green, trailing: .text("\(level)%", .green)))
            } else {
                flash(Pulse(icon: "battery.75percent", trailing: .text("\(level)%", .white)))
            }
        } else if !charging, level <= 20, (old.info.battery ?? 100) > 20 {
            flash(Pulse(icon: "battery.25percent", tint: .red, trailing: .text("\(level)%", .red)))
        }
    }

    /// The phone to show in the island and menu (the first, if there are several).
    var phone: Peer? { peers.first { $0.isMobile } }

    // MARK: Phone notifications and remote control

    /// Notification or command from a phone. Trusted devices only: a command can put the Mac to sleep.
    private func received(_ message: NotchLinkMessage, from peer: Peer) {
        guard trusted.contains(peer.id) else { return }
        if let command = message.command, let error = RemoteControl.run(command) {
            show(.failure(error))
        }
        if message.command == "dismissed", let id = message.id { dismissed(id) }
        if message.command == "ringstopped" {
            ringingEnded(on: peer)
            if countdown.ringing { stopTimer() }  // stopped on the phone: the Mac goes quiet too
        }
        if let call = message.call { received(call) }
        guard let notification = message.notification else { return }
        if let code = notification.code {
            copyToPasteboard(code)  // like on iPhone: ready to paste
        }
        history.add(notification)
        notifications.add(notification)
        switch island {
        // An update of the one on screen: refresh it, unless the user is answering it.
        case .notification(let shown) where shown.id == notification.id && !writing: show(.notification(notification))
        case .idle, .notice: show(.idle)
        default: break  // it waits its turn
        }
    }

    /// Closes the notification on screen, here and on the phone, and shows the next one.
    func dismissNotification() {
        if case .notification(let shown) = island, let id = shown.id {
            tellPhone(NotchLinkMessage(command: "dismiss", id: id))
        }
        advance()
    }

    /// Answers the notification on screen.
    func reply(_ text: String) {
        guard case .notification(let shown) = island, let id = shown.id, let phone, let client else { return }
        notifications.next()
        Task {
            do {
                try await client.command(NotchLinkMessage(command: "reply", id: id, text: text), to: phone)
                show(.done(title: String(localized: "Reply sent"), detail: text, files: []))
            } catch {
                // Keep what they wrote: they can paste it on the phone.
                copyToPasteboard(text)
                show(.failure(String(localized: "Couldn't reply. Your text was copied.")))
            }
        }
    }

    /// Read or dismissed on the phone.
    private func dismissed(_ id: String) {
        guard !writing else { return }
        if case .notification(let shown) = island, shown.id == id { advance() } else { notifications.remove(id: id) }
    }

    private func received(_ call: PhoneCall) {
        if case .call(let shown) = island {
            if shown.id == call.id, !call.ringing { show(.idle) }
            return
        }
        guard call.ringing else { return }
        // Don't cover a transfer request, a transfer or something the user is doing.
        switch island {
        case .idle, .notice, .text, .done, .photo, .failure, .history: break
        case .notification where !writing: break
        default: return
        }
        callSilenced = false
        show(.call(call))
    }

    func silenceCall() {
        callSilenced = true
        tellPhone(NotchLinkMessage(command: "silence"))
    }

    /// Sends a command whose failure isn't worth interrupting for.
    private func tellPhone(_ message: NotchLinkMessage) {
        guard let phone, let client else { return }
        Task { try? await client.command(message, to: phone) }
    }

    private func received(photo url: URL) {
        shelf.add([url])
        switch island {
        case .idle, .notice, .photo: show(.photo(url))
        default: break  // it's on the shelf
        }
    }

    // MARK: Pairing

    /// Shows the QR code in the island for two minutes.
    func startPairing() {
        start()  // the notch offers pairing before the setup window gets there
        guard let identity else { return }
        show(.pairing(PairLink(addresses: MulticastDiscovery.addresses(), fingerprint: identity.fingerprint)))
    }

    /// A phone scanned the code. The key works only while that code is on screen.
    private func pair(key: String, with peer: Peer) -> Bool {
        guard case .pairing(let link) = island, key == link.key else { return false }
        trust(peer.id)
        seen(peer)
        NSSound(named: "Glass")?.play()
        show(.done(title: String(localized: "Paired"), detail: peer.info.alias, files: []))
        return true
    }

    private func trust(_ id: String) {
        trusted.insert(id)
        UserDefaults.standard.set(Array(trusted), forKey: "trusted")
    }

    /// Makes the phone ring at full volume, even on silent, until someone stops it on either side.
    func ring(_ peer: Peer) {
        guard let client else { return }
        Task {
            do {
                try await client.command(NotchLinkMessage(command: "ring"), to: peer)
                show(.ringing(peer))
            } catch {
                show(.failure(String(localized: "\(peer.info.alias) didn't respond")))
            }
        }
    }

    /// Stops what `ring` started. The card stays until the phone confirms, so it never says it's quiet when it isn't.
    func stopRinging(_ peer: Peer) {
        guard let client else { return }
        Task {
            do {
                try await client.command(NotchLinkMessage(command: "stopring"), to: peer)
                ringingEnded(on: peer)
            } catch {
                show(.failure(String(localized: "\(peer.info.alias) didn't respond")))
            }
        }
    }

    private func ringingEnded(on peer: Peer) {
        if case .ringing(let shown) = island, shown.id == peer.id { show(.idle) }
    }

    /// Asks the phone to open its document scanner. The PDF arrives like any other file.
    func scan(with peer: Peer) {
        guard let client else { return }
        Task {
            do {
                try await client.command(NotchLinkMessage(command: "scan"), to: peer)
                show(.notice(icon: "doc.viewfinder", title: String(localized: "Scan a document"),
                             detail: String(localized: "Continue on \(peer.info.alias)")))
            } catch {
                show(.failure(String(localized: "\(peer.info.alias) didn't respond")))
            }
        }
    }

    // MARK: Keyboard shortcuts and history

    /// Does what a keyboard shortcut asks for.
    func perform(_ action: ShortcutAction) {
        switch action {
        case .open: togglePinned()
        case .history: toggleHistory()
        case .clipboard, .scan, .ring:
            guard let phone else { return show(.failure(String(localized: "Your phone isn't connected"))) }
            switch action {
            case .clipboard: sendClipboard(to: phone)
            case .scan: scan(with: phone)
            default: ring(phone)
            }
        }
    }

    /// Opens the island without the mouse, or closes it. Leaves alone whatever else it is showing.
    private func togglePinned() {
        switch island {
        case .idle, .transfer: break
        case .history, .timer: return show(.idle)
        default: return
        }
        if pinned { return unpin() }
        pinned = true
        shelf.refresh()
        reconnect()
        scheduleDismiss(after: 8)
    }

    /// Closes what the keyboard opened. A transfer in progress goes back to the ears of the notch.
    private func unpin() {
        dismissTask?.cancel()
        pinned = false
    }

    func toggleHistory() {
        switch island {
        case .history: show(.idle)
        case .idle, .notice, .done, .text, .photo, .failure, .notification, .timer: show(.history)
        default: break  // it would cover something that needs an answer
        }
    }

    // MARK: Timer

    func toggleTimer() {
        switch island {
        case .timer: show(.idle)
        case .idle, .notice, .done, .text, .photo, .failure, .notification, .history: show(.timer)
        default: break  // it would cover something that needs an answer
        }
    }

    /// Starts the timer and closes the card: from then on what is left shows in the ears of the notch.
    func startTimer(_ seconds: Int) {
        timerSilence?.cancel()
        countdown.start(seconds: seconds) { [weak self] in self?.timerWentOff() }
        show(.idle)
    }

    /// Cancels the timer, or silences it on the Mac and the phone once it went off.
    func stopTimer() {
        timerSilence?.cancel()
        if countdown.ringing, let phone, let client {
            Task { try? await client.command(NotchLinkMessage(command: "stopring"), to: phone) }
        }
        countdown.stop()
        if case .timer = island { show(.idle) }
    }

    /// Rings on the Mac and on the phone, if it is connected, so it is heard away from the desk. Goes quiet by itself after
    /// five minutes, in case nobody is around.
    private func timerWentOff() {
        switch island {
        case .incoming, .pairing, .call, .transfer, .choose: break  // they need an answer: the sound is enough
        default: show(.timer)
        }
        if let phone, let client {
            Task { try? await client.command(NotchLinkMessage(command: "ring"), to: phone) }
        }
        timerSilence = Task { [weak self] in
            try? await Task.sleep(for: .seconds(300))
            if !Task.isCancelled { self?.stopTimer() }
        }
    }

    func clearHistory() {
        if confirm(String(localized: "Clear the notification history?"), String(localized: "This can't be undone."),
                   action: String(localized: "Clear")) { history.clear() }
    }

    // MARK: Screen Sharing (VNC)

    /// IPs currently viewing this Mac through Screen Sharing (NotchLink on the phone or another VNC app).
    private var viewers: Set<String> = []
    private static let viewerIcon = "macbook.and.iphone"

    /// Shows in the notch that someone is viewing the screen: an alert at the start and a red dot while it lasts.
    /// Doubles as an alarm if someone unexpected connects.
    private func updateViewers(_ now: Set<String>) {
        let started = now.subtracting(viewers)
        if now.isEmpty != viewers.isEmpty {
            if now.isEmpty {
                live.removeAll { $0 == Self.viewerIcon }
            } else {
                live.append(Self.viewerIcon)
            }
        }
        viewers = now
        guard let ip = started.first, case .idle = island else { return }
        let name = peers.first { $0.ip == ip }?.info.alias ?? ip
        show(.notice(icon: Self.viewerIcon, title: String(localized: "Screen being shared"), detail: name))
    }

    // MARK: Required macOS settings

    private(set) var setup = Setup()
    /// macOS lets the app use the local network. There is no way to ask: it is known when an announcement goes out or not.
    private(set) var localNetwork = false

    func checkSetup() async {
        let now = await Task.detached { SystemStatus.setup() }.value
        if now != setup { setup = now }
    }

    // MARK: Screen and camera (scrcpy)

    /// Opens the phone's screen in a window, or its camera if `camera` is "front" or "back". USB if plugged in,
    /// else Wi-Fi.
    func mirror(_ peer: Peer, camera: String? = nil) {
        let isScreen = camera == nil
        let icon = isScreen ? "rectangle.on.rectangle" : "camera.fill"
        let title = isScreen ? peer.info.alias : String(localized: "\(peer.info.alias) camera")
        show(.notice(icon: icon, title: String(localized: "Opening…"), detail: title))
        // adb finds the phone through the local network: its VPN address is of no use there.
        Task.detached { [ip = peer.isNearby ? peer.ip : nil] in
            do {
                let process = try PhoneTools.open(ip: ip, title: title, camera: camera)
                process.terminationHandler = { _ in
                    Task { @MainActor in
                        if let index = self.live.firstIndex(of: icon) { self.live.remove(at: index) }
                    }
                }
                await MainActor.run {
                    if process.isRunning { self.live.append(icon) }
                    if isScreen {
                        self.show(.idle)
                    } else {
                        // scrcpy shortcuts in its window: ⌘← / ⌘→ rotate the image.
                        self.show(.notice(icon: "camera.fill", title: String(localized: "Camera open"),
                                          detail: String(localized: "Rotate it with ⌘← or ⌘→ in its window")))
                    }
                }
            } catch {
                await MainActor.run { self.show(.failure(error.localizedDescription)) }
            }
        }
    }

    /// Pairs the Mac with the phone's wireless debugging (once). Asks for the 6-digit code the phone shows.
    func pairWireless() {
        let alert = NSAlert()
        alert.messageText = String(localized: "Pair over Wi-Fi")
        alert.informativeText = String(localized: """
            On the phone: Settings → Developer options → Wireless debugging → "Pair device with pairing code". \
            Enter the 6-digit code here.
            """)
        let field = NSTextField(frame: NSRect(x: 0, y: 0, width: 220, height: 24))
        field.placeholderString = "123456"
        alert.accessoryView = field
        alert.addButton(withTitle: String(localized: "Pair"))
        alert.addButton(withTitle: String(localized: "Cancel"))
        alert.window.initialFirstResponder = field
        NSApp.activate()
        guard alert.runModal() == .alertFirstButtonReturn else { return }
        let code = field.stringValue.filter(\.isNumber)
        guard code.count == 6 else { return show(.failure(String(localized: "The code has 6 digits"))) }
        Task.detached {
            do {
                try PhoneTools.pair(code: code)
                await MainActor.run {
                    self.show(.notice(icon: "checkmark.shield.fill", title: String(localized: "Paired over Wi-Fi"),
                                      detail: String(localized: "Screen and camera without a cable, even after a restart")))
                }
            } catch {
                await MainActor.run { self.show(.failure(error.localizedDescription)) }
            }
        }
    }

    // MARK: Sending

    /// Files dropped on or opened with the app: sent straight away if there is one device, otherwise the user picks.
    func stage(_ urls: [URL]) {
        guard !urls.isEmpty else { return }
        if peers.count == 1 {
            send(urls, to: peers[0])
        } else {
            show(.choose(urls))
        }
    }

    func send(_ urls: [URL], to peer: Peer) {
        let files = OutgoingFile.from(urls)
        guard !files.isEmpty else { return show(.failure(String(localized: "No files to send"))) }
        let title = files.count == 1 ? files[0].info.fileName : String(localized: "\(files.count) files")
        let doneState = Island.done(title: String(localized: "Sent to \(peer.info.alias)"), detail: title, files: [])
        start(files, to: peer, title: title, done: doneState)
    }

    /// Manual "universal clipboard": sends whatever is copied on the Mac, be it files, an image or text.
    func sendClipboard(to peer: Peer) {
        let pasteboard = NSPasteboard.general
        let filesOnly: [NSPasteboard.ReadingOptionKey: Any] = [.urlReadingFileURLsOnly: true]
        if let files = pasteboard.readObjects(forClasses: [NSURL.self], options: filesOnly) as? [URL], !files.isEmpty {
            return send(files, to: peer)
        }
        guard let text = pasteboard.string(forType: .string), !text.isEmpty else {
            if let image = clipboardImage(pasteboard) { return send([image], to: peer) }
            return show(.failure(String(localized: "The clipboard is empty")))
        }
        let doneState = Island.done(title: String(localized: "Text sent to \(peer.info.alias)"), detail: text, files: [])
        start([.text(text)], to: peer, title: String(localized: "Clipboard"), done: doneState)
    }

    /// The copied image (e.g. a screenshot taken with ⌃⇧⌘4) as a PNG file, or nil if there is none.
    private func clipboardImage(_ pasteboard: NSPasteboard) -> URL? {
        guard let data = pasteboard.data(forType: .png) ?? pasteboard.data(forType: .tiff),
              let png = NSBitmapImageRep(data: data)?.representation(using: .png, properties: [:]) else { return nil }
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("Clipboard.png")
        return (try? png.write(to: url)).map { url }
    }

    private func start(_ files: [OutgoingFile], to peer: Peer, title: String, done: Island) {
        guard let client else { return }
        guard sendTask == nil else { return show(.failure(String(localized: "A transfer is already in progress"))) }
        let me = self.me
        let totalBytes = files.reduce(Int64(0)) { $0 + $1.info.size }
        let transfer = Transfer(title: "\(title) → \(peer.info.alias)", sending: true, progress: 0,
                                totalBytes: totalBytes)
        show(.transfer(transfer))
        sendTask = Task {
            do {
                try await client.send(files, from: me, to: peer) { value in
                    Task { @MainActor [weak self] in self?.updateProgress(value) }
                }
                show(done)
            } catch is CancellationError {
                show(.idle)
            } catch let error as URLError where error.code == .cancelled {
                if Task.isCancelled {
                    show(.idle)
                } else {
                    show(.failure(String(localized: "\(peer.info.alias) didn't respond")))
                }
            } catch {
                show(.failure(error.localizedDescription))
            }
            sendTask = nil
        }
    }

    func pickFiles(for peer: Peer? = nil) {
        let panel = NSOpenPanel()
        panel.allowsMultipleSelection = true
        panel.canChooseDirectories = true
        panel.prompt = String(localized: "Send")
        NSApp.activate()
        guard panel.runModal() == .OK else { return }
        if let peer {
            send(panel.urls, to: peer)
        } else {
            stage(panel.urls)
        }
    }

    func cancelTransfer() {
        guard case .transfer(let transfer) = island else { return }
        if transfer.sending {
            sendTask?.cancel()
        } else {
            receiveCancelled = true
            Task {
                await server?.cancelReceiving()
                // The server says nothing if the transfer was already over: don't leave its card behind.
                if case .transfer(let transfer) = island, !transfer.sending { show(.idle) }
            }
        }
    }

    // MARK: Receiving

    private func ask(_ request: IncomingRequest) async -> Bool {
        receivingFrom = request.sender.info.alias
        receivingCount = request.files.count
        receivingScan = request.files.allSatisfy { $0.scan == true }
        receiveCancelled = false
        if autoAccept || trusted.contains(request.sender.id) { return true }
        decision?.resume(returning: false)
        show(.incoming(request))
        // No answer within a minute means reject, so the phone isn't left waiting forever.
        let timeout = Task { [weak self] in
            try? await Task.sleep(for: .seconds(60))
            if !Task.isCancelled { self?.decide(false) }
        }
        defer { timeout.cancel() }
        return await withCheckedContinuation { decision = $0 }
    }

    /// Answer to the incoming request. `always` also remembers the device so it isn't asked again.
    func decide(_ accept: Bool, always: Bool = false) {
        if always, case .incoming(let request) = island {
            trust(request.sender.id)
        }
        guard let decision else { return }
        self.decision = nil
        decision.resume(returning: accept)
        if !accept { show(.idle) }
    }

    /// Confirmation dialog for something that lowers security or can't be undone. true = the user confirmed `action`.
    func confirm(_ title: String, _ detail: String, action: String) -> Bool {
        let alert = NSAlert()
        alert.messageText = title
        alert.informativeText = detail
        alert.addButton(withTitle: action).hasDestructiveAction = true
        alert.addButton(withTitle: String(localized: "Cancel"))
        NSApp.activate()
        return alert.runModal() == .alertFirstButtonReturn
    }

    /// Asks for confirmation and, if accepted, asks again before receiving from any device.
    func forgetTrusted() {
        let detail = if privateMode {
            String(localized: """
                You'll have to accept every transfer again, and with private mode on nobody will be able to send \
                you anything until you turn it off.
                """)
        } else {
            String(localized: "You'll have to accept every transfer again.")
        }
        guard confirm(String(localized: "Forget trusted devices?"), detail, action: String(localized: "Forget")) else { return }
        trusted = []
        UserDefaults.standard.removeObject(forKey: "trusted")
    }

    private func receiveEvent(_ event: ReceiveEvent) {
        switch event {
        case .progress(let received, let total):
            let progress = total > 0 ? Double(received) / Double(total) : 0
            if case .transfer(var transfer) = island, !transfer.sending {
                transfer.progress = progress
                island = .transfer(transfer)
            } else {
                let title = String(localized: "From \(receivingFrom)")
                show(.transfer(Transfer(title: title, sending: false, progress: progress, totalBytes: total)))
            }
        case .finished(let saved, let complete):
            guard !saved.isEmpty else {
                return show(complete || receiveCancelled ? .idle : .failure(String(localized: "Transfer cancelled")))
            }
            if receivingScan, complete { return finishScan(saved) }
            shelf.add(saved.reversed())
            NSSound(named: "Glass")?.play()
            guard complete else {
                let detail = String(localized: "\(saved.count) of \(receivingCount) files from \(receivingFrom)")
                return show(.done(title: String(localized: "Partially received"), detail: detail, files: saved, partial: true))
            }
            let detail = saved.count == 1
                ? saved[0].lastPathComponent
                : String(localized: "\(saved.count) files from \(receivingFrom)")
            show(.done(title: String(localized: "Received"), detail: detail, files: saved))
        }
    }

    /// Throws away what arrived of a transfer that was cut short. To the Trash, in case it was a slip.
    func discard(_ files: [URL]) {
        do {
            for file in files { try FileManager.default.trashItem(at: file, resultingItemURL: nil) }
            show(.idle)
        } catch {
            show(.failure(error.localizedDescription))
        }
        shelf.refresh()
    }

    /// Replaces the photos of the pages with a PDF. If that fails the photos stay: nothing is lost.
    private func finishScan(_ photos: [URL]) {
        // The phone numbers the pages in the file names; they may finish arriving in another order.
        let pages = photos.sorted { $0.lastPathComponent < $1.lastPathComponent }
        let date = Date.now.formatted(.verbatim("\(year: .defaultDigits)-\(month: .twoDigits)-\(day: .twoDigits) \(hour: .twoDigits(clock: .twentyFourHour, hourCycle: .zeroBased)).\(minute: .twoDigits)",
                                                timeZone: .current, calendar: .init(identifier: .gregorian)))
        let name = String(localized: "Scan \(date)") + ".pdf"
        let pdf = uniqueDestination(for: name, in: pages[0].deletingLastPathComponent())
        Task {
            do {
                try await Task.detached { try Scan.makePDF(from: pages, to: pdf) }.value
                for page in pages { try? FileManager.default.removeItem(at: page) }
                shelf.add([pdf])
                NSSound(named: "Glass")?.play()
                show(.done(title: String(localized: "Scan ready"), detail: pdf.lastPathComponent, files: [pdf]))
            } catch {
                shelf.add(pages)
                show(.failure(String(localized: "Couldn't make the PDF. The photos are in Downloads.")))
            }
        }
    }

    private func received(text: String, from peer: Peer) {
        // Like Apple's Universal Clipboard: whatever the phone sends ends up copied on the Mac.
        copyToPasteboard(text)
        NSSound(named: "Pop")?.play()
        show(.text(text, from: peer.info.alias))
    }

    // MARK: Files at hand

    func copy(_ urls: [URL]) {
        FileActions.copy(urls)
        show(.done(title: String(localized: "Copied"), detail: String(localized: "Paste with ⌘V"), files: []))
    }

    /// Recognizes the text in an image and copies it.
    func copyText(in image: URL) {
        Task {
            let text = await Task.detached { FileActions.text(in: image) }.value
            guard !text.isEmpty else { return show(.failure(String(localized: "No text found in the image"))) }
            copyToPasteboard(text)
            show(.done(title: String(localized: "Text copied"), detail: text, files: []))
        }
    }

    func save(_ url: URL) {
        do {
            let saved = try FileActions.saveToDownloads(url)
            show(.done(title: String(localized: "Saved to Downloads"), detail: saved.lastPathComponent, files: [saved]))
        } catch {
            show(.failure(error.localizedDescription))
        }
    }

    func copyToPasteboard(_ text: String) {
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(text, forType: .string)
    }

    // MARK: Island

    private func updateProgress(_ value: Double) {
        guard case .transfer(var transfer) = island else { return }
        transfer.progress = value
        island = .transfer(transfer)
    }

    func show(_ state: Island) {
        if case .failure(let message) = state { log.error("\(message, privacy: .public)") }
        // Going back to rest is the moment for the notifications that were waiting.
        if case .idle = state, let waiting = notifications.current {
            island = .notification(waiting)
        } else {
            island = state
        }
        dismissTask?.cancel()
        overdue = false
        pinned = false
        let seconds: Double? = switch island {
        case .done(_, _, _, partial: true): 20  // it asks something
        case .done, .text, .notice: 5
        case .notification: notifications.items.count > 1 ? 4 : 6
        case .failure, .photo: 7
        case .history: 20
        case .timer: countdown.ringing ? nil : 20  // once it went off it stays until stopped, at most five minutes
        case .choose: 30
        case .call, .ringing: 60  // in case the phone never says it ended
        case .pairing: 120
        default: nil
        }
        if let seconds { scheduleDismiss(after: seconds) }
    }

    private func scheduleDismiss(after seconds: Double) {
        dismissTask?.cancel()
        dismissTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(seconds))
            if !Task.isCancelled { self?.timeUp() }
        }
    }

    /// What is on screen has been there long enough: closes it, unless the user is on it.
    func timeUp() {
        if hovering || writing || draggingOut {
            overdue = true
        } else if pinned {
            unpin()
        } else {
            advance()
        }
    }

    /// Done with what is on screen: the next notification, or back behind the notch.
    private func advance() {
        if case .notification = island { notifications.next() }
        show(.idle)
    }

    func open(_ url: URL) {
        NSWorkspace.shared.open(url)
    }

    func reveal(_ urls: [URL]) {
        NSWorkspace.shared.activateFileViewerSelecting(urls)
        show(.idle)
    }
}

/// A phone remembered in the user defaults, with when it last answered.
struct SavedPhone {
    var peer: Peer
    var seen: Date

    static func load() -> SavedPhone? {
        guard let saved = UserDefaults.standard.dictionary(forKey: "lastPhone"),
              let ip = saved["ip"] as? String, let data = saved["info"] as? Data,
              let info = try? JSONDecoder().decode(DeviceInfo.self, from: data) else { return nil }
        return SavedPhone(peer: Peer(info: info, ip: ip), seen: saved["seen"] as? Date ?? .distantPast)
    }

    func save() {
        guard let data = try? JSONEncoder().encode(peer.info) else { return }
        UserDefaults.standard.set(["ip": peer.ip, "info": data, "seen": seen], forKey: "lastPhone")
    }
}
