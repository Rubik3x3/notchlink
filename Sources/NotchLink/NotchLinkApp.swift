// Entry point: no Dock icon, just a menu bar icon and the island in the notch.
import AppKit
import ServiceManagement
import LocalSendKit
import SwiftUI

@main
struct NotchLinkApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) private var delegate

    var body: some Scene {
        MenuBarExtra {
            MenuContent(model: delegate.model)
        } label: {
            Image(nsImage: menuBarIcon)
        }
    }
}

/// Menu bar icon: the notch hanging from the top edge of the screen and an arrow going into it
/// (dropping a file on the notch). A template image, so macOS paints it white or black to match the bar.
private let menuBarIcon: NSImage = {
    let image = NSImage(size: NSSize(width: 18, height: 18), flipped: true) { _ in
        guard let context = NSGraphicsContext.current?.cgContext else { return false }
        context.setFillColor(NSColor.black.cgColor)
        context.setStrokeColor(NSColor.black.cgColor)
        context.fill(CGRect(x: 1, y: 2, width: 16, height: 1.6))  // edge of the screen
        let notch = NotchShape(topRadius: 1.5, bottomRadius: 2.5).path(in: CGRect(x: 2.5, y: 2, width: 13, height: 6))
        context.addPath(notch.cgPath)
        context.fillPath()
        context.setLineWidth(1.8)
        context.setLineCap(.round)
        context.setLineJoin(.round)
        // The arrow's shaft, then its head.
        context.move(to: CGPoint(x: 9, y: 16.5))
        context.addLine(to: CGPoint(x: 9, y: 10.6))
        context.move(to: CGPoint(x: 6, y: 13.4))
        context.addLine(to: CGPoint(x: 9, y: 10.4))
        context.addLine(to: CGPoint(x: 12, y: 13.4))
        context.strokePath()
        return true
    }
    image.isTemplate = true
    return image
}()

@MainActor
final class AppDelegate: NSObject, NSApplicationDelegate {
    let model = AppModel()
    private var panel: IslandPanel?

    func applicationDidFinishLaunching(_ notification: Notification) {
        model.start()
        // Registered as a login item on first launch; afterwards the menu toggle decides.
        if !UserDefaults.standard.bool(forKey: "loginItemSet") {
            try? SMAppService.mainApp.register()
            UserDefaults.standard.set(true, forKey: "loginItemSet")
        }
        let panel = IslandPanel(model: model)
        panel.orderFrontRegardless()
        self.panel = panel
        NotificationCenter.default.addObserver(forName: NSApplication.didChangeScreenParametersNotification,
                                               object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.panel?.screenChanged() }
        }
    }

    /// "Open With NotchLink" from Finder, or `open -a NotchLink file`.
    func application(_ application: NSApplication, open urls: [URL]) {
        model.stage(urls)
    }
}

/// Opens a System Settings pane by its identifier (macOS 13+ style).
private func openSettings(_ pane: String) {
    NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:\(pane)")!)
}

private struct MenuContent: View {
    @Bindable var model: AppModel

    /// Menu title for a device: its name, plus battery level and a bolt while charging when known.
    private func menuTitle(for peer: Peer) -> String {
        guard let level = peer.info.battery else { return peer.info.alias }
        let bolt = peer.info.charging == true ? " ⚡︎" : ""
        return "\(peer.info.alias) · \(level)%\(bolt)"
    }

    /// Turning private mode off asks for confirmation first; turning it on never does.
    private func setPrivateMode(_ on: Bool) {
        let confirmed = on || model.confirm(
            String(localized: "Turn off private mode?"),
            String(localized: """
                Anyone on this network will be able to see your name and ask to send you files. \
                Turn it back on once you've added the new device.
                """),
            action: String(localized: "Turn Off"))
        if confirmed { model.privateMode = on }
    }

    /// Turning auto-accept on asks for confirmation first; turning it off never does.
    private func setAutoAccept(_ on: Bool) {
        let confirmed = !on || model.confirm(
            String(localized: "Accept everything without asking?"),
            String(localized: "With private mode off, anyone on the network could drop files on you without notice."),
            action: String(localized: "Accept All"))
        if confirmed { model.autoAccept = on }
    }

    var body: some View {
        Section("Devices") {
            if let missing = model.missingPhone {
                Button("Reconnect \(missing.peer.info.alias)") { model.reconnect() }
            } else if model.peers.isEmpty {
                Text("None: open NotchLink on your phone")
            }
            ForEach(model.peers) { peer in
                Menu(menuTitle(for: peer)) {
                    Button("Send Files…") { model.pickFiles(for: peer) }
                    Button("Send Clipboard") { model.sendClipboard(to: peer) }
                    if peer.isMobile {
                        Divider()
                        Button("Make It Ring") { model.ring(peer) }
                        Button("View Screen") { model.mirror(peer) }
                        Button("Front Camera") { model.mirror(peer, camera: "front") }
                        Button("Rear Camera") { model.mirror(peer, camera: "back") }
                        Button("Scan a document") { model.scan(with: peer) }
                        Button("Pair over Wi-Fi…") { model.pairWireless() }
                    }
                }
            }
        }
        if !model.setup.ready {
            Section("Needs setup on this Mac") {
                if !model.setup.screenSharing {
                    Button("Screen Sharing: control the Mac from your phone…") {
                        openSettings("com.apple.Sharing-Settings.extension")
                    }
                }
                if !model.setup.accessibility {
                    Button("Accessibility: music, volume and lock from your phone…") {
                        RemoteControl.requestAccessibility()
                        openSettings("com.apple.preference.security?Privacy_Accessibility")
                    }
                }
                if !model.setup.wakeOnLAN {
                    Button("Network access: wake it from your phone…") {
                        model.explain(String(localized: "Wake from your phone"),
                                      String(localized: "In Battery → Options, turn on \"Wake for network access\"."))
                        openSettings("com.apple.Battery-Settings.extension")
                    }
                }
                if !model.setup.scrcpy {
                    Button("scrcpy: view your phone's screen and camera…") {
                        NSPasteboard.general.clearContents()
                        NSPasteboard.general.setString("brew install scrcpy", forType: .string)
                        model.explain(String(localized: "Command copied"),
                                      String(localized: "Paste it in Terminal: brew install scrcpy"))
                    }
                }
            }
        }
        Divider()
        Button("Send Files…") { model.pickFiles() }
        Section("Security") {
            Toggle("Private mode: only my devices", isOn: Binding(
                get: { model.privateMode },
                set: { setPrivateMode($0) }))
            Toggle("Accept everything automatically", isOn: Binding(
                get: { model.autoAccept },
                set: { setAutoAccept($0) }))
            if !model.trusted.isEmpty {
                Button("Forget Trusted Devices (\(model.trusted.count))…") { model.forgetTrusted() }
            }
        }
        Button("Open Downloads") {
            NSWorkspace.shared.open(FileManager.default.urls(for: .downloadsDirectory, in: .userDomainMask)[0])
        }
        Button("Pair a Phone…") { model.startPairing() }
        Button("Find Devices") { model.reconnect() }
        if model.history.enabled { Button("Notification history") { model.toggleHistory() } }
        Button("Settings…") { SettingsWindow.show(model) }.keyboardShortcut(",")
        Toggle("Open at Login", isOn: Binding(
            get: { SMAppService.mainApp.status == .enabled },
            set: { on in
                if on {
                    try? SMAppService.mainApp.register()
                } else {
                    try? SMAppService.mainApp.unregister()
                }
            }))
        Divider()
        Button("NotchLink on GitHub") { NSWorkspace.shared.open(URL(string: "https://github.com/Rubik3x3/notchlink")!) }
        Button("Quit NotchLink") { NSApp.terminate(nil) }.keyboardShortcut("q")
    }
}
