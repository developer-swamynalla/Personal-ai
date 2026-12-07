package dev.personalai.agent.core.voice

import dev.personalai.agent.core.memory.Author
import dev.personalai.agent.core.memory.ConversationMemory
import dev.personalai.agent.core.model.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Push-to-talk voice flow: the user taps the mic, speech is recognized on the phone, the wake
 * phrase is stripped and the text goes to the agent exactly like a typed request.
 * When "Speak responses" is on, new agent and status messages are read aloud with an offline voice.
 */
@Singleton
class VoiceCommandManager @Inject constructor(
    private val input: SpeechInput,
    private val output: SpeechOutput,
    private val processor: VoiceCommandProcessor,
    private val spoken: SpokenReply,
    private val memory: ConversationMemory,
    private val clock: Clock,
) {
    val listening = input.state

    /** Starts listening. The caller has already checked availability and the mic permission. */
    fun startListening(language: VoiceLanguage) {
        output.stop() // do not listen to ourselves
        input.startListening(language)
    }

    fun stopListening() = input.stopListening()

    /**
     * Converts a final transcript to a request and passes it to [submit].
     * Returns the request text, or null when the transcript was empty after cleanup.
     */
    fun handleTranscript(transcript: String, submit: (String) -> Boolean): String? {
        input.reset()
        val request = processor.toRequest(transcript) ?: return null
        return if (submit(request)) request else null
    }

    /**
     * Speaks each new AGENT or SYSTEM message while [speakEnabled] is true. Messages that were
     * already in the conversation when speaking was switched on, or restored from disk, are not
     * read out.
     */
    fun startSpeaking(scope: CoroutineScope, speakEnabled: Flow<Boolean>, language: () -> VoiceLanguage): Job =
        scope.launch {
            speakEnabled.distinctUntilChanged().collectLatest { enabled ->
                if (!enabled) {
                    output.stop()
                    return@collectLatest
                }
                val enabledAt = clock.nowMillis()
                var lastSpokenId = memory.messages.value.lastOrNull()?.id ?: 0L
                memory.messages.collect { messages ->
                    val fresh = messages.filter {
                        it.id > lastSpokenId && it.timestampMillis >= enabledAt && it.author != Author.USER
                    }
                    // Restoring or clearing renumbers messages; follow the current list.
                    lastSpokenId = messages.lastOrNull()?.id ?: 0L
                    for (m in fresh) {
                        val text = spoken.prepare(m.text) ?: continue
                        output.speak(text, language())
                    }
                }
            }
        }
}
