package dev.personalai.agent.core.ai

import dev.personalai.agent.core.model.AgentAction
import dev.personalai.agent.core.model.PlannerOutput
import dev.personalai.agent.core.model.RiskLevel
import dev.personalai.agent.core.model.SystemScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class JsonActionParserTest {
    private val parser = JsonActionParser()

    private fun expectError(raw: String) {
        try {
            parser.parse(raw); fail("expected PlanParseException for: $raw")
        } catch (_: PlanParseException) {
        }
    }

    @Test fun `parses a plan wrapped in prose and code fences`() {
        val raw = """
            Sure! Here is the plan:
            ```json
            {"type":"plan","goal":"Message Rahul","outline":["Open WhatsApp","Find Rahul"],
             "steps":[{"action":"open_app","app":"WhatsApp","package":"com.whatsapp","description":"Open WhatsApp"},
                      {"action":"tap","target":{"id":"0.2"},"description":"Open Rahul's chat","expect":"Rahul"},
                      {"action":"type_text","target":{"id":"0.5"},"text":"I will call {you} tomorrow","risk":"medium"}]}
            ```
        """.trimIndent()
        val plan = parser.parse(raw) as PlannerOutput.Plan
        assertEquals("Message Rahul", plan.goal)
        assertEquals(listOf("Open WhatsApp", "Find Rahul"), plan.outline)
        assertEquals(AgentAction.OpenApp("WhatsApp", "com.whatsapp"), plan.steps[0].action)
        assertEquals("Rahul", plan.steps[1].expectText)
        val type = plan.steps[2].action as AgentAction.TypeText
        assertEquals("I will call {you} tomorrow", type.text)
        assertEquals(RiskLevel.MEDIUM, plan.steps[2].declaredRisk)
    }

    @Test fun `parses clarify answer and done`() {
        assertEquals(PlannerOutput.Clarification("Which Rahul?"), parser.parse("""{"type":"clarify","question":"Which Rahul?"}"""))
        assertEquals(PlannerOutput.Answer("42"), parser.parse("""{"type":"answer","message":"42"}"""))
        assertEquals(PlannerOutput.Done("Sent."), parser.parse("""{"type":"done","summary":"Sent."}"""))
    }

    @Test fun `parses settings and alarm actions`() {
        val plan = parser.parse(
            """{"type":"plan","steps":[{"action":"open_settings","screen":"wifi"},{"action":"set_alarm","hour":6,"minute":30}]}""",
        ) as PlannerOutput.Plan
        assertEquals(AgentAction.OpenSystemScreen(SystemScreen.WIFI), plan.steps[0].action)
        assertEquals(AgentAction.SetAlarm(6, 30, null), plan.steps[1].action)
    }

    @Test fun `rejects unknown actions instead of guessing`() {
        expectError("""{"type":"plan","steps":[{"action":"pay_upi","amount":100}]}""")
        expectError("""{"type":"plan","steps":[{"action":"tap"}]}""")
        expectError("""{"type":"plan","steps":[{"action":"tap","target":{}}]}""")
        expectError("""{"type":"plan","steps":[]}""")
        expectError("""{"type":"plan","steps":[{"action":"set_alarm","hour":25}]}""")
        expectError("""{"type":"plan","steps":[{"action":"open_settings","screen":"developer_options"}]}""")
        expectError("""{"steps":[]}""")
        expectError("no json here")
        expectError("""{"type":"plan","steps":[{"action":"open_app"""")
    }

    @Test fun `invalid package names are dropped`() {
        val plan = parser.parse("""{"type":"plan","steps":[{"action":"open_app","app":"YouTube","package":"not a package"}]}""") as PlannerOutput.Plan
        assertEquals(AgentAction.OpenApp("YouTube", null), plan.steps[0].action)
    }

    @Test fun `caps step count and wait duration`() {
        val many = (1..13).joinToString(",") { """{"action":"back"}""" }
        expectError("""{"type":"plan","steps":[$many]}""")
        val plan = parser.parse("""{"type":"plan","steps":[{"action":"wait","millis":999999}]}""") as PlannerOutput.Plan
        assertEquals(AgentAction.Wait(JsonActionParser.MAX_WAIT_MILLIS), plan.steps[0].action)
    }

    @Test fun `extractor handles braces inside strings`() {
        val obj = parser.extractJsonObject("""x {"a":"}{","b":{"c":1}} y""")
        assertEquals("""{"a":"}{","b":{"c":1}}""", obj)
        assertTrue(parser.extractJsonObject("nothing") == null)
    }
}
