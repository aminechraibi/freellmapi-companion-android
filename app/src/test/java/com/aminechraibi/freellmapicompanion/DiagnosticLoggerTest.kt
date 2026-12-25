package com.aminechraibi.freellmapicompanion

import com.aminechraibi.freellmapicompanion.data.logs.DiagnosticLogger
import com.aminechraibi.freellmapicompanion.data.logs.LogRedactor
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DiagnosticLoggerTest {

    @Test
    fun `redactor strips bearer tokens api keys and passwords`() {
        val raw = "Authorization: Bearer super_secret_token sk-1234567890abcdef api_key=my_hidden_key password=hunter2"
        val safe = LogRedactor.redact(raw)
        assertFalse(safe.contains("super_secret_token"))
        assertFalse(safe.contains("sk-1234567890abcdef"))
        assertFalse(safe.contains("my_hidden_key"))
        assertFalse(safe.contains("hunter2"))
        assertTrue(safe.contains("[REDACTED]"))
    }

    @Test
    fun `logger deduplicates repeated identical errors`() = runTest {
        val tempFile = File.createTempFile("diag_dedup", ".json")
        try {
            val logger = DiagnosticLogger(tempFile, maxBytes = 10_000)
            logger.error("probe", "Connection refused", exitCode = 1)
            logger.error("probe", "Connection refused", exitCode = 1)
            logger.error("probe", "Connection refused", exitCode = 1)

            assertEquals(1, logger.entries.value.size)
            assertEquals(3, logger.entries.value.first().repeatCount)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `logger enforces byte limit by rotating oldest entries`() = runTest {
        val tempFile = File.createTempFile("diag_cap", ".json")
        try {
            val cap = 2048
            val logger = DiagnosticLogger(tempFile, maxBytes = cap)
            repeat(60) { i ->
                logger.info("op_$i", "Message payload number $i " + "x".repeat(60))
            }
            assertTrue("Expected log file <= $cap bytes, got ${tempFile.length()}", tempFile.length() <= cap)
            assertTrue(logger.entries.value.isNotEmpty())
            assertTrue(logger.entries.value.last().operation == "op_59")
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `export formatting includes metadata and redaction`() = runTest {
        val tempFile = File.createTempFile("diag_export", ".json")
        try {
            val logger = DiagnosticLogger(tempFile, maxBytes = 10_000)
            logger.warn("auth", "Rejected header Authorization: Bearer abcdef123456", exitCode = 401)
            val text = logger.formatForExport()
            assertTrue(text.contains("[exit=401]"))
            assertFalse(text.contains("abcdef123456"))
        } finally {
            tempFile.delete()
        }
    }
}
