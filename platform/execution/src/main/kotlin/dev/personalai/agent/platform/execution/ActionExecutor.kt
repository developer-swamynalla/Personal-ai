package dev.personalai.agent.platform.execution

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.personalai.agent.core.model.ActionOutcome
import dev.personalai.agent.core.model.ActionPerformer
import dev.personalai.agent.core.model.AgentAction
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.core.model.ScreenSnapshot
import dev.personalai.agent.core.model.isUiAction
import dev.personalai.agent.core.security.GatePreferencesProvider
import dev.personalai.agent.core.security.SecurityPolicy
import dev.personalai.agent.platform.accessibility.AccessibilityController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Routes each authorized action to the safest mechanism: system intents for system operations,
 * accessibility node actions for UI navigation. Only ever called after the SecurityGate has
 * allowed the action (and the user approved it where required).
 */
@Singleton
class ActionExecutor @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val accessibility: AccessibilityController,
    private val intents: IntentDispatcher,
    private val gestures: GestureController,
    private val prefs: GatePreferencesProvider,
) : ActionPerformer {

    /**
     * Availability of UI actions (tap, type, scroll…), which need the accessibility service.
     * System actions (open app, alarm, URL…) also work without it while the app is in front.
     */
    override val availability = accessibility.availability

    override suspend fun perform(action: AgentAction, screen: ScreenSnapshot?): ActionOutcome = withContext(Dispatchers.Main) {
        val service = accessibility.service?.takeIf { availability.value == Availability.Available }

        if (!action.isUiAction) {
            // The service may start activities from the background; without it the app context
            // works while the agent's own screen is in front (e.g. right after a voice command).
            return@withContext intents.dispatch(service ?: appContext, action)
        }
        if (service == null) return@withContext ActionOutcome.Failed("Turn on Personal Agent in Settings > Accessibility so I can tap and type.")
        // Last-moment check: never act inside a protected app, even if the screen changed
        // between validation and now.
        val front = service.rootInActiveWindow?.packageName?.toString()
        if (front == null || SecurityPolicy.isProtectedPackage(front)) {
            return@withContext ActionOutcome.Failed("Stopped: a protected or unreadable screen is in front.")
        }
        gestures.perform(service, action, screen, prefs.current().allowCoordinateGestures)
    }
}
