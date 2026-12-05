package com.murari.careerpolitics.services

import org.junit.Assert.*
import org.junit.Test

class NotificationDataTest {

    @Test
    fun `fromDataPayload returns null for null input`() {
        assertNull(NotificationData.fromDataPayload(null))
    }

    @Test
    fun `fromDataPayload returns null for empty map`() {
        assertNull(NotificationData.fromDataPayload(emptyMap()))
    }

    @Test
    fun `fromDataPayload parses minimal payload`() {
        val data = mapOf(
            "title" to "Test Title",
            "body" to "Test Body"
        )
        val result = NotificationData.fromDataPayload(data)
        assertNotNull(result)
        assertEquals("Test Title", result!!.title)
        assertEquals("Test Body", result.body)
        assertEquals(NotificationCategory.DEFAULT, result.category)
        assertEquals("normal", result.priority)
        assertNull(result.actor)
        assertNull(result.target)
        assertTrue(result.actions.isEmpty())
    }

    @Test
    fun `fromDataPayload parses notification type`() {
        val data = mapOf(
            "notification_type" to "comment",
            "title" to "New Comment",
            "body" to "Someone commented"
        )
        val result = NotificationData.fromDataPayload(data)
        assertNotNull(result)
        assertEquals(NotificationCategory.COMMENT, result!!.category)
    }

    @Test
    fun `fromDataPayload parses actor json`() {
        val actorJson = """{"id":"42","username":"testuser","name":"Test User","avatar_url":"https://example.com/avatar.png"}"""
        val data = mapOf(
            "title" to "t",
            "body" to "b",
            "actor" to actorJson
        )
        val result = NotificationData.fromDataPayload(data)
        assertNotNull(result?.actor)
        assertEquals("42", result!!.actor!!.id)
        assertEquals("testuser", result.actor!!.username)
        assertEquals("Test User", result.actor!!.name)
    }

    @Test
    fun `fromDataPayload handles malformed actor json gracefully`() {
        val data = mapOf(
            "title" to "t",
            "body" to "b",
            "actor" to "not-json"
        )
        val result = NotificationData.fromDataPayload(data)
        assertNotNull(result)
        assertNull(result!!.actor)
    }

    @Test
    fun `fromDataPayload parses url and the time it was sent`() {
        val data = mapOf(
            "title" to "t",
            "body" to "b",
            "url" to "https://careerpolitics.com/post/1",
            "timestamp" to "1764900000"
        )
        val result = NotificationData.fromDataPayload(data)
        assertEquals("https://careerpolitics.com/post/1", result!!.url)
        assertEquals(1_764_900_000_000L, result.sentAt)
    }

    @Test
    fun `a missing or unreadable timestamp leaves the time unknown`() {
        assertNull(NotificationData.fromDataPayload(mapOf("title" to "t", "body" to "b"))!!.sentAt)
        assertNull(NotificationData.fromDataPayload(mapOf("title" to "t", "body" to "b", "timestamp" to "soon"))!!.sentAt)
        assertNull(NotificationData.fromDataPayload(mapOf("title" to "t", "body" to "b", "timestamp" to "-5"))!!.sentAt)
    }

    @Test
    fun `reads an https picture, ignores others`() {
        val base = mapOf("title" to "New post from Ana", "body" to "My SSC journey", "channel" to "new_posts")
        assertEquals("https://example.com/cover.png",
            NotificationData.fromDataPayload(base + ("image_url" to "https://example.com/cover.png"))?.imageUrl)
        assertEquals(null, NotificationData.fromDataPayload(base + ("image_url" to "http://example.com/cover.png"))?.imageUrl)
    }
}
