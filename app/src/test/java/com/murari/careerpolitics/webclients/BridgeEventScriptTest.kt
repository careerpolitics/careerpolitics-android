package com.murari.careerpolitics.webclients

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeEventScriptTest {

    private fun detail(script: String): String =
        script.substringAfter("detail:'").substringBeforeLast("'});")

    @Test
    fun `page data can't break out of the JavaScript string`() {
        val script = CustomWebViewClient.bridgeEventScript(
            "upload",
            mapOf("text" to "it's a \\ test\n</script>\u2028'); alert(1); ('")
        )
        val inner = detail(script)

        // Every quote inside is escaped, so the string only ends where the script ends it
        assertFalse(Regex("(?<!\\\\)'").containsMatchIn(inner))
        assertFalse(inner.contains("\n"))
        assertFalse(inner.contains("\u2028"))
        assertTrue(script.startsWith("(function(){var e=new CustomEvent('ForemMobile',{detail:'"))
    }

    @Test
    fun `adds the namespace`() {
        assertTrue(detail(CustomWebViewClient.bridgeEventScript("podcast", mapOf("action" to "play"))).contains("\"namespace\":\"podcast\""))
    }
}
