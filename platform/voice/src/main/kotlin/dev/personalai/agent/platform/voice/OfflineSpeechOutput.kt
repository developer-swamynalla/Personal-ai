package dev.personalai.agent.platform.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.core.voice.SpeechOutput
import dev.personalai.agent.core.voice.VoiceLanguage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Text to speech using only voices installed on the phone.
 *
 * A voice is used only if Voice.isNetworkConnectionRequired is false and its data is installed.
 * If the phone has no such voice for the language, nothing is spoken and the UI says why;
 * there is no fallback to a network voice.
 */
@Singleton
class OfflineSpeechOutput @Inject constructor(
    @ApplicationContext private val context: Context,
) : SpeechOutput {

    private val mutex = Mutex()
    private var tts: TextToSpeech? = null
    private val utterances = AtomicLong()

    private suspend fun engine(): TextToSpeech? = mutex.withLock {
        tts?.let { return it }
        val ready = CompletableDeferred<Boolean>()
        val created = TextToSpeech(context) { status -> ready.complete(status == TextToSpeech.SUCCESS) }
        val ok = withTimeoutOrNull(5_000) { ready.await() } ?: false
        if (!ok) {
            created.shutdown()
            return null
        }
        created.setOnUtteranceProgressListener(progress)
        tts = created
        created
    }

    private fun offlineVoice(engine: TextToSpeech, language: VoiceLanguage): Voice? {
        val lang = language.tag.substringBefore('-')
        val country = language.tag.substringAfter('-', "")
        val candidates = engine.voices.orEmpty().filter { v ->
            v.locale.language.equals(lang, ignoreCase = true) &&
                !v.isNetworkConnectionRequired &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in v.features.orEmpty()
        }
        // Prefer the exact region (en-IN), then any region of the language.
        return candidates.sortedWith(
            compareByDescending<Voice> { it.locale.country.equals(country, ignoreCase = true) }
                .thenByDescending { it.quality },
        ).firstOrNull()
    }

    override suspend fun availability(language: VoiceLanguage): Availability {
        val engine = engine() ?: return Availability.NeedsSetup("No text-to-speech engine is installed.")
        return if (offlineVoice(engine, language) != null) {
            Availability.Available
        } else {
            Availability.NeedsSetup(
                "No offline ${language.displayName()} voice is installed. Install one in Android Settings > " +
                    "Text-to-speech output.",
            )
        }
    }

    override suspend fun speak(text: String, language: VoiceLanguage): Boolean {
        val engine = engine() ?: return false
        val voice = offlineVoice(engine, language) ?: return false
        if (engine.setVoice(voice) != TextToSpeech.SUCCESS) return false
        val params = Bundle().apply {
            // Ask the engine not to use network synthesis even if the voice could.
            @Suppress("DEPRECATION")
            putString(TextToSpeech.Engine.KEY_FEATURE_NETWORK_SYNTHESIS, "false")
        }
        return engine.speak(text, TextToSpeech.QUEUE_ADD, params, "agent-${utterances.incrementAndGet()}") == TextToSpeech.SUCCESS
    }

    override suspend fun speakAndWait(text: String, language: VoiceLanguage): Boolean {
        val engine = engine() ?: return false
        val voice = offlineVoice(engine, language) ?: return false
        if (engine.setVoice(voice) != TextToSpeech.SUCCESS) return false
        val id = "agent-wait-${utterances.incrementAndGet()}"
        val done = CompletableDeferred<Boolean>()
        pending[id] = done
        val params = Bundle().apply {
            @Suppress("DEPRECATION")
            putString(TextToSpeech.Engine.KEY_FEATURE_NETWORK_SYNTHESIS, "false")
        }
        if (engine.speak(text, TextToSpeech.QUEUE_ADD, params, id) != TextToSpeech.SUCCESS) {
            pending.remove(id)
            return false
        }
        // Bounded wait: a long reply at normal speed takes well under 30 s.
        return withTimeoutOrNull(30_000) { done.await() } ?: false.also { pending.remove(id) }
    }

    override fun stop() {
        tts?.stop()
        pending.values.forEach { it.complete(false) }
        pending.clear()
    }

    private val pending = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    private val progress = object : android.speech.tts.UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit
        override fun onDone(utteranceId: String?) { utteranceId?.let { pending.remove(it)?.complete(true) } }
        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) { utteranceId?.let { pending.remove(it)?.complete(false) } }
        override fun onError(utteranceId: String?, errorCode: Int) { utteranceId?.let { pending.remove(it)?.complete(false) } }
        override fun onStop(utteranceId: String?, interrupted: Boolean) { utteranceId?.let { pending.remove(it)?.complete(false) } }
    }
}
