package com.alice.tusi.updater

import com.alice.tusi.catalog.RemoteArtifactInfo

data class BatchUpdateSnapshot(
    val active: Boolean = false,
    val total: Int = 0,
    val currentIndex: Int = 0,
    val current: RemoteArtifactInfo? = null,
    val pendingIds: Set<String> = emptySet(),
    val awaitingInstall: Boolean = false,
    val succeededCount: Int = 0,
    val skippedCount: Int = 0,
    val failedIds: Set<String> = emptySet(),
)

/**
 * Pure sequential queue state machine for updating multiple offline icon pack APKs one by one
 * (download + verify -> launch system installer -> resume -> advance).
 */
class BatchUpdateQueue {
    private val queue = ArrayDeque<RemoteArtifactInfo>()
    private var total = 0
    private var currentIndex = 0
    private var current: RemoteArtifactInfo? = null
    private var awaitingInstall = false
    private var succeededCount = 0
    private var skippedCount = 0
    private val failedIds = LinkedHashSet<String>()

    fun snapshot(): BatchUpdateSnapshot = BatchUpdateSnapshot(
        active = current != null,
        total = total,
        currentIndex = currentIndex,
        current = current,
        pendingIds = queue.mapTo(LinkedHashSet()) { it.id },
        awaitingInstall = awaitingInstall,
        succeededCount = succeededCount,
        skippedCount = skippedCount,
        failedIds = LinkedHashSet(failedIds),
    )

    fun start(artifacts: List<RemoteArtifactInfo>): RemoteArtifactInfo? {
        queue.clear()
        val seen = HashSet<String>()
        for (art in artifacts) {
            if (seen.add(art.id)) queue.addLast(art)
        }
        total = queue.size
        currentIndex = 0
        current = null
        awaitingInstall = false
        succeededCount = 0
        skippedCount = 0
        failedIds.clear()
        return advanceNext()
    }

    fun markAwaitingInstall() {
        if (current != null) {
            awaitingInstall = true
        }
    }

    fun completeCurrentInstall(installedUpToDate: Boolean): RemoteArtifactInfo? {
        if (current == null) return null
        if (installedUpToDate) succeededCount++ else skippedCount++
        awaitingInstall = false
        return advanceNext()
    }

    fun markCurrentFailedAndAdvance(): RemoteArtifactInfo? {
        val cur = current ?: return null
        failedIds.add(cur.id)
        awaitingInstall = false
        return advanceNext()
    }

    fun cancel() {
        queue.clear()
        current = null
        currentIndex = 0
        awaitingInstall = false
    }

    fun summaryText(): String {
        val parts = mutableListOf<String>()
        if (succeededCount > 0) parts.add("已装 $succeededCount 套")
        if (skippedCount > 0) parts.add("跳过 $skippedCount 套")
        if (failedIds.isNotEmpty()) parts.add("失败 ${failedIds.size} 套")
        return when {
            parts.isEmpty() -> "全部更新已结束"
            skippedCount == 0 && failedIds.isEmpty() -> "全部更新完成（共 $succeededCount 套）"
            else -> "批量更新结束：${parts.joinToString("，")}"
        }
    }

    private fun advanceNext(): RemoteArtifactInfo? {
        val next = queue.removeFirstOrNull()
        current = next
        if (next != null) {
            currentIndex++
        }
        awaitingInstall = false
        return next
    }
}
