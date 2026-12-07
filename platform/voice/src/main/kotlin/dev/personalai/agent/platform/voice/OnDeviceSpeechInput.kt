package dev.personalai.agent.platform.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.core.voice.ListeningState
import dev.personalai.agent.core.voice.SpeechInput
import dev.personalai.agent.core.voice.VoiceLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Speech recognition that is guaranteed to run on the phone.
 *
 * Uses SpeechRecognizer.createOnDeviceSpeechRecognizer (Android 12+), which never sends audio to
 * a server. On Android 10 and 11 there is no such guarantee, so voice input is reported as
 * unavailable there instead of silently using a cloud recognizer.
 */
@Singleton
class OnDeviceSpeechInput @Inject constructor(
    @ApplicationContext private val context: Context,
) : SpeechInput {

    private val main = Handler(Looper.getMainLooper())
    private val mainExecutor = Executor { main.post(it) }
    private val _state = MutableStateFlow<ListeningState>(ListeningState.Idle)
    override val state: StateFlow<ListeningState> = _state.asStateFlow()

    private var recognizer: SpeechRecognizer? = null

    override suspend fun availability(language: VoiceLanguage): Availability {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return Availability.NeedsSetup("On-device speech recognition needs Android 12 or newer. Type your request instead.")
        }
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            return Availability.NeedsSetup("This phone has no on-device speech recognizer. Type your request instead.")
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return Availability.NeedsSetup("Allow microphone access to talk to the agent.")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return languageSupport(language)
        }
        // Android 12 cannot report per-language support; a missing language surfaces as an error.
        return Availability.Available
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun languageSupport(language: VoiceLanguage): Availability = withContext(Dispatchers.Main) {
        val support = withTimeoutOrNull(3_000) {
            suspendCancellableCoroutine<RecognitionSupport?> { cont ->
                val probe = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                probe.checkRecognitionSupport(
                    recognizeIntent(language),
                    mainExecutor,
                    object : RecognitionSupportCallback {
                        override fun onSupportResult(result: RecognitionSupport) {
                            probe.destroy()
                            if (cont.isActive) cont.resume(result)
                        }

                        override fun onError(error: Int) {
                            probe.destroy()
                            if (cont.isActive) cont.resume(null)
                        }
                    },
                )
                cont.invokeOnCancellation { main.post { probe.destroy() } }
            }
        } ?: return@withContext Availability.NeedsSetup("Could not check on-device support for ${language.displayName()}.")

        fun List<String>.has() = any { it.startsWith(language.tag.substringBefore('-'), ignoreCase = true) }
        when {
            support.installedOnDeviceLanguages.has() -> Availability.Available
            support.pendingOnDeviceLanguages.has() ->
                Availability.NeedsSetup("The ${language.displayName()} speech pack is downloading. Try again soon.")
            support.supportedOnDeviceLanguages.has() ->
                Availability.NeedsSetup("The ${language.displayName()} speech pack is not installed. Use \"Download speech pack\".")
            else -> Availability.NeedsSetup("This phone cannot recognize ${language.displayName()} offline.")
        }
    }

    /**
     * Asks the system recognizer to download the language pack. The download is done by the
     * system speech service, not by this app (which has no network permission).
     */
    fun requestLanguageDownload(language: VoiceLanguage): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        main.post {
            val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            r.triggerModelDownload(recognizeIntent(language))
            r.destroy()
        }
        return true
    }

    override fun startListening(language: VoiceLanguage) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            _state.value = ListeningState.Error("On-device speech recognition needs Android 12 or newer.")
            return
        }
        main.post {
            recognizer?.destroy()
            val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            r.setRecognitionListener(listener)
            recognizer = r
            _state.value = ListeningState.Listening()
            r.startListening(recognizeIntent(language))
        }
    }

    override fun stopListening() {
        main.post { recognizer?.stopListening() }
    }

    override fun reset() {
        // State changes now so a result is never handled twice; the recognizer is released on main.
        _state.value = ListeningState.Idle
        main.post {
            recognizer?.destroy()
            recognizer = null
        }
    }

    private fun recognizeIntent(language: VoiceLanguage) =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.tag)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults.firstResult() ?: return
            if (_state.value is ListeningState.Listening) _state.value = ListeningState.Listening(text)
        }

        override fun onResults(results: Bundle?) {
            val text = results.firstResult()
            _state.value = if (text.isNullOrBlank()) ListeningState.Error("I didn't catch that.") else ListeningState.Heard(text)
        }

        override fun onError(error: Int) {
            _state.value = ListeningState.Error(errorText(error))
        }
    }

    private fun Bundle?.firstResult(): String? =
        this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    private fun errorText(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn't catch that."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is off."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "The speech recognizer is busy. Try again."
        SpeechRecognizer.ERROR_AUDIO -> "The microphone could not be used."
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
            "This language is not available offline on this phone."
        // Network errors can only come from a recognizer trying to go online; we report, never retry online.
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
            "Offline recognition is not available for this request."
        else -> "Speech recognition failed (code $error)."
    }
}

internal fun VoiceLanguage.displayName() = when (this) {
    VoiceLanguage.ENGLISH -> "English"
    VoiceLanguage.TELUGU -> "Telugu"
}
