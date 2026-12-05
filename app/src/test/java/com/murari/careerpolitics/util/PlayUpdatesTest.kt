package com.murari.careerpolitics.util

import com.google.android.play.core.install.model.AppUpdateType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayUpdatesTest {

    private val now = 1_800_000_000_000L
    private val day = 24 * 60 * 60 * 1000L

    private fun typeFor(priority: Int, staleness: Int? = null, lastOfferedAt: Long = 0L,
                        flexible: Boolean = true, immediate: Boolean = true) =
        PlayUpdates.updateTypeFor(priority, staleness, flexible, immediate, lastOfferedAt, now)

    @Test
    fun `priority 4 and up must be installed now`() {
        assertEquals(AppUpdateType.IMMEDIATE, typeFor(priority = 4))
        assertEquals(AppUpdateType.IMMEDIATE, typeFor(priority = 5, lastOfferedAt = now))
    }

    @Test
    fun `priority 2 (release yml) is offered while the app keeps working, once a day`() {
        assertEquals(AppUpdateType.FLEXIBLE, typeFor(priority = 2))
        assertNull(typeFor(priority = 2, lastOfferedAt = now - day / 2))
        assertEquals(AppUpdateType.FLEXIBLE, typeFor(priority = 2, lastOfferedAt = now - day))
    }

    @Test
    fun `a low priority update is offered once the version is a week old`() {
        assertNull(typeFor(priority = 0, staleness = 3))
        assertEquals(AppUpdateType.FLEXIBLE, typeFor(priority = 0, staleness = 7))
    }

    @Test
    fun `nothing when Play doesn't allow that kind of update`() {
        assertNull(typeFor(priority = 2, flexible = false))
        // Immediate not allowed: a flexible one instead
        assertEquals(AppUpdateType.FLEXIBLE, typeFor(priority = 4, immediate = false))
    }
}
