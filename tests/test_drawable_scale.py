"""Unit tests for framework/drawable_scale.py."""
from pathlib import Path
import sys
import tempfile
import types
import unittest

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'framework'))
import drawable_scale


def _make_icon(box_side, canvas_side=288):
    im = Image.new('RGBA', (canvas_side, canvas_side), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    m = (canvas_side - box_side) // 2
    d.rectangle((m, m, m + box_side - 1, m + box_side - 1), fill=(30, 120, 230, 255))
    return im


def _bbox_span(im):
    alpha = im.getchannel('A').point(lambda v: 0 if v <= 12 else v)
    bb = alpha.getbbox()
    return max(bb[2] - bb[0], bb[3] - bb[1]) if bb else 0


class DrawableScaleTest(unittest.TestCase):
    def test_needs_normalization_style_filter(self):
        for skip_style in ('toast', 'glass', 'line'):
            prod = types.SimpleNamespace(style=skip_style, backdrop=False)
            self.assertFalse(drawable_scale.needs_apk_normalization(prod))
        backdrop_prod = types.SimpleNamespace(style='custom', backdrop=True)
        self.assertFalse(drawable_scale.needs_apk_normalization(backdrop_prod))
        for norm_style in ('fangwu', 'sugar', 'ios6', 'liuli', 'kcute'):
            prod = types.SimpleNamespace(style=norm_style, backdrop=False)
            self.assertTrue(drawable_scale.needs_apk_normalization(prod))

    def test_normalize_scales_236_to_262(self):
        src = _make_icon(236, 288)
        out = drawable_scale.normalize_rgba(src)
        self.assertEqual(out.size, (288, 288))
        span = _bbox_span(out)
        self.assertGreaterEqual(span, 260)
        self.assertLessEqual(span, 264)

    def test_normalize_clamps_large_bbox(self):
        src = _make_icon(270, 288)
        out = drawable_scale.normalize_rgba(src)
        span = _bbox_span(out)
        self.assertLessEqual(span, drawable_scale.MAX_SAFE_BBOX + 1)

    def test_stage_normalized_dir_skips_toast_self_and_caches(self):
        with tempfile.TemporaryDirectory() as tmp:
            t = Path(tmp)
            src = t / 'src'
            src.mkdir()
            _make_icon(236).save(src / 'icon_a.png', 'PNG')
            _make_icon(236).save(src / 'toast_self.png', 'PNG')
            cache_dir = t / 'cache'
            cache_json = t / 'cache.json'
            out1, state1 = drawable_scale.stage_normalized_dir(
                [src / 'icon_a.png', src / 'toast_self.png'],
                cache_dir, cache_json, t / 'out1', t, use_cache=True, label='test',
            )
            self.assertEqual((src / 'toast_self.png').read_bytes(), (out1 / 'toast_self.png').read_bytes())
            self.assertIn('icon_a.png', state1['entries'])
            self.assertNotIn('toast_self.png', state1['entries'])
            out1.rename(cache_dir)
            import json
            cache_json.write_text(json.dumps(state1), encoding='utf-8')
            out2, state2 = drawable_scale.stage_normalized_dir(
                [src / 'icon_a.png', src / 'toast_self.png'],
                cache_dir, cache_json, t / 'out2', t, use_cache=True, label='test',
            )
            self.assertEqual(state1['entries'], state2['entries'])
            self.assertEqual((cache_dir / 'icon_a.png').read_bytes(), (out2 / 'icon_a.png').read_bytes())


if __name__ == '__main__':
    unittest.main()
