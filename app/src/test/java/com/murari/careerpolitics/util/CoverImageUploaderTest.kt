package com.murari.careerpolitics.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoverImageUploaderTest {

    @Test
    fun `parses the editor's ratio string`() {
        assertEquals(1000f / 420f, CoverImageUploader.parseRatio("1000.0 / 420.0")!!, 0.0001f)
        assertEquals(2f, CoverImageUploader.parseRatio("2/1")!!, 0.0001f)
    }

    @Test
    fun `rejects missing or invalid ratios`() {
        assertNull(CoverImageUploader.parseRatio(null))
        assertNull(CoverImageUploader.parseRatio(""))
        assertNull(CoverImageUploader.parseRatio("1000.0"))
        assertNull(CoverImageUploader.parseRatio("1000.0 / 0"))
        assertNull(CoverImageUploader.parseRatio("a / b"))
    }
}