package com.answersolutions.runandread.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.core.content.ContextCompat
import androidx.media.AudioAttributesCompat
import androidx.media.AudioFocusRequestCompat
import androidx.media.AudioManagerCompat
import timber.log.Timber

/**
 * Audio focus and "headphones unplugged" handling for playback that does not go through ExoPlayer
 * (the TTS engine plays in its own process and does none of this for us).
 *
 * All callbacks are delivered on the main thread.
 */
class PlaybackFocusController(
    context: Context,
    private val onPause: () -> Unit,
    private val onResume: () -> Unit
) {
    private val appContext = context.applicationContext
    private val audioManager =
        appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var hasFocus = false
    private var resumeOnGain = false
    private var noisyReceiverRegistered = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        Timber.d("onAudioFocusChange: $change")
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                if (resumeOnGain) {
                    resumeOnGain = false
                    onResume()
                }
            }

            // A phone call, a navigation prompt or a notification sound: speech is paused
            // rather than ducked, and continues when the interruption ends.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                resumeOnGain = true
                onPause()
            }

            AudioManager.AUDIOFOCUS_LOSS -> {
                hasFocus = false
                resumeOnGain = false
                unregisterNoisyReceiver()
                onPause()
            }
        }
    }

    private val focusRequest = AudioFocusRequestCompat.Builder(AudioManagerCompat.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributesCompat.Builder()
                .setUsage(AudioAttributesCompat.USAGE_MEDIA)
                .setContentType(AudioAttributesCompat.CONTENT_TYPE_SPEECH)
                .build()
        )
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener(focusListener)
        .build()

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                Timber.d("Audio becoming noisy, pausing")
                resumeOnGain = false
                onPause()
            }
        }
    }

    /** Call before starting playback. Returns false when another app keeps the focus (a call). */
    fun request(): Boolean {
        resumeOnGain = false
        if (!hasFocus) {
            val result = AudioManagerCompat.requestAudioFocus(audioManager, focusRequest)
            hasFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        if (hasFocus) registerNoisyReceiver()
        return hasFocus
    }

    /** True while playback is only paused by a short interruption and will resume by itself. */
    val isWaitingToResume: Boolean get() = resumeOnGain

    /** Call when the user pauses or playback ends. */
    fun abandon() {
        resumeOnGain = false
        unregisterNoisyReceiver()
        if (hasFocus) {
            AudioManagerCompat.abandonAudioFocusRequest(audioManager, focusRequest)
            hasFocus = false
        }
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        ContextCompat.registerReceiver(
            appContext,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        noisyReceiverRegistered = true
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        appContext.unregisterReceiver(noisyReceiver)
        noisyReceiverRegistered = false
    }
}
