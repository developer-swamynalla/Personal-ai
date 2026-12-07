package dev.personalai.agent.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.ai.InferenceEngine
import dev.personalai.agent.core.data.AndroidModelManager
import dev.personalai.agent.core.data.DeviceStatusRepository
import dev.personalai.agent.core.data.NetworkPolicyStatus
import dev.personalai.agent.core.memory.TaskHistory
import dev.personalai.agent.core.memory.TaskRecord
import dev.personalai.agent.core.model.ActionPerformer
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.core.model.ScreenReader
import dev.personalai.agent.core.orchestration.AgentCoordinator
import dev.personalai.agent.core.orchestration.AgentRunState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DashboardState(
    val engine: EngineState = EngineState.NoModel,
    val installedModels: Int = 0,
    val activeModelName: String? = null,
    val perception: Availability = Availability.NotImplemented(3),
    val execution: Availability = Availability.NotImplemented(4),
    val network: NetworkPolicyStatus? = null,
    val battery: Int? = null,
    val run: AgentRunState = AgentRunState(),
    val recentTasks: List<TaskRecord> = emptyList(),
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    engine: InferenceEngine,
    private val models: AndroidModelManager,
    screenReader: ScreenReader,
    performer: ActionPerformer,
    private val device: DeviceStatusRepository,
    coordinator: AgentCoordinator,
    history: TaskHistory,
) : ViewModel() {

    private val deviceState = MutableStateFlow<Pair<NetworkPolicyStatus?, Int?>>(null to null)

    val state: StateFlow<DashboardState> = combine(
        combine(engine.state, models.installedModels, models.activeModelId) { e, list, active ->
            Triple(e, list, list.firstOrNull { it.id == active }?.displayName)
        },
        combine(screenReader.availability, performer.availability) { p, x -> p to x },
        deviceState,
        coordinator.state,
        history.records,
    ) { (e, list, activeName), (p, x), (net, battery), run, records ->
        DashboardState(e, list.size, activeName, p, x, net, battery, run, records.take(5))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardState())

    /** Re-reads device state; called whenever the screen resumes. */
    fun refresh() {
        viewModelScope.launch {
            models.refresh()
            deviceState.value = device.networkPolicy() to device.batteryPercent()
        }
    }
}
