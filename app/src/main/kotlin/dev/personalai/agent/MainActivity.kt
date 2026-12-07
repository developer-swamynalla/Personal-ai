package dev.personalai.agent

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import dev.personalai.agent.core.data.SettingsRepository
import dev.personalai.agent.core.orchestration.ModelResidency
import dev.personalai.agent.ui.navigation.AgentNavHost
import dev.personalai.agent.ui.theme.AgentTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var residency: ModelResidency

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val s by settings.settings.collectAsStateWithLifecycle()
            AgentTheme(mode = s.themeMode) {
                AgentNavHost()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Stops the background idle timer and reloads the model if it was released.
        residency.onUiVisible()
        // Android 14+ only lets a microphone service start while the app is in front, so
        // hands-free mode is (re)started here, e.g. after a reboot.
        if (settings.settings.value.handsFree &&
            checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            dev.personalai.agent.handsfree.HandsFreeService.start(this)
        }
    }
}
