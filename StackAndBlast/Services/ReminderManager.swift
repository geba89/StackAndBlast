import Foundation
import Observation
import UserNotifications

/// The optional evening reminder to play the Daily Challenge. Off until the player turns it on.
@Observable
final class ReminderManager {

    static let shared = ReminderManager()

    /// Evening, when there's still time to save the streak.
    private static let hour = 19
    /// Reminders planned ahead. After that many days without opening the app, it stays quiet.
    private static let daysAhead = 7

    private let defaults = UserDefaults.standard
    private let center = UNUserNotificationCenter.current()

    private(set) var isEnabled: Bool {
        didSet { defaults.set(isEnabled, forKey: "reminder_enabled") }
    }

    private init() { isEnabled = defaults.bool(forKey: "reminder_enabled") }

    /// Turn the reminder on (asking for permission the first time) or off. Returns whether it is
    /// on afterwards: `false` after `setEnabled(true)` means notifications are blocked in iOS Settings.
    @MainActor
    func setEnabled(_ enabled: Bool) async -> Bool {
        if enabled {
            isEnabled = (try? await center.requestAuthorization(options: [.alert, .sound])) ?? false
        } else {
            isEnabled = false
        }
        reschedule()
        return isEnabled
    }

    /// Plan the coming days again, leaving out today if the Daily was already played.
    /// Call at launch and whenever a Daily Challenge starts.
    func reschedule() {
        center.removeAllPendingNotificationRequests()
        guard isEnabled else { return }

        let content = UNMutableNotificationContent()
        content.title = String(localized: "Today's Daily Challenge is waiting 💥")
        content.body = String(localized: "60 seconds, one try. Keep your streak going!")
        content.sound = .default

        let calendar = Calendar.current
        let hasPlayedToday = defaults.string(forKey: "lastDailyChallengeDate") == DailyChallengeDate.key()
        for day in (hasPlayedToday ? 1 : 0)..<Self.daysAhead {
            guard let date = calendar.date(byAdding: .day, value: day, to: Date()) else { continue }
            var when = calendar.dateComponents([.year, .month, .day], from: date)
            when.hour = Self.hour
            center.add(UNNotificationRequest(identifier: "daily-\(day)", content: content,
                                             trigger: UNCalendarNotificationTrigger(dateMatching: when, repeats: false)))
        }
    }
}
