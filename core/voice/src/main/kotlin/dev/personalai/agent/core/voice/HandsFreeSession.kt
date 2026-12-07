package dev.personalai.agent.core.voice

import dev.personalai.agent.core.orchestration.AgentRunState
import dev.personalai.agent.core.security.ConfirmationManager
import dev.personalai.agent.core.security.ConfirmationRequest
import dev.personalai.agent.core.security.TextNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Recognizes spoken yes/no answers in English, Telugu and Hindi-English. */
object YesNo {
    private val yes = setOf(
        "yes", "yeah", "yep", "yup", "ok", "okay", "sure", "do it", "go ahead", "send", "send it", "confirm", "approve",
        "yes send", "yes please", "haan", "ha", "avunu", "sare", "అవును", "సరే", "చేయి", "పంపు",
    )
    private val no = setOf(
        "no", "nope", "don't", "do not", "stop", "cancel", "wait", "not now", "no thanks", "ledu", "vaddu", "nahi",
        "లేదు", "వద్దు", "ఆపు",
    )

    /** true = yes, false = no, null = unclear. Only short, unambiguous answers count. */
    fun classify(text: String): Boolean? {
        val t = TextNormalizer.normalize(text).trim(' ', '.', '!', ',').removePrefix("mitra").trim(' ', ',')
        if (t in yes) return true
        if (t in no) return false
        val words = t.split(' ').filter { it.isNotBlank() }
        if (words.size > 4) return null
        val y = words.any { it in yes }
        val n = words.any { it in no }
        return when {
            y && !n -> true
            n && !y -> false
            else -> null
        }
    }
}

/**
 * Hands-free loop: wake word -> "Tell me, Highness" -> listen -> run the command -> speak replies,
 * asking yes/no by voice whenever the agent needs approval. The wake-word microphone is released
 * while the command recognizer, speech output or a task is active, and resumed afterwards.
 */
class HandsFreeSession(
    private val wake: WakeWordDetector,
    private val input: SpeechInput,
    private val output: SpeechOutput,
    private val voice: VoiceCommandManager,
    private val confirmations: ConfirmationManager,
    private val runState: StateFlow<AgentRunState>,
    private val submit: (String) -> Boolean,
    private val language: () -> VoiceLanguage,
    private val honorific: () -> String,
    private val listenTimeoutMillis: Long = 12_000,
) {
    /** Runs until the calling coroutine is cancelled. */
    suspend fun run() {
        try {
            while (true) {
                awaitWake()
                handleOneCommand()
                // Let the last spoken reply finish so the wake-word engine doesn't hear it.
                delay(RESUME_DELAY_MILLIS)
            }
        } finally {
            wake.stop()
        }
    }

    private suspend fun awaitWake() = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { wake.stop() }
        wake.start {
            wake.stop()
            if (cont.isActive) cont.resume(Unit)
        }
    }

    internal suspend fun handleOneCommand() {
        val lang = language()
        output.speakAndWait(address("Tell me"), lang)
        val heard = listenOnce(lang)
        if (heard == null) {
            output.speakAndWait("Sorry, I didn't catch that.", lang)
            return
        }
        if (voice.handleTranscript(heard, submit) == null) return
        superviseTask(lang)
    }

    /** While the task runs, answers approval requests by voice. */
    private suspend fun superviseTask(lang: VoiceLanguage) {
        val handled = mutableSetOf<String>()
        while (true) {
            val next: ConfirmationRequest? = merge(
                runState.filter { !it.isRunning }.map { null },
                confirmations.requests.map { list -> list.firstOrNull { it.id !in handled } }.filter { it != null },
            ).first()
            val request = next ?: return
            handled += request.id
            askApproval(request, lang)
        }
    }

    private suspend fun askApproval(request: ConfirmationRequest, lang: VoiceLanguage) {
        val h = honorific()
        val ask = "shall I ${request.title.replaceFirstChar { it.lowercase() }.trimEnd('.')}?"
        val question = (if (h.isBlank()) ask.replaceFirstChar { it.uppercase() } else "$h, $ask") + " " +
            request.detail.trimEnd('.') + ". Say yes or no."
        output.speakAndWait(question, lang)
        repeat(2) { attempt ->
            if (confirmations.requests.value.none { it.id == request.id }) return // answered on screen
            val answer = listenOnce(lang)?.let(YesNo::classify)
            when (answer) {
                true -> { confirmations.approve(request.id); return }
                false -> { confirmations.reject(request.id); output.speakAndWait("Okay, I won't.", lang); return }
                null -> if (attempt == 0) output.speakAndWait("Please say yes or no.", lang)
            }
        }
        // Still unclear: never guess yes.
        confirmations.reject(request.id)
        output.speakAndWait("I didn't hear a clear yes, so I stopped.", lang)
    }

    /** One recognition; null on silence, error or timeout. */
    private suspend fun listenOnce(lang: VoiceLanguage): String? {
        input.reset()
        input.startListening(lang)
        return try {
            withTimeoutOrNull(listenTimeoutMillis) {
                when (val s = input.state.first { it is ListeningState.Heard || it is ListeningState.Error }) {
                    is ListeningState.Heard -> s.text
                    else -> null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            input.stopListening()
            input.reset()
        }
    }

    private fun address(text: String): String {
        val h = honorific()
        return if (h.isBlank()) "$text." else "$text, $h."
    }

    private companion object {
        const val RESUME_DELAY_MILLIS = 600L
    }
}
