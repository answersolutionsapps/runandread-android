package com.answersolutions.runandread.data

import com.answersolutions.runandread.data.model.Article
import com.answersolutions.runandread.data.model.ArticleLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleTest {

    @Test
    fun `the link is found inside shared text`() {
        assertEquals(
            "https://x.com/user/status/1?s=46",
            ArticleLink.first("Worth reading: https://x.com/user/status/1?s=46 (via X)")
        )
        assertEquals("https://example.com/a", ArticleLink.first("(see https://example.com/a)."))
        assertEquals(
            "https://en.wikipedia.org/wiki/Mercury_(planet)",
            ArticleLink.first("https://en.wikipedia.org/wiki/Mercury_(planet)")
        )
    }

    @Test
    fun `the scheme is added and http is upgraded`() {
        assertEquals("https://example.com/story", ArticleLink.first(" example.com/story "))
        assertEquals("https://example.com/story", ArticleLink.first("http://example.com/story"))
    }

    @Test
    fun `text without a web link is refused`() {
        listOf("", "word", "just some words", "someone@example.com", "The end. Next one").forEach {
            assertNull(it, ArticleLink.first(it))
        }
    }

    @Test
    fun `the script result is decoded`() {
        val result = """"{\"title\":\"A \\\"quoted\\\" title\",\"author\":\"Jane\",\"paragraphs\":[\"One.\"]}""""
        assertEquals(Article("A \"quoted\" title", "Jane", listOf("One.")), Article.fromScriptResult(result))
        val fallback = """"{\"title\":\"\",\"author\":\"\",\"paragraphs\":[\"One.\"],\"approximate\":true}""""
        assertEquals(true, Article.fromScriptResult(fallback)?.approximate)
        assertNull(Article.fromScriptResult("null"))
        assertNull(Article.fromScriptResult(null))
        assertNull(Article.fromScriptResult("{}"))
    }

    @Test
    fun `the title is spoken once`() {
        assertEquals(
            listOf("Title\nOne.\nTwo."),
            Article("Title", "", listOf("One.", "Two.")).toEBookFile().content
        )
        assertEquals(
            listOf("Title\nOne."),
            Article("Title", "", listOf("Title", "One.")).toEBookFile().content
        )
    }

    @Test
    fun `long articles are split into pages without losing text`() {
        val paragraphs = (1..100).map { "Paragraph $it. " + "word ".repeat(20).trim() }
        val pages = Article("", "", paragraphs).toEBookFile().content

        assertTrue(pages.size > 1)
        assertTrue(pages.all { it.length <= 2100 })
        assertEquals(paragraphs, pages.flatMap { it.split("\n") })
    }

    @Test
    fun `listening time is estimated from the words`() {
        assertEquals(3, Article("", "", listOf("One two.", "Three")).wordCount())
        assertEquals(1, Article("", "", listOf("Three")).listeningMinutes())
        assertEquals(10, Article("", "", listOf("a".repeat(7500))).listeningMinutes())
    }
}
