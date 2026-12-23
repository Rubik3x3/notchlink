// The settings window: keyboard shortcuts and the notification history. Opened from the menu bar.
import AppKit
import SwiftUI

/// Opens the window. A plain NSWindow because SwiftUI's settings scene doesn't open reliably from a menu bar app.
@MainActor
enum SettingsWindow {
    private static var window: NSWindow?

    static func show(_ model: AppModel) {
        if window == nil {
            let window = NSWindow(contentViewController: NSHostingController(rootView: SettingsView(model: model)))
            window.title = String(localized: "NotchLink Settings")
            window.styleMask = [.titled, .closable]
            window.isReleasedWhenClosed = false
            window.center()
            self.window = window
        }
        NSApp.activate()
        window?.makeKeyAndOrderFront(nil)
    }
}

struct SettingsView: View {
    let model: AppModel

    var body: some View {
        Form {
            Section {
                ForEach(ShortcutAction.allCases, id: \.self) { ShortcutRow(action: $0, shortcuts: model.shortcuts) }
            } header: {
                Text("Keyboard shortcuts")
            } footer: {
                Text("They work from any app. Use ⌘ or ⌃ with another key.").foregroundStyle(.secondary)
            }
            Section {
                Toggle("Keep notification history", isOn: Binding(
                    get: { model.history.enabled },
                    set: { model.history.enabled = $0 }))
                Button("Clear History…") { model.clearHistory() }.disabled(model.history.entries.isEmpty)
            } header: {
                Text("Notifications")
            } footer: {
                Text("Kept only on this Mac, for 7 days. Verification codes are never saved.").foregroundStyle(.secondary)
            }
        }
        .formStyle(.grouped)
        .frame(width: 460)
        .fixedSize()
    }
}

/// An action and its keys. Click the keys to record others.
private struct ShortcutRow: View {
    let action: ShortcutAction
    let shortcuts: Shortcuts
    @State private var monitor: Any?

    private var title: LocalizedStringKey {
        switch action {
        case .open: "Open the notch"
        case .clipboard: "Send the clipboard"
        case .history: "Notification history"
        case .scan: "Scan a document"
        case .ring: "Make it ring"
        }
    }

    var body: some View {
        LabeledContent {
            HStack(spacing: 6) {
                Button(action: monitor == nil ? record : stop) {
                    Group {
                        if monitor != nil {
                            Text("Press the keys…").foregroundStyle(.secondary)
                        } else if let combo = shortcuts.combos[action] {
                            Text(combo.label)
                        } else {
                            Text("Record").foregroundStyle(.secondary)
                        }
                    }
                    .frame(minWidth: 110)
                }
                Button { change(to: nil) } label: { Image(systemName: "xmark.circle.fill") }
                    .buttonStyle(.plain).foregroundStyle(.secondary)
                    .help("Remove shortcut").accessibilityLabel(Text("Remove shortcut"))
                    .opacity(shortcuts.combos[action] == nil ? 0 : 1)
                    .disabled(shortcuts.combos[action] == nil)
            }
        } label: {
            Text(title)
            if shortcuts.taken.contains(action) {
                Text("Another app already uses these keys").foregroundStyle(.orange)
            }
        }
        .onDisappear(perform: stop)
        // Closing or leaving the window while recording would keep every shortcut off.
        .onReceive(NotificationCenter.default.publisher(for: NSWindow.didResignKeyNotification)) { _ in stop() }
    }

    private func record() {
        shortcuts.pause()
        monitor = NSEvent.addLocalMonitorForEvents(matching: .keyDown) { event in
            if event.keyCode == 53, event.modifierFlags.isDisjoint(with: [.command, .control]) {  // Esc
                stop()
            } else if let combo = KeyCombo(event) {
                change(to: combo)
            } else {
                NSSound.beep()
            }
            return nil
        }
    }

    private func change(to combo: KeyCombo?) {
        shortcuts.set(combo, for: action)
        stop()
        shortcuts.resume()
    }

    private func stop() {
        guard let monitor else { return }
        NSEvent.removeMonitor(monitor)
        self.monitor = nil
        shortcuts.resume()
    }
}
