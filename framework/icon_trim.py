"""Single-source icon margin trimmer & uniform canvas normalizer (280 px inside 288 px).

Used both by the standalone release/upload prep tool (`tools/trim_icons.py` / `./tusi trim`)
and by community submission ingestion (`framework/community.py`).
"""
from __future__ import annotations

from concurrent.futures import ProcessPoolExecutor
import hashlib
import json
import os
from pathlib import Path
import shutil
import tempfile

from PIL import Image

CANVAS_SIZE = 288
TARGET_CONTENT_PX = 280
ALPHA_CUTOFF = 12
MIN_REAL_SIDE = 16
IDEMPOTENT_TOLERANCE_PX = 2
SUPPORTED_SUFFIXES = frozenset({'.png', '.webp'})
DYNAMIC_VIVO_CAL_NAMES = ('calendar_bg_vivo.png', 'calendar_bg_vivo_dark.png')


def _sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def _md5_bytes(data: bytes) -> str:
    return hashlib.md5(data).hexdigest()


def _atomic_write_bytes(path: Path, data: bytes):
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=path.parent, prefix='.' + path.name + '.', delete=False) as tf:
        tmp = Path(tf.name)
        tf.write(data)
    tmp.replace(path)


def _zero_transparent_rgb(rgba: Image.Image) -> Image.Image:
    raw = bytearray(rgba.tobytes())
    for i in range(0, len(raw), 4):
        if raw[i + 3] == 0:
            raw[i] = 0
            raw[i + 1] = 0
            raw[i + 2] = 0
    return Image.frombytes('RGBA', rgba.size, bytes(raw))


def trim_rgba(
    im: Image.Image,
    *,
    canvas_size: int = CANVAS_SIZE,
    target_content: int = TARGET_CONTENT_PX,
    alpha_cutoff: int = ALPHA_CUTOFF,
    force: bool = False,
) -> tuple[Image.Image, bool]:
    """Trim transparent margins and uniformly fit content to `target_content` centered in `canvas_size`.

    Smaller crops (< canvas_size) are scaled up directly so all icons share uniform visual size.
    Returns `(image, changed)`.
    """
    rgba = im.convert('RGBA')
    alpha = rgba.getchannel('A').point(lambda v: 0 if v <= alpha_cutoff else v)
    bbox = alpha.getbbox()
    if not bbox:
        return rgba, False
    x0, y0, x1, y1 = bbox
    bw, bh = x1 - x0, y1 - y0
    longest = max(bw, bh)
    if longest < MIN_REAL_SIDE:
        return rgba, False

    if (
        not force
        and rgba.size == (canvas_size, canvas_size)
        and abs(longest - target_content) <= IDEMPOTENT_TOLERANCE_PX
        and abs(x0 - (canvas_size - x1)) <= IDEMPOTENT_TOLERANCE_PX
        and abs(y0 - (canvas_size - y1)) <= IDEMPOTENT_TOLERANCE_PX
    ):
        return rgba, False

    rgba.putalpha(alpha)
    cropped = rgba.crop(bbox)
    scale = target_content / longest
    nw = max(1, min(canvas_size, int(round(bw * scale))))
    nh = max(1, min(canvas_size, int(round(bh * scale))))
    resized = cropped if (nw == bw and nh == bh) else cropped.resize((nw, nh), Image.Resampling.LANCZOS)
    canvas = Image.new('RGBA', (canvas_size, canvas_size), (0, 0, 0, 0))
    canvas.alpha_composite(resized, ((canvas_size - nw) // 2, (canvas_size - nh) // 2))
    canvas = _zero_transparent_rgb(canvas)
    return canvas, True


def _save_image_bytes(im: Image.Image, suffix: str) -> bytes:
    import io
    buf = io.BytesIO()
    if suffix.lower() == '.webp':
        im.save(buf, format='WEBP', quality=92, method=6)
    else:
        im.save(buf, format='PNG', compress_level=6)
    return buf.getvalue()


def trim_file(
    path: Path,
    *,
    canvas_size: int = CANVAS_SIZE,
    target_content: int = TARGET_CONTENT_PX,
    alpha_cutoff: int = ALPHA_CUTOFF,
    dry_run: bool = False,
    force: bool = False,
) -> tuple[bool, str]:
    """Trim a single PNG/WebP file atomically. Returns `(changed, new_sha256)`."""
    path = Path(path)
    orig_bytes = path.read_bytes()
    with Image.open(path) as im:
        if getattr(im, 'is_animated', False):
            return False, _sha256_bytes(orig_bytes)
        out, changed = trim_rgba(
            im,
            canvas_size=canvas_size,
            target_content=target_content,
            alpha_cutoff=alpha_cutoff,
            force=force,
        )
    if not changed:
        return False, _sha256_bytes(orig_bytes)
    new_bytes = _save_image_bytes(out, path.suffix)
    if not dry_run:
        _atomic_write_bytes(path, new_bytes)
    return True, _sha256_bytes(new_bytes)


def _trim_worker(task):
    path_str, canvas_size, target_content, alpha_cutoff, dry_run, force = task
    path = Path(path_str)
    changed, sha = trim_file(
        path,
        canvas_size=canvas_size,
        target_content=target_content,
        alpha_cutoff=alpha_cutoff,
        dry_run=dry_run,
        force=force,
    )
    return path_str, changed, sha


def _run_tasks(paths, *, canvas_size, target_content, alpha_cutoff, dry_run, force, workers=None):
    paths = [Path(p) for p in paths]
    if not paths:
        return []
    tasks = [(str(p), canvas_size, target_content, alpha_cutoff, dry_run, force) for p in paths]
    max_w = max(1, workers or min(os.cpu_count() or 4, 12))
    if len(tasks) < 32 or max_w == 1:
        return [_trim_worker(t) for t in tasks]
    with ProcessPoolExecutor(max_workers=max_w) as pool:
        return list(pool.map(_trim_worker, tasks, chunksize=max(8, len(tasks) // (max_w * 4))))


def trim_directory(
    directory: Path,
    *,
    recursive: bool = False,
    canvas_size: int = CANVAS_SIZE,
    target_content: int = TARGET_CONTENT_PX,
    alpha_cutoff: int = ALPHA_CUTOFF,
    dry_run: bool = False,
    force: bool = False,
    workers: int | None = None,
) -> dict:
    """Batch-trim PNG/WebP icons inside an arbitrary local directory."""
    directory = Path(directory)
    if not directory.is_dir():
        raise ValueError(f'目录不存在：{directory}')
    it = directory.rglob('*') if recursive else directory.iterdir()
    files = sorted(
        p for p in it
        if p.is_file() and not p.is_symlink() and p.suffix.lower() in SUPPORTED_SUFFIXES
    )
    results = _run_tasks(
        files,
        canvas_size=canvas_size,
        target_content=target_content,
        alpha_cutoff=alpha_cutoff,
        dry_run=dry_run,
        force=force,
        workers=workers,
    )
    changed = sum(1 for _, did, _ in results if did)
    return {
        'directory': str(directory),
        'total': len(results),
        'changed': changed,
        'skipped': len(results) - changed,
        'dry_run': dry_run,
    }


def _update_sources_tsv(sources_path: Path, changed_hashes: dict[str, str], dry_run: bool) -> int:
    if not sources_path.is_file() or not changed_hashes:
        return 0
    lines = sources_path.read_text(encoding='utf-8').splitlines()
    out_lines = []
    updated = 0
    for line in lines:
        if not line.strip() or line.lstrip().startswith('#'):
            out_lines.append(line)
            continue
        cols = line.split('\t')
        if len(cols) == 8 and cols[0] in changed_hashes:
            if cols[7] != changed_hashes[cols[0]]:
                cols[7] = changed_hashes[cols[0]]
                updated += 1
            out_lines.append('\t'.join(cols))
        else:
            out_lines.append(line)
    if updated and not dry_run:
        _atomic_write_bytes(sources_path, ('\n'.join(out_lines) + '\n').encode('utf-8'))
    return updated


def _trim_custom_originals(pack_root: Path, *, canvas_size, target_content, alpha_cutoff, dry_run, force, workers) -> int:
    table = pack_root / 'design/originals.tsv'
    sm_dir = pack_root / 'assets/smartisan'
    if not table.is_file() or not sm_dir.is_dir():
        return 0
    lines = table.read_text(encoding='utf-8').splitlines()
    if not any(ln.strip() and not ln.lstrip().startswith('#') for ln in lines):
        return 0
    pngs = sorted(p for p in sm_dir.glob('*.png') if p.is_file() and not p.is_symlink())
    if not pngs:
        return 0

    def _process_orig(p: Path):
        orig_bytes = p.read_bytes()
        with Image.open(p) as im:
            out, changed = trim_rgba(
                im,
                canvas_size=canvas_size,
                target_content=target_content,
                alpha_cutoff=alpha_cutoff,
                force=force,
            )
        if not changed:
            return p.stem, p.stem, _sha256_bytes(orig_bytes), False
        new_bytes = _save_image_bytes(out, '.png')
        new_ref = 's_' + _md5_bytes(new_bytes)
        new_sha = _sha256_bytes(new_bytes)
        if not dry_run:
            target_path = sm_dir / f'{new_ref}.png'
            _atomic_write_bytes(target_path, new_bytes)
            if target_path != p:
                p.unlink(missing_ok=True)
        return p.stem, new_ref, new_sha, True

    renames = {}
    updated_count = 0
    for old_ref, new_ref, new_sha, changed in [_process_orig(p) for p in pngs]:
        if changed:
            renames[old_ref] = (new_ref, new_sha)
            updated_count += 1

    if renames:
        out_lines = []
        for line in lines:
            if not line.strip() or line.lstrip().startswith('#'):
                out_lines.append(line)
                continue
            cols = line.split('\t')
            if len(cols) == 7 and cols[1].strip() in renames:
                new_ref, new_sha = renames[cols[1].strip()]
                cols[1] = new_ref
                cols[6] = new_sha
                out_lines.append('\t'.join(cols))
            else:
                out_lines.append(line)
        if not dry_run:
            _atomic_write_bytes(table, ('\n'.join(out_lines) + '\n').encode('utf-8'))
    return updated_count


def _sync_studio_records(style: str, drawable_dir: Path, changed_ids: set[str], *, studio_root: Path | None, dry_run: bool) -> int:
    if not changed_ids:
        return 0
    sroot = Path(studio_root) if studio_root else (Path(__file__).resolve().parents[2] / 'tusi-icons-studio/studio')
    sp = sroot / 'packs' / style
    approved_path = sp / 'approved.tsv'
    if not approved_path.is_file():
        return 0
    approved = {}
    for line in approved_path.read_text(encoding='utf-8').splitlines():
        if not line.strip():
            continue
        cols = line.split('\t')
        if len(cols) >= 2:
            approved[cols[0]] = cols[1]

    by_prov = {}
    synced = 0
    for ident in sorted(changed_ids):
        rel = approved.get(ident)
        if not rel:
            continue
        src_png = drawable_dir / f'{ident}.png'
        dst_png = sp / rel
        if not src_png.is_file() or not dst_png.parent.is_dir():
            continue
        if not dry_run:
            shutil.copyfile(src_png, dst_png)
        new_sha = _sha256_bytes(src_png.read_bytes())
        prov_path = dst_png.parent / 'provenance.json'
        if prov_path.is_file():
            by_prov.setdefault(prov_path, {})[rel] = new_sha
        synced += 1

    if not dry_run:
        for prov_path, rel_to_sha in by_prov.items():
            records = json.loads(prov_path.read_text(encoding='utf-8'))
            dirty = False
            for rec in records:
                rel = rec.get('image')
                if rel in rel_to_sha and rec.get('sha256') != rel_to_sha[rel]:
                    rec['sha256'] = rel_to_sha[rel]
                    rec['canvas'] = f'{CANVAS_SIZE}px; {TARGET_CONTENT_PX}px target maximum side; alpha noise cutoff {ALPHA_CUTOFF}'
                    dirty = True
            if dirty:
                _atomic_write_bytes(
                    prov_path,
                    (json.dumps(records, ensure_ascii=False, indent=2) + '\n').encode('utf-8'),
                )
    return synced


def trim_pack(
    pack_root: Path,
    *,
    sync_studio: bool = True,
    studio_root: Path | None = None,
    canvas_size: int = CANVAS_SIZE,
    target_content: int = TARGET_CONTENT_PX,
    alpha_cutoff: int = ALPHA_CUTOFF,
    dry_run: bool = False,
    force: bool = False,
    workers: int | None = None,
) -> dict:
    """Trim margins across a product worktree and synchronize launcher, sources, originals, and studio records."""
    pack_root = Path(pack_root).resolve()
    from product import Product
    product = Product(pack_root)
    style = product.style

    drawable_dir = pack_root / 'res/drawable-nodpi'
    series_dir = pack_root / 'assets/series'
    dyn_dir = pack_root / 'assets/dynamic'

    drawables = sorted(p for p in drawable_dir.glob('*.png') if p.is_file() and not p.is_symlink()) if drawable_dir.is_dir() else []
    series = sorted(p for p in series_dir.glob('*.png') if p.is_file() and not p.is_symlink()) if series_dir.is_dir() else []
    dyn_targets = [dyn_dir / name for name in DYNAMIC_VIVO_CAL_NAMES if (dyn_dir / name).is_file() and not (dyn_dir / name).is_symlink()]

    # Only trim drawables, series, and vivo dynamic calendar backgrounds; never touch clock hands or relative overlays.
    all_targets = [*drawables, *series, *dyn_targets]
    results = _run_tasks(
        all_targets,
        canvas_size=canvas_size,
        target_content=target_content,
        alpha_cutoff=alpha_cutoff,
        dry_run=dry_run,
        force=force,
        workers=workers,
    )

    changed_drawable_hashes = {}
    drawable_changed = 0
    series_changed = 0
    dyn_changed = 0
    drawable_set = {str(p) for p in drawables}
    series_set = {str(p) for p in series}

    for path_str, did, sha in results:
        if not did:
            continue
        if path_str in drawable_set:
            drawable_changed += 1
            changed_drawable_hashes[Path(path_str).stem] = sha
        elif path_str in series_set:
            series_changed += 1
        else:
            dyn_changed += 1

    launcher = pack_root / 'res/mipmap-xxhdpi/ic_launcher.png'
    toast_self = drawable_dir / 'toast_self.png'
    launcher_synced = False
    if toast_self.is_file() and 'toast_self' in changed_drawable_hashes:
        if not dry_run:
            _atomic_write_bytes(launcher, toast_self.read_bytes())
        launcher_synced = True
    elif not toast_self.is_file() and launcher.is_file():
        did, _ = trim_file(
            launcher,
            canvas_size=canvas_size,
            target_content=target_content,
            alpha_cutoff=alpha_cutoff,
            dry_run=dry_run,
            force=force,
        )
        launcher_synced = did

    orig_changed = _trim_custom_originals(
        pack_root,
        canvas_size=canvas_size,
        target_content=target_content,
        alpha_cutoff=alpha_cutoff,
        dry_run=dry_run,
        force=force,
        workers=workers,
    )

    sources_path = pack_root / 'design' / ('sources.tsv' if style == 'toast' else f'{style}-sources.tsv')
    sources_updated = 0
    if style != 'toast':
        sources_updated = _update_sources_tsv(sources_path, changed_drawable_hashes, dry_run=dry_run)

    studio_synced = 0
    if sync_studio and changed_drawable_hashes:
        studio_synced = _sync_studio_records(
            style,
            drawable_dir,
            set(changed_drawable_hashes),
            studio_root=studio_root,
            dry_run=dry_run,
        )

    return {
        'style': style,
        'drawables_total': len(drawables),
        'drawables_changed': drawable_changed,
        'series_total': len(series),
        'series_changed': series_changed,
        'dynamic_changed': dyn_changed,
        'originals_changed': orig_changed,
        'launcher_synced': launcher_synced,
        'sources_updated': sources_updated,
        'studio_synced': studio_synced,
        'dry_run': dry_run,
    }
