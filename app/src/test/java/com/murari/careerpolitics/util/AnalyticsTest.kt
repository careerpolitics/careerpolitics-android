package com.murari.careerpolitics.util

import org.junit.Assert.assertEquals
import org.junit.Test

class AnalyticsTest {

    @Test
    fun `page kinds without slugs or ids`() {
        val cases = mapOf(
            "" to "feed",
            "/" to "feed",
            "/jobs" to "jobs",
            "/jobs/ssc-cgl-2026" to "job",
            "/jobs/new" to "job_form",
            "/jobs/ssc-cgl-2026/edit" to "job_form",
            "/mock_exams" to "mock_exams",
            "/mock_exams/dashboard" to "mock_dashboard",
            "/mock_exams/ssc-cgl-tier-1" to "mock_exam",
            "/mock_exams/ssc-cgl-tier-1/attempts/42" to "mock_test",
            "/mock_exams/ssc-cgl-tier-1/attempts/42/results" to "mock_result",
            "/t/ssc" to "tag",
            "/readinglist" to "reading_list",
            "/notifications" to "notifications",
            "/new" to "editor",
            "/ana/my-post-1a2b/edit" to "editor",
            "/enter" to "sign_in",
            "/code-of-conduct" to "code_of_conduct",
            "/ana" to "profile",
            "/ana/my-post-1a2b" to "article",
        )
        cases.forEach { (path, expected) -> assertEquals(path, expected, Analytics.pageType(path)) }
    }
}
