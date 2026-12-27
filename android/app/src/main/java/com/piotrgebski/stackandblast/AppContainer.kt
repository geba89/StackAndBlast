package com.piotrgebski.stackandblast

import android.app.Application
import com.piotrgebski.stackandblast.data.Achievements
import com.piotrgebski.stackandblast.data.DailyProgress
import com.piotrgebski.stackandblast.data.LoginStreak
import com.piotrgebski.stackandblast.data.Missions
import com.piotrgebski.stackandblast.data.PreferencesStore
import com.piotrgebski.stackandblast.data.ReviewPrompt
import com.piotrgebski.stackandblast.data.SavedGames
import com.piotrgebski.stackandblast.data.Scores
import com.piotrgebski.stackandblast.data.Settings
import com.piotrgebski.stackandblast.data.Skins
import com.piotrgebski.stackandblast.data.Stats
import com.piotrgebski.stackandblast.data.Wallet
import com.piotrgebski.stackandblast.services.Ads
import com.piotrgebski.stackandblast.services.Analytics
import com.piotrgebski.stackandblast.services.Audio
import com.piotrgebski.stackandblast.services.Connectivity
import com.piotrgebski.stackandblast.services.Haptics
import com.piotrgebski.stackandblast.services.Leaderboards
import com.piotrgebski.stackandblast.services.NoAnalytics
import com.piotrgebski.stackandblast.services.NoLeaderboards
import com.piotrgebski.stackandblast.services.Reminders
import java.io.File
import kotlinx.coroutines.MainScope

/** Creates everything that lives as long as the app, in one place. */
class AppContainer(app: Application) {
    private val scope = MainScope()
    private val store = PreferencesStore(app)

    // To add Firebase or Play Games, replace these two
    val analytics: Analytics = NoAnalytics
    val leaderboards: Leaderboards = NoLeaderboards

    val settings = Settings(store)
    val wallet = Wallet(store, analytics)
    val stats = Stats(store)
    val scores = Scores(store)
    val streak = LoginStreak(store, wallet)
    val daily = DailyProgress(store, wallet)
    val missions = Missions(store) { amount, source -> wallet.earn(amount, source) }
    val achievements = Achievements(store, stats, wallet, analytics)
    val skins = Skins(store, settings, stats, wallet, analytics)
    val reviewPrompt = ReviewPrompt(store)
    val savedGames = SavedGames(File(app.filesDir, "saves"))

    val audio = Audio(app, settings, scope)
    val haptics = Haptics(app, settings)
    val reminders = Reminders(app, settings, daily)
    val connectivity by lazy { Connectivity(app) }
    val ads by lazy { Ads(app, stats, audio, analytics, scope) }
}

/** The application; owns the [AppContainer]. */
class StackAndBlastApp : Application() {
    // Lazy: a background reminder job also starts the app, and must stay cheap
    val container by lazy { AppContainer(this) }
}
