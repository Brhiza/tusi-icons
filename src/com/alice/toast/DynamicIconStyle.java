package com.alice.toast;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import iconkit.ThemeArchive;
import iconkit.ThemeVendorRules;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Single-source Style Studio adapter shared by ThemeExport (ITZ/MTZ/HWT/HNT/THEME/Magisk)
 * and PackWriter/IconTone.Profile (personalized APK dynamic icons).
 */
final class DynamicIconStyle {
    enum Role {
        NONE,
        BASE_CALENDAR,
        BASE_CLOCK,
        OVERLAY_CLOCK,
        OVERLAY_CALENDAR_DIGIT,
        BASE_WEATHER
    }

    private static final String DEFAULT_KEY_CALENDAR = "t/dynamic_calendar";
    private static final String DEFAULT_KEY_CLOCK = "t/dynamic_clock";
    private static final String DEFAULT_KEY_WEATHER = "t/dynamic_weather";

    private DynamicIconStyle() {}

    static Role classifyThemeAsset(String relPath, boolean hasClockBg) {
        if (relPath == null || relPath.isEmpty()) return Role.NONE;
        if ("dynamic/calendar_bg.png".equals(relPath) || "dynamic/calendar_bg_dark.png".equals(relPath)) {
            return Role.BASE_CALENDAR;
        }
        if ("dynamic/clock_bg.png".equals(relPath)) {
            return Role.BASE_CLOCK;
        }
        if ("dynamic/clock_dial.png".equals(relPath)) {
            return hasClockBg ? Role.OVERLAY_CLOCK : Role.BASE_CLOCK;
        }
        if ("dynamic/clock_hour.png".equals(relPath)
                || "dynamic/clock_minute.png".equals(relPath)
                || "dynamic/clock_second.png".equals(relPath)) {
            return Role.OVERLAY_CLOCK;
        }
        if (relPath.startsWith("dynamic/calendar_digit_") && relPath.endsWith(".png")) {
            return Role.OVERLAY_CALENDAR_DIGIT;
        }
        if (relPath.startsWith("dynamic/weather_") && relPath.endsWith(".png")) {
            return Role.BASE_WEATHER;
        }
        return Role.NONE;
    }

    static Role classifyApkDrawable(String entryName) {
        if (entryName == null || entryName.isEmpty()) return Role.NONE;
        String base = entryName;
        int slash = base.lastIndexOf('/');
        if (slash >= 0) base = base.substring(slash + 1);
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        if ("ic_dynamic_calendar".equals(base)) return Role.BASE_CALENDAR;
        if ("ic_dynamic_clock_background".equals(base)) return Role.BASE_CLOCK;
        if ("ic_dynamic_clock_hour_hand".equals(base)
                || "ic_dynamic_clock_minute_hand".equals(base)
                || "ic_dynamic_clock_second_hand".equals(base)) {
            return Role.OVERLAY_CLOCK;
        }
        if (base.startsWith("ic_dynamic_weather_")) return Role.BASE_WEATHER;
        return Role.NONE;
    }

    static String kindKey(Role role, String calendarSelKey, String clockSelKey, String weatherSelKey) {
        switch (role) {
            case BASE_CALENDAR:
            case OVERLAY_CALENDAR_DIGIT:
                return (calendarSelKey != null && !calendarSelKey.isEmpty()) ? calendarSelKey : DEFAULT_KEY_CALENDAR;
            case BASE_CLOCK:
            case OVERLAY_CLOCK:
                return (clockSelKey != null && !clockSelKey.isEmpty()) ? clockSelKey : DEFAULT_KEY_CLOCK;
            case BASE_WEATHER:
                return (weatherSelKey != null && !weatherSelKey.isEmpty()) ? weatherSelKey : DEFAULT_KEY_WEATHER;
            default:
                return null;
        }
    }

    static int handSafeFgStyle(int fgStyle, boolean isDarkPlate, boolean isLightPlate) {
        switch (fgStyle) {
            case IconTone.FG_OUTLINE_WHITE:
                return IconTone.FG_MONO_WHITE;
            case IconTone.FG_OUTLINE_CUSTOM:
                return IconTone.FG_MONO_CUSTOM;
            case IconTone.FG_OUTLINE_BRAND:
                return IconTone.FG_TINTED_GLASS;
            case IconTone.FG_PHOSPHOR:
                return isLightPlate ? IconTone.FG_MONO_CHARCOAL : IconTone.FG_PHOSPHOR;
            case IconTone.FG_INK_OUTLINE:
            case IconTone.FG_LINE_NEON:
            case IconTone.FG_DOT_MATRIX:
            case IconTone.FG_HALFTONE_DITHER:
            case IconTone.FG_RISOGRAPH:
            case IconTone.FG_STICKER_BORDER:
            case IconTone.FG_EXTRUDE_3D:
            case IconTone.FG_VOXEL_Y2K:
                return isDarkPlate ? IconTone.FG_MONO_WHITE
                        : (isLightPlate ? IconTone.FG_MONO_CHARCOAL : IconTone.FG_ORIGINAL);
            case IconTone.FG_METAL_RELIEF:
            case IconTone.FG_DEBOSSED:
            case IconTone.FG_DUOTONE_REMAP:
            case IconTone.FG_METAL_REMAP:
            case IconTone.FG_ACCENT_REMAP:
            case IconTone.FG_MINIMAL_IOS18:
            case IconTone.FG_SDF_RELIGHT:
            case IconTone.FG_CEL_GOUACHE:
            case IconTone.FG_GRADIENT_MAP:
                return isDarkPlate ? IconTone.FG_MONO_WHITE
                        : (isLightPlate ? IconTone.FG_MONO_CHARCOAL : fgStyle);
            default:
                return fgStyle;
        }
    }

    static float clampScaledSide(int targetSize, float baseSide, float fill, float userScale) {
        if (userScale <= 1.0f) return Math.max(1f, baseSide * userScale);
        float desired = baseSide * userScale;
        float canvasSafe = Math.max(1f, targetSize - 4f);
        float maxNoClip = canvasSafe / Math.max(0.1f, fill);
        return Math.min(desired, Math.max(baseSide, maxNoClip));
    }

    static float measureOpaqueFill(Bitmap raw) {
        if (raw == null || raw.isRecycled()) return 1f;
        int w = raw.getWidth(), h = raw.getHeight();
        int step = Math.max(1, Math.min(w, h) / 72);
        int minX = w, minY = h, maxX = -1, maxY = -1;
        for (int y = 0; y < h; y += step) {
            for (int x = 0; x < w; x += step) {
                if (((raw.getPixel(x, y) >>> 24) & 0xFF) > 12) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < minX || maxY < minY) return 1f;
        return Math.max((maxX - minX + 1f) / w, (maxY - minY + 1f) / h);
    }

    static void compositeWeatherPill(Canvas c, RectF pillArea, int targetSize,
                                     ThemeArchive.DynamicMeta m, float cyRatio) {
        float side = Math.min(pillArea.width(), pillArea.height());
        float cx = pillArea.centerX();
        float cy = pillArea.top + pillArea.height() * cyRatio;
        float pillW = Math.max(side * 0.56f, targetSize * 0.44f);
        float pillH = Math.max(side * 0.23f, targetSize * 0.19f);
        float x0 = cx - pillW / 2f, y0 = cy - pillH / 2f, x1 = cx + pillW / 2f, y1 = cy + pillH / 2f;
        float radius = Math.min(pillH / 2f, Math.max(0f, m.weatherPillRadius * (side / 182f)));

        int fillRaw = parseColorSafe(m.weatherPillFill, 0xDC1E293B);
        double lum = 0.2126 * Color.red(fillRaw) + 0.7152 * Color.green(fillRaw) + 0.0722 * Color.blue(fillRaw);
        int pillFill, pillBorder;
        if (lum > 115.0) {
            int txtCol = parseColorSafe(m.weatherTextColor, 0xFF2C2623);
            pillFill = Color.argb(232, Color.red(txtCol), Color.green(txtCol), Color.blue(txtCol));
            pillBorder = Color.argb(204, Color.red(fillRaw), Color.green(fillRaw), Color.blue(fillRaw));
        } else {
            pillFill = Color.argb(Math.max(220, Color.alpha(fillRaw)),
                    Color.red(fillRaw), Color.green(fillRaw), Color.blue(fillRaw));
            pillBorder = parseColorSafe(m.weatherPillBorder, 0);
        }

        float dy = Math.max(2f, Math.round(side * 0.01f));
        Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG);
        pp.setStyle(Paint.Style.FILL);
        pp.setColor(Color.argb(72, 0, 0, 0));
        c.drawRoundRect(new RectF(x0, y0 + dy, x1, y1 + dy), radius, radius, pp);

        pp.setColor(pillFill);
        c.drawRoundRect(new RectF(x0, y0, x1, y1), radius, radius, pp);

        if (Color.alpha(pillBorder) > 0) {
            float strokeW = Math.max(1.5f, m.weatherPillBorderWidth * (side / 182f));
            float halfStroke = strokeW / 2f;
            float strokeRad = Math.max(0f, radius - halfStroke);
            pp.setStyle(Paint.Style.STROKE);
            pp.setStrokeWidth(strokeW);
            pp.setColor(pillBorder);
            c.drawRoundRect(new RectF(x0 + halfStroke, y0 + halfStroke, x1 - halfStroke, y1 - halfStroke),
                    strokeRad, strokeRad, pp);
        }
    }

    static RectF dynamicPlateRect(ThemeArchive.Format format, int targetSize, int targetInset) {
        if (format == null) {
            return new RectF(0f, 0f, targetSize, targetSize);
        }
        int baseCanvas = Math.max(1, format.canvas());
        int pi = Math.round(ThemeVendorRules.plateInset(format) * (targetSize / (float) baseCanvas));
        if (pi == 0 && targetInset > 0) pi = targetInset;
        pi = Math.max(0, Math.min(pi, targetSize / 4));
        return new RectF(pi, pi, targetSize - pi, targetSize - pi);
    }

    static void drawBaseLayer(Canvas canvas, int targetSize, int targetInset, ThemeArchive.Format format,
                              Bitmap raw, RectF unplatedDst, IconTone active, IconBackdrop bg,
                              Paint paint, boolean lockCenter, BooleanSupplier cancelled) {
        if (bg != null && bg.hasPlate()) {
            RectF plateArea = dynamicPlateRect(format, targetSize, targetInset);
            BackdropRenderer.drawForegroundOnBackdrop(canvas, plateArea, raw, active, bg, paint, cancelled, lockCenter);
        } else if ((bg != null && bg.hasOverlay()) || (active != null && (active.hasPixelEffect() || active.hasPreGrade()))) {
            IconTone noScale = active == null ? null : active.withoutScale();
            BackdropRenderer.drawForegroundOnBackdrop(canvas, unplatedDst, raw, noScale, bg, paint, cancelled, lockCenter);
        } else {
            paint.setColorFilter(active == null ? null : active.filter);
            canvas.drawBitmap(raw, null, unplatedDst, paint);
            paint.setColorFilter(null);
        }
    }

    static void drawOverlayLayer(Canvas canvas, int targetSize, int targetInset, ThemeArchive.Format format,
                                 Bitmap layerRaw, Bitmap refBase, RectF unplatedDst, IconTone active,
                                 IconBackdrop bg, Paint paint, boolean lockCenter, BooleanSupplier cancelled) {
        drawOverlayLayer(canvas, targetSize, targetInset, format, layerRaw, refBase, unplatedDst,
                active, bg, paint, lockCenter, Float.NaN, cancelled);
    }

    static void drawOverlayLayer(Canvas canvas, int targetSize, int targetInset, ThemeArchive.Format format,
                                 Bitmap layerRaw, Bitmap refBase, RectF unplatedDst, IconTone active,
                                 IconBackdrop bg, Paint paint, boolean lockCenter, float surfaceLumHint,
                                 BooleanSupplier cancelled) {
        if (bg != null && bg.hasPlate()) {
            RectF plateArea = dynamicPlateRect(format, targetSize, targetInset);
            BackdropRenderer.drawOverlayLayerForBackdrop(
                    canvas, plateArea, layerRaw, refBase, active, bg, paint, lockCenter, surfaceLumHint, cancelled);
        } else if (active != null && (active.hasPixelEffect() || active.hasPreGrade())) {
            IconTone noScale = active.withoutScale();
            BackdropRenderer.drawOverlayLayerForBackdrop(
                    canvas, unplatedDst, layerRaw, refBase, noScale, null, paint, lockCenter, surfaceLumHint, cancelled);
        } else {
            paint.setColorFilter(active == null ? null : active.filter);
            canvas.drawBitmap(layerRaw, null, unplatedDst, paint);
            paint.setColorFilter(null);
        }
    }

    static float measureBlendedLuminance(Bitmap bmp, RectF region, float fallbackLum) {
        if (bmp == null || bmp.isRecycled()) return fallbackLum;
        int w = bmp.getWidth(), h = bmp.getHeight();
        int x0 = region == null ? 0 : Math.max(0, Math.min(w - 1, Math.round(region.left)));
        int y0 = region == null ? 0 : Math.max(0, Math.min(h - 1, Math.round(region.top)));
        int x1 = region == null ? w : Math.max(x0 + 1, Math.min(w, Math.round(region.right)));
        int y1 = region == null ? h : Math.max(y0 + 1, Math.min(h, Math.round(region.bottom)));
        int rw = x1 - x0, rh = y1 - y0;
        int step = Math.max(1, Math.min(rw, rh) / 24);
        double sum = 0.0;
        int count = 0;
        for (int y = y0; y < y1; y += step) {
            for (int x = x0; x < x1; x += step) {
                int px = bmp.getPixel(x, y);
                float a = ((px >>> 24) & 0xFF) / 255f;
                sum += a * pureLuminance(px) + (1f - a) * fallbackLum;
                count++;
            }
        }
        return count == 0 ? fallbackLum : (float) (sum / count);
    }

    static float measureOpaqueLuminance(Bitmap bmp, RectF region, float fallbackLum) {
        if (bmp == null || bmp.isRecycled()) return fallbackLum;
        int w = bmp.getWidth(), h = bmp.getHeight();
        int x0 = region == null ? 0 : Math.max(0, Math.min(w - 1, Math.round(region.left)));
        int y0 = region == null ? 0 : Math.max(0, Math.min(h - 1, Math.round(region.top)));
        int x1 = region == null ? w : Math.max(x0 + 1, Math.min(w, Math.round(region.right)));
        int y1 = region == null ? h : Math.max(y0 + 1, Math.min(h, Math.round(region.bottom)));
        int rw = x1 - x0, rh = y1 - y0;
        int step = Math.max(1, Math.min(rw, rh) / 24);
        double sum = 0.0;
        int count = 0;
        for (int y = y0; y < y1; y += step) {
            for (int x = x0; x < x1; x += step) {
                int px = bmp.getPixel(x, y);
                if (((px >>> 24) & 0xFF) < 96) continue;
                sum += pureLuminance(px);
                count++;
            }
        }
        return count < 6 ? fallbackLum : (float) (sum / count);
    }

    static float measureDiskLuminance(Bitmap bmp, float cx, float cy, float innerR, float outerR, float fallbackLum) {
        if (bmp == null || bmp.isRecycled()) return fallbackLum;
        int w = bmp.getWidth(), h = bmp.getHeight();
        int x0 = Math.max(0, Math.round(cx - outerR));
        int y0 = Math.max(0, Math.round(cy - outerR));
        int x1 = Math.min(w, Math.round(cx + outerR));
        int y1 = Math.min(h, Math.round(cy + outerR));
        float r0sq = innerR * innerR, r1sq = outerR * outerR;
        int step = Math.max(1, Math.round(outerR / 14f));
        double sum = 0.0;
        int count = 0;
        for (int y = y0; y < y1; y += step) {
            float dy = y - cy;
            for (int x = x0; x < x1; x += step) {
                float dx = x - cx;
                float dsq = dx * dx + dy * dy;
                if (dsq < r0sq || dsq > r1sq) continue;
                int px = bmp.getPixel(x, y);
                if (((px >>> 24) & 0xFF) < 96) continue;
                sum += pureLuminance(px);
                count++;
            }
        }
        return count < 8 ? fallbackLum : (float) (sum / count);
    }

    static float measureRenderedClockLum(int targetSize, int targetInset, ThemeArchive.Format format,
                                         Bitmap dialBase, RectF unplatedDst, IconTone active, IconBackdrop bg,
                                         BooleanSupplier cancelled) {
        if (dialBase == null || dialBase.isRecycled()) {
            return isDarkPlateSafe(bg, active) ? 0.14f : 0.86f;
        }
        Bitmap tmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888);
        try {
            Canvas c = new Canvas(tmp);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            drawBaseLayer(c, targetSize, targetInset, format, dialBase, unplatedDst, active, bg, p, true, cancelled);
            float side = bg != null && bg.hasPlate()
                    ? Math.min(weatherPillContentBounds(format, targetSize, targetInset, unplatedDst, bg).width(),
                            weatherPillContentBounds(format, targetSize, targetInset, unplatedDst, bg).height())
                    : Math.min(unplatedDst.width(), unplatedDst.height());
            float fallback = isDarkPlateSafe(bg, active) ? 0.14f : 0.86f;
            return measureDiskLuminance(tmp, targetSize / 2f, targetSize / 2f, side * 0.08f, side * 0.34f, fallback);
        } finally {
            tmp.recycle();
        }
    }

    static RectF resolveRenderedCardRect(Bitmap rendered, RectF searchBounds, RectF fallback) {
        if (rendered == null || rendered.isRecycled()) return fallback;
        int w = rendered.getWidth(), h = rendered.getHeight();
        int x0 = Math.max(0, Math.round(searchBounds.left));
        int y0 = Math.max(0, Math.round(searchBounds.top));
        int x1 = Math.min(w, Math.round(searchBounds.right));
        int y1 = Math.min(h, Math.round(searchBounds.bottom));
        int minX = x1, minY = y1, maxX = -1, maxY = -1;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                if (((rendered.getPixel(x, y) >>> 24) & 0xFF) > 120) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < minX || maxY < minY) return fallback;
        return new RectF(minX, minY, maxX + 1, maxY + 1);
    }

    private static int parseColorSafe(String argbHex, int fallback) {
        if (argbHex == null || argbHex.isEmpty()) return fallback;
        try {
            return Color.parseColor(argbHex);
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    /**
     * Renders a styled calendar day in two clean stages:
     * 1) Run the clean `calendar_bg.png` through Style Studio (never baking text before FG_MONO_WHITE / glass).
     * 2) Draw the day digits on top, measuring actual post-processed surface luminance when Style Studio is active
     *    so white-on-white and dark-on-dark digits cannot occur under any preset.
     */
    static void drawCalendarDayStyled(Canvas canvas, int targetSize, int targetInset, ThemeArchive.Format format,
                                      Bitmap bg, int day, Typeface tf, ThemeArchive.DynamicMeta meta,
                                      RectF unplatedDst, IconTone active, IconBackdrop bd,
                                      BooleanSupplier cancelled) {
        boolean hasStyleOverride = (bd != null && bd.hasPlate())
                || (active != null && (active.hasPixelEffect() || Math.abs(active.brightness) >= 18 || active.contrast >= 25));
        int flags = meta.calendarAntiAlias ? (Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG) : 0;
        Paint imgPaint = new Paint(flags);

        Bitmap baseLayer = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888);
        try {
            Canvas bc = new Canvas(baseLayer);
            drawBaseLayer(bc, targetSize, targetInset, format, bg, unplatedDst, active, bd, imgPaint, false, cancelled);
            canvas.drawBitmap(baseLayer, 0f, 0f, imgPaint);

            RectF contentArea;
            if (bd != null && bd.hasPlate()) {
                RectF slot = weatherPillContentBounds(format, targetSize, targetInset, unplatedDst, bd);
                float fgScale = Math.min(1f, bd.iconScaleFactor() * (active == null ? 1f : active.scaleFactor()));
                float hw = slot.width() * fgScale / 2f;
                float hh = slot.height() * fgScale / 2f;
                contentArea = new RectF(slot.centerX() - hw, slot.centerY() - hh,
                        slot.centerX() + hw, slot.centerY() + hh);
            } else {
                contentArea = resolveRenderedCardRect(baseLayer, unplatedDst, unplatedDst);
            }
            float side = Math.min(contentArea.width(), contentArea.height());
            if (bd != null && bd.hasPlate()) {
                // Keep digits scaled consistently relative to the actual rendered calendar face inside the plate.
                side = Math.min(contentArea.width(), contentArea.height());
            } else {
                side = unplatedDst.width();
            }
            float cx = (bd != null && bd.hasPlate())
                    ? contentArea.left + contentArea.width() * meta.calendarDateX
                    : unplatedDst.left + unplatedDst.width() * meta.calendarDateX;
            float cy = (bd != null && bd.hasPlate())
                    ? contentArea.top + contentArea.height() * meta.calendarDateY
                    : unplatedDst.top + unplatedDst.height() * meta.calendarDateY;
            float textPx = Math.max(8f, side * meta.calendarDateSize);

            int textColor = parseColorSafe(meta.calendarDateColor, 0xFF222222);
            int shadowColor = parseColorSafe(meta.calendarDateShadowColor, 0);
            int strokeColor = parseColorSafe(meta.calendarDateStrokeColor, 0);
            if (hasStyleOverride) {
                RectF samplePatch = new RectF(cx - side * 0.22f, cy - side * 0.16f,
                        cx + side * 0.22f, cy + side * 0.16f);
                float fallback = (bd != null && bd.hasPlate())
                        ? (isDarkPlateSafe(bd, active) ? 0.14f : 0.86f)
                        : (IconBackdrop.needsDarkPreview(bd, active) ? 0.12f : 0.88f);
                float patchLum = measureBlendedLuminance(baseLayer, samplePatch, fallback);
                int autoContrast = patchLum > 0.48f ? 0xFF1E293B : 0xFFFFFFFF;
                if (active != null && active.fgStyle == IconTone.FG_MONO_CUSTOM
                        && Math.abs(pureLuminance(active.fgCustomColor) - patchLum) >= 0.25) {
                    textColor = active.fgCustomColor;
                } else {
                    textColor = autoContrast;
                }
                shadowColor = textColor == 0xFFFFFFFF ? 0x48000000 : 0x26FFFFFF;
                strokeColor = 0;
            }

            String text = Integer.toString(day);
            Paint tp = new Paint(meta.calendarAntiAlias ? (Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG) : 0);
            if (tf != null) tp.setTypeface(tf);
            tp.setTextSize(textPx);
            tp.setTextAlign(Paint.Align.LEFT);
            Rect bounds = new Rect();
            tp.getTextBounds(text, 0, text.length(), bounds);
            float tx = cx - bounds.exactCenterX();
            float ty = cy - bounds.exactCenterY();

            canvas.save();
            if (Math.abs(meta.calendarDateRotate) > 0.05f) {
                canvas.rotate(-meta.calendarDateRotate, cx, cy);
            }
            if (Color.alpha(shadowColor) > 0 && (hasStyleOverride || Math.abs(meta.calendarDateShadowDy) > 0.001f)) {
                float dy = hasStyleOverride ? Math.max(1.2f, side * 0.012f) : side * meta.calendarDateShadowDy;
                tp.setStyle(Paint.Style.FILL);
                tp.setColor(shadowColor);
                canvas.drawText(text, tx, ty + dy, tp);
            }
            float strokeW = side * meta.calendarDateStrokeWidth;
            if (Color.alpha(strokeColor) > 0 && strokeW > 0.2f) {
                tp.setStyle(Paint.Style.STROKE);
                tp.setStrokeWidth(strokeW * 2f);
                tp.setStrokeJoin(Paint.Join.ROUND);
                tp.setColor(strokeColor);
                canvas.drawText(text, tx, ty, tp);
            }
            tp.setStyle(Paint.Style.FILL);
            tp.setColor(textColor);
            canvas.drawText(text, tx, ty, tp);
            canvas.restore();
        } finally {
            baseLayer.recycle();
        }
    }

    static RectF weatherPillContentBounds(ThemeArchive.Format format, int targetSize, int targetInset,
                                          RectF unplatedDst, IconBackdrop bg) {
        if (bg != null && bg.hasPlate()) {
            return BackdropRenderer.foregroundContentRect(dynamicPlateRect(format, targetSize, targetInset), bg);
        }
        return unplatedDst;
    }

    private static String hexArgb(int color) {
        return String.format(Locale.ROOT, "#%08X", color);
    }

    private static double pureLuminance(int argb) {
        double r = linearCh(((argb >>> 16) & 0xFF) / 255.0);
        double g = linearCh(((argb >>> 8) & 0xFF) / 255.0);
        double b = linearCh((argb & 0xFF) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double linearCh(double s) {
        return s <= 0.04045 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    private static boolean isDarkPlateSafe(IconBackdrop bg, IconTone tone) {
        if (bg == null || !bg.hasPlate()) return false;
        if (bg.style == IconBackdrop.STYLE_DARK || bg.isOutline()) return true;
        if (bg.isGlass()) return !(bg.glassTint == IconBackdrop.GLASS_TINT_FROST && bg.fillOpacity >= 45);
        if (bg.style == IconBackdrop.STYLE_KEYCAP) return bg.plateVariant == 0 || bg.plateVariant == 3;
        if (bg.style == IconBackdrop.STYLE_BEZEL || bg.style == IconBackdrop.STYLE_ACRYLIC
                || bg.style == IconBackdrop.STYLE_CARTRIDGE || bg.style == IconBackdrop.STYLE_CRT
                || bg.style == IconBackdrop.STYLE_PRISM) {
            return true;
        }
        if (bg.style == IconBackdrop.STYLE_SCULPT) return bg.plateVariant == 1;
        if (bg.style == IconBackdrop.STYLE_FRAME || bg.style == IconBackdrop.STYLE_STAMP) return bg.plateVariant == 2;
        if (bg.style == IconBackdrop.STYLE_BRAND && bg.brandMode == IconBackdrop.BRAND_MODE_CUSTOM) {
            double lum = bg.dualColorPlate
                    ? 0.5 * (pureLuminance(bg.customColor) + pureLuminance(bg.secondaryColor))
                    : pureLuminance(bg.customColor);
            return lum <= 0.36;
        }
        return false;
    }

    static Integer resolveAdaptedTextColor(IconBackdrop bg, IconTone tone) {
        if (tone != null) {
            if (tone.fgStyle == IconTone.FG_MONO_CUSTOM || tone.fgStyle == IconTone.FG_OUTLINE_CUSTOM) {
                return tone.fgCustomColor;
            }
            if (tone.fgStyle == IconTone.FG_MONO_WHITE || tone.fgStyle == IconTone.FG_FROSTED_WHITE
                    || tone.fgStyle == IconTone.FG_OUTLINE_WHITE) {
                return 0xFFFFFFFF;
            }
            if (tone.fgStyle == IconTone.FG_MONO_CHARCOAL) return 0xFF1E293B;
            if (tone.fgStyle == IconTone.FG_PHOSPHOR) {
                return tone.hasFgCustomColor ? tone.fgCustomColor : 0xFF6EE7B7;
            }
            if (tone.fgStyle == IconTone.FG_LINE_NEON || tone.fgStyle == IconTone.FG_DUOTONE
                    || tone.fgStyle == IconTone.FG_DUOTONE_REMAP || tone.fgStyle == IconTone.FG_METAL_REMAP
                    || tone.fgStyle == IconTone.FG_ACCENT_REMAP || tone.fgStyle == IconTone.FG_GRADIENT_MAP) {
                if (tone.hasFgCustomColor) return tone.fgCustomColor;
                if (bg != null && bg.hasPlate() && !isDarkPlateSafe(bg, tone)) return 0xFF1E293B;
                return 0xFFFFFFFF;
            }
            if (tone.fgStyle == IconTone.FG_DOT_MATRIX && tone.hasFgCustomColor) {
                return tone.fgCustomColor;
            }
            if (tone.fgStyle == IconTone.FG_MINIMAL_IOS18 || tone.fgStyle == IconTone.FG_RISOGRAPH
                    || tone.fgStyle == IconTone.FG_HALFTONE_DITHER || tone.fgStyle == IconTone.FG_SDF_RELIGHT
                    || tone.fgStyle == IconTone.FG_CEL_GOUACHE) {
                if (bg != null && bg.hasPlate()) {
                    return isDarkPlateSafe(bg, tone) ? 0xFFFFFFFF : 0xFF1E293B;
                }
                return 0xFFFFFFFF;
            }
        }
        if (bg != null && bg.hasPlate()) {
            return isDarkPlateSafe(bg, tone) ? 0xFFFFFFFF : 0xFF1E293B;
        }
        return null;
    }

    private static String replaceJsonString(String json, String key, String value) {
        Pattern p = Pattern.compile("(\"" + Pattern.quote(key) + "\"\\s*:\\s*\")[^\"]*(\")");
        Matcher m = p.matcher(json);
        if (m.find()) {
            return m.replaceFirst(Matcher.quoteReplacement(m.group(1) + value + m.group(2)));
        }
        int close = json.lastIndexOf('}');
        if (close < 0) return json;
        String before = json.substring(0, close).trim();
        String sep = before.endsWith("{") ? "" : ",";
        return before + sep + "\"" + key + "\":\"" + value + "\"" + json.substring(close);
    }

    static byte[] adaptDynamicMetaJson(byte[] rawJson, IconBackdrop calBg, IconTone calTone,
                                       IconBackdrop weatherBg, IconTone weatherTone) {
        if (rawJson == null || rawJson.length == 0) return rawJson;
        Integer calText = resolveAdaptedTextColor(calBg, calTone);
        boolean adaptWeather = (weatherBg != null && weatherBg.hasPlate())
                || (weatherTone != null && (weatherTone.fgStyle == IconTone.FG_MONO_WHITE
                || weatherTone.fgStyle == IconTone.FG_FROSTED_WHITE
                || weatherTone.fgStyle == IconTone.FG_MONO_CHARCOAL
                || weatherTone.fgStyle == IconTone.FG_MONO_CUSTOM
                || weatherTone.fgStyle == IconTone.FG_OUTLINE_WHITE
                || weatherTone.fgStyle == IconTone.FG_OUTLINE_CUSTOM
                || weatherTone.fgStyle == IconTone.FG_PHOSPHOR
                || weatherTone.fgStyle == IconTone.FG_LINE_NEON
                || weatherTone.fgStyle == IconTone.FG_DUOTONE
                || weatherTone.fgStyle == IconTone.FG_DUOTONE_REMAP
                || weatherTone.fgStyle == IconTone.FG_METAL_REMAP
                || weatherTone.fgStyle == IconTone.FG_ACCENT_REMAP
                || weatherTone.fgStyle == IconTone.FG_MINIMAL_IOS18
                || weatherTone.fgStyle == IconTone.FG_SDF_RELIGHT
                || weatherTone.fgStyle == IconTone.FG_CEL_GOUACHE
                || weatherTone.fgStyle == IconTone.FG_RISOGRAPH
                || weatherTone.fgStyle == IconTone.FG_HALFTONE_DITHER
                || weatherTone.fgStyle == IconTone.FG_GRADIENT_MAP
                || (weatherTone.fgStyle == IconTone.FG_DOT_MATRIX && weatherTone.hasFgCustomColor)));
        if (calText == null && !adaptWeather) return rawJson;

        String json = new String(rawJson, StandardCharsets.UTF_8);
        if (calText != null) {
            boolean lightText = pureLuminance(calText) > 0.45;
            json = replaceJsonString(json, "calendarDateColor", hexArgb(calText));
            json = replaceJsonString(json, "calendarWeekdayColor", lightText ? "#FFFF8A7A" : "#FFD93829");
            if (lightText) {
                json = replaceJsonString(json, "calendarDateShadowColor", "#40000000");
            }
        }
        if (adaptWeather) {
            boolean darkPlate = isDarkPlateSafe(weatherBg, weatherTone);
            json = replaceJsonString(json, "weatherTextColor", "#FFFFFFFF");
            json = replaceJsonString(json, "weatherPillFill", darkPlate ? "#E6111827" : "#DC1E293B");
            json = replaceJsonString(json, "weatherPillBorder", darkPlate ? "#88FFFFFF" : "#66FFFFFF");
        }
        return json.getBytes(StandardCharsets.UTF_8);
    }

    static byte[] forceXmlTextColor(byte[] xmlBytes, int color) {
        if (xmlBytes == null || xmlBytes.length == 0) return xmlBytes;
        String xml = new String(xmlBytes, StandardCharsets.UTF_8);
        String targetHex = hexArgb(color);
        Pattern p = Pattern.compile("(<item\\b[^>]*type=\"text\"[^>]*color=\")#[0-9A-Fa-f]{6,8}(\")");
        Matcher m = p.matcher(xml);
        if (!m.find()) return xmlBytes;
        return m.replaceAll(Matcher.quoteReplacement(m.group(1) + targetHex + m.group(2))).getBytes(StandardCharsets.UTF_8);
    }

    static byte[] adaptColorOsDynamicXml(String rawXmlName, byte[] xmlBytes, IconBackdrop bg, IconTone tone) {
        if (xmlBytes == null || xmlBytes.length == 0 || rawXmlName == null) return xmlBytes;
        boolean isCal = rawXmlName.endsWith("calendar.xml");
        boolean isWeather = rawXmlName.endsWith("weather.xml");
        if (!isCal && !isWeather) return xmlBytes;
        Integer textCol = resolveAdaptedTextColor(bg, tone);
        if (textCol == null) return xmlBytes;
        return forceXmlTextColor(xmlBytes, textCol);
    }

    private static byte[] encodePng(Bitmap bmp) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(16384);
        if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
            throw new IOException("底板图片编码失败");
        }
        return out.toByteArray();
    }

    static byte[] renderWrapperMask(int w, int h, ThemeArchive.Format format,
                                    IconBackdrop bg, IconTone tone) throws IOException {
        if (bg == null || !bg.hasPlate()) return null;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try {
            Canvas c = new Canvas(bmp);
            BackdropRenderer.drawPlateMask(c, dynamicPlateRect(format, Math.min(w, h), 0), bg);
            return encodePng(bmp);
        } finally {
            bmp.recycle();
        }
    }

    static byte[] renderWrapperPlate(int w, int h, ThemeArchive.Format format, IconBackdrop bg,
                                     IconTone tone, int accentColor, boolean frostVariant) throws IOException {
        if (bg == null || !bg.hasPlate()) return null;
        Bitmap plate = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try {
            Canvas c = new Canvas(plate);
            BackdropRenderer.drawEmptyPlate(c, dynamicPlateRect(format, Math.min(w, h), 0), bg, tone, accentColor);
            if (frostVariant && !bg.isGlass() && !bg.isOutline()) {
                Bitmap soft = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                try {
                    Canvas sc = new Canvas(soft);
                    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                    p.setAlpha(224);
                    sc.drawBitmap(plate, 0f, 0f, p);
                    return encodePng(soft);
                } finally {
                    soft.recycle();
                }
            }
            return encodePng(plate);
        } finally {
            plate.recycle();
        }
    }

    static byte[] renderFolderPlate(int w, int h, IconBackdrop bg, IconTone tone,
                                    int accentColor, boolean darkVariant) throws IOException {
        if (bg == null || !bg.hasPlate()) return null;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try {
            Canvas c = new Canvas(bmp);
            int pad = Math.max(4, Math.round(Math.min(w, h) * 0.04f));
            RectF rect = new RectF(pad, pad, w - pad, h - pad);
            Path path = BackdropRenderer.buildPlatePath(rect, bg.corner, bg.squircle);
            boolean useDark = darkVariant || isDarkPlateSafe(bg, tone);
            int topCol, botCol, rimCol;
            if (bg.isGlass()) {
                topCol = useDark ? 0xB8283447 : 0xB8F8FBFF;
                botCol = useDark ? 0x99161F2E : 0x99DCE8F8;
                rimCol = useDark ? 0x80FFFFFF : 0xB0FFFFFF;
            } else if (useDark) {
                int tint = bg.brandMode == IconBackdrop.BRAND_MODE_CUSTOM ? bg.customColor : 0xFF1F2735;
                topCol = mixRgbWithAlpha(tint, 0xFFFFFFFF, 0.08f, 200);
                botCol = mixRgbWithAlpha(tint, 0xFF0A0F1A, 0.36f, 204);
                rimCol = 0x4DFFFFFF;
            } else {
                int base = bg.brandMode == IconBackdrop.BRAND_MODE_CUSTOM ? bg.customColor : 0xFFF7F4EF;
                topCol = mixRgbWithAlpha(base, 0xFFFFFFFF, 0.25f, 208);
                botCol = mixRgbWithAlpha(base, 0xFFE2E8F0, 0.28f, 198);
                rimCol = 0x99FFFFFF;
            }
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            if (bg.brandMode != IconBackdrop.BRAND_MODE_CUSTOM && accentColor != 0
                    && tone != null && tone.colorHarmony > IconTone.HARMONY_NONE && tone.colorHarmonyStrength > 0) {
                float mixAmt = Math.min(0.24f, tone.colorHarmonyStrength * 0.0024f);
                topCol = mixRgbWithAlpha(topCol, accentColor, mixAmt, Color.alpha(topCol));
                botCol = mixRgbWithAlpha(botCol, accentColor, mixAmt * 0.7f, Color.alpha(botCol));
            }
            p.setStyle(Paint.Style.FILL);
            BackdropRenderer.setOpaqueShader(
                    p, new LinearGradient(0f, rect.top, 0f, rect.bottom, topCol, botCol, Shader.TileMode.CLAMP));
            c.drawPath(path, p);
            if (bg.hasOverlay()) {
                StylizedPlateRenderer.drawTopOverlayEffect(
                        c, new RectF(0f, 0f, w, h), rect, path, new Paint(Paint.ANTI_ALIAS_FLAG), bg);
            }
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1.5f, Math.min(w, h) * 0.012f));
            p.setColor(rimCol);
            c.drawPath(path, p);
            return encodePng(bmp);
        } finally {
            bmp.recycle();
        }
    }

    private static int mixRgbWithAlpha(int a, int b, float t, int alpha) {
        float inv = 1f - t;
        int r = Math.min(255, Math.max(0, Math.round(Color.red(a) * inv + Color.red(b) * t)));
        int g = Math.min(255, Math.max(0, Math.round(Color.green(a) * inv + Color.green(b) * t)));
        int bl = Math.min(255, Math.max(0, Math.round(Color.blue(a) * inv + Color.blue(b) * t)));
        return Color.argb(alpha, r, g, bl);
    }
}
