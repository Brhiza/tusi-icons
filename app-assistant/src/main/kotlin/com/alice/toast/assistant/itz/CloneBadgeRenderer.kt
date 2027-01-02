package com.alice.toast.assistant.itz

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class CloneBadgeMode(val label: String) {
    OFFICIAL("官方样式"),
    FOLLOW_THEME("跟随主题"),
    HIDDEN("隐藏透明"),
    TOAST_ORANGE("吐司暖橘"),
    FROSTED_WHITE("柔和浅白"),
    CUSTOM("自定义图片"),
}

data class CloneBadgeCanvasSpec(
    val entryPath: String,
    val fileName: String,
    val width: Int,
    val height: Int,
    val badgeX: Int,
    val badgeY: Int,
    val badgeSize: Int,
)

private data class BadgePalette(
    val bgTopRgb: Int,
    val bgBottomRgb: Int,
    val borderArgb: Int,
    val glyphRgb: Int,
    val borderWidth: Double,
)

/**
 * Pure-JDK generator for vivo OriginOS app-clone badge overlay PNGs (`launcher/clone_flag_*.png`).
 * Zero Android dependencies so rendering and bounds checks run directly on the JVM.
 */
object CloneBadgeRenderer {
    val SPECS: List<CloneBadgeCanvasSpec> = listOf(
        CloneBadgeCanvasSpec("launcher/clone_flag_normal.png", "clone_flag_normal.png", 256, 256, 158, 158, 44),
        CloneBadgeCanvasSpec("launcher/clone_flag_normal_1_2_b_s0_1x2.png", "clone_flag_normal_1_2_b_s0_1x2.png", 320, 752, 198, 582, 50),
        CloneBadgeCanvasSpec("launcher/clone_flag_normal_2_1_b_s0_2x1.png", "clone_flag_normal_2_1_b_s0_2x1.png", 752, 320, 577, 205, 50),
        CloneBadgeCanvasSpec("launcher/clone_flag_normal_2_2_b_s0_2x2.png", "clone_flag_normal_2_2_b_s0_2x2.png", 752, 752, 578, 610, 50),
    )

    private const val SUBSAMPLES = 4
    private const val MISSING_CUSTOM_MSG = "请先选择自定义分身角标图片"
    private const val OFFICIAL_BG_ALPHA = 204.0 / 255.0
    private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val builtInCache = ConcurrentHashMap<CloneBadgeMode, Map<String, ByteArray>>()
    private val previewCache = ConcurrentHashMap<Pair<CloneBadgeMode, Int>, ByteArray>()

    private val PALETTES: Map<CloneBadgeMode, BadgePalette> = mapOf(
        CloneBadgeMode.TOAST_ORANGE to BadgePalette(
            bgTopRgb = 0xD96B30,
            bgBottomRgb = 0xB04518,
            borderArgb = 0xF5FFF8F2.toInt(),
            glyphRgb = 0xFFFFFF,
            borderWidth = 3.2,
        ),
        CloneBadgeMode.FROSTED_WHITE to BadgePalette(
            bgTopRgb = 0xFCFBF8,
            bgBottomRgb = 0xECE7DF,
            borderArgb = 0xE6C6C0B7.toInt(),
            glyphRgb = 0x32363F,
            borderWidth = 2.8,
        ),
    )

    fun renderOverlays(
        mode: CloneBadgeMode,
        customOverlays: Map<String, ByteArray> = emptyMap(),
    ): Map<String, ByteArray> {
        return when (mode) {
            CloneBadgeMode.FOLLOW_THEME -> emptyMap()
            CloneBadgeMode.CUSTOM -> validateAndCopyCustom(customOverlays)
            CloneBadgeMode.HIDDEN -> builtInCache.computeIfAbsent(mode) { renderHiddenOverlays() }
            CloneBadgeMode.OFFICIAL,
            CloneBadgeMode.TOAST_ORANGE,
            CloneBadgeMode.FROSTED_WHITE,
            -> builtInCache.computeIfAbsent(mode) { renderStyledOverlays(mode) }
        }
    }

    /**
     * Renders a standalone `size x size` transparent-background PNG preview for built-in styled
     * modes using the same 4x4-supersampled SDF pipeline as [renderOverlays]. Returns `null` for
     * [CloneBadgeMode.FOLLOW_THEME], [CloneBadgeMode.HIDDEN], and [CloneBadgeMode.CUSTOM].
     */
    fun renderBadgePreviewPng(mode: CloneBadgeMode, size: Int = 96): ByteArray? {
        if (mode != CloneBadgeMode.OFFICIAL && mode !in PALETTES) return null
        val clamped = size.coerceIn(16, 256)
        return previewCache.computeIfAbsent(mode to clamped) {
            val patch = renderPatchForMode(mode, clamped)
            val rowBytes = clamped * 4
            val raw = ByteArray(clamped * (1 + rowBytes))
            for (y in 0 until clamped) {
                System.arraycopy(patch, y * rowBytes, raw, y * (1 + rowBytes) + 1, rowBytes)
            }
            encodeRgbaPng(clamped, clamped, raw)
        }
    }

    private fun validateAndCopyCustom(customOverlays: Map<String, ByteArray>): Map<String, ByteArray> {
        val result = LinkedHashMap<String, ByteArray>(SPECS.size)
        for (spec in SPECS) {
            val bytes = customOverlays[spec.entryPath]
            if (bytes == null || !isValidPngHeader(bytes)) {
                throw IllegalArgumentException(MISSING_CUSTOM_MSG)
            }
            result[spec.entryPath] = bytes
        }
        return result
    }

    private fun isValidPngHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 24) return false
        for (i in PNG_SIGNATURE.indices) {
            if (bytes[i] != PNG_SIGNATURE[i]) return false
        }
        return bytes[12] == 'I'.code.toByte() &&
            bytes[13] == 'H'.code.toByte() &&
            bytes[14] == 'D'.code.toByte() &&
            bytes[15] == 'R'.code.toByte()
    }

    private fun renderHiddenOverlays(): Map<String, ByteArray> {
        val result = LinkedHashMap<String, ByteArray>(SPECS.size)
        for (spec in SPECS) {
            val raw = ByteArray(spec.height * (1 + spec.width * 4))
            result[spec.entryPath] = encodeRgbaPng(spec.width, spec.height, raw)
        }
        return result
    }

    private fun renderStyledOverlays(mode: CloneBadgeMode): Map<String, ByteArray> {
        val patchBySize = HashMap<Int, ByteArray>()
        val result = LinkedHashMap<String, ByteArray>(SPECS.size)
        for (spec in SPECS) {
            val patchSize = spec.badgeSize
            val patch = patchBySize.getOrPut(patchSize) { renderPatchForMode(mode, patchSize) }
            val raw = ByteArray(spec.height * (1 + spec.width * 4))
            val stride = 1 + spec.width * 4
            for (py in 0 until patchSize) {
                val dstY = spec.badgeY + py
                if (dstY !in 0 until spec.height) continue
                val dstRowStart = dstY * stride + 1
                val srcRowStart = py * patchSize * 4
                for (px in 0 until patchSize) {
                    val dstX = spec.badgeX + px
                    if (dstX !in 0 until spec.width) continue
                    val srcIdx = srcRowStart + px * 4
                    val dstIdx = dstRowStart + dstX * 4
                    raw[dstIdx] = patch[srcIdx]
                    raw[dstIdx + 1] = patch[srcIdx + 1]
                    raw[dstIdx + 2] = patch[srcIdx + 2]
                    raw[dstIdx + 3] = patch[srcIdx + 3]
                }
            }
            result[spec.entryPath] = encodeRgbaPng(spec.width, spec.height, raw)
        }
        return result
    }

    private fun renderPatchForMode(mode: CloneBadgeMode, size: Int): ByteArray =
        if (mode == CloneBadgeMode.OFFICIAL) {
            renderOfficialBadgePatch(size)
        } else {
            renderBadgePatch(size, PALETTES.getValue(mode))
        }

    /**
     * Renders the official OriginOS 4–7 app-clone badge motif: semi-transparent dark disc
     * `rgba(0,0,0,204)` with horizontally overlapping circles (right semi-transparent white,
     * left solid white on top), using 4x4 supersampled premultiplied alpha compositing.
     */
    private fun renderOfficialBadgePatch(size: Int): ByteArray {
        val out = ByteArray(size * size * 4)
        val cx = size / 2.0
        val cy = size / 2.0
        val outerRadius = size / 2.0 - 0.5
        val rightCx = size * 35.5 / 58.0
        val leftCx = size * 21.5 / 58.0
        val innerCy = size * 29.0 / 58.0
        val innerRadius = size * 11.0 / 58.0
        val invSub = 1.0 / SUBSAMPLES
        val invTotal = 1.0 / (SUBSAMPLES * SUBSAMPLES)

        for (y in 0 until size) {
            for (x in 0 until size) {
                var accR = 0.0
                var accG = 0.0
                var accB = 0.0
                var accA = 0.0
                for (sy in 0 until SUBSAMPLES) {
                    val py = y + (sy + 0.5) * invSub
                    for (sx in 0 until SUBSAMPLES) {
                        val px = x + (sx + 0.5) * invSub
                        if (hypot(px - cx, py - cy) > outerRadius) continue

                        // Premultiplied base dark disc rgba(0, 0, 0, 204).
                        var pr = 0.0
                        var pg = 0.0
                        var pb = 0.0
                        var pa = OFFICIAL_BG_ALPHA

                        // Right semi-transparent white circle (alpha = 0.50, Porter-Duff source-over).
                        if (hypot(px - rightCx, py - innerCy) <= innerRadius) {
                            val ra = 0.50
                            pr = ra + pr * (1.0 - ra)
                            pg = ra + pg * (1.0 - ra)
                            pb = ra + pb * (1.0 - ra)
                            pa = ra + pa * (1.0 - ra)
                        }

                        // Left solid white circle on top (alpha = 1.0).
                        if (hypot(px - leftCx, py - innerCy) <= innerRadius) {
                            pr = 1.0
                            pg = 1.0
                            pb = 1.0
                            pa = 1.0
                        }

                        accR += pr
                        accG += pg
                        accB += pb
                        accA += pa
                    }
                }
                val alpha = (accA * invTotal).coerceIn(0.0, 1.0)
                if (alpha <= 0.0) continue
                val norm = 1.0 / accA
                val outIdx = (y * size + x) * 4
                out[outIdx] = (accR * norm * 255.0).roundToInt().coerceIn(0, 255).toByte()
                out[outIdx + 1] = (accG * norm * 255.0).roundToInt().coerceIn(0, 255).toByte()
                out[outIdx + 2] = (accB * norm * 255.0).roundToInt().coerceIn(0, 255).toByte()
                out[outIdx + 3] = (alpha * 255.0).roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return out
    }

    private fun renderBadgePatch(size: Int, palette: BadgePalette): ByteArray {
        val out = ByteArray(size * size * 4)
        val cx = size / 2.0
        val cy = size / 2.0
        val outerRadius = size / 2.0 - 1.0
        val innerRadius = outerRadius - palette.borderWidth
        val invSub = 1.0 / SUBSAMPLES
        val invTotal = 1.0 / (SUBSAMPLES * SUBSAMPLES)

        val bgTopR = ((palette.bgTopRgb ushr 16) and 0xFF) / 255.0
        val bgTopG = ((palette.bgTopRgb ushr 8) and 0xFF) / 255.0
        val bgTopB = (palette.bgTopRgb and 0xFF) / 255.0
        val bgBotR = ((palette.bgBottomRgb ushr 16) and 0xFF) / 255.0
        val bgBotG = ((palette.bgBottomRgb ushr 8) and 0xFF) / 255.0
        val bgBotB = (palette.bgBottomRgb and 0xFF) / 255.0

        val bdrA = ((palette.borderArgb ushr 24) and 0xFF) / 255.0
        val bdrR = ((palette.borderArgb ushr 16) and 0xFF) / 255.0
        val bdrG = ((palette.borderArgb ushr 8) and 0xFF) / 255.0
        val bdrB = (palette.borderArgb and 0xFF) / 255.0

        val glR = ((palette.glyphRgb ushr 16) and 0xFF) / 255.0
        val glG = ((palette.glyphRgb ushr 8) and 0xFF) / 255.0
        val glB = (palette.glyphRgb and 0xFF) / 255.0

        // Double-stacked rounded squares scaled cleanly for a 58x58 clone badge.
        val scale = size / 58.0
        val backCx = 24.5 * scale
        val backCy = 24.5 * scale
        val backHalf = 8.8 * scale
        val backCorner = 3.2 * scale

        val frontCx = 32.5 * scale
        val frontCy = 32.5 * scale
        val frontHalf = 9.0 * scale
        val frontCorner = 3.2 * scale
        val knockoutPad = 1.9 * scale

        for (y in 0 until size) {
            for (x in 0 until size) {
                var accR = 0.0
                var accG = 0.0
                var accB = 0.0
                var accA = 0.0

                for (sy in 0 until SUBSAMPLES) {
                    val py = y + (sy + 0.5) * invSub
                    val t = ((py - (cy - outerRadius)) / (2.0 * outerRadius)).coerceIn(0.0, 1.0)
                    val bgR = bgTopR + (bgBotR - bgTopR) * t
                    val bgG = bgTopG + (bgBotG - bgTopG) * t
                    val bgB = bgTopB + (bgBotB - bgTopB) * t

                    for (sx in 0 until SUBSAMPLES) {
                        val px = x + (sx + 0.5) * invSub
                        val distCircle = hypot(px - cx, py - cy)
                        if (distCircle > outerRadius) continue

                        // Base circle gradient (opaque inside outerRadius).
                        var sr = bgR
                        var sg = bgG
                        var sb = bgB
                        val sa = 1.0

                        // Crisp ring border.
                        if (distCircle >= innerRadius) {
                            sr = bdrR * bdrA + sr * (1.0 - bdrA)
                            sg = bdrG * bdrA + sg * (1.0 - bdrA)
                            sb = bdrB * bdrA + sb * (1.0 - bdrA)
                        } else {
                            // Back rounded square (slightly translucent for depth).
                            val dBack = roundedBoxSdf(px - backCx, py - backCy, backHalf, backHalf, backCorner)
                            if (dBack <= 0.0) {
                                val backA = 0.62
                                sr = glR * backA + sr * (1.0 - backA)
                                sg = glG * backA + sg * (1.0 - backA)
                                sb = glB * backA + sb * (1.0 - backA)
                            }
                            // Subtle background knockout gap separating front and back squares.
                            val dKnock = roundedBoxSdf(
                                px - frontCx,
                                py - frontCy,
                                frontHalf + knockoutPad,
                                frontHalf + knockoutPad,
                                frontCorner + knockoutPad * 0.7,
                            )
                            if (dKnock <= 0.0) {
                                sr = bgR
                                sg = bgG
                                sb = bgB
                            }
                            // Front solid rounded square.
                            val dFront = roundedBoxSdf(px - frontCx, py - frontCy, frontHalf, frontHalf, frontCorner)
                            if (dFront <= 0.0) {
                                sr = glR
                                sg = glG
                                sb = glB
                            }
                        }

                        accR += sr * sa
                        accG += sg * sa
                        accB += sb * sa
                        accA += sa
                    }
                }

                val outIdx = (y * size + x) * 4
                val alpha = (accA * invTotal).coerceIn(0.0, 1.0)
                if (alpha <= 0.0) continue
                val norm = 1.0 / accA
                out[outIdx] = (accR * norm * 255.0).roundToInt().coerceIn(0, 255).toByte()
                out[outIdx + 1] = (accG * norm * 255.0).roundToInt().coerceIn(0, 255).toByte()
                out[outIdx + 2] = (accB * norm * 255.0).roundToInt().coerceIn(0, 255).toByte()
                out[outIdx + 3] = (alpha * 255.0).roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return out
    }

    private fun roundedBoxSdf(px: Double, py: Double, halfW: Double, halfH: Double, radius: Double): Double {
        val qx = kotlin.math.abs(px) - (halfW - radius)
        val qy = kotlin.math.abs(py) - (halfH - radius)
        return hypot(max(qx, 0.0), max(qy, 0.0)) + min(max(qx, qy), 0.0) - radius
    }

    private fun encodeRgbaPng(width: Int, height: Int, rawScanlines: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_SPEED)
        deflater.setInput(rawScanlines)
        deflater.finish()
        val idatStream = ByteArrayOutputStream()
        val temp = ByteArray(4096)
        while (!deflater.finished()) {
            val count = deflater.deflate(temp)
            if (count > 0) idatStream.write(temp, 0, count)
        }
        deflater.end()

        val ihdr = ByteBuffer.allocate(13).apply {
            putInt(width)
            putInt(height)
            put(8) // bit depth
            put(6) // RGBA
            put(0) // compression
            put(0) // filter
            put(0) // interlace
        }.array()

        val png = ByteArrayOutputStream()
        png.write(PNG_SIGNATURE)
        writePngChunk(png, "IHDR", ihdr)
        writePngChunk(png, "IDAT", idatStream.toByteArray())
        writePngChunk(png, "IEND", ByteArray(0))
        return png.toByteArray()
    }

    private fun writePngChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        val crc = CRC32()
        crc.update(typeBytes)
        crc.update(data)
        out.write(ByteBuffer.allocate(4).putInt(data.size).array())
        out.write(typeBytes)
        out.write(data)
        out.write(ByteBuffer.allocate(4).putInt(crc.value.toInt()).array())
    }
}
