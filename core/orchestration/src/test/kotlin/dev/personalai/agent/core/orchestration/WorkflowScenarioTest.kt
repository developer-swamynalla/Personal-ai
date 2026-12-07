package dev.personalai.agent.core.orchestration

import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.ai.GenerationParams
import dev.personalai.agent.core.ai.InferenceEngine
import dev.personalai.agent.core.ai.JsonActionParser
import dev.personalai.agent.core.ai.ModelDescriptor
import dev.personalai.agent.core.ai.ModelFormat
import dev.personalai.agent.core.ai.Prompt
import dev.personalai.agent.core.ai.PromptManager
import dev.personalai.agent.core.memory.Author
import dev.personalai.agent.core.memory.ConversationMemory
import dev.personalai.agent.core.memory.TaskHistory
import dev.personalai.agent.core.memory.TaskOutcome
import dev.personalai.agent.core.model.ActionOutcome
import dev.personalai.agent.core.model.ActionPerformer
import dev.personalai.agent.core.model.AgentAction
import dev.personalai.agent.core.model.AppCatalog
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.core.model.Bounds
import dev.personalai.agent.core.model.Clock
import dev.personalai.agent.core.model.ElementType
import dev.personalai.agent.core.model.LaunchableApp
import dev.personalai.agent.core.model.ScreenReader
import dev.personalai.agent.core.model.ScreenSnapshot
import dev.personalai.agent.core.model.UiElement
import dev.personalai.agent.core.model.WindowProtection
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
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/*
 * End-to-end workflow scenarios. The model is a scripted test double (its replies are the
 * plans a real model would produce); everything else is the production code path: prompt
 * building, JSON parsing, the security gate, confirmations, verification and memory.
 */

private class Script(private val replies: MutableList<String>) : InferenceEngine {
    private val model = ModelDescriptor("m", "Test", "m.gguf", "/m.gguf", ModelFormat.GGUF, 1, true)
    override val state = MutableStateFlow<EngineState>(EngineState.Ready(model))
    val prompts = mutableListOf<Prompt>()
    override suspend fun load(model: ModelDescriptor) = Unit
    override suspend fun unload() = Unit
    override suspend fun generate(prompt: Prompt, params: GenerationParams): String {
        prompts += prompt
        return replies.removeFirst()
    }
    fun lastUserText() = prompts.last().turns.last().content
}

private class Phone(var screen: ScreenSnapshot?, private val now: () -> Long) : ScreenReader, ActionPerformer {
    override val availability: StateFlow<Availability> = MutableStateFlow(Availability.Available)
    val performed = mutableListOf<AgentAction>()
    var react: (AgentAction, ScreenSnapshot?) -> ScreenSnapshot? = { _, s -> s }
    override suspend fun capture() = screen?.copy(capturedAtMillis = now())
    override suspend fun perform(action: AgentAction, screen: ScreenSnapshot?): ActionOutcome {
        performed += action
        this.screen = react(action, this.screen)
        return ActionOutcome.Done
    }
}

private fun node(id: String, text: String?, type: ElementType = ElementType.BUTTON, editable: Boolean = false, desc: String? = null) =
    UiElement(id = id, text = text, contentDescription = desc, type = type, clickable = true, editable = editable, bounds = Bounds(0, 0, 100, 40))

class WorkflowScenarioTest {
    private var now = 9_000_000L
    private val clock = Clock { now }
    private fun screen(pkg: String, vararg e: UiElement) = ScreenSnapshot(pkg, null, e.toList(), now, WindowProtection.NOT_PROTECTED)
    private fun TestScope.settle() { advanceTimeBy(10_000); runCurrent() }

    private val apps = AppCatalog {
        listOf(
            LaunchableApp("WhatsApp", "com.whatsapp"),
            LaunchableApp("YouTube", "com.google.android.youtube"),
            LaunchableApp("PhonePe", "com.phonepe.app"),
            LaunchableApp("Google Pay", "com.google.android.apps.nbu.paisa.user"),
        )
    }

    private fun TestScope.agent(
        engine: InferenceEngine,
        phone: Phone,
        memory: ConversationMemory = ConversationMemory(clock),
        preparer: ModelPreparer = ModelPreparer.None,
        journal: dev.personalai.agent.core.memory.TaskJournal = dev.personalai.agent.core.memory.TaskJournal.None,
    ) =
        AgentCoordinator(
            engine = engine,
            planner = TaskPlanner(engine, PromptManager(), JsonActionParser()),
            screenReader = phone,
            performer = phone,
            gate = SecurityGate(ProtectedScreenDetector(clock), SensitiveDataFilter(), RiskClassifier()),
            detector = ProtectedScreenDetector(clock),
            filter = SensitiveDataFilter(),
            confirmations = conf,
            gatePrefs = { GatePreferences() },
            verifier = ExecutionVerifier(),
            classifier = IntentClassifier(),
            memory = memory,
            history = history,
            clock = clock,
            scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
            apps = apps,
            modelPreparer = preparer,
            journal = journal,
        )

    private val conf = ConfirmationManager()
    private val history = TaskHistory()

    @Test fun `YouTube search runs open, tap, type and search with approval for typing`() = runTest {
        val home = screen("com.android.launcher", node("0", "YouTube"))
        val ytHome = screen("com.google.android.youtube", node("0", null, desc = "Search"), node("1", "Home"))
        val ytSearch = screen("com.google.android.youtube", node("0", null, ElementType.TEXT_FIELD, editable = true), node("1", null, desc = "Search"))
        val results = screen("com.google.android.youtube", node("0", "lofi hip hop radio"), node("1", "Filters"))
        val engine = Script(
            mutableListOf(
                """{"type":"plan","goal":"Search YouTube for lofi music","outline":["Open YouTube","Open search","Type query","Run search"],"steps":[{"action":"open_app","app":"YouTube","description":"Open YouTube"}]}""",
                """{"type":"plan","steps":[{"action":"tap","target":{"id":"0"},"description":"Open search"}]}""",
                """{"type":"plan","steps":[{"action":"type_text","target":{"id":"0"},"text":"lofi music","description":"Type the search"},{"action":"tap","target":{"id":"1"},"description":"Run the search","expect":"lofi"}]}""",
                """{"type":"done","summary":"Showing YouTube results for lofi music."}""",
            ),
        )
        val phone = Phone(home) { now }
        phone.react = { a, s ->
            when {
                a is AgentAction.OpenApp -> ytHome
                a is AgentAction.Tap && s == ytHome -> ytSearch
                a is AgentAction.TypeText -> ytSearch.copy(elements = ytSearch.elements.map { if (it.id == "0") it.copy(text = a.text) else it })
                a is AgentAction.Tap -> results
                else -> s
            }
        }
        val memory = ConversationMemory(clock)
        val c = agent(engine, phone, memory)
        c.submit("Open YouTube and search for lofi music")
        settle()

        // The first prompt lists installed apps, without payment apps.
        val first = engine.prompts.first().turns.last().content
        assertTrue(first.contains("<apps>WhatsApp, YouTube</apps>"))
        assertFalse(first.contains("PhonePe"))
        assertFalse(first.contains("Google Pay"))

        // Typing is MEDIUM risk: waits for approval with nothing typed yet.
        assertEquals(TaskPhase.AWAITING_CONFIRMATION, c.state.value.phase)
        assertEquals(2, phone.performed.size)
        conf.approve(conf.requests.value.single().id)
        settle()

        assertEquals(TaskPhase.IDLE, c.state.value.phase)
        assertEquals(4, phone.performed.size)
        assertEquals(results, phone.screen)
        assertEquals(TaskOutcome.COMPLETED, history.records.value.first().outcome)
        assertEquals("Showing YouTube results for lofi music.", memory.messages.value.last().text)
        // Later rounds don't repeat the app list.
        assertFalse(engine.prompts.last().turns.last().content.contains("<apps>"))
    }

    @Test fun `answer to a clarification continues the same task`() = runTest {
        val chats = screen("com.whatsapp", node("0", "Rahul Kumar"), node("1", "Rahul Sharma"))
        val engine = Script(
            mutableListOf(
                """{"type":"plan","goal":"Message Rahul","steps":[{"action":"open_app","app":"WhatsApp","description":"Open WhatsApp"}]}""",
                """{"type":"clarify","question":"There are two chats named Rahul: Rahul Kumar and Rahul Sharma. Which one?"}""",
                """{"type":"done","summary":"Opened the chat with Rahul Sharma."}""",
            ),
        )
        val phone = Phone(screen("com.android.launcher", node("0", "WhatsApp"))) { now }
        phone.react = { _, _ -> chats }
        val memory = ConversationMemory(clock)
        val c = agent(engine, phone, memory)

        c.submit("Open WhatsApp and message Rahul")
        settle()
        assertTrue(c.awaitingAnswer)
        assertEquals(TaskOutcome.NEEDS_INPUT, history.records.value.first().outcome)

        c.submit("Rahul Sharma")
        settle()
        val prompt = engine.lastUserText()
        assertTrue(prompt.contains("USER REQUEST: Open WhatsApp and message Rahul"))
        assertTrue(prompt.contains("User answered: Rahul Sharma"))
        // Steps from before the question are carried over, so WhatsApp isn't opened twice.
        assertTrue(prompt.contains("STEPS ALREADY DONE:"))
        assertTrue(prompt.contains("Open WhatsApp"))
        assertEquals(1, phone.performed.size)
        assertFalse(c.awaitingAnswer)
        assertEquals("Open WhatsApp and message Rahul", history.records.value.first().goal)
        assertEquals(TaskOutcome.COMPLETED, history.records.value.first().outcome)
    }

    @Test fun `a late answer starts a new task instead`() = runTest {
        val engine = Script(
            mutableListOf(
                """{"type":"clarify","question":"Which alarm time?"}""",
                """{"type":"answer","message":"Hello!"}""",
            ),
        )
        val c = agent(engine, Phone(null) { now })
        c.submit("Set an alarm")
        settle()
        assertTrue(c.awaitingAnswer)
        now += 6 * 60_000
        c.submit("hello")
        settle()
        val prompt = engine.lastUserText()
        assertTrue(prompt.startsWith("USER REQUEST: hello"))
        assertFalse(prompt.contains("User answered"))
    }

    @Test fun `stop clears a pending question`() = runTest {
        val engine = Script(mutableListOf("""{"type":"clarify","question":"Which Rahul?"}"""))
        val c = agent(engine, Phone(null) { now })
        c.submit("Message Rahul")
        settle()
        assertTrue(c.awaitingAnswer)
        c.submit("stop")
        assertFalse(c.awaitingAnswer)
    }

    @Test fun `asking mid-plan keeps the earlier steps`() = runTest {
        val engine = Script(
            mutableListOf(
                """{"type":"plan","steps":[{"action":"open_app","app":"WhatsApp","description":"Open WhatsApp"},{"action":"ask_user","question":"What should the message say?","description":"Ask for text"}]}""",
                """{"type":"done","summary":"ok"}""",
            ),
        )
        val phone = Phone(screen("com.android.launcher", node("0", "WhatsApp"))) { now }
        phone.react = { _, _ -> screen("com.whatsapp", node("0", "Chats")) }
        val memory = ConversationMemory(clock)
        val c = agent(engine, phone, memory)
        c.submit("Message Rahul")
        settle()
        assertEquals("What should the message say?", memory.messages.value.last { it.author == Author.AGENT }.text)
        c.submit("I will call tomorrow")
        settle()
        assertTrue(engine.lastUserText().contains("Open WhatsApp ->"))
    }

    @Test fun `task is journaled while running and the model is prepared first`() = runTest {
        val engine = Script(mutableListOf("{\"type\":\"clarify\",\"question\":\"Which one?\"}"))
        val events = mutableListOf<String>()
        val journal = object : dev.personalai.agent.core.memory.TaskJournal {
            override fun begin(goal: String) { events += "begin:$goal" }
            override fun end() { events += "end" }
            override fun interrupted(): String? = null
            override fun clear() = Unit
        }
        val c = agent(engine, Phone(null) { now }, preparer = { events += "prepare" }, journal = journal)
        c.submit("Remind me to ring 9876543210")
        settle()
        assertEquals(listOf("begin:Remind me to ring [number]", "prepare", "end"), events)
    }
}
