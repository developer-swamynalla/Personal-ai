package dev.personalai.agent.core.model

/** Risk categories for human-in-the-loop authorization. Ordered from least to most risky. */
enum class RiskLevel { LOW, MEDIUM, HIGH }

/** Identifies a UI element to act on. At least one field must be set. */
data class ElementSelector(
    val elementId: String? = null,
    val text: String? = null,
    val contentDescription: String? = null,
    val viewId: String? = null,
) {
    val isEmpty: Boolean
        get() = elementId == null && text == null && contentDescription == null && viewId == null

    /** Best human-readable description of the target, for confirmations and logs. */
    fun describe(): String = text ?: contentDescription ?: viewId ?: elementId ?: "(unspecified)"
}

enum class ScrollDirection { UP, DOWN, LEFT, RIGHT }

/** System screens the agent can open through supported Settings intents. */
enum class SystemScreen {
    SETTINGS, WIFI, BLUETOOTH, DISPLAY, SOUND, BATTERY, APP_NOTIFICATIONS, ACCESSIBILITY,
    LOCATION, DATE, INTERNAL_STORAGE,
}

/**
 * Every action the agent can attempt. The set is closed: the planner can only produce these,
 * and anything else the model emits is rejected by the parser.
 */
sealed interface AgentAction {
    /** Short name used in the planner's JSON schema. */
    val type: String

    // ---- System operations (routed through Android intents) ----
    data class OpenApp(val appName: String?, val packageName: String?) : AgentAction {
        override val type = "open_app"
    }

    data class OpenSystemScreen(val screen: SystemScreen) : AgentAction {
        override val type = "open_settings"
    }

    data class OpenUrl(val url: String) : AgentAction {
        override val type = "open_url"
    }

    /** Opens the system dialer with the number pre-filled. Never places the call itself. */
    data class Dial(val number: String) : AgentAction {
        override val type = "dial"
    }

    data class ShareText(val text: String) : AgentAction {
        override val type = "share_text"
    }

    /** Opens the calendar app's insert screen pre-filled; the user saves it there. */
    data class CreateCalendarEvent(
        val title: String,
        val startMillis: Long,
        val endMillis: Long?,
        val location: String? = null,
    ) : AgentAction {
        override val type = "create_calendar_event"
    }

    data class SetAlarm(val hour: Int, val minute: Int, val label: String?) : AgentAction {
        override val type = "set_alarm"
    }

    // ---- UI navigation (routed through the accessibility service) ----
    data class Tap(val target: ElementSelector) : AgentAction {
        override val type = "tap"
    }

    data class TypeText(val target: ElementSelector, val text: String) : AgentAction {
        override val type = "type_text"
    }

    data class Scroll(val direction: ScrollDirection, val target: ElementSelector? = null) : AgentAction {
        override val type = "scroll"
    }

    data object Back : AgentAction {
        override val type = "back"
    }

    data object Home : AgentAction {
        override val type = "home"
    }

    data class Wait(val millis: Long) : AgentAction {
        override val type = "wait"
    }

    // ---- Conversation ----
    /** Asks the user a clarification question; execution pauses until they answer. */
    data class AskUser(val question: String) : AgentAction {
        override val type = "ask_user"
    }

    /** A text answer to the user (questions, summaries). Not a device action. */
    data class Respond(val message: String) : AgentAction {
        override val type = "respond"
    }
}

/** Whether an action operates on the visible UI (and therefore needs a screen snapshot). */
val AgentAction.isUiAction: Boolean
    get() = when (this) {
        is AgentAction.Tap, is AgentAction.TypeText, is AgentAction.Scroll,
        AgentAction.Back, AgentAction.Home -> true
        else -> false
    }

/** One step of a plan, as produced by the planner model. */
data class PlanStep(
    val action: AgentAction,
    /** What the step does, in the user's terms. Shown in the execution monitor and confirmations. */
    val description: String,
    /** Risk the model believes the step carries. The security layer may raise it, never lower it. */
    val declaredRisk: RiskLevel? = null,
    /** Text the model expects to see on screen after the step, used for verification. */
    val expectText: String? = null,
)

/** Output of one planner call. */
sealed interface PlannerOutput {
    /**
     * Steps to run now. [outline] is the model's high-level plan for the whole task (shown to the
     * user); [steps] are the concrete actions to run before the planner is consulted again.
     */
    data class Plan(val goal: String, val outline: List<String>, val steps: List<PlanStep>) : PlannerOutput

    /** The instruction is ambiguous; ask the user before doing anything. */
    data class Clarification(val question: String) : PlannerOutput

    /** A direct answer (question answering, summaries). No device action. */
    data class Answer(val message: String) : PlannerOutput

    /** The model judges the task complete. */
    data class Done(val summary: String) : PlannerOutput
}
