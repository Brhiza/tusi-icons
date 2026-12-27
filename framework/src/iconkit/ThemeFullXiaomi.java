package iconkit;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;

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
            "notification_time_color",
            "notification_progress_horizontal_bg_color",
            "notification_progress_horizontal_progress_color"
    )));

    private static final String[][] MIUI_SETTINGS_ICONS = new String[][]{
            {"wifi", "ic_wifi_settings.png"},
            {"bt", "ic_bluetooth_settings.png"},
            {"display", "ic_display_settings.png"},
            {"sound", "ic_sound_settings.png"},
            {"battery", "ic_battery_settings.png"},
            {"security", "ic_security_settings_settings.png"},
            {"storage", "ic_storage_settings.png"},
            {"about", "ic_about_settings.png"},
            {"accounts", "ic_account_settings.png"},
            {"accessibility", "ic_accessibility_settings.png"},
            {"aod", "ic_aod_settings.png"},
            {"finger_face", "ic_password_settings.png"},
            {"update", "ic_system_update_settings.png"},
            {"game", "ic_game_settings.png"},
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
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("miuix_color_blue_light_primary_default", acc);
        c.put("miuix_color_blue_light_primary_hover", accP);
        c.put("miuix_color_blue_light_primary_pressed", accP);
        c.put("miuix_color_blue_light_secondary_default", ThemeFullPack.withAlphaHex(acc, "1A"));
        c.put("miuix_appcompat_action_bar_title_text_color_light", textMain);
        c.put("miuix_appcompat_dialog_default_bg_color_light", cardBg);
        c.put("miuix_appcompat_bottom_menu_bg_light", cardBg);
        c.put("miuix_appcompat_edit_text_bg_color_light", editBg);
        c.put("miuix_preference_primary_text_color_light", textMain);
        c.put("miuix_preference_secondary_text_color_light", textDim);
        c.put("miuix_preference_category_text_color_light", textDim);
        c.put("miuix_appcompat_sliding_button_bar_off_normal_color_light", offBar);
        c.put("miuix_appcompat_sliding_btn_slider_on_normal_color_light", m.qsIconActive);
        c.put("miuix_appcompat_sliding_btn_slider_off_normal_color_light", m.surfaceCardLight);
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
        c.put("task_manager_no_recents_text", ThemeFullPack.withAlphaHex(textMain, "80"));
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
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("miuix_preference_primary_text_color_light", textMain);
        c.put("miuix_preference_secondary_text_color_light", textDim);
        c.put("miuix_preference_category_text_color_light", textDim);
        c.put("miuix_appcompat_action_bar_title_text_color_light", textMain);
        c.put("miuix_color_blue_light_primary_default", acc);
        c.put("miuix_color_blue_light_primary_hover", accP);
        c.put("miuix_color_blue_light_primary_pressed", accP);
        c.put("miuix_color_blue_light_secondary_default", ThemeFullPack.withAlphaHex(acc, "1A"));
        c.put("miuix_appcompat_dialog_default_bg_color_light", cardBg);
        c.put("miuix_appcompat_bottom_menu_bg_light", cardBg);
        c.put("miuix_appcompat_edit_text_bg_color_light", editBg);
        c.put("card_view_background_color", cardBg);
        c.put("card_view_checked_color", acc);
        c.put("card_view_value_color", textMain);
        c.put("miuix_appcompat_sliding_button_bar_off_normal_color_light", offBar);
        c.put("miuix_appcompat_sliding_button_bar_on_light", acc);
        c.put("miuix_appcompat_sliding_btn_slider_on_normal_color_light", m.qsIconActive);
        c.put("miuix_appcompat_sliding_btn_slider_off_normal_color_light", m.surfaceCardLight);
        c.put("miuix_appcompat_button_bg_color_normal_light", offBar);
        c.put("miuix_preference_first_last_divider_line_light", divCol);
        c.put("miuix_preference_highlight_bg_color", ThemeFullPack.withAlphaHex(acc, "18"));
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
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("contacts_accent_color", acc);
        c.put("dialer_title_text_color", textMain);
        c.put("dialer_item_number_color", textMain);
        c.put("dialer_item_letter_color", textDim);
        c.put("dialer_digits_location_text_color", textDim);
        c.put("dialer_menu_item_bg_color_fixed", offBar);
        c.put("miuix_color_blue_light_primary_default", acc);
        c.put("miuix_appcompat_action_bar_title_text_color_light", textMain);
        c.put("miuix_appcompat_bottom_menu_bg_light", cardBg);
        c.put("miuix_appcompat_dialog_default_bg_color_light", cardBg);
        c.put("miuix_appcompat_edit_text_bg_color_light", dialBg);
        c.put("miuix_appcompat_sliding_button_bar_off_normal_color_light", offBar);
        c.put("miuix_appcompat_sliding_btn_slider_on_normal_color_light", m.qsIconActive);
        c.put("miuix_preference_primary_text_color_light", textMain);
        c.put("miuix_preference_secondary_text_color_light", textDim);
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
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("miuix_appcompat_action_bar_title_text_color_light", textMain);
        c.put("miuix_preference_primary_text_color_light", textMain);
        c.put("conversation_date_color", textDim);
        c.put("miuix_preference_secondary_text_color_light", textDim);
        c.put("miuix_color_blue_light_primary_default", acc);
        c.put("miuix_appcompat_bottom_menu_bg_light", cardBg);
        c.put("miuix_appcompat_dialog_default_bg_color_light", cardBg);
        c.put("miuix_appcompat_edit_text_bg_color_light", editBg);
        c.put("border_color", divCol);
        c.put("new_card_body_bg", ThemeFullPack.withAlphaHex(cardBg, "E6"));
        c.put("miuix_appcompat_sliding_button_bar_off_normal_color_light", offBar);
        c.put("miuix_appcompat_sliding_btn_slider_on_normal_color_light", m.qsIconActive);
        c.put("mms_window_bg_color", winBg);
        c.put("message_bubble_out_text_color", m.mmsBubbleOutText);
        c.put("message_bubble_in_text_color", textMain);
        c.put("conversation_title_color", textMain);
        c.put("conversation_snippet_color", textDim);
        c.put("verification_code_bg_color", ThemeFullPack.withAlphaHex(acc, "1A"));
        c.put("verification_code_text_color", acc);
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

    private static String xiaomiLockscreenXml(ThemeArchive.FullThemeMeta m,
                                              boolean hasFont, boolean hasClockFrame, boolean hasLockBadge,
                                              boolean hasDial, boolean hasChargeIcon, boolean hasUnlockIndicator) {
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
        String mode2Body = hasDial
                ? "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" src=\"clock_dial_day.png\"/>\n"
                + "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" pivotX=\"210\" pivotY=\"210\" rotation=\"(#hour12*30)+(#minute*0.5)\" src=\"clock_hand_hour.png\"/>\n"
                + "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" pivotX=\"210\" pivotY=\"210\" rotation=\"#minute*6\" src=\"clock_hand_minute.png\"/>\n"
                + "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" pivotX=\"210\" pivotY=\"210\" rotation=\"#second*6\" src=\"clock_hand_second.png\"/>\n"
                + "    <DateTime x=\"540\" y=\"" + (dialY + 474) + "\" align=\"center\" alignV=\"center\" size=\"" + m.dateSize + "\" color=\"" + m.dateColor + "\" format=\"M月d日 EEEE\"/>\n"
                : "    <Rectangle x=\"540\" y=\"" + (clockY + 40) + "\" w=\"760\" h=\"280\" cornerRadius=\"" + cardRad + "," + cardRad + "\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + cardStroke + "\" weight=\"2\"/>\n"
                + "    <DateTime x=\"540\" y=\"" + (clockY - 6) + "\" align=\"center\" alignV=\"center\" size=\"" + Math.max(96, cSize - 16) + "\" color=\"" + m.clockColor + "\"" + fontAttr + " format=\"HH:mm\"/>\n"
                + "    <DateTime x=\"540\" y=\"" + (clockY + 92) + "\" align=\"center\" alignV=\"center\" size=\"" + m.dateSize + "\" color=\"" + m.dateColor + "\" format=\"yyyy年M月d日 EEEE\"/>\n";
        String chargeIconNode = hasChargeIcon
                ? "    <Image x=\"312\" y=\"#screen_height-354\" w=\"44\" h=\"44\" align=\"center\" alignV=\"center\" src=\"lock_charge_icon.png\"/>\n"
                : "";
        String chargeTextNode = hasChargeIcon
                ? "    <Text x=\"352\" y=\"#screen_height-354\" align=\"left\" alignV=\"center\" size=\"28\" color=\"" + m.clockColor + "\" format=\"正在充电  %d%%\" paras=\"#battery_level\"/>\n"
                : "    <Text x=\"540\" y=\"#screen_height-354\" align=\"center\" alignV=\"center\" size=\"28\" color=\"" + m.clockColor + "\" format=\"正在充电  %d%%\" paras=\"#battery_level\"/>\n";
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<Lockscreen version=\"2\" frameRate=\"30\" displayDesktop=\"false\" screenWidth=\"1080\">\n"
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
                + "    <Rectangle x=\"540\" y=\"#screen_height-460\" w=\"620\" h=\"88\" cornerRadius=\"" + pillRad + "," + pillRad + "\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + m.pillBorder + "\" weight=\"2\"/>\n"
                + "    <Text x=\"540\" y=\"#screen_height-460\" align=\"center\" alignV=\"center\" size=\"28\" color=\"" + m.clockColor + "\" format=\"电量 %d%%  ·  %s\" paras=\"#battery_level,@display_name\"/>\n"
                + "  </Group>\n"
                + "  <Group visibility=\"eq(#battery_state,1)+eq(#battery_state,3)\">\n"
                + "    <Rectangle x=\"540\" y=\"#screen_height-340\" w=\"560\" h=\"108\" cornerRadius=\"" + pillRad + "," + pillRad + "\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + m.pillBorder + "\" weight=\"2\"/>\n"
                + "    <Rectangle x=\"540\" y=\"#screen_height-392\" w=\"220\" h=\"4\" cornerRadius=\"2,2\" align=\"center\" alignV=\"center\" fillColor=\"" + m.accent + "\"/>\n"
                + chargeIconNode
                + chargeTextNode
                + "    <Rectangle x=\"300\" y=\"#screen_height-312\" w=\"480\" h=\"10\" cornerRadius=\"5,5\" fillColor=\"" + trackCol + "\"/>\n"
                + "    <Rectangle x=\"300\" y=\"#screen_height-312\" w=\"min(max(#battery_level,0),100)*4.8\" h=\"10\" cornerRadius=\"5,5\" fillColor=\"" + m.accent + "\"/>\n"
                + "  </Group>\n"
                + unlockIndNode
                + "  <Text x=\"540\" y=\"#screen_height-220\" align=\"center\" alignV=\"center\" size=\"28\" color=\"" + m.hintColor + "\" text=\"" + ThemeFullPack.xmlEsc(m.unlockHint) + "\"/>\n"
                + "  <Unlocker name=\"unlocker\" bounceInitSpeed=\"2000\">\n"
                + "    <StartPoint x=\"140\" y=\"#screen_height-380\" w=\"800\" h=\"340\"/>\n"
                + "    <EndPoint x=\"140\" y=\"#screen_height-820\" w=\"800\" h=\"240\"/>\n"
                + "  </Unlocker>\n"
                + "</Lockscreen>\n";
    }

    private static String xiaomiClock2x4Xml(ThemeArchive.FullThemeMeta m, boolean hasFont,
                                            boolean hasClockFrame, boolean hasWidgetDial) {
        int cSize = Math.max(88, m.clockSize - 20);
        int midY = 160;
        int numGap = Math.max(24, cSize / 4);
        String fontAttr = hasFont ? " fontPath=\"digits.ttf\"" : "";
        String colon = ThemeFullPack.mamlColonNodes(540, midY, cSize, m.clockColor, m.styleVariant);
        String frameNode = hasClockFrame
                ? "    <Image x=\"540\" y=\"180\" w=\"640\" h=\"260\" align=\"center\" alignV=\"center\" src=\"lock_clock_frame.png\"/>\n"
                : "";
        String mode1Body = hasWidgetDial
                ? "    <Image x=\"260\" y=\"60\" w=\"240\" h=\"240\" src=\"clock_dial_day.png\"/>\n"
                + "    <Image x=\"260\" y=\"60\" w=\"240\" h=\"240\" pivotX=\"120\" pivotY=\"120\" rotation=\"(#hour12*30)+(#minute*0.5)\" src=\"clock_hand_hour.png\"/>\n"
                + "    <Image x=\"260\" y=\"60\" w=\"240\" h=\"240\" pivotX=\"120\" pivotY=\"120\" rotation=\"#minute*6\" src=\"clock_hand_minute.png\"/>\n"
                + "    <DateTime x=\"540\" y=\"138\" align=\"left\" alignV=\"center\" size=\"76\" color=\"" + m.clockColor + "\"" + fontAttr + " format=\"M月d日\"/>\n"
                + "    <Rectangle x=\"640\" y=\"184\" w=\"160\" h=\"4\" cornerRadius=\"2,2\" align=\"center\" alignV=\"center\" fillColor=\"" + m.accent + "\"/>\n"
                + "    <DateTime x=\"540\" y=\"216\" align=\"left\" alignV=\"center\" size=\"" + Math.max(28, m.dateSize) + "\" color=\"" + m.accent + "\" format=\"EEEE\"/>\n"
                : "    <DateTime x=\"540\" y=\"132\" align=\"center\" alignV=\"center\" size=\"" + Math.max(84, cSize - 16) + "\" color=\"" + m.clockColor + "\"" + fontAttr + " format=\"HH:mm\"/>\n"
                + "    <Rectangle x=\"540\" y=\"192\" w=\"140\" h=\"4\" cornerRadius=\"2,2\" align=\"center\" alignV=\"center\" fillColor=\"" + m.accent + "\"/>\n"
                + "    <DateTime x=\"540\" y=\"226\" align=\"center\" alignV=\"center\" size=\"" + Math.max(28, m.dateSize) + "\" color=\"" + m.accent + "\" format=\"M月d日 EEEE\"/>\n";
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

    private static String xiaomiClock2x2Xml(ThemeArchive.FullThemeMeta m, boolean hasFont, boolean hasDial) {
        int cardRad = "voxel".equals(m.styleVariant) ? 6 : 36;
        String cardStroke = ThemeFullPack.withAlphaHex(m.pillBorder, "66");
        String fontAttr = hasFont ? " fontPath=\"digits.ttf\"" : "";
        String updater = hasDial ? "DateTime.Second" : "DateTime.Minute";
        String cardNode = "    <Rectangle x=\"540\" y=\"260\" w=\"440\" h=\"440\" cornerRadius=\"" + cardRad + "," + cardRad + "\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + cardStroke + "\" weight=\"2\"/>\n";
        String mode1Body = hasDial
                ? "    <Image x=\"340\" y=\"50\" w=\"400\" h=\"400\" src=\"clock_dial_day.png\"/>\n"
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
                + "    <Rectangle x=\"540\" y=\"246\" w=\"120\" h=\"5\" cornerRadius=\"3,3\" align=\"center\" alignV=\"center\" fillColor=\"" + m.accent + "\"/>\n"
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
        putCardPair9p(pluginFiles, "toggle_slider_background.9.png", 656, 172,
                m.qsInactiveBgLight, m.qsInactiveBgDark, strokeL, strokeD, sliderRad, variant, 2, 24, 16);
        putCardPair9p(pluginFiles, "miui_volume_dialog_background.9.png", 320, 148,
                ThemeFullPack.withAlphaHex(cardL, "EE"), ThemeFullPack.withAlphaHex(cardD, "EE"),
                strokeL, strokeD, "voxel".equals(variant) ? 6 : 36, variant, 2, 24, 18);
        putBothImg(pluginFiles, r, "theme/qs_tile_on.png", "qs_background_enabled.png", 178, 178);
        putDayNightImg(pluginFiles, r, "theme/qs_tile_off.png", "theme/qs_tile_off_dark.png", "qs_background_disabled.png", 178, 178);
        for (String[] pair : MIUI_PLUGIN_VOL_ICONS) {
            putDayNightImg(pluginFiles, r,
                    "theme/vol/vol_" + pair[0] + "_light.png",
                    "theme/vol/vol_" + pair[0] + "_dark.png", pair[1], 68, 68);
        }
        putBothImg(pluginFiles, r, "theme/indicator_active.png", "qs_page_indicator_dot.png", 16, 16);
        putBothImg(pluginFiles, r, "theme/indicator_inactive.png", "qs_page_indicator_dot_normal.png", 16, 16);
        putBothImg(pluginFiles, r, "theme/seek_thumb.png", "toggle_slider_thumb.png", 48, 48);
        putBothImg(pluginFiles, r, "theme/qs_music_tile_bg.png", "qs_music_tile_bg.png", 270, 270);
        ThemeFullPack.putNestedZip(outer, "miui.systemui.plugin", tempDir, pluginFiles, cancelled);
        modules++;

        // 2. com.android.systemui
        int huRad = "voxel".equals(variant) ? 6 : 36;
        LinkedHashMap<String, byte[]> sysuiFiles = new LinkedHashMap<>();
        sysuiFiles.put("theme_values.xml", miuiValuesXml(false, sysuiColors(m, false), null, pluginBools));
        sysuiFiles.put("nightmode/theme_values.xml", miuiValuesXml(true, sysuiColors(m, true), null, pluginBools));
        putCardPair9p(sysuiFiles, "notification_heads_up_transparent_bg.9.png", 302, 142,
                ThemeFullPack.withAlphaHex(cardL, "F5"), ThemeFullPack.withAlphaHex(cardD, "F5"),
                strokeL, strokeD, huRad, variant, 2, 24, 18);
        putCardPair9p(sysuiFiles, "notification_bg_normal.9.png", 302, 142,
                ThemeFullPack.withAlphaHex(cardL, "EE"), ThemeFullPack.withAlphaHex(cardD, "EE"),
                strokeL, strokeD, huRad, variant, 2, 24, 18);
        putCardPair9p(sysuiFiles, "notification_bg_pressed.9.png", 302, 142,
                ThemeFullPack.blendHex(cardL, m.accent, 0.12), ThemeFullPack.blendHex(cardD, m.accent, 0.18),
                ThemeFullPack.withAlphaHex(m.accent, "44"), ThemeFullPack.withAlphaHex(m.accent, "55"),
                huRad, variant, 2, 24, 18);
        for (int lvl = 0; lvl < 5; lvl++) {
            putBothImg(sysuiFiles, r, "theme/status_signal_" + lvl + ".png", "stat_sys_signal_" + lvl + ".png", 64, 64);
            putBothImg(sysuiFiles, r, "theme/status_wifi_" + lvl + ".png", "stat_sys_wifi_signal_" + lvl + ".png", 64, 64);
        }
        putBothImg(sysuiFiles, r, "theme/status_battery_frame.png", "stat_sys_battery_bg.png", 64, 64);
        putBothImg(sysuiFiles, r, "theme/status_alarm.png", "stat_sys_alarm.png", 64, 64);
        putBothImg(sysuiFiles, r, "theme/status_silent.png", "stat_sys_ringer_silent.png", 64, 64);
        putBothImg(sysuiFiles, r, "theme/status_vibrate.png", "stat_sys_ringer_vibrate.png", 64, 64);
        for (String[] pair : MIUI_SYSUI_VOL_ICONS) {
            putDayNightImg(sysuiFiles, r,
                    "theme/vol/vol_" + pair[0] + "_light.png",
                    "theme/vol/vol_" + pair[0] + "_dark.png", pair[1], 68, 68);
        }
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
        putDayNightImg(homeFiles, r, "theme/folder_bg.png", "theme/folder_bg_dark.png", "folder_background.png", 256, 256);
        putBothImg(homeFiles, r, "theme/folder_icon_cover.png", "folder_icon_cover.png", 256, 256);
        putBothImg(homeFiles, r, "theme/dock_bar_bg.png", "hotseat_bg.png", 540, 120);
        putBothImg(homeFiles, r, "theme/indicator_active.png", "workspace_page_indicator_selected.png", 32, 32);
        putBothImg(homeFiles, r, "theme/indicator_inactive.png", "workspace_page_indicator_normal.png", 32, 32);
        putDayNightImg(homeFiles, r, "theme/launcher_icon_bg_frost.png", "theme/launcher_icon_folder_dark.png",
                "icon_background_frost.png", 168, 168);
        ThemeFullPack.putNestedZip(outer, "com.miui.home", tempDir, homeFiles, cancelled);
        modules++;

        // 4. com.android.settings
        LinkedHashMap<String, String> settingsDimens = new LinkedHashMap<>();
        settingsDimens.put("miuix_preference_high_light_radius", "18dp");
        LinkedHashMap<String, byte[]> settingsFiles = new LinkedHashMap<>();
        settingsFiles.put("theme_values.xml", miuiValuesXml(false, settingsColors(m, false), settingsDimens, null));
        settingsFiles.put("nightmode/theme_values.xml", miuiValuesXml(true, settingsColors(m, true), settingsDimens, null));
        settingsFiles.put(DAY_DIR + "miuix_appcompat_settings_window_bg_light.9.png",
                ThemeFullPack.renderSolidNinePatchPair(12, 22, m.settingsBgLight, null, null)[1]);
        settingsFiles.put(NIGHT_DIR + "miuix_appcompat_settings_window_bg_light.9.png",
                ThemeFullPack.renderSolidNinePatchPair(12, 22, m.settingsBgDark, null, null)[1]);
        putCardPair9p(settingsFiles, "miuix_appcompat_dialog_bg.9.png", 240, 140,
                m.settingsCardLight, m.settingsCardDark, strokeL, strokeD, cardRad, variant, 2, 20, 16);
        for (String[] pair : MIUI_SETTINGS_ICONS) {
            putBothImg(settingsFiles, r, "theme/settings/" + pair[0] + ".png", pair[1], 84, 84);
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

        // 5. com.android.contacts (keep default_theme=true because no dial_num_*.png image digits are bundled)
        LinkedHashMap<String, Boolean> contactsBoolsL = new LinkedHashMap<>();
        contactsBoolsL.put("default_theme", true);
        contactsBoolsL.put("status_bar_color_enable", false);
        contactsBoolsL.put("status_bar_color_white", false);
        LinkedHashMap<String, Boolean> contactsBoolsD = new LinkedHashMap<>();
        contactsBoolsD.put("default_theme", true);
        contactsBoolsD.put("status_bar_color_enable", false);
        contactsBoolsD.put("status_bar_color_white", true);
        int callRad = "voxel".equals(variant) ? 4 : 48;
        byte[] simN = ThemeFullPack.renderCardNinePatchPair(
                177, 138, m.dialerCallBtn, ThemeFullPack.withAlphaHex(m.dialerCallBtn, "CC"),
                callRad, variant, 2, 20, 16)[1];
        byte[] simP = ThemeFullPack.renderCardNinePatchPair(
                177, 138, ThemeFullPack.blendHex(m.dialerCallBtn, "#FF000000", 0.16),
                ThemeFullPack.withAlphaHex(m.dialerCallBtn, "DD"), callRad, variant, 2, 20, 16)[1];
        int pressRad = "voxel".equals(variant) ? 4 : 20;
        LinkedHashMap<String, byte[]> contactsFiles = new LinkedHashMap<>();
        contactsFiles.put("theme_values.xml", miuiValuesXml(false, contactsColors(m, false), null, contactsBoolsL));
        contactsFiles.put("nightmode/theme_values.xml", miuiValuesXml(true, contactsColors(m, true), null, contactsBoolsD));
        contactsFiles.put(DAY_DIR + "btn_call_sim1_normal.9.png", simN);
        contactsFiles.put(DAY_DIR + "btn_call_sim1_press.9.png", simP);
        contactsFiles.put(NIGHT_DIR + "btn_call_sim1_normal.9.png", simN);
        contactsFiles.put(NIGHT_DIR + "btn_call_sim1_press.9.png", simP);
        putCardPair9p(contactsFiles, "dialer_button_pressed.9.png", 120, 96,
                ThemeFullPack.withAlphaHex(m.accent, "28"), ThemeFullPack.withAlphaHex(m.accent, "38"),
                ThemeFullPack.withAlphaHex(m.accent, "44"), ThemeFullPack.withAlphaHex(m.accent, "55"),
                pressRad, variant, 1, 14, 12);
        putBothImg(contactsFiles, r, "theme/dial_call.png", "dialer_btn_call_normal.png", 80, 80);
        putBothImg(contactsFiles, r, "theme/dial_call.png", "dialer_btn_call_pressed.png", 80, 80);
        putBothImg(contactsFiles, r, "theme/dial_del.png", "dialer_digits_clear_btn_normal.png", 80, 80);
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
        mmsFiles.put("theme_values.xml", miuiValuesXml(false, mmsColors(m, false), null, null));
        mmsFiles.put("nightmode/theme_values.xml", miuiValuesXml(true, mmsColors(m, true), null, null));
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

        // 8. framework-res
        LinkedHashMap<String, String> fwL = new LinkedHashMap<>();
        fwL.put("system_neutral1_900", m.textPrimaryLight);
        fwL.put("system_neutral2_700", m.textSecondaryLight);
        fwL.put("system_neutral2_500", m.textSecondaryLight);
        LinkedHashMap<String, String> fwD = new LinkedHashMap<>();
        fwD.put("system_neutral1_900", m.textPrimaryDark);
        fwD.put("system_neutral2_700", m.textSecondaryDark);
        fwD.put("system_neutral2_500", m.textSecondaryDark);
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
                xiaomiLockscreenXml(m, hasFont, hasFrame, hasBadge, hasDial, hasChargeIcon, hasUnlockInd)
                        .getBytes(StandardCharsets.UTF_8));
        lockFiles.put("advance/lock_bg.jpg", lockBg);
        putImgIfPresent(lockFiles, r, "theme/lock_clock_frame.png", "advance/lock_clock_frame.png", 640, 260);
        putImgIfPresent(lockFiles, r, "theme/lock_badge.png", "advance/lock_badge.png", 160, 160);
        putImgIfPresent(lockFiles, r, "theme/lock_unlock_indicator_white.png", "advance/lock_unlock_indicator_white.png", 160, 48);
        putImgIfPresent(lockFiles, r, "theme/clock_dial_day.png", "advance/clock_dial_day.png", 420, 420);
        putImgIfPresent(lockFiles, r, "theme/clock_hand_hour.png", "advance/clock_hand_hour.png", 420, 420);
        putImgIfPresent(lockFiles, r, "theme/clock_hand_minute.png", "advance/clock_hand_minute.png", 420, 420);
        putImgIfPresent(lockFiles, r, "theme/clock_hand_second.png", "advance/clock_hand_second.png", 420, 420);
        putImgIfPresent(lockFiles, r, "theme/lock_charge_icon.png", "advance/lock_charge_icon.png", 64, 64);
        if (hasFont) lockFiles.put("advance/digits.ttf", fontBytes);
        ThemeFullPack.putNestedZip(outer, "lockscreen", tempDir, lockFiles, cancelled);
        modules++;

        // 11. clock_2x4
        LinkedHashMap<String, byte[]> clockFiles = new LinkedHashMap<>();
        clockFiles.put("advance/manifest.xml",
                xiaomiClock2x4Xml(m, hasFont, hasFrame, hasWidgetDial).getBytes(StandardCharsets.UTF_8));
        putImgIfPresent(clockFiles, r, "theme/lock_clock_frame.png", "advance/lock_clock_frame.png", 640, 260);
        putImgIfPresent(clockFiles, r, "theme/clock_dial_day.png", "advance/clock_dial_day.png", 240, 240);
        putImgIfPresent(clockFiles, r, "theme/clock_hand_hour.png", "advance/clock_hand_hour.png", 240, 240);
        putImgIfPresent(clockFiles, r, "theme/clock_hand_minute.png", "advance/clock_hand_minute.png", 240, 240);
        if (hasFont) clockFiles.put("advance/digits.ttf", fontBytes);
        ThemeFullPack.putNestedZip(outer, "clock_2x4", tempDir, clockFiles, cancelled);
        modules++;

        // 12. clock_2x2
        LinkedHashMap<String, byte[]> clock2Files = new LinkedHashMap<>();
        clock2Files.put("advance/manifest.xml",
                xiaomiClock2x2Xml(m, hasFont, hasDial).getBytes(StandardCharsets.UTF_8));
        putImgIfPresent(clock2Files, r, "theme/clock_dial_day.png", "advance/clock_dial_day.png", 400, 400);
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
        });
        modules++;

        // 16. com.android.calendar
        writeAppModule(outer, tempDir, cancelled, "com.android.calendar", m, ThemeFullXiaomi::calendarColors, null, files -> {
            putCardPair9p(files, "calendar_card_bg.9.png", 220, 140, cardL, cardD, strokeL, strokeD, cardRad, variant, 2, 20, 16);
            putBothImg(files, r, "theme/indicator_active.png", "calendar_today_badge.png", 48, 48);
            putBothImg(files, r, "theme/indicator_inactive.png", "calendar_event_dot.png", 32, 32);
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

        return modules;
    }
}
