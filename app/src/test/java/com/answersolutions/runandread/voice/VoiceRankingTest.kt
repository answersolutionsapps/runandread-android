package com.answersolutions.runandread.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceRankingTest {

    private fun voice(
        name: String,
        language: String = "en_US",
        quality: Int = 400,
        latency: Int = 300,
        network: Boolean = false,
        features: Set<String>? = null
    ) = RunAndReadVoice(
        name = name,
        language = language,
        quality = quality,
        latency = latency,
        requiresNetworkConnection = network,
        features = features
    )

    @Test
    fun `offline first then quality then latency then name`() {
        val voices = setOf(
            voice("network-very-high", quality = 500, network = true),
            voice("local-normal", quality = 300),
            voice("local-high-slow", quality = 400, latency = 400),
            voice("local-high-fast-b", quality = 400, latency = 200),
            voice("local-high-fast-a", quality = 400, latency = 200),
            voice("german", language = "de_DE", quality = 500)
        )

        val sorted = voices.sortedForLanguage("en_US").map { it.name }

        assertEquals(
            listOf(
                "local-high-fast-a",
                "local-high-fast-b",
                "local-high-slow",
                "local-normal",
                "network-very-high"
            ),
            sorted
        )
    }

    @Test
    fun `bestVoiceFor prefers the exact locale`() {
        val voices = listOf(
            voice("gb-very-high", language = "en_GB", quality = 500),
            voice("us-normal", language = "en_US", quality = 300)
        )

        assertEquals("us-normal", voices.bestVoiceFor("en_US")?.name)
    }

    @Test
    fun `bestVoiceFor falls back to the same language in another country`() {
        val voices = listOf(
            voice("gb-normal", language = "en_GB", quality = 300),
            voice("au-high", language = "en_AU", quality = 400),
            voice("fr-very-high", language = "fr_FR", quality = 500)
        )

        assertEquals("au-high", voices.bestVoiceFor("en_US")?.name)
    }

    @Test
    fun `bestVoiceFor returns null when the language has no voice`() {
        val voices = listOf(voice("fr", language = "fr_FR"))

        assertNull(voices.bestVoiceFor("ru_RU"))
        assertNull(emptyList<RunAndReadVoice>().bestVoiceFor("en_US"))
    }

    @Test
    fun `resolveVoice keeps the saved voice when it exists for the locale`() {
        val voices = listOf(
            voice("saved", quality = 200),
            voice("better", quality = 500)
        )

        assertEquals("saved", voices.resolveVoice("saved", "en_US")?.name)
    }

    @Test
    fun `resolveVoice picks the best voice when the saved one is gone or of another language`() {
        val voices = listOf(
            voice("en-low", quality = 200),
            voice("en-high", quality = 400),
            voice("ru-voice", language = "ru_RU")
        )

        assertEquals("en-high", voices.resolveVoice("en-US-language", "en_US")?.name)
        // The name exists, but for another language: it must not be used for an English book.
        assertEquals("en-high", voices.resolveVoice("ru-voice", "en_US")?.name)
        assertEquals("en-high", voices.resolveVoice("", "en_US")?.name)
    }

    @Test
    fun `voices that still need a download are not installed`() {
        assertTrue(voice("plain").isInstalled())
        assertTrue(voice("with-features", features = setOf("networkTimeoutMs")).isInstalled())
        assertFalse(voice("pending", features = setOf("notInstalled")).isInstalled())
    }

    @Test
    fun `labels describe quality and network need`() {
        assertEquals("Very high quality", voice("a", quality = 500).qualityLabel())
        assertEquals("High quality", voice("a", quality = 400).qualityLabel())
        assertEquals("Normal quality", voice("a", quality = 300).qualityLabel())
        assertEquals("Low quality", voice("a", quality = 200).qualityLabel())
        assertEquals("Very low quality", voice("a", quality = 100).qualityLabel())
        assertEquals("Offline", voice("a").networkLabel())
        assertEquals("Needs internet", voice("a", network = true).networkLabel())
    }
}
