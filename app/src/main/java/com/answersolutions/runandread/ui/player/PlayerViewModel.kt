package com.answersolutions.runandread.ui.player

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.answersolutions.runandread.BookPlayer
import com.answersolutions.runandread.audio.AudioBookPlayer
import com.answersolutions.runandread.data.model.AudioBook
import com.answersolutions.runandread.data.model.Book
import com.answersolutions.runandread.data.model.Bookmark
import com.answersolutions.runandread.data.model.RunAndReadBook
import com.answersolutions.runandread.data.model.settingsSpeed
import com.answersolutions.runandread.data.model.withPlayerSpeed
import com.answersolutions.runandread.data.model.withProgress
import com.answersolutions.runandread.data.repository.LibraryRepository
import com.answersolutions.runandread.data.repository.PlayerStateRepository
import com.answersolutions.runandread.data.repository.VoiceRepository
import com.answersolutions.runandread.domain.usecase.BookmarkUseCase
import com.answersolutions.runandread.domain.usecase.PlayerUseCase
import com.answersolutions.runandread.services.PlayerService
import com.answersolutions.runandread.voice.SpeakingCallBack
import com.answersolutions.runandread.voice.SpeechBookPlayer
import com.answersolutions.runandread.voice.toVoice
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject

object TextTimeRelationsTools {
    fun getCurrentWordIndex(
        elapsedSeconds: Double,
        words: List<String>,
        currentStartTime: Int,
        nextStartTime: Int
    ): Int {
        // Compute duration between parts in seconds
        val durationBetweenParts = (nextStartTime - currentStartTime)

        // Prevent division by zero if words list is empty
        if (words.isEmpty() || durationBetweenParts <= 0) return 0

        // Approximate time per word
        val millisecondsPerWord = durationBetweenParts / words.size

        // Calculate relative time within the current segment
        val relativeTimeInSegment = (elapsedSeconds * 1000.0) - (currentStartTime)

        // Compute word index, ensuring it's within valid bounds
        return relativeTimeInSegment.div(millisecondsPerWord).toInt().coerceIn(0, words.size - 1)
    }

    fun getCurrentBookmarkText(
        elapsedSeconds: Double,
        currentText: String,
        currentStartTime: Int,
        nextStartTime: Int,
        nextText: String?,
    ): String {
        // Calculate duration between text parts in seconds
        val durationBetweenPartsMs = (nextStartTime - currentStartTime)

        // Split text into words, removing empty ones
        val words = currentText.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val nextWords = nextText?.split(Regex("\\s+"))?.filter { it.isNotEmpty() } ?: emptyList()

        // Prevent division by zero if words list is empty
        if (words.isEmpty() || durationBetweenPartsMs <= 0) return ""

        // Approximate time per word
        val millisecondsPerWord = durationBetweenPartsMs / words.size

        // Calculate relative elapsed time within the current segment
        val relativeTimeInSegment = (elapsedSeconds * 1000.0) - currentStartTime

        // Compute the word index, ensuring it's within valid bounds
        val wordIndex =
            relativeTimeInSegment.div(millisecondsPerWord).toInt().coerceIn(0, words.size - 1)

        // Bookmark offsets (Replace with actual values from TextToSpeechPlayer)
        val bookmarkOffset = 5
        val bookmarkTextLength = 30
        val extendedText = words + nextWords
        // Determine start and end indices for bookmark text
        val startIndex = (wordIndex - bookmarkOffset).coerceAtLeast(0)
        val endIndex = (startIndex + bookmarkTextLength).coerceAtMost(extendedText.size)

        // Join words into a substring for bookmark preview
        return extendedText.subList(startIndex, endIndex).joinToString(" ")
    }

    /**
     * The audiobook slider shows listening time, which is media time divided by the playback
     * rate. Converts a slider value (seconds) back to a media position in milliseconds.
     */
    fun sliderValueToPositionMs(sliderSeconds: Float, voiceRate: Float, durationMs: Long): Long {
        val rate = if (voiceRate > 0f) voiceRate else 1f
        val position = (sliderSeconds.toDouble() * rate * 1000.0).toLong().coerceAtLeast(0L)
        return if (durationMs > 0) position.coerceAtMost(durationMs) else position
    }
}

@HiltViewModel
class PlayerViewModel @Inject constructor(
    @ApplicationContext private val application: Context,
    private val repository: VoiceRepository,
    private val libraryRepository: LibraryRepository,
    private val playerUseCase: PlayerUseCase,
    private val bookmarkUseCase: BookmarkUseCase,
    private val playerStateRepository: PlayerStateRepository
) : ViewModel(), SpeakingCallBack {

    override var book: RunAndReadBook? = null
    private var player: BookPlayer? = null
    private var lastSavedAt = 0L

    /**
     * Stores only the playback progress (position, bookmarks) on top of the version on disk,
     * so it can never undo title, voice or speed changes made in the settings screen.
     */
    fun saveBookChanges() {
        val current = book ?: return
        val lastPosition = current.lastPosition
        val updated = current.updated
        // Snapshot on the main thread: the list is mutated by the player.
        val bookmarks = current.bookmarks.toList()
        lastSavedAt = SystemClock.elapsedRealtime()
        viewModelScope.launch {
            try {
                libraryRepository.updateBook(current.id) {
                    it.withProgress(lastPosition, bookmarks, updated)
                }
            } catch (e: IOException) {
                Timber.e(e, "Unable to save the book progress")
            }
        }
    }

    data class PlayerUIState(
        val isLoading: Boolean = true,
        val error: String? = null,
        val totalTime: Double = 0.0,
        val isSpeaking: Boolean = false,
        val progress: Float = 0f,
        val progressTime: String = "00:00",
        val totalTimeString: String = "00:00",
        val bookmarks: List<Bookmark> = emptyList(),
        val sliderRange: ClosedFloatingPointRange<Float> = 0f..0f,
        val speed: Float = 1f,
        /** The speed chosen in settings, which the player can return to. */
        val settingsSpeed: Float = 1f
    )

    data class HighlightingUIState(
        val currentWordIndexInFrame: Int = 0, val currentFrame: List<String> = listOf()
    )


    private val _highlightingState = MutableStateFlow(HighlightingUIState())
    override val highlightingState: StateFlow<HighlightingUIState> get() = _highlightingState.asStateFlow()

    override fun onUpdateHighlightingUI(state: HighlightingUIState) {
        viewModelScope.launch {
            _highlightingState.emit(state)
        }
    }

    private val _state = MutableStateFlow(PlayerUIState())
    override val viewState: StateFlow<PlayerUIState> get() = _state.asStateFlow()
    override fun onUpdateUI(state: PlayerUIState) {
        // Not in a coroutine: it could run after the player has already built its next state
        // on top of the old one, and that would undo this update.
        _state.value = state
    }

    fun setUpBook() {
        viewModelScope.launch {

            _highlightingState.value = HighlightingUIState()
            _state.value = PlayerUIState()

            book = withContext(Dispatchers.IO) {
                libraryRepository.getSelectedBook()
            }
            book?.let { book ->
                player = when (book) {
                    is Book -> {
                        // The voice list loads at app start. Wait for it, otherwise a cold
                        // start straight into the player would not find the saved voice.
                        repository.ensureLoaded()
                        val voice =
                            repository.nameToVoice(book.voiceIdentifier, book.language)
                        SpeechBookPlayer(
                            application,
                            voice = voice?.toVoice(),
                            speakingCallback = this@PlayerViewModel
                        )
                    }

                    is AudioBook -> AudioBookPlayer(
                        application,
                        speakingCallback = this@PlayerViewModel
                    )
                }

                // Set player in use cases
                player?.let { playerInstance ->
                    playerUseCase.setBookPlayer(playerInstance)
                    bookmarkUseCase.setBookPlayer(playerInstance)
                }

                // Update repository state
                playerStateRepository.setCurrentBook(book)

                startPlaybackService()
            } ?: run {
                // The selected book is gone or its file is unreadable.
                _state.value = _state.value.copy(
                    isLoading = false,
                    error = "This book could not be opened."
                )
            }
        }
    }


    fun deleteBookmark(bookmark: Bookmark) {
        viewModelScope.launch {
            bookmarkUseCase.deleteBookmark(bookmark)
        }
    }

    fun playFromBookmark(position: Int) {
        viewModelScope.launch {
            bookmarkUseCase.playFromBookmark(position)
        }
    }

    fun onPause() {
        viewModelScope.launch {
            playerUseCase.pause()
        }
    }

    fun onPlay() {
        viewModelScope.launch {
            playerUseCase.play()
        }
    }


    fun onClose() {
        viewModelScope.launch {
            stopPlaybackService()
            player?.onClose()
        }
    }

    fun saveBookmark() {
        viewModelScope.launch {
            bookmarkUseCase.saveBookmark()
        }
    }

    fun fastForward() {
        viewModelScope.launch {
            playerUseCase.fastForward()
        }
    }

    fun fastRewind() {
        viewModelScope.launch {
            playerUseCase.fastRewind()
        }
    }


    fun onSliderValueChange(value: Float) {
        viewModelScope.launch {
            playerUseCase.seekTo(value.toLong())
        }
    }

    /** The new speed is heard right away and kept for this book. The one in settings stays. */
    fun changeSpeed(speed: Float) {
        val current = book ?: return
        if (_state.value.isLoading || current.voiceRate == speed) return
        book = current.withPlayerSpeed(speed)
        _state.value = _state.value.copy(speed = speed)
        viewModelScope.launch {
            playerUseCase.setSpeed(speed)
            try {
                libraryRepository.updateBook(current.id) { it.withPlayerSpeed(speed) }
            } catch (e: IOException) {
                Timber.e(e, "Unable to save the book speed")
            }
        }
    }

    override fun onCompleted() {
        resetSpeakingState()
        saveBookChanges()
    }

    override fun onStop() {
        resetSpeakingState()
        // Every pause is a save point, whoever caused it (user, call, unplugged headphones).
        saveBookChanges()
    }

    override fun onReady(uiState: PlayerUIState) {
        viewModelScope.launch {
            _state.value = uiState.copy(
                speed = book?.voiceRate ?: 1f,
                settingsSpeed = book?.settingsSpeed ?: 1f
            )
        }
    }

    override fun onStart() {
        viewModelScope.launch {
            _state.value = _state.value.copy(isSpeaking = true)

        }
    }

    override fun onProgressUpdate(
        updatedBook: RunAndReadBook,
        pUIState: PlayerUIState,
        hUIState: HighlightingUIState
    ) {
        viewModelScope.launch {
            book = updatedBook
            // The player builds pUIState from a snapshot it took earlier. Whether we are
            // speaking is decided by onStart/onStop only: a snapshot taken just before
            // onStart landed would switch the button back to "play" while the book plays.
            _state.value = pUIState.copy(isSpeaking = _state.value.isSpeaking)
            _highlightingState.value = hUIState
            if (SystemClock.elapsedRealtime() - lastSavedAt >= SAVE_INTERVAL_MS) {
                saveBookChanges()
            }
            playbackProgressCallBack(
                _state.value.progress.toLong(),
                _state.value.totalTime.toLong(),
                _state.value.isSpeaking
            )
        }

    }

    private fun resetSpeakingState() {
        viewModelScope.launch {
            _state.value = _state.value.copy(isSpeaking = false)
        }
    }

    private fun startPlaybackService() {
        val intent = Intent(application, PlayerService::class.java)
        ContextCompat.startForegroundService(application, intent)
    }

    private fun stopPlaybackService() {
        val intent = Intent(
            application, PlayerService::class.java
        ).setAction(PlayerService.ACTION_SERVICE_STOP)
        application.startService(intent)
    }

    var playbackProgressCallBack: (Long, Long, Boolean) -> Unit = { _, _, _ -> }

    private companion object {
        // A killed process loses at most this much listening progress.
        const val SAVE_INTERVAL_MS = 15_000L
    }

    fun currentTimeElapsed(): Long {
        return playerUseCase.getCurrentTimeElapsed()
    }
}
