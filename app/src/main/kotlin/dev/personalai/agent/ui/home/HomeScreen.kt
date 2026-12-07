package dev.personalai.agent.ui.home

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.orchestration.StepState
import dev.personalai.agent.core.orchestration.TaskPhase
import dev.personalai.agent.core.voice.ListeningState
import dev.personalai.agent.ui.conversation.ConversationViewModel
import java.util.Calendar

private val OrbIdle = Brush.radialGradient(listOf(Color(0xFFC9B8FF), Color(0xFF7B5CFF), Color(0xFF3A1F9E)))
private val OrbListening = Brush.radialGradient(listOf(Color(0xFFBFF5DF), Color(0xFF33C48D), Color(0xFF0F6A4A)))
private val OrbWorking = Brush.radialGradient(listOf(Color(0xFFFFE2B8), Color(0xFFF5A524), Color(0xFF8A4F00)))
private val Good = Color(0xFF33C48D)
private val Warn = Color(0xFFF5A524)

/**
 * The only main screen: one big mic button. Shows what was heard, the live steps while a task
 * runs, and the last reply. Everything shown comes from the real coordinator and recognizer.
 */
@Composable
fun HomeScreen(
    contentPadding: PaddingValues,
    onOpenSettings: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenChat: () -> Unit,
    home: HomeViewModel = hiltViewModel(),
    conversation: ConversationViewModel = hiltViewModel(),
) {
    val ready by home.state.collectAsStateWithLifecycle()
    val convo by conversation.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) { home.refresh() }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) conversation.startVoice() else conversation.voicePermissionDenied()
    }
    fun onMic() {
        when {
            convo.listening is ListeningState.Listening -> conversation.stopVoice()
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> conversation.startVoice()
            else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val name = ready.settings.agentName.ifBlank { "Mitra" }
    val honorific = ready.settings.honorific
    val listening = convo.listening as? ListeningState.Listening
    val run = convo.run

    Column(
        Modifier.fillMaxSize().padding(contentPadding).padding(horizontal = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Top bar: name, readiness pill, chat history, settings.
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            ReadinessPill(ready, onOpenSetup)
            Spacer(Modifier.size(8.dp))
            FilledTonalIconButton(onClick = onOpenChat) { Icon(Icons.AutoMirrored.Rounded.Chat, "Type or see the chat") }
            FilledTonalIconButton(onClick = onOpenSettings) { Icon(Icons.Rounded.Settings, "Settings") }
        }

        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(28.dp))
            when {
                listening != null -> {
                    Text("Listening…", style = MaterialTheme.typography.titleLarge, color = Good)
                    if (listening.partialText.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text("\"${listening.partialText}\"", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    }
                }
                run.isRunning -> {
                    run.goal?.let { Text("\"$it\"", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center) }
                    Spacer(Modifier.height(10.dp))
                    Text(phaseText(run.phase, honorific), style = MaterialTheme.typography.titleMedium, color = Good)
                }
                else -> {
                    Text("${greeting()}, $honorific", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Text("How can I help?", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Spacer(Modifier.height(36.dp))
            MicOrb(
                state = when {
                    listening != null -> OrbState.Listening
                    run.isRunning -> OrbState.Working
                    else -> OrbState.Idle
                },
                onClick = ::onMic,
            )
            Spacer(Modifier.height(28.dp))

            if (run.isRunning && run.steps.isNotEmpty()) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    run.steps.takeLast(5).forEach { s ->
                        val (mark, color) = when (s.state) {
                            StepState.DONE -> "✓" to Good
                            StepState.RUNNING, StepState.PENDING -> "◌" to MaterialTheme.colorScheme.onSurfaceVariant
                            StepState.UNVERIFIED -> "?" to Warn
                            else -> "✕" to MaterialTheme.colorScheme.error
                        }
                        Row { Text(mark, color = color, modifier = Modifier.size(24.dp)); Text(s.description, style = MaterialTheme.typography.bodyLarge) }
                    }
                }
            } else if (listening == null) {
                Text(
                    hintText(name, ready.settings.handsFree),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }

            convo.voiceNotice?.let { notice ->
                Spacer(Modifier.height(16.dp))
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.errorContainer) {
                    Column(Modifier.padding(14.dp)) {
                        Text(notice, color = MaterialTheme.colorScheme.onErrorContainer)
                        TextButton(onClick = conversation::dismissVoiceNotice) { Text("OK") }
                    }
                }
            }
        }

        if (run.isRunning) {
            Button(
                onClick = conversation::cancel,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer),
                modifier = Modifier.padding(bottom = 20.dp).height(56.dp),
                shape = RoundedCornerShape(28.dp),
            ) {
                Icon(Icons.Rounded.Stop, null)
                Spacer(Modifier.size(8.dp))
                Text("Stop", style = MaterialTheme.typography.titleMedium)
            }
        } else if (ready.lastReply != null) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp).clickable(onClick = onOpenChat),
            ) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                    ready.lastRequest?.let {
                        Text("You: ${it.text}", maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("$name: ${ready.lastReply!!.text}", maxLines = 3, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

private enum class OrbState { Idle, Listening, Working }

@Composable
private fun MicOrb(state: OrbState, onClick: () -> Unit) {
    val pulse = rememberInfiniteTransition(label = "orb")
    val scale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = if (state == OrbState.Idle) 1f else 1.08f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "scale",
    )
    val brush = when (state) {
        OrbState.Idle -> OrbIdle
        OrbState.Listening -> OrbListening
        OrbState.Working -> OrbWorking
    }
    val label = when (state) {
        OrbState.Idle -> "Tap to speak"
        OrbState.Listening -> "Stop listening"
        OrbState.Working -> "Speak again"
    }
    Box(
        Modifier
            .size(200.dp)
            .scale(scale)
            .background(brush, CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Mic, null, tint = Color.White, modifier = Modifier.size(72.dp))
    }
}

@Composable
private fun ReadinessPill(ready: Readiness, onOpenSetup: () -> Unit) {
    val (text, color) = when {
        ready.engine is EngineState.Loading -> "Loading brain…" to Warn
        ready.fullyReady -> "● Ready · Offline" to Good
        else -> "● Finish setup" to Warn
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = color.copy(alpha = 0.16f),
        modifier = Modifier.clickable(onClick = onOpenSetup),
    ) {
        Text(text, color = color, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
    }
}

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    else -> "Good evening"
}

private fun hintText(name: String, handsFree: Boolean): String =
    if (handsFree) "Tap and speak, or say \"Hey $name\" from any app.\nEnglish or Telugu"
    else "Tap and speak. Try \"Open YouTube\".\nEnglish or Telugu"

private fun phaseText(phase: TaskPhase, honorific: String): String = when (phase) {
    TaskPhase.UNDERSTANDING, TaskPhase.PLANNING -> "Yes, $honorific. Thinking…"
    TaskPhase.INSPECTING -> "Reading the screen…"
    TaskPhase.VALIDATING -> "Checking it is safe…"
    TaskPhase.AWAITING_CONFIRMATION -> "Waiting for your OK"
    TaskPhase.EXECUTING -> "Working on it…"
    TaskPhase.VERIFYING -> "Checking it worked…"
    TaskPhase.REPORTING, TaskPhase.IDLE -> "Done"
}
