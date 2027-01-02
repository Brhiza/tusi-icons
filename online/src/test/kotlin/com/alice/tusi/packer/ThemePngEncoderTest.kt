package com.alice.tusi.packer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.hypot

class ThemePngEncoderTest {
    private fun makeRoundedGradientIcon(size: Int): IntArray {
        val pixels = IntArray(size * size)
        val half = size / 2.0
        val radius = size * 0.42
        val corner = size * 0.12
        for (y in 0 until size) {
            for (x in 0 until size) {
                val dx = (abs(x + 0.5 - half) - (radius - corner)).coerceAtLeast(0.0)
                val dy = (abs(y + 0.5 - half) - (radius - corner)).coerceAtLeast(0.0)
                val dist = hypot(dx, dy) - corner
                val alpha = when {
                    dist <= -1.0 -> 255
                    dist >= 1.0 -> 0
                    else -> (((1.0 - dist) * 0.5) * 255.0).toInt().coerceIn(0, 255)
                }
                val r = ((x * 220) / size + 25).coerceIn(0, 255)
                val g = ((y * 190) / size + 40).coerceIn(0, 255)
                val b = (((x + y) * 160) / (size * 2) + 80).coerceIn(0, 255)
                val inBadge = hypot(x - half, y - half) < size * 0.18
                pixels[y * size + x] = if (inBadge) {
                    (alpha shl 24) or (250 shl 16) or (245 shl 8) or 235
                } else {
                    (alpha shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        return pixels
    }

    private fun encodeDeflatedRgbaPng(pixels: IntArray, width: Int, height: Int): ByteArray {
        val raw = ByteArray(height * (1 + width * 4))
        var pOff = 0
        var rOff = 0
        for (y in 0 until height) {
            raw[rOff++] = 0
            for (x in 0 until width) {
                val argb = pixels[pOff++]
                raw[rOff++] = ((argb ushr 16) and 0xFF).toByte()
                raw[rOff++] = ((argb ushr 8) and 0xFF).toByte()
                raw[rOff++] = (argb and 0xFF).toByte()
                raw[rOff++] = ((argb ushr 24) and 0xFF).toByte()
            }
        }
        val def = Deflater(6)
        val out = ByteArrayOutputStream(raw.size / 2)
        val buf = ByteArray(8192)
        try {
            def.setInput(raw)
            def.finish()
            while (!def.finished()) {
                val n = def.deflate(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
        } finally {
            def.end()
        }
        // Account for minimal PNG header + IHDR + IDAT + IEND framing (57 bytes).
        return ByteArray(out.size() + 57)
    }

    private class DecodedPng8(
        val width: Int,
        val height: Int,
        val argb: IntArray,
        val paletteCount: Int,
        val hasTrns: Boolean,
    )

    private fun decodeAndVerifyPng8(bytes: ByteArray): DecodedPng8 {
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertTrue("Invalid PNG signature", bytes.size > 8 && bytes.copyOf(8).contentEquals(sig))
        val bb = ByteBuffer.wrap(bytes, 8, bytes.size - 8)
        var width = 0
        var height = 0
        var plte: ByteArray? = null
        var trns: ByteArray? = null
        val idat = ByteArrayOutputStream()
        var sawIend = false

        while (bb.remaining() >= 8) {
            val len = bb.int
            assertTrue("Negative chunk length", len >= 0 && len <= bb.remaining() - 4)
            val typeBytes = ByteArray(4)
            bb.get(typeBytes)
            val type = String(typeBytes, Charsets.US_ASCII)
            val data = ByteArray(len)
            bb.get(data)
            val expectedCrc = bb.int
            val crc = CRC32()
            crc.update(typeBytes)
            crc.update(data)
            assertEquals("CRC mismatch in chunk $type", crc.value.toInt(), expectedCrc)

            when (type) {
                "IHDR" -> {
                    val ihdr = ByteBuffer.wrap(data)
                    width = ihdr.int
                    height = ihdr.int
                    assertEquals("bitDepth must be 8", 8, ihdr.get().toInt() and 0xFF)
                    assertEquals("colorType must be 3 (indexed)", 3, ihdr.get().toInt() and 0xFF)
                    assertEquals("compression must be 0", 0, ihdr.get().toInt() and 0xFF)
                    assertEquals("filter must be 0", 0, ihdr.get().toInt() and 0xFF)
                    assertEquals("interlace must be 0", 0, ihdr.get().toInt() and 0xFF)
                }
                "PLTE" -> plte = data
                "tRNS" -> trns = data
                "IDAT" -> idat.write(data)
                "IEND" -> {
                    sawIend = true
                    break
                }
            }
        }
        assertTrue("Missing IEND chunk", sawIend)
        val palette = plte ?: error("Missing PLTE chunk")
        assertTrue("PLTE length must be multiple of 3", palette.size % 3 == 0)
        val paletteCount = palette.size / 3
        assertTrue("Palette count out of range: $paletteCount", paletteCount in 1..256)
        if (trns != null) {
            assertTrue("tRNS longer than PLTE", trns.size <= paletteCount)
        }

        val inflater = Inflater()
        val scanlines = ByteArray(height * (1 + width))
        val filled = try {
            inflater.setInput(idat.toByteArray())
            val n = inflater.inflate(scanlines)
            assertTrue("Unexpected trailing IDAT data", inflater.finished())
            n
        } finally {
            inflater.end()
        }
        assertEquals("Decoded scanline byte count mismatch", scanlines.size, filled)

        val outArgb = IntArray(width * height)
        var sOff = 0
        var pOff = 0
        for (y in 0 until height) {
            assertEquals("Expected filter byte 0 at row $y", 0, scanlines[sOff++].toInt() and 0xFF)
            for (x in 0 until width) {
                val idx = scanlines[sOff++].toInt() and 0xFF
                assertTrue("Palette index out of bounds: $idx", idx < paletteCount)
                val r = palette[idx * 3].toInt() and 0xFF
                val g = palette[idx * 3 + 1].toInt() and 0xFF
                val b = palette[idx * 3 + 2].toInt() and 0xFF
                val a = if (trns != null && idx < trns.size) trns[idx].toInt() and 0xFF else 255
                outArgb[pOff++] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return DecodedPng8(width, height, outArgb, paletteCount, trns != null)
    }

    @Test
    fun encodePng8ProducesValidAlphaIndexedPngSmallerThanRgba() {
        for (size in listOf(192, 224)) {
            val pixels = makeRoundedGradientIcon(size)
            val rgbaBytes = encodeDeflatedRgbaPng(pixels, size, size)
            val png8Bytes = ThemePngEncoder.encodePng8(pixels, size, size)

            assertTrue(
                "Expected PNG8 (${png8Bytes.size}) < 50% of RGBA (${rgbaBytes.size}) at ${size}px",
                png8Bytes.size * 2 < rgbaBytes.size,
            )

            val decoded = decodeAndVerifyPng8(png8Bytes)
            assertEquals(size, decoded.width)
            assertEquals(size, decoded.height)
            assertTrue("Expected tRNS chunk for transparent rounded corners", decoded.hasTrns)

            // Corners must stay completely transparent.
            for ((cx, cy) in listOf(0 to 0, size - 1 to 0, 0 to size - 1, size - 1 to size - 1)) {
                val a = (decoded.argb[cy * size + cx] ushr 24) and 0xFF
                assertEquals("Corner ($cx,$cy) alpha mismatch at ${size}px", 0, a)
            }

            // Center opaque region must closely match original RGB.
            var errSum = 0L
            var sampleCount = 0L
            val lo = (size * 0.30).toInt()
            val hi = (size * 0.70).toInt()
            for (y in lo until hi) {
                for (x in lo until hi) {
                    val orig = pixels[y * size + x]
                    val dec = decoded.argb[y * size + x]
                    assertEquals(255, (dec ushr 24) and 0xFF)
                    errSum += abs(((orig ushr 16) and 0xFF) - ((dec ushr 16) and 0xFF))
                    errSum += abs(((orig ushr 8) and 0xFF) - ((dec ushr 8) and 0xFF))
                    errSum += abs((orig and 0xFF) - (dec and 0xFF))
                    sampleCount += 3
                }
            }
            val meanErr = errSum.toDouble() / sampleCount
            assertTrue("Mean channel error too high at ${size}px: $meanErr", meanErr < 10.0)
        }
    }

    @Test
    fun encodePng8HandlesAllTransparentAndSingleSolidColor() {
        val w = 32
        val h = 32
        val transparent = IntArray(w * h) { 0 }
        val tDecoded = decodeAndVerifyPng8(ThemePngEncoder.encodePng8(transparent, w, h))
        assertEquals(w, tDecoded.width)
        assertEquals(h, tDecoded.height)
        assertEquals(1, tDecoded.paletteCount)
        assertEquals(0, (tDecoded.argb[16 * w + 16] ushr 24) and 0xFF)

        val solid = IntArray(w * h) { 0xFF336699.toInt() }
        val sDecoded = decodeAndVerifyPng8(ThemePngEncoder.encodePng8(solid, w, h))
        assertEquals(w, sDecoded.width)
        assertEquals(h, sDecoded.height)
        assertEquals(1, sDecoded.paletteCount)
        assertTrue("Fully opaque solid image should omit tRNS", !sDecoded.hasTrns)
        assertEquals(0xFF336699.toInt(), sDecoded.argb[10 * w + 10])
    }

    @Test
    fun encodeAdaptivePngRespectsFlagAndFallback() {
        val pixels = makeRoundedGradientIcon(192)
        var fallbackCalls = 0
        val raw = ThemePngEncoder.encodeAdaptivePng(pixels, 192, 192, compressToPng8 = false) {
            fallbackCalls++
            encodeDeflatedRgbaPng(pixels, 192, 192)
        }
        assertEquals(1, fallbackCalls)
        assertTrue(raw.isNotEmpty())

        var fallbackCallsWhenCompressed = 0
        val compressed = ThemePngEncoder.encodeAdaptivePng(pixels, 192, 192, compressToPng8 = true) {
            fallbackCallsWhenCompressed++
            encodeDeflatedRgbaPng(pixels, 192, 192)
        }
        assertEquals(0, fallbackCallsWhenCompressed)
        assertTrue(compressed.size * 2 < raw.size)
    }
}
