package dev.personalai.agent.ui.conversation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.personalai.agent.core.memory.Author
import dev.personalai.agent.core.memory.ConversationMessage
import dev.personalai.agent.core.orchestration.TaskPhase
import dev.personalai.agent.ui.components.PlannedNote
import dev.personalai.agent.ui.components.ScreenHeader
import dev.personalai.agent.ui.components.StatusPill
import dev.personalai.agent.ui.components.Tone

@Composable
fun ConversationScreen(contentPadding: PaddingValues, viewModel: ConversationViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.lastIndex)
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding())
            .imePadding(),
    ) {
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            ScreenHeader("Agent", "Text requests. Everything runs on this phone.", Modifier.weight(1f))
            if (state.messages.isNotEmpty() && !state.run.isRunning) {
                IconButton(onClick = viewModel::clear) { Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear conversation") }
            }
        }

        AnimatedVisibility(state.run.isRunning, enter = fadeIn() + slideInVertically(), exit = fadeOut()) {
            RunBanner(phase = state.run.phase, goal = state.run.goal, onCancel = viewModel::cancel)
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.messages.isEmpty()) {
                item {
                    EmptyConversation(engineReady = state.engine.canGenerate)
                }
            }
            items(state.messages, key = { it.id }) { MessageBubble(it) }
        }

        Surface(tonalElevation = 2.dp, color = MaterialTheme.colorScheme.surface) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Ask the agent…") },
                    shape = MaterialTheme.shapes.large,
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (input.isNotBlank() && viewModel.send(input)) input = ""
                    }),
                )
                Spacer(Modifier.size(8.dp))
                if (state.run.isRunning) {
                    FilledIconButton(onClick = viewModel::cancel) { Icon(Icons.Rounded.Stop, contentDescription = "Cancel task") }
                } else {
                    FilledIconButton(
                        onClick = { if (viewModel.send(input)) input = "" },
                        enabled = input.isNotBlank(),
                    ) { Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send") }
                }
            }
        }
    }
}

@Composable
private fun RunBanner(phase: TaskPhase, goal: String?, onCancel: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(phaseLabel(phase), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    goal?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, color = MaterialTheme.colorScheme.onPrimaryContainer) }
                }
                OutlinedButton(onClick = onCancel) { Text("Cancel") }
            }
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

fun phaseLabel(phase: TaskPhase): String = when (phase) {
    TaskPhase.IDLE -> "Idle"
    TaskPhase.UNDERSTANDING -> "Understanding"
    TaskPhase.PLANNING -> "Planning"
    TaskPhase.INSPECTING -> "Reading the screen"
    TaskPhase.VALIDATING -> "Checking safety"
    TaskPhase.AWAITING_CONFIRMATION -> "Waiting for your approval"
    TaskPhase.EXECUTING -> "Acting"
    TaskPhase.VERIFYING -> "Verifying"
    TaskPhase.REPORTING -> "Reporting"
}

@Composable
private fun EmptyConversation(engineReady: Boolean) {
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("What should I do?", style = MaterialTheme.typography.titleLarge)
        Text(
            "Example: \"Open WhatsApp, find Rahul, and send him a message saying I will call tomorrow.\" " +
                "Anything that sends, deletes, buys or publishes waits for your approval.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!engineReady) {
            PlannedNote("No model is loaded yet. Import a .gguf model in Settings; until then the app replies with a status message, not AI.")
        }
        PlannedNote(
            "This build answers questions and plans tasks on-device, and reads the current screen when the accessibility " +
                "service is on. Acting in apps (Phase 4) is not in this build yet, so device tasks stop at the first action and say why. " +
                "Voice arrives in Phase 6.",
        )
    }
}

@Composable
private fun MessageBubble(message: ConversationMessage) {
    val isUser = message.author == Author.USER
    Box(Modifier.fillMaxWidth(), contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(horizontalAlignment = if (isUser) Alignment.End else Alignment.Start) {
            if (!isUser) {
                StatusPill(
                    if (message.author == Author.AGENT) "On-device model" else "App status",
                    if (message.author == Author.AGENT) Tone.INFO else Tone.NEUTRAL,
                    Modifier.padding(bottom = 4.dp),
                )
            }
            Surface(
                modifier = Modifier.widthIn(max = 320.dp),
                shape = MaterialTheme.shapes.large,
                color = when (message.author) {
                    Author.USER -> MaterialTheme.colorScheme.primary
                    Author.AGENT -> MaterialTheme.colorScheme.surfaceContainerHigh
                    Author.SYSTEM -> MaterialTheme.colorScheme.surfaceVariant
                },
            ) {
                Text(
                    message.text,
                    Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}
