package com.aminechraibi.freellmapicompanion.data.logs

import android.content.Context
import com.aminechraibi.freellmapicompanion.data.model.DiagnosticEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Redacts API keys, bearer tokens, passwords, and authorization headers
 * before storing or displaying any diagnostic text.
 */
object LogRedactor {
    private val RULES: List<Pair<Regex, String>> = listOf(
        // Authorization: Bearer <token> or Basic <creds>
        Regex("(?i)(authorization\\s*[:=]\\s*(?:bearer|basic)\\s+)[^\\s,;\"']+") to "$1[REDACTED]",
        // Common API key formats (sk-..., ghp_..., AIza..., xai-..., gsk_...)
        Regex("\\b(sk|pk|ghp|gho|gsk|xai|hf|rk)-[A-Za-z0-9_\\-]{12,}\\b") to "[REDACTED_KEY]",
        Regex("\\bAIza[0-9A-Za-z_\\-]{20,}\\b") to "[REDACTED_KEY]",
        // Generic key/token/secret/password assignments
        Regex("(?i)\\b(api[_-]?key|access[_-]?token|auth[_-]?token|secret|password|passwd|credential)\\s*[:=]\\s*[\"']?([^\\s,;\"'&}]+)[\"']?") to "$1=[REDACTED]"
    )

    fun redact(input: String): String {
        var result = input
        for ((pattern, replacement) in RULES) {
            result = result.replace(pattern, replacement)
        }
        return result
    }
}

/**
 * Size-capped diagnostic logger (strictly <= 500 KB on disk).
 * Deduplicates consecutive identical error messages and automatically rotates
 * oldest entries when the byte ceiling is reached.
 */
class DiagnosticLogger(
    private val logFile: File,
    private val maxBytes: Int = MAX_LOG_BYTES,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    constructor(context: Context) : this(File(context.filesDir, "diagnostics.log.json"))

    private val mutex = Mutex()
    private val _entries = MutableStateFlow<List<DiagnosticEntry>>(emptyList())
    val entries: StateFlow<List<DiagnosticEntry>> = _entries.asStateFlow()

    @Volatile
    private var loaded = false

    suspend fun loadIfNeeded() {
        if (loaded) return
        mutex.withLock {
            if (!loaded) {
                _entries.value = readFromDisk()
                loaded = true
            }
        }
    }

    suspend fun info(operation: String, message: String, exitCode: Int? = null) =
        append("INFO", operation, message, exitCode)

    suspend fun warn(operation: String, message: String, exitCode: Int? = null) =
        append("WARN", operation, message, exitCode)

    suspend fun error(operation: String, message: String, exitCode: Int? = null) =
        append("ERROR", operation, message, exitCode)

    suspend fun append(level: String, operation: String, rawMessage: String, exitCode: Int? = null) {
        val safeMessage = LogRedactor.redact(rawMessage.trim()).take(MAX_ENTRY_MESSAGE_CHARS)
        val safeOp = LogRedactor.redact(operation.trim()).take(64)
        val now = clock()

        mutex.withLock {
            if (!loaded) {
                _entries.value = readFromDisk()
                loaded = true
            }
            val current = _entries.value.toMutableList()
            val last = current.lastOrNull()
            if (last != null &&
                last.level == level &&
                last.operation == safeOp &&
                last.message == safeMessage &&
                last.exitCode == exitCode
            ) {
                current[current.lastIndex] = last.copy(
                    timestampMs = now,
                    repeatCount = last.repeatCount + 1
                )
            } else {
                current.add(
                    DiagnosticEntry(
                        timestampMs = now,
                        level = level,
                        operation = safeOp,
                        message = safeMessage,
                        exitCode = exitCode,
                        repeatCount = 1
                    )
                )
            }

            val trimmed = enforceByteLimit(current, maxBytes)
            _entries.value = trimmed
            writeToDisk(trimmed)
        }
    }

    suspend fun clear() {
        mutex.withLock {
            _entries.value = emptyList()
            withContext(Dispatchers.IO) {
                if (logFile.exists()) {
                    logFile.delete()
                }
            }
            loaded = true
        }
    }

    fun formatForExport(): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        return buildString {
            appendLine("FreeLLMAPI Companion Diagnostic Logs")
            appendLine("Generated: ${formatter.format(Date(clock()))}")
            appendLine("Entries: ${_entries.value.size} (max 500 KB ring buffer, redacted)")
            appendLine("---")
            for (entry in _entries.value) {
                val ts = formatter.format(Date(entry.timestampMs))
                val codePart = entry.exitCode?.let { " [exit=$it]" } ?: ""
                val repeatPart = if (entry.repeatCount > 1) " (×${entry.repeatCount})" else ""
                appendLine("$ts [${entry.level}] ${entry.operation}$codePart: ${entry.message}$repeatPart")
            }
        }.trimEnd()
    }

    fun currentSizeBytes(): Long = if (logFile.exists()) logFile.length() else 0L

    private fun enforceByteLimit(list: MutableList<DiagnosticEntry>, limitBytes: Int): List<DiagnosticEntry> {
        var encoded = serialize(list).toByteArray(Charsets.UTF_8)
        while (encoded.size > limitBytes && list.isNotEmpty()) {
            // Drop oldest 10% (at least 1) to amortize rotation cost
            val dropCount = maxOf(1, list.size / 10)
            repeat(minOf(dropCount, list.size)) {
                list.removeAt(0)
            }
            encoded = serialize(list).toByteArray(Charsets.UTF_8)
        }
        return list
    }

    private fun serialize(list: List<DiagnosticEntry>): String {
        val array = JSONArray()
        for (entry in list) {
            val obj = JSONObject()
                .put("t", entry.timestampMs)
                .put("l", entry.level)
                .put("o", entry.operation)
                .put("m", entry.message)
                .put("r", entry.repeatCount)
            if (entry.exitCode != null) {
                obj.put("e", entry.exitCode)
            }
            array.put(obj)
        }
        return array.toString()
    }

    private fun deserialize(raw: String): List<DiagnosticEntry> {
        val result = mutableListOf<DiagnosticEntry>()
        val array = JSONArray(raw)
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            result.add(
                DiagnosticEntry(
                    timestampMs = obj.optLong("t", 0L),
                    level = obj.optString("l", "INFO"),
                    operation = obj.optString("o", "app"),
                    message = LogRedactor.redact(obj.optString("m", "")),
                    exitCode = if (obj.has("e")) obj.optInt("e") else null,
                    repeatCount = obj.optInt("r", 1).coerceAtLeast(1)
                )
            )
        }
        return result
    }

    private suspend fun readFromDisk(): List<DiagnosticEntry> = withContext(Dispatchers.IO) {
        if (!logFile.exists()) return@withContext emptyList()
        runCatching {
            val text = logFile.readText(Charsets.UTF_8)
            if (text.isBlank()) emptyList() else deserialize(text)
        }.getOrDefault(emptyList())
    }

    private suspend fun writeToDisk(list: List<DiagnosticEntry>) = withContext(Dispatchers.IO) {
        runCatching {
            logFile.parentFile?.mkdirs()
            val payload = serialize(list)
            logFile.writeText(payload, Charsets.UTF_8)
        }
    }

    companion object {
        const val MAX_LOG_BYTES = 500 * 1024 // 500 KB strict maximum
        private const val MAX_ENTRY_MESSAGE_CHARS = 1500
    }
}
