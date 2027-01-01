package com.darko44.launo.voice

import java.text.Normalizer
import java.util.Locale

/**
 * Détecte les trois expressions d'activation LAUNO dans une transcription vocale.
 *
 * Ce composant ne réalise pas la reconnaissance vocale : il analyse le texte
 * fourni par un moteur STT qui devra être intégré séparément.
 */
object WakeWordMatcher {
    val wakeWords: Set<String> = setOf("launo", "lono", "nono")

    fun containsWakeWord(transcript: String): Boolean {
        val normalized = Normalizer.normalize(transcript.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
        return Regex("""(?<![\p{L}\p{N}])(launo|lono|nono)(?![\p{L}\p{N}])""")
            .containsMatchIn(normalized)
    }
}
