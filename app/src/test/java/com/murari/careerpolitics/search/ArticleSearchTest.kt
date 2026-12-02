package com.murari.careerpolitics.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleSearchTest {

    @Test
    fun `parses feed_content results`() {
        val json = """
            {"result": [
              {"title": "Career moves", "path": "/ana/career-moves-1a2b", "reading_time": 4,
               "cached_tag_list": "career, jobs", "user": {"name": "Ana", "username": "ana"}},
              {"title": "Interview tips", "path": "/bo/tips", "reading_time": 0, "tag_list": ["interview"]}
            ]}
        """.trimIndent()

        val results = ArticleSearch.parse(json)

        assertEquals(2, results.size)
        assertEquals("Career moves", results[0].title)
        assertEquals("https://careerpolitics.com/ana/career-moves-1a2b", results[0].url)
        assertEquals("Ana", results[0].author)
        assertEquals(4, results[0].readingTimeMinutes)
        assertEquals(listOf("career", "jobs"), results[0].tags)
        assertNull(results[1].readingTimeMinutes)
        assertEquals(listOf("interview"), results[1].tags)
    }

    @Test
    fun `skips items without title or path, and handles an empty result`() {
        val json = """{"result": [{"title": "No path"}, {"path": "/x/no-title"}, {"title": "Abs", "path": "https://evil.example/x"}]}"""
        assertTrue(ArticleSearch.parse(json).isEmpty())
        assertTrue(ArticleSearch.parse("""{"result": []}""").isEmpty())
    }

    @Test
    fun `web results url encodes the query`() {
        assertEquals("https://careerpolitics.com/search?q=remote%20jobs%20%26%20pay", ArticleSearch.webResultsUrl("remote jobs & pay"))
    }

    @Test
    fun `parses job results`() {
        val json = """{"result": [
            {"class_name": "JobPost", "title": "SSC CGL 2026", "path": "/jobs/ssc-cgl-2026", "organization_name": "Staff Selection Commission"},
            {"class_name": "JobPost", "title": "Broken", "path": "/the_cp_team/not-a-job"}
        ]}"""

        val results = ArticleSearch.parseJobs(json)

        assertEquals(1, results.size)
        assertEquals("SSC CGL 2026", results[0].title)
        assertEquals("Staff Selection Commission", results[0].author)
        assertTrue(results[0].isJob)
        assertTrue(results[0].url.endsWith("/jobs/ssc-cgl-2026"))
    }

    @Test
    fun parsesMockTestsAndJobStatus() {
        val tests = ArticleSearch.parseMockTests(
            """{"result":[{"title":"SSC CGL Tier 1","path":"/mock_exams/ssc-cgl-tier-1","total_questions":100,"duration_minutes":60,"tag_name":"ssc"}]}"""
        )
        assertEquals(ArticleResult.Kind.MOCK_TEST, tests.single().kind)
        assertEquals("100 questions · 60 min", tests.single().author)

        val jobs = ArticleSearch.parseJobs(
            """{"result":[{"title":"SSC CGL 2026","path":"/jobs/ssc-cgl-2026","organization_name":"SSC","status_text":"Closes in 4 days"}]}"""
        )
        assertEquals("Closes in 4 days", jobs.single().status)
    }
}
