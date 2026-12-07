package dev.personalai.agent.core.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.personalai.agent.core.memory.ConversationMemory
import dev.personalai.agent.core.memory.ConversationPersistence
import dev.personalai.agent.core.memory.TaskHistory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** What "Delete all local data" removes. Each flag maps to a real storage location. */
data class EraseScope(
    val conversation: Boolean = true,
    val taskHistory: Boolean = true,
    val settings: Boolean = true,
    val models: Boolean = false,
)

@Singleton
class LocalDataEraser @Inject constructor(
    @ApplicationContext private val context: Context,
    private val memory: ConversationMemory,
    private val history: TaskHistory,
    private val settings: SettingsRepository,
    private val models: AndroidModelManager,
    private val persistence: ConversationPersistence,
) {
    suspend fun erase(scope: EraseScope) = withContext(Dispatchers.IO) {
        if (scope.conversation) {
            memory.clear()
            // Removes the encrypted file and its Keystore key.
            persistence.deleteSaved()
        }
        if (scope.taskHistory) history.clear()
        if (scope.settings) settings.clear()
        if (scope.models) models.deleteAll()
        context.cacheDir.deleteRecursively()
    }
}
