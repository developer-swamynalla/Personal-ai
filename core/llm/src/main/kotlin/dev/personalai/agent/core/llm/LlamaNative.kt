package dev.personalai.agent.core.llm

/** Low-level operations on a llama.cpp session. Abstracted so the engine is testable without JNI. */
interface LlamaBackend {
    /** Loads a GGUF file and returns a session handle. Throws on failure. */
    fun load(path: String, contextTokens: Int, threads: Int): Long

    fun free(handle: Long)

    /** Asks a running [generate] on [handle] to stop. Safe to call from any thread. */
    fun cancel(handle: Long)

    /** Returns the reply, or null if cancelled. Throws IllegalStateException on failure. */
    fun generate(
        handle: Long,
        roles: Array<String>,
        contents: Array<String>,
        grammar: String?,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        seed: Int,
    ): String?

    /** [promptTokens, generatedTokens, promptMillis, generationMillis] of the last generate call. */
    fun lastStats(handle: Long): LongArray
}

/** JNI binding to libagent_llm.so (src/main/cpp/llama_jni.cpp). */
object LlamaNative : LlamaBackend {
    private val initialized = lazy {
        System.loadLibrary("agent_llm")
        nativeInit()
    }

    private fun ensure() {
        initialized.value
    }

    override fun load(path: String, contextTokens: Int, threads: Int): Long {
        ensure()
        return nativeLoad(path, contextTokens, threads)
    }

    override fun free(handle: Long) = nativeFree(handle)
    override fun cancel(handle: Long) = nativeCancel(handle)
    override fun lastStats(handle: Long): LongArray = nativeLastStats(handle)

    override fun generate(
        handle: Long, roles: Array<String>, contents: Array<String>, grammar: String?,
        maxTokens: Int, temperature: Float, topP: Float, seed: Int,
    ): String? = nativeGenerate(handle, roles, contents, grammar, maxTokens, temperature, topP, seed)

    private external fun nativeInit()
    private external fun nativeLoad(path: String, nCtx: Int, nThreads: Int): Long
    private external fun nativeFree(handle: Long)
    private external fun nativeCancel(handle: Long)
    private external fun nativeLastStats(handle: Long): LongArray
    private external fun nativeGenerate(
        handle: Long, roles: Array<String>, contents: Array<String>, grammar: String?,
        maxTokens: Int, temperature: Float, topP: Float, seed: Int,
    ): String?
}
