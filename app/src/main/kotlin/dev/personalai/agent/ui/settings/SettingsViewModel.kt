package dev.personalai.agent.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.personalai.agent.core.ai.ModelDescriptor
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
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repo: SettingsRepository,
    private val models: AndroidModelManager,
    private val memory: ConversationMemory,
    private val history: TaskHistory,
) : ViewModel() {

    val state: StateFlow<SettingsUiState> = combine(
        repo.settings,
        combine(models.installedModels, models.activeModelId, models.importState) { m, a, i -> Triple(m, a, i) },
        memory.messages,
        history.records,
    ) { s, (m, a, i), msgs, recs -> SettingsUiState(s, m, a, i, msgs.size, recs.size) }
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
    fun clearConversation() = memory.clear()
    fun clearHistory() = history.clear()
}
