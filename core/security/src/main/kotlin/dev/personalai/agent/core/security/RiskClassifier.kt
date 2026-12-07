package dev.personalai.agent.core.security

import dev.personalai.agent.core.model.AgentAction
import dev.personalai.agent.core.model.RiskLevel
import dev.personalai.agent.core.model.ScreenSnapshot
import javax.inject.Inject

/**
 * Assigns a risk level to an action. The result is the maximum of the rule-based level and the
 * level the planner declared, so a model can raise risk but never lower it.
 */
class RiskClassifier @Inject constructor() {

    private val highRiskWords = listOf(
        "send", "delete", "remove", "erase", "submit", "pay", "purchase", "buy", "order",
        "place order", "checkout", "post", "publish", "share", "tweet", "upload", "confirm",
        "transfer", "uninstall", "reset", "format", "sign out", "log out", "logout", "unsubscribe",
        "cancel subscription", "book", "accept", "agree", "allow", "grant", "install", "call",
    ).map { Regex("(?<![\\p{L}])" + Regex.escape(it) + "(?![\\p{L}])", RegexOption.IGNORE_CASE) }

    fun classify(action: AgentAction, screen: ScreenSnapshot?, declared: RiskLevel? = null): RiskLevel {
        val rule = ruleLevel(action, screen)
        return if (declared != null && declared > rule) declared else rule
    }

    private fun ruleLevel(action: AgentAction, screen: ScreenSnapshot?): RiskLevel = when (action) {
        is AgentAction.OpenApp, is AgentAction.OpenSystemScreen, is AgentAction.OpenUrl,
        is AgentAction.Scroll, AgentAction.Back, AgentAction.Home, is AgentAction.Wait,
        is AgentAction.AskUser, is AgentAction.Respond -> RiskLevel.LOW

        // Dialer and calendar only pre-fill system UI; the user completes them there.
        is AgentAction.Dial, is AgentAction.CreateCalendarEvent, is AgentAction.SetAlarm -> RiskLevel.MEDIUM

        // Sharing hands content to another app.
        is AgentAction.ShareText -> RiskLevel.HIGH

        is AgentAction.TypeText -> RiskLevel.MEDIUM

        is AgentAction.Tap -> {
            val label = buildList {
                add(action.target.text)
                add(action.target.contentDescription)
                add(action.target.viewId?.substringAfterLast('/')?.replace('_', ' '))
                action.target.elementId?.let { id -> screen?.findById(id) }?.let { el ->
                    add(el.text); add(el.contentDescription); add(el.viewId?.substringAfterLast('/')?.replace('_', ' '))
                }
            }.filterNotNull().map(TextNormalizer::normalize)
            if (label.isEmpty()) {
                // Cannot tell what the button does: treat as irreversible.
                RiskLevel.HIGH
            } else if (label.any { l -> highRiskWords.any { it.containsMatchIn(l) } }) {
                RiskLevel.HIGH
            } else {
                RiskLevel.LOW
            }
        }
    }
}
