package iconkit;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.CheckedOutputStream;

/** Optional cross-vendor dynamic icon writers (calendar, clock, weather). */
final class ThemeDynamicIcons {
    static final int MIUI_SIZE = 182;
    static final int MIUI_INSET = 2;
    static final int HW_SIZE = 192;
    static final int HW_CLOCK_HAND_W = 18;
    static final int COLOR_SIZE = 192;
    static final int COLOR_CALENDAR_SIZE = 190;
    static final int COLOR_CLOCK_SIZE = 190;
    static final int COLOR_INSET = 2;

    static final String CALENDAR_BG = "dynamic/calendar_bg.png";
    static final String CALENDAR_BG_DARK = "dynamic/calendar_bg_dark.png";
    static final String CALENDAR_BG_VIVO = "dynamic/calendar_bg_vivo.png";
    static final String CALENDAR_BG_VIVO_DARK = "dynamic/calendar_bg_vivo_dark.png";
    static final String CALENDAR_BG_VIVO_AGENDA = "dynamic/calendar_bg_vivo_1.png";
    static final String CALENDAR_BG_VIVO_DARK_AGENDA = "dynamic/calendar_bg_vivo_dark_1.png";
    static final String CALENDAR_BG_MIUI = "dynamic/calendar_bg_miui.png";
    static final String CALENDAR_BG_HUAWEI = "dynamic/calendar_bg_huawei.png";
    static final String CALENDAR_BG_COLOROS = "dynamic/calendar_bg_coloros.png";

    private static String resolveCalendarBgKey(ThemeArchive.Renderer renderer, String vendorKey) {
        return (vendorKey != null && renderer.hasDynamicAsset(vendorKey)) ? vendorKey : CALENDAR_BG;
    }
    static final String DIGITS_FONT = "dynamic/digits.ttf";
    static final String CLOCK_BG = "dynamic/clock_bg.png";
    static final String CLOCK_DIAL = "dynamic/clock_dial.png";
    static final String CLOCK_HOUR = "dynamic/clock_hour.png";
    static final String CLOCK_MINUTE = "dynamic/clock_minute.png";
    static final String CLOCK_SECOND = "dynamic/clock_second.png";
    static final String WEATHER_BG = "dynamic/weather_bg.png";

    static final String[] WEATHER_KEYS = new String[]{
            "dynamic/weather_sunny.png",
            "dynamic/weather_cloudy.png",
            "dynamic/weather_overcast.png",
            "dynamic/weather_fog.png",
            "dynamic/weather_rain.png",
            "dynamic/weather_heavy_rain.png",
            "dynamic/weather_thunder.png",
            "dynamic/weather_snow.png",
            "dynamic/weather_night_clear.png",
            "dynamic/weather_night_cloudy.png",
    };

    static final String[] WEATHER_HW_NAMES = new String[]{
            "sunny.png",
            "cloudy.png",
            "mostlycloudy.png",
            "most-cloudy-night.png",
            "rain.png",
            "showers.png",
            "snow.png",
            "fog.png",
            "haze.png",
            "thundershowers.png",
            "windy.png",
            "cold.png",
            "hot.png",
            "duststorm.png",
            "unknown.png",
    };

    private static final String[][] WEATHER_HW_MAP = new String[][]{
            {"dynamic/weather_sunny.png", "sunny.png"},
            {"dynamic/weather_cloudy.png", "cloudy.png"},
            {"dynamic/weather_overcast.png", "mostlycloudy.png"},
            {"dynamic/weather_night_cloudy.png", "most-cloudy-night.png"},
            {"dynamic/weather_rain.png", "rain.png"},
            {"dynamic/weather_heavy_rain.png", "showers.png"},
            {"dynamic/weather_snow.png", "snow.png"},
            {"dynamic/weather_fog.png", "fog.png"},
            {"dynamic/weather_fog.png", "haze.png"},
            {"dynamic/weather_thunder.png", "thundershowers.png"},
            {"dynamic/weather_cloudy.png", "windy.png"},
            {"dynamic/weather_snow.png", "cold.png"},
            {"dynamic/weather_sunny.png", "hot.png"},
            {"dynamic/weather_overcast.png", "duststorm.png"},
            // smartisan173.hwt maps unknown -> mostlycloudy; weather_night_clear.png has no EMUI 15-file slot.
            {"dynamic/weather_overcast.png", "unknown.png"},
    };

    private static final String[][] VIVO_WEATHER_MAP = new String[][]{
            {"dynamic/weather_sunny.png", "dynamic_weather_sun.png"},
            {"dynamic/weather_cloudy.png", "dynamic_weather_cloudy.png"},
            {"dynamic/weather_overcast.png", "dynamic_weather_overcast.png"},
            {"dynamic/weather_fog.png", "dynamic_weather_fog.png"},
            {"dynamic/weather_fog.png", "dynamic_weather_haze.png"},
            {"dynamic/weather_rain.png", "dynamic_weather_rain.png"},
            {"dynamic/weather_thunder.png", "dynamic_weather_thunder.png"},
            {"dynamic/weather_snow.png", "dynamic_weather_snow.png"},
    };

    private static final String MIUI_EXTRA_RES =
            "extraResources=\"sw720-den320::0.7407,sw1080-den440::0.9259,sw1440-den640::1.2346\" "
            + "extraScales=\"sw720-den320:0.7473,sw1080-den440:0.9231,sw1440-den640:1.2307\"";

    private static final String MAML_WEATHER_EXPR =
            "ifelse(eq(#weather_type,0),ifelse(lt(#hour24,6)+ge(#hour24,19),8,0),"
            + "ifelse(eq(#weather_type,1),ifelse(lt(#hour24,6)+ge(#hour24,19),9,1),"
            + "ifelse(eq(#weather_type,2),2,"
            + "ifelse(eq(#weather_type,3)+ge(#weather_type,18)*le(#weather_type,21)"
            + "+eq(#weather_type,23)+eq(#weather_type,24),3,"
            + "ifelse(ge(#weather_type,4)*le(#weather_type,6)+eq(#weather_type,9),5,"
            + "ifelse(eq(#weather_type,7)+eq(#weather_type,22),6,"
            + "ifelse(eq(#weather_type,8)+eq(#weather_type,10)+eq(#weather_type,11)+eq(#weather_type,25),4,"
            + "ifelse(ge(#weather_type,12)*le(#weather_type,17),7,2))))))))";

    private static final String DEFAULT_CAL_DATE = "#FF222222";
    private static final String DEFAULT_CAL_WEEK = "#FFD93829";
    private static final String DEFAULT_CAL_SHADOW = "#00000000";
    private static final String DEFAULT_WEATHER_TEXT = "#FFFFFFFF";

    // Deterministic 24x24 transparent white degree (°) and minus (-) PNGs (byte-identical to theme_dynamic.py).
    static final byte[] VIVO_WEATHER_DEGREE_PNG = new byte[]{
            -119, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13, 73, 72, 68, 82,
            0, 0, 0, 24, 0, 0, 0, 24, 8, 6, 0, 0, 0, -32, 119, 61,
            -8, 0, 0, 0, 126, 73, 68, 65, 84, 120, -38, 99, -8, -1, -1, 63,
            3, 45, 49, -61, -120, -77, 64, 17, -118, -87, 106, 1, -56, -64, -39, 64,
            -4, -23, 63, 2, 124, -126, -118, 41, 82, 106, -127, 39, -102, -63, -24, -32,
            19, 84, 13, 89, 22, 40, -94, 25, 126, 27, -120, -89, 66, -15, 109, 52,
            75, 20, -55, -79, 96, 54, -110, 33, 83, -79, -56, 79, 69, -110, -97, 77,
            -114, 5, -97, -112, 92, -114, 75, -51, 109, 36, 95, -112, 100, -127, 34, 1,
            -41, 99, -13, -123, -30, -96, -78, -128, -26, 65, 68, -105, 72, -90, 121, 50,
            -91, 121, 70, -93, 75, 81, 65, -105, -62, 110, -76, -62, 25, -75, 96, -128,
            45, 0, 0, -29, -1, 10, 126, -14, -104, -8, 12, 0, 0, 0, 0, 73,
            69, 78, 68, -82, 66, 96, -126
    };
    static final byte[] VIVO_WEATHER_MINUS_PNG = new byte[]{
            -119, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13, 73, 72, 68, 82,
            0, 0, 0, 24, 0, 0, 0, 24, 8, 6, 0, 0, 0, -32, 119, 61,
            -8, 0, 0, 0, 55, 73, 68, 65, 84, 120, -38, 99, -8, -1, -1, 63,
            3, 45, 49, -61, -88, 5, -93, 22, -116, 90, 48, 48, 22, -92, 2, -15,
            38, 50, 113, 42, 33, 11, -108, -1, 83, 14, -108, 7, -44, 2, -102, 7,
            -47, 104, 50, 29, -75, 96, -44, -126, -95, 104, 1, 0, 91, 58, -17, 19,
            2, -105, -50, 113, 0, 0, 0, 0, 73, 69, 78, 68, -82, 66, 96, -126
    };

    static ThemeArchive.DynamicMeta parseMeta(byte[] raw) {
        String text = (raw == null || raw.length == 0) ? "" : new String(raw, StandardCharsets.UTF_8);
        return new ThemeArchive.DynamicMeta(
                readColor(text, "calendarDateColor", DEFAULT_CAL_DATE),
                readColor(text, "calendarWeekdayColor", DEFAULT_CAL_WEEK),
                readColor(text, "calendarShadowColor", DEFAULT_CAL_SHADOW),
                readColor(text, "weatherTextColor", DEFAULT_WEATHER_TEXT),
                readBool(text, "calendarUseBg", false),
                readFloat(text, "calendarDateX", 0.50f),
                readFloat(text, "calendarDateY", 0.585f),
                readFloat(text, "calendarDateSize", 0.33f),
                readFloat(text, "calendarDateRotate", 0.0f),
                readColor(text, "calendarDateStrokeColor", "#00000000"),
                readFloat(text, "calendarDateStrokeWidth", 0.0f),
                readColor(text, "calendarDateShadowColor", "#00000000"),
                readFloat(text, "calendarDateShadowDy", 0.0f),
                readBool(text, "calendarAntiAlias", true),
                readFloat(text, "weatherTextSize", 0.14f),
                readFloat(text, "weatherPillY", 0.815f),
                readColor(text, "weatherPillFill", ""),
                readColor(text, "weatherPillBorder", "#00000000"),
                readFloat(text, "weatherPillBorderWidth", 1.5f),
                readFloat(text, "weatherPillRadius", 16.0f),
                readBool(text, "weatherBgTransparent", false),
                readBool(text, "calendarWeekdayShow", false),
                readString(text, "calendarWeekdayText", ""),
                readFloat(text, "calendarWeekdayY", 0.24f),
                readFloat(text, "calendarWeekdaySize", 0.14f),
                readBool(text, "calendarWeekdayBold", false)
        );
    }

    private static String readString(String json, String key, String fallback) {
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"\\\\]*)\"");
        Matcher m = p.matcher(json);
        return m.find() ? m.group(1) : fallback;
    }

    private static String readColor(String json, String key, String fallback) {
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"(#[0-9A-Fa-f]{6,8})\"");
        Matcher m = p.matcher(json);
        if (!m.find()) return fallback;
        String raw = m.group(1).toUpperCase(Locale.ROOT);
        if (raw.length() == 7) return "#FF" + raw.substring(1);
        if (raw.length() == 9) return raw;
        return fallback;
    }

    private static boolean readBool(String json, String key, boolean fallback) {
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(true|false)");
        Matcher m = p.matcher(json);
        if (!m.find()) return fallback;
        return "true".equals(m.group(1));
    }

    private static float readFloat(String json, String key, float fallback) {
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?)");
        Matcher m = p.matcher(json);
        if (!m.find()) return fallback;
        try {
            return Float.parseFloat(m.group(1));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static String fmtFloat(float v) {
        if (Math.abs(v - Math.round(v)) < 0.001f) return Integer.toString(Math.round(v));
        return String.format(Locale.ROOT, "%.1f", v);
    }

    static final class Outcome {
        final int groupsWritten;
        final boolean needsHuaweiHonorLauncher;

        Outcome(int groupsWritten, boolean needsHuaweiHonorLauncher) {
            this.groupsWritten = groupsWritten;
            this.needsHuaweiHonorLauncher = needsHuaweiHonorLauncher;
        }
    }

    private ThemeDynamicIcons() {}

    static String calendarSpriteKey(int day) {
        return "calendar_d" + day;
    }

    static String calendarDigitKey(int digit) {
        return "dynamic/calendar_digit_" + digit + ".png";
    }

    static boolean hasFullCalendarSprites(ThemeArchive.Renderer renderer) {
        for (int day = 1; day <= 31; day++) {
            if (!renderer.hasDynamicAsset(calendarSpriteKey(day))) return false;
        }
        return true;
    }

    static boolean hasAllCalendarDigits(ThemeArchive.Renderer renderer) {
        for (int d = 0; d <= 9; d++) {
            if (!renderer.hasDynamicAsset(calendarDigitKey(d))) return false;
        }
        return true;
    }

    static boolean hasClockAssets(ThemeArchive.Renderer renderer) {
        return renderer.hasDynamicAsset(CLOCK_DIAL)
                && renderer.hasDynamicAsset(CLOCK_HOUR)
                && renderer.hasDynamicAsset(CLOCK_MINUTE);
    }

    static boolean useStyledCalendar(ThemeArchive.Renderer renderer, ThemeArchive.DynamicMeta meta) {
        if (!renderer.hasDynamicAsset(CALENDAR_BG) || !renderer.hasDynamicFont()) return false;
        return meta.calendarUseBg || !hasFullCalendarSprites(renderer);
    }

    static boolean needsHuaweiHonorLauncher(ThemeArchive.Format format, ThemeArchive.Renderer renderer) {
        if (format != ThemeArchive.Format.HWT && format != ThemeArchive.Format.HNT) return false;
        if (!renderer.allowDynamicSlot("calendar")) return false;
        ThemeArchive.DynamicMeta meta;
        try {
            meta = parseMeta(renderer.readDynamicMeta());
        } catch (IOException ignored) {
            meta = parseMeta(null);
        }
        if (hasFullCalendarSprites(renderer) || useStyledCalendar(renderer, meta)) return false;
        return renderer.hasDynamicAsset(CALENDAR_BG);
    }

    static String transformConfig(boolean useDynamicIcon) {
        return transformConfig(useDynamicIcon, false);
    }

    static String transformConfig(boolean useDynamicIcon, boolean legacyMiui) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<IconTransform>\n")
                .append("  <Config name=\"SupportLayerIcon\" value=\"false\"/>\n")
                .append("  <Config name=\"UseDynamicIcon\" value=\"").append(useDynamicIcon ? "true" : "false").append("\"/>\n")
                .append("  <Config name=\"ConfigIconMask\" value=\"M100 63.2218C100 73.8128 100 79.1083 98.1974 84.809C95.9321 91.0327 91.0295 95.9353 84.8058 98.2006C79.7827 99.7891 75.0686 99.9776 66.7731 100H50H33.2269C24.9314 99.9776 20.2173 99.7891 15.1942 98.2006C8.97051 95.9353 4.06795 91.0327 1.80256 84.809C0 79.1083 0 73.8128 0 63.2218V50V36.7782C0 26.1872 0 20.8917 1.80256 15.191C4.06795 8.96731 8.97051 4.06474 15.1942 1.79936C20.2173 0.210897 24.9314 0.0224359 33.2269 0H50H66.7731C75.0686 0.0224359 79.7827 0.210897 84.8058 1.79936C91.0295 4.06474 95.9321 8.96731 98.1974 15.191C100 20.8917 100 26.1872 100 36.7782V50V63.2218Z\"/>\n");
        if (legacyMiui) {
            sb.append("  <PointsMapping>\n")
                    .append("    <Point fromX=\"0.0\" fromY=\"0.0\" toX=\"9.0\" toY=\"9.0\"/>\n")
                    .append("    <Point fromX=\"0.0\" fromY=\"90.0\" toX=\"9.0\" toY=\"81.0\"/>\n")
                    .append("    <Point fromX=\"90.0\" fromY=\"90.0\" toX=\"81.0\" toY=\"81.0\"/>\n")
                    .append("    <Point fromX=\"90.0\" fromY=\"0.0\" toX=\"81.0\" toY=\"9.0\"/>\n")
                    .append("  </PointsMapping>\n")
                    .append("  <OverridedIrregularContentWidth value=\"54dp\"/>\n")
                    .append("  <OverridedIrregularContentHeight value=\"54dp\"/>\n");
        }
        sb.append("</IconTransform>\n");
        return sb.toString();
    }

    private static void checkCancel(BooleanSupplier cancelled) throws InterruptedIOException {
        if (cancelled != null && cancelled.getAsBoolean()) {
            throw new InterruptedIOException("已取消导出");
        }
    }

    private static byte[] render(ThemeArchive.Renderer renderer, String relPath, int size, int inset) throws IOException {
        return render(renderer, relPath, size, inset, 0);
    }

    private static byte[] render(ThemeArchive.Renderer renderer, String relPath, int size, int inset, int rotateDegrees) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(16384);
        renderer.dynamicAsset(relPath, size, inset, rotateDegrees, out);
        return out.toByteArray();
    }

    private static int hexToRgbInt(String argbHex) {
        if (argbHex != null && argbHex.length() == 9 && argbHex.charAt(0) == '#') {
            return Integer.parseInt(argbHex.substring(3), 16);
        }
        return 0x222222;
    }

    private static String calendarSpriteManifest(int size, boolean includeMiuiExtra, boolean isColorOs) {
        int half = size / 2;
        if (isColorOs) {
            return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                    + "<Icon version=\"1\" frameRate=\"0\" width=\"" + size + "\" height=\"" + size
                    + "\" screenWidth=\"1080\" useVariableUpdater=\"DateTime.Hour\">\n"
                    + "  <Image x=\"" + half + "\" y=\"" + half
                    + "\" align=\"center\" alignV=\"center\" src=\"calendar_d.png\" srcid=\"#date\"/>\n"
                    + "</Icon>\n";
        }
        String extra = includeMiuiExtra ? " " + MIUI_EXTRA_RES : "";
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<Icon version=\"2\" frameRate=\"0\" width=\"" + size + "\" height=\"" + size
                + "\" screenWidth=\"1080\" useVariableUpdater=\"DateTime.Day\" resDensity=\"480\"" + extra + ">\n"
                + "  <VariableBinders>\n"
                + "    <BroadcastBinder action=\"android.intent.action.TIME_SET\"/>\n"
                + "    <BroadcastBinder action=\"android.intent.action.DATE_CHANGED\"/>\n"
                + "    <BroadcastBinder action=\"android.intent.action.TIMEZONE_CHANGED\"/>\n"
                + "  </VariableBinders>\n"
                + "  <Image x=\"" + half + "\" y=\"" + half
                + "\" align=\"center\" alignV=\"center\" src=\"calendar_d.png\" srcid=\"#date\"/>\n"
                + "</Icon>\n";
    }

    private static String calendarBgManifest(int size, boolean includeMiuiExtra, boolean hasDigits,
                                             ThemeArchive.DynamicMeta meta, boolean isColorOs) {
        int half = size / 2;
        String numNode = hasDigits
                ? "  <ImageNumber x=\"" + half + "\" y=\"" + (half + (size >= 192 ? 6 : 5))
                + "\" align=\"center\" alignV=\"center\" src=\"date.png\" number=\"#date\"/>\n"
                : "  <DateTime x=\"" + half + "\" y=\"" + (half + (size >= 192 ? 12 : 11))
                + "\" align=\"center\" alignV=\"center\" size=\"" + (size >= 192 ? 82 : 78)
                + "\" color=\"" + meta.calendarDateColor + "\" format=\"d\"/>\n";
        if (isColorOs) {
            return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                    + "<Icon version=\"1\" frameRate=\"0\" width=\"" + size + "\" height=\"" + size
                    + "\" screenWidth=\"1080\" useVariableUpdater=\"DateTime.Hour\">\n"
                    + "  <Image x=\"" + half + "\" y=\"" + half + "\" align=\"center\" alignV=\"center\" src=\"icon_bg.png\"/>\n"
                    + numNode
                    + "</Icon>\n";
        }
        String extra = includeMiuiExtra ? " " + MIUI_EXTRA_RES : "";
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<Icon version=\"2\" frameRate=\"0\" width=\"" + size + "\" height=\"" + size
                + "\" screenWidth=\"1080\" useVariableUpdater=\"DateTime.Day\" resDensity=\"480\"" + extra + ">\n"
                + "  <VariableBinders>\n"
                + "    <BroadcastBinder action=\"android.intent.action.TIME_SET\"/>\n"
                + "    <BroadcastBinder action=\"android.intent.action.DATE_CHANGED\"/>\n"
                + "    <BroadcastBinder action=\"android.intent.action.TIMEZONE_CHANGED\"/>\n"
                + "  </VariableBinders>\n"
                + "  <Image x=\"" + half + "\" y=\"" + half + "\" align=\"center\" alignV=\"center\" src=\"icon_bg.png\"/>\n"
                + numNode
                + "</Icon>\n";
    }

    private static int readBeInt(byte[] b, int off) {
        return ((b[off] & 0xFF) << 24) | ((b[off + 1] & 0xFF) << 16)
                | ((b[off + 2] & 0xFF) << 8) | (b[off + 3] & 0xFF);
    }

    private static int readBeUShort(byte[] b, int off) {
        return ((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF);
    }

    private static int readBeShort(byte[] b, int off) {
        return (short) readBeUShort(b, off);
    }

    private static int paethPredictor(int a, int b, int c) {
        int p = a + b - c;
        int pa = Math.abs(p - a);
        int pb = Math.abs(p - b);
        int pc = Math.abs(p - c);
        if (pa <= pb && pa <= pc) return a;
        return pb <= pc ? b : c;
    }

    private static final class RgbaImage {
        final int w;
        final int h;
        final byte[] pixels; // w * h * 4 RGBA bytes

        RgbaImage(int w, int h, byte[] pixels) {
            this.w = w;
            this.h = h;
            this.pixels = pixels;
        }
    }

    private static RgbaImage decodeRgbaPng(byte[] pngBytes) {
        if (pngBytes == null || pngBytes.length < 33
                || pngBytes[0] != (byte) 0x89 || pngBytes[1] != 0x50
                || pngBytes[2] != 0x4E || pngBytes[3] != 0x47) {
            return null;
        }
        int pos = 8;
        int w = -1, h = -1, bitDepth = -1, colorType = -1, interlace = -1;
        ByteArrayOutputStream idat = new ByteArrayOutputStream(pngBytes.length);
        while (pos + 12 <= pngBytes.length) {
            int len = readBeInt(pngBytes, pos);
            if (len < 0 || pos + 12 + len > pngBytes.length) return null;
            String type = new String(pngBytes, pos + 4, 4, StandardCharsets.US_ASCII);
            int dataOff = pos + 8;
            if ("IHDR".equals(type) && len >= 13) {
                w = readBeInt(pngBytes, dataOff);
                h = readBeInt(pngBytes, dataOff + 4);
                bitDepth = pngBytes[dataOff + 8] & 0xFF;
                colorType = pngBytes[dataOff + 9] & 0xFF;
                interlace = pngBytes[dataOff + 12] & 0xFF;
            } else if ("IDAT".equals(type)) {
                idat.write(pngBytes, dataOff, len);
            } else if ("IEND".equals(type)) {
                break;
            }
            pos += 12 + len;
        }
        if (w <= 0 || h <= 0 || bitDepth != 8 || interlace != 0 || (colorType != 6 && colorType != 2)) {
            return null;
        }
        int bpp = colorType == 6 ? 4 : 3;
        int stride = w * bpp;
        int expected = h * (1 + stride);
        byte[] raw = new byte[expected];
        java.util.zip.Inflater inf = new java.util.zip.Inflater();
        try {
            inf.setInput(idat.toByteArray());
            int off = 0;
            while (off < expected && !inf.finished()) {
                int n = inf.inflate(raw, off, expected - off);
                if (n <= 0) break;
                off += n;
            }
            if (off < expected) return null;
        } catch (java.util.zip.DataFormatException ignored) {
            return null;
        } finally {
            inf.end();
        }
        byte[] prev = new byte[stride];
        byte[] curr = new byte[stride];
        byte[] rgba = new byte[w * h * 4];
        for (int y = 0; y < h; y++) {
            int inRow = y * (1 + stride);
            int filter = raw[inRow] & 0xFF;
            for (int i = 0; i < stride; i++) {
                int v = raw[inRow + 1 + i] & 0xFF;
                int a = i >= bpp ? (curr[i - bpp] & 0xFF) : 0;
                int b = prev[i] & 0xFF;
                int c = i >= bpp ? (prev[i - bpp] & 0xFF) : 0;
                int recon;
                switch (filter) {
                    case 0: recon = v; break;
                    case 1: recon = (v + a) & 0xFF; break;
                    case 2: recon = (v + b) & 0xFF; break;
                    case 3: recon = (v + ((a + b) >>> 1)) & 0xFF; break;
                    case 4: recon = (v + paethPredictor(a, b, c)) & 0xFF; break;
                    default: return null;
                }
                curr[i] = (byte) recon;
            }
            int dstRow = y * w * 4;
            for (int x = 0; x < w; x++) {
                int srcOff = x * bpp;
                int dstOff = dstRow + x * 4;
                rgba[dstOff] = curr[srcOff];
                rgba[dstOff + 1] = curr[srcOff + 1];
                rgba[dstOff + 2] = curr[srcOff + 2];
                rgba[dstOff + 3] = bpp == 4 ? curr[srcOff + 3] : (byte) 255;
            }
            byte[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return new RgbaImage(w, h, rgba);
    }

    private static byte[] encodeRgbaPixels(int w, int h, byte[] rgba) {
        byte[] outRaw = new byte[h * (1 + w * 4)];
        for (int y = 0; y < h; y++) {
            System.arraycopy(rgba, y * w * 4, outRaw, y * (1 + w * 4) + 1, w * 4);
        }
        return ThemeFullPack.encodeRgbaPng(w, h, outRaw);
    }

    static byte[] alphaCompositePngs(byte[] bgPng, byte[] fgPng) {
        RgbaImage bg = decodeRgbaPng(bgPng);
        RgbaImage fg = decodeRgbaPng(fgPng);
        if (bg == null || fg == null || bg.w != fg.w || bg.h != fg.h) {
            return fgPng;
        }
        byte[] out = new byte[bg.pixels.length];
        for (int i = 0; i < out.length; i += 4) {
            float fa = (fg.pixels[i + 3] & 0xFF) / 255f;
            float ba = (bg.pixels[i + 3] & 0xFF) / 255f;
            float oa = fa + ba * (1f - fa);
            if (oa <= 1e-6f) continue;
            for (int ch = 0; ch < 3; ch++) {
                float fc = (fg.pixels[i + ch] & 0xFF) / 255f;
                float bc = (bg.pixels[i + ch] & 0xFF) / 255f;
                float oc = (fc * fa + bc * ba * (1f - fa)) / oa;
                out[i + ch] = (byte) Math.min(255, Math.max(0, Math.round(oc * 255f)));
            }
            out[i + 3] = (byte) Math.min(255, Math.max(0, Math.round(oa * 255f)));
        }
        return encodeRgbaPixels(bg.w, bg.h, out);
    }

    /**
     * Fit a Huawei HWT clock hand inside a {@code stripW x h} PNG without clipping silhouettes.
     * Hands already fitting inside columns {@code [1, stripW-2]} of the centered strip are cropped untouched;
     * wider hands are compressed horizontally around the canvas center into {@code stripW - 2} pixels
     * (preserving full vertical length, pivot center, and transparent left/right guard columns).
     */
    static byte[] fitClockHandStripPng(byte[] pngBytes, int stripW) {
        RgbaImage img = decodeRgbaPng(pngBytes);
        if (img == null || img.w <= stripW) return pngBytes;
        int w = img.w, h = img.h;
        int x0 = (w - stripW) / 2;
        int minX = w, maxX = -1;
        for (int y = 0; y < h; y++) {
            int row = y * w * 4;
            for (int x = 0; x < w; x++) {
                if ((img.pixels[row + x * 4 + 3] & 0xFF) > 8) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                }
            }
        }
        byte[] out = new byte[stripW * h * 4];
        if (maxX < minX || (minX >= x0 + 1 && maxX <= x0 + stripW - 2)) {
            for (int y = 0; y < h; y++) {
                System.arraycopy(img.pixels, (y * w + x0) * 4, out, y * stripW * 4, stripW * 4);
            }
            return encodeRgbaPixels(stripW, h, out);
        }
        float centerX = w / 2f;
        float halfSpan = Math.max(centerX - minX, (maxX + 1) - centerX);
        float targetHalf = Math.max(1f, (stripW - 2) / 2f);
        float invScale = halfSpan / targetHalf;
        for (int y = 0; y < h; y++) {
            int srcRow = y * w * 4;
            int dstRow = y * stripW * 4;
            for (int dx = 1; dx < stripW - 1; dx++) {
                float sx = centerX + (dx + 0.5f - stripW / 2f) * invScale - 0.5f;
                int ix0 = (int) Math.floor(sx);
                float fx = sx - ix0;
                int ix1 = ix0 + 1;
                float a0 = 0f, r0 = 0f, g0 = 0f, b0 = 0f;
                if (ix0 >= 0 && ix0 < w) {
                    int o = srcRow + ix0 * 4;
                    a0 = (img.pixels[o + 3] & 0xFF) / 255f;
                    r0 = (img.pixels[o] & 0xFF) * a0;
                    g0 = (img.pixels[o + 1] & 0xFF) * a0;
                    b0 = (img.pixels[o + 2] & 0xFF) * a0;
                }
                float a1 = 0f, r1 = 0f, g1 = 0f, b1 = 0f;
                if (ix1 >= 0 && ix1 < w) {
                    int o = srcRow + ix1 * 4;
                    a1 = (img.pixels[o + 3] & 0xFF) / 255f;
                    r1 = (img.pixels[o] & 0xFF) * a1;
                    g1 = (img.pixels[o + 1] & 0xFF) * a1;
                    b1 = (img.pixels[o + 2] & 0xFF) * a1;
                }
                float oa = a0 * (1f - fx) + a1 * fx;
                if (oa <= 1e-4f) continue;
                int o = dstRow + dx * 4;
                out[o] = (byte) Math.min(255, Math.max(0, Math.round((r0 * (1f - fx) + r1 * fx) / oa)));
                out[o + 1] = (byte) Math.min(255, Math.max(0, Math.round((g0 * (1f - fx) + g1 * fx) / oa)));
                out[o + 2] = (byte) Math.min(255, Math.max(0, Math.round((b0 * (1f - fx) + b1 * fx) / oa)));
                out[o + 3] = (byte) Math.min(255, Math.max(0, Math.round(oa * 255f)));
            }
        }
        return encodeRgbaPixels(stripW, h, out);
    }

    /** Pure-Java TrueType advance-width measurer (cmap format 4/12 + head/hhea/hmtx) matching PIL getlength. */
    static float measureFontMaxWidth(byte[] ttf, int pixelSize, String... samples) {
        if (ttf == null || ttf.length < 64 || pixelSize <= 0 || samples == null || samples.length == 0) {
            return -1f;
        }
        try {
            int numTables = readBeUShort(ttf, 4);
            if (12 + numTables * 16 > ttf.length) return -1f;
            int headOff = -1, headLen = 0, hheaOff = -1, hheaLen = 0;
            int maxpOff = -1, maxpLen = 0, hmtxOff = -1, hmtxLen = 0;
            int cmapOff = -1, cmapLen = 0;
            for (int i = 0; i < numTables; i++) {
                int entry = 12 + i * 16;
                String tag = new String(ttf, entry, 4, StandardCharsets.US_ASCII);
                int off = readBeInt(ttf, entry + 8);
                int len = readBeInt(ttf, entry + 12);
                if (off < 0 || len < 0 || off + len > ttf.length) return -1f;
                if ("head".equals(tag)) { headOff = off; headLen = len; }
                else if ("hhea".equals(tag)) { hheaOff = off; hheaLen = len; }
                else if ("maxp".equals(tag)) { maxpOff = off; maxpLen = len; }
                else if ("hmtx".equals(tag)) { hmtxOff = off; hmtxLen = len; }
                else if ("cmap".equals(tag)) { cmapOff = off; cmapLen = len; }
            }
            if (headOff < 0 || headLen < 20 || hheaOff < 0 || hheaLen < 36
                    || maxpOff < 0 || maxpLen < 6 || hmtxOff < 0 || cmapOff < 0 || cmapLen < 4) {
                return -1f;
            }
            int unitsPerEm = readBeUShort(ttf, headOff + 18);
            int numHMetrics = readBeUShort(ttf, hheaOff + 34);
            int numGlyphs = readBeUShort(ttf, maxpOff + 4);
            if (unitsPerEm <= 0 || numHMetrics <= 0 || numGlyphs <= 0 || hmtxLen < numHMetrics * 4) return -1f;

            int numSub = readBeUShort(ttf, cmapOff + 2);
            int fmt4Off = -1, fmt12Off = -1;
            for (int i = 0; i < numSub; i++) {
                int rec = cmapOff + 4 + i * 8;
                if (rec + 8 > cmapOff + cmapLen) break;
                int pid = readBeUShort(ttf, rec);
                int eid = readBeUShort(ttf, rec + 2);
                int subOff = cmapOff + readBeInt(ttf, rec + 4);
                if (subOff < cmapOff || subOff + 4 > cmapOff + cmapLen) continue;
                int fmt = readBeUShort(ttf, subOff);
                if ((pid == 3 && (eid == 1 || eid == 10)) || pid == 0) {
                    if (fmt == 12 && (fmt12Off < 0 || pid == 3)) fmt12Off = subOff;
                    else if (fmt == 4 && (fmt4Off < 0 || pid == 3)) fmt4Off = subOff;
                }
            }
            if (fmt4Off < 0 && fmt12Off < 0) return -1f;

            float maxPx = 0f;
            float scale = pixelSize / (float) unitsPerEm;
            for (String s : samples) {
                int totalUnits = 0;
                for (int idx = 0; idx < s.length(); ) {
                    int cp = s.codePointAt(idx);
                    idx += Character.charCount(cp);
                    int gid = lookupGlyphId(ttf, fmt4Off, fmt12Off, cmapOff + cmapLen, cp);
                    if (gid < 0 || gid >= numGlyphs) gid = 0;
                    int metricIdx = Math.min(gid, numHMetrics - 1);
                    totalUnits += readBeUShort(ttf, hmtxOff + metricIdx * 4);
                }
                float wPx = totalUnits * scale;
                if (wPx > maxPx) maxPx = wPx;
            }
            return maxPx > 0f ? (float) Math.ceil(maxPx) : -1f;
        } catch (RuntimeException ignored) {
            return -1f;
        }
    }

    private static int lookupGlyphId(byte[] ttf, int fmt4Off, int fmt12Off, int cmapEnd, int cp) {
        if (fmt12Off >= 0 && fmt12Off + 16 <= cmapEnd) {
            int nGroups = readBeInt(ttf, fmt12Off + 12);
            for (int i = 0; i < nGroups; i++) {
                int gOff = fmt12Off + 16 + i * 12;
                if (gOff + 12 > cmapEnd) break;
                int start = readBeInt(ttf, gOff);
                int end = readBeInt(ttf, gOff + 4);
                if (cp >= start && cp <= end) {
                    return readBeInt(ttf, gOff + 8) + (cp - start);
                }
            }
        }
        if (fmt4Off >= 0 && fmt4Off + 14 <= cmapEnd) {
            int segCount = readBeUShort(ttf, fmt4Off + 6) / 2;
            int endCodes = fmt4Off + 14;
            int startCodes = endCodes + segCount * 2 + 2;
            int idDeltas = startCodes + segCount * 2;
            int idRangeOffsets = idDeltas + segCount * 2;
            if (idRangeOffsets + segCount * 2 > cmapEnd) return 0;
            for (int i = 0; i < segCount; i++) {
                int endCode = readBeUShort(ttf, endCodes + i * 2);
                int startCode = readBeUShort(ttf, startCodes + i * 2);
                if (cp >= startCode && cp <= endCode) {
                    int delta = readBeShort(ttf, idDeltas + i * 2);
                    int rangeOffPos = idRangeOffsets + i * 2;
                    int rangeOff = readBeUShort(ttf, rangeOffPos);
                    if (rangeOff == 0) {
                        return (cp + delta) & 0xFFFF;
                    }
                    int glyphOff = rangeOffPos + rangeOff + (cp - startCode) * 2;
                    if (glyphOff + 2 > cmapEnd) return 0;
                    int gid = readBeUShort(ttf, glyphOff);
                    return gid == 0 ? 0 : (gid + delta) & 0xFFFF;
                }
            }
        }
        return 0;
    }

    private static boolean hasVisibleColor(String argbHex) {
        return argbHex != null && argbHex.length() == 9 && argbHex.charAt(0) == '#'
                && !"00".equals(argbHex.substring(1, 3));
    }

    private static String clockManifest(int size, boolean includeMiuiExtra, boolean hasBg, boolean hasSecond,
                                        String bgName, String hourName, String minuteName) {
        int half = size / 2;
        String extra = includeMiuiExtra ? " " + MIUI_EXTRA_RES : "";
        String updater = hasSecond ? "DateTime.Second" : "DateTime.Minute";
        String frameRate = hasSecond ? "1" : "0";
        String minExpr = hasSecond ? "#minute*6+#second/10" : "#minute*6";
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        sb.append("<Icon version=\"2\" frameRate=\"").append(frameRate)
                .append("\" width=\"").append(size).append("\" height=\"").append(size)
                .append("\" screenWidth=\"1080\" resDensity=\"480\"").append(extra)
                .append(" useVariableUpdater=\"").append(updater).append("\">\n");
        sb.append("  <VariableBinders>\n");
        sb.append("    <BroadcastBinder action=\"android.intent.action.TIME_SET\"/>\n");
        sb.append("    <BroadcastBinder action=\"android.intent.action.TIMEZONE_CHANGED\"/>\n");
        sb.append("  </VariableBinders>\n");
        sb.append("  <Var name=\"hour_angle_raw\" expression=\"#hour12*30+#minute/2\"/>\n");
        sb.append("  <Var name=\"minute_angle_raw\" expression=\"").append(minExpr).append("\"/>\n");
        if (hasSecond) {
            sb.append("  <Var name=\"second_angle\" expression=\"#second*6\"/>\n");
        }
        sb.append("  <Image x=\"").append(half).append("\" y=\"").append(half)
                .append("\" align=\"center\" alignV=\"center\" src=\"").append(bgName).append("\"/>\n");
        if (hasBg) {
            sb.append("  <Image x=\"").append(half).append("\" y=\"").append(half)
                    .append("\" align=\"center\" alignV=\"center\" src=\"clock_dial.png\"/>\n");
        }
        sb.append("  <Image x=\"").append(half).append("\" y=\"").append(half)
                .append("\" align=\"center\" alignV=\"center\" pivotX=\"").append(half).append("\" pivotY=\"").append(half)
                .append("\" src=\"").append(hourName).append("\" rotation=\"#hour_angle_raw\"/>\n");
        sb.append("  <Image x=\"").append(half).append("\" y=\"").append(half)
                .append("\" align=\"center\" alignV=\"center\" pivotX=\"").append(half).append("\" pivotY=\"").append(half)
                .append("\" src=\"").append(minuteName).append("\" rotation=\"#minute_angle_raw\"/>\n");
        if (hasSecond) {
            sb.append("  <Image x=\"").append(half).append("\" y=\"").append(half)
                    .append("\" align=\"center\" alignV=\"center\" pivotX=\"").append(half).append("\" pivotY=\"").append(half)
                    .append("\" src=\"clock_second.png\" rotation=\"#second_angle\"/>\n");
        }
        sb.append("</Icon>\n");
        return sb.toString();
    }

    /** ColorOS .theme clock manifest matching real Minma/OneUI samples (images/drawable-xxhdpi/, angle/centerX/centerY, no second). */
    private static String colorClockManifest(int size) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<Icon version=\"1\" frameRate=\"0\" width=\"" + size + "\" height=\"" + size
                + "\" screenWidth=\"1080\" useVariableUpdater=\"DateTime.Minute\">\n"
                + "  <Var name=\"icon_width\" expression=\"" + size + "\" type=\"int\" const=\"true\"/>\n"
                + "  <Var name=\"icon_height\" expression=\"" + size + "\" type=\"int\" const=\"true\"/>\n"
                + "  <Var name=\"icon_aspect_ratio\" expression=\"1.0*#icon_width/#icon_height\" type=\"float\" const=\"true\"/>\n"
                + "  <Var name=\"hour_angle_raw\" expression=\"#hour12*30+#minute/2\"/>\n"
                + "  <Var name=\"minute_angle_raw\" expression=\"#minute*6\"/>\n"
                + "  <Group>\n"
                + "    <Image w=\"#icon_width\" h=\"#icon_height\" x=\"#icon_width/2\" y=\"#icon_height/2\" align=\"center\" alignV=\"center\" src=\"clock_day_bg.png\"/>\n"
                + "    <Image w=\"#icon_width\" h=\"#icon_height\" x=\"#icon_width/2\" y=\"#icon_height/2\" align=\"center\" alignV=\"center\" angle=\"#minute_angle_raw\" centerX=\"#icon_width/2\" centerY=\"#icon_height/2\" src=\"clock_day_minute.png\"/>\n"
                + "    <Image w=\"#icon_width\" h=\"#icon_height\" x=\"#icon_width/2\" y=\"#icon_height/2\" align=\"center\" alignV=\"center\" angle=\"#hour_angle_raw\" centerX=\"#icon_width/2\" centerY=\"#icon_height/2\" src=\"clock_day_hour.png\"/>\n"
                + "  </Group>\n"
                + "</Icon>\n";
    }

    private static String weatherManifest(ThemeArchive.DynamicMeta meta, boolean hasFont, byte[] fontBytes) {
        int textSize = Math.max(16, Math.round(MIUI_SIZE * meta.weatherTextSize));
        int textY = Math.round(MIUI_SIZE * meta.weatherPillY);
        String fontAttr = hasFont ? " fontPath=\"digits.ttf\"" : "";
        StringBuilder pill = new StringBuilder();
        if (meta.weatherPillFill != null && !meta.weatherPillFill.isEmpty()) {
            int pillH = Math.max(36, textSize + 14);
            float measured = hasFont ? measureFontMaxWidth(fontBytes, textSize, "-28°", "100°", "-10°") : -1f;
            int rawW = measured > 0f
                    ? (int) Math.ceil(measured + textSize * 0.6f)
                    : Math.round(textSize * 3.0f);
            int pillW = Math.min(MIUI_SIZE - 8, Math.max(74, rawW));
            String rad = fmtFloat(Math.max(0f, meta.weatherPillRadius));
            pill.append("  <Rectangle x=\"91\" y=\"").append(textY)
                    .append("\" w=\"").append(pillW).append("\" h=\"").append(pillH)
                    .append("\" align=\"center\" alignV=\"center\" cornerRadius=\"").append(rad).append(',').append(rad)
                    .append("\" fillColor=\"").append(meta.weatherPillFill).append("\"");
            if (hasVisibleColor(meta.weatherPillBorder) && meta.weatherPillBorderWidth > 0f) {
                pill.append(" strokeColor=\"").append(meta.weatherPillBorder)
                        .append("\" weight=\"").append(fmtFloat(meta.weatherPillBorderWidth))
                        .append("\" strokeAlign=\"inner\"");
            }
            pill.append(" visibility=\"#has_weather_temp\"/>\n");
        }
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<Icon version=\"2\" frameRate=\"0\" width=\"" + MIUI_SIZE + "\" height=\"" + MIUI_SIZE
                + "\" screenWidth=\"1080\" resDensity=\"480\" " + MIUI_EXTRA_RES + " useVariableUpdater=\"DateTime.Minute\">\n"
                + "  <ExternalCommands>\n"
                + "    <Trigger action=\"init,resume\">\n"
                + "      <BinderCommand name=\"weather_local\" command=\"refresh\"/>\n"
                + "      <BinderCommand name=\"weather\" command=\"refresh\"/>\n"
                + "      <BinderCommand name=\"weather_legacy\" command=\"refresh\"/>\n"
                + "    </Trigger>\n"
                + "  </ExternalCommands>\n"
                + "  <VariableBinders>\n"
                + "    <ContentProviderBinder name=\"weather_local\" uri=\"content://weather/actualWeatherData/4\" "
                + "columns=\"temperature\" countName=\"has_weather_local\">\n"
                + "      <Variable name=\"weather_temp_local\" type=\"string\" column=\"temperature\"/>\n"
                + "    </ContentProviderBinder>\n"
                + "    <ContentProviderBinder name=\"weather\" uri=\"content://weather/actualWeatherData/1\" "
                + "columns=\"city_name,description,temperature,weather_type\" countName=\"has_weather\">\n"
                + "      <Variable name=\"weather_type_v1\" type=\"int\" column=\"weather_type\"/>\n"
                + "      <Variable name=\"weather_temp_raw\" type=\"string\" column=\"temperature\"/>\n"
                + "    </ContentProviderBinder>\n"
                + "    <ContentProviderBinder name=\"weather_legacy\" uri=\"content://weather/weather\" "
                + "columns=\"city_name,description,temperature,weather_type\" countName=\"has_weather_legacy\">\n"
                + "      <Variable name=\"weather_type_legacy\" type=\"int\" column=\"weather_type\"/>\n"
                + "      <Variable name=\"weather_temp_legacy\" type=\"string\" column=\"temperature\"/>\n"
                + "    </ContentProviderBinder>\n"
                + "  </VariableBinders>\n"
                + "  <Var name=\"weather_type\" expression=\"ifelse(#has_weather,#weather_type_v1,#has_weather_legacy,#weather_type_legacy,2)\"/>\n"
                + "  <Var name=\"weather_pic\" expression=\"" + MAML_WEATHER_EXPR + "\"/>\n"
                + "  <Var name=\"weather_temp_c4\" type=\"string\" expression=\"strReplaceAll(@weather_temp_local,'[.][0-9]*|[^0-9-]','')\"/>\n"
                + "  <Var name=\"weather_temp_c1\" type=\"string\" expression=\"strReplaceAll(@weather_temp_raw,'[.][0-9]*|[^0-9-]','')\"/>\n"
                + "  <Var name=\"weather_temp_c0\" type=\"string\" expression=\"strReplaceAll(@weather_temp_legacy,'[.][0-9]*|[^0-9-]','')\"/>\n"
                + "  <Var name=\"weather_temp_clean\" type=\"string\" expression=\"ifelse(strMatches(@weather_temp_c4,'-?[0-9]+'),@weather_temp_c4,strMatches(@weather_temp_c1,'-?[0-9]+'),@weather_temp_c1,strMatches(@weather_temp_c0,'-?[0-9]+'),@weather_temp_c0,'')\"/>\n"
                + "  <Var name=\"has_weather_temp\" expression=\"strMatches(@weather_temp_clean,'-?[0-9]+')\"/>\n"
                + "  <Image x=\"91\" y=\"91\" align=\"center\" alignV=\"center\" src=\"weather.png\" srcid=\"#weather_pic\"/>\n"
                + pill
                + "  <Text x=\"91\" y=\"" + textY + "\" align=\"center\" alignV=\"center\" size=\"" + textSize
                + "\" color=\"" + meta.weatherTextColor + "\"" + fontAttr
                + " textExp=\"@weather_temp_clean+'°'\" visibility=\"#has_weather_temp\"/>\n"
                + "</Icon>\n";
    }

    private static boolean putAllOrStop(ThemeZip zip, List<Map.Entry<String, byte[]>> files,
                                        BooleanSupplier cancelled) throws IOException {
        for (Map.Entry<String, byte[]> entry : files) {
            checkCancel(cancelled);
            String path = entry.getKey();
            boolean deflate = path.endsWith(".xml");
            if (!zip.putBytes(path, entry.getValue(), deflate)) {
                return false;
            }
        }
        return true;
    }

    private static List<Map.Entry<String, byte[]>> renderStyledCalendarFiles(
            String prefix, String suffix, int size, int inset,
            ThemeArchive.Renderer renderer, BooleanSupplier cancelled) throws IOException {
        List<Map.Entry<String, byte[]>> files = new ArrayList<>(32);
        for (int day = 1; day <= 31; day++) {
            checkCancel(cancelled);
            ByteArrayOutputStream buf = new ByteArrayOutputStream(16384);
            if (!renderer.renderStyledCalendarDay(day, size, inset, buf) || buf.size() == 0) {
                return null;
            }
            files.add(new AbstractMap.SimpleImmutableEntry<>(prefix + day + suffix, buf.toByteArray()));
        }
        return files;
    }

    private static byte[] buildHwWeatherBackingCard(byte[] sunnyPng) {
        RgbaImage im = decodeRgbaPng(sunnyPng);
        if (im == null) return null;
        double lumSum = 0.0;
        int count = 0;
        byte[] px = im.pixels;
        for (int i = 0; i < px.length; i += 4) {
            int a = px[i + 3] & 0xFF;
            if (a > 32) {
                int r = px[i] & 0xFF, g = px[i + 1] & 0xFF, b = px[i + 2] & 0xFF;
                lumSum += 0.2126 * r + 0.7152 * g + 0.0722 * b;
                count++;
            }
        }
        if (count == 0) return null;
        double avgLum = lumSum / count;
        // Restrained rounded squircle (bbox 10,10,182,182; official ~0.77 coverage) so frameless glyphs stay crisp.
        String fillHex = avgLum >= 140.0 ? "#EB252A34" : "#F2F5F2ED";
        String borderHex = avgLum >= 140.0 ? "#24FFFFFF" : "#1C1F2937";
        return ThemeFullHuaweiHonor.renderRoundedCardPng(HW_SIZE, 10, 38.0, fillHex, borderHex);
    }

    private static List<Map.Entry<String, byte[]>> renderFancyCalendarFiles(
            int size, int inset, boolean includeMiuiExtra,
            ThemeArchive.Renderer renderer, ThemeArchive.DynamicMeta meta,
            BooleanSupplier cancelled) throws IOException {
        return renderFancyCalendarFiles(size, inset, includeMiuiExtra, false, renderer, meta, cancelled);
    }

    private static List<Map.Entry<String, byte[]>> renderFancyCalendarFiles(
            int size, int inset, boolean includeMiuiExtra, boolean isColorOs,
            ThemeArchive.Renderer renderer, ThemeArchive.DynamicMeta meta,
            BooleanSupplier cancelled) throws IOException {
        String imgSubdir = isColorOs ? "images/drawable-xxhdpi/" : "";
        if (useStyledCalendar(renderer, meta)) {
            List<Map.Entry<String, byte[]>> styled = renderStyledCalendarFiles(
                    imgSubdir + "calendar_d_", ".png", size, inset, renderer, cancelled);
            if (styled != null) {
                styled.add(new AbstractMap.SimpleImmutableEntry<>(
                        "manifest.xml",
                        calendarSpriteManifest(size, includeMiuiExtra, isColorOs).getBytes(StandardCharsets.UTF_8)));
                return styled;
            }
        }
        List<Map.Entry<String, byte[]>> files = new ArrayList<>();
        if (hasFullCalendarSprites(renderer)) {
            for (int day = 1; day <= 31; day++) {
                checkCancel(cancelled);
                files.add(new AbstractMap.SimpleImmutableEntry<>(
                        imgSubdir + "calendar_d_" + day + ".png",
                        render(renderer, calendarSpriteKey(day), size, inset)));
            }
            files.add(new AbstractMap.SimpleImmutableEntry<>(
                    "manifest.xml",
                    calendarSpriteManifest(size, includeMiuiExtra, isColorOs).getBytes(StandardCharsets.UTF_8)));
            return files;
        }
        if (renderer.hasDynamicAsset(CALENDAR_BG)) {
            checkCancel(cancelled);
            String bgKey = resolveCalendarBgKey(renderer, isColorOs ? CALENDAR_BG_COLOROS : CALENDAR_BG_MIUI);
            files.add(new AbstractMap.SimpleImmutableEntry<>(
                    imgSubdir + "icon_bg.png", render(renderer, bgKey, size, inset)));
            boolean hasDigits = hasAllCalendarDigits(renderer);
            if (hasDigits) {
                for (int d = 0; d <= 9; d++) {
                    checkCancel(cancelled);
                    files.add(new AbstractMap.SimpleImmutableEntry<>(
                            imgSubdir + "date_" + d + ".png",
                            render(renderer, calendarDigitKey(d), size, inset)));
                }
            }
            files.add(new AbstractMap.SimpleImmutableEntry<>(
                    "manifest.xml",
                    calendarBgManifest(size, includeMiuiExtra, hasDigits, meta, isColorOs).getBytes(StandardCharsets.UTF_8)));
            return files;
        }
        return null;
    }

    private static List<Map.Entry<String, byte[]>> renderFancyClockFiles(
            int size, int inset, boolean includeMiuiExtra,
            ThemeArchive.Renderer renderer, BooleanSupplier cancelled,
            String bgName, String hourName, String minuteName) throws IOException {
        if (!hasClockAssets(renderer)) return null;
        boolean hasBg = renderer.hasDynamicAsset(CLOCK_BG);
        boolean hasSecond = renderer.hasDynamicAsset(CLOCK_SECOND);
        List<Map.Entry<String, byte[]>> files = new ArrayList<>();
        checkCancel(cancelled);
        files.add(new AbstractMap.SimpleImmutableEntry<>(
                bgName,
                render(renderer, hasBg ? CLOCK_BG : CLOCK_DIAL, size, inset)));
        if (hasBg) {
            checkCancel(cancelled);
            files.add(new AbstractMap.SimpleImmutableEntry<>(
                    "clock_dial.png",
                    render(renderer, CLOCK_DIAL, size, inset)));
        }
        checkCancel(cancelled);
        files.add(new AbstractMap.SimpleImmutableEntry<>(
                hourName,
                render(renderer, CLOCK_HOUR, size, inset)));
        checkCancel(cancelled);
        files.add(new AbstractMap.SimpleImmutableEntry<>(
                minuteName,
                render(renderer, CLOCK_MINUTE, size, inset)));
        if (hasSecond) {
            checkCancel(cancelled);
            files.add(new AbstractMap.SimpleImmutableEntry<>(
                    "clock_second.png",
                    render(renderer, CLOCK_SECOND, size, inset)));
        }
        files.add(new AbstractMap.SimpleImmutableEntry<>(
                "manifest.xml",
                clockManifest(size, includeMiuiExtra, hasBg, hasSecond, bgName, hourName, minuteName).getBytes(StandardCharsets.UTF_8)));
        return files;
    }

    private static boolean writeColorClock(ThemeZip inner, String dir, int size, int inset,
                                           ThemeArchive.Renderer renderer,
                                           BooleanSupplier cancelled) throws IOException {
        if (!hasClockAssets(renderer)) return false;
        String imgDir = dir + "/images/drawable-xxhdpi/";
        checkCancel(cancelled);
        byte[] dialPng = render(renderer, CLOCK_DIAL, size, inset);
        byte[] bgPng = dialPng;
        if (renderer.hasDynamicAsset(CLOCK_BG)) {
            checkCancel(cancelled);
            bgPng = alphaCompositePngs(render(renderer, CLOCK_BG, size, inset), dialPng);
        }
        checkCancel(cancelled);
        byte[] hourPng = render(renderer, CLOCK_HOUR, size, inset);
        checkCancel(cancelled);
        byte[] minutePng = render(renderer, CLOCK_MINUTE, size, inset);
        List<Map.Entry<String, byte[]>> files = Arrays.asList(
                new AbstractMap.SimpleImmutableEntry<>(imgDir + "clock_day_bg.png", bgPng),
                new AbstractMap.SimpleImmutableEntry<>(imgDir + "clock_day_hour.png", hourPng),
                new AbstractMap.SimpleImmutableEntry<>(imgDir + "clock_day_minute.png", minutePng),
                new AbstractMap.SimpleImmutableEntry<>(dir + "/manifest.xml",
                        colorClockManifest(size).getBytes(StandardCharsets.UTF_8))
        );
        return putAllOrStop(inner, files, cancelled);
    }

    private static boolean writeMiuiWeather(ThemeZip inner, int inset, ThemeArchive.Renderer renderer,
                                            ThemeArchive.DynamicMeta meta, BooleanSupplier cancelled) throws IOException {
        if (!renderer.hasDynamicAsset(WEATHER_KEYS[0])) return false;
        List<Map.Entry<String, byte[]>> payload = new ArrayList<>();
        for (int i = 0; i < WEATHER_KEYS.length; i++) {
            checkCancel(cancelled);
            String key = renderer.hasDynamicAsset(WEATHER_KEYS[i]) ? WEATHER_KEYS[i] : WEATHER_KEYS[0];
            payload.add(new AbstractMap.SimpleImmutableEntry<>(
                    "weather_" + i + ".png",
                    render(renderer, key, MIUI_SIZE, inset)));
        }
        byte[] fontBytes = renderer.hasDynamicFont() ? renderer.readDynamicFont() : null;
        boolean hasFont = fontBytes != null && fontBytes.length > 0;
        if (hasFont) {
            payload.add(new AbstractMap.SimpleImmutableEntry<>("digits.ttf", fontBytes));
        }
        payload.add(new AbstractMap.SimpleImmutableEntry<>(
                "manifest.xml",
                weatherManifest(meta, hasFont, fontBytes).getBytes(StandardCharsets.UTF_8)));
        List<Map.Entry<String, byte[]>> files = new ArrayList<>(payload.size() * 2);
        for (String pkg : new String[]{"com.miui.weather2", "com.miui.weather"}) {
            for (Map.Entry<String, byte[]> entry : payload) {
                files.add(new AbstractMap.SimpleImmutableEntry<>(
                        "fancy_icons/" + pkg + "/" + entry.getKey(), entry.getValue()));
            }
        }
        return putAllOrStop(inner, files, cancelled);
    }

    static Outcome writeInnerDynamic(ThemeZip inner, ThemeArchive.Format format,
                                     ThemeArchive.Renderer renderer,
                                     BooleanSupplier cancelled) throws IOException {
        return writeInnerDynamic(inner, format, renderer, cancelled, true);
    }

    static Outcome writeInnerDynamic(ThemeZip inner, ThemeArchive.Format format,
                                     ThemeArchive.Renderer renderer,
                                     BooleanSupplier cancelled,
                                     boolean vivoLegacy1x1ClockHands) throws IOException {
        if (format == ThemeArchive.Format.MAGISK_VIVO) {
            int groups = writeVivoDynamicToPrefix(inner, "dynamic_icon/", format.canvas(), renderer, cancelled, vivoLegacy1x1ClockHands);
            return new Outcome(groups, false);
        }
        ThemeArchive.DynamicMeta meta = parseMeta(renderer.readDynamicMeta());
        int groups = 0;
        boolean needsLauncher = false;

        if (format == ThemeArchive.Format.MTZ || format == ThemeArchive.Format.MAGISK) {
            if (renderer.allowDynamicSlot("calendar")) {
                List<Map.Entry<String, byte[]>> calPayload = renderFancyCalendarFiles(MIUI_SIZE, MIUI_INSET, true, renderer, meta, cancelled);
                if (calPayload != null) {
                    List<Map.Entry<String, byte[]>> calFiles = new ArrayList<>(calPayload.size() * 2);
                    for (String pkg : new String[]{"com.android.calendar", "com.xiaomi.calendar"}) {
                        for (Map.Entry<String, byte[]> entry : calPayload) {
                            calFiles.add(new AbstractMap.SimpleImmutableEntry<>(
                                    "fancy_icons/" + pkg + "/" + entry.getKey(), entry.getValue()));
                        }
                    }
                    if (putAllOrStop(inner, calFiles, cancelled)) groups++;
                }
            }
            if (renderer.allowDynamicSlot("clock")) {
                List<Map.Entry<String, byte[]>> clkPayload = renderFancyClockFiles(
                        MIUI_SIZE, MIUI_INSET, true, renderer, cancelled,
                        "icon_bg.png", "clock_hour.png", "clock_minute.png");
                if (clkPayload != null) {
                    List<Map.Entry<String, byte[]>> clkFiles = new ArrayList<>(clkPayload.size() * 2);
                    for (String pkg : new String[]{"com.android.deskclock", "com.miui.deskclock"}) {
                        for (Map.Entry<String, byte[]> entry : clkPayload) {
                            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(
                                    "fancy_icons/" + pkg + "/" + entry.getKey(), entry.getValue()));
                        }
                    }
                    if (putAllOrStop(inner, clkFiles, cancelled)) groups++;
                }
            }
            if (renderer.allowDynamicSlot("weather")
                    && writeMiuiWeather(inner, MIUI_INSET, renderer, meta, cancelled)) {
                groups++;
            }
            return new Outcome(groups, false);
        }

        if (format == ThemeArchive.Format.COLOR) {
            if (renderer.allowDynamicSlot("calendar")) {
                List<Map.Entry<String, byte[]>> calPayload = renderFancyCalendarFiles(
                        COLOR_CALENDAR_SIZE, COLOR_INSET, false, true, renderer, meta, cancelled);
                if (calPayload != null) {
                    // HeyTap 6.3.5 only scans fancy_icons/ic_launcher_calender/images/drawable-xxhdpi/.
                    List<Map.Entry<String, byte[]>> calFiles = new ArrayList<>(calPayload.size());
                    for (Map.Entry<String, byte[]> entry : calPayload) {
                        calFiles.add(new AbstractMap.SimpleImmutableEntry<>(
                                "fancy_icons/ic_launcher_calender/" + entry.getKey(), entry.getValue()));
                    }
                    if (putAllOrStop(inner, calFiles, cancelled)) groups++;
                }
            }
            if (renderer.allowDynamicSlot("clock")
                    && writeColorClock(inner, "fancy_icons/ic_launcher_clock", COLOR_CLOCK_SIZE, COLOR_INSET, renderer, cancelled)) {
                groups++;
            }
            return new Outcome(groups, false);
        }

        if (format == ThemeArchive.Format.HWT || format == ThemeArchive.Format.HNT) {
            boolean isHonor = format == ThemeArchive.Format.HNT;
            int hwInset = isHonor ? 10 : 2;
            String calPkg = isHonor ? "com.hihonor.calendar" : "com.huawei.calendar";
            String clockPkg = isHonor ? "com.hihonor.deskclock" : "com.huawei.deskclock";
            String[] clockPkgs = isHonor
                    ? new String[]{clockPkg, "com.huawei.deskclock"}
                    : new String[]{clockPkg};
            String weatherPkg = isHonor
                    ? "com.hihonor.android.totemweather" : "com.huawei.android.totemweather";

            List<Map.Entry<String, byte[]>> calPayload = null;
            boolean spriteCalendarMode = false;
            if (renderer.allowDynamicSlot("calendar")) {
                if (useStyledCalendar(renderer, meta)) {
                    calPayload = renderStyledCalendarFiles("calendar", ".png", HW_SIZE, hwInset, renderer, cancelled);
                    spriteCalendarMode = calPayload != null;
                }
                if (calPayload == null && hasFullCalendarSprites(renderer)) {
                    calPayload = new ArrayList<>(45);
                    for (int day = 1; day <= 31; day++) {
                        checkCancel(cancelled);
                        calPayload.add(new AbstractMap.SimpleImmutableEntry<>(
                                "calendar" + day + ".png",
                                render(renderer, calendarSpriteKey(day), HW_SIZE, hwInset)));
                    }
                    spriteCalendarMode = true;
                } else if (calPayload == null && renderer.hasDynamicAsset(CALENDAR_BG)) {
                    checkCancel(cancelled);
                    byte[] bg = render(renderer, resolveCalendarBgKey(renderer, CALENDAR_BG_HUAWEI), HW_SIZE, hwInset);
                    calPayload = Arrays.asList(
                            new AbstractMap.SimpleImmutableEntry<>("ic_calendar_background.png", bg),
                            new AbstractMap.SimpleImmutableEntry<>("calendar_background.png", bg)
                    );
                    needsLauncher = true;
                }
            }
            if (calPayload != null) {
                if (spriteCalendarMode) {
                    // Match smartisan173.hwt: 14 transparent weekday masks stop EMUI/MagicOS from drawing weekday text over pre-baked cards.
                    byte[] blank = ThemeFullPack.encodeTransparentPng(HW_SIZE, HW_SIZE);
                    for (String lang : new String[]{"ch", "en"}) {
                        for (int wd = 1; wd <= 7; wd++) {
                            calPayload.add(new AbstractMap.SimpleImmutableEntry<>(
                                    "day" + wd + "_" + lang + ".png", blank));
                        }
                    }
                }
                List<Map.Entry<String, byte[]>> calFiles = new ArrayList<>(calPayload.size() * 2);
                for (String pkg : new String[]{"com.android.calendar", calPkg}) {
                    for (Map.Entry<String, byte[]> entry : calPayload) {
                        calFiles.add(new AbstractMap.SimpleImmutableEntry<>(
                                "dynamic_icons/" + pkg + "/" + entry.getKey(), entry.getValue()));
                    }
                }
                if (putAllOrStop(inner, calFiles, cancelled)) groups++;
            }

            if (renderer.allowDynamicSlot("clock") && hasClockAssets(renderer)) {
                List<Map.Entry<String, byte[]>> clkPayload = new ArrayList<>();
                boolean hasClkBg = renderer.hasDynamicAsset(CLOCK_BG);
                checkCancel(cancelled);
                byte[] dialPng = render(renderer, CLOCK_DIAL, HW_SIZE, hwInset);
                if (hasClkBg) {
                    checkCancel(cancelled);
                    dialPng = alphaCompositePngs(render(renderer, CLOCK_BG, HW_SIZE, hwInset), dialPng);
                }
                clkPayload.add(new AbstractMap.SimpleImmutableEntry<>("ic_deskclock_dial.png", dialPng));
                checkCancel(cancelled);
                byte[] hourPng = render(renderer, CLOCK_HOUR, HW_SIZE, hwInset);
                checkCancel(cancelled);
                byte[] minPng = render(renderer, CLOCK_MINUTE, HW_SIZE, hwInset);
                boolean hasSec = renderer.hasDynamicAsset(CLOCK_SECOND);
                byte[] secPng = null;
                if (hasSec) {
                    checkCancel(cancelled);
                    secPng = render(renderer, CLOCK_SECOND, HW_SIZE, hwInset);
                }
                if (isHonor) {
                    // Per dh27sc/glaze: Honor MagicOS uses full 192x192 clock hands and mirrors com.huawei.deskclock.
                    clkPayload.add(new AbstractMap.SimpleImmutableEntry<>("ic_deskclock_hour.png", hourPng));
                    clkPayload.add(new AbstractMap.SimpleImmutableEntry<>("ic_deskclock_minute.png", minPng));
                    if (secPng != null) {
                        clkPayload.add(new AbstractMap.SimpleImmutableEntry<>("ic_deskclock_second.png", secPng));
                    }
                } else {
                    // Per Theme Studio 10-12 spec: EMUI uses 18x192 hand strips; fit horizontally without clipping silhouettes.
                    clkPayload.add(new AbstractMap.SimpleImmutableEntry<>(
                            "ic_deskclock_hour.png", fitClockHandStripPng(hourPng, HW_CLOCK_HAND_W)));
                    clkPayload.add(new AbstractMap.SimpleImmutableEntry<>(
                            "ic_deskclock_minute.png", fitClockHandStripPng(minPng, HW_CLOCK_HAND_W)));
                    if (secPng != null) {
                        clkPayload.add(new AbstractMap.SimpleImmutableEntry<>(
                                "ic_deskclock_second.png", fitClockHandStripPng(secPng, HW_CLOCK_HAND_W)));
                    }
                }
                // HWT emits analog clock only in com.huawei.deskclock/ (com.android.deskclock/ is digital-only).
                List<Map.Entry<String, byte[]>> clkFiles = new ArrayList<>(clkPayload.size() * clockPkgs.length);
                for (String pkg : clockPkgs) {
                    for (Map.Entry<String, byte[]> entry : clkPayload) {
                        clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(
                                "dynamic_icons/" + pkg + "/" + entry.getKey(), entry.getValue()));
                    }
                }
                if (putAllOrStop(inner, clkFiles, cancelled)) groups++;
            }

            boolean hasWeatherBg = renderer.hasDynamicAsset(WEATHER_BG);
            boolean hasWeatherSunny = renderer.hasDynamicAsset(WEATHER_KEYS[0]);
            if (renderer.allowDynamicSlot("weather") && (hasWeatherBg || hasWeatherSunny)) {
                String dir = "dynamic_icons/" + weatherPkg;
                List<Map.Entry<String, byte[]>> wFiles = new ArrayList<>();
                // Official HWT 10-12 never ships ic_weather_background.png; keep HNT only when opaque bg is used.
                if (isHonor && !(meta.weatherBgTransparent && hasWeatherSunny)) {
                    checkCancel(cancelled);
                    byte[] hwWeatherBg = render(renderer, hasWeatherBg ? WEATHER_BG : WEATHER_KEYS[0], HW_SIZE, hwInset);
                    wFiles.add(new AbstractMap.SimpleImmutableEntry<>(
                            dir + "/ic_weather_background.png", hwWeatherBg));
                }
                if (hasWeatherSunny) {
                    byte[] backingCard = null;
                    if (meta.weatherBgTransparent) {
                        checkCancel(cancelled);
                        byte[] sunnyProbe = render(renderer, WEATHER_KEYS[0], HW_SIZE, hwInset);
                        backingCard = buildHwWeatherBackingCard(sunnyProbe);
                        Map<String, byte[]> renderedCache = new HashMap<>();
                        renderedCache.put(WEATHER_KEYS[0],
                                backingCard != null ? alphaCompositePngs(backingCard, sunnyProbe) : sunnyProbe);
                        for (String[] pair : WEATHER_HW_MAP) {
                            String chosen = renderer.hasDynamicAsset(pair[0]) ? pair[0] : WEATHER_KEYS[0];
                            byte[] img = renderedCache.get(chosen);
                            if (img == null) {
                                checkCancel(cancelled);
                                byte[] raw = render(renderer, chosen, HW_SIZE, hwInset);
                                img = backingCard != null ? alphaCompositePngs(backingCard, raw) : raw;
                                renderedCache.put(chosen, img);
                            }
                            wFiles.add(new AbstractMap.SimpleImmutableEntry<>(dir + "/" + pair[1], img));
                        }
                    } else {
                        Map<String, byte[]> renderedCache = new HashMap<>();
                        for (String[] pair : WEATHER_HW_MAP) {
                            String chosen = renderer.hasDynamicAsset(pair[0]) ? pair[0] : WEATHER_KEYS[0];
                            byte[] img = renderedCache.get(chosen);
                            if (img == null) {
                                checkCancel(cancelled);
                                img = render(renderer, chosen, HW_SIZE, hwInset);
                                renderedCache.put(chosen, img);
                            }
                            wFiles.add(new AbstractMap.SimpleImmutableEntry<>(dir + "/" + pair[1], img));
                        }
                    }
                }
                if (!wFiles.isEmpty() && putAllOrStop(inner, wFiles, cancelled)) groups++;
            }
            return new Outcome(groups, needsLauncher);
        }

        return new Outcome(0, false);
    }

    static boolean writeOuterLauncherModule(ThemeZip outer, ThemeArchive.Format format,
                                            ThemeArchive.Renderer renderer, File tempDir,
                                            BooleanSupplier cancelled) throws IOException {
        if (!needsHuaweiHonorLauncher(format, renderer)) return false;
        ThemeArchive.DynamicMeta meta = parseMeta(renderer.readDynamicMeta());
        boolean isHonor = format == ThemeArchive.Format.HNT;
        String moduleName = isHonor ? "com.hihonor.android.launcher" : "com.huawei.android.launcher";
        String rootTag = "resources";
        byte[] xmlBytes = ("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<" + rootTag + ">\n"
                + "  <color name=\"calendar_dynamic_date\">" + meta.calendarDateColor + "</color>\n"
                + "  <color name=\"calendar_dynamic\">" + meta.calendarWeekdayColor + "</color>\n"
                + "  <color name=\"calendar_dynamic_shadow\">" + meta.calendarShadowColor + "</color>\n"
                + "</" + rootTag + ">\n").getBytes(StandardCharsets.UTF_8);
        File tmp = tempDir == null
                ? File.createTempFile("toast-launcher-", ".zip")
                : File.createTempFile("toast-launcher-", ".zip", tempDir);
        try {
            CRC32 crc = new CRC32();
            CheckedOutputStream checked = new CheckedOutputStream(
                    new BufferedOutputStream(new FileOutputStream(tmp), 16384), crc);
            ThemeZip lz = new ThemeZip(checked);
            lz.setCancelled(cancelled);
            try {
                if (!lz.putBytes("theme.xml", xmlBytes, true)) {
                    throw new IOException("无法写入桌面动态日历配置");
                }
                if (isHonor && !lz.putBytes("night/theme.xml", xmlBytes, true)) {
                    throw new IOException("无法写入荣耀暗色桌面动态日历配置");
                }
                lz.finish();
            } catch (Throwable t) {
                lz.abort();
                throw t;
            } finally {
                lz.close();
            }
            if (!outer.putFileWithCrc(moduleName, tmp, crc.getValue(), tmp.length(), false)) {
                throw new IOException("主题包容量已达厂商上限，无法写入桌面模块：" + moduleName);
            }
            return true;
        } finally {
            tmp.delete();
        }
    }

    static int writeVivoDynamic(ThemeZip outer, ThemeArchive.Format format,
                                ThemeArchive.Renderer renderer,
                                BooleanSupplier cancelled) throws IOException {
        return writeVivoDynamic(outer, format, renderer, cancelled, true);
    }

    static int writeVivoDynamic(ThemeZip outer, ThemeArchive.Format format,
                                ThemeArchive.Renderer renderer,
                                BooleanSupplier cancelled,
                                boolean vivoLegacy1x1ClockHands) throws IOException {
        if (!format.vivo()) return 0;
        return writeVivoDynamicToPrefix(outer, "icons/dynamic_icon/", format.canvas(), renderer, cancelled, vivoLegacy1x1ClockHands);
    }

    private static double rgbLum(int r, int g, int b) {
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    /**
     * Adapt OS7 framed calendar_bg_1x1_*.png against BBKLauncher2 V() hardcoded text colors
     * (#000000 in light mode, near-white in dark mode) while preserving silhouette alpha and outer border.
     */
    static byte[] adaptOs7CalendarBgPng(byte[] pngBytes, boolean darkMode) {
        RgbaImage img = decodeRgbaPng(pngBytes);
        if (img == null || img.w < 32 || img.h < 32) return pngBytes;
        int w = img.w, h = img.h;
        byte[] px = img.pixels;

        int xStart = (int) Math.floor(w * 0.22), xEnd = (int) Math.floor(w * 0.78);
        int wyStart = (int) Math.floor(h * 0.14), wyEnd = (int) Math.floor(h * 0.30);
        int dyStart = (int) Math.floor(h * 0.38), dyEnd = (int) Math.floor(h * 0.74);

        double weekLumSum = 0.0;
        int weekCount = 0;
        for (int y = wyStart; y < wyEnd; y++) {
            int row = y * w * 4;
            for (int x = xStart; x < xEnd; x++) {
                int o = row + x * 4;
                if ((px[o + 3] & 0xFF) >= 200) {
                    weekLumSum += rgbLum(px[o] & 0xFF, px[o + 1] & 0xFF, px[o + 2] & 0xFF);
                    weekCount++;
                }
            }
        }
        double dateLumSum = 0.0, dateRSum = 0.0, dateGSum = 0.0, dateBSum = 0.0;
        int dateCount = 0;
        for (int y = dyStart; y < dyEnd; y++) {
            int row = y * w * 4;
            for (int x = xStart; x < xEnd; x++) {
                int o = row + x * 4;
                if ((px[o + 3] & 0xFF) >= 200) {
                    int r = px[o] & 0xFF, g = px[o + 1] & 0xFF, b = px[o + 2] & 0xFF;
                    dateLumSum += rgbLum(r, g, b);
                    dateRSum += r;
                    dateGSum += g;
                    dateBSum += b;
                    dateCount++;
                }
            }
        }
        if (weekCount == 0 || dateCount == 0) return pngBytes;
        double weekLum = weekLumSum / weekCount;
        double dateLum = dateLumSum / dateCount;
        if (!darkMode && weekLum >= 175.0 && dateLum >= 175.0) return pngBytes;
        if (darkMode && weekLum <= 95.0 && dateLum <= 95.0) return pngBytes;

        int[] rowMinX = new int[h];
        int[] rowMaxX = new int[h];
        int[] colMinY = new int[w];
        int[] colMaxY = new int[w];
        java.util.Arrays.fill(rowMinX, w);
        java.util.Arrays.fill(rowMaxX, -1);
        java.util.Arrays.fill(colMinY, h);
        java.util.Arrays.fill(colMaxY, -1);
        int minY = h, maxY = -1;
        for (int y = 0; y < h; y++) {
            int row = y * w * 4;
            for (int x = 0; x < w; x++) {
                if ((px[row + x * 4 + 3] & 0xFF) >= 180) {
                    if (x < rowMinX[y]) rowMinX[y] = x;
                    if (x > rowMaxX[y]) rowMaxX[y] = x;
                    if (y < colMinY[x]) colMinY[x] = y;
                    if (y > colMaxY[x]) colMaxY[x] = y;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        int cardH = maxY >= minY ? (maxY - minY + 1) : h;

        boolean headerOnlyLight = !darkMode && dateLum >= 175.0 && weekLum < 175.0;
        byte[] out = px.clone();
        if (headerOnlyLight && maxY >= minY) {
            int scanStart = Math.min(maxY, minY + Math.round(cardH * 0.16f));
            int scanEnd = Math.min(maxY, minY + Math.round(cardH * 0.44f));
            int mx0 = (int) Math.floor(w * 0.25), mx1 = (int) Math.floor(w * 0.75);
            double lightThresh = Math.min(205.0, dateLum - 22.0);
            int firstLightY = -1;
            for (int y = scanStart; y <= scanEnd; y++) {
                int row = y * w * 4;
                double sum = 0.0;
                int cnt = 0;
                for (int x = mx0; x < mx1; x++) {
                    int o = row + x * 4;
                    if ((px[o + 3] & 0xFF) >= 200) {
                        sum += rgbLum(px[o] & 0xFF, px[o + 1] & 0xFF, px[o + 2] & 0xFF);
                        cnt++;
                    }
                }
                if (cnt > 0 && (sum / cnt) >= lightThresh) {
                    firstLightY = y;
                    break;
                }
            }
            int headerEndY = firstLightY > 0
                    ? Math.min(maxY, firstLightY)
                    : Math.min(maxY, minY + Math.round(cardH * 0.36f));
            double boostedSum = 0.0;
            int boostedCnt = 0;
            for (int y = wyStart; y < wyEnd; y++) {
                int row = y * w * 4;
                for (int x = xStart; x < xEnd; x++) {
                    int o = row + x * 4;
                    if ((px[o + 3] & 0xFF) >= 200) {
                        int r = px[o] & 0xFF, g = px[o + 1] & 0xFF, b = px[o + 2] & 0xFF;
                        int maxC = Math.max(r, Math.max(g, b));
                        double scale = maxC > 0 ? Math.min(255.0 / maxC, 1.38) : 1.0;
                        double vr = Math.min(255.0, r * scale);
                        double vg = Math.min(255.0, g * scale);
                        double vb = Math.min(255.0, b * scale);
                        boostedSum += 0.2126 * vr + 0.7152 * vg + 0.0722 * vb;
                        boostedCnt++;
                    }
                }
            }
            double boostedWeekLum = boostedCnt > 0 ? (boostedSum / boostedCnt) : weekLum;
            double t = boostedWeekLum >= 178.0 ? 0.0
                    : Math.max(0.25, Math.min(0.72, (178.0 - boostedWeekLum) / Math.max(1.0, 255.0 - boostedWeekLum)));
            int topRimEnd = minY + Math.max(2, Math.round(cardH * 0.05f));
            for (int y = minY; y < headerEndY; y++) {
                if (rowMaxX[y] < rowMinX[y]) continue;
                int row = y * w * 4;
                double tLocal = (y < topRimEnd) ? (t * 0.70) : t;
                for (int x = rowMinX[y]; x <= rowMaxX[y]; x++) {
                    int o = row + x * 4;
                    if ((px[o + 3] & 0xFF) < 16) continue;
                    int r = px[o] & 0xFF, g = px[o + 1] & 0xFF, b = px[o + 2] & 0xFF;
                    int maxC = Math.max(r, Math.max(g, b));
                    double scale = maxC > 0 ? Math.min(255.0 / maxC, 1.38) : 1.0;
                    double vr = Math.min(255.0, r * scale);
                    double vg = Math.min(255.0, g * scale);
                    double vb = Math.min(255.0, b * scale);
                    out[o] = (byte) Math.min(255, Math.max(0, Math.round(vr * (1.0 - tLocal) + 255.0 * tLocal)));
                    out[o + 1] = (byte) Math.min(255, Math.max(0, Math.round(vg * (1.0 - tLocal) + 255.0 * tLocal)));
                    out[o + 2] = (byte) Math.min(255, Math.max(0, Math.round(vb * (1.0 - tLocal) + 255.0 * tLocal)));
                }
            }
            return encodeRgbaPixels(w, h, out);
        }

        int border = Math.max(2, Math.round(w * 0.055f));
        int stripEnd = (int) Math.round(h * 0.10);
        for (int y = 0; y < h; y++) {
            if (rowMaxX[y] < rowMinX[y]) continue;
            int row = y * w * 4;
            for (int x = 0; x < w; x++) {
                int o = row + x * 4;
                int a = px[o + 3] & 0xFF;
                if (a < 16) continue;
                if (x - rowMinX[y] < border || rowMaxX[y] - x < border
                        || y - colMinY[x] < border || colMaxY[x] - y < border) {
                    continue;
                }
                int r = px[o] & 0xFF, g = px[o + 1] & 0xFF, b = px[o + 2] & 0xFF;
                double t;
                int tr, tg, tb;
                if (!darkMode) {
                    t = 0.88;
                    tr = 246;
                    tg = 246;
                    tb = 248;
                } else {
                    int sat = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
                    t = (y < stripEnd && sat >= 45) ? 0.45 : 0.88;
                    tr = 30;
                    tg = 32;
                    tb = 38;
                }
                out[o] = (byte) Math.min(255, Math.max(0, Math.round(r * (1.0 - t) + tr * t)));
                out[o + 1] = (byte) Math.min(255, Math.max(0, Math.round(g * (1.0 - t) + tg * t)));
                out[o + 2] = (byte) Math.min(255, Math.max(0, Math.round(b * (1.0 - t) + tb * t)));
            }
        }
        return encodeRgbaPixels(w, h, out);
    }

    /**
     * Add an invisible feathered radial scrim at the top-left of bright Vivo weather sprites
     * so white temperature text stays legible without any box/capsule or altering the icon center.
     */
    static byte[] adaptVivoWeatherTopLeftScrim(byte[] pngBytes) {
        RgbaImage img = decodeRgbaPng(pngBytes);
        if (img == null || img.w < 32 || img.h < 32) return pngBytes;
        int w = img.w, h = img.h;
        byte[] px = img.pixels;
        int x0 = (int) Math.floor(w * 0.10), x1 = (int) Math.floor(w * 0.52);
        int y0 = (int) Math.floor(h * 0.10), y1 = (int) Math.floor(h * 0.38);
        double lumSum = 0.0;
        int cnt = 0;
        for (int y = y0; y < y1; y++) {
            int row = y * w * 4;
            for (int x = x0; x < x1; x++) {
                int o = row + x * 4;
                if ((px[o + 3] & 0xFF) >= 200) {
                    lumSum += rgbLum(px[o] & 0xFF, px[o + 1] & 0xFF, px[o + 2] & 0xFF);
                    cnt++;
                }
            }
        }
        if (cnt == 0 || (lumSum / cnt) <= 155.0) return pngBytes;
        double cx = w * 0.14, cy = h * 0.14, rad = w * 0.48;
        byte[] out = px.clone();
        for (int y = 0; y < h; y++) {
            int row = y * w * 4;
            double dy = y - cy;
            if (Math.abs(dy) >= rad) continue;
            for (int x = 0; x < w; x++) {
                int o = row + x * 4;
                if ((px[o + 3] & 0xFF) < 16) continue;
                double d = Math.hypot(x - cx, dy) / rad;
                if (d >= 1.0) continue;
                double falloff = 0.5 * (1.0 + Math.cos(Math.PI * d));
                double a = 0.34 * falloff * falloff;
                int r = px[o] & 0xFF, g = px[o + 1] & 0xFF, b = px[o + 2] & 0xFF;
                out[o] = (byte) Math.min(255, Math.max(0, Math.round(r * (1.0 - a) + 18.0 * a)));
                out[o + 1] = (byte) Math.min(255, Math.max(0, Math.round(g * (1.0 - a) + 34.0 * a)));
                out[o + 2] = (byte) Math.min(255, Math.max(0, Math.round(b * (1.0 - a) + 62.0 * a)));
            }
        }
        return encodeRgbaPixels(w, h, out);
    }

    /**
     * Stretch card-style OriginOS 7 calendar_bg_1x1_*.png to full bleed with opaque corner extension
     * so BBKLauncher2 g.m() never fills transparent outer padding with a white system plate.
     */
    static byte[] fillOs7CalendarFullBleed(byte[] pngBytes) {
        RgbaImage img = decodeRgbaPng(pngBytes);
        if (img == null || img.w < 32 || img.h < 32) return pngBytes;
        int w = img.w, h = img.h;
        byte[] px = img.pixels;
        int minX = w, minY = h, maxX = -1, maxY = -1;
        for (int y = 0; y < h; y++) {
            int row = y * w * 4;
            for (int x = 0; x < w; x++) {
                if ((px[row + x * 4 + 3] & 0xFF) >= 16) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < minX || maxY < minY) return pngBytes;
        if (minX == 0 && minY == 0 && maxX == w - 1 && maxY == h - 1
                && (px[3] & 0xFF) >= 250
                && (px[(w - 1) * 4 + 3] & 0xFF) >= 250
                && (px[(h - 1) * w * 4 + 3] & 0xFF) >= 250
                && (px[((h - 1) * w + w - 1) * 4 + 3] & 0xFF) >= 250) {
            return pngBytes;
        }
        int cropW = maxX - minX + 1;
        int cropH = maxY - minY + 1;
        long opaqueCnt = 0;
        for (int y = minY; y <= maxY; y++) {
            int row = y * w * 4;
            for (int x = minX; x <= maxX; x++) {
                if ((px[row + x * 4 + 3] & 0xFF) >= 180) opaqueCnt++;
            }
        }
        if (opaqueCnt < (long) cropW * cropH * 0.72) return pngBytes;

        byte[] out = new byte[w * h * 4];
        int[] rowFirst = new int[h];
        int[] rowLast = new int[h];
        java.util.Arrays.fill(rowFirst, -1);
        java.util.Arrays.fill(rowLast, -1);
        double denomY = Math.max(1, h - 1);
        double denomX = Math.max(1, w - 1);
        for (int y = 0; y < h; y++) {
            double sy = minY + (y * (cropH - 1)) / denomY;
            int y0 = Math.min(maxY, (int) Math.floor(sy));
            int y1 = Math.min(maxY, y0 + 1);
            double fy = sy - y0;
            int outRow = y * w * 4;
            for (int x = 0; x < w; x++) {
                double sx = minX + (x * (cropW - 1)) / denomX;
                int x0 = Math.min(maxX, (int) Math.floor(sx));
                int x1 = Math.min(maxX, x0 + 1);
                double fx = sx - x0;
                double w00 = (1.0 - fx) * (1.0 - fy);
                double w10 = fx * (1.0 - fy);
                double w01 = (1.0 - fx) * fy;
                double w11 = fx * fy;
                int i00 = (y0 * w + x0) * 4;
                int i10 = (y0 * w + x1) * 4;
                int i01 = (y1 * w + x0) * 4;
                int i11 = (y1 * w + x1) * 4;
                double a00 = px[i00 + 3] & 0xFF, a10 = px[i10 + 3] & 0xFF;
                double a01 = px[i01 + 3] & 0xFF, a11 = px[i11 + 3] & 0xFF;
                double aOut = w00 * a00 + w10 * a10 + w01 * a01 + w11 * a11;
                double aw00 = w00 * a00, aw10 = w10 * a10, aw01 = w01 * a01, aw11 = w11 * a11;
                double awSum = aw00 + aw10 + aw01 + aw11;
                int o = outRow + x * 4;
                if (awSum > 0.0) {
                    double r = (aw00 * (px[i00] & 0xFF) + aw10 * (px[i10] & 0xFF) + aw01 * (px[i01] & 0xFF) + aw11 * (px[i11] & 0xFF)) / awSum;
                    double g = (aw00 * (px[i00 + 1] & 0xFF) + aw10 * (px[i10 + 1] & 0xFF) + aw01 * (px[i01 + 1] & 0xFF) + aw11 * (px[i11 + 1] & 0xFF)) / awSum;
                    double b = (aw00 * (px[i00 + 2] & 0xFF) + aw10 * (px[i10 + 2] & 0xFF) + aw01 * (px[i01 + 2] & 0xFF) + aw11 * (px[i11 + 2] & 0xFF)) / awSum;
                    out[o] = (byte) Math.min(255, Math.max(0, Math.round(r)));
                    out[o + 1] = (byte) Math.min(255, Math.max(0, Math.round(g)));
                    out[o + 2] = (byte) Math.min(255, Math.max(0, Math.round(b)));
                }
                int ai = (int) Math.min(255, Math.max(0, Math.round(aOut)));
                out[o + 3] = (byte) ai;
                if (ai >= 250) {
                    if (rowFirst[y] < 0) rowFirst[y] = x;
                    rowLast[y] = x;
                }
            }
        }
        // Extend row-edge opaque RGB into corners and fill any fully non-opaque edge rows.
        for (int y = 0; y < h; y++) {
            if (rowFirst[y] < 0) continue;
            int outRow = y * w * 4;
            int first = rowFirst[y], last = rowLast[y];
            int fo = outRow + first * 4, lo = outRow + last * 4;
            for (int x = 0; x < first; x++) {
                int o = outRow + x * 4;
                out[o] = out[fo]; out[o + 1] = out[fo + 1]; out[o + 2] = out[fo + 2]; out[o + 3] = (byte) 255;
            }
            for (int x = last + 1; x < w; x++) {
                int o = outRow + x * 4;
                out[o] = out[lo]; out[o + 1] = out[lo + 1]; out[o + 2] = out[lo + 2]; out[o + 3] = (byte) 255;
            }
            for (int x = first; x <= last; x++) {
                int o = outRow + x * 4;
                if ((out[o + 3] & 0xFF) < 250) {
                    int ref = (x - first <= last - x) ? fo : lo;
                    out[o] = out[ref]; out[o + 1] = out[ref + 1]; out[o + 2] = out[ref + 2]; out[o + 3] = (byte) 255;
                }
            }
        }
        for (int y = 0; y < h; y++) {
            if (rowFirst[y] >= 0) continue;
            int srcY = -1;
            int bestDist = h;
            for (int cy = 0; cy < h; cy++) {
                if (rowFirst[cy] >= 0) {
                    int d = Math.abs(cy - y);
                    if (d < bestDist) { bestDist = d; srcY = cy; }
                }
            }
            if (srcY >= 0) {
                System.arraycopy(out, srcY * w * 4, out, y * w * 4, w * 4);
            }
        }
        return encodeRgbaPixels(w, h, out);
    }

    private static void appendVivoCalendarBgFiles(List<Map.Entry<String, byte[]>> out, String calDir,
                                                  int size, int dynInset, ThemeArchive.Renderer renderer,
                                                  BooleanSupplier cancelled) throws IOException {
        checkCancel(cancelled);
        byte[] light = render(renderer, CALENDAR_BG, size, dynInset);
        byte[] dark = renderer.hasDynamicAsset(CALENDAR_BG_DARK)
                ? render(renderer, CALENDAR_BG_DARK, size, dynInset) : light;
        byte[] os7Light0;
        byte[] os7Light1;
        if (renderer.hasDynamicAsset(CALENDAR_BG_VIVO)) {
            os7Light0 = render(renderer, CALENDAR_BG_VIVO, size, dynInset);
            os7Light1 = renderer.hasDynamicAsset(CALENDAR_BG_VIVO_AGENDA)
                    ? render(renderer, CALENDAR_BG_VIVO_AGENDA, size, dynInset) : os7Light0;
        } else {
            os7Light0 = adaptOs7CalendarBgPng(light, false);
            os7Light1 = os7Light0;
        }
        byte[] os7Dark0;
        byte[] os7Dark1;
        if (renderer.hasDynamicAsset(CALENDAR_BG_VIVO_DARK)) {
            os7Dark0 = render(renderer, CALENDAR_BG_VIVO_DARK, size, dynInset);
            os7Dark1 = renderer.hasDynamicAsset(CALENDAR_BG_VIVO_DARK_AGENDA)
                    ? render(renderer, CALENDAR_BG_VIVO_DARK_AGENDA, size, dynInset) : os7Dark0;
        } else {
            os7Dark0 = adaptOs7CalendarBgPng(dark, true);
            os7Dark1 = os7Dark0;
        }
        os7Light0 = fillOs7CalendarFullBleed(os7Light0);
        os7Light1 = os7Light1 == os7Light0 ? os7Light0 : fillOs7CalendarFullBleed(os7Light1);
        os7Dark0 = fillOs7CalendarFullBleed(os7Dark0);
        os7Dark1 = os7Dark1 == os7Dark0 ? os7Dark0 : fillOs7CalendarFullBleed(os7Dark1);
        // Include OS4 legacy (calendar_bg, calendar_bg_update, calendar_bg_0/1) and OS7 (calendar_bg_1x1_0/1 + dark/).
        out.add(new AbstractMap.SimpleImmutableEntry<>(calDir + "calendar_bg.png", light));
        out.add(new AbstractMap.SimpleImmutableEntry<>(calDir + "calendar_bg_update.png", light));
        out.add(new AbstractMap.SimpleImmutableEntry<>(calDir + "calendar_bg_0.png", light));
        out.add(new AbstractMap.SimpleImmutableEntry<>(calDir + "calendar_bg_1.png", light));
        out.add(new AbstractMap.SimpleImmutableEntry<>(calDir + "calendar_bg_1x1_0.png", os7Light0));
        out.add(new AbstractMap.SimpleImmutableEntry<>(calDir + "calendar_bg_1x1_1.png", os7Light1));
        out.add(new AbstractMap.SimpleImmutableEntry<>(calDir + "dark/calendar_bg_1x1_0.png", os7Dark0));
        out.add(new AbstractMap.SimpleImmutableEntry<>(calDir + "dark/calendar_bg_1x1_1.png", os7Dark1));
    }

    private static int writeVivoDynamicToPrefix(ThemeZip outer, String basePrefix, int size,
                                                ThemeArchive.Renderer renderer,
                                                BooleanSupplier cancelled,
                                                boolean vivoLegacy1x1ClockHands) throws IOException {
        // Match normalized static icon fill inside OriginOS dynamic cells (320->4px, 240->3px, 192->2px).
        int dynInset = size >= 300 ? 4 : (size >= 240 ? 3 : 2);
        // BBKLauncher2 n0/c.java (OS4) & n1/c.java (OS7) scale clock manifest offsets by screen-resolution
        // factor (1.0 at 1080p, 1.1667 at 1260p, 1.3333 at 1440p), not icon canvas size; keep -120 for 240/320.
        int clockOffset = size >= 300 ? -(size * 3 / 8) : -(size / 2);
        ThemeArchive.DynamicMeta meta = parseMeta(renderer.readDynamicMeta());
        int groups = 0;

        // 1. Live calendar: styled dynamic sprites or 31-day sprites take precedence for OS4 (<dateimage>true</dateimage>),
        //    AND whenever CALENDAR_BG exists we always also emit blank OS7 calendar_bg_* + dark/ layers (OS7 ignores dateimage).
        String calDir = basePrefix + "com.bbk.calendar/";
        boolean vivoCalDone = false;
        if (renderer.allowDynamicSlot("calendar") && useStyledCalendar(renderer, meta)) {
            List<Map.Entry<String, byte[]>> calFiles = renderStyledCalendarFiles(
                    calDir, ".png", size, dynInset, renderer, cancelled);
            if (calFiles != null) {
                if (renderer.hasDynamicAsset(CALENDAR_BG)) {
                    appendVivoCalendarBgFiles(calFiles, calDir, size, dynInset, renderer, cancelled);
                }
                String manifest = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                        + "<ICON Version=\"3\">\n"
                        + "  <calendar>false</calendar>\n"
                        + "  <vivodefault>false</vivodefault>\n"
                        + "  <dateimage>true</dateimage>\n"
                        + "  <calendartweek>false</calendartweek>\n"
                        + "  <weektextsize>0</weektextsize>\n"
                        + "  <weektopoffset>-300</weektopoffset>\n"
                        + "  <calendardate>true</calendardate>\n"
                        + "</ICON>\n";
                calFiles.add(new AbstractMap.SimpleImmutableEntry<>(
                        calDir + "manifest.xml", manifest.getBytes(StandardCharsets.UTF_8)));
                if (putAllOrStop(outer, calFiles, cancelled)) {
                    groups++;
                    vivoCalDone = true;
                }
            }
        }
        if (renderer.allowDynamicSlot("calendar") && !vivoCalDone && hasFullCalendarSprites(renderer)) {
            List<Map.Entry<String, byte[]>> calFiles = new ArrayList<>();
            for (int day = 1; day <= 31; day++) {
                checkCancel(cancelled);
                calFiles.add(new AbstractMap.SimpleImmutableEntry<>(
                        calDir + day + ".png",
                        render(renderer, calendarSpriteKey(day), size, dynInset)));
            }
            if (renderer.hasDynamicAsset(CALENDAR_BG)) {
                appendVivoCalendarBgFiles(calFiles, calDir, size, dynInset, renderer, cancelled);
            }
            String manifest = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                    + "<ICON Version=\"3\">\n"
                    + "  <calendar>false</calendar>\n"
                    + "  <vivodefault>false</vivodefault>\n"
                    + "  <dateimage>true</dateimage>\n"
                    + "  <calendartweek>false</calendartweek>\n"
                    + "  <weektextsize>0</weektextsize>\n"
                    + "  <weektopoffset>-300</weektopoffset>\n"
                    + "  <calendardate>true</calendardate>\n"
                    + "</ICON>\n";
            calFiles.add(new AbstractMap.SimpleImmutableEntry<>(
                    calDir + "manifest.xml", manifest.getBytes(StandardCharsets.UTF_8)));
            if (putAllOrStop(outer, calFiles, cancelled)) groups++;
        } else if (renderer.allowDynamicSlot("calendar") && !vivoCalDone && renderer.hasDynamicAsset(CALENDAR_BG)) {
            int weekRgb = hexToRgbInt(meta.calendarWeekdayColor);
            int dateRgb = hexToRgbInt(meta.calendarDateColor);
            String manifest = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                    + "<ICON Version=\"3\">\n"
                    + "  <calendar>false</calendar>\n"
                    + "  <vivodefault>false</vivodefault>\n"
                    + "  <dateimage>false</dateimage>\n"
                    + "  <calendartweek>true</calendartweek>\n"
                    + "  <weektextcolor>" + weekRgb + "</weektextcolor>\n"
                    + "  <calendardate>true</calendardate>\n"
                    + "  <datetextcolor>" + dateRgb + "</datetextcolor>\n"
                    + "</ICON>\n";
            List<Map.Entry<String, byte[]>> calFiles = new ArrayList<>();
            appendVivoCalendarBgFiles(calFiles, calDir, size, dynInset, renderer, cancelled);
            calFiles.add(new AbstractMap.SimpleImmutableEntry<>(calDir + "manifest.xml", manifest.getBytes(StandardCharsets.UTF_8)));
            if (putAllOrStop(outer, calFiles, cancelled)) groups++;
        }

        // 2. Live clock: both OS4 & OS7 disable all clock paths when <enableClock> is false.
        //    - OS7 framed styles (1,2,5,6,7 incl. Fold 6 default style/1) & morph load *_2x2*.png (+ dark/) at +180/0/0.
        //    - 1x1 clock_{hour,minute,dial_center}.png conflict: OS4 non-explore uses +180/+180/+180 while OS7 open styles (3,4,8)
        //      use +180/0/0 — controlled by vivoLegacy1x1ClockHands.
        //    - OS7 q3/a.java:863 requires all 4 bitmaps incl. clock_dial_center*; emit transparent stub when !hasSecond.
        if (renderer.allowDynamicSlot("clock") && hasClockAssets(renderer)) {
            String clkDir = basePrefix + "com.android.BBKClock/";
            boolean hasSecond = renderer.hasDynamicAsset(CLOCK_SECOND);
            int hand1x1Angle = vivoLegacy1x1ClockHands ? 180 : 0;
            List<Map.Entry<String, byte[]>> clkFiles = new ArrayList<>();
            checkCancel(cancelled);
            byte[] dialPng = render(renderer, CLOCK_DIAL, size, dynInset, 0);
            if (renderer.hasDynamicAsset(CLOCK_BG)) {
                checkCancel(cancelled);
                dialPng = alphaCompositePngs(render(renderer, CLOCK_BG, size, dynInset, 0), dialPng);
            }
            checkCancel(cancelled);
            byte[] hour180 = render(renderer, CLOCK_HOUR, size, dynInset, 180);
            checkCancel(cancelled);
            byte[] min1x1 = render(renderer, CLOCK_MINUTE, size, dynInset, hand1x1Angle);
            byte[] min0 = (hand1x1Angle == 0) ? min1x1 : render(renderer, CLOCK_MINUTE, size, dynInset, 0);
            byte[] center1x1;
            byte[] center0;
            if (hasSecond) {
                checkCancel(cancelled);
                center1x1 = render(renderer, CLOCK_SECOND, size, dynInset, hand1x1Angle);
                center0 = (hand1x1Angle == 0) ? center1x1 : render(renderer, CLOCK_SECOND, size, dynInset, 0);
            } else {
                byte[] stub = ThemeFullPack.encodeTransparentPng(size, size);
                center1x1 = stub;
                center0 = stub;
            }
            // OS4 legacy + OS7 open styles (3,4,8) 1x1
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "clock_dial.png", dialPng));
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "clock_dial_update.png", dialPng));
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "clock_dial_0.png", dialPng));
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "clock_dial_1.png", dialPng));
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "clock_hour.png", hour180));
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "clock_minute.png", min1x1));
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "clock_dial_center.png", center1x1));
            // OS7 framed styles (1,2,5,6,7) & morph (+ dark/) — always +180/0/0
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "clock_dial_2x2_0.png", dialPng));
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "clock_dial_2x2_1.png", dialPng));
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "clock_hour_2x2.png", hour180));
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "clock_minute_2x2.png", min0));
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "clock_dial_center_2x2.png", center0));
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "dark/clock_dial_2x2_0.png", dialPng));
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "dark/clock_dial_2x2_1.png", dialPng));
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "dark/clock_hour_2x2.png", hour180));
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "dark/clock_minute_2x2.png", min0));
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(clkDir + "dark/clock_dial_center_2x2.png", center0));
            // OS4–6 (SDK<=36) loads custom clock hands from /data/bbkcore/theme/ and ticks;
            // OS7+ (SDK>=37) hardcodes /system/etc/theme/style/1/ and freezes hands on third-party themes,
            // so emit enableClock=false to avoid overlaying misaligned static stock hands on our clock icon.
            String manifest = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                    + "<ICON Version=\"3\">\n"
                    + "  <enableClock>" + (vivoLegacy1x1ClockHands ? "true" : "false") + "</enableClock>\n"
                    + "  <enableSecond>" + (hasSecond ? "true" : "false") + "</enableSecond>\n"
                    + "  <hourleftoffset>" + clockOffset + "</hourleftoffset>\n"
                    + "  <hourtopoffset>" + clockOffset + "</hourtopoffset>\n"
                    + "  <minleftoffset>" + clockOffset + "</minleftoffset>\n"
                    + "  <mintopoffset>" + clockOffset + "</mintopoffset>\n"
                    + "  <centerleftoffset>" + clockOffset + "</centerleftoffset>\n"
                    + "  <centertopoffset>" + clockOffset + "</centertopoffset>\n"
                    + "</ICON>\n";
            clkFiles.add(new AbstractMap.SimpleImmutableEntry<>(
                    clkDir + "manifest.xml", manifest.getBytes(StandardCharsets.UTF_8)));
            if (putAllOrStop(outer, clkFiles, cancelled)) groups++;
        }

        // 3. Live weather: Vivo OriginOS v3 spec aligned with BBKLauncher2 j0(3) defaults (white #FFFFFF, offset 0, size 48/44).
        //    Also emit CN OS7 framed-style filenames dynamic_weather_<state>_1x1.png + dark/dynamic_weather_<state>_1x1.png.
        if (renderer.allowDynamicSlot("weather") && renderer.hasDynamicAsset(WEATHER_KEYS[0])) {
            String wDir = basePrefix + "com.vivo.weather/";
            List<Map.Entry<String, byte[]>> wFiles = new ArrayList<>();
            for (String[] pair : VIVO_WEATHER_MAP) {
                if (!renderer.hasDynamicAsset(pair[0])) continue;
                checkCancel(cancelled);
                ByteArrayOutputStream spriteBuf = new ByteArrayOutputStream(16384);
                byte[] spriteBytes = (renderer.renderVivoWeatherSprite(pair[0], size, dynInset, spriteBuf) && spriteBuf.size() > 0)
                        ? spriteBuf.toByteArray()
                        : render(renderer, pair[0], size, dynInset, 0);
                spriteBytes = adaptVivoWeatherTopLeftScrim(spriteBytes);
                String name1x1 = pair[1].replace(".png", "_1x1.png");
                wFiles.add(new AbstractMap.SimpleImmutableEntry<>(wDir + pair[1], spriteBytes));
                wFiles.add(new AbstractMap.SimpleImmutableEntry<>(wDir + name1x1, spriteBytes));
                wFiles.add(new AbstractMap.SimpleImmutableEntry<>(wDir + "dark/" + name1x1, spriteBytes));
            }
            checkCancel(cancelled);
            String bgKey = renderer.hasDynamicAsset(WEATHER_BG) ? WEATHER_BG : WEATHER_KEYS[0];
            byte[] vivoWeatherBg = meta.weatherBgTransparent
                    ? ThemeFullPack.encodeTransparentPng(size, size)
                    : render(renderer, bgKey, size, dynInset, 0);
            wFiles.add(new AbstractMap.SimpleImmutableEntry<>(
                    wDir + "dynamic_weather_bg.png", vivoWeatherBg));
            wFiles.add(new AbstractMap.SimpleImmutableEntry<>(
                    wDir + "dynamic_weather_degree.png", VIVO_WEATHER_DEGREE_PNG));
            wFiles.add(new AbstractMap.SimpleImmutableEntry<>(
                    wDir + "dynamic_weather_minus.png", VIVO_WEATHER_MINUS_PNG));
            // BBKLauncher2 17.0.0.474 n1/d.java:685 hardcodes /system/etc/theme/style/1/ via g.j0(),
            // so OriginOS 7+ must emit weatherEnabled=false to fall back to the theme's static weather icon;
            // OriginOS 4–6 still supports custom dynamic weather sprites.
            String manifest = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                    + "<ICON Version=\"3\">\n"
                    + "  <weatherEnabled>" + (vivoLegacy1x1ClockHands ? "true" : "false") + "</weatherEnabled>\n"
                    + "  <version>3</version>\n"
                    + "  <degreetextsize>64</degreetextsize>\n"
                    + "  <degreetextcolor>16777215</degreetextcolor>\n"
                    + "  <degreetextcolorcloudy>16777215</degreetextcolorcloudy>\n"
                    + "  <degreetextcolorfog>16777215</degreetextcolorfog>\n"
                    + "  <degreetextcolorhaze>16777215</degreetextcolorhaze>\n"
                    + "  <degreetextcolorovercast>16777215</degreetextcolorovercast>\n"
                    + "  <degreetextcolorrain>16777215</degreetextcolorrain>\n"
                    + "  <degreetextcolorsnow>16777215</degreetextcolorsnow>\n"
                    + "  <degreetextcolorsun>16777215</degreetextcolorsun>\n"
                    + "  <degreetextcolorthunder>16777215</degreetextcolorthunder>\n"
                    + "  <weatherleftoffset>0</weatherleftoffset>\n"
                    + "  <weathertopoffset>0</weathertopoffset>\n"
                    + "  <degreeleftoffset>4</degreeleftoffset>\n"
                    + "  <degreetopoffset>2</degreetopoffset>\n"
                    + "  <temperatureleftoffset>-23</temperatureleftoffset>\n"
                    + "  <temperaturetopoffset>-48</temperaturetopoffset>\n"
                    + "  <tempnumtextsize>54</tempnumtextsize>\n"
                    + "  <tempoctextsize>30</tempoctextsize>\n"
                    + "  <tempnumfontweight>60</tempnumfontweight>\n"
                    + "  <tempocfontweight>280</tempocfontweight>\n"
                    + "  <tempnumandcoffset>2</tempnumandcoffset>\n"
                    + "  <tempctopoffset>0</tempctopoffset>\n"
                    + "  <tempoctopdelta>0</tempoctopdelta>\n"
                    + "  <temperatureleftoffset_46>-21</temperatureleftoffset_46>\n"
                    + "  <temperaturetopoffset_46>-50</temperaturetopoffset_46>\n"
                    + "  <tempnumtextsize_46>55</tempnumtextsize_46>\n"
                    + "  <tempoctextsize_46>33</tempoctextsize_46>\n"
                    + "  <tempctopoffset_46>2</tempctopoffset_46>\n"
                    + "  <tempoctopdelta_46>2</tempoctopdelta_46>\n"
                    + "  <tempnumandcoffset_46>2</tempnumandcoffset_46>\n"
                    + "  <background>dynamic_weather_bg.png</background>\n"
                    + "</ICON>\n";
            wFiles.add(new AbstractMap.SimpleImmutableEntry<>(
                    wDir + "manifest.xml", manifest.getBytes(StandardCharsets.UTF_8)));
            if (putAllOrStop(outer, wFiles, cancelled)) groups++;
        }

        return groups;
    }
}
