package com.murari.careerpolitics.ui.shell

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.core.view.isVisible
import com.murari.careerpolitics.R
import com.murari.careerpolitics.databinding.ActivityMainBinding
import com.murari.careerpolitics.util.network.NetworkUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The slim bar above the tabs: "You're offline" while there's no network at all (pages come from the cache), then
 * "Back online" for a moment, or "Back online · Tap to refresh" for a page that came from the cache and is being
 * read. A network Android hasn't validated (weak signal, captive portal) isn't announced as offline; pages that fail
 * there come from the cache too.
 *
 * [reloadAfterReconnect]: the connection is back: put the real page back; returns true when the page came from the
 * cache and is being read (a refresh is offered instead). [onBackOnline]: after that (the offline sync, say).
 */
class OfflineBar(
    private val context: Context,
    private val scope: CoroutineScope,
    private val binding: () -> ActivityMainBinding?,
    private val reloadAfterReconnect: () -> Boolean,
    private val onBackOnline: () -> Unit,
    private val onRefreshTapped: () -> Unit
) {

    /** No network at all. */
    var offline = false
        private set

    // Went offline: when the connection is back (validated), the page is reloaded or refreshed
    private var reconnectPending = false
    // "Back online · Tap to refresh" is showing for a page that came from the cache
    private var refreshOffered = false
    private var hideBackOnlineJob: Job? = null

    val isShowing: Boolean get() = binding()?.offlineBar?.isVisible == true

    private val connectivityCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = post()
        override fun onLost(network: Network) = post()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = post()
    }

    fun start() {
        context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(connectivityCallback)
    }

    fun stop() {
        try {
            context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(connectivityCallback)
        } catch (_: IllegalArgumentException) {
            // Not registered
        }
    }

    /** A new page: an offered refresh was for the previous one. */
    fun pageChanged() {
        if (!refreshOffered) return
        refreshOffered = false
        binding()?.offlineBar?.isVisible = false
    }

    /** @return true if this reconnected (the page was put back). */
    fun update(): Boolean {
        val b = binding() ?: return false
        val noNetwork = NetworkUtils.hasNoNetwork(context)
        offline = noNetwork
        when {
            noNetwork -> {
                hideBackOnlineJob?.cancel()
                refreshOffered = false
                reconnectPending = true
                b.offlineBar.setBackgroundColor(context.getColor(R.color.offline_bar))
                b.offlineBarIcon.isVisible = true
                b.offlineBarText.setText(R.string.offline_bar)
                b.offlineBar.setOnClickListener(null)
                b.offlineBar.isClickable = false
                b.offlineBar.isVisible = true
            }
            // Back, and the internet works again (validated): only then reload, or it would fail again
            reconnectPending && NetworkUtils.isOnline(context) -> {
                reconnectPending = false
                showBackOnline(offerRefresh = reloadAfterReconnect())
                onBackOnline()
                return true
            }
            // Network back but not validated yet: drop the offline bar, wait for validation
            hideBackOnlineJob?.isActive != true && !refreshOffered -> b.offlineBar.isVisible = false
        }
        return false
    }

    private fun post() {
        binding()?.root?.post { update() }
    }

    private fun showBackOnline(offerRefresh: Boolean) {
        val b = binding() ?: return
        hideBackOnlineJob?.cancel()
        refreshOffered = offerRefresh
        b.offlineBar.setBackgroundColor(context.getColor(R.color.online_bar))
        b.offlineBarIcon.isVisible = false
        b.offlineBarText.setText(if (offerRefresh) R.string.back_online_refresh else R.string.back_online)
        b.offlineBar.isVisible = true
        if (offerRefresh) {
            // Stays until tapped or the next page
            b.offlineBar.setOnClickListener {
                refreshOffered = false
                b.offlineBar.isVisible = false
                onRefreshTapped()
            }
        } else {
            b.offlineBar.setOnClickListener(null)
            b.offlineBar.isClickable = false
            hideBackOnlineJob = scope.launch {
                delay(BACK_ONLINE_BAR_MS)
                binding()?.offlineBar?.isVisible = false
            }
        }
    }

    private companion object {
        const val BACK_ONLINE_BAR_MS = 2_000L
    }
}
