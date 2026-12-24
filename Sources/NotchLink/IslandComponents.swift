// Building blocks of the island: the notch shape, buttons, battery, progress and thumbnails. Used by IslandView and the
// cards it shows.
import LocalSendKit
import QuickLookThumbnailing
import SwiftUI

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

extension AppModel.Transfer {
    var color: Color { sending ? .accentColor : .green }

    var detail: String {
        if stalled { return String(localized: "Waiting for the other device…") }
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
struct LiveDot: View {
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

/// Battery drawn like iOS's: outline, fill by level (green charging, red when low) and a bolt.
struct BatteryGlyph: View {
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
struct RoundAction: View {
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

struct RoundActionLabel: View {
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

struct PillButton: View {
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

struct IconButton: View {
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

struct IconButtonStyle: ButtonStyle {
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

struct PressStyle: ButtonStyle {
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

extension View {
    func hoverLift() -> some View { modifier(HoverLift()) }
}

struct ProgressBar: View {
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

struct ProgressRing: View {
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
struct Thumbnail: View {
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
