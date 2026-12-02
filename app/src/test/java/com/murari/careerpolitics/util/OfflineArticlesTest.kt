package com.murari.careerpolitics.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineArticlesTest {

    // Shape of the platform's /search/reactions (Search::ReadingListArticleSerializer)
    private val json = """
        {"result": [
          {"id": 11, "user_id": 3, "reactable": {
            "path": "/the_cp_team/upsc-prelims-strategy-1a2b", "title": "UPSC Prelims Strategy",
            "reading_time": 6, "readable_publish_date_string": "Jul 2",
            "tag_list": ["upsc"], "tags": [{"name": "upsc"}],
            "user": {"name": "The CP Team", "profile_image_90": "https://img.example/a.png", "username": "the_cp_team"}}},
          {"id": 10, "user_id": 3, "reactable": {
            "path": "/squirrel/quiz-3c4d", "title": "", "reading_time": 0,
            "user": {"name": "Squirrel", "username": "squirrel"}}},
          {"id": 9, "user_id": 3, "reactable": {"path": "not-a-path", "title": "Broken"}},
          {"id": 8, "user_id": 3}
        ], "total": 4}
    """.trimIndent()

    @Test
    fun `parses path, title, author and reading time in order`() {
        val articles = OfflineArticles.parseReadingList(json)

        assertEquals(listOf("/the_cp_team/upsc-prelims-strategy-1a2b", "/squirrel/quiz-3c4d"), articles.map { it.path })
        assertEquals("UPSC Prelims Strategy", articles[0].title)
        assertEquals("The CP Team", articles[0].author)
        assertEquals(6, articles[0].readingTimeMinutes)
        assertTrue(articles.none { it.isSaved })
    }

    @Test
    fun `falls back for a missing title and reading time`() {
        val article = OfflineArticles.parseReadingList(json)[1]

        assertEquals("/squirrel/quiz-3c4d", article.title)
        assertEquals(1, article.readingTimeMinutes)
    }

    @Test
    fun `keeps at most the latest 50`() {
        val items = (1..60).joinToString(",") { """{"reactable": {"path": "/a/p$it", "title": "T$it"}}""" }

        val articles = OfflineArticles.parseReadingList("""{"result": [$items]}""")

        assertEquals(OfflineArticles.MAX_ARTICLES, articles.size)
        assertEquals("/a/p1", articles.first().path)
    }

    @Test
    fun `empty or missing result`() {
        assertTrue(OfflineArticles.parseReadingList("""{"result": [], "total": 0}""").isEmpty())
        assertTrue(OfflineArticles.parseReadingList("""{"error": "unauthorized"}""").isEmpty())
    }

    @Test
    fun `parses saved jobs with their PDFs`() {
        val jobs = OfflineArticles.parseSavedJobs(
            """[{"path":"/jobs/ssc-cgl-2026","title":"SSC CGL 2026","organization":"SSC","pdf_urls":["https://ssc.gov.in/n.pdf","http://x/a.pdf"]},{"path":"/elsewhere"}]"""
        )
        org.junit.Assert.assertEquals(1, jobs.size)
        org.junit.Assert.assertEquals("/jobs/ssc-cgl-2026", jobs[0].first.path)
        org.junit.Assert.assertEquals(listOf("https://ssc.gov.in/n.pdf"), jobs[0].second)
    }
}
