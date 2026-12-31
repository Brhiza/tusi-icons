"""Verify zero drift between canonical tusi-icons sources and present sibling apps."""
from __future__ import annotations

from pathlib import Path
import sys
import unittest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tools"))

import sync_shared


class SharedSyncTest(unittest.TestCase):
    def test_shared_sources_in_sync(self):
        ok, msgs = sync_shared.check_target("all")
        self.assertTrue(
            ok,
            "Shared sources drifted from tusi-icons main; run `./tusi sync-shared`.\n" + "\n".join(msgs),
        )


if __name__ == "__main__":
    unittest.main()
