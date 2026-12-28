package com.answersolutions.runandread.data.model

import com.answersolutions.extensions.formatSecondsToHMS
import com.answersolutions.runandread.voice.TtsTokenizer
import com.answersolutions.runandread.voice.languageId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.*

@Serializable
data class Bookmark(
    val position: Int,
    val title: String = ""
)


@Serializable
@SerialName("textbook")
data class Book(
    override val id: String = UUID.randomUUID().toString(),
    override val title: String,
    override val author: String,
    override val language: String = Locale.getDefault().languageId(),
    val voiceIdentifier: String = "",
    override val voiceRate: Float,
    val text: List<String>,
    override val lastPosition: Int,
    @SerialName("created")
    override val updated: Long,
    override val bookmarks: MutableList<Bookmark> = mutableListOf(),
    override val settingsRate: Float? = null
) : RunAndReadBook() {

    override fun playerType(): BookPlayerType = BookPlayerType.TTS

    override suspend fun calculate() {
        if (!_state.value.isCalculating) return
        _state.value = withContext(Dispatchers.Default) {
            // Same tokenizer as SpeechBookPlayer, so lastPosition and the totals use the same units.
            val words = TtsTokenizer.tokenize(text)
            val prefix = TtsTokenizer.prefixCharCounts(words)
            val totalSeconds =
                TtsTokenizer.elapsedSeconds(prefix, words.size, SECONDS_PER_CHARACTER, voiceRate)
            val elapsedSeconds =
                TtsTokenizer.elapsedSeconds(prefix, lastPosition, SECONDS_PER_CHARACTER, voiceRate)
            BookUIState(
                isCompleted = (lastPosition + 5) >= words.size,
                isCalculating = false,
                progressTime = elapsedSeconds.formatSecondsToHMS(),
                totalTime = totalSeconds.formatSecondsToHMS(),
                totalTimeSeconds = words.size.toLong() //for text book we measure in words
            )
        }
    }

    companion object {
        const val SECONDS_PER_CHARACTER = 0.080
    }
}

