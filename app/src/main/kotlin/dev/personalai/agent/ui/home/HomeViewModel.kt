package dev.personalai.agent.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.ai.InferenceEngine
import dev.personalai.agent.core.data.AgentSettings
import dev.personalai.agent.core.data.AndroidModelManager
import dev.personalai.agent.core.data.SettingsRepository
import dev.personalai.agent.core.memory.Author
import dev.personalai.agent.core.memory.ConversationMemory
import dev.personalai.agent.core.memory.ConversationMessage
import dev.personalai.agent.core.model.ActionPerformer
import dev.personalai.agent.core.model.Availability
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the Home and Setup screens need to know about the phone's real readiness. */
data class Readiness(
    val settings: AgentSettings = AgentSettings(),
    val engine: EngineState = EngineState.NoModel,
    val installedModels: Int = 0,
    val accessibility: Availability = Availability.NeedsSetup(""),
    val lastRequest: ConversationMessage? = null,
    val lastReply: ConversationMessage? = null,
) {
    val hasModel: Boolean get() = installedModels > 0
    val accessibilityOn: Boolean get() = accessibility is Availability.Available

    /** Everything set up: the model can plan and the agent can tap and type in other apps. */
    val fullyReady: Boolean get() = hasModel && accessibilityOn
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    settings: SettingsRepository,
    engine: InferenceEngine,
    private val models: AndroidModelManager,
    performer: ActionPerformer,
    memory: ConversationMemory,
) : ViewModel() {

    val state: StateFlow<Readiness> = combine(
        settings.settings,
        engine.state,
        models.installedModels,
        performer.availability,
        memory.messages,
    ) { s, e, installed, a, messages ->
        Readiness(
            settings = s,
            engine = e,
            installedModels = installed.size,
            accessibility = a,
            lastRequest = messages.lastOrNull { it.author == Author.USER },
            lastReply = messages.lastOrNull { it.author != Author.USER },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Readiness())

    fun refresh() {
        viewModelScope.launch { models.refresh() }
    }
}
