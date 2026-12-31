package com.alice.toast

import android.graphics.Bitmap
import android.graphics.Color
import java.util.Arrays
import java.util.function.BooleanSupplier

/**
 * CPU pixel kernels for Studio v4:
 * - Stage-0 non-destructive pre-process grading (runs BEFORE stylization)
 * - Effect mix blending (interpolates smoothly between pre-graded source and stylized result)
 * - 6 local designer-grade stylization engines (100% parity between preview and ThemeExport):
 *   1. FG_SDF_RELIGHT (exact Felzenszwalb-Huttenlocher 2D EDT dome normal relighting)
 *   2. FG_EXTRUDE_3D (centered 2.5D directional extrusion with shaded side walls)
 *   3. FG_CEL_GOUACHE (5x5 Kuwahara edge-preserving smoothing + cel bands + Sobel ink contour)
 *   4. FG_RISOGRAPH (2-plate soy-ink misregistration overprint + paper grain)
 *   5. FG_HALFTONE_DITHER (rotated 45-degree halftone dot screen / Bayer 4x4 ordered dither)
 *   6. FG_GRADIENT_MAP (4-stop designer luminance ramp with midtone pivot & optional bevel)
 *   7. FG_LIQUID_GLASS (iOS 26 optical liquid glass with meniscus refraction, dispersion & opposing rim arcs)
 */
class DesignerStylizeEngine private constructor() {
    private class Scratch {
        @JvmField var f1: FloatArray? = null
        @JvmField var f2: FloatArray? = null
        @JvmField var f3: FloatArray? = null
        @JvmField var f4: FloatArray? = null
        @JvmField var z: FloatArray? = null
        @JvmField var v: IntArray? = null
        @JvmField var i1: IntArray? = null
        @JvmField var i2: IntArray? = null
        @JvmField var i3: IntArray? = null

        fun ensureF1(n: Int): FloatArray {
            val cached = f1
            if (cached != null && cached.size >= n) return cached
            val buffer = FloatArray(n)
            f1 = buffer
            return buffer
        }

        fun ensureF2(n: Int): FloatArray {
            val cached = f2
            if (cached != null && cached.size >= n) return cached
            val buffer = FloatArray(n)
            f2 = buffer
            return buffer
        }

        fun ensureF3(n: Int): FloatArray {
            val cached = f3
            if (cached != null && cached.size >= n) return cached
            val buffer = FloatArray(n)
            f3 = buffer
            return buffer
        }

        fun ensureF4(n: Int): FloatArray {
            val cached = f4
            if (cached != null && cached.size >= n) return cached
            val buffer = FloatArray(n)
            f4 = buffer
            return buffer
        }

        fun ensureEdt1d(n: Int) {
            val currentZ = z
            val currentV = v
            if (currentZ == null || currentZ.size < n + 1) z = FloatArray(n + 1)
            if (currentV == null || currentV.size < n) v = IntArray(n)
        }

        fun ensureI1(n: Int): IntArray {
            val cached = i1
            if (cached != null && cached.size >= n) return cached
            val buffer = IntArray(n)
            i1 = buffer
            return buffer
        }

        fun ensureI2(n: Int): IntArray {
            val cached = i2
            if (cached != null && cached.size >= n) return cached
            val buffer = IntArray(n)
            i2 = buffer
            return buffer
        }

        fun ensureI3(n: Int): IntArray {
            val cached = i3
            if (cached != null && cached.size >= n) return cached
            val buffer = IntArray(n)
            i3 = buffer
            return buffer
        }
    }

    companion object {
        private val BAYER_4X4: FloatArray = floatArrayOf(
            0f / 16f,  8f / 16f,  2f / 16f, 10f / 16f,
            12f / 16f, 4f / 16f, 14f / 16f,  6f / 16f,
            3f / 16f, 11f / 16f,  1f / 16f,  9f / 16f,
            15f / 16f, 7f / 16f, 13f / 16f,  5f / 16f
        )

        private const val INF_DIST = 1e12f

        private val SCRATCH: ThreadLocal<Scratch> = ThreadLocal.withInitial(::Scratch)

        private fun cancelled(c: BooleanSupplier?, row: Int): Boolean {
            return c != null && (row and 15) == 0 && c.asBoolean
        }

        private fun clamp(v: Int, lo: Int, hi: Int): Int {
            return if (v < lo) lo else if (v > hi) hi else v
        }

        private fun clampf(v: Float, lo: Float, hi: Float): Float {
            return if (v < lo) lo else if (v > hi) hi else v
        }

        private fun lum01(r: Int, g: Int, b: Int): Float {
            return (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        }

        private fun lerpRgb(c0: Int, c1: Int, t: Float): Int {
            val u = clampf(t, 0f, 1f)
            val iu = 1f - u
            val r = clamp(Math.round(Color.red(c0) * iu + Color.red(c1) * u), 0, 255)
            val g = clamp(Math.round(Color.green(c0) * iu + Color.green(c1) * u), 0, 255)
            val b = clamp(Math.round(Color.blue(c0) * iu + Color.blue(c1) * u), 0, 255)
            return Color.rgb(r, g, b)
        }

        private fun mixArgb(c0: Int, c1: Int, t: Float): Int {
            val u = clampf(t, 0f, 1f)
            val iu = 1f - u
            val a = clamp(Math.round(Color.alpha(c0) * iu + Color.alpha(c1) * u), 0, 255)
            val r = clamp(Math.round(Color.red(c0) * iu + Color.red(c1) * u), 0, 255)
            val g = clamp(Math.round(Color.green(c0) * iu + Color.green(c1) * u), 0, 255)
            val b = clamp(Math.round(Color.blue(c0) * iu + Color.blue(c1) * u), 0, 255)
            return Color.argb(a, r, g, b)
        }

        /**
         * Stage-0 non-destructive pre-process grading (runs BEFORE stylization / harmony / emboss).
         * Lifts/deepens shadows smoothly via w = (1 - L)^2, then applies contrast, brightness, warmth, saturation.
         */
        @JvmStatic
        fun applyPreProcessPixels(
            src: IntArray, dst: IntArray, len: Int,
            brightness: Int, warmth: Int, saturation: Int,
            contrast: Int, preShadows: Int, cancelled: BooleanSupplier?,
        ): Boolean {
            val shAmt = clamp(preShadows, -50, 50) / 50f
            val gain = 1f + clamp(contrast, -30, 30) / 100f
            val brightOff = clamp(brightness, -30, 30) * 1.5f / 255f
            val tempShift = clamp(warmth, -40, 40) * 0.8f / 255f
            val satScale = clamp(saturation, 0, 160) / 100f

            for (i in 0 until len) {
                if (cancelled != null && (i and 4095) == 0 && cancelled.asBoolean) return false
                val px = src[i]
                val a = (px ushr 24) and 0xFF
                if (a == 0) {
                    dst[i] = 0
                    continue
                }
                var r = ((px ushr 16) and 0xFF) / 255f
                var g = ((px ushr 8) and 0xFF) / 255f
                var b = (px and 0xFF) / 255f

                // 1. Smooth shadow lift / deepen
                if (shAmt != 0f) {
                    val lum = 0.299f * r + 0.587f * g + 0.114f * b
                    val inv = 1f - lum
                    val w = inv * inv
                    if (shAmt > 0f) {
                        val boost = shAmt * 0.52f * w
                        r = clampf(r + boost * (1f - r * 0.35f), 0f, 1f)
                        g = clampf(g + boost * (1f - g * 0.35f), 0f, 1f)
                        b = clampf(b + boost * (1f - b * 0.35f), 0f, 1f)
                    } else {
                        val mul = clampf(1f + shAmt * 0.72f * w, 0.15f, 1f)
                        r *= mul
                        g *= mul
                        b *= mul
                    }
                }

                // 2. Saturation
                if (satScale != 1f) {
                    val gray = 0.2126f * r + 0.7152f * g + 0.0722f * b
                    r = gray + (r - gray) * satScale
                    g = gray + (g - gray) * satScale
                    b = gray + (b - gray) * satScale
                }

                // 3. Contrast around 0.5 + brightness + warmth
                r = (r - 0.5f) * gain + 0.5f + brightOff + tempShift
                g = (g - 0.5f) * gain + 0.5f + brightOff
                b = (b - 0.5f) * gain + 0.5f + brightOff - tempShift

                val ir = clamp(Math.round(r * 255f), 0, 255)
                val ig = clamp(Math.round(g * 255f), 0, 255)
                val ib = clamp(Math.round(b * 255f), 0, 255)
                dst[i] = ((((a shl 24) or (ir shl 16)) or (ig shl 8)) or ib)
            }
            return true
        }

        /** Premultiplied alpha-safe interpolation between pre-graded source and stylized output. */
        @JvmStatic
        fun blendWithMix(preGraded: IntArray, stylized: IntArray, dst: IntArray, len: Int, effectMix: Int) {
            val mix = clamp(effectMix, 0, 100)
            if (mix >= 100) {
                if (dst !== stylized) System.arraycopy(stylized, 0, dst, 0, len)
                return
            }
            if (mix <= 0) {
                if (dst !== preGraded) System.arraycopy(preGraded, 0, dst, 0, len)
                return
            }
            val t = mix / 100f
            val it = 1f - t
            for (i in 0 until len) {
                val p0 = preGraded[i]
                val p1 = stylized[i]
                val a0 = (p0 ushr 24) and 0xFF
                val a1 = (p1 ushr 24) and 0xFF
                if (a0 == 0 && a1 == 0) {
                    dst[i] = 0
                    continue
                }
                val fa0 = a0 / 255f
                val fa1 = a1 / 255f
                val outA = fa0 * it + fa1 * t
                if (outA < 0.002f) {
                    dst[i] = 0
                    continue
                }
                val r0 = ((p0 ushr 16) and 0xFF) * fa0
                val g0 = ((p0 ushr 8) and 0xFF) * fa0
                val b0 = (p0 and 0xFF) * fa0
                val r1 = ((p1 ushr 16) and 0xFF) * fa1
                val g1 = ((p1 ushr 8) and 0xFF) * fa1
                val b1 = (p1 and 0xFF) * fa1
                val ia = clamp(Math.round(outA * 255f), 0, 255)
                val ir = clamp(Math.round((r0 * it + r1 * t) / outA), 0, 255)
                val ig = clamp(Math.round((g0 * it + g1 * t) / outA), 0, 255)
                val ib = clamp(Math.round((b0 * it + b1 * t) / outA), 0, 255)
                dst[i] = ((((ia shl 24) or (ir shl 16)) or (ig shl 8)) or ib)
            }
        }

        /** 1D Felzenszwalb-Huttenlocher squared Euclidean Distance Transform. */
        private fun edt1d(f: FloatArray, offset: Int, stride: Int, n: Int, out: FloatArray, z: FloatArray, v: IntArray) {
            var k = 0
            v[0] = 0
            z[0] = -INF_DIST
            z[1] = INF_DIST
            for (q in 1 until n) {
                val fq = f[offset + q * stride]
                var s: Float
                while (true) {
                    val vk = v[k]
                    val fvk = f[offset + vk * stride]
                    s = ((fq + q * q) - (fvk + vk * vk)) / (2f * (q - vk))
                    if (s > z[k]) break
                    k--
                    if (k < 0) {
                        k = 0
                        break
                    }
                }
                k++
                v[k] = q
                z[k] = s
                z[k + 1] = INF_DIST
            }
            k = 0
            for (q in 0 until n) {
                while (z[k + 1] < q) k++
                val vk = v[k]
                val d = (q - vk).toFloat()
                out[offset + q * stride] = d * d + f[offset + vk * stride]
            }
        }

        private fun computeInteriorSdf(src: IntArray, w: Int, h: Int, sc: Scratch): FloatArray {
            val len = w * h
            val f = sc.ensureF1(len)
            val tmp = sc.ensureF2(len)
            val dist = sc.ensureF3(len)
            sc.ensureEdt1d(Math.max(w, h))
            val z = sc.z!!
            val v = sc.v!!
            for (y in 0 until h) {
                val row = y * w
                for (x in 0 until w) {
                    val border = (x == 0 || y == 0 || x == w - 1 || y == h - 1)
                    val a = (src[row + x] ushr 24) and 0xFF
                    f[row + x] = if (a >= 96 && !border) INF_DIST else 0f
                }
            }
            // Pass 1: columns
            for (x in 0 until w) {
                edt1d(f, x, w, h, tmp, z, v)
            }
            // Pass 2: rows
            for (y in 0 until h) {
                edt1d(tmp, y * w, 1, w, dist, z, v)
            }
            for (i in 0 until len) {
                dist[i] = Math.sqrt(dist[i].toDouble()).toFloat()
            }
            return dist
        }

        /**
         * 1) FG_SDF_RELIGHT: exact 2D EDT dome heightmap + Blinn-Phong specular + Fresnel rim + edge AO.
         * fgTint: material glossiness (matte ceramic -> satin acrylic -> glossy liquid resin).
         * fgEmboss: dome puffiness / bevel radius.
         * lightAngle: directional studio light vector.
         */
        @JvmStatic
        fun applySdfRelightPixels(
            src: IntArray, dst: IntArray, w: Int, h: Int,
            tone: IconTone, lightAngle: Int, cancelled: BooleanSupplier?,
        ): Boolean {
            val len = w * h
            val sc = SCRATCH.get()!!
            val sdf = computeInteriorSdf(src, w, h, sc)
            val gloss = clamp(tone.fgTint, 0, 100) / 100f
            val puff = clamp(tone.fgEmboss, 0, 100) / 100f
            val radius = Math.max(3f, Math.min(w, h) * (0.06f + 0.14f * puff))
            val zScale = 1.65f - 0.85f * puff

            // Dome height profile in sc.f1 (reusing f1 after SDF is in f3)
            val height = sc.ensureF1(len)
            for (i in 0 until len) {
                val u = clampf(sdf[i] / radius, 0f, 1f)
                val inv = 1f - u
                height[i] = Math.sqrt(Math.max(0f, 1f - inv * inv).toDouble()).toFloat()
            }

            val rad = Math.toRadians(lightAngle.toDouble())
            var lx = Math.cos(rad).toFloat() * 0.72f
            var ly = Math.sin(rad).toFloat() * 0.72f
            var lz = 0.76f
            val lLen = Math.sqrt((lx * lx + ly * ly + lz * lz).toDouble()).toFloat()
            lx /= lLen
            ly /= lLen
            lz /= lLen

            // Half-vector with view (0, 0, 1)
            var hx = lx
            var hy = ly
            var hz = lz + 1f
            val hLen = Math.sqrt((hx * hx + hy * hy + hz * hz).toDouble()).toFloat()
            hx /= hLen
            hy /= hLen
            hz /= hLen

            val shininess = 18f + 54f * gloss
            val specStrength = 0.30f + 0.96f * gloss
            val rimStrength = 0.24f + 0.42f * gloss

            for (y in 0 until h) {
                if (cancelled(cancelled, y)) return false
                val ym = if (y > 0) y - 1 else 0
                val yp = if (y < h - 1) y + 1 else h - 1
                val row = y * w
                for (x in 0 until w) {
                    val idx = row + x
                    val px = src[idx]
                    val a = (px ushr 24) and 0xFF
                    if (a == 0) {
                        dst[idx] = 0
                        continue
                    }
                    val xm = if (x > 0) x - 1 else 0
                    val xp = if (x < w - 1) x + 1 else w - 1
                    val dx = (height[row + xp] - height[row + xm]) * 0.5f * 5.2f
                    val dy = (height[yp * w + x] - height[ym * w + x]) * 0.5f * 5.2f
                    var nx = -dx
                    var ny = -dy
                    var nz = zScale
                    val nLen = Math.sqrt((nx * nx + ny * ny + nz * nz).toDouble()).toFloat()
                    nx /= nLen
                    ny /= nLen
                    nz /= nLen

                    val ndl = Math.max(0f, nx * lx + ny * ly + nz * lz)
                    val ndh = Math.max(0f, nx * hx + ny * hy + nz * hz)
                    val spec = Math.pow(ndh.toDouble(), shininess.toDouble()).toFloat() * specStrength
                    // Secondary crisp dome sheen band facing the studio key light
                    val sheenDot = clampf((nx * lx + ny * ly) * 1.4f + 0.35f, 0f, 1f)
                    val bevelSheen = (1f - clampf(sdf[idx] / Math.max(3f, radius * 0.85f), 0f, 1f)) * sheenDot * 0.24f * gloss
                    val fresnel = Math.pow((1f - clampf(nz, 0f, 1f)).toDouble(), (2.1f).toDouble()).toFloat() * rimStrength
                    val bevelEdge = clampf(sdf[idx] / Math.max(2f, radius * 0.65f), 0f, 1f)
                    val ao = 0.68f + 0.32f * bevelEdge
                    val diff = (0.48f + 0.66f * ndl) * ao

                    val r = ((px ushr 16) and 0xFF) / 255f
                    val g = ((px ushr 8) and 0xFF) / 255f
                    val b = (px and 0xFF) / 255f

                    // Studio specular + dome lip sheen + Fresnel rim
                    val hi = spec + bevelSheen
                    val outR = r * diff + hi * 0.98f + fresnel * (0.62f + 0.38f * r)
                    val outG = g * diff + hi * 0.99f + fresnel * (0.70f + 0.30f * g)
                    val outB = b * diff + hi * 1.00f + fresnel * (0.88f + 0.12f * b)

                    val ir = clamp(Math.round(outR * 255f), 0, 255)
                    val ig = clamp(Math.round(outG * 255f), 0, 255)
                    val ib = clamp(Math.round(outB * 255f), 0, 255)
                    dst[idx] = ((((a shl 24) or (ir shl 16)) or (ig shl 8)) or ib)
                }
            }
            return true
        }

        /**
         * 2) FG_EXTRUDE_3D: centered 2.5D directional extrusion with shaded side walls and front rim highlight.
         * fgEmboss: extrusion depth (2..16 px scaled to icon size).
         * fgTint: blend side-wall tint toward custom wall color vs darkened source hue.
         * lightAngle: light direction (extrusion grows opposite to lightAngle).
         */
        @JvmStatic
        fun applyExtrude3DPixels(
            src: IntArray, dst: IntArray, w: Int, h: Int,
            tone: IconTone, lightAngle: Int, cancelled: BooleanSupplier?,
        ): Boolean {
            val len = w * h
            Arrays.fill(dst, 0)
            val baseDim = Math.min(w, h)
            val depthNorm = clamp(tone.fgEmboss, 0, 100) / 100f
            val steps = clamp(Math.round(baseDim * (0.018f + 0.068f * depthNorm)), 2, Math.max(2, Math.min(20, baseDim / 8)))
            val rad = Math.toRadians(lightAngle.toDouble())
            // Extrude opposite to light source so front face catches the light
            val dirX = (-Math.cos(rad)).toFloat()
            val dirY = (-Math.sin(rad)).toFloat()
            val customMix = clamp(tone.fgTint, 0, 100) / 100f
            val wallTint = tone.fgCustomColor
            // Center shift keeps extruded standee balanced
            val halfX = dirX * steps * 0.45f
            val halfY = dirY * steps * 0.45f

            // Draw back-to-front extrusion layers
            for (s in steps downTo 1) {
                if (cancelled(cancelled, s)) return false
                val t = s / steps.toFloat() // 1 = farthest back, ~0 = near front
                val shade = 0.28f + 0.44f * (1f - t)
                val ox = Math.round(dirX * s - halfX)
                val oy = Math.round(dirY * s - halfY)
                for (y in 0 until h) {
                    val sy = y - oy
                    if (sy < 0 || sy >= h) continue
                    val sRow = sy * w
                    val dRow = y * w
                    for (x in 0 until w) {
                        val sx = x - ox
                        if (sx < 0 || sx >= w) continue
                        val sp = src[sRow + sx]
                        val sa = (sp ushr 24) and 0xFF
                        if (sa < 24) continue
                        val prev = dst[dRow + x]
                        val pa = (prev ushr 24) and 0xFF
                        if (pa >= sa && pa > 200) continue

                        var sr = (sp ushr 16) and 0xFF
                        var sg = (sp ushr 8) and 0xFF
                        var sb = sp and 0xFF
                        val wr = sr * (1f - customMix * 0.65f) + Color.red(wallTint) * (customMix * 0.65f)
                        val wg = sg * (1f - customMix * 0.65f) + Color.green(wallTint) * (customMix * 0.65f)
                        val wb = sb * (1f - customMix * 0.65f) + Color.blue(wallTint) * (customMix * 0.65f)

                        val dr = clamp(Math.round(wr * shade), 0, 255)
                        val dg = clamp(Math.round(wg * shade), 0, 255)
                        val db = clamp(Math.round(wb * shade), 0, 255)
                        val wallPx = (((sa shl 24) or (dr shl 16)) or (dg shl 8)) or db
                        if (pa == 0) {
                            dst[dRow + x] = wallPx
                        } else {
                            val alphaS = sa / 255f
                            val alphaP = pa / 255f
                            val outA = alphaS + alphaP * (1f - alphaS)
                            val rr = clamp(Math.round((dr * alphaS + ((prev ushr 16) and 0xFF) * alphaP * (1f - alphaS)) / outA), 0, 255)
                            val gg = clamp(Math.round((dg * alphaS + ((prev ushr 8) and 0xFF) * alphaP * (1f - alphaS)) / outA), 0, 255)
                            val bb = clamp(Math.round((db * alphaS + (prev and 0xFF) * alphaP * (1f - alphaS)) / outA), 0, 255)
                            dst[dRow + x] = ((((clamp(Math.round(outA * 255f), 0, 255) shl 24) or (rr shl 16)) or (gg shl 8)) or bb)
                        }
                    }
                }
            }

            // Composite crisp front face shifted by (-halfX, -halfY) with subtle directional lip rim
            val fx = Math.round(-halfX)
            val fy = Math.round(-halfY)
            val lx = Math.cos(rad).toFloat()
            val ly = Math.sin(rad).toFloat()
            val lxStep = if (lx > 0.35f) 1 else (if (lx < -0.35f) -1 else 0)
            val lyStep = if (ly > 0.35f) 1 else (if (ly < -0.35f) -1 else 0)

            for (y in 0 until h) {
                if (cancelled(cancelled, y)) return false
                val sy = y - fy
                if (sy < 0 || sy >= h) continue
                val sRow = sy * w
                val dRow = y * w
                for (x in 0 until w) {
                    val sx = x - fx
                    if (sx < 0 || sx >= w) continue
                    val sp = src[sRow + sx]
                    val sa = (sp ushr 24) and 0xFF
                    if (sa == 0) continue
                    var sr = (sp ushr 16) and 0xFF
                    var sg = (sp ushr 8) and 0xFF
                    var sb = sp and 0xFF
                    // Detect front lip edge facing the light source
                    val nx = clamp(sx + lxStep, 0, w - 1)
                    val ny = clamp(sy + lyStep, 0, h - 1)
                    val na = (src[ny * w + nx] ushr 24) and 0xFF
                    if (sa >= 160 && na < 110) {
                        sr = clamp(Math.round(sr + (255 - sr) * 0.36f), 0, 255)
                        sg = clamp(Math.round(sg + (255 - sg) * 0.36f), 0, 255)
                        sb = clamp(Math.round(sb + (255 - sb) * 0.36f), 0, 255)
                    }
                    val dp = dst[dRow + x]
                    val da = (dp ushr 24) and 0xFF
                    if (da == 0 || sa == 255) {
                        dst[dRow + x] = ((((sa shl 24) or (sr shl 16)) or (sg shl 8)) or sb)
                    } else {
                        val aS = sa / 255f
                        val aD = da / 255f
                        val outA = aS + aD * (1f - aS)
                        val rr = clamp(Math.round((sr * aS + ((dp ushr 16) and 0xFF) * aD * (1f - aS)) / outA), 0, 255)
                        val gg = clamp(Math.round((sg * aS + ((dp ushr 8) and 0xFF) * aD * (1f - aS)) / outA), 0, 255)
                        val bb = clamp(Math.round((sb * aS + (dp and 0xFF) * aD * (1f - aS)) / outA), 0, 255)
                        dst[dRow + x] = ((((clamp(Math.round(outA * 255f), 0, 255) shl 24) or (rr shl 16)) or (gg shl 8)) or bb)
                    }
                }
            }
            return true
        }

        /**
         * 3) FG_CEL_GOUACHE: 5x5 Kuwahara edge-preserving smoothing + cel color banding + Sobel ink contour.
         * fgTint: simplification / cel-banding strength (higher -> fewer bold flat planes).
         * fgEmboss: hand-inked contour strength.
         */
        @JvmStatic
        fun applyCelGouachePixels(
            src: IntArray, dst: IntArray, w: Int, h: Int,
            tone: IconTone, cancelled: BooleanSupplier?,
        ): Boolean {
            val len = w * h
            val sc = SCRATCH.get()!!
            val smooth = sc.ensureI1(len)
            val lum = sc.ensureF1(len)

            // Pass 1: 5x5 Kuwahara (4 overlapping 3x3 quadrants) on opaque/semi-opaque regions
            val qx0 = intArrayOf(-2, 0, -2, 0)
            val qy0 = intArrayOf(-2, -2, 0, 0)
            for (y in 0 until h) {
                if (cancelled(cancelled, y)) return false
                val row = y * w
                for (x in 0 until w) {
                    val idx = row + x
                    val px = src[idx]
                    val a = (px ushr 24) and 0xFF
                    if (a == 0) {
                        smooth[idx] = 0
                        lum[idx] = 0f
                        continue
                    }
                    if (a < 64) {
                        smooth[idx] = px
                        lum[idx] = lum01(((px ushr 16) and 0xFF), ((px ushr 8) and 0xFF), (px and 0xFF))
                        continue
                    }
                    var bestVar = Float.MAX_VALUE
                    var bestR = (((px ushr 16) and 0xFF)).toFloat()
                    var bestG = (((px ushr 8) and 0xFF)).toFloat()
                    var bestB = ((px and 0xFF)).toFloat()
                    for (q in 0 until 4) {
                        var sumR = 0f
                        var sumG = 0f
                        var sumB = 0f
                        var sumL = 0f
                        var sumL2 = 0f
                        var cnt = 0
                        for (dy in 0..2) {
                            val ny = clamp(y + qy0[q] + dy, 0, h - 1)
                            val nRow = ny * w
                            for (dx in 0..2) {
                                val nx = clamp(x + qx0[q] + dx, 0, w - 1)
                                val np = src[nRow + nx]
                                if (((np ushr 24) and 0xFF) < 80) continue
                                var r = (np ushr 16) and 0xFF
                                var g = (np ushr 8) and 0xFF
                                var b = np and 0xFF
                                val l = 0.299f * r + 0.587f * g + 0.114f * b
                                sumR += r
                                sumG += g
                                sumB += b
                                sumL += l
                                sumL2 += l * l
                                cnt++
                            }
                        }
                        if (cnt >= 2) {
                            val meanL = sumL / cnt
                            val variance = sumL2 / cnt - meanL * meanL
                            if (variance < bestVar) {
                                bestVar = variance
                                bestR = sumR / cnt
                                bestG = sumG / cnt
                                bestB = sumB / cnt
                            }
                        }
                    }
                    val ir = clamp(Math.round(bestR), 0, 255)
                    val ig = clamp(Math.round(bestG), 0, 255)
                    val ib = clamp(Math.round(bestB), 0, 255)
                    smooth[idx] = ((((a shl 24) or (ir shl 16)) or (ig shl 8)) or ib)
                    lum[idx] = (0.299f * ir + 0.587f * ig + 0.114f * ib) / 255f
                }
            }

            // Pass 2: crisp cel luminance banding + gouache warmth + bold Sobel ink contour
            val bandStrength = clamp(tone.fgTint, 0, 100) / 100f
            val levels = 7.2f - 3.6f * bandStrength // 7.2 -> 3.6 distinct cel planes
            val inkStrength = clamp(tone.fgEmboss, 0, 100) / 100f

            for (y in 0 until h) {
                if (cancelled(cancelled, y)) return false
                val ym = if (y > 0) y - 1 else 0
                val yp = if (y < h - 1) y + 1 else h - 1
                val row = y * w
                for (x in 0 until w) {
                    val idx = row + x
                    val sp = smooth[idx]
                    val a = (sp ushr 24) and 0xFF
                    if (a == 0) {
                        dst[idx] = 0
                        continue
                    }
                    var r = ((sp ushr 16) and 0xFF) / 255f
                    var g = ((sp ushr 8) and 0xFF) / 255f
                    var b = (sp and 0xFF) / 255f
                    val l = Math.max(0.001f, lum[idx])

                    // Crisp cel quantization with subtle warm gouache lift
                    val qL = Math.round(l * levels) / levels
                    val targetL = l + (qL - l) * (0.65f + 0.32f * bandStrength)
                    val ratio = clampf(targetL / l, 0.38f, 1.42f)
                    r = clampf(r * ratio, 0f, 1f)
                    g = clampf(g * ratio, 0f, 1f)
                    b = clampf(b * ratio, 0f, 1f)
                    // Warm pigment saturation lift typical of gouache/cel illustration
                    val avg = 0.299f * r + 0.587f * g + 0.114f * b
                    val satLift = 1.14f + 0.16f * bandStrength
                    r = clampf(avg + (r - avg) * satLift, 0f, 1f)
                    g = clampf(avg + (g - avg) * satLift, 0f, 1f)
                    b = clampf(avg + (b - avg) * satLift, 0f, 1f)

                    // Sobel contour on both luminance & outer alpha silhouette
                    if (inkStrength > 0.02f) {
                        val xm = if (x > 0) x - 1 else 0
                        val xp = if (x < w - 1) x + 1 else w - 1
                        val tl = lum[ym * w + xm]
                        val tc = lum[ym * w + x]
                        val tr = lum[ym * w + xp]
                        val ml = lum[row + xm]
                        val mr = lum[row + xp]
                        val bl = lum[yp * w + xm]
                        val bc = lum[yp * w + x]
                        val br = lum[yp * w + xp]
                        val gx = -tl + tr - 2f * ml + 2f * mr - bl + br
                        val gy = -tl - 2f * tc - tr + bl + 2f * bc + br
                        val gLum = Math.sqrt((gx * gx + gy * gy).toDouble()).toFloat()

                        val atl = ((src[ym * w + xm] ushr 24) and 0xFF) / 255f
                        val atc = ((src[ym * w + x] ushr 24) and 0xFF) / 255f
                        val atr = ((src[ym * w + xp] ushr 24) and 0xFF) / 255f
                        val aml = ((src[row + xm] ushr 24) and 0xFF) / 255f
                        val amr = ((src[row + xp] ushr 24) and 0xFF) / 255f
                        val abl = ((src[yp * w + xm] ushr 24) and 0xFF) / 255f
                        val abc = ((src[yp * w + x] ushr 24) and 0xFF) / 255f
                        val abr = ((src[yp * w + xp] ushr 24) and 0xFF) / 255f
                        val agx = -atl + atr - 2f * aml + 2f * amr - abl + abr
                        val agy = -atl - 2f * atc - atr + abl + 2f * abc + abr
                        val gAlpha = Math.sqrt((agx * agx + agy * agy).toDouble()).toFloat() * 0.85f

                        val edge = clampf((Math.max(gLum * 1.45f, gAlpha) - 0.16f) / 0.28f, 0f, 1f) * inkStrength
                        if (edge > 0f) {
                            // Deep chromatic espresso-charcoal ink line
                            val inkR = r * 0.10f + 0.04f
                            val inkG = g * 0.08f + 0.03f
                            val inkB = b * 0.14f + 0.05f
                            r = r * (1f - edge) + inkR * edge
                            g = g * (1f - edge) + inkG * edge
                            b = b * (1f - edge) + inkB * edge
                        }
                    }

                    dst[idx] = ((((a shl 24) or
                            (clamp(Math.round(r * 255f), 0, 255) shl 16)) or
                            (clamp(Math.round(g * 255f), 0, 255) shl 8)) or
                            clamp(Math.round(b * 255f), 0, 255))
                }
            }
            return true
        }

        /**
         * 4) FG_RISOGRAPH: 2-plate soy-ink misregistration overprint with warm rice-paper base & deterministic grain.
         * fgCustomColor: Plate 1 spot ink (e.g., fluorescent coral #FF4D6D).
         * fgSecondaryColor: Plate 2 spot ink (e.g., riso teal #008B9A).
         * fgEmboss: misregistration offset magnitude.
         * fgTint: paper ink grain intensity.
         */
        @JvmStatic
        fun applyRisographPixels(
            src: IntArray, dst: IntArray, w: Int, h: Int,
            tone: IconTone, lightAngle: Int, cancelled: BooleanSupplier?,
        ): Boolean {
            val ink1 = tone.fgCustomColor
            val ink2 = tone.fgSecondaryColor
            val i1r = Color.red(ink1) / 255f
            val i1g = Color.green(ink1) / 255f
            val i1b = Color.blue(ink1) / 255f
            val i2r = Color.red(ink2) / 255f
            val i2g = Color.green(ink2) / 255f
            val i2b = Color.blue(ink2) / 255f

            // Warm riso cotton paper highlight
            val paperR = 250f / 255f
            val paperG = 245f / 255f
            val paperB = 235f / 255f
            val grainAmt = clamp(tone.fgTint, 0, 100) / 100f
            val shiftPx = Math.max(1f, Math.min(w, h) * (0.008f + 0.022f * (clamp(tone.fgEmboss, 0, 100) / 100f)))
            val rad = Math.toRadians(lightAngle.toDouble())
            val ox = Math.round(Math.cos(rad).toFloat() * shiftPx)
            val oy = Math.round(Math.sin(rad).toFloat() * shiftPx)

            for (y in 0 until h) {
                if (cancelled(cancelled, y)) return false
                val row = y * w
                for (x in 0 until w) {
                    val idx = row + x
                    val p1 = src[idx]
                    val a1 = (p1 ushr 24) and 0xFF

                    val sx2 = x - ox
                    val sy2 = y - oy
                    val p2 = if (sx2 >= 0 && sx2 < w && sy2 >= 0 && sy2 < h) src[sy2 * w + sx2] else 0
                    val a2 = (p2 ushr 24) and 0xFF

                    if (a1 == 0 && a2 == 0) {
                        dst[idx] = 0
                        continue
                    }

                    // Vibrant high-contrast Risograph separation: bright glyphs knock out cleanly to warm rice paper
                    var d1 = 0f
                    if (a1 > 0) {
                        val r = (p1 ushr 16) and 0xFF
                        val g = (p1 ushr 8) and 0xFF
                        val b = p1 and 0xFF
                        val l = lum01(r, g, b)
                        val whiteKnockout = if (l > 0.84f) clampf((0.97f - l) / 0.13f, 0f, 1f) else 1f
                        val warmBias = clampf((r - b) / 255f * 0.65f + 0.68f, 0.22f, 1.0f)
                        d1 = clampf((1.08f - l * 0.85f) * warmBias, 0f, 1.0f) * whiteKnockout * (a1 / 255f)
                    }
                    var d2 = 0f
                    if (a2 > 0) {
                        val r = (p2 ushr 16) and 0xFF
                        val g = (p2 ushr 8) and 0xFF
                        val b = p2 and 0xFF
                        val l = lum01(r, g, b)
                        val whiteKnockout = if (l > 0.84f) clampf((0.97f - l) / 0.13f, 0f, 1f) else 1f
                        val coolBias = clampf((b + g * 0.45f - r) / 255f * 0.75f + 0.56f, 0.16f, 1.0f)
                        d2 = clampf((1.06f - l * 0.90f) * coolBias + (if (l < 0.24f) 0.38f else 0f), 0f, 1.0f) * whiteKnockout * (a2 / 255f)
                    }

                    // Fine deterministic soy-ink grain
                    if (grainAmt > 0f) {
                        val hash = ((x * 374761393) xor (y * 668265263)) * 1274126177
                        val noise = (((hash ushr 16) and 0xFF) / 255f - 0.5f) * 0.20f * grainAmt
                        d1 = clampf(d1 + noise * (if (d1 > 0.08f) 1f else 0f), 0f, 1f)
                        d2 = clampf(d2 - noise * (if (d2 > 0.08f) 1f else 0f), 0f, 1f)
                    }

                    // Punchy multiplicative soy-ink overprint on crisp warm cotton paper
                    val r = paperR * (1f - d1 * (1f - i1r)) * (1f - d2 * (1f - i2r))
                    val g = paperG * (1f - d1 * (1f - i1g)) * (1f - d2 * (1f - i2g))
                    val b = paperB * (1f - d1 * (1f - i1b)) * (1f - d2 * (1f - i2b))

                    val outA = Math.max(a1, Math.round(a2 * 0.78f))
                    dst[idx] = ((((outA shl 24) or
                            (clamp(Math.round(r * 255f), 0, 255) shl 16)) or
                            (clamp(Math.round(g * 255f), 0, 255) shl 8)) or
                            clamp(Math.round(b * 255f), 0, 255))
                }
            }
            return true
        }

        /**
         * 5) FG_HALFTONE_DITHER:
         * - fgTint < 50: rotated 45-degree color halftone dot screen over warm cream paper.
         * - fgTint >= 50: crisp Bayer 4x4 ordered retro pixel dither.
         * fgEmboss: dot cell / pixel block size.
         */
        @JvmStatic
        fun applyHalftoneDitherPixels(
            src: IntArray, dst: IntArray, w: Int, h: Int,
            tone: IconTone, cancelled: BooleanSupplier?,
        ): Boolean {
            val bayerMode = tone.fgTint >= 50
            val sizeNorm = clamp(tone.fgEmboss, 0, 100) / 100f
            val baseScale = Math.min(w, h) / 192f

            if (bayerMode) {
                val block = Math.max(1, Math.round((1.0f + 2.2f * sizeNorm) * Math.max(0.8f, baseScale)))
                val darkInk = tone.fgSecondaryColor
                val lightInk = tone.fgCustomColor
                val colorMix = clampf((tone.fgTint - 50) / 50f, 0f, 1f)
                for (y in 0 until h) {
                    if (cancelled(cancelled, y)) return false
                    val sy = Math.min(h - 1, (y / block) * block + block / 2)
                    val by = (y / block) and 3
                    val dRow = y * w
                    for (x in 0 until w) {
                        val idx = dRow + x
                        val origA = (src[idx] ushr 24) and 0xFF
                        if (origA == 0) {
                            dst[idx] = 0
                            continue
                        }
                        val sx = Math.min(w - 1, (x / block) * block + block / 2)
                        var sp = src[sy * w + sx]
                        if (((sp ushr 24) and 0xFF) < 32) sp = src[idx]
                        val r = (sp ushr 16) and 0xFF
                        val g = (sp ushr 8) and 0xFF
                        val b = sp and 0xFF
                        val l = lum01(r, g, b)
                        val thr = BAYER_4X4[((by shl 2) or ((x / block) and 3))]
                        // Ordered 4-level quantization preserving rich retro pixel crispness
                        var q = Math.floor((l * 3f + thr).toDouble()).toFloat() / 3f
                        q = clampf(q, 0f, 1f)
                        // Blend between source-hue indexed dither and 2-color console palette
                        val srcDither = Color.rgb(
                                clamp(Math.round((r / Math.max(15f, l * 255f)) * q * 255f), 0, 255),
                                clamp(Math.round((g / Math.max(15f, l * 255f)) * q * 255f), 0, 255),
                                clamp(Math.round((b / Math.max(15f, l * 255f)) * q * 255f), 0, 255))
                        val palDither = lerpRgb(darkInk, lightInk, q)
                        val out = lerpRgb(srcDither, palDither, 0.25f + 0.55f * colorMix)
                        dst[idx] = ((origA shl 24) or (out and 0x00FFFFFF))
                    }
                }
                return true
            }

            // Rotated 45-degree halftone screen
            val cell = Math.max(3.5f, (4.2f + 4.8f * sizeNorm) * Math.max(0.75f, baseScale))
            val cos45 = 0.70710678f
            val sin45 = 0.70710678f
            val paperR = 250f / 255f
            val paperG = 246f / 255f
            val paperB = 238f / 255f
            val dotPunch = 1.0f - (tone.fgTint / 50f) * 0.22f // slight ink density control

            for (y in 0 until h) {
                if (cancelled(cancelled, y)) return false
                val row = y * w
                for (x in 0 until w) {
                    val idx = row + x
                    val px = src[idx]
                    val origA = (px ushr 24) and 0xFF
                    if (origA == 0) {
                        dst[idx] = 0
                        continue
                    }
                    val u = (x * cos45 - y * sin45) / cell
                    val v = (x * sin45 + y * cos45) / cell
                    val cu = Math.floor(u.toDouble()).toFloat() + 0.5f
                    val cv = Math.floor(v.toDouble()).toFloat() + 0.5f
                    val dist = Math.hypot((u - cu).toDouble(), (v - cv).toDouble()).toFloat()

                    // Map cell center back to source image to sample dot color & density
                    val cx = cu * cell * cos45 + cv * cell * sin45
                    val cy = -cu * cell * sin45 + cv * cell * cos45
                    val sx = clamp(Math.round(cx), 0, w - 1)
                    val sy = clamp(Math.round(cy), 0, h - 1)
                    var cp = src[sy * w + sx]
                    if (((cp ushr 24) and 0xFF) < 80) cp = px

                    val pr = (px ushr 16) and 0xFF
                    val pg = (px ushr 8) and 0xFF
                    val pb = px and 0xFF
                    val pl = lum01(pr, pg, pb)
                    // Preserve crisp bright glyphs (e.g. 小红书 / 支) so fine white lettering stays razor-readable
                    if (pl > 0.88f) {
                        dst[idx] = ((((origA shl 24) or (pr shl 16)) or (pg shl 8)) or pb)
                        continue
                    }
                    val r = (cp ushr 16) and 0xFF
                    val g = (cp ushr 8) and 0xFF
                    val b = cp and 0xFF
                    val l = lum01(r, g, b)
                    // Keep vibrant colorful dots rich while mapping darker regions to larger dots
                    val darkness = clampf(1f - l * 0.88f, 0.16f, 1.0f) * dotPunch
                    val radius = clampf(Math.sqrt(darkness.toDouble()).toFloat() * 0.62f, 0.12f, 0.62f)
                    val cov = clampf((radius - dist) / 0.14f + 0.5f, 0f, 1f)

                    // Enrich ink slightly so halftone dots pop on cream paper
                    val inkR = clampf((r / 255f) * 0.90f, 0f, 1f)
                    val inkG = clampf((g / 255f) * 0.90f, 0f, 1f)
                    val inkB = clampf((b / 255f) * 0.90f, 0f, 1f)
                    val outR = paperR * (1f - cov) + inkR * cov
                    val outG = paperG * (1f - cov) + inkG * cov
                    val outB = paperB * (1f - cov) + inkB * cov

                    dst[idx] = ((((origA shl 24) or
                            (clamp(Math.round(outR * 255f), 0, 255) shl 16)) or
                            (clamp(Math.round(outG * 255f), 0, 255) shl 8)) or
                            clamp(Math.round(outB * 255f), 0, 255))
                }
            }
            return true
        }

        /**
         * 6) FG_GRADIENT_MAP: smooth 4-stop designer luminance ramp with midtone gamma pivot & optional micro-bevel.
         * fgSecondaryColor: shadow/mid-low anchor.
         * fgCustomColor: mid-high/highlight anchor.
         * fgTint: midtone pivot shift (0..100 -> gamma 1.55..0.65).
         * fgEmboss: optional tactile micro-bevel relief.
         */
        @JvmStatic
        fun applyGradientMapPixels(
            src: IntArray, dst: IntArray, w: Int, h: Int,
            tone: IconTone, lightAngle: Int, cancelled: BooleanSupplier?,
        ): Boolean {
            val s1 = tone.fgSecondaryColor
            val s2 = tone.fgCustomColor
            val s0 = lerpRgb(0xFF0A0A10.toInt(), s1, 0.36f) // Rich deep tinted shadow
            val s3 = lerpRgb(s2, 0xFFFFF8EC.toInt(), 0.62f) // Warm luminous ivory highlight
            val gamma = 1.55f - 0.90f * (clamp(tone.fgTint, 0, 100) / 100f)
            val bevelAmt = clamp(tone.fgEmboss, 0, 100) / 100f
            val rad = Math.toRadians(lightAngle.toDouble())
            val lx = Math.cos(rad).toFloat()
            val ly = Math.sin(rad).toFloat()

            for (y in 0 until h) {
                if (cancelled(cancelled, y)) return false
                val ym = if (y > 0) y - 1 else 0
                val yp = if (y < h - 1) y + 1 else h - 1
                val row = y * w
                for (x in 0 until w) {
                    val idx = row + x
                    val px = src[idx]
                    val a = (px ushr 24) and 0xFF
                    if (a == 0) {
                        dst[idx] = 0
                        continue
                    }
                    val l = lum01(((px ushr 16) and 0xFF), ((px ushr 8) and 0xFF), (px and 0xFF))
                    val t = Math.pow(clampf(l, 0.001f, 1f).toDouble(), gamma.toDouble()).toFloat()
                    var mapped: Int
                    if (t < 0.34f) {
                        mapped = lerpRgb(s0, s1, t / 0.34f)
                    } else if (t < 0.72f) {
                        mapped = lerpRgb(s1, s2, (t - 0.34f) / 0.38f)
                    } else {
                        mapped = lerpRgb(s2, s3, (t - 0.72f) / 0.28f)
                    }
                    if (bevelAmt > 0.01f) {
                        val xm = if (x > 0) x - 1 else 0
                        val xp = if (x < w - 1) x + 1 else w - 1
                        val ll = lum01(((src[row + xm] ushr 16) and 0xFF), ((src[row + xm] ushr 8) and 0xFF), (src[row + xm] and 0xFF))
                        val lr = lum01(((src[row + xp] ushr 16) and 0xFF), ((src[row + xp] ushr 8) and 0xFF), (src[row + xp] and 0xFF))
                        val lu = lum01(((src[ym * w + x] ushr 16) and 0xFF), ((src[ym * w + x] ushr 8) and 0xFF), (src[ym * w + x] and 0xFF))
                        val ld = lum01(((src[yp * w + x] ushr 16) and 0xFF), ((src[yp * w + x] ushr 8) and 0xFF), (src[yp * w + x] and 0xFF))
                        val slope = ((ll - lr) * lx + (lu - ld) * ly) * bevelAmt * 0.42f
                        val r = clamp(Math.round(Color.red(mapped) + slope * 255f), 0, 255)
                        val g = clamp(Math.round(Color.green(mapped) + slope * 255f), 0, 255)
                        val b = clamp(Math.round(Color.blue(mapped) + slope * 255f), 0, 255)
                        mapped = Color.rgb(r, g, b)
                    }
                    dst[idx] = ((a shl 24) or (mapped and 0x00FFFFFF))
                }
            }
            return true
        }

        /** Pure-RGB bilinear sample falling back cleanly when any contributing pixel has alpha < 96. */
        private fun sampleBilinearRgb(
            src: IntArray, w: Int, h: Int,
            fx: Float, fy: Float, fallbackPx: Int, outRgb: FloatArray,
        ) {
            val cfx = clampf(fx, 0f, (w - 1).toFloat())
            val cfy = clampf(fy, 0f, (h - 1).toFloat())
            val x0 = cfx.toInt()
            val y0 = cfy.toInt()
            val x1 = if (x0 + 1 < w) x0 + 1 else x0
            val y1 = if (y0 + 1 < h) y0 + 1 else y0
            val p00 = src[y0 * w + x0]
            val p10 = src[y0 * w + x1]
            val p01 = src[y1 * w + x0]
            val p11 = src[y1 * w + x1]
            if (((p00 ushr 24) and 0xFF) < 96 ||
                ((p10 ushr 24) and 0xFF) < 96 ||
                ((p01 ushr 24) and 0xFF) < 96 ||
                ((p11 ushr 24) and 0xFF) < 96) {
                outRgb[0] = ((fallbackPx ushr 16) and 0xFF) / 255f
                outRgb[1] = ((fallbackPx ushr 8) and 0xFF) / 255f
                outRgb[2] = (fallbackPx and 0xFF) / 255f
                return
            }
            val tx = cfx - x0
            val ty = cfy - y0
            val itx = 1f - tx
            val ity = 1f - ty
            val w00 = itx * ity
            val w10 = tx * ity
            val w01 = itx * ty
            val w11 = tx * ty
            outRgb[0] = (((p00 ushr 16) and 0xFF) * w00 +
                ((p10 ushr 16) and 0xFF) * w10 +
                ((p01 ushr 16) and 0xFF) * w01 +
                ((p11 ushr 16) and 0xFF) * w11) / 255f
            outRgb[1] = (((p00 ushr 8) and 0xFF) * w00 +
                ((p10 ushr 8) and 0xFF) * w10 +
                ((p01 ushr 8) and 0xFF) * w01 +
                ((p11 ushr 8) and 0xFF) * w11) / 255f
            outRgb[2] = ((p00 and 0xFF) * w00 +
                (p10 and 0xFF) * w10 +
                (p01 and 0xFF) * w01 +
                (p11 and 0xFF) * w11) / 255f
        }

        /**
         * 7) FG_LIQUID_GLASS: optical iOS 26 liquid glass using pure RGB math.
         * Synthesizes 2D-SDF meniscus refraction + micro chromatic dispersion, Sobel internal layered-glass
         * ridges, opposing-corner dual specular rim arcs, dome sheen, and 4 modes:
         * original layered / clear light / clear dark / tinted glass.
         * fgTint: glass translucency & perimeter refraction strength.
         * fgEmboss: opposing specular rim, prismatic lip & internal ridge intensity.
         * lightAngle: directional key light matching IconForegroundPipeline.lightVector (315 deg = top-left).
         */
        @JvmStatic
        fun applyLiquidGlassPixels(
            src: IntArray, dst: IntArray, w: Int, h: Int,
            tone: IconTone, lightAngle: Int, cancelled: BooleanSupplier?,
        ): Boolean {
            val len = w * h
            val sc = SCRATCH.get()!!
            val sdf = computeInteriorSdf(src, w, h, sc)
            val height = sc.ensureF1(len)
            val srcLum = sc.ensureF2(len)

            val refractNorm = clamp(tone.fgTint, 0, 100) / 100f
            val rimNorm = clamp(tone.fgEmboss, 0, 100) / 100f
            val minDim = Math.min(w, h).toFloat()
            val bevelRadius = Math.max(3.5f, minDim * (0.050f + 0.035f * refractNorm))

            // Light vector matching IconForegroundPipeline.lightVector(lightAngle): 315° -> (-0.707, -0.707)
            val rad = Math.toRadians(lightAngle.toDouble())
            val lx = Math.sin(rad).toFloat()
            val ly = (-Math.cos(rad)).toFloat()

            // Single pass: meniscus heightmap, luminance buffer & opaque bounding box
            var x0 = w
            var x1 = -1
            var y0 = h
            var y1 = -1
            var opaqueCount = 0
            var darkCount = 0
            for (y in 0 until h) {
                if (cancelled(cancelled, y)) return false
                val row = y * w
                for (x in 0 until w) {
                    val idx = row + x
                    val u = clampf(sdf[idx] / bevelRadius, 0f, 1f)
                    val inv = 1f - u
                    height[idx] = Math.sqrt(Math.max(0f, 1f - inv * inv).toDouble()).toFloat()
                    val px = src[idx]
                    val a = (px ushr 24) and 0xFF
                    if (a > 0) {
                        val lum = lum01((px ushr 16) and 0xFF, (px ushr 8) and 0xFF, px and 0xFF)
                        srcLum[idx] = lum
                        if (a > 120) {
                            opaqueCount++
                            if (lum < 0.22f) darkCount++
                            if (x < x0) x0 = x
                            if (x > x1) x1 = x
                            if (y < y0) y0 = y
                            if (y > y1) y1 = y
                        }
                    } else {
                        srcLum[idx] = 0f
                    }
                }
            }
            val darkRatio = if (opaqueCount > 0) darkCount.toFloat() / opaqueCount else 0f
            val darkDetailWeight = clampf((0.40f - darkRatio) / 0.25f, 0f, 1f)
            if (x1 <= x0 || y1 <= y0) {
                System.arraycopy(src, 0, dst, 0, len)
                return true
            }

            val bw = (x1 - x0).toFloat()
            val bh = (y1 - y0).toFloat()
            val cx = (x0 + x1) * 0.5f
            val cy = (y0 + y1) * 0.5f

            // Sample outer inset ring (10%..18% inside bounding box) to detect card vs shaped icon & border color
            val step = Math.max(1, Math.min(x1 - x0, y1 - y0) / 28)
            val ixOuter = Math.round(bw * 0.10f)
            val ixInner = Math.round(bw * 0.18f)
            val iyOuter = Math.round(bh * 0.10f)
            val iyInner = Math.round(bh * 0.18f)
            var ringTotal = 0
            var ringOpaque = 0
            val sampleCap = Math.max(16, (((x1 - x0) / step) + 2) * (((y1 - y0) / step) + 2))
            val srArr = IntArray(sampleCap)
            val sgArr = IntArray(sampleCap)
            val sbArr = IntArray(sampleCap)
            var sy = y0 + iyOuter
            while (sy <= y1 - iyOuter) {
                var sx = x0 + ixOuter
                while (sx <= x1 - ixOuter) {
                    val inTop = sy <= y0 + iyInner
                    val inBot = sy >= y1 - iyInner
                    val inLeft = sx <= x0 + ixInner
                    val inRight = sx >= x1 - ixInner
                    if (inTop || inBot || inLeft || inRight) {
                        ringTotal++
                        val sp = src[sy * w + sx]
                        if (((sp ushr 24) and 0xFF) > 180 && ringOpaque < sampleCap) {
                            srArr[ringOpaque] = (sp ushr 16) and 0xFF
                            sgArr[ringOpaque] = (sp ushr 8) and 0xFF
                            sbArr[ringOpaque] = sp and 0xFF
                            ringOpaque++
                        }
                    }
                    sx += step
                }
                sy += step
            }
            val borderOpaqueRatio = if (ringTotal > 0) ringOpaque.toFloat() / ringTotal else 0f
            val c1x = clamp(x0 + Math.round(bw * 0.14f), 0, w - 1)
            val c2x = clamp(x1 - Math.round(bw * 0.14f), 0, w - 1)
            val c1y = clamp(y0 + Math.round(bh * 0.14f), 0, h - 1)
            val c2y = clamp(y1 - Math.round(bh * 0.14f), 0, h - 1)
            val cornersOpaque =
                (if (((src[c1y * w + c1x] ushr 24) and 0xFF) > 180) 1 else 0) +
                (if (((src[c1y * w + c2x] ushr 24) and 0xFF) > 180) 1 else 0) +
                (if (((src[c2y * w + c1x] ushr 24) and 0xFF) > 180) 1 else 0) +
                (if (((src[c2y * w + c2x] ushr 24) and 0xFF) > 180) 1 else 0)
            val isCardIcon = borderOpaqueRatio > 0.85f && cornersOpaque == 4 &&
                bw >= w * 0.60f && bh >= h * 0.60f
            var bgR = 0.5f
            var bgG = 0.5f
            var bgB = 0.5f
            if (ringOpaque > 0) {
                Arrays.sort(srArr, 0, ringOpaque)
                Arrays.sort(sgArr, 0, ringOpaque)
                Arrays.sort(sbArr, 0, ringOpaque)
                val mid = ringOpaque / 2
                bgR = srArr[mid] / 255f
                bgG = sgArr[mid] / 255f
                bgB = sbArr[mid] / 255f
            }

            // Classify material mode (pure RGB, zero HSV calls for host unit-test compatibility)
            val customMode = tone.colorHarmony == IconTone.HARMONY_WALLPAPER
            val pr = Color.red(tone.fgCustomColor) / 255f
            val pg = Color.green(tone.fgCustomColor) / 255f
            val pb = Color.blue(tone.fgCustomColor) / 255f
            val sr = Color.red(tone.fgSecondaryColor) / 255f
            val sg = Color.green(tone.fgSecondaryColor) / 255f
            val sb = Color.blue(tone.fgSecondaryColor) / 255f
            val pLum = 0.299f * pr + 0.587f * pg + 0.114f * pb
            val pMax = Math.max(pr, Math.max(pg, pb))
            val pMin = Math.min(pr, Math.min(pg, pb))
            val pSat = if (pMax > 0.001f) (pMax - pMin) / pMax else 0f
            val mode = when {
                !customMode -> 0 // Original Layered Glass
                pLum >= 0.78f && pSat <= 0.22f -> 1 // iOS 26 Clear Light
                pLum <= 0.24f && pSat <= 0.50f -> 2 // iOS 26 Clear Dark
                else -> 3 // iOS 26 Tinted Liquid Glass
            }

            val rimPeak = Math.max(0.8f, minDim * 0.008f)
            val rimSigma = Math.max(0.85f, minDim * 0.010f)
            val rimStrength = 0.28f + 0.88f * rimNorm
            val borderSuppress = Math.max(2, Math.round(minDim * 0.025f))
            val rgbR = FloatArray(3)
            val rgbG = FloatArray(3)
            val rgbB = FloatArray(3)

            for (y in 0 until h) {
                if (cancelled(cancelled, y)) return false
                val ym = if (y > 0) y - 1 else 0
                val yp = if (y < h - 1) y + 1 else h - 1
                val row = y * w
                val nyPos = (y - cy) / Math.max(1f, bh * 0.5f)
                val tyDiag = clampf((y - y0) / Math.max(1f, bh), 0f, 1f)
                for (x in 0 until w) {
                    val idx = row + x
                    val px = src[idx]
                    val a = (px ushr 24) and 0xFF
                    if (a == 0) {
                        dst[idx] = 0
                        continue
                    }
                    val xm = if (x > 0) x - 1 else 0
                    val xp = if (x < w - 1) x + 1 else w - 1
                    val d = sdf[idx]
                    val meniscus = 1f - clampf(d / bevelRadius, 0f, 1f)

                    // 2D meniscus normal pointing OUTWARD toward silhouette edge
                    val dx = (height[row + xp] - height[row + xm]) * 2.25f
                    val dy = (height[yp * w + x] - height[ym * w + x]) * 2.25f
                    var nx = -dx
                    var ny = -dy
                    var nz = 1.35f
                    val nLen = Math.sqrt((nx * nx + ny * ny + nz * nz).toDouble()).toFloat()
                    nx /= nLen
                    ny /= nLen
                    nz /= nLen

                    // Crisp subtle iOS 27 edge lensing + micro chromatic dispersion (zero gummy distortion)
                    val refractPx = minDim * (0.008f + 0.022f * refractNorm) * meniscus * meniscus
                    val rx = x - nx * refractPx
                    val ry = y - ny * refractPx
                    val dispPx = refractPx * (0.14f + 0.14f * rimNorm)
                    sampleBilinearRgb(src, w, h, rx - nx * dispPx, ry - ny * dispPx, px, rgbR)
                    sampleBilinearRgb(src, w, h, rx, ry, px, rgbG)
                    sampleBilinearRgb(src, w, h, rx + nx * dispPx, ry + ny * dispPx, px, rgbB)
                    var refR = rgbR[0]
                    var refG = rgbG[1]
                    var refB = rgbB[2]
                    val refLum = 0.299f * refR + 0.587f * refG + 0.114f * refB

                    // Internal layered-glass Sobel ridges (only when all 8 neighbors are opaque >= 96)
                    var edgeMag = 0f
                    var ridgeSpec = 0f
                    var ridgeShade = 0f
                    if (x > 0 && x < w - 1 && y > 0 && y < h - 1) {
                        val iTL = ym * w + xm
                        val iTC = ym * w + x
                        val iTR = ym * w + xp
                        val iML = row + xm
                        val iMR = row + xp
                        val iBL = yp * w + xm
                        val iBC = yp * w + x
                        val iBR = yp * w + xp
                        if (((src[iTL] ushr 24) and 0xFF) >= 96 &&
                            ((src[iTC] ushr 24) and 0xFF) >= 96 &&
                            ((src[iTR] ushr 24) and 0xFF) >= 96 &&
                            ((src[iML] ushr 24) and 0xFF) >= 96 &&
                            ((src[iMR] ushr 24) and 0xFF) >= 96 &&
                            ((src[iBL] ushr 24) and 0xFF) >= 96 &&
                            ((src[iBC] ushr 24) and 0xFF) >= 96 &&
                            ((src[iBR] ushr 24) and 0xFF) >= 96) {
                            val lTL = srcLum[iTL]
                            val lTC = srcLum[iTC]
                            val lTR = srcLum[iTR]
                            val lML = srcLum[iML]
                            val lMR = srcLum[iMR]
                            val lBL = srcLum[iBL]
                            val lBC = srcLum[iBC]
                            val lBR = srcLum[iBR]
                            val gx = -lTL + lTR - 2f * lML + 2f * lMR - lBL + lBR
                            val gy = -lTL - 2f * lTC - lTR + lBL + 2f * lBC + lBR
                            edgeMag = clampf(Math.sqrt((gx * gx + gy * gy).toDouble()).toFloat() * 0.95f, 0f, 1f)
                            val ridgeLight = gx * lx + gy * ly
                            ridgeSpec = clampf(ridgeLight * 1.9f, 0f, 1f) * (0.24f + 0.44f * rimNorm)
                            ridgeShade = clampf(-ridgeLight * 1.4f, 0f, 1f) * (0.14f + 0.22f * rimNorm)
                        }
                    }

                    // Dual-opposing specular rim arcs (key light corner + opposite caustic bounce)
                    val xyLen = Math.sqrt((nx * nx + ny * ny).toDouble()).toFloat()
                    val edgePresent = clampf(xyLen * 2.5f, 0f, 1f)
                    val invXY = if (xyLen > 1e-4f) 1f / xyLen else 0f
                    val enx = nx * invXY
                    val eny = ny * invXY
                    val align = (enx * lx + eny * ly) * edgePresent
                    val keyArc = Math.pow(Math.max(0f, align).toDouble(), 2.6).toFloat()
                    val bounceArc = Math.pow(Math.max(0f, -align).toDouble(), 3.0).toFloat() * 0.74f
                    val diffLip = (d - rimPeak) / rimSigma
                    val outerLip = Math.exp((-diffLip * diffLip).toDouble()).toFloat()
                    val innerBevel = Math.pow(meniscus.toDouble(), 3.2).toFloat()
                    val rimKey = (outerLip * (0.03f + 0.98f * keyArc) + innerBevel * (0.18f * keyArc)) * rimStrength
                    val rimBounce = (outerLip * (0.02f + 0.68f * bounceArc) + innerBevel * (0.12f * bounceArc)) * rimStrength
                    val rimTotal = rimKey + rimBounce

                    // Symbol vs slab separation mask
                    var symbolMask: Float
                    if (isCardIcon) {
                        val bdr = refR - bgR
                        val bdg = refG - bgG
                        val bdb = refB - bgB
                        val bgDist = Math.sqrt((bdr * bdr + bdg * bdg + bdb * bdb).toDouble()).toFloat()
                        symbolMask = clampf((bgDist - 0.10f) / 0.22f, 0f, 1f)
                        if (d < borderSuppress) symbolMask = 0f
                    } else {
                        symbolMask = clampf(edgeMag * 0.72f + Math.abs(refLum - 0.5f) * 0.55f, 0f, 1f)
                    }

                    // Micro color split on opposing specular arcs: cool-white key + ice-lavender bounce
                    val specR = rimKey * 0.94f + rimBounce * 0.96f
                    val specG = rimKey * 0.98f + rimBounce * 0.95f
                    val specB = rimKey * 1.00f + rimBounce * 1.00f

                    val origA = a / 255f
                    val refMax = Math.max(refR, Math.max(refG, refB))
                    val glassVal = clampf(refLum * 0.52f + refMax * 0.48f, 0f, 1f)
                    var outR: Float
                    var outG: Float
                    var outB: Float
                    var outA: Float

                    when (mode) {
                        1 -> {
                            val rimLift = clampf(rimTotal * 0.90f + ridgeSpec * 0.55f + edgeMag * 0.32f, 0f, 1f)
                            if (!isCardIcon) {
                                // iOS 27 Clear Light: crisp luminous snow-white layered crystal + preserved dark cutouts
                                // Preserve small dark cutouts (e.g., eyes) without muddying dark-dominant silhouettes (e.g., Douyin note)
                                val rawDetail = if (refLum < 0.22f) (0.58f + 1.90f * refLum) else 1f
                                val detailMul = 1f - (1f - rawDetail) * darkDetailWeight
                                val quietEdge = outerLip * clampf(1f - keyArc * 1.1f - bounceArc * 0.9f, 0f, 1f)
                                val edgeShade = 1f - quietEdge * 0.08f
                                val whiteness = 0.91f + 0.09f * clampf(glassVal * 0.85f + 0.15f, 0f, 1f)
                                val shade = (1f - ridgeShade * 0.24f) * edgeShade * detailMul
                                val baseR = whiteness * 0.97f * shade
                                val baseG = whiteness * 0.985f * shade
                                val baseB = whiteness * shade
                                val addWhite = ridgeSpec * 0.45f
                                outR = baseR + addWhite + specR * 0.58f
                                outG = baseG + addWhite + specG * 0.58f
                                outB = baseB + addWhite + specB * 0.58f
                                val layerProm = clampf(glassVal * 0.62f + edgeMag * 0.55f + 0.26f, 0f, 1f)
                                val frostFill = 1f - refractNorm
                                val bodyA = clampf((0.76f + 0.22f * frostFill) * (0.68f + 0.32f * layerProm) + 0.10f * edgeMag, 0.52f, 0.98f)
                                outA = origA * (bodyA + (Math.max(bodyA, 0.96f + 0.04f * rimLift) - bodyA) * rimLift)
                            } else {
                                // Clear Light card: airy crystal slab + pure bright frosted white symbol + crisp razor rim
                                val slabR = 0.72f + 0.10f * refLum
                                val slabG = 0.75f + 0.10f * refLum
                                val slabB = 0.82f + 0.08f * refLum
                                val symShade = 1f - ridgeShade * 0.36f
                                val symR = 0.96f * symShade
                                val symG = 0.98f * symShade
                                val symB = 1.00f * symShade
                                val baseR = slabR * (1f - symbolMask) + symR * symbolMask
                                val baseG = slabG * (1f - symbolMask) + symG * symbolMask
                                val baseB = slabB * (1f - symbolMask) + symB * symbolMask
                                val addWhite = ridgeSpec * 0.65f
                                outR = baseR * (1f - ridgeShade * 0.18f) + addWhite + specR
                                outG = baseG * (1f - ridgeShade * 0.18f) + addWhite + specG
                                outB = baseB * (1f - ridgeShade * 0.18f) + addWhite + specB
                                val slabA = 0.46f + 0.18f * (1f - refractNorm)
                                val symA = 0.92f + 0.08f * clampf(edgeMag + 0.4f, 0f, 1f)
                                val bodyA = slabA * (1f - symbolMask) + symA * symbolMask
                                outA = origA * (bodyA + (Math.max(bodyA, 0.95f + 0.05f * rimLift) - bodyA) * rimLift)
                            }
                        }
                        2 -> {
                            val rimLift = clampf(rimTotal * 0.92f + ridgeSpec * 0.58f + edgeMag * 0.34f, 0f, 1f)
                            if (!isCardIcon) {
                                // iOS 27 Clear Dark: glass-wall crystal over jet obsidian (hollow translucent body + bright platinum lip)
                                val toneScale = 0.64f + 0.36f * glassVal
                                val edgeBoost = clampf(outerLip * 0.92f + ridgeSpec * 0.70f, 0f, 1f)
                                val baseR = sr * toneScale * (1f - edgeBoost) + edgeBoost
                                val baseG = sg * toneScale * (1f - edgeBoost) + edgeBoost
                                val baseB = sb * toneScale * (1f - edgeBoost) + edgeBoost
                                val addWhite = ridgeSpec * 0.72f
                                outR = baseR * (1f - ridgeShade * 0.42f) + addWhite + specR
                                outG = baseG * (1f - ridgeShade * 0.42f) + addWhite + specG
                                outB = baseB * (1f - ridgeShade * 0.42f) + addWhite + specB
                                val bodyA = clampf((0.56f + 0.24f * glassVal + 0.22f * edgeMag) * (1f - 0.14f * refractNorm), 0.46f, 0.92f)
                                outA = origA * (bodyA + (Math.max(bodyA, 0.96f + 0.04f * rimLift) - bodyA) * rimLift)
                            } else {
                                // Clear Dark card: deep jet-obsidian translucent slab + luminous white-platinum symbol
                                val slabR = 0.043f + 0.04f * refLum
                                val slabG = 0.059f + 0.04f * refLum
                                val slabB = 0.090f + 0.05f * refLum
                                val symTone = 0.72f + 0.28f * clampf(refLum * 0.7f + 0.35f, 0f, 1f)
                                val symR = sr * symTone
                                val symG = sg * symTone
                                val symB = sb * symTone
                                val baseR = slabR * (1f - symbolMask) + symR * symbolMask
                                val baseG = slabG * (1f - symbolMask) + symG * symbolMask
                                val baseB = slabB * (1f - symbolMask) + symB * symbolMask
                                val addWhite = ridgeSpec * 0.70f
                                outR = baseR * (1f - ridgeShade * 0.45f) + addWhite + specR
                                outG = baseG * (1f - ridgeShade * 0.45f) + addWhite + specG
                                outB = baseB * (1f - ridgeShade * 0.45f) + addWhite + specB
                                val slabA = 0.58f + 0.18f * (1f - refractNorm)
                                val symA = 0.92f + 0.08f * clampf(edgeMag + 0.4f, 0f, 1f)
                                val bodyA = slabA * (1f - symbolMask) + symA * symbolMask
                                outA = origA * (bodyA + (Math.max(bodyA, 0.95f + 0.05f * rimLift) - bodyA) * rimLift)
                            }
                        }
                        3 -> {
                            // iOS 27 Tinted Crystal: vibrant high-chroma luminous crystal + razor bright white-tinted rim
                            val txDiag = clampf((x - x0) / Math.max(1f, bw), 0f, 1f)
                            val tDiag = clampf((txDiag + tyDiag) * 0.5f, 0f, 1f)
                            val tr = pr * (1f - tDiag) + sr * tDiag
                            val tg = pg * (1f - tDiag) + sg * tDiag
                            val tb = pb * (1f - tDiag) + sb * tDiag
                            val rimLift = clampf(rimTotal * 0.90f + ridgeSpec * 0.55f + edgeMag * 0.30f, 0f, 1f)
                            if (!isCardIcon) {
                                val lift = 0.48f + 0.52f * glassVal
                                val hiMix = clampf(0.14f + 0.34f * glassVal + outerLip * 0.40f, 0.14f, 0.76f)
                                val baseR = tr * lift * (1f - hiMix) + (tr * 0.34f + 0.66f) * hiMix
                                val baseG = tg * lift * (1f - hiMix) + (tg * 0.34f + 0.66f) * hiMix
                                val baseB = tb * lift * (1f - hiMix) + (tb * 0.34f + 0.66f) * hiMix
                                val addScale = ridgeSpec * 0.68f
                                outR = baseR * (1f - ridgeShade * 0.36f) + addScale * (0.68f + 0.32f * tr) + specR
                                outG = baseG * (1f - ridgeShade * 0.36f) + addScale * (0.68f + 0.32f * tg) + specG
                                outB = baseB * (1f - ridgeShade * 0.36f) + addScale * (0.68f + 0.32f * tb) + specB
                                val bodyA = clampf((0.64f + 0.22f * glassVal + 0.18f * edgeMag) * (1f - 0.14f * refractNorm), 0.54f, 0.94f)
                                outA = origA * (bodyA + (Math.max(bodyA, 0.96f + 0.04f * rimLift) - bodyA) * rimLift)
                            } else {
                                val depth = 0.28f + 0.64f * refLum
                                val slabR = tr * depth * 0.38f
                                val slabG = tg * depth * 0.38f
                                val slabB = tb * depth * 0.38f
                                val symMix = clampf(0.28f + 0.38f * refLum, 0f, 0.72f)
                                val symR = tr * (1f - symMix) + symMix
                                val symG = tg * (1f - symMix) + symMix
                                val symB = tb * (1f - symMix) + symMix
                                val baseR = slabR * (1f - symbolMask) + symR * symbolMask
                                val baseG = slabG * (1f - symbolMask) + symG * symbolMask
                                val baseB = slabB * (1f - symbolMask) + symB * symbolMask
                                val addScale = ridgeSpec * 0.65f
                                outR = baseR * (1f - ridgeShade * 0.42f) + addScale * (0.72f + 0.28f * tr) + specR
                                outG = baseG * (1f - ridgeShade * 0.42f) + addScale * (0.72f + 0.28f * tg) + specG
                                outB = baseB * (1f - ridgeShade * 0.42f) + addScale * (0.72f + 0.28f * tb) + specB
                                val slabA = 0.60f + 0.18f * (1f - refractNorm)
                                val symA = 0.92f + 0.08f * clampf(edgeMag + 0.4f, 0f, 1f)
                                val bodyA = slabA * (1f - symbolMask) + symA * symbolMask
                                outA = origA * (bodyA + (Math.max(bodyA, 0.95f + 0.05f * rimLift) - bodyA) * rimLift)
                            }
                        }
                        else -> {
                            // iOS 27 Original Layered Glass: vivid jewel saturation + micro contrast + crisp perimeter lip (zero face fog)
                            val satLift = 1.12f
                            refR = clampf(refLum + (refR - refLum) * satLift, 0f, 1f)
                            refG = clampf(refLum + (refG - refLum) * satLift, 0f, 1f)
                            refB = clampf(refLum + (refB - refLum) * satLift, 0f, 1f)
                            // Gentle S-curve micro-contrast for punchy crystal clarity
                            refR = clampf((refR - 0.5f) * 1.06f + 0.5f, 0f, 1f)
                            refG = clampf((refG - 0.5f) * 1.06f + 0.5f, 0f, 1f)
                            refB = clampf((refB - 0.5f) * 1.06f + 0.5f, 0f, 1f)
                            val shadeMul = 1f - ridgeShade * 0.24f
                            val addWhite = ridgeSpec * 0.26f
                            outR = refR * shadeMul + addWhite + specR * 0.72f
                            outG = refG * shadeMul + addWhite + specG * 0.72f
                            outB = refB * shadeMul + addWhite + specB * 0.72f
                            val flatness = 1f - clampf(symbolMask * 0.7f + edgeMag * 0.6f, 0f, 1f)
                            val baseAlphaMul = 1f - 0.16f * refractNorm * flatness * (1f - outerLip)
                            val liftBack = clampf(rimTotal * 0.85f + ridgeSpec * 0.5f, 0f, 1f)
                            outA = origA * (baseAlphaMul + (1f - baseAlphaMul) * liftBack)
                        }
                    }

                    val ia = clamp(Math.round(outA * 255f), 0, 255)
                    val ir = clamp(Math.round(outR * 255f), 0, 255)
                    val ig = clamp(Math.round(outG * 255f), 0, 255)
                    val ib = clamp(Math.round(outB * 255f), 0, 255)
                    dst[idx] = ((((ia shl 24) or (ir shl 16)) or (ig shl 8)) or ib)
                }
            }
            return true
        }

        // 8 curated high-chroma neon gradient palettes for FG_NEON_GLASS (no muddy/grey randoms).
        private val NEON_PALETTES: Array<IntArray> = arrayOf(
            intArrayOf(0xFFFFCA34.toInt(), 0xFFFF566C.toInt(), 0xFFBA4EFF.toInt(), 0xFF2AC6FF.toInt(), 0xFF44F5A6.toInt()),
            intArrayOf(0xFF38EEFF.toInt(), 0xFF7080FF.toInt(), 0xFFF258FF.toInt()),
            intArrayOf(0xFFFFDC4A.toInt(), 0xFFFF7656.toInt(), 0xFFF23EA8.toInt(), 0xFF9452FF.toInt()),
            intArrayOf(0xFFA8F8FF.toInt(), 0xFF36B2FF.toInt(), 0xFF4E66FF.toInt()),
            intArrayOf(0xFFFF44A8.toInt(), 0xFFA848FF.toInt(), 0xFF407AFF.toInt()),
            intArrayOf(0xFFA2FF52.toInt(), 0xFF2EEEAC.toInt(), 0xFF2CC4FF.toInt()),
            intArrayOf(0xFFFFEC62.toInt(), 0xFFFF9430.toInt(), 0xFFFF4868.toInt()),
            intArrayOf(0xFFFF92CE.toInt(), 0xFFB086FF.toInt(), 0xFF5CE0FF.toInt()),
        )

        private const val NEON_RAINBOW_START = 0xFFFFCA34.toInt()
        private const val NEON_RAINBOW_END = 0xFF44F5A6.toInt()

        private fun rgbToHsvPure(argb: Int, out: FloatArray) {
            val r = ((argb ushr 16) and 0xFF) / 255f
            val g = ((argb ushr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            val maxC = Math.max(r, Math.max(g, b))
            val minC = Math.min(r, Math.min(g, b))
            val delta = maxC - minC
            var h = 0f
            if (delta > 1e-5f) {
                h = when (maxC) {
                    r -> ((g - b) / delta) % 6f
                    g -> ((b - r) / delta) + 2f
                    else -> ((r - g) / delta) + 4f
                } * 60f
                if (h < 0f) h += 360f
            }
            val s = if (maxC <= 1e-5f) 0f else clampf(delta / maxC, 0f, 1f)
            out[0] = h
            out[1] = s
            out[2] = maxC
        }

        private fun hsvToRgbPure(hRaw: Float, sRaw: Float, vRaw: Float): Int {
            var h = hRaw % 360f
            if (h < 0f) h += 360f
            val s = clampf(sRaw, 0f, 1f)
            val v = clampf(vRaw, 0f, 1f)
            val c = v * s
            val x = c * (1f - Math.abs((h / 60f) % 2f - 1f))
            val m = v - c
            val r1: Float
            val g1: Float
            val b1: Float
            when {
                h < 60f -> { r1 = c; g1 = x; b1 = 0f }
                h < 120f -> { r1 = x; g1 = c; b1 = 0f }
                h < 180f -> { r1 = 0f; g1 = c; b1 = x }
                h < 240f -> { r1 = 0f; g1 = x; b1 = c }
                h < 300f -> { r1 = x; g1 = 0f; b1 = c }
                else -> { r1 = c; g1 = 0f; b1 = x }
            }
            val r = clamp(Math.round((r1 + m) * 255f), 0, 255)
            val g = clamp(Math.round((g1 + m) * 255f), 0, 255)
            val b = clamp(Math.round((b1 + m) * 255f), 0, 255)
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        private fun computeNeonFingerprint(src: IntArray, w: Int, h: Int, seed: Int): Int {
            var hash = -0x7ee3623b xor (seed * 16777619)
            val stepY = Math.max(1, h / 12)
            val stepX = Math.max(1, w / 12)
            var y = stepY / 2
            while (y < h) {
                val row = y * w
                var x = stepX / 2
                while (x < w) {
                    val px = src[row + x]
                    val a = (px ushr 24) and 0xFF
                    if (a > 24) {
                        val lum = Math.round(lum01((px ushr 16) and 0xFF, (px ushr 8) and 0xFF, px and 0xFF) * 31f)
                        hash = hash xor (((x * 31 + y) shl 5) + lum)
                        hash *= 16777619
                    }
                    x += stepX
                }
                y += stepY
            }
            return hash and 0x7FFFFFFF
        }

        private fun sampleGradientStop(stops: IntArray, tRaw: Float, outRgb: FloatArray) {
            val t = clampf(tRaw, 0f, 1f)
            val n = stops.size
            if (n <= 1) {
                val c = if (n == 1) stops[0] else 0xFF38EEFF.toInt()
                outRgb[0] = ((c ushr 16) and 0xFF) / 255f
                outRgb[1] = ((c ushr 8) and 0xFF) / 255f
                outRgb[2] = (c and 0xFF) / 255f
                return
            }
            val pos = t * (n - 1)
            val idx0 = Math.min(n - 2, pos.toInt())
            val lt = pos - idx0
            val c0 = stops[idx0]
            val c1 = stops[idx0 + 1]
            val r0 = ((c0 ushr 16) and 0xFF) / 255f
            val g0 = ((c0 ushr 8) and 0xFF) / 255f
            val b0 = (c0 and 0xFF) / 255f
            val r1 = ((c1 ushr 16) and 0xFF) / 255f
            val g1 = ((c1 ushr 8) and 0xFF) / 255f
            val b1 = (c1 and 0xFF) / 255f
            outRgb[0] = r0 + (r1 - r0) * lt
            outRgb[1] = g0 + (g1 - g0) * lt
            outRgb[2] = b0 + (b1 - b0) * lt
        }

        /**
         * 8) FG_NEON_GLASS: dark-obsidian luminous neon glass shader using pure RGB math.
         * Modes via tone.colorHarmony:
         *   HARMONY_NONE (0)       -> Brand-color-derived neon flow (falls back to curated palettes if neutral)
         *   HARMONY_NEON_VAPOR (10)-> Deterministic curated random mix seeded by fgLightAngle
         *   HARMONY_WALLPAPER (5)  -> Fixed gradient (rainbow sentinel or fgCustomColor -> fgSecondaryColor)
         *   HARMONY_CYBER_COOL (4) -> Multi-color brand glow preserving original hues (fallback to brand flow if neutral)
         */
        @JvmStatic
        fun applyNeonGlassPixels(
            src: IntArray, dst: IntArray, w: Int, h: Int,
            tone: IconTone, lightAngle: Int, cancelled: BooleanSupplier?,
        ): Boolean {
            val len = w * h
            val tintNorm = clamp(tone.fgTint, 0, 100) / 100f
            val rimNorm = clamp(tone.fgEmboss, 0, 100) / 100f
            val hsv = FloatArray(3)
            val lums = FloatArray(Math.min(len, 4096))
            var lumCount = 0
            val stride = Math.max(1, len / 4096)

            var visCount = 0
            var satCount = 0
            var darkCount = 0
            var hueCos = 0.0
            var hueSin = 0.0
            var satWeightSum = 0.0
            var x0 = w
            var x1 = -1
            var y0 = h
            var y1 = -1

            for (y in 0 until h) {
                if (cancelled(cancelled, y)) return false
                val row = y * w
                for (x in 0 until w) {
                    val idx = row + x
                    val px = src[idx]
                    val a = (px ushr 24) and 0xFF
                    if (a <= 32) continue
                    visCount++
                    if (x < x0) x0 = x
                    if (x > x1) x1 = x
                    if (y < y0) y0 = y
                    if (y > y1) y1 = y
                    val lum = lum01((px ushr 16) and 0xFF, (px ushr 8) and 0xFF, px and 0xFF)
                    if (lum < 0.35f) darkCount++
                    if (idx % stride == 0 && lumCount < lums.size) lums[lumCount++] = lum
                    rgbToHsvPure(px, hsv)
                    if (hsv[1] >= 0.24f && hsv[2] >= 0.22f) {
                        satCount++
                        val wt = (hsv[1] * hsv[2]).toDouble()
                        val rad = Math.toRadians(hsv[0].toDouble())
                        hueCos += Math.cos(rad) * wt
                        hueSin += Math.sin(rad) * wt
                        satWeightSum += wt
                    }
                }
            }
            if (visCount == 0 || x1 < x0 || y1 < y0) {
                System.arraycopy(src, 0, dst, 0, len)
                return true
            }

            Arrays.sort(lums, 0, lumCount)
            val p10 = if (lumCount > 0) lums[(lumCount * 0.10f).toInt().coerceIn(0, lumCount - 1)] else 0.1f
            val p50 = if (lumCount > 0) lums[lumCount / 2] else 0.5f
            val p90 = if (lumCount > 0) lums[(lumCount * 0.90f).toInt().coerceIn(0, lumCount - 1)] else 0.9f
            val span = Math.max(0.125f, p90 - p10)
            val darkRatio = darkCount.toFloat() / visCount
            val satRatio = satCount.toFloat() / visCount
            val isPureWhiteLayered = satRatio < 0.06f && p50 >= 0.85f && darkRatio < 0.05f
            val darkDominant = !isPureWhiteLayered && p50 < 0.37f && darkRatio >= 0.42f
            val smallDarkDetail = !isPureWhiteLayered && !darkDominant && darkRatio > 0f && darkRatio <= 0.16f

            val seed = ((lightAngle % 360) + 360) % 360
            val fp = computeNeonFingerprint(src, w, h, seed)
            val brandGlowMode = tone.colorHarmony == IconTone.HARMONY_CYBER_COOL && satRatio >= 0.08f
            val randomMixMode = tone.colorHarmony == IconTone.HARMONY_NEON_VAPOR
            val fixedGradMode = tone.colorHarmony == IconTone.HARMONY_WALLPAPER

            val stops: IntArray
            val gradAngleDeg: Float
            if (fixedGradMode) {
                if (tone.fgCustomColor == NEON_RAINBOW_START && tone.fgSecondaryColor == NEON_RAINBOW_END) {
                    stops = NEON_PALETTES[0]
                    gradAngleDeg = 120f
                } else {
                    val h1 = FloatArray(3)
                    val h2 = FloatArray(3)
                    rgbToHsvPure(tone.fgCustomColor, h1)
                    rgbToHsvPure(tone.fgSecondaryColor, h2)
                    var dh = h2[0] - h1[0]
                    if (dh > 180f) dh -= 360f
                    if (dh < -180f) dh += 360f
                    val mid = hsvToRgbPure(
                        h1[0] + dh * 0.5f,
                        clampf((h1[1] + h2[1]) * 0.5f + 0.08f, 0.58f, 0.94f),
                        clampf((h1[2] + h2[2]) * 0.5f + 0.04f, 0.86f, 1f),
                    )
                    stops = intArrayOf(tone.fgCustomColor, mid, tone.fgSecondaryColor)
                    gradAngleDeg = 132f
                }
            } else if (randomMixMode) {
                val pIdx = fp % NEON_PALETTES.size
                stops = NEON_PALETTES[pIdx]
                gradAngleDeg = 105f + ((fp ushr 4) % 51).toFloat()
            } else {
                // Brand-color-derived neon flow (also fallback for neutral brandGlowMode icons like clear).
                var baseHue = -1f
                if (satWeightSum > 0.5 && satRatio >= 0.06f) {
                    var deg = Math.toDegrees(Math.atan2(hueSin, hueCos)).toFloat()
                    if (deg < 0f) deg += 360f
                    baseHue = deg
                } else if (tone.brandHint != 0) {
                    rgbToHsvPure(tone.brandHint, hsv)
                    if (hsv[1] >= 0.16f) baseHue = hsv[0]
                }
                if (baseHue >= 0f) {
                    val satBase = 0.72f + 0.20f * tintNorm
                    stops = intArrayOf(
                        hsvToRgbPure(baseHue - 26f, clampf(satBase * 0.86f, 0.62f, 0.90f), 1.0f),
                        hsvToRgbPure(baseHue + 6f, clampf(satBase, 0.74f, 0.94f), 0.98f),
                        hsvToRgbPure(baseHue + 36f, clampf(satBase * 0.96f, 0.70f, 0.95f), 0.96f),
                    )
                    gradAngleDeg = 130f
                } else {
                    // Neutral icon with neither original color nor brand hint -> deterministic curated neon palette
                    stops = NEON_PALETTES[fp % NEON_PALETTES.size]
                    gradAngleDeg = 122f
                }
            }

            val rad = Math.toRadians(gradAngleDeg.toDouble())
            val dx = Math.cos(rad).toFloat()
            val dy = Math.sin(rad).toFloat()
            val spanScale = (Math.abs(dx) + Math.abs(dy)) * 0.5f
            val invSpan = 1f / Math.max(1e-4f, spanScale)
            val bw = Math.max(1f, (x1 - x0).toFloat())
            val bh = Math.max(1f, (y1 - y0).toFloat())
            val cx = (x0 + x1) * 0.5f
            val cy = (y0 + y1) * 0.5f
            val gradRgb = FloatArray(3)
            val satBoost = 1.18f + 0.26f * tintNorm
            val coreBoostScale = 0.12f + 0.16f * rimNorm
            val rimAlphaScale = 0.35f + 0.38f * rimNorm

            for (y in 0 until h) {
                if (cancelled(cancelled, y)) return false
                val row = y * w
                val ny = (y - cy) / bh
                val rowUp1 = Math.max(0, y - 1) * w
                val rowUp2 = Math.max(0, y - 2) * w
                for (x in 0 until w) {
                    val idx = row + x
                    val px = src[idx]
                    val a = (px ushr 24) and 0xFF
                    if (a == 0) {
                        dst[idx] = 0
                        continue
                    }
                    val origA = a / 255f
                    var rr = ((px ushr 16) and 0xFF) / 255f
                    var gg = ((px ushr 8) and 0xFF) / 255f
                    var bb = (px and 0xFF) / 255f
                    val lum = lum01((px ushr 16) and 0xFF, (px ushr 8) and 0xFF, px and 0xFF)

                    val outR: Float
                    val outG: Float
                    val outB: Float
                    val outA: Float

                    if (brandGlowMode) {
                        // Preserve multi-color brand hues while lifting dark bodies & boosting neon vibrance.
                        if (lum < 0.45f) {
                            val lift = (0.45f - lum) * 0.80f
                            rr = clampf(rr + lift, 0f, 1f)
                            gg = clampf(gg + lift, 0f, 1f)
                            bb = clampf(bb + lift, 0f, 1f)
                        }
                        val gNew = 0.2126f * rr + 0.7152f * gg + 0.0722f * bb
                        rr = clampf((gNew + (rr - gNew) * satBoost) * 1.12f, 0f, 1f)
                        gg = clampf((gNew + (gg - gNew) * satBoost) * 1.12f, 0f, 1f)
                        bb = clampf((gNew + (bb - gNew) * satBoost) * 1.12f, 0f, 1f)
                        outR = rr
                        outG = gg
                        outB = bb
                        outA = origA
                    } else {
                        val nx = (x - cx) / bw
                        val proj = nx * dx + ny * dy
                        val t = clampf(proj * invSpan * 0.70f + 0.5f, 0f, 1f)
                        sampleGradientStop(stops, t, gradRgb)

                        val effA: Float
                        if (isPureWhiteLayered) {
                            effA = Math.pow(origA.toDouble(), 0.90).toFloat()
                        } else {
                            val rel = clampf((lum - p10) / span, 0f, 1f)
                            if (darkDominant) {
                                val map = if (lum < 0.37f) {
                                    0.90f + 0.10f * (1f - lum / 0.37f)
                                } else {
                                    0.56f + 0.30f * (1f - rel)
                                }
                                effA = origA * clampf(map, 0.56f, 1f)
                            } else {
                                val sm = rel * rel * (3f - 2f * rel)
                                var layerW = (0.58f - 0.10f * tintNorm) + (0.42f + 0.10f * tintNorm) * sm
                                if (smallDarkDetail && lum < 0.38f) {
                                    val cRaw = clampf((lum - 0.09f) / 0.29f, 0f, 1f)
                                    val cut = cRaw * cRaw * (3f - 2f * cRaw)
                                    layerW = 0.14f + 0.44f * cut
                                }
                                effA = origA * clampf(layerW, 0.12f, 1f)
                            }
                        }

                        val coreBoost = clampf((effA - 0.72f) / 0.28f, 0f, 1f) * coreBoostScale
                        outR = gradRgb[0] * (1f - coreBoost) + coreBoost
                        outG = gradRgb[1] * (1f - coreBoost) + coreBoost
                        outB = gradRgb[2] * (1f - coreBoost) + coreBoost
                        outA = effA
                    }

                    // Crisp 1.5px top-left luminous rim edge for glass thickness
                    val upA = ((src[rowUp1 + x] ushr 24) and 0xFF) / 255f
                    val up2A = ((src[rowUp2 + x] ushr 24) and 0xFF) / 255f
                    val leftA = ((src[row + Math.max(0, x - 1)] ushr 24) and 0xFF) / 255f
                    val rimTop = clampf(origA - (upA * 0.55f + up2A * 0.45f), 0f, 1f)
                    val rimLeft = clampf(origA - leftA, 0f, 1f)
                    val rim = clampf(rimTop * 0.85f + rimLeft * 0.35f, 0f, 1f) * rimAlphaScale *
                        clampf((outA - 0.35f) / 0.35f, 0f, 1f)

                    val finalR = clampf(outR * (1f - rim) + rim, 0f, 1f)
                    val finalG = clampf(outG * (1f - rim) + rim, 0f, 1f)
                    val finalB = clampf(outB * (1f - rim) + rim, 0f, 1f)
                    val ia = clamp(Math.round(outA * 255f), 0, 255)
                    val ir = clamp(Math.round(finalR * 255f), 0, 255)
                    val ig = clamp(Math.round(finalG * 255f), 0, 255)
                    val ib = clamp(Math.round(finalB * 255f), 0, 255)
                    dst[idx] = ((((ia shl 24) or (ir shl 16)) or (ig shl 8)) or ib)
                }
            }
            return true
        }

        /**
         * Fast sampled dominant luminous accent color for FG_NEON_GLASS outer glow and inner plate bloom.
         */
        @JvmStatic
        fun resolveNeonGlassAccent(bmp: Bitmap?, tone: IconTone, fallbackBrand: Int): Int {
            if (bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
                val w = bmp.width
                val h = bmp.height
                val stepX = Math.max(1, w / 16)
                val stepY = Math.max(1, h / 16)
                var rs = 0.0
                var gs = 0.0
                var bs = 0.0
                var ws = 0.0
                var y = stepY / 2
                while (y < h) {
                    var x = stepX / 2
                    while (x < w) {
                        val px = bmp.getPixel(x, y)
                        val a = (px ushr 24) and 0xFF
                        if (a > 90) {
                            val r = (px ushr 16) and 0xFF
                            val g = (px ushr 8) and 0xFF
                            val b = px and 0xFF
                            val sat = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b))
                            val wt = (a / 255.0) * (sat + 24.0)
                            rs += r * wt
                            gs += g * wt
                            bs += b * wt
                            ws += wt
                        }
                        x += stepX
                    }
                    y += stepY
                }
                if (ws > 10.0) {
                    val rr = clamp(Math.round((rs / ws).toFloat()), 0, 255)
                    val gg = clamp(Math.round((gs / ws).toFloat()), 0, 255)
                    val bb = clamp(Math.round((bs / ws).toFloat()), 0, 255)
                    return (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
                }
            }
            if (tone.colorHarmony == IconTone.HARMONY_WALLPAPER) {
                return IconForegroundPipeline.mixArgb(tone.fgCustomColor, tone.fgSecondaryColor, 0.5f)
            }
            return if (fallbackBrand != 0) fallbackBrand else 0xFF889EFF.toInt()
        }
    }
}
