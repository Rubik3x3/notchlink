// The island: a black shape growing out of the notch, Dynamic Island style. Hidden, it matches the notch; during a
// transfer or when the phone appears it shows "ears" on both sides; on mouse hover or file drag it opens with the
// devices and received files. Used by IslandPanel; all state comes from AppModel.
import LocalSendKit
import SwiftUI
import UniformTypeIdentifiers

struct IslandView: View {
    @Bindable var model: AppModel
    /// Reports the island size to the window, so clicks outside it pass through.
    let onSize: (CGSize) -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var chipFrames: [String: CGRect] = [:]
    @State private var dropTarget: String?
    /// Ties the progress ring in the ear to the one in the open card, so it grows from one into the other.
    @Namespace private var badge
    /// Measured height of the open content, so the island grows exactly as much as needed and nothing is clipped.
    @State private var contentHeight: CGFloat = 0

    private var notch: NotchGeometry { model.notch }
    private let earWidth: CGFloat = 42
    private let expandedWidth: CGFloat = 470

    private enum Mode { case hidden, compact, expanded }

    private var mode: Mode {
        if model.expanded { return .expanded }
        if case .transfer = model.island { return .compact }
        let hasAlert = model.pulse != nil || !model.live.isEmpty || model.countdown.end != nil
        if hasAlert, case .idle = model.island { return .compact }
        return .hidden
    }

    /// Shape radii: the top ones are the concave "shoulders" that blend it into the menu bar.
    private var radii: (top: CGFloat, bottom: CGFloat) {
        switch mode {
        case .hidden: (6, 10)
        case .compact: (6, 14)
        case .expanded: (14, 30)
        }
    }

    /// Size of the island body (without the shoulders).
    private var bodySize: CGSize {
        switch mode {
        case .hidden: return CGSize(width: notch.width, height: notch.height)
        case .compact: return CGSize(width: notch.width + earWidth * 2, height: notch.height)
        case .expanded:
            // 8 top margin (in `expanded`) + 16 bottom; 80 until the content has been measured.
            let content = (contentHeight > 0 ? contentHeight : 80) + 8 + 16
            return CGSize(width: max(expandedWidth, notch.width + 200), height: notch.height + content)
        }
    }

    private var frameSize: CGSize {
        CGSize(width: bodySize.width + radii.top * 2, height: bodySize.height)
    }

    /// Changes when the shape or state changes (not on every progress update): that is what gets animated.
    private var layoutKey: String {
        "\(mode)-\(model.island.kind)-\(model.shelf.files.count)-\(model.notifications.items.count)-\(model.callSilenced)-\(model.peers.count)-\(model.missingPhone == nil)-\(model.dragging)-\(model.history.entries.count)-\(model.countdown.end == nil)-\(model.countdown.ringing)"
    }

    /// States that share a card, so it changes in place instead of being swapped for another.
    private var cardID: String {
        switch model.island {
        case .transfer, .done: "transfer"
        default: model.island.kind
        }
    }

    var body: some View {
        let shape = NotchShape(topRadius: radii.top, bottomRadius: radii.bottom)
        ZStack(alignment: .top) {
            switch mode {
            case .expanded:
                expanded
                    .id(cardID)
                    .transition(.asymmetric(
                        insertion: .opacity.combined(with: .scale(scale: 0.92, anchor: .top))
                            .animation(.smooth(duration: 0.25)),
                        removal: .opacity.animation(.easeOut(duration: 0.12))))
            case .compact:
                compact.transition(.opacity.animation(.easeInOut(duration: 0.2)))
            case .hidden:
                if notch.drawn { resting.transition(.opacity.animation(.easeInOut(duration: 0.2))) }
            }
        }
        .padding(.horizontal, radii.top)
        .frame(width: frameSize.width, height: frameSize.height, alignment: .top)
        .clipShape(shape)
        .background(
            shape.fill(.black)
                .shadow(color: .black.opacity(mode == .expanded ? 0.55 : 0), radius: 22, y: 10)
        )
        .contentShape(shape)
        .coordinateSpace(name: "island")
        .onDrop(of: [.fileURL], delegate: IslandDrop(model: model, chipFrames: chipFrames, target: $dropTarget))
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .animation(reduceMotion ? .easeOut(duration: 0.15) : .spring(response: 0.34, dampingFraction: 0.78),
                   value: layoutKey)
        // A tap on the trackpad when a dragged file reaches a device.
        .sensoryFeedback(.alignment, trigger: dropTarget) { $1 != nil }
        .foregroundStyle(.white)
        .environment(\.colorScheme, .dark)
        .onChange(of: frameSize, initial: true) { onSize(frameSize) }
    }

    // MARK: Ears on both sides of the notch

    @ViewBuilder private var compact: some View {
        HStack(spacing: 0) {
            Group {
                if case .transfer(let transfer) = model.island {
                    Image(systemName: transfer.sending ? "arrow.up" : "arrow.down")
                        .font(.system(size: 11, weight: .heavy))
                        .foregroundStyle(transfer.color)
                } else if let pulse = model.pulse {
                    Image(systemName: pulse.icon)
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(pulse.tint)
                } else if model.countdown.end != nil {
                    Image(systemName: "timer").font(.system(size: 12, weight: .semibold)).foregroundStyle(.orange)
                } else if let icon = model.live.last {
                    Image(systemName: icon).font(.system(size: 12, weight: .semibold))
                }
            }
            .frame(width: earWidth)
            middle.frame(width: notch.width)
            Group {
                if case .transfer(let transfer) = model.island {
                    ProgressRing(value: transfer.progress, color: transfer.color)
                        .frame(width: 15, height: 15)
                        .matchedGeometryEffect(id: "badge", in: badge)
                } else if let pulse = model.pulse {
                    switch pulse.trailing {
                    case .dot(let color):
                        Circle().fill(color).frame(width: 7, height: 7).shadow(color: color, radius: 4)
                    case .text(let text, let color):
                        Text(text)
                            .font(.system(size: 11, weight: .semibold).monospacedDigit())
                            .foregroundStyle(color)
                            .fixedSize()
                    }
                } else if model.countdown.end != nil {
                    TimelineView(.periodic(from: .now, by: 1)) { context in
                        Text(Countdown.text(model.countdown.left(at: context.date), short: true))
                            .font(.system(size: 11, weight: .semibold).monospacedDigit())
                            .foregroundStyle(.orange)
                            .fixedSize()
                    }
                } else if !model.live.isEmpty {
                    LiveDot()
                }
            }
            .frame(width: earWidth)
        }
        .frame(height: notch.height)
    }

    /// Between the ears. A real notch has the camera there; a drawn one has room for the figures.
    @ViewBuilder private var middle: some View {
        if notch.drawn {
            if case .transfer(let transfer) = model.island {
                Text(transfer.progress, format: .percent.precision(.fractionLength(0)))
                    .font(.system(size: 11, weight: .semibold).monospacedDigit())
            } else {
                resting
            }
        } else {
            Color.clear
        }
    }

    /// The drawn notch with nothing going on: the phone and its battery, dimmed while it isn't connected.
    private var resting: some View {
        let phone = model.peers.first(where: \.isMobile)
        return HStack(spacing: 6) {
            Image(systemName: "smartphone").font(.system(size: 11, weight: .semibold))
            if let level = phone?.info.battery {
                BatteryGlyph(level: level, charging: phone?.info.charging == true)
                Text("\(level)%").font(.system(size: 11, weight: .medium).monospacedDigit())
            }
        }
        .foregroundStyle(.white.opacity(phone == nil ? 0.35 : 0.85))
        .frame(width: notch.width, height: notch.height)
    }

    // MARK: Expanded

    private var expanded: some View {
        VStack(spacing: 0) {
            header.frame(height: notch.height)
            Group {
                switch model.island {
                case .idle: devices(staged: nil)
                case .choose(let urls): devices(staged: urls)
                case .incoming(let request): incoming(request)
                case .transfer(let transfer):
                    TransferCard(stage: .running(transfer), model: model, badge: badge)
                case .done(let title, let detail, let files, let partial):
                    TransferCard(stage: .done(title: title, detail: detail, files: files, partial: partial), model: model, badge: badge)
                case .pairing(let link): PairingView(link: link) { model.show(.idle) }
                case .notification(let notification):
                    NotificationCard(notification: notification, waiting: model.notifications.items.count - 1, model: model)
                case .call(let call): CallCard(call: call, silenced: model.callSilenced) { model.silenceCall() }
                case .ringing(let peer): RingingCard(phone: peer.info.alias) { model.stopRinging(peer) }
                case .history: HistoryCard(entries: model.history.entries) { model.copyToPasteboard($0) }
                case .timer: TimerCard(model: model)
                case .photo(let url): PhotoCard(url: url, model: model)
                case .text(let text, let from): textReceived(text, from: from)
                case .failure(let message):
                    notice(title: String(localized: "Something went wrong"), detail: message, lines: 2) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .font(.system(size: 22))
                            .foregroundStyle(.orange)
                    } actions: {
                        PillButton(title: "Close") { model.show(.idle) }
                    }
                case .notice(let icon, let title, let detail):
                    notice(title: title, detail: detail, lines: 3) {
                        Image(systemName: icon).font(.system(size: 22)).foregroundStyle(Color.accentColor)
                    } actions: {
                        EmptyView()
                    }
                }
            }
            .padding(.horizontal, 18)
            .fixedSize(horizontal: false, vertical: true)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { contentHeight = $0 }
            .padding(.top, 8)
        }
    }

    /// Row at notch height: title on the left, actions on the right (the camera covers the middle).
    private var header: some View {
        HStack(spacing: 8) {
            HStack(spacing: 6) {
                Image(systemName: "dot.radiowaves.left.and.right").font(.system(size: 11, weight: .semibold))
                Text(headerTitle).font(.system(size: 12, weight: .semibold))
            }
            .foregroundStyle(.white.opacity(0.75))
            .frame(maxWidth: .infinity, alignment: .leading)
            Spacer(minLength: notch.width)
            HStack(spacing: 6) {
                switch model.island {
                case .idle:
                    IconButton(icon: "timer", help: "Timer") { model.toggleTimer() }
                    if model.history.enabled {
                        IconButton(icon: "clock.arrow.circlepath", help: "Notification history") { model.toggleHistory() }
                    }
                case .history:
                    if !model.history.entries.isEmpty {
                        IconButton(icon: "trash", help: "Clear History…") { model.clearHistory() }
                    }
                    IconButton(icon: "xmark", help: "Close") { model.show(.idle) }
                case .timer where !model.countdown.ringing:
                    IconButton(icon: "xmark", help: "Close") { model.show(.idle) }
                case .choose: IconButton(icon: "xmark", help: "Cancel") { model.show(.idle) }
                default: EmptyView()
                }
            }
            .frame(maxWidth: .infinity, alignment: .trailing)
        }
        .padding(.horizontal, 16)
    }

    private var headerTitle: String {
        switch model.island {
        case .incoming: String(localized: "Request")
        case .history: String(localized: "History")
        case .timer: String(localized: "Timer")
        case .transfer(let transfer):
            transfer.sending ? String(localized: "Sending") : String(localized: "Receiving")
        default: "NotchLink"
        }
    }

    /// Nearby devices (one row each, with battery and actions) and received files.
    /// With `staged` (files already chosen) tapping a row sends them.
    private func devices(staged: [URL]?) -> some View {
        VStack(spacing: 10) {
            if let missing = model.missingPhone, model.peers.isEmpty || (staged == nil && !model.dragging) {
                missingRow(missing)
            }
            if model.peers.isEmpty, model.missingPhone == nil {
                VStack(spacing: 5) {
                    ProgressView().controlSize(.small).padding(.bottom, 2)
                    Text("Open NotchLink on your phone").font(.system(size: 13, weight: .semibold))
                    Text("Same Wi-Fi, phone hotspot or USB tethering")
                        .font(.system(size: 11)).foregroundStyle(.white.opacity(0.5))
                    PillButton(title: "Pair Your Phone", prominent: true) { model.startPairing() }
                        .fixedSize().padding(.top, 8)
                }
                .padding(.vertical, 14)
            } else if !model.peers.isEmpty {
                if staged != nil || model.dragging {
                    Text(dropHint(staged))
                        .font(.system(size: 11, weight: .medium)).foregroundStyle(.white.opacity(0.55))
                        .lineLimit(1).truncationMode(.middle)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                VStack(spacing: 6) {
                    ForEach(model.peers) { deviceRow($0, staged: staged) }
                }
            }
            if staged == nil, !model.dragging, !model.shelf.files.isEmpty {
                shelf
            }
        }
        .onPreferenceChange(ChipFrames.self) { chipFrames = $0 }
    }

    /// The known phone while it is offline: when it was last seen, or that we're looking for it right now.
    private func missingRow(_ saved: SavedPhone) -> some View {
        HStack(spacing: 11) {
            Image(systemName: saved.peer.symbol)
                .font(.system(size: 17, weight: .medium))
                .symbolEffect(.pulse, isActive: model.reconnecting && !reduceMotion)
                .frame(width: 40, height: 40)
                .background(Circle().fill(.white.opacity(0.08)))
            VStack(alignment: .leading, spacing: 3) {
                Text(saved.peer.info.alias).font(.system(size: 13, weight: .semibold)).lineLimit(1)
                Text(missingDetail(saved))
                    .font(.system(size: 11)).foregroundStyle(.white.opacity(0.55))
                    .contentTransition(.opacity)
            }
            Spacer(minLength: 8)
            RoundAction(icon: "arrow.clockwise", help: "Look for it again") { model.reconnect() }
                .opacity(model.reconnecting ? 0 : 1)
        }
        .foregroundStyle(.white.opacity(0.75))
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(.white.opacity(0.04)))
        .animation(.easeInOut(duration: 0.2), value: model.reconnecting)
    }

    private func missingDetail(_ saved: SavedPhone) -> String {
        if model.reconnecting { return String(localized: "Connecting…") }
        // Phones saved by version 1.0 have no date.
        guard saved.seen > .distantPast else { return String(localized: "Not connected") }
        let ago = saved.seen.formatted(.relative(presentation: .named))
        return String(localized: "Not connected · seen \(ago)")
    }

    private func dropHint(_ staged: [URL]?) -> String {
        if let staged {
            if staged.count == 1 {
                return String(localized: "Send \(staged[0].lastPathComponent) to…")
            }
            return String(localized: "Send \(staged.count) files to…")
        }
        return String(localized: "Drop onto a device")
    }

    private func deviceRow(_ peer: Peer, staged: [URL]?) -> some View {
        let targeted = dropTarget == peer.id
        let isCharging = peer.info.charging == true
        let circleFill = targeted ? AnyShapeStyle(Color.accentColor.gradient) : AnyShapeStyle(.white.opacity(0.12))
        return HStack(spacing: 12) {
            HStack(spacing: 11) {
                ZStack {
                    Circle().fill(circleFill)
                    Image(systemName: peer.symbol).font(.system(size: 17, weight: .medium))
                }
                .frame(width: 40, height: 40)
                VStack(alignment: .leading, spacing: 3) {
                    Text(peer.info.alias).font(.system(size: 13, weight: .semibold)).lineLimit(1)
                    if let level = peer.info.battery {
                        HStack(spacing: 5) {
                            BatteryGlyph(level: level, charging: isCharging)
                            Text(isCharging ? String(localized: "\(level)% · charging") : "\(level)%")
                                .font(.system(size: 11).monospacedDigit())
                                .foregroundStyle(.white.opacity(0.55))
                                .contentTransition(.numericText(value: Double(level)))
                            if !peer.isNearby {
                                Text(verbatim: "· VPN").font(.system(size: 11)).foregroundStyle(.white.opacity(0.55))
                            }
                        }
                        .animation(.snappy, value: level)
                    } else {
                        Text(peer.info.deviceModel ?? "")
                            .font(.system(size: 11))
                            .foregroundStyle(.white.opacity(0.55))
                    }
                }
            }
            .contentShape(Rectangle())
            .onTapGesture {
                if let staged {
                    model.send(staged, to: peer)
                } else {
                    model.pickFiles(for: peer)
                }
            }
            .help(staged == nil ? LocalizedStringKey("Choose files to send") : LocalizedStringKey("Send"))
            Spacer(minLength: 8)
            if let staged {
                PillButton(title: "Send", prominent: true) { model.send(staged, to: peer) }.fixedSize()
            } else {
                HStack(spacing: 8) {
                    RoundAction(icon: "doc.fill", help: "Send files") { model.pickFiles(for: peer) }
                    RoundAction(icon: "doc.on.clipboard.fill", help: "Send the clipboard") {
                        model.sendClipboard(to: peer)
                    }
                    if peer.isMobile {
                        RoundAction(icon: "bell.fill", help: "Make it ring") { model.ring(peer) }
                        RoundAction(icon: "rectangle.on.rectangle", help: "View and control the screen (USB or Wi-Fi)") {
                            model.mirror(peer)
                        }
                        Menu {
                            Button("Front Camera") { model.mirror(peer, camera: "front") }
                            Button("Rear Camera") { model.mirror(peer, camera: "back") }
                            Divider()
                            Button("Scan a Document") { model.scan(with: peer) }
                        } label: {
                            RoundActionLabel(icon: "camera.fill")
                        }
                        .menuStyle(.button).menuIndicator(.hidden).buttonStyle(.plain).fixedSize()
                        .help("Camera and scanner")
                        .accessibilityLabel(Text("Camera and scanner"))
                    }
                }
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous)
            .fill(.white.opacity(targeted ? 0.14 : 0.06)))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous)
            .strokeBorder(Color.accentColor.opacity(targeted ? 0.8 : 0), lineWidth: 1.5))
        .scaleEffect(targeted ? 1.02 : 1)
        .animation(.spring(response: 0.3, dampingFraction: 0.7), value: targeted)
        .background(GeometryReader { proxy in
            Color.clear.preference(key: ChipFrames.self, value: [peer.id: proxy.frame(in: .named("island"))])
        })
    }

    /// Files at hand: click to open, drag into another app, right-click for more.
    private var shelf: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text("Shelf").font(.system(size: 11, weight: .semibold)).foregroundStyle(.white.opacity(0.5))
                Spacer()
                Button("Show All") { model.reveal(model.shelf.files) }
                    .buttonStyle(.plain).font(.system(size: 11)).foregroundStyle(.white.opacity(0.5))
            }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(model.shelf.files, id: \.self) { url in
                        Thumbnail(url: url, side: 42)
                            .overlay { FileDrag(urls: [url], model: model) }
                            .help(url.lastPathComponent)
                            .hoverLift()
                            .transition(.scale(scale: 0.3, anchor: .top).combined(with: .offset(y: -30)).combined(with: .opacity))
                    }
                }
                .padding(.vertical, 2)
            }
            .animation(reduceMotion ? nil : .spring(response: 0.4, dampingFraction: 0.7), value: model.shelf.files)
        }
        .padding(10)
        .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(.white.opacity(0.06)))
    }

    private func incoming(_ request: IncomingRequest) -> some View {
        let firstNames = request.files.prefix(2).map(\.fileName).joined(separator: ", ")
        let names = firstNames + (request.files.count > 2 ? "…" : "")
        let count = request.files.count == 1
            ? String(localized: "1 file")
            : String(localized: "\(request.files.count) files")
        let size = ByteCountFormatter.string(fromByteCount: request.totalSize, countStyle: .file)
        return VStack(spacing: 14) {
            HStack(spacing: 12) {
                Image(systemName: request.sender.symbol)
                    .font(.system(size: 19, weight: .medium))
                    .frame(width: 42, height: 42)
                    .background(Circle().fill(Color.accentColor.gradient))
                VStack(alignment: .leading, spacing: 2) {
                    Text("\(request.sender.info.alias) wants to send you")
                        .font(.system(size: 13, weight: .semibold))
                    Text("\(count) · \(size)")
                        .font(.system(size: 12)).foregroundStyle(.white.opacity(0.6))
                    Text(names)
                        .font(.system(size: 11))
                        .foregroundStyle(.white.opacity(0.4))
                        .lineLimit(1)
                        .truncationMode(.middle)
                }
                Spacer(minLength: 0)
            }
            HStack(spacing: 8) {
                PillButton(title: "Decline") { model.decide(false) }
                PillButton(title: "Always", help: "Accept and don't ask again for this device") {
                    model.decide(true, always: true)
                }
                PillButton(title: "Accept", prominent: true) { model.decide(true) }
            }
        }
    }

    private func textReceived(_ text: String, from: String) -> some View {
        // The Open button only appears when the whole text is a web link.
        let url = URL(string: text.trimmingCharacters(in: .whitespacesAndNewlines))
        let isWebLink = url?.scheme?.hasPrefix("http") == true
        let link = isWebLink ? url : nil
        return notice(title: String(localized: "Copied from \(from)"), detail: text, lines: 2) {
            Image(systemName: "doc.on.clipboard.fill").font(.system(size: 22)).foregroundStyle(Color.accentColor)
        } actions: {
            if let link {
                PillButton(title: "Open", prominent: true) {
                    model.open(link)
                    model.show(.idle)
                }
            }
        }
    }

    private func notice(title: String, detail: String?, lines: Int = 1, @ViewBuilder icon: () -> some View,
                        @ViewBuilder actions: () -> some View) -> some View {
        HStack(spacing: 12) {
            icon().frame(width: 44, height: 44)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.system(size: 13, weight: .semibold)).lineLimit(1)
                if let detail {
                    Text(detail)
                        .font(.system(size: 12))
                        .foregroundStyle(.white.opacity(0.6))
                        .lineLimit(lines)
                        .truncationMode(.middle)
                }
            }
            Spacer(minLength: 8)
            actions()
        }
    }
}

/// Position of each device in the island, to tell which one a drag is dropped on.
private struct ChipFrames: PreferenceKey {
    static let defaultValue: [String: CGRect] = [:]
    static func reduce(value: inout [String: CGRect], nextValue: () -> [String: CGRect]) {
        value.merge(nextValue()) { $1 }
    }
}

/// A single drop receiver for the whole island (with several nested ones SwiftUI closes it when moving between them).
/// Dropping on a device sends to it; otherwise `stage` decides.
private struct IslandDrop: DropDelegate {
    let model: AppModel
    let chipFrames: [String: CGRect]
    @Binding var target: String?

    /// Files dragged out of the island pass over it on their way: they aren't meant for a device.
    func validateDrop(info: DropInfo) -> Bool { !model.draggingOut }

    func dropEntered(info: DropInfo) {
        model.dragging = true
    }

    func dropUpdated(info: DropInfo) -> DropProposal? {
        let deviceUnderMouse = chipFrames.first { $0.value.insetBy(dx: -12, dy: -12).contains(info.location) }?.key
        if deviceUnderMouse != target { target = deviceUnderMouse }
        return DropProposal(operation: .copy)
    }

    func dropExited(info: DropInfo) {
        model.dragging = false
        target = nil
    }

    func performDrop(info: DropInfo) -> Bool {
        let peer = model.peers.first { $0.id == target }
        let providers = info.itemProviders(for: [.fileURL])
        model.dragging = false
        target = nil
        Task { @MainActor in
            var urls: [URL] = []
            for provider in providers {
                if let data = try? await provider.loadItem(forTypeIdentifier: UTType.fileURL.identifier) as? Data,
                   let url = URL(dataRepresentation: data, relativeTo: nil) {
                    urls.append(url)
                }
            }
            if let peer {
                model.send(urls, to: peer)
            } else {
                model.stage(urls)
            }
        }
        return true
    }
}
