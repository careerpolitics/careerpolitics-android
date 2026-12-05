package com.murari.careerpolitics.billing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BillingRequestTest {

    private val accountId = "42.0123456789abcdef0123456789abcdef"

    @Test
    fun `prices keeps valid product ids only`() {
        val request = BillingRequest.parse(
            """{"action":"prices","product_ids":["cp_plus_monthly","cp_plus_yearly","<script>","cp_plus_monthly"]}"""
        )
        assertEquals(BillingRequest.Prices(listOf("cp_plus_monthly", "cp_plus_yearly")), request)
    }

    @Test
    fun `prices without valid ids is ignored`() {
        assertNull(BillingRequest.parse("""{"action":"prices","product_ids":["Bad Id"]}"""))
        assertNull(BillingRequest.parse("""{"action":"prices"}"""))
    }

    @Test
    fun `purchase needs a product and the signed account id`() {
        assertEquals(
            BillingRequest.Purchase("cp_plus_yearly", accountId),
            BillingRequest.parse("""{"action":"purchase","product_id":"cp_plus_yearly","account_id":"$accountId"}""")
        )
        assertNull(BillingRequest.parse("""{"action":"purchase","product_id":"cp_plus_yearly"}"""))
        assertNull(BillingRequest.parse("""{"action":"purchase","product_id":"cp_plus_yearly","account_id":"someone@example.com"}"""))
        assertNull(BillingRequest.parse("""{"action":"purchase","account_id":"$accountId"}"""))
    }

    @Test
    fun `account ids longer than Play allows are refused`() {
        val tooLong = "1234567." + "a".repeat(60)
        assertNull(BillingRequest.parse("""{"action":"purchase","product_id":"cp_plus_monthly","account_id":"$tooLong"}"""))
    }

    @Test
    fun `other messages and bad JSON are ignored`() {
        assertNull(BillingRequest.parse("""{"action":"refund"}"""))
        assertNull(BillingRequest.parse("not json"))
    }
}
