package dev.personalai.agent.ui.approval

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.personalai.agent.core.data.SettingsRepository
import dev.personalai.agent.core.orchestration.AgentCoordinator
import dev.personalai.agent.core.security.ConfirmationManager
import dev.personalai.agent.core.security.ConfirmationRequest
import dev.personalai.agent.core.model.RiskLevel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class ConfirmationViewModel @Inject constructor(
    private val confirmations: ConfirmationManager,
    private val coordinator: AgentCoordinator,
    settings: SettingsRepository,
) : ViewModel() {
    val requests: StateFlow<List<ConfirmationRequest>> = confirmations.requests
    val settings = settings.settings
    fun approve(id: String) = confirmations.approve(id)
    fun reject(id: String) = confirmations.reject(id)
    fun cancelTask() = coordinator.cancel()
}

/**
 * "Needs your OK" card, shown over any screen while the agent waits. It can't be dismissed by
 * tapping outside or Back: only Yes, No or Stop answer it, and anything else leaves the task waiting
 * (the coordinator's timeout then counts as No).
 */
@Composable
fun ApprovalDialogHost(viewModel: ConfirmationViewModel = hiltViewModel()) {
    val requests by viewModel.requests.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val req = requests.firstOrNull() ?: return
    val honorific = settings.honorific
    val action = req.title.replaceFirstChar { it.lowercase() }.trimEnd('.')
    val question = if (honorific.isBlank()) "Shall I $action?" else "$honorific, shall I $action?"
    val high = req.risk == RiskLevel.HIGH

    Dialog(
        onDismissRequest = { },
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Surface(shape = RoundedCornerShape(12.dp), color = (if (high) MaterialTheme.colorScheme.error else Color(0xFFF5A524)).copy(alpha = 0.18f)) {
                    Text(
                        if (high) "HIGH RISK · NEEDS YOUR OK" else "NEEDS YOUR OK",
                        color = if (high) MaterialTheme.colorScheme.error else Color(0xFFF5A524),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
                Text(question, style = MaterialTheme.typography.headlineSmall)
                if (req.detail.isNotBlank()) {
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface) {
                        Text(req.detail, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().padding(14.dp))
                    }
                }
                Text(req.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { viewModel.reject(req.id) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.weight(1f).height(58.dp),
                    ) { Text("No", style = MaterialTheme.typography.titleMedium) }
                    Button(
                        onClick = { viewModel.approve(req.id) },
                        colors = if (high) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.weight(1f).height(58.dp),
                    ) { Text("Yes", style = MaterialTheme.typography.titleMedium) }
                }
                if (settings.handsFree) {
                    Text(
                        "If you started with \"Hey ${settings.agentName}\", you can also just say yes or no.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                TextButton(onClick = viewModel::cancelTask, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Stop the whole task") }
            }
        }
    }
}
