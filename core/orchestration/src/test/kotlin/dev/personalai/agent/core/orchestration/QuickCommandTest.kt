package dev.personalai.agent.core.orchestration

import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.ai.GenerationParams
import dev.personalai.agent.core.ai.InferenceEngine
import dev.personalai.agent.core.ai.JsonActionParser
import dev.personalai.agent.core.ai.ModelDescriptor
import dev.personalai.agent.core.ai.Prompt
import dev.personalai.agent.core.ai.PromptManager
import dev.personalai.agent.core.memory.ConversationMemory
import dev.personalai.agent.core.memory.TaskHistory
import dev.personalai.agent.core.memory.TaskOutcome
import dev.personalai.agent.core.model.ActionOutcome
import dev.personalai.agent.core.model.ActionPerformer
import dev.personalai.agent.core.model.AgentAction
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.core.model.Clock
import dev.personalai.agent.core.model.ScreenReader
import dev.personalai.agent.core.model.ScreenSnapshot
import dev.personalai.agent.core.model.SystemScreen
import dev.personalai.agent.core.security.ConfirmationManager
import dev.personalai.agent.core.security.GatePreferences
import dev.personalai.agent.core.security.ProtectedScreenDetector
import dev.personalai.agent.core.security.RiskClassifier
import dev.personalai.agent.core.security.SecurityGate
import dev.personalai.agent.core.security.SensitiveDataFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickCommandRouterTest {
    private val r = QuickCommandRouter()
    private fun action(s: String) = r.route(s, "Mitra")?.step?.action

    @Test fun `open app in english`() {
        assertEquals(AgentAction.OpenApp("YouTube", null), action("Open YouTube"))
        assertEquals(AgentAction.OpenApp("WhatsApp", null), action("Mitra, open WhatsApp please"))
        assertEquals(AgentAction.OpenApp("Google Maps", null), action("hey mitra launch the Google Maps app."))
    }

    @Test fun `open app in telugu`() {
        assertEquals(AgentAction.OpenApp("యూట్యూబ్", null), action("యూట్యూబ్ ఓపెన్ చేయి"))
        assertEquals(AgentAction.OpenApp("WhatsApp", null), action("WhatsApp ఓపెన్ చెయ్యి"))
    }

    @Test fun `multi step requests go to the planner`() {
        assertNull(action("Open WhatsApp and send Rahul a message"))
        assertNull(action("open the chat with Rahul"))
        assertNull(action("what is the weather like"))
    }

    @Test fun `youtube search uses a direct link`() {
        val a = action("search YouTube for lofi music") as AgentAction.OpenUrl
        assertEquals("https://www.youtube.com/results?search_query=lofi+music", a.url)
        assertTrue(action("play telugu songs on youtube") is AgentAction.OpenUrl)
    }

    @Test fun `alarms`() {
        assertEquals(AgentAction.SetAlarm(6, 30, null), action("set an alarm for 6:30 am"))
        assertEquals(AgentAction.SetAlarm(19, 0, null), action("wake me up at 7 pm"))
        assertEquals(AgentAction.SetAlarm(0, 15, null), action("set alarm at 12.15 a.m."))
        assertNull(action("set an alarm for 13 pm"))
    }

    @Test fun `settings pages and dialer`() {
        assertEquals(AgentAction.OpenSystemScreen(SystemScreen.WIFI), action("open wifi settings"))
        assertEquals(AgentAction.OpenSystemScreen(SystemScreen.SETTINGS), action("open settings"))
        assertEquals(AgentAction.Dial("9876543210"), action("call 98765 43210"))
    }
}

class QuickCommandCoordinatorTest {
    private val now = 1_000_000L
    private val clock = Clock { now }

    private class NoModel : InferenceEngine {
        override val state = MutableStateFlow<EngineState>(EngineState.NoModel)
        var calls = 0
        override suspend fun load(model: ModelDescriptor) = Unit
        override suspend fun unload() = Unit
        override suspend fun generate(prompt: Prompt, params: GenerationParams): String { calls++; error("no model") }
    }

    /** Accessibility off: screen unknown, UI actions unavailable; intents still work. */
    private class PhoneWithoutAccessibility : ScreenReader, ActionPerformer {
        override val availability: StateFlow<Availability> = MutableStateFlow(Availability.NeedsSetup("off"))
        val performed = mutableListOf<AgentAction>()
        override suspend fun capture(): ScreenSnapshot? = null
        override suspend fun perform(action: AgentAction, screen: ScreenSnapshot?): ActionOutcome {
            performed += action; return ActionOutcome.Done
        }
    }

    @Test fun `open YouTube works with no model and accessibility off`() = runTest {
        val engine = NoModel()
        val phone = PhoneWithoutAccessibility()
        val memory = ConversationMemory(clock)
        val history = TaskHistory()
        val c = AgentCoordinator(
            engine = engine,
            planner = TaskPlanner(engine, PromptManager(), JsonActionParser()),
            screenReader = phone, performer = phone,
            gate = SecurityGate(ProtectedScreenDetector(clock), SensitiveDataFilter(), RiskClassifier()),
            detector = ProtectedScreenDetector(clock), filter = SensitiveDataFilter(),
            confirmations = ConfirmationManager(), gatePrefs = { GatePreferences() },
            verifier = ExecutionVerifier(), classifier = IntentClassifier(),
            memory = memory, history = history, clock = clock,
            scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
        )
        c.submit("Mitra, open YouTube")
        advanceTimeBy(10_000); runCurrent()
        assertEquals(listOf<AgentAction>(AgentAction.OpenApp("YouTube", null)), phone.performed)
        assertEquals(0, engine.calls)
        assertEquals("Opened YouTube, Highness.", memory.messages.value.last().text)
        assertEquals(TaskOutcome.COMPLETED, history.records.value.first().outcome)
    }
}
