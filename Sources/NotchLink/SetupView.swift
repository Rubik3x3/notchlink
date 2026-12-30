// The setup window: what NotchLink needs from macOS, how to get the Android app and pairing. Opens by itself the first
// time (see AppDelegate); later, from the menu bar, it only shows this Mac's settings.
import AppKit
import ServiceManagement
import SwiftUI

/// Opens the window. While it is open the app has a Dock icon: otherwise it would be hard to come back from System Settings.
@MainActor
enum SetupWindow {
    fileprivate static var window: NSWindow?

    /// `firstTime` adds the welcome, the Android app and pairing to this Mac's settings.
    static func show(_ model: AppModel, firstTime: Bool = false) {
        if window == nil {
            let view = SetupView(model: model, steps: firstTime ? SetupView.Step.allCases : [.mac])
            let window = NSWindow(contentViewController: NSHostingController(rootView: view))
            window.title = "NotchLink"
            window.styleMask = [.titled, .closable, .fullSizeContentView]
            window.titlebarAppearsTransparent = true
            window.titleVisibility = .hidden
            window.isReleasedWhenClosed = false
            window.center()
            self.window = window
        }
        NSApp.setActivationPolicy(.regular)
        NSApp.activate()
        window?.makeKeyAndOrderFront(nil)
    }

    fileprivate static func closed() {
        window = nil
        NSApp.setActivationPolicy(.accessory)
    }
}

/// Whether NotchLink opens when the user logs in.
enum LoginItem {
    static var isOn: Bool { SMAppService.mainApp.status == .enabled }

    /// If the user turned it off in System Settings, only they can turn it on again, so this takes them there.
    static func set(_ on: Bool) {
        guard on else { return (try? SMAppService.mainApp.unregister()) ?? () }
        try? SMAppService.mainApp.register()
        if SMAppService.mainApp.status == .requiresApproval { SMAppService.openSystemSettingsLoginItems() }
    }
}

struct SetupView: View {
    enum Step: CaseIterable { case welcome, mac, app, pair }

    let model: AppModel
    let steps: [Step]
    @State private var index = 0
    @State private var openAtLogin = LoginItem.isOn
    @State private var commandCopied = false

    private static let androidApp = "https://github.com/Rubik3x3/notchlink/releases/latest/download/NotchLink.apk"
    private var step: Step { steps[index] }
    private var isLast: Bool { index == steps.count - 1 }

    var body: some View {
        VStack(spacing: 0) {
            Group {
                switch step {
                case .welcome: welcome
                case .mac: mac
                case .app: app
                case .pair: pair
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            buttons
        }
        .frame(width: 540, height: 600)
        .onReceive(NotificationCenter.default.publisher(for: NSWindow.willCloseNotification)) { note in
            guard note.object as? NSWindow === SetupWindow.window else { return }
            UserDefaults.standard.set(true, forKey: "setupDone")
            model.start()  // in case it was closed before the first step
            SetupWindow.closed()
        }
    }

    private var buttons: some View {
        HStack {
            if index > 0 { Button("Back") { index -= 1 } }
            Spacer()
            Button(action: next) { Text(nextTitle).frame(minWidth: 90) }
                .buttonStyle(.borderedProminent)
                .tint(.blue)  // with a graphite accent color the white text is hard to read and the button looks disabled
                .keyboardShortcut(.defaultAction)
        }
        .overlay {
            if steps.count > 1 {
                HStack(spacing: 7) {
                    ForEach(steps.indices, id: \.self) { dot in
                        Circle().fill(dot == index ? Color.primary : .secondary.opacity(0.35)).frame(width: 6, height: 6)
                    }
                }
                .accessibilityHidden(true)
            }
        }
        .controlSize(.large)
        .padding(20)
    }

    private var nextTitle: LocalizedStringKey {
        if step == .welcome { return "Get Started" }
        if step == .pair, model.phone == nil { return "Not Now" }
        return isLast ? "Done" : "Continue"
    }

    private func next() {
        // macOS asks for the Local Network permission as soon as the app looks for the phone: now that the next step explains it.
        if step == .welcome { model.start() }
        guard !isLast else { return SetupWindow.window?.close() ?? () }
        index += 1
        if step == .pair { model.startPairing() }
    }

    // MARK: Steps

    private var welcome: some View {
        VStack(spacing: 10) {
            // The file is a full square: macOS rounds it in the Dock, but not here.
            Image(nsImage: NSApp.applicationIconImage).resizable().frame(width: 112, height: 112)
                .clipShape(RoundedRectangle(cornerRadius: 26, style: .continuous))
                .shadow(color: .black.opacity(0.15), radius: 8, y: 3)
                .padding(.bottom, 14)
            title("Your phone, in your Mac's notch")
            text("Send files, answer messages and silence calls from the Mac.")
        }
    }

    private var mac: some View {
        VStack(spacing: 0) {
            title("Set Up This Mac").padding(.top, 16)
            Form {
                Section {
                    SettingRow(icon: "wifi", title: "Local Network", detail: "Finds your phone and connects to it.",
                               isOn: model.localNetwork, action: "Open Settings") {
                        openSettings("com.apple.preference.security?Privacy_LocalNetwork")
                    }
                    SettingRow(icon: "power", title: "Open at Login", detail: "Your phone finds this Mac as soon as you log in.") {
                        Toggle("Open at Login", isOn: $openAtLogin).labelsHidden()
                    }
                    .onChange(of: openAtLogin) { _, on in if on != LoginItem.isOn { LoginItem.set(on) } }
                }
                Section("Optional") {
                    SettingRow(icon: "accessibility", title: "Accessibility", detail: "Music, volume and lock from your phone.",
                               isOn: model.setup.accessibility, action: "Turn On…") {
                        RemoteControl.requestAccessibility()
                        openSettings("com.apple.preference.security?Privacy_Accessibility")
                    }
                    SettingRow(icon: "rectangle.inset.filled.and.person.filled", title: "Screen Sharing",
                               detail: "See and control this Mac from your phone.",
                               isOn: model.setup.screenSharing, action: "Turn On…") {
                        openSettings("com.apple.Sharing-Settings.extension")
                    }
                    SettingRow(icon: "powersleep", title: "Wake for network access",
                               detail: "Wake this Mac from your phone. It is under Options.",
                               isOn: model.setup.wakeOnLAN, action: "Turn On…") {
                        openSettings("com.apple.Battery-Settings.extension")
                    }
                    SettingRow(icon: "network", title: "Away from Home",
                               detail: "Reach your phone from any network with Tailscale. Install it on both, with the same account.",
                               isOn: model.setup.tailscale, action: "Get Tailscale") {
                        NSWorkspace.shared.open(URL(string: "https://tailscale.com/download/mac")!)
                    }
                    SettingRow(icon: "smartphone", title: "scrcpy",
                               detail: "See your phone's screen and camera here. Paste the command in Terminal. It needs Homebrew.",
                               isOn: model.setup.scrcpy, action: commandCopied ? "Copied" : "Copy Command") {
                        model.copyToPasteboard("brew install scrcpy")
                        commandCopied = true
                    }
                }
            }
            .formStyle(.grouped)
            .scrollBounceBehavior(.basedOnSize)
        }
        .task {
            // The user changes these in System Settings, which doesn't tell anyone.
            while !Task.isCancelled, SetupWindow.window != nil {
                await model.checkSetup()
                model.announce()
                openAtLogin = LoginItem.isOn
                try? await Task.sleep(for: .seconds(2))
            }
        }
    }

    private var app: some View {
        VStack(spacing: 10) {
            QRCode(text: Self.androidApp).frame(width: 200, height: 200).padding(.bottom, 14)
            title("Get the Android App")
            text("Point your phone's camera at the code to download it. The phone will ask for permission to install apps from the browser.")
        }
    }

    private var pair: some View {
        VStack(spacing: 10) {
            Image(systemName: model.phone == nil ? "qrcode.viewfinder" : "checkmark.circle.fill")
                .font(.system(size: 64, weight: .light))
                .foregroundStyle(model.phone == nil ? Color.primary : .green)
                .contentTransition(.symbolEffect(.replace))
                .padding(.bottom, 14)
            if let phone = model.phone {
                title("Paired with \(phone.info.alias)")
                text("On the phone, choose what shows up on this Mac: notifications, calls and new photos.")
            } else {
                title("Pair Your Phone")
                text("The code is in the notch, at the top of the screen. On the phone, open NotchLink, tap Pair and point it at the code.")
                Button("Show Code") { model.startPairing() }.controlSize(.large).padding(.top, 8)
                    .opacity(model.island.kind == "pairing" ? 0 : 1)
            }
        }
    }

    private func title(_ key: LocalizedStringKey) -> some View {
        Text(key).font(.title.bold()).multilineTextAlignment(.center)
    }

    private func text(_ key: LocalizedStringKey) -> some View {
        Text(key).foregroundStyle(.secondary).multilineTextAlignment(.center)
            .frame(maxWidth: 380).fixedSize(horizontal: false, vertical: true)
    }
}

/// A setting with its control on the right.
private struct SettingRow<Control: View>: View {
    let icon: String
    let title: LocalizedStringKey
    let detail: LocalizedStringKey
    @ViewBuilder let control: Control

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: icon).font(.title3).foregroundStyle(.secondary).frame(width: 26)
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                Text(detail).font(.callout).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 8)
            control
        }
    }
}

private extension SettingRow where Control == PermissionControl {
    init(icon: String, title: LocalizedStringKey, detail: LocalizedStringKey, isOn: Bool, action: LocalizedStringKey,
         turnOn: @escaping () -> Void) {
        self.init(icon: icon, title: title, detail: detail) { PermissionControl(isOn: isOn, action: action, turnOn: turnOn) }
    }
}

/// A check when a macOS setting is on, or a button to turn it on.
private struct PermissionControl: View {
    let isOn: Bool
    let action: LocalizedStringKey
    let turnOn: () -> Void

    var body: some View {
        if isOn {
            Image(systemName: "checkmark.circle.fill").font(.title3).foregroundStyle(.green).accessibilityLabel(Text("On"))
        } else {
            Button(action, action: turnOn)
        }
    }
}

/// Opens a System Settings pane by its identifier (macOS 13+ style).
@MainActor private func openSettings(_ pane: String) {
    NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:\(pane)")!)
}
