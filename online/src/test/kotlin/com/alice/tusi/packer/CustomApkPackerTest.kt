package com.alice.tusi.packer

import com.alice.toast.UnadaptedIconMask
import com.alice.tusi.catalog.CatalogData
import com.alice.tusi.catalog.CatalogItem
import com.alice.tusi.catalog.CatalogPackMeta
import com.alice.tusi.catalog.CatalogSeriesRef
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.MappingBundle
import com.alice.tusi.provider.ApkInstallProvider
import com.alice.tusi.studio.MixRecipe
import iconkit.PackMapping
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.util.Date
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

class CustomApkPackerTest {
    @Test
    fun buildsAndSignsRealCustomApkFromTemplate() {
        val tplCandidates = listOf(
            File("online/assets/custom_tusi.dat"),
            File("src/main/assets/custom_tusi.dat"),
            File("app/src/main/assets/custom_tusi.dat"),
        )
        val tplFile = tplCandidates.firstOrNull { it.isFile }
        assertNotNull("custom_tusi.dat must exist", tplFile)

        val bundle = tplFile!!.inputStream().use { CustomApkPacker.readTemplateBundle(it) }
        assertEquals(12288, bundle.placeholderCount)
        assertTrue(bundle.entries.any { it.first == "AndroidManifest.xml" })
        assertTrue(bundle.entries.any { it.first == "resources.arsc" })
        assertTrue("code-free custom pack template must not contain classes.dex", bundle.entries.none { it.first == "classes.dex" })
        val manifestBytes = bundle.entries.first { it.first == "AndroidManifest.xml" }.second
        val manifestText = manifestBytes.toString(Charsets.UTF_16LE)
        assertTrue("custom APK manifest label must be 吐司自选", manifestText.contains("吐司自选"))
        assertTrue("custom APK manifest label must not contain 吐司自选图标包", !manifestText.contains("吐司自选图标包"))

        val dir = Files.createTempDirectory("custom-apk-test").toFile()
        try {
            val unsigned = File(dir, "unsigned.apk")
            val signed = File(dir, "signed.apk")
            val written = CustomApkPacker.writeUnsignedApk(
                bundle = bundle,
                unsignedOut = unsigned,
                launcherIconPng = bundle.placeholderPng,
                componentToPng = mapOf(
                    "com.tencent.mm/com.tencent.mm.ui.LauncherUI" to bundle.placeholderPng,
                    "com.eg.android.AlipayGphone/com.eg.android.AlipayGphone.AlipayLogin" to bundle.placeholderPng,
                ),
            )
            assertEquals(2, written)

            ZipFile(unsigned).use { zip ->
                val appfilter = zip.getEntry("assets/appfilter.xml")
                assertNotNull(appfilter)
                val xml = zip.getInputStream(appfilter).bufferedReader().readText()
                assertTrue(xml.contains("ComponentInfo{com.tencent.mm/com.tencent.mm.ui.LauncherUI}"))
                assertTrue(xml.contains("toast_local_0"))
                assertNotNull(zip.getEntry("res/xml/appfilter.xml"))
                assertNotNull(zip.getEntry("res/xml/drawable.xml"))
                assertNotNull(zip.getEntry("res/drawable-nodpi-v4/toast_local_0.png"))
                assertNotNull(zip.getEntry("res/drawable-nodpi-v4/toast_local_12287.png"))
            }

            // Generate temporary self-signed RSA cert for v2 signing verification.
            val kpGen = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
            val kp = kpGen.generateKeyPair()
            val now = System.currentTimeMillis()
            val subject = X500Name("CN=toast-test, O=Toast")
            val certBuilder = JcaX509v3CertificateBuilder(
                subject,
                BigInteger.ONE,
                Date(now - 60_000L),
                Date(now + 86_400_000L),
                subject,
                kp.public,
            )
            val signer = JcaContentSignerBuilder("SHA256withRSA").build(kp.private)
            val cert = JcaX509CertificateConverter().getCertificate(certBuilder.build(signer))

            CustomApkPacker.signApk(unsigned, signed, kp.private, cert.encoded)
            assertTrue(signed.isFile && signed.length() > unsigned.length())
            val raw = signed.readBytes()
            val magicPos = String(raw, Charsets.ISO_8859_1).indexOf("APK Sig Block 42")
            assertTrue("APK v2 signing block magic must be present", magicPos > 0)
            ZipFile(signed).use { zip ->
                val arsc = zip.getEntry("resources.arsc")
                assertNotNull("resources.arsc must exist", arsc)
                assertEquals("resources.arsc must be STORED", ZipEntry.STORED, arsc.method)
                assertEquals("resources.arsc size must match compressedSize", arsc.size, arsc.compressedSize)
            }
            // Verify local file header payload offset for resources.arsc is 4-byte aligned.
            fun u16(off: Int): Int = (raw[off].toInt() and 0xFF) or ((raw[off + 1].toInt() and 0xFF) shl 8)
            fun u32(off: Int): Long =
                (raw[off].toLong() and 0xFFL) or
                    ((raw[off + 1].toLong() and 0xFFL) shl 8) or
                    ((raw[off + 2].toLong() and 0xFFL) shl 16) or
                    ((raw[off + 3].toLong() and 0xFFL) shl 24)
            var pos = 0
            var foundArsc = false
            while (pos + 30 <= raw.size && u32(pos) == 0x04034B50L) {
                val method = u16(pos + 8)
                val compSize = u32(pos + 18)
                val nameLen = u16(pos + 26)
                val extraLen = u16(pos + 28)
                val name = String(raw, pos + 30, nameLen, Charsets.UTF_8)
                val dataOff = pos + 30 + nameLen + extraLen
                if (name == "resources.arsc") {
                    assertEquals("resources.arsc local header method must be STORED", 0, method)
                    assertEquals("resources.arsc payload offset must be 4-byte aligned", 0, dataOff % 4)
                    foundArsc = true
                    break
                }
                pos = (dataOff + compSize).toInt()
            }
            assertTrue("resources.arsc local file header must be found", foundArsc)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun writeUnsignedApkMappedSharesSlotsAcrossComponents() {
        val tplCandidates = listOf(
            File("online/assets/custom_tusi.dat"),
            File("src/main/assets/custom_tusi.dat"),
            File("app/src/main/assets/custom_tusi.dat"),
        )
        val tplFile = tplCandidates.firstOrNull { it.isFile }
        assertNotNull("custom_tusi.dat must exist", tplFile)
        val bundle = tplFile!!.inputStream().use { CustomApkPacker.readTemplateBundle(it) }

        val dir = Files.createTempDirectory("custom-apk-mapped-test").toFile()
        try {
            val unsigned = File(dir, "unsigned.apk")
            val mapping = linkedMapOf(
                "com.a/Main1" to 0,
                "com.a/Main2" to 0,
                "com.b/Main1" to 1,
                "com.b/Main2" to 1,
                "com.b/Main3" to 1,
            )
            val written = CustomApkPacker.writeUnsignedApkMapped(
                bundle = bundle,
                unsignedOut = unsigned,
                launcherIconPng = bundle.placeholderPng,
                slotPngs = listOf(bundle.placeholderPng, bundle.placeholderPng),
                componentToSlotIndex = mapping,
            )
            assertEquals(2, written)
            ZipFile(unsigned).use { zip ->
                val xml = zip.getInputStream(zip.getEntry("assets/appfilter.xml")).bufferedReader().readText()
                for (comp in mapping.keys) {
                    assertTrue("missing component $comp", xml.contains("ComponentInfo{$comp}"))
                }
                assertTrue(xml.contains("""drawable="toast_local_0""""))
                assertTrue(xml.contains("""drawable="toast_local_1""""))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun resolveCoreExtrasPrioritizesT1ExcludesInstalledAndHonorsSeries() {
        val pack = CatalogPackMeta(
            id = "toast",
            name = "吐司拟物",
            shortName = "拟物",
            mode = "full",
            mainCount = 3,
            seriesCount = 1,
            expectedSeriesCount = 1,
            version = "1.0.0",
            downloadUrl = "",
            hasSeries = true,
            isGlass = false,
            isFangwu = false,
            needsDarkBg = false,
            bitIndex = 0,
        )
        val items = listOf(
            CatalogItem(
                id = "item_other",
                name = "Other",
                category = "工具",
                packages = listOf("com.other"),
                tier = "",
                aliases = emptyList(),
                mainMask = 1,
                series = null,
                updatedAtSec = 1L,
            ),
            CatalogItem(
                id = "item_t2",
                name = "T2",
                category = "工具",
                packages = listOf("com.t2"),
                tier = "T2",
                aliases = emptyList(),
                mainMask = 1,
                series = CatalogSeriesRef("video", "影视", "series_item_t2", 1),
                updatedAtSec = 1L,
            ),
            CatalogItem(
                id = "item_t1",
                name = "T1",
                category = "社交",
                packages = listOf("com.t1", "com.t1.installed"),
                tier = "T1",
                aliases = emptyList(),
                mainMask = 1,
                series = null,
                updatedAtSec = 1L,
            ),
        )
        val catalog = CatalogData("", listOf(pack), emptyList(), emptyList(), items)
        val mapping = MappingBundle(
            schemaVersion = 1,
            updatedAt = "",
            componentToDrawable = mapOf(
                "com.t1/A" to "item_t1",
                "com.t1.installed/A" to "item_t1",
                "com.t2/A" to "item_t2",
                "com.other/A" to "item_other",
            ),
            packageToDrawable = mapOf("com.t1" to "item_t1", "com.t2" to "item_t2", "com.other" to "item_other"),
            aliases = emptyMap(),
            regionByPackage = emptyMap(),
            brandColors = emptyMap(),
        )
        val recipe = MixRecipe(
            id = "r1",
            name = "默认",
            primaryStyleId = "toast",
            enabledSeriesByStyle = mapOf("toast" to setOf("video")),
        )
        val extras = CustomApkPacker.resolveCoreExtras(
            recipe = recipe,
            catalog = catalog,
            mapping = mapping,
            excludedComponents = setOf("com.t1.installed/A"),
            excludedPackages = setOf("com.t1.installed"),
        )
        assertEquals(listOf("item_t1", "item_t2"), extras.map { it.itemId })
        assertEquals(listOf("com.t1/A"), extras[0].components)
        assertEquals(listOf("com.t1"), extras[0].packages)
        assertEquals(IconAssetKind.MAIN, extras[0].key.kind)
        assertEquals(IconAssetKind.SERIES, extras[1].key.kind)
        assertEquals("series_item_t2", extras[1].key.iconId)

        val fullExtras = CustomApkPacker.resolveCoreExtras(
            recipe = recipe,
            catalog = catalog,
            mapping = mapping,
            excludedComponents = setOf("com.t1.installed/A"),
            excludedPackages = setOf("com.t1.installed"),
            includeFullCatalog = true,
        )
        assertEquals(listOf("item_t1", "item_t2", "item_other"), fullExtras.map { it.itemId })
    }

    @Test
    fun resolveCoreExtrasRanksComponentSystemAliasesAndDailyCategories() {
        assertEquals(4000, CustomApkPacker.DEFAULT_COMMON_EXTRA_LIMIT)
        val pack = CatalogPackMeta(
            id = "toast",
            name = "吐司拟物",
            shortName = "拟物",
            mode = "full",
            mainCount = 8,
            seriesCount = 1,
            expectedSeriesCount = 1,
            version = "1.0.0",
            downloadUrl = "",
            hasSeries = true,
            isGlass = false,
            isFangwu = false,
            needsDarkBg = false,
            bitIndex = 0,
        )
        val items = listOf(
            CatalogItem("it_tool", "Tool", "工具", listOf("com.tool.x"), "", emptyList(), 1, null, 1L),
            CatalogItem("it_social", "Social", "社交", listOf("com.social.x"), "", emptyList(), 1, null, 1L),
            CatalogItem("it_alias", "Alias", "工具", listOf("com.alias.x"), "", listOf("别名"), 1, null, 1L),
            CatalogItem("it_multi", "Multi", "工具", listOf("com.multi.x"), "", emptyList(), 1, null, 1L),
            CatalogItem("it_series", "Series", "工具", listOf("com.series.x"), "", emptyList(), 1, CatalogSeriesRef("video", "影视", "s_video", 1), 1L),
            CatalogItem("it_sys_comp", "SysComp", "工具", emptyList(), "", emptyList(), 1, null, 1L),
            CatalogItem("it_t2", "T2", "工具", listOf("com.t2.x"), "T2", emptyList(), 1, null, 1L),
            CatalogItem("it_t1", "T1", "工具", listOf("com.t1.x"), "T1", emptyList(), 1, null, 1L),
        )
        val catalog = CatalogData("", listOf(pack), emptyList(), emptyList(), items)
        val mapping = MappingBundle(
            schemaVersion = 1,
            updatedAt = "",
            componentToDrawable = mapOf(
                "com.android.sysonly/Main" to "it_sys_comp",
                "com.multi.x/A" to "it_multi",
                "com.multi.x/B" to "it_multi",
            ),
            packageToDrawable = emptyMap(),
            aliases = emptyMap(),
            regionByPackage = emptyMap(),
            brandColors = emptyMap(),
        )
        val recipe = MixRecipe(id = "r1", name = "默认", primaryStyleId = "toast")
        val extras = CustomApkPacker.resolveCoreExtras(
            recipe = recipe,
            catalog = catalog,
            mapping = mapping,
            excludedComponents = emptySet(),
            excludedPackages = emptySet(),
        )
        assertEquals(
            listOf("it_t1", "it_t2", "it_sys_comp", "it_series", "it_multi", "it_alias", "it_social"),
            extras.map { it.itemId },
        )
    }

    @Test
    fun keepOriginalExcludesAliasComponentsAndSuppressesGlobalApkMask() {
        val clockApp = com.alice.tusi.catalog.InstalledAppEntry(
            packageName = "com.android.BBKClock",
            activityName = ".Timer",
            label = "时钟",
        )
        val calApp = com.alice.tusi.catalog.InstalledAppEntry(
            packageName = "com.bbk.calendar",
            activityName = "com.bbk.calendar.MainActivity",
            label = "日历",
        )
        val excl = CustomApkPacker.collectKeepOriginalExclusions(
            listOf(
                clockApp to ResolvedIconSource.KeepOriginal,
                calApp to ResolvedIconSource.KeepOriginal,
            ),
        )
        assertTrue(excl.hasKeepOriginal)
        assertTrue("com.android.bbkclock" in excl.packagesLower)
        assertTrue("com.android.deskclock" in excl.packagesLower)
        assertTrue("com.bbk.calendar" in excl.packagesLower)
        assertTrue("com.android.calendar" in excl.packagesLower)
        assertTrue("com.android.bbkclock.timer" in excl.activitiesLower)

        val pack = CatalogPackMeta(
            id = "toast",
            name = "吐司拟物",
            shortName = "拟物",
            mode = "full",
            mainCount = 3,
            seriesCount = 0,
            expectedSeriesCount = 0,
            version = "1.0.0",
            downloadUrl = "",
            hasSeries = false,
            isGlass = false,
            isFangwu = false,
            needsDarkBg = false,
            bitIndex = 0,
        )
        val items = listOf(
            CatalogItem("it_clock", "时钟", "系统", listOf("com.android.deskclock"), "T1", emptyList(), 1, null, 1L),
            CatalogItem("it_cal", "日历", "系统", listOf("com.bbk.calendar"), "T1", emptyList(), 1, null, 1L),
            CatalogItem("it_ok", "其他", "社交", listOf("com.example.ok"), "T1", emptyList(), 1, null, 1L),
        )
        val catalog = CatalogData("", listOf(pack), emptyList(), emptyList(), items)
        val mapping = MappingBundle(
            schemaVersion = 1,
            updatedAt = "",
            componentToDrawable = mapOf(
                "com.android.deskclock/com.android.BBKClock.Timer" to "it_clock",
                "com.bbk.calendar/com.bbk.calendar.AltActivity" to "it_cal",
                "com.example.ok/com.example.ok.Main" to "it_ok",
            ),
            packageToDrawable = mapOf(
                "com.android.deskclock" to "it_clock",
                "com.bbk.calendar" to "it_cal",
                "com.example.ok" to "it_ok",
            ),
            aliases = emptyMap(),
            regionByPackage = emptyMap(),
            brandColors = emptyMap(),
        )
        val recipe = MixRecipe(id = "r1", name = "默认", primaryStyleId = "toast")
        val commonExtras = CustomApkPacker.resolveCoreExtras(
            recipe = recipe,
            catalog = catalog,
            mapping = mapping,
            excludedComponents = emptySet(),
            excludedPackages = excl.packagesLower,
            includeFullCatalog = false,
            excludedActivities = excl.activitiesLower,
        )
        assertEquals(listOf("it_ok"), commonExtras.map { it.itemId })

        val fullExtras = CustomApkPacker.resolveCoreExtras(
            recipe = recipe,
            catalog = catalog,
            mapping = mapping,
            excludedComponents = emptySet(),
            excludedPackages = excl.packagesLower,
            includeFullCatalog = true,
            excludedActivities = excl.activitiesLower,
        )
        assertEquals(listOf("it_ok"), fullExtras.map { it.itemId })

        assertTrue(CustomApkPacker.shouldEmitGlobalApkMask(maskEnabled = true, hasKeepOriginal = false))
        assertFalse(CustomApkPacker.shouldEmitGlobalApkMask(maskEnabled = true, hasKeepOriginal = true))
        assertFalse(CustomApkPacker.shouldEmitGlobalApkMask(maskEnabled = false, hasKeepOriginal = false))
    }

    @Test
    fun patchManifestLabelRewritesDynamicStyleNameCleanly() {
        val tplCandidates = listOf(
            File("online/assets/custom_tusi.dat"),
            File("src/main/assets/custom_tusi.dat"),
            File("app/src/main/assets/custom_tusi.dat"),
        )
        val tplFile = tplCandidates.firstOrNull { it.isFile }
        assertNotNull("custom_tusi.dat must exist", tplFile)
        val bundle = tplFile!!.inputStream().use { CustomApkPacker.readTemplateBundle(it) }

        val origAxml = bundle.entries.first { it.first == "AndroidManifest.xml" }.second
        val patchedAxml = CustomApkPacker.patchManifestLabel(origAxml, CustomApkPacker.TEMPLATE_APP_LABEL, "吐司轻拟物 · 自选")
        assertEquals("AXML size must stay 4-byte aligned", 0, patchedAxml.size % 4)
        val fileSizeHeader = java.nio.ByteBuffer.wrap(patchedAxml).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(4)
        assertEquals("AXML header fileSize must match array length", patchedAxml.size, fileSizeHeader)
        val text = patchedAxml.toString(Charsets.UTF_16LE)
        assertTrue("patched manifest must contain 吐司轻拟物 · 自选", text.contains("吐司轻拟物 · 自选"))
        assertTrue("patched manifest must not retain old label", !text.contains("吐司自选\u0000"))

        val dir = Files.createTempDirectory("custom-apk-label-test").toFile()
        try {
            val unsigned = File(dir, "unsigned.apk")
            val written = CustomApkPacker.writeUnsignedApkMapped(
                bundle = bundle,
                unsignedOut = unsigned,
                launcherIconPng = bundle.placeholderPng,
                slotPngs = listOf(bundle.placeholderPng),
                componentToSlotIndex = mapOf("com.tencent.mm/com.tencent.mm.ui.LauncherUI" to 0),
                appLabel = "吐司轻拟物 · 自选",
            )
            assertEquals(1, written)
            ZipFile(unsigned).use { zip ->
                val arsc = zip.getEntry("resources.arsc")
                assertEquals(ZipEntry.STORED, arsc.method)
                val mfBytes = zip.getInputStream(zip.getEntry("AndroidManifest.xml")).readBytes()
                assertTrue(mfBytes.toString(Charsets.UTF_16LE).contains("吐司轻拟物 · 自选"))
            }
            val dumpPath = System.getProperty("tusi.dumpPatchedApk")
            if (!dumpPath.isNullOrBlank()) {
                unsigned.copyTo(File(dumpPath), overwrite = true)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun customPackageNameForStyleHandlesAliasesAndFutureStyles() {
        assertEquals("com.alice.tusi.custom.toast", CustomApkPacker.customPackageNameForStyle("toast"))
        assertEquals("com.alice.tusi.custom.crystal", CustomApkPacker.customPackageNameForStyle("ios6"))
        assertEquals("com.alice.tusi.custom.s_3d_clay", CustomApkPacker.customPackageNameForStyle("3d-clay"))
        assertEquals("com.alice.tusi.custom.s_default", CustomApkPacker.customPackageNameForStyle("default"))
        assertEquals("com.alice.tusi.custom.neo_retro", CustomApkPacker.customPackageNameForStyle("Neo-Retro"))
        assertEquals("com.alice.tusi.custom", CustomApkPacker.customPackageNameForStyle("   "))
        assertTrue(CustomApkPacker.isCustomPackPackage("com.alice.tusi.custom"))
        assertTrue(CustomApkPacker.isCustomPackPackage("com.alice.tusi.custom.light"))
        assertTrue(!CustomApkPacker.isCustomPackPackage("com.alice.tusi.customizer"))
    }

    @Test
    fun patchResourcesAndManifestPackageNameProducesAlignedCoexistingApk() {
        val tplCandidates = listOf(
            File("online/assets/custom_tusi.dat"),
            File("src/main/assets/custom_tusi.dat"),
            File("app/src/main/assets/custom_tusi.dat"),
        )
        val tplFile = tplCandidates.firstOrNull { it.isFile }
        assertNotNull("custom_tusi.dat must exist", tplFile)
        val bundle = tplFile!!.inputStream().use { CustomApkPacker.readTemplateBundle(it) }

        val origArsc = bundle.entries.first { it.first == "resources.arsc" }.second
        val targetPkg = CustomApkPacker.customPackageNameForStyle("light")
        val patchedArsc = CustomApkPacker.patchResourcesPackageName(origArsc, CustomApkPacker.TEMPLATE_PACKAGE_NAME, targetPkg)
        assertEquals("ARSC byte length must remain unchanged", origArsc.size, patchedArsc.size)
        val arscStr = patchedArsc.toString(Charsets.UTF_16LE)
        assertTrue("patched ARSC must contain $targetPkg", arscStr.contains("$targetPkg\u0000"))

        val shorterPkg = "com.alice.tusi.custom.a"
        val patchedShort = CustomApkPacker.patchResourcesPackageName(origArsc, CustomApkPacker.TEMPLATE_PACKAGE_NAME, shorterPkg)
        assertEquals(origArsc.size, patchedShort.size)
        assertTrue(patchedShort.toString(Charsets.UTF_16LE).contains("$shorterPkg\u0000"))

        val dir = Files.createTempDirectory("custom-apk-coexist-test").toFile()
        try {
            val unsigned = File(dir, "unsigned.apk")
            val written = CustomApkPacker.writeUnsignedApkMapped(
                bundle = bundle,
                unsignedOut = unsigned,
                launcherIconPng = bundle.placeholderPng,
                slotPngs = listOf(bundle.placeholderPng),
                componentToSlotIndex = mapOf("com.tencent.mm/com.tencent.mm.ui.LauncherUI" to 0),
                appLabel = "吐司轻拟物 · 自选",
                packageName = targetPkg,
            )
            assertEquals(1, written)
            ZipFile(unsigned).use { zip ->
                val arsc = zip.getEntry("resources.arsc")
                assertEquals(ZipEntry.STORED, arsc.method)
                val mfBytes = zip.getInputStream(zip.getEntry("AndroidManifest.xml")).readBytes()
                val mfText = mfBytes.toString(Charsets.UTF_16LE)
                assertTrue(mfText.contains(targetPkg))
                assertTrue(mfText.contains("吐司轻拟物 · 自选"))
                val arscBytes = zip.getInputStream(arsc).readBytes()
                assertTrue(arscBytes.toString(Charsets.UTF_16LE).contains("$targetPkg\u0000"))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun safeStyleSegmentPreventsCollisionsAndTrailingUnderscore() {
        val defSeg = CustomApkPacker.safeStyleSegment("default")
        val sDefSeg = CustomApkPacker.safeStyleSegment("s_default")
        assertEquals("s_default", defSeg)
        assertNotEquals(defSeg, sDefSeg)
        assertTrue(sDefSeg.matches(Regex("^[a-z][a-z0-9_]{0,31}$")))
        assertFalse(sDefSeg.endsWith("_"))

        val claySeg = CustomApkPacker.safeStyleSegment("3d-clay")
        val sClaySeg = CustomApkPacker.safeStyleSegment("s_3d_clay")
        assertEquals("s_3d_clay", claySeg)
        assertNotEquals(claySeg, sClaySeg)
        assertTrue(sClaySeg.matches(Regex("^[a-z][a-z0-9_]{0,31}$")))

        val longA = CustomApkPacker.safeStyleSegment("a".repeat(25) + "_bcdefghij")
        val longB = CustomApkPacker.safeStyleSegment("a".repeat(25) + "_bcdefghik")
        assertNotEquals(longA, longB)
        assertTrue(longA.length <= 32 && !longA.endsWith("_"))
        assertTrue(longB.length <= 32 && !longB.endsWith("_"))
    }

    @Test
    fun apkProviderAllowsPerStyleCustomNamesAndTracksActiveShas() {
        assertTrue(ApkInstallProvider.isAllowedFileName("custom_pack.apk"))
        assertTrue(ApkInstallProvider.isAllowedFileName("custom_pack_toast.apk"))
        assertTrue(ApkInstallProvider.isAllowedFileName("custom_pack_s_3d_clay.apk"))
        assertFalse(ApkInstallProvider.isAllowedFileName("custom_pack_.apk"))
        assertFalse(ApkInstallProvider.isAllowedFileName("custom_pack_1bad.apk"))
        assertFalse(ApkInstallProvider.isAllowedFileName("custom_pack_../evil.apk"))
        assertFalse(ApkInstallProvider.isAllowedFileName("custom_pack_A.apk"))
        assertFalse(ApkInstallProvider.isAllowedFileName("custom_pack_${"a".repeat(33)}.apk"))

        val sha = "b".repeat(64)
        ApkInstallProvider.markActiveInstallSha(sha)
        assertTrue("$sha.apk" in ApkInstallProvider.activeInstallFileNames())
        ApkInstallProvider.unmarkActiveInstallSha(sha)
        assertFalse("$sha.apk" in ApkInstallProvider.activeInstallFileNames())
    }

    @Test
    fun validatePackageNameTruncateSurrogateAndManifestBounds() {
        assertEquals("com.alice.tusi.custom.toast", CustomApkPacker.validateCustomPackageName("com.alice.tusi.custom.toast"))
        var threwPkg = false
        try {
            CustomApkPacker.validateCustomPackageName("invalid_single_segment")
        } catch (_: IOException) {
            threwPkg = true
        }
        assertTrue(threwPkg)

        threwPkg = false
        try {
            CustomApkPacker.validateCustomPackageName("com." + "a".repeat(130))
        } catch (_: IOException) {
            threwPkg = true
        }
        assertTrue(threwPkg)

        // Emoji surrogate pair at cut boundary must not leave dangling high surrogate.
        val withEmoji = "a".repeat(63) + "\uD83D\uDE00"
        val truncated = CustomApkPacker.truncateUtf16Safe(withEmoji, 64)
        assertEquals(63, truncated.length)
        assertFalse(Character.isHighSurrogate(truncated.last()))

        // Out-of-bounds string pool offset must throw IOException rather than OOB crash.
        val badAxml = ByteArray(64)
        val bb = ByteBuffer.wrap(badAxml).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(0, 0x0003)
        bb.putShort(2, 8)
        bb.putInt(4, badAxml.size)
        bb.putShort(8, 0x0001)
        bb.putShort(10, 28)
        bb.putInt(12, 48)
        bb.putInt(16, 1) // stringCount
        bb.putInt(20, 0) // stylesCount
        bb.putInt(24, 0) // UTF-16
        bb.putInt(28, 32) // stringsStart
        bb.putInt(36, 9999) // bad offset
        var threwBounds = false
        try {
            CustomApkPacker.patchManifestStrings(badAxml, mapOf("a" to "b"))
        } catch (_: IOException) {
            threwBounds = true
        }
        assertTrue(threwBounds)
    }

    @Test
    fun pngBundleExporterRejectsUnsafeZipEntryNames() {
        assertTrue(PngBundleExporter.isSafeEntryBase("com.tencent.mm"))
        assertTrue(PngBundleExporter.isSafeEntryBase("com.example.app_v2-beta"))
        assertFalse(PngBundleExporter.isSafeEntryBase("../evil"))
        assertFalse(PngBundleExporter.isSafeEntryBase("com..evil"))
        assertFalse(PngBundleExporter.isSafeEntryBase("a/b"))
        assertFalse(PngBundleExporter.isSafeEntryBase("a\\b"))
        assertFalse(PngBundleExporter.isSafeEntryBase("com.evil app"))
        assertFalse(PngBundleExporter.isSafeEntryBase(""))
    }

    @Test
    fun signApkUsesAtomicRenameAndDoesNotLeakTempOnCancel() {
        val dir = Files.createTempDirectory("custom-apk-cancel-test").toFile()
        try {
            val unsigned = File(dir, "unsigned.apk").apply { writeBytes(ByteArray(32)) }
            val signed = File(dir, "signed.apk")
            val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val now = System.currentTimeMillis()
            val subject = X500Name("CN=toast-test, O=Toast")
            val cert = JcaX509CertificateConverter().getCertificate(
                JcaX509v3CertificateBuilder(
                    subject, BigInteger.ONE, Date(now - 60_000L), Date(now + 86_400_000L), subject, kp.public,
                ).build(JcaContentSignerBuilder("SHA256withRSA").build(kp.private)),
            )
            var threw = false
            try {
                CustomApkPacker.signApk(unsigned, signed, kp.private, cert.encoded, AtomicBoolean(true))
            } catch (_: Exception) {
                threw = true
            }
            assertTrue(threw)
            assertFalse(signed.exists())
            assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".signing") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun loadAssetBatchHonorsCancellationFlag() {
        val calls = java.util.concurrent.atomic.AtomicInteger(0)
        var threw = false
        try {
            runBlocking {
                CustomApkPacker.loadAssetBatchWithLoader(
                    keys = listOf(com.alice.tusi.catalog.IconAssetKey("toast", IconAssetKind.MAIN, "toast_self")),
                    cancelled = AtomicBoolean(true),
                ) {
                    calls.incrementAndGet()
                    byteArrayOf(1)
                }
            }
        } catch (_: IOException) {
            threw = true
        }
        assertTrue(threw)
        assertEquals(0, calls.get())
    }

    @Test
    fun writeUnsignedApkMappedEmitsStaticMaskLayersAndAppFilterTags() {
        val tplCandidates = listOf(
            File("online/assets/custom_tusi.dat"),
            File("src/main/assets/custom_tusi.dat"),
            File("app/src/main/assets/custom_tusi.dat"),
        )
        val tplFile = tplCandidates.firstOrNull { it.isFile }
        assertNotNull("custom_tusi.dat must exist", tplFile)
        val bundle = tplFile!!.inputStream().use { CustomApkPacker.readTemplateBundle(it) }

        val backPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 11)
        val cutPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 22)
        val uponPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 33)

        val dir = Files.createTempDirectory("custom-apk-mask-test").toFile()
        try {
            // 1. Full 3-layer static mask
            val fullOut = File(dir, "full_mask.apk")
            CustomApkPacker.writeUnsignedApkMapped(
                bundle = bundle,
                unsignedOut = fullOut,
                launcherIconPng = bundle.placeholderPng,
                slotPngs = listOf(bundle.placeholderPng),
                componentToSlotIndex = mapOf("com.example.app/com.example.app.Main" to 0),
                staticMask = CustomApkPacker.StaticMaskAssets(
                    backPng = backPng,
                    maskPng = cutPng,
                    uponPng = uponPng,
                    scaleFactor = "0.64",
                ),
            )
            ZipFile(fullOut).use { zip ->
                val afBytes = zip.getInputStream(zip.getEntry("assets/appfilter.xml")).readBytes()
                val afText = afBytes.toString(Charsets.UTF_8)
                assertTrue(afText.contains("""<iconback img1="toast_mask_back" />"""))
                assertTrue(afText.contains("""<iconmask img1="toast_mask_cut" />"""))
                assertTrue(afText.contains("""<iconupon img1="toast_mask_upon" />"""))
                assertTrue(afText.contains("""<scale factor="0.64" />"""))

                // Round-trip via PackMapping to confirm binary res/xml/appfilter.xml keeps all mask tags.
                val roundTripped = PackMapping(
                    ByteArrayInputStream(afBytes),
                    emptyMap(),
                    emptyMap(),
                    emptySet(),
                ).textXml().toString(Charsets.UTF_8)
                assertTrue(roundTripped.contains("""<iconback img1="toast_mask_back""""))
                assertTrue(roundTripped.contains("""<iconmask img1="toast_mask_cut""""))
                assertTrue(roundTripped.contains("""<iconupon img1="toast_mask_upon""""))
                assertTrue(roundTripped.contains("""<scale factor="0.64""""))

                val binAf = zip.getInputStream(zip.getEntry("res/xml/appfilter.xml")).readBytes()
                assertTrue("binary appfilter.xml must be non-empty AXML", binAf.size > 32)
                val binAfUtf8 = binAf.toString(Charsets.UTF_8)
                assertTrue(binAfUtf8.contains("iconback"))
                assertTrue(binAfUtf8.contains("iconmask"))
                assertTrue(binAfUtf8.contains("iconupon"))
                assertTrue(binAfUtf8.contains("toast_mask_back"))
                assertTrue(binAfUtf8.contains("toast_mask_cut"))
                assertTrue(binAfUtf8.contains("toast_mask_upon"))

                assertArrayEquals(backPng, zip.getInputStream(zip.getEntry("res/drawable-nodpi-v4/toast_mask_back.png")).readBytes())
                assertArrayEquals(cutPng, zip.getInputStream(zip.getEntry("res/drawable-nodpi-v4/toast_mask_cut.png")).readBytes())
                assertArrayEquals(uponPng, zip.getInputStream(zip.getEntry("res/drawable-nodpi-v4/toast_mask_upon.png")).readBytes())
                assertFalse(backPng.contentEquals(bundle.placeholderPng))

                val drawableText = zip.getInputStream(zip.getEntry("assets/drawable.xml")).bufferedReader().readText()
                assertFalse("drawable.xml must not list mask slots", drawableText.contains("toast_mask_"))
            }

            // 2. Partial layers (no back layer)
            val partialOut = File(dir, "partial_mask.apk")
            CustomApkPacker.writeUnsignedApkMapped(
                bundle = bundle,
                unsignedOut = partialOut,
                launcherIconPng = bundle.placeholderPng,
                slotPngs = listOf(bundle.placeholderPng),
                componentToSlotIndex = mapOf("com.example.app/com.example.app.Main" to 0),
                staticMask = CustomApkPacker.StaticMaskAssets(
                    backPng = null,
                    maskPng = cutPng,
                    uponPng = uponPng,
                    scaleFactor = "0.96",
                ),
            )
            ZipFile(partialOut).use { zip ->
                val afText = zip.getInputStream(zip.getEntry("assets/appfilter.xml")).bufferedReader().readText()
                assertFalse(afText.contains("<iconback "))
                assertTrue(afText.contains("""<iconmask img1="toast_mask_cut" />"""))
                assertTrue(afText.contains("""<iconupon img1="toast_mask_upon" />"""))
                assertTrue(afText.contains("""<scale factor="0.96" />"""))
                assertArrayEquals(bundle.placeholderPng, zip.getInputStream(zip.getEntry("res/drawable-nodpi-v4/toast_mask_back.png")).readBytes())
                assertArrayEquals(cutPng, zip.getInputStream(zip.getEntry("res/drawable-nodpi-v4/toast_mask_cut.png")).readBytes())
                assertArrayEquals(uponPng, zip.getInputStream(zip.getEntry("res/drawable-nodpi-v4/toast_mask_upon.png")).readBytes())
            }

            // 3. No staticMask emits zero mask tags
            val noMaskOut = File(dir, "no_mask.apk")
            CustomApkPacker.writeUnsignedApkMapped(
                bundle = bundle,
                unsignedOut = noMaskOut,
                launcherIconPng = bundle.placeholderPng,
                slotPngs = listOf(bundle.placeholderPng),
                componentToSlotIndex = mapOf("com.example.app/com.example.app.Main" to 0),
            )
            ZipFile(noMaskOut).use { zip ->
                val afText = zip.getInputStream(zip.getEntry("assets/appfilter.xml")).bufferedReader().readText()
                assertFalse(afText.contains("<iconback "))
                assertFalse(afText.contains("<iconmask "))
                assertFalse(afText.contains("<iconupon "))
                assertArrayEquals(bundle.placeholderPng, zip.getInputStream(zip.getEntry("res/drawable-nodpi-v4/toast_mask_back.png")).readBytes())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun invertMaskAlphaPixelsConvertsPositiveMaskToDstOut() {
        val pixels = intArrayOf(
            0x00000000, // exterior (alpha=0) -> opaque black (0xFF000000)
            0xFF123456.toInt(), // interior (alpha=255) -> transparent (0x00000000)
            0x40ABCDEF, // semi-transparent (alpha=64) -> alpha=191 black (0xBF000000)
        )
        UnadaptedIconMask.invertMaskAlphaPixels(pixels)
        assertEquals(0xFF000000.toInt(), pixels[0])
        assertEquals(0x00000000, pixels[1])
        assertEquals(0xBF000000.toInt(), pixels[2])
    }

    @Test
    fun maskStyleEffectsCoversAll31StylesAndPreservesLegibility() {
        val allStyles = listOf(
            "blackgold", "braun", "clear", "clearvoxel", "crossstitch",
            "dotmatrix", "doodle", "fangwu", "glass", "ios6",
            "irasutoya", "kcute", "layer", "light", "line",
            "liuli", "mac84", "minimal", "nook", "origami",
            "perler", "plush", "push", "sketch", "spatial",
            "stainedglass", "sticker", "sugar", "toast", "voxel", "win95",
        )
        assertTrue(com.alice.toast.MaskStyleEffects.preservesOwnPalette("blackgold"))
        assertTrue(com.alice.toast.MaskStyleEffects.preservesOwnPalette("braun"))
        assertTrue(com.alice.toast.MaskStyleEffects.preservesOwnPalette("clear"))
        assertTrue(com.alice.toast.MaskStyleEffects.preservesOwnPalette("line"))
        assertTrue(com.alice.toast.MaskStyleEffects.preservesOwnPalette("mac84"))
        assertFalse(com.alice.toast.MaskStyleEffects.preservesOwnPalette("glass"))
        assertFalse(com.alice.toast.MaskStyleEffects.preservesOwnPalette("toast"))
        assertFalse(com.alice.toast.MaskStyleEffects.preservesOwnPalette("minimal"))

        assertTrue(com.alice.toast.MaskStyleEffects.isPlatelessLocal("clear"))
        assertTrue(com.alice.toast.MaskStyleEffects.isPlatelessLocal("line"))
        assertTrue(com.alice.toast.MaskStyleEffects.isPlatelessLocal("glass"))
        assertFalse(com.alice.toast.MaskStyleEffects.isPlatelessLocal("toast"))
        assertFalse(com.alice.toast.MaskStyleEffects.isPlatelessLocal("blackgold"))

        val w = 32
        val h = 32
        val unknown = IntArray(w * h) { 0xFFFF0000.toInt() }
        assertFalse(com.alice.toast.MaskStyleEffects.applyStylePixels(unknown, w, h, "nonexistent_style"))

        for (style in allStyles) {
            val px = IntArray(w * h) { idx ->
                val x = idx % w
                val y = idx / w
                if (x == 0 && y == 0) 0 else if (x in 12..19 && y in 12..19) 0xFFFFFFFF.toInt() else 0xFFE53935.toInt()
            }
            assertTrue("style $style must be handled", com.alice.toast.MaskStyleEffects.applyStylePixels(px, w, h, style))
            if (style != "mac84") {
                assertEquals("style $style must preserve alpha=0 corner", 0, (px[0] ushr 24) and 0xFF)
            }
        }

        // Clear: strips solid red bg to alpha=0 and emits pure #FFFFFF foreground.
        val clearPx = IntArray(w * h) { idx ->
            val x = idx % w; val y = idx / w
            if (x in 13..18 && y in 13..18) 0xFFFFFFFF.toInt() else 0xFFE53935.toInt()
        }
        assertTrue(com.alice.toast.MaskStyleEffects.applyStylePixels(clearPx, w, h, "clear"))
        assertEquals(0, (clearPx[2 * w + 2] ushr 24) and 0xFF)
        assertTrue(((clearPx[15 * w + 15] ushr 24) and 0xFF) > 200)
        assertEquals(0x00FFFFFF, clearPx[15 * w + 15] and 0x00FFFFFF)

        // Line: extracts hollow pure-white edges leaving solid bg transparent.
        val linePx = IntArray(w * h) { idx ->
            val x = idx % w; val y = idx / w
            if (x in 12..19 && y in 12..19) 0xFF1A1A1A.toInt() else 0xFFFFD000.toInt()
        }
        assertTrue(com.alice.toast.MaskStyleEffects.applyStylePixels(linePx, w, h, "line"))
        assertEquals(0, (linePx[2 * w + 2] ushr 24) and 0xFF)
        assertEquals(0x00FFFFFF, linePx[12 * w + 15] and 0x00FFFFFF)

        // Blackgold: strips ANY solid red bg and outputs champagne gold (r > g > b).
        val bgPx = IntArray(w * h) { idx ->
            val x = idx % w; val y = idx / w
            if (x in 13..18 && y in 13..18) 0xFFFFFFFF.toInt() else 0xFFE53935.toInt()
        }
        assertTrue(com.alice.toast.MaskStyleEffects.applyStylePixels(bgPx, w, h, "blackgold"))
        assertEquals(0, (bgPx[2 * w + 2] ushr 24) and 0xFF)
        val gfg = bgPx[15 * w + 15]
        val gr = (gfg ushr 16) and 0xFF; val gg = (gfg ushr 8) and 0xFF; val gb = gfg and 0xFF
        assertTrue("blackgold fg must be opaque champagne gold (r=$gr g=$gg b=$gb)", ((gfg ushr 24) and 0xFF) > 200 && gr > gg && gg > gb)

        // Braun: strips solid yellow bg and outputs matte charcoal (#2C2E30 range).
        val braunPx = IntArray(w * h) { idx ->
            val x = idx % w; val y = idx / w
            if (x in 13..18 && y in 13..18) 0xFF1A1A1A.toInt() else 0xFFFFD000.toInt()
        }
        assertTrue(com.alice.toast.MaskStyleEffects.applyStylePixels(braunPx, w, h, "braun"))
        assertEquals(0, (braunPx[2 * w + 2] ushr 24) and 0xFF)
        val brFg = braunPx[15 * w + 15]
        assertTrue(((brFg ushr 24) and 0xFF) > 200)
        assertTrue("braun fg must be charcoal", ((brFg ushr 16) and 0xFF) < 70)

        // Glass: stays bright vibrant (NO dark smoking!) and strips pure-white card bg.
        val glassColorPx = IntArray(w * h) { 0xFFFF3366.toInt() }
        assertTrue(com.alice.toast.MaskStyleEffects.applyStylePixels(glassColorPx, w, h, "glass"))
        val gc = glassColorPx[15 * w + 15]
        assertTrue("glass must stay bright vivid red", ((gc ushr 16) and 0xFF) > 220)
        val glassWhiteBgPx = IntArray(w * h) { idx ->
            val x = idx % w; val y = idx / w
            if (x in 13..18 && y in 13..18) 0xFF1890FF.toInt() else 0xFFFFFFFF.toInt()
        }
        assertTrue(com.alice.toast.MaskStyleEffects.applyStylePixels(glassWhiteBgPx, w, h, "glass"))
        assertEquals(0, (glassWhiteBgPx[2 * w + 2] ushr 24) and 0xFF)
        assertTrue(((glassWhiteBgPx[15 * w + 15] ushr 24) and 0xFF) > 200)

        // Irasutoya: strictly lineless (no dark outline added at strong interior boundary).
        val iraPx = IntArray(w * h) { idx ->
            val x = idx % w
            if (x < w / 2) 0xFFFFD066.toInt() else 0xFFFFFFFF.toInt()
        }
        assertTrue(com.alice.toast.MaskStyleEffects.applyStylePixels(iraPx, w, h, "irasutoya"))
        val iraEdge = iraPx[16 * w + (w / 2)]
        val iraLum = 0.299 * ((iraEdge ushr 16) and 0xFF) + 0.587 * ((iraEdge ushr 8) and 0xFF) + 0.114 * (iraEdge and 0xFF)
        assertTrue("irasutoya edge must remain bright/lineless ($iraLum)", iraLum > 160.0)

        // Nook: maps pure black to warm espresso cocoa (#463932 range, r > g > b > 0).
        val nookPx = IntArray(w * h) { 0xFF000000.toInt() }
        assertTrue(com.alice.toast.MaskStyleEffects.applyStylePixels(nookPx, w, h, "nook"))
        val nc = nookPx[15 * w + 15]
        val nr = (nc ushr 16) and 0xFF; val ng = (nc ushr 8) and 0xFF; val nb = nc and 0xFF
        assertTrue("nook black must lift toward warm cocoa (r=$nr g=$ng b=$nb)", nr > ng && ng >= nb && nr > 15)

        // Origami: distinct flat facets with different brightness steps.
        val origamiPx = IntArray(w * h) { 0xFF808080.toInt() }
        assertTrue(com.alice.toast.MaskStyleEffects.applyStylePixels(origamiPx, w, h, "origami"))
        val f1 = (origamiPx[4 * w + 24] ushr 16) and 0xFF
        val f2 = (origamiPx[26 * w + 6] ushr 16) and 0xFF
        assertTrue("origami facets must differ in brightness ($f1 vs $f2)", kotlin.math.abs(f1 - f2) > 12)
    }

    @Test
    fun writeUnsignedApkMappedSupportsMoreThan1024Slots() {
        val tplCandidates = listOf(
            File("online/assets/custom_tusi.dat"),
            File("src/main/assets/custom_tusi.dat"),
            File("app/src/main/assets/custom_tusi.dat"),
        )
        val tplFile = tplCandidates.firstOrNull { it.isFile }
        assertNotNull("custom_tusi.dat must exist", tplFile)
        val bundle = tplFile!!.inputStream().use { CustomApkPacker.readTemplateBundle(it) }
        assertTrue("template must hold >1024 slots", bundle.placeholderCount >= 12288)

        val dir = Files.createTempDirectory("custom-apk-1500-test").toFile()
        try {
            val unsigned = File(dir, "unsigned.apk")
            val slotCount = 1500
            val slotPngs = List(slotCount) { bundle.placeholderPng }
            val mapping = LinkedHashMap<String, Int>(slotCount)
            for (i in 0 until slotCount) {
                mapping["com.demo.app$i/com.demo.app$i.Main"] = i
            }
            val written = CustomApkPacker.writeUnsignedApkMapped(
                bundle = bundle,
                unsignedOut = unsigned,
                launcherIconPng = bundle.placeholderPng,
                slotPngs = slotPngs,
                componentToSlotIndex = mapping,
            )
            assertEquals(slotCount, written)
            ZipFile(unsigned).use { zip ->
                val appfilter = zip.getEntry("assets/appfilter.xml")
                assertNotNull(appfilter)
                val xml = zip.getInputStream(appfilter).bufferedReader().readText()
                assertTrue(xml.contains("""drawable="toast_local_1499""""))
                assertNotNull(zip.getEntry("res/drawable-nodpi-v4/toast_local_1499.png"))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun resolveCoreExtrasExpandsCommonIconsBeyondT1T2ByPriority() {
        val pack = CatalogPackMeta(
            id = "toast",
            name = "吐司拟物",
            shortName = "拟物",
            mode = "full",
            mainCount = 6,
            seriesCount = 1,
            expectedSeriesCount = 1,
            version = "1.0.0",
            downloadUrl = "",
            hasSeries = true,
            isGlass = false,
            isFangwu = false,
            needsDarkBg = false,
            bitIndex = 0,
        )
        val items = listOf(
            CatalogItem("item_longtail", "LongTail", "工具", listOf("com.longtail"), "", emptyList(), 1, null, 1L),
            CatalogItem("item_multicomp", "MultiComp", "工具", listOf("com.multi"), "", emptyList(), 1, null, 1L),
            CatalogItem("item_series", "SeriesApp", "视频", listOf("com.ser"), "", emptyList(), 1, CatalogSeriesRef("video", "影视", "series_item_series", 1), 1L),
            CatalogItem("item_sys", "SysApp", "系统", listOf("com.vivo.demo"), "", emptyList(), 1, null, 1L),
            CatalogItem("item_t2", "T2App", "工具", listOf("com.t2"), "T2", emptyList(), 1, null, 1L),
            CatalogItem("item_t1", "T1App", "社交", listOf("com.t1"), "T1", emptyList(), 1, null, 1L),
        )
        val catalog = CatalogData("", listOf(pack), emptyList(), emptyList(), items)
        val mapping = MappingBundle(
            schemaVersion = 1,
            updatedAt = "",
            componentToDrawable = mapOf(
                "com.longtail/A" to "item_longtail",
                "com.multi/A" to "item_multicomp",
                "com.multi/B" to "item_multicomp",
                "com.multi/C" to "item_multicomp",
                "com.ser/A" to "item_series",
                "com.vivo.demo/A" to "item_sys",
                "com.t2/A" to "item_t2",
                "com.t1/A" to "item_t1",
            ),
            packageToDrawable = emptyMap(),
            aliases = emptyMap(),
            regionByPackage = emptyMap(),
            brandColors = emptyMap(),
        )
        val recipe = MixRecipe(id = "r1", name = "默认", primaryStyleId = "toast")

        val allCommon = CustomApkPacker.resolveCoreExtras(
            recipe = recipe,
            catalog = catalog,
            mapping = mapping,
            excludedComponents = emptySet(),
            excludedPackages = emptySet(),
            includeFullCatalog = false,
            commonExtraLimit = 10,
        )
        assertEquals(
            listOf("item_t1", "item_t2", "item_sys", "item_multicomp", "item_series"),
            allCommon.map { it.itemId },
        )

        val capped = CustomApkPacker.resolveCoreExtras(
            recipe = recipe,
            catalog = catalog,
            mapping = mapping,
            excludedComponents = emptySet(),
            excludedPackages = emptySet(),
            includeFullCatalog = false,
            commonExtraLimit = 3,
        )
        assertEquals(listOf("item_t1", "item_t2", "item_sys"), capped.map { it.itemId })
    }

    @Test
    fun customExportIdentityValidationSerializationAndApkPatching() {
        val base = MixRecipe(
            id = "r_coexist",
            name = "暖阳方案",
            primaryStyleId = "toast",
            exportAppLabel = "拟物·暖阳",
            exportPackageName = "com.demo.toast.warm",
        )
        val decoded = MixRecipe.fromJsonString(base.toJsonString(), fallbackId = "fallback")
        assertEquals("拟物·暖阳", decoded.exportAppLabel)
        assertEquals("com.demo.toast.warm", decoded.exportPackageName)
        assertNotEquals(base.copy(exportPackageName = "").fingerprint(), base.fingerprint())
        assertNotEquals(base.copy(exportAppLabel = "").fingerprint(), base.fingerprint())

        val invalidJson = base.toJsonString().replace("com.demo.toast.warm", "bad_pkg")
        assertEquals("", MixRecipe.fromJsonString(invalidJson).exportPackageName)

        assertTrue(CustomApkPacker.validateExportPackageError("") == null)
        assertTrue(CustomApkPacker.validateExportPackageError("com.alice.tusi.custom.toast_warm", "com.alice.tusi") == null)
        assertTrue(CustomApkPacker.validateExportPackageError("com.demo.icons.glass", "com.alice.tusi") == null)
        assertNotNull(CustomApkPacker.validateExportPackageError("com.alice.tusi", "com.alice.tusi"))
        assertNotNull(CustomApkPacker.validateExportPackageError("com.alice.toast"))
        assertNotNull(CustomApkPacker.validateExportPackageError("com.alice.toast.glass"))
        assertNotNull(CustomApkPacker.validateExportPackageError("com.android.system"))
        assertNotNull(CustomApkPacker.validateExportPackageError("com.example.default"))
        assertNotNull(CustomApkPacker.validateExportPackageError("single"))
        assertNotNull(CustomApkPacker.validateExportPackageError("com." + "a".repeat(130)))

        val pack = CatalogPackMeta(
            id = "toast",
            name = "吐司拟物图标包",
            shortName = "拟物",
            mode = "full",
            mainCount = 1,
            seriesCount = 0,
            expectedSeriesCount = 0,
            version = "1.0.0",
            downloadUrl = "",
            hasSeries = false,
            isGlass = false,
            isFangwu = false,
            needsDarkBg = false,
            bitIndex = 0,
        )
        val catalog = CatalogData("", listOf(pack), emptyList(), emptyList(), emptyList())
        assertEquals("拟物·暖阳", CustomApkPacker.resolveCustomAppLabel(base, catalog))
        assertEquals("吐司拟物 · 自选", CustomApkPacker.resolveCustomAppLabel(base.copy(exportAppLabel = ""), catalog))
        assertEquals("com.demo.toast.warm", CustomApkPacker.resolveTargetPackageName(base, "com.alice.tusi"))
        assertEquals(
            "com.alice.tusi.custom.toast_2",
            CustomApkPacker.suggestCoexistPackageName(base, setOf("com.alice.tusi.custom.toast")),
        )
        val customSeg = CustomApkPacker.safeApkFileSegment("com.demo.toast.warm", "toast")
        assertTrue(ApkInstallProvider.isCustomApkName("custom_pack_${customSeg}.apk"))

        val tplCandidates = listOf(
            File("online/assets/custom_tusi.dat"),
            File("src/main/assets/custom_tusi.dat"),
            File("app/src/main/assets/custom_tusi.dat"),
        )
        val tplFile = tplCandidates.firstOrNull { it.isFile }
        assertNotNull("custom_tusi.dat must exist", tplFile)
        val bundle = tplFile!!.inputStream().use { CustomApkPacker.readTemplateBundle(it) }
        val dir = Files.createTempDirectory("custom-apk-identity-test").toFile()
        try {
            val unsigned = File(dir, "unsigned.apk")
            CustomApkPacker.writeUnsignedApk(
                bundle = bundle,
                unsignedOut = unsigned,
                launcherIconPng = bundle.placeholderPng,
                componentToPng = mapOf("com.tencent.mm/com.tencent.mm.ui.LauncherUI" to bundle.placeholderPng),
                appLabel = CustomApkPacker.resolveCustomAppLabel(base, catalog),
                packageName = CustomApkPacker.resolveTargetPackageName(base, "com.alice.tusi"),
            )
            ZipFile(unsigned).use { zip ->
                val manifestText = zip.getInputStream(zip.getEntry("AndroidManifest.xml")).readBytes().toString(Charsets.UTF_16LE)
                val arscText = zip.getInputStream(zip.getEntry("resources.arsc")).readBytes().toString(Charsets.UTF_16LE)
                assertTrue("manifest must contain custom label", manifestText.contains("拟物·暖阳"))
                assertTrue("manifest must contain custom package", manifestText.contains("com.demo.toast.warm"))
                assertTrue("resources.arsc must contain custom package", arscText.contains("com.demo.toast.warm"))
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
