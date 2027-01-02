package com.alice.tusi.catalog

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Shared latency-weighted mirror & CDN router with exponential backoff and half-open probing.
 * Spreads concurrent requests across healthy mirrors/CDNs instead of hammering a single node.
 */
class MirrorRouter {
    data class RouteStats(
        val consecutiveFailures: Int = 0,
        val cooldownUntilMs: Long = 0L,
        val ewmaLatencyMs: Double = DEFAULT_LATENCY_MS,
        val totalSuccesses: Int = 0,
    )

    private val statsMap = ConcurrentHashMap<String, RouteStats>()
    private val spreadCursor = AtomicInteger(0)

    fun statsFor(routeKey: String): RouteStats = statsMap[routeKey] ?: RouteStats()

    fun isCooledDown(routeKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val until = statsMap[routeKey]?.cooldownUntilMs ?: 0L
        return until > nowMs
    }

    fun recordSuccess(routeKey: String, latencyMs: Long) {
        if (routeKey.isBlank()) return
        val sample = latencyMs.toDouble().coerceIn(MIN_LATENCY_MS, MAX_LATENCY_MS)
        statsMap.compute(routeKey) { _, prev ->
            val p = prev ?: RouteStats()
            val nextLatency = if (p.totalSuccesses == 0) {
                sample
            } else {
                0.7 * p.ewmaLatencyMs + 0.3 * sample
            }
            RouteStats(
                consecutiveFailures = 0,
                cooldownUntilMs = 0L,
                ewmaLatencyMs = nextLatency,
                totalSuccesses = p.totalSuccesses + 1,
            )
        }
    }

    fun recordFailure(
        routeKey: String,
        rateLimited: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (routeKey.isBlank()) return
        statsMap.compute(routeKey) { _, prev ->
            val p = prev ?: RouteStats()
            val nextFails = (p.consecutiveFailures + 1).coerceAtLeast(if (rateLimited) 2 else 1)
            val backoff = BACKOFF_MS[(nextFails - 1).coerceIn(0, BACKOFF_MS.lastIndex)]
            p.copy(
                consecutiveFailures = nextFails,
                cooldownUntilMs = nowMs + backoff,
            )
        }
    }

    /**
     * Selects up to [maxAttempts] deduplicated routes:
     * - Healthy nodes are partitioned into fast (within 2.5x of fastest EWMA) and slow groups.
     * - The fast group is rotated per call so concurrent workers spread across all fast nodes.
     * - When all nodes are cooled down, returns only 1 half-open probe with earliest expiry.
     */
    fun <T> selectRoutes(
        candidates: List<T>,
        keyOf: (T) -> String,
        nowMs: Long = System.currentTimeMillis(),
        maxAttempts: Int = 4,
    ): List<T> {
        if (candidates.isEmpty() || maxAttempts <= 0) return emptyList()
        val deduped = ArrayList<T>(candidates.size)
        val seenKeys = HashSet<String>(candidates.size)
        for (item in candidates) {
            val k = keyOf(item)
            if (k.isNotEmpty() && seenKeys.add(k)) {
                deduped.add(item)
            }
        }
        if (deduped.isEmpty()) return emptyList()

        val active = ArrayList<T>(deduped.size)
        val cooled = ArrayList<T>()
        for (item in deduped) {
            val stats = statsFor(keyOf(item))
            if (stats.cooldownUntilMs > nowMs) {
                cooled.add(item)
            } else {
                active.add(item)
            }
        }

        if (active.isEmpty()) {
            val probe = cooled.minByOrNull { statsFor(keyOf(it)).cooldownUntilMs } ?: return emptyList()
            return listOf(probe)
        }

        val fastest = active.minOf { statsFor(keyOf(it)).ewmaLatencyMs }.coerceAtLeast(MIN_LATENCY_MS)
        val fastThreshold = fastest * FAST_GROUP_FACTOR
        val fastGroup = ArrayList<T>(active.size)
        val slowGroup = ArrayList<T>()
        for (item in active) {
            val stats = statsFor(keyOf(item))
            if (stats.totalSuccesses == 0 || stats.ewmaLatencyMs <= fastThreshold) {
                fastGroup.add(item)
            } else {
                slowGroup.add(item)
            }
        }
        slowGroup.sortBy { statsFor(keyOf(it)).ewmaLatencyMs }

        val rotatedFast = if (fastGroup.size > 1) {
            val start = Math.floorMod(spreadCursor.getAndIncrement(), fastGroup.size)
            ArrayList<T>(fastGroup.size).also { out ->
                for (i in fastGroup.indices) {
                    out.add(fastGroup[(start + i) % fastGroup.size])
                }
            }
        } else {
            fastGroup
        }

        val combined = ArrayList<T>(rotatedFast.size + slowGroup.size)
        combined.addAll(rotatedFast)
        combined.addAll(slowGroup)
        return combined.take(maxAttempts)
    }

    /**
     * Full-route health ordering for sequential large downloads where every fallback stays eligible.
     */
    fun <T> orderByHealth(
        candidates: List<T>,
        keyOf: (T) -> String,
        nowMs: Long = System.currentTimeMillis(),
    ): List<T> {
        if (candidates.size <= 1) return candidates
        val active = ArrayList<IndexedValue<T>>(candidates.size)
        val cooled = ArrayList<IndexedValue<T>>()
        for ((idx, item) in candidates.withIndex()) {
            val stats = statsFor(keyOf(item))
            if (stats.cooldownUntilMs > nowMs) {
                cooled.add(IndexedValue(idx, item))
            } else {
                active.add(IndexedValue(idx, item))
            }
        }
        active.sortWith(compareBy({ statsFor(keyOf(it.value)).ewmaLatencyMs }, { it.index }))
        cooled.sortWith(compareBy({ statsFor(keyOf(it.value)).cooldownUntilMs }, { it.index }))
        val out = ArrayList<T>(candidates.size)
        for (item in active) out.add(item.value)
        for (item in cooled) out.add(item.value)
        return out
    }

    companion object {
        private const val MIN_LATENCY_MS = 50.0
        private const val MAX_LATENCY_MS = 15_000.0
        private const val DEFAULT_LATENCY_MS = 400.0
        private const val FAST_GROUP_FACTOR = 2.5

        val JSDELIVR_HOSTS: List<String> = listOf(
            "fastly.jsdelivr.net",
            "cdn.jsdelivr.net",
            "gcore.jsdelivr.net",
        )
        const val DIRECT_RAW_KEY = "github:raw"
        val BACKOFF_MS: LongArray = longArrayOf(5_000L, 15_000L, 45_000L, 120_000L, 300_000L)

        val shared = MirrorRouter()

        fun jsDelivrKey(host: String): String = "jsdelivr:$host"

        fun buildJsDelivrGithubUrl(
            host: String,
            owner: String,
            repo: String,
            ref: String,
            relPath: String,
        ): String = "https://$host/gh/$owner/$repo@$ref/$relPath"
    }
}
