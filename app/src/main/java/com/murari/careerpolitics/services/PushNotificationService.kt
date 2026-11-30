package com.murari.careerpolitics.services

import android.content.Context
import android.webkit.CookieManager
import androidx.core.content.edit
import com.google.firebase.messaging.FirebaseMessaging
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.Logger
import com.murari.careerpolitics.util.network.ApiClient
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Registers / unregisters this install's FCM token with the platform
 * (`POST` / `DELETE /users/devices/fcm_token`).
 */
object PushNotificationService {

    private const val TAG = "PushNotificationService"
    private const val FCM_TOKEN_PATH = "users/devices/fcm_token"
    private const val CONNECT_TIMEOUT = 10_000
    private const val READ_TIMEOUT = 10_000
    private const val MAX_RETRIES = 3
    private const val INITIAL_BACKOFF_MS = 1000L

    // Which user + token pair the server last accepted, so page loads don't re-register
    private const val PREFS = "push_prefs"
    private const val KEY_REGISTERED_USER_ID = "registered_user_id"
    private const val KEY_REGISTERED_TOKEN = "registered_token"

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Page loads fire registration repeatedly; run one register/unregister at a time
    private val mutex = Mutex()

    /**
     * Registers the current FCM token for [userId] unless exactly that pair is already
     * registered. Safe to call on every page load.
     */
    fun registerFcmToken(context: Context, userId: String) {
        serviceScope.launch {
            mutex.withLock {
                try {
                    val token = fetchFcmToken()
                    val prefs = prefs(context)
                    if (prefs.getString(KEY_REGISTERED_USER_ID, null) == userId &&
                        prefs.getString(KEY_REGISTERED_TOKEN, null) == token
                    ) {
                        return@withLock
                    }

                    val cookies = CookieManager.getInstance().getCookie(AppConfig.baseUrl)
                    if (cookies.isNullOrBlank()) {
                        Logger.d(TAG, "No session cookies, skipping FCM registration")
                        return@withLock
                    }

                    sendTokenWithRetry(token, cookies)
                    prefs.edit {
                        putString(KEY_REGISTERED_USER_ID, userId)
                        putString(KEY_REGISTERED_TOKEN, token)
                    }
                } catch (e: Exception) {
                    Logger.e(TAG, "Failed to register FCM token", e)
                }
            }
        }
    }

    /**
     * Removes this install's token from the server after the user signs out. Unauthenticated by
     * design (the web session is already gone); the token itself identifies the device.
     */
    fun unregisterDevice(context: Context) {
        serviceScope.launch {
            mutex.withLock {
                try {
                    val token = fetchFcmToken()
                    val response = ApiClient.delete(
                        url = AppConfig.url(FCM_TOKEN_PATH),
                        body = JSONObject().put("fcm_token", token)
                    )
                    Logger.d(TAG, "Device unregistration response: ${response.code}")
                } catch (e: Exception) {
                    // If this fails (e.g. offline) the token moves to whoever signs in next
                    Logger.e(TAG, "Error unregistering device", e)
                } finally {
                    // Forget the registration either way so the next sign-in registers again
                    prefs(context).edit { clear() }
                }
            }
        }
    }

    /**
     * Fetch FCM token from Firebase
     */
    private suspend fun fetchFcmToken(): String =
        suspendCancellableCoroutine { continuation ->
            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { token -> continuation.resume(token) }
                .addOnFailureListener { exception -> continuation.resumeWithException(exception) }
        }

    /**
     * Send token with exponential backoff retry
     */
    private suspend fun sendTokenWithRetry(token: String, cookies: String) {
        var attempt = 0
        var backoff = INITIAL_BACKOFF_MS
        while (attempt < MAX_RETRIES) {
            try {
                sendTokenToServer(token, cookies)
                return
            } catch (e: Exception) {
                attempt++
                if (attempt >= MAX_RETRIES) {
                    Logger.e(TAG, "FCM registration failed after $MAX_RETRIES attempts", e)
                    throw e
                }
                Logger.w(TAG, "FCM registration attempt $attempt failed, retrying in ${backoff}ms")
                delay(backoff)
                backoff *= 2
            }
        }
    }

    /**
     * Send token to backend server. Throws on failure for retry logic.
     */
    private fun sendTokenToServer(token: String, cookies: String) {
        val payload = JSONObject().apply {
            put("fcm_token", token)
            put("app_bundle", AppConfig.applicationId)
            put("platform", "android")
        }

        val response = ApiClient.post(
            url = AppConfig.url(FCM_TOKEN_PATH),
            body = payload,
            cookies = cookies,
            connectTimeout = CONNECT_TIMEOUT,
            readTimeout = READ_TIMEOUT
        )

        if (response.isSuccess) {
            Logger.d(TAG, "FCM token registered successfully")
        } else {
            throw java.io.IOException("FCM registration failed: HTTP ${response.code}")
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}