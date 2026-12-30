package iconkit;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Official OPPO / OnePlus / Realme ColorOS 14-17 (.theme) full-shell writer matching theme_full_coloros.py. */
final class ThemeFullColorOs {
    private static final String COLOROS_ERROR_HEX = "#FFE32E27";
    private static final String COLOROS_MASK_HEX = "#66000000";

    private static final String[][] SETTINGS_ICON_MAP = new String[][]{
            {"theme/settings/wifi.png", "res/drawable-xxhdpi/ic_settings_wireless.png"},
            {"theme/settings/bt.png", "res/drawable-xxhdpi/ic_settings_bluetooth.png"},
            {"theme/settings/display.png", "res/drawable-xxhdpi/ic_settings_display.png"},
            {"theme/settings/sound.png", "res/drawable-xxhdpi/ic_settings_sound.png"},
            {"theme/settings/battery.png", "res/drawable-xxhdpi/ic_settings_battery.png"},
            {"theme/settings/security.png", "res/drawable-xxhdpi/ic_settings_security.png"},
            {"theme/settings/storage.png", "res/drawable-xxhdpi/ic_settings_storage.png"},
            {"theme/settings/about.png", "res/drawable-xxhdpi/ic_settings_about.png"},
            {"theme/settings/accessibility.png", "res/drawable-xxhdpi/ic_settings_accessibility.png"},
            {"theme/settings/accounts.png", "res/drawable-xxhdpi/ic_settings_accounts.png"},
            {"theme/settings/aod.png", "res/drawable-xxhdpi/ic_settings_aod.png"},
            {"theme/settings/finger_face.png", "res/drawable-xxhdpi/ic_settings_biometrics.png"},
            {"theme/settings/update.png", "res/drawable-xxhdpi/ic_settings_update.png"},
    };

    private static final String[] FM_ICON_NAMES = new String[]{
            "backup", "doc", "download", "folder", "local", "pdf",
            "qq", "recorder", "screenshot", "txt", "wechat", "xls",
    };

    private static final String[] DIAL_NUM_KEYS = new String[]{
            "0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "star", "pound",
    };

    private static final String[][] DIAL_OFFICIAL_KEY_NAMES = new String[][]{
            {"0", "zero"},
            {"1", "one"},
            {"2", "two"},
            {"3", "three"},
            {"4", "four"},
            {"5", "five"},
            {"6", "six"},
            {"7", "seven"},
            {"8", "eight"},
            {"9", "nine"},
            {"star", "star"},
            {"pound", "pound"},
    };

    private ThemeFullColorOs() {}

    private static boolean isDarkSurface(String argbHex) {
        String h = argbHex.startsWith("#") ? argbHex.substring(1) : argbHex;
        int off = h.length() == 8 ? 2 : 0;
        int r = Integer.parseInt(h.substring(off, off + 2), 16);
        int g = Integer.parseInt(h.substring(off + 2, off + 4), 16);
        int b = Integer.parseInt(h.substring(off + 4, off + 6), 16);
        return (299 * r + 587 * g + 114 * b) < 128000;
    }

    private static byte[] resourcesXml(
            LinkedHashMap<String, Boolean> bools,
            LinkedHashMap<String, Integer> integers,
            LinkedHashMap<String, String> colors
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n");
        if (bools != null) {
            for (Map.Entry<String, Boolean> e : bools.entrySet()) {
                sb.append("  <bool name=\"").append(ThemeFullPack.xmlEsc(e.getKey())).append("\">")
                        .append(Boolean.TRUE.equals(e.getValue()) ? "true" : "false").append("</bool>\n");
            }
        }
        if (integers != null) {
            for (Map.Entry<String, Integer> e : integers.entrySet()) {
                sb.append("  <integer name=\"").append(ThemeFullPack.xmlEsc(e.getKey())).append("\">")
                        .append(e.getValue().intValue()).append("</integer>\n");
            }
        }
        if (colors != null) {
            for (Map.Entry<String, String> e : colors.entrySet()) {
                sb.append("  <color name=\"").append(ThemeFullPack.xmlEsc(e.getKey())).append("\">")
                        .append(ThemeFullPack.xmlEsc(e.getValue())).append("</color>\n");
            }
        }
        sb.append("</resources>\n");
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void putImgIfPresent(
            LinkedHashMap<String, byte[]> dst, ThemeArchive.Renderer r,
            String srcRel, String dstPath, int w, int h
    ) throws IOException {
        if (ThemeFullPack.hasAsset(r, srcRel)) {
            dst.put(dstPath, ThemeFullPack.renderAsset(r, srcRel, w, h, true));
        }
    }

    private static LinkedHashMap<String, Boolean> immersiveBools(Boolean darkSurface) {
        // ColorOS official packages check both spellings.
        LinkedHashMap<String, Boolean> out = new LinkedHashMap<>();
        out.put("is_immersive_theme", Boolean.TRUE);
        out.put("is_immsersive_theme", Boolean.TRUE);
        if (darkSurface != null) {
            out.put("is_status_white", darkSurface);
            out.put("is_navigation_night", darkSurface);
        }
        return out;
    }

    private static LinkedHashMap<String, Integer> systemUiBatteryIntegers(int editorVer) {
        // Verified in HeyTapThemeEditor 6.3.5 (mergeData): mode=1 enables custom theme battery PNGs,
        // while mode=0 preserves crisp native ColorOS battery rendering when no custom battery PNGs are bundled.
        // oplus_stat_horizontal_battery_out_bg_mode & oplus_battery_theme_version are removed when absent.
        LinkedHashMap<String, Integer> out = new LinkedHashMap<>();
        out.put("stat_battery_theme_mode", 0);
        if (editorVer >= 15000) {
            out.put("oplus_stat_horizontal_battery_frame_mode", 0);
            out.put("oplus_stat_horizontal_battery_theme_mode", 0);
            out.put("oplus_stat_horizontal_battery_out_progress_mode", 0);
            out.put("oplus_stat_horizontal_battery_out_charge_bg_mode", 0);
        }
        return out;
    }

    private static void putSearchColors(LinkedHashMap<String, String> c, ThemeArchive.FullThemeMeta m) {
        c.put("coui_search_view_bg_color", ThemeFullPack.withAlphaHex(m.textPrimaryLight, "0F"));
        c.put("coui_search_view_hint_color", ThemeFullPack.withAlphaHex(m.textSecondaryLight, "80"));
        c.put("coui_search_view_input_text_color", m.textPrimaryLight);
    }

    private static void putPopupColors(LinkedHashMap<String, String> c, String card, String txt) {
        c.put("coui_popup_list_background_color", card);
        c.put("coui_popup_list_group_divider_color", ThemeFullPack.withAlphaHex(txt, "14"));
    }

    private static void putDialogColors(LinkedHashMap<String, String> c, String card, String txt, String txt2) {
        c.put("coui_alert_dialog_background_tint", card);
        c.put("coui_alert_dialog_title_text_color", txt);
        c.put("coui_alert_dialog_content_text_color", txt2);
    }

    private static void putSegmentColors(LinkedHashMap<String, String> c, String card, String txt) {
        c.put("coui_color_segment_button_background", ThemeFullPack.withAlphaHex(txt, "0F"));
        c.put("coui_color_segment_button_indicator", card);
    }

    private static LinkedHashMap<String, String> couiAppColors(
            ThemeArchive.FullThemeMeta m, String bg, String card, String primary, String onPrimary
    ) {
        String useBg = bg != null ? bg : m.surfaceLight;
        String useCard = card != null ? card : m.surfaceCardLight;
        String defaultPrimary = isDarkSurface(useBg) ? m.accentDark : m.accent;
        String usePrimary = primary != null ? primary : defaultPrimary;
        String useOnPrimary = onPrimary != null ? onPrimary : m.mmsBubbleOutText;
        String txt = m.textPrimaryLight;
        String txt2 = m.textSecondaryLight;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("coui_color_background", useBg);
        c.put("coui_color_background_elevated", useCard);
        c.put("coui_color_background_top", useBg);
        c.put("coui_color_background_with_card", useBg);
        c.put("coui_color_surface", useCard);
        c.put("coui_color_surface_top", useCard);
        c.put("coui_color_surface_with_card", useBg);
        c.put("coui_color_card", useCard);
        c.put("coui_color_card_background", useCard);
        c.put("coui_color_card_pressed", ThemeFullPack.blendHex(useCard, txt, 0.08));
        c.put("coui_color_bar", useCard);
        c.put("coui_color_bottom_bar", useCard);
        c.put("coui_color_controls", m.qsInactiveBgLight);
        c.put("coui_color_divider", ThemeFullPack.withAlphaHex(txt, "1F"));
        c.put("coui_color_primary", usePrimary);
        c.put("coui_color_primary_blue", usePrimary);
        c.put("coui_color_secondary_blue", m.accentSecondary);
        c.put("coui_color_on_primary", useOnPrimary);
        c.put("coui_color_label_on_color", m.qsIconActive);
        c.put("coui_color_label_primary", txt);
        c.put("coui_color_label_primary_variant", txt);
        c.put("coui_color_label_secondary", txt2);
        c.put("coui_color_label_secondary_variant", ThemeFullPack.withAlphaHex(txt2, "99"));
        c.put("coui_color_label_tertiary", ThemeFullPack.withAlphaHex(txt2, "A6"));
        c.put("coui_color_label_quaternary", ThemeFullPack.withAlphaHex(txt, "4D"));
        c.put("coui_color_label_theme_blue", usePrimary);
        c.put("coui_color_link", usePrimary);
        c.put("coui_color_primary_text", txt);
        c.put("coui_color_primary_text_blue", usePrimary);
        c.put("coui_color_primary_neutral", txt);
        c.put("coui_color_secondary_neutral", txt2);
        c.put("coui_color_hint_neutral", ThemeFullPack.withAlphaHex(txt2, "80"));
        c.put("coui_color_disabled_neutral", ThemeFullPack.withAlphaHex(txt, "4D"));
        c.put("coui_color_quarternary_neutral", ThemeFullPack.withAlphaHex(txt, "14"));
        c.put("coui_color_press_background", ThemeFullPack.withAlphaHex(txt, "0F"));
        c.put("coui_color_container_blue", ThemeFullPack.blendHex(useCard, usePrimary, 0.14));
        c.put("coui_color_container_theme_blue", ThemeFullPack.withAlphaHex(usePrimary, "24"));
        c.put("coui_color_container_theme_halftone_blue", ThemeFullPack.withAlphaHex(usePrimary, "14"));
        c.put("coui_color_error", COLOROS_ERROR_HEX);
        c.put("coui_color_success", m.dialerCallBtn);
        return c;
    }

    private static LinkedHashMap<String, String> allSemanticColors(ThemeArchive.FullThemeMeta m) {
        String bg = m.surfaceLight;
        String card = m.surfaceCardLight;
        String txt = m.textPrimaryLight;
        String txt2 = m.textSecondaryLight;
        String accent = isDarkSurface(bg) ? m.accentDark : m.accent;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        // 49 original coui_color_* semantic keys (OS14/15 legacy + OS15/16 paired)
        c.put("coui_color_background", bg);
        c.put("coui_color_background_elevated", card);
        c.put("coui_color_background_top", bg);
        c.put("coui_color_bar", card);
        c.put("coui_color_bottom_bar", card);
        c.put("coui_color_card", card);
        c.put("coui_color_card_background", card);
        c.put("coui_color_card_pressed", ThemeFullPack.blendHex(card, txt, 0.08));
        c.put("coui_color_container4", ThemeFullPack.withAlphaHex(txt, "0A"));
        c.put("coui_color_container8", ThemeFullPack.withAlphaHex(txt, "14"));
        c.put("coui_color_container12", ThemeFullPack.withAlphaHex(txt, "1F"));
        c.put("coui_color_container16", ThemeFullPack.withAlphaHex(txt, "29"));
        c.put("coui_color_container_solid", card);
        c.put("coui_color_container_theme_blue", ThemeFullPack.withAlphaHex(accent, "24"));
        c.put("coui_color_container_theme_halftone_blue", ThemeFullPack.withAlphaHex(accent, "14"));
        c.put("coui_color_controls", m.qsInactiveBgLight);
        c.put("coui_color_disable_blue", ThemeFullPack.withAlphaHex(accent, "4D"));
        c.put("coui_color_disabled_neutral", ThemeFullPack.withAlphaHex(txt, "4D"));
        c.put("coui_color_divider", ThemeFullPack.withAlphaHex(txt, "1F"));
        c.put("coui_color_error", COLOROS_ERROR_HEX);
        c.put("coui_color_focus_blue", accent);
        c.put("coui_color_focus_outline_blue", ThemeFullPack.withAlphaHex(accent, "66"));
        c.put("coui_color_hint_neutral", ThemeFullPack.withAlphaHex(txt2, "80"));
        c.put("coui_color_hover", ThemeFullPack.withAlphaHex(txt, "0D"));
        c.put("coui_color_label_on_color", m.qsIconActive);
        c.put("coui_color_label_primary", txt);
        c.put("coui_color_label_primary_variant", txt);
        c.put("coui_color_label_quaternary", ThemeFullPack.withAlphaHex(txt, "4D"));
        c.put("coui_color_label_secondary", txt2);
        c.put("coui_color_label_secondary_variant", ThemeFullPack.withAlphaHex(txt2, "99"));
        c.put("coui_color_label_tertiary", ThemeFullPack.withAlphaHex(txt2, "A6"));
        c.put("coui_color_label_theme_blue", accent);
        c.put("coui_color_link", accent);
        c.put("coui_color_mask", COLOROS_MASK_HEX);
        c.put("coui_color_on_primary", m.mmsBubbleOutText);
        c.put("coui_color_press", ThemeFullPack.withAlphaHex(txt, "14"));
        c.put("coui_color_press_background", ThemeFullPack.withAlphaHex(txt, "0F"));
        c.put("coui_color_primary", accent);
        c.put("coui_color_primary_blue", accent);
        c.put("coui_color_primary_neutral", txt);
        c.put("coui_color_primary_text", txt);
        c.put("coui_color_second_neutral", txt2);
        c.put("coui_color_secondary_blue", m.accentSecondary);
        c.put("coui_color_secondary_neutral", txt2);
        c.put("coui_color_success", m.dialerCallBtn);
        c.put("coui_color_surface", card);
        c.put("coui_color_surface_top", card);
        c.put("coui_color_surface_with_card", bg);
        c.put("coui_color_tips", accent);
        // 24 additional verified COUI tokens (OppoGallery2 / OS15-16 spec)
        c.put("coui_color_background_with_card", bg);
        c.put("coui_color_control_highlight", ThemeFullPack.withAlphaHex(txt, "24"));
        c.put("coui_color_fill_solid", ThemeFullPack.blendHex(bg, txt, 0.06));
        c.put("coui_color_fill_thin", ThemeFullPack.withAlphaHex(txt, "0A"));
        c.put("coui_color_quarternary_neutral", ThemeFullPack.withAlphaHex(txt, "14"));
        c.put("coui_color_ripple_press_background", ThemeFullPack.withAlphaHex(txt, "1F"));
        c.put("coui_color_primary_text_blue", accent);
        c.put("coui_color_primary_on_popup_blue", accent);
        c.put("coui_color_container_blue", ThemeFullPack.blendHex(card, accent, 0.14));
        c.put("coui_color_error_disabled", ThemeFullPack.withAlphaHex(COLOROS_ERROR_HEX, "4D"));
        c.put("coui_color_error_text_bg", ThemeFullPack.withAlphaHex(COLOROS_ERROR_HEX, "1F"));
        putSegmentColors(c, card, txt);
        putDialogColors(c, card, txt, txt2);
        putPopupColors(c, card, txt);
        putSearchColors(c, m);
        c.put("coui_navigation_default_bg", card);
        c.put("coui_navigation_divider_color", ThemeFullPack.withAlphaHex(txt, "1A"));
        c.put("coui_panel_layout_tint", card);
        c.put("coui_status_bar_color", bg);
        // 6 verified oplus_* color keys (paired with 6 horizontal battery integer keys)
        c.put("oplus_toolbar_bg", card);
        c.put("oplus_launcher_mainmenu_default_text_color", txt);
        c.put("oplus_volume_bar_progress_background", accent);
        c.put("oplus_volume_coui_background", card);
        c.put("oplus_volume_plane_text_color", txt);
        c.put("oplus_volume_seekbar_background", m.qsInactiveBgLight);
        return c;
    }

    private static byte[] colorOsLockscreenXml(
            ThemeArchive.FullThemeMeta m,
            int refH,
            boolean hasFrame,
            boolean hasBadge,
            boolean hasDial,
            boolean hasCharge,
            boolean hasUnlockInd,
            boolean hasFpIcon,
            boolean hasFpRing
    ) {
        int clockY = (int) Math.floor(refH * (double) m.clockYRatio + 0.5);
        int midY = clockY - 24;
        int dateY = clockY + 84;
        int cSize = m.clockSize;
        int numGap = Math.max(24, cSize / 4);
        String variant = m.styleVariant;
        int dialY = Math.max(120, clockY - 120);
        int dotY = clockY + 392;
        int drawerY = clockY + 464;
        int pillRad = Math.max(0, Math.min(m.pillRadius, 44));
        int cardRad = "voxel".equals(variant) ? 6 : 36;
        String cardStroke = ThemeFullPack.withAlphaHex(m.pillBorder, "66");
        String trackCol = ThemeFullPack.withAlphaHex(m.hintColor, "40");
        String colon = ThemeFullPack.mamlColonNodes(540, midY, cSize, m.clockColor, variant);
        String frameNode = hasFrame
                ? "    <Image x=\"540\" y=\"" + clockY + "\" w=\"640\" h=\"260\" align=\"center\" alignV=\"center\" src=\"lock_clock_frame.png\" visibility=\"1\"/>\n"
                : "";
        String mode2Block = hasDial
                ? "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" src=\"clock_dial_day.png\"/>\n"
                  + "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" pivotX=\"210\" pivotY=\"210\" rotation=\"(#hour12*30)+(#minute*0.5)\" src=\"clock_hand_hour.png\"/>\n"
                  + "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" pivotX=\"210\" pivotY=\"210\" rotation=\"#minute*6\" src=\"clock_hand_minute.png\"/>\n"
                  + "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" pivotX=\"210\" pivotY=\"210\" rotation=\"#second*6\" src=\"clock_hand_second.png\"/>\n"
                  + "    <DateTime x=\"540\" y=\"" + (dialY + 450) + "\" align=\"center\" alignV=\"center\" size=\"" + m.dateSize + "\" color=\"" + m.dateColor + "\" format=\"M月d日 EEEE\"/>\n"
                : "    <Rectangle x=\"540\" y=\"" + (clockY + 40) + "\" w=\"760\" h=\"280\" cornerRadius=\"" + cardRad + "," + cardRad + "\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + cardStroke + "\" weight=\"2\"/>\n"
                  + "    <DateTime x=\"540\" y=\"" + (clockY - 6) + "\" align=\"center\" alignV=\"center\" size=\"" + Math.max(96, cSize - 16) + "\" color=\"" + m.clockColor + "\" format=\"HH:mm\"/>\n"
                  + "    <DateTime x=\"540\" y=\"" + (clockY + 92) + "\" align=\"center\" alignV=\"center\" size=\"" + m.dateSize + "\" color=\"" + m.dateColor + "\" format=\"yyyy年M月d日 EEEE\"/>\n";
        String dotNodes = ThemeFullPack.mamlModeDots(dotY, m.accent, m.hintColor);
        String badgeBlock = hasBadge
                ? "  <Image x=\"540\" y=\"" + (clockY - 178) + "\" w=\"92\" h=\"92\" align=\"center\" alignV=\"center\" src=\"lock_badge.png\" visibility=\"1\"/>\n"
                  + "  <Button x=\"470\" y=\"" + (clockY - 248) + "\" w=\"140\" h=\"140\">\n"
                  + "    <Triggers><Trigger action=\"up\"><VariableCommand name=\"drawer_open\" expression=\"1-#drawer_open\"/></Trigger></Triggers>\n"
                  + "  </Button>\n"
                  + "  <Group visibility=\"eq(#drawer_open,1)\">\n"
                  + "    <Rectangle x=\"540\" y=\"" + drawerY + "\" w=\"620\" h=\"88\" cornerRadius=\"" + pillRad + "," + pillRad + "\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + m.pillBorder + "\" weight=\"2\"/>\n"
                  + "    <Text x=\"540\" y=\"" + drawerY + "\" align=\"center\" alignV=\"center\" size=\"28\" color=\"" + m.clockColor + "\" format=\"电量 %d%%  ·  %s\" paras=\"#battery_level,@displayName\"/>\n"
                  + "  </Group>\n"
                : "";
        String chargeIcon = hasCharge
                ? "    <Image x=\"312\" y=\"#screen_height-654\" w=\"44\" h=\"44\" align=\"center\" alignV=\"center\" alpha=\"205+50*sin(#time/450)\" src=\"lock_charge_icon.png\"/>\n"
                : "";
        String chargeText = hasCharge
                ? "    <Text x=\"352\" y=\"#screen_height-654\" align=\"left\" alignV=\"center\" size=\"28\" color=\"" + m.clockColor + "\" format=\"正在充电  %d%%\" paras=\"#battery_level\"/>\n"
                : "    <Text x=\"540\" y=\"#screen_height-654\" align=\"center\" alignV=\"center\" size=\"28\" color=\"" + m.clockColor + "\" format=\"正在充电  %d%%\" paras=\"#battery_level\"/>\n";
        String fpRingNode = hasFpRing
                ? "  <Image x=\"540\" y=\"#screen_height-362\" w=\"126\" h=\"126\" align=\"center\" alignV=\"center\" alpha=\"180+60*sin(#time/700)\" src=\"fp_ring.png\" visibility=\"1\"/>\n"
                : "";
        String fpIconNode = hasFpIcon
                ? "  <Image x=\"540\" y=\"#screen_height-362\" w=\"84\" h=\"84\" align=\"center\" alignV=\"center\" src=\"fp_icon.png\" visibility=\"1\"/>\n"
                : "";
        String unlockIndNode = hasUnlockInd
                ? "  <Image x=\"540\" y=\"#screen_height-172\" w=\"120\" h=\"36\" align=\"center\" alignV=\"center\" src=\"lock_unlock_indicator_white.png\"/>\n"
                : "";
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<Lockscreen version=\"1\" frameRate=\"60\" vibrate=\"false\" displayDesktop=\"true\" screenWidth=\"1080\">\n"
                + "  <Var name=\"clock_mode\" expression=\"0\"/>\n"
                + "  <Var name=\"drawer_open\" expression=\"0\"/>\n"
                + "  <Var name=\"displayName\" expression=\"'" + ThemeFullPack.xmlEsc(m.displayName) + "'\" type=\"string\"/>\n"
                + "  <Wallpaper src=\"default_lock_wallpaper.png\" visibility=\"1\"/>\n"
                + "  <Unlocker name=\"unlocker\">\n"
                + "    <StartPoint x=\"0\" y=\"#touch_begin_y\" w=\"#screen_width\" h=\"1\"/>\n"
                + "    <EndPoint x=\"0\" y=\"ifelse(gt(-#unlocker.move_y,450),#touch_y,-1)\" w=\"#screen_width\" h=\"1\"/>\n"
                + "  </Unlocker>\n"
                + "  <Group visibility=\"eq(#clock_mode,0)\">\n"
                + frameNode
                + "    <DateTime x=\"" + (540 - numGap) + "\" y=\"" + midY + "\" align=\"right\" alignV=\"center\" size=\"" + cSize + "\" color=\"" + m.clockColor + "\" format=\"HH\"/>\n"
                + colon
                + "    <DateTime x=\"" + (540 + numGap) + "\" y=\"" + midY + "\" align=\"left\" alignV=\"center\" size=\"" + cSize + "\" color=\"" + m.clockColor + "\" format=\"mm\"/>\n"
                + "    <DateTime x=\"790\" y=\"" + (midY + 28) + "\" align=\"left\" alignV=\"center\" size=\"34\" color=\"" + m.dateColor + "\" format=\"ss\"/>\n"
                + "    <DateTime x=\"540\" y=\"" + dateY + "\" align=\"center\" alignV=\"center\" size=\"" + m.dateSize + "\" color=\"" + m.dateColor + "\" format=\"M月d日 EEEE\"/>\n"
                + "  </Group>\n"
                + "  <Group visibility=\"eq(#clock_mode,1)\">\n"
                + "    <DateTime x=\"540\" y=\"" + (clockY - 68) + "\" align=\"center\" alignV=\"center\" size=\"184\" color=\"" + m.clockColor + "\" format=\"HH\"/>\n"
                + "    <Rectangle x=\"540\" y=\"" + (clockY + 38) + "\" w=\"180\" h=\"6\" cornerRadius=\"3,3\" align=\"center\" alignV=\"center\" fillColor=\"" + m.accentSecondary + "\"/>\n"
                + "    <DateTime x=\"540\" y=\"" + (clockY + 148) + "\" align=\"center\" alignV=\"center\" size=\"184\" color=\"" + m.accent + "\" format=\"mm\"/>\n"
                + "    <DateTime x=\"540\" y=\"" + (clockY + 282) + "\" align=\"center\" alignV=\"center\" size=\"" + m.dateSize + "\" color=\"" + m.dateColor + "\" format=\"M月d日 EEEE\"/>\n"
                + "  </Group>\n"
                + "  <Group visibility=\"eq(#clock_mode,2)\">\n"
                + mode2Block
                + "  </Group>\n"
                + dotNodes
                + "  <Button x=\"220\" y=\"" + (clockY - 120) + "\" w=\"640\" h=\"460\">\n"
                + "    <Triggers><Trigger action=\"up\"><VariableCommand name=\"clock_mode\" expression=\"(#clock_mode+1)%3\"/></Trigger></Triggers>\n"
                + "  </Button>\n"
                + badgeBlock
                + "  <Group visibility=\"eq(#battery_state,1)+eq(#battery_state,3)\">\n"
                + "    <Rectangle x=\"540\" y=\"#screen_height-640\" w=\"560\" h=\"108\" cornerRadius=\"" + pillRad + "," + pillRad + "\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + m.pillBorder + "\" weight=\"2\"/>\n"
                + "    <Rectangle x=\"540\" y=\"#screen_height-692\" w=\"220\" h=\"4\" cornerRadius=\"2,2\" align=\"center\" alignV=\"center\" alpha=\"175+80*sin(#time/450)\" fillColor=\"" + m.accent + "\"/>\n"
                + chargeIcon
                + chargeText
                + "    <Rectangle x=\"300\" y=\"#screen_height-612\" w=\"480\" h=\"10\" cornerRadius=\"5,5\" fillColor=\"" + trackCol + "\"/>\n"
                + "    <Rectangle x=\"300\" y=\"#screen_height-612\" w=\"min(max(#battery_level,0),100)*4.8\" h=\"10\" cornerRadius=\"5,5\" fillColor=\"" + m.accent + "\"/>\n"
                + "  </Group>\n"
                + fpRingNode
                + fpIconNode
                + unlockIndNode
                + "  <Text x=\"540\" y=\"#screen_height-124\" align=\"center\" alignV=\"center\" size=\"28\" color=\"" + m.hintColor + "\" text=\"" + ThemeFullPack.xmlEsc(m.unlockHint) + "\"/>\n"
                + "</Lockscreen>\n";
        return xml.getBytes(StandardCharsets.UTF_8);
    }

    private static void requireOuterBytes(ThemeZip outer, String path, byte[] data, boolean compress) throws IOException {
        if (!outer.putBytes(path, data, compress)) {
            throw new IOException("主题包容量已达厂商上限，无法写入文件：" + path);
        }
    }

    private static boolean hasAllDialNums(ThemeArchive.Renderer r, String prefix) {
        for (String k : DIAL_NUM_KEYS) {
            if (!ThemeFullPack.hasAsset(r, prefix + k + ".png")) return false;
        }
        return true;
    }

    private static int parseEditorVersion(String raw) {
        int fallback = Integer.parseInt(ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION);
        if (raw == null) return fallback;
        String s = raw.trim();
        if (s.isEmpty()) return fallback;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /** Write ColorOS 14-17 wallpaper, previews, and 22 official/system child modules (returns 23). */
    static int write(ThemeArchive.Renderer r, ThemeZip outer, ThemeArchive.FullThemeMeta m,
                     File tempDir, BooleanSupplier cancelled) throws IOException {
        return write(r, outer, m, tempDir, cancelled, ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION);
    }

    static int write(ThemeArchive.Renderer r, ThemeZip outer, ThemeArchive.FullThemeMeta m,
                     File tempDir, BooleanSupplier cancelled, String colorEditorVersion) throws IOException {
        int modules = 0;
        int editorVer = parseEditorVersion(colorEditorVersion);
        String bg = m.surfaceLight;
        String card = m.surfaceCardLight;
        String txt = m.textPrimaryLight;
        String txt2 = m.textSecondaryLight;
        String dBg = m.surfaceDark;
        String dCard = m.surfaceCardDark;
        String dTxt = m.textPrimaryDark;
        String dTxt2 = m.textSecondaryDark;
        String variant = m.styleVariant;
        int cardR = Math.min(m.folderCornerRadius, 24);
        String borderHex = ThemeFullPack.withAlphaHex(m.indicatorInactive, "99");
        String dBorderHex = ThemeFullPack.withAlphaHex(dTxt, "24");
        boolean darkSurface = isDarkSurface(bg);
        String accent = darkSurface ? m.accentDark : m.accent;
        String volSfx = darkSurface ? "dark" : "light";
        String closeSrc = darkSurface ? "theme/dialog_close_dark.png" : "theme/dialog_close_light.png";
        String dialKeySrc = darkSurface ? "theme/dial_btn_dark.png" : "theme/dial_btn.png";
        // HeyTapThemeEditor 6.3.5: battery mode flags belong in com.android.systemui/assets/colors.xml.
        LinkedHashMap<String, Integer> battInts = systemUiBatteryIntegers(editorVer);
        byte[] solidWindow9 = ThemeFullPack.renderSolidNinePatchPair(64, 96, bg, ThemeFullPack.withAlphaHex(txt, "14"), null)[1];
        byte[] dialogCard9 = ThemeFullPack.renderCardNinePatchPair(120, 96, card, borderHex, cardR, variant, 2, 20, 16)[1];
        byte[] tooltipCard9 = ThemeFullPack.renderCardNinePatchPair(96, 72, card, borderHex, Math.min(cardR, 18), variant, 2, 16, 12)[1];
        byte[] card9 = ThemeFullPack.renderCardNinePatchPair(120, 96, card, borderHex, cardR, variant, 2, 16, 16)[1];
        byte[] cardPressed9 = ThemeFullPack.renderCardNinePatchPair(
                120, 96, ThemeFullPack.blendHex(card, txt, 0.08), borderHex, cardR, variant, 2, 16, 16)[1];
        byte[] listItem9 = ThemeFullPack.renderSolidNinePatchPair(
                64, 96, card, null, ThemeFullPack.withAlphaHex(txt, "14"))[1];
        byte[] searchPill9 = ThemeFullPack.renderSoftPillPair(
                96, 72, ThemeFullPack.withAlphaHex(txt, "0F"), ThemeFullPack.withAlphaHex(txt, "1A"), Math.min(cardR, 24))[1];
        byte[] dSolidWindow9 = ThemeFullPack.renderSolidNinePatchPair(64, 96, dBg, ThemeFullPack.withAlphaHex(dTxt, "14"), null)[1];
        byte[] dDialogCard9 = ThemeFullPack.renderCardNinePatchPair(120, 96, dCard, dBorderHex, cardR, variant, 2, 20, 16)[1];
        byte[] dTooltipCard9 = ThemeFullPack.renderCardNinePatchPair(96, 72, dCard, dBorderHex, Math.min(cardR, 18), variant, 2, 16, 12)[1];
        byte[] dCard9 = ThemeFullPack.renderCardNinePatchPair(120, 96, dCard, dBorderHex, cardR, variant, 2, 16, 16)[1];
        byte[] dCardPressed9 = ThemeFullPack.renderCardNinePatchPair(
                120, 96, ThemeFullPack.blendHex(dCard, dTxt, 0.10), dBorderHex, cardR, variant, 2, 16, 16)[1];
        byte[] dListItem9 = ThemeFullPack.renderSolidNinePatchPair(
                64, 96, dCard, null, ThemeFullPack.withAlphaHex(dTxt, "18"))[1];
        byte[] dSearchPill9 = ThemeFullPack.renderSoftPillPair(
                96, 72, ThemeFullPack.withAlphaHex(dTxt, "14"), ThemeFullPack.withAlphaHex(dTxt, "24"), Math.min(cardR, 24))[1];

        // 1. wallpaper + outer previews (1080x2400 + 540x720 thumbnail)
        byte[] lockBgJpg = ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_LOCK, 1080, 2400, false);
        LinkedHashMap<String, byte[]> wall = new LinkedHashMap<>();
        wall.put("res/drawable-xxhdpi/oppo_default_wallpaper.jpg",
                ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_HOME_LIGHT, 1080, 2400, false));
        wall.put("res/drawable-xxhdpi/oppo_default_keyguard_wallpaper.jpg", lockBgJpg);
        ThemeFullPack.putNestedZip(outer, "wallpaper", tempDir, wall, cancelled);
        modules++;

        requireOuterBytes(outer, "picture/res/drawable-xxhdpi/preview_lock.png",
                ThemeFullPack.renderFullPreviewBytes(r, "lock", 1080, 2400, true), false);
        requireOuterBytes(outer, "picture/res/drawable-xxhdpi/preview_menu.png",
                ThemeFullPack.renderFullPreviewBytes(r, "home", 1080, 2400, true), false);
        requireOuterBytes(outer, "picture/res/drawable-xxhdpi/preview_third.png",
                ThemeFullPack.renderFullPreviewBytes(r, "icons2", 1080, 2400, true), false);
        requireOuterBytes(outer, "picture/res/drawable-xxhdpi/thumbnail.png",
                ThemeFullPack.renderFullPreviewBytes(r, "home", 540, 720, true), false);

        // 2. assets (official HeyTap rule: assets module puts colors.xml at ZIP root, not assets/colors.xml)
        LinkedHashMap<String, Boolean> assetsBools = immersiveBools(darkSurface);
        assetsBools.put("coui_blur_enable", Boolean.TRUE);
        assetsBools.put("coui_switch_theme_enable", Boolean.FALSE);
        LinkedHashMap<String, byte[]> assetsMod = new LinkedHashMap<>();
        assetsMod.put("colors.xml", resourcesXml(assetsBools, null, allSemanticColors(m)));
        assetsMod.put("res/drawable-xxhdpi/color_tool_tips_background.9.png", tooltipCard9);
        assetsMod.put("res/drawable-xxhdpi/coui_window_background.9.png",
                ThemeFullPack.renderImageCompiledNinePatch(r, ThemeFullPack.UI_BG_LIGHT, 720, 1600, bg));
        assetsMod.put("res/drawable-xxhdpi/oplus_toolbar_bg.9.png",
                ThemeFullPack.renderCleanBarPair(64, 96, card, ThemeFullPack.withAlphaHex(txt, "1F"), false)[1]);
        assetsMod.put("res/drawable-xxhdpi/coui_alert_dialog_background.9.png", dialogCard9);
        assetsMod.put("res/drawable-xxhdpi/coui_card_background.9.png", card9);
        assetsMod.put("res/drawable-xxhdpi/coui_list_item_background.9.png", listItem9);
        assetsMod.put("res/drawable-xxhdpi/coui_popup_list_background.9.png", tooltipCard9);
        assetsMod.put("res/drawable-xxhdpi/coui_popup_list_window_bg.9.png", tooltipCard9);
        assetsMod.put("res/drawable-xxhdpi/coui_search_view_bg.9.png", searchPill9);
        assetsMod.put("res/drawable-xxhdpi/coui_searchview_corner_rect_bg.9.png", searchPill9);
        assetsMod.put("res/drawable-night-xxhdpi/color_tool_tips_background.9.png", dTooltipCard9);
        assetsMod.put("res/drawable-night-xxhdpi/coui_window_background.9.png",
                ThemeFullPack.renderImageCompiledNinePatch(r, ThemeFullPack.UI_BG_DARK, 720, 1600, dBg));
        assetsMod.put("res/drawable-night-xxhdpi/oplus_toolbar_bg.9.png",
                ThemeFullPack.renderCleanBarPair(64, 96, dCard, ThemeFullPack.withAlphaHex(dTxt, "1F"), false)[1]);
        assetsMod.put("res/drawable-night-xxhdpi/coui_alert_dialog_background.9.png", dDialogCard9);
        assetsMod.put("res/drawable-night-xxhdpi/coui_card_background.9.png", dCard9);
        assetsMod.put("res/drawable-night-xxhdpi/coui_list_item_background.9.png", dListItem9);
        assetsMod.put("res/drawable-night-xxhdpi/coui_popup_list_background.9.png", dTooltipCard9);
        assetsMod.put("res/drawable-night-xxhdpi/coui_popup_list_window_bg.9.png", dTooltipCard9);
        assetsMod.put("res/drawable-night-xxhdpi/coui_search_view_bg.9.png", dSearchPill9);
        assetsMod.put("res/drawable-night-xxhdpi/coui_searchview_corner_rect_bg.9.png", dSearchPill9);
        putImgIfPresent(assetsMod, r, "theme/switch_track_on.png", "res/drawable-xxhdpi/coui_switch_track_on.png", 150, 90);
        putImgIfPresent(assetsMod, r, "theme/switch_track_off.png", "res/drawable-xxhdpi/coui_switch_track_off.png", 150, 90);
        putImgIfPresent(assetsMod, r, "theme/switch_thumb_normal.png", "res/drawable-xxhdpi/coui_switch_thumb_normal.png", 60, 60);
        putImgIfPresent(assetsMod, r, "theme/switch_thumb_disabled.png", "res/drawable-xxhdpi/coui_switch_thumb_disabled.png", 60, 60);
        putImgIfPresent(assetsMod, r, "theme/check_on.png", "res/drawable-xxhdpi/coui_btn_check_on.png", 72, 72);
        putImgIfPresent(assetsMod, r, "theme/check_off.png", "res/drawable-xxhdpi/coui_btn_check_off.png", 72, 72);
        putImgIfPresent(assetsMod, r, "theme/radio_on.png", "res/drawable-xxhdpi/coui_btn_radio_on.png", 72, 72);
        putImgIfPresent(assetsMod, r, "theme/radio_off.png", "res/drawable-xxhdpi/coui_btn_radio_off.png", 72, 72);
        putImgIfPresent(assetsMod, r, "theme/seek_thumb.png", "res/drawable-xxhdpi/coui_seekbar_thumb.png", 72, 72);
        putImgIfPresent(assetsMod, r, closeSrc, "res/drawable-xxhdpi/coui_dialog_close.png", 72, 72);
        putImgIfPresent(assetsMod, r, "theme/dialog_close_dark.png", "res/drawable-night-xxhdpi/coui_dialog_close.png", 72, 72);
        putImgIfPresent(assetsMod, r, "theme/dialog_close_light.png", "res/drawable-xxhdpi/coui_dialog_close_light.png", 72, 72);
        putImgIfPresent(assetsMod, r, "theme/dialog_close_dark.png", "res/drawable-xxhdpi/coui_dialog_close_dark.png", 72, 72);
        ThemeFullPack.putNestedZip(outer, "assets", tempDir, assetsMod, cancelled);
        modules++;

        // 3. com.android.systemui (no QS vector switch icon overrides or scrim mask overrides per OS17 Fluid Design)
        boolean hasAod = ThemeFullPack.hasAsset(r, "theme/aod_emblem.png");
        boolean hasFpIcon = ThemeFullPack.hasAsset(r, "theme/fp_icon.png");
        boolean hasFpRing = ThemeFullPack.hasAsset(r, "theme/fp_ring.png");
        LinkedHashMap<String, Boolean> sysuiBools = immersiveBools(null);
        sysuiBools.put("status_bar_qs_icon_bg_drawable_global_theme", Boolean.FALSE);
        sysuiBools.put("status_bar_qs_icon_tint_color", Boolean.TRUE);
        sysuiBools.put("volume_from_theme", Boolean.TRUE);
        // Verified HeyTap 6.3.5: AOD/Keyguard clock flags stay false without complete 0-9 digit/dial sets,
        // and keyguard_fp_global_theme_enable is omitted when no fingerprint animation frame sequence exists.
        sysuiBools.put("aod_clock_global_theme", Boolean.FALSE);
        sysuiBools.put("keyguard_clock_global_theme_enable", Boolean.FALSE);
        LinkedHashMap<String, String> sysuiColors = couiAppColors(m, null, null, null, m.qsIconActive);
        sysuiColors.put("status_bar_qs_tile_bg_color_active", m.qsActiveBg);
        sysuiColors.put("status_bar_qs_tile_bg_color_inactive", m.qsInactiveBgLight);
        sysuiColors.put("status_bar_qs_tile_icon_color_active", m.qsIconActive);
        sysuiColors.put("status_bar_qs_tile_icon_color_inactive", m.qsIconInactiveLight);
        sysuiColors.put("status_bar_qs_tile_icon_color_unavailable", ThemeFullPack.withAlphaHex(m.qsIconInactiveLight, "66"));
        sysuiColors.put("status_bar_qs_tile_label_color", txt);
        sysuiColors.put("status_bar_qs_tile_label_color_unavailable", ThemeFullPack.withAlphaHex(txt2, "66"));
        sysuiColors.put("status_bar_qs_highlight_tile_label_color_active", m.qsIconActive);
        sysuiColors.put("status_bar_qs_highlight_tile_label_color", txt);
        sysuiColors.put("status_bar_qs_customizer_item_color", accent);
        sysuiColors.put("status_bar_qs_brightness_slider_bg_color", m.qsInactiveBgLight);
        sysuiColors.put("status_bar_qs_brightness_slider_progress_color", m.qsActiveBg);
        sysuiColors.put("status_bar_qs_page_indicator_color", m.indicatorActive);
        sysuiColors.put("quicksettings_indicator_bg_color", ThemeFullPack.withAlphaHex(txt, "24"));
        sysuiColors.put("status_bar_qs_footer_clock", txt);
        sysuiColors.put("status_bar_qs_footer_date", txt2);
        sysuiColors.put("status_bar_qs_footer_text_color", txt2);
        sysuiColors.put("light_mode_qs_icon_color_single_tone", m.qsIconInactiveLight);
        sysuiColors.put("battery_charge_icon_color", m.dialerCallBtn);
        sysuiColors.put("oplus_volume_bar_progress_background", accent);
        sysuiColors.put("oplus_volume_coui_background", card);
        sysuiColors.put("oplus_volume_plane_text_color", txt);
        sysuiColors.put("oplus_volume_seekbar_background", m.qsInactiveBgLight);
        sysuiColors.put("coui_navigation_default_bg", card);
        sysuiColors.put("coui_navigation_divider_color", ThemeFullPack.withAlphaHex(txt, "1A"));
        sysuiColors.put("coui_status_bar_color", bg);
        LinkedHashMap<String, byte[]> sysui = new LinkedHashMap<>();
        sysui.put("assets/colors.xml", resourcesXml(sysuiBools, battInts, sysuiColors));
        sysui.put("res/drawable-xxhdpi/systemui_panel_volume_bg.9.png",
                ThemeFullPack.renderCardNinePatchPair(120, 160, card, borderHex, cardR, variant, 2, 16, 16)[1]);
        sysui.put("res/drawable-xxhdpi/systemui_icon_volume_bg.9.png",
                ThemeFullPack.renderSoftPillPair(96, 96, card, ThemeFullPack.withAlphaHex(m.indicatorInactive, "80"), 48)[1]);
        sysui.put("res/drawable-xxhdpi/notification_card_bg.9.png", card9);
        sysui.put("res/drawable-xxhdpi/notification_card_bg_pressed.9.png", cardPressed9);
        sysui.put("res/drawable-night-xxhdpi/systemui_panel_volume_bg.9.png",
                ThemeFullPack.renderCardNinePatchPair(120, 160, dCard, dBorderHex, cardR, variant, 2, 16, 16)[1]);
        sysui.put("res/drawable-night-xxhdpi/systemui_icon_volume_bg.9.png",
                ThemeFullPack.renderSoftPillPair(96, 96, dCard, dBorderHex, 48)[1]);
        sysui.put("res/drawable-night-xxhdpi/notification_card_bg.9.png", dCard9);
        sysui.put("res/drawable-night-xxhdpi/notification_card_bg_pressed.9.png", dCardPressed9);
        for (Map.Entry<String, byte[]> e : ThemeStatusBar.renderGenericStatusBarIcons(m).entrySet()) {
            sysui.put("res/drawable-xxhdpi/" + e.getKey(), e.getValue());
        }
        putImgIfPresent(sysui, r, "theme/vol/vol_media_" + volSfx + ".png", "res/drawable-xxhdpi/ic_volume_media.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_media_mute_" + volSfx + ".png", "res/drawable-xxhdpi/ic_volume_media_mute.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_ring_" + volSfx + ".png", "res/drawable-xxhdpi/ic_volume_ringer.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_clock_" + volSfx + ".png", "res/drawable-xxhdpi/ic_volume_alarm.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_noti_" + volSfx + ".png", "res/drawable-xxhdpi/ic_volume_notification.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_media_dark.png", "res/drawable-night-xxhdpi/ic_volume_media.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_media_mute_dark.png", "res/drawable-night-xxhdpi/ic_volume_media_mute.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_ring_dark.png", "res/drawable-night-xxhdpi/ic_volume_ringer.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_clock_dark.png", "res/drawable-night-xxhdpi/ic_volume_alarm.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_noti_dark.png", "res/drawable-night-xxhdpi/ic_volume_notification.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_media_" + volSfx + ".png", "res/drawable-xxhdpi/systemui_icon_volume_media.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_ring_" + volSfx + ".png", "res/drawable-xxhdpi/systemui_icon_volume_ringer_multi_app.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_noti_" + volSfx + ".png", "res/drawable-xxhdpi/systemui_icon_volume_notification_multi_app.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_clock_" + volSfx + ".png", "res/drawable-xxhdpi/systemui_icon_volume_alarm.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_media_dark.png", "res/drawable-night-xxhdpi/systemui_icon_volume_media.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_ring_dark.png", "res/drawable-night-xxhdpi/systemui_icon_volume_ringer_multi_app.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_noti_dark.png", "res/drawable-night-xxhdpi/systemui_icon_volume_notification_multi_app.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/vol/vol_clock_dark.png", "res/drawable-night-xxhdpi/systemui_icon_volume_alarm.png", 84, 84);
        putImgIfPresent(sysui, r, "theme/media_player_bg.png", "res/drawable-xxhdpi/systemui_media_player_bg.png", 540, 240);
        putImgIfPresent(sysui, r, "theme/volume_panel_bg.png", "res/drawable-xxhdpi/systemui_volume_panel_bg.png", 200, 420);
        putImgIfPresent(sysui, r, "theme/seek_thumb.png", "res/drawable-xxhdpi/systemui_seekbar_thumb.png", 72, 72);
        putImgIfPresent(sysui, r, "theme/lock_pin_key_bg.png", "res/drawable-xxhdpi/kgd_security_pin_key_bg.png", 168, 168);
        putImgIfPresent(sysui, r, "theme/lock_pin_dot_empty.png", "res/drawable-xxhdpi/kgd_security_pin_dot_empty.png", 44, 44);
        putImgIfPresent(sysui, r, "theme/lock_pin_dot_filled.png", "res/drawable-xxhdpi/kgd_security_pin_dot_filled.png", 44, 44);
        if (hasAod) {
            putImgIfPresent(sysui, r, "theme/aod_emblem.png", "res/drawable-xxhdpi/aod_emblem.png", 240, 240);
            putImgIfPresent(sysui, r, "theme/aod_emblem.png", "res/drawable-night-xxhdpi/aod_emblem.png", 240, 240);
        }
        if (hasFpIcon) {
            putImgIfPresent(sysui, r, "theme/fp_icon.png", "res/drawable-xxhdpi/kgd_fp_icon.png", 144, 144);
            putImgIfPresent(sysui, r, "theme/fp_icon.png", "res/drawable-night-xxhdpi/kgd_fp_icon.png", 144, 144);
        }
        if (hasFpRing) {
            putImgIfPresent(sysui, r, "theme/fp_ring.png", "res/drawable-xxhdpi/kgd_fp_ring.png", 216, 216);
            putImgIfPresent(sysui, r, "theme/fp_ring.png", "res/drawable-night-xxhdpi/kgd_fp_ring.png", 216, 216);
        }
        ThemeFullPack.putNestedZip(outer, "com.android.systemui", tempDir, sysui, cancelled);
        modules++;

        // 4. com.android.launcher (official rule_version > 8000 launcher package)
        LinkedHashMap<String, Boolean> launcherBools = immersiveBools(null);
        launcherBools.put("is_navigation_night", darkSurface);
        launcherBools.put("coui_blur_enable", Boolean.TRUE);
        LinkedHashMap<String, String> launcherColors = couiAppColors(m, null, null, null, null);
        launcherColors.put("launcher_popup_shortcut_container_bg_color", card);
        launcherColors.put("oplus_launcher_mainmenu_default_text_color", txt);
        launcherColors.put("launcher_deep_shortcut_bg_color", card);
        launcherColors.put("light_weight_os_launcher_deep_shortcut_bg_color", card);
        launcherColors.put("launcher_deep_shortcut_item_text_color", txt);
        launcherColors.put("launcher_delete_app_panel_content_text_color", txt);
        launcherColors.put("coui_panel_layout_tint", card);
        launcherColors.put("usb_dialog_text_color", txt);
        launcherColors.put("usb_dialog_item_bg_color", ThemeFullPack.withAlphaHex(txt, "0A"));
        putPopupColors(launcherColors, card, txt);
        putDialogColors(launcherColors, card, txt, txt2);
        LinkedHashMap<String, byte[]> launcher = new LinkedHashMap<>();
        launcher.put("assets/colors.xml", resourcesXml(launcherBools, null, launcherColors));
        launcher.put("res/drawable-xxhdpi/popup_container_background.9.png", dialogCard9);
        launcher.put("res/drawable-night-xxhdpi/popup_container_background.9.png", dDialogCard9);
        String folderSrc = darkSurface ? "theme/folder_bg_dark.png" : "theme/folder_bg.png";
        putImgIfPresent(launcher, r, folderSrc, "res/drawable-xxhdpi/launcher_folder_bg.png", 256, 256);
        putImgIfPresent(launcher, r, "theme/folder_bg_dark.png", "res/drawable-night-xxhdpi/launcher_folder_bg.png", 256, 256);
        putImgIfPresent(launcher, r, folderSrc, "res/drawable-xxhdpi/big_folder_bg.png", 256, 256);
        putImgIfPresent(launcher, r, "theme/folder_bg_dark.png", "res/drawable-night-xxhdpi/big_folder_bg.png", 256, 256);
        putImgIfPresent(launcher, r, folderSrc, "res/drawable-xxhdpi/ic_launcher_folder.png", 256, 256);
        putImgIfPresent(launcher, r, "theme/folder_bg_dark.png", "res/drawable-night-xxhdpi/ic_launcher_folder.png", 256, 256);
        putImgIfPresent(launcher, r, "theme/folder_icon_cover.png", "res/drawable-xxhdpi/launcher_folder_icon_cover.png", 204, 204);
        putImgIfPresent(launcher, r, "theme/dock_bar_bg.png", "res/drawable-xxhdpi/launcher_hotseat_bg.png", 540, 120);
        putImgIfPresent(launcher, r, "theme/indicator_active.png", "res/drawable-xxhdpi/page_indicator_active.png", 32, 32);
        putImgIfPresent(launcher, r, "theme/indicator_inactive.png", "res/drawable-xxhdpi/page_indicator_inactive.png", 32, 32);
        putImgIfPresent(launcher, r, "theme/indicator_active.png", "res/drawable-xxhdpi/ic_launcher_page_point_focused.png", 32, 32);
        putImgIfPresent(launcher, r, "theme/indicator_inactive.png", "res/drawable-xxhdpi/ic_launcher_page_point_normal.png", 32, 32);
        ThemeFullPack.putNestedZip(outer, "com.android.launcher", tempDir, launcher, cancelled);
        modules++;

        // 5. com.android.settings
        String setBg = m.settingsBgLight;
        String setCard = m.settingsCardLight;
        LinkedHashMap<String, String> settingsColors = couiAppColors(m, setBg, setCard, null, null);
        settingsColors.put("settings_empty_icon_tint_color", txt2);
        settingsColors.put("settings_empty_text_color", txt2);
        settingsColors.put("settings_indicator_bg_color", accent);
        putDialogColors(settingsColors, setCard, txt, txt2);
        putPopupColors(settingsColors, setCard, txt);
        putSearchColors(settingsColors, m);
        putSegmentColors(settingsColors, setCard, txt);
        LinkedHashMap<String, byte[]> settings = new LinkedHashMap<>();
        settings.put("assets/colors.xml", resourcesXml(immersiveBools(null), null, settingsColors));
        for (String[] pair : SETTINGS_ICON_MAP) {
            putImgIfPresent(settings, r, pair[0], pair[1], 96, 96);
        }
        putImgIfPresent(settings, r, "theme/about_banner_os.webp", "res/drawable-xxhdpi/settings_about_banner.png", 720, 475);
        ThemeFullPack.putNestedZip(outer, "com.android.settings", tempDir, settings, cancelled);
        modules++;

        // 6. com.android.contacts
        String dialBg = m.dialerBgLight;
        String dialKey = m.dialerKeyBgLight;
        // OPPO ColorOS 17 Global Theme Spec requires contact_theme_version=0 for OS17 dialpad styling.
        LinkedHashMap<String, Integer> contactsInts = null;
        if (editorVer >= 17000) {
            contactsInts = new LinkedHashMap<>();
            contactsInts.put("contact_theme_version", 0);
        }
        LinkedHashMap<String, String> contactsColors = couiAppColors(m, dialBg, dialKey, null, null);
        contactsColors.put("pb_color_dial_input_number", txt);
        contactsColors.put("pb_color_dialpad_number", txt);
        contactsColors.put("pb_color_dialpad_letter", txt2);
        contactsColors.put("pb_color_dialpad_call_button_bg", m.dialerCallBtn);
        putSearchColors(contactsColors, m);
        putPopupColors(contactsColors, dialKey, txt);
        LinkedHashMap<String, byte[]> contacts = new LinkedHashMap<>();
        contacts.put("assets/colors.xml", resourcesXml(immersiveBools(null), contactsInts, contactsColors));
        contacts.put("res/drawable-xxhdpi/pb_bg_dialer.9.png",
                ThemeFullPack.renderSolidNinePatchPair(64, 96, dialBg, ThemeFullPack.withAlphaHex(txt, "14"), null)[1]);
        contacts.put("res/drawable-xxhdpi/coui_card_background.9.png", card9);
        contacts.put("res/drawable-night-xxhdpi/pb_bg_dialer.9.png",
                ThemeFullPack.renderSolidNinePatchPair(64, 96, m.dialerBgDark, ThemeFullPack.withAlphaHex(dTxt, "14"), null)[1]);
        contacts.put("res/drawable-night-xxhdpi/coui_card_background.9.png", dCard9);
        putImgIfPresent(contacts, r, dialKeySrc, "res/drawable-xxhdpi/pb_dialpad_key_bg.png", 168, 168);
        putImgIfPresent(contacts, r, "theme/dial_btn_dark.png", "res/drawable-night-xxhdpi/pb_dialpad_key_bg.png", 168, 168);
        putImgIfPresent(contacts, r, "theme/dial_key_sel.png", "res/drawable-xxhdpi/pb_dialpad_key_pressed.png", 240, 102);
        putImgIfPresent(contacts, r, "theme/dial_call_fab.png", "res/drawable-xxhdpi/pb_dialpad_call_btn.png", 192, 192);
        putImgIfPresent(contacts, r, "theme/dial_call_fab.png", "res/drawable-xxhdpi/pb_ic_dial_call.png", 192, 192);
        putImgIfPresent(contacts, r, "theme/dial_del.png", "res/drawable-xxhdpi/pb_dialpad_delete.png", 96, 96);
        putImgIfPresent(contacts, r, "theme/dial_del.png", "res/drawable-xxhdpi/pb_dr_dial_delete_normal.png", 96, 96);
        if (hasAllDialNums(r, "theme/dial_num_")) {
            for (String[] pair : DIAL_OFFICIAL_KEY_NAMES) {
                putImgIfPresent(contacts, r, "theme/dial_num_" + pair[0] + ".png", "res/drawable-xxhdpi/pb_dialpad_num_" + pair[0] + ".png", 120, 120);
                putImgIfPresent(contacts, r, "theme/dial_num_" + pair[0] + ".png", "res/drawable-xxhdpi/pb_ic_dial_key_" + pair[1] + ".png", 120, 120);
            }
        }
        if (hasAllDialNums(r, "theme/dial_num_dark_")) {
            for (String[] pair : DIAL_OFFICIAL_KEY_NAMES) {
                putImgIfPresent(contacts, r, "theme/dial_num_dark_" + pair[0] + ".png", "res/drawable-night-xxhdpi/pb_dialpad_num_" + pair[0] + ".png", 120, 120);
                putImgIfPresent(contacts, r, "theme/dial_num_dark_" + pair[0] + ".png", "res/drawable-night-xxhdpi/pb_ic_dial_key_" + pair[1] + ".png", 120, 120);
            }
        }
        String[] tabs = {"collect_nor", "collect_sel", "contact_nor", "contact_sel", "dialer_nor", "dialer_sel"};
        for (String tab : tabs) {
            putImgIfPresent(contacts, r, "theme/dial_tab_" + tab + ".png", "res/drawable-xxhdpi/pb_tab_" + tab + ".png", 72, 72);
        }
        putImgIfPresent(contacts, r, "theme/dial_tab_dialer_nor.png", "res/drawable-xxhdpi/pb_dr_dialer_normal.png", 72, 72);
        putImgIfPresent(contacts, r, "theme/dial_tab_dialer_sel.png", "res/drawable-xxhdpi/pb_dr_dialer_selected.png", 72, 72);
        putImgIfPresent(contacts, r, "theme/dial_tab_contact_nor.png", "res/drawable-xxhdpi/pb_dr_contacts_normal.png", 72, 72);
        putImgIfPresent(contacts, r, "theme/dial_tab_contact_sel.png", "res/drawable-xxhdpi/pb_dr_contacts_selected.png", 72, 72);
        ThemeFullPack.putNestedZip(outer, "com.android.contacts", tempDir, contacts, cancelled);
        modules++;

        // 7. com.android.incallui
        LinkedHashMap<String, String> incallColors = couiAppColors(m, null, null, null, null);
        incallColors.put("incall_background_color", bg);
        incallColors.put("incall_answer_bg_color", m.dialerCallBtn);
        incallColors.put("incall_decline_bg_color", COLOROS_ERROR_HEX);
        LinkedHashMap<String, byte[]> incall = new LinkedHashMap<>();
        incall.put("assets/colors.xml", resourcesXml(immersiveBools(null), null, incallColors));
        incall.put("res/drawable-xxhdpi/incall_window_background.9.png", solidWindow9);
        incall.put("res/drawable-xxhdpi/incall_card_background.9.png", card9);
        incall.put("res/drawable-night-xxhdpi/incall_window_background.9.png", dSolidWindow9);
        incall.put("res/drawable-night-xxhdpi/incall_card_background.9.png", dCard9);
        putImgIfPresent(incall, r, "theme/incall_avatar_bg.png", "res/drawable-xxhdpi/incall_avatar_bg.png", 240, 240);
        putImgIfPresent(incall, r, "theme/incall_avatar_bg.png", "res/drawable-night-xxhdpi/incall_avatar_bg.png", 240, 240);
        putImgIfPresent(incall, r, "theme/incall_answer.png", "res/drawable-xxhdpi/incall_answer_btn.png", 144, 144);
        putImgIfPresent(incall, r, "theme/incall_answer.png", "res/drawable-night-xxhdpi/incall_answer_btn.png", 144, 144);
        putImgIfPresent(incall, r, "theme/incall_answer.png", "res/drawable-xxhdpi/incall_btn_voice_answer.png", 144, 144);
        putImgIfPresent(incall, r, "theme/incall_answer.png", "res/drawable-night-xxhdpi/incall_btn_voice_answer.png", 144, 144);
        putImgIfPresent(incall, r, "theme/incall_decline.png", "res/drawable-xxhdpi/incall_decline_btn.png", 144, 144);
        putImgIfPresent(incall, r, "theme/incall_decline.png", "res/drawable-night-xxhdpi/incall_decline_btn.png", 144, 144);
        putImgIfPresent(incall, r, "theme/incall_decline.png", "res/drawable-xxhdpi/incall_btn_reject.png", 144, 144);
        putImgIfPresent(incall, r, "theme/incall_decline.png", "res/drawable-night-xxhdpi/incall_btn_reject.png", 144, 144);
        putImgIfPresent(incall, r, dialKeySrc, "res/drawable-xxhdpi/incall_dialpad_key_bg.png", 168, 168);
        putImgIfPresent(incall, r, "theme/dial_btn_dark.png", "res/drawable-night-xxhdpi/incall_dialpad_key_bg.png", 168, 168);
        putImgIfPresent(incall, r, "theme/dial_del.png", "res/drawable-xxhdpi/incall_dialpad_delete.png", 96, 96);
        ThemeFullPack.putNestedZip(outer, "com.android.incallui", tempDir, incall, cancelled);
        modules++;

        // 8. com.android.mms
        String mmsInBorder = ThemeFullPack.withAlphaHex(txt, "1F");
        String mmsOutBorder = ThemeFullPack.withAlphaHex(m.accentPressed, "66");
        String mmsInPressed = ThemeFullPack.blendHex(m.mmsBubbleInLight, txt, 0.08);
        String mmsInDark = m.mmsBubbleInDark;
        String mmsInBorderD = ThemeFullPack.withAlphaHex(dTxt, "24");
        String mmsOutDark = m.accentDark;
        String mmsOutBorderD = ThemeFullPack.withAlphaHex(m.accentPressedDark, "66");
        String mmsInPressedD = ThemeFullPack.blendHex(mmsInDark, dTxt, 0.10);
        int mmsR = Math.min(cardR, 20);
        LinkedHashMap<String, String> mmsColors = couiAppColors(m, null, null, m.mmsBubbleOut, m.mmsBubbleOutText);
        mmsColors.put("coui_color_container_solid", m.mmsBubbleInLight);
        mmsColors.put("coui_color_container_theme_blue", ThemeFullPack.withAlphaHex(accent, "24"));
        mmsColors.put("mms_color_link_out", m.mmsBubbleOutText);
        putSearchColors(mmsColors, m);
        putPopupColors(mmsColors, card, txt);
        LinkedHashMap<String, byte[]> mms = new LinkedHashMap<>();
        mms.put("assets/colors.xml", resourcesXml(immersiveBools(null), null, mmsColors));
        mms.put("res/drawable-xxhdpi/mms_bg_receive_message_normal.9.png",
                ThemeFullPack.renderCardNinePatchPair(128, 96, m.mmsBubbleInLight, mmsInBorder, mmsR, variant, 1, 24, 16)[1]);
        mms.put("res/drawable-xxhdpi/mms_bg_receive_message_pressed.9.png",
                ThemeFullPack.renderCardNinePatchPair(128, 96, mmsInPressed, mmsInBorder, mmsR, variant, 1, 24, 16)[1]);
        mms.put("res/drawable-xxhdpi/mms_bg_send_out_first_message_normal.9.png",
                ThemeFullPack.renderCardNinePatchPair(128, 96, m.mmsBubbleOut, mmsOutBorder, mmsR, variant, 1, 24, 16)[1]);
        mms.put("res/drawable-xxhdpi/mms_bg_send_out_message_normal.9.png",
                ThemeFullPack.renderCardNinePatchPair(128, 96, m.mmsBubbleOut, mmsOutBorder, mmsR, variant, 1, 24, 16)[1]);
        mms.put("res/drawable-xxhdpi/mms_bg_send_out_message_pressed.9.png",
                ThemeFullPack.renderCardNinePatchPair(128, 96, m.accentPressed, mmsOutBorder, mmsR, variant, 1, 24, 16)[1]);
        mms.put("res/drawable-night-xxhdpi/mms_bg_receive_message_normal.9.png",
                ThemeFullPack.renderCardNinePatchPair(128, 96, mmsInDark, mmsInBorderD, mmsR, variant, 1, 24, 16)[1]);
        mms.put("res/drawable-night-xxhdpi/mms_bg_receive_message_pressed.9.png",
                ThemeFullPack.renderCardNinePatchPair(128, 96, mmsInPressedD, mmsInBorderD, mmsR, variant, 1, 24, 16)[1]);
        mms.put("res/drawable-night-xxhdpi/mms_bg_send_out_first_message_normal.9.png",
                ThemeFullPack.renderCardNinePatchPair(128, 96, mmsOutDark, mmsOutBorderD, mmsR, variant, 1, 24, 16)[1]);
        mms.put("res/drawable-night-xxhdpi/mms_bg_send_out_message_normal.9.png",
                ThemeFullPack.renderCardNinePatchPair(128, 96, mmsOutDark, mmsOutBorderD, mmsR, variant, 1, 24, 16)[1]);
        mms.put("res/drawable-night-xxhdpi/mms_bg_send_out_message_pressed.9.png",
                ThemeFullPack.renderCardNinePatchPair(128, 96, m.accentPressedDark, mmsOutBorderD, mmsR, variant, 1, 24, 16)[1]);
        putImgIfPresent(mms, r, "theme/mms_empty.png", "res/drawable-xxhdpi/mms_empty_illustration.png", 285, 198);
        putImgIfPresent(mms, r, "theme/sms_verify_icon.png", "res/drawable-xxhdpi/mms_verify_icon.png", 96, 96);
        ThemeFullPack.putNestedZip(outer, "com.android.mms", tempDir, mms, cancelled);
        modules++;

        // 9. com.coloros.alarmclock (HeyTap 6.3.5: configure_clock_widget_overall_theme_enabled=false without ic_clock_widget_num_0..9)
        LinkedHashMap<String, Boolean> alarmBools = new LinkedHashMap<>();
        alarmBools.put("configure_clock_widget_overall_theme_enabled", Boolean.FALSE);
        alarmBools.putAll(immersiveBools(null));
        LinkedHashMap<String, String> alarmColors = couiAppColors(m, null, null, null, null);
        putSegmentColors(alarmColors, card, txt);
        LinkedHashMap<String, byte[]> alarm = new LinkedHashMap<>();
        alarm.put("assets/colors.xml", resourcesXml(alarmBools, null, alarmColors));
        alarm.put("res/drawable-xxhdpi/coui_window_background.9.png", solidWindow9);
        alarm.put("res/drawable-xxhdpi/coui_card_background.9.png", card9);
        alarm.put("res/drawable-night-xxhdpi/coui_window_background.9.png", dSolidWindow9);
        alarm.put("res/drawable-night-xxhdpi/coui_card_background.9.png", dCard9);
        String[] clockBtns = {"start", "end", "reset"};
        for (String btn : clockBtns) {
            putImgIfPresent(alarm, r, "theme/clock_btn_" + btn + ".png", "res/drawable-xxhdpi/clock_btn_" + btn + ".png", 192, 192);
        }
        putImgIfPresent(alarm, r, "theme/clock_dial_day.png", "res/drawable-xxhdpi/clock_dial_day.png", 420, 420);
        putImgIfPresent(alarm, r, "theme/clock_dial_night.png", "res/drawable-xxhdpi/clock_dial_night.png", 420, 420);
        putImgIfPresent(alarm, r, "theme/clock_dial_night.png", "res/drawable-night-xxhdpi/clock_dial_day.png", 420, 420);
        putImgIfPresent(alarm, r, "theme/clock_dial_night.png", "res/drawable-night-xxhdpi/clock_dial_night.png", 420, 420);
        putImgIfPresent(alarm, r, "theme/clock_hand_hour.png", "res/drawable-xxhdpi/clock_hand_hour.png", 420, 420);
        putImgIfPresent(alarm, r, "theme/clock_hand_minute.png", "res/drawable-xxhdpi/clock_hand_minute.png", 420, 420);
        putImgIfPresent(alarm, r, "theme/clock_hand_second.png", "res/drawable-xxhdpi/clock_hand_second.png", 420, 420);
        putImgIfPresent(alarm, r, "theme/clock_hand_hour.png", "res/drawable-night-xxhdpi/clock_hand_hour.png", 420, 420);
        putImgIfPresent(alarm, r, "theme/clock_hand_minute.png", "res/drawable-night-xxhdpi/clock_hand_minute.png", 420, 420);
        putImgIfPresent(alarm, r, "theme/clock_hand_second.png", "res/drawable-night-xxhdpi/clock_hand_second.png", 420, 420);
        ThemeFullPack.putNestedZip(outer, "com.coloros.alarmclock", tempDir, alarm, cancelled);
        modules++;

        // 10. lockscreen (official ColorOS <Lockscreen version="1"> across 10 official aspect ratios)
        boolean hasFrame = ThemeFullPack.hasAsset(r, "theme/lock_clock_frame.png");
        boolean hasBadge = ThemeFullPack.hasAsset(r, "theme/lock_badge.png");
        boolean hasDial = ThemeFullPack.hasAsset(r, "theme/clock_dial_day.png")
                && ThemeFullPack.hasAsset(r, "theme/clock_hand_hour.png")
                && ThemeFullPack.hasAsset(r, "theme/clock_hand_minute.png")
                && ThemeFullPack.hasAsset(r, "theme/clock_hand_second.png");
        boolean hasCharge = ThemeFullPack.hasAsset(r, "theme/lock_charge_icon.png");
        boolean hasUnlockInd = ThemeFullPack.hasAsset(r, "theme/lock_unlock_indicator_white.png");
        // OS15-17 devices with ultrasonic in-display fingerprint sensors draw their own hardware indicator;
        // suppress hardcoded static fp overlay at >=15000 to prevent double-fingerprint ghosting.
        boolean showLockFpIcon = hasFpIcon && editorVer < 15000;
        boolean showLockFpRing = hasFpRing && editorVer < 15000;
        LinkedHashMap<String, byte[]> lock = new LinkedHashMap<>();
        lock.put("advance/manifest.xml", colorOsLockscreenXml(m, 2340, hasFrame, hasBadge, hasDial, hasCharge, hasUnlockInd, showLockFpIcon, showLockFpRing));
        // Official HeyTap lockstyle.zip ratios (including foldable unfolded/flex screens); weather provider URI deferred until lockstyle renders weather text.
        String[] ratioNames = {"19x9", "20x9", "11x5", "2x1", "7x3", "13x6", "67x30", "301x135", "403x180", "693x310"};
        int[] ratioHeights = {2280, 2400, 2480, 2160, 2520, 2340, 2412, 2408, 2418, 2414};
        for (int i = 0; i < ratioNames.length; i++) {
            lock.put("advance/" + ratioNames[i] + "/manifest.xml",
                    colorOsLockscreenXml(m, ratioHeights[i], hasFrame, hasBadge, hasDial, hasCharge, hasUnlockInd, showLockFpIcon, showLockFpRing));
        }
        lock.put("advance/default_lock_wallpaper.png",
                ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_LOCK, 1080, 2400, true));
        if (hasFrame) {
            lock.put("advance/lock_clock_frame.png",
                    ThemeFullPack.renderAsset(r, "theme/lock_clock_frame.png", 640, 260, true));
        }
        if (hasBadge) {
            lock.put("advance/lock_badge.png",
                    ThemeFullPack.renderAsset(r, "theme/lock_badge.png", 160, 160, true));
        }
        if (hasDial) {
            lock.put("advance/clock_dial_day.png",
                    ThemeFullPack.renderAsset(r, "theme/clock_dial_day.png", 420, 420, true));
            lock.put("advance/clock_hand_hour.png",
                    ThemeFullPack.renderAsset(r, "theme/clock_hand_hour.png", 420, 420, true));
            lock.put("advance/clock_hand_minute.png",
                    ThemeFullPack.renderAsset(r, "theme/clock_hand_minute.png", 420, 420, true));
            lock.put("advance/clock_hand_second.png",
                    ThemeFullPack.renderAsset(r, "theme/clock_hand_second.png", 420, 420, true));
        }
        if (hasCharge) {
            lock.put("advance/lock_charge_icon.png",
                    ThemeFullPack.renderAsset(r, "theme/lock_charge_icon.png", 64, 64, true));
        }
        if (showLockFpIcon) {
            lock.put("advance/fp_icon.png",
                    ThemeFullPack.renderAsset(r, "theme/fp_icon.png", 144, 144, true));
        }
        if (showLockFpRing) {
            lock.put("advance/fp_ring.png",
                    ThemeFullPack.renderAsset(r, "theme/fp_ring.png", 216, 216, true));
        }
        if (hasUnlockInd) {
            lock.put("advance/lock_unlock_indicator_white.png",
                    ThemeFullPack.renderAsset(r, "theme/lock_unlock_indicator_white.png", 160, 48, true));
        }
        ThemeFullPack.putNestedZip(outer, "lockscreen", tempDir, lock, cancelled);
        modules++;

        // 11. com.coloros.calculator
        LinkedHashMap<String, String> calcColors = couiAppColors(m, null, null, null, null);
        calcColors.put("coui_color_primary_orange", accent);
        calcColors.put("coui_color_label_theme_orange", accent);
        calcColors.put("coui_color_container_theme_orange", ThemeFullPack.withAlphaHex(accent, "24"));
        LinkedHashMap<String, byte[]> calc = new LinkedHashMap<>();
        calc.put("assets/colors.xml", resourcesXml(immersiveBools(darkSurface), null, calcColors));
        calc.put("res/drawable-xxhdpi/coui_window_background.9.png", solidWindow9);
        calc.put("res/drawable-xxhdpi/coui_card_background.9.png", card9);
        calc.put("res/drawable-night-xxhdpi/coui_window_background.9.png", dSolidWindow9);
        calc.put("res/drawable-night-xxhdpi/coui_card_background.9.png", dCard9);
        putImgIfPresent(calc, r, "theme/calc_key_num.png", "res/drawable-xxhdpi/calc_key_num.png", 144, 144);
        putImgIfPresent(calc, r, "theme/calc_key_op.png", "res/drawable-xxhdpi/calc_key_op.png", 144, 144);
        putImgIfPresent(calc, r, "theme/calc_key_eq.png", "res/drawable-xxhdpi/calc_key_eq.png", 144, 144);
        ThemeFullPack.putNestedZip(outer, "com.coloros.calculator", tempDir, calc, cancelled);
        modules++;

        // 12. com.coloros.calendar (alias evolution: com.oplus.calendar / com.oneplus.calendar)
        LinkedHashMap<String, String> calColors = couiAppColors(m, null, null, null, null);
        calColors.put("coui_color_primary_red", COLOROS_ERROR_HEX);
        calColors.put("coui_color_label_theme_red", accent);
        calColors.put("coui_color_container_theme_red", ThemeFullPack.withAlphaHex(accent, "24"));
        putSegmentColors(calColors, card, txt);
        LinkedHashMap<String, byte[]> calendar = new LinkedHashMap<>();
        calendar.put("assets/colors.xml", resourcesXml(immersiveBools(darkSurface), null, calColors));
        calendar.put("res/drawable-xxhdpi/coui_alert_dialog_background.9.png", dialogCard9);
        calendar.put("res/drawable-xxhdpi/coui_card_background.9.png", card9);
        calendar.put("res/drawable-night-xxhdpi/coui_alert_dialog_background.9.png", dDialogCard9);
        calendar.put("res/drawable-night-xxhdpi/coui_card_background.9.png", dCard9);
        putImgIfPresent(calendar, r, "theme/widget_calendar_card.png", "res/drawable-xxhdpi/widget_calendar_card.png", 480, 240);
        putImgIfPresent(calendar, r, "theme/indicator_active.png", "res/drawable-xxhdpi/calendar_indicator_active.png", 32, 32);
        putImgIfPresent(calendar, r, "theme/indicator_inactive.png", "res/drawable-xxhdpi/calendar_indicator_inactive.png", 32, 32);
        ThemeFullPack.putNestedZip(outer, "com.coloros.calendar", tempDir, calendar, cancelled);
        modules++;

        // 13. com.coloros.filemanager
        LinkedHashMap<String, String> fmColors = couiAppColors(m, null, null, null, null);
        putSearchColors(fmColors, m);
        putPopupColors(fmColors, card, txt);
        LinkedHashMap<String, byte[]> fm = new LinkedHashMap<>();
        fm.put("assets/colors.xml", resourcesXml(immersiveBools(darkSurface), null, fmColors));
        fm.put("res/drawable-xxhdpi/coui_card_background.9.png", card9);
        fm.put("res/drawable-xxhdpi/coui_list_item_background.9.png", listItem9);
        fm.put("res/drawable-xxhdpi/coui_alert_dialog_background.9.png", dialogCard9);
        fm.put("res/drawable-night-xxhdpi/coui_card_background.9.png", dCard9);
        fm.put("res/drawable-night-xxhdpi/coui_list_item_background.9.png", dListItem9);
        fm.put("res/drawable-night-xxhdpi/coui_alert_dialog_background.9.png", dDialogCard9);
        for (String fmName : FM_ICON_NAMES) {
            putImgIfPresent(fm, r, "theme/fm/" + fmName + ".png", "res/drawable-xxhdpi/fm_category_" + fmName + ".png", 90, 90);
        }
        putImgIfPresent(fm, r, closeSrc, "res/drawable-xxhdpi/fm_dialog_close.png", 72, 72);
        putImgIfPresent(fm, r, "theme/dialog_close_dark.png", "res/drawable-night-xxhdpi/fm_dialog_close.png", 72, 72);
        putImgIfPresent(fm, r, "theme/check_on.png", "res/drawable-xxhdpi/fm_check_on.png", 72, 72);
        putImgIfPresent(fm, r, "theme/check_off.png", "res/drawable-xxhdpi/fm_check_off.png", 72, 72);
        ThemeFullPack.putNestedZip(outer, "com.coloros.filemanager", tempDir, fm, cancelled);
        modules++;

        // 14. com.coloros.note
        LinkedHashMap<String, String> noteColors = couiAppColors(m, null, null, null, null);
        noteColors.put("coui_color_primary_yellow", accent);
        noteColors.put("coui_color_label_theme_yellow", accent);
        noteColors.put("coui_color_container_theme_yellow", ThemeFullPack.withAlphaHex(accent, "24"));
        putSearchColors(noteColors, m);
        LinkedHashMap<String, byte[]> note = new LinkedHashMap<>();
        note.put("assets/colors.xml", resourcesXml(immersiveBools(darkSurface), null, noteColors));
        note.put("res/drawable-xxhdpi/color_tool_tips_background.9.png", tooltipCard9);
        note.put("res/drawable-xxhdpi/coui_card_background.9.png", card9);
        note.put("res/drawable-night-xxhdpi/color_tool_tips_background.9.png", dTooltipCard9);
        note.put("res/drawable-night-xxhdpi/coui_card_background.9.png", dCard9);
        putImgIfPresent(note, r, "theme/notes_paper_bg.png", "res/drawable-xxhdpi/notes_paper_bg.png", 360, 360);
        putImgIfPresent(note, r, "theme/notes_fab_add.png", "res/drawable-xxhdpi/notes_fab_add.png", 128, 128);
        putImgIfPresent(note, r, "theme/notes_fab_add.png", "res/drawable-night-xxhdpi/notes_fab_add.png", 128, 128);
        putImgIfPresent(note, r, "theme/check_on.png", "res/drawable-xxhdpi/notes_check_on.png", 72, 72);
        putImgIfPresent(note, r, "theme/check_off.png", "res/drawable-xxhdpi/notes_check_off.png", 72, 72);
        ThemeFullPack.putNestedZip(outer, "com.coloros.note", tempDir, note, cancelled);
        modules++;

        // 15. com.coloros.weather2 (official ColorOS 16 global module; aliases: weather/oneplus.weather)
        LinkedHashMap<String, String> weatherColors = couiAppColors(m, null, null, null, null);
        putSegmentColors(weatherColors, card, txt);
        weatherColors.put("coui_alert_dialog_background_tint", card);
        LinkedHashMap<String, byte[]> weather = new LinkedHashMap<>();
        weather.put("assets/colors.xml", resourcesXml(immersiveBools(darkSurface), null, weatherColors));
        weather.put("res/drawable-xxhdpi/coui_window_background.9.png", solidWindow9);
        weather.put("res/drawable-xxhdpi/color_tool_tips_background.9.png", tooltipCard9);
        weather.put("res/drawable-night-xxhdpi/coui_window_background.9.png", dSolidWindow9);
        weather.put("res/drawable-night-xxhdpi/color_tool_tips_background.9.png", dTooltipCard9);
        putImgIfPresent(weather, r, "theme/widget_weather_card.png", "res/drawable-xxhdpi/widget_weather_card.png", 480, 240);
        ThemeFullPack.putNestedZip(outer, "com.coloros.weather2", tempDir, weather, cancelled);
        modules++;

        // 16. com.coloros.phonemanager (underlying security framework: com.coloros.safecenter)
        LinkedHashMap<String, String> pmColors = couiAppColors(m, null, null, null, null);
        pmColors.put("coui_color_primary_green", m.dialerCallBtn);
        pmColors.put("coui_color_label_theme_green", m.dialerCallBtn);
        pmColors.put("coui_color_container_theme_green", ThemeFullPack.withAlphaHex(m.dialerCallBtn, "24"));
        LinkedHashMap<String, byte[]> pm = new LinkedHashMap<>();
        pm.put("assets/colors.xml", resourcesXml(immersiveBools(darkSurface), null, pmColors));
        putImgIfPresent(pm, r, "theme/settings/security.png", "res/drawable-xxhdpi/ic_phonemanager_security.png", 96, 96);
        putImgIfPresent(pm, r, "theme/settings/storage.png", "res/drawable-xxhdpi/ic_phonemanager_storage.png", 96, 96);
        putImgIfPresent(pm, r, "theme/settings/battery.png", "res/drawable-xxhdpi/ic_phonemanager_battery.png", 96, 96);
        ThemeFullPack.putNestedZip(outer, "com.coloros.phonemanager", tempDir, pm, cancelled);
        modules++;

        // 17. com.coloros.gallery3d (keep *_sliding_up white untouched for photo viewer legibility)
        LinkedHashMap<String, String> galleryColors = couiAppColors(m, null, null, null, null);
        galleryColors.put("base_toolbar_title_color", txt);
        galleryColors.put("base_toolbar_subtitle_color", txt2);
        putSearchColors(galleryColors, m);
        putPopupColors(galleryColors, card, txt);
        LinkedHashMap<String, byte[]> gallery = new LinkedHashMap<>();
        gallery.put("assets/colors.xml", resourcesXml(immersiveBools(darkSurface), null, galleryColors));
        gallery.put("res/drawable-xxhdpi/coui_card_background.9.png", card9);
        gallery.put("res/drawable-xxhdpi/color_tool_tips_background.9.png", tooltipCard9);
        gallery.put("res/drawable-night-xxhdpi/coui_card_background.9.png", dCard9);
        gallery.put("res/drawable-night-xxhdpi/color_tool_tips_background.9.png", dTooltipCard9);
        putImgIfPresent(gallery, r, "theme/gallery_card_art.webp", "res/drawable-xxhdpi/gallery_card_art.png", 360, 792);
        putImgIfPresent(gallery, r, closeSrc, "res/drawable-xxhdpi/gallery_dialog_close.png", 72, 72);
        putImgIfPresent(gallery, r, "theme/dialog_close_dark.png", "res/drawable-night-xxhdpi/gallery_dialog_close.png", 72, 72);
        putImgIfPresent(gallery, r, "theme/check_on.png", "res/drawable-xxhdpi/gallery_check_on.png", 72, 72);
        putImgIfPresent(gallery, r, "theme/check_off.png", "res/drawable-xxhdpi/gallery_check_off.png", 72, 72);
        ThemeFullPack.putNestedZip(outer, "com.coloros.gallery3d", tempDir, gallery, cancelled);
        modules++;

        // 18. com.oplus.battery
        LinkedHashMap<String, String> battColors = couiAppColors(m, null, null, null, null);
        battColors.put("coui_color_primary_green", m.dialerCallBtn);
        battColors.put("coui_color_label_theme_green", m.dialerCallBtn);
        battColors.put("coui_color_container_theme_green", ThemeFullPack.withAlphaHex(m.dialerCallBtn, "24"));
        LinkedHashMap<String, byte[]> batt = new LinkedHashMap<>();
        batt.put("assets/colors.xml", resourcesXml(immersiveBools(darkSurface), null, battColors));
        putImgIfPresent(batt, r, "theme/settings/battery.png", "res/drawable-xxhdpi/ic_oplus_battery.png", 96, 96);
        putImgIfPresent(batt, r, "theme/lock_charge_icon.png", "res/drawable-xxhdpi/ic_oplus_charge.png", 64, 64);
        ThemeFullPack.putNestedZip(outer, "com.oplus.battery", tempDir, batt, cancelled);
        modules++;

        // 19. com.oplus.notificationmanager
        LinkedHashMap<String, String> notifColors = couiAppColors(m, null, null, null, null);
        putSegmentColors(notifColors, card, txt);
        putDialogColors(notifColors, card, txt, txt2);
        notifColors.put("coui_navigation_default_bg", card);
        notifColors.put("coui_navigation_divider_color", ThemeFullPack.withAlphaHex(txt, "1A"));
        LinkedHashMap<String, byte[]> notif = new LinkedHashMap<>();
        notif.put("assets/colors.xml", resourcesXml(immersiveBools(darkSurface), null, notifColors));
        putImgIfPresent(notif, r, "theme/vol/vol_noti_" + volSfx + ".png", "res/drawable-xxhdpi/ic_notification_bell.png", 84, 84);
        putImgIfPresent(notif, r, "theme/status_silent.png", "res/drawable-xxhdpi/ic_notification_silent.png", 64, 64);
        ThemeFullPack.putNestedZip(outer, "com.oplus.notificationmanager", tempDir, notif, cancelled);
        modules++;

        // 20. com.coloros.soundrecorder
        LinkedHashMap<String, String> recorderColors = couiAppColors(m, null, null, null, null);
        recorderColors.put("coui_color_primary_red", COLOROS_ERROR_HEX);
        recorderColors.put("coui_color_label_theme_red", COLOROS_ERROR_HEX);
        recorderColors.put("coui_color_container_theme_red", ThemeFullPack.withAlphaHex(COLOROS_ERROR_HEX, "24"));
        putSegmentColors(recorderColors, card, txt);
        LinkedHashMap<String, byte[]> recorder = new LinkedHashMap<>();
        recorder.put("assets/colors.xml", resourcesXml(immersiveBools(darkSurface), null, recorderColors));
        recorder.put("res/drawable-xxhdpi/coui_window_background.9.png", solidWindow9);
        recorder.put("res/drawable-xxhdpi/coui_card_background.9.png", card9);
        recorder.put("res/drawable-night-xxhdpi/coui_window_background.9.png", dSolidWindow9);
        recorder.put("res/drawable-night-xxhdpi/coui_card_background.9.png", dCard9);
        putImgIfPresent(recorder, r, "theme/recorder_disc.png", "res/drawable-xxhdpi/recorder_disc.png", 256, 256);
        putImgIfPresent(recorder, r, "theme/recorder_disc.png", "res/drawable-night-xxhdpi/recorder_disc.png", 256, 256);
        putImgIfPresent(recorder, r, "theme/recorder_btn_rec.png", "res/drawable-xxhdpi/recorder_btn_rec.png", 144, 144);
        putImgIfPresent(recorder, r, "theme/recorder_btn_rec.png", "res/drawable-night-xxhdpi/recorder_btn_rec.png", 144, 144);
        ThemeFullPack.putNestedZip(outer, "com.coloros.soundrecorder", tempDir, recorder, cancelled);
        modules++;

        // 21. com.heytap.music
        LinkedHashMap<String, String> musicColors = couiAppColors(m, null, null, null, null);
        putSearchColors(musicColors, m);
        putPopupColors(musicColors, card, txt);
        LinkedHashMap<String, byte[]> music = new LinkedHashMap<>();
        music.put("assets/colors.xml", resourcesXml(immersiveBools(darkSurface), null, musicColors));
        music.put("res/drawable-xxhdpi/coui_window_background.9.png", solidWindow9);
        music.put("res/drawable-xxhdpi/coui_card_background.9.png", card9);
        music.put("res/drawable-xxhdpi/color_tool_tips_background.9.png", tooltipCard9);
        music.put("res/drawable-night-xxhdpi/coui_window_background.9.png", dSolidWindow9);
        music.put("res/drawable-night-xxhdpi/coui_card_background.9.png", dCard9);
        music.put("res/drawable-night-xxhdpi/color_tool_tips_background.9.png", dTooltipCard9);
        putImgIfPresent(music, r, "theme/music_disc.png", "res/drawable-xxhdpi/music_disc.png", 256, 256);
        putImgIfPresent(music, r, "theme/music_disc.png", "res/drawable-night-xxhdpi/music_disc.png", 256, 256);
        putImgIfPresent(music, r, "theme/widget_music_card.png", "res/drawable-xxhdpi/widget_music_card.png", 480, 240);
        putImgIfPresent(music, r, "theme/media_player_bg.png", "res/drawable-xxhdpi/media_player_bg.png", 540, 240);
        ThemeFullPack.putNestedZip(outer, "com.heytap.music", tempDir, music, cancelled);
        modules++;

        // 22. com.heytap.browser
        LinkedHashMap<String, String> browserColors = couiAppColors(m, null, null, null, null);
        putSearchColors(browserColors, m);
        putPopupColors(browserColors, card, txt);
        putDialogColors(browserColors, card, txt, txt2);
        LinkedHashMap<String, byte[]> browser = new LinkedHashMap<>();
        browser.put("assets/colors.xml", resourcesXml(immersiveBools(darkSurface), null, browserColors));
        browser.put("res/drawable-xxhdpi/coui_window_background.9.png", solidWindow9);
        browser.put("res/drawable-xxhdpi/coui_card_background.9.png", card9);
        browser.put("res/drawable-xxhdpi/coui_search_view_bg.9.png", searchPill9);
        browser.put("res/drawable-night-xxhdpi/coui_window_background.9.png", dSolidWindow9);
        browser.put("res/drawable-night-xxhdpi/coui_card_background.9.png", dCard9);
        browser.put("res/drawable-night-xxhdpi/coui_search_view_bg.9.png", dSearchPill9);
        putImgIfPresent(browser, r, "theme/browser_bar_bg.png", "res/drawable-xxhdpi/browser_bar_bg.png", 480, 96);
        putImgIfPresent(browser, r, closeSrc, "res/drawable-xxhdpi/browser_dialog_close.png", 72, 72);
        putImgIfPresent(browser, r, "theme/dialog_close_dark.png", "res/drawable-night-xxhdpi/browser_dialog_close.png", 72, 72);
        ThemeFullPack.putNestedZip(outer, "com.heytap.browser", tempDir, browser, cancelled);
        modules++;

        // 23. com.coloros.compass2
        LinkedHashMap<String, String> compassColors = couiAppColors(m, null, null, null, null);
        putSegmentColors(compassColors, card, txt);
        LinkedHashMap<String, byte[]> compass = new LinkedHashMap<>();
        compass.put("assets/colors.xml", resourcesXml(immersiveBools(darkSurface), null, compassColors));
        compass.put("res/drawable-xxhdpi/coui_window_background.9.png", solidWindow9);
        compass.put("res/drawable-xxhdpi/coui_card_background.9.png", card9);
        compass.put("res/drawable-night-xxhdpi/coui_window_background.9.png", dSolidWindow9);
        compass.put("res/drawable-night-xxhdpi/coui_card_background.9.png", dCard9);
        putImgIfPresent(compass, r, "theme/compass_dial.png", "res/drawable-xxhdpi/compass_dial.png", 360, 360);
        putImgIfPresent(compass, r, "theme/compass_dial.png", "res/drawable-night-xxhdpi/compass_dial.png", 360, 360);
        putImgIfPresent(compass, r, "theme/compass_needle.png", "res/drawable-xxhdpi/compass_needle.png", 360, 360);
        putImgIfPresent(compass, r, "theme/compass_needle.png", "res/drawable-night-xxhdpi/compass_needle.png", 360, 360);
        ThemeFullPack.putNestedZip(outer, "com.coloros.compass2", tempDir, compass, cancelled);
        modules++;

        return modules;
    }
}
