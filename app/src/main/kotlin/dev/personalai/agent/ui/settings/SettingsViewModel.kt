package dev.personalai.agent.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.personalai.agent.core.ai.ChatTurn
import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.ai.GenerationParams
import dev.personalai.agent.core.ai.InferenceUnavailableException
import dev.personalai.agent.core.ai.JsonActionParser
import dev.personalai.agent.core.ai.ModelDescriptor
import dev.personalai.agent.core.ai.Prompt
import dev.personalai.agent.core.ai.Role
import dev.personalai.agent.core.llm.GenerationStats
import dev.personalai.agent.core.llm.LlamaCppEngine
import kotlinx.coroutines.flow.MutableStateFlow
import dev.personalai.agent.core.data.AgentLanguage
import dev.personalai.agent.core.data.AgentSettings
import dev.personalai.agent.core.data.AndroidModelManager
import dev.personalai.agent.core.data.ImportState
import dev.personalai.agent.core.data.SettingsRepository
import dev.personalai.agent.core.data.ThemeMode
import dev.personalai.agent.core.memory.ConversationMemory
import dev.personalai.agent.core.memory.TaskHistory
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val settings: AgentSettings = AgentSettings(),
    val models: List<ModelDescriptor> = emptyList(),
    val activeModelId: String? = null,
    val importState: ImportState = ImportState.Idle,
    val conversationCount: Int = 0,
    val historyCount: Int = 0,
    val engine: EngineState = EngineState.NoModel,
    val selfTest: SelfTestState = SelfTestState.Idle,
)

sealed interface SelfTestState {
    data object Idle : SelfTestState
    data object Running : SelfTestState
    data class Done(val output: String, val stats: GenerationStats?, val validJson: Boolean) : SelfTestState
    data class Failed(val reason: String) : SelfTestState
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repo: SettingsRepository,
    private val models: AndroidModelManager,
    private val memory: ConversationMemory,
    private val history: TaskHistory,
    private val engine: LlamaCppEngine,
) : ViewModel() {

    private val selfTest = MutableStateFlow<SelfTestState>(SelfTestState.Idle)

    val state: StateFlow<SettingsUiState> = combine(
        repo.settings,
        combine(models.installedModels, models.activeModelId, models.importState) { m, a, i -> Triple(m, a, i) },
        memory.messages,
        history.records,
        combine(engine.state, selfTest) { e, t -> e to t },
    ) { s, (m, a, i), msgs, recs, (e, t) -> SettingsUiState(s, m, a, i, msgs.size, recs.size, e, t) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    private var importJob: Job? = null

    init {
        viewModelScope.launch { models.refresh() }
    }

    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch { repo.setThemeMode(mode) }
    }
    fun setLanguage(language: AgentLanguage) {
        viewModelScope.launch { repo.setLanguage(language) }
    }
    fun setAutoApproveMedium(enabled: Boolean) {
        viewModelScope.launch { repo.setAutoApproveMediumRisk(enabled) }
    }

    fun setAllowCoordinateGestures(enabled: Boolean) {
        viewModelScope.launch { repo.setAllowCoordinateGestures(enabled) }
    }

    fun importModel(uri: Uri) {
        if (importJob?.isActive == true) return
        importJob = viewModelScope.launch { models.import(uri) }
    }

    fun cancelImport() {
        importJob?.cancel()
        models.clearImportState()
    }

    fun dismissImportResult() = models.clearImportState()
    fun selectModel(id: String) {
        viewModelScope.launch { models.setActive(id) }
    }
    fun deleteModel(id: String) {
        viewModelScope.launch { models.delete(id) }
    }
    /**
     * Runs one short, real generation with the loaded model and reports its output and speed.
     * Uses the same JSON grammar as the planner.
     */
    fun runSelfTest() {
        if (selfTest.value == SelfTestState.Running) return
        selfTest.value = SelfTestState.Running
        viewModelScope.launch {
            selfTest.value = try {
                val out = engine.generate(
                    Prompt(
                        listOf(
                            ChatTurn(Role.SYSTEM, "You reply with one JSON object only."),
                            ChatTurn(Role.USER, "Introduce yourself in one sentence as {\"type\":\"answer\",\"message\":\"...\"}"),
                        ),
                    ),
                    GenerationParams(maxTokens = 96, timeoutMillis = 120_000),
                )
                val valid = runCatching { JsonActionParser().parse(out) }.isSuccess
                SelfTestState.Done(out, engine.lastStats.value, valid)
            } catch (e: InferenceUnavailableException) {
                SelfTestState.Failed(e.message ?: "The model is not ready.")
            }
        }
    }

    fun clearConversation() = memory.clear()
    fun clearHistory() = history.clear()
}
