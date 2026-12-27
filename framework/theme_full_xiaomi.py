"""Official Xiaomi MIUI / HyperOS (.mtz) full-theme module writer matching ThemeFullXiaomi.java."""
from __future__ import annotations

from pathlib import Path
from zipfile import ZipFile

try:
    import theme_dynamic as _td
    import theme_full as _tf
except ImportError:
    from . import theme_dynamic as _td
    from . import theme_full as _tf

WALL_W = 1440
WALL_H = 3200
PREVIEW_W = 1080
PREVIEW_H = 2400

_DAY_DIR = "res/drawable-xxhdpi/"
_NIGHT_DIR = "nightmode/res/drawable-xxhdpi/"

ANDROID_PKG_KEYS = frozenset({
    "system_neutral1_900",
    "system_neutral2_700",
    "system_neutral2_500",
    "notification_time_color",
    "notification_progress_horizontal_bg_color",
    "notification_progress_horizontal_progress_color",
})

MIUI_SETTINGS_ICONS = (
    ("wifi", "ic_wifi_settings.png"),
    ("bt", "ic_bluetooth_settings.png"),
    ("display", "ic_display_settings.png"),
    ("sound", "ic_sound_settings.png"),
    ("battery", "ic_battery_settings.png"),
    ("security", "ic_security_settings_settings.png"),
    ("storage", "ic_storage_settings.png"),
    ("about", "ic_about_settings.png"),
    ("accounts", "ic_account_settings.png"),
    ("accessibility", "ic_accessibility_settings.png"),
    ("aod", "ic_aod_settings.png"),
    ("finger_face", "ic_password_settings.png"),
    ("update", "ic_system_update_settings.png"),
    ("game", "ic_game_settings.png"),
)

MIUI_FM_ICONS = (
    ("folder", "ic_category_folder.png"),
    ("download", "ic_category_download.png"),
    ("doc", "ic_category_doc.png"),
    ("pdf", "ic_category_pdf.png"),
    ("xls", "ic_category_xls.png"),
    ("txt", "ic_category_txt.png"),
    ("local", "ic_category_local.png"),
    ("backup", "ic_category_backup.png"),
    ("recorder", "ic_category_audio.png"),
    ("screenshot", "ic_category_picture.png"),
    ("wechat", "ic_category_wechat.png"),
    ("qq", "ic_category_qq.png"),
)

MIUI_SECURITY_POWER_ICONS = (
    ("reboot", "ic_power_reboot.png"),
    ("shutdown", "ic_power_shutdown.png"),
    ("sos", "ic_power_sos.png"),
    ("update", "ic_power_update.png"),
)

MIUI_POWERKEEPER_ICONS = (
    ("reboot", "ic_powerkeeper_reboot.png"),
    ("shutdown", "ic_powerkeeper_shutdown.png"),
    ("update", "ic_powerkeeper_update.png"),
)

MIUI_PLUGIN_VOL_ICONS = (
    ("media", "ic_volume_slider_media_enabled.png"),
    ("media_mute", "ic_volume_slider_media_disabled.png"),
    ("ring", "ic_volume_slider_ring_enabled.png"),
    ("noti", "ic_volume_slider_notification_enabled.png"),
    ("clock", "ic_volume_slider_alarm_enabled.png"),
)

MIUI_SYSUI_VOL_ICONS = (
    ("media", "ic_volume_media.png"),
    ("media_mute", "ic_volume_media_mute.png"),
    ("ring", "ic_volume_ringer.png"),
    ("noti", "ic_volume_notification.png"),
    ("clock", "ic_volume_alarm.png"),
)


def _miui_values_xml(
    dark: bool,
    colors: list[tuple[str, str]],
    dimens: list[tuple[str, str]] = (),
    bools: list[tuple[str, bool]] = (),
) -> bytes:
    tpl = "DarkTemplate" if dark else "LightTemplate"
    lines = ['<?xml version="1.0" encoding="utf-8"?>', f'<MIUI_Theme_Values template="{tpl}">']
    for k, v in colors:
        pkg_attr = ' package="android"' if k in ANDROID_PKG_KEYS else ""
        lines.append(f'  <color name="{k}"{pkg_attr}>{v}</color>')
    for k, v in dimens:
        lines.append(f'  <dimen name="{k}">{v}</dimen>')
    for k, v in bools:
        lines.append(f'  <bool name="{k}">{"true" if v else "false"}</bool>')
    lines.append("</MIUI_Theme_Values>")
    return ("\n".join(lines) + "\n").encode("utf-8")


def _put_img_if_present(dst: dict[str, bytes], apk: ZipFile, src_rel: str, dst_path: str, w: int, h: int) -> None:
    if _tf._has_asset(apk, src_rel):
        dst[dst_path] = _tf.render_theme_image(apk, src_rel, w, h, True)


def _put_day_night_img(
    dst: dict[str, bytes],
    apk: ZipFile,
    day_src: str,
    night_src: str,
    dst_name: str,
    w: int,
    h: int,
) -> None:
    _put_img_if_present(dst, apk, day_src, _DAY_DIR + dst_name, w, h)
    chosen_night = night_src if _tf._has_asset(apk, night_src) else day_src
    _put_img_if_present(dst, apk, chosen_night, _NIGHT_DIR + dst_name, w, h)


def _put_both_img(dst: dict[str, bytes], apk: ZipFile, src_rel: str, dst_name: str, w: int, h: int) -> None:
    if _tf._has_asset(apk, src_rel):
        img = _tf.render_theme_image(apk, src_rel, w, h, True)
        dst[_DAY_DIR + dst_name] = img
        dst[_NIGHT_DIR + dst_name] = img


def _put_card_pair_9p(
    dst: dict[str, bytes],
    dst_name: str,
    w: int,
    h: int,
    fill_l: str,
    fill_d: str,
    border_l: str,
    border_d: str,
    rad: int,
    variant: str,
    border_w: int = 2,
    pad_x: int = 20,
    pad_y: int = 16,
) -> None:
    dst[_DAY_DIR + dst_name] = _tf._render_card_nine_patch_pair(
        w, h, fill_l, border_l, rad, variant, border_w, pad_x, pad_y,
    )[1]
    dst[_NIGHT_DIR + dst_name] = _tf._render_card_nine_patch_pair(
        w, h, fill_d, border_d, rad, variant, border_w, pad_x, pad_y,
    )[1]


def _put_clean_bar_9p(
    dst: dict[str, bytes],
    dst_name: str,
    w: int,
    h: int,
    fill_l: str,
    fill_d: str,
    div_l: str,
    div_d: str,
    bottom_bar: bool,
) -> None:
    dst[_DAY_DIR + dst_name] = _tf._render_clean_bar_pair(w, h, fill_l, div_l, bottom_bar)[1]
    dst[_NIGHT_DIR + dst_name] = _tf._render_clean_bar_pair(w, h, fill_d, div_d, bottom_bar)[1]


def _dark_accent_pair(m: dict, dark: bool) -> tuple[str, str]:
    if dark:
        return m["accentDark"], m["accentPressedDark"]
    return m["accent"], m["accentPressed"]


def _accent_fg(m: dict, dark: bool, acc: str) -> str:
    if dark and acc != m["accent"]:
        h = acc.lstrip("#")
        rgb = h[2:] if len(h) == 8 else h
        r, g, b = int(rgb[0:2], 16), int(rgb[2:4], 16), int(rgb[4:6], 16)
        lum = 0.2126 * r + 0.7152 * g + 0.0722 * b
        if lum > 155:
            return "#FF000000"
    return m["qsIconActive"]


def _miuix_shared_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    edit_bg = m["surfaceDark"] if dark else _tf._blend_hex(m["surfaceLight"], m["accentSecondary"], 0.08)
    off_bar = _tf._with_alpha_hex(text_main, "24")
    div_col = _tf._with_alpha_hex(text_main, "14")
    return [
        ("miuix_color_blue_light_primary_default", acc),
        ("miuix_color_blue_light_primary_hover", acc_p),
        ("miuix_color_blue_light_primary_pressed", acc_p),
        ("miuix_color_blue_light_secondary_default", _tf._with_alpha_hex(acc, "1A")),
        ("miuix_appcompat_action_bar_title_text_color_light", text_main),
        ("miuix_appcompat_dialog_default_bg_color_light", card_bg),
        ("miuix_appcompat_bottom_menu_bg_light", card_bg),
        ("miuix_appcompat_edit_text_bg_color_light", edit_bg),
        ("miuix_preference_primary_text_color_light", text_main),
        ("miuix_preference_secondary_text_color_light", text_dim),
        ("miuix_preference_category_text_color_light", text_dim),
        ("miuix_appcompat_sliding_button_bar_off_normal_color_light", off_bar),
        ("miuix_appcompat_sliding_btn_slider_on_normal_color_light", m["qsIconActive"]),
        ("miuix_appcompat_sliding_btn_slider_off_normal_color_light", m["surfaceCardLight"]),
        ("miuix_appcompat_button_bg_color_normal_light", off_bar),
        ("miuix_preference_first_last_divider_line_light", div_col),
        ("card_view_background_color", card_bg),
        ("card_view_checked_color", acc),
        ("card_view_value_color", text_main),
        ("miuix_appcompat_window_bg_color_light", win_bg),
    ]


def _plugin_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    acc_fg = _accent_fg(m, dark, acc)
    card_off = m["qsInactiveBgDark"] if dark else m["qsInactiveBgLight"]
    card_unavail = _tf._with_alpha_hex(card_off, "55")
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    text_unavail = _tf._with_alpha_hex(text_main, "66")
    panel_bg = _tf._with_alpha_hex(m["surfaceCardDark"] if dark else m["surfaceCardLight"], "EE")
    btn_bg = _tf._with_alpha_hex(text_main, "1A")
    icon_on = m["qsIconActive"]
    icon_off = m["qsIconInactiveDark"] if dark else m["qsIconInactiveLight"]
    icon_unavail = _tf._with_alpha_hex(icon_off, "66")
    return [
        ("qs_card_enabled_color", m["qsActiveBg"]),
        ("qs_card_cellular_color", m["dialerCallBtn"]),
        ("qs_card_disabled_color", card_off),
        ("qs_card_unavailable_color", card_unavail),
        ("qs_card_primary_text_enabled_color", icon_on),
        ("qs_card_primary_text_disabled_color", text_main),
        ("qs_card_primary_text_unavailable_color", text_unavail),
        ("qs_card_secondary_text_enabled_color", _tf._with_alpha_hex(icon_on, "D8")),
        ("qs_card_secondary_text_disabled_color", text_dim),
        ("qs_card_secondary_text_unavailable_color", text_unavail),
        ("qs_card_secondary_text_warning_color", "#FFE8A838"),
        ("qs_card_expand_indicator_color", text_dim),
        ("detail_panel_background_color", panel_bg),
        ("detail_panel_header_text_color", text_main),
        ("detail_panel_button_background_color", btn_bg),
        ("detail_panel_button_text_color", text_main),
        ("toggle_slider_progress_color", acc),
        ("toggle_slider_progress_background_color", card_off),
        ("toggle_slider_icon_color", icon_on),
        ("qs_enabled_color", m["qsActiveBg"]),
        ("qs_warning_color", acc_p),
        ("qs_disabled_color", card_off),
        ("qs_unavailable_color", card_unavail),
        ("qs_text_enabled_color", text_main),
        ("qs_text_unavailable_color", text_unavail),
        ("qs_icon_enabled_color", icon_on),
        ("qs_icon_disabled_color", icon_off),
        ("qs_icon_unavailable_color", icon_unavail),
        ("header_clock_text_color", text_main),
        ("header_date_text_color", text_dim),
        ("qs_page_indicator_dot_color", m["indicatorActive"]),
        ("customize_panel_added_primary_text_color", text_main),
        ("customize_panel_added_secondary_text_color", text_dim),
        ("customize_panel_save_button_background_color", acc),
        ("customize_panel_save_button_text_color", acc_fg),
        ("customize_panel_not_added_background_color", panel_bg),
        ("customize_panel_not_added_indicator_color", m["accentSecondary"]),
        # OS 1.0.3 live volume panel keys
        ("miui_volume_bg_color", panel_bg),
        ("miui_volume_color_accent", acc),
        ("miui_volume_color_primary", text_main),
        ("miui_volume_ringer_btn_bg_color", card_off),
        ("miui_volume_expand_background", panel_bg),
        ("miui_volume_text_color", text_main),
        # HyperOS 2/3 expanded control center & volume stream accents
        ("miui_volume_slider_bg_color", card_off),
        ("miui_volume_bg_color_expand", panel_bg),
        ("miui_volume_ringer_btn_bg_color_selected", acc),
        ("miui_volume_expand_btn_color", text_dim),
        ("miui_volume_media_color", acc),
        ("miui_volume_ring_color", m["dialerCallBtn"]),
        ("miui_volume_alarm_color", acc_p),
        ("miui_volume_notification_color", m["accentSecondary"]),
        ("control_center_qs_tile_background_active", m["qsActiveBg"]),
        ("control_center_qs_tile_background_inactive", card_off),
        ("qs_card_enabled_stroke_color", _tf._with_alpha_hex(m["accentSecondary"], "44")),
        ("toggle_slider_progress_bg_color", card_off),
    ]


def _sysui_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    acc_fg = _accent_fg(m, dark, acc)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = _tf._with_alpha_hex(m["surfaceCardDark"] if dark else m["surfaceCardLight"], "EE")
    heads_up_bg = _tf._with_alpha_hex(m["surfaceCardDark"] if dark else m["surfaceCardLight"], "F5")
    btn_bg = _tf._with_alpha_hex(text_main, "1A")
    track_bg = m["qsInactiveBgDark"] if dark else m["qsInactiveBgLight"]
    stroke_col = _tf._with_alpha_hex(m["textPrimaryDark"] if dark else m["accentSecondary"], "30")
    sb_tint = m["statusBarTintDark"] if dark else m["statusBarTintLight"]
    return [
        ("system_neutral1_900", text_main),
        ("system_neutral2_700", text_dim),
        ("notification_bg_color", card_bg),
        ("notification_action_bg_color", card_bg),
        ("notification_primary_text_color_light", text_main),
        ("notification_secondary_text_color_light", text_dim),
        ("notification_time_color", text_dim),
        ("notification_action_text_color", acc),
        ("notification_heads_up_bg_color", heads_up_bg),
        ("optimized_transparent_heads_up_notification_bg_color", heads_up_bg),
        ("notification_heads_up_bg_stroke_color", _tf._with_alpha_hex(m["accentSecondary"], "30")),
        ("notification_progress_horizontal_bg_color", track_bg),
        ("notification_progress_horizontal_progress_color", acc),
        ("hybrid_overflow_number_bg", btn_bg),
        ("qs_control_header_clock_color", text_main),
        ("qs_control_header_date_color", text_dim),
        ("qs_control_header_tiles_title_color", text_main),
        ("control_center_detail_background_color", card_bg),
        ("control_center_detail_title_text_color", text_main),
        ("control_center_detail_button_text_color", acc_fg),
        ("control_center_detail_button_background_color_n", acc),
        ("control_center_detail_item_selectable_background_color_s", acc),
        ("recent_tick_anim_color", m["dialerCallBtn"]),
        ("clickable_toast_text_color", text_main),
        # HyperOS 2/3 status bar, notification card & battery accents
        ("notification_bg_stroke_color", stroke_col),
        ("notification_divider_color", _tf._with_alpha_hex(text_main, "14")),
        ("notification_guts_bg_color", card_bg),
        ("status_bar_clock_text_color", sb_tint),
        ("status_bar_icon_color", sb_tint),
        ("keyguard_indication_text_color", m["hintColor"]),
        ("volume_slider_progress_color", acc),
        ("volume_slider_track_color", track_bg),
        ("qs_tile_active_color", m["qsActiveBg"]),
        ("qs_tile_inactive_color", track_bg),
        ("battery_meter_fill_color", acc),
        ("battery_meter_charging_color", m["dialerCallBtn"]),
    ]


def _home_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    acc_fg = _accent_fg(m, dark, acc)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    menu_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    hotseat_bg = _tf._with_alpha_hex(m["folderBgDark"] if dark else m["folderBgLight"], "CC")
    return [
        # v15 official keys (18)
        ("icon_title_text_light", m["folderTextDark"]),
        ("icon_title_text_dark", m["folderTextLight"]),
        ("icon_notification_message_bg_color", acc),
        ("icon_message_text", m["qsIconActive"]),
        ("checkWidgetDisableDrawableBackgroundColor", menu_bg),
        ("miuix_appcompat_checkbox_btn_on_foreground_color_light", m["qsIconActive"]),
        ("miuix_color_blue_light_primary_default", acc),
        ("search_bar_bg_color_light", _tf._with_alpha_hex(m["surfaceCardLight"], "D8")),
        ("search_bar_stroke_color_light", _tf._with_alpha_hex(m["accentSecondary"], "38")),
        ("search_bar_bg_color_dark", _tf._with_alpha_hex(m["surfaceCardDark"], "D8")),
        ("search_bar_stroke_color_dark", _tf._with_alpha_hex(m["textPrimaryDark"], "2A")),
        ("recent_tv_small_window_background_color", _tf._with_alpha_hex(menu_bg, "52")),
        ("recents_tv_small_window_text_color", m["textPrimaryDark"]),
        ("task_manager_no_recents_text", _tf._with_alpha_hex(text_main, "80")),
        ("recent_menu_bg_color", menu_bg),
        ("recent_tick_anim_color", m["dialerCallBtn"]),
        ("task_manager_text", m["textPrimaryDark"]),
        ("txt_memory_info_color", m["textPrimaryDark"]),
        # OS 1.0.3 live folder & indicator keys
        ("folder_2x2_background_normal_color_light", m["folderBgLight"]),
        ("folder_2x2_background_normal_color_dark", m["folderBgDark"]),
        ("folder_2x2_background_stroke_color_light", _tf._with_alpha_hex(m["accentSecondary"], "40")),
        ("folder_2x2_background_stroke_color_dark", _tf._with_alpha_hex(m["textPrimaryDark"], "33")),
        ("folder_picker_color_light", m["folderBgLight"]),
        ("folder_picker_color_dark", m["folderBgDark"]),
        ("folder_badge_color", acc),
        ("indicator_color", m["indicatorActive"]),
        # HyperOS 2/3 dock / folder / recents polish
        ("hotseat_background_color", hotseat_bg),
        ("folder_title_text_color", m["folderTextDark"] if dark else m["folderTextLight"]),
        ("folder_background_color", m["folderBgDark"] if dark else m["folderBgLight"]),
        ("page_indicator_selected_color", m["indicatorActive"]),
        ("page_indicator_normal_color", m["indicatorInactive"]),
        ("edit_mode_bottom_bar_bg_color", menu_bg),
        ("recent_clear_button_bg_color", acc),
        ("recent_clear_button_tint_color", acc_fg),
    ]


def _settings_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["settingsCardDark"] if dark else m["settingsCardLight"]
    win_bg = m["settingsBgDark"] if dark else m["settingsBgLight"]
    edit_bg = m["surfaceDark"] if dark else _tf._blend_hex(m["settingsBgLight"], m["accentSecondary"], 0.08)
    off_bar = _tf._with_alpha_hex(text_main, "24")
    div_col = _tf._with_alpha_hex(text_main, "14")
    return [
        ("miuix_preference_primary_text_color_light", text_main),
        ("miuix_preference_secondary_text_color_light", text_dim),
        ("miuix_preference_category_text_color_light", text_dim),
        ("miuix_appcompat_action_bar_title_text_color_light", text_main),
        ("miuix_color_blue_light_primary_default", acc),
        ("miuix_color_blue_light_primary_hover", acc_p),
        ("miuix_color_blue_light_primary_pressed", acc_p),
        ("miuix_color_blue_light_secondary_default", _tf._with_alpha_hex(acc, "1A")),
        ("miuix_appcompat_dialog_default_bg_color_light", card_bg),
        ("miuix_appcompat_bottom_menu_bg_light", card_bg),
        ("miuix_appcompat_edit_text_bg_color_light", edit_bg),
        ("card_view_background_color", card_bg),
        ("card_view_checked_color", acc),
        ("card_view_value_color", text_main),
        ("miuix_appcompat_sliding_button_bar_off_normal_color_light", off_bar),
        ("miuix_appcompat_sliding_button_bar_on_light", acc),
        ("miuix_appcompat_sliding_btn_slider_on_normal_color_light", m["qsIconActive"]),
        ("miuix_appcompat_sliding_btn_slider_off_normal_color_light", m["surfaceCardLight"]),
        ("miuix_appcompat_button_bg_color_normal_light", off_bar),
        ("miuix_preference_first_last_divider_line_light", div_col),
        ("miuix_preference_highlight_bg_color", _tf._with_alpha_hex(acc, "18")),
        ("settings_window_bg_color", win_bg),
        ("device_info_banner_bg_color", card_bg),
        ("device_info_title_text_color", text_main),
        ("device_info_summary_text_color", text_dim),
        ("search_bar_bg_color", edit_bg),
        ("search_bar_hint_text_color", text_dim),
    ]


def _contacts_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["dialerKeyBgDark"] if dark else m["dialerKeyBgLight"]
    dial_bg = m["dialerBgDark"] if dark else m["dialerBgLight"]
    off_bar = _tf._with_alpha_hex(text_main, "1F")
    div_col = _tf._with_alpha_hex(text_main, "14")
    return [
        ("contacts_accent_color", acc),
        ("dialer_title_text_color", text_main),
        ("dialer_item_number_color", text_main),
        ("dialer_item_letter_color", text_dim),
        ("dialer_digits_location_text_color", text_dim),
        ("dialer_menu_item_bg_color_fixed", off_bar),
        ("miuix_color_blue_light_primary_default", acc),
        ("miuix_appcompat_action_bar_title_text_color_light", text_main),
        ("miuix_appcompat_bottom_menu_bg_light", card_bg),
        ("miuix_appcompat_dialog_default_bg_color_light", card_bg),
        ("miuix_appcompat_edit_text_bg_color_light", dial_bg),
        ("miuix_appcompat_sliding_button_bar_off_normal_color_light", off_bar),
        ("miuix_appcompat_sliding_btn_slider_on_normal_color_light", m["qsIconActive"]),
        ("miuix_preference_primary_text_color_light", text_main),
        ("miuix_preference_secondary_text_color_light", text_dim),
        ("contacts_window_bg_color", dial_bg),
        ("dialer_bg_color", dial_bg),
        ("dialer_key_bg_color", card_bg),
        ("dialer_key_bg_pressed_color", _tf._with_alpha_hex(acc, "24")),
        ("dialer_call_btn_bg_color", m["dialerCallBtn"]),
        ("dialer_tab_text_selected_color", acc),
        ("dialer_tab_text_normal_color", text_dim),
        ("contacts_list_divider_color", div_col),
        ("dialer_divider_color", div_col),
    ]


def _mms_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    edit_bg = m["mmsBubbleInDark"] if dark else m["mmsBubbleInLight"]
    off_bar = _tf._with_alpha_hex(text_main, "1F")
    div_col = _tf._with_alpha_hex(text_main, "14")
    return [
        ("miuix_appcompat_action_bar_title_text_color_light", text_main),
        ("miuix_preference_primary_text_color_light", text_main),
        ("conversation_date_color", text_dim),
        ("miuix_preference_secondary_text_color_light", text_dim),
        ("miuix_color_blue_light_primary_default", acc),
        ("miuix_appcompat_bottom_menu_bg_light", card_bg),
        ("miuix_appcompat_dialog_default_bg_color_light", card_bg),
        ("miuix_appcompat_edit_text_bg_color_light", edit_bg),
        ("border_color", div_col),
        ("new_card_body_bg", _tf._with_alpha_hex(card_bg, "E6")),
        ("miuix_appcompat_sliding_button_bar_off_normal_color_light", off_bar),
        ("miuix_appcompat_sliding_btn_slider_on_normal_color_light", m["qsIconActive"]),
        ("mms_window_bg_color", win_bg),
        ("message_bubble_out_text_color", m["mmsBubbleOutText"]),
        ("message_bubble_in_text_color", text_main),
        ("conversation_title_color", text_main),
        ("conversation_snippet_color", text_dim),
        ("verification_code_bg_color", _tf._with_alpha_hex(acc, "1A")),
        ("verification_code_text_color", acc),
        ("mms_input_bg_color", edit_bg),
        ("mms_send_btn_bg_color", acc),
    ]


def _app_colors(m: dict, dark: bool, extra: list[tuple[str, str]]) -> list[tuple[str, str]]:
    return _miuix_shared_colors(m, dark) + extra


def _security_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    track_bg = m["qsInactiveBgDark"] if dark else m["qsInactiveBgLight"]
    return [
        ("notification_memory_text", text_main),
        ("notification_title_text_color", text_main),
        ("notification_memory_summary", text_dim),
        ("security_accent_color", acc),
        ("security_window_bg_color", win_bg),
        ("security_card_bg_color", card_bg),
        ("security_primary_text_color", text_main),
        ("security_secondary_text_color", text_dim),
        ("power_optimize_accent_color", m["dialerCallBtn"]),
        ("memory_progress_color", acc),
        ("memory_progress_bg_color", track_bg),
    ] + _miuix_shared_colors(m, dark)


def _incallui_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    dial_bg = m["dialerBgDark"] if dark else m["dialerBgLight"]
    key_bg = m["dialerKeyBgDark"] if dark else m["dialerKeyBgLight"]
    btn_bg = _tf._with_alpha_hex(text_main, "1A")
    return _app_colors(m, dark, [
        ("background", dial_bg),
        ("call_card_primary_text_color", text_main),
        ("call_card_secondary_text_color", text_dim),
        ("incall_window_bg_color", dial_bg),
        ("incall_call_answer_btn_color", m["dialerCallBtn"]),
        ("incall_call_reject_btn_color", "#FFD94E4E"),
        ("incall_action_btn_bg_color", btn_bg),
        ("incall_action_btn_active_bg_color", acc),
        ("incall_action_btn_text_color", text_main),
        ("incall_dialpad_key_bg_color", key_bg),
    ])


def _deskclock_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    track_bg = m["qsInactiveBgDark"] if dark else m["qsInactiveBgLight"]
    return _app_colors(m, dark, [
        ("desk_clock_background", win_bg),
        ("desk_clock_primary_text_color", text_main),
        ("desk_clock_secondary_text_color", text_dim),
        ("alarm_time_text_color", text_main),
        ("alarm_activated_color", acc),
        ("alarm_unchecked_color", text_dim),
        ("alarm_list_bg_color", card_bg),
        ("alarm_alert_bg_color", m["surfaceDark"]),
        ("timer_digit_color", acc),
        ("timer_progress_color", acc),
        ("timer_progress_bg_color", track_bg),
        ("stopwatch_lap_text_color", text_dim),
    ])


def _calculator_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    acc_fg = _accent_fg(m, dark, acc)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    key_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    op_bg = m["qsInactiveBgDark"] if dark else m["qsInactiveBgLight"]
    fn_bg = _tf._blend_hex(op_bg, m["accentSecondary"], 0.14)
    div_col = _tf._with_alpha_hex(text_main, "14")
    return _app_colors(m, dark, [
        ("calculator_window_bg_color", win_bg),
        ("calculator_display_bg_color", win_bg),
        ("calculator_expression_text_color", text_dim),
        ("calculator_result_text_color", text_main),
        ("calculator_btn_number_bg_color", key_bg),
        ("calculator_btn_number_text_color", text_main),
        ("calculator_btn_operator_bg_color", op_bg),
        ("calculator_btn_operator_text_color", acc),
        ("calculator_btn_equal_bg_color", acc),
        ("calculator_btn_equal_text_color", acc_fg),
        ("calculator_btn_function_bg_color", fn_bg),
        ("calculator_btn_function_text_color", text_main),
        ("calculator_divider_color", div_col),
    ])


def _calendar_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    acc_fg = _accent_fg(m, dark, acc)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    div_col = _tf._with_alpha_hex(text_main, "14")
    return _app_colors(m, dark, [
        ("calendar_window_bg_color", win_bg),
        ("calendar_card_bg_color", card_bg),
        ("calendar_today_bg_color", acc),
        ("calendar_today_text_color", acc_fg),
        ("calendar_selected_bg_color", _tf._with_alpha_hex(acc, "24")),
        ("calendar_selected_text_color", acc),
        ("calendar_holiday_text_color", "#FFD94E4E"),
        ("calendar_workday_text_color", m["accentSecondary"]),
        ("calendar_weekend_text_color", text_dim),
        ("calendar_event_dot_color", acc),
        ("calendar_lunar_text_color", text_dim),
        ("calendar_header_text_color", text_main),
        ("calendar_divider_color", div_col),
    ])


def _notes_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    acc_fg = _accent_fg(m, dark, acc)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    div_col = _tf._with_alpha_hex(text_main, "14")
    return _app_colors(m, dark, [
        ("notes_window_bg_color", win_bg),
        ("notes_card_bg_color", card_bg),
        ("notes_editor_bg_color", card_bg),
        ("notes_toolbar_bg_color", card_bg),
        ("notes_toolbar_icon_color", text_main),
        ("notes_title_text_color", text_main),
        ("notes_body_text_color", text_main),
        ("notes_date_text_color", text_dim),
        ("notes_accent_color", acc),
        ("notes_fab_bg_color", acc),
        ("notes_fab_icon_color", acc_fg),
        ("notes_checkbox_checked_color", acc),
        ("notes_divider_color", div_col),
    ])


def _weather_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = _tf._with_alpha_hex(m["surfaceCardDark"] if dark else m["surfaceCardLight"], "E6")
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    stroke_col = _tf._with_alpha_hex(m["textPrimaryDark"] if dark else m["accentSecondary"], "2E")
    div_col = _tf._with_alpha_hex(text_main, "14")
    return _app_colors(m, dark, [
        ("weather_window_bg_color", win_bg),
        ("weather_card_bg_color", card_bg),
        ("weather_card_stroke_color", stroke_col),
        ("weather_primary_text_color", text_main),
        ("weather_secondary_text_color", text_dim),
        ("weather_temp_text_color", text_main),
        ("weather_accent_color", acc),
        ("weather_aqi_good_color", m["dialerCallBtn"]),
        ("weather_chart_line_color", acc),
        ("weather_chart_fill_color", _tf._with_alpha_hex(acc, "28")),
        ("weather_divider_color", div_col),
    ])


def _fileexplorer_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    track_bg = m["qsInactiveBgDark"] if dark else m["qsInactiveBgLight"]
    div_col = _tf._with_alpha_hex(text_main, "14")
    return _app_colors(m, dark, [
        ("fileexplorer_window_bg_color", win_bg),
        ("fileexplorer_action_bar_bg_color", card_bg),
        ("fileexplorer_card_bg_color", card_bg),
        ("fileexplorer_primary_text_color", text_main),
        ("fileexplorer_secondary_text_color", text_dim),
        ("fileexplorer_accent_color", acc),
        ("fileexplorer_storage_progress_color", acc),
        ("fileexplorer_storage_track_color", track_bg),
        ("fileexplorer_divider_color", div_col),
    ])


def _thememanager_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    acc_fg = _accent_fg(m, dark, acc)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    div_col = _tf._with_alpha_hex(text_main, "14")
    return _app_colors(m, dark, [
        ("thememanager_window_bg_color", win_bg),
        ("thememanager_card_bg_color", card_bg),
        ("thememanager_primary_text_color", text_main),
        ("thememanager_secondary_text_color", text_dim),
        ("thememanager_accent_color", acc),
        ("thememanager_tab_selected_color", acc),
        ("thememanager_tab_normal_color", text_dim),
        ("thememanager_apply_btn_bg_color", acc),
        ("thememanager_apply_btn_text_color", acc_fg),
        ("thememanager_divider_color", div_col),
    ])


def _gallery_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    div_col = _tf._with_alpha_hex(text_main, "14")
    return _app_colors(m, dark, [
        ("gallery_window_bg_color", win_bg),
        ("gallery_card_bg_color", card_bg),
        ("gallery_action_bar_bg_color", card_bg),
        ("gallery_primary_text_color", text_main),
        ("gallery_secondary_text_color", text_dim),
        ("gallery_accent_color", acc),
        ("gallery_tab_selected_color", acc),
        ("gallery_tab_normal_color", text_dim),
        ("gallery_divider_color", div_col),
        ("gallery_photo_bg_color", m["surfaceDark"]),
    ])


def _powerkeeper_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    track_bg = m["qsInactiveBgDark"] if dark else m["qsInactiveBgLight"]
    div_col = _tf._with_alpha_hex(text_main, "14")
    return _app_colors(m, dark, [
        ("powerkeeper_window_bg_color", win_bg),
        ("powerkeeper_card_bg_color", card_bg),
        ("powerkeeper_primary_text_color", text_main),
        ("powerkeeper_secondary_text_color", text_dim),
        ("powerkeeper_accent_color", acc),
        ("powerkeeper_battery_normal_color", m["dialerCallBtn"]),
        ("powerkeeper_battery_saving_color", "#FFE8A838"),
        ("powerkeeper_battery_low_color", "#FFD94E4E"),
        ("powerkeeper_progress_track_color", track_bg),
        ("powerkeeper_divider_color", div_col),
    ])


def _xiaomi_lockscreen_xml(
    m: dict,
    has_font: bool,
    has_clock_frame: bool,
    has_lock_badge: bool,
    has_dial: bool = False,
    has_charge_icon: bool = False,
    has_unlock_indicator: bool = False,
) -> bytes:
    clock_y = int(round(2340 * m["clockYRatio"]))
    mid_y = clock_y - 24
    date_y = clock_y + 84
    c_size = m["clockSize"]
    num_gap = max(24, c_size // 4)
    variant = m["styleVariant"]
    font_attr = ' fontPath="digits.ttf"' if has_font else ""
    colon = _tf._maml_colon_nodes(540, mid_y, c_size, m["clockColor"], variant)
    frame_node = (
        f'    <Image x="540" y="{clock_y}" w="640" h="260" align="center" alignV="center" src="lock_clock_frame.png"/>\n'
        if has_clock_frame else ""
    )
    badge_node = (
        f'  <Image x="540" y="{clock_y - 178}" w="92" h="92" align="center" alignV="center" src="lock_badge.png"/>\n'
        if has_lock_badge else ""
    )
    unlock_ind_node = (
        '  <Image x="540" y="#screen_height-268" w="120" h="36" align="center" alignV="center" src="lock_unlock_indicator_white.png"/>\n'
        if has_unlock_indicator else ""
    )
    pill_rad = max(0, min(44, int(m["pillRadius"])))
    card_rad = 6 if variant == "voxel" else 36
    card_stroke = _tf._with_alpha_hex(m["pillBorder"], "66")
    track_col = _tf._with_alpha_hex(m["hintColor"], "40")
    dial_y = 310
    mode_dots = _tf._maml_mode_dots(clock_y + 392, m["accent"], m["hintColor"])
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
            f'    <Rectangle x="540" y="{clock_y + 40}" w="760" h="280" cornerRadius="{card_rad},{card_rad}" align="center" alignV="center" fillColor="{m["pillFill"]}" strokeColor="{card_stroke}" weight="2"/>\n'
            f'    <DateTime x="540" y="{clock_y - 6}" align="center" alignV="center" size="{max(96, c_size - 16)}" color="{m["clockColor"]}"{font_attr} format="HH:mm"/>\n'
            f'    <DateTime x="540" y="{clock_y + 92}" align="center" alignV="center" size="{m["dateSize"]}" color="{m["dateColor"]}" format="yyyy年M月d日 EEEE"/>\n'
        )
    charge_icon_node = (
        '    <Image x="312" y="#screen_height-354" w="44" h="44" align="center" alignV="center" src="lock_charge_icon.png"/>\n'
        if has_charge_icon else ""
    )
    charge_text_node = (
        f'    <Text x="352" y="#screen_height-354" align="left" alignV="center" size="28" color="{m["clockColor"]}" format="正在充电  %d%%" paras="#battery_level"/>\n'
        if has_charge_icon else
        f'    <Text x="540" y="#screen_height-354" align="center" alignV="center" size="28" color="{m["clockColor"]}" format="正在充电  %d%%" paras="#battery_level"/>\n'
    )
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<Lockscreen version="2" frameRate="30" displayDesktop="false" screenWidth="1080">\n'
        '  <Var name="clock_mode" expression="0"/>\n'
        '  <Var name="drawer_open" expression="0"/>\n'
        f'  <Var name="display_name" expression="\'{_tf._xml_esc(m["displayName"])}\'" type="string"/>\n'
        '  <Image x="0" y="0" w="1080" h="#screen_height" src="lock_bg.jpg"/>\n'
        '  <Group visibility="eq(#clock_mode,0)">\n'
        f"{frame_node}"
        f'    <DateTime x="{540 - num_gap}" y="{mid_y}" align="right" alignV="center" size="{c_size}" color="{m["clockColor"]}"{font_attr} format="HH"/>\n'
        f"{colon}"
        f'    <DateTime x="{540 + num_gap}" y="{mid_y}" align="left" alignV="center" size="{c_size}" color="{m["clockColor"]}"{font_attr} format="mm"/>\n'
        f'    <DateTime x="540" y="{date_y}" align="center" alignV="center" size="{m["dateSize"]}" color="{m["dateColor"]}" format="M月d日 EEEE"/>\n'
        '  </Group>\n'
        '  <Group visibility="eq(#clock_mode,1)">\n'
        f'    <DateTime x="540" y="{clock_y - 68}" align="center" alignV="center" size="184" color="{m["clockColor"]}"{font_attr} format="HH"/>\n'
        f'    <Rectangle x="540" y="{clock_y + 38}" w="180" h="6" cornerRadius="3,3" align="center" alignV="center" fillColor="{m["accent"]}"/>\n'
        f'    <DateTime x="540" y="{clock_y + 148}" align="center" alignV="center" size="184" color="{m["accent"]}"{font_attr} format="mm"/>\n'
        f'    <DateTime x="540" y="{clock_y + 282}" align="center" alignV="center" size="{m["dateSize"]}" color="{m["dateColor"]}" format="M月d日 EEEE"/>\n'
        '  </Group>\n'
        '  <Group visibility="eq(#clock_mode,2)">\n'
        f"{mode2_body}"
        '  </Group>\n'
        f"{mode_dots}"
        f'  <Button x="220" y="{clock_y - 120}" w="640" h="460">\n'
        '    <Triggers><Trigger action="up"><VariableCommand name="clock_mode" expression="(#clock_mode+1)%3"/></Trigger></Triggers>\n'
        '  </Button>\n'
        f"{badge_node}"
        f'  <Button x="470" y="{clock_y - 248}" w="140" h="140">\n'
        '    <Triggers><Trigger action="up"><VariableCommand name="drawer_open" expression="1-#drawer_open"/></Trigger></Triggers>\n'
        '  </Button>\n'
        '  <Group visibility="eq(#drawer_open,1)">\n'
        f'    <Rectangle x="540" y="#screen_height-460" w="620" h="88" cornerRadius="{pill_rad},{pill_rad}" align="center" alignV="center" fillColor="{m["pillFill"]}" strokeColor="{m["pillBorder"]}" weight="2"/>\n'
        f'    <Text x="540" y="#screen_height-460" align="center" alignV="center" size="28" color="{m["clockColor"]}" format="电量 %d%%  ·  %s" paras="#battery_level,@display_name"/>\n'
        '  </Group>\n'
        '  <Group visibility="eq(#battery_state,1)+eq(#battery_state,3)">\n'
        f'    <Rectangle x="540" y="#screen_height-340" w="560" h="108" cornerRadius="{pill_rad},{pill_rad}" align="center" alignV="center" fillColor="{m["pillFill"]}" strokeColor="{m["pillBorder"]}" weight="2"/>\n'
        f'    <Rectangle x="540" y="#screen_height-392" w="220" h="4" cornerRadius="2,2" align="center" alignV="center" fillColor="{m["accent"]}"/>\n'
        f"{charge_icon_node}"
        f"{charge_text_node}"
        f'    <Rectangle x="300" y="#screen_height-312" w="480" h="10" cornerRadius="5,5" fillColor="{track_col}"/>\n'
        f'    <Rectangle x="300" y="#screen_height-312" w="min(max(#battery_level,0),100)*4.8" h="10" cornerRadius="5,5" fillColor="{m["accent"]}"/>\n'
        '  </Group>\n'
        f"{unlock_ind_node}"
        f'  <Text x="540" y="#screen_height-220" align="center" alignV="center" size="28" color="{m["hintColor"]}" text="{_tf._xml_esc(m["unlockHint"])}"/>\n'
        '  <Unlocker name="unlocker" bounceInitSpeed="2000">\n'
        '    <StartPoint x="140" y="#screen_height-380" w="800" h="340"/>\n'
        '    <EndPoint x="140" y="#screen_height-820" w="800" h="240"/>\n'
        '  </Unlocker>\n'
        '</Lockscreen>\n'
    ).encode("utf-8")


def _xiaomi_clock_2x4_xml(m: dict, has_font: bool, has_clock_frame: bool, has_widget_dial: bool = False) -> bytes:
    c_size = max(88, m["clockSize"] - 20)
    mid_y = 160
    num_gap = max(24, c_size // 4)
    font_attr = ' fontPath="digits.ttf"' if has_font else ""
    colon = _tf._maml_colon_nodes(540, mid_y, c_size, m["clockColor"], m["styleVariant"])
    frame_node = (
        '    <Image x="540" y="180" w="640" h="260" align="center" alignV="center" src="lock_clock_frame.png"/>\n'
        if has_clock_frame else ""
    )
    if has_widget_dial:
        mode1_body = (
            '    <Image x="260" y="60" w="240" h="240" src="clock_dial_day.png"/>\n'
            '    <Image x="260" y="60" w="240" h="240" pivotX="120" pivotY="120" rotation="(#hour12*30)+(#minute*0.5)" src="clock_hand_hour.png"/>\n'
            '    <Image x="260" y="60" w="240" h="240" pivotX="120" pivotY="120" rotation="#minute*6" src="clock_hand_minute.png"/>\n'
            f'    <DateTime x="540" y="138" align="left" alignV="center" size="76" color="{m["clockColor"]}"{font_attr} format="M月d日"/>\n'
            f'    <Rectangle x="640" y="184" w="160" h="4" cornerRadius="2,2" align="center" alignV="center" fillColor="{m["accent"]}"/>\n'
            f'    <DateTime x="540" y="216" align="left" alignV="center" size="{max(28, m["dateSize"])}" color="{m["accent"]}" format="EEEE"/>\n'
        )
    else:
        mode1_body = (
            f'    <DateTime x="540" y="132" align="center" alignV="center" size="{max(84, c_size - 16)}" color="{m["clockColor"]}"{font_attr} format="HH:mm"/>\n'
            f'    <Rectangle x="540" y="192" w="140" h="4" cornerRadius="2,2" align="center" alignV="center" fillColor="{m["accent"]}"/>\n'
            f'    <DateTime x="540" y="226" align="center" alignV="center" size="{max(28, m["dateSize"])}" color="{m["accent"]}" format="M月d日 EEEE"/>\n'
        )
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<Clock version="2" frameRate="30" type="awesome" useVariableUpdater="DateTime.Minute" screenWidth="1080" resDensity="480" scaleByDensity="false">\n'
        '  <Var name="widget_mode" expression="0"/>\n'
        '  <Group visibility="eq(#widget_mode,0)">\n'
        f"{frame_node}"
        f'    <DateTime x="{540 - num_gap}" y="{mid_y}" align="right" alignV="center" size="{c_size}" color="{m["clockColor"]}"{font_attr} format="HH"/>\n'
        f"{colon}"
        f'    <DateTime x="{540 + num_gap}" y="{mid_y}" align="left" alignV="center" size="{c_size}" color="{m["clockColor"]}"{font_attr} format="mm"/>\n'
        f'    <Rectangle x="540" y="214" w="120" h="4" cornerRadius="2,2" align="center" alignV="center" fillColor="{m["accent"]}"/>\n'
        f'    <DateTime x="540" y="245" align="center" alignV="center" size="{max(24, m["dateSize"] - 4)}" color="{m["dateColor"]}" format="M月d日 EEEE"/>\n'
        '  </Group>\n'
        '  <Group visibility="eq(#widget_mode,1)">\n'
        f"{mode1_body}"
        '  </Group>\n'
        '  <Button x="140" y="20" w="800" h="300">\n'
        '    <Triggers><Trigger action="up"><VariableCommand name="widget_mode" expression="(#widget_mode+1)%2"/></Trigger></Triggers>\n'
        '  </Button>\n'
        '</Clock>\n'
    ).encode("utf-8")


def _xiaomi_clock_2x2_xml(m: dict, has_font: bool, has_dial: bool = False) -> bytes:
    variant = m["styleVariant"]
    card_rad = 6 if variant == "voxel" else 36
    card_stroke = _tf._with_alpha_hex(m["pillBorder"], "66")
    font_attr = ' fontPath="digits.ttf"' if has_font else ""
    updater = "DateTime.Second" if has_dial else "DateTime.Minute"
    card_node = (
        f'    <Rectangle x="540" y="260" w="440" h="440" cornerRadius="{card_rad},{card_rad}" align="center" alignV="center" fillColor="{m["pillFill"]}" strokeColor="{card_stroke}" weight="2"/>\n'
    )
    if has_dial:
        mode1_body = (
            '    <Image x="340" y="50" w="400" h="400" src="clock_dial_day.png"/>\n'
            '    <Image x="340" y="50" w="400" h="400" pivotX="200" pivotY="200" rotation="(#hour12*30)+(#minute*0.5)" src="clock_hand_hour.png"/>\n'
            '    <Image x="340" y="50" w="400" h="400" pivotX="200" pivotY="200" rotation="#minute*6" src="clock_hand_minute.png"/>\n'
            '    <Image x="340" y="50" w="400" h="400" pivotX="200" pivotY="200" rotation="#second*6" src="clock_hand_second.png"/>\n'
            f'    <DateTime x="540" y="486" align="center" alignV="center" size="{max(24, m["dateSize"] - 4)}" color="{m["dateColor"]}" format="M月d日 EEEE"/>\n'
        )
    else:
        mode1_body = (
            f"{card_node}"
            f'    <DateTime x="540" y="232" align="center" alignV="center" size="96" color="{m["clockColor"]}"{font_attr} format="HH:mm"/>\n'
            f'    <Rectangle x="540" y="304" w="140" h="4" cornerRadius="2,2" align="center" alignV="center" fillColor="{m["accent"]}"/>\n'
            f'    <DateTime x="540" y="352" align="center" alignV="center" size="{max(24, m["dateSize"] - 2)}" color="{m["accent"]}" format="M月d日 EEEE"/>\n'
        )
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        f'<Clock version="2" frameRate="30" type="awesome" useVariableUpdater="{updater}" screenWidth="1080" resDensity="480" scaleByDensity="false">\n'
        '  <Var name="widget_mode" expression="0"/>\n'
        '  <Group visibility="eq(#widget_mode,0)">\n'
        f"{card_node}"
        f'    <DateTime x="540" y="168" align="center" alignV="center" size="132" color="{m["clockColor"]}"{font_attr} format="HH"/>\n'
        f'    <Rectangle x="540" y="246" w="120" h="5" cornerRadius="3,3" align="center" alignV="center" fillColor="{m["accent"]}"/>\n'
        f'    <DateTime x="540" y="328" align="center" alignV="center" size="132" color="{m["accent"]}"{font_attr} format="mm"/>\n'
        f'    <DateTime x="540" y="426" align="center" alignV="center" size="{max(22, m["dateSize"] - 6)}" color="{m["dateColor"]}" format="M月d日 EEE"/>\n'
        '  </Group>\n'
        '  <Group visibility="eq(#widget_mode,1)">\n'
        f"{mode1_body}"
        '  </Group>\n'
        '  <Button x="300" y="30" w="480" h="480">\n'
        '    <Triggers><Trigger action="up"><VariableCommand name="widget_mode" expression="(#widget_mode+1)%2"/></Trigger></Triggers>\n'
        '  </Button>\n'
        '</Clock>\n'
    ).encode("utf-8")


def _new_app_module(
    outer,
    work_dir: Path,
    zip_cls,
    mod_name: str,
    m: dict,
    color_fn,
    dimens: list[tuple[str, str]] = (),
    extras_fn=None,
) -> None:
    files: dict[str, bytes] = {
        "theme_values.xml": _miui_values_xml(False, color_fn(m, False), dimens),
        "nightmode/theme_values.xml": _miui_values_xml(True, color_fn(m, True), dimens),
    }
    if extras_fn is not None:
        extras_fn(files)
    _tf._put_nested_zip(outer, mod_name, work_dir, zip_cls, files)


def write_xiaomi_full(apk: ZipFile, outer, m: dict, samples: list[bytes], work_dir: Path, zip_cls) -> int:
    modules = 0
    variant = m["styleVariant"]
    card_rad = 6 if variant == "voxel" else 28
    stroke_l = _tf._with_alpha_hex(m["accentSecondary"], "38")
    stroke_d = _tf._with_alpha_hex(m["textPrimaryDark"], "33")
    div_l = _tf._with_alpha_hex(m["textPrimaryLight"], "18")
    div_d = _tf._with_alpha_hex(m["textPrimaryDark"], "18")
    card_l = m["surfaceCardLight"]
    card_d = m["surfaceCardDark"]

    home_preview = _tf.render_full_preview(apk, samples, m, "home", PREVIEW_W, PREVIEW_H, False)
    lock_preview = _tf.render_full_preview(apk, samples, m, "lock", PREVIEW_W, PREVIEW_H, False)
    lock_bg = _tf.render_theme_image(apk, _tf.WALL_LOCK, WALL_W, WALL_H, False)
    outer.put_bytes("wallpaper/default_wallpaper.jpg", _tf.render_theme_image(apk, _tf.WALL_HOME_LIGHT, WALL_W, WALL_H, False))
    outer.put_bytes("wallpaper/default_lock_wallpaper.jpg", lock_bg)
    outer.put_bytes("preview/preview_icons_0.jpg", home_preview)
    outer.put_bytes("preview/preview_launcher_0.jpg", home_preview)
    outer.put_bytes("preview/en_US_icons_0.jpg", home_preview)
    outer.put_bytes("preview/en_US_launcher_0.jpg", home_preview)
    outer.put_bytes("preview/preview_lockscreen_0.jpg", lock_preview)

    font_bytes = _td._read_asset_bytes(apk, _td.DIGITS_FONT) if _td.has_dynamic_font(apk) else None
    has_font = bool(font_bytes)
    has_frame = _tf._has_asset(apk, "theme/lock_clock_frame.png")
    has_badge = _tf._has_asset(apk, "theme/lock_badge.png")
    has_charge_icon = _tf._has_asset(apk, "theme/lock_charge_icon.png")
    has_unlock_ind = _tf._has_asset(apk, "theme/lock_unlock_indicator_white.png")
    has_widget_dial = all(_tf._has_asset(apk, f"theme/{fn}") for fn in (
        "clock_dial_day.png", "clock_hand_hour.png", "clock_hand_minute.png",
    ))
    has_dial = has_widget_dial and _tf._has_asset(apk, "theme/clock_hand_second.png")

    # 1. miui.systemui.plugin (control center + brightness/volume sliders)
    plugin_dimens = [
        ("qs_control_brightness_corner_radius", "17.454498dp"),
        ("panel_content_corner_radius", "12.0dp"),
    ]
    plugin_bools = [
        ("expanded_status_bar_darkmode", False),
        ("battery_meter_use_legacy_drawable", False),
    ]
    plugin_files: dict[str, bytes] = {
        "theme_values.xml": _miui_values_xml(False, _plugin_colors(m, False), plugin_dimens, plugin_bools),
        "nightmode/theme_values.xml": _miui_values_xml(True, _plugin_colors(m, True), plugin_dimens, plugin_bools),
    }
    slider_rad = 4 if variant == "voxel" else 44
    _put_card_pair_9p(
        plugin_files, "toggle_slider_background.9.png", 656, 172,
        m["qsInactiveBgLight"], m["qsInactiveBgDark"], stroke_l, stroke_d, slider_rad, variant, 2, 24, 16,
    )
    _put_card_pair_9p(
        plugin_files, "miui_volume_dialog_background.9.png", 320, 148,
        _tf._with_alpha_hex(card_l, "EE"), _tf._with_alpha_hex(card_d, "EE"),
        stroke_l, stroke_d, 6 if variant == "voxel" else 36, variant, 2, 24, 18,
    )
    _put_both_img(plugin_files, apk, "theme/qs_tile_on.png", "qs_background_enabled.png", 178, 178)
    _put_day_night_img(plugin_files, apk, "theme/qs_tile_off.png", "theme/qs_tile_off_dark.png", "qs_background_disabled.png", 178, 178)
    for v_kind, dst_name in MIUI_PLUGIN_VOL_ICONS:
        _put_day_night_img(
            plugin_files, apk, f"theme/vol/vol_{v_kind}_light.png", f"theme/vol/vol_{v_kind}_dark.png", dst_name, 68, 68,
        )
    _put_both_img(plugin_files, apk, "theme/indicator_active.png", "qs_page_indicator_dot.png", 16, 16)
    _put_both_img(plugin_files, apk, "theme/indicator_inactive.png", "qs_page_indicator_dot_normal.png", 16, 16)
    _put_both_img(plugin_files, apk, "theme/seek_thumb.png", "toggle_slider_thumb.png", 48, 48)
    _put_both_img(plugin_files, apk, "theme/qs_music_tile_bg.png", "qs_music_tile_bg.png", 270, 270)
    _tf._put_nested_zip(outer, "miui.systemui.plugin", work_dir, zip_cls, plugin_files)
    modules += 1

    # 2. com.android.systemui (notifications, status bar icons, heads-up, volume icons)
    hu_rad = 6 if variant == "voxel" else 36
    sysui_files: dict[str, bytes] = {
        "theme_values.xml": _miui_values_xml(False, _sysui_colors(m, False), (), plugin_bools),
        "nightmode/theme_values.xml": _miui_values_xml(True, _sysui_colors(m, True), (), plugin_bools),
    }
    _put_card_pair_9p(
        sysui_files, "notification_heads_up_transparent_bg.9.png", 302, 142,
        _tf._with_alpha_hex(card_l, "F5"), _tf._with_alpha_hex(card_d, "F5"), stroke_l, stroke_d, hu_rad, variant, 2, 24, 18,
    )
    _put_card_pair_9p(
        sysui_files, "notification_bg_normal.9.png", 302, 142,
        _tf._with_alpha_hex(card_l, "EE"), _tf._with_alpha_hex(card_d, "EE"), stroke_l, stroke_d, hu_rad, variant, 2, 24, 18,
    )
    _put_card_pair_9p(
        sysui_files, "notification_bg_pressed.9.png", 302, 142,
        _tf._blend_hex(card_l, m["accent"], 0.12), _tf._blend_hex(card_d, m["accent"], 0.18),
        _tf._with_alpha_hex(m["accent"], "44"), _tf._with_alpha_hex(m["accent"], "55"), hu_rad, variant, 2, 24, 18,
    )
    for lvl in range(5):
        _put_both_img(sysui_files, apk, f"theme/status_signal_{lvl}.png", f"stat_sys_signal_{lvl}.png", 64, 64)
        _put_both_img(sysui_files, apk, f"theme/status_wifi_{lvl}.png", f"stat_sys_wifi_signal_{lvl}.png", 64, 64)
    _put_both_img(sysui_files, apk, "theme/status_battery_frame.png", "stat_sys_battery_bg.png", 64, 64)
    _put_both_img(sysui_files, apk, "theme/status_alarm.png", "stat_sys_alarm.png", 64, 64)
    _put_both_img(sysui_files, apk, "theme/status_silent.png", "stat_sys_ringer_silent.png", 64, 64)
    _put_both_img(sysui_files, apk, "theme/status_vibrate.png", "stat_sys_ringer_vibrate.png", 64, 64)
    for v_kind, dst_name in MIUI_SYSUI_VOL_ICONS:
        _put_day_night_img(
            sysui_files, apk, f"theme/vol/vol_{v_kind}_light.png", f"theme/vol/vol_{v_kind}_dark.png", dst_name, 68, 68,
        )
    _tf._put_nested_zip(outer, "com.android.systemui", work_dir, zip_cls, sysui_files)
    modules += 1

    # 3. com.miui.home (launcher, folders, search bar, dock, page indicator)
    home_dimens = [
        ("folder_preview_width", "45.0dp"),
        ("folder_preview_height", "45.0dp"),
        ("folder_preview_item_padding", "0.3dp"),
        ("folder_corner_radius", f"{m['folderCornerRadius']}dp"),
    ]
    sb_rad = 4 if variant == "voxel" else 42
    sb_l = _tf._render_soft_pill_pair(
        156, 126, _tf._with_alpha_hex(card_l, "D8"), _tf._with_alpha_hex(m["accentSecondary"], "40"), sb_rad,
    )[1]
    sb_d = _tf._render_soft_pill_pair(
        156, 126, _tf._with_alpha_hex(card_d, "D8"), stroke_d, sb_rad,
    )[1]
    hs_l = _tf._render_soft_pill_pair(
        240, 120, _tf._with_alpha_hex(m["folderBgLight"], "CC"), _tf._with_alpha_hex(m["accentSecondary"], "38"), sb_rad,
    )[1]
    hs_d = _tf._render_soft_pill_pair(
        240, 120, _tf._with_alpha_hex(m["folderBgDark"], "CC"), stroke_d, sb_rad,
    )[1]
    home_files: dict[str, bytes] = {
        "theme_values.xml": _miui_values_xml(False, _home_colors(m, False), home_dimens),
        "nightmode/theme_values.xml": _miui_values_xml(True, _home_colors(m, True), home_dimens),
        _DAY_DIR + "bg_search_bar_light.9.png": sb_l,
        _DAY_DIR + "bg_search_bar_dark.9.png": sb_d,
        _NIGHT_DIR + "bg_search_bar_light.9.png": sb_d,
        _NIGHT_DIR + "bg_search_bar_dark.9.png": sb_d,
        _DAY_DIR + "hotseat_background.9.png": hs_l,
        _NIGHT_DIR + "hotseat_background.9.png": hs_d,
    }
    _put_day_night_img(home_files, apk, "theme/folder_bg.png", "theme/folder_bg_dark.png", "folder_background.png", 256, 256)
    _put_both_img(home_files, apk, "theme/folder_icon_cover.png", "folder_icon_cover.png", 256, 256)
    _put_both_img(home_files, apk, "theme/dock_bar_bg.png", "hotseat_bg.png", 540, 120)
    _put_both_img(home_files, apk, "theme/indicator_active.png", "workspace_page_indicator_selected.png", 32, 32)
    _put_both_img(home_files, apk, "theme/indicator_inactive.png", "workspace_page_indicator_normal.png", 32, 32)
    _put_day_night_img(
        home_files, apk, "theme/launcher_icon_bg_frost.png", "theme/launcher_icon_folder_dark.png", "icon_background_frost.png", 168, 168,
    )
    _tf._put_nested_zip(outer, "com.miui.home", work_dir, zip_cls, home_files)
    modules += 1

    # 4. com.android.settings (miuix colors + 14 group icons + about banner + controls)
    settings_dimens = [("miuix_preference_high_light_radius", "18dp")]
    win_l = _tf._render_solid_nine_patch_pair(12, 22, m["settingsBgLight"])[1]
    win_d = _tf._render_solid_nine_patch_pair(12, 22, m["settingsBgDark"])[1]
    settings_files: dict[str, bytes] = {
        "theme_values.xml": _miui_values_xml(False, _settings_colors(m, False), settings_dimens),
        "nightmode/theme_values.xml": _miui_values_xml(True, _settings_colors(m, True), settings_dimens),
        _DAY_DIR + "miuix_appcompat_settings_window_bg_light.9.png": win_l,
        _NIGHT_DIR + "miuix_appcompat_settings_window_bg_light.9.png": win_d,
    }
    _put_card_pair_9p(
        settings_files, "miuix_appcompat_dialog_bg.9.png", 240, 140,
        m["settingsCardLight"], m["settingsCardDark"], stroke_l, stroke_d, card_rad, variant,
    )
    for src_kind, dst_name in MIUI_SETTINGS_ICONS:
        _put_both_img(settings_files, apk, f"theme/settings/{src_kind}.png", dst_name, 84, 84)
    _put_both_img(settings_files, apk, "theme/about_banner_os.png", "device_info_banner.png", 640, 422)
    _put_both_img(settings_files, apk, "theme/switch_track_on.png", "miuix_appcompat_sliding_button_bar_on_bg.png", 100, 60)
    _put_both_img(settings_files, apk, "theme/switch_track_off.png", "miuix_appcompat_sliding_button_bar_off_bg.png", 100, 60)
    _put_both_img(settings_files, apk, "theme/check_on.png", "btn_check_on.png", 64, 64)
    _put_both_img(settings_files, apk, "theme/check_off.png", "btn_check_off.png", 64, 64)
    _put_both_img(settings_files, apk, "theme/radio_on.png", "btn_radio_on.png", 64, 64)
    _put_both_img(settings_files, apk, "theme/radio_off.png", "btn_radio_off.png", 64, 64)
    _tf._put_nested_zip(outer, "com.android.settings", work_dir, zip_cls, settings_files)
    modules += 1

    # 5. com.android.contacts (keep default_theme=true because no dial_num_*.png image digits are bundled)
    contacts_bools_l = [
        ("default_theme", True),
        ("status_bar_color_enable", False),
        ("status_bar_color_white", False),
    ]
    contacts_bools_d = [
        ("default_theme", True),
        ("status_bar_color_enable", False),
        ("status_bar_color_white", True),
    ]
    call_rad = 4 if variant == "voxel" else 48
    sim_n = _tf._render_card_nine_patch_pair(
        177, 138, m["dialerCallBtn"], _tf._with_alpha_hex(m["dialerCallBtn"], "CC"), call_rad, variant, 2, 20, 16,
    )[1]
    sim_p = _tf._render_card_nine_patch_pair(
        177, 138, _tf._blend_hex(m["dialerCallBtn"], "#FF000000", 0.16),
        _tf._with_alpha_hex(m["dialerCallBtn"], "DD"), call_rad, variant, 2, 20, 16,
    )[1]
    press_rad = 4 if variant == "voxel" else 20
    contacts_files: dict[str, bytes] = {
        "theme_values.xml": _miui_values_xml(False, _contacts_colors(m, False), (), contacts_bools_l),
        "nightmode/theme_values.xml": _miui_values_xml(True, _contacts_colors(m, True), (), contacts_bools_d),
        _DAY_DIR + "btn_call_sim1_normal.9.png": sim_n,
        _DAY_DIR + "btn_call_sim1_press.9.png": sim_p,
        _NIGHT_DIR + "btn_call_sim1_normal.9.png": sim_n,
        _NIGHT_DIR + "btn_call_sim1_press.9.png": sim_p,
    }
    _put_card_pair_9p(
        contacts_files, "dialer_button_pressed.9.png", 120, 96,
        _tf._with_alpha_hex(m["accent"], "28"), _tf._with_alpha_hex(m["accent"], "38"),
        _tf._with_alpha_hex(m["accent"], "44"), _tf._with_alpha_hex(m["accent"], "55"),
        press_rad, variant, 1, 14, 12,
    )
    _put_both_img(contacts_files, apk, "theme/dial_call.png", "dialer_btn_call_normal.png", 80, 80)
    _put_both_img(contacts_files, apk, "theme/dial_call.png", "dialer_btn_call_pressed.png", 80, 80)
    _put_both_img(contacts_files, apk, "theme/dial_del.png", "dialer_digits_clear_btn_normal.png", 80, 80)
    _put_day_night_img(contacts_files, apk, "theme/dial_btn.png", "theme/dial_btn_dark.png", "dialer_button_normal.png", 120, 120)
    _put_both_img(contacts_files, apk, "theme/dial_call_fab.png", "dialer_call_fab.png", 144, 144)
    _put_both_img(contacts_files, apk, "theme/dial_call_pill.png", "btn_call_pill_normal.png", 280, 102)
    _put_both_img(contacts_files, apk, "theme/dial_call_pill_sel.png", "btn_call_pill_pressed.png", 280, 102)
    _put_both_img(contacts_files, apk, "theme/dial_key_sel.png", "dialer_key_pressed_bg.png", 180, 76)
    _put_both_img(contacts_files, apk, "theme/dial_tab_dialer_nor.png", "ic_tab_dialer_normal.png", 64, 64)
    _put_both_img(contacts_files, apk, "theme/dial_tab_dialer_sel.png", "ic_tab_dialer_selected.png", 64, 64)
    _put_both_img(contacts_files, apk, "theme/dial_tab_contact_nor.png", "ic_tab_contacts_normal.png", 64, 64)
    _put_both_img(contacts_files, apk, "theme/dial_tab_contact_sel.png", "ic_tab_contacts_selected.png", 64, 64)
    _put_both_img(contacts_files, apk, "theme/dial_tab_collect_nor.png", "ic_tab_favorite_normal.png", 64, 64)
    _put_both_img(contacts_files, apk, "theme/dial_tab_collect_sel.png", "ic_tab_favorite_selected.png", 64, 64)
    _put_both_img(contacts_files, apk, "theme/dialpad_bg.png", "dialpad_background.png", 720, 408)
    _tf._put_nested_zip(outer, "com.android.contacts", work_dir, zip_cls, contacts_files)
    modules += 1

    # 6. com.android.mms (compiled npTc bubbles + verification code icon & card)
    bub_rad = 6 if variant == "voxel" else 34
    bub_out = _tf._render_card_nine_patch_pair(
        254, 170, m["mmsBubbleOut"], _tf._with_alpha_hex(m["accentPressed"], "66"), bub_rad, variant, 2, 28, 22,
    )[1]
    bub_out_mi = _tf._render_card_nine_patch_pair(
        254, 170, _tf._blend_hex(m["mmsBubbleOut"], m["accentSecondary"], 0.18),
        _tf._with_alpha_hex(m["accentPressed"], "66"), bub_rad, variant, 2, 28, 22,
    )[1]
    bub_in_l = _tf._render_card_nine_patch_pair(
        254, 170, m["mmsBubbleInLight"], stroke_l, bub_rad, variant, 2, 28, 22,
    )[1]
    bub_in_d = _tf._render_card_nine_patch_pair(
        254, 170, m["mmsBubbleInDark"], stroke_d, bub_rad, variant, 2, 28, 22,
    )[1]
    mms_files: dict[str, bytes] = {
        "theme_values.xml": _miui_values_xml(False, _mms_colors(m, False)),
        "nightmode/theme_values.xml": _miui_values_xml(True, _mms_colors(m, True)),
        _DAY_DIR + "message_bubble_out_bg_n.9.png": bub_out,
        _DAY_DIR + "message_bubble_out_last_bg.9.png": bub_out,
        _DAY_DIR + "mi_message_bubble_out_bg_n.9.png": bub_out_mi,
        _DAY_DIR + "message_bubble_in_bg_n.9.png": bub_in_l,
        _NIGHT_DIR + "message_bubble_out_bg_n.9.png": bub_out,
        _NIGHT_DIR + "message_bubble_out_last_bg.9.png": bub_out,
        _NIGHT_DIR + "mi_message_bubble_out_bg_n.9.png": bub_out_mi,
        _NIGHT_DIR + "message_bubble_in_bg_n.9.png": bub_in_d,
    }
    _put_card_pair_9p(
        mms_files, "verification_card_bg.9.png", 260, 140,
        _tf._blend_hex(card_l, m["accent"], 0.08), _tf._blend_hex(card_d, m["accent"], 0.14),
        _tf._with_alpha_hex(m["accent"], "44"), _tf._with_alpha_hex(m["accent"], "55"), card_rad, variant,
    )
    _put_card_pair_9p(
        mms_files, "conversation_item_bg.9.png", 240, 120, card_l, card_d, stroke_l, stroke_d, card_rad, variant, 1, 18, 14,
    )
    _put_both_img(mms_files, apk, "theme/mms_empty.png", "ic_conversation_empty.png", 240, 240)
    _put_both_img(mms_files, apk, "theme/sms_verify_icon.png", "ic_verification_code.png", 84, 84)
    _put_both_img(mms_files, apk, "theme/mms_bubble_out.png", "message_bubble_out_preview.png", 178, 140)
    _put_both_img(mms_files, apk, "theme/mms_bubble_in.png", "message_bubble_in_preview.png", 178, 140)
    _tf._put_nested_zip(outer, "com.android.mms", work_dir, zip_cls, mms_files)
    modules += 1

    # 7. com.miui.securitycenter
    def _sec_extras(files: dict[str, bytes]) -> None:
        _put_card_pair_9p(files, "security_card_bg.9.png", 240, 140, card_l, card_d, stroke_l, stroke_d, card_rad, variant)
        for src_kind, dst_name in MIUI_SECURITY_POWER_ICONS:
            _put_both_img(files, apk, f"theme/power/{src_kind}.png", dst_name, 96, 96)
        _put_both_img(files, apk, "theme/settings/battery.png", "ic_security_battery.png", 84, 84)
        _put_both_img(files, apk, "theme/settings/security.png", "ic_security_shield.png", 84, 84)
        _put_both_img(files, apk, "theme/settings/storage.png", "ic_security_clean.png", 84, 84)
    _new_app_module(outer, work_dir, zip_cls, "com.miui.securitycenter", m, _security_colors, (), _sec_extras)
    modules += 1

    # 8. framework-res (system_neutral* with package="android")
    _tf._put_nested_zip(outer, "framework-res", work_dir, zip_cls, {
        "theme_values.xml": _miui_values_xml(False, [
            ("system_neutral1_900", m["textPrimaryLight"]),
            ("system_neutral2_700", m["textSecondaryLight"]),
            ("system_neutral2_500", m["textSecondaryLight"]),
        ]),
        "nightmode/theme_values.xml": _miui_values_xml(True, [
            ("system_neutral1_900", m["textPrimaryDark"]),
            ("system_neutral2_700", m["textSecondaryDark"]),
            ("system_neutral2_500", m["textSecondaryDark"]),
        ]),
    })
    modules += 1

    # 9. framework-miui-res (shared miuix_* tokens + dialog card)
    def _fw_miui_extras(files: dict[str, bytes]) -> None:
        _put_card_pair_9p(
            files, "miuix_appcompat_dialog_bg_light.9.png", 220, 140, card_l, card_d, stroke_l, stroke_d, card_rad, variant,
        )
    _new_app_module(outer, work_dir, zip_cls, "framework-miui-res", m, _miuix_shared_colors, (), _fw_miui_extras)
    modules += 1

    # 10. lockscreen (3-mode interactive MAML, live charging pill, optional unlock indicator)
    lock_files: dict[str, bytes] = {
        "advance/manifest.xml": _xiaomi_lockscreen_xml(
            m, has_font, has_frame, has_badge, has_dial, has_charge_icon, has_unlock_ind,
        ),
        "advance/lock_bg.jpg": lock_bg,
    }
    _put_img_if_present(lock_files, apk, "theme/lock_clock_frame.png", "advance/lock_clock_frame.png", 640, 260)
    _put_img_if_present(lock_files, apk, "theme/lock_badge.png", "advance/lock_badge.png", 160, 160)
    _put_img_if_present(lock_files, apk, "theme/lock_unlock_indicator_white.png", "advance/lock_unlock_indicator_white.png", 160, 48)
    for src_rel, dst_name, sz in (
        ("theme/clock_dial_day.png", "advance/clock_dial_day.png", (420, 420)),
        ("theme/clock_hand_hour.png", "advance/clock_hand_hour.png", (420, 420)),
        ("theme/clock_hand_minute.png", "advance/clock_hand_minute.png", (420, 420)),
        ("theme/clock_hand_second.png", "advance/clock_hand_second.png", (420, 420)),
        ("theme/lock_charge_icon.png", "advance/lock_charge_icon.png", (64, 64)),
    ):
        _put_img_if_present(lock_files, apk, src_rel, dst_name, sz[0], sz[1])
    if has_font and font_bytes:
        lock_files["advance/digits.ttf"] = font_bytes
    _tf._put_nested_zip(outer, "lockscreen", work_dir, zip_cls, lock_files)
    modules += 1

    # 11. clock_2x4 (dual-mode interactive widget)
    clock_files: dict[str, bytes] = {
        "advance/manifest.xml": _xiaomi_clock_2x4_xml(m, has_font, has_frame, has_widget_dial),
    }
    _put_img_if_present(clock_files, apk, "theme/lock_clock_frame.png", "advance/lock_clock_frame.png", 640, 260)
    for src_rel, dst_name in (
        ("theme/clock_dial_day.png", "advance/clock_dial_day.png"),
        ("theme/clock_hand_hour.png", "advance/clock_hand_hour.png"),
        ("theme/clock_hand_minute.png", "advance/clock_hand_minute.png"),
    ):
        _put_img_if_present(clock_files, apk, src_rel, dst_name, 240, 240)
    if has_font and font_bytes:
        clock_files["advance/digits.ttf"] = font_bytes
    _tf._put_nested_zip(outer, "clock_2x4", work_dir, zip_cls, clock_files)
    modules += 1

    # 12. clock_2x2 (compact dual-mode desktop widget)
    clock2_files: dict[str, bytes] = {
        "advance/manifest.xml": _xiaomi_clock_2x2_xml(m, has_font, has_dial),
    }
    for src_rel, dst_name in (
        ("theme/clock_dial_day.png", "advance/clock_dial_day.png"),
        ("theme/clock_hand_hour.png", "advance/clock_hand_hour.png"),
        ("theme/clock_hand_minute.png", "advance/clock_hand_minute.png"),
        ("theme/clock_hand_second.png", "advance/clock_hand_second.png"),
    ):
        _put_img_if_present(clock2_files, apk, src_rel, dst_name, 400, 400)
    if has_font and font_bytes:
        clock2_files["advance/digits.ttf"] = font_bytes
    _tf._put_nested_zip(outer, "clock_2x2", work_dir, zip_cls, clock2_files)
    modules += 1

    # 13. com.android.incallui (incoming/active call)
    incall_dimens = [
        ("incoming_avatar_diameter", "180.0dp"),
        ("call_info_name_text_size", "28.0sp"),
        ("call_info_label_number_text_size", "14.0sp"),
    ]
    def _incall_extras(files: dict[str, bytes]) -> None:
        files[_DAY_DIR + "incall_background.9.png"] = _tf._render_solid_nine_patch_pair(120, 220, m["dialerBgLight"])[1]
        files[_NIGHT_DIR + "incall_background.9.png"] = _tf._render_solid_nine_patch_pair(120, 220, m["dialerBgDark"])[1]
        end_n = _tf._render_card_nine_patch_pair(
            180, 120, "#FFD94E4E", "#CCD94E4E", 4 if variant == "voxel" else 48, variant, 2, 20, 16,
        )[1]
        end_p = _tf._render_card_nine_patch_pair(
            180, 120, _tf._blend_hex("#FFD94E4E", "#FF000000", 0.16), "#DDD94E4E",
            4 if variant == "voxel" else 48, variant, 2, 20, 16,
        )[1]
        files[_DAY_DIR + "btn_end_normal.9.png"] = end_n
        files[_NIGHT_DIR + "btn_end_normal.9.png"] = end_n
        files[_DAY_DIR + "btn_end_pressed.9.png"] = end_p
        files[_NIGHT_DIR + "btn_end_pressed.9.png"] = end_p
        _put_both_img(files, apk, "theme/dial_call.png", "btn_answer_normal.png", 96, 96)
        _put_both_img(files, apk, "theme/dial_call_fab.png", "btn_call_fab.png", 144, 144)
        _put_day_night_img(files, apk, "theme/dial_btn.png", "theme/dial_btn_dark.png", "btn_dialpad_key.png", 120, 120)
        _put_both_img(files, apk, "theme/dial_del.png", "btn_dialpad_clear.png", 80, 80)
        _put_both_img(files, apk, "theme/dial_call_pill.png", "incall_dial_pill_bg.png", 280, 102)
        _put_both_img(files, apk, "theme/dial_call_pill_sel.png", "incall_dial_pill_pressed.png", 280, 102)
    _new_app_module(outer, work_dir, zip_cls, "com.android.incallui", m, _incallui_colors, incall_dimens, _incall_extras)
    modules += 1

    # 14. com.android.deskclock (clock / alarm / stopwatch / timer)
    def _clock_extras(files: dict[str, bytes]) -> None:
        _put_card_pair_9p(files, "clock_card_bg.9.png", 220, 140, card_l, card_d, stroke_l, stroke_d, card_rad, variant)
        _put_day_night_img(files, apk, "theme/clock_dial_day.png", "theme/clock_dial_night.png", "clock_dial_bg.png", 360, 360)
        _put_both_img(files, apk, "theme/clock_hand_hour.png", "clock_hand_hour.png", 360, 360)
        _put_both_img(files, apk, "theme/clock_hand_minute.png", "clock_hand_minute.png", 360, 360)
        _put_both_img(files, apk, "theme/clock_hand_second.png", "clock_hand_second.png", 360, 360)
        _put_both_img(files, apk, "theme/clock_btn_start.png", "btn_timer_start.png", 128, 128)
        _put_both_img(files, apk, "theme/clock_btn_end.png", "btn_timer_stop.png", 128, 128)
        _put_both_img(files, apk, "theme/clock_btn_reset.png", "btn_timer_reset.png", 128, 128)
        _put_both_img(files, apk, "theme/status_alarm.png", "ic_alarm_tab.png", 64, 64)
    _new_app_module(outer, work_dir, zip_cls, "com.android.deskclock", m, _deskclock_colors, (), _clock_extras)
    modules += 1

    # 15. com.miui.calculator
    def _calc_extras(files: dict[str, bytes]) -> None:
        key_rad = 6 if variant == "voxel" else 36
        _put_card_pair_9p(files, "calculator_btn_bg.9.png", 120, 120, card_l, card_d, stroke_l, stroke_d, key_rad, variant, 2, 16, 16)
        _put_card_pair_9p(
            files, "calculator_btn_operator_bg.9.png", 120, 120,
            m["qsInactiveBgLight"], m["qsInactiveBgDark"], stroke_l, stroke_d, key_rad, variant, 2, 16, 16,
        )
        eq_bg = _tf._render_card_nine_patch_pair(
            120, 120, m["accent"], _tf._with_alpha_hex(m["accentPressed"], "AA"), key_rad, variant, 2, 16, 16,
        )[1]
        files[_DAY_DIR + "calculator_btn_equal_bg.9.png"] = eq_bg
        files[_NIGHT_DIR + "calculator_btn_equal_bg.9.png"] = eq_bg
        _put_day_night_img(files, apk, "theme/dial_btn.png", "theme/dial_btn_dark.png", "calculator_key_sprite.png", 120, 120)
        _put_both_img(files, apk, "theme/dial_del.png", "calculator_clear_icon.png", 80, 80)
    _new_app_module(outer, work_dir, zip_cls, "com.miui.calculator", m, _calculator_colors, (), _calc_extras)
    modules += 1

    # 16. com.android.calendar
    def _cal_extras(files: dict[str, bytes]) -> None:
        _put_card_pair_9p(files, "calendar_card_bg.9.png", 220, 140, card_l, card_d, stroke_l, stroke_d, card_rad, variant)
        _put_both_img(files, apk, "theme/indicator_active.png", "calendar_today_badge.png", 48, 48)
        _put_both_img(files, apk, "theme/indicator_inactive.png", "calendar_event_dot.png", 32, 32)
    _new_app_module(outer, work_dir, zip_cls, "com.android.calendar", m, _calendar_colors, (), _cal_extras)
    modules += 1

    # 17. com.miui.notes
    def _notes_extras(files: dict[str, bytes]) -> None:
        _put_card_pair_9p(files, "notes_card_bg.9.png", 240, 160, card_l, card_d, stroke_l, stroke_d, card_rad, variant)
        _put_clean_bar_9p(files, "notes_toolbar_bg.9.png", 120, 88, card_l, card_d, div_l, div_d, True)
        _put_both_img(files, apk, "theme/check_on.png", "notes_check_on.png", 64, 64)
        _put_both_img(files, apk, "theme/check_off.png", "notes_check_off.png", 64, 64)
        _put_both_img(files, apk, "theme/fm/folder.png", "notes_folder_icon.png", 84, 84)
        _put_both_img(files, apk, "theme/fm/doc.png", "notes_doc_icon.png", 84, 84)
    _new_app_module(outer, work_dir, zip_cls, "com.miui.notes", m, _notes_colors, (), _notes_extras)
    modules += 1

    # 18. com.miui.weather2
    def _weather_extras(files: dict[str, bytes]) -> None:
        _put_card_pair_9p(
            files, "weather_card_bg.9.png", 240, 160,
            _tf._with_alpha_hex(card_l, "E6"), _tf._with_alpha_hex(card_d, "E6"), stroke_l, stroke_d, card_rad, variant,
        )
        _put_clean_bar_9p(files, "weather_toolbar_bg.9.png", 120, 88, card_l, card_d, div_l, div_d, False)
        _put_both_img(files, apk, "theme/indicator_active.png", "weather_page_indicator_on.png", 24, 24)
        _put_both_img(files, apk, "theme/indicator_inactive.png", "weather_page_indicator_off.png", 24, 24)
    _new_app_module(outer, work_dir, zip_cls, "com.miui.weather2", m, _weather_colors, (), _weather_extras)
    modules += 1

    # 19. com.android.fileexplorer (top bar + card + all 12 fm/*.png category icons)
    def _fm_extras(files: dict[str, bytes]) -> None:
        _put_clean_bar_9p(files, "fileexplorer_topbar_bg.9.png", 160, 104, card_l, card_d, m["accent"], m["accent"], False)
        _put_card_pair_9p(files, "fileexplorer_card_bg.9.png", 220, 140, card_l, card_d, stroke_l, stroke_d, card_rad, variant)
        for src_kind, dst_name in MIUI_FM_ICONS:
            _put_both_img(files, apk, f"theme/fm/{src_kind}.png", dst_name, 84, 84)
    _new_app_module(outer, work_dir, zip_cls, "com.android.fileexplorer", m, _fileexplorer_colors, (), _fm_extras)
    modules += 1

    # 20. com.android.thememanager
    def _tm_extras(files: dict[str, bytes]) -> None:
        _put_card_pair_9p(files, "thememanager_card_bg.9.png", 240, 160, card_l, card_d, stroke_l, stroke_d, card_rad, variant)
        apply_btn = _tf._render_card_nine_patch_pair(
            240, 96, m["accent"], _tf._with_alpha_hex(m["accentPressed"], "AA"), 6 if variant == "voxel" else 42, variant, 2, 24, 16,
        )[1]
        files[_DAY_DIR + "thememanager_apply_btn_bg.9.png"] = apply_btn
        files[_NIGHT_DIR + "thememanager_apply_btn_bg.9.png"] = apply_btn
        _put_both_img(files, apk, "theme/about_banner_glow.png", "thememanager_banner_glow.png", 640, 442)
    _new_app_module(outer, work_dir, zip_cls, "com.android.thememanager", m, _thememanager_colors, (), _tm_extras)
    modules += 1

    # 21. com.miui.gallery
    def _gallery_extras(files: dict[str, bytes]) -> None:
        _put_card_pair_9p(files, "gallery_card_bg.9.png", 240, 160, card_l, card_d, stroke_l, stroke_d, card_rad, variant)
        _put_clean_bar_9p(files, "gallery_topbar_bg.9.png", 160, 104, card_l, card_d, div_l, div_d, False)
        _put_both_img(files, apk, "theme/check_on.png", "gallery_check_on.png", 64, 64)
        _put_both_img(files, apk, "theme/check_off.png", "gallery_check_off.png", 64, 64)
        _put_day_night_img(
            files, apk, "theme/dialog_close_light.png", "theme/dialog_close_dark.png", "gallery_dialog_close.png", 64, 64,
        )
    _new_app_module(outer, work_dir, zip_cls, "com.miui.gallery", m, _gallery_colors, (), _gallery_extras)
    modules += 1

    # 22. com.miui.powerkeeper
    def _pk_extras(files: dict[str, bytes]) -> None:
        _put_card_pair_9p(files, "powerkeeper_card_bg.9.png", 240, 160, card_l, card_d, stroke_l, stroke_d, card_rad, variant)
        _put_both_img(files, apk, "theme/settings/battery.png", "ic_powerkeeper_battery.png", 84, 84)
        _put_both_img(files, apk, "theme/lock_charge_icon.png", "ic_powerkeeper_charge.png", 64, 64)
        for src_kind, dst_name in MIUI_POWERKEEPER_ICONS:
            _put_both_img(files, apk, f"theme/power/{src_kind}.png", dst_name, 84, 84)
    _new_app_module(outer, work_dir, zip_cls, "com.miui.powerkeeper", m, _powerkeeper_colors, (), _pk_extras)
    modules += 1

    return modules
