import io
import stat
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock
from zipfile import BadZipFile, ZIP_DEFLATED, ZipFile, ZipInfo

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
import audit_themes


def _patch_forged_file_size(zip_bytes: bytes, entry_name: bytes, fake_size: int) -> bytes:
    """Patch local header and central directory uncompressed size fields to spoof ZipInfo.file_size."""
    data = bytearray(zip_bytes)
    lfh = data.find(b"PK\x03\x04")
    if lfh >= 0:
        struct_off = lfh + 22
        data[struct_off:struct_off + 4] = fake_size.to_bytes(4, "little")
    cd = data.find(b"PK\x01\x02")
    if cd >= 0 and entry_name in data[cd:]:
        data[cd + 24:cd + 28] = fake_size.to_bytes(4, "little")
    return bytes(data)


class AuditThemesSecurityTests(unittest.TestCase):
    def test_early_exit_when_exceeding_format_max_bytes(self):
        with tempfile.TemporaryDirectory() as tmp:
            target = Path(tmp) / "huge.hnt"
            target.write_bytes(b"not-a-zip")
            with mock.patch.dict(audit_themes.FORMAT_MAX_BYTES, {"hnt": 4}), \
                 mock.patch.object(audit_themes, "ZipFile", side_effect=AssertionError("超限不应打开 ZIP")):
                report = audit_themes.audit_theme(target)
            self.assertFalse(report["ok"])
            self.assertTrue(any("超出上限" in e for e in report["errors"]))

    def test_xml_rejects_doctype_entity_and_utf16_doctype(self):
        samples = (
            b'<!DOCTYPE theme [<!ENTITY xxe "boom">]><theme>&xxe;</theme>',
            b'<!DOCTYPE theme SYSTEM "http://example.invalid/evil.dtd"><theme/>',
            '<?xml version="1.0" encoding="utf-16"?><!DOCTYPE theme><theme/>'.encode("utf-16"),
            (
                b'<!DOCTYPE lolz [<!ENTITY lol "lol">'
                b'<!ENTITY lol1 "&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;">'
                b'<!ENTITY lol2 "&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;">]>'
                b'<lolz>&lol2;</lolz>'
            ),
        )
        for idx, raw in enumerate(samples):
            errors = []
            el = audit_themes._parse_xml_bytes(raw, f"bad_{idx}.xml", "test.itz", errors)
            self.assertIsNone(el, f"sample {idx} should be rejected")
            self.assertTrue(errors, f"sample {idx} should record error")

        # Comments mentioning <!DOCTYPE> are safe and should remain valid XML (with namespace parity).
        comment_errors = []
        el = audit_themes._parse_xml_bytes(
            b'<!-- <!DOCTYPE ignore-me> --><theme xmlns:android="http://schemas.android.com/apk/res/android"><name android:id="1">ok</name></theme>',
            "ok.xml",
            "test.itz",
            comment_errors,
        )
        self.assertIsNotNone(el)
        self.assertEqual(comment_errors, [])
        self.assertEqual(el.find("name").get("{http://schemas.android.com/apk/res/android}id"), "1")

    def test_safe_read_enforces_streaming_size_forged_size_ratio_and_symlink(self):
        with tempfile.TemporaryDirectory() as tmp:
            zp = Path(tmp) / "bomb.zip"
            with ZipFile(zp, "w", compression=ZIP_DEFLATED) as zf:
                zf.writestr("big.xml", b"A" * (2 * 1024 * 1024))
                link_info = ZipInfo("link.xml")
                link_info.create_system = 3
                link_info.external_attr = (stat.S_IFLNK | 0o777) << 16
                zf.writestr(link_info, b"../secret.xml")

            with ZipFile(zp, "r") as zf:
                with self.assertRaises(audit_themes._BudgetExceededError):
                    audit_themes._safe_read(zf, "big.xml", max_bytes=1024 * 1024, label="bomb.zip")
                with self.assertRaises(audit_themes._BudgetExceededError):
                    audit_themes._safe_read(zf, "big.xml", max_bytes=4 * 1024 * 1024, label="bomb.zip")
                with self.assertRaises(audit_themes._BudgetExceededError):
                    audit_themes._safe_read(zf, "link.xml", max_bytes=1024, label="bomb.zip")

            # Spoofed small file_size in ZIP headers must fail CRC check / never pass audit_theme.
            single = Path(tmp) / "single.zip"
            with ZipFile(single, "w", compression=ZIP_DEFLATED) as zf:
                zf.writestr("a.bin", b"B" * (2 * 1024 * 1024))
            spoofed = Path(tmp) / "spoofed.itz"
            spoofed.write_bytes(_patch_forged_file_size(single.read_bytes(), b"a.bin", 16))
            with ZipFile(spoofed, "r") as zf:
                self.assertEqual(zf.getinfo("a.bin").file_size, 16)
                with self.assertRaises((BadZipFile, audit_themes._BudgetExceededError)):
                    audit_themes._safe_read(zf, "a.bin", max_bytes=64 * 1024, label="spoofed.itz")
            rep_spoof = audit_themes.audit_theme(spoofed, fmt="itz")
            self.assertFalse(rep_spoof["ok"])

            # Even if a stream yields more bytes than info.file_size claims, _safe_read aborts.
            with ZipFile(single, "r") as zf:
                fake_info = zf.getinfo("a.bin")
                fake_info.file_size = 16
                with mock.patch.object(zf, "getinfo", return_value=fake_info), \
                     mock.patch.object(zf, "open", return_value=io.BytesIO(b"C" * (128 * 1024))):
                    with self.assertRaises(audit_themes._BudgetExceededError):
                        audit_themes._safe_read(zf, "a.bin", max_bytes=64 * 1024, label="stream-spoof.itz")

    def test_nested_zip_and_total_byte_budgets(self):
        with tempfile.TemporaryDirectory() as tmp:
            buf = io.BytesIO()
            with ZipFile(buf, "w") as inner:
                inner.writestr("a.xml", b"<root/>")
            inner_bytes = buf.getvalue()

            outer_path = Path(tmp) / "nested.zip"
            with ZipFile(outer_path, "w") as outer:
                outer.writestr("m1", inner_bytes)
                outer.writestr("m2", inner_bytes)

            with ZipFile(outer_path, "r") as outer:
                budget = audit_themes._AuditBudget(max_total_bytes=1024 * 1024, max_nested_zips=1)
                z1 = audit_themes._open_nested(outer, "m1", "nested.zip", [], budget)
                self.assertIsNotNone(z1)
                z1.close()
                with self.assertRaises(audit_themes._BudgetExceededError):
                    audit_themes._open_nested(outer, "m2", "nested.zip", [], budget)

            with ZipFile(outer_path, "r") as outer:
                tiny_budget = audit_themes._AuditBudget(max_total_bytes=10, max_nested_zips=10)
                with self.assertRaises(audit_themes._BudgetExceededError):
                    audit_themes._open_nested(outer, "m1", "nested.zip", [], tiny_budget)

    def test_image_pixel_limit_configured(self):
        if audit_themes.Image is not None:
            self.assertLessEqual(audit_themes.Image.MAX_IMAGE_PIXELS, 4096 * 4096)


if __name__ == "__main__":
    unittest.main()
