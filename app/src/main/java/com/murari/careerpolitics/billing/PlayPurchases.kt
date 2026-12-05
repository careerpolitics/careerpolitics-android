package com.murari.careerpolitics.billing

import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.Logger
import com.murari.careerpolitics.util.network.ApiClient
import org.json.JSONObject

/**
 * Reports a Google Play purchase to the platform (`POST /play_purchases`, PlayPurchasesController), which reads it
 * from Google, grants CP++ and consumes it. Signed in with the cookies ApiClient shares with the WebView.
 * Blocking: call from Dispatchers.IO.
 */
object PlayPurchases {

    /** What the server did with the purchase. */
    enum class Status {
        /** CP++ granted (now, or earlier for this same purchase). */
        ACTIVE,
        /** Not paid yet (e.g. cash at a shop): the server activates it once Google confirms. */
        PENDING,
        /** Bought for another CareerPolitics account than the one signed in. */
        WRONG_USER,
        /** Google doesn't know it, or it was cancelled / isn't CP++: retrying won't help. */
        REJECTED,
        /** Offline, signed out, or the server couldn't reach Google: try again later (it stays unconsumed). */
        RETRY_LATER
    }

    private const val PATH = "play_purchases"
    private const val APP_HEADER = "X-CareerPolitics-App"
    private const val LOG_TAG = "PlayPurchases"

    fun report(productId: String, purchaseToken: String, priceMicros: Long?, currency: String?): Status = try {
        val body = JSONObject()
            .put("product_id", productId)
            .put("purchase_token", purchaseToken)
            .apply {
                priceMicros?.takeIf { it > 0 }?.let { put("price_micros", it) }
                currency?.let { put("currency", it) }
            }
        val response = ApiClient.post(
            url = AppConfig.url(PATH),
            body = body,
            headers = mapOf(APP_HEADER to "1")
        )
        statusOf(response.code, response.body).also {
            if (it != Status.ACTIVE) Logger.w(LOG_TAG, "Purchase not activated: HTTP ${response.code} → $it")
        }
    } catch (e: Exception) {
        Logger.w(LOG_TAG, "Couldn't report the purchase", e)
        Status.RETRY_LATER
    }

    /** The server's answer (see PlayPurchasesController) as a [Status]. */
    fun statusOf(code: Int, body: String): Status {
        val status = runCatching { JSONObject(body).optString("status") }.getOrDefault("")
        return when {
            code in 200..299 && status in setOf("activated", "already_active") -> Status.ACTIVE
            code == 202 || status == "pending" -> Status.PENDING
            code == 409 || status == "wrong_user" -> Status.WRONG_USER
            code == 422 -> Status.REJECTED
            else -> Status.RETRY_LATER // 401 (signed out), 403, 5xx, unexpected answers
        }
    }
}
