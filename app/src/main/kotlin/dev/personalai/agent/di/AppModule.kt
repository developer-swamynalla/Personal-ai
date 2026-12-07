package dev.personalai.agent.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.personalai.agent.core.ai.InferenceEngine
import dev.personalai.agent.core.ai.ModelManager
import dev.personalai.agent.core.data.AndroidModelManager
import dev.personalai.agent.core.data.KeystoreKeyProvider
import dev.personalai.agent.core.data.SettingsRepository
import dev.personalai.agent.core.memory.ConversationKeyProvider
import dev.personalai.agent.core.memory.ConversationMemory
import dev.personalai.agent.core.memory.ConversationPersistence
import dev.personalai.agent.core.memory.ConversationStore
import dev.personalai.agent.core.memory.EncryptedConversationStore
import dev.personalai.agent.core.memory.FileTaskJournal
import dev.personalai.agent.core.memory.TaskJournal
import dev.personalai.agent.core.orchestration.ModelPreparer
import dev.personalai.agent.core.orchestration.ModelResidency
import dev.personalai.agent.core.security.SensitiveDataFilter
import dev.personalai.agent.core.voice.SpeechInput
import dev.personalai.agent.core.voice.SpeechOutput
import dev.personalai.agent.core.voice.WakeWordDetector
import dev.personalai.agent.platform.voice.OfflineSpeechOutput
import dev.personalai.agent.platform.voice.VoskWakeWordDetector
import dev.personalai.agent.platform.voice.OnDeviceSpeechInput
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import dev.personalai.agent.core.model.ActionPerformer
import dev.personalai.agent.core.model.AppCatalog
import dev.personalai.agent.platform.execution.InstalledApps
import dev.personalai.agent.core.model.Clock
import dev.personalai.agent.core.model.ScreenReader
import dev.personalai.agent.core.orchestration.AgentCoordinator
import dev.personalai.agent.core.security.GatePreferencesProvider
import dev.personalai.agent.platform.execution.ActionExecutor
import dev.personalai.agent.platform.accessibility.AccessibilityController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors
import dev.personalai.agent.core.llm.ActiveModelLoader
import dev.personalai.agent.core.llm.LlamaCppEngine
import dev.personalai.agent.core.llm.LlamaNative
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppProvidesModule {

    @Provides
    @Singleton
    fun clock(): Clock = Clock.System

    /** Long-lived scope for the agent: tasks survive screen rotation and navigation. */
    @Provides
    @Singleton
    @Named(AgentCoordinator.AGENT_SCOPE)
    fun agentScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** llama.cpp calls run on one dedicated thread; the engine also serializes them. */
    @Provides
    @Singleton
    fun llamaEngine(): LlamaCppEngine =
        LlamaCppEngine(LlamaNative, Executors.newSingleThreadExecutor { r -> Thread(r, "llama").apply { priority = Thread.NORM_PRIORITY } }.asCoroutineDispatcher())

    @Provides
    @Singleton
    fun inferenceEngine(engine: LlamaCppEngine): InferenceEngine = engine

    @Provides
    @Singleton
    fun activeModelLoader(models: ModelManager, engine: InferenceEngine): ActiveModelLoader = ActiveModelLoader(models, engine)

    /** Encrypted conversation file. noBackupFilesDir: never included in any backup. */
    @Provides
    @Singleton
    fun conversationStore(@ApplicationContext context: Context, keys: ConversationKeyProvider): ConversationStore =
        EncryptedConversationStore(File(context.noBackupFilesDir, "memory/conversation.bin"), keys)

    /** Marker for a task in progress, so an interrupted task is reported after a crash. */
    @Provides
    @Singleton
    fun taskJournal(@ApplicationContext context: Context): TaskJournal =
        FileTaskJournal(File(context.noBackupFilesDir, "task.marker"))

    @Provides
    @Singleton
    fun modelResidency(
        engine: InferenceEngine,
        models: ModelManager,
        clock: Clock,
        @Named(AgentCoordinator.AGENT_SCOPE) scope: CoroutineScope,
    ): ModelResidency = ModelResidency(engine, models, clock, scope)

    @Provides
    fun modelPreparer(residency: ModelResidency): ModelPreparer = residency

    @Provides
    @Singleton
    fun conversationPersistence(
        memory: ConversationMemory,
        store: ConversationStore,
        filter: SensitiveDataFilter,
    ): ConversationPersistence = ConversationPersistence(memory, store, filter, Dispatchers.IO)

    @Provides
    @Singleton
    @Named(SettingsRepository.APP_SCOPE)
    fun appScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AppBindsModule {

    @Binds
    @Singleton
    abstract fun screenReader(impl: AccessibilityController): ScreenReader

    @Binds
    @Singleton
    abstract fun actionPerformer(impl: ActionExecutor): ActionPerformer

    @Binds
    abstract fun gatePreferences(impl: SettingsRepository): GatePreferencesProvider

    @Binds
    abstract fun modelManager(impl: AndroidModelManager): ModelManager

    @Binds
    abstract fun appCatalog(impl: InstalledApps): AppCatalog

    @Binds
    abstract fun conversationKeys(impl: KeystoreKeyProvider): ConversationKeyProvider

    @Binds
    abstract fun speechInput(impl: OnDeviceSpeechInput): SpeechInput

    @Binds
    abstract fun speechOutput(impl: OfflineSpeechOutput): SpeechOutput

    @Binds
    abstract fun wakeWord(impl: VoskWakeWordDetector): WakeWordDetector
}
