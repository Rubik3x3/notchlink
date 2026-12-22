// The island: a black shape growing out of the notch, Dynamic Island style. Hidden, it matches the notch; during a
// transfer or when the phone appears it shows "ears" on both sides; on mouse hover or file drag it opens with the
// devices and received files. Used by IslandPanel; all state comes from AppModel.
import LocalSendKit
import QuickLookThumbnailing
import SwiftUI
import UniformTypeIdentifiers

struct IslandView: View {
    @Bindable var model: AppModel
    /// Reports the island size to the window, so clicks outside it pass through.
    let onSize: (CGSize) -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var chipFrames: [String: CGRect] = [:]
    @State private var dropTarget: String?
    /// Measured height of the open content, so the island grows exactly as much as needed and nothing is clipped.
    @State private var contentHeight: CGFloat = 0

    private var notch: NotchGeometry { model.notch }
    private let earWidth: CGFloat = 42
    private let expandedWidth: CGFloat = 470

    private enum Mode { case hidden, compact, expanded }

    private var mode: Mode {
        if model.expanded { return .expanded }
        if case .transfer = model.island { return .compact }
        let hasAlert = model.pulse != nil || !model.live.isEmpty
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
        "\(mode)-\(model.island.kind)-\(model.recent.isEmpty)-\(model.peers.count)-\(model.missingPhone == nil)-\(model.dragging)"
    }

    var body: some View {
        let shape = NotchShape(topRadius: radii.top, bottomRadius: radii.bottom)
        ZStack(alignment: .top) {
            switch mode {
            case .expanded:
                expanded
                    .id(model.island.kind)
                    .transition(.asymmetric(
                        insertion: .opacity.combined(with: .scale(scale: 0.92, anchor: .top))
                            .animation(.smooth(duration: 0.25)),
                        removal: .opacity.animation(.easeOut(duration: 0.12))))
            case .compact:
                compact.transition(.opacity.animation(.easeInOut(duration: 0.2)))
            case .hidden:
                EmptyView()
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
                } else if let icon = model.live.last {
                    Image(systemName: icon).font(.system(size: 12, weight: .semibold))
                }
            }
            .frame(width: earWidth)
            Spacer(minLength: notch.width)
            Group {
                if case .transfer(let transfer) = model.island {
                    ProgressRing(value: transfer.progress, color: transfer.color).frame(width: 15, height: 15)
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
                } else if !model.live.isEmpty {
                    LiveDot()
                }
            }
            .frame(width: earWidth)
        }
        .frame(height: notch.height)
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
                case .transfer(let activeTransfer): transfer(activeTransfer)
                case .done(let title, let detail, let files): done(title: title, detail: detail, files: files)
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
                if case .choose = model.island {
                    IconButton(icon: "xmark", help: "Cancel") { model.show(.idle) }
                }
            }
            .frame(maxWidth: .infinity, alignment: .trailing)
        }
        .padding(.horizontal, 16)
    }

    private var headerTitle: String {
        switch model.island {
        case .incoming: String(localized: "Request")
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
            if staged == nil, !model.dragging, !model.recent.isEmpty {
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
                        } label: {
                            RoundActionLabel(icon: "camera.fill")
                        }
                        .menuStyle(.button).menuIndicator(.hidden).buttonStyle(.plain).fixedSize()
                        .help("View the camera in a window")
                        .accessibilityLabel(Text("View the camera in a window"))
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

    /// Latest received files: click to open, drag to move them to another app or folder.
    private var shelf: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text("Received").font(.system(size: 11, weight: .semibold)).foregroundStyle(.white.opacity(0.5))
                Spacer()
                Button("Show All") { model.reveal(model.recent) }
                    .buttonStyle(.plain).font(.system(size: 11)).foregroundStyle(.white.opacity(0.5))
            }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(model.recent, id: \.self) { url in
                        Thumbnail(url: url, side: 42)
                            .help(url.lastPathComponent)
                            .onTapGesture { model.open(url) }
                            .onDrag { NSItemProvider(contentsOf: url) ?? NSItemProvider() }
                            .hoverLift()
                    }
                }
                .padding(.vertical, 2)
            }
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

    private func transfer(_ activeTransfer: AppModel.Transfer) -> some View {
        VStack(spacing: 12) {
            HStack(spacing: 12) {
                Image(systemName: activeTransfer.sending ? "arrow.up" : "arrow.down")
                    .font(.system(size: 15, weight: .bold))
                    .frame(width: 34, height: 34)
                    .background(Circle().fill(activeTransfer.color.gradient))
                VStack(alignment: .leading, spacing: 2) {
                    Text(activeTransfer.title)
                        .font(.system(size: 13, weight: .semibold))
                        .lineLimit(1)
                        .truncationMode(.middle)
                    TimelineView(.periodic(from: .now, by: 1)) { _ in
                        Text(activeTransfer.detail)
                            .font(.system(size: 11).monospacedDigit())
                            .foregroundStyle(.white.opacity(0.55))
                    }
                }
                Spacer(minLength: 8)
                Text(activeTransfer.progress, format: .percent.precision(.fractionLength(0)))
                    .font(.system(size: 20, weight: .semibold, design: .rounded).monospacedDigit())
                    .contentTransition(.numericText(value: activeTransfer.progress))
                    .animation(.snappy, value: activeTransfer.progress)
                if activeTransfer.sending {
                    IconButton(icon: "xmark", help: "Cancel") { model.cancelTransfer() }
                }
            }
            ProgressBar(value: activeTransfer.progress, color: activeTransfer.color)
        }
    }

    private func done(title: String, detail: String?, files: [URL]) -> some View {
        notice(title: title, detail: detail) {
            if let first = files.first {
                Thumbnail(url: first, side: 44)
                    .onDrag { NSItemProvider(contentsOf: first) ?? NSItemProvider() }
                    .onTapGesture { model.open(first) }
            } else {
                DoneMark()
            }
        } actions: {
            if !files.isEmpty {
                PillButton(title: "Show", prominent: true) { model.reveal(files) }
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

// MARK: Shape

/// Notch shape: a body with rounded bottom corners and concave "shoulders" on top that join it to the screen edge
/// like the real notch. The radii animate (`animatableData`) along with the size.
struct NotchShape: Shape {
    var topRadius: CGFloat
    var bottomRadius: CGFloat

    var animatableData: AnimatablePair<CGFloat, CGFloat> {
        get { AnimatablePair(topRadius, bottomRadius) }
        set { (topRadius, bottomRadius) = (newValue.first, newValue.second) }
    }

    func path(in rect: CGRect) -> Path {
        let top = min(topRadius, rect.width / 4)
        let bottom = min(bottomRadius, (rect.width - 2 * top) / 2, rect.height - top)
        var path = Path()
        path.move(to: CGPoint(x: rect.minX, y: rect.minY))
        path.addArc(tangent1End: CGPoint(x: rect.minX + top, y: rect.minY),
                    tangent2End: CGPoint(x: rect.minX + top, y: rect.minY + top), radius: top)
        path.addArc(tangent1End: CGPoint(x: rect.minX + top, y: rect.maxY),
                    tangent2End: CGPoint(x: rect.maxX, y: rect.maxY), radius: bottom)
        path.addArc(tangent1End: CGPoint(x: rect.maxX - top, y: rect.maxY),
                    tangent2End: CGPoint(x: rect.maxX - top, y: rect.minY), radius: bottom)
        path.addArc(tangent1End: CGPoint(x: rect.maxX - top, y: rect.minY),
                    tangent2End: CGPoint(x: rect.maxX, y: rect.minY), radius: top)
        path.closeSubpath()
        return path
    }
}

// MARK: Components

extension Peer {
    var symbol: String { isMobile ? "smartphone" : "laptopcomputer" }
}

private extension AppModel.Transfer {
    var color: Color { sending ? .accentColor : .green }

    var detail: String {
        let doneBytes = Int64(progress * Double(totalBytes))
        let done = ByteCountFormatter.string(fromByteCount: doneBytes, countStyle: .file)
        let total = ByteCountFormatter.string(fromByteCount: totalBytes, countStyle: .file)
        guard let speed, let left = secondsLeft else { return String(localized: "\(done) of \(total)") }
        let rate = ByteCountFormatter.string(fromByteCount: Int64(speed), countStyle: .file)
        let etaStyle = Duration.UnitsFormatStyle.units(allowed: [.minutes, .seconds], width: .narrow,
                                                       maximumUnitCount: 2)
        let eta = Duration.seconds(max(left, 1)).formatted(etaStyle)
        return String(localized: "\(done) of \(total) · \(rate)/s · \(eta)")
    }
}

/// Pulsing red dot while something is live: phone screen or camera open, or someone viewing this Mac.
private struct LiveDot: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var on = false

    var body: some View {
        Circle().fill(.red).frame(width: 7, height: 7)
            .shadow(color: .red, radius: on ? 5 : 1)
            .opacity(on ? 1 : 0.55)
            .onAppear {
                withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.9).repeatForever()) { on = true }
            }
    }
}

/// Green check that bounces once when it appears.
private struct DoneMark: View {
    @State private var shown = false

    var body: some View {
        Image(systemName: "checkmark.circle.fill")
            .font(.system(size: 26))
            .foregroundStyle(.green)
            .symbolEffect(.bounce, value: shown)
            .onAppear { shown = true }
    }
}

/// Battery drawn like iOS's: outline, fill by level (green charging, red when low) and a bolt.
private struct BatteryGlyph: View {
    var level: Int
    var charging: Bool

    var body: some View {
        let lowBattery = level <= 20
        let color: Color = charging ? .green : (lowBattery ? .red : .white)
        HStack(spacing: 1) {
            ZStack(alignment: .leading) {
                RoundedRectangle(cornerRadius: 3.5, style: .continuous)
                    .strokeBorder(.white.opacity(0.45), lineWidth: 1)
                RoundedRectangle(cornerRadius: 2, style: .continuous).fill(color)
                    .frame(width: max(2, 18 * CGFloat(level) / 100))
                    .padding(2)
                if charging {
                    Image(systemName: "bolt.fill")
                        .font(.system(size: 7, weight: .black))
                        .foregroundStyle(.black)
                        .frame(maxWidth: .infinity)
                }
            }
            .frame(width: 24, height: 12)
            RoundedRectangle(cornerRadius: 1).fill(.white.opacity(0.45)).frame(width: 1.5, height: 4)
        }
    }
}

/// Round button in the Control Center style.
private struct RoundAction: View {
    var icon: String
    var help: LocalizedStringKey
    var action: () -> Void

    var body: some View {
        Button(action: action) { RoundActionLabel(icon: icon) }
            .buttonStyle(PressStyle())
            .help(help)
            .accessibilityLabel(Text(help))
    }
}

private struct RoundActionLabel: View {
    var icon: String
    @State private var hover = false

    var body: some View {
        Image(systemName: icon)
            .font(.system(size: 13, weight: .semibold))
            .frame(width: 34, height: 34)
            .background(Circle().fill(.white.opacity(hover ? 0.22 : 0.11)))
            .contentShape(Circle())
            .onHover { hover = $0 }
            .animation(.easeOut(duration: 0.15), value: hover)
    }
}

private struct PillButton: View {
    var title: LocalizedStringKey
    var prominent = false
    var help: LocalizedStringKey?
    var action: () -> Void
    @State private var hover = false

    private var background: AnyShapeStyle {
        if prominent { return AnyShapeStyle(Color.accentColor.gradient) }
        return AnyShapeStyle(.white.opacity(hover ? 0.2 : 0.13))
    }

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(.system(size: 13, weight: .semibold))
                .frame(maxWidth: .infinity, minHeight: 32)
                .padding(.horizontal, 14)
                .background(Capsule().fill(background))
                .contentShape(Capsule())
        }
        .buttonStyle(PressStyle())
        .onHover { hover = $0 }
        .help(help ?? "")
        .fixedSize(horizontal: false, vertical: true)
    }
}

private struct IconButton: View {
    var icon: String
    var help: LocalizedStringKey
    var action: () -> Void

    var body: some View {
        Button(action: action) { Image(systemName: icon) }
            .buttonStyle(IconButtonStyle())
            .help(help)
            .accessibilityLabel(Text(help))
    }
}

private struct IconButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        IconBody(configuration: configuration)
    }

    private struct IconBody: View {
        let configuration: ButtonStyleConfiguration
        @State private var hover = false

        private var backgroundOpacity: Double {
            if configuration.isPressed { return 0.28 }
            return hover ? 0.2 : 0.12
        }

        var body: some View {
            configuration.label
                .font(.system(size: 11, weight: .semibold))
                .frame(width: 26, height: 22)
                .background(Capsule().fill(.white.opacity(backgroundOpacity)))
                .scaleEffect(configuration.isPressed ? 0.92 : 1)
                .animation(.spring(response: 0.2), value: configuration.isPressed)
                .onHover { hover = $0 }
        }
    }
}

private struct PressStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.95 : 1)
            .animation(.spring(response: 0.2), value: configuration.isPressed)
    }
}

private struct HoverLift: ViewModifier {
    @State private var hover = false

    func body(content: Content) -> some View {
        content
            .scaleEffect(hover ? 1.06 : 1)
            .animation(.spring(response: 0.25, dampingFraction: 0.7), value: hover)
            .onHover { hover = $0 }
    }
}

private extension View {
    func hoverLift() -> some View { modifier(HoverLift()) }
}

private struct ProgressBar: View {
    var value: Double
    var color: Color

    var body: some View {
        GeometryReader { proxy in
            ZStack(alignment: .leading) {
                Capsule().fill(.white.opacity(0.12))
                Capsule().fill(color.gradient).frame(width: max(6, proxy.size.width * value))
            }
        }
        .frame(height: 6)
        .animation(.linear(duration: 0.25), value: value)
    }
}

private struct ProgressRing: View {
    var value: Double
    var color: Color

    var body: some View {
        ZStack {
            Circle().stroke(color.opacity(0.25), lineWidth: 2.5)
            Circle().trim(from: 0, to: value)
                .stroke(color, style: StrokeStyle(lineWidth: 2.5, lineCap: .round))
                .rotationEffect(.degrees(-90))
        }
        .animation(.linear(duration: 0.25), value: value)
    }
}

/// Quick Look thumbnail of a file (photo, PDF, video…), or its icon while loading.
private struct Thumbnail: View {
    let url: URL
    let side: CGFloat
    @State private var image: NSImage?

    var body: some View {
        Group {
            if let image {
                Image(nsImage: image).resizable().aspectRatio(contentMode: .fill)
            } else {
                Image(nsImage: NSWorkspace.shared.icon(forFile: url.path)).resizable().padding(4)
            }
        }
        .frame(width: side, height: side)
        .clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 9, style: .continuous).strokeBorder(.white.opacity(0.1)))
        .task(id: url) {
            let request = QLThumbnailGenerator.Request(fileAt: url, size: CGSize(width: side, height: side),
                                                       scale: 2, representationTypes: .thumbnail)
            let thumbnail = try? await QLThumbnailGenerator.shared.generateBestRepresentation(for: request)
            image = thumbnail?.nsImage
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
