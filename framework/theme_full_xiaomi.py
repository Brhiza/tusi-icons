"""Official Xiaomi MIUI / HyperOS (.mtz) full-theme module writer matching ThemeFullXiaomi.java."""
from __future__ import annotations

import math
from pathlib import Path
import struct
from zipfile import ZipFile
import zlib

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
    "notification_progress_horizontal_progress_color",
})

MIUI_SETTINGS_ICONS = (
    # Existing 14 group icons (84x84)
    ("theme/settings/wifi.png", "ic_wifi_settings.png", 84),
    ("theme/settings/bt.png", "ic_bluetooth_settings.png", 84),
    ("theme/settings/display.png", "ic_display_settings.png", 84),
    ("theme/settings/sound.png", "ic_sound_settings.png", 84),
    ("theme/settings/battery.png", "ic_battery_settings.png", 84),
    ("theme/settings/security.png", "ic_security_settings_settings.png", 84),
    ("theme/settings/storage.png", "ic_storage_settings.png", 84),
    ("theme/settings/about.png", "ic_about_settings.png", 84),
    ("theme/settings/accounts.png", "ic_account_settings.png", 84),
    ("theme/settings/accessibility.png", "ic_accessibility_settings.png", 84),
    ("theme/settings/aod.png", "ic_aod_settings.png", 84),
    ("theme/settings/finger_face.png", "ic_password_settings.png", 84),
    ("theme/settings/update.png", "ic_system_update_settings.png", 84),
    ("theme/settings/game.png", "ic_game_settings.png", 84),
    # Device specs ("全部参数与信息") & 84x84 secondary settings icons
    ("theme/settings/battery.png", "device_description_battery.png", 84),
    ("theme/camera_packet_icon.png", "device_description_camera.png", 84),
    ("theme/settings/fan.png", "device_description_cpu.png", 84),
    ("theme/settings/about.png", "device_description_model.png", 84),
    ("theme/settings/storage.png", "device_description_ram.png", 84),
    ("theme/settings/display.png", "device_description_resolution.png", 84),
    ("theme/settings/display.png", "device_description_screen.png", 84),
    ("theme/settings/fan.png", "ic_cooling_fan.png", 84),
    ("theme/settings/aod.png", "healthy_use_device_icon.png", 84),
    ("theme/settings/accessibility.png", "ic_accessibility_function.png", 84),
    ("theme/settings/accessibility.png", "ic_accessibility_generic.png", 84),
    ("theme/settings/bt.png", "ic_device_connection.png", 84),
    ("theme/settings/security.png", "ic_privacy_protection.png", 84),
    ("theme/settings/display.png", "ic_tablet_screen_settings.png", 84),
    # HyperOS main & extended settings icons (104x104)
    ("theme/settings/display.png", "com_android_thememanager.png", 104),
    ("theme/settings/aod.png", "dynamic_item_icon.png", 104),
    ("theme/settings/finger_face.png", "flip_lock_screen_icon_new.png", 104),
    ("theme/settings/aod.png", "ic_app_timer.png", 104),
    ("theme/settings/about.png", "ic_bugreport_settings.png", 104),
    ("theme/settings/update.png", "ic_enhanced.png", 104),
    ("theme/settings/jovi.png", "ic_hyper_ai.png", 104),
    ("theme/settings/bt.png", "ic_interconnection.png", 104),
    ("theme/settings/accessibility.png", "ic_minors_control.png", 104),
    ("theme/settings/display.png", "ic_miui_home_settings.png", 104),
    ("theme/settings/about.png", "ic_my_device.png", 104),
    ("theme/settings/sound.png", "ic_notification_center.png", 104),
    ("theme/settings/about.png", "ic_other_advanced_settings.png", 104),
    ("theme/settings/wifi.png", "ic_portable_wlan_hotspot_settings.png", 104),
    ("theme/settings/aod.png", "ic_rear_display.png", 104),
    ("theme/settings/security.png", "ic_security_center_settings.png", 104),
    ("theme/settings/wifi.png", "ic_settings_dualsim.png", 104),
    ("theme/settings/wifi.png", "ic_settings_satellite.png", 104),
    ("theme/settings/aod.png", "ic_sub_screen.png", 104),
    ("theme/settings/storage.png", "ic_system_app_settings.png", 104),
    ("theme/settings/finger_face.png", "ic_unlock_set_settings.png", 104),
    ("theme/settings/accessibility.png", "ic_user_guide.png", 104),
    ("theme/settings/accounts.png", "ic_vip_service_settings.png", 104),
    ("theme/settings/security.png", "ic_vpn.png", 104),
    ("theme/settings/accounts.png", "wallet_icon.png", 104),
    ("theme/settings/jovi.png", "xiaoai.png", 104),
    # MIX Flip outer-screen settings icons (v17, 84x84)
    ("theme/settings/display.png", "flip_application_icon_new.png", 84),
    ("theme/settings/aod.png", "flip_close_lid_icon_new.png", 84),
    ("theme/settings/sound.png", "flip_dial_icon_new.png", 84),
    ("theme/settings/wifi.png", "flip_quick_switch_icon_new.png", 84),
    ("theme/settings/display.png", "flip_wallpaper_icon_new.png", 84),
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

DIAL_NUM_KEYS = ("0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "star", "pound")
BOOT_DESC_TXT = b"240 240 24\np 1 0 part0\np 0 0 part1\n"
BOOT_CANVAS = 240
BOOT_EMBLEM_SIZE = 184
BOOT_PART_FRAMES = 8


def _miui_values_xml(
    dark: bool,
    colors: list[tuple[str, str]],
    dimens: list[tuple[str, str]] = (),
    bools: list[tuple[str, bool]] = (),
    integers: list[tuple[str, int]] = (),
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
    for k, v in integers:
        lines.append(f'  <integer name="{k}">{v}</integer>')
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


def _parse_argb_hex(hex_str: str) -> tuple[int, int, int, int]:
    h = hex_str.lstrip("#")
    if len(h) == 6:
        return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), 255)
    if len(h) == 8:
        return (int(h[2:4], 16), int(h[4:6], 16), int(h[6:8], 16), int(h[0:2], 16))
    return (36, 36, 36, 255)


def _is_dark_hex(hex_str: str) -> bool:
    r, g, b, _ = _parse_argb_hex(hex_str)
    return (0.2126 * r + 0.7152 * g + 0.0722 * b) < 110.0


def _card_contrast_text(m: dict) -> str:
    return m["textPrimaryDark"] if _is_dark_hex(m["surfaceCardLight"]) else m["textPrimaryLight"]


def _card_contrast_sub(m: dict) -> str:
    return m["textSecondaryDark"] if _is_dark_hex(m["surfaceCardLight"]) else m["textSecondaryLight"]


def _png_chunk(tag: bytes, data: bytes) -> bytes:
    crc = zlib.crc32(tag + data) & 0xFFFFFFFF
    return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)


def _encode_rgba_png(w: int, h: int, raw: bytes) -> bytes:
    ihdr = struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)
    idat = zlib.compress(raw, level=1)
    return b"\x89PNG\r\n\x1a\n" + _png_chunk(b"IHDR", ihdr) + _png_chunk(b"IDAT", idat) + _png_chunk(b"IEND", b"")


def _encode_rgb_png_sub(w: int, h: int, rgb: bytes) -> bytes:
    row_bytes = w * 3
    raw = bytearray(h * (1 + row_bytes))
    for y in range(h):
        src = y * row_bytes
        dst = y * (1 + row_bytes)
        raw[dst] = 1
        for x in range(row_bytes):
            left = rgb[src + x - 3] if x >= 3 else 0
            raw[dst + 1 + x] = (rgb[src + x] - left) & 0xFF
    ihdr = struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)
    idat = zlib.compress(bytes(raw), level=9)
    return b"\x89PNG\r\n\x1a\n" + _png_chunk(b"IHDR", ihdr) + _png_chunk(b"IDAT", idat) + _png_chunk(b"IEND", b"")


def _paeth(a: int, b: int, c: int) -> int:
    p = a + b - c
    pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
    if pa <= pb and pa <= pc:
        return a
    return b if pb <= pc else c


def _decode_png_rgba(data: bytes) -> tuple[int, int, bytearray] | None:
    if len(data) < 8 or data[:8] != b"\x89PNG\r\n\x1a\n":
        return None
    pos = 8
    w = h = color_type = 0
    idat = bytearray()
    while pos + 8 <= len(data):
        length = struct.unpack(">I", data[pos:pos + 4])[0]
        tag = data[pos + 4:pos + 8]
        pos += 8
        if pos + length + 4 > len(data):
            return None
        chunk = data[pos:pos + length]
        pos += length + 4
        if tag == b"IHDR":
            if len(chunk) != 13:
                return None
            w, h, bit_depth, color_type, comp, flt, interlace = struct.unpack(">IIBBBBB", chunk)
            if bit_depth != 8 or comp != 0 or flt != 0 or interlace != 0 or color_type not in (0, 2, 4, 6):
                return None
        elif tag == b"IDAT":
            idat.extend(chunk)
        elif tag == b"IEND":
            break
    if w <= 0 or h <= 0 or not idat:
        return None
    bpp = {0: 1, 2: 3, 4: 2, 6: 4}[color_type]
    row_bytes = w * bpp
    try:
        raw = zlib.decompress(bytes(idat))
    except zlib.error:
        return None
    if len(raw) < h * (1 + row_bytes):
        return None
    cur = bytearray(row_bytes)
    prev = bytearray(row_bytes)
    rgba = bytearray(w * h * 4)
    for y in range(h):
        base = y * (1 + row_bytes)
        ft = raw[base]
        for i in range(row_bytes):
            val = raw[base + 1 + i]
            a = cur[i - bpp] if i >= bpp else 0
            b = prev[i]
            c = prev[i - bpp] if i >= bpp else 0
            if ft == 0:
                cur[i] = val
            elif ft == 1:
                cur[i] = (val + a) & 0xFF
            elif ft == 2:
                cur[i] = (val + b) & 0xFF
            elif ft == 3:
                cur[i] = (val + ((a + b) >> 1)) & 0xFF
            elif ft == 4:
                cur[i] = (val + _paeth(a, b, c)) & 0xFF
            else:
                return None
        out_row = y * w * 4
        if color_type == 6:
            rgba[out_row:out_row + w * 4] = cur
        elif color_type == 2:
            for x in range(w):
                si, di = x * 3, out_row + x * 4
                rgba[di] = cur[si]
                rgba[di + 1] = cur[si + 1]
                rgba[di + 2] = cur[si + 2]
                rgba[di + 3] = 255
        elif color_type == 4:
            for x in range(w):
                si, di = x * 2, out_row + x * 4
                g = cur[si]
                rgba[di] = g
                rgba[di + 1] = g
                rgba[di + 2] = g
                rgba[di + 3] = cur[si + 1]
        else:
            for x in range(w):
                di = out_row + x * 4
                g = cur[x]
                rgba[di] = g
                rgba[di + 1] = g
                rgba[di + 2] = g
                rgba[di + 3] = 255
        prev[:] = cur
    return w, h, rgba


def _render_boot_frame_png(src_w: int, src_h: int, src_rgba: bytearray, alpha_mul: float, scale: float) -> bytes:
    dst_side = BOOT_EMBLEM_SIZE * scale
    inv_scale_x = src_w / dst_side
    inv_scale_y = src_h / dst_side
    half = BOOT_CANVAS * 0.5
    half_sw = src_w * 0.5
    half_sh = src_h * 0.5
    rgb = bytearray(BOOT_CANVAS * BOOT_CANVAS * 3)
    for cy in range(BOOT_CANVAS):
        sy = ((cy + 0.5) - half) * inv_scale_y + half_sh - 0.5
        if sy < -0.5 or sy > src_h - 0.5:
            continue
        y0 = max(0, min(src_h - 1, int(math.floor(sy))))
        y1 = min(src_h - 1, y0 + 1)
        fy = max(0.0, min(1.0, sy - y0))
        row_out = cy * BOOT_CANVAS * 3
        for cx in range(BOOT_CANVAS):
            sx = ((cx + 0.5) - half) * inv_scale_x + half_sw - 0.5
            if sx < -0.5 or sx > src_w - 0.5:
                continue
            x0 = max(0, min(src_w - 1, int(math.floor(sx))))
            x1 = min(src_w - 1, x0 + 1)
            fx = max(0.0, min(1.0, sx - x0))
            i00 = (y0 * src_w + x0) * 4
            i10 = (y0 * src_w + x1) * 4
            i01 = (y1 * src_w + x0) * 4
            i11 = (y1 * src_w + x1) * 4
            w00 = (1.0 - fx) * (1.0 - fy)
            w10 = fx * (1.0 - fy)
            w01 = (1.0 - fx) * fy
            w11 = fx * fy
            a00 = src_rgba[i00 + 3] / 255.0
            a10 = src_rgba[i10 + 3] / 255.0
            a01 = src_rgba[i01 + 3] / 255.0
            a11 = src_rgba[i11 + 3] / 255.0
            pr = (src_rgba[i00] * a00 * w00 + src_rgba[i10] * a10 * w10
                  + src_rgba[i01] * a01 * w01 + src_rgba[i11] * a11 * w11) * alpha_mul
            pg = (src_rgba[i00 + 1] * a00 * w00 + src_rgba[i10 + 1] * a10 * w10
                  + src_rgba[i01 + 1] * a01 * w01 + src_rgba[i11 + 1] * a11 * w11) * alpha_mul
            pb = (src_rgba[i00 + 2] * a00 * w00 + src_rgba[i10 + 2] * a10 * w10
                  + src_rgba[i01 + 2] * a01 * w01 + src_rgba[i11 + 2] * a11 * w11) * alpha_mul
            off = row_out + cx * 3
            rgb[off] = max(0, min(255, int(round(pr))))
            rgb[off + 1] = max(0, min(255, int(round(pg))))
            rgb[off + 2] = max(0, min(255, int(round(pb))))
    return _encode_rgb_png_sub(BOOT_CANVAS, BOOT_CANVAS, bytes(rgb))


def _write_bootanimation_zip(apk: ZipFile, outer, work_dir: Path, zip_cls) -> bool:
    if not _tf._has_asset(apk, "theme/boot_emblem.png"):
        return False
    decoded = _decode_png_rgba(_tf.render_theme_image(apk, "theme/boot_emblem.png", BOOT_EMBLEM_SIZE, BOOT_EMBLEM_SIZE, True))
    if decoded is None:
        return False
    src_w, src_h, src_rgba = decoded
    mod_path = work_dir / ".mod_bootanimation.zip"
    with zip_cls(mod_path, case_sensitive=False) as mz:
        if not mz.put_bytes("desc.txt", BOOT_DESC_TXT, deflate=False):
            raise ValueError("无法写入 bootanimation.zip/desc.txt")
        for i in range(BOOT_PART_FRAMES):
            t = i / float(BOOT_PART_FRAMES - 1)
            e = 1.0 - (1.0 - t) * (1.0 - t)
            frame = _render_boot_frame_png(src_w, src_h, src_rgba, 0.12 + 0.88 * e, 0.90 + 0.10 * e)
            if not mz.put_bytes(f"part0/{i:04d}.png", frame, deflate=False):
                raise ValueError(f"无法写入 bootanimation.zip/part0/{i:04d}.png")
        for i in range(BOOT_PART_FRAMES):
            p = 0.5 + 0.5 * math.cos(2.0 * math.pi * i / float(BOOT_PART_FRAMES))
            frame = _render_boot_frame_png(src_w, src_h, src_rgba, 0.72 + 0.28 * p, 0.97 + 0.03 * p)
            if not mz.put_bytes(f"part1/{i:04d}.png", frame, deflate=False):
                raise ValueError(f"无法写入 bootanimation.zip/part1/{i:04d}.png")
    if not outer.put_file("boots/bootanimation.zip", mod_path):
        raise ValueError("导出主题包超出厂商容量上限，无法写入 boots/bootanimation.zip")
    mod_path.unlink(missing_ok=True)
    return True


def _rr_alpha(px: float, py: float, x0: float, y0: float, x1: float, y1: float, r: float) -> int:
    if px < x0 or px > x1 or py < y0 or py > y1:
        return 0
    if r <= 0.0:
        return 255
    ix0, iy0, ix1, iy1 = x0 + r, y0 + r, x1 - r, y1 - r
    cx = ix0 if px < ix0 else (ix1 if px > ix1 else -1.0)
    cy = iy0 if py < iy0 else (iy1 if py > iy1 else -1.0)
    if cx < 0.0 or cy < 0.0:
        return 255
    dx, dy = px - cx, py - cy
    return 255 if (dx * dx + dy * dy <= r * r) else 0


def _render_rounded_card_png(
    w: int, h: int, fill_hex: str, border_hex: str, radius: int, variant: str, border_w: int = 2,
) -> bytes:
    fill = _parse_argb_hex(fill_hex)
    border = _parse_argb_hex(border_hex)
    hi = (min(255, int(fill[0] + (255 - fill[0]) * 0.22)),
          min(255, int(fill[1] + (255 - fill[1]) * 0.22)),
          min(255, int(fill[2] + (255 - fill[2]) * 0.22)), fill[3])
    sh = (max(0, int(fill[0] * 0.88)), max(0, int(fill[1] * 0.88)), max(0, int(fill[2] * 0.88)), fill[3])
    r = 0.0 if variant == "voxel" else float(min(radius, min(w, h) // 2))
    raw = bytearray(h * (1 + w * 4))
    for y in range(h):
        row = y * (1 + w * 4) + 1
        py = y + 0.5
        for x in range(w):
            if variant == "voxel" and radius >= 4:
                step = min(4, max(2, radius))
                in_corner = (x < step or x >= w - step) and (y < step or y >= h - step)
                a = 0 if in_corner else 255
                on_border = a > 0 and (
                    x < border_w or x >= w - border_w or y < border_w or y >= h - border_w
                    or ((x < step + border_w or x >= w - step - border_w)
                        and (y < step + border_w or y >= h - step - border_w))
                )
                on_sh = a > 0 and not on_border and y >= h - border_w - 4
                on_hi = a > 0 and not on_border and y < border_w + 2
            else:
                px = x + 0.5
                a = _rr_alpha(px, py, 0.0, 0.0, float(w), float(h), r)
                inner_a = _rr_alpha(px, py, float(border_w), float(border_w),
                                    float(w - border_w), float(h - border_w), max(0.0, r - border_w)) if border_w > 0 else a
                on_border = a > 0 and inner_a == 0
                on_sh = a > 0 and not on_border and y >= h - border_w - 2
                on_hi = a > 0 and not on_border and y < border_w + 2
            if a == 0:
                continue
            col = border if on_border else (sh if on_sh else (hi if on_hi else fill))
            off = row + x * 4
            raw[off] = col[0]
            raw[off + 1] = col[1]
            raw[off + 2] = col[2]
            raw[off + 3] = col[3]
    return _encode_rgba_png(w, h, bytes(raw))


def _render_notes_paper_dark_png(w: int, h: int, bg_hex: str, line_hex: str) -> bytes:
    bg = _parse_argb_hex(bg_hex)
    ln = _parse_argb_hex(line_hex)
    raw = bytearray(h * (1 + w * 4))
    for y in range(h):
        row = y * (1 + w * 4) + 1
        col = ln if (y > 0 and y % 36 == 0) else bg
        for x in range(w):
            off = row + x * 4
            raw[off] = col[0]
            raw[off + 1] = col[1]
            raw[off + 2] = col[2]
            raw[off + 3] = 255
    return _encode_rgba_png(w, h, bytes(raw))


def _render_qs_mark_badge_png(size: int, fill_hex: str, glyph_hex: str, is_plus: bool, variant: str) -> bytes:
    fill = _parse_argb_hex(fill_hex)
    glyph = _parse_argb_hex(glyph_hex)
    cx = size * 0.5
    cy = size * 0.5
    rad = size * 0.44
    arm = size * 0.24
    half_t = max(3.0, size * 0.055)
    is_voxel = variant == "voxel"
    pad = max(4, size // 12)
    step = max(3, size // 18)
    raw = bytearray(size * (1 + size * 4))
    for y in range(size):
        row = y * (1 + size * 4) + 1
        py = y + 0.5
        for x in range(size):
            px = x + 0.5
            if is_voxel:
                inside = (
                    pad <= x < size - pad and pad <= y < size - pad
                    and not ((x < pad + step or x >= size - pad - step) and (y < pad + step or y >= size - pad - step))
                )
            else:
                dx = px - cx
                dy = py - cy
                inside = (dx * dx + dy * dy <= rad * rad)
            if not inside:
                continue
            in_h = abs(py - cy) <= half_t and abs(px - cx) <= arm
            in_v = is_plus and abs(px - cx) <= half_t and abs(py - cy) <= arm
            col = glyph if (in_h or in_v) else fill
            off = row + x * 4
            raw[off] = col[0]
            raw[off + 1] = col[1]
            raw[off + 2] = col[2]
            raw[off + 3] = col[3]
    return _encode_rgba_png(size, size, bytes(raw))


_SIM_DIGIT_1 = ("..#..", ".##..", "..#..", "..#..", "..#..", "..#..", "#####")
_SIM_DIGIT_2 = (".###.", "#...#", "....#", "..##.", ".#...", "#....", "#####")


def _render_sim_badge_png(size: int, digit: int, fg_hex: str) -> bytes:
    fg = _parse_argb_hex(fg_hex)
    x0 = 8
    x1 = size - 8
    y0 = 5
    y1 = size - 5
    cut = 10
    bw = 3
    cell = 3
    gx0 = (size - 5 * cell) // 2
    gy0 = (size - 7 * cell) // 2 + 2
    bitmap = _SIM_DIGIT_1 if digit == 1 else _SIM_DIGIT_2
    raw = bytearray(size * (1 + size * 4))
    for y in range(size):
        row = y * (1 + size * 4) + 1
        for x in range(size):
            diag = (x - (x1 - cut)) + (y0 + cut - y)
            inside = x0 <= x < x1 and y0 <= y < y1 and diag <= cut
            if not inside:
                continue
            inner = x0 + bw <= x < x1 - bw and y0 + bw <= y < y1 - bw and diag <= cut - bw - 1
            paint = not inner
            if not paint:
                rx = x - gx0
                ry = y - gy0
                if 0 <= rx < 5 * cell and 0 <= ry < 7 * cell:
                    if bitmap[ry // cell][rx // cell] == "#":
                        paint = True
            if paint:
                off = row + x * 4
                raw[off] = fg[0]
                raw[off + 1] = fg[1]
                raw[off + 2] = fg[2]
                raw[off + 3] = fg[3]
    return _encode_rgba_png(size, size, bytes(raw))


def _miui_common_integers(dark: bool, light_bg_is_dark: bool, include_nav: bool = False) -> list[tuple[str, int]]:
    mode = 2 if (dark or light_bg_is_dark) else 1
    out: list[tuple[str, int]] = [("window_translucent_status", mode)]
    if include_nav:
        out.append(("miuix_navigator_default_color_mode", mode))
    out.extend([
        ("checkwidget_background_disable_alpha_light", 15),
        ("checkwidget_background_normal_alpha_light", 15),
        ("checkwidget_stroke_disable_alpha_light", 50),
        ("checkwidget_stroke_normal_alpha_light", 50),
    ])
    return out


def _put_surface_day_night_img(
    dst: dict[str, bytes],
    apk: ZipFile,
    day_src: str,
    night_src: str,
    dst_name: str,
    w: int,
    h: int,
    m: dict,
    fill_d: str,
    border_d: str,
    rad: int,
    variant: str,
) -> None:
    if not _tf._has_asset(apk, day_src):
        return
    day_img = _tf.render_theme_image(apk, day_src, w, h, True)
    dst[_DAY_DIR + dst_name] = day_img
    if _tf._has_asset(apk, night_src):
        dst[_NIGHT_DIR + dst_name] = _tf.render_theme_image(apk, night_src, w, h, True)
    elif _is_dark_hex(m["surfaceCardLight"]):
        dst[_NIGHT_DIR + dst_name] = day_img
    else:
        dst[_NIGHT_DIR + dst_name] = _render_rounded_card_png(w, h, fill_d, border_d, rad, variant, 2)


def _put_notes_paper_day_night_img(
    dst: dict[str, bytes], apk: ZipFile, dst_name: str, w: int, h: int, m: dict,
) -> None:
    day_src = "theme/notes_paper_bg.png"
    night_src = "theme/notes_paper_bg_dark.png"
    if not _tf._has_asset(apk, day_src):
        return
    day_img = _tf.render_theme_image(apk, day_src, w, h, True)
    dst[_DAY_DIR + dst_name] = day_img
    if _tf._has_asset(apk, night_src):
        dst[_NIGHT_DIR + dst_name] = _tf.render_theme_image(apk, night_src, w, h, True)
    elif _is_dark_hex(m["surfaceCardLight"]):
        dst[_NIGHT_DIR + dst_name] = day_img
    else:
        line_hex = _tf._blend_hex(m["surfaceCardDark"], m["textPrimaryDark"], 0.12)
        dst[_NIGHT_DIR + dst_name] = _render_notes_paper_dark_png(w, h, m["surfaceCardDark"], line_hex)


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
    slider_off_thumb = m["qsIconActive"] if _is_dark_hex(m["surfaceCardLight"]) else m["surfaceCardLight"]
    return [
        ("miuix_color_blue_light_primary_default", acc),
        ("miuix_color_blue_light_primary_hover", acc_p),
        ("miuix_color_blue_light_primary_pressed", acc_p),
        ("miuix_color_blue_light_secondary_default", _tf._with_alpha_hex(acc, "1A")),
        ("miuix_color_blue_light_level1", acc),
        ("miuix_default_color_surface_light", win_bg),
        ("miuix_default_color_on_surface_light", text_main),
        ("miuix_default_color_surface_high_light", card_bg),
        ("miuix_appcompat_action_bar_title_text_color_light", text_main),
        ("miuix_appcompat_dialog_default_bg_color_light", card_bg),
        ("miuix_appcompat_bottom_menu_bg_light", card_bg),
        ("miuix_appcompat_suspend_menu_bg_light", card_bg),
        ("miuix_appcompat_edit_text_bg_color_light", edit_bg),
        ("miuix_preference_primary_text_color_light", text_main),
        ("miuix_preference_secondary_text_color_light", text_dim),
        ("miuix_preference_category_text_color_light", text_dim),
        ("miuix_preference_card_group_background_color_light", card_bg),
        ("miuix_recyclerview_card_group_background_light", card_bg),
        ("miuix_appcompat_sliding_button_bar_off_normal_color_light", off_bar),
        ("miuix_appcompat_sliding_button_bar_on_light", acc),
        ("miuix_appcompat_sliding_btn_slider_on_normal_color_light", m["qsIconActive"]),
        ("miuix_appcompat_sliding_btn_slider_off_normal_color_light", slider_off_thumb),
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
        ("miui_volume_slider_progress_color", acc),
        ("toggle_slider_thumb_color", icon_on),
        ("qs_media_card_bg_color", panel_bg),
        ("qs_media_card_title_color", text_main),
        ("qs_media_card_subtitle_color", text_dim),
        ("qs_media_seek_progress_color", acc),
        ("qs_media_seek_track_color", card_off),
        ("miui_keyguard_pin_key_bg_color", card_off),
        # HyperOS 3/4 v17 Control Center, MiPlay & Volume official tokens
        ("qs_restrict_color", _tf._with_alpha_hex(m["qsActiveBg"], "80")),
        ("qs_icon_restrict_color", icon_on),
        ("qs_text_disabled_color", text_main),
        ("qs_detail_enabled_color", acc),
        ("qs_detail_disabled_color", card_off),
        ("qs_miui_cellular_icon_enabled_color", icon_on),
        ("qs_miui_flashlight_icon_enabled_color", icon_on),
        ("qs_power_safer_icon_enabled_color", icon_on),
        ("qs_auto_brightness_icon_enabled_color", icon_on),
        ("qs_paper_mode_icon_enabled_color", icon_on),
        ("qs_mute_icon_enabled_color", icon_on),
        ("qs_quiet_mode_icon_enabled_color", icon_on),
        ("toggle_slider_brightness_icon_color", icon_on),
        ("toggle_slider_volume_icon_color", icon_on),
        ("toggle_slider_detail_progress_color", acc),
        ("toggle_slider_detail_progress_background_color", card_off),
        ("header_qs_message_text_color", text_main),
        ("header_customize_title_text_color", text_main),
        ("header_customize_international_title_text_color", text_main),
        ("header_customize_subtitle_text_color", text_dim),
        ("customize_panel_not_added_text_color", text_main),
        ("customize_divider_color", _tf._with_alpha_hex(text_main, "1A")),
        ("external_entry_background_color", card_off),
        ("external_entry_primary_text_color", text_main),
        ("secondary_panel_background_color", panel_bg),
        ("qs_customize_entry_button_background_color", btn_bg),
        ("qs_customize_entry_button_text_color", text_main),
        ("media_player_title_text_color", text_main),
        ("media_player_artist_text_color", text_dim),
        ("media_player_empty_state_text_color", text_dim),
        ("miplay_detail_header_title_text_color", text_main),
        ("miplay_detail_header_subtitle_text_color", text_dim),
        ("miplay_detail_header_no_play_text_color", text_dim),
        ("miplay_detail_header_hint_text_color", text_dim),
        ("miplay_detail_header_action", text_main),
        ("miplay_detail_header_action_disabled", text_unavail),
        ("miplay_detail_item_primary_text_color", text_main),
        ("miplay_detail_item_selected_color", acc),
        ("miplay_detail_item_unselected_background_color", btn_bg),
        ("miplay_media_progress_bar_foreground_primary_color", acc),
        ("miplay_media_progress_bar_background_primary_color", card_off),
        ("miplay_volume_bar_primary_color", acc),
        ("miplay_volume_bar_bg_color", card_off),
        ("miplay_detail_volume_icon_color", icon_off),
        ("miui_volume_bg_color_collapse", panel_bg),
        ("miui_volume_expand_background_cc", panel_bg),
        ("miui_volume_seekbar_bg_color_cc", card_off),
        ("miui_volume_disabled_color", text_unavail),
        ("miui_volume_disabled_color_cc", text_unavail),
        ("miui_volume_expand_button_color_cc", text_dim),
        ("miui_volume_tint_light_alpha", text_dim),
        ("miui_volume_color_btn_seleted", acc),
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
    surface_card = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    surface_win = m["surfaceDark"] if dark else m["surfaceLight"]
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
        ("notification_media_bg_color", card_bg),
        ("notification_media_title_color", text_main),
        ("notification_media_subtitle_color", text_dim),
        ("notification_media_progress_color", acc),
        ("notification_media_progress_bg_color", track_bg),
        ("brightness_slider_progress_color", acc),
        ("brightness_slider_track_color", track_bg),
        ("volume_panel_bg_color", card_bg),
        ("keyguard_pin_key_text_color", text_main),
        ("keyguard_pin_dot_color", acc),
        # HyperOS 3/4 v17 status bar single-tone, modal dialog & native notification tokens
        ("dark_mode_icon_color_single_tone", m["statusBarTintLight"]),
        ("light_mode_icon_color_single_tone", m["statusBarTintDark"]),
        ("notification_primary_text_color_current", text_main),
        ("fold_notif_entrance_text_color", text_main),
        ("modal_dialog_bg_color", card_bg),
        ("modal_dialog_title", text_main),
        ("modal_dialog_message", text_main),
        ("modal_dialog_icon", text_main),
        ("miuix_default_color_on_surface_light", text_main),
        ("miuix_appcompat_dialog_default_bg_color_light", card_bg),
        ("miuix_appcompat_dialog_default_title_text_color_light", text_main),
        ("miuix_appcompat_dialog_default_message_text_color_light", text_main),
        ("miuix_appcompat_dialog_default_button_text_color_light", text_main),
        ("miuix_appcompat_dialog_default_button_bg_primary_color_normal_light", acc),
        ("miuix_appcompat_dialog_default_button_text_color_guide_normal_light", acc_fg),
        ("miuix_appcompat_button_bg_color_normal_light", btn_bg),
        ("notification_modal_ok_btn_blend_color", acc),
        ("miui_notification_modal_menu_text_color", text_main),
        ("control_center_detail_item_selectable_background_color_n", btn_bg),
        ("control_center_detail_button_background_color_p", acc_p),
        ("control_center_detail_item_title_text_color_n", text_main),
        ("control_center_detail_item_summary_text_color_n", text_dim),
        ("control_center_detail_item_title_text_color_s", acc_fg),
        ("control_center_detail_item_summary_text_color_s", _tf._with_alpha_hex(acc_fg, "CC")),
        ("notification_group_collapsed_header", text_main),
        ("system_surface_container_light", surface_card),
        ("system_surface_bright_light", surface_win),
        ("system_on_surface_light", text_main),
        ("system_surface_container_high_light", _tf._blend_hex(surface_card, text_main, 0.06)),
        ("system_surface_container_highest_light", _tf._blend_hex(surface_card, text_main, 0.10)),
        ("system_neutral1_200", _tf._with_alpha_hex(text_main, "33" if dark else "24")),
        ("system_accent1_600", acc),
        ("system_on_surface_variant_light", text_dim),
        ("system_outline_light", text_dim),
        ("primary_text_default_material_light", text_main),
        ("notification_default_color_light", text_main),
        ("materialColorPrimary", acc),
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
        ("task_manager_no_recents_text", _tf._with_alpha_hex(m["textPrimaryDark"], "99")),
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
        # HyperOS 3/4 v17 launcher tokens
        ("grid_cell_activate", _tf._with_alpha_hex(m["textPrimaryDark"], "99")),
        ("miuix_color_blue_light_level1", acc),
        ("miuix_color_white_level1", "#FFFFFFFF"),
        ("miuix_appcompat_dialog_default_checkbox_btn_on_background_color_light", acc),
        ("miuix_appcompat_dialog_default_checkbox_btn_on_foreground_color_light", m["qsIconActive"]),
    ]


def _fliphome_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, _ = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    return _app_colors(m, dark, [
        ("icon_title_text_light", m["folderTextDark"]),
        ("icon_title_text_dark", m["folderTextLight"]),
        ("icon_notification_message_bg_color", acc),
        ("icon_message_text", m["qsIconActive"]),
        ("fliphome_window_bg_color", win_bg),
        ("fliphome_card_bg_color", card_bg),
        ("fliphome_primary_text_color", text_main),
        ("fliphome_secondary_text_color", text_dim),
        ("fliphome_accent_color", acc),
        ("fliphome_indicator_active_color", m["indicatorActive"]),
        ("fliphome_indicator_inactive_color", m["indicatorInactive"]),
        ("recent_menu_bg_color", card_bg),
        ("recent_tick_anim_color", m["dialerCallBtn"]),
        ("task_manager_text", m["textPrimaryDark"]),
        ("txt_memory_info_color", m["textPrimaryDark"]),
    ])


def _settings_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["settingsCardDark"] if dark else m["settingsCardLight"]
    win_bg = m["settingsBgDark"] if dark else m["settingsBgLight"]
    edit_bg = m["surfaceDark"] if dark else _tf._blend_hex(m["settingsBgLight"], m["accentSecondary"], 0.08)
    off_bar = _tf._with_alpha_hex(text_main, "24")
    div_col = _tf._with_alpha_hex(text_main, "14")
    slider_off_thumb = m["qsIconActive"] if _is_dark_hex(m["surfaceCardLight"]) else m["surfaceCardLight"]
    return [
        ("miuix_preference_primary_text_color_light", text_main),
        ("miuix_preference_secondary_text_color_light", text_dim),
        ("miuix_preference_category_text_color_light", text_dim),
        ("miuix_appcompat_action_bar_title_text_color_light", text_main),
        ("miuix_color_blue_light_primary_default", acc),
        ("miuix_color_blue_light_primary_hover", acc_p),
        ("miuix_color_blue_light_primary_pressed", acc_p),
        ("miuix_color_blue_light_secondary_default", _tf._with_alpha_hex(acc, "1A")),
        ("miuix_color_blue_light_level1", acc),
        ("miuix_default_color_surface_light", win_bg),
        ("miuix_default_color_surface_high_light", card_bg),
        ("miuix_preference_card_group_background_color_light", card_bg),
        ("miuix_recyclerview_card_group_background_light", card_bg),
        ("miuix_bottom_sheet_default_bg_color_light", card_bg),
        ("miuix_appcompat_dialog_default_bg_color_light", card_bg),
        ("miuix_appcompat_dialog_default_title_text_color_light", text_main),
        ("miuix_appcompat_dialog_default_button_bg_primary_color_normal_light", acc),
        ("miuix_appcompat_dialog_default_checkbox_btn_on_background_color_light", acc),
        ("miuix_appcompat_bottom_menu_bg_light", card_bg),
        ("miuix_appcompat_suspend_menu_bg_light", card_bg),
        ("miuix_appcompat_action_bar_floating_mask_color", win_bg),
        ("miuix_appcompat_split_action_bar_mask_color_light", win_bg),
        ("miuix_appcompat_edit_text_bg_color_light", edit_bg),
        ("miuix_appcompat_list_text_color_normal_light", text_main),
        ("miuix_preference_right_text_color_normal_light", text_dim),
        ("my_device_info_item_summary_color", text_dim),
        ("card_view_background_color", card_bg),
        ("card_view_title_color", text_main),
        ("card_view_checked_color", acc),
        ("card_view_value_color", text_main),
        ("miuix_appcompat_sliding_button_bar_off_normal_color_light", off_bar),
        ("miuix_appcompat_sliding_button_bar_on_light", acc),
        ("miuix_appcompat_sliding_btn_slider_on_normal_color_light", m["qsIconActive"]),
        ("miuix_appcompat_sliding_btn_slider_off_normal_color_light", slider_off_thumb),
        ("miuix_appcompat_button_bg_color_normal_light", off_bar),
        ("miuix_preference_first_last_divider_line_light", div_col),
        ("miuix_preference_highlight_bg_color", _tf._with_alpha_hex(acc, "18")),
        ("navigation_bar_color", card_bg),
        ("main_page_background", win_bg),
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
    slider_off_thumb = m["qsIconActive"] if _is_dark_hex(m["surfaceCardLight"]) else m["surfaceCardLight"]
    filter_bg = _tf._with_alpha_hex(text_main, "24") if dark else card_bg
    filter_tab_bg = _tf._with_alpha_hex(text_main, "24" if dark else "0F")
    return [
        ("contacts_accent_color", acc),
        ("dialer_title_text_color", text_main),
        ("dialer_item_number_color", text_main),
        ("dialer_item_letter_color", text_dim),
        ("dialer_digits_location_text_color", text_dim),
        ("dialer_menu_item_bg_color_fixed", off_bar),
        ("miuix_color_blue_light_primary_default", acc),
        ("miuix_color_blue_light_secondary_default", _tf._with_alpha_hex(acc, "33" if dark else "1A")),
        ("miuix_color_blue_light_level1", acc),
        ("miuix_default_color_surface_light", dial_bg),
        ("miuix_default_color_on_surface_light", text_main),
        ("miuix_default_color_action_icon_tint_light", text_main),
        ("miuix_appcompat_action_bar_title_text_color_light", text_main),
        ("miuix_appcompat_bottom_menu_bg_light", card_bg),
        ("miuix_appcompat_suspend_menu_bg_light", card_bg),
        ("miuix_appcompat_dialog_default_bg_color_light", card_bg),
        ("miuix_appcompat_edit_text_bg_color_light", dial_bg),
        ("miuix_appcompat_sliding_button_bar_off_normal_color_light", off_bar),
        ("miuix_appcompat_sliding_button_bar_on_light", acc),
        ("miuix_appcompat_sliding_btn_slider_on_normal_color_light", m["qsIconActive"]),
        ("miuix_appcompat_sliding_btn_slider_off_normal_color_light", slider_off_thumb),
        ("miuix_preference_primary_text_color_light", text_main),
        ("miuix_preference_secondary_text_color_light", text_dim),
        ("miuix_preference_card_group_background_color_light", card_bg),
        ("miuix_recyclerview_card_group_background_light", card_bg),
        ("miuix_appcompat_list_text_color_normal_light", text_main),
        ("miuix_appcompat_list_secondary_text_color_normal_light", text_dim),
        ("contact_title_color", text_main),
        ("contact_detail_list_item_firstly_text_color", text_main),
        ("color_log_item_title_tv", text_main),
        ("miuix_navigator_bottom_tab_light", text_main),
        ("miuix_navigator_bottom_tab_unchecked_light", _tf._with_alpha_hex(text_main, "80" if dark else "66")),
        ("fab_white_background", card_bg),
        ("miuix_appcompat_filter_sort_view_bg_color_light", filter_bg),
        ("miuix_appcompat_filter_sort_tab_view_bg_color_light", filter_tab_bg),
        ("miuix_appcompat_filter_sort_tab_view_text_normal_light", text_main),
        ("miuix_appcompat_filter_sort_tab_view_text_selected_light", text_main),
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
    filter_bg = _tf._with_alpha_hex(text_main, "24") if dark else card_bg
    filter_tab_bg = _tf._with_alpha_hex(text_main, "24" if dark else "0F")
    return [
        ("miuix_appcompat_action_bar_title_text_color_light", text_main),
        ("miuix_preference_primary_text_color_light", text_main),
        ("conversation_date_color", text_dim),
        ("miuix_preference_secondary_text_color_light", text_dim),
        ("miuix_color_blue_light_primary_default", acc),
        ("miuix_color_blue_light_secondary_default", _tf._with_alpha_hex(acc, "1A")),
        ("miuix_color_blue_light_level1", acc),
        ("miuix_default_color_surface_light", win_bg),
        ("miuix_default_color_surface_high_light", card_bg),
        ("miuix_appcompat_bottom_menu_bg_light", card_bg),
        ("miuix_appcompat_suspend_menu_bg_light", card_bg),
        ("miuix_appcompat_action_bar_floating_mask_color", win_bg),
        ("miuix_appcompat_split_action_bar_mask_color_light", win_bg),
        ("miuix_appcompat_dialog_default_bg_color_light", card_bg),
        ("miuix_appcompat_edit_text_bg_color_light", edit_bg),
        ("miuix_preference_card_group_background_color_light", card_bg),
        ("miuix_recyclerview_card_group_background_light", card_bg),
        ("border_color", div_col),
        ("new_border_color", div_col),
        ("new_card_body_bg", _tf._with_alpha_hex(card_bg, "E6")),
        ("miuix_appcompat_sliding_button_bar_off_normal_color_light", off_bar),
        ("miuix_appcompat_sliding_button_bar_on_light", acc),
        ("miuix_appcompat_sliding_btn_slider_on_normal_color_light", m["qsIconActive"]),
        ("miuix_navigator_background_color_light", card_bg),
        ("miuix_navigator_item_color_normal_light", text_dim),
        ("miuix_navigator_item_color_pressed_light", text_dim),
        ("miuix_navigator_item_color_selected_light", acc),
        ("miuix_navigator_overlay_select_light", _tf._with_alpha_hex(acc, "26" if dark else "18")),
        ("miuix_navigator_overlay_touch_select_light", _tf._with_alpha_hex(acc, "38" if dark else "28")),
        ("miuix_appcompat_filter_sort_view_bg_color_light", filter_bg),
        ("miuix_appcompat_filter_sort_tab_view_bg_color_light", filter_tab_bg),
        ("miuix_appcompat_filter_sort_tab_view_text_normal_light", text_main),
        ("miuix_appcompat_filter_sort_tab_view_text_selected_light", text_main),
        ("fab_bg_color", acc),
        ("message_bubble_in_bg_n", edit_bg),
        ("verfication_card_bottom_button_bg", _tf._with_alpha_hex(acc, "1A")),
        ("mms_window_bg_color", win_bg),
        ("message_bubble_out_text_color", m["mmsBubbleOutText"]),
        ("message_bubble_in_text_color", text_main),
        ("conversation_title_color", text_main),
        ("conversation_snippet_color", text_dim),
        ("verification_code_bg_color", _tf._with_alpha_hex(acc, "1A")),
        ("verification_code_text_color", acc),
        ("recent_recipient_text_bg_color", card_bg),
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
        ("incall_avatar_bg_color", key_bg),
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


def _soundrecorder_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    track_bg = m["qsInactiveBgDark"] if dark else m["qsInactiveBgLight"]
    div_col = _tf._with_alpha_hex(text_main, "14")
    return _app_colors(m, dark, [
        ("soundrecorder_window_bg_color", win_bg),
        ("soundrecorder_card_bg_color", card_bg),
        ("soundrecorder_primary_text_color", text_main),
        ("soundrecorder_secondary_text_color", text_dim),
        ("soundrecorder_timer_text_color", text_main),
        ("soundrecorder_wave_color", acc),
        ("soundrecorder_wave_inactive_color", track_bg),
        ("soundrecorder_record_btn_color", "#FFD94E4E"),
        ("soundrecorder_accent_color", acc),
        ("soundrecorder_divider_color", div_col),
    ])


def _player_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    track_bg = m["qsInactiveBgDark"] if dark else m["qsInactiveBgLight"]
    div_col = _tf._with_alpha_hex(text_main, "14")
    return _app_colors(m, dark, [
        ("player_window_bg_color", win_bg),
        ("player_card_bg_color", card_bg),
        ("player_mini_bar_bg_color", card_bg),
        ("player_title_text_color", text_main),
        ("player_subtitle_text_color", text_dim),
        ("player_lyric_active_color", acc),
        ("player_lyric_normal_color", text_dim),
        ("player_seek_progress_color", acc),
        ("player_seek_track_color", track_bg),
        ("player_divider_color", div_col),
    ])


def _browser_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    track_bg = m["qsInactiveBgDark"] if dark else m["qsInactiveBgLight"]
    div_col = _tf._with_alpha_hex(text_main, "14")
    return _app_colors(m, dark, [
        ("browser_window_bg_color", win_bg),
        ("browser_toolbar_bg_color", card_bg),
        ("browser_url_bar_bg_color", track_bg),
        ("browser_url_text_color", text_main),
        ("browser_hint_text_color", text_dim),
        ("browser_tab_selected_color", acc),
        ("browser_tab_normal_color", text_dim),
        ("browser_progress_color", acc),
        ("browser_progress_track_color", track_bg),
        ("browser_divider_color", div_col),
    ])


def _compass_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    div_col = _tf._with_alpha_hex(text_main, "14")
    return _app_colors(m, dark, [
        ("compass_window_bg_color", win_bg),
        ("compass_card_bg_color", card_bg),
        ("compass_degree_text_color", text_main),
        ("compass_direction_text_color", text_dim),
        ("compass_north_accent_color", acc),
        ("compass_scale_color", text_dim),
        ("compass_divider_color", div_col),
    ])


def _installer_colors(m: dict, dark: bool) -> list[tuple[str, str]]:
    acc, acc_p = _dark_accent_pair(m, dark)
    acc_fg = _accent_fg(m, dark, acc)
    text_main = m["textPrimaryDark"] if dark else m["textPrimaryLight"]
    text_dim = m["textSecondaryDark"] if dark else m["textSecondaryLight"]
    card_bg = m["surfaceCardDark"] if dark else m["surfaceCardLight"]
    win_bg = m["surfaceDark"] if dark else m["surfaceLight"]
    track_bg = m["qsInactiveBgDark"] if dark else m["qsInactiveBgLight"]
    div_col = _tf._with_alpha_hex(text_main, "14")
    return _app_colors(m, dark, [
        ("installer_window_bg_color", win_bg),
        ("installer_card_bg_color", card_bg),
        ("installer_title_text_color", text_main),
        ("installer_summary_text_color", text_dim),
        ("installer_accent_color", acc),
        ("installer_btn_bg_color", acc),
        ("installer_btn_text_color", acc_fg),
        ("installer_warning_color", "#FFE8A838"),
        ("installer_progress_color", acc),
        ("installer_progress_track_color", track_bg),
        ("installer_divider_color", div_col),
    ])


def _xiaomi_aod_xml(m: dict, has_font: bool) -> bytes:
    font_attr = ' fontPath="digits.ttf"' if has_font else ""
    aod_time = _tf._blend_hex("#FF8E95A0", m["accent"], 0.18)
    aod_dim = _tf._blend_hex("#FF626872", m["accent"], 0.12)
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<Aod version="2" frameRate="1" screenWidth="1080" useVariableUpdater="DateTime.Minute">\n'
        '  <Rectangle x="0" y="0" w="1080" h="#screen_height" fillColor="#FF000000"/>\n'
        '  <Group y="(#minute%3-1)*8">\n'
        '    <Image x="540" y="520" w="216" h="216" align="center" alignV="center" src="aod_emblem.png"/>\n'
        f'    <DateTime x="540" y="760" align="center" alignV="center" size="136" color="{aod_time}"{font_attr} format="HH:mm"/>\n'
        f'    <DateTime x="540" y="852" align="center" alignV="center" size="34" color="{aod_dim}" format="M月d日 EEEE"/>\n'
        f'    <Text x="540" y="924" align="center" alignV="center" size="26" color="{aod_dim}" format="电量 %d%%" paras="#battery_level"/>\n'
        '  </Group>\n'
        '</Aod>\n'
    ).encode("utf-8")


def _xiaomi_clock_1x2_xml(m: dict, has_font: bool) -> bytes:
    card_rad = 6 if m["styleVariant"] == "voxel" else 36
    card_stroke = _tf._with_alpha_hex(m["pillBorder"], "66")
    font_attr = ' fontPath="digits.ttf"' if has_font else ""
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<Clock version="2" frameRate="30" type="awesome" useVariableUpdater="DateTime.Minute" screenWidth="1080" resDensity="480" scaleByDensity="false">\n'
        '  <Var name="widget_mode" expression="0"/>\n'
        '  <Group visibility="eq(#widget_mode,0)">\n'
        f'    <Rectangle x="540" y="130" w="520" h="160" cornerRadius="{card_rad},{card_rad}" align="center" alignV="center" fillColor="{m["pillFill"]}" strokeColor="{card_stroke}" weight="2"/>\n'
        f'    <DateTime x="454" y="130" align="center" alignV="center" size="86" color="{m["clockColor"]}"{font_attr} format="HH:mm"/>\n'
        f'    <Rectangle x="596" y="130" w="4" h="74" cornerRadius="2,2" align="center" alignV="center" visibility="ge(#hour24,6)*lt(#hour24,18)" fillColor="{m["accent"]}"/>\n'
        f'    <Rectangle x="596" y="130" w="4" h="74" cornerRadius="2,2" align="center" alignV="center" visibility="lt(#hour24,6)+ge(#hour24,18)" fillColor="{m["accentSecondary"]}"/>\n'
        f'    <DateTime x="626" y="112" align="left" alignV="center" size="30" color="{m["dateColor"]}" format="M/d"/>\n'
        f'    <DateTime x="626" y="150" align="left" alignV="center" size="26" color="{m["accent"]}" format="EEE"/>\n'
        '  </Group>\n'
        '  <Group visibility="eq(#widget_mode,1)">\n'
        f'    <Rectangle x="540" y="130" w="420" h="160" cornerRadius="{card_rad},{card_rad}" align="center" alignV="center" fillColor="{m["pillFill"]}" strokeColor="{card_stroke}" weight="2"/>\n'
        f'    <DateTime x="540" y="106" align="center" alignV="center" size="80" color="{m["clockColor"]}"{font_attr} format="HH:mm"/>\n'
        f'    <Rectangle x="540" y="152" w="100" h="4" cornerRadius="2,2" align="center" alignV="center" fillColor="{m["accent"]}"/>\n'
        f'    <DateTime x="540" y="178" align="center" alignV="center" size="24" color="{m["dateColor"]}" format="M月d日 EEEE"/>\n'
        '  </Group>\n'
        '  <Button x="280" y="40" w="520" h="180">\n'
        '    <Triggers><Trigger action="up"><VariableCommand name="widget_mode" expression="(#widget_mode+1)%2"/></Trigger></Triggers>\n'
        '  </Button>\n'
        '</Clock>\n'
    ).encode("utf-8")


def _xiaomi_lockscreen_xml(
    m: dict,
    has_font: bool,
    has_clock_frame: bool,
    has_lock_badge: bool,
    has_dial: bool = False,
    has_charge_icon: bool = False,
    has_unlock_indicator: bool = False,
    has_dial_night: bool = False,
    has_music_card: bool = False,
    has_fp_icon: bool = False,
    has_fp_ring: bool = False,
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
        dial_bg_nodes = (
            f'    <Image x="330" y="{dial_y}" w="420" h="420" visibility="ge(#hour24,6)*lt(#hour24,18)" src="clock_dial_day.png"/>\n'
            f'    <Image x="330" y="{dial_y}" w="420" h="420" visibility="lt(#hour24,6)+ge(#hour24,18)" src="clock_dial_night.png"/>\n'
            if has_dial_night else
            f'    <Image x="330" y="{dial_y}" w="420" h="420" src="clock_dial_day.png"/>\n'
        )
        mode2_body = (
            dial_bg_nodes +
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
    if has_music_card:
        card_txt = _card_contrast_text(m)
        card_sub = _card_contrast_sub(m)
        drawer_body = (
            '    <Image x="540" y="#screen_height-550" w="480" h="240" align="center" alignV="center" src="widget_music_card.png"/>\n'
            f'    <Text x="734" y="#screen_height-574" align="right" alignV="center" size="40" color="{card_txt}" format="电量 %d%%" paras="#battery_level"/>\n'
            f'    <Rectangle x="674" y="#screen_height-534" w="120" h="4" cornerRadius="2,2" align="center" alignV="center" fillColor="{m["accent"]}"/>\n'
            f'    <Text x="734" y="#screen_height-502" align="right" alignV="center" size="26" color="{card_sub}" format="%s" paras="@display_name"/>\n'
        )
    else:
        drawer_body = (
            f'    <Rectangle x="540" y="#screen_height-460" w="620" h="88" cornerRadius="{pill_rad},{pill_rad}" align="center" alignV="center" fillColor="{m["pillFill"]}" strokeColor="{m["pillBorder"]}" weight="2"/>\n'
            f'    <Text x="540" y="#screen_height-460" align="center" alignV="center" size="28" color="{m["clockColor"]}" format="电量 %d%%  ·  %s" paras="#battery_level,@display_name"/>\n'
        )
    charge_icon_node = (
        '    <Image x="312" y="#screen_height-354" w="44" h="44" align="center" alignV="center" src="lock_charge_icon.png">\n'
        '      <AlphaAnimation><Alpha a="255" time="0"/><Alpha a="150" time="1200"/><Alpha a="255" time="2400"/></AlphaAnimation>\n'
        '    </Image>\n'
        if has_charge_icon else ""
    )
    fp_ring_node = (
        '  <Image x="540" y="#screen_height-124" w="108" h="108" align="center" alignV="center" src="fp_ring.png"/>\n'
        if has_fp_ring else ""
    )
    fp_icon_node = (
        '  <Image x="540" y="#screen_height-124" w="72" h="72" align="center" alignV="center" src="fp_icon.png"/>\n'
        if has_fp_icon else ""
    )
    charge_text_node = (
        f'    <Text x="352" y="#screen_height-354" align="left" alignV="center" size="28" color="{m["clockColor"]}" format="正在充电  %d%%" paras="#battery_level"/>\n'
        if has_charge_icon else
        f'    <Text x="540" y="#screen_height-354" align="center" alignV="center" size="28" color="{m["clockColor"]}" format="正在充电  %d%%" paras="#battery_level"/>\n'
    )
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<Lockscreen version="2" frameRate="60" displayDesktop="false" screenWidth="1080">\n'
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
        f"{drawer_body}"
        '  </Group>\n'
        '  <Group visibility="eq(#battery_state,1)+eq(#battery_state,3)">\n'
        f'    <Rectangle x="540" y="#screen_height-340" w="560" h="108" cornerRadius="{pill_rad},{pill_rad}" align="center" alignV="center" fillColor="{m["pillFill"]}" strokeColor="{m["pillBorder"]}" weight="2"/>\n'
        f'    <Rectangle x="540" y="#screen_height-392" w="220" h="4" cornerRadius="2,2" align="center" alignV="center" fillColor="{m["accent"]}">\n'
        '      <AlphaAnimation><Alpha a="255" time="0"/><Alpha a="110" time="1200"/><Alpha a="255" time="2400"/></AlphaAnimation>\n'
        '    </Rectangle>\n'
        f"{charge_icon_node}"
        f"{charge_text_node}"
        f'    <Rectangle x="300" y="#screen_height-312" w="480" h="10" cornerRadius="5,5" fillColor="{track_col}"/>\n'
        f'    <Rectangle x="300" y="#screen_height-312" w="min(max(#battery_level,0),100)*4.8" h="10" cornerRadius="5,5" fillColor="{m["accent"]}"/>\n'
        '  </Group>\n'
        f"{unlock_ind_node}"
        f'  <Text x="540" y="#screen_height-220" align="center" alignV="center" size="28" color="{m["hintColor"]}" text="{_tf._xml_esc(m["unlockHint"])}"/>\n'
        f"{fp_ring_node}"
        f"{fp_icon_node}"
        '  <Unlocker name="unlocker" bounceInitSpeed="2000">\n'
        '    <StartPoint x="140" y="#screen_height-380" w="800" h="340"/>\n'
        '    <EndPoint x="140" y="#screen_height-820" w="800" h="240"/>\n'
        '  </Unlocker>\n'
        '</Lockscreen>\n'
    ).encode("utf-8")


def _xiaomi_clock_2x4_xml(
    m: dict,
    has_font: bool,
    has_clock_frame: bool,
    has_widget_dial: bool = False,
    has_dial_night: bool = False,
    has_calendar_card: bool = False,
) -> bytes:
    c_size = max(88, m["clockSize"] - 20)
    mid_y = 160
    num_gap = max(24, c_size // 4)
    font_attr = ' fontPath="digits.ttf"' if has_font else ""
    colon = _tf._maml_colon_nodes(540, mid_y, c_size, m["clockColor"], m["styleVariant"])
    frame_node = (
        '    <Image x="540" y="180" w="640" h="260" align="center" alignV="center" src="lock_clock_frame.png"/>\n'
        if has_clock_frame else ""
    )
    card_txt = _card_contrast_text(m)
    if has_widget_dial:
        dial_bg_nodes = (
            '    <Image x="250" y="60" w="240" h="240" visibility="ge(#hour24,6)*lt(#hour24,18)" src="clock_dial_day.png"/>\n'
            '    <Image x="250" y="60" w="240" h="240" visibility="lt(#hour24,6)+ge(#hour24,18)" src="clock_dial_night.png"/>\n'
            if has_dial_night else
            '    <Image x="250" y="60" w="240" h="240" src="clock_dial_day.png"/>\n'
        )
        right_panel = (
            '    <Image x="526" y="100" w="320" h="160" src="widget_calendar_card.png"/>\n'
            f'    <DateTime x="686" y="158" align="center" alignV="center" size="60" color="{card_txt}"{font_attr} format="M月d日"/>\n'
            f'    <Rectangle x="686" y="198" w="120" h="4" cornerRadius="2,2" align="center" alignV="center" fillColor="{m["accent"]}"/>\n'
            f'    <DateTime x="686" y="226" align="center" alignV="center" size="{max(26, m["dateSize"] - 2)}" color="{m["accent"]}" format="EEEE"/>\n'
            if has_calendar_card else
            f'    <DateTime x="540" y="138" align="left" alignV="center" size="76" color="{m["clockColor"]}"{font_attr} format="M月d日"/>\n'
            f'    <Rectangle x="640" y="184" w="160" h="4" cornerRadius="2,2" align="center" alignV="center" fillColor="{m["accent"]}"/>\n'
            f'    <DateTime x="540" y="216" align="left" alignV="center" size="{max(28, m["dateSize"])}" color="{m["accent"]}" format="EEEE"/>\n'
        )
        mode1_body = (
            dial_bg_nodes +
            '    <Image x="250" y="60" w="240" h="240" pivotX="120" pivotY="120" rotation="(#hour12*30)+(#minute*0.5)" src="clock_hand_hour.png"/>\n'
            '    <Image x="250" y="60" w="240" h="240" pivotX="120" pivotY="120" rotation="#minute*6" src="clock_hand_minute.png"/>\n'
            + right_panel
        )
    elif has_calendar_card:
        mode1_body = (
            '    <Image x="540" y="176" w="480" h="240" align="center" alignV="center" src="widget_calendar_card.png"/>\n'
            f'    <DateTime x="540" y="150" align="center" alignV="center" size="{max(80, c_size - 20)}" color="{card_txt}"{font_attr} format="HH:mm"/>\n'
            f'    <Rectangle x="540" y="206" w="140" h="4" cornerRadius="2,2" align="center" alignV="center" fillColor="{m["accent"]}"/>\n'
            f'    <DateTime x="540" y="238" align="center" alignV="center" size="{max(26, m["dateSize"] - 2)}" color="{m["accent"]}" format="M月d日 EEEE"/>\n'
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


def _xiaomi_clock_2x2_xml(m: dict, has_font: bool, has_dial: bool = False, has_dial_night: bool = False) -> bytes:
    variant = m["styleVariant"]
    card_rad = 6 if variant == "voxel" else 36
    card_stroke = _tf._with_alpha_hex(m["pillBorder"], "66")
    font_attr = ' fontPath="digits.ttf"' if has_font else ""
    updater = "DateTime.Second" if has_dial else "DateTime.Minute"
    card_node = (
        f'    <Rectangle x="540" y="260" w="440" h="440" cornerRadius="{card_rad},{card_rad}" align="center" alignV="center" fillColor="{m["pillFill"]}" strokeColor="{card_stroke}" weight="2"/>\n'
    )
    if has_dial:
        dial_bg_nodes = (
            '    <Image x="340" y="50" w="400" h="400" visibility="ge(#hour24,6)*lt(#hour24,18)" src="clock_dial_day.png"/>\n'
            '    <Image x="340" y="50" w="400" h="400" visibility="lt(#hour24,6)+ge(#hour24,18)" src="clock_dial_night.png"/>\n'
            if has_dial_night else
            '    <Image x="340" y="50" w="400" h="400" src="clock_dial_day.png"/>\n'
        )
        mode1_body = (
            dial_bg_nodes +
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
        f'    <Rectangle x="540" y="246" w="120" h="5" cornerRadius="3,3" align="center" alignV="center" visibility="ge(#hour24,6)*lt(#hour24,18)" fillColor="{m["accent"]}"/>\n'
        f'    <Rectangle x="540" y="246" w="120" h="5" cornerRadius="3,3" align="center" alignV="center" visibility="lt(#hour24,6)+ge(#hour24,18)" fillColor="{m["accentSecondary"]}"/>\n'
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
    has_dial_night = _tf._has_asset(apk, "theme/clock_dial_night.png")
    has_music_card = _tf._has_asset(apk, "theme/widget_music_card.png")
    has_calendar_card = _tf._has_asset(apk, "theme/widget_calendar_card.png")
    has_aod_emblem = _tf._has_asset(apk, "theme/aod_emblem.png")
    has_fp_icon = _tf._has_asset(apk, "theme/fp_icon.png")
    has_fp_ring = _tf._has_asset(apk, "theme/fp_ring.png")
    has_dial_nums_light = all(_tf._has_asset(apk, f"theme/dial_num_{k}.png") for k in DIAL_NUM_KEYS)
    has_dial_nums_dark = all(_tf._has_asset(apk, f"theme/dial_num_dark_{k}.png") for k in DIAL_NUM_KEYS)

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
    hu_rad = 6 if variant == "voxel" else 36
    _put_card_pair_9p(
        plugin_files, "toggle_slider_background.9.png", 656, 172,
        m["qsInactiveBgLight"], m["qsInactiveBgDark"], stroke_l, stroke_d, slider_rad, variant, 2, 24, 16,
    )
    _put_card_pair_9p(
        plugin_files, "toggle_slider_progress.9.png", 656, 172,
        m["accent"], m["accentDark"],
        _tf._with_alpha_hex(m["accentPressed"], "88"), _tf._with_alpha_hex(m["accentPressedDark"], "88"),
        slider_rad, variant, 2, 24, 16,
    )
    _put_card_pair_9p(
        plugin_files, "toggle_slider_media_bg.9.png", 540, 112,
        m["qsInactiveBgLight"], m["qsInactiveBgDark"], stroke_l, stroke_d, slider_rad, variant, 2, 20, 14,
    )
    _put_card_pair_9p(
        plugin_files, "toggle_slider_media_progress.9.png", 540, 112,
        m["accent"], m["accentDark"],
        _tf._with_alpha_hex(m["accentPressed"], "88"), _tf._with_alpha_hex(m["accentPressedDark"], "88"),
        slider_rad, variant, 2, 20, 14,
    )
    _put_card_pair_9p(
        plugin_files, "miui_volume_dialog_background.9.png", 320, 148,
        _tf._with_alpha_hex(card_l, "EE"), _tf._with_alpha_hex(card_d, "EE"),
        stroke_l, stroke_d, hu_rad, variant, 2, 24, 18,
    )
    _put_card_pair_9p(
        plugin_files, "miui_volume_expand_background.9.png", 320, 260,
        _tf._with_alpha_hex(card_l, "EE"), _tf._with_alpha_hex(card_d, "EE"),
        stroke_l, stroke_d, card_rad, variant, 2, 24, 20,
    )
    _put_card_pair_9p(
        plugin_files, "miui_volume_slider_bg.9.png", 120, 280,
        m["qsInactiveBgLight"], m["qsInactiveBgDark"], stroke_l, stroke_d, slider_rad, variant, 2, 16, 20,
    )
    _put_card_pair_9p(
        plugin_files, "detail_panel_background.9.png", 300, 200,
        _tf._with_alpha_hex(card_l, "EE"), _tf._with_alpha_hex(card_d, "EE"),
        stroke_l, stroke_d, hu_rad, variant, 2, 24, 20,
    )
    _put_card_pair_9p(
        plugin_files, "qs_media_card_bg.9.png", 360, 160,
        _tf._with_alpha_hex(card_l, "EE"), _tf._with_alpha_hex(card_d, "EE"),
        stroke_l, stroke_d, hu_rad, variant, 2, 24, 18,
    )
    qs_on_border = _tf._with_alpha_hex(m["accentSecondary"], "44")
    _put_card_pair_9p(
        plugin_files, "qs_card_background_enabled.9.png", 212, 212,
        m["qsActiveBg"], m["qsActiveBg"], qs_on_border, qs_on_border, card_rad, variant, 2, 20, 16,
    )
    _put_card_pair_9p(
        plugin_files, "qs_card_background_disabled.9.png", 212, 212,
        m["qsInactiveBgLight"], m["qsInactiveBgDark"], stroke_l, stroke_d, card_rad, variant, 2, 20, 16,
    )
    _put_card_pair_9p(
        plugin_files, "qs_card_background_unavailable.9.png", 212, 212,
        _tf._with_alpha_hex(m["qsInactiveBgLight"], "55"), _tf._with_alpha_hex(m["qsInactiveBgDark"], "55"),
        stroke_l, stroke_d, card_rad, variant, 2, 20, 16,
    )
    _put_card_pair_9p(
        plugin_files, "qs_mini_card_background_enabled.9.png", 212, 212,
        m["qsActiveBg"], m["qsActiveBg"], qs_on_border, qs_on_border, card_rad, variant, 2, 20, 16,
    )
    _put_card_pair_9p(
        plugin_files, "qs_mini_card_background_disabled.9.png", 212, 212,
        m["qsInactiveBgLight"], m["qsInactiveBgDark"], stroke_l, stroke_d, card_rad, variant, 2, 20, 16,
    )
    _put_card_pair_9p(
        plugin_files, "qs_card_cell_background_enabled.9.png", 212, 212,
        m["qsActiveBg"], m["qsActiveBg"], qs_on_border, qs_on_border, card_rad, variant, 2, 20, 16,
    )
    _put_card_pair_9p(
        plugin_files, "qs_card_cell_background_disabled.9.png", 212, 212,
        m["qsInactiveBgLight"], m["qsInactiveBgDark"], stroke_l, stroke_d, card_rad, variant, 2, 20, 16,
    )
    _put_card_pair_9p(
        plugin_files, "qs_card_cell_background_unavailable.9.png", 212, 212,
        _tf._with_alpha_hex(m["qsInactiveBgLight"], "55"), _tf._with_alpha_hex(m["qsInactiveBgDark"], "55"),
        stroke_l, stroke_d, card_rad, variant, 2, 20, 16,
    )
    _put_card_pair_9p(
        plugin_files, "external_entry_background.9.png", 352, 152,
        _tf._with_alpha_hex(card_l, "EE"), _tf._with_alpha_hex(card_d, "EE"),
        stroke_l, stroke_d, hu_rad, variant, 2, 20, 16,
    )
    _put_card_pair_9p(
        plugin_files, "tf_panel_background.9.png", 152, 152,
        _tf._with_alpha_hex(card_l, "EE"), _tf._with_alpha_hex(card_d, "EE"),
        stroke_l, stroke_d, hu_rad, variant, 2, 20, 16,
    )
    _put_card_pair_9p(
        plugin_files, "tf_slider_background.9.png", 152, 152,
        m["qsInactiveBgLight"], m["qsInactiveBgDark"], stroke_l, stroke_d, slider_rad, variant, 2, 20, 16,
    )
    qs_circle_rad = 16 if variant == "voxel" else 94
    qs_restrict_png = _render_rounded_card_png(
        188, 188, _tf._with_alpha_hex(m["qsActiveBg"], "80"),
        _tf._with_alpha_hex(m["qsActiveBg"], "99"), qs_circle_rad, variant, 2,
    )
    plugin_files[_DAY_DIR + "qs_background_restricted.png"] = qs_restrict_png
    plugin_files[_NIGHT_DIR + "qs_background_restricted.png"] = qs_restrict_png
    plugin_files[_DAY_DIR + "qs_background_unavailable.png"] = _render_rounded_card_png(
        188, 188, _tf._with_alpha_hex(m["qsInactiveBgLight"], "55"),
        _tf._with_alpha_hex(stroke_l, "30"), qs_circle_rad, variant, 2,
    )
    plugin_files[_NIGHT_DIR + "qs_background_unavailable.png"] = _render_rounded_card_png(
        188, 188, _tf._with_alpha_hex(m["qsInactiveBgDark"], "55"),
        _tf._with_alpha_hex(stroke_d, "30"), qs_circle_rad, variant, 2,
    )
    plugin_files[_DAY_DIR + "ic_qs_tile_mark_add.png"] = _render_qs_mark_badge_png(
        81, m["accent"], m["qsIconActive"], True, variant,
    )
    plugin_files[_NIGHT_DIR + "ic_qs_tile_mark_add.png"] = _render_qs_mark_badge_png(
        81, m["accentDark"], _accent_fg(m, True, m["accentDark"]), True, variant,
    )
    qs_rm_png = _render_qs_mark_badge_png(81, "#FFFA4138", "#FFFFFFFF", False, variant)
    plugin_files[_DAY_DIR + "ic_qs_tile_mark_remove.png"] = qs_rm_png
    plugin_files[_NIGHT_DIR + "ic_qs_tile_mark_remove.png"] = qs_rm_png
    cust_btn_rad = 8 if variant == "voxel" else 48
    plugin_files[_DAY_DIR + "qs_customize_button_background.png"] = _render_rounded_card_png(
        168, 96, _tf._with_alpha_hex(card_l, "CC"), stroke_l, cust_btn_rad, variant, 2,
    )
    plugin_files[_NIGHT_DIR + "qs_customize_button_background.png"] = _render_rounded_card_png(
        168, 96, _tf._with_alpha_hex(card_d, "CC"), stroke_d, cust_btn_rad, variant, 2,
    )
    _put_both_img(plugin_files, apk, "theme/qs_tile_on.png", "qs_background_enabled.png", 188, 188)
    _put_day_night_img(plugin_files, apk, "theme/qs_tile_off.png", "theme/qs_tile_off_dark.png", "qs_background_disabled.png", 188, 188)
    for v_kind, dst_name in MIUI_PLUGIN_VOL_ICONS:
        _put_day_night_img(
            plugin_files, apk, f"theme/vol/vol_{v_kind}_light.png", f"theme/vol/vol_{v_kind}_dark.png", dst_name, 68, 68,
        )
    _put_both_img(plugin_files, apk, "theme/indicator_active.png", "qs_page_indicator_dot.png", 16, 16)
    _put_both_img(plugin_files, apk, "theme/indicator_inactive.png", "qs_page_indicator_dot_normal.png", 16, 16)
    _put_both_img(plugin_files, apk, "theme/seek_thumb.png", "toggle_slider_thumb.png", 48, 48)
    _put_both_img(plugin_files, apk, "theme/qs_music_tile_bg.png", "qs_music_tile_bg.png", 270, 270)
    _put_surface_day_night_img(
        plugin_files, apk, "theme/media_player_bg.png", "theme/media_player_bg_dark.png",
        "qs_media_player_bg.png", 540, 240, m, _tf._with_alpha_hex(card_d, "EE"), stroke_d, hu_rad, variant,
    )
    _put_surface_day_night_img(
        plugin_files, apk, "theme/volume_panel_bg.png", "theme/volume_panel_bg_dark.png",
        "miui_volume_panel_bg.png", 200, 420, m, _tf._with_alpha_hex(card_d, "EE"), stroke_d, card_rad, variant,
    )
    _put_day_night_img(
        plugin_files, apk, "theme/dialog_close_light.png", "theme/dialog_close_dark.png", "qs_dialog_close.png", 64, 64,
    )
    _tf._put_nested_zip(outer, "miui.systemui.plugin", work_dir, zip_cls, plugin_files)
    modules += 1

    # 2. com.android.systemui (notifications, status bar icons, heads-up, volume icons, PIN keypad)
    act_rad = 4 if variant == "voxel" else 36
    prog_rad = 2 if variant == "voxel" else 12
    mprog_rad = 2 if variant == "voxel" else 10
    bslider_rad = 4 if variant == "voxel" else 40
    sysui_bools = [
        ("expanded_status_bar_darkmode", False),
        ("battery_meter_use_legacy_drawable", False),
        ("use_status_bar_tint", True),
    ]
    sysui_files: dict[str, bytes] = {
        "theme_values.xml": _miui_values_xml(False, _sysui_colors(m, False), (), sysui_bools),
        "nightmode/theme_values.xml": _miui_values_xml(True, _sysui_colors(m, True), (), sysui_bools),
    }
    _put_card_pair_9p(
        sysui_files, "notification_heads_up_transparent_bg.9.png", 302, 142,
        _tf._with_alpha_hex(card_l, "F5"), _tf._with_alpha_hex(card_d, "F5"), stroke_l, stroke_d, hu_rad, variant, 2, 24, 18,
    )
    _put_card_pair_9p(
        sysui_files, "notification_heads_up_bg.9.png", 302, 142,
        _tf._with_alpha_hex(card_l, "F5"), _tf._with_alpha_hex(card_d, "F5"), stroke_l, stroke_d, hu_rad, variant, 2, 24, 18,
    )
    _put_card_pair_9p(
        sysui_files, "notification_item_bg.9.png", 302, 142,
        _tf._with_alpha_hex(card_l, "EE"), _tf._with_alpha_hex(card_d, "EE"), stroke_l, stroke_d, hu_rad, variant, 2, 24, 18,
    )
    _put_card_pair_9p(
        sysui_files, "modal_dialog_bg.9.png", 140, 140,
        _tf._with_alpha_hex(card_l, "F5"), _tf._with_alpha_hex(card_d, "F5"), stroke_l, stroke_d, card_rad, variant, 2, 20, 18,
    )
    dismiss_rad = 14 if variant == "voxel" else 78
    dismiss_l = _render_rounded_card_png(156, 156, _tf._with_alpha_hex(card_l, "EE"), stroke_l, dismiss_rad, variant, 2)
    dismiss_d = _render_rounded_card_png(156, 156, _tf._with_alpha_hex(card_d, "EE"), stroke_d, dismiss_rad, variant, 2)
    sysui_files[_DAY_DIR + "notification_dismiss_normal_bg.png"] = dismiss_l
    sysui_files[_NIGHT_DIR + "notification_dismiss_normal_bg.png"] = dismiss_d
    sysui_files[_DAY_DIR + "btn_clear_all.png"] = dismiss_l
    sysui_files[_NIGHT_DIR + "btn_clear_all.png"] = dismiss_d
    _put_card_pair_9p(
        sysui_files, "notification_bg_normal.9.png", 302, 142,
        _tf._with_alpha_hex(card_l, "EE"), _tf._with_alpha_hex(card_d, "EE"), stroke_l, stroke_d, hu_rad, variant, 2, 24, 18,
    )
    _put_card_pair_9p(
        sysui_files, "notification_bg_pressed.9.png", 302, 142,
        _tf._blend_hex(card_l, m["accent"], 0.12), _tf._blend_hex(card_d, m["accent"], 0.18),
        _tf._with_alpha_hex(m["accent"], "44"), _tf._with_alpha_hex(m["accent"], "55"), hu_rad, variant, 2, 24, 18,
    )
    _put_card_pair_9p(
        sysui_files, "notification_bg_low.9.png", 302, 142,
        _tf._with_alpha_hex(card_l, "DC"), _tf._with_alpha_hex(card_d, "DC"), stroke_l, stroke_d, hu_rad, variant, 2, 24, 18,
    )
    _put_card_pair_9p(
        sysui_files, "notification_bg_guts.9.png", 302, 142,
        _tf._with_alpha_hex(card_l, "F5"), _tf._with_alpha_hex(card_d, "F5"), stroke_l, stroke_d, hu_rad, variant, 2, 24, 18,
    )
    _put_card_pair_9p(
        sysui_files, "notification_action_bg.9.png", 160, 80,
        m["qsInactiveBgLight"], m["qsInactiveBgDark"], stroke_l, stroke_d, act_rad, variant, 2, 20, 12,
    )
    _put_card_pair_9p(
        sysui_files, "notification_progress_bg.9.png", 240, 24,
        m["qsInactiveBgLight"], m["qsInactiveBgDark"], stroke_l, stroke_d, prog_rad, variant, 1, 8, 4,
    )
    _put_card_pair_9p(
        sysui_files, "notification_progress_fill.9.png", 240, 24,
        m["accent"], m["accentDark"],
        _tf._with_alpha_hex(m["accentPressed"], "88"), _tf._with_alpha_hex(m["accentPressedDark"], "88"),
        prog_rad, variant, 1, 8, 4,
    )
    _put_card_pair_9p(
        sysui_files, "qs_brightness_slider_bg.9.png", 480, 88,
        m["qsInactiveBgLight"], m["qsInactiveBgDark"], stroke_l, stroke_d, bslider_rad, variant, 2, 20, 12,
    )
    _put_card_pair_9p(
        sysui_files, "qs_brightness_slider_progress.9.png", 480, 88,
        m["accent"], m["accentDark"],
        _tf._with_alpha_hex(m["accentPressed"], "88"), _tf._with_alpha_hex(m["accentPressedDark"], "88"),
        bslider_rad, variant, 2, 20, 12,
    )
    _put_card_pair_9p(
        sysui_files, "media_player_progress_bg.9.png", 420, 20,
        m["qsInactiveBgLight"], m["qsInactiveBgDark"], stroke_l, stroke_d, mprog_rad, variant, 1, 8, 4,
    )
    _put_card_pair_9p(
        sysui_files, "media_player_progress_fill.9.png", 420, 20,
        m["accent"], m["accentDark"],
        _tf._with_alpha_hex(m["accentPressed"], "88"), _tf._with_alpha_hex(m["accentPressedDark"], "88"),
        mprog_rad, variant, 1, 8, 4,
    )
    _put_card_pair_9p(
        sysui_files, "volume_panel_card_bg.9.png", 200, 360,
        _tf._with_alpha_hex(card_l, "EE"), _tf._with_alpha_hex(card_d, "EE"), stroke_l, stroke_d, hu_rad, variant, 2, 20, 20,
    )
    try:
        import theme_statusbar as _tsb
    except ImportError:
        from . import theme_statusbar as _tsb
    for st_name, st_bytes in _tsb.render_xiaomi_statusbar_icons(m).items():
        sysui_files[_DAY_DIR + st_name] = st_bytes
        sysui_files[_NIGHT_DIR + st_name] = st_bytes
    for v_kind, dst_name in MIUI_SYSUI_VOL_ICONS:
        _put_day_night_img(
            sysui_files, apk, f"theme/vol/vol_{v_kind}_light.png", f"theme/vol/vol_{v_kind}_dark.png", dst_name, 68, 68,
        )
    _put_surface_day_night_img(
        sysui_files, apk, "theme/media_player_bg.png", "theme/media_player_bg_dark.png",
        "media_player_bg.png", 540, 240, m, _tf._with_alpha_hex(card_d, "EE"), stroke_d, hu_rad, variant,
    )
    _put_surface_day_night_img(
        sysui_files, apk, "theme/volume_panel_bg.png", "theme/volume_panel_bg_dark.png",
        "volume_panel_bg.png", 200, 420, m, _tf._with_alpha_hex(card_d, "EE"), stroke_d, card_rad, variant,
    )
    _put_both_img(sysui_files, apk, "theme/seek_thumb.png", "media_seek_thumb.png", 48, 48)
    _put_both_img(sysui_files, apk, "theme/lock_pin_key_bg.png", "keyguard_pin_key_bg.png", 160, 160)
    _put_both_img(sysui_files, apk, "theme/lock_pin_dot_empty.png", "keyguard_pin_dot_empty.png", 44, 44)
    _put_both_img(sysui_files, apk, "theme/lock_pin_dot_filled.png", "keyguard_pin_dot_filled.png", 44, 44)
    _put_both_img(sysui_files, apk, "theme/lock_quick_bg.png", "keyguard_shortcut_bg.png", 128, 128)
    _put_both_img(sysui_files, apk, "theme/lock_charge_icon.png", "keyguard_charge_icon.png", 64, 64)
    _put_day_night_img(
        sysui_files, apk, "theme/lock_unlock_indicator_dark.png", "theme/lock_unlock_indicator_white.png",
        "keyguard_unlock_indicator.png", 160, 48,
    )
    _put_both_img(sysui_files, apk, "theme/qs_tile_on.png", "qs_tile_bg_active.png", 160, 160)
    _put_day_night_img(
        sysui_files, apk, "theme/qs_tile_off.png", "theme/qs_tile_off_dark.png", "qs_tile_bg_inactive.png", 160, 160,
    )
    _put_day_night_img(
        sysui_files, apk, "theme/dialog_close_light.png", "theme/dialog_close_dark.png", "notification_guts_close.png", 64, 64,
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
    # Avoid raster folder_background.png / folder_icon_cover.png so HyperOS frosted-glass folders stay intact.
    _put_both_img(home_files, apk, "theme/dock_bar_bg.png", "hotseat_bg.png", 540, 120)
    _put_both_img(home_files, apk, "theme/indicator_active.png", "workspace_page_indicator_selected.png", 32, 32)
    _put_both_img(home_files, apk, "theme/indicator_inactive.png", "workspace_page_indicator_normal.png", 32, 32)
    _put_both_img(home_files, apk, "theme/indicator_active.png", "workspace_seekpoint_highlight_7dp.png", 24, 24)
    _put_both_img(home_files, apk, "theme/indicator_inactive.png", "workspace_seekpoint_normal_7dp.png", 24, 24)
    _put_both_img(home_files, apk, "theme/indicator_active.png", "workspace_seekpoint_highlight_dark_7dp.png", 24, 24)
    _put_both_img(home_files, apk, "theme/indicator_inactive.png", "workspace_seekpoint_normal_dark_7dp.png", 24, 24)
    _put_day_night_img(
        home_files, apk, "theme/launcher_icon_bg_frost.png", "theme/launcher_icon_folder_dark.png", "icon_background_frost.png", 168, 168,
    )
    _tf._put_nested_zip(outer, "com.miui.home", work_dir, zip_cls, home_files)
    modules += 1

    # 4. com.android.settings (miuix colors + group/flip icons + about banner + controls)
    settings_dimens = [("miuix_preference_high_light_radius", "18dp")]
    settings_ints_l = _miui_common_integers(False, _is_dark_hex(m["settingsBgLight"]), False)
    settings_ints_d = _miui_common_integers(True, _is_dark_hex(m["settingsBgLight"]), False)
    win_l = _tf._render_solid_nine_patch_pair(12, 22, m["settingsBgLight"])[1]
    win_d = _tf._render_solid_nine_patch_pair(12, 22, m["settingsBgDark"])[1]
    settings_files: dict[str, bytes] = {
        "theme_values.xml": _miui_values_xml(False, _settings_colors(m, False), settings_dimens, (), settings_ints_l),
        "nightmode/theme_values.xml": _miui_values_xml(True, _settings_colors(m, True), settings_dimens, (), settings_ints_d),
        _DAY_DIR + "miuix_appcompat_settings_window_bg_light.9.png": win_l,
        _NIGHT_DIR + "miuix_appcompat_settings_window_bg_light.9.png": win_d,
    }
    _put_card_pair_9p(
        settings_files, "miuix_appcompat_dialog_bg.9.png", 240, 140,
        m["settingsCardLight"], m["settingsCardDark"], stroke_l, stroke_d, card_rad, variant,
    )
    for src_rel, dst_name, sz in MIUI_SETTINGS_ICONS:
        _put_both_img(settings_files, apk, src_rel, dst_name, sz, sz)
    _put_both_img(settings_files, apk, "theme/about_banner_os.png", "device_info_banner.png", 640, 422)
    _put_both_img(settings_files, apk, "theme/switch_track_on.png", "miuix_appcompat_sliding_button_bar_on_bg.png", 100, 60)
    _put_both_img(settings_files, apk, "theme/switch_track_off.png", "miuix_appcompat_sliding_button_bar_off_bg.png", 100, 60)
    _put_both_img(settings_files, apk, "theme/check_on.png", "btn_check_on.png", 64, 64)
    _put_both_img(settings_files, apk, "theme/check_off.png", "btn_check_off.png", 64, 64)
    _put_both_img(settings_files, apk, "theme/radio_on.png", "btn_radio_on.png", 64, 64)
    _put_both_img(settings_files, apk, "theme/radio_off.png", "btn_radio_off.png", 64, 64)
    _tf._put_nested_zip(outer, "com.android.settings", work_dir, zip_cls, settings_files)
    modules += 1

    # 5. com.android.contacts (flip default_theme=false only when all 12 dial_num_*.png exist for that mode)
    nav_ints_l = _miui_common_integers(False, _is_dark_hex(m["surfaceLight"]), True)
    nav_ints_d = _miui_common_integers(True, _is_dark_hex(m["surfaceLight"]), True)
    contacts_ints_l = _miui_common_integers(False, _is_dark_hex(m["dialerBgLight"]), True)
    contacts_ints_d = _miui_common_integers(True, _is_dark_hex(m["dialerBgLight"]), True)
    contacts_dimens = [("double_call_btn_divider", "0.5dp")]
    contacts_bools_l = [
        ("default_theme", not has_dial_nums_light),
        ("status_bar_color_enable", False),
        ("status_bar_color_white", _is_dark_hex(m["dialerBgLight"])),
    ]
    contacts_bools_d = [
        ("default_theme", not has_dial_nums_dark),
        ("status_bar_color_enable", False),
        ("status_bar_color_white", True),
    ]
    call_rad = 4 if variant == "voxel" else 48
    sim_border = _tf._with_alpha_hex(m["dialerCallBtn"], "CC")
    sim_n = _tf._render_card_nine_patch_pair(
        177, 138, m["dialerCallBtn"], sim_border, call_rad, variant, 2, 20, 16,
    )[1]
    sim_p = _tf._render_card_nine_patch_pair(
        177, 138, _tf._blend_hex(m["dialerCallBtn"], "#FF000000", 0.16),
        _tf._with_alpha_hex(m["dialerCallBtn"], "DD"), call_rad, variant, 2, 20, 16,
    )[1]
    call_bg_png = _render_rounded_card_png(
        180, 180, m["dialerCallBtn"], sim_border, 16 if variant == "voxel" else 90, variant, 2,
    )
    sim_trans_48 = _tf._encode_transparent_png(48, 48)
    sim1_badge_l = _render_sim_badge_png(51, 1, m["textSecondaryLight"])
    sim2_badge_l = _render_sim_badge_png(51, 2, m["textSecondaryLight"])
    sim1_badge_d = _render_sim_badge_png(51, 1, m["textSecondaryDark"])
    sim2_badge_d = _render_sim_badge_png(51, 2, m["textSecondaryDark"])
    press_rad = 4 if variant == "voxel" else 20
    contacts_files: dict[str, bytes] = {
        "theme_values.xml": _miui_values_xml(False, _contacts_colors(m, False), contacts_dimens, contacts_bools_l, contacts_ints_l),
        "nightmode/theme_values.xml": _miui_values_xml(True, _contacts_colors(m, True), contacts_dimens, contacts_bools_d, contacts_ints_d),
        _DAY_DIR + "btn_call_sim1_normal.9.png": sim_n,
        _DAY_DIR + "btn_call_sim1_press.9.png": sim_p,
        _NIGHT_DIR + "btn_call_sim1_normal.9.png": sim_n,
        _NIGHT_DIR + "btn_call_sim1_press.9.png": sim_p,
        _DAY_DIR + "btn_call_sim2_normal.9.png": sim_n,
        _DAY_DIR + "btn_call_sim2_press.9.png": sim_p,
        _NIGHT_DIR + "btn_call_sim2_normal.9.png": sim_n,
        _NIGHT_DIR + "btn_call_sim2_press.9.png": sim_p,
        _DAY_DIR + "dialer_btn_call_bg.png": call_bg_png,
        _NIGHT_DIR + "dialer_btn_call_bg.png": call_bg_png,
        # Official v17 OS4 note: sim_1/sim_2 must stay transparent to avoid OS3 dialer overlap.
        _DAY_DIR + "sim_1.png": sim_trans_48,
        _DAY_DIR + "sim_2.png": sim_trans_48,
        _NIGHT_DIR + "sim_1.png": sim_trans_48,
        _NIGHT_DIR + "sim_2.png": sim_trans_48,
        _DAY_DIR + "sim1_new.png": sim1_badge_l,
        _DAY_DIR + "sim2_new.png": sim2_badge_l,
        _NIGHT_DIR + "sim1_new.png": sim1_badge_d,
        _NIGHT_DIR + "sim2_new.png": sim2_badge_d,
    }
    _put_card_pair_9p(
        contacts_files, "dialer_btn_call_sim1_bg.9.png", 177, 150,
        m["dialerCallBtn"], m["dialerCallBtn"], sim_border, sim_border, call_rad, variant, 2, 20, 16,
    )
    _put_card_pair_9p(
        contacts_files, "dialer_btn_call_sim2_bg.9.png", 178, 150,
        m["dialerCallBtn"], m["dialerCallBtn"], sim_border, sim_border, call_rad, variant, 2, 20, 16,
    )
    _put_card_pair_9p(
        contacts_files, "dialerpad_background.9.png", 202, 222,
        m["dialerBgLight"], m["dialerBgDark"], stroke_l, stroke_d, card_rad, variant, 2, 20, 16,
    )
    _put_card_pair_9p(
        contacts_files, "dialer_background_new.9.png", 268, 268,
        m["dialerBgLight"], m["dialerBgDark"], stroke_l, stroke_d, card_rad, variant, 2, 20, 16,
    )
    _put_card_pair_9p(
        contacts_files, "dialer_button_pressed.9.png", 120, 96,
        _tf._with_alpha_hex(m["accent"], "28"), _tf._with_alpha_hex(m["accent"], "38"),
        _tf._with_alpha_hex(m["accent"], "44"), _tf._with_alpha_hex(m["accent"], "55"),
        press_rad, variant, 1, 14, 12,
    )
    _put_both_img(contacts_files, apk, "theme/dial_call.png", "dialer_btn_call_normal.png", 80, 80)
    _put_both_img(contacts_files, apk, "theme/dial_call.png", "dialer_btn_call_pressed.png", 80, 80)
    _put_both_img(contacts_files, apk, "theme/dial_del.png", "dialer_digits_clear_btn_normal.png", 80, 80)
    _put_both_img(contacts_files, apk, "theme/dial_del.png", "dialer_digits_clear_btn.png", 87, 84)
    _put_both_img(contacts_files, apk, "theme/dial_del.png", "dialer_digits_clear_btn_os3.png", 87, 84)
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
    if has_dial_nums_light:
        for dk in DIAL_NUM_KEYS:
            _put_img_if_present(contacts_files, apk, f"theme/dial_num_{dk}.png", f"{_DAY_DIR}dial_num_{dk}_wht.png", 120, 120)
            _put_img_if_present(contacts_files, apk, f"theme/dial_num_{dk}.png", f"{_DAY_DIR}dial_num_{dk}.png", 120, 120)
    if has_dial_nums_dark:
        for dk in DIAL_NUM_KEYS:
            _put_img_if_present(contacts_files, apk, f"theme/dial_num_dark_{dk}.png", f"{_NIGHT_DIR}dial_num_{dk}_wht.png", 120, 120)
            _put_img_if_present(contacts_files, apk, f"theme/dial_num_dark_{dk}.png", f"{_NIGHT_DIR}dial_num_{dk}.png", 120, 120)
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
        "theme_values.xml": _miui_values_xml(False, _mms_colors(m, False), (), (), nav_ints_l),
        "nightmode/theme_values.xml": _miui_values_xml(True, _mms_colors(m, True), (), (), nav_ints_d),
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

    # 8. framework-res (system_neutral* and HyperOS 3/4 v17 Material You keys with package="android")
    _tf._put_nested_zip(outer, "framework-res", work_dir, zip_cls, {
        "theme_values.xml": _miui_values_xml(False, [
            ("system_neutral1_900", m["textPrimaryLight"]),
            ("system_neutral2_700", m["textSecondaryLight"]),
            ("system_neutral2_500", m["textSecondaryLight"]),
            ("system_neutral1_50", m["surfaceCardLight"]),
            ("system_outline_light", m["textSecondaryLight"]),
            ("system_surface_container_light", m["surfaceCardLight"]),
            ("system_surface_bright_light", m["surfaceLight"]),
            ("system_on_surface_light", m["textPrimaryLight"]),
            ("system_surface_container_high_light", _tf._blend_hex(m["surfaceCardLight"], m["textPrimaryLight"], 0.06)),
            ("system_on_surface_variant_light", m["textSecondaryLight"]),
            ("system_surface_container_highest_light", _tf._blend_hex(m["surfaceCardLight"], m["textPrimaryLight"], 0.08)),
            ("system_neutral1_200", _tf._with_alpha_hex(m["textPrimaryLight"], "24")),
            ("system_accent1_600", m["accent"]),
            ("primary_text_default_material_light", m["textPrimaryLight"]),
            ("notification_default_color_light", m["textPrimaryLight"]),
            ("materialColorPrimary", m["accent"]),
            ("materialColorOnSurface", m["textPrimaryLight"]),
            ("materialColorOnSurfaceVariant", m["textSecondaryLight"]),
        ]),
        "nightmode/theme_values.xml": _miui_values_xml(True, [
            ("system_neutral1_900", m["textPrimaryDark"]),
            ("system_neutral2_700", m["textSecondaryDark"]),
            ("system_neutral2_500", m["textSecondaryDark"]),
            ("system_neutral1_50", m["surfaceCardDark"]),
            ("system_outline_light", m["textSecondaryDark"]),
            ("system_surface_container_light", m["surfaceCardDark"]),
            ("system_surface_bright_light", m["surfaceDark"]),
            ("system_on_surface_light", m["textPrimaryDark"]),
            ("system_surface_container_high_light", _tf._blend_hex(m["surfaceCardDark"], m["textPrimaryDark"], 0.06)),
            ("system_on_surface_variant_light", m["textSecondaryDark"]),
            ("system_surface_container_highest_light", _tf._blend_hex(m["surfaceCardDark"], m["textPrimaryDark"], 0.12)),
            ("system_neutral1_200", _tf._with_alpha_hex(m["textPrimaryDark"], "33")),
            ("system_accent1_600", m["accentDark"]),
            ("primary_text_default_material_light", m["textPrimaryDark"]),
            ("notification_default_color_light", m["textPrimaryDark"]),
            ("materialColorPrimary", m["accentDark"]),
            ("materialColorOnSurface", m["textPrimaryDark"]),
            ("materialColorOnSurfaceVariant", m["textSecondaryDark"]),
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
            has_dial and has_dial_night, has_music_card, has_fp_icon, has_fp_ring,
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
        ("theme/widget_music_card.png", "advance/widget_music_card.png", (480, 240)),
        ("theme/fp_icon.png", "advance/fp_icon.png", (144, 144)),
        ("theme/fp_ring.png", "advance/fp_ring.png", (216, 216)),
    ):
        _put_img_if_present(lock_files, apk, src_rel, dst_name, sz[0], sz[1])
    if has_dial and has_dial_night:
        _put_img_if_present(lock_files, apk, "theme/clock_dial_night.png", "advance/clock_dial_night.png", 420, 420)
    if has_font and font_bytes:
        lock_files["advance/digits.ttf"] = font_bytes
    _tf._put_nested_zip(outer, "lockscreen", work_dir, zip_cls, lock_files)
    modules += 1

    # 11. clock_2x4 (dual-mode interactive widget)
    clock_files: dict[str, bytes] = {
        "advance/manifest.xml": _xiaomi_clock_2x4_xml(
            m, has_font, has_frame, has_widget_dial, has_widget_dial and has_dial_night, has_calendar_card,
        ),
    }
    _put_img_if_present(clock_files, apk, "theme/lock_clock_frame.png", "advance/lock_clock_frame.png", 640, 260)
    for src_rel, dst_name in (
        ("theme/clock_dial_day.png", "advance/clock_dial_day.png"),
        ("theme/clock_hand_hour.png", "advance/clock_hand_hour.png"),
        ("theme/clock_hand_minute.png", "advance/clock_hand_minute.png"),
    ):
        _put_img_if_present(clock_files, apk, src_rel, dst_name, 240, 240)
    if has_widget_dial and has_dial_night:
        _put_img_if_present(clock_files, apk, "theme/clock_dial_night.png", "advance/clock_dial_night.png", 240, 240)
    _put_img_if_present(clock_files, apk, "theme/widget_calendar_card.png", "advance/widget_calendar_card.png", 480, 240)
    if has_font and font_bytes:
        clock_files["advance/digits.ttf"] = font_bytes
    _tf._put_nested_zip(outer, "clock_2x4", work_dir, zip_cls, clock_files)
    modules += 1

    # 12. clock_2x2 (compact dual-mode desktop widget)
    clock2_files: dict[str, bytes] = {
        "advance/manifest.xml": _xiaomi_clock_2x2_xml(m, has_font, has_dial, has_dial and has_dial_night),
    }
    for src_rel, dst_name in (
        ("theme/clock_dial_day.png", "advance/clock_dial_day.png"),
        ("theme/clock_hand_hour.png", "advance/clock_hand_hour.png"),
        ("theme/clock_hand_minute.png", "advance/clock_hand_minute.png"),
        ("theme/clock_hand_second.png", "advance/clock_hand_second.png"),
    ):
        _put_img_if_present(clock2_files, apk, src_rel, dst_name, 400, 400)
    if has_dial and has_dial_night:
        _put_img_if_present(clock2_files, apk, "theme/clock_dial_night.png", "advance/clock_dial_night.png", 400, 400)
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
        _put_both_img(files, apk, "theme/incall_avatar_bg.png", "incall_avatar_bg.png", 240, 240)
        _put_both_img(files, apk, "theme/incall_answer.png", "incall_btn_answer.png", 144, 144)
        _put_both_img(files, apk, "theme/incall_decline.png", "incall_btn_decline.png", 144, 144)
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
        _put_surface_day_night_img(
            files, apk, "theme/calc_key_num.png", "theme/calc_key_num_dark.png",
            "calc_key_num.png", 144, 144, m, m["dialerKeyBgDark"], stroke_d, key_rad, variant,
        )
        _put_surface_day_night_img(
            files, apk, "theme/calc_key_op.png", "theme/calc_key_op_dark.png",
            "calc_key_op.png", 144, 144, m, m["qsInactiveBgDark"], stroke_d, key_rad, variant,
        )
        _put_both_img(files, apk, "theme/calc_key_eq.png", "calc_key_eq.png", 144, 144)
    _new_app_module(outer, work_dir, zip_cls, "com.miui.calculator", m, _calculator_colors, (), _calc_extras)
    modules += 1

    # 16. com.android.calendar
    def _cal_extras(files: dict[str, bytes]) -> None:
        _put_card_pair_9p(files, "calendar_card_bg.9.png", 220, 140, card_l, card_d, stroke_l, stroke_d, card_rad, variant)
        _put_both_img(files, apk, "theme/indicator_active.png", "calendar_today_badge.png", 48, 48)
        _put_both_img(files, apk, "theme/indicator_inactive.png", "calendar_event_dot.png", 32, 32)
        _put_surface_day_night_img(
            files, apk, "theme/widget_calendar_card.png", "theme/widget_calendar_card_dark.png",
            "widget_calendar_card.png", 480, 240, m, card_d, stroke_d, card_rad, variant,
        )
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
        _put_notes_paper_day_night_img(files, apk, "notes_paper_bg.png", 360, 360, m)
        _put_both_img(files, apk, "theme/notes_fab_add.png", "notes_fab_add.png", 128, 128)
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
        _put_surface_day_night_img(
            files, apk, "theme/widget_weather_card.png", "theme/widget_weather_card_dark.png",
            "widget_weather_card.png", 480, 240, m, _tf._with_alpha_hex(card_d, "E6"), stroke_d, card_rad, variant,
        )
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

    # 23. clock_1x2 (compact dual-mode pill desktop widget)
    clock1_files: dict[str, bytes] = {
        "advance/manifest.xml": _xiaomi_clock_1x2_xml(m, has_font),
    }
    if has_font and font_bytes:
        clock1_files["advance/digits.ttf"] = font_bytes
    _tf._put_nested_zip(outer, "clock_1x2", work_dir, zip_cls, clock1_files)
    modules += 1

    # 24. com.android.soundrecorder
    def _rec_extras(files: dict[str, bytes]) -> None:
        _put_card_pair_9p(files, "recorder_card_bg.9.png", 240, 160, card_l, card_d, stroke_l, stroke_d, card_rad, variant)
        _put_clean_bar_9p(files, "recorder_toolbar_bg.9.png", 120, 88, card_l, card_d, div_l, div_d, True)
        _put_both_img(files, apk, "theme/recorder_disc.png", "recorder_disc.png", 256, 256)
        _put_both_img(files, apk, "theme/recorder_btn_rec.png", "recorder_btn_rec.png", 144, 144)
        _put_both_img(files, apk, "theme/clock_btn_start.png", "recorder_btn_play.png", 128, 128)
        _put_both_img(files, apk, "theme/clock_btn_end.png", "recorder_btn_stop.png", 128, 128)
    _new_app_module(outer, work_dir, zip_cls, "com.android.soundrecorder", m, _soundrecorder_colors, (), _rec_extras)
    modules += 1

    # 25. com.miui.player (Mi Music)
    def _player_extras(files: dict[str, bytes]) -> None:
        prog_rad = 2 if variant == "voxel" else 10
        _put_card_pair_9p(files, "player_card_bg.9.png", 240, 160, card_l, card_d, stroke_l, stroke_d, card_rad, variant)
        _put_clean_bar_9p(files, "player_mini_bar_bg.9.png", 160, 104, card_l, card_d, div_l, div_d, True)
        _put_card_pair_9p(
            files, "player_seek_bg.9.png", 240, 20, m["qsInactiveBgLight"], m["qsInactiveBgDark"],
            stroke_l, stroke_d, prog_rad, variant, 1, 8, 4,
        )
        _put_card_pair_9p(
            files, "player_seek_progress.9.png", 240, 20, m["accent"], m["accentDark"],
            _tf._with_alpha_hex(m["accentPressed"], "88"), _tf._with_alpha_hex(m["accentPressedDark"], "88"),
            prog_rad, variant, 1, 8, 4,
        )
        _put_both_img(files, apk, "theme/music_disc.png", "player_vinyl_disc.png", 256, 256)
        _put_surface_day_night_img(
            files, apk, "theme/media_player_bg.png", "theme/media_player_bg_dark.png",
            "player_card_surface.png", 540, 240, m, card_d, stroke_d, card_rad, variant,
        )
        _put_surface_day_night_img(
            files, apk, "theme/widget_music_card.png", "theme/widget_music_card_dark.png",
            "widget_music_card.png", 480, 240, m, card_d, stroke_d, card_rad, variant,
        )
        _put_both_img(files, apk, "theme/seek_thumb.png", "player_seek_thumb.png", 48, 48)
        _put_both_img(files, apk, "theme/clock_btn_start.png", "player_btn_play.png", 128, 128)
        _put_both_img(files, apk, "theme/clock_btn_end.png", "player_btn_pause.png", 128, 128)
    _new_app_module(outer, work_dir, zip_cls, "com.miui.player", m, _player_colors, (), _player_extras)
    modules += 1

    # 26. com.android.browser
    def _browser_extras(files: dict[str, bytes]) -> None:
        prog_rad = 2 if variant == "voxel" else 8
        _put_card_pair_9p(files, "browser_card_bg.9.png", 240, 160, card_l, card_d, stroke_l, stroke_d, card_rad, variant)
        _put_clean_bar_9p(files, "browser_toolbar_bg.9.png", 160, 104, card_l, card_d, div_l, div_d, True)
        _put_card_pair_9p(
            files, "browser_progress_bg.9.png", 240, 16, m["qsInactiveBgLight"], m["qsInactiveBgDark"],
            stroke_l, stroke_d, prog_rad, variant, 1, 6, 3,
        )
        _put_card_pair_9p(
            files, "browser_progress_fill.9.png", 240, 16, m["accent"], m["accentDark"],
            _tf._with_alpha_hex(m["accentPressed"], "88"), _tf._with_alpha_hex(m["accentPressedDark"], "88"),
            prog_rad, variant, 1, 6, 3,
        )
        _put_surface_day_night_img(
            files, apk, "theme/browser_bar_bg.png", "theme/browser_bar_bg_dark.png",
            "browser_url_bar_bg.png", 480, 96, m, m["qsInactiveBgDark"], stroke_d, 6 if variant == "voxel" else 36, variant,
        )
        _put_both_img(files, apk, "theme/indicator_active.png", "browser_tab_indicator_on.png", 24, 24)
        _put_both_img(files, apk, "theme/indicator_inactive.png", "browser_tab_indicator_off.png", 24, 24)
        _put_day_night_img(
            files, apk, "theme/dialog_close_light.png", "theme/dialog_close_dark.png", "browser_tab_close.png", 64, 64,
        )
    _new_app_module(outer, work_dir, zip_cls, "com.android.browser", m, _browser_colors, (), _browser_extras)
    modules += 1

    # 27. com.miui.compass
    def _compass_extras(files: dict[str, bytes]) -> None:
        _put_card_pair_9p(files, "compass_card_bg.9.png", 240, 160, card_l, card_d, stroke_l, stroke_d, card_rad, variant)
        _put_both_img(files, apk, "theme/compass_dial.png", "compass_dial.png", 360, 360)
        _put_both_img(files, apk, "theme/compass_needle.png", "compass_needle.png", 360, 360)
    _new_app_module(outer, work_dir, zip_cls, "com.miui.compass", m, _compass_colors, (), _compass_extras)
    modules += 1

    # 28. com.miui.packageinstaller
    def _installer_extras(files: dict[str, bytes]) -> None:
        prog_rad = 2 if variant == "voxel" else 10
        _put_card_pair_9p(files, "installer_card_bg.9.png", 240, 160, card_l, card_d, stroke_l, stroke_d, card_rad, variant)
        btn_bg = _tf._render_card_nine_patch_pair(
            240, 96, m["accent"], _tf._with_alpha_hex(m["accentPressed"], "AA"),
            6 if variant == "voxel" else 42, variant, 2, 24, 16,
        )[1]
        files[_DAY_DIR + "installer_btn_primary_bg.9.png"] = btn_bg
        files[_NIGHT_DIR + "installer_btn_primary_bg.9.png"] = btn_bg
        _put_card_pair_9p(
            files, "installer_progress_bg.9.png", 240, 20, m["qsInactiveBgLight"], m["qsInactiveBgDark"],
            stroke_l, stroke_d, prog_rad, variant, 1, 8, 4,
        )
        _put_card_pair_9p(
            files, "installer_progress_fill.9.png", 240, 20, m["accent"], m["accentDark"],
            _tf._with_alpha_hex(m["accentPressed"], "88"), _tf._with_alpha_hex(m["accentPressedDark"], "88"),
            prog_rad, variant, 1, 8, 4,
        )
        _put_both_img(files, apk, "theme/check_on.png", "installer_check_on.png", 64, 64)
        _put_both_img(files, apk, "theme/check_off.png", "installer_check_off.png", 64, 64)
        _put_both_img(files, apk, "theme/settings/security.png", "ic_installer_shield.png", 84, 84)
        _put_day_night_img(
            files, apk, "theme/dialog_close_light.png", "theme/dialog_close_dark.png", "installer_dialog_close.png", 64, 64,
        )
    _new_app_module(outer, work_dir, zip_cls, "com.miui.packageinstaller", m, _installer_colors, (), _installer_extras)
    modules += 1

    # 29. com.miui.fliphome (Xiaomi MIX Flip outer-screen launcher, official v15 & v17)
    def _fliphome_extras(files: dict[str, bytes]) -> None:
        _put_card_pair_9p(files, "fliphome_card_bg.9.png", 220, 140, card_l, card_d, stroke_l, stroke_d, card_rad, variant)
        _put_both_img(files, apk, "theme/indicator_active.png", "workspace_page_indicator_selected.png", 32, 32)
        _put_both_img(files, apk, "theme/indicator_inactive.png", "workspace_page_indicator_normal.png", 32, 32)
        _put_both_img(files, apk, "theme/indicator_active.png", "workspace_seekpoint_highlight_7dp.png", 24, 24)
        _put_both_img(files, apk, "theme/indicator_inactive.png", "workspace_seekpoint_normal_7dp.png", 24, 24)
    _new_app_module(outer, work_dir, zip_cls, "com.miui.fliphome", m, _fliphome_colors, (), _fliphome_extras)
    modules += 1

    # 30. aod (optional standalone AMOLED AOD module when theme/aod_emblem.png exists)
    if has_aod_emblem:
        aod_files: dict[str, bytes] = {
            "advance/manifest.xml": _xiaomi_aod_xml(m, has_font),
        }
        _put_img_if_present(aod_files, apk, "theme/aod_emblem.png", "advance/aod_emblem.png", 240, 240)
        if has_font and font_bytes:
            aod_files["advance/digits.ttf"] = font_bytes
        _tf._put_nested_zip(outer, "aod", work_dir, zip_cls, aod_files)
        modules += 1

    # 30. boots/bootanimation.zip (optional 16-frame pure-black ZIP_STORED animation when theme/boot_emblem.png exists)
    _write_bootanimation_zip(apk, outer, work_dir, zip_cls)

    return modules
