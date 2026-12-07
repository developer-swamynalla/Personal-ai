package dev.personalai.agent.core.ai

import dev.personalai.agent.core.model.Bounds
import dev.personalai.agent.core.model.ScreenSnapshot
import dev.personalai.agent.core.model.UiElement
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptManagerTest {
    private val pm = PromptManager()

    private fun el(i: Int, text: String?, clickable: Boolean = false) =
        UiElement(id = "$i", text = text, clickable = clickable, bounds = Bounds(0, i, 10, i + 10))

    @Test fun `screen json keeps only labelled or interactive elements and caps count`() {
        val elements = (0 until 100).map { el(it, "Item $it") } + el(200, null) // unlabelled, non-interactive
        val json = Json.parseToJsonElement(pm.compactScreenJson(ScreenSnapshot("com.app", "Home", elements, 0))) as JsonObject
        assertEquals(PromptManager.MAX_ELEMENTS, json["elements"]!!.jsonArray.size)
        assertTrue(json.containsKey("omitted"))
    }

    @Test fun `prompt has system first and the request last with bounded history`() {
        val history = (1..20).map { ChatTurn(Role.USER, "t$it") }
        val p = pm.planningPrompt("open youtube", history, null, emptyList())
        assertEquals(Role.SYSTEM, p.turns.first().role)
        assertTrue(p.turns.last().content.contains("open youtube"))
        assertEquals(1 + PromptManager.MAX_HISTORY_TURNS + 1, p.turns.size)
        assertTrue(p.turns.last().content.contains("unavailable"))
    }
}
