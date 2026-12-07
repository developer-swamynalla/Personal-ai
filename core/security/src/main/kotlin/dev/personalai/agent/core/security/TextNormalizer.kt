package dev.personalai.agent.core.security

import java.text.Normalizer

/**
 * Canonical form for security matching, so look-alike text can't slip past keyword checks:
 * full-width letters ("Ｐａｙ"), compatibility forms, zero-width/invisible characters
 * ("Se​nd") and odd whitespace all collapse to plain lower-case text.
 */
object TextNormalizer {
    private val invisible = Regex("[\\u00AD\\u180E\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u2064\\uFEFF]")
    private val spaces = Regex("\\s+")

    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKC)
            .replace(invisible, "")
            .replace(spaces, " ")
            .trim()
            .lowercase()
}
