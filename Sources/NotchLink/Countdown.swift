// The timer in the notch: counts down to a moment, keeps the Mac awake meanwhile and plays a sound when it goes off.
// AppModel owns one (`countdown`) and also rings the phone; IslandView shows what is left in the ears and in TimerCard.
import AppKit
import Observation

@MainActor @Observable
final class Countdown {
    /// When it goes off. nil while no timer is running.
    private(set) var end: Date?
    /// It went off and nobody has stopped it yet.
    private(set) var ringing = false

    private var task: Task<Void, Never>?
    private var awake: NSObjectProtocol?
    private var sound: NSSound?

    /// Starts counting `seconds`, replacing any timer already running. Calls `onFinish` when it goes off.
    func start(seconds: Int, onFinish: @escaping @MainActor () -> Void) {
        stop()
        end = .now.addingTimeInterval(TimeInterval(seconds))
        // An idle Mac would go to sleep: the sound wouldn't play and the phone couldn't be reached.
        awake = ProcessInfo.processInfo.beginActivity(options: .idleSystemSleepDisabled, reason: "Timer")
        task = Task { [weak self] in
            // The default clock keeps running while the Mac sleeps, so it goes off on time or right after waking.
            try? await Task.sleep(for: .seconds(seconds))
            guard !Task.isCancelled, let self else { return }
            self.goOff()
            onFinish()
        }
    }

    /// Cancels the timer, or silences it if it already went off.
    func stop() {
        task?.cancel()
        end = nil
        ringing = false
        sound?.stop()
        if let awake { ProcessInfo.processInfo.endActivity(awake) }
        awake = nil
    }

    private func goOff() {
        end = nil
        ringing = true
        if let awake { ProcessInfo.processInfo.endActivity(awake) }
        awake = nil
        sound = NSSound(named: "Glass")
        sound?.loops = true
        sound?.play()
    }

    /// Whole seconds left at `now`, rounded up so it never shows 0:00 while still running.
    func left(at now: Date) -> Int {
        guard let end else { return 0 }
        return max(0, Int(end.timeIntervalSince(now).rounded(.up)))
    }

    /// Reads what the user typed: "25" (minutes), "1:30" (hours and minutes), "1h30", "2h", "45m", "90s".
    /// Returns seconds, or nil if it isn't a time or it is zero.
    nonisolated static func seconds(from text: String) -> Int? {
        let text = text.lowercased().filter { !$0.isWhitespace }
        var total: Int?
        if let match = text.wholeMatch(of: #/(\d{1,4})/#) {
            total = Int(match.1).map { $0 * 60 }
        } else if let match = text.wholeMatch(of: #/(\d{1,3}):([0-5]\d)/#), let hours = Int(match.1), let minutes = Int(match.2) {
            total = hours * 3600 + minutes * 60
        } else if let match = text.wholeMatch(of: #/(?:(\d{1,3})h(\d{1,2}(?![\dm]))?)?(?:(\d{1,4})(?:min|m))?(?:(\d{1,5})s)?/#),
                  match.1 != nil || match.3 != nil || match.4 != nil {
            // Minutes need their unit, or come right after the hours: "1h30" is the same as "1h30m". The lookahead keeps
            // "2h15m" from being read as 2 h, 1 and 5 m.
            let number = { (part: Substring?) in part.flatMap { Int($0) } ?? 0 }
            total = number(match.1) * 3600 + (number(match.2) + number(match.3)) * 60 + number(match.4)
        }
        guard let total, total > 0 else { return nil }
        return total
    }

    /// What is left, written like a clock: "3:25:07", "24:59", "0:05". `short`, for the narrow ears: "3h25" from an hour up.
    nonisolated static func text(_ seconds: Int, short: Bool = false) -> String {
        let hours = seconds / 3600, minutes = seconds % 3600 / 60, rest = seconds % 60
        if hours > 0 {
            return short ? String(format: "%dh%02d", hours, minutes) : String(format: "%d:%02d:%02d", hours, minutes, rest)
        }
        return String(format: "%d:%02d", minutes, rest)
    }
}
