package com.alice.tusi.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalIconPackLoaderTest {
    @Test
    fun normalizeFlatComponentHandlesFullRelativeAndInvalidInputs() {
        assertEquals(
            "com.example.app" to "com.example.app/com.example.app.ui.MainActivity",
            ExternalIconPackLoader.normalizeFlatComponent("ComponentInfo{com.example.app/com.example.app.ui.MainActivity}"),
        )
        assertEquals(
            "com.example.app" to "com.example.app/com.example.app.MainActivity",
            ExternalIconPackLoader.normalizeFlatComponent("ComponentInfo{com.example.app/.MainActivity}"),
        )
        assertNull(ExternalIconPackLoader.normalizeFlatComponent(""))
        assertNull(ExternalIconPackLoader.normalizeFlatComponent("com.example.app/.MainActivity"))
        assertNull(ExternalIconPackLoader.normalizeFlatComponent("ComponentInfo{com.example.app/.}"))
        assertNull(ExternalIconPackLoader.normalizeFlatComponent("ComponentInfo{com.example.app/}"))
        assertNull(ExternalIconPackLoader.normalizeFlatComponent("ComponentInfo{/com.example.A}"))
        assertNull(ExternalIconPackLoader.normalizeFlatComponent("ComponentInfo{com.a/b/c}"))
    }

    @Test
    fun parseAppFilterXmlPrioritizesMatchesFiltersInvalidAndIgnoresDoctype() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <item component="ComponentInfo{com.target.app/.MainActivity}" drawable="target_exact" />
                <item component="ComponentInfo{com.target.app/com.target.app.AltActivity}" drawable="target_pkg" />
                <item component="ComponentInfo{com.other.app/.Home}" drawable="other_icon" />
                <item drawable="standalone_icon" />
                <item component="ComponentInfo{com.target.app/.Bad}" drawable="../bad-name" />
                <item component="ComponentInfo{com.target.app/.Bad2}" drawable="bad name" />
            </resources>
        """.trimIndent()

        val exact = LinkedHashSet<String>()
        val pkg = LinkedHashSet<String>()
        val all = LinkedHashSet<String>()
        ExternalIconPackLoader.parseAppFilterXml(
            xmlText = xml,
            targetComponent = "com.target.app/com.target.app.MainActivity",
            targetPackage = "com.target.app",
            exactMatches = exact,
            pkgMatches = pkg,
            allCollected = all,
        )

        assertEquals(listOf("target_exact"), exact.toList())
        assertEquals(listOf("target_pkg"), pkg.toList())
        assertEquals(
            listOf("target_exact", "target_pkg", "other_icon", "standalone_icon"),
            all.toList(),
        )

        val doctypeXml = """
            <!DOCTYPE resources [
                <!ENTITY xxe "injected">
            ]>
            <resources>
                <item component="ComponentInfo{com.target.app/.MainActivity}" drawable="should_skip" />
            </resources>
        """.trimIndent()
        val dtExact = LinkedHashSet<String>()
        val dtPkg = LinkedHashSet<String>()
        val dtAll = LinkedHashSet<String>()
        ExternalIconPackLoader.parseAppFilterXml(
            xmlText = doctypeXml,
            targetComponent = "com.target.app/com.target.app.MainActivity",
            targetPackage = "com.target.app",
            exactMatches = dtExact,
            pkgMatches = dtPkg,
            allCollected = dtAll,
        )
        assertTrue(dtExact.isEmpty())
        assertTrue(dtPkg.isEmpty())
        assertTrue(dtAll.isEmpty())
    }
}
