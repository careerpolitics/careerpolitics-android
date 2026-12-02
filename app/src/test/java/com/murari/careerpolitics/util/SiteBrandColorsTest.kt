package com.murari.careerpolitics.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SiteBrandColorsTest {

    @Test
    fun `parses getComputedStyle colours`() {
        assertEquals(
            SiteBrandColors.Colors(0xFF3B49DF.toInt(), 0xFFFFFFFF.toInt()),
            SiteBrandColors.parse("rgb(59, 73, 223)|rgb(255, 255, 255)")
        )
        assertEquals(0xFF000000.toInt(), SiteBrandColors.parseCssColor("rgba(0, 0, 0, 1)"))
        assertEquals(0xFF0A0B0C.toInt(), SiteBrandColors.parseCssColor("rgb(10 11 12 / 100%)"))
    }

    @Test
    fun `rejects transparent, unknown and unreadable colours`() {
        assertNull(SiteBrandColors.parseCssColor("rgba(0, 0, 0, 0)"))
        assertNull(SiteBrandColors.parseCssColor("rgba(59, 73, 223, 0.5)"))
        assertNull(SiteBrandColors.parseCssColor("color(srgb 1 0 0)"))
        assertNull(SiteBrandColors.parseCssColor("rgb(300, 0, 0)"))
        assertNull(SiteBrandColors.parse("rgb(59, 73, 223)"))
        // Same background and text: the button's styles hadn't applied
        assertNull(SiteBrandColors.parse("rgb(0, 0, 0)|rgb(0, 0, 0)"))
    }
}