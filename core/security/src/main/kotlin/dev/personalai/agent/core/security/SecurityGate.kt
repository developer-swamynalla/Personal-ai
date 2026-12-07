package dev.personalai.agent.core.security

import dev.personalai.agent.core.model.AgentAction
import dev.personalai.agent.core.model.RiskLevel
import dev.personalai.agent.core.model.ScreenSnapshot
import dev.personalai.agent.core.model.isUiAction
import java.net.URI
import javax.inject.Inject

/** The gate's decision for one action. */
sealed interface GateDecision {
    val risk: RiskLevel

    /** Run without asking. Only ever returned for [RiskLevel.LOW]. */
    data class Allow(override val risk: RiskLevel) : GateDecision

    /** Run only after the user explicitly approves. */
    data class RequireConfirmation(override val risk: RiskLevel, val reason: String) : GateDecision

    /** Never run. [reason] is shown to the user. */
    data class Deny(override val risk: RiskLevel, val reason: String) : GateDecision
}

/** User-controlled options that can only make the gate stricter or skip prompts for MEDIUM risk. */
data class GatePreferences(
    /** If true, MEDIUM-risk actions run without a prompt. HIGH risk always prompts. */
    val autoApproveMediumRisk: Boolean = false,
    /** If true, the executor may fall back to coordinate taps/swipes when a node action is unavailable. */
    val allowCoordinateGestures: Boolean = false,
)

/**
 * Single authorization point for every action. Order of checks:
 *  1. Hard denials (protected screens, forbidden values, unsafe URLs, USSD codes).
 *  2. Risk classification.
 *  3. Confirmation requirement.
 *
 * Fails closed: any uncertainty about the screen denies UI actions.
 */
class SecurityGate @Inject constructor(
    private val detector: ProtectedScreenDetector,
    private val filter: SensitiveDataFilter,
    private val classifier: RiskClassifier,
) {
    fun authorize(
        action: AgentAction,
        screen: ScreenSnapshot?,
        declaredRisk: RiskLevel? = null,
        prefs: GatePreferences = GatePreferences(),
    ): GateDecision {
        val risk = classifier.classify(action, screen, declaredRisk)

        hardDenial(action, screen)?.let { return GateDecision.Deny(risk, it) }

        // Opening a financial app is allowed only with confirmation; the agent stops there.
        val open = action as? AgentAction.OpenApp
        if (open != null && (
                open.packageName?.let(SecurityPolicy::isProtectedPackage) == true ||
                    open.appName?.let(SecurityPolicy::isFinancialAppName) == true
                )
        ) {
            return GateDecision.RequireConfirmation(
                maxOf(risk, RiskLevel.MEDIUM),
                "This is a payment, banking or security app. The agent will only open it; " +
                    "you complete everything inside it yourself.",
            )
        }

        return when (risk) {
            RiskLevel.LOW -> GateDecision.Allow(risk)
            RiskLevel.MEDIUM ->
                if (prefs.autoApproveMediumRisk) GateDecision.Allow(risk)
                else GateDecision.RequireConfirmation(risk, "This action changes something on your device.")
            RiskLevel.HIGH -> GateDecision.RequireConfirmation(risk, "This action may be irreversible.")
        }
    }

    private fun hardDenial(action: AgentAction, screen: ScreenSnapshot?): String? {
        if (action.isUiAction) {
            val verdict = detector.evaluate(screen)
            when (verdict) {
                is ProtectionVerdict.Protected -> return "Automation is paused here: ${verdict.reason}"
                is ProtectionVerdict.Uncertain -> return "Automation is paused because the screen can't be verified as safe: ${verdict.reason}"
                ProtectionVerdict.Clear -> Unit
            }
        }

        return when (action) {
            is AgentAction.TypeText -> {
                val target = action.target.elementId?.let { screen?.findById(it) }
                when {
                    action.target.isEmpty -> "No target field was given."
                    target?.password == true -> "The agent never types into password fields."
                    filter.isForbiddenToType(action.text) ->
                        "The agent never types PINs, OTPs or card numbers. Please enter it yourself."
                    else -> null
                }
            }
            is AgentAction.Tap -> if (action.target.isEmpty) "No target element was given." else null
            is AgentAction.OpenUrl -> urlDenial(action.url)
            is AgentAction.Dial -> dialDenial(action.number)
            is AgentAction.OpenApp ->
                if (action.packageName.isNullOrBlank() && action.appName.isNullOrBlank()) "No app was named." else null
            is AgentAction.ShareText ->
                if (filter.isForbiddenToType(action.text) || filter.containsCardNumber(action.text))
                    "The text looks like a PIN, OTP or card number." else null
            else -> null
        }
    }

    private fun urlDenial(url: String): String? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return "That link could not be understood."
        val scheme = uri.scheme?.lowercase() ?: return "That link could not be understood."
        if (scheme !in SecurityPolicy.allowedUrlSchemes) {
            return "Links of type \"$scheme:\" are not opened by the agent (payment and app links are blocked)."
        }
        if (uri.rawUserInfo != null) return "Links with embedded credentials are not opened."
        return null
    }

    private fun dialDenial(number: String): String? {
        val trimmed = number.trim()
        if (trimmed.isEmpty()) return "No number was given."
        // USSD codes (*99# etc.) can perform banking and account operations.
        if (trimmed.contains('*') || trimmed.contains('#')) return "The agent does not dial USSD codes."
        if (!trimmed.all { it.isDigit() || it in "+-() " }) return "That is not a phone number."
        return null
    }
}

/** Supplies the user's current gate preferences (backed by settings storage on Android). */
fun interface GatePreferencesProvider {
    fun current(): GatePreferences
}
