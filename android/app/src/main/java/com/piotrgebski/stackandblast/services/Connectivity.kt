package com.piotrgebski.stackandblast.services

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Watches the internet connection. Ads pay for the game, so it is only playable online.
 *
 * A short gap (e.g. moving from Wi-Fi to mobile data) doesn't count: [isOffline] becomes `true`
 * after two seconds without a connection, and `false` as soon as there is one.
 */
class Connectivity(context: Context) {
    var isOffline by mutableStateOf(false)
        private set

    private val handler = Handler(Looper.getMainLooper())
    private val goOffline = Runnable { isOffline = true }
    private val manager = context.getSystemService(ConnectivityManager::class.java)

    init {
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = update(capabilities)
            override fun onLost(network: Network) = update(null)
        }, handler)
        // The callback says nothing at all when the app starts without a network
        update(manager.getNetworkCapabilities(manager.activeNetwork))
    }

    /** Check again now, e.g. when the app comes back to the foreground. */
    fun refresh() = update(manager.getNetworkCapabilities(manager.activeNetwork))

    private fun update(capabilities: NetworkCapabilities?) {
        // Not NET_CAPABILITY_VALIDATED: Android checks that by reaching a Google address, and where a
        // network blocks it, a connected player would be locked out for good. A login page (hotel
        // Wi-Fi) is recognizable, and doesn't count as being online.
        val isOnline = capabilities != null &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        handler.removeCallbacks(goOffline)
        if (isOnline) isOffline = false else if (!isOffline) handler.postDelayed(goOffline, 2_000)
    }
}
