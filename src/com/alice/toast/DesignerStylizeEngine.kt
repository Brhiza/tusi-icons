package com.alice.toast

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
    }
}
