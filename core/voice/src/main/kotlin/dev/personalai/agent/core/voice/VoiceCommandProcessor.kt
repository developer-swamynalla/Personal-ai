package dev.personalai.agent.core.voice

import dev.personalai.agent.core.security.TextNormalizer
import javax.inject.Inject

/** Turns a raw transcript into the request the agent receives. */
class VoiceCommandProcessor @Inject constructor() {

    /**
     * Strips a leading wake phrase ("Hey assistant, ...") and filler, and trims punctuation the
     * recognizer adds. Returns null when nothing is left to act on.
     */
    fun toRequest(transcript: String): String? {
        var text = transcript.trim()
        if (text.isEmpty()) return null
        val normalized = TextNormalizer.normalize(text)
        for (phrase in WAKE_PHRASES) {
            if (!normalized.startsWith(phrase)) continue
            val boundary = normalized.length == phrase.length || !normalized[phrase.length].isLetterOrDigit()
            if (boundary) {
                // Cut the same number of leading words from the original text, keeping its case.
                val words = phrase.split(' ').size
                text = text.split(Regex("\\s+"), limit = words + 1).drop(words).joinToString(" ")
                break
            }
        }
        text = text.trimStart(',', '.', ' ', '!', '?', '-').trim()
        return text.ifEmpty { null }
    }

    companion object {
        /** Longest first, so "hey assistant please" wins over "hey assistant". */
        val WAKE_PHRASES = listOf(
            "hey assistant please", "ok assistant please",
            "hey assistant", "ok assistant", "okay assistant", "hi assistant",
            "hey agent", "ok agent", "okay agent",
            "హే అసిస్టెంట్", "హాయ్ అసిస్టెంట్",
        ).map(TextNormalizer::normalize).sortedByDescending { it.length }
    }
}
