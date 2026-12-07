package dev.personalai.agent.core.ai

import kotlinx.coroutines.flow.StateFlow

/** Supported on-device model container formats. */
enum class ModelFormat(val extensions: Set<String>, val runtime: String) {
    GGUF(setOf("gguf"), "llama.cpp"),
    MEDIAPIPE_TASK(setOf("task"), "MediaPipe LLM Inference"),
    LITERT_LM(setOf("litertlm"), "LiteRT-LM"),
    ;

    companion object {
        fun fromFileName(name: String): ModelFormat? {
            val ext = name.substringAfterLast('.', "").lowercase()
            return entries.firstOrNull { ext in it.extensions }
        }
    }
}

/** A model file installed in the app's private storage. */
data class ModelDescriptor(
    val id: String,
    val displayName: String,
    val fileName: String,
    val absolutePath: String,
    val format: ModelFormat,
    val sizeBytes: Long,
    /** True when the file header matched the format's magic bytes. */
    val headerVerified: Boolean,
)

sealed interface EngineState {
    /** The runtime is not part of this build yet. */
    data class NotImplemented(val plannedPhase: Int) : EngineState
    data object NoModel : EngineState
    data class Loading(val model: ModelDescriptor) : EngineState
    data class Ready(val model: ModelDescriptor) : EngineState
    data class Generating(val model: ModelDescriptor) : EngineState
    data class Error(val message: String) : EngineState

    val canGenerate: Boolean get() = this is Ready
}

enum class Role { SYSTEM, USER, ASSISTANT }

data class ChatTurn(val role: Role, val content: String)

/** A prompt in chat form; the engine applies the model's own chat template. */
data class Prompt(val turns: List<ChatTurn>)

data class GenerationParams(
    val maxTokens: Int = 512,
    val temperature: Float = 0.2f,
    val topP: Float = 0.9f,
    /** Ask the runtime to constrain output to JSON when it supports grammars. */
    val jsonMode: Boolean = true,
    val timeoutMillis: Long = 60_000,
)

class InferenceUnavailableException(message: String) : Exception(message)

/** Local LLM runtime. Implementations must never call the network. */
interface InferenceEngine {
    val state: StateFlow<EngineState>

    suspend fun load(model: ModelDescriptor)

    suspend fun unload()

    /**
     * Generates a completion for [prompt]. Throws [InferenceUnavailableException] when no model is
     * ready. Cancellation of the calling coroutine stops generation.
     */
    suspend fun generate(prompt: Prompt, params: GenerationParams = GenerationParams()): String
}

/** Manages model files on local storage. */
interface ModelManager {
    val installedModels: StateFlow<List<ModelDescriptor>>
    val activeModelId: StateFlow<String?>

    suspend fun refresh()

    suspend fun setActive(modelId: String?)

    suspend fun delete(modelId: String)

    /** Total bytes used by installed models. */
    fun storageUsedBytes(): Long

    /** Free bytes on the volume that holds models. */
    fun storageFreeBytes(): Long
}
