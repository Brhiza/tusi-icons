"""Official OPPO / OnePlus / Realme ColorOS 14-17 (.theme) full-shell writer matching ThemeFullColorOs.java."""
from __future__ import annotations

from pathlib import Path
from zipfile import ZipFile

from theme_full import (
    UI_BG_LIGHT,
    WALL_HOME_LIGHT,
    WALL_LOCK,
    _blend_hex,
    _has_asset,
    _maml_colon_nodes,
    _parse_argb,
    _put_nested_zip,
    _render_card_nine_patch_pair,
    _render_clean_bar_pair,
    _render_image_compiled_nine_patch,
    _render_soft_pill_pair,
    _render_solid_nine_patch_pair,
    _with_alpha_hex,
    _xml_esc,
    render_full_preview,
    render_theme_image,
)

_COLOROS_ERROR_HEX = "#FFE32E27"
_COLOROS_MASK_HEX = "#66000000"

_SETTINGS_ICON_MAP = (
    ("theme/settings/wifi.png", "res/drawable-xxhdpi/ic_settings_wireless.png"),
    ("theme/settings/bt.png", "res/drawable-xxhdpi/ic_settings_bluetooth.png"),
    ("theme/settings/display.png", "res/drawable-xxhdpi/ic_settings_display.png"),
    ("theme/settings/sound.png", "res/drawable-xxhdpi/ic_settings_sound.png"),
    ("theme/settings/battery.png", "res/drawable-xxhdpi/ic_settings_battery.png"),
    ("theme/settings/security.png", "res/drawable-xxhdpi/ic_settings_security.png"),
    ("theme/settings/storage.png", "res/drawable-xxhdpi/ic_settings_storage.png"),
    ("theme/settings/about.png", "res/drawable-xxhdpi/ic_settings_about.png"),
    ("theme/settings/accessibility.png", "res/drawable-xxhdpi/ic_settings_accessibility.png"),
    ("theme/settings/accounts.png", "res/drawable-xxhdpi/ic_settings_accounts.png"),
    ("theme/settings/aod.png", "res/drawable-xxhdpi/ic_settings_aod.png"),
    ("theme/settings/finger_face.png", "res/drawable-xxhdpi/ic_settings_biometrics.png"),
    ("theme/settings/update.png", "res/drawable-xxhdpi/ic_settings_update.png"),
)

_FM_ICON_NAMES = (
    "backup", "doc", "download", "folder", "local", "pdf",
    "qq", "recorder", "screenshot", "txt", "wechat", "xls",
)


def _is_dark_surface(argb_hex: str) -> bool:
    r, g, b, _ = _parse_argb(argb_hex)
    return (299 * r + 587 * g + 114 * b) < 128000


def _resources_xml(
    bools: list[tuple[str, bool]] = (),
    integers: list[tuple[str, int]] = (),
    colors: dict[str, str] | list[tuple[str, str]] = (),
) -> bytes:
    lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
    for k, v in bools:
        lines.append(f'  <bool name="{_xml_esc(k)}">{"true" if v else "false"}</bool>')
    for k, v in integers:
        lines.append(f'  <integer name="{_xml_esc(k)}">{int(v)}</integer>')
    items = colors.items() if isinstance(colors, dict) else colors
    for k, v in items:
        lines.append(f'  <color name="{_xml_esc(k)}">{_xml_esc(v)}</color>')
    lines.append("</resources>")
    return ("\n".join(lines) + "\n").encode("utf-8")


def _put_img_if_present(
    dst: dict[str, bytes], apk: ZipFile, src_rel: str, dst_path: str, w: int, h: int
) -> None:
    if _has_asset(apk, src_rel):
        dst[dst_path] = render_theme_image(apk, src_rel, w, h, True)


def _horizontal_battery_integers() -> list[tuple[str, int]]:
    # Value 1 selects system horizontal battery rendering when no custom battery PNGs are bundled.
    return [
        ("oplus_battery_theme_version", 15),
        ("oplus_stat_horizontal_battery_frame_mode", 1),
        ("oplus_stat_horizontal_battery_theme_mode", 1),
        ("oplus_stat_horizontal_battery_out_progress_mode", 1),
        ("oplus_stat_horizontal_battery_out_bg_mode", 1),
        ("oplus_stat_horizontal_battery_out_charge_bg_mode", 0),
    ]


def _search_colors(m: dict) -> dict[str, str]:
    txt = m["textPrimaryLight"]
    txt2 = m["textSecondaryLight"]
    return {
        "coui_search_view_bg_color": _with_alpha_hex(txt, "0F"),
        "coui_search_view_hint_color": _with_alpha_hex(txt2, "80"),
        "coui_search_view_input_text_color": txt,
    }


def _popup_colors(card: str, txt: str) -> dict[str, str]:
    return {
        "coui_popup_list_background_color": card,
        "coui_popup_list_group_divider_color": _with_alpha_hex(txt, "14"),
    }


def _dialog_colors(card: str, txt: str, txt2: str) -> dict[str, str]:
    return {
        "coui_alert_dialog_background_tint": card,
        "coui_alert_dialog_title_text_color": txt,
        "coui_alert_dialog_content_text_color": txt2,
    }


def _segment_colors(card: str, txt: str) -> dict[str, str]:
    return {
        "coui_color_segment_button_background": _with_alpha_hex(txt, "0F"),
        "coui_color_segment_button_indicator": card,
    }


def _coui_app_colors(
    m: dict,
    *,
    bg: str | None = None,
    card: str | None = None,
    primary: str | None = None,
    on_primary: str | None = None,
    extra: dict[str, str] | None = None,
) -> dict[str, str]:
    use_bg = bg if bg is not None else m["surfaceLight"]
    use_card = card if card is not None else m["surfaceCardLight"]
    dark_surface = _is_dark_surface(use_bg)
    default_primary = m["accentDark"] if dark_surface else m["accent"]
    use_primary = primary if primary is not None else default_primary
    use_on_primary = on_primary if on_primary is not None else m["mmsBubbleOutText"]
    txt = m["textPrimaryLight"]
    txt2 = m["textSecondaryLight"]
    out = {
        "coui_color_background": use_bg,
        "coui_color_background_elevated": use_card,
        "coui_color_background_top": use_bg,
        "coui_color_background_with_card": use_bg,
        "coui_color_surface": use_card,
        "coui_color_surface_top": use_card,
        "coui_color_surface_with_card": use_bg,
        "coui_color_card": use_card,
        "coui_color_card_background": use_card,
        "coui_color_card_pressed": _blend_hex(use_card, txt, 0.08),
        "coui_color_bar": use_card,
        "coui_color_bottom_bar": use_card,
        "coui_color_controls": m["qsInactiveBgLight"],
        "coui_color_divider": _with_alpha_hex(txt, "1F"),
        "coui_color_primary": use_primary,
        "coui_color_primary_blue": use_primary,
        "coui_color_secondary_blue": m["accentSecondary"],
        "coui_color_on_primary": use_on_primary,
        "coui_color_label_on_color": m["qsIconActive"],
        "coui_color_label_primary": txt,
        "coui_color_label_primary_variant": txt,
        "coui_color_label_secondary": txt2,
        "coui_color_label_secondary_variant": _with_alpha_hex(txt2, "99"),
        "coui_color_label_tertiary": _with_alpha_hex(txt2, "A6"),
        "coui_color_label_quaternary": _with_alpha_hex(txt, "4D"),
        "coui_color_label_theme_blue": use_primary,
        "coui_color_link": use_primary,
        "coui_color_primary_text": txt,
        "coui_color_primary_text_blue": use_primary,
        "coui_color_primary_neutral": txt,
        "coui_color_secondary_neutral": txt2,
        "coui_color_hint_neutral": _with_alpha_hex(txt2, "80"),
        "coui_color_disabled_neutral": _with_alpha_hex(txt, "4D"),
        "coui_color_quarternary_neutral": _with_alpha_hex(txt, "14"),
        "coui_color_press_background": _with_alpha_hex(txt, "0F"),
        "coui_color_container_blue": _blend_hex(use_card, use_primary, 0.14),
        "coui_color_container_theme_blue": _with_alpha_hex(use_primary, "24"),
        "coui_color_container_theme_halftone_blue": _with_alpha_hex(use_primary, "14"),
        "coui_color_error": _COLOROS_ERROR_HEX,
        "coui_color_success": m["dialerCallBtn"],
    }
    if extra:
        out.update(extra)
    return out


def _all_semantic_colors(m: dict) -> dict[str, str]:
    bg = m["surfaceLight"]
    card = m["surfaceCardLight"]
    txt = m["textPrimaryLight"]
    txt2 = m["textSecondaryLight"]
    accent = m["accentDark"] if _is_dark_surface(bg) else m["accent"]
    return {
        # 49 original coui_color_* semantic keys (OS14/15 legacy + OS15/16 paired)
        "coui_color_background": bg,
        "coui_color_background_elevated": card,
        "coui_color_background_top": bg,
        "coui_color_bar": card,
        "coui_color_bottom_bar": card,
        "coui_color_card": card,
        "coui_color_card_background": card,
        "coui_color_card_pressed": _blend_hex(card, txt, 0.08),
        "coui_color_container4": _with_alpha_hex(txt, "0A"),
        "coui_color_container8": _with_alpha_hex(txt, "14"),
        "coui_color_container12": _with_alpha_hex(txt, "1F"),
        "coui_color_container16": _with_alpha_hex(txt, "29"),
        "coui_color_container_solid": card,
        "coui_color_container_theme_blue": _with_alpha_hex(accent, "24"),
        "coui_color_container_theme_halftone_blue": _with_alpha_hex(accent, "14"),
        "coui_color_controls": m["qsInactiveBgLight"],
        "coui_color_disable_blue": _with_alpha_hex(accent, "4D"),
        "coui_color_disabled_neutral": _with_alpha_hex(txt, "4D"),
        "coui_color_divider": _with_alpha_hex(txt, "1F"),
        "coui_color_error": _COLOROS_ERROR_HEX,
        "coui_color_focus_blue": accent,
        "coui_color_focus_outline_blue": _with_alpha_hex(accent, "66"),
        "coui_color_hint_neutral": _with_alpha_hex(txt2, "80"),
        "coui_color_hover": _with_alpha_hex(txt, "0D"),
        "coui_color_label_on_color": m["qsIconActive"],
        "coui_color_label_primary": txt,
        "coui_color_label_primary_variant": txt,
        "coui_color_label_quaternary": _with_alpha_hex(txt, "4D"),
        "coui_color_label_secondary": txt2,
        "coui_color_label_secondary_variant": _with_alpha_hex(txt2, "99"),
        "coui_color_label_tertiary": _with_alpha_hex(txt2, "A6"),
        "coui_color_label_theme_blue": accent,
        "coui_color_link": accent,
        "coui_color_mask": _COLOROS_MASK_HEX,
        "coui_color_on_primary": m["mmsBubbleOutText"],
        "coui_color_press": _with_alpha_hex(txt, "14"),
        "coui_color_press_background": _with_alpha_hex(txt, "0F"),
        "coui_color_primary": accent,
        "coui_color_primary_blue": accent,
        "coui_color_primary_neutral": txt,
        "coui_color_primary_text": txt,
        "coui_color_second_neutral": txt2,
        "coui_color_secondary_blue": m["accentSecondary"],
        "coui_color_secondary_neutral": txt2,
        "coui_color_success": m["dialerCallBtn"],
        "coui_color_surface": card,
        "coui_color_surface_top": card,
        "coui_color_surface_with_card": bg,
        "coui_color_tips": accent,
        # 24 additional verified COUI tokens (OppoGallery2 / OS15-16 spec)
        "coui_color_background_with_card": bg,
        "coui_color_control_highlight": _with_alpha_hex(txt, "24"),
        "coui_color_fill_solid": _blend_hex(bg, txt, 0.06),
        "coui_color_fill_thin": _with_alpha_hex(txt, "0A"),
        "coui_color_quarternary_neutral": _with_alpha_hex(txt, "14"),
        "coui_color_ripple_press_background": _with_alpha_hex(txt, "1F"),
        "coui_color_primary_text_blue": accent,
        "coui_color_primary_on_popup_blue": accent,
        "coui_color_container_blue": _blend_hex(card, accent, 0.14),
        "coui_color_error_disabled": _with_alpha_hex(_COLOROS_ERROR_HEX, "4D"),
        "coui_color_error_text_bg": _with_alpha_hex(_COLOROS_ERROR_HEX, "1F"),
        **_segment_colors(card, txt),
        **_dialog_colors(card, txt, txt2),
        **_popup_colors(card, txt),
        **_search_colors(m),
        "coui_navigation_default_bg": card,
        "coui_navigation_divider_color": _with_alpha_hex(txt, "1A"),
        "coui_status_bar_color": bg,
        # 6 verified oplus_* color keys (paired with 6 horizontal battery integer keys)
        "oplus_toolbar_bg": card,
        "oplus_launcher_mainmenu_default_text_color": txt,
        "oplus_volume_bar_progress_background": accent,
        "oplus_volume_coui_background": card,
        "oplus_volume_plane_text_color": txt,
        "oplus_volume_seekbar_background": m["qsInactiveBgLight"],
    }


def _immersive_bools(dark_surface: bool | None = None) -> list[tuple[str, bool]]:
    # ColorOS official packages check both spellings.
    rows = [("is_immersive_theme", True), ("is_immsersive_theme", True)]
    if dark_surface is not None:
        rows.append(("is_status_white", dark_surface))
        rows.append(("is_navigation_night", dark_surface))
    return rows


def _coloros_lockscreen_xml(
    m: dict,
    ref_h: int,
    has_frame: bool,
    has_badge: bool,
    has_dial: bool,
    has_charge: bool,
) -> bytes:
    clock_y = int(ref_h * float(m["clockYRatio"]) + 0.5)
    mid_y = clock_y - 24
    date_y = clock_y + 84
    c_size = m["clockSize"]
    num_gap = max(24, c_size // 4)
    dial_y = max(120, clock_y - 120)
    dot_y = clock_y + 392
    drawer_y = clock_y + 464
    pill_rad = min(int(m["pillRadius"]), 54)
    inactive_dot = _with_alpha_hex(m["hintColor"], "66")
    track_col = _with_alpha_hex(m["hintColor"], "40")
    colon = _maml_colon_nodes(540, mid_y, c_size, m["clockColor"], m["styleVariant"])
    frame_node = (
        f'    <Image x="540" y="{clock_y}" w="640" h="260" align="center" alignV="center" src="lock_clock_frame.png" visibility="1"/>\n'
        if has_frame
        else ""
    )
    digital_block = (
        f"{frame_node}"
        f'    <DateTime x="{540 - num_gap}" y="{mid_y}" align="right" alignV="center" size="{c_size}" color="{m["clockColor"]}" format="HH"/>\n'
        f"{colon}"
        f'    <DateTime x="{540 + num_gap}" y="{mid_y}" align="left" alignV="center" size="{c_size}" color="{m["clockColor"]}" format="mm"/>\n'
        f'    <DateTime x="790" y="{mid_y + 28}" align="left" alignV="center" size="34" color="{m["dateColor"]}" format="ss"/>\n'
        f'    <DateTime x="540" y="{date_y}" align="center" alignV="center" size="{m["dateSize"]}" color="{m["dateColor"]}" format="M月d日 EEEE"/>\n'
    )
    mode2_block = (
        f'    <Image x="330" y="{dial_y}" w="420" h="420" src="clock_dial_day.png"/>\n'
        f'    <Image x="330" y="{dial_y}" w="420" h="420" pivotX="210" pivotY="210" rotation="(#hour12*30)+(#minute*0.5)" src="clock_hand_hour.png"/>\n'
        f'    <Image x="330" y="{dial_y}" w="420" h="420" pivotX="210" pivotY="210" rotation="#minute*6" src="clock_hand_minute.png"/>\n'
        f'    <Image x="330" y="{dial_y}" w="420" h="420" pivotX="210" pivotY="210" rotation="#second*6" src="clock_hand_second.png"/>\n'
        f'    <DateTime x="540" y="{dial_y + 450}" align="center" alignV="center" size="{m["dateSize"]}" color="{m["dateColor"]}" format="M月d日 EEEE"/>\n'
        if has_dial
        else digital_block
    )
    dot_nodes = "".join(
        f'  <Rectangle x="{dx}" y="{dot_y}" w="12" h="12" cornerRadius="6,6" align="center" alignV="center" fillColor="{m["accent"]}" visibility="eq(#clock_mode,{idx})"/>\n'
        f'  <Rectangle x="{dx}" y="{dot_y}" w="12" h="12" cornerRadius="6,6" align="center" alignV="center" fillColor="{inactive_dot}" visibility="1-eq(#clock_mode,{idx})"/>\n'
        for idx, dx in enumerate((516, 540, 564))
    )
    badge_block = (
        f'  <Image x="540" y="{clock_y - 178}" w="92" h="92" align="center" alignV="center" src="lock_badge.png" visibility="1"/>\n'
        f'  <Button x="470" y="{clock_y - 248}" w="140" h="140">\n'
        '    <Triggers><Trigger action="up"><VariableCommand name="drawer_open" expression="1-#drawer_open"/></Trigger></Triggers>\n'
        '  </Button>\n'
        '  <Group visibility="eq(#drawer_open,1)">\n'
        f'    <Rectangle x="540" y="{drawer_y}" w="620" h="88" cornerRadius="44,44" align="center" alignV="center" fillColor="{m["pillFill"]}" strokeColor="{m["pillBorder"]}" weight="2"/>\n'
        f'    <Text x="540" y="{drawer_y}" align="center" alignV="center" size="28" color="{m["clockColor"]}" format="电量 %d%%  ·  %s" paras="#battery_level,@displayName"/>\n'
        '  </Group>\n'
        if has_badge
        else ""
    )
    charge_icon = (
        '    <Image x="312" y="#screen_height-506" w="44" h="44" align="center" alignV="center" src="lock_charge_icon.png"/>\n'
        if has_charge
        else ""
    )
    charge_text = (
        f'    <Text x="352" y="#screen_height-506" align="left" alignV="center" size="28" color="{m["clockColor"]}" format="正在充电  %d%%" paras="#battery_level"/>\n'
        if has_charge
        else f'    <Text x="540" y="#screen_height-506" align="center" alignV="center" size="28" color="{m["clockColor"]}" format="正在充电  %d%%" paras="#battery_level"/>\n'
    )
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<Lockscreen version="1" frameRate="60" vibrate="false" displayDesktop="true" screenWidth="1080">\n'
        '  <Var name="clock_mode" expression="0"/>\n'
        '  <Var name="drawer_open" expression="0"/>\n'
        f'  <Var name="displayName" expression="\'{_xml_esc(m["displayName"])}\'" type="string"/>\n'
        '  <Wallpaper src="default_lock_wallpaper.png" visibility="1"/>\n'
        '  <Unlocker name="unlocker">\n'
        '    <StartPoint x="0" y="#touch_begin_y" w="#screen_width" h="1"/>\n'
        '    <EndPoint x="0" y="ifelse(gt(-#unlocker.move_y,450),#touch_y,-1)" w="#screen_width" h="1"/>\n'
        '  </Unlocker>\n'
        '  <Group visibility="eq(#clock_mode,0)">\n'
        f"{digital_block}"
        '  </Group>\n'
        '  <Group visibility="eq(#clock_mode,1)">\n'
        f'    <DateTime x="540" y="{clock_y - 68}" align="center" alignV="center" size="184" color="{m["clockColor"]}" format="HH"/>\n'
        f'    <Rectangle x="540" y="{clock_y + 38}" w="180" h="6" cornerRadius="3,3" align="center" alignV="center" fillColor="{m["accentSecondary"]}"/>\n'
        f'    <DateTime x="540" y="{clock_y + 148}" align="center" alignV="center" size="184" color="{m["accent"]}" format="mm"/>\n'
        f'    <DateTime x="540" y="{clock_y + 282}" align="center" alignV="center" size="{m["dateSize"]}" color="{m["dateColor"]}" format="M月d日 EEEE"/>\n'
        '  </Group>\n'
        '  <Group visibility="eq(#clock_mode,2)">\n'
        f"{mode2_block}"
        '  </Group>\n'
        f"{dot_nodes}"
        f'  <Button x="220" y="{clock_y - 120}" w="640" h="460">\n'
        '    <Triggers><Trigger action="up"><VariableCommand name="clock_mode" expression="(#clock_mode+1)%3"/></Trigger></Triggers>\n'
        '  </Button>\n'
        f"{badge_block}"
        '  <Group visibility="eq(#battery_state,1)+eq(#battery_state,3)">\n'
        f'    <Rectangle x="540" y="#screen_height-492" w="560" h="108" cornerRadius="{pill_rad},{pill_rad}" align="center" alignV="center" fillColor="{m["pillFill"]}" strokeColor="{m["pillBorder"]}" weight="2"/>\n'
        f"{charge_icon}"
        f"{charge_text}"
        f'    <Rectangle x="300" y="#screen_height-464" w="480" h="10" cornerRadius="5,5" fillColor="{track_col}"/>\n'
        f'    <Rectangle x="300" y="#screen_height-464" w="min(max(#battery_level,0),100)*4.8" h="10" cornerRadius="5,5" fillColor="{m["accent"]}"/>\n'
        '  </Group>\n'
        f'  <Text x="540" y="#screen_height-220" align="center" alignV="center" size="28" color="{m["hintColor"]}" text="{_xml_esc(m["unlockHint"])}"/>\n'
        "</Lockscreen>\n"
    ).encode("utf-8")


def _require_outer_bytes(outer, path: str, data: bytes, deflate: bool = False) -> None:
    if not outer.put_bytes(path, data, deflate=deflate):
        raise ValueError(f"导出主题包超出厂商容量上限，无法写入文件：{path}")


def write_coloros_full(apk: ZipFile, outer, m: dict, samples: list[bytes], work_dir: Path, zip_cls) -> int:
    """Write ColorOS 14-17 wallpaper, previews, and 18 official/system child modules (returns 19)."""
    modules = 0
    bg = m["surfaceLight"]
    card = m["surfaceCardLight"]
    txt = m["textPrimaryLight"]
    txt2 = m["textSecondaryLight"]
    variant = m["styleVariant"]
    card_r = min(int(m["folderCornerRadius"]), 24)
    border_hex = _with_alpha_hex(m["indicatorInactive"], "99")
    dark_surface = _is_dark_surface(bg)
    accent = m["accentDark"] if dark_surface else m["accent"]
    vol_sfx = "dark" if dark_surface else "light"
    batt_ints = _horizontal_battery_integers()
    solid_window_9 = _render_solid_nine_patch_pair(64, 96, bg, _with_alpha_hex(txt, "14"), None)[1]
    dialog_card_9 = _render_card_nine_patch_pair(
        120, 96, card, border_hex, card_r, variant, 2, 20, 16
    )[1]
    tooltip_card_9 = _render_card_nine_patch_pair(
        96, 72, card, border_hex, min(card_r, 18), variant, 2, 16, 12
    )[1]

    # 1. wallpaper + outer previews (1080x2400 + 540x720 thumbnail)
    lock_bg_jpg = render_theme_image(apk, WALL_LOCK, 1080, 2400, False)
    _put_nested_zip(outer, "wallpaper", work_dir, zip_cls, {
        "res/drawable-xxhdpi/oppo_default_wallpaper.jpg": render_theme_image(apk, WALL_HOME_LIGHT, 1080, 2400, False),
        "res/drawable-xxhdpi/oppo_default_keyguard_wallpaper.jpg": lock_bg_jpg,
    })
    modules += 1

    _require_outer_bytes(outer, "picture/res/drawable-xxhdpi/preview_lock.png", render_full_preview(apk, samples, m, "lock", 1080, 2400, True), False)
    _require_outer_bytes(outer, "picture/res/drawable-xxhdpi/preview_menu.png", render_full_preview(apk, samples, m, "home", 1080, 2400, True), False)
    _require_outer_bytes(outer, "picture/res/drawable-xxhdpi/preview_third.png", render_full_preview(apk, samples, m, "icons2", 1080, 2400, True), False)
    _require_outer_bytes(outer, "picture/res/drawable-xxhdpi/thumbnail.png", render_full_preview(apk, samples, m, "home", 540, 720, True), False)

    # 2. assets (global immersive flags + 79 semantic coui_*/oplus_* colors + 4 compiled npTc .9.png)
    _put_nested_zip(outer, "assets", work_dir, zip_cls, {
        "assets/colors.xml": _resources_xml(
            bools=_immersive_bools(dark_surface),
            integers=batt_ints,
            colors=_all_semantic_colors(m),
        ),
        "res/drawable-xxhdpi/color_tool_tips_background.9.png": tooltip_card_9,
        "res/drawable-xxhdpi/coui_window_background.9.png": _render_image_compiled_nine_patch(
            apk, UI_BG_LIGHT, 720, 1600, bg
        ),
        "res/drawable-xxhdpi/oplus_toolbar_bg.9.png": _render_clean_bar_pair(
            64, 96, card, _with_alpha_hex(txt, "1F"), False
        )[1],
        "res/drawable-xxhdpi/coui_alert_dialog_background.9.png": dialog_card_9,
    })
    modules += 1

    # 3. com.android.systemui (no QS vector switch icon overrides per v9.0)
    sysui_files: dict[str, bytes] = {
        "assets/colors.xml": _resources_xml(
            bools=[
                *_immersive_bools(),
                ("status_bar_qs_icon_bg_drawable_global_theme", False),
                ("aod_clock_global_theme", False),
                ("keyguard_clock_global_theme_enable", True),
                ("keyguard_fp_global_theme_enable", False),
            ],
            integers=batt_ints,
            colors=_coui_app_colors(
                m,
                on_primary=m["qsIconActive"],
                extra={
                    "status_bar_qs_tile_bg_color_active": m["qsActiveBg"],
                    "status_bar_qs_tile_bg_color_inactive": m["qsInactiveBgLight"],
                    "status_bar_qs_tile_icon_color_active": m["qsIconActive"],
                    "status_bar_qs_tile_icon_color_inactive": m["qsIconInactiveLight"],
                    "status_bar_qs_tile_label_color": txt,
                    "status_bar_qs_customizer_item_color": accent,
                    "status_bar_qs_brightness_slider_bg_color": m["qsInactiveBgLight"],
                    "status_bar_qs_brightness_slider_progress_color": m["qsActiveBg"],
                    "status_bar_qs_page_indicator_color": m["indicatorActive"],
                    "status_bar_qs_footer_text_color": txt2,
                    "light_mode_qs_icon_color_single_tone": m["qsIconInactiveLight"],
                    "oplus_volume_bar_progress_background": accent,
                    "oplus_volume_coui_background": card,
                    "oplus_volume_plane_text_color": txt,
                    "oplus_volume_seekbar_background": m["qsInactiveBgLight"],
                    "coui_navigation_default_bg": card,
                    "coui_navigation_divider_color": _with_alpha_hex(txt, "1A"),
                    "coui_status_bar_color": bg,
                },
            ),
        ),
        "res/drawable-xxhdpi/systemui_panel_volume_bg.9.png": _render_card_nine_patch_pair(
            120, 160, card, border_hex, card_r, variant, 2, 16, 16
        )[1],
        "res/drawable-xxhdpi/systemui_icon_volume_bg.9.png": _render_soft_pill_pair(
            96, 96, card, _with_alpha_hex(m["indicatorInactive"], "80"), 48
        )[1],
    }
    for lvl in range(5):
        _put_img_if_present(sysui_files, apk, f"theme/status_signal_{lvl}.png", f"res/drawable-xxhdpi/stat_sys_signal_{lvl}.png", 64, 64)
        _put_img_if_present(sysui_files, apk, f"theme/status_wifi_{lvl}.png", f"res/drawable-xxhdpi/stat_sys_wifi_signal_{lvl}.png", 64, 64)
    _put_img_if_present(sysui_files, apk, "theme/status_alarm.png", "res/drawable-xxhdpi/stat_sys_alarm.png", 64, 64)
    _put_img_if_present(sysui_files, apk, "theme/status_silent.png", "res/drawable-xxhdpi/stat_sys_ringer_silent.png", 64, 64)
    _put_img_if_present(sysui_files, apk, "theme/status_vibrate.png", "res/drawable-xxhdpi/stat_sys_ringer_vibrate.png", 64, 64)
    _put_img_if_present(sysui_files, apk, f"theme/vol/vol_media_{vol_sfx}.png", "res/drawable-xxhdpi/ic_volume_media.png", 84, 84)
    _put_img_if_present(sysui_files, apk, f"theme/vol/vol_media_mute_{vol_sfx}.png", "res/drawable-xxhdpi/ic_volume_media_mute.png", 84, 84)
    _put_img_if_present(sysui_files, apk, f"theme/vol/vol_ring_{vol_sfx}.png", "res/drawable-xxhdpi/ic_volume_ringer.png", 84, 84)
    _put_img_if_present(sysui_files, apk, f"theme/vol/vol_clock_{vol_sfx}.png", "res/drawable-xxhdpi/ic_volume_alarm.png", 84, 84)
    _put_img_if_present(sysui_files, apk, f"theme/vol/vol_noti_{vol_sfx}.png", "res/drawable-xxhdpi/ic_volume_notification.png", 84, 84)
    _put_nested_zip(outer, "com.android.systemui", work_dir, zip_cls, sysui_files)
    modules += 1

    # 4. com.android.launcher (official rule_version > 8000 launcher package)
    launcher_files: dict[str, bytes] = {
        "assets/colors.xml": _resources_xml(
            bools=[*_immersive_bools(), ("is_navigation_night", dark_surface)],
            colors=_coui_app_colors(
                m,
                extra={
                    "launcher_popup_shortcut_container_bg_color": card,
                    "oplus_launcher_mainmenu_default_text_color": txt,
                    "launcher_deep_shortcut_bg_color": card,
                    "launcher_deep_shortcut_item_text_color": txt,
                    "launcher_delete_app_panel_content_text_color": txt,
                    **_popup_colors(card, txt),
                    **_dialog_colors(card, txt, txt2),
                },
            ),
        ),
        "res/drawable-xxhdpi/popup_container_background.9.png": dialog_card_9,
    }
    folder_src = "theme/folder_bg_dark.png" if dark_surface else "theme/folder_bg.png"
    _put_img_if_present(launcher_files, apk, folder_src, "res/drawable-xxhdpi/launcher_folder_bg.png", 256, 256)
    _put_img_if_present(launcher_files, apk, "theme/folder_icon_cover.png", "res/drawable-xxhdpi/launcher_folder_icon_cover.png", 204, 204)
    _put_img_if_present(launcher_files, apk, "theme/dock_bar_bg.png", "res/drawable-xxhdpi/launcher_hotseat_bg.png", 540, 120)
    _put_img_if_present(launcher_files, apk, "theme/indicator_active.png", "res/drawable-xxhdpi/page_indicator_active.png", 32, 32)
    _put_img_if_present(launcher_files, apk, "theme/indicator_inactive.png", "res/drawable-xxhdpi/page_indicator_inactive.png", 32, 32)
    _put_nested_zip(outer, "com.android.launcher", work_dir, zip_cls, launcher_files)
    modules += 1

    # 5. com.android.settings
    set_bg = m["settingsBgLight"]
    set_card = m["settingsCardLight"]
    settings_files: dict[str, bytes] = {
        "assets/colors.xml": _resources_xml(
            bools=_immersive_bools(),
            colors=_coui_app_colors(
                m,
                bg=set_bg,
                card=set_card,
                extra={
                    "settings_empty_icon_tint_color": txt2,
                    "settings_empty_text_color": txt2,
                    "settings_indicator_bg_color": accent,
                    **_dialog_colors(set_card, txt, txt2),
                    **_popup_colors(set_card, txt),
                    **_search_colors(m),
                    **_segment_colors(set_card, txt),
                },
            ),
        ),
    }
    for src_rel, dst_path in _SETTINGS_ICON_MAP:
        _put_img_if_present(settings_files, apk, src_rel, dst_path, 96, 96)
    _put_img_if_present(settings_files, apk, "theme/about_banner_os.webp", "res/drawable-xxhdpi/settings_about_banner.png", 720, 475)
    _put_nested_zip(outer, "com.android.settings", work_dir, zip_cls, settings_files)
    modules += 1

    # 6. com.android.contacts
    dial_bg = m["dialerBgLight"]
    dial_key = m["dialerKeyBgLight"]
    contacts_files: dict[str, bytes] = {
        "assets/colors.xml": _resources_xml(
            bools=_immersive_bools(),
            colors=_coui_app_colors(
                m,
                bg=dial_bg,
                card=dial_key,
                extra={
                    "pb_color_dial_input_number": txt,
                    "pb_color_dialpad_number": txt,
                    "pb_color_dialpad_letter": txt2,
                    "pb_color_dialpad_call_button_bg": m["dialerCallBtn"],
                    **_search_colors(m),
                    **_popup_colors(dial_key, txt),
                },
            ),
        ),
        "res/drawable-xxhdpi/pb_bg_dialer.9.png": _render_solid_nine_patch_pair(
            64, 96, dial_bg, _with_alpha_hex(txt, "14"), None
        )[1],
    }
    dial_key_src = "theme/dial_btn_dark.png" if dark_surface else "theme/dial_btn.png"
    _put_img_if_present(contacts_files, apk, dial_key_src, "res/drawable-xxhdpi/pb_dialpad_key_bg.png", 168, 168)
    _put_img_if_present(contacts_files, apk, "theme/dial_key_sel.png", "res/drawable-xxhdpi/pb_dialpad_key_pressed.png", 240, 102)
    _put_img_if_present(contacts_files, apk, "theme/dial_call_fab.png", "res/drawable-xxhdpi/pb_dialpad_call_btn.png", 192, 192)
    _put_img_if_present(contacts_files, apk, "theme/dial_del.png", "res/drawable-xxhdpi/pb_dialpad_delete.png", 96, 96)
    for tab in ("collect_nor", "collect_sel", "contact_nor", "contact_sel", "dialer_nor", "dialer_sel"):
        _put_img_if_present(contacts_files, apk, f"theme/dial_tab_{tab}.png", f"res/drawable-xxhdpi/pb_tab_{tab}.png", 72, 72)
    _put_nested_zip(outer, "com.android.contacts", work_dir, zip_cls, contacts_files)
    modules += 1

    # 7. com.android.incallui
    _put_nested_zip(outer, "com.android.incallui", work_dir, zip_cls, {
        "assets/colors.xml": _resources_xml(
            bools=_immersive_bools(),
            colors=_coui_app_colors(m),
        ),
    })
    modules += 1

    # 8. com.android.mms
    mms_in_border = _with_alpha_hex(txt, "1F")
    mms_out_border = _with_alpha_hex(m["accentPressed"], "66")
    mms_in_pressed = _blend_hex(m["mmsBubbleInLight"], txt, 0.08)
    mms_files: dict[str, bytes] = {
        "assets/colors.xml": _resources_xml(
            bools=_immersive_bools(),
            colors=_coui_app_colors(
                m,
                primary=m["mmsBubbleOut"],
                on_primary=m["mmsBubbleOutText"],
                extra={
                    "coui_color_container_solid": m["mmsBubbleInLight"],
                    "coui_color_container_theme_blue": _with_alpha_hex(accent, "24"),
                    "mms_color_link_out": m["mmsBubbleOutText"],
                    **_search_colors(m),
                    **_popup_colors(card, txt),
                },
            ),
        ),
        "res/drawable-xxhdpi/mms_bg_receive_message_normal.9.png": _render_card_nine_patch_pair(
            128, 96, m["mmsBubbleInLight"], mms_in_border, min(card_r, 20), variant, 1, 24, 16
        )[1],
        "res/drawable-xxhdpi/mms_bg_receive_message_pressed.9.png": _render_card_nine_patch_pair(
            128, 96, mms_in_pressed, mms_in_border, min(card_r, 20), variant, 1, 24, 16
        )[1],
        "res/drawable-xxhdpi/mms_bg_send_out_first_message_normal.9.png": _render_card_nine_patch_pair(
            128, 96, m["mmsBubbleOut"], mms_out_border, min(card_r, 20), variant, 1, 24, 16
        )[1],
        "res/drawable-xxhdpi/mms_bg_send_out_message_normal.9.png": _render_card_nine_patch_pair(
            128, 96, m["mmsBubbleOut"], mms_out_border, min(card_r, 20), variant, 1, 24, 16
        )[1],
        "res/drawable-xxhdpi/mms_bg_send_out_message_pressed.9.png": _render_card_nine_patch_pair(
            128, 96, m["accentPressed"], mms_out_border, min(card_r, 20), variant, 1, 24, 16
        )[1],
    }
    _put_img_if_present(mms_files, apk, "theme/mms_empty.png", "res/drawable-xxhdpi/mms_empty_illustration.png", 285, 198)
    _put_img_if_present(mms_files, apk, "theme/sms_verify_icon.png", "res/drawable-xxhdpi/mms_verify_icon.png", 96, 96)
    _put_nested_zip(outer, "com.android.mms", work_dir, zip_cls, mms_files)
    modules += 1

    # 9. com.coloros.alarmclock
    alarm_files: dict[str, bytes] = {
        "assets/colors.xml": _resources_xml(
            bools=[("configure_clock_widget_overall_theme_enabled", True), *_immersive_bools()],
            colors=_coui_app_colors(m, extra=_segment_colors(card, txt)),
        ),
    }
    for btn in ("start", "end", "reset"):
        _put_img_if_present(alarm_files, apk, f"theme/clock_btn_{btn}.png", f"res/drawable-xxhdpi/clock_btn_{btn}.png", 192, 192)
    _put_nested_zip(outer, "com.coloros.alarmclock", work_dir, zip_cls, alarm_files)
    modules += 1

    # 10. lockscreen (official ColorOS <Lockscreen version="1"> across 4 screen ratios)
    has_frame = _has_asset(apk, "theme/lock_clock_frame.png")
    has_badge = _has_asset(apk, "theme/lock_badge.png")
    has_dial = (
        _has_asset(apk, "theme/clock_dial_day.png")
        and _has_asset(apk, "theme/clock_hand_hour.png")
        and _has_asset(apk, "theme/clock_hand_minute.png")
        and _has_asset(apk, "theme/clock_hand_second.png")
    )
    has_charge = _has_asset(apk, "theme/lock_charge_icon.png")
    lock_files: dict[str, bytes] = {
        "advance/manifest.xml": _coloros_lockscreen_xml(m, 2340, has_frame, has_badge, has_dial, has_charge),
        "advance/19x9/manifest.xml": _coloros_lockscreen_xml(m, 2280, has_frame, has_badge, has_dial, has_charge),
        "advance/20x9/manifest.xml": _coloros_lockscreen_xml(m, 2400, has_frame, has_badge, has_dial, has_charge),
        "advance/11x5/manifest.xml": _coloros_lockscreen_xml(m, 2480, has_frame, has_badge, has_dial, has_charge),
        "advance/default_lock_wallpaper.png": render_theme_image(apk, WALL_LOCK, 1080, 2400, True),
    }
    if has_frame:
        lock_files["advance/lock_clock_frame.png"] = render_theme_image(apk, "theme/lock_clock_frame.png", 640, 260, True)
    if has_badge:
        lock_files["advance/lock_badge.png"] = render_theme_image(apk, "theme/lock_badge.png", 160, 160, True)
    if has_dial:
        lock_files["advance/clock_dial_day.png"] = render_theme_image(apk, "theme/clock_dial_day.png", 420, 420, True)
        lock_files["advance/clock_hand_hour.png"] = render_theme_image(apk, "theme/clock_hand_hour.png", 420, 420, True)
        lock_files["advance/clock_hand_minute.png"] = render_theme_image(apk, "theme/clock_hand_minute.png", 420, 420, True)
        lock_files["advance/clock_hand_second.png"] = render_theme_image(apk, "theme/clock_hand_second.png", 420, 420, True)
    if has_charge:
        lock_files["advance/lock_charge_icon.png"] = render_theme_image(apk, "theme/lock_charge_icon.png", 64, 64, True)
    _put_nested_zip(outer, "lockscreen", work_dir, zip_cls, lock_files)
    modules += 1

    # 11. com.coloros.calculator
    _put_nested_zip(outer, "com.coloros.calculator", work_dir, zip_cls, {
        "assets/colors.xml": _resources_xml(
            bools=_immersive_bools(dark_surface),
            colors=_coui_app_colors(
                m,
                extra={
                    "coui_color_primary_orange": accent,
                    "coui_color_label_theme_orange": accent,
                    "coui_color_container_theme_orange": _with_alpha_hex(accent, "24"),
                },
            ),
        ),
        "res/drawable-xxhdpi/coui_window_background.9.png": solid_window_9,
    })
    modules += 1

    # 12. com.coloros.calendar (alias evolution: com.oplus.calendar / com.oneplus.calendar)
    _put_nested_zip(outer, "com.coloros.calendar", work_dir, zip_cls, {
        "assets/colors.xml": _resources_xml(
            bools=_immersive_bools(dark_surface),
            colors=_coui_app_colors(
                m,
                extra={
                    "coui_color_primary_red": _COLOROS_ERROR_HEX,
                    "coui_color_label_theme_red": accent,
                    "coui_color_container_theme_red": _with_alpha_hex(accent, "24"),
                    **_segment_colors(card, txt),
                },
            ),
        ),
        "res/drawable-xxhdpi/coui_alert_dialog_background.9.png": dialog_card_9,
    })
    modules += 1

    # 13. com.coloros.filemanager
    fm_files: dict[str, bytes] = {
        "assets/colors.xml": _resources_xml(
            bools=_immersive_bools(dark_surface),
            colors=_coui_app_colors(m, extra={**_search_colors(m), **_popup_colors(card, txt)}),
        ),
    }
    for fm_name in _FM_ICON_NAMES:
        _put_img_if_present(fm_files, apk, f"theme/fm/{fm_name}.png", f"res/drawable-xxhdpi/fm_category_{fm_name}.png", 90, 90)
    _put_nested_zip(outer, "com.coloros.filemanager", work_dir, zip_cls, fm_files)
    modules += 1

    # 14. com.coloros.note
    _put_nested_zip(outer, "com.coloros.note", work_dir, zip_cls, {
        "assets/colors.xml": _resources_xml(
            bools=_immersive_bools(dark_surface),
            colors=_coui_app_colors(
                m,
                extra={
                    "coui_color_primary_yellow": accent,
                    "coui_color_label_theme_yellow": accent,
                    "coui_color_container_theme_yellow": _with_alpha_hex(accent, "24"),
                    **_search_colors(m),
                },
            ),
        ),
        "res/drawable-xxhdpi/color_tool_tips_background.9.png": tooltip_card_9,
    })
    modules += 1

    # 15. com.coloros.weather2 (official ColorOS 16 global module; aliases: weather/oneplus.weather)
    _put_nested_zip(outer, "com.coloros.weather2", work_dir, zip_cls, {
        "assets/colors.xml": _resources_xml(
            bools=_immersive_bools(dark_surface),
            colors=_coui_app_colors(
                m,
                extra={
                    **_segment_colors(card, txt),
                    "coui_alert_dialog_background_tint": card,
                },
            ),
        ),
        "res/drawable-xxhdpi/coui_window_background.9.png": solid_window_9,
        "res/drawable-xxhdpi/color_tool_tips_background.9.png": tooltip_card_9,
    })
    modules += 1

    # 16. com.coloros.phonemanager (underlying security framework: com.coloros.safecenter)
    pm_files: dict[str, bytes] = {
        "assets/colors.xml": _resources_xml(
            bools=_immersive_bools(dark_surface),
            colors=_coui_app_colors(
                m,
                extra={
                    "coui_color_primary_green": m["dialerCallBtn"],
                    "coui_color_label_theme_green": m["dialerCallBtn"],
                    "coui_color_container_theme_green": _with_alpha_hex(m["dialerCallBtn"], "24"),
                },
            ),
        ),
    }
    _put_img_if_present(pm_files, apk, "theme/settings/security.png", "res/drawable-xxhdpi/ic_phonemanager_security.png", 96, 96)
    _put_img_if_present(pm_files, apk, "theme/settings/storage.png", "res/drawable-xxhdpi/ic_phonemanager_storage.png", 96, 96)
    _put_img_if_present(pm_files, apk, "theme/settings/battery.png", "res/drawable-xxhdpi/ic_phonemanager_battery.png", 96, 96)
    _put_nested_zip(outer, "com.coloros.phonemanager", work_dir, zip_cls, pm_files)
    modules += 1

    # 17. com.coloros.gallery3d (keep *_sliding_up white untouched for photo viewer legibility)
    gallery_files: dict[str, bytes] = {
        "assets/colors.xml": _resources_xml(
            bools=_immersive_bools(dark_surface),
            colors=_coui_app_colors(
                m,
                extra={
                    "base_toolbar_title_color": txt,
                    "base_toolbar_subtitle_color": txt2,
                    **_search_colors(m),
                    **_popup_colors(card, txt),
                },
            ),
        ),
    }
    _put_img_if_present(gallery_files, apk, "theme/gallery_card_art.webp", "res/drawable-xxhdpi/gallery_card_art.png", 360, 792)
    _put_nested_zip(outer, "com.coloros.gallery3d", work_dir, zip_cls, gallery_files)
    modules += 1

    # 18. com.oplus.battery
    batt_files: dict[str, bytes] = {
        "assets/colors.xml": _resources_xml(
            bools=_immersive_bools(dark_surface),
            integers=batt_ints,
            colors=_coui_app_colors(
                m,
                extra={
                    "coui_color_primary_green": m["dialerCallBtn"],
                    "coui_color_label_theme_green": m["dialerCallBtn"],
                    "coui_color_container_theme_green": _with_alpha_hex(m["dialerCallBtn"], "24"),
                },
            ),
        ),
    }
    _put_img_if_present(batt_files, apk, "theme/settings/battery.png", "res/drawable-xxhdpi/ic_oplus_battery.png", 96, 96)
    _put_img_if_present(batt_files, apk, "theme/lock_charge_icon.png", "res/drawable-xxhdpi/ic_oplus_charge.png", 64, 64)
    _put_nested_zip(outer, "com.oplus.battery", work_dir, zip_cls, batt_files)
    modules += 1

    # 19. com.oplus.notificationmanager
    notif_files: dict[str, bytes] = {
        "assets/colors.xml": _resources_xml(
            bools=_immersive_bools(dark_surface),
            colors=_coui_app_colors(
                m,
                extra={
                    **_segment_colors(card, txt),
                    **_dialog_colors(card, txt, txt2),
                    "coui_navigation_default_bg": card,
                    "coui_navigation_divider_color": _with_alpha_hex(txt, "1A"),
                },
            ),
        ),
    }
    _put_img_if_present(notif_files, apk, f"theme/vol/vol_noti_{vol_sfx}.png", "res/drawable-xxhdpi/ic_notification_bell.png", 84, 84)
    _put_img_if_present(notif_files, apk, "theme/status_silent.png", "res/drawable-xxhdpi/ic_notification_silent.png", 64, 64)
    _put_nested_zip(outer, "com.oplus.notificationmanager", work_dir, zip_cls, notif_files)
    modules += 1

    return modules
