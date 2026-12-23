// Keyboard shortcuts that work from any app. The user picks the keys in SettingsView; AppModel does the action.
// Uses Carbon's hot keys: old, but the only system API that needs no Accessibility permission.
import AppKit
import Carbon.HIToolbox
import Observation

/// What a shortcut can do. The raw value is how it is saved.
enum ShortcutAction: String, CaseIterable, Codable {
    case open, clipboard, history, scan, ring
}

/// A key with its modifiers.
struct KeyCombo: Codable, Equatable {
    var keyCode: UInt32
    /// Carbon's modifier bits (cmdKey, optionKey…).
    var modifiers: UInt32
    /// The key as printed on the keyboard it was recorded on.
    var key: String

    /// "⌃⌥N", in the order macOS menus use.
    var label: String {
        let symbols = [(controlKey, "⌃"), (optionKey, "⌥"), (shiftKey, "⇧"), (cmdKey, "⌘")]
        return symbols.filter { modifiers & UInt32($0.0) != 0 }.map(\.1).joined() + key
    }

    init(keyCode: Int, modifiers: Int, key: String) {
        (self.keyCode, self.modifiers, self.key) = (UInt32(keyCode), UInt32(modifiers), key)
    }

    /// The shortcut in a key press. nil if it would get in the way of typing: it needs ⌘ or ⌃, or to be a function key.
    init?(_ event: NSEvent) {
        let flags = event.modifierFlags
        let pairs: [(NSEvent.ModifierFlags, Int)] = [(.command, cmdKey), (.option, optionKey),
                                                     (.shift, shiftKey), (.control, controlKey)]
        let modifiers = pairs.filter { flags.contains($0.0) }.reduce(0) { $0 | $1.1 }
        let functionKey = Self.functionKeys.firstIndex(of: Int(event.keyCode))
        guard functionKey != nil || modifiers & (cmdKey | controlKey) != 0 else { return nil }
        let printed = event.characters(byApplyingModifiers: [])?.uppercased() ?? ""
        let name = functionKey.map { "F\($0 + 1)" } ?? Self.names[Int(event.keyCode)] ?? printed
        guard !name.isEmpty else { return nil }
        self.init(keyCode: Int(event.keyCode), modifiers: modifiers, key: name)
    }

    private static let functionKeys = [kVK_F1, kVK_F2, kVK_F3, kVK_F4, kVK_F5, kVK_F6, kVK_F7, kVK_F8, kVK_F9, kVK_F10,
                                       kVK_F11, kVK_F12, kVK_F13, kVK_F14, kVK_F15, kVK_F16, kVK_F17, kVK_F18, kVK_F19]
    /// Keys that print nothing visible.
    private static let names = [kVK_Space: "␣", kVK_Return: "↩", kVK_Tab: "⇥", kVK_Delete: "⌫", kVK_Escape: "⎋",
                                kVK_LeftArrow: "←", kVK_RightArrow: "→", kVK_UpArrow: "↑", kVK_DownArrow: "↓"]
}

@MainActor @Observable
final class Shortcuts {
    private static let key = "shortcuts"
    private static let initial: [ShortcutAction: KeyCombo] = [
        .open: KeyCombo(keyCode: kVK_ANSI_N, modifiers: controlKey | optionKey, key: "N"),
        .clipboard: KeyCombo(keyCode: kVK_ANSI_V, modifiers: controlKey | optionKey, key: "V"),
        .history: KeyCombo(keyCode: kVK_ANSI_H, modifiers: controlKey | optionKey, key: "H"),
    ]

    private(set) var combos: [ShortcutAction: KeyCombo]
    /// The ones macOS refused, because another app has them.
    private(set) var taken: Set<ShortcutAction> = []
    /// What to do when one is pressed.
    @ObservationIgnored var onPress: ((ShortcutAction) -> Void)?
    @ObservationIgnored private var registered: [EventHotKeyRef] = []
    @ObservationIgnored private var handler: EventHandlerRef?
    @ObservationIgnored private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        let saved = defaults.data(forKey: Self.key).flatMap { try? JSONDecoder().decode([String: KeyCombo].self, from: $0) }
        combos = saved.map { saved in
            Dictionary(uniqueKeysWithValues: saved.compactMap { name, combo in
                ShortcutAction(rawValue: name).map { ($0, combo) }
            })
        } ?? Self.initial
    }

    /// Changes the keys of an action; nil leaves it without any. Keys that belonged to another action move to this one.
    func set(_ combo: KeyCombo?, for action: ShortcutAction) {
        combos = combos.filter { $0.value.keyCode != combo?.keyCode || $0.value.modifiers != combo?.modifiers }
        combos[action] = combo
        let named = Dictionary(uniqueKeysWithValues: combos.map { ($0.key.rawValue, $0.value) })
        defaults.set(try? JSONEncoder().encode(named), forKey: Self.key)
    }

    /// Starts listening. Call it at launch and after a change.
    func resume() {
        pause()
        installHandler()
        taken = []
        for (index, action) in ShortcutAction.allCases.enumerated() {
            guard let combo = combos[action] else { continue }
            var reference: EventHotKeyRef?
            let id = EventHotKeyID(signature: 0x4E4C_4E4B, id: UInt32(index))  // "NLNK"
            let status = RegisterEventHotKey(combo.keyCode, combo.modifiers, id, GetEventDispatcherTarget(), 0, &reference)
            if status == noErr, let reference { registered.append(reference) } else { taken.insert(action) }
        }
    }

    /// Stops listening, so the keys reach the field that is recording a new shortcut.
    func pause() {
        registered.forEach { UnregisterEventHotKey($0) }
        registered = []
    }

    private func installHandler() {
        guard handler == nil else { return }
        var type = EventTypeSpec(eventClass: OSType(kEventClassKeyboard), eventKind: UInt32(kEventHotKeyPressed))
        // The callback is a C function: it can't capture, so it gets `self` as a pointer. Shortcuts lives as long as the app.
        InstallEventHandler(GetEventDispatcherTarget(), { _, event, context in
            var id = EventHotKeyID()
            GetEventParameter(event, EventParamName(kEventParamDirectObject), EventParamType(typeEventHotKeyID), nil,
                              MemoryLayout<EventHotKeyID>.size, nil, &id)
            guard let context, Int(id.id) < ShortcutAction.allCases.count else { return OSStatus(eventNotHandledErr) }
            let shortcuts = Unmanaged<Shortcuts>.fromOpaque(context).takeUnretainedValue()
            MainActor.assumeIsolated { shortcuts.onPress?(ShortcutAction.allCases[Int(id.id)]) }
            return noErr
        }, 1, &type, Unmanaged.passUnretained(self).toOpaque(), &handler)
    }
}
