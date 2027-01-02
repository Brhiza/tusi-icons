package com.alice.tusi.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridIconAssetStoreTest {
    @Test
    fun buildCdnUrlAppendsRevisionQueryWhenPresent() {
        val key = IconAssetKey("ios6", IconAssetKind.MAIN, "iconbe3df197")
        assertEquals(
            "https://tusi.cc/img/crystal/main/iconbe3df197.png?v=1798534400",
            HybridIconAssetStore.buildCdnUrl("https://tusi.cc/img/", key, 1798534400L),
        )
        assertEquals(
            "https://tusi.cc/img/crystal/main/iconbe3df197.png",
            HybridIconAssetStore.buildCdnUrl("https://tusi.cc/img", key, 0L),
        )
    }

    @Test
    fun resolveRevisionUsesOnlyPerIconTimestampWithoutCatalogFallbackThrash() {
        val catalogSec = HybridIconAssetStore.parseIsoEpochSeconds("2026-12-30T12:51:28.047Z")
        val nextDaySec = HybridIconAssetStore.parseIsoEpochSeconds("2026-12-31T12:51:28.047Z")
        assertTrue(catalogSec > 1_700_000_000L)
        val revs = mapOf("iconbe3df197" to 1798534400L)
        assertEquals(1798534400L, HybridIconAssetStore.resolveRevision("iconbe3df197", revs, catalogSec))
        assertEquals(0L, HybridIconAssetStore.resolveRevision("icon_unknown", revs, catalogSec))
        assertEquals(
            HybridIconAssetStore.diskCacheFileName("icon_unknown", HybridIconAssetStore.resolveRevision("icon_unknown", revs, catalogSec)),
            HybridIconAssetStore.diskCacheFileName("icon_unknown", HybridIconAssetStore.resolveRevision("icon_unknown", revs, nextDaySec)),
        )
        assertEquals(0L, HybridIconAssetStore.parseIsoEpochSeconds("not-a-timestamp"))
    }

    @Test
    fun diskCacheFileNameAndSiblingCleanupMatchVersionsCleanly() {
        val cur = HybridIconAssetStore.diskCacheFileName("iconbe3df197", 1798534400L)
        assertEquals("iconbe3df197_v1798534400.png", cur)
        assertEquals("iconbe3df197.png", HybridIconAssetStore.diskCacheFileName("iconbe3df197", 0L))

        assertTrue(HybridIconAssetStore.isSiblingVersionFile("iconbe3df197.png", "iconbe3df197", cur))
        assertTrue(HybridIconAssetStore.isSiblingVersionFile("iconbe3df197_v1798000000.png", "iconbe3df197", cur))
        assertFalse(HybridIconAssetStore.isSiblingVersionFile(cur, "iconbe3df197", cur))
        assertFalse(HybridIconAssetStore.isSiblingVersionFile("iconbe3df197_alt.png", "iconbe3df197", cur))
        assertFalse(HybridIconAssetStore.isSiblingVersionFile("iconbe3df197_v1798534400.png.tmp", "iconbe3df197", cur))
    }

    @Test
    fun isInstalledApkFreshRejectsOutdatedPackagesOnly() {
        assertFalse(HybridIconAssetStore.isInstalledApkFresh(13L, 14L))
        assertTrue(HybridIconAssetStore.isInstalledApkFresh(14L, 14L))
        assertTrue(HybridIconAssetStore.isInstalledApkFresh(15L, 14L))
        assertTrue(HybridIconAssetStore.isInstalledApkFresh(1L, 0L))
    }

    @Test
    fun rejectsTraversalStyleIdAndUntrustedHostsAndSamplesSkinnyImages() {
        val traversalKey = IconAssetKey("../../files/hub", IconAssetKind.MAIN, "foo")
        assertFalse(HybridIconAssetStore.isSafeAssetKey(traversalKey))
        val badUrl = runCatching {
            HybridIconAssetStore.buildCdnUrl("https://tusi.cc/img", traversalKey, 0L)
        }
        assertTrue(badUrl.isFailure)

        val evilBase = runCatching {
            HybridIconAssetStore.buildCdnUrl(
                "https://evil.example/img",
                IconAssetKey("toast", IconAssetKind.MAIN, "foo"),
                0L,
            )
        }
        assertTrue(evilBase.isFailure)

        // Very tall skinny image must still downsample (OR logic, not AND).
        val skinnySample = SecurityIo.computeSampleSize(outWidth = 200, outHeight = 30_000, maxPx = 160)
        assertTrue("Expected large sampleSize for 200x30000, got $skinnySample", skinnySample >= 64)

        val blockedHosts = listOf(
            "localhost", "localhost.", "127.0.0.1", "127.1", "2130706433", "0x7f000001",
            "100.64.0.1", "10.0.0.1", "192.168.1.1", "169.254.169.254",
            "[::ffff:127.0.0.1]", "[::ffff:7f00:1]", "[::1]", "[fe80::1]", "db.internal",
        )
        for (h in blockedHosts) {
            assertTrue("Expected blocked host: $h", SecurityIo.isBlockedHost(h))
        }
        assertFalse(SecurityIo.isBlockedHost("tusi.cc"))
        assertFalse(SecurityIo.isBlockedHost("download.tusi.cc"))
        assertTrue(SecurityIo.resolveSafeRedirect("https://tusi.cc/a", "https://download.tusi.cc/b", SecurityIo::isTrustedTusiHost) != null)
        assertTrue(SecurityIo.resolveSafeRedirect("https://tusi.cc/a", "https://evil.example/b", SecurityIo::isTrustedTusiHost) == null)
        assertTrue(SecurityIo.resolveSafeRedirect("https://tusi.cc/a", "https://user:pass@tusi.cc/b", SecurityIo::isTrustedTusiHost) == null)
    }
}
