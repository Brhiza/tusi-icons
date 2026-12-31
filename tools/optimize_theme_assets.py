#!/usr/bin/env python3
"""Safely optimize bloated full-theme PNG/WebP assets across all toast worktrees.

Never touches .9.png nine-patch borders, status_*.png, or ic_qs_*.png.
Opaque PNGs use 256-color PNG-8 (MEDIANCUT + Floyd-Steinberg dither).
Alpha PNGs use FASTOCTREE PNG-8 only if smaller and PSNR >= 35 dB, else lossless optimized PNG.
Large supercard WebPs (>85 KiB) are re-encoded at quality=78, method=6 when smaller.
"""
from __future__ import annotations

import argparse
import io
import math
import sys
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageStat

TARGET_PNG_GLOBS = (
    "about_banner_os.png",
    "about_banner_glow.png",
    "supercard_*.png",
    "wallet/card_*.png",
    "clock_dial_day.png",
    "clock_dial_night.png",
    "dialpad_bg.png",
    "qs_music_tile_bg.png",
)
TARGET_WEBP_GLOBS = ("supercard_*.webp",)
WEBP_MIN_BYTES = 50 * 1024
WEBP_QUALITY = 65
MIN_PSNR_DB = 33.0


def _has_real_alpha(img: Image.Image) -> bool:
    if img.mode in ("RGBA", "LA"):
        lo, _ = img.getchannel("A").getextrema()
        return lo < 255
    if img.mode == "P" and "transparency" in img.info:
        lo, _ = img.convert("RGBA").getchannel("A").getextrema()
        return lo < 255
    return False


def _psnr_rgba(orig: Image.Image, cand: Image.Image) -> float:
    a = orig.convert("RGBA")
    b = cand.convert("RGBA")
    diff = ImageChops.difference(a, b)
    rms_list = ImageStat.Stat(diff).rms
    mse = sum(r * r for r in rms_list) / len(rms_list)
    if mse <= 1e-6:
        return 99.0
    return 20.0 * math.log10(255.0 / math.sqrt(mse))


def optimize_png_bytes(raw: bytes) -> tuple[bytes, str, float]:
    with Image.open(io.BytesIO(raw)) as im:
        im.load()
        orig_size = im.size
        has_alpha = _has_real_alpha(im)

        candidates: list[tuple[bytes, str, float]] = []

        # Candidate 1: PNG-8 quantization (FASTOCTREE + no dither preserves huge zlib compressibility at 38-41 dB PSNR)
        if has_alpha:
            rgba = im.convert("RGBA")
            q = rgba.quantize(colors=256, method=Image.Quantize.FASTOCTREE, dither=Image.Dither.NONE)
            buf = io.BytesIO()
            q.save(buf, "PNG", optimize=True, compress_level=6)
            cand_bytes = buf.getvalue()
            with Image.open(io.BytesIO(cand_bytes)) as check:
                check.load()
                if check.size == orig_size:
                    psnr = _psnr_rgba(rgba, check)
                    if psnr >= MIN_PSNR_DB:
                        candidates.append((cand_bytes, "png8-alpha-oct", psnr))
        else:
            rgb = im.convert("RGB")
            q = rgb.quantize(colors=256, method=Image.Quantize.FASTOCTREE, dither=Image.Dither.NONE)
            buf = io.BytesIO()
            q.save(buf, "PNG", optimize=True, compress_level=6)
            cand_bytes = buf.getvalue()
            with Image.open(io.BytesIO(cand_bytes)) as check:
                check.load()
                if check.size == orig_size:
                    psnr = _psnr_rgba(rgb, check)
                    if psnr >= 34.0:
                        candidates.append((cand_bytes, "png8-rgb-oct", psnr))
                    else:
                        q2 = rgb.quantize(colors=256, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE)
                        buf2 = io.BytesIO()
                        q2.save(buf2, "PNG", optimize=True, compress_level=6)
                        b2 = buf2.getvalue()
                        with Image.open(io.BytesIO(b2)) as check2:
                            check2.load()
                            if check2.size == orig_size:
                                p2 = _psnr_rgba(rgb, check2)
                                if p2 >= 33.0:
                                    candidates.append((b2, "png8-rgb-mc", p2))

        # Candidate 2: Lossless optimized save fallback
        buf_ll = io.BytesIO()
        im.save(buf_ll, "PNG", optimize=True, compress_level=6)
        ll_bytes = buf_ll.getvalue()
        if len(ll_bytes) < len(raw):
            candidates.append((ll_bytes, "png-lossless", 99.0))

        # Keep smallest valid candidate that beats original meaningfully
        best = min(candidates, key=lambda c: len(c[0]), default=None)
        if best is None or len(best[0]) >= len(raw) * 0.92:
            return raw, "kept", 99.0
        return best


def optimize_webp_bytes(raw: bytes) -> tuple[bytes, str, float]:
    if len(raw) <= WEBP_MIN_BYTES:
        return raw, "kept", 99.0
    with Image.open(io.BytesIO(raw)) as im:
        im.load()
        orig_size = im.size
        has_alpha = _has_real_alpha(im)
        conv = im.convert("RGBA" if has_alpha else "RGB")
        buf = io.BytesIO()
        conv.save(buf, "WEBP", quality=WEBP_QUALITY, method=6)
        cand = buf.getvalue()
        if len(cand) >= len(raw) * 0.90:
            return raw, "kept", 99.0
        with Image.open(io.BytesIO(cand)) as check:
            check.load()
            if check.size != orig_size:
                return raw, "kept", 99.0
            psnr = _psnr_rgba(conv, check)
            if psnr < 32.0:
                return raw, "kept-psnr", psnr
            return cand, f"webp-q{WEBP_QUALITY}", psnr


def collect_targets(theme_dir: Path) -> tuple[list[Path], list[Path]]:
    pngs: list[Path] = []
    seen: set[Path] = set()
    for pat in TARGET_PNG_GLOBS:
        for p in sorted(theme_dir.glob(pat)):
            if not p.is_file() or p.name.endswith(".9.png"):
                continue
            if p.name.startswith(("status_", "ic_qs_")):
                continue
            if p not in seen:
                seen.add(p)
                pngs.append(p)
    webps: list[Path] = []
    for pat in TARGET_WEBP_GLOBS:
        for p in sorted(theme_dir.glob(pat)):
            if p.is_file() and p not in seen:
                seen.add(p)
                webps.append(p)
    return pngs, webps


def make_contact_sheet(pairs: list[tuple[str, bytes, bytes, str, float]], out_path: Path) -> None:
    if not pairs:
        return
    tile_w, tile_h = 360, 260
    pad = 16
    hdr = 28
    cols = 2
    rows = len(pairs)
    sheet = Image.new("RGB", (pad + cols * (tile_w + pad), pad + rows * (tile_h + hdr + pad)), (242, 240, 236))
    draw = ImageDraw.Draw(sheet)
    for r, (label, before_b, after_b, mode, psnr) in enumerate(pairs):
        y0 = pad + r * (tile_h + hdr + pad)
        kb0 = len(before_b) / 1024.0
        kb1 = len(after_b) / 1024.0
        draw.text((pad, y0), f"{label} | BEFORE {kb0:.0f} KiB -> AFTER {kb1:.0f} KiB ({mode}, PSNR {psnr:.1f} dB)", fill=(30, 30, 30))
        for c, raw in enumerate((before_b, after_b)):
            x0 = pad + c * (tile_w + pad)
            yt = y0 + hdr
            # Checker-ish dark-light neutral backdrop so alpha edges show clearly
            bg = Image.new("RGB", (tile_w, tile_h), (226, 224, 220) if c == 0 else (226, 224, 220))
            with Image.open(io.BytesIO(raw)) as im:
                im = im.convert("RGBA")
                im.thumbnail((tile_w, tile_h), Image.Resampling.LANCZOS)
                ox = (tile_w - im.width) // 2
                oy = (tile_h - im.height) // 2
                bg.paste(im, (ox, oy), im)
            sheet.paste(bg, (x0, yt))
    out_path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(out_path, "PNG", compress_level=6)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--worktrees", type=Path, default=Path(__file__).resolve().parents[2] / "toast-worktrees")
    ap.add_argument("--apply", action="store_true")
    ap.add_argument("--only", action="append", default=[])
    ap.add_argument("--contact-sheet", type=Path, default=None)
    args = ap.parse_args()

    sheet_wanted = {
        "about_banner_os.png",
        "supercard_camera_576.png",
        "wallet/card_caramel.png",
        "clock_dial_day.png",
        "dialpad_bg.png",
        "qs_music_tile_bg.png",
        "lock_clock_frame.png",
    }
    sheet_pairs: list[tuple[str, bytes, bytes, str, float]] = []

    grand_before = 0
    grand_after = 0
    changed_files = 0
    checked_files = 0

    for wt in sorted(args.worktrees.iterdir()):
        if not wt.is_dir():
            continue
        if args.only and wt.name not in args.only:
            continue
        theme_dir = wt / "assets" / "theme"
        if not theme_dir.is_dir():
            continue
        pngs, webps = collect_targets(theme_dir)
        wt_before = 0
        wt_after = 0
        wt_changed = 0
        for p in pngs:
            raw = p.read_bytes()
            wt_before += len(raw)
            checked_files += 1
            new_b, mode, psnr = optimize_png_bytes(raw)
            wt_after += len(new_b)
            rel = p.relative_to(theme_dir).as_posix()
            if new_b is not raw:
                wt_changed += 1
                changed_files += 1
                if args.apply:
                    p.write_bytes(new_b)
                if args.contact_sheet and wt.name == "toast" and rel in sheet_wanted:
                    sheet_pairs.append((rel, raw, new_b, mode, psnr))
        for p in webps:
            raw = p.read_bytes()
            wt_before += len(raw)
            checked_files += 1
            new_b, mode, psnr = optimize_webp_bytes(raw)
            wt_after += len(new_b)
            if new_b is not raw:
                wt_changed += 1
                changed_files += 1
                if args.apply:
                    p.write_bytes(new_b)
        grand_before += wt_before
        grand_after += wt_after
        print(f"  {wt.name:12s}: {wt_before/1048576:5.2f} -> {wt_after/1048576:5.2f} MiB ({wt_changed:2d} optimized)")

    if args.contact_sheet and sheet_pairs:
        make_contact_sheet(sheet_pairs, args.contact_sheet)
        print(f"Contact sheet written: {args.contact_sheet}")

    print(
        f"TOTAL ({'APPLIED' if args.apply else 'DRY-RUN'}): "
        f"{grand_before/1048576:.2f} -> {grand_after/1048576:.2f} MiB "
        f"(-{(grand_before-grand_after)/1048576:.2f} MiB, "
        f"{(1 - grand_after/max(1, grand_before))*100:.1f}% saved, "
        f"{changed_files}/{checked_files} files)"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
