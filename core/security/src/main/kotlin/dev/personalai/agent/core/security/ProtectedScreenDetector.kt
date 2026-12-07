package dev.personalai.agent.core.security

import dev.personalai.agent.core.model.Clock
import dev.personalai.agent.core.model.ScreenSnapshot
import dev.personalai.agent.core.model.WindowProtection
import javax.inject.Inject

/** Result of inspecting a screen for protected content. */
sealed interface ProtectionVerdict {
    /** No protection signal found and the snapshot was trustworthy. */
    data object Clear : ProtectionVerdict

    /** A protection signal was found. [reason] is safe to show to the user. */
    data class Protected(val reason: String) : ProtectionVerdict

    /** Status could not be established. The gate treats this exactly like [Protected]. */
    data class Uncertain(val reason: String) : ProtectionVerdict

    val allowsAutomation: Boolean get() = this is Clear
}

/**
 * Decides whether a screen is protected. Android does not reliably expose FLAG_SECURE through
 * the accessibility APIs, so this combines every available signal and fails closed:
 * anything it cannot positively clear is [ProtectionVerdict.Uncertain].
 */
class ProtectedScreenDetector @Inject constructor(
    private val clock: Clock,
) {
    private val phraseRegexes: List<Pair<String, Regex>> =
        SecurityPolicy.protectedScreenPhrases.map { it to phraseRegex(it) }
    private val securitySettingsRegexes: List<Pair<String, Regex>> =
        SecurityPolicy.securitySettingsPhrases.map { it to phraseRegex(it) }

    fun evaluate(snapshot: ScreenSnapshot?): ProtectionVerdict {
        if (snapshot == null) return ProtectionVerdict.Uncertain("The screen could not be read.")

        val pkg = snapshot.packageName
        if (pkg.isBlank()) return ProtectionVerdict.Uncertain("The active app could not be identified.")

        val age = clock.nowMillis() - snapshot.capturedAtMillis
        if (age > SecurityPolicy.MAX_SNAPSHOT_AGE_MILLIS || age < 0) {
            return ProtectionVerdict.Uncertain("The screen reading is out of date.")
        }

        when (snapshot.windowProtection) {
            WindowProtection.PROTECTED -> return ProtectionVerdict.Protected("This window is marked as protected.")
            WindowProtection.UNKNOWN -> return ProtectionVerdict.Uncertain("This window's protection status is unknown.")
            WindowProtection.NOT_PROTECTED -> Unit
        }

        if (SecurityPolicy.isFinancialPackage(pkg)) {
            return ProtectionVerdict.Protected("Payment and banking apps are handled by you, not the agent.")
        }
        if (SecurityPolicy.isSensitiveSystemPackage(pkg)) {
            return ProtectionVerdict.Protected("This system screen handles security or credentials.")
        }

        // A readable app with no nodes at all is a common symptom of a secure or custom-drawn window.
        if (snapshot.elements.isEmpty()) {
            return ProtectionVerdict.Uncertain("No readable elements on this screen.")
        }

        if (snapshot.elements.any { it.password }) {
            return ProtectionVerdict.Protected("This screen contains a password field.")
        }

        val texts = (snapshot.elements.flatMap { listOfNotNull(it.text, it.contentDescription, it.hint) } +
            listOfNotNull(snapshot.screenTitle)).map(TextNormalizer::normalize)
        phraseRegexes.firstOrNull { (_, regex) -> texts.any { regex.containsMatchIn(it) } }?.let { (phrase, _) ->
            return ProtectionVerdict.Protected("This screen looks like an authentication or payment step (\"$phrase\").")
        }

        if (pkg == "com.android.settings" || pkg.endsWith(".settings")) {
            securitySettingsRegexes.firstOrNull { (_, regex) -> texts.any { regex.containsMatchIn(it) } }
                ?.let { (phrase, _) ->
                    return ProtectionVerdict.Protected("Security settings (\"$phrase\") are changed by you, not the agent.")
                }
        }

        return ProtectionVerdict.Clear
    }

    private companion object {
        fun phraseRegex(phrase: String): Regex =
            Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(phrase) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
    }
}
