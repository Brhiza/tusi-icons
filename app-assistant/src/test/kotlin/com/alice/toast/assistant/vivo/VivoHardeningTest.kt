package com.alice.toast.assistant.vivo

import com.alice.toast.assistant.itz.ItzEntryClassifier
import com.alice.toast.assistant.privilege.HostInterfaceCandidate
import com.alice.toast.assistant.privilege.pickPreferredHostAddress
import com.alice.toast.assistant.vendor.VendorId
import com.alice.toast.assistant.vendor.safPrefKey
import com.alice.toast.assistant.vendor.sanitizeExportFileName
import iconkit.ThemeArchive
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Date
import java.util.zip.ZipFile

class VivoHardeningTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parsePmListPackagesParsesValidLinesAndSkipsNoise() {
        val output = """
            package:com.tencent.mm
            package:com.BBK.Launcher2
            Error: something weird happened
            package:bad entry with spaces
            com.eg.android.AlipayGphone
            
            package:
        """.trimIndent()
        val parsed = parsePmListPackages(output)
        assertEquals(
            setOf("com.tencent.mm", "com.bbk.launcher2", "com.eg.android.alipaygphone"),
            parsed,
        )
        assertTrue(parsePmListPackages("").isEmpty())
    }

    @Test
    fun writeTextAtomicallyOverwritesWithoutLeavingTempFile() {
        val target = File(tempFolder.root, "backups.json")
        writeTextAtomically(target, "[{\"id\":\"1\"}]")
        assertEquals("[{\"id\":\"1\"}]", target.readText(Charsets.UTF_8))
        assertFalse(File(tempFolder.root, "backups.json.__tmp__").exists())

        writeTextAtomically(target, "[{\"id\":\"2\"}]")
        assertEquals("[{\"id\":\"2\"}]", target.readText(Charsets.UTF_8))
        assertFalse(File(tempFolder.root, "backups.json.__tmp__").exists())
    }

    @Test
    fun pickPreferredHostAddressFiltersVpnAndPrefersWlan() {
        val interfaces = listOf(
            HostInterfaceCandidate(name = "tun0", isUp = true, isLoopback = false, ipv4Addresses = listOf("198.18.0.1")),
            HostInterfaceCandidate(name = "clash0", isUp = true, isLoopback = false, ipv4Addresses = listOf("10.0.0.2")),
            HostInterfaceCandidate(name = "lo", isUp = true, isLoopback = true, ipv4Addresses = listOf("127.0.0.1")),
            HostInterfaceCandidate(name = "rmnet_data0", isUp = true, isLoopback = false, ipv4Addresses = listOf("10.20.30.40")),
            HostInterfaceCandidate(name = "wlan0", isUp = true, isLoopback = false, ipv4Addresses = listOf("192.168.2.50")),
        )
        assertEquals("192.168.2.50", pickPreferredHostAddress(interfaces, fallback = "198.18.0.1"))

        val onlyVpn = listOf(
            HostInterfaceCandidate(name = "utun0", isUp = true, isLoopback = false, ipv4Addresses = listOf("198.18.0.1")),
        )
        assertEquals("127.0.0.1", pickPreferredHostAddress(onlyVpn, fallback = null))
        assertEquals("192.168.1.99", pickPreferredHostAddress(onlyVpn, fallback = "192.168.1.99"))
    }

    @Test
    fun bouncyCastleSelfSignedCertificatePathWorks() {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, SecureRandom())
        val kp = kpg.generateKeyPair()
        val now = System.currentTimeMillis()
        val subject = X500Name("CN=ToastThemeAssistant")
        val builder = JcaX509v3CertificateBuilder(
            subject,
            BigInteger(64, SecureRandom()).abs().add(BigInteger.ONE),
            Date(now - 24L * 60 * 60 * 1000),
            Date(now + 365L * 24 * 60 * 60 * 1000),
            subject,
            kp.public,
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(kp.private)
        val cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))
        assertNotNull(cert)
        assertTrue(cert.encoded.isNotEmpty())
    }

    @Test
    fun shouldRefreshBackupSnapshotDetectsOfficialPlaceholderUpdates() {
        assertTrue(shouldRefreshBackupSnapshot(record = null, remoteCurrentBytes = 1000L))
        val rec = BackupRecord(
            id = "b1",
            remotePath = "/data/bbkcore/theme/.dwd/c/o/m/b/b/k/t/h/e/m/e/T/demo.itz",
            targetFileName = "demo.itz",
            backupFileName = "b1_orig.itz",
            existedBefore = true,
            createdAtMs = 1L,
            originalBytes = 5000L,
            lastDeployedBytes = 9000L,
        )
        assertFalse(shouldRefreshBackupSnapshot(rec, remoteCurrentBytes = 9000L))
        assertFalse(shouldRefreshBackupSnapshot(rec, remoteCurrentBytes = 5000L))
        assertTrue(shouldRefreshBackupSnapshot(rec, remoteCurrentBytes = 6123L))
        assertFalse(shouldRefreshBackupSnapshot(rec.copy(lastDeployedBytes = 0L), remoteCurrentBytes = 6123L))
        assertTrue(shouldRefreshBackupSnapshot(rec.copy(backupFileName = null), remoteCurrentBytes = 9000L))

        val deployedSha = "a".repeat(64)
        val otherSha = "b".repeat(64)
        val origSha = "c".repeat(64)
        val shaRec = rec.copy(lastDeployedSha256 = deployedSha)
        assertFalse(shouldRefreshBackupSnapshot(shaRec, remoteCurrentBytes = 9000L, remoteCurrentSha256 = deployedSha.uppercase()))
        // Same byte length as deployed, but SHA changed -> must refresh snapshot.
        assertTrue(shouldRefreshBackupSnapshot(shaRec, remoteCurrentBytes = 9000L, remoteCurrentSha256 = otherSha))
        // Different byte length & different SHA -> must refresh snapshot.
        assertTrue(shouldRefreshBackupSnapshot(shaRec, remoteCurrentBytes = 6123L, remoteCurrentSha256 = otherSha))
        // Matches originalBytes (distinct from lastDeployedBytes) -> preserve original snapshot.
        assertFalse(shouldRefreshBackupSnapshot(shaRec, remoteCurrentBytes = 5000L, remoteCurrentSha256 = origSha))
        // When originalBytes == lastDeployedBytes and SHA differs -> must refresh.
        val sameSizeRec = shaRec.copy(originalBytes = 9000L, lastDeployedBytes = 9000L)
        assertTrue(shouldRefreshBackupSnapshot(sameSizeRec, remoteCurrentBytes = 9000L, remoteCurrentSha256 = otherSha))
        // Without remote SHA, falls back to byte-size heuristic.
        assertFalse(shouldRefreshBackupSnapshot(shaRec, remoteCurrentBytes = 9000L, remoteCurrentSha256 = null))
        assertTrue(shouldRefreshBackupSnapshot(shaRec, remoteCurrentBytes = 6123L, remoteCurrentSha256 = null))
        // Without stored deployed SHA, falls back to byte-size heuristic.
        assertFalse(shouldRefreshBackupSnapshot(rec, remoteCurrentBytes = 9000L, remoteCurrentSha256 = otherSha))
    }

    @Test
    fun parseDiagnosticsProbeOutputFiltersNonItzAndSortsEntries() {
        val dir = VivoPaths.BBKCORE_DWD_THEME_DIR
        val stdout = """
            __DISPLAY__|OriginOS 6
            __ROM__|16.0
            __OVERSEAS__|no
            __DIR__|$dir|EXISTS
            __DIR__|$dir|WRITABLE
            __FILE__|$dir|1000|200|冰凉的雪夜.itz
            __FILE__|$dir|2000|300|Upper.ITZ
            __FILE__|$dir|3000|400|冰凉的雪夜.itz.__toast_tmp__
            __FILE__|$dir|4000|500|old.bak
            __FILE__|$dir|5000|600|part.tmp
            __FILE__|$dir|6000|700|theme.itz.bak
            __FILE__|$dir|7000|800|theme.itz.tmp
            __FILE__|$dir|8000|900|theme.bak.itz
            __FILE__|$dir|9000|950|theme.tmp.itz
            __FILE__|$dir|1100|960|.hidden.itz
            __FILE__|$dir|1200|970|README.txt
            __FILE__|$dir|1500|300|alpha.itz
        """.trimIndent()
        val parsed = parseDiagnosticsProbeOutput(stdout)
        assertEquals("OriginOS 6", parsed.displayId)
        assertEquals("16.0", parsed.romVersion)
        assertFalse(parsed.isOverseas)
        assertEquals(setOf(dir), parsed.existingDirs)
        assertEquals(setOf(dir), parsed.writableDirs)
        assertEquals(
            listOf("alpha.itz", "Upper.ITZ", "冰凉的雪夜.itz"),
            parsed.dwdEntries.map { it.fileName },
        )
    }

    @Test
    fun parseDiagnosticsProbeOutputHandlesReadableDeniedAndCategoryHints() {
        val bbkDir = VivoPaths.BBKCORE_DWD_THEME_DIR
        val sdcardDir = VivoPaths.SDCARD_DWD_THEME_DIR
        val stdout = """
            __DISPLAY__|OriginOS 4
            __ROM__|14.0
            __OVERSEAS__|no
            __DIR__|$bbkDir|EXISTS
            __DIR__|$bbkDir|DENIED
            __DIR__|$sdcardDir|EXISTS
            __DIR__|$sdcardDir|WRITABLE
            __DIR__|$sdcardDir|READABLE
            __HINT__|OFFICIAL|2
            __HINT__|ICONS|1
        """.trimIndent()
        val parsed = parseDiagnosticsProbeOutput(stdout)
        assertEquals(setOf(bbkDir), parsed.deniedDirs)
        assertEquals(setOf(sdcardDir), parsed.readableDirs)
        assertEquals(2, parsed.officialHintCount)
        assertEquals(1, parsed.iconPackHintCount)

        // Critical OriginOS 4-7 dual-dir case: empty writable sdcard dir must NOT mask denied bbkcore dir.
        val blockedReport = buildDiagnosticReportFromProbe(
            parsed = parsed,
            sdkInt = 34,
            iThemeInstalled = true,
            iThemeVersion = "11.5.5.0",
            checkedWithChannel = "Shizuku",
        )
        assertEquals(bbkDir, blockedReport.activeDwdDir)
        assertTrue(blockedReport.dwdExists)
        assertFalse(blockedReport.dwdReadable)
        assertFalse(blockedReport.dwdWritable)
        assertTrue(blockedReport.dwdAccessDenied)
        assertEquals(PlaceholderStatus.SELINUX_BLOCKED, blockedReport.placeholderStatus)

        // Wrong category only (Root/readable bbkcore dir, no T/ files, but O/ or I/ has .itz)
        val wrongCatParsed = parseDiagnosticsProbeOutput(
            """
            __DISPLAY__|OriginOS 6
            __ROM__|16.0
            __OVERSEAS__|no
            __DIR__|$bbkDir|EXISTS
            __DIR__|$bbkDir|WRITABLE
            __DIR__|$bbkDir|READABLE
            __HINT__|OFFICIAL|1
            __HINT__|ICONS|2
            """.trimIndent(),
        )
        val wrongCatReport = buildDiagnosticReportFromProbe(
            parsed = wrongCatParsed,
            sdkInt = 36,
            iThemeInstalled = true,
            iThemeVersion = "12.0.0.0",
            checkedWithChannel = "Root",
        )
        assertEquals(PlaceholderStatus.WRONG_CATEGORY_ONLY, wrongCatReport.placeholderStatus)
        assertFalse(wrongCatReport.dwdAccessDenied)

        // Probe error takes precedence over empty/blocked state.
        val errorReport = buildDiagnosticReportFromProbe(
            parsed = parsed,
            sdkInt = 34,
            iThemeInstalled = true,
            iThemeVersion = "11.5.5.0",
            checkedWithChannel = "无线调试",
            probeError = "无线调试未连接",
        )
        assertEquals(PlaceholderStatus.PROBE_ERROR, errorReport.placeholderStatus)

        // Ready state when T/ contains valid .itz.
        val readyParsed = parseDiagnosticsProbeOutput(
            """
            __DISPLAY__|OriginOS 6
            __ROM__|16.0
            __OVERSEAS__|no
            __DIR__|$bbkDir|EXISTS
            __DIR__|$bbkDir|WRITABLE
            __DIR__|$bbkDir|READABLE
            __FILE__|$bbkDir|4096|100|冰凉的雪夜.itz
            """.trimIndent(),
        )
        val readyReport = buildDiagnosticReportFromProbe(
            parsed = readyParsed,
            sdkInt = 36,
            iThemeInstalled = true,
            iThemeVersion = "12.0.0.0",
            checkedWithChannel = "Root",
        )
        assertEquals(PlaceholderStatus.READY, readyReport.placeholderStatus)
        assertFalse(readyReport.dwdAccessDenied)

        // Empty state when writable T/ exists with no files and no hint categories.
        val emptyParsed = parseDiagnosticsProbeOutput(
            """
            __DISPLAY__|OriginOS 6
            __ROM__|16.0
            __OVERSEAS__|no
            __DIR__|$bbkDir|EXISTS
            __DIR__|$bbkDir|WRITABLE
            __DIR__|$bbkDir|READABLE
            """.trimIndent(),
        )
        val emptyReport = buildDiagnosticReportFromProbe(
            parsed = emptyParsed,
            sdkInt = 36,
            iThemeInstalled = true,
            iThemeVersion = "12.0.0.0",
            checkedWithChannel = "Root",
        )
        assertEquals(PlaceholderStatus.EMPTY, emptyReport.placeholderStatus)

        val deniedSummary = VivoDiagnostics.formatDiagnosticSummary(
            report = blockedReport,
            appVersion = "0.10.5",
            channelLabel = "Shizuku",
            backupCount = 0,
        )
        assertTrue(deniedSummary.contains("模式：仅导出"))
        assertTrue(deniedSummary.contains("系统限制读写（需 Root）"))
        assertTrue(deniedSummary.contains("其他分类：官方主题 2 / 独立图标 1"))
        assertFalse(deniedSummary.contains("/data/bbkcore/"))
        assertFalse(deniedSummary.contains("/sdcard/"))

        // WorkspaceCapability four-state contract
        val unprobed = VivoDiagnosticReport()
        assertFalse(unprobed.hasProbed)
        assertEquals(WorkspaceCapability.PROBING, unprobed.capability)
        assertFalse(unprobed.canReplacePlaceholder)
        assertFalse(unprobed.isExportOnlyMode)

        assertEquals(WorkspaceCapability.EXPORT_ONLY, blockedReport.capability)
        assertFalse(blockedReport.canReplacePlaceholder)
        assertTrue(blockedReport.isExportOnlyMode)

        assertEquals(WorkspaceCapability.CHANNEL_ERROR, errorReport.capability)
        assertFalse(errorReport.canReplacePlaceholder)
        assertFalse(errorReport.isExportOnlyMode)

        assertEquals(WorkspaceCapability.FULL_REPLACE, readyReport.capability)
        assertTrue(readyReport.canReplacePlaceholder)
        assertEquals(WorkspaceCapability.FULL_REPLACE, emptyReport.capability)
        assertTrue(emptyReport.canReplacePlaceholder)
        assertEquals(WorkspaceCapability.FULL_REPLACE, wrongCatReport.capability)
        assertTrue(wrongCatReport.canReplacePlaceholder)

        val fullSummary = VivoDiagnostics.formatDiagnosticSummary(
            report = readyReport,
            appVersion = "0.10.5",
            channelLabel = "Root",
            backupCount = 1,
        )
        assertTrue(fullSummary.contains("模式：完整替换"))

        val errSummary = VivoDiagnostics.formatDiagnosticSummary(
            report = errorReport,
            appVersion = "0.10.5",
            channelLabel = "无线调试",
            backupCount = 0,
        )
        assertTrue(errSummary.contains("模式：通道异常"))
        assertFalse(errSummary.contains("无线调试未连接"))
    }

    @Test
    fun parseRemoteDigestOutputHandlesSha256FallbackAndMissing() {
        val validSha = "0123456789abcdef".repeat(4)
        val full = parseRemoteDigestOutput("__SIZE__|4096\n__SHA__|$validSha  /path/demo.itz\n")
        assertTrue(full.exists)
        assertEquals(4096L, full.sizeBytes)
        assertEquals(validSha, full.sha256)

        val binaryMode = parseRemoteDigestOutput("__SIZE__|4096\n__SHA__|${validSha.uppercase()} */path/demo.itz\n")
        assertEquals(validSha, binaryMode.sha256)

        val sizeOnly = parseRemoteDigestOutput("__SIZE__| 8192 \n")
        assertTrue(sizeOnly.exists)
        assertEquals(8192L, sizeOnly.sizeBytes)
        assertEquals(null, sizeOnly.sha256)

        val badSha = parseRemoteDigestOutput("__SIZE__|123\n__SHA__|not-a-hash\n")
        assertTrue(badSha.exists)
        assertEquals(123L, badSha.sizeBytes)
        assertEquals(null, badSha.sha256)

        val missing = parseRemoteDigestOutput("__MISSING__\n")
        assertFalse(missing.exists)
        assertEquals(-1L, missing.sizeBytes)

        val plainWc = parseRemoteDigestOutput("2048\n")
        assertTrue(plainWc.exists)
        assertEquals(2048L, plainWc.sizeBytes)
        assertEquals(null, plainWc.sha256)
    }

    @Test
    fun backupRecordsJsonSupportsLegacyAndNewSchemas() {
        val legacyJson = """
            [
              {
                "id": "old1",
                "remotePath": "/data/bbkcore/theme/.dwd/c/o/m/b/b/k/t/h/e/m/e/T/a.itz",
                "targetFileName": "a.itz",
                "backupFileName": "old1_orig.itz",
                "existedBefore": true,
                "createdAtMs": 100,
                "originalBytes": 5000,
                "lastDeployedBytes": 8000
              },
              {
                "id": "oldNull",
                "remotePath": "/data/bbkcore/theme/.dwd/c/o/m/b/b/k/t/h/e/m/e/T/b.itz",
                "targetFileName": "b.itz",
                "backupFileName": null,
                "existedBefore": false,
                "createdAtMs": 200,
                "originalBytes": 0,
                "lastDeployedTitle": null,
                "lastDeployedSha256": null
              }
            ]
        """.trimIndent()
        val legacy = parseBackupRecordsJson(legacyJson)
        assertEquals(2, legacy.size)
        // Sorted descending by createdAtMs
        val newest = legacy[0]
        assertEquals("oldNull", newest.id)
        assertEquals(null, newest.backupFileName)
        assertEquals("", newest.lastDeployedTitle)
        assertEquals(0L, newest.lastDeployedAtMs)
        assertEquals("", newest.lastDeployedSha256)
        val older = legacy[1]
        assertEquals("old1", older.id)
        assertEquals("old1_orig.itz", older.backupFileName)
        assertEquals(8000L, older.lastDeployedBytes)
        assertEquals("", older.lastDeployedTitle)
        assertEquals(0L, older.lastDeployedAtMs)
        assertEquals("", older.lastDeployedSha256)

        val sha = "f".repeat(64)
        val roundTripped = parseBackupRecordsJson(
            encodeBackupRecordsJson(
                listOf(
                    older.copy(
                        lastDeployedTitle = "吐司拟物",
                        lastDeployedAtMs = 9999L,
                        lastDeployedSha256 = sha,
                    ),
                ),
            ),
        )
        assertEquals(1, roundTripped.size)
        assertEquals("吐司拟物", roundTripped[0].lastDeployedTitle)
        assertEquals(9999L, roundTripped[0].lastDeployedAtMs)
        assertEquals(sha, roundTripped[0].lastDeployedSha256)
    }

    @Test
    fun copyStreamWithLimitAndSha256CleansUpOversizedFile() {
        val payload = ByteArray(1024) { (it % 127).toByte() }
        val expectedSha = MessageDigest.getInstance("SHA-256")
            .digest(payload)
            .joinToString("") { "%02x".format(it) }
        val okDest = File(tempFolder.root, "ok.itz")
        val actualSha = copyStreamWithLimitAndSha256(ByteArrayInputStream(payload), okDest, maxBytes = 1024L)
        assertEquals(expectedSha, actualSha)
        assertEquals(1024L, okDest.length())

        val tooBigDest = File(tempFolder.root, "too_big.itz")
        val failed = runCatching {
            copyStreamWithLimitAndSha256(ByteArrayInputStream(payload), tooBigDest, maxBytes = 1023L)
        }
        assertTrue(failed.isFailure)
        assertTrue(failed.exceptionOrNull()?.message?.contains("上限") == true)
        assertFalse(tooBigDest.exists())
    }

    @Test
    fun cleanupStaleTempFilesInDirRemovesOnlyExpiredMatchingFiles() {
        val cacheDir = tempFolder.newFolder("cache_cleanup")
        val nowMs = 1_000_000_000L
        val maxAgeMs = 10 * 60 * 1000L
        val expiredPrefixes = listOf(
            "merged_1.itz",
            "import_2.itz",
            "synth_3.itz",
            "sb-4.tmp",
            "toast-stream-5.tmp",
            "toast-zip-6.tmp",
            "toast-digits-7.tmp",
            "vendor_8.hwt",
        )
        val expiredFiles = expiredPrefixes.map { name ->
            File(cacheDir, name).apply {
                writeText("tmp")
                setLastModified(nowMs - maxAgeMs - 1_000L)
            }
        }
        val recentFile = File(cacheDir, "merged_active.itz").apply {
            writeText("active")
            setLastModified(nowMs - 60_000L)
        }
        val unrelatedOldFile = File(cacheDir, "keep_me.itz").apply {
            writeText("keep")
            setLastModified(nowMs - maxAgeMs - 50_000L)
        }
        val oldDir = File(cacheDir, "merged_dir").apply {
            mkdirs()
            setLastModified(nowMs - maxAgeMs - 50_000L)
        }

        val removed = cleanupStaleTempFilesInDir(cacheDir, maxAgeMs = maxAgeMs, nowMs = nowMs)
        assertEquals(expiredPrefixes.size, removed)
        expiredFiles.forEach { assertFalse("${it.name} should be removed", it.exists()) }
        assertTrue(recentFile.exists())
        assertTrue(unrelatedOldFile.exists())
        assertTrue(oldDir.exists())
    }

    @Test
    fun formatDiagnosticSummaryIncludesCoreFieldsWithoutSensitiveData() {
        val report = VivoDiagnosticReport(
            manufacturer = "vivo",
            model = "V2400A",
            androidVersion = "16",
            sdkInt = 36,
            originOsVersion = "OriginOS 6",
            romVersion = "16.0",
            osProfile = VivoOsProfile.ORIGIN_OS_6,
            iThemeInstalled = true,
            iThemeVersion = "12.0.1.0",
            activeDwdDir = VivoPaths.BBKCORE_DWD_THEME_DIR,
            dwdExists = true,
            dwdWritable = true,
            dwdEntries = listOf(
                RemoteItzEntry("绝密自用主题.itz", sizeBytes = 4096L, modifiedEpochSec = 100L),
            ),
            checkError = "failed at /data/bbkcore/theme/secret.itz 192.168.1.99 SN123456",
            checkedWithChannel = "Shizuku",
        )
        val text = VivoDiagnostics.formatDiagnosticSummary(
            report = report,
            appVersion = "0.7.0",
            channelLabel = "Shizuku",
            backupCount = 2,
        )
        assertTrue(text.contains("0.7.0"))
        assertTrue(text.contains("vivo V2400A"))
        assertTrue(text.contains("16"))
        assertTrue(text.contains("API 36"))
        assertTrue(text.contains("OriginOS 6"))
        assertTrue(text.contains("12.0.1.0"))
        assertTrue(text.contains("Shizuku"))
        assertTrue(text.contains("bbkcore/.../T"))
        assertTrue(text.contains("1 个 .itz"))
        assertTrue(text.contains("2 份"))
        assertTrue(text.contains("异常"))
        assertFalse(text.contains("绝密自用主题"))
        assertFalse(text.contains("/data/bbkcore/"))
        assertFalse(text.contains("/sdcard/"))
        assertFalse(text.contains("192.168.1.99"))
        assertFalse(text.contains("SN123456"))
        assertFalse(text.contains("secret.itz"))

        val customDirSummary = VivoDiagnostics.formatDiagnosticSummary(
            report = report.copy(activeDwdDir = "/data/secret/custom/dir", checkError = null),
            appVersion = "0.7.0",
            channelLabel = "Root",
            backupCount = 0,
        )
        assertFalse(customDirSummary.contains("/data/secret/custom/dir"))
        assertTrue(customDirSummary.contains("自定义 .dwd 目录"))
        assertFalse(customDirSummary.contains("异常"))
    }

    @Test
    fun expandInstalledAliasesPreservesCaseAndMapsVivoCamera() {
        val expanded = ItzEntryClassifier.expandInstalledAliasesPreservingCase(
            setOf("com.android.camera", "com.vivo.video"),
        )
        assertTrue("com.vivo.alphacamera" in expanded)
        assertTrue("com.android.VideoPlayer" in expanded)

        val expandedReverse = ItzEntryClassifier.expandInstalledAliases(setOf("com.vivo.alphacamera"))
        assertTrue("com.android.camera" in expandedReverse)
    }

    @Test
    fun hntLimitMtzUiVersionAndSafFileNamePreOptimizations() {
        assertEquals(96L * 1024 * 1024, ThemeArchive.Format.HNT.maxBytes())
        assertEquals("saf_tree_huawei", safPrefKey(VendorId.HUAWEI))
        assertEquals("toast_v1.hwt", sanitizeExportFileName("吐司 拟物/toast:v1.hwt", "hwt", asciiOnly = true))
        assertEquals("toast_theme.hnt", sanitizeExportFileName("吐司主题", "hnt", asciiOnly = true))
        assertEquals("冰凉的雪夜.itz", sanitizeExportFileName("冰凉的雪夜", "itz", asciiOnly = false))

        val mtzFile = File(tempFolder.root, "hyperos3.mtz")
        val stubRenderer = object : ThemeArchive.Renderer {
            override fun icon(key: String, out: OutputStream) {
                out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
            }
            override fun preview(offset: Int, cols: Int, rows: Int, w: Int, h: Int, png: Boolean, out: OutputStream) {
                out.write(byteArrayOf(1, 2, 3))
            }
        }
        mtzFile.outputStream().use { out ->
            ThemeArchive.write(
                out,
                ThemeArchive.Format.MTZ,
                "Toast Test",
                "Toast Test",
                "Brhiza",
                "1.0.0",
                ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION,
                mapOf("com.tencent.mm" to "icon_mm"),
                stubRenderer,
                tempFolder.root,
                null,
                false,
                false,
                false,
                false,
            )
        }
        ZipFile(mtzFile).use { zip ->
            val xml = zip.getInputStream(zip.getEntry("description.xml")).readBytes().toString(Charsets.UTF_8)
            assertTrue(xml.contains("<miuiAdapterVersion>3.1</miuiAdapterVersion>"))
        }
    }

    @Test
    fun diagnosticsRejectsInjectedProbeLinesAndDisallowedDirs() {
        val bbkDir = VivoPaths.BBKCORE_DWD_THEME_DIR
        val stdout = listOf(
            "__DIR__|/data/local/tmp|EXISTS",
            "__DIR__|/data/local/tmp|WRITABLE",
            "__FILE__|/data/local/tmp|100|100|evil.itz",
            "__FILE__|$bbkDir|100|100|../escape.itz",
            "__FILE__|$bbkDir|100|100|sub/escape.itz",
            "__FILE__|$bbkDir|100|100|bad|name.itz",
            "__FILE__|$bbkDir|100|100|bad\nname.itz",
            "__FILE__|$bbkDir|100|100|a..b.itz",
            "__FILE__|$bbkDir|100|100|tmp.__toast_abc123__.itz",
            "__FILE__|$bbkDir|-5|100|neg.itz",
            "__FILE__|$bbkDir|2048|500|valid.itz",
        ).joinToString("\n")
        val parsed = parseDiagnosticsProbeOutput(stdout)
        assertTrue(parsed.existingDirs.isEmpty())
        assertTrue(parsed.writableDirs.isEmpty())
        assertEquals(listOf("valid.itz"), parsed.dwdEntries.map { it.fileName })

        assertFalse(isValidDwdItzFileName("../a.itz"))
        assertFalse(isValidDwdItzFileName("a/b.itz"))
        assertFalse(isValidDwdItzFileName("a\nb.itz"))
        assertFalse(isValidDwdItzFileName("a|b.itz"))
        assertFalse(isValidDwdItzFileName("a..b.itz"))

        val probeCmd = buildDiagnosticsProbeCommand(
            allDirs = listOf(bbkDir),
            officialHintDirs = VivoPaths.officialHintDirsFor(0),
            iconPackHintDirs = VivoPaths.iconPackHintDirsFor(0),
        )
        assertTrue(probeCmd.contains("basename --"))
        assertTrue(probeCmd.contains("[ ! -L "))
    }

    @Test
    fun multiDirProbeEvaluatesFlagsStrictlyForActiveDir() {
        val bbkDir = VivoPaths.BBKCORE_DWD_THEME_DIR
        val sdcardDir = VivoPaths.SDCARD_DWD_THEME_DIR
        val parsed = parseDiagnosticsProbeOutput(
            """
            __DISPLAY__|OriginOS 6
            __ROM__|16.0
            __OVERSEAS__|no
            __DIR__|$bbkDir|EXISTS
            __DIR__|$bbkDir|DENIED
            __DIR__|$sdcardDir|EXISTS
            __DIR__|$sdcardDir|READABLE
            __DIR__|$sdcardDir|WRITABLE
            __FILE__|$bbkDir|4096|200|简单白.itz
            """.trimIndent(),
        )
        val report = buildDiagnosticReportFromProbe(
            parsed = parsed,
            sdkInt = 36,
            iThemeInstalled = true,
            iThemeVersion = "12.0.0.0",
            checkedWithChannel = "Shizuku",
        )
        assertEquals(bbkDir, report.activeDwdDir)
        assertTrue(report.dwdExists)
        assertFalse(report.dwdReadable)
        assertFalse(report.dwdWritable)
    }

    @Test
    fun vivoPathsValidatesWhitelistAndTruncatesUtf8FileNames() {
        val bbkDir = VivoPaths.BBKCORE_DWD_THEME_DIR
        assertEquals(bbkDir, VivoPaths.validateAllowedDwdDir(bbkDir, userId = 0))
        assertEquals(null, VivoPaths.validateAllowedDwdDir("/data/local/tmp", userId = 0))
        assertEquals(null, VivoPaths.validateAllowedDwdDir("$bbkDir/../../evil", userId = 0))
        assertEquals(bbkDir to "简单白.itz", VivoPaths.validateAllowedDwdRemotePath("$bbkDir/简单白.itz", userId = 0))
        assertEquals(null, VivoPaths.validateAllowedDwdRemotePath("$bbkDir/../evil.itz", userId = 0))
        assertEquals(null, VivoPaths.validateAllowedDwdRemotePath("/arbitrary/dir/简单白.itz", userId = 0))

        val longCjk = "吐".repeat(120)
        val sanitized = VivoPaths.sanitizeItzFileName(longCjk)
        assertTrue(sanitized.endsWith(".itz"))
        assertTrue(sanitized.toByteArray(Charsets.UTF_8).size <= 255)
        assertEquals(sanitized, String(sanitized.toByteArray(Charsets.UTF_8), Charsets.UTF_8))

        val emojiName = "a" + "😀".repeat(80)
        val sanitizedEmoji = VivoPaths.sanitizeItzFileName(emojiName)
        assertTrue(sanitizedEmoji.endsWith(".itz"))
        assertTrue(sanitizedEmoji.toByteArray(Charsets.UTF_8).size <= 255)
        assertFalse(sanitizedEmoji.any { it.isLowSurrogate() && !sanitizedEmoji.contains('\uD83D') })
    }

    @Test
    fun repositoryHardeningGuardsSampleSizeTraversalAndCorruptIndex() {
        assertEquals(1, computeSampleSize(0, 0, 1024))
        assertEquals(1, computeSampleSize(-10, 500, 1024))
        assertTrue(computeSampleSize(Int.MAX_VALUE, Int.MAX_VALUE, 1024) > 1)

        val dir = tempFolder.newFolder("backups_test")
        assertTrue(isSafeBackupFileName("abc123_orig.itz"))
        assertFalse(isSafeBackupFileName("../secret.itz"))
        assertFalse(isSafeBackupFileName("sub/a.itz"))
        assertFalse(isSafeBackupFileName("a\\b.itz"))
        assertFalse(isSafeBackupFileName("a..b.itz"))
        assertFalse(isSafeBackupFileName(" "))
        assertEquals(null, resolveSafeBackupChild(dir, "../escape.itz"))
        assertNotNull(resolveSafeBackupChild(dir, "abc123_orig.itz"))

        val indexFile = File(dir, "backups.json").apply { writeText("{corrupt json") }
        val copy = preserveCorruptBackupsIndex(indexFile)
        assertNotNull(copy)
        assertEquals("{corrupt json", copy!!.readText(Charsets.UTF_8))

        val metaSym = parseRemoteMetaProbe("__SYMLINK__")
        assertTrue(metaSym.isSymlink)
        assertFalse(metaSym.exists)
        val metaOk = parseRemoteMetaProbe("__META__|4096|0640")
        assertTrue(metaOk.exists)
        assertEquals(4096L, metaOk.sizeBytes)
        assertEquals("0640", metaOk.modeOctal)
        assertEquals("644", parseValidOctalMode("not-octal;id"))
    }
}
