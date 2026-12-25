package com.aminechraibi.freellmapicompanion.widget

import android.content.SharedPreferences

data class QueuedCommand(
    val id: Long,
    val command: String,
    val enqueuedAtMs: Long = 0L
)

sealed interface EnqueueOutcome {
    data class Enqueued(
        val id: Long,
        val command: String,
        val interruptActiveStart: Boolean,
        val queueSize: Int,
        val droppedCommand: String? = null
    ) : EnqueueOutcome

    data class Deduplicated(
        val command: String,
        val reason: String
    ) : EnqueueOutcome
}

data class PolledCommand(
    val id: Long,
    val command: String,
    val supersededCommands: List<String> = emptyList()
)

/**
 * Thread-safe, deduplicating, crash-recoverable FIFO queue for widget-triggered commands.
 *
 * Guarantees:
 * - Identical consecutive requests (matching the trailing queued command, or matching
 *   the actively executing command when nothing else is queued) are deduplicated.
 * - Meaningful subsequent commands (especially Stop/Restart during Start) are NEVER discarded.
 * - Superseded commands (Start ahead of Stop/Restart, Refresh ahead of lifecycle commands)
 *   are skipped cleanly and reported in [PolledCommand.supersededCommands].
 * - Rollback support removes an entry if WorkManager fails to schedule so retries are never
 *   blocked by a phantom queued command.
 * - Synchronous SharedPreferences commits persist both the pending queue and active command
 *   metadata across process death; stale in-flight locks from a dead process are cleared
 *   explicitly on startup and surfaced via [consumeRecoveredInterruptedCommand].
 */
class WidgetCommandQueue(
    private val prefs: SharedPreferences? = null,
    private val maxQueueSize: Int = DEFAULT_MAX_QUEUE_SIZE,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val lock = Any()
    private val pending = ArrayDeque<QueuedCommand>()
    private var nextSeqId: Long = 1L
    private var active: QueuedCommand? = null
    private var recoveredInterruptedCommand: String? = null
    private var lastDroppedCommand: String? = null

    init {
        loadFromPrefsLocked()
    }

    fun enqueue(command: String): EnqueueOutcome = synchronized(lock) {
        val lastQueued = pending.lastOrNull()
        if (lastQueued?.command == command) {
            return@synchronized EnqueueOutcome.Deduplicated(
                command = command,
                reason = "Matches last queued command"
            )
        }
        if (lastQueued == null && active?.command == command) {
            return@synchronized EnqueueOutcome.Deduplicated(
                command = command,
                reason = "Matches actively running command"
            )
        }

        // If flooded past the bounded cap, prefer evicting the oldest Refresh command
        // before dropping a lifecycle command, and always report what was dropped.
        var dropped: String? = null
        while (pending.size >= maxQueueSize) {
            val refreshIdx = pending.indexOfFirst { it.command == WidgetCommandWorker.CMD_REFRESH }
            dropped = if (refreshIdx >= 0) {
                val removed = pending.elementAt(refreshIdx)
                pending.removeAt(refreshIdx)
                removed.command
            } else {
                pending.removeFirst().command
            }
            lastDroppedCommand = dropped
        }

        val entry = QueuedCommand(id = nextSeqId++, command = command, enqueuedAtMs = clock())
        pending.addLast(entry)
        persistLocked()

        val shouldInterruptStart =
            active?.command == WidgetCommandWorker.CMD_START &&
                (command == WidgetCommandWorker.CMD_STOP || command == WidgetCommandWorker.CMD_RESTART)

        EnqueueOutcome.Enqueued(
            id = entry.id,
            command = command,
            interruptActiveStart = shouldInterruptStart,
            queueSize = pending.size,
            droppedCommand = dropped
        )
    }

    fun consumeLastDroppedCommand(): String? = synchronized(lock) {
        val value = lastDroppedCommand
        lastDroppedCommand = null
        value
    }

    fun rollback(id: Long): Boolean = synchronized(lock) {
        val removed = pending.removeIf { it.id == id }
        if (removed) {
            persistLocked()
        }
        removed
    }

    fun pollNext(): PolledCommand? = synchronized(lock) {
        if (pending.isEmpty()) return@synchronized null

        var next = pending.removeFirst()
        val superseded = mutableListOf<String>()

        while (pending.isNotEmpty()) {
            val peek = pending.first()
            val shouldSupersede = when {
                // Avoid booting the server when Stop or Restart is already queued directly behind Start.
                next.command == WidgetCommandWorker.CMD_START &&
                    (peek.command == WidgetCommandWorker.CMD_STOP || peek.command == WidgetCommandWorker.CMD_RESTART) -> true
                // Lifecycle commands already probe status; skip redundant queued Refresh ahead of them.
                next.command == WidgetCommandWorker.CMD_REFRESH &&
                    peek.command != WidgetCommandWorker.CMD_REFRESH -> true
                else -> false
            }
            if (!shouldSupersede) break
            superseded.add(next.command)
            next = pending.removeFirst()
        }

        active = next
        persistLocked()
        PolledCommand(id = next.id, command = next.command, supersededCommands = superseded)
    }

    fun finishActive(command: String, id: Long? = null) = synchronized(lock) {
        val current = active ?: return@synchronized
        val matches = if (id != null) current.id == id else current.command == command
        if (matches) {
            active = null
            persistLocked()
        }
    }

    fun currentActive(): String? = synchronized(lock) { active?.command }

    fun snapshotPending(): List<String> = synchronized(lock) { pending.map { it.command } }

    fun consumeRecoveredInterruptedCommand(): String? = synchronized(lock) {
        val value = recoveredInterruptedCommand
        recoveredInterruptedCommand = null
        value
    }

    fun clear() = synchronized(lock) {
        pending.clear()
        active = null
        recoveredInterruptedCommand = null
        persistLocked()
    }

    private fun loadFromPrefsLocked() {
        val p = prefs ?: return
        val storedSeq = p.getLong(PREF_NEXT_SEQ_ID, 1L)
        nextSeqId = storedSeq.coerceAtLeast(1L)

        // Recover pending commands persisted prior to process death.
        val raw = p.getString(PREF_PENDING_QUEUE, null).orEmpty()
        var maxSeenId = nextSeqId - 1
        if (raw.isNotBlank()) {
            raw.split(',')
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .takeLast(maxQueueSize)
                .forEach { token ->
                    val entry = parseToken(token)
                    if (entry != null) {
                        pending.addLast(entry)
                        if (entry.id > maxSeenId) maxSeenId = entry.id
                    }
                }
        }
        if (maxSeenId >= nextSeqId) {
            nextSeqId = maxSeenId + 1
        }

        // If the previous process died while a command was mid-flight, clear the stale lock
        // and surface it for diagnostics without unexpectedly restarting/stopping hours later.
        val staleActive = p.getString(PREF_ACTIVE_COMMAND, null)?.takeIf { it in VALID_COMMANDS }
        if (staleActive != null) {
            recoveredInterruptedCommand = staleActive
            active = null
            persistLocked()
        }
    }

    private fun parseToken(token: String): QueuedCommand? {
        // Supports both new "id:cmd:ts" format and legacy plain "cmd" entries seamlessly.
        val parts = token.split(':')
        return when (parts.size) {
            1 -> {
                val cmd = parts[0]
                if (cmd in VALID_COMMANDS) QueuedCommand(id = nextSeqId++, command = cmd, enqueuedAtMs = 0L) else null
            }
            else -> {
                val id = parts[0].toLongOrNull() ?: return null
                val cmd = parts[1]
                val ts = parts.getOrNull(2)?.toLongOrNull() ?: 0L
                if (cmd in VALID_COMMANDS) QueuedCommand(id = id, command = cmd, enqueuedAtMs = ts) else null
            }
        }
    }

    private fun persistLocked() {
        val p = prefs ?: return
        val encoded = pending.joinToString(",") { "${it.id}:${it.command}:${it.enqueuedAtMs}" }
        p.edit()
            .putString(PREF_PENDING_QUEUE, encoded)
            .putLong(PREF_NEXT_SEQ_ID, nextSeqId)
            .putString(PREF_ACTIVE_COMMAND, active?.command ?: "")
            .putLong(PREF_ACTIVE_ID, active?.id ?: -1L)
            .commit()
    }

    private fun ArrayDeque<QueuedCommand>.removeAt(index: Int) {
        val items = this.toMutableList()
        items.removeAt(index)
        this.clear()
        this.addAll(items)
    }

    companion object {
        const val DEFAULT_MAX_QUEUE_SIZE = 16
        private const val PREF_PENDING_QUEUE = "pending_widget_commands"
        private const val PREF_NEXT_SEQ_ID = "pending_widget_next_seq"
        private const val PREF_ACTIVE_COMMAND = "active_widget_command"
        private const val PREF_ACTIVE_ID = "active_widget_command_id"
        private val VALID_COMMANDS = setOf(
            WidgetCommandWorker.CMD_START,
            WidgetCommandWorker.CMD_STOP,
            WidgetCommandWorker.CMD_RESTART,
            WidgetCommandWorker.CMD_TOGGLE,
            WidgetCommandWorker.CMD_REFRESH
        )
    }
}
