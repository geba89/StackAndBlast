package com.piotrgebski.stackandblast

import android.content.pm.ActivityInfo
import android.graphics.Color
import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.piotrgebski.stackandblast.game.GameViewModel
import com.piotrgebski.stackandblast.ui.AppRoot

/** The only screen of the app; everything in it is Compose. */
class MainActivity : ComponentActivity() {
    private val container get() = (application as StackAndBlastApp).container
    private val game: GameViewModel by viewModels { viewModelFactory { initializer { GameViewModel(container) } } }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // Phones stay upright: a square board and a tray need the height. Tablets and unfolded
        // foldables have room either way. Decided here because the manifest can't tell them apart.
        val isLarge = resources.configuration.smallestScreenWidthDp >= 600
        requestedOrientation =
            if (isLarge) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        // The background is always dark, so the system icons are always light
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        volumeControlStream = AudioManager.STREAM_MUSIC
        container.ads.attach(this)
        container.leaderboards.attach(this)
        container.reminders.reschedule()
        setContent { AppRoot(container, game) }
    }

    override fun onStart() {
        super.onStart()
        container.audio.isInForeground = true
    }

    override fun onStop() {
        super.onStop()
        container.audio.isInForeground = false
    }
}
