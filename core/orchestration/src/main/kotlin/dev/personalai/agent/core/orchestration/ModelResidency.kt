package dev.personalai.agent.core.orchestration

import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.ai.InferenceEngine
import dev.personalai.agent.core.ai.ModelManager
import dev.personalai.agent.core.model.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Called before each task so the model is in memory when it is needed. */
fun interface ModelPreparer {
    suspend fun prepare()

    companion object {
        val None = ModelPreparer { }
    }
}

/**
 * Decides when the model stays in RAM. A 3B model needs about 2 GB, so it is released when the
 * phone is short of memory or the app has been in the background and unused for a while, and
 * loaded again before the next task. It is never released while a task is running: the agent
 * works mostly while other apps are in front.
 */
class ModelResidency(
    private val engine: InferenceEngine,
    private val models: ModelManager,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val idleUnloadMillis: Long = DEFAULT_IDLE_UNLOAD_MILLIS,
) : ModelPreparer {

    /** Wired to the coordinator; true while a task is in progress. */
    var isTaskRunning: () -> Boolean = { false }

    private val mutex = Mutex()
    private var releasedModelId: String? = null
    private var lastUsedMillis = clock.nowMillis()
    private var idleJob: Job? = null

    /** True when the model was released to save memory and will be reloaded on the next task. */
    val isReleased: Boolean get() = releasedModelId != null

    override suspend fun prepare() {
        lastUsedMillis = clock.nowMillis()
        mutex.withLock {
            val id = releasedModelId ?: return
            releasedModelId = null
            // Reload only if the user still has that model selected.
            if (models.activeModelId.value != id) return
            val model = models.installedModels.value.firstOrNull { it.id == id } ?: return
            engine.load(model)
        }
    }

    /** The app's UI went to the background. Starts the idle timer. */
    fun onUiHidden() {
        idleJob?.cancel()
        idleJob = scope.launch {
            while (true) {
                val idleFor = clock.nowMillis() - lastUsedMillis
                if (idleFor >= idleUnloadMillis && !isTaskRunning()) {
                    release()
                    return@launch
                }
                delay((idleUnloadMillis - idleFor).coerceAtLeast(MIN_RECHECK_MILLIS))
            }
        }
    }

    /** The app is visible again: stop the timer and reload in the background if it was released. */
    fun onUiVisible() {
        idleJob?.cancel()
        idleJob = null
        if (isReleased) scope.launch { prepare() }
    }

    /** The system is short of memory. Releases the model unless a task is using it. */
    fun onMemoryPressure() {
        if (!isTaskRunning()) scope.launch { release() }
    }

    private suspend fun release() = mutex.withLock {
        val state = engine.state.value
        val model = when (state) {
            is EngineState.Ready -> state.model
            else -> return@withLock // loading, generating, or nothing loaded
        }
        if (isTaskRunning()) return@withLock
        releasedModelId = model.id
        engine.unload()
    }

    companion object {
        const val DEFAULT_IDLE_UNLOAD_MILLIS = 10 * 60_000L
        private const val MIN_RECHECK_MILLIS = 30_000L
    }
}
