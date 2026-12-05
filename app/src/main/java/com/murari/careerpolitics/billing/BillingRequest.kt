package com.murari.careerpolitics.billing

import org.json.JSONException
import org.json.JSONObject

/**
 * What the CP++ page asks for (bridge message `billingMessage`, platform `razorpay_subscriptions/new.html.erb`):
 *  - `{"action": "prices", "product_ids": ["cp_plus_monthly", …]}`: Play's prices, to show instead of the site's
 *  - `{"action": "purchase", "product_id": "cp_plus_monthly", "account_id": "12.ab34…"}`: open Play's purchase sheet;
 *    the account id ties the purchase to the signed-in CareerPolitics account (checked by the server)
 */
sealed class BillingRequest {

    data class Prices(val productIds: List<String>) : BillingRequest()

    data class Purchase(val productId: String, val accountId: String) : BillingRequest()

    companion object {
        // Play product ids: lowercase letters, digits, _ and .
        private val PRODUCT_ID = Regex("^[a-z0-9_.]{1,100}$")
        // Payments::GooglePlay.account_id: "<user id>.<signature>", at most 64 characters (Play's limit)
        private val ACCOUNT_ID = Regex("^[0-9]+\\.[0-9a-f]{16,62}$")
        private const val MAX_PRODUCTS = 10

        /** The bridge message's JSON, or null when it isn't a valid request. */
        fun parse(json: String): BillingRequest? = try {
            val data = JSONObject(json)
            when (data.optString("action")) {
                "prices" -> {
                    val ids = data.optJSONArray("product_ids")
                    val productIds = (0 until (ids?.length() ?: 0)).map { ids!!.optString(it) }
                        .filter(PRODUCT_ID::matches)
                        .distinct()
                        .take(MAX_PRODUCTS)
                    productIds.takeIf { it.isNotEmpty() }?.let(::Prices)
                }
                "purchase" -> {
                    val productId = data.optString("product_id").takeIf(PRODUCT_ID::matches)
                    val accountId = data.optString("account_id").takeIf { it.length <= 64 && ACCOUNT_ID.matches(it) }
                    if (productId != null && accountId != null) Purchase(productId, accountId) else null
                }
                else -> null
            }
        } catch (_: JSONException) {
            null
        }
    }
}
