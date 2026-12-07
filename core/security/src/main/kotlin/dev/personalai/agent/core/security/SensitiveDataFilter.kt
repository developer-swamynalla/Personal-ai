package dev.personalai.agent.core.security

import dev.personalai.agent.core.model.ScreenSnapshot
import dev.personalai.agent.core.model.UiElement
import javax.inject.Inject

/**
 * Detects and redacts sensitive values. Used for two things:
 *  1. stripping sensitive text from snapshots before they reach the model or any log, and
 *  2. refusing to type values that look like credentials.
 */
class SensitiveDataFilter @Inject constructor() {

    private val digitRun = Regex("(?<!\\d)\\d[\\d \\-]{2,}\\d(?!\\d)")
    private val email = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val upiId = Regex("[A-Za-z0-9._-]{2,}@[A-Za-z]{2,}")

    /** True when [text] contains a likely card number (13–19 digits passing the Luhn check). */
    fun containsCardNumber(text: String): Boolean =
        digitRun.findAll(text).any { match ->
            val digits = match.value.filter(Char::isDigit)
            digits.length in 13..19 && luhnValid(digits)
        }

    /**
     * True when [text] is shaped like a PIN or OTP: 4 to 8 digits and nothing else.
     * Short numeric strings are refused for typing because the agent cannot tell a PIN from
     * any other number with certainty.
     */
    fun looksLikePinOrOtp(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.length in 4..8 && trimmed.all(Char::isDigit)
    }

    /** True when [text] must never be typed by the agent. */
    fun isForbiddenToType(text: String): Boolean = containsCardNumber(text) || looksLikePinOrOtp(text)

    /** Redacts digit runs of 4+ digits, emails and UPI handles. Safe for logs. */
    fun redact(text: String): String {
        var out = email.replace(text, "[email]")
        out = upiId.replace(out, "[handle]")
        out = digitRun.replace(out) { m ->
            if (m.value.count(Char::isDigit) >= 4) "[number]" else m.value
        }
        return out
    }

    /**
     * Returns a copy of [snapshot] safe to give to the model: password fields lose their text,
     * long numbers, emails and handles are redacted.
     */
    fun sanitize(snapshot: ScreenSnapshot): ScreenSnapshot =
        snapshot.copy(
            screenTitle = snapshot.screenTitle?.let(::redact),
            elements = snapshot.elements.map(::sanitize),
        )

    private fun sanitize(element: UiElement): UiElement =
        if (element.password) {
            element.copy(text = null, hint = element.hint?.let(::redact))
        } else {
            element.copy(
                text = element.text?.let(::redact),
                contentDescription = element.contentDescription?.let(::redact),
                hint = element.hint?.let(::redact),
            )
        }

    private fun luhnValid(digits: String): Boolean {
        var sum = 0
        var double = false
        for (i in digits.indices.reversed()) {
            var d = digits[i] - '0'
            if (double) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
            double = !double
        }
        return sum % 10 == 0
    }
}
