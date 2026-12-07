package dev.personalai.agent.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.personalai.agent.core.memory.TaskOutcome
import dev.personalai.agent.ui.components.OpenAccessibilitySettingsButton
import dev.personalai.agent.ui.components.SectionCard
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.ui.components.StatusPill
import dev.personalai.agent.ui.components.StatusRow
import dev.personalai.agent.ui.components.Tone
import dev.personalai.agent.ui.theme.LocalStatusColors
import dev.personalai.agent.ui.toStatus
import java.text.DateFormat
import java.util.Date

@Composable
fun DashboardScreen(
    contentPadding: PaddingValues,
    onOpenConversation: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSecurity: () -> Unit,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp, end = 20.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { HeroCard(state) }

        item {
            SectionCard(title = "System status", subtitle = "Read live from this device") {
                val model = state.engine.toStatus(state.installedModels)
                StatusRow(Icons.Rounded.Memory, "On-device model", state.activeModelName?.let { "Selected: $it. ${model.detail}" } ?: model.detail, model.pill, model.tone)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val p = state.perception.toStatus("Reading the active app's interface.")
                val setupAction: (@Composable () -> Unit)? =
                    if (state.perception is Availability.NeedsSetup) { { OpenAccessibilitySettingsButton() } } else null
                StatusRow(Icons.Rounded.Visibility, "Accessibility service", p.detail, p.pill, p.tone, action = setupAction)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val x = state.execution.toStatus("Opening apps and performing actions.")
                StatusRow(Icons.Rounded.TouchApp, "Action execution", x.detail, x.pill, x.tone)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val net = state.network
                when {
                    net == null -> StatusRow(Icons.Rounded.WifiOff, "Privacy", "Checking…", "…", Tone.NEUTRAL)
                    net.isOffline -> StatusRow(
                        Icons.Rounded.WifiOff, "Privacy",
                        "Installed app has no network permission, so Android blocks all its traffic.",
                        "Offline", Tone.OK,
                    )
                    else -> StatusRow(
                        Icons.Rounded.WifiOff, "Privacy",
                        "Network permission present: ${net.networkPermissions.joinToString()}",
                        "Check build", Tone.DANGER,
                    )
                }
            }
        }

        item {
            SectionCard(title = "Quick actions") {
                QuickAction(Icons.AutoMirrored.Rounded.Chat, "Talk to the agent", "Type a request", onOpenConversation)
                QuickAction(Icons.Rounded.Download, "Import a model", "Add a .gguf or .task file from your storage", onOpenSettings)
                QuickAction(Icons.Rounded.Shield, "Security & permissions", "See what the agent will never touch", onOpenSecurity)
            }
        }

        if (state.recentTasks.isNotEmpty()) {
            item {
                SectionCard(title = "Recent tasks") {
                    val fmt = DateFormat.getTimeInstance(DateFormat.SHORT)
                    state.recentTasks.forEach { t ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(t.goal, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                Text(fmt.format(Date(t.finishedAtMillis)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val tone = when (t.outcome) {
                                TaskOutcome.COMPLETED -> Tone.OK
                                TaskOutcome.NEEDS_INPUT -> Tone.INFO
                                TaskOutcome.CANCELLED -> Tone.NEUTRAL
                                TaskOutcome.BLOCKED -> Tone.WARN
                                TaskOutcome.FAILED -> Tone.DANGER
                            }
                            StatusPill(t.outcome.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }, tone)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroCard(state: DashboardState) {
    val gradient = LocalStatusColors.current.heroGradient
    val running = state.run.isRunning
    val ready = state.engine.canGenerate
    Box(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(gradient)
            .padding(22.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(MaterialTheme.shapes.medium).background(Color.White.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White) }
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Personal Agent", style = MaterialTheme.typography.titleLarge, color = Color.White)
                    Text("Private. On-device. Under your control.", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f))
                }
            }
            Spacer(Modifier.height(4.dp))
            val (label, detail) = when {
                running -> "Working" to (state.run.goal ?: "Running a task")
                ready -> "Ready" to "Ask me to do something on your phone."
                else -> "Not ready" to "The agent needs an on-device model and the accessibility service. See status below."
            }
            Text(label, style = MaterialTheme.typography.headlineSmall, color = Color.White)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.88f))
            state.battery?.let {
                Text("Battery $it%", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.75f))
            }
        }
    }
}

@Composable
private fun QuickAction(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Icon(icon, null)
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
    }
}
