package com.piotrgebski.stackandblast.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import com.piotrgebski.stackandblast.AppContainer
import com.piotrgebski.stackandblast.R
import com.piotrgebski.stackandblast.game.GameViewModel
import com.piotrgebski.stackandblast.model.DailyChallengeDate
import com.piotrgebski.stackandblast.model.GameMode
import com.piotrgebski.stackandblast.services.AdNotice
import kotlinx.coroutines.delay

/** The screens below which [MENU] always lies. */
enum class Screen { MENU, GAME, SETTINGS, SKINS, ACHIEVEMENTS, STATS, MISSIONS }

/** The whole app: which screen shows, and everything that can lie on top of all screens. */
@Composable
fun AppRoot(app: AppContainer, game: GameViewModel) {
    // Saved as text, so the app comes back to the same screen after Android closed it
    var path by rememberSaveable { mutableStateOf(Screen.MENU.name) }
    var savedMode by rememberSaveable { mutableStateOf(GameMode.CLASSIC.name) }
    val stack = path.split(",").map(Screen::valueOf)
    fun open(screen: Screen) {
        path = "$path,${screen.name}"
    }
    fun back() {
        path = path.substringBeforeLast(',')
    }
    fun showMenu() {
        path = Screen.MENU.name
    }
    fun play(mode: GameMode) {
        savedMode = mode.name
        game.startOrResume(mode)
        path = "${Screen.MENU},${Screen.GAME}"
    }

    // Android closed the app while a game was open: continue it from disk
    remember {
        if (Screen.GAME in stack && !game.hasGame) {
            val mode = GameMode.valueOf(savedMode)
            if (mode == GameMode.TUTORIAL || app.savedGames.load(mode) != null) game.startOrResume(mode) else showMenu()
        }
        game.finishOldDaily()
        true
    }

    val hasStarted = app.settings.hasSeenOnboarding
    // The introduction needs no ads, so it also works offline
    val isOffline = app.connectivity.isOffline && hasStarted
    var today by remember { mutableStateOf(DailyChallengeDate.key()) }

    // Not for brand-new players: they should see the game first
    var dismissedOn by rememberSaveable { mutableStateOf("") }
    var isClaiming by rememberSaveable { mutableStateOf(false) }
    val isExperienced = app.settings.hasCompletedTutorial || app.stats.gamesPlayed > 0
    val showsReward = hasStarted && !isOffline && stack.last() == Screen.MENU && isExperienced &&
        dismissedOn != today && (isClaiming || !app.streak.hasClaimedToday)

    LaunchedEffect(isOffline) { if (isOffline) game.pause() }
    // The first refresh may ask privacy questions. They wait until a new player has seen what this
    // app is, and never cover the daily reward.
    val canLoadAds = hasStarted && !isOffline && !showsReward
    LaunchedEffect(canLoadAds) {
        if (canLoadAds) {
            delay(1_000)
            app.ads.refresh()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        today = DailyChallengeDate.key()
        app.missions.refreshIfNewDay()
        app.connectivity.refresh()
        if (canLoadAds) app.ads.refresh()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { game.pause() }

    CompositionLocalProvider(LocalReduceMotion provides rememberReduceMotion()) {
        Box(Modifier.fillMaxSize()) {
            if (!hasStarted) {
                Onboarding { app.settings.hasSeenOnboarding = true }
                return@Box
            }
            if (isOffline) {
                OfflineScreen()
                return@Box
            }
            AnimatedContent(stack.last(), Modifier.fillMaxSize(), transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { screen ->
                if (screen != Screen.MENU && screen != Screen.GAME) BackHandler(onBack = ::back)
                when (screen) {
                    Screen.MENU -> MenuScreen(app, ::play, ::open)
                    Screen.GAME -> GameScreen(app, game, ::showMenu, ::play) { open(Screen.SETTINGS) }
                    Screen.SETTINGS -> SettingsPage(app, ::back) { open(Screen.SKINS) }
                    Screen.SKINS -> SkinsPage(app, ::back)
                    Screen.ACHIEVEMENTS -> AchievementsPage(app, ::back)
                    Screen.STATS -> StatsPage(app, ::back) { open(Screen.ACHIEVEMENTS) }
                    Screen.MISSIONS -> MissionsPage(app, ::back)
                }
            }
            LimitedFontScale { Toasts(app, Modifier.align(Alignment.TopCenter).safeDrawingPadding()) }
            if (app.ads.isLoadingOffer) LoadingAd()

            if (showsReward) {
                isClaiming = true // stays open after the claim, to show what was won
                DailyRewardDialog(app.streak) {
                    dismissedOn = today
                    isClaiming = false
                }
            }
            if (app.leaderboards.hasFailed) {
                MessageDialog(
                    stringResource(R.string.leaderboards), stringResource(R.string.leaderboards_failed),
                    onDismiss = { app.leaderboards.hasFailed = false },
                )
            }
            app.ads.notice?.let { notice ->
                MessageDialog(
                    stringResource(if (notice == AdNotice.NO_AD) R.string.no_ad else R.string.privacy_choices),
                    stringResource(if (notice == AdNotice.NO_AD) R.string.no_ad_text else R.string.privacy_failed),
                    onDismiss = { app.ads.notice = null },
                )
            }
        }
    }
}
