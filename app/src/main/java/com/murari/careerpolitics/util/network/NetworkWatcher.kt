package com.murari.careerpolitics.util.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.murari.careerpolitics.events.NetworkStatusEvent
import com.murari.careerpolitics.util.AppEventBus

/**
 * Modern network watcher using ConnectivityManager.NetworkCallback.
 * Replaces the deprecated CONNECTIVITY_CHANGE BroadcastReceiver.
 *
 * BACK_ONLINE is only reported once a network is **validated** — the same rule as
 * [NetworkUtils.isOnline]. Reporting on `onAvailable` (which also fires right after registering,
 * for unvalidated networks) made the offline page retry in a tight loop on captive portals.
 */
class NetworkWatcher(private val context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        private var reportedOnline = false

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            if (!reportedOnline && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                reportedOnline = true
                AppEventBus.post(NetworkStatusEvent(NetworkStatus.BACK_ONLINE))
            }
        }

        override fun onLost(network: Network) {
            if (NetworkUtils.isOffline(context)) {
                reportedOnline = false
                AppEventBus.post(NetworkStatusEvent(NetworkStatus.OFFLINE))
            }
        }
    }

    fun register() {
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        connectivityManager.registerNetworkCallback(request, networkCallback)
    }

    fun unregister() {
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback)
        } catch (_: IllegalArgumentException) {
            // Already unregistered
        }
    }
}