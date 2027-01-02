package com.alice.tusi.updater

import com.alice.tusi.catalog.MirrorSource
import com.alice.tusi.catalog.RemoteArtifactInfo
import com.alice.tusi.provider.ApkInstallProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

class ApkUpdateDownloaderTest {
    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun fakeArtifact(
        sha256: String = "a".repeat(64),
        apkSize: Long = 0L,
        apkUrl: String = "https://download.tusi.cc/apps/tusi-app/android/1.0.5/tusi-app-1.0.5.apk",
        fallbackUrl: String = "https://github.com/Brhiza/tusi-icons/releases/download/tusi-app-v1.0.5/tusi-app-1.0.5.apk",
    ) = RemoteArtifactInfo(
        id = "tusi-app",
        name = "吐司图标",
        packageName = "com.alice.tusi",
        description = "",
        iconUrl = "",
        version = "1.0.5",
        versionCode = 6L,
        fileName = "tusi-app-1.0.5.apk",
        apkSize = apkSize,
        sha256 = sha256,
        apkUrl = apkUrl,
        checksumUrl = "",
        fallbackUrl = fallbackUrl,
        releaseUrl = "",
        releaseNotes = "",
        date = "2027-01-01",
    )

    private fun fakeStream(bytes: ByteArray, contentType: String = "application/octet-stream"): RouteStreamResponse =
        object : RouteStreamResponse {
            override val contentLength: Long = bytes.size.toLong()
            override val contentType: String = contentType
            override val inputStream: InputStream = ByteArrayInputStream(bytes)
            override fun close() = Unit
        }

    @Test
    fun buildCandidateRoutesOrdersMirrorsFiltersUnsafeAndDeduplicates() {
        val mirrors = listOf(
            MirrorSource("GH-Proxy", "https://gh-proxy.com/"),
            MirrorSource("HTTPBad", "http://bad.example/"),
            MirrorSource("PathBad", "https://bad.example/sub/"),
            MirrorSource("Loopback", "https://127.0.0.1/"),
            MirrorSource("LocalDot", "https://localhost./"),
            MirrorSource("MappedV6", "https://[::ffff:127.0.0.1]/"),
            MirrorSource("CGNAT", "https://100.64.0.1/"),
            MirrorSource("NumericIP", "https://2130706433/"),
            MirrorSource("Internal", "https://metadata.google.internal/"),
            MirrorSource("UserInfo", "https://user:pass@gh-proxy.org/"),
            MirrorSource("GH-Proxy-Dup", "https://gh-proxy.com/"),
        )
        val routes = ApkUpdateDownloader.buildCandidateRoutes(fakeArtifact(), mirrors)
        assertEquals(
            listOf(
                "https://gh-proxy.com/https://github.com/Brhiza/tusi-icons/releases/download/tusi-app-v1.0.5/tusi-app-1.0.5.apk",
                "https://download.tusi.cc/apps/tusi-app/android/1.0.5/tusi-app-1.0.5.apk",
                "https://github.com/Brhiza/tusi-icons/releases/download/tusi-app-v1.0.5/tusi-app-1.0.5.apk",
            ),
            routes.map { it.url },
        )
        assertEquals(listOf("GH-Proxy", "吐司加速", "GitHub 直链"), routes.map { it.label })

        val badPrimaryQuery = fakeArtifact(
            apkUrl = "https://download.tusi.cc/apps/tusi-app/android/1.0.5/tusi-app-1.0.5.apk?x=1",
            fallbackUrl = "https://evil.example/a.apk",
        )
        assertTrue(ApkUpdateDownloader.buildCandidateRoutes(badPrimaryQuery, mirrors).isEmpty())

        val badFallback = fakeArtifact(
            apkUrl = "https://evil.example/a.apk",
            fallbackUrl = "https://evil.example/a.apk",
        )
        assertTrue(ApkUpdateDownloader.buildCandidateRoutes(badFallback, mirrors).isEmpty())
    }

    @Test
    fun providerAllowlistPermitsCustomAndShaApksOnly() {
        assertTrue(ApkInstallProvider.isAllowedFileName("custom_pack.apk"))
        assertTrue(ApkInstallProvider.isAllowedFileName("${"a".repeat(64)}.apk"))
        assertTrue(ApkInstallProvider.isAllowedFileName("${"A".repeat(32)}${"0".repeat(32)}.apk"))
        assertFalse(ApkInstallProvider.isAllowedFileName("../custom_pack.apk"))
        assertFalse(ApkInstallProvider.isAllowedFileName("a/b.apk"))
        assertFalse(ApkInstallProvider.isAllowedFileName("random.apk"))
        assertFalse(ApkInstallProvider.isAllowedFileName("${"g".repeat(64)}.apk"))
        assertFalse(ApkInstallProvider.isAllowedFileName("${"a".repeat(64)}.apk.part"))
    }

    @Test
    fun verifyFileChecksZipMagicSizeAndSha256() {
        val dir = Files.createTempDirectory("tusi-apk-verify").toFile()
        try {
            val validBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(64) { it.toByte() }
            val validSha = sha256Hex(validBytes)
            val f = File(dir, "$validSha.apk").apply { writeBytes(validBytes) }

            assertTrue(ApkUpdateDownloader.verifyFileSha256AndZipMagic(f, validSha, validBytes.size.toLong()))
            assertFalse(ApkUpdateDownloader.verifyFileSha256AndZipMagic(f, "0".repeat(64), validBytes.size.toLong()))
            assertFalse(ApkUpdateDownloader.verifyFileSha256AndZipMagic(f, validSha, validBytes.size.toLong() + 1))

            val badMagic = byteArrayOf(0x00, 0x01, 0x02, 0x03) + ByteArray(64)
            val badFile = File(dir, "bad.apk").apply { writeBytes(badMagic) }
            assertFalse(ApkUpdateDownloader.verifyFileSha256AndZipMagic(badFile, sha256Hex(badMagic), badMagic.size.toLong()))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun downloadSwitchesRouteOnHtmlReusesCacheCleansPartAndHonorsCancel() {
        val dir = Files.createTempDirectory("tusi-apk-dl").toFile()
        try {
            val apkBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + "hello-toast-apk".toByteArray()
            val sha = sha256Hex(apkBytes)
            val target = File(dir, "$sha.apk")
            val routes = listOf(
                DownloadRoute("Mirror1", "https://m1.example/a.apk"),
                DownloadRoute("Mirror2", "https://m2.example/a.apk"),
            )
            val requested = mutableListOf<String>()
            val progressSeen = mutableListOf<DownloadProgress>()

            val downloaded = ApkUpdateDownloader.downloadToVerifiedFile(
                targetFile = target,
                expectedSha256 = sha,
                expectedSize = apkBytes.size.toLong(),
                routes = routes,
                cancelled = AtomicBoolean(false),
                openStream = { url ->
                    requested.add(url)
                    if (url.contains("m1.example")) fakeStream("<html>blocked</html>".toByteArray(), "text/html")
                    else fakeStream(apkBytes)
                },
                onProgress = { progressSeen.add(it) },
            )
            assertEquals(target, downloaded)
            assertEquals(listOf("https://m1.example/a.apk", "https://m2.example/a.apk"), requested)
            assertEquals(100, progressSeen.last().percent)
            assertEquals("Mirror2", progressSeen.last().routeLabel)
            assertFalse(File(dir, "$sha.apk.part").exists())

            // Cache hit does not open network stream
            var secondCalls = 0
            ApkUpdateDownloader.downloadToVerifiedFile(
                targetFile = target,
                expectedSha256 = sha,
                expectedSize = apkBytes.size.toLong(),
                routes = routes,
                cancelled = AtomicBoolean(false),
                openStream = {
                    secondCalls++
                    error("should reuse verified cache")
                },
                onProgress = { progressSeen.add(it) },
            )
            assertEquals(0, secondCalls)
            assertEquals("本地缓存", progressSeen.last().routeLabel)

            // Bad SHA cleans up .part
            val badTarget = File(dir, "${"b".repeat(64)}.apk")
            val failed = runCatching {
                ApkUpdateDownloader.downloadToVerifiedFile(
                    targetFile = badTarget,
                    expectedSha256 = "b".repeat(64),
                    expectedSize = apkBytes.size.toLong(),
                    routes = listOf(routes[1]),
                    cancelled = AtomicBoolean(false),
                    openStream = { fakeStream(apkBytes) },
                    onProgress = {},
                )
            }
            assertTrue(failed.isFailure)
            assertFalse(badTarget.exists())
            assertFalse(File(dir, "${"b".repeat(64)}.apk.part").exists())

            // Pre-cancelled aborts cleanly
            val cancelledTarget = File(dir, "${"c".repeat(64)}.apk")
            val cancelRes = runCatching {
                ApkUpdateDownloader.downloadToVerifiedFile(
                    targetFile = cancelledTarget,
                    expectedSha256 = "c".repeat(64),
                    expectedSize = apkBytes.size.toLong(),
                    routes = routes,
                    cancelled = AtomicBoolean(true),
                    openStream = { error("must not open") },
                    onProgress = {},
                )
            }
            assertTrue(cancelRes.exceptionOrNull() is CancellationException)
        } finally {
            dir.deleteRecursively()
        }
    }
}
