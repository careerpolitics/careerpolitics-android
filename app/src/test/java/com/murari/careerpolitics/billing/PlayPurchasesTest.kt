package com.murari.careerpolitics.billing

import com.murari.careerpolitics.billing.PlayPurchases.Status
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayPurchasesTest {

    @Test
    fun `activated and already active purchases are active`() {
        assertEquals(Status.ACTIVE, PlayPurchases.statusOf(200, """{"status":"activated","active_until":"2027-01-05T10:00:00Z"}"""))
        assertEquals(Status.ACTIVE, PlayPurchases.statusOf(200, """{"status":"already_active"}"""))
    }

    @Test
    fun `server answers map to what the app does next`() {
        assertEquals(Status.PENDING, PlayPurchases.statusOf(202, """{"status":"pending"}"""))
        assertEquals(Status.WRONG_USER, PlayPurchases.statusOf(409, """{"status":"wrong_user"}"""))
        assertEquals(Status.REJECTED, PlayPurchases.statusOf(422, """{"status":"invalid"}"""))
        assertEquals(Status.RETRY_LATER, PlayPurchases.statusOf(503, """{"status":"unavailable"}"""))
    }

    @Test
    fun `signed out, refused or unreadable answers are retried later`() {
        assertEquals(Status.RETRY_LATER, PlayPurchases.statusOf(401, """{"error":"You need to sign in"}"""))
        assertEquals(Status.RETRY_LATER, PlayPurchases.statusOf(403, """{"error":"Not allowed"}"""))
        assertEquals(Status.RETRY_LATER, PlayPurchases.statusOf(200, "<html>"))
    }
}
