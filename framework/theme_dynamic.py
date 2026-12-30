"""Optional cross-vendor dynamic icon writers (calendar, clock, weather) matching ThemeDynamicIcons.java."""
from __future__ import annotations

from io import BytesIO
import math
from pathlib import Path
import re
import shutil
from zipfile import ZipFile

from PIL import Image, ImageDraw, ImageFont

MIUI_SIZE = 182
MIUI_INSET = 2
HW_SIZE = 192
HW_CLOCK_HAND_W = 18
COLOR_SIZE = 192
COLOR_CALENDAR_SIZE = 190
COLOR_CLOCK_SIZE = 190
COLOR_INSET = 2

CALENDAR_BG = "dynamic/calendar_bg.png"
CALENDAR_BG_DARK = "dynamic/calendar_bg_dark.png"
CALENDAR_BG_VIVO = "dynamic/calendar_bg_vivo.png"
CALENDAR_BG_VIVO_DARK = "dynamic/calendar_bg_vivo_dark.png"
CALENDAR_BG_VIVO_AGENDA = "dynamic/calendar_bg_vivo_1.png"
CALENDAR_BG_VIVO_DARK_AGENDA = "dynamic/calendar_bg_vivo_dark_1.png"
CALENDAR_BG_MIUI = "dynamic/calendar_bg_miui.png"
CALENDAR_BG_HUAWEI = "dynamic/calendar_bg_huawei.png"
CALENDAR_BG_COLOROS = "dynamic/calendar_bg_coloros.png"


def _resolve_calendar_bg_key(apk: ZipFile, vendor_key: str | None) -> str:
    return vendor_key if (vendor_key and has_asset(apk, vendor_key)) else CALENDAR_BG
DIGITS_FONT = "dynamic/digits.ttf"
CLOCK_BG = "dynamic/clock_bg.png"
CLOCK_DIAL = "dynamic/clock_dial.png"
CLOCK_HOUR = "dynamic/clock_hour.png"
CLOCK_MINUTE = "dynamic/clock_minute.png"
CLOCK_SECOND = "dynamic/clock_second.png"
WEATHER_BG = "dynamic/weather_bg.png"

WEATHER_KEYS = (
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
)

WEATHER_HW_NAMES = (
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
)

WEATHER_HW_MAP = (
    ("dynamic/weather_sunny.png", "sunny.png"),
    ("dynamic/weather_cloudy.png", "cloudy.png"),
    ("dynamic/weather_overcast.png", "mostlycloudy.png"),
    ("dynamic/weather_night_cloudy.png", "most-cloudy-night.png"),
    ("dynamic/weather_rain.png", "rain.png"),
    ("dynamic/weather_heavy_rain.png", "showers.png"),
    ("dynamic/weather_snow.png", "snow.png"),
    ("dynamic/weather_fog.png", "fog.png"),
    ("dynamic/weather_fog.png", "haze.png"),
    ("dynamic/weather_thunder.png", "thundershowers.png"),
    ("dynamic/weather_cloudy.png", "windy.png"),
    ("dynamic/weather_snow.png", "cold.png"),
    ("dynamic/weather_sunny.png", "hot.png"),
    ("dynamic/weather_overcast.png", "duststorm.png"),
    # smartisan173.hwt maps unknown -> mostlycloudy; weather_night_clear.png has no EMUI 15-file slot.
    ("dynamic/weather_overcast.png", "unknown.png"),
)

VIVO_WEATHER_MAP = (
    ("dynamic/weather_sunny.png", "dynamic_weather_sun.png"),
    ("dynamic/weather_cloudy.png", "dynamic_weather_cloudy.png"),
    ("dynamic/weather_overcast.png", "dynamic_weather_overcast.png"),
    ("dynamic/weather_fog.png", "dynamic_weather_fog.png"),
    ("dynamic/weather_fog.png", "dynamic_weather_haze.png"),
    ("dynamic/weather_rain.png", "dynamic_weather_rain.png"),
    ("dynamic/weather_thunder.png", "dynamic_weather_thunder.png"),
    ("dynamic/weather_snow.png", "dynamic_weather_snow.png"),
)

APK_WEATHER_MAP = (
    ("weather_sunny.png", "ic_dynamic_weather_sunny"),
    ("weather_cloudy.png", "ic_dynamic_weather_cloudy"),
    ("weather_overcast.png", "ic_dynamic_weather_overcast"),
    ("weather_rain.png", "ic_dynamic_weather_rain"),
    ("weather_heavy_rain.png", "ic_dynamic_weather_downpour"),
    ("weather_snow.png", "ic_dynamic_weather_snow"),
    ("weather_thunder.png", "ic_dynamic_weather_thundershower"),
    ("weather_fog.png", "ic_dynamic_weather_fog"),
    ("weather_night_clear.png", "ic_dynamic_weather_night_clear"),
    ("weather_night_cloudy.png", "ic_dynamic_weather_night_cloudy"),
)

MIUI_EXTRA_RES = (
    'extraResources="sw720-den320::0.7407,sw1080-den440::0.9259,sw1440-den640::1.2346" '
    'extraScales="sw720-den320:0.7473,sw1080-den440:0.9231,sw1440-den640:1.2307"'
)

MAML_WEATHER_EXPR = (
    "ifelse(eq(#weather_type,0),ifelse(lt(#hour24,6)+ge(#hour24,19),8,0),"
    "ifelse(eq(#weather_type,1),ifelse(lt(#hour24,6)+ge(#hour24,19),9,1),"
    "ifelse(eq(#weather_type,2),2,"
    "ifelse(eq(#weather_type,3)+ge(#weather_type,18)*le(#weather_type,21)"
    "+eq(#weather_type,23)+eq(#weather_type,24),3,"
    "ifelse(ge(#weather_type,4)*le(#weather_type,6)+eq(#weather_type,9),5,"
    "ifelse(eq(#weather_type,7)+eq(#weather_type,22),6,"
    "ifelse(eq(#weather_type,8)+eq(#weather_type,10)+eq(#weather_type,11)+eq(#weather_type,25),4,"
    "ifelse(ge(#weather_type,12)*le(#weather_type,17),7,2))))))))"
)

DEFAULT_CAL_DATE = "#FF222222"
DEFAULT_CAL_WEEK = "#FFD93829"
DEFAULT_CAL_SHADOW = "#00000000"
DEFAULT_WEATHER_TEXT = "#FFFFFFFF"

# Deterministic 24x24 transparent white degree (°) and minus (-) PNGs (byte-identical to ThemeDynamicIcons.java).
VIVO_WEATHER_DEGREE_PNG = bytes.fromhex(
    "89504e470d0a1a0a0000000d4948445200000018000000180806000000e0773d"
    "f80000007e4944415478da63f8ffff3f032d31c388b340118aa96a01c8c0d940"
    "fce93f027c828a29526a81279ac1e8e013540d591628a2197e1b88a742f16d34"
    "4b14c9b16036922153b1c84f45929f4d8e059f905c8e4bcd6d245f9064812201"
    "d763f385e2a0b280e641449748a67932a57946a34b514197c26eb4c219b56080"
    "2d0000e3ff0a7ef298f80c0000000049454e44ae426082"
)
VIVO_WEATHER_MINUS_PNG = bytes.fromhex(
    "89504e470d0a1a0a0000000d4948445200000018000000180806000000e0773d"
    "f8000000374944415478da63f8ffff3f032d31c3a805a3168c5a303016a402f1"
    "2632712a210b94ff530e9407d4029a07d168321db560d482a16801005b3aef13"
    "0297ce710000000049454e44ae426082"
)


def _read_color(text: str, key: str, fallback: str) -> str:
    m = re.search(rf'"{re.escape(key)}"\s*:\s*"(#[0-9A-Fa-f]{{6,8}})"', text)
    if not m:
        return fallback
    raw = m.group(1).upper()
    if len(raw) == 7:
        return "#FF" + raw[1:]
    if len(raw) == 9:
        return raw
    return fallback


def _read_bool(text: str, key: str, fallback: bool) -> bool:
    m = re.search(rf'"{re.escape(key)}"\s*:\s*(true|false)', text)
    if not m:
        return fallback
    return m.group(1) == "true"


def _read_float(text: str, key: str, fallback: float) -> float:
    m = re.search(rf'"{re.escape(key)}"\s*:\s*(-?[0-9]+(?:\.[0-9]+)?)', text)
    if not m:
        return fallback
    try:
        return float(m.group(1))
    except ValueError:
        return fallback


def _read_string(text: str, key: str, fallback: str) -> str:
    m = re.search(rf'"{re.escape(key)}"\s*:\s*"([^"\\]*)"', text)
    return m.group(1) if m else fallback


def _fmt_float(v: float) -> str:
    if abs(v - round(v)) < 0.001:
        return str(int(round(v)))
    return f"{v:.1f}"


def _parse_argb_rgba(hex_str: str) -> tuple[int, int, int, int]:
    h = hex_str.lstrip("#")
    if len(h) == 8:
        return (int(h[2:4], 16), int(h[4:6], 16), int(h[6:8], 16), int(h[0:2], 16))
    if len(h) == 6:
        return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), 255)
    return (34, 34, 34, 255)


def _parse_meta_text(text: str) -> dict:
    return {
        "calendarDateColor": _read_color(text, "calendarDateColor", DEFAULT_CAL_DATE),
        "calendarWeekdayColor": _read_color(text, "calendarWeekdayColor", DEFAULT_CAL_WEEK),
        "calendarShadowColor": _read_color(text, "calendarShadowColor", DEFAULT_CAL_SHADOW),
        "weatherTextColor": _read_color(text, "weatherTextColor", DEFAULT_WEATHER_TEXT),
        "calendarUseBg": _read_bool(text, "calendarUseBg", False),
        "calendarDateX": _read_float(text, "calendarDateX", 0.50),
        "calendarDateY": _read_float(text, "calendarDateY", 0.585),
        "calendarDateSize": _read_float(text, "calendarDateSize", 0.33),
        "calendarDateRotate": _read_float(text, "calendarDateRotate", 0.0),
        "calendarDateStrokeColor": _read_color(text, "calendarDateStrokeColor", "#00000000"),
        "calendarDateStrokeWidth": _read_float(text, "calendarDateStrokeWidth", 0.0),
        "calendarDateShadowColor": _read_color(text, "calendarDateShadowColor", "#00000000"),
        "calendarDateShadowDy": _read_float(text, "calendarDateShadowDy", 0.0),
        "calendarAntiAlias": _read_bool(text, "calendarAntiAlias", True),
        "calendarWeekdayShow": _read_bool(text, "calendarWeekdayShow", False),
        "calendarWeekdayText": _read_string(text, "calendarWeekdayText", ""),
        "calendarWeekdayY": _read_float(text, "calendarWeekdayY", 0.24),
        "calendarWeekdaySize": _read_float(text, "calendarWeekdaySize", 0.14),
        "calendarWeekdayBold": _read_bool(text, "calendarWeekdayBold", False),
        "weatherTextSize": _read_float(text, "weatherTextSize", 0.14),
        "weatherPillY": _read_float(text, "weatherPillY", 0.815),
        "weatherPillFill": _read_color(text, "weatherPillFill", ""),
        "weatherPillBorder": _read_color(text, "weatherPillBorder", "#00000000"),
        "weatherPillBorderWidth": _read_float(text, "weatherPillBorderWidth", 1.5),
        "weatherPillRadius": _read_float(text, "weatherPillRadius", 16.0),
        "weatherBgTransparent": _read_bool(text, "weatherBgTransparent", False),
    }


def _transparent_png_bytes(size: int) -> bytes:
    buf = BytesIO()
    Image.new("RGBA", (size, size), (0, 0, 0, 0)).save(buf, "PNG", compress_level=6)
    return buf.getvalue()


def load_meta(apk: ZipFile) -> dict:
    try:
        text = apk.read("assets/dynamic/meta.json").decode("utf-8", errors="ignore")
    except KeyError:
        text = ""
    return _parse_meta_text(text)


def has_asset(apk: ZipFile, rel_path: str) -> bool:
    names = apk.namelist()
    if rel_path.startswith("dynamic/"):
        return ("assets/" + rel_path) in names
    base = f"res/drawable-nodpi-v4/{rel_path}"
    return (base + ".webp") in names or (base + ".png") in names


def _read_asset_bytes(apk: ZipFile, rel_path: str) -> bytes:
    if rel_path.startswith("dynamic/"):
        return apk.read("assets/" + rel_path)
    base = f"res/drawable-nodpi-v4/{rel_path}"
    try:
        return apk.read(base + ".webp")
    except KeyError:
        return apk.read(base + ".png")


def _render_asset_png(apk: ZipFile, rel_path: str, size: int, inset: int = 0, rotate_deg: int = 0) -> bytes:
    raw = _read_asset_bytes(apk, rel_path)
    with Image.open(BytesIO(raw)) as im:
        if im.format not in ("PNG", "WEBP") or im.width != im.height or im.width > 2048:
            raise ValueError(f"动态图标素材需为方形 PNG/WebP：{rel_path}")
        side = size - 2 * inset
        layer = im.convert("RGBA").resize((side, side), Image.Resampling.LANCZOS)
        if rotate_deg == 180:
            layer = layer.transpose(Image.Transpose.ROTATE_180)
        elif rotate_deg:
            layer = layer.rotate(-rotate_deg, resample=Image.Resampling.BICUBIC)
        if inset:
            canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
            canvas.alpha_composite(layer, (inset, inset))
            layer = canvas
        buf = BytesIO()
        layer.save(buf, "PNG", compress_level=6)
        return buf.getvalue()


def _alpha_composite_pngs(bg_png: bytes, fg_png: bytes) -> bytes:
    with Image.open(BytesIO(bg_png)) as bg_im, Image.open(BytesIO(fg_png)) as fg_im:
        if bg_im.size != fg_im.size:
            return fg_png
        out = bg_im.convert("RGBA")
        out.alpha_composite(fg_im.convert("RGBA"))
        buf = BytesIO()
        out.save(buf, "PNG", compress_level=6)
        return buf.getvalue()


def _fit_clock_hand_strip_png(png_bytes: bytes, strip_w: int) -> bytes:
    """Fit a Huawei HWT clock hand inside strip_w x h without clipping silhouettes (mirrors ThemeDynamicIcons.java)."""
    with Image.open(BytesIO(png_bytes)) as im:
        rgba = im.convert("RGBA")
        w, h = rgba.size
        if w <= strip_w:
            return png_bytes
        x0 = (w - strip_w) // 2
        bbox = rgba.getchannel("A").point(lambda a: 255 if a > 8 else 0).getbbox()
        if not bbox or (bbox[0] >= x0 + 1 and bbox[2] - 1 <= x0 + strip_w - 2):
            strip = rgba.crop((x0, 0, x0 + strip_w, h))
            buf = BytesIO()
            strip.save(buf, "PNG", compress_level=6)
            return buf.getvalue()
        min_x, max_x = bbox[0], bbox[2] - 1
        cx = w / 2.0
        half_span = max(cx - min_x, (max_x + 1) - cx)
        target_half = max(1.0, (strip_w - 2) / 2.0)
        inv_scale = half_span / target_half
        src_px = rgba.load()
        out = Image.new("RGBA", (strip_w, h), (0, 0, 0, 0))
        dst_px = out.load()
        for y in range(h):
            for dx in range(1, strip_w - 1):
                sx = cx + (dx + 0.5 - strip_w / 2.0) * inv_scale - 0.5
                ix0 = int(sx) if sx >= 0 else int(sx) - (1 if sx != int(sx) else 0)
                fx = sx - ix0
                ix1 = ix0 + 1
                a0 = r0 = g0 = b0 = 0.0
                if 0 <= ix0 < w:
                    pr, pg, pb, pa = src_px[ix0, y]
                    a0 = pa / 255.0
                    r0, g0, b0 = pr * a0, pg * a0, pb * a0
                a1 = r1 = g1 = b1 = 0.0
                if 0 <= ix1 < w:
                    pr, pg, pb, pa = src_px[ix1, y]
                    a1 = pa / 255.0
                    r1, g1, b1 = pr * a1, pg * a1, pb * a1
                oa = a0 * (1.0 - fx) + a1 * fx
                if oa <= 1e-4:
                    continue
                dst_px[dx, y] = (
                    min(255, max(0, int(round((r0 * (1.0 - fx) + r1 * fx) / oa)))),
                    min(255, max(0, int(round((g0 * (1.0 - fx) + g1 * fx) / oa)))),
                    min(255, max(0, int(round((b0 * (1.0 - fx) + b1 * fx) / oa)))),
                    min(255, max(0, int(round(oa * 255.0)))),
                )
        buf = BytesIO()
        out.save(buf, "PNG", compress_level=6)
        return buf.getvalue()


def _measure_font_max_width(font_bytes: bytes | None, pixel_size: int, samples: tuple[str, ...] = ("-28°", "100°", "-10°")) -> float:
    if not font_bytes or pixel_size <= 0:
        return -1.0
    try:
        font = ImageFont.truetype(BytesIO(font_bytes), pixel_size)
        draw = ImageDraw.Draw(Image.new("RGBA", (1, 1)))
        max_w = 0.0
        for s in samples:
            bb = draw.textbbox((0, 0), s, font=font)
            w = max(float(bb[2] - bb[0]), float(font.getlength(s)))
            if w > max_w:
                max_w = w
        return max_w if max_w > 0 else -1.0
    except OSError:
        return -1.0


def _has_visible_color(argb_hex: str | None) -> bool:
    return bool(argb_hex) and len(argb_hex) == 9 and argb_hex.startswith("#") and argb_hex[1:3].upper() != "00"


def _hex_to_rgb_int(argb_hex: str) -> int:
    if argb_hex and len(argb_hex) == 9 and argb_hex.startswith("#"):
        return int(argb_hex[3:], 16)
    return 0x222222


def _composite_weather_pill(base: Image.Image, size: int, inset: int, meta: dict, cy_ratio: float) -> Image.Image:
    """Composite a 2x-supersampled high-contrast rounded capsule onto a weather sprite (auto-inverts light fills)."""
    side = size - 2 * inset
    ss = 2
    overlay = Image.new("RGBA", (size * ss, size * ss), (0, 0, 0, 0))
    od = ImageDraw.Draw(overlay)
    cx = (inset + side * 0.50) * ss
    cy = (inset + side * cy_ratio) * ss
    pill_w = max(side * 0.56, size * 0.44) * ss
    pill_h = max(side * 0.23, size * 0.19) * ss
    x0, y0 = cx - pill_w / 2.0, cy - pill_h / 2.0
    x1, y1 = cx + pill_w / 2.0, cy + pill_h / 2.0
    radius = min(pill_h / 2.0, max(0.0, float(meta["weatherPillRadius"]) * (side / 182.0)) * ss)

    fill_raw = _parse_argb_rgba(meta["weatherPillFill"] or "#DC1E293B")
    lum = 0.2126 * fill_raw[0] + 0.7152 * fill_raw[1] + 0.0722 * fill_raw[2]
    if lum > 115.0:
        txt_rgb = _parse_argb_rgba(meta["weatherTextColor"] or "#FF2C2623")
        pill_fill = (txt_rgb[0], txt_rgb[1], txt_rgb[2], 232)
        pill_border = (fill_raw[0], fill_raw[1], fill_raw[2], 204)
    else:
        pill_fill = (fill_raw[0], fill_raw[1], fill_raw[2], max(220, fill_raw[3]))
        pill_border = _parse_argb_rgba(meta["weatherPillBorder"])

    dy = max(2, int(round(side * 0.01))) * ss
    od.rounded_rectangle((x0, y0 + dy, x1, y1 + dy), radius=radius, fill=(0, 0, 0, 72))
    stroke_w = max(1, int(round(max(1.5, float(meta["weatherPillBorderWidth"]) * (side / 182.0)) * ss)))
    if pill_border[3] > 0:
        od.rounded_rectangle((x0, y0, x1, y1), radius=radius, fill=pill_fill, outline=pill_border, width=stroke_w)
    else:
        od.rounded_rectangle((x0, y0, x1, y1), radius=radius, fill=pill_fill)

    out = base.copy()
    out.alpha_composite(overlay.resize((size, size), Image.Resampling.LANCZOS))
    return out


def _adapt_vivo_weather_top_left_scrim(png_bytes: bytes) -> bytes:
    """Add an invisible feathered radial scrim at top-left of bright Vivo weather sprites."""
    try:
        im = Image.open(BytesIO(png_bytes)).convert("RGBA")
    except Exception:
        return png_bytes
    w, h = im.size
    if w < 32 or h < 32:
        return png_bytes
    px = bytearray(im.tobytes())
    x0, x1 = int(w * 0.10), int(w * 0.52)
    y0, y1 = int(h * 0.10), int(h * 0.38)
    lum_sum = 0.0
    cnt = 0
    for y in range(y0, y1):
        row = y * w * 4
        for x in range(x0, x1):
            o = row + x * 4
            if px[o + 3] >= 200:
                lum_sum += _rgb_lum(px[o], px[o + 1], px[o + 2])
                cnt += 1
    if cnt == 0 or (lum_sum / cnt) <= 155.0:
        return png_bytes
    cx, cy, rad = w * 0.14, h * 0.14, w * 0.48
    for y in range(h):
        dy = y - cy
        if abs(dy) >= rad:
            continue
        row = y * w * 4
        for x in range(w):
            o = row + x * 4
            if px[o + 3] < 16:
                continue
            d = math.hypot(x - cx, dy) / rad
            if d >= 1.0:
                continue
            falloff = 0.5 * (1.0 + math.cos(math.pi * d))
            a = 0.34 * falloff * falloff
            px[o] = min(255, max(0, _round_half_up(px[o] * (1.0 - a) + 18.0 * a)))
            px[o + 1] = min(255, max(0, _round_half_up(px[o + 1] * (1.0 - a) + 34.0 * a)))
            px[o + 2] = min(255, max(0, _round_half_up(px[o + 2] * (1.0 - a) + 62.0 * a)))
    out_im = Image.frombytes("RGBA", (w, h), bytes(px))
    buf = BytesIO()
    out_im.save(buf, "PNG", compress_level=6)
    return buf.getvalue()


def _render_vivo_weather_png(apk: ZipFile, rel_path: str, size: int, inset: int) -> bytes:
    """Render a clean Vivo OriginOS weather sprite without a center pill (feathered top-left scrim if bright)."""
    raw = _read_asset_bytes(apk, rel_path)
    with Image.open(BytesIO(raw)) as im:
        if im.format not in ("PNG", "WEBP") or im.width != im.height or im.width > 2048:
            raise ValueError(f"动态图标素材需为方形 PNG/WebP：{rel_path}")
        side = size - 2 * inset
        layer = im.convert("RGBA").resize((side, side), Image.Resampling.LANCZOS)
        canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        canvas.alpha_composite(layer, (inset, inset))
    buf = BytesIO()
    canvas.save(buf, "PNG", compress_level=6)
    return _adapt_vivo_weather_top_left_scrim(buf.getvalue())


def has_full_calendar_sprites(apk: ZipFile) -> bool:
    return all(has_asset(apk, f"calendar_d{day}") for day in range(1, 32))


def has_all_calendar_digits(apk: ZipFile) -> bool:
    return all(has_asset(apk, f"dynamic/calendar_digit_{d}.png") for d in range(10))


def has_clock_assets(apk: ZipFile) -> bool:
    return (
        has_asset(apk, CLOCK_DIAL)
        and has_asset(apk, CLOCK_HOUR)
        and has_asset(apk, CLOCK_MINUTE)
    )


def has_dynamic_font(apk: ZipFile) -> bool:
    return has_asset(apk, DIGITS_FONT)


def use_styled_calendar(apk: ZipFile, meta: dict) -> bool:
    if not has_asset(apk, CALENDAR_BG) or not has_dynamic_font(apk):
        return False
    return bool(meta.get("calendarUseBg")) or not has_full_calendar_sprites(apk)


def render_styled_calendar_png_from_dir(dynamic_src: Path, day: int, size: int, inset: int = 0,
                                        meta: dict | None = None) -> bytes:
    """Render a styled calendar day PNG directly from an assets/dynamic/ directory (used by build.py staging)."""
    if meta is None:
        meta = _load_meta_from_dir(dynamic_src)
    raw_bg = (dynamic_src / "calendar_bg.png").read_bytes()
    font_bytes = (dynamic_src / "digits.ttf").read_bytes()
    return _render_styled_calendar_bytes(raw_bg, font_bytes, day, size, inset, meta)


def _render_styled_calendar_bytes(raw_bg: bytes, font_bytes: bytes, day: int, size: int, inset: int,
                                  meta: dict, text_color_override: str | None = None) -> bytes:
    aa = bool(meta.get("calendarAntiAlias", True))
    resample = Image.Resampling.LANCZOS if aa else Image.Resampling.NEAREST
    side = size - 2 * inset
    with Image.open(BytesIO(raw_bg)) as im:
        layer = im.convert("RGBA").resize((side, side), resample)
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    canvas.alpha_composite(layer, (inset, inset))

    text = str(day)
    font_px = max(8, int(round(side * float(meta["calendarDateSize"]))))
    font = ImageFont.truetype(BytesIO(font_bytes), font_px)
    fill_rgba = _parse_argb_rgba(text_color_override or meta["calendarDateColor"])
    stroke_rgba = _parse_argb_rgba(meta["calendarDateStrokeColor"])
    stroke_w = int(round(side * float(meta["calendarDateStrokeWidth"]))) if stroke_rgba[3] > 0 else 0
    shadow_rgba = _parse_argb_rgba(meta["calendarDateShadowColor"])
    shadow_dy = side * float(meta["calendarDateShadowDy"])
    rot = float(meta["calendarDateRotate"])

    cx = inset + side * float(meta["calendarDateX"])
    cy = inset + side * float(meta["calendarDateY"])

    # Center on actual glyph ink bounding box (fixes fonts like Silkscreen with tall top metrics).
    tmp_draw = ImageDraw.Draw(Image.new("RGBA", (1, 1)))
    if not aa:
        tmp_draw.fontmode = "1"
    bb = tmp_draw.textbbox((0, 0), text, font=font, stroke_width=stroke_w)
    tx_off = -(bb[0] + bb[2]) / 2.0
    ty_off = -(bb[1] + bb[3]) / 2.0

    # Draw text onto a centered scratch layer so rotation pivots accurately around (cx, cy).
    txt_layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    td = ImageDraw.Draw(txt_layer)
    if not aa:
        td.fontmode = "1"
    if shadow_rgba[3] > 0 and abs(shadow_dy) > 0.1:
        td.text((cx + tx_off, cy + ty_off + shadow_dy), text, font=font, fill=shadow_rgba)
    if stroke_w > 0 and stroke_rgba[3] > 0:
        td.text((cx + tx_off, cy + ty_off), text, font=font, fill=fill_rgba,
                stroke_width=stroke_w, stroke_fill=stroke_rgba)
    else:
        td.text((cx + tx_off, cy + ty_off), text, font=font, fill=fill_rgba)
    if abs(rot) > 0.05:
        txt_layer = txt_layer.rotate(rot, resample=(Image.Resampling.BICUBIC if aa else Image.Resampling.NEAREST),
                                     center=(cx, cy))
    canvas.alpha_composite(txt_layer)

    wk_text = str(meta.get("calendarWeekdayText") or "").strip()
    if bool(meta.get("calendarWeekdayShow", False)) and wk_text:
        wk_px = max(6, int(round(side * float(meta.get("calendarWeekdaySize", 0.14)))))
        wk_font = ImageFont.truetype(BytesIO(font_bytes), wk_px)
        wk_fill = _parse_argb_rgba(meta["calendarWeekdayColor"])
        wk_stroke_w = 1 if bool(meta.get("calendarWeekdayBold", False)) else 0
        wk_cx = inset + side * float(meta["calendarDateX"])
        wk_cy = inset + side * float(meta.get("calendarWeekdayY", 0.24))
        wbb = tmp_draw.textbbox((0, 0), wk_text, font=wk_font, stroke_width=wk_stroke_w)
        wk_layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        wd = ImageDraw.Draw(wk_layer)
        if not aa:
            wd.fontmode = "1"
        wd.text(
            (wk_cx - (wbb[0] + wbb[2]) / 2.0, wk_cy - (wbb[1] + wbb[3]) / 2.0),
            wk_text,
            font=wk_font,
            fill=wk_fill,
            stroke_width=wk_stroke_w,
            stroke_fill=wk_fill,
        )
        canvas.alpha_composite(wk_layer)

    buf = BytesIO()
    canvas.save(buf, "PNG", compress_level=6)
    return buf.getvalue()


def render_styled_calendar_png(apk: ZipFile, day: int, size: int, inset: int, meta: dict,
                               bg_key: str = CALENDAR_BG, text_color_override: str | None = None) -> bytes:
    """Render a single styled calendar day PNG using calendar_bg + digits.ttf + meta typography."""
    raw_bg = _read_asset_bytes(apk, bg_key)
    font_bytes = _read_asset_bytes(apk, DIGITS_FONT)
    return _render_styled_calendar_bytes(raw_bg, font_bytes, day, size, inset, meta, text_color_override)


def needs_huawei_honor_launcher(apk: ZipFile, fmt: str) -> bool:
    if fmt not in ("hwt", "hnt"):
        return False
    meta = load_meta(apk)
    if has_full_calendar_sprites(apk) or use_styled_calendar(apk, meta):
        return False
    return has_asset(apk, CALENDAR_BG)


def miui_transform_config(use_dynamic: bool, legacy_miui: bool = False) -> bytes:
    flag = "true" if use_dynamic else "false"
    parts = [
        '<?xml version="1.0" encoding="UTF-8"?>\n',
        "<IconTransform>\n",
        '  <Config name="SupportLayerIcon" value="false"/>\n',
        f'  <Config name="UseDynamicIcon" value="{flag}"/>\n',
        '  <Config name="ConfigIconMask" value="M100 63.2218C100 73.8128 100 79.1083 98.1974 84.809C95.9321 91.0327 91.0295 95.9353 84.8058 98.2006C79.7827 99.7891 75.0686 99.9776 66.7731 100H50H33.2269C24.9314 99.9776 20.2173 99.7891 15.1942 98.2006C8.97051 95.9353 4.06795 91.0327 1.80256 84.809C0 79.1083 0 73.8128 0 63.2218V50V36.7782C0 26.1872 0 20.8917 1.80256 15.191C4.06795 8.96731 8.97051 4.06474 15.1942 1.79936C20.2173 0.210897 24.9314 0.0224359 33.2269 0H50H66.7731C75.0686 0.0224359 79.7827 0.210897 84.8058 1.79936C91.0295 4.06474 95.9321 8.96731 98.1974 15.191C100 20.8917 100 26.1872 100 36.7782V50V63.2218Z"/>\n',
    ]
    if legacy_miui:
        parts.extend([
            "  <PointsMapping>\n",
            '    <Point fromX="0.0" fromY="0.0" toX="9.0" toY="9.0"/>\n',
            '    <Point fromX="0.0" fromY="90.0" toX="9.0" toY="81.0"/>\n',
            '    <Point fromX="90.0" fromY="90.0" toX="81.0" toY="81.0"/>\n',
            '    <Point fromX="90.0" fromY="0.0" toX="81.0" toY="9.0"/>\n',
            "  </PointsMapping>\n",
            '  <OverridedIrregularContentWidth value="54dp"/>\n',
            '  <OverridedIrregularContentHeight value="54dp"/>\n',
        ])
    parts.append("</IconTransform>\n")
    return "".join(parts).encode("utf-8")


def _calendar_sprite_manifest(size: int, include_miui_extra: bool, is_color_os: bool = False) -> bytes:
    half = size // 2
    if is_color_os:
        return (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            f'<Icon version="1" frameRate="0" width="{size}" height="{size}" '
            'screenWidth="1080" useVariableUpdater="DateTime.Hour">\n'
            f'  <Image x="{half}" y="{half}" align="center" alignV="center" src="calendar_d.png" srcid="#date"/>\n'
            "</Icon>\n"
        ).encode("utf-8")
    extra = f" {MIUI_EXTRA_RES}" if include_miui_extra else ""
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        f'<Icon version="2" frameRate="0" width="{size}" height="{size}" '
        f'screenWidth="1080" useVariableUpdater="DateTime.Day" resDensity="480"{extra}>\n'
        "  <VariableBinders>\n"
        '    <BroadcastBinder action="android.intent.action.TIME_SET"/>\n'
        '    <BroadcastBinder action="android.intent.action.DATE_CHANGED"/>\n'
        '    <BroadcastBinder action="android.intent.action.TIMEZONE_CHANGED"/>\n'
        "  </VariableBinders>\n"
        f'  <Image x="{half}" y="{half}" align="center" alignV="center" src="calendar_d.png" srcid="#date"/>\n'
        "</Icon>\n"
    ).encode("utf-8")


def _calendar_bg_manifest(size: int, include_miui_extra: bool, has_digits: bool, meta: dict[str, str],
                          is_color_os: bool = False) -> bytes:
    half = size // 2
    if has_digits:
        dy = half + (6 if size >= 192 else 5)
        num_node = f'  <ImageNumber x="{half}" y="{dy}" align="center" alignV="center" src="date.png" number="#date"/>\n'
    else:
        dy = half + (12 if size >= 192 else 11)
        font_size = 82 if size >= 192 else 78
        num_node = (
            f'  <DateTime x="{half}" y="{dy}" align="center" alignV="center" '
            f'size="{font_size}" color="{meta["calendarDateColor"]}" format="d"/>\n'
        )
    if is_color_os:
        return (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            f'<Icon version="1" frameRate="0" width="{size}" height="{size}" '
            'screenWidth="1080" useVariableUpdater="DateTime.Hour">\n'
            f'  <Image x="{half}" y="{half}" align="center" alignV="center" src="icon_bg.png"/>\n'
            f"{num_node}"
            "</Icon>\n"
        ).encode("utf-8")
    extra = f" {MIUI_EXTRA_RES}" if include_miui_extra else ""
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        f'<Icon version="2" frameRate="0" width="{size}" height="{size}" '
        f'screenWidth="1080" useVariableUpdater="DateTime.Day" resDensity="480"{extra}>\n'
        "  <VariableBinders>\n"
        '    <BroadcastBinder action="android.intent.action.TIME_SET"/>\n'
        '    <BroadcastBinder action="android.intent.action.DATE_CHANGED"/>\n'
        '    <BroadcastBinder action="android.intent.action.TIMEZONE_CHANGED"/>\n'
        "  </VariableBinders>\n"
        f'  <Image x="{half}" y="{half}" align="center" alignV="center" src="icon_bg.png"/>\n'
        f"{num_node}"
        "</Icon>\n"
    ).encode("utf-8")


def _clock_manifest(size: int, include_miui_extra: bool, has_bg: bool, has_second: bool,
                    bg_name: str = "icon_bg.png", hour_name: str = "clock_hour.png",
                    minute_name: str = "clock_minute.png") -> bytes:
    half = size // 2
    extra = f" {MIUI_EXTRA_RES}" if include_miui_extra else ""
    updater = "DateTime.Second" if has_second else "DateTime.Minute"
    frame_rate = "1" if has_second else "0"
    min_expr = "#minute*6+#second/10" if has_second else "#minute*6"
    lines = [
        '<?xml version="1.0" encoding="utf-8"?>',
        f'<Icon version="2" frameRate="{frame_rate}" width="{size}" height="{size}" screenWidth="1080" resDensity="480"{extra} useVariableUpdater="{updater}">',
        "  <VariableBinders>",
        '    <BroadcastBinder action="android.intent.action.TIME_SET"/>',
        '    <BroadcastBinder action="android.intent.action.TIMEZONE_CHANGED"/>',
        "  </VariableBinders>",
        '  <Var name="hour_angle_raw" expression="#hour12*30+#minute/2"/>',
        f'  <Var name="minute_angle_raw" expression="{min_expr}"/>',
    ]
    if has_second:
        lines.append('  <Var name="second_angle" expression="#second*6"/>')
    lines.append(f'  <Image x="{half}" y="{half}" align="center" alignV="center" src="{bg_name}"/>')
    if has_bg:
        lines.append(f'  <Image x="{half}" y="{half}" align="center" alignV="center" src="clock_dial.png"/>')
    lines.append(
        f'  <Image x="{half}" y="{half}" align="center" alignV="center" pivotX="{half}" pivotY="{half}" '
        f'src="{hour_name}" rotation="#hour_angle_raw"/>'
    )
    lines.append(
        f'  <Image x="{half}" y="{half}" align="center" alignV="center" pivotX="{half}" pivotY="{half}" '
        f'src="{minute_name}" rotation="#minute_angle_raw"/>'
    )
    if has_second:
        lines.append(
            f'  <Image x="{half}" y="{half}" align="center" alignV="center" pivotX="{half}" pivotY="{half}" '
            'src="clock_second.png" rotation="#second_angle"/>'
        )
    lines.append("</Icon>")
    return ("\n".join(lines) + "\n").encode("utf-8")


def _color_clock_manifest(size: int) -> bytes:
    """ColorOS .theme clock manifest matching real Minma/OneUI samples (images/drawable-xxhdpi/, angle/centerX/centerY, no second)."""
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        f'<Icon version="1" frameRate="0" width="{size}" height="{size}" screenWidth="1080" useVariableUpdater="DateTime.Minute">\n'
        f'  <Var name="icon_width" expression="{size}" type="int" const="true"/>\n'
        f'  <Var name="icon_height" expression="{size}" type="int" const="true"/>\n'
        '  <Var name="icon_aspect_ratio" expression="1.0*#icon_width/#icon_height" type="float" const="true"/>\n'
        '  <Var name="hour_angle_raw" expression="#hour12*30+#minute/2"/>\n'
        '  <Var name="minute_angle_raw" expression="#minute*6"/>\n'
        "  <Group>\n"
        '    <Image w="#icon_width" h="#icon_height" x="#icon_width/2" y="#icon_height/2" align="center" alignV="center" src="clock_day_bg.png"/>\n'
        '    <Image w="#icon_width" h="#icon_height" x="#icon_width/2" y="#icon_height/2" align="center" alignV="center" angle="#minute_angle_raw" centerX="#icon_width/2" centerY="#icon_height/2" src="clock_day_minute.png"/>\n'
        '    <Image w="#icon_width" h="#icon_height" x="#icon_width/2" y="#icon_height/2" align="center" alignV="center" angle="#hour_angle_raw" centerX="#icon_width/2" centerY="#icon_height/2" src="clock_day_hour.png"/>\n'
        "  </Group>\n"
        "</Icon>\n"
    ).encode("utf-8")


def _weather_manifest(meta: dict, has_font: bool = False, font_bytes: bytes | None = None) -> bytes:
    import math

    text_size = max(16, int(round(MIUI_SIZE * float(meta["weatherTextSize"]))))
    text_y = int(round(MIUI_SIZE * float(meta["weatherPillY"])))
    font_attr = ' fontPath="digits.ttf"' if has_font else ""
    pill_xml = ""
    pill_fill = meta.get("weatherPillFill", "")
    if pill_fill:
        pill_h = max(36, text_size + 14)
        measured = _measure_font_max_width(font_bytes, text_size) if has_font else -1.0
        raw_w = math.ceil(measured + text_size * 0.6) if measured > 0 else int(round(text_size * 3.0))
        pill_w = min(MIUI_SIZE - 8, max(74, raw_w))
        rad = _fmt_float(max(0.0, float(meta["weatherPillRadius"])))
        border = meta.get("weatherPillBorder") or ""
        bw_val = float(meta["weatherPillBorderWidth"])
        stroke_attr = ""
        if _has_visible_color(border) and bw_val > 0.0:
            stroke_attr = f' strokeColor="{border}" weight="{_fmt_float(bw_val)}" strokeAlign="inner"'
        pill_xml = (
            f'  <Rectangle x="91" y="{text_y}" w="{pill_w}" h="{pill_h}" '
            f'align="center" alignV="center" cornerRadius="{rad},{rad}" '
            f'fillColor="{pill_fill}"{stroke_attr} visibility="#has_weather_temp"/>\n'
        )
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        f'<Icon version="2" frameRate="0" width="{MIUI_SIZE}" height="{MIUI_SIZE}" '
        f'screenWidth="1080" resDensity="480" {MIUI_EXTRA_RES} useVariableUpdater="DateTime.Minute">\n'
        "  <ExternalCommands>\n"
        '    <Trigger action="init,resume">\n'
        '      <BinderCommand name="weather_local" command="refresh"/>\n'
        '      <BinderCommand name="weather" command="refresh"/>\n'
        '      <BinderCommand name="weather_legacy" command="refresh"/>\n'
        "    </Trigger>\n"
        "  </ExternalCommands>\n"
        "  <VariableBinders>\n"
        '    <ContentProviderBinder name="weather_local" uri="content://weather/actualWeatherData/4" '
        'columns="temperature" countName="has_weather_local">\n'
        '      <Variable name="weather_temp_local" type="string" column="temperature"/>\n'
        "    </ContentProviderBinder>\n"
        '    <ContentProviderBinder name="weather" uri="content://weather/actualWeatherData/1" '
        'columns="city_name,description,temperature,weather_type" countName="has_weather">\n'
        '      <Variable name="weather_type_v1" type="int" column="weather_type"/>\n'
        '      <Variable name="weather_temp_raw" type="string" column="temperature"/>\n'
        "    </ContentProviderBinder>\n"
        '    <ContentProviderBinder name="weather_legacy" uri="content://weather/weather" '
        'columns="city_name,description,temperature,weather_type" countName="has_weather_legacy">\n'
        '      <Variable name="weather_type_legacy" type="int" column="weather_type"/>\n'
        '      <Variable name="weather_temp_legacy" type="string" column="temperature"/>\n'
        "    </ContentProviderBinder>\n"
        "  </VariableBinders>\n"
        '  <Var name="weather_type" expression="ifelse(#has_weather,#weather_type_v1,#has_weather_legacy,#weather_type_legacy,2)"/>\n'
        f'  <Var name="weather_pic" expression="{MAML_WEATHER_EXPR}"/>\n'
        '  <Var name="weather_temp_c4" type="string" expression="strReplaceAll(@weather_temp_local,\'[.][0-9]*|[^0-9-]\',\'\')"/>\n'
        '  <Var name="weather_temp_c1" type="string" expression="strReplaceAll(@weather_temp_raw,\'[.][0-9]*|[^0-9-]\',\'\')"/>\n'
        '  <Var name="weather_temp_c0" type="string" expression="strReplaceAll(@weather_temp_legacy,\'[.][0-9]*|[^0-9-]\',\'\')"/>\n'
        '  <Var name="weather_temp_clean" type="string" expression="ifelse(strMatches(@weather_temp_c4,\'-?[0-9]+\'),@weather_temp_c4,strMatches(@weather_temp_c1,\'-?[0-9]+\'),@weather_temp_c1,strMatches(@weather_temp_c0,\'-?[0-9]+\'),@weather_temp_c0,\'\')"/>\n'
        '  <Var name="has_weather_temp" expression="strMatches(@weather_temp_clean,\'-?[0-9]+\')"/>\n'
        '  <Image x="91" y="91" align="center" alignV="center" src="weather.png" srcid="#weather_pic"/>\n'
        f"{pill_xml}"
        f'  <Text x="91" y="{text_y}" align="center" alignV="center" size="{text_size}" '
        f'color="{meta["weatherTextColor"]}"{font_attr} '
        "textExp=\"@weather_temp_clean+'°'\" visibility=\"#has_weather_temp\"/>\n"
        "</Icon>\n"
    ).encode("utf-8")


def _put_all(archive, files: list[tuple[str, bytes]]) -> bool:
    for path, data in files:
        if not archive.put_bytes(path, data, deflate=path.endswith(".xml")):
            return False
    return True


def _build_hw_weather_backing_card(sunny_png: bytes) -> bytes | None:
    try:
        with Image.open(BytesIO(sunny_png)) as im:
            px = im.convert("RGBA").tobytes()
    except Exception:
        return None
    lum_sum = 0.0
    count = 0
    for i in range(0, len(px), 4):
        if px[i + 3] > 32:
            lum_sum += 0.2126 * px[i] + 0.7152 * px[i + 1] + 0.0722 * px[i + 2]
            count += 1
    if count == 0:
        return None
    avg_lum = lum_sum / count
    fill_hex = "#EB252A34" if avg_lum >= 140.0 else "#F2F5F2ED"
    border_hex = "#24FFFFFF" if avg_lum >= 140.0 else "#1C1F2937"
    try:
        from theme_full_huawei_honor import render_rounded_card_png
    except ImportError:
        from .theme_full_huawei_honor import render_rounded_card_png
    return render_rounded_card_png(HW_SIZE, 10, 38.0, fill_hex, border_hex)


def _render_fancy_calendar_files(apk: ZipFile, size: int,
                                 include_miui_extra: bool, meta: dict,
                                 inset: int = 0, is_color_os: bool = False) -> list[tuple[str, bytes]] | None:
    img_subdir = "images/drawable-xxhdpi/" if is_color_os else ""
    files: list[tuple[str, bytes]] = []
    if use_styled_calendar(apk, meta):
        for day in range(1, 32):
            files.append((f"{img_subdir}calendar_d_{day}.png", render_styled_calendar_png(apk, day, size, inset, meta)))
        files.append(("manifest.xml", _calendar_sprite_manifest(size, include_miui_extra, is_color_os)))
        return files
    if has_full_calendar_sprites(apk):
        for day in range(1, 32):
            files.append((f"{img_subdir}calendar_d_{day}.png", _render_asset_png(apk, f"calendar_d{day}", size, inset)))
        files.append(("manifest.xml", _calendar_sprite_manifest(size, include_miui_extra, is_color_os)))
        return files
    if has_asset(apk, CALENDAR_BG):
        bg_key = _resolve_calendar_bg_key(apk, CALENDAR_BG_COLOROS if is_color_os else CALENDAR_BG_MIUI)
        files.append((f"{img_subdir}icon_bg.png", _render_asset_png(apk, bg_key, size, inset)))
        has_digits = has_all_calendar_digits(apk)
        if has_digits:
            for d in range(10):
                files.append((f"{img_subdir}date_{d}.png", _render_asset_png(apk, f"dynamic/calendar_digit_{d}.png", size, inset)))
        files.append(("manifest.xml", _calendar_bg_manifest(size, include_miui_extra, has_digits, meta, is_color_os)))
        return files
    return None


def _render_fancy_clock_files(apk: ZipFile, size: int, include_miui_extra: bool,
                              bg_name: str = "icon_bg.png", hour_name: str = "clock_hour.png",
                              minute_name: str = "clock_minute.png", inset: int = 0) -> list[tuple[str, bytes]] | None:
    if not has_clock_assets(apk):
        return None
    has_bg = has_asset(apk, CLOCK_BG)
    has_second = has_asset(apk, CLOCK_SECOND)
    files: list[tuple[str, bytes]] = [
        (bg_name, _render_asset_png(apk, CLOCK_BG if has_bg else CLOCK_DIAL, size, inset)),
    ]
    if has_bg:
        files.append(("clock_dial.png", _render_asset_png(apk, CLOCK_DIAL, size, inset)))
    files.append((hour_name, _render_asset_png(apk, CLOCK_HOUR, size, inset)))
    files.append((minute_name, _render_asset_png(apk, CLOCK_MINUTE, size, inset)))
    if has_second:
        files.append(("clock_second.png", _render_asset_png(apk, CLOCK_SECOND, size, inset)))
    files.append(("manifest.xml", _clock_manifest(size, include_miui_extra, has_bg, has_second, bg_name, hour_name, minute_name)))
    return files


def _write_color_clock(apk: ZipFile, inner, directory: str, size: int, inset: int = 0) -> bool:
    if not has_clock_assets(apk):
        return False
    img_dir = f"{directory}/images/drawable-xxhdpi/"
    dial_png = _render_asset_png(apk, CLOCK_DIAL, size, inset)
    bg_png = _alpha_composite_pngs(_render_asset_png(apk, CLOCK_BG, size, inset), dial_png) if has_asset(apk, CLOCK_BG) else dial_png
    files = [
        (img_dir + "clock_day_bg.png", bg_png),
        (img_dir + "clock_day_hour.png", _render_asset_png(apk, CLOCK_HOUR, size, inset)),
        (img_dir + "clock_day_minute.png", _render_asset_png(apk, CLOCK_MINUTE, size, inset)),
        (f"{directory}/manifest.xml", _color_clock_manifest(size)),
    ]
    return _put_all(inner, files)


def _write_miui_weather(apk: ZipFile, inner, meta: dict, inset: int = 0) -> bool:
    if not has_asset(apk, WEATHER_KEYS[0]):
        return False
    payload: list[tuple[str, bytes]] = []
    for idx, key in enumerate(WEATHER_KEYS):
        chosen = key if has_asset(apk, key) else WEATHER_KEYS[0]
        payload.append((f"weather_{idx}.png", _render_asset_png(apk, chosen, MIUI_SIZE, inset)))
    font_bytes = _read_asset_bytes(apk, DIGITS_FONT) if has_dynamic_font(apk) else None
    has_font = bool(font_bytes)
    if has_font and font_bytes is not None:
        payload.append(("digits.ttf", font_bytes))
    payload.append(("manifest.xml", _weather_manifest(meta, has_font, font_bytes)))
    files = [
        (f"fancy_icons/{pkg}/{rel}", raw)
        for pkg in ("com.miui.weather2", "com.miui.weather")
        for rel, raw in payload
    ]
    return _put_all(inner, files)


def write_inner_dynamic(apk: ZipFile, inner, fmt: str, vivo_style=None, vivo_legacy_1x1_hands: bool = True) -> int:
    if fmt == "magisk" and vivo_style is True:
        return _write_vivo_dynamic_to_prefix(apk, inner, "dynamic_icon/", 240, vivo_legacy_1x1_hands=vivo_legacy_1x1_hands)
    meta = load_meta(apk)
    groups = 0

    if fmt in ("mtz", "magisk"):
        cal_payload = _render_fancy_calendar_files(apk, MIUI_SIZE, True, meta, inset=MIUI_INSET)
        if cal_payload:
            cal_files = [
                (f"fancy_icons/{pkg}/{rel}", raw)
                for pkg in ("com.android.calendar", "com.xiaomi.calendar")
                for rel, raw in cal_payload
            ]
            if _put_all(inner, cal_files):
                groups += 1
        clk_payload = _render_fancy_clock_files(apk, MIUI_SIZE, True, inset=MIUI_INSET)
        if clk_payload:
            clk_files = [
                (f"fancy_icons/{pkg}/{rel}", raw)
                for pkg in ("com.android.deskclock", "com.miui.deskclock")
                for rel, raw in clk_payload
            ]
            if _put_all(inner, clk_files):
                groups += 1
        if _write_miui_weather(apk, inner, meta, inset=MIUI_INSET):
            groups += 1
        return groups

    if fmt == "theme":
        cal_payload = _render_fancy_calendar_files(
            apk, COLOR_CALENDAR_SIZE, False, meta, inset=COLOR_INSET, is_color_os=True
        )
        if cal_payload:
            # HeyTap 6.3.5 only scans fancy_icons/ic_launcher_calender/images/drawable-xxhdpi/.
            cal_files = [(f"fancy_icons/ic_launcher_calender/{rel}", raw) for rel, raw in cal_payload]
            if _put_all(inner, cal_files):
                groups += 1
        if _write_color_clock(apk, inner, "fancy_icons/ic_launcher_clock", COLOR_CLOCK_SIZE, inset=COLOR_INSET):
            groups += 1
        return groups

    if fmt in ("hwt", "hnt"):
        is_honor = fmt == "hnt"
        hw_inset = 10 if is_honor else 2
        cal_pkg = "com.hihonor.calendar" if is_honor else "com.huawei.calendar"
        clock_pkg = "com.hihonor.deskclock" if is_honor else "com.huawei.deskclock"
        clock_pkgs = (clock_pkg, "com.huawei.deskclock") if is_honor else (clock_pkg,)
        weather_pkg = "com.hihonor.android.totemweather" if is_honor else "com.huawei.android.totemweather"

        cal_payload: list[tuple[str, bytes]] = []
        sprite_calendar_mode = False
        if use_styled_calendar(apk, meta):
            cal_payload = [
                (f"calendar{day}.png", render_styled_calendar_png(apk, day, HW_SIZE, hw_inset, meta))
                for day in range(1, 32)
            ]
            sprite_calendar_mode = True
        elif has_full_calendar_sprites(apk):
            cal_payload = [
                (f"calendar{day}.png", _render_asset_png(apk, f"calendar_d{day}", HW_SIZE, hw_inset))
                for day in range(1, 32)
            ]
            sprite_calendar_mode = True
        elif has_asset(apk, CALENDAR_BG):
            bg = _render_asset_png(apk, _resolve_calendar_bg_key(apk, CALENDAR_BG_HUAWEI), HW_SIZE, hw_inset)
            cal_payload = [
                ("ic_calendar_background.png", bg),
                ("calendar_background.png", bg),
            ]
        if cal_payload:
            if sprite_calendar_mode:
                # Match smartisan173.hwt: 14 transparent weekday masks stop EMUI/MagicOS from drawing weekday text over pre-baked cards.
                blank = _transparent_png_bytes(HW_SIZE)
                for lang in ("ch", "en"):
                    for wd in range(1, 8):
                        cal_payload.append((f"day{wd}_{lang}.png", blank))
            cal_files = [
                (f"dynamic_icons/{pkg}/{rel}", raw)
                for pkg in ("com.android.calendar", cal_pkg)
                for rel, raw in cal_payload
            ]
            if _put_all(inner, cal_files):
                groups += 1

        if has_clock_assets(apk):
            clk_payload: list[tuple[str, bytes]] = []
            dial_png = _render_asset_png(apk, CLOCK_DIAL, HW_SIZE, hw_inset)
            if has_asset(apk, CLOCK_BG):
                dial_png = _alpha_composite_pngs(_render_asset_png(apk, CLOCK_BG, HW_SIZE, hw_inset), dial_png)
            clk_payload.append(("ic_deskclock_dial.png", dial_png))
            hour_png = _render_asset_png(apk, CLOCK_HOUR, HW_SIZE, hw_inset)
            min_png = _render_asset_png(apk, CLOCK_MINUTE, HW_SIZE, hw_inset)
            sec_png = _render_asset_png(apk, CLOCK_SECOND, HW_SIZE, hw_inset) if has_asset(apk, CLOCK_SECOND) else None
            if is_honor:
                # Per dh27sc/glaze: Honor MagicOS uses full 192x192 clock hands and mirrors com.huawei.deskclock.
                clk_payload.append(("ic_deskclock_hour.png", hour_png))
                clk_payload.append(("ic_deskclock_minute.png", min_png))
                if sec_png is not None:
                    clk_payload.append(("ic_deskclock_second.png", sec_png))
            else:
                # Per Theme Studio 10-12 spec: EMUI uses 18x192 hand strips; fit horizontally without clipping silhouettes.
                clk_payload.append(("ic_deskclock_hour.png", _fit_clock_hand_strip_png(hour_png, HW_CLOCK_HAND_W)))
                clk_payload.append(("ic_deskclock_minute.png", _fit_clock_hand_strip_png(min_png, HW_CLOCK_HAND_W)))
                if sec_png is not None:
                    clk_payload.append(("ic_deskclock_second.png", _fit_clock_hand_strip_png(sec_png, HW_CLOCK_HAND_W)))
            # HWT emits analog clock only in com.huawei.deskclock/ (com.android.deskclock/ is digital-only).
            clk_files = [
                (f"dynamic_icons/{pkg}/{rel}", raw)
                for pkg in clock_pkgs
                for rel, raw in clk_payload
            ]
            if _put_all(inner, clk_files):
                groups += 1

        has_w_bg = has_asset(apk, WEATHER_BG)
        has_w_sunny = has_asset(apk, WEATHER_KEYS[0])
        if has_w_bg or has_w_sunny:
            d = f"dynamic_icons/{weather_pkg}"
            w_files: list[tuple[str, bytes]] = []
            # Official HWT 10-12 never ships ic_weather_background.png; keep HNT only when opaque bg is used.
            if is_honor and not (meta.get("weatherBgTransparent") and has_w_sunny):
                hw_weather_bg = _render_asset_png(apk, WEATHER_BG if has_w_bg else WEATHER_KEYS[0], HW_SIZE, hw_inset)
                w_files.append((f"{d}/ic_weather_background.png", hw_weather_bg))
            if has_w_sunny:
                backing_card = None
                rendered_cache: dict[str, bytes] = {}
                if meta.get("weatherBgTransparent"):
                    sunny_probe = _render_asset_png(apk, WEATHER_KEYS[0], HW_SIZE, hw_inset)
                    backing_card = _build_hw_weather_backing_card(sunny_probe)
                    rendered_cache[WEATHER_KEYS[0]] = (
                        _alpha_composite_pngs(backing_card, sunny_probe) if backing_card is not None else sunny_probe
                    )
                for src_key, hw_name in WEATHER_HW_MAP:
                    chosen = src_key if has_asset(apk, src_key) else WEATHER_KEYS[0]
                    if chosen not in rendered_cache:
                        raw = _render_asset_png(apk, chosen, HW_SIZE, hw_inset)
                        rendered_cache[chosen] = (
                            _alpha_composite_pngs(backing_card, raw) if backing_card is not None else raw
                        )
                    w_files.append((f"{d}/{hw_name}", rendered_cache[chosen]))
            if w_files and _put_all(inner, w_files):
                groups += 1
        return groups

    return 0


def write_launcher_module(apk: ZipFile, outer, fmt: str, work_dir: Path, zip_cls) -> bool:
    if not needs_huawei_honor_launcher(apk, fmt):
        return False
    meta = load_meta(apk)
    is_honor = fmt == "hnt"
    module_name = "com.hihonor.android.launcher" if is_honor else "com.huawei.android.launcher"
    root_tag = "resources"
    xml_bytes = (
        f'<?xml version="1.0" encoding="utf-8"?>\n<{root_tag}>\n'
        f'  <color name="calendar_dynamic_date">{meta["calendarDateColor"]}</color>\n'
        f'  <color name="calendar_dynamic">{meta["calendarWeekdayColor"]}</color>\n'
        f'  <color name="calendar_dynamic_shadow">{meta["calendarShadowColor"]}</color>\n'
        f"</{root_tag}>\n"
    ).encode("utf-8")
    mod_path = work_dir / module_name
    with zip_cls(mod_path) as lz:
        if not lz.put_bytes("theme.xml", xml_bytes, deflate=True):
            raise ValueError("无法写入桌面动态日历配置")
        if is_honor and not lz.put_bytes("night/theme.xml", xml_bytes, deflate=True):
            raise ValueError("无法写入荣耀暗色桌面动态日历配置")
    if not outer.put_file(module_name, mod_path):
        raise ValueError(f"导出主题包超出厂商容量上限，无法写入：{module_name}")
    return True


def write_vivo_dynamic(apk: ZipFile, outer, size: int, inset: int, vivo_legacy_1x1_hands: bool = True) -> int:
    return _write_vivo_dynamic_to_prefix(apk, outer, "icons/dynamic_icon/", size, vivo_legacy_1x1_hands=vivo_legacy_1x1_hands)


def _rgb_lum(r: int, g: int, b: int) -> float:
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def _round_half_up(val: float) -> int:
    return int(val + 0.5)


def _adapt_os7_calendar_bg_png(png_bytes: bytes, dark_mode: bool) -> bytes:
    """Adapt OS7 framed calendar_bg_1x1_*.png for hardcoded black (light) / near-white (dark) text."""
    try:
        im = Image.open(BytesIO(png_bytes)).convert("RGBA")
    except Exception:
        return png_bytes
    w, h = im.size
    if w < 32 or h < 32:
        return png_bytes
    px = bytearray(im.tobytes())
    x_start, x_end = int(w * 0.22), int(w * 0.78)
    wy_start, wy_end = int(h * 0.14), int(h * 0.30)
    dy_start, dy_end = int(h * 0.38), int(h * 0.74)

    week_lum_sum = 0.0
    week_count = 0
    for y in range(wy_start, wy_end):
        row = y * w * 4
        for x in range(x_start, x_end):
            o = row + x * 4
            if px[o + 3] >= 200:
                week_lum_sum += _rgb_lum(px[o], px[o + 1], px[o + 2])
                week_count += 1
    date_lum_sum = date_r_sum = date_g_sum = date_b_sum = 0.0
    date_count = 0
    for y in range(dy_start, dy_end):
        row = y * w * 4
        for x in range(x_start, x_end):
            o = row + x * 4
            if px[o + 3] >= 200:
                r, g, b = px[o], px[o + 1], px[o + 2]
                date_lum_sum += _rgb_lum(r, g, b)
                date_r_sum += r
                date_g_sum += g
                date_b_sum += b
                date_count += 1
    if week_count == 0 or date_count == 0:
        return png_bytes
    week_lum = week_lum_sum / week_count
    date_lum = date_lum_sum / date_count
    if not dark_mode and week_lum >= 175.0 and date_lum >= 175.0:
        return png_bytes
    if dark_mode and week_lum <= 95.0 and date_lum <= 95.0:
        return png_bytes

    row_min_x = [w] * h
    row_max_x = [-1] * h
    col_min_y = [h] * w
    col_max_y = [-1] * w
    min_y, max_y = h, -1
    for y in range(h):
        row = y * w * 4
        for x in range(w):
            if px[row + x * 4 + 3] >= 180:
                if x < row_min_x[y]:
                    row_min_x[y] = x
                if x > row_max_x[y]:
                    row_max_x[y] = x
                if y < col_min_y[x]:
                    col_min_y[x] = y
                if y > col_max_y[x]:
                    col_max_y[x] = y
                if y < min_y:
                    min_y = y
                if y > max_y:
                    max_y = y
    card_h = (max_y - min_y + 1) if max_y >= min_y else h

    header_only_light = (not dark_mode) and date_lum >= 175.0 and week_lum < 175.0
    src_px = bytes(px)
    if header_only_light and max_y >= min_y:
        scan_start = min(max_y, min_y + _round_half_up(card_h * 0.16))
        scan_end = min(max_y, min_y + _round_half_up(card_h * 0.44))
        mx0, mx1 = int(w * 0.25), int(w * 0.75)
        light_thresh = min(205.0, date_lum - 22.0)
        first_light_y = -1
        for y in range(scan_start, scan_end + 1):
            row = y * w * 4
            s = 0.0
            c = 0
            for x in range(mx0, mx1):
                o = row + x * 4
                if src_px[o + 3] >= 200:
                    s += _rgb_lum(src_px[o], src_px[o + 1], src_px[o + 2])
                    c += 1
            if c > 0 and (s / c) >= light_thresh:
                first_light_y = y
                break
        header_end_y = min(max_y, first_light_y) if first_light_y > 0 else min(max_y, min_y + _round_half_up(card_h * 0.36))
        boosted_sum = 0.0
        boosted_cnt = 0
        for y in range(wy_start, wy_end):
            row = y * w * 4
            for x in range(x_start, x_end):
                o = row + x * 4
                if src_px[o + 3] >= 200:
                    r, g, b = src_px[o], src_px[o + 1], src_px[o + 2]
                    max_c = max(r, g, b)
                    scale = min(255.0 / max_c, 1.38) if max_c > 0 else 1.0
                    vr = min(255.0, r * scale)
                    vg = min(255.0, g * scale)
                    vb = min(255.0, b * scale)
                    boosted_sum += 0.2126 * vr + 0.7152 * vg + 0.0722 * vb
                    boosted_cnt += 1
        boosted_week_lum = (boosted_sum / boosted_cnt) if boosted_cnt > 0 else week_lum
        t = 0.0 if boosted_week_lum >= 178.0 else max(0.25, min(0.72, (178.0 - boosted_week_lum) / max(1.0, 255.0 - boosted_week_lum)))
        top_rim_end = min_y + max(2, _round_half_up(card_h * 0.05))
        for y in range(min_y, header_end_y):
            if row_max_x[y] < row_min_x[y]:
                continue
            row = y * w * 4
            t_local = (t * 0.70) if y < top_rim_end else t
            for x in range(row_min_x[y], row_max_x[y] + 1):
                o = row + x * 4
                if src_px[o + 3] < 16:
                    continue
                r, g, b = src_px[o], src_px[o + 1], src_px[o + 2]
                max_c = max(r, g, b)
                scale = min(255.0 / max_c, 1.38) if max_c > 0 else 1.0
                vr = min(255.0, r * scale)
                vg = min(255.0, g * scale)
                vb = min(255.0, b * scale)
                px[o] = min(255, max(0, _round_half_up(vr * (1.0 - t_local) + 255.0 * t_local)))
                px[o + 1] = min(255, max(0, _round_half_up(vg * (1.0 - t_local) + 255.0 * t_local)))
                px[o + 2] = min(255, max(0, _round_half_up(vb * (1.0 - t_local) + 255.0 * t_local)))
        out_im = Image.frombytes("RGBA", (w, h), bytes(px))
        buf = BytesIO()
        out_im.save(buf, "PNG", compress_level=6)
        return buf.getvalue()

    border = max(2, _round_half_up(w * 0.055))
    strip_end = _round_half_up(h * 0.10)
    for y in range(h):
        if row_max_x[y] < row_min_x[y]:
            continue
        row = y * w * 4
        for x in range(w):
            o = row + x * 4
            if px[o + 3] < 16:
                continue
            if (x - row_min_x[y] < border or row_max_x[y] - x < border
                    or y - col_min_y[x] < border or col_max_y[x] - y < border):
                continue
            r, g, b = px[o], px[o + 1], px[o + 2]
            if not dark_mode:
                t = 0.88
                tr, tg, tb = 246, 246, 248
            else:
                sat = max(r, g, b) - min(r, g, b)
                t = 0.45 if (y < strip_end and sat >= 45) else 0.88
                tr, tg, tb = 30, 32, 38
            px[o] = min(255, max(0, _round_half_up(r * (1.0 - t) + tr * t)))
            px[o + 1] = min(255, max(0, _round_half_up(g * (1.0 - t) + tg * t)))
            px[o + 2] = min(255, max(0, _round_half_up(b * (1.0 - t) + tb * t)))

    out_im = Image.frombytes("RGBA", (w, h), bytes(px))
    buf = BytesIO()
    out_im.save(buf, "PNG", compress_level=6)
    return buf.getvalue()


def _fill_os7_calendar_full_bleed(png_bytes: bytes) -> bytes:
    """Stretch card-style OriginOS 7 calendar_bg_1x1_*.png to full bleed with opaque corner extension."""
    try:
        im = Image.open(BytesIO(png_bytes)).convert("RGBA")
    except Exception:
        return png_bytes
    w, h = im.size
    if w < 32 or h < 32:
        return png_bytes
    px = im.tobytes()
    min_x, min_y, max_x, max_y = w, h, -1, -1
    for y in range(h):
        row = y * w * 4
        for x in range(w):
            if px[row + x * 4 + 3] >= 16:
                if x < min_x:
                    min_x = x
                if x > max_x:
                    max_x = x
                if y < min_y:
                    min_y = y
                if y > max_y:
                    max_y = y
    if max_x < min_x or max_y < min_y:
        return png_bytes
    if (
        min_x == 0 and min_y == 0 and max_x == w - 1 and max_y == h - 1
        and px[3] >= 250
        and px[(w - 1) * 4 + 3] >= 250
        and px[(h - 1) * w * 4 + 3] >= 250
        and px[((h - 1) * w + w - 1) * 4 + 3] >= 250
    ):
        return png_bytes
    crop_w = max_x - min_x + 1
    crop_h = max_y - min_y + 1
    opaque_cnt = 0
    for y in range(min_y, max_y + 1):
        row = y * w * 4
        for x in range(min_x, max_x + 1):
            if px[row + x * 4 + 3] >= 180:
                opaque_cnt += 1
    if opaque_cnt < crop_w * crop_h * 0.72:
        return png_bytes

    out = bytearray(w * h * 4)
    row_first = [-1] * h
    row_last = [-1] * h
    denom_y = max(1, h - 1)
    denom_x = max(1, w - 1)
    for y in range(h):
        sy = min_y + (y * (crop_h - 1)) / denom_y
        y0 = min(max_y, math.floor(sy))
        y1 = min(max_y, y0 + 1)
        fy = sy - y0
        out_row = y * w * 4
        for x in range(w):
            sx = min_x + (x * (crop_w - 1)) / denom_x
            x0 = min(max_x, math.floor(sx))
            x1 = min(max_x, x0 + 1)
            fx = sx - x0
            w00 = (1.0 - fx) * (1.0 - fy)
            w10 = fx * (1.0 - fy)
            w01 = (1.0 - fx) * fy
            w11 = fx * fy
            i00 = (y0 * w + x0) * 4
            i10 = (y0 * w + x1) * 4
            i01 = (y1 * w + x0) * 4
            i11 = (y1 * w + x1) * 4
            a00, a10, a01, a11 = px[i00 + 3], px[i10 + 3], px[i01 + 3], px[i11 + 3]
            a_out = w00 * a00 + w10 * a10 + w01 * a01 + w11 * a11
            aw00, aw10, aw01, aw11 = w00 * a00, w10 * a10, w01 * a01, w11 * a11
            aw_sum = aw00 + aw10 + aw01 + aw11
            o = out_row + x * 4
            if aw_sum > 0.0:
                r = (aw00 * px[i00] + aw10 * px[i10] + aw01 * px[i01] + aw11 * px[i11]) / aw_sum
                g = (aw00 * px[i00 + 1] + aw10 * px[i10 + 1] + aw01 * px[i01 + 1] + aw11 * px[i11 + 1]) / aw_sum
                b = (aw00 * px[i00 + 2] + aw10 * px[i10 + 2] + aw01 * px[i01 + 2] + aw11 * px[i11 + 2]) / aw_sum
                out[o] = min(255, max(0, _round_half_up(r)))
                out[o + 1] = min(255, max(0, _round_half_up(g)))
                out[o + 2] = min(255, max(0, _round_half_up(b)))
            ai = min(255, max(0, _round_half_up(a_out)))
            out[o + 3] = ai
            if ai >= 250:
                if row_first[y] < 0:
                    row_first[y] = x
                row_last[y] = x
    for y in range(h):
        if row_first[y] < 0:
            continue
        out_row = y * w * 4
        first, last = row_first[y], row_last[y]
        fo, lo = out_row + first * 4, out_row + last * 4
        for x in range(first):
            o = out_row + x * 4
            out[o], out[o + 1], out[o + 2], out[o + 3] = out[fo], out[fo + 1], out[fo + 2], 255
        for x in range(last + 1, w):
            o = out_row + x * 4
            out[o], out[o + 1], out[o + 2], out[o + 3] = out[lo], out[lo + 1], out[lo + 2], 255
        for x in range(first, last + 1):
            o = out_row + x * 4
            if out[o + 3] < 250:
                ref = fo if (x - first <= last - x) else lo
                out[o], out[o + 1], out[o + 2], out[o + 3] = out[ref], out[ref + 1], out[ref + 2], 255
    for y in range(h):
        if row_first[y] >= 0:
            continue
        src_y, best_d = -1, h
        for cy in range(h):
            if row_first[cy] >= 0:
                d = abs(cy - y)
                if d < best_d:
                    best_d, src_y = d, cy
        if src_y >= 0:
            out[y * w * 4 : (y + 1) * w * 4] = out[src_y * w * 4 : (src_y + 1) * w * 4]
    out_im = Image.frombytes("RGBA", (w, h), bytes(out))
    buf = BytesIO()
    out_im.save(buf, "PNG", compress_level=6)
    return buf.getvalue()


def _vivo_calendar_bg_files(apk: ZipFile, cal_dir: str, size: int, dyn_inset: int) -> list[tuple[str, bytes]]:
    light = _render_asset_png(apk, CALENDAR_BG, size, dyn_inset)
    dark = _render_asset_png(apk, CALENDAR_BG_DARK, size, dyn_inset) if has_asset(apk, CALENDAR_BG_DARK) else light
    if has_asset(apk, CALENDAR_BG_VIVO):
        os7_light_0 = _render_asset_png(apk, CALENDAR_BG_VIVO, size, dyn_inset)
        os7_light_1 = (
            _render_asset_png(apk, CALENDAR_BG_VIVO_AGENDA, size, dyn_inset)
            if has_asset(apk, CALENDAR_BG_VIVO_AGENDA) else os7_light_0
        )
    else:
        os7_light_0 = _adapt_os7_calendar_bg_png(light, False)
        os7_light_1 = os7_light_0
    if has_asset(apk, CALENDAR_BG_VIVO_DARK):
        os7_dark_0 = _render_asset_png(apk, CALENDAR_BG_VIVO_DARK, size, dyn_inset)
        os7_dark_1 = (
            _render_asset_png(apk, CALENDAR_BG_VIVO_DARK_AGENDA, size, dyn_inset)
            if has_asset(apk, CALENDAR_BG_VIVO_DARK_AGENDA) else os7_dark_0
        )
    else:
        os7_dark_0 = _adapt_os7_calendar_bg_png(dark, True)
        os7_dark_1 = os7_dark_0
    os7_light_0 = _fill_os7_calendar_full_bleed(os7_light_0)
    os7_light_1 = os7_light_0 if os7_light_1 is os7_light_0 else _fill_os7_calendar_full_bleed(os7_light_1)
    os7_dark_0 = _fill_os7_calendar_full_bleed(os7_dark_0)
    os7_dark_1 = os7_dark_0 if os7_dark_1 is os7_dark_0 else _fill_os7_calendar_full_bleed(os7_dark_1)
    # Include OS4 legacy (calendar_bg, calendar_bg_update, calendar_bg_0/1) and OS7 (calendar_bg_1x1_0/1 + dark/).
    return [
        (cal_dir + "calendar_bg.png", light),
        (cal_dir + "calendar_bg_update.png", light),
        (cal_dir + "calendar_bg_0.png", light),
        (cal_dir + "calendar_bg_1.png", light),
        (cal_dir + "calendar_bg_1x1_0.png", os7_light_0),
        (cal_dir + "calendar_bg_1x1_1.png", os7_light_1),
        (cal_dir + "dark/calendar_bg_1x1_0.png", os7_dark_0),
        (cal_dir + "dark/calendar_bg_1x1_1.png", os7_dark_1),
    ]


def _write_vivo_dynamic_to_prefix(apk: ZipFile, outer, base_prefix: str, size: int,
                                  vivo_legacy_1x1_hands: bool = True) -> int:
    meta = load_meta(apk)
    groups = 0
    # Match normalized static icon fill inside OriginOS dynamic cells (320->4px, 240->3px, 192->2px).
    dyn_inset = 4 if size >= 300 else (3 if size >= 240 else 2)
    # BBKLauncher2 n0/c.java (OS4) & n1/c.java (OS7) scale clock manifest offsets by screen-resolution
    # factor (1.0 at 1080p, 1.1667 at 1260p, 1.3333 at 1440p), not icon canvas size; keep -120 for 240/320.
    clock_offset = -(size * 3 // 8) if size >= 300 else -(size // 2)

    # 1. Live calendar: styled dynamic sprites or 31-day sprites take precedence for OS4 (<dateimage>true</dateimage>),
    #    AND whenever CALENDAR_BG exists we always also emit blank OS7 calendar_bg_* + dark/ layers (OS7 ignores dateimage).
    cal_dir = base_prefix + "com.bbk.calendar/"
    if use_styled_calendar(apk, meta):
        cal_files = [
            (f"{cal_dir}{day}.png", render_styled_calendar_png(apk, day, size, dyn_inset, meta))
            for day in range(1, 32)
        ]
        if has_asset(apk, CALENDAR_BG):
            cal_files.extend(_vivo_calendar_bg_files(apk, cal_dir, size, dyn_inset))
        manifest = (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            '<ICON Version="3">\n'
            "  <calendar>false</calendar>\n"
            "  <vivodefault>false</vivodefault>\n"
            "  <dateimage>true</dateimage>\n"
            "  <calendartweek>false</calendartweek>\n"
            "  <weektextsize>0</weektextsize>\n"
            "  <weektopoffset>-300</weektopoffset>\n"
            "  <calendardate>true</calendardate>\n"
            "</ICON>\n"
        ).encode("utf-8")
        cal_files.append((cal_dir + "manifest.xml", manifest))
        if _put_all(outer, cal_files):
            groups += 1
    elif has_full_calendar_sprites(apk):
        cal_files = [
            (f"{cal_dir}{day}.png", _render_asset_png(apk, f"calendar_d{day}", size, dyn_inset))
            for day in range(1, 32)
        ]
        if has_asset(apk, CALENDAR_BG):
            cal_files.extend(_vivo_calendar_bg_files(apk, cal_dir, size, dyn_inset))
        manifest = (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            '<ICON Version="3">\n'
            "  <calendar>false</calendar>\n"
            "  <vivodefault>false</vivodefault>\n"
            "  <dateimage>true</dateimage>\n"
            "  <calendartweek>false</calendartweek>\n"
            "  <weektextsize>0</weektextsize>\n"
            "  <weektopoffset>-300</weektopoffset>\n"
            "  <calendardate>true</calendardate>\n"
            "</ICON>\n"
        ).encode("utf-8")
        cal_files.append((cal_dir + "manifest.xml", manifest))
        if _put_all(outer, cal_files):
            groups += 1
    elif has_asset(apk, CALENDAR_BG):
        week_rgb = _hex_to_rgb_int(meta["calendarWeekdayColor"])
        date_rgb = _hex_to_rgb_int(meta["calendarDateColor"])
        manifest = (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            '<ICON Version="3">\n'
            "  <calendar>false</calendar>\n"
            "  <vivodefault>false</vivodefault>\n"
            "  <dateimage>false</dateimage>\n"
            "  <calendartweek>true</calendartweek>\n"
            f"  <weektextcolor>{week_rgb}</weektextcolor>\n"
            "  <calendardate>true</calendardate>\n"
            f"  <datetextcolor>{date_rgb}</datetextcolor>\n"
            "</ICON>\n"
        ).encode("utf-8")
        cal_files = _vivo_calendar_bg_files(apk, cal_dir, size, dyn_inset)
        cal_files.append((cal_dir + "manifest.xml", manifest))
        if _put_all(outer, cal_files):
            groups += 1

    # 2. Live clock: both OS4 & OS7 disable all clock paths when <enableClock> is false.
    #    - OS7 framed styles (1,2,5,6,7 incl. Fold 6 default style/1) & morph load *_2x2*.png (+ dark/) at +180/0/0.
    #    - 1x1 clock_{hour,minute,dial_center}.png conflict: OS4 non-explore uses +180/+180/+180 while OS7 open styles (3,4,8)
    #      use +180/0/0 — controlled by vivo_legacy_1x1_hands.
    #    - OS7 q3/a.java:863 requires all 4 bitmaps incl. clock_dial_center*; emit transparent stub when !has_second.
    if has_clock_assets(apk):
        clk_dir = base_prefix + "com.android.BBKClock/"
        has_second = has_asset(apk, CLOCK_SECOND)
        hand_1x1_angle = 180 if vivo_legacy_1x1_hands else 0
        dial_png = _render_asset_png(apk, CLOCK_DIAL, size, dyn_inset, 0)
        if has_asset(apk, CLOCK_BG):
            dial_png = _alpha_composite_pngs(_render_asset_png(apk, CLOCK_BG, size, dyn_inset, 0), dial_png)
        hour_180 = _render_asset_png(apk, CLOCK_HOUR, size, dyn_inset, 180)
        min_1x1 = _render_asset_png(apk, CLOCK_MINUTE, size, dyn_inset, hand_1x1_angle)
        min_0 = min_1x1 if hand_1x1_angle == 0 else _render_asset_png(apk, CLOCK_MINUTE, size, dyn_inset, 0)
        if has_second:
            center_1x1 = _render_asset_png(apk, CLOCK_SECOND, size, dyn_inset, hand_1x1_angle)
            center_0 = center_1x1 if hand_1x1_angle == 0 else _render_asset_png(apk, CLOCK_SECOND, size, dyn_inset, 0)
        else:
            stub = _transparent_png_bytes(size)
            center_1x1 = stub
            center_0 = stub
        clk_files = [
            # OS4 legacy + OS7 open styles (3,4,8) 1x1
            (clk_dir + "clock_dial.png", dial_png),
            (clk_dir + "clock_dial_update.png", dial_png),
            (clk_dir + "clock_dial_0.png", dial_png),
            (clk_dir + "clock_dial_1.png", dial_png),
            (clk_dir + "clock_hour.png", hour_180),
            (clk_dir + "clock_minute.png", min_1x1),
            (clk_dir + "clock_dial_center.png", center_1x1),
            # OS7 framed styles (1,2,5,6,7) & morph (+ dark/) — always +180/0/0
            (clk_dir + "clock_dial_2x2_0.png", dial_png),
            (clk_dir + "clock_dial_2x2_1.png", dial_png),
            (clk_dir + "clock_hour_2x2.png", hour_180),
            (clk_dir + "clock_minute_2x2.png", min_0),
            (clk_dir + "clock_dial_center_2x2.png", center_0),
            (clk_dir + "dark/clock_dial_2x2_0.png", dial_png),
            (clk_dir + "dark/clock_dial_2x2_1.png", dial_png),
            (clk_dir + "dark/clock_hour_2x2.png", hour_180),
            (clk_dir + "dark/clock_minute_2x2.png", min_0),
            (clk_dir + "dark/clock_dial_center_2x2.png", center_0),
        ]
        sec_flag = "true" if has_second else "false"
        # OS4–6 (SDK<=36) loads custom clock hands from /data/bbkcore/theme/ and ticks;
        # OS7+ (SDK>=37) hardcodes /system/etc/theme/style/1/ and freezes hands on third-party themes.
        enable_clock = "true" if vivo_legacy_1x1_hands else "false"
        manifest = (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            '<ICON Version="3">\n'
            f"  <enableClock>{enable_clock}</enableClock>\n"
            f"  <enableSecond>{sec_flag}</enableSecond>\n"
            f"  <hourleftoffset>{clock_offset}</hourleftoffset>\n"
            f"  <hourtopoffset>{clock_offset}</hourtopoffset>\n"
            f"  <minleftoffset>{clock_offset}</minleftoffset>\n"
            f"  <mintopoffset>{clock_offset}</mintopoffset>\n"
            f"  <centerleftoffset>{clock_offset}</centerleftoffset>\n"
            f"  <centertopoffset>{clock_offset}</centertopoffset>\n"
            "</ICON>\n"
        ).encode("utf-8")
        clk_files.append((clk_dir + "manifest.xml", manifest))
        if _put_all(outer, clk_files):
            groups += 1

    # 3. Live weather: Vivo OriginOS v3 spec aligned with BBKLauncher2 j0(3) defaults (white #FFFFFF, offset 0, size 48/44).
    #    Also emit CN OS7 framed-style filenames dynamic_weather_<state>_1x1.png + dark/dynamic_weather_<state>_1x1.png.
    if has_asset(apk, WEATHER_KEYS[0]):
        w_dir = base_prefix + "com.vivo.weather/"
        w_files: list[tuple[str, bytes]] = []
        for src_key, dst_name in VIVO_WEATHER_MAP:
            if has_asset(apk, src_key):
                sprite_bytes = _render_vivo_weather_png(apk, src_key, size, dyn_inset)
                name_1x1 = dst_name.replace(".png", "_1x1.png")
                w_files.append((w_dir + dst_name, sprite_bytes))
                w_files.append((w_dir + name_1x1, sprite_bytes))
                w_files.append((w_dir + "dark/" + name_1x1, sprite_bytes))
        bg_key = WEATHER_BG if has_asset(apk, WEATHER_BG) else WEATHER_KEYS[0]
        vivo_weather_bg = (
            _transparent_png_bytes(size)
            if meta.get("weatherBgTransparent")
            else _render_asset_png(apk, bg_key, size, dyn_inset, 0)
        )
        w_files.append((w_dir + "dynamic_weather_bg.png", vivo_weather_bg))
        w_files.append((w_dir + "dynamic_weather_degree.png", VIVO_WEATHER_DEGREE_PNG))
        w_files.append((w_dir + "dynamic_weather_minus.png", VIVO_WEATHER_MINUS_PNG))
        # BBKLauncher2 17.0.0.474 n1/d.java:685 hardcodes /system/etc/theme/style/1/ via g.j0(),
        # so OriginOS 7+ must emit weatherEnabled=false to fall back to the theme's static weather icon;
        # OriginOS 4–6 still supports custom dynamic weather sprites.
        weather_enabled = "true" if vivo_legacy_1x1_hands else "false"
        manifest = (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            '<ICON Version="3">\n'
            f"  <weatherEnabled>{weather_enabled}</weatherEnabled>\n"
            "  <version>3</version>\n"
            "  <degreetextsize>64</degreetextsize>\n"
            "  <degreetextcolor>16777215</degreetextcolor>\n"
            "  <degreetextcolorcloudy>16777215</degreetextcolorcloudy>\n"
            "  <degreetextcolorfog>16777215</degreetextcolorfog>\n"
            "  <degreetextcolorhaze>16777215</degreetextcolorhaze>\n"
            "  <degreetextcolorovercast>16777215</degreetextcolorovercast>\n"
            "  <degreetextcolorrain>16777215</degreetextcolorrain>\n"
            "  <degreetextcolorsnow>16777215</degreetextcolorsnow>\n"
            "  <degreetextcolorsun>16777215</degreetextcolorsun>\n"
            "  <degreetextcolorthunder>16777215</degreetextcolorthunder>\n"
            "  <weatherleftoffset>0</weatherleftoffset>\n"
            "  <weathertopoffset>0</weathertopoffset>\n"
            "  <degreeleftoffset>4</degreeleftoffset>\n"
            "  <degreetopoffset>2</degreetopoffset>\n"
            "  <temperatureleftoffset>-23</temperatureleftoffset>\n"
            "  <temperaturetopoffset>-48</temperaturetopoffset>\n"
            "  <tempnumtextsize>54</tempnumtextsize>\n"
            "  <tempoctextsize>30</tempoctextsize>\n"
            "  <tempnumfontweight>60</tempnumfontweight>\n"
            "  <tempocfontweight>280</tempocfontweight>\n"
            "  <tempnumandcoffset>2</tempnumandcoffset>\n"
            "  <tempctopoffset>0</tempctopoffset>\n"
            "  <tempoctopdelta>0</tempoctopdelta>\n"
            "  <temperatureleftoffset_46>-21</temperatureleftoffset_46>\n"
            "  <temperaturetopoffset_46>-50</temperaturetopoffset_46>\n"
            "  <tempnumtextsize_46>55</tempnumtextsize_46>\n"
            "  <tempoctextsize_46>33</tempoctextsize_46>\n"
            "  <tempctopoffset_46>2</tempctopoffset_46>\n"
            "  <tempoctopdelta_46>2</tempoctopdelta_46>\n"
            "  <tempnumandcoffset_46>2</tempnumandcoffset_46>\n"
            "  <background>dynamic_weather_bg.png</background>\n"
            "</ICON>\n"
        ).encode("utf-8")
        w_files.append((w_dir + "manifest.xml", manifest))
        if _put_all(outer, w_files):
            groups += 1

    return groups


def _load_meta_from_dir(dynamic_src: Path) -> dict:
    meta_path = dynamic_src / "meta.json"
    text = meta_path.read_text(encoding="utf-8", errors="ignore") if meta_path.is_file() else ""
    return _parse_meta_text(text)


def stage_apk_dynamic_resources(dynamic_src: Path, res_dir: Path) -> int:
    """Generate OnePlus/ColorOS native res/raw/{calendar,clock,weather}.xml + 192x192 drawable-xxhdpi/ic_dynamic_*.png."""
    if not dynamic_src.is_dir():
        return 0
    meta = _load_meta_from_dir(dynamic_src)
    resample = Image.Resampling.LANCZOS if meta.get("calendarAntiAlias", True) else Image.Resampling.NEAREST
    xxhdpi_dir = res_dir / "drawable-xxhdpi"
    raw_dir = res_dir / "raw"
    groups = 0

    def _open_192(src_name: str) -> Image.Image:
        with Image.open(dynamic_src / src_name) as im:
            return im.convert("RGBA").resize((COLOR_SIZE, COLOR_SIZE), resample)

    def _save_drawable(src_name: str, res_stem: str):
        xxhdpi_dir.mkdir(parents=True, exist_ok=True)
        _open_192(src_name).save(xxhdpi_dir / f"{res_stem}.png", "PNG", compress_level=6)

    cal_bg = dynamic_src / "calendar_bg.png"
    if cal_bg.is_file() and not cal_bg.is_symlink():
        _save_drawable("calendar_bg.png", "ic_dynamic_calendar")
        cal_dark = dynamic_src / "calendar_bg_dark.png"
        if cal_dark.is_file() and not cal_dark.is_symlink() and cal_dark.read_bytes() != cal_bg.read_bytes():
            night_dir = res_dir / "drawable-night-xxhdpi"
            night_dir.mkdir(parents=True, exist_ok=True)
            _open_192("calendar_bg_dark.png").save(night_dir / "ic_dynamic_calendar.png", "PNG", compress_level=6)
        cal_off_x = int(round((float(meta["calendarDateX"]) - 0.5) * 60))
        cal_off_y = int(round((float(meta["calendarDateY"]) - 0.5) * 60))
        cal_size = max(16, min(26, int(round(float(meta["calendarDateSize"]) * 60))))
        cal_font = "sans-serif"
        digits_ttf = dynamic_src / "digits.ttf"
        if digits_ttf.is_file() and not digits_ttf.is_symlink():
            font_dir = res_dir / "font"
            font_dir.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(digits_ttf, font_dir / "dynamic_digits.ttf")
            cal_font = "dynamic_digits"
        raw_dir.mkdir(parents=True, exist_ok=True)
        (raw_dir / "calendar.xml").write_text(
            '<?xml version="1.0" encoding="utf-8"?>\n'
            "<resources>\n"
            '  <item type="drawable" key="background">\n'
            '    <drawable value="" res="ic_dynamic_calendar"/>\n'
            "  </item>\n"
            f'  <item type="text" key="day" alignX="center" alignY="center" offsetX="{cal_off_x}dp" offsetY="{cal_off_y}dp" '
            f'textSize="{cal_size}dp" font="{cal_font}" font_typeface="BOLD" color="{meta["calendarDateColor"]}"/>\n'
            "</resources>\n",
            encoding="utf-8",
        )
        groups += 1

    clk_files = ("clock_dial.png", "clock_hour.png", "clock_minute.png")
    if all((dynamic_src / n).is_file() and not (dynamic_src / n).is_symlink() for n in clk_files):
        xxhdpi_dir.mkdir(parents=True, exist_ok=True)
        clk_bg_path = dynamic_src / "clock_bg.png"
        if clk_bg_path.is_file() and not clk_bg_path.is_symlink():
            clk_bg_im = _open_192("clock_bg.png")
            clk_bg_im.alpha_composite(_open_192("clock_dial.png"))
            clk_bg_im.save(xxhdpi_dir / "ic_dynamic_clock_background.png", "PNG", compress_level=6)
        else:
            _save_drawable("clock_dial.png", "ic_dynamic_clock_background")
        _save_drawable("clock_hour.png", "ic_dynamic_clock_hour_hand")
        _save_drawable("clock_minute.png", "ic_dynamic_clock_minute_hand")
        sec_path = dynamic_src / "clock_second.png"
        has_second = sec_path.is_file() and not sec_path.is_symlink()
        sec_xml = ""
        if has_second:
            _save_drawable("clock_second.png", "ic_dynamic_clock_second_hand")
            sec_xml = (
                '  <item type="drawable" key="second_hand">\n'
                '    <drawable value="" res="ic_dynamic_clock_second_hand"/>\n'
                "  </item>\n"
            )
        raw_dir.mkdir(parents=True, exist_ok=True)
        (raw_dir / "clock.xml").write_text(
            '<?xml version="1.0" encoding="utf-8"?>\n'
            "<resources>\n"
            '  <item type="drawable" key="background">\n'
            '    <drawable value="" res="ic_dynamic_clock_background"/>\n'
            "  </item>\n"
            '  <item type="drawable" key="hour_hand">\n'
            '    <drawable value="" res="ic_dynamic_clock_hour_hand"/>\n'
            "  </item>\n"
            '  <item type="drawable" key="minute_hand">\n'
            '    <drawable value="" res="ic_dynamic_clock_minute_hand"/>\n'
            "  </item>\n"
            f"{sec_xml}"
            "</resources>\n",
            encoding="utf-8",
        )
        groups += 1

    sunny = dynamic_src / "weather_sunny.png"
    if sunny.is_file() and not sunny.is_symlink():
        present_res: dict[str, str] = {}
        pill_y = min(0.86, max(0.14, float(meta["weatherPillY"])))
        w_off_y = int(round((pill_y - 0.5) * 60))
        xxhdpi_dir.mkdir(parents=True, exist_ok=True)
        for src_name, res_stem in APK_WEATHER_MAP:
            p = dynamic_src / src_name
            if p.is_file() and not p.is_symlink():
                composed = _composite_weather_pill(_open_192(src_name), COLOR_SIZE, 0, meta, pill_y)
                composed.save(xxhdpi_dir / f"{res_stem}.png", "PNG", compress_level=6)
                present_res[src_name] = res_stem

        def _pick(src_name: str) -> str:
            return present_res.get(src_name, "ic_dynamic_weather_sunny")

        code_entries = (
            ("", _pick("weather_sunny.png")),
            ("1001", _pick("weather_sunny.png")),
            ("1002", _pick("weather_sunny.png")),
            ("1003", _pick("weather_cloudy.png")),
            ("1004", _pick("weather_overcast.png")),
            ("1005", _pick("weather_rain.png")),
            ("1006", _pick("weather_rain.png")),
            ("1007", _pick("weather_rain.png")),
            ("1008", _pick("weather_heavy_rain.png")),
            ("1009", _pick("weather_heavy_rain.png")),
            ("1010", _pick("weather_snow.png")),
            ("1011", _pick("weather_snow.png")),
            ("1012", _pick("weather_snow.png")),
            ("1013", _pick("weather_snow.png")),
            ("1014", _pick("weather_snow.png")),
            ("1015", _pick("weather_thunder.png")),
            ("1016", _pick("weather_fog.png")),
            ("1017", _pick("weather_fog.png")),
            ("1018", _pick("weather_fog.png")),
            ("1019", _pick("weather_fog.png")),
            ("1020", _pick("weather_night_clear.png")),
            ("1021", _pick("weather_night_cloudy.png")),
            ("9999", _pick("weather_sunny.png")),
        )
        w_text_size = max(10, min(18, int(round(float(meta["weatherTextSize"]) * 86))))
        w_raw_rgba = _parse_argb_rgba(meta["weatherTextColor"])
        w_lum = 0.2126 * w_raw_rgba[0] + 0.7152 * w_raw_rgba[1] + 0.0722 * w_raw_rgba[2]
        # Capsule is always normalized to a high-contrast dark fill, so keep light text only when clearly readable.
        w_text_color = meta["weatherTextColor"] if w_lum > 140.0 else "#FFFFFFFF"
        lines = [
            '<?xml version="1.0" encoding="utf-8"?>',
            "<resources>",
            '  <item type="drawable" key="background">',
            *(f'    <drawable value="{code}" res="{stem}"/>' for code, stem in code_entries),
            "  </item>",
            f'  <item type="text" key="temp" alignX="center" alignY="center" offsetX="0dp" offsetY="{w_off_y}dp" '
            f'textSize="{w_text_size}dp" font="sans-serif" font_typeface="BOLD" color="{w_text_color}"/>',
            "</resources>",
        ]
        raw_dir.mkdir(parents=True, exist_ok=True)
        (raw_dir / "weather.xml").write_text("\n".join(lines) + "\n", encoding="utf-8")
        groups += 1

    return groups
