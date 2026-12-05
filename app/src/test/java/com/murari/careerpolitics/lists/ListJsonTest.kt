package com.murari.careerpolitics.lists

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListJsonTest {

    private val jobsJson = """
        {"version": 1, "signed_in": true, "csrf_token": "tok",
         "filters": {"tag": "banking", "state": "Bihar"},
         "tabs": [
           {"key": "for_you", "label": "For you", "count": 3, "params": {"filter": "following", "type": null}, "selected": false},
           {"key": "all", "label": "All", "count": 12, "params": {"filter": null, "type": null}, "selected": true}
         ],
         "section_title": "Latest", "total_count": 12, "total_text": "12 results",
         "featured": [],
         "closing_soon": [{"path": "/jobs/sbi-clerk", "title": "SBI Clerk", "days_left": 2, "days_text": "2d"},
                          {"path": "https://evil.example/x", "title": "Elsewhere", "days_text": "1d"}],
         "alerts": {"tag": "banking", "kind": "jobs", "on": false, "text": "New jobs in #banking", "button": "Get alerts for #banking"},
         "jobs": [
           {"id": 7, "path": "/jobs/bihar-bank-clerk", "title": "Bihar Bank Clerk", "organization": "Bihar Bank",
            "logo_text": "BB", "status": {"text": "Closes in 3 days", "kind": "closing-soon"}, "new": true, "closed": false,
            "meta": ["1,200 posts", "Graduate", "Last date 8 Dec"], "freshness": null, "tags": ["banking"], "saved": true},
           {"id": 8, "path": "//evil.example/jobs", "title": "Not ours"},
           {"id": 9, "path": "/jobs/no-title", "title": ""}
         ],
         "next_cursor": "2", "empty": null}
    """.trimIndent()

    @Test
    fun `parses the jobs list`() {
        val page = ListJson.jobsPage(jobsJson)

        assertTrue(page.signedIn)
        assertEquals("tok", page.csrfToken)
        assertEquals(mapOf("tag" to "banking", "state" to "Bihar"), page.filters)
        assertEquals("2", page.nextCursor)
        assertEquals(listOf("for_you", "all"), page.tabs.map { it.key })
        assertEquals(mapOf("filter" to "following", "type" to null), page.tabs[0].params)
        assertTrue(page.tabs[1].selected)
        assertEquals("12 results", page.totalText)
        assertEquals("banking", page.alerts?.tag)
        assertFalse(page.alerts!!.on)

        val job = page.jobs.single()
        assertEquals(7L, job.id)
        assertEquals("/jobs/bihar-bank-clerk", job.path)
        assertEquals("Closes in 3 days", job.statusText)
        assertEquals("closing-soon", job.statusKind)
        assertEquals(listOf("1,200 posts", "Graduate", "Last date 8 Dec"), job.meta)
        assertNull(job.freshness)
        assertTrue(job.isNew)
        assertTrue(job.saved)
    }

    @Test
    fun `keeps only the site's own pages`() {
        val page = ListJson.jobsPage(jobsJson)

        assertEquals(listOf("/jobs/sbi-clerk"), page.closingSoon.map { it.path })
        assertEquals(listOf(7L), page.jobs.map { it.id })
    }

    @Test(expected = ListJson.UnsupportedVersion::class)
    fun `refuses a version it doesn't know`() {
        ListJson.jobsPage("""{"version": 2, "jobs": []}""")
    }

    @Test
    fun `parses the mock tests list with running tests and free tests left`() {
        val json = """
            {"version": 1, "signed_in": true, "csrf_token": "tok", "filters": {"tab": "all"},
             "filter_options": {"tags": ["ssc", "upsc"], "difficulties": [{"value": "easy", "label": "Easy"}], "fresh": true},
             "tabs": [{"key": "all", "label": "All", "count": 4, "selected": true},
                      {"key": "for_you", "label": "For you", "count": null, "selected": false}],
             "free_tests": {"left": 1, "text": "1 free test left today", "upgrade_text": "Unlimited with CP++", "upgrade_path": "/subscriptions/new"},
             "resume": [{"path": "/mock_exams/ssc-cgl/attempts/5", "title": "Continue SSC CGL", "logo_text": "SSC",
                         "hint": "3 of 100 answered · the timer is running", "expires_at": "2026-12-05T10:30:00+05:30"}],
             "alerts": null, "hint": null, "section_title": "All", "total_count": 2, "total_text": "2 tests",
             "tests": [
               {"id": 1, "path": "/mock_exams/ssc-cgl", "title": "SSC CGL", "logo_text": "SSC", "meta": ["100 questions", "60 min"],
                "running": {"path": "/mock_exams/ssc-cgl/attempts/5", "text": "In progress", "expires_at": "2026-12-05T05:00:00Z"},
                "best": null, "tag": "ssc", "languages": "English, Hindi", "sets_count": 3, "sets_text": "3 sets · 40 taken", "saved": false},
               {"id": 2, "path": "/mock_exams/upsc", "title": "UPSC", "logo_text": "UPSC", "meta": [], "running": null,
                "best": "Best 14/20", "tag": null, "languages": "English", "sets_text": "1 set", "saved": true}
             ],
             "next_cursor": null, "empty": null}
        """.trimIndent()

        val page = ListJson.mockTestsPage(json)

        assertEquals(listOf("ssc", "upsc"), page.filterOptions.tags)
        assertTrue(page.filterOptions.fresh)
        assertEquals(mapOf("tab" to "all"), page.tabs[0].params)
        assertNull(page.tabs[1].count)
        assertEquals(1, page.freeTests?.left)
        // 10:30 in India is 05:00 UTC
        assertEquals(page.tests[0].running?.expiresAtMillis, page.resume.single().expiresAtMillis)
        assertNull(page.nextCursor)
        assertEquals("Best 14/20", page.tests[1].best)
        assertNull(page.tests[1].tag)
        assertTrue(page.tests[1].saved)
    }

    @Test
    fun `parses the jobs filter options`() {
        val json = """
            {"version": 1, "types": [{"value": "online_form", "label": "Online forms"}],
             "tags": [{"name": "banking", "count": 2}], "states": [{"name": "Bihar", "count": 2}],
             "qualifications": [{"value": "10th", "label": "10th pass"}]}
        """.trimIndent()

        val options = ListJson.jobFilterOptions(json)

        assertEquals(FilterOption("banking", "banking", 2), options.tags.single())
        assertEquals(FilterOption("10th", "10th pass", null), options.qualifications.single())
        assertEquals("Online forms", options.types.single().label)
    }

    @Test
    fun `reads the save toggle's answer`() {
        assertEquals(true, ListJson.saved("""{"saved": true}"""))
        assertEquals(false, ListJson.saved("""{"saved": false}"""))
        assertNull(ListJson.saved("<html>"))
        assertNull(ListJson.saved("{}"))
    }
}
