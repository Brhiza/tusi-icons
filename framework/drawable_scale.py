"""Build-time uniform canvas-margin normalization for non-toast/glass/line packs.

Keeps source PNGs on disk untouched while scaling centered 236/288 icons up to
262/288 (safe clamped <= 276/288) so launcher visuals match toast's presence.
"""
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
import os
from pathlib import Path
import shutil

from PIL import Image

from common import link_or_copy

TARGET_FILL_PX = 262
SOURCE_FILL_PX = 236
CANVAS_SIZE = 288
MAX_SAFE_BBOX = 276
ALPHA_CUTOFF = 12
MIN_CHECK_CANVAS = 128
NORM_VERSION = 'v1-262'
SKIP_NAMES = frozenset({'toast_self.png'})
_NO_NORM_STYLES = frozenset({'toast', 'glass', 'line'})


def _file_sha256(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def needs_apk_normalization(product):
    if product is None:
        return False
    if getattr(product, 'style', '') in _NO_NORM_STYLES:
        return False
    if getattr(product, 'backdrop', False):
        return False
    return True


def normalize_rgba(im):
    """Scale centered content up toward 262/288 without clipping or changing aspect ratio."""
    rgba = im.convert('RGBA') if im.mode != 'RGBA' else im.copy()
    cw, ch = rgba.size
    if cw != ch or max(cw, ch) < MIN_CHECK_CANVAS:
        return rgba
    alpha = rgba.getchannel('A').point(lambda v: 0 if v <= ALPHA_CUTOFF else v)
    bbox = alpha.getbbox()
    if not bbox:
        return rgba
    x0, y0, x1, y1 = bbox
    cx = cw / 2.0
    cy = ch / 2.0
    span_x = 2.0 * max(cx - x0, x1 - cx)
    span_y = 2.0 * max(cy - y0, y1 - cy)
    span = max(1.0, span_x, span_y)
    factor = TARGET_FILL_PX / SOURCE_FILL_PX
    max_factor = (MAX_SAFE_BBOX * cw / CANVAS_SIZE) / span
    eff = min(factor, max(1.0, max_factor))
    if eff <= 1.002:
        return rgba
    nw = max(1, int(round(cw * eff)))
    nh = max(1, int(round(ch * eff)))
    scaled = rgba.resize((nw, nh), Image.Resampling.LANCZOS)
    ox = (nw - cw) // 2
    oy = (nh - ch) // 2
    return scaled.crop((ox, oy, ox + cw, oy + ch))


def _normalize_file(src_path, dst_path):
    with Image.open(src_path) as raw:
        out = normalize_rgba(raw)
        out.save(dst_path, format='PNG', compress_level=6)


def stage_normalized_dir(sources, prev_dir, cache_path, out_dir, work, use_cache, label=''):
    """Normalize PNGs incrementally with SHA-256 caching; returns (out_dir, cache_state)."""
    out_dir = Path(out_dir)
    prev_dir = Path(prev_dir)
    cache_path = Path(cache_path)
    out_dir.mkdir(parents=True, exist_ok=True)
    previous = {}
    if use_cache and prev_dir.is_dir() and not cache_path.is_symlink() and cache_path.is_file():
        try:
            info = json.loads(cache_path.read_text(encoding='utf-8'))
            if info.get('version') == NORM_VERSION and isinstance(info.get('entries'), dict):
                previous = info['entries']
        except (OSError, ValueError, TypeError):
            previous = {}

    workers = min(os.cpu_count() or 4, 12)
    sources = sorted(Path(p) for p in sources)

    def _process(src_path):
        name = src_path.name
        dst_path = out_dir / name
        if name in SKIP_NAMES:
            link_or_copy(src_path, dst_path)
            return name, None, False
        src_hash = _file_sha256(src_path)
        record = previous.get(name)
        cached_path = prev_dir / name
        if (
            use_cache
            and isinstance(record, list)
            and len(record) == 2
            and record[0] == src_hash
            and cached_path.is_file()
            and _file_sha256(cached_path) == record[1]
        ):
            link_or_copy(cached_path, dst_path)
            return name, [src_hash, record[1]], False
        _normalize_file(src_path, dst_path)
        return name, [src_hash, _file_sha256(dst_path)], True

    if len(sources) < 16:
        results = [_process(p) for p in sources]
    else:
        with ThreadPoolExecutor(workers) as pool:
            results = list(pool.map(_process, sources))

    entries = {name: rec for name, rec, _ in results if rec is not None}
    rebuilt = sum(1 for _, _, need in results if need)
    reused = sum(1 for _, rec, need in results if rec is not None and not need)
    print(f'留白归一化{label} {rebuilt} 枚，复用 {reused} 枚', flush=True)
    return out_dir, {'version': NORM_VERSION, 'entries': entries}
