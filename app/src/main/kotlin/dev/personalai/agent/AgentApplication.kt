package dev.personalai.agent

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import dev.personalai.agent.core.data.SettingsRepository
import dev.personalai.agent.core.llm.ActiveModelLoader
import dev.personalai.agent.core.orchestration.AgentCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

@HiltAndroidApp
class AgentApplication : Application() {

    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var coordinator: AgentCoordinator
    @Inject lateinit var modelLoader: ActiveModelLoader
    @Inject @field:Named(SettingsRepository.APP_SCOPE) lateinit var appScope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        // Load the selected model in the background and keep it in sync with Settings.
        modelLoader.start(appScope)
        // Keep the agent's reply language in step with the user's setting.
        appScope.launch {
            settings.settings.map { it.language }.distinctUntilChanged().collect { lang ->
                coordinator.config = coordinator.config.copy(language = lang.displayName.substringBefore(" ("))
            }
        }
    }
}
