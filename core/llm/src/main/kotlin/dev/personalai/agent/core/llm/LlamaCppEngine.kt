package dev.personalai.agent.core.llm

import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.ai.GenerationParams
import dev.personalai.agent.core.ai.InferenceEngine
import dev.personalai.agent.core.ai.InferenceUnavailableException
import dev.personalai.agent.core.ai.ModelDescriptor
import dev.personalai.agent.core.ai.ModelFormat
import dev.personalai.agent.core.ai.Prompt
import dev.personalai.agent.core.ai.Role
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/** Performance of the last generation, measured natively. */
data class GenerationStats(
    val promptTokens: Long,
    val generatedTokens: Long,
    val promptMillis: Long,
    val generationMillis: Long,
    /** Prompt tokens taken from the KV cache of the previous call instead of being re-read. */
    val reusedPromptTokens: Long = 0,
) {
    /** Prompt tokens actually read this call (the rest came from the cache). */
    val processedPromptTokens: Long get() = promptTokens - reusedPromptTokens
    val promptTokensPerSecond: Double get() = if (promptMillis > 0) processedPromptTokens * 1000.0 / promptMillis else 0.0
    val generationTokensPerSecond: Double get() = if (generationMillis > 0) generatedTokens * 1000.0 / generationMillis else 0.0
}

data class LlamaConfig(
    /** Context window in tokens. 4096 holds the system prompt, history and a compact screen. */
    val contextTokens: Int = 4096,
    val threads: Int = defaultThreads(),
) {
    companion object {
        /** Leave cores for the UI; phones rarely gain from more than 4 inference threads. */
        fun defaultThreads(): Int = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(2, 4)
    }
}

/**
 * [InferenceEngine] backed by llama.cpp. One model at a time; generations are serialized.
 * Cancelling the calling coroutine stops native generation within one token.
 */
class LlamaCppEngine(
    private val backend: LlamaBackend,
    private val dispatcher: CoroutineDispatcher,
    private val config: LlamaConfig = LlamaConfig(),
) : InferenceEngine {

    private val _state = MutableStateFlow<EngineState>(EngineState.NoModel)
    override val state: StateFlow<EngineState> = _state.asStateFlow()

    private val _lastStats = MutableStateFlow<GenerationStats?>(null)
    val lastStats: StateFlow<GenerationStats?> = _lastStats.asStateFlow()

    private val mutex = Mutex()
    private var handle: Long = 0
    private var model: ModelDescriptor? = null

    override suspend fun load(model: ModelDescriptor) {
        if (model.format != ModelFormat.GGUF) {
            _state.value = EngineState.Error("${model.fileName} is a ${model.format.runtime} model. This build runs .gguf models with llama.cpp.")
            return
        }
        // Stop any generation in progress so loading doesn't wait behind it.
        handle.takeIf { it != 0L }?.let(backend::cancel)
        mutex.withLock {
            freeLocked()
            _state.value = EngineState.Loading(model)
            try {
                handle = withContext(dispatcher) { backend.load(model.absolutePath, config.contextTokens, config.threads) }
                this.model = model
                _state.value = EngineState.Ready(model)
            } catch (e: OutOfMemoryError) {
                _state.value = EngineState.Error("Not enough memory to load ${model.displayName}.")
            } catch (e: IllegalStateException) {
                _state.value = EngineState.Error(e.message ?: "The model could not be loaded.")
            }
        }
    }

    override suspend fun unload() {
        handle.takeIf { it != 0L }?.let(backend::cancel)
        mutex.withLock {
            freeLocked()
            _state.value = EngineState.NoModel
        }
    }

    override suspend fun generate(prompt: Prompt, params: GenerationParams): String {
        if (!_state.value.canGenerate && _state.value !is EngineState.Generating) {
            throw InferenceUnavailableException("No on-device model is ready.")
        }
        return mutex.withLock {
            val h = handle
            val m = model ?: throw InferenceUnavailableException("No on-device model is ready.")
            _state.value = EngineState.Generating(m)
            try {
                val roles = prompt.turns.map { it.role.wireName() }.toTypedArray()
                val contents = prompt.turns.map { it.content }.toTypedArray()
                val text = try {
                    withTimeout(params.timeoutMillis) {
                        runCancellable(h) {
                            backend.generate(
                                h, roles, contents,
                                if (params.jsonMode) JsonGrammar.OBJECT else null,
                                params.maxTokens, params.temperature, params.topP, Random.nextInt(),
                            )
                        }
                    }
                } catch (e: TimeoutCancellationException) {
                    throw InferenceUnavailableException("The model took longer than ${params.timeoutMillis / 1000} s and was stopped.")
                } catch (e: IllegalStateException) {
                    throw InferenceUnavailableException(e.message ?: "The model failed.")
                }
                backend.lastStats(h).takeIf { it.size >= 4 }?.let {
                    _lastStats.value = GenerationStats(it[0], it[1], it[2], it[3], it.getOrElse(4) { 0L })
                }
                text ?: throw InferenceUnavailableException("Generation was stopped.")
            } finally {
                if (this.model == m) _state.value = EngineState.Ready(m)
            }
        }
    }

    /**
     * Runs a blocking native call on [dispatcher]; if the caller is cancelled meanwhile, signals
     * the native side to stop. Returns only after the native call has returned.
     */
    private suspend fun runCancellable(h: Long, block: () -> String?): String? = coroutineScope {
        val finished = AtomicBoolean(false)
        val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                if (!finished.get()) backend.cancel(h)
            }
        }
        try {
            withContext(dispatcher) { block() }
        } finally {
            finished.set(true)
            watcher.cancel()
        }
    }

    private fun freeLocked() {
        if (handle != 0L) backend.free(handle)
        handle = 0
        model = null
    }

    private fun Role.wireName() = when (this) {
        Role.SYSTEM -> "system"
        Role.USER -> "user"
        Role.ASSISTANT -> "assistant"
    }
}
