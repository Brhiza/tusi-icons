package com.alice.tusi.updater

import com.alice.tusi.catalog.RemoteArtifactInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchUpdateQueueTest {
    private fun pack(id: String, shortName: String = id) = RemoteArtifactInfo(
        id = id,
        name = "吐司$shortName",
        packageName = "com.alice.$id",
        description = "",
        iconUrl = "",
        version = "1.12.18",
        versionCode = 64L,
        fileName = "$id.apk",
        apkSize = 1000L,
        sha256 = "a".repeat(64),
        apkUrl = "https://download.tusi.cc/$id.apk",
        checksumUrl = "",
        fallbackUrl = "https://github.com/Brhiza/tusi-icons/releases/download/toast-v1.12.18/$id.apk",
        releaseUrl = "",
        releaseNotes = "",
        date = "2027-01-01",
        shortName = shortName,
    )

    @Test
    fun startsEmptyWithoutActivating() {
        val q = BatchUpdateQueue()
        assertNull(q.start(emptyList()))
        assertFalse(q.snapshot().active)
        assertEquals("全部更新已结束", q.summaryText())
    }

    @Test
    fun deduplicatesAdvancesTracksCountsAndSummarizes() {
        val q = BatchUpdateQueue()
        val p1 = pack("toast", "拟物")
        val p2 = pack("sugar", "方糖")
        val p3 = pack("voxel", "像素")

        val first = q.start(listOf(p1, p2, p1, p3))
        assertEquals("toast", first?.id)
        var snap = q.snapshot()
        assertTrue(snap.active)
        assertEquals(3, snap.total)
        assertEquals(1, snap.currentIndex)
        assertEquals(setOf("sugar", "voxel"), snap.pendingIds)

        q.markAwaitingInstall()
        assertTrue(q.snapshot().awaitingInstall)

        val second = q.completeCurrentInstall(installedUpToDate = true)
        assertEquals("sugar", second?.id)
        snap = q.snapshot()
        assertEquals(2, snap.currentIndex)
        assertFalse(snap.awaitingInstall)
        assertEquals(1, snap.succeededCount)
        assertEquals(setOf("voxel"), snap.pendingIds)

        // p2 fails -> advances to p3
        val third = q.markCurrentFailedAndAdvance()
        assertEquals("voxel", third?.id)
        assertEquals(setOf("sugar"), q.snapshot().failedIds)

        // p3 skipped by user
        assertNull(q.completeCurrentInstall(installedUpToDate = false))
        assertFalse(q.snapshot().active)
        assertEquals("批量更新结束：已装 1 套，跳过 1 套，失败 1 套", q.summaryText())
    }

    @Test
    fun allSuccessSummaryAndCancelClearQueue() {
        val q = BatchUpdateQueue()
        q.start(listOf(pack("toast"), pack("sugar")))
        q.completeCurrentInstall(true)
        assertNull(q.completeCurrentInstall(true))
        assertEquals("全部更新完成（共 2 套）", q.summaryText())

        q.start(listOf(pack("a"), pack("b"), pack("c")))
        q.cancel()
        val snap = q.snapshot()
        assertFalse(snap.active)
        assertTrue(snap.pendingIds.isEmpty())
        assertFalse(snap.awaitingInstall)
    }
}
