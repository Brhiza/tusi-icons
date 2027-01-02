package com.alice.toast.assistant.itz

import com.alice.toast.assistant.ui.resolveApkIncludeDynamicIcons
import com.alice.toast.assistant.vivo.InstalledToastPack
import com.alice.toast.assistant.vivo.VivoOsProfile
import iconkit.ThemeArchive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class ToastApkSynthesizerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun inspectApkDistinguishesMainPackAndCustomPack() {
        val mainApk = createMinimalToastMainApk("toast-main.apk")
        val mainCaps = ToastApkSynthesizer.inspectApk(mainApk, "com.alice.toast")
        assertFalse(mainCaps.isCustomPack)
        assertTrue(mainCaps.canSynthesize)
        assertTrue(mainCaps.hasFullTheme)

        val customCaps = ToastApkSynthesizer.inspectApk(mainApk, "com.alice.toast.custom")
        assertTrue(customCaps.isCustomPack)
        assertFalse(customCaps.canSynthesize)
    }

    @Test
    fun resolvePackEntriesMapsPackagesActivitiesAndAliases() {
        val apk = createMinimalToastMainApk("toast-resolve.apk")
        val visible = setOf(
            "ComponentInfo{com.tencent.mm/com.tencent.mm.ui.LauncherUI}",
            "ComponentInfo{com.android.contacts/com.android.contacts.activities.PeopleActivity}",
            "ComponentInfo{com.android.contacts/com.android.contacts.activities.DialtactsActivity}",
        )
        val installed = setOf("com.tencent.mm", "com.android.contacts", "com.bbk.calendar")
        ZipFile(apk).use { zip ->
            val resolved = ToastApkSynthesizer.resolvePackEntriesFromZip(
                source = zip,
                visibleComponents = visible,
                installedPackages = installed,
                deviceOnly = true,
            )
            assertEquals("icon_wechat", resolved.icons["com.tencent.mm"])
            assertEquals("icon_contacts", resolved.icons["com.android.contacts.activities.PeopleActivity"])
            assertEquals("icon_dialer", resolved.icons["com.android.contacts.activities.DialtactsActivity"])
            // Uninstalled third-party app excluded when deviceOnly=true
            assertFalse(resolved.icons.containsKey("com.example.uninstalled"))
            assertEquals("res/drawable-nodpi-v4/icon_wechat.png", resolved.resolveZipPath("icon_wechat"))
            assertEquals("res/drawable-nodpi-v4/icon_wechat.png", resolved.resolveZipPath("icon_wechat_alias"))
            assertEquals("com.tencent.mm", ItzEntryClassifier.stripSizeVariantSuffix("com.tencent.mm_single_1x1"))
            assertEquals("com.foo_bar.app", ItzEntryClassifier.stripSizeVariantSuffix("com.foo_bar.app_single_2x2"))
            assertEquals("com.foo_bar.app", ItzEntryClassifier.stripSizeVariantSuffix("com.foo_bar.app_1x1"))
            assertEquals("com.foo_bar.app", ItzEntryClassifier.stripSizeVariantSuffix("com.foo_bar.app_b_s0_2x1"))
        }
    }

    @Test
    fun resolvePackEntriesBlocksSharedCrossNamespaceAndShortActivityNames() {
        val apk = File(tempFolder.root, "toast-safe-act.apk")
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val appfilter = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
              <item component="ComponentInfo{com.dragon.read/com.dragon.read.pages.splash.SplashActivity}" drawable="icon_fanqie" />
              <item component="ComponentInfo{com.phoenix.read/com.dragon.read.pages.splash.SplashActivity}" drawable="icon_hongguo" />
              <item component="ComponentInfo{com.xs.fm.lite/com.dragon.read.pages.splash.MainFragmentActivityAliasV1}" drawable="icon_music" />
              <item component="ComponentInfo{com.topjohnwu.magisk/a.c}" drawable="icon_magisk" />
            </resources>
        """.trimIndent()
        ZipOutputStream(FileOutputStream(apk)).use { zos ->
            fun put(entry: String, data: ByteArray) {
                zos.putNextEntry(ZipEntry(entry))
                zos.write(data)
                zos.closeEntry()
            }
            put("assets/appfilter.xml", appfilter.toByteArray(Charsets.UTF_8))
            put(
                "assets/catalog.tsv",
                listOf(
                    "icon_fanqie\t番茄小说\t阅读\tcom.dragon.read\t",
                    "icon_hongguo\t红果短剧\t娱乐\tcom.phoenix.read\t",
                    "icon_music\t番茄畅听音乐版\t音乐\tcom.xs.fm.lite\t",
                    "icon_magisk\tMagisk\t工具\tcom.topjohnwu.magisk\t",
                ).joinToString("\n").toByteArray(Charsets.UTF_8),
            )
            put("assets/aliases.tsv", "".toByteArray(Charsets.UTF_8))
            put("assets/launcher-labels.tsv", "".toByteArray(Charsets.UTF_8))
            for (id in listOf("icon_fanqie", "icon_hongguo", "icon_music", "icon_magisk")) {
                put("res/drawable-nodpi-v4/$id.png", png)
            }
        }
        val visible = setOf(
            "ComponentInfo{com.dragon.read/com.dragon.read.pages.splash.SplashActivity}",
            "ComponentInfo{com.phoenix.read/com.dragon.read.pages.splash.SplashActivity}",
            "ComponentInfo{com.xs.fm.lite/com.dragon.read.pages.splash.MainFragmentActivityAliasV1}",
            "ComponentInfo{com.topjohnwu.magisk/a.c}",
        )
        val installed = setOf("com.dragon.read", "com.phoenix.read", "com.xs.fm.lite", "com.topjohnwu.magisk")
        ZipFile(apk).use { zip ->
            val resolved = ToastApkSynthesizer.resolvePackEntriesFromZip(
                source = zip,
                visibleComponents = visible,
                installedPackages = installed,
                deviceOnly = true,
            )
            assertEquals("icon_fanqie", resolved.icons["com.dragon.read"])
            assertEquals("icon_hongguo", resolved.icons["com.phoenix.read"])
            assertEquals("icon_music", resolved.icons["com.xs.fm.lite"])
            assertEquals("icon_magisk", resolved.icons["com.topjohnwu.magisk"])
            assertFalse(resolved.icons.containsKey("com.dragon.read.pages.splash.SplashActivity"))
            assertFalse(resolved.icons.containsKey("com.dragon.read.pages.splash.MainFragmentActivityAliasV1"))
            assertFalse(resolved.icons.containsKey("a.c"))
        }
    }

    @Test
    fun inspectApkDetectsWeatherSunnyAndDefaultBackdropScales() {
        val weatherOnlyApk = File(tempFolder.root, "weather-only.apk")
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        ZipOutputStream(FileOutputStream(weatherOnlyApk)).use { zos ->
            fun put(entry: String, data: ByteArray) {
                zos.putNextEntry(ZipEntry(entry))
                zos.write(data)
                zos.closeEntry()
            }
            put("assets/catalog.tsv", "icon_w\t天气\t1\t2\t".toByteArray(Charsets.UTF_8))
            put("assets/appfilter.xml", "<resources/>".toByteArray(Charsets.UTF_8))
            put("assets/dynamic/weather_sunny.png", png)
        }
        val caps = ToastApkSynthesizer.inspectApk(weatherOnlyApk, "com.alice.weatheronly")
        assertTrue(caps.canSynthesize)
        assertTrue(caps.hasDynamicIcons)

        assertEquals(0.74f, ToastApkSynthesizer.defaultBackdropFgScale("glass"), 0.001f)
        assertEquals(0.68f, ToastApkSynthesizer.defaultBackdropFgScale("line"), 0.001f)
        assertEquals(1f, ToastApkSynthesizer.defaultBackdropFgScale("toast"), 0.001f)
        assertEquals(1f, ToastApkSynthesizer.defaultBackdropFgScale(null), 0.001f)
    }

    @Test
    fun overlayLayerScalesWithBackdropPlateWithoutRedrawingPlate() {
        for (layer in listOf(
            "dynamic/clock_hour.png",
            "dynamic/clock_minute.png",
            "dynamic/clock_second.png",
            "dynamic/calendar_digit_0.png",
            "dynamic/calendar_digit_9.png",
        )) {
            val glass = ToastApkSynthesizer.resolveDynamicLayerTransform(layer, "glass", weatherBgTransparent = false)
            assertFalse("Overlay $layer must not draw backdrop plate", glass.drawBackdrop)
            assertEquals("Overlay $layer must match glass dial scale", 0.74f, glass.fgScale, 0.001f)

            val line = ToastApkSynthesizer.resolveDynamicLayerTransform(layer, "line", weatherBgTransparent = false)
            assertFalse("Overlay $layer must not draw backdrop plate", line.drawBackdrop)
            assertEquals("Overlay $layer must match line dial scale", 0.68f, line.fgScale, 0.001f)

            val toast = ToastApkSynthesizer.resolveDynamicLayerTransform(layer, "toast", weatherBgTransparent = false)
            assertFalse(toast.drawBackdrop)
            assertEquals(1f, toast.fgScale, 0.001f)
        }

        val dialBase = ToastApkSynthesizer.resolveDynamicLayerTransform("dynamic/clock_dial.png", "glass", weatherBgTransparent = false, hasClockBg = false)
        assertTrue(dialBase.drawBackdrop)
        assertEquals(0.74f, dialBase.fgScale, 0.001f)

        val dialOverBg = ToastApkSynthesizer.resolveDynamicLayerTransform("dynamic/clock_dial.png", "glass", weatherBgTransparent = false, hasClockBg = true)
        assertFalse(dialOverBg.drawBackdrop)
        assertEquals(0.74f, dialOverBg.fgScale, 0.001f)

        val transparentWeatherBg = ToastApkSynthesizer.resolveDynamicLayerTransform("dynamic/weather_bg.png", "line", weatherBgTransparent = true)
        assertFalse(transparentWeatherBg.drawBackdrop)
        assertEquals(0.68f, transparentWeatherBg.fgScale, 0.001f)

        val opaqueWeatherBg = ToastApkSynthesizer.resolveDynamicLayerTransform("dynamic/weather_bg.png", "line", weatherBgTransparent = false)
        assertTrue(opaqueWeatherBg.drawBackdrop)
        assertEquals(0.68f, opaqueWeatherBg.fgScale, 0.001f)
    }

    @Test
    fun inspectApkRequiresCompleteCalendarAndClockAssets() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        fun makeApk(name: String, extraEntries: Collection<String>): File {
            val out = File(tempFolder.root, name)
            ZipOutputStream(FileOutputStream(out)).use { zos ->
                fun put(entry: String, data: ByteArray) {
                    zos.putNextEntry(ZipEntry(entry))
                    zos.write(data)
                    zos.closeEntry()
                }
                put("assets/catalog.tsv", "icon_a\t应用\t1\t2\t".toByteArray(Charsets.UTF_8))
                put("assets/appfilter.xml", "<resources/>".toByteArray(Charsets.UTF_8))
                extraEntries.forEach { put(it, png) }
            }
            return out
        }

        // Bare dial, bare clock_bg, bare calendar_bg, or bare weather_bg must NOT report complete dynamic icons.
        assertFalse(ToastApkSynthesizer.inspectApk(makeApk("dial-only.apk", listOf("assets/dynamic/clock_dial.png")), "com.alice.d1").hasDynamicIcons)
        assertFalse(ToastApkSynthesizer.inspectApk(makeApk("clkbg-only.apk", listOf("assets/dynamic/clock_bg.png")), "com.alice.d2").hasDynamicIcons)
        assertFalse(ToastApkSynthesizer.inspectApk(makeApk("calbg-only.apk", listOf("assets/dynamic/calendar_bg.png")), "com.alice.d3").hasDynamicIcons)
        assertFalse(ToastApkSynthesizer.inspectApk(makeApk("wbg-only.apk", listOf("assets/dynamic/weather_bg.png")), "com.alice.d4").hasDynamicIcons)
        // Missing clock_minute or 31st calendar sprite must NOT report complete.
        assertFalse(
            ToastApkSynthesizer.inspectApk(
                makeApk("clk-partial.apk", listOf("assets/dynamic/clock_dial.png", "assets/dynamic/clock_hour.png")),
                "com.alice.d5",
            ).hasDynamicIcons,
        )
        assertFalse(
            ToastApkSynthesizer.inspectApk(
                makeApk("cal-30.apk", (1..30).map { "res/drawable-nodpi-v4/calendar_d$it.png" }),
                "com.alice.d6",
            ).hasDynamicIcons,
        )

        // Complete clock, styled calendar (bg + digits.ttf), digit-layer calendar, or full 31 calendar sprites pass.
        assertTrue(
            ToastApkSynthesizer.inspectApk(
                makeApk(
                    "clk-full.apk",
                    listOf("assets/dynamic/clock_dial.png", "assets/dynamic/clock_hour.png", "assets/dynamic/clock_minute.png"),
                ),
                "com.alice.c1",
            ).hasDynamicIcons,
        )
        assertTrue(
            ToastApkSynthesizer.inspectApk(
                makeApk("cal-styled.apk", listOf("assets/dynamic/calendar_bg.png", "assets/dynamic/digits.ttf")),
                "com.alice.c2",
            ).hasDynamicIcons,
        )
        assertTrue(
            ToastApkSynthesizer.inspectApk(
                makeApk(
                    "cal-digits.apk",
                    listOf("assets/dynamic/calendar_bg.png") + (0..9).map { "assets/dynamic/calendar_digit_$it.png" },
                ),
                "com.alice.c3",
            ).hasDynamicIcons,
        )
        assertTrue(
            ToastApkSynthesizer.inspectApk(
                makeApk("cal-31.apk", (1..31).map { "res/drawable-nodpi-v4/calendar_d$it.webp" }),
                "com.alice.c4",
            ).hasDynamicIcons,
        )
    }

    @Test
    fun collectProfileHandlesMergesProfilesAndFallsBackOnSecurityException() {
        assertEquals(
            listOf("u0", "u10", "u999"),
            ToastApkSynthesizer.collectProfileHandles(
                readUserProfiles = { listOf("u10", "u0", null, "u999", "u10") },
                fallbackHandle = "u0",
            ),
        )
        assertEquals(
            listOf("u0"),
            ToastApkSynthesizer.collectProfileHandles(
                readUserProfiles = { throw SecurityException("denied") },
                fallbackHandle = "u0",
            ),
        )
        assertEquals(
            listOf("u0"),
            ToastApkSynthesizer.collectProfileHandles(
                readUserProfiles = { emptyList() },
                fallbackHandle = "u0",
            ),
        )
    }

    @Test
    fun resolveApkIncludeDynamicIconsProbesUniformlyAcrossPacks() {
        val pack = InstalledToastPack(
            packageName = "com.alice.test",
            label = "测试",
            versionName = "1.0.0",
            sourceDir = "/fake/base.apk",
        )
        assertTrue(
            resolveApkIncludeDynamicIcons(pack) { _, _ ->
                ToastApkCapabilities(canSynthesize = true, hasDynamicIcons = true)
            },
        )
        assertFalse(
            resolveApkIncludeDynamicIcons(pack) { _, _ ->
                ToastApkCapabilities(canSynthesize = true, hasDynamicIcons = false)
            },
        )
        assertFalse(
            resolveApkIncludeDynamicIcons(pack.copy(sourceDir = "")) { _, _ ->
                throw AssertionError("blank sourceDir must short-circuit without inspecting")
            },
        )
    }

    @Test
    fun resolveVivoLegacy1x1ClockHandsMatchesOsProfileAndSdkFallback() {
        assertTrue(ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands(VivoOsProfile.ORIGIN_OS_4, sdkInt = 37))
        assertTrue(ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands(VivoOsProfile.ORIGIN_OS_5, sdkInt = 37))
        assertTrue(ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands(VivoOsProfile.ORIGIN_OS_6, sdkInt = 37))
        assertTrue(ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands(VivoOsProfile.ORIGIN_OS_LEGACY, sdkInt = 37))
        assertFalse(ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands(VivoOsProfile.ORIGIN_OS_7_PLUS, sdkInt = 34))

        assertTrue(ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands(VivoOsProfile.UNKNOWN, sdkInt = 34))
        assertTrue(ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands(VivoOsProfile.UNKNOWN, sdkInt = 36))
        assertFalse(ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands(VivoOsProfile.UNKNOWN, sdkInt = 37))
        assertTrue(ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands(VivoOsProfile.FUNTOUCH_GLOBAL, sdkInt = 36))
        assertFalse(ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands(VivoOsProfile.FUNTOUCH_GLOBAL, sdkInt = 37))
        assertTrue(ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands(null, sdkInt = 36))
        assertFalse(ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands(null, sdkInt = 37))

        val dynSet = setOf("dynamic/clock_dial.png", "dynamic/clock_hour.png", "dynamic/clock_minute.png")
        val renderer = object : ThemeArchive.Renderer {
            override fun icon(key: String, out: OutputStream) { out.write(byteArrayOf(1, 2, 3, 4)) }
            override fun preview(i: Int, c: Int, r: Int, w: Int, h: Int, png: Boolean, out: OutputStream) { out.write(byteArrayOf(5, 6)) }
            override fun hasDynamicAsset(relPath: String): Boolean = relPath in dynSet
            override fun dynamicAsset(relPath: String, targetSize: Int, targetInset: Int, out: OutputStream) {
                out.write(byteArrayOf(7, 8, targetSize.toByte(), targetInset.toByte()))
            }
        }
        val icons = mapOf("com.android.BBKClock" to "clock")
        fun clockManifestFor(profile: VivoOsProfile): String {
            val out = ByteArrayOutputStream()
            ThemeArchive.write(
                out, ThemeArchive.Format.ITZ, "T", "T", "Brhiza", "1.0", "16000", icons, renderer,
                null, null, true, false, false, false,
                ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands(profile, sdkInt = 37),
            )
            ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.name == "icons/dynamic_icon/com.android.BBKClock/manifest.xml") {
                        return String(zis.readBytes(), StandardCharsets.UTF_8)
                    }
                }
            }
            error("missing clock manifest")
        }
        assertTrue(clockManifestFor(VivoOsProfile.ORIGIN_OS_4).contains("<enableClock>true</enableClock>"))
        assertTrue(clockManifestFor(VivoOsProfile.ORIGIN_OS_5).contains("<enableClock>true</enableClock>"))
        assertTrue(clockManifestFor(VivoOsProfile.ORIGIN_OS_6).contains("<enableClock>true</enableClock>"))
        assertTrue(clockManifestFor(VivoOsProfile.ORIGIN_OS_7_PLUS).contains("<enableClock>false</enableClock>"))
    }

    @Test
    fun manualOsTargetOverridesCoverVivoColorOsAndMiui17Overload() {
        // Vivo auto vs manual overrides
        assertTrue(ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands("auto", VivoOsProfile.ORIGIN_OS_6, sdkInt = 37))
        assertFalse(ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands("auto", VivoOsProfile.ORIGIN_OS_7_PLUS, sdkInt = 34))
        assertTrue(ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands("legacy", VivoOsProfile.ORIGIN_OS_7_PLUS, sdkInt = 37))
        assertFalse(ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands("os7", VivoOsProfile.ORIGIN_OS_4, sdkInt = 34))
        assertEquals("auto", ToastApkSynthesizer.normalizeVivoOsTarget("invalid"))

        // ColorOS auto vs manual overrides
        assertEquals("15000", ToastApkSynthesizer.resolveColorOsEditorTarget("auto", "15000"))
        assertEquals("17000", ToastApkSynthesizer.resolveColorOsEditorTarget("17000", "15000"))
        assertEquals("14000", ToastApkSynthesizer.resolveColorOsEditorTarget("14000", "16000"))
        assertEquals("16000", ToastApkSynthesizer.resolveColorOsEditorTarget("bad", "16000"))
        assertEquals("auto", ToastApkSynthesizer.normalizeColorOsTarget("99999"))

        // MIUI / HyperOS uiVersion overrides + 17-arg ThemeArchive.write verification
        assertEquals(0, ToastApkSynthesizer.resolveMiuiUiVersionTarget("auto"))
        assertEquals(14, ToastApkSynthesizer.resolveMiuiUiVersionTarget("14"))
        assertEquals(15, ToastApkSynthesizer.resolveMiuiUiVersionTarget("15"))
        assertEquals(17, ToastApkSynthesizer.resolveMiuiUiVersionTarget("17"))
        assertEquals(0, ToastApkSynthesizer.resolveMiuiUiVersionTarget("16"))

        val stubRenderer = object : ThemeArchive.Renderer {
            override fun icon(key: String, out: OutputStream) { out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)) }
            override fun preview(i: Int, c: Int, r: Int, w: Int, h: Int, png: Boolean, out: OutputStream) { out.write(byteArrayOf(1, 2)) }
        }
        fun mtzDescriptionFor(uiVersion: Int): String {
            val out = ByteArrayOutputStream()
            ThemeArchive.write(
                out,
                ThemeArchive.Format.MTZ,
                "T",
                "T",
                "Brhiza",
                "1.0",
                ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION,
                mapOf("com.tencent.mm" to "icon_mm"),
                stubRenderer,
                tempFolder.root,
                null,
                false,
                false,
                false,
                uiVersion in 1..14,
                true,
                uiVersion,
            )
            ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.name == "description.xml") {
                        return String(zis.readBytes(), StandardCharsets.UTF_8)
                    }
                }
            }
            error("missing description.xml")
        }
        val desc17 = mtzDescriptionFor(17)
        assertTrue(desc17.contains("<uiVersion>17</uiVersion>"))
        assertTrue(desc17.contains("<miuiAdapterVersion>3.3</miuiAdapterVersion>"))
        val desc14 = mtzDescriptionFor(14)
        assertTrue(desc14.contains("<uiVersion>14</uiVersion>"))
        assertTrue(desc14.contains("<miuiAdapterVersion>2.0</miuiAdapterVersion>"))
        val descAuto = mtzDescriptionFor(0)
        assertTrue(descAuto.contains("<uiVersion>15</uiVersion>"))
        assertTrue(descAuto.contains("<miuiAdapterVersion>3.1</miuiAdapterVersion>"))
    }

    @Test
    fun vivoOs7CalendarAdaptationAndWeatherScrimWorkEndToEnd() {
        fun encodePng(w: Int, h: Int, pixelAt: (Int, Int) -> Int): ByteArray {
            val raw = ByteArray(h * (1 + w * 4))
            for (y in 0 until h) {
                val row = y * (1 + w * 4)
                raw[row] = 0
                for (x in 0 until w) {
                    val argb = pixelAt(x, y)
                    val o = row + 1 + x * 4
                    raw[o] = ((argb ushr 16) and 0xFF).toByte()
                    raw[o + 1] = ((argb ushr 8) and 0xFF).toByte()
                    raw[o + 2] = (argb and 0xFF).toByte()
                    raw[o + 3] = ((argb ushr 24) and 0xFF).toByte()
                }
            }
            val deflater = Deflater()
            deflater.setInput(raw)
            deflater.finish()
            val idat = ByteArrayOutputStream()
            val tmp = ByteArray(4096)
            while (!deflater.finished()) idat.write(tmp, 0, deflater.deflate(tmp))
            deflater.end()

            fun chunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
                fun writeInt(s: ByteArrayOutputStream, v: Int) {
                    s.write((v ushr 24) and 0xFF); s.write((v ushr 16) and 0xFF)
                    s.write((v ushr 8) and 0xFF); s.write(v and 0xFF)
                }
                writeInt(out, data.size)
                val tb = type.toByteArray(StandardCharsets.US_ASCII)
                val crc = CRC32().apply { update(tb); update(data) }.value.toInt()
                out.write(tb); out.write(data); writeInt(out, crc)
            }
            val ihdr = ByteArray(13)
            ihdr[3] = w.toByte(); ihdr[7] = h.toByte(); ihdr[8] = 8; ihdr[9] = 6
            return ByteArrayOutputStream().apply {
                write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
                chunk(this, "IHDR", ihdr)
                chunk(this, "IDAT", idat.toByteArray())
                chunk(this, "IEND", ByteArray(0))
            }.toByteArray()
        }

        fun decodePng(png: ByteArray): Pair<Int, ByteArray> {
            var pos = 8
            var w = 0
            var h = 0
            val idat = ByteArrayOutputStream()
            fun readInt(o: Int) = ((png[o].toInt() and 0xFF) shl 24) or ((png[o + 1].toInt() and 0xFF) shl 16) or
                ((png[o + 2].toInt() and 0xFF) shl 8) or (png[o + 3].toInt() and 0xFF)
            while (pos + 8 <= png.size) {
                val len = readInt(pos)
                val type = String(png, pos + 4, 4, StandardCharsets.US_ASCII)
                if (type == "IHDR") { w = readInt(pos + 8); h = readInt(pos + 12) }
                else if (type == "IDAT") idat.write(png, pos + 8, len)
                else if (type == "IEND") break
                pos += 12 + len
            }
            val inf = Inflater()
            inf.setInput(idat.toByteArray())
            val raw = ByteArray(h * (1 + w * 4))
            var off = 0
            while (off < raw.size && !inf.finished()) {
                val n = inf.inflate(raw, off, raw.size - off)
                if (n <= 0) break
                off += n
            }
            inf.end()
            val rgba = ByteArray(w * h * 4)
            for (y in 0 until h) {
                check(raw[y * (1 + w * 4)].toInt() == 0) { "expected filter=0 PNG" }
                System.arraycopy(raw, y * (1 + w * 4) + 1, rgba, y * w * 4, w * 4)
            }
            return w to rgba
        }

        fun lumAt(img: Pair<Int, ByteArray>, x: Int, y: Int): Double {
            val o = (y * img.first + x) * 4
            val b = img.second
            return 0.2126 * (b[o].toInt() and 0xFF) + 0.7152 * (b[o + 1].toInt() and 0xFF) + 0.0722 * (b[o + 2].toInt() and 0xFF)
        }

        val calPng = encodePng(64, 64) { x, y ->
            if (x < 2 || x >= 62 || y < 2 || y >= 62) 0x00000000
            else if (y < 21) 0xFFC33732.toInt()
            else 0xFFF8F8FA.toInt()
        }
        val sunPng = encodePng(64, 64) { _, _ -> 0xFFFAD430.toInt() }

        val dynSet = setOf("dynamic/calendar_bg.png", "dynamic/weather_sunny.png")
        val renderer = object : ThemeArchive.Renderer {
            override fun icon(key: String, out: OutputStream) { out.write(byteArrayOf(1, 2, 3, 4)) }
            override fun preview(i: Int, c: Int, r: Int, w: Int, h: Int, png: Boolean, out: OutputStream) { out.write(byteArrayOf(5, 6)) }
            override fun hasDynamicAsset(relPath: String): Boolean = relPath in dynSet
            override fun dynamicAsset(relPath: String, targetSize: Int, targetInset: Int, out: OutputStream) {
                out.write(if (relPath == "dynamic/calendar_bg.png") calPng else sunPng)
            }
        }
        val icons = mapOf("com.bbk.calendar" to "cal", "com.vivo.weather" to "weather")
        val out = ByteArrayOutputStream()
        ThemeArchive.write(
            out, ThemeArchive.Format.ITZ, "T", "T", "Brhiza", "1.0", "16000", icons, renderer,
            null, null, true, false, false, false, false,
        )
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                entries[e.name] = zis.readBytes()
            }
        }

        val calManifest = String(entries.getValue("icons/dynamic_icon/com.bbk.calendar/manifest.xml"), StandardCharsets.UTF_8)
        assertTrue(calManifest.contains("<calendardate>true</calendardate>"))
        assertTrue(entries.getValue("icons/dynamic_icon/com.bbk.calendar/calendar_bg.png").contentEquals(calPng))

        val lightCal = decodePng(entries.getValue("icons/dynamic_icon/com.bbk.calendar/calendar_bg_1x1_0.png"))
        assertTrue(lumAt(lightCal, 32, 14) >= 175.0)
        assertTrue(lumAt(lightCal, 3, 14) >= 175.0)
        val weekO = (14 * lightCal.first + 32) * 4
        val weekR = lightCal.second[weekO].toInt() and 0xFF
        val weekG = lightCal.second[weekO + 1].toInt() and 0xFF
        val weekB = lightCal.second[weekO + 2].toInt() and 0xFF
        assertTrue(weekR > weekG + 50 && weekR > weekB + 50)
        assertEquals(255, lightCal.second[3].toInt() and 0xFF)

        val darkCal = decodePng(entries.getValue("icons/dynamic_icon/com.bbk.calendar/dark/calendar_bg_1x1_0.png"))
        assertTrue(lumAt(darkCal, 32, 14) <= 95.0)
        assertTrue(lumAt(darkCal, 32, 36) <= 95.0)

        val wManifest = String(entries.getValue("icons/dynamic_icon/com.vivo.weather/manifest.xml"), StandardCharsets.UTF_8)
        assertTrue(wManifest.contains("<weatherEnabled>false</weatherEnabled>"))
        assertTrue(wManifest.contains("<temperatureleftoffset>-23</temperatureleftoffset>"))
        assertTrue(wManifest.contains("<temperaturetopoffset>-48</temperaturetopoffset>"))
        val wSun = decodePng(entries.getValue("icons/dynamic_icon/com.vivo.weather/dynamic_weather_sun_1x1.png"))
        val centerLum = lumAt(wSun, 32, 30)
        val tlLum = lumAt(wSun, 11, 11)
        assertTrue(centerLum > 180.0)
        assertTrue(tlLum < centerLum)
    }

    @Test
    fun vivoNativeCalendarBgBypassesOs7RuntimeAdaptation() {
        val icons = mapOf("com.bbk.calendar" to "cal")
        val baseBg = byteArrayOf(0x01, 0x02, 0x03)
        val vivoLight = byteArrayOf(0x11, 0x22, 0x33)
        val vivoDark = byteArrayOf(0x44, 0x55, 0x66)
        val present = setOf(
            "dynamic/calendar_bg.png",
            "dynamic/calendar_bg_vivo.png",
            "dynamic/calendar_bg_vivo_dark.png",
        )
        val renderer = object : ThemeArchive.Renderer {
            override fun icon(key: String, out: OutputStream) { out.write(byteArrayOf(1, 2, 3, 4)) }
            override fun preview(i: Int, c: Int, r: Int, w: Int, h: Int, png: Boolean, out: OutputStream) { out.write(byteArrayOf(5, 6)) }
            override fun hasDynamicAsset(relPath: String): Boolean = relPath in present
            override fun dynamicAsset(relPath: String, targetSize: Int, targetInset: Int, out: OutputStream) {
                when (relPath) {
                    "dynamic/calendar_bg_vivo.png" -> out.write(vivoLight)
                    "dynamic/calendar_bg_vivo_dark.png" -> out.write(vivoDark)
                    else -> out.write(baseBg)
                }
            }
        }
        val out = ByteArrayOutputStream()
        ThemeArchive.write(
            out, ThemeArchive.Format.ITZ, "T", "T", "Brhiza", "1.0", "16000", icons, renderer,
            null, null, true, false, false, false, false,
        )
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                entries[e.name] = zis.readBytes()
            }
        }
        assertTrue(entries.getValue("icons/dynamic_icon/com.bbk.calendar/calendar_bg.png").contentEquals(baseBg))
        assertTrue(entries.getValue("icons/dynamic_icon/com.bbk.calendar/calendar_bg_1x1_0.png").contentEquals(vivoLight))
        assertTrue(entries.getValue("icons/dynamic_icon/com.bbk.calendar/calendar_bg_1x1_1.png").contentEquals(vivoLight))
        assertTrue(entries.getValue("icons/dynamic_icon/com.bbk.calendar/dark/calendar_bg_1x1_0.png").contentEquals(vivoDark))
        assertTrue(entries.getValue("icons/dynamic_icon/com.bbk.calendar/dark/calendar_bg_1x1_1.png").contentEquals(vivoDark))
    }

    @Test
    fun writeWithCleanupDeletesPartialOutputOnFailure() {
        val partial = File(tempFolder.root, "partial.itz")
        var caught = false
        try {
            ToastApkSynthesizer.writeWithCleanup(partial) { target ->
                target.writeBytes(byteArrayOf(1, 2, 3))
                throw IllegalStateException("模拟合成中断")
            }
        } catch (_: IllegalStateException) {
            caught = true
        }
        assertTrue(caught)
        assertFalse(partial.exists())
    }

    @Test
    fun previouslyDroppedPackagesExportAndSingleIconActivitiesAreOmitted() {
        val out = File(tempFolder.root, "toast-pkg-preserve.apk")
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val catalog = """
            ico_legado	阅读	1	2	
            ico_sugar	吐司方糖	1	2	
            ico_clash	Clash	1	2	
            ico_babybus	宝宝巴士	1	2	
            ico_dcloud	DCloud	1	2	
            ico_webapk	WebAPK	1	2	
            ico_ireader	掌阅	1	2	
            ico_contacts	联系人	1	2	
            ico_dialer	电话	1	2	
        """.trimIndent()
        val appfilter = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <item component="ComponentInfo{io.legado.app.release/io.legado.app.ui.welcome.WelcomeActivity}" drawable="ico_legado" />
                <item component="ComponentInfo{com.alice.toast.sugar/com.alice.toast.MainActivity}" drawable="ico_sugar" />
                <item component="ComponentInfo{com.follow.clash.dev/com.follow.clash.MainActivity}" drawable="ico_clash" />
                <item component="ComponentInfo{com.sinyee.babybus.world/com.sinyee.babybus.SplashAct}" drawable="ico_babybus" />
                <item component="ComponentInfo{io.dcloud.H514D19D6/io.dcloud.PandoraEntry}" drawable="ico_dcloud" />
                <item component="ComponentInfo{org.chromium.webapk.a05fa3d75fbd3c674_v2/org.chromium.webapk.shell_apk.MainActivity}" drawable="ico_webapk" />
                <item component="ComponentInfo{com.chaozh.iReader.dj/com.chaozh.iReader.ui.activity.WelcomeActivity}" drawable="ico_ireader" />
                <item component="ComponentInfo{com.android.contacts/com.android.contacts.activities.PeopleActivity}" drawable="ico_contacts" />
                <item component="ComponentInfo{com.android.contacts/com.android.contacts.activities.DialtactsActivity}" drawable="ico_dialer" />
            </resources>
        """.trimIndent()
        ZipOutputStream(FileOutputStream(out)).use { zos ->
            fun put(entry: String, data: ByteArray) {
                zos.putNextEntry(ZipEntry(entry))
                zos.write(data)
                zos.closeEntry()
            }
            put("assets/catalog.tsv", catalog.toByteArray(Charsets.UTF_8))
            put("assets/aliases.tsv", ByteArray(0))
            put("assets/launcher-labels.tsv", ByteArray(0))
            put("assets/appfilter.xml", appfilter.toByteArray(Charsets.UTF_8))
            put("res/drawable-nodpi-v4/ico_legado.png", png)
            put("res/drawable-nodpi-v4/ico_sugar.png", png)
            put("res/drawable-nodpi-v4/ico_clash.png", png)
            put("res/drawable-nodpi-v4/ico_babybus.png", png)
            put("res/drawable-nodpi-v4/ico_dcloud.png", png)
            put("res/drawable-nodpi-v4/ico_webapk.png", png)
            put("res/drawable-nodpi-v4/ico_ireader.png", png)
            put("res/drawable-nodpi-v4/ico_contacts.png", png)
            put("res/drawable-nodpi-v4/ico_dialer.png", png)
        }
        val visible = setOf(
            "ComponentInfo{io.legado.app.release/io.legado.app.ui.welcome.WelcomeActivity}",
            "ComponentInfo{com.alice.toast.sugar/com.alice.toast.MainActivity}",
            "ComponentInfo{com.follow.clash.dev/com.follow.clash.MainActivity}",
            "ComponentInfo{com.sinyee.babybus.world/com.sinyee.babybus.SplashAct}",
            "ComponentInfo{io.dcloud.H514D19D6/io.dcloud.PandoraEntry}",
            "ComponentInfo{org.chromium.webapk.a05fa3d75fbd3c674_v2/org.chromium.webapk.shell_apk.MainActivity}",
            "ComponentInfo{com.chaozh.iReader.dj/com.chaozh.iReader.ui.activity.WelcomeActivity}",
            "ComponentInfo{com.android.contacts/com.android.contacts.activities.PeopleActivity}",
            "ComponentInfo{com.android.contacts/com.android.contacts.activities.DialtactsActivity}",
        )
        val installed = setOf(
            "io.legado.app.release",
            "com.alice.toast.sugar",
            "com.follow.clash.dev",
            "com.sinyee.babybus.world",
            "io.dcloud.H514D19D6",
            "org.chromium.webapk.a05fa3d75fbd3c674_v2",
            "com.chaozh.iReader.dj",
            "com.android.contacts",
        )
        val stubRenderer = object : ThemeArchive.Renderer {
            override fun icon(key: String, output: OutputStream) {
                output.write(png)
            }
            override fun preview(offset: Int, cols: Int, rows: Int, w: Int, h: Int, isPng: Boolean, output: OutputStream) {
                output.write(png)
            }
        }
        val expectedPkgs = listOf(
            "io.legado.app.release",
            "com.alice.toast.sugar",
            "com.follow.clash.dev",
            "com.sinyee.babybus.world",
            "io.dcloud.H514D19D6",
            "org.chromium.webapk.a05fa3d75fbd3c674_v2",
            "com.chaozh.iReader.dj",
            "com.android.contacts",
        )
        val forbiddenActivities = listOf(
            "io.legado.app.ui.welcome.WelcomeActivity",
            "com.alice.toast.MainActivity",
            "com.follow.clash.MainActivity",
            "com.sinyee.babybus.SplashAct",
            "io.dcloud.PandoraEntry",
            "org.chromium.webapk.shell_apk.MainActivity",
            "com.chaozh.iReader.ui.activity.WelcomeActivity",
        )
        for (format in listOf(ThemeArchive.Format.MTZ, ThemeArchive.Format.ITZ)) {
            val resolved = ZipFile(out).use { zf ->
                ToastApkSynthesizer.resolvePackEntriesFromZip(
                    source = zf,
                    visibleComponents = visible,
                    installedPackages = installed,
                    deviceOnly = true,
                    format = format,
                )
            }
            val bytes = ByteArrayOutputStream().use { bos ->
                ThemeArchive.write(
                    bos, format, "Preserve", "Preserve", "Brhiza", "1.0.0",
                    ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION,
                    resolved.icons, stubRenderer, tempFolder.root,
                )
                bos.toByteArray()
            }
            val names = if (format == ThemeArchive.Format.ITZ) {
                ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                    generateSequence { zis.nextEntry?.name }.toSet()
                }
            } else {
                ZipInputStream(ByteArrayInputStream(bytes)).use { outer ->
                    var innerNames = emptySet<String>()
                    while (true) {
                        val e = outer.nextEntry ?: break
                        if (e.name == "icons") {
                            innerNames = ZipInputStream(ByteArrayInputStream(outer.readBytes())).use { iz ->
                                generateSequence { iz.nextEntry?.name }.toSet()
                            }
                            break
                        }
                    }
                    innerNames
                }
            }
            val prefix = if (format == ThemeArchive.Format.ITZ) "icons/" else "res/drawable-xxhdpi/"
            for (pkg in expectedPkgs) {
                assertTrue("${format.name} missing $pkg", "$prefix$pkg.png" in names)
            }
            for (cls in forbiddenActivities) {
                assertFalse("${format.name} unexpectedly emitted $cls", "$prefix$cls.png" in names)
            }
            assertTrue("${format.name} missing PeopleActivity", "${prefix}com.android.contacts.activities.PeopleActivity.png" in names)
            assertTrue("${format.name} missing DialtactsActivity", "${prefix}com.android.contacts.activities.DialtactsActivity.png" in names)
        }
    }

    @Test
    fun writeSynthesizedArchivePreservesProtectedSdkPrefixedPackagesAndDeduplicatesUnderscores() {
        val apk = File(tempFolder.root, "toast-sdk-prot.apk")
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val catalog = listOf(
            "ico_unity_pkg\tUnityPkg\t1\t2\t",
            "ico_uni_pkg\tUniPkg\t1\t2\t",
            "ico_fm\t收音机\t1\t2\t",
            "ico_calc\t计算器\t1\t2\t",
            "ico_lenovo\t联想助手\t1\t2\t",
            "ico_lenovo_alt\t联想助手2\t1\t2\t",
        ).joinToString("\n")
        val appfilter = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
              <item component="ComponentInfo{com.unity3d.player.custompkg/com.unity3d.player.custompkg.Main}" drawable="ico_unity_pkg" />
              <package name="io.dcloud.uniapp.custompkg" drawable="ico_uni_pkg" />
              <item component="ComponentInfo{com.miui.fmradio/com.miui.fmradio.Main}" drawable="ico_fm" />
              <item component="ComponentInfo{com.android.bbkcalculator/com.android.bbkcalculator.Main}" drawable="ico_calc" />
              <item component="ComponentInfo{com.lenovo.menu_assistant/com.lenovo.menu_assistant.Main}" drawable="ico_lenovo" />
              <item component="ComponentInfo{com.lenovo.menu_assistant/com.lenovo.menu_assistant.EntryA}" drawable="ico_lenovo_alt" />
              <item component="ComponentInfo{com.lenovo.menu_assistant/com.lenovo.menu_assistant.LongerEntryB}" drawable="ico_lenovo_alt" />
            </resources>
        """.trimIndent()
        ZipOutputStream(FileOutputStream(apk)).use { zos ->
            fun put(entry: String, data: ByteArray) {
                zos.putNextEntry(ZipEntry(entry))
                zos.write(data)
                zos.closeEntry()
            }
            put("assets/catalog.tsv", catalog.toByteArray(Charsets.UTF_8))
            put("assets/aliases.tsv", ByteArray(0))
            put("assets/launcher-labels.tsv", ByteArray(0))
            put("assets/appfilter.xml", appfilter.toByteArray(Charsets.UTF_8))
            for (id in listOf("ico_unity_pkg", "ico_uni_pkg", "ico_fm", "ico_calc", "ico_lenovo", "ico_lenovo_alt")) {
                put("res/drawable-nodpi-v4/$id.png", png)
            }
        }
        val visible = setOf(
            "ComponentInfo{com.unity3d.player.custompkg/com.unity3d.player.custompkg.Main}",
            "ComponentInfo{io.dcloud.uniapp.custompkg/io.dcloud.uniapp.custompkg.Main}",
            "ComponentInfo{com.miui.fmradio/com.miui.fmradio.Main}",
            "ComponentInfo{com.android.bbkcalculator/com.android.bbkcalculator.Main}",
        )
        val installed = setOf(
            "com.unity3d.player.custompkg",
            "io.dcloud.uniapp.custompkg",
            "com.miui.fmradio",
            "com.android.bbkcalculator",
            "com.lenovo.menu_assistant",
        )
        val stubRenderer = object : ThemeArchive.Renderer {
            override fun icon(key: String, output: OutputStream) { output.write(png) }
            override fun preview(offset: Int, cols: Int, rows: Int, w: Int, h: Int, isPng: Boolean, output: OutputStream) {
                output.write(png)
            }
        }
        for (format in listOf(ThemeArchive.Format.MTZ, ThemeArchive.Format.ITZ)) {
            val resolved = ZipFile(apk).use { zf ->
                ToastApkSynthesizer.resolvePackEntriesFromZip(
                    source = zf,
                    visibleComponents = visible,
                    installedPackages = installed,
                    deviceOnly = true,
                    format = format,
                )
            }
            if (format == ThemeArchive.Format.MTZ) {
                assertEquals("ico_fm", resolved.icons["com.miui.fm"])
                assertEquals("ico_fm", resolved.icons["com.miui.fmservice"])
            } else {
                assertEquals("ico_calc", resolved.icons["com.vivo.calculator"])
                assertEquals("ico_calc", resolved.icons["com.bbk.calculator"])
            }
            assertTrue(resolved.icons.containsKey("com.lenovo.menu_assistant"))
            assertTrue(resolved.icons.containsKey("com.lenovo.menu_assistant.EntryA"))
            assertFalse(resolved.icons.containsKey("com.lenovo.menu_assistant.LongerEntryB"))

            val withBlocked = LinkedHashMap(resolved.icons)
            withBlocked["com.unity3d.player.UnityPlayerActivity"] = "ico_unity_pkg"
            withBlocked["io.dcloud.uniapp.UniAppActivity"] = "ico_uni_pkg"
            val out = ByteArrayOutputStream()
            val res = ToastApkSynthesizer.writeSynthesizedArchive(
                out = out,
                format = format,
                title = "SdkProt",
                asciiTitle = "SdkProt",
                author = "Brhiza",
                version = "1.0.0",
                colorEditorVersion = ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION,
                icons = withBlocked,
                renderer = stubRenderer,
                tempDir = tempFolder.root,
                includeDynamicIcons = false,
                useFullTheme = false,
                legacyMiui = false,
                vivoLegacy1x1ClockHands = true,
                miuiUiVersion = 17,
                protectedPackages = resolved.protectedPackages + installed,
            )
            val names = if (format == ThemeArchive.Format.ITZ) {
                ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zis ->
                    generateSequence { zis.nextEntry?.name }.toSet()
                }
            } else {
                ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { outer ->
                    var innerNames = emptySet<String>()
                    while (true) {
                        val e = outer.nextEntry ?: break
                        if (e.name == "icons") {
                            innerNames = ZipInputStream(ByteArrayInputStream(outer.readBytes())).use { iz ->
                                generateSequence { iz.nextEntry?.name }.toSet()
                            }
                            break
                        }
                    }
                    innerNames
                }
            }
            val prefix = if (format == ThemeArchive.Format.ITZ) "icons/" else "res/drawable-xxhdpi/"
            assertTrue("${format.name} missing com.unity3d.player.custompkg", "${prefix}com.unity3d.player.custompkg.png" in names)
            assertTrue("${format.name} missing io.dcloud.uniapp.custompkg", "${prefix}io.dcloud.uniapp.custompkg.png" in names)
            assertFalse("${format.name} leaked UnityPlayerActivity", "${prefix}com.unity3d.player.UnityPlayerActivity.png" in names)
            assertFalse("${format.name} leaked UniAppActivity", "${prefix}io.dcloud.uniapp.UniAppActivity.png" in names)
            assertEquals(2, res.sdkSkipped)
        }
    }

    private fun createMinimalToastMainApk(name: String): File {
        val out = File(tempFolder.root, name)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val catalog = """
            icon_wechat	微信	1	2	
            icon_contacts	联系人	1	2	
            icon_dialer	电话	1	2	
            icon_other	其他	1	2	
        """.trimIndent()
        val aliases = """
            icon_wechat_alias	icon_wechat	
        """.trimIndent()
        val appfilter = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <item component="ComponentInfo{com.tencent.mm/com.tencent.mm.ui.LauncherUI}" drawable="icon_wechat" />
                <item component="ComponentInfo{com.android.contacts/com.android.contacts.activities.PeopleActivity}" drawable="icon_contacts" />
                <item component="ComponentInfo{com.android.contacts/com.android.contacts.activities.DialtactsActivity}" drawable="icon_dialer" />
                <item component="ComponentInfo{com.example.uninstalled/com.example.MainActivity}" drawable="icon_other" />
            </resources>
        """.trimIndent()
        ZipOutputStream(FileOutputStream(out)).use { zos ->
            fun put(entry: String, data: ByteArray) {
                zos.putNextEntry(ZipEntry(entry))
                zos.write(data)
                zos.closeEntry()
            }
            put("assets/catalog.tsv", catalog.toByteArray(Charsets.UTF_8))
            put("assets/aliases.tsv", aliases.toByteArray(Charsets.UTF_8))
            put("assets/launcher-labels.tsv", ByteArray(0))
            put("assets/appfilter.xml", appfilter.toByteArray(Charsets.UTF_8))
            put("assets/theme/theme.json", """{"displayName":"吐司"}""".toByteArray(Charsets.UTF_8))
            put("res/drawable-nodpi-v4/icon_wechat.png", png)
            put("res/drawable-nodpi-v4/icon_contacts.png", png)
            put("res/drawable-nodpi-v4/icon_dialer.png", png)
            put("res/drawable-nodpi-v4/icon_other.png", png)
        }
        return out
    }
}
