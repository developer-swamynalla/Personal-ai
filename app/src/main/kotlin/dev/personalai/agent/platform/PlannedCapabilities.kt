package dev.personalai.agent.platform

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
 *   Phase 3: accessibility perception
 *   Phase 4: intent dispatch and gesture execution
 */

class NotYetAvailableScreenReader @Inject constructor() : ScreenReader {
    override val availability: StateFlow<Availability> = MutableStateFlow(Availability.NotImplemented(plannedPhase = 3))
    override suspend fun capture(): ScreenSnapshot? = null
}

class NotYetAvailableActionPerformer @Inject constructor() : ActionPerformer {
    override val availability: StateFlow<Availability> = MutableStateFlow(Availability.NotImplemented(plannedPhase = 4))
    override suspend fun perform(action: AgentAction, screen: ScreenSnapshot?): ActionOutcome =
        ActionOutcome.Failed("Action execution is planned for Phase 4.")
}
