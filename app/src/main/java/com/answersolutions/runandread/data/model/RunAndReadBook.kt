package com.answersolutions.runandread.data.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

sealed class BookPlayerType {
    data object TTS : BookPlayerType()
    data object AUDIO : BookPlayerType()
}

@Serializable
sealed class RunAndReadBook {
    abstract val id: String
    abstract val title: String
    abstract val author: String
    abstract val language: String
    abstract val voiceRate: Float
    abstract val lastPosition: Int
    abstract val updated: Long
    abstract val bookmarks: MutableList<Bookmark>

    abstract fun playerType(): BookPlayerType

    /**
     * Computes progress and total time for the library row and the player.
     * Safe to call again: it returns right away once the state is calculated.
     */
    abstract suspend fun calculate()

    @Serializable
    data class BookUIState(
        val isCompleted: Boolean = false,
        val isCalculating: Boolean = true,
        val progressTime: String = "00:00",
        val totalTime: String = "00:00",
        val totalTimeSeconds: Long = 0
    )

    @Transient
    protected val _state = MutableStateFlow(BookUIState())
    val viewState: StateFlow<BookUIState> get() = _state.asStateFlow()

    companion object {
        fun sampleBooks(): List<RunAndReadBook> = listOf(
            AudioBook(
                id = "0",
                title = "Moby Dick",
                author = "Herman Melville",
                language = "en",
                voiceRate = 1.25f,
                parts = listOf(TextPart(0, "Call me Ishmael.")),
                lastPosition = 0,
                updated = System.currentTimeMillis(),
                audioFilePath = "",
                voice = "",
                model = "",
                bookSource = ""
            ),
            Book(
                id = "1",
                title = "Pride and Prejudice",
                author = "Jane Austen",
                language = "en",
                voiceRate = 1.25f,
                text = listOf(
                    "Chapter I...",
                    "It is a truth universally acknowledged..."
                ),
                lastPosition = 1,
                updated = System.currentTimeMillis()
            )
        )
    }
}

/** Copy of this book with only the playback progress replaced. */
fun RunAndReadBook.withProgress(
    lastPosition: Int,
    bookmarks: List<Bookmark>,
    updated: Long
): RunAndReadBook = when (this) {
    is Book -> copy(
        lastPosition = lastPosition,
        bookmarks = bookmarks.toMutableList(),
        updated = updated
    )

    is AudioBook -> copy(
        lastPosition = lastPosition,
        bookmarks = bookmarks.toMutableList(),
        updated = updated
    )
}

/** Copy of this book with only the playback speed replaced. */
fun RunAndReadBook.withVoiceRate(voiceRate: Float): RunAndReadBook = when (this) {
    is Book -> copy(voiceRate = voiceRate)
    is AudioBook -> copy(voiceRate = voiceRate)
}
