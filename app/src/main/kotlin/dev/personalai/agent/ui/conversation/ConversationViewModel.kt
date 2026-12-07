package dev.personalai.agent.ui.conversation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.ai.InferenceEngine
import dev.personalai.agent.core.memory.ConversationMemory
import dev.personalai.agent.core.memory.ConversationMessage
import dev.personalai.agent.core.orchestration.AgentCoordinator
import dev.personalai.agent.core.orchestration.AgentRunState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class ConversationState(
    val messages: List<ConversationMessage> = emptyList(),
    val run: AgentRunState = AgentRunState(),
    val engine: EngineState = EngineState.NoModel,
)

@HiltViewModel
class ConversationViewModel @Inject constructor(
    private val coordinator: AgentCoordinator,
    private val memory: ConversationMemory,
    engine: InferenceEngine,
) : ViewModel() {

    val state: StateFlow<ConversationState> =
        combine(memory.messages, coordinator.state, engine.state) { m, r, e -> ConversationState(m, r, e) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConversationState())

    fun send(text: String) = coordinator.submit(text)

    fun cancel() = coordinator.cancel()

    fun clear() = memory.clear()
}
