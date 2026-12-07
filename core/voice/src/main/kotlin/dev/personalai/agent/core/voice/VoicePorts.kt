package dev.personalai.agent.core.voice

import dev.personalai.agent.core.model.Availability
import kotlinx.coroutines.flow.StateFlow

/** Languages the agent can listen and speak in. Tags are BCP 47. */
enum class VoiceLanguage(val tag: String) {
    ENGLISH("en-IN"),
    TELUGU("te-IN"),
}

sealed interface ListeningState {
    data object Idle : ListeningState
    data class Listening(val partialText: String = "") : ListeningState

    /** Final transcript. The UI hands it to [VoiceCommandManager]. */
    data class Heard(val text: String) : ListeningState
    data class Error(val reason: String) : ListeningState
}

/**
 * Speech to text that runs on the phone. Implementations must refuse (return an error state or
 * a non-Available availability) instead of falling back to a cloud recognizer.
 */
interface SpeechInput {
    val state: StateFlow<ListeningState>

    /** Whether on-device recognition is usable for [language] right now. */
    suspend fun availability(language: VoiceLanguage): Availability

    fun startListening(language: VoiceLanguage)

    fun stopListening()

    fun reset()
}

/** Text to speech that uses only voices installed on the phone (no network synthesis). */
interface SpeechOutput {
    suspend fun availability(language: VoiceLanguage): Availability

    /** Queues [text]; returns false when no offline voice is available for [language]. */
    suspend fun speak(text: String, language: VoiceLanguage): Boolean

    /** Speaks [text] after anything already queued and returns when it has been spoken. */
    suspend fun speakAndWait(text: String, language: VoiceLanguage): Boolean = speak(text, language)

    fun stop()
}

/**
 * Listens continuously, on the phone, for the wake phrase ("Hey Mitra"). Implementations must
 * not send audio anywhere and must release the microphone when [stop] is called.
 */
interface WakeWordDetector {
    suspend fun availability(): Availability

    /** Starts listening; [onWake] runs once per detection. */
    fun start(onWake: () -> Unit)

    /** Stops listening and frees the microphone. */
    fun stop()
}
