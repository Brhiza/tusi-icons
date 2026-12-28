"""Community icon submission inspection, approval, index rebuilding, and site export."""
from datetime import datetime, timezone
import hashlib
import io
import json
from pathlib import Path
import re
import shutil
from zipfile import ZipFile

from PIL import Image

SCHEMA_VERSION = 1
AUTHORS_FILE = 'authors.tsv'
SUBMISSIONS_FILE = 'submissions.tsv'
INDEX_FILE = 'index.json'
AUTHOR_ID_RE = re.compile(r'^[a-z0-9][a-z0-9_-]{1,31}$')
STYLE_KEY_RE = re.compile(r'^[a-z][a-z0-9_]*$')
PKG_RE = re.compile(r'^[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+$')
MAX_ZIP_ENTRIES = 100
MAX_ICON_BYTES = 5 * 1024 * 1024
MAX_TOTAL_BYTES = 40 * 1024 * 1024

DEFAULT_STYLES = {
    'toast': '吐司拟物',
    'sugar': '吐司方糖',
    'voxel': '吐司像素',
    'light': '吐司轻拟物',
    'glass': '吐司玻璃',
    'fangwu': '吐司方物',
    'liuli': '吐司琉璃',
    'ios6': '吐司水晶',
}


def _now_iso() -> str:
    return datetime.now(timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ')


def _clean(value: str, limit: int = 80) -> str:
    text = re.sub(r'[\x00-\x1f\x7f]+', ' ', str(value or '')).strip()
    text = re.sub(r'\s{2,}', ' ', text)
    return text[:limit].strip()


def _safe_zip_name(name: str) -> bool:
    if not name or name.startswith('/') or name.startswith('\\') or '\\' in name:
        return False
    if any(ord(ch) < 0x20 or ord(ch) == 0x7F for ch in name):
        return False
    return '..' not in name.split('/')


def _load_style_labels(root: Path) -> dict:
    labels = dict(DEFAULT_STYLES)
    studio_styles = root.parent / 'tusi-studio/studio/styles.json'
    if studio_styles.is_file():
        try:
            raw = json.loads(studio_styles.read_text(encoding='utf-8'))
            styles_map = raw.get('styles', raw) if isinstance(raw, dict) else {}
            if isinstance(styles_map, dict):
                for k, v in styles_map.items():
                    if isinstance(v, dict) and v.get('name'):
                        labels[k] = str(v['name'])
        except (OSError, ValueError, TypeError):
            pass
    return labels


def _community_dir(root: Path) -> Path:
    return Path(root) / 'assets/community'


def _read_tsv_rows(path: Path, expected_cols: int) -> list:
    if not path.is_file():
        return []
    rows = []
    for line in path.read_text(encoding='utf-8').splitlines():
        if not line.strip() or line.lstrip().startswith('#'):
            continue
        cols = line.split('\t')
        if len(cols) < expected_cols:
            cols.extend([''] * (expected_cols - len(cols)))
        rows.append(cols[:expected_cols])
    return rows


def _write_tsv_rows(path: Path, rows: list):
    path.parent.mkdir(parents=True, exist_ok=True)
    text = '\n'.join('\t'.join(_clean(c, 200) for c in r) for r in rows) + ('\n' if rows else '')
    tmp = path.with_suffix(path.suffix + '.tmp')
    tmp.write_text(text, encoding='utf-8')
    tmp.replace(path)


def _read_submission_zip(zip_path: Path):
    zip_path = Path(zip_path)
    if not zip_path.is_file():
        raise ValueError(f'未找到压缩包：{zip_path}')
    files = {}
    total = 0
    with ZipFile(zip_path, 'r') as zf:
        infos = zf.infolist()
        if len(infos) > MAX_ZIP_ENTRIES:
            raise ValueError(f'压缩包文件数超出上限 {MAX_ZIP_ENTRIES}')
        for info in infos:
            if not _safe_zip_name(info.filename):
                raise ValueError(f'检测到非法压缩包路径：{info.filename}')
            if info.is_dir():
                continue
            if info.file_size > MAX_ICON_BYTES:
                raise ValueError(f'单个文件超出 5 MB 上限：{info.filename}')
            total += info.file_size
            if total > MAX_TOTAL_BYTES:
                raise ValueError('压缩包解压总量超出 40 MB 上限')
            data = zf.read(info)
            if len(data) > MAX_ICON_BYTES:
                raise ValueError(f'单个文件超出 5 MB 上限：{info.filename}')
            files[info.filename] = data
    raw_manifest = files.get('community-submission.json')
    if raw_manifest is None:
        raise ValueError('压缩包缺少 community-submission.json')
    manifest = json.loads(raw_manifest.decode('utf-8'))
    if manifest.get('schemaVersion') != SCHEMA_VERSION:
        raise ValueError('不支持的投稿 manifest 版本')
    return manifest, files


def _alpha_transparent_ratio(img: Image.Image) -> float:
    rgba = img.convert('RGBA')
    alpha = rgba.getchannel('A')
    hist = alpha.histogram()
    total = sum(hist) or 1
    return sum(hist[:16]) / total


def inspect_zip(zip_path: Path, root: Path = None) -> dict:
    """Inspect a user submission ZIP without mutating repository files."""
    manifest, files = _read_submission_zip(zip_path)
    existing_keys = set()
    if root is not None:
        for row in _read_tsv_rows(_community_dir(root) / SUBMISSIONS_FILE, 10):
            existing_keys.add((row[1], row[2], row[4]))
    author = manifest.get('author') or {}
    style = _clean(manifest.get('style', ''), 32)
    author_id = _clean(author.get('id', ''), 32)
    items_report = []
    for item in manifest.get('items') or []:
        idx = int(item.get('index', len(items_report) + 1))
        icon_key = str(item.get('icon', ''))
        pkg = _clean(item.get('packageName', ''), 128)
        raw = files.get(icon_key)
        entry = {
            'index': idx,
            'appName': _clean(item.get('appName', ''), 40),
            'packageName': pkg,
            'component': _clean(item.get('component', ''), 200),
            'packageValid': bool(PKG_RE.fullmatch(pkg)) if pkg else False,
            'duplicate': (style, author_id, pkg) in existing_keys if pkg else False,
            'width': 0,
            'height': 0,
            'transparentRatio': 0.0,
            'ok': False,
        }
        if raw:
            try:
                with Image.open(io.BytesIO(raw)) as im:
                    entry['width'], entry['height'] = im.size
                    entry['transparentRatio'] = round(_alpha_transparent_ratio(im), 3)
                    entry['ok'] = im.width >= 96 and im.height >= 96
            except Exception as exc:
                entry['error'] = str(exc)
        else:
            entry['error'] = f'缺少图片 {icon_key}'
        items_report.append(entry)
    consent_raw = manifest.get('licenseConsent') if isinstance(manifest.get('licenseConsent'), dict) else {}
    return {
        'style': style,
        'styleName': _clean(manifest.get('styleName', style), 32),
        'submittedAt': _clean(manifest.get('submittedAt', ''), 40),
        'author': {
            'id': author_id,
            'name': _clean(author.get('name', ''), 24),
            'bio': _clean(author.get('bio', ''), 60),
            'hasAvatar': bool(author.get('avatar') and author.get('avatar') in files),
        },
        'licenseConsent': {
            'agreed': consent_raw.get('agreed') is True,
            'license': _clean(consent_raw.get('license', ''), 64),
        },
        'items': items_report,
    }


def _save_webp(img: Image.Image, target: Path, edge: int, crop_square: bool = False):
    rgba = img.convert('RGBA')
    if crop_square:
        side = min(rgba.width, rgba.height)
        left = (rgba.width - side) // 2
        top = (rgba.height - side) // 2
        rgba = rgba.crop((left, top, left + side, top + side))
        rgba = rgba.resize((edge, edge), Image.Resampling.LANCZOS)
    else:
        longest = max(rgba.width, rgba.height)
        if longest > edge:
            scale = edge / longest
            rgba = rgba.resize(
                (max(1, round(rgba.width * scale)), max(1, round(rgba.height * scale))),
                Image.Resampling.LANCZOS,
            )
    target.parent.mkdir(parents=True, exist_ok=True)
    tmp = target.with_suffix(target.suffix + '.tmp')
    rgba.save(tmp, format='WEBP', quality=92, method=6)
    tmp.replace(target)


def rebuild_index(root: Path) -> dict:
    """Deterministically rebuild assets/community/index.json from TSV ledgers."""
    cdir = _community_dir(root)
    style_labels = _load_style_labels(Path(root))
    author_rows = _read_tsv_rows(cdir / AUTHORS_FILE, 6)
    sub_rows = _read_tsv_rows(cdir / SUBMISSIONS_FILE, 10)

    authors_map = {}
    for row in author_rows:
        aid, name, avatar, bio, joined_at, bonus_raw = row
        if not AUTHOR_ID_RE.fullmatch(aid):
            continue
        bonus = int(bonus_raw) if bonus_raw.isdigit() else 0
        authors_map[aid] = {
            'id': aid,
            'name': _clean(name, 24) or aid,
            'avatar': avatar,
            'bio': _clean(bio, 60),
            'joinedAt': joined_at,
            'iconCount': 0,
            'styleCount': 0,
            'featuredCount': 0,
            'popularityScore': bonus,
            '_styles': set(),
        }

    icons = []
    latest_ts = ''
    for row in sub_rows:
        entry_id, style, aid, app_name, pkg, comp, icon_path, approved_at, pop_raw, feat_raw = row
        if not entry_id or not style or not icon_path:
            continue
        pop = int(pop_raw) if pop_raw.isdigit() else 0
        featured = feat_raw in ('1', 'true', 'True')
        author_obj = authors_map.get(aid)
        if author_obj is not None:
            author_obj['iconCount'] += 1
            author_obj['_styles'].add(style)
            author_obj['popularityScore'] += pop
            if featured:
                author_obj['featuredCount'] += 1
        if approved_at > latest_ts:
            latest_ts = approved_at
        icons.append({
            'id': entry_id,
            'style': style,
            'styleLabel': style_labels.get(style, style),
            'authorId': aid,
            'authorName': author_obj['name'] if author_obj else aid,
            'appName': _clean(app_name, 40) or pkg,
            'packageName': pkg,
            'component': comp,
            'iconPath': icon_path,
            'approvedAt': approved_at,
            'popularity': pop,
            'featured': featured,
        })

    authors_out = []
    for aid in sorted(authors_map):
        item = authors_map[aid]
        styles_set = item.pop('_styles')
        item['styleCount'] = len(styles_set)
        authors_out.append(item)

    icons.sort(key=lambda x: (x['approvedAt'], x['id']), reverse=True)
    index_doc = {
        'schemaVersion': SCHEMA_VERSION,
        'updatedAt': latest_ts or _now_iso(),
        'styles': style_labels,
        'authors': authors_out,
        'icons': icons,
    }
    cdir.mkdir(parents=True, exist_ok=True)
    idx_path = cdir / INDEX_FILE
    tmp = idx_path.with_suffix('.json.tmp')
    tmp.write_text(json.dumps(index_doc, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    tmp.replace(idx_path)
    return index_doc


def approve_zip(
    root: Path,
    zip_path: Path,
    only_indices=None,
    style_override: str = None,
    featured: bool = False,
    popularity: int = 1,
    require_consent: bool = True,
) -> dict:
    """Approve all or selected icons from a submission ZIP into assets/community/."""
    root = Path(root)
    cdir = _community_dir(root)
    manifest, files = _read_submission_zip(zip_path)
    consent = manifest.get('licenseConsent')
    if require_consent and not (isinstance(consent, dict) and consent.get('agreed') is True):
        raise ValueError('投稿压缩包缺少已确认的开源授权声明（licenseConsent.agreed=true）；若已人工邮件确认授权，请加 --skip-consent-check')
    style = _clean(style_override or manifest.get('style', ''), 32)
    if not STYLE_KEY_RE.fullmatch(style):
        raise ValueError(f'风格键无效：{style}')

    author = manifest.get('author') or {}
    author_id = _clean(author.get('id', ''), 32).lower()
    if not AUTHOR_ID_RE.fullmatch(author_id):
        seed = _clean(author.get('name', 'creator'), 24).encode('utf-8')
        author_id = hashlib.sha256(seed).hexdigest()[:12]
    author_name = _clean(author.get('name', ''), 24) or author_id
    author_bio = _clean(author.get('bio', ''), 60)

    avatar_rel = ''
    avatar_key = author.get('avatar')
    if avatar_key and avatar_key in files:
        avatar_rel = f'avatars/{author_id}.webp'
        with Image.open(io.BytesIO(files[avatar_key])) as av_img:
            _save_webp(av_img, cdir / avatar_rel, 128, crop_square=True)

    author_rows = _read_tsv_rows(cdir / AUTHORS_FILE, 6)
    now = _now_iso()
    updated_author = False
    for row in author_rows:
        if row[0] == author_id:
            row[1] = author_name
            if avatar_rel:
                row[2] = avatar_rel
            if author_bio:
                row[3] = author_bio
            updated_author = True
            break
    if not updated_author:
        author_rows.append([author_id, author_name, avatar_rel, author_bio, now, '0'])
    _write_tsv_rows(cdir / AUTHORS_FILE, author_rows)

    sub_rows = _read_tsv_rows(cdir / SUBMISSIONS_FILE, 10)
    by_dedupe = {(r[1], r[2], r[4]): idx for idx, r in enumerate(sub_rows)}
    selected = set(only_indices) if only_indices else None
    approved = []
    for item in manifest.get('items') or []:
        idx = int(item.get('index', 0))
        if selected is not None and idx not in selected:
            continue
        icon_key = str(item.get('icon', ''))
        raw = files.get(icon_key)
        if not raw:
            continue
        pkg = _clean(item.get('packageName', ''), 128)
        comp = _clean(item.get('component', ''), 200)
        app_name = _clean(item.get('appName', ''), 40) or pkg
        dedupe_key = (style, author_id, pkg or app_name)
        entry_id = hashlib.sha1(f'{style}:{author_id}:{pkg or app_name}'.encode('utf-8')).hexdigest()[:12]
        icon_rel = f'icons/{style}/{entry_id}.webp'
        with Image.open(io.BytesIO(raw)) as icon_img:
            _save_webp(icon_img, cdir / icon_rel, 288, crop_square=False)
        new_row = [
            entry_id, style, author_id, app_name, pkg, comp, icon_rel,
            now, str(max(0, int(popularity))), '1' if featured else '0',
        ]
        if dedupe_key in by_dedupe:
            sub_rows[by_dedupe[dedupe_key]] = new_row
        else:
            by_dedupe[dedupe_key] = len(sub_rows)
            sub_rows.append(new_row)
        approved.append(entry_id)

    _write_tsv_rows(cdir / SUBMISSIONS_FILE, sub_rows)
    index_doc = rebuild_index(root)
    return {'approved': approved, 'authorId': author_id, 'totalIcons': len(index_doc['icons'])}


def export_site(root: Path, site_dir: Path) -> Path:
    """Copy static community index, avatars, and icons to <site_dir>/public/community/."""
    cdir = _community_dir(root)
    idx_file = cdir / INDEX_FILE
    if not idx_file.is_file():
        rebuild_index(root)
    out = Path(site_dir) / 'public/community'
    out.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(idx_file, out / INDEX_FILE)
    for sub in ('avatars', 'icons'):
        src_sub = cdir / sub
        dst_sub = out / sub
        if src_sub.is_dir():
            if dst_sub.exists():
                shutil.rmtree(dst_sub)
            shutil.copytree(src_sub, dst_sub)
    return out
