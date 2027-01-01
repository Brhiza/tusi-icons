package com.alice.tusi.packer

import com.alice.tusi.catalog.CatalogData
import com.alice.tusi.catalog.CatalogItem
import com.alice.tusi.catalog.CatalogPackMeta
import com.alice.tusi.catalog.CatalogSeriesRef
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.MappingBundle
import com.alice.tusi.studio.MixRecipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.util.Date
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
        assertEquals(1024, bundle.placeholderCount)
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
                assertNotNull(zip.getEntry("res/drawable-nodpi-v4/toast_local_1023.png"))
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
}
