package dev.personalai.agent.core.voice

import dev.personalai.agent.core.memory.Author
import dev.personalai.agent.core.memory.ConversationMemory
import dev.personalai.agent.core.memory.ConversationMessage
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.core.model.Clock
import dev.personalai.agent.core.security.SensitiveDataFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandProcessorTest {
    private val p = VoiceCommandProcessor()

    @Test fun stripsEnglishWakePhrase() {
        assertEquals("open YouTube and search lo-fi music", p.toRequest("Hey assistant, open YouTube and search lo-fi music"))
        assertEquals("set an alarm for 6", p.toRequest("OK assistant please set an alarm for 6"))
    }

    @Test fun stripsTeluguWakePhrase() {
        assertEquals("వాట్సాప్ ఓపెన్ చేయి", p.toRequest("హే అసిస్టెంట్ వాట్సాప్ ఓపెన్ చేయి"))
    }

    @Test fun keepsTextWithoutWakePhrase() {
        assertEquals("Open Settings", p.toRequest("  Open Settings "))
    }

    @Test fun wakePhraseAloneIsNothing() {
        assertNull(p.toRequest("Hey assistant."))
        assertNull(p.toRequest("   "))
    }

    @Test fun doesNotStripWordsThatOnlyStartLikeTheWakePhrase() {
        assertEquals("hey agents are useful", p.toRequest("hey agents are useful"))
    }
}

class SpokenReplyTest {
    private val s = SpokenReply(SensitiveDataFilter())

    @Test fun neverReadsOutNumbersOrEmails() {
        val out = s.prepare("Your code is 123456 and I mailed a@b.com")!!
        assertFalse(out.contains("123456"))
        assertFalse(out.contains("a@b.com"))
        assertTrue(out.contains("a number"))
    }

    @Test fun capsLongReplies() {
        val out = s.prepare("word ".repeat(300))!!
        assertTrue(out.length <= SpokenReply.MAX_CHARS + 30)
        assertTrue(out.endsWith("The rest is on screen."))
    }

    @Test fun emptyAfterCleanupIsNull() {
        assertNull(s.prepare("**  **"))
    }
}

private class FakeInput : SpeechInput {
    override val state: StateFlow<ListeningState> = MutableStateFlow(ListeningState.Idle)
    var started: VoiceLanguage? = null
    var resets = 0
    override suspend fun availability(language: VoiceLanguage) = Availability.Available
    override fun startListening(language: VoiceLanguage) { started = language }
    override fun stopListening() {}
    override fun reset() { resets++ }
}

private class FakeOutput : SpeechOutput {
    val spoken = mutableListOf<Pair<String, VoiceLanguage>>()
    var stops = 0
    override suspend fun availability(language: VoiceLanguage) = Availability.Available
    override suspend fun speak(text: String, language: VoiceLanguage): Boolean { spoken += text to language; return true }
    override fun stop() { stops++ }
}

class VoiceCommandManagerTest {
    private var now = 1_000L
    private val clock = Clock { now }
    private val memory = ConversationMemory(clock)
    private val input = FakeInput()
    private val output = FakeOutput()
    private val manager = VoiceCommandManager(input, output, VoiceCommandProcessor(), SpokenReply(SensitiveDataFilter()), memory, clock)

    @Test fun transcriptGoesToAgentWithoutWakePhrase() {
        val submitted = mutableListOf<String>()
        val result = manager.handleTranscript("Hey assistant open Settings") { submitted += it; true }
        assertEquals("open Settings", result)
        assertEquals(listOf("open Settings"), submitted)
        assertEquals(1, input.resets)
    }

    @Test fun emptyTranscriptIsNotSubmitted() {
        var called = false
        assertNull(manager.handleTranscript("hey assistant") { called = true; true })
        assertFalse(called)
    }

    @Test fun listeningStopsOwnSpeechFirst() {
        manager.startListening(VoiceLanguage.TELUGU)
        assertEquals(1, output.stops)
        assertEquals(VoiceLanguage.TELUGU, input.started)
    }

    @Test fun speaksOnlyNewAgentMessagesWhenEnabled() = runTest {
        memory.add(Author.AGENT, "old reply")
        now = 2_000L
        val enabled = MutableStateFlow(true)
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        manager.startSpeaking(scope, enabled) { VoiceLanguage.ENGLISH }
        runCurrent()
        memory.add(Author.USER, "do it")
        memory.add(Author.AGENT, "Done. Code 445566 sent.")
        runCurrent()
        assertEquals(1, output.spoken.size)
        assertFalse(output.spoken[0].first.contains("445566"))

        enabled.value = false
        runCurrent()
        memory.add(Author.AGENT, "quiet now")
        runCurrent()
        assertEquals(1, output.spoken.size)
        scope.cancel()
    }

    @Test fun restoredHistoryIsNotReadAloud() = runTest {
        now = 5_000L
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        manager.startSpeaking(scope, MutableStateFlow(true)) { VoiceLanguage.ENGLISH }
        runCurrent()
        memory.restore(listOf(ConversationMessage(1, Author.AGENT, "from yesterday", 100)))
        runCurrent()
        assertTrue(output.spoken.isEmpty())
        scope.cancel()
    }
}
