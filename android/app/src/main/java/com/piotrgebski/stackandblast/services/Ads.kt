package com.piotrgebski.stackandblast.services

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.piotrgebski.stackandblast.BuildConfig
import com.piotrgebski.stackandblast.data.Stats
import com.piotrgebski.stackandblast.model.AdPacing
import java.lang.ref.WeakReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Something the player must be told about ads or privacy. */
enum class AdNotice { NO_AD, PRIVACY_FAILED }

/**
 * All ads: privacy consent, preloading, the rewarded offers and the ads between games.
 * Main thread only.
 */
class Ads(
    private val context: Context, private val stats: Stats, private val audio: Audio,
    private val analytics: Analytics, private val scope: CoroutineScope,
) {
    /** The player waits for an ad they asked for ("Loading ad…"). */
    var isLoadingOffer by mutableStateOf(false)
        private set

    /** Shown in a dialog; the UI sets it back to `null`. */
    var notice by mutableStateOf<AdNotice?>(null)

    /** Settings must offer "Privacy choices" (players in the EEA, the UK, …). */
    var needsPrivacyOptions by mutableStateOf(false)
        private set

    private val handler = Handler(Looper.getMainLooper())
    private val consent = UserMessagingPlatform.getConsentInformation(context)
    private val pacing = AdPacing(now())
    private var isGatheringConsent = false
    private var isStarted = false

    private var activity = WeakReference<Activity>(null)

    /** The activity on screen, which ads and consent forms are shown on. */
    fun attach(activity: Activity) {
        this.activity = WeakReference(activity)
    }

    private fun now() = SystemClock.elapsedRealtime() / 1000.0

    // region Loading

    /** One preloaded ad: loads it, retries after failures and drops it once it is too old. */
    private inner class Slot<Ad : Any>(private val request: (onLoaded: (Ad?) -> Unit) -> Unit, private val onResult: (Boolean) -> Unit) {
        private var ad: Ad? = null
        private var loadedAt = 0.0
        private var isLoading = false
        private var failures = 0
        private val retry = Runnable { load() }

        /** The ad, if one is ready. Google doesn't pay for ads shown an hour after loading. */
        val fresh: Ad? get() = ad?.takeIf { now() - loadedAt < 55 * 60 }

        fun load() {
            if (fresh != null || isLoading) return
            handler.removeCallbacks(retry)
            isLoading = true
            request { loaded ->
                isLoading = false
                ad = loaded
                if (loaded != null) {
                    loadedAt = now()
                    failures = 0
                } else {
                    failures += 1
                    handler.postDelayed(retry, AdPacing.retryDelay(failures) * 1000L)
                }
                onResult(loaded != null)
            }
        }

        /** An ad can be shown once: drop it and fetch the next. */
        fun replace() {
            ad = null
            load()
        }
    }

    private val rewarded = Slot<RewardedAd>({ onLoaded ->
        RewardedAd.load(context, BuildConfig.REWARDED_AD_ID, AdRequest.Builder().build(), object : RewardedAdLoadCallback() {
            override fun onAdLoaded(ad: RewardedAd) = onLoaded(ad)
            override fun onAdFailedToLoad(error: LoadAdError) {
                Log.i(TAG, "Rewarded ad not loaded: ${error.message}")
                onLoaded(null)
            }
        })
    }, ::rewardedLoadFinished)

    private val interstitial = Slot<InterstitialAd>({ onLoaded ->
        InterstitialAd.load(context, BuildConfig.INTERSTITIAL_AD_ID, AdRequest.Builder().build(), object : InterstitialAdLoadCallback() {
            override fun onAdLoaded(ad: InterstitialAd) = onLoaded(ad)
            override fun onAdFailedToLoad(error: LoadAdError) {
                Log.i(TAG, "Interstitial not loaded: ${error.message}")
                onLoaded(null)
            }
        })
    }, {})

    /** Load what is missing or expired: when the app opens, comes back, or is online again. */
    fun refresh() {
        if (!isStarted) return start()
        rewarded.load()
        interstitial.load()
    }

    // endregion
    // region Consent

    /** Ask for consent where the law requires it, then start loading ads. Safe to call again. */
    private fun start() {
        val activity = activity.get() ?: return
        if (isStarted || isGatheringConsent) return
        isGatheringConsent = true
        consent.requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(), {
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { error ->
                if (error != null) Log.i(TAG, "Consent form: ${error.message}")
                consentGathered()
            }
        }, { error ->
            // Offline, or no privacy message in AdMob yet. An answer from an earlier launch still counts.
            Log.i(TAG, "Consent update: ${error.message}")
            consentGathered()
        })
    }

    private fun consentGathered() {
        isGatheringConsent = false
        needsPrivacyOptions =
            consent.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        // Analytics needs its own yes: purpose 1 of the TCF, "store information on a device". UMP
        // writes the answers to the app's default preferences.
        val purposes = context.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE)
            .getString("IABTCF_PurposeConsents", "").orEmpty()
        analytics.setCollectionEnabled(
            consent.consentStatus == ConsentInformation.ConsentStatus.NOT_REQUIRED || purposes.startsWith("1")
        )
        if (!consent.canRequestAds() || isStarted) return
        isStarted = true
        // Google recommends a background thread; it reads files
        scope.launch(Dispatchers.IO) {
            // The game is rated for everyone and Google Play wants the ads to fit that rating.
            // Set before the start, so that even the first ad request carries the limit.
            MobileAds.setRequestConfiguration(
                MobileAds.getRequestConfiguration().toBuilder()
                    .setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_G)
                    .build()
            )
            MobileAds.initialize(context) { handler.post(::refresh) }
        }
    }

    /** Let the player change their privacy answer. */
    fun showPrivacyOptions() {
        val activity = activity.get() ?: return
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { error ->
            if (error != null) notice = AdNotice.PRIVACY_FAILED
            consentGathered()
        }
    }

    // endregion
    // region Rewarded offers

    private var pendingReward: (() -> Unit)? = null
    private val offerTimeout = Runnable { offerFailed() }

    /**
     * Show an ad the player asked for and call [onReward] if it was watched. Without a ready ad it
     * waits up to six seconds for one, then says so through [notice].
     */
    fun showRewarded(onReward: () -> Unit) {
        if (pendingReward != null) return // double tap
        pendingReward = onReward
        if (rewarded.fresh != null) return presentRewarded()
        isLoadingOffer = true
        handler.postDelayed(offerTimeout, 6_000)
        refresh()
    }

    private fun rewardedLoadFinished(isReady: Boolean) {
        if (!isLoadingOffer) return // just a preload
        if (isReady) presentRewarded() else offerFailed()
    }

    private fun presentRewarded() {
        endWaiting()
        val ad = rewarded.fresh
        val activity = activity.get()
        if (ad == null || activity == null) return offerFailed()
        ad.fullScreenContentCallback = callback { wasShown ->
            rewarded.replace()
            if (wasShown) {
                pacing.otherInterruptionShown(now())
                // Some ad networks report the reward just after the ad closes
                val reward = pendingReward
                handler.postDelayed({
                    // The player may have asked for the next ad by now; that one stays
                    if (pendingReward === reward) pendingReward = null
                }, 1_000)
            } else {
                offerFailed()
            }
        }
        audio.isSuspended = true
        ad.show(activity) {
            pendingReward?.invoke()
            pendingReward = null
        }
    }

    private fun offerFailed() {
        endWaiting()
        pendingReward = null
        notice = AdNotice.NO_AD
    }

    private fun endWaiting() {
        handler.removeCallbacks(offerTimeout)
        isLoadingOffer = false
    }

    // endregion
    // region Between games

    private var isShowingInterstitial = false

    /** Count a finished game towards the next ad. */
    fun gameFinished() = pacing.gameFinished()

    /** Leave the player alone for a while, e.g. after the rating prompt. */
    fun postponeInterstitial() = pacing.otherInterruptionShown(now())

    /**
     * Show an ad if one is due, then call [next]. Goes on at once if none is due or loaded: a
     * missing ad must never hold up the game.
     */
    fun showInterstitialIfDue(next: () -> Unit) {
        if (isShowingInterstitial) return // double tap
        val ad = interstitial.fresh
        val activity = activity.get()
        if (ad == null || activity == null || !pacing.isInterstitialDue(now(), stats.gamesPlayed)) return next()
        isShowingInterstitial = true
        ad.fullScreenContentCallback = callback { wasShown ->
            isShowingInterstitial = false
            if (wasShown) pacing.interstitialShown(now())
            interstitial.replace()
            next()
        }
        audio.isSuspended = true
        analytics.log("interstitial_shown")
        ad.show(activity)
    }

    // endregion

    /** Calls [onClosed] once, with whether the ad was really shown. */
    private fun callback(onClosed: (Boolean) -> Unit) = object : FullScreenContentCallback() {
        override fun onAdDismissedFullScreenContent() {
            audio.isSuspended = false
            onClosed(true)
        }

        override fun onAdFailedToShowFullScreenContent(error: AdError) {
            Log.i(TAG, "Ad not shown: ${error.message}")
            audio.isSuspended = false
            onClosed(false)
        }
    }

    private companion object {
        const val TAG = "Ads"
    }
}
