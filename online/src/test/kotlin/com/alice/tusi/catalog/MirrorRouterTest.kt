package com.alice.tusi.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MirrorRouterTest {
    @Test
    fun selectRoutesSpreadsAcrossHealthyNodesAndDemotesSlowNodes() {
        val router = MirrorRouter()
        val nodes = listOf("m1", "m2", "m3", "m4", "m5")
        val firstChoices = (0 until 5).map {
            router.selectRoutes(nodes, { it }, nowMs = 1_000L, maxAttempts = 4).first()
        }
        assertEquals(nodes, firstChoices)

        router.recordSuccess("m1", latencyMs = 200L)
        router.recordSuccess("m2", latencyMs = 250L)
        router.recordSuccess("m3", latencyMs = 300L)
        router.recordSuccess("m4", latencyMs = 1_500L) // > 2.5x fastest (200ms * 2.5 = 500ms)
        router.recordSuccess("m5", latencyMs = 1_800L)

        val picked = router.selectRoutes(nodes, { it }, nowMs = 2_000L, maxAttempts = 4)
        assertEquals(4, picked.size)
        assertEquals("m4", picked.last())
        assertTrue(picked.take(3).containsAll(listOf("m1", "m2", "m3")))
        assertFalse("m5" in picked)
    }

    @Test
    fun recordFailureAppliesExponentialBackoffHalfOpenProbeAndResetsOnSuccess() {
        val router = MirrorRouter()
        val t0 = 10_000L

        router.recordFailure("a", rateLimited = false, nowMs = t0)
        assertEquals(1, router.statsFor("a").consecutiveFailures)
        assertEquals(t0 + 5_000L, router.statsFor("a").cooldownUntilMs)

        router.recordFailure("a", rateLimited = false, nowMs = t0)
        assertEquals(t0 + 15_000L, router.statsFor("a").cooldownUntilMs)

        router.recordFailure("a", rateLimited = false, nowMs = t0)
        assertEquals(t0 + 45_000L, router.statsFor("a").cooldownUntilMs)

        router.recordFailure("a", rateLimited = false, nowMs = t0)
        assertEquals(t0 + 120_000L, router.statsFor("a").cooldownUntilMs)

        router.recordFailure("a", rateLimited = false, nowMs = t0)
        assertEquals(t0 + 300_000L, router.statsFor("a").cooldownUntilMs)

        // Rate-limit jumps immediately to at least step 2 (15s).
        router.recordFailure("b", rateLimited = true, nowMs = t0)
        assertEquals(2, router.statsFor("b").consecutiveFailures)
        assertEquals(t0 + 15_000L, router.statsFor("b").cooldownUntilMs)

        // When all routes are cooled down, return exactly 1 half-open probe (earliest expiry: "b").
        val probe = router.selectRoutes(listOf("a", "b"), { it }, nowMs = t0 + 1_000L, maxAttempts = 4)
        assertEquals(listOf("b"), probe)

        // Success resets failure counter and cooldown immediately.
        router.recordSuccess("b", latencyMs = 180L)
        assertEquals(0, router.statsFor("b").consecutiveFailures)
        assertEquals(0L, router.statsFor("b").cooldownUntilMs)
        assertFalse(router.isCooledDown("b", t0 + 1_000L))
    }

    @Test
    fun jsDelivrUrlAndTrustedHostAllowlistWork() {
        assertEquals(
            "https://fastly.jsdelivr.net/gh/Brhiza/tusi-icons@pack/toast/res/drawable-nodpi/icon1.png",
            MirrorRouter.buildJsDelivrGithubUrl(
                host = "fastly.jsdelivr.net",
                owner = "Brhiza",
                repo = "tusi-icons",
                ref = "pack/toast",
                relPath = "res/drawable-nodpi/icon1.png",
            ),
        )
        assertTrue(SecurityIo.isTrustedJsDelivrHost("fastly.jsdelivr.net"))
        assertTrue(SecurityIo.isTrustedJsDelivrHost("cdn.jsdelivr.net"))
        assertTrue(SecurityIo.isTrustedJsDelivrHost("gcore.jsdelivr.net"))
        assertFalse(SecurityIo.isTrustedJsDelivrHost("evil.jsdelivr.net"))
        assertFalse(SecurityIo.isTrustedJsDelivrHost("jsdelivr.net.evil.com"))
    }
}
