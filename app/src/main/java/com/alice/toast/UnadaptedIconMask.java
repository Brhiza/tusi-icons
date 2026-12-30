package com.alice.toast;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.LruCache;
import android.util.Pair;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Dual-track unadapted icon harmonizer:
 * - Track 1 (static): mask / back / upon layers for launchers and OEM themes.
 * - Track 2 (local): on-device real-time stylization of installed unadapted apps.
 */
final class UnadaptedIconMask {
    private static final float[] BAYER_4X4 = {
        0f / 16f,  8f / 16f,  2f / 16f, 10f / 16f,
        12f / 16f, 4f / 16f, 14f / 16f,  6f / 16f,
        3f / 16f, 11f / 16f,  1f / 16f,  9f / 16f,
        15f / 16f, 7f / 16f, 13f / 16f,  5f / 16f
    };

    enum Mode {
        OFF("off", "关闭"),
        BOTH("both", "融合"),
        LOCAL_ONLY("local", "仅本机精修"),
        STATIC_ONLY("static", "仅桌面遮罩");

        final String key;
        final String label;

        Mode(String key, String label) {
            this.key = key;
            this.label = label;
        }

        boolean includesLocal() {
            return this == BOTH || this == LOCAL_ONLY;
        }

        boolean includesStatic() {
            return this == BOTH || this == STATIC_ONLY;
        }

        static Mode fromKey(String key) {
            if (key == null) return BOTH;
            String k = key.trim().toLowerCase(Locale.ROOT);
            for (Mode m : values()) {
                if (m.key.equals(k)) return m;
            }
            return BOTH;
        }
    }

    static final class StaticLayers {
        final byte[] backPng;
        final byte[] maskPng;
        final byte[] uponPng;
        final float scaleFactor;

        StaticLayers(byte[] backPng, byte[] maskPng, byte[] uponPng, float scaleFactor) {
            this.backPng = backPng;
            this.maskPng = maskPng;
            this.uponPng = uponPng;
            this.scaleFactor = scaleFactor;
        }

        String scaleFactorString() {
            return String.format(Locale.ROOT, "%.2f", scaleFactor);
        }
    }

    private static final class StyleSpec {
        final String key;
        final boolean hasBackPlate;
        final boolean hasUponOverlay;
        final float scaleFactor;
        final int platePadPct; // percent of full canvas per side for static/local plate

        StyleSpec(String key, boolean hasBackPlate, boolean hasUponOverlay, float scaleFactor, int platePadPct) {
            this.key = key;
            this.hasBackPlate = hasBackPlate;
            this.hasUponOverlay = hasUponOverlay;
            this.scaleFactor = scaleFactor;
            this.platePadPct = platePadPct;
        }
    }

    private static final class BundledMask {
        final byte[] backPng;
        final byte[] cutPng;
        final byte[] uponPng;
        final float scale;
        final float innerPad;

        BundledMask(byte[] backPng, byte[] cutPng, byte[] uponPng, float scale, float innerPad) {
            this.backPng = backPng;
            this.cutPng = cutPng;
            this.uponPng = uponPng;
            this.scale = scale;
            this.innerPad = innerPad;
        }
    }

    private static volatile boolean sBundledLoaded;
    private static volatile BundledMask sBundledMask;
    private static final LruCache<String, Bitmap> sPreviewCache = new LruCache<>(48);

    static void clearPreviewCache() {
        sPreviewCache.evictAll();
    }

    static Bitmap loadOrRenderPreview(Context ctx, String flatComponent, String style,
                                      IconBackdrop globalBg, int px) {
        if (ctx == null || flatComponent == null || flatComponent.isEmpty() || px <= 0) return null;
        String bgKey = globalBg == null ? "" : globalBg.cacheKey();
        String cacheKey = style + "|" + bgKey + "|" + px + "|" + flatComponent;
        Bitmap cached = sPreviewCache.get(cacheKey);
        if (cached != null && !cached.isRecycled()) return cached;
        ComponentName cn = ComponentName.unflattenFromString(flatComponent);
        if (cn == null) return null;
        Bitmap raw = loadAppIconBitmap(ctx.getPackageManager(), cn, px);
        if (raw == null) return null;
        Bitmap styled = null;
        try {
            styled = stylizeAppIcon(ctx, raw, px, 0, style, globalBg, null, 0);
            if (styled != null) sPreviewCache.put(cacheKey, styled);
            return styled;
        } finally {
            if (styled != raw && !raw.isRecycled()) raw.recycle();
        }
    }

    private static byte[] readAssetOrNull(Context ctx, String path) {
        if (ctx == null) return null;
        try (InputStream in = ctx.getAssets().open(path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(16384);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.size() > 0 ? out.toByteArray() : null;
        } catch (IOException ignored) {
            return null;
        }
    }

    private static BundledMask loadBundledMask(Context ctx) {
        if (sBundledLoaded) return sBundledMask;
        if (ctx == null) return null;
        synchronized (UnadaptedIconMask.class) {
            if (sBundledLoaded) return sBundledMask;
            byte[] back = readAssetOrNull(ctx, "mask/back.png");
            if (back == null) {
                sBundledMask = null;
                sBundledLoaded = true;
                return null;
            }
            byte[] cut = readAssetOrNull(ctx, "mask/cut.png");
            byte[] upon = readAssetOrNull(ctx, "mask/upon.png");
            float scale = 0.74f;
            float innerPad = 0.04f;
            byte[] metaBytes = readAssetOrNull(ctx, "mask/meta.json");
            if (metaBytes != null) {
                try {
                    JSONObject obj = new JSONObject(new String(metaBytes, StandardCharsets.UTF_8));
                    scale = (float) obj.optDouble("scale", scale);
                    innerPad = (float) obj.optDouble("innerPad", innerPad);
                } catch (Throwable ignored) {
                }
            }
            sBundledMask = new BundledMask(back, cut, upon, scale, innerPad);
            sBundledLoaded = true;
            return sBundledMask;
        }
    }

    private static byte[] scalePngBytes(byte[] raw, int targetSize) throws IOException {
        if (raw == null || targetSize <= 0) return null;
        Bitmap src = BitmapFactory.decodeByteArray(raw, 0, raw.length);
        if (src == null) return null;
        if (src.getWidth() == targetSize && src.getHeight() == targetSize) {
            src.recycle();
            return raw;
        }
        Bitmap dst = Bitmap.createScaledBitmap(src, targetSize, targetSize, true);
        try {
            return encodePng(dst);
        } finally {
            if (dst != src && !dst.isRecycled()) dst.recycle();
            if (!src.isRecycled()) src.recycle();
        }
    }

    private UnadaptedIconMask() {}

    private static String normStyle(String style) {
        if (style == null || style.trim().isEmpty()) return "toast";
        return style.trim().toLowerCase(Locale.ROOT);
    }

    private static StyleSpec specFor(String rawStyle, IconBackdrop globalBg) {
        String s = normStyle(rawStyle);
        switch (s) {
            case "ios6":
                return new StyleSpec(s, false, true, 0.96f, 4);
            case "liuli":
                return new StyleSpec(s, false, true, 0.96f, 4);
            case "spatial":
                return new StyleSpec(s, false, true, 0.96f, 4);
            case "kcute":
                return new StyleSpec(s, false, true, 0.94f, 4);
            case "fangwu":
                return new StyleSpec(s, false, true, 0.96f, 4);
            case "minimal":
                return new StyleSpec(s, false, true, 0.96f, 4);
            case "blackgold":
                return new StyleSpec(s, true, true, 0.80f, 4);
            case "glass":
            case "line": {
                boolean hasUserPlate = globalBg != null && globalBg.hasPlate();
                return new StyleSpec(s, true, !hasUserPlate, hasUserPlate ? 0.82f : 0.80f, 4);
            }
            case "sticker":
                return new StyleSpec(s, true, false, 0.82f, 4);
            case "dotmatrix":
            case "win95":
            case "mac84":
                return new StyleSpec(s, false, true, 0.86f, 4);
            case "toast":
            case "light":
            case "sugar":
            case "voxel":
            case "sketch":
            case "plush":
            case "origami":
            default:
                return new StyleSpec(s, true, true, 0.84f, 4);
        }
    }

    static float scaleFactorFor(String style, IconBackdrop globalBg) {
        return specFor(style, globalBg).scaleFactor;
    }

    private static Path buildSuperellipsePath(RectF rect, double exponent) {
        Path p = new Path();
        float cx = rect.centerX();
        float cy = rect.centerY();
        float rx = rect.width() / 2f;
        float ry = rect.height() / 2f;
        double inv = 2.0 / exponent;
        int steps = 96;
        for (int i = 0; i < steps; i++) {
            double theta = (Math.PI * 2.0 * i) / steps;
            double ct = Math.cos(theta);
            double st = Math.sin(theta);
            float x = cx + (float) (Math.signum(ct) * Math.pow(Math.abs(ct), inv) * rx);
            float y = cy + (float) (Math.signum(st) * Math.pow(Math.abs(st), inv) * ry);
            if (i == 0) p.moveTo(x, y);
            else p.lineTo(x, y);
        }
        p.close();
        return p;
    }

    private static Path buildShapePath(RectF rect, String style, IconBackdrop globalBg) {
        String s = normStyle(style);
        float side = Math.min(rect.width(), rect.height());
        Path p = new Path();
        switch (s) {
            case "ios6": {
                float r = side * 0.175f;
                p.addRoundRect(rect, r, r, Path.Direction.CW);
                return p;
            }
            case "liuli":
            case "minimal":
                return buildSuperellipsePath(rect, 4.2);
            case "spatial":
                p.addOval(rect, Path.Direction.CW);
                return p;
            case "kcute":
                return buildSuperellipsePath(rect, 3.4);
            case "fangwu":
                return buildSuperellipsePath(rect, 4.8);
            case "glass":
            case "line":
                if (globalBg != null && globalBg.hasPlate()) {
                    return BackdropRenderer.buildPlatePath(rect, globalBg.corner, globalBg.squircle);
                }
                return buildSuperellipsePath(rect, 4.2);
            case "dotmatrix":
            case "win95":
            case "mac84": {
                float r = side * 0.12f;
                p.addRoundRect(rect, r, r, Path.Direction.CW);
                return p;
            }
            case "blackgold":
            case "sticker":
            case "toast":
            case "light":
            case "sugar":
            case "voxel":
            case "sketch":
            case "plush":
            case "origami":
            default:
                return buildSuperellipsePath(rect, 4.2);
        }
    }

    private static RectF plateRect(int size, int padPct) {
        float pad = size * (padPct / 100f);
        return new RectF(pad, pad, size - pad, size - pad);
    }

    private static byte[] encodePng(Bitmap bmp) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(16384);
        if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
            throw new IOException("遮罩图片编码失败");
        }
        return out.toByteArray();
    }

    private static Bitmap renderMaskBitmap(int size, String style, IconBackdrop globalBg, int padPct) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        RectF rect = plateRect(size, padPct);
        String s = normStyle(style);
        if (("glass".equals(s) || "line".equals(s)) && globalBg != null && globalBg.hasPlate()) {
            BackdropRenderer.drawPlateMask(c, rect, globalBg);
            return bmp;
        }
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.BLACK);
        p.setStyle(Paint.Style.FILL);
        c.drawPath(buildShapePath(rect, s, globalBg), p);
        return bmp;
    }

    private static void drawBackPlate(Canvas c, RectF rect, String style, IconBackdrop globalBg,
                                      IconTone globalTone, int accentColor) {
        String s = normStyle(style);
        if (("glass".equals(s) || "line".equals(s)) && globalBg != null && globalBg.hasPlate()) {
            BackdropRenderer.drawEmptyPlate(c, rect, globalBg, globalTone, accentColor);
            return;
        }
        Path path = buildShapePath(rect, s, globalBg);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        switch (s) {
            case "blackgold":
                p.setShader(new LinearGradient(0f, rect.top, 0f, rect.bottom,
                        0xFF202328, 0xFF141518, Shader.TileMode.CLAMP));
                c.drawPath(path, p);
                break;
            case "glass":
            case "line":
                p.setShader(new LinearGradient(0f, rect.top, 0f, rect.bottom,
                        0xCCF8FBFF, 0xB8DCE6F5, Shader.TileMode.CLAMP));
                c.drawPath(path, p);
                break;
            case "sticker":
                p.setColor(0xFFFFFEFA);
                c.drawPath(path, p);
                break;
            case "sugar":
            case "plush":
                p.setShader(new LinearGradient(0f, rect.top, 0f, rect.bottom,
                        0xFFFDFBF6, 0xFFF4EDE2, Shader.TileMode.CLAMP));
                c.drawPath(path, p);
                break;
            case "voxel":
            case "sketch":
            case "origami":
                p.setShader(new LinearGradient(0f, rect.top, 0f, rect.bottom,
                        0xFFF6F8FA, 0xFFEAEFF5, Shader.TileMode.CLAMP));
                c.drawPath(path, p);
                break;
            case "toast":
            case "light":
            default:
                p.setShader(new LinearGradient(0f, rect.top, 0f, rect.bottom,
                        0xFFF8F4EC, 0xFFEEE6D8, Shader.TileMode.CLAMP));
                c.drawPath(path, p);
                break;
        }
    }

    private static void drawUponOverlay(Canvas c, RectF rect, String style, IconBackdrop globalBg) {
        String s = normStyle(style);
        float w = rect.width();
        float h = rect.height();
        float px = Math.max(1f, Math.min(w, h) / 192f);
        Path shape = buildShapePath(rect, s, globalBg);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        c.save();
        c.clipPath(shape);
        switch (s) {
            case "ios6": {
                // Classic crescent crystal gloss dome + top inner bevel + 1px dark rim.
                RectF oval = new RectF(
                        rect.left - w * 0.24f,
                        rect.top - h * 0.56f,
                        rect.right + w * 0.24f,
                        rect.top + h * 0.52f);
                p.setShader(new LinearGradient(0f, rect.top, 0f, rect.top + h * 0.52f,
                        new int[]{0x7AFFFFFF, 0x3DFFFFFF, 0x0CFFFFFF},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
                c.drawOval(oval, p);
                p.setShader(null);
                // Top soft inner bevel.
                RectF bevelRect = new RectF(rect);
                bevelRect.inset(px * 1.2f, px * 1.2f);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(px * 2.0f);
                p.setShader(new LinearGradient(0f, rect.top, 0f, rect.bottom,
                        new int[]{0x80FFFFFF, 0x00FFFFFF, 0x33000000},
                        new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
                c.drawPath(buildShapePath(bevelRect, s, globalBg), p);
                // 1px outer anti-melt dark rim.
                p.setShader(null);
                p.setStrokeWidth(px * 1.2f);
                p.setColor(0x40000000);
                c.drawPath(shape, p);
                break;
            }
            case "liuli": {
                // Subtle top frosted sheen + 1.5px glass refraction rim.
                p.setShader(new LinearGradient(0f, rect.top, 0f, rect.top + h * 0.38f,
                        0x33FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                c.drawRect(rect.left, rect.top, rect.right, rect.top + h * 0.38f, p);
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(px * 2.2f);
                p.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                        new int[]{0xCCFFFFFF, 0x40FFFFFF, 0x80E2E8F0},
                        new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
                c.drawPath(shape, p);
                break;
            }
            case "spatial": {
                // Subtle radial edge depth + crisp 1.5px optical ring.
                p.setShader(new RadialGradient(
                        rect.centerX(), rect.centerY(), w * 0.52f,
                        new int[]{0x00000000, 0x00000000, 0x26000000},
                        new float[]{0f, 0.80f, 1f}, Shader.TileMode.CLAMP));
                c.drawRect(rect, p);
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(px * 2.2f);
                p.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                        new int[]{0xD9FFFFFF, 0x55FFFFFF, 0x99CFD8E8},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
                c.drawPath(shape, p);
                break;
            }
            case "kcute": {
                // Faint cream glaze + 1.5px warm cocoa hairline.
                p.setColor(0x1FFFF7EA);
                c.drawRect(rect, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(px * 2.6f);
                p.setColor(0xCC6B4E3D);
                c.drawPath(shape, p);
                break;
            }
            case "fangwu":
            case "minimal": {
                // Subtle anti-melt micro bevel rim.
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(px * 1.6f);
                p.setShader(new LinearGradient(0f, rect.top, 0f, rect.bottom,
                        new int[]{0x55FFFFFF, 0x2294A3B8, 0x38000000},
                        new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
                c.drawPath(shape, p);
                break;
            }
            case "blackgold": {
                // Outer brushed dark bevel + inset 8% champagne gold hairline frame.
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(px * 1.8f);
                p.setColor(0x66F5DF9E);
                c.drawPath(shape, p);
                RectF innerFrame = new RectF(rect);
                float inset = Math.min(w, h) * 0.08f;
                innerFrame.inset(inset, inset);
                p.setStrokeWidth(px * 1.8f);
                p.setShader(new LinearGradient(innerFrame.left, innerFrame.top, innerFrame.right, innerFrame.bottom,
                        new int[]{0xFFF5DF9E, 0xFFD6B46C, 0xFF8C6B2E, 0xFFD6B46C},
                        null, Shader.TileMode.CLAMP));
                c.drawPath(buildShapePath(innerFrame, s, globalBg), p);
                break;
            }
            case "glass":
            case "line": {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(px * 1.8f);
                p.setShader(new LinearGradient(0f, rect.top, 0f, rect.bottom,
                        0xB8FFFFFF, 0x5594A3B8, Shader.TileMode.CLAMP));
                c.drawPath(shape, p);
                break;
            }
            case "dotmatrix":
            case "win95": {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(px * 2.4f);
                p.setColor(0xE6252328);
                c.drawPath(shape, p);
                break;
            }
            case "mac84": {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(px * 2.6f);
                p.setColor(0xFF000000);
                c.drawPath(shape, p);
                break;
            }
            case "sticker":
                break;
            case "toast":
            case "light":
            case "sugar":
            case "voxel":
            case "sketch":
            case "plush":
            case "origami":
            default: {
                // Restrained 1px inner bevel for freeform backing plates.
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(px * 1.5f);
                p.setShader(new LinearGradient(0f, rect.top, 0f, rect.bottom,
                        new int[]{0x99FFFFFF, 0x268C7D6B, 0x33000000},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
                c.drawPath(shape, p);
                break;
            }
        }
        c.restore();
    }

    static byte[] renderVendorSlot(String slot, int size, String style,
                                   IconBackdrop globalBg, IconTone globalTone, int accentColor) throws IOException {
        return renderVendorSlot(null, slot, size, style, globalBg, globalTone, accentColor);
    }

    static byte[] renderVendorSlot(Context ctx, String slot, int size, String style,
                                   IconBackdrop globalBg, IconTone globalTone, int accentColor) throws IOException {
        if (slot == null || size <= 0) return null;
        BundledMask bundled = loadBundledMask(ctx);
        if (bundled != null) {
            if ("back".equals(slot)) return scalePngBytes(bundled.backPng, size);
            if ("mask".equals(slot)) return scalePngBytes(bundled.cutPng != null ? bundled.cutPng : bundled.backPng, size);
            if ("upon".equals(slot)) return scalePngBytes(bundled.uponPng, size);
        }
        StyleSpec spec = specFor(style, globalBg);
        RectF rect = plateRect(size, spec.platePadPct);
        switch (slot) {
            case "mask": {
                Bitmap bmp = renderMaskBitmap(size, spec.key, globalBg, spec.platePadPct);
                try {
                    return encodePng(bmp);
                } finally {
                    bmp.recycle();
                }
            }
            case "back": {
                if (!spec.hasBackPlate) return null;
                Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                try {
                    Canvas c = new Canvas(bmp);
                    drawBackPlate(c, rect, spec.key, globalBg, globalTone, accentColor);
                    return encodePng(bmp);
                } finally {
                    bmp.recycle();
                }
            }
            case "upon": {
                if (!spec.hasUponOverlay) return null;
                Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                try {
                    Canvas c = new Canvas(bmp);
                    drawUponOverlay(c, rect, spec.key, globalBg);
                    return encodePng(bmp);
                } finally {
                    bmp.recycle();
                }
            }
            default:
                return null;
        }
    }

    static StaticLayers renderStaticLayers(int size, String style, IconBackdrop globalBg,
                                           IconTone globalTone, int accentColor) throws IOException {
        return renderStaticLayers(null, size, style, globalBg, globalTone, accentColor);
    }

    static StaticLayers renderStaticLayers(Context ctx, int size, String style, IconBackdrop globalBg,
                                           IconTone globalTone, int accentColor) throws IOException {
        BundledMask bundled = loadBundledMask(ctx);
        StyleSpec spec = specFor(style, globalBg);
        byte[] back = renderVendorSlot(ctx, "back", size, spec.key, globalBg, globalTone, accentColor);
        byte[] mask = renderVendorSlot(ctx, "mask", size, spec.key, globalBg, globalTone, accentColor);
        byte[] upon = renderVendorSlot(ctx, "upon", size, spec.key, globalBg, globalTone, accentColor);
        float scale = bundled != null ? bundled.scale : spec.scaleFactor;
        return new StaticLayers(back, mask, upon, scale);
    }

    static Bitmap loadAppIconBitmap(PackageManager pm, ComponentName cn, int renderSize) {
        if (pm == null || cn == null || renderSize <= 0) return null;
        Drawable d = null;
        try {
            d = pm.getActivityIcon(cn);
        } catch (Throwable ignored) {
        }
        if (d == null) {
            try {
                d = pm.getApplicationIcon(cn.getPackageName());
            } catch (Throwable ignored) {
            }
        }
        if (d == null) return null;
        Bitmap bmp = Bitmap.createBitmap(renderSize, renderSize, Bitmap.Config.ARGB_8888);
        try {
            Canvas c = new Canvas(bmp);
            c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
            Drawable mutable = d.getConstantState() != null ? d.getConstantState().newDrawable().mutate() : d;
            mutable.setBounds(0, 0, renderSize, renderSize);
            mutable.draw(c);
            return bmp;
        } catch (Throwable ignored) {
            bmp.recycle();
            return null;
        }
    }

    private static Bitmap remapChampagneGold(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        // Sample border ring (~10% inset) to detect light low-saturation backgrounds (e.g. white cards).
        int edgeCount = 0;
        double sumLum = 0.0, sumSat = 0.0;
        int bx = Math.max(1, w / 10), by = Math.max(1, h / 10);
        for (int y = 0; y < h; y++) {
            int row = y * w;
            boolean yEdge = y < by || y >= h - by;
            for (int x = 0; x < w; x++) {
                if (!yEdge && x >= bx && x < w - bx) continue;
                int c = px[row + x];
                if (((c >>> 24) & 0xFF) < 180) continue;
                int r = (c >>> 16) & 0xFF, g = (c >>> 8) & 0xFF, b = c & 0xFF;
                int hi = Math.max(r, Math.max(g, b)), lo = Math.min(r, Math.min(g, b));
                sumLum += (0.299 * r + 0.587 * g + 0.114 * b) / 255.0;
                sumSat += hi == 0 ? 0.0 : (hi - lo) / (double) hi;
                edgeCount++;
            }
        }
        boolean lightBg = edgeCount > 0 && (sumLum / edgeCount) > 0.72 && (sumSat / edgeCount) < 0.22;

        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int a = (c >>> 24) & 0xFF;
            if (a == 0) continue;
            int r = (c >>> 16) & 0xFF;
            int g = (c >>> 8) & 0xFF;
            int b = c & 0xFF;
            float lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f;
            float t;
            int outA = a;
            if (lightBg) {
                int hi = Math.max(r, Math.max(g, b)), lo = Math.min(r, Math.min(g, b));
                float sat = hi == 0 ? 0f : (hi - lo) / (float) hi;
                if (lum > 0.80f && sat < 0.18f) {
                    // Suppress light neutral background so the obsidian plate shows through cleanly.
                    px[i] = 0;
                    continue;
                }
                float fgWeight = Math.min(1f, Math.max(0f, (1f - lum) * 0.85f + sat * 0.80f));
                t = Math.min(1f, Math.max(0f, 0.28f + fgWeight * 0.76f));
                outA = Math.min(255, Math.round(a * Math.min(1f, Math.max(0.18f, fgWeight * 1.45f))));
            } else {
                t = Math.min(1f, Math.max(0f, lum * 1.08f));
            }
            int nr, ng, nb;
            if (t < 0.55f) {
                float u = t / 0.55f;
                nr = Math.round(110 + (214 - 110) * u);
                ng = Math.round(83 + (180 - 83) * u);
                nb = Math.round(34 + (108 - 34) * u);
            } else {
                float u = (t - 0.55f) / 0.45f;
                nr = Math.round(214 + (245 - 214) * u);
                ng = Math.round(180 + (223 - 180) * u);
                nb = Math.round(108 + (158 - 108) * u);
            }
            px[i] = (outA << 24) | (nr << 16) | (ng << 8) | nb;
        }
        Bitmap dst = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        dst.setPixels(px, 0, w, 0, 0, w, h);
        return dst;
    }

    private static Bitmap pixelateAndPosterize(Bitmap src, int grid, int levels) {
        Bitmap small = Bitmap.createScaledBitmap(src, grid, grid, true);
        try {
            if (levels > 1) {
                int w = small.getWidth(), h = small.getHeight();
                int[] px = new int[w * h];
                small.getPixels(px, 0, w, 0, 0, w, h);
                float step = 255f / (levels - 1);
                for (int i = 0; i < px.length; i++) {
                    int c = px[i];
                    int a = (c >>> 24) & 0xFF;
                    if (a < 64) {
                        px[i] = 0;
                        continue;
                    }
                    int r = Math.round(Math.round(((c >>> 16) & 0xFF) / step) * step);
                    int g = Math.round(Math.round(((c >>> 8) & 0xFF) / step) * step);
                    int b = Math.round(Math.round((c & 0xFF) / step) * step);
                    px[i] = 0xFF000000 | (Math.min(255, r) << 16) | (Math.min(255, g) << 8) | Math.min(255, b);
                }
                small.setPixels(px, 0, w, 0, 0, w, h);
            }
            return Bitmap.createScaledBitmap(small, src.getWidth(), src.getHeight(), false);
        } finally {
            if (small != src) small.recycle();
        }
    }

    private static Bitmap ditherMac84(Bitmap src, int grid) {
        Bitmap small = Bitmap.createScaledBitmap(src, grid, grid, true);
        try {
            int w = small.getWidth(), h = small.getHeight();
            int[] px = new int[w * h];
            small.getPixels(px, 0, w, 0, 0, w, h);
            for (int y = 0; y < h; y++) {
                int row = y * w;
                int by = (y & 3) * 4;
                for (int x = 0; x < w; x++) {
                    int c = px[row + x];
                    int a = (c >>> 24) & 0xFF;
                    if (a < 64) {
                        px[row + x] = 0xFFFFFFFF;
                        continue;
                    }
                    float lum = (0.299f * ((c >>> 16) & 0xFF)
                            + 0.587f * ((c >>> 8) & 0xFF)
                            + 0.114f * (c & 0xFF)) / 255f;
                    float threshold = BAYER_4X4[by + (x & 3)];
                    px[row + x] = lum > threshold ? 0xFFFFFFFF : 0xFF000000;
                }
            }
            small.setPixels(px, 0, w, 0, 0, w, h);
            return Bitmap.createScaledBitmap(small, src.getWidth(), src.getHeight(), false);
        } finally {
            if (small != src) small.recycle();
        }
    }

    private static Bitmap softenKcute(Bitmap src) {
        Bitmap dst = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(dst);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        ColorMatrix sat = new ColorMatrix();
        sat.setSaturation(0.78f);
        ColorMatrix warm = new ColorMatrix(new float[]{
            1.02f, 0f, 0f, 0f, 10f,
            0f, 1.00f, 0f, 0f, 8f,
            0f, 0f, 0.96f, 0f, 6f,
            0f, 0f, 0f, 1f, 0f
        });
        sat.postConcat(warm);
        p.setColorFilter(new ColorMatrixColorFilter(sat));
        c.drawBitmap(src, 0f, 0f, p);
        return dst;
    }

    private static Bitmap liftLineMonochrome(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int a = (c >>> 24) & 0xFF;
            if (a == 0) continue;
            int r = (c >>> 16) & 0xFF;
            int g = (c >>> 8) & 0xFF;
            int b = c & 0xFF;
            float lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f;
            int v = Math.min(255, Math.round(190 + lum * 65));
            px[i] = (a << 24) | (v << 16) | (v << 8) | v;
        }
        Bitmap dst = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        dst.setPixels(px, 0, w, 0, 0, w, h);
        return dst;
    }

    static Bitmap stylizeAppIcon(Bitmap rawApp, int targetSize, int inset, String style,
                                 IconBackdrop globalBg, IconTone globalTone, int accentColor) {
        return stylizeAppIcon(null, rawApp, targetSize, inset, style, globalBg, globalTone, accentColor);
    }

    static Bitmap stylizeAppIcon(Context ctx, Bitmap rawApp, int targetSize, int inset, String style,
                                 IconBackdrop globalBg, IconTone globalTone, int accentColor) {
        if (rawApp == null || rawApp.isRecycled() || targetSize <= 0) return null;
        StyleSpec spec = specFor(style, globalBg);
        BundledMask bundled = loadBundledMask(ctx);
        Bitmap out = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888);
        Canvas outCanvas = new Canvas(out);
        int innerSize = Math.max(1, targetSize - 2 * inset);
        RectF targetRect = new RectF(inset, inset, inset + innerSize, inset + innerSize);

        Bitmap processed = null;
        Bitmap backBmp = null;
        Bitmap cutBmp = null;
        Bitmap uponBmp = null;
        Bitmap maskedFg = null;
        try {
            String s = spec.key;
            if (("glass".equals(s) || "line".equals(s)) && globalBg != null && globalBg.hasPlate()) {
                Paint fgPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                Bitmap fgSrc = "line".equals(s) ? liftLineMonochrome(rawApp) : rawApp;
                processed = fgSrc == rawApp ? null : fgSrc;
                BackdropRenderer.drawForegroundOnBackdrop(outCanvas, targetRect, fgSrc, globalTone, globalBg, fgPaint, null);
                return out;
            }

            if ("blackgold".equals(s)) {
                processed = remapChampagneGold(rawApp);
            } else if ("kcute".equals(s)) {
                processed = softenKcute(rawApp);
            } else if ("dotmatrix".equals(s)) {
                processed = pixelateAndPosterize(rawApp, 24, 6);
            } else if ("win95".equals(s)) {
                processed = pixelateAndPosterize(rawApp, 28, 5);
            } else if ("mac84".equals(s)) {
                processed = ditherMac84(rawApp, 32);
            } else if ("line".equals(s)) {
                processed = liftLineMonochrome(rawApp);
            }

            Bitmap drawSrc = processed != null ? processed : rawApp;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            if (globalTone != null && globalTone.filter != null && !"blackgold".equals(s) && !"mac84".equals(s)) {
                p.setColorFilter(globalTone.filter);
            }

            if (bundled != null && bundled.backPng != null) {
                backBmp = BitmapFactory.decodeByteArray(bundled.backPng, 0, bundled.backPng.length);
                if (backBmp != null) {
                    Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                    outCanvas.drawBitmap(backBmp, null, targetRect, bp);

                    maskedFg = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888);
                    Canvas fgCanvas = new Canvas(maskedFg);
                    float side = innerSize * bundled.scale;
                    float cx = targetRect.centerX(), cy = targetRect.centerY();
                    RectF dst = new RectF(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f);
                    if (bundled.cutPng != null) {
                        cutBmp = BitmapFactory.decodeByteArray(bundled.cutPng, 0, bundled.cutPng.length);
                    }
                    if (cutBmp != null) {
                        Paint cp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                        fgCanvas.drawBitmap(cutBmp, null, targetRect, cp);
                        Paint srcIn = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                        if (p.getColorFilter() != null) srcIn.setColorFilter(p.getColorFilter());
                        srcIn.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
                        fgCanvas.drawBitmap(drawSrc, null, dst, srcIn);
                    } else {
                        Path innerClip = new Path();
                        float r = side * 0.22f;
                        innerClip.addRoundRect(dst, r, r, Path.Direction.CW);
                        fgCanvas.save();
                        fgCanvas.clipPath(innerClip);
                        fgCanvas.drawBitmap(drawSrc, null, dst, p);
                        fgCanvas.restore();
                    }
                    Paint compP = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                    outCanvas.drawBitmap(maskedFg, 0f, 0f, compP);

                    if (bundled.uponPng != null) {
                        uponBmp = BitmapFactory.decodeByteArray(bundled.uponPng, 0, bundled.uponPng.length);
                        if (uponBmp != null) {
                            outCanvas.drawBitmap(uponBmp, null, targetRect, compP);
                        }
                    }
                    return out;
                }
            }

            // Align closed edge-to-edge masks with normalized 280/288 (~94.6% target content ratio 212/224) adapted icons.
            RectF shapeRect = targetRect;
            if (!spec.hasBackPlate && inset == 0) {
                float pad = innerSize * 0.027f;
                shapeRect = new RectF(targetRect.left + pad, targetRect.top + pad,
                        targetRect.right - pad, targetRect.bottom - pad);
            }
            Path clipPath = buildShapePath(shapeRect, s, globalBg);
            outCanvas.save();
            outCanvas.clipPath(clipPath);
            if (spec.hasBackPlate) {
                drawBackPlate(outCanvas, shapeRect, s, globalBg, globalTone, accentColor);
                float side = shapeRect.width() * spec.scaleFactor;
                float cx = shapeRect.centerX(), cy = shapeRect.centerY();
                RectF dst = new RectF(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f);
                outCanvas.drawBitmap(drawSrc, null, dst, p);
            } else {
                // Edge-to-edge fill inside the unified contour (scale gently slightly above 1.0 to hide rounded corners of raw icons).
                float padOut = shapeRect.width() * 0.04f;
                RectF dst = new RectF(shapeRect.left - padOut, shapeRect.top - padOut,
                        shapeRect.right + padOut, shapeRect.bottom + padOut);
                outCanvas.drawBitmap(drawSrc, null, dst, p);
            }
            outCanvas.restore();

            if (spec.hasUponOverlay) {
                drawUponOverlay(outCanvas, shapeRect, s, globalBg);
            }
            return out;
        } finally {
            if (processed != null && processed != rawApp && !processed.isRecycled()) processed.recycle();
            if (backBmp != null && !backBmp.isRecycled()) backBmp.recycle();
            if (cutBmp != null && !cutBmp.isRecycled()) cutBmp.recycle();
            if (uponBmp != null && !uponBmp.isRecycled()) uponBmp.recycle();
            if (maskedFg != null && !maskedFg.isRecycled()) maskedFg.recycle();
        }
    }

    private static Bitmap makeSampleIcon(int px, int index) {
        Bitmap bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float r = px * 0.22f;
        RectF body = new RectF(px * 0.05f, px * 0.05f, px * 0.95f, px * 0.95f);
        if (index == 0) {
            p.setShader(new LinearGradient(0f, 0f, px, px, 0xFF2B7FFF, 0xFF14C2FF, Shader.TileMode.CLAMP));
            c.drawRoundRect(body, r, r, p);
            p.setShader(null);
            p.setColor(Color.WHITE);
            c.drawCircle(px * 0.5f, px * 0.44f, px * 0.19f, p);
            c.drawRoundRect(new RectF(px * 0.26f, px * 0.66f, px * 0.74f, px * 0.78f),
                    px * 0.06f, px * 0.06f, p);
        } else if (index == 1) {
            p.setShader(new LinearGradient(0f, 0f, 0f, px, 0xFFFF6B5B, 0xFFFF3366, Shader.TileMode.CLAMP));
            c.drawRoundRect(body, r, r, p);
            p.setShader(null);
            p.setColor(Color.WHITE);
            Path tri = new Path();
            tri.moveTo(px * 0.40f, px * 0.30f);
            tri.lineTo(px * 0.72f, px * 0.50f);
            tri.lineTo(px * 0.40f, px * 0.70f);
            tri.close();
            c.drawPath(tri, p);
        } else {
            p.setShader(new LinearGradient(0f, 0f, px, px, 0xFF34C759, 0xFF0A8F4A, Shader.TileMode.CLAMP));
            c.drawRoundRect(body, r, r, p);
            p.setShader(null);
            p.setColor(Color.WHITE);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(px * 0.09f);
            p.setStrokeCap(Paint.Cap.ROUND);
            c.drawCircle(px * 0.5f, px * 0.5f, px * 0.22f, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(px * 0.5f, px * 0.5f, px * 0.08f, p);
        }
        return bmp;
    }

    static List<Pair<Bitmap, Bitmap>> renderPreviewSamples(Context ctx, String style,
                                                           IconBackdrop globalBg, IconTone globalTone,
                                                           int accentColor, int px) {
        List<Pair<Bitmap, Bitmap>> out = new ArrayList<>(3);
        int size = Math.max(48, px);
        for (int i = 0; i < 3; i++) {
            Bitmap raw = makeSampleIcon(size, i);
            Bitmap styled = stylizeAppIcon(ctx, raw, size, 0, style, globalBg, globalTone, accentColor);
            out.add(new Pair<>(raw, styled != null ? styled : raw));
        }
        return out;
    }
}
