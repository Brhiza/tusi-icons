#!/usr/bin/env python3
"""Generate and verify 288x288 3-layer unadapted icon masks for ALL 31 Tusi styles.

All shapes, fill ratios (280/288 = 0.972 for full-bleed styles, 0.95-0.96 for
craft/pixel/plateless styles), rims, and overlays are derived directly from the
empirically audited adapted icons in `toast-worktrees/<style>/res/drawable-nodpi/`
and official specs in `tusi-icons-studio/studio/styles.json` + `ios6_mask.py`.

Each style directory `assets/masks/<style>/` contains:
- back.png  : 288x288 RGBA background plate
- cut.png   : 288x288 RGBA positive-polarity cutout (interior alpha=255, exterior alpha=0)
- upon.png  : 288x288 RGBA top overlay (bevel, gloss, stitch, lead line, pixel outline, etc.)
- meta.json : {"scale": float, "innerPad": float}
"""
from __future__ import annotations

import argparse
import json
import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[1]
MASKS_DIR = ROOT / "assets" / "masks"

SUPERSAMPLE = 576
OUT_SIZE = 288
FULL_FILL = 278.0 / 288.0  # Aligns Lanczos-antialiased bbox cleanly to ~280/288 (0.972)


# ---------------------------------------------------------------------------
# Low-level SDF & compositing helpers (float32, 0..1 RGBA)
# ---------------------------------------------------------------------------

def _coords(size: int = SUPERSAMPLE) -> tuple[np.ndarray, np.ndarray]:
    lin = (np.arange(size, dtype=np.float32) + 0.5) / size * 2.0 - 1.0
    yy, xx = np.meshgrid(lin, lin, indexing="ij")
    return xx, yy


def _clamp01(x: np.ndarray) -> np.ndarray:
    return np.clip(x, 0.0, 1.0)


def _hex(h: str, alpha: float = 1.0) -> np.ndarray:
    h = h.lstrip("#")
    return np.array([int(h[0:2], 16) / 255.0, int(h[2:4], 16) / 255.0, int(h[4:6], 16) / 255.0, alpha], dtype=np.float32)


def _new_canvas(size: int = SUPERSAMPLE) -> np.ndarray:
    return np.zeros((size, size, 4), dtype=np.float32)


def _sdf_circle(xx: np.ndarray, yy: np.ndarray, r: float) -> np.ndarray:
    return np.sqrt(xx * xx + yy * yy) - r


def _sdf_round_rect(xx: np.ndarray, yy: np.ndarray, half: float, r: float) -> np.ndarray:
    qx = np.abs(xx) - (half - r)
    qy = np.abs(yy) - (half - r)
    outside = np.sqrt(np.maximum(qx, 0.0) ** 2 + np.maximum(qy, 0.0) ** 2)
    inside = np.minimum(np.maximum(qx, qy), 0.0)
    return outside + inside - r


def _sdf_superellipse(xx: np.ndarray, yy: np.ndarray, half: float, exp: float = 4.2) -> np.ndarray:
    """Euclidean-normalized superellipse SDF so edge/stroke widths stay uniform."""
    ax = np.maximum(np.abs(xx) / half, 1e-6)
    ay = np.maximum(np.abs(yy) / half, 1e-6)
    p = ax ** exp + ay ** exp
    f = p ** (1.0 / exp) - 1.0
    inv = 1.0 / exp - 1.0
    coeff = (p ** inv) / half
    gx = coeff * (ax ** (exp - 1.0))
    gy = coeff * (ay ** (exp - 1.0))
    gnorm = np.maximum(np.sqrt(gx * gx + gy * gy), 1e-4)
    return f / gnorm


def _sdf_wobbly_superellipse(
    xx: np.ndarray, yy: np.ndarray, half: float, exp: float, seed: int, amp: float = 0.015,
) -> np.ndarray:
    rng = np.random.default_rng(seed)
    ang = np.arctan2(yy, xx)
    wobble = np.zeros_like(ang)
    for k, weight in ((2, 0.30), (3, 0.42), (5, 0.32), (7, 0.22), (11, 0.14)):
        phase = float(rng.uniform(0.0, 2.0 * math.pi))
        wobble += weight * np.sin(k * ang + phase)
    wobble /= 1.15
    return _sdf_superellipse(xx, yy, half, exp) - wobble * amp


def _sdf_chamfer_octagon(xx: np.ndarray, yy: np.ndarray, half: float, cut: float = 0.24) -> np.ndarray:
    """Square with crisp 45-degree chamfered corners (origami flat-paper tile)."""
    sq = np.maximum(np.abs(xx), np.abs(yy)) - half
    diag = (np.abs(xx) + np.abs(yy) - (2.0 * half - cut)) / math.sqrt(2.0)
    return np.maximum(sq, diag)


def _aa_mask(sdf: np.ndarray, aa: float = 2.2 / SUPERSAMPLE) -> np.ndarray:
    return _clamp01(0.5 - sdf / aa)


def _stroke_mask(sdf: np.ndarray, center: float, width: float, aa: float = 2.2 / SUPERSAMPLE) -> np.ndarray:
    return _aa_mask(np.abs(sdf - center) - width * 0.5, aa)


def _alpha_over(dst: np.ndarray, src_rgb: np.ndarray, src_a: np.ndarray) -> np.ndarray:
    rgb_in = src_rgb[..., :3]
    sa = _clamp01(src_a)[..., None]
    da = dst[..., 3:4]
    out_a = sa + da * (1.0 - sa)
    rgb = np.where(
        out_a > 1e-6,
        (rgb_in * sa + dst[..., :3] * da * (1.0 - sa)) / np.maximum(out_a, 1e-6),
        0.0,
    )
    return np.concatenate([rgb, out_a], axis=-1).astype(np.float32)


def _vgrad(yy: np.ndarray, c_top: np.ndarray, c_bot: np.ndarray) -> np.ndarray:
    t = _clamp01((yy + 0.96) / 1.92)[..., None]
    return c_top[:3] * (1.0 - t) + c_bot[:3] * t


def _rgrad(xx: np.ndarray, yy: np.ndarray, c_in: np.ndarray, c_out: np.ndarray, rad: float = 1.0) -> np.ndarray:
    t = _clamp01(np.sqrt(xx * xx + yy * yy) / max(rad, 1e-4))[..., None]
    return c_in[:3] * (1.0 - t) + c_out[:3] * t


def _micro_noise(size: int, seed: int, strength: float = 0.025) -> np.ndarray:
    rng = np.random.default_rng(seed)
    return rng.standard_normal((size, size, 1)).astype(np.float32) * strength


def _make_cut_rgba(cut_a: np.ndarray) -> np.ndarray:
    out = np.zeros((*cut_a.shape, 4), dtype=np.float32)
    out[..., 3] = _clamp01(cut_a)
    return out


def _inner_pad(scale: float) -> float:
    return round(max(0.01, (1.0 - scale) / 2.0), 4)


def _save_rgba(arr: np.ndarray, path: Path, nearest: bool = False) -> None:
    u8 = (_clamp01(arr) * 255.0 + 0.5).astype(np.uint8)
    resample = Image.Resampling.NEAREST if nearest else Image.Resampling.LANCZOS
    im = Image.fromarray(u8).resize((OUT_SIZE, OUT_SIZE), resample)
    px = np.asarray(im, dtype=np.uint8).copy()
    px[px[..., 3] <= 6, 3] = 0
    path.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(px).save(path, format="PNG", optimize=True)


def _save_cut(arr: np.ndarray, path: Path, nearest: bool = False) -> None:
    u8 = (_clamp01(arr) * 255.0 + 0.5).astype(np.uint8)
    resample = Image.Resampling.NEAREST if nearest else Image.Resampling.LANCZOS
    im = Image.fromarray(u8).resize((OUT_SIZE, OUT_SIZE), resample)
    px = np.asarray(im, dtype=np.uint8).copy()
    px[..., :3] = 0
    px[px[..., 3] <= 6, 3] = 0
    path.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(px).save(path, format="PNG", optimize=True)


def _upscale_bool_grid(grid: np.ndarray, size: int = SUPERSAMPLE) -> np.ndarray:
    im = Image.fromarray((grid.astype(np.uint8) * 255)).resize((size, size), Image.Resampling.NEAREST)
    return (np.asarray(im, dtype=np.uint8) > 127).astype(np.float32)


def _build_grid_mask(grid_n: int, corner_cut: float, pad_cells: int = 1) -> np.ndarray:
    """Boolean occupancy grid for stepped pixel/voxel/bead silhouettes."""
    g = np.zeros((grid_n, grid_n), dtype=bool)
    lo = pad_cells
    hi = grid_n - 1 - pad_cells
    cx = (grid_n - 1) / 2.0
    cy = (grid_n - 1) / 2.0
    half = (hi - lo) / 2.0 + 0.5
    r = half * corner_cut
    for y in range(lo, hi + 1):
        for x in range(lo, hi + 1):
            qx = abs(x - cx) - (half - r)
            qy = abs(y - cy) - (half - r)
            d = math.hypot(max(qx, 0.0), max(qy, 0.0)) + min(max(qx, qy), 0.0) - r
            if d <= 0.15:
                g[y, x] = True
    return g


def _grid_outer_ring(g: np.ndarray) -> np.ndarray:
    pad = np.pad(g, 1, mode="constant", constant_values=False)
    interior = pad[:-2, 1:-1] & pad[2:, 1:-1] & pad[1:-1, :-2] & pad[1:-1, 2:]
    return g & (~interior)


def _save_mask_entry(st: str, back: np.ndarray, cut_a: np.ndarray, upon: np.ndarray, scale: float, nearest: bool = False) -> None:
    out_dir = MASKS_DIR / st
    _save_rgba(back, out_dir / "back.png", nearest=nearest)
    _save_cut(_make_cut_rgba(cut_a), out_dir / "cut.png", nearest=nearest)
    _save_rgba(upon, out_dir / "upon.png", nearest=nearest)
    meta = {"scale": round(scale, 3), "innerPad": _inner_pad(scale)}
    (out_dir / "meta.json").write_text(json.dumps(meta, indent=2) + "\n", encoding="utf-8")


# ---------------------------------------------------------------------------
# 1. Fixed-Plate Styles (2): blackgold, braun
# ---------------------------------------------------------------------------

def gen_blackgold():
    xx, yy = _coords()
    half = FULL_FILL
    sdf = _sdf_superellipse(xx, yy, half, 4.2)
    ba = _aa_mask(sdf)

    # Flat matte obsidian anodized plate (NO deep dish, NO gold outer edge).
    grain = _micro_noise(SUPERSAMPLE, 101, 0.010)
    obs = _vgrad(yy, _hex("#1E2025"), _hex("#131518")) + grain
    back = _alpha_over(_new_canvas(), obs, ba)
    # Dark beveled outer obsidian rim
    back = _alpha_over(back, _hex("#3A3E48"), _stroke_mask(sdf, -0.008, 0.014) * _clamp01(0.65 - yy * 0.75) * ba * 0.55)
    back = _alpha_over(back, _hex("#08090B"), _stroke_mask(sdf, -0.006, 0.012) * _clamp01(0.45 + yy * 0.75) * ba * 0.65)

    # Single crisp thin brushed champagne-gold inset hairline at ~6.5% inset.
    gold_sdf = _sdf_superellipse(xx, yy, half - 0.12, 4.2)
    gold_t = _clamp01(((xx + yy) * 0.5 + 0.8) / 1.6)[..., None]
    gold_grad = _hex("#F5DF9E")[:3] * (1.0 - gold_t) + _hex("#8C6B2E")[:3] * gold_t
    gold_hi = _hex("#D6B46C")[:3]
    gold_col = gold_grad * 0.7 + gold_hi * 0.3

    cut_sdf = _sdf_superellipse(xx, yy, half - 0.16, 4.2)
    cut_a = _aa_mask(cut_sdf)

    upon = _new_canvas()
    upon = _alpha_over(upon, gold_col, _stroke_mask(gold_sdf, 0.0, 0.020) * ba * 0.96)
    sheen = _clamp01(1.0 - np.abs((xx * 0.75 + yy * 0.65) + 0.25) / 0.26) * cut_a * 0.06
    upon = _alpha_over(upon, _hex("#F5DF9E")[:3], sheen)
    return back, cut_a, upon, 0.78, False


def gen_braun():
    xx, yy = _coords()
    half = FULL_FILL
    sdf = _sdf_superellipse(xx, yy, half, 4.4)
    ba = _aa_mask(sdf)

    # Flat flush warm light-gray matte ABS casing (#E6E3DA -> #D8D4C9), NO sunken dish!
    grain = _micro_noise(SUPERSAMPLE, 102, 0.012)
    body = _vgrad(yy, _hex("#E6E3DA"), _hex("#D8D4C9")) + grain
    back = _alpha_over(_new_canvas(), body, ba)
    # Subtle molded outer ABS chamfer & anti-melt rim
    back = _alpha_over(back, _hex("#F7F5F0")[:3], _stroke_mask(sdf, -0.010, 0.016) * _clamp01(0.55 - yy * 0.85) * ba * 0.65)
    back = _alpha_over(back, _hex("#8F8A7F")[:3], _stroke_mask(sdf, -0.008, 0.014) * _clamp01(0.45 + yy * 0.85) * ba * 0.50)

    # Subtle speaker micro-perforation dot cluster in bottom-left margin + 1 Braun signal-orange pill top-right.
    dots = np.zeros_like(ba)
    for dy in (0.76, 0.82):
        for dx in (-0.64, -0.56, -0.48, -0.40):
            dots = np.maximum(dots, _aa_mask(_sdf_circle(xx - dx, yy - dy, 0.016)))
    back = _alpha_over(back, _hex("#5B5852")[:3], dots * ba * 0.42)

    orange_sdf = _sdf_round_rect(xx - 0.60, yy + 0.73, 0.068, 0.034)
    back = _alpha_over(back, _hex("#E85B20")[:3], _aa_mask(orange_sdf) * ba * 0.96)

    cut_sdf = _sdf_superellipse(xx, yy, 0.78, 4.4)
    cut_a = _aa_mask(cut_sdf)

    upon = _new_canvas()
    # Very restrained flush matte anti-melt rim + soft top diffuse
    upon = _alpha_over(upon, _hex("#7E7970")[:3], _stroke_mask(sdf, -0.004, 0.008) * ba * 0.24)
    upon = _alpha_over(upon, _hex("#FFFFFF")[:3], _clamp01(0.32 - yy * 0.9) * cut_a * 0.04)
    return back, cut_a, upon, 0.78, False


# ---------------------------------------------------------------------------
# 2. Full-Bleed Closed Contours (8): 0.972 fill (280/288)
# ---------------------------------------------------------------------------

def gen_ios6():
    """Exact mathematical port of `tusi-icons-studio/studio/ios6_mask.py` at 280/288 (0.972) fill."""
    xx, yy = _coords()
    half = FULL_FILL
    corner_ratio = 0.175
    s = SUPERSAMPLE
    card_px = s * half
    px_scale = card_px / 280.0

    # 1. Exact SDF rounded square (r = 0.175 * card_size)
    sdf = _sdf_round_rect(xx, yy, half, 2.0 * half * corner_ratio)
    ba = _aa_mask(sdf)

    # Neutral brushed silver-slate fallback back (visible only for transparent shortcuts)
    brush = np.repeat(_micro_noise(s, 201, 0.006), s, axis=1)
    if brush.shape[1] != s:
        brush = brush[:, :s, :]
    back = _alpha_over(_new_canvas(), _vgrad(yy, _hex("#E7EBF1"), _hex("#C8D0DC")) + brush, ba)

    # Normalized coordinates within the 280x280 card box (matches ios6_mask.py nx/ny)
    nx = _clamp01((xx + half) / (2.0 * half))
    ny = _clamp01((yy + half) / (2.0 * half))

    # 2. Exact classic iOS 4-6 smile crystal gloss arc (strength 0.85 balanced for bright & dark apps)
    rx, ry, ec_y = 1.15, 0.48, 0.04
    ell_val = np.hypot((nx - 0.5) / rx, (ny - ec_y) / ry)
    arc_edge = _clamp01((1.0 - ell_val) * (card_px * 0.24))
    arc_y_bot = ec_y + ry * np.sqrt(np.maximum(0.0, 1.0 - ((nx - 0.5) / rx) ** 2))
    rel_y = _clamp01(ny / np.maximum(0.05, arc_y_bot))
    gloss_prof = 0.52 * ((1.0 - rel_y) ** 1.45) + 0.17 * (rel_y ** 2.2)
    gloss_a = _clamp01(arc_edge * gloss_prof * 0.80) * ba

    upon = _new_canvas()
    white = np.ones((s, s, 3), dtype=np.float32)
    black = np.zeros((s, s, 3), dtype=np.float32)
    upon = _alpha_over(upon, white, gloss_a)

    # 3. Exact 4-part bevel & anti-melt rim from ios6_mask.py
    dist_in = np.maximum(0.0, -sdf * (s / 2.0))
    top_w = _clamp01(1.0 - ny / 0.24)
    top_bevel = _clamp01(1.0 - dist_in / (2.2 * px_scale)) * (top_w ** 0.8) * 0.52 * ba
    upon = _alpha_over(upon, white, top_bevel)

    bot_w = _clamp01((ny - 0.72) / 0.28)
    bot_bevel = _clamp01(1.0 - dist_in / (2.6 * px_scale)) * bot_w * 0.34 * ba
    upon = _alpha_over(upon, black, bot_bevel)

    rim_line = np.exp(-((dist_in - 2.0 * px_scale) / (0.65 * px_scale)) ** 2) * _clamp01((ny - 0.80) / 0.20) * 0.17 * ba
    upon = _alpha_over(upon, white, rim_line)

    outer_stroke = _clamp01(1.0 - dist_in / (1.05 * px_scale)) * 0.18 * ba
    upon = _alpha_over(upon, black, outer_stroke)
    return back, ba, upon, FULL_FILL, False


def gen_liuli():
    """macOS 27 Liquid Glass: superellipse p=3.63 @ 0.972 with angle-modulated specular glass rim."""
    xx, yy = _coords()
    half = FULL_FILL
    sdf = _sdf_superellipse(xx, yy, half, 3.63)
    ba = _aa_mask(sdf)

    back = _alpha_over(_new_canvas(), _vgrad(yy, _hex("#F1F6FC"), _hex("#D2DFEE")), ba * 0.96)
    upon = _new_canvas()
    white = np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32)

    # Direction-modulated 2.5px specular glass rim (brightest at 315° top-left & 135° bottom-right).
    ang = np.arctan2(yy, xx)
    tl_br = 0.5 + 0.5 * np.cos(2.0 * (ang + math.pi * 0.75))
    rim_mod = 0.28 + 0.62 * (tl_br ** 1.4)
    upon = _alpha_over(upon, white, _stroke_mask(sdf, -0.014, 0.022) * rim_mod * ba)
    # Soft inner refraction halo + ultra-fine anti-melt outer edge
    halo = _clamp01(1.0 - np.abs(sdf + 0.036) / 0.044) * ba * (0.08 + 0.08 * tl_br)
    upon = _alpha_over(upon, white, halo)
    upon = _alpha_over(upon, _hex("#64748B")[:3], _stroke_mask(sdf, -0.004, 0.008) * ba * 0.22)
    return back, ba, upon, FULL_FILL, False


def gen_spatial():
    """Apple visionOS true circle @ 0.972 with crisp 1.5px optical mirror rim (NO iOS6 white arc)."""
    xx, yy = _coords()
    half = FULL_FILL
    sdf = _sdf_circle(xx, yy, half)
    ba = _aa_mask(sdf)

    back = _alpha_over(_new_canvas(), _rgrad(xx, yy, _hex("#EEF3FA"), _hex("#CBD4E3"), half * 1.1), ba)
    upon = _new_canvas()
    white = np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32)
    black = np.zeros((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32)

    # Subtle outer spherical falloff
    edge_shade = _clamp01((np.sqrt(xx * xx + yy * yy) / half - 0.76) / 0.24) * ba * 0.14
    upon = _alpha_over(upon, black, edge_shade)
    # Crisp 1.5px optical mirror rim (brighter top-left, softer bottom-right)
    tl_w = _clamp01(0.68 - (xx + yy) * 0.45)
    upon = _alpha_over(upon, white, _stroke_mask(sdf, -0.008, 0.013) * (0.28 + 0.62 * tl_w) * ba)
    upon = _alpha_over(upon, black, _stroke_mask(sdf, -0.002, 0.006) * ba * 0.16)
    return back, ba, upon, FULL_FILL, False


def gen_fangwu():
    """Superellipse p=4.8 @ 0.972 with smooth 2.5D molded pillow outer bevel (no jelly glare)."""
    xx, yy = _coords()
    half = FULL_FILL
    sdf = _sdf_superellipse(xx, yy, half, 4.8)
    ba = _aa_mask(sdf)

    back = _alpha_over(_new_canvas(), _vgrad(yy, _hex("#F2ECE2"), _hex("#DDD2C0")), ba)
    upon = _new_canvas()
    upon = _alpha_over(upon, _hex("#FFFDF9")[:3], _stroke_mask(sdf, -0.016, 0.024) * _clamp01(0.55 - yy * 0.85) * ba * 0.48)
    upon = _alpha_over(upon, _hex("#3E3226")[:3], _stroke_mask(sdf, -0.012, 0.022) * _clamp01(0.45 + yy * 0.85) * ba * 0.28)
    upon = _alpha_over(upon, _hex("#4A4035")[:3], _stroke_mask(sdf, -0.003, 0.007) * ba * 0.18)
    return back, ba, upon, FULL_FILL, False


def gen_minimal():
    """iOS 7-17 superellipse p=4.46 @ 0.972 with ultra-subtle 1px #CBD3E0 anti-melt edge only."""
    xx, yy = _coords()
    half = FULL_FILL
    sdf = _sdf_superellipse(xx, yy, half, 4.46)
    ba = _aa_mask(sdf)

    back = _alpha_over(_new_canvas(), _vgrad(yy, _hex("#F2F5FA"), _hex("#DDE3EE")), ba)
    upon = _new_canvas()
    upon = _alpha_over(upon, _hex("#CBD3E0")[:3], _stroke_mask(sdf, -0.004, 0.008) * ba * 0.85)
    return back, ba, upon, FULL_FILL, False


def gen_nook():
    """NookPhone p=4.04 @ 0.972 — strict 3-zeros: zero outline, zero gradient, zero shadow."""
    xx, yy = _coords()
    half = FULL_FILL
    sdf = _sdf_superellipse(xx, yy, half, 4.04)
    ba = _aa_mask(sdf)

    back = _alpha_over(_new_canvas(), np.broadcast_to(_hex("#F7F1E5")[:3], (SUPERSAMPLE, SUPERSAMPLE, 3)).copy(), ba)
    upon = _new_canvas()  # Intentionally completely empty!
    return back, ba, upon, FULL_FILL, False


def gen_kcute():
    """Korean cream soft card p=3.73 @ 0.972 with soft 2px warm cocoa outer rim."""
    xx, yy = _coords()
    half = FULL_FILL
    sdf = _sdf_superellipse(xx, yy, half, 3.73)
    ba = _aa_mask(sdf)

    back = _alpha_over(_new_canvas(), _vgrad(yy, _hex("#FFF9F0"), _hex("#F6E3D6")), ba)
    upon = _new_canvas()
    upon = _alpha_over(upon, _hex("#6B4E3D")[:3], _stroke_mask(sdf, -0.010, 0.018) * ba * 0.82)
    inner_sh = _clamp01(1.0 - np.abs(sdf + 0.024) / 0.032) * ba * 0.09
    upon = _alpha_over(upon, _hex("#8C624A")[:3], inner_sh)
    return back, ba, upon, FULL_FILL, False


def gen_stainedglass():
    """Sharp right-angle square (r=0.008) @ 0.972 with lead frame + perimeter radial lines."""
    xx, yy = _coords()
    half = FULL_FILL
    sdf = _sdf_round_rect(xx, yy, half, 0.016)
    ba = _aa_mask(sdf)

    # Rich deep indigo cathedral glass fallback (never dead black)
    back = _alpha_over(_new_canvas(), _rgrad(xx, yy, _hex("#3B3A7A"), _hex("#1E2046"), half * 1.1), ba)

    cut_sdf = _sdf_round_rect(xx, yy, half - 0.072, 0.012)
    cut_a = _aa_mask(cut_sdf)

    upon = _new_canvas()
    # Hammered/pebbled glass micro-specular (subtle, center-clear)
    cell_x = np.sin(xx * 26.0) * np.cos(yy * 21.0)
    cell_y = np.cos(xx * 19.0 + 1.2) * np.sin(yy * 29.0 + 0.7)
    pebble = _clamp01((cell_x + cell_y) * 0.35 + 0.20) * cut_a * 0.07
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), pebble)

    # 6 radial lead lines STRICTLY outside central 66% zone so they never cut icons/text!
    ang = np.arctan2(yy, xx)
    rad = np.maximum(np.abs(xx), np.abs(yy))
    outer_zone = _clamp01((rad - 0.64) / 0.04) * ba
    for deg in (22, 74, 132, 204, 258, 320):
        a0 = math.radians(deg)
        dist = np.abs(np.sin(ang - a0)) * np.sqrt(xx * xx + yy * yy)
        dot = xx * math.cos(a0) + yy * math.sin(a0)
        line_m = _aa_mask(dist - 0.014) * (dot > 0).astype(np.float32) * outer_zone
        upon = _alpha_over(upon, _hex("#1E2228")[:3], line_m * 0.92)

    # Bold 3.8% dark charcoal lead outer frame + 1px light silver outer hairline (#8C95A3)
    upon = _alpha_over(upon, _hex("#1E2228")[:3], _stroke_mask(sdf, -0.036, 0.072) * ba * 0.98)
    upon = _alpha_over(upon, _hex("#8C95A3")[:3], _stroke_mask(sdf, -0.005, 0.010) * ba * 0.92)
    return back, cut_a, upon, 0.90, False


# ---------------------------------------------------------------------------
# 3. Plateless Foreground Styles (3): clear, line, glass
#    (Track 2 local renders plateless; Track 1 provides lightweight glass tile)
# ---------------------------------------------------------------------------

def gen_clear():
    """Sheer translucent frosted-clear glass tile for static launchers (ZERO black border!)."""
    xx, yy = _coords()
    half = 0.95
    sdf = _sdf_superellipse(xx, yy, half, 4.2)
    ba = _aa_mask(sdf)

    back = _alpha_over(_new_canvas(), np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), ba * 0.24)
    cut_a = _aa_mask(_sdf_superellipse(xx, yy, 0.85, 4.2))
    upon = _new_canvas()
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), _stroke_mask(sdf, -0.010, 0.018) * ba * 0.58)
    return back, cut_a, upon, 0.84, False


def gen_line():
    """Lightweight dark translucent tile + uniform pure-white monoline rim for static launchers."""
    xx, yy = _coords()
    half = 0.95
    sdf = _sdf_superellipse(xx, yy, half, 4.2)
    ba = _aa_mask(sdf)

    back = _alpha_over(_new_canvas(), _hex("#12161E")[:3], ba * 0.44)
    cut_a = _aa_mask(_sdf_superellipse(xx, yy, 0.84, 4.2))
    upon = _new_canvas()
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), _stroke_mask(sdf, -0.014, 0.024) * ba * 0.96)
    return back, cut_a, upon, 0.84, False


def gen_glass():
    """Bright clear translucent Liquid Glass frost tile (ZERO dark smoked obsidian!)."""
    xx, yy = _coords()
    half = 0.96
    sdf = _sdf_superellipse(xx, yy, half, 4.2)
    ba = _aa_mask(sdf)

    back = _alpha_over(_new_canvas(), _vgrad(yy, _hex("#F8FBFF"), _hex("#E6EFFB")), ba * 0.34)
    cut_a = _aa_mask(_sdf_superellipse(xx, yy, 0.88, 4.2))
    upon = _new_canvas()
    white = np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32)
    ang = np.arctan2(yy, xx)
    tl_br = 0.5 + 0.5 * np.cos(2.0 * (ang + math.pi * 0.75))
    upon = _alpha_over(upon, white, _stroke_mask(sdf, -0.012, 0.022) * (0.38 + 0.54 * tl_br) * ba)
    diag = _clamp01(1.0 - np.abs((xx * 0.7 + yy * 0.7) + 0.30) / 0.28) * cut_a * 0.12
    upon = _alpha_over(upon, white, diag)
    return back, cut_a, upon, 0.88, False


# ---------------------------------------------------------------------------
# 4. Craft / Hand-drawn / Sticker Tiles (7): push, doodle, sketch, irasutoya, sticker, plush, crossstitch
# ---------------------------------------------------------------------------

def gen_push():
    """Organic hand-wobbly squircle with bold 6.5% #141312 charcoal brush outline (NO white border)."""
    xx, yy = _coords()
    half = 0.96
    sdf = _sdf_wobbly_superellipse(xx, yy, half, 3.6, seed=301, amp=0.016)
    ba = _aa_mask(sdf)
    back = _alpha_over(_new_canvas(), _hex("#FAF3E6")[:3], ba)

    # Bold ~6.5% pure charcoal outline sits inside outer contour; cut hugs inside outline.
    cut_sdf = sdf + 0.11
    cut_a = _aa_mask(cut_sdf)

    upon = _new_canvas()
    upon = _alpha_over(upon, _hex("#141312")[:3], _stroke_mask(sdf, -0.056, 0.116) * ba)
    # One tiny flat crisp white comic capsule glint in top-left (NO 3D balloon gloss)
    ang = math.radians(-38)
    rx = (xx + 0.52) * math.cos(ang) - (yy + 0.52) * math.sin(ang)
    ry = (xx + 0.52) * math.sin(ang) + (yy + 0.52) * math.cos(ang)
    glint = _aa_mask(_sdf_round_rect(rx, ry, 0.085, 0.04) + np.maximum(0.0, np.abs(ry) - 0.02))
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), glint * cut_a * 0.85)
    return back, cut_a, upon, 0.86, False


def gen_doodle():
    """Organic wobbly marker tile with medium 3.2% #241F1C espresso outline + 2 tiny yellow sparkles."""
    xx, yy = _coords()
    half = 0.94
    sdf = _sdf_wobbly_superellipse(xx, yy, half, 3.8, seed=302, amp=0.018)
    ba = _aa_mask(sdf)
    back = _alpha_over(_new_canvas(), _hex("#FFFFFF")[:3], ba)

    cut_a = _aa_mask(sdf + 0.050)
    upon = _new_canvas()
    upon = _alpha_over(upon, _hex("#241F1C")[:3], _stroke_mask(sdf, -0.026, 0.058) * ba)

    # 2 tiny crisp hand-drawn yellow sparkles tucked cleanly inside top-right corner
    sp = Image.new("RGBA", (SUPERSAMPLE, SUPERSAMPLE), (0, 0, 0, 0))
    dr = ImageDraw.Draw(sp)
    for cx, cy, r in ((472, 108, 22), (438, 76, 13)):
        pts = [
            (cx, cy - r), (cx + r * 0.28, cy - r * 0.28),
            (cx + r, cy), (cx + r * 0.28, cy + r * 0.28),
            (cx, cy + r), (cx - r * 0.28, cy + r * 0.28),
            (cx - r, cy), (cx - r * 0.28, cy - r * 0.28),
        ]
        dr.polygon(pts, fill=(255, 220, 64, 255), outline=(36, 31, 28, 255), width=4)
    sp_arr = np.asarray(sp, dtype=np.float32) / 255.0
    upon = _alpha_over(upon, sp_arr[..., :3], sp_arr[..., 3])
    return back, cut_a, upon, 0.88, False


def gen_sketch():
    """Hand-wobbly squircle with fine 3% #2E2724 fountain-pen outline + corner 45° hatching."""
    xx, yy = _coords()
    half = 0.96
    sdf = _sdf_wobbly_superellipse(xx, yy, half, 4.0, seed=303, amp=0.015)
    ba = _aa_mask(sdf)
    back = _alpha_over(_new_canvas(), _hex("#FDFBF6")[:3], ba)

    cut_a = _aa_mask(sdf + 0.044)
    upon = _new_canvas()
    # Light 45° pen hatching only in bottom-right corner band
    br_zone = _clamp01(((xx + yy) - 0.85) / 0.35) * cut_a * _clamp01(1.0 + sdf * 6.0)
    hatch = ((np.abs(((xx - yy) * 32.0) % 1.0 - 0.5) < 0.08)).astype(np.float32)
    upon = _alpha_over(upon, _hex("#2E2724")[:3], hatch * br_zone * 0.26)
    # Delicate hand-reserved white arc in top-left
    tl_arc = _stroke_mask(sdf, -0.09, 0.022) * _clamp01(-xx - 0.20) * _clamp01(-yy - 0.20) * cut_a
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), tl_arc * 0.55)
    # Fine 3% warm espresso ink outline
    upon = _alpha_over(upon, _hex("#2E2724")[:3], _stroke_mask(sdf, -0.024, 0.052) * ba)
    return back, cut_a, upon, 0.88, False


def gen_irasutoya():
    """100% LINELESS soft hand-painted organic squircle with warm paper tooth only."""
    xx, yy = _coords()
    half = 0.95
    sdf = _sdf_wobbly_superellipse(xx, yy, half, 3.6, seed=304, amp=0.014)
    # Soft feathered dry-brush edge (zero dark outline!)
    ba = _aa_mask(sdf, aa=0.020)
    back = _alpha_over(_new_canvas(), _hex("#FDF8EE")[:3], ba)

    cut_a = _aa_mask(sdf, aa=0.018)
    upon = _new_canvas()
    grain = _micro_noise(SUPERSAMPLE, 304, 1.0)[..., 0]
    upon = _alpha_over(upon, _hex("#FFF9EC")[:3], _clamp01(grain * 0.5 + 0.3) * cut_a * 0.045)
    upon = _alpha_over(upon, _hex("#A89078")[:3], _clamp01(-grain * 0.5) * cut_a * 0.035)
    return back, cut_a, upon, 0.92, False


def gen_sticker():
    """Smooth rounded die-cut squircle with thick uniform 7.5% warm-white border + 1px hairline."""
    xx, yy = _coords()
    half = 0.96
    sdf = _sdf_superellipse(xx, yy, half, 4.0)
    ba = _aa_mask(sdf)

    back = _alpha_over(_new_canvas(), _hex("#FFFEFA")[:3], ba)
    # Crisp 1px #E4E2DC paper cut hairline on outer sticker edge (zero shadow, zero gloss!)
    back = _alpha_over(back, _hex("#DCDAD3")[:3], _stroke_mask(sdf, -0.005, 0.010) * ba * 0.90)

    # Inner cutout leaves uniform ~7.5% warm-white border all around
    cut_a = _aa_mask(_sdf_superellipse(xx, yy, half - 0.144, 4.0))
    upon = _new_canvas()
    upon = _alpha_over(upon, _hex("#FFFFFF")[:3], _clamp01(_micro_noise(SUPERSAMPLE, 305, 1.0)[..., 0] * 0.5) * cut_a * 0.03)
    return back, cut_a, upon, 0.82, False


def gen_plush():
    """Plump pillow wool-felt squircle with soft puff shading + inset 4% dashed stitch seam."""
    xx, yy = _coords()
    half = 0.96
    sdf = _sdf_wobbly_superellipse(xx, yy, half, 3.6, seed=306, amp=0.008)
    ba = _aa_mask(sdf, aa=0.008)
    back = _alpha_over(_new_canvas(), _hex("#F5EFE4")[:3], ba)

    upon = _new_canvas()
    # Soft matte fleece micro-texture + gentle pillowed edge shading (zero plastic gloss!)
    grain = _micro_noise(SUPERSAMPLE, 306, 1.0)[..., 0]
    upon = _alpha_over(upon, _hex("#FFF9F0")[:3], _clamp01(0.42 - (xx * 0.35 + yy * 0.7)) * ba * 0.08)
    upon = _alpha_over(upon, _hex("#5C4B3B")[:3], _clamp01(1.0 - np.abs(sdf + 0.020) / 0.065) * ba * 0.12)
    upon = _alpha_over(upon, _hex("#FFFDF8")[:3], _clamp01(grain * 0.4 + 0.2) * ba * 0.035)

    # Inset 4% dashed hand-stitched seam
    stitch_sdf = sdf + 0.080
    perim_ang = np.arctan2(yy, xx)
    # Approximate uniform dash frequency around squircle perimeter
    dash = (np.sin(perim_ang * 24.0) > 0.10).astype(np.float32)
    stitch_line = _stroke_mask(stitch_sdf, 0.0, 0.018) * dash * ba
    upon = _alpha_over(upon, _hex("#4A3F35")[:3], stitch_line * 0.42)
    return back, ba, upon, 0.92, False


def gen_crossstitch():
    """Centered embroidered patch with chunky 18x18 `×` stitch micro-relief + satin hem shade."""
    xx, yy = _coords()
    half = 0.96
    sdf = _sdf_superellipse(xx, yy, half, 4.0)
    ba = _aa_mask(sdf)
    back = _alpha_over(_new_canvas(), _hex("#F5EFE3")[:3], ba)

    upon = _new_canvas()
    grid_n = 18.0
    fx = ((np.arange(SUPERSAMPLE, dtype=np.float32)[None, :] + 0.5) * grid_n / SUPERSAMPLE) % 1.0 - 0.5
    fy = ((np.arange(SUPERSAMPLE, dtype=np.float32)[:, None] + 0.5) * grid_n / SUPERSAMPLE) % 1.0 - 0.5
    d1 = np.abs(fx - fy)
    d2 = np.abs(fx + fy)
    yarn_hi = ((d1 < 0.14) | (d2 < 0.14)).astype(np.float32)
    gap = ((np.abs(fx) > 0.42) | (np.abs(fy) > 0.42)).astype(np.float32)
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), yarn_hi * ba * 0.09)
    upon = _alpha_over(upon, _hex("#3E2E22")[:3], gap * ba * 0.08)

    # Subtle neutral satin-stitch hem shading around outer rim (never clashes with icon colors!)
    hem = _stroke_mask(sdf, -0.022, 0.044) * ba
    upon = _alpha_over(upon, _hex("#5C4A3A")[:3], hem * 0.24)
    return back, ba, upon, 0.90, False


# ---------------------------------------------------------------------------
# 5. Pixel / Voxel / Bead / Origami / Layer / Tactile (11)
# ---------------------------------------------------------------------------

def gen_perler():
    """18x18 stepped circular-bead wavy silhouette with opaque dark center dimples."""
    grid_n = 18
    g = _build_grid_mask(grid_n, corner_cut=0.38, pad_cells=0)
    # Trim 4 outer corners to keep fill cleanly inside 0.96 & cut corners = 0
    g[0, 0] = g[0, -1] = g[-1, 0] = g[-1, -1] = False
    g[0, 1] = g[1, 0] = g[0, -2] = g[1, -1] = False
    g[-1, 1] = g[-2, 0] = g[-1, -2] = g[-2, -1] = False

    cell = SUPERSAMPLE / float(grid_n)
    yy_px, xx_px = np.indices((SUPERSAMPLE, SUPERSAMPLE), dtype=np.float32)
    gy = np.minimum(grid_n - 1, (yy_px / cell).astype(np.int32))
    gx = np.minimum(grid_n - 1, (xx_px / cell).astype(np.int32))
    lx = (xx_px / cell) - gx - 0.5
    ly = (yy_px / cell) - gy - 0.5
    dist = np.sqrt(lx * lx + ly * ly)

    active = g[gy, gx]
    # Wavy circular bead silhouette slightly overlapping for fused-melt look,
    # keeping interior bead interstices solid inside the contour so center alpha=255.
    pad_px = int(round(SUPERSAMPLE * 0.02))
    inner_sz = SUPERSAMPLE - 2 * pad_px
    inner_core = ~_grid_outer_ring(g)
    bead_a = (active & ((dist <= 0.54) | inner_core[gy, gx])).astype(np.float32)
    bead_im = Image.fromarray((bead_a * 255).astype(np.uint8)).resize((inner_sz, inner_sz), Image.Resampling.BILINEAR)
    full_a = np.zeros((SUPERSAMPLE, SUPERSAMPLE), dtype=np.float32)
    full_a[pad_px:pad_px + inner_sz, pad_px:pad_px + inner_sz] = np.asarray(bead_im, dtype=np.float32) / 255.0

    back = _alpha_over(_new_canvas(), _hex("#F8F6F0")[:3], full_a)

    # Subtle bead dimple & top-left diffuse highlight overlay on upon.png
    pin = (active & (dist < 0.14)).astype(np.float32)
    hi = (active & (lx < -0.06) & (ly < -0.06) & (dist > 0.18) & (dist < 0.40)).astype(np.float32)
    pin_full = np.zeros_like(full_a)
    hi_full = np.zeros_like(full_a)
    pin_full[pad_px:pad_px + inner_sz, pad_px:pad_px + inner_sz] = np.asarray(
        Image.fromarray((pin * 255).astype(np.uint8)).resize((inner_sz, inner_sz), Image.Resampling.BILINEAR), dtype=np.float32
    ) / 255.0
    hi_full[pad_px:pad_px + inner_sz, pad_px:pad_px + inner_sz] = np.asarray(
        Image.fromarray((hi * 255).astype(np.uint8)).resize((inner_sz, inner_sz), Image.Resampling.BILINEAR), dtype=np.float32
    ) / 255.0

    upon = _new_canvas()
    upon = _alpha_over(upon, np.zeros((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), pin_full * 0.22)
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), hi_full * 0.14)
    return back, full_a, upon, 0.94, False


def gen_dotmatrix():
    """22x22 stepped 8-bit rounded-square with 1-block #252328 outline & NO internal seams."""
    grid_n = 24
    g = _build_grid_mask(grid_n, corner_cut=0.38, pad_cells=1)
    ring = _grid_outer_ring(g)
    inner = g & (~ring)

    back_a = _upscale_bool_grid(g)
    cut_a = _upscale_bool_grid(inner)
    ring_a = _upscale_bool_grid(ring)

    back = _alpha_over(_new_canvas(), _hex("#F8F6F2")[:3], back_a)
    upon = _new_canvas()
    upon = _alpha_over(upon, _hex("#252328")[:3], ring_a)

    # Signature 2-block white stepped top-left glint
    glint = np.zeros_like(g)
    glint[3, 4] = True
    glint[3, 5] = True
    glint[4, 3] = True
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), _upscale_bool_grid(glint) * 0.72)
    return back, cut_a, upon, 0.88, True


def gen_win95():
    """36x36 hard-pixel stepped tile with 1px black outline + 1px white TL bevel (NO gray frame)."""
    grid_n = 36
    g = _build_grid_mask(grid_n, corner_cut=0.28, pad_cells=1)
    ring = _grid_outer_ring(g)
    inner = g & (~ring)

    # Inner top-left 1px white highlight & bottom-right 1px dark bevel
    pad_in = np.pad(inner, 1, mode="constant", constant_values=False)
    tl_bevel = inner & ((~pad_in[:-2, 1:-1]) | (~pad_in[1:-1, :-2]))
    br_bevel = inner & ((~pad_in[2:, 1:-1]) | (~pad_in[1:-1, 2:]))

    back = _alpha_over(_new_canvas(), _hex("#FFFFFF")[:3], _upscale_bool_grid(g))
    upon = _new_canvas()
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), _upscale_bool_grid(tl_bevel) * 0.82)
    upon = _alpha_over(upon, _hex("#262A34")[:3], _upscale_bool_grid(br_bevel) * 0.60)
    upon = _alpha_over(upon, _hex("#000000")[:3], _upscale_bool_grid(ring))
    return back, _upscale_bool_grid(inner), upon, 0.90, True


def gen_mac84():
    """40x40 crisp 1-bit stepped pixel white card with 1-block pure black #000000 outline."""
    grid_n = 40
    g = _build_grid_mask(grid_n, corner_cut=0.24, pad_cells=1)
    ring = _grid_outer_ring(g)
    inner = g & (~ring)

    back = _alpha_over(_new_canvas(), np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), _upscale_bool_grid(g))
    upon = _new_canvas()
    upon = _alpha_over(upon, _hex("#000000")[:3], _upscale_bool_grid(ring))
    return back, _upscale_bool_grid(inner), upon, 0.88, True


def gen_voxel():
    """12x12 stepped chunky matte-resin voxel silhouette with soft beveled block seams."""
    grid_n = 14
    g = _build_grid_mask(grid_n, corner_cut=0.34, pad_cells=1)
    # Place inside 0.96 fill cleanly
    full_a = _upscale_bool_grid(g)
    back = _alpha_over(_new_canvas(), _hex("#F4EFE6")[:3], full_a)

    cell = SUPERSAMPLE / float(grid_n)
    yy_px, xx_px = np.indices((SUPERSAMPLE, SUPERSAMPLE), dtype=np.float32)
    u = ((xx_px / cell) % 1.0)
    v = ((yy_px / cell) % 1.0)
    top = (v < 0.14).astype(np.float32)
    left = (u < 0.12).astype(np.float32)
    bot = (v > 0.86).astype(np.float32)
    right = (u > 0.88).astype(np.float32)

    upon = _new_canvas()
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), np.maximum(top, left * 0.6) * full_a * 0.16)
    upon = _alpha_over(upon, np.zeros((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), np.maximum(bot, right * 0.6) * full_a * 0.16)
    return back, full_a, upon, 0.94, True


def gen_clearvoxel():
    """18x18 stepped Y2K translucent polycarbonate voxel silhouette (NO icy-blue wall!)."""
    grid_n = 20
    g = _build_grid_mask(grid_n, corner_cut=0.36, pad_cells=1)
    ring = _grid_outer_ring(g)
    full_a = _upscale_bool_grid(g)
    ring_a = _upscale_bool_grid(ring)

    back = _alpha_over(_new_canvas(), _hex("#F7FAFF")[:3], full_a * 0.82)
    cell = SUPERSAMPLE / float(grid_n)
    yy_px, xx_px = np.indices((SUPERSAMPLE, SUPERSAMPLE), dtype=np.float32)
    u = (xx_px / cell) % 1.0
    v = (yy_px / cell) % 1.0
    upon = _new_canvas()
    # Clean white molded-plastic bevel edges (neutral, preserves icon's own vibrant hue!)
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), (v < 0.15).astype(np.float32) * full_a * 0.18)
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), ring_a * 0.34)
    upon = _alpha_over(upon, np.zeros((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), ((v > 0.86) | (u > 0.88)).astype(np.float32) * full_a * 0.12)
    return back, full_a, upon, 0.94, True


def gen_origami():
    """45° chamfered octagonal flat-paper silhouette with 6 crisp planar fold facets."""
    xx, yy = _coords()
    half = 0.96
    sdf = _sdf_chamfer_octagon(xx, yy, half, cut=0.28)
    ba = _aa_mask(sdf)
    back = _alpha_over(_new_canvas(), _hex("#F6F1E8")[:3], ba)

    upon = _new_canvas()
    # 6 crisp flat-shaded triangular/polygonal facets meeting off-center (no gradient inside facets!)
    cx, cy = -0.10, -0.08
    ang = np.arctan2(yy - cy, xx - cx)
    bins = np.floor(((ang + math.pi) / (2.0 * math.pi)) * 6.0).astype(np.int32) % 6
    delta = np.array([0.11, 0.04, -0.06, -0.12, -0.04, 0.07], dtype=np.float32)[bins]
    light_m = np.clip(delta, 0.0, 1.0) * ba
    dark_m = np.clip(-delta, 0.0, 1.0) * ba
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), light_m)
    upon = _alpha_over(upon, np.zeros((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), dark_m)
    # Subtle ridge hairlines along the 6 fold creases
    grain = _micro_noise(SUPERSAMPLE, 401, 1.0)[..., 0]
    upon = _alpha_over(upon, _hex("#FAF6EE")[:3], _clamp01(grain * 0.5 + 0.2) * ba * 0.04)
    return back, ba, upon, 0.94, False


def gen_layer():
    """Stepped matte dual-plate silhouette with crisp 2px bright top edge + 4px bottom step."""
    xx, yy = _coords()
    main_sdf = _sdf_superellipse(xx + 0.025, yy + 0.025, 0.90, 4.2)
    step_sdf = _sdf_superellipse(xx - 0.055, yy - 0.055, 0.90, 4.2)
    main_a = _aa_mask(main_sdf)
    step_a = _aa_mask(step_sdf)

    back = _new_canvas()
    # Cool snow-gray stepped under-plate (#CBD6E4 rim on #EEF2F7 backing card)
    back = _alpha_over(back, _hex("#CBD6E4")[:3], step_a)
    back = _alpha_over(back, _hex("#EEF2F7")[:3], _aa_mask(step_sdf + 0.018))
    back = _alpha_over(back, _hex("#FFFFFF")[:3], main_a)

    upon = _new_canvas()
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), _stroke_mask(main_sdf, -0.008, 0.016) * _clamp01(0.55 - yy * 0.8) * main_a * 0.58)
    upon = _alpha_over(upon, _hex("#334155")[:3], _stroke_mask(main_sdf, -0.014, 0.026) * _clamp01(0.45 + yy * 0.8) * main_a * 0.26)
    return back, main_a, upon, 0.92, False


def gen_sugar():
    """Plump wide-radius frosted candy silicone pillow (p=3.2, r≈34%)."""
    xx, yy = _coords()
    half = 0.96
    sdf = _sdf_superellipse(xx, yy, half, 3.2)
    ba = _aa_mask(sdf)
    back = _alpha_over(_new_canvas(), _hex("#F7F3EC")[:3], ba)

    upon = _new_canvas()
    # Wide soft diffuse top-left silicone glow + gentle rounded bottom AO (NO hard specular!)
    glow = _clamp01(1.0 - np.sqrt((xx + 0.30) ** 2 + (yy + 0.32) ** 2) / 1.15) * ba * 0.14
    ao = _clamp01((np.sqrt(xx * xx + yy * yy) / half - 0.62) / 0.38) * _clamp01(0.45 + yy * 0.65) * ba * 0.16
    upon = _alpha_over(upon, _hex("#FFFDF9")[:3], glow)
    upon = _alpha_over(upon, _hex("#4A3F3A")[:3], ao)
    return back, ba, upon, 0.94, False


def gen_toast():
    """Restrained Smartisan physical squircle (p=4.5, r≈21%) with 2.5D millimeter matte bevel."""
    xx, yy = _coords()
    half = 0.96
    sdf = _sdf_superellipse(xx, yy, half, 4.5)
    ba = _aa_mask(sdf)
    back = _alpha_over(_new_canvas(), _vgrad(yy, _hex("#F5F0E6"), _hex("#E4DCCD")), ba)

    upon = _new_canvas()
    upon = _alpha_over(upon, _hex("#FFFDF8")[:3], _stroke_mask(sdf, -0.010, 0.018) * _clamp01(0.55 - yy * 0.9) * ba * 0.44)
    upon = _alpha_over(upon, _hex("#2F2822")[:3], _stroke_mask(sdf, -0.012, 0.024) * _clamp01(0.45 + yy * 0.9) * ba * 0.30)
    upon = _alpha_over(upon, _hex("#3E3730")[:3], _stroke_mask(sdf, -0.003, 0.007) * ba * 0.22)
    return back, ba, upon, 0.94, False


def gen_light():
    """Tight architectural rounded square (r=12%) — neutral cool 12-o'clock satin thickness."""
    xx, yy = _coords()
    half = 0.96
    sdf = _sdf_round_rect(xx, yy, half, 2.0 * half * 0.12)
    ba = _aa_mask(sdf)
    back = _alpha_over(_new_canvas(), _vgrad(yy, _hex("#F1F4F8"), _hex("#DDE3EC")), ba)

    upon = _new_canvas()
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), _stroke_mask(sdf, -0.010, 0.018) * _clamp01(0.58 - yy * 1.1) * ba * 0.56)
    upon = _alpha_over(upon, _hex("#1E2430")[:3], _stroke_mask(sdf, -0.014, 0.028) * _clamp01(0.45 + yy * 1.1) * ba * 0.34)
    upon = _alpha_over(upon, _hex("#3A4252")[:3], _stroke_mask(sdf, -0.003, 0.007) * ba * 0.22)
    return back, ba, upon, 0.94, False


GENERATORS = {
    "blackgold": gen_blackgold,
    "braun": gen_braun,
    "clear": gen_clear,
    "clearvoxel": gen_clearvoxel,
    "crossstitch": gen_crossstitch,
    "doodle": gen_doodle,
    "dotmatrix": gen_dotmatrix,
    "fangwu": gen_fangwu,
    "glass": gen_glass,
    "ios6": gen_ios6,
    "irasutoya": gen_irasutoya,
    "kcute": gen_kcute,
    "layer": gen_layer,
    "light": gen_light,
    "line": gen_line,
    "liuli": gen_liuli,
    "mac84": gen_mac84,
    "minimal": gen_minimal,
    "nook": gen_nook,
    "origami": gen_origami,
    "perler": gen_perler,
    "plush": gen_plush,
    "push": gen_push,
    "sketch": gen_sketch,
    "spatial": gen_spatial,
    "stainedglass": gen_stainedglass,
    "sticker": gen_sticker,
    "sugar": gen_sugar,
    "toast": gen_toast,
    "voxel": gen_voxel,
    "win95": gen_win95,
}


def verify_all(expected_styles: list[str]) -> list[str]:
    errors: list[str] = []
    for st in expected_styles:
        d = MASKS_DIR / st
        if not d.is_dir():
            errors.append(f"{st}: missing directory")
            continue
        for fn in ("back.png", "cut.png", "upon.png", "meta.json"):
            if not (d / fn).is_file():
                errors.append(f"{st}: missing {fn}")
        if not all((d / fn).is_file() for fn in ("meta.json", "back.png", "cut.png")):
            continue
        meta = json.loads((d / "meta.json").read_text(encoding="utf-8"))
        sc = float(meta.get("scale", 0))
        ip = float(meta.get("innerPad", -1))
        if not (0.45 <= sc <= 0.98):
            errors.append(f"{st}: scale out of range ({sc})")
        if not (0.01 <= ip <= 0.30):
            errors.append(f"{st}: innerPad out of range ({ip})")
        for fn in ("back.png", "cut.png", "upon.png"):
            with Image.open(d / fn) as im:
                if im.size != (OUT_SIZE, OUT_SIZE) or im.mode != "RGBA":
                    errors.append(f"{st}/{fn}: expected 288x288 RGBA, got {im.size} {im.mode}")
        with Image.open(d / "back.png") as back_im:
            bb = back_im.getchannel("A").getbbox()
            if not bb:
                errors.append(f"{st}/back.png: empty alpha")
            else:
                fw = (bb[2] - bb[0]) / OUT_SIZE
                fh = (bb[3] - bb[1]) / OUT_SIZE
                if not (0.85 <= fw <= 0.985 and 0.85 <= fh <= 0.985):
                    errors.append(f"{st}/back.png: fill out of 85%-98.5% range ({fw:.3f}x{fh:.3f})")
        with Image.open(d / "cut.png") as cut_im:
            w, h = cut_im.size
            for cx, cy in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
                if cut_im.getpixel((cx, cy))[3] != 0:
                    errors.append(f"{st}/cut.png: corner ({cx},{cy}) alpha != 0")
            if cut_im.getpixel((w // 2, h // 2))[3] != 255:
                errors.append(f"{st}/cut.png: center alpha != 255")
    return errors


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--overwrite", action="store_true", help="Overwrite all 31 generated mask assets")
    parser.add_argument("--verify", action="store_true", help="Verify all 31 style mask directories")
    args = parser.parse_args()

    all_styles = sorted(GENERATORS.keys())
    if not args.verify:
        generated = []
        for st in all_styles:
            out_dir = MASKS_DIR / st
            if out_dir.is_dir() and not args.overwrite and all((out_dir / f).is_file() for f in ("back.png", "cut.png", "upon.png", "meta.json")):
                continue
            back, cut_a, upon, scale, nearest = GENERATORS[st]()
            _save_mask_entry(st, back, cut_a, upon, scale, nearest=nearest)
            generated.append(st)
        print(f"Generated {len(generated)} style masks: {', '.join(generated) if generated else '(none)'}")

    errors = verify_all(all_styles)
    if errors:
        print("MASK VERIFICATION FAILED:")
        for e in errors:
            print("  -", e)
        return 1
    total_bytes = sum(p.stat().st_size for st in all_styles for p in (MASKS_DIR / st).glob("*.png"))
    print(f"Verified {len(all_styles)}/31 style masks OK (31 styles PNG total: {total_bytes / 1024:.1f} KB)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
