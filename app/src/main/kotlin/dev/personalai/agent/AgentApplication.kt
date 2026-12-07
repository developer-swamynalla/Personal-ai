package dev.personalai.agent

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import dagger.hilt.android.HiltAndroidApp
import dev.personalai.agent.core.data.AgentLanguage
import dev.personalai.agent.core.data.SettingsRepository
import dev.personalai.agent.core.memory.Author
import dev.personalai.agent.core.memory.ConversationMemory
import dev.personalai.agent.core.memory.ConversationPersistence
import dev.personalai.agent.core.memory.TaskJournal
import dev.personalai.agent.core.orchestration.ModelResidency
import dev.personalai.agent.core.voice.VoiceCommandManager
import dev.personalai.agent.core.voice.VoiceLanguage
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
    @Inject lateinit var persistence: ConversationPersistence
    @Inject lateinit var voice: VoiceCommandManager
    @Inject lateinit var residency: ModelResidency
    @Inject lateinit var journal: TaskJournal
    @Inject lateinit var memory: ConversationMemory
    @Inject @field:Named(SettingsRepository.APP_SCOPE) lateinit var appScope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        reportInterruptedTask()
        residency.isTaskRunning = { coordinator.state.value.isRunning }
        registerComponentCallbacks(memoryCallbacks)
        // Load the selected model in the background and keep it in sync with Settings.
        modelLoader.start(appScope)
        // Keep the agent's language, name and form of address in step with Settings.
        appScope.launch {
            settings.settings.map { Triple(it.language, it.agentName, it.honorific) }.distinctUntilChanged().collect { (lang, name, form) ->
                coordinator.config = coordinator.config.copy(
                    language = lang.displayName.substringBefore(" ("),
                    agentName = name,
                    honorific = form,
                )
            }
        }
        // Encrypted conversation memory follows the "Remember conversation" switch. storedSettings
        // (not the StateFlow) so the default "off" shown before DataStore loads never deletes the file.
        persistence.start(appScope, settings.storedSettings.map { it.rememberConversation })
        // Read new agent replies aloud when "Speak responses" is on.
        // Hands-free mode always speaks, since the user may not be looking at the screen.
        voice.startSpeaking(appScope, settings.storedSettings.map { it.speakResponses || it.handsFree }) {
            settings.settings.value.language.toVoiceLanguage()
        }
    }

    /**
     * If the app was killed or crashed during a task, say so. The task is not resumed: the phone
     * may have changed, and repeating a half-finished action could do it twice.
     */
    private fun reportInterruptedTask() {
        val goal = journal.interrupted() ?: return
        journal.clear()
        val what = if (goal.isBlank()) "a task" else "\"$goal\""
        memory.add(
            Author.SYSTEM,
            "The app stopped while working on $what. It was not resumed. Check the phone before asking again.",
        )
    }

    private val memoryCallbacks = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            @Suppress("DEPRECATION")
            when {
                level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> residency.onMemoryPressure()
                level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> residency.onUiHidden()
                level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> residency.onMemoryPressure()
            }
        }

        override fun onConfigurationChanged(newConfig: Configuration) = Unit

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = residency.onMemoryPressure()
    }
}

fun AgentLanguage.toVoiceLanguage(): VoiceLanguage = when (this) {
    AgentLanguage.ENGLISH -> VoiceLanguage.ENGLISH
    AgentLanguage.TELUGU -> VoiceLanguage.TELUGU
}
