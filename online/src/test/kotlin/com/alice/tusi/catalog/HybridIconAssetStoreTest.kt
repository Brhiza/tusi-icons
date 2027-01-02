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

    @Test
    fun buildGithubRawUrlMapsBranchesAndRejectsTraversal() {
        assertEquals(
            "https://raw.githubusercontent.com/Brhiza/tusi-icons/pack/ios6/res/drawable-nodpi/iconbe3df197.png",
            HybridIconAssetStore.buildGithubRawUrl(IconAssetKey("crystal", IconAssetKind.MAIN, "iconbe3df197")),
        )
        assertEquals(
            "https://raw.githubusercontent.com/Brhiza/tusi-icons/pack/toast/res/mipmap-xxhdpi/ic_launcher.png",
            HybridIconAssetStore.buildGithubRawUrl(IconAssetKey("toast", IconAssetKind.MAIN, "toast_self")),
        )
        assertEquals(
            "https://raw.githubusercontent.com/Brhiza/tusi-icons/pack/glass/assets/series/series_bank.png",
            HybridIconAssetStore.buildGithubRawUrl(IconAssetKey("glass", IconAssetKind.SERIES, "series_bank")),
        )
        assertEquals(
            "https://raw.githubusercontent.com/Brhiza/tusi-icons/pack/ios6/assets/smartisan/s_0123456789abcdef0123456789abcdef.png",
            HybridIconAssetStore.buildGithubRawUrl(
                IconAssetKey("crystal", IconAssetKind.ORIGINAL, "s_0123456789abcdef0123456789abcdef"),
            ),
        )
        assertEquals(
            null,
            HybridIconAssetStore.buildGithubRawUrl(IconAssetKey("glass", IconAssetKind.ORIGINAL, "s_0123456789abcdef0123456789abcdef")),
        )
        assertEquals(
            null,
            HybridIconAssetStore.buildGithubRawUrl(IconAssetKey("../toast", IconAssetKind.MAIN, "foo")),
        )
    }

    @Test
    fun partitionMirrorsPinsPreferredAndDemotesCooledDown() {
        val mirrors = listOf(
            "https://gh-proxy.com/",
            "https://gh-proxy.org/",
            "https://cdn.gh-proxy.org/",
            "http://insecure.example/",
        )
        val cooldown = mapOf(
            "https://gh-proxy.com/" to 2_000L,
            "https://gh-proxy.org/" to 500L,
        )
        val (active, cooled) = HybridIconAssetStore.partitionMirrors(
            mirrors = mirrors,
            preferred = "https://cdn.gh-proxy.org/",
            cooldownUntilMs = cooldown,
            nowMs = 1_000L,
        )
        assertEquals(listOf("https://cdn.gh-proxy.org/", "https://gh-proxy.org/"), active)
        assertEquals(listOf("https://gh-proxy.com/"), cooled)
    }

    @Test
    fun buildAssetTargetsCombinesMirrorsAndJsDelivrAndRejectsUnsafeKeys() {
        val targets = HybridIconAssetStore.buildAssetTargets(
            key = IconAssetKey("crystal", IconAssetKind.MAIN, "iconbe3df197"),
            mirrors = listOf("https://gh-proxy.org/", "http://insecure.example/"),
        )
        assertEquals(1 + MirrorRouter.JSDELIVR_HOSTS.size, targets.size)
        assertEquals(
            "https://gh-proxy.org/https://raw.githubusercontent.com/Brhiza/tusi-icons/pack/ios6/res/drawable-nodpi/iconbe3df197.png",
            targets[0].url,
        )
        assertTrue(
            targets.any {
                it.isJsDelivr &&
                    it.url == "https://fastly.jsdelivr.net/gh/Brhiza/tusi-icons@pack/ios6/res/drawable-nodpi/iconbe3df197.png"
            },
        )
        val toastTargets = HybridIconAssetStore.buildAssetTargets(
            key = IconAssetKey("toast", IconAssetKind.MAIN, "toast_self"),
            mirrors = emptyList(),
        )
        assertTrue(
            toastTargets.any {
                it.url == "https://cdn.jsdelivr.net/gh/Brhiza/tusi-icons@pack/toast/res/mipmap-xxhdpi/ic_launcher.png"
            },
        )
        assertTrue(
            HybridIconAssetStore.buildAssetTargets(
                key = IconAssetKey("../bad", IconAssetKind.MAIN, "icon1"),
                mirrors = listOf("https://gh-proxy.org/"),
            ).isEmpty(),
        )
    }

    @Test
    fun buildDynamicAssetTargetsMapsBranchAndRejectsTraversal() {
        val targets = HybridIconAssetStore.buildDynamicAssetTargets(
            styleId = "crystal",
            fileName = "meta.json",
            mirrors = listOf("https://gh-proxy.org/", "http://insecure.example/"),
        )
        assertEquals(1 + MirrorRouter.JSDELIVR_HOSTS.size, targets.size)
        assertEquals(
            "https://gh-proxy.org/https://raw.githubusercontent.com/Brhiza/tusi-icons/pack/ios6/assets/dynamic/meta.json",
            targets[0].url,
        )
        assertTrue(
            targets.any {
                it.isJsDelivr &&
                    it.url == "https://fastly.jsdelivr.net/gh/Brhiza/tusi-icons@pack/ios6/assets/dynamic/meta.json"
            },
        )
        assertTrue(
            HybridIconAssetStore.buildDynamicAssetTargets(
                styleId = "toast",
                fileName = "../secret.png",
                mirrors = listOf("https://gh-proxy.org/"),
            ).isEmpty(),
        )
        assertTrue(
            HybridIconAssetStore.buildDynamicAssetTargets(
                styleId = "../toast",
                fileName = "meta.json",
                mirrors = listOf("https://gh-proxy.org/"),
            ).isEmpty(),
        )
    }
}
