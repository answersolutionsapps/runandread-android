package com.answersolutions.runandread.data.datasource

import android.content.Context
import android.speech.tts.TextToSpeech
import com.answersolutions.runandread.voice.RunAndReadVoice
import com.answersolutions.runandread.voice.isInstalled
import com.answersolutions.runandread.voice.toRunAndReadVoice
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.Locale
import javax.inject.Inject
import kotlin.coroutines.resume

class VoiceDataSource @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private var textToSpeech: TextToSpeech? = null
    private var availableVoices: Set<RunAndReadVoice> = setOf()
    private var availableLocales: Set<Locale> = setOf()

    suspend fun loadVoices(): Set<RunAndReadVoice> = withContext(Dispatchers.IO) {
        return@withContext suspendCancellableCoroutine { continuation ->
            textToSpeech = TextToSpeech(context) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    textToSpeech?.let { tts ->
                        try {
                            // Engines may return null here. Voices that still need a download
                            // cannot speak, so they are not offered.
                            availableVoices = tts.voices.orEmpty()
                                .map { it.toRunAndReadVoice() }
                                .filter { it.isInstalled() }
                                .toSet()
                            availableLocales = availableVoices.map { it.locale }.toSet()
                        } catch (e: Exception) {
                            Timber.e(e, "Unable to read the TTS voices")
                        }
                    }
                } else {
                    Timber.e("TTS Initialization failed with status: $status")
                }
                textToSpeech?.shutdown()
                textToSpeech = null
                if (continuation.isActive) {
                    continuation.resume(availableVoices)
                }
            }
            // Ensure TTS is shut down if the coroutine is cancelled before the engine initialises
            continuation.invokeOnCancellation {
                textToSpeech?.shutdown()
                textToSpeech = null
            }
        }
    }

    fun getAvailableLocales(): Set<Locale> {
        return availableLocales
    }
}
