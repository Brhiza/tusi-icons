"""Official Huawei HarmonyOS/EMUI 12.0+ (.hwt) and Honor MagicOS 8–11 (.hnt) theme module writers.

Derived strictly from official Theme Studio 11.0.20.310 (hwt-template/12.0/spec.json)
and HnThemeEditor 2.6.0 (hnt-template/8.1/spec-hn.json) + MagicOS 10/11 translucency & control-center specs.
All .9.png outputs use compiled binary npTc chunks matching official editor exports.
"""
from __future__ import annotations

from pathlib import Path
from zipfile import ZipFile

try:
    from theme_full import (
        WALL_HOME_DARK,
        WALL_HOME_LIGHT,
        WALL_LAND,
        WALL_LOCK,
        _blend_hex,
        _color_xml,
        _has_asset,
        _maml_colon_nodes,
        _put_nested_zip,
        _render_card_nine_patch_pair,
        _render_soft_pill_pair,
        _render_solid_nine_patch_pair,
        _with_alpha_hex,
        _xml_esc,
        render_full_preview,
        render_theme_image,
    )
except ImportError:
    from .theme_full import (
        WALL_HOME_DARK,
        WALL_HOME_LIGHT,
        WALL_LAND,
        WALL_LOCK,
        _blend_hex,
        _color_xml,
        _has_asset,
        _maml_colon_nodes,
        _put_nested_zip,
        _render_card_nine_patch_pair,
        _render_soft_pill_pair,
        _render_solid_nine_patch_pair,
        _with_alpha_hex,
        _xml_esc,
        render_full_preview,
        render_theme_image,
    )

# Official 12.0 / 8.1 semantic accents preserved verbatim
_HW_RED = "#FFE84026"
_HW_GREEN = "#FF64BB5C"
_HN_RED = "#FFFA2A2D"
_HN_GREEN = "#FF41BA41"
_TRANSPARENT = "#00000000"
_HN_STEP_ORANGE = "#FFFF6C0B"
_HN_STEP_ORANGE_END = "#FFFF450B"
_HN_CALORIE_AMBER = "#FFFFB414"
_HN_CALORIE_AMBER_END = "#FFFF9500"
_HN_STRENGTH_BLUE = "#FF2F95FF"
_HN_STRENGTH_BLUE_END = "#FF1459FF"

# Official MagicOS 8.1 per-module extra keys inside embedded framework-res-hnext/theme.xml
_HN_SUBTAB_EXTRAS = ("hwsubtab_emui_subtab_text_off", "hwsubtab_emui_subtab_text_on")
_HN_SYSUI_HNEXT_EXTRAS = _HN_SUBTAB_EXTRAS + (
    "magic_activated",
    "magic_card_bg",
    "magic_clickeffic_default_color",
    "magic_color_primary",
    "magic_color_quaternary",
    "magic_color_text_primary",
    "magic_color_text_secondary",
    "magic_color_text_tertiary",
)
_HN_LAUNCHER_HNEXT_EXTRAS = _HN_SUBTAB_EXTRAS + ("magic_color_quaternary",)
_HN_MMS_HNEXT_EXTRAS = _HN_SUBTAB_EXTRAS + (
    "magic_color_text_primary",
    "magic_color_text_secondary",
)

_FM_CATEGORIES = (
    "backup", "doc", "download", "folder", "local", "pdf",
    "qq", "recorder", "screenshot", "txt", "wechat", "xls",
)
_DIAL_TABS = (
    "collect_nor", "collect_sel", "contact_nor",
    "contact_sel", "dialer_nor", "dialer_sel",
)
_VOL_ICON_MAP = (
    ("media", "ic_volume_media.png"),
    ("media_mute", "ic_volume_media_mute.png"),
    ("ring", "ic_volume_ringer.png"),
    ("clock", "ic_volume_alarm.png"),
    ("noti", "ic_volume_notification.png"),
)
_POWER_ICON_KEYS = ("reboot", "shutdown", "sos", "update")
_DIAL_NUM_KEYS = ("0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "star", "pound")


def _put_img_if_present(files: dict[str, bytes], apk: ZipFile, src_rel: str,
                        dst_path: str, w: int, h: int) -> None:
    if _has_asset(apk, src_rel):
        files[dst_path] = render_theme_image(apk, src_rel, w, h, png=True)


def _put_day_night_img(files: dict[str, bytes], apk: ZipFile, src_rel: str,
                       name: str, w: int, h: int) -> None:
    if _has_asset(apk, src_rel):
        data = render_theme_image(apk, src_rel, w, h, png=True)
        files[f"res/drawable-xxhdpi/{name}"] = data
        files[f"res/drawable-night-xxhdpi/{name}"] = data


def _put_card_9_pair(files: dict[str, bytes], name: str, w: int, h: int,
                     card_l: str, border_l: str, card_d: str, border_d: str,
                     radius: int, var: str, pad_x: int, pad_y: int) -> None:
    files[f"res/drawable-xxhdpi/{name}"] = _render_card_nine_patch_pair(
        w, h, card_l, border_l, radius, var, 2, pad_x, pad_y
    )[1]
    files[f"res/drawable-night-xxhdpi/{name}"] = _render_card_nine_patch_pair(
        w, h, card_d, border_d, radius, var, 2, pad_x, pad_y
    )[1]


def _hw_unlock_xml(display_name: str = "吐司主题") -> bytes:
    title_cn = _xml_esc(display_name)
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        "<HWTheme>\n"
        '  <item style="slide"/>\n'
        '  <item package="com.huawei.ucdlockscreen"/>\n'
        '  <item dynamicPath="lockscreen"/>\n'
        '  <item minversion="2.0.24"/>\n'
        f'  <item title-cn="{title_cn}"/>\n'
        '  <item title="Toast Themes"/>\n'
        '  <item maxHeight="2160"/>\n'
        '  <item baseVersion="6.0"/>\n'
        '  <item engineType="HWThemeEngine"/>\n'
        '  <item supportChargingAnim="false"/>\n'
        "</HWTheme>\n"
    ).encode("utf-8")


def _hn_unlock_xml() -> bytes:
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        "<HnTheme>\n"
        '  <item style="slide"/>\n'
        '  <item package="com.hihonor.android.thememanager"/>\n'
        '  <item dynamicPath="lockscreen"/>\n'
        '  <item minversion="3.0.0"/>\n'
        '  <item maxHeight="2160"/>\n'
        '  <ScreenGesture type="swipe" required="true" directions="left"/>\n'
        '  <UseSysSmallTool required="true"/>\n'
        "</HnTheme>\n"
    ).encode("utf-8")


def _hw_hn_lockscreen_xml(m: dict, has_frame: bool, has_badge: bool,
                          has_charge: bool, has_dial: bool) -> bytes:
    clock_y = int(round(2160 * m["clockYRatio"]))
    mid_y = clock_y - 24
    date_y = clock_y + 84
    c_size = m["clockSize"]
    num_gap = max(24, c_size // 4)
    colon = _maml_colon_nodes(540, mid_y, c_size, m["clockColor"], m["styleVariant"])
    dial_y = 310
    pill_rad = max(14, min(54, int(m["pillRadius"])))
    hint_66 = _with_alpha_hex(m["hintColor"], "66")
    hint_40 = _with_alpha_hex(m["hintColor"], "40")
    frame_node = (
        f'    <Image x="540" y="{clock_y}" w="640" h="260" align="center" alignV="center" src="lock_clock_frame.png"/>\n'
        if has_frame
        else f'    <Rectangle x="540" y="{clock_y}" w="640" h="260" cornerRadius="36,36" align="center" alignV="center" fillColor="{m["pillFill"]}" strokeColor="{m["pillBorder"]}" weight="2"/>\n'
    )
    if has_dial:
        mode2_body = (
            f'    <Image x="330" y="{dial_y}" w="420" h="420" src="clock_dial_day.png"/>\n'
            f'    <Image x="330" y="{dial_y}" w="420" h="420" pivotX="210" pivotY="210" rotation="(#hour12*30)+(#minute*0.5)" src="clock_hand_hour.png"/>\n'
            f'    <Image x="330" y="{dial_y}" w="420" h="420" pivotX="210" pivotY="210" rotation="#minute*6" src="clock_hand_minute.png"/>\n'
            f'    <Image x="330" y="{dial_y}" w="420" h="420" pivotX="210" pivotY="210" rotation="#second*6" src="clock_hand_second.png"/>\n'
            f'    <DateTime x="540" y="{dial_y + 474}" align="center" alignV="center" size="{m["dateSize"]}" color="{m["dateColor"]}" format="M月d日 EEEE"/>\n'
        )
    else:
        mode2_body = (
            f'    <Rectangle x="540" y="{clock_y}" w="640" h="260" cornerRadius="36,36" align="center" alignV="center" fillColor="{m["pillFill"]}" strokeColor="{m["pillBorder"]}" weight="2"/>\n'
            f'    <DateTime x="{540 - num_gap}" y="{mid_y}" align="right" alignV="center" size="{c_size}" color="{m["clockColor"]}" format="HH"/>\n'
            f"{colon}"
            f'    <DateTime x="{540 + num_gap}" y="{mid_y}" align="left" alignV="center" size="{c_size}" color="{m["clockColor"]}" format="mm"/>\n'
            f'    <DateTime x="540" y="{date_y}" align="center" alignV="center" size="{m["dateSize"]}" color="{m["dateColor"]}" format="M月d日 EEEE"/>\n'
        )
    dot_y = clock_y + 392
    dots = "".join(
        f'  <Rectangle x="{x}" y="{dot_y}" w="12" h="12" cornerRadius="6,6" align="center" alignV="center" fillColor="{hint_66}" visibility="ne(#clock_mode,{idx})"/>\n'
        f'  <Rectangle x="{x}" y="{dot_y}" w="12" h="12" cornerRadius="6,6" align="center" alignV="center" fillColor="{m["accent"]}" visibility="eq(#clock_mode,{idx})"/>\n'
        for idx, x in enumerate((516, 540, 564))
    )
    badge_node = (
        f'  <Image x="540" y="{clock_y - 178}" w="92" h="92" align="center" alignV="center" src="lock_badge.png"/>\n'
        if has_badge
        else ""
    )
    charge_head = (
        '    <Image x="312" y="#screen_height-354" w="44" h="44" align="center" alignV="center" src="lock_charge_icon.png"/>\n'
        f'    <Text x="352" y="#screen_height-354" align="left" alignV="center" size="28" color="{m["clockColor"]}" format="正在充电  %d%%" paras="#battery_level"/>\n'
        if has_charge
        else f'    <Text x="540" y="#screen_height-354" align="center" alignV="center" size="28" color="{m["clockColor"]}" format="正在充电  %d%%" paras="#battery_level"/>\n'
    )
    halo_rad = max(18, min(62, pill_rad + 8))
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<Lockscreen displayDesktop="true" frameRate="60" screenWidth="1080" version="1" vibrate="false">\n'
        '  <Var name="clock_mode" expression="0"/>\n'
        '  <Var name="drawer_open" expression="0"/>\n'
        f'  <Var name="displayName" expression="\'{_xml_esc(m["displayName"])}\'" type="string"/>\n'
        '  <Image x="0" y="0" w="1080" h="#screen_height" src="lock_bg.jpg"/>\n'
        '  <Group visibility="eq(#clock_mode,0)">\n'
        f"{frame_node}"
        f'    <DateTime x="{540 - num_gap}" y="{mid_y}" align="right" alignV="center" size="{c_size}" color="{m["clockColor"]}" format="HH"/>\n'
        f"{colon}"
        f'    <DateTime x="{540 + num_gap}" y="{mid_y}" align="left" alignV="center" size="{c_size}" color="{m["clockColor"]}" format="mm"/>\n'
        f'    <DateTime x="790" y="{mid_y + 28}" align="left" alignV="center" size="34" color="{m["dateColor"]}" format="ss"/>\n'
        f'    <DateTime x="540" y="{date_y}" align="center" alignV="center" size="{m["dateSize"]}" color="{m["dateColor"]}" format="M月d日 EEEE"/>\n'
        '  </Group>\n'
        '  <Group visibility="eq(#clock_mode,1)">\n'
        f'    <DateTime x="540" y="{clock_y - 68}" align="center" alignV="center" size="184" color="{m["clockColor"]}" format="HH"/>\n'
        f'    <Rectangle x="540" y="{clock_y + 38}" w="180" h="6" cornerRadius="3,3" align="center" alignV="center" fillColor="{m["accentSecondary"]}"/>\n'
        f'    <DateTime x="540" y="{clock_y + 148}" align="center" alignV="center" size="184" color="{m["accent"]}" format="mm"/>\n'
        f'    <DateTime x="540" y="{clock_y + 282}" align="center" alignV="center" size="{m["dateSize"]}" color="{m["dateColor"]}" format="M月d日 EEEE"/>\n'
        '  </Group>\n'
        '  <Group visibility="eq(#clock_mode,2)">\n'
        f"{mode2_body}"
        '  </Group>\n'
        f'  <Button x="220" y="{clock_y - 120}" w="640" h="460">\n'
        '    <Triggers><Trigger action="up"><VariableCommand name="clock_mode" expression="(#clock_mode+1)%3"/></Trigger></Triggers>\n'
        '  </Button>\n'
        f"{dots}"
        f"{badge_node}"
        f'  <Button x="470" y="{clock_y - 248}" w="140" h="140">\n'
        '    <Triggers><Trigger action="up"><VariableCommand name="drawer_open" expression="1-#drawer_open"/></Trigger></Triggers>\n'
        '  </Button>\n'
        '  <Group visibility="eq(#drawer_open,1)">\n'
        f'    <Rectangle x="540" y="{clock_y + 464}" w="620" h="88" cornerRadius="44,44" align="center" alignV="center" fillColor="{m["pillFill"]}" strokeColor="{m["pillBorder"]}" weight="2"/>\n'
        f'    <Text x="540" y="{clock_y + 464}" align="center" alignV="center" size="28" color="{m["clockColor"]}" format="电量 %d%%  ·  %s" paras="#battery_level,@displayName"/>\n'
        '  </Group>\n'
        '  <Group visibility="eq(#battery_state,1)+eq(#battery_state,3)">\n'
        f'    <Rectangle x="540" y="#screen_height-340" w="576" h="124" cornerRadius="{halo_rad},{halo_rad}" align="center" alignV="center" fillColor="{m["accent"]}">\n'
        '      <AlphaAnimation>\n'
        '        <Alpha a="20" time="0"/>\n'
        '        <Alpha a="64" time="1200"/>\n'
        '        <Alpha a="20" time="2400"/>\n'
        '      </AlphaAnimation>\n'
        '    </Rectangle>\n'
        f'    <Rectangle x="540" y="#screen_height-340" w="560" h="108" cornerRadius="{pill_rad},{pill_rad}" align="center" alignV="center" fillColor="{m["pillFill"]}" strokeColor="{m["pillBorder"]}" weight="2"/>\n'
        f"{charge_head}"
        f'    <Rectangle x="300" y="#screen_height-312" w="480" h="10" cornerRadius="5,5" fillColor="{hint_40}"/>\n'
        f'    <Rectangle x="300" y="#screen_height-312" w="min(max(#battery_level,0),100)*4.8" h="10" cornerRadius="5,5" fillColor="{m["accent"]}">\n'
        '      <AlphaAnimation>\n'
        '        <Alpha a="198" time="0"/>\n'
        '        <Alpha a="255" time="1200"/>\n'
        '        <Alpha a="198" time="2400"/>\n'
        '      </AlphaAnimation>\n'
        '    </Rectangle>\n'
        '  </Group>\n'
        f'  <Text x="540" y="#screen_height-180" align="center" alignV="center" size="28" color="{m["hintColor"]}" text="{_xml_esc(m["unlockHint"])}"/>\n'
        '  <Unlocker name="unlocker" bounceInitSpeed="2000">\n'
        '    <StartPoint x="140" y="#screen_height-380" w="800" h="340"/>\n'
        '    <EndPoint x="140" y="#screen_height-820" w="800" h="240"/>\n'
        '  </Unlocker>\n'
        "</Lockscreen>\n"
    ).encode("utf-8")


def _write_dynamic_unlock(apk: ZipFile, outer, m: dict, lock_wall: bytes, unlock_xml: bytes) -> None:
    has_frame = _has_asset(apk, "theme/lock_clock_frame.png")
    has_badge = _has_asset(apk, "theme/lock_badge.png")
    has_charge = _has_asset(apk, "theme/lock_charge_icon.png")
    dial_keys = (
        "theme/clock_dial_day.png",
        "theme/clock_hand_hour.png",
        "theme/clock_hand_minute.png",
        "theme/clock_hand_second.png",
    )
    has_dial = all(_has_asset(apk, k) for k in dial_keys)
    outer.put_bytes("unlock/theme.xml", unlock_xml, deflate=True)
    outer.put_bytes(
        "unlock/lockscreen/manifest.xml",
        _hw_hn_lockscreen_xml(m, has_frame, has_badge, has_charge, has_dial),
        deflate=True,
    )
    outer.put_bytes("unlock/lockscreen/lock_bg.jpg", lock_wall)
    if has_frame:
        outer.put_bytes("unlock/lockscreen/lock_clock_frame.png", render_theme_image(apk, "theme/lock_clock_frame.png", 640, 260, png=True))
    if has_badge:
        outer.put_bytes("unlock/lockscreen/lock_badge.png", render_theme_image(apk, "theme/lock_badge.png", 92, 92, png=True))
    if has_charge:
        outer.put_bytes("unlock/lockscreen/lock_charge_icon.png", render_theme_image(apk, "theme/lock_charge_icon.png", 64, 64, png=True))
    if has_dial:
        for k in dial_keys:
            outer.put_bytes(f"unlock/lockscreen/{Path(k).name}", render_theme_image(apk, k, 420, 420, png=True))


def _hw_framework_colors(m: dict) -> list[tuple[str, str]]:
    """All 87 unique official Huawei 12.0 framework-res-hwext/theme.xml color keys."""
    acc = m["accent"]
    bg = m["surfaceLight"]
    card = m["surfaceCardLight"]
    subbg = _blend_hex(bg, m["textPrimaryLight"], 0.04)
    pri = m["textPrimaryLight"]
    sec = m["textSecondaryLight"]
    inv = m["surfaceCardLight"]
    toolbar_bg = _with_alpha_hex(card, "F2")
    appbar_e6 = _with_alpha_hex(card, "E6")
    bar_blur = _with_alpha_hex(m["surfaceDark"], "FE")
    bar_blur_light = _with_alpha_hex(card, "FE")
    ctl_norm = _with_alpha_hex(pri, "19")
    ctl_hover = _with_alpha_hex(pri, "0C")
    div_h = _with_alpha_hex(pri, "33")
    div_sub = _with_alpha_hex(pri, "08")
    icon_e5 = _with_alpha_hex(pri, "E5")
    hint_99 = _with_alpha_hex(pri, "99")
    edge_66 = _with_alpha_hex(pri, "66")
    icon_4d = _with_alpha_hex(pri, "4D")
    icon_3f = _with_alpha_hex(pri, "3F")
    icon_33 = _with_alpha_hex(pri, "33")
    white_33 = _with_alpha_hex(card, "33")
    dis_0e = _with_alpha_hex(pri, "0E")
    return [
        ("emui_appbar_bg", card),
        ("emui_appbar_subbg", subbg),
        ("emui_appbar_bg_blur", bar_blur),
        ("hwtoolbar_background", appbar_e6),
        ("emui_toolbar_bg", toolbar_bg),
        ("emui_toolbar_subbg", subbg),
        ("emui_toolbar_bg_blur", bar_blur),
        ("emui_bottombar_bg", toolbar_bg),
        ("emui_bottombar_bg_blur", bar_blur_light),
        ("emui_navigationbar_bg", _with_alpha_hex(card, "F2")),
        ("emui_navigationbar_bg_blur", bar_blur),
        ("navigationbar_emui_light", _with_alpha_hex(card, "F2")),
        ("emui_subtab_bg", appbar_e6),
        ("emui_subtab_bg_blur", bar_blur),
        ("emui_color_tips_bg", _blend_hex(m["surfaceDark"], card, 0.25)),
        ("emui_color_bg", bg),
        ("emui_control_normal", ctl_norm),
        ("emui_control_hover", ctl_hover),
        ("emui_button_default", ctl_hover),
        ("emui_inputbox_bg", card),
        ("emui_inputbox_subbg", ctl_hover),
        ("emui_card_panel_bg", _with_alpha_hex(subbg, "33")),
        ("emui_card_bg", card),
        ("emui_bottomsheet_bg", subbg),
        ("emui_color_divider_horizontal", div_h),
        ("emui_color_connected", _HW_GREEN),
        ("emui_accent", acc),
        ("editor_cursor_light", acc),
        ("editor_drag_ball_outside_light", acc),
        ("editor_drag_bar_light", acc),
        ("emui_functional_blue", acc),
        ("emui_switch_bg_on", acc),
        ("hwsubtab_emui_subtab_text_on", acc),
        ("emui_subtab_text_on", acc),
        ("hwsubtab_indicator_color", acc),
        ("emui_subtab_line_on", acc),
        ("emui_bottombar_icon_on", acc),
        ("emui_bottombar_icon_on_auxcolor_01", _with_alpha_hex(card, "CC")),
        ("emui_bottombar_icon_on_auxcolor_02", _with_alpha_hex(acc, "99")),
        ("emui_bottombar_text_on", acc),
        ("emui_control_focused_outline", acc),
        ("emui_badge_red", _HW_RED),
        ("emui_functional_red", _HW_RED),
        ("emui_color_progress", sec),
        ("emui_progress", sec),
        ("emui_primary", pri),
        ("emui_spinner_icon", icon_e5),
        ("emui_color_spinner_icon", icon_e5),
        ("emui_text_primary", pri),
        ("emui_appbar_icon", icon_e5),
        ("emui_appbar_icon_pressed", icon_e5),
        ("emui_appbar_title", icon_e5),
        ("emui_toolbar_icon", icon_e5),
        ("emui_toolbar_icon_actived", acc),
        ("emui_toolbar_icon_pressed", icon_e5),
        ("emui_toolbar_text", icon_e5),
        ("emui_toolbar_text_actived", acc),
        ("emui_toolbar_text_pressed", icon_e5),
        ("hwsubtab_emui_subtab_text_off", hint_99),
        ("emui_subtab_text_off", inv),
        ("emui_bottombar_icon_off", icon_33),
        ("emui_bottombar_icon_off_auxcolor_01", icon_3f),
        ("emui_bottombar_icon_off_auxcolor_02", edge_66),
        ("emui_bottombar_text_off", hint_99),
        ("emui_text_hint", hint_99),
        ("emui_icon_tertiary", icon_4d),
        ("emui_secondary", hint_99),
        ("emui_appbar_subtitle", hint_99),
        ("emui_fastscroll_lable_bg", _blend_hex(bg, pri, 0.09)),
        ("emui_color_subbg", subbg),
        ("emui_switch_bg_off", white_33),
        ("switch_track_off_bg_emui", white_33),
        ("switch_off_disable_emui", dis_0e),
        ("emui_checkbox_boxedge", edge_66),
        ("emui_switch_outline_off", edge_66),
        ("emui_white_bg", white_33),
        ("emui_dialog_bg_blur", _with_alpha_hex(subbg, "B8")),
        ("emui_dialog_bg", card),
        ("emui_toast_bg", _blend_hex(m["surfaceDark"], card, 0.25)),
        ("emui_color_subheader_divider", div_sub),
        ("clickeffic_default_color_emui", ctl_norm),
        ("emui_color_fg", icon_33),
        ("emui_color_fg_inverse", inv),
        ("emui_color_gray_10", _blend_hex(m["surfaceDark"], card, 0.06)),
        ("emui_color_gray_7", sec),
        ("emui_text_primary_inverse", inv),
        ("emui_primary_inverse", inv),
    ]


def _hw_sysui_colors(m: dict) -> list[tuple[str, str]]:
    """All 14 unique official Huawei 12.0 com.android.systemui/theme.xml color keys."""
    acc = m["accent"]
    card = m["surfaceCardLight"]
    pri = m["textPrimaryLight"]
    return [
        ("qs_customize_background_color1", _with_alpha_hex(card, "99")),
        ("ripple_drawable_dark_color", _with_alpha_hex(pri, "19")),
        ("notification_button_pressed_bg_color", _with_alpha_hex(pri, "19")),
        ("notification_background_color_without_alpha", card),
        ("edit_line_color", _with_alpha_hex(pri, "33")),
        ("qs_tile_tint_on", m["qsIconActive"]),
        ("emui_control_normal", _with_alpha_hex(pri, "19")),
        ("emui_accent", acc),
        ("volume_image_color", acc),
        ("volume_progress_back_color", _with_alpha_hex(pri, "19")),
        ("volume_background_color", _with_alpha_hex(card, "B8")),
        ("volume_background_lower_color", _with_alpha_hex(card, "F2")),
        ("volume_unfocus", _with_alpha_hex(pri, "61")),
        ("volume_line_color", _with_alpha_hex(pri, "61")),
    ]


def _is_dark_argb_hex(hex_str: str | None) -> bool:
    if not hex_str:
        return False
    h = hex_str.lstrip("#")
    if len(h) == 8:
        h = h[2:]
    if len(h) != 6:
        return False
    try:
        r, g, b = int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16)
        return (0.2126 * r + 0.7152 * g + 0.0722 * b) <= 90.0
    except ValueError:
        return False


def _hw_launcher_colors(m: dict, dyn_meta: dict | None) -> list[tuple[str, str]]:
    """All 13 official Huawei 12.0 com.huawei.android.launcher/theme.xml color keys."""
    acc = m["accent"]
    card = m["surfaceCardLight"]
    pri = m["textPrimaryLight"]
    cal_date = (dyn_meta or {}).get("calendarDateColor") or pri
    cal_week = (dyn_meta or {}).get("calendarWeekdayColor") or acc
    cal_shadow = (dyn_meta or {}).get("calendarShadowColor") or _TRANSPARENT
    return [
        ("folder_background_simple", card),
        ("workspace_app_text_color", "#FFFFFFFF"),
        ("folder_app_text_color", m["folderTextLight"]),
        ("widget_text_color", "#FFFFFFFF"),
        ("calendar_dynamic_date", cal_date),
        ("calendar_dynamic", cal_week),
        ("calendar_dynamic_shadow", cal_shadow),
        ("clock_dynamic_icon_color", pri),
        ("alphaindexer_pop_text_color", pri),
        ("ic_home_checkbox_off_center_color", card),
        ("ic_home_checkbox_off_rim_color", pri),
        ("drawer_select_letter", acc),
        ("emui_card_panel_bg", _with_alpha_hex(_blend_hex(m["surfaceLight"], pri, 0.08), "33")),
    ]


def _hw_contacts_colors(m: dict) -> list[tuple[str, str]]:
    """All 37 official Huawei 12.0 com.android.contacts/theme.xml keys (retains official typos)."""
    acc = m["accent"]
    acc_p = m["accentPressed"]
    card = m["surfaceCardLight"]
    pri = m["textPrimaryLight"]
    call = m["dialerCallBtn"]
    call_sh = _with_alpha_hex(call, "4D")
    acc_sh = _with_alpha_hex(acc, "4D")
    toolbar_bg = _with_alpha_hex(card, "F2")
    return [
        ("emui_toolbar_bg", toolbar_bg),
        ("emui_toolbar_bg_blur", _with_alpha_hex(m["surfaceDark"], "FE")),
        ("hwfab_bg", acc),
        ("emui_fab_bg_normal", acc),
        ("hwfab_pressed", acc_p),
        ("emui_fab_bg_pressed", acc_p),
        ("hwfab_shadow_start", acc_sh),
        ("emui_fab_shadow_start", acc_sh),
        ("hwfab_shadow_end", acc_sh),
        ("emui_fab_shadow_end", acc_sh),
        ("dial_fab_backgrounp", call),
        ("dial_fab_backgrounp_pressed", _blend_hex(call, "#FF000000", 0.14)),
        ("dial_fab_backgrounp_focue", call),
        ("dial_hwfab_shadow_start", call_sh),
        ("dial_hwfab_shadow_end", call_sh),
        ("hwfab_icon_start", "#FFFFFFFF"),
        ("emui_fab_icon_start", "#FFFFFFFF"),
        ("hwfab_icon_end", "#FFFFFFFF"),
        ("emui_fab_icon_end", "#FFFFFFFF"),
        ("contact_svg_icon_base_green_color_a", call),
        ("contact_svg_icon_base_grey_color_c", _blend_hex(m["surfaceLight"], pri, 0.16)),
        ("bottom_tab_bg", toolbar_bg),
        ("tips_and_divider_color", _with_alpha_hex(pri, "0C")),
        ("hwsubtab_emui_color_bg", _with_alpha_hex(card, "00")),
        ("editor_default_avatar_element_icon", _with_alpha_hex(card, "E5")),
        ("hwsubtab_emui_subtab_text_on", acc),
        ("hwsubtab_indicator_color", acc),
        ("hwsubtab_emui_subtab_text_off", _with_alpha_hex(pri, "99")),
        ("background_change", "#00000002"),
        ("hicall_recent_call_type_image", _with_alpha_hex(card, "66")),
        ("hwdotspageindicator_emui_gray_3", _with_alpha_hex(pri, "99")),
        ("emui_accent", acc),
        ("emui_functional_blue", acc),
        ("emui_text_primary", pri),
        ("familyname_overlay_list_divider", _with_alpha_hex(pri, "33")),
        ("divider_color", _with_alpha_hex(pri, "33")),
        ("contacts_header_background", _TRANSPARENT),
    ]


def _hw_mms_colors(m: dict) -> list[tuple[str, str]]:
    """All 11 official Huawei 12.0 com.android.mms/theme.xml keys (retains official 'messaeg' typos)."""
    acc = m["accent"]
    card = m["surfaceCardLight"]
    pri = m["textPrimaryLight"]
    out_bg = m["mmsBubbleOut"]
    out_txt = m["mmsBubbleOutText"]
    return [
        ("fab_new_message_bg_press", _with_alpha_hex(pri, "19")),
        ("color_gray_one", _with_alpha_hex(card, "F2")),
        ("message_editor_background", card),
        ("ic_switchsimcard_forecard_rcs_bg_color", acc),
        ("ic_switchsimcard_forecard_sms_bg_color", out_bg),
        ("mms_color_primary_dark", card),
        ("messaeg_pop_text_color_send_sms_theme_adapter", out_txt),
        ("encrypt_pop_send_text_color", out_txt),
        ("messaeg_pop_text_color_send_rcs_theme_adapter", out_txt),
        ("message_pop_send_bg_color", out_bg),
        ("duoqu_rcs_url_bg_color", card),
    ]


def _hw_incallui_colors(m: dict) -> list[tuple[str, str]]:
    """Official Huawei 12.0 com.android.incallui/theme.xml (3 keys, retains 'nornal' typo)."""
    return [
        ("decline_normal_color", _HW_RED),
        ("answer_nornal_color", m["dialerCallBtn"]),
        ("btn_redial_color_press", _with_alpha_hex("#FFFFFFFF", "33")),
    ]


def _hw_incallui_hwext_colors(m: dict) -> list[tuple[str, str]]:
    inv = m["surfaceCardLight"]
    return [
        ("emui_color_fg_inverse", inv),
        ("emui_primary_inverse", inv),
    ]


def _hw_app_colors(m: dict) -> list[tuple[str, str]]:
    """Shared Huawei EMUI/HarmonyOS colors for deskclock/calendar/notepad/filemanager/calculator/photos."""
    acc = m["accent"]
    bg = m["surfaceLight"]
    card = m["surfaceCardLight"]
    pri = m["textPrimaryLight"]
    return [
        ("emui_primary", card),
        ("emui_accent", acc),
        ("emui_background", bg),
        ("emui_card_bg", card),
        ("emui_toolbar_bg", _with_alpha_hex(card, "F2")),
        ("emui_text_primary", pri),
        ("emui_text_secondary", _with_alpha_hex(pri, "99")),
        ("emui_color_divider_horizontal", _with_alpha_hex(pri, "26")),
    ]


def _hw_hwext_bundle(fw_xml: bytes, bg_emui_9: bytes, edit_9: bytes, spinner_9: bytes,
                     spinner_menu_9: bytes, sb_v_9: bytes, sb_h_9: bytes,
                     thumb_120: bytes | None, prefix: str = "") -> dict[str, bytes]:
    """Build official framework-res-hwext resource map (reused by phone/telecom/recorder)."""
    files: dict[str, bytes] = {
        f"{prefix}theme.xml": fw_xml,
        f"{prefix}res/drawable-xxhdpi/background_emui.9.png": bg_emui_9,
        f"{prefix}res/drawable-xxhdpi/bg_edittext_item.9.png": edit_9,
        f"{prefix}res/drawable-xxhdpi/spinner_menu_background.9.png": spinner_9,
        f"{prefix}res/drawable-xxhdpi/spinner_menu.9.png": spinner_menu_9,
        f"{prefix}res/drawable-xxhdpi/bg_scrollbar.9.png": sb_v_9,
        f"{prefix}res/drawable-xxhdpi/bg_scrollbar_horizontal.9.png": sb_h_9,
    }
    if thumb_120 is not None:
        files[f"{prefix}res/drawable-xxhdpi/scrubber_control_normal_emui.png"] = thumb_120
        files[f"{prefix}res/drawable-xxhdpi/scrubber_control_pressed_emui.png"] = thumb_120
        files[f"{prefix}res/drawable-xxhdpi/scrubber_control_disabled_emui.png"] = thumb_120
    return files


def _parse_hex_argb(hex_col: str | None) -> tuple[int, int, int, int]:
    if hex_col and hex_col.startswith("#") and len(hex_col) == 9:
        v = int(hex_col[1:], 16)
        return ((v >> 16) & 0xFF, (v >> 8) & 0xFF, v & 0xFF, (v >> 24) & 0xFF)
    return (244, 241, 236, 217)


def _rounded_box_coverage(px: float, py: float, x0: float, y0: float, x1: float, y1: float, r: float) -> float:
    import math
    cx = (x0 + x1) * 0.5
    cy = (y0 + y1) * 0.5
    hx = (x1 - x0) * 0.5 - r
    hy = (y1 - y0) * 0.5 - r
    dx = abs(px - cx) - hx
    dy = abs(py - cy) - hy
    dist = math.hypot(max(dx, 0.0), max(dy, 0.0)) + min(max(dx, dy), 0.0) - r
    if dist <= -0.5:
        return 1.0
    if dist >= 0.5:
        return 0.0
    return 0.5 - dist


def render_rounded_card_png(size: int, pad: int, radius: float, fill_hex: str, border_hex: str) -> bytes:
    """Pure SDF AA rounded card matching ThemeFullHuaweiHonor.renderRoundedCardPng."""
    from io import BytesIO
    from PIL import Image
    fill = _parse_hex_argb(fill_hex)
    border = _parse_hex_argb(border_hex)
    data = bytearray(size * size * 4)
    x0, y0, x1, y1 = float(pad), float(pad), float(size - pad), float(size - pad)
    stroke = 1.5
    ix0, iy0, ix1, iy1 = x0 + stroke, y0 + stroke, x1 - stroke, y1 - stroke
    ir = max(0.0, radius - stroke)
    for y in range(size):
        py = y + 0.5
        row = y * size * 4
        for x in range(size):
            px = x + 0.5
            outer_cov = _rounded_box_coverage(px, py, x0, y0, x1, y1, radius)
            if outer_cov <= 0.0:
                continue
            inner_cov = _rounded_box_coverage(px, py, ix0, iy0, ix1, iy1, ir)
            fa = (fill[3] / 255.0) * inner_cov
            ba = (border[3] / 255.0) * max(0.0, outer_cov - inner_cov)
            oa = fa + ba
            if oa <= 1e-6:
                continue
            off = row + x * 4
            data[off] = min(255, max(0, int(round((fill[0] * fa + border[0] * ba) / oa))))
            data[off + 1] = min(255, max(0, int(round((fill[1] * fa + border[1] * ba) / oa))))
            data[off + 2] = min(255, max(0, int(round((fill[2] * fa + border[2] * ba) / oa))))
            data[off + 3] = min(255, max(0, int(round(oa * 255.0))))
    buf = BytesIO()
    Image.frombytes("RGBA", (size, size), bytes(data)).save(buf, "PNG", compress_level=6)
    return buf.getvalue()


def render_large_folder_plate(m: dict | None) -> bytes:
    fill_hex = m["folderBgLight"] if m is not None else "#D9F4F1EC"
    pri_hex = m["textPrimaryLight"] if m is not None else "#FF262320"
    border_hex = _with_alpha_hex(pri_hex, "22")
    radius = 12.0 if (m is not None and m.get("styleVariant") == "voxel") else 40.0
    return render_rounded_card_png(192, 10, radius, fill_hex, border_hex)


def _put_hw_dial_num_assets(files: dict[str, bytes], apk: ZipFile, src_prefix: str,
                            dst_dir: str, include_press: bool) -> None:
    if not all(_has_asset(apk, f"{src_prefix}{k}.png") for k in _DIAL_NUM_KEYS):
        return
    for k in _DIAL_NUM_KEYS:
        data = render_theme_image(apk, f"{src_prefix}{k}.png", 120, 120, png=True)
        files[f"{dst_dir}/dial_num_{k}.png"] = data
        if k == "star":
            files[f"{dst_dir}/xing.png"] = data
            if include_press:
                files[f"{dst_dir}/xingpress.png"] = data
        elif k == "pound":
            files[f"{dst_dir}/jing.png"] = data
            if include_press:
                files[f"{dst_dir}/jingpress.png"] = data
        else:
            files[f"{dst_dir}/dial_num_{k}_blk.png"] = data
            if include_press:
                files[f"{dst_dir}/dial_num_{k}_blk_press.png"] = data
                if k == "3":
                    # Retain official Theme Studio 12.0 typo without underscore
                    files[f"{dst_dir}/dial_num_3_blkpress.png"] = data


def write_huawei_full(apk: ZipFile, outer, m: dict, samples: list[bytes],
                      work_dir: Path, zip_cls, dyn_meta: dict | None = None) -> int:
    """Write official Huawei HarmonyOS/EMUI 12.0+ (.hwt) theme structure (full foldable/tablet previews, embedded hwext, mediacontroller)."""
    var = m["styleVariant"]
    acc = m["accent"]
    card = m["surfaceCardLight"]
    bg = m["surfaceLight"]
    pri = m["textPrimaryLight"]
    border = _blend_hex(bg, pri, 0.14)
    fw_xml = _color_xml("resources", _hw_framework_colors(m))

    # Wallpapers (phone 2160x2160 / 1080x2160 + dark mode home + tablet 3200x2560 + foldable 2480x2480)
    cover_jpg = render_full_preview(apk, samples, m, "home", 1080, 1920)
    icon_small = render_full_preview(apk, samples, m, "icons", 510, 340)
    icon_small_1 = render_full_preview(apk, samples, m, "icons", 640, 640)
    home_preview = render_full_preview(apk, samples, m, "home", 1080, 2160)
    icons2_preview = render_full_preview(apk, samples, m, "icons2", 1080, 2160)
    lock_preview = render_full_preview(apk, samples, m, "lock", 1080, 2160)
    land_preview = render_full_preview(apk, samples, m, "land", 2160, 1080)
    land_cover = render_full_preview(apk, samples, m, "land", 1920, 1080)
    tablet_wall = render_theme_image(apk, WALL_LAND, 3200, 2560)
    fold_wall = render_theme_image(apk, WALL_LAND, 2480, 2480)
    land_preview_wall = render_theme_image(apk, WALL_LAND, 2160, 1080)
    lock_wall = render_theme_image(apk, WALL_LOCK, 1080, 2160)
    outer.put_bytes("wallpaper/home_wallpaper_0.jpg", render_theme_image(apk, WALL_HOME_LIGHT, 2160, 2160))
    outer.put_bytes("wallpaper/unlock_wallpaper_0.jpg", lock_wall)
    outer.put_bytes("wallpaper-tablet/home_wallpaper_0.jpg", tablet_wall)
    outer.put_bytes("wallpaper-tablet/unlock_wallpaper_0.jpg", tablet_wall)
    outer.put_bytes("wallpaper-foldable/home_wallpaper_0.jpg", fold_wall)
    outer.put_bytes("wallpaper-foldable/unlock_wallpaper_0.jpg", fold_wall)
    if _has_asset(apk, WALL_HOME_DARK):
        outer.put_bytes("wallpaper/home_dark_wallpaper_0.jpg", render_theme_image(apk, WALL_HOME_DARK, 2160, 2160))
        outer.put_bytes("wallpaper-tablet/home_dark_wallpaper_0.jpg", render_theme_image(apk, WALL_HOME_DARK, 3200, 2560))
        outer.put_bytes("wallpaper-foldable/home_dark_wallpaper_0.jpg", render_theme_image(apk, WALL_HOME_DARK, 2480, 2480))
    _write_dynamic_unlock(apk, outer, m, lock_wall, _hw_unlock_xml(m["displayName"]))

    # 8 portrait preview JPGs + complete official 12.0 preview-tablet & preview-foldable JPGs (reusing encoded bytes)
    outer.put_bytes("preview/cover.jpg", cover_jpg)
    outer.put_bytes("preview/icon_small.jpg", icon_small)
    outer.put_bytes("preview/icon_small_1.jpg", icon_small_1)
    outer.put_bytes("preview/preview_icons_0.jpg", home_preview)
    outer.put_bytes("preview/preview_icons_1.jpg", icons2_preview)
    outer.put_bytes("preview/preview_unlock_0.jpg", lock_preview)
    outer.put_bytes("preview/preview_widget_0.jpg", home_preview)
    outer.put_bytes("preview/preview_widget_1.jpg", icons2_preview)
    outer.put_bytes("preview-tablet/cover.jpg", cover_jpg)
    outer.put_bytes("preview-tablet/cover_land.jpg", land_cover)
    outer.put_bytes("preview-tablet/icon_small.jpg", icon_small)
    outer.put_bytes("preview-tablet/icon_small_1.jpg", icon_small_1)
    outer.put_bytes("preview-tablet/preview_icons_0.jpg", home_preview)
    outer.put_bytes("preview-tablet/preview_unlock_0.jpg", lock_preview)
    outer.put_bytes("preview-tablet/preview_widget_0.jpg", home_preview)
    outer.put_bytes("preview-tablet/preview_widget_1.jpg", icons2_preview)
    outer.put_bytes("preview-tablet/preview_land_icons_0.jpg", land_preview)
    outer.put_bytes("preview-tablet/preview_land_unlock_0.jpg", land_preview_wall)
    outer.put_bytes("preview-tablet/preview_land_widget_0.jpg", land_preview)
    outer.put_bytes("preview-tablet/preview_land_widget_1.jpg", land_preview)
    outer.put_bytes("preview-foldable/cover.jpg", cover_jpg)
    outer.put_bytes("preview-foldable/icon_small.jpg", icon_small)
    outer.put_bytes("preview-foldable/icon_small_1.jpg", icon_small_1)
    outer.put_bytes("preview-foldable/preview_icons_0.jpg", home_preview)
    outer.put_bytes("preview-foldable/preview_unlock_0.jpg", lock_preview)
    outer.put_bytes("preview-foldable/preview_widget_0.jpg", home_preview)
    outer.put_bytes("preview-foldable/preview_widget_1.jpg", icons2_preview)

    modules = 0
    has_thumb = _has_asset(apk, "theme/seek_thumb.png")
    thumb_120 = render_theme_image(apk, "theme/seek_thumb.png", 120, 120, png=True) if has_thumb else None
    bg_emui_9 = _render_solid_nine_patch_pair(10, 10, bg)[1]
    edit_9 = _render_card_nine_patch_pair(154, 129, card, border, 18, var, 2, 16, 12)[1]
    spinner_9 = _render_card_nine_patch_pair(154, 129, card, border, 20, var, 2, 16, 12)[1]
    spinner_menu_9 = _render_card_nine_patch_pair(260, 118, card, border, 22, var, 2, 18, 12)[1]
    sb_v_9 = _render_soft_pill_pair(48, 36, _with_alpha_hex(pri, "33"), _TRANSPARENT, 12)[1]
    sb_h_9 = _render_soft_pill_pair(84, 48, _with_alpha_hex(pri, "33"), _TRANSPARENT, 12)[1]
    hwext_embedded = _hw_hwext_bundle(
        fw_xml, bg_emui_9, edit_9, spinner_9, spinner_menu_9, sb_v_9, sb_h_9, thumb_120,
        prefix="framework-res-hwext/",
    )

    # 1. framework-res-hwext (87 keys + 8 official compiled npTc .9.png + scrubbers/controls)
    fw_files = _hw_hwext_bundle(fw_xml, bg_emui_9, edit_9, spinner_9, spinner_menu_9, sb_v_9, sb_h_9, thumb_120)
    fw_files["res/drawable-xxhdpi/dialog_full_emui.9.png"] = _render_card_nine_patch_pair(180, 140, card, border, 28, var, 2, 18, 16)[1]
    fw_files["res/drawable-xxhdpi/popup_bg_emui.9.png"] = _render_card_nine_patch_pair(160, 120, card, border, 24, var, 2, 16, 14)[1]
    _put_img_if_present(fw_files, apk, "theme/switch_track_on.png", "res/drawable-xxhdpi/switch_track_on_emui.png", 150, 90)
    _put_img_if_present(fw_files, apk, "theme/switch_track_off.png", "res/drawable-xxhdpi/switch_track_off_emui.png", 150, 90)
    _put_img_if_present(fw_files, apk, "theme/switch_thumb_normal.png", "res/drawable-xxhdpi/switch_thumb_normal_emui.png", 60, 60)
    _put_img_if_present(fw_files, apk, "theme/switch_thumb_disabled.png", "res/drawable-xxhdpi/switch_thumb_disabled_emui.png", 60, 60)
    _put_img_if_present(fw_files, apk, "theme/check_on.png", "res/drawable-xxhdpi/btn_check_on_emui.png", 72, 72)
    _put_img_if_present(fw_files, apk, "theme/check_off.png", "res/drawable-xxhdpi/btn_check_off_emui.png", 72, 72)
    _put_img_if_present(fw_files, apk, "theme/radio_on.png", "res/drawable-xxhdpi/btn_radio_on_emui.png", 72, 72)
    _put_img_if_present(fw_files, apk, "theme/radio_off.png", "res/drawable-xxhdpi/btn_radio_off_emui.png", 72, 72)
    _put_img_if_present(fw_files, apk, "theme/dialog_close_light.png", "res/drawable-xxhdpi/ic_close_emui.png", 72, 72)
    _put_nested_zip(outer, "framework-res-hwext", work_dir, zip_cls, fw_files)
    modules += 1

    # 2. com.android.systemui (14 unique keys + complete embedded hwext + compact statusbar + volume/media/PIN)
    sysui_xml = _color_xml("resources", _hw_sysui_colors(m))
    sysui_files: dict[str, bytes] = dict(hwext_embedded)
    sysui_files["theme.xml"] = sysui_xml
    sysui_files["res/drawable-xxhdpi/volume_popup.9.png"] = _render_card_nine_patch_pair(234, 134, card, border, 28, var, 2, 18, 16)[1]
    sysui_files["res/drawable-xxhdpi/volume_panel_card.9.png"] = _render_card_nine_patch_pair(180, 240, card, border, 32, var, 2, 18, 18)[1]
    sysui_files["res/drawable-xxhdpi/notification_material_bg.9.png"] = _render_card_nine_patch_pair(160, 120, card, border, 26, var, 2, 16, 14)[1]
    try:
        import theme_statusbar as _tsb
    except ImportError:
        from . import theme_statusbar as _tsb
    for st_name, st_bytes in _tsb.render_generic_statusbar_icons(m).items():
        sysui_files[f"res/drawable-xxhdpi/{st_name}"] = st_bytes
    if thumb_120 is not None:
        sysui_files["res/drawable-xxhdpi/hwseekbar_slider_thumb_normal_emui.png"] = thumb_120
        sysui_files["res/drawable-xxhdpi/hwseekbar_slider_thumb_pressed_emui.png"] = thumb_120
        sysui_files["res/drawable-xxhdpi/hwseekbar_slider_thumb_disable_emui.png"] = thumb_120
        sysui_files["res/drawable-xxhdpi/ic_seekbar_thumb.png"] = render_theme_image(apk, "theme/seek_thumb.png", 96, 96, png=True)
    for vol_kind, dst_name in _VOL_ICON_MAP:
        _put_img_if_present(sysui_files, apk, f"theme/vol/vol_{vol_kind}_light.png", f"res/drawable-xxhdpi/{dst_name}", 84, 84)
    _put_img_if_present(sysui_files, apk, "theme/media_player_bg.png", "res/drawable-xxhdpi/media_player_bg.png", 540, 240)
    _put_img_if_present(sysui_files, apk, "theme/volume_panel_bg.png", "res/drawable-xxhdpi/volume_panel_bg.png", 200, 420)
    _put_img_if_present(sysui_files, apk, "theme/lock_pin_key_bg.png", "res/drawable-xxhdpi/keyguard_pin_key_bg.png", 144, 144)
    _put_img_if_present(sysui_files, apk, "theme/lock_pin_dot_empty.png", "res/drawable-xxhdpi/keyguard_pin_dot_empty.png", 44, 44)
    _put_img_if_present(sysui_files, apk, "theme/lock_pin_dot_filled.png", "res/drawable-xxhdpi/keyguard_pin_dot_filled.png", 44, 44)
    _put_img_if_present(sysui_files, apk, "theme/fp_icon.png", "res/drawable-xxhdpi/fp_icon.png", 144, 144)
    _put_img_if_present(sysui_files, apk, "theme/fp_ring.png", "res/drawable-xxhdpi/fp_ring.png", 216, 216)
    _put_img_if_present(sysui_files, apk, "theme/aod_emblem.png", "res/drawable-xxhdpi/aod_emblem.png", 240, 240)
    _put_nested_zip(outer, "com.android.systemui", work_dir, zip_cls, sysui_files)
    modules += 1

    # 3. com.huawei.android.launcher (13 keys + complete embedded hwext + .9.png + folder/dock/indicator)
    mark_9 = _render_card_nine_patch_pair(54, 54, acc, card, 20, var, 2, 6, 6)[1]
    edit_del_9 = _render_card_nine_patch_pair(102, 102, _blend_hex(card, _HW_RED, 0.14), _with_alpha_hex(_HW_RED, "55"), 28, var, 2, 12, 12)[1]
    edit_share_9 = _render_card_nine_patch_pair(102, 102, _blend_hex(card, acc, 0.14), _with_alpha_hex(acc, "55"), 28, var, 2, 12, 12)[1]
    launcher_files: dict[str, bytes] = dict(hwext_embedded)
    launcher_files["theme.xml"] = _color_xml("resources", _hw_launcher_colors(m, dyn_meta))
    launcher_files["res/drawable-xxhdpi/ic_mark.9.png"] = mark_9
    launcher_files["res/drawable-xxhdpi/ic_edit_delete.9.png"] = edit_del_9
    launcher_files["res/drawable-xxhdpi/ic_edit_share.9.png"] = edit_share_9
    _put_img_if_present(launcher_files, apk, "theme/folder_bg.png", "res/drawable-xxhdpi/folder_bg.png", 256, 256)
    _put_img_if_present(launcher_files, apk, "theme/folder_icon_cover.png", "res/drawable-xxhdpi/folder_icon_cover.png", 204, 204)
    _put_img_if_present(launcher_files, apk, "theme/dock_bar_bg.png", "res/drawable-xxhdpi/dock_bar_bg.png", 540, 120)
    _put_img_if_present(launcher_files, apk, "theme/indicator_active.png", "res/drawable-xxhdpi/page_indicator_active.png", 48, 48)
    _put_img_if_present(launcher_files, apk, "theme/indicator_inactive.png", "res/drawable-xxhdpi/page_indicator_inactive.png", 48, 48)
    _put_nested_zip(outer, "com.huawei.android.launcher", work_dir, zip_cls, launcher_files)
    modules += 1

    # 4. com.android.contacts (37 keys + complete embedded hwext + 5 official compiled npTc .9.png + dialer sprites)
    dial_9 = _render_solid_nine_patch_pair(12, 12, m["dialerBgLight"])[1]
    header_9 = _render_solid_nine_patch_pair(12, 12, bg)[1]
    company_9 = _render_card_nine_patch_pair(120, 120, card, border, 20, var, 2, 14, 14)[1]
    fastscroll_9 = _render_card_nine_patch_pair(180, 180, card, border, 32, var, 2, 18, 18)[1]
    profile_9 = _render_card_nine_patch_pair(256, 256, card, border, 28, var, 2, 20, 20)[1]
    contacts_files: dict[str, bytes] = dict(hwext_embedded)
    contacts_files["theme.xml"] = _color_xml("resources", _hw_contacts_colors(m))
    contacts_files["res/drawable-xxhdpi/dialpad_background_drawable.9.png"] = dial_9
    contacts_files["res/drawable-xxhdpi/header_background4.9.png"] = header_9
    contacts_files["res/drawable-xxhdpi/company_pop_background.9.png"] = company_9
    contacts_files["res/drawable-xxhdpi/fastscroll_familyname_normal.9.png"] = fastscroll_9
    contacts_files["res/drawable-xxhdpi/profile_simple_card_background.9.png"] = profile_9
    _put_img_if_present(contacts_files, apk, "theme/dial_btn.png", "res/drawable-xxhdpi/dial_btn_normal.png", 168, 168)
    _put_img_if_present(contacts_files, apk, "theme/dial_key_sel.png", "res/drawable-xxhdpi/dial_key_pressed.png", 240, 102)
    _put_img_if_present(contacts_files, apk, "theme/dial_call_fab.png", "res/drawable-xxhdpi/dial_call_fab.png", 192, 192)
    _put_img_if_present(contacts_files, apk, "theme/dial_del.png", "res/drawable-xxhdpi/dial_btn_del.png", 96, 96)
    for tab in _DIAL_TABS:
        _put_img_if_present(contacts_files, apk, f"theme/dial_tab_{tab}.png", f"res/drawable-xxhdpi/dial_tab_{tab}.png", 72, 72)
    _put_hw_dial_num_assets(contacts_files, apk, "theme/dial_num_", "res/drawable-xxhdpi", True)
    _put_nested_zip(outer, "com.android.contacts", work_dir, zip_cls, contacts_files)
    modules += 1

    # 5. com.android.mms (11 keys + complete embedded hwext + 16 official compiled npTc bubbles/cards + empty/verify)
    out_border = _blend_hex(m["mmsBubbleOut"], "#FF000000", 0.12)
    in_press = _blend_hex(m["mmsBubbleInLight"], pri, 0.10)
    out_press = _blend_hex(m["mmsBubbleOut"], "#FF000000", 0.16)
    card_press = _blend_hex(card, pri, 0.08)
    bub_in_9 = _render_card_nine_patch_pair(161, 103, m["mmsBubbleInLight"], border, 24, var, 2, 20, 14)[1]
    bub_in_press_9 = _render_card_nine_patch_pair(161, 103, in_press, border, 24, var, 2, 20, 14)[1]
    bub_out_9 = _render_card_nine_patch_pair(161, 103, m["mmsBubbleOut"], out_border, 24, var, 2, 20, 14)[1]
    bub_out_enc_9 = _render_card_nine_patch_pair(172, 102, m["mmsBubbleOut"], out_border, 24, var, 2, 20, 14)[1]
    bub_out_press_9 = _render_card_nine_patch_pair(161, 103, out_press, out_border, 24, var, 2, 20, 14)[1]
    attach_9 = _render_card_nine_patch_pair(161, 103, card, border, 22, var, 2, 18, 14)[1]
    card_127_9 = _render_card_nine_patch_pair(127, 111, card, border, 20, var, 2, 14, 14)[1]
    card_127_press_9 = _render_card_nine_patch_pair(127, 111, card_press, border, 20, var, 2, 14, 14)[1]
    card_v4_9 = _render_card_nine_patch_pair(240, 120, card, border, 24, var, 2, 20, 16)[1]
    mms_files: dict[str, bytes] = dict(hwext_embedded)
    mms_files["theme.xml"] = _color_xml("resources", _hw_mms_colors(m))
    mms_files["res/drawable-xxhdpi/message_pop_incoming_bg.9.png"] = bub_in_9
    mms_files["res/drawable-xxhdpi/message_slide_pop_incoming_bg.9.png"] = bub_in_9
    mms_files["res/drawable-xxhdpi/message_pop_favorite_bg.9.png"] = bub_in_9
    mms_files["res/drawable-xxhdpi/message_pop_rcs_favorite_bg.9.png"] = bub_in_9
    mms_files["res/drawable-xxhdpi/message_pop_rcs_receive_bg_long_press.9.png"] = bub_in_press_9
    mms_files["res/drawable-xxhdpi/message_pop_send_bg.9.png"] = bub_out_9
    mms_files["res/drawable-xxhdpi/message_pop_rcs_send_bg.9.png"] = bub_out_9
    mms_files["res/drawable-xxhdpi/message_slide_pop_send_bg.9.png"] = bub_out_9
    mms_files["res/drawable-xxhdpi/message_location_pop_send_bg.9.png"] = bub_out_9
    mms_files["res/drawable-xxhdpi/encrypted_message_pop_send_bg.9.png"] = bub_out_enc_9
    mms_files["res/drawable-xxhdpi/message_pop_rcs_send_bg_long_press.9.png"] = bub_out_press_9
    mms_files["res/drawable-xxhdpi/message_pop_rcs_image_bg_long_press.9.png"] = bub_out_press_9
    mms_files["res/drawable-xxhdpi/message_attachment_preview_bg.9.png"] = attach_9
    mms_files["res/drawable-xxhdpi/a2p_card_pop_bg_long_press.9.png"] = card_127_press_9
    mms_files["res/drawable-xxhdpi/v_bg_3.9.png"] = card_127_9
    mms_files["res/drawable-xxhdpi/v_bg_4.9.png"] = card_v4_9
    _put_img_if_present(mms_files, apk, "theme/mms_empty.png", "res/drawable-xxhdpi/mms_empty_illustration.png", 285, 198)
    _put_img_if_present(mms_files, apk, "theme/sms_verify_icon.png", "res/drawable-xxhdpi/sms_verify_icon.png", 96, 96)
    _put_nested_zip(outer, "com.android.mms", work_dir, zip_cls, mms_files)
    modules += 1

    # 6. com.android.incallui (3 keys + minimal 2-key embedded hwext + call cards + avatar/answer/decline)
    incall_files: dict[str, bytes] = {
        "theme.xml": _color_xml("resources", _hw_incallui_colors(m)),
        "framework-res-hwext/theme.xml": _color_xml("resources", _hw_incallui_hwext_colors(m)),
        "res/drawable-xxhdpi/incall_card_bg.9.png": _render_card_nine_patch_pair(200, 160, card, border, 32, var, 2, 20, 18)[1],
        "res/drawable-xxhdpi/incall_panel_bg.9.png": _render_card_nine_patch_pair(180, 140, card, border, 28, var, 2, 18, 16)[1],
    }
    _put_img_if_present(incall_files, apk, "theme/incall_avatar_bg.png", "res/drawable-xxhdpi/incall_avatar_bg.png", 240, 240)
    _put_img_if_present(incall_files, apk, "theme/incall_answer.png", "res/drawable-xxhdpi/incall_answer_btn.png", 144, 144)
    _put_img_if_present(incall_files, apk, "theme/incall_decline.png", "res/drawable-xxhdpi/incall_decline_btn.png", 144, 144)
    _put_nested_zip(outer, "com.android.incallui", work_dir, zip_cls, incall_files)
    modules += 1

    # 7–9. Official Theme Studio 11.0.20.310 dialer-settings modules (+ recorder disc/button)
    for mod in ("com.android.phone", "com.android.server.telecom", "com.huawei.phone.recorder"):
        mod_files = dict(hwext_embedded)
        if mod == "com.huawei.phone.recorder":
            _put_img_if_present(mod_files, apk, "theme/recorder_disc.png", "res/drawable-xxhdpi/recorder_disc.png", 256, 256)
            _put_img_if_present(mod_files, apk, "theme/recorder_btn_rec.png", "res/drawable-xxhdpi/recorder_btn_rec.png", 144, 144)
        _put_nested_zip(outer, mod, work_dir, zip_cls, mod_files)
        modules += 1

    # 10. Official Theme Studio 12.0 systemui outputFile mirror: com.huawei.mediacontroller (播控中心)
    media_ctrl_files: dict[str, bytes] = {
        "theme.xml": sysui_xml,
        "framework-res-hwext/theme.xml": fw_xml,
        "res/drawable-xxhdpi/media_card_bg.9.png": _render_card_nine_patch_pair(200, 120, card, border, 28, var, 2, 18, 14)[1],
    }
    _put_img_if_present(media_ctrl_files, apk, "theme/media_player_bg.png", "res/drawable-xxhdpi/media_player_bg.png", 540, 240)
    _put_nested_zip(outer, "com.huawei.mediacontroller", work_dir, zip_cls, media_ctrl_files)
    modules += 1

    # 11–16. v12.6 Huawei HarmonyOS/EMUI app modules (no night/, compiled npTc .9.png)
    hw_app_xml = _color_xml("resources", _hw_app_colors(m))
    hw_card_9 = _render_card_nine_patch_pair(180, 140, card, border, 28, var, 2, 18, 16)[1]
    for mod, card_name in (
        ("com.huawei.deskclock", "deskclock_card_bg.9.png"),
        ("com.huawei.calendar", "calendar_card_bg.9.png"),
        ("com.huawei.notepad", "notes_card_bg.9.png"),
        ("com.huawei.filemanager", "fm_card_bg.9.png"),
        ("com.huawei.calculator", "calc_card_bg.9.png"),
        ("com.huawei.photos", "gallery_card_bg.9.png"),
    ):
        app_files: dict[str, bytes] = {
            "theme.xml": hw_app_xml,
            "framework-res-hwext/theme.xml": fw_xml,
            f"res/drawable-xxhdpi/{card_name}": hw_card_9,
        }
        if mod == "com.huawei.deskclock":
            if _has_asset(apk, "theme/clock_dial_day.png"):
                dial_l = render_theme_image(apk, "theme/clock_dial_day.png", 360, 360, png=True)
                app_files["res/drawable-xxhdpi/img_widget_white.png"] = dial_l
                app_files["res/drawable-xxhdpi/img_widget_preview.png"] = dial_l
            for hand in ("hour", "minute", "second"):
                _put_img_if_present(app_files, apk, f"theme/clock_hand_{hand}.png", f"res/drawable-xxhdpi/widget_{hand}.png", 360, 360)
            for btn_nm in ("clock_btn_start.png", "clock_btn_end.png", "clock_btn_reset.png"):
                _put_img_if_present(app_files, apk, f"theme/{btn_nm}", f"res/drawable-xxhdpi/{btn_nm}", 144, 144)
        elif mod == "com.huawei.calendar":
            _put_img_if_present(app_files, apk, "theme/widget_calendar_card.png", "res/drawable-xxhdpi/widget_calendar_card.png", 480, 240)
            _put_img_if_present(app_files, apk, "theme/indicator_active.png", "res/drawable-xxhdpi/calendar_indicator_active.png", 48, 48)
            _put_img_if_present(app_files, apk, "theme/indicator_inactive.png", "res/drawable-xxhdpi/calendar_indicator_inactive.png", 48, 48)
        elif mod == "com.huawei.notepad":
            _put_img_if_present(app_files, apk, "theme/notes_paper_bg.png", "res/drawable-xxhdpi/notes_paper_bg.png", 360, 360)
            _put_img_if_present(app_files, apk, "theme/notes_fab_add.png", "res/drawable-xxhdpi/notes_fab_add.png", 128, 128)
            _put_img_if_present(app_files, apk, "theme/check_on.png", "res/drawable-xxhdpi/notes_check_on.png", 64, 64)
            _put_img_if_present(app_files, apk, "theme/check_off.png", "res/drawable-xxhdpi/notes_check_off.png", 64, 64)
        elif mod == "com.huawei.filemanager":
            for cat in _FM_CATEGORIES:
                _put_img_if_present(app_files, apk, f"theme/fm/{cat}.png", f"res/drawable-xxhdpi/fm_category_{cat}.png", 90, 90)
        elif mod == "com.huawei.calculator":
            for ck in ("num", "op", "eq"):
                _put_img_if_present(app_files, apk, f"theme/calc_key_{ck}.png", f"res/drawable-xxhdpi/calc_key_{ck}.png", 144, 144)
        elif mod == "com.huawei.photos":
            _put_img_if_present(app_files, apk, "theme/gallery_card_art.webp", "res/drawable-xxhdpi/gallery_card_art.png", 360, 792)
            _put_img_if_present(app_files, apk, "theme/check_on.png", "res/drawable-xxhdpi/gallery_check_on.png", 64, 64)
            _put_img_if_present(app_files, apk, "theme/check_off.png", "res/drawable-xxhdpi/gallery_check_off.png", 64, 64)
        _put_nested_zip(outer, mod, work_dir, zip_cls, app_files)
        modules += 1
    return modules


def _hn_accent_pair(m: dict, night: bool) -> tuple[str, str]:
    if night:
        return m["accentDark"], m["accentPressedDark"]
    return m["accent"], m["accentPressed"]


def _hn_on_accent(m: dict, night: bool, acc: str) -> str:
    if night and acc != m["accent"]:
        h = acc.lstrip("#")
        rgb = h[2:] if len(h) == 8 else h
        r, g, b = int(rgb[0:2], 16), int(rgb[2:4], 16), int(rgb[4:6], 16)
        if 0.2126 * r + 0.7152 * g + 0.0722 * b > 155.0:
            return "#FF000000"
    return "#FFFFFFFF"


def _hn_framework_colors(m: dict, night: bool = False, extras: tuple[str, ...] = ()) -> list[tuple[str, str]]:
    """All 66 official Honor MagicOS 8.1 framework-res-hnext/theme.xml magic_* keys (+ optional module extras)."""
    acc = m["accentDark"] if night else m["accent"]
    bg = m["surfaceDark"] if night else m["surfaceLight"]
    card = m["surfaceCardDark"] if night else m["surfaceCardLight"]
    pri = m["textPrimaryDark"] if night else m["textPrimaryLight"]
    inv = m["surfaceDark"] if night else card
    subbg = _blend_hex(bg, pri, 0.06)
    toolbar_bg = _with_alpha_hex(card, "F2")
    bar_blur = _with_alpha_hex(card, "FE")
    pri_e6 = _with_alpha_hex(pri, "E6")
    hint_99 = _with_alpha_hex(pri, "99")
    ctl_19 = _with_alpha_hex(pri, "19")
    div_33 = _with_alpha_hex(pri, "33")
    edge_4d = _with_alpha_hex(pri, "4D")
    click_0c = _with_alpha_hex(pri, "0C")
    items: list[tuple[str, str]] = [
        ("magic_appbar_bg", _TRANSPARENT),
        ("magic_appbar_bg_blur", _TRANSPARENT),
        ("hwtoolbar_background", _TRANSPARENT),
        ("magic_toolbar_bg", toolbar_bg),
        ("magic_toolbar_bg_blur", bar_blur),
        ("magic_navigationbar_bg", toolbar_bg),
        ("magic_navigationbar_bg_blur", bar_blur),
        ("navigationbar_magic_light", toolbar_bg),
        ("magic_subtab_bg", _TRANSPARENT),
        ("magic_subtab_bg_blur", _TRANSPARENT),
        ("magic_color_tips_bg", toolbar_bg),
        ("magic_color_bg", _TRANSPARENT),
        ("magic_control_normal", ctl_19),
        ("magic_color_divider_horizontal", div_33),
        ("magic_color_connected", _HN_GREEN),
        ("magic_accent", acc),
        ("magic_functional_blue", acc),
        ("magic_switch_bg_on", acc),
        ("magic_functional_red", _HN_RED),
        ("magic_progress", acc),
        ("hwsubtab_magic_subtab_text_on", acc),
        ("magic_subtab_text_on", acc),
        ("hwsubtab_indicator_color", acc),
        ("magic_subtab_line_on", acc),
        ("magic_bottombar_icon_on", acc),
        ("magic_bottombar_text_on", acc),
        ("magic_primary", pri_e6),
        ("magic_spinner_icon", pri),
        ("magic_color_spinner_icon", pri),
        ("magic_text_primary", pri_e6),
        ("magic_appbar_icon", pri_e6),
        ("magic_appbar_icon_pressed", pri_e6),
        ("magic_appbar_title", pri_e6),
        ("magic_toolbar_icon", pri_e6),
        ("magic_toolbar_icon_actived", acc),
        ("magic_toolbar_icon_pressed", pri_e6),
        ("magic_toolbar_text", pri_e6),
        ("magic_toolbar_text_actived", acc),
        ("magic_toolbar_text_pressed", pri_e6),
        ("hwsubtab_magic_subtab_text_off", pri_e6),
        ("magic_subtab_text_off", pri_e6),
        ("magic_bottombar_icon_off", pri_e6),
        ("magic_bottombar_text_off", pri_e6),
        ("magic_text_hint", hint_99),
        ("magic_icon_tertiary", pri_e6),
        ("magic_secondary", pri_e6),
        ("magic_appbar_subtitle", pri_e6),
        ("magic_fastscroll_lable_bg", ctl_19),
        ("switch_track_off_bg_magic", ctl_19),
        ("switch_off_disable_magic", ctl_19),
        ("magic_checkbox_boxedge", edge_4d),
        ("magic_switch_outline_off", edge_4d),
        ("magic_switch_bg_off", ctl_19),
        ("magic_white_bg", ctl_19),
        ("magic_dialog_bg_blur", _with_alpha_hex(card, "B8")),
        ("magic_dialog_bg", card),
        ("magic_toast_bg", subbg),
        ("magic_color_subheader_divider", div_33),
        ("clickeffic_default_color_magic", click_0c),
        ("magic_color_fg", pri),
        ("magic_color_fg_inverse", inv),
        ("magic_color_gray_10", pri_e6),
        ("magic_color_gray_7", pri_e6),
        ("magic_text_primary_inverse", inv),
        ("magic_primary_inverse", inv),
        ("magic_listcard_bg_translucent", card),
    ]
    if extras:
        extra_map = {
            "hwsubtab_emui_subtab_text_off": hint_99,
            "hwsubtab_emui_subtab_text_on": acc,
            "magic_activated": acc,
            "magic_card_bg": card,
            "magic_clickeffic_default_color": click_0c,
            "magic_color_primary": pri,
            "magic_color_quaternary": pri,
            "magic_color_text_primary": pri,
            "magic_color_text_secondary": hint_99,
            "magic_color_text_tertiary": _with_alpha_hex(pri, "61"),
        }
        for k in extras:
            items.append((k, extra_map[k]))
    return items


def _hn_sysui_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 40 official Honor MagicOS 8–11 com.android.systemui/theme.xml color keys (calibrated for MagicOS 10/11 translucency)."""
    acc = m["accentDark"] if night else m["accent"]
    bg = m["surfaceDark"] if night else m["surfaceLight"]
    card = m["surfaceCardDark"] if night else m["surfaceCardLight"]
    pri = m["textPrimaryDark"] if night else m["textPrimaryLight"]
    track_off = _blend_hex(bg, pri, 0.10)
    ctrl_3 = _blend_hex(bg, pri, 0.30)
    blur_mask = _with_alpha_hex(card, "CC" if night else "B8")
    return [
        ("qs_customize_background_color1", blur_mask),
        ("qs_tile_icon_color", _with_alpha_hex(pri, "CC")),
        ("control_main_color", card),
        ("ripple_drawable_dark_color", _with_alpha_hex(_blend_hex(bg, pri, 0.15), "80")),
        ("notification_button_pressed_bg_color", _with_alpha_hex(pri, "0D")),
        ("qs_tile_tint_on", m["qsIconActive"]),
        ("volume_image_color", acc),
        ("notification_background_color_without_alpha", card),
        ("volume_progress_back_color", _with_alpha_hex(pri, "19")),
        ("volume_background_color", blur_mask),
        ("volume_background_lower_color", _with_alpha_hex(card, "F2")),
        ("volume_unfocus", _with_alpha_hex(pri, "61")),
        ("volume_line_color", _with_alpha_hex(pri, "61")),
        ("magic_color_bg", _with_alpha_hex(pri, "4D")),
        ("magic_control_normal_3", ctrl_3),
        ("magic_accent", acc),
        ("hwswitch_off_track_bg", track_off),
        ("switch_track_off_bg_magic", track_off),
        ("switch_off_disable_magic", _with_alpha_hex(pri, "0E")),
        ("magic_color_quaternary", pri),
        ("hnnotification_icon_color", pri),
        ("hnnotification_accent", acc),
        ("panel_slider_blur_mask", blur_mask),
        ("panel_slider_no_blur_color", card),
        ("hnnotification_brightness_icon_color", pri),
        ("hnnotification_brightness_slider_color", _with_alpha_hex(pri, "4D")),
        ("icon_volume_dialog_color", pri),
        ("volume_slider_background_color", blur_mask),
        ("bg_slider_noblur_second", blur_mask),
        ("magic_color_text_primary", pri),
        ("magic_color_secondary", pri),
        ("magic_activated", acc),
        ("magic_functional_blue", acc),
        ("magic_launchercard_public_color_text_secondary", pri),
        ("magic_launchercard_public_btn_bg", acc),
        ("magic_control_normal", _with_alpha_hex(pri, "CC")),
        ("hnnotification_default_color", card),
        ("magic_listcard_bg_translucent", card),
        ("custom_tile_bg_without_blur", blur_mask),
        ("magic_color_fg", pri),
    ]


def _hn_launcher_colors(m: dict, dyn_meta: dict | None, night: bool = False) -> list[tuple[str, str]]:
    """All 29 official Honor MagicOS 8–11 com.hihonor.android.launcher/theme.xml color keys."""
    acc = m["accentDark"] if night else m["accent"]
    bg = m["surfaceDark"] if night else m["surfaceLight"]
    card = m["surfaceCardDark"] if night else m["surfaceCardLight"]
    dk_card = m["surfaceCardDark"]
    pri = m["textPrimaryDark"] if night else m["textPrimaryLight"]
    track_off = _blend_hex(bg, pri, 0.10)
    ctrl_3 = _blend_hex(bg, pri, 0.30)
    blur_light = _with_alpha_hex(card, "85")
    blur_dark = _with_alpha_hex(dk_card, "85")
    raw_cal_date = (dyn_meta or {}).get("calendarDateColor") or acc
    raw_cal_week = (dyn_meta or {}).get("calendarWeekdayColor") or pri
    cal_date = pri if (night and _is_dark_argb_hex(raw_cal_date)) else raw_cal_date
    cal_week = pri if (night and _is_dark_argb_hex(raw_cal_week)) else raw_cal_week
    cal_shadow = (dyn_meta or {}).get("calendarShadowColor") or _TRANSPARENT
    return [
        ("folder_background_simple", card),
        ("workspace_app_text_color", "#FFFFFFFF"),
        ("folder_app_text_color", pri if night else m["folderTextLight"]),
        ("widget_text_color", "#FFFFFFFF"),
        ("calendar_dynamic_date", cal_date),
        ("calendar_dynamic", cal_week),
        ("calendar_dynamic_shadow", cal_shadow),
        ("clock_dynamic_icon_color", pri),
        ("alphaindexer_pop_text_color", pri),
        ("ic_home_checkbox_off_center_color", card),
        ("ic_home_checkbox_off_rim_color", pri),
        ("drawer_select_letter", acc),
        ("magic_activated", acc),
        ("magic_color_quaternary", pri),
        ("magic_color_bg", _with_alpha_hex(pri, "4D")),
        ("magic_control_normal_3", ctrl_3),
        ("magic_accent", acc),
        ("hwswitch_off_track_bg", track_off),
        ("switch_track_off_bg_magic", track_off),
        ("switch_off_disable_magic", _with_alpha_hex(pri, "0E")),
        ("magic_color_fg_inverse", "#FFFFFFFF"),
        ("magic_listcard_bg_translucent", card),
        ("magic_dialog_alert_button_text", _with_alpha_hex(pri, "CC")),
        ("app_card_bg_color_blur", blur_light),
        ("app_card_bg_color_blur_light", blur_light),
        ("app_card_bg_color_blur_night", blur_dark),
        ("dock_background_blur_color", blur_light),
        ("app_card_round_default_color", blur_light),
        ("magic_toolbar_bg", _with_alpha_hex(card, "F2")),
    ]


def _hn_contacts_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 88 official Honor MagicOS 8.1 com.hihonor.contacts/theme.xml color keys."""
    acc, acc_p = _hn_accent_pair(m, night)
    fab_fg = _hn_on_accent(m, night, acc)
    bg = m["surfaceDark"] if night else m["surfaceLight"]
    card = m["surfaceCardDark"] if night else m["surfaceCardLight"]
    pri = m["textPrimaryDark"] if night else m["textPrimaryLight"]
    call = m["dialerCallBtn"]
    call_p = _blend_hex(call, "#FF000000", 0.14)
    sh = _with_alpha_hex(pri, "4D")
    track_off = _blend_hex(bg, pri, 0.10)
    ctrl_3 = _blend_hex(bg, pri, 0.30)
    seg_bg = _blend_hex(bg, pri, 0.10)
    gray_2 = _blend_hex(bg, pri, 0.05)
    hint_99 = _with_alpha_hex(pri, "99")
    return [
        ("hwfab_bg", acc),
        ("emui_fab_bg_normal", acc),
        ("hwfab_pressed", acc_p),
        ("emui_fab_bg_pressed", acc_p),
        ("hwfab_shadow_start", sh),
        ("emui_fab_shadow_start", sh),
        ("hwfab_shadow_end", sh),
        ("emui_fab_shadow_end", sh),
        ("dial_fab_backgrounp", call),
        ("dial_fab_backgrounp_pressed", call_p),
        ("dial_fab_backgrounp_focue", call),
        ("dial_hwfab_shadow_start", _with_alpha_hex(call, "4D")),
        ("dial_hwfab_shadow_end", _with_alpha_hex(call, "4D")),
        ("hwfab_icon_start", fab_fg),
        ("emui_fab_icon_start", fab_fg),
        ("hwfab_icon_end", fab_fg),
        ("emui_fab_icon_end", fab_fg),
        ("contact_svg_icon_base_green_color_a", call),
        ("contact_svg_icon_base_grey_color_c", _blend_hex(bg, pri, 0.16)),
        ("bottom_tab_bg", card),
        ("tips_and_divider_color", _with_alpha_hex(pri, "0C")),
        ("hwsubtab_emui_color_bg", _TRANSPARENT),
        ("editor_default_avatar_element_icon", _with_alpha_hex(card, "99")),
        ("hwsubtab_emui_subtab_text_on", acc),
        ("hwsubtab_indicator_color", acc),
        ("hwsubtab_emui_subtab_text_off", pri),
        ("background_change", "#00000002"),
        ("hicall_recent_call_type_image", "#FFFFFFFF"),
        ("hwdotspageindicator_emui_gray_3", pri),
        ("emui_accent", acc),
        ("familyname_overlay_list_divider", _with_alpha_hex(pri, "1F")),
        ("divider_color", _with_alpha_hex(pri, "14")),
        ("contacts_header_background", _TRANSPARENT),
        ("hwsubtab_magic_subtab_text_off", pri),
        ("magic_accent", acc),
        ("hwsubtab_magic_subtab_text_on", acc),
        ("magic_fab_icon_start", fab_fg),
        ("magic_fab_icon_end", fab_fg),
        ("magic_fab_bg_normal", acc),
        ("magic_fab_shadow_start", sh),
        ("magic_fab_shadow_end", _with_alpha_hex(acc, "4D")),
        ("magic_fab_bg_pressed", acc_p),
        ("hwdotspageindicator_magic_gray_3", pri),
        ("hwsubtab_magic_color_bg", _TRANSPARENT),
        ("magic_bottombar_text_off", hint_99),
        ("magic_bottombar_icon_off", hint_99),
        ("magic_bottombar_text_on", acc),
        ("magic_bottombar_icon_on", acc),
        ("magic_color_primary", pri),
        ("magic_primary", pri),
        ("magic_color_4_500", call),
        ("magic_color_fg_inverse", "#FFFFFFFF"),
        ("magic_color_text_secondary", hint_99),
        ("magic_text_primary", pri),
        ("magic_functional_blue", acc),
        ("hnbannerpattern_background_color_gray", _with_alpha_hex(pri, "0C")),
        ("magic_color_fg", pri),
        ("magic_grayblue_400", acc),
        ("magic_grayblue_50", card),
        ("magic_color_text_primary", _with_alpha_hex(pri, "E5")),
        ("magic_color_bg_cardview", _TRANSPARENT),
        ("magic_activated", acc),
        ("magic_color_secondary", pri),
        ("magic_color_bg", _TRANSPARENT),
        ("magic_control_normal_3", ctrl_3),
        ("hwswitch_off_track_bg", track_off),
        ("switch_track_off_bg_magic", track_off),
        ("switch_off_disable_magic", _with_alpha_hex(pri, "0E")),
        ("magic_color_quaternary", pri),
        ("magic_subtab_line_on", acc),
        ("magic_subtab_text_on", acc),
        ("magic_toolbar_bg", _with_alpha_hex(card, "F2")),
        ("magic_color_divider_horizontal", _with_alpha_hex(pri, "33")),
        ("magic_clickeffic_default_color", _with_alpha_hex(pri, "0D")),
        ("magic_listcard_bg_translucent", card),
        ("segment_radiobutton_bg", card),
        ("segment_radiogroup_bg", seg_bg),
        ("magic_gray_2", gray_2),
        ("custom_card_blue_btn_bg", call),
        ("custom_card_icon_color", "#FFFFFFFF"),
        ("custom_card_color_text_primary", _with_alpha_hex(pri, "E5")),
        ("custom_card_text_primary_inverse", "#FFFFFFFF"),
        ("custom_card_color_text_secondary", hint_99),
        ("custom_card_icon_color1", "#FFFFFFFF"),
        ("custom_card_tip_icon_color", call),
        ("custom_magic_accent_press", _with_alpha_hex(call, "61")),
        ("custom_extra_small_card_dial_btn_bg_press", call_p),
        ("custom_extra_small_card_dial_btn_bg", call),
    ]


def _hn_mms_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 44 official Honor MagicOS 8.1 com.hihonor.mms/theme.xml color keys."""
    acc, acc_p = _hn_accent_pair(m, night)
    fab_fg = _hn_on_accent(m, night, acc)
    bg = m["surfaceDark"] if night else m["surfaceLight"]
    card = m["surfaceCardDark"] if night else m["surfaceCardLight"]
    pri = m["textPrimaryDark"] if night else m["textPrimaryLight"]
    out_bg = m["mmsBubbleOut"]
    out_txt = m["mmsBubbleOutText"]
    track_off = _blend_hex(bg, pri, 0.10)
    sh = _with_alpha_hex(pri, "4D")
    return [
        ("fab_new_message_bg_press", _with_alpha_hex(pri, "1A")),
        ("color_gray_one", _with_alpha_hex(card, "F2")),
        ("message_editor_background", _with_alpha_hex(pri, "0D")),
        ("ic_switchsimcard_forecard_rcs_bg_color", acc),
        ("ic_switchsimcard_forecard_sms_bg_color", out_bg),
        ("mms_color_primary_dark", card),
        ("messaeg_pop_text_color_send_sms_theme_adapter", out_txt),
        ("encrypt_pop_send_text_color", out_txt),
        ("messaeg_pop_text_color_send_rcs_theme_adapter", out_txt),
        ("message_pop_send_bg_color", out_bg),
        ("duoqu_rcs_url_bg_color", card),
        ("magic_fab_icon_start", fab_fg),
        ("magic_fab_icon_end", fab_fg),
        ("magic_fab_bg_normal", acc),
        ("magic_fab_bg_pressed", acc_p),
        ("magic_fab_shadow_start", sh),
        ("magic_fab_shadow_end", sh),
        ("hwfab_shadow_start", sh),
        ("hwfab_shadow_end", sh),
        ("magic_color_4_translucent", out_bg),
        ("magic_primary", pri),
        ("magic_color_primary", pri),
        ("magic_bottombar_text_off", pri),
        ("magic_functional_blue", acc),
        ("magic_card_bg_2", _with_alpha_hex(card, "F2")),
        ("magic_color_secondary", pri),
        ("magic_color_bg", _TRANSPARENT),
        ("magic_control_normal_3", _blend_hex(bg, pri, 0.30)),
        ("magic_accent", acc),
        ("hwswitch_off_track_bg", track_off),
        ("switch_track_off_bg_magic", track_off),
        ("switch_off_disable_magic", _with_alpha_hex(pri, "0E")),
        ("magic_color_quaternary", _with_alpha_hex(pri, "33")),
        ("magic_bottombar_icon_off", pri),
        ("magic_color_bg_cardview", _TRANSPARENT),
        ("magic_functional_red", _HN_RED),
        ("hwfab_icon_start", fab_fg),
        ("hwfab_icon_end", fab_fg),
        ("hwfab_bg", acc),
        ("magic_color_primary_translucent", card),
        ("magic_listcard_bg_translucent", card),
        ("magic_color_fg", pri),
        ("magic_gray_2", card),
        ("magic_toolbar_bg", _with_alpha_hex(card, "F2")),
    ]


def _hn_incallui_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 8 official Honor MagicOS 8.1 com.android.incallui/theme.xml color keys."""
    call = m["dialerCallBtn"]
    card = m["surfaceCardDark"] if night else m["surfaceCardLight"]
    return [
        ("decline_normal_color", _HN_RED),
        ("answer_nornal_color", call),
        ("btn_redial_color_press", _with_alpha_hex("#FFFFFFFF", "33")),
        ("magic_color_handup_translucent", _HN_RED),
        ("magic_color_connected_translucent", call),
        ("magic_color_8_600_dark", _with_alpha_hex(_HN_RED, "E6")),
        ("magic_color_4_500_dark", _with_alpha_hex(call, "E6")),
        ("magic_listcard_bg_translucent", card),
    ]


def _hn_incallui_hnext_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 3 official Honor MagicOS 8.1 com.android.incallui/framework-res-hnext/theme.xml keys."""
    inv = m["surfaceDark"] if night else m["surfaceCardLight"]
    card = m["surfaceCardDark"] if night else m["surfaceCardLight"]
    return [
        ("magic_color_fg_inverse", inv),
        ("magic_primary_inverse", inv),
        ("magic_listcard_bg_translucent", card),
    ]


def _hn_phone_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 18 official Honor MagicOS 8.1 com.android.phone/theme.xml keys."""
    acc = m["accentDark"] if night else m["accent"]
    bg = m["surfaceDark"] if night else m["surfaceLight"]
    card = m["surfaceCardDark"] if night else m["surfaceCardLight"]
    pri = m["textPrimaryDark"] if night else m["textPrimaryLight"]
    track_off = _blend_hex(bg, pri, 0.10)
    return [
        ("magic_color_primary", pri),
        ("magic_color_text_secondary", pri),
        ("magic_color_bg", _with_alpha_hex(pri, "4D")),
        ("magic_control_normal_3", _blend_hex(bg, pri, 0.30)),
        ("magic_accent", acc),
        ("hwswitch_off_track_bg", track_off),
        ("switch_track_off_bg_magic", track_off),
        ("switch_off_disable_magic", _with_alpha_hex(pri, "0E")),
        ("magic_color_quaternary", pri),
        ("magic_color_text_primary", pri),
        ("hwprogressbar_indeterminate_color", pri),
        ("magic_activated", acc),
        ("hwedittext_color_cursor", acc),
        ("magic_functional_blue", acc),
        ("magic_text_primary", pri),
        ("magic_text_hint", _with_alpha_hex(pri, "99")),
        ("magic_listcard_bg_translucent", card),
        ("magic_toolbar_bg", _with_alpha_hex(card, "F2")),
    ]


def _hn_telecom_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 3 official Honor MagicOS 8.1 com.android.server.telecom/theme.xml keys."""
    card = m["surfaceCardDark"] if night else m["surfaceCardLight"]
    pri = m["textPrimaryDark"] if night else m["textPrimaryLight"]
    return [
        ("magic_color_quaternary", pri),
        ("magic_listcard_bg_translucent", card),
        ("magic_toolbar_bg", _with_alpha_hex(card, "F2")),
    ]


def _hn_recorder_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 13 official Honor MagicOS 8.1 com.hihonor.phone.recorder/theme.xml keys."""
    acc = m["accentDark"] if night else m["accent"]
    bg = m["surfaceDark"] if night else m["surfaceLight"]
    card = m["surfaceCardDark"] if night else m["surfaceCardLight"]
    pri = m["textPrimaryDark"] if night else m["textPrimaryLight"]
    track_off = _blend_hex(bg, pri, 0.10)
    return [
        ("magic_color_text_primary", pri),
        ("magic_color_text_secondary", pri),
        ("magic_color_bg", _with_alpha_hex(pri, "4D")),
        ("magic_control_normal_3", _blend_hex(bg, pri, 0.30)),
        ("magic_accent", acc),
        ("hwswitch_off_track_bg", track_off),
        ("switch_track_off_bg_magic", track_off),
        ("switch_off_disable_magic", _with_alpha_hex(pri, "0E")),
        ("magic_color_quaternary", pri),
        ("magic_text_primary", pri),
        ("magic_color_divider_horizontal", _with_alpha_hex(pri, "33")),
        ("magic_listcard_bg_translucent", card),
        ("magic_toolbar_bg", _with_alpha_hex(card, "F2")),
    ]


def _hn_filemanager_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 6 official Honor MagicOS 8.1 com.hihonor.filemanager/theme.xml keys."""
    dk = m["surfaceDark"]
    dk_card = m["surfaceCardDark"]
    txt_d = m["textPrimaryDark"]
    return [
        ("widget_big_card_start", _blend_hex(dk_card, txt_d, 0.08)),
        ("widget_big_card_end", dk_card),
        ("widget_small_card_item", _with_alpha_hex(dk, "61")),
        ("widget_source_name", _with_alpha_hex(txt_d, "DB")),
        ("widget_lock_text_color", _with_alpha_hex(txt_d, "99")),
        ("widget_file_icon", m["accentSecondary"]),
    ]


def _hn_deskclock_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 2 official Honor MagicOS 8.1 com.hihonor.deskclock/theme.xml keys."""
    txt_d = m["textPrimaryDark"]
    return [
        ("card_city_color", txt_d),
        ("card_date_color", _with_alpha_hex(txt_d, "99")),
    ]


def _hn_calendar_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 33 official Honor MagicOS 8.1 com.hihonor.calendar/theme.xml custom-theme keys."""
    dk = m["surfaceDark"]
    dk_card = m["surfaceCardDark"]
    dk_hi = _blend_hex(dk_card, m["textPrimaryDark"], 0.06)
    txt_d = m["textPrimaryDark"]
    acc = m["accentDark"] if night else m["accent"]
    sec = m["accentSecondary"]
    light_acc = _blend_hex(txt_d, acc, 0.22)
    return [
        ("card_bg_start_custom_theme", dk_hi),
        ("card_bg_end_custom_theme", dk_card),
        ("magic_color_text_primary_custom_theme", _with_alpha_hex(txt_d, "DB")),
        ("magic_color_text_tertiary_custom_theme", _with_alpha_hex(txt_d, "61")),
        ("magic_color_text_secondary_custom_theme", _with_alpha_hex(txt_d, "99")),
        ("magic_accent_custom_theme", light_acc),
        ("magic_text_primary_inverse_custom_theme", dk),
        ("holiday_text_custom_theme", sec),
        ("magic_functional_blue_custom_theme", acc),
        ("magic_button_default_custom_theme", _with_alpha_hex(txt_d, "19")),
        ("card_calendar_icon_color_custom_theme", dk),
        ("card_calendar_bg_color_custom_theme", light_acc),
        ("magic_activated_custom_theme", light_acc),
        ("join_meeting_center_color_custom_theme", dk),
        ("magic_functional_red_custom_theme", acc),
        ("card_loading_date_background_custom_theme", _with_alpha_hex(txt_d, "0C")),
        ("magic_color_divider_horizontal_custom_theme", _with_alpha_hex(txt_d, "33")),
        ("widget_div_color_custom_theme", _with_alpha_hex(txt_d, "0C")),
        ("magic_color_bg_custom_theme", dk),
        ("widget_circleshadow_shadow_custom_theme", _TRANSPARENT),
        ("widget_col_line_custom_theme", sec),
        ("magic_placeholder_inverse_custom_theme", acc),
        ("desktop_card_bg_gradient_start_custom_theme", dk_card),
        ("desktop_card_bg_gradient_end_custom_theme", dk_hi),
        ("today_card_simple_icon_bg_start_color_custom_theme", sec),
        ("today_card_simple_icon_bg_end_color_custom_theme", _blend_hex(txt_d, acc, 0.08)),
        ("desktop_tomorrow_card_bg_gradient_start_custom_theme", dk_card),
        ("desktop_tomorrow_card_bg_gradient_end_custom_theme", dk_hi),
        ("tomorrow_card_simple_icon_bg_start_color_custom_theme", dk_card),
        ("tomorrow_card_simple_icon_bg_end_color_custom_theme", dk_hi),
        ("magic_color_fg_inverse_dark_custom_theme", dk),
        ("magic_accent_dark_custom_theme", m["accentDark"]),
        ("magic_clickeffic_default_color_custom_theme", acc),
    ]


def _hn_notepad_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 15 official Honor MagicOS 8.1 com.hihonor.notepad/theme.xml keys."""
    dk = m["surfaceDark"]
    dk_card = m["surfaceCardDark"]
    txt_d = m["textPrimaryDark"]
    acc = m["accentDark"] if night else m["accent"]
    head_end = _blend_hex(acc, m["accentSecondary"], 0.35)
    row_dot = _blend_hex(dk_card, txt_d, 0.32)
    return [
        ("magic_launchercard_public_bg_color_start", _blend_hex(dk_card, txt_d, 0.06)),
        ("magic_launchercard_public_bg_color_end", dk_card),
        ("widget_head_color_start", acc),
        ("widget_head_color_end", head_end),
        ("widget_head_title_color", _with_alpha_hex(m["qsIconActive"], "E5")),
        ("magic_launchercard_public_color_text_primary", _with_alpha_hex(txt_d, "DB")),
        ("magic_launchercard_public_color_text_secondary", _with_alpha_hex(txt_d, "99")),
        ("widget_head_circle", _with_alpha_hex(m["qsIconActive"], "61")),
        ("widget_note_add_magic_primary_inverse", _with_alpha_hex(m["textPrimaryLight"], "E5")),
        ("widget_line_color", _with_alpha_hex(txt_d, "1F")),
        ("widget_row_circle", row_dot),
        ("widget_row_circle_shadow", row_dot),
        ("widget_app_lock_magic_primary", _with_alpha_hex(txt_d, "33")),
        ("widget_edit_card_magic_color_bg", dk),
        ("widget_edit_card_item_press_bg", _with_alpha_hex(txt_d, "19")),
    ]


def _hn_notification_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """Official Honor MagicOS 8–11 com.android.systemui.notification/theme.xml keys (day/night translucency)."""
    acc = m["accentDark"] if night else m["accent"]
    card = m["surfaceCardDark"] if night else m["surfaceCardLight"]
    pri = m["textPrimaryDark"] if night else m["textPrimaryLight"]
    return [
        ("hnnotification_center_theme_color", acc),
        ("hnnotification_accent", acc),
        ("hnnotification_default_color", card),
        ("hnnotification_icon_color", pri),
        ("magic_listcard_bg_translucent", card),
        ("magic_color_text_primary", pri),
        ("magic_color_text_secondary", _with_alpha_hex(pri, "99")),
    ]


def _hn_photos_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """Official Honor MagicOS 8.1 com.hihonor.photos/theme.xml key."""
    return [
        ("widget_main_text", _with_alpha_hex(m["textPrimaryDark"], "99")),
    ]


def _hn_systemmanager_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 13 official Honor MagicOS 8.1 com.hihonor.systemmanager/theme.xml keys."""
    dk_card = m["surfaceCardDark"]
    dk_end = _blend_hex(dk_card, m["textPrimaryDark"], 0.14)
    txt_d = m["textPrimaryDark"]
    acc = m["accentDark"] if night else m["accent"]
    btn_txt = _blend_hex(m["surfaceDark"], acc, 0.25)
    return [
        ("card_space_bg_start", dk_card),
        ("card_space_bg_end", dk_end),
        ("card_space_bg_start_red", dk_card),
        ("card_space_bg_end_red", dk_end),
        ("card_empty_placeholder", _with_alpha_hex(acc, "8F")),
        ("card_data_color", txt_d),
        ("card_data_sec_color", _with_alpha_hex(txt_d, "99")),
        ("magic_launchercard_public_bg_color_start", dk_card),
        ("magic_launchercard_public_bg_color_end", _blend_hex(dk_card, txt_d, 0.20)),
        ("magic_launchercard_public_btn_bg", acc),
        ("magic_launchercard_public_btn_text_icon", btn_txt),
        ("magic_launchercard_public_color_text_primary", _with_alpha_hex(txt_d, "DB")),
        ("magic_launchercard_public_color_text_secondary", _with_alpha_hex(txt_d, "99")),
    ]


def _hn_phoneservice_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 15 official Honor MagicOS 8.1 com.hihonor.phoneservice/theme.xml keys."""
    dk = m["surfaceDark"]
    dk_card = m["surfaceCardDark"]
    dk_hi = _blend_hex(dk_card, m["textPrimaryDark"], 0.08)
    txt_d = m["textPrimaryDark"]
    acc = m["accentDark"] if night else m["accent"]
    region_bg = _blend_hex(dk_card, acc, 0.18)
    return [
        ("magic_myhonor_widget_bg_start_color", dk_hi),
        ("magic_myhonor_widget_bg_end_color", dk_card),
        ("magic_myhonor_widget_button_bg_color", acc),
        ("magic_myhonor_widget_button_text_color", dk),
        ("magic_myhonor_widget_title_text_color", _with_alpha_hex(txt_d, "DB")),
        ("magic_myhonor_widget_more_bg_color", _with_alpha_hex(txt_d, "99")),
        ("magic_myhonor_widget_more_text_color", _with_alpha_hex(txt_d, "99")),
        ("magic_myhonor_widget_text_color", _with_alpha_hex(txt_d, "DB")),
        ("magic_myhonor_widget_sub_text_color", _with_alpha_hex(txt_d, "99")),
        ("magic_myhonor_gift_middle_card_bg_left_color", dk_hi),
        ("magic_myhonor_gift_middle_card_bg_right_color", dk_card),
        ("magic_myhonor_widget_button_regions_bg_color", region_bg),
        ("magic_myhonor_widget_button_regions_text_color", acc),
        ("magic_myhonor_widget_white_card_bg_start_color", dk_hi),
        ("magic_myhonor_widget_white_card_bg_end_color", dk_card),
    ]


def _hn_health_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 16 official Honor MagicOS 8.1 com.hihonor.health/theme.xml keys."""
    dk_card = m["surfaceCardDark"]
    dk_hi = _blend_hex(dk_card, m["textPrimaryDark"], 0.08)
    txt_d = m["textPrimaryDark"]
    return [
        ("step_widget_magic_color_blur_card_extrathick_start", dk_card),
        ("step_widget_magic_color_blur_card_extrathick_end", dk_hi),
        ("step_widget_magic_color_text_secondary", txt_d),
        ("step_widget_magic_color_text_primary", _with_alpha_hex(txt_d, "CC")),
        ("step_widget_three_ring_step_bg", _with_alpha_hex(_HN_STEP_ORANGE, "4D")),
        ("step_widget_three_ring_step_ring_start", _with_alpha_hex(_HN_STEP_ORANGE, "D9")),
        ("step_widget_three_ring_step_ring_end", _with_alpha_hex(_HN_STEP_ORANGE_END, "D9")),
        ("step_widget_three_ring_step_icon", _HN_STEP_ORANGE),
        ("step_widget_three_ring_calorie_bg", _with_alpha_hex(_HN_CALORIE_AMBER, "4D")),
        ("step_widget_three_ring_calorie_ring_start", _with_alpha_hex(_HN_CALORIE_AMBER, "D9")),
        ("step_widget_three_ring_calorie_ring_end", _with_alpha_hex(_HN_CALORIE_AMBER_END, "D9")),
        ("step_widget_three_ring_calorie_icon", _HN_CALORIE_AMBER),
        ("step_widget_three_ring_strength_bg", _with_alpha_hex(_HN_STRENGTH_BLUE, "4D")),
        ("step_widget_three_ring_strength_ring_start", _with_alpha_hex(_HN_STRENGTH_BLUE, "D9")),
        ("step_widget_three_ring_strength_ring_end", _with_alpha_hex(_HN_STRENGTH_BLUE_END, "D9")),
        ("step_widget_three_ring_strength_icon", _with_alpha_hex(_HN_STRENGTH_BLUE_END, "D9")),
    ]


def _hn_magichome_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 16 official Honor MagicOS 8.1 com.hihonor.magichome/theme.xml keys."""
    dk_card = m["surfaceCardDark"]
    dk_end = _blend_hex(dk_card, m["textPrimaryDark"], 0.14)
    txt_d = m["textPrimaryDark"]
    acc = m["accentDark"] if night else m["accent"]
    btn_txt = _blend_hex(m["surfaceDark"], acc, 0.25)
    return [
        ("magic_launchercard_bg_aispace_start", dk_card),
        ("magic_launchercard_bg_aispace_end", dk_end),
        ("magic_launchercard_public_btn_bg", acc),
        ("magic_launchercard_public_btn_text_icon", btn_txt),
        ("magic_launchercard_public_color_text_primary", txt_d),
        ("magic_launchercard_public_color_text_secondary", _with_alpha_hex(txt_d, "99")),
        ("magic_launchercard_public_color_eartext_primary", _with_alpha_hex(txt_d, "DB")),
        ("magic_color_secondary", _with_alpha_hex(txt_d, "DB")),
        ("magic_launchercard_bg_earphone", _with_alpha_hex(txt_d, "DB")),
        ("magic_launchercard_public_blur_1", _with_alpha_hex(dk_end, "9E")),
        ("magic_launchercard_public_color_control_normal", _with_alpha_hex(txt_d, "33")),
        ("magic_launchercard_bg_family_start", dk_card),
        ("magic_launchercard_bg_family_end", dk_end),
        ("magic_launchercard_bg_family_btn_corner_bg", acc),
        ("magic_launchercard_public_color_primary", _with_alpha_hex(txt_d, "DB")),
        ("magic_launchercard_public_color_secondary", _with_alpha_hex(txt_d, "99")),
    ]


def _hn_parentcontrol_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 6 official Honor MagicOS 8.1 com.hihonor.parentcontrol/theme.xml keys."""
    dk_card = m["surfaceCardDark"]
    dk_hi = _blend_hex(dk_card, m["textPrimaryDark"], 0.08)
    txt_d = m["textPrimaryDark"]
    return [
        ("magic_launchercard_public_bg_color_start", dk_hi),
        ("magic_launchercard_public_bg_color_end", dk_card),
        ("magic_launchercard_public_color_text_primary", _with_alpha_hex(txt_d, "DB")),
        ("card_app_usage_others", _with_alpha_hex(txt_d, "33")),
        ("magic_launchercard_public_color_text_secondary", _with_alpha_hex(txt_d, "99")),
        ("card_no_used", _with_alpha_hex(txt_d, "1A")),
    ]


def _hn_assistant_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """All 55 official Honor MagicOS 8.1 com.hihonor.assistant/theme.xml keys."""
    dk = m["surfaceDark"]
    dk_card = m["surfaceCardDark"]
    dk_hi = _blend_hex(dk_card, m["textPrimaryDark"], 0.08)
    dk_end = _blend_hex(dk_card, m["textPrimaryDark"], 0.14)
    txt_d = m["textPrimaryDark"]
    acc = m["accentDark"] if night else m["accent"]
    sec = m["accentSecondary"]
    light_acc = _blend_hex(txt_d, acc, 0.22)
    btn_txt = _blend_hex(dk, acc, 0.25)
    return [
        ("magic_launchercard_public_color_text_primary", _with_alpha_hex(txt_d, "DB")),
        ("magic_launchercard_public_color_text_secondary", _with_alpha_hex(txt_d, "99")),
        ("magic_launchercard_public_bg_color2_start", dk_card),
        ("magic_launchercard_public_bg_color2_end", dk_hi),
        ("magic_launchercard_public_btn_bg_1", light_acc),
        ("magic_launchercard_public_btn_text_icon_2", dk),
        ("train_lauchered_background_color_start", dk_card),
        ("train_lauchered_background_color_end", dk_hi),
        ("magic_launchercard_public_btn_text_icon_3", dk),
        ("magic_launchercard_public_bg_color_start", dk_card),
        ("magic_launchercard_public_bg_color_end", dk_hi),
        ("magic_launchercard_public_color_4", light_acc),
        ("magic_launchercard_public_btn_text_icon", dk),
        ("magic_launchercard_bg_repayment_start", dk_card),
        ("magic_launchercard_bg_repayment_end", dk_end),
        ("magic_repayment_right_btn_bg", acc),
        ("magic_repayment_left_btn_bg", _with_alpha_hex(txt_d, "0C")),
        ("repayment_to_repay_text_color", btn_txt),
        ("repayment_repaid_text_color", _with_alpha_hex(txt_d, "33")),
        ("magic_repayment_card_line_bg", _with_alpha_hex(txt_d, "33")),
        ("express_magic_launchercard_public_bg_color6_start", dk_card),
        ("express_magic_launchercard_public_bg_color6_end", dk_hi),
        ("express_magic_color_fg_inverse", sec),
        ("magic_launchercard_public_btn_text_icon_6", btn_txt),
        ("express_color_new_ux", dk),
        ("magic_color_fg_inverse", light_acc),
        ("magic_launchercard_public_color_1", sec),
        ("magic_launchercard_public_btn_bg_2", _with_alpha_hex(txt_d, "19")),
        ("magic_launchercard_public_bg_color5_start", dk_card),
        ("magic_launchercard_public_bg_color5_end", dk_hi),
        ("magic_launchercard_public_btn_text_icon_5", dk),
        ("magic_launchercard_bg_movie_start", dk_card),
        ("magic_launchercard_bg_movie_end", dk_hi),
        ("custom_movie_guide_bind_start_color", dk_card),
        ("custom_movie_guide_bind_mid_color", dk_card),
        ("custom_movie_guide_bind_end_color", dk_hi),
        ("magic_color_8_600", acc),
        ("magic_color_8_600_light", sec),
        ("custom_movie_card_fail_bg", _with_alpha_hex(dk_card, "9E")),
        ("magic_launchercard_bg_battery_start", dk_card),
        ("magic_launchercard_bg_battery_end", dk_hi),
        ("magic_functional_red", _HN_RED),
        ("magic_color_10", _HN_CALORIE_AMBER_END),
        ("magic_color_connected", _HN_GREEN),
        ("charge_progress_outer_ring", _with_alpha_hex(txt_d, "19")),
        ("magic_launchercard_public_btn_icon_bg", _with_alpha_hex(dk, "33")),
        ("magic_icon_color_inverse", _with_alpha_hex(txt_d, "E5")),
        ("magic_launchercard_public_bg_color2_1_start", dk_card),
        ("magic_launchercard_public_bg_color2_1_end", dk_hi),
        ("magic_launchercard_public_btn_bg", acc),
        ("navigation_accent", light_acc),
        ("navigation_fg_inverse", dk),
        ("navigation_primary_inverse", dk),
        ("navigation_color_text_primary", txt_d),
        ("navigation_color_text_secondary", _with_alpha_hex(txt_d, "99")),
    ]


def _hn_app_colors(m: dict, night: bool = False) -> list[tuple[str, str]]:
    """Shared Honor MagicOS day/night colors for calculator/weather/browser/music modules."""
    acc = m["accentDark"] if night else m["accent"]
    bg = m["surfaceDark"] if night else m["surfaceLight"]
    card = m["surfaceCardDark"] if night else m["surfaceCardLight"]
    pri = m["textPrimaryDark"] if night else m["textPrimaryLight"]
    return [
        ("magic_color_bg", bg),
        ("magic_card_bg", card),
        ("magic_listcard_bg_translucent", card),
        ("magic_toolbar_bg", _with_alpha_hex(card, "F2")),
        ("magic_accent", acc),
        ("magic_color_text_primary", pri),
        ("magic_color_text_secondary", _with_alpha_hex(pri, "99")),
        ("magic_color_divider_horizontal", _with_alpha_hex(pri, "26")),
    ]


def _hn_pair_xml(files: dict[str, bytes], day_colors: list[tuple[str, str]],
                 night_colors: list[tuple[str, str]] | None = None, prefix: str = "") -> None:
    day_xml = _color_xml("resources", day_colors)
    night_xml = day_xml if night_colors is None else _color_xml("resources", night_colors)
    files[f"{prefix}theme.xml"] = day_xml
    files[f"{prefix}night/theme.xml"] = night_xml


def write_honor_full(apk: ZipFile, outer, m: dict, samples: list[bytes],
                     work_dir: Path, zip_cls, dyn_meta: dict | None = None) -> int:
    """Write official Honor MagicOS 8–11 (.hnt) theme structure (26 modules, full night/theme.xml, MagicOS 10/11 translucency)."""
    var = m["styleVariant"]
    acc = m["accent"]
    bg_l = m["surfaceLight"]
    bg_d = m["surfaceDark"]
    card_l = m["surfaceCardLight"]
    card_d = m["surfaceCardDark"]
    pri_l = m["textPrimaryLight"]
    pri_d = m["textPrimaryDark"]
    border_l = _blend_hex(bg_l, pri_l, 0.14)
    border_d = _blend_hex(bg_d, pri_d, 0.18)

    hnext_l = _color_xml("resources", _hn_framework_colors(m, False))
    hnext_d = _color_xml("resources", _hn_framework_colors(m, True))
    hnext_sub_l = _color_xml("resources", _hn_framework_colors(m, False, _HN_SUBTAB_EXTRAS))
    hnext_sub_d = _color_xml("resources", _hn_framework_colors(m, True, _HN_SUBTAB_EXTRAS))

    # Wallpapers + 11 preview JPGs (omit bulky tablet/foldable 3200x2560 duplicates to keep <= 96 MiB)
    home_preview = render_full_preview(apk, samples, m, "home", 1080, 2160)
    lock_preview = render_full_preview(apk, samples, m, "lock", 1080, 2160)
    land_preview = render_full_preview(apk, samples, m, "land", 2560, 1600)
    lock_wall = render_theme_image(apk, WALL_LOCK, 1080, 2160)
    outer.put_bytes("wallpaper/home_wallpaper_0.jpg", render_theme_image(apk, WALL_HOME_LIGHT, 2160, 2160))
    outer.put_bytes("wallpaper/unlock_wallpaper_0.jpg", lock_wall)
    if _has_asset(apk, WALL_HOME_DARK):
        outer.put_bytes("wallpaper/home_dark_wallpaper_0.jpg", render_theme_image(apk, WALL_HOME_DARK, 2160, 2160))
    _write_dynamic_unlock(apk, outer, m, lock_wall, _hn_unlock_xml())

    outer.put_bytes("preview/cover.jpg", render_full_preview(apk, samples, m, "home", 1080, 1920))
    outer.put_bytes("preview/icon_small.jpg", render_full_preview(apk, samples, m, "icons", 510, 345))
    outer.put_bytes("preview/icon_small_1.jpg", render_full_preview(apk, samples, m, "icons", 640, 640))
    outer.put_bytes("preview/preview_icons_0.jpg", home_preview)
    outer.put_bytes("preview/preview_icons_1.jpg", render_full_preview(apk, samples, m, "icons2", 1080, 2160))
    outer.put_bytes("preview/preview_unlock_0.jpg", lock_preview)
    outer.put_bytes("preview/preview_widget_0.jpg", home_preview)
    outer.put_bytes("preview/preview_widget_1.jpg", render_full_preview(apk, samples, m, "icons2", 1080, 2160))
    outer.put_bytes("preview/preview_land_icons_0.jpg", land_preview)
    outer.put_bytes("preview/preview_land_unlock_0.jpg", render_theme_image(apk, WALL_LAND, 2560, 1600))
    outer.put_bytes("preview/preview_land_widget_0.jpg", land_preview)

    modules = 0
    has_thumb = _has_asset(apk, "theme/seek_thumb.png")
    thumb_120 = render_theme_image(apk, "theme/seek_thumb.png", 120, 120, png=True) if has_thumb else None
    thumb_96 = render_theme_image(apk, "theme/seek_thumb.png", 96, 96, png=True) if has_thumb else None

    # 1. framework-res-hnext (66 magic_* keys day/night + 13 compiled npTc .9.png day/night + scrubbers)
    fw_files: dict[str, bytes] = {
        "theme.xml": hnext_l,
        "night/theme.xml": hnext_d,
        "res/drawable-xxhdpi/background_magic.9.png": _render_solid_nine_patch_pair(16, 16, bg_l)[1],
        "res/drawable-night-xxhdpi/background_magic.9.png": _render_solid_nine_patch_pair(16, 16, bg_d)[1],
        "res/drawable-xxhdpi/bg_edittext_item.9.png": _render_card_nine_patch_pair(154, 129, card_l, border_l, 18, var, 2, 16, 12)[1],
        "res/drawable-night-xxhdpi/bg_edittext_item.9.png": _render_card_nine_patch_pair(154, 129, card_d, border_d, 18, var, 2, 16, 12)[1],
        "res/drawable-xxhdpi/spinner_menu.9.png": _render_card_nine_patch_pair(260, 118, card_l, border_l, 22, var, 2, 18, 12)[1],
        "res/drawable-night-xxhdpi/spinner_menu.9.png": _render_card_nine_patch_pair(260, 118, card_d, border_d, 22, var, 2, 18, 12)[1],
        "res/drawable-xxhdpi/search_bg_normal.9.png": _render_soft_pill_pair(144, 108, card_l, border_l, 54)[1],
        "res/drawable-night-xxhdpi/search_bg_normal.9.png": _render_soft_pill_pair(144, 108, card_d, border_d, 54)[1],
        "res/drawable-xxhdpi/search_bg_actived.9.png": _render_soft_pill_pair(144, 108, card_l, acc, 54)[1],
        "res/drawable-night-xxhdpi/search_bg_actived.9.png": _render_soft_pill_pair(144, 108, card_d, acc, 54)[1],
        "res/drawable-xxhdpi/textfield_default_bubble_magic.9.png": _render_card_nine_patch_pair(144, 108, card_l, border_l, 20, var, 2, 16, 12)[1],
        "res/drawable-night-xxhdpi/textfield_default_bubble_magic.9.png": _render_card_nine_patch_pair(144, 108, card_d, border_d, 20, var, 2, 16, 12)[1],
        "res/drawable-xxhdpi/bg_scrollbar.9.png": _render_soft_pill_pair(48, 36, _with_alpha_hex(pri_l, "33"), _TRANSPARENT, 12)[1],
        "res/drawable-night-xxhdpi/bg_scrollbar.9.png": _render_soft_pill_pair(48, 36, _with_alpha_hex(pri_d, "33"), _TRANSPARENT, 12)[1],
        "res/drawable-xxhdpi/bg_scrollbar_horizontal.9.png": _render_soft_pill_pair(84, 48, _with_alpha_hex(pri_l, "33"), _TRANSPARENT, 12)[1],
        "res/drawable-night-xxhdpi/bg_scrollbar_horizontal.9.png": _render_soft_pill_pair(84, 48, _with_alpha_hex(pri_d, "33"), _TRANSPARENT, 12)[1],
        "res/drawable-xxhdpi/progress_bg_magic.9.png": _render_soft_pill_pair(24, 72, _with_alpha_hex(pri_l, "19"), _TRANSPARENT, 12)[1],
        "res/drawable-night-xxhdpi/progress_bg_magic.9.png": _render_soft_pill_pair(24, 72, _with_alpha_hex(pri_d, "26"), _TRANSPARENT, 12)[1],
        "res/drawable-xxhdpi/progress_primary_magic.9.png": _render_soft_pill_pair(24, 72, acc, _TRANSPARENT, 12)[1],
        "res/drawable-night-xxhdpi/progress_primary_magic.9.png": _render_soft_pill_pair(24, 72, acc, _TRANSPARENT, 12)[1],
        "res/drawable-xxhdpi/button_big_bg_stroked.9.png": _render_card_nine_patch_pair(144, 108, card_l, border_l, 54, var, 2, 20, 12)[1],
        "res/drawable-night-xxhdpi/button_big_bg_stroked.9.png": _render_card_nine_patch_pair(144, 108, card_d, border_d, 54, var, 2, 20, 12)[1],
        "res/drawable-xxhdpi/button_big_bg_stroked_pressed.9.png": _render_card_nine_patch_pair(144, 108, _blend_hex(card_l, pri_l, 0.08), border_l, 54, var, 2, 20, 12)[1],
        "res/drawable-night-xxhdpi/button_big_bg_stroked_pressed.9.png": _render_card_nine_patch_pair(144, 108, _blend_hex(card_d, pri_d, 0.12), border_d, 54, var, 2, 20, 12)[1],
        "res/drawable-xxhdpi/button_big_bg_stroked_disable.9.png": _render_card_nine_patch_pair(144, 108, _with_alpha_hex(card_l, "99"), _with_alpha_hex(border_l, "66"), 54, var, 2, 20, 12)[1],
        "res/drawable-night-xxhdpi/button_big_bg_stroked_disable.9.png": _render_card_nine_patch_pair(144, 108, _with_alpha_hex(card_d, "99"), _with_alpha_hex(border_d, "66"), 54, var, 2, 20, 12)[1],
    }
    _put_card_9_pair(fw_files, "dialog_full_magic.9.png", 180, 140, card_l, border_l, card_d, border_d, 28, var, 18, 16)
    if thumb_120 is not None:
        for nm in ("scrubber_control_normal_magic.png", "scrubber_control_pressed_magic.png", "scrubber_control_disabled_magic.png"):
            fw_files[f"res/drawable-xxhdpi/{nm}"] = thumb_120
            fw_files[f"res/drawable-night-xxhdpi/{nm}"] = thumb_120
    for src_rel, nm, w, h in (
        ("theme/switch_track_on.png", "switch_track_on_magic.png", 150, 90),
        ("theme/switch_track_off.png", "switch_track_off_magic.png", 150, 90),
        ("theme/switch_thumb_normal.png", "switch_thumb_normal_magic.png", 60, 60),
        ("theme/switch_thumb_disabled.png", "switch_thumb_disabled_magic.png", 60, 60),
        ("theme/check_on.png", "btn_check_on_magic.png", 72, 72),
        ("theme/check_off.png", "btn_check_off_magic.png", 72, 72),
        ("theme/radio_on.png", "btn_radio_on_magic.png", 72, 72),
        ("theme/radio_off.png", "btn_radio_off_magic.png", 72, 72),
    ):
        _put_day_night_img(fw_files, apk, src_rel, nm, w, h)
    _put_nested_zip(outer, "framework-res-hnext", work_dir, zip_cls, fw_files)
    modules += 1

    # 2. com.android.systemui (40 keys day/night + embedded hnext + volume/media/PIN day/night)
    hn_sysui_files: dict[str, bytes] = {
        "theme.xml": _color_xml("resources", _hn_sysui_colors(m, False)),
        "night/theme.xml": _color_xml("resources", _hn_sysui_colors(m, True)),
        "framework-res-hnext/theme.xml": _color_xml("resources", _hn_framework_colors(m, False, _HN_SYSUI_HNEXT_EXTRAS)),
        "framework-res-hnext/night/theme.xml": _color_xml("resources", _hn_framework_colors(m, True, _HN_SYSUI_HNEXT_EXTRAS)),
        "res/drawable-xxhdpi/volume_popup.9.png": _render_card_nine_patch_pair(234, 134, card_l, border_l, 28, var, 2, 18, 16)[1],
        "res/drawable-night-xxhdpi/volume_popup.9.png": _render_card_nine_patch_pair(234, 134, card_d, border_d, 28, var, 2, 18, 16)[1],
    }
    _put_card_9_pair(hn_sysui_files, "volume_panel_card.9.png", 180, 240, card_l, border_l, card_d, border_d, 32, var, 18, 18)
    _put_card_9_pair(hn_sysui_files, "media_card_bg.9.png", 200, 120, card_l, border_l, card_d, border_d, 28, var, 18, 14)
    _put_card_9_pair(hn_sysui_files, "control_center_card_bg.9.png", 200, 140, card_l, border_l, card_d, border_d, 30, var, 18, 16)
    if thumb_96 is not None:
        hn_sysui_files["res/drawable-xxhdpi/ic_seekbar_thumb.png"] = thumb_96
        hn_sysui_files["res/drawable-night-xxhdpi/ic_seekbar_thumb.png"] = thumb_96
    for vol_kind, dst_name in _VOL_ICON_MAP:
        _put_img_if_present(hn_sysui_files, apk, f"theme/vol/vol_{vol_kind}_light.png", f"res/drawable-xxhdpi/{dst_name}", 84, 84)
        _put_img_if_present(hn_sysui_files, apk, f"theme/vol/vol_{vol_kind}_dark.png", f"res/drawable-night-xxhdpi/{dst_name}", 84, 84)
    _put_img_if_present(hn_sysui_files, apk, "theme/volume_panel_bg.png", "res/drawable-xxhdpi/volume_panel_bg.png", 200, 420)
    _put_img_if_present(hn_sysui_files, apk, "theme/media_player_bg.png", "res/drawable-xxhdpi/media_player_bg.png", 540, 240)
    _put_day_night_img(hn_sysui_files, apk, "theme/lock_pin_key_bg.png", "keyguard_pin_key_bg.png", 144, 144)
    _put_day_night_img(hn_sysui_files, apk, "theme/lock_pin_dot_empty.png", "keyguard_pin_dot_empty.png", 44, 44)
    _put_day_night_img(hn_sysui_files, apk, "theme/lock_pin_dot_filled.png", "keyguard_pin_dot_filled.png", 44, 44)
    _put_day_night_img(hn_sysui_files, apk, "theme/fp_icon.png", "fp_icon.png", 144, 144)
    _put_day_night_img(hn_sysui_files, apk, "theme/fp_ring.png", "fp_ring.png", 216, 216)
    _put_day_night_img(hn_sysui_files, apk, "theme/aod_emblem.png", "aod_emblem.png", 240, 240)
    _put_nested_zip(outer, "com.android.systemui", work_dir, zip_cls, hn_sysui_files)
    modules += 1

    # 3. com.hihonor.android.launcher (27 keys day/night + embedded hnext + folder/dock/indicator + popup .9.png)
    hn_launcher_files: dict[str, bytes] = {
        "theme.xml": _color_xml("resources", _hn_launcher_colors(m, dyn_meta, False)),
        "night/theme.xml": _color_xml("resources", _hn_launcher_colors(m, dyn_meta, True)),
        "framework-res-hnext/theme.xml": _color_xml("resources", _hn_framework_colors(m, False, _HN_LAUNCHER_HNEXT_EXTRAS)),
        "framework-res-hnext/night/theme.xml": _color_xml("resources", _hn_framework_colors(m, True, _HN_LAUNCHER_HNEXT_EXTRAS)),
    }
    _put_card_9_pair(hn_launcher_files, "popup_menu_bg.9.png", 160, 120, card_l, border_l, card_d, border_d, 24, var, 16, 14)
    _put_img_if_present(hn_launcher_files, apk, "theme/folder_bg.png", "res/drawable-xxhdpi/folder_bg.png", 256, 256)
    _put_img_if_present(hn_launcher_files, apk, "theme/folder_bg_dark.png", "res/drawable-night-xxhdpi/folder_bg.png", 256, 256)
    _put_img_if_present(hn_launcher_files, apk, "theme/folder_icon_cover.png", "res/drawable-xxhdpi/folder_icon_cover.png", 204, 204)
    _put_img_if_present(hn_launcher_files, apk, "theme/dock_bar_bg.png", "res/drawable-xxhdpi/dock_bar_bg.png", 540, 120)
    _put_img_if_present(hn_launcher_files, apk, "theme/indicator_active.png", "res/drawable-xxhdpi/page_indicator_active.png", 48, 48)
    _put_img_if_present(hn_launcher_files, apk, "theme/indicator_inactive.png", "res/drawable-xxhdpi/page_indicator_inactive.png", 48, 48)
    _put_nested_zip(outer, "com.hihonor.android.launcher", work_dir, zip_cls, hn_launcher_files)
    modules += 1

    # 4. com.hihonor.contacts (88 keys day/night + embedded hnext + 7 compiled npTc .9.png day/night + dialer sprites)
    hn_contacts_files: dict[str, bytes] = {
        "theme.xml": _color_xml("resources", _hn_contacts_colors(m, False)),
        "night/theme.xml": _color_xml("resources", _hn_contacts_colors(m, True)),
        "framework-res-hnext/theme.xml": hnext_sub_l,
        "framework-res-hnext/night/theme.xml": hnext_sub_d,
        "res/drawable-xxhdpi/dialpad_background_drawable.9.png": _render_solid_nine_patch_pair(12, 12, m["dialerBgLight"])[1],
        "res/drawable-night-xxhdpi/dialpad_background_drawable.9.png": _render_solid_nine_patch_pair(12, 12, m["dialerBgDark"])[1],
        "res/drawable-xxhdpi/contact_detail_list_background.9.png": _render_solid_nine_patch_pair(22, 22, card_l)[1],
        "res/drawable-night-xxhdpi/contact_detail_list_background.9.png": _render_solid_nine_patch_pair(22, 22, card_d)[1],
        "res/drawable-xxhdpi/header_background4.9.png": _render_solid_nine_patch_pair(12, 12, bg_l)[1],
        "res/drawable-night-xxhdpi/header_background4.9.png": _render_solid_nine_patch_pair(12, 12, bg_d)[1],
        "res/drawable-xxhdpi/company_pop_background.9.png": _render_card_nine_patch_pair(48, 48, card_l, border_l, 12, var, 2, 8, 8)[1],
        "res/drawable-night-xxhdpi/company_pop_background.9.png": _render_card_nine_patch_pair(48, 48, card_d, border_d, 12, var, 2, 8, 8)[1],
        "res/drawable-xxhdpi/fastscroll_familyname_normal.9.png": _render_card_nine_patch_pair(180, 210, card_l, border_l, 32, var, 2, 18, 18)[1],
        "res/drawable-night-xxhdpi/fastscroll_familyname_normal.9.png": _render_card_nine_patch_pair(180, 210, card_d, border_d, 32, var, 2, 18, 18)[1],
        "res/drawable-xxhdpi/hwspinner_menu_bg.9.png": _render_card_nine_patch_pair(260, 118, card_l, border_l, 22, var, 2, 18, 12)[1],
        "res/drawable-night-xxhdpi/hwspinner_menu_bg.9.png": _render_card_nine_patch_pair(260, 118, card_d, border_d, 22, var, 2, 18, 12)[1],
        "res/drawable-xxhdpi/profile_simple_card_background.9.png": _render_card_nine_patch_pair(256, 256, card_l, border_l, 28, var, 2, 20, 20)[1],
        "res/drawable-night-xxhdpi/profile_simple_card_background.9.png": _render_card_nine_patch_pair(256, 256, card_d, border_d, 28, var, 2, 20, 20)[1],
    }
    _put_img_if_present(hn_contacts_files, apk, "theme/dial_btn.png", "res/drawable-xxhdpi/dial_btn_normal.png", 168, 168)
    _put_img_if_present(hn_contacts_files, apk, "theme/dial_btn_dark.png", "res/drawable-night-xxhdpi/dial_btn_normal.png", 168, 168)
    _put_img_if_present(hn_contacts_files, apk, "theme/dial_key_sel.png", "res/drawable-xxhdpi/dial_key_pressed.png", 240, 102)
    _put_img_if_present(hn_contacts_files, apk, "theme/dial_call_fab.png", "res/drawable-xxhdpi/dial_call_fab.png", 192, 192)
    _put_img_if_present(hn_contacts_files, apk, "theme/dial_del.png", "res/drawable-xxhdpi/dial_btn_del.png", 96, 96)
    for tab in _DIAL_TABS:
        _put_img_if_present(hn_contacts_files, apk, f"theme/dial_tab_{tab}.png", f"res/drawable-xxhdpi/dial_tab_{tab}.png", 72, 72)
    _put_hw_dial_num_assets(hn_contacts_files, apk, "theme/dial_num_", "res/drawable-xxhdpi", False)
    _put_hw_dial_num_assets(hn_contacts_files, apk, "theme/dial_num_dark_", "res/drawable-night-xxhdpi", False)
    _put_nested_zip(outer, "com.hihonor.contacts", work_dir, zip_cls, hn_contacts_files)
    modules += 1

    # 5. com.hihonor.mms (44 keys day/night + embedded hnext + 15 official compiled npTc .9.png day/night + empty/verify)
    out_border = _blend_hex(m["mmsBubbleOut"], "#FF000000", 0.12)
    out_press = _blend_hex(m["mmsBubbleOut"], "#FF000000", 0.16)
    bub_in_l = _render_card_nine_patch_pair(172, 102, m["mmsBubbleInLight"], border_l, 24, var, 2, 20, 14)[1]
    bub_in_d = _render_card_nine_patch_pair(172, 102, m["mmsBubbleInDark"], border_d, 24, var, 2, 20, 14)[1]
    bub_in_press_l = _render_card_nine_patch_pair(172, 102, _blend_hex(m["mmsBubbleInLight"], pri_l, 0.10), border_l, 24, var, 2, 20, 14)[1]
    bub_in_press_d = _render_card_nine_patch_pair(172, 102, _blend_hex(m["mmsBubbleInDark"], pri_d, 0.12), border_d, 24, var, 2, 20, 14)[1]
    bub_out = _render_card_nine_patch_pair(172, 102, m["mmsBubbleOut"], out_border, 24, var, 2, 20, 14)[1]
    bub_out_press = _render_card_nine_patch_pair(172, 102, out_press, out_border, 24, var, 2, 20, 14)[1]
    attach_l = _render_card_nine_patch_pair(172, 102, card_l, border_l, 22, var, 2, 18, 14)[1]
    attach_d = _render_card_nine_patch_pair(172, 102, card_d, border_d, 22, var, 2, 18, 14)[1]
    menu_l = _render_card_nine_patch_pair(140, 132, card_l, border_l, 22, var, 2, 16, 14)[1]
    menu_d = _render_card_nine_patch_pair(140, 132, card_d, border_d, 22, var, 2, 16, 14)[1]
    hn_mms_files: dict[str, bytes] = {
        "theme.xml": _color_xml("resources", _hn_mms_colors(m, False)),
        "night/theme.xml": _color_xml("resources", _hn_mms_colors(m, True)),
        "framework-res-hnext/theme.xml": _color_xml("resources", _hn_framework_colors(m, False, _HN_MMS_HNEXT_EXTRAS)),
        "framework-res-hnext/night/theme.xml": _color_xml("resources", _hn_framework_colors(m, True, _HN_MMS_HNEXT_EXTRAS)),
        "res/drawable-xxhdpi/message_pop_incoming_bg.9.png": bub_in_l,
        "res/drawable-night-xxhdpi/message_pop_incoming_bg.9.png": bub_in_d,
        "res/drawable-xxhdpi/message_slide_pop_incoming_bg.9.png": bub_in_l,
        "res/drawable-night-xxhdpi/message_slide_pop_incoming_bg.9.png": bub_in_d,
        "res/drawable-xxhdpi/message_pop_favorite_bg.9.png": bub_in_l,
        "res/drawable-night-xxhdpi/message_pop_favorite_bg.9.png": bub_in_d,
        "res/drawable-xxhdpi/message_pop_rcs_favorite_bg.9.png": bub_in_l,
        "res/drawable-night-xxhdpi/message_pop_rcs_favorite_bg.9.png": bub_in_d,
        "res/drawable-xxhdpi/message_pop_rcs_receive_bg_long_press.9.png": bub_in_press_l,
        "res/drawable-night-xxhdpi/message_pop_rcs_receive_bg_long_press.9.png": bub_in_press_d,
        "res/drawable-xxhdpi/message_pop_send_bg.9.png": bub_out,
        "res/drawable-night-xxhdpi/message_pop_send_bg.9.png": bub_out,
        "res/drawable-xxhdpi/message_pop_rcs_send_bg.9.png": bub_out,
        "res/drawable-night-xxhdpi/message_pop_rcs_send_bg.9.png": bub_out,
        "res/drawable-xxhdpi/message_slide_pop_send_bg.9.png": bub_out,
        "res/drawable-night-xxhdpi/message_slide_pop_send_bg.9.png": bub_out,
        "res/drawable-xxhdpi/message_location_pop_send_bg.9.png": bub_out,
        "res/drawable-night-xxhdpi/message_location_pop_send_bg.9.png": bub_out,
        "res/drawable-xxhdpi/encrypted_message_pop_send_bg.9.png": bub_out,
        "res/drawable-night-xxhdpi/encrypted_message_pop_send_bg.9.png": bub_out,
        "res/drawable-xxhdpi/message_pop_rcs_send_bg_long_press.9.png": bub_out_press,
        "res/drawable-night-xxhdpi/message_pop_rcs_send_bg_long_press.9.png": bub_out_press,
        "res/drawable-xxhdpi/message_pop_rcs_image_bg_long_press.9.png": bub_out_press,
        "res/drawable-night-xxhdpi/message_pop_rcs_image_bg_long_press.9.png": bub_out_press,
        "res/drawable-xxhdpi/message_attachment_preview_bg.9.png": attach_l,
        "res/drawable-night-xxhdpi/message_attachment_preview_bg.9.png": attach_d,
        "res/drawable-xxhdpi/duoqu_menu_bg.9.png": menu_l,
        "res/drawable-night-xxhdpi/duoqu_menu_bg.9.png": menu_d,
        "res/drawable-xxhdpi/v_bg_3.9.png": attach_l,
        "res/drawable-night-xxhdpi/v_bg_3.9.png": attach_d,
        "res/drawable-xxhdpi/v_bg_4.9.png": attach_l,
        "res/drawable-night-xxhdpi/v_bg_4.9.png": attach_d,
    }
    _put_img_if_present(hn_mms_files, apk, "theme/mms_empty.png", "res/drawable-xxhdpi/mms_empty_illustration.png", 285, 198)
    _put_img_if_present(hn_mms_files, apk, "theme/sms_verify_icon.png", "res/drawable-xxhdpi/sms_verify_icon.png", 96, 96)
    _put_nested_zip(outer, "com.hihonor.mms", work_dir, zip_cls, hn_mms_files)
    modules += 1

    # 6. com.android.incallui (8 keys day/night + 3-key embedded hnext + call card .9.png + avatar/answer/decline)
    hn_incall_files: dict[str, bytes] = {
        "theme.xml": _color_xml("resources", _hn_incallui_colors(m, False)),
        "night/theme.xml": _color_xml("resources", _hn_incallui_colors(m, True)),
        "framework-res-hnext/theme.xml": _color_xml("resources", _hn_incallui_hnext_colors(m, False)),
        "framework-res-hnext/night/theme.xml": _color_xml("resources", _hn_incallui_hnext_colors(m, True)),
    }
    _put_card_9_pair(hn_incall_files, "incall_card_bg.9.png", 200, 160, card_l, border_l, card_d, border_d, 32, var, 20, 18)
    _put_img_if_present(hn_incall_files, apk, "theme/incall_avatar_bg.png", "res/drawable-xxhdpi/incall_avatar_bg.png", 240, 240)
    _put_img_if_present(hn_incall_files, apk, "theme/incall_answer.png", "res/drawable-xxhdpi/incall_answer_btn.png", 144, 144)
    _put_img_if_present(hn_incall_files, apk, "theme/incall_decline.png", "res/drawable-xxhdpi/incall_decline_btn.png", 144, 144)
    _put_nested_zip(outer, "com.android.incallui", work_dir, zip_cls, hn_incall_files)
    modules += 1

    # 7. com.android.phone (18 keys day/night + embedded hnext + card .9.png)
    hn_phone_files: dict[str, bytes] = {
        "theme.xml": _color_xml("resources", _hn_phone_colors(m, False)),
        "night/theme.xml": _color_xml("resources", _hn_phone_colors(m, True)),
        "framework-res-hnext/theme.xml": hnext_sub_l,
        "framework-res-hnext/night/theme.xml": hnext_sub_d,
    }
    _put_card_9_pair(hn_phone_files, "phone_card_bg.9.png", 160, 120, card_l, border_l, card_d, border_d, 24, var, 16, 14)
    _put_nested_zip(outer, "com.android.phone", work_dir, zip_cls, hn_phone_files)
    modules += 1

    # 8. com.android.server.telecom (3 keys day/night + embedded hnext + card .9.png)
    hn_telecom_files: dict[str, bytes] = {
        "theme.xml": _color_xml("resources", _hn_telecom_colors(m, False)),
        "night/theme.xml": _color_xml("resources", _hn_telecom_colors(m, True)),
        "framework-res-hnext/theme.xml": hnext_sub_l,
        "framework-res-hnext/night/theme.xml": hnext_sub_d,
    }
    _put_card_9_pair(hn_telecom_files, "telecom_card_bg.9.png", 160, 120, card_l, border_l, card_d, border_d, 24, var, 16, 14)
    _put_nested_zip(outer, "com.android.server.telecom", work_dir, zip_cls, hn_telecom_files)
    modules += 1

    # 9. com.hihonor.phone.recorder (13 keys day/night + embedded hnext + card .9.png + disc/rec button)
    hn_recorder_files: dict[str, bytes] = {
        "theme.xml": _color_xml("resources", _hn_recorder_colors(m, False)),
        "night/theme.xml": _color_xml("resources", _hn_recorder_colors(m, True)),
        "framework-res-hnext/theme.xml": hnext_sub_l,
        "framework-res-hnext/night/theme.xml": hnext_sub_d,
    }
    _put_card_9_pair(hn_recorder_files, "recorder_card_bg.9.png", 180, 140, card_l, border_l, card_d, border_d, 28, var, 18, 16)
    _put_img_if_present(hn_recorder_files, apk, "theme/recorder_disc.png", "res/drawable-xxhdpi/recorder_disc.png", 256, 256)
    _put_img_if_present(hn_recorder_files, apk, "theme/recorder_btn_rec.png", "res/drawable-xxhdpi/recorder_btn_rec.png", 144, 144)
    _put_nested_zip(outer, "com.hihonor.phone.recorder", work_dir, zip_cls, hn_recorder_files)
    modules += 1

    # 10. com.hihonor.filemanager (6 keys day/night + card .9.png + 12 fm/*.png)
    fm_files: dict[str, bytes] = {}
    _hn_pair_xml(fm_files, _hn_filemanager_colors(m, False), _hn_filemanager_colors(m, True))
    _put_card_9_pair(fm_files, "fm_card_bg.9.png", 180, 140, card_l, border_l, card_d, border_d, 28, var, 18, 16)
    for cat in _FM_CATEGORIES:
        _put_img_if_present(fm_files, apk, f"theme/fm/{cat}.png", f"res/drawable-xxhdpi/fm_category_{cat}.png", 90, 90)
    _put_nested_zip(outer, "com.hihonor.filemanager", work_dir, zip_cls, fm_files)
    modules += 1

    # 11. com.hihonor.deskclock (2 keys day/night + clock dials + hour/minute/second hands + control buttons)
    hn_dc_files: dict[str, bytes] = {}
    _hn_pair_xml(hn_dc_files, _hn_deskclock_colors(m, False), _hn_deskclock_colors(m, True))
    if _has_asset(apk, "theme/clock_dial_day.png"):
        dial_l = render_theme_image(apk, "theme/clock_dial_day.png", 360, 360, png=True)
        dial_d = (
            render_theme_image(apk, "theme/clock_dial_night.png", 360, 360, png=True)
            if _has_asset(apk, "theme/clock_dial_night.png")
            else dial_l
        )
        for nm in ("img_widget_white.png", "img_widget_preview.png", "img_worldclock_white_light.png", "img_worldclock_preview.png"):
            hn_dc_files[f"res/drawable-xxhdpi/{nm}"] = dial_l
        for nm in ("img_widget_black.png", "img_worldclock_black_dark.png"):
            hn_dc_files[f"res/drawable-xxhdpi/{nm}"] = dial_d
    if _has_asset(apk, "theme/clock_hand_hour.png"):
        hour_360 = render_theme_image(apk, "theme/clock_hand_hour.png", 360, 360, png=True)
        for nm in ("widget_hour.png", "widget_hour_dark.png", "card_hour.png", "card_hour_dark.png"):
            hn_dc_files[f"res/drawable-xxhdpi/{nm}"] = hour_360
    if _has_asset(apk, "theme/clock_hand_minute.png"):
        min_360 = render_theme_image(apk, "theme/clock_hand_minute.png", 360, 360, png=True)
        for nm in ("widget_minute.png", "widget_minute_dark.png", "card_minute.png", "card_minute_dark.png"):
            hn_dc_files[f"res/drawable-xxhdpi/{nm}"] = min_360
    if _has_asset(apk, "theme/clock_hand_second.png"):
        sec_360 = render_theme_image(apk, "theme/clock_hand_second.png", 360, 360, png=True)
        for nm in ("widget_second.png", "widget_second_dark.png", "card_second.png", "card_second_dark.png"):
            hn_dc_files[f"res/drawable-xxhdpi/{nm}"] = sec_360
    for btn_nm in ("clock_btn_start.png", "clock_btn_end.png", "clock_btn_reset.png"):
        _put_img_if_present(hn_dc_files, apk, f"theme/{btn_nm}", f"res/drawable-xxhdpi/{btn_nm}", 144, 144)
    _put_nested_zip(outer, "com.hihonor.deskclock", work_dir, zip_cls, hn_dc_files)
    modules += 1

    # 12–21. Official MagicOS 8.1 card/system modules (all with theme.xml + night/theme.xml + day/night cards + assets)
    for mod, day_cols, night_cols in (
        ("com.hihonor.calendar", _hn_calendar_colors(m, False), _hn_calendar_colors(m, True)),
        ("com.hihonor.notepad", _hn_notepad_colors(m, False), _hn_notepad_colors(m, True)),
        ("com.android.systemui.notification", _hn_notification_colors(m, False), _hn_notification_colors(m, True)),
        ("com.hihonor.photos", _hn_photos_colors(m, False), _hn_photos_colors(m, True)),
        ("com.hihonor.systemmanager", _hn_systemmanager_colors(m, False), _hn_systemmanager_colors(m, True)),
        ("com.hihonor.phoneservice", _hn_phoneservice_colors(m, False), _hn_phoneservice_colors(m, True)),
        ("com.hihonor.health", _hn_health_colors(m, False), _hn_health_colors(m, True)),
        ("com.hihonor.magichome", _hn_magichome_colors(m, False), _hn_magichome_colors(m, True)),
        ("com.hihonor.parentcontrol", _hn_parentcontrol_colors(m, False), _hn_parentcontrol_colors(m, True)),
        ("com.hihonor.assistant", _hn_assistant_colors(m, False), _hn_assistant_colors(m, True)),
    ):
        mod_files: dict[str, bytes] = {}
        _hn_pair_xml(mod_files, day_cols, night_cols)
        if mod == "com.hihonor.calendar":
            _put_card_9_pair(mod_files, "calendar_card_bg.9.png", 180, 140, card_l, border_l, card_d, border_d, 28, var, 18, 16)
            _put_img_if_present(mod_files, apk, "theme/widget_calendar_card.png", "res/drawable-xxhdpi/widget_calendar_card.png", 480, 240)
            _put_img_if_present(mod_files, apk, "theme/indicator_active.png", "res/drawable-xxhdpi/calendar_indicator_active.png", 48, 48)
            _put_img_if_present(mod_files, apk, "theme/indicator_inactive.png", "res/drawable-xxhdpi/calendar_indicator_inactive.png", 48, 48)
        elif mod == "com.hihonor.notepad":
            _put_card_9_pair(mod_files, "notes_card_bg.9.png", 180, 140, card_l, border_l, card_d, border_d, 28, var, 18, 16)
            _put_img_if_present(mod_files, apk, "theme/notes_paper_bg.png", "res/drawable-xxhdpi/notes_paper_bg.png", 360, 360)
            _put_img_if_present(mod_files, apk, "theme/notes_fab_add.png", "res/drawable-xxhdpi/notes_fab_add.png", 128, 128)
            _put_img_if_present(mod_files, apk, "theme/check_on.png", "res/drawable-xxhdpi/notes_check_on.png", 64, 64)
            _put_img_if_present(mod_files, apk, "theme/check_off.png", "res/drawable-xxhdpi/notes_check_off.png", 64, 64)
        elif mod == "com.android.systemui.notification":
            _put_card_9_pair(mod_files, "notification_card_bg.9.png", 180, 120, card_l, border_l, card_d, border_d, 28, var, 18, 14)
            _put_card_9_pair(
                mod_files, "notification_card_bg_pressed.9.png", 180, 120,
                _blend_hex(card_l, pri_l, 0.08), border_l,
                _blend_hex(card_d, pri_d, 0.12), border_d,
                28, var, 18, 14,
            )
        elif mod == "com.hihonor.photos":
            _put_card_9_pair(mod_files, "gallery_card_bg.9.png", 180, 140, card_l, border_l, card_d, border_d, 28, var, 18, 16)
            _put_img_if_present(mod_files, apk, "theme/gallery_card_art.webp", "res/drawable-xxhdpi/gallery_card_art.png", 360, 792)
            _put_img_if_present(mod_files, apk, "theme/check_on.png", "res/drawable-xxhdpi/gallery_check_on.png", 64, 64)
            _put_img_if_present(mod_files, apk, "theme/check_off.png", "res/drawable-xxhdpi/gallery_check_off.png", 64, 64)
        elif mod == "com.hihonor.systemmanager":
            _put_card_9_pair(mod_files, "manager_card_bg.9.png", 180, 140, card_l, border_l, card_d, border_d, 28, var, 18, 16)
            for s_key in ("security", "storage", "battery"):
                _put_img_if_present(mod_files, apk, f"theme/settings/{s_key}.png", f"res/drawable-xxhdpi/ic_manager_{s_key}.png", 96, 96)
            for p_key in _POWER_ICON_KEYS:
                _put_img_if_present(mod_files, apk, f"theme/power/{p_key}.png", f"res/drawable-xxhdpi/ic_power_{p_key}.png", 96, 96)
        elif mod == "com.hihonor.phoneservice":
            _put_card_9_pair(mod_files, "service_card_bg.9.png", 180, 140, card_l, border_l, card_d, border_d, 28, var, 18, 16)
            _put_img_if_present(mod_files, apk, "theme/settings/about.png", "res/drawable-xxhdpi/ic_service_about.png", 96, 96)
            _put_img_if_present(mod_files, apk, "theme/settings/accounts.png", "res/drawable-xxhdpi/ic_service_account.png", 96, 96)
        elif mod == "com.hihonor.health":
            _put_card_9_pair(mod_files, "health_card_bg.9.png", 180, 140, card_l, border_l, card_d, border_d, 28, var, 18, 16)
            _put_img_if_present(mod_files, apk, "theme/settings/battery.png", "res/drawable-xxhdpi/ic_health_energy.png", 96, 96)
            _put_img_if_present(mod_files, apk, "theme/indicator_active.png", "res/drawable-xxhdpi/health_indicator_active.png", 48, 48)
        elif mod == "com.hihonor.magichome":
            _put_card_9_pair(mod_files, "magichome_card_bg.9.png", 180, 140, card_l, border_l, card_d, border_d, 28, var, 18, 16)
            _put_img_if_present(mod_files, apk, "theme/settings/wifi.png", "res/drawable-xxhdpi/ic_home_wifi.png", 96, 96)
            _put_img_if_present(mod_files, apk, "theme/settings/bt.png", "res/drawable-xxhdpi/ic_home_bt.png", 96, 96)
        elif mod == "com.hihonor.parentcontrol":
            _put_card_9_pair(mod_files, "parentcontrol_card_bg.9.png", 180, 140, card_l, border_l, card_d, border_d, 28, var, 18, 16)
            _put_img_if_present(mod_files, apk, "theme/settings/security.png", "res/drawable-xxhdpi/ic_guard_security.png", 96, 96)
        elif mod == "com.hihonor.assistant":
            _put_card_9_pair(mod_files, "assistant_card_bg.9.png", 180, 140, card_l, border_l, card_d, border_d, 28, var, 18, 16)
            _put_img_if_present(mod_files, apk, "theme/widget_weather_card.png", "res/drawable-xxhdpi/widget_weather_card.png", 480, 240)
            _put_img_if_present(mod_files, apk, "theme/widget_music_card.png", "res/drawable-xxhdpi/widget_music_card.png", 480, 240)
            _put_img_if_present(mod_files, apk, "theme/widget_calendar_card.png", "res/drawable-xxhdpi/widget_calendar_card.png", 480, 240)
        _put_nested_zip(outer, mod, work_dir, zip_cls, mod_files)
        modules += 1

    # 22. com.android.systemui.status (lightweight compact 10dp status-bar suite)
    try:
        import theme_statusbar as _tsb
    except ImportError:
        from . import theme_statusbar as _tsb
    st_files: dict[str, bytes] = {}
    _hn_pair_xml(
        st_files,
        [("status_bar_icon_color", pri_l), ("status_bar_battery_color", acc)],
        [("status_bar_icon_color", pri_d), ("status_bar_battery_color", m["accentDark"])],
    )
    st_files.update(_tsb.render_honor_statusbar_icons(m))
    _put_nested_zip(outer, "com.android.systemui.status", work_dir, zip_cls, st_files)
    modules += 1

    # 23–26. v12.6 Honor MagicOS app modules (day/night color parity + compiled npTc .9.png)
    hn_app_day = _hn_app_colors(m, False)
    hn_app_night = _hn_app_colors(m, True)
    for mod, card_name in (
        ("com.hihonor.calculator", "calc_card_bg.9.png"),
        ("com.hihonor.weather", "weather_card_bg.9.png"),
        ("com.hihonor.browser", "browser_card_bg.9.png"),
        ("com.hihonor.music", "music_card_bg.9.png"),
    ):
        app_files: dict[str, bytes] = {}
        _hn_pair_xml(app_files, hn_app_day, hn_app_night)
        _put_card_9_pair(app_files, card_name, 180, 140, card_l, border_l, card_d, border_d, 28, var, 18, 16)
        if mod == "com.hihonor.calculator":
            for ck in ("num", "op", "eq"):
                _put_img_if_present(app_files, apk, f"theme/calc_key_{ck}.png", f"res/drawable-xxhdpi/calc_key_{ck}.png", 144, 144)
        elif mod == "com.hihonor.weather":
            _put_img_if_present(app_files, apk, "theme/widget_weather_card.png", "res/drawable-xxhdpi/widget_weather_card.png", 480, 240)
        elif mod == "com.hihonor.browser":
            _put_img_if_present(app_files, apk, "theme/browser_bar_bg.png", "res/drawable-xxhdpi/browser_bar_bg.png", 480, 96)
        elif mod == "com.hihonor.music":
            _put_img_if_present(app_files, apk, "theme/music_disc.png", "res/drawable-xxhdpi/music_disc.png", 256, 256)
            _put_img_if_present(app_files, apk, "theme/widget_music_card.png", "res/drawable-xxhdpi/widget_music_card.png", 480, 240)
        _put_nested_zip(outer, mod, work_dir, zip_cls, app_files)
        modules += 1
    return modules
