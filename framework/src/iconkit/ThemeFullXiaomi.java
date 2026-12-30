package iconkit;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.zip.CRC32;
import java.util.zip.CheckedOutputStream;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** Official Xiaomi MIUI / HyperOS (.mtz) full-theme module writer matching theme_full_xiaomi.py. */
final class ThemeFullXiaomi {
    private static final int WALL_W = 1440;
    private static final int WALL_H = 3200;
    private static final int PREVIEW_W = 1080;
    private static final int PREVIEW_H = 2400;

    private static final String DAY_DIR = "res/drawable-xxhdpi/";
    private static final String NIGHT_DIR = "nightmode/res/drawable-xxhdpi/";

    private static final Set<String> ANDROID_PKG_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "system_neutral1_900",
            "system_neutral2_700",
            "system_neutral2_500",
            "system_neutral1_200",
            "system_neutral1_50",
            "system_accent1_600",
            "system_outline_light",
            "system_surface_container_light",
            "system_surface_bright_light",
            "system_on_surface_light",
            "system_surface_container_high_light",
            "system_surface_container_highest_light",
            "system_on_surface_variant_light",
            "primary_text_default_material_light",
            "notification_default_color_light",
            "materialColorPrimary",
            "materialColorOnSurface",
            "materialColorOnSurfaceVariant",
            "notification_time_color",
            "notification_progress_horizontal_bg_color",
            "notification_progress_horizontal_progress_color"
    )));

    private static final String[][] MIUI_SETTINGS_ICONS = new String[][]{
            // Existing 14 group icons (84x84)
            {"theme/settings/wifi.png", "ic_wifi_settings.png", "84"},
            {"theme/settings/bt.png", "ic_bluetooth_settings.png", "84"},
            {"theme/settings/display.png", "ic_display_settings.png", "84"},
            {"theme/settings/sound.png", "ic_sound_settings.png", "84"},
            {"theme/settings/battery.png", "ic_battery_settings.png", "84"},
            {"theme/settings/security.png", "ic_security_settings_settings.png", "84"},
            {"theme/settings/storage.png", "ic_storage_settings.png", "84"},
            {"theme/settings/about.png", "ic_about_settings.png", "84"},
            {"theme/settings/accounts.png", "ic_account_settings.png", "84"},
            {"theme/settings/accessibility.png", "ic_accessibility_settings.png", "84"},
            {"theme/settings/aod.png", "ic_aod_settings.png", "84"},
            {"theme/settings/finger_face.png", "ic_password_settings.png", "84"},
            {"theme/settings/update.png", "ic_system_update_settings.png", "84"},
            {"theme/settings/game.png", "ic_game_settings.png", "84"},
            // Device specs ("全部参数与信息") & 84x84 secondary settings icons
            {"theme/settings/battery.png", "device_description_battery.png", "84"},
            {"theme/camera_packet_icon.png", "device_description_camera.png", "84"},
            {"theme/settings/fan.png", "device_description_cpu.png", "84"},
            {"theme/settings/about.png", "device_description_model.png", "84"},
            {"theme/settings/storage.png", "device_description_ram.png", "84"},
            {"theme/settings/display.png", "device_description_resolution.png", "84"},
            {"theme/settings/display.png", "device_description_screen.png", "84"},
            {"theme/settings/fan.png", "ic_cooling_fan.png", "84"},
            {"theme/settings/aod.png", "healthy_use_device_icon.png", "84"},
            {"theme/settings/accessibility.png", "ic_accessibility_function.png", "84"},
            {"theme/settings/accessibility.png", "ic_accessibility_generic.png", "84"},
            {"theme/settings/bt.png", "ic_device_connection.png", "84"},
            {"theme/settings/security.png", "ic_privacy_protection.png", "84"},
            {"theme/settings/display.png", "ic_tablet_screen_settings.png", "84"},
            // HyperOS main & extended settings icons (104x104)
            {"theme/settings/display.png", "com_android_thememanager.png", "104"},
            {"theme/settings/aod.png", "dynamic_item_icon.png", "104"},
            {"theme/settings/finger_face.png", "flip_lock_screen_icon_new.png", "104"},
            {"theme/settings/aod.png", "ic_app_timer.png", "104"},
            {"theme/settings/about.png", "ic_bugreport_settings.png", "104"},
            {"theme/settings/update.png", "ic_enhanced.png", "104"},
            {"theme/settings/jovi.png", "ic_hyper_ai.png", "104"},
            {"theme/settings/bt.png", "ic_interconnection.png", "104"},
            {"theme/settings/accessibility.png", "ic_minors_control.png", "104"},
            {"theme/settings/display.png", "ic_miui_home_settings.png", "104"},
            {"theme/settings/about.png", "ic_my_device.png", "104"},
            {"theme/settings/sound.png", "ic_notification_center.png", "104"},
            {"theme/settings/about.png", "ic_other_advanced_settings.png", "104"},
            {"theme/settings/wifi.png", "ic_portable_wlan_hotspot_settings.png", "104"},
            {"theme/settings/aod.png", "ic_rear_display.png", "104"},
            {"theme/settings/security.png", "ic_security_center_settings.png", "104"},
            {"theme/settings/wifi.png", "ic_settings_dualsim.png", "104"},
            {"theme/settings/wifi.png", "ic_settings_satellite.png", "104"},
            {"theme/settings/aod.png", "ic_sub_screen.png", "104"},
            {"theme/settings/storage.png", "ic_system_app_settings.png", "104"},
            {"theme/settings/finger_face.png", "ic_unlock_set_settings.png", "104"},
            {"theme/settings/accessibility.png", "ic_user_guide.png", "104"},
            {"theme/settings/accounts.png", "ic_vip_service_settings.png", "104"},
            {"theme/settings/security.png", "ic_vpn.png", "104"},
            {"theme/settings/accounts.png", "wallet_icon.png", "104"},
            {"theme/settings/jovi.png", "xiaoai.png", "104"},
            // MIX Flip outer-screen settings icons (v17, 84x84)
            {"theme/settings/display.png", "flip_application_icon_new.png", "84"},
            {"theme/settings/aod.png", "flip_close_lid_icon_new.png", "84"},
            {"theme/settings/sound.png", "flip_dial_icon_new.png", "84"},
            {"theme/settings/wifi.png", "flip_quick_switch_icon_new.png", "84"},
            {"theme/settings/display.png", "flip_wallpaper_icon_new.png", "84"},
    };

    private static final String[][] MIUI_FM_ICONS = new String[][]{
            {"folder", "ic_category_folder.png"},
            {"download", "ic_category_download.png"},
            {"doc", "ic_category_doc.png"},
            {"pdf", "ic_category_pdf.png"},
            {"xls", "ic_category_xls.png"},
            {"txt", "ic_category_txt.png"},
            {"local", "ic_category_local.png"},
            {"backup", "ic_category_backup.png"},
            {"recorder", "ic_category_audio.png"},
            {"screenshot", "ic_category_picture.png"},
            {"wechat", "ic_category_wechat.png"},
            {"qq", "ic_category_qq.png"},
    };

    private static final String[][] MIUI_SECURITY_POWER_ICONS = new String[][]{
            {"reboot", "ic_power_reboot.png"},
            {"shutdown", "ic_power_shutdown.png"},
            {"sos", "ic_power_sos.png"},
            {"update", "ic_power_update.png"},
    };

    private static final String[][] MIUI_POWERKEEPER_ICONS = new String[][]{
            {"reboot", "ic_powerkeeper_reboot.png"},
            {"shutdown", "ic_powerkeeper_shutdown.png"},
            {"update", "ic_powerkeeper_update.png"},
    };

    private static final String[][] MIUI_PLUGIN_VOL_ICONS = new String[][]{
            {"media", "ic_volume_slider_media_enabled.png"},
            {"media_mute", "ic_volume_slider_media_disabled.png"},
            {"ring", "ic_volume_slider_ring_enabled.png"},
            {"noti", "ic_volume_slider_notification_enabled.png"},
            {"clock", "ic_volume_slider_alarm_enabled.png"},
    };

    private static final String[][] MIUI_SYSUI_VOL_ICONS = new String[][]{
            {"media", "ic_volume_media.png"},
            {"media_mute", "ic_volume_media_mute.png"},
            {"ring", "ic_volume_ringer.png"},
            {"noti", "ic_volume_notification.png"},
            {"clock", "ic_volume_alarm.png"},
    };

    private static final String[] DIAL_NUM_KEYS = new String[]{
            "0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "star", "pound"
    };
    private static final byte[] BOOT_DESC_TXT = "240 240 24\np 1 0 part0\np 0 0 part1\n".getBytes(StandardCharsets.UTF_8);
    private static final int BOOT_CANVAS = 240;
    private static final int BOOT_EMBLEM_SIZE = 184;
    private static final int BOOT_PART_FRAMES = 8;

    @FunctionalInterface
    private interface ColorBuilder {
        LinkedHashMap<String, String> build(ThemeArchive.FullThemeMeta m, boolean dark);
    }

    @FunctionalInterface
    private interface ExtraFiles {
        void fill(LinkedHashMap<String, byte[]> files) throws IOException;
    }

    private ThemeFullXiaomi() {}

    static byte[] miuiValuesXml(boolean dark, Map<String, String> colors,
                                Map<String, String> dimens, Map<String, Boolean> bools) {
        return miuiValuesXml(dark, colors, dimens, bools, null);
    }

    static byte[] miuiValuesXml(boolean dark, Map<String, String> colors,
                                Map<String, String> dimens, Map<String, Boolean> bools,
                                Map<String, Integer> integers) {
        String tpl = dark ? "DarkTemplate" : "LightTemplate";
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
                .append("<MIUI_Theme_Values template=\"").append(tpl).append("\">\n");
        if (colors != null) {
            for (Map.Entry<String, String> e : colors.entrySet()) {
                String k = e.getKey();
                sb.append("  <color name=\"").append(k).append('"');
                if (ANDROID_PKG_KEYS.contains(k)) {
                    sb.append(" package=\"android\"");
                }
                sb.append('>').append(e.getValue()).append("</color>\n");
            }
        }
        if (dimens != null) {
            for (Map.Entry<String, String> e : dimens.entrySet()) {
                sb.append("  <dimen name=\"").append(e.getKey()).append("\">")
                        .append(e.getValue()).append("</dimen>\n");
            }
        }
        if (bools != null) {
            for (Map.Entry<String, Boolean> e : bools.entrySet()) {
                sb.append("  <bool name=\"").append(e.getKey()).append("\">")
                        .append(Boolean.TRUE.equals(e.getValue()) ? "true" : "false").append("</bool>\n");
            }
        }
        if (integers != null) {
            for (Map.Entry<String, Integer> e : integers.entrySet()) {
                sb.append("  <integer name=\"").append(e.getKey()).append("\">")
                        .append(e.getValue()).append("</integer>\n");
            }
        }
        sb.append("</MIUI_Theme_Values>\n");
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void requirePut(ThemeZip z, String path, byte[] data, boolean compress) throws IOException {
        if (!z.putBytes(path, data, compress)) {
            throw new IOException("主题包容量已达厂商上限，无法写入文件：" + path);
        }
    }

    private static void putImgIfPresent(LinkedHashMap<String, byte[]> dst, ThemeArchive.Renderer r,
                                        String srcRel, String dstPath, int w, int h) throws IOException {
        if (ThemeFullPack.hasAsset(r, srcRel)) {
            dst.put(dstPath, ThemeFullPack.renderAsset(r, srcRel, w, h, true));
        }
    }

    private static void putDayNightImg(LinkedHashMap<String, byte[]> dst, ThemeArchive.Renderer r,
                                       String daySrc, String nightSrc, String dstName, int w, int h) throws IOException {
        putImgIfPresent(dst, r, daySrc, DAY_DIR + dstName, w, h);
        String chosenNight = ThemeFullPack.hasAsset(r, nightSrc) ? nightSrc : daySrc;
        putImgIfPresent(dst, r, chosenNight, NIGHT_DIR + dstName, w, h);
    }

    private static void putBothImg(LinkedHashMap<String, byte[]> dst, ThemeArchive.Renderer r,
                                   String srcRel, String dstName, int w, int h) throws IOException {
        if (ThemeFullPack.hasAsset(r, srcRel)) {
            byte[] img = ThemeFullPack.renderAsset(r, srcRel, w, h, true);
            dst.put(DAY_DIR + dstName, img);
            dst.put(NIGHT_DIR + dstName, img);
        }
    }

    private static int[] parseArgbHex(String hexStr) {
        String h = hexStr.startsWith("#") ? hexStr.substring(1) : hexStr;
        if (h.length() == 6) {
            return new int[]{
                    Integer.parseInt(h.substring(0, 2), 16),
                    Integer.parseInt(h.substring(2, 4), 16),
                    Integer.parseInt(h.substring(4, 6), 16),
                    255
            };
        }
        if (h.length() == 8) {
            return new int[]{
                    Integer.parseInt(h.substring(2, 4), 16),
                    Integer.parseInt(h.substring(4, 6), 16),
                    Integer.parseInt(h.substring(6, 8), 16),
                    Integer.parseInt(h.substring(0, 2), 16)
            };
        }
        return new int[]{36, 36, 36, 255};
    }

    private static boolean isDarkHex(String hexStr) {
        int[] c = parseArgbHex(hexStr);
        return (0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]) < 110.0;
    }

    private static String cardContrastText(ThemeArchive.FullThemeMeta m) {
        return isDarkHex(m.surfaceCardLight) ? m.textPrimaryDark : m.textPrimaryLight;
    }

    private static String cardContrastSub(ThemeArchive.FullThemeMeta m) {
        return isDarkHex(m.surfaceCardLight) ? m.textSecondaryDark : m.textSecondaryLight;
    }

    private static int rrAlpha(double px, double py, double x0, double y0, double x1, double y1, double r) {
        if (px < x0 || px > x1 || py < y0 || py > y1) return 0;
        if (r <= 0.0) return 255;
        double ix0 = x0 + r, iy0 = y0 + r, ix1 = x1 - r, iy1 = y1 - r;
        double cx = px < ix0 ? ix0 : (px > ix1 ? ix1 : -1.0);
        double cy = py < iy0 ? iy0 : (py > iy1 ? iy1 : -1.0);
        if (cx < 0.0 || cy < 0.0) return 255;
        double dx = px - cx, dy = py - cy;
        return (dx * dx + dy * dy <= r * r) ? 255 : 0;
    }

    private static byte[] renderRoundedCardPng(int w, int h, String fillHex, String borderHex,
                                               int radius, String variant, int borderW) {
        int[] fill = parseArgbHex(fillHex);
        int[] border = parseArgbHex(borderHex);
        int[] hi = new int[]{
                Math.min(255, (int) (fill[0] + (255 - fill[0]) * 0.22)),
                Math.min(255, (int) (fill[1] + (255 - fill[1]) * 0.22)),
                Math.min(255, (int) (fill[2] + (255 - fill[2]) * 0.22)),
                fill[3]
        };
        int[] sh = new int[]{
                Math.max(0, (int) (fill[0] * 0.88)),
                Math.max(0, (int) (fill[1] * 0.88)),
                Math.max(0, (int) (fill[2] * 0.88)),
                fill[3]
        };
        boolean isVoxel = "voxel".equals(variant);
        double r = isVoxel ? 0.0 : Math.min(radius, Math.min(w, h) / 2.0);
        byte[] raw = new byte[h * (1 + w * 4)];
        for (int y = 0; y < h; y++) {
            int row = y * (1 + w * 4) + 1;
            double py = y + 0.5;
            for (int x = 0; x < w; x++) {
                int a;
                boolean onBorder;
                boolean onSh;
                boolean onHi;
                if (isVoxel && radius >= 4) {
                    int step = Math.min(4, Math.max(2, radius));
                    boolean inCorner = (x < step || x >= w - step) && (y < step || y >= h - step);
                    a = inCorner ? 0 : 255;
                    onBorder = a > 0 && (
                            x < borderW || x >= w - borderW || y < borderW || y >= h - borderW
                                    || ((x < step + borderW || x >= w - step - borderW)
                                    && (y < step + borderW || y >= h - step - borderW))
                    );
                    onSh = a > 0 && !onBorder && y >= h - borderW - 4;
                    onHi = a > 0 && !onBorder && y < borderW + 2;
                } else {
                    double px = x + 0.5;
                    a = rrAlpha(px, py, 0.0, 0.0, w, h, r);
                    int innerA = borderW > 0
                            ? rrAlpha(px, py, borderW, borderW, w - borderW, h - borderW, Math.max(0.0, r - borderW))
                            : a;
                    onBorder = a > 0 && innerA == 0;
                    onSh = a > 0 && !onBorder && y >= h - borderW - 2;
                    onHi = a > 0 && !onBorder && y < borderW + 2;
                }
                if (a == 0) continue;
                int[] col = onBorder ? border : (onSh ? sh : (onHi ? hi : fill));
                int off = row + x * 4;
                raw[off] = (byte) col[0];
                raw[off + 1] = (byte) col[1];
                raw[off + 2] = (byte) col[2];
                raw[off + 3] = (byte) col[3];
            }
        }
        return ThemeFullPack.encodeRgbaPng(w, h, raw);
    }

    private static byte[] renderNotesPaperDarkPng(int w, int h, String bgHex, String lineHex) {
        int[] bg = parseArgbHex(bgHex);
        int[] ln = parseArgbHex(lineHex);
        byte[] raw = new byte[h * (1 + w * 4)];
        for (int y = 0; y < h; y++) {
            int row = y * (1 + w * 4) + 1;
            int[] col = (y > 0 && y % 36 == 0) ? ln : bg;
            for (int x = 0; x < w; x++) {
                int off = row + x * 4;
                raw[off] = (byte) col[0];
                raw[off + 1] = (byte) col[1];
                raw[off + 2] = (byte) col[2];
                raw[off + 3] = (byte) 255;
            }
        }
        return ThemeFullPack.encodeRgbaPng(w, h, raw);
    }

    private static byte[] renderQsMarkBadgePng(int size, String fillHex, String glyphHex,
                                               boolean isPlus, String variant) {
        int[] fill = parseArgbHex(fillHex);
        int[] glyph = parseArgbHex(glyphHex);
        double cx = size * 0.5;
        double cy = size * 0.5;
        double rad = size * 0.44;
        double arm = size * 0.24;
        double halfT = Math.max(3.0, size * 0.055);
        boolean isVoxel = "voxel".equals(variant);
        int pad = Math.max(4, size / 12);
        int step = Math.max(3, size / 18);
        byte[] raw = new byte[size * (1 + size * 4)];
        for (int y = 0; y < size; y++) {
            int row = y * (1 + size * 4) + 1;
            double py = y + 0.5;
            for (int x = 0; x < size; x++) {
                double px = x + 0.5;
                boolean inside;
                if (isVoxel) {
                    inside = x >= pad && x < size - pad && y >= pad && y < size - pad
                            && !((x < pad + step || x >= size - pad - step)
                            && (y < pad + step || y >= size - pad - step));
                } else {
                    double dx = px - cx;
                    double dy = py - cy;
                    inside = dx * dx + dy * dy <= rad * rad;
                }
                if (!inside) continue;
                boolean inH = Math.abs(py - cy) <= halfT && Math.abs(px - cx) <= arm;
                boolean inV = isPlus && Math.abs(px - cx) <= halfT && Math.abs(py - cy) <= arm;
                int[] col = (inH || inV) ? glyph : fill;
                int off = row + x * 4;
                raw[off] = (byte) col[0];
                raw[off + 1] = (byte) col[1];
                raw[off + 2] = (byte) col[2];
                raw[off + 3] = (byte) col[3];
            }
        }
        return ThemeFullPack.encodeRgbaPng(size, size, raw);
    }

    private static final String[] SIM_DIGIT_1 = {"..#..", ".##..", "..#..", "..#..", "..#..", "..#..", "#####"};
    private static final String[] SIM_DIGIT_2 = {".###.", "#...#", "....#", "..##.", ".#...", "#....", "#####"};

    private static byte[] renderSimBadgePng(int size, int digit, String fgHex) {
        int[] fg = parseArgbHex(fgHex);
        int x0 = 8;
        int x1 = size - 8;
        int y0 = 5;
        int y1 = size - 5;
        int cut = 10;
        int bw = 3;
        int cell = 3;
        int gx0 = (size - 5 * cell) / 2;
        int gy0 = (size - 7 * cell) / 2 + 2;
        String[] bitmap = (digit == 1) ? SIM_DIGIT_1 : SIM_DIGIT_2;
        byte[] raw = new byte[size * (1 + size * 4)];
        for (int y = 0; y < size; y++) {
            int row = y * (1 + size * 4) + 1;
            for (int x = 0; x < size; x++) {
                int diag = (x - (x1 - cut)) + (y0 + cut - y);
                boolean inside = x >= x0 && x < x1 && y >= y0 && y < y1 && diag <= cut;
                if (!inside) continue;
                boolean inner = x >= x0 + bw && x < x1 - bw && y >= y0 + bw && y < y1 - bw && diag <= cut - bw - 1;
                boolean paint = !inner;
                if (!paint) {
                    int rx = x - gx0;
                    int ry = y - gy0;
                    if (rx >= 0 && rx < 5 * cell && ry >= 0 && ry < 7 * cell) {
                        if (bitmap[ry / cell].charAt(rx / cell) == '#') {
                            paint = true;
                        }
                    }
                }
                if (paint) {
                    int off = row + x * 4;
                    raw[off] = (byte) fg[0];
                    raw[off + 1] = (byte) fg[1];
                    raw[off + 2] = (byte) fg[2];
                    raw[off + 3] = (byte) fg[3];
                }
            }
        }
        return ThemeFullPack.encodeRgbaPng(size, size, raw);
    }

    private static LinkedHashMap<String, Integer> miuiCommonIntegers(boolean dark, boolean lightBgIsDark, boolean includeNav) {
        int mode = (dark || lightBgIsDark) ? 2 : 1;
        LinkedHashMap<String, Integer> out = new LinkedHashMap<>();
        out.put("window_translucent_status", mode);
        if (includeNav) {
            out.put("miuix_navigator_default_color_mode", mode);
        }
        out.put("checkwidget_background_disable_alpha_light", 15);
        out.put("checkwidget_background_normal_alpha_light", 15);
        out.put("checkwidget_stroke_disable_alpha_light", 50);
        out.put("checkwidget_stroke_normal_alpha_light", 50);
        return out;
    }

    private static void putSurfaceDayNightImg(LinkedHashMap<String, byte[]> dst, ThemeArchive.Renderer r,
                                              String daySrc, String nightSrc, String dstName, int w, int h,
                                              ThemeArchive.FullThemeMeta m, String fillD, String borderD,
                                              int rad, String variant) throws IOException {
        if (!ThemeFullPack.hasAsset(r, daySrc)) return;
        byte[] dayImg = ThemeFullPack.renderAsset(r, daySrc, w, h, true);
        dst.put(DAY_DIR + dstName, dayImg);
        if (ThemeFullPack.hasAsset(r, nightSrc)) {
            dst.put(NIGHT_DIR + dstName, ThemeFullPack.renderAsset(r, nightSrc, w, h, true));
        } else if (isDarkHex(m.surfaceCardLight)) {
            dst.put(NIGHT_DIR + dstName, dayImg);
        } else {
            dst.put(NIGHT_DIR + dstName, renderRoundedCardPng(w, h, fillD, borderD, rad, variant, 2));
        }
    }

    private static void putNotesPaperDayNightImg(LinkedHashMap<String, byte[]> dst, ThemeArchive.Renderer r,
                                                 String dstName, int w, int h,
                                                 ThemeArchive.FullThemeMeta m) throws IOException {
        String daySrc = "theme/notes_paper_bg.png";
        String nightSrc = "theme/notes_paper_bg_dark.png";
        if (!ThemeFullPack.hasAsset(r, daySrc)) return;
        byte[] dayImg = ThemeFullPack.renderAsset(r, daySrc, w, h, true);
        dst.put(DAY_DIR + dstName, dayImg);
        if (ThemeFullPack.hasAsset(r, nightSrc)) {
            dst.put(NIGHT_DIR + dstName, ThemeFullPack.renderAsset(r, nightSrc, w, h, true));
        } else if (isDarkHex(m.surfaceCardLight)) {
            dst.put(NIGHT_DIR + dstName, dayImg);
        } else {
            String lineHex = ThemeFullPack.blendHex(m.surfaceCardDark, m.textPrimaryDark, 0.12);
            dst.put(NIGHT_DIR + dstName, renderNotesPaperDarkPng(w, h, m.surfaceCardDark, lineHex));
        }
    }

    private static int readIntBe(byte[] b, int off) {
        return ((b[off] & 0xFF) << 24)
                | ((b[off + 1] & 0xFF) << 16)
                | ((b[off + 2] & 0xFF) << 8)
                | (b[off + 3] & 0xFF);
    }

    private static void writeIntBe(byte[] b, int off, int v) {
        b[off] = (byte) ((v >>> 24) & 0xFF);
        b[off + 1] = (byte) ((v >>> 16) & 0xFF);
        b[off + 2] = (byte) ((v >>> 8) & 0xFF);
        b[off + 3] = (byte) (v & 0xFF);
    }

    private static void writePngChunk(ByteArrayOutputStream out, String type, byte[] data) throws IOException {
        byte[] tb = type.getBytes(StandardCharsets.US_ASCII);
        byte[] len = new byte[4];
        writeIntBe(len, 0, data.length);
        out.write(len);
        out.write(tb);
        out.write(data);
        CRC32 crc = new CRC32();
        crc.update(tb);
        crc.update(data);
        writeIntBe(len, 0, (int) crc.getValue());
        out.write(len);
    }

    private static byte[] encodeRgbPngSub(int w, int h, byte[] rgb) throws IOException {
        int rowBytes = w * 3;
        byte[] raw = new byte[h * (1 + rowBytes)];
        for (int y = 0; y < h; y++) {
            int src = y * rowBytes;
            int dst = y * (1 + rowBytes);
            raw[dst] = 1;
            for (int x = 0; x < rowBytes; x++) {
                int left = x >= 3 ? (rgb[src + x - 3] & 0xFF) : 0;
                raw[dst + 1 + x] = (byte) (((rgb[src + x] & 0xFF) - left) & 0xFF);
            }
        }
        Deflater def = new Deflater(Deflater.BEST_COMPRESSION);
        def.setInput(raw);
        def.finish();
        ByteArrayOutputStream idat = new ByteArrayOutputStream(2048);
        byte[] buf = new byte[4096];
        while (!def.finished()) {
            int n = def.deflate(buf);
            if (n > 0) idat.write(buf, 0, n);
        }
        def.end();
        ByteArrayOutputStream png = new ByteArrayOutputStream(idat.size() + 128);
        png.write(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});
        byte[] ihdr = new byte[13];
        writeIntBe(ihdr, 0, w);
        writeIntBe(ihdr, 4, h);
        ihdr[8] = 8;
        ihdr[9] = 2;
        writePngChunk(png, "IHDR", ihdr);
        writePngChunk(png, "IDAT", idat.toByteArray());
        writePngChunk(png, "IEND", new byte[0]);
        return png.toByteArray();
    }

    private static int paeth(int a, int b, int c) {
        int p = a + b - c;
        int pa = Math.abs(p - a);
        int pb = Math.abs(p - b);
        int pc = Math.abs(p - c);
        if (pa <= pb && pa <= pc) return a;
        return pb <= pc ? b : c;
    }

    private static final class DecodedRgba {
        final int w;
        final int h;
        final byte[] rgba;
        DecodedRgba(int w, int h, byte[] rgba) {
            this.w = w;
            this.h = h;
            this.rgba = rgba;
        }
    }

    private static DecodedRgba decodePngRgba(byte[] data) {
        if (data == null || data.length < 8
                || (data[0] & 0xFF) != 0x89 || data[1] != 0x50 || data[2] != 0x4E || data[3] != 0x47
                || data[4] != 0x0D || data[5] != 0x0A || data[6] != 0x1A || data[7] != 0x0A) {
            return null;
        }
        int pos = 8;
        int w = 0, h = 0, colorType = -1;
        ByteArrayOutputStream idat = new ByteArrayOutputStream();
        while (pos + 8 <= data.length) {
            int length = readIntBe(data, pos);
            if (length < 0 || pos + 12L + length > data.length) return null;
            String tag = new String(data, pos + 4, 4, StandardCharsets.US_ASCII);
            int cOff = pos + 8;
            pos = cOff + length + 4;
            if ("IHDR".equals(tag)) {
                if (length != 13) return null;
                w = readIntBe(data, cOff);
                h = readIntBe(data, cOff + 4);
                int bitDepth = data[cOff + 8] & 0xFF;
                colorType = data[cOff + 9] & 0xFF;
                int comp = data[cOff + 10] & 0xFF;
                int flt = data[cOff + 11] & 0xFF;
                int interlace = data[cOff + 12] & 0xFF;
                if (bitDepth != 8 || comp != 0 || flt != 0 || interlace != 0
                        || (colorType != 0 && colorType != 2 && colorType != 4 && colorType != 6)) {
                    return null;
                }
            } else if ("IDAT".equals(tag)) {
                idat.write(data, cOff, length);
            } else if ("IEND".equals(tag)) {
                break;
            }
        }
        if (w <= 0 || h <= 0 || idat.size() == 0) return null;
        int bpp = colorType == 6 ? 4 : (colorType == 2 ? 3 : (colorType == 4 ? 2 : 1));
        int rowBytes = w * bpp;
        int need = h * (1 + rowBytes);
        Inflater inf = new Inflater();
        inf.setInput(idat.toByteArray());
        ByteArrayOutputStream rawOut = new ByteArrayOutputStream(need);
        byte[] buf = new byte[4096];
        try {
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n > 0) {
                    rawOut.write(buf, 0, n);
                } else if (inf.needsInput() || inf.needsDictionary()) {
                    break;
                }
            }
        } catch (Exception e) {
            return null;
        } finally {
            inf.end();
        }
        byte[] raw = rawOut.toByteArray();
        if (raw.length < need) return null;
        byte[] cur = new byte[rowBytes];
        byte[] prev = new byte[rowBytes];
        byte[] rgba = new byte[w * h * 4];
        for (int y = 0; y < h; y++) {
            int base = y * (1 + rowBytes);
            int ft = raw[base] & 0xFF;
            for (int i = 0; i < rowBytes; i++) {
                int val = raw[base + 1 + i] & 0xFF;
                int a = i >= bpp ? (cur[i - bpp] & 0xFF) : 0;
                int b = prev[i] & 0xFF;
                int c = i >= bpp ? (prev[i - bpp] & 0xFF) : 0;
                int outVal;
                if (ft == 0) outVal = val;
                else if (ft == 1) outVal = val + a;
                else if (ft == 2) outVal = val + b;
                else if (ft == 3) outVal = val + ((a + b) >> 1);
                else if (ft == 4) outVal = val + paeth(a, b, c);
                else return null;
                cur[i] = (byte) (outVal & 0xFF);
            }
            int outRow = y * w * 4;
            if (colorType == 6) {
                System.arraycopy(cur, 0, rgba, outRow, rowBytes);
            } else if (colorType == 2) {
                for (int x = 0; x < w; x++) {
                    int si = x * 3, di = outRow + x * 4;
                    rgba[di] = cur[si];
                    rgba[di + 1] = cur[si + 1];
                    rgba[di + 2] = cur[si + 2];
                    rgba[di + 3] = (byte) 255;
                }
            } else if (colorType == 4) {
                for (int x = 0; x < w; x++) {
                    int si = x * 2, di = outRow + x * 4;
                    byte g = cur[si];
                    rgba[di] = g;
                    rgba[di + 1] = g;
                    rgba[di + 2] = g;
                    rgba[di + 3] = cur[si + 1];
                }
            } else {
                for (int x = 0; x < w; x++) {
                    int di = outRow + x * 4;
                    byte g = cur[x];
                    rgba[di] = g;
                    rgba[di + 1] = g;
                    rgba[di + 2] = g;
                    rgba[di + 3] = (byte) 255;
                }
            }
            System.arraycopy(cur, 0, prev, 0, rowBytes);
        }
        return new DecodedRgba(w, h, rgba);
    }

    private static byte[] renderBootFramePng(DecodedRgba src, double alphaMul, double scale) throws IOException {
        double dstSide = BOOT_EMBLEM_SIZE * scale;
        double invScaleX = src.w / dstSide;
        double invScaleY = src.h / dstSide;
        double half = BOOT_CANVAS * 0.5;
        double halfSw = src.w * 0.5;
        double halfSh = src.h * 0.5;
        byte[] rgb = new byte[BOOT_CANVAS * BOOT_CANVAS * 3];
        for (int cy = 0; cy < BOOT_CANVAS; cy++) {
            double sy = ((cy + 0.5) - half) * invScaleY + halfSh - 0.5;
            if (sy < -0.5 || sy > src.h - 0.5) continue;
            int y0 = Math.max(0, Math.min(src.h - 1, (int) Math.floor(sy)));
            int y1 = Math.min(src.h - 1, y0 + 1);
            double fy = Math.max(0.0, Math.min(1.0, sy - y0));
            int rowOut = cy * BOOT_CANVAS * 3;
            for (int cx = 0; cx < BOOT_CANVAS; cx++) {
                double sx = ((cx + 0.5) - half) * invScaleX + halfSw - 0.5;
                if (sx < -0.5 || sx > src.w - 0.5) continue;
                int x0 = Math.max(0, Math.min(src.w - 1, (int) Math.floor(sx)));
                int x1 = Math.min(src.w - 1, x0 + 1);
                double fx = Math.max(0.0, Math.min(1.0, sx - x0));
                int i00 = (y0 * src.w + x0) * 4;
                int i10 = (y0 * src.w + x1) * 4;
                int i01 = (y1 * src.w + x0) * 4;
                int i11 = (y1 * src.w + x1) * 4;
                double w00 = (1.0 - fx) * (1.0 - fy);
                double w10 = fx * (1.0 - fy);
                double w01 = (1.0 - fx) * fy;
                double w11 = fx * fy;
                double a00 = (src.rgba[i00 + 3] & 0xFF) / 255.0;
                double a10 = (src.rgba[i10 + 3] & 0xFF) / 255.0;
                double a01 = (src.rgba[i01 + 3] & 0xFF) / 255.0;
                double a11 = (src.rgba[i11 + 3] & 0xFF) / 255.0;
                double pr = ((src.rgba[i00] & 0xFF) * a00 * w00 + (src.rgba[i10] & 0xFF) * a10 * w10
                        + (src.rgba[i01] & 0xFF) * a01 * w01 + (src.rgba[i11] & 0xFF) * a11 * w11) * alphaMul;
                double pg = ((src.rgba[i00 + 1] & 0xFF) * a00 * w00 + (src.rgba[i10 + 1] & 0xFF) * a10 * w10
                        + (src.rgba[i01 + 1] & 0xFF) * a01 * w01 + (src.rgba[i11 + 1] & 0xFF) * a11 * w11) * alphaMul;
                double pb = ((src.rgba[i00 + 2] & 0xFF) * a00 * w00 + (src.rgba[i10 + 2] & 0xFF) * a10 * w10
                        + (src.rgba[i01 + 2] & 0xFF) * a01 * w01 + (src.rgba[i11 + 2] & 0xFF) * a11 * w11) * alphaMul;
                int off = rowOut + cx * 3;
                rgb[off] = (byte) Math.max(0, Math.min(255, (int) Math.round(pr)));
                rgb[off + 1] = (byte) Math.max(0, Math.min(255, (int) Math.round(pg)));
                rgb[off + 2] = (byte) Math.max(0, Math.min(255, (int) Math.round(pb)));
            }
        }
        return encodeRgbPngSub(BOOT_CANVAS, BOOT_CANVAS, rgb);
    }

    private static boolean writeBootanimationZip(ThemeArchive.Renderer r, ThemeZip outer,
                                                 File tempDir, BooleanSupplier cancelled) throws IOException {
        if (!ThemeFullPack.hasAsset(r, "theme/boot_emblem.png")) return false;
        DecodedRgba src = decodePngRgba(ThemeFullPack.renderAsset(r, "theme/boot_emblem.png", BOOT_EMBLEM_SIZE, BOOT_EMBLEM_SIZE, true));
        if (src == null) return false;
        File tmp = tempDir == null
                ? File.createTempFile("toast-boot-", ".zip")
                : File.createTempFile("toast-boot-", ".zip", tempDir);
        try {
            CRC32 crc = new CRC32();
            CheckedOutputStream checked = new CheckedOutputStream(
                    new BufferedOutputStream(new FileOutputStream(tmp), 32768), crc);
            ThemeZip mz = new ThemeZip(checked);
            mz.setCancelled(cancelled);
            try {
                if (!mz.putBytes("desc.txt", BOOT_DESC_TXT, false)) {
                    throw new IOException("无法写入 bootanimation.zip/desc.txt");
                }
                for (int i = 0; i < BOOT_PART_FRAMES; i++) {
                    if (cancelled != null && cancelled.getAsBoolean()) {
                        throw new IOException("导出已取消");
                    }
                    double t = i / (double) (BOOT_PART_FRAMES - 1);
                    double e = 1.0 - (1.0 - t) * (1.0 - t);
                    byte[] frame = renderBootFramePng(src, 0.12 + 0.88 * e, 0.90 + 0.10 * e);
                    String entry = String.format(Locale.ROOT, "part0/%04d.png", i);
                    if (!mz.putBytes(entry, frame, false)) {
                        throw new IOException("无法写入 bootanimation.zip/" + entry);
                    }
                }
                for (int i = 0; i < BOOT_PART_FRAMES; i++) {
                    if (cancelled != null && cancelled.getAsBoolean()) {
                        throw new IOException("导出已取消");
                    }
                    double p = 0.5 + 0.5 * Math.cos(2.0 * Math.PI * i / (double) BOOT_PART_FRAMES);
                    byte[] frame = renderBootFramePng(src, 0.72 + 0.28 * p, 0.97 + 0.03 * p);
                    String entry = String.format(Locale.ROOT, "part1/%04d.png", i);
                    if (!mz.putBytes(entry, frame, false)) {
                        throw new IOException("无法写入 bootanimation.zip/" + entry);
                    }
                }
                mz.finish();
            } catch (Throwable t) {
                mz.abort();
                throw t;
            } finally {
                mz.close();
            }
            if (!outer.putFileWithCrc("boots/bootanimation.zip", tmp, crc.getValue(), tmp.length(), false)) {
                throw new IOException("主题包容量已达厂商上限，无法写入 boots/bootanimation.zip");
            }
        } finally {
            tmp.delete();
        }
        return true;
    }

    private static void putCardPair9p(LinkedHashMap<String, byte[]> dst, String dstName, int w, int h,
                                      String fillL, String fillD, String borderL, String borderD,
                                      int rad, String variant, int borderW, int padX, int padY) {
        dst.put(DAY_DIR + dstName, ThemeFullPack.renderCardNinePatchPair(
                w, h, fillL, borderL, rad, variant, borderW, padX, padY)[1]);
        dst.put(NIGHT_DIR + dstName, ThemeFullPack.renderCardNinePatchPair(
                w, h, fillD, borderD, rad, variant, borderW, padX, padY)[1]);
    }

    private static void putCleanBar9p(LinkedHashMap<String, byte[]> dst, String dstName, int w, int h,
                                      String fillL, String fillD, String divL, String divD, boolean bottomBar) {
        dst.put(DAY_DIR + dstName, ThemeFullPack.renderCleanBarPair(w, h, fillL, divL, bottomBar)[1]);
        dst.put(NIGHT_DIR + dstName, ThemeFullPack.renderCleanBarPair(w, h, fillD, divD, bottomBar)[1]);
    }

    private static String darkAccent(ThemeArchive.FullThemeMeta m, boolean dark) {
        return dark ? m.accentDark : m.accent;
    }

    private static String darkAccentPressed(ThemeArchive.FullThemeMeta m, boolean dark) {
        return dark ? m.accentPressedDark : m.accentPressed;
    }

    private static String accentFg(ThemeArchive.FullThemeMeta m, boolean dark, String acc) {
        if (dark && !acc.equals(m.accent)) {
            String h = acc.startsWith("#") ? acc.substring(1) : acc;
            String rgb = h.length() == 8 ? h.substring(2) : h;
            int r = Integer.parseInt(rgb.substring(0, 2), 16);
            int g = Integer.parseInt(rgb.substring(2, 4), 16);
            int b = Integer.parseInt(rgb.substring(4, 6), 16);
            if (0.2126 * r + 0.7152 * g + 0.0722 * b > 155.0) return "#FF000000";
        }
        return m.qsIconActive;
    }

    private static LinkedHashMap<String, String> miuixSharedColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        String editBg = dark ? m.surfaceDark : ThemeFullPack.blendHex(m.surfaceLight, m.accentSecondary, 0.08);
        String offBar = ThemeFullPack.withAlphaHex(textMain, "24");
        String divCol = ThemeFullPack.withAlphaHex(textMain, "14");
        String sliderOffThumb = isDarkHex(m.surfaceCardLight) ? m.qsIconActive : m.surfaceCardLight;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("miuix_color_blue_light_primary_default", acc);
        c.put("miuix_color_blue_light_primary_hover", accP);
        c.put("miuix_color_blue_light_primary_pressed", accP);
        c.put("miuix_color_blue_light_secondary_default", ThemeFullPack.withAlphaHex(acc, "1A"));
        c.put("miuix_color_blue_light_level1", acc);
        c.put("miuix_default_color_surface_light", winBg);
        c.put("miuix_default_color_on_surface_light", textMain);
        c.put("miuix_default_color_surface_high_light", cardBg);
        c.put("miuix_appcompat_action_bar_title_text_color_light", textMain);
        c.put("miuix_appcompat_dialog_default_bg_color_light", cardBg);
        c.put("miuix_appcompat_bottom_menu_bg_light", cardBg);
        c.put("miuix_appcompat_suspend_menu_bg_light", cardBg);
        c.put("miuix_appcompat_edit_text_bg_color_light", editBg);
        c.put("miuix_preference_primary_text_color_light", textMain);
        c.put("miuix_preference_secondary_text_color_light", textDim);
        c.put("miuix_preference_category_text_color_light", textDim);
        c.put("miuix_preference_card_group_background_color_light", cardBg);
        c.put("miuix_recyclerview_card_group_background_light", cardBg);
        c.put("miuix_appcompat_sliding_button_bar_off_normal_color_light", offBar);
        c.put("miuix_appcompat_sliding_button_bar_on_light", acc);
        c.put("miuix_appcompat_sliding_btn_slider_on_normal_color_light", m.qsIconActive);
        c.put("miuix_appcompat_sliding_btn_slider_off_normal_color_light", sliderOffThumb);
        c.put("miuix_appcompat_button_bg_color_normal_light", offBar);
        c.put("miuix_preference_first_last_divider_line_light", divCol);
        c.put("card_view_background_color", cardBg);
        c.put("card_view_checked_color", acc);
        c.put("card_view_value_color", textMain);
        c.put("miuix_appcompat_window_bg_color_light", winBg);
        return c;
    }

    private static LinkedHashMap<String, String> pluginColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String accFg = accentFg(m, dark, acc);
        String cardOff = dark ? m.qsInactiveBgDark : m.qsInactiveBgLight;
        String cardUnavail = ThemeFullPack.withAlphaHex(cardOff, "55");
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String textUnavail = ThemeFullPack.withAlphaHex(textMain, "66");
        String panelBg = ThemeFullPack.withAlphaHex(dark ? m.surfaceCardDark : m.surfaceCardLight, "EE");
        String btnBg = ThemeFullPack.withAlphaHex(textMain, "1A");
        String iconOn = m.qsIconActive;
        String iconOff = dark ? m.qsIconInactiveDark : m.qsIconInactiveLight;
        String iconUnavail = ThemeFullPack.withAlphaHex(iconOff, "66");
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("qs_card_enabled_color", m.qsActiveBg);
        c.put("qs_card_cellular_color", m.dialerCallBtn);
        c.put("qs_card_disabled_color", cardOff);
        c.put("qs_card_unavailable_color", cardUnavail);
        c.put("qs_card_primary_text_enabled_color", iconOn);
        c.put("qs_card_primary_text_disabled_color", textMain);
        c.put("qs_card_primary_text_unavailable_color", textUnavail);
        c.put("qs_card_secondary_text_enabled_color", ThemeFullPack.withAlphaHex(iconOn, "D8"));
        c.put("qs_card_secondary_text_disabled_color", textDim);
        c.put("qs_card_secondary_text_unavailable_color", textUnavail);
        c.put("qs_card_secondary_text_warning_color", "#FFE8A838");
        c.put("qs_card_expand_indicator_color", textDim);
        c.put("detail_panel_background_color", panelBg);
        c.put("detail_panel_header_text_color", textMain);
        c.put("detail_panel_button_background_color", btnBg);
        c.put("detail_panel_button_text_color", textMain);
        c.put("toggle_slider_progress_color", acc);
        c.put("toggle_slider_progress_background_color", cardOff);
        c.put("toggle_slider_icon_color", iconOn);
        c.put("qs_enabled_color", m.qsActiveBg);
        c.put("qs_warning_color", accP);
        c.put("qs_disabled_color", cardOff);
        c.put("qs_unavailable_color", cardUnavail);
        c.put("qs_text_enabled_color", textMain);
        c.put("qs_text_unavailable_color", textUnavail);
        c.put("qs_icon_enabled_color", iconOn);
        c.put("qs_icon_disabled_color", iconOff);
        c.put("qs_icon_unavailable_color", iconUnavail);
        c.put("header_clock_text_color", textMain);
        c.put("header_date_text_color", textDim);
        c.put("qs_page_indicator_dot_color", m.indicatorActive);
        c.put("customize_panel_added_primary_text_color", textMain);
        c.put("customize_panel_added_secondary_text_color", textDim);
        c.put("customize_panel_save_button_background_color", acc);
        c.put("customize_panel_save_button_text_color", accFg);
        c.put("customize_panel_not_added_background_color", panelBg);
        c.put("customize_panel_not_added_indicator_color", m.accentSecondary);
        c.put("miui_volume_bg_color", panelBg);
        c.put("miui_volume_color_accent", acc);
        c.put("miui_volume_color_primary", textMain);
        c.put("miui_volume_ringer_btn_bg_color", cardOff);
        c.put("miui_volume_expand_background", panelBg);
        c.put("miui_volume_text_color", textMain);
        c.put("miui_volume_slider_bg_color", cardOff);
        c.put("miui_volume_bg_color_expand", panelBg);
        c.put("miui_volume_ringer_btn_bg_color_selected", acc);
        c.put("miui_volume_expand_btn_color", textDim);
        c.put("miui_volume_media_color", acc);
        c.put("miui_volume_ring_color", m.dialerCallBtn);
        c.put("miui_volume_alarm_color", accP);
        c.put("miui_volume_notification_color", m.accentSecondary);
        c.put("control_center_qs_tile_background_active", m.qsActiveBg);
        c.put("control_center_qs_tile_background_inactive", cardOff);
        c.put("qs_card_enabled_stroke_color", ThemeFullPack.withAlphaHex(m.accentSecondary, "44"));
        c.put("toggle_slider_progress_bg_color", cardOff);
        c.put("miui_volume_slider_progress_color", acc);
        c.put("toggle_slider_thumb_color", iconOn);
        c.put("qs_media_card_bg_color", panelBg);
        c.put("qs_media_card_title_color", textMain);
        c.put("qs_media_card_subtitle_color", textDim);
        c.put("qs_media_seek_progress_color", acc);
        c.put("qs_media_seek_track_color", cardOff);
        c.put("miui_keyguard_pin_key_bg_color", cardOff);
        c.put("qs_restrict_color", ThemeFullPack.withAlphaHex(m.qsActiveBg, "80"));
        c.put("qs_icon_restrict_color", iconOn);
        c.put("qs_text_disabled_color", textMain);
        c.put("qs_detail_enabled_color", acc);
        c.put("qs_detail_disabled_color", cardOff);
        c.put("qs_miui_cellular_icon_enabled_color", iconOn);
        c.put("qs_miui_flashlight_icon_enabled_color", iconOn);
        c.put("qs_power_safer_icon_enabled_color", iconOn);
        c.put("qs_auto_brightness_icon_enabled_color", iconOn);
        c.put("qs_paper_mode_icon_enabled_color", iconOn);
        c.put("qs_mute_icon_enabled_color", iconOn);
        c.put("qs_quiet_mode_icon_enabled_color", iconOn);
        c.put("toggle_slider_brightness_icon_color", iconOn);
        c.put("toggle_slider_volume_icon_color", iconOn);
        c.put("toggle_slider_detail_progress_color", acc);
        c.put("toggle_slider_detail_progress_background_color", cardOff);
        c.put("header_qs_message_text_color", textMain);
        c.put("header_customize_title_text_color", textMain);
        c.put("header_customize_international_title_text_color", textMain);
        c.put("header_customize_subtitle_text_color", textDim);
        c.put("customize_panel_not_added_text_color", textMain);
        c.put("customize_divider_color", ThemeFullPack.withAlphaHex(textMain, "1A"));
        c.put("external_entry_background_color", cardOff);
        c.put("external_entry_primary_text_color", textMain);
        c.put("secondary_panel_background_color", panelBg);
        c.put("qs_customize_entry_button_background_color", btnBg);
        c.put("qs_customize_entry_button_text_color", textMain);
        c.put("media_player_title_text_color", textMain);
        c.put("media_player_artist_text_color", textDim);
        c.put("media_player_empty_state_text_color", textDim);
        c.put("miplay_detail_header_title_text_color", textMain);
        c.put("miplay_detail_header_subtitle_text_color", textDim);
        c.put("miplay_detail_header_no_play_text_color", textDim);
        c.put("miplay_detail_header_hint_text_color", textDim);
        c.put("miplay_detail_header_action", textMain);
        c.put("miplay_detail_header_action_disabled", textUnavail);
        c.put("miplay_detail_item_primary_text_color", textMain);
        c.put("miplay_detail_item_selected_color", acc);
        c.put("miplay_detail_item_unselected_background_color", btnBg);
        c.put("miplay_media_progress_bar_foreground_primary_color", acc);
        c.put("miplay_media_progress_bar_background_primary_color", cardOff);
        c.put("miplay_volume_bar_primary_color", acc);
        c.put("miplay_volume_bar_bg_color", cardOff);
        c.put("miplay_detail_volume_icon_color", iconOff);
        c.put("miui_volume_bg_color_collapse", panelBg);
        c.put("miui_volume_expand_background_cc", panelBg);
        c.put("miui_volume_seekbar_bg_color_cc", cardOff);
        c.put("miui_volume_disabled_color", textUnavail);
        c.put("miui_volume_disabled_color_cc", textUnavail);
        c.put("miui_volume_expand_button_color_cc", textDim);
        c.put("miui_volume_tint_light_alpha", textDim);
        c.put("miui_volume_color_btn_seleted", acc);
        return c;
    }

    private static LinkedHashMap<String, String> sysuiColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String accFg = accentFg(m, dark, acc);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = ThemeFullPack.withAlphaHex(dark ? m.surfaceCardDark : m.surfaceCardLight, "EE");
        String headsUpBg = ThemeFullPack.withAlphaHex(dark ? m.surfaceCardDark : m.surfaceCardLight, "F5");
        String btnBg = ThemeFullPack.withAlphaHex(textMain, "1A");
        String trackBg = dark ? m.qsInactiveBgDark : m.qsInactiveBgLight;
        String strokeCol = ThemeFullPack.withAlphaHex(dark ? m.textPrimaryDark : m.accentSecondary, "30");
        String sbTint = dark ? m.statusBarTintDark : m.statusBarTintLight;
        String surfaceCard = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String surfaceWin = dark ? m.surfaceDark : m.surfaceLight;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("system_neutral1_900", textMain);
        c.put("system_neutral2_700", textDim);
        c.put("notification_bg_color", cardBg);
        c.put("notification_action_bg_color", cardBg);
        c.put("notification_primary_text_color_light", textMain);
        c.put("notification_secondary_text_color_light", textDim);
        c.put("notification_time_color", textDim);
        c.put("notification_action_text_color", acc);
        c.put("notification_heads_up_bg_color", headsUpBg);
        c.put("optimized_transparent_heads_up_notification_bg_color", headsUpBg);
        c.put("notification_heads_up_bg_stroke_color", ThemeFullPack.withAlphaHex(m.accentSecondary, "30"));
        c.put("notification_progress_horizontal_bg_color", trackBg);
        c.put("notification_progress_horizontal_progress_color", acc);
        c.put("hybrid_overflow_number_bg", btnBg);
        c.put("qs_control_header_clock_color", textMain);
        c.put("qs_control_header_date_color", textDim);
        c.put("qs_control_header_tiles_title_color", textMain);
        c.put("control_center_detail_background_color", cardBg);
        c.put("control_center_detail_title_text_color", textMain);
        c.put("control_center_detail_button_text_color", accFg);
        c.put("control_center_detail_button_background_color_n", acc);
        c.put("control_center_detail_item_selectable_background_color_s", acc);
        c.put("recent_tick_anim_color", m.dialerCallBtn);
        c.put("clickable_toast_text_color", textMain);
        c.put("notification_bg_stroke_color", strokeCol);
        c.put("notification_divider_color", ThemeFullPack.withAlphaHex(textMain, "14"));
        c.put("notification_guts_bg_color", cardBg);
        c.put("status_bar_clock_text_color", sbTint);
        c.put("status_bar_icon_color", sbTint);
        c.put("keyguard_indication_text_color", m.hintColor);
        c.put("volume_slider_progress_color", acc);
        c.put("volume_slider_track_color", trackBg);
        c.put("qs_tile_active_color", m.qsActiveBg);
        c.put("qs_tile_inactive_color", trackBg);
        c.put("battery_meter_fill_color", acc);
        c.put("battery_meter_charging_color", m.dialerCallBtn);
        c.put("notification_media_bg_color", cardBg);
        c.put("notification_media_title_color", textMain);
        c.put("notification_media_subtitle_color", textDim);
        c.put("notification_media_progress_color", acc);
        c.put("notification_media_progress_bg_color", trackBg);
        c.put("brightness_slider_progress_color", acc);
        c.put("brightness_slider_track_color", trackBg);
        c.put("volume_panel_bg_color", cardBg);
        c.put("keyguard_pin_key_text_color", textMain);
        c.put("keyguard_pin_dot_color", acc);
        c.put("dark_mode_icon_color_single_tone", m.statusBarTintLight);
        c.put("light_mode_icon_color_single_tone", m.statusBarTintDark);
        c.put("notification_primary_text_color_current", textMain);
        c.put("fold_notif_entrance_text_color", textMain);
        c.put("modal_dialog_bg_color", cardBg);
        c.put("modal_dialog_title", textMain);
        c.put("modal_dialog_message", textMain);
        c.put("modal_dialog_icon", textMain);
        c.put("miuix_default_color_on_surface_light", textMain);
        c.put("miuix_appcompat_dialog_default_bg_color_light", cardBg);
        c.put("miuix_appcompat_dialog_default_title_text_color_light", textMain);
        c.put("miuix_appcompat_dialog_default_message_text_color_light", textMain);
        c.put("miuix_appcompat_dialog_default_button_text_color_light", textMain);
        c.put("miuix_appcompat_dialog_default_button_bg_primary_color_normal_light", acc);
        c.put("miuix_appcompat_dialog_default_button_text_color_guide_normal_light", accFg);
        c.put("miuix_appcompat_button_bg_color_normal_light", btnBg);
        c.put("notification_modal_ok_btn_blend_color", acc);
        c.put("miui_notification_modal_menu_text_color", textMain);
        c.put("control_center_detail_item_selectable_background_color_n", btnBg);
        c.put("control_center_detail_button_background_color_p", accP);
        c.put("control_center_detail_item_title_text_color_n", textMain);
        c.put("control_center_detail_item_summary_text_color_n", textDim);
        c.put("control_center_detail_item_title_text_color_s", accFg);
        c.put("control_center_detail_item_summary_text_color_s", ThemeFullPack.withAlphaHex(accFg, "CC"));
        c.put("notification_group_collapsed_header", textMain);
        c.put("system_surface_container_light", surfaceCard);
        c.put("system_surface_bright_light", surfaceWin);
        c.put("system_on_surface_light", textMain);
        c.put("system_surface_container_high_light", ThemeFullPack.blendHex(surfaceCard, textMain, 0.06));
        c.put("system_surface_container_highest_light", ThemeFullPack.blendHex(surfaceCard, textMain, 0.10));
        c.put("system_neutral1_200", ThemeFullPack.withAlphaHex(textMain, dark ? "33" : "24"));
        c.put("system_accent1_600", acc);
        c.put("system_on_surface_variant_light", textDim);
        c.put("system_outline_light", textDim);
        c.put("primary_text_default_material_light", textMain);
        c.put("notification_default_color_light", textMain);
        c.put("materialColorPrimary", acc);
        return c;
    }

    private static LinkedHashMap<String, String> homeColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String accFg = accentFg(m, dark, acc);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String menuBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String hotseatBg = ThemeFullPack.withAlphaHex(dark ? m.folderBgDark : m.folderBgLight, "CC");
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("icon_title_text_light", m.folderTextDark);
        c.put("icon_title_text_dark", m.folderTextLight);
        c.put("icon_notification_message_bg_color", acc);
        c.put("icon_message_text", m.qsIconActive);
        c.put("checkWidgetDisableDrawableBackgroundColor", menuBg);
        c.put("miuix_appcompat_checkbox_btn_on_foreground_color_light", m.qsIconActive);
        c.put("miuix_color_blue_light_primary_default", acc);
        c.put("search_bar_bg_color_light", ThemeFullPack.withAlphaHex(m.surfaceCardLight, "D8"));
        c.put("search_bar_stroke_color_light", ThemeFullPack.withAlphaHex(m.accentSecondary, "38"));
        c.put("search_bar_bg_color_dark", ThemeFullPack.withAlphaHex(m.surfaceCardDark, "D8"));
        c.put("search_bar_stroke_color_dark", ThemeFullPack.withAlphaHex(m.textPrimaryDark, "2A"));
        c.put("recent_tv_small_window_background_color", ThemeFullPack.withAlphaHex(menuBg, "52"));
        c.put("recents_tv_small_window_text_color", m.textPrimaryDark);
        c.put("task_manager_no_recents_text", ThemeFullPack.withAlphaHex(m.textPrimaryDark, "99"));
        c.put("recent_menu_bg_color", menuBg);
        c.put("recent_tick_anim_color", m.dialerCallBtn);
        c.put("task_manager_text", m.textPrimaryDark);
        c.put("txt_memory_info_color", m.textPrimaryDark);
        c.put("folder_2x2_background_normal_color_light", m.folderBgLight);
        c.put("folder_2x2_background_normal_color_dark", m.folderBgDark);
        c.put("folder_2x2_background_stroke_color_light", ThemeFullPack.withAlphaHex(m.accentSecondary, "40"));
        c.put("folder_2x2_background_stroke_color_dark", ThemeFullPack.withAlphaHex(m.textPrimaryDark, "33"));
        c.put("folder_picker_color_light", m.folderBgLight);
        c.put("folder_picker_color_dark", m.folderBgDark);
        c.put("folder_badge_color", acc);
        c.put("indicator_color", m.indicatorActive);
        c.put("hotseat_background_color", hotseatBg);
        c.put("folder_title_text_color", dark ? m.folderTextDark : m.folderTextLight);
        c.put("folder_background_color", dark ? m.folderBgDark : m.folderBgLight);
        c.put("page_indicator_selected_color", m.indicatorActive);
        c.put("page_indicator_normal_color", m.indicatorInactive);
        c.put("edit_mode_bottom_bar_bg_color", menuBg);
        c.put("recent_clear_button_bg_color", acc);
        c.put("recent_clear_button_tint_color", accFg);
        c.put("grid_cell_activate", ThemeFullPack.withAlphaHex(m.textPrimaryDark, "99"));
        c.put("miuix_color_blue_light_level1", acc);
        c.put("miuix_color_white_level1", "#FFFFFFFF");
        c.put("miuix_appcompat_dialog_default_checkbox_btn_on_background_color_light", acc);
        c.put("miuix_appcompat_dialog_default_checkbox_btn_on_foreground_color_light", m.qsIconActive);
        return c;
    }

    private static LinkedHashMap<String, String> fliphomeColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        LinkedHashMap<String, String> c = miuixSharedColors(m, dark);
        c.put("icon_title_text_light", m.folderTextDark);
        c.put("icon_title_text_dark", m.folderTextLight);
        c.put("icon_notification_message_bg_color", acc);
        c.put("icon_message_text", m.qsIconActive);
        c.put("fliphome_window_bg_color", winBg);
        c.put("fliphome_card_bg_color", cardBg);
        c.put("fliphome_primary_text_color", textMain);
        c.put("fliphome_secondary_text_color", textDim);
        c.put("fliphome_accent_color", acc);
        c.put("fliphome_indicator_active_color", m.indicatorActive);
        c.put("fliphome_indicator_inactive_color", m.indicatorInactive);
        c.put("recent_menu_bg_color", cardBg);
        c.put("recent_tick_anim_color", m.dialerCallBtn);
        c.put("task_manager_text", m.textPrimaryDark);
        c.put("txt_memory_info_color", m.textPrimaryDark);
        return c;
    }

    private static LinkedHashMap<String, String> settingsColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.settingsCardDark : m.settingsCardLight;
        String winBg = dark ? m.settingsBgDark : m.settingsBgLight;
        String editBg = dark ? m.surfaceDark : ThemeFullPack.blendHex(m.settingsBgLight, m.accentSecondary, 0.08);
        String offBar = ThemeFullPack.withAlphaHex(textMain, "24");
        String divCol = ThemeFullPack.withAlphaHex(textMain, "14");
        String sliderOffThumb = isDarkHex(m.surfaceCardLight) ? m.qsIconActive : m.surfaceCardLight;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("miuix_preference_primary_text_color_light", textMain);
        c.put("miuix_preference_secondary_text_color_light", textDim);
        c.put("miuix_preference_category_text_color_light", textDim);
        c.put("miuix_appcompat_action_bar_title_text_color_light", textMain);
        c.put("miuix_color_blue_light_primary_default", acc);
        c.put("miuix_color_blue_light_primary_hover", accP);
        c.put("miuix_color_blue_light_primary_pressed", accP);
        c.put("miuix_color_blue_light_secondary_default", ThemeFullPack.withAlphaHex(acc, "1A"));
        c.put("miuix_color_blue_light_level1", acc);
        c.put("miuix_default_color_surface_light", winBg);
        c.put("miuix_default_color_surface_high_light", cardBg);
        c.put("miuix_preference_card_group_background_color_light", cardBg);
        c.put("miuix_recyclerview_card_group_background_light", cardBg);
        c.put("miuix_bottom_sheet_default_bg_color_light", cardBg);
        c.put("miuix_appcompat_dialog_default_bg_color_light", cardBg);
        c.put("miuix_appcompat_dialog_default_title_text_color_light", textMain);
        c.put("miuix_appcompat_dialog_default_button_bg_primary_color_normal_light", acc);
        c.put("miuix_appcompat_dialog_default_checkbox_btn_on_background_color_light", acc);
        c.put("miuix_appcompat_bottom_menu_bg_light", cardBg);
        c.put("miuix_appcompat_suspend_menu_bg_light", cardBg);
        c.put("miuix_appcompat_action_bar_floating_mask_color", winBg);
        c.put("miuix_appcompat_split_action_bar_mask_color_light", winBg);
        c.put("miuix_appcompat_edit_text_bg_color_light", editBg);
        c.put("miuix_appcompat_list_text_color_normal_light", textMain);
        c.put("miuix_preference_right_text_color_normal_light", textDim);
        c.put("my_device_info_item_summary_color", textDim);
        c.put("card_view_background_color", cardBg);
        c.put("card_view_title_color", textMain);
        c.put("card_view_checked_color", acc);
        c.put("card_view_value_color", textMain);
        c.put("miuix_appcompat_sliding_button_bar_off_normal_color_light", offBar);
        c.put("miuix_appcompat_sliding_button_bar_on_light", acc);
        c.put("miuix_appcompat_sliding_btn_slider_on_normal_color_light", m.qsIconActive);
        c.put("miuix_appcompat_sliding_btn_slider_off_normal_color_light", sliderOffThumb);
        c.put("miuix_appcompat_button_bg_color_normal_light", offBar);
        c.put("miuix_preference_first_last_divider_line_light", divCol);
        c.put("miuix_preference_highlight_bg_color", ThemeFullPack.withAlphaHex(acc, "18"));
        c.put("navigation_bar_color", cardBg);
        c.put("main_page_background", winBg);
        c.put("settings_window_bg_color", winBg);
        c.put("device_info_banner_bg_color", cardBg);
        c.put("device_info_title_text_color", textMain);
        c.put("device_info_summary_text_color", textDim);
        c.put("search_bar_bg_color", editBg);
        c.put("search_bar_hint_text_color", textDim);
        return c;
    }

    private static LinkedHashMap<String, String> contactsColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.dialerKeyBgDark : m.dialerKeyBgLight;
        String dialBg = dark ? m.dialerBgDark : m.dialerBgLight;
        String offBar = ThemeFullPack.withAlphaHex(textMain, "1F");
        String divCol = ThemeFullPack.withAlphaHex(textMain, "14");
        String sliderOffThumb = isDarkHex(m.surfaceCardLight) ? m.qsIconActive : m.surfaceCardLight;
        String filterBg = dark ? ThemeFullPack.withAlphaHex(textMain, "24") : cardBg;
        String filterTabBg = ThemeFullPack.withAlphaHex(textMain, dark ? "24" : "0F");
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("contacts_accent_color", acc);
        c.put("dialer_title_text_color", textMain);
        c.put("dialer_item_number_color", textMain);
        c.put("dialer_item_letter_color", textDim);
        c.put("dialer_digits_location_text_color", textDim);
        c.put("dialer_menu_item_bg_color_fixed", offBar);
        c.put("miuix_color_blue_light_primary_default", acc);
        c.put("miuix_color_blue_light_secondary_default", ThemeFullPack.withAlphaHex(acc, dark ? "33" : "1A"));
        c.put("miuix_color_blue_light_level1", acc);
        c.put("miuix_default_color_surface_light", dialBg);
        c.put("miuix_default_color_on_surface_light", textMain);
        c.put("miuix_default_color_action_icon_tint_light", textMain);
        c.put("miuix_appcompat_action_bar_title_text_color_light", textMain);
        c.put("miuix_appcompat_bottom_menu_bg_light", cardBg);
        c.put("miuix_appcompat_suspend_menu_bg_light", cardBg);
        c.put("miuix_appcompat_dialog_default_bg_color_light", cardBg);
        c.put("miuix_appcompat_edit_text_bg_color_light", dialBg);
        c.put("miuix_appcompat_sliding_button_bar_off_normal_color_light", offBar);
        c.put("miuix_appcompat_sliding_button_bar_on_light", acc);
        c.put("miuix_appcompat_sliding_btn_slider_on_normal_color_light", m.qsIconActive);
        c.put("miuix_appcompat_sliding_btn_slider_off_normal_color_light", sliderOffThumb);
        c.put("miuix_preference_primary_text_color_light", textMain);
        c.put("miuix_preference_secondary_text_color_light", textDim);
        c.put("miuix_preference_card_group_background_color_light", cardBg);
        c.put("miuix_recyclerview_card_group_background_light", cardBg);
        c.put("miuix_appcompat_list_text_color_normal_light", textMain);
        c.put("miuix_appcompat_list_secondary_text_color_normal_light", textDim);
        c.put("contact_title_color", textMain);
        c.put("contact_detail_list_item_firstly_text_color", textMain);
        c.put("color_log_item_title_tv", textMain);
        c.put("miuix_navigator_bottom_tab_light", textMain);
        c.put("miuix_navigator_bottom_tab_unchecked_light", ThemeFullPack.withAlphaHex(textMain, dark ? "80" : "66"));
        c.put("fab_white_background", cardBg);
        c.put("miuix_appcompat_filter_sort_view_bg_color_light", filterBg);
        c.put("miuix_appcompat_filter_sort_tab_view_bg_color_light", filterTabBg);
        c.put("miuix_appcompat_filter_sort_tab_view_text_normal_light", textMain);
        c.put("miuix_appcompat_filter_sort_tab_view_text_selected_light", textMain);
        c.put("contacts_window_bg_color", dialBg);
        c.put("dialer_bg_color", dialBg);
        c.put("dialer_key_bg_color", cardBg);
        c.put("dialer_key_bg_pressed_color", ThemeFullPack.withAlphaHex(acc, "24"));
        c.put("dialer_call_btn_bg_color", m.dialerCallBtn);
        c.put("dialer_tab_text_selected_color", acc);
        c.put("dialer_tab_text_normal_color", textDim);
        c.put("contacts_list_divider_color", divCol);
        c.put("dialer_divider_color", divCol);
        return c;
    }

    private static LinkedHashMap<String, String> mmsColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        String editBg = dark ? m.mmsBubbleInDark : m.mmsBubbleInLight;
        String offBar = ThemeFullPack.withAlphaHex(textMain, "1F");
        String divCol = ThemeFullPack.withAlphaHex(textMain, "14");
        String filterBg = dark ? ThemeFullPack.withAlphaHex(textMain, "24") : cardBg;
        String filterTabBg = ThemeFullPack.withAlphaHex(textMain, dark ? "24" : "0F");
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("miuix_appcompat_action_bar_title_text_color_light", textMain);
        c.put("miuix_preference_primary_text_color_light", textMain);
        c.put("conversation_date_color", textDim);
        c.put("miuix_preference_secondary_text_color_light", textDim);
        c.put("miuix_color_blue_light_primary_default", acc);
        c.put("miuix_color_blue_light_secondary_default", ThemeFullPack.withAlphaHex(acc, "1A"));
        c.put("miuix_color_blue_light_level1", acc);
        c.put("miuix_default_color_surface_light", winBg);
        c.put("miuix_default_color_surface_high_light", cardBg);
        c.put("miuix_appcompat_bottom_menu_bg_light", cardBg);
        c.put("miuix_appcompat_suspend_menu_bg_light", cardBg);
        c.put("miuix_appcompat_action_bar_floating_mask_color", winBg);
        c.put("miuix_appcompat_split_action_bar_mask_color_light", winBg);
        c.put("miuix_appcompat_dialog_default_bg_color_light", cardBg);
        c.put("miuix_appcompat_edit_text_bg_color_light", editBg);
        c.put("miuix_preference_card_group_background_color_light", cardBg);
        c.put("miuix_recyclerview_card_group_background_light", cardBg);
        c.put("border_color", divCol);
        c.put("new_border_color", divCol);
        c.put("new_card_body_bg", ThemeFullPack.withAlphaHex(cardBg, "E6"));
        c.put("miuix_appcompat_sliding_button_bar_off_normal_color_light", offBar);
        c.put("miuix_appcompat_sliding_button_bar_on_light", acc);
        c.put("miuix_appcompat_sliding_btn_slider_on_normal_color_light", m.qsIconActive);
        c.put("miuix_navigator_background_color_light", cardBg);
        c.put("miuix_navigator_item_color_normal_light", textDim);
        c.put("miuix_navigator_item_color_pressed_light", textDim);
        c.put("miuix_navigator_item_color_selected_light", acc);
        c.put("miuix_navigator_overlay_select_light", ThemeFullPack.withAlphaHex(acc, dark ? "26" : "18"));
        c.put("miuix_navigator_overlay_touch_select_light", ThemeFullPack.withAlphaHex(acc, dark ? "38" : "28"));
        c.put("miuix_appcompat_filter_sort_view_bg_color_light", filterBg);
        c.put("miuix_appcompat_filter_sort_tab_view_bg_color_light", filterTabBg);
        c.put("miuix_appcompat_filter_sort_tab_view_text_normal_light", textMain);
        c.put("miuix_appcompat_filter_sort_tab_view_text_selected_light", textMain);
        c.put("fab_bg_color", acc);
        c.put("message_bubble_in_bg_n", editBg);
        c.put("verfication_card_bottom_button_bg", ThemeFullPack.withAlphaHex(acc, "1A"));
        c.put("mms_window_bg_color", winBg);
        c.put("message_bubble_out_text_color", m.mmsBubbleOutText);
        c.put("message_bubble_in_text_color", textMain);
        c.put("conversation_title_color", textMain);
        c.put("conversation_snippet_color", textDim);
        c.put("verification_code_bg_color", ThemeFullPack.withAlphaHex(acc, "1A"));
        c.put("verification_code_text_color", acc);
        c.put("recent_recipient_text_bg_color", cardBg);
        c.put("mms_input_bg_color", editBg);
        c.put("mms_send_btn_bg_color", acc);
        return c;
    }

    private static LinkedHashMap<String, String> securityColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        String trackBg = dark ? m.qsInactiveBgDark : m.qsInactiveBgLight;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("notification_memory_text", textMain);
        c.put("notification_title_text_color", textMain);
        c.put("notification_memory_summary", textDim);
        c.put("security_accent_color", acc);
        c.put("security_window_bg_color", winBg);
        c.put("security_card_bg_color", cardBg);
        c.put("security_primary_text_color", textMain);
        c.put("security_secondary_text_color", textDim);
        c.put("power_optimize_accent_color", m.dialerCallBtn);
        c.put("memory_progress_color", acc);
        c.put("memory_progress_bg_color", trackBg);
        c.putAll(miuixSharedColors(m, dark));
        return c;
    }

    private static LinkedHashMap<String, String> incalluiColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String dialBg = dark ? m.dialerBgDark : m.dialerBgLight;
        String keyBg = dark ? m.dialerKeyBgDark : m.dialerKeyBgLight;
        LinkedHashMap<String, String> c = miuixSharedColors(m, dark);
        c.put("background", dialBg);
        c.put("call_card_primary_text_color", textMain);
        c.put("call_card_secondary_text_color", textDim);
        c.put("incall_window_bg_color", dialBg);
        c.put("incall_call_answer_btn_color", m.dialerCallBtn);
        c.put("incall_call_reject_btn_color", "#FFD94E4E");
        c.put("incall_action_btn_bg_color", ThemeFullPack.withAlphaHex(textMain, "1A"));
        c.put("incall_action_btn_active_bg_color", acc);
        c.put("incall_action_btn_text_color", textMain);
        c.put("incall_dialpad_key_bg_color", keyBg);
        c.put("incall_avatar_bg_color", keyBg);
        return c;
    }

    private static LinkedHashMap<String, String> deskclockColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        String trackBg = dark ? m.qsInactiveBgDark : m.qsInactiveBgLight;
        LinkedHashMap<String, String> c = miuixSharedColors(m, dark);
        c.put("desk_clock_background", winBg);
        c.put("desk_clock_primary_text_color", textMain);
        c.put("desk_clock_secondary_text_color", textDim);
        c.put("alarm_time_text_color", textMain);
        c.put("alarm_activated_color", acc);
        c.put("alarm_unchecked_color", textDim);
        c.put("alarm_list_bg_color", cardBg);
        c.put("alarm_alert_bg_color", m.surfaceDark);
        c.put("timer_digit_color", acc);
        c.put("timer_progress_color", acc);
        c.put("timer_progress_bg_color", trackBg);
        c.put("stopwatch_lap_text_color", textDim);
        return c;
    }

    private static LinkedHashMap<String, String> calculatorColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String accFg = accentFg(m, dark, acc);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        String keyBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String opBg = dark ? m.qsInactiveBgDark : m.qsInactiveBgLight;
        String fnBg = ThemeFullPack.blendHex(opBg, m.accentSecondary, 0.14);
        LinkedHashMap<String, String> c = miuixSharedColors(m, dark);
        c.put("calculator_window_bg_color", winBg);
        c.put("calculator_display_bg_color", winBg);
        c.put("calculator_expression_text_color", textDim);
        c.put("calculator_result_text_color", textMain);
        c.put("calculator_btn_number_bg_color", keyBg);
        c.put("calculator_btn_number_text_color", textMain);
        c.put("calculator_btn_operator_bg_color", opBg);
        c.put("calculator_btn_operator_text_color", acc);
        c.put("calculator_btn_equal_bg_color", acc);
        c.put("calculator_btn_equal_text_color", accFg);
        c.put("calculator_btn_function_bg_color", fnBg);
        c.put("calculator_btn_function_text_color", textMain);
        c.put("calculator_divider_color", ThemeFullPack.withAlphaHex(textMain, "14"));
        return c;
    }

    private static LinkedHashMap<String, String> calendarColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String accFg = accentFg(m, dark, acc);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        LinkedHashMap<String, String> c = miuixSharedColors(m, dark);
        c.put("calendar_window_bg_color", winBg);
        c.put("calendar_card_bg_color", cardBg);
        c.put("calendar_today_bg_color", acc);
        c.put("calendar_today_text_color", accFg);
        c.put("calendar_selected_bg_color", ThemeFullPack.withAlphaHex(acc, "24"));
        c.put("calendar_selected_text_color", acc);
        c.put("calendar_holiday_text_color", "#FFD94E4E");
        c.put("calendar_workday_text_color", m.accentSecondary);
        c.put("calendar_weekend_text_color", textDim);
        c.put("calendar_event_dot_color", acc);
        c.put("calendar_lunar_text_color", textDim);
        c.put("calendar_header_text_color", textMain);
        c.put("calendar_divider_color", ThemeFullPack.withAlphaHex(textMain, "14"));
        return c;
    }

    private static LinkedHashMap<String, String> notesColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String accFg = accentFg(m, dark, acc);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        LinkedHashMap<String, String> c = miuixSharedColors(m, dark);
        c.put("notes_window_bg_color", winBg);
        c.put("notes_card_bg_color", cardBg);
        c.put("notes_editor_bg_color", cardBg);
        c.put("notes_toolbar_bg_color", cardBg);
        c.put("notes_toolbar_icon_color", textMain);
        c.put("notes_title_text_color", textMain);
        c.put("notes_body_text_color", textMain);
        c.put("notes_date_text_color", textDim);
        c.put("notes_accent_color", acc);
        c.put("notes_fab_bg_color", acc);
        c.put("notes_fab_icon_color", accFg);
        c.put("notes_checkbox_checked_color", acc);
        c.put("notes_divider_color", ThemeFullPack.withAlphaHex(textMain, "14"));
        return c;
    }

    private static LinkedHashMap<String, String> weatherColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = ThemeFullPack.withAlphaHex(dark ? m.surfaceCardDark : m.surfaceCardLight, "E6");
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        String strokeCol = ThemeFullPack.withAlphaHex(dark ? m.textPrimaryDark : m.accentSecondary, "2E");
        LinkedHashMap<String, String> c = miuixSharedColors(m, dark);
        c.put("weather_window_bg_color", winBg);
        c.put("weather_card_bg_color", cardBg);
        c.put("weather_card_stroke_color", strokeCol);
        c.put("weather_primary_text_color", textMain);
        c.put("weather_secondary_text_color", textDim);
        c.put("weather_temp_text_color", textMain);
        c.put("weather_accent_color", acc);
        c.put("weather_aqi_good_color", m.dialerCallBtn);
        c.put("weather_chart_line_color", acc);
        c.put("weather_chart_fill_color", ThemeFullPack.withAlphaHex(acc, "28"));
        c.put("weather_divider_color", ThemeFullPack.withAlphaHex(textMain, "14"));
        return c;
    }

    private static LinkedHashMap<String, String> fileexplorerColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        String trackBg = dark ? m.qsInactiveBgDark : m.qsInactiveBgLight;
        LinkedHashMap<String, String> c = miuixSharedColors(m, dark);
        c.put("fileexplorer_window_bg_color", winBg);
        c.put("fileexplorer_action_bar_bg_color", cardBg);
        c.put("fileexplorer_card_bg_color", cardBg);
        c.put("fileexplorer_primary_text_color", textMain);
        c.put("fileexplorer_secondary_text_color", textDim);
        c.put("fileexplorer_accent_color", acc);
        c.put("fileexplorer_storage_progress_color", acc);
        c.put("fileexplorer_storage_track_color", trackBg);
        c.put("fileexplorer_divider_color", ThemeFullPack.withAlphaHex(textMain, "14"));
        return c;
    }

    private static LinkedHashMap<String, String> thememanagerColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String accFg = accentFg(m, dark, acc);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        LinkedHashMap<String, String> c = miuixSharedColors(m, dark);
        c.put("thememanager_window_bg_color", winBg);
        c.put("thememanager_card_bg_color", cardBg);
        c.put("thememanager_primary_text_color", textMain);
        c.put("thememanager_secondary_text_color", textDim);
        c.put("thememanager_accent_color", acc);
        c.put("thememanager_tab_selected_color", acc);
        c.put("thememanager_tab_normal_color", textDim);
        c.put("thememanager_apply_btn_bg_color", acc);
        c.put("thememanager_apply_btn_text_color", accFg);
        c.put("thememanager_divider_color", ThemeFullPack.withAlphaHex(textMain, "14"));
        return c;
    }

    private static LinkedHashMap<String, String> galleryColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        LinkedHashMap<String, String> c = miuixSharedColors(m, dark);
        c.put("gallery_window_bg_color", winBg);
        c.put("gallery_card_bg_color", cardBg);
        c.put("gallery_action_bar_bg_color", cardBg);
        c.put("gallery_primary_text_color", textMain);
        c.put("gallery_secondary_text_color", textDim);
        c.put("gallery_accent_color", acc);
        c.put("gallery_tab_selected_color", acc);
        c.put("gallery_tab_normal_color", textDim);
        c.put("gallery_divider_color", ThemeFullPack.withAlphaHex(textMain, "14"));
        c.put("gallery_photo_bg_color", m.surfaceDark);
        return c;
    }

    private static LinkedHashMap<String, String> powerkeeperColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accP = darkAccentPressed(m, dark);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        String trackBg = dark ? m.qsInactiveBgDark : m.qsInactiveBgLight;
        LinkedHashMap<String, String> c = miuixSharedColors(m, dark);
        c.put("powerkeeper_window_bg_color", winBg);
        c.put("powerkeeper_card_bg_color", cardBg);
        c.put("powerkeeper_primary_text_color", textMain);
        c.put("powerkeeper_secondary_text_color", textDim);
        c.put("powerkeeper_accent_color", acc);
        c.put("powerkeeper_battery_normal_color", m.dialerCallBtn);
        c.put("powerkeeper_battery_saving_color", "#FFE8A838");
        c.put("powerkeeper_battery_low_color", "#FFD94E4E");
        c.put("powerkeeper_progress_track_color", trackBg);
        c.put("powerkeeper_divider_color", ThemeFullPack.withAlphaHex(textMain, "14"));
        return c;
    }

    private static LinkedHashMap<String, String> soundrecorderColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        String trackBg = dark ? m.qsInactiveBgDark : m.qsInactiveBgLight;
        LinkedHashMap<String, String> c = miuixSharedColors(m, dark);
        c.put("soundrecorder_window_bg_color", winBg);
        c.put("soundrecorder_card_bg_color", cardBg);
        c.put("soundrecorder_primary_text_color", textMain);
        c.put("soundrecorder_secondary_text_color", textDim);
        c.put("soundrecorder_timer_text_color", textMain);
        c.put("soundrecorder_wave_color", acc);
        c.put("soundrecorder_wave_inactive_color", trackBg);
        c.put("soundrecorder_record_btn_color", "#FFD94E4E");
        c.put("soundrecorder_accent_color", acc);
        c.put("soundrecorder_divider_color", ThemeFullPack.withAlphaHex(textMain, "14"));
        return c;
    }

    private static LinkedHashMap<String, String> playerColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        String trackBg = dark ? m.qsInactiveBgDark : m.qsInactiveBgLight;
        LinkedHashMap<String, String> c = miuixSharedColors(m, dark);
        c.put("player_window_bg_color", winBg);
        c.put("player_card_bg_color", cardBg);
        c.put("player_mini_bar_bg_color", cardBg);
        c.put("player_title_text_color", textMain);
        c.put("player_subtitle_text_color", textDim);
        c.put("player_lyric_active_color", acc);
        c.put("player_lyric_normal_color", textDim);
        c.put("player_seek_progress_color", acc);
        c.put("player_seek_track_color", trackBg);
        c.put("player_divider_color", ThemeFullPack.withAlphaHex(textMain, "14"));
        return c;
    }

    private static LinkedHashMap<String, String> browserColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        String trackBg = dark ? m.qsInactiveBgDark : m.qsInactiveBgLight;
        LinkedHashMap<String, String> c = miuixSharedColors(m, dark);
        c.put("browser_window_bg_color", winBg);
        c.put("browser_toolbar_bg_color", cardBg);
        c.put("browser_url_bar_bg_color", trackBg);
        c.put("browser_url_text_color", textMain);
        c.put("browser_hint_text_color", textDim);
        c.put("browser_tab_selected_color", acc);
        c.put("browser_tab_normal_color", textDim);
        c.put("browser_progress_color", acc);
        c.put("browser_progress_track_color", trackBg);
        c.put("browser_divider_color", ThemeFullPack.withAlphaHex(textMain, "14"));
        return c;
    }

    private static LinkedHashMap<String, String> compassColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        LinkedHashMap<String, String> c = miuixSharedColors(m, dark);
        c.put("compass_window_bg_color", winBg);
        c.put("compass_card_bg_color", cardBg);
        c.put("compass_degree_text_color", textMain);
        c.put("compass_direction_text_color", textDim);
        c.put("compass_north_accent_color", acc);
        c.put("compass_scale_color", textDim);
        c.put("compass_divider_color", ThemeFullPack.withAlphaHex(textMain, "14"));
        return c;
    }

    private static LinkedHashMap<String, String> installerColors(ThemeArchive.FullThemeMeta m, boolean dark) {
        String acc = darkAccent(m, dark);
        String accFg = accentFg(m, dark, acc);
        String textMain = dark ? m.textPrimaryDark : m.textPrimaryLight;
        String textDim = dark ? m.textSecondaryDark : m.textSecondaryLight;
        String cardBg = dark ? m.surfaceCardDark : m.surfaceCardLight;
        String winBg = dark ? m.surfaceDark : m.surfaceLight;
        String trackBg = dark ? m.qsInactiveBgDark : m.qsInactiveBgLight;
        LinkedHashMap<String, String> c = miuixSharedColors(m, dark);
        c.put("installer_window_bg_color", winBg);
        c.put("installer_card_bg_color", cardBg);
        c.put("installer_title_text_color", textMain);
        c.put("installer_summary_text_color", textDim);
        c.put("installer_accent_color", acc);
        c.put("installer_btn_bg_color", acc);
        c.put("installer_btn_text_color", accFg);
        c.put("installer_warning_color", "#FFE8A838");
        c.put("installer_progress_color", acc);
        c.put("installer_progress_track_color", trackBg);
        c.put("installer_divider_color", ThemeFullPack.withAlphaHex(textMain, "14"));
        return c;
    }

    private static String xiaomiAodXml(ThemeArchive.FullThemeMeta m, boolean hasFont) {
        String fontAttr = hasFont ? " fontPath=\"digits.ttf\"" : "";
        String aodTime = ThemeFullPack.blendHex("#FF8E95A0", m.accent, 0.18);
        String aodDim = ThemeFullPack.blendHex("#FF626872", m.accent, 0.12);
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<Aod version=\"2\" frameRate=\"1\" screenWidth=\"1080\" useVariableUpdater=\"DateTime.Minute\">\n"
                + "  <Rectangle x=\"0\" y=\"0\" w=\"1080\" h=\"#screen_height\" fillColor=\"#FF000000\"/>\n"
                + "  <Group y=\"(#minute%3-1)*8\">\n"
                + "    <Image x=\"540\" y=\"520\" w=\"216\" h=\"216\" align=\"center\" alignV=\"center\" src=\"aod_emblem.png\"/>\n"
                + "    <DateTime x=\"540\" y=\"760\" align=\"center\" alignV=\"center\" size=\"136\" color=\"" + aodTime + "\"" + fontAttr + " format=\"HH:mm\"/>\n"
                + "    <DateTime x=\"540\" y=\"852\" align=\"center\" alignV=\"center\" size=\"34\" color=\"" + aodDim + "\" format=\"M月d日 EEEE\"/>\n"
                + "    <Text x=\"540\" y=\"924\" align=\"center\" alignV=\"center\" size=\"26\" color=\"" + aodDim + "\" format=\"电量 %d%%\" paras=\"#battery_level\"/>\n"
                + "  </Group>\n"
                + "</Aod>\n";
    }

    private static String xiaomiClock1x2Xml(ThemeArchive.FullThemeMeta m, boolean hasFont) {
        int cardRad = "voxel".equals(m.styleVariant) ? 6 : 36;
        String cardStroke = ThemeFullPack.withAlphaHex(m.pillBorder, "66");
        String fontAttr = hasFont ? " fontPath=\"digits.ttf\"" : "";
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<Clock version=\"2\" frameRate=\"30\" type=\"awesome\" useVariableUpdater=\"DateTime.Minute\" screenWidth=\"1080\" resDensity=\"480\" scaleByDensity=\"false\">\n"
                + "  <Var name=\"widget_mode\" expression=\"0\"/>\n"
                + "  <Group visibility=\"eq(#widget_mode,0)\">\n"
                + "    <Rectangle x=\"540\" y=\"130\" w=\"520\" h=\"160\" cornerRadius=\"" + cardRad + "," + cardRad + "\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + cardStroke + "\" weight=\"2\"/>\n"
                + "    <DateTime x=\"454\" y=\"130\" align=\"center\" alignV=\"center\" size=\"86\" color=\"" + m.clockColor + "\"" + fontAttr + " format=\"HH:mm\"/>\n"
                + "    <Rectangle x=\"596\" y=\"130\" w=\"4\" h=\"74\" cornerRadius=\"2,2\" align=\"center\" alignV=\"center\" visibility=\"ge(#hour24,6)*lt(#hour24,18)\" fillColor=\"" + m.accent + "\"/>\n"
                + "    <Rectangle x=\"596\" y=\"130\" w=\"4\" h=\"74\" cornerRadius=\"2,2\" align=\"center\" alignV=\"center\" visibility=\"lt(#hour24,6)+ge(#hour24,18)\" fillColor=\"" + m.accentSecondary + "\"/>\n"
                + "    <DateTime x=\"626\" y=\"112\" align=\"left\" alignV=\"center\" size=\"30\" color=\"" + m.dateColor + "\" format=\"M/d\"/>\n"
                + "    <DateTime x=\"626\" y=\"150\" align=\"left\" alignV=\"center\" size=\"26\" color=\"" + m.accent + "\" format=\"EEE\"/>\n"
                + "  </Group>\n"
                + "  <Group visibility=\"eq(#widget_mode,1)\">\n"
                + "    <Rectangle x=\"540\" y=\"130\" w=\"420\" h=\"160\" cornerRadius=\"" + cardRad + "," + cardRad + "\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + cardStroke + "\" weight=\"2\"/>\n"
                + "    <DateTime x=\"540\" y=\"106\" align=\"center\" alignV=\"center\" size=\"80\" color=\"" + m.clockColor + "\"" + fontAttr + " format=\"HH:mm\"/>\n"
                + "    <Rectangle x=\"540\" y=\"152\" w=\"100\" h=\"4\" cornerRadius=\"2,2\" align=\"center\" alignV=\"center\" fillColor=\"" + m.accent + "\"/>\n"
                + "    <DateTime x=\"540\" y=\"178\" align=\"center\" alignV=\"center\" size=\"24\" color=\"" + m.dateColor + "\" format=\"M月d日 EEEE\"/>\n"
                + "  </Group>\n"
                + "  <Button x=\"280\" y=\"40\" w=\"520\" h=\"180\">\n"
                + "    <Triggers><Trigger action=\"up\"><VariableCommand name=\"widget_mode\" expression=\"(#widget_mode+1)%2\"/></Trigger></Triggers>\n"
                + "  </Button>\n"
                + "</Clock>\n";
    }

    private static String xiaomiLockscreenXml(ThemeArchive.FullThemeMeta m,
                                              boolean hasFont, boolean hasClockFrame, boolean hasLockBadge,
                                              boolean hasDial, boolean hasChargeIcon, boolean hasUnlockIndicator,
                                              boolean hasDialNight, boolean hasMusicCard,
                                              boolean hasFpIcon, boolean hasFpRing) {
        int clockY = Math.round(2340 * m.clockYRatio);
        int midY = clockY - 24;
        int dateY = clockY + 84;
        int cSize = m.clockSize;
        int numGap = Math.max(24, cSize / 4);
        String variant = m.styleVariant;
        String fontAttr = hasFont ? " fontPath=\"digits.ttf\"" : "";
        String colon = ThemeFullPack.mamlColonNodes(540, midY, cSize, m.clockColor, variant);
        String frameNode = hasClockFrame
                ? "    <Image x=\"540\" y=\"" + clockY + "\" w=\"640\" h=\"260\" align=\"center\" alignV=\"center\" src=\"lock_clock_frame.png\"/>\n"
                : "";
        String badgeNode = hasLockBadge
                ? "  <Image x=\"540\" y=\"" + (clockY - 178) + "\" w=\"92\" h=\"92\" align=\"center\" alignV=\"center\" src=\"lock_badge.png\"/>\n"
                : "";
        String unlockIndNode = hasUnlockIndicator
                ? "  <Image x=\"540\" y=\"#screen_height-268\" w=\"120\" h=\"36\" align=\"center\" alignV=\"center\" src=\"lock_unlock_indicator_white.png\"/>\n"
                : "";
        int pillRad = Math.max(0, Math.min(44, m.pillRadius));
        int cardRad = "voxel".equals(variant) ? 6 : 36;
        String cardStroke = ThemeFullPack.withAlphaHex(m.pillBorder, "66");
        String trackCol = ThemeFullPack.withAlphaHex(m.hintColor, "40");
        int dialY = 310;
        String modeDots = ThemeFullPack.mamlModeDots(clockY + 392, m.accent, m.hintColor);
        String dialBgNodes = hasDialNight
                ? "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" visibility=\"ge(#hour24,6)*lt(#hour24,18)\" src=\"clock_dial_day.png\"/>\n"
                + "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" visibility=\"lt(#hour24,6)+ge(#hour24,18)\" src=\"clock_dial_night.png\"/>\n"
                : "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" src=\"clock_dial_day.png\"/>\n";
        String mode2Body = hasDial
                ? dialBgNodes
                + "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" pivotX=\"210\" pivotY=\"210\" rotation=\"(#hour12*30)+(#minute*0.5)\" src=\"clock_hand_hour.png\"/>\n"
                + "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" pivotX=\"210\" pivotY=\"210\" rotation=\"#minute*6\" src=\"clock_hand_minute.png\"/>\n"
                + "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" pivotX=\"210\" pivotY=\"210\" rotation=\"#second*6\" src=\"clock_hand_second.png\"/>\n"
                + "    <DateTime x=\"540\" y=\"" + (dialY + 474) + "\" align=\"center\" alignV=\"center\" size=\"" + m.dateSize + "\" color=\"" + m.dateColor + "\" format=\"M月d日 EEEE\"/>\n"
                : "    <Rectangle x=\"540\" y=\"" + (clockY + 40) + "\" w=\"760\" h=\"280\" cornerRadius=\"" + cardRad + "," + cardRad + "\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + cardStroke + "\" weight=\"2\"/>\n"
                + "    <DateTime x=\"540\" y=\"" + (clockY - 6) + "\" align=\"center\" alignV=\"center\" size=\"" + Math.max(96, cSize - 16) + "\" color=\"" + m.clockColor + "\"" + fontAttr + " format=\"HH:mm\"/>\n"
                + "    <DateTime x=\"540\" y=\"" + (clockY + 92) + "\" align=\"center\" alignV=\"center\" size=\"" + m.dateSize + "\" color=\"" + m.dateColor + "\" format=\"yyyy年M月d日 EEEE\"/>\n";
        String drawerBody;
        if (hasMusicCard) {
            String cardTxt = cardContrastText(m);
            String cardSub = cardContrastSub(m);
            drawerBody = "    <Image x=\"540\" y=\"#screen_height-550\" w=\"480\" h=\"240\" align=\"center\" alignV=\"center\" src=\"widget_music_card.png\"/>\n"
                    + "    <Text x=\"734\" y=\"#screen_height-574\" align=\"right\" alignV=\"center\" size=\"40\" color=\"" + cardTxt + "\" format=\"电量 %d%%\" paras=\"#battery_level\"/>\n"
                    + "    <Rectangle x=\"674\" y=\"#screen_height-534\" w=\"120\" h=\"4\" cornerRadius=\"2,2\" align=\"center\" alignV=\"center\" fillColor=\"" + m.accent + "\"/>\n"
                    + "    <Text x=\"734\" y=\"#screen_height-502\" align=\"right\" alignV=\"center\" size=\"26\" color=\"" + cardSub + "\" format=\"%s\" paras=\"@display_name\"/>\n";
        } else {
            drawerBody = "    <Rectangle x=\"540\" y=\"#screen_height-460\" w=\"620\" h=\"88\" cornerRadius=\"" + pillRad + "," + pillRad + "\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + m.pillBorder + "\" weight=\"2\"/>\n"
                    + "    <Text x=\"540\" y=\"#screen_height-460\" align=\"center\" alignV=\"center\" size=\"28\" color=\"" + m.clockColor + "\" format=\"电量 %d%%  ·  %s\" paras=\"#battery_level,@display_name\"/>\n";
        }
        String chargeIconNode = hasChargeIcon
                ? "    <Image x=\"312\" y=\"#screen_height-354\" w=\"44\" h=\"44\" align=\"center\" alignV=\"center\" src=\"lock_charge_icon.png\">\n"
                + "      <AlphaAnimation><Alpha a=\"255\" time=\"0\"/><Alpha a=\"150\" time=\"1200\"/><Alpha a=\"255\" time=\"2400\"/></AlphaAnimation>\n"
                + "    </Image>\n"
                : "";
        String fpRingNode = hasFpRing
                ? "  <Image x=\"540\" y=\"#screen_height-124\" w=\"108\" h=\"108\" align=\"center\" alignV=\"center\" src=\"fp_ring.png\"/>\n"
                : "";
        String fpIconNode = hasFpIcon
                ? "  <Image x=\"540\" y=\"#screen_height-124\" w=\"72\" h=\"72\" align=\"center\" alignV=\"center\" src=\"fp_icon.png\"/>\n"
                : "";
        String chargeTextNode = hasChargeIcon
                ? "    <Text x=\"352\" y=\"#screen_height-354\" align=\"left\" alignV=\"center\" size=\"28\" color=\"" + m.clockColor + "\" format=\"正在充电  %d%%\" paras=\"#battery_level\"/>\n"
                : "    <Text x=\"540\" y=\"#screen_height-354\" align=\"center\" alignV=\"center\" size=\"28\" color=\"" + m.clockColor + "\" format=\"正在充电  %d%%\" paras=\"#battery_level\"/>\n";
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<Lockscreen version=\"2\" frameRate=\"60\" displayDesktop=\"false\" screenWidth=\"1080\">\n"
                + "  <Var name=\"clock_mode\" expression=\"0\"/>\n"
                + "  <Var name=\"drawer_open\" expression=\"0\"/>\n"
                + "  <Var name=\"display_name\" expression=\"'" + ThemeFullPack.xmlEsc(m.displayName) + "'\" type=\"string\"/>\n"
                + "  <Image x=\"0\" y=\"0\" w=\"1080\" h=\"#screen_height\" src=\"lock_bg.jpg\"/>\n"
                + "  <Group visibility=\"eq(#clock_mode,0)\">\n"
                + frameNode
                + "    <DateTime x=\"" + (540 - numGap) + "\" y=\"" + midY + "\" align=\"right\" alignV=\"center\" size=\"" + cSize + "\" color=\"" + m.clockColor + "\"" + fontAttr + " format=\"HH\"/>\n"
                + colon
                + "    <DateTime x=\"" + (540 + numGap) + "\" y=\"" + midY + "\" align=\"left\" alignV=\"center\" size=\"" + cSize + "\" color=\"" + m.clockColor + "\"" + fontAttr + " format=\"mm\"/>\n"
                + "    <DateTime x=\"540\" y=\"" + dateY + "\" align=\"center\" alignV=\"center\" size=\"" + m.dateSize + "\" color=\"" + m.dateColor + "\" format=\"M月d日 EEEE\"/>\n"
                + "  </Group>\n"
                + "  <Group visibility=\"eq(#clock_mode,1)\">\n"
                + "    <DateTime x=\"540\" y=\"" + (clockY - 68) + "\" align=\"center\" alignV=\"center\" size=\"184\" color=\"" + m.clockColor + "\"" + fontAttr + " format=\"HH\"/>\n"
                + "    <Rectangle x=\"540\" y=\"" + (clockY + 38) + "\" w=\"180\" h=\"6\" cornerRadius=\"3,3\" align=\"center\" alignV=\"center\" fillColor=\"" + m.accent + "\"/>\n"
                + "    <DateTime x=\"540\" y=\"" + (clockY + 148) + "\" align=\"center\" alignV=\"center\" size=\"184\" color=\"" + m.accent + "\"" + fontAttr + " format=\"mm\"/>\n"
                + "    <DateTime x=\"540\" y=\"" + (clockY + 282) + "\" align=\"center\" alignV=\"center\" size=\"" + m.dateSize + "\" color=\"" + m.dateColor + "\" format=\"M月d日 EEEE\"/>\n"
                + "  </Group>\n"
                + "  <Group visibility=\"eq(#clock_mode,2)\">\n"
                + mode2Body
                + "  </Group>\n"
                + modeDots
                + "  <Button x=\"220\" y=\"" + (clockY - 120) + "\" w=\"640\" h=\"460\">\n"
                + "    <Triggers><Trigger action=\"up\"><VariableCommand name=\"clock_mode\" expression=\"(#clock_mode+1)%3\"/></Trigger></Triggers>\n"
                + "  </Button>\n"
                + badgeNode
                + "  <Button x=\"470\" y=\"" + (clockY - 248) + "\" w=\"140\" h=\"140\">\n"
                + "    <Triggers><Trigger action=\"up\"><VariableCommand name=\"drawer_open\" expression=\"1-#drawer_open\"/></Trigger></Triggers>\n"
                + "  </Button>\n"
                + "  <Group visibility=\"eq(#drawer_open,1)\">\n"
                + drawerBody
                + "  </Group>\n"
                + "  <Group visibility=\"eq(#battery_state,1)+eq(#battery_state,3)\">\n"
                + "    <Rectangle x=\"540\" y=\"#screen_height-340\" w=\"560\" h=\"108\" cornerRadius=\"" + pillRad + "," + pillRad + "\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + m.pillBorder + "\" weight=\"2\"/>\n"
                + "    <Rectangle x=\"540\" y=\"#screen_height-392\" w=\"220\" h=\"4\" cornerRadius=\"2,2\" align=\"center\" alignV=\"center\" fillColor=\"" + m.accent + "\">\n"
                + "      <AlphaAnimation><Alpha a=\"255\" time=\"0\"/><Alpha a=\"110\" time=\"1200\"/><Alpha a=\"255\" time=\"2400\"/></AlphaAnimation>\n"
                + "    </Rectangle>\n"
                + chargeIconNode
                + chargeTextNode
                + "    <Rectangle x=\"300\" y=\"#screen_height-312\" w=\"480\" h=\"10\" cornerRadius=\"5,5\" fillColor=\"" + trackCol + "\"/>\n"
                + "    <Rectangle x=\"300\" y=\"#screen_height-312\" w=\"min(max(#battery_level,0),100)*4.8\" h=\"10\" cornerRadius=\"5,5\" fillColor=\"" + m.accent + "\"/>\n"
                + "  </Group>\n"
                + unlockIndNode
                + "  <Text x=\"540\" y=\"#screen_height-220\" align=\"center\" alignV=\"center\" size=\"28\" color=\"" + m.hintColor + "\" text=\"" + ThemeFullPack.xmlEsc(m.unlockHint) + "\"/>\n"
                + fpRingNode
                + fpIconNode
                + "  <Unlocker name=\"unlocker\" bounceInitSpeed=\"2000\">\n"
                + "    <StartPoint x=\"140\" y=\"#screen_height-380\" w=\"800\" h=\"340\"/>\n"
                + "    <EndPoint x=\"140\" y=\"#screen_height-820\" w=\"800\" h=\"240\"/>\n"
                + "  </Unlocker>\n"
                + "</Lockscreen>\n";
    }

    private static String xiaomiClock2x4Xml(ThemeArchive.FullThemeMeta m, boolean hasFont,
                                            boolean hasClockFrame, boolean hasWidgetDial,
                                            boolean hasDialNight, boolean hasCalendarCard) {
        int cSize = Math.max(88, m.clockSize - 20);
        int midY = 160;
        int numGap = Math.max(24, cSize / 4);
        String fontAttr = hasFont ? " fontPath=\"digits.ttf\"" : "";
        String colon = ThemeFullPack.mamlColonNodes(540, midY, cSize, m.clockColor, m.styleVariant);
        String frameNode = hasClockFrame
                ? "    <Image x=\"540\" y=\"180\" w=\"640\" h=\"260\" align=\"center\" alignV=\"center\" src=\"lock_clock_frame.png\"/>\n"
                : "";
        String cardTxt = cardContrastText(m);
        String mode1Body;
        if (hasWidgetDial) {
            String dialBgNodes = hasDialNight
                    ? "    <Image x=\"250\" y=\"60\" w=\"240\" h=\"240\" visibility=\"ge(#hour24,6)*lt(#hour24,18)\" src=\"clock_dial_day.png\"/>\n"
                    + "    <Image x=\"250\" y=\"60\" w=\"240\" h=\"240\" visibility=\"lt(#hour24,6)+ge(#hour24,18)\" src=\"clock_dial_night.png\"/>\n"
                    : "    <Image x=\"250\" y=\"60\" w=\"240\" h=\"240\" src=\"clock_dial_day.png\"/>\n";
            String rightPanel = hasCalendarCard
                    ? "    <Image x=\"526\" y=\"100\" w=\"320\" h=\"160\" src=\"widget_calendar_card.png\"/>\n"
                    + "    <DateTime x=\"686\" y=\"158\" align=\"center\" alignV=\"center\" size=\"60\" color=\"" + cardTxt + "\"" + fontAttr + " format=\"M月d日\"/>\n"
                    + "    <Rectangle x=\"686\" y=\"198\" w=\"120\" h=\"4\" cornerRadius=\"2,2\" align=\"center\" alignV=\"center\" fillColor=\"" + m.accent + "\"/>\n"
                    + "    <DateTime x=\"686\" y=\"226\" align=\"center\" alignV=\"center\" size=\"" + Math.max(26, m.dateSize - 2) + "\" color=\"" + m.accent + "\" format=\"EEEE\"/>\n"
                    : "    <DateTime x=\"540\" y=\"138\" align=\"left\" alignV=\"center\" size=\"76\" color=\"" + m.clockColor + "\"" + fontAttr + " format=\"M月d日\"/>\n"
                    + "    <Rectangle x=\"640\" y=\"184\" w=\"160\" h=\"4\" cornerRadius=\"2,2\" align=\"center\" alignV=\"center\" fillColor=\"" + m.accent + "\"/>\n"
                    + "    <DateTime x=\"540\" y=\"216\" align=\"left\" alignV=\"center\" size=\"" + Math.max(28, m.dateSize) + "\" color=\"" + m.accent + "\" format=\"EEEE\"/>\n";
            mode1Body = dialBgNodes
                    + "    <Image x=\"250\" y=\"60\" w=\"240\" h=\"240\" pivotX=\"120\" pivotY=\"120\" rotation=\"(#hour12*30)+(#minute*0.5)\" src=\"clock_hand_hour.png\"/>\n"
                    + "    <Image x=\"250\" y=\"60\" w=\"240\" h=\"240\" pivotX=\"120\" pivotY=\"120\" rotation=\"#minute*6\" src=\"clock_hand_minute.png\"/>\n"
                    + rightPanel;
        } else if (hasCalendarCard) {
            mode1Body = "    <Image x=\"540\" y=\"176\" w=\"480\" h=\"240\" align=\"center\" alignV=\"center\" src=\"widget_calendar_card.png\"/>\n"
                    + "    <DateTime x=\"540\" y=\"150\" align=\"center\" alignV=\"center\" size=\"" + Math.max(80, cSize - 20) + "\" color=\"" + cardTxt + "\"" + fontAttr + " format=\"HH:mm\"/>\n"
                    + "    <Rectangle x=\"540\" y=\"206\" w=\"140\" h=\"4\" cornerRadius=\"2,2\" align=\"center\" alignV=\"center\" fillColor=\"" + m.accent + "\"/>\n"
                    + "    <DateTime x=\"540\" y=\"238\" align=\"center\" alignV=\"center\" size=\"" + Math.max(26, m.dateSize - 2) + "\" color=\"" + m.accent + "\" format=\"M月d日 EEEE\"/>\n";
        } else {
            mode1Body = "    <DateTime x=\"540\" y=\"132\" align=\"center\" alignV=\"center\" size=\"" + Math.max(84, cSize - 16) + "\" color=\"" + m.clockColor + "\"" + fontAttr + " format=\"HH:mm\"/>\n"
                    + "    <Rectangle x=\"540\" y=\"192\" w=\"140\" h=\"4\" cornerRadius=\"2,2\" align=\"center\" alignV=\"center\" fillColor=\"" + m.accent + "\"/>\n"
                    + "    <DateTime x=\"540\" y=\"226\" align=\"center\" alignV=\"center\" size=\"" + Math.max(28, m.dateSize) + "\" color=\"" + m.accent + "\" format=\"M月d日 EEEE\"/>\n";
        }
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<Clock version=\"2\" frameRate=\"30\" type=\"awesome\" useVariableUpdater=\"DateTime.Minute\" screenWidth=\"1080\" resDensity=\"480\" scaleByDensity=\"false\">\n"
                + "  <Var name=\"widget_mode\" expression=\"0\"/>\n"
                + "  <Group visibility=\"eq(#widget_mode,0)\">\n"
                + frameNode
                + "    <DateTime x=\"" + (540 - numGap) + "\" y=\"" + midY + "\" align=\"right\" alignV=\"center\" size=\"" + cSize + "\" color=\"" + m.clockColor + "\"" + fontAttr + " format=\"HH\"/>\n"
                + colon
                + "    <DateTime x=\"" + (540 + numGap) + "\" y=\"" + midY + "\" align=\"left\" alignV=\"center\" size=\"" + cSize + "\" color=\"" + m.clockColor + "\"" + fontAttr + " format=\"mm\"/>\n"
                + "    <Rectangle x=\"540\" y=\"214\" w=\"120\" h=\"4\" cornerRadius=\"2,2\" align=\"center\" alignV=\"center\" fillColor=\"" + m.accent + "\"/>\n"
                + "    <DateTime x=\"540\" y=\"245\" align=\"center\" alignV=\"center\" size=\"" + Math.max(24, m.dateSize - 4) + "\" color=\"" + m.dateColor + "\" format=\"M月d日 EEEE\"/>\n"
                + "  </Group>\n"
                + "  <Group visibility=\"eq(#widget_mode,1)\">\n"
                + mode1Body
                + "  </Group>\n"
                + "  <Button x=\"140\" y=\"20\" w=\"800\" h=\"300\">\n"
                + "    <Triggers><Trigger action=\"up\"><VariableCommand name=\"widget_mode\" expression=\"(#widget_mode+1)%2\"/></Trigger></Triggers>\n"
                + "  </Button>\n"
                + "</Clock>\n";
    }

    private static String xiaomiClock2x2Xml(ThemeArchive.FullThemeMeta m, boolean hasFont,
                                            boolean hasDial, boolean hasDialNight) {
        int cardRad = "voxel".equals(m.styleVariant) ? 6 : 36;
        String cardStroke = ThemeFullPack.withAlphaHex(m.pillBorder, "66");
        String fontAttr = hasFont ? " fontPath=\"digits.ttf\"" : "";
        String updater = hasDial ? "DateTime.Second" : "DateTime.Minute";
        String cardNode = "    <Rectangle x=\"540\" y=\"260\" w=\"440\" h=\"440\" cornerRadius=\"" + cardRad + "," + cardRad + "\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + cardStroke + "\" weight=\"2\"/>\n";
        String dialBgNodes = hasDialNight
                ? "    <Image x=\"340\" y=\"50\" w=\"400\" h=\"400\" visibility=\"ge(#hour24,6)*lt(#hour24,18)\" src=\"clock_dial_day.png\"/>\n"
                + "    <Image x=\"340\" y=\"50\" w=\"400\" h=\"400\" visibility=\"lt(#hour24,6)+ge(#hour24,18)\" src=\"clock_dial_night.png\"/>\n"
                : "    <Image x=\"340\" y=\"50\" w=\"400\" h=\"400\" src=\"clock_dial_day.png\"/>\n";
        String mode1Body = hasDial
                ? dialBgNodes
                + "    <Image x=\"340\" y=\"50\" w=\"400\" h=\"400\" pivotX=\"200\" pivotY=\"200\" rotation=\"(#hour12*30)+(#minute*0.5)\" src=\"clock_hand_hour.png\"/>\n"
                + "    <Image x=\"340\" y=\"50\" w=\"400\" h=\"400\" pivotX=\"200\" pivotY=\"200\" rotation=\"#minute*6\" src=\"clock_hand_minute.png\"/>\n"
                + "    <Image x=\"340\" y=\"50\" w=\"400\" h=\"400\" pivotX=\"200\" pivotY=\"200\" rotation=\"#second*6\" src=\"clock_hand_second.png\"/>\n"
                + "    <DateTime x=\"540\" y=\"486\" align=\"center\" alignV=\"center\" size=\"" + Math.max(24, m.dateSize - 4) + "\" color=\"" + m.dateColor + "\" format=\"M月d日 EEEE\"/>\n"
                : cardNode
                + "    <DateTime x=\"540\" y=\"232\" align=\"center\" alignV=\"center\" size=\"96\" color=\"" + m.clockColor + "\"" + fontAttr + " format=\"HH:mm\"/>\n"
                + "    <Rectangle x=\"540\" y=\"304\" w=\"140\" h=\"4\" cornerRadius=\"2,2\" align=\"center\" alignV=\"center\" fillColor=\"" + m.accent + "\"/>\n"
                + "    <DateTime x=\"540\" y=\"352\" align=\"center\" alignV=\"center\" size=\"" + Math.max(24, m.dateSize - 2) + "\" color=\"" + m.accent + "\" format=\"M月d日 EEEE\"/>\n";
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<Clock version=\"2\" frameRate=\"30\" type=\"awesome\" useVariableUpdater=\"" + updater + "\" screenWidth=\"1080\" resDensity=\"480\" scaleByDensity=\"false\">\n"
                + "  <Var name=\"widget_mode\" expression=\"0\"/>\n"
                + "  <Group visibility=\"eq(#widget_mode,0)\">\n"
                + cardNode
                + "    <DateTime x=\"540\" y=\"168\" align=\"center\" alignV=\"center\" size=\"132\" color=\"" + m.clockColor + "\"" + fontAttr + " format=\"HH\"/>\n"
                + "    <Rectangle x=\"540\" y=\"246\" w=\"120\" h=\"5\" cornerRadius=\"3,3\" align=\"center\" alignV=\"center\" visibility=\"ge(#hour24,6)*lt(#hour24,18)\" fillColor=\"" + m.accent + "\"/>\n"
                + "    <Rectangle x=\"540\" y=\"246\" w=\"120\" h=\"5\" cornerRadius=\"3,3\" align=\"center\" alignV=\"center\" visibility=\"lt(#hour24,6)+ge(#hour24,18)\" fillColor=\"" + m.accentSecondary + "\"/>\n"
                + "    <DateTime x=\"540\" y=\"328\" align=\"center\" alignV=\"center\" size=\"132\" color=\"" + m.accent + "\"" + fontAttr + " format=\"mm\"/>\n"
                + "    <DateTime x=\"540\" y=\"426\" align=\"center\" alignV=\"center\" size=\"" + Math.max(22, m.dateSize - 6) + "\" color=\"" + m.dateColor + "\" format=\"M月d日 EEE\"/>\n"
                + "  </Group>\n"
                + "  <Group visibility=\"eq(#widget_mode,1)\">\n"
                + mode1Body
                + "  </Group>\n"
                + "  <Button x=\"300\" y=\"30\" w=\"480\" h=\"480\">\n"
                + "    <Triggers><Trigger action=\"up\"><VariableCommand name=\"widget_mode\" expression=\"(#widget_mode+1)%2\"/></Trigger></Triggers>\n"
                + "  </Button>\n"
                + "</Clock>\n";
    }

    private static void writeAppModule(ThemeZip outer, File tempDir, BooleanSupplier cancelled,
                                       String modName, ThemeArchive.FullThemeMeta m, ColorBuilder cb,
                                       Map<String, String> dimens, ExtraFiles extras) throws IOException {
        LinkedHashMap<String, byte[]> files = new LinkedHashMap<>();
        files.put("theme_values.xml", miuiValuesXml(false, cb.build(m, false), dimens, null));
        files.put("nightmode/theme_values.xml", miuiValuesXml(true, cb.build(m, true), dimens, null));
        if (extras != null) {
            extras.fill(files);
        }
        ThemeFullPack.putNestedZip(outer, modName, tempDir, files, cancelled);
    }

    static int write(ThemeArchive.Renderer r, ThemeZip outer, ThemeArchive.FullThemeMeta m,
                     File tempDir, BooleanSupplier cancelled) throws IOException {
        int modules = 0;
        String variant = m.styleVariant;
        int cardRad = "voxel".equals(variant) ? 6 : 28;
        String strokeL = ThemeFullPack.withAlphaHex(m.accentSecondary, "38");
        String strokeD = ThemeFullPack.withAlphaHex(m.textPrimaryDark, "33");
        String divL = ThemeFullPack.withAlphaHex(m.textPrimaryLight, "18");
        String divD = ThemeFullPack.withAlphaHex(m.textPrimaryDark, "18");
        String cardL = m.surfaceCardLight;
        String cardD = m.surfaceCardDark;

        byte[] homePreview = ThemeFullPack.renderFullPreviewBytes(r, "home", PREVIEW_W, PREVIEW_H, false);
        byte[] lockPreview = ThemeFullPack.renderFullPreviewBytes(r, "lock", PREVIEW_W, PREVIEW_H, false);
        byte[] lockBg = ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_LOCK, WALL_W, WALL_H, false);
        requirePut(outer, "wallpaper/default_wallpaper.jpg",
                ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_HOME_LIGHT, WALL_W, WALL_H, false), false);
        requirePut(outer, "wallpaper/default_lock_wallpaper.jpg", lockBg, false);
        requirePut(outer, "preview/preview_icons_0.jpg", homePreview, false);
        requirePut(outer, "preview/preview_launcher_0.jpg", homePreview, false);
        requirePut(outer, "preview/en_US_icons_0.jpg", homePreview, false);
        requirePut(outer, "preview/en_US_launcher_0.jpg", homePreview, false);
        requirePut(outer, "preview/preview_lockscreen_0.jpg", lockPreview, false);

        byte[] fontBytes = r.hasDynamicFont() ? r.readDynamicFont() : null;
        boolean hasFont = fontBytes != null && fontBytes.length > 0;
        boolean hasFrame = ThemeFullPack.hasAsset(r, "theme/lock_clock_frame.png");
        boolean hasBadge = ThemeFullPack.hasAsset(r, "theme/lock_badge.png");
        boolean hasChargeIcon = ThemeFullPack.hasAsset(r, "theme/lock_charge_icon.png");
        boolean hasUnlockInd = ThemeFullPack.hasAsset(r, "theme/lock_unlock_indicator_white.png");
        boolean hasWidgetDial = ThemeFullPack.hasAsset(r, "theme/clock_dial_day.png")
                && ThemeFullPack.hasAsset(r, "theme/clock_hand_hour.png")
                && ThemeFullPack.hasAsset(r, "theme/clock_hand_minute.png");
        boolean hasDial = hasWidgetDial && ThemeFullPack.hasAsset(r, "theme/clock_hand_second.png");
        boolean hasDialNight = ThemeFullPack.hasAsset(r, "theme/clock_dial_night.png");
        boolean hasMusicCard = ThemeFullPack.hasAsset(r, "theme/widget_music_card.png");
        boolean hasCalendarCard = ThemeFullPack.hasAsset(r, "theme/widget_calendar_card.png");
        boolean hasAodEmblem = ThemeFullPack.hasAsset(r, "theme/aod_emblem.png");
        boolean hasFpIcon = ThemeFullPack.hasAsset(r, "theme/fp_icon.png");
        boolean hasFpRing = ThemeFullPack.hasAsset(r, "theme/fp_ring.png");
        boolean hasDialNumsLight = true;
        boolean hasDialNumsDark = true;
        for (String dk : DIAL_NUM_KEYS) {
            if (!ThemeFullPack.hasAsset(r, "theme/dial_num_" + dk + ".png")) hasDialNumsLight = false;
            if (!ThemeFullPack.hasAsset(r, "theme/dial_num_dark_" + dk + ".png")) hasDialNumsDark = false;
        }

        // 1. miui.systemui.plugin
        LinkedHashMap<String, String> pluginDimens = new LinkedHashMap<>();
        pluginDimens.put("qs_control_brightness_corner_radius", "17.454498dp");
        pluginDimens.put("panel_content_corner_radius", "12.0dp");
        LinkedHashMap<String, Boolean> pluginBools = new LinkedHashMap<>();
        pluginBools.put("expanded_status_bar_darkmode", false);
        pluginBools.put("battery_meter_use_legacy_drawable", false);
        LinkedHashMap<String, byte[]> pluginFiles = new LinkedHashMap<>();
        pluginFiles.put("theme_values.xml", miuiValuesXml(false, pluginColors(m, false), pluginDimens, pluginBools));
        pluginFiles.put("nightmode/theme_values.xml", miuiValuesXml(true, pluginColors(m, true), pluginDimens, pluginBools));
        int sliderRad = "voxel".equals(variant) ? 4 : 44;
        int huRad = "voxel".equals(variant) ? 6 : 36;
        putCardPair9p(pluginFiles, "toggle_slider_background.9.png", 656, 172,
                m.qsInactiveBgLight, m.qsInactiveBgDark, strokeL, strokeD, sliderRad, variant, 2, 24, 16);
        putCardPair9p(pluginFiles, "toggle_slider_progress.9.png", 656, 172,
                m.accent, m.accentDark,
                ThemeFullPack.withAlphaHex(m.accentPressed, "88"),
                ThemeFullPack.withAlphaHex(m.accentPressedDark, "88"),
                sliderRad, variant, 2, 24, 16);
        putCardPair9p(pluginFiles, "toggle_slider_media_bg.9.png", 540, 112,
                m.qsInactiveBgLight, m.qsInactiveBgDark, strokeL, strokeD, sliderRad, variant, 2, 20, 14);
        putCardPair9p(pluginFiles, "toggle_slider_media_progress.9.png", 540, 112,
                m.accent, m.accentDark,
                ThemeFullPack.withAlphaHex(m.accentPressed, "88"),
                ThemeFullPack.withAlphaHex(m.accentPressedDark, "88"),
                sliderRad, variant, 2, 20, 14);
        putCardPair9p(pluginFiles, "miui_volume_dialog_background.9.png", 320, 148,
                ThemeFullPack.withAlphaHex(cardL, "EE"), ThemeFullPack.withAlphaHex(cardD, "EE"),
                strokeL, strokeD, huRad, variant, 2, 24, 18);
        putCardPair9p(pluginFiles, "miui_volume_expand_background.9.png", 320, 260,
                ThemeFullPack.withAlphaHex(cardL, "EE"), ThemeFullPack.withAlphaHex(cardD, "EE"),
                strokeL, strokeD, cardRad, variant, 2, 24, 20);
        putCardPair9p(pluginFiles, "miui_volume_slider_bg.9.png", 120, 280,
                m.qsInactiveBgLight, m.qsInactiveBgDark, strokeL, strokeD, sliderRad, variant, 2, 16, 20);
        putCardPair9p(pluginFiles, "detail_panel_background.9.png", 300, 200,
                ThemeFullPack.withAlphaHex(cardL, "EE"), ThemeFullPack.withAlphaHex(cardD, "EE"),
                strokeL, strokeD, huRad, variant, 2, 24, 20);
        putCardPair9p(pluginFiles, "qs_media_card_bg.9.png", 360, 160,
                ThemeFullPack.withAlphaHex(cardL, "EE"), ThemeFullPack.withAlphaHex(cardD, "EE"),
                strokeL, strokeD, huRad, variant, 2, 24, 18);
        String qsOnBorder = ThemeFullPack.withAlphaHex(m.accentSecondary, "44");
        putCardPair9p(pluginFiles, "qs_card_background_enabled.9.png", 212, 212,
                m.qsActiveBg, m.qsActiveBg, qsOnBorder, qsOnBorder, cardRad, variant, 2, 20, 16);
        putCardPair9p(pluginFiles, "qs_card_background_disabled.9.png", 212, 212,
                m.qsInactiveBgLight, m.qsInactiveBgDark, strokeL, strokeD, cardRad, variant, 2, 20, 16);
        putCardPair9p(pluginFiles, "qs_card_background_unavailable.9.png", 212, 212,
                ThemeFullPack.withAlphaHex(m.qsInactiveBgLight, "55"),
                ThemeFullPack.withAlphaHex(m.qsInactiveBgDark, "55"),
                strokeL, strokeD, cardRad, variant, 2, 20, 16);
        putCardPair9p(pluginFiles, "qs_mini_card_background_enabled.9.png", 212, 212,
                m.qsActiveBg, m.qsActiveBg, qsOnBorder, qsOnBorder, cardRad, variant, 2, 20, 16);
        putCardPair9p(pluginFiles, "qs_mini_card_background_disabled.9.png", 212, 212,
                m.qsInactiveBgLight, m.qsInactiveBgDark, strokeL, strokeD, cardRad, variant, 2, 20, 16);
        putCardPair9p(pluginFiles, "qs_card_cell_background_enabled.9.png", 212, 212,
                m.qsActiveBg, m.qsActiveBg, qsOnBorder, qsOnBorder, cardRad, variant, 2, 20, 16);
        putCardPair9p(pluginFiles, "qs_card_cell_background_disabled.9.png", 212, 212,
                m.qsInactiveBgLight, m.qsInactiveBgDark, strokeL, strokeD, cardRad, variant, 2, 20, 16);
        putCardPair9p(pluginFiles, "qs_card_cell_background_unavailable.9.png", 212, 212,
                ThemeFullPack.withAlphaHex(m.qsInactiveBgLight, "55"),
                ThemeFullPack.withAlphaHex(m.qsInactiveBgDark, "55"),
                strokeL, strokeD, cardRad, variant, 2, 20, 16);
        putCardPair9p(pluginFiles, "external_entry_background.9.png", 352, 152,
                ThemeFullPack.withAlphaHex(cardL, "EE"), ThemeFullPack.withAlphaHex(cardD, "EE"),
                strokeL, strokeD, huRad, variant, 2, 20, 16);
        putCardPair9p(pluginFiles, "tf_panel_background.9.png", 152, 152,
                ThemeFullPack.withAlphaHex(cardL, "EE"), ThemeFullPack.withAlphaHex(cardD, "EE"),
                strokeL, strokeD, huRad, variant, 2, 20, 16);
        putCardPair9p(pluginFiles, "tf_slider_background.9.png", 152, 152,
                m.qsInactiveBgLight, m.qsInactiveBgDark, strokeL, strokeD, sliderRad, variant, 2, 20, 16);
        int qsCircleRad = "voxel".equals(variant) ? 16 : 94;
        byte[] qsRestrictPng = renderRoundedCardPng(
                188, 188, ThemeFullPack.withAlphaHex(m.qsActiveBg, "80"),
                ThemeFullPack.withAlphaHex(m.qsActiveBg, "99"), qsCircleRad, variant, 2);
        pluginFiles.put(DAY_DIR + "qs_background_restricted.png", qsRestrictPng);
        pluginFiles.put(NIGHT_DIR + "qs_background_restricted.png", qsRestrictPng);
        pluginFiles.put(DAY_DIR + "qs_background_unavailable.png", renderRoundedCardPng(
                188, 188, ThemeFullPack.withAlphaHex(m.qsInactiveBgLight, "55"),
                ThemeFullPack.withAlphaHex(strokeL, "30"), qsCircleRad, variant, 2));
        pluginFiles.put(NIGHT_DIR + "qs_background_unavailable.png", renderRoundedCardPng(
                188, 188, ThemeFullPack.withAlphaHex(m.qsInactiveBgDark, "55"),
                ThemeFullPack.withAlphaHex(strokeD, "30"), qsCircleRad, variant, 2));
        pluginFiles.put(DAY_DIR + "ic_qs_tile_mark_add.png", renderQsMarkBadgePng(
                81, m.accent, m.qsIconActive, true, variant));
        pluginFiles.put(NIGHT_DIR + "ic_qs_tile_mark_add.png", renderQsMarkBadgePng(
                81, m.accentDark, accentFg(m, true, m.accentDark), true, variant));
        byte[] qsRmPng = renderQsMarkBadgePng(81, "#FFFA4138", "#FFFFFFFF", false, variant);
        pluginFiles.put(DAY_DIR + "ic_qs_tile_mark_remove.png", qsRmPng);
        pluginFiles.put(NIGHT_DIR + "ic_qs_tile_mark_remove.png", qsRmPng);
        int custBtnRad = "voxel".equals(variant) ? 8 : 48;
        pluginFiles.put(DAY_DIR + "qs_customize_button_background.png", renderRoundedCardPng(
                168, 96, ThemeFullPack.withAlphaHex(cardL, "CC"), strokeL, custBtnRad, variant, 2));
        pluginFiles.put(NIGHT_DIR + "qs_customize_button_background.png", renderRoundedCardPng(
                168, 96, ThemeFullPack.withAlphaHex(cardD, "CC"), strokeD, custBtnRad, variant, 2));
        putBothImg(pluginFiles, r, "theme/qs_tile_on.png", "qs_background_enabled.png", 188, 188);
        putDayNightImg(pluginFiles, r, "theme/qs_tile_off.png", "theme/qs_tile_off_dark.png", "qs_background_disabled.png", 188, 188);
        for (String[] pair : MIUI_PLUGIN_VOL_ICONS) {
            putDayNightImg(pluginFiles, r,
                    "theme/vol/vol_" + pair[0] + "_light.png",
                    "theme/vol/vol_" + pair[0] + "_dark.png", pair[1], 68, 68);
        }
        putBothImg(pluginFiles, r, "theme/indicator_active.png", "qs_page_indicator_dot.png", 16, 16);
        putBothImg(pluginFiles, r, "theme/indicator_inactive.png", "qs_page_indicator_dot_normal.png", 16, 16);
        putBothImg(pluginFiles, r, "theme/seek_thumb.png", "toggle_slider_thumb.png", 48, 48);
        putBothImg(pluginFiles, r, "theme/qs_music_tile_bg.png", "qs_music_tile_bg.png", 270, 270);
        putSurfaceDayNightImg(pluginFiles, r, "theme/media_player_bg.png", "theme/media_player_bg_dark.png",
                "qs_media_player_bg.png", 540, 240, m, ThemeFullPack.withAlphaHex(cardD, "EE"), strokeD, huRad, variant);
        putSurfaceDayNightImg(pluginFiles, r, "theme/volume_panel_bg.png", "theme/volume_panel_bg_dark.png",
                "miui_volume_panel_bg.png", 200, 420, m, ThemeFullPack.withAlphaHex(cardD, "EE"), strokeD, cardRad, variant);
        putDayNightImg(pluginFiles, r, "theme/dialog_close_light.png", "theme/dialog_close_dark.png",
                "qs_dialog_close.png", 64, 64);
        ThemeFullPack.putNestedZip(outer, "miui.systemui.plugin", tempDir, pluginFiles, cancelled);
        modules++;

        // 2. com.android.systemui
        int actRad = "voxel".equals(variant) ? 4 : 36;
        int progRad = "voxel".equals(variant) ? 2 : 12;
        int mprogRad = "voxel".equals(variant) ? 2 : 10;
        int bsliderRad = "voxel".equals(variant) ? 4 : 40;
        LinkedHashMap<String, Boolean> sysuiBools = new LinkedHashMap<>();
        sysuiBools.put("expanded_status_bar_darkmode", false);
        sysuiBools.put("battery_meter_use_legacy_drawable", false);
        sysuiBools.put("use_status_bar_tint", true);
        LinkedHashMap<String, byte[]> sysuiFiles = new LinkedHashMap<>();
        sysuiFiles.put("theme_values.xml", miuiValuesXml(false, sysuiColors(m, false), null, sysuiBools));
        sysuiFiles.put("nightmode/theme_values.xml", miuiValuesXml(true, sysuiColors(m, true), null, sysuiBools));
        putCardPair9p(sysuiFiles, "notification_heads_up_transparent_bg.9.png", 302, 142,
                ThemeFullPack.withAlphaHex(cardL, "F5"), ThemeFullPack.withAlphaHex(cardD, "F5"),
                strokeL, strokeD, huRad, variant, 2, 24, 18);
        putCardPair9p(sysuiFiles, "notification_heads_up_bg.9.png", 302, 142,
                ThemeFullPack.withAlphaHex(cardL, "F5"), ThemeFullPack.withAlphaHex(cardD, "F5"),
                strokeL, strokeD, huRad, variant, 2, 24, 18);
        putCardPair9p(sysuiFiles, "notification_item_bg.9.png", 302, 142,
                ThemeFullPack.withAlphaHex(cardL, "EE"), ThemeFullPack.withAlphaHex(cardD, "EE"),
                strokeL, strokeD, huRad, variant, 2, 24, 18);
        putCardPair9p(sysuiFiles, "modal_dialog_bg.9.png", 140, 140,
                ThemeFullPack.withAlphaHex(cardL, "F5"), ThemeFullPack.withAlphaHex(cardD, "F5"),
                strokeL, strokeD, cardRad, variant, 2, 20, 18);
        int dismissRad = "voxel".equals(variant) ? 14 : 78;
        byte[] dismissL = renderRoundedCardPng(156, 156, ThemeFullPack.withAlphaHex(cardL, "EE"), strokeL, dismissRad, variant, 2);
        byte[] dismissD = renderRoundedCardPng(156, 156, ThemeFullPack.withAlphaHex(cardD, "EE"), strokeD, dismissRad, variant, 2);
        sysuiFiles.put(DAY_DIR + "notification_dismiss_normal_bg.png", dismissL);
        sysuiFiles.put(NIGHT_DIR + "notification_dismiss_normal_bg.png", dismissD);
        sysuiFiles.put(DAY_DIR + "btn_clear_all.png", dismissL);
        sysuiFiles.put(NIGHT_DIR + "btn_clear_all.png", dismissD);
        putCardPair9p(sysuiFiles, "notification_bg_normal.9.png", 302, 142,
                ThemeFullPack.withAlphaHex(cardL, "EE"), ThemeFullPack.withAlphaHex(cardD, "EE"),
                strokeL, strokeD, huRad, variant, 2, 24, 18);
        putCardPair9p(sysuiFiles, "notification_bg_pressed.9.png", 302, 142,
                ThemeFullPack.blendHex(cardL, m.accent, 0.12), ThemeFullPack.blendHex(cardD, m.accent, 0.18),
                ThemeFullPack.withAlphaHex(m.accent, "44"), ThemeFullPack.withAlphaHex(m.accent, "55"),
                huRad, variant, 2, 24, 18);
        putCardPair9p(sysuiFiles, "notification_bg_low.9.png", 302, 142,
                ThemeFullPack.withAlphaHex(cardL, "DC"), ThemeFullPack.withAlphaHex(cardD, "DC"),
                strokeL, strokeD, huRad, variant, 2, 24, 18);
        putCardPair9p(sysuiFiles, "notification_bg_guts.9.png", 302, 142,
                ThemeFullPack.withAlphaHex(cardL, "F5"), ThemeFullPack.withAlphaHex(cardD, "F5"),
                strokeL, strokeD, huRad, variant, 2, 24, 18);
        putCardPair9p(sysuiFiles, "notification_action_bg.9.png", 160, 80,
                m.qsInactiveBgLight, m.qsInactiveBgDark, strokeL, strokeD, actRad, variant, 2, 20, 12);
        putCardPair9p(sysuiFiles, "notification_progress_bg.9.png", 240, 24,
                m.qsInactiveBgLight, m.qsInactiveBgDark, strokeL, strokeD, progRad, variant, 1, 8, 4);
        putCardPair9p(sysuiFiles, "notification_progress_fill.9.png", 240, 24,
                m.accent, m.accentDark,
                ThemeFullPack.withAlphaHex(m.accentPressed, "88"),
                ThemeFullPack.withAlphaHex(m.accentPressedDark, "88"),
                progRad, variant, 1, 8, 4);
        putCardPair9p(sysuiFiles, "qs_brightness_slider_bg.9.png", 480, 88,
                m.qsInactiveBgLight, m.qsInactiveBgDark, strokeL, strokeD, bsliderRad, variant, 2, 20, 12);
        putCardPair9p(sysuiFiles, "qs_brightness_slider_progress.9.png", 480, 88,
                m.accent, m.accentDark,
                ThemeFullPack.withAlphaHex(m.accentPressed, "88"),
                ThemeFullPack.withAlphaHex(m.accentPressedDark, "88"),
                bsliderRad, variant, 2, 20, 12);
        putCardPair9p(sysuiFiles, "media_player_progress_bg.9.png", 420, 20,
                m.qsInactiveBgLight, m.qsInactiveBgDark, strokeL, strokeD, mprogRad, variant, 1, 8, 4);
        putCardPair9p(sysuiFiles, "media_player_progress_fill.9.png", 420, 20,
                m.accent, m.accentDark,
                ThemeFullPack.withAlphaHex(m.accentPressed, "88"),
                ThemeFullPack.withAlphaHex(m.accentPressedDark, "88"),
                mprogRad, variant, 1, 8, 4);
        putCardPair9p(sysuiFiles, "volume_panel_card_bg.9.png", 200, 360,
                ThemeFullPack.withAlphaHex(cardL, "EE"), ThemeFullPack.withAlphaHex(cardD, "EE"),
                strokeL, strokeD, huRad, variant, 2, 20, 20);
        for (Map.Entry<String, byte[]> e : ThemeStatusBar.renderXiaomiStatusBarIcons(m).entrySet()) {
            sysuiFiles.put(DAY_DIR + e.getKey(), e.getValue());
            sysuiFiles.put(NIGHT_DIR + e.getKey(), e.getValue());
        }
        for (String[] pair : MIUI_SYSUI_VOL_ICONS) {
            putDayNightImg(sysuiFiles, r,
                    "theme/vol/vol_" + pair[0] + "_light.png",
                    "theme/vol/vol_" + pair[0] + "_dark.png", pair[1], 68, 68);
        }
        putSurfaceDayNightImg(sysuiFiles, r, "theme/media_player_bg.png", "theme/media_player_bg_dark.png",
                "media_player_bg.png", 540, 240, m, ThemeFullPack.withAlphaHex(cardD, "EE"), strokeD, huRad, variant);
        putSurfaceDayNightImg(sysuiFiles, r, "theme/volume_panel_bg.png", "theme/volume_panel_bg_dark.png",
                "volume_panel_bg.png", 200, 420, m, ThemeFullPack.withAlphaHex(cardD, "EE"), strokeD, cardRad, variant);
        putBothImg(sysuiFiles, r, "theme/seek_thumb.png", "media_seek_thumb.png", 48, 48);
        putBothImg(sysuiFiles, r, "theme/lock_pin_key_bg.png", "keyguard_pin_key_bg.png", 160, 160);
        putBothImg(sysuiFiles, r, "theme/lock_pin_dot_empty.png", "keyguard_pin_dot_empty.png", 44, 44);
        putBothImg(sysuiFiles, r, "theme/lock_pin_dot_filled.png", "keyguard_pin_dot_filled.png", 44, 44);
        putBothImg(sysuiFiles, r, "theme/lock_quick_bg.png", "keyguard_shortcut_bg.png", 128, 128);
        putBothImg(sysuiFiles, r, "theme/lock_charge_icon.png", "keyguard_charge_icon.png", 64, 64);
        putDayNightImg(sysuiFiles, r, "theme/lock_unlock_indicator_dark.png", "theme/lock_unlock_indicator_white.png",
                "keyguard_unlock_indicator.png", 160, 48);
        putBothImg(sysuiFiles, r, "theme/qs_tile_on.png", "qs_tile_bg_active.png", 160, 160);
        putDayNightImg(sysuiFiles, r, "theme/qs_tile_off.png", "theme/qs_tile_off_dark.png",
                "qs_tile_bg_inactive.png", 160, 160);
        putDayNightImg(sysuiFiles, r, "theme/dialog_close_light.png", "theme/dialog_close_dark.png",
                "notification_guts_close.png", 64, 64);
        ThemeFullPack.putNestedZip(outer, "com.android.systemui", tempDir, sysuiFiles, cancelled);
        modules++;

        // 3. com.miui.home
        LinkedHashMap<String, String> homeDimens = new LinkedHashMap<>();
        homeDimens.put("folder_preview_width", "45.0dp");
        homeDimens.put("folder_preview_height", "45.0dp");
        homeDimens.put("folder_preview_item_padding", "0.3dp");
        homeDimens.put("folder_corner_radius", m.folderCornerRadius + "dp");
        int sbRad = "voxel".equals(variant) ? 4 : 42;
        byte[] sbL = ThemeFullPack.renderSoftPillPair(
                156, 126, ThemeFullPack.withAlphaHex(cardL, "D8"),
                ThemeFullPack.withAlphaHex(m.accentSecondary, "40"), sbRad)[1];
        byte[] sbD = ThemeFullPack.renderSoftPillPair(
                156, 126, ThemeFullPack.withAlphaHex(cardD, "D8"), strokeD, sbRad)[1];
        byte[] hsL = ThemeFullPack.renderSoftPillPair(
                240, 120, ThemeFullPack.withAlphaHex(m.folderBgLight, "CC"),
                ThemeFullPack.withAlphaHex(m.accentSecondary, "38"), sbRad)[1];
        byte[] hsD = ThemeFullPack.renderSoftPillPair(
                240, 120, ThemeFullPack.withAlphaHex(m.folderBgDark, "CC"), strokeD, sbRad)[1];
        LinkedHashMap<String, byte[]> homeFiles = new LinkedHashMap<>();
        homeFiles.put("theme_values.xml", miuiValuesXml(false, homeColors(m, false), homeDimens, null));
        homeFiles.put("nightmode/theme_values.xml", miuiValuesXml(true, homeColors(m, true), homeDimens, null));
        homeFiles.put(DAY_DIR + "bg_search_bar_light.9.png", sbL);
        homeFiles.put(DAY_DIR + "bg_search_bar_dark.9.png", sbD);
        homeFiles.put(NIGHT_DIR + "bg_search_bar_light.9.png", sbD);
        homeFiles.put(NIGHT_DIR + "bg_search_bar_dark.9.png", sbD);
        homeFiles.put(DAY_DIR + "hotseat_background.9.png", hsL);
        homeFiles.put(NIGHT_DIR + "hotseat_background.9.png", hsD);
        // Avoid raster folder_background.png / folder_icon_cover.png so HyperOS frosted-glass folders stay intact.
        putBothImg(homeFiles, r, "theme/dock_bar_bg.png", "hotseat_bg.png", 540, 120);
        putBothImg(homeFiles, r, "theme/indicator_active.png", "workspace_page_indicator_selected.png", 32, 32);
        putBothImg(homeFiles, r, "theme/indicator_inactive.png", "workspace_page_indicator_normal.png", 32, 32);
        putBothImg(homeFiles, r, "theme/indicator_active.png", "workspace_seekpoint_highlight_7dp.png", 24, 24);
        putBothImg(homeFiles, r, "theme/indicator_inactive.png", "workspace_seekpoint_normal_7dp.png", 24, 24);
        putBothImg(homeFiles, r, "theme/indicator_active.png", "workspace_seekpoint_highlight_dark_7dp.png", 24, 24);
        putBothImg(homeFiles, r, "theme/indicator_inactive.png", "workspace_seekpoint_normal_dark_7dp.png", 24, 24);
        putDayNightImg(homeFiles, r, "theme/launcher_icon_bg_frost.png", "theme/launcher_icon_folder_dark.png",
                "icon_background_frost.png", 168, 168);
        ThemeFullPack.putNestedZip(outer, "com.miui.home", tempDir, homeFiles, cancelled);
        modules++;

        // 4. com.android.settings
        LinkedHashMap<String, String> settingsDimens = new LinkedHashMap<>();
        settingsDimens.put("miuix_preference_high_light_radius", "18dp");
        LinkedHashMap<String, Integer> settingsIntsL = miuiCommonIntegers(false, isDarkHex(m.settingsBgLight), false);
        LinkedHashMap<String, Integer> settingsIntsD = miuiCommonIntegers(true, isDarkHex(m.settingsBgLight), false);
        LinkedHashMap<String, byte[]> settingsFiles = new LinkedHashMap<>();
        settingsFiles.put("theme_values.xml", miuiValuesXml(false, settingsColors(m, false), settingsDimens, null, settingsIntsL));
        settingsFiles.put("nightmode/theme_values.xml", miuiValuesXml(true, settingsColors(m, true), settingsDimens, null, settingsIntsD));
        settingsFiles.put(DAY_DIR + "miuix_appcompat_settings_window_bg_light.9.png",
                ThemeFullPack.renderSolidNinePatchPair(12, 22, m.settingsBgLight, null, null)[1]);
        settingsFiles.put(NIGHT_DIR + "miuix_appcompat_settings_window_bg_light.9.png",
                ThemeFullPack.renderSolidNinePatchPair(12, 22, m.settingsBgDark, null, null)[1]);
        putCardPair9p(settingsFiles, "miuix_appcompat_dialog_bg.9.png", 240, 140,
                m.settingsCardLight, m.settingsCardDark, strokeL, strokeD, cardRad, variant, 2, 20, 16);
        for (String[] pair : MIUI_SETTINGS_ICONS) {
            int sz = Integer.parseInt(pair[2]);
            putBothImg(settingsFiles, r, pair[0], pair[1], sz, sz);
        }
        putBothImg(settingsFiles, r, "theme/about_banner_os.png", "device_info_banner.png", 640, 422);
        putBothImg(settingsFiles, r, "theme/switch_track_on.png", "miuix_appcompat_sliding_button_bar_on_bg.png", 100, 60);
        putBothImg(settingsFiles, r, "theme/switch_track_off.png", "miuix_appcompat_sliding_button_bar_off_bg.png", 100, 60);
        putBothImg(settingsFiles, r, "theme/check_on.png", "btn_check_on.png", 64, 64);
        putBothImg(settingsFiles, r, "theme/check_off.png", "btn_check_off.png", 64, 64);
        putBothImg(settingsFiles, r, "theme/radio_on.png", "btn_radio_on.png", 64, 64);
        putBothImg(settingsFiles, r, "theme/radio_off.png", "btn_radio_off.png", 64, 64);
        ThemeFullPack.putNestedZip(outer, "com.android.settings", tempDir, settingsFiles, cancelled);
        modules++;

        // 5. com.android.contacts (flip default_theme=false only when all 12 dial_num_*.png exist for that mode)
        LinkedHashMap<String, Integer> navIntsL = miuiCommonIntegers(false, isDarkHex(m.surfaceLight), true);
        LinkedHashMap<String, Integer> navIntsD = miuiCommonIntegers(true, isDarkHex(m.surfaceLight), true);
        LinkedHashMap<String, Integer> contactsIntsL = miuiCommonIntegers(false, isDarkHex(m.dialerBgLight), true);
        LinkedHashMap<String, Integer> contactsIntsD = miuiCommonIntegers(true, isDarkHex(m.dialerBgLight), true);
        LinkedHashMap<String, String> contactsDimens = new LinkedHashMap<>();
        contactsDimens.put("double_call_btn_divider", "0.5dp");
        LinkedHashMap<String, Boolean> contactsBoolsL = new LinkedHashMap<>();
        contactsBoolsL.put("default_theme", !hasDialNumsLight);
        contactsBoolsL.put("status_bar_color_enable", false);
        contactsBoolsL.put("status_bar_color_white", isDarkHex(m.dialerBgLight));
        LinkedHashMap<String, Boolean> contactsBoolsD = new LinkedHashMap<>();
        contactsBoolsD.put("default_theme", !hasDialNumsDark);
        contactsBoolsD.put("status_bar_color_enable", false);
        contactsBoolsD.put("status_bar_color_white", true);
        int callRad = "voxel".equals(variant) ? 4 : 48;
        String simBorder = ThemeFullPack.withAlphaHex(m.dialerCallBtn, "CC");
        byte[] simN = ThemeFullPack.renderCardNinePatchPair(
                177, 138, m.dialerCallBtn, simBorder,
                callRad, variant, 2, 20, 16)[1];
        byte[] simP = ThemeFullPack.renderCardNinePatchPair(
                177, 138, ThemeFullPack.blendHex(m.dialerCallBtn, "#FF000000", 0.16),
                ThemeFullPack.withAlphaHex(m.dialerCallBtn, "DD"), callRad, variant, 2, 20, 16)[1];
        byte[] callBgPng = renderRoundedCardPng(
                180, 180, m.dialerCallBtn, simBorder, "voxel".equals(variant) ? 16 : 90, variant, 2);
        byte[] simTrans48 = ThemeFullPack.encodeTransparentPng(48, 48);
        byte[] sim1BadgeL = renderSimBadgePng(51, 1, m.textSecondaryLight);
        byte[] sim2BadgeL = renderSimBadgePng(51, 2, m.textSecondaryLight);
        byte[] sim1BadgeD = renderSimBadgePng(51, 1, m.textSecondaryDark);
        byte[] sim2BadgeD = renderSimBadgePng(51, 2, m.textSecondaryDark);
        int pressRad = "voxel".equals(variant) ? 4 : 20;
        LinkedHashMap<String, byte[]> contactsFiles = new LinkedHashMap<>();
        contactsFiles.put("theme_values.xml", miuiValuesXml(false, contactsColors(m, false), contactsDimens, contactsBoolsL, contactsIntsL));
        contactsFiles.put("nightmode/theme_values.xml", miuiValuesXml(true, contactsColors(m, true), contactsDimens, contactsBoolsD, contactsIntsD));
        contactsFiles.put(DAY_DIR + "btn_call_sim1_normal.9.png", simN);
        contactsFiles.put(DAY_DIR + "btn_call_sim1_press.9.png", simP);
        contactsFiles.put(NIGHT_DIR + "btn_call_sim1_normal.9.png", simN);
        contactsFiles.put(NIGHT_DIR + "btn_call_sim1_press.9.png", simP);
        contactsFiles.put(DAY_DIR + "btn_call_sim2_normal.9.png", simN);
        contactsFiles.put(DAY_DIR + "btn_call_sim2_press.9.png", simP);
        contactsFiles.put(NIGHT_DIR + "btn_call_sim2_normal.9.png", simN);
        contactsFiles.put(NIGHT_DIR + "btn_call_sim2_press.9.png", simP);
        contactsFiles.put(DAY_DIR + "dialer_btn_call_bg.png", callBgPng);
        contactsFiles.put(NIGHT_DIR + "dialer_btn_call_bg.png", callBgPng);
        contactsFiles.put(DAY_DIR + "sim_1.png", simTrans48);
        contactsFiles.put(DAY_DIR + "sim_2.png", simTrans48);
        contactsFiles.put(NIGHT_DIR + "sim_1.png", simTrans48);
        contactsFiles.put(NIGHT_DIR + "sim_2.png", simTrans48);
        contactsFiles.put(DAY_DIR + "sim1_new.png", sim1BadgeL);
        contactsFiles.put(DAY_DIR + "sim2_new.png", sim2BadgeL);
        contactsFiles.put(NIGHT_DIR + "sim1_new.png", sim1BadgeD);
        contactsFiles.put(NIGHT_DIR + "sim2_new.png", sim2BadgeD);
        putCardPair9p(contactsFiles, "dialer_btn_call_sim1_bg.9.png", 177, 150,
                m.dialerCallBtn, m.dialerCallBtn, simBorder, simBorder, callRad, variant, 2, 20, 16);
        putCardPair9p(contactsFiles, "dialer_btn_call_sim2_bg.9.png", 178, 150,
                m.dialerCallBtn, m.dialerCallBtn, simBorder, simBorder, callRad, variant, 2, 20, 16);
        putCardPair9p(contactsFiles, "dialerpad_background.9.png", 202, 222,
                m.dialerBgLight, m.dialerBgDark, strokeL, strokeD, cardRad, variant, 2, 20, 16);
        putCardPair9p(contactsFiles, "dialer_background_new.9.png", 268, 268,
                m.dialerBgLight, m.dialerBgDark, strokeL, strokeD, cardRad, variant, 2, 20, 16);
        putCardPair9p(contactsFiles, "dialer_button_pressed.9.png", 120, 96,
                ThemeFullPack.withAlphaHex(m.accent, "28"), ThemeFullPack.withAlphaHex(m.accent, "38"),
                ThemeFullPack.withAlphaHex(m.accent, "44"), ThemeFullPack.withAlphaHex(m.accent, "55"),
                pressRad, variant, 1, 14, 12);
        putBothImg(contactsFiles, r, "theme/dial_call.png", "dialer_btn_call_normal.png", 80, 80);
        putBothImg(contactsFiles, r, "theme/dial_call.png", "dialer_btn_call_pressed.png", 80, 80);
        putBothImg(contactsFiles, r, "theme/dial_del.png", "dialer_digits_clear_btn_normal.png", 80, 80);
        putBothImg(contactsFiles, r, "theme/dial_del.png", "dialer_digits_clear_btn.png", 87, 84);
        putBothImg(contactsFiles, r, "theme/dial_del.png", "dialer_digits_clear_btn_os3.png", 87, 84);
        putDayNightImg(contactsFiles, r, "theme/dial_btn.png", "theme/dial_btn_dark.png", "dialer_button_normal.png", 120, 120);
        putBothImg(contactsFiles, r, "theme/dial_call_fab.png", "dialer_call_fab.png", 144, 144);
        putBothImg(contactsFiles, r, "theme/dial_call_pill.png", "btn_call_pill_normal.png", 280, 102);
        putBothImg(contactsFiles, r, "theme/dial_call_pill_sel.png", "btn_call_pill_pressed.png", 280, 102);
        putBothImg(contactsFiles, r, "theme/dial_key_sel.png", "dialer_key_pressed_bg.png", 180, 76);
        putBothImg(contactsFiles, r, "theme/dial_tab_dialer_nor.png", "ic_tab_dialer_normal.png", 64, 64);
        putBothImg(contactsFiles, r, "theme/dial_tab_dialer_sel.png", "ic_tab_dialer_selected.png", 64, 64);
        putBothImg(contactsFiles, r, "theme/dial_tab_contact_nor.png", "ic_tab_contacts_normal.png", 64, 64);
        putBothImg(contactsFiles, r, "theme/dial_tab_contact_sel.png", "ic_tab_contacts_selected.png", 64, 64);
        putBothImg(contactsFiles, r, "theme/dial_tab_collect_nor.png", "ic_tab_favorite_normal.png", 64, 64);
        putBothImg(contactsFiles, r, "theme/dial_tab_collect_sel.png", "ic_tab_favorite_selected.png", 64, 64);
        putBothImg(contactsFiles, r, "theme/dialpad_bg.png", "dialpad_background.png", 720, 408);
        if (hasDialNumsLight) {
            for (String dk : DIAL_NUM_KEYS) {
                putImgIfPresent(contactsFiles, r, "theme/dial_num_" + dk + ".png",
                        DAY_DIR + "dial_num_" + dk + "_wht.png", 120, 120);
                putImgIfPresent(contactsFiles, r, "theme/dial_num_" + dk + ".png",
                        DAY_DIR + "dial_num_" + dk + ".png", 120, 120);
            }
        }
        if (hasDialNumsDark) {
            for (String dk : DIAL_NUM_KEYS) {
                putImgIfPresent(contactsFiles, r, "theme/dial_num_dark_" + dk + ".png",
                        NIGHT_DIR + "dial_num_" + dk + "_wht.png", 120, 120);
                putImgIfPresent(contactsFiles, r, "theme/dial_num_dark_" + dk + ".png",
                        NIGHT_DIR + "dial_num_" + dk + ".png", 120, 120);
            }
        }
        ThemeFullPack.putNestedZip(outer, "com.android.contacts", tempDir, contactsFiles, cancelled);
        modules++;

        // 6. com.android.mms
        int bubRad = "voxel".equals(variant) ? 6 : 34;
        byte[] bubOut = ThemeFullPack.renderCardNinePatchPair(
                254, 170, m.mmsBubbleOut, ThemeFullPack.withAlphaHex(m.accentPressed, "66"),
                bubRad, variant, 2, 28, 22)[1];
        byte[] bubOutMi = ThemeFullPack.renderCardNinePatchPair(
                254, 170, ThemeFullPack.blendHex(m.mmsBubbleOut, m.accentSecondary, 0.18),
                ThemeFullPack.withAlphaHex(m.accentPressed, "66"), bubRad, variant, 2, 28, 22)[1];
        byte[] bubInL = ThemeFullPack.renderCardNinePatchPair(
                254, 170, m.mmsBubbleInLight, strokeL, bubRad, variant, 2, 28, 22)[1];
        byte[] bubInD = ThemeFullPack.renderCardNinePatchPair(
                254, 170, m.mmsBubbleInDark, strokeD, bubRad, variant, 2, 28, 22)[1];
        LinkedHashMap<String, byte[]> mmsFiles = new LinkedHashMap<>();
        mmsFiles.put("theme_values.xml", miuiValuesXml(false, mmsColors(m, false), null, null, navIntsL));
        mmsFiles.put("nightmode/theme_values.xml", miuiValuesXml(true, mmsColors(m, true), null, null, navIntsD));
        mmsFiles.put(DAY_DIR + "message_bubble_out_bg_n.9.png", bubOut);
        mmsFiles.put(DAY_DIR + "message_bubble_out_last_bg.9.png", bubOut);
        mmsFiles.put(DAY_DIR + "mi_message_bubble_out_bg_n.9.png", bubOutMi);
        mmsFiles.put(DAY_DIR + "message_bubble_in_bg_n.9.png", bubInL);
        mmsFiles.put(NIGHT_DIR + "message_bubble_out_bg_n.9.png", bubOut);
        mmsFiles.put(NIGHT_DIR + "message_bubble_out_last_bg.9.png", bubOut);
        mmsFiles.put(NIGHT_DIR + "mi_message_bubble_out_bg_n.9.png", bubOutMi);
        mmsFiles.put(NIGHT_DIR + "message_bubble_in_bg_n.9.png", bubInD);
        putCardPair9p(mmsFiles, "verification_card_bg.9.png", 260, 140,
                ThemeFullPack.blendHex(cardL, m.accent, 0.08), ThemeFullPack.blendHex(cardD, m.accent, 0.14),
                ThemeFullPack.withAlphaHex(m.accent, "44"), ThemeFullPack.withAlphaHex(m.accent, "55"),
                cardRad, variant, 2, 20, 16);
        putCardPair9p(mmsFiles, "conversation_item_bg.9.png", 240, 120,
                cardL, cardD, strokeL, strokeD, cardRad, variant, 1, 18, 14);
        putBothImg(mmsFiles, r, "theme/mms_empty.png", "ic_conversation_empty.png", 240, 240);
        putBothImg(mmsFiles, r, "theme/sms_verify_icon.png", "ic_verification_code.png", 84, 84);
        putBothImg(mmsFiles, r, "theme/mms_bubble_out.png", "message_bubble_out_preview.png", 178, 140);
        putBothImg(mmsFiles, r, "theme/mms_bubble_in.png", "message_bubble_in_preview.png", 178, 140);
        ThemeFullPack.putNestedZip(outer, "com.android.mms", tempDir, mmsFiles, cancelled);
        modules++;

        // 7. com.miui.securitycenter
        writeAppModule(outer, tempDir, cancelled, "com.miui.securitycenter", m, ThemeFullXiaomi::securityColors, null, files -> {
            putCardPair9p(files, "security_card_bg.9.png", 240, 140, cardL, cardD, strokeL, strokeD, cardRad, variant, 2, 20, 16);
            for (String[] pair : MIUI_SECURITY_POWER_ICONS) {
                putBothImg(files, r, "theme/power/" + pair[0] + ".png", pair[1], 96, 96);
            }
            putBothImg(files, r, "theme/settings/battery.png", "ic_security_battery.png", 84, 84);
            putBothImg(files, r, "theme/settings/security.png", "ic_security_shield.png", 84, 84);
            putBothImg(files, r, "theme/settings/storage.png", "ic_security_clean.png", 84, 84);
        });
        modules++;

        // 8. framework-res (includes HyperOS 3/4 v17 Material You keys)
        LinkedHashMap<String, String> fwL = new LinkedHashMap<>();
        fwL.put("system_neutral1_900", m.textPrimaryLight);
        fwL.put("system_neutral2_700", m.textSecondaryLight);
        fwL.put("system_neutral2_500", m.textSecondaryLight);
        fwL.put("system_neutral1_50", m.surfaceCardLight);
        fwL.put("system_outline_light", m.textSecondaryLight);
        fwL.put("system_surface_container_light", m.surfaceCardLight);
        fwL.put("system_surface_bright_light", m.surfaceLight);
        fwL.put("system_on_surface_light", m.textPrimaryLight);
        fwL.put("system_surface_container_high_light", ThemeFullPack.blendHex(m.surfaceCardLight, m.textPrimaryLight, 0.06));
        fwL.put("system_on_surface_variant_light", m.textSecondaryLight);
        fwL.put("system_surface_container_highest_light", ThemeFullPack.blendHex(m.surfaceCardLight, m.textPrimaryLight, 0.08));
        fwL.put("system_neutral1_200", ThemeFullPack.withAlphaHex(m.textPrimaryLight, "24"));
        fwL.put("system_accent1_600", m.accent);
        fwL.put("primary_text_default_material_light", m.textPrimaryLight);
        fwL.put("notification_default_color_light", m.textPrimaryLight);
        fwL.put("materialColorPrimary", m.accent);
        fwL.put("materialColorOnSurface", m.textPrimaryLight);
        fwL.put("materialColorOnSurfaceVariant", m.textSecondaryLight);
        LinkedHashMap<String, String> fwD = new LinkedHashMap<>();
        fwD.put("system_neutral1_900", m.textPrimaryDark);
        fwD.put("system_neutral2_700", m.textSecondaryDark);
        fwD.put("system_neutral2_500", m.textSecondaryDark);
        fwD.put("system_neutral1_50", m.surfaceCardDark);
        fwD.put("system_outline_light", m.textSecondaryDark);
        fwD.put("system_surface_container_light", m.surfaceCardDark);
        fwD.put("system_surface_bright_light", m.surfaceDark);
        fwD.put("system_on_surface_light", m.textPrimaryDark);
        fwD.put("system_surface_container_high_light", ThemeFullPack.blendHex(m.surfaceCardDark, m.textPrimaryDark, 0.06));
        fwD.put("system_on_surface_variant_light", m.textSecondaryDark);
        fwD.put("system_surface_container_highest_light", ThemeFullPack.blendHex(m.surfaceCardDark, m.textPrimaryDark, 0.12));
        fwD.put("system_neutral1_200", ThemeFullPack.withAlphaHex(m.textPrimaryDark, "33"));
        fwD.put("system_accent1_600", m.accentDark);
        fwD.put("primary_text_default_material_light", m.textPrimaryDark);
        fwD.put("notification_default_color_light", m.textPrimaryDark);
        fwD.put("materialColorPrimary", m.accentDark);
        fwD.put("materialColorOnSurface", m.textPrimaryDark);
        fwD.put("materialColorOnSurfaceVariant", m.textSecondaryDark);
        LinkedHashMap<String, byte[]> fwFiles = new LinkedHashMap<>();
        fwFiles.put("theme_values.xml", miuiValuesXml(false, fwL, null, null));
        fwFiles.put("nightmode/theme_values.xml", miuiValuesXml(true, fwD, null, null));
        ThemeFullPack.putNestedZip(outer, "framework-res", tempDir, fwFiles, cancelled);
        modules++;

        // 9. framework-miui-res
        writeAppModule(outer, tempDir, cancelled, "framework-miui-res", m, ThemeFullXiaomi::miuixSharedColors, null, files ->
                putCardPair9p(files, "miuix_appcompat_dialog_bg_light.9.png", 220, 140,
                        cardL, cardD, strokeL, strokeD, cardRad, variant, 2, 20, 16));
        modules++;

        // 10. lockscreen
        LinkedHashMap<String, byte[]> lockFiles = new LinkedHashMap<>();
        lockFiles.put("advance/manifest.xml",
                xiaomiLockscreenXml(m, hasFont, hasFrame, hasBadge, hasDial, hasChargeIcon, hasUnlockInd,
                        hasDial && hasDialNight, hasMusicCard, hasFpIcon, hasFpRing)
                        .getBytes(StandardCharsets.UTF_8));
        lockFiles.put("advance/lock_bg.jpg", lockBg);
        putImgIfPresent(lockFiles, r, "theme/lock_clock_frame.png", "advance/lock_clock_frame.png", 640, 260);
        putImgIfPresent(lockFiles, r, "theme/lock_badge.png", "advance/lock_badge.png", 160, 160);
        putImgIfPresent(lockFiles, r, "theme/lock_unlock_indicator_white.png", "advance/lock_unlock_indicator_white.png", 160, 48);
        putImgIfPresent(lockFiles, r, "theme/clock_dial_day.png", "advance/clock_dial_day.png", 420, 420);
        if (hasDial && hasDialNight) {
            putImgIfPresent(lockFiles, r, "theme/clock_dial_night.png", "advance/clock_dial_night.png", 420, 420);
        }
        putImgIfPresent(lockFiles, r, "theme/clock_hand_hour.png", "advance/clock_hand_hour.png", 420, 420);
        putImgIfPresent(lockFiles, r, "theme/clock_hand_minute.png", "advance/clock_hand_minute.png", 420, 420);
        putImgIfPresent(lockFiles, r, "theme/clock_hand_second.png", "advance/clock_hand_second.png", 420, 420);
        putImgIfPresent(lockFiles, r, "theme/lock_charge_icon.png", "advance/lock_charge_icon.png", 64, 64);
        putImgIfPresent(lockFiles, r, "theme/widget_music_card.png", "advance/widget_music_card.png", 480, 240);
        putImgIfPresent(lockFiles, r, "theme/fp_icon.png", "advance/fp_icon.png", 144, 144);
        putImgIfPresent(lockFiles, r, "theme/fp_ring.png", "advance/fp_ring.png", 216, 216);
        if (hasFont) lockFiles.put("advance/digits.ttf", fontBytes);
        ThemeFullPack.putNestedZip(outer, "lockscreen", tempDir, lockFiles, cancelled);
        modules++;

        // 11. clock_2x4
        LinkedHashMap<String, byte[]> clockFiles = new LinkedHashMap<>();
        clockFiles.put("advance/manifest.xml",
                xiaomiClock2x4Xml(m, hasFont, hasFrame, hasWidgetDial,
                        hasWidgetDial && hasDialNight, hasCalendarCard).getBytes(StandardCharsets.UTF_8));
        putImgIfPresent(clockFiles, r, "theme/lock_clock_frame.png", "advance/lock_clock_frame.png", 640, 260);
        putImgIfPresent(clockFiles, r, "theme/clock_dial_day.png", "advance/clock_dial_day.png", 240, 240);
        if (hasWidgetDial && hasDialNight) {
            putImgIfPresent(clockFiles, r, "theme/clock_dial_night.png", "advance/clock_dial_night.png", 240, 240);
        }
        putImgIfPresent(clockFiles, r, "theme/clock_hand_hour.png", "advance/clock_hand_hour.png", 240, 240);
        putImgIfPresent(clockFiles, r, "theme/clock_hand_minute.png", "advance/clock_hand_minute.png", 240, 240);
        putImgIfPresent(clockFiles, r, "theme/widget_calendar_card.png", "advance/widget_calendar_card.png", 480, 240);
        if (hasFont) clockFiles.put("advance/digits.ttf", fontBytes);
        ThemeFullPack.putNestedZip(outer, "clock_2x4", tempDir, clockFiles, cancelled);
        modules++;

        // 12. clock_2x2
        LinkedHashMap<String, byte[]> clock2Files = new LinkedHashMap<>();
        clock2Files.put("advance/manifest.xml",
                xiaomiClock2x2Xml(m, hasFont, hasDial, hasDial && hasDialNight).getBytes(StandardCharsets.UTF_8));
        putImgIfPresent(clock2Files, r, "theme/clock_dial_day.png", "advance/clock_dial_day.png", 400, 400);
        if (hasDial && hasDialNight) {
            putImgIfPresent(clock2Files, r, "theme/clock_dial_night.png", "advance/clock_dial_night.png", 400, 400);
        }
        putImgIfPresent(clock2Files, r, "theme/clock_hand_hour.png", "advance/clock_hand_hour.png", 400, 400);
        putImgIfPresent(clock2Files, r, "theme/clock_hand_minute.png", "advance/clock_hand_minute.png", 400, 400);
        putImgIfPresent(clock2Files, r, "theme/clock_hand_second.png", "advance/clock_hand_second.png", 400, 400);
        if (hasFont) clock2Files.put("advance/digits.ttf", fontBytes);
        ThemeFullPack.putNestedZip(outer, "clock_2x2", tempDir, clock2Files, cancelled);
        modules++;

        // 13. com.android.incallui
        LinkedHashMap<String, String> incallDimens = new LinkedHashMap<>();
        incallDimens.put("incoming_avatar_diameter", "180.0dp");
        incallDimens.put("call_info_name_text_size", "28.0sp");
        incallDimens.put("call_info_label_number_text_size", "14.0sp");
        writeAppModule(outer, tempDir, cancelled, "com.android.incallui", m, ThemeFullXiaomi::incalluiColors, incallDimens, files -> {
            files.put(DAY_DIR + "incall_background.9.png",
                    ThemeFullPack.renderSolidNinePatchPair(120, 220, m.dialerBgLight, null, null)[1]);
            files.put(NIGHT_DIR + "incall_background.9.png",
                    ThemeFullPack.renderSolidNinePatchPair(120, 220, m.dialerBgDark, null, null)[1]);
            byte[] endN = ThemeFullPack.renderCardNinePatchPair(
                    180, 120, "#FFD94E4E", "#CCD94E4E", callRad, variant, 2, 20, 16)[1];
            byte[] endP = ThemeFullPack.renderCardNinePatchPair(
                    180, 120, ThemeFullPack.blendHex("#FFD94E4E", "#FF000000", 0.16), "#DDD94E4E",
                    callRad, variant, 2, 20, 16)[1];
            files.put(DAY_DIR + "btn_end_normal.9.png", endN);
            files.put(NIGHT_DIR + "btn_end_normal.9.png", endN);
            files.put(DAY_DIR + "btn_end_pressed.9.png", endP);
            files.put(NIGHT_DIR + "btn_end_pressed.9.png", endP);
            putBothImg(files, r, "theme/dial_call.png", "btn_answer_normal.png", 96, 96);
            putBothImg(files, r, "theme/dial_call_fab.png", "btn_call_fab.png", 144, 144);
            putDayNightImg(files, r, "theme/dial_btn.png", "theme/dial_btn_dark.png", "btn_dialpad_key.png", 120, 120);
            putBothImg(files, r, "theme/dial_del.png", "btn_dialpad_clear.png", 80, 80);
            putBothImg(files, r, "theme/dial_call_pill.png", "incall_dial_pill_bg.png", 280, 102);
            putBothImg(files, r, "theme/dial_call_pill_sel.png", "incall_dial_pill_pressed.png", 280, 102);
            putBothImg(files, r, "theme/incall_avatar_bg.png", "incall_avatar_bg.png", 240, 240);
            putBothImg(files, r, "theme/incall_answer.png", "incall_btn_answer.png", 144, 144);
            putBothImg(files, r, "theme/incall_decline.png", "incall_btn_decline.png", 144, 144);
        });
        modules++;

        // 14. com.android.deskclock
        writeAppModule(outer, tempDir, cancelled, "com.android.deskclock", m, ThemeFullXiaomi::deskclockColors, null, files -> {
            putCardPair9p(files, "clock_card_bg.9.png", 220, 140, cardL, cardD, strokeL, strokeD, cardRad, variant, 2, 20, 16);
            putDayNightImg(files, r, "theme/clock_dial_day.png", "theme/clock_dial_night.png", "clock_dial_bg.png", 360, 360);
            putBothImg(files, r, "theme/clock_hand_hour.png", "clock_hand_hour.png", 360, 360);
            putBothImg(files, r, "theme/clock_hand_minute.png", "clock_hand_minute.png", 360, 360);
            putBothImg(files, r, "theme/clock_hand_second.png", "clock_hand_second.png", 360, 360);
            putBothImg(files, r, "theme/clock_btn_start.png", "btn_timer_start.png", 128, 128);
            putBothImg(files, r, "theme/clock_btn_end.png", "btn_timer_stop.png", 128, 128);
            putBothImg(files, r, "theme/clock_btn_reset.png", "btn_timer_reset.png", 128, 128);
            putBothImg(files, r, "theme/status_alarm.png", "ic_alarm_tab.png", 64, 64);
        });
        modules++;

        // 15. com.miui.calculator
        writeAppModule(outer, tempDir, cancelled, "com.miui.calculator", m, ThemeFullXiaomi::calculatorColors, null, files -> {
            int keyRad = "voxel".equals(variant) ? 6 : 36;
            putCardPair9p(files, "calculator_btn_bg.9.png", 120, 120, cardL, cardD, strokeL, strokeD, keyRad, variant, 2, 16, 16);
            putCardPair9p(files, "calculator_btn_operator_bg.9.png", 120, 120,
                    m.qsInactiveBgLight, m.qsInactiveBgDark, strokeL, strokeD, keyRad, variant, 2, 16, 16);
            byte[] eqBg = ThemeFullPack.renderCardNinePatchPair(
                    120, 120, m.accent, ThemeFullPack.withAlphaHex(m.accentPressed, "AA"),
                    keyRad, variant, 2, 16, 16)[1];
            files.put(DAY_DIR + "calculator_btn_equal_bg.9.png", eqBg);
            files.put(NIGHT_DIR + "calculator_btn_equal_bg.9.png", eqBg);
            putDayNightImg(files, r, "theme/dial_btn.png", "theme/dial_btn_dark.png", "calculator_key_sprite.png", 120, 120);
            putBothImg(files, r, "theme/dial_del.png", "calculator_clear_icon.png", 80, 80);
            putSurfaceDayNightImg(files, r, "theme/calc_key_num.png", "theme/calc_key_num_dark.png",
                    "calc_key_num.png", 144, 144, m, m.dialerKeyBgDark, strokeD, keyRad, variant);
            putSurfaceDayNightImg(files, r, "theme/calc_key_op.png", "theme/calc_key_op_dark.png",
                    "calc_key_op.png", 144, 144, m, m.qsInactiveBgDark, strokeD, keyRad, variant);
            putBothImg(files, r, "theme/calc_key_eq.png", "calc_key_eq.png", 144, 144);
        });
        modules++;

        // 16. com.android.calendar
        writeAppModule(outer, tempDir, cancelled, "com.android.calendar", m, ThemeFullXiaomi::calendarColors, null, files -> {
            putCardPair9p(files, "calendar_card_bg.9.png", 220, 140, cardL, cardD, strokeL, strokeD, cardRad, variant, 2, 20, 16);
            putBothImg(files, r, "theme/indicator_active.png", "calendar_today_badge.png", 48, 48);
            putBothImg(files, r, "theme/indicator_inactive.png", "calendar_event_dot.png", 32, 32);
            putSurfaceDayNightImg(files, r, "theme/widget_calendar_card.png", "theme/widget_calendar_card_dark.png",
                    "widget_calendar_card.png", 480, 240, m, cardD, strokeD, cardRad, variant);
        });
        modules++;

        // 17. com.miui.notes
        writeAppModule(outer, tempDir, cancelled, "com.miui.notes", m, ThemeFullXiaomi::notesColors, null, files -> {
            putCardPair9p(files, "notes_card_bg.9.png", 240, 160, cardL, cardD, strokeL, strokeD, cardRad, variant, 2, 20, 16);
            putCleanBar9p(files, "notes_toolbar_bg.9.png", 120, 88, cardL, cardD, divL, divD, true);
            putBothImg(files, r, "theme/check_on.png", "notes_check_on.png", 64, 64);
            putBothImg(files, r, "theme/check_off.png", "notes_check_off.png", 64, 64);
            putBothImg(files, r, "theme/fm/folder.png", "notes_folder_icon.png", 84, 84);
            putBothImg(files, r, "theme/fm/doc.png", "notes_doc_icon.png", 84, 84);
            putNotesPaperDayNightImg(files, r, "notes_paper_bg.png", 360, 360, m);
            putBothImg(files, r, "theme/notes_fab_add.png", "notes_fab_add.png", 128, 128);
        });
        modules++;

        // 18. com.miui.weather2
        writeAppModule(outer, tempDir, cancelled, "com.miui.weather2", m, ThemeFullXiaomi::weatherColors, null, files -> {
            putCardPair9p(files, "weather_card_bg.9.png", 240, 160,
                    ThemeFullPack.withAlphaHex(cardL, "E6"), ThemeFullPack.withAlphaHex(cardD, "E6"),
                    strokeL, strokeD, cardRad, variant, 2, 20, 16);
            putCleanBar9p(files, "weather_toolbar_bg.9.png", 120, 88, cardL, cardD, divL, divD, false);
            putBothImg(files, r, "theme/indicator_active.png", "weather_page_indicator_on.png", 24, 24);
            putBothImg(files, r, "theme/indicator_inactive.png", "weather_page_indicator_off.png", 24, 24);
            putSurfaceDayNightImg(files, r, "theme/widget_weather_card.png", "theme/widget_weather_card_dark.png",
                    "widget_weather_card.png", 480, 240, m, ThemeFullPack.withAlphaHex(cardD, "E6"), strokeD, cardRad, variant);
        });
        modules++;

        // 19. com.android.fileexplorer
        writeAppModule(outer, tempDir, cancelled, "com.android.fileexplorer", m, ThemeFullXiaomi::fileexplorerColors, null, files -> {
            putCleanBar9p(files, "fileexplorer_topbar_bg.9.png", 160, 104, cardL, cardD, m.accent, m.accent, false);
            putCardPair9p(files, "fileexplorer_card_bg.9.png", 220, 140, cardL, cardD, strokeL, strokeD, cardRad, variant, 2, 20, 16);
            for (String[] pair : MIUI_FM_ICONS) {
                putBothImg(files, r, "theme/fm/" + pair[0] + ".png", pair[1], 84, 84);
            }
        });
        modules++;

        // 20. com.android.thememanager
        writeAppModule(outer, tempDir, cancelled, "com.android.thememanager", m, ThemeFullXiaomi::thememanagerColors, null, files -> {
            putCardPair9p(files, "thememanager_card_bg.9.png", 240, 160, cardL, cardD, strokeL, strokeD, cardRad, variant, 2, 20, 16);
            byte[] applyBtn = ThemeFullPack.renderCardNinePatchPair(
                    240, 96, m.accent, ThemeFullPack.withAlphaHex(m.accentPressed, "AA"),
                    "voxel".equals(variant) ? 6 : 42, variant, 2, 24, 16)[1];
            files.put(DAY_DIR + "thememanager_apply_btn_bg.9.png", applyBtn);
            files.put(NIGHT_DIR + "thememanager_apply_btn_bg.9.png", applyBtn);
            putBothImg(files, r, "theme/about_banner_glow.png", "thememanager_banner_glow.png", 640, 442);
        });
        modules++;

        // 21. com.miui.gallery
        writeAppModule(outer, tempDir, cancelled, "com.miui.gallery", m, ThemeFullXiaomi::galleryColors, null, files -> {
            putCardPair9p(files, "gallery_card_bg.9.png", 240, 160, cardL, cardD, strokeL, strokeD, cardRad, variant, 2, 20, 16);
            putCleanBar9p(files, "gallery_topbar_bg.9.png", 160, 104, cardL, cardD, divL, divD, false);
            putBothImg(files, r, "theme/check_on.png", "gallery_check_on.png", 64, 64);
            putBothImg(files, r, "theme/check_off.png", "gallery_check_off.png", 64, 64);
            putDayNightImg(files, r, "theme/dialog_close_light.png", "theme/dialog_close_dark.png",
                    "gallery_dialog_close.png", 64, 64);
        });
        modules++;

        // 22. com.miui.powerkeeper
        writeAppModule(outer, tempDir, cancelled, "com.miui.powerkeeper", m, ThemeFullXiaomi::powerkeeperColors, null, files -> {
            putCardPair9p(files, "powerkeeper_card_bg.9.png", 240, 160, cardL, cardD, strokeL, strokeD, cardRad, variant, 2, 20, 16);
            putBothImg(files, r, "theme/settings/battery.png", "ic_powerkeeper_battery.png", 84, 84);
            putBothImg(files, r, "theme/lock_charge_icon.png", "ic_powerkeeper_charge.png", 64, 64);
            for (String[] pair : MIUI_POWERKEEPER_ICONS) {
                putBothImg(files, r, "theme/power/" + pair[0] + ".png", pair[1], 84, 84);
            }
        });
        modules++;

        // 23. clock_1x2
        LinkedHashMap<String, byte[]> clock1Files = new LinkedHashMap<>();
        clock1Files.put("advance/manifest.xml",
                xiaomiClock1x2Xml(m, hasFont).getBytes(StandardCharsets.UTF_8));
        if (hasFont) clock1Files.put("advance/digits.ttf", fontBytes);
        ThemeFullPack.putNestedZip(outer, "clock_1x2", tempDir, clock1Files, cancelled);
        modules++;

        // 24. com.android.soundrecorder
        writeAppModule(outer, tempDir, cancelled, "com.android.soundrecorder", m, ThemeFullXiaomi::soundrecorderColors, null, files -> {
            putCardPair9p(files, "recorder_card_bg.9.png", 240, 160, cardL, cardD, strokeL, strokeD, cardRad, variant, 2, 20, 16);
            putCleanBar9p(files, "recorder_toolbar_bg.9.png", 120, 88, cardL, cardD, divL, divD, true);
            putBothImg(files, r, "theme/recorder_disc.png", "recorder_disc.png", 256, 256);
            putBothImg(files, r, "theme/recorder_btn_rec.png", "recorder_btn_rec.png", 144, 144);
            putBothImg(files, r, "theme/clock_btn_start.png", "recorder_btn_play.png", 128, 128);
            putBothImg(files, r, "theme/clock_btn_end.png", "recorder_btn_stop.png", 128, 128);
        });
        modules++;

        // 25. com.miui.player
        writeAppModule(outer, tempDir, cancelled, "com.miui.player", m, ThemeFullXiaomi::playerColors, null, files -> {
            int pRad = "voxel".equals(variant) ? 2 : 10;
            putCardPair9p(files, "player_card_bg.9.png", 240, 160, cardL, cardD, strokeL, strokeD, cardRad, variant, 2, 20, 16);
            putCleanBar9p(files, "player_mini_bar_bg.9.png", 160, 104, cardL, cardD, divL, divD, true);
            putCardPair9p(files, "player_seek_bg.9.png", 240, 20, m.qsInactiveBgLight, m.qsInactiveBgDark,
                    strokeL, strokeD, pRad, variant, 1, 8, 4);
            putCardPair9p(files, "player_seek_progress.9.png", 240, 20, m.accent, m.accentDark,
                    ThemeFullPack.withAlphaHex(m.accentPressed, "88"),
                    ThemeFullPack.withAlphaHex(m.accentPressedDark, "88"),
                    pRad, variant, 1, 8, 4);
            putBothImg(files, r, "theme/music_disc.png", "player_vinyl_disc.png", 256, 256);
            putSurfaceDayNightImg(files, r, "theme/media_player_bg.png", "theme/media_player_bg_dark.png",
                    "player_card_surface.png", 540, 240, m, cardD, strokeD, cardRad, variant);
            putSurfaceDayNightImg(files, r, "theme/widget_music_card.png", "theme/widget_music_card_dark.png",
                    "widget_music_card.png", 480, 240, m, cardD, strokeD, cardRad, variant);
            putBothImg(files, r, "theme/seek_thumb.png", "player_seek_thumb.png", 48, 48);
            putBothImg(files, r, "theme/clock_btn_start.png", "player_btn_play.png", 128, 128);
            putBothImg(files, r, "theme/clock_btn_end.png", "player_btn_pause.png", 128, 128);
        });
        modules++;

        // 26. com.android.browser
        writeAppModule(outer, tempDir, cancelled, "com.android.browser", m, ThemeFullXiaomi::browserColors, null, files -> {
            int bRad = "voxel".equals(variant) ? 2 : 8;
            putCardPair9p(files, "browser_card_bg.9.png", 240, 160, cardL, cardD, strokeL, strokeD, cardRad, variant, 2, 20, 16);
            putCleanBar9p(files, "browser_toolbar_bg.9.png", 160, 104, cardL, cardD, divL, divD, true);
            putCardPair9p(files, "browser_progress_bg.9.png", 240, 16, m.qsInactiveBgLight, m.qsInactiveBgDark,
                    strokeL, strokeD, bRad, variant, 1, 6, 3);
            putCardPair9p(files, "browser_progress_fill.9.png", 240, 16, m.accent, m.accentDark,
                    ThemeFullPack.withAlphaHex(m.accentPressed, "88"),
                    ThemeFullPack.withAlphaHex(m.accentPressedDark, "88"),
                    bRad, variant, 1, 6, 3);
            putSurfaceDayNightImg(files, r, "theme/browser_bar_bg.png", "theme/browser_bar_bg_dark.png",
                    "browser_url_bar_bg.png", 480, 96, m, m.qsInactiveBgDark, strokeD,
                    "voxel".equals(variant) ? 6 : 36, variant);
            putBothImg(files, r, "theme/indicator_active.png", "browser_tab_indicator_on.png", 24, 24);
            putBothImg(files, r, "theme/indicator_inactive.png", "browser_tab_indicator_off.png", 24, 24);
            putDayNightImg(files, r, "theme/dialog_close_light.png", "theme/dialog_close_dark.png",
                    "browser_tab_close.png", 64, 64);
        });
        modules++;

        // 27. com.miui.compass
        writeAppModule(outer, tempDir, cancelled, "com.miui.compass", m, ThemeFullXiaomi::compassColors, null, files -> {
            putCardPair9p(files, "compass_card_bg.9.png", 240, 160, cardL, cardD, strokeL, strokeD, cardRad, variant, 2, 20, 16);
            putBothImg(files, r, "theme/compass_dial.png", "compass_dial.png", 360, 360);
            putBothImg(files, r, "theme/compass_needle.png", "compass_needle.png", 360, 360);
        });
        modules++;

        // 28. com.miui.packageinstaller
        writeAppModule(outer, tempDir, cancelled, "com.miui.packageinstaller", m, ThemeFullXiaomi::installerColors, null, files -> {
            int iRad = "voxel".equals(variant) ? 2 : 10;
            putCardPair9p(files, "installer_card_bg.9.png", 240, 160, cardL, cardD, strokeL, strokeD, cardRad, variant, 2, 20, 16);
            byte[] btnBg = ThemeFullPack.renderCardNinePatchPair(
                    240, 96, m.accent, ThemeFullPack.withAlphaHex(m.accentPressed, "AA"),
                    "voxel".equals(variant) ? 6 : 42, variant, 2, 24, 16)[1];
            files.put(DAY_DIR + "installer_btn_primary_bg.9.png", btnBg);
            files.put(NIGHT_DIR + "installer_btn_primary_bg.9.png", btnBg);
            putCardPair9p(files, "installer_progress_bg.9.png", 240, 20, m.qsInactiveBgLight, m.qsInactiveBgDark,
                    strokeL, strokeD, iRad, variant, 1, 8, 4);
            putCardPair9p(files, "installer_progress_fill.9.png", 240, 20, m.accent, m.accentDark,
                    ThemeFullPack.withAlphaHex(m.accentPressed, "88"),
                    ThemeFullPack.withAlphaHex(m.accentPressedDark, "88"),
                    iRad, variant, 1, 8, 4);
            putBothImg(files, r, "theme/check_on.png", "installer_check_on.png", 64, 64);
            putBothImg(files, r, "theme/check_off.png", "installer_check_off.png", 64, 64);
            putBothImg(files, r, "theme/settings/security.png", "ic_installer_shield.png", 84, 84);
            putDayNightImg(files, r, "theme/dialog_close_light.png", "theme/dialog_close_dark.png",
                    "installer_dialog_close.png", 64, 64);
        });
        modules++;

        // 29. com.miui.fliphome (Xiaomi MIX Flip outer-screen launcher, official v15 & v17)
        writeAppModule(outer, tempDir, cancelled, "com.miui.fliphome", m, ThemeFullXiaomi::fliphomeColors, null, files -> {
            putCardPair9p(files, "fliphome_card_bg.9.png", 220, 140, cardL, cardD, strokeL, strokeD, cardRad, variant, 2, 20, 16);
            putBothImg(files, r, "theme/indicator_active.png", "workspace_page_indicator_selected.png", 32, 32);
            putBothImg(files, r, "theme/indicator_inactive.png", "workspace_page_indicator_normal.png", 32, 32);
            putBothImg(files, r, "theme/indicator_active.png", "workspace_seekpoint_highlight_7dp.png", 24, 24);
            putBothImg(files, r, "theme/indicator_inactive.png", "workspace_seekpoint_normal_7dp.png", 24, 24);
        });
        modules++;

        // 30. aod (optional standalone AMOLED AOD module when theme/aod_emblem.png exists)
        if (hasAodEmblem) {
            LinkedHashMap<String, byte[]> aodFiles = new LinkedHashMap<>();
            aodFiles.put("advance/manifest.xml", xiaomiAodXml(m, hasFont).getBytes(StandardCharsets.UTF_8));
            putImgIfPresent(aodFiles, r, "theme/aod_emblem.png", "advance/aod_emblem.png", 240, 240);
            if (hasFont) aodFiles.put("advance/digits.ttf", fontBytes);
            ThemeFullPack.putNestedZip(outer, "aod", tempDir, aodFiles, cancelled);
            modules++;
        }

        // 30. boots/bootanimation.zip (optional 16-frame pure-black ZIP_STORED animation)
        writeBootanimationZip(r, outer, tempDir, cancelled);

        return modules;
    }
}
