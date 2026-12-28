package com.answersolutions.runandread.voice

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.answersolutions.extensions.formatSecondsToHMS
import com.answersolutions.runandread.BookPlayer
import com.answersolutions.runandread.audio.PlaybackFocusController
import com.answersolutions.runandread.data.model.Book
import com.answersolutions.runandread.data.model.Book.Companion.SECONDS_PER_CHARACTER
import com.answersolutions.runandread.data.model.Bookmark
import com.answersolutions.runandread.data.model.RunAndReadBook
import com.answersolutions.runandread.ui.player.PlayerViewModel.HighlightingUIState
import com.answersolutions.runandread.ui.player.PlayerViewModel.PlayerUIState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.math.max
import kotlin.math.min

interface SpeakingCallBack {
    fun onReady(uiState: PlayerUIState)
    fun onStart()
    fun onProgressUpdate(
        updatedBook: RunAndReadBook,
        pUIState: PlayerUIState,
        hUIState: HighlightingUIState
    )
    fun onStop()
    fun onCompleted()

    val viewState: StateFlow<PlayerUIState>
    fun onUpdateUI(state: PlayerUIState)
    val highlightingState: StateFlow<HighlightingUIState>
    fun onUpdateHighlightingUI(state: HighlightingUIState)

    val book: RunAndReadBook?
}

/**
 * Reads a text book with the on-device TTS engine, one frame of [FRAME_SIZE] words at a time.
 *
 * All state is touched on the main thread only: engine callbacks arrive on a binder thread and
 * are posted to the main looper, tagged with the utterance id so that callbacks of an utterance
 * that was already replaced (pause, seek) are dropped.
 *
 * [voice] is null when the engine has no voice for the book's language. The engine then picks
 * its own voice for the locale.
 */
class SpeechBookPlayer(
    private val context: Context,
    private val voice: Voice?,
    private val speakingCallback: SpeakingCallBack
) : BookPlayer {
    companion object {
        const val FRAME_SIZE = 60
        const val SEEK_STEP_TEXT = 60
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var textToSpeech: TextToSpeech? = null

    private var words = listOf<String>()
    private var prefixCharCounts = IntArray(1)
    private var selectedSpeechRate: Float = 1f

    /** Index of the word being spoken, or of the next word to speak when paused. */
    private var currentWordIndex = 0
    private var isPlaying = false
    private var isReady = false

    private var currentFrame: TtsFrame? = null
    private var currentUtteranceId: String? = null
    private var utteranceCounter = 0

    private val focusController = PlaybackFocusController(
        context,
        onPause = { pauseForInterruption() },
        onResume = { if (!isPlaying) onPlay(source = 6) }
    )

    init {
        initializeTTS()
    }

    private fun initializeTTS() {
        val book = speakingCallback.book ?: return
        if (book !is Book) {
            Timber.e("Invalid book type")
            return
        }
        textToSpeech = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                scope.launch { onEngineReady(book) }
            } else {
                Timber.e("TTS Initialization failed with status: $status")
                reportError("Text-to-Speech is not available. Please check that a speech engine is installed and enabled in the phone settings.")
            }
        }
    }

    private suspend fun onEngineReady(book: Book) {
        val player = textToSpeech ?: return

        val tokens = withContext(Dispatchers.Default) { TtsTokenizer.tokenize(book.text) }
        val prefix = withContext(Dispatchers.Default) { TtsTokenizer.prefixCharCounts(tokens) }
        if (tokens.isEmpty()) {
            reportError("This book has no readable text.")
            return
        }
        words = tokens
        prefixCharCounts = prefix
        selectedSpeechRate = book.voiceRate
        currentWordIndex = book.lastPosition.coerceIn(0, words.size)

        player.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        player.language = book.language.toLocale()
        voice?.let { player.voice = it }
        player.setSpeechRate(book.voiceRate)
        player.setOnUtteranceProgressListener(ttsListener)

        speakingCallback.onUpdateHighlightingUI(
            speakingCallback.highlightingState.value.copy(currentWordIndexInFrame = 0)
        )
        book.calculate()
        isReady = true
        speakingCallback.onReady(
            uiState = PlayerUIState(
                isLoading = false,
                progress = currentWordIndex.toFloat(),
                totalTimeString = book.viewState.value.totalTime,
                progressTime = book.viewState.value.progressTime,
                sliderRange = 0f..words.size.toFloat(),
                totalTime = words.size.toDouble(),
                bookmarks = book.bookmarks.map {
                    if (it.title.isEmpty()) it.copy(title = titleForBookmark(it.position)) else it
                })
        )
    }

    private fun reportError(message: String) {
        speakingCallback.onUpdateUI(
            speakingCallback.viewState.value.copy(isLoading = false, error = message)
        )
    }

    /** Runs [block] on the main thread, unless the utterance was replaced or stopped meanwhile. */
    private fun onUtterance(utteranceId: String?, block: () -> Unit) {
        mainHandler.post {
            if (isPlaying && utteranceId != null && utteranceId == currentUtteranceId) block()
        }
    }

    private val ttsListener = object : UtteranceProgressListener() {
        override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
            onUtterance(utteranceId) { onWordStarted(start) }
        }

        override fun onStart(utteranceId: String?) {
            Timber.d("onStart: $utteranceId")
        }

        override fun onDone(utteranceId: String?) {
            Timber.d("onDone: $utteranceId")
            onUtterance(utteranceId) { onFrameDone() }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            onUtterance(utteranceId) { onSpeechError(TextToSpeech.ERROR) }
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            onUtterance(utteranceId) { onSpeechError(errorCode) }
        }

        override fun onStop(utteranceId: String?, interrupted: Boolean) {
            // Whoever stopped the engine (pause, seek, close) already updated the state.
            Timber.d("onStop: $utteranceId")
        }
    }

    /**
     * The engine reports the character offset of the word it starts to speak. Mapping the offset
     * back to a word keeps the position exact even when the engine splits words differently
     * than we do, or skips some callbacks.
     */
    private fun onWordStarted(charOffset: Int) {
        val frame = currentFrame ?: return
        val wordInFrame = frame.wordIndexAt(charOffset)
        currentWordIndex = frame.startIndex + wordInFrame
        // The highlighted word is the one before currentWordIndexInFrame.
        publishProgress(wordInFrame + 1, frame.words)
    }

    private fun onFrameDone() {
        val frame = currentFrame ?: return
        // Engines that never call onRangeStart (and API 24/25) still advance frame by frame.
        currentWordIndex = frame.endIndex
        if (currentWordIndex < words.size) {
            playNextFrame()
        } else {
            isPlaying = false
            currentUtteranceId = null
            focusController.abandon()
            publishProgress(frame.words.size, frame.words)
            speakingCallback.onCompleted()
        }
    }

    private fun onSpeechError(errorCode: Int) {
        Timber.e("TTS Error ($errorCode)")
        if (errorCode == TextToSpeech.ERROR_NETWORK || errorCode == TextToSpeech.ERROR_NETWORK_TIMEOUT) {
            Timber.w("Network error encountered, consider switching to offline voices.")
        }
        // Without this the next tap on Play would be ignored as "already playing".
        stopSpeech(keepFocus = false)
        speakingCallback.onStop()
    }

    private fun calculateElapsedTime(wordIndex: Int): Double {
        return TtsTokenizer.elapsedSeconds(
            prefixCharCounts, wordIndex, SECONDS_PER_CHARACTER, selectedSpeechRate
        )
    }

    private fun publishProgress(wordIndexInFrame: Int, frameWords: List<String>) {
        val book = speakingCallback.book as? Book ?: return
        speakingCallback.onProgressUpdate(
            updatedBook = book.copy(
                lastPosition = currentWordIndex,
                updated = System.currentTimeMillis()
            ),
            pUIState = speakingCallback.viewState.value.copy(
                progress = currentWordIndex.toFloat(),
                progressTime = calculateElapsedTime(currentWordIndex).formatSecondsToHMS()
            ),
            hUIState = HighlightingUIState(
                currentWordIndexInFrame = wordIndexInFrame,
                currentFrame = frameWords
            )
        )
    }

    override fun onPlay(source: Int) {
        if (isPlaying || !isReady) return
        if (!focusController.request()) {
            Timber.w("Audio focus was not granted, not starting playback")
            return
        }
        // Play after the end of the book starts it over.
        if (currentWordIndex >= words.size) currentWordIndex = 0
        isPlaying = true
        speakingCallback.onStart()
        playNextFrame()
    }

    private fun playNextFrame() {
        val player = textToSpeech ?: return
        val frame = TtsTokenizer.frame(words, currentWordIndex, FRAME_SIZE)
        if (frame.words.isEmpty()) return
        currentFrame = frame
        val utteranceId = "frame_${++utteranceCounter}"
        currentUtteranceId = utteranceId
        Timber.d("playNextFrame: ${frame.startIndex}..${frame.endIndex} as $utteranceId")

        publishProgress(0, frame.words)
        val result = player.speak(frame.text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result != TextToSpeech.SUCCESS) {
            onSpeechError(result)
        }
    }

    /** Stops the engine and forgets the running utterance. Does not notify the UI. */
    private fun stopSpeech(keepFocus: Boolean) {
        isPlaying = false
        currentUtteranceId = null
        textToSpeech?.stop()
        if (!keepFocus) focusController.abandon()
    }

    /** Called by the focus controller: a call, another player, or unplugged headphones. */
    private fun pauseForInterruption() {
        if (!isPlaying) return
        stopSpeech(keepFocus = focusController.isWaitingToResume)
        speakingCallback.onStop()
    }

    override fun onDeleteBookmark(bookmark: Bookmark) {
        val book = speakingCallback.book as? Book ?: return
        val updatedBookmarks = book.bookmarks.filter { it.position != bookmark.position }
        book.bookmarks.clear()
        book.bookmarks.addAll(updatedBookmarks)

        speakingCallback.onUpdateUI(
            speakingCallback.viewState.value.copy(
                bookmarks = updatedBookmarks
            )
        )
    }

    override fun onSaveBookmark() {
        val book = speakingCallback.book as? Book ?: return
        book.bookmarks.add(
            Bookmark(position = currentWordIndex, title = titleForBookmark(currentWordIndex))
        )
        speakingCallback.onUpdateUI(
            speakingCallback.viewState.value.copy(bookmarks = book.bookmarks.toList())
        )
    }

    private fun titleForBookmark(position: Int): String {
        val elapsedTimeToShow = calculateElapsedTime(position).formatSecondsToHMS()
        val from = max(0, position - 5).coerceAtMost(words.size)
        val to = min(words.size, position + 10)

        return if (from < to) {
            "$elapsedTimeToShow | ${words.subList(from, to).joinToString(" ")}"
        } else {
            "$elapsedTimeToShow | Unknown Bookmark"
        }
    }

    override fun currentTimeElapsed(): Long {
        return calculateElapsedTime(currentWordIndex).toLong() * 1000L
    }

    override fun onPlayFromBookmark(position: Int) {
        seekTo(position, play = true)
    }

    override fun onStopSpeaking() {
        stopSpeech(keepFocus = false)
        speakingCallback.onStop()
    }

    override fun onClose() {
        onStopSpeaking()
        scope.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        textToSpeech?.shutdown()
        textToSpeech = null
    }

    override fun onFastForward() {
        onUserChangePosition(currentWordIndex.toFloat() + (SEEK_STEP_TEXT))
    }

    override fun onRewind() {
        onUserChangePosition(currentWordIndex.toFloat() - (SEEK_STEP_TEXT))
    }

    override fun onUserChangePosition(value: Float) {
        // A seek keeps the play/pause state: it must not start a paused book.
        seekTo(value.toInt(), play = isPlaying)
    }

    override fun onSpeedChange(speed: Float) {
        val book = speakingCallback.book as? Book ?: return
        if (!isReady) return
        selectedSpeechRate = speed
        textToSpeech?.setSpeechRate(speed)
        // Bookmark titles start with the listening time, which depends on the speed.
        val updatedBookmarks = book.bookmarks.map { it.copy(title = titleForBookmark(it.position)) }
        book.bookmarks.clear()
        book.bookmarks.addAll(updatedBookmarks)
        speakingCallback.onUpdateUI(
            speakingCallback.viewState.value.copy(
                progressTime = calculateElapsedTime(currentWordIndex).formatSecondsToHMS(),
                totalTimeString = calculateElapsedTime(words.size).formatSecondsToHMS(),
                bookmarks = updatedBookmarks
            )
        )
        // The rate counts for new utterances only: read on from the current word with it.
        // Paused, the next Play does that anyway.
        if (isPlaying) playNextFrame()
    }

    private fun seekTo(wordIndex: Int, play: Boolean) {
        if (!isReady) return
        val wasPlaying = isPlaying
        stopSpeech(keepFocus = play)
        currentWordIndex = wordIndex.coerceIn(0, (words.size - 1).coerceAtLeast(0))
        publishProgress(0, emptyList())
        when {
            !play -> if (wasPlaying) speakingCallback.onStop()
            wasPlaying -> {
                isPlaying = true
                playNextFrame()
            }

            else -> onPlay(source = 5)
        }
    }
}
