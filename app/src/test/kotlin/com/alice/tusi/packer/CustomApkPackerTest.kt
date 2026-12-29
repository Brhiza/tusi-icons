package com.alice.tusi.packer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.util.Date
import java.util.zip.ZipFile
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

class CustomApkPackerTest {
    @Test
    fun buildsAndSignsRealCustomApkFromTemplate() {
        val tplCandidates = listOf(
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
        } finally {
            dir.deleteRecursively()
        }
    }
}
