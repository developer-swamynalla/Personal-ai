package dev.personalai.agent.platform.voice

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.core.voice.WakeWordDetector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Hey Mitra" detection with Vosk (Kaldi), fully offline. The recognizer is limited to a tiny
 * grammar of wake phrases, which keeps CPU use low and makes ordinary speech come out as
 * "[unk]" instead of a false wake-up. Audio never leaves the phone and is not stored.
 */
@Singleton
class VoskWakeWordDetector @Inject constructor(
    @ApplicationContext private val context: Context,
) : WakeWordDetector {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val loadLock = Mutex()
    private var model: Model? = null
    private var service: SpeechService? = null
    @Volatile private var wanted = false

    override suspend fun availability(): Availability {
        val bundled = runCatching { context.assets.list(ASSET_DIR)?.isNotEmpty() == true }.getOrDefault(false)
        if (!bundled) return Availability.NeedsSetup("This build has no wake-word model. Rebuild with tools/fetch-wakeword-model.sh.")
        return if (loadModel() != null) Availability.Available else Availability.NeedsSetup("The wake-word model could not be loaded.")
    }

    override fun start(onWake: () -> Unit) {
        wanted = true
        scope.launch {
            val m = loadModel() ?: return@launch
            if (!wanted) return@launch
            service?.shutdown()
            val recognizer = Recognizer(m, SAMPLE_RATE, GRAMMAR)
            service = SpeechService(recognizer, SAMPLE_RATE).also { s ->
                s.startListening(object : RecognitionListener {
                    override fun onPartialResult(hypothesis: String?) = Unit
                    override fun onResult(hypothesis: String?) {
                        if (isWakePhrase(hypothesis)) onWake()
                    }
                    override fun onFinalResult(hypothesis: String?) {
                        if (isWakePhrase(hypothesis)) onWake()
                    }
                    override fun onError(exception: Exception?) {
                        Log.w(TAG, "wake-word recognizer error", exception)
                    }
                    override fun onTimeout() = Unit
                })
            }
        }
    }

    override fun stop() {
        wanted = false
        // Runs on the caller's thread if it is main; SpeechService.stop() frees the microphone.
        service?.let { s ->
            service = null
            s.stop()
            s.shutdown()
        }
    }

    private suspend fun loadModel(): Model? = loadLock.withLock {
        model?.let { return it }
        withContext(Dispatchers.IO) {
            try {
                // Copies the bundled model out of the APK once (re-copied when its uuid changes).
                val path = StorageService.sync(context, ASSET_DIR, "wakeword-model")
                Model(path).also { model = it }
            } catch (e: Exception) {
                Log.w(TAG, "wake-word model failed to load", e)
                null
            }
        }
    }

    companion object {
        private const val TAG = "WakeWord"
        private const val ASSET_DIR = "vosk-model"
        private const val SAMPLE_RATE = 16_000f

        /** Names the recognizer may hear; "meter"/"mitre" catch accents if "mitra" isn't in the vocabulary. */
        private val NAMES = listOf("mitra", "meter", "mitre")
        private val GREETINGS = listOf("hey", "hello", "hi", "ok")
        private val GRAMMAR: String = buildList {
            for (g in GREETINGS) for (n in NAMES) add("\"$g $n\"")
            add("\"[unk]\"")
        }.joinToString(",", "[", "]")

        fun isWakePhrase(hypothesisJson: String?): Boolean {
            val text = runCatching { JSONObject(hypothesisJson ?: return false).optString("text") }.getOrNull() ?: return false
            val words = text.trim().lowercase().split(' ')
            return words.size == 2 && words[0] in GREETINGS && words[1] in NAMES
        }
    }
}
