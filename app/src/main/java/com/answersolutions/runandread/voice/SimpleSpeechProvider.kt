package com.answersolutions.runandread.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import timber.log.Timber
import java.util.*

interface SimpleSpeakingCallBack {
    fun onError(utteranceId: String?, errorCode: Int)
}

/** Plays short voice samples in the book settings screen. */
class SimpleSpeechProvider(
    private val context: Context,
    private var currentLocale: Locale = Locale.getDefault(),
    private var currentVoice: Voice,
    private var speechRate: Float = 1.0f,
    private val speakingCallBack: SimpleSpeakingCallBack?
) {

    private val speechListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
        }

        override fun onDone(utteranceId: String?) {
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            Timber.d("textToSpeech=> onError=>$utteranceId")
            speakingCallBack?.onError(utteranceId, TextToSpeech.ERROR)
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            speakingCallBack?.onError(utteranceId, errorCode)
        }
    }

    private var textToSpeech: TextToSpeech? = null
    private var isReady = false

    // The engine connects asynchronously. A sample requested before that is kept here and
    // spoken as soon as the engine is ready, instead of being silently dropped.
    private var pendingText: String? = null

    init {
        initSpeechProvider()
    }

    private fun initSpeechProvider() {
        textToSpeech = TextToSpeech(context) { status ->
            Timber.d("textToSpeech.init=>$status")
            if (status == TextToSpeech.SUCCESS) {
                isReady = true
                textToSpeech?.setOnUtteranceProgressListener(speechListener)
                applySettings()
                pendingText?.let { speak(it) }
            } else {
                speakingCallBack?.onError(null, TextToSpeech.ERROR_SERVICE)
            }
            pendingText = null
        }
    }

    private fun applySettings() {
        textToSpeech?.apply {
            language = currentLocale
            voice = currentVoice
            setSpeechRate(speechRate)
        }
    }

    fun updateLocale(locale: Locale, voice: Voice, rate: Float) {
        currentLocale = locale
        currentVoice = voice
        speechRate = rate
        if (isReady) applySettings()
    }

    fun speak(text: String) {
        if (!isReady) {
            pendingText = text
            return
        }
        textToSpeech?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "voice_sample")
    }

    fun stop() {
        pendingText = null
        if (isReady) textToSpeech?.stop()
    }

    fun isSpeaking(): Boolean {
        return isReady && textToSpeech?.isSpeaking == true
    }

    fun shutdown() {
        pendingText = null
        isReady = false
        textToSpeech?.shutdown()
        textToSpeech = null
    }
}
