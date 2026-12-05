package com.murari.careerpolitics.config

import org.junit.Assert.*
import org.junit.Test

class AppConfigTest {

    @Test
    fun `isValidAppUrl accepts base domain`() {
        assertTrue(AppConfig.isValidAppUrl("https://careerpolitics.com/"))
    }

    @Test
    fun `isValidAppUrl accepts www`() {
        assertTrue(AppConfig.isValidAppUrl("https://www.careerpolitics.com/page"))
    }

    @Test
    fun `isValidAppUrl rejects other subdomains`() {
        assertFalse(AppConfig.isValidAppUrl("https://old-blog.careerpolitics.com/login"))
        assertFalse(AppConfig.isValidAppUrl("https://www.www.careerpolitics.com/"))
    }

    @Test
    fun `isValidAppUrl rejects unrelated domain`() {
        assertFalse(AppConfig.isValidAppUrl("https://evil.com/careerpolitics.com"))
    }

    @Test
    fun `isValidAppUrl rejects domain suffix attack`() {
        assertFalse(AppConfig.isValidAppUrl("https://notcareerpolitics.com/"))
    }

    @Test
    fun `isValidAppUrl rejects empty string`() {
        assertFalse(AppConfig.isValidAppUrl(""))
    }

    @Test
    fun `isValidAppUrl rejects malformed url`() {
        assertFalse(AppConfig.isValidAppUrl("not-a-url"))
    }

    @Test
    fun `isValidAppUrl rejects javascript url`() {
        assertFalse(AppConfig.isValidAppUrl("javascript:alert(document.cookie)"))
    }

    @Test
    fun `isValidAppUrl rejects non-https schemes on the base domain`() {
        assertFalse(AppConfig.isValidAppUrl("http://careerpolitics.com/"))
        assertFalse(AppConfig.isValidAppUrl("content://careerpolitics.com/x"))
        assertFalse(AppConfig.isValidAppUrl("file://careerpolitics.com/x"))
    }

    @Test
    fun `url joins base and path with exactly one slash`() {
        assertEquals("https://careerpolitics.com/users/devices/fcm_token", AppConfig.url("users/devices/fcm_token"))
        assertEquals("https://careerpolitics.com/notifications", AppConfig.url("/notifications"))
    }
}
