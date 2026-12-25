package com.aminechraibi.freellmapicompanion.widget

import android.content.SharedPreferences

sealed interface EnqueueOutcome {
    data class Enqueued(
        val command: String,
        val interruptActiveStart: Boolean,
        val queueSize: Int
    ) : EnqueueOutcome

    data class Deduplicated(
        val command: String,
        val reason: String
    ) : EnqueueOutcome
}

data class PolledCommand(
    val command: String,
    val supersededCommands: List<String> = emptyList()
)

/**
 * Thread-safe, deduplicating FIFO queue for widget-triggered server commands.
 *
 * Guarantees:
 * - Identical consecutive requests (matching the trailing queued command, or matching
 *   the actively executing command when nothing else is queued) are deduplicated.
 * - Meaningful subsequent commands (especially Stop/Restart during Start) are NEVER discarded.
 * - When Stop or Restart arrives while Start is actively running, callers are instructed
 *   to interrupt the active startup polling loop so Stop/Restart runs promptly.
 * - When a queued Start sits directly ahead of a queued Stop or Restart, Start is superseded
 *   instead of booting the server only to shut it down immediately.
 * - Optional SharedPreferences backing survives brief process death between taps and workers.
 */
class WidgetCommandQueue(
    private val prefs: SharedPreferences? = null,
    private val maxQueueSize: Int = DEFAULT_MAX_QUEUE_SIZE
) {
    private val lock = Any()
    private val pending = ArrayDeque<String>()
    private var activeCommand: String? = null

    init {
        loadFromPrefsLocked()
    }

    fun enqueue(command: String): EnqueueOutcome = synchronized(lock) {
        val lastQueued = pending.lastOrNull()
        if (lastQueued == command) {
            return@synchronized EnqueueOutcome.Deduplicated(
                command = command,
                reason = "Matches last queued command"
            )
        }
        if (lastQueued == null && activeCommand == command) {
            return@synchronized EnqueueOutcome.Deduplicated(
                command = command,
                reason = "Matches actively running command"
            )
        }

        // Only if flooded past the bounded cap do we drop the oldest waiting command;
        // the newly requested command is always preserved.
        while (pending.size >= maxQueueSize) {
            pending.removeFirst()
        }
        pending.addLast(command)
        persistLocked()

        val shouldInterruptStart =
            activeCommand == WidgetCommandWorker.CMD_START &&
                (command == WidgetCommandWorker.CMD_STOP || command == WidgetCommandWorker.CMD_RESTART)

        EnqueueOutcome.Enqueued(
            command = command,
            interruptActiveStart = shouldInterruptStart,
            queueSize = pending.size
        )
    }

    fun pollNext(): PolledCommand? = synchronized(lock) {
        if (pending.isEmpty()) return@synchronized null

        var next = pending.removeFirst()
        val superseded = mutableListOf<String>()

        // Avoid booting the server when Stop or Restart is already queued directly behind Start.
        while (next == WidgetCommandWorker.CMD_START &&
            (pending.firstOrNull() == WidgetCommandWorker.CMD_STOP ||
                pending.firstOrNull() == WidgetCommandWorker.CMD_RESTART)
        ) {
            superseded.add(next)
            next = pending.removeFirst()
        }

        activeCommand = next
        persistLocked()
        PolledCommand(command = next, supersededCommands = superseded)
    }

    fun finishActive(command: String) = synchronized(lock) {
        if (activeCommand == command) {
            activeCommand = null
        }
    }

    fun currentActive(): String? = synchronized(lock) { activeCommand }

    fun snapshotPending(): List<String> = synchronized(lock) { pending.toList() }

    fun clear() = synchronized(lock) {
        pending.clear()
        activeCommand = null
        persistLocked()
    }

    private fun loadFromPrefsLocked() {
        val raw = prefs?.getString(PREF_PENDING_QUEUE, null).orEmpty()
        if (raw.isBlank()) return
        raw.split(',')
            .map { it.trim() }
            .filter { it in VALID_COMMANDS }
            .takeLast(maxQueueSize)
            .forEach { pending.addLast(it) }
    }

    private fun persistLocked() {
        prefs ?: return
        prefs.edit()
            .putString(PREF_PENDING_QUEUE, pending.joinToString(","))
            .apply()
    }

    companion object {
        const val DEFAULT_MAX_QUEUE_SIZE = 16
        private const val PREF_PENDING_QUEUE = "pending_widget_commands"
        private val VALID_COMMANDS = setOf(
            WidgetCommandWorker.CMD_START,
            WidgetCommandWorker.CMD_STOP,
            WidgetCommandWorker.CMD_RESTART,
            WidgetCommandWorker.CMD_TOGGLE,
            WidgetCommandWorker.CMD_REFRESH
        )
    }
}
