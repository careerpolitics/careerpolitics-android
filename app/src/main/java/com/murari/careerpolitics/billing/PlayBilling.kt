package com.murari.careerpolitics.billing

import android.app.Activity
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import com.murari.careerpolitics.util.Analytics
import com.murari.careerpolitics.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * CP++ through Google Play (one-time products, `CpSubscription::PLAY_PRODUCTS` on the platform). The app only opens
 * Play's purchase sheet and hands the result to the server ([PlayPurchases]); the server checks the purchase with
 * Google, grants CP++ and consumes it. A purchase the server hasn't taken yet (offline, app closed, pending payment)
 * stays unconsumed in Play and is reported again by [reportUnfinishedPurchases] at the next start.
 *
 * [onResult] tells the page (and the person) how a purchase went. Main thread.
 */
class PlayBilling(
    private val activity: Activity,
    private val scope: CoroutineScope,
    private val onResult: (Result) -> Unit
) {

    sealed class Result {
        object Activated : Result()
        object Pending : Result()
        object Cancelled : Result()
        object WrongAccount : Result()
        /** Paid, but the server hasn't confirmed it yet: it's retried at the next start. */
        object NotConfirmedYet : Result()
        /** The server refused it (Google doesn't know it, or it was cancelled): Google refunds it within 3 days. */
        object Rejected : Result()
        object Unavailable : Result()
    }

    private val purchasesListener = PurchasesUpdatedListener { result, purchases -> onPurchasesUpdated(result, purchases) }

    private val client: BillingClient = BillingClient.newBuilder(activity.applicationContext)
        .setListener(purchasesListener)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    private val connectLock = Mutex()
    // Products shown on the page, for the purchase sheet and the price recorded with the purchase
    private val productDetails = mutableMapOf<String, ProductDetails>()
    // Purchases being reported right now (the listener and the start-up check can see the same one)
    private val reporting = mutableSetOf<String>()

    /** Play's prices for [productIds] (formatted, e.g. "₹99.00"); empty when Play isn't available. */
    suspend fun prices(productIds: List<String>): Map<String, String> {
        if (!connect()) return emptyMap()
        val details = queryDetails(productIds)
        return details.mapNotNull { detail -> detail.oneTimePurchaseOfferDetails?.formattedPrice?.let { detail.productId to it } }
            .toMap()
    }

    /** Opens Play's purchase sheet for [productId], tied to the CareerPolitics account [accountId]. */
    fun purchase(productId: String, accountId: String) {
        scope.launch {
            if (!connect()) return@launch onResult(Result.Unavailable)
            val details = productDetails[productId] ?: queryDetails(listOf(productId)).firstOrNull()
            val offer = details?.oneTimePurchaseOfferDetails
            if (details == null || offer == null) {
                Logger.w(LOG_TAG, "Product $productId isn't available in Play")
                return@launch onResult(Result.Unavailable)
            }
            val params = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(
                    listOf(
                        BillingFlowParams.ProductDetailsParams.newBuilder()
                            .setProductDetails(details)
                            .apply { offer.offerToken?.let { setOfferToken(it) } }
                            .build()
                    )
                )
                .setObfuscatedAccountId(accountId)
                .build()
            Analytics.event("cp_plus_purchase_start", "product" to productId)
            val launch = client.launchBillingFlow(activity, params)
            when (launch.responseCode) {
                BillingClient.BillingResponseCode.OK -> Unit // the result comes to purchasesListener
                // An earlier purchase the server never took (offline, say): report it now
                BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> reportUnfinishedPurchases(fromPage = true)
                BillingClient.BillingResponseCode.USER_CANCELED -> onResult(Result.Cancelled)
                else -> {
                    Logger.w(LOG_TAG, "Purchase sheet didn't open: ${launch.responseCode}")
                    onResult(Result.Unavailable)
                }
            }
        }
    }

    /**
     * Reports every purchase Play still lists (bought, not consumed yet) to the server: after a crash, while offline,
     * or once a pending payment completes. Call at start while signed in.
     */
    fun reportUnfinishedPurchases(fromPage: Boolean = false) {
        scope.launch {
            if (!connect()) {
                if (fromPage) onResult(Result.Unavailable)
                return@launch
            }
            val result = client.queryPurchasesAsync(
                QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
            )
            if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
                if (fromPage) onResult(Result.Unavailable)
                return@launch
            }
            val purchased = result.purchasesList.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
            if (purchased.isEmpty() && fromPage) onResult(Result.Unavailable)
            purchased.forEach { report(it, toPage = fromPage) }
        }
    }

    fun release() {
        client.endConnection()
    }

    private fun onPurchasesUpdated(result: BillingResult, purchases: List<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> purchases.orEmpty().forEach { purchase ->
                when (purchase.purchaseState) {
                    Purchase.PurchaseState.PURCHASED -> scope.launch { report(purchase, toPage = true) }
                    // Paid later (cash at a shop, bank transfer): the server activates it once Google confirms
                    Purchase.PurchaseState.PENDING -> onResult(Result.Pending)
                    else -> Unit
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> onResult(Result.Cancelled)
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> reportUnfinishedPurchases(fromPage = true)
            else -> {
                Logger.w(LOG_TAG, "Purchase failed: ${result.responseCode}")
                onResult(Result.Unavailable)
            }
        }
    }

    private suspend fun report(purchase: Purchase, toPage: Boolean) {
        val productId = purchase.products.firstOrNull() ?: return
        if (!reporting.add(purchase.purchaseToken)) return
        try {
            val offer = productDetails[productId]?.oneTimePurchaseOfferDetails
            val status = withContext(Dispatchers.IO) {
                PlayPurchases.report(productId, purchase.purchaseToken, offer?.priceAmountMicros, offer?.priceCurrencyCode)
            }
            val outcome = when (status) {
                PlayPurchases.Status.ACTIVE -> Result.Activated.also {
                    Analytics.event("cp_plus_purchase", "product" to productId)
                }
                PlayPurchases.Status.PENDING -> Result.Pending
                PlayPurchases.Status.WRONG_USER -> Result.WrongAccount
                PlayPurchases.Status.REJECTED -> Result.Rejected
                PlayPurchases.Status.RETRY_LATER -> Result.NotConfirmedYet
            }
            // At start-up only a newly activated purchase is worth telling; the rest is retried quietly
            if (toPage || outcome == Result.Activated) onResult(outcome)
        } finally {
            reporting.remove(purchase.purchaseToken)
        }
    }

    private suspend fun queryDetails(productIds: List<String>): List<ProductDetails> {
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productIds.map {
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(it)
                    .setProductType(BillingClient.ProductType.INAPP)
                    .build()
            })
            .build()
        val result = client.queryProductDetails(params)
        if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
            Logger.w(LOG_TAG, "No product details: ${result.billingResult.responseCode}")
            return emptyList()
        }
        val details = result.productDetailsList.orEmpty()
        details.forEach { productDetails[it.productId] = it }
        return details
    }

    /** Connects once; afterwards the client reconnects by itself (enableAutoServiceReconnection). */
    private suspend fun connect(): Boolean = connectLock.withLock {
        if (client.isReady) return@withLock true
        suspendCancellableCoroutine { continuation ->
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (continuation.isActive) {
                        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                            Logger.w(LOG_TAG, "Play Billing unavailable: ${result.responseCode}")
                        }
                        continuation.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
                    }
                }

                override fun onBillingServiceDisconnected() {
                    if (continuation.isActive) continuation.resume(false)
                }
            })
        }
    }

    private companion object {
        const val LOG_TAG = "PlayBilling"
    }
}
