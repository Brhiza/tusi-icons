"""Unit tests for framework/icon_trim.py."""
import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'framework'))
import icon_trim


def _make_icon(canvas_side, box_w, box_h, color=(30, 140, 230, 255), offset=(0, 0)):
    im = Image.new('RGBA', (canvas_side, canvas_side), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    x0 = (canvas_side - box_w) // 2 + offset[0]
    y0 = (canvas_side - box_h) // 2 + offset[1]
    d.rectangle((x0, y0, x0 + box_w - 1, y0 + box_h - 1), fill=color)
    return im


def _bbox_span(im):
    alpha = im.getchannel('A').point(lambda v: 0 if v <= 12 else v)
    bb = alpha.getbbox()
    return (bb[2] - bb[0], bb[3] - bb[1]) if bb else (0, 0)


def _sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def _md5(path: Path) -> str:
    return hashlib.md5(path.read_bytes()).hexdigest()


class IconTrimTests(unittest.TestCase):
    def test_scales_up_small_image_and_trims_margins(self):
        small = _make_icon(200, 160, 120)
        out, changed = icon_trim.trim_rgba(small)
        self.assertTrue(changed)
        self.assertEqual(out.size, (288, 288))
        bw, bh = _bbox_span(out)
        self.assertEqual(bw, 280)
        self.assertIn(bh, (209, 210, 211))

        # Off-center large-margin icon gets centered and filled to 280
        padded = _make_icon(288, 236, 236, offset=(12, -10))
        out2, changed2 = icon_trim.trim_rgba(padded)
        self.assertTrue(changed2)
        self.assertEqual(_bbox_span(out2), (280, 280))
        # Transparent pixel RGB is zeroed
        self.assertEqual(out2.getpixel((0, 0)), (0, 0, 0, 0))

    def test_idempotent_and_safe_guards(self):
        ready = _make_icon(288, 280, 280)
        _, changed = icon_trim.trim_rgba(ready)
        self.assertFalse(changed)

        blank = Image.new('RGBA', (288, 288), (0, 0, 0, 0))
        _, changed_blank = icon_trim.trim_rgba(blank)
        self.assertFalse(changed_blank)

        tiny = _make_icon(64, 10, 10)
        _, changed_tiny = icon_trim.trim_rgba(tiny)
        self.assertFalse(changed_tiny)

    def test_trim_directory_and_idempotency(self):
        with tempfile.TemporaryDirectory() as tmp:
            d = Path(tmp)
            _make_icon(288, 236, 236).save(d / 'a.png', 'PNG')
            _make_icon(180, 150, 150).save(d / 'b.webp', 'WEBP', quality=92)
            _make_icon(288, 280, 280).save(d / 'c.png', 'PNG')

            res1 = icon_trim.trim_directory(d, workers=1)
            self.assertEqual((res1['total'], res1['changed'], res1['skipped']), (3, 2, 1))
            with Image.open(d / 'a.png') as im:
                self.assertEqual(im.size, (288, 288))
                self.assertEqual(max(_bbox_span(im)), 280)

            res2 = icon_trim.trim_directory(d, workers=1)
            self.assertEqual((res2['total'], res2['changed'], res2['skipped']), (3, 0, 3))

    def test_trim_pack_syncs_launcher_sources_originals_and_studio(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / 'pack'
            studio = Path(tmp) / 'studio'
            pkg = 'com.alice.toast.ios6'
            (root / 'res/drawable-nodpi').mkdir(parents=True)
            (root / 'res/mipmap-xxhdpi').mkdir(parents=True)
            (root / 'assets/series').mkdir(parents=True)
            (root / 'assets/dynamic').mkdir(parents=True)
            (root / 'assets/smartisan').mkdir(parents=True)
            (root / 'design').mkdir(parents=True)

            (root / 'pack.json').write_text(
                json.dumps({'style': 'ios6', 'updates': 'toast-ios6', 'grade': False, 'smartisan': True}),
                encoding='utf-8',
            )
            (root / 'AndroidManifest.xml').write_text(
                f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{pkg}" android:versionCode="1" android:versionName="1.0.0">'
                '<application android:label="吐司水晶图标包">'
                f'<provider android:authorities="{pkg}.updates"/>'
                f'<provider android:authorities="{pkg}.feedback"/>'
                f'<provider android:authorities="{pkg}.icons"/>'
                '</application></manifest>',
                encoding='utf-8',
            )

            icon_a = root / 'res/drawable-nodpi/icon_a.png'
            icon_self = root / 'res/drawable-nodpi/toast_self.png'
            _make_icon(288, 236, 236, color=(20, 100, 220, 255)).save(icon_a, 'PNG')
            _make_icon(288, 236, 236, color=(220, 100, 20, 255)).save(icon_self, 'PNG')
            (root / 'res/mipmap-xxhdpi/ic_launcher.png').write_bytes(icon_self.read_bytes())
            _make_icon(288, 236, 236).save(root / 'assets/series/series_icon_a.png', 'PNG')
            _make_icon(288, 236, 236).save(root / 'assets/dynamic/calendar_bg_vivo.png', 'PNG')
            clock_hand = root / 'assets/dynamic/clock_hour.png'
            _make_icon(288, 30, 80).save(clock_hand, 'PNG')
            clock_hand_sha = _sha256(clock_hand)

            # Custom original
            orig_tmp = root / 'assets/smartisan/tmp.png'
            _make_icon(288, 200, 200, color=(80, 180, 90, 255)).save(orig_tmp, 'PNG')
            old_ref = 's_' + _md5(orig_tmp)
            orig_path = root / 'assets/smartisan' / f'{old_ref}.png'
            orig_tmp.rename(orig_path)
            (root / 'design/originals.tsv').write_text(
                f'icon_a\t{old_ref}\tTest\t工具\t-\thttps://example.com/' + 'a' * 40 + f'/t.png\t{_sha256(orig_path)}\n',
                encoding='utf-8',
            )

            # Sources TSV
            (root / 'design/ios6-sources.tsv').write_text(
                f'icon_a\t-\toriginal_concept\t-\t\t\t{"0"*64}\t{_sha256(icon_a)}\n'
                f'toast_self\t-\toriginal_concept\t-\t\t\t{"1"*64}\t{_sha256(icon_self)}\n',
                encoding='utf-8',
            )

            # Studio mock
            sp = studio / 'packs/ios6'
            final_dir = sp / 'final/b1/v1'
            final_dir.mkdir(parents=True)
            (final_dir / 'icon_a.png').write_bytes(icon_a.read_bytes())
            (final_dir / 'provenance.json').write_text(
                json.dumps([
                    {'id': 'icon_a', 'image': 'final/b1/v1/icon_a.png', 'sha256': _sha256(icon_a), 'canvas': 'old'},
                    {'id': 'revoked', 'image': 'final/b1/v1/revoked.png', 'sha256': 'f' * 64, 'canvas': 'old'},
                ]),
                encoding='utf-8',
            )
            (sp / 'approved.tsv').write_text('icon_a\tfinal/b1/v1/icon_a.png\tapproved\n', encoding='utf-8')

            res = icon_trim.trim_pack(root, studio_root=studio, workers=1)
            self.assertEqual(res['drawables_changed'], 2)
            self.assertEqual(res['series_changed'], 1)
            self.assertEqual(res['dynamic_changed'], 1)
            self.assertEqual(res['originals_changed'], 1)
            self.assertTrue(res['launcher_synced'])
            self.assertEqual(res['sources_updated'], 2)
            self.assertEqual(res['studio_synced'], 1)

            # Clock hand must remain untouched
            self.assertEqual(_sha256(clock_hand), clock_hand_sha)
            # Launcher matches toast_self
            self.assertEqual(icon_self.read_bytes(), (root / 'res/mipmap-xxhdpi/ic_launcher.png').read_bytes())
            # Sources TSV updated
            src_rows = [ln.split('\t') for ln in (root / 'design/ios6-sources.tsv').read_text().splitlines()]
            self.assertEqual(src_rows[0][7], _sha256(icon_a))
            self.assertEqual(src_rows[1][7], _sha256(icon_self))
            # Original renamed & TSV updated
            orig_cols = (root / 'design/originals.tsv').read_text().strip().split('\t')
            new_orig = root / 'assets/smartisan' / f'{orig_cols[1]}.png'
            self.assertTrue(new_orig.is_file())
            self.assertFalse(orig_path.exists())
            self.assertEqual(orig_cols[1], 's_' + _md5(new_orig))
            self.assertEqual(orig_cols[6], _sha256(new_orig))
            # Studio synced only active approved entry
            self.assertEqual((final_dir / 'icon_a.png').read_bytes(), icon_a.read_bytes())
            prov = json.loads((final_dir / 'provenance.json').read_text())
            self.assertEqual(prov[0]['sha256'], _sha256(icon_a))
            self.assertEqual(prov[1]['sha256'], 'f' * 64)


if __name__ == '__main__':
    unittest.main()
