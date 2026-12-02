package com.murari.careerpolitics.auth

import android.app.Activity
import android.webkit.CookieManager
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.Logger
import com.murari.careerpolitics.util.network.ApiClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * Manages Google sign-in via the Credential Manager API.
 *
 * Responsibilities:
 *  - Initialise CredentialManager
 *  - Launch the native "Sign in with Google" flow
 *  - Exchange the resulting ID token with the platform's MobileAuthController
 *  - Copy the session cookies from that response into the WebView
 */
class GoogleAuthManager(
    private val activity: Activity,
    private val scope: CoroutineScope,
    private val onAuthComplete: () -> Unit,
    private val onAuthFailed: ((String) -> Unit)? = null
) {

    companion object {
        private const val LOG_TAG = "GoogleAuthManager"
        private const val MOBILE_AUTH_PATH = "api/auth/mobile_exchange"
        private const val NONCE_PATH = "/api/auth/mobile_nonce"
    }

    private var credentialManager: CredentialManager? = null
    private var signInInProgress = false

    // ------------------------------------------------------------------
    // Initialisation
    // ------------------------------------------------------------------

    fun init() {
        if (AppConfig.googleWebClientId.isBlank()) {
            Logger.w(LOG_TAG, "Google web client ID not configured — native sign-in disabled")
            return
        }
        credentialManager = CredentialManager.create(activity)
    }

    val isAvailable: Boolean get() = credentialManager != null

    // ------------------------------------------------------------------
    // Sign-in flow
    // ------------------------------------------------------------------

    /**
     * Launches the native Google sign-in flow.
     * @return `true` if the flow was started (or already in progress), `false` if unavailable.
     */
    fun launchSignIn(): Boolean {
        val cm = credentialManager ?: run {
            Logger.w(LOG_TAG, "CredentialManager not initialised")
            return false
        }

        if (signInInProgress) {
            Logger.d(LOG_TAG, "Sign-in already in progress")
            return true
        }
        signInInProgress = true

        scope.launch {
            try {
                // The user tapped "Continue with Google" on the web page, so use the button flow:
                // it always shows the account picker and lets the user add an account if none exist.
                // The server's one-time nonce goes into the ID token, so a leaked token can't be replayed.
                val option = GetSignInWithGoogleOption.Builder(AppConfig.googleWebClientId)
                    .apply { fetchNonce()?.let { setNonce(it) } }
                    .build()
                val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
                val result = cm.getCredential(activity, request)
                handleResult(result)
            } catch (e: GetCredentialCancellationException) {
                // User dismissed the sheet — stay on the current page, no browser fallback
                Logger.d(LOG_TAG, "Google sign-in cancelled by user")
            } catch (e: NoCredentialException) {
                Logger.w(LOG_TAG, "No Google account available for sign-in")
                onAuthFailed?.invoke("no_credential")
            } catch (e: GetCredentialException) {
                Logger.e(LOG_TAG, "Credential Manager sign-in failed: ${e.type}", e)
                onAuthFailed?.invoke(e.type)
            } finally {
                // Only now: the token exchange runs in this same coroutine, so a second tap can't
                // start a parallel exchange
                signInInProgress = false
            }
        }
        return true
    }

    // ------------------------------------------------------------------
    // Internal helpers
    // ------------------------------------------------------------------

    /** A one-time nonce from the server, or null (older server, offline): sign-in then works without one. */
    private suspend fun fetchNonce(): String? = withContext(Dispatchers.IO) {
        try {
            val response = ApiClient.get(AppConfig.url(NONCE_PATH), headers = mapOf("User-Agent" to AppConfig.userAgent))
            if (response.isSuccess) JSONObject(response.body).optString("nonce").takeIf { it.isNotBlank() } else null
        } catch (e: Exception) {
            Logger.w(LOG_TAG, "No sign-in nonce: ${e.javaClass.simpleName}")
            null
        }
    }

    private suspend fun handleResult(result: GetCredentialResponse) {
        val idToken = try {
            GoogleIdTokenCredential.createFrom(result.credential.data).idToken
        } catch (e: Exception) {
            Logger.e(LOG_TAG, "Failed to parse Google credential", e)
            onAuthFailed?.invoke("credential_parse_error")
            return
        }

        if (idToken.isBlank()) {
            Logger.w(LOG_TAG, "ID token is empty after sign-in")
            onAuthFailed?.invoke("empty_token")
            return
        }

        Logger.d(LOG_TAG, "ID token obtained — exchanging with backend")
        exchangeToken(idToken)
    }

    private suspend fun exchangeToken(idToken: String) {
        try {
            val payload = JSONObject().apply {
                put("provider", "google_oauth2")
                put("id_token", idToken)
            }

            val response = withContext(Dispatchers.IO) {
                ApiClient.post(
                    url = AppConfig.url(MOBILE_AUTH_PATH),
                    body = payload,
                    headers = mapOf("User-Agent" to AppConfig.userAgent)
                )
            }

            if (!response.isSuccess) {
                Logger.e(LOG_TAG, "Auth exchange failed: HTTP ${response.code}")
                onAuthFailed?.invoke("http_${response.code}")
                return
            }

            // The server signs the user in by setting cookies (session, remember_user_token,
            // forem_user_signed_in, jwt). The shared cookie jar stores them too, but wait here
            // until every one is in the WebView's CookieManager before the page reloads.
            if (response.setCookies.isEmpty()) {
                Logger.e(LOG_TAG, "Auth exchange succeeded but returned no session cookies")
                onAuthFailed?.invoke("no_session_cookies")
                return
            }
            syncSessionCookies(response.setCookies)

            Logger.d(LOG_TAG, "Auth exchange succeeded")
            onAuthComplete()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.e(LOG_TAG, "Error during token exchange", e)
            onAuthFailed?.invoke("exchange_error")
        }
    }

    /** Stores each `Set-Cookie` value for the site and waits until they're all saved. */
    private suspend fun syncSessionCookies(setCookieHeaders: List<String>) {
        val cookieManager = CookieManager.getInstance()
        setCookieHeaders.forEach { header ->
            suspendCancellableCoroutine { continuation ->
                cookieManager.setCookie(AppConfig.baseUrl, header) { continuation.resume(Unit) }
            }
        }
        cookieManager.flush()
    }
}
