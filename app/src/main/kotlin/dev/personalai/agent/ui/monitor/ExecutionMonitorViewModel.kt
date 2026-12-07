package dev.personalai.agent.ui.monitor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.personalai.agent.core.memory.TaskHistory
import dev.personalai.agent.core.memory.TaskRecord
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.platform.accessibility.AccessibilityController
import dev.personalai.agent.platform.accessibility.CaptureSummary
import dev.personalai.agent.core.orchestration.AgentCoordinator
import dev.personalai.agent.core.orchestration.AgentRunState
import dev.personalai.agent.core.security.ConfirmationManager
import dev.personalai.agent.core.security.ConfirmationRequest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class MonitorState(
    val run: AgentRunState = AgentRunState(),
    val pending: List<ConfirmationRequest> = emptyList(),
    val history: List<TaskRecord> = emptyList(),
    val perception: Availability = Availability.NotImplemented(3),
    val foregroundApp: String? = null,
    val lastCapture: CaptureSummary? = null,
)

@HiltViewModel
class ExecutionMonitorViewModel @Inject constructor(
    private val coordinator: AgentCoordinator,
    private val confirmations: ConfirmationManager,
    history: TaskHistory,
    accessibility: AccessibilityController,
) : ViewModel() {
    val state: StateFlow<MonitorState> =
        combine(
            coordinator.state,
            confirmations.requests,
            history.records,
            accessibility.availability,
            combine(accessibility.foregroundPackage, accessibility.lastCapture) { f, c -> f to c },
        ) { r, p, h, a, (f, c) ->
            MonitorState(r, p, h, a, f, c)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MonitorState())

    fun cancel() = coordinator.cancel()
    fun approve(id: String) = confirmations.approve(id)
    fun reject(id: String) = confirmations.reject(id)
}

/** Drives the app-wide confirmation dialog. */
@HiltViewModel
class ConfirmationViewModel @Inject constructor(
    private val confirmations: ConfirmationManager,
    private val coordinator: AgentCoordinator,
) : ViewModel() {
    val requests: StateFlow<List<ConfirmationRequest>> = confirmations.requests
    fun approve(id: String) = confirmations.approve(id)
    fun reject(id: String) = confirmations.reject(id)
    fun cancelTask() = coordinator.cancel()
}
