// A transfer from start to finish in one card: the ring that fills up turns into the check mark instead of being
// replaced by another view. Shown by IslandView for `.transfer` and `.done`; the badge is also the ring in the ear.
import SwiftUI

struct TransferCard: View {
    enum Stage {
        case running(AppModel.Transfer)
        case done(title: String, detail: String?, files: [URL], partial: Bool)
    }

    let stage: Stage
    let model: AppModel
    let badge: Namespace.ID

    var body: some View {
        VStack(spacing: 12) {
            HStack(spacing: 12) {
                leading
                    .frame(width: 44, height: 44)
                    .matchedGeometryEffect(id: "badge", in: badge)
                texts
                Spacer(minLength: 8)
                trailing
            }
            if case .running(let transfer) = stage {
                ProgressBar(value: transfer.progress, color: transfer.color).transition(.opacity)
            }
        }
    }

    @ViewBuilder private var leading: some View {
        switch stage {
        case .running(let transfer):
            StatusBadge(progress: transfer.progress, sending: transfer.sending, done: false)
        case .done(_, _, let files, _):
            if files.isEmpty {
                StatusBadge(progress: 1, sending: true, done: true)
            } else {
                Thumbnail(url: files[0], side: 44)
                    .overlay { FileDrag(urls: files, model: model) }
                    .overlay(alignment: .bottomTrailing) {
                        StatusBadge(progress: 1, sending: false, done: true)
                            .frame(width: 18, height: 18).offset(x: 5, y: 5)
                            .allowsHitTesting(false)
                    }
                    .help("Drag it into any app")
                    .transition(.scale(scale: 0.6).combined(with: .opacity))
            }
        }
    }

    @ViewBuilder private var texts: some View {
        VStack(alignment: .leading, spacing: 2) {
            switch stage {
            case .running(let transfer):
                Text(transfer.title).font(.system(size: 13, weight: .semibold)).lineLimit(1).truncationMode(.middle)
                TimelineView(.periodic(from: .now, by: 1)) { _ in
                    Text(transfer.detail)
                        .font(.system(size: 11).monospacedDigit()).foregroundStyle(.white.opacity(0.55))
                }
            case .done(let title, let detail, _, _):
                Text(title).font(.system(size: 13, weight: .semibold)).lineLimit(1)
                if let detail {
                    Text(detail).font(.system(size: 12)).foregroundStyle(.white.opacity(0.6))
                        .lineLimit(1).truncationMode(.middle)
                }
            }
        }
    }

    @ViewBuilder private var trailing: some View {
        switch stage {
        case .running(let transfer):
            Text(transfer.progress, format: .percent.precision(.fractionLength(0)))
                .font(.system(size: 20, weight: .semibold, design: .rounded).monospacedDigit())
                .contentTransition(.numericText(value: transfer.progress))
                .animation(.snappy, value: transfer.progress)
            IconButton(icon: "xmark", help: "Cancel") { model.cancelTransfer() }
        case .done(_, _, let files, let partial):
            if !files.isEmpty {
                HStack(spacing: 8) {
                    if partial {
                        PillButton(title: "Delete") { model.discard(files) }
                        PillButton(title: "Keep", prominent: true) { model.show(.idle) }
                    } else {
                        PillButton(title: "Copy") { model.copy(files) }
                        PillButton(title: "Show", prominent: true) { model.reveal(files) }
                    }
                }
                .fixedSize()
            }
        }
    }
}

/// Progress ring with an arrow that fills in and becomes a check mark when `done`.
struct StatusBadge: View {
    var progress: Double
    var sending: Bool
    var done: Bool

    var body: some View {
        let color: Color = done || !sending ? .green : .accentColor
        GeometryReader { proxy in
            let side = min(proxy.size.width, proxy.size.height)
            ZStack {
                Circle().fill(color.opacity(done ? 1 : 0.18))
                Circle().inset(by: side * 0.04).trim(from: 0, to: done ? 1 : progress)
                    .stroke(color, style: StrokeStyle(lineWidth: side * 0.08, lineCap: .round))
                    .rotationEffect(.degrees(-90))
                Image(systemName: done ? "checkmark" : sending ? "arrow.up" : "arrow.down")
                    .font(.system(size: side * 0.42, weight: .bold))
                    .contentTransition(.symbolEffect(.replace))
            }
            .frame(width: side, height: side)
            .position(x: proxy.size.width / 2, y: proxy.size.height / 2)
        }
        .animation(.linear(duration: 0.25), value: progress)
        .animation(.spring(response: 0.4, dampingFraction: 0.6), value: done)
    }
}
