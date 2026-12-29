import io
import json
import sys
import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'framework'))
import community


def _png_bytes(size=256, color=(20, 120, 220, 255), transparent_corner=True):
    im = Image.new('RGBA', (size, size), color)
    if transparent_corner:
        im.putpixel((0, 0), (0, 0, 0, 0))
    buf = io.BytesIO()
    im.save(buf, format='PNG')
    return buf.getvalue()


def _build_zip(
    path: Path,
    author_id='abc123def456',
    name='阿吐',
    style='toast',
    bad_entry=None,
    consent=True,
    icon_color_1=(10, 160, 90, 255),
):
    manifest = {
        'schemaVersion': 1,
        'type': 'community_submission',
        'style': style,
        'styleName': '吐司拟物',
        'submittedAt': '2026-12-28T08:00:00Z',
        'author': {'id': author_id, 'name': name, 'bio': '酷安 @atu', 'avatar': 'avatar.png'},
        'items': [
            {
                'index': 1,
                'appName': '示例一',
                'packageName': 'com.example.one',
                'component': 'com.example.one/.MainActivity',
                'icon': 'icons/0001.png',
            },
            {
                'index': 2,
                'appName': '示例二',
                'packageName': 'com.example.two',
                'component': '',
                'icon': 'icons/0002.png',
            },
        ],
    }
    if consent:
        manifest['licenseConsent'] = {
            'agreed': True,
            'license': 'TOAST-COMMUNITY-ATTRIBUTION-v1',
        }
    with ZipFile(path, 'w') as zf:
        zf.writestr('community-submission.json', json.dumps(manifest, ensure_ascii=False))
        zf.writestr('avatar.png', _png_bytes(192, (220, 100, 40, 255)))
        zf.writestr('icons/0001.png', _png_bytes(256, icon_color_1))
        zf.writestr('icons/0002.png', _png_bytes(320, (80, 90, 240, 255)))
        if bad_entry:
            zf.writestr(bad_entry, b'evil')


class CommunityToolTests(unittest.TestCase):
    def test_inspect_approve_dedupe_hash_cleanup_and_export(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / 'tusi-community'
            site = Path(tmp) / 'site'
            zip_path = Path(tmp) / 'sub.zip'
            zip_updated = Path(tmp) / 'sub_v2.zip'
            _build_zip(zip_path)
            _build_zip(zip_updated, icon_color_1=(240, 80, 40, 255))

            report = community.inspect_zip(zip_path, root=root)
            self.assertEqual(report['author']['name'], '阿吐')
            self.assertTrue(report['author']['hasAvatar'])
            self.assertTrue(report['licenseConsent']['agreed'])
            self.assertEqual(len(report['items']), 2)
            self.assertTrue(all(it['ok'] and it['packageValid'] for it in report['items']))

            res1 = community.approve_zip(root, zip_path, only_indices=[1], featured=True, popularity=5)
            self.assertEqual(len(res1['approved']), 1)
            self.assertEqual(res1['totalIcons'], 1)
            avatars = list((root / 'avatars').glob('abc123def456_*.webp'))
            self.assertEqual(len(avatars), 1)
            icons_v1 = list((root / 'icons/toast').glob('*.webp'))
            self.assertEqual(len(icons_v1), 1)
            old_icon_path = icons_v1[0]

            # Re-approve with updated icon 1; old hashed file must be removed and icon 2 added
            res2 = community.approve_zip(root, zip_updated, popularity=3)
            self.assertEqual(len(res2['approved']), 2)
            self.assertEqual(res2['totalIcons'], 2)
            self.assertFalse(old_icon_path.exists())
            self.assertEqual(len(list((root / 'icons/toast').glob('*.webp'))), 2)

            idx = json.loads((root / 'index.json').read_text(encoding='utf-8'))
            self.assertEqual(idx['rawBaseUrl'], community.RAW_BASE_URL)
            self.assertEqual(idx['assetBaseUrl'], community.ASSET_BASE_URL)
            self.assertEqual(len(idx['authors']), 1)
            self.assertEqual(idx['authors'][0]['iconCount'], 2)
            self.assertEqual(idx['authors'][0]['popularityScore'], 6)
            self.assertEqual(len(idx['authors'][0]['avatarSha256']), 64)
            self.assertTrue(all(len(it['sha256']) == 64 for it in idx['icons']))

            out = community.export_site(root, site)
            self.assertTrue((out / 'index.json').is_file())
            self.assertEqual(len(list((out / 'avatars').glob('abc123def456_*.webp'))), 1)
            self.assertEqual(len(list((out / 'icons/toast').glob('*.webp'))), 2)

    def test_review_edit_set_icon_and_revoke(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / 'tusi-community'
            inbox = Path(tmp) / 'inbox'
            inbox.mkdir()
            zip_path = inbox / 'pack1.zip'
            _build_zip(zip_path)

            review = community.review_inbox(root, inbox)
            self.assertEqual(review['totalItems'], 2)
            self.assertTrue(Path(review['previewPath']).is_file())

            res = community.approve_zip(root, zip_path, popularity=2)
            first_id = res['approved'][0]

            updated_author = community.edit_author(root, 'abc123def456', name='阿吐新', bio='新简介', bonus=10)
            self.assertEqual(updated_author['name'], '阿吐新')
            self.assertEqual(updated_author['bonus'], 10)

            updated_icon = community.set_icon(root, first_id, featured=True, popularity=7)
            self.assertTrue(updated_icon['featured'])
            self.assertEqual(updated_icon['popularity'], 7)

            rev_one = community.revoke(root, entry_id=first_id)
            self.assertEqual(rev_one['removedIcons'], 1)
            self.assertEqual(rev_one['totalIcons'], 1)

            rev_all = community.revoke(root, author_id='abc123def456', remove_avatar=True)
            self.assertEqual(rev_all['removedIcons'], 1)
            self.assertTrue(rev_all['removedAvatar'])
            self.assertTrue(rev_all['removedAuthor'])
            self.assertEqual(rev_all['totalIcons'], 0)
            self.assertEqual(list((root / 'avatars').glob('*.webp')), [])
            self.assertEqual(list((root / 'icons/toast').glob('*.webp')), [])

    def test_rejects_zip_slip(self):
        with tempfile.TemporaryDirectory() as tmp:
            zip_path = Path(tmp) / 'evil.zip'
            _build_zip(zip_path, bad_entry='../escape.png')
            with self.assertRaises(ValueError):
                community.inspect_zip(zip_path)

    def test_requires_license_consent_by_default(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / 'tusi-community'
            zip_path = Path(tmp) / 'noconsent.zip'
            _build_zip(zip_path, consent=False)
            report = community.inspect_zip(zip_path, root=root)
            self.assertFalse(report['licenseConsent']['agreed'])
            with self.assertRaises(ValueError):
                community.approve_zip(root, zip_path)
            res = community.approve_zip(root, zip_path, require_consent=False)
            self.assertEqual(res['totalIcons'], 2)


if __name__ == '__main__':
    unittest.main()
