package iconkit;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.CheckedOutputStream;

/** Lightweight complete vendor theme shells containing static icons for reliable local import and mix-match. */
public final class ThemeArchive {
    public static final String DEFAULT_COLOR_EDITOR_VERSION = ThemeVendorRules.DEFAULT_COLOR_EDITOR_VERSION;
    private static final Pattern VALID_NAME = Pattern.compile("[a-zA-Z0-9_$]+(\\.[a-zA-Z0-9_$]+)*");
    private static final Pattern EDITOR_VERSION = Pattern.compile("[0-9]{4,6}");
    private static final String ENGINE_VERSION = ThemeVendorRules.ENGINE_VERSION;
    private static final byte[] EMPTY_ZIP = new byte[]{
            0x50, 0x4B, 0x05, 0x06,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00
    };
    private static final String HUAWEI_UNLOCK =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
            + "<HWTheme>\n"
            + "  <item style=\"magazine\"/>\n"
            + "  <item wallpaper=\"unlock_wallpaper_0.jpg\"/>\n"
            + "</HWTheme>\n";
    private static final String HONOR_UNLOCK =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
            + "<HnTheme>\n"
            + "  <item style=\"magazine\"/>\n"
            + "  <item wallpaper=\"unlock_wallpaper_0.jpg\"/>\n"
            + "</HnTheme>\n";
    private static final String VIVO_ICONSIZE =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<ICONSIZE>\n"
            + "  <width>63</width>\n"
            + "  <height>63</height>\n"
            + "  <leftoffset>0</leftoffset>\n"
            + "  <topoffset>0</topoffset>\n"
            + "  <foldericonwidth>46</foldericonwidth>\n"
            + "  <foldericonheight>46</foldericonheight>\n"
            + "  <folderpreviewcolumn>3</folderpreviewcolumn>\n"
            + "  <folderpreviewrow>3</folderpreviewrow>\n"
            + "  <folderpreviewpadding>0</folderpreviewpadding>\n"
            + "  <version>1</version>\n"
            + "  <supporticonraduischange>1</supporticonraduischange>\n"
            + "  <iconsneedredraw>0</iconsneedredraw>\n"
            + "  <variableiconradiusthemenum>1</variableiconradiusthemenum>\n"
            + "  <defaultvariableiconradius>48</defaultvariableiconradius>\n"
            + "  <variableiconminradius>12</variableiconminradius>\n"
            + "  <variableiconmaxradius>99</variableiconmaxradius>\n"
            + "  <roundiconradius>99</roundiconradius>\n"
            + "  <folder_color>#80f7f7f7</folder_color>\n"
            + "  <originostheme>1</originostheme>\n"
            + "</ICONSIZE>\n";
    private static final String VIVO_ICONSIZE_XXXHDPI =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<ICONSIZE>\n"
            + "  <width>52</width>\n"
            + "  <height>52</height>\n"
            + "  <leftoffset>0</leftoffset>\n"
            + "  <topoffset>0</topoffset>\n"
            + "  <foldericonwidth>42</foldericonwidth>\n"
            + "  <foldericonheight>42</foldericonheight>\n"
            + "  <folderpreviewcolumn>3</folderpreviewcolumn>\n"
            + "  <folderpreviewrow>3</folderpreviewrow>\n"
            + "  <folderpreviewpadding>0</folderpreviewpadding>\n"
            + "  <version>1</version>\n"
            + "  <supporticonraduischange>1</supporticonraduischange>\n"
            + "  <iconsneedredraw>0</iconsneedredraw>\n"
            + "  <variableiconradiusthemenum>1</variableiconradiusthemenum>\n"
            + "  <defaultvariableiconradius>66</defaultvariableiconradius>\n"
            + "  <variableiconminradius>12</variableiconminradius>\n"
            + "  <variableiconmaxradius>132</variableiconmaxradius>\n"
            + "  <roundiconradius>132</roundiconradius>\n"
            + "  <shape>0</shape>\n"
            + "  <folder_color>#80f7f7f7</folder_color>\n"
            + "  <originostheme>1</originostheme>\n"
            + "</ICONSIZE>\n";

    private static final long MIB = 1024L * 1024L;

    public enum Format {
        ITZ("itz", "icons/"),
        ITZ_COMPAT("itz", "icons/"),
        MTZ("mtz", "res/drawable-xxhdpi/"),
        HWT("hwt", ""),
        HNT("hnt", ""),
        COLOR("theme", "res/drawable-xxhdpi/"),
        ZIP("zip", ""),
        MAGISK("zip", "res/drawable-xxhdpi/"),
        MAGISK_VIVO("zip", "res/drawable-xxhdpi/");

        public final String suffix;
        final String prefix;

        Format(String suffix, String prefix) {
            this.suffix = suffix;
            this.prefix = prefix;
        }

        public boolean vivo() { return this == ITZ || this == ITZ_COMPAT; }
        public boolean magisk() { return this == MAGISK || this == MAGISK_VIVO; }
        public int canvas() { return ThemeVendorRules.canvas(this); }
        public int inset() { return ThemeVendorRules.inset(this); }
        public boolean supportsActivityNames() { return this == HWT || this == HNT || vivo() || this == MTZ || magisk(); }
        boolean nested() { return !vivo() && this != ZIP; }

        public long maxBytes() {
            return ThemeVendorRules.maxBytes(this);
        }

        public int maxIcons() {
            return ThemeVendorRules.maxIcons(this);
        }
    }

    public interface Renderer {
        void icon(String key, OutputStream out) throws IOException;
        void preview(int offset, int cols, int rows, int w, int h, boolean png, OutputStream out) throws IOException;
        default void wallpaper(int w, int h, boolean lock, boolean png, OutputStream out) throws IOException {
            preview(lock ? 1 : 0, 3, 6, w, h, png, out);
        }
        default void prepareBatch(List<String> keys) throws IOException {}
        default boolean allowDynamicSlot(String slot) { return true; }
        default boolean hasDynamicAsset(String relPath) { return false; }
        default byte[] readDynamicMeta() throws IOException { return null; }
        default boolean hasDynamicFont() { return hasDynamicAsset("dynamic/digits.ttf"); }
        default byte[] readDynamicFont() throws IOException { return null; }
        default boolean renderStyledCalendarDay(int day, int targetSize, int targetInset, OutputStream out) throws IOException {
            return false;
        }
        default boolean renderVivoWeatherSprite(String relPath, int targetSize, int targetInset, OutputStream out) throws IOException {
            return false;
        }
        default byte[] renderUnadaptedMaskAsset(String slot, int size) throws IOException {
            return null;
        }
        default void dynamicAsset(String relPath, int size, int inset, OutputStream out) throws IOException {
            throw new IOException("不支持动态图标资源：" + relPath);
        }
        default void dynamicAsset(String relPath, int size, int inset, int rotateDegrees, OutputStream out) throws IOException {
            dynamicAsset(relPath, size, inset, out);
        }
        default boolean hasFullThemeAsset(String relPath) { return false; }
        default byte[] readFullThemeMeta() throws IOException { return null; }
        default byte[] readFullThemeAssetBytes(String relPath) throws IOException { return null; }
        default void themeImage(String relPath, int w, int h, boolean png, OutputStream out) throws IOException {
            throw new IOException("不支持完整主题素材：" + relPath);
        }
        default byte[] themeImageNinePatch(String relPath, int w, int h) throws IOException {
            return null;
        }
        default byte[] themeImageCompiledNinePatch(String relPath, int w, int h) throws IOException {
            return null;
        }
        default void renderFullPreview(String kind, int w, int h, boolean png, OutputStream out) throws IOException {
            if ("lock".equals(kind)) {
                wallpaper(w, h, true, png, out);
            } else {
                int cols = "land".equals(kind) ? 6 : 4;
                int rows = "land".equals(kind) ? 4 : 6;
                int offset = "icons2".equals(kind) ? 32 : 0;
                preview(offset, cols, rows, w, h, png, out);
            }
        }
    }

    public static final class FullThemeMeta {
        public final String style, displayName;
        public final String accent, accentSecondary, accentPressed, accentDark, accentPressedDark;
        public final String surfaceLight, surfaceDark, surfaceCardLight, surfaceCardDark;
        public final String textPrimaryLight, textPrimaryDark, textSecondaryLight, textSecondaryDark;
        public final String folderBgLight, folderBgDark, folderTextLight, folderTextDark;
        public final String qsActiveBg, qsInactiveBgLight, qsInactiveBgDark, qsIconActive, qsIconInactiveLight, qsIconInactiveDark;
        public final String statusBarTintLight, statusBarTintDark;
        public final String dialerBgLight, dialerBgDark, dialerKeyBgLight, dialerKeyBgDark, dialerCallBtn;
        public final String mmsBubbleOut, mmsBubbleOutText, mmsBubbleInLight, mmsBubbleInDark;
        public final String settingsBgLight, settingsBgDark, settingsCardLight, settingsCardDark;
        public final String clockColor, dateColor, hintColor, pillFill, pillBorder, unlockHint, styleVariant;
        public final int pillRadius, clockSize, dateSize, folderCornerRadius;
        public final float clockYRatio;
        public final boolean antiAlias;
        public final String indicatorActive, indicatorInactive;

        FullThemeMeta(String style, String displayName,
                      String accent, String accentSecondary, String accentPressed,
                      String accentDark, String accentPressedDark,
                      String surfaceLight, String surfaceDark, String surfaceCardLight, String surfaceCardDark,
                      String textPrimaryLight, String textPrimaryDark, String textSecondaryLight, String textSecondaryDark,
                      String folderBgLight, String folderBgDark, String folderTextLight, String folderTextDark,
                      String qsActiveBg, String qsInactiveBgLight, String qsInactiveBgDark,
                      String qsIconActive, String qsIconInactiveLight, String qsIconInactiveDark,
                      String statusBarTintLight, String statusBarTintDark,
                      String dialerBgLight, String dialerBgDark, String dialerKeyBgLight, String dialerKeyBgDark, String dialerCallBtn,
                      String mmsBubbleOut, String mmsBubbleOutText, String mmsBubbleInLight, String mmsBubbleInDark,
                      String settingsBgLight, String settingsBgDark, String settingsCardLight, String settingsCardDark,
                      String clockColor, String dateColor, String hintColor, String pillFill, String pillBorder,
                      int pillRadius, float clockYRatio, int clockSize, int dateSize, boolean antiAlias,
                      String unlockHint, String styleVariant,
                      int folderCornerRadius, String indicatorActive, String indicatorInactive) {
            this.style = style;
            this.displayName = displayName;
            this.accent = accent;
            this.accentSecondary = accentSecondary;
            this.accentPressed = accentPressed;
            this.accentDark = accentDark;
            this.accentPressedDark = accentPressedDark;
            this.surfaceLight = surfaceLight;
            this.surfaceDark = surfaceDark;
            this.surfaceCardLight = surfaceCardLight;
            this.surfaceCardDark = surfaceCardDark;
            this.textPrimaryLight = textPrimaryLight;
            this.textPrimaryDark = textPrimaryDark;
            this.textSecondaryLight = textSecondaryLight;
            this.textSecondaryDark = textSecondaryDark;
            this.folderBgLight = folderBgLight;
            this.folderBgDark = folderBgDark;
            this.folderTextLight = folderTextLight;
            this.folderTextDark = folderTextDark;
            this.qsActiveBg = qsActiveBg;
            this.qsInactiveBgLight = qsInactiveBgLight;
            this.qsInactiveBgDark = qsInactiveBgDark;
            this.qsIconActive = qsIconActive;
            this.qsIconInactiveLight = qsIconInactiveLight;
            this.qsIconInactiveDark = qsIconInactiveDark;
            this.statusBarTintLight = statusBarTintLight;
            this.statusBarTintDark = statusBarTintDark;
            this.dialerBgLight = dialerBgLight;
            this.dialerBgDark = dialerBgDark;
            this.dialerKeyBgLight = dialerKeyBgLight;
            this.dialerKeyBgDark = dialerKeyBgDark;
            this.dialerCallBtn = dialerCallBtn;
            this.mmsBubbleOut = mmsBubbleOut;
            this.mmsBubbleOutText = mmsBubbleOutText;
            this.mmsBubbleInLight = mmsBubbleInLight;
            this.mmsBubbleInDark = mmsBubbleInDark;
            this.settingsBgLight = settingsBgLight;
            this.settingsBgDark = settingsBgDark;
            this.settingsCardLight = settingsCardLight;
            this.settingsCardDark = settingsCardDark;
            this.clockColor = clockColor;
            this.dateColor = dateColor;
            this.hintColor = hintColor;
            this.pillFill = pillFill;
            this.pillBorder = pillBorder;
            this.pillRadius = pillRadius;
            this.clockYRatio = clockYRatio;
            this.clockSize = clockSize;
            this.dateSize = dateSize;
            this.antiAlias = antiAlias;
            this.unlockHint = unlockHint;
            this.styleVariant = styleVariant;
            this.folderCornerRadius = folderCornerRadius;
            this.indicatorActive = indicatorActive;
            this.indicatorInactive = indicatorInactive;
        }

        public static FullThemeMeta parse(byte[] raw) {
            return ThemeFullPack.parseMeta(raw);
        }
    }

    public static final class DynamicMeta {
        public final String calendarDateColor;
        public final String calendarWeekdayColor;
        public final String calendarShadowColor;
        public final String weatherTextColor;
        public final boolean calendarUseBg;
        public final float calendarDateX;
        public final float calendarDateY;
        public final float calendarDateSize;
        public final float calendarDateRotate;
        public final String calendarDateStrokeColor;
        public final float calendarDateStrokeWidth;
        public final String calendarDateShadowColor;
        public final float calendarDateShadowDy;
        public final boolean calendarAntiAlias;
        public final float weatherTextSize;
        public final float weatherPillY;
        public final String weatherPillFill;
        public final String weatherPillBorder;
        public final float weatherPillBorderWidth;
        public final float weatherPillRadius;
        public final boolean weatherBgTransparent;
        public final boolean calendarWeekdayShow;
        public final String calendarWeekdayText;
        public final float calendarWeekdayY;
        public final float calendarWeekdaySize;
        public final boolean calendarWeekdayBold;

        DynamicMeta(String calDate, String calWeek, String calShadow, String weatherText,
                    boolean calendarUseBg, float calendarDateX, float calendarDateY, float calendarDateSize,
                    float calendarDateRotate, String calendarDateStrokeColor, float calendarDateStrokeWidth,
                    String calendarDateShadowColor, float calendarDateShadowDy, boolean calendarAntiAlias,
                    float weatherTextSize, float weatherPillY, String weatherPillFill,
                    String weatherPillBorder, float weatherPillBorderWidth, float weatherPillRadius) {
            this(calDate, calWeek, calShadow, weatherText,
                    calendarUseBg, calendarDateX, calendarDateY, calendarDateSize,
                    calendarDateRotate, calendarDateStrokeColor, calendarDateStrokeWidth,
                    calendarDateShadowColor, calendarDateShadowDy, calendarAntiAlias,
                    weatherTextSize, weatherPillY, weatherPillFill,
                    weatherPillBorder, weatherPillBorderWidth, weatherPillRadius, false);
        }

        DynamicMeta(String calDate, String calWeek, String calShadow, String weatherText,
                    boolean calendarUseBg, float calendarDateX, float calendarDateY, float calendarDateSize,
                    float calendarDateRotate, String calendarDateStrokeColor, float calendarDateStrokeWidth,
                    String calendarDateShadowColor, float calendarDateShadowDy, boolean calendarAntiAlias,
                    float weatherTextSize, float weatherPillY, String weatherPillFill,
                    String weatherPillBorder, float weatherPillBorderWidth, float weatherPillRadius,
                    boolean weatherBgTransparent) {
            this(calDate, calWeek, calShadow, weatherText,
                    calendarUseBg, calendarDateX, calendarDateY, calendarDateSize,
                    calendarDateRotate, calendarDateStrokeColor, calendarDateStrokeWidth,
                    calendarDateShadowColor, calendarDateShadowDy, calendarAntiAlias,
                    weatherTextSize, weatherPillY, weatherPillFill,
                    weatherPillBorder, weatherPillBorderWidth, weatherPillRadius,
                    weatherBgTransparent, false, "", 0.24f, 0.14f, false);
        }

        DynamicMeta(String calDate, String calWeek, String calShadow, String weatherText,
                    boolean calendarUseBg, float calendarDateX, float calendarDateY, float calendarDateSize,
                    float calendarDateRotate, String calendarDateStrokeColor, float calendarDateStrokeWidth,
                    String calendarDateShadowColor, float calendarDateShadowDy, boolean calendarAntiAlias,
                    float weatherTextSize, float weatherPillY, String weatherPillFill,
                    String weatherPillBorder, float weatherPillBorderWidth, float weatherPillRadius,
                    boolean weatherBgTransparent, boolean calendarWeekdayShow, String calendarWeekdayText,
                    float calendarWeekdayY, float calendarWeekdaySize, boolean calendarWeekdayBold) {
            this.calendarDateColor = calDate;
            this.calendarWeekdayColor = calWeek;
            this.calendarShadowColor = calShadow;
            this.weatherTextColor = weatherText;
            this.calendarUseBg = calendarUseBg;
            this.calendarDateX = calendarDateX;
            this.calendarDateY = calendarDateY;
            this.calendarDateSize = calendarDateSize;
            this.calendarDateRotate = calendarDateRotate;
            this.calendarDateStrokeColor = calendarDateStrokeColor;
            this.calendarDateStrokeWidth = calendarDateStrokeWidth;
            this.calendarDateShadowColor = calendarDateShadowColor;
            this.calendarDateShadowDy = calendarDateShadowDy;
            this.calendarAntiAlias = calendarAntiAlias;
            this.weatherTextSize = weatherTextSize;
            this.weatherPillY = weatherPillY;
            this.weatherPillFill = weatherPillFill;
            this.weatherPillBorder = weatherPillBorder;
            this.weatherPillBorderWidth = weatherPillBorderWidth;
            this.weatherPillRadius = weatherPillRadius;
            this.weatherBgTransparent = weatherBgTransparent;
            this.calendarWeekdayShow = calendarWeekdayShow;
            this.calendarWeekdayText = calendarWeekdayText == null ? "" : calendarWeekdayText;
            this.calendarWeekdayY = calendarWeekdayY;
            this.calendarWeekdaySize = calendarWeekdaySize;
            this.calendarWeekdayBold = calendarWeekdayBold;
        }

        public static DynamicMeta parse(byte[] raw) {
            return ThemeDynamicIcons.parseMeta(raw);
        }
    }

    public static final class Result {
        public final int written;
        public final int caseSkipped;
        public final int limitSkipped;
        public final long bytes;
        public final int dynamicWritten;
        public final int fullThemeModules;
        public final int sdkSkipped;

        Result(int written, int caseSkipped, int limitSkipped, long bytes) {
            this(written, caseSkipped, limitSkipped, bytes, 0, 0, 0);
        }

        Result(int written, int caseSkipped, int limitSkipped, long bytes, int dynamicWritten) {
            this(written, caseSkipped, limitSkipped, bytes, dynamicWritten, 0, 0);
        }

        Result(int written, int caseSkipped, int limitSkipped, long bytes, int dynamicWritten, int fullThemeModules) {
            this(written, caseSkipped, limitSkipped, bytes, dynamicWritten, fullThemeModules, 0);
        }

        Result(int written, int caseSkipped, int limitSkipped, long bytes, int dynamicWritten, int fullThemeModules, int sdkSkipped) {
            this.written = written;
            this.caseSkipped = caseSkipped;
            this.limitSkipped = limitSkipped;
            this.bytes = bytes;
            this.dynamicWritten = dynamicWritten;
            this.fullThemeModules = fullThemeModules;
            this.sdkSkipped = sdkSkipped;
        }
    }

    private static String xml(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 && c != '\t' && c != '\n' && c != '\r') continue;
            switch (c) {
                case '&': out.append("&amp;"); break;
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '"': out.append("&quot;"); break;
                case '\'': out.append("&apos;"); break;
                default: out.append(c);
            }
        }
        return out.toString();
    }

    private static String jsonString(String s) {
        StringBuilder out = new StringBuilder(s.length() + 2);
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': out.append("\\\\"); break;
                case '"': out.append("\\\""); break;
                case '\b': out.append("\\b"); break;
                case '\f': out.append("\\f"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
            }
        }
        return out.append('"').toString();
    }

    private static final String MAGISK_UPDATER_SCRIPT = "#MAGISK\n";
    private static final String MAGISK_UPDATE_BINARY =
            "#!/sbin/sh\n"
            + "umask 022\n"
            + "ui_print() { echo \"$1\"; }\n"
            + "require_new_magisk() {\n"
            + "  ui_print \"*******************************\"\n"
            + "  ui_print \" Please install Magisk v20.4+! \"\n"
            + "  ui_print \"*******************************\"\n"
            + "  exit 1\n"
            + "}\n"
            + "OUTFD=$2\n"
            + "ZIPFILE=$3\n"
            + "mount /data 2>/dev/null\n"
            + "[ -f /data/adb/magisk/util_functions.sh ] || require_new_magisk\n"
            + ". /data/adb/magisk/util_functions.sh\n"
            + "[ \"$MAGISK_VER_CODE\" -lt 20400 ] && require_new_magisk\n"
            + "install_module\n"
            + "exit 0\n";
    private static final String MAGISK_CUSTOMIZE =
            "#!/system/bin/sh\n"
            + "SKIPUNZIP=1\n"
            + "\n"
            + "ui_print \"- 正在安装吐司图标模块...\"\n"
            + "\n"
            + "unzip -oj \"$ZIPFILE\" module.prop post-fs-data.sh service.sh uninstall.sh -d \"$MODPATH\" >/dev/null 2>&1 || abort \"! 模块解压失败\"\n"
            + "\n"
            + "clear_caches() {\n"
            + "  rm -rf /data/system/package_cache/* \\\n"
            + "         /data/system/theme_magic/customized_icons/* \\\n"
            + "         /data/system/theme_magic/customized_icons_dark/* \\\n"
            + "         /data/system/customized_icons/* \\\n"
            + "         /data/user/0/com.miui.home/cache/icons/* \\\n"
            + "         /data/user/0/com.miui.home/files/icon_cache/* \\\n"
            + "         /data/user/0/com.android.thememanager/cache/icons/* \\\n"
            + "         /data/user/0/com.xiaomi.market/files/download_icon/* \\\n"
            + "         /data/user/0/com.xiaomi.market/cache/icons/* \\\n"
            + "         /data/user/0/com.xiaomi.market/files/icons/* 2>/dev/null || true\n"
            + "}\n"
            + "\n"
            + "write_empty_zip() {\n"
            + "  printf '\\120\\113\\005\\006\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000\\000' > \"$1\"\n"
            + "}\n"
            + "\n"
            + "map_mod_dir() {\n"
            + "  case \"$1\" in\n"
            + "    /system/*) echo \"$MODPATH$1\" ;;\n"
            + "    /product/*|/vendor/*|/system_ext/*|/odm/*) echo \"$MODPATH/system$1\" ;;\n"
            + "    *) echo \"\" ;;\n"
            + "  esac\n"
            + "}\n"
            + "\n"
            + "MIUI_VER=\"$(getprop ro.miui.ui.version.code 2>/dev/null)\"\n"
            + "MI_OS_VER=\"$(getprop ro.mi.os.version.name 2>/dev/null)\"\n"
            + "MI_OS_CODE=\"$(getprop ro.mi.os.version.code 2>/dev/null)\"\n"
            + "VIVO_VER=\"$(getprop ro.vivo.os.build.display.id 2>/dev/null)\"\n"
            + "VIVO_ROM_VER=\"$(getprop ro.vivo.os.version 2>/dev/null)\"\n"
            + "\n"
            + "if [ -n \"$MIUI_VER\" ] || [ -n \"$MI_OS_VER\" ] || [ -n \"$MI_OS_CODE\" ] || [ -d /mi_ext/product/media/theme/default ] || [ -d /product/media/theme/default ] || [ -d /system/media/theme/default ] || [ -d /vendor/media/theme/default ] || [ -d /system_ext/media/theme/default ] || [ -d /odm/media/theme/default ]; then\n"
            + "  if [ -d /mi_ext/product/media/theme/default ]; then\n"
            + "    REAL_MEDIA=\"$(readlink -f /mi_ext/product/media 2>/dev/null || echo /mi_ext/product/media)\"\n"
            + "  elif [ -d /product/media/theme/default ]; then\n"
            + "    REAL_MEDIA=\"$(readlink -f /product/media 2>/dev/null || echo /product/media)\"\n"
            + "  elif [ -d /system/media/theme/default ]; then\n"
            + "    REAL_MEDIA=\"$(readlink -f /system/media 2>/dev/null || echo /system/media)\"\n"
            + "  elif [ -d /vendor/media/theme/default ]; then\n"
            + "    REAL_MEDIA=\"$(readlink -f /vendor/media 2>/dev/null || echo /vendor/media)\"\n"
            + "  elif [ -d /system_ext/media/theme/default ]; then\n"
            + "    REAL_MEDIA=\"$(readlink -f /system_ext/media 2>/dev/null || echo /system_ext/media)\"\n"
            + "  elif [ -d /odm/media/theme/default ]; then\n"
            + "    REAL_MEDIA=\"$(readlink -f /odm/media 2>/dev/null || echo /odm/media)\"\n"
            + "  elif [ -e /system/media ]; then\n"
            + "    REAL_MEDIA=\"$(readlink -f /system/media 2>/dev/null || echo /system/media)\"\n"
            + "  elif [ -d /product/media ]; then\n"
            + "    REAL_MEDIA=\"$(readlink -f /product/media 2>/dev/null || echo /product/media)\"\n"
            + "  else\n"
            + "    abort \"! 未找到主题目录\"\n"
            + "  fi\n"
            + "  case \"$REAL_MEDIA\" in\n"
            + "    /system/*) MOUNT_MEDIA=\"${REAL_MEDIA#/}\" ;;\n"
            + "    /product/*|/vendor/*|/system_ext/*|/odm/*) MOUNT_MEDIA=\"system$REAL_MEDIA\" ;;\n"
            + "    *) MOUNT_MEDIA=\"\" ;;\n"
            + "  esac\n"
            + "  if [ -n \"$MOUNT_MEDIA\" ]; then\n"
            + "    THEME_BASE=\"$MODPATH/$MOUNT_MEDIA/theme\"\n"
            + "    ui_print \"- 检测到 MIUI / HyperOS（$REAL_MEDIA）\"\n"
            + "  else\n"
            + "    THEME_BASE=\"$MODPATH/payload/miui/theme\"\n"
            + "    printf '%s\\n' \"$REAL_MEDIA/theme\" > \"$MODPATH/.bind_target\"\n"
            + "    ui_print \"- 检测到 MIUI / HyperOS 独立分区（$REAL_MEDIA）\"\n"
            + "  fi\n"
            + "  mkdir -p \"$THEME_BASE/default\" \"$THEME_BASE/miui_mod_icons/dynamic\"\n"
            + "  [ -n \"$MOUNT_MEDIA\" ] && REPLACE=\"/$MOUNT_MEDIA/theme/miui_mod_icons/dynamic\"\n"
            + "  write_empty_zip \"$THEME_BASE/default/dynamicicons\"\n"
            + "  unzip -oj \"$ZIPFILE\" icons -d \"$THEME_BASE/default\" >/dev/null 2>&1 || abort \"! 写入 icons 失败\"\n"
            + "  unzip -oj \"$THEME_BASE/default/icons\" \"res/drawable-xxhdpi/*.png\" -d \"$THEME_BASE/miui_mod_icons\" >/dev/null 2>&1 || true\n"
            + "  printf '%s\\n' \"dynamic\" > \"$MODPATH/.skip_seed\"\n"
            + "  if unzip -l \"$THEME_BASE/default/icons\" 2>/dev/null | grep -q 'fancy_icons/'; then\n"
            + "    for dp in $(unzip -l \"$THEME_BASE/default/icons\" 2>/dev/null | sed -n 's|.*fancy_icons/\\([^/]*\\)/.*|\\1|p' | sort -u); do\n"
            + "      rm -f \"$THEME_BASE/miui_mod_icons/$dp.png\" 2>/dev/null || true\n"
            + "      printf '%s.png\\n' \"$dp\" >> \"$MODPATH/.skip_seed\"\n"
            + "    done\n"
            + "  fi\n"
            + "  rm -f \"$MODPATH/.cache_cleared\" 2>/dev/null || true\n"
            + "  clear_caches\n"
            + "elif [ -n \"$VIVO_VER\" ] || [ -n \"$VIVO_ROM_VER\" ] || [ -d /system/etc/theme/style/1/icons ] || [ -d /product/etc/theme/style/1/icons ] || [ -d /system_ext/etc/theme/style/1/icons ] || [ -d /vendor/etc/theme/style/1/icons ] || [ -d /vgc/etc/theme/style/1/icons ] || [ -d /system/etc/theme/icons ]; then\n"
            + "  if [ -d /system/etc/theme/style/1/icons ]; then\n"
            + "    RAW_TARGET=/system/etc/theme/style/1/icons\n"
            + "  elif [ -d /product/etc/theme/style/1/icons ]; then\n"
            + "    RAW_TARGET=/product/etc/theme/style/1/icons\n"
            + "  elif [ -d /system_ext/etc/theme/style/1/icons ]; then\n"
            + "    RAW_TARGET=/system_ext/etc/theme/style/1/icons\n"
            + "  elif [ -d /vendor/etc/theme/style/1/icons ]; then\n"
            + "    RAW_TARGET=/vendor/etc/theme/style/1/icons\n"
            + "  elif [ -d /vgc/etc/theme/style/1/icons ]; then\n"
            + "    RAW_TARGET=/vgc/etc/theme/style/1/icons\n"
            + "  elif [ -d /system/etc/theme/icons ]; then\n"
            + "    RAW_TARGET=/system/etc/theme/icons\n"
            + "  else\n"
            + "    abort \"! 未找到 OriginOS 图标目录\"\n"
            + "  fi\n"
            + "  REAL_TARGET=\"$(readlink -f \"$RAW_TARGET\" 2>/dev/null || echo \"$RAW_TARGET\")\"\n"
            + "  MAPPED=\"$(map_mod_dir \"$REAL_TARGET\")\"\n"
            + "  if [ -n \"$MAPPED\" ]; then\n"
            + "    TARGET_DIR=\"$MAPPED\"\n"
            + "    ui_print \"- 检测到 OriginOS（$REAL_TARGET）\"\n"
            + "  else\n"
            + "    TARGET_DIR=\"$MODPATH/payload/vivo_icons\"\n"
            + "    printf '%s\\n' \"$REAL_TARGET\" > \"$MODPATH/.bind_dir\"\n"
            + "    ui_print \"- 检测到 OriginOS 独立分区（$REAL_TARGET）\"\n"
            + "  fi\n"
            + "  mkdir -p \"$TARGET_DIR\"\n"
            + "  TMP_ICONS=\"$MODPATH/.icons.tmp\"\n"
            + "  unzip -oj \"$ZIPFILE\" icons -d \"$MODPATH\" >/dev/null 2>&1 || abort \"! 读取 icons 失败\"\n"
            + "  mv -f \"$MODPATH/icons\" \"$TMP_ICONS\"\n"
            + "  unzip -oj \"$TMP_ICONS\" \"res/drawable-xxhdpi/*.png\" -d \"$TARGET_DIR\" >/dev/null 2>&1 || { rm -f \"$TMP_ICONS\"; abort \"! 展开图标失败\"; }\n"
            + "  unzip -o \"$TMP_ICONS\" \"dynamic_icon/*\" -d \"$TARGET_DIR\" >/dev/null 2>&1 || true\n"
            + "  rm -f \"$TMP_ICONS\"\n"
            + "else\n"
            + "  abort \"! 当前系统暂不支持面具图标挂载\"\n"
            + "fi\n"
            + "\n"
            + "set_perm_recursive \"$MODPATH\" 0 0 0755 0644\n"
            + "set_perm \"$MODPATH/post-fs-data.sh\" 0 0 0755\n"
            + "set_perm \"$MODPATH/service.sh\" 0 0 0755\n"
            + "set_perm \"$MODPATH/uninstall.sh\" 0 0 0755\n"
            + "[ -d \"$MODPATH/payload\" ] && chcon -R u:object_r:system_file:s0 \"$MODPATH/payload\" 2>/dev/null || true\n"
            + "ui_print \"- 完成，重启设备生效\"\n";
    private static final String MAGISK_POST_FS_DATA =
            "#!/system/bin/sh\n"
            + "MODDIR=\"${0%/*}\"\n"
            + "\n"
            + "seed_missing() {\n"
            + "  src_dir=\"$1\"\n"
            + "  dst_dir=\"$2\"\n"
            + "  skip_file=\"$3\"\n"
            + "  [ -d \"$src_dir\" ] && [ -d \"$dst_dir\" ] || return 0\n"
            + "  for f in \"$src_dir\"/*; do\n"
            + "    [ -e \"$f\" ] || continue\n"
            + "    b=\"${f##*/}\"\n"
            + "    [ -n \"$skip_file\" ] && [ -f \"$skip_file\" ] && grep -Fxq \"$b\" \"$skip_file\" 2>/dev/null && continue\n"
            + "    [ -e \"$dst_dir/$b\" ] || cp -a \"$f\" \"$dst_dir/$b\" 2>/dev/null || true\n"
            + "  done\n"
            + "}\n"
            + "\n"
            + "fix_secontext() {\n"
            + "  ref=\"$1\"\n"
            + "  dst=\"$2\"\n"
            + "  [ -e \"$dst\" ] || return 0\n"
            + "  chcon --reference=\"$ref\" \"$dst\" 2>/dev/null || chcon -R u:object_r:system_file:s0 \"$dst\" 2>/dev/null || true\n"
            + "}\n"
            + "\n"
            + "if [ -f \"$MODDIR/.bind_target\" ]; then\n"
            + "  TARGET=\"$(cat \"$MODDIR/.bind_target\" 2>/dev/null)\"\n"
            + "  SRC=\"$MODDIR/payload/miui/theme\"\n"
            + "  if [ -n \"$TARGET\" ] && [ -d \"$SRC\" ]; then\n"
            + "    if [ -f \"$SRC/default/icons\" ] && [ -f \"$TARGET/default/icons\" ]; then\n"
            + "      fix_secontext \"$TARGET/default/icons\" \"$SRC/default/icons\"\n"
            + "      mount --bind \"$SRC/default/icons\" \"$TARGET/default/icons\" 2>/dev/null || true\n"
            + "    fi\n"
            + "    if [ -f \"$SRC/default/dynamicicons\" ] && [ -f \"$TARGET/default/dynamicicons\" ]; then\n"
            + "      fix_secontext \"$TARGET/default/dynamicicons\" \"$SRC/default/dynamicicons\"\n"
            + "      mount --bind \"$SRC/default/dynamicicons\" \"$TARGET/default/dynamicicons\" 2>/dev/null || true\n"
            + "    fi\n"
            + "    if [ -d \"$SRC/miui_mod_icons\" ] && [ -d \"$TARGET/miui_mod_icons\" ]; then\n"
            + "      seed_missing \"$TARGET/miui_mod_icons\" \"$SRC/miui_mod_icons\" \"$MODDIR/.skip_seed\"\n"
            + "      fix_secontext \"$TARGET/miui_mod_icons\" \"$SRC/miui_mod_icons\"\n"
            + "      mount --bind \"$SRC/miui_mod_icons\" \"$TARGET/miui_mod_icons\" 2>/dev/null || true\n"
            + "    fi\n"
            + "  fi\n"
            + "fi\n"
            + "\n"
            + "if [ -f \"$MODDIR/.bind_dir\" ]; then\n"
            + "  TARGET=\"$(cat \"$MODDIR/.bind_dir\" 2>/dev/null)\"\n"
            + "  SRC=\"$MODDIR/payload/vivo_icons\"\n"
            + "  if [ -n \"$TARGET\" ] && [ -d \"$TARGET\" ] && [ -d \"$SRC\" ]; then\n"
            + "    seed_missing \"$TARGET\" \"$SRC\" \"\"\n"
            + "    fix_secontext \"$TARGET\" \"$SRC\"\n"
            + "    mount --bind \"$SRC\" \"$TARGET\" 2>/dev/null || true\n"
            + "  fi\n"
            + "fi\n";
    private static final String MAGISK_SERVICE =
            "#!/system/bin/sh\n"
            + "MODDIR=\"${0%/*}\"\n"
            + "i=0\n"
            + "while [ \"$(getprop sys.boot_completed 2>/dev/null)\" != \"1\" ] && [ \"$i\" -lt 90 ]; do\n"
            + "  sleep 2\n"
            + "  i=$((i + 1))\n"
            + "done\n"
            + "for d in /data/user/0/com.xiaomi.market/files/download_icon \\\n"
            + "         /data/user/0/com.xiaomi.market/cache/icons \\\n"
            + "         /data/user/0/com.xiaomi.market/files/icons; do\n"
            + "  [ -d \"$d\" ] && rm -rf \"$d\"/* 2>/dev/null || true\n"
            + "done\n"
            + "if [ ! -f \"$MODDIR/.cache_cleared\" ]; then\n"
            + "  for d in /data/system/theme_magic/customized_icons \\\n"
            + "           /data/system/theme_magic/customized_icons_dark \\\n"
            + "           /data/system/customized_icons \\\n"
            + "           /data/user/0/com.miui.home/cache/icons \\\n"
            + "           /data/user/0/com.miui.home/files/icon_cache \\\n"
            + "           /data/user/0/com.android.thememanager/cache/icons; do\n"
            + "    [ -d \"$d\" ] && rm -rf \"$d\"/* 2>/dev/null || true\n"
            + "  done\n"
            + "  : > \"$MODDIR/.cache_cleared\" 2>/dev/null || true\n"
            + "fi\n";
    private static final String MAGISK_UNINSTALL =
            "#!/system/bin/sh\n"
            + "rm -rf /data/system/package_cache/* \\\n"
            + "       /data/system/theme_magic/customized_icons/* \\\n"
            + "       /data/system/theme_magic/customized_icons_dark/* \\\n"
            + "       /data/system/customized_icons/* \\\n"
            + "       /data/user/0/com.miui.home/cache/icons/* \\\n"
            + "       /data/user/0/com.miui.home/files/icon_cache/* \\\n"
            + "       /data/user/0/com.android.thememanager/cache/icons/* \\\n"
            + "       /data/user/0/com.xiaomi.market/files/download_icon/* \\\n"
            + "       /data/user/0/com.xiaomi.market/cache/icons/* \\\n"
            + "       /data/user/0/com.xiaomi.market/files/icons/* 2>/dev/null || true\n";

    private static String propValue(String value) {
        return value.replace('\r', ' ').replace('\n', ' ').trim();
    }

    private static String moduleId(String asciiTitle) {
        String[] raw = asciiTitle.toLowerCase(Locale.ROOT).split("[^a-z0-9]+");
        StringBuilder out = new StringBuilder();
        for (String token : raw) {
            if (token.isEmpty() || token.matches("\\d+") || token.equals("custom") || token.equals("icons")) {
                continue;
            }
            if (out.length() > 0) out.append('_');
            out.append(token);
        }
        String id = out.length() == 0 ? "toast_icons" : out + "_icons";
        return id.length() > 64 ? id.substring(0, 64) : id;
    }

    private static int moduleVersionCode(String version) {
        String[] parts = version.split("[^0-9]+");
        int major = 0, minor = 0, patch = 0, idx = 0;
        for (String part : parts) {
            if (part.isEmpty()) continue;
            int n;
            try { n = Integer.parseInt(part); } catch (NumberFormatException ignored) { break; }
            if (idx == 0) major = Math.min(n, 9999);
            else if (idx == 1) minor = Math.min(n, 99);
            else if (idx == 2) { patch = Math.min(n, 99); break; }
            idx++;
        }
        int code = major * 10000 + minor * 100 + patch;
        return code > 0 ? code : 1;
    }

    private static String moduleProp(String name, String asciiTitle, String author, String version) {
        return "id=" + moduleId(asciiTitle) + "\n"
                + "name=" + propValue(name) + "\n"
                + "version=" + propValue(version) + "\n"
                + "versionCode=" + moduleVersionCode(version) + "\n"
                + "author=" + propValue(author) + "\n"
                + "description=Toast Icon Pack module (MIUI / HyperOS / OriginOS)\n";
    }

    private static String defaultAscii(String name, String version) {
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == ' ' || c == '-' || c == '_') {
                clean.append(c);
            }
        }
        String value = clean.toString().trim().replaceAll("\\s+", " ");
        if (value.isEmpty()) value = "Toast Icons " + version;
        return value;
    }

    private static String[][] vendorAliases(Format format) {
        return ThemeVendorRules.aliases(format);
    }

    private static ThemeVendorRules.SystemFallback[] vendorFallbacks(Format format) {
        return ThemeVendorRules.fallbacks(format);
    }

    public static byte[] injectFullStretchNpTc(byte[] pngBytes, int w, int h) {
        return ThemeFullPack.injectFullStretchNpTc(pngBytes, w, h);
    }

    public static boolean isVendorSystemKey(Format format, String key) {
        return ThemeVendorRules.isVendorSystemKey(format, key);
    }

    private static boolean matchesInstalledPackage(String target, Set<String> installedPackages) {
        String low = target.trim().toLowerCase(Locale.ROOT);
        if (low.isEmpty()) return false;
        if (low.indexOf('.') < 0) return true;
        if (installedPackages.contains(low) || installedPackages.contains(target)) return true;
        int us = low.indexOf('_');
        String base = us > 0 ? low.substring(0, us) : low;
        if (installedPackages.contains(base)) return true;
        String cand = base;
        int dot;
        while ((dot = cand.lastIndexOf('.')) > 0) {
            cand = cand.substring(0, dot);
            if (installedPackages.contains(cand)) return true;
        }
        return false;
    }

    public static Set<String> expandExcludedKeys(Format format, Set<String> seedKeys) {
        if (seedKeys == null || seedKeys.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> expanded = new LinkedHashSet<>();
        for (String key : seedKeys) {
            if (key != null && !key.trim().isEmpty()) {
                expanded.add(key.trim().toLowerCase(Locale.ROOT));
            }
        }
        for (String pkg : ThemeVendorRules.expandInstalledPackages(seedKeys)) {
            if (pkg != null && !pkg.trim().isEmpty()) {
                expanded.add(pkg.trim().toLowerCase(Locale.ROOT));
            }
        }
        String[][] pairs = vendorAliases(format);
        if (pairs != null) {
            boolean changed = true;
            while (changed) {
                changed = false;
                for (String[] pair : pairs) {
                    if (pair.length < 2 || pair[0] == null || pair[1] == null) continue;
                    String a = pair[0].toLowerCase(Locale.ROOT);
                    String b = pair[1].toLowerCase(Locale.ROOT);
                    if (expanded.contains(a) && expanded.add(b)) changed = true;
                    if (expanded.contains(b) && expanded.add(a)) changed = true;
                }
            }
        }
        return expanded;
    }

    public static LinkedHashMap<String, String> supplementSystemSlots(
            Format format,
            Map<String, String> icons,
            Function<String, String> resolveAvailableDrawable,
            Set<String> installedPackages) {
        return supplementSystemSlots(format, icons, resolveAvailableDrawable, installedPackages, null);
    }

    public static LinkedHashMap<String, String> supplementSystemSlots(
            Format format,
            Map<String, String> icons,
            Function<String, String> resolveAvailableDrawable,
            Set<String> installedPackages,
            Set<String> excludedKeys) {
        LinkedHashMap<String, String> out = new LinkedHashMap<>(icons);
        ThemeVendorRules.SystemFallback[] rules = vendorFallbacks(format);
        if (rules == null || resolveAvailableDrawable == null) {
            return out;
        }
        Set<String> existingLower = new HashSet<>();
        for (String key : out.keySet()) {
            existingLower.add(key.toLowerCase(Locale.ROOT));
        }
        Set<String> excludedLower = null;
        if (excludedKeys != null && !excludedKeys.isEmpty()) {
            excludedLower = new HashSet<>(excludedKeys.size() * 2 + 1);
            for (String key : excludedKeys) {
                if (key != null && !key.isEmpty()) excludedLower.add(key.toLowerCase(Locale.ROOT));
            }
        }
        Set<String> installedLower = null;
        if (installedPackages != null) {
            installedLower = new HashSet<>();
            for (String pkg : installedPackages) {
                if (pkg != null && !pkg.isEmpty()) installedLower.add(pkg.toLowerCase(Locale.ROOT));
            }
        }
        for (ThemeVendorRules.SystemFallback rule : rules) {
            String lower = rule.target.toLowerCase(Locale.ROOT);
            if (existingLower.contains(lower)) {
                continue;
            }
            if (excludedLower != null && excludedLower.contains(lower)) {
                continue;
            }
            if (!rule.alwaysEmit && installedLower != null && !matchesInstalledPackage(rule.target, installedLower)) {
                continue;
            }
            String effective = resolveAvailableDrawable.apply(rule.drawableId);
            if (effective != null && !effective.isEmpty() && existingLower.add(lower)) {
                out.put(rule.target, effective);
            }
        }
        return out;
    }

    public static LinkedHashMap<String, String> expandAliases(Format format, Map<String, String> icons) {
        return expandAliases(format, icons, null);
    }

    public static LinkedHashMap<String, String> expandAliases(
            Format format,
            Map<String, String> icons,
            Set<String> excludedKeys) {
        LinkedHashMap<String, String> out = new LinkedHashMap<>(icons);
        Set<String> excludedLower = null;
        if (excludedKeys != null && !excludedKeys.isEmpty()) {
            excludedLower = new HashSet<>(excludedKeys.size() * 2 + 1);
            for (String key : excludedKeys) {
                if (key != null && !key.isEmpty()) excludedLower.add(key.toLowerCase(Locale.ROOT));
            }
            final Set<String> exclRef = excludedLower;
            out.entrySet().removeIf(e -> exclRef.contains(e.getKey().toLowerCase(Locale.ROOT)));
        }
        String[][] pairs = vendorAliases(format);
        if (pairs == null) {
            return out;
        }
        Set<String> existingLower = new HashSet<>();
        for (String key : out.keySet()) {
            existingLower.add(key.toLowerCase(Locale.ROOT));
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String[] pair : pairs) {
                String src = pair[0];
                String alias = pair[1];
                String aliasLower = alias.toLowerCase(Locale.ROOT);
                if (excludedLower != null && excludedLower.contains(aliasLower)) {
                    continue;
                }
                String value = out.get(src);
                if (value != null && existingLower.add(aliasLower)) {
                    out.put(alias, value);
                    changed = true;
                }
            }
        }
        if (format == Format.COLOR) {
            // HeyTapThemeEditor 6.3.5 cleanIcons blackList excludes com.google.android.apps.messaging.
            out.entrySet().removeIf(e -> "com.google.android.apps.messaging".equalsIgnoreCase(e.getKey()));
        }
        return out;
    }

    public static String miuiAdapterVersion(int uiVersion) {
        if (uiVersion < 15) return "2.0";
        if (uiVersion <= 16) return "3.1";
        return "3.3";
    }

    private static String colorOsModuleVersion(String mod, String colorEditorVersion) {
        int ver = parseLeadingInt(normalizeEditorVersion(colorEditorVersion));
        if (ver < 0) ver = parseLeadingInt(DEFAULT_COLOR_EDITOR_VERSION);
        if (ver < 0) ver = 17000;
        if ("com.android.mms".equals(mod)) {
            if (ver >= 16000) return "007";
            if (ver >= 12000) return "006";
            return "005";
        }
        if ("com.android.settings".equals(mod)
                || "com.android.contacts".equals(mod)
                || "com.android.incallui".equals(mod)
                || "com.coloros.alarmclock".equals(mod)
                || "com.heytap.browser".equals(mod)) {
            return ver >= 12000 ? "002" : "001";
        }
        return "001";
    }

    public static String suggestedFileName(String prefix, Format format) {
        String rawPrefix = prefix == null ? "" : prefix;
        if (format == Format.HWT || format == Format.HNT) {
            String clean = rawPrefix.replaceAll("[^A-Za-z0-9]+", "_").replaceAll("^_+|_+$", "");
            if (clean.isEmpty()) clean = "toast";
            return clean + "_custom." + format.suffix;
        }
        String suffixTag = format == Format.ITZ ? "-240."
                : format == Format.ITZ_COMPAT ? "-192."
                : format.magisk() ? "-magisk."
                : "-custom.";
        return rawPrefix + suffixTag + format.suffix;
    }

    private static String normalizeEditorVersion(String raw) {
        if (raw == null) return DEFAULT_COLOR_EDITOR_VERSION;
        String trimmed = raw.trim();
        return EDITOR_VERSION.matcher(trimmed).matches() ? trimmed : DEFAULT_COLOR_EDITOR_VERSION;
    }

    private static int parseLeadingInt(String raw) {
        if (raw.isEmpty()) return -1;
        int end = 0;
        while (end < raw.length() && Character.isDigit(raw.charAt(end))) end++;
        if (end == 0) return -1;
        try {
            return Integer.parseInt(raw.substring(0, end));
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static final Pattern ORIGIN_OS_MAJOR = Pattern.compile("OriginOS\\s*(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEADING_FLOAT = Pattern.compile("(\\d+(?:\\.\\d+)?)");
    private static final Pattern MI_OS_MAJOR = Pattern.compile("(?:OS|HYPEROS\\s*)(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern COLOR_OS_MAJOR = Pattern.compile("(?:^|[^0-9])(1[2-7])(?:\\.\\d+|\\s|$)");

    /**
     * Detect whether Vivo 1x1 dynamic clock hands should use legacy +180/+180/+180 orientation.
     * OriginOS 4-6 (ROM < 17 / SDK <= 36) -> true; OriginOS 7+ (ROM >= 17 / SDK >= 37) -> false.
     */
    public static boolean detectVivoLegacy1x1ClockHands(String displayId, String romVersion,
                                                        boolean isVivoDevice, int sdkInt) {
        String rom = romVersion == null ? "" : romVersion.trim();
        if (!rom.isEmpty()) {
            Matcher m = LEADING_FLOAT.matcher(rom);
            if (m.lookingAt()) {
                try {
                    float v = Float.parseFloat(m.group(1));
                    if (v >= 17f) return false;
                    if (v <= 16.99f) return true;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        String disp = displayId == null ? "" : displayId.trim();
        if (!disp.isEmpty()) {
            Matcher m = ORIGIN_OS_MAJOR.matcher(disp);
            if (m.find()) {
                try {
                    int major = Integer.parseInt(m.group(1));
                    if (major >= 7) return false;
                    if (major <= 6) return true;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        if (isVivoDevice) {
            return sdkInt <= 36;
        }
        return true;
    }

    /**
     * Detect Xiaomi MTZ target uiVersion: 17 (HyperOS 3-4), 15 (HyperOS 1-2 / default), or 14 (MIUI 12-14).
     */
    public static int detectMiuiUiVersion(String miOsName, String miOsCode,
                                          String miuiName, String miuiCode, int sdkInt) {
        String osName = miOsName == null ? "" : miOsName.trim();
        String osCode = miOsCode == null ? "" : miOsCode.trim();
        String uiName = miuiName == null ? "" : miuiName.trim();
        String uiCode = miuiCode == null ? "" : miuiCode.trim();
        String uiUpper = uiName.toUpperCase(Locale.ROOT);
        int parsedOsCode = parseLeadingInt(osCode);
        if (parsedOsCode >= 3) {
            return 17;
        }
        if (!osName.isEmpty()) {
            if (parseLeadingInt(osName) >= 3) {
                return 17;
            }
            Matcher m = MI_OS_MAJOR.matcher(osName);
            if (m.lookingAt()) {
                try {
                    if (Integer.parseInt(m.group(1)) >= 3) {
                        return 17;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        int parsedUiCode = parseLeadingInt(uiCode);
        if (!osName.isEmpty() || parsedOsCode >= 1
                || uiUpper.contains("816")
                || uiUpper.startsWith("V15") || uiUpper.startsWith("V16")
                || parsedUiCode >= 15) {
            return sdkInt >= 36 ? 17 : 15;
        }
        if (uiUpper.startsWith("V12") || uiUpper.startsWith("V13") || uiUpper.startsWith("V14")
                || (parsedUiCode >= 1 && parsedUiCode <= 14)
                || !uiName.isEmpty()) {
            return 14;
        }
        return 15;
    }

    /**
     * Detect Xiaomi major OS tier for UI labels: 4 (HyperOS 4), 3 (HyperOS 3),
     * 15 (HyperOS 1-2 / default), or 14 (MIUI 12-14).
     */
    public static int detectMiuiMajorOs(String miOsName, String miOsCode,
                                        String miuiName, String miuiCode, int sdkInt) {
        String osName = miOsName == null ? "" : miOsName.trim();
        String osCode = miOsCode == null ? "" : miOsCode.trim();
        String uiName = miuiName == null ? "" : miuiName.trim();
        String uiCode = miuiCode == null ? "" : miuiCode.trim();
        String uiUpper = uiName.toUpperCase(Locale.ROOT);
        int parsedOsCode = parseLeadingInt(osCode);
        int osMajor = -1;
        if (!osName.isEmpty()) {
            osMajor = parseLeadingInt(osName);
            if (osMajor < 0) {
                Matcher m = MI_OS_MAJOR.matcher(osName);
                if (m.lookingAt()) {
                    try {
                        osMajor = Integer.parseInt(m.group(1));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        if (parsedOsCode >= 4 || osMajor >= 4) {
            return 4;
        }
        if (parsedOsCode == 3 || osMajor == 3) {
            return 3;
        }
        int parsedUiCode = parseLeadingInt(uiCode);
        if (!osName.isEmpty() || parsedOsCode >= 1
                || uiUpper.contains("816")
                || uiUpper.startsWith("V15") || uiUpper.startsWith("V16")
                || parsedUiCode >= 15) {
            if (sdkInt >= 37) return 4;
            if (sdkInt == 36) return 3;
            return 15;
        }
        if (detectMiuiUiVersion(miOsName, miOsCode, miuiName, miuiCode, sdkInt) < 15) {
            return 14;
        }
        return 15;
    }

    /**
     * Detect ColorOS EditorVersion (e.g. "14000".."17000") from system props or Oplus SDK fallback.
     */
    public static String detectColorOsEditorVersion(String themeVer, String oplusRom,
                                                    String oppoRom, boolean isOplusDevice, int sdkInt) {
        String tv = themeVer == null ? "" : themeVer.trim();
        if (EDITOR_VERSION.matcher(tv).matches()) {
            return tv;
        }
        for (String romRaw : new String[]{oplusRom, oppoRom}) {
            String rom = romRaw == null ? "" : romRaw.trim();
            if (!rom.isEmpty()) {
                Matcher m = COLOR_OS_MAJOR.matcher(rom);
                if (m.find()) {
                    return m.group(1) + "000";
                }
            }
        }
        if (isOplusDevice) {
            if (sdkInt <= 33) return "13000";
            if (sdkInt == 34) return "14000";
            if (sdkInt == 35) return "15000";
            if (sdkInt == 36) return "16000";
            return "17000";
        }
        return DEFAULT_COLOR_EDITOR_VERSION;
    }

    /** Return true only for legacy MIUI (<= 14) without any HyperOS indicators. */
    public static boolean isLegacyMiuiSystem(String miOsName, String miOsCode,
                                             String miuiName, String miuiCode) {
        return detectMiuiUiVersion(miOsName, miOsCode, miuiName, miuiCode, 0) < 15;
    }

    /**
     * Detect Honor MagicOS display label (e.g. "MagicOS 10", "MagicOS 11") from
     * {@code ro.build.version.magic}, stripping redundant prefixes if already present.
     */
    public static String detectHonorOsLabel(String magicVer) {
        String raw = magicVer == null ? "" : magicVer.trim();
        if (raw.isEmpty()) return "";
        String stripped = raw.replaceFirst("(?i)^Magic(?:OS|UI)?\\s*[_-]?\\s*", "").trim();
        int major = parseLeadingInt(stripped);
        if (major > 0) return "MagicOS " + major;
        return stripped.isEmpty() ? "MagicOS" : "MagicOS " + stripped;
    }

    /**
     * Detect Huawei HarmonyOS / EMUI display label (e.g. "鸿蒙 4", "鸿蒙 6", "EMUI 12")
     * from {@code hw_sc.build.platform.version} and {@code ro.build.version.emui},
     * stripping redundant prefixes if already present.
     */
    public static String detectHuaweiOsLabel(String harmonyVer, String emuiVer) {
        String hm = harmonyVer == null ? "" : harmonyVer.trim();
        if (!hm.isEmpty()) {
            String stripped = hm.replaceFirst("(?i)^(?:HarmonyOS|鸿蒙)\\s*[_-]?\\s*", "").trim();
            int major = parseLeadingInt(stripped);
            if (major > 0) return "鸿蒙 " + major;
            return stripped.isEmpty() ? "鸿蒙" : "鸿蒙 " + stripped;
        }
        String em = emuiVer == null ? "" : emuiVer.trim();
        if (!em.isEmpty()) {
            String stripped = em.replaceFirst("(?i)^(?:EmotionUI|EMUI)\\s*[_-]?\\s*", "").trim();
            int major = parseLeadingInt(stripped);
            if (major > 0) return "EMUI " + major;
            return stripped.isEmpty() ? "EMUI" : "EMUI " + stripped;
        }
        return "";
    }

    private static String metadata(Format f, String name, String asciiTitle, String author,
                                   String version, String colorEditorVersion) {
        return metadata(f, name, asciiTitle, author, version, colorEditorVersion, false, false, 0);
    }

    private static String metadata(Format f, String name, String asciiTitle, String author,
                                   String version, String colorEditorVersion, boolean fullTheme) {
        return metadata(f, name, asciiTitle, author, version, colorEditorVersion, fullTheme, false, 0);
    }

    private static String metadata(Format f, String name, String asciiTitle, String author,
                                   String version, String colorEditorVersion, boolean fullTheme,
                                   boolean legacyMiuiTransform) {
        return metadata(f, name, asciiTitle, author, version, colorEditorVersion, fullTheme, legacyMiuiTransform, 0);
    }

    private static String stableVivoId(String key) {
        byte[] digest;
        try {
            digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(key.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException e) {
            UUID u = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
            long v = (u.getMostSignificantBits() ^ u.getLeastSignificantBits()) & Long.MAX_VALUE;
            return Long.toString(100_000_000L + (v % 899_999_999L));
        }
        long v = 0L;
        for (int i = 0; i < 8; i++) {
            v = (v << 8) | (digest[i] & 0xFFL);
        }
        long pos = v & Long.MAX_VALUE;
        return Long.toString(100_000_000L + (pos % 899_999_999L));
    }

    private static String metadata(Format f, String name, String asciiTitle, String author,
                                   String version, String colorEditorVersion, boolean fullTheme,
                                   boolean legacyMiuiTransform, int miuiUiVersion) {
        return metadata(f, name, asciiTitle, author, version, colorEditorVersion, fullTheme, legacyMiuiTransform, miuiUiVersion, null);
    }

    private static String metadata(Format f, String name, String asciiTitle, String author,
                                   String version, String colorEditorVersion, boolean fullTheme,
                                   boolean legacyMiuiTransform, int miuiUiVersion, String themeIdKey) {
        int resolvedUi = miuiUiVersion > 0 ? miuiUiVersion : (legacyMiuiTransform ? 14 : 15);
        String stableKey = themeIdKey == null ? "" : themeIdKey.trim();
        String title = xml(name);
        String enTitle = xml(asciiTitle);
        String by = xml(author);
        String v = xml(version);
        long now = System.currentTimeMillis();
        String timeMs = Long.toString(now);
        String header = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n";
        switch (f) {
            case ITZ_COMPAT:
            case ITZ: {
                long sec = now / 1000L;
                String id = !stableKey.isEmpty()
                        ? stableVivoId(stableKey)
                        : Long.toString(100_000_000L + Math.abs(sec % 899_999_999L));
                return header + "<theme>\n"
                        + "  <id>" + id + "</id>\n"
                        + "  <id3>" + id + "</id3>\n"
                        + "  <uid>" + id + "</uid>\n"
                        + "  <edition>7</edition>\n"
                        + "  <version>" + v + "</version>\n"
                        + "  <titles>\n"
                        + "    <title locale=\"zh_CN\">" + title + "</title>\n"
                        + "    <title locale=\"en_US\">" + enTitle + "</title>\n"
                        + "  </titles>\n"
                        + "  <authors>\n"
                        + "    <author locale=\"zh_CN\">" + by + "</author>\n"
                        + "    <author locale=\"en_US\">" + by + "</author>\n"
                        + "  </authors>\n"
                        + "  <designers>\n"
                        + "    <designer locale=\"zh_CN\">" + by + "</designer>\n"
                        + "    <designer locale=\"en_US\">" + by + "</designer>\n"
                        + "  </designers>\n"
                        + "  <descriptions>\n"
                        + "    <description locale=\"zh_CN\">" + title + "</description>\n"
                        + "    <description locale=\"en_US\">" + enTitle + "</description>\n"
                        + "  </descriptions>\n"
                        + "  <tool locale=\"zh_CN\">03</tool>\n"
                        + "  <toolversion>03v4.0.0</toolversion>\n"
                        + "  <time>" + timeMs + "</time>\n"
                        + "</theme>\n";
            }
            case MTZ:
                return header + "<theme>\n"
                        + "  <version>" + v + "</version>\n"
                        + "  <uiVersion>" + resolvedUi + "</uiVersion>\n"
                        + "  <miuiAdapterVersion>" + miuiAdapterVersion(resolvedUi) + "</miuiAdapterVersion>\n"
                        + "  <resourceType>theme</resourceType>\n"
                        + "  <author>" + by + "</author>\n"
                        + "  <designer>" + by + "</designer>\n"
                        + "  <title>" + title + "</title>\n"
                        + "  <description>" + title + "</description>\n"
                        + "  <titles>\n"
                        + "    <title locale=\"zh_CN\">" + title + "</title>\n"
                        + "    <title locale=\"en_US\">" + enTitle + "</title>\n"
                        + "  </titles>\n"
                        + "  <authors>\n"
                        + "    <author locale=\"zh_CN\">" + by + "</author>\n"
                        + "    <author locale=\"en_US\">" + by + "</author>\n"
                        + "  </authors>\n"
                        + "  <designers>\n"
                        + "    <designer locale=\"zh_CN\">" + by + "</designer>\n"
                        + "    <designer locale=\"en_US\">" + by + "</designer>\n"
                        + "  </designers>\n"
                        + "  <descriptions>\n"
                        + "    <description locale=\"zh_CN\">" + title + "</description>\n"
                        + "    <description locale=\"en_US\">" + enTitle + "</description>\n"
                        + "  </descriptions>\n"
                        + "</theme>\n";
            case HWT:
                return header + "<HwTheme>\n"
                        + "  <title>" + enTitle + "</title>\n"
                        + "  <title-cn>" + title + "</title-cn>\n"
                        + "  <author>" + by + "</author>\n"
                        + "  <designer>" + by + "</designer>\n"
                        + "  <screen>FHD</screen>\n"
                        + "  <version>" + ENGINE_VERSION + "</version>\n"
                        + "  <font>Default</font>\n"
                        + "  <font-cn>默认</font-cn>\n"
                        + (fullTheme ? "" : "  <formatType>2</formatType>\n")
                        + "  <briefinfo>" + title + "</briefinfo>\n"
                        + "</HwTheme>\n";
            case HNT: {
                String extraJson = "{\"extraContentFlag\":\"" + (fullTheme ? "1" : "0") + "\","
                        + "\"zh\":{\"title\":" + jsonString(name) + ",\"briefInfo\":" + jsonString(name) + "},"
                        + "\"en\":{\"title\":" + jsonString(asciiTitle) + ",\"briefInfo\":" + jsonString(asciiTitle) + "}}";
                return header + "<HnTheme>\n"
                        + "  <title>" + title + "</title>\n"
                        + "  <designer>" + by + "</designer>\n"
                        + "  <version>" + ENGINE_VERSION + "</version>\n"
                        + "  <briefInfo>" + title + "</briefInfo>\n"
                        + "  <extra>" + xml(extraJson) + "</extra>\n"
                        + "</HnTheme>\n";
            }
            case COLOR: {
                String uuid = (!stableKey.isEmpty()
                        ? UUID.nameUUIDFromBytes(stableKey.getBytes(StandardCharsets.UTF_8))
                        : UUID.randomUUID()).toString().replace("-", "").toUpperCase(Locale.ROOT);
                SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT);
                String modified = df.format(new Date(now));
                StringBuilder pkgs = new StringBuilder();
                if (fullTheme) {
                    for (String mod : ThemeFullPack.COLOR_PACKAGES) {
                        pkgs.append("    <package name=\"").append(mod).append("\" version=\"")
                                .append(colorOsModuleVersion(mod, colorEditorVersion)).append("\"/>\n");
                    }
                } else {
                    pkgs.append("    <package name=\"icons\" version=\"001\"/>\n");
                    pkgs.append("    <package name=\"wallpaper\" version=\"001\"/>\n");
                }
                return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                        + "<OplusSmartPhoneThemeInfo>\n"
                        + "  <Author>" + by + "</Author>\n"
                        + "  <Summary>" + title + "</Summary>\n"
                        + "  <Description>" + title + "</Description>\n"
                        + "  <EditorVersion>" + xml(normalizeEditorVersion(colorEditorVersion)) + "</EditorVersion>\n"
                        + "  <LastModifyTime>" + modified + "</LastModifyTime>\n"
                        + "  <IsGlobalTheme>" + (fullTheme ? "1" : "0") + "</IsGlobalTheme>\n"
                        + "  <UUID>" + uuid + "</UUID>\n"
                        + "  <PackageName>" + uuid + "</PackageName>\n"
                        + "  <StandardVersion>1</StandardVersion>\n"
                        + "  <VersionName>" + v + "</VersionName>\n"
                        + "  <VersionCode>1</VersionCode>\n"
                        + "  <disableLockPictorial>1</disableLockPictorial>\n"
                        + "  <enableLauncherApplyEffect>1</enableLauncherApplyEffect>\n"
                        + "  <packageInfo>\n"
                        + pkgs
                        + "  </packageInfo>\n"
                        + "  <resolutionInfo>\n"
                        + "    <resolution>2400*1080</resolution>\n"
                        + "    <resolution>1920*1080</resolution>\n"
                        + "  </resolutionInfo>\n"
                        + "</OplusSmartPhoneThemeInfo>\n";
            }
            default:
                throw new IllegalArgumentException();
        }
    }

    private static byte[] renderPreview(Renderer r, int offset, int cols, int rows,
                                        int w, int h, boolean png) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(png ? 262144 : 65536);
        r.preview(offset, cols, rows, w, h, png, out);
        return out.toByteArray();
    }

    private static byte[] renderWallpaper(Renderer r, int w, int h, boolean lock, boolean png) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(65536);
        r.wallpaper(w, h, lock, png, out);
        return out.toByteArray();
    }

    private static File tempZip(File tempDir, String tag) throws IOException {
        return tempDir == null
                ? File.createTempFile("toast-" + tag + "-", ".zip")
                : File.createTempFile("toast-" + tag + "-", ".zip", tempDir);
    }

    private static boolean flushIconBatch(ThemeZip z, Format format,
                                          List<Map.Entry<String, String>> pending,
                                          List<String> batchKeys, Renderer renderer,
                                          ByteArrayOutputStream buffer, StringBuilder index,
                                          Map<String, String> colorKeyToFile,
                                          long iconByteCap, BooleanSupplier cancelled,
                                          int[] counters) throws IOException {
        if (pending.isEmpty()) return false;
        if (!batchKeys.isEmpty()) {
            renderer.prepareBatch(batchKeys);
        }
        boolean hitByteLimit = false;
        for (Map.Entry<String, String> item : pending) {
            if (cancelled != null && cancelled.getAsBoolean()) {
                throw new InterruptedIOException("已取消导出");
            }
            if (hitByteLimit) {
                counters[2]++;
                continue;
            }
            String itemName = item.getKey();
            String drawableKey = item.getValue();
            if (format == Format.COLOR) {
                String sharedFile = colorKeyToFile.get(drawableKey);
                if (sharedFile != null) {
                    index.append("  <icon name=\"").append(sharedFile).append("\" package=\"").append(itemName).append("\"/>\n");
                    counters[0]++;
                    continue;
                }
            }
            String file = format == Format.COLOR ? "icon_" + (colorKeyToFile.size() + 1) + ".png" : itemName + ".png";
            String path = format.prefix + file;
            buffer.reset();
            renderer.icon(drawableKey, buffer);
            byte[] png = buffer.toByteArray();
            if (png.length == 0) {
                continue;
            }
            long projected = z.size() + png.length + 128L + path.getBytes(StandardCharsets.UTF_8).length * 2L;
            if (iconByteCap != Long.MAX_VALUE && projected > iconByteCap) {
                hitByteLimit = true;
                counters[2]++;
                continue;
            }
            if (!z.putBytes(path, png, false)) {
                hitByteLimit = true;
                counters[2]++;
                continue;
            }
            if (format == Format.COLOR) {
                colorKeyToFile.put(drawableKey, file);
                index.append("  <icon name=\"").append(file).append("\" package=\"").append(itemName).append("\"/>\n");
            }
            counters[0]++;
        }
        pending.clear();
        batchKeys.clear();
        return hitByteLimit;
    }

    private static int[] writeIcons(ThemeZip z, Format format, Map<String, String> icons,
                                    Renderer renderer, long maxArchiveBytes,
                                    BooleanSupplier cancelled, boolean useDynamicIcon,
                                    boolean legacyMiuiTransform,
                                    Set<String> protectedPackagesLower) throws IOException {
        int maxIcons = format.maxIcons();
        long xmlReserve = format == Format.COLOR
                ? Math.min(2L * MIB, 65536L + icons.size() * 128L)
                : format == Format.MTZ ? 4096L : 0L;
        long iconByteCap = maxArchiveBytes == Long.MAX_VALUE
                ? Long.MAX_VALUE
                : Math.max(0L, maxArchiveBytes - xmlReserve);
        Set<String> seenLower = new HashSet<>();
        Map<String, String> colorKeyToFile = format == Format.COLOR ? new HashMap<>() : null;
        StringBuilder index = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<iconinfo>\n");
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(32768);
        int[] counters = new int[4]; // written, caseSkipped, limitSkipped, sdkSkipped
        List<String> sdkSkippedSamples = new ArrayList<>(5);
        boolean hitLimit = false;
        List<Map.Entry<String, String>> pending = new ArrayList<>(12);
        List<String> batchKeys = new ArrayList<>(12);
        for (Map.Entry<String, String> entry : icons.entrySet()) {
            if (cancelled != null && cancelled.getAsBoolean()) {
                throw new InterruptedIOException("已取消导出");
            }
            String name = entry.getKey();
            if (!VALID_NAME.matcher(name).matches()) {
                throw new IOException("无法使用此包名导出主题");
            }
            String lower = name.toLowerCase(Locale.ROOT);
            boolean isProtectedPkg = protectedPackagesLower != null && protectedPackagesLower.contains(lower);
            if (!isProtectedPkg && PackMapping.isSharedSdkActivityName(name)) {
                counters[3]++;
                if (sdkSkippedSamples.size() < 5) {
                    sdkSkippedSamples.add(name);
                }
                continue;
            }
            if (hitLimit || counters[0] + pending.size() >= maxIcons) {
                hitLimit = true;
                counters[2]++;
                continue;
            }
            if (!seenLower.add(lower)) {
                counters[1]++;
                continue;
            }
            pending.add(entry);
            if (colorKeyToFile == null || !colorKeyToFile.containsKey(entry.getValue())) {
                batchKeys.add(entry.getValue());
            }
            if (pending.size() >= 12) {
                hitLimit = flushIconBatch(z, format, pending, batchKeys, renderer, buffer, index,
                        colorKeyToFile, iconByteCap, cancelled, counters);
            }
        }
        if (!pending.isEmpty()) {
            if (hitLimit && counters[0] >= maxIcons) {
                counters[2] += pending.size();
                pending.clear();
                batchKeys.clear();
            } else {
                flushIconBatch(z, format, pending, batchKeys, renderer, buffer, index,
                        colorKeyToFile, iconByteCap, cancelled, counters);
            }
        }
        if (counters[3] > 0) {
            java.util.logging.Logger.getLogger(ThemeArchive.class.getName()).warning(
                    "ThemeArchive.writeIcons 拦截了 " + counters[3] + " 个共享 SDK/模板条目（示例: "
                            + String.join(", ", sdkSkippedSamples) + "）");
        }
        if (format == Format.COLOR) {
            requirePutBytes(z, "allApps.xml", index.append("</iconinfo>\n").toString().getBytes(StandardCharsets.UTF_8), true);
            writeStaticMaskLayers(z, renderer, format.canvas(), "res/drawable-xxhdpi/", "icon_mask.png", "icon_bg.png", "icon_border.png");
        } else if (format == Format.MTZ || format == Format.MAGISK) {
            requirePutBytes(z, "transform_config.xml",
                    ThemeDynamicIcons.transformConfig(useDynamicIcon, legacyMiuiTransform).getBytes(StandardCharsets.UTF_8), true);
            writeStaticMaskLayers(z, renderer, format.canvas(), "res/drawable-xxhdpi/", "icon_mask.png", "icon_pattern.png", "icon_background.png", "icon_border.png");
        } else if (format == Format.HWT || format == Format.HNT) {
            writeStaticMaskLayers(z, renderer, format.canvas(), "", "icon_mask.png", "icon_background.png", null, "icon_border.png");
        }
        return counters;
    }

    private static void writeStaticMaskLayers(ThemeZip z, Renderer renderer, int size,
                                              String prefix, String maskName, String backName, String uponName) throws IOException {
        writeStaticMaskLayers(z, renderer, size, prefix, maskName, backName, null, uponName);
    }

    private static void writeStaticMaskLayers(ThemeZip z, Renderer renderer, int size,
                                              String prefix, String maskName, String backName, String backAliasName,
                                              String uponName) throws IOException {
        byte[] maskBytes = renderer.renderUnadaptedMaskAsset("mask", size);
        if (maskBytes != null && maskBytes.length > 0) {
            z.putBytes(prefix + maskName, maskBytes, false);
        }
        byte[] backBytes = renderer.renderUnadaptedMaskAsset("back", size);
        if (backBytes != null && backBytes.length > 0) {
            z.putBytes(prefix + backName, backBytes, false);
            if (backAliasName != null && !backAliasName.isEmpty() && !backAliasName.equals(backName)) {
                z.putBytes(prefix + backAliasName, backBytes, false);
            }
        }
        byte[] uponBytes = renderer.renderUnadaptedMaskAsset("upon", size);
        if (uponBytes != null && uponBytes.length > 0) {
            z.putBytes(prefix + uponName, uponBytes, false);
        }
    }

    private static void requirePutBytes(ThemeZip z, String path, byte[] data, boolean compress) throws IOException {
        if (!z.putBytes(path, data, compress)) {
            throw new IOException("主题包容量已达厂商上限，无法写入核心配置文件：" + path);
        }
    }

    public static void write(OutputStream destination, Format format, String name, String author,
                             String version, Map<String, String> icons, Renderer renderer) throws IOException {
        write(destination, format, name, defaultAscii(name, version), author, version,
                DEFAULT_COLOR_EDITOR_VERSION, icons, renderer, null);
    }

    public static Result write(OutputStream destination, Format format, String name, String asciiTitle,
                               String author, String version, Map<String, String> icons,
                               Renderer renderer, File tempDir) throws IOException {
        return write(destination, format, name, asciiTitle, author, version,
                DEFAULT_COLOR_EDITOR_VERSION, icons, renderer, tempDir);
    }

    public static Result write(OutputStream destination, Format format, String name, String asciiTitle,
                               String author, String version, String colorEditorVersion, Map<String, String> icons,
                               Renderer renderer, File tempDir) throws IOException {
        return write(destination, format, name, asciiTitle, author, version,
                colorEditorVersion, icons, renderer, tempDir, null);
    }

    public static Result write(OutputStream destination, Format format, String name, String asciiTitle,
                               String author, String version, String colorEditorVersion, Map<String, String> icons,
                               Renderer renderer, File tempDir, BooleanSupplier cancelled) throws IOException {
        return write(destination, format, name, asciiTitle, author, version,
                colorEditorVersion, icons, renderer, tempDir, cancelled, true);
    }

    public static Result write(OutputStream destination, Format format, String name, String asciiTitle,
                               String author, String version, String colorEditorVersion, Map<String, String> icons,
                               Renderer renderer, File tempDir, BooleanSupplier cancelled,
                               boolean includeDynamicIcons) throws IOException {
        return write(destination, format, name, asciiTitle, author, version,
                colorEditorVersion, icons, renderer, tempDir, cancelled, includeDynamicIcons, false);
    }

    public static Result write(OutputStream destination, Format format, String name, String asciiTitle,
                               String author, String version, String colorEditorVersion, Map<String, String> icons,
                               Renderer renderer, File tempDir, BooleanSupplier cancelled,
                               boolean includeDynamicIcons, boolean fullTheme) throws IOException {
        return write(destination, format, name, asciiTitle, author, version,
                colorEditorVersion, icons, renderer, tempDir, cancelled, includeDynamicIcons, fullTheme, false);
    }

    public static Result write(OutputStream destination, Format format, String name, String asciiTitle,
                               String author, String version, String colorEditorVersion, Map<String, String> icons,
                               Renderer renderer, File tempDir, BooleanSupplier cancelled,
                               boolean includeDynamicIcons, boolean fullTheme,
                               boolean legacySw360NpTc) throws IOException {
        return write(destination, format, name, asciiTitle, author, version,
                colorEditorVersion, icons, renderer, tempDir, cancelled,
                includeDynamicIcons, fullTheme, legacySw360NpTc, false);
    }

    public static Result write(OutputStream destination, Format format, String name, String asciiTitle,
                               String author, String version, String colorEditorVersion, Map<String, String> icons,
                               Renderer renderer, File tempDir, BooleanSupplier cancelled,
                               boolean includeDynamicIcons, boolean fullTheme,
                               boolean legacySw360NpTc, boolean legacyMiuiTransform) throws IOException {
        return write(destination, format, name, asciiTitle, author, version,
                colorEditorVersion, icons, renderer, tempDir, cancelled,
                includeDynamicIcons, fullTheme, legacySw360NpTc, legacyMiuiTransform, true);
    }

    public static Result write(OutputStream destination, Format format, String name, String asciiTitle,
                               String author, String version, String colorEditorVersion, Map<String, String> icons,
                               Renderer renderer, File tempDir, BooleanSupplier cancelled,
                               boolean includeDynamicIcons, boolean fullTheme,
                               boolean legacySw360NpTc, boolean legacyMiuiTransform,
                               boolean vivoLegacy1x1ClockHands) throws IOException {
        return write(destination, format, name, asciiTitle, author, version,
                colorEditorVersion, icons, renderer, tempDir, cancelled,
                includeDynamicIcons, fullTheme, legacySw360NpTc, legacyMiuiTransform,
                vivoLegacy1x1ClockHands, 0);
    }

    public static Result write(OutputStream destination, Format format, String name, String asciiTitle,
                               String author, String version, String colorEditorVersion, Map<String, String> icons,
                               Renderer renderer, File tempDir, BooleanSupplier cancelled,
                               boolean includeDynamicIcons, boolean fullTheme,
                               boolean legacySw360NpTc, boolean legacyMiuiTransform,
                               boolean vivoLegacy1x1ClockHands, int miuiUiVersion) throws IOException {
        return write(destination, format, name, asciiTitle, author, version,
                colorEditorVersion, icons, renderer, tempDir, cancelled,
                includeDynamicIcons, fullTheme, legacySw360NpTc, legacyMiuiTransform,
                vivoLegacy1x1ClockHands, miuiUiVersion, null);
    }

    public static Result write(OutputStream destination, Format format, String name, String asciiTitle,
                               String author, String version, String colorEditorVersion, Map<String, String> icons,
                               Renderer renderer, File tempDir, BooleanSupplier cancelled,
                               boolean includeDynamicIcons, boolean fullTheme,
                               boolean legacySw360NpTc, boolean legacyMiuiTransform,
                               boolean vivoLegacy1x1ClockHands, int miuiUiVersion,
                               Set<String> protectedPackages) throws IOException {
        return write(destination, format, name, asciiTitle, author, version,
                colorEditorVersion, icons, renderer, tempDir, cancelled,
                includeDynamicIcons, fullTheme, legacySw360NpTc, legacyMiuiTransform,
                vivoLegacy1x1ClockHands, miuiUiVersion, protectedPackages, null);
    }

    public static Result write(OutputStream destination, Format format, String name, String asciiTitle,
                               String author, String version, String colorEditorVersion, Map<String, String> icons,
                               Renderer renderer, File tempDir, BooleanSupplier cancelled,
                               boolean includeDynamicIcons, boolean fullTheme,
                               boolean legacySw360NpTc, boolean legacyMiuiTransform,
                               boolean vivoLegacy1x1ClockHands, int miuiUiVersion,
                               Set<String> protectedPackages, String themeIdKey) throws IOException {
        return write(destination, format, name, asciiTitle, author, version,
                colorEditorVersion, icons, renderer, tempDir, cancelled,
                includeDynamicIcons, fullTheme, legacySw360NpTc, legacyMiuiTransform,
                vivoLegacy1x1ClockHands, miuiUiVersion, protectedPackages, themeIdKey, null);
    }

    public static Result write(OutputStream destination, Format format, String name, String asciiTitle,
                               String author, String version, String colorEditorVersion, Map<String, String> icons,
                               Renderer renderer, File tempDir, BooleanSupplier cancelled,
                               boolean includeDynamicIcons, boolean fullTheme,
                               boolean legacySw360NpTc, boolean legacyMiuiTransform,
                               boolean vivoLegacy1x1ClockHands, int miuiUiVersion,
                               Set<String> protectedPackages, String themeIdKey,
                               Set<String> excludedIconKeys) throws IOException {
        int resolvedUi = miuiUiVersion > 0 ? miuiUiVersion : (legacyMiuiTransform ? 14 : 15);
        boolean resolvedLegacyMiui = resolvedUi < 15;
        if (icons.isEmpty()) {
            throw new IOException("没有可导出的图标，请手选图标或切换到完整图库");
        }
        Set<String> protectedLower = null;
        if (protectedPackages != null && !protectedPackages.isEmpty()) {
            protectedLower = new HashSet<>(protectedPackages.size() * 2 + 1);
            for (String pkg : protectedPackages) {
                if (pkg != null && !pkg.isEmpty()) {
                    protectedLower.add(pkg.toLowerCase(Locale.ROOT));
                }
            }
        }
        String safeAscii = (asciiTitle == null || asciiTitle.trim().isEmpty())
                ? defaultAscii(name, version) : asciiTitle.trim();
        boolean useFullTheme = fullTheme && !format.magisk() && format != Format.ZIP
                && renderer.hasFullThemeAsset(ThemeFullPack.META_PATH);
        int fullModules = 0;
        File iconsTmp = null;
        File wallTmp = null;
        ThemeZip outer = new ThemeZip(destination);
        outer.setCancelled(cancelled);
        try {
            outer.setLimits(Integer.MAX_VALUE, format.maxBytes());
            Map<String, String> effectiveIcons = expandAliases(format, icons, excludedIconKeys);
            int[] stats = null;
            int dynamicWritten = 0;
            if (format.vivo()) {
                // BBKTheme y3.java sniffs ZIP entries in order and stops at the first matching prefix;
                // emit description.xml and icons/ BEFORE lockscreen/system modules so type is always 1.
                requirePutBytes(outer, "description.xml",
                        metadata(format, name, safeAscii, author, version, colorEditorVersion, useFullTheme, resolvedLegacyMiui, resolvedUi, themeIdKey).getBytes(StandardCharsets.UTF_8), true);
                long iconReserve = useFullTheme ? 24L * MIB : 4L * MIB;
                long iconCap = format.maxBytes() == Long.MAX_VALUE
                        ? Long.MAX_VALUE
                        : Math.max(0L, format.maxBytes() - iconReserve);
                if (includeDynamicIcons) {
                    dynamicWritten = ThemeDynamicIcons.writeVivoDynamic(
                            outer, format, renderer, cancelled, vivoLegacy1x1ClockHands);
                }
                stats = writeIcons(outer, format, effectiveIcons, renderer, iconCap, cancelled, false, legacyMiuiTransform, protectedLower);
                if (stats[0] == 0) {
                    throw new IOException("没有可导出的图标，请手选图标或切换到仅本机应用");
                }
                if (useFullTheme) {
                    FullThemeMeta meta = FullThemeMeta.parse(renderer.readFullThemeMeta());
                    fullModules = ThemeFullPack.writeFullShell(
                            outer, format, meta, renderer, includeDynamicIcons, tempDir, cancelled,
                            legacySw360NpTc, colorEditorVersion);
                } else {
                    byte[] lockWall = renderWallpaper(renderer, 1080, 2376, true, false);
                    requirePutBytes(outer, "wallpaper/default_wallpaper.jpg",
                            renderWallpaper(renderer, 1080, 2376, false, false), false);
                    requirePutBytes(outer, "wallpaper/default_lock_wallpaper.jpg", lockWall, false);
                    byte[] rawThemeMeta = renderer.readFullThemeMeta();
                    byte[] iconSizeXml;
                    byte[] iconSizeXxxhdpiXml;
                    if (rawThemeMeta != null && rawThemeMeta.length > 0) {
                        FullThemeMeta meta = FullThemeMeta.parse(rawThemeMeta);
                        iconSizeXml = ThemeFullPack.vivoIconSizeXml(meta, false).getBytes(StandardCharsets.UTF_8);
                        iconSizeXxxhdpiXml = ThemeFullPack.vivoIconSizeXml(meta, true).getBytes(StandardCharsets.UTF_8);
                    } else {
                        iconSizeXml = VIVO_ICONSIZE.getBytes(StandardCharsets.UTF_8);
                        iconSizeXxxhdpiXml = VIVO_ICONSIZE_XXXHDPI.getBytes(StandardCharsets.UTF_8);
                    }
                    requirePutBytes(outer, "launcher/iconsize.xml", iconSizeXml, true);
                    requirePutBytes(outer, "launcher/xxxhdpi/iconsize.xml", iconSizeXxxhdpiXml, true);
                    byte[] customMask = renderer.renderUnadaptedMaskAsset("mask", 168);
                    requirePutBytes(outer, "launcher/icon_mask.png",
                            customMask != null && customMask.length > 0 ? customMask : ThemeFullPack.fallbackMask168(), false);
                    byte[] customBack = renderer.renderUnadaptedMaskAsset("back", 240);
                    if (customBack != null && customBack.length > 0) {
                        requirePutBytes(outer, "launcher/icon_bg_default.png", customBack, false);
                        requirePutBytes(outer, "launcher/icon_bg_one.png", customBack, false);
                        requirePutBytes(outer, "launcher/icon_pattern.png", customBack, false);
                    }
                    byte[] customUpon = renderer.renderUnadaptedMaskAsset("upon", 240);
                    if (customUpon != null && customUpon.length > 0) {
                        requirePutBytes(outer, "launcher/icon_cover.png", customUpon, false);
                    }
                    for (Map.Entry<String, byte[]> cf : ThemeFullPack.vivoCloneFlagFiles(renderer).entrySet()) {
                        requirePutBytes(outer, cf.getKey(), cf.getValue(), false);
                    }
                    requirePutBytes(outer, "preview/preview_launcher_0.jpg",
                            renderPreview(renderer, 0, 4, 8, 1080, 2376, false), false);
                    requirePutBytes(outer, "preview/preview_lockscreen_0.jpg", lockWall, false);
                    byte[] fullPng = renderPreview(renderer, 0, 4, 8, 360, 792, true);
                    requirePutBytes(outer, "preview/preview_launcher_1.png", fullPng, false);
                    requirePutBytes(outer, "thumb/thumb_0.png", fullPng, false);
                    requirePutBytes(outer, "thumbnail.png", renderPreview(renderer, 0, 3, 4, 300, 400, true), false);
                }
            } else if (useFullTheme) {
                FullThemeMeta meta = FullThemeMeta.parse(renderer.readFullThemeMeta());
                if (format == Format.COLOR) {
                    requirePutBytes(outer, "themeInfo.xml",
                            metadata(format, name, safeAscii, author, version, colorEditorVersion, true, resolvedLegacyMiui, resolvedUi, themeIdKey).getBytes(StandardCharsets.UTF_8), true);
                } else {
                    requirePutBytes(outer, "description.xml",
                            metadata(format, name, safeAscii, author, version, colorEditorVersion, true, resolvedLegacyMiui, resolvedUi, themeIdKey).getBytes(StandardCharsets.UTF_8), true);
                }
                fullModules = ThemeFullPack.writeFullShell(
                        outer, format, meta, renderer, includeDynamicIcons, tempDir, cancelled,
                        legacySw360NpTc, colorEditorVersion);
            } else if (format == Format.HWT || format == Format.HNT) {
                byte[] lockWall = renderWallpaper(renderer, 1080, 2160, true, false);
                requirePutBytes(outer, "wallpaper/home_wallpaper_0.jpg", renderWallpaper(renderer, 2160, 2160, false, false), false);
                requirePutBytes(outer, "wallpaper/unlock_wallpaper_0.jpg", lockWall, false);
                requirePutBytes(outer, "unlock/theme.xml",
                        (format == Format.HNT ? HONOR_UNLOCK : HUAWEI_UNLOCK).getBytes(StandardCharsets.UTF_8), true);
                requirePutBytes(outer, "preview/cover.jpg", renderPreview(renderer, 0, 3, 5, 1080, 1920, false), false);
                requirePutBytes(outer, "preview/icon_small.jpg",
                        renderPreview(renderer, 0, 3, 2, 510, format == Format.HWT ? 340 : 345, false), false);
                requirePutBytes(outer, "preview/icon_small_1.jpg", renderPreview(renderer, 0, 2, 2, 640, 640, false), false);
                requirePutBytes(outer, "preview/preview_icons_0.jpg", renderPreview(renderer, 0, 4, 8, 1080, 2160, false), false);
                requirePutBytes(outer, "preview/preview_icons_1.jpg", renderPreview(renderer, 32, 4, 8, 1080, 2160, false), false);
                requirePutBytes(outer, "preview/preview_unlock_0.jpg", lockWall, false);
                requirePutBytes(outer, "preview/preview_widget_0.jpg", renderPreview(renderer, 0, 4, 6, 1080, 2160, false), false);
                requirePutBytes(outer, "preview/preview_widget_1.jpg", renderPreview(renderer, 24, 4, 6, 1080, 2160, false), false);
                if (format == Format.HWT) {
                    requirePutBytes(outer, "preview-tablet/cover_land.jpg", renderPreview(renderer, 0, 6, 3, 1920, 1080, false), false);
                    requirePutBytes(outer, "preview-tablet/preview_land_icons_0.jpg", renderPreview(renderer, 0, 6, 3, 2160, 1080, false), false);
                    requirePutBytes(outer, "preview-tablet/preview_land_unlock_0.jpg", renderWallpaper(renderer, 2160, 1080, true, false), false);
                    requirePutBytes(outer, "preview-tablet/preview_land_widget_0.jpg", renderPreview(renderer, 24, 6, 3, 2160, 1080, false), false);
                } else {
                    requirePutBytes(outer, "preview/preview_land_icons_0.jpg", renderPreview(renderer, 0, 6, 4, 2560, 1600, false), false);
                    requirePutBytes(outer, "preview/preview_land_unlock_0.jpg", renderWallpaper(renderer, 2560, 1600, true, false), false);
                    requirePutBytes(outer, "preview/preview_land_widget_0.jpg", renderPreview(renderer, 24, 6, 4, 2560, 1600, false), false);
                }
                requirePutBytes(outer, "description.xml",
                        metadata(format, name, safeAscii, author, version, colorEditorVersion, false, false, 0, themeIdKey).getBytes(StandardCharsets.UTF_8), true);
            } else if (format == Format.COLOR) {
                requirePutBytes(outer, "themeInfo.xml",
                        metadata(format, name, safeAscii, author, version, colorEditorVersion, false, false, 0, themeIdKey).getBytes(StandardCharsets.UTF_8), true);
                wallTmp = tempZip(tempDir, "wall");
                CRC32 wallCrc = new CRC32();
                CheckedOutputStream wallChecked = new CheckedOutputStream(
                        new BufferedOutputStream(new FileOutputStream(wallTmp), 65536), wallCrc);
                ThemeZip wz = new ThemeZip(wallChecked);
                wz.setCancelled(cancelled);
                try {
                    requirePutBytes(wz, "res/drawable-xxhdpi/oppo_default_wallpaper.jpg",
                            renderWallpaper(renderer, 1080, 2400, false, false), false);
                    requirePutBytes(wz, "res/drawable-xxhdpi/oppo_default_keyguard_wallpaper.jpg",
                            renderWallpaper(renderer, 1080, 2400, true, false), false);
                    wz.finish();
                } catch (Throwable t) {
                    wz.abort();
                    throw t;
                } finally {
                    wz.close();
                }
                if (!outer.putFileWithCrc("wallpaper", wallTmp, wallCrc.getValue(), wallTmp.length(), false)) {
                    throw new IOException("主题包容量已达厂商上限，无法写入核心文件：wallpaper");
                }
                requirePutBytes(outer, "picture/res/drawable-xxhdpi/preview_lock.png",
                        renderWallpaper(renderer, 1080, 2400, true, true), false);
                requirePutBytes(outer, "picture/res/drawable-xxhdpi/preview_menu.png",
                        renderPreview(renderer, 0, 4, 8, 1080, 2400, true), false);
                requirePutBytes(outer, "picture/res/drawable-xxhdpi/preview_third.png",
                        renderPreview(renderer, 32, 4, 8, 1080, 2400, true), false);
                requirePutBytes(outer, "picture/res/drawable-xxhdpi/thumbnail.png",
                        renderPreview(renderer, 0, 3, 4, 540, 720, true), false);
            } else if (format == Format.MTZ) {
                byte[] lockWall = renderWallpaper(renderer, 1080, 2400, true, false);
                byte[] preview0 = renderPreview(renderer, 0, 4, 8, 1080, 2400, false);
                requirePutBytes(outer, "description.xml",
                        metadata(format, name, safeAscii, author, version, colorEditorVersion, false, resolvedLegacyMiui, resolvedUi, themeIdKey).getBytes(StandardCharsets.UTF_8), true);
                requirePutBytes(outer, "wallpaper/default_wallpaper.jpg",
                        renderWallpaper(renderer, 1080, 2400, false, false), false);
                requirePutBytes(outer, "wallpaper/default_lock_wallpaper.jpg", lockWall, false);
                requirePutBytes(outer, "preview/preview_icons_0.jpg", preview0, false);
                requirePutBytes(outer, "preview/preview_launcher_0.jpg", preview0, false);
                requirePutBytes(outer, "preview/en_US_icons_0.jpg", preview0, false);
                requirePutBytes(outer, "preview/en_US_launcher_0.jpg", preview0, false);
                requirePutBytes(outer, "preview/preview_lockscreen_0.jpg", lockWall, false);
                requirePutBytes(outer, "com.miui.home", EMPTY_ZIP, false);
            } else if (format.magisk()) {
                requirePutBytes(outer, "META-INF/com/google/android/updater-script",
                        MAGISK_UPDATER_SCRIPT.getBytes(StandardCharsets.UTF_8), true);
                requirePutBytes(outer, "META-INF/com/google/android/update-binary",
                        MAGISK_UPDATE_BINARY.getBytes(StandardCharsets.UTF_8), true);
                requirePutBytes(outer, "module.prop",
                        moduleProp(name, safeAscii, author, version).getBytes(StandardCharsets.UTF_8), true);
                requirePutBytes(outer, "customize.sh",
                        MAGISK_CUSTOMIZE.getBytes(StandardCharsets.UTF_8), true);
                requirePutBytes(outer, "post-fs-data.sh",
                        MAGISK_POST_FS_DATA.getBytes(StandardCharsets.UTF_8), true);
                requirePutBytes(outer, "service.sh",
                        MAGISK_SERVICE.getBytes(StandardCharsets.UTF_8), true);
                requirePutBytes(outer, "uninstall.sh",
                        MAGISK_UNINSTALL.getBytes(StandardCharsets.UTF_8), true);
            }

            if (stats != null) {
                // Already written above for format.vivo()
            } else if (format.nested()) {
                boolean launcherWritten = false;
                if (!useFullTheme && includeDynamicIcons && (format == Format.HWT || format == Format.HNT)) {
                    launcherWritten = ThemeDynamicIcons.writeOuterLauncherModule(outer, format, renderer, tempDir, cancelled);
                }
                long remaining = format.maxBytes() == Long.MAX_VALUE
                        ? Long.MAX_VALUE
                        : Math.max(0L, format.maxBytes() - outer.size() - 65536L);
                iconsTmp = tempZip(tempDir, "icons");
                CRC32 iconsCrc = new CRC32();
                CheckedOutputStream iconsChecked = new CheckedOutputStream(
                        new BufferedOutputStream(new FileOutputStream(iconsTmp), 65536), iconsCrc);
                ThemeZip inner = new ThemeZip(iconsChecked);
                inner.setCancelled(cancelled);
                boolean needDeferredLauncher = false;
                try {
                    inner.setLimits(Integer.MAX_VALUE, remaining);
                    if (includeDynamicIcons) {
                        ThemeDynamicIcons.Outcome outcome =
                                ThemeDynamicIcons.writeInnerDynamic(
                                        inner, format, renderer, cancelled, vivoLegacy1x1ClockHands);
                        dynamicWritten = outcome.groupsWritten;
                        needDeferredLauncher = outcome.needsHuaweiHonorLauncher;
                    }
                    stats = writeIcons(inner, format, effectiveIcons, renderer, remaining, cancelled, dynamicWritten > 0, resolvedLegacyMiui, protectedLower);
                    if (stats[0] == 0) {
                        throw new IOException("没有可导出的图标，请手选图标或切换到仅本机应用");
                    }
                    if (format == Format.HWT) {
                        FullThemeMeta folderMeta = useFullTheme
                                ? FullThemeMeta.parse(renderer.readFullThemeMeta()) : null;
                        requirePutBytes(inner, "icon_stack_largefolder_background.png",
                                ThemeFullHuaweiHonor.renderLargeFolderPlate(folderMeta), false);
                    }
                    inner.finish();
                } catch (Throwable t) {
                    inner.abort();
                    throw t;
                } finally {
                    inner.close();
                }
                if (!useFullTheme && includeDynamicIcons && needDeferredLauncher && !launcherWritten
                        && (format == Format.HWT || format == Format.HNT)) {
                    ThemeDynamicIcons.writeOuterLauncherModule(outer, format, renderer, tempDir, cancelled);
                }
                if (!outer.putFileWithCrc("icons", iconsTmp, iconsCrc.getValue(), iconsTmp.length(), false)) {
                    throw new IOException("导出主题包超过厂商单包容量上限，请选择「仅本机应用」重试");
                }
            } else {
                stats = writeIcons(outer, format, effectiveIcons, renderer, format.maxBytes(), cancelled, false, resolvedLegacyMiui, protectedLower);
                if (stats[0] == 0) {
                    throw new IOException("没有可导出的图标，请手选图标或切换到仅本机应用");
                }
            }
            outer.finish();
            return new Result(stats[0], stats[1], stats[2], outer.size(), dynamicWritten, fullModules, stats[3]);
        } catch (Throwable t) {
            outer.abort();
            throw t;
        } finally {
            if (iconsTmp != null) iconsTmp.delete();
            if (wallTmp != null) wallTmp.delete();
            outer.close();
        }
    }
}
