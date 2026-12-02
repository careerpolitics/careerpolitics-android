package com.murari.careerpolitics.util.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.murari.careerpolitics.activities.StarterApplication

typealias NetworkStatusCallback = (isOnline: Boolean) -> Unit

object NetworkUtils {

    /**
     * Checks if the device has an active internet-capable connection that Android has
     * validated (instant, no network I/O).
     *
     * @return true if online, false if offline.
     */
    fun isOnline(context: Context? = StarterApplication.instance): Boolean {
        val caps = activeCapabilities(context) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /**
     * Checks if the device is offline.
     *
     * @return true if offline, false otherwise.
     */
    fun isOffline(context: Context? = StarterApplication.instance): Boolean = !isOnline(context)

    /**
     * There's no internet-capable network at all. Unlike [isOffline], a connected network that
     * Android couldn't validate (captive portal, some corporate Wi-Fi / VPNs that block the
     * connectivity check) doesn't count as "no network" here.
     */
    fun hasNoNetwork(context: Context? = StarterApplication.instance): Boolean {
        val caps = activeCapabilities(context) ?: return true
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun activeCapabilities(context: Context?): NetworkCapabilities? {
        val cm = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null
        val network = cm.activeNetwork ?: return null
        return cm.getNetworkCapabilities(network)
    }
}