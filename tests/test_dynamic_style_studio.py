import os
import subprocess
import tempfile
import unittest
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "framework"))
sys.path.insert(0, str(ROOT / "tests"))
from common import sdk_tools
from kotlin_test_utils import compile_mixed_sources, kotlin_runtime_cp

_, _, ANDROID_JAR = sdk_tools()

JAVA_HARNESS = r"""
package com.alice.toast;

import iconkit.ThemeArchive;
import iconkit.ThemeVendorRules;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Objects;

public class CheckDynamicStyleStudio {
    static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    static void eq(Object a, Object b, String msg) {
        if (!Objects.equals(a, b)) {
            throw new AssertionError(msg + ": got=" + a + " expected=" + b);
        }
    }

    public static void main(String[] args) throws Exception {
        // 1. Role classification: theme assets
        eq(DynamicIconStyle.classifyThemeAsset("dynamic/calendar_bg.png", false),
                DynamicIconStyle.Role.BASE_CALENDAR, "calendar_bg role");
        eq(DynamicIconStyle.classifyThemeAsset("dynamic/calendar_bg_dark.png", false),
                DynamicIconStyle.Role.BASE_CALENDAR, "calendar_bg_dark role");
        eq(DynamicIconStyle.classifyThemeAsset("dynamic/calendar_bg_vivo.png", false),
                DynamicIconStyle.Role.BASE_CALENDAR, "calendar_bg_vivo role");
        eq(DynamicIconStyle.classifyThemeAsset("dynamic/calendar_bg_vivo_dark.png", false),
                DynamicIconStyle.Role.BASE_CALENDAR, "calendar_bg_vivo_dark role");
        eq(DynamicIconStyle.classifyThemeAsset("dynamic/clock_bg.png", true),
                DynamicIconStyle.Role.BASE_CLOCK, "clock_bg role");
        eq(DynamicIconStyle.classifyThemeAsset("dynamic/clock_dial.png", false),
                DynamicIconStyle.Role.BASE_CLOCK, "clock_dial without bg role");
        eq(DynamicIconStyle.classifyThemeAsset("dynamic/clock_dial.png", true),
                DynamicIconStyle.Role.OVERLAY_CLOCK, "clock_dial with bg role");
        eq(DynamicIconStyle.classifyThemeAsset("dynamic/clock_hour.png", false),
                DynamicIconStyle.Role.OVERLAY_CLOCK, "clock_hour role");
        eq(DynamicIconStyle.classifyThemeAsset("dynamic/clock_minute.png", false),
                DynamicIconStyle.Role.OVERLAY_CLOCK, "clock_minute role");
        eq(DynamicIconStyle.classifyThemeAsset("dynamic/clock_second.png", false),
                DynamicIconStyle.Role.OVERLAY_CLOCK, "clock_second role");
        eq(DynamicIconStyle.classifyThemeAsset("dynamic/calendar_digit_5.png", false),
                DynamicIconStyle.Role.OVERLAY_CALENDAR_DIGIT, "calendar_digit role");
        eq(DynamicIconStyle.classifyThemeAsset("dynamic/weather_sunny.png", false),
                DynamicIconStyle.Role.BASE_WEATHER, "weather_sunny role");
        eq(DynamicIconStyle.classifyThemeAsset("dynamic/weather_bg.png", false),
                DynamicIconStyle.Role.BASE_WEATHER, "weather_bg role");

        // 2. Role classification: personalized APK ColorOS/OnePlus drawables
        eq(DynamicIconStyle.classifyApkDrawable("res/drawable-xxhdpi-v4/ic_dynamic_calendar.png"),
                DynamicIconStyle.Role.BASE_CALENDAR, "ic_dynamic_calendar role");
        eq(DynamicIconStyle.classifyApkDrawable("res/drawable-xxhdpi-v4/ic_dynamic_clock_background.png"),
                DynamicIconStyle.Role.BASE_CLOCK, "ic_dynamic_clock_background role");
        eq(DynamicIconStyle.classifyApkDrawable("res/drawable-xxhdpi-v4/ic_dynamic_clock_hour_hand.png"),
                DynamicIconStyle.Role.OVERLAY_CLOCK, "ic_dynamic_clock_hour_hand role");
        eq(DynamicIconStyle.classifyApkDrawable("res/drawable-xxhdpi-v4/ic_dynamic_clock_minute_hand.png"),
                DynamicIconStyle.Role.OVERLAY_CLOCK, "ic_dynamic_clock_minute_hand role");
        eq(DynamicIconStyle.classifyApkDrawable("res/drawable-xxhdpi-v4/ic_dynamic_weather_rain.png"),
                DynamicIconStyle.Role.BASE_WEATHER, "ic_dynamic_weather_rain role");
        eq(DynamicIconStyle.classifyApkDrawable("res/drawable-xxhdpi-v4/other.png"),
                DynamicIconStyle.Role.NONE, "other role");

        // 3. Kind key priority: per-icon override key wins, otherwise stable fallback key
        eq(DynamicIconStyle.kindKey(DynamicIconStyle.Role.OVERLAY_CLOCK, "t/cal", "t/clk", "t/w"),
                "t/clk", "clock selKey");
        eq(DynamicIconStyle.kindKey(DynamicIconStyle.Role.OVERLAY_CLOCK, null, null, null),
                "t/dynamic_clock", "clock fallback key");
        eq(DynamicIconStyle.kindKey(DynamicIconStyle.Role.BASE_CALENDAR, "r/series_cal", null, null),
                "r/series_cal", "calendar selKey");

        // 4. handSafeFgStyle preserves readable styles and replaces destructive thin-stroke styles
        eq(DynamicIconStyle.handSafeFgStyle(IconTone.FG_FROSTED_WHITE, true, false),
                IconTone.FG_FROSTED_WHITE, "preserve frosted white");
        eq(DynamicIconStyle.handSafeFgStyle(IconTone.FG_OUTLINE_WHITE, true, false),
                IconTone.FG_MONO_WHITE, "outline white -> mono white");
        eq(DynamicIconStyle.handSafeFgStyle(IconTone.FG_OUTLINE_CUSTOM, true, false),
                IconTone.FG_MONO_CUSTOM, "outline custom -> mono custom");
        eq(DynamicIconStyle.handSafeFgStyle(IconTone.FG_OUTLINE_BRAND, true, false),
                IconTone.FG_TINTED_GLASS, "outline brand -> tinted glass");
        eq(DynamicIconStyle.handSafeFgStyle(IconTone.FG_DOT_MATRIX, true, false),
                IconTone.FG_MONO_WHITE, "dot matrix on dark -> mono white");
        eq(DynamicIconStyle.handSafeFgStyle(IconTone.FG_HALFTONE_DITHER, false, true),
                IconTone.FG_MONO_CHARCOAL, "halftone on light -> mono charcoal");
        eq(DynamicIconStyle.handSafeFgStyle(IconTone.FG_RISOGRAPH, false, false),
                IconTone.FG_ORIGINAL, "risograph neutral -> original");
        eq(DynamicIconStyle.handSafeFgStyle(IconTone.FG_PHOSPHOR, true, false),
                IconTone.FG_PHOSPHOR, "phosphor dark -> phosphor");
        eq(DynamicIconStyle.handSafeFgStyle(IconTone.FG_PHOSPHOR, false, true),
                IconTone.FG_MONO_CHARCOAL, "phosphor light -> charcoal");
        eq(DynamicIconStyle.handSafeFgStyle(IconTone.FG_LINE_NEON, true, false),
                IconTone.FG_MONO_WHITE, "line neon dark -> white");
        eq(DynamicIconStyle.handSafeFgStyle(IconTone.FG_INK_OUTLINE, false, true),
                IconTone.FG_MONO_CHARCOAL, "ink outline light -> charcoal");
        eq(DynamicIconStyle.handSafeFgStyle(IconTone.FG_DUOTONE_REMAP, true, false),
                IconTone.FG_MONO_WHITE, "duotone remap dark -> white");
        eq(DynamicIconStyle.handSafeFgStyle(IconTone.FG_GRADIENT_MAP, false, true),
                IconTone.FG_MONO_CHARCOAL, "gradient map light -> charcoal");
        eq(DynamicIconStyle.handSafeFgStyle(IconTone.FG_LIQUID_GLASS, true, false),
                IconTone.FG_MONO_WHITE, "liquid glass dark -> white");
        eq(DynamicIconStyle.handSafeFgStyle(IconTone.FG_LIQUID_GLASS, false, true),
                IconTone.FG_MONO_CHARCOAL, "liquid glass light -> charcoal");

        // 4b. fgCustomColor sentinel: default blue / 0 must NOT masquerade as a user custom color
        IconTone phosphorDefault = new IconTone(0, 0, 100, 0, 100, false, false,
                IconTone.FG_PHOSPHOR, IconTone.DEFAULT_FG_CUSTOM_COLOR, 100, 50, 0, 0, 0, 315);
        check(!phosphorDefault.hasFgCustomColor, "default blue must keep hasFgCustomColor=false");
        eq(DynamicIconStyle.resolveAdaptedTextColor(null, phosphorDefault), 0xFF6EE7B7,
                "FG_PHOSPHOR default falls back to fluorescent green");
        IconTone phosphorZero = new IconTone(0, 0, 100, 0, 100, false, false,
                IconTone.FG_PHOSPHOR, 0, 100, 50, 0, 0, 0, 315);
        check(!phosphorZero.hasFgCustomColor && phosphorZero.fgCustomColor == IconTone.DEFAULT_FG_CUSTOM_COLOR,
                "zero fgCustomColor keeps non-zero field & hasFgCustomColor=false");
        eq(DynamicIconStyle.resolveAdaptedTextColor(null, phosphorZero), 0xFF6EE7B7,
                "FG_PHOSPHOR zero falls back to fluorescent green");
        IconTone phosphorCustom = new IconTone(0, 0, 100, 0, 100, false, false,
                IconTone.FG_PHOSPHOR, 0xFFFF00AA, 100, 50, 0, 0, 0, 315);
        check(phosphorCustom.hasFgCustomColor, "explicit custom color sets hasFgCustomColor=true");
        eq(DynamicIconStyle.resolveAdaptedTextColor(null, phosphorCustom), 0xFFFF00AA,
                "FG_PHOSPHOR explicit custom color wins");

        // 5. dynamicPlateRect parity with ThemeVendorRules.plateInset
        check(ThemeVendorRules.plateInset(ThemeArchive.Format.ITZ) == 8, "ITZ plateInset should be 8");

        // 6. adaptDynamicMetaJson contrast adaptation
        String rawMeta = "{"
                + "\"calendarDateColor\":\"#FF262320\","
                + "\"calendarWeekdayColor\":\"#FFD93829\","
                + "\"weatherTextColor\":\"#FFFFF8EC\","
                + "\"weatherPillFill\":\"#E82C231D\","
                + "\"weatherPillBorder\":\"#99E6DCCF\""
                + "}";
        byte[] rawBytes = rawMeta.getBytes(StandardCharsets.UTF_8);

        // No backdrop & default tone -> byte-identical passthrough
        String same = new String(DynamicIconStyle.adaptDynamicMetaJson(
                rawBytes, null, null, null, null), StandardCharsets.UTF_8);
        eq(same, rawMeta, "passthrough when no style override");

        // Dark glass plate -> white calendar text, dark weather pill
        IconBackdrop glass = IconBackdrop.HYPER_GLASS;
        String darkGlass = new String(DynamicIconStyle.adaptDynamicMetaJson(
                rawBytes, glass, IconTone.DEFAULT, glass, IconTone.DEFAULT), StandardCharsets.UTF_8);
        check(darkGlass.contains("\"calendarDateColor\":\"#FFFFFFFF\""), "dark glass cal white: " + darkGlass);
        check(darkGlass.contains("\"weatherPillFill\":\"#E6111827\""), "dark glass weather pill: " + darkGlass);

        // Light custom brand plate -> dark charcoal calendar text
        IconBackdrop lightBrand = new IconBackdrop(
                IconBackdrop.STYLE_BRAND, 24, 72, 6, false, false,
                60, true, 0, 100, 0, IconBackdrop.BRAND_MODE_CUSTOM, 0xFFF5F2EC,
                95, 20, 0, 20, 315, 100, 0, 0, 0,
                IconBackdrop.TEXTURE_NONE, 0, 0xFFF5F2EC, false, 0, 0, 50);
        String lightJson = new String(DynamicIconStyle.adaptDynamicMetaJson(
                rawBytes, lightBrand, IconTone.DEFAULT, lightBrand, IconTone.DEFAULT), StandardCharsets.UTF_8);
        check(lightJson.contains("\"calendarDateColor\":\"#FF1E293B\""), "light brand cal charcoal: " + lightJson);
        check(lightJson.contains("\"weatherPillFill\":\"#DC1E293B\""), "light brand weather pill: " + lightJson);

        // Explicit custom mono tone overrides plate polarity
        IconTone monoCustom = new IconTone(0, 0, 100, 0, 100, false, false,
                IconTone.FG_MONO_CUSTOM, 0xFFFFAA00, 100, 50, 0, 0, 0, 315);
        String customJson = new String(DynamicIconStyle.adaptDynamicMetaJson(
                rawBytes, glass, monoCustom, null, null), StandardCharsets.UTF_8);
        check(customJson.contains("\"calendarDateColor\":\"#FFFFAA00\""), "custom mono cal color: " + customJson);
        IconTone lineNeonDefault = new IconTone(0, 0, 100, 0, 100, false, false,
                IconTone.FG_LINE_NEON, IconTone.DEFAULT_FG_CUSTOM_COLOR, 100, 50, 0, 0, 0, 315);
        eq(DynamicIconStyle.resolveAdaptedTextColor(lightBrand, lineNeonDefault), 0xFF1E293B,
                "FG_LINE_NEON default on light plate -> charcoal");
        eq(DynamicIconStyle.resolveAdaptedTextColor(glass, lineNeonDefault), 0xFFFFFFFF,
                "FG_LINE_NEON default on dark plate -> white");
        IconTone ios18 = new IconTone(0, 0, 100, 0, 100, false, false,
                IconTone.FG_MINIMAL_IOS18, IconTone.DEFAULT_FG_CUSTOM_COLOR, 100, 50, 0, 0, 0, 315);
        eq(DynamicIconStyle.resolveAdaptedTextColor(lightBrand, ios18), 0xFF1E293B,
                "FG_MINIMAL_IOS18 on light plate -> charcoal");
        IconTone riso = new IconTone(0, 0, 100, 0, 100, false, false,
                IconTone.FG_RISOGRAPH, IconTone.DEFAULT_FG_CUSTOM_COLOR, 100, 50, 0, 0, 0, 315);
        eq(DynamicIconStyle.resolveAdaptedTextColor(glass, riso), 0xFFFFFFFF,
                "FG_RISOGRAPH on dark plate -> white");
        IconTone lgClearLight = new IconTone(0, 0, 100, 0, 100, false, false,
                IconTone.FG_LIQUID_GLASS, 0xFFF2F7FF, 100, 72, 82, 0, 24, 315,
                0xFFC8DCF4, IconTone.HARMONY_WALLPAPER, 100, 0, 100, 0);
        eq(DynamicIconStyle.resolveAdaptedTextColor(null, lgClearLight), 0xFF1E293B,
                "FG_LIQUID_GLASS clear light -> charcoal text");
        IconTone lgClearDark = new IconTone(0, 0, 100, 0, 100, false, false,
                IconTone.FG_LIQUID_GLASS, 0xFF141A24, 100, 68, 82, 0, 28, 315,
                0xFFE8F1FC, IconTone.HARMONY_WALLPAPER, 100, 0, 100, 0);
        eq(DynamicIconStyle.resolveAdaptedTextColor(null, lgClearDark), 0xFFFFFFFF,
                "FG_LIQUID_GLASS clear dark -> white text");

        // 7. adaptColorOsDynamicXml updates text colors for calendar.xml & weather.xml
        String calXml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<resources>\n"
                + "  <item type=\"text\" key=\"day\" color=\"#FF262320\"/>\n"
                + "</resources>\n";
        String calDark = new String(DynamicIconStyle.adaptColorOsDynamicXml(
                "res/raw/calendar.xml", calXml.getBytes(StandardCharsets.UTF_8), glass, null), StandardCharsets.UTF_8);
        check(calDark.contains("color=\"#FFFFFFFF\""), "ColorOS cal dark -> white: " + calDark);
        String calLight = new String(DynamicIconStyle.adaptColorOsDynamicXml(
                "res/raw/calendar.xml", calXml.getBytes(StandardCharsets.UTF_8), lightBrand, null), StandardCharsets.UTF_8);
        check(calLight.contains("color=\"#FF1E293B\""), "ColorOS cal light -> charcoal: " + calLight);

        String weatherXml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<resources>\n"
                + "  <item type=\"text\" key=\"temp\" color=\"#FFFFF8EC\"/>\n"
                + "</resources>\n";
        String weatherLight = new String(DynamicIconStyle.adaptColorOsDynamicXml(
                "res/raw/weather.xml", weatherXml.getBytes(StandardCharsets.UTF_8), lightBrand, null), StandardCharsets.UTF_8);
        check(weatherLight.contains("color=\"#FF1E293B\""), "ColorOS weather light -> charcoal: " + weatherLight);

        // 8. PackWriter.Transform / IconTone.Profile dynamic hook flags
        IconTone.Profile idle = new IconTone.Profile(
                IconTone.DEFAULT, IconBackdrop.NONE, Collections.emptyMap());
        check(!idle.hasDynamicTransform(), "idle profile should not enable dynamic transform");
        IconTone.Profile active = new IconTone.Profile(
                IconTone.DEFAULT, glass, Collections.emptyMap());
        check(active.hasDynamicTransform(), "styled profile must enable dynamic transform");
        byte[] xmlOut = active.transformDynamicXml("res/raw/calendar.xml", calXml.getBytes(StandardCharsets.UTF_8));
        String xmlOutStr = new String(xmlOut, StandardCharsets.UTF_8);
        if (Product.BACKDROP) {
            check(xmlOutStr.contains("color=\"#FFFFFFFF\""),
                    "Profile.transformDynamicXml must adapt calendar.xml when BACKDROP=true");
        } else {
            check(xmlOutStr.contains("color=\"#FF262320\""),
                    "Profile.transformDynamicXml must keep calendar.xml when BACKDROP=false and tone is default");
            IconTone.Profile toneOnly = new IconTone.Profile(monoCustom, IconBackdrop.NONE, Collections.emptyMap());
            check(toneOnly.hasDynamicTransform(), "tone-only profile must enable dynamic transform");
            String monoOut = new String(toneOnly.transformDynamicXml(
                    "res/raw/calendar.xml", calXml.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
            check(monoOut.contains("color=\"#FFFFAA00\""),
                    "tone-only Profile.transformDynamicXml must adapt calendar.xml: " + monoOut);
        }

        // 9. Centered no-clip scaling guards for 280/288 icons and user scale > 100%
        int[] norm280 = {4, 4, 284, 284};
        float s280 = IconTone.clampScaleFactorForBounds(288, 288, norm280, 192, 192, 1.20f);
        check(s280 >= 1.0f && s280 <= 1.01f, "280/288 scale clamp out of range: " + s280);
        check((192f / 288f) * 280f * s280 <= 188.01f, "280/288 scaled span must stay inside safe box: " + s280);

        int[] padded200 = {44, 44, 244, 244};
        float s200 = IconTone.clampScaleFactorForBounds(288, 288, padded200, 192, 192, 1.20f);
        check(Math.abs(s200 - 1.20f) < 0.0001f, "200/288 should allow full 1.20x: " + s200);
        check((192f / 288f) * 200f * s200 <= 188.01f, "200/288 scaled span must stay inside safe box");

        int[] fullBleed = {0, 0, 288, 288};
        float sFull = IconTone.clampScaleFactorForBounds(288, 288, fullBleed, 192, 192, 1.20f);
        check(Math.abs(sFull - 1.0f) < 0.0001f, "full-bleed must clamp to 1.0x: " + sFull);

        int[] offCenter = {2, 20, 260, 268};
        float offFill = IconTone.computeCenteredFill(288, 288, offCenter);
        check(Math.abs(offFill - (284f / 288f)) < 0.0001f, "off-center fill must use farthest edge: " + offFill);
        float sOff = IconTone.clampScaleFactorForBounds(288, 288, offCenter, 192, 192, 1.20f);
        check(Math.abs(sOff - 1.0f) < 0.0001f, "tight off-center must clamp to 1.0x: " + sOff);
        int[] offRoom = {20, 40, 220, 248};
        float sOffRoom = IconTone.clampScaleFactorForBounds(288, 288, offRoom, 192, 192, 1.20f);
        check(sOffRoom > 1.13f && sOffRoom < 1.14f, "roomy off-center clamp unexpected: " + sOffRoom);
        check(96f - (192f / 288f) * 124f * sOffRoom >= 1.99f, "off-center near edge must not clip");

        int[] rectFull = {0, 0, 300, 200};
        check(Math.abs(IconTone.clampScaleFactorForBounds(300, 200, rectFull, 192, 192, 1.20f) - 1.0f) < 0.0001f,
                "rect full-bleed in 192x192 clamps to 1.0x");
        check(Math.abs(IconTone.clampScaleFactorForBounds(300, 200, rectFull, 192, 128, 1.20f) - 1.0f) < 0.0001f,
                "rect full-bleed in 192x128 clamps to 1.0x");
        int[] rectPad = {30, 20, 270, 180};
        float sr1 = IconTone.clampScaleFactorForBounds(300, 200, rectPad, 192, 192, 1.20f);
        float sr2 = IconTone.clampScaleFactorForBounds(300, 200, rectPad, 192, 128, 1.20f);
        float rFit1 = Math.min(192f / 300f, 192f / 200f);
        float rFit2 = Math.min(192f / 300f, 128f / 200f);
        check(sr1 >= 1.0f && rFit1 * 240f * sr1 <= 188.01f && rFit1 * 160f * sr1 <= 188.01f,
                "rect padded in 192x192 must not clip: " + sr1);
        check(sr2 >= 1.0f && rFit2 * 240f * sr2 <= 188.01f && rFit2 * 160f * sr2 <= 124.01f,
                "rect padded in 192x128 must not clip: " + sr2);

        check(Math.abs(IconTone.clampScaleFactorForBounds(288, 288, norm280, 192, 192, 0.70f) - 0.70f) < 0.0001f,
                "scale 0.70 unchanged");
        check(Math.abs(IconTone.clampScaleFactorForBounds(288, 288, norm280, 192, 192, 1.00f) - 1.00f) < 0.0001f,
                "scale 1.00 unchanged");
        check(Math.abs(IconTone.clampScaleFactorForBounds(288, 288, null, 192, 192, 1.20f) - 1.00f) < 0.0001f,
                "null bounds with scale > 1 clamps to 1.0x");
        check(Math.abs(IconTone.computeCenteredFill(288, 288, null) - 1.0f) < 0.0001f,
                "null bounds centered fill is 1.0");

        check(Math.abs(DynamicIconStyle.clampScaledSide(192, 182f, 280f / 288f, 1.20f)
                - IconTone.clampScaledSide(192, 182f, 280f / 288f, 1.20f)) < 0.0001f,
                "DynamicIconStyle.clampScaledSide delegates to IconTone (>1)");
        check(Math.abs(DynamicIconStyle.clampScaledSide(192, 182f, 280f / 288f, 0.80f)
                - IconTone.clampScaledSide(192, 182f, 280f / 288f, 0.80f)) < 0.0001f,
                "DynamicIconStyle.clampScaledSide delegates to IconTone (<1)");

        System.out.println("DynamicStyleStudio checks OK (" + Product.STYLE + ")");
    }
}
"""

STUBS = {
    "Color.java": """package android.graphics;
public class Color {
    public static final int BLACK = 0xFF000000;
    public static final int WHITE = 0xFFFFFFFF;
    public static int alpha(int c) { return (c >>> 24) & 0xFF; }
    public static int red(int c) { return (c >>> 16) & 0xFF; }
    public static int green(int c) { return (c >>> 8) & 0xFF; }
    public static int blue(int c) { return c & 0xFF; }
    public static int rgb(int r, int g, int b) { return (0xFF << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF); }
    public static int argb(int a, int r, int g, int b) { return ((a & 0xFF) << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF); }
    public static void colorToHSV(int c, float[] hsv) {
        float r = red(c)/255f, g = green(c)/255f, b = blue(c)/255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), d = max - min;
        float h = 0f;
        if (d > 0f) {
            if (max == r) h = ((g - b) / d) % 6f;
            else if (max == g) h = (b - r) / d + 2f;
            else h = (r - g) / d + 4f;
            h *= 60f; if (h < 0f) h += 360f;
        }
        hsv[0] = h; hsv[1] = max == 0f ? 0f : d / max; hsv[2] = max;
    }
    public static int HSVToColor(float[] hsv) { return HSVToColor(255, hsv); }
    public static int HSVToColor(int alpha, float[] hsv) {
        float h = ((hsv[0] % 360f) + 360f) % 360f, s = hsv[1], v = hsv[2];
        float c = v * s, x = c * (1f - Math.abs(((h / 60f) % 2f) - 1f)), m = v - c;
        float r=0, g=0, b=0;
        if (h < 60) { r=c; g=x; } else if (h < 120) { r=x; g=c; }
        else if (h < 180) { g=c; b=x; } else if (h < 240) { g=x; b=c; }
        else if (h < 300) { r=x; b=c; } else { r=c; b=x; }
        return argb(alpha, Math.round((r+m)*255f), Math.round((g+m)*255f), Math.round((b+m)*255f));
    }
}""",
    "ColorFilter.java": "package android.graphics;\npublic class ColorFilter {}",
    "ColorMatrix.java": """package android.graphics;
public class ColorMatrix {
    private final float[] m = new float[20];
    public ColorMatrix() { reset(); }
    public ColorMatrix(float[] src) { set(src); }
    public void reset() { m[0]=m[6]=m[12]=m[18]=1f; }
    public float[] getArray() { return m; }
    public void set(float[] src) { System.arraycopy(src, 0, m, 0, 20); }
    public void setSaturation(float sat) {}
    public void postConcat(ColorMatrix post) {}
}""",
    "ColorMatrixColorFilter.java": """package android.graphics;
public class ColorMatrixColorFilter extends ColorFilter {
    public ColorMatrixColorFilter(ColorMatrix cm) {}
}""",
}


class DynamicStyleStudioTests(unittest.TestCase):
    def _compile_and_run(self, style: str, smartisan: bool, backdrop: bool):
        with tempfile.TemporaryDirectory() as tmp:
            td = Path(tmp)
            prod = td / "Product.java"
            prod.write_text(
                f"package com.alice.toast;\n"
                f"final class Product {{\n"
                f'    static final String STYLE = "{style}";\n'
                f'    static final String PREFIX = "toast";\n'
                f'    static final String NAME = "吐司";\n'
                f'    static final String CUSTOM = "吐司 · 自选";\n'
                f'    static final String PACKAGE = "com.alice.toast.{style}";\n'
                f'    static final String UPDATES = "toast-{style}";\n'
                f"    static final boolean DEVELOPMENT = false;\n"
                f"    static final boolean SMARTISAN = {str(smartisan).lower()};\n"
                f"    static final boolean GRADE = true;\n"
                f"    static final boolean SERIES = true;\n"
                f"    static final boolean BACKDROP = {str(backdrop).lower()};\n"
                f"}}\n",
                encoding="utf-8",
            )
            r_stub = td / "R.java"
            r_stub.write_text(
                "package com.alice.toast;\n"
                "final class R { static final class drawable {} }\n",
                encoding="utf-8",
            )
            entry_stub = td / "ToastIconEntry.java"
            entry_stub.write_text(
                "package com.alice.toast;\n"
                "public final class ToastIconEntry {\n"
                "    public String getPackages() { return \"\"; }\n"
                "    public String getName() { return \"\"; }\n"
                "}\n",
                encoding="utf-8",
            )
            harness = td / "CheckDynamicStyleStudio.java"
            harness.write_text(JAVA_HARNESS, encoding="utf-8")

            # Compile ALL app-core shared/src/com/alice/toast/*.{java,kt} + src/com/alice/toast/*.{java,kt} + framework/src/iconkit/*.java against ANDROID_JAR
            # Exclude Compose/AndroidX entrypoints and Gradle-only offline host adapters.
            excluded_kt = {
                "MainActivity.kt",
                "PreviewWallpaper.kt",
                "FeedbackProvider.kt",
                "UpdateProvider.kt",
                "OfflinePackCatalogLoader.kt",
                "PackAssetsRepository.kt",
            }
            shared_toast_dir = ROOT / "shared/src/com/alice/toast"
            toast_dir = ROOT / "src/com/alice/toast"
            toast_sources = sorted(
                p
                for d in (shared_toast_dir, toast_dir)
                for p in (*d.glob("*.java"), *d.glob("*.kt"))
                if p.name not in excluded_kt
            )
            all_sources = [
                prod,
                r_stub,
                entry_stub,
                *toast_sources,
                *sorted((ROOT / "framework/src/iconkit").glob("*.java")),
                harness,
            ]
            out_dir = td / "classes"
            out_dir.mkdir()
            comp = compile_mixed_sources(all_sources, out_dir, classpath=[ANDROID_JAR], check=False)
            self.assertEqual(comp.returncode, 0, f"compile failed for {style}:\n{comp.stdout}\n{comp.stderr}")

            # Build minimal host-JVM graphics stubs so pure logic assertions execute
            stubs_dir = td / "stubs/android/graphics"
            stubs_dir.mkdir(parents=True)
            for fname, src in STUBS.items():
                (stubs_dir / fname).write_text(src, encoding="utf-8")
            rt_dir = td / "rt"
            rt_dir.mkdir()
            subprocess.run(
                ["javac", "--release", "11", "-encoding", "UTF-8", "-cp", str(ANDROID_JAR), "-d", str(rt_dir),
                 *[str(stubs_dir / f) for f in STUBS]],
                check=True,
            )

            run_cp = os.pathsep.join([str(rt_dir), str(out_dir), str(ANDROID_JAR), *(str(p) for p in kotlin_runtime_cp())])
            res = subprocess.run(
                ["java", "-cp", run_cp, "com.alice.toast.CheckDynamicStyleStudio"],
                capture_output=True, text=True,
            )
            self.assertEqual(res.returncode, 0, f"stdout={res.stdout}\nstderr={res.stderr}")
            self.assertIn(f"DynamicStyleStudio checks OK ({style})", res.stdout)

    @unittest.skipUnless(ANDROID_JAR.is_file(), "Android SDK jar missing")
    def test_compile_all_and_verify_glass_backdrop_pack(self):
        self._compile_and_run("glass", False, True)

    @unittest.skipUnless(ANDROID_JAR.is_file(), "Android SDK jar missing")
    def test_compile_all_and_verify_toast_universal_pack(self):
        self._compile_and_run("toast", True, False)

    def test_compose_preview_uses_no_clip_scale_clamp(self):
        tone_src = (ROOT / "shared/src/com/alice/toast/IconTone.kt").read_text(encoding="utf-8")
        backdrop_src = (ROOT / "shared/src/com/alice/toast/BackdropRenderer.kt").read_text(encoding="utf-8")
        self.assertIn("fun measureOpaqueBounds(", tone_src)
        self.assertIn("fun clampScaleFactorForBounds(", tone_src)
        self.assertIn("clampScaleFactor(source, w, h, t.scaleFactor())", tone_src)
        self.assertIn("IconTone.clampScaleFactor(", backdrop_src)


if __name__ == "__main__":
    unittest.main()
