import AppTrackingTransparency
import FirebaseAnalytics
import GoogleMobileAds
import Observation
import UIKit
import UserMessagingPlatform

/// One preloaded ad: loads it, retries after failures, and throws it away once it's too old to show.
private final class AdSlot<Ad> {
    /// Google stops paying for ads shown more than an hour after loading.
    private static var lifetime: TimeInterval { 55 * 60 }

    private(set) var ad: Ad?
    private var loadedAt = Date.distantPast
    private var isLoading = false
    private var failures = 0
    private var retry: DispatchWorkItem?
    private let request: (@escaping (Ad?, Error?) -> Void) -> Void
    /// Called on the main thread after each attempt, with whether an ad is ready.
    var onResult: ((Bool) -> Void)?

    init(request: @escaping (@escaping (Ad?, Error?) -> Void) -> Void) {
        self.request = request
    }

    /// The ad, if one is loaded and still fresh.
    var freshAd: Ad? { Date().timeIntervalSince(loadedAt) < Self.lifetime ? ad : nil }

    /// Load an ad unless a fresh one is ready or on its way.
    func load() {
        guard freshAd == nil, !isLoading else { return }
        retry?.cancel()
        isLoading = true
        request { [weak self] ad, error in
            DispatchQueue.main.async {
                guard let self else { return }
                self.isLoading = false
                self.ad = ad
                if ad != nil {
                    self.loadedAt = Date()
                    self.failures = 0
                } else {
                    print("[AdManager] Ad failed to load: \(error?.localizedDescription ?? "no ad")")
                    self.failures += 1
                    let retry = DispatchWorkItem { [weak self] in self?.load() }
                    self.retry = retry
                    DispatchQueue.main.asyncAfter(
                        deadline: .now() + AdPacing.retryDelay(afterFailures: self.failures), execute: retry)
                }
                self.onResult?(ad != nil)
            }
        }
    }

    /// An ad can be shown once: drop it and fetch the next.
    func replace() {
        ad = nil
        load()
    }
}

/// All ads: privacy consent, preloading, the rewarded offers and the interstitials between games.
/// Use from the main thread.
@Observable
final class AdManager: NSObject {

    static let shared = AdManager()

    /// Shown when the player asked for an ad and there is none.
    static let unavailableMessage = String(localized: "No ad available right now. Please try again in a moment.")

    /// Whether the player is waiting for a rewarded ad to load ("Loading ad…").
    private(set) var isLoadingOffer = false

    /// Message for the player when an ad couldn't be shown. The UI clears it.
    var notice: String?

    /// Whether Settings must offer "Privacy choices" (players in the EEA, UK, …).
    private(set) var needsPrivacyOptions = false

    // MARK: - Ad Units

    #if DEBUG
    // Google's public test ads: tapping real ads during development can get the account banned
    private static let rewardedID = "ca-app-pub-3940256099942544/1712485313"
    private static let interstitialID = "ca-app-pub-3940256099942544/4411468910"
    #else
    private static let rewardedID = "ca-app-pub-2741592186352961/8805323485"
    private static let interstitialID = "ca-app-pub-2741592186352961/9545196682"
    #endif

    // MARK: - Private State

    /// How long a player waits for an ad they asked for.
    private static let offerTimeout: TimeInterval = 6

    /// Whether the app is ready for the privacy questions (onboarding and daily reward are done).
    @ObservationIgnored private var mayAsk = false
    @ObservationIgnored private var isGatheringConsent = false
    @ObservationIgnored private var isStarted = false
    @ObservationIgnored private var pacing = AdPacing()
    @ObservationIgnored private var pendingReward: (() -> Void)?
    @ObservationIgnored private var offerTimer: DispatchWorkItem?
    @ObservationIgnored private var afterInterstitial: (() -> Void)?

    @ObservationIgnored private lazy var rewarded = AdSlot<RewardedAd> { done in
        RewardedAd.load(with: Self.rewardedID, request: Request(), completionHandler: done)
    }
    @ObservationIgnored private lazy var interstitial = AdSlot<InterstitialAd> { done in
        InterstitialAd.load(with: Self.interstitialID, request: Request(), completionHandler: done)
    }

    private override init() { super.init() }

    // MARK: - Consent & Start

    /// Ask for privacy consent where the law requires it, then for tracking permission, then
    /// start loading ads. Safe to call again, e.g. when the connection comes back.
    func start() {
        mayAsk = true
        guard !isStarted, !isGatheringConsent else { return }
        isGatheringConsent = true
        ConsentInformation.shared.requestConsentInfoUpdate(with: RequestParameters()) { [weak self] error in
            DispatchQueue.main.async {
                guard let self else { return }
                if let error {
                    // Offline, or no privacy message published in AdMob. An answer from an
                    // earlier launch still counts.
                    print("[AdManager] Consent update failed: \(error.localizedDescription)")
                    self.consentGathered()
                    return
                }
                ConsentForm.loadAndPresentIfRequired(from: self.topViewController()) { [weak self] error in
                    if let error { print("[AdManager] Consent form failed: \(error.localizedDescription)") }
                    DispatchQueue.main.async { self?.consentGathered() }
                }
            }
        }
    }

    private func consentGathered() {
        isGatheringConsent = false
        applyAnalyticsConsent()
        needsPrivacyOptions = ConsentInformation.shared.privacyOptionsRequirementStatus == .required
        guard ConsentInformation.shared.canRequestAds, !isStarted else { return }
        isStarted = true
        // Ads work whatever the answer; a "no" only makes them less personal
        ATTrackingManager.requestTrackingAuthorization { [weak self] _ in
            MobileAds.shared.start { _ in
                DispatchQueue.main.async { self?.loadAds() }
            }
        }
    }

    /// Analytics is off by default (Info.plist). Turn it on where no consent is needed, or if the
    /// player allowed storing information on the device (purpose 1 of the IAB consent framework).
    private func applyAnalyticsConsent() {
        let defaults = UserDefaults.standard
        let isAllowed: Bool
        if ConsentInformation.shared.consentStatus == .notRequired {
            isAllowed = true
        } else {
            isAllowed = defaults.string(forKey: "IABTCF_PurposeConsents")?.hasPrefix("1") ?? false
        }
        Analytics.setAnalyticsCollectionEnabled(isAllowed)
    }

    /// Let the player change their privacy answer (Settings).
    func showPrivacyOptions() {
        ConsentForm.presentPrivacyOptionsForm(from: topViewController()) { [weak self] error in
            DispatchQueue.main.async {
                if error != nil { self?.notice = String(localized: "Privacy choices couldn't be opened. Please try again.") }
                self?.consentGathered()
            }
        }
    }

    private func loadAds() {
        rewarded.onResult = { [weak self] isReady in self?.rewardedLoadFinished(isReady: isReady) }
        rewarded.load()
        if !PurchaseHistory.shared.hasRemovedAds { interstitial.load() }
    }

    /// Back in the foreground or online: replace ads that expired or failed meanwhile.
    func refresh() {
        guard isStarted else {
            // Coming to the foreground must not bring up the questions before their time
            if mayAsk { start() }
            return
        }
        rewarded.load()
        if !PurchaseHistory.shared.hasRemovedAds { interstitial.load() }
    }

    // MARK: - Rewarded Offers

    /// Show a rewarded ad and call `onReward` if it was watched to the end. If no ad is ready,
    /// waits a moment for one, then tells the player through `notice`.
    func showRewarded(onReward: @escaping () -> Void) {
        guard pendingReward == nil else { return } // double tap
        pendingReward = onReward
        if rewarded.freshAd != nil { return presentRewarded() }

        isLoadingOffer = true
        mayAsk = true // the player asked for an ad
        refresh()
        let timer = DispatchWorkItem { [weak self] in self?.offerFailed() }
        offerTimer = timer
        DispatchQueue.main.asyncAfter(deadline: .now() + Self.offerTimeout, execute: timer)
    }

    private func rewardedLoadFinished(isReady: Bool) {
        guard isLoadingOffer else { return } // just a preload
        if isReady { presentRewarded() } else { offerFailed() }
    }

    private func presentRewarded() {
        endWaiting()
        guard let ad = rewarded.freshAd, let presenter = topViewController() else { return offerFailed() }
        ad.fullScreenContentDelegate = self
        AudioManager.shared.setMusicSuspended(true)
        ad.present(from: presenter) { [weak self] in
            self?.pendingReward?()
            self?.pendingReward = nil
        }
    }

    private func offerFailed() {
        endWaiting()
        pendingReward = nil
        notice = Self.unavailableMessage
    }

    private func endWaiting() {
        offerTimer?.cancel()
        offerTimer = nil
        isLoadingOffer = false
    }

    // MARK: - Interstitials

    /// Count a finished game towards the next ad.
    func gameFinished() { pacing.gameFinished() }

    /// Leave a pause before the next ad, e.g. after the rating prompt.
    func postponeInterstitial() { pacing.otherInterruptionShown() }

    /// Show an ad between games if one is due, then continue. Continues right away if none is
    /// due or loaded: a missing interstitial must never hold up the game.
    func showInterstitialIfDue(then completion: @escaping () -> Void) {
        guard !PurchaseHistory.shared.hasRemovedAds, afterInterstitial == nil,
              pacing.isInterstitialDue(lifetimeGames: StatsManager.shared.totalGamesPlayed),
              let ad = interstitial.freshAd, let presenter = topViewController() else {
            return completion()
        }
        afterInterstitial = completion
        ad.fullScreenContentDelegate = self
        AudioManager.shared.setMusicSuspended(true)
        AnalyticsManager.shared.logInterstitialShown()
        ad.present(from: presenter)
    }

    // MARK: - Helpers

    /// The topmost view controller of the active window, to present ads and share sheets from.
    func topViewController() -> UIViewController? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let scene = scenes.first { $0.activationState == .foregroundActive } ?? scenes.first
        var top = (scene?.windows.first(where: \.isKeyWindow) ?? scene?.windows.first)?.rootViewController
        while let presented = top?.presentedViewController { top = presented }
        return top
    }
}

// MARK: - FullScreenContentDelegate

extension AdManager: FullScreenContentDelegate {

    func adDidDismissFullScreenContent(_ ad: FullScreenPresentingAd) {
        finish(ad, wasShown: true)
    }

    func ad(_ ad: FullScreenPresentingAd, didFailToPresentFullScreenContentWithError error: Error) {
        print("[AdManager] Ad failed to present: \(error.localizedDescription)")
        finish(ad, wasShown: false)
    }

    private func finish(_ ad: FullScreenPresentingAd, wasShown: Bool) {
        AudioManager.shared.setMusicSuspended(false)
        if ad is RewardedAd {
            rewarded.replace()
            if wasShown {
                pacing.otherInterruptionShown()
                // Some ad networks report the reward just after the ad closes: give it a moment
                DispatchQueue.main.asyncAfter(deadline: .now() + 1) { [weak self] in self?.pendingReward = nil }
            } else {
                offerFailed()
            }
        } else {
            if wasShown { pacing.interstitialShown() }
            interstitial.replace()
            let completion = afterInterstitial
            afterInterstitial = nil
            completion?()
        }
    }
}
