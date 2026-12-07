package dev.personalai.agent.core.orchestration

import dev.personalai.agent.core.model.AgentAction
import dev.personalai.agent.core.model.Bounds
import dev.personalai.agent.core.model.ElementSelector
import dev.personalai.agent.core.model.PlanStep
import dev.personalai.agent.core.model.ScreenSnapshot
import dev.personalai.agent.core.model.UiElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExecutionVerifierTest {
    private val v = ExecutionVerifier()
    private fun s(pkg: String, vararg labels: String) =
        ScreenSnapshot(pkg, null, labels.mapIndexed { i, t -> UiElement("$i", text = t, bounds = Bounds(0, i * 10, 10, i * 10 + 10)) }, 0)

    @Test fun `expected text present verifies, absent mismatches`() {
        val step = PlanStep(AgentAction.Tap(ElementSelector(text = "Search")), "Search", expectText = "results")
        assertTrue(v.verify(step, s("a", "Search"), s("a", "12 results")) is Verification.Verified)
        assertTrue(v.verify(step, s("a", "Search"), s("a", "Search")) is Verification.Mismatch)
    }

    @Test fun `open app checks foreground package`() {
        val step = PlanStep(AgentAction.OpenApp("YouTube", "com.google.android.youtube"), "Open YouTube")
        assertTrue(v.verify(step, s("launcher"), s("com.google.android.youtube", "Home")) is Verification.Verified)
        assertTrue(v.verify(step, s("launcher"), s("launcher", "x")) is Verification.Mismatch)
    }

    @Test fun `no screen after the step is unverifiable, never verified`() {
        val step = PlanStep(AgentAction.Back, "Back")
        assertTrue(v.verify(step, s("a", "x"), null) is Verification.Unverifiable)
    }

    @Test fun `unchanged screen after a tap is a mismatch`() {
        val step = PlanStep(AgentAction.Tap(ElementSelector(elementId = "0")), "Tap")
        assertTrue(v.verify(step, s("a", "x"), s("a", "x")) is Verification.Mismatch)
        assertTrue(v.verify(step, s("a", "x"), s("a", "y")) is Verification.Verified)
    }

    @Test fun `cancel words are control intents, everything else is a task`() {
        val c = IntentClassifier()
        assertEquals(ControlIntent.CANCEL, c.classify(" Stop. "))
        assertEquals(ControlIntent.CANCEL, c.classify("ఆపు"))
        assertEquals(ControlIntent.TASK, c.classify("stop the music in Spotify"))
        assertEquals(ControlIntent.TASK, c.classify("yes"))
    }
}
