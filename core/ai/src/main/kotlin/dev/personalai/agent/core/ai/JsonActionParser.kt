package dev.personalai.agent.core.ai

import dev.personalai.agent.core.model.AgentAction
import dev.personalai.agent.core.model.ElementSelector
import dev.personalai.agent.core.model.PlanStep
import dev.personalai.agent.core.model.PlannerOutput
import dev.personalai.agent.core.model.RiskLevel
import dev.personalai.agent.core.model.ScrollDirection
import dev.personalai.agent.core.model.SystemScreen
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import javax.inject.Inject

/** Thrown when model output cannot be turned into a valid planner output. */
class PlanParseException(message: String) : Exception(message)

/**
 * Converts raw model output into [PlannerOutput]. Strict: unknown actions, missing fields and
 * malformed values are rejected rather than guessed, because a wrong guess becomes a wrong tap.
 *
 * Expected shape (see [PromptManager] for the schema given to the model):
 * ```
 * {"type":"plan","goal":"...","outline":["..."],"steps":[{"action":"open_app","app":"WhatsApp", ...}]}
 * {"type":"clarify","question":"..."}
 * {"type":"answer","message":"..."}
 * {"type":"done","summary":"..."}
 * ```
 */
class JsonActionParser @Inject constructor() {

    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    fun parse(raw: String): PlannerOutput {
        val objectText = extractJsonObject(raw) ?: throw PlanParseException("No JSON object found in model output.")
        val root = try {
            json.parseToJsonElement(objectText) as? JsonObject
        } catch (e: Exception) {
            throw PlanParseException("Model output is not valid JSON: ${e.message}")
        } ?: throw PlanParseException("Model output is not a JSON object.")

        return when (val type = root.string("type")?.lowercase()) {
            "plan", "action" -> parsePlan(root)
            "clarify", "clarification", "question" ->
                PlannerOutput.Clarification(root.requireString("question"))
            "answer", "respond" -> PlannerOutput.Answer(root.requireString("message"))
            "done", "complete" -> PlannerOutput.Done(root.string("summary") ?: root.string("message") ?: "Done.")
            null -> throw PlanParseException("Missing \"type\".")
            else -> throw PlanParseException("Unknown output type \"$type\".")
        }
    }

    private fun parsePlan(root: JsonObject): PlannerOutput.Plan {
        val stepsJson = when (val s = root["steps"]) {
            is JsonArray -> s
            null, JsonNull -> root["step"]?.let { JsonArray(listOf(it)) } ?: JsonArray(emptyList())
            else -> throw PlanParseException("\"steps\" must be an array.")
        }
        if (stepsJson.isEmpty()) throw PlanParseException("A plan must contain at least one step.")
        if (stepsJson.size > MAX_STEPS) throw PlanParseException("Plan has ${stepsJson.size} steps; the limit is $MAX_STEPS.")

        val steps = stepsJson.mapIndexed { index, el ->
            val obj = el as? JsonObject ?: throw PlanParseException("Step ${index + 1} is not an object.")
            try {
                parseStep(obj)
            } catch (e: PlanParseException) {
                throw PlanParseException("Step ${index + 1}: ${e.message}")
            }
        }
        val outline = (root["outline"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNullSafe() }
            ?: steps.map { it.description }
        return PlannerOutput.Plan(
            goal = root.string("goal") ?: steps.first().description,
            outline = outline,
            steps = steps,
        )
    }

    private fun parseStep(obj: JsonObject): PlanStep {
        val actionName = obj.requireString("action").lowercase()
        val action: AgentAction = when (actionName) {
            "open_app" -> {
                val app = obj.string("app")
                val pkg = obj.string("package")?.takeIf { PACKAGE_NAME.matches(it) }
                if (app == null && pkg == null) throw PlanParseException("open_app needs \"app\" or a valid \"package\".")
                AgentAction.OpenApp(appName = app, packageName = pkg)
            }
            "open_settings" -> {
                val screen = obj.requireString("screen").uppercase().replace(' ', '_')
                AgentAction.OpenSystemScreen(
                    SystemScreen.entries.firstOrNull { it.name == screen }
                        ?: throw PlanParseException("Unknown settings screen \"$screen\"."),
                )
            }
            "open_url" -> AgentAction.OpenUrl(obj.requireString("url"))
            "dial" -> AgentAction.Dial(obj.requireString("number"))
            "share_text" -> AgentAction.ShareText(obj.requireString("text"))
            "create_calendar_event" -> AgentAction.CreateCalendarEvent(
                title = obj.requireString("title"),
                startMillis = obj.long("start_millis") ?: throw PlanParseException("Missing \"start_millis\"."),
                endMillis = obj.long("end_millis"),
                location = obj.string("location"),
            )
            "set_alarm" -> {
                val hour = obj.int("hour") ?: throw PlanParseException("Missing \"hour\".")
                val minute = obj.int("minute") ?: 0
                if (hour !in 0..23 || minute !in 0..59) throw PlanParseException("Invalid alarm time.")
                AgentAction.SetAlarm(hour, minute, obj.string("label"))
            }
            "tap" -> AgentAction.Tap(parseSelector(obj))
            "type_text" -> AgentAction.TypeText(parseSelector(obj), obj.requireString("text"))
            "scroll" -> {
                val dir = obj.string("direction")?.uppercase() ?: "DOWN"
                AgentAction.Scroll(
                    ScrollDirection.entries.firstOrNull { it.name == dir }
                        ?: throw PlanParseException("Unknown scroll direction \"$dir\"."),
                    (obj["target"] as? JsonObject)?.let { parseSelector(obj) },
                )
            }
            "back" -> AgentAction.Back
            "home" -> AgentAction.Home
            "wait" -> AgentAction.Wait((obj.long("millis") ?: 1_000L).coerceIn(100L, MAX_WAIT_MILLIS))
            "ask_user" -> AgentAction.AskUser(obj.requireString("question"))
            "respond" -> AgentAction.Respond(obj.requireString("message"))
            else -> throw PlanParseException("Unknown action \"$actionName\".")
        }
        return PlanStep(
            action = action,
            description = obj.string("description") ?: actionName.replace('_', ' '),
            declaredRisk = obj.string("risk")?.uppercase()?.let { r -> RiskLevel.entries.firstOrNull { it.name == r } },
            expectText = obj.string("expect"),
        )
    }

    private fun parseSelector(step: JsonObject): ElementSelector {
        val target = step["target"] as? JsonObject ?: throw PlanParseException("Missing \"target\".")
        val selector = ElementSelector(
            elementId = target.string("id"),
            text = target.string("text"),
            contentDescription = target.string("desc") ?: target.string("content_description"),
            viewId = target.string("view_id"),
        )
        if (selector.isEmpty) throw PlanParseException("\"target\" must have id, text, desc or view_id.")
        return selector
    }

    /** Finds the first balanced top-level JSON object, ignoring code fences and surrounding prose. */
    internal fun extractJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until raw.length) {
            val c = raw[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return raw.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNullSafe()?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.requireString(key: String): String =
        string(key) ?: throw PlanParseException("Missing \"$key\".")

    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonPrimitive.contentOrNullSafe(): String? = if (this is JsonNull) null else content

    companion object {
        const val MAX_STEPS = 12
        const val MAX_WAIT_MILLIS = 10_000L
        private val PACKAGE_NAME = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
    }
}
