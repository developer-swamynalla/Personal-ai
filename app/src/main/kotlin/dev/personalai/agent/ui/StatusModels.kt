package dev.personalai.agent.ui

import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.ui.components.Tone

/** UI text and tone for a capability, derived from real state. */
data class StatusText(val pill: String, val detail: String, val tone: Tone)

fun EngineState.toStatus(installedModels: Int): StatusText = when (this) {
    is EngineState.NotImplemented -> StatusText(
        "Phase $plannedPhase",
        if (installedModels > 0) "$installedModels model file(s) stored. The on-device runtime arrives in Phase $plannedPhase."
        else "The on-device runtime arrives in Phase $plannedPhase. You can already import a model file.",
        Tone.NEUTRAL,
    )
    EngineState.NoModel -> StatusText("No model", "Import a .gguf or .task model in Settings.", Tone.WARN)
    is EngineState.Loading -> StatusText("Loading", "Loading ${model.displayName}…", Tone.INFO)
    is EngineState.Ready -> StatusText("Ready", "${model.displayName} (${model.format.runtime})", Tone.OK)
    is EngineState.Generating -> StatusText("Thinking", "${model.displayName} is generating.", Tone.INFO)
    is EngineState.Error -> StatusText("Error", message, Tone.DANGER)
}

fun Availability.toStatus(readyText: String): StatusText = when (this) {
    Availability.Available -> StatusText("Active", readyText, Tone.OK)
    is Availability.NeedsSetup -> StatusText("Set up", reason, Tone.WARN)
    is Availability.NotImplemented -> StatusText("Phase $plannedPhase", "Planned for Phase $plannedPhase. Not in this build.", Tone.NEUTRAL)
}
