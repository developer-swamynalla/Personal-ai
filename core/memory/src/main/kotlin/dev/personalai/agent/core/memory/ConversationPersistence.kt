package dev.personalai.agent.core.memory

import dev.personalai.agent.core.security.SensitiveDataFilter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface PersistenceStatus {
    /** Saving is switched off; nothing is on disk. */
    data object Off : PersistenceStatus
    data class Saved(val messageCount: Int) : PersistenceStatus
    data class Failed(val reason: String) : PersistenceStatus
}

/**
 * Keeps the conversation in an encrypted file when the user opts in ("Remember conversation").
 *
 * - Off by default. Turning it off deletes the file and its key.
 * - Only redacted text is written: long numbers, emails and UPI handles are replaced, so an OTP
 *   or account number typed into the chat is never stored.
 * - A file that cannot be decrypted is deleted rather than retried, and the user is told.
 */
class ConversationPersistence(
    private val memory: ConversationMemory,
    private val store: ConversationStore,
    private val filter: SensitiveDataFilter,
    private val io: CoroutineDispatcher,
) {
    private val _status = MutableStateFlow<PersistenceStatus>(PersistenceStatus.Off)
    val status: StateFlow<PersistenceStatus> = _status.asStateFlow()

    /**
     * Follows [enabled] for the lifetime of [scope]. When it becomes true the saved conversation
     * is restored in front of whatever is in memory, and later changes are saved.
     */
    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope, enabled: Flow<Boolean>): Job = scope.launch {
        enabled.distinctUntilChanged().collectLatest { on ->
            if (!on) {
                withContext(io) { store.delete() }
                _status.value = PersistenceStatus.Off
                return@collectLatest
            }
            restore()
            save(memory.messages.value)
            // drop(1): the current value was just saved above.
            memory.messages.drop(1).debounce(SAVE_DEBOUNCE_MILLIS).collect { save(it) }
        }
    }

    /** Deletes the saved file and key. Used by "Delete all local data". */
    suspend fun deleteSaved() {
        withContext(io) { store.delete() }
        if (_status.value !is PersistenceStatus.Off) _status.value = PersistenceStatus.Saved(0)
    }

    private suspend fun restore() {
        when (val result = withContext(io) { store.load() }) {
            // Saved messages go first; anything added since start-up (e.g. a crash notice) follows.
            is ConversationStore.LoadResult.Loaded -> memory.restore(result.messages + memory.messages.value)
            ConversationStore.LoadResult.Empty -> Unit
            is ConversationStore.LoadResult.Unreadable -> {
                withContext(io) { store.delete() }
                memory.add(Author.SYSTEM, "${result.reason} It was deleted; earlier messages are gone.")
            }
        }
    }

    private suspend fun save(messages: List<ConversationMessage>) {
        val redacted = messages.map { it.copy(text = filter.redact(it.text)) }
        _status.value = try {
            withContext(io) { store.save(redacted) }
            PersistenceStatus.Saved(redacted.size)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            PersistenceStatus.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    companion object {
        const val SAVE_DEBOUNCE_MILLIS = 500L
    }
}
