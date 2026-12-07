package dev.personalai.agent.core.security

import dev.personalai.agent.core.model.RiskLevel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** A request shown to the user. */
data class ConfirmationRequest(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val detail: String,
    val risk: RiskLevel,
    val reason: String,
)

enum class ConfirmationResult { APPROVED, REJECTED, TIMED_OUT, CANCELLED }

/**
 * Bridges the agent (which suspends waiting for approval) and the UI (which shows the request).
 *
 * Only an explicit [approve] call from the UI approves. Timeouts, cancellation and any error
 * count as rejection.
 */
@Singleton
class ConfirmationManager @Inject constructor() {

    private data class Pending(val request: ConfirmationRequest, val answer: CompletableDeferred<ConfirmationResult>)

    private val pending = MutableStateFlow<List<Pending>>(emptyList())
    private val _requests = MutableStateFlow<List<ConfirmationRequest>>(emptyList())

    /** Requests awaiting the user's answer, oldest first. */
    val requests: StateFlow<List<ConfirmationRequest>> = _requests.asStateFlow()

    suspend fun request(request: ConfirmationRequest, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS): ConfirmationResult {
        val entry = Pending(request, CompletableDeferred())
        pending.update { it + entry }
        publish()
        return try {
            withTimeoutOrNull(timeoutMillis) { entry.answer.await() } ?: ConfirmationResult.TIMED_OUT
        } catch (e: kotlinx.coroutines.CancellationException) {
            entry.answer.complete(ConfirmationResult.CANCELLED)
            throw e
        } finally {
            pending.update { list -> list.filterNot { it === entry } }
            publish()
        }
    }

    fun approve(id: String) = answer(id, ConfirmationResult.APPROVED)

    fun reject(id: String) = answer(id, ConfirmationResult.REJECTED)

    /** Rejects everything pending, e.g. when the user presses Cancel on the task. */
    fun rejectAll() {
        pending.value.forEach { it.answer.complete(ConfirmationResult.CANCELLED) }
    }

    private fun answer(id: String, result: ConfirmationResult) {
        pending.value.firstOrNull { it.request.id == id }?.answer?.complete(result)
    }

    private fun publish() {
        _requests.value = pending.value.map { it.request }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MILLIS: Long = 120_000
    }
}
