package com.answersolutions.runandread.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsTokenizerTest {

    @Test
    fun `tokenize drops tokens that have nothing to pronounce`() {
        val words = TtsTokenizer.tokenize(listOf("— Hello,  world! ", "", "§ * second\nline"))

        assertEquals(listOf("Hello,", "world!", "second", "line"), words)
    }

    @Test
    fun `frames cover every word including the last one`() {
        val words = (0 until 125).map { "w$it" }
        val spoken = mutableListOf<String>()

        var index = 0
        while (index < words.size) {
            val frame = TtsTokenizer.frame(words, index, 60)
            assertEquals(index, frame.startIndex)
            spoken += frame.words
            index = frame.endIndex
        }

        assertEquals(words, spoken)
    }

    @Test
    fun `a one word book produces one frame with that word`() {
        val frame = TtsTokenizer.frame(listOf("Hi"), 0, 60)

        assertEquals(listOf("Hi"), frame.words)
        assertEquals(1, frame.endIndex)
    }

    @Test
    fun `frame past the end is empty`() {
        val frame = TtsTokenizer.frame(listOf("a", "b"), 5, 60)

        assertTrue(frame.words.isEmpty())
        assertEquals(2, frame.startIndex)
    }

    @Test
    fun `character offsets map to the word that contains them`() {
        val frame = TtsFrame(startIndex = 100, words = listOf("It", "is", "a", "truth"))
        assertEquals("It is a truth", frame.text)

        // Start of every word.
        assertEquals(0, frame.wordIndexAt(0))
        assertEquals(1, frame.wordIndexAt(3))
        assertEquals(2, frame.wordIndexAt(6))
        assertEquals(3, frame.wordIndexAt(8))
        // Inside a word, and on the space after it.
        assertEquals(3, frame.wordIndexAt(10))
        assertEquals(1, frame.wordIndexAt(5))
    }

    @Test
    fun `offsets outside the frame are clamped`() {
        val frame = TtsFrame(startIndex = 0, words = listOf("one", "two"))

        assertEquals(0, frame.wordIndexAt(-4))
        assertEquals(1, frame.wordIndexAt(999))
        assertEquals(0, TtsFrame(0, emptyList()).wordIndexAt(3))
    }

    @Test
    fun `engine ranges that split a word differently still land on our word`() {
        // An engine may report "don" and "t" as two ranges for the single token "don't".
        val frame = TtsFrame(startIndex = 0, words = listOf("I", "don't", "know"))

        val reported = listOf(0, 2, 6, 8).map { frame.wordIndexAt(it) }

        assertEquals(listOf(0, 1, 1, 2), reported)
    }

    @Test
    fun `prefix counts equal the length of the joined prefix`() {
        val words = listOf("Call", "me", "Ishmael.")
        val prefix = TtsTokenizer.prefixCharCounts(words)

        for (i in 0..words.size) {
            assertEquals(words.take(i).joinToString(" ").length, prefix[i])
        }
    }

    @Test
    fun `elapsed time scales with the rate and clamps the index`() {
        val prefix = TtsTokenizer.prefixCharCounts(listOf("abcd", "efgh"))

        assertEquals(0.0, TtsTokenizer.elapsedSeconds(prefix, 0, 0.5, 1f), 1e-9)
        assertEquals(2.0, TtsTokenizer.elapsedSeconds(prefix, 1, 0.5, 1f), 1e-9)
        assertEquals(4.5, TtsTokenizer.elapsedSeconds(prefix, 2, 0.5, 1f), 1e-9)
        assertEquals(2.25, TtsTokenizer.elapsedSeconds(prefix, 2, 0.5, 2f), 1e-9)
        assertEquals(4.5, TtsTokenizer.elapsedSeconds(prefix, 50, 0.5, 1f), 1e-9)
    }
}
