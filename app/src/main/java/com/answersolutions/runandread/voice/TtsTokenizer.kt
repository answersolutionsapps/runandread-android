package com.answersolutions.runandread.voice

private val ALLOWED_PUNCTUATION = setOf('.', ',', '?', '!', '\'', '"', '-')
private val WHITESPACE = "\\s+".toRegex()

fun String.cleanedForTTS(): String {
    return this.replace(",,", ",").replace("..", ".").filter { char ->
        char.isLetterOrDigit() || char.isWhitespace() || char in ALLOWED_PUNCTUATION
    }
}

/**
 * A chunk of words sent to the TTS engine as one utterance.
 * [startIndex] is the index of the first word in the whole book.
 */
class TtsFrame(val startIndex: Int, val words: List<String>) {
    val text: String = words.joinToString(" ")

    /** Index right after the last word of this frame, in whole book coordinates. */
    val endIndex: Int get() = startIndex + words.size

    private val offsets: IntArray = IntArray(words.size).also { result ->
        var offset = 0
        words.forEachIndexed { i, word ->
            result[i] = offset
            offset += word.length + 1
        }
    }

    /**
     * Maps a character offset reported by UtteranceProgressListener.onRangeStart
     * to the index of the word in this frame that contains it.
     */
    fun wordIndexAt(charOffset: Int): Int {
        if (words.isEmpty()) return 0
        var low = 0
        var high = offsets.size - 1
        while (low < high) {
            val mid = (low + high + 1) ushr 1
            if (offsets[mid] <= charOffset) low = mid else high = mid - 1
        }
        return low
    }
}

/**
 * The single place that decides what a "word" is.
 * The player, the progress slider and the library totals must all agree on it.
 */
object TtsTokenizer {
    fun tokenize(text: List<String>): List<String> {
        return text.flatMap { it.cleanedForTTS().split(WHITESPACE) }.filter { it.isNotEmpty() }
    }

    fun frame(words: List<String>, startIndex: Int, frameSize: Int): TtsFrame {
        val from = startIndex.coerceIn(0, words.size)
        val to = (from + frameSize).coerceAtMost(words.size)
        return TtsFrame(from, words.subList(from, to))
    }

    /**
     * result[i] is the length of the first i words joined with single spaces,
     * so the elapsed time of any position is an O(1) lookup.
     */
    fun prefixCharCounts(words: List<String>): IntArray {
        val result = IntArray(words.size + 1)
        for (i in words.indices) {
            result[i + 1] = result[i] + words[i].length + if (i > 0) 1 else 0
        }
        return result
    }

    fun elapsedSeconds(
        prefixCharCounts: IntArray,
        wordIndex: Int,
        secondsPerCharacter: Double,
        rate: Float
    ): Double {
        if (prefixCharCounts.isEmpty() || rate <= 0f) return 0.0
        val index = wordIndex.coerceIn(0, prefixCharCounts.size - 1)
        return (prefixCharCounts[index] * secondsPerCharacter) / rate
    }
}
