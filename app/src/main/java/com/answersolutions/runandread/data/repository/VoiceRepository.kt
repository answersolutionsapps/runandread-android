package com.answersolutions.runandread.data.repository

import com.answersolutions.runandread.data.datasource.VoiceDataSource
import com.answersolutions.runandread.voice.RunAndReadVoice
import com.answersolutions.runandread.voice.bestVoiceFor
import com.answersolutions.runandread.voice.resolveVoice
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import javax.inject.Inject

class VoiceRepository @Inject constructor(
    private val voiceDataSource: VoiceDataSource
) {
    private var availableVoices: Set<RunAndReadVoice> = setOf()
    private val loadMutex = Mutex()

    suspend fun fetchAvailableVoices(): Set<RunAndReadVoice> = loadMutex.withLock {
        availableVoices = voiceDataSource.loadVoices()
        availableVoices
    }

    /** Waits for the first voice load, so callers never resolve a voice against an empty list. */
    suspend fun ensureLoaded() {
        loadMutex.withLock {
            if (availableVoices.isEmpty()) {
                availableVoices = voiceDataSource.loadVoices()
            }
        }
    }

    fun getAvailableLocales(): Set<Locale> {
        return voiceDataSource.getAvailableLocales()
    }

    /** The saved voice if it still exists, otherwise the best voice for the language, or null. */
    fun nameToVoice(name: String, language: String): RunAndReadVoice? {
        return availableVoices.resolveVoice(name, language)
    }

    fun bestVoiceFor(language: String): RunAndReadVoice? {
        return availableVoices.bestVoiceFor(language)
    }
}
