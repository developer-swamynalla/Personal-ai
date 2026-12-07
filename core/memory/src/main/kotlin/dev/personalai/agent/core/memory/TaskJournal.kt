package dev.personalai.agent.core.memory

import java.io.File

/**
 * Records that a task is in progress, so that after a crash or the system killing the app the
 * user is told what was interrupted. Interrupted tasks are never resumed automatically: the
 * phone may be in a different state, and a half-finished action must not be repeated.
 */
interface TaskJournal {
    fun begin(goal: String)
    fun end()

    /** The goal of a task that started but never ended, if any. */
    fun interrupted(): String?
    fun clear()

    object None : TaskJournal {
        override fun begin(goal: String) = Unit
        override fun end() = Unit
        override fun interrupted(): String? = null
        override fun clear() = Unit
    }
}

/** Small marker file. The caller passes redacted text only. */
class FileTaskJournal(private val file: File) : TaskJournal {
    @Synchronized
    override fun begin(goal: String) {
        file.parentFile?.mkdirs()
        file.writeText(goal.take(MAX_GOAL))
    }

    @Synchronized
    override fun end() {
        file.delete()
    }

    @Synchronized
    override fun interrupted(): String? {
        if (!file.exists()) return null
        // An unreadable marker still means a task was interrupted.
        return runCatching { file.readText() }.getOrDefault("")
    }

    @Synchronized
    override fun clear() {
        file.delete()
    }

    private companion object {
        const val MAX_GOAL = 200
    }
}
