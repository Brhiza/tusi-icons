package com.alice.toast;

import android.graphics.Color;

import java.util.Arrays;
import java.util.function.BooleanSupplier;

/**
 * Pure-Java CPU pixel kernels for Studio v4:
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
final class DesignerStylizeEngine {
    private static final float[] BAYER_4X4 = {
        0f / 16f,  8f / 16f,  2f / 16f, 10f / 16f,
        12f / 16f, 4f / 16f, 14f / 16f,  6f / 16f,
        3f / 16f, 11f / 16f,  1f / 16f,  9f / 16f,
        15f / 16f, 7f / 16f, 13f / 16f,  5f / 16f
    };

    private static final float INF_DIST = 1e12f;

    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    private DesignerStylizeEngine() {}

    private static final class Scratch {
        float[] f1, f2, f3, f4;
        float[] z;
        int[] v;
        int[] i1, i2, i3;

        float[] ensureF1(int n) { if (f1 == null || f1.length < n) f1 = new float[n]; return f1; }
        float[] ensureF2(int n) { if (f2 == null || f2.length < n) f2 = new float[n]; return f2; }
        float[] ensureF3(int n) { if (f3 == null || f3.length < n) f3 = new float[n]; return f3; }
        float[] ensureF4(int n) { if (f4 == null || f4.length < n) f4 = new float[n]; return f4; }
        void ensureEdt1d(int n) {
            if (z == null || z.length < n + 1) z = new float[n + 1];
            if (v == null || v.length < n) v = new int[n];
        }
        int[] ensureI1(int n) { if (i1 == null || i1.length < n) i1 = new int[n]; return i1; }
        int[] ensureI2(int n) { if (i2 == null || i2.length < n) i2 = new int[n]; return i2; }
        int[] ensureI3(int n) { if (i3 == null || i3.length < n) i3 = new int[n]; return i3; }
    }

    private static boolean cancelled(BooleanSupplier c, int row) {
        return c != null && (row & 15) == 0 && c.getAsBoolean();
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static float clampf(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static float lum01(int r, int g, int b) {
        return (0.299f * r + 0.587f * g + 0.114f * b) / 255f;
    }

    private static int lerpRgb(int c0, int c1, float t) {
        float u = clampf(t, 0f, 1f);
        float iu = 1f - u;
        int r = clamp(Math.round(Color.red(c0) * iu + Color.red(c1) * u), 0, 255);
        int g = clamp(Math.round(Color.green(c0) * iu + Color.green(c1) * u), 0, 255);
        int b = clamp(Math.round(Color.blue(c0) * iu + Color.blue(c1) * u), 0, 255);
        return Color.rgb(r, g, b);
    }

    private static int mixArgb(int c0, int c1, float t) {
        float u = clampf(t, 0f, 1f);
        float iu = 1f - u;
        int a = clamp(Math.round(Color.alpha(c0) * iu + Color.alpha(c1) * u), 0, 255);
        int r = clamp(Math.round(Color.red(c0) * iu + Color.red(c1) * u), 0, 255);
        int g = clamp(Math.round(Color.green(c0) * iu + Color.green(c1) * u), 0, 255);
        int b = clamp(Math.round(Color.blue(c0) * iu + Color.blue(c1) * u), 0, 255);
        return Color.argb(a, r, g, b);
    }

    /**
     * Stage-0 non-destructive pre-process grading (runs BEFORE stylization / harmony / emboss).
     * Lifts/deepens shadows smoothly via w = (1 - L)^2, then applies contrast, brightness, warmth, saturation.
     */
    static boolean applyPreProcessPixels(int[] src, int[] dst, int len,
                                         int brightness, int warmth, int saturation,
                                         int contrast, int preShadows, BooleanSupplier cancelled) {
        float shAmt = clamp(preShadows, -50, 50) / 50f;
        float gain = 1f + clamp(contrast, -30, 30) / 100f;
        float brightOff = clamp(brightness, -30, 30) * 1.5f / 255f;
        float tempShift = clamp(warmth, -40, 40) * 0.8f / 255f;
        float satScale = clamp(saturation, 0, 160) / 100f;

        for (int i = 0; i < len; i++) {
            if (cancelled != null && (i & 4095) == 0 && cancelled.getAsBoolean()) return false;
            int px = src[i];
            int a = (px >>> 24) & 0xFF;
            if (a == 0) {
                dst[i] = 0;
                continue;
            }
            float r = ((px >>> 16) & 0xFF) / 255f;
            float g = ((px >>> 8) & 0xFF) / 255f;
            float b = (px & 0xFF) / 255f;

            // 1. Smooth shadow lift / deepen
            if (shAmt != 0f) {
                float lum = 0.299f * r + 0.587f * g + 0.114f * b;
                float inv = 1f - lum;
                float w = inv * inv;
                if (shAmt > 0f) {
                    float boost = shAmt * 0.52f * w;
                    r = clampf(r + boost * (1f - r * 0.35f), 0f, 1f);
                    g = clampf(g + boost * (1f - g * 0.35f), 0f, 1f);
                    b = clampf(b + boost * (1f - b * 0.35f), 0f, 1f);
                } else {
                    float mul = clampf(1f + shAmt * 0.72f * w, 0.15f, 1f);
                    r *= mul;
                    g *= mul;
                    b *= mul;
                }
            }

            // 2. Saturation
            if (satScale != 1f) {
                float gray = 0.2126f * r + 0.7152f * g + 0.0722f * b;
                r = gray + (r - gray) * satScale;
                g = gray + (g - gray) * satScale;
                b = gray + (b - gray) * satScale;
            }

            // 3. Contrast around 0.5 + brightness + warmth
            r = (r - 0.5f) * gain + 0.5f + brightOff + tempShift;
            g = (g - 0.5f) * gain + 0.5f + brightOff;
            b = (b - 0.5f) * gain + 0.5f + brightOff - tempShift;

            int ir = clamp(Math.round(r * 255f), 0, 255);
            int ig = clamp(Math.round(g * 255f), 0, 255);
            int ib = clamp(Math.round(b * 255f), 0, 255);
            dst[i] = (a << 24) | (ir << 16) | (ig << 8) | ib;
        }
        return true;
    }

    /** Premultiplied alpha-safe interpolation between pre-graded source and stylized output. */
    static void blendWithMix(int[] preGraded, int[] stylized, int[] dst, int len, int effectMix) {
        int mix = clamp(effectMix, 0, 100);
        if (mix >= 100) {
            if (dst != stylized) System.arraycopy(stylized, 0, dst, 0, len);
            return;
        }
        if (mix <= 0) {
            if (dst != preGraded) System.arraycopy(preGraded, 0, dst, 0, len);
            return;
        }
        float t = mix / 100f;
        float it = 1f - t;
        for (int i = 0; i < len; i++) {
            int p0 = preGraded[i];
            int p1 = stylized[i];
            int a0 = (p0 >>> 24) & 0xFF;
            int a1 = (p1 >>> 24) & 0xFF;
            if (a0 == 0 && a1 == 0) {
                dst[i] = 0;
                continue;
            }
            float fa0 = a0 / 255f;
            float fa1 = a1 / 255f;
            float outA = fa0 * it + fa1 * t;
            if (outA < 0.002f) {
                dst[i] = 0;
                continue;
            }
            float r0 = ((p0 >>> 16) & 0xFF) * fa0;
            float g0 = ((p0 >>> 8) & 0xFF) * fa0;
            float b0 = (p0 & 0xFF) * fa0;
            float r1 = ((p1 >>> 16) & 0xFF) * fa1;
            float g1 = ((p1 >>> 8) & 0xFF) * fa1;
            float b1 = (p1 & 0xFF) * fa1;
            int ia = clamp(Math.round(outA * 255f), 0, 255);
            int ir = clamp(Math.round((r0 * it + r1 * t) / outA), 0, 255);
            int ig = clamp(Math.round((g0 * it + g1 * t) / outA), 0, 255);
            int ib = clamp(Math.round((b0 * it + b1 * t) / outA), 0, 255);
            dst[i] = (ia << 24) | (ir << 16) | (ig << 8) | ib;
        }
    }

    /** 1D Felzenszwalb-Huttenlocher squared Euclidean Distance Transform. */
    private static void edt1d(float[] f, int offset, int stride, int n, float[] out, float[] z, int[] v) {
        int k = 0;
        v[0] = 0;
        z[0] = -INF_DIST;
        z[1] = INF_DIST;
        for (int q = 1; q < n; q++) {
            float fq = f[offset + q * stride];
            float s;
            while (true) {
                int vk = v[k];
                float fvk = f[offset + vk * stride];
                s = ((fq + q * q) - (fvk + vk * vk)) / (2f * (q - vk));
                if (s > z[k]) break;
                k--;
                if (k < 0) { k = 0; break; }
            }
            k++;
            v[k] = q;
            z[k] = s;
            z[k + 1] = INF_DIST;
        }
        k = 0;
        for (int q = 0; q < n; q++) {
            while (z[k + 1] < q) k++;
            int vk = v[k];
            float d = q - vk;
            out[offset + q * stride] = d * d + f[offset + vk * stride];
        }
    }

    private static float[] computeInteriorSdf(int[] src, int w, int h, Scratch sc) {
        int len = w * h;
        float[] f = sc.ensureF1(len);
        float[] tmp = sc.ensureF2(len);
        float[] dist = sc.ensureF3(len);
        sc.ensureEdt1d(Math.max(w, h));
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                boolean border = (x == 0 || y == 0 || x == w - 1 || y == h - 1);
                int a = (src[row + x] >>> 24) & 0xFF;
                f[row + x] = (a >= 96 && !border) ? INF_DIST : 0f;
            }
        }
        // Pass 1: columns
        for (int x = 0; x < w; x++) {
            edt1d(f, x, w, h, tmp, sc.z, sc.v);
        }
        // Pass 2: rows
        for (int y = 0; y < h; y++) {
            edt1d(tmp, y * w, 1, w, dist, sc.z, sc.v);
        }
        for (int i = 0; i < len; i++) {
            dist[i] = (float) Math.sqrt(dist[i]);
        }
        return dist;
    }

    /**
     * 1) FG_SDF_RELIGHT: exact 2D EDT dome heightmap + Blinn-Phong specular + Fresnel rim + edge AO.
     * fgTint: material glossiness (matte ceramic -> satin acrylic -> glossy liquid resin).
     * fgEmboss: dome puffiness / bevel radius.
     * lightAngle: directional studio light vector.
     */
    static boolean applySdfRelightPixels(int[] src, int[] dst, int w, int h,
                                         IconTone tone, int lightAngle, BooleanSupplier cancelled) {
        int len = w * h;
        Scratch sc = SCRATCH.get();
        float[] sdf = computeInteriorSdf(src, w, h, sc);
        float gloss = clamp(tone.fgTint, 0, 100) / 100f;
        float puff = clamp(tone.fgEmboss, 0, 100) / 100f;
        float radius = Math.max(3f, Math.min(w, h) * (0.06f + 0.14f * puff));
        float zScale = 1.65f - 0.85f * puff;

        // Dome height profile in sc.f1 (reusing f1 after SDF is in f3)
        float[] height = sc.ensureF1(len);
        for (int i = 0; i < len; i++) {
            float u = clampf(sdf[i] / radius, 0f, 1f);
            float inv = 1f - u;
            height[i] = (float) Math.sqrt(Math.max(0f, 1f - inv * inv));
        }

        double rad = Math.toRadians(lightAngle);
        float lx = (float) Math.cos(rad) * 0.72f;
        float ly = (float) Math.sin(rad) * 0.72f;
        float lz = 0.76f;
        float lLen = (float) Math.sqrt(lx * lx + ly * ly + lz * lz);
        lx /= lLen; ly /= lLen; lz /= lLen;

        // Half-vector with view (0, 0, 1)
        float hx = lx, hy = ly, hz = lz + 1f;
        float hLen = (float) Math.sqrt(hx * hx + hy * hy + hz * hz);
        hx /= hLen; hy /= hLen; hz /= hLen;

        float shininess = 18f + 54f * gloss;
        float specStrength = 0.30f + 0.96f * gloss;
        float rimStrength = 0.24f + 0.42f * gloss;

        for (int y = 0; y < h; y++) {
            if (cancelled(cancelled, y)) return false;
            int ym = y > 0 ? y - 1 : 0;
            int yp = y < h - 1 ? y + 1 : h - 1;
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int idx = row + x;
                int px = src[idx];
                int a = (px >>> 24) & 0xFF;
                if (a == 0) {
                    dst[idx] = 0;
                    continue;
                }
                int xm = x > 0 ? x - 1 : 0;
                int xp = x < w - 1 ? x + 1 : w - 1;
                float dx = (height[row + xp] - height[row + xm]) * 0.5f * 5.2f;
                float dy = (height[yp * w + x] - height[ym * w + x]) * 0.5f * 5.2f;
                float nx = -dx, ny = -dy, nz = zScale;
                float nLen = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                nx /= nLen; ny /= nLen; nz /= nLen;

                float ndl = Math.max(0f, nx * lx + ny * ly + nz * lz);
                float ndh = Math.max(0f, nx * hx + ny * hy + nz * hz);
                float spec = (float) Math.pow(ndh, shininess) * specStrength;
                // Secondary crisp dome sheen band facing the studio key light
                float sheenDot = clampf((nx * lx + ny * ly) * 1.4f + 0.35f, 0f, 1f);
                float bevelSheen = (1f - clampf(sdf[idx] / Math.max(3f, radius * 0.85f), 0f, 1f)) * sheenDot * 0.24f * gloss;
                float fresnel = (float) Math.pow(1f - clampf(nz, 0f, 1f), 2.1f) * rimStrength;
                float bevelEdge = clampf(sdf[idx] / Math.max(2f, radius * 0.65f), 0f, 1f);
                float ao = 0.68f + 0.32f * bevelEdge;
                float diff = (0.48f + 0.66f * ndl) * ao;

                float r = ((px >>> 16) & 0xFF) / 255f;
                float g = ((px >>> 8) & 0xFF) / 255f;
                float b = (px & 0xFF) / 255f;

                // Studio specular + dome lip sheen + Fresnel rim
                float hi = spec + bevelSheen;
                float outR = r * diff + hi * 0.98f + fresnel * (0.62f + 0.38f * r);
                float outG = g * diff + hi * 0.99f + fresnel * (0.70f + 0.30f * g);
                float outB = b * diff + hi * 1.00f + fresnel * (0.88f + 0.12f * b);

                int ir = clamp(Math.round(outR * 255f), 0, 255);
                int ig = clamp(Math.round(outG * 255f), 0, 255);
                int ib = clamp(Math.round(outB * 255f), 0, 255);
                dst[idx] = (a << 24) | (ir << 16) | (ig << 8) | ib;
            }
        }
        return true;
    }

    /**
     * 2) FG_EXTRUDE_3D: centered 2.5D directional extrusion with shaded side walls and front rim highlight.
     * fgEmboss: extrusion depth (2..16 px scaled to icon size).
     * fgTint: blend side-wall tint toward custom wall color vs darkened source hue.
     * lightAngle: light direction (extrusion grows opposite to lightAngle).
     */
    static boolean applyExtrude3DPixels(int[] src, int[] dst, int w, int h,
                                        IconTone tone, int lightAngle, BooleanSupplier cancelled) {
        int len = w * h;
        Arrays.fill(dst, 0);
        int baseDim = Math.min(w, h);
        float depthNorm = clamp(tone.fgEmboss, 0, 100) / 100f;
        int steps = clamp(Math.round(baseDim * (0.018f + 0.068f * depthNorm)), 2, Math.max(2, Math.min(20, baseDim / 8)));
        double rad = Math.toRadians(lightAngle);
        // Extrude opposite to light source so front face catches the light
        float dirX = (float) (-Math.cos(rad));
        float dirY = (float) (-Math.sin(rad));
        float customMix = clamp(tone.fgTint, 0, 100) / 100f;
        int wallTint = tone.fgCustomColor;
        // Center shift keeps extruded standee balanced
        float halfX = dirX * steps * 0.45f;
        float halfY = dirY * steps * 0.45f;

        // Draw back-to-front extrusion layers
        for (int s = steps; s >= 1; s--) {
            if (cancelled(cancelled, s)) return false;
            float t = s / (float) steps; // 1 = farthest back, ~0 = near front
            float shade = 0.28f + 0.44f * (1f - t);
            int ox = Math.round(dirX * s - halfX);
            int oy = Math.round(dirY * s - halfY);
            for (int y = 0; y < h; y++) {
                int sy = y - oy;
                if (sy < 0 || sy >= h) continue;
                int sRow = sy * w;
                int dRow = y * w;
                for (int x = 0; x < w; x++) {
                    int sx = x - ox;
                    if (sx < 0 || sx >= w) continue;
                    int sp = src[sRow + sx];
                    int sa = (sp >>> 24) & 0xFF;
                    if (sa < 24) continue;
                    int prev = dst[dRow + x];
                    int pa = (prev >>> 24) & 0xFF;
                    if (pa >= sa && pa > 200) continue;

                    int sr = (sp >>> 16) & 0xFF;
                    int sg = (sp >>> 8) & 0xFF;
                    int sb = sp & 0xFF;
                    float wr = sr * (1f - customMix * 0.65f) + Color.red(wallTint) * (customMix * 0.65f);
                    float wg = sg * (1f - customMix * 0.65f) + Color.green(wallTint) * (customMix * 0.65f);
                    float wb = sb * (1f - customMix * 0.65f) + Color.blue(wallTint) * (customMix * 0.65f);

                    int dr = clamp(Math.round(wr * shade), 0, 255);
                    int dg = clamp(Math.round(wg * shade), 0, 255);
                    int db = clamp(Math.round(wb * shade), 0, 255);
                    int wallPx = (sa << 24) | (dr << 16) | (dg << 8) | db;
                    if (pa == 0) {
                        dst[dRow + x] = wallPx;
                    } else {
                        float alphaS = sa / 255f;
                        float alphaP = pa / 255f;
                        float outA = alphaS + alphaP * (1f - alphaS);
                        int rr = clamp(Math.round((dr * alphaS + ((prev >>> 16) & 0xFF) * alphaP * (1f - alphaS)) / outA), 0, 255);
                        int gg = clamp(Math.round((dg * alphaS + ((prev >>> 8) & 0xFF) * alphaP * (1f - alphaS)) / outA), 0, 255);
                        int bb = clamp(Math.round((db * alphaS + (prev & 0xFF) * alphaP * (1f - alphaS)) / outA), 0, 255);
                        dst[dRow + x] = (clamp(Math.round(outA * 255f), 0, 255) << 24) | (rr << 16) | (gg << 8) | bb;
                    }
                }
            }
        }

        // Composite crisp front face shifted by (-halfX, -halfY) with subtle directional lip rim
        int fx = Math.round(-halfX);
        int fy = Math.round(-halfY);
        float lx = (float) Math.cos(rad);
        float ly = (float) Math.sin(rad);
        int lxStep = lx > 0.35f ? 1 : (lx < -0.35f ? -1 : 0);
        int lyStep = ly > 0.35f ? 1 : (ly < -0.35f ? -1 : 0);

        for (int y = 0; y < h; y++) {
            if (cancelled(cancelled, y)) return false;
            int sy = y - fy;
            if (sy < 0 || sy >= h) continue;
            int sRow = sy * w;
            int dRow = y * w;
            for (int x = 0; x < w; x++) {
                int sx = x - fx;
                if (sx < 0 || sx >= w) continue;
                int sp = src[sRow + sx];
                int sa = (sp >>> 24) & 0xFF;
                if (sa == 0) continue;
                int sr = (sp >>> 16) & 0xFF;
                int sg = (sp >>> 8) & 0xFF;
                int sb = sp & 0xFF;
                // Detect front lip edge facing the light source
                int nx = clamp(sx + lxStep, 0, w - 1);
                int ny = clamp(sy + lyStep, 0, h - 1);
                int na = (src[ny * w + nx] >>> 24) & 0xFF;
                if (sa >= 160 && na < 110) {
                    sr = clamp(Math.round(sr + (255 - sr) * 0.36f), 0, 255);
                    sg = clamp(Math.round(sg + (255 - sg) * 0.36f), 0, 255);
                    sb = clamp(Math.round(sb + (255 - sb) * 0.36f), 0, 255);
                }
                int dp = dst[dRow + x];
                int da = (dp >>> 24) & 0xFF;
                if (da == 0 || sa == 255) {
                    dst[dRow + x] = (sa << 24) | (sr << 16) | (sg << 8) | sb;
                } else {
                    float aS = sa / 255f;
                    float aD = da / 255f;
                    float outA = aS + aD * (1f - aS);
                    int rr = clamp(Math.round((sr * aS + ((dp >>> 16) & 0xFF) * aD * (1f - aS)) / outA), 0, 255);
                    int gg = clamp(Math.round((sg * aS + ((dp >>> 8) & 0xFF) * aD * (1f - aS)) / outA), 0, 255);
                    int bb = clamp(Math.round((sb * aS + (dp & 0xFF) * aD * (1f - aS)) / outA), 0, 255);
                    dst[dRow + x] = (clamp(Math.round(outA * 255f), 0, 255) << 24) | (rr << 16) | (gg << 8) | bb;
                }
            }
        }
        return true;
    }

    /**
     * 3) FG_CEL_GOUACHE: 5x5 Kuwahara edge-preserving smoothing + cel color banding + Sobel ink contour.
     * fgTint: simplification / cel-banding strength (higher -> fewer bold flat planes).
     * fgEmboss: hand-inked contour strength.
     */
    static boolean applyCelGouachePixels(int[] src, int[] dst, int w, int h,
                                         IconTone tone, BooleanSupplier cancelled) {
        int len = w * h;
        Scratch sc = SCRATCH.get();
        int[] smooth = sc.ensureI1(len);
        float[] lum = sc.ensureF1(len);

        // Pass 1: 5x5 Kuwahara (4 overlapping 3x3 quadrants) on opaque/semi-opaque regions
        int[] qx0 = {-2, 0, -2, 0};
        int[] qy0 = {-2, -2, 0, 0};
        for (int y = 0; y < h; y++) {
            if (cancelled(cancelled, y)) return false;
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int idx = row + x;
                int px = src[idx];
                int a = (px >>> 24) & 0xFF;
                if (a == 0) {
                    smooth[idx] = 0;
                    lum[idx] = 0f;
                    continue;
                }
                if (a < 64) {
                    smooth[idx] = px;
                    lum[idx] = lum01((px >>> 16) & 0xFF, (px >>> 8) & 0xFF, px & 0xFF);
                    continue;
                }
                float bestVar = Float.MAX_VALUE;
                float bestR = (px >>> 16) & 0xFF;
                float bestG = (px >>> 8) & 0xFF;
                float bestB = px & 0xFF;
                for (int q = 0; q < 4; q++) {
                    float sumR = 0f, sumG = 0f, sumB = 0f, sumL = 0f, sumL2 = 0f;
                    int cnt = 0;
                    for (int dy = 0; dy <= 2; dy++) {
                        int ny = clamp(y + qy0[q] + dy, 0, h - 1);
                        int nRow = ny * w;
                        for (int dx = 0; dx <= 2; dx++) {
                            int nx = clamp(x + qx0[q] + dx, 0, w - 1);
                            int np = src[nRow + nx];
                            if (((np >>> 24) & 0xFF) < 80) continue;
                            int r = (np >>> 16) & 0xFF;
                            int g = (np >>> 8) & 0xFF;
                            int b = np & 0xFF;
                            float l = 0.299f * r + 0.587f * g + 0.114f * b;
                            sumR += r; sumG += g; sumB += b;
                            sumL += l; sumL2 += l * l;
                            cnt++;
                        }
                    }
                    if (cnt >= 2) {
                        float meanL = sumL / cnt;
                        float var = sumL2 / cnt - meanL * meanL;
                        if (var < bestVar) {
                            bestVar = var;
                            bestR = sumR / cnt;
                            bestG = sumG / cnt;
                            bestB = sumB / cnt;
                        }
                    }
                }
                int ir = clamp(Math.round(bestR), 0, 255);
                int ig = clamp(Math.round(bestG), 0, 255);
                int ib = clamp(Math.round(bestB), 0, 255);
                smooth[idx] = (a << 24) | (ir << 16) | (ig << 8) | ib;
                lum[idx] = (0.299f * ir + 0.587f * ig + 0.114f * ib) / 255f;
            }
        }

        // Pass 2: crisp cel luminance banding + gouache warmth + bold Sobel ink contour
        float bandStrength = clamp(tone.fgTint, 0, 100) / 100f;
        float levels = 7.2f - 3.6f * bandStrength; // 7.2 -> 3.6 distinct cel planes
        float inkStrength = clamp(tone.fgEmboss, 0, 100) / 100f;

        for (int y = 0; y < h; y++) {
            if (cancelled(cancelled, y)) return false;
            int ym = y > 0 ? y - 1 : 0;
            int yp = y < h - 1 ? y + 1 : h - 1;
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int idx = row + x;
                int sp = smooth[idx];
                int a = (sp >>> 24) & 0xFF;
                if (a == 0) {
                    dst[idx] = 0;
                    continue;
                }
                float r = ((sp >>> 16) & 0xFF) / 255f;
                float g = ((sp >>> 8) & 0xFF) / 255f;
                float b = (sp & 0xFF) / 255f;
                float l = Math.max(0.001f, lum[idx]);

                // Crisp cel quantization with subtle warm gouache lift
                float qL = Math.round(l * levels) / levels;
                float targetL = l + (qL - l) * (0.65f + 0.32f * bandStrength);
                float ratio = clampf(targetL / l, 0.38f, 1.42f);
                r = clampf(r * ratio, 0f, 1f);
                g = clampf(g * ratio, 0f, 1f);
                b = clampf(b * ratio, 0f, 1f);
                // Warm pigment saturation lift typical of gouache/cel illustration
                float avg = 0.299f * r + 0.587f * g + 0.114f * b;
                float satLift = 1.14f + 0.16f * bandStrength;
                r = clampf(avg + (r - avg) * satLift, 0f, 1f);
                g = clampf(avg + (g - avg) * satLift, 0f, 1f);
                b = clampf(avg + (b - avg) * satLift, 0f, 1f);

                // Sobel contour on both luminance & outer alpha silhouette
                if (inkStrength > 0.02f) {
                    int xm = x > 0 ? x - 1 : 0;
                    int xp = x < w - 1 ? x + 1 : w - 1;
                    float tl = lum[ym * w + xm], tc = lum[ym * w + x], tr = lum[ym * w + xp];
                    float ml = lum[row + xm],                           mr = lum[row + xp];
                    float bl = lum[yp * w + xm], bc = lum[yp * w + x], br = lum[yp * w + xp];
                    float gx = -tl + tr - 2f * ml + 2f * mr - bl + br;
                    float gy = -tl - 2f * tc - tr + bl + 2f * bc + br;
                    float gLum = (float) Math.sqrt(gx * gx + gy * gy);

                    float atl = ((src[ym * w + xm] >>> 24) & 0xFF) / 255f;
                    float atc = ((src[ym * w + x] >>> 24) & 0xFF) / 255f;
                    float atr = ((src[ym * w + xp] >>> 24) & 0xFF) / 255f;
                    float aml = ((src[row + xm] >>> 24) & 0xFF) / 255f;
                    float amr = ((src[row + xp] >>> 24) & 0xFF) / 255f;
                    float abl = ((src[yp * w + xm] >>> 24) & 0xFF) / 255f;
                    float abc = ((src[yp * w + x] >>> 24) & 0xFF) / 255f;
                    float abr = ((src[yp * w + xp] >>> 24) & 0xFF) / 255f;
                    float agx = -atl + atr - 2f * aml + 2f * amr - abl + abr;
                    float agy = -atl - 2f * atc - atr + abl + 2f * abc + abr;
                    float gAlpha = (float) Math.sqrt(agx * agx + agy * agy) * 0.85f;

                    float edge = clampf((Math.max(gLum * 1.45f, gAlpha) - 0.16f) / 0.28f, 0f, 1f) * inkStrength;
                    if (edge > 0f) {
                        // Deep chromatic espresso-charcoal ink line
                        float inkR = r * 0.10f + 0.04f;
                        float inkG = g * 0.08f + 0.03f;
                        float inkB = b * 0.14f + 0.05f;
                        r = r * (1f - edge) + inkR * edge;
                        g = g * (1f - edge) + inkG * edge;
                        b = b * (1f - edge) + inkB * edge;
                    }
                }

                dst[idx] = (a << 24)
                        | (clamp(Math.round(r * 255f), 0, 255) << 16)
                        | (clamp(Math.round(g * 255f), 0, 255) << 8)
                        | clamp(Math.round(b * 255f), 0, 255);
            }
        }
        return true;
    }

    /**
     * 4) FG_RISOGRAPH: 2-plate soy-ink misregistration overprint with warm rice-paper base & deterministic grain.
     * fgCustomColor: Plate 1 spot ink (e.g., fluorescent coral #FF4D6D).
     * fgSecondaryColor: Plate 2 spot ink (e.g., riso teal #008B9A).
     * fgEmboss: misregistration offset magnitude.
     * fgTint: paper ink grain intensity.
     */
    static boolean applyRisographPixels(int[] src, int[] dst, int w, int h,
                                        IconTone tone, int lightAngle, BooleanSupplier cancelled) {
        int ink1 = tone.fgCustomColor;
        int ink2 = tone.fgSecondaryColor;
        float i1r = Color.red(ink1) / 255f, i1g = Color.green(ink1) / 255f, i1b = Color.blue(ink1) / 255f;
        float i2r = Color.red(ink2) / 255f, i2g = Color.green(ink2) / 255f, i2b = Color.blue(ink2) / 255f;

        // Warm riso cotton paper highlight
        final float paperR = 250f / 255f, paperG = 245f / 255f, paperB = 235f / 255f;
        float grainAmt = clamp(tone.fgTint, 0, 100) / 100f;
        float shiftPx = Math.max(1f, Math.min(w, h) * (0.008f + 0.022f * (clamp(tone.fgEmboss, 0, 100) / 100f)));
        double rad = Math.toRadians(lightAngle);
        int ox = Math.round((float) Math.cos(rad) * shiftPx);
        int oy = Math.round((float) Math.sin(rad) * shiftPx);

        for (int y = 0; y < h; y++) {
            if (cancelled(cancelled, y)) return false;
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int idx = row + x;
                int p1 = src[idx];
                int a1 = (p1 >>> 24) & 0xFF;

                int sx2 = x - ox;
                int sy2 = y - oy;
                int p2 = (sx2 >= 0 && sx2 < w && sy2 >= 0 && sy2 < h) ? src[sy2 * w + sx2] : 0;
                int a2 = (p2 >>> 24) & 0xFF;

                if (a1 == 0 && a2 == 0) {
                    dst[idx] = 0;
                    continue;
                }

                // Vibrant high-contrast Risograph separation: bright glyphs knock out cleanly to warm rice paper
                float d1 = 0f;
                if (a1 > 0) {
                    int r = (p1 >>> 16) & 0xFF, g = (p1 >>> 8) & 0xFF, b = p1 & 0xFF;
                    float l = lum01(r, g, b);
                    float whiteKnockout = l > 0.84f ? clampf((0.97f - l) / 0.13f, 0f, 1f) : 1f;
                    float warmBias = clampf((r - b) / 255f * 0.65f + 0.68f, 0.22f, 1.0f);
                    d1 = clampf((1.08f - l * 0.85f) * warmBias, 0f, 1.0f) * whiteKnockout * (a1 / 255f);
                }
                float d2 = 0f;
                if (a2 > 0) {
                    int r = (p2 >>> 16) & 0xFF, g = (p2 >>> 8) & 0xFF, b = p2 & 0xFF;
                    float l = lum01(r, g, b);
                    float whiteKnockout = l > 0.84f ? clampf((0.97f - l) / 0.13f, 0f, 1f) : 1f;
                    float coolBias = clampf((b + g * 0.45f - r) / 255f * 0.75f + 0.56f, 0.16f, 1.0f);
                    d2 = clampf((1.06f - l * 0.90f) * coolBias + (l < 0.24f ? 0.38f : 0f), 0f, 1.0f) * whiteKnockout * (a2 / 255f);
                }

                // Fine deterministic soy-ink grain
                if (grainAmt > 0f) {
                    int hash = ((x * 374761393) ^ (y * 668265263)) * 1274126177;
                    float noise = (((hash >>> 16) & 0xFF) / 255f - 0.5f) * 0.20f * grainAmt;
                    d1 = clampf(d1 + noise * (d1 > 0.08f ? 1f : 0f), 0f, 1f);
                    d2 = clampf(d2 - noise * (d2 > 0.08f ? 1f : 0f), 0f, 1f);
                }

                // Punchy multiplicative soy-ink overprint on crisp warm cotton paper
                float r = paperR * (1f - d1 * (1f - i1r)) * (1f - d2 * (1f - i2r));
                float g = paperG * (1f - d1 * (1f - i1g)) * (1f - d2 * (1f - i2g));
                float b = paperB * (1f - d1 * (1f - i1b)) * (1f - d2 * (1f - i2b));

                int outA = Math.max(a1, Math.round(a2 * 0.78f));
                dst[idx] = (outA << 24)
                        | (clamp(Math.round(r * 255f), 0, 255) << 16)
                        | (clamp(Math.round(g * 255f), 0, 255) << 8)
                        | clamp(Math.round(b * 255f), 0, 255);
            }
        }
        return true;
    }

    /**
     * 5) FG_HALFTONE_DITHER:
     * - fgTint < 50: rotated 45-degree color halftone dot screen over warm cream paper.
     * - fgTint >= 50: crisp Bayer 4x4 ordered retro pixel dither.
     * fgEmboss: dot cell / pixel block size.
     */
    static boolean applyHalftoneDitherPixels(int[] src, int[] dst, int w, int h,
                                             IconTone tone, BooleanSupplier cancelled) {
        boolean bayerMode = tone.fgTint >= 50;
        float sizeNorm = clamp(tone.fgEmboss, 0, 100) / 100f;
        float baseScale = Math.min(w, h) / 192f;

        if (bayerMode) {
            int block = Math.max(1, Math.round((1.0f + 2.2f * sizeNorm) * Math.max(0.8f, baseScale)));
            int darkInk = tone.fgSecondaryColor;
            int lightInk = tone.fgCustomColor;
            float colorMix = clampf((tone.fgTint - 50) / 50f, 0f, 1f);
            for (int y = 0; y < h; y++) {
                if (cancelled(cancelled, y)) return false;
                int sy = Math.min(h - 1, (y / block) * block + block / 2);
                int by = (y / block) & 3;
                int dRow = y * w;
                for (int x = 0; x < w; x++) {
                    int idx = dRow + x;
                    int origA = (src[idx] >>> 24) & 0xFF;
                    if (origA == 0) {
                        dst[idx] = 0;
                        continue;
                    }
                    int sx = Math.min(w - 1, (x / block) * block + block / 2);
                    int sp = src[sy * w + sx];
                    if (((sp >>> 24) & 0xFF) < 32) sp = src[idx];
                    int r = (sp >>> 16) & 0xFF, g = (sp >>> 8) & 0xFF, b = sp & 0xFF;
                    float l = lum01(r, g, b);
                    float thr = BAYER_4X4[(by << 2) | ((x / block) & 3)];
                    // Ordered 4-level quantization preserving rich retro pixel crispness
                    float q = (float) Math.floor(l * 3f + thr) / 3f;
                    q = clampf(q, 0f, 1f);
                    // Blend between source-hue indexed dither and 2-color console palette
                    int srcDither = Color.rgb(
                            clamp(Math.round((r / Math.max(15f, l * 255f)) * q * 255f), 0, 255),
                            clamp(Math.round((g / Math.max(15f, l * 255f)) * q * 255f), 0, 255),
                            clamp(Math.round((b / Math.max(15f, l * 255f)) * q * 255f), 0, 255));
                    int palDither = lerpRgb(darkInk, lightInk, q);
                    int out = lerpRgb(srcDither, palDither, 0.25f + 0.55f * colorMix);
                    dst[idx] = (origA << 24) | (out & 0x00FFFFFF);
                }
            }
            return true;
        }

        // Rotated 45-degree halftone screen
        float cell = Math.max(3.5f, (4.2f + 4.8f * sizeNorm) * Math.max(0.75f, baseScale));
        final float cos45 = 0.70710678f, sin45 = 0.70710678f;
        final float paperR = 250f / 255f, paperG = 246f / 255f, paperB = 238f / 255f;
        float dotPunch = 1.0f - (tone.fgTint / 50f) * 0.22f; // slight ink density control

        for (int y = 0; y < h; y++) {
            if (cancelled(cancelled, y)) return false;
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int idx = row + x;
                int px = src[idx];
                int origA = (px >>> 24) & 0xFF;
                if (origA == 0) {
                    dst[idx] = 0;
                    continue;
                }
                float u = (x * cos45 - y * sin45) / cell;
                float v = (x * sin45 + y * cos45) / cell;
                float cu = (float) Math.floor(u) + 0.5f;
                float cv = (float) Math.floor(v) + 0.5f;
                float dist = (float) Math.hypot(u - cu, v - cv);

                // Map cell center back to source image to sample dot color & density
                float cx = cu * cell * cos45 + cv * cell * sin45;
                float cy = -cu * cell * sin45 + cv * cell * cos45;
                int sx = clamp(Math.round(cx), 0, w - 1);
                int sy = clamp(Math.round(cy), 0, h - 1);
                int cp = src[sy * w + sx];
                if (((cp >>> 24) & 0xFF) < 80) cp = px;

                int pr = (px >>> 16) & 0xFF, pg = (px >>> 8) & 0xFF, pb = px & 0xFF;
                float pl = lum01(pr, pg, pb);
                // Preserve crisp bright glyphs (e.g. 小红书 / 支) so fine white lettering stays razor-readable
                if (pl > 0.88f) {
                    dst[idx] = (origA << 24) | (pr << 16) | (pg << 8) | pb;
                    continue;
                }
                int r = (cp >>> 16) & 0xFF, g = (cp >>> 8) & 0xFF, b = cp & 0xFF;
                float l = lum01(r, g, b);
                // Keep vibrant colorful dots rich while mapping darker regions to larger dots
                float darkness = clampf(1f - l * 0.88f, 0.16f, 1.0f) * dotPunch;
                float radius = clampf((float) Math.sqrt(darkness) * 0.62f, 0.12f, 0.62f);
                float cov = clampf((radius - dist) / 0.14f + 0.5f, 0f, 1f);

                // Enrich ink slightly so halftone dots pop on cream paper
                float inkR = clampf((r / 255f) * 0.90f, 0f, 1f);
                float inkG = clampf((g / 255f) * 0.90f, 0f, 1f);
                float inkB = clampf((b / 255f) * 0.90f, 0f, 1f);
                float outR = paperR * (1f - cov) + inkR * cov;
                float outG = paperG * (1f - cov) + inkG * cov;
                float outB = paperB * (1f - cov) + inkB * cov;

                dst[idx] = (origA << 24)
                        | (clamp(Math.round(outR * 255f), 0, 255) << 16)
                        | (clamp(Math.round(outG * 255f), 0, 255) << 8)
                        | clamp(Math.round(outB * 255f), 0, 255);
            }
        }
        return true;
    }

    /**
     * 6) FG_GRADIENT_MAP: smooth 4-stop designer luminance ramp with midtone gamma pivot & optional micro-bevel.
     * fgSecondaryColor: shadow/mid-low anchor.
     * fgCustomColor: mid-high/highlight anchor.
     * fgTint: midtone pivot shift (0..100 -> gamma 1.55..0.65).
     * fgEmboss: optional tactile micro-bevel relief.
     */
    static boolean applyGradientMapPixels(int[] src, int[] dst, int w, int h,
                                          IconTone tone, int lightAngle, BooleanSupplier cancelled) {
        int s1 = tone.fgSecondaryColor;
        int s2 = tone.fgCustomColor;
        int s0 = lerpRgb(0xFF0A0A10, s1, 0.36f); // Rich deep tinted shadow
        int s3 = lerpRgb(s2, 0xFFFFF8EC, 0.62f); // Warm luminous ivory highlight
        float gamma = 1.55f - 0.90f * (clamp(tone.fgTint, 0, 100) / 100f);
        float bevelAmt = clamp(tone.fgEmboss, 0, 100) / 100f;
        double rad = Math.toRadians(lightAngle);
        float lx = (float) Math.cos(rad);
        float ly = (float) Math.sin(rad);

        for (int y = 0; y < h; y++) {
            if (cancelled(cancelled, y)) return false;
            int ym = y > 0 ? y - 1 : 0;
            int yp = y < h - 1 ? y + 1 : h - 1;
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int idx = row + x;
                int px = src[idx];
                int a = (px >>> 24) & 0xFF;
                if (a == 0) {
                    dst[idx] = 0;
                    continue;
                }
                float l = lum01((px >>> 16) & 0xFF, (px >>> 8) & 0xFF, px & 0xFF);
                float t = (float) Math.pow(clampf(l, 0.001f, 1f), gamma);
                int mapped;
                if (t < 0.34f) {
                    mapped = lerpRgb(s0, s1, t / 0.34f);
                } else if (t < 0.72f) {
                    mapped = lerpRgb(s1, s2, (t - 0.34f) / 0.38f);
                } else {
                    mapped = lerpRgb(s2, s3, (t - 0.72f) / 0.28f);
                }
                if (bevelAmt > 0.01f) {
                    int xm = x > 0 ? x - 1 : 0;
                    int xp = x < w - 1 ? x + 1 : w - 1;
                    float ll = lum01((src[row + xm] >>> 16) & 0xFF, (src[row + xm] >>> 8) & 0xFF, src[row + xm] & 0xFF);
                    float lr = lum01((src[row + xp] >>> 16) & 0xFF, (src[row + xp] >>> 8) & 0xFF, src[row + xp] & 0xFF);
                    float lu = lum01((src[ym * w + x] >>> 16) & 0xFF, (src[ym * w + x] >>> 8) & 0xFF, src[ym * w + x] & 0xFF);
                    float ld = lum01((src[yp * w + x] >>> 16) & 0xFF, (src[yp * w + x] >>> 8) & 0xFF, src[yp * w + x] & 0xFF);
                    float slope = ((ll - lr) * lx + (lu - ld) * ly) * bevelAmt * 0.42f;
                    int r = clamp(Math.round(Color.red(mapped) + slope * 255f), 0, 255);
                    int g = clamp(Math.round(Color.green(mapped) + slope * 255f), 0, 255);
                    int b = clamp(Math.round(Color.blue(mapped) + slope * 255f), 0, 255);
                    mapped = Color.rgb(r, g, b);
                }
                dst[idx] = (a << 24) | (mapped & 0x00FFFFFF);
            }
        }
        return true;
    }
}
