package com.murari.careerpolitics.ui.lists

import org.junit.Assert.assertEquals
import org.junit.Test

class ListFiltersTest {

    @Test
    fun `changes set, replace and remove filters`() {
        val filters = mapOf("tag" to "banking", "type" to "online_form", "page" to "2")

        val changed = withChanges(filters, mapOf("type" to null, "filter" to "following", "tag" to "ssc", "page" to null))

        assertEquals(mapOf("tag" to "ssc", "filter" to "following"), changed)
    }
}
