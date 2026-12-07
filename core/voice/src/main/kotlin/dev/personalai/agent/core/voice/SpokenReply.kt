package dev.personalai.agent.core.voice

import dev.personalai.agent.core.security.SensitiveDataFilter
import javax.inject.Inject

/** Prepares agent text for speaking aloud. */
class SpokenReply @Inject constructor(private val filter: SensitiveDataFilter) {

    /**
     * Redacts numbers, emails and UPI handles (they should not be read out loud in a room),
     * replaces the redaction tags with words, drops markdown, and caps the length.
     */
    fun prepare(text: String): String? {
        var out = filter.redact(text)
            .replace("[number]", "a number")
            .replace("[email]", "an email address")
            .replace("[handle]", "a payment handle")
            .replace(Regex("[*_`#>]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (out.isEmpty()) return null
        if (out.length > MAX_CHARS) {
            val cut = out.lastIndexOf(' ', MAX_CHARS).takeIf { it > MAX_CHARS / 2 } ?: MAX_CHARS
            out = out.substring(0, cut).trimEnd(',', ';', ' ') + ". The rest is on screen."
        }
        return out
    }

    companion object {
        const val MAX_CHARS = 400
    }
}
