package com.murari.careerpolitics.util

import android.content.*
import androidx.core.app.NotificationManagerCompat
import android.widget.Toast
import com.murari.careerpolitics.activities.VideoPlayerActivity
import com.murari.careerpolitics.events.VideoPlayerPauseEvent
import com.murari.careerpolitics.events.VideoPlayerTickEvent
import com.murari.careerpolitics.media.PodcastPlayer
import com.murari.careerpolitics.services.PushNotificationService
import com.murari.careerpolitics.webclients.CustomWebViewClient
import com.murari.careerpolitics.work.SavedJobPdfsWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * `window.AndroidBridge` for the platform's web code.
 *
 * Methods are called by WebViewManager's message listener (main thread, our origins only) with
 * the arguments the page passed. Player/UI work still goes through [scope] (the activity's
 * lifecycleScope), so nothing runs after the activity is destroyed.
 */
class AndroidWebViewBridge(
    private val context: Context,
    private val scope: CoroutineScope,
    /** Shared with the native mini-player. */
    private val podcastPlayer: PodcastPlayer,
    /** The editor wants a native cover image, cropped to `ratio` (width / height) if set. Main thread. */
    private val onCoverUploadRequested: (ratio: Float?) -> Unit = {},
    /** The editor wants a native image for the post body (uploaded as it is, scaled down). Main thread. */
    private val onImageUploadRequested: () -> Unit = {},
    /** Someone just signed in (not every signed-in page load). Main thread. */
    private val onUserSignedIn: () -> Unit = {},
    /**
     * The page reported who's signed in (every page load) or a sign-out; [userChanged] is `true`
     * for a real sign-in/sign-out. Main thread.
     */
    private val onUserInfo: (userChanged: Boolean) -> Unit = {}
) {

    var webViewClient: CustomWebViewClient? = null

    private var videoEventJob: Job? = null

    /** The native video player is open and reporting progress back to the page. */
    val isVideoActive: Boolean get() = videoEventJob?.isActive == true

    init {
        podcastPlayer.sendToWeb = { message -> webViewClient?.sendBridgeMessage("podcast", message) }
    }

    companion object {
        private const val LOG_TAG = "AndroidWebViewBridge"
    }

    // Logging from JavaScript
    fun logError(tag: String, message: String) {
        Logger.e("JS:$tag", message)
    }

    // Copy text to clipboard
    fun copyToClipboard(text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("CareerPolitics", text))
    }

    // Show toast from JS
    fun showToast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    // Share plain text via Android share sheet
    fun shareText(text: String) {
        Analytics.event("share", "page" to "web")
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            putExtra(Intent.EXTRA_TEXT, text)
            type = "text/plain"
        }
        context.startActivity(Intent.createChooser(shareIntent, null))
    }

    // Podcast control from WebView (platform podcastPlayback.js)
    fun podcastMessage(message: String) {
        val map = parseMessage(message, "Podcast") ?: return

        scope.launch {
            when (map["action"]) {
                "load"      -> map["url"]?.takeIf { it.isNotEmpty() }?.let(podcastPlayer::load)
                "play"      -> podcastPlayer.play(map["url"]?.takeIf { it.isNotEmpty() }, map["seconds"])
                "pause"     -> podcastPlayer.pause()
                "seek"      -> podcastPlayer.seek(map["seconds"])
                "rate"      -> podcastPlayer.rate(map["rate"])
                "muted"     -> podcastPlayer.mute(map["muted"])
                "volume"    -> podcastPlayer.volume(map["volume"])
                "metadata"  -> podcastPlayer.metadata(
                    map["episodeName"], map["podcastName"], map["podcastImageUrl"]
                )
                "terminate" -> terminatePodcast()
                else        -> Logger.w(LOG_TAG, "Unknown podcast action: ${map["action"]}")
            }
        }
    }

    // User login bridge — the platform sends this on every page load while signed in
    fun userLoginMessage(message: String) {
        try {
            Analytics.setSignedIn(true)
            val userData = JSONObject(message)
            val userId = userData.optString("id", "")
            if (userId.isBlank()) return

            // Platform AsyncInfo user data
            val profile = UserSession.Profile(
                userId = userId,
                username = userData.optString("username", ""),
                name = userData.optStringOrNull("name"),
                avatarUrl = userData.optStringOrNull("profile_image_90"),
                isAdmin = userData.optBoolean("admin", false),
                isTrusted = userData.optBoolean("trusted", false)
            )
            val signedIn = UserSession.save(context, profile)
            // The user's light/dark setting (also sent with the colour-mode message by newer site versions)
            val theme = AppTheme.fromBodyClass(userData.optStringOrNull("config_body_class"))
            scope.launch {
                theme?.let { AppTheme.update(context, it) }
                if (signedIn) onUserSignedIn()
                onUserInfo(signedIn)
            }

            // No-op unless this user + token pair isn't registered yet
            PushNotificationService.registerFcmToken(context, userId)
        } catch (e: Exception) {
            Logger.e(LOG_TAG, "Error handling userLoginMessage", e)
        }
    }

    // User logout bridge — the platform sends this on every page load while signed out,
    // so only act on a real signed-in → signed-out change
    fun userLogoutMessage(message: String) {
        try {
            UserSession.clear(context) ?: return
            Logger.d(LOG_TAG, "User signed out")
            Analytics.setSignedIn(false)

            PushNotificationService.unregisterDevice(context)
            // The previous user's notifications go too (a Reply on one would post as the next person)
            NotificationManagerCompat.from(context).cancelAll()
            AppShortcuts.removeConversations(context)
            // Saved copies are the previous user's reading list (and their saved jobs' PDFs are no longer fetched)
            OfflineArticles.clear(context)
            SavedJobPdfsWorker.cancel(context)
            // So are their recent searches: the next person on this phone mustn't see them
            AppPreferences.clearRecentSearches(context)

            scope.launch {
                terminatePodcast()
                // No setting when signed out: follow the phone, as the site does
                AppTheme.update(context, AppTheme.Preference.SYSTEM)
                onUserInfo(true)
            }
        } catch (e: Exception) {
            Logger.e(LOG_TAG, "Error handling userLogoutMessage", e)
        }
    }

    // Editor cover image (platform ArticleCoverImage.jsx): {"action": "coverImageUpload", "ratio": "1000.0 / 420.0"}
    fun coverUploadMessage(message: String) {
        val map = parseMessage(message, "Cover upload") ?: return
        val ratio = CoverImageUploader.parseRatio(map["ratio"])
        scope.launch { onCoverUploadRequested(ratio) }
    }

    // Editor body image (platform ImageUploader.jsx): {"action": "imageUpload"}
    fun imageUploadMessage(message: String) {
        val map = parseMessage(message, "Image upload") ?: return
        if (map["action"] == "imageUpload") scope.launch { onImageUploadRequested() }
    }

    // Video playback control from WebView
    fun videoMessage(message: String) {
        val map = parseMessage(message, "Video") ?: return

        scope.launch {
            when (map["action"]) {
                "play" -> playVideo(map["url"], map["seconds"])
                else   -> Logger.w(LOG_TAG, "Unknown video action: ${map["action"]}")
            }
        }
    }

    private fun playVideo(url: String?, seconds: String?) {
        if (url.isNullOrEmpty()) return

        podcastPlayer.pauseForVideo()

        // Launch video player activity
        context.startActivity(VideoPlayerActivity.newIntent(context, url, seconds ?: "0"))

        // Collect video events via AppEventBus (replaces EventBus register/subscribe)
        videoEventJob?.cancel()
        videoEventJob = scope.launch {
            launch {
                AppEventBus.on<VideoPlayerPauseEvent>().collect { event ->
                    webViewClient?.sendBridgeMessage("video", mapOf("action" to event.action))
                    videoEventJob?.cancel()
                }
            }
            launch {
                AppEventBus.on<VideoPlayerTickEvent>().collect { event ->
                    webViewClient?.sendBridgeMessage("video", mapOf(
                        "action" to event.action,
                        "currentTime" to event.seconds
                    ))
                }
            }
        }
    }

    /** Stops the podcast and its background service (page closed the player, or sign-out). */
    private fun terminatePodcast() {
        videoEventJob?.cancel()
        videoEventJob = null
        podcastPlayer.terminate()
    }

    /**
     * The activity is going away (rotation, back, …): disconnect, but let a playing podcast
     * continue in [com.murari.careerpolitics.media.PodcastService].
     */
    fun release() {
        videoEventJob?.cancel()
        videoEventJob = null
        podcastPlayer.release()
    }

    private fun parseMessage(message: String, kind: String): Map<String, String>? =
        try {
            JSONObject(message).let { json ->
                json.keys().asSequence().associateWith { json.optString(it) }
            }
        } catch (e: Exception) {
            Logger.e(LOG_TAG, "$kind JSON parse error", e)
            null
        }
}
