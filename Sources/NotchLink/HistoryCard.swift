// The notification history inside the island. Click a notification to copy its text. Shown by IslandView.
import SwiftUI

struct HistoryCard: View {
    let entries: [NotificationHistory.Entry]
    let copy: (String) -> Void
    /// The one just copied, which shows a check mark.
    @State private var copied: UUID?

    var body: some View {
        if entries.isEmpty {
            Text("No notifications yet")
                .font(.system(size: 13)).foregroundStyle(.white.opacity(0.55))
                .frame(maxWidth: .infinity).padding(.vertical, 24)
        } else {
            ScrollView {
                LazyVStack(spacing: 6) { ForEach(entries, content: row) }
            }
            .scrollIndicators(.never)
            // Fits in IslandPanel.canvas; with few notifications the island is only as tall as they need.
            .frame(height: min(CGFloat(entries.count) * 64 - 6, 236))
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
    }

    private func row(_ entry: NotificationHistory.Entry) -> some View {
        Button {
            copy(entry.text.isEmpty ? entry.title : entry.text)
            copied = entry.id
        } label: {
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Text(entry.title.isEmpty ? entry.app : entry.title).font(.system(size: 12, weight: .semibold))
                    if !entry.title.isEmpty {
                        Text(entry.app).font(.system(size: 11)).foregroundStyle(.white.opacity(0.45))
                    }
                    Spacer(minLength: 8)
                    if copied == entry.id {
                        Label("Copied", systemImage: "checkmark").font(.system(size: 11, weight: .medium))
                            .foregroundStyle(.green)
                    } else {
                        Text(entry.date, format: .relative(presentation: .named))
                            .font(.system(size: 11)).foregroundStyle(.white.opacity(0.45))
                    }
                }
                .lineLimit(1)
                Text(entry.text).font(.system(size: 12)).foregroundStyle(.white.opacity(0.7))
                    .lineLimit(2).multilineTextAlignment(.leading)
            }
            .padding(.horizontal, 12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .frame(height: 58)
            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(.white.opacity(0.06)))
            .contentShape(Rectangle())
        }
        .buttonStyle(PressStyle())
        .help("Copy")
    }
}
