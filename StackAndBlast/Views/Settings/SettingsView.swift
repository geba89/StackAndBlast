import SwiftUI

/// Settings screen with toggles for sound, haptics, colorblind mode, and link to skin picker.
struct SettingsView: View {
    @Environment(\.dismiss) private var dismiss

    @State private var isSoundEnabled = SettingsManager.shared.isSoundEnabled
    @State private var isHapticsEnabled = SettingsManager.shared.isHapticsEnabled
    @State private var isColorblindMode = SettingsManager.shared.isColorblindMode
    @State private var selectedGridSize = SettingsManager.shared.gridSize
    @State private var showSkinPicker = false
    @State private var isMusicEnabled = SettingsManager.shared.isMusicEnabled
    @State private var isReminderEnabled = ReminderManager.shared.isEnabled
    /// Result of a tapped "Restore Purchases", or why the reminder couldn't be turned on.
    @State private var message: String?

    private let gridSizeOptions = [8, 9, 10, 12]

    /// Called when colorblind mode changes so the scene can refresh blocks.
    var onColorblindChanged: (() -> Void)?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 24) {
                    // Toggle rows
                    VStack(spacing: 0) {
                        SettingsToggleRow(
                            icon: "speaker.wave.2.fill",
                            title: "Sound",
                            isOn: $isSoundEnabled
                        )
                        Divider().background(Color.white.opacity(0.1))
                        SettingsToggleRow(
                            icon: "music.note",
                            title: "Music",
                            isOn: $isMusicEnabled
                        )
                        Divider().background(Color.white.opacity(0.1))
                        SettingsToggleRow(
                            icon: "iphone.radiowaves.left.and.right",
                            title: "Haptics",
                            isOn: $isHapticsEnabled
                        )
                        Divider().background(Color.white.opacity(0.1))
                        SettingsToggleRow(
                            icon: "eye",
                            title: "Colorblind Mode",
                            isOn: $isColorblindMode
                        )
                        Divider().background(Color.white.opacity(0.1))
                        SettingsToggleRow(
                            icon: "bell.fill",
                            title: "Daily Challenge reminder",
                            isOn: $isReminderEnabled
                        )
                    }
                    .background(Color.white.opacity(0.05))
                    .cornerRadius(12)
                    .padding(.horizontal)

                    // Grid size picker
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Image(systemName: "square.grid.3x3")
                                .font(.title3)
                                .foregroundStyle(.white.opacity(0.7))
                                .frame(width: 30)
                            Text("Grid Size")
                                .font(.system(.body, design: .rounded))
                                .foregroundStyle(.white)
                        }

                        Picker("Grid Size", selection: $selectedGridSize) {
                            ForEach(gridSizeOptions, id: \.self) { size in
                                Text("\(size)x\(size)").tag(size)
                            }
                        }
                        .pickerStyle(.segmented)

                        Text("For Classic, from your next game on. Blast Rush and the Daily Challenge are always 9×9.")
                            .font(.system(.caption2, design: .rounded))
                            .foregroundStyle(Color.candyMuted)
                    }
                    .padding()
                    .background(Color.white.opacity(0.05), in: RoundedRectangle(cornerRadius: 12))
                    .padding(.horizontal)

                    // Skin picker button
                    Button {
                        showSkinPicker = true
                    } label: {
                        HStack {
                            Image(systemName: "paintpalette.fill")
                                .font(.title3)
                            Text("BLOCK SKINS")
                                .font(.system(.headline, design: .rounded))
                                .fontWeight(.bold)
                            Spacer()
                            Image(systemName: "chevron.right")
                                .font(.caption)
                        }
                        .foregroundStyle(.white)
                        .padding()
                        .background(Color(red: 0.424, green: 0.361, blue: 0.906), in: RoundedRectangle(cornerRadius: 12))
                    }
                    .padding(.horizontal)

                    // Boosters: how to earn them
                    VStack(alignment: .leading, spacing: 12) {
                        Text("BOOSTERS")
                            .font(.system(.caption, design: .rounded))
                            .fontWeight(.bold)
                            .foregroundStyle(Color.candyMuted)
                        Text("Every blast charges your next free booster. Chain reactions charge twice as fast!")
                            .font(.system(.caption2, design: .rounded))
                            .foregroundStyle(Color.candyMuted)
                        ForEach(BoosterType.allCases, id: \.self) { booster in
                            LegendRow(title: booster.name, text: booster.hint) {
                                Image(systemName: booster.icon).font(.system(size: 18, weight: .bold)).foregroundStyle(.white)
                            }
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding()
                    .background(Color.white.opacity(0.05), in: RoundedRectangle(cornerRadius: 12))
                    .padding(.horizontal)

                    // Power-up legend
                    VStack(alignment: .leading, spacing: 12) {
                        Text("POWER-UPS")
                            .font(.system(.caption, design: .rounded))
                            .fontWeight(.bold)
                            .foregroundStyle(Color.candyMuted)

                        Text("Power-ups appear in your piece tray every few rounds. Place them on the grid to trigger their effect!")
                            .font(.system(.caption2, design: .rounded))
                            .foregroundStyle(Color.candyMuted)

                        ForEach(PowerUpType.allCases, id: \.rawValue) { powerUp in
                            LegendRow(title: powerUp.name, text: powerUp.description) {
                                Text(powerUp.symbol).font(.system(size: 24))
                            }
                        }
                    }
                    .padding()
                    .background(Color.white.opacity(0.05), in: RoundedRectangle(cornerRadius: 12))
                    .padding(.horizontal)

                    // Links section
                    VStack(spacing: 0) {
                        // Shown once the App Store ID is filled in (see AppStoreLinks)
                        if let reviewURL = AppStoreLinks.writeReview {
                            SettingsLinkRow(icon: "star.fill", title: "Rate Stack & Blast", url: reviewURL)
                            Divider().background(Color.white.opacity(0.1))
                        }
                        SettingsLinkRow(icon: "doc.text", title: "Privacy Policy",
                                        url: URL(string: "https://geba89.github.io/stackandblast-web/privacy")!)
                        Divider().background(Color.white.opacity(0.1))
                        SettingsLinkRow(icon: "doc.plaintext", title: "Terms of Use",
                                        url: URL(string: "https://geba89.github.io/stackandblast-web/terms")!)
                        Divider().background(Color.white.opacity(0.1))
                        SettingsLinkRow(icon: "questionmark.circle", title: "FAQ & Support",
                                        url: URL(string: "https://geba89.github.io/stackandblast-web/faq")!)
                        Divider().background(Color.white.opacity(0.1))
                        SettingsLinkRow(icon: "envelope", title: "Contact Us",
                                        url: URL(string: "mailto:piotr@gebski.cloud")!)
                        if AdManager.shared.needsPrivacyOptions {
                            Divider().background(Color.white.opacity(0.1))
                            SettingsButtonRow(icon: "hand.raised", title: "Privacy choices") {
                                AdManager.shared.showPrivacyOptions()
                            }
                        }
                        Divider().background(Color.white.opacity(0.1))
                        // For purchases from versions before 1.2
                        SettingsButtonRow(icon: "arrow.clockwise", title: "Restore Purchases") {
                            Task { await restorePurchases() }
                        }
                    }
                    .background(Color.white.opacity(0.05))
                    .cornerRadius(12)
                    .padding(.horizontal)
                }
                .padding(.top, 20)
                .padding(.bottom, 32)
            }
            .background(CandyBackground())
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbarColorScheme(.dark, for: .navigationBar)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Done") { dismiss() }
                        .foregroundStyle(.white)
                }
            }
            .fullScreenCover(isPresented: $showSkinPicker) {
                SkinPickerView()
            }
            .alert(message ?? "", isPresented: Binding(get: { message != nil }, set: { if !$0 { message = nil } })) {
                Button("OK", role: .cancel) {}
            }
            .onChange(of: isMusicEnabled) { _, newValue in
                SettingsManager.shared.isMusicEnabled = newValue
                AudioManager.shared.setMusicEnabled(newValue)
                AnalyticsManager.shared.logSettingChanged(setting: "music", value: "\(newValue)")
            }
            .onChange(of: isReminderEnabled) { _, newValue in
                guard newValue != ReminderManager.shared.isEnabled else { return }
                Task {
                    let isOn = await ReminderManager.shared.setEnabled(newValue)
                    if newValue && !isOn {
                        isReminderEnabled = false
                        message = String(localized: "Allow notifications for Stack & Blast in the Settings app to get a reminder.")
                    }
                }
            }
            .onChange(of: isSoundEnabled) { _, newValue in
                SettingsManager.shared.isSoundEnabled = newValue
                AudioManager.shared.setSoundEnabled(newValue)
                AnalyticsManager.shared.logSettingChanged(setting: "sound", value: "\(newValue)")
            }
            .onChange(of: isHapticsEnabled) { _, newValue in
                SettingsManager.shared.isHapticsEnabled = newValue
                HapticManager.shared.setHapticsEnabled(newValue)
                AnalyticsManager.shared.logSettingChanged(setting: "haptics", value: "\(newValue)")
            }
            .onChange(of: isColorblindMode) { _, newValue in
                SettingsManager.shared.isColorblindMode = newValue
                onColorblindChanged?()
                AnalyticsManager.shared.logSettingChanged(setting: "colorblind", value: "\(newValue)")
            }
            .onChange(of: selectedGridSize) { _, newValue in
                SettingsManager.shared.gridSize = newValue
                AnalyticsManager.shared.logSettingChanged(setting: "grid_size", value: "\(newValue)")
            }
        }
    }
}

// MARK: - Rows

private extension SettingsView {
    @MainActor func restorePurchases() async {
        switch await PurchaseHistory.shared.restore() {
        case true?: message = String(localized: "Your purchases are restored.")
        case false?: message = String(localized: "There are no purchases to restore.")
        case nil: message = String(localized: "The App Store couldn't be reached. Please try again.")
        }
    }
}

/// An icon with a name and one line of explanation (boosters, power-ups).
private struct LegendRow<Icon: View>: View {
    let title: String
    let text: String
    @ViewBuilder let icon: Icon

    var body: some View {
        HStack(spacing: 12) {
            icon
                .frame(width: 36, height: 36)
                .background(Color.white.opacity(0.1), in: RoundedRectangle(cornerRadius: 8))
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.system(.subheadline, design: .rounded, weight: .semibold))
                    .foregroundStyle(.white)
                Text(text)
                    .font(.system(.caption2, design: .rounded))
                    .foregroundStyle(Color.candyMuted)
            }
        }
        .accessibilityElement(children: .combine)
    }
}

private struct SettingsButtonRow: View {
    let icon: String
    let title: LocalizedStringKey
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack {
                Image(systemName: icon)
                    .font(.title3)
                    .foregroundStyle(.white.opacity(0.7))
                    .frame(width: 30)
                Text(title)
                    .font(.system(.body, design: .rounded))
                    .foregroundStyle(.white)
                Spacer()
            }
            .padding(.horizontal)
            .padding(.vertical, 12)
            .contentShape(Rectangle())
        }
    }
}

// MARK: - Link Row

private struct SettingsLinkRow: View {
    let icon: String
    let title: LocalizedStringKey
    let url: URL

    var body: some View {
        Link(destination: url) {
            HStack {
                Image(systemName: icon)
                    .font(.title3)
                    .foregroundStyle(.white.opacity(0.7))
                    .frame(width: 30)
                Text(title)
                    .font(.system(.body, design: .rounded))
                    .foregroundStyle(.white)
                Spacer()
                Image(systemName: "arrow.up.right")
                    .font(.caption)
                    .foregroundStyle(Color.candyMuted)
            }
            .padding(.horizontal)
            .padding(.vertical, 12)
        }
    }
}

// MARK: - Toggle Row

private struct SettingsToggleRow: View {
    let icon: String
    let title: LocalizedStringKey
    @Binding var isOn: Bool

    var body: some View {
        HStack {
            Image(systemName: icon)
                .font(.title3)
                .foregroundStyle(.white.opacity(0.7))
                .frame(width: 30)
            Text(title)
                .font(.system(.body, design: .rounded))
                .foregroundStyle(.white)
            Spacer()
            Toggle(title, isOn: $isOn) // the label is hidden, but VoiceOver reads it
                .labelsHidden()
                .tint(Color(red: 0.0, green: 0.722, blue: 0.580))
        }
        .padding(.horizontal)
        .padding(.vertical, 12)
    }
}
