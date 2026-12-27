// The timer card in the open notch: choose how long, watch what is left, or stop it once it goes off.
// Shown by IslandView for `Island.timer`; the state lives in Countdown and the actions in AppModel.
import SwiftUI

struct TimerCard: View {
    let model: AppModel
    @State private var typed = ""
    @FocusState private var writing: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var countdown: Countdown { model.countdown }
    private let presets = [5, 10, 30, 60]  // minutes

    var body: some View {
        Group {
            if countdown.ringing {
                HStack(spacing: 12) {
                    CardIcon(name: "timer").wiggling(!reduceMotion)
                    Text("Time's up").font(.system(size: 15, weight: .semibold))
                    Spacer(minLength: 8)
                    PillButton(title: "Stop", prominent: true) { model.stopTimer() }.fixedSize()
                }
            } else if let end = countdown.end {
                HStack(spacing: 12) {
                    CardIcon(name: "timer")
                    VStack(alignment: .leading, spacing: 2) {
                        TimelineView(.periodic(from: .now, by: 1)) { context in
                            Text(Countdown.text(countdown.left(at: context.date)))
                                .font(.system(size: 22, weight: .semibold).monospacedDigit())
                        }
                        Text("Rings at \(end.formatted(date: .omitted, time: .shortened))")
                            .font(.system(size: 12)).foregroundStyle(.white.opacity(0.6))
                    }
                    Spacer(minLength: 8)
                    PillButton(title: "Cancel") { model.stopTimer() }.fixedSize()
                }
            } else {
                choose
            }
        }
        .onChange(of: writing) { model.writing = writing }
        .onDisappear { model.writing = false }
    }

    private var choose: some View {
        VStack(spacing: 10) {
            HStack(spacing: 8) {
                ForEach(presets, id: \.self) { minutes in
                    PillButton(title: LocalizedStringKey(Duration.seconds(minutes * 60).formatted(
                        .units(allowed: [.hours, .minutes], width: .abbreviated)))) { model.startTimer(minutes * 60) }
                }
            }
            HStack(spacing: 8) {
                TextField("1:30, 45 or 2h15", text: $typed)
                    .textFieldStyle(.plain)
                    .font(.system(size: 13).monospacedDigit())
                    .focused($writing)
                    .onSubmit(start)
                    .onExitCommand { writing = false }
                Button(action: start) {
                    Image(systemName: "play.circle.fill").font(.system(size: 20))
                        .foregroundStyle(seconds == nil ? .white.opacity(0.25) : Color.accentColor)
                }
                .buttonStyle(PressStyle())
                .disabled(seconds == nil)
                .accessibilityLabel(Text("Start"))
            }
            .padding(.leading, 14).padding(.trailing, 6)
            .frame(height: 34)
            .background(Capsule().fill(.white.opacity(writing ? 0.16 : 0.1)))
            .animation(.easeOut(duration: 0.15), value: writing)
        }
    }

    private var seconds: Int? { Countdown.seconds(from: typed) }

    private func start() {
        guard let seconds else { return }
        writing = false
        model.startTimer(seconds)
    }
}
