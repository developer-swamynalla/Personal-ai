package dev.personalai.agent.core.orchestration

import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.ai.GenerationParams
import dev.personalai.agent.core.ai.InferenceEngine
import dev.personalai.agent.core.ai.ModelDescriptor
import dev.personalai.agent.core.ai.ModelFormat
import dev.personalai.agent.core.ai.ModelManager
import dev.personalai.agent.core.ai.Prompt
import dev.personalai.agent.core.memory.FileTaskJournal
import dev.personalai.agent.core.model.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private val MODEL = ModelDescriptor("qwen", "Qwen", "q.gguf", "/q.gguf", ModelFormat.GGUF, 1, true)

private class CountingEngine : InferenceEngine {
    override val state = MutableStateFlow<EngineState>(EngineState.Ready(MODEL))
    var loads = 0
    var unloads = 0
    override suspend fun load(model: ModelDescriptor) { loads++; state.value = EngineState.Ready(model) }
    override suspend fun unload() { unloads++; state.value = EngineState.NoModel }
    override suspend fun generate(prompt: Prompt, params: GenerationParams) = "{}"
}

private class OneModel : ModelManager {
    override val installedModels = MutableStateFlow(listOf(MODEL))
    override val activeModelId = MutableStateFlow<String?>(MODEL.id)
    override suspend fun refresh() = Unit
    override suspend fun setActive(modelId: String?) { activeModelId.value = modelId }
    override suspend fun delete(modelId: String) = Unit
    override fun storageUsedBytes() = 0L
    override fun storageFreeBytes() = 0L
}

class ModelResidencyTest {
    private fun TestScope.make(engine: CountingEngine, models: ModelManager = OneModel()): Pair<ModelResidency, CoroutineScope> {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        val clock = Clock { testScheduler.currentTime }
        return ModelResidency(engine, models, clock, scope, idleUnloadMillis = 60_000) to scope
    }

    @Test fun `background idle releases the model and next task reloads it`() = runTest {
        val engine = CountingEngine()
        val (r, scope) = make(engine)
        r.onUiHidden()
        advanceTimeBy(59_000); runCurrent()
        assertEquals(0, engine.unloads)
        advanceTimeBy(2_000); runCurrent()
        assertEquals(1, engine.unloads)
        assertTrue(r.isReleased)

        r.prepare()
        assertEquals(1, engine.loads)
        assertTrue(engine.state.value is EngineState.Ready)
        assertFalse(r.isReleased)
        scope.cancel()
    }

    @Test fun `never released while a task runs`() = runTest {
        val engine = CountingEngine()
        val (r, scope) = make(engine)
        var running = true
        r.isTaskRunning = { running }
        r.onUiHidden()
        r.onMemoryPressure()
        advanceTimeBy(5 * 60_000); runCurrent()
        assertEquals(0, engine.unloads)
        running = false
        advanceTimeBy(60_000); runCurrent()
        assertEquals(1, engine.unloads)
        scope.cancel()
    }

    @Test fun `coming back to the app cancels the timer`() = runTest {
        val engine = CountingEngine()
        val (r, scope) = make(engine)
        r.onUiHidden()
        advanceTimeBy(30_000); runCurrent()
        r.onUiVisible()
        advanceTimeBy(10 * 60_000); runCurrent()
        assertEquals(0, engine.unloads)
        scope.cancel()
    }

    @Test fun `memory pressure releases at once and visible reloads in background`() = runTest {
        val engine = CountingEngine()
        val (r, scope) = make(engine)
        r.onMemoryPressure(); runCurrent()
        assertEquals(1, engine.unloads)
        r.onUiVisible(); runCurrent()
        assertEquals(1, engine.loads)
        scope.cancel()
    }

    @Test fun `does not reload a model the user deselected meanwhile`() = runTest {
        val engine = CountingEngine()
        val models = OneModel()
        val (r, scope) = make(engine, models)
        r.onMemoryPressure(); runCurrent()
        models.activeModelId.value = null
        r.prepare()
        assertEquals(0, engine.loads)
        scope.cancel()
    }
}

class TaskJournalTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `marker survives until the task ends`() {
        val file = tmp.root.resolve("task.marker")
        FileTaskJournal(file).begin("Open WhatsApp")
        // A new process (after a crash) sees the interrupted task.
        val after = FileTaskJournal(file)
        assertEquals("Open WhatsApp", after.interrupted())
        after.clear()
        assertNull(after.interrupted())
    }

    @Test fun `normal end leaves nothing`() {
        val j = FileTaskJournal(tmp.root.resolve("task.marker"))
        j.begin("x"); j.end()
        assertNull(j.interrupted())
    }
}
