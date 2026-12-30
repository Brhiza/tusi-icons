package iconkit;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Official Huawei HarmonyOS/EMUI 12.0+ (.hwt) and Honor MagicOS 8–11 (.hnt) theme module writers.
 * Byte-for-byte mirror of framework/theme_full_huawei_honor.py.
 * Derived strictly from official Theme Studio 11.0.20.310 (hwt-template/12.0/spec.json)
 * and HnThemeEditor 2.6.0 (hnt-template/8.1/spec-hn.json) + MagicOS 10/11 translucency & control-center specs.
 * All .9.png outputs use compiled binary npTc chunks matching official editor exports.
 */
final class ThemeFullHuaweiHonor {
    private static final String HW_RED = "#FFE84026";
    private static final String HW_GREEN = "#FF64BB5C";
    private static final String HN_RED = "#FFFA2A2D";
    private static final String HN_GREEN = "#FF41BA41";
    private static final String TRANSPARENT = "#00000000";
    private static final String HN_STEP_ORANGE = "#FFFF6C0B";
    private static final String HN_STEP_ORANGE_END = "#FFFF450B";
    private static final String HN_CALORIE_AMBER = "#FFFFB414";
    private static final String HN_CALORIE_AMBER_END = "#FFFF9500";
    private static final String HN_STRENGTH_BLUE = "#FF2F95FF";
    private static final String HN_STRENGTH_BLUE_END = "#FF1459FF";

    private static final String[] HN_SUBTAB_EXTRAS = {
            "hwsubtab_emui_subtab_text_off",
            "hwsubtab_emui_subtab_text_on",
    };
    private static final String[] HN_SYSUI_HNEXT_EXTRAS = {
            "hwsubtab_emui_subtab_text_off",
            "hwsubtab_emui_subtab_text_on",
            "magic_activated",
            "magic_card_bg",
            "magic_clickeffic_default_color",
            "magic_color_primary",
            "magic_color_quaternary",
            "magic_color_text_primary",
            "magic_color_text_secondary",
            "magic_color_text_tertiary",
    };
    private static final String[] HN_LAUNCHER_HNEXT_EXTRAS = {
            "hwsubtab_emui_subtab_text_off",
            "hwsubtab_emui_subtab_text_on",
            "magic_color_quaternary",
    };
    private static final String[] HN_MMS_HNEXT_EXTRAS = {
            "hwsubtab_emui_subtab_text_off",
            "hwsubtab_emui_subtab_text_on",
            "magic_color_text_primary",
            "magic_color_text_secondary",
    };
    private static final String[] FM_CATEGORIES = {
            "backup", "doc", "download", "folder", "local", "pdf",
            "qq", "recorder", "screenshot", "txt", "wechat", "xls",
    };
    private static final String[] DIAL_TABS = {
            "collect_nor", "collect_sel", "contact_nor",
            "contact_sel", "dialer_nor", "dialer_sel",
    };
    private static final String[][] VOL_ICON_MAP = {
            {"media", "ic_volume_media.png"},
            {"media_mute", "ic_volume_media_mute.png"},
            {"ring", "ic_volume_ringer.png"},
            {"clock", "ic_volume_alarm.png"},
            {"noti", "ic_volume_notification.png"},
    };
    private static final String[] POWER_ICON_KEYS = {"reboot", "shutdown", "sos", "update"};
    private static final String[] DIAL_NUM_KEYS = {"0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "star", "pound"};

    private static void putImgIfPresent(LinkedHashMap<String, byte[]> files, ThemeArchive.Renderer r,
                                        String srcRel, String dstPath, int w, int h) throws IOException {
        if (ThemeFullPack.hasAsset(r, srcRel)) {
            files.put(dstPath, ThemeFullPack.renderAsset(r, srcRel, w, h, true));
        }
    }

    private static void putDayNightImg(LinkedHashMap<String, byte[]> files, ThemeArchive.Renderer r,
                                       String srcRel, String name, int w, int h) throws IOException {
        if (ThemeFullPack.hasAsset(r, srcRel)) {
            byte[] data = ThemeFullPack.renderAsset(r, srcRel, w, h, true);
            files.put("res/drawable-xxhdpi/" + name, data);
            files.put("res/drawable-night-xxhdpi/" + name, data);
        }
    }

    private static void putCard9Pair(LinkedHashMap<String, byte[]> files, String name, int w, int h,
                                     String cardL, String borderL, String cardD, String borderD,
                                     int radius, String var, int padX, int padY) {
        files.put("res/drawable-xxhdpi/" + name,
                ThemeFullPack.renderCardNinePatchPair(w, h, cardL, borderL, radius, var, 2, padX, padY)[1]);
        files.put("res/drawable-night-xxhdpi/" + name,
                ThemeFullPack.renderCardNinePatchPair(w, h, cardD, borderD, radius, var, 2, padX, padY)[1]);
    }

    private ThemeFullHuaweiHonor() {}

    private static void requirePut(ThemeZip z, String path, byte[] data, boolean compress) throws IOException {
        if (!z.putBytes(path, data, compress)) {
            throw new IOException("主题包容量已达厂商上限，无法写入文件：" + path);
        }
    }

    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static String hwUnlockXml(String displayName) {
        String titleCn = ThemeFullPack.xmlEsc(displayName != null ? displayName : "吐司主题");
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<HWTheme>\n"
                + "  <item style=\"slide\"/>\n"
                + "  <item package=\"com.huawei.ucdlockscreen\"/>\n"
                + "  <item dynamicPath=\"lockscreen\"/>\n"
                + "  <item minversion=\"2.0.24\"/>\n"
                + "  <item title-cn=\"" + titleCn + "\"/>\n"
                + "  <item title=\"Toast Themes\"/>\n"
                + "  <item maxHeight=\"2160\"/>\n"
                + "  <item baseVersion=\"6.0\"/>\n"
                + "  <item engineType=\"HWThemeEngine\"/>\n"
                + "  <item supportChargingAnim=\"false\"/>\n"
                + "</HWTheme>\n";
    }

    private static String hnUnlockXml() {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<HnTheme>\n"
                + "  <item style=\"slide\"/>\n"
                + "  <item package=\"com.hihonor.android.thememanager\"/>\n"
                + "  <item dynamicPath=\"lockscreen\"/>\n"
                + "  <item minversion=\"3.0.0\"/>\n"
                + "  <item maxHeight=\"2160\"/>\n"
                + "  <ScreenGesture type=\"swipe\" required=\"true\" directions=\"left\"/>\n"
                + "  <UseSysSmallTool required=\"true\"/>\n"
                + "</HnTheme>\n";
    }

    private static String hwHnLockscreenXml(ThemeArchive.FullThemeMeta m, boolean hasFrame,
                                            boolean hasBadge, boolean hasCharge, boolean hasDial) {
        int clockY = (int) Math.round(2160.0 * m.clockYRatio);
        int midY = clockY - 24;
        int dateY = clockY + 84;
        int cSize = m.clockSize;
        int numGap = Math.max(24, cSize / 4);
        String colon = ThemeFullPack.mamlColonNodes(540, midY, cSize, m.clockColor, m.styleVariant);
        int dialY = 310;
        int pillRad = Math.max(14, Math.min(54, m.pillRadius));
        int haloRad = Math.max(18, Math.min(62, pillRad + 8));
        String hint66 = ThemeFullPack.withAlphaHex(m.hintColor, "66");
        String hint40 = ThemeFullPack.withAlphaHex(m.hintColor, "40");
        String frameNode = hasFrame
                ? "    <Image x=\"540\" y=\"" + clockY + "\" w=\"640\" h=\"260\" align=\"center\" alignV=\"center\" src=\"lock_clock_frame.png\"/>\n"
                : "    <Rectangle x=\"540\" y=\"" + clockY + "\" w=\"640\" h=\"260\" cornerRadius=\"36,36\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + m.pillBorder + "\" weight=\"2\"/>\n";
        String mode2Body;
        if (hasDial) {
            mode2Body = "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" src=\"clock_dial_day.png\"/>\n"
                    + "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" pivotX=\"210\" pivotY=\"210\" rotation=\"(#hour12*30)+(#minute*0.5)\" src=\"clock_hand_hour.png\"/>\n"
                    + "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" pivotX=\"210\" pivotY=\"210\" rotation=\"#minute*6\" src=\"clock_hand_minute.png\"/>\n"
                    + "    <Image x=\"330\" y=\"" + dialY + "\" w=\"420\" h=\"420\" pivotX=\"210\" pivotY=\"210\" rotation=\"#second*6\" src=\"clock_hand_second.png\"/>\n"
                    + "    <DateTime x=\"540\" y=\"" + (dialY + 474) + "\" align=\"center\" alignV=\"center\" size=\"" + m.dateSize + "\" color=\"" + m.dateColor + "\" format=\"M月d日 EEEE\"/>\n";
        } else {
            mode2Body = "    <Rectangle x=\"540\" y=\"" + clockY + "\" w=\"640\" h=\"260\" cornerRadius=\"36,36\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + m.pillBorder + "\" weight=\"2\"/>\n"
                    + "    <DateTime x=\"" + (540 - numGap) + "\" y=\"" + midY + "\" align=\"right\" alignV=\"center\" size=\"" + cSize + "\" color=\"" + m.clockColor + "\" format=\"HH\"/>\n"
                    + colon
                    + "    <DateTime x=\"" + (540 + numGap) + "\" y=\"" + midY + "\" align=\"left\" alignV=\"center\" size=\"" + cSize + "\" color=\"" + m.clockColor + "\" format=\"mm\"/>\n"
                    + "    <DateTime x=\"540\" y=\"" + dateY + "\" align=\"center\" alignV=\"center\" size=\"" + m.dateSize + "\" color=\"" + m.dateColor + "\" format=\"M月d日 EEEE\"/>\n";
        }
        int dotY = clockY + 392;
        int[] dotXs = {516, 540, 564};
        StringBuilder dots = new StringBuilder();
        for (int i = 0; i < dotXs.length; i++) {
            dots.append("  <Rectangle x=\"").append(dotXs[i]).append("\" y=\"").append(dotY)
                    .append("\" w=\"12\" h=\"12\" cornerRadius=\"6,6\" align=\"center\" alignV=\"center\" fillColor=\"")
                    .append(hint66).append("\" visibility=\"ne(#clock_mode,").append(i).append(")\"/>\n");
            dots.append("  <Rectangle x=\"").append(dotXs[i]).append("\" y=\"").append(dotY)
                    .append("\" w=\"12\" h=\"12\" cornerRadius=\"6,6\" align=\"center\" alignV=\"center\" fillColor=\"")
                    .append(m.accent).append("\" visibility=\"eq(#clock_mode,").append(i).append(")\"/>\n");
        }
        String badgeNode = hasBadge
                ? "  <Image x=\"540\" y=\"" + (clockY - 178) + "\" w=\"92\" h=\"92\" align=\"center\" alignV=\"center\" src=\"lock_badge.png\"/>\n"
                : "";
        String chargeHead = hasCharge
                ? "    <Image x=\"312\" y=\"#screen_height-354\" w=\"44\" h=\"44\" align=\"center\" alignV=\"center\" src=\"lock_charge_icon.png\"/>\n"
                        + "    <Text x=\"352\" y=\"#screen_height-354\" align=\"left\" alignV=\"center\" size=\"28\" color=\"" + m.clockColor + "\" format=\"正在充电  %d%%\" paras=\"#battery_level\"/>\n"
                : "    <Text x=\"540\" y=\"#screen_height-354\" align=\"center\" alignV=\"center\" size=\"28\" color=\"" + m.clockColor + "\" format=\"正在充电  %d%%\" paras=\"#battery_level\"/>\n";
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<Lockscreen displayDesktop=\"true\" frameRate=\"60\" screenWidth=\"1080\" version=\"1\" vibrate=\"false\">\n"
                + "  <Var name=\"clock_mode\" expression=\"0\"/>\n"
                + "  <Var name=\"drawer_open\" expression=\"0\"/>\n"
                + "  <Var name=\"displayName\" expression=\"'" + ThemeFullPack.xmlEsc(m.displayName) + "'\" type=\"string\"/>\n"
                + "  <Image x=\"0\" y=\"0\" w=\"1080\" h=\"#screen_height\" src=\"lock_bg.jpg\"/>\n"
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
                + mode2Body
                + "  </Group>\n"
                + "  <Button x=\"220\" y=\"" + (clockY - 120) + "\" w=\"640\" h=\"460\">\n"
                + "    <Triggers><Trigger action=\"up\"><VariableCommand name=\"clock_mode\" expression=\"(#clock_mode+1)%3\"/></Trigger></Triggers>\n"
                + "  </Button>\n"
                + dots
                + badgeNode
                + "  <Button x=\"470\" y=\"" + (clockY - 248) + "\" w=\"140\" h=\"140\">\n"
                + "    <Triggers><Trigger action=\"up\"><VariableCommand name=\"drawer_open\" expression=\"1-#drawer_open\"/></Trigger></Triggers>\n"
                + "  </Button>\n"
                + "  <Group visibility=\"eq(#drawer_open,1)\">\n"
                + "    <Rectangle x=\"540\" y=\"" + (clockY + 464) + "\" w=\"620\" h=\"88\" cornerRadius=\"44,44\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + m.pillBorder + "\" weight=\"2\"/>\n"
                + "    <Text x=\"540\" y=\"" + (clockY + 464) + "\" align=\"center\" alignV=\"center\" size=\"28\" color=\"" + m.clockColor + "\" format=\"电量 %d%%  ·  %s\" paras=\"#battery_level,@displayName\"/>\n"
                + "  </Group>\n"
                + "  <Group visibility=\"eq(#battery_state,1)+eq(#battery_state,3)\">\n"
                + "    <Rectangle x=\"540\" y=\"#screen_height-340\" w=\"576\" h=\"124\" cornerRadius=\"" + haloRad + "," + haloRad + "\" align=\"center\" alignV=\"center\" fillColor=\"" + m.accent + "\">\n"
                + "      <AlphaAnimation>\n"
                + "        <Alpha a=\"20\" time=\"0\"/>\n"
                + "        <Alpha a=\"64\" time=\"1200\"/>\n"
                + "        <Alpha a=\"20\" time=\"2400\"/>\n"
                + "      </AlphaAnimation>\n"
                + "    </Rectangle>\n"
                + "    <Rectangle x=\"540\" y=\"#screen_height-340\" w=\"560\" h=\"108\" cornerRadius=\"" + pillRad + "," + pillRad + "\" align=\"center\" alignV=\"center\" fillColor=\"" + m.pillFill + "\" strokeColor=\"" + m.pillBorder + "\" weight=\"2\"/>\n"
                + chargeHead
                + "    <Rectangle x=\"300\" y=\"#screen_height-312\" w=\"480\" h=\"10\" cornerRadius=\"5,5\" fillColor=\"" + hint40 + "\"/>\n"
                + "    <Rectangle x=\"300\" y=\"#screen_height-312\" w=\"min(max(#battery_level,0),100)*4.8\" h=\"10\" cornerRadius=\"5,5\" fillColor=\"" + m.accent + "\">\n"
                + "      <AlphaAnimation>\n"
                + "        <Alpha a=\"198\" time=\"0\"/>\n"
                + "        <Alpha a=\"255\" time=\"1200\"/>\n"
                + "        <Alpha a=\"198\" time=\"2400\"/>\n"
                + "      </AlphaAnimation>\n"
                + "    </Rectangle>\n"
                + "  </Group>\n"
                + "  <Text x=\"540\" y=\"#screen_height-180\" align=\"center\" alignV=\"center\" size=\"28\" color=\"" + m.hintColor + "\" text=\"" + ThemeFullPack.xmlEsc(m.unlockHint) + "\"/>\n"
                + "  <Unlocker name=\"unlocker\" bounceInitSpeed=\"2000\">\n"
                + "    <StartPoint x=\"140\" y=\"#screen_height-380\" w=\"800\" h=\"340\"/>\n"
                + "    <EndPoint x=\"140\" y=\"#screen_height-820\" w=\"800\" h=\"240\"/>\n"
                + "  </Unlocker>\n"
                + "</Lockscreen>\n";
    }

    private static void writeDynamicUnlock(ThemeArchive.Renderer r, ThemeZip outer, ThemeArchive.FullThemeMeta m,
                                           byte[] lockWall, String unlockXml) throws IOException {
        boolean hasFrame = ThemeFullPack.hasAsset(r, "theme/lock_clock_frame.png");
        boolean hasBadge = ThemeFullPack.hasAsset(r, "theme/lock_badge.png");
        boolean hasCharge = ThemeFullPack.hasAsset(r, "theme/lock_charge_icon.png");
        String[] dialKeys = {
                "theme/clock_dial_day.png",
                "theme/clock_hand_hour.png",
                "theme/clock_hand_minute.png",
                "theme/clock_hand_second.png"
        };
        boolean hasDial = true;
        for (String k : dialKeys) {
            if (!ThemeFullPack.hasAsset(r, k)) {
                hasDial = false;
                break;
            }
        }
        requirePut(outer, "unlock/theme.xml", utf8(unlockXml), true);
        requirePut(outer, "unlock/lockscreen/manifest.xml",
                utf8(hwHnLockscreenXml(m, hasFrame, hasBadge, hasCharge, hasDial)), true);
        requirePut(outer, "unlock/lockscreen/lock_bg.jpg", lockWall, false);
        if (hasFrame) {
            requirePut(outer, "unlock/lockscreen/lock_clock_frame.png",
                    ThemeFullPack.renderAsset(r, "theme/lock_clock_frame.png", 640, 260, true), false);
        }
        if (hasBadge) {
            requirePut(outer, "unlock/lockscreen/lock_badge.png",
                    ThemeFullPack.renderAsset(r, "theme/lock_badge.png", 92, 92, true), false);
        }
        if (hasCharge) {
            requirePut(outer, "unlock/lockscreen/lock_charge_icon.png",
                    ThemeFullPack.renderAsset(r, "theme/lock_charge_icon.png", 64, 64, true), false);
        }
        if (hasDial) {
            for (String k : dialKeys) {
                String name = k.substring(k.lastIndexOf('/') + 1);
                requirePut(outer, "unlock/lockscreen/" + name, ThemeFullPack.renderAsset(r, k, 420, 420, true), false);
            }
        }
    }

    private static LinkedHashMap<String, String> hwFrameworkColors(ThemeArchive.FullThemeMeta m) {
        String acc = m.accent;
        String bg = m.surfaceLight;
        String card = m.surfaceCardLight;
        String subbg = ThemeFullPack.blendHex(bg, m.textPrimaryLight, 0.04);
        String pri = m.textPrimaryLight;
        String sec = m.textSecondaryLight;
        String inv = m.surfaceCardLight;
        String toolbarBg = ThemeFullPack.withAlphaHex(card, "F2");
        String appbarE6 = ThemeFullPack.withAlphaHex(card, "E6");
        String barBlur = ThemeFullPack.withAlphaHex(m.surfaceDark, "FE");
        String barBlurLight = ThemeFullPack.withAlphaHex(card, "FE");
        String ctlNorm = ThemeFullPack.withAlphaHex(pri, "19");
        String ctlHover = ThemeFullPack.withAlphaHex(pri, "0C");
        String divH = ThemeFullPack.withAlphaHex(pri, "33");
        String divSub = ThemeFullPack.withAlphaHex(pri, "08");
        String iconE5 = ThemeFullPack.withAlphaHex(pri, "E5");
        String hint99 = ThemeFullPack.withAlphaHex(pri, "99");
        String edge66 = ThemeFullPack.withAlphaHex(pri, "66");
        String icon4D = ThemeFullPack.withAlphaHex(pri, "4D");
        String icon3F = ThemeFullPack.withAlphaHex(pri, "3F");
        String icon33 = ThemeFullPack.withAlphaHex(pri, "33");
        String white33 = ThemeFullPack.withAlphaHex(card, "33");
        String dis0E = ThemeFullPack.withAlphaHex(pri, "0E");
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("emui_appbar_bg", card);
        c.put("emui_appbar_subbg", subbg);
        c.put("emui_appbar_bg_blur", barBlur);
        c.put("hwtoolbar_background", appbarE6);
        c.put("emui_toolbar_bg", toolbarBg);
        c.put("emui_toolbar_subbg", subbg);
        c.put("emui_toolbar_bg_blur", barBlur);
        c.put("emui_bottombar_bg", toolbarBg);
        c.put("emui_bottombar_bg_blur", barBlurLight);
        c.put("emui_navigationbar_bg", ThemeFullPack.withAlphaHex(card, "F2"));
        c.put("emui_navigationbar_bg_blur", barBlur);
        c.put("navigationbar_emui_light", ThemeFullPack.withAlphaHex(card, "F2"));
        c.put("emui_subtab_bg", appbarE6);
        c.put("emui_subtab_bg_blur", barBlur);
        c.put("emui_color_tips_bg", ThemeFullPack.blendHex(m.surfaceDark, card, 0.25));
        c.put("emui_color_bg", bg);
        c.put("emui_control_normal", ctlNorm);
        c.put("emui_control_hover", ctlHover);
        c.put("emui_button_default", ctlHover);
        c.put("emui_inputbox_bg", card);
        c.put("emui_inputbox_subbg", ctlHover);
        c.put("emui_card_panel_bg", ThemeFullPack.withAlphaHex(subbg, "33"));
        c.put("emui_card_bg", card);
        c.put("emui_bottomsheet_bg", subbg);
        c.put("emui_color_divider_horizontal", divH);
        c.put("emui_color_connected", HW_GREEN);
        c.put("emui_accent", acc);
        c.put("editor_cursor_light", acc);
        c.put("editor_drag_ball_outside_light", acc);
        c.put("editor_drag_bar_light", acc);
        c.put("emui_functional_blue", acc);
        c.put("emui_switch_bg_on", acc);
        c.put("hwsubtab_emui_subtab_text_on", acc);
        c.put("emui_subtab_text_on", acc);
        c.put("hwsubtab_indicator_color", acc);
        c.put("emui_subtab_line_on", acc);
        c.put("emui_bottombar_icon_on", acc);
        c.put("emui_bottombar_icon_on_auxcolor_01", ThemeFullPack.withAlphaHex(card, "CC"));
        c.put("emui_bottombar_icon_on_auxcolor_02", ThemeFullPack.withAlphaHex(acc, "99"));
        c.put("emui_bottombar_text_on", acc);
        c.put("emui_control_focused_outline", acc);
        c.put("emui_badge_red", HW_RED);
        c.put("emui_functional_red", HW_RED);
        c.put("emui_color_progress", sec);
        c.put("emui_progress", sec);
        c.put("emui_primary", pri);
        c.put("emui_spinner_icon", iconE5);
        c.put("emui_color_spinner_icon", iconE5);
        c.put("emui_text_primary", pri);
        c.put("emui_appbar_icon", iconE5);
        c.put("emui_appbar_icon_pressed", iconE5);
        c.put("emui_appbar_title", iconE5);
        c.put("emui_toolbar_icon", iconE5);
        c.put("emui_toolbar_icon_actived", acc);
        c.put("emui_toolbar_icon_pressed", iconE5);
        c.put("emui_toolbar_text", iconE5);
        c.put("emui_toolbar_text_actived", acc);
        c.put("emui_toolbar_text_pressed", iconE5);
        c.put("hwsubtab_emui_subtab_text_off", hint99);
        c.put("emui_subtab_text_off", inv);
        c.put("emui_bottombar_icon_off", icon33);
        c.put("emui_bottombar_icon_off_auxcolor_01", icon3F);
        c.put("emui_bottombar_icon_off_auxcolor_02", edge66);
        c.put("emui_bottombar_text_off", hint99);
        c.put("emui_text_hint", hint99);
        c.put("emui_icon_tertiary", icon4D);
        c.put("emui_secondary", hint99);
        c.put("emui_appbar_subtitle", hint99);
        c.put("emui_fastscroll_lable_bg", ThemeFullPack.blendHex(bg, pri, 0.09));
        c.put("emui_color_subbg", subbg);
        c.put("emui_switch_bg_off", white33);
        c.put("switch_track_off_bg_emui", white33);
        c.put("switch_off_disable_emui", dis0E);
        c.put("emui_checkbox_boxedge", edge66);
        c.put("emui_switch_outline_off", edge66);
        c.put("emui_white_bg", white33);
        c.put("emui_dialog_bg_blur", ThemeFullPack.withAlphaHex(subbg, "B8"));
        c.put("emui_dialog_bg", card);
        c.put("emui_toast_bg", ThemeFullPack.blendHex(m.surfaceDark, card, 0.25));
        c.put("emui_color_subheader_divider", divSub);
        c.put("clickeffic_default_color_emui", ctlNorm);
        c.put("emui_color_fg", icon33);
        c.put("emui_color_fg_inverse", inv);
        c.put("emui_color_gray_10", ThemeFullPack.blendHex(m.surfaceDark, card, 0.06));
        c.put("emui_color_gray_7", sec);
        c.put("emui_text_primary_inverse", inv);
        c.put("emui_primary_inverse", inv);
        return c;
    }

    private static LinkedHashMap<String, String> hwSysuiColors(ThemeArchive.FullThemeMeta m) {
        String acc = m.accent;
        String card = m.surfaceCardLight;
        String pri = m.textPrimaryLight;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("qs_customize_background_color1", ThemeFullPack.withAlphaHex(card, "99"));
        c.put("ripple_drawable_dark_color", ThemeFullPack.withAlphaHex(pri, "19"));
        c.put("notification_button_pressed_bg_color", ThemeFullPack.withAlphaHex(pri, "19"));
        c.put("notification_background_color_without_alpha", card);
        c.put("edit_line_color", ThemeFullPack.withAlphaHex(pri, "33"));
        c.put("qs_tile_tint_on", m.qsIconActive);
        c.put("emui_control_normal", ThemeFullPack.withAlphaHex(pri, "19"));
        c.put("emui_accent", acc);
        c.put("volume_image_color", acc);
        c.put("volume_progress_back_color", ThemeFullPack.withAlphaHex(pri, "19"));
        c.put("volume_background_color", ThemeFullPack.withAlphaHex(card, "B8"));
        c.put("volume_background_lower_color", ThemeFullPack.withAlphaHex(card, "F2"));
        c.put("volume_unfocus", ThemeFullPack.withAlphaHex(pri, "61"));
        c.put("volume_line_color", ThemeFullPack.withAlphaHex(pri, "61"));
        return c;
    }

    private static boolean isDarkArgbHex(String hex) {
        if (hex == null) return false;
        String h = hex.startsWith("#") ? hex.substring(1) : hex;
        if (h.length() == 8) h = h.substring(2);
        if (h.length() != 6) return false;
        try {
            int r = Integer.parseInt(h.substring(0, 2), 16);
            int g = Integer.parseInt(h.substring(2, 4), 16);
            int b = Integer.parseInt(h.substring(4, 6), 16);
            return (0.2126 * r + 0.7152 * g + 0.0722 * b) <= 90.0;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private static LinkedHashMap<String, String> hwLauncherColors(ThemeArchive.FullThemeMeta m,
                                                                  ThemeArchive.DynamicMeta dynMeta) {
        String acc = m.accent;
        String card = m.surfaceCardLight;
        String pri = m.textPrimaryLight;
        String calDate = (dynMeta != null && dynMeta.calendarDateColor != null && !dynMeta.calendarDateColor.isEmpty())
                ? dynMeta.calendarDateColor : pri;
        String calWeek = (dynMeta != null && dynMeta.calendarWeekdayColor != null && !dynMeta.calendarWeekdayColor.isEmpty())
                ? dynMeta.calendarWeekdayColor : acc;
        String calShadow = (dynMeta != null && dynMeta.calendarShadowColor != null && !dynMeta.calendarShadowColor.isEmpty())
                ? dynMeta.calendarShadowColor : TRANSPARENT;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("folder_background_simple", card);
        c.put("workspace_app_text_color", "#FFFFFFFF");
        c.put("folder_app_text_color", m.folderTextLight);
        c.put("widget_text_color", "#FFFFFFFF");
        c.put("calendar_dynamic_date", calDate);
        c.put("calendar_dynamic", calWeek);
        c.put("calendar_dynamic_shadow", calShadow);
        c.put("clock_dynamic_icon_color", pri);
        c.put("alphaindexer_pop_text_color", pri);
        c.put("ic_home_checkbox_off_center_color", card);
        c.put("ic_home_checkbox_off_rim_color", pri);
        c.put("drawer_select_letter", acc);
        c.put("emui_card_panel_bg", ThemeFullPack.withAlphaHex(ThemeFullPack.blendHex(m.surfaceLight, pri, 0.08), "33"));
        return c;
    }

    private static LinkedHashMap<String, String> hwContactsColors(ThemeArchive.FullThemeMeta m) {
        String acc = m.accent;
        String accP = m.accentPressed;
        String card = m.surfaceCardLight;
        String pri = m.textPrimaryLight;
        String call = m.dialerCallBtn;
        String callSh = ThemeFullPack.withAlphaHex(call, "4D");
        String accSh = ThemeFullPack.withAlphaHex(acc, "4D");
        String toolbarBg = ThemeFullPack.withAlphaHex(card, "F2");
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("emui_toolbar_bg", toolbarBg);
        c.put("emui_toolbar_bg_blur", ThemeFullPack.withAlphaHex(m.surfaceDark, "FE"));
        c.put("hwfab_bg", acc);
        c.put("emui_fab_bg_normal", acc);
        c.put("hwfab_pressed", accP);
        c.put("emui_fab_bg_pressed", accP);
        c.put("hwfab_shadow_start", accSh);
        c.put("emui_fab_shadow_start", accSh);
        c.put("hwfab_shadow_end", accSh);
        c.put("emui_fab_shadow_end", accSh);
        c.put("dial_fab_backgrounp", call);
        c.put("dial_fab_backgrounp_pressed", ThemeFullPack.blendHex(call, "#FF000000", 0.14));
        c.put("dial_fab_backgrounp_focue", call);
        c.put("dial_hwfab_shadow_start", callSh);
        c.put("dial_hwfab_shadow_end", callSh);
        c.put("hwfab_icon_start", "#FFFFFFFF");
        c.put("emui_fab_icon_start", "#FFFFFFFF");
        c.put("hwfab_icon_end", "#FFFFFFFF");
        c.put("emui_fab_icon_end", "#FFFFFFFF");
        c.put("contact_svg_icon_base_green_color_a", call);
        c.put("contact_svg_icon_base_grey_color_c", ThemeFullPack.blendHex(m.surfaceLight, pri, 0.16));
        c.put("bottom_tab_bg", toolbarBg);
        c.put("tips_and_divider_color", ThemeFullPack.withAlphaHex(pri, "0C"));
        c.put("hwsubtab_emui_color_bg", ThemeFullPack.withAlphaHex(card, "00"));
        c.put("editor_default_avatar_element_icon", ThemeFullPack.withAlphaHex(card, "E5"));
        c.put("hwsubtab_emui_subtab_text_on", acc);
        c.put("hwsubtab_indicator_color", acc);
        c.put("hwsubtab_emui_subtab_text_off", ThemeFullPack.withAlphaHex(pri, "99"));
        c.put("background_change", "#00000002");
        c.put("hicall_recent_call_type_image", ThemeFullPack.withAlphaHex(card, "66"));
        c.put("hwdotspageindicator_emui_gray_3", ThemeFullPack.withAlphaHex(pri, "99"));
        c.put("emui_accent", acc);
        c.put("emui_functional_blue", acc);
        c.put("emui_text_primary", pri);
        c.put("familyname_overlay_list_divider", ThemeFullPack.withAlphaHex(pri, "33"));
        c.put("divider_color", ThemeFullPack.withAlphaHex(pri, "33"));
        c.put("contacts_header_background", TRANSPARENT);
        return c;
    }

    private static LinkedHashMap<String, String> hwMmsColors(ThemeArchive.FullThemeMeta m) {
        String acc = m.accent;
        String card = m.surfaceCardLight;
        String pri = m.textPrimaryLight;
        String outBg = m.mmsBubbleOut;
        String outTxt = m.mmsBubbleOutText;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("fab_new_message_bg_press", ThemeFullPack.withAlphaHex(pri, "19"));
        c.put("color_gray_one", ThemeFullPack.withAlphaHex(card, "F2"));
        c.put("message_editor_background", card);
        c.put("ic_switchsimcard_forecard_rcs_bg_color", acc);
        c.put("ic_switchsimcard_forecard_sms_bg_color", outBg);
        c.put("mms_color_primary_dark", card);
        c.put("messaeg_pop_text_color_send_sms_theme_adapter", outTxt);
        c.put("encrypt_pop_send_text_color", outTxt);
        c.put("messaeg_pop_text_color_send_rcs_theme_adapter", outTxt);
        c.put("message_pop_send_bg_color", outBg);
        c.put("duoqu_rcs_url_bg_color", card);
        return c;
    }

    private static LinkedHashMap<String, String> hwIncalluiColors(ThemeArchive.FullThemeMeta m) {
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("decline_normal_color", HW_RED);
        c.put("answer_nornal_color", m.dialerCallBtn);
        c.put("btn_redial_color_press", ThemeFullPack.withAlphaHex("#FFFFFFFF", "33"));
        return c;
    }

    private static LinkedHashMap<String, String> hwIncalluiHwextColors(ThemeArchive.FullThemeMeta m) {
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("emui_color_fg_inverse", m.surfaceCardLight);
        c.put("emui_primary_inverse", m.surfaceCardLight);
        return c;
    }

    private static LinkedHashMap<String, String> hwAppColors(ThemeArchive.FullThemeMeta m) {
        String pri = m.textPrimaryLight;
        String card = m.surfaceCardLight;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("emui_primary", card);
        c.put("emui_accent", m.accent);
        c.put("emui_background", m.surfaceLight);
        c.put("emui_card_bg", card);
        c.put("emui_toolbar_bg", ThemeFullPack.withAlphaHex(card, "F2"));
        c.put("emui_text_primary", pri);
        c.put("emui_text_secondary", ThemeFullPack.withAlphaHex(pri, "99"));
        c.put("emui_color_divider_horizontal", ThemeFullPack.withAlphaHex(pri, "26"));
        return c;
    }

    private static LinkedHashMap<String, byte[]> hwHwextBundle(
            byte[] fwXml, byte[] bgEmui9, byte[] edit9, byte[] spinner9,
            byte[] spinnerMenu9, byte[] sbV9, byte[] sbH9, byte[] thumb120, String prefix) {
        LinkedHashMap<String, byte[]> files = new LinkedHashMap<>();
        files.put(prefix + "theme.xml", fwXml);
        files.put(prefix + "res/drawable-xxhdpi/background_emui.9.png", bgEmui9);
        files.put(prefix + "res/drawable-xxhdpi/bg_edittext_item.9.png", edit9);
        files.put(prefix + "res/drawable-xxhdpi/spinner_menu_background.9.png", spinner9);
        files.put(prefix + "res/drawable-xxhdpi/spinner_menu.9.png", spinnerMenu9);
        files.put(prefix + "res/drawable-xxhdpi/bg_scrollbar.9.png", sbV9);
        files.put(prefix + "res/drawable-xxhdpi/bg_scrollbar_horizontal.9.png", sbH9);
        if (thumb120 != null) {
            files.put(prefix + "res/drawable-xxhdpi/scrubber_control_normal_emui.png", thumb120);
            files.put(prefix + "res/drawable-xxhdpi/scrubber_control_pressed_emui.png", thumb120);
            files.put(prefix + "res/drawable-xxhdpi/scrubber_control_disabled_emui.png", thumb120);
        }
        return files;
    }

    static byte[] renderLargeFolderPlate(ThemeArchive.FullThemeMeta m) {
        String fillHex = m != null ? m.folderBgLight : "#D9F4F1EC";
        String priHex = m != null ? m.textPrimaryLight : "#FF262320";
        String borderHex = ThemeFullPack.withAlphaHex(priHex, "22");
        double radius = (m != null && "voxel".equals(m.styleVariant)) ? 12.0 : 40.0;
        return renderRoundedCardPng(192, 10, radius, fillHex, borderHex);
    }

    static byte[] renderRoundedCardPng(int size, int pad, double radius, String fillHex, String borderHex) {
        int[] fill = parseHexArgb(fillHex);
        int[] border = parseHexArgb(borderHex);
        byte[] raw = new byte[size * (1 + size * 4)];
        double x0 = pad, y0 = pad, x1 = size - pad, y1 = size - pad;
        double stroke = 1.5;
        double ix0 = x0 + stroke, iy0 = y0 + stroke, ix1 = x1 - stroke, iy1 = y1 - stroke;
        double ir = Math.max(0.0, radius - stroke);
        for (int y = 0; y < size; y++) {
            int rowStart = y * (1 + size * 4) + 1;
            double py = y + 0.5;
            for (int x = 0; x < size; x++) {
                double px = x + 0.5;
                double outerCov = roundedBoxCoverage(px, py, x0, y0, x1, y1, radius);
                if (outerCov <= 0.0) continue;
                double innerCov = roundedBoxCoverage(px, py, ix0, iy0, ix1, iy1, ir);
                double fa = (fill[3] / 255.0) * innerCov;
                double ba = (border[3] / 255.0) * Math.max(0.0, outerCov - innerCov);
                double oa = fa + ba;
                if (oa <= 1e-6) continue;
                int off = rowStart + x * 4;
                for (int ch = 0; ch < 3; ch++) {
                    double oc = (fill[ch] * fa + border[ch] * ba) / oa;
                    raw[off + ch] = (byte) Math.min(255, Math.max(0, (int) Math.round(oc)));
                }
                raw[off + 3] = (byte) Math.min(255, Math.max(0, (int) Math.round(oa * 255.0)));
            }
        }
        return ThemeFullPack.encodeRgbaPng(size, size, raw);
    }

    private static int[] parseHexArgb(String hex) {
        if (hex != null && hex.startsWith("#") && hex.length() == 9) {
            int v = (int) Long.parseLong(hex.substring(1), 16);
            return new int[]{(v >>> 16) & 0xFF, (v >>> 8) & 0xFF, v & 0xFF, (v >>> 24) & 0xFF};
        }
        return new int[]{244, 241, 236, 217};
    }

    private static double roundedBoxCoverage(double px, double py, double x0, double y0,
                                             double x1, double y1, double r) {
        double cx = (x0 + x1) * 0.5;
        double cy = (y0 + y1) * 0.5;
        double hx = (x1 - x0) * 0.5 - r;
        double hy = (y1 - y0) * 0.5 - r;
        double dx = Math.abs(px - cx) - hx;
        double dy = Math.abs(py - cy) - hy;
        double dist = Math.hypot(Math.max(dx, 0.0), Math.max(dy, 0.0)) + Math.min(Math.max(dx, dy), 0.0) - r;
        if (dist <= -0.5) return 1.0;
        if (dist >= 0.5) return 0.0;
        return 0.5 - dist;
    }

    private static void putHwDialNumAssets(LinkedHashMap<String, byte[]> files, ThemeArchive.Renderer r,
                                           String srcPrefix, String dstDir, boolean includePress) throws IOException {
        for (String k : DIAL_NUM_KEYS) {
            if (!ThemeFullPack.hasAsset(r, srcPrefix + k + ".png")) return;
        }
        for (String k : DIAL_NUM_KEYS) {
            byte[] data = ThemeFullPack.renderAsset(r, srcPrefix + k + ".png", 120, 120, true);
            files.put(dstDir + "/dial_num_" + k + ".png", data);
            if ("star".equals(k)) {
                files.put(dstDir + "/xing.png", data);
                if (includePress) files.put(dstDir + "/xingpress.png", data);
            } else if ("pound".equals(k)) {
                files.put(dstDir + "/jing.png", data);
                if (includePress) files.put(dstDir + "/jingpress.png", data);
            } else {
                files.put(dstDir + "/dial_num_" + k + "_blk.png", data);
                if (includePress) {
                    files.put(dstDir + "/dial_num_" + k + "_blk_press.png", data);
                    if ("3".equals(k)) {
                        // Retain official Theme Studio 12.0 typo without underscore
                        files.put(dstDir + "/dial_num_3_blkpress.png", data);
                    }
                }
            }
        }
    }

    static int writeHuawei(ThemeArchive.Renderer r, ThemeZip outer, ThemeArchive.FullThemeMeta m,
                           ThemeArchive.DynamicMeta dynMeta, File tempDir,
                           BooleanSupplier cancelled) throws IOException {
        String var = m.styleVariant;
        String acc = m.accent;
        String card = m.surfaceCardLight;
        String bg = m.surfaceLight;
        String pri = m.textPrimaryLight;
        String border = ThemeFullPack.blendHex(bg, pri, 0.14);
        byte[] fwXml = utf8(ThemeFullPack.colorXml("resources", hwFrameworkColors(m)));

        byte[] coverJpg = ThemeFullPack.renderFullPreviewBytes(r, "home", 1080, 1920, false);
        byte[] iconSmall = ThemeFullPack.renderFullPreviewBytes(r, "icons", 510, 340, false);
        byte[] iconSmall1 = ThemeFullPack.renderFullPreviewBytes(r, "icons", 640, 640, false);
        byte[] homePreview = ThemeFullPack.renderFullPreviewBytes(r, "home", 1080, 2160, false);
        byte[] icons2Preview = ThemeFullPack.renderFullPreviewBytes(r, "icons2", 1080, 2160, false);
        byte[] lockPreview = ThemeFullPack.renderFullPreviewBytes(r, "lock", 1080, 2160, false);
        byte[] landPreview = ThemeFullPack.renderFullPreviewBytes(r, "land", 2160, 1080, false);
        byte[] landCover = ThemeFullPack.renderFullPreviewBytes(r, "land", 1920, 1080, false);
        byte[] tabletWall = ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_LAND, 3200, 2560, false);
        byte[] foldWall = ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_LAND, 2480, 2480, false);
        byte[] landPreviewWall = ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_LAND, 2160, 1080, false);
        byte[] lockWall = ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_LOCK, 1080, 2160, false);
        requirePut(outer, "wallpaper/home_wallpaper_0.jpg", ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_HOME_LIGHT, 2160, 2160, false), false);
        requirePut(outer, "wallpaper/unlock_wallpaper_0.jpg", lockWall, false);
        requirePut(outer, "wallpaper-tablet/home_wallpaper_0.jpg", tabletWall, false);
        requirePut(outer, "wallpaper-tablet/unlock_wallpaper_0.jpg", tabletWall, false);
        requirePut(outer, "wallpaper-foldable/home_wallpaper_0.jpg", foldWall, false);
        requirePut(outer, "wallpaper-foldable/unlock_wallpaper_0.jpg", foldWall, false);
        if (ThemeFullPack.hasAsset(r, ThemeFullPack.WALL_HOME_DARK)) {
            requirePut(outer, "wallpaper/home_dark_wallpaper_0.jpg", ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_HOME_DARK, 2160, 2160, false), false);
            requirePut(outer, "wallpaper-tablet/home_dark_wallpaper_0.jpg", ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_HOME_DARK, 3200, 2560, false), false);
            requirePut(outer, "wallpaper-foldable/home_dark_wallpaper_0.jpg", ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_HOME_DARK, 2480, 2480, false), false);
        }
        writeDynamicUnlock(r, outer, m, lockWall, hwUnlockXml(m.displayName));

        requirePut(outer, "preview/cover.jpg", coverJpg, false);
        requirePut(outer, "preview/icon_small.jpg", iconSmall, false);
        requirePut(outer, "preview/icon_small_1.jpg", iconSmall1, false);
        requirePut(outer, "preview/preview_icons_0.jpg", homePreview, false);
        requirePut(outer, "preview/preview_icons_1.jpg", icons2Preview, false);
        requirePut(outer, "preview/preview_unlock_0.jpg", lockPreview, false);
        requirePut(outer, "preview/preview_widget_0.jpg", homePreview, false);
        requirePut(outer, "preview/preview_widget_1.jpg", icons2Preview, false);
        requirePut(outer, "preview-tablet/cover.jpg", coverJpg, false);
        requirePut(outer, "preview-tablet/cover_land.jpg", landCover, false);
        requirePut(outer, "preview-tablet/icon_small.jpg", iconSmall, false);
        requirePut(outer, "preview-tablet/icon_small_1.jpg", iconSmall1, false);
        requirePut(outer, "preview-tablet/preview_icons_0.jpg", homePreview, false);
        requirePut(outer, "preview-tablet/preview_unlock_0.jpg", lockPreview, false);
        requirePut(outer, "preview-tablet/preview_widget_0.jpg", homePreview, false);
        requirePut(outer, "preview-tablet/preview_widget_1.jpg", icons2Preview, false);
        requirePut(outer, "preview-tablet/preview_land_icons_0.jpg", landPreview, false);
        requirePut(outer, "preview-tablet/preview_land_unlock_0.jpg", landPreviewWall, false);
        requirePut(outer, "preview-tablet/preview_land_widget_0.jpg", landPreview, false);
        requirePut(outer, "preview-tablet/preview_land_widget_1.jpg", landPreview, false);
        requirePut(outer, "preview-foldable/cover.jpg", coverJpg, false);
        requirePut(outer, "preview-foldable/icon_small.jpg", iconSmall, false);
        requirePut(outer, "preview-foldable/icon_small_1.jpg", iconSmall1, false);
        requirePut(outer, "preview-foldable/preview_icons_0.jpg", homePreview, false);
        requirePut(outer, "preview-foldable/preview_unlock_0.jpg", lockPreview, false);
        requirePut(outer, "preview-foldable/preview_widget_0.jpg", homePreview, false);
        requirePut(outer, "preview-foldable/preview_widget_1.jpg", icons2Preview, false);

        int modules = 0;
        boolean hasThumb = ThemeFullPack.hasAsset(r, "theme/seek_thumb.png");
        byte[] thumb120 = hasThumb ? ThemeFullPack.renderAsset(r, "theme/seek_thumb.png", 120, 120, true) : null;
        byte[] bgEmui9 = ThemeFullPack.renderSolidNinePatchPair(10, 10, bg, null, null)[1];
        byte[] edit9 = ThemeFullPack.renderCardNinePatchPair(154, 129, card, border, 18, var, 2, 16, 12)[1];
        byte[] spinner9 = ThemeFullPack.renderCardNinePatchPair(154, 129, card, border, 20, var, 2, 16, 12)[1];
        byte[] spinnerMenu9 = ThemeFullPack.renderCardNinePatchPair(260, 118, card, border, 22, var, 2, 18, 12)[1];
        byte[] sbV9 = ThemeFullPack.renderSoftPillPair(48, 36, ThemeFullPack.withAlphaHex(pri, "33"), TRANSPARENT, 12)[1];
        byte[] sbH9 = ThemeFullPack.renderSoftPillPair(84, 48, ThemeFullPack.withAlphaHex(pri, "33"), TRANSPARENT, 12)[1];
        LinkedHashMap<String, byte[]> hwextEmbedded = hwHwextBundle(
                fwXml, bgEmui9, edit9, spinner9, spinnerMenu9, sbV9, sbH9, thumb120,
                "framework-res-hwext/");

        // 1. framework-res-hwext
        LinkedHashMap<String, byte[]> fw = hwHwextBundle(fwXml, bgEmui9, edit9, spinner9, spinnerMenu9, sbV9, sbH9, thumb120, "");
        fw.put("res/drawable-xxhdpi/dialog_full_emui.9.png", ThemeFullPack.renderCardNinePatchPair(180, 140, card, border, 28, var, 2, 18, 16)[1]);
        fw.put("res/drawable-xxhdpi/popup_bg_emui.9.png", ThemeFullPack.renderCardNinePatchPair(160, 120, card, border, 24, var, 2, 16, 14)[1]);
        putImgIfPresent(fw, r, "theme/switch_track_on.png", "res/drawable-xxhdpi/switch_track_on_emui.png", 150, 90);
        putImgIfPresent(fw, r, "theme/switch_track_off.png", "res/drawable-xxhdpi/switch_track_off_emui.png", 150, 90);
        putImgIfPresent(fw, r, "theme/switch_thumb_normal.png", "res/drawable-xxhdpi/switch_thumb_normal_emui.png", 60, 60);
        putImgIfPresent(fw, r, "theme/switch_thumb_disabled.png", "res/drawable-xxhdpi/switch_thumb_disabled_emui.png", 60, 60);
        putImgIfPresent(fw, r, "theme/check_on.png", "res/drawable-xxhdpi/btn_check_on_emui.png", 72, 72);
        putImgIfPresent(fw, r, "theme/check_off.png", "res/drawable-xxhdpi/btn_check_off_emui.png", 72, 72);
        putImgIfPresent(fw, r, "theme/radio_on.png", "res/drawable-xxhdpi/btn_radio_on_emui.png", 72, 72);
        putImgIfPresent(fw, r, "theme/radio_off.png", "res/drawable-xxhdpi/btn_radio_off_emui.png", 72, 72);
        putImgIfPresent(fw, r, "theme/dialog_close_light.png", "res/drawable-xxhdpi/ic_close_emui.png", 72, 72);
        ThemeFullPack.putNestedZip(outer, "framework-res-hwext", tempDir, fw, cancelled);
        modules++;

        // 2. com.android.systemui
        byte[] sysuiXml = utf8(ThemeFullPack.colorXml("resources", hwSysuiColors(m)));
        LinkedHashMap<String, byte[]> sysui = new LinkedHashMap<>(hwextEmbedded);
        sysui.put("theme.xml", sysuiXml);
        sysui.put("res/drawable-xxhdpi/volume_popup.9.png", ThemeFullPack.renderCardNinePatchPair(234, 134, card, border, 28, var, 2, 18, 16)[1]);
        sysui.put("res/drawable-xxhdpi/volume_panel_card.9.png", ThemeFullPack.renderCardNinePatchPair(180, 240, card, border, 32, var, 2, 18, 18)[1]);
        sysui.put("res/drawable-xxhdpi/notification_material_bg.9.png", ThemeFullPack.renderCardNinePatchPair(160, 120, card, border, 26, var, 2, 16, 14)[1]);
        for (Map.Entry<String, byte[]> e : ThemeStatusBar.renderGenericStatusBarIcons(m).entrySet()) {
            sysui.put("res/drawable-xxhdpi/" + e.getKey(), e.getValue());
        }
        if (thumb120 != null) {
            sysui.put("res/drawable-xxhdpi/hwseekbar_slider_thumb_normal_emui.png", thumb120);
            sysui.put("res/drawable-xxhdpi/hwseekbar_slider_thumb_pressed_emui.png", thumb120);
            sysui.put("res/drawable-xxhdpi/hwseekbar_slider_thumb_disable_emui.png", thumb120);
            sysui.put("res/drawable-xxhdpi/ic_seekbar_thumb.png", ThemeFullPack.renderAsset(r, "theme/seek_thumb.png", 96, 96, true));
        }
        for (String[] vol : VOL_ICON_MAP) {
            putImgIfPresent(sysui, r, "theme/vol/vol_" + vol[0] + "_light.png", "res/drawable-xxhdpi/" + vol[1], 84, 84);
        }
        putImgIfPresent(sysui, r, "theme/media_player_bg.png", "res/drawable-xxhdpi/media_player_bg.png", 540, 240);
        putImgIfPresent(sysui, r, "theme/volume_panel_bg.png", "res/drawable-xxhdpi/volume_panel_bg.png", 200, 420);
        putImgIfPresent(sysui, r, "theme/lock_pin_key_bg.png", "res/drawable-xxhdpi/keyguard_pin_key_bg.png", 144, 144);
        putImgIfPresent(sysui, r, "theme/lock_pin_dot_empty.png", "res/drawable-xxhdpi/keyguard_pin_dot_empty.png", 44, 44);
        putImgIfPresent(sysui, r, "theme/lock_pin_dot_filled.png", "res/drawable-xxhdpi/keyguard_pin_dot_filled.png", 44, 44);
        putImgIfPresent(sysui, r, "theme/fp_icon.png", "res/drawable-xxhdpi/fp_icon.png", 144, 144);
        putImgIfPresent(sysui, r, "theme/fp_ring.png", "res/drawable-xxhdpi/fp_ring.png", 216, 216);
        putImgIfPresent(sysui, r, "theme/aod_emblem.png", "res/drawable-xxhdpi/aod_emblem.png", 240, 240);
        ThemeFullPack.putNestedZip(outer, "com.android.systemui", tempDir, sysui, cancelled);
        modules++;

        // 3. com.huawei.android.launcher
        LinkedHashMap<String, byte[]> launcher = new LinkedHashMap<>(hwextEmbedded);
        launcher.put("theme.xml", utf8(ThemeFullPack.colorXml("resources", hwLauncherColors(m, dynMeta))));
        launcher.put("res/drawable-xxhdpi/ic_mark.9.png", ThemeFullPack.renderCardNinePatchPair(54, 54, acc, card, 20, var, 2, 6, 6)[1]);
        launcher.put("res/drawable-xxhdpi/ic_edit_delete.9.png", ThemeFullPack.renderCardNinePatchPair(102, 102, ThemeFullPack.blendHex(card, HW_RED, 0.14), ThemeFullPack.withAlphaHex(HW_RED, "55"), 28, var, 2, 12, 12)[1]);
        launcher.put("res/drawable-xxhdpi/ic_edit_share.9.png", ThemeFullPack.renderCardNinePatchPair(102, 102, ThemeFullPack.blendHex(card, acc, 0.14), ThemeFullPack.withAlphaHex(acc, "55"), 28, var, 2, 12, 12)[1]);
        putImgIfPresent(launcher, r, "theme/folder_bg.png", "res/drawable-xxhdpi/folder_bg.png", 256, 256);
        putImgIfPresent(launcher, r, "theme/folder_icon_cover.png", "res/drawable-xxhdpi/folder_icon_cover.png", 204, 204);
        putImgIfPresent(launcher, r, "theme/dock_bar_bg.png", "res/drawable-xxhdpi/dock_bar_bg.png", 540, 120);
        putImgIfPresent(launcher, r, "theme/indicator_active.png", "res/drawable-xxhdpi/page_indicator_active.png", 48, 48);
        putImgIfPresent(launcher, r, "theme/indicator_inactive.png", "res/drawable-xxhdpi/page_indicator_inactive.png", 48, 48);
        ThemeFullPack.putNestedZip(outer, "com.huawei.android.launcher", tempDir, launcher, cancelled);
        modules++;

        // 4. com.android.contacts
        LinkedHashMap<String, byte[]> contacts = new LinkedHashMap<>(hwextEmbedded);
        contacts.put("theme.xml", utf8(ThemeFullPack.colorXml("resources", hwContactsColors(m))));
        contacts.put("res/drawable-xxhdpi/dialpad_background_drawable.9.png", ThemeFullPack.renderSolidNinePatchPair(12, 12, m.dialerBgLight, null, null)[1]);
        contacts.put("res/drawable-xxhdpi/header_background4.9.png", ThemeFullPack.renderSolidNinePatchPair(12, 12, bg, null, null)[1]);
        contacts.put("res/drawable-xxhdpi/company_pop_background.9.png", ThemeFullPack.renderCardNinePatchPair(120, 120, card, border, 20, var, 2, 14, 14)[1]);
        contacts.put("res/drawable-xxhdpi/fastscroll_familyname_normal.9.png", ThemeFullPack.renderCardNinePatchPair(180, 180, card, border, 32, var, 2, 18, 18)[1]);
        contacts.put("res/drawable-xxhdpi/profile_simple_card_background.9.png", ThemeFullPack.renderCardNinePatchPair(256, 256, card, border, 28, var, 2, 20, 20)[1]);
        putImgIfPresent(contacts, r, "theme/dial_btn.png", "res/drawable-xxhdpi/dial_btn_normal.png", 168, 168);
        putImgIfPresent(contacts, r, "theme/dial_key_sel.png", "res/drawable-xxhdpi/dial_key_pressed.png", 240, 102);
        putImgIfPresent(contacts, r, "theme/dial_call_fab.png", "res/drawable-xxhdpi/dial_call_fab.png", 192, 192);
        putImgIfPresent(contacts, r, "theme/dial_del.png", "res/drawable-xxhdpi/dial_btn_del.png", 96, 96);
        for (String tab : DIAL_TABS) {
            putImgIfPresent(contacts, r, "theme/dial_tab_" + tab + ".png", "res/drawable-xxhdpi/dial_tab_" + tab + ".png", 72, 72);
        }
        putHwDialNumAssets(contacts, r, "theme/dial_num_", "res/drawable-xxhdpi", true);
        ThemeFullPack.putNestedZip(outer, "com.android.contacts", tempDir, contacts, cancelled);
        modules++;

        // 5. com.android.mms
        String outBorder = ThemeFullPack.blendHex(m.mmsBubbleOut, "#FF000000", 0.12);
        String inPress = ThemeFullPack.blendHex(m.mmsBubbleInLight, pri, 0.10);
        String outPress = ThemeFullPack.blendHex(m.mmsBubbleOut, "#FF000000", 0.16);
        String cardPress = ThemeFullPack.blendHex(card, pri, 0.08);
        byte[] bubIn9 = ThemeFullPack.renderCardNinePatchPair(161, 103, m.mmsBubbleInLight, border, 24, var, 2, 20, 14)[1];
        byte[] bubInPress9 = ThemeFullPack.renderCardNinePatchPair(161, 103, inPress, border, 24, var, 2, 20, 14)[1];
        byte[] bubOut9 = ThemeFullPack.renderCardNinePatchPair(161, 103, m.mmsBubbleOut, outBorder, 24, var, 2, 20, 14)[1];
        byte[] bubOutEnc9 = ThemeFullPack.renderCardNinePatchPair(172, 102, m.mmsBubbleOut, outBorder, 24, var, 2, 20, 14)[1];
        byte[] bubOutPress9 = ThemeFullPack.renderCardNinePatchPair(161, 103, outPress, outBorder, 24, var, 2, 20, 14)[1];
        byte[] attach9 = ThemeFullPack.renderCardNinePatchPair(161, 103, card, border, 22, var, 2, 18, 14)[1];
        byte[] card1279 = ThemeFullPack.renderCardNinePatchPair(127, 111, card, border, 20, var, 2, 14, 14)[1];
        byte[] card127Press9 = ThemeFullPack.renderCardNinePatchPair(127, 111, cardPress, border, 20, var, 2, 14, 14)[1];
        byte[] cardV49 = ThemeFullPack.renderCardNinePatchPair(240, 120, card, border, 24, var, 2, 20, 16)[1];
        LinkedHashMap<String, byte[]> mms = new LinkedHashMap<>(hwextEmbedded);
        mms.put("theme.xml", utf8(ThemeFullPack.colorXml("resources", hwMmsColors(m))));
        mms.put("res/drawable-xxhdpi/message_pop_incoming_bg.9.png", bubIn9);
        mms.put("res/drawable-xxhdpi/message_slide_pop_incoming_bg.9.png", bubIn9);
        mms.put("res/drawable-xxhdpi/message_pop_favorite_bg.9.png", bubIn9);
        mms.put("res/drawable-xxhdpi/message_pop_rcs_favorite_bg.9.png", bubIn9);
        mms.put("res/drawable-xxhdpi/message_pop_rcs_receive_bg_long_press.9.png", bubInPress9);
        mms.put("res/drawable-xxhdpi/message_pop_send_bg.9.png", bubOut9);
        mms.put("res/drawable-xxhdpi/message_pop_rcs_send_bg.9.png", bubOut9);
        mms.put("res/drawable-xxhdpi/message_slide_pop_send_bg.9.png", bubOut9);
        mms.put("res/drawable-xxhdpi/message_location_pop_send_bg.9.png", bubOut9);
        mms.put("res/drawable-xxhdpi/encrypted_message_pop_send_bg.9.png", bubOutEnc9);
        mms.put("res/drawable-xxhdpi/message_pop_rcs_send_bg_long_press.9.png", bubOutPress9);
        mms.put("res/drawable-xxhdpi/message_pop_rcs_image_bg_long_press.9.png", bubOutPress9);
        mms.put("res/drawable-xxhdpi/message_attachment_preview_bg.9.png", attach9);
        mms.put("res/drawable-xxhdpi/a2p_card_pop_bg_long_press.9.png", card127Press9);
        mms.put("res/drawable-xxhdpi/v_bg_3.9.png", card1279);
        mms.put("res/drawable-xxhdpi/v_bg_4.9.png", cardV49);
        putImgIfPresent(mms, r, "theme/mms_empty.png", "res/drawable-xxhdpi/mms_empty_illustration.png", 285, 198);
        putImgIfPresent(mms, r, "theme/sms_verify_icon.png", "res/drawable-xxhdpi/sms_verify_icon.png", 96, 96);
        ThemeFullPack.putNestedZip(outer, "com.android.mms", tempDir, mms, cancelled);
        modules++;

        // 6. com.android.incallui
        LinkedHashMap<String, byte[]> incall = new LinkedHashMap<>();
        incall.put("theme.xml", utf8(ThemeFullPack.colorXml("resources", hwIncalluiColors(m))));
        incall.put("framework-res-hwext/theme.xml", utf8(ThemeFullPack.colorXml("resources", hwIncalluiHwextColors(m))));
        incall.put("res/drawable-xxhdpi/incall_card_bg.9.png", ThemeFullPack.renderCardNinePatchPair(200, 160, card, border, 32, var, 2, 20, 18)[1]);
        incall.put("res/drawable-xxhdpi/incall_panel_bg.9.png", ThemeFullPack.renderCardNinePatchPair(180, 140, card, border, 28, var, 2, 18, 16)[1]);
        putImgIfPresent(incall, r, "theme/incall_avatar_bg.png", "res/drawable-xxhdpi/incall_avatar_bg.png", 240, 240);
        putImgIfPresent(incall, r, "theme/incall_answer.png", "res/drawable-xxhdpi/incall_answer_btn.png", 144, 144);
        putImgIfPresent(incall, r, "theme/incall_decline.png", "res/drawable-xxhdpi/incall_decline_btn.png", 144, 144);
        ThemeFullPack.putNestedZip(outer, "com.android.incallui", tempDir, incall, cancelled);
        modules++;

        // 7–9. Official Theme Studio 11.0.20.310 dialer-settings modules (+ recorder disc/button)
        for (String mod : new String[]{"com.android.phone", "com.android.server.telecom", "com.huawei.phone.recorder"}) {
            LinkedHashMap<String, byte[]> modFiles = new LinkedHashMap<>(hwextEmbedded);
            if ("com.huawei.phone.recorder".equals(mod)) {
                putImgIfPresent(modFiles, r, "theme/recorder_disc.png", "res/drawable-xxhdpi/recorder_disc.png", 256, 256);
                putImgIfPresent(modFiles, r, "theme/recorder_btn_rec.png", "res/drawable-xxhdpi/recorder_btn_rec.png", 144, 144);
            }
            ThemeFullPack.putNestedZip(outer, mod, tempDir, modFiles, cancelled);
            modules++;
        }

        // 10. Official Theme Studio 12.0 systemui outputFile mirror: com.huawei.mediacontroller (播控中心)
        LinkedHashMap<String, byte[]> mediaCtrl = new LinkedHashMap<>();
        mediaCtrl.put("theme.xml", sysuiXml);
        mediaCtrl.put("framework-res-hwext/theme.xml", fwXml);
        mediaCtrl.put("res/drawable-xxhdpi/media_card_bg.9.png", ThemeFullPack.renderCardNinePatchPair(200, 120, card, border, 28, var, 2, 18, 14)[1]);
        putImgIfPresent(mediaCtrl, r, "theme/media_player_bg.png", "res/drawable-xxhdpi/media_player_bg.png", 540, 240);
        ThemeFullPack.putNestedZip(outer, "com.huawei.mediacontroller", tempDir, mediaCtrl, cancelled);
        modules++;

        // 11–16. v12.6 Huawei HarmonyOS/EMUI app modules (no night/, compiled npTc .9.png)
        byte[] hwAppXml = utf8(ThemeFullPack.colorXml("resources", hwAppColors(m)));
        byte[] hwCard9 = ThemeFullPack.renderCardNinePatchPair(180, 140, card, border, 28, var, 2, 18, 16)[1];
        String[][] hwAppMods = {
                {"com.huawei.deskclock", "deskclock_card_bg.9.png"},
                {"com.huawei.calendar", "calendar_card_bg.9.png"},
                {"com.huawei.notepad", "notes_card_bg.9.png"},
                {"com.huawei.filemanager", "fm_card_bg.9.png"},
                {"com.huawei.calculator", "calc_card_bg.9.png"},
                {"com.huawei.photos", "gallery_card_bg.9.png"},
        };
        for (String[] pair : hwAppMods) {
            String mod = pair[0];
            LinkedHashMap<String, byte[]> appFiles = new LinkedHashMap<>();
            appFiles.put("theme.xml", hwAppXml);
            appFiles.put("framework-res-hwext/theme.xml", fwXml);
            appFiles.put("res/drawable-xxhdpi/" + pair[1], hwCard9);
            switch (mod) {
                case "com.huawei.deskclock":
                    if (ThemeFullPack.hasAsset(r, "theme/clock_dial_day.png")) {
                        byte[] dialL = ThemeFullPack.renderAsset(r, "theme/clock_dial_day.png", 360, 360, true);
                        appFiles.put("res/drawable-xxhdpi/img_widget_white.png", dialL);
                        appFiles.put("res/drawable-xxhdpi/img_widget_preview.png", dialL);
                    }
                    for (String hand : new String[]{"hour", "minute", "second"}) {
                        putImgIfPresent(appFiles, r, "theme/clock_hand_" + hand + ".png", "res/drawable-xxhdpi/widget_" + hand + ".png", 360, 360);
                    }
                    for (String btnNm : new String[]{"clock_btn_start.png", "clock_btn_end.png", "clock_btn_reset.png"}) {
                        putImgIfPresent(appFiles, r, "theme/" + btnNm, "res/drawable-xxhdpi/" + btnNm, 144, 144);
                    }
                    break;
                case "com.huawei.calendar":
                    putImgIfPresent(appFiles, r, "theme/widget_calendar_card.png", "res/drawable-xxhdpi/widget_calendar_card.png", 480, 240);
                    putImgIfPresent(appFiles, r, "theme/indicator_active.png", "res/drawable-xxhdpi/calendar_indicator_active.png", 48, 48);
                    putImgIfPresent(appFiles, r, "theme/indicator_inactive.png", "res/drawable-xxhdpi/calendar_indicator_inactive.png", 48, 48);
                    break;
                case "com.huawei.notepad":
                    putImgIfPresent(appFiles, r, "theme/notes_paper_bg.png", "res/drawable-xxhdpi/notes_paper_bg.png", 360, 360);
                    putImgIfPresent(appFiles, r, "theme/notes_fab_add.png", "res/drawable-xxhdpi/notes_fab_add.png", 128, 128);
                    putImgIfPresent(appFiles, r, "theme/check_on.png", "res/drawable-xxhdpi/notes_check_on.png", 64, 64);
                    putImgIfPresent(appFiles, r, "theme/check_off.png", "res/drawable-xxhdpi/notes_check_off.png", 64, 64);
                    break;
                case "com.huawei.filemanager":
                    for (String cat : FM_CATEGORIES) {
                        putImgIfPresent(appFiles, r, "theme/fm/" + cat + ".png", "res/drawable-xxhdpi/fm_category_" + cat + ".png", 90, 90);
                    }
                    break;
                case "com.huawei.calculator":
                    for (String ck : new String[]{"num", "op", "eq"}) {
                        putImgIfPresent(appFiles, r, "theme/calc_key_" + ck + ".png", "res/drawable-xxhdpi/calc_key_" + ck + ".png", 144, 144);
                    }
                    break;
                default:
                    putImgIfPresent(appFiles, r, "theme/gallery_card_art.webp", "res/drawable-xxhdpi/gallery_card_art.png", 360, 792);
                    putImgIfPresent(appFiles, r, "theme/check_on.png", "res/drawable-xxhdpi/gallery_check_on.png", 64, 64);
                    putImgIfPresent(appFiles, r, "theme/check_off.png", "res/drawable-xxhdpi/gallery_check_off.png", 64, 64);
                    break;
            }
            ThemeFullPack.putNestedZip(outer, mod, tempDir, appFiles, cancelled);
            modules++;
        }
        return modules;
    }

    private static String hnAccent(ThemeArchive.FullThemeMeta m, boolean night) {
        return night ? m.accentDark : m.accent;
    }

    private static String hnAccentPressed(ThemeArchive.FullThemeMeta m, boolean night) {
        return night ? m.accentPressedDark : m.accentPressed;
    }

    private static String hnOnAccent(ThemeArchive.FullThemeMeta m, boolean night, String acc) {
        if (night && !acc.equals(m.accent)) {
            String h = acc.startsWith("#") ? acc.substring(1) : acc;
            String rgb = h.length() == 8 ? h.substring(2) : h;
            int r = Integer.parseInt(rgb.substring(0, 2), 16);
            int g = Integer.parseInt(rgb.substring(2, 4), 16);
            int b = Integer.parseInt(rgb.substring(4, 6), 16);
            if (0.2126 * r + 0.7152 * g + 0.0722 * b > 155.0) return "#FF000000";
        }
        return "#FFFFFFFF";
    }

    private static LinkedHashMap<String, String> hnFrameworkColors(ThemeArchive.FullThemeMeta m,
                                                                   boolean night, String[] extras) {
        String acc = hnAccent(m, night);
        String bg = night ? m.surfaceDark : m.surfaceLight;
        String card = night ? m.surfaceCardDark : m.surfaceCardLight;
        String pri = night ? m.textPrimaryDark : m.textPrimaryLight;
        String inv = night ? m.surfaceDark : card;
        String subbg = ThemeFullPack.blendHex(bg, pri, 0.06);
        String toolbarBg = ThemeFullPack.withAlphaHex(card, "F2");
        String barBlur = ThemeFullPack.withAlphaHex(card, "FE");
        String priE6 = ThemeFullPack.withAlphaHex(pri, "E6");
        String hint99 = ThemeFullPack.withAlphaHex(pri, "99");
        String ctl19 = ThemeFullPack.withAlphaHex(pri, "19");
        String div33 = ThemeFullPack.withAlphaHex(pri, "33");
        String edge4D = ThemeFullPack.withAlphaHex(pri, "4D");
        String click0C = ThemeFullPack.withAlphaHex(pri, "0C");
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("magic_appbar_bg", TRANSPARENT);
        c.put("magic_appbar_bg_blur", TRANSPARENT);
        c.put("hwtoolbar_background", TRANSPARENT);
        c.put("magic_toolbar_bg", toolbarBg);
        c.put("magic_toolbar_bg_blur", barBlur);
        c.put("magic_navigationbar_bg", toolbarBg);
        c.put("magic_navigationbar_bg_blur", barBlur);
        c.put("navigationbar_magic_light", toolbarBg);
        c.put("magic_subtab_bg", TRANSPARENT);
        c.put("magic_subtab_bg_blur", TRANSPARENT);
        c.put("magic_color_tips_bg", toolbarBg);
        c.put("magic_color_bg", TRANSPARENT);
        c.put("magic_control_normal", ctl19);
        c.put("magic_color_divider_horizontal", div33);
        c.put("magic_color_connected", HN_GREEN);
        c.put("magic_accent", acc);
        c.put("magic_functional_blue", acc);
        c.put("magic_switch_bg_on", acc);
        c.put("magic_functional_red", HN_RED);
        c.put("magic_progress", acc);
        c.put("hwsubtab_magic_subtab_text_on", acc);
        c.put("magic_subtab_text_on", acc);
        c.put("hwsubtab_indicator_color", acc);
        c.put("magic_subtab_line_on", acc);
        c.put("magic_bottombar_icon_on", acc);
        c.put("magic_bottombar_text_on", acc);
        c.put("magic_primary", priE6);
        c.put("magic_spinner_icon", pri);
        c.put("magic_color_spinner_icon", pri);
        c.put("magic_text_primary", priE6);
        c.put("magic_appbar_icon", priE6);
        c.put("magic_appbar_icon_pressed", priE6);
        c.put("magic_appbar_title", priE6);
        c.put("magic_toolbar_icon", priE6);
        c.put("magic_toolbar_icon_actived", acc);
        c.put("magic_toolbar_icon_pressed", priE6);
        c.put("magic_toolbar_text", priE6);
        c.put("magic_toolbar_text_actived", acc);
        c.put("magic_toolbar_text_pressed", priE6);
        c.put("hwsubtab_magic_subtab_text_off", priE6);
        c.put("magic_subtab_text_off", priE6);
        c.put("magic_bottombar_icon_off", priE6);
        c.put("magic_bottombar_text_off", priE6);
        c.put("magic_text_hint", hint99);
        c.put("magic_icon_tertiary", priE6);
        c.put("magic_secondary", priE6);
        c.put("magic_appbar_subtitle", priE6);
        c.put("magic_fastscroll_lable_bg", ctl19);
        c.put("switch_track_off_bg_magic", ctl19);
        c.put("switch_off_disable_magic", ctl19);
        c.put("magic_checkbox_boxedge", edge4D);
        c.put("magic_switch_outline_off", edge4D);
        c.put("magic_switch_bg_off", ctl19);
        c.put("magic_white_bg", ctl19);
        c.put("magic_dialog_bg_blur", ThemeFullPack.withAlphaHex(card, "B8"));
        c.put("magic_dialog_bg", card);
        c.put("magic_toast_bg", subbg);
        c.put("magic_color_subheader_divider", div33);
        c.put("clickeffic_default_color_magic", click0C);
        c.put("magic_color_fg", pri);
        c.put("magic_color_fg_inverse", inv);
        c.put("magic_color_gray_10", priE6);
        c.put("magic_color_gray_7", priE6);
        c.put("magic_text_primary_inverse", inv);
        c.put("magic_primary_inverse", inv);
        c.put("magic_listcard_bg_translucent", card);
        if (extras != null) {
            for (String k : extras) {
                switch (k) {
                    case "hwsubtab_emui_subtab_text_off":
                    case "magic_color_text_secondary":
                        c.put(k, hint99);
                        break;
                    case "hwsubtab_emui_subtab_text_on":
                    case "magic_activated":
                        c.put(k, acc);
                        break;
                    case "magic_card_bg":
                        c.put(k, card);
                        break;
                    case "magic_clickeffic_default_color":
                        c.put(k, click0C);
                        break;
                    case "magic_color_text_tertiary":
                        c.put(k, ThemeFullPack.withAlphaHex(pri, "61"));
                        break;
                    default:
                        c.put(k, pri);
                        break;
                }
            }
        }
        return c;
    }

    private static LinkedHashMap<String, String> hnSysuiColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String acc = hnAccent(m, night);
        String bg = night ? m.surfaceDark : m.surfaceLight;
        String card = night ? m.surfaceCardDark : m.surfaceCardLight;
        String pri = night ? m.textPrimaryDark : m.textPrimaryLight;
        String trackOff = ThemeFullPack.blendHex(bg, pri, 0.10);
        String ctrl3 = ThemeFullPack.blendHex(bg, pri, 0.30);
        String blurMask = ThemeFullPack.withAlphaHex(card, night ? "CC" : "B8");
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("qs_customize_background_color1", blurMask);
        c.put("qs_tile_icon_color", ThemeFullPack.withAlphaHex(pri, "CC"));
        c.put("control_main_color", card);
        c.put("ripple_drawable_dark_color", ThemeFullPack.withAlphaHex(ThemeFullPack.blendHex(bg, pri, 0.15), "80"));
        c.put("notification_button_pressed_bg_color", ThemeFullPack.withAlphaHex(pri, "0D"));
        c.put("qs_tile_tint_on", m.qsIconActive);
        c.put("volume_image_color", acc);
        c.put("notification_background_color_without_alpha", card);
        c.put("volume_progress_back_color", ThemeFullPack.withAlphaHex(pri, "19"));
        c.put("volume_background_color", blurMask);
        c.put("volume_background_lower_color", ThemeFullPack.withAlphaHex(card, "F2"));
        c.put("volume_unfocus", ThemeFullPack.withAlphaHex(pri, "61"));
        c.put("volume_line_color", ThemeFullPack.withAlphaHex(pri, "61"));
        c.put("magic_color_bg", ThemeFullPack.withAlphaHex(pri, "4D"));
        c.put("magic_control_normal_3", ctrl3);
        c.put("magic_accent", acc);
        c.put("hwswitch_off_track_bg", trackOff);
        c.put("switch_track_off_bg_magic", trackOff);
        c.put("switch_off_disable_magic", ThemeFullPack.withAlphaHex(pri, "0E"));
        c.put("magic_color_quaternary", pri);
        c.put("hnnotification_icon_color", pri);
        c.put("hnnotification_accent", acc);
        c.put("panel_slider_blur_mask", blurMask);
        c.put("panel_slider_no_blur_color", card);
        c.put("hnnotification_brightness_icon_color", pri);
        c.put("hnnotification_brightness_slider_color", ThemeFullPack.withAlphaHex(pri, "4D"));
        c.put("icon_volume_dialog_color", pri);
        c.put("volume_slider_background_color", blurMask);
        c.put("bg_slider_noblur_second", blurMask);
        c.put("magic_color_text_primary", pri);
        c.put("magic_color_secondary", pri);
        c.put("magic_activated", acc);
        c.put("magic_functional_blue", acc);
        c.put("magic_launchercard_public_color_text_secondary", pri);
        c.put("magic_launchercard_public_btn_bg", acc);
        c.put("magic_control_normal", ThemeFullPack.withAlphaHex(pri, "CC"));
        c.put("hnnotification_default_color", card);
        c.put("magic_listcard_bg_translucent", card);
        c.put("custom_tile_bg_without_blur", blurMask);
        c.put("magic_color_fg", pri);
        return c;
    }

    private static LinkedHashMap<String, String> hnLauncherColors(ThemeArchive.FullThemeMeta m,
                                                                  ThemeArchive.DynamicMeta dynMeta,
                                                                  boolean night) {
        String acc = hnAccent(m, night);
        String bg = night ? m.surfaceDark : m.surfaceLight;
        String card = night ? m.surfaceCardDark : m.surfaceCardLight;
        String dkCard = m.surfaceCardDark;
        String pri = night ? m.textPrimaryDark : m.textPrimaryLight;
        String trackOff = ThemeFullPack.blendHex(bg, pri, 0.10);
        String ctrl3 = ThemeFullPack.blendHex(bg, pri, 0.30);
        String blurLight = ThemeFullPack.withAlphaHex(card, "85");
        String blurDark = ThemeFullPack.withAlphaHex(dkCard, "85");
        String rawCalDate = (dynMeta != null && dynMeta.calendarDateColor != null && !dynMeta.calendarDateColor.isEmpty())
                ? dynMeta.calendarDateColor : acc;
        String rawCalWeek = (dynMeta != null && dynMeta.calendarWeekdayColor != null && !dynMeta.calendarWeekdayColor.isEmpty())
                ? dynMeta.calendarWeekdayColor : pri;
        String calDate = (night && isDarkArgbHex(rawCalDate)) ? pri : rawCalDate;
        String calWeek = (night && isDarkArgbHex(rawCalWeek)) ? pri : rawCalWeek;
        String calShadow = (dynMeta != null && dynMeta.calendarShadowColor != null && !dynMeta.calendarShadowColor.isEmpty())
                ? dynMeta.calendarShadowColor : TRANSPARENT;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("folder_background_simple", card);
        c.put("workspace_app_text_color", "#FFFFFFFF");
        c.put("folder_app_text_color", night ? pri : m.folderTextLight);
        c.put("widget_text_color", "#FFFFFFFF");
        c.put("calendar_dynamic_date", calDate);
        c.put("calendar_dynamic", calWeek);
        c.put("calendar_dynamic_shadow", calShadow);
        c.put("clock_dynamic_icon_color", pri);
        c.put("alphaindexer_pop_text_color", pri);
        c.put("ic_home_checkbox_off_center_color", card);
        c.put("ic_home_checkbox_off_rim_color", pri);
        c.put("drawer_select_letter", acc);
        c.put("magic_activated", acc);
        c.put("magic_color_quaternary", pri);
        c.put("magic_color_bg", ThemeFullPack.withAlphaHex(pri, "4D"));
        c.put("magic_control_normal_3", ctrl3);
        c.put("magic_accent", acc);
        c.put("hwswitch_off_track_bg", trackOff);
        c.put("switch_track_off_bg_magic", trackOff);
        c.put("switch_off_disable_magic", ThemeFullPack.withAlphaHex(pri, "0E"));
        c.put("magic_color_fg_inverse", "#FFFFFFFF");
        c.put("magic_listcard_bg_translucent", card);
        c.put("magic_dialog_alert_button_text", ThemeFullPack.withAlphaHex(pri, "CC"));
        c.put("app_card_bg_color_blur", blurLight);
        c.put("app_card_bg_color_blur_light", blurLight);
        c.put("app_card_bg_color_blur_night", blurDark);
        c.put("dock_background_blur_color", blurLight);
        c.put("app_card_round_default_color", blurLight);
        c.put("magic_toolbar_bg", ThemeFullPack.withAlphaHex(card, "F2"));
        return c;
    }

    private static LinkedHashMap<String, String> hnContactsColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String acc = hnAccent(m, night);
        String accP = hnAccentPressed(m, night);
        String fabFg = hnOnAccent(m, night, acc);
        String bg = night ? m.surfaceDark : m.surfaceLight;
        String card = night ? m.surfaceCardDark : m.surfaceCardLight;
        String pri = night ? m.textPrimaryDark : m.textPrimaryLight;
        String call = m.dialerCallBtn;
        String callP = ThemeFullPack.blendHex(call, "#FF000000", 0.14);
        String sh = ThemeFullPack.withAlphaHex(pri, "4D");
        String trackOff = ThemeFullPack.blendHex(bg, pri, 0.10);
        String ctrl3 = ThemeFullPack.blendHex(bg, pri, 0.30);
        String segBg = ThemeFullPack.blendHex(bg, pri, 0.10);
        String gray2 = ThemeFullPack.blendHex(bg, pri, 0.05);
        String hint99 = ThemeFullPack.withAlphaHex(pri, "99");
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("hwfab_bg", acc);
        c.put("emui_fab_bg_normal", acc);
        c.put("hwfab_pressed", accP);
        c.put("emui_fab_bg_pressed", accP);
        c.put("hwfab_shadow_start", sh);
        c.put("emui_fab_shadow_start", sh);
        c.put("hwfab_shadow_end", sh);
        c.put("emui_fab_shadow_end", sh);
        c.put("dial_fab_backgrounp", call);
        c.put("dial_fab_backgrounp_pressed", callP);
        c.put("dial_fab_backgrounp_focue", call);
        c.put("dial_hwfab_shadow_start", ThemeFullPack.withAlphaHex(call, "4D"));
        c.put("dial_hwfab_shadow_end", ThemeFullPack.withAlphaHex(call, "4D"));
        c.put("hwfab_icon_start", fabFg);
        c.put("emui_fab_icon_start", fabFg);
        c.put("hwfab_icon_end", fabFg);
        c.put("emui_fab_icon_end", fabFg);
        c.put("contact_svg_icon_base_green_color_a", call);
        c.put("contact_svg_icon_base_grey_color_c", ThemeFullPack.blendHex(bg, pri, 0.16));
        c.put("bottom_tab_bg", card);
        c.put("tips_and_divider_color", ThemeFullPack.withAlphaHex(pri, "0C"));
        c.put("hwsubtab_emui_color_bg", TRANSPARENT);
        c.put("editor_default_avatar_element_icon", ThemeFullPack.withAlphaHex(card, "99"));
        c.put("hwsubtab_emui_subtab_text_on", acc);
        c.put("hwsubtab_indicator_color", acc);
        c.put("hwsubtab_emui_subtab_text_off", pri);
        c.put("background_change", "#00000002");
        c.put("hicall_recent_call_type_image", "#FFFFFFFF");
        c.put("hwdotspageindicator_emui_gray_3", pri);
        c.put("emui_accent", acc);
        c.put("familyname_overlay_list_divider", ThemeFullPack.withAlphaHex(pri, "1F"));
        c.put("divider_color", ThemeFullPack.withAlphaHex(pri, "14"));
        c.put("contacts_header_background", TRANSPARENT);
        c.put("hwsubtab_magic_subtab_text_off", pri);
        c.put("magic_accent", acc);
        c.put("hwsubtab_magic_subtab_text_on", acc);
        c.put("magic_fab_icon_start", fabFg);
        c.put("magic_fab_icon_end", fabFg);
        c.put("magic_fab_bg_normal", acc);
        c.put("magic_fab_shadow_start", sh);
        c.put("magic_fab_shadow_end", ThemeFullPack.withAlphaHex(acc, "4D"));
        c.put("magic_fab_bg_pressed", accP);
        c.put("hwdotspageindicator_magic_gray_3", pri);
        c.put("hwsubtab_magic_color_bg", TRANSPARENT);
        c.put("magic_bottombar_text_off", hint99);
        c.put("magic_bottombar_icon_off", hint99);
        c.put("magic_bottombar_text_on", acc);
        c.put("magic_bottombar_icon_on", acc);
        c.put("magic_color_primary", pri);
        c.put("magic_primary", pri);
        c.put("magic_color_4_500", call);
        c.put("magic_color_fg_inverse", "#FFFFFFFF");
        c.put("magic_color_text_secondary", hint99);
        c.put("magic_text_primary", pri);
        c.put("magic_functional_blue", acc);
        c.put("hnbannerpattern_background_color_gray", ThemeFullPack.withAlphaHex(pri, "0C"));
        c.put("magic_color_fg", pri);
        c.put("magic_grayblue_400", acc);
        c.put("magic_grayblue_50", card);
        c.put("magic_color_text_primary", ThemeFullPack.withAlphaHex(pri, "E5"));
        c.put("magic_color_bg_cardview", TRANSPARENT);
        c.put("magic_activated", acc);
        c.put("magic_color_secondary", pri);
        c.put("magic_color_bg", TRANSPARENT);
        c.put("magic_control_normal_3", ctrl3);
        c.put("hwswitch_off_track_bg", trackOff);
        c.put("switch_track_off_bg_magic", trackOff);
        c.put("switch_off_disable_magic", ThemeFullPack.withAlphaHex(pri, "0E"));
        c.put("magic_color_quaternary", pri);
        c.put("magic_subtab_line_on", acc);
        c.put("magic_subtab_text_on", acc);
        c.put("magic_toolbar_bg", ThemeFullPack.withAlphaHex(card, "F2"));
        c.put("magic_color_divider_horizontal", ThemeFullPack.withAlphaHex(pri, "33"));
        c.put("magic_clickeffic_default_color", ThemeFullPack.withAlphaHex(pri, "0D"));
        c.put("magic_listcard_bg_translucent", card);
        c.put("segment_radiobutton_bg", card);
        c.put("segment_radiogroup_bg", segBg);
        c.put("magic_gray_2", gray2);
        c.put("custom_card_blue_btn_bg", call);
        c.put("custom_card_icon_color", "#FFFFFFFF");
        c.put("custom_card_color_text_primary", ThemeFullPack.withAlphaHex(pri, "E5"));
        c.put("custom_card_text_primary_inverse", "#FFFFFFFF");
        c.put("custom_card_color_text_secondary", hint99);
        c.put("custom_card_icon_color1", "#FFFFFFFF");
        c.put("custom_card_tip_icon_color", call);
        c.put("custom_magic_accent_press", ThemeFullPack.withAlphaHex(call, "61"));
        c.put("custom_extra_small_card_dial_btn_bg_press", callP);
        c.put("custom_extra_small_card_dial_btn_bg", call);
        return c;
    }

    private static LinkedHashMap<String, String> hnMmsColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String acc = hnAccent(m, night);
        String accP = hnAccentPressed(m, night);
        String fabFg = hnOnAccent(m, night, acc);
        String bg = night ? m.surfaceDark : m.surfaceLight;
        String card = night ? m.surfaceCardDark : m.surfaceCardLight;
        String pri = night ? m.textPrimaryDark : m.textPrimaryLight;
        String outBg = m.mmsBubbleOut;
        String outTxt = m.mmsBubbleOutText;
        String trackOff = ThemeFullPack.blendHex(bg, pri, 0.10);
        String sh = ThemeFullPack.withAlphaHex(pri, "4D");
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("fab_new_message_bg_press", ThemeFullPack.withAlphaHex(pri, "1A"));
        c.put("color_gray_one", ThemeFullPack.withAlphaHex(card, "F2"));
        c.put("message_editor_background", ThemeFullPack.withAlphaHex(pri, "0D"));
        c.put("ic_switchsimcard_forecard_rcs_bg_color", acc);
        c.put("ic_switchsimcard_forecard_sms_bg_color", outBg);
        c.put("mms_color_primary_dark", card);
        c.put("messaeg_pop_text_color_send_sms_theme_adapter", outTxt);
        c.put("encrypt_pop_send_text_color", outTxt);
        c.put("messaeg_pop_text_color_send_rcs_theme_adapter", outTxt);
        c.put("message_pop_send_bg_color", outBg);
        c.put("duoqu_rcs_url_bg_color", card);
        c.put("magic_fab_icon_start", fabFg);
        c.put("magic_fab_icon_end", fabFg);
        c.put("magic_fab_bg_normal", acc);
        c.put("magic_fab_bg_pressed", accP);
        c.put("magic_fab_shadow_start", sh);
        c.put("magic_fab_shadow_end", sh);
        c.put("hwfab_shadow_start", sh);
        c.put("hwfab_shadow_end", sh);
        c.put("magic_color_4_translucent", outBg);
        c.put("magic_primary", pri);
        c.put("magic_color_primary", pri);
        c.put("magic_bottombar_text_off", pri);
        c.put("magic_functional_blue", acc);
        c.put("magic_card_bg_2", ThemeFullPack.withAlphaHex(card, "F2"));
        c.put("magic_color_secondary", pri);
        c.put("magic_color_bg", TRANSPARENT);
        c.put("magic_control_normal_3", ThemeFullPack.blendHex(bg, pri, 0.30));
        c.put("magic_accent", acc);
        c.put("hwswitch_off_track_bg", trackOff);
        c.put("switch_track_off_bg_magic", trackOff);
        c.put("switch_off_disable_magic", ThemeFullPack.withAlphaHex(pri, "0E"));
        c.put("magic_color_quaternary", ThemeFullPack.withAlphaHex(pri, "33"));
        c.put("magic_bottombar_icon_off", pri);
        c.put("magic_color_bg_cardview", TRANSPARENT);
        c.put("magic_functional_red", HN_RED);
        c.put("hwfab_icon_start", fabFg);
        c.put("hwfab_icon_end", fabFg);
        c.put("hwfab_bg", acc);
        c.put("magic_color_primary_translucent", card);
        c.put("magic_listcard_bg_translucent", card);
        c.put("magic_color_fg", pri);
        c.put("magic_gray_2", card);
        c.put("magic_toolbar_bg", ThemeFullPack.withAlphaHex(card, "F2"));
        return c;
    }

    private static LinkedHashMap<String, String> hnIncalluiColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String call = m.dialerCallBtn;
        String card = night ? m.surfaceCardDark : m.surfaceCardLight;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("decline_normal_color", HN_RED);
        c.put("answer_nornal_color", call);
        c.put("btn_redial_color_press", ThemeFullPack.withAlphaHex("#FFFFFFFF", "33"));
        c.put("magic_color_handup_translucent", HN_RED);
        c.put("magic_color_connected_translucent", call);
        c.put("magic_color_8_600_dark", ThemeFullPack.withAlphaHex(HN_RED, "E6"));
        c.put("magic_color_4_500_dark", ThemeFullPack.withAlphaHex(call, "E6"));
        c.put("magic_listcard_bg_translucent", card);
        return c;
    }

    private static LinkedHashMap<String, String> hnIncalluiHnextColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String inv = night ? m.surfaceDark : m.surfaceCardLight;
        String card = night ? m.surfaceCardDark : m.surfaceCardLight;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("magic_color_fg_inverse", inv);
        c.put("magic_primary_inverse", inv);
        c.put("magic_listcard_bg_translucent", card);
        return c;
    }

    private static LinkedHashMap<String, String> hnPhoneColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String acc = hnAccent(m, night);
        String bg = night ? m.surfaceDark : m.surfaceLight;
        String card = night ? m.surfaceCardDark : m.surfaceCardLight;
        String pri = night ? m.textPrimaryDark : m.textPrimaryLight;
        String trackOff = ThemeFullPack.blendHex(bg, pri, 0.10);
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("magic_color_primary", pri);
        c.put("magic_color_text_secondary", pri);
        c.put("magic_color_bg", ThemeFullPack.withAlphaHex(pri, "4D"));
        c.put("magic_control_normal_3", ThemeFullPack.blendHex(bg, pri, 0.30));
        c.put("magic_accent", acc);
        c.put("hwswitch_off_track_bg", trackOff);
        c.put("switch_track_off_bg_magic", trackOff);
        c.put("switch_off_disable_magic", ThemeFullPack.withAlphaHex(pri, "0E"));
        c.put("magic_color_quaternary", pri);
        c.put("magic_color_text_primary", pri);
        c.put("hwprogressbar_indeterminate_color", pri);
        c.put("magic_activated", acc);
        c.put("hwedittext_color_cursor", acc);
        c.put("magic_functional_blue", acc);
        c.put("magic_text_primary", pri);
        c.put("magic_text_hint", ThemeFullPack.withAlphaHex(pri, "99"));
        c.put("magic_listcard_bg_translucent", card);
        c.put("magic_toolbar_bg", ThemeFullPack.withAlphaHex(card, "F2"));
        return c;
    }

    private static LinkedHashMap<String, String> hnTelecomColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String card = night ? m.surfaceCardDark : m.surfaceCardLight;
        String pri = night ? m.textPrimaryDark : m.textPrimaryLight;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("magic_color_quaternary", pri);
        c.put("magic_listcard_bg_translucent", card);
        c.put("magic_toolbar_bg", ThemeFullPack.withAlphaHex(card, "F2"));
        return c;
    }

    private static LinkedHashMap<String, String> hnRecorderColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String acc = hnAccent(m, night);
        String bg = night ? m.surfaceDark : m.surfaceLight;
        String card = night ? m.surfaceCardDark : m.surfaceCardLight;
        String pri = night ? m.textPrimaryDark : m.textPrimaryLight;
        String trackOff = ThemeFullPack.blendHex(bg, pri, 0.10);
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("magic_color_text_primary", pri);
        c.put("magic_color_text_secondary", pri);
        c.put("magic_color_bg", ThemeFullPack.withAlphaHex(pri, "4D"));
        c.put("magic_control_normal_3", ThemeFullPack.blendHex(bg, pri, 0.30));
        c.put("magic_accent", acc);
        c.put("hwswitch_off_track_bg", trackOff);
        c.put("switch_track_off_bg_magic", trackOff);
        c.put("switch_off_disable_magic", ThemeFullPack.withAlphaHex(pri, "0E"));
        c.put("magic_color_quaternary", pri);
        c.put("magic_text_primary", pri);
        c.put("magic_color_divider_horizontal", ThemeFullPack.withAlphaHex(pri, "33"));
        c.put("magic_listcard_bg_translucent", card);
        c.put("magic_toolbar_bg", ThemeFullPack.withAlphaHex(card, "F2"));
        return c;
    }

    private static LinkedHashMap<String, String> hnFilemanagerColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String dk = m.surfaceDark;
        String dkCard = m.surfaceCardDark;
        String txtD = m.textPrimaryDark;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("widget_big_card_start", ThemeFullPack.blendHex(dkCard, txtD, 0.08));
        c.put("widget_big_card_end", dkCard);
        c.put("widget_small_card_item", ThemeFullPack.withAlphaHex(dk, "61"));
        c.put("widget_source_name", ThemeFullPack.withAlphaHex(txtD, "DB"));
        c.put("widget_lock_text_color", ThemeFullPack.withAlphaHex(txtD, "99"));
        c.put("widget_file_icon", m.accentSecondary);
        return c;
    }

    private static LinkedHashMap<String, String> hnDeskclockColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String txtD = m.textPrimaryDark;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("card_city_color", txtD);
        c.put("card_date_color", ThemeFullPack.withAlphaHex(txtD, "99"));
        return c;
    }

    private static LinkedHashMap<String, String> hnCalendarColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String dk = m.surfaceDark;
        String dkCard = m.surfaceCardDark;
        String dkHi = ThemeFullPack.blendHex(dkCard, m.textPrimaryDark, 0.06);
        String txtD = m.textPrimaryDark;
        String acc = hnAccent(m, night);
        String sec = m.accentSecondary;
        String lightAcc = ThemeFullPack.blendHex(txtD, acc, 0.22);
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("card_bg_start_custom_theme", dkHi);
        c.put("card_bg_end_custom_theme", dkCard);
        c.put("magic_color_text_primary_custom_theme", ThemeFullPack.withAlphaHex(txtD, "DB"));
        c.put("magic_color_text_tertiary_custom_theme", ThemeFullPack.withAlphaHex(txtD, "61"));
        c.put("magic_color_text_secondary_custom_theme", ThemeFullPack.withAlphaHex(txtD, "99"));
        c.put("magic_accent_custom_theme", lightAcc);
        c.put("magic_text_primary_inverse_custom_theme", dk);
        c.put("holiday_text_custom_theme", sec);
        c.put("magic_functional_blue_custom_theme", acc);
        c.put("magic_button_default_custom_theme", ThemeFullPack.withAlphaHex(txtD, "19"));
        c.put("card_calendar_icon_color_custom_theme", dk);
        c.put("card_calendar_bg_color_custom_theme", lightAcc);
        c.put("magic_activated_custom_theme", lightAcc);
        c.put("join_meeting_center_color_custom_theme", dk);
        c.put("magic_functional_red_custom_theme", acc);
        c.put("card_loading_date_background_custom_theme", ThemeFullPack.withAlphaHex(txtD, "0C"));
        c.put("magic_color_divider_horizontal_custom_theme", ThemeFullPack.withAlphaHex(txtD, "33"));
        c.put("widget_div_color_custom_theme", ThemeFullPack.withAlphaHex(txtD, "0C"));
        c.put("magic_color_bg_custom_theme", dk);
        c.put("widget_circleshadow_shadow_custom_theme", TRANSPARENT);
        c.put("widget_col_line_custom_theme", sec);
        c.put("magic_placeholder_inverse_custom_theme", acc);
        c.put("desktop_card_bg_gradient_start_custom_theme", dkCard);
        c.put("desktop_card_bg_gradient_end_custom_theme", dkHi);
        c.put("today_card_simple_icon_bg_start_color_custom_theme", sec);
        c.put("today_card_simple_icon_bg_end_color_custom_theme", ThemeFullPack.blendHex(txtD, acc, 0.08));
        c.put("desktop_tomorrow_card_bg_gradient_start_custom_theme", dkCard);
        c.put("desktop_tomorrow_card_bg_gradient_end_custom_theme", dkHi);
        c.put("tomorrow_card_simple_icon_bg_start_color_custom_theme", dkCard);
        c.put("tomorrow_card_simple_icon_bg_end_color_custom_theme", dkHi);
        c.put("magic_color_fg_inverse_dark_custom_theme", dk);
        c.put("magic_accent_dark_custom_theme", m.accentDark);
        c.put("magic_clickeffic_default_color_custom_theme", acc);
        return c;
    }

    private static LinkedHashMap<String, String> hnNotepadColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String dk = m.surfaceDark;
        String dkCard = m.surfaceCardDark;
        String txtD = m.textPrimaryDark;
        String acc = hnAccent(m, night);
        String headEnd = ThemeFullPack.blendHex(acc, m.accentSecondary, 0.35);
        String rowDot = ThemeFullPack.blendHex(dkCard, txtD, 0.32);
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("magic_launchercard_public_bg_color_start", ThemeFullPack.blendHex(dkCard, txtD, 0.06));
        c.put("magic_launchercard_public_bg_color_end", dkCard);
        c.put("widget_head_color_start", acc);
        c.put("widget_head_color_end", headEnd);
        c.put("widget_head_title_color", ThemeFullPack.withAlphaHex(m.qsIconActive, "E5"));
        c.put("magic_launchercard_public_color_text_primary", ThemeFullPack.withAlphaHex(txtD, "DB"));
        c.put("magic_launchercard_public_color_text_secondary", ThemeFullPack.withAlphaHex(txtD, "99"));
        c.put("widget_head_circle", ThemeFullPack.withAlphaHex(m.qsIconActive, "61"));
        c.put("widget_note_add_magic_primary_inverse", ThemeFullPack.withAlphaHex(m.textPrimaryLight, "E5"));
        c.put("widget_line_color", ThemeFullPack.withAlphaHex(txtD, "1F"));
        c.put("widget_row_circle", rowDot);
        c.put("widget_row_circle_shadow", rowDot);
        c.put("widget_app_lock_magic_primary", ThemeFullPack.withAlphaHex(txtD, "33"));
        c.put("widget_edit_card_magic_color_bg", dk);
        c.put("widget_edit_card_item_press_bg", ThemeFullPack.withAlphaHex(txtD, "19"));
        return c;
    }

    private static LinkedHashMap<String, String> hnNotificationColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String acc = hnAccent(m, night);
        String card = night ? m.surfaceCardDark : m.surfaceCardLight;
        String pri = night ? m.textPrimaryDark : m.textPrimaryLight;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("hnnotification_center_theme_color", acc);
        c.put("hnnotification_accent", acc);
        c.put("hnnotification_default_color", card);
        c.put("hnnotification_icon_color", pri);
        c.put("magic_listcard_bg_translucent", card);
        c.put("magic_color_text_primary", pri);
        c.put("magic_color_text_secondary", ThemeFullPack.withAlphaHex(pri, "99"));
        return c;
    }

    private static LinkedHashMap<String, String> hnPhotosColors(ThemeArchive.FullThemeMeta m, boolean night) {
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("widget_main_text", ThemeFullPack.withAlphaHex(m.textPrimaryDark, "99"));
        return c;
    }

    private static LinkedHashMap<String, String> hnSystemmanagerColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String dkCard = m.surfaceCardDark;
        String dkEnd = ThemeFullPack.blendHex(dkCard, m.textPrimaryDark, 0.14);
        String txtD = m.textPrimaryDark;
        String acc = hnAccent(m, night);
        String btnTxt = ThemeFullPack.blendHex(m.surfaceDark, acc, 0.25);
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("card_space_bg_start", dkCard);
        c.put("card_space_bg_end", dkEnd);
        c.put("card_space_bg_start_red", dkCard);
        c.put("card_space_bg_end_red", dkEnd);
        c.put("card_empty_placeholder", ThemeFullPack.withAlphaHex(acc, "8F"));
        c.put("card_data_color", txtD);
        c.put("card_data_sec_color", ThemeFullPack.withAlphaHex(txtD, "99"));
        c.put("magic_launchercard_public_bg_color_start", dkCard);
        c.put("magic_launchercard_public_bg_color_end", ThemeFullPack.blendHex(dkCard, txtD, 0.20));
        c.put("magic_launchercard_public_btn_bg", acc);
        c.put("magic_launchercard_public_btn_text_icon", btnTxt);
        c.put("magic_launchercard_public_color_text_primary", ThemeFullPack.withAlphaHex(txtD, "DB"));
        c.put("magic_launchercard_public_color_text_secondary", ThemeFullPack.withAlphaHex(txtD, "99"));
        return c;
    }

    private static LinkedHashMap<String, String> hnPhoneserviceColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String dk = m.surfaceDark;
        String dkCard = m.surfaceCardDark;
        String dkHi = ThemeFullPack.blendHex(dkCard, m.textPrimaryDark, 0.08);
        String txtD = m.textPrimaryDark;
        String acc = hnAccent(m, night);
        String regionBg = ThemeFullPack.blendHex(dkCard, acc, 0.18);
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("magic_myhonor_widget_bg_start_color", dkHi);
        c.put("magic_myhonor_widget_bg_end_color", dkCard);
        c.put("magic_myhonor_widget_button_bg_color", acc);
        c.put("magic_myhonor_widget_button_text_color", dk);
        c.put("magic_myhonor_widget_title_text_color", ThemeFullPack.withAlphaHex(txtD, "DB"));
        c.put("magic_myhonor_widget_more_bg_color", ThemeFullPack.withAlphaHex(txtD, "99"));
        c.put("magic_myhonor_widget_more_text_color", ThemeFullPack.withAlphaHex(txtD, "99"));
        c.put("magic_myhonor_widget_text_color", ThemeFullPack.withAlphaHex(txtD, "DB"));
        c.put("magic_myhonor_widget_sub_text_color", ThemeFullPack.withAlphaHex(txtD, "99"));
        c.put("magic_myhonor_gift_middle_card_bg_left_color", dkHi);
        c.put("magic_myhonor_gift_middle_card_bg_right_color", dkCard);
        c.put("magic_myhonor_widget_button_regions_bg_color", regionBg);
        c.put("magic_myhonor_widget_button_regions_text_color", acc);
        c.put("magic_myhonor_widget_white_card_bg_start_color", dkHi);
        c.put("magic_myhonor_widget_white_card_bg_end_color", dkCard);
        return c;
    }

    private static LinkedHashMap<String, String> hnHealthColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String dkCard = m.surfaceCardDark;
        String dkHi = ThemeFullPack.blendHex(dkCard, m.textPrimaryDark, 0.08);
        String txtD = m.textPrimaryDark;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("step_widget_magic_color_blur_card_extrathick_start", dkCard);
        c.put("step_widget_magic_color_blur_card_extrathick_end", dkHi);
        c.put("step_widget_magic_color_text_secondary", txtD);
        c.put("step_widget_magic_color_text_primary", ThemeFullPack.withAlphaHex(txtD, "CC"));
        c.put("step_widget_three_ring_step_bg", ThemeFullPack.withAlphaHex(HN_STEP_ORANGE, "4D"));
        c.put("step_widget_three_ring_step_ring_start", ThemeFullPack.withAlphaHex(HN_STEP_ORANGE, "D9"));
        c.put("step_widget_three_ring_step_ring_end", ThemeFullPack.withAlphaHex(HN_STEP_ORANGE_END, "D9"));
        c.put("step_widget_three_ring_step_icon", HN_STEP_ORANGE);
        c.put("step_widget_three_ring_calorie_bg", ThemeFullPack.withAlphaHex(HN_CALORIE_AMBER, "4D"));
        c.put("step_widget_three_ring_calorie_ring_start", ThemeFullPack.withAlphaHex(HN_CALORIE_AMBER, "D9"));
        c.put("step_widget_three_ring_calorie_ring_end", ThemeFullPack.withAlphaHex(HN_CALORIE_AMBER_END, "D9"));
        c.put("step_widget_three_ring_calorie_icon", HN_CALORIE_AMBER);
        c.put("step_widget_three_ring_strength_bg", ThemeFullPack.withAlphaHex(HN_STRENGTH_BLUE, "4D"));
        c.put("step_widget_three_ring_strength_ring_start", ThemeFullPack.withAlphaHex(HN_STRENGTH_BLUE, "D9"));
        c.put("step_widget_three_ring_strength_ring_end", ThemeFullPack.withAlphaHex(HN_STRENGTH_BLUE_END, "D9"));
        c.put("step_widget_three_ring_strength_icon", ThemeFullPack.withAlphaHex(HN_STRENGTH_BLUE_END, "D9"));
        return c;
    }

    private static LinkedHashMap<String, String> hnMagichomeColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String dkCard = m.surfaceCardDark;
        String dkEnd = ThemeFullPack.blendHex(dkCard, m.textPrimaryDark, 0.14);
        String txtD = m.textPrimaryDark;
        String acc = hnAccent(m, night);
        String btnTxt = ThemeFullPack.blendHex(m.surfaceDark, acc, 0.25);
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("magic_launchercard_bg_aispace_start", dkCard);
        c.put("magic_launchercard_bg_aispace_end", dkEnd);
        c.put("magic_launchercard_public_btn_bg", acc);
        c.put("magic_launchercard_public_btn_text_icon", btnTxt);
        c.put("magic_launchercard_public_color_text_primary", txtD);
        c.put("magic_launchercard_public_color_text_secondary", ThemeFullPack.withAlphaHex(txtD, "99"));
        c.put("magic_launchercard_public_color_eartext_primary", ThemeFullPack.withAlphaHex(txtD, "DB"));
        c.put("magic_color_secondary", ThemeFullPack.withAlphaHex(txtD, "DB"));
        c.put("magic_launchercard_bg_earphone", ThemeFullPack.withAlphaHex(txtD, "DB"));
        c.put("magic_launchercard_public_blur_1", ThemeFullPack.withAlphaHex(dkEnd, "9E"));
        c.put("magic_launchercard_public_color_control_normal", ThemeFullPack.withAlphaHex(txtD, "33"));
        c.put("magic_launchercard_bg_family_start", dkCard);
        c.put("magic_launchercard_bg_family_end", dkEnd);
        c.put("magic_launchercard_bg_family_btn_corner_bg", acc);
        c.put("magic_launchercard_public_color_primary", ThemeFullPack.withAlphaHex(txtD, "DB"));
        c.put("magic_launchercard_public_color_secondary", ThemeFullPack.withAlphaHex(txtD, "99"));
        return c;
    }

    private static LinkedHashMap<String, String> hnParentcontrolColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String dkCard = m.surfaceCardDark;
        String dkHi = ThemeFullPack.blendHex(dkCard, m.textPrimaryDark, 0.08);
        String txtD = m.textPrimaryDark;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("magic_launchercard_public_bg_color_start", dkHi);
        c.put("magic_launchercard_public_bg_color_end", dkCard);
        c.put("magic_launchercard_public_color_text_primary", ThemeFullPack.withAlphaHex(txtD, "DB"));
        c.put("card_app_usage_others", ThemeFullPack.withAlphaHex(txtD, "33"));
        c.put("magic_launchercard_public_color_text_secondary", ThemeFullPack.withAlphaHex(txtD, "99"));
        c.put("card_no_used", ThemeFullPack.withAlphaHex(txtD, "1A"));
        return c;
    }

    private static LinkedHashMap<String, String> hnAssistantColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String dk = m.surfaceDark;
        String dkCard = m.surfaceCardDark;
        String dkHi = ThemeFullPack.blendHex(dkCard, m.textPrimaryDark, 0.08);
        String dkEnd = ThemeFullPack.blendHex(dkCard, m.textPrimaryDark, 0.14);
        String txtD = m.textPrimaryDark;
        String acc = hnAccent(m, night);
        String sec = m.accentSecondary;
        String lightAcc = ThemeFullPack.blendHex(txtD, acc, 0.22);
        String btnTxt = ThemeFullPack.blendHex(dk, acc, 0.25);
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("magic_launchercard_public_color_text_primary", ThemeFullPack.withAlphaHex(txtD, "DB"));
        c.put("magic_launchercard_public_color_text_secondary", ThemeFullPack.withAlphaHex(txtD, "99"));
        c.put("magic_launchercard_public_bg_color2_start", dkCard);
        c.put("magic_launchercard_public_bg_color2_end", dkHi);
        c.put("magic_launchercard_public_btn_bg_1", lightAcc);
        c.put("magic_launchercard_public_btn_text_icon_2", dk);
        c.put("train_lauchered_background_color_start", dkCard);
        c.put("train_lauchered_background_color_end", dkHi);
        c.put("magic_launchercard_public_btn_text_icon_3", dk);
        c.put("magic_launchercard_public_bg_color_start", dkCard);
        c.put("magic_launchercard_public_bg_color_end", dkHi);
        c.put("magic_launchercard_public_color_4", lightAcc);
        c.put("magic_launchercard_public_btn_text_icon", dk);
        c.put("magic_launchercard_bg_repayment_start", dkCard);
        c.put("magic_launchercard_bg_repayment_end", dkEnd);
        c.put("magic_repayment_right_btn_bg", acc);
        c.put("magic_repayment_left_btn_bg", ThemeFullPack.withAlphaHex(txtD, "0C"));
        c.put("repayment_to_repay_text_color", btnTxt);
        c.put("repayment_repaid_text_color", ThemeFullPack.withAlphaHex(txtD, "33"));
        c.put("magic_repayment_card_line_bg", ThemeFullPack.withAlphaHex(txtD, "33"));
        c.put("express_magic_launchercard_public_bg_color6_start", dkCard);
        c.put("express_magic_launchercard_public_bg_color6_end", dkHi);
        c.put("express_magic_color_fg_inverse", sec);
        c.put("magic_launchercard_public_btn_text_icon_6", btnTxt);
        c.put("express_color_new_ux", dk);
        c.put("magic_color_fg_inverse", lightAcc);
        c.put("magic_launchercard_public_color_1", sec);
        c.put("magic_launchercard_public_btn_bg_2", ThemeFullPack.withAlphaHex(txtD, "19"));
        c.put("magic_launchercard_public_bg_color5_start", dkCard);
        c.put("magic_launchercard_public_bg_color5_end", dkHi);
        c.put("magic_launchercard_public_btn_text_icon_5", dk);
        c.put("magic_launchercard_bg_movie_start", dkCard);
        c.put("magic_launchercard_bg_movie_end", dkHi);
        c.put("custom_movie_guide_bind_start_color", dkCard);
        c.put("custom_movie_guide_bind_mid_color", dkCard);
        c.put("custom_movie_guide_bind_end_color", dkHi);
        c.put("magic_color_8_600", acc);
        c.put("magic_color_8_600_light", sec);
        c.put("custom_movie_card_fail_bg", ThemeFullPack.withAlphaHex(dkCard, "9E"));
        c.put("magic_launchercard_bg_battery_start", dkCard);
        c.put("magic_launchercard_bg_battery_end", dkHi);
        c.put("magic_functional_red", HN_RED);
        c.put("magic_color_10", HN_CALORIE_AMBER_END);
        c.put("magic_color_connected", HN_GREEN);
        c.put("charge_progress_outer_ring", ThemeFullPack.withAlphaHex(txtD, "19"));
        c.put("magic_launchercard_public_btn_icon_bg", ThemeFullPack.withAlphaHex(dk, "33"));
        c.put("magic_icon_color_inverse", ThemeFullPack.withAlphaHex(txtD, "E5"));
        c.put("magic_launchercard_public_bg_color2_1_start", dkCard);
        c.put("magic_launchercard_public_bg_color2_1_end", dkHi);
        c.put("magic_launchercard_public_btn_bg", acc);
        c.put("navigation_accent", lightAcc);
        c.put("navigation_fg_inverse", dk);
        c.put("navigation_primary_inverse", dk);
        c.put("navigation_color_text_primary", txtD);
        c.put("navigation_color_text_secondary", ThemeFullPack.withAlphaHex(txtD, "99"));
        return c;
    }

    private static LinkedHashMap<String, String> hnAppColors(ThemeArchive.FullThemeMeta m, boolean night) {
        String acc = night ? m.accentDark : m.accent;
        String bg = night ? m.surfaceDark : m.surfaceLight;
        String card = night ? m.surfaceCardDark : m.surfaceCardLight;
        String pri = night ? m.textPrimaryDark : m.textPrimaryLight;
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("magic_color_bg", bg);
        c.put("magic_card_bg", card);
        c.put("magic_listcard_bg_translucent", card);
        c.put("magic_toolbar_bg", ThemeFullPack.withAlphaHex(card, "F2"));
        c.put("magic_accent", acc);
        c.put("magic_color_text_primary", pri);
        c.put("magic_color_text_secondary", ThemeFullPack.withAlphaHex(pri, "99"));
        c.put("magic_color_divider_horizontal", ThemeFullPack.withAlphaHex(pri, "26"));
        return c;
    }

    private static void hnPairXml(LinkedHashMap<String, byte[]> files,
                                  LinkedHashMap<String, String> dayColors,
                                  LinkedHashMap<String, String> nightColors) {
        byte[] dayXml = utf8(ThemeFullPack.colorXml("resources", dayColors));
        byte[] nightXml = (nightColors == null) ? dayXml : utf8(ThemeFullPack.colorXml("resources", nightColors));
        files.put("theme.xml", dayXml);
        files.put("night/theme.xml", nightXml);
    }

    static int writeHonor(ThemeArchive.Renderer r, ThemeZip outer, ThemeArchive.FullThemeMeta m,
                          ThemeArchive.DynamicMeta dynMeta, File tempDir,
                          BooleanSupplier cancelled) throws IOException {
        String var = m.styleVariant;
        String acc = m.accent;
        String bgL = m.surfaceLight;
        String bgD = m.surfaceDark;
        String cardL = m.surfaceCardLight;
        String cardD = m.surfaceCardDark;
        String priL = m.textPrimaryLight;
        String priD = m.textPrimaryDark;
        String borderL = ThemeFullPack.blendHex(bgL, priL, 0.14);
        String borderD = ThemeFullPack.blendHex(bgD, priD, 0.18);

        byte[] hnextL = utf8(ThemeFullPack.colorXml("resources", hnFrameworkColors(m, false, null)));
        byte[] hnextD = utf8(ThemeFullPack.colorXml("resources", hnFrameworkColors(m, true, null)));
        byte[] hnextSubL = utf8(ThemeFullPack.colorXml("resources", hnFrameworkColors(m, false, HN_SUBTAB_EXTRAS)));
        byte[] hnextSubD = utf8(ThemeFullPack.colorXml("resources", hnFrameworkColors(m, true, HN_SUBTAB_EXTRAS)));

        byte[] homePreview = ThemeFullPack.renderFullPreviewBytes(r, "home", 1080, 2160, false);
        byte[] lockPreview = ThemeFullPack.renderFullPreviewBytes(r, "lock", 1080, 2160, false);
        byte[] landPreview = ThemeFullPack.renderFullPreviewBytes(r, "land", 2560, 1600, false);
        byte[] lockWall = ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_LOCK, 1080, 2160, false);
        requirePut(outer, "wallpaper/home_wallpaper_0.jpg", ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_HOME_LIGHT, 2160, 2160, false), false);
        requirePut(outer, "wallpaper/unlock_wallpaper_0.jpg", lockWall, false);
        if (ThemeFullPack.hasAsset(r, ThemeFullPack.WALL_HOME_DARK)) {
            requirePut(outer, "wallpaper/home_dark_wallpaper_0.jpg", ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_HOME_DARK, 2160, 2160, false), false);
        }
        writeDynamicUnlock(r, outer, m, lockWall, hnUnlockXml());

        requirePut(outer, "preview/cover.jpg", ThemeFullPack.renderFullPreviewBytes(r, "home", 1080, 1920, false), false);
        requirePut(outer, "preview/icon_small.jpg", ThemeFullPack.renderFullPreviewBytes(r, "icons", 510, 345, false), false);
        requirePut(outer, "preview/icon_small_1.jpg", ThemeFullPack.renderFullPreviewBytes(r, "icons", 640, 640, false), false);
        requirePut(outer, "preview/preview_icons_0.jpg", homePreview, false);
        requirePut(outer, "preview/preview_icons_1.jpg", ThemeFullPack.renderFullPreviewBytes(r, "icons2", 1080, 2160, false), false);
        requirePut(outer, "preview/preview_unlock_0.jpg", lockPreview, false);
        requirePut(outer, "preview/preview_widget_0.jpg", homePreview, false);
        requirePut(outer, "preview/preview_widget_1.jpg", ThemeFullPack.renderFullPreviewBytes(r, "icons2", 1080, 2160, false), false);
        requirePut(outer, "preview/preview_land_icons_0.jpg", landPreview, false);
        requirePut(outer, "preview/preview_land_unlock_0.jpg", ThemeFullPack.renderAsset(r, ThemeFullPack.WALL_LAND, 2560, 1600, false), false);
        requirePut(outer, "preview/preview_land_widget_0.jpg", landPreview, false);

        int modules = 0;
        boolean hasThumb = ThemeFullPack.hasAsset(r, "theme/seek_thumb.png");
        byte[] thumb120 = hasThumb ? ThemeFullPack.renderAsset(r, "theme/seek_thumb.png", 120, 120, true) : null;
        byte[] thumb96 = hasThumb ? ThemeFullPack.renderAsset(r, "theme/seek_thumb.png", 96, 96, true) : null;

        // 1. framework-res-hnext
        LinkedHashMap<String, byte[]> fw = new LinkedHashMap<>();
        fw.put("theme.xml", hnextL);
        fw.put("night/theme.xml", hnextD);
        fw.put("res/drawable-xxhdpi/background_magic.9.png", ThemeFullPack.renderSolidNinePatchPair(16, 16, bgL, null, null)[1]);
        fw.put("res/drawable-night-xxhdpi/background_magic.9.png", ThemeFullPack.renderSolidNinePatchPair(16, 16, bgD, null, null)[1]);
        fw.put("res/drawable-xxhdpi/bg_edittext_item.9.png", ThemeFullPack.renderCardNinePatchPair(154, 129, cardL, borderL, 18, var, 2, 16, 12)[1]);
        fw.put("res/drawable-night-xxhdpi/bg_edittext_item.9.png", ThemeFullPack.renderCardNinePatchPair(154, 129, cardD, borderD, 18, var, 2, 16, 12)[1]);
        fw.put("res/drawable-xxhdpi/spinner_menu.9.png", ThemeFullPack.renderCardNinePatchPair(260, 118, cardL, borderL, 22, var, 2, 18, 12)[1]);
        fw.put("res/drawable-night-xxhdpi/spinner_menu.9.png", ThemeFullPack.renderCardNinePatchPair(260, 118, cardD, borderD, 22, var, 2, 18, 12)[1]);
        fw.put("res/drawable-xxhdpi/search_bg_normal.9.png", ThemeFullPack.renderSoftPillPair(144, 108, cardL, borderL, 54)[1]);
        fw.put("res/drawable-night-xxhdpi/search_bg_normal.9.png", ThemeFullPack.renderSoftPillPair(144, 108, cardD, borderD, 54)[1]);
        fw.put("res/drawable-xxhdpi/search_bg_actived.9.png", ThemeFullPack.renderSoftPillPair(144, 108, cardL, acc, 54)[1]);
        fw.put("res/drawable-night-xxhdpi/search_bg_actived.9.png", ThemeFullPack.renderSoftPillPair(144, 108, cardD, acc, 54)[1]);
        fw.put("res/drawable-xxhdpi/textfield_default_bubble_magic.9.png", ThemeFullPack.renderCardNinePatchPair(144, 108, cardL, borderL, 20, var, 2, 16, 12)[1]);
        fw.put("res/drawable-night-xxhdpi/textfield_default_bubble_magic.9.png", ThemeFullPack.renderCardNinePatchPair(144, 108, cardD, borderD, 20, var, 2, 16, 12)[1]);
        fw.put("res/drawable-xxhdpi/bg_scrollbar.9.png", ThemeFullPack.renderSoftPillPair(48, 36, ThemeFullPack.withAlphaHex(priL, "33"), TRANSPARENT, 12)[1]);
        fw.put("res/drawable-night-xxhdpi/bg_scrollbar.9.png", ThemeFullPack.renderSoftPillPair(48, 36, ThemeFullPack.withAlphaHex(priD, "33"), TRANSPARENT, 12)[1]);
        fw.put("res/drawable-xxhdpi/bg_scrollbar_horizontal.9.png", ThemeFullPack.renderSoftPillPair(84, 48, ThemeFullPack.withAlphaHex(priL, "33"), TRANSPARENT, 12)[1]);
        fw.put("res/drawable-night-xxhdpi/bg_scrollbar_horizontal.9.png", ThemeFullPack.renderSoftPillPair(84, 48, ThemeFullPack.withAlphaHex(priD, "33"), TRANSPARENT, 12)[1]);
        fw.put("res/drawable-xxhdpi/progress_bg_magic.9.png", ThemeFullPack.renderSoftPillPair(24, 72, ThemeFullPack.withAlphaHex(priL, "19"), TRANSPARENT, 12)[1]);
        fw.put("res/drawable-night-xxhdpi/progress_bg_magic.9.png", ThemeFullPack.renderSoftPillPair(24, 72, ThemeFullPack.withAlphaHex(priD, "26"), TRANSPARENT, 12)[1]);
        fw.put("res/drawable-xxhdpi/progress_primary_magic.9.png", ThemeFullPack.renderSoftPillPair(24, 72, acc, TRANSPARENT, 12)[1]);
        fw.put("res/drawable-night-xxhdpi/progress_primary_magic.9.png", ThemeFullPack.renderSoftPillPair(24, 72, acc, TRANSPARENT, 12)[1]);
        fw.put("res/drawable-xxhdpi/button_big_bg_stroked.9.png", ThemeFullPack.renderCardNinePatchPair(144, 108, cardL, borderL, 54, var, 2, 20, 12)[1]);
        fw.put("res/drawable-night-xxhdpi/button_big_bg_stroked.9.png", ThemeFullPack.renderCardNinePatchPair(144, 108, cardD, borderD, 54, var, 2, 20, 12)[1]);
        fw.put("res/drawable-xxhdpi/button_big_bg_stroked_pressed.9.png", ThemeFullPack.renderCardNinePatchPair(144, 108, ThemeFullPack.blendHex(cardL, priL, 0.08), borderL, 54, var, 2, 20, 12)[1]);
        fw.put("res/drawable-night-xxhdpi/button_big_bg_stroked_pressed.9.png", ThemeFullPack.renderCardNinePatchPair(144, 108, ThemeFullPack.blendHex(cardD, priD, 0.12), borderD, 54, var, 2, 20, 12)[1]);
        fw.put("res/drawable-xxhdpi/button_big_bg_stroked_disable.9.png", ThemeFullPack.renderCardNinePatchPair(144, 108, ThemeFullPack.withAlphaHex(cardL, "99"), ThemeFullPack.withAlphaHex(borderL, "66"), 54, var, 2, 20, 12)[1]);
        fw.put("res/drawable-night-xxhdpi/button_big_bg_stroked_disable.9.png", ThemeFullPack.renderCardNinePatchPair(144, 108, ThemeFullPack.withAlphaHex(cardD, "99"), ThemeFullPack.withAlphaHex(borderD, "66"), 54, var, 2, 20, 12)[1]);
        putCard9Pair(fw, "dialog_full_magic.9.png", 180, 140, cardL, borderL, cardD, borderD, 28, var, 18, 16);
        if (thumb120 != null) {
            for (String nm : new String[]{"scrubber_control_normal_magic.png", "scrubber_control_pressed_magic.png", "scrubber_control_disabled_magic.png"}) {
                fw.put("res/drawable-xxhdpi/" + nm, thumb120);
                fw.put("res/drawable-night-xxhdpi/" + nm, thumb120);
            }
        }
        putDayNightImg(fw, r, "theme/switch_track_on.png", "switch_track_on_magic.png", 150, 90);
        putDayNightImg(fw, r, "theme/switch_track_off.png", "switch_track_off_magic.png", 150, 90);
        putDayNightImg(fw, r, "theme/switch_thumb_normal.png", "switch_thumb_normal_magic.png", 60, 60);
        putDayNightImg(fw, r, "theme/switch_thumb_disabled.png", "switch_thumb_disabled_magic.png", 60, 60);
        putDayNightImg(fw, r, "theme/check_on.png", "btn_check_on_magic.png", 72, 72);
        putDayNightImg(fw, r, "theme/check_off.png", "btn_check_off_magic.png", 72, 72);
        putDayNightImg(fw, r, "theme/radio_on.png", "btn_radio_on_magic.png", 72, 72);
        putDayNightImg(fw, r, "theme/radio_off.png", "btn_radio_off_magic.png", 72, 72);
        ThemeFullPack.putNestedZip(outer, "framework-res-hnext", tempDir, fw, cancelled);
        modules++;

        // 2. com.android.systemui
        LinkedHashMap<String, byte[]> sysui = new LinkedHashMap<>();
        sysui.put("theme.xml", utf8(ThemeFullPack.colorXml("resources", hnSysuiColors(m, false))));
        sysui.put("night/theme.xml", utf8(ThemeFullPack.colorXml("resources", hnSysuiColors(m, true))));
        sysui.put("framework-res-hnext/theme.xml", utf8(ThemeFullPack.colorXml("resources", hnFrameworkColors(m, false, HN_SYSUI_HNEXT_EXTRAS))));
        sysui.put("framework-res-hnext/night/theme.xml", utf8(ThemeFullPack.colorXml("resources", hnFrameworkColors(m, true, HN_SYSUI_HNEXT_EXTRAS))));
        sysui.put("res/drawable-xxhdpi/volume_popup.9.png", ThemeFullPack.renderCardNinePatchPair(234, 134, cardL, borderL, 28, var, 2, 18, 16)[1]);
        sysui.put("res/drawable-night-xxhdpi/volume_popup.9.png", ThemeFullPack.renderCardNinePatchPair(234, 134, cardD, borderD, 28, var, 2, 18, 16)[1]);
        putCard9Pair(sysui, "volume_panel_card.9.png", 180, 240, cardL, borderL, cardD, borderD, 32, var, 18, 18);
        putCard9Pair(sysui, "media_card_bg.9.png", 200, 120, cardL, borderL, cardD, borderD, 28, var, 18, 14);
        putCard9Pair(sysui, "control_center_card_bg.9.png", 200, 140, cardL, borderL, cardD, borderD, 30, var, 18, 16);
        if (thumb96 != null) {
            sysui.put("res/drawable-xxhdpi/ic_seekbar_thumb.png", thumb96);
            sysui.put("res/drawable-night-xxhdpi/ic_seekbar_thumb.png", thumb96);
        }
        for (String[] vol : VOL_ICON_MAP) {
            putImgIfPresent(sysui, r, "theme/vol/vol_" + vol[0] + "_light.png", "res/drawable-xxhdpi/" + vol[1], 84, 84);
            putImgIfPresent(sysui, r, "theme/vol/vol_" + vol[0] + "_dark.png", "res/drawable-night-xxhdpi/" + vol[1], 84, 84);
        }
        putImgIfPresent(sysui, r, "theme/volume_panel_bg.png", "res/drawable-xxhdpi/volume_panel_bg.png", 200, 420);
        putImgIfPresent(sysui, r, "theme/media_player_bg.png", "res/drawable-xxhdpi/media_player_bg.png", 540, 240);
        putDayNightImg(sysui, r, "theme/lock_pin_key_bg.png", "keyguard_pin_key_bg.png", 144, 144);
        putDayNightImg(sysui, r, "theme/lock_pin_dot_empty.png", "keyguard_pin_dot_empty.png", 44, 44);
        putDayNightImg(sysui, r, "theme/lock_pin_dot_filled.png", "keyguard_pin_dot_filled.png", 44, 44);
        putDayNightImg(sysui, r, "theme/fp_icon.png", "fp_icon.png", 144, 144);
        putDayNightImg(sysui, r, "theme/fp_ring.png", "fp_ring.png", 216, 216);
        putDayNightImg(sysui, r, "theme/aod_emblem.png", "aod_emblem.png", 240, 240);
        ThemeFullPack.putNestedZip(outer, "com.android.systemui", tempDir, sysui, cancelled);
        modules++;

        // 3. com.hihonor.android.launcher
        LinkedHashMap<String, byte[]> launcher = new LinkedHashMap<>();
        launcher.put("theme.xml", utf8(ThemeFullPack.colorXml("resources", hnLauncherColors(m, dynMeta, false))));
        launcher.put("night/theme.xml", utf8(ThemeFullPack.colorXml("resources", hnLauncherColors(m, dynMeta, true))));
        launcher.put("framework-res-hnext/theme.xml", utf8(ThemeFullPack.colorXml("resources", hnFrameworkColors(m, false, HN_LAUNCHER_HNEXT_EXTRAS))));
        launcher.put("framework-res-hnext/night/theme.xml", utf8(ThemeFullPack.colorXml("resources", hnFrameworkColors(m, true, HN_LAUNCHER_HNEXT_EXTRAS))));
        putCard9Pair(launcher, "popup_menu_bg.9.png", 160, 120, cardL, borderL, cardD, borderD, 24, var, 16, 14);
        putImgIfPresent(launcher, r, "theme/folder_bg.png", "res/drawable-xxhdpi/folder_bg.png", 256, 256);
        putImgIfPresent(launcher, r, "theme/folder_bg_dark.png", "res/drawable-night-xxhdpi/folder_bg.png", 256, 256);
        putImgIfPresent(launcher, r, "theme/folder_icon_cover.png", "res/drawable-xxhdpi/folder_icon_cover.png", 204, 204);
        putImgIfPresent(launcher, r, "theme/dock_bar_bg.png", "res/drawable-xxhdpi/dock_bar_bg.png", 540, 120);
        putImgIfPresent(launcher, r, "theme/indicator_active.png", "res/drawable-xxhdpi/page_indicator_active.png", 48, 48);
        putImgIfPresent(launcher, r, "theme/indicator_inactive.png", "res/drawable-xxhdpi/page_indicator_inactive.png", 48, 48);
        ThemeFullPack.putNestedZip(outer, "com.hihonor.android.launcher", tempDir, launcher, cancelled);
        modules++;

        // 4. com.hihonor.contacts
        LinkedHashMap<String, byte[]> contacts = new LinkedHashMap<>();
        contacts.put("theme.xml", utf8(ThemeFullPack.colorXml("resources", hnContactsColors(m, false))));
        contacts.put("night/theme.xml", utf8(ThemeFullPack.colorXml("resources", hnContactsColors(m, true))));
        contacts.put("framework-res-hnext/theme.xml", hnextSubL);
        contacts.put("framework-res-hnext/night/theme.xml", hnextSubD);
        contacts.put("res/drawable-xxhdpi/dialpad_background_drawable.9.png", ThemeFullPack.renderSolidNinePatchPair(12, 12, m.dialerBgLight, null, null)[1]);
        contacts.put("res/drawable-night-xxhdpi/dialpad_background_drawable.9.png", ThemeFullPack.renderSolidNinePatchPair(12, 12, m.dialerBgDark, null, null)[1]);
        contacts.put("res/drawable-xxhdpi/contact_detail_list_background.9.png", ThemeFullPack.renderSolidNinePatchPair(22, 22, cardL, null, null)[1]);
        contacts.put("res/drawable-night-xxhdpi/contact_detail_list_background.9.png", ThemeFullPack.renderSolidNinePatchPair(22, 22, cardD, null, null)[1]);
        contacts.put("res/drawable-xxhdpi/header_background4.9.png", ThemeFullPack.renderSolidNinePatchPair(12, 12, bgL, null, null)[1]);
        contacts.put("res/drawable-night-xxhdpi/header_background4.9.png", ThemeFullPack.renderSolidNinePatchPair(12, 12, bgD, null, null)[1]);
        contacts.put("res/drawable-xxhdpi/company_pop_background.9.png", ThemeFullPack.renderCardNinePatchPair(48, 48, cardL, borderL, 12, var, 2, 8, 8)[1]);
        contacts.put("res/drawable-night-xxhdpi/company_pop_background.9.png", ThemeFullPack.renderCardNinePatchPair(48, 48, cardD, borderD, 12, var, 2, 8, 8)[1]);
        contacts.put("res/drawable-xxhdpi/fastscroll_familyname_normal.9.png", ThemeFullPack.renderCardNinePatchPair(180, 210, cardL, borderL, 32, var, 2, 18, 18)[1]);
        contacts.put("res/drawable-night-xxhdpi/fastscroll_familyname_normal.9.png", ThemeFullPack.renderCardNinePatchPair(180, 210, cardD, borderD, 32, var, 2, 18, 18)[1]);
        contacts.put("res/drawable-xxhdpi/hwspinner_menu_bg.9.png", ThemeFullPack.renderCardNinePatchPair(260, 118, cardL, borderL, 22, var, 2, 18, 12)[1]);
        contacts.put("res/drawable-night-xxhdpi/hwspinner_menu_bg.9.png", ThemeFullPack.renderCardNinePatchPair(260, 118, cardD, borderD, 22, var, 2, 18, 12)[1]);
        contacts.put("res/drawable-xxhdpi/profile_simple_card_background.9.png", ThemeFullPack.renderCardNinePatchPair(256, 256, cardL, borderL, 28, var, 2, 20, 20)[1]);
        contacts.put("res/drawable-night-xxhdpi/profile_simple_card_background.9.png", ThemeFullPack.renderCardNinePatchPair(256, 256, cardD, borderD, 28, var, 2, 20, 20)[1]);
        putImgIfPresent(contacts, r, "theme/dial_btn.png", "res/drawable-xxhdpi/dial_btn_normal.png", 168, 168);
        putImgIfPresent(contacts, r, "theme/dial_btn_dark.png", "res/drawable-night-xxhdpi/dial_btn_normal.png", 168, 168);
        putImgIfPresent(contacts, r, "theme/dial_key_sel.png", "res/drawable-xxhdpi/dial_key_pressed.png", 240, 102);
        putImgIfPresent(contacts, r, "theme/dial_call_fab.png", "res/drawable-xxhdpi/dial_call_fab.png", 192, 192);
        putImgIfPresent(contacts, r, "theme/dial_del.png", "res/drawable-xxhdpi/dial_btn_del.png", 96, 96);
        for (String tab : DIAL_TABS) {
            putImgIfPresent(contacts, r, "theme/dial_tab_" + tab + ".png", "res/drawable-xxhdpi/dial_tab_" + tab + ".png", 72, 72);
        }
        putHwDialNumAssets(contacts, r, "theme/dial_num_", "res/drawable-xxhdpi", false);
        putHwDialNumAssets(contacts, r, "theme/dial_num_dark_", "res/drawable-night-xxhdpi", false);
        ThemeFullPack.putNestedZip(outer, "com.hihonor.contacts", tempDir, contacts, cancelled);
        modules++;

        // 5. com.hihonor.mms
        String outBorder = ThemeFullPack.blendHex(m.mmsBubbleOut, "#FF000000", 0.12);
        String outPress = ThemeFullPack.blendHex(m.mmsBubbleOut, "#FF000000", 0.16);
        byte[] bubInL = ThemeFullPack.renderCardNinePatchPair(172, 102, m.mmsBubbleInLight, borderL, 24, var, 2, 20, 14)[1];
        byte[] bubInD = ThemeFullPack.renderCardNinePatchPair(172, 102, m.mmsBubbleInDark, borderD, 24, var, 2, 20, 14)[1];
        byte[] bubInPressL = ThemeFullPack.renderCardNinePatchPair(172, 102, ThemeFullPack.blendHex(m.mmsBubbleInLight, priL, 0.10), borderL, 24, var, 2, 20, 14)[1];
        byte[] bubInPressD = ThemeFullPack.renderCardNinePatchPair(172, 102, ThemeFullPack.blendHex(m.mmsBubbleInDark, priD, 0.12), borderD, 24, var, 2, 20, 14)[1];
        byte[] bubOut = ThemeFullPack.renderCardNinePatchPair(172, 102, m.mmsBubbleOut, outBorder, 24, var, 2, 20, 14)[1];
        byte[] bubOutPress = ThemeFullPack.renderCardNinePatchPair(172, 102, outPress, outBorder, 24, var, 2, 20, 14)[1];
        byte[] attachL = ThemeFullPack.renderCardNinePatchPair(172, 102, cardL, borderL, 22, var, 2, 18, 14)[1];
        byte[] attachD = ThemeFullPack.renderCardNinePatchPair(172, 102, cardD, borderD, 22, var, 2, 18, 14)[1];
        byte[] menuL = ThemeFullPack.renderCardNinePatchPair(140, 132, cardL, borderL, 22, var, 2, 16, 14)[1];
        byte[] menuD = ThemeFullPack.renderCardNinePatchPair(140, 132, cardD, borderD, 22, var, 2, 16, 14)[1];
        LinkedHashMap<String, byte[]> mms = new LinkedHashMap<>();
        mms.put("theme.xml", utf8(ThemeFullPack.colorXml("resources", hnMmsColors(m, false))));
        mms.put("night/theme.xml", utf8(ThemeFullPack.colorXml("resources", hnMmsColors(m, true))));
        mms.put("framework-res-hnext/theme.xml", utf8(ThemeFullPack.colorXml("resources", hnFrameworkColors(m, false, HN_MMS_HNEXT_EXTRAS))));
        mms.put("framework-res-hnext/night/theme.xml", utf8(ThemeFullPack.colorXml("resources", hnFrameworkColors(m, true, HN_MMS_HNEXT_EXTRAS))));
        mms.put("res/drawable-xxhdpi/message_pop_incoming_bg.9.png", bubInL);
        mms.put("res/drawable-night-xxhdpi/message_pop_incoming_bg.9.png", bubInD);
        mms.put("res/drawable-xxhdpi/message_slide_pop_incoming_bg.9.png", bubInL);
        mms.put("res/drawable-night-xxhdpi/message_slide_pop_incoming_bg.9.png", bubInD);
        mms.put("res/drawable-xxhdpi/message_pop_favorite_bg.9.png", bubInL);
        mms.put("res/drawable-night-xxhdpi/message_pop_favorite_bg.9.png", bubInD);
        mms.put("res/drawable-xxhdpi/message_pop_rcs_favorite_bg.9.png", bubInL);
        mms.put("res/drawable-night-xxhdpi/message_pop_rcs_favorite_bg.9.png", bubInD);
        mms.put("res/drawable-xxhdpi/message_pop_rcs_receive_bg_long_press.9.png", bubInPressL);
        mms.put("res/drawable-night-xxhdpi/message_pop_rcs_receive_bg_long_press.9.png", bubInPressD);
        mms.put("res/drawable-xxhdpi/message_pop_send_bg.9.png", bubOut);
        mms.put("res/drawable-night-xxhdpi/message_pop_send_bg.9.png", bubOut);
        mms.put("res/drawable-xxhdpi/message_pop_rcs_send_bg.9.png", bubOut);
        mms.put("res/drawable-night-xxhdpi/message_pop_rcs_send_bg.9.png", bubOut);
        mms.put("res/drawable-xxhdpi/message_slide_pop_send_bg.9.png", bubOut);
        mms.put("res/drawable-night-xxhdpi/message_slide_pop_send_bg.9.png", bubOut);
        mms.put("res/drawable-xxhdpi/message_location_pop_send_bg.9.png", bubOut);
        mms.put("res/drawable-night-xxhdpi/message_location_pop_send_bg.9.png", bubOut);
        mms.put("res/drawable-xxhdpi/encrypted_message_pop_send_bg.9.png", bubOut);
        mms.put("res/drawable-night-xxhdpi/encrypted_message_pop_send_bg.9.png", bubOut);
        mms.put("res/drawable-xxhdpi/message_pop_rcs_send_bg_long_press.9.png", bubOutPress);
        mms.put("res/drawable-night-xxhdpi/message_pop_rcs_send_bg_long_press.9.png", bubOutPress);
        mms.put("res/drawable-xxhdpi/message_pop_rcs_image_bg_long_press.9.png", bubOutPress);
        mms.put("res/drawable-night-xxhdpi/message_pop_rcs_image_bg_long_press.9.png", bubOutPress);
        mms.put("res/drawable-xxhdpi/message_attachment_preview_bg.9.png", attachL);
        mms.put("res/drawable-night-xxhdpi/message_attachment_preview_bg.9.png", attachD);
        mms.put("res/drawable-xxhdpi/duoqu_menu_bg.9.png", menuL);
        mms.put("res/drawable-night-xxhdpi/duoqu_menu_bg.9.png", menuD);
        mms.put("res/drawable-xxhdpi/v_bg_3.9.png", attachL);
        mms.put("res/drawable-night-xxhdpi/v_bg_3.9.png", attachD);
        mms.put("res/drawable-xxhdpi/v_bg_4.9.png", attachL);
        mms.put("res/drawable-night-xxhdpi/v_bg_4.9.png", attachD);
        putImgIfPresent(mms, r, "theme/mms_empty.png", "res/drawable-xxhdpi/mms_empty_illustration.png", 285, 198);
        putImgIfPresent(mms, r, "theme/sms_verify_icon.png", "res/drawable-xxhdpi/sms_verify_icon.png", 96, 96);
        ThemeFullPack.putNestedZip(outer, "com.hihonor.mms", tempDir, mms, cancelled);
        modules++;

        // 6. com.android.incallui
        LinkedHashMap<String, byte[]> incall = new LinkedHashMap<>();
        incall.put("theme.xml", utf8(ThemeFullPack.colorXml("resources", hnIncalluiColors(m, false))));
        incall.put("night/theme.xml", utf8(ThemeFullPack.colorXml("resources", hnIncalluiColors(m, true))));
        incall.put("framework-res-hnext/theme.xml", utf8(ThemeFullPack.colorXml("resources", hnIncalluiHnextColors(m, false))));
        incall.put("framework-res-hnext/night/theme.xml", utf8(ThemeFullPack.colorXml("resources", hnIncalluiHnextColors(m, true))));
        putCard9Pair(incall, "incall_card_bg.9.png", 200, 160, cardL, borderL, cardD, borderD, 32, var, 20, 18);
        putImgIfPresent(incall, r, "theme/incall_avatar_bg.png", "res/drawable-xxhdpi/incall_avatar_bg.png", 240, 240);
        putImgIfPresent(incall, r, "theme/incall_answer.png", "res/drawable-xxhdpi/incall_answer_btn.png", 144, 144);
        putImgIfPresent(incall, r, "theme/incall_decline.png", "res/drawable-xxhdpi/incall_decline_btn.png", 144, 144);
        ThemeFullPack.putNestedZip(outer, "com.android.incallui", tempDir, incall, cancelled);
        modules++;

        // 7. com.android.phone
        LinkedHashMap<String, byte[]> phone = new LinkedHashMap<>();
        phone.put("theme.xml", utf8(ThemeFullPack.colorXml("resources", hnPhoneColors(m, false))));
        phone.put("night/theme.xml", utf8(ThemeFullPack.colorXml("resources", hnPhoneColors(m, true))));
        phone.put("framework-res-hnext/theme.xml", hnextSubL);
        phone.put("framework-res-hnext/night/theme.xml", hnextSubD);
        putCard9Pair(phone, "phone_card_bg.9.png", 160, 120, cardL, borderL, cardD, borderD, 24, var, 16, 14);
        ThemeFullPack.putNestedZip(outer, "com.android.phone", tempDir, phone, cancelled);
        modules++;

        // 8. com.android.server.telecom
        LinkedHashMap<String, byte[]> telecom = new LinkedHashMap<>();
        telecom.put("theme.xml", utf8(ThemeFullPack.colorXml("resources", hnTelecomColors(m, false))));
        telecom.put("night/theme.xml", utf8(ThemeFullPack.colorXml("resources", hnTelecomColors(m, true))));
        telecom.put("framework-res-hnext/theme.xml", hnextSubL);
        telecom.put("framework-res-hnext/night/theme.xml", hnextSubD);
        putCard9Pair(telecom, "telecom_card_bg.9.png", 160, 120, cardL, borderL, cardD, borderD, 24, var, 16, 14);
        ThemeFullPack.putNestedZip(outer, "com.android.server.telecom", tempDir, telecom, cancelled);
        modules++;

        // 9. com.hihonor.phone.recorder
        LinkedHashMap<String, byte[]> recorder = new LinkedHashMap<>();
        recorder.put("theme.xml", utf8(ThemeFullPack.colorXml("resources", hnRecorderColors(m, false))));
        recorder.put("night/theme.xml", utf8(ThemeFullPack.colorXml("resources", hnRecorderColors(m, true))));
        recorder.put("framework-res-hnext/theme.xml", hnextSubL);
        recorder.put("framework-res-hnext/night/theme.xml", hnextSubD);
        putCard9Pair(recorder, "recorder_card_bg.9.png", 180, 140, cardL, borderL, cardD, borderD, 28, var, 18, 16);
        putImgIfPresent(recorder, r, "theme/recorder_disc.png", "res/drawable-xxhdpi/recorder_disc.png", 256, 256);
        putImgIfPresent(recorder, r, "theme/recorder_btn_rec.png", "res/drawable-xxhdpi/recorder_btn_rec.png", 144, 144);
        ThemeFullPack.putNestedZip(outer, "com.hihonor.phone.recorder", tempDir, recorder, cancelled);
        modules++;

        // 10. com.hihonor.filemanager
        LinkedHashMap<String, byte[]> fm = new LinkedHashMap<>();
        hnPairXml(fm, hnFilemanagerColors(m, false), hnFilemanagerColors(m, true));
        putCard9Pair(fm, "fm_card_bg.9.png", 180, 140, cardL, borderL, cardD, borderD, 28, var, 18, 16);
        for (String cat : FM_CATEGORIES) {
            putImgIfPresent(fm, r, "theme/fm/" + cat + ".png", "res/drawable-xxhdpi/fm_category_" + cat + ".png", 90, 90);
        }
        ThemeFullPack.putNestedZip(outer, "com.hihonor.filemanager", tempDir, fm, cancelled);
        modules++;

        // 11. com.hihonor.deskclock
        LinkedHashMap<String, byte[]> dc = new LinkedHashMap<>();
        hnPairXml(dc, hnDeskclockColors(m, false), hnDeskclockColors(m, true));
        if (ThemeFullPack.hasAsset(r, "theme/clock_dial_day.png")) {
            byte[] dialL = ThemeFullPack.renderAsset(r, "theme/clock_dial_day.png", 360, 360, true);
            byte[] dialD = ThemeFullPack.hasAsset(r, "theme/clock_dial_night.png")
                    ? ThemeFullPack.renderAsset(r, "theme/clock_dial_night.png", 360, 360, true)
                    : dialL;
            String[] lightDials = {
                    "img_widget_white.png", "img_widget_preview.png",
                    "img_worldclock_white_light.png", "img_worldclock_preview.png"
            };
            for (String nm : lightDials) {
                dc.put("res/drawable-xxhdpi/" + nm, dialL);
            }
            dc.put("res/drawable-xxhdpi/img_widget_black.png", dialD);
            dc.put("res/drawable-xxhdpi/img_worldclock_black_dark.png", dialD);
        }
        if (ThemeFullPack.hasAsset(r, "theme/clock_hand_hour.png")) {
            byte[] hour360 = ThemeFullPack.renderAsset(r, "theme/clock_hand_hour.png", 360, 360, true);
            String[] hourNames = {"widget_hour.png", "widget_hour_dark.png", "card_hour.png", "card_hour_dark.png"};
            for (String nm : hourNames) {
                dc.put("res/drawable-xxhdpi/" + nm, hour360);
            }
        }
        if (ThemeFullPack.hasAsset(r, "theme/clock_hand_minute.png")) {
            byte[] min360 = ThemeFullPack.renderAsset(r, "theme/clock_hand_minute.png", 360, 360, true);
            String[] minNames = {"widget_minute.png", "widget_minute_dark.png", "card_minute.png", "card_minute_dark.png"};
            for (String nm : minNames) {
                dc.put("res/drawable-xxhdpi/" + nm, min360);
            }
        }
        if (ThemeFullPack.hasAsset(r, "theme/clock_hand_second.png")) {
            byte[] sec360 = ThemeFullPack.renderAsset(r, "theme/clock_hand_second.png", 360, 360, true);
            String[] secNames = {"widget_second.png", "widget_second_dark.png", "card_second.png", "card_second_dark.png"};
            for (String nm : secNames) {
                dc.put("res/drawable-xxhdpi/" + nm, sec360);
            }
        }
        for (String btnNm : new String[]{"clock_btn_start.png", "clock_btn_end.png", "clock_btn_reset.png"}) {
            putImgIfPresent(dc, r, "theme/" + btnNm, "res/drawable-xxhdpi/" + btnNm, 144, 144);
        }
        ThemeFullPack.putNestedZip(outer, "com.hihonor.deskclock", tempDir, dc, cancelled);
        modules++;

        // 12–21. Official MagicOS 8.1 card/system modules (all with theme.xml + night/theme.xml + day/night cards + assets)
        String[] extraMods = {
                "com.hihonor.calendar",
                "com.hihonor.notepad",
                "com.android.systemui.notification",
                "com.hihonor.photos",
                "com.hihonor.systemmanager",
                "com.hihonor.phoneservice",
                "com.hihonor.health",
                "com.hihonor.magichome",
                "com.hihonor.parentcontrol",
                "com.hihonor.assistant",
        };
        for (String mod : extraMods) {
            LinkedHashMap<String, byte[]> modFiles = new LinkedHashMap<>();
            LinkedHashMap<String, String> dayCols;
            LinkedHashMap<String, String> nightCols;
            switch (mod) {
                case "com.hihonor.calendar":
                    dayCols = hnCalendarColors(m, false);
                    nightCols = hnCalendarColors(m, true);
                    break;
                case "com.hihonor.notepad":
                    dayCols = hnNotepadColors(m, false);
                    nightCols = hnNotepadColors(m, true);
                    break;
                case "com.android.systemui.notification":
                    dayCols = hnNotificationColors(m, false);
                    nightCols = hnNotificationColors(m, true);
                    break;
                case "com.hihonor.photos":
                    dayCols = hnPhotosColors(m, false);
                    nightCols = hnPhotosColors(m, true);
                    break;
                case "com.hihonor.systemmanager":
                    dayCols = hnSystemmanagerColors(m, false);
                    nightCols = hnSystemmanagerColors(m, true);
                    break;
                case "com.hihonor.phoneservice":
                    dayCols = hnPhoneserviceColors(m, false);
                    nightCols = hnPhoneserviceColors(m, true);
                    break;
                case "com.hihonor.health":
                    dayCols = hnHealthColors(m, false);
                    nightCols = hnHealthColors(m, true);
                    break;
                case "com.hihonor.magichome":
                    dayCols = hnMagichomeColors(m, false);
                    nightCols = hnMagichomeColors(m, true);
                    break;
                case "com.hihonor.parentcontrol":
                    dayCols = hnParentcontrolColors(m, false);
                    nightCols = hnParentcontrolColors(m, true);
                    break;
                default:
                    dayCols = hnAssistantColors(m, false);
                    nightCols = hnAssistantColors(m, true);
                    break;
            }
            hnPairXml(modFiles, dayCols, nightCols);
            switch (mod) {
                case "com.hihonor.calendar":
                    putCard9Pair(modFiles, "calendar_card_bg.9.png", 180, 140, cardL, borderL, cardD, borderD, 28, var, 18, 16);
                    putImgIfPresent(modFiles, r, "theme/widget_calendar_card.png", "res/drawable-xxhdpi/widget_calendar_card.png", 480, 240);
                    putImgIfPresent(modFiles, r, "theme/indicator_active.png", "res/drawable-xxhdpi/calendar_indicator_active.png", 48, 48);
                    putImgIfPresent(modFiles, r, "theme/indicator_inactive.png", "res/drawable-xxhdpi/calendar_indicator_inactive.png", 48, 48);
                    break;
                case "com.hihonor.notepad":
                    putCard9Pair(modFiles, "notes_card_bg.9.png", 180, 140, cardL, borderL, cardD, borderD, 28, var, 18, 16);
                    putImgIfPresent(modFiles, r, "theme/notes_paper_bg.png", "res/drawable-xxhdpi/notes_paper_bg.png", 360, 360);
                    putImgIfPresent(modFiles, r, "theme/notes_fab_add.png", "res/drawable-xxhdpi/notes_fab_add.png", 128, 128);
                    putImgIfPresent(modFiles, r, "theme/check_on.png", "res/drawable-xxhdpi/notes_check_on.png", 64, 64);
                    putImgIfPresent(modFiles, r, "theme/check_off.png", "res/drawable-xxhdpi/notes_check_off.png", 64, 64);
                    break;
                case "com.android.systemui.notification":
                    putCard9Pair(modFiles, "notification_card_bg.9.png", 180, 120, cardL, borderL, cardD, borderD, 28, var, 18, 14);
                    putCard9Pair(modFiles, "notification_card_bg_pressed.9.png", 180, 120,
                            ThemeFullPack.blendHex(cardL, priL, 0.08), borderL,
                            ThemeFullPack.blendHex(cardD, priD, 0.12), borderD,
                            28, var, 18, 14);
                    break;
                case "com.hihonor.photos":
                    putCard9Pair(modFiles, "gallery_card_bg.9.png", 180, 140, cardL, borderL, cardD, borderD, 28, var, 18, 16);
                    putImgIfPresent(modFiles, r, "theme/gallery_card_art.webp", "res/drawable-xxhdpi/gallery_card_art.png", 360, 792);
                    putImgIfPresent(modFiles, r, "theme/check_on.png", "res/drawable-xxhdpi/gallery_check_on.png", 64, 64);
                    putImgIfPresent(modFiles, r, "theme/check_off.png", "res/drawable-xxhdpi/gallery_check_off.png", 64, 64);
                    break;
                case "com.hihonor.systemmanager":
                    putCard9Pair(modFiles, "manager_card_bg.9.png", 180, 140, cardL, borderL, cardD, borderD, 28, var, 18, 16);
                    for (String sKey : new String[]{"security", "storage", "battery"}) {
                        putImgIfPresent(modFiles, r, "theme/settings/" + sKey + ".png", "res/drawable-xxhdpi/ic_manager_" + sKey + ".png", 96, 96);
                    }
                    for (String pKey : POWER_ICON_KEYS) {
                        putImgIfPresent(modFiles, r, "theme/power/" + pKey + ".png", "res/drawable-xxhdpi/ic_power_" + pKey + ".png", 96, 96);
                    }
                    break;
                case "com.hihonor.phoneservice":
                    putCard9Pair(modFiles, "service_card_bg.9.png", 180, 140, cardL, borderL, cardD, borderD, 28, var, 18, 16);
                    putImgIfPresent(modFiles, r, "theme/settings/about.png", "res/drawable-xxhdpi/ic_service_about.png", 96, 96);
                    putImgIfPresent(modFiles, r, "theme/settings/accounts.png", "res/drawable-xxhdpi/ic_service_account.png", 96, 96);
                    break;
                case "com.hihonor.health":
                    putCard9Pair(modFiles, "health_card_bg.9.png", 180, 140, cardL, borderL, cardD, borderD, 28, var, 18, 16);
                    putImgIfPresent(modFiles, r, "theme/settings/battery.png", "res/drawable-xxhdpi/ic_health_energy.png", 96, 96);
                    putImgIfPresent(modFiles, r, "theme/indicator_active.png", "res/drawable-xxhdpi/health_indicator_active.png", 48, 48);
                    break;
                case "com.hihonor.magichome":
                    putCard9Pair(modFiles, "magichome_card_bg.9.png", 180, 140, cardL, borderL, cardD, borderD, 28, var, 18, 16);
                    putImgIfPresent(modFiles, r, "theme/settings/wifi.png", "res/drawable-xxhdpi/ic_home_wifi.png", 96, 96);
                    putImgIfPresent(modFiles, r, "theme/settings/bt.png", "res/drawable-xxhdpi/ic_home_bt.png", 96, 96);
                    break;
                case "com.hihonor.parentcontrol":
                    putCard9Pair(modFiles, "parentcontrol_card_bg.9.png", 180, 140, cardL, borderL, cardD, borderD, 28, var, 18, 16);
                    putImgIfPresent(modFiles, r, "theme/settings/security.png", "res/drawable-xxhdpi/ic_guard_security.png", 96, 96);
                    break;
                default:
                    putCard9Pair(modFiles, "assistant_card_bg.9.png", 180, 140, cardL, borderL, cardD, borderD, 28, var, 18, 16);
                    putImgIfPresent(modFiles, r, "theme/widget_weather_card.png", "res/drawable-xxhdpi/widget_weather_card.png", 480, 240);
                    putImgIfPresent(modFiles, r, "theme/widget_music_card.png", "res/drawable-xxhdpi/widget_music_card.png", 480, 240);
                    putImgIfPresent(modFiles, r, "theme/widget_calendar_card.png", "res/drawable-xxhdpi/widget_calendar_card.png", 480, 240);
                    break;
            }
            ThemeFullPack.putNestedZip(outer, mod, tempDir, modFiles, cancelled);
            modules++;
        }

        // 22. com.android.systemui.status (lightweight compact 10dp status-bar suite)
        LinkedHashMap<String, byte[]> stFiles = new LinkedHashMap<>();
        LinkedHashMap<String, String> stDay = new LinkedHashMap<>();
        stDay.put("status_bar_icon_color", priL);
        stDay.put("status_bar_battery_color", acc);
        LinkedHashMap<String, String> stNight = new LinkedHashMap<>();
        stNight.put("status_bar_icon_color", priD);
        stNight.put("status_bar_battery_color", m.accentDark);
        hnPairXml(stFiles, stDay, stNight);
        stFiles.putAll(ThemeStatusBar.renderHonorStatusBarIcons(m));
        ThemeFullPack.putNestedZip(outer, "com.android.systemui.status", tempDir, stFiles, cancelled);
        modules++;

        // 23–26. v12.6 Honor MagicOS app modules (day/night color parity + compiled npTc .9.png)
        LinkedHashMap<String, String> hnAppDay = hnAppColors(m, false);
        LinkedHashMap<String, String> hnAppNight = hnAppColors(m, true);
        String[][] hnAppMods = {
                {"com.hihonor.calculator", "calc_card_bg.9.png"},
                {"com.hihonor.weather", "weather_card_bg.9.png"},
                {"com.hihonor.browser", "browser_card_bg.9.png"},
                {"com.hihonor.music", "music_card_bg.9.png"},
        };
        for (String[] pair : hnAppMods) {
            String mod = pair[0];
            LinkedHashMap<String, byte[]> appFiles = new LinkedHashMap<>();
            hnPairXml(appFiles, hnAppDay, hnAppNight);
            putCard9Pair(appFiles, pair[1], 180, 140, cardL, borderL, cardD, borderD, 28, var, 18, 16);
            switch (mod) {
                case "com.hihonor.calculator":
                    for (String ck : new String[]{"num", "op", "eq"}) {
                        putImgIfPresent(appFiles, r, "theme/calc_key_" + ck + ".png", "res/drawable-xxhdpi/calc_key_" + ck + ".png", 144, 144);
                    }
                    break;
                case "com.hihonor.weather":
                    putImgIfPresent(appFiles, r, "theme/widget_weather_card.png", "res/drawable-xxhdpi/widget_weather_card.png", 480, 240);
                    break;
                case "com.hihonor.browser":
                    putImgIfPresent(appFiles, r, "theme/browser_bar_bg.png", "res/drawable-xxhdpi/browser_bar_bg.png", 480, 96);
                    break;
                default:
                    putImgIfPresent(appFiles, r, "theme/music_disc.png", "res/drawable-xxhdpi/music_disc.png", 256, 256);
                    putImgIfPresent(appFiles, r, "theme/widget_music_card.png", "res/drawable-xxhdpi/widget_music_card.png", 480, 240);
                    break;
            }
            ThemeFullPack.putNestedZip(outer, mod, tempDir, appFiles, cancelled);
            modules++;
        }
        return modules;
    }
}
