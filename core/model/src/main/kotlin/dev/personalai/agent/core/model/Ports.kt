package dev.personalai.agent.core.model

import kotlinx.coroutines.flow.StateFlow

/**
 * Ports implemented by Android adapters (perception, execution). The orchestration layer depends
 * only on these interfaces, so it can be built and tested on the JVM.
 */

/** Availability of a platform capability, reported honestly to the UI. */
sealed interface Availability {
    data object Available : Availability

    /** The capability exists in this build but the user still has to enable something. */
    data class NeedsSetup(val reason: String) : Availability

    /** The capability is not part of this build yet. */
    data class NotImplemented(val plannedPhase: Int) : Availability
}

/** Reads the current screen. Implemented by the accessibility perception layer. */
interface ScreenReader {
    val availability: StateFlow<Availability>

    /**
     * Captures the active window. Returns null when no window can be read (service off, window
     * unavailable). Callers must treat null as "unknown", never as "safe".
     */
    suspend fun capture(): ScreenSnapshot?

    /**
     * Suspends until the UI stops changing (no window events for a short quiet period) or
     * [maxWaitMillis] passes. Used before verifying a step. Default: returns immediately.
     */
    suspend fun awaitSettled(maxWaitMillis: Long) {}
}

/** Result of executing a single action on the device. */
sealed interface ActionOutcome {
    data object Done : ActionOutcome
    data class Failed(val reason: String, val retryable: Boolean = false) : ActionOutcome
}

/** Performs actions on the device. Implemented by the intent dispatcher and gesture controller. */
interface ActionPerformer {
    val availability: StateFlow<Availability>

    /** Performs [action] against [screen] (the snapshot it was validated against, if any). */
    suspend fun perform(action: AgentAction, screen: ScreenSnapshot?): ActionOutcome
}

/** Clock abstraction so timing-dependent logic is testable. */
fun interface Clock {
    fun nowMillis(): Long

    companion object {
        val System: Clock = Clock { java.lang.System.currentTimeMillis() }
    }
}

/** An app the user can open by name. */
data class LaunchableApp(val name: String, val packageName: String)

/** Lists apps installed on the phone, so the planner knows what can be opened. */
fun interface AppCatalog {
    fun launchableApps(): List<LaunchableApp>
}
