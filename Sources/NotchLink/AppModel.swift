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
        case done(title: String, detail: String?, files: [URL])
        case text(String, from: String)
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
            case .failure: "failure"
            case .notice: "notice"
            }
        }
    }

    struct Transfer {
        var title: String
        var sending: Bool
        var progress: Double
        var totalBytes: Int64
        var started = Date.now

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
    /// Files received this session, newest first. Shown in the island to open or drag out.
    private(set) var recent: [URL] = []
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
            if hovering, !oldValue { reconnect() }
            // Notices don't auto-dismiss while hovered; they close as soon as the mouse leaves.
            guard oldValue, !hovering else { return }
            switch island {
            case .done, .text: show(.idle)
            default: break
            }
        }
    }
    /// Files are being dragged over the island.
    var dragging = false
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
        case .idle, .transfer: hovering || dragging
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
    private var pulseTask: Task<Void, Never>?
    private var receivingFrom = ""

    /// Private mode: only trusted devices are served, and the network announcement carries no name or model.
    /// Everyone else can neither see nor send anything.
    var privateMode = UserDefaults.standard.object(forKey: "privateMode") as? Bool ?? true {
        didSet {
            UserDefaults.standard.set(privateMode, forKey: "privateMode")
            updateAllowed()
        }
    }
    /// Copy for the server, which runs off the main thread: nil = serve everyone.
    private let allowed = OSAllocatedUnfairLock<Set<String>?>(initialState: nil)

    private func updateAllowed() {
        let value = privateMode ? trusted : nil
        allowed.withLock { $0 = value }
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
        return info
    }

    /// What the server returns on /register; refreshed when displays are connected or disconnected.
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

    func start() {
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
                await self.checkSetup()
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
                let netstat = await Task.detached { Self.output("/usr/sbin/netstat", ["-anp", "tcp"]) }.value
                self.updateViewers(Self.parseViewers(netstat))
                try? await Task.sleep(for: .seconds(3))
            }
        }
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

    /// Calls `peer` directly over HTTPS. true if it answered, in which case its details are now up to date.
    /// Unlike multicast, this reaches a phone in the background: it doesn't listen for announcements there.
    private func call(_ peer: Peer) async -> Bool {
        guard let client, let full = try? await client.register(me, with: peer) else { return false }
        seen(Peer(info: full, ip: peer.ip))
        return true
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
        guard let notification = message.notification else { return }
        // Don't cover a pending request, transfer or choice.
        switch island {
        case .idle, .notice, .text, .done: break
        default: return
        }
        var detail = notification.text
        if let code = notification.code {
            // Like on iPhone: the code is ready to paste.
            NSPasteboard.general.clearContents()
            NSPasteboard.general.setString(code, forType: .string)
            detail = String(localized: "Code \(code) copied · ⌘V")
        }
        let icon = notification.code == nil ? "bell.fill" : "key.fill"
        let title = notification.title.isEmpty ? notification.app : "\(notification.app) · \(notification.title)"
        show(.notice(icon: icon, title: title, detail: detail))
    }

    /// Makes the phone ring at full volume, even on silent, until someone stops it there.
    func ring(_ peer: Peer) {
        guard let client else { return }
        Task {
            do {
                try await client.command(NotchLinkMessage(command: "ring"), to: peer)
                show(.notice(icon: "bell.and.waves.left.and.right.fill", title: String(localized: "Ringing…"),
                             detail: String(localized: "Tap Stop on \(peer.info.alias) when you find it")))
            } catch {
                show(.failure(String(localized: "\(peer.info.alias) didn't respond")))
            }
        }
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

    /// Output of a system tool, or "" if it couldn't run. Blocks: call off the main thread.
    /// `netstat` and `pmset` are used because Screen Sharing and Wake-on-LAN are system features with no public API.
    nonisolated static func output(_ tool: String, _ args: [String]) -> String {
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

    /// From `netstat -anp tcp` output: remote IPs of ESTABLISHED connections to local port 5900.
    nonisolated static func parseViewers(_ netstat: String) -> Set<String> {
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

    // MARK: Required macOS settings

    /// What is enabled on the Mac. Each missing feature appears in the menu with a shortcut to its setting.
    struct Setup: Equatable {
        /// Accessibility: the phone controls music, volume and lock by simulating key presses.
        var accessibility = true
        /// Screen Sharing (VNC on port 5900): the phone views and controls the Mac.
        var screenSharing = true
        /// "Wake for network access" (womp): the phone wakes the sleeping Mac.
        var wakeOnLAN = true
        /// Homebrew's scrcpy: window with the phone's screen and camera.
        var scrcpy = true

        var ready: Bool { accessibility && screenSharing && wakeOnLAN && scrcpy }
    }
    private(set) var setup = Setup()

    func checkSetup() async {
        let (netstat, pmset) = await Task.detached {
            (Self.output("/usr/sbin/netstat", ["-anp", "tcp"]), Self.output("/usr/bin/pmset", ["-g"]))
        }.value
        let isListeningOnVNCPort = netstat.split(separator: "\n").contains {
            $0.contains(".5900 ") && $0.contains("LISTEN")
        }
        let isWakeForNetworkOn = pmset.split(separator: "\n").contains { $0.split(separator: " ") == ["womp", "1"] }
        let now = Setup(accessibility: AXIsProcessTrusted(),
                        screenSharing: isListeningOnVNCPort,
                        wakeOnLAN: isWakeForNetworkOn,
                        scrcpy: PhoneTools.path("scrcpy") != nil)
        if now != setup { setup = now }  // assigning anyway would notify the views every 20 s
    }

    // MARK: Screen and camera (scrcpy)

    /// Opens the phone's screen in a window, or its camera if `camera` is "front" or "back". USB if plugged in,
    /// else Wi-Fi.
    func mirror(_ peer: Peer, camera: String? = nil) {
        let isScreen = camera == nil
        let icon = isScreen ? "rectangle.on.rectangle" : "camera.fill"
        let title = isScreen ? peer.info.alias : String(localized: "\(peer.info.alias) camera")
        show(.notice(icon: icon, title: String(localized: "Opening…"), detail: title))
        Task.detached { [ip = peer.ip] in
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

    /// Manual "universal clipboard": sends the text copied on the Mac.
    func sendClipboard(to peer: Peer) {
        guard let text = NSPasteboard.general.string(forType: .string), !text.isEmpty else {
            return show(.failure(String(localized: "The clipboard has no text")))
        }
        let doneState = Island.done(title: String(localized: "Text sent to \(peer.info.alias)"), detail: text, files: [])
        start([.text(text)], to: peer, title: String(localized: "Clipboard"), done: doneState)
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
        sendTask?.cancel()  // receiving can't be cancelled from here: the phone handles that
    }

    // MARK: Receiving

    private func ask(_ request: IncomingRequest) async -> Bool {
        receivingFrom = request.sender.info.alias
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
            trusted.insert(request.sender.id)
            UserDefaults.standard.set(Array(trusted), forKey: "trusted")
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
                return show(complete ? .idle : .failure(String(localized: "Transfer cancelled")))
            }
            let olderFiles = recent.filter { !saved.contains($0) }
            recent = Array((saved.reversed() + olderFiles).prefix(12))
            NSSound(named: "Glass")?.play()
            let detail = saved.count == 1
                ? saved[0].lastPathComponent
                : String(localized: "\(saved.count) files from \(receivingFrom)")
            let title = complete ? String(localized: "Received") : String(localized: "Partially received")
            show(.done(title: title, detail: detail, files: saved))
        }
    }

    private func received(text: String, from peer: Peer) {
        // Like Apple's Universal Clipboard: whatever the phone sends ends up copied on the Mac.
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(text, forType: .string)
        NSSound(named: "Pop")?.play()
        show(.text(text, from: peer.info.alias))
    }

    // MARK: NotchLink

    private func updateProgress(_ value: Double) {
        guard case .transfer(var transfer) = island else { return }
        transfer.progress = value
        island = .transfer(transfer)
    }

    func show(_ state: Island) {
        if case .failure(let message) = state { log.error("\(message, privacy: .public)") }
        island = state
        dismissTask?.cancel()
        let seconds: Double? = switch state {
        case .done, .text: 5
        case .failure: 7
        case .notice: 5
        case .choose: 30
        default: nil
        }
        guard let seconds else { return }
        dismissTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(seconds))
            guard !Task.isCancelled, let self, !self.hovering else { return }
            self.island = .idle
        }
    }

    /// Informational notice in the island (instructions for a next step), with the info icon.
    func explain(_ title: String, _ detail: String) {
        show(.notice(icon: "info.circle.fill", title: title, detail: detail))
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
