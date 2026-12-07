package dev.personalai.agent.core.orchestration

import dev.personalai.agent.core.model.AgentAction
import dev.personalai.agent.core.model.PlanStep
import dev.personalai.agent.core.model.ScreenSnapshot
import javax.inject.Inject

sealed interface Verification {
    val detail: String

    /** Evidence on screen confirms the step had its intended effect. */
    data class Verified(override val detail: String) : Verification

    /** No evidence either way (e.g. screen reading unavailable). Reported to the user as unverified. */
    data class Unverifiable(override val detail: String) : Verification

    /** Evidence shows the step did not have its intended effect. */
    data class Mismatch(override val detail: String) : Verification
}

/** Compares the screen before and after a step to decide whether it worked. */
class ExecutionVerifier @Inject constructor() {

    fun verify(step: PlanStep, before: ScreenSnapshot?, after: ScreenSnapshot?): Verification {
        if (after == null) return Verification.Unverifiable("The screen could not be read after this step.")

        step.expectText?.let { expected ->
            return if (labels(after).any { it.contains(expected, ignoreCase = true) }) {
                Verification.Verified("\"$expected\" is on screen.")
            } else {
                Verification.Mismatch("Expected to see \"$expected\" but it is not on screen.")
            }
        }

        return when (val action = step.action) {
            is AgentAction.OpenApp -> when {
                action.packageName != null && after.packageName == action.packageName ->
                    Verification.Verified("${after.packageName} is in the foreground.")
                action.packageName != null ->
                    Verification.Mismatch("Expected ${action.packageName} but ${after.packageName} is in the foreground.")
                before != null && before.packageName != after.packageName ->
                    Verification.Verified("${after.packageName} is now in the foreground.")
                else -> Verification.Unverifiable("Could not confirm which app opened.")
            }
            is AgentAction.TypeText -> {
                val field = action.target.elementId?.let(after::findById)
                    ?: after.elements.firstOrNull { it.editable && it.focused }
                when {
                    field == null -> Verification.Unverifiable("The text field is no longer visible.")
                    field.text?.contains(action.text) == true -> Verification.Verified("The field contains the text.")
                    else -> Verification.Mismatch("The field does not contain the typed text.")
                }
            }
            is AgentAction.Tap, is AgentAction.Scroll, AgentAction.Back -> when {
                before == null -> Verification.Unverifiable("No screen reading before the step to compare against.")
                fingerprint(before) != fingerprint(after) -> Verification.Verified("The screen changed.")
                else -> Verification.Mismatch("The screen did not change.")
            }
            AgentAction.Home -> Verification.Verified("Returned to ${after.packageName}.")
            else -> Verification.Unverifiable("This step hands off to another app; its result is not visible to the agent.")
        }
    }

    private fun labels(screen: ScreenSnapshot): List<String> =
        screen.elements.mapNotNull { it.label } + listOfNotNull(screen.screenTitle)

    private fun fingerprint(screen: ScreenSnapshot): Int =
        (screen.packageName + "|" + screen.screenTitle + "|" +
            screen.elements.joinToString("|") { "${it.label}@${it.bounds}:${it.checked}:${it.focused}" }).hashCode()
}
