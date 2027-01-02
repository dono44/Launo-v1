package com.darko44.launo.voice

import java.text.Normalizer
import java.util.Locale

/** Reconnaît les variantes courantes des mots d'activation dans les transcriptions françaises. */
object WakeWordMatcher {
    val wakeWords: Set<String> = setOf("launo", "lono", "nono")

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("[’'`´]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private val wakePattern = Regex(
        "(?<![\\p{L}\\p{N}])(la\\s*uno|launo|lono|lo\\s*no|nono|no\\s*no)(?![\\p{L}\\p{N}])"
    )

    fun containsWakeWord(transcript: String): Boolean = wakePattern.containsMatchIn(normalize(transcript))

    fun removeWakeWord(transcript: String): String = wakePattern.replace(normalize(transcript), " ")
        .replace(Regex("\\s+"), " ").trim()
}