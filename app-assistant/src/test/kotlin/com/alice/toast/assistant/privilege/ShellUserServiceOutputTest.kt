package com.alice.toast.assistant.privilege

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader
import java.util.concurrent.atomic.AtomicInteger

class ShellUserServiceOutputTest {
    @Test
    fun defaultOutputLimitStaysSafelyBelowBinderLimit() {
        assertEquals(64 * 1024, MAX_SHELL_OUTPUT_CHARS)
    }

    @Test
    fun sharedBudgetCapsCombinedStdoutAndStderr() {
        val shared = AtomicInteger(100)
        val out = BoundedOutputAccumulator(maxChars = 100, sharedRemainingChars = shared)
        val err = BoundedOutputAccumulator(maxChars = 100, sharedRemainingChars = shared)
        readIntoBoundedAccumulator(StringReader("a".repeat(80)), out)
        readIntoBoundedAccumulator(StringReader("b".repeat(80)), err)
        assertEquals(80, out.build().length)
        val errText = err.build()
        assertTrue(errText.endsWith(TRUNCATED_OUTPUT_SUFFIX))
        assertEquals("b".repeat(20), errText.removeSuffix(TRUNCATED_OUTPUT_SUFFIX))
    }

    @Test
    fun truncateShellOutputLeavesContentWithinLimitUntouched() {
        assertEquals("hello", truncateShellOutput("hello", maxChars = 10))
        val exact = "a".repeat(10)
        assertEquals(exact, truncateShellOutput(exact, maxChars = 10))
        assertFalse(truncateShellOutput(exact, maxChars = 10).contains(TRUNCATED_OUTPUT_SUFFIX))
    }

    @Test
    fun truncateShellOutputAppendsMarkerWhenOverLimit() {
        val over = "x".repeat(15)
        val result = truncateShellOutput(over, maxChars = 10)
        assertEquals("x".repeat(10) + TRUNCATED_OUTPUT_SUFFIX, result)
    }

    @Test
    fun readIntoBoundedAccumulatorCapsDefaultLimitAndDrainsStream() {
        val total = MAX_SHELL_OUTPUT_CHARS + 50_000
        val source = "z".repeat(total)
        var reachedEof = false
        val reader = object : StringReader(source) {
            override fun read(cbuf: CharArray, off: Int, len: Int): Int {
                val n = super.read(cbuf, off, len)
                if (n < 0) reachedEof = true
                return n
            }
        }
        val acc = BoundedOutputAccumulator()
        readIntoBoundedAccumulator(reader, acc)
        val out = acc.build()
        assertTrue(reachedEof)
        assertEquals(MAX_SHELL_OUTPUT_CHARS + TRUNCATED_OUTPUT_SUFFIX.length, out.length)
        assertTrue(out.endsWith(TRUNCATED_OUTPUT_SUFFIX))
        assertEquals("z".repeat(MAX_SHELL_OUTPUT_CHARS), out.removeSuffix(TRUNCATED_OUTPUT_SUFFIX))
    }

    @Test
    fun readIntoBoundedAccumulatorDoesNotMarkExactBoundaryAsTruncated() {
        val exact = "k".repeat(MAX_SHELL_OUTPUT_CHARS)
        val acc = BoundedOutputAccumulator()
        readIntoBoundedAccumulator(StringReader(exact), acc)
        val out = acc.build()
        assertEquals(MAX_SHELL_OUTPUT_CHARS, out.length)
        assertFalse(out.endsWith(TRUNCATED_OUTPUT_SUFFIX))
    }
}
