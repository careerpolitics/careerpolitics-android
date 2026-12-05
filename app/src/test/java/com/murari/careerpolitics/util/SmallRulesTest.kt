package com.murari.careerpolitics.util

import com.murari.careerpolitics.ui.shell.WebFileChooser
import com.murari.careerpolitics.ui.shell.WebFileChooser.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The small rules behind the review card, the unread badge and the page's file inputs. */
class SmallRulesTest {

    private val day = 24 * 60 * 60 * 1000L
    private val now = 1_800_000_000_000L

    @Test
    fun `the review card after the third finished test, then every 120 days`() {
        assertFalse(PlayReview.shouldAsk(finishedTests = 2, lastAskedAt = 0L, now = now))
        assertTrue(PlayReview.shouldAsk(finishedTests = 3, lastAskedAt = 0L, now = now))
        assertFalse(PlayReview.shouldAsk(finishedTests = 9, lastAskedAt = now - 30 * day, now = now))
        assertTrue(PlayReview.shouldAsk(finishedTests = 9, lastAskedAt = now - 120 * day, now = now))
    }

    @Test
    fun `the unread count is the plain-text number`() {
        assertEquals(12, NotificationCount.parse("12"))
        assertEquals(0, NotificationCount.parse(" 0\n"))
        assertNull(NotificationCount.parse("<html>"))
        assertNull(NotificationCount.parse("-1"))
    }

    @Test
    fun `file inputs that only take images or videos use the Photo Picker`() {
        assertEquals(MediaKind.IMAGES, WebFileChooser.mediaKindFor(arrayOf("image/png,image/jpeg")))
        assertEquals(MediaKind.VIDEOS, WebFileChooser.mediaKindFor(arrayOf("video/mp4")))
        assertEquals(MediaKind.IMAGES_AND_VIDEOS, WebFileChooser.mediaKindFor(arrayOf("image/*", "video/*")))
    }

    @Test
    fun `other file inputs use the document picker`() {
        assertNull(WebFileChooser.mediaKindFor(arrayOf("application/pdf")))
        assertNull(WebFileChooser.mediaKindFor(arrayOf("image/*,.pdf")))
        assertNull(WebFileChooser.mediaKindFor(arrayOf("")))
        assertNull(WebFileChooser.mediaKindFor(null))
    }
}
