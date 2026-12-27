import SwiftUI
import FirebaseCore

@main
struct StackAndBlastApp: App {

    init() {
        // Initialize Firebase Analytics (needs GoogleService-Info.plist). It collects nothing until
        // AdManager has the player's privacy answer
        FirebaseApp.configure()

        // Apply saved settings to audio and haptic managers
        AudioManager.shared.setSoundEnabled(SettingsManager.shared.isSoundEnabled)
        AudioManager.shared.setMusicEnabled(SettingsManager.shared.isMusicEnabled)
        HapticManager.shared.setHapticsEnabled(SettingsManager.shared.isHapticsEnabled)

        // Purchases from earlier versions (nothing is sold any more)
        PurchaseHistory.shared.start()

        ReminderManager.shared.reschedule()
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
