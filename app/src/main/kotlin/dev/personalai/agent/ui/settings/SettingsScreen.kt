package dev.personalai.agent.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import dev.personalai.agent.handsfree.HandsFreeService
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.personalai.agent.core.ai.ModelDescriptor
import dev.personalai.agent.core.data.AgentLanguage
import dev.personalai.agent.core.data.ImportState
import dev.personalai.agent.core.data.ThemeMode
import dev.personalai.agent.core.memory.PersistenceStatus
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.ui.components.PlannedNote
import dev.personalai.agent.ui.components.ScreenHeader
import dev.personalai.agent.ui.components.SectionCard
import dev.personalai.agent.ui.components.StatusPill
import dev.personalai.agent.ui.components.Tone
import dev.personalai.agent.ui.components.formatBytes
import dev.personalai.agent.ui.toStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    contentPadding: PaddingValues,
    onOpenSetup: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    var showAdvanced by remember { mutableStateOf(false) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<ModelDescriptor?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importModel(uri)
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
        item { ScreenHeader("Settings", "Stored only on this phone") }

        item {
            SectionCard(title = "Assistant", subtitle = "Who answers and how they address you") {
                NameField("Name", state.settings.agentName, onSave = viewModel::setAgentName)
                NameField("Call me", state.settings.honorific, onSave = viewModel::setHonorific)
                Text(
                    "The wake word stays \"Hey Mitra\" / \"Hello Mitra\" even if you change the name, because it is built into the offline voice model.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenSetup) { Text("Setup checklist") }
                    OutlinedButton(onClick = onOpenPrivacy) { Text("Privacy & safety") }
                }
            }
        }

        item {
            SectionCard(title = "Voice", subtitle = "Hands-free and spoken replies, ${state.settings.language.displayName}") {
                VoiceAvailabilityRow("Speech recognition (on-device)", state.voice.input)
                VoiceAvailabilityRow("Spoken replies (offline voice)", state.voice.output)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = viewModel::checkVoice) { Text("Check again") }
                    val input = state.voice.input
                    if (input is Availability.NeedsSetup && input.reason.contains("not installed")) {
                        Button(onClick = viewModel::downloadSpeechPack) { Text("Download speech pack") }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                HandsFreeRow(
                    agentName = state.settings.agentName,
                    enabled = state.settings.handsFree,
                    availability = state.voice.wakeWord,
                    onChange = viewModel::setHandsFree,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow(
                    title = "Speak responses",
                    body = "Reads agent replies aloud using an offline voice only. Numbers and emails are not read out.",
                    checked = state.settings.speakResponses,
                    onChange = viewModel::setSpeakResponses,
                )
            }
        }
        item {
            SectionCard(title = "Language", subtitle = "Language the agent replies in") {
                AgentLanguage.entries.forEach { lang ->
                    Row(
                        Modifier.fillMaxWidth().selectable(state.settings.language == lang, role = Role.RadioButton, onClick = { viewModel.setLanguage(lang) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = state.settings.language == lang, onClick = null)
                        Spacer(Modifier.size(8.dp))
                        Text(lang.displayName)
                    }
                }
                PlannedNote("Telugu replies depend on the model you load. Voice uses this language too; see Voice below.")
            }
        }

        item {
            SectionCard(title = "AI model", subtitle = "Pick a model file you already have. The app never downloads anything.") {
                if (state.models.isEmpty()) {
                    Text("No models installed.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                state.models.forEach { m ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = m.id == state.activeModelId, role = Role.RadioButton, onClick = { viewModel.selectModel(m.id) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = m.id == state.activeModelId, onClick = null)
                        Spacer(Modifier.size(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(m.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${m.format.runtime} · ${formatBytes(m.sizeBytes)}" + if (m.headerVerified) "" else " · header not verified",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { pendingDelete = m }) { Icon(Icons.Rounded.Delete, contentDescription = "Delete ${m.displayName}") }
                    }
                }
                when (val imp = state.importState) {
                    is ImportState.Copying -> {
                        Text("Importing ${imp.fileName}: ${formatBytes(imp.copiedBytes)}" + (imp.totalBytes?.let { " of ${formatBytes(it)}" } ?: ""), style = MaterialTheme.typography.bodySmall)
                        val total = imp.totalBytes
                        if (total != null && total > 0) LinearProgressIndicator(progress = { imp.copiedBytes.toFloat() / total }, Modifier.fillMaxWidth())
                        else LinearProgressIndicator(Modifier.fillMaxWidth())
                        OutlinedButton(onClick = viewModel::cancelImport) { Text("Cancel import") }
                    }
                    is ImportState.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusPill("Import failed", Tone.DANGER); Spacer(Modifier.size(8.dp))
                        Text(imp.reason, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = viewModel::dismissImportResult) { Text("OK") }
                    }
                    is ImportState.Imported -> Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusPill("Imported", Tone.OK); Spacer(Modifier.size(8.dp))
                        Text(imp.model.displayName, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = viewModel::dismissImportResult) { Text("OK") }
                    }
                    ImportState.Idle -> Unit
                }
                Button(
                    onClick = { picker.launch(arrayOf("*/*")) },
                    enabled = state.importState !is ImportState.Copying,
                    modifier = Modifier.fillMaxWidth(),
                ) { Icon(Icons.Rounded.FileOpen, null); Spacer(Modifier.size(8.dp)); Text("Import model file") }
                Text(
                    "Use an instruction-tuned .gguf model, for example Qwen2.5-3B-Instruct or Llama-3.2-3B-Instruct " +
                        "quantized to Q4_K_M (about 2 GB). The selected model loads automatically and runs on the CPU.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            TextButton(onClick = { showAdvanced = !showAdvanced }) {
                Text(if (showAdvanced) "Hide advanced settings" else "Show advanced settings")
            }
        }

        if (showAdvanced) item {
            val engineStatus = state.engine.toStatus(state.models.size)
            SectionCard(title = "Model test", subtitle = "One short real generation, with measured speed", trailing = { StatusPill(engineStatus.pill, engineStatus.tone) }) {
                Text(engineStatus.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when (val t = state.selfTest) {
                    SelfTestState.Idle -> Unit
                    SelfTestState.Running -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    is SelfTestState.Failed -> Text(t.reason, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    is SelfTestState.Done -> {
                        Text(t.output, style = MaterialTheme.typography.bodyMedium)
                        StatusPill(if (t.validJson) "Valid agent JSON" else "Output not usable as a plan", if (t.validJson) Tone.OK else Tone.WARN)
                        t.stats?.let {
                            Text(
                                "Prompt: %d tokens (%d from cache) at %.1f tok/s · Reply: %d tokens at %.1f tok/s".format(
                                    it.promptTokens, it.reusedPromptTokens, it.promptTokensPerSecond, it.generatedTokens, it.generationTokensPerSecond,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Button(
                    onClick = viewModel::runSelfTest,
                    enabled = state.engine.canGenerate && state.selfTest != SelfTestState.Running,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Run model test") }
            }
        }

        if (showAdvanced) item {
            SectionCard(title = "Appearance") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ThemeMode.entries.forEachIndexed { i, mode ->
                        SegmentedButton(
                            selected = state.settings.themeMode == mode,
                            onClick = { viewModel.setTheme(mode) },
                            shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
                        ) { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) }
                    }
                }
            }
        }

        if (showAdvanced) item {
            SectionCard(title = "Automation permissions") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Skip approval for medium-risk actions", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Typing drafts, creating calendar entries and similar edits run without asking. " +
                                "High-risk actions (send, delete, buy, publish) always ask, whatever this is set to.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.size(12.dp))
                    Switch(checked = state.settings.autoApproveMediumRisk, onCheckedChange = viewModel::setAutoApproveMedium)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Allow coordinate taps and swipes", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Used only when an app doesn't expose a tappable or scrollable element. Off by default because " +
                                "taps by position are less precise.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.size(12.dp))
                    Switch(checked = state.settings.allowCoordinateGestures, onCheckedChange = viewModel::setAllowCoordinateGestures)
                }
            }
        }

        item {
            SectionCard(title = "Local memory", subtitle = "Stays on this phone") {
                SwitchRow(
                    title = "Remember conversation",
                    body = "Keeps the chat after the app closes, in a file encrypted with an Android Keystore key. " +
                        "Numbers, emails and payment handles are removed before saving. Turning this off deletes the file and key.",
                    checked = state.settings.rememberConversation,
                    onChange = viewModel::setRememberConversation,
                )
                if (state.settings.rememberConversation) {
                    val (label, tone) = when (val p = state.persistence) {
                        PersistenceStatus.Off -> "Starting…" to Tone.NEUTRAL
                        is PersistenceStatus.Saved -> "Saved, encrypted (${p.messageCount} messages)" to Tone.OK
                        is PersistenceStatus.Failed -> "Not saved: ${p.reason}" to Tone.DANGER
                    }
                    StatusPill(label, tone)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Conversation: ${state.conversationCount} messages", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = viewModel::clearConversation, enabled = state.conversationCount > 0) { Text("Clear") }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Task history: ${state.historyCount} tasks", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = viewModel::clearHistory, enabled = state.historyCount > 0) { Text("Clear") }
                }
            }
        }

    }

    pendingDelete?.let { m ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete ${m.displayName}?") },
            text = { Text("Frees ${formatBytes(m.sizeBytes)}. You can import it again later.") },
            confirmButton = { TextButton(onClick = { viewModel.deleteModel(m.id); pendingDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Keep") } },
        )
    }
}

/**
 * Hands-free toggle. Turning it on asks for the microphone (and, on Android 13+, notification)
 * permission first; the service only starts when the microphone permission is granted.
 */
/** Text field that saves when the keyboard's Done is pressed or focus leaves it. */
@Composable
private fun NameField(label: String, value: String, onSave: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it.take(24) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) onSave(text) }),
        modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused && text.isNotBlank() && text != value) onSave(text) },
    )
}

@Composable
internal fun HandsFreeRow(
    agentName: String,
    enabled: Boolean,
    availability: Availability?,
    onChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    var denied by remember { mutableStateOf(false) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val mic = result[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        denied = !mic
        if (mic) {
            onChange(true)
            HandsFreeService.start(context)
        }
    }
    val ready = availability is Availability.Available
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SwitchRow(
            title = "Hands-free (\"Hey $agentName\")",
            body = "Listens for \"Hey $agentName\" or \"Hello $agentName\" from any app, fully offline. " +
                "Shows a permanent notification and uses some battery.",
            checked = enabled,
            enabled = ready || enabled,
            onChange = { on ->
                if (on) {
                    val wanted = buildList {
                        add(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    permissions.launch(wanted.toTypedArray())
                } else {
                    onChange(false)
                    HandsFreeService.stop(context)
                }
            },
        )
        when {
            availability == null -> Text("Checking wake-word model…", style = MaterialTheme.typography.bodySmall)
            availability is Availability.NeedsSetup -> Text(availability.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            else -> Unit
        }
        if (denied) {
            Text("Microphone permission is needed for hands-free.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun SwitchRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.size(12.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun VoiceAvailabilityRow(label: String, availability: Availability?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            when (availability) {
                null -> StatusPill("Checking", Tone.NEUTRAL)
                Availability.Available -> StatusPill("Ready", Tone.OK)
                is Availability.NeedsSetup -> StatusPill("Not ready", Tone.WARN)
                is Availability.NotImplemented -> StatusPill("Planned", Tone.NEUTRAL)
            }
        }
        if (availability is Availability.NeedsSetup) {
            Text(availability.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
