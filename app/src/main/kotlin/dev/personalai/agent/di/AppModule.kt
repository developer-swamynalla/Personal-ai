package dev.personalai.agent.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.personalai.agent.core.ai.InferenceEngine
import dev.personalai.agent.core.ai.ModelManager
import dev.personalai.agent.core.data.AndroidModelManager
import dev.personalai.agent.core.data.SettingsRepository
import dev.personalai.agent.core.model.ActionPerformer
import dev.personalai.agent.core.model.Clock
import dev.personalai.agent.core.model.ScreenReader
import dev.personalai.agent.core.orchestration.AgentCoordinator
import dev.personalai.agent.core.security.GatePreferencesProvider
import dev.personalai.agent.platform.NotYetAvailableActionPerformer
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
    abstract fun actionPerformer(impl: NotYetAvailableActionPerformer): ActionPerformer

    @Binds
    abstract fun gatePreferences(impl: SettingsRepository): GatePreferencesProvider

    @Binds
    abstract fun modelManager(impl: AndroidModelManager): ModelManager
}
