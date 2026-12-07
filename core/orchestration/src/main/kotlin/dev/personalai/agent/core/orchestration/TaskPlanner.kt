package dev.personalai.agent.core.orchestration

import dev.personalai.agent.core.ai.ChatTurn
import dev.personalai.agent.core.ai.ExecutedStep
import dev.personalai.agent.core.ai.GenerationParams
import dev.personalai.agent.core.ai.InferenceEngine
import dev.personalai.agent.core.ai.JsonActionParser
import dev.personalai.agent.core.ai.PlanParseException
import dev.personalai.agent.core.ai.Prompt
import dev.personalai.agent.core.ai.PromptManager
import dev.personalai.agent.core.ai.Role
import dev.personalai.agent.core.model.PlannerOutput
import dev.personalai.agent.core.model.ScreenSnapshot
import javax.inject.Inject

/** Planner failed to produce a usable plan after retries. Message is safe to show. */
class PlanningFailedException(message: String) : Exception(message)

/**
 * Turns a request plus current context into [PlannerOutput] using the local model.
 * If the model returns malformed JSON, it gets one repair attempt with the parse error.
 */
class TaskPlanner @Inject constructor(
    private val engine: InferenceEngine,
    private val prompts: PromptManager,
    private val parser: JsonActionParser,
) {
    suspend fun plan(
        request: String,
        history: List<ChatTurn>,
        sanitizedScreen: ScreenSnapshot?,
        executed: List<ExecutedStep>,
        language: String,
        installedApps: List<String> = emptyList(),
        persona: String? = null,
    ): PlannerOutput {
        val prompt = prompts.planningPrompt(request, history, sanitizedScreen, executed, language, installedApps, persona)
        val first = engine.generate(prompt, GenerationParams())
        return try {
            parser.parse(first)
        } catch (e: PlanParseException) {
            val repair = Prompt(
                prompt.turns + listOf(
                    ChatTurn(Role.ASSISTANT, first.take(MAX_ECHO)),
                    ChatTurn(Role.USER, "That reply was invalid: ${e.message} Reply again with one valid JSON object only."),
                ),
            )
            val second = engine.generate(repair, GenerationParams())
            try {
                parser.parse(second)
            } catch (e2: PlanParseException) {
                throw PlanningFailedException("The model's reply could not be understood (${e2.message}).")
            }
        }
    }

    private companion object {
        const val MAX_ECHO = 1_500
    }
}
