package dev.personalai.agent.core.orchestration

import javax.inject.Inject

/** Control intents handled by the app itself, before the model sees the input. */
enum class ControlIntent {
    /** Stop the running task. */
    CANCEL,

    /** Anything else: passed to the planner. */
    TASK,
}

/**
 * Deterministic pre-classification of user input. It only recognises control words so that
 * "stop" works instantly even while the model is busy. It never produces responses and never
 * treats any input as approval: approvals come only from the confirmation UI.
 */
class IntentClassifier @Inject constructor() {
    private val cancelWords = setOf("stop", "cancel", "abort", "halt", "ఆపు", "ఆపండి", "రద్దు")

    fun classify(input: String): ControlIntent {
        val normalized = input.trim().lowercase().trimEnd('.', '!')
        return if (normalized in cancelWords) ControlIntent.CANCEL else ControlIntent.TASK
    }
}
