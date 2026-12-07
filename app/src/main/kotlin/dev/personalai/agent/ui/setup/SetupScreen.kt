package dev.personalai.agent.ui.setup

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.data.ImportState
import dev.personalai.agent.ui.components.formatBytes
import dev.personalai.agent.ui.home.HomeViewModel
import dev.personalai.agent.ui.settings.HandsFreeRow
import dev.personalai.agent.ui.settings.SettingsViewModel

private val Good = Color(0xFF33C48D)

/**
 * One-time setup: four real checks, each with the button that fixes it. Every "Done" comes from
 * the phone itself (permission state, accessibility service state, installed model files).
 */
@Composable
fun SetupScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    home: HomeViewModel = hiltViewModel(),
    settings: SettingsViewModel = hiltViewModel(),
) {
    val ready by home.state.collectAsStateWithLifecycle()
    val s by settings.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var micGranted by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        micGranted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        home.refresh()
        settings.checkVoice()
        onPauseOrDispose { }
    }

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { micGranted = it }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) settings.importModel(uri)
    }
    val name = ready.settings.agentName

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp, end = 20.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Text("Set up $name", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
            Text(
                "Do these once. Simple commands like \"Open YouTube\" already work after step 1.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, top = 4.dp),
            )
        }

        item {
            StepCard(1, "Microphone", "So $name can hear you", done = micGranted) {
                Button(onClick = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Allow") }
            }
        }

        item {
            StepCard(
                2, "Tap and type for you",
                "Turn on \"Personal Agent\" in Accessibility. Needed for WhatsApp messages, searching inside apps and similar tasks.",
                done = ready.accessibilityOn,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }) { Text("Open Accessibility") }
                    Text(
                        "Samsung says \"Restricted setting\"? Open App info, tap ⋮ (top right), choose \"Allow restricted settings\", then try again.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }) { Text("Open App info") }
                }
            }
        }

        item {
            val engineText = when (val e = ready.engine) {
                is EngineState.Ready -> "${e.model.displayName} is loaded."
                is EngineState.Loading -> "Loading ${e.model.displayName}…"
                is EngineState.Error -> "Model error: ${e.message}"
                else -> "Needed for anything beyond simple commands."
            }
            StepCard(3, "AI brain", engineText, done = ready.hasModel) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Recommended for your phone: Qwen2.5-3B-Instruct, Q4_K_M .gguf file (about 2 GB, free). " +
                            "Download it once in your browser, then choose the file here. The app itself never goes online.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    when (val imp = s.importState) {
                        is ImportState.Copying -> {
                            Text("Copying ${formatBytes(imp.copiedBytes)}" + (imp.totalBytes?.let { " of ${formatBytes(it)}" } ?: ""), style = MaterialTheme.typography.bodySmall)
                            val total = imp.totalBytes
                            if (total != null && total > 0) LinearProgressIndicator(progress = { imp.copiedBytes.toFloat() / total }, Modifier.fillMaxWidth())
                            else LinearProgressIndicator(Modifier.fillMaxWidth())
                            TextButton(onClick = settings::cancelImport) { Text("Cancel") }
                        }
                        is ImportState.Failed -> {
                            Text("Could not use that file: ${imp.reason}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = settings::dismissImportResult) { Text("OK") }
                        }
                        else -> Unit
                    }
                    if (s.importState !is ImportState.Copying) {
                        Button(onClick = { picker.launch(arrayOf("*/*")) }) { Text(if (ready.hasModel) "Choose another file" else "Choose model file") }
                    }
                }
            }
        }

        item {
            StepCard(4, "Hands-free \"Hey $name\"", "Optional. Call $name from any app without touching the phone.", done = ready.settings.handsFree) {
                HandsFreeRow(
                    agentName = name,
                    enabled = ready.settings.handsFree,
                    availability = s.voice.wakeWord,
                    onChange = settings::setHandsFree,
                )
            }
        }
    }
}

@Composable
private fun StepCard(number: Int, title: String, body: String, done: Boolean, action: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = CircleShape, color = if (done) Good.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.size(34.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(if (done) "✓" else "$number", color = if (done) Good else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.size(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (done) Text("Done", color = Good, fontWeight = FontWeight.SemiBold)
            }
            if (!done || number >= 3) action()
        }
    }
}
