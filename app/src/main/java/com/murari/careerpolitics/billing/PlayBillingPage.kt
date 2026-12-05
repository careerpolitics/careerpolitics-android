package com.murari.careerpolitics.billing

import android.app.Activity
import android.widget.Toast
import com.murari.careerpolitics.R
import com.murari.careerpolitics.util.Logger
import com.murari.careerpolitics.util.UserSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The CP++ page in the app (platform razorpay_subscriptions/new.html.erb) and Google Play: the page's
 * `billingMessage` requests go to [PlayBilling], and the answers back to the page through [send] (namespace
 * "billing", read by the page's script). Play's billing service is only connected once it's needed.
 */
class PlayBillingPage(
    private val activity: Activity,
    private val scope: CoroutineScope,
    private val send: (message: Map<String, Any>) -> Unit
) {

    private val billing by lazy { PlayBilling(activity, scope, ::onResult) }
    private var started = false

    fun onMessage(json: String) {
        // Only the signed-in CP++ page; the server checks the account again
        if (UserSession.userId(activity) == null) return
        when (val request = BillingRequest.parse(json)) {
            is BillingRequest.Prices -> scope.launch {
                started = true
                val prices = billing.prices(request.productIds)
                if (prices.isNotEmpty()) send(mapOf("action" to "prices") + prices)
            }
            is BillingRequest.Purchase -> {
                started = true
                billing.purchase(request.productId, request.accountId)
            }
            null -> Logger.w(LOG_TAG, "Ignored billing message")
        }
    }

    /** Signed in: purchases Play still lists as not consumed go to the server (offline before, pending paid since). */
    fun reportUnfinishedPurchases() {
        if (UserSession.userId(activity) == null) return
        started = true
        billing.reportUnfinishedPurchases()
    }

    fun release() {
        if (started) billing.release()
    }

    /** A purchase from the page, or one finished at start-up. */
    private fun onResult(result: PlayBilling.Result) {
        val message: Map<String, Any> = when (result) {
            PlayBilling.Result.Activated -> {
                Toast.makeText(activity, R.string.cp_plus_activated, Toast.LENGTH_LONG).show()
                mapOf("action" to "activated")
            }
            PlayBilling.Result.Pending -> mapOf("action" to "pending")
            PlayBilling.Result.Cancelled -> mapOf("action" to "cancelled")
            PlayBilling.Result.WrongAccount -> billingError(R.string.cp_plus_wrong_account)
            PlayBilling.Result.NotConfirmedYet -> billingError(R.string.cp_plus_not_confirmed)
            PlayBilling.Result.Rejected -> billingError(R.string.cp_plus_rejected)
            PlayBilling.Result.Unavailable -> billingError(R.string.cp_plus_unavailable)
        }
        send(message)
    }

    private fun billingError(text: Int): Map<String, Any> = mapOf("action" to "error", "message" to activity.getString(text))

    private companion object {
        const val LOG_TAG = "PlayBillingPage"
    }
}
