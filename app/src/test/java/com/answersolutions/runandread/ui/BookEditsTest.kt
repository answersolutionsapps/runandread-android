package com.answersolutions.runandread.ui

import java.util.Locale
import com.answersolutions.runandread.ui.settings.components.SPEECH_SPEEDS
import com.answersolutions.runandread.ui.player.components.speedAfter
import com.answersolutions.runandread.ui.player.components.speedLabel
import com.answersolutions.runandread.data.model.withPlayerSpeed
import com.answersolutions.runandread.data.model.AudioBook
import com.answersolutions.runandread.data.model.Book
import com.answersolutions.runandread.data.model.Bookmark
import com.answersolutions.runandread.data.model.TextPart
import com.answersolutions.runandread.data.model.withProgress
import com.answersolutions.runandread.ui.player.TextTimeRelationsTools.sliderValueToPositionMs
import com.answersolutions.runandread.ui.settings.applyBookEdits
import com.answersolutions.runandread.ui.settings.skipPages
import org.junit.Assert.assertEquals
import org.junit.Test

class BookEditsTest {

    private val pages = listOf("one two", "three four five", "six")

    private fun book(
        lastPosition: Int = 0,
        bookmarks: List<Bookmark> = emptyList()
    ) = Book(
        id = "book",
        title = "Old title",
        author = "Old author",
        language = "en_US",
        voiceIdentifier = "old-voice",
        voiceRate = 1f,
        text = pages,
        lastPosition = lastPosition,
        updated = 1L,
        bookmarks = bookmarks.toMutableList()
    )

    private fun edit(current: Book, skippedPages: Int = 0) = applyBookEdits(
        current,
        title = "New title",
        author = "New author",
        language = "en_GB",
        voiceIdentifier = "new-voice",
        voiceRate = 1.5f,
        skippedPages = skippedPages
    ) as Book

    @Test
    fun `skipping no pages keeps the whole text including the last page`() {
        assertEquals(pages, pages.skipPages(0))
    }

    @Test
    fun `skipping pages removes them from the start only`() {
        assertEquals(listOf("three four five", "six"), pages.skipPages(1))
        assertEquals(listOf("six"), pages.skipPages(2))
    }

    @Test
    fun `skipping more pages than exist keeps the last page`() {
        assertEquals(listOf("six"), pages.skipPages(10))
        assertEquals(pages, pages.skipPages(-3))
        assertEquals(listOf("only"), listOf("only").skipPages(0))
        assertEquals(emptyList<String>(), emptyList<String>().skipPages(0))
    }

    @Test
    fun `saving repeatedly never shortens the book`() {
        var current = book()
        repeat(3) { current = edit(current) }

        assertEquals(pages, current.text)
    }

    @Test
    fun `edits are applied and progress on disk is kept`() {
        val bookmarks = listOf(Bookmark(4, "00:01 | five"))
        val edited = edit(book(lastPosition = 5, bookmarks = bookmarks))

        assertEquals("New title", edited.title)
        assertEquals("New author", edited.author)
        assertEquals("en_GB", edited.language)
        assertEquals("new-voice", edited.voiceIdentifier)
        assertEquals(1.5f, edited.voiceRate)
        assertEquals(5, edited.lastPosition)
        assertEquals(bookmarks, edited.bookmarks)
        assertEquals("book", edited.id)
    }

    @Test
    fun `skipping pages shifts the position and the bookmarks by the removed words`() {
        // Page one has 2 words. Position 4 is "five", which becomes word 2 of the new text.
        val current = book(
            lastPosition = 4,
            bookmarks = listOf(Bookmark(1, "in skipped page"), Bookmark(5, "six"))
        )

        val edited = edit(current, skippedPages = 1)

        assertEquals(listOf("three four five", "six"), edited.text)
        assertEquals(2, edited.lastPosition)
        assertEquals(listOf(Bookmark(3, "six")), edited.bookmarks)
    }

    @Test
    fun `position inside a skipped page moves to the start`() {
        val edited = edit(book(lastPosition = 1), skippedPages = 2)

        assertEquals(0, edited.lastPosition)
    }

    @Test
    fun `audiobook edits keep position bookmarks and audio`() {
        val current = AudioBook(
            id = "audio",
            title = "Old",
            author = "Old",
            language = "en_US",
            voiceRate = 1f,
            lastPosition = 120,
            updated = 1L,
            bookmarks = mutableListOf(Bookmark(60, "one minute")),
            parts = listOf(TextPart(0, "Call me Ishmael.")),
            audioFilePath = "/audio.mp3",
            voice = "voice",
            model = "model",
            bookSource = "source"
        )

        val edited = applyBookEdits(current, "New", "Author", "ru_RU", "ignored", 1.25f, 3) as AudioBook

        assertEquals("New", edited.title)
        assertEquals("Author", edited.author)
        assertEquals(1.25f, edited.voiceRate)
        assertEquals("en_US", edited.language)
        assertEquals(120, edited.lastPosition)
        assertEquals(listOf(Bookmark(60, "one minute")), edited.bookmarks)
        assertEquals("/audio.mp3", edited.audioFilePath)
    }

    @Test
    fun `the player speed does not replace the one in settings`() {
        val saved = book(lastPosition = 7)

        val faster = saved.withPlayerSpeed(1.1f).withPlayerSpeed(2f) as Book
        assertEquals(saved.copy(voiceRate = 2f, settingsRate = 1f), faster)

        // Only the title was edited in settings: the player keeps its speed.
        val renamed = applyBookEdits(faster, "New", "Author", "en_US", "voice", 1f, 0)
        assertEquals(2f, renamed.voiceRate)
        assertEquals(1f, renamed.settingsRate)

        // Another speed chosen in settings is used right away.
        val edited = applyBookEdits(faster, "New", "Author", "en_US", "voice", 1.5f, 0)
        assertEquals(1.5f, edited.voiceRate)
        assertEquals(1.5f, edited.settingsRate)
    }

    @Test
    fun `tapping goes through every speed and starts over`() {
        val visited = generateSequence(speedAfter(1f)) { speedAfter(it) }
            .take(SPEECH_SPEEDS.size).toList()

        assertEquals(listOf(1.1f, 1.25f, 1.5f, 2f, 0.25f, 0.5f, 0.75f, 0.9f, 1f), visited)
        // A speed that is not on the list, from an imported audiobook.
        assertEquals(1.5f, speedAfter(1.3f))
    }

    @Test
    fun `speed labels drop useless zeros`() {
        assertEquals(
            listOf("0.25×", "0.5×", "0.75×", "0.9×", "1×", "1.1×", "1.25×", "1.5×", "2×"),
            SPEECH_SPEEDS.map { speedLabel(it, Locale.US) }
        )
    }

    @Test
    fun `withProgress replaces only the progress`() {
        val saved = book(lastPosition = 0).copy(title = "Edited in settings")

        val updated = saved.withProgress(42, listOf(Bookmark(7, "seven")), 99L) as Book

        assertEquals("Edited in settings", updated.title)
        assertEquals(pages, updated.text)
        assertEquals(42, updated.lastPosition)
        assertEquals(listOf(Bookmark(7, "seven")), updated.bookmarks)
        assertEquals(99L, updated.updated)
    }

    @Test
    fun `audiobook slider value is listening time and maps back to media time`() {
        // 100 s of media at 1.25x is shown as 80 s on the slider.
        assertEquals(100_000L, sliderValueToPositionMs(80f, 1.25f, 100_000L))
        assertEquals(50_000L, sliderValueToPositionMs(40f, 1.25f, 100_000L))
        assertEquals(30_000L, sliderValueToPositionMs(30f, 1f, 100_000L))
    }

    @Test
    fun `audiobook seek position is clamped to the track`() {
        assertEquals(100_000L, sliderValueToPositionMs(500f, 1.25f, 100_000L))
        assertEquals(0L, sliderValueToPositionMs(-5f, 1.25f, 100_000L))
        // Duration is unknown (negative) until the player is prepared.
        assertEquals(12_500L, sliderValueToPositionMs(10f, 1.25f, -1L))
        // A broken rate must not seek everything to zero.
        assertEquals(10_000L, sliderValueToPositionMs(10f, 0f, 100_000L))
    }
}
