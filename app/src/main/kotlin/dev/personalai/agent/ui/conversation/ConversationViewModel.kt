package dev.personalai.agent.ui.conversation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.ai.InferenceEngine
import dev.personalai.agent.core.data.SettingsRepository
import dev.personalai.agent.core.memory.ConversationMemory
import dev.personalai.agent.core.memory.ConversationMessage
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.core.orchestration.AgentCoordinator
import dev.personalai.agent.core.orchestration.AgentRunState
import dev.personalai.agent.core.voice.ListeningState
import dev.personalai.agent.core.voice.SpeechInput
import dev.personalai.agent.core.voice.VoiceCommandManager
import dev.personalai.agent.toVoiceLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ConversationState(
    val messages: List<ConversationMessage> = emptyList(),
    val run: AgentRunState = AgentRunState(),
    val engine: EngineState = EngineState.NoModel,
    val listening: ListeningState = ListeningState.Idle,
    /** Why voice input could not start, from the phone's recognizer. Cleared on the next attempt. */
    val voiceNotice: String? = null,
)

@HiltViewModel
class ConversationViewModel @Inject constructor(
    private val coordinator: AgentCoordinator,
    private val memory: ConversationMemory,
    private val voice: VoiceCommandManager,
    private val speechInput: SpeechInput,
    private val settings: SettingsRepository,
    engine: InferenceEngine,
) : ViewModel() {

    private val voiceNotice = MutableStateFlow<String?>(null)

    /** True only while this screen started the recognizer, so hands-free results aren't handled twice. */
    @Volatile private var ownsListening = false

    val state: StateFlow<ConversationState> =
        combine(memory.messages, coordinator.state, engine.state, voice.listening, voiceNotice) { m, r, e, l, n ->
            ConversationState(m, r, e, l, n)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConversationState())

    init {
        viewModelScope.launch {
            voice.listening.collect { s ->
                if (!ownsListening) return@collect
                when (s) {
                    is ListeningState.Heard -> {
                        ownsListening = false
                        if (voice.handleTranscript(s.text, coordinator::submit) == null) {
                            voiceNotice.value = "I didn't catch a request. Tap the mic and try again."
                        }
                    }
                    is ListeningState.Error -> { ownsListening = false; voiceNotice.value = s.reason }
                    else -> Unit
                }
            }
        }
    }

    fun send(text: String) = coordinator.submit(text)

    fun cancel() = coordinator.cancel()

    fun clear() = memory.clear()

    /** Called after the microphone permission is granted. Starts listening if the phone can recognize offline. */
    fun startVoice() {
        voiceNotice.value = null
        viewModelScope.launch {
            val language = settings.settings.value.language.toVoiceLanguage()
            when (val a = speechInput.availability(language)) {
                Availability.Available -> { ownsListening = true; voice.startListening(language) }
                is Availability.NeedsSetup -> voiceNotice.value = a.reason
                is Availability.NotImplemented -> voiceNotice.value = "Voice input is not available in this build."
            }
        }
    }

    fun stopVoice() = voice.stopListening()

    fun dismissVoiceNotice() {
        voiceNotice.value = null
        speechInput.reset()
    }

    fun voicePermissionDenied() {
        voiceNotice.value = "Microphone permission was not granted. You can still type requests."
    }
}
