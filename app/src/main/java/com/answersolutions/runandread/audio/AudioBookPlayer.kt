package com.answersolutions.runandread.audio

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.answersolutions.extensions.formatSecondsToHMS
import com.answersolutions.runandread.BookPlayer
import com.answersolutions.runandread.data.model.AudioBook
import com.answersolutions.runandread.data.model.Bookmark
import com.answersolutions.runandread.ui.player.PlayerViewModel
import com.answersolutions.runandread.ui.player.TextTimeRelationsTools.getCurrentBookmarkText
import com.answersolutions.runandread.ui.player.TextTimeRelationsTools.getCurrentWordIndex
import com.answersolutions.runandread.ui.player.TextTimeRelationsTools.sliderValueToPositionMs
import com.answersolutions.runandread.voice.SpeakingCallBack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import timber.log.Timber

class AudioBookPlayer(
    context: Context,
    private val speakingCallback: SpeakingCallBack
) : BookPlayer {
    companion object {
        const val SEEK_STEP_AUDIO = 30
    }

    private var mediaPlayer: ExoPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var isPlaying = false
    private var isReady = false
    private var playOnReady = false

    private var nextPartStartTime = 0
    private var currentStartTime = 0
    private var frame: List<String> = emptyList()

    init {
        val book = speakingCallback.book as AudioBook
        mediaPlayer = ExoPlayer.Builder(context)
            // ExoPlayer handles audio focus (calls, other players) and unplugged headphones itself.
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build().apply {
                val player = this
                val mediaItem = MediaItem.fromUri(book.audioFilePath.toUri())
                setMediaItem(mediaItem)
                prepare()
                pause()
                seekTo((book.lastPosition * 1000L))
                playbackParameters = PlaybackParameters(book.voiceRate)

                addListener(object : Player.Listener {
                    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                        // Keep the UI in sync when ExoPlayer pauses on its own.
                        val pausedBySystem = !playWhenReady && (
                                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                                        reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
                        if (pausedBySystem && this@AudioBookPlayer.isPlaying) {
                            Timber.d("Paused by the system, reason: $reason")
                            handler.removeCallbacksAndMessages(null)
                            this@AudioBookPlayer.isPlaying = false
                            speakingCallback.onStop()
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        Timber.e(error, "Audio playback failed")
                        handler.removeCallbacksAndMessages(null)
                        this@AudioBookPlayer.isPlaying = false
                        speakingCallback.onUpdateUI(
                            speakingCallback.viewState.value.copy(
                                isLoading = false,
                                isSpeaking = false,
                                error = "Unable to play the audio of this book."
                            )
                        )
                    }

                    override fun onPlaybackStateChanged(state: Int) {
                        Timber.d("onPlaybackStateChanged: $state")
                        when (state) {
                            Player.STATE_ENDED -> {
                                handler.removeCallbacksAndMessages(null)
                                this@AudioBookPlayer.isPlaying = false
                                speakingCallback.onCompleted()
                            }

                            Player.STATE_READY -> {
                                if (!isReady) {
                                    isReady = true
                                    scope.launch {
                                        book.calculate()
                                        speakingCallback.onReady(
                                            uiState = PlayerViewModel.PlayerUIState(
                                                isLoading = false,
                                                progress = (book.lastPosition / book.voiceRate),
                                                totalTimeString = book.viewState.value.totalTime,
                                                progressTime = book.viewState.value.progressTime,
                                                sliderRange = 0f..book.viewState.value.totalTimeSeconds.toFloat(),
                                                totalTime = book.viewState.value.totalTimeSeconds.toDouble(),
                                                bookmarks = book.bookmarks.map {
                                                    if (it.title.isEmpty()) {
                                                        it.copy(
                                                            title = titleForAudioBookmark(
                                                                book,
                                                                it.position
                                                            )
                                                        )
                                                    } else it
                                                }
                                            ))
                                    }
                                } else {
                                    Timber.d("STATE_READY2: ${player.currentPosition}")
                                    // The speed may have changed since the player was made.
                                    val currentBook =
                                        speakingCallback.book as? AudioBook ?: book
                                    val elapsedSeconds = player.currentPosition / 1000
                                    val elapsedTimeToShow =
                                        (elapsedSeconds / currentBook.voiceRate).toDouble()
                                            .formatSecondsToHMS()
                                    val hState = speakingCallback.highlightingState.value
                                    val textFrame =
                                        book.getCurrentText(elapsedMilliseconds = player.currentPosition.toDouble())
                                    frame = textFrame.text.trim().split(" ").filter { it.isNotEmpty() }
                                    nextPartStartTime =
                                        textFrame.nextStartTime ?: (textFrame.startTimeMms + 30_000)
                                    currentStartTime = textFrame.startTimeMms
                                    val currentWordIndexInFrame = getCurrentWordIndex(
                                        elapsedSeconds.toDouble(),
                                        frame,
                                        currentStartTime,
                                        nextPartStartTime
                                    )
                                    speakingCallback.onProgressUpdate(
                                        updatedBook = currentBook.copy(
                                            lastPosition = elapsedSeconds.toInt(),
                                            updated = System.currentTimeMillis()
                                        ),
                                        speakingCallback.viewState.value.copy(
                                            progress = (elapsedSeconds / currentBook.voiceRate),
                                            progressTime = elapsedTimeToShow
                                        ),
                                        hState.copy(
                                            currentWordIndexInFrame = currentWordIndexInFrame,
                                            currentFrame = frame
                                        )
                                    )
                                    if (playOnReady) {
                                        playOnReady = false
                                        onPlay(source = 2)
                                    }
                                }
                            }

                            Player.STATE_BUFFERING -> {

                            }

                            Player.STATE_IDLE -> {

                            }
                        }
                    }
                })
            }
    }

    override fun onPlay(source: Int) {

        mediaPlayer?.apply {
            play()
            this@AudioBookPlayer.isPlaying = true
            speakingCallback.onStart()
            startProgressUpdates()
        } ?: Timber.e("onPlay() called but mediaPlayer is null")
    }

    fun duration(): Float {
        return mediaPlayer?.duration?.toFloat() ?: 0f
    }

    override fun onStopSpeaking() {
        handler.removeCallbacksAndMessages(null) // Always clear pending progress callbacks
        playOnReady = false
        mediaPlayer?.takeIf { this@AudioBookPlayer.isPlaying }?.apply {
            pause()
            this@AudioBookPlayer.isPlaying = false
            speakingCallback.onStop()
        }
    }

    override fun onClose() {
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        mediaPlayer?.apply {
            stop()
            release()
        }
        mediaPlayer = null
        isPlaying = false
    }

    /**
     * Seeks and keeps the play/pause state: a paused book stays paused.
     * [resume] forces playback after the seek (used by bookmarks).
     */
    private fun seekToPosition(positionMs: Long, resume: Boolean = isPlaying || playOnReady) {
        mediaPlayer?.apply {
            pause()
            playOnReady = resume
            val upperBound = if (duration > 0) duration else Long.MAX_VALUE
            val newPosition = positionMs.coerceIn(0L, upperBound)
            Timber.d("seekToPosition: $newPosition")
            seekTo(newPosition)
        }
    }

    override fun onFastForward() {
        mediaPlayer?.let { seekToPosition(it.currentPosition + (SEEK_STEP_AUDIO * 1000L)) }
    }

    override fun onRewind() {
        mediaPlayer?.let { seekToPosition(it.currentPosition - (SEEK_STEP_AUDIO * 1000L)) }
    }

    override fun onUserChangePosition(value: Float) {
        val book = speakingCallback.book as? AudioBook ?: return
        mediaPlayer?.let {
            // The slider shows listening time (media time divided by the rate).
            seekToPosition(sliderValueToPositionMs(value, book.voiceRate, it.duration))
        }
    }

    override fun onSpeedChange(speed: Float) {
        val book = speakingCallback.book as? AudioBook ?: return
        mediaPlayer?.let { player ->
            player.playbackParameters = PlaybackParameters(speed)
            val elapsedSeconds = player.currentPosition / 1000
            val totalSeconds = player.duration.coerceAtLeast(0L) / 1000 / speed
            // Bookmark titles start with the listening time, which depends on the speed.
            val updatedBookmarks =
                book.bookmarks.map { it.copy(title = titleForAudioBookmark(book, it.position)) }
            book.bookmarks.clear()
            book.bookmarks.addAll(updatedBookmarks)
            speakingCallback.onUpdateUI(
                speakingCallback.viewState.value.copy(
                    progress = elapsedSeconds / speed,
                    progressTime = (elapsedSeconds / speed).toDouble().formatSecondsToHMS(),
                    totalTimeString = totalSeconds.toDouble().formatSecondsToHMS(),
                    totalTime = totalSeconds.toDouble(),
                    sliderRange = 0f..totalSeconds,
                    bookmarks = updatedBookmarks
                )
            )
        }
    }

    override fun onPlayFromBookmark(position: Int) {
        frame = emptyList()
        seekToPosition(position * 1000L, resume = true)
    }

    override fun onDeleteBookmark(bookmark: Bookmark) {
        val book = speakingCallback.book as AudioBook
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
        mediaPlayer?.let { player ->
            val book = speakingCallback.book as AudioBook
            val elapsedSeconds = (player.currentPosition / 1000).toInt()
            book.bookmarks.add(
                Bookmark(
                    position = elapsedSeconds,
                    title = titleForAudioBookmark(book, elapsedSeconds)
                )
            )
            speakingCallback.onUpdateUI(
                speakingCallback.viewState.value.copy(
                    bookmarks = book.bookmarks.toList()
                )
            )
        }

    }

    override fun currentTimeElapsed(): Long {
        mediaPlayer?.let {
            val book = speakingCallback.book as AudioBook
            return (it.currentPosition / book.voiceRate).toLong()
        } ?: return 0
    }

    private fun startProgressUpdates() {
        // A seek while playing calls onPlay again: never run two progress loops at once.
        handler.removeCallbacksAndMessages(null)
        handler.post(object : Runnable {
            override fun run() {
                mediaPlayer?.let {
                    if (this@AudioBookPlayer.isPlaying) {
                        val book = speakingCallback.book as AudioBook
                        val elapsedSeconds = it.currentPosition / 1000
                        val elapsedTimeToShow =
                            (elapsedSeconds / book.voiceRate).toDouble().formatSecondsToHMS()

                        if ((frame.isEmpty() || elapsedSeconds >= (nextPartStartTime / 1000.0))) {
                            val textFrame = book.getCurrentText(elapsedMilliseconds = it.currentPosition.toDouble())
                            frame = textFrame.text.trim().split(" ").filter { it.isNotEmpty() }
                            nextPartStartTime =
                                textFrame.nextStartTime ?: (textFrame.startTimeMms + 30_000)
                            currentStartTime = textFrame.startTimeMms
                            val hState = speakingCallback.highlightingState.value
                            speakingCallback.onUpdateHighlightingUI(
                                hState.copy(
                                    currentFrame = frame
                                )
                            )
                        }
                        val currentWordIndexInFrame = getCurrentWordIndex(
                            elapsedSeconds.toDouble(),
                            frame,
                            currentStartTime,
                            nextPartStartTime
                        )
                        val hState = speakingCallback.highlightingState.value
                        speakingCallback.onProgressUpdate(
                            updatedBook = book.copy(
                                lastPosition = elapsedSeconds.toInt(),
                                updated = System.currentTimeMillis()
                            ),
                            speakingCallback.viewState.value.copy(
                                progress = (elapsedSeconds / book.voiceRate),
                                progressTime = elapsedTimeToShow
                            ),
                            hState.copy(
                                currentWordIndexInFrame = currentWordIndexInFrame
                            )
                        )
                        handler.postDelayed(this, 250) // Update 4 time per second
                    }
                }
            }
        })
    }

    private fun titleForAudioBookmark(book: AudioBook, position: Int): String {
        val elapsedSeconds = position.toDouble()
        val forElapsedTimeMilliseconds = (elapsedSeconds * 1000)
        val textFrame = book.getCurrentText(elapsedMilliseconds = forElapsedTimeMilliseconds)
        val bookmarkTitle = getCurrentBookmarkText(
            elapsedSeconds = elapsedSeconds,
            textFrame.text,
            textFrame.startTimeMms,
            textFrame.nextStartTime ?: (textFrame.startTimeMms + 30000),
            textFrame.nextText
        )

        val elapsedTimeToShow = (elapsedSeconds / book.voiceRate).formatSecondsToHMS()
        return "$elapsedTimeToShow | $bookmarkTitle"
    }
}
