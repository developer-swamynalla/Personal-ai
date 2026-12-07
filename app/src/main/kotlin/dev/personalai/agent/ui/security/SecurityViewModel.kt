package dev.personalai.agent.ui.security

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.personalai.agent.core.data.AndroidModelManager
import dev.personalai.agent.core.data.DeviceStatusRepository
import dev.personalai.agent.core.data.EraseScope
import dev.personalai.agent.core.data.LocalDataEraser
import dev.personalai.agent.core.data.NetworkPolicyStatus
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.core.model.ScreenReader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SecurityState(
    val network: NetworkPolicyStatus? = null,
    val microphoneGranted: Boolean = false,
    val perception: Availability = Availability.NotImplemented(3),
    val modelBytes: Long = 0,
    val freeBytes: Long = 0,
    val modelCount: Int = 0,
    val erasing: Boolean = false,
    val lastErase: String? = null,
)

@HiltViewModel
class SecurityViewModel @Inject constructor(
    private val device: DeviceStatusRepository,
    private val models: AndroidModelManager,
    private val eraser: LocalDataEraser,
    screenReader: ScreenReader,
) : ViewModel() {

    private val local = MutableStateFlow(SecurityState())

    val state: StateFlow<SecurityState> = combine(local, screenReader.availability, models.installedModels) { s, a, m ->
        s.copy(perception = a, modelCount = m.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SecurityState())

    fun refresh() {
        viewModelScope.launch {
            models.refresh()
            local.value = local.value.copy(
                network = device.networkPolicy(),
                microphoneGranted = device.isMicrophoneGranted(),
                modelBytes = models.storageUsedBytes(),
                freeBytes = models.storageFreeBytes(),
            )
        }
    }

    fun erase(includeModels: Boolean) {
        viewModelScope.launch {
            local.value = local.value.copy(erasing = true)
            eraser.erase(EraseScope(models = includeModels))
            local.value = local.value.copy(
                erasing = false,
                lastErase = if (includeModels) "Deleted conversation, task history, settings and model files."
                else "Deleted conversation, task history and settings.",
            )
            refresh()
        }
    }
}
