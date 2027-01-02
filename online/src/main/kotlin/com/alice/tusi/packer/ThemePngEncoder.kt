package com.alice.tusi.packer

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.PriorityQueue
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.sqrt

/**
 * Pure JVM/Android RGBA-aware indexed PNG8 encoder (RFC 2083, colorType=3, 8-bit PLTE + tRNS).
 * Preserves crisp transparency and smooth anti-aliased edges while shrinking vendor theme icons
 * ~4–5x so offline full-catalog exports fit inside strict OEM size ceilings (e.g. Honor 96 MiB).
 */
object ThemePngEncoder {
    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )
    private const val TRANSPARENT_ALPHA_MAX = 2
    private const val MAX_PALETTE_SIZE = 256

    private class HistogramTable(initialCapacity: Int = 4096) {
        private var mask = initialCapacity - 1
        private var keys = IntArray(initialCapacity) { -1 }
        var counts = IntArray(initialCapacity)
        private var sumR = LongArray(initialCapacity)
        private var sumG = LongArray(initialCapacity)
        private var sumB = LongArray(initialCapacity)
        private var sumA = LongArray(initialCapacity)
        private var keyToCompact = IntArray(initialCapacity) { -1 }
        var size = 0
            private set

        // Compact arrays built after filling for cache-friendly Median-Cut.
        var compactKeys = IntArray(0)
            private set
        var compactCounts = IntArray(0)
            private set
        var compactSumR = LongArray(0)
            private set
        var compactSumG = LongArray(0)
            private set
        var compactSumB = LongArray(0)
            private set
        var compactSumA = LongArray(0)
            private set

        fun add(key: Int, r: Int, g: Int, b: Int, a: Int): Int {
            if (size * 3 >= keys.size * 2) {
                rehash(keys.size shl 1)
            }
            var idx = mix(key) and mask
            while (true) {
                val cur = keys[idx]
                if (cur == key) {
                    counts[idx]++
                    sumR[idx] += r.toLong()
                    sumG[idx] += g.toLong()
                    sumB[idx] += b.toLong()
                    sumA[idx] += a.toLong()
                    return keyToCompact[idx]
                }
                if (cur == -1) {
                    val compact = size++
                    keys[idx] = key
                    counts[idx] = 1
                    sumR[idx] = r.toLong()
                    sumG[idx] = g.toLong()
                    sumB[idx] = b.toLong()
                    sumA[idx] = a.toLong()
                    keyToCompact[idx] = compact
                    return compact
                }
                idx = (idx + 1) and mask
            }
        }

        fun compact() {
            compactKeys = IntArray(size)
            compactCounts = IntArray(size)
            compactSumR = LongArray(size)
            compactSumG = LongArray(size)
            compactSumB = LongArray(size)
            compactSumA = LongArray(size)
            for (i in keys.indices) {
                val c = keyToCompact[i]
                if (c >= 0) {
                    compactKeys[c] = keys[i]
                    compactCounts[c] = counts[i]
                    compactSumR[c] = sumR[i]
                    compactSumG[c] = sumG[i]
                    compactSumB[c] = sumB[i]
                    compactSumA[c] = sumA[i]
                }
            }
        }

        private fun rehash(newCap: Int) {
            val newMask = newCap - 1
            val newKeys = IntArray(newCap) { -1 }
            val newCounts = IntArray(newCap)
            val newSumR = LongArray(newCap)
            val newSumG = LongArray(newCap)
            val newSumB = LongArray(newCap)
            val newSumA = LongArray(newCap)
            val newCompact = IntArray(newCap) { -1 }
            for (i in keys.indices) {
                val k = keys[i]
                if (k == -1) continue
                var idx = mix(k) and newMask
                while (newKeys[idx] != -1) {
                    idx = (idx + 1) and newMask
                }
                newKeys[idx] = k
                newCounts[idx] = counts[i]
                newSumR[idx] = sumR[i]
                newSumG[idx] = sumG[i]
                newSumB[idx] = sumB[i]
                newSumA[idx] = sumA[i]
                newCompact[idx] = keyToCompact[i]
            }
            mask = newMask
            keys = newKeys
            counts = newCounts
            sumR = newSumR
            sumG = newSumG
            sumB = newSumB
            sumA = newSumA
            keyToCompact = newCompact
        }

        private fun mix(x: Int): Int {
            var h = x
            h = (h xor (h ushr 16)) * 0x45D9F3B
            h = (h xor (h ushr 16)) * 0x45D9F3B
            return h xor (h ushr 16)
        }
    }

    private class ColorBox(
        val start: Int,
        val end: Int,
        val totalPixels: Long,
        val splitChannel: Int,
        val maxSpan: Int,
    ) : Comparable<ColorBox> {
        val priority: Double = if (end - start <= 1 || maxSpan <= 0) {
            0.0
        } else {
            maxSpan.toDouble() * sqrt(totalPixels.toDouble())
        }

        override fun compareTo(other: ColorBox): Int = other.priority.compareTo(this.priority)
    }

    private fun channelValue(key: Int, channel: Int): Int = when (channel) {
        0 -> (key ushr 14) and 0x1F
        1 -> (key ushr 9) and 0x1F
        2 -> (key ushr 4) and 0x1F
        else -> key and 0x0F
    }

    private fun buildBox(order: IntArray, start: Int, end: Int, keys: IntArray, counts: IntArray): ColorBox {
        var minR = 31; var maxR = 0
        var minG = 31; var maxG = 0
        var minB = 31; var maxB = 0
        var minA = 15; var maxA = 0
        var total = 0L
        for (i in start until end) {
            val bIdx = order[i]
            val k = keys[bIdx]
            val r = (k ushr 14) and 0x1F
            val g = (k ushr 9) and 0x1F
            val b = (k ushr 4) and 0x1F
            val a = k and 0x0F
            if (r < minR) minR = r; if (r > maxR) maxR = r
            if (g < minG) minG = g; if (g > maxG) maxG = g
            if (b < minB) minB = b; if (b > maxB) maxB = b
            if (a < minA) minA = a; if (a > maxA) maxA = a
            total += counts[bIdx].toLong()
        }
        val spanR = (maxR - minR) * 8
        val spanG = (maxG - minG) * 8
        val spanB = (maxB - minB) * 8
        val spanA = (maxA - minA) * 16
        var channel = 0
        var maxSpan = spanR
        if (spanG > maxSpan) { channel = 1; maxSpan = spanG }
        if (spanB > maxSpan) { channel = 2; maxSpan = spanB }
        if (spanA > maxSpan) { channel = 3; maxSpan = spanA }
        return ColorBox(start, end, total, channel, maxSpan)
    }

    private fun sortSliceByChannel(order: IntArray, start: Int, end: Int, keys: IntArray, channel: Int) {
        if (end - start <= 1) return
        val packed = LongArray(end - start)
        for (i in start until end) {
            val bIdx = order[i]
            val chVal = channelValue(keys[bIdx], channel).toLong()
            packed[i - start] = (chVal shl 32) or (bIdx.toLong() and 0xFFFFFFFFL)
        }
        packed.sort()
        for (i in packed.indices) {
            order[start + i] = packed[i].toInt()
        }
    }

    /**
     * Encodes an ARGB pixel buffer into an indexed 8-bit PNG (PLTE + optional tRNS).
     * Uses None scanline filtering (optimal run-length friendliness for paletted images).
     */
    fun encodePng8(argb: IntArray, width: Int, height: Int, deflateLevel: Int = 6): ByteArray {
        val pixelCount = width.toLong() * height.toLong()
        require(width > 0 && height > 0 && pixelCount <= Int.MAX_VALUE && argb.size >= pixelCount.toInt()) {
            "Invalid pixel buffer for PNG8 encoding"
        }
        val totalPixels = pixelCount.toInt()
        val pixelBucket = IntArray(totalPixels) { -1 }
        val hist = HistogramTable()
        var hasTransparent = false

        for (i in 0 until totalPixels) {
            val px = argb[i]
            val a = (px ushr 24) and 0xFF
            if (a <= TRANSPARENT_ALPHA_MAX) {
                hasTransparent = true
                continue
            }
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val key = ((r ushr 3) shl 14) or ((g ushr 3) shl 9) or ((b ushr 3) shl 4) or (a ushr 4)
            pixelBucket[i] = hist.add(key, r, g, b, a)
        }

        val bucketCount = hist.size
        val paletteR: ByteArray
        val paletteG: ByteArray
        val paletteB: ByteArray
        val paletteA: IntArray
        val bucketToPalette = IntArray(bucketCount)
        val paletteCount: Int

        if (bucketCount == 0) {
            paletteCount = 1
            paletteR = byteArrayOf(0)
            paletteG = byteArrayOf(0)
            paletteB = byteArrayOf(0)
            paletteA = intArrayOf(0)
        } else {
            hist.compact()
            val cKeys = hist.compactKeys
            val cCounts = hist.compactCounts
            val cSumR = hist.compactSumR
            val cSumG = hist.compactSumG
            val cSumB = hist.compactSumB
            val cSumA = hist.compactSumA

            val reserved = if (hasTransparent) 1 else 0
            val maxColorSlots = MAX_PALETTE_SIZE - reserved
            val order = IntArray(bucketCount) { it }

            val boxes: List<ColorBox> = if (bucketCount <= maxColorSlots) {
                List(bucketCount) { i ->
                    ColorBox(i, i + 1, cCounts[i].toLong(), 0, 0)
                }
            } else {
                val pq = PriorityQueue<ColorBox>(maxColorSlots)
                pq.add(buildBox(order, 0, bucketCount, cKeys, cCounts))
                while (pq.size < maxColorSlots) {
                    val top = pq.poll() ?: break
                    if (top.end - top.start <= 1 || top.maxSpan <= 0) {
                        pq.add(top)
                        break
                    }
                    sortSliceByChannel(order, top.start, top.end, cKeys, top.splitChannel)
                    val targetHalf = top.totalPixels ushr 1
                    var acc = 0L
                    var split = top.start + 1
                    while (split < top.end - 1) {
                        acc += cCounts[order[split - 1]].toLong()
                        if (acc >= targetHalf) break
                        split++
                    }
                    pq.add(buildBox(order, top.start, split, cKeys, cCounts))
                    pq.add(buildBox(order, split, top.end, cKeys, cCounts))
                }
                pq.toList()
            }

            paletteCount = reserved + boxes.size
            paletteR = ByteArray(paletteCount)
            paletteG = ByteArray(paletteCount)
            paletteB = ByteArray(paletteCount)
            paletteA = IntArray(paletteCount)
            if (hasTransparent) {
                paletteA[0] = 0
            }
            for (bi in boxes.indices) {
                val box = boxes[bi]
                var sR = 0L; var sG = 0L; var sB = 0L; var sA = 0L; var cnt = 0L
                val pIdx = reserved + bi
                for (k in box.start until box.end) {
                    val bIdx = order[k]
                    val c = cCounts[bIdx].toLong()
                    sR += cSumR[bIdx]
                    sG += cSumG[bIdx]
                    sB += cSumB[bIdx]
                    sA += cSumA[bIdx]
                    cnt += c
                    bucketToPalette[bIdx] = pIdx
                }
                val safeCnt = cnt.coerceAtLeast(1L)
                val half = safeCnt ushr 1
                paletteR[pIdx] = ((sR + half) / safeCnt).coerceIn(0L, 255L).toInt().toByte()
                paletteG[pIdx] = ((sG + half) / safeCnt).coerceIn(0L, 255L).toInt().toByte()
                paletteB[pIdx] = ((sB + half) / safeCnt).coerceIn(0L, 255L).toInt().toByte()
                paletteA[pIdx] = ((sA + half) / safeCnt).coerceIn(0L, 255L).toInt()
            }
        }

        // Build raw filtered scanlines (filter byte 0 = None per row).
        val stride = width + 1
        val raw = ByteArray(stride * height)
        var pOff = 0
        var rOff = 0
        for (y in 0 until height) {
            raw[rOff++] = 0
            for (x in 0 until width) {
                val bIdx = pixelBucket[pOff++]
                raw[rOff++] = if (bIdx < 0) 0 else bucketToPalette[bIdx].toByte()
            }
        }

        val compressed = deflate(raw, deflateLevel)
        val out = ByteArrayOutputStream(compressed.size + paletteCount * 4 + 128)
        out.write(PNG_SIGNATURE)

        val ihdr = ByteArrayOutputStream(13)
        DataOutputStream(ihdr).use { dos ->
            dos.writeInt(width)
            dos.writeInt(height)
            dos.writeByte(8) // bit depth
            dos.writeByte(3) // indexed color (PLTE)
            dos.writeByte(0) // compression method
            dos.writeByte(0) // filter method
            dos.writeByte(0) // interlace method
        }
        writeChunk(out, "IHDR", ihdr.toByteArray())

        val plte = ByteArray(paletteCount * 3)
        var lastAlphaIdx = -1
        for (i in 0 until paletteCount) {
            val base = i * 3
            plte[base] = paletteR[i]
            plte[base + 1] = paletteG[i]
            plte[base + 2] = paletteB[i]
            if (paletteA[i] < 255) {
                lastAlphaIdx = i
            }
        }
        writeChunk(out, "PLTE", plte)

        if (lastAlphaIdx >= 0) {
            val trns = ByteArray(lastAlphaIdx + 1)
            for (i in 0..lastAlphaIdx) {
                trns[i] = paletteA[i].coerceIn(0, 255).toByte()
            }
            writeChunk(out, "tRNS", trns)
        }

        writeChunk(out, "IDAT", compressed)
        writeChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    /**
     * Encodes adaptively: uses lossless fallback when compression is disabled,
     * or indexed PNG8 when enabled (falling back if PNG8 fails or unexpectedly inflates).
     */
    fun encodeAdaptivePng(
        argb: IntArray,
        width: Int,
        height: Int,
        compressToPng8: Boolean,
        fallbackRgba: () -> ByteArray,
    ): ByteArray {
        if (!compressToPng8) return fallbackRgba()
        val png8 = runCatching { encodePng8(argb, width, height) }.getOrNull() ?: return fallbackRgba()
        val checkRgbaThreshold = width.toLong() * height.toLong() * 2L / 3L
        if (png8.size.toLong() <= checkRgbaThreshold) {
            return png8
        }
        val rgba = fallbackRgba()
        return if (rgba.size < png8.size) rgba else png8
    }

    private fun deflate(input: ByteArray, level: Int): ByteArray {
        val deflater = Deflater(level.coerceIn(0, 9))
        return try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream((input.size / 3).coerceAtLeast(1024))
            val buf = ByteArray(8192)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun writeChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        val crc = CRC32()
        crc.update(typeBytes)
        crc.update(data)
        writeIntBE(out, data.size)
        out.write(typeBytes)
        out.write(data)
        writeIntBE(out, crc.value.toInt())
    }

    private fun writeIntBE(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 24) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }
}
