package com.alice.toast

import android.graphics.Bitmap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure-pixel Track 2 foreground stylizers aligned strictly with the empirically
 * audited adapted icons of all 31 Tusi icon packs (`toast-worktrees/<style>`).
 *
 * All transforms operate on flat ARGB [IntArray] buffers for direct pure-JVM testing.
 */
object MaskStyleEffects {
    private val BAYER_2X2 = floatArrayOf(0f / 4f, 2f / 4f, 3f / 4f, 1f / 4f)
    private val BAYER_4X4 = floatArrayOf(
        0f / 16f, 8f / 16f, 2f / 16f, 10f / 16f,
        12f / 16f, 4f / 16f, 14f / 16f, 6f / 16f,
        3f / 16f, 11f / 16f, 1f / 16f, 9f / 16f,
        15f / 16f, 7f / 16f, 13f / 16f, 5f / 16f,
    )
    private val ORIGAMI_STEPS = floatArrayOf(0.11f, 0.04f, -0.06f, -0.12f, -0.04f, 0.07f)

    @JvmStatic
    fun preservesOwnPalette(style: String?): Boolean = when (style?.lowercase()) {
        "blackgold", "braun", "clear", "line", "mac84" -> true
        else -> false
    }

    /** True for packs whose real adapted icons float plateless directly on the wallpaper. */
    @JvmStatic
    fun isPlatelessLocal(style: String?): Boolean = when (style?.lowercase()) {
        "clear", "line", "glass" -> true
        else -> false
    }

    @JvmStatic
    fun stylizeForeground(src: Bitmap, style: String): Bitmap? {
        val w = src.width
        val h = src.height
        if (w <= 0 || h <= 0) return null
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        if (!applyStylePixels(px, w, h, style.lowercase())) return null
        val dst = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        dst.setPixels(px, 0, w, 0, 0, w, h)
        return dst
    }

    @JvmStatic
    fun applyStylePixels(pixels: IntArray, w: Int, h: Int, style: String): Boolean {
        if (w <= 0 || h <= 0 || pixels.size < w * h) return false
        when (style.lowercase()) {
            "blackgold" -> applyBlackGold(pixels, w, h)
            "braun" -> applyBraun(pixels, w, h)
            "clear" -> applyClear(pixels, w, h)
            "line" -> applyLine(pixels, w, h)
            "glass" -> applyGlassEnamel(pixels, w, h)
            "ios6" -> applyIos6(pixels, w, h)
            "liuli" -> applyLiuli(pixels, w, h)
            "spatial" -> applySpatial(pixels, w, h)
            "fangwu" -> applyMicroCraft(pixels, w, h, sat = 1.04f, grainAmt = 2.0f, emboss = 10f, warm = 2f)
            "minimal" -> applyMinimal(pixels, w, h)
            "nook" -> applyNook(pixels, w, h)
            "kcute" -> applyKcute(pixels, w, h)
            "stainedglass" -> applyStainedGlass(pixels, w, h)
            "push" -> applyFlatContour(pixels, w, h, sat = 1.0f, levels = 7, edgeThr = 0.16f, edgeStr = 0.72f, inkR = 20, inkG = 19, inkB = 18, whiteLift = 6f)
            "doodle" -> applyFlatContour(pixels, w, h, sat = 1.08f, levels = 8, edgeThr = 0.17f, edgeStr = 0.62f, inkR = 36, inkG = 31, inkB = 28, whiteLift = 0f)
            "sketch" -> applySketch(pixels, w, h)
            "irasutoya" -> applyIrasutoya(pixels, w, h)
            "sticker" -> applySticker(pixels, w, h)
            "plush" -> applyPlush(pixels, w, h)
            "crossstitch" -> applyCrossStitch(pixels, w, h, 28)
            "perler" -> applyPerler(pixels, w, h, 28)
            "dotmatrix" -> applyDotMatrix(pixels, w, h, 30, 6)
            "win95" -> applyWin95(pixels, w, h, 36)
            "mac84" -> applyMac84(pixels, w, h, 40)
            "voxel" -> applyVoxel(pixels, w, h, 26, 8, crystal = false)
            "clearvoxel" -> applyVoxel(pixels, w, h, 28, 8, crystal = true)
            "origami" -> applyOrigami(pixels, w, h)
            "layer" -> applyLayer(pixels, w, h)
            "sugar" -> applySugar(pixels, w, h)
            "toast" -> applyMicroCraft(pixels, w, h, sat = 0.94f, grainAmt = 2.6f, emboss = 9f, warm = 3f)
            "light" -> applyMicroCraft(pixels, w, h, sat = 0.94f, grainAmt = 2.2f, emboss = 11f, warm = 0f)
            else -> return false
        }
        return true
    }

    // -----------------------------------------------------------------------
    // Core primitives
    // -----------------------------------------------------------------------

    private fun clamp01(v: Float): Float = if (v < 0f) 0f else if (v > 1f) 1f else v
    private fun clampByte(v: Float): Int = v.roundToInt().coerceIn(0, 255)
    private fun luma(r: Float, g: Float, b: Float): Float = 0.299f * r + 0.587f * g + 0.114f * b
    private fun packArgb(a: Int, r: Int, g: Int, b: Int): Int =
        (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    private fun pseudoGrain(x: Int, y: Int): Float {
        var n = x * 374761393 + y * 668265263
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return ((n and 0xFF) / 127.5f) - 1f
    }

    private fun computeLum(pixels: IntArray, n: Int): FloatArray {
        val lum = FloatArray(n)
        for (i in 0 until n) {
            val c = pixels[i]
            lum[i] = luma(((c ushr 16) and 0xFF).toFloat(), ((c ushr 8) and 0xFF).toFloat(), (c and 0xFF).toFloat()) / 255f
        }
        return lum
    }

    private fun sobelMag(lum: FloatArray, w: Int, h: Int, x: Int, y: Int): Float {
        val xm = max(0, x - 1); val xp = min(w - 1, x + 1)
        val ym = max(0, y - 1); val yp = min(h - 1, y + 1)
        val gx = -lum[ym * w + xm] + lum[ym * w + xp] - 2f * lum[y * w + xm] + 2f * lum[y * w + xp] - lum[yp * w + xm] + lum[yp * w + xp]
        val gy = -lum[ym * w + xm] - 2f * lum[ym * w + x] - lum[ym * w + xp] + lum[yp * w + xm] + 2f * lum[yp * w + x] + lum[yp * w + xp]
        return sqrt((gx * gx + gy * gy).toDouble()).toFloat()
    }

    private fun quantize(v: Float, levels: Int): Float {
        val step = 255f / (levels - 1)
        return (v / step).roundToInt() * step
    }

    private data class BorderInfo(val solid: Boolean, val avgR: Float, val avgG: Float, val avgB: Float, val avgLum: Float, val avgSat: Float)

    private fun sampleInnerBorder(pixels: IntArray, w: Int, h: Int, insetFrac: Float = 0.12f): BorderInfo {
        val bx = max(1, (w * insetFrac).toInt())
        val by = max(1, (h * insetFrac).toInt())
        val bandX = max(2, w / 16)
        val bandY = max(2, h / 16)
        val ys = min(by, h / 2); val ye = max(ys + 1, h - ys)
        val xs = min(bx, w / 2); val xe = max(xs + 1, w - xs)
        var total = 0; var opaque = 0
        var sr = 0.0; var sg = 0.0; var sb = 0.0; var sl = 0.0; var ss = 0.0
        for (y in ys until ye) {
            val yEdge = y < ys + bandY || y >= ye - bandY
            val row = y * w
            for (x in xs until xe) {
                if (!yEdge && x >= xs + bandX && x < xe - bandX) continue
                total++
                val c = pixels[row + x]
                if (((c ushr 24) and 0xFF) >= 180) {
                    opaque++
                    val r = (c ushr 16) and 0xFF; val g = (c ushr 8) and 0xFF; val b = c and 0xFF
                    val hi = max(r, max(g, b)); val lo = min(r, min(g, b))
                    sr += r; sg += g; sb += b
                    sl += (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
                    ss += if (hi == 0) 0.0 else (hi - lo) / hi.toDouble()
                }
            }
        }
        val solid = total > 0 && opaque > total * 0.65 && opaque > 0
        if (opaque == 0) return BorderInfo(false, 0f, 0f, 0f, 0f, 0f)
        return BorderInfo(solid, (sr / opaque).toFloat(), (sg / opaque).toFloat(), (sb / opaque).toFloat(), (sl / opaque).toFloat(), (ss / opaque).toFloat())
    }

    private fun colorDist(r: Float, g: Float, b: Float, br: Float, bg: Float, bb: Float): Float {
        val dr = r - br; val dg = g - bg; val db = b - bb
        return sqrt((dr * dr + dg * dg + db * db).toDouble()).toFloat() / 441.67f
    }

    private fun boxDownsample(pixels: IntArray, w: Int, h: Int, grid: Int): IntArray {
        val out = IntArray(grid * grid)
        for (gy in 0 until grid) {
            val y0 = (gy * h) / grid; val y1 = max(y0 + 1, min(h, ((gy + 1) * h) / grid))
            for (gx in 0 until grid) {
                val x0 = (gx * w) / grid; val x1 = max(x0 + 1, min(w, ((gx + 1) * w) / grid))
                var sa = 0; var sr = 0; var sg = 0; var sb = 0; var aw = 0; var cnt = 0
                for (y in y0 until y1) {
                    val row = y * w
                    for (x in x0 until x1) {
                        val c = pixels[row + x]; val a = (c ushr 24) and 0xFF
                        sa += a; sr += ((c ushr 16) and 0xFF) * a; sg += ((c ushr 8) and 0xFF) * a; sb += (c and 0xFF) * a
                        aw += a; cnt++
                    }
                }
                val avgA = if (cnt > 0) sa / cnt else 0
                out[gy * grid + gx] = if (aw == 0 || avgA == 0) 0 else packArgb(avgA, sr / aw, sg / aw, sb / aw)
            }
        }
        return out
    }

    private fun posterizeCells(cells: IntArray, levels: Int, satBoost: Float = 1f) {
        for (i in cells.indices) {
            val c = cells[i]
            if (((c ushr 24) and 0xFF) < 64) { cells[i] = 0; continue }
            var r = ((c ushr 16) and 0xFF).toFloat()
            var g = ((c ushr 8) and 0xFF).toFloat()
            var b = (c and 0xFF).toFloat()
            if (satBoost != 1f) {
                val l = luma(r, g, b)
                r = l + (r - l) * satBoost; g = l + (g - l) * satBoost; b = l + (b - l) * satBoost
            }
            cells[i] = packArgb(255, clampByte(quantize(r, levels)), clampByte(quantize(g, levels)), clampByte(quantize(b, levels)))
        }
    }

    // -----------------------------------------------------------------------
    // 1. Fixed-plate & Plateless Palette-Mapped Families
    // -----------------------------------------------------------------------

    private fun applyBlackGold(pixels: IntArray, w: Int, h: Int) {
        val border = sampleInnerBorder(pixels, w, h, 0.12f)
        val lum = computeLum(pixels, w * h)
        for (y in 0 until h) {
            val ny = y.toFloat() / max(1, h - 1)
            val row = y * w
            for (x in 0 until w) {
                val i = row + x
                val c = pixels[i]
                val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val r = ((c ushr 16) and 0xFF).toFloat()
                val g = ((c ushr 8) and 0xFF).toFloat()
                val b = (c and 0xFF).toFloat()
                val outA: Int
                val t: Float
                if (border.solid) {
                    // Strip ANY uniform solid background color (red/yellow/blue/white) so obsidian plate shows through.
                    val dist = colorDist(r, g, b, border.avgR, border.avgG, border.avgB)
                    val edge = clamp01((sobelMag(lum, w, h, x, y) - 0.16f) / 0.28f)
                    val fg = max(clamp01((dist - 0.16f) / 0.22f), edge * 0.72f)
                    outA = (a * fg).roundToInt()
                    if (outA < 8) { pixels[i] = 0; continue }
                    // CNC brushed champagne gold relief with top-left bevel lit highlight.
                    t = clamp01(0.68f + (0.45f - ny) * 0.28f + fg * 0.16f)
                } else {
                    outA = a
                    t = clamp01(lum[i] * 0.85f + 0.22f + (0.45f - ny) * 0.16f)
                }
                val nr: Float; val ng: Float; val nb: Float
                if (t < 0.55f) {
                    val u = t / 0.55f
                    nr = 110f + (214f - 110f) * u; ng = 83f + (180f - 83f) * u; nb = 34f + (108f - 34f) * u
                } else {
                    val u = (t - 0.55f) / 0.45f
                    nr = 214f + (245f - 214f) * u; ng = 180f + (223f - 180f) * u; nb = 108f + (158f - 108f) * u
                }
                pixels[i] = packArgb(outA, clampByte(nr), clampByte(ng), clampByte(nb))
            }
        }
    }

    private fun applyBraun(pixels: IntArray, w: Int, h: Int) {
        val border = sampleInnerBorder(pixels, w, h, 0.12f)
        val lum = computeLum(pixels, w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val i = row + x
                val c = pixels[i]
                val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val r = ((c ushr 16) and 0xFF).toFloat()
                val g = ((c ushr 8) and 0xFF).toFloat()
                val b = (c and 0xFF).toFloat()
                val outA: Int
                if (border.solid) {
                    // Strip colored solid brand background so the warm-gray ABS housing shows through.
                    val dist = colorDist(r, g, b, border.avgR, border.avgG, border.avgB)
                    val edge = clamp01((sobelMag(lum, w, h, x, y) - 0.16f) / 0.28f)
                    val fg = max(clamp01((dist - 0.16f) / 0.22f), edge * 0.72f)
                    outA = (a * fg).roundToInt()
                    if (outA < 8) { pixels[i] = 0; continue }
                    // Strictly matte charcoal #2C2E30 glyph (zero rainbow brand colors!).
                    val deboss = pseudoGrain(x, y) * 2.5f
                    pixels[i] = packArgb(outA, clampByte(44f + deboss), clampByte(46f + deboss), clampByte(48f + deboss))
                } else {
                    val l = lum[i]
                    val tone = 44f + l * 46f
                    pixels[i] = packArgb(a, clampByte(tone), clampByte(tone + 2f), clampByte(tone + 4f))
                }
            }
        }
    }

    private fun applyClear(pixels: IntArray, w: Int, h: Int) {
        val border = sampleInnerBorder(pixels, w, h, 0.12f)
        val lum = computeLum(pixels, w * h)
        if (!border.solid) {
            // Plateless pure white #FFFFFF with two-tier Cupertino glass alpha.
            for (i in 0 until w * h) {
                val a = (pixels[i] ushr 24) and 0xFF
                if (a == 0) continue
                val tier = if (lum[i] > 0.58f) 1.0f else 0.70f
                val outA = (a * tier).roundToInt().coerceIn(0, 255)
                pixels[i] = (outA shl 24) or 0x00FFFFFF
            }
            return
        }
        val hw = w * 0.5f; val hh = h * 0.5f
        for (y in 0 until h) {
            val row = y * w
            val ny = abs((y + 0.5f - hh) / max(1f, hh))
            for (x in 0 until w) {
                val i = row + x
                val c = pixels[i]
                val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                // Skip outer rounded-square container corners of solid app cards so no floating brackets appear.
                val nx = abs((x + 0.5f - hw) / max(1f, hw))
                if (max(nx, ny) > 0.78f && hypot(nx.toDouble(), ny.toDouble()) > 0.96) {
                    pixels[i] = 0; continue
                }
                val dist = colorDist(((c ushr 16) and 0xFF).toFloat(), ((c ushr 8) and 0xFF).toFloat(), (c and 0xFF).toFloat(), border.avgR, border.avgG, border.avgB)
                val fg = clamp01((dist - 0.15f) / 0.22f)
                val edge = clamp01((sobelMag(lum, w, h, x, y) - 0.16f) / 0.26f)
                val wVal = max(fg, edge * 0.80f)
                if (wVal < 0.05f) { pixels[i] = 0; continue }
                val tier = if (wVal > 0.65f) 1.0f else 0.72f
                val outA = (a * min(1f, wVal * 1.2f) * tier).roundToInt().coerceIn(0, 255)
                pixels[i] = if (outA > 0) (outA shl 24) or 0x00FFFFFF else 0
            }
        }
    }

    private fun applyLine(pixels: IntArray, w: Int, h: Int) {
        val border = sampleInnerBorder(pixels, w, h, 0.12f)
        val lum = computeLum(pixels, w * h)
        val rawEdge = FloatArray(w * h)
        val hw = w * 0.5f; val hh = h * 0.5f
        for (y in 0 until h) {
            val row = y * w
            val ny = abs((y + 0.5f - hh) / max(1f, hh))
            for (x in 0 until w) {
                val i = row + x
                val c = pixels[i]
                val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val nx = abs((x + 0.5f - hw) / max(1f, hw))
                if (border.solid && max(nx, ny) > 0.78f && hypot(nx.toDouble(), ny.toDouble()) > 0.96) continue
                val xm = max(0, x - 1); val xp = min(w - 1, x + 1)
                val ym = max(0, y - 1); val yp = min(h - 1, y + 1)
                val cl = pixels[y * w + xm]; val cr = pixels[y * w + xp]
                val cu = pixels[ym * w + x]; val cd = pixels[yp * w + x]
                val cMag = max(
                    colorDist(((cl ushr 16) and 0xFF).toFloat(), ((cl ushr 8) and 0xFF).toFloat(), (cl and 0xFF).toFloat(),
                        ((cr ushr 16) and 0xFF).toFloat(), ((cr ushr 8) and 0xFF).toFloat(), (cr and 0xFF).toFloat()),
                    colorDist(((cu ushr 16) and 0xFF).toFloat(), ((cu ushr 8) and 0xFF).toFloat(), (cu and 0xFF).toFloat(),
                        ((cd ushr 16) and 0xFF).toFloat(), ((cd ushr 8) and 0xFF).toFloat(), (cd and 0xFF).toFloat()),
                )
                val lMag = sobelMag(lum, w, h, x, y) * 0.55f
                val aEdge = if (!border.solid && (((cl ushr 24) and 0xFF) < 80 || ((cr ushr 24) and 0xFF) < 80 ||
                    ((cu ushr 24) and 0xFF) < 80 || ((cd ushr 24) and 0xFF) < 80)) 1f else 0f
                val e = max(max(cMag, lMag), aEdge * 0.85f)
                rawEdge[i] = clamp01((e - 0.14f) / 0.22f)
            }
        }
        // Dilate slightly (1px radius for crisp Chinese legibility) into uniform pure-white hollow monoline.
        val rad = if (min(w, h) >= 180) 2 else 1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var m = 0f
                for (dy in -rad..rad) {
                    val yy = y + dy
                    if (yy < 0 || yy >= h) continue
                    for (dx in -rad..rad) {
                        if (dx * dx + dy * dy > rad * rad + 1) continue
                        val xx = x + dx
                        if (xx < 0 || xx >= w) continue
                        val v = rawEdge[yy * w + xx]
                        if (v > m) m = v
                    }
                }
                val outA = (m * 255f).roundToInt().coerceIn(0, 255)
                pixels[row + x] = if (outA > 12) (outA shl 24) or 0x00FFFFFF else 0
            }
        }
    }

    private fun applyGlassEnamel(pixels: IntArray, w: Int, h: Int) {
        // Real `glass` icons are BRIGHT, vibrant 2D enamel foregrounds — NOT dark smoked obsidian!
        val border = sampleInnerBorder(pixels, w, h, 0.12f)
        val stripWhiteCard = border.solid && border.avgLum > 0.86f && border.avgSat < 0.14f
        val hw = w * 0.5f; val hh = h * 0.5f
        for (y in 0 until h) {
            val ny = y.toFloat() / max(1, h - 1)
            val dy = abs((y + 0.5f - hh) / max(1f, hh))
            val sheen = (0.48f - ny) * 14f
            val row = y * w
            for (x in 0 until w) {
                val i = row + x
                val c = pixels[i]
                val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val r = ((c ushr 16) and 0xFF).toFloat()
                val g = ((c ushr 8) and 0xFF).toFloat()
                val b = (c and 0xFF).toFloat()
                var outA = a
                if (stripWhiteCard) {
                    val dist = colorDist(r, g, b, border.avgR, border.avgG, border.avgB)
                    if (dist < 0.10f) { pixels[i] = 0; continue }
                    outA = (a * clamp01((dist - 0.10f) / 0.14f)).roundToInt()
                } else if (border.solid) {
                    val dx = abs((x + 0.5f - hw) / max(1f, hw))
                    val se = (dx / 0.94f).pow(4.2f) + (dy / 0.94f).pow(4.2f)
                    if (se > 1.0f) { pixels[i] = 0; continue }
                }
                val l = luma(r, g, b)
                pixels[i] = packArgb(
                    outA,
                    clampByte((l + (r - l) * 1.12f) + sheen),
                    clampByte((l + (g - l) * 1.12f) + sheen),
                    clampByte((l + (b - l) * 1.12f) + sheen + 2f),
                )
            }
        }
    }

    // -----------------------------------------------------------------------
    // 2. Clean Full-Bleed & Gloss/Porcelain Families
    // -----------------------------------------------------------------------

    private fun applyIos6(pixels: IntArray, w: Int, h: Int) {
        for (y in 0 until h) {
            val ny = y.toFloat() / max(1, h - 1)
            val depth = (0.45f - ny) * 16f
            val row = y * w
            for (x in 0 until w) {
                val i = row + x; val c = pixels[i]; val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val r = ((c ushr 16) and 0xFF).toFloat(); val g = ((c ushr 8) and 0xFF).toFloat(); val b = (c and 0xFF).toFloat()
                val l = luma(r, g, b)
                pixels[i] = packArgb(
                    a,
                    clampByte(((l + (r - l) * 1.08f) - 128f) * 1.07f + 128f + depth),
                    clampByte(((l + (g - l) * 1.08f) - 128f) * 1.07f + 128f + depth),
                    clampByte(((l + (b - l) * 1.08f) - 128f) * 1.07f + 128f + depth),
                )
            }
        }
    }

    private fun applyLiuli(pixels: IntArray, w: Int, h: Int) {
        val lum = computeLum(pixels, w * h)
        for (y in 0 until h) {
            val ny = y.toFloat() / max(1, h - 1)
            val lift = (0.5f - ny) * 12f
            val row = y * w
            for (x in 0 until w) {
                val i = row + x; val c = pixels[i]; val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val edge = clamp01((sobelMag(lum, w, h, x, y) - 0.16f) / 0.28f) * 24f
                val r = ((c ushr 16) and 0xFF).toFloat(); val g = ((c ushr 8) and 0xFF).toFloat(); val b = (c and 0xFF).toFloat()
                val l = luma(r, g, b)
                pixels[i] = packArgb(
                    a,
                    clampByte((l + (r - l) * 1.08f) + lift + edge * 0.85f),
                    clampByte((l + (g - l) * 1.08f) + lift + edge * 0.92f),
                    clampByte((l + (b - l) * 1.08f) + lift + edge),
                )
            }
        }
    }

    private fun applySpatial(pixels: IntArray, w: Int, h: Int) {
        for (y in 0 until h) {
            val dy = (y.toFloat() / max(1, h - 1)) * 2f - 1f
            val row = y * w
            for (x in 0 until w) {
                val i = row + x; val c = pixels[i]; val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val dx = (x.toFloat() / max(1, w - 1)) * 2f - 1f
                val rad = sqrt((dx * dx + dy * dy).toDouble()).toFloat()
                val dome = clamp01(1f - rad * 0.72f) * 16f - clamp01(rad - 0.68f) * 20f
                pixels[i] = packArgb(a, clampByte(((c ushr 16) and 0xFF) + dome), clampByte(((c ushr 8) and 0xFF) + dome), clampByte((c and 0xFF) + dome + 2f))
            }
        }
    }

    private fun applyMinimal(pixels: IntArray, w: Int, h: Int) {
        for (y in 0 until h) {
            val ny = y.toFloat() / max(1, h - 1)
            val grad = (0.5f - ny) * 10f // subtle ±4% vertical micro-gradient, zero texture/gloss
            val row = y * w
            for (x in 0 until w) {
                val i = row + x; val c = pixels[i]; val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                pixels[i] = packArgb(a, clampByte(((c ushr 16) and 0xFF) + grad), clampByte(((c ushr 8) and 0xFF) + grad), clampByte((c and 0xFF) + grad))
            }
        }
    }

    private fun applyNook(pixels: IntArray, w: Int, h: Int) {
        // Pure flat 2D cheerful spring pastel — zero outline, zero gradient, zero shadow.
        // ONLY dark pixels map toward warm espresso cocoa (#463932); bright reds/yellows stay sunny!
        for (i in 0 until w * h) {
            val c = pixels[i]; val a = (c ushr 24) and 0xFF
            if (a == 0) continue
            var r = ((c ushr 16) and 0xFF).toFloat()
            var g = ((c ushr 8) and 0xFF).toFloat()
            var b = (c and 0xFF).toFloat()
            val l = luma(r, g, b)
            val lNorm = l / 255f
            r = quantize((l + (r - l) * 0.84f) * 0.90f + 24f, 8)
            g = quantize((l + (g - l) * 0.84f) * 0.90f + 22f, 8)
            b = quantize((l + (b - l) * 0.84f) * 0.90f + 18f, 8)
            val darkW = clamp01((0.36f - lNorm) / 0.36f)
            if (darkW > 0f) {
                r = r * (1f - darkW) + 70f * darkW
                g = g * (1f - darkW) + 57f * darkW
                b = b * (1f - darkW) + 50f * darkW
            }
            pixels[i] = packArgb(a, clampByte(r), clampByte(g), clampByte(b))
        }
    }

    private fun applyKcute(pixels: IntArray, w: Int, h: Int) {
        val lum = computeLum(pixels, w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val i = row + x; val c = pixels[i]; val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val r = ((c ushr 16) and 0xFF).toFloat(); val g = ((c ushr 8) and 0xFF).toFloat(); val b = (c and 0xFF).toFloat()
                val l = luma(r, g, b)
                val paper = pseudoGrain(x / 2, y / 2) * 3.0f
                var mr = (l + (r - l) * 0.74f) * 0.86f + 255f * 0.14f + paper
                var mg = (l + (g - l) * 0.74f) * 0.86f + 247f * 0.14f + paper
                var mb = (l + (b - l) * 0.74f) * 0.86f + 236f * 0.14f + paper
                // Subtle warm cocoa #6B4E3D inner contour on strong edges only
                val k = clamp01((sobelMag(lum, w, h, x, y) - 0.22f) / 0.30f) * 0.28f
                mr = mr * (1f - k) + 107f * k
                mg = mg * (1f - k) + 78f * k
                mb = mb * (1f - k) + 61f * k
                pixels[i] = packArgb(a, clampByte(mr), clampByte(mg), clampByte(mb))
            }
        }
    }

    // -----------------------------------------------------------------------
    // 3. Craft / Illustration / Paper / Felt Families
    // -----------------------------------------------------------------------

    private fun applyFlatContour(
        pixels: IntArray, w: Int, h: Int,
        sat: Float, levels: Int, edgeThr: Float, edgeStr: Float,
        inkR: Int, inkG: Int, inkB: Int, whiteLift: Float,
    ) {
        val lum = computeLum(pixels, w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val i = row + x; val c = pixels[i]; val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val r = ((c ushr 16) and 0xFF).toFloat(); val g = ((c ushr 8) and 0xFF).toFloat(); val b = (c and 0xFF).toFloat()
                val l = luma(r, g, b)
                val fr = quantize((l + (r - l) * sat) * 0.94f + whiteLift, levels)
                val fg = quantize((l + (g - l) * sat) * 0.94f + whiteLift * 0.85f, levels)
                val fb = quantize((l + (b - l) * sat) * 0.94f + whiteLift * 0.5f, levels)
                val k = clamp01((sobelMag(lum, w, h, x, y) - edgeThr) / 0.26f) * edgeStr
                pixels[i] = packArgb(a, clampByte(fr * (1f - k) + inkR * k), clampByte(fg * (1f - k) + inkG * k), clampByte(fb * (1f - k) + inkB * k))
            }
        }
    }

    private fun applySketch(pixels: IntArray, w: Int, h: Int) {
        val lum = computeLum(pixels, w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val i = row + x; val c = pixels[i]; val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val r = ((c ushr 16) and 0xFF).toFloat(); val g = ((c ushr 8) and 0xFF).toFloat(); val b = (c and 0xFF).toFloat()
                val l = luma(r, g, b)
                val hatch = if (lum[i] < 0.52f && ((x + y) % 6) == 0) -14f else 0f
                val paper = pseudoGrain(x, y) * 4.5f + hatch
                val sr = (l + (r - l) * 1.04f) * 0.95f + 12f + paper
                val sg = (l + (g - l) * 1.04f) * 0.95f + 10f + paper
                val sb = (l + (b - l) * 1.04f) * 0.95f + 8f + paper
                val k = clamp01((sobelMag(lum, w, h, x, y) - 0.16f) / 0.30f) * 0.58f
                pixels[i] = packArgb(a, clampByte(sr * (1f - k) + 46f * k), clampByte(sg * (1f - k) + 41f * k), clampByte(sb * (1f - k) + 37f * k))
            }
        }
    }

    private fun applyIrasutoya(pixels: IntArray, w: Int, h: Int) {
        // Strictly 100% LINELESS dry watercolor / colored-pencil pastel (ZERO dark outlines!).
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val i = row + x; val c = pixels[i]; val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val r = ((c ushr 16) and 0xFF).toFloat(); val g = ((c ushr 8) and 0xFF).toFloat(); val b = (c and 0xFF).toFloat()
                val l = luma(r, g, b)
                val paper = pseudoGrain(x / 2, y / 2) * 3.8f + pseudoGrain(x, y) * 2.0f
                val nr = (l + (r - l) * 0.82f) * 0.84f + 44f + paper
                val ng = (l + (g - l) * 0.82f) * 0.84f + 40f + paper
                val nb = (l + (b - l) * 0.82f) * 0.84f + 35f + paper
                pixels[i] = packArgb(a, clampByte(nr), clampByte(ng), clampByte(nb))
            }
        }
    }

    private fun applySticker(pixels: IntArray, w: Int, h: Int) {
        // Clean flat 2D illustration + ultra-fine matte paper grain (ZERO glossy vinyl stripe!).
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val i = row + x; val c = pixels[i]; val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val grain = pseudoGrain(x, y) * 2.2f
                val r = quantize(((c ushr 16) and 0xFF).toFloat(), 12) + grain
                val g = quantize(((c ushr 8) and 0xFF).toFloat(), 12) + grain
                val b = quantize((c and 0xFF).toFloat(), 12) + grain
                pixels[i] = packArgb(a, clampByte(r), clampByte(g), clampByte(b))
            }
        }
    }

    private fun applyPlush(pixels: IntArray, w: Int, h: Int) {
        for (y in 0 until h) {
            val dy = (y.toFloat() / max(1, h - 1)) * 2f - 1f
            val row = y * w
            for (x in 0 until w) {
                val i = row + x; val c = pixels[i]; val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val dx = (x.toFloat() / max(1, w - 1)) * 2f - 1f
                val vig = clamp01(sqrt((dx * dx + dy * dy).toDouble()).toFloat() - 0.56f) * 18f
                val fleece = pseudoGrain(x / 2, y / 2) * 5.0f + pseudoGrain(x, y) * 3.0f
                val r = ((c ushr 16) and 0xFF).toFloat(); val g = ((c ushr 8) and 0xFF).toFloat(); val b = (c and 0xFF).toFloat()
                val l = luma(r, g, b)
                val nr = (l + (r - l) * 0.86f) * 0.88f + 30f + fleece - vig
                val ng = (l + (g - l) * 0.86f) * 0.88f + 26f + fleece - vig
                val nb = (l + (b - l) * 0.86f) * 0.88f + 22f + fleece - vig
                pixels[i] = packArgb(a, clampByte(nr), clampByte(ng), clampByte(nb))
            }
        }
    }

    private fun applyStainedGlass(pixels: IntArray, w: Int, h: Int) {
        val lum = computeLum(pixels, w * h)
        for (y in 0 until h) {
            val ny = y.toFloat() / max(1, h - 1)
            val row = y * w
            for (x in 0 until w) {
                val i = row + x; val c = pixels[i]; val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val nx = x.toFloat() / max(1, w - 1)
                val r = ((c ushr 16) and 0xFF).toFloat(); val g = ((c ushr 8) and 0xFF).toFloat(); val b = (c and 0xFF).toFloat()
                val l = luma(r, g, b)
                // Lift dead blacks to deep cathedral indigo-violet (#1F1E42)
                var jr = (l + (r - l) * 1.20f) * 0.90f + 20f
                var jg = (l + (g - l) * 1.20f) * 0.90f + 16f
                var jb = (l + (b - l) * 1.20f) * 0.90f + 38f
                val pebble = (kotlin.math.sin(nx * 24f) * kotlin.math.cos(ny * 20f)) * 9f
                jr += pebble; jg += pebble; jb += pebble
                // Keep lead contours lighter inside the center text zone so letters stay intact!
                val edge = clamp01((sobelMag(lum, w, h, x, y) - 0.20f) / 0.24f)
                val inCenter = abs(nx - 0.5f) < 0.30f && abs(ny - 0.5f) < 0.24f
                val k = edge * if (inCenter) 0.16f else 0.68f
                pixels[i] = packArgb(a, clampByte(jr * (1f - k) + 30f * k), clampByte(jg * (1f - k) + 34f * k), clampByte(jb * (1f - k) + 40f * k))
            }
        }
    }

    private fun applyOrigami(pixels: IntArray, w: Int, h: Int) {
        val cx = w * 0.45f; val cy = h * 0.46f
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val i = row + x; val c = pixels[i]; val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val ang = atan2((y - cy).toDouble(), (x - cx).toDouble())
                val bin = (floor(((ang + PI) / (2.0 * PI)) * 6.0).toInt() % 6 + 6) % 6
                val shift = ORIGAMI_STEPS[bin] * 255f + pseudoGrain(x, y) * 2.0f
                val r = ((c ushr 16) and 0xFF).toFloat(); val g = ((c ushr 8) and 0xFF).toFloat(); val b = (c and 0xFF).toFloat()
                val l = luma(r, g, b)
                pixels[i] = packArgb(
                    a,
                    clampByte((l + (r - l) * 0.90f) + shift),
                    clampByte((l + (g - l) * 0.90f) + shift),
                    clampByte((l + (b - l) * 0.90f) + shift),
                )
            }
        }
    }

    private fun applyLayer(pixels: IntArray, w: Int, h: Int) {
        val lum = computeLum(pixels, w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val i = row + x; val c = pixels[i]; val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val r = ((c ushr 16) and 0xFF).toFloat(); val g = ((c ushr 8) and 0xFF).toFloat(); val b = (c and 0xFF).toFloat()
                val l = luma(r, g, b)
                val edge = if (y > 2) (lum[i] - lum[(y - 2) * w + x]) * 26f else 0f
                pixels[i] = packArgb(
                    a,
                    clampByte(quantize((l + (r - l) * 1.14f) + edge, 10)),
                    clampByte(quantize((l + (g - l) * 1.14f) + edge, 10)),
                    clampByte(quantize((l + (b - l) * 1.14f) + edge, 10)),
                )
            }
        }
    }

    private fun applySugar(pixels: IntArray, w: Int, h: Int) {
        for (y in 0 until h) {
            val dy = (y.toFloat() / max(1, h - 1)) * 2f - 1f
            val row = y * w
            for (x in 0 until w) {
                val i = row + x; val c = pixels[i]; val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val dx = (x.toFloat() / max(1, w - 1)) * 2f - 1f
                val glow = clamp01(1f - hypot((dx + 0.30f).toDouble(), (dy + 0.32f).toDouble()).toFloat() / 1.15f) * 20f
                val grain = pseudoGrain(x, y) * 1.8f
                val r = ((c ushr 16) and 0xFF).toFloat(); val g = ((c ushr 8) and 0xFF).toFloat(); val b = (c and 0xFF).toFloat()
                val l = luma(r, g, b)
                pixels[i] = packArgb(
                    a,
                    clampByte((l + (r - l) * 0.90f) * 0.88f + 32f + glow + grain),
                    clampByte((l + (g - l) * 0.90f) * 0.88f + 30f + glow + grain),
                    clampByte((l + (b - l) * 0.90f) * 0.88f + 30f + glow + grain),
                )
            }
        }
    }

    private fun applyMicroCraft(pixels: IntArray, w: Int, h: Int, sat: Float, grainAmt: Float, emboss: Float, warm: Float) {
        val lum = computeLum(pixels, w * h)
        for (y in 0 until h) {
            val ny = y.toFloat() / max(1, h - 1)
            val topLight = (0.46f - ny) * emboss
            val row = y * w
            for (x in 0 until w) {
                val i = row + x; val c = pixels[i]; val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                val d = if (y > 1 && x > 1) (lum[i] - lum[(y - 1) * w + (x - 1)]) * 18f else 0f
                val grain = pseudoGrain(x, y) * grainAmt
                val r = ((c ushr 16) and 0xFF).toFloat(); val g = ((c ushr 8) and 0xFF).toFloat(); val b = (c and 0xFF).toFloat()
                val l = luma(r, g, b)
                pixels[i] = packArgb(
                    a,
                    clampByte((l + (r - l) * sat) + topLight + d + grain + warm),
                    clampByte((l + (g - l) * sat) + topLight + d + grain),
                    clampByte((l + (b - l) * sat) + topLight + d + grain - warm * 0.6f),
                )
            }
        }
    }

    // -----------------------------------------------------------------------
    // 4. Pixel / Voxel / Bead / Stitch Grid Families
    // -----------------------------------------------------------------------

    private fun applyCrossStitch(pixels: IntArray, w: Int, h: Int, grid: Int) {
        val cells = boxDownsample(pixels, w, h, grid)
        posterizeCells(cells, 8, satBoost = 1.08f)
        for (y in 0 until h) {
            val fy = (y + 0.5f) * grid / h; val gy = min(grid - 1, fy.toInt()); val v = (fy - gy) - 0.5f
            val row = y * w
            for (x in 0 until w) {
                val fx = (x + 0.5f) * grid / w; val gx = min(grid - 1, fx.toInt()); val u = (fx - gx) - 0.5f
                val c = cells[gy * grid + gx]
                if (((c ushr 24) and 0xFF) == 0) { pixels[row + x] = 0; continue }
                val d1 = abs(u - v); val d2 = abs(u + v)
                val mul = when {
                    d1 < 0.14f || d2 < 0.14f -> 1.09f
                    abs(u) > 0.42f || abs(v) > 0.42f -> 0.78f
                    else -> 0.90f
                }
                pixels[row + x] = packArgb(255, clampByte(((c ushr 16) and 0xFF) * mul), clampByte(((c ushr 8) and 0xFF) * mul), clampByte((c and 0xFF) * mul))
            }
        }
    }

    private fun applyPerler(pixels: IntArray, w: Int, h: Int, grid: Int) {
        val cells = boxDownsample(pixels, w, h, grid)
        posterizeCells(cells, 8, satBoost = 1.14f)
        for (y in 0 until h) {
            val fy = (y + 0.5f) * grid / h; val gy = min(grid - 1, fy.toInt()); val dy = (fy - gy) - 0.5f
            val row = y * w
            for (x in 0 until w) {
                val fx = (x + 0.5f) * grid / w; val gx = min(grid - 1, fx.toInt()); val dx = (fx - gx) - 0.5f
                val c = cells[gy * grid + gx]
                if (((c ushr 24) and 0xFF) == 0) { pixels[row + x] = 0; continue }
                val dist = sqrt((dx * dx + dy * dy).toDouble()).toFloat()
                // Opaque dark center hole (~28% diameter) keeping text readable.
                val mul = when {
                    dist < 0.14f -> 0.42f
                    dist > 0.45f -> 0.74f
                    dx < -0.05f && dy < -0.05f && dist > 0.18f && dist < 0.38f -> 1.14f
                    else -> 1.0f
                }
                pixels[row + x] = packArgb(255, clampByte(((c ushr 16) and 0xFF) * mul), clampByte(((c ushr 8) and 0xFF) * mul), clampByte((c and 0xFF) * mul))
            }
        }
    }

    private fun applyDotMatrix(pixels: IntArray, w: Int, h: Int, grid: Int, levels: Int) {
        // Pure flat 8-bit nearest-neighbor pixels — ZERO internal cell seams!
        val cells = boxDownsample(pixels, w, h, grid)
        posterizeCells(cells, levels, satBoost = 1.10f)
        for (y in 0 until h) {
            val gy = min(grid - 1, (y * grid) / h); val row = y * w
            for (x in 0 until w) {
                pixels[row + x] = cells[gy * grid + min(grid - 1, (x * grid) / w)]
            }
        }
    }

    private fun applyWin95(pixels: IntArray, w: Int, h: Int, grid: Int) {
        val cells = boxDownsample(pixels, w, h, grid)
        for (gy in 0 until grid) {
            val by = (gy and 1) * 2
            for (gx in 0 until grid) {
                val idx = gy * grid + gx
                val c = cells[idx]
                if (((c ushr 24) and 0xFF) < 64) { cells[idx] = 0; continue }
                val d = (BAYER_2X2[by + (gx and 1)] - 0.375f) * 32f
                val r = quantize(((c ushr 16) and 0xFF) + d, 4)
                val g = quantize(((c ushr 8) and 0xFF) + d, 4)
                val b = quantize((c and 0xFF) + d, 4)
                cells[idx] = packArgb(255, clampByte(r), clampByte(g), clampByte(b))
            }
        }
        for (y in 0 until h) {
            val gy = min(grid - 1, (y * grid) / h); val row = y * w
            for (x in 0 until w) {
                pixels[row + x] = cells[gy * grid + min(grid - 1, (x * grid) / w)]
            }
        }
    }

    private fun applyMac84(pixels: IntArray, w: Int, h: Int, grid: Int) {
        val border = sampleInnerBorder(pixels, w, h, 0.12f)
        val cells = boxDownsample(pixels, w, h, grid)
        val out = IntArray(grid * grid)
        for (gy in 0 until grid) {
            val by = (gy and 3) * 4
            for (gx in 0 until grid) {
                val c = cells[gy * grid + gx]
                if (((c ushr 24) and 0xFF) < 64) { out[gy * grid + gx] = 0xFFFFFFFF.toInt(); continue }
                val r = ((c ushr 16) and 0xFF).toFloat(); val g = ((c ushr 8) and 0xFF).toFloat(); val b = (c and 0xFF).toFloat()
                if (border.solid) {
                    out[gy * grid + gx] = if (colorDist(r, g, b, border.avgR, border.avgG, border.avgB) > 0.22f) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
                } else {
                    val lum = clamp01((luma(r, g, b) / 255f - 0.50f) * 1.48f + 0.54f)
                    out[gy * grid + gx] = if (lum > BAYER_4X4[by + (gx and 3)]) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
                }
            }
        }
        for (y in 0 until h) {
            val gy = min(grid - 1, (y * grid) / h); val row = y * w
            for (x in 0 until w) {
                pixels[row + x] = out[gy * grid + min(grid - 1, (x * grid) / w)]
            }
        }
    }

    private fun applyVoxel(pixels: IntArray, w: Int, h: Int, grid: Int, levels: Int, crystal: Boolean) {
        val cells = boxDownsample(pixels, w, h, grid)
        posterizeCells(cells, levels, satBoost = if (crystal) 1.14f else 1.04f)
        for (y in 0 until h) {
            val fy = (y + 0.5f) * grid / h; val gy = min(grid - 1, fy.toInt()); val v = fy - gy
            val row = y * w
            for (x in 0 until w) {
                val fx = (x + 0.5f) * grid / w; val gx = min(grid - 1, fx.toInt()); val u = fx - gx
                val c = cells[gy * grid + gx]
                if (((c ushr 24) and 0xFF) == 0) { pixels[row + x] = 0; continue }
                val r = ((c ushr 16) and 0xFF).toFloat(); val g = ((c ushr 8) and 0xFF).toFloat(); val b = (c and 0xFF).toFloat()
                if (crystal) {
                    // Y2K translucent polycarbonate shell wall preserving the app's OWN vibrant hue (NOT icy blue!).
                    val edgeWall = u < 0.16f || v < 0.16f || u > 0.84f || v > 0.84f
                    val hiEdge = v < 0.16f || u < 0.14f
                    val delta = when {
                        hiEdge -> 28f
                        edgeWall -> -10f
                        else -> -14f
                    }
                    pixels[row + x] = packArgb(250, clampByte(r + delta), clampByte(g + delta), clampByte(b + delta))
                } else {
                    val bevel = when {
                        v < 0.14f -> 20f
                        u < 0.12f -> 10f
                        v > 0.86f -> -22f
                        u > 0.88f -> -12f
                        else -> 0f
                    }
                    pixels[row + x] = packArgb(255, clampByte(r + bevel), clampByte(g + bevel), clampByte(b + bevel))
                }
            }
        }
    }
}
