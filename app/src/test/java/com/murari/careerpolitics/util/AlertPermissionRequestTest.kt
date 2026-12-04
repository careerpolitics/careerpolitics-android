package com.murari.careerpolitics.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlertPermissionRequestTest {

    @Test
    fun `reads the kind of alerts and the tag`() {
        assertEquals(
            AlertPermissionRequest(AlertPermissionRequest.Kind.JOBS, "bpsc"),
            AlertPermissionRequest.parse("""{"kind":"jobs","tag":"bpsc"}""")
        )
        assertEquals(
            AlertPermissionRequest(AlertPermissionRequest.Kind.MOCK_TESTS, "civil_services"),
            AlertPermissionRequest.parse("""{"kind":"mock_tests","tag":"civil_services"}""")
        )
    }

    @Test
    fun `drops a tag that isn't a plain tag name`() {
        assertNull(AlertPermissionRequest.parse("""{"kind":"jobs","tag":"<b>x</b>"}""")?.tag)
        assertNull(AlertPermissionRequest.parse("""{"kind":"jobs"}""")?.tag)
    }

    @Test
    fun `ignores unknown kinds and anything that isn't JSON`() {
        assertNull(AlertPermissionRequest.parse("""{"kind":"everything","tag":"bpsc"}"""))
        assertNull(AlertPermissionRequest.parse("not json"))
    }
}
