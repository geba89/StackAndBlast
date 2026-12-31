import SwiftUI

/// Covers the whole app while there's no internet connection.
struct OfflineView: View {
    var body: some View {
        ZStack {
            // Opaque, so a paused timed board can't be studied while offline
            CandyBackground()
            VStack(spacing: 18) {
                Image(systemName: "wifi.slash")
                    .font(.system(size: 56, weight: .black))
                    .foregroundStyle(Color.candyGold)
                    .accessibilityHidden(true)
                Text("You're offline")
                    .font(.system(size: 32, weight: .black, design: .rounded))
                    .foregroundStyle(.white)
                Text("Stack & Blast is free thanks to ads, so it needs an internet connection. Your game is saved.")
                    .font(.system(size: 17, weight: .semibold, design: .rounded))
                    .foregroundStyle(.white.opacity(0.85))
                    .multilineTextAlignment(.center)
                HStack(spacing: 10) {
                    ProgressView().tint(.white)
                    Text("Waiting for a connection…")
                        .font(.system(size: 15, weight: .bold, design: .rounded))
                        .foregroundStyle(Color.candyMuted)
                }
                .padding(.top, 8)
            }
            .padding(32)
            .frame(maxWidth: 440)
        }
        .accessibilityAddTraits(.isModal)
    }
}

/// Shown while a rewarded ad the player asked for is loading.
struct LoadingAdView: View {
    var body: some View {
        ZStack {
            Color.black.opacity(0.55).ignoresSafeArea()
            HStack(spacing: 14) {
                ProgressView().tint(.white)
                Text("Loading ad…")
                    .font(.system(size: 18, weight: .black, design: .rounded))
                    .foregroundStyle(.white)
            }
            .padding(24)
            .candyCard()
        }
    }
}

/// A banner that slides in from the top: new levels, unlocked achievements and completed missions.
struct RewardToast: View {
    let icon: String
    let caption: LocalizedStringKey
    let title: String
    /// `nil` when there's nothing to add (a new level).
    var xp: Int?

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: icon)
                .font(.title2)
                .foregroundStyle(Color(hex: 0x5BE38F))
            VStack(alignment: .leading, spacing: 2) {
                Text(caption)
                    .font(.system(.caption2, design: .rounded))
                    .foregroundStyle(Color.candyMuted)
                Text(title)
                    .font(.system(.subheadline, design: .rounded, weight: .bold))
                    .foregroundStyle(.white)
                    .lineLimit(2)
            }
            Spacer()
            if let xp { XPAmount(amount: xp, size: 17) }
        }
        .padding(16)
        .frame(maxWidth: 400)
        .candyCard(cornerRadius: 16)
        // Solid: it slides over other text
        .background(Color.candyBottom, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .shadow(color: .black.opacity(0.4), radius: 10)
        .padding(.horizontal, 20)
        .accessibilityElement(children: .combine)
    }
}
