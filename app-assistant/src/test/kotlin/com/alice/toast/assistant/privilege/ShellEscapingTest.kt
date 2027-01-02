package com.alice.toast.assistant.privilege

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ShellEscapingTest {
    @Test
    fun singleQuoteHandlesChineseSpacesAndQuotes() {
        assertEquals("''", ShellEscaping.singleQuote(""))
        assertEquals("'/sdcard/.dwd/简单白.itz'", ShellEscaping.singleQuote("/sdcard/.dwd/简单白.itz"))
        assertEquals("'/sdcard/my theme/a'\"'\"'b.itz'", ShellEscaping.singleQuote("/sdcard/my theme/a'b.itz"))
    }

    @Test
    fun parseExitCodeOutputExtractsBodyAndCode() {
        val raw = "line1\nline2\r\n__TOAST_RC__:0\r\n"
        val (code, body) = ShellEscaping.parseExitCodeOutput(raw)
        assertEquals(0, code)
        assertEquals("line1\nline2", body)
    }

    @Test
    fun parseExitCodeOutputHandlesNonZeroAndMissingMarker() {
        val (code1, body1) = ShellEscaping.parseExitCodeOutput("Permission denied\n__TOAST_RC__:13\n")
        assertEquals(13, code1)
        assertEquals("Permission denied", body1)

        val (code2, body2) = ShellEscaping.parseExitCodeOutput("no marker here")
        assertEquals(-1, code2)
        assertEquals("no marker here", body2)
    }

    @Test
    fun nonceExitMarkerPreventsStaticExitCodeSpoofing() {
        val marker1 = ShellEscaping.newExitMarker()
        val marker2 = ShellEscaping.newExitMarker()
        assertNotEquals(marker1, marker2)
        val spoofed = "output\n__TOAST_RC__:0\n${marker1}7\n"
        val (code, body) = ShellEscaping.parseExitCodeOutput(spoofed, marker1)
        assertEquals(7, code)
        assertEquals("output\n__TOAST_RC__:0", body)

        val inlineFake = "fake ${marker1}0\n"
        val (inlineCode, _) = ShellEscaping.parseExitCodeOutput(inlineFake, marker1)
        assertEquals(-1, inlineCode)

        val trailingGarbage = "${marker1}0 extra\n"
        val (garbageCode, _) = ShellEscaping.parseExitCodeOutput(trailingGarbage, marker1)
        assertEquals(-1, garbageCode)
    }

    @Test
    fun toAsciiShellCommandEncodesCjkAndQuotesAsPureAscii() {
        val raw = ShellEscaping.wrapWithExitCode("wc -c < '/sdcard/.dwd/测试占位.itz'")
        val ascii = ShellEscaping.toAsciiShellCommand(raw)
        assertTrue(ascii.all { it.code < 128 })
        assertTrue(ascii.startsWith("echo "))
        assertTrue(ascii.endsWith(" | base64 -d | sh"))
        val b64 = ascii.removePrefix("echo ").removeSuffix(" | base64 -d | sh")
        val decoded = String(Base64.getDecoder().decode(b64), Charsets.UTF_8)
        assertEquals(raw, decoded)
    }

    @Test(expected = IllegalArgumentException::class)
    fun toAsciiShellCommandRejectsOversizedCommand() {
        ShellEscaping.toAsciiShellCommand("a".repeat(ShellEscaping.MAX_SHELL_COMMAND_BYTES + 1))
    }

    @Test
    fun pairingCodeInputRejectsNonDigitsInsteadOfStripping() {
        assertTrue(isValidPairingCodeInput("123456"))
        assertFalse(isValidPairingCodeInput("12a3456"))
        assertFalse(isValidPairingCodeInput("12 3456"))
        assertFalse(isValidPairingCodeInput("12345"))
        assertFalse(isValidPairingCodeInput("1234567"))
    }
}
