"""Community icon submission review, approval, revocation, publishing, and site export."""
from datetime import datetime, timezone
import hashlib
import io
import json
from pathlib import Path
import re
import shutil
import stat
import subprocess
import zlib
from zipfile import BadZipFile, ZipFile

from PIL import Image, ImageDraw, ImageFont

SCHEMA_VERSION = 1
AUTHORS_FILE = 'authors.tsv'
SUBMISSIONS_FILE = 'submissions.tsv'
INDEX_FILE = 'index.json'
AUTHORS_COLS = 7
SUBMISSION_COLS = 11
RAW_BASE_URL = 'https://raw.githubusercontent.com/Brhiza/tusi-community/main/'
ASSET_BASE_URL = 'https://tusi.cc/community/'
AUTHOR_ID_RE = re.compile(r'^[a-z0-9][a-z0-9_-]{1,31}$')
STYLE_KEY_RE = re.compile(r'^[a-z][a-z0-9_]*$')
PKG_RE = re.compile(r'^[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+$')
MAX_ZIP_ENTRIES = 500
MAX_ICON_BYTES = 5 * 1024 * 1024
MAX_TOTAL_BYTES = 40 * 1024 * 1024
MAX_COMPRESSION_RATIO = 100
RATIO_CHECK_MIN_BYTES = 64 * 1024
READ_CHUNK_BYTES = 65536
MAX_JSON_DEPTH = 16
MAX_IMAGE_DIM = 4096
MAX_IMAGE_PIXELS = MAX_IMAGE_DIM * MAX_IMAGE_DIM
Image.MAX_IMAGE_PIXELS = min(Image.MAX_IMAGE_PIXELS, MAX_IMAGE_PIXELS) if Image.MAX_IMAGE_PIXELS else MAX_IMAGE_PIXELS
_IMAGE_ERRORS = (OSError, ValueError, SyntaxError, Image.DecompressionBombError)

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

_FONT_CANDIDATES = (
    '/System/Library/Fonts/PingFang.ttc',
    '/System/Library/Fonts/STHeiti Light.ttc',
    '/System/Library/Fonts/Hiragino Sans GB.ttc',
    '/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc',
    '/usr/share/fonts/truetype/noto/NotoSansCJK-Regular.ttc',
)


def _now_iso() -> str:
    return datetime.now(timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ')


def _clean(value: str, limit: int = 80) -> str:
    text = re.sub(r'[\x00-\x1f\x7f]+', ' ', str(value or '')).strip()
    text = re.sub(r'\s{2,}', ' ', text)
    return text[:limit].strip()


def _safe_zip_name(name: str) -> bool:
    if not name or name.startswith('/') or name.startswith('\\') or '\\' in name or ':' in name or '//' in name:
        return False
    if any(ord(ch) < 0x20 or ord(ch) == 0x7F for ch in name):
        return False
    trimmed = name[:-1] if name.endswith('/') else name
    if not trimmed:
        return False
    return all(seg not in ('', '.', '..') for seg in trimmed.split('/'))


def _is_special_zip_entry(info) -> bool:
    mode = info.external_attr >> 16
    ftype = stat.S_IFMT(mode)
    if stat.S_ISLNK(mode):
        return True
    return ftype != 0 and ftype not in (stat.S_IFREG, stat.S_IFDIR)


def _check_json_depth(value, max_depth: int = MAX_JSON_DEPTH):
    stack = [(value, 0)]
    while stack:
        node, depth = stack.pop()
        if depth > max_depth:
            raise ValueError(f'投稿 manifest JSON 嵌套深度超出上限 {max_depth}')
        if isinstance(node, dict):
            for child in node.values():
                if isinstance(child, (dict, list)):
                    stack.append((child, depth + 1))
        elif isinstance(node, list):
            for child in node:
                if isinstance(child, (dict, list)):
                    stack.append((child, depth + 1))


def _parse_item_index(value, default: int = None) -> int:
    if value is None:
        if default is None:
            raise ValueError('投稿条目缺少整数 index')
        return default
    if isinstance(value, bool) or not isinstance(value, int) or value < 0:
        raise ValueError(f'投稿条目 index 必须为非负整数：{value!r}')
    return value


def _open_checked_image(raw: bytes) -> Image.Image:
    im = Image.open(io.BytesIO(raw))
    try:
        w, h = im.size
        if w <= 0 or h <= 0 or w > MAX_IMAGE_DIM or h > MAX_IMAGE_DIM or w * h > MAX_IMAGE_PIXELS:
            raise ValueError(f'图片尺寸超出上限（{MAX_IMAGE_DIM}x{MAX_IMAGE_DIM}）：{w}x{h}')
        im.load()
        return im
    except Exception:
        im.close()
        raise


def _read_zip_member_limited(zf: ZipFile, info, max_bytes: int, remaining_total: int) -> bytes:
    chunks = []
    size = 0
    with zf.open(info, 'r') as fp:
        while True:
            chunk = fp.read(READ_CHUNK_BYTES)
            if not chunk:
                break
            size += len(chunk)
            if size > max_bytes:
                raise ValueError(f'单个文件超出 5 MB 上限：{info.filename}')
            if size > remaining_total:
                raise ValueError('压缩包解压总量超出 40 MB 上限')
            if size >= RATIO_CHECK_MIN_BYTES and (
                info.compress_size <= 0 or size > info.compress_size * MAX_COMPRESSION_RATIO
            ):
                raise ValueError(f'压缩包条目压缩比异常：{info.filename}')
            chunks.append(chunk)
    return b''.join(chunks)


def _load_style_labels(root: Path) -> dict:
    labels = dict(DEFAULT_STYLES)
    studio_styles = Path(root).parent / 'tusi-icons-studio/studio/styles.json'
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
    return Path(root)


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


def _remove_rel_file(cdir: Path, rel_path: str) -> bool:
    if not rel_path:
        return False
    base = cdir.resolve()
    target = (base / rel_path).resolve()
    try:
        target.relative_to(base)
    except ValueError:
        return False
    if target.is_file():
        target.unlink()
        return True
    return False


def _read_submission_zip(zip_path: Path):
    zip_path = Path(zip_path)
    if not zip_path.is_file():
        raise ValueError(f'未找到压缩包：{zip_path}')
    files = {}
    seen_names = set()
    seen_lower = set()
    total = 0
    with ZipFile(zip_path, 'r') as zf:
        infos = zf.infolist()
        if len(infos) > MAX_ZIP_ENTRIES:
            raise ValueError(f'压缩包文件数超出上限 {MAX_ZIP_ENTRIES}')
        for info in infos:
            if not _safe_zip_name(info.filename):
                raise ValueError(f'检测到非法压缩包路径：{info.filename}')
            if _is_special_zip_entry(info):
                raise ValueError(f'压缩包禁止包含软链或特殊文件：{info.filename}')
            norm_key = info.filename.rstrip('/').lower()
            if info.filename in seen_names or norm_key in seen_lower:
                raise ValueError(f'压缩包存在重复或大小写碰撞条目：{info.filename}')
            seen_names.add(info.filename)
            seen_lower.add(norm_key)
            if info.is_dir():
                continue
            if info.file_size > MAX_ICON_BYTES:
                raise ValueError(f'单个文件超出 5 MB 上限：{info.filename}')
            try:
                data = _read_zip_member_limited(zf, info, MAX_ICON_BYTES, MAX_TOTAL_BYTES - total)
            except (BadZipFile, RuntimeError, zlib.error, EOFError) as exc:
                raise ValueError(f'压缩包条目读取失败：{info.filename}（{exc}）') from exc
            total += len(data)
            if total > MAX_TOTAL_BYTES:
                raise ValueError('压缩包解压总量超出 40 MB 上限')
            files[info.filename] = data
    raw_manifest = files.get('community-submission.json')
    if raw_manifest is None:
        raise ValueError('压缩包缺少 community-submission.json')
    try:
        manifest_text = raw_manifest.decode('utf-8')
        manifest = json.loads(manifest_text)
    except (UnicodeDecodeError, json.JSONDecodeError, RecursionError) as exc:
        raise ValueError(f'投稿 manifest JSON 无效或嵌套过深：{exc}') from exc
    if not isinstance(manifest, dict):
        raise ValueError('投稿 manifest 必须为 JSON 对象')
    _check_json_depth(manifest, MAX_JSON_DEPTH)
    schema_ver = manifest.get('schemaVersion')
    if type(schema_ver) is not int or schema_ver != SCHEMA_VERSION:
        raise ValueError('不支持的投稿 manifest 版本')
    author = manifest.get('author')
    if author is not None and not isinstance(author, dict):
        raise ValueError('投稿 manifest author 字段必须为对象')
    items = manifest.get('items')
    if items is not None and not isinstance(items, list):
        raise ValueError('投稿 manifest items 字段必须为数组')
    for pos, item in enumerate(items or [], start=1):
        if not isinstance(item, dict):
            raise ValueError(f'投稿 manifest items[{pos - 1}] 必须为对象')
        if 'index' in item and item['index'] is not None:
            _parse_item_index(item['index'])
        icon_val = item.get('icon')
        if icon_val is not None and not isinstance(icon_val, str):
            raise ValueError(f'投稿 manifest items[{pos - 1}].icon 必须为字符串')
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
        for row in _read_tsv_rows(_community_dir(root) / SUBMISSIONS_FILE, SUBMISSION_COLS):
            existing_keys.add((row[1], row[2], row[4] or row[3]))
    author = manifest.get('author') or {}
    style = _clean(manifest.get('style', ''), 32)
    author_id = _clean(author.get('id', ''), 32).lower()
    avatar_key = author.get('avatar')
    items_report = []
    for item in manifest.get('items') or []:
        idx = _parse_item_index(item.get('index'), default=len(items_report) + 1)
        icon_key = str(item.get('icon') or '')
        pkg = _clean(item.get('packageName', ''), 128)
        app_name = _clean(item.get('appName', ''), 40)
        dedupe_val = pkg or app_name
        raw = files.get(icon_key)
        entry = {
            'index': idx,
            'appName': app_name,
            'packageName': pkg,
            'component': _clean(item.get('component', ''), 200),
            'packageValid': bool(PKG_RE.fullmatch(pkg)) if pkg else False,
            'duplicate': (style, author_id, dedupe_val) in existing_keys if dedupe_val else False,
            'width': 0,
            'height': 0,
            'transparentRatio': 0.0,
            'ok': False,
        }
        if raw:
            try:
                with _open_checked_image(raw) as im:
                    entry['width'], entry['height'] = im.size
                    entry['transparentRatio'] = round(_alpha_transparent_ratio(im), 3)
                    entry['ok'] = im.width >= 96 and im.height >= 96
            except _IMAGE_ERRORS as exc:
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
            'hasAvatar': bool(isinstance(avatar_key, str) and avatar_key in files),
        },
        'licenseConsent': {
            'agreed': consent_raw.get('agreed') is True,
            'license': _clean(consent_raw.get('license', ''), 64),
        },
        'items': items_report,
    }


def _save_webp(img: Image.Image, target_dir: Path, stem_prefix: str, edge: int, crop_square: bool = False):
    rgba = img.convert('RGBA')
    if crop_square:
        side = min(rgba.width, rgba.height)
        left = (rgba.width - side) // 2
        top = (rgba.height - side) // 2
        rgba = rgba.crop((left, top, left + side, top + side))
        rgba = rgba.resize((edge, edge), Image.Resampling.LANCZOS)
    else:
        import icon_trim
        rgba, _ = icon_trim.trim_rgba(rgba, canvas_size=edge)
    buf = io.BytesIO()
    rgba.save(buf, format='WEBP', quality=92, method=6)
    payload = buf.getvalue()
    sha256 = hashlib.sha256(payload).hexdigest()
    filename = f'{stem_prefix}_{sha256[:8]}.webp'
    target_dir.mkdir(parents=True, exist_ok=True)
    target = target_dir / filename
    tmp = target.with_suffix('.webp.tmp')
    tmp.write_bytes(payload)
    tmp.replace(target)
    for stale in target_dir.glob(f'{stem_prefix}_*.webp'):
        if stale.name != filename and stale.is_file():
            stale.unlink()
    legacy = target_dir / f'{stem_prefix}.webp'
    if legacy.is_file() and legacy.name != filename:
        legacy.unlink()
    return filename, sha256


def _load_font(size: int):
    for path in _FONT_CANDIDATES:
        if Path(path).is_file():
            try:
                return ImageFont.truetype(path, size)
            except OSError:
                continue
    return ImageFont.load_default()


def review_inbox(root: Path, inbox_dir: Path, preview_out: Path = None) -> dict:
    """Scan submission ZIPs in inbox_dir and render a visual review contact sheet."""
    inbox = Path(inbox_dir)
    if not inbox.is_dir():
        raise ValueError(f'收件箱目录不存在：{inbox}')
    zips = sorted(p for p in inbox.iterdir() if p.is_file() and p.suffix.lower() == '.zip')
    packages = []
    cells = []
    for zp in zips:
        try:
            report = inspect_zip(zp, root=root)
            manifest, files = _read_submission_zip(zp)
        except (ValueError, OSError, BadZipFile, json.JSONDecodeError, RecursionError) as exc:
            packages.append({'zip': zp.name, 'error': str(exc), 'items': []})
            continue
        packages.append({'zip': zp.name, **report})
        raw_items = {_parse_item_index(it.get('index'), default=idx + 1): it for idx, it in enumerate(manifest.get('items') or [])}
        consent_ok = report['licenseConsent']['agreed']
        for item in report['items']:
            raw_item = raw_items.get(item['index'], {})
            raw_bytes = files.get(str(raw_item.get('icon', '')))
            cells.append({
                'zip': zp.name,
                'author': report['author']['name'] or report['author']['id'],
                'style': report['style'],
                'consent_ok': consent_ok,
                'item': item,
                'raw': raw_bytes,
            })

    out_path = Path(preview_out) if preview_out else (inbox / '_review_sheet.png')
    if cells:
        cols = 5
        cell_w, cell_h = 224, 256
        gap = 14
        pad = 20
        rows = (len(cells) + cols - 1) // cols
        canvas_w = pad * 2 + cols * cell_w + (cols - 1) * gap
        canvas_h = pad * 2 + 40 + rows * cell_h + (rows - 1) * gap
        sheet = Image.new('RGBA', (canvas_w, canvas_h), (244, 246, 249, 255))
        draw = ImageDraw.Draw(sheet)
        font_title = _load_font(20)
        font_sm = _load_font(14)
        font_xs = _load_font(12)
        draw.text((pad, 16), f'社区投稿审图板：{len(packages)} 包 / {len(cells)} 枚', fill=(24, 32, 48), font=font_title)

        for i, cell in enumerate(cells):
            r, c = divmod(i, cols)
            x0 = pad + c * (cell_w + gap)
            y0 = pad + 40 + r * (cell_h + gap)
            draw.rounded_rectangle((x0, y0, x0 + cell_w, y0 + cell_h), radius=14, fill=(255, 255, 255), outline=(220, 226, 235))
            box_x, box_y, box_s = x0 + 44, y0 + 28, 136
            draw.rounded_rectangle((box_x, box_y, box_x + box_s, box_y + box_s), radius=12, fill=(236, 240, 246))
            if cell['raw']:
                try:
                    with _open_checked_image(cell['raw']) as im:
                        rgba = im.convert('RGBA')
                        rgba.thumbnail((116, 116), Image.Resampling.LANCZOS)
                        px = box_x + (box_s - rgba.width) // 2
                        py = box_y + (box_s - rgba.height) // 2
                        sheet.alpha_composite(rgba, (px, py))
                except _IMAGE_ERRORS:
                    draw.text((box_x + 34, box_y + 56), '坏图', fill=(210, 48, 48), font=font_sm)
            it = cell['item']
            draw.text((x0 + 12, y0 + 8), f'#{it["index"]} · {cell["style"]}', fill=(37, 99, 235), font=font_xs)
            name_txt = _clean(it['appName'] or it['packageName'], 14)
            draw.text((x0 + 12, y0 + 174), name_txt, fill=(24, 32, 48), font=font_sm)
            meta_txt = f'{it["width"]}x{it["height"]} · 透明 {round(it["transparentRatio"] * 100)}%'
            draw.text((x0 + 12, y0 + 196), meta_txt, fill=(96, 108, 126), font=font_xs)
            flags = []
            if not cell['consent_ok']:
                flags.append('未授权')
            if not it['ok']:
                flags.append('尺寸异常')
            if not it['packageValid']:
                flags.append('包名无效')
            if it['duplicate']:
                flags.append('重复')
            badge_txt = ' / '.join(flags) if flags else f'可审 · {cell["author"][:8]}'
            badge_col = (210, 48, 48) if flags else (22, 163, 74)
            draw.text((x0 + 12, y0 + 220), badge_txt, fill=badge_col, font=font_xs)

        out_path.parent.mkdir(parents=True, exist_ok=True)
        tmp = out_path.with_suffix('.png.tmp')
        sheet.convert('RGB').save(tmp, format='PNG')
        tmp.replace(out_path)
        preview_str = str(out_path)
    else:
        preview_str = ''

    return {'packages': packages, 'totalItems': len(cells), 'previewPath': preview_str}


def rebuild_index(root: Path) -> dict:
    """Deterministically rebuild index.json from TSV ledgers."""
    cdir = _community_dir(root)
    style_labels = _load_style_labels(Path(root))
    author_rows = _read_tsv_rows(cdir / AUTHORS_FILE, AUTHORS_COLS)
    sub_rows = _read_tsv_rows(cdir / SUBMISSIONS_FILE, SUBMISSION_COLS)

    authors_map = {}
    for row in author_rows:
        aid, name, avatar, bio, joined_at, bonus_raw, avatar_sha = row
        if not AUTHOR_ID_RE.fullmatch(aid):
            continue
        bonus = int(bonus_raw) if bonus_raw.isdigit() else 0
        authors_map[aid] = {
            'id': aid,
            'name': _clean(name, 24) or aid,
            'avatar': avatar,
            'avatarSha256': avatar_sha.lower() if re.fullmatch(r'[0-9a-fA-F]{64}', avatar_sha) else '',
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
        entry_id, style, aid, app_name, pkg, comp, icon_path, approved_at, pop_raw, feat_raw, sha256 = row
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
            'sha256': sha256.lower() if re.fullmatch(r'[0-9a-fA-F]{64}', sha256) else '',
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
        'rawBaseUrl': RAW_BASE_URL,
        'assetBaseUrl': ASSET_BASE_URL,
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
    """Approve all or selected icons from a submission ZIP into the community repo."""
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
    avatar_sha = ''
    avatar_key = author.get('avatar')
    if isinstance(avatar_key, str) and avatar_key in files:
        try:
            with _open_checked_image(files[avatar_key]) as av_img:
                av_file, avatar_sha = _save_webp(av_img, cdir / 'avatars', author_id, 128, crop_square=True)
        except _IMAGE_ERRORS as exc:
            raise ValueError(f'头像图片无法解析：{avatar_key}（{exc}）') from exc
        avatar_rel = f'avatars/{av_file}'

    author_rows = _read_tsv_rows(cdir / AUTHORS_FILE, AUTHORS_COLS)
    now = _now_iso()
    updated_author = False
    for row in author_rows:
        if row[0] == author_id:
            row[1] = author_name
            if avatar_rel:
                row[2] = avatar_rel
                row[6] = avatar_sha
            if author_bio:
                row[3] = author_bio
            updated_author = True
            break
    if not updated_author:
        author_rows.append([author_id, author_name, avatar_rel, author_bio, now, '0', avatar_sha])
    _write_tsv_rows(cdir / AUTHORS_FILE, author_rows)

    sub_rows = _read_tsv_rows(cdir / SUBMISSIONS_FILE, SUBMISSION_COLS)
    by_dedupe = {(r[1], r[2], r[4] or r[3]): idx for idx, r in enumerate(sub_rows)}
    selected = set(only_indices) if only_indices else None
    approved = []
    for item in manifest.get('items') or []:
        idx = _parse_item_index(item.get('index'), default=0)
        if selected is not None and idx not in selected:
            continue
        icon_key = str(item.get('icon') or '')
        raw = files.get(icon_key)
        if not raw:
            continue
        pkg = _clean(item.get('packageName', ''), 128)
        if pkg and not PKG_RE.fullmatch(pkg):
            raise ValueError(f'包名无效：{pkg}')
        comp = _clean(item.get('component', ''), 200)
        app_name = _clean(item.get('appName', ''), 40) or pkg
        if not (pkg or app_name):
            raise ValueError('投稿条目缺少包名或应用名')
        dedupe_key = (style, author_id, pkg or app_name)
        entry_id = hashlib.sha1(f'{style}:{author_id}:{pkg or app_name}'.encode('utf-8')).hexdigest()[:12]
        try:
            with _open_checked_image(raw) as icon_img:
                icon_file, icon_sha = _save_webp(icon_img, cdir / 'icons' / style, entry_id, 288, crop_square=False)
        except _IMAGE_ERRORS as exc:
            raise ValueError(f'图标图片无法解析：{icon_key}（{exc}）') from exc
        icon_rel = f'icons/{style}/{icon_file}'
        new_row = [
            entry_id, style, author_id, app_name, pkg, comp, icon_rel,
            now, str(max(0, int(popularity))), '1' if featured else '0', icon_sha,
        ]
        if dedupe_key in by_dedupe:
            old_row = sub_rows[by_dedupe[dedupe_key]]
            if old_row[6] and old_row[6] != icon_rel:
                _remove_rel_file(cdir, old_row[6])
            sub_rows[by_dedupe[dedupe_key]] = new_row
        else:
            by_dedupe[dedupe_key] = len(sub_rows)
            sub_rows.append(new_row)
        approved.append(entry_id)

    _write_tsv_rows(cdir / SUBMISSIONS_FILE, sub_rows)
    index_doc = rebuild_index(root)
    return {'approved': approved, 'authorId': author_id, 'totalIcons': len(index_doc['icons'])}


def revoke(root: Path, entry_id: str = None, author_id: str = None, remove_avatar: bool = False) -> dict:
    """Revoke one submission entry or all entries for an author and rebuild index."""
    if not entry_id and not author_id:
        raise ValueError('必须指定 --entry 或 --author')
    cdir = _community_dir(root)
    sub_rows = _read_tsv_rows(cdir / SUBMISSIONS_FILE, SUBMISSION_COLS)
    kept_subs = []
    removed_icons = 0
    for row in sub_rows:
        match_entry = bool(entry_id and row[0] == entry_id)
        match_author = bool(author_id and row[2] == author_id)
        if match_entry or match_author:
            _remove_rel_file(cdir, row[6])
            removed_icons += 1
        else:
            kept_subs.append(row)
    _write_tsv_rows(cdir / SUBMISSIONS_FILE, kept_subs)

    removed_avatar = False
    removed_author = False
    if author_id and remove_avatar:
        author_rows = _read_tsv_rows(cdir / AUTHORS_FILE, AUTHORS_COLS)
        remaining_for_author = sum(1 for r in kept_subs if r[2] == author_id)
        kept_authors = []
        for row in author_rows:
            if row[0] == author_id:
                if row[2]:
                    removed_avatar = _remove_rel_file(cdir, row[2]) or removed_avatar
                row[2] = ''
                row[6] = ''
                if remaining_for_author == 0:
                    removed_author = True
                    continue
            kept_authors.append(row)
        _write_tsv_rows(cdir / AUTHORS_FILE, kept_authors)

    doc = rebuild_index(root)
    return {
        'removedIcons': removed_icons,
        'removedAvatar': removed_avatar,
        'removedAuthor': removed_author,
        'totalIcons': len(doc['icons']),
    }


def edit_author(root: Path, author_id: str, name=None, bio=None, bonus=None, clear_avatar: bool = False) -> dict:
    """Update creator metadata or clear avatar and rebuild index."""
    cdir = _community_dir(root)
    author_rows = _read_tsv_rows(cdir / AUTHORS_FILE, AUTHORS_COLS)
    target = next((r for r in author_rows if r[0] == author_id), None)
    if target is None:
        raise ValueError(f'未找到创作者：{author_id}')
    if name is not None:
        cleaned = _clean(name, 24)
        if not cleaned:
            raise ValueError('昵称不能为空')
        target[1] = cleaned
    if bio is not None:
        target[3] = _clean(bio, 60)
    if bonus is not None:
        if int(bonus) < 0:
            raise ValueError('热度加分不能为负数')
        target[5] = str(int(bonus))
    if clear_avatar:
        if target[2]:
            _remove_rel_file(cdir, target[2])
        target[2] = ''
        target[6] = ''
    _write_tsv_rows(cdir / AUTHORS_FILE, author_rows)
    rebuild_index(root)
    return {'id': target[0], 'name': target[1], 'bio': target[3], 'bonus': int(target[5] or '0'), 'avatar': target[2]}


def set_icon(root: Path, entry_id: str, featured=None, popularity=None) -> dict:
    """Update featured flag or popularity score for an icon entry and rebuild index."""
    cdir = _community_dir(root)
    sub_rows = _read_tsv_rows(cdir / SUBMISSIONS_FILE, SUBMISSION_COLS)
    target = next((r for r in sub_rows if r[0] == entry_id), None)
    if target is None:
        raise ValueError(f'未找到图标条目：{entry_id}')
    if featured is not None:
        target[9] = '1' if featured else '0'
    if popularity is not None:
        target[8] = str(max(0, int(popularity)))
    _write_tsv_rows(cdir / SUBMISSIONS_FILE, sub_rows)
    rebuild_index(root)
    return {'id': target[0], 'featured': target[9] == '1', 'popularity': int(target[8] or '0')}


def publish(root: Path, message: str = None, push: bool = False) -> dict:
    """Rebuild index, commit pending changes in the community Git repo, and optionally push."""
    cdir = _community_dir(root).resolve()
    doc = rebuild_index(cdir)
    if not (cdir / '.git').exists():
        raise ValueError(f'目录不是 Git 仓库：{cdir}')
    managed_paths = (AUTHORS_FILE, SUBMISSIONS_FILE, INDEX_FILE, 'avatars', 'icons')
    targets = []
    for rel in managed_paths:
        if (cdir / rel).exists():
            targets.append(rel)
        else:
            tracked = subprocess.run(
                ['git', '-C', str(cdir), 'ls-files', '--', rel],
                capture_output=True, text=True, check=True,
            ).stdout.strip()
            if tracked:
                targets.append(rel)
    if targets:
        subprocess.run(['git', '-C', str(cdir), 'add', '-A', '--', *targets], check=True)
    diff_rc = subprocess.run(['git', '-C', str(cdir), 'diff', '--cached', '--quiet']).returncode
    committed = False
    if diff_rc != 0:
        msg = _clean(message, 120) if message else f'community: update index ({doc["updatedAt"]})'
        subprocess.run(['git', '-C', str(cdir), 'commit', '-m', msg], check=True)
        committed = True
    pushed = False
    if push:
        subprocess.run(['git', '-C', str(cdir), 'push'], check=True, timeout=60)
        pushed = True
    return {
        'committed': committed,
        'pushed': pushed,
        'totalAuthors': len(doc['authors']),
        'totalIcons': len(doc['icons']),
    }


def export_site(root: Path, site_dir: Path) -> Path:
    """Copy static community index, avatars, and icons to <site_dir>/public/community/."""
    cdir = _community_dir(root)
    idx_file = cdir / INDEX_FILE
    if not idx_file.is_file():
        rebuild_index(root)
    if idx_file.is_symlink():
        raise ValueError('index.json 不能是软链')
    out = Path(site_dir) / 'public/community'
    out.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(idx_file, out / INDEX_FILE)

    def _ignore_symlinks(directory: str, names: list) -> list:
        base = Path(directory)
        return [n for n in names if (base / n).is_symlink()]

    for sub in ('avatars', 'icons'):
        src_sub = cdir / sub
        dst_sub = out / sub
        if src_sub.is_dir() and not src_sub.is_symlink():
            if dst_sub.exists():
                shutil.rmtree(dst_sub)
            shutil.copytree(src_sub, dst_sub, symlinks=True, ignore=_ignore_symlinks)
    return out
