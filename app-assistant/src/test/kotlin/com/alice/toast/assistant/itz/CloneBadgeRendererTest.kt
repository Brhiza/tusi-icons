package com.alice.toast.assistant.itz

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater

class CloneBadgeRendererTest {
    @Test
    fun specsMatchOfficialVivoCloneBadgeCanvases() {
        assertEquals(
            listOf(
                CloneBadgeMode.OFFICIAL,
                CloneBadgeMode.FOLLOW_THEME,
                CloneBadgeMode.HIDDEN,
                CloneBadgeMode.TOAST_ORANGE,
                CloneBadgeMode.FROSTED_WHITE,
                CloneBadgeMode.CUSTOM,
            ),
            CloneBadgeMode.entries,
        )
        assertEquals(4, CloneBadgeRenderer.SPECS.size)
        val expected = listOf(
            Triple("launcher/clone_flag_normal.png", 256 to 256, Triple(158, 158, 44)),
            Triple("launcher/clone_flag_normal_1_2_b_s0_1x2.png", 320 to 752, Triple(198, 582, 50)),
            Triple("launcher/clone_flag_normal_2_1_b_s0_2x1.png", 752 to 320, Triple(577, 205, 50)),
            Triple("launcher/clone_flag_normal_2_2_b_s0_2x2.png", 752 to 752, Triple(578, 610, 50)),
        )
        for ((spec, exp) in CloneBadgeRenderer.SPECS.zip(expected)) {
            assertEquals(exp.first, spec.entryPath)
            assertEquals(exp.second.first, spec.width)
            assertEquals(exp.second.second, spec.height)
            assertEquals(exp.third.first, spec.badgeX)
            assertEquals(exp.third.second, spec.badgeY)
            assertEquals(exp.third.third, spec.badgeSize)
        }
    }

    @Test
    fun followThemeReturnsEmptyMapAndHiddenProducesFullyTransparentPngs() {
        assertTrue(CloneBadgeRenderer.renderOverlays(CloneBadgeMode.FOLLOW_THEME).isEmpty())

        val hidden = CloneBadgeRenderer.renderOverlays(CloneBadgeMode.HIDDEN)
        assertEquals(4, hidden.size)
        for (spec in CloneBadgeRenderer.SPECS) {
            val bytes = hidden.getValue(spec.entryPath)
            val decoded = decodeRgbaPng(bytes)
            assertEquals(spec.width, decoded.width)
            assertEquals(spec.height, decoded.height)
            for (y in 0 until decoded.height) {
                val rowStart = y * (1 + decoded.width * 4) + 1
                for (x in 0 until decoded.width) {
                    assertEquals("Pixel ($x,$y) must be transparent in HIDDEN", 0, decoded.raw[rowStart + x * 4 + 3].toInt() and 0xFF)
                }
            }
        }
    }

    @Test
    fun builtInStylesDrawStrictlyInsideOfficialBadgeBox() {
        val modes = listOf(
            CloneBadgeMode.OFFICIAL,
            CloneBadgeMode.TOAST_ORANGE,
            CloneBadgeMode.FROSTED_WHITE,
        )
        for (mode in modes) {
            val overlays = CloneBadgeRenderer.renderOverlays(mode)
            assertEquals(4, overlays.size)
            for (spec in CloneBadgeRenderer.SPECS) {
                val decoded = decodeRgbaPng(overlays.getValue(spec.entryPath))
                assertEquals(spec.width, decoded.width)
                assertEquals(spec.height, decoded.height)
                var visibleInside = 0
                val xEnd = spec.badgeX + spec.badgeSize
                val yEnd = spec.badgeY + spec.badgeSize
                for (y in 0 until decoded.height) {
                    val rowStart = y * (1 + decoded.width * 4) + 1
                    for (x in 0 until decoded.width) {
                        val alpha = decoded.raw[rowStart + x * 4 + 3].toInt() and 0xFF
                        val inside = x in spec.badgeX until xEnd && y in spec.badgeY until yEnd
                        if (inside) {
                            if (alpha >= 180) visibleInside++
                        } else if (alpha != 0) {
                            fail("Mode $mode leaked non-zero alpha=$alpha outside badge box at ($x,$y) in ${spec.fileName}")
                        }
                    }
                }
                assertTrue("Mode $mode must render visible badge pixels in ${spec.fileName}", visibleInside > 500)
            }
        }
    }

    @Test
    fun builtInStylesStayStrictlyInsideActiveMaskAndToastRoundedBounds() {
        val spec = CloneBadgeRenderer.SPECS.first()
        val masks = listOf(
            Triple("active_mask(60..260, r=44)", 60.0 to 260.0, 44.0),
            Triple("Toast(34..286, r=50)", 34.0 to 286.0, 50.0),
        )
        val modes = listOf(
            CloneBadgeMode.OFFICIAL,
            CloneBadgeMode.TOAST_ORANGE,
            CloneBadgeMode.FROSTED_WHITE,
        )
        for (mode in modes) {
            val decoded = decodeRgbaPng(CloneBadgeRenderer.renderOverlays(mode).getValue(spec.entryPath))
            for ((maskName, range, radius) in masks) {
                var clipped = 0
                for (y in 0 until decoded.height) {
                    val rowStart = y * (1 + decoded.width * 4) + 1
                    for (x in 0 until decoded.width) {
                        val alpha = decoded.raw[rowStart + x * 4 + 3].toInt() and 0xFF
                        if (alpha > 0) {
                            assertTrue("1x1 badge pixel ($x,$y) must stay <= 202", x <= 202 && y <= 202)
                            if (!isInsideRoundedRect(x + 0.5, y + 0.5, range.first, range.second, radius)) {
                                clipped++
                            }
                        }
                    }
                }
                assertEquals("Mode $mode clipped $clipped px under $maskName", 0, clipped)
            }
        }
    }

    private fun isInsideRoundedRect(x: Double, y: Double, min: Double, max: Double, r: Double): Boolean {
        if (x < min || x > max || y < min || y > max) return false
        val innerMin = min + r
        val innerMax = max - r
        val cx = when {
            x < innerMin -> innerMin
            x > innerMax -> innerMax
            else -> return true
        }
        val cy = when {
            y < innerMin -> innerMin
            y > innerMax -> innerMax
            else -> return true
        }
        val dx = x - cx
        val dy = y - cy
        return dx * dx + dy * dy <= r * r
    }

    @Test
    fun customModeValidatesAllFourPngOverlaysAndReturnsExactBytes() {
        val samplePng = tinyPng(4, 4)
        val valid = CloneBadgeRenderer.SPECS.associate { it.entryPath to samplePng }
        val result = CloneBadgeRenderer.renderOverlays(CloneBadgeMode.CUSTOM, valid)
        assertEquals(4, result.size)
        for (spec in CloneBadgeRenderer.SPECS) {
            assertArrayEquals(samplePng, result[spec.entryPath])
        }

        val missingOne = valid.toMutableMap().apply { remove(CloneBadgeRenderer.SPECS.last().entryPath) }
        val notPng = valid.toMutableMap().apply { put(CloneBadgeRenderer.SPECS.first().entryPath, "bad".toByteArray()) }
        for (bad in listOf(emptyMap(), missingOne, notPng)) {
            try {
                CloneBadgeRenderer.renderOverlays(CloneBadgeMode.CUSTOM, bad)
                fail("Expected IllegalArgumentException for invalid custom overlays")
            } catch (e: IllegalArgumentException) {
                assertEquals("请先选择自定义分身角标图片", e.message)
            }
        }
    }

    @Test
    fun renderBadgePreviewPngReturnsSizedPngForBuiltInModesAndNullOtherwise() {
        assertNull(CloneBadgeRenderer.renderBadgePreviewPng(CloneBadgeMode.FOLLOW_THEME))
        assertNull(CloneBadgeRenderer.renderBadgePreviewPng(CloneBadgeMode.HIDDEN))
        assertNull(CloneBadgeRenderer.renderBadgePreviewPng(CloneBadgeMode.CUSTOM))

        for (mode in listOf(CloneBadgeMode.OFFICIAL, CloneBadgeMode.TOAST_ORANGE, CloneBadgeMode.FROSTED_WHITE)) {
            val png = requireNotNull(CloneBadgeRenderer.renderBadgePreviewPng(mode, 96)) {
                "Expected non-null preview PNG for $mode"
            }
            val decoded = decodeRgbaPng(png)
            assertEquals(96, decoded.width)
            assertEquals(96, decoded.height)
            var visible = 0
            for (y in 0 until decoded.height) {
                val rowStart = y * (1 + decoded.width * 4) + 1
                for (x in 0 until decoded.width) {
                    if ((decoded.raw[rowStart + x * 4 + 3].toInt() and 0xFF) >= 180) visible++
                }
            }
            assertTrue("Expected visible pixels in $mode preview", visible > 1000)
        }

        // Verify OFFICIAL motif colors: semi-transparent dark outer disc, solid white left circle, semi-transparent right circle.
        val official = decodeRgbaPng(requireNotNull(CloneBadgeRenderer.renderBadgePreviewPng(CloneBadgeMode.OFFICIAL, 96)))
        fun pixelAt(x: Int, y: Int): IntArray {
            val idx = y * (1 + official.width * 4) + 1 + x * 4
            return intArrayOf(
                official.raw[idx].toInt() and 0xFF,
                official.raw[idx + 1].toInt() and 0xFF,
                official.raw[idx + 2].toInt() and 0xFF,
                official.raw[idx + 3].toInt() and 0xFF,
            )
        }
        val outerDark = pixelAt(48, 12)
        assertTrue("Outer disc alpha=${outerDark[3]} expected in 180..220", outerDark[3] in 180..220)
        assertTrue("Outer disc RGB should be <20", outerDark[0] < 20 && outerDark[1] < 20 && outerDark[2] < 20)

        val leftWhite = pixelAt(35, 48)
        assertEquals(255, leftWhite[3])
        assertTrue("Left circle should be solid white", leftWhite[0] >= 250 && leftWhite[1] >= 250 && leftWhite[2] >= 250)

        val rightGray = pixelAt(59, 48)
        assertTrue("Right circle alpha=${rightGray[3]} expected in 210..245", rightGray[3] in 210..245)
        assertTrue("Right circle should be semi-transparent white/gray", rightGray[0] in 120..170 && rightGray[0] == rightGray[1] && rightGray[1] == rightGray[2])
    }

    private data class DecodedPng(val width: Int, val height: Int, val raw: ByteArray)

    private fun decodeRgbaPng(bytes: ByteArray): DecodedPng {
        val width = ItzInspector.readPngWidth(bytes) ?: error("Invalid PNG")
        val height = ByteBuffer.wrap(bytes, 20, 4).int
        val idat = ByteArrayOutputStream()
        var offset = 8
        while (offset + 8 <= bytes.size) {
            val len = ByteBuffer.wrap(bytes, offset, 4).int
            val type = String(bytes, offset + 4, 4, Charsets.US_ASCII)
            if (type == "IDAT") idat.write(bytes, offset + 8, len)
            if (type == "IEND") break
            offset += 12 + len
        }
        val inflater = Inflater()
        inflater.setInput(idat.toByteArray())
        val raw = ByteArray(height * (1 + width * 4))
        val outLen = inflater.inflate(raw)
        inflater.end()
        assertEquals(raw.size, outLen)
        return DecodedPng(width, height, raw)
    }

    private fun tinyPng(w: Int, h: Int): ByteArray {
        val raw = ByteArray(h * (1 + w * 4))
        val deflater = Deflater(Deflater.BEST_SPEED)
        deflater.setInput(raw)
        deflater.finish()
        val idat = ByteArrayOutputStream()
        val tmp = ByteArray(256)
        while (!deflater.finished()) {
            val n = deflater.deflate(tmp)
            if (n > 0) idat.write(tmp, 0, n)
        }
        deflater.end()
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        fun chunk(type: String, data: ByteArray) {
            val tb = type.toByteArray(Charsets.US_ASCII)
            val crc = CRC32().apply { update(tb); update(data) }
            out.write(ByteBuffer.allocate(4).putInt(data.size).array())
            out.write(tb)
            out.write(data)
            out.write(ByteBuffer.allocate(4).putInt(crc.value.toInt()).array())
        }
        chunk("IHDR", ByteBuffer.allocate(13).putInt(w).putInt(h).put(8).put(6).put(0).put(0).put(0).array())
        chunk("IDAT", idat.toByteArray())
        chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }
}
