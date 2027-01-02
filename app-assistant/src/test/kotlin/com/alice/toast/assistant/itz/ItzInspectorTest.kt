package com.alice.toast.assistant.itz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ItzInspectorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun inspectValidItz320() {
        val file = createZip("toast_320.itz") {
            put(
                "description.xml",
                """<theme><id>t1</id><title>吐司拟物</title><author>Alice</author><version>1.2.0</version></theme>""".toByteArray(),
            )
            put("icons/com.tencent.mm.png", fakePng(320, 320, withNpTc = false))
            put("icons/com.eg.android.AlipayGphone.png", fakePng(320, 320, withNpTc = false))
            put("launcher/iconsize.xml", "<iconsize/>".toByteArray())
            put("wallpaper/default_wallpaper.jpg", byteArrayOf(1, 2, 3))
            put("preview/preview_launcher_0.jpg", byteArrayOf(4, 5, 6))
        }

        val report = ItzInspector.inspect(file)
        assertFalse(report.hasFatalError)
        assertEquals("吐司拟物", report.displayTitle)
        assertEquals("Alice", report.meta.author)
        assertEquals("1.2.0", report.meta.version)
        assertEquals(2, report.iconCount)
        assertEquals(320, report.iconSizePx)
        assertEquals("320 px", report.sizeSpecLabel)
        assertTrue(report.hasLauncher)
        assertTrue(report.hasWallpaper)
        assertFalse(report.hasFonts)
        assertTrue(report.npTcViolations.isEmpty())
        assertEquals(listOf("preview/preview_launcher_0.jpg"), report.previewEntries)
        assertTrue(ItzModule.ICONS in report.modules)
        assertTrue(ItzModule.HOME_WALLPAPER in report.modules)
        assertFalse(ItzModule.LOCK_WALLPAPER in report.modules)
        assertFalse(report.isFullTheme)
    }

    @Test
    fun inspectSplitsHomeAndLockWallpaperAndDetectsStyleDarkAndStatusBar() {
        val nestedSysUi = createNestedZipBytes(
            mapOf(
                "res/drawable-xxhdpi/vivo_battery_100.png" to fakePng(32, 32, withNpTc = false),
                "theme_values.xml" to "<vivo_theme_values><dimen name=\"vivo_status_bar_icon_size\">20dp</dimen></vivo_theme_values>".toByteArray(),
            ),
        )
        val file = createZip("v050_features.itz") {
            put("description.xml", "<theme><title>V050</title></theme>".toByteArray())
            put("icons/com.tencent.mm.png", fakePng(320, 320, withNpTc = false))
            put("icons/dark/com.tencent.mm.png", fakePng(320, 320, withNpTc = false))
            put("style/1/icons/com.tencent.mm.png", fakePng(320, 320, withNpTc = false))
            put("style/1/icons/com.eg.android.AlipayGphone.png", fakePng(320, 320, withNpTc = false))
            put("launcher/clone_flag_1.png", fakePng(64, 64, withNpTc = false))
            put("wallpaper/default_lock_wallpaper.jpg", byteArrayOf(1, 2, 3))
            put("com.android.systemui", nestedSysUi)
        }

        val report = ItzInspector.inspect(file)
        assertFalse(report.hasFatalError)
        // Deduplicated static icon count: mm + dark/mm + AlipayGphone (duplicate style/1/icons/mm ignored)
        assertEquals(3, report.iconCount)
        assertTrue(report.hasWallpaper)
        assertTrue(ItzModule.LOCK_WALLPAPER in report.modules)
        assertFalse(ItzModule.HOME_WALLPAPER in report.modules)
        assertTrue(report.hasStatusBarIcons)
        assertTrue(ItzModule.STATUS_BAR in report.modules)
        assertTrue(report.hasDarkIcons)
        assertTrue(report.hasStyleIcons)
        assertTrue(report.issues.any { it.message.contains("style/1/icons/") })
        assertEquals(ItzModule.ICONS, ItzEntryClassifier.classify("launcher/clone_flag_1.png").module)
    }

    @Test
    fun inspectLockWallpaperOnlySetsHasWallpaperTrue() {
        val file = createZip("lock_only.itz") {
            put("description.xml", "<theme><title>锁屏壁纸</title></theme>".toByteArray())
            put("wallpaper/default_lock_wallpaper.png", byteArrayOf(9))
        }
        val report = ItzInspector.inspect(file)
        assertTrue(report.hasWallpaper)
        assertTrue(ItzModule.LOCK_WALLPAPER in report.modules)
        assertFalse(ItzModule.HOME_WALLPAPER in report.modules)
    }

    @Test
    fun inspectPureIconPackWithPreviewDoesNotReportHomeWallpaper() {
        val file = createZip("icons_with_preview.itz") {
            put("description.xml", "<theme><title>纯图标包</title></theme>".toByteArray())
            put("icons/com.tencent.mm.png", fakePng(320, 320, withNpTc = false))
            put("preview/preview_launcher_0.jpg", byteArrayOf(1, 2, 3))
            put("thumb/thumb_0.jpg", byteArrayOf(4, 5))
            put("thumbnail.png", byteArrayOf(6, 7))
        }
        val report = ItzInspector.inspect(file)
        assertFalse(report.hasWallpaper)
        assertFalse(ItzModule.HOME_WALLPAPER in report.modules)
        assertFalse(ItzModule.LOCK_WALLPAPER in report.modules)
        assertEquals(ItzEntryCategory.PREVIEW, ItzEntryClassifier.classify("preview/preview_launcher_0.jpg").category)
        assertEquals(ItzEntryCategory.PREVIEW, ItzEntryClassifier.classify("thumb/thumb_0.jpg").category)
        assertEquals(ItzEntryCategory.PREVIEW, ItzEntryClassifier.classify("thumbnail.png").category)
    }

    @Test
    fun inspectOver2000IconsAddsInfoIssue() {
        val png = fakePng(320, 320, withNpTc = false)
        val file = createZip("many_icons.itz") {
            put("description.xml", "<theme><title>大包</title></theme>".toByteArray())
            for (i in 1..2005) {
                put("icons/com.example.app$i.png", png)
            }
        }
        val report = ItzInspector.inspect(file)
        assertEquals(2005, report.iconCount)
        assertTrue(report.issues.any {
            it.severity == ItzIssueSeverity.INFO && it.message.contains("超过 2000 枚图标")
        })
    }

    @Test
    fun inspectDetectsNestedNinePatchNpTcInSystemUiAndLauncher() {
        val sysUi = createNestedZipBytes(
            mapOf(
                "res/drawable-xxhdpi/qs_bg.9.png" to fakePng(32, 32, withNpTc = true),
                "res/drawable-xxhdpi/ok.9.png" to fakePng(32, 32, withNpTc = false),
            ),
        )
        val launcher = createNestedZipBytes(
            mapOf("res/drawable-xxhdpi/folder.9.png" to fakePng(32, 32, withNpTc = true)),
        )
        val file = createZip("nested_nptc.itz") {
            put("description.xml", "<theme><title>嵌套点九</title></theme>".toByteArray())
            put("com.android.systemui", sysUi)
            put("com.bbk.launcher2", launcher)
        }
        val report = ItzInspector.inspect(file)
        assertFalse(report.hasFatalError)
        assertEquals(
            listOf(
                "com.android.systemui/res/drawable-xxhdpi/qs_bg.9.png",
                "com.bbk.launcher2/res/drawable-xxhdpi/folder.9.png",
            ),
            report.npTcViolations,
        )
        assertTrue(report.issues.any { it.severity == ItzIssueSeverity.WARNING && it.message.contains("npTc") })
    }

    @Test
    fun inspectValidatesLauncherIconSizeXml() {
        val mismatch = createZip("iconsize_mismatch.itz") {
            put("description.xml", "<theme><title>宽高不一</title></theme>".toByteArray())
            put("launcher/iconsize.xml", "<iconsize><width>180</width><height>160</height></iconsize>".toByteArray())
        }
        val rMismatch = ItzInspector.inspect(mismatch)
        assertTrue(rMismatch.issues.any { it.severity == ItzIssueSeverity.WARNING && it.message.contains("图标宽高不一致或无效") })

        val nonPositive = createZip("iconsize_zero.itz") {
            put("description.xml", "<theme><title>非正数</title></theme>".toByteArray())
            put("launcher/iconsize.xml", "<iconsize><width>0</width><height>0</height></iconsize>".toByteArray())
        }
        val rZero = ItzInspector.inspect(nonPositive)
        assertTrue(rZero.issues.any { it.severity == ItzIssueSeverity.WARNING && it.message.contains("图标宽高不一致或无效") })

        val valid = createZip("iconsize_valid.itz") {
            put("description.xml", "<theme><title>正常</title></theme>".toByteArray())
            put("launcher/iconsize.xml", "<iconsize><width>168</width><height>168</height></iconsize>".toByteArray())
        }
        val rValid = ItzInspector.inspect(valid)
        assertFalse(rValid.issues.any { it.message.contains("图标宽高不一致或无效") })
    }

    @Test
    fun inspectWarnsCaseInsensitiveDuplicatesAndRejectsCorruptOrEncryptedZip() {
        val dupFile = tempFolder.newFile("dup_case.itz")
        ZipOutputStream(FileOutputStream(dupFile)).use { zos ->
            fun put(name: String, data: ByteArray) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
            put("description.xml", "<theme><title>重名</title></theme>".toByteArray())
            put("icons/com.tencent.mm.png", fakePng(320, 320, withNpTc = false))
            put("ICONS/Com.Tencent.MM.PNG", fakePng(320, 320, withNpTc = false))
        }
        val rDup = ItzInspector.inspect(dupFile)
        assertTrue(rDup.issues.any { it.severity == ItzIssueSeverity.WARNING && it.message.contains("忽略大小写重复") })

        val corruptFile = tempFolder.newFile("corrupt.itz").apply { writeBytes(byteArrayOf(0x01, 0x02, 0x03)) }
        val rCorrupt = ItzInspector.inspect(corruptFile)
        assertTrue(rCorrupt.hasFatalError)
        assertTrue(rCorrupt.issues.any { it.message.contains("压缩包损坏") })

        val encryptedFile = createEncryptedFlagZip("encrypted.itz", "secret.txt", "locked".toByteArray())
        val rEncrypted = ItzInspector.inspect(encryptedFile)
        assertTrue(rEncrypted.hasFatalError)
        assertTrue(rEncrypted.issues.any { it.message.contains("加密条目") })
    }

    @Test
    fun inspectStripsUtf8BomAndClassifiesLegacyPathsAndStyle1Launcher() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val file = createZip("bom_legacy.itz") {
            put("description.xml", bom + "<theme><title>BOM主题</title><author>Tester</author></theme>".toByteArray(Charsets.UTF_8))
            put("style/1/launcher/iconsize.xml", bom + "<iconsize><width>180</width><height>160</height></iconsize>".toByteArray(Charsets.UTF_8))
            put("com.android.keyguard/main.xml", "<k/>".toByteArray())
            put("lock_screen/cfg.xml", "<l/>".toByteArray())
            put("wallpapers/default_lock_wallpaper.png", byteArrayOf(1))
            put("wallpapers/other.jpg", byteArrayOf(2))
            put("font/test.ttf", byteArrayOf(3))
        }
        val report = ItzInspector.inspect(file)
        assertFalse(report.hasFatalError)
        assertEquals("BOM主题", report.displayTitle)
        assertEquals("Tester", report.meta.author)
        assertTrue(report.hasLauncher)
        assertTrue(report.hasWallpaper)
        assertTrue(report.hasFonts)
        assertTrue(ItzModule.ICONS in report.modules)
        assertTrue(ItzModule.LOCKSCREEN in report.modules)
        assertTrue(ItzModule.HOME_WALLPAPER in report.modules)
        assertTrue(ItzModule.LOCK_WALLPAPER in report.modules)
        assertTrue(ItzModule.FONTS in report.modules)
        assertTrue(report.issues.any { it.severity == ItzIssueSeverity.WARNING && it.message.contains("图标宽高不一致或无效") })
    }

    @Test
    fun inspectParsesStandaloneIconPackAndRejectsCorruptOrUnsafeIconsZip() {
        val validIconsZip = createNestedZipBytes(
            mapOf(
                "icons/com.tencent.mm.png" to fakePng(320, 320, withNpTc = false),
                "icons/dark/com.tencent.mm.png" to fakePng(320, 320, withNpTc = false),
                "style/1/icons/com.eg.android.AlipayGphone.png" to fakePng(320, 320, withNpTc = false),
                "launcher/iconsize.xml" to "<iconsize><width>180</width><height>160</height></iconsize>".toByteArray(),
                "res/drawable-xxhdpi/bad.9.png" to fakePng(32, 32, withNpTc = true),
            ),
        )
        val pack = createZip("standalone_icon_pack.itz") {
            put("description.xml", "<theme><id>1800001</id><title>独立图标</title></theme>".toByteArray())
            put("icons/com.tencent.mm.png", fakePng(320, 320, withNpTc = false))
            put("themeicon/icons.zip", validIconsZip)
        }
        val report = ItzInspector.inspect(pack)
        assertFalse(report.hasFatalError)
        assertTrue(report.isStandaloneIconPack)
        // Deduplicated static count: mm + dark/mm + AlipayGphone
        assertEquals(3, report.iconCount)
        assertEquals(320, report.iconSizePx)
        assertTrue(report.hasDarkIcons)
        assertTrue(report.hasStyleIcons)
        assertTrue(report.hasLauncher)
        assertTrue(ItzModule.ICONS in report.modules)
        assertTrue(report.issues.any {
            it.severity == ItzIssueSeverity.INFO && it.message.contains("themeicon/icons.zip")
        })
        assertTrue(report.issues.any {
            it.severity == ItzIssueSeverity.WARNING && it.message.contains("图标宽高不一致或无效")
        })
        assertTrue(report.npTcViolations.contains("themeicon/icons.zip/res/drawable-xxhdpi/bad.9.png"))

        val corruptPack = createZip("corrupt_icons_zip.itz") {
            put("description.xml", "<theme><id>1800002</id><title>损坏图标包</title></theme>".toByteArray())
            put("themeicon/icons.zip", byteArrayOf(1, 2, 3, 4))
        }
        val corruptReport = ItzInspector.inspect(corruptPack)
        assertTrue(corruptReport.hasFatalError)
        assertTrue(corruptReport.issues.any { it.message.contains("themeicon/icons.zip") })

        val unsafeIconsZip = createNestedZipBytes(mapOf("../escape.png" to byteArrayOf(1)))
        val unsafePack = createZip("unsafe_icons_zip.itz") {
            put("description.xml", "<theme><id>1800003</id><title>越界图标包</title></theme>".toByteArray())
            put("themeicon/icons.zip", unsafeIconsZip)
        }
        val unsafeReport = ItzInspector.inspect(unsafePack)
        assertTrue(unsafeReport.hasFatalError)
        assertTrue(unsafeReport.issues.any { it.message.contains("不安全路径") })
    }

    private fun createEncryptedFlagZip(fileName: String, entryName: String, payload: ByteArray): File {
        val file = tempFolder.newFile(fileName)
        val nameBytes = entryName.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        fun putU16(v: Int) = out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array())
        fun putU32(v: Int) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())

        // Local file header with GPBF bit 0 (encrypted) set
        putU32(0x04034B50)
        putU16(20)
        putU16(0x0001)
        putU16(0)
        putU16(0)
        putU16(0)
        putU32(0)
        putU32(payload.size)
        putU32(payload.size)
        putU16(nameBytes.size)
        putU16(0)
        out.write(nameBytes)
        out.write(payload)

        val cdOffset = out.size()
        // Central directory header with GPBF bit 0 set
        putU32(0x02014B50)
        putU16(0x0014)
        putU16(20)
        putU16(0x0001)
        putU16(0)
        putU16(0)
        putU16(0)
        putU32(0)
        putU32(payload.size)
        putU32(payload.size)
        putU16(nameBytes.size)
        putU16(0)
        putU16(0)
        putU16(0)
        putU16(0)
        putU32(0x20)
        putU32(0)
        out.write(nameBytes)

        val cdSize = out.size() - cdOffset
        putU32(0x06054B50)
        putU16(0)
        putU16(0)
        putU16(1)
        putU16(1)
        putU32(cdSize)
        putU32(cdOffset)
        putU16(0)

        file.writeBytes(out.toByteArray())
        return file
    }

    @Test
    fun inspectDetectsFullThemeModulesAndDynamicIcons() {
        val file = createZip("full_theme.itz") {
            put("description.xml", "<theme><title>完整主题</title></theme>".toByteArray())
            put("icons/com.bbk.calendar.png", fakePng(320, 320, withNpTc = false))
            put("icons/dynamic_icon/com.bbk.calendar/1.png", fakePng(320, 320, withNpTc = false))
            put("wallpaper/default_wallpaper.jpg", byteArrayOf(1))
            put("lockscreen", byteArrayOf(2))
            put("com.android.systemui", byteArrayOf(3))
            put("vivo", byteArrayOf(4))
            put("com.bbk.launcher2", byteArrayOf(5))
            put("fonts/custom.ttf", byteArrayOf(6))
        }

        val report = ItzInspector.inspect(file)
        assertFalse(report.hasFatalError)
        assertEquals(1, report.iconCount)
        assertTrue(report.hasDynamicIcons)
        assertTrue(report.hasLockscreen)
        assertTrue(report.hasSystemModules)
        assertTrue(report.isFullTheme)
        assertFalse(report.hasStatusBarIcons)
        assertEquals(
            setOf(
                ItzModule.ICONS,
                ItzModule.HOME_WALLPAPER,
                ItzModule.LOCKSCREEN,
                ItzModule.LAUNCHER,
                ItzModule.SYSTEM_UI,
                ItzModule.FONTS,
            ),
            report.modules,
        )
    }

    @Test
    fun inspectFullThemeWithoutIconsDoesNotWarnMissingIcons() {
        val file = createZip("system_only.itz") {
            put("description.xml", "<theme><title>系统皮肤</title></theme>".toByteArray())
            put("lockscreen", byteArrayOf(1))
            put("com.android.systemui", byteArrayOf(2))
        }

        val report = ItzInspector.inspect(file)
        assertFalse(report.hasFatalError)
        assertTrue(report.isFullTheme)
        assertFalse(report.issues.any { it.message.contains("未检测到 icons/") })
    }

    @Test
    fun inspectDetects192CompatAndBinaryNpTcWarning() {
        val file = createZip("compat.itz") {
            put("description.xml", "<theme><title>兼容版</title></theme>".toByteArray())
            put("icons/a.png", fakePng(192, 192, withNpTc = false))
            put("vivo/dialog.9.png", fakePng(64, 64, withNpTc = true))
        }

        val report = ItzInspector.inspect(file)
        assertFalse(report.hasFatalError)
        assertEquals(192, report.iconSizePx)
        assertEquals("192 px 兼容", report.sizeSpecLabel)
        assertEquals(listOf("vivo/dialog.9.png"), report.npTcViolations)
        assertTrue(report.issues.any { it.severity == ItzIssueSeverity.WARNING && it.message.contains("npTc") })
    }

    @Test
    fun inspectLargePngAndLocalizedDescriptionXml() {
        val largePng = fakePng(320, 320, withNpTc = false, paddingBytes = 12_000)
        val xml = """
            <?xml version='1.0' encoding='utf-8'?>
            <theme>
              <id>998188883</id>
              <edition>7</edition>
              <version>1.0.0</version>
              <titles>
                <title locale="en_US">Toast Icons 1.0.0</title>
                <title locale="zh_CN">吐司测试</title>
              </titles>
              <authors>
                <author locale="en_US">AliceEN</author>
                <author locale="zh_CN">Alice</author>
              </authors>
            </theme>
        """.trimIndent()
        val file = createZip("localized_large.itz") {
            put("description.xml", xml.toByteArray(Charsets.UTF_8))
            put("icons/com.android.BBKClock.png", largePng)
        }

        val report = ItzInspector.inspect(file)
        assertFalse(report.hasFatalError)
        assertEquals("吐司测试", report.displayTitle)
        assertEquals("Alice", report.meta.author)
        assertEquals("1.0.0", report.meta.version)
        assertEquals(320, report.iconSizePx)
        assertEquals("320 px", report.sizeSpecLabel)
    }

    @Test
    fun inspectRejectsZipSlipPath() {
        val file = createZip("evil.itz") {
            put("../escape.txt", "boom".toByteArray())
        }
        val report = ItzInspector.inspect(file)
        assertTrue(report.hasFatalError)
        assertTrue(report.issues.any { it.message.contains("不安全路径") })
    }

    @Test
    fun extractPreviewEnforcesStreamingByteCapAndCleansUp() {
        val payload = ByteArray(4096) { 0x42 }
        val file = createZip("large_preview.itz") {
            put("preview/preview_launcher_0.jpg", payload)
        }
        val out = File(tempFolder.root, "preview_out.jpg")
        val ok = ItzInspector.extractPreview(file, "preview/preview_launcher_0.jpg", out, maxBytes = 1024L)
        assertFalse(ok)
        assertFalse(out.exists())

        val okWithinCap = ItzInspector.extractPreview(file, "preview/preview_launcher_0.jpg", out, maxBytes = 8192L)
        assertTrue(okWithinCap)
        assertEquals(payload.size.toLong(), out.length())
    }

    @Test
    fun checkCentralDirectorySecurityRejectsForgedEocdCommentAndZip64() {
        val encrypted = createEncryptedFlagZip("forged_comment.itz", "a.txt", "data".toByteArray())
        val raw = encrypted.readBytes()
        // Append a fake valid-looking unencrypted EOCD sequence inside the real EOCD comment.
        val fakeEocd = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0x06054B50)
            putShort(0)
            putShort(0)
            putShort(1)
            putShort(1)
            putInt(46)
            putInt(0)
            putShort(0)
        }.array()
        // Case 1: fake EOCD at the very end of the real EOCD comment fails closed (invalid CD at offset 0).
        val commentWithTrailing = fakeEocd + byteArrayOf(0x41)
        val rawEndFake = raw.copyOf()
        ByteBuffer.wrap(rawEndFake, rawEndFake.size - 2, 2).order(ByteOrder.LITTLE_ENDIAN).putShort(fakeEocd.size.toShort())
        val forgedEnd = tempFolder.newFile("forged_eocd_end.itz").apply { writeBytes(rawEndFake + fakeEocd) }
        val endErr = ItzInspector.checkCentralDirectorySecurity(forgedEnd)
        assertTrue("Expected fail-closed rejection on forged trailing EOCD, got: $endErr", endErr != null)

        // Case 2: fake EOCD embedded inside comment (followed by 1 byte so commentLen != remaining) is skipped,
        // so the real EOCD is inspected and encryption is detected.
        val rawEmbeddedFake = raw.copyOf()
        ByteBuffer.wrap(rawEmbeddedFake, rawEmbeddedFake.size - 2, 2).order(ByteOrder.LITTLE_ENDIAN).putShort(commentWithTrailing.size.toShort())
        val forged = tempFolder.newFile("forged_eocd.itz").apply { writeBytes(rawEmbeddedFake + commentWithTrailing) }
        val err = ItzInspector.checkCentralDirectorySecurity(forged)
        assertTrue("Expected encryption detection despite forged EOCD comment, got: $err", err != null && err.contains("加密条目"))

        // ZIP64 marker EOCD must fail closed.
        val zip64 = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0x06054B50)
            putShort(0)
            putShort(0)
            putShort(0xFFFF.toShort())
            putShort(0xFFFF.toShort())
            putInt(-1)
            putInt(-1)
            putShort(0)
        }.array()
        val zip64File = tempFolder.newFile("zip64.itz").apply { writeBytes(zip64) }
        val z64Err = ItzInspector.checkCentralDirectorySecurity(zip64File)
        assertTrue("Expected ZIP64 rejection, got: $z64Err", z64Err != null && z64Err.contains("ZIP64"))
    }

    @Test
    fun isSafeZipPathRejectsDriveWithNewlineAndDuplicatesOnlyParseOnce() {
        assertFalse(ItzInspector.isSafeZipPath("C:\nevil.png"))
        assertFalse(ItzInspector.isSafeZipPath("c:/evil.png"))
        assertFalse(ItzInspector.isSafeZipPath("foo\rbar.png"))
        assertFalse(ItzInspector.isSafeZipPath("../escape.png"))
        assertFalse(ItzInspector.isSafeZipPath("/abs.png"))
        assertTrue(ItzInspector.isSafeZipPath("icons/com.tencent.mm.png"))

        val iconsZip = createNestedZipBytes(mapOf("icons/com.tencent.mm.png" to fakePng(240, 240, withNpTc = false)))
        val dupIconsPack = tempFolder.newFile("dup_icons_zip.itz")
        ZipOutputStream(FileOutputStream(dupIconsPack)).use { zos ->
            zos.putNextEntry(ZipEntry("description.xml"))
            zos.write("<theme><title>Dup</title></theme>".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("themeicon/icons.zip"))
            zos.write(iconsZip)
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("THEMEICON/ICONS.ZIP"))
            zos.write(iconsZip)
            zos.closeEntry()
        }
        val report = ItzInspector.inspect(dupIconsPack)
        assertFalse(report.hasFatalError)
        assertTrue(report.issues.any { it.message.contains("重复的 themeicon/icons.zip") })
    }

    @Test
    fun inspectFailsOnOversizedNestedSystemUiInsteadOfSwallowing() {
        val out = tempFolder.newFile("oversized_nested.itz")
        ZipOutputStream(FileOutputStream(out)).use { zos ->
            zos.putNextEntry(ZipEntry("description.xml"))
            zos.write("<theme><title>HugeNested</title></theme>".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("com.android.systemui"))
            val zeros = ByteArray(1024 * 1024)
            repeat(65) { zos.write(zeros) }
            zos.closeEntry()
        }
        val report = ItzInspector.inspect(out)
        assertTrue(report.hasFatalError)
        assertTrue(report.issues.any { it.message.contains("上限") || it.message.contains("超出") })
    }

    private fun createZip(name: String, block: MutableMap<String, ByteArray>.() -> Unit): File {
        val map = LinkedHashMap<String, ByteArray>().apply(block)
        val out = tempFolder.newFile(name)
        ZipOutputStream(FileOutputStream(out)).use { zos ->
            for ((k, v) in map) {
                zos.putNextEntry(ZipEntry(k))
                zos.write(v)
                zos.closeEntry()
            }
        }
        return out
    }

    private fun fakePng(width: Int, height: Int, withNpTc: Boolean, paddingBytes: Int = 0): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val ihdr = ByteBuffer.allocate(13)
            .putInt(width)
            .putInt(height)
            .put(8)
            .put(6)
            .put(0)
            .put(0)
            .put(0)
            .array()
        writeChunk(out, "IHDR", ihdr)
        if (paddingBytes > 0) {
            writeChunk(out, "IDAT", ByteArray(paddingBytes))
        }
        if (withNpTc) {
            writeChunk(out, "npTc", byteArrayOf(1, 0, 0, 0))
        }
        writeChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun createNestedZipBytes(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((k, v) in entries) {
                zos.putNextEntry(ZipEntry(k))
                zos.write(v)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun writeChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        out.write(ByteBuffer.allocate(4).putInt(data.size).array())
        out.write(type.toByteArray(Charsets.US_ASCII))
        out.write(data)
        out.write(ByteArray(4)) // CRC placeholder; parser reads length+type+data only
    }
}
