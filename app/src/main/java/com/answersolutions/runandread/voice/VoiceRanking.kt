package com.answersolutions.runandread.voice

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice

/**
 * Offline voices first (this app is used on the move), then the best quality,
 * then the lowest latency. Name is the tie breaker so the order is stable.
 */
val voiceComparator: Comparator<RunAndReadVoice> =
    compareBy<RunAndReadVoice> { it.requiresNetworkConnection }
        .thenByDescending { it.quality }
        .thenBy { it.latency }
        .thenBy { it.name }

fun RunAndReadVoice.isInstalled(): Boolean {
    return features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
}

fun RunAndReadVoice.qualityLabel(): String = when {
    quality >= Voice.QUALITY_VERY_HIGH -> "Very high quality"
    quality >= Voice.QUALITY_HIGH -> "High quality"
    quality >= Voice.QUALITY_NORMAL -> "Normal quality"
    quality >= Voice.QUALITY_LOW -> "Low quality"
    else -> "Very low quality"
}

fun RunAndReadVoice.networkLabel(): String {
    return if (requiresNetworkConnection) "Needs internet" else "Offline"
}

/** Voices of exactly this locale (for example "en_US"), best first. */
fun Collection<RunAndReadVoice>.sortedForLanguage(languageId: String): List<RunAndReadVoice> {
    return filter { it.locale.languageId() == languageId }.sortedWith(voiceComparator)
}

/**
 * Best voice for the locale. Falls back to any voice of the same language
 * (for example en_GB for en_US) when the exact locale has no voice.
 */
fun Collection<RunAndReadVoice>.bestVoiceFor(languageId: String): RunAndReadVoice? {
    sortedForLanguage(languageId).firstOrNull()?.let { return it }
    val languageCode = languageId.substringBefore("_")
    if (languageCode.isEmpty()) return null
    return filter { it.locale.language == languageCode }.sortedWith(voiceComparator).firstOrNull()
}

/** The saved voice when it still exists for this locale, otherwise the best available one. */
fun Collection<RunAndReadVoice>.resolveVoice(name: String, languageId: String): RunAndReadVoice? {
    return firstOrNull { it.name == name && it.locale.languageId() == languageId }
        ?: bestVoiceFor(languageId)
}
