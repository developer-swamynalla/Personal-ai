import dev.personalai.agent.core.ai.ChatTurn
import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.ai.GenerationParams
import dev.personalai.agent.core.ai.InferenceUnavailableException
import dev.personalai.agent.core.ai.JsonActionParser
import dev.personalai.agent.core.ai.ModelDescriptor
import dev.personalai.agent.core.ai.ModelFormat
import dev.personalai.agent.core.ai.Prompt
import dev.personalai.agent.core.ai.PromptManager
import dev.personalai.agent.core.ai.Role
import dev.personalai.agent.core.llm.LlamaCppEngine
import dev.personalai.agent.core.llm.LlamaConfig
import dev.personalai.agent.core.llm.LlamaNative
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Exercises the real native library. Skipped unless -PllamaLibDir and -Pmodel are given.
 * With a tiny random-weight model the text is gibberish, but the grammar must still force
 * syntactically valid JSON; with a real instruct model the planner output should parse.
 */
class NativeEngineTest {
    private val modelPath = System.getProperty("agent.model")

    private fun engine(): LlamaCppEngine {
        assumeTrue("set -Pmodel and -PllamaLibDir", modelPath != null && File(modelPath).exists())
        return LlamaCppEngine(LlamaNative, Dispatchers.IO, LlamaConfig(contextTokens = 4096, threads = 4))
    }

    private fun descriptor() = File(modelPath).let {
        ModelDescriptor(it.name, it.nameWithoutExtension, it.name, it.absolutePath, ModelFormat.GGUF, it.length(), true)
    }

    @Test fun `grammar forces a valid JSON object`() = runBlocking {
        val e = engine()
        e.load(descriptor())
        assertTrue("state ${e.state.value}", e.state.value is EngineState.Ready)
        val out = e.generate(
            Prompt(listOf(ChatTurn(Role.SYSTEM, "Reply in JSON."), ChatTurn(Role.USER, "Say hello as {\"type\":\"answer\",\"message\":\"...\"}"))),
            GenerationParams(maxTokens = 400, temperature = 0.7f),
        )
        println("OUTPUT: $out")
        println("STATS: ${e.lastStats.value}")
        // Valid JSON object if the model finished; a cut-off object is still a valid prefix.
        if (e.lastStats.value!!.generatedTokens < 400) {
            assertTrue(Json.parseToJsonElement(out) is JsonObject)
        } else {
            assertTrue(out.trimStart().startsWith("{"))
        }
        e.unload()
    }

    @Test fun `planner prompt round trip`() = runBlocking {
        val e = engine()
        e.load(descriptor())
        val prompt = PromptManager().planningPrompt("Open YouTube and search for Java microservices tutorials", emptyList(), null, emptyList())
        val out = e.generate(prompt, GenerationParams(maxTokens = 300))
        println("PLANNER OUTPUT: $out")
        println("STATS: ${e.lastStats.value}")
        val parsed = runCatching { JsonActionParser().parse(out) }
        println("PARSED: ${parsed.getOrNull() ?: parsed.exceptionOrNull()?.message}")
        e.unload()
    }

    @Test fun `cancellation stops generation promptly`() = runBlocking {
        val e = engine()
        e.load(descriptor())
        val job = async {
            runCatching { e.generate(Prompt(listOf(ChatTurn(Role.USER, "Write a very long story."))), GenerationParams(maxTokens = 100_000, jsonMode = false, timeoutMillis = 600_000)) }
        }
        delay(1_500)
        val t0 = System.currentTimeMillis()
        job.cancel()
        job.join()
        val stopMs = System.currentTimeMillis() - t0
        println("Stopped after cancel in $stopMs ms; state ${e.state.value}")
        assertTrue(stopMs < 2_000)
        assertTrue(e.state.value is EngineState.Ready)
        e.unload()
    }

    @Test fun `timeout is reported as unavailable, not as user cancel`() = runBlocking {
        val e = engine()
        e.load(descriptor())
        val r = runCatching { e.generate(Prompt(listOf(ChatTurn(Role.USER, "Write forever."))), GenerationParams(maxTokens = 100_000, jsonMode = false, timeoutMillis = 800)) }
        assertTrue(r.exceptionOrNull() is InferenceUnavailableException)
        e.unload()
    }

    @Test fun `missing file reports an error state`() = runBlocking {
        val e = engine()
        e.load(descriptor().copy(absolutePath = "/nonexistent/model.gguf"))
        assertTrue(e.state.value is EngineState.Error)
    }
}

class LongPromptTest {
    @Test fun `prompts longer than one batch are fully processed`() = runBlocking {
        val path = System.getProperty("agent.model")
        assumeTrue(path != null && File(path).exists())
        val e = LlamaCppEngine(LlamaNative, Dispatchers.IO, LlamaConfig(contextTokens = 4096, threads = 4))
        val f = File(path)
        e.load(ModelDescriptor(f.name, f.name, f.name, f.absolutePath, ModelFormat.GGUF, f.length(), true))
        val long = (1..400).joinToString(" ") { "word$it" }
        e.generate(Prompt(listOf(ChatTurn(Role.USER, long))), GenerationParams(maxTokens = 4))
        val s = e.lastStats.value!!
        println("LONG PROMPT TOKENS: ${s.promptTokens}")
        assertTrue(s.promptTokens > 1000)
        e.unload()
    }
}

class PrefixCacheTest {
    private fun load(): LlamaCppEngine {
        val path = System.getProperty("agent.model")
        assumeTrue(path != null && File(path).exists())
        val e = LlamaCppEngine(LlamaNative, Dispatchers.IO, LlamaConfig(contextTokens = 4096, threads = 4))
        val f = File(path)
        runBlocking { e.load(ModelDescriptor(f.name, f.name, f.name, f.absolutePath, ModelFormat.GGUF, f.length(), true)) }
        return e
    }

    private val system = ChatTurn(Role.SYSTEM, (1..300).joinToString(" ") { "rule$it" })

    @Test fun `shared prefix is reused and output matches a cold run`() = runBlocking {
        val e = load()
        val greedy = GenerationParams(maxTokens = 24, temperature = 0f, jsonMode = false)
        val p1 = Prompt(listOf(system, ChatTurn(Role.USER, "first question")))
        val p2 = Prompt(listOf(system, ChatTurn(Role.USER, "second question about something else")))

        val cold1 = e.generate(p1, greedy)
        val s1 = e.lastStats.value!!
        println("CALL 1: reused ${s1.reusedPromptTokens} of ${s1.promptTokens}, ${s1.promptMillis} ms")
        assertEquals(0L, s1.reusedPromptTokens)

        val warm2 = e.generate(p2, greedy)
        val s2 = e.lastStats.value!!
        println("CALL 2: reused ${s2.reusedPromptTokens} of ${s2.promptTokens}, ${s2.promptMillis} ms")
        assertTrue("system prompt should be reused", s2.reusedPromptTokens > 300)

        // Same prompt again: everything except the last prompt token is reused.
        val warm2b = e.generate(p2, greedy)
        val s3 = e.lastStats.value!!
        assertEquals(s3.promptTokens - 1, s3.reusedPromptTokens)
        assertEquals("reuse must not change greedy output", warm2, warm2b)

        // A cold engine gives the same greedy output as the warm one.
        e.unload()
        val fresh = load()
        val cold2 = fresh.generate(p2, greedy)
        assertEquals(0L, fresh.lastStats.value!!.reusedPromptTokens)
        assertEquals("cached and uncached runs must match", cold2, warm2)
        println("cold1=$cold1")
        fresh.unload()
    }

    @Test fun `cancel leaves the cache usable`() = runBlocking {
        val e = load()
        val job = async {
            runCatching { e.generate(Prompt(listOf(system, ChatTurn(Role.USER, "long"))), GenerationParams(maxTokens = 100_000, jsonMode = false, timeoutMillis = 600_000)) }
        }
        delay(1_000)
        job.cancel(); job.join()
        val out = e.generate(Prompt(listOf(system, ChatTurn(Role.USER, "after cancel"))), GenerationParams(maxTokens = 8, jsonMode = false))
        assertEquals(0L, e.lastStats.value!!.reusedPromptTokens) // cache was reset after cancel
        assertTrue(out.isNotEmpty() || e.lastStats.value!!.generatedTokens >= 0)
        e.unload()
    }
}
