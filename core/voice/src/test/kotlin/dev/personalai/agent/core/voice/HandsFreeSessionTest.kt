package dev.personalai.agent.core.voice

import dev.personalai.agent.core.memory.ConversationMemory
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.core.model.Clock
import dev.personalai.agent.core.model.RiskLevel
import dev.personalai.agent.core.orchestration.AgentRunState
import dev.personalai.agent.core.orchestration.TaskPhase
import dev.personalai.agent.core.security.ConfirmationManager
import dev.personalai.agent.core.security.ConfirmationRequest
import dev.personalai.agent.core.security.ConfirmationResult
import dev.personalai.agent.core.security.SensitiveDataFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YesNoTest {
    @Test fun `answers`() {
        assertEquals(true, YesNo.classify("Yes"))
        assertEquals(true, YesNo.classify("yes please"))
        assertEquals(true, YesNo.classify("అవును"))
        assertEquals(false, YesNo.classify("No."))
        assertEquals(false, YesNo.classify("వద్దు"))
        assertNull(YesNo.classify("yes no"))
        assertNull(YesNo.classify("what is the time right now in London"))
        assertNull(YesNo.classify(""))
    }
}

/** Recognizer double: each startListening yields the next scripted phrase (null = silence). */
private class ScriptedEars(private val phrases: MutableList<String?>) : SpeechInput {
    override val state = MutableStateFlow<ListeningState>(ListeningState.Idle)
    override suspend fun availability(language: VoiceLanguage) = Availability.Available
    override fun startListening(language: VoiceLanguage) {
        val p = if (phrases.isEmpty()) null else phrases.removeFirst()
        state.value = if (p == null) ListeningState.Error("silence") else ListeningState.Heard(p)
    }
    override fun stopListening() {}
    override fun reset() { state.value = ListeningState.Idle }
}

private class Mouth : SpeechOutput {
    val said = mutableListOf<String>()
    override suspend fun availability(language: VoiceLanguage) = Availability.Available
    override suspend fun speak(text: String, language: VoiceLanguage): Boolean { said += text; return true }
    override fun stop() {}
}

private class Wake : WakeWordDetector {
    var listening = false
    private var cb: (() -> Unit)? = null
    override suspend fun availability() = Availability.Available
    override fun start(onWake: () -> Unit) { listening = true; cb = onWake }
    override fun stop() { listening = false; cb = null }
    fun hear() { cb?.invoke() }
}

class HandsFreeSessionTest {
    private val clock = Clock { 0L }

    private fun session(
        ears: ScriptedEars, mouth: Mouth, wake: Wake, conf: ConfirmationManager,
        run: MutableStateFlow<AgentRunState>, submitted: MutableList<String>,
    ): HandsFreeSession {
        val memory = ConversationMemory(clock)
        val voice = VoiceCommandManager(ears, mouth, VoiceCommandProcessor(), SpokenReply(SensitiveDataFilter()), memory, clock)
        return HandsFreeSession(
            wake, ears, mouth, voice, conf, run,
            submit = { submitted += it; run.value = AgentRunState(phase = TaskPhase.EXECUTING); true },
            language = { VoiceLanguage.ENGLISH }, honorific = { "Highness" },
        )
    }

    @Test fun `wake word, greeting, command submitted, wake word resumes`() = runTest {
        val ears = ScriptedEars(mutableListOf("open YouTube"))
        val mouth = Mouth(); val wake = Wake(); val conf = ConfirmationManager()
        val run = MutableStateFlow(AgentRunState())
        val submitted = mutableListOf<String>()
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        scope.launch { session(ears, mouth, wake, conf, run, submitted).run() }
        runCurrent()
        assertTrue(wake.listening)
        wake.hear(); runCurrent()
        assertFalse("mic released for the command", wake.listening)
        assertEquals("Tell me, Highness.", mouth.said.first())
        assertEquals(listOf("open YouTube"), submitted)
        run.value = AgentRunState() // task finished
        advanceTimeBy(1_000); runCurrent()
        assertTrue("listening for the wake word again", wake.listening)
        scope.cancel()
    }

    @Test fun `approval by voice yes`() = runTest {
        val ears = ScriptedEars(mutableListOf("send Rahul I will call tomorrow", "yes"))
        val mouth = Mouth(); val wake = Wake(); val conf = ConfirmationManager()
        val run = MutableStateFlow(AgentRunState())
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        val s = session(ears, mouth, wake, conf, run, mutableListOf())
        scope.launch { s.handleOneCommand() }
        runCurrent()
        val answer = scope.async { conf.request(ConfirmationRequest(title = "Send message", detail = "Send \"I will call tomorrow\" to Rahul", risk = RiskLevel.HIGH, reason = "sends")) }
        runCurrent()
        assertEquals(ConfirmationResult.APPROVED, answer.await())
        assertTrue(mouth.said.any { it.startsWith("Highness, shall I send message?") })
        scope.cancel()
    }

    @Test fun `unclear answers never approve`() = runTest {
        val ears = ScriptedEars(mutableListOf("delete my photos", "hmm what", null))
        val mouth = Mouth(); val wake = Wake(); val conf = ConfirmationManager()
        val run = MutableStateFlow(AgentRunState())
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        scope.launch { session(ears, mouth, wake, conf, run, mutableListOf()).handleOneCommand() }
        runCurrent()
        val answer = scope.async { conf.request(ConfirmationRequest(title = "Delete photos", detail = "Delete 3 photos", risk = RiskLevel.HIGH, reason = "deletes")) }
        advanceTimeBy(1_000); runCurrent()
        assertEquals(ConfirmationResult.REJECTED, answer.await())
        scope.cancel()
    }

    @Test fun `silence after wake is handled`() = runTest {
        val ears = ScriptedEars(mutableListOf(null))
        val mouth = Mouth(); val wake = Wake(); val conf = ConfirmationManager()
        val submitted = mutableListOf<String>()
        session(ears, mouth, wake, conf, MutableStateFlow(AgentRunState()), submitted).handleOneCommand()
        assertTrue(submitted.isEmpty())
        assertEquals("Sorry, I didn't catch that.", mouth.said.last())
    }
}
