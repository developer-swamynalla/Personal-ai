package dev.personalai.agent.core.orchestration

import dev.personalai.agent.core.model.AgentAction
import dev.personalai.agent.core.model.PlanStep
import dev.personalai.agent.core.model.SystemScreen
import java.net.URLEncoder
import javax.inject.Inject

/** A command recognized without the AI model, with what to say when it worked. */
data class QuickCommand(val step: PlanStep, val doneText: String)

/**
 * Recognizes short, common commands ("open YouTube", "set an alarm for 6:30 am", "search YouTube
 * for lofi", "open wifi settings") so they run instantly and work even before a model is loaded.
 * Anything not matched exactly goes to the AI planner. The result still passes the security gate.
 */
class QuickCommandRouter @Inject constructor() {

    fun route(input: String, agentName: String = ""): QuickCommand? {
        val text = clean(input, agentName)
        if (text.isEmpty()) return null
        val lower = text.lowercase()

        youtubeSearch(lower)?.let { q ->
            val url = "https://www.youtube.com/results?search_query=" + URLEncoder.encode(q, "UTF-8")
            return QuickCommand(step(AgentAction.OpenUrl(url), "Search YouTube for $q"), "Searching YouTube for $q")
        }
        alarm(lower)?.let { (h, m) ->
            return QuickCommand(
                step(AgentAction.SetAlarm(h, m, null), "Set an alarm for %02d:%02d".format(h, m)),
                "The alarm for %02d:%02d is ready in your clock app".format(h, m),
            )
        }
        settingsScreen(lower)?.let { (screen, label) ->
            return QuickCommand(step(AgentAction.OpenSystemScreen(screen), "Open $label"), "Opened $label")
        }
        DIAL.matchEntire(lower)?.let { m ->
            val number = m.groupValues[1].filter { it.isDigit() || it == '+' }
            if (number.length in 3..15) {
                return QuickCommand(step(AgentAction.Dial(number), "Open the dialer with $number"), "The dialer is ready with $number. Press call when you're ready")
            }
        }
        openApp(text)?.let { app ->
            return QuickCommand(step(AgentAction.OpenApp(app, null), "Open $app"), "Opened $app")
        }
        return null
    }

    private fun step(action: AgentAction, description: String) =
        PlanStep(action = action, description = description, declaredRisk = null, expectText = null)

    /** Drops the agent's name or a wake phrase at the start, polite words and end punctuation. */
    private fun clean(input: String, agentName: String): String {
        var t = input.trim().trimEnd('.', '!', '?', ' ')
        val prefixes = buildList {
            if (agentName.isNotBlank()) {
                add("hey ${agentName.lowercase()}"); add("ok ${agentName.lowercase()}"); add(agentName.lowercase())
            }
        }
        for (p in prefixes) {
            if (t.lowercase().startsWith(p) && (t.length == p.length || !t[p.length].isLetterOrDigit())) {
                t = t.substring(p.length).trimStart(',', ' ', '.', '!')
                break
            }
        }
        t = POLITE_START.replace(t, "")
        t = POLITE_END.replace(t, "")
        return t.trim()
    }

    private fun openApp(text: String): String? {
        OPEN_EN.matchEntire(text)?.let { return it.groupValues[2].trim().takeIf(::plausibleAppName) }
        OPEN_TE.matchEntire(text)?.let { return it.groupValues[1].trim().takeIf(::plausibleAppName) }
        return null
    }

    /** Short app-like names only; "open the chat with Rahul and send…" is a task for the planner. */
    private fun plausibleAppName(name: String): Boolean {
        val words = name.split(' ').filter { it.isNotBlank() }
        if (words.isEmpty() || words.size > 3) return false
        val lower = name.lowercase()
        return COMPOUND_HINTS.none { Regex("\\b$it\\b").containsMatchIn(lower) }
    }

    private fun youtubeSearch(lower: String): String? {
        val m = YT_SEARCH_1.matchEntire(lower) ?: YT_SEARCH_2.matchEntire(lower) ?: return null
        return m.groupValues[1].trim().trim('"', '\'').takeIf { it.isNotEmpty() && it.length <= 100 }
    }

    private fun alarm(lower: String): Pair<Int, Int>? {
        val m = ALARM.matchEntire(lower) ?: return null
        var hour = m.groupValues[1].toInt()
        val minute = m.groupValues[2].ifEmpty { "0" }.toInt()
        val half = m.groupValues[3].replace(".", "")
        if (minute > 59) return null
        when (half) {
            "am" -> { if (hour !in 1..12) return null; if (hour == 12) hour = 0 }
            "pm" -> { if (hour !in 1..12) return null; if (hour != 12) hour += 12 }
            else -> if (hour > 23) return null
        }
        return hour to minute
    }

    private fun settingsScreen(lower: String): Pair<SystemScreen, String>? {
        val m = SETTINGS.matchEntire(lower) ?: return null
        val what = m.groupValues[1].trim()
        return when (what) {
            "", "phone", "the" -> SystemScreen.SETTINGS to "Settings"
            "wifi", "wi-fi", "wi fi" -> SystemScreen.WIFI to "Wi-Fi settings"
            "bluetooth" -> SystemScreen.BLUETOOTH to "Bluetooth settings"
            "display", "brightness" -> SystemScreen.DISPLAY to "display settings"
            "sound", "volume" -> SystemScreen.SOUND to "sound settings"
            "battery" -> SystemScreen.BATTERY to "battery settings"
            "location", "gps" -> SystemScreen.LOCATION to "location settings"
            "storage" -> SystemScreen.INTERNAL_STORAGE to "storage settings"
            "accessibility" -> SystemScreen.ACCESSIBILITY to "accessibility settings"
            "date", "time", "date and time" -> SystemScreen.DATE to "date and time settings"
            else -> null
        }
    }

    private companion object {
        val POLITE_START = Regex("^(please|can you|could you|kindly)\\s+", RegexOption.IGNORE_CASE)
        val POLITE_END = Regex("[,\\s]+(please|for me|now)$", RegexOption.IGNORE_CASE)
        val OPEN_EN = Regex("^(open|launch|start|go to)\\s+(?:the\\s+)?(.+?)(?:\\s+app)?$", RegexOption.IGNORE_CASE)
        // "యూట్యూబ్ ఓపెన్ చేయి", "WhatsApp ఓపెన్ చెయ్యి", "కెమెరా తెరువు"
        val OPEN_TE = Regex("^(.+?)\\s+(?:ని\\s+)?(?:ఓపెన్\\s+(?:చేయి|చెయ్యి|చేయండి|చెయ్)|తెరువు|తెరవండి)$")
        val COMPOUND_HINTS = listOf("and", "then", "send", "message", "search", "chat", "with", "to", "for", "settings")
        val YT_SEARCH_1 = Regex("^(?:search|find)\\s+(?:on\\s+)?youtube\\s+(?:for\\s+)?(.+)$")
        val YT_SEARCH_2 = Regex("^(?:search\\s+(?:for\\s+)?|play\\s+|find\\s+)(.+?)\\s+(?:on|in)\\s+youtube$")
        val ALARM = Regex("^(?:set\\s+(?:an?\\s+)?alarm|wake me up)\\s+(?:for|at)\\s+(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm|a\\.m\\.?|p\\.m\\.?)?$")
        val SETTINGS = Regex("^(?:open|show|go to)\\s+(?:the\\s+)?(.*?)\\s*settings$")
        val DIAL = Regex("^(?:call|dial)\\s+([+\\d][\\d\\s-]{2,20})$")
    }
}
