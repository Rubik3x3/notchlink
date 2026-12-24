// What the phone brings to the notch: a notification you can answer, an incoming call and the latest photo.
// Shown by IslandView; the actions live in AppModel.
import LocalSendKit
import SwiftUI

/// A notification, with a field to answer it if the app allows it and how many more are waiting.
struct NotificationCard: View {
    let notification: PhoneNotification
    let waiting: Int
    let model: AppModel
    @State private var answer = ""
    @FocusState private var writing: Bool

    var body: some View {
        VStack(spacing: 12) {
            HStack(alignment: .top, spacing: 12) {
                CardIcon(name: notification.code == nil ? "bell.fill" : "key.fill")
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        Text(notification.app).foregroundStyle(.white.opacity(0.5))
                        if waiting > 0 {
                            Text("\(waiting) more")
                                .foregroundStyle(.white.opacity(0.7))
                                .padding(.horizontal, 6).padding(.vertical, 1)
                                .background(Capsule().fill(.white.opacity(0.12)))
                                .contentTransition(.numericText(value: Double(waiting)))
                        }
                    }
                    .font(.system(size: 11, weight: .medium))
                    if !notification.title.isEmpty {
                        Text(notification.title).font(.system(size: 13, weight: .semibold)).lineLimit(1)
                    }
                    Text(detail).font(.system(size: 12)).foregroundStyle(.white.opacity(0.7)).lineLimit(3)
                }
                Spacer(minLength: 0)
                IconButton(icon: "xmark", help: "Dismiss on both devices") { model.dismissNotification() }
            }
            if notification.canReply == true { replyField }
        }
        .onChange(of: writing) { model.writing = writing }
        // The card may be replaced (a transfer request) while the field still has focus.
        .onDisappear { model.writing = false }
    }

    private var detail: String {
        guard let code = notification.code else { return notification.text }
        return String(localized: "Code \(code) copied · ⌘V")
    }

    private var replyField: some View {
        HStack(spacing: 8) {
            TextField("Reply…", text: $answer)
                .textFieldStyle(.plain)
                .font(.system(size: 13))
                .focused($writing)
                .onSubmit(send)
                .onExitCommand { writing = false }
            Button(action: send) {
                Image(systemName: "arrow.up.circle.fill").font(.system(size: 20))
                    .foregroundStyle(canSend ? Color.accentColor : .white.opacity(0.25))
            }
            .buttonStyle(PressStyle())
            .disabled(!canSend)
            .accessibilityLabel(Text("Send"))
        }
        .padding(.leading, 14).padding(.trailing, 6)
        .frame(height: 34)
        .background(Capsule().fill(.white.opacity(writing ? 0.16 : 0.1)))
        .animation(.easeOut(duration: 0.15), value: writing)
    }

    private var canSend: Bool { !answer.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

    private func send() {
        guard canSend else { return }
        model.reply(answer)
        answer = ""
        writing = false
    }
}

/// The phone is ringing. Silencing stops the sound without declining, like the phone's volume key.
struct CallCard: View {
    let call: PhoneCall
    let silenced: Bool
    let silence: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        HStack(spacing: 12) {
            CardIcon(name: silenced ? "bell.slash.fill" : "phone.fill", tint: .green)
                .wiggling(!silenced && !reduceMotion)
            VStack(alignment: .leading, spacing: 2) {
                Text(call.name).font(.system(size: 15, weight: .semibold)).lineLimit(1)
                Text(silenced ? "Silenced" : "Incoming call")
                    .font(.system(size: 12)).foregroundStyle(.white.opacity(0.6))
                    .contentTransition(.opacity)
            }
            Spacer(minLength: 8)
            if !silenced { PillButton(title: "Silence", action: silence).fixedSize() }
        }
        .animation(.smooth(duration: 0.25), value: silenced)
    }
}

/// The phone is ringing because the user is looking for it, with a button to stop it from here.
struct RingingCard: View {
    let phone: String
    let stop: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        HStack(spacing: 12) {
            CardIcon(name: "bell.fill")
                .wiggling(!reduceMotion)
            VStack(alignment: .leading, spacing: 2) {
                Text("Ringing…").font(.system(size: 15, weight: .semibold))
                Text("Tap Stop on \(phone) when you find it")
                    .font(.system(size: 12)).foregroundStyle(.white.opacity(0.6)).lineLimit(2)
            }
            Spacer(minLength: 8)
            PillButton(title: "Stop", action: stop).fixedSize()
        }
    }
}

/// The photo or screenshot just taken on the phone, ready to drag, copy or read.
struct PhotoCard: View {
    let url: URL
    let model: AppModel

    var body: some View {
        HStack(spacing: 14) {
            Thumbnail(url: url, side: 84)
                .overlay { FileDrag(urls: [url], model: model) }
                .hoverLift()
            VStack(alignment: .leading, spacing: 8) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("New photo").font(.system(size: 13, weight: .semibold))
                    Text("Drag it into any app").font(.system(size: 12)).foregroundStyle(.white.opacity(0.6))
                }
                HStack(spacing: 8) {
                    PillButton(title: "Copy", prominent: true) { model.copy([url]) }
                    PillButton(title: "Copy Text") { model.copyText(in: url) }
                    PillButton(title: "Save") { model.save(url) }
                }
            }
        }
    }
}

struct CardIcon: View {
    let name: String
    var tint: Color = .accentColor

    var body: some View {
        Image(systemName: name)
            .font(.system(size: 17, weight: .semibold))
            .contentTransition(.symbolEffect(.replace))
            .frame(width: 40, height: 40)
            .background(Circle().fill(tint.gradient))
    }
}

private extension View {
    /// Shakes the icon while `active`, like a ringing bell. macOS 14 doesn't have that effect and pulses instead.
    @ViewBuilder func wiggling(_ active: Bool) -> some View {
        if #available(macOS 15, *) {
            symbolEffect(.wiggle, options: .repeating, isActive: active)
        } else {
            symbolEffect(.pulse, options: .repeating, isActive: active)
        }
    }
}
