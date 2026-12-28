package com.answersolutions.runandread.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.text.BreakIterator
import kotlin.math.roundToInt

/** The readable part of a web page, as ArticleExtractor.js returns it. */
@Serializable
data class Article(
    val title: String,
    val author: String,
    val paragraphs: List<String>,
    /** Found by a fallback: menus or comments may be mixed in. */
    val approximate: Boolean = false
) {
    val isEmpty: Boolean get() = paragraphs.isEmpty()

    fun wordCount(): Int = paragraphs.sumOf { paragraph ->
        // Unlike splitting by spaces, this also counts Chinese and Japanese words.
        val words = BreakIterator.getWordInstance().apply { setText(paragraph) }
        var count = 0
        var start = words.first()
        var end = words.next()
        while (end != BreakIterator.DONE) {
            if ((start until end).any { paragraph[it].isLetterOrDigit() }) count++
            start = end
            end = words.next()
        }
        count
    }

    /** Estimated the same way as the length of a book in the library, so both agree. */
    fun listeningMinutes(): Int {
        val characters = paragraphs.sumOf { it.length + 1 }
        return (characters * Book.SECONDS_PER_CHARACTER / 60).roundToInt().coerceAtLeast(1)
    }

    fun toEBookFile(): EBookFile {
        // The title is spoken first, unless the text already opens with it.
        val spoken = if (title.isEmpty() || paragraphs.firstOrNull() == title) paragraphs
        else listOf(title) + paragraphs
        return EBookFile(
            title = title,
            author = author,
            content = pages(spoken),
            audioPath = "",
            text = emptyList(),
            language = "",
            rate = 1.0f,
            voice = "",
            model = "",
            bookSource = ""
        )
    }

    companion object {
        private const val PAGE_LENGTH = 2000

        /**
         * WebView hands back the script result as JSON. The script itself returns a JSON
         * string, so it arrives encoded twice. Null when the script failed.
         */
        fun fromScriptResult(result: String?): Article? {
            if (result == null || result == "null") return null
            return try {
                Json.decodeFromString<Article>(Json.decodeFromString<String>(result))
            } catch (_: SerializationException) {
                null
            }
        }

        /** Whole paragraphs, about [PAGE_LENGTH] characters on a page. */
        private fun pages(paragraphs: List<String>): List<String> {
            val pages = mutableListOf<String>()
            val current = StringBuilder()
            for (paragraph in paragraphs) {
                if (current.isNotEmpty() && current.length + paragraph.length > PAGE_LENGTH) {
                    pages += current.toString()
                    current.clear()
                }
                if (current.isNotEmpty()) current.append('\n')
                current.append(paragraph)
            }
            if (current.isNotEmpty()) pages += current.toString()
            return pages
        }
    }
}

object ArticleLink {
    private val webLink = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)
    private val bareLink = Regex("""^[\p{L}\p{N}-]+(\.[\p{L}\p{N}-]+)*\.\p{L}{2,}([/?#]\S*)?$""")

    /**
     * The first web link in a text. Apps often share a link together with a title or a
     * comment, and people type "example.com" without the scheme.
     */
    fun first(text: String): String? {
        val trimmed = text.trim()
        val link = webLink.find(trimmed)?.value?.let(::withoutTrailingPunctuation)
        return when {
            // The system blocks plain http pages.
            link != null -> "https://" + link.substringAfter("://")
            bareLink.matches(trimmed) -> "https://$trimmed"
            else -> null
        }
    }

    /** Drops the punctuation around a link, but keeps "https://.../Mercury_(planet)" whole. */
    private fun withoutTrailingPunctuation(link: String): String {
        val trimmed = link.trimEnd('.', ',', ';', ':', '!', '\'')
        val hasExtraBracket = trimmed.endsWith(')') && trimmed.count { it == ')' } > trimmed.count { it == '(' }
        return when {
            hasExtraBracket -> withoutTrailingPunctuation(trimmed.dropLast(1))
            else -> trimmed
        }
    }
}
