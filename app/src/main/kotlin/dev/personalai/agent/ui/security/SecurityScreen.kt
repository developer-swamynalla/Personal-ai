package dev.personalai.agent.ui.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.personalai.agent.core.security.SecurityPolicy
import dev.personalai.agent.ui.components.OpenAccessibilitySettingsButton
import dev.personalai.agent.ui.components.ScreenHeader
import dev.personalai.agent.ui.components.SectionCard
import dev.personalai.agent.ui.components.StatusRow
import dev.personalai.agent.ui.components.Tone
import dev.personalai.agent.ui.components.formatBytes
import dev.personalai.agent.ui.toStatus

@Composable
fun SecurityScreen(contentPadding: PaddingValues, viewModel: SecurityViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmErase by remember { mutableStateOf(false) }
    var includeModels by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp, end = 20.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { ScreenHeader("Security & privacy", "Permissions, protections and your data") }

        item {
            SectionCard(title = "Permissions") {
                val a = state.perception.toStatus("Enabled in system settings.")
                StatusRow(
                    Icons.Rounded.AccessibilityNew, "Accessibility service", a.detail, a.pill, a.tone,
                    action = { OpenAccessibilitySettingsButton() },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                StatusRow(
                    Icons.Rounded.Mic, "Microphone",
                    if (state.microphoneGranted) "Granted." else "Not requested yet. Voice input (Phase 6) will ask for it when you first use it.",
                    if (state.microphoneGranted) "Granted" else "Phase 6",
                    if (state.microphoneGranted) Tone.OK else Tone.NEUTRAL,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val net = state.network
                StatusRow(
                    Icons.Rounded.WifiOff, "Network",
                    when {
                        net == null -> "Checking…"
                        net.isOffline -> "This APK requests no network permission. The build fails if any library adds one."
                        else -> "Unexpected: ${net.networkPermissions.joinToString()}"
                    },
                    if (net?.isOffline == true) "None" else if (net == null) "…" else "Present",
                    if (net?.isOffline == true) Tone.OK else if (net == null) Tone.NEUTRAL else Tone.DANGER,
                )
            }
        }

        item {
            SectionCard(title = "Model storage") {
                StatusRow(
                    Icons.Rounded.SdStorage, "${state.modelCount} model file(s)",
                    "Using ${formatBytes(state.modelBytes)} in private app storage. ${formatBytes(state.freeBytes)} free.",
                    if (state.modelCount > 0) "Stored" else "Empty",
                    if (state.modelCount > 0) Tone.OK else Tone.NEUTRAL,
                )
            }
        }

        item {
            SectionCard(title = "What the agent never does", subtitle = "Enforced by the security gate on every action") {
                listOf(
                    "Read or act on payment, UPI PIN, OTP, password, banking or biometric screens",
                    "Type PINs, OTPs or card numbers anywhere",
                    "Open payment links (upi:, intent:) or dial USSD codes",
                    "Act when it can't confirm a screen is safe (it fails closed)",
                    "Send, delete, buy, post or change security settings without your approval",
                ).forEach { line ->
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Rounded.Lock, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.size(10.dp))
                        Text(line, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text(
                    "Android does not reliably report secure (FLAG_SECURE) windows to accessibility services, so the agent also blocks by app and by on-screen wording.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SectionCard(
                title = "Protected apps",
                subtitle = "${SecurityPolicy.financialPackages.size} payment/banking and ${SecurityPolicy.sensitiveSystemPackages.size} system apps, plus any app whose package name contains bank, upi, wallet, pay…",
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    (SecurityPolicy.financialPackages + SecurityPolicy.sensitiveSystemPackages).sorted().forEach { pkg ->
                        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceVariant) {
                            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.AccountBalance, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.size(4.dp))
                                Text(pkg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "Local data", subtitle = "Conversation and task history live only in memory in this build") {
                state.lastErase?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Button(
                    onClick = { confirmErase = true },
                    enabled = !state.erasing,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(Icons.Rounded.DeleteForever, null); Spacer(Modifier.size(8.dp)); Text(if (state.erasing) "Deleting…" else "Delete all local data")
                }
            }
        }
    }

    if (confirmErase) {
        AlertDialog(
            onDismissRequest = { confirmErase = false },
            title = { Text("Delete local data?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This deletes the conversation, task history and settings. It can't be undone.")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = includeModels, onCheckedChange = { includeModels = it })
                        Text("Also delete model files (${formatBytes(state.modelBytes)})")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { confirmErase = false; viewModel.erase(includeModels) }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmErase = false }) { Text("Keep") } },
        )
    }
}
