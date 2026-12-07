package dev.personalai.agent.core.memory

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

enum class TaskOutcome { COMPLETED, FAILED, CANCELLED, BLOCKED, NEEDS_INPUT }

/**
 * Record of a finished task. Callers must store redacted text only (goal and step descriptions
 * pass through SensitiveDataFilter.redact before they get here).
 */
data class TaskRecord(
    val id: String,
    val goal: String,
    val outcome: TaskOutcome,
    val steps: List<String>,
    val detail: String?,
    val startedAtMillis: Long,
    val finishedAtMillis: Long,
)

/** Bounded in-memory history of recent tasks, shown in the execution monitor. */
@Singleton
class TaskHistory @Inject constructor() {
    private val _records = MutableStateFlow<List<TaskRecord>>(emptyList())
    val records: StateFlow<List<TaskRecord>> = _records.asStateFlow()

    fun add(record: TaskRecord) {
        _records.update { (listOf(record) + it).take(MAX_RECORDS) }
    }

    fun clear() {
        _records.value = emptyList()
    }

    companion object {
        const val MAX_RECORDS = 50
    }
}
