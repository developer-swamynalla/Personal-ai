package dev.personalai.agent.platform

import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.ai.GenerationParams
import dev.personalai.agent.core.ai.InferenceEngine
import dev.personalai.agent.core.ai.InferenceUnavailableException
import dev.personalai.agent.core.ai.ModelDescriptor
import dev.personalai.agent.core.ai.Prompt
import dev.personalai.agent.core.model.ActionOutcome
import dev.personalai.agent.core.model.ActionPerformer
import dev.personalai.agent.core.model.AgentAction
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.core.model.ScreenReader
import dev.personalai.agent.core.model.ScreenSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/*
 * Bindings for capabilities that are not part of this build yet. Each one reports itself as
 * not implemented and refuses to act. None of them simulate a result. They are replaced by real
 * implementations in the phase named in their state:
 *   Phase 2: on-device inference (llama.cpp / MediaPipe)
 *   Phase 3: accessibility perception
 *   Phase 4: intent dispatch and gesture execution
 */

class NotYetAvailableInferenceEngine @Inject constructor() : InferenceEngine {
    override val state: StateFlow<EngineState> = MutableStateFlow(EngineState.NotImplemented(plannedPhase = 2))
    override suspend fun load(model: ModelDescriptor) =
        throw InferenceUnavailableException("On-device inference is planned for Phase 2.")
    override suspend fun unload() = Unit
    override suspend fun generate(prompt: Prompt, params: GenerationParams): String =
        throw InferenceUnavailableException("On-device inference is planned for Phase 2.")
}

class NotYetAvailableScreenReader @Inject constructor() : ScreenReader {
    override val availability: StateFlow<Availability> = MutableStateFlow(Availability.NotImplemented(plannedPhase = 3))
    override suspend fun capture(): ScreenSnapshot? = null
}

class NotYetAvailableActionPerformer @Inject constructor() : ActionPerformer {
    override val availability: StateFlow<Availability> = MutableStateFlow(Availability.NotImplemented(plannedPhase = 4))
    override suspend fun perform(action: AgentAction, screen: ScreenSnapshot?): ActionOutcome =
        ActionOutcome.Failed("Action execution is planned for Phase 4.")
}
