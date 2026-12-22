// The pairing code in the notch: a QR code drawn with round dots and the NotchLink mark in the middle, which unfolds
// from the center. Shown by IslandView while AppModel is in `.pairing`.
import CoreImage.CIFilterBuiltins
import LocalSendKit
import SwiftUI

struct PairingView: View {
    let link: PairLink
    let cancel: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var unfolded = false

    var body: some View {
        HStack(spacing: 20) {
            QRCode(text: link.text, progress: unfolded || reduceMotion ? 1 : 0)
                .frame(width: 168, height: 168)
                .accessibilityLabel(Text("Pairing code"))
            VStack(alignment: .leading, spacing: 10) {
                Text("Pair your phone").font(.system(size: 17, weight: .bold))
                step(1, "Open NotchLink on your phone")
                step(2, "Tap Pair and point it at this code")
                Spacer(minLength: 0)
                Text("Both devices stay paired. The code only works once.")
                    .font(.system(size: 11)).foregroundStyle(.white.opacity(0.5))
                    .fixedSize(horizontal: false, vertical: true)
                PillButton(title: "Cancel", action: cancel)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .frame(height: 168)
        }
        .onAppear { withAnimation(.smooth(duration: 0.7)) { unfolded = true } }
    }

    private func step(_ number: Int, _ text: LocalizedStringKey) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(verbatim: "\(number)")
                .font(.system(size: 11, weight: .bold))
                .frame(width: 18, height: 18)
                .background(Circle().fill(.white.opacity(0.15)))
            Text(text).font(.system(size: 13)).foregroundStyle(.white.opacity(0.85))
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}

/// A QR code on a white tile. `progress` goes from 0 (blank) to 1 (complete), growing from the center.
struct QRCode: View {
    let text: String
    var progress: Double = 1

    var body: some View {
        let modules = Self.modules(text)
        ZStack {
            // White stays white in dark mode: many scanners can't read an inverted code.
            RoundedRectangle(cornerRadius: 20, style: .continuous).fill(.white)
            QRDots(modules: modules, progress: progress).fill(.black).padding(13)
            NotchShape(topRadius: 2.5, bottomRadius: 7).fill(.black)
                .overlay { Circle().fill(.green).frame(width: 6, height: 6).offset(x: 9) }
                .frame(width: 36, height: 15)
                .padding(4)
                .background(.white)
                .scaleEffect(progress)
        }
    }

    /// The code as rows of dark (true) and light modules, without margin. Tolerates 15 % damage, which leaves room for
    /// the mark in the middle.
    static func modules(_ text: String) -> [[Bool]] {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "M"
        guard let image = filter.outputImage else { return [] }
        let side = Int(image.extent.width)  // one pixel per module
        var pixels = [UInt8](repeating: 255, count: side * side * 4)
        CIContext().render(image, toBitmap: &pixels, rowBytes: side * 4, bounds: image.extent, format: .RGBA8,
                           colorSpace: CGColorSpaceCreateDeviceRGB())
        let rows = (0..<side).map { y in (0..<side).map { x in pixels[(y * side + x) * 4] < 128 } }
        // Core Image adds a light border; the finder patterns touch the real edges.
        guard let first = rows.firstIndex(where: { $0.contains(true) }) else { return [] }
        let range = first..<(side - first)
        return rows[range].map { Array($0[range]) }
    }
}

/// Dots for the data and rounded squares for the three finder patterns in the corners.
private struct QRDots: Shape {
    let modules: [[Bool]]
    var progress: Double
    var animatableData: Double {
        get { progress }
        set { progress = newValue }
    }

    func path(in rect: CGRect) -> Path {
        var path = Path()
        let count = modules.count
        guard count > 14 else { return path }
        let unit = rect.width / CGFloat(count)
        let center = Double(count) / 2
        func scale(_ x: Double, _ y: Double) -> Double {
            let distance = hypot(x - center, y - center) / (center * 1.42)  // 0 in the center, 1 in a corner
            return min(max(progress * 2 - distance, 0), 1)
        }
        func isFinder(_ x: Int, _ y: Int) -> Bool { (x < 7 || x >= count - 7) && y < 7 || x < 7 && y >= count - 7 }

        for (y, row) in modules.enumerated() {
            for (x, dark) in row.enumerated() where dark && !isFinder(x, y) {
                let size = unit * 0.94 * scale(Double(x) + 0.5, Double(y) + 0.5)
                path.addEllipse(in: CGRect(x: rect.minX + (CGFloat(x) + 0.5) * unit - size / 2,
                                           y: rect.minY + (CGFloat(y) + 0.5) * unit - size / 2, width: size, height: size))
            }
        }
        for (x, y) in [(0, 0), (count - 7, 0), (0, count - 7)] {
            let size = 7 * unit * scale(Double(x) + 3.5, Double(y) + 3.5)
            let frame = CGRect(x: rect.minX + (CGFloat(x) + 3.5) * unit - size / 2,
                               y: rect.minY + (CGFloat(y) + 3.5) * unit - size / 2, width: size, height: size)
            // Ring: the outer outline minus the inner one, then the solid center.
            let outer = Path(roundedRect: frame, cornerRadius: size * 0.28, style: .continuous)
            let inner = Path(roundedRect: frame.insetBy(dx: size / 7, dy: size / 7), cornerRadius: size * 0.18, style: .continuous)
            path.addPath(outer.subtracting(inner))
            path.addPath(Path(roundedRect: frame.insetBy(dx: size * 2 / 7, dy: size * 2 / 7),
                              cornerRadius: size * 0.13, style: .continuous))
        }
        return path
    }
}
