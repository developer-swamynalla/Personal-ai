package dev.personalai.agent.core.llm

import dev.personalai.agent.core.ai.ChatTurn
import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.ai.GenerationParams
import dev.personalai.agent.core.ai.InferenceUnavailableException
import dev.personalai.agent.core.ai.ModelDescriptor
import dev.personalai.agent.core.ai.ModelFormat
import dev.personalai.agent.core.ai.Prompt
import dev.personalai.agent.core.ai.Role
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Test double for the native layer: records calls; generation blocks until cancelled when asked to. */
private class FakeBackend(private val reply: String = """{"type":"answer","message":"hi"}""") : LlamaBackend {
    var loadFails = false
    var blockUntilCancelled = false
    val cancelled = AtomicBoolean(false)
    var freed = 0
    var lastGrammar: String? = null
    var lastRoles: List<String> = emptyList()
    private val cancelLatch = CountDownLatch(1)

    override fun load(path: String, contextTokens: Int, threads: Int): Long {
        if (loadFails) throw IllegalStateException("The model file could not be loaded.")
        return 42
    }
    override fun free(handle: Long) { freed++ }
    override fun cancel(handle: Long) { cancelled.set(true); cancelLatch.countDown() }
    override fun generate(handle: Long, roles: Array<String>, contents: Array<String>, grammar: String?, maxTokens: Int, temperature: Float, topP: Float, seed: Int): String? {
        lastGrammar = grammar
        lastRoles = roles.toList()
        if (blockUntilCancelled) {
            cancelLatch.await(10, TimeUnit.SECONDS)
            return null
        }
        return reply
    }
    override fun lastStats(handle: Long) = longArrayOf(10, 5, 100, 500)
}

class LlamaCppEngineTest {
    private val gguf = ModelDescriptor("m", "M", "m.gguf", "/m.gguf", ModelFormat.GGUF, 1, true)
    private val prompt = Prompt(listOf(ChatTurn(Role.SYSTEM, "s"), ChatTurn(Role.USER, "u")))

    @Test fun `load then generate returns text, uses JSON grammar and records stats`() = runBlocking {
        val b = FakeBackend()
        val e = LlamaCppEngine(b, Dispatchers.IO)
        e.load(gguf)
        assertEquals(EngineState.Ready(gguf), e.state.value)
        assertEquals("""{"type":"answer","message":"hi"}""", e.generate(prompt))
        assertEquals(JsonGrammar.OBJECT, b.lastGrammar)
        assertEquals(listOf("system", "user"), b.lastRoles)
        assertEquals(10.0, e.lastStats.value!!.generationTokensPerSecond, 0.001)
        assertEquals(EngineState.Ready(gguf), e.state.value)
    }

    @Test fun `generating without a model is refused`() = runBlocking {
        val e = LlamaCppEngine(FakeBackend(), Dispatchers.IO)
        assertTrue(runCatching { e.generate(prompt) }.exceptionOrNull() is InferenceUnavailableException)
    }

    @Test fun `non gguf models are refused with an explanation`() = runBlocking {
        val e = LlamaCppEngine(FakeBackend(), Dispatchers.IO)
        e.load(gguf.copy(fileName = "g.task", format = ModelFormat.MEDIAPIPE_TASK))
        assertTrue(e.state.value is EngineState.Error)
    }

    @Test fun `load failure becomes an error state`() = runBlocking {
        val b = FakeBackend().apply { loadFails = true }
        val e = LlamaCppEngine(b, Dispatchers.IO)
        e.load(gguf)
        assertTrue(e.state.value is EngineState.Error)
    }

    @Test fun `cancelling the caller cancels native generation`() = runBlocking {
        val b = FakeBackend().apply { blockUntilCancelled = true }
        val e = LlamaCppEngine(b, Dispatchers.IO)
        e.load(gguf)
        val job = async { runCatching { e.generate(prompt) } }
        delay(200)
        job.cancel()
        job.join()
        assertTrue(b.cancelled.get())
        assertEquals(EngineState.Ready(gguf), e.state.value)
    }

    @Test fun `plain text mode passes no grammar`() = runBlocking {
        val b = FakeBackend()
        val e = LlamaCppEngine(b, Dispatchers.IO)
        e.load(gguf)
        e.generate(prompt, GenerationParams(jsonMode = false))
        assertEquals(null, b.lastGrammar)
    }

    @Test fun `unload frees the session`() = runBlocking {
        val b = FakeBackend()
        val e = LlamaCppEngine(b, Dispatchers.IO)
        e.load(gguf)
        e.unload()
        assertEquals(1, b.freed)
        assertEquals(EngineState.NoModel, e.state.value)
    }
}
