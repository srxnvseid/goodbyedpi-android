package io.github.srxnvseid.goodbyedpi

import io.github.srxnvseid.goodbyedpi.update.Announcement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnouncementTest {

    private val json = """{"id":7,"expires_at":2000,"url":"https://example.com/a",
        "title":{"az":"Salam","en":"Hello","ru":""},"text":{"az":"Mətn","en":"Text"}}"""

    @Test
    fun picks_the_phone_language_and_falls_back_to_azerbaijani() {
        assertEquals("Hello", Announcement.parse(json, "en")?.title)
        assertEquals("Salam", Announcement.parse(json, "ru")?.title)
        assertEquals("Mətn", Announcement.parse(json, "ru")?.text)
    }

    @Test
    fun shows_once_and_not_after_it_expires() {
        val a = Announcement.parse(json, "az")!!
        assertTrue(a.shouldShow(0L, 1_999_999L))
        assertFalse(a.shouldShow(7L, 1_999_999L))
        assertFalse(a.shouldShow(8L, 1_999_999L))
        assertFalse(a.shouldShow(0L, 2_000_000L))
    }

    @Test
    fun ignores_withdrawn_broken_and_unsafe_content() {
        assertNull(Announcement.parse("{}", "az"))
        assertNull(Announcement.parse("", "az"))
        assertNull(Announcement.parse("""{"id":1,"title":{"az":" "}}""", "az"))
        assertNull(Announcement.parse(json.replace("https://", "intent://"), "az")?.url)
        assertEquals(100, Announcement.parse("""{"id":1,"title":{"az":"${"x".repeat(500)}"}}""", "az")?.title?.length)
    }
}
