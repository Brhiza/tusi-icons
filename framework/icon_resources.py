"""Android drawable packaging with alpha-denoised WebP (q=80, cwebp -sharp_yuv when available). Source images stay outside the APK staging folder."""
import argparse
import hashlib
import os
import shutil
import subprocess
import threading
from concurrent.futures import ThreadPoolExecutor
from io import BytesIO
from pathlib import Path
from shutil import copyfile
from zipfile import ZipFile

from PIL import Image, ImageChops, ImageStat, features

try:
    from cache import PNG_SKIP
except ImportError:
    PNG_SKIP = object()

PREFIX = 'res/drawable-nodpi-v4/'
WEBP_QUALITY = 80
WEBP_ALPHA_QUALITY = 70
WEBP_ALPHA_QUALITY_TRANSLUCENT = 75
WEBP_METHOD_RELEASE = 6
WEBP_METHOD_DEBUG = 4
WEBP_METHOD = WEBP_METHOD_RELEASE
MAX_RGB_RMS = 10.0
MAX_ALPHA_RMS = 2.5
ALPHA_ZERO_FLOOR = 2
ALPHA_OPAQUE_CEIL = 250

_ALPHA_CLEAN_LUT = tuple(
    0 if v <= ALPHA_ZERO_FLOOR else (255 if v >= ALPHA_OPAQUE_CEIL else v)
    for v in range(256)
)
_ALPHA_NONZERO_LUT = tuple(0 if v == 0 else 255 for v in range(256))
_CWEBP_FALLBACK_PATHS = ('/opt/homebrew/bin/cwebp', '/usr/local/bin/cwebp')
_ENCODER_CACHE_LOCK = threading.Lock()
_CWEBP_VERSION_CACHE = {}


def pixels(image):
    rgba = image if image.mode == 'RGBA' else image.convert('RGBA')
    return rgba.size, rgba.tobytes()


def clean_alpha(image):
    rgba = image if image.mode == 'RGBA' else image.convert('RGBA')
    alpha = rgba.getchannel('A').point(_ALPHA_CLEAN_LUT)
    mask = alpha.point(_ALPHA_NONZERO_LUT)
    out = Image.composite(rgba, Image.new('RGBA', rgba.size, (0, 0, 0, 0)), mask)
    out.putalpha(alpha)
    return out


def _find_cwebp():
    found = shutil.which('cwebp')
    if found:
        return found
    for candidate in _CWEBP_FALLBACK_PATHS:
        if os.path.isfile(candidate) and os.access(candidate, os.X_OK):
            return candidate
    return None


def _probe_cwebp_version(bin_path):
    with _ENCODER_CACHE_LOCK:
        if bin_path in _CWEBP_VERSION_CACHE:
            return _CWEBP_VERSION_CACHE[bin_path]
    try:
        proc = subprocess.run([bin_path, '-version'], capture_output=True, text=True, check=True)
        ver = (proc.stdout.strip().splitlines() or [''])[0].strip()
    except (OSError, subprocess.SubprocessError):
        ver = None
    with _ENCODER_CACHE_LOCK:
        _CWEBP_VERSION_CACHE[bin_path] = ver
    return ver


def resolve_encoder():
    mode = os.environ.get('TOAST_WEBP_ENCODER', 'auto').strip().lower() or 'auto'
    if mode not in ('auto', 'cwebp', 'pillow'):
        raise ValueError(f'无效的 TOAST_WEBP_ENCODER：{mode}（仅允许 auto、cwebp 或 pillow）')
    if mode != 'pillow':
        bin_path = _find_cwebp()
        if bin_path:
            ver = _probe_cwebp_version(bin_path)
            if ver:
                return ('cwebp', bin_path, ver)
        if mode == 'cwebp':
            raise RuntimeError('未找到 cwebp，请安装 libwebp 或取消 TOAST_WEBP_ENCODER=cwebp')
    if not features.check('webp'):
        raise RuntimeError('请安装支持 WebP 的 Pillow')
    return ('pillow', None, features.version('webp'))


def active_encoder_id():
    kind, _, ver = resolve_encoder()
    return f'cwebp:{ver}' if kind == 'cwebp' else 'pillow'


def _encode_webp(cleaned, quality, alpha_quality, method, encoder_info):
    kind, bin_path, _ = encoder_info
    if kind == 'cwebp':
        png_buf = BytesIO()
        cleaned.save(png_buf, 'PNG', compress_level=1)
        cmd = [
            bin_path, '-quiet',
            '-q', str(quality),
            '-alpha_q', str(alpha_quality),
            '-m', str(method),
            '-sharp_yuv', '-af', '-alpha_filter', 'best',
            '-o', '-', '--', '-',
        ]
        proc = subprocess.run(cmd, input=png_buf.getvalue(), capture_output=True, check=True)
        return proc.stdout
    encoded = BytesIO()
    cleaned.save(
        encoded, 'WEBP',
        lossless=False, quality=quality, alpha_quality=alpha_quality, method=method,
    )
    return encoded.getvalue()


def quality_ok(original, result):
    orig = clean_alpha(original)
    res = result if result.mode == 'RGBA' else result.convert('RGBA')
    if orig.size != res.size:
        return False
    orig_a = orig.getchannel('A')
    res_a = res.getchannel('A')
    if ImageStat.Stat(ImageChops.difference(orig_a, res_a)).rms[0] > MAX_ALPHA_RMS:
        return False
    bg = Image.new('RGB', orig.size, (128, 128, 128))
    c1 = bg.copy()
    c1.paste(orig, mask=orig_a)
    c2 = bg.copy()
    c2.paste(res, mask=res_a)
    return max(ImageStat.Stat(ImageChops.difference(c1, c2)).rms) <= MAX_RGB_RMS


def pack(source, output, cache=None, apk_prefix=PREFIX, quality=WEBP_QUALITY,
         method=WEBP_METHOD, alpha_quality=WEBP_ALPHA_QUALITY):
    encoder_info = resolve_encoder()
    enc_label = f'cwebp:{encoder_info[2]}' if encoder_info[0] == 'cwebp' else 'pillow'
    output.mkdir(parents=True, exist_ok=True)

    def encode(path):
        if path.name != 'toast_self.png':
            raw = path.read_bytes()
            fingerprint = hashlib.sha256(raw).hexdigest()
            name = path.stem + '.webp'
            cached = cache.lookup(fingerprint, apk_prefix) if cache else None
            if cached is PNG_SKIP:
                copyfile(path, output / path.name)
                if cache:
                    cache.remember_png(fingerprint, apk_prefix)
                return 0
            hit = cached is not None
            data = cached
            if not hit:
                with Image.open(BytesIO(raw)) as im:
                    cleaned = clean_alpha(im)
                    attempts = [alpha_quality]
                    if alpha_quality < 80:
                        attempts.append(max(alpha_quality + 10, 80))
                    for aq in attempts:
                        payload = _encode_webp(cleaned, quality, aq, method, encoder_info)
                        if len(payload) < len(raw):
                            with Image.open(BytesIO(payload)) as result:
                                if quality_ok(cleaned, result):
                                    data = payload
                                    break
            if data is not None:
                (output / name).write_bytes(data)
                if cache:
                    cache.remember(fingerprint, name, data, apk_prefix)
                return 2 if hit else 1
            if cache:
                cache.remember_png(fingerprint, apk_prefix)
        copyfile(path, output / path.name)
        return 0

    images = sorted(source.glob('*.png'))
    total = len(images)
    step = max(500, total // 10) if total >= 200 else 0
    progress_lock = threading.Lock()
    progress = {'done': 0, 'compressed': 0, 'reused': 0}

    def encode_with_progress(path):
        code = encode(path)
        if step:
            with progress_lock:
                progress['done'] += 1
                if code in (1, 2):
                    progress['compressed'] += 1
                if code == 2:
                    progress['reused'] += 1
                done = progress['done']
                if done == total or done % step == 0:
                    pct = done * 100.0 / total
                    print(
                        f'[WebP 打包 {apk_prefix}] {done}/{total} ({pct:.0f}%) '
                        f'· 压缩 {progress["compressed"]} / 复用 {progress["reused"]}',
                        flush=True,
                    )
        return code

    workers = min(os.cpu_count() or 4, 12)
    with ThreadPoolExecutor(workers) as pool:
        stats = list(pool.map(encode_with_progress, images))
    count = len(stats) - stats.count(0)
    print(f'WebP(q={quality}, aq={alpha_quality}, m={method}, {enc_label}) {count} 枚，保留 PNG {len(images) - count} 枚，复用 {stats.count(2)} 枚', flush=True)
    return stats.count(2)


def verify(apk, source, apk_prefix=PREFIX, expected_stems=None):
    with ZipFile(apk) as archive:
        paths = [
            n for n in archive.namelist()
            if n.startswith(apk_prefix) and '/' not in n[len(apk_prefix):] and n.endswith(('.png', '.webp'))
        ]
    expected = set(expected_stems) if expected_stems is not None else {p.stem for p in source.glob('*.png')}
    if not expected or len(paths) != len(expected) or {Path(n).stem for n in paths} != expected:
        raise ValueError(f'APK 图标目录与源图不符：{apk_prefix}')

    local = threading.local()
    lock = threading.Lock()
    opened = []

    def thread_zip():
        z = getattr(local, 'archive', None)
        if z is None:
            z = ZipFile(apk)
            local.archive = z
            with lock:
                opened.append(z)
        return z

    def check(name):
        path = source / (Path(name).stem + '.png')
        data = thread_zip().read(name)
        ext = Path(name).suffix[1:].upper()
        if ext == 'PNG' and path.read_bytes() == data:
            return
        with Image.open(path) as original, Image.open(BytesIO(data)) as result:
            if result.format != ext:
                raise ValueError(f'格式不一致 {name}')
            if ext == 'WEBP':
                if not quality_ok(original, result):
                    raise ValueError(f'尺寸或画质校验未通过 {name}')
            elif pixels(original) != pixels(result):
                raise ValueError(f'尺寸或 RGBA 像素不一致 {name}')

    workers = min(os.cpu_count() or 4, 12)
    try:
        with ThreadPoolExecutor(workers) as pool:
            list(pool.map(check, paths))
    finally:
        for z in opened:
            z.close()
    print(f'APK 图像验证通过 {len(paths)} 枚（{apk_prefix}）')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('operation', choices=['pack', 'verify'])
    parser.add_argument('source', type=Path)
    parser.add_argument('target', type=Path)
    parser.add_argument('--quality', type=int, default=WEBP_QUALITY)
    parser.add_argument('--alpha-quality', type=int, default=WEBP_ALPHA_QUALITY)
    parser.add_argument('--method', type=int, default=WEBP_METHOD)
    args = parser.parse_args()
    if args.operation == 'pack':
        pack(args.source, args.target, quality=args.quality, method=args.method, alpha_quality=args.alpha_quality)
    else:
        verify(args.source, args.target)
