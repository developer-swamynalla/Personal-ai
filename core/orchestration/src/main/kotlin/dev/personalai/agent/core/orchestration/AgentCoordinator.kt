package dev.personalai.agent.core.orchestration

import dev.personalai.agent.core.ai.ChatTurn
import dev.personalai.agent.core.ai.EngineState
import dev.personalai.agent.core.ai.ExecutedStep
import dev.personalai.agent.core.ai.InferenceEngine
import dev.personalai.agent.core.ai.InferenceUnavailableException
import dev.personalai.agent.core.ai.Role
import dev.personalai.agent.core.memory.Author
import dev.personalai.agent.core.memory.ConversationMemory
import dev.personalai.agent.core.memory.TaskHistory
import dev.personalai.agent.core.memory.TaskJournal
import dev.personalai.agent.core.memory.TaskOutcome
import dev.personalai.agent.core.memory.TaskRecord
import dev.personalai.agent.core.model.ActionOutcome
import dev.personalai.agent.core.model.ActionPerformer
import dev.personalai.agent.core.model.AgentAction
import dev.personalai.agent.core.model.AppCatalog
import dev.personalai.agent.core.model.Availability
import dev.personalai.agent.core.model.Clock
import dev.personalai.agent.core.model.PlanStep
import dev.personalai.agent.core.model.PlannerOutput
import dev.personalai.agent.core.model.RiskLevel
import dev.personalai.agent.core.model.ScreenReader
import dev.personalai.agent.core.model.ScreenSnapshot
import dev.personalai.agent.core.model.isUiAction
import dev.personalai.agent.core.security.ConfirmationManager
import dev.personalai.agent.core.security.ConfirmationRequest
import dev.personalai.agent.core.security.ConfirmationResult
import dev.personalai.agent.core.security.GateDecision
import dev.personalai.agent.core.security.GatePreferencesProvider
import dev.personalai.agent.core.security.ProtectedScreenDetector
import dev.personalai.agent.core.security.ProtectionVerdict
import dev.personalai.agent.core.security.SecurityGate
import dev.personalai.agent.core.security.SecurityPolicy
import dev.personalai.agent.core.security.SensitiveDataFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/** Lifecycle phases: Understand → Plan → Inspect → Validate → Execute → Verify → Report. */
enum class TaskPhase {
    IDLE, UNDERSTANDING, PLANNING, INSPECTING, VALIDATING, AWAITING_CONFIRMATION, EXECUTING, VERIFYING, REPORTING
}

enum class StepState { PENDING, RUNNING, DONE, UNVERIFIED, FAILED, BLOCKED, CANCELLED }

data class StepStatus(
    val description: String,
    val risk: RiskLevel?,
    val state: StepState,
    val detail: String? = null,
)

/** Everything the execution monitor shows. */
data class AgentRunState(
    val phase: TaskPhase = TaskPhase.IDLE,
    val goal: String? = null,
    val outline: List<String> = emptyList(),
    val steps: List<StepStatus> = emptyList(),
    val currentApp: String? = null,
    val lastError: String? = null,
) {
    val isRunning: Boolean get() = phase != TaskPhase.IDLE
}

/** Tunables, overridable in tests. */
data class CoordinatorConfig(
    val maxRounds: Int = 8,
    val actionTimeoutMillis: Long = 15_000,
    val settleDelayMillis: Long = 400,
    val settleMaxWaitMillis: Long = 2_500,
    val maxConsecutiveFailures: Int = 2,
    /** Hard cap on device actions per task, so a confused plan can't run away. */
    val maxActionsPerTask: Int = 30,
    val historyTurns: Int = 6,
    val language: String = "English",
    /** How long an unanswered clarification question stays open for a follow-up answer. */
    val followUpWindowMillis: Long = 5 * 60_000,
    /** How long a task waits for a model that is still loading. */
    val modelLoadWaitMillis: Long = 60_000,
    /** The agent's name; also accepted as a spoken prefix ("Mitra, open YouTube"). */
    val agentName: String = "Mitra",
    /** How the agent addresses the user, e.g. "Highness". Empty for no form of address. */
    val honorific: String = "Highness",
)

/**
 * Runs one task at a time through the full lifecycle. Never runs two tasks concurrently, never
 * executes an action the [SecurityGate] has not allowed, and never treats anything other than an
 * explicit approval in the confirmation UI as authorization.
 */
@Singleton
class AgentCoordinator @Inject constructor(
    private val engine: InferenceEngine,
    private val planner: TaskPlanner,
    private val screenReader: ScreenReader,
    private val performer: ActionPerformer,
    private val gate: SecurityGate,
    private val detector: ProtectedScreenDetector,
    private val filter: SensitiveDataFilter,
    private val confirmations: ConfirmationManager,
    private val gatePrefs: GatePreferencesProvider,
    private val verifier: ExecutionVerifier,
    private val classifier: IntentClassifier,
    private val memory: ConversationMemory,
    private val history: TaskHistory,
    private val clock: Clock,
    @Named(AGENT_SCOPE) private val scope: CoroutineScope,
    private val apps: AppCatalog = AppCatalog { emptyList() },
    private val modelPreparer: ModelPreparer = ModelPreparer.None,
    private val journal: TaskJournal = TaskJournal.None,
    private val quickCommands: QuickCommandRouter = QuickCommandRouter(),
) {
    var config = CoordinatorConfig()

    private val _state = MutableStateFlow(AgentRunState())
    val state: StateFlow<AgentRunState> = _state.asStateFlow()

    private var job: Job? = null

    /** A question the agent asked that the user's next message answers. */
    private data class PendingQuestion(
        val request: String,
        val question: String,
        val executed: List<ExecutedStep>,
        val askedAtMillis: Long,
    )

    @Volatile private var pendingQuestion: PendingQuestion? = null

    /** Handles user input. Returns false if it was rejected because a task is running. */
    fun submit(input: String): Boolean {
        val text = input.trim()
        if (text.isEmpty()) return false
        if (classifier.classify(text) == ControlIntent.CANCEL) {
            memory.add(Author.USER, text)
            pendingQuestion = null
            cancel()
            return true
        }
        if (job?.isActive == true) {
            memory.add(Author.SYSTEM, "A task is already running. Cancel it before starting another.")
            return false
        }
        // History is taken before adding the new request so the request isn't duplicated in the prompt.
        val historyTurns = memory.recentTurns(config.historyTurns).map {
            ChatTurn(if (it.author == Author.USER) Role.USER else Role.ASSISTANT, it.text)
        }
        memory.add(Author.USER, text)

        // Understand: a reply to the agent's last question continues that task instead of starting over.
        val pending = pendingQuestion?.takeIf { clock.nowMillis() - it.askedAtMillis <= config.followUpWindowMillis }
        pendingQuestion = null
        val request: String
        val executed: List<ExecutedStep>
        val goal: String
        if (pending != null) {
            request = pending.request + "\nYou asked: " + pending.question + "\nUser answered: " + text +
                "\n(If the answer is a different request, do that request instead.)"
            executed = pending.executed
            goal = pending.request
        } else {
            request = text
            executed = emptyList()
            goal = text
        }
        _state.value = AgentRunState(phase = TaskPhase.UNDERSTANDING, goal = goal)
        // Short commands ("open YouTube") run without the model; follow-up answers never do.
        val quick = if (pending == null) quickCommands.route(text, config.agentName) else null
        job = scope.launch { runTask(request, historyTurns, executed, goal, quick) }
        return true
    }

    /** True while the agent is waiting for an answer to a clarification question. */
    val awaitingAnswer: Boolean get() = pendingQuestion != null

    /** Stops the running task immediately and rejects pending confirmations. */
    fun cancel() {
        val running = job
        confirmations.rejectAll()
        running?.cancel(CancellationException("Cancelled by user"))
    }

    private suspend fun runTask(
        request: String,
        historyTurns: List<ChatTurn>,
        alreadyExecuted: List<ExecutedStep>,
        goal: String,
        quick: QuickCommand? = null,
    ) {
        val taskId = UUID.randomUUID().toString()
        val startedAt = clock.nowMillis()
        val executed = alreadyExecuted.toMutableList()
        val appNames = installedAppNames()
        actionsThisTask = 0
        var outcome = TaskOutcome.FAILED
        var detail: String? = null
        runCatching { journal.begin(filter.redact(goal)) }
        try {
            if (quick != null) {
                _state.update { it.copy(outline = listOf(quick.step.description), steps = listOf(StepStatus(quick.step.description, null, StepState.PENDING))) }
                when (val r = runSteps(listOf(quick.step), executed)) {
                    is RoundResult.Stop -> {
                        outcome = r.outcome
                        detail = r.message
                        memory.add(r.author, r.message)
                    }
                    RoundResult.Continue -> {
                        outcome = TaskOutcome.COMPLETED
                        detail = address(quick.doneText)
                        memory.add(Author.SYSTEM, detail)
                    }
                    RoundResult.Replan -> {
                        outcome = TaskOutcome.FAILED
                        detail = address("That didn't work: ${_state.value.steps.firstOrNull()?.detail ?: "unknown error"}")
                        memory.add(Author.SYSTEM, detail)
                    }
                }
                return
            }
            // Reload the model if it was released to save memory.
            modelPreparer.prepare()
            // A model that is still loading (app start, reload) is worth waiting for briefly.
            if (engine.state.value is EngineState.Loading) {
                withTimeoutOrNull(config.modelLoadWaitMillis) { engine.state.first { it !is EngineState.Loading } }
            }
            val engineState = engine.state.value
            if (!engineState.canGenerate) {
                detail = engineUnavailableMessage(engineState)
                memory.add(Author.SYSTEM, detail)
                outcome = TaskOutcome.BLOCKED
                return
            }

            var consecutiveFailures = 0
            for (round in 1..config.maxRounds) {
                setPhase(TaskPhase.INSPECTING)
                val screen = captureScreen()
                val modelScreen = screenForModel(screen)

                setPhase(TaskPhase.PLANNING)
                // The app list helps the first plan pick open_app targets; later rounds see the screen.
                val hint = if (executed.isEmpty()) appNames else emptyList()
                val output = planner.plan(request, historyTurns, modelScreen, executed, config.language, hint, persona())

                when (output) {
                    is PlannerOutput.Clarification -> {
                        memory.add(Author.AGENT, output.question)
                        outcome = TaskOutcome.NEEDS_INPUT
                        detail = output.question
                        return
                    }
                    is PlannerOutput.Answer -> {
                        memory.add(Author.AGENT, output.message)
                        outcome = TaskOutcome.COMPLETED
                        detail = output.message
                        return
                    }
                    is PlannerOutput.Done -> {
                        setPhase(TaskPhase.REPORTING)
                        memory.add(Author.AGENT, output.summary)
                        outcome = TaskOutcome.COMPLETED
                        detail = output.summary
                        return
                    }
                    is PlannerOutput.Plan -> {
                        _state.update { s ->
                            s.copy(
                                goal = output.goal,
                                outline = output.outline,
                                steps = s.steps + output.steps.map { StepStatus(it.description, null, StepState.PENDING) },
                            )
                        }
                        val result = runSteps(output.steps, executed)
                        when (result) {
                            is RoundResult.Stop -> {
                                outcome = result.outcome
                                detail = result.message
                                memory.add(result.author, result.message)
                                return
                            }
                            RoundResult.Continue -> consecutiveFailures = 0
                            RoundResult.Replan -> {
                                consecutiveFailures++
                                if (consecutiveFailures >= config.maxConsecutiveFailures) {
                                    detail = "Stopped: the last steps did not have the expected effect."
                                    memory.add(Author.SYSTEM, detail)
                                    outcome = TaskOutcome.FAILED
                                    return
                                }
                            }
                        }
                    }
                }
            }
            detail = "Stopped after ${config.maxRounds} planning rounds without finishing."
            memory.add(Author.SYSTEM, detail)
            outcome = TaskOutcome.FAILED
        } catch (e: CancellationException) {
            outcome = TaskOutcome.CANCELLED
            detail = "Task cancelled."
            memory.add(Author.SYSTEM, detail)
            markRemaining(StepState.CANCELLED)
            throw e
        } catch (e: PlanningFailedException) {
            detail = e.message
            memory.add(Author.SYSTEM, e.message ?: "Planning failed.")
        } catch (e: InferenceUnavailableException) {
            detail = e.message
            memory.add(Author.SYSTEM, e.message ?: "The on-device model is unavailable.")
            outcome = TaskOutcome.BLOCKED
        } catch (e: Exception) {
            detail = "Unexpected error: ${e::class.simpleName}"
            memory.add(Author.SYSTEM, detail)
        } finally {
            runCatching { journal.end() }
            if (outcome == TaskOutcome.NEEDS_INPUT && detail != null) {
                pendingQuestion = PendingQuestion(request, detail!!, executed.toList(), clock.nowMillis())
            }
            history.add(
                TaskRecord(
                    id = taskId,
                    goal = filter.redact(goal),
                    outcome = outcome,
                    steps = _state.value.steps.map { "${it.state}: ${filter.redact(it.description)}" },
                    detail = detail?.let(filter::redact),
                    startedAtMillis = startedAt,
                    finishedAtMillis = clock.nowMillis(),
                ),
            )
            _state.update {
                it.copy(phase = TaskPhase.IDLE, lastError = detail.takeIf { outcome != TaskOutcome.COMPLETED })
            }
        }
    }

    private sealed interface RoundResult {
        data object Continue : RoundResult
        data object Replan : RoundResult
        data class Stop(val outcome: TaskOutcome, val message: String, val author: Author = Author.SYSTEM) : RoundResult
    }

    private var actionsThisTask = 0

    private suspend fun runSteps(steps: List<PlanStep>, executed: MutableList<ExecutedStep>): RoundResult {
        val baseIndex = _state.value.steps.size - steps.size
        steps.forEachIndexed { offset, step ->
            val index = baseIndex + offset
            val action = step.action

            // Conversation-only steps.
            when (action) {
                is AgentAction.Respond -> {
                    memory.add(Author.AGENT, action.message)
                    updateStep(index, StepState.DONE, null, RiskLevel.LOW)
                    return@forEachIndexed
                }
                is AgentAction.AskUser -> {
                    updateStep(index, StepState.DONE, null, RiskLevel.LOW)
                    return RoundResult.Stop(TaskOutcome.NEEDS_INPUT, action.question, Author.AGENT)
                }
                is AgentAction.Wait -> {
                    updateStep(index, StepState.RUNNING, null, RiskLevel.LOW)
                    delay(action.millis)
                    updateStep(index, StepState.DONE, null, RiskLevel.LOW)
                    executed += ExecutedStep(step.description, "waited")
                    return@forEachIndexed
                }
                else -> Unit
            }

            if (++actionsThisTask > config.maxActionsPerTask) {
                markRemaining(StepState.CANCELLED)
                return RoundResult.Stop(TaskOutcome.FAILED, "Stopped: this task reached the limit of ${config.maxActionsPerTask} actions.")
            }

            // Inspect: every UI action is validated against a fresh snapshot.
            setPhase(TaskPhase.INSPECTING)
            val before = captureScreen()

            // Validate.
            setPhase(TaskPhase.VALIDATING)
            val decision = gate.authorize(action, before, step.declaredRisk, gatePrefs.current())
            updateStep(index, StepState.PENDING, null, decision.risk)
            when (decision) {
                is GateDecision.Deny -> {
                    updateStep(index, StepState.BLOCKED, decision.reason)
                    executed += ExecutedStep(step.description, "blocked by security gate")
                    markRemaining(StepState.CANCELLED)
                    return RoundResult.Stop(TaskOutcome.BLOCKED, decision.reason)
                }
                is GateDecision.RequireConfirmation -> {
                    setPhase(TaskPhase.AWAITING_CONFIRMATION)
                    val answer = confirmations.request(
                        ConfirmationRequest(
                            title = step.description,
                            detail = describeForConfirmation(action),
                            risk = decision.risk,
                            reason = decision.reason,
                        ),
                    )
                    if (answer != ConfirmationResult.APPROVED) {
                        val why = if (answer == ConfirmationResult.TIMED_OUT) "No answer; nothing was done." else "You declined; nothing was done."
                        updateStep(index, StepState.CANCELLED, why)
                        markRemaining(StepState.CANCELLED)
                        return RoundResult.Stop(TaskOutcome.CANCELLED, why)
                    }
                    // The screen may have changed while waiting: re-validate against a fresh snapshot.
                    if (action.isUiAction) {
                        val recheck = gate.authorize(action, captureScreen(), step.declaredRisk, gatePrefs.current())
                        if (recheck is GateDecision.Deny) {
                            updateStep(index, StepState.BLOCKED, recheck.reason)
                            markRemaining(StepState.CANCELLED)
                            return RoundResult.Stop(TaskOutcome.BLOCKED, recheck.reason)
                        }
                    }
                }
                is GateDecision.Allow -> Unit
            }

            // Execute.
            setPhase(TaskPhase.EXECUTING)
            updateStep(index, StepState.RUNNING, null)
            // UI actions need the accessibility service; system actions (intents) do not.
            if (action.isUiAction && performer.availability.value != Availability.Available) {
                val msg = availabilityMessage("Action execution", performer.availability.value)
                updateStep(index, StepState.FAILED, msg)
                markRemaining(StepState.CANCELLED)
                return RoundResult.Stop(TaskOutcome.BLOCKED, msg)
            }
            val result = try {
                withTimeout(config.actionTimeoutMillis) { performer.perform(action, before) }
            } catch (e: TimeoutCancellationException) {
                ActionOutcome.Failed("The action timed out.", retryable = true)
            }
            if (result is ActionOutcome.Failed) {
                updateStep(index, StepState.FAILED, result.reason)
                executed += ExecutedStep(step.description, "failed: ${result.reason}")
                markRemaining(StepState.CANCELLED)
                return if (result.retryable) RoundResult.Replan
                else RoundResult.Stop(TaskOutcome.FAILED, "Could not ${step.description.lowercase()}: ${result.reason}")
            }

            // Verify.
            setPhase(TaskPhase.VERIFYING)
            delay(config.settleDelayMillis)
            if (screenReader.availability.value == Availability.Available) screenReader.awaitSettled(config.settleMaxWaitMillis)
            val after = captureScreen()
            when (val v = verifier.verify(step, before, after)) {
                is Verification.Verified -> {
                    updateStep(index, StepState.DONE, v.detail)
                    executed += ExecutedStep(step.description, "done (${v.detail})")
                }
                is Verification.Unverifiable -> {
                    updateStep(index, StepState.UNVERIFIED, v.detail)
                    executed += ExecutedStep(step.description, "done, not verified (${v.detail})")
                }
                is Verification.Mismatch -> {
                    updateStep(index, StepState.FAILED, v.detail)
                    executed += ExecutedStep(step.description, "did not work: ${v.detail}")
                    markRemaining(StepState.CANCELLED)
                    return RoundResult.Replan
                }
            }
        }
        return RoundResult.Continue
    }

    /** "Opened YouTube" -> "Opened YouTube, Highness." */
    private fun address(text: String): String {
        val base = text.trimEnd('.', ' ')
        return if (config.honorific.isBlank()) "$base." else "$base, ${config.honorific}."
    }

    private fun persona(): String =
        "You are ${config.agentName}, the user's on-device assistant." +
            (if (config.honorific.isNotBlank()) " Address the user as \"${config.honorific}\" in messages." else "")

    /** Names of launchable apps, excluding payment, banking and security-sensitive apps. */
    private fun installedAppNames(): List<String> = try {
        apps.launchableApps()
            .filterNot { SecurityPolicy.isProtectedPackage(it.packageName) || SecurityPolicy.isFinancialAppName(it.name) }
            .map { it.name }
    } catch (e: Exception) {
        emptyList()
    }

    private suspend fun captureScreen(): ScreenSnapshot? {
        if (screenReader.availability.value != Availability.Available) return null
        val snap = try {
            screenReader.capture()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        _state.update { it.copy(currentApp = snap?.packageName) }
        return snap
    }

    /** Only cleared screens are shown to the model, and only after sanitization. */
    private fun screenForModel(screen: ScreenSnapshot?): ScreenSnapshot? {
        if (screen == null) return null
        return if (detector.evaluate(screen) == ProtectionVerdict.Clear) filter.sanitize(screen) else null
    }

    private fun describeForConfirmation(action: AgentAction): String = when (action) {
        is AgentAction.TypeText -> "Type \"${action.text}\" into ${action.target.describe()}"
        is AgentAction.Tap -> "Tap \"${action.target.describe()}\""
        is AgentAction.ShareText -> "Share: \"${action.text}\""
        is AgentAction.Dial -> "Open the dialer with ${action.number} (you place the call)"
        is AgentAction.OpenApp -> "Open ${action.appName ?: action.packageName}"
        is AgentAction.OpenUrl -> "Open ${action.url}"
        is AgentAction.CreateCalendarEvent -> "Create calendar event \"${action.title}\""
        is AgentAction.SetAlarm -> "Set alarm for %02d:%02d".format(action.hour, action.minute)
        else -> action.type.replace('_', ' ')
    }

    private fun setPhase(phase: TaskPhase) = _state.update { it.copy(phase = phase) }

    private fun updateStep(index: Int, state: StepState, detail: String?, risk: RiskLevel? = null) =
        _state.update { s ->
            if (index !in s.steps.indices) s
            else s.copy(
                steps = s.steps.toMutableList().also {
                    val old = it[index]
                    it[index] = old.copy(state = state, detail = detail ?: old.detail, risk = risk ?: old.risk)
                },
            )
        }

    private fun markRemaining(state: StepState) = _state.update { s ->
        s.copy(steps = s.steps.map { if (it.state == StepState.PENDING || it.state == StepState.RUNNING) it.copy(state = state) else it })
    }

    private fun engineUnavailableMessage(state: EngineState): String = when (state) {
        is EngineState.NotImplemented ->
            "On-device AI isn't in this build yet (planned for Phase ${state.plannedPhase}). Nothing was done."
        EngineState.NoModel -> "No on-device model is loaded. Import a model in Settings first. Nothing was done."
        is EngineState.Loading -> "The model is still loading. Try again in a moment."
        is EngineState.Error -> "The on-device model failed: ${state.message}"
        is EngineState.Generating -> "The model is busy."
        is EngineState.Ready -> "Ready."
    }

    private fun availabilityMessage(what: String, a: Availability): String = when (a) {
        Availability.Available -> "$what is available."
        is Availability.NeedsSetup -> "$what needs setup: ${a.reason}"
        is Availability.NotImplemented -> "$what isn't in this build yet (planned for Phase ${a.plannedPhase})."
    }

    companion object {
        const val AGENT_SCOPE = "agentScope"
    }
}
