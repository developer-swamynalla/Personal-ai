package dev.personalai.agent.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.personalai.agent.core.security.GatePreferences
import dev.personalai.agent.core.security.GatePreferencesProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class AgentLanguage(val displayName: String, val tag: String) {
    ENGLISH("English", "en"),
    TELUGU("తెలుగు (Telugu)", "te"),
}

/** Settings persisted on device. Nothing here is sensitive; nothing leaves the device. */
data class AgentSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val language: AgentLanguage = AgentLanguage.ENGLISH,
    val autoApproveMediumRisk: Boolean = false,
    val allowCoordinateGestures: Boolean = false,
    /** Voice-first app: replies are spoken by default (offline voice only). */
    val speakResponses: Boolean = true,
    /** Keep a redacted, encrypted copy of the conversation across restarts. Off by default. */
    val rememberConversation: Boolean = false,
    /** The agent's name, also accepted as a spoken prefix. */
    val agentName: String = "Mitra",
    /** How the agent addresses the user. */
    val honorific: String = "Highness",
    /** Listen for "Hey <name>" from any app (microphone foreground service). Off by default. */
    val handsFree: Boolean = false,
)

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "agent_settings")

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    @Named(APP_SCOPE) scope: CoroutineScope,
) : GatePreferencesProvider {

    private object Keys {
        val theme = stringPreferencesKey("theme_mode")
        val language = stringPreferencesKey("language")
        val autoMedium = booleanPreferencesKey("auto_approve_medium")
        val gestures = booleanPreferencesKey("allow_coordinate_gestures")
        val speak = booleanPreferencesKey("speak_responses")
        val remember = booleanPreferencesKey("remember_conversation")
        val agentName = stringPreferencesKey("agent_name")
        val honorific = stringPreferencesKey("honorific")
        val handsFree = booleanPreferencesKey("hands_free")
    }

    /**
     * Settings as stored, without a placeholder first value. Use this for anything that acts on
     * a setting (e.g. deleting saved data when a switch is off), so the defaults shown before
     * DataStore has loaded never trigger it.
     */
    val storedSettings: Flow<AgentSettings> = context.settingsStore.data
        .map { p ->
            AgentSettings(
                themeMode = p[Keys.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
                language = p[Keys.language]?.let { runCatching { AgentLanguage.valueOf(it) }.getOrNull() } ?: AgentLanguage.ENGLISH,
                autoApproveMediumRisk = p[Keys.autoMedium] ?: false,
                allowCoordinateGestures = p[Keys.gestures] ?: false,
                speakResponses = p[Keys.speak] ?: true,
                rememberConversation = p[Keys.remember] ?: false,
                agentName = p[Keys.agentName]?.takeIf { it.isNotBlank() } ?: "Mitra",
                honorific = p[Keys.honorific] ?: "Highness",
                handsFree = p[Keys.handsFree] ?: false,
            )
        }

    val settings: StateFlow<AgentSettings> = storedSettings.stateIn(scope, SharingStarted.Eagerly, AgentSettings())

    override fun current(): GatePreferences = GatePreferences(
        autoApproveMediumRisk = settings.value.autoApproveMediumRisk,
        allowCoordinateGestures = settings.value.allowCoordinateGestures,
    )

    suspend fun setThemeMode(mode: ThemeMode) = edit { it[Keys.theme] = mode.name }
    suspend fun setLanguage(language: AgentLanguage) = edit { it[Keys.language] = language.name }
    suspend fun setAutoApproveMediumRisk(enabled: Boolean) = edit { it[Keys.autoMedium] = enabled }
    suspend fun setAllowCoordinateGestures(enabled: Boolean) = edit { it[Keys.gestures] = enabled }
    suspend fun setSpeakResponses(enabled: Boolean) = edit { it[Keys.speak] = enabled }
    suspend fun setRememberConversation(enabled: Boolean) = edit { it[Keys.remember] = enabled }
    suspend fun setAgentName(name: String) = edit { it[Keys.agentName] = name.trim().take(24) }
    suspend fun setHandsFree(enabled: Boolean) = edit { it[Keys.handsFree] = enabled }
    suspend fun setHonorific(form: String) = edit { it[Keys.honorific] = form.trim().take(24) }

    suspend fun clear() = edit { it.clear() }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsStore.edit { block(it) }
    }

    companion object {
        const val APP_SCOPE = "appScope"
    }
}
