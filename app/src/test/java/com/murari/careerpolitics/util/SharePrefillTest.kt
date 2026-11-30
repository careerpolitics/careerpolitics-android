package com.murari.careerpolitics.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharePrefillTest {

    @Test
    fun `builds front matter with title and draft flag`() {
        val prefill = SharePrefill.build("Great read", "Check this: https://example.com/a")
        assertEquals(
            "---\ntitle: Great read\npublished: false\n---\n\nCheck this: https://example.com/a",
            prefill
        )
    }

    @Test
    fun `title uses only the first subject line and can't break the front matter`() {
        val prefill = SharePrefill.build("Line one --- x\nline two", "body")
        assertTrue(prefill.startsWith("---\ntitle: Line one — x\npublished: false\n---\n\n"))
    }

    @Test
    fun `no subject means no title line`() {
        assertEquals("---\npublished: false\n---\n\nbody", SharePrefill.build(null, "  body  "))
    }

    @Test
    fun `new post url encodes the prefill`() {
        val url = SharePrefill.newPostUrl(null, "a & b")
        assertTrue(url.startsWith("https://careerpolitics.com/new?prefill="))
        assertTrue(url.contains("a%20%26%20b"))
    }
}