package dev.personalai.agent.ui.monitor

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.core.model.RiskLevel
import dev.personalai.agent.core.orchestration.StepState
import dev.personalai.agent.core.orchestration.StepStatus
import dev.personalai.agent.ui.components.PlannedNote
import dev.personalai.agent.ui.components.ScreenHeader
import dev.personalai.agent.ui.components.SectionCard
import dev.personalai.agent.ui.components.StatusPill
import dev.personalai.agent.ui.components.Tone
import dev.personalai.agent.ui.components.toneColor
import dev.personalai.agent.ui.conversation.phaseLabel

@Composable
fun ExecutionMonitorScreen(contentPadding: PaddingValues, viewModel: ExecutionMonitorViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val run = state.run

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp, end = 20.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { ScreenHeader("Execution monitor", "What the agent is doing, step by step") }

        item {
            SectionCard(
                title = "Current task",
                trailing = { StatusPill(phaseLabel(run.phase), if (run.isRunning) Tone.INFO else Tone.NEUTRAL, pulsing = run.isRunning) },
            ) {
                Text(run.goal ?: "No task yet.", style = MaterialTheme.typography.bodyLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Current app: ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        run.currentApp ?: state.foregroundApp ?: when (state.perception) {
                            Availability.Available -> "unknown"
                            else -> "turn on the accessibility service to see this"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                state.lastCapture?.let { c ->
                    Text(
                        if (c.readable) "Last screen read: ${c.packageName}, ${c.elementCount} elements"
                        else "Last screen read: ${c.packageName.ifEmpty { "unknown app" }}, not read (protected or locked)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (run.isRunning) {
                    OutlinedButton(onClick = viewModel::cancel, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Close, null); Spacer(Modifier.size(8.dp)); Text("Cancel task")
                    }
                }
            }
        }

        if (state.pending.isNotEmpty()) {
            item {
                SectionCard(title = "Pending confirmations") {
                    state.pending.forEach { req ->
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(req.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                RiskPill(req.risk)
                            }
                            Text(req.detail, style = MaterialTheme.typography.bodyMedium)
                            Text(req.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { viewModel.reject(req.id) }, modifier = Modifier.weight(1f)) { Text("Decline") }
                                Button(onClick = { viewModel.approve(req.id) }, modifier = Modifier.weight(1f)) { Text("Approve") }
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "Plan", subtitle = if (run.outline.isEmpty()) null else "The model's outline for this task") {
                if (run.outline.isEmpty() && run.steps.isEmpty()) {
                    Text("Planned and completed actions appear here while a task runs.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                run.outline.forEachIndexed { i, line ->
                    Text("${i + 1}. $line", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        if (run.steps.isNotEmpty()) {
            item {
                SectionCard(title = "Actions", modifier = Modifier.animateContentSize()) {
                    run.steps.forEach { StepRow(it) }
                }
            }
        }

        run.lastError?.let { err ->
            item {
                SectionCard(title = "Last problem") {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Rounded.ErrorOutline, null, tint = toneColor(Tone.DANGER))
                        Spacer(Modifier.size(10.dp))
                        Text(err, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        item {
            PlannedNote("Action execution (Phase 4) is not in this build, so tasks stop before their first action. Every step and its reason are still shown here.")
        }
    }
}

@Composable
fun RiskPill(risk: RiskLevel) {
    when (risk) {
        RiskLevel.LOW -> StatusPill("Low risk", Tone.OK)
        RiskLevel.MEDIUM -> StatusPill("Medium risk", Tone.WARN)
        RiskLevel.HIGH -> StatusPill("High risk", Tone.DANGER)
    }
}

@Composable
private fun StepRow(step: StepStatus) {
    val (icon, tone) = when (step.state) {
        StepState.PENDING -> Icons.Rounded.RadioButtonUnchecked to Tone.NEUTRAL
        StepState.RUNNING -> Icons.Rounded.Sync to Tone.INFO
        StepState.DONE -> Icons.Rounded.CheckCircle to Tone.OK
        StepState.UNVERIFIED -> Icons.AutoMirrored.Rounded.HelpOutline to Tone.WARN
        StepState.FAILED -> Icons.Rounded.ErrorOutline to Tone.DANGER
        StepState.BLOCKED -> Icons.Rounded.Block to Tone.DANGER
        StepState.CANCELLED -> Icons.Rounded.Close to Tone.NEUTRAL
    }
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
        Icon(icon, null, tint = toneColor(tone), modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text(step.description, style = MaterialTheme.typography.bodyMedium)
            step.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        step.risk?.let { RiskPill(it) }
    }
}

@Composable
fun ConfirmationDialogHost(viewModel: ConfirmationViewModel = hiltViewModel()) {
    val requests by viewModel.requests.collectAsStateWithLifecycle()
    val req = requests.firstOrNull() ?: return
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { /* Must be answered explicitly; dismissing does not approve. */ },
        title = { Text(req.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RiskPill(req.risk)
                Text(req.detail, style = MaterialTheme.typography.bodyLarge)
                Text(req.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(
                onClick = { viewModel.approve(req.id) },
                colors = if (req.risk == RiskLevel.HIGH) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
            ) { Text("Approve") }
        },
        dismissButton = {
            Row {
                OutlinedButton(onClick = { viewModel.cancelTask() }) { Text("Stop task") }
                Spacer(Modifier.size(8.dp))
                OutlinedButton(onClick = { viewModel.reject(req.id) }) { Text("Decline") }
            }
        },
    )
}
