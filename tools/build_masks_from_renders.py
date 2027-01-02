#!/usr/bin/env python3
"""Post-process Nano Banana 3D empty frames (13 styles) + full-bleed optics (7 styles).

Produces production 288x288 RGBA {back.png, cut.png, upon.png, meta.json}
under `assets/masks/<style>/`. Existing 11 masks are left untouched.
"""
from __future__ import annotations

import json
import math
from collections import deque
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[1]
MASKS_DIR = ROOT / "assets" / "masks"
ART_DIR = Path("/Users/alice/.gemini/antigravity/brain/2b6457a2-86d0-4900-a4a2-fa8022902a5c")
OUT_SIZE = 288
SUPERSAMPLE = 576

# Selected best render for each of the 13 framed styles:
# (filename, bg_hint, bg_tol_hard, bg_tol_soft, scale, cut_shape, cut_param, cut_dx, cut_dy, upon_mode)
# cut_shape: "superellipse" (param=exp) | "roundrect" (param=r_frac_of_cut)
# cut_dx, cut_dy: offset in normalized [-1, 1] coords (e.g. for stepped `layer` front card)
FRAMED_SPECS = {
    "blackgold":    ("blackgold_88pct_1798855056450.jpg",  "white", 18.0, 44.0, 0.66, "superellipse", 4.2,  0.000,  0.000, "gold_inner"),
    "braun":        ("braun_1798855032212.jpg",            "dark",  22.0, 52.0, 0.62, "superellipse", 4.4,  0.000,  0.000, "braun_matte"),
    "clear":        ("clear_v3_1798855073926.jpg",         "white", 16.0, 42.0, 0.64, "superellipse", 4.2,  0.000,  0.000, "clear_glass"),
    "clearvoxel":   ("clearvoxel_88pct_1798855115110.jpg", "dark",  18.0, 48.0, 0.56, "roundrect",    0.05, 0.000,  0.000, "glass_inner"),
    "crossstitch":  ("crossstitch_v3_1798855075080.jpg",   "dark",  16.0, 44.0, 0.60, "superellipse", 4.2,  0.000,  0.000, "stitch_weave"),
    "doodle":       ("doodle_final_1798855074563.jpg",     "white", 22.0, 54.0, 0.62, "superellipse", 4.0,  0.000,  0.000, "paper_grain"),
    "glass":        ("glass_88pct_1798855062390.jpg",      "dark",  14.0, 38.0, 0.64, "superellipse", 4.2,  0.000,  0.000, "glass_inner"),
    "irasutoya":    ("irasutoya_v2_1798855070766.jpg",     "dark",  22.0, 54.0, 0.64, "superellipse", 3.8,  0.000,  0.000, "paper_grain"),
    "layer":        ("layer_centered_88_1798855062163.jpg","dark",  18.0, 48.0, 0.60, "superellipse", 4.2, -0.055, -0.052, "card_sheen"),
    "line":         ("line_1798855070520.jpg",             "dark",  16.0, 42.0, 0.68, "superellipse", 4.2,  0.000,  0.000, "none"),
    "perler":       ("perler_v2_1798855126251.jpg",        "dark",  22.0, 54.0, 0.56, "roundrect",    0.06, 0.000,  0.000, "bead_dots"),
    "push":         ("push_1798855071074.jpg",             "white", 20.0, 48.0, 0.60, "superellipse", 3.6,  0.000,  0.000, "push_pillow"),
    "stainedglass": ("stainedglass_1798855073655.jpg",     "white", 18.0, 44.0, 0.60, "superellipse", 4.6,  0.000,  0.000, "stained_lead"),
}


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------

def _coords(size: int = SUPERSAMPLE) -> tuple[np.ndarray, np.ndarray]:
    lin = (np.arange(size, dtype=np.float32) + 0.5) / size * 2.0 - 1.0
    yy, xx = np.meshgrid(lin, lin, indexing="ij")
    return xx, yy


def _clamp01(x: np.ndarray) -> np.ndarray:
    return np.clip(x, 0.0, 1.0)


def _hex(h: str) -> np.ndarray:
    h = h.lstrip("#")
    return np.array([int(h[0:2], 16) / 255.0, int(h[2:4], 16) / 255.0, int(h[4:6], 16) / 255.0], dtype=np.float32)


def _sdf_circle(xx: np.ndarray, yy: np.ndarray, r: float) -> np.ndarray:
    return np.sqrt(xx * xx + yy * yy) - r


def _sdf_round_rect(xx: np.ndarray, yy: np.ndarray, half: float, r: float) -> np.ndarray:
    qx = np.abs(xx) - (half - r)
    qy = np.abs(yy) - (half - r)
    outside = np.sqrt(np.maximum(qx, 0.0) ** 2 + np.maximum(qy, 0.0) ** 2)
    inside = np.minimum(np.maximum(qx, qy), 0.0)
    return outside + inside - r


def _sdf_superellipse(xx: np.ndarray, yy: np.ndarray, half: float, exp: float = 4.2) -> np.ndarray:
    ax = np.maximum(np.abs(xx) / half, 1e-6)
    ay = np.maximum(np.abs(yy) / half, 1e-6)
    p = ax ** exp + ay ** exp
    f = p ** (1.0 / exp) - 1.0
    inv = 1.0 / exp - 1.0
    coeff = (p ** inv) / half
    gx = coeff * (ax ** (exp - 1.0))
    gy = coeff * (ay ** (exp - 1.0))
    return f / np.maximum(np.sqrt(gx * gx + gy * gy), 1e-4)


def _aa_mask(sdf: np.ndarray, aa: float = 2.2 / SUPERSAMPLE) -> np.ndarray:
    return _clamp01(0.5 - sdf / aa)


def _stroke_mask(sdf: np.ndarray, center: float, width: float, aa: float = 2.2 / SUPERSAMPLE) -> np.ndarray:
    return _aa_mask(np.abs(sdf - center) - width * 0.5, aa)


def _alpha_over(dst: np.ndarray, src_rgb: np.ndarray, src_a: np.ndarray) -> np.ndarray:
    sa = _clamp01(src_a)[..., None]
    da = dst[..., 3:4]
    out_a = sa + da * (1.0 - sa)
    rgb = np.where(
        out_a > 1e-6,
        (src_rgb * sa + dst[..., :3] * da * (1.0 - sa)) / np.maximum(out_a, 1e-6),
        0.0,
    )
    return np.concatenate([rgb, out_a], axis=-1).astype(np.float32)


def _vgrad(yy: np.ndarray, c0: np.ndarray, c1: np.ndarray) -> np.ndarray:
    t = _clamp01((yy + 0.92) / 1.84)[..., None]
    return c0 * (1.0 - t) + c1 * t


def _save_rgba(arr: np.ndarray, path: Path) -> None:
    u8 = (_clamp01(arr) * 255.0 + 0.5).astype(np.uint8)
    im = Image.fromarray(u8).resize((OUT_SIZE, OUT_SIZE), Image.Resampling.LANCZOS)
    px = np.asarray(im, dtype=np.uint8).copy()
    px[px[..., 3] <= 2, 3] = 0
    path.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(px).save(path, format="PNG", optimize=True)


def _save_cut(arr: np.ndarray, path: Path) -> None:
    u8 = (_clamp01(arr) * 255.0 + 0.5).astype(np.uint8)
    im = Image.fromarray(u8).resize((OUT_SIZE, OUT_SIZE), Image.Resampling.LANCZOS)
    px = np.asarray(im, dtype=np.uint8).copy()
    px[..., :3] = 0
    px[px[..., 3] <= 2, 3] = 0
    path.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(px).save(path, format="PNG", optimize=True)


def _save_pil_rgba(im: Image.Image, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    im.save(path, format="PNG", optimize=True)


# ---------------------------------------------------------------------------
# Edge-connected flood-fill matting for solid-background studio renders
# ---------------------------------------------------------------------------

def extract_frame_rgba(
    img_path: Path,
    tol_hard: float,
    tol_soft: float,
    target_fill: float = 0.91,
    bg_hint: str = "dark",
) -> tuple[Image.Image, tuple[int, int, int, int]]:
    rgb = np.asarray(Image.open(img_path).convert("RGB"), dtype=np.float32)
    h, w = rgb.shape[:2]

    # Sample median background color from 4 corner 16x16 patches
    p = 16
    corners = np.concatenate([
        rgb[:p, :p].reshape(-1, 3),
        rgb[:p, -p:].reshape(-1, 3),
        rgb[-p:, :p].reshape(-1, 3),
        rgb[-p:, -p:].reshape(-1, 3),
    ], axis=0)
    bg_col = np.median(corners, axis=0)
    dist = np.linalg.norm(rgb - bg_col[None, None, :], axis=-1)

    # Edge-connected BFS flood fill through background pixels (< tol_soft)
    is_bg_cand = dist < tol_soft
    bg_mask = np.zeros((h, w), dtype=bool)
    q: deque[tuple[int, int]] = deque()
    for x in range(w):
        if is_bg_cand[0, x]:
            bg_mask[0, x] = True
            q.append((0, x))
        if is_bg_cand[h - 1, x] and not bg_mask[h - 1, x]:
            bg_mask[h - 1, x] = True
            q.append((h - 1, x))
    for y in range(1, h - 1):
        if is_bg_cand[y, 0] and not bg_mask[y, 0]:
            bg_mask[y, 0] = True
            q.append((y, 0))
        if is_bg_cand[y, w - 1] and not bg_mask[y, w - 1]:
            bg_mask[y, w - 1] = True
            q.append((y, w - 1))

    while q:
        cy, cx = q.popleft()
        if cy > 0 and not bg_mask[cy - 1, cx] and is_bg_cand[cy - 1, cx]:
            bg_mask[cy - 1, cx] = True
            q.append((cy - 1, cx))
        if cy + 1 < h and not bg_mask[cy + 1, cx] and is_bg_cand[cy + 1, cx]:
            bg_mask[cy + 1, cx] = True
            q.append((cy + 1, cx))
        if cx > 0 and not bg_mask[cy, cx - 1] and is_bg_cand[cy, cx - 1]:
            bg_mask[cy, cx - 1] = True
            q.append((cy, cx - 1))
        if cx + 1 < w and not bg_mask[cy, cx + 1] and is_bg_cand[cy, cx + 1]:
            bg_mask[cy, cx + 1] = True
            q.append((cy, cx + 1))

    # Build smooth anti-aliased alpha: strictly 0 inside bg core, ramp on boundary band
    alpha = np.ones((h, w), dtype=np.float32)
    alpha[bg_mask & (dist <= tol_hard)] = 0.0
    soft_band = bg_mask & (dist > tol_hard)
    alpha[soft_band] = np.clip((dist[soft_band] - tol_hard) / max(tol_soft - tol_hard, 1.0), 0.0, 1.0)

    # Also knock out a 1-px outer fringe right next to bg_mask where JPG ringing leaked bg color
    edge_rgba = rgb.copy()
    bg_u8 = alpha <= 0.02
    # Mild color decontamination on semi-transparent boundary pixels
    dec = (alpha > 0.02) & (alpha < 0.98)
    if dec.any():
        a_dec = alpha[dec, None]
        recovered = (edge_rgba[dec] - bg_col[None, :] * (1.0 - a_dec)) / np.maximum(a_dec, 0.25)
        edge_rgba[dec] = np.clip(recovered, 0.0, 255.0)
    edge_rgba[bg_u8] = 0.0

    rgba_u8 = np.concatenate([edge_rgba, alpha[..., None] * 255.0], axis=-1).astype(np.uint8)
    raw_im = Image.fromarray(rgba_u8)

    # Slight 1-px erosion on alpha to remove any residual white/dark JPG halo
    # (gentle: threshold bbox on alpha > 40 so faint dust never throws off centering)
    a_im = raw_im.getchannel("A")
    hard_a = a_im.point(lambda v: 255 if v > 48 else 0)
    bbox = hard_a.getbbox()
    if bbox is None:
        raise RuntimeError(f"Empty cutout for {img_path}")
    bx0, by0, bx1, by1 = bbox
    cropped = raw_im.crop((bx0, by0, bx1, by1))

    # Normalize onto 576x576 supersampled canvas filling ~target_fill on max side
    target_px = int(round(SUPERSAMPLE * target_fill))
    cw, ch = cropped.size
    ratio = target_px / max(cw, ch)
    nw = max(1, int(round(cw * ratio)))
    nh = max(1, int(round(ch * ratio)))
    resized = cropped.resize((nw, nh), Image.Resampling.LANCZOS)
    canvas = Image.new("RGBA", (SUPERSAMPLE, SUPERSAMPLE), (0, 0, 0, 0))
    ox = (SUPERSAMPLE - nw) // 2
    oy = (SUPERSAMPLE - nh) // 2
    canvas.alpha_composite(resized, (ox, oy))

    out_288 = canvas.resize((OUT_SIZE, OUT_SIZE), Image.Resampling.LANCZOS)
    # Clean tiny ringing alpha <= 3
    px = np.asarray(out_288, dtype=np.uint8).copy()
    px[px[..., 3] <= 3, 3] = 0
    return Image.fromarray(px), bbox


def build_upon_for_frame(sdf_cut: np.ndarray, cut_a: np.ndarray, xx: np.ndarray, yy: np.ndarray, mode: str) -> np.ndarray:
    upon = np.zeros((SUPERSAMPLE, SUPERSAMPLE, 4), dtype=np.float32)
    if mode == "none":
        return upon
    white = np.ones((*cut_a.shape, 3), dtype=np.float32)
    black = np.zeros((*cut_a.shape, 3), dtype=np.float32)

    def add_soft_recess(top_a: float = 0.14, bot_a: float = 0.20) -> None:
        nonlocal upon
        ring = _clamp01(1.0 - np.abs(sdf_cut + 0.012) / 0.014)
        top_w = _clamp01(0.55 - yy * 0.65)
        bot_w = _clamp01(0.55 + yy * 0.65)
        upon = _alpha_over(upon, black, ring * top_w * top_a * cut_a)
        upon = _alpha_over(upon, white, ring * bot_w * bot_a * cut_a)

    if mode == "soft_recess":
        add_soft_recess()
    elif mode == "gold_inner":
        gold = _hex("#EED08B")
        upon = _alpha_over(upon, gold, _stroke_mask(sdf_cut, 0.0, 0.012) * 0.68)
        sheen = _clamp01(1.0 - np.abs((xx * 0.8 + yy * 0.6) + 0.25) / 0.26) * cut_a * 0.07
        upon = _alpha_over(upon, gold, sheen)
    elif mode == "glass_inner":
        # Subtle diagonal optical sheen sweep + crisp refractive highlight rim (center kept very clear).
        diag = _clamp01(1.0 - np.abs((xx * 0.72 + yy * 0.68) + 0.28) / 0.24) * cut_a * 0.14
        upon = _alpha_over(upon, white, diag)
        upon = _alpha_over(upon, white, _stroke_mask(sdf_cut, 0.0, 0.015) * _clamp01(0.65 - yy * 0.7) * 0.50)
        upon = _alpha_over(upon, _hex("#A8D8FF"), _stroke_mask(sdf_cut, 0.0, 0.012) * _clamp01(0.50 + yy * 0.7) * 0.30)
    elif mode == "clear_glass":
        diag = _clamp01(1.0 - np.abs((xx * 0.75 + yy * 0.65) + 0.26) / 0.28) * cut_a * 0.09
        upon = _alpha_over(upon, white, diag)
        upon = _alpha_over(upon, white, _stroke_mask(sdf_cut, -0.004, 0.010) * _clamp01(0.55 - yy * 0.8) * 0.34)
    elif mode == "braun_matte":
        add_soft_recess(0.18, 0.16)
        diffuse = _clamp01(0.32 - (xx * 0.4 + yy * 0.9) * 0.55) * cut_a * 0.07
        upon = _alpha_over(upon, _hex("#FFF9F0"), diffuse)
    elif mode == "card_sheen":
        add_soft_recess(0.12, 0.18)
        top_band = _clamp01(0.30 - yy * 0.95) * cut_a * 0.10
        upon = _alpha_over(upon, white, top_band)
    elif mode == "push_pillow":
        add_soft_recess(0.12, 0.18)
        # Soft top-left balloon specular dome + faint lower-right pillow cushion shade
        spec = _clamp01(1.0 - np.sqrt((xx + 0.26) ** 2 + (yy + 0.28) ** 2) / 0.46)
        upon = _alpha_over(upon, white, (spec ** 2) * cut_a * 0.18)
        shade = _clamp01(np.sqrt((xx - 0.10) ** 2 + (yy - 0.12) ** 2) - 0.36) * cut_a * 0.14
        upon = _alpha_over(upon, black, shade)
    elif mode == "stitch_weave":
        add_soft_recess(0.14, 0.16)
        # Ultra-light Aida cross-stitch micro-weave inside window (~0.08 alpha)
        idx_x = (np.arange(SUPERSAMPLE)[None, :] % 18)
        idx_y = (np.arange(SUPERSAMPLE)[:, None] % 18)
        diag_x = (np.abs(idx_x - idx_y) <= 1) | (np.abs(idx_x - (17 - idx_y)) <= 1)
        upon = _alpha_over(upon, _hex("#FFF8EE"), diag_x.astype(np.float32) * cut_a * 0.075)
        grid_dark = ((idx_x == 0) | (idx_y == 0)).astype(np.float32)
        upon = _alpha_over(upon, _hex("#6B533E"), grid_dark * cut_a * 0.07)
    elif mode == "bead_dots":
        # Ultra-light perler bead highlight & pinhole micro-pattern inside window (~0.09 alpha)
        fx = (np.arange(SUPERSAMPLE, dtype=np.float32)[None, :] * 24.0 / SUPERSAMPLE) % 1.0 - 0.5
        fy = (np.arange(SUPERSAMPLE, dtype=np.float32)[:, None] * 24.0 / SUPERSAMPLE) % 1.0 - 0.5
        d = np.sqrt(fx * fx + fy * fy)
        pin = (d < 0.12).astype(np.float32)
        hi = ((fx < -0.05) & (fy < -0.05) & (d > 0.18) & (d < 0.36)).astype(np.float32)
        upon = _alpha_over(upon, black, pin * cut_a * 0.09)
        upon = _alpha_over(upon, white, hi * cut_a * 0.10)
    elif mode == "paper_grain":
        rng = np.random.default_rng(4242)
        grain = rng.normal(0.0, 1.0, (SUPERSAMPLE, SUPERSAMPLE)).astype(np.float32)
        warm = _hex("#F8EFE0")
        upon = _alpha_over(upon, warm, _clamp01(grain * 0.5 + 0.5) * cut_a * 0.055)
        upon = _alpha_over(upon, _hex("#7A6450"), _clamp01(-grain * 0.5) * cut_a * 0.045)
    elif mode == "stained_lead":
        add_soft_recess(0.18, 0.14)
        upon = _alpha_over(upon, _hex("#12151E"), _stroke_mask(sdf_cut, 0.0, 0.016) * 0.72)
        facet = _clamp01(1.0 - np.abs((xx * 0.8 - yy * 0.6) - 0.12) / 0.24) * cut_a * 0.10
        upon = _alpha_over(upon, white, facet)
    return upon


def build_framed_13() -> None:
    xx, yy = _coords()
    for st, (fname, bg_hint, th, ts, scale, cshape, cparam, dx, dy, umode) in FRAMED_SPECS.items():
        src_path = ART_DIR / fname
        if not src_path.is_file():
            raise FileNotFoundError(f"Missing render for {st}: {src_path}")
        target_fill = 0.91
        if st in ("clearvoxel", "perler"):
            target_fill = 0.915
        back_im, orig_bb = extract_frame_rgba(src_path, th, ts, target_fill=target_fill, bg_hint=bg_hint)

        # Build positive-polarity cut mask precisely matching inner recessed well
        cx = xx - dx
        cy = yy - dy
        if cshape == "superellipse":
            sdf_c = _sdf_superellipse(cx, cy, scale + 0.012, cparam)
        elif cshape == "roundrect":
            sdf_c = _sdf_round_rect(cx, cy, scale + 0.010, cparam)
        else:
            sdf_c = _sdf_circle(cx, cy, scale + 0.012)
        ca = _aa_mask(sdf_c)
        cut = np.zeros((SUPERSAMPLE, SUPERSAMPLE, 4), dtype=np.float32)
        cut[..., 3] = ca
        upon = build_upon_for_frame(sdf_c, ca, cx, cy, umode)

        out_dir = MASKS_DIR / st
        _save_pil_rgba(back_im, out_dir / "back.png")
        _save_cut(cut, out_dir / "cut.png")
        _save_rgba(upon, out_dir / "upon.png")
        meta = {"scale": round(scale, 3), "innerPad": round((1.0 - scale) / 2.0, 4)}
        (out_dir / "meta.json").write_text(json.dumps(meta, indent=2) + "\n", encoding="utf-8")

        bb2 = back_im.getchannel("A").getbbox()
        fw = (bb2[2] - bb2[0]) / OUT_SIZE if bb2 else 0
        fh = (bb2[3] - bb2[1]) / OUT_SIZE if bb2 else 0
        print(f"[framed] {st:13s} <- {fname:36s} fill={fw:.3f}x{fh:.3f} scale={scale:.2f}")


# ---------------------------------------------------------------------------
# 7 True Full-Bleed Styles (scale=0.91 so full-bleed icons stay FULL SIZE!)
# ---------------------------------------------------------------------------

def build_fullbleed_7() -> None:
    xx, yy = _coords()
    half = 0.91
    scale = 0.91  # Matches actual full-bleed adapted icon size (1:1 zero shrinking!)
    ip = round((1.0 - scale) / 2.0, 4)

    def write_style(st: str, back: np.ndarray, ca: np.ndarray, upon: np.ndarray) -> None:
        cut = np.zeros((SUPERSAMPLE, SUPERSAMPLE, 4), dtype=np.float32)
        cut[..., 3] = ca
        out_dir = MASKS_DIR / st
        _save_rgba(back, out_dir / "back.png")
        _save_cut(cut, out_dir / "cut.png")
        _save_rgba(upon, out_dir / "upon.png")
        (out_dir / "meta.json").write_text(json.dumps({"scale": scale, "innerPad": ip}, indent=2) + "\n", encoding="utf-8")
        print(f"[full]   {st:13s} fill~0.91 scale={scale:.2f} innerPad={ip:.3f}")

    # 1. ios6 (classic rounded rect r=0.175*w, brushed silver back, pure crescent top glass gloss!)
    sdf = _sdf_round_rect(xx, yy, half, 0.318)
    ba = _aa_mask(sdf)
    rng = np.random.default_rng(701)
    brush = np.repeat(rng.normal(0, 0.008, (SUPERSAMPLE, 1, 1)).astype(np.float32), SUPERSAMPLE, axis=1)
    back = _alpha_over(np.zeros((SUPERSAMPLE, SUPERSAMPLE, 4), dtype=np.float32), _vgrad(yy, _hex("#E7EBF1"), _hex("#C8D0DC")) + brush, ba)
    upon = np.zeros_like(back)
    dome_sdf = np.sqrt((xx / 1.32) ** 2 + ((yy + 1.02) / 1.12) ** 2) - 1.0
    dome_m = _aa_mask(dome_sdf, 0.012) * ba
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), dome_m * _clamp01(0.42 - yy * 0.52) * 0.38)
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), _stroke_mask(sdf, -0.012, 0.014) * _clamp01(0.55 - yy * 0.85) * ba * 0.58)
    upon = _alpha_over(upon, np.zeros((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), _stroke_mask(sdf, -0.004, 0.008) * ba * 0.22)
    write_style("ios6", back, ba, upon)

    # 2. liuli (superellipse 4.2, crystal translucent frosted back, thick glass refraction rim!)
    sdf = _sdf_superellipse(xx, yy, half, 4.2)
    ba = _aa_mask(sdf)
    back = _alpha_over(np.zeros_like(back), _vgrad(yy, _hex("#F2F9FF"), _hex("#CFE2F5")), ba * 0.90)
    upon = np.zeros_like(back)
    rim_hi = _stroke_mask(sdf, -0.018, 0.022) * _clamp01(0.75 - (xx + yy) * 0.50) * ba
    rim_cool = _stroke_mask(sdf, -0.018, 0.022) * _clamp01(0.55 + (xx + yy) * 0.50) * ba
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), rim_hi * 0.88)
    upon = _alpha_over(upon, _hex("#B4DAFF"), rim_cool * 0.58)
    top_arc = _clamp01(0.35 - yy * 1.15) * ba * 0.14
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), top_arc)
    diag_sheen = _clamp01(1.0 - np.abs((xx * 0.72 + yy * 0.68) + 0.30) / 0.26) * ba * 0.11
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), diag_sheen)
    write_style("liuli", back, ba, upon)

    # 3. spatial (true visionOS circle, frosted silver disc, crisp optical glass ring!)
    sdf = _sdf_circle(xx, yy, half)
    ba = _aa_mask(sdf)
    back = _alpha_over(np.zeros_like(back), _vgrad(yy, _hex("#F0F4FA"), _hex("#CFD9E8")), ba * 0.95)
    upon = np.zeros_like(back)
    rim_hi = _stroke_mask(sdf, -0.014, 0.020) * _clamp01(0.75 - (xx + yy) * 0.48) * ba
    rim_cool = _stroke_mask(sdf, -0.014, 0.018) * _clamp01(0.55 + (xx + yy) * 0.48) * ba
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), rim_hi * 0.90)
    upon = _alpha_over(upon, _hex("#C2D8F6"), rim_cool * 0.55)
    top_arc = _stroke_mask(sdf, -0.036, 0.018) * _clamp01(0.30 - yy * 1.0) * ba * 0.35
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), top_arc)
    dome_glint = _clamp01(1.0 - np.sqrt((xx + 0.22) ** 2 + (yy + 0.36) ** 2) / 0.68) * ba * 0.11
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), dome_glint)
    write_style("spatial", back, ba, upon)

    # 4. fangwu (superellipse 4.8, soft satin warm cream back, gentle 2.5D top sheen & bevel!)
    sdf = _sdf_superellipse(xx, yy, half, 4.8)
    ba = _aa_mask(sdf)
    back = _alpha_over(np.zeros_like(back), _vgrad(yy, _hex("#F3ECE0"), _hex("#E1D5C2")), ba)
    upon = np.zeros_like(back)
    upon = _alpha_over(upon, _hex("#FFF9F0"), _stroke_mask(sdf, -0.016, 0.020) * _clamp01(0.55 - yy * 0.90) * ba * 0.52)
    upon = _alpha_over(upon, _hex("#786550"), _stroke_mask(sdf, -0.008, 0.012) * _clamp01(0.45 + yy * 0.80) * ba * 0.24)
    upon = _alpha_over(upon, _hex("#FFFDF9"), _clamp01(0.28 - yy * 0.85) * ba * 0.08)
    write_style("fangwu", back, ba, upon)

    # 5. kcute (superellipse 3.4, cozy blush cream back, crisp warm cocoa hairline!)
    sdf = _sdf_superellipse(xx, yy, half, 3.4)
    ba = _aa_mask(sdf)
    back = _alpha_over(np.zeros_like(back), _vgrad(yy, _hex("#FFF5EE"), _hex("#F5E2D6")), ba)
    upon = np.zeros_like(back)
    upon = _alpha_over(upon, _hex("#785242"), _stroke_mask(sdf, -0.012, 0.024) * ba * 0.86)
    upon = _alpha_over(upon, np.ones((SUPERSAMPLE, SUPERSAMPLE, 3), dtype=np.float32), _stroke_mask(sdf, -0.030, 0.014) * _clamp01(0.55 - yy * 0.85) * ba * 0.36)
    upon = _alpha_over(upon, _hex("#FFF8F2"), _clamp01(1.0 - np.sqrt((xx + 0.18) ** 2 + (yy + 0.34) ** 2) / 0.72) * ba * 0.09)
    write_style("kcute", back, ba, upon)

    # 6. minimal (superellipse 4.2, clean cool-slate back, ultra-subtle 1px anti-melt edge!)
    sdf = _sdf_superellipse(xx, yy, half, 4.2)
    ba = _aa_mask(sdf)
    back = _alpha_over(np.zeros_like(back), _vgrad(yy, _hex("#F5F7FA"), _hex("#E5EAF0")), ba)
    upon = np.zeros_like(back)
    upon = _alpha_over(upon, _hex("#64748B"), _stroke_mask(sdf, -0.004, 0.008) * ba * 0.18)
    write_style("minimal", back, ba, upon)

    # 7. nook (superellipse 3.8, cozy matte sage-ivory back, gentle warm rim!)
    sdf = _sdf_superellipse(xx, yy, half, 3.8)
    ba = _aa_mask(sdf)
    back = _alpha_over(np.zeros_like(back), _vgrad(yy, _hex("#FAF4E6"), _hex("#ECE3CE")), ba)
    upon = np.zeros_like(back)
    upon = _alpha_over(upon, _hex("#B59D7D"), _stroke_mask(sdf, -0.008, 0.016) * ba * 0.32)
    write_style("nook", back, ba, upon)


def main() -> int:
    build_framed_13()
    build_fullbleed_7()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
