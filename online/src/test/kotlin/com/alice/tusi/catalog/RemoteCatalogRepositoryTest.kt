package com.alice.tusi.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class RemoteCatalogRepositoryTest {
    @Test
    fun parsesIndexCatalogMappingAndComputesCoverageWithCrystalAlias() {
        val indexJson = """
            {
              "schemaVersion": 1,
              "generatedAt": "2026-12-29T00:00:00Z",
              "mirrors": [
                {"name": "GH-Proxy", "prefix": "https://gh-proxy.com/"}
              ],
              "catalogUrl": "https://tusi.cc/preview/data/catalog.json",
              "mappingUrl": "https://tusi.cc/preview/data/appfilter-bundle.json",
              "imageBaseUrl": "https://tusi.cc/img",
              "tusiApp": {
                "id": "tusi-app",
                "name": "吐司图标",
                "packageName": "com.alice.tusi",
                "version": "1.0.3",
                "versionCode": 4,
                "fileName": "tusi-app-1.0.3.apk",
                "apkSize": 3819750,
                "sha256": "${"d".repeat(64)}",
                "apkUrl": "https://download.tusi.cc/apps/tusi-app/android/1.0.3/tusi-app-1.0.3.apk",
                "fallbackUrl": "https://github.com/Brhiza/tusi-icons/releases/download/tusi-app-v1.0.3/tusi-app-1.0.3.apk"
              },
              "assistant": {
                "id": "toast-theme-assistant",
                "name": "吐司图标助手",
                "packageName": "com.alice.tusi",
                "version": "1.0.0",
                "versionCode": 20,
                "fileName": "toast-theme-assistant-1.0.0-release.apk",
                "apkSize": 6000000,
                "sha256": "${"a".repeat(64)}",
                "apkUrl": "https://download.tusi.cc/apps/toast-theme-assistant/android/1.0.0/toast-theme-assistant-1.0.0-release.apk",
                "fallbackUrl": "https://github.com/Brhiza/tusi-icons/releases/download/assistant-v1.0.0/toast-theme-assistant-1.0.0-release.apk"
              },
              "packs": [
                {
                  "id": "toast-skeuomorphic",
                  "styleId": "toast",
                  "name": "吐司拟物图标包",
                  "shortName": "拟物",
                  "packageName": "com.alice.toast",
                  "version": "1.12.13",
                  "versionCode": 59,
                  "fileName": "toast-icon-pack-1.12.13.apk",
                  "apkSize": 239601021,
                  "sha256": "${"b".repeat(64)}",
                  "apkUrl": "https://download.tusi.cc/apps/toast-skeuomorphic/android/1.12.13/toast-icon-pack-1.12.13.apk",
                  "fallbackUrl": "https://github.com/Brhiza/tusi-icons/releases/download/toast-v1.12.13/toast-icon-pack-1.12.13.apk"
                },
                {
                  "id": "toast-crystal",
                  "styleId": "ios6",
                  "name": "吐司水晶图标包",
                  "shortName": "水晶",
                  "packageName": "com.alice.toast.ios6",
                  "version": "1.0.9",
                  "versionCode": 11,
                  "fileName": "toast-ios6-icon-pack-1.0.9.apk",
                  "apkSize": 107771617,
                  "sha256": "${"c".repeat(64)}",
                  "apkUrl": "https://download.tusi.cc/apps/toast-crystal/android/1.0.9/toast-ios6-icon-pack-1.0.9.apk",
                  "fallbackUrl": "https://github.com/Brhiza/tusi-icons/releases/download/toast-v1.12.13/toast-ios6-icon-pack-1.0.9.apk"
                }
              ]
            }
        """.trimIndent()

        val index = RemoteCatalogRepository.parseRemoteIndex(indexJson)
        assertEquals(1, index.mirrors.size)
        assertEquals("com.alice.tusi", index.tusiApp?.packageName)
        assertEquals("1.0.3", index.tusiApp?.version)
        assertNotNull(index.assistant)
        assertEquals(2, index.packs.size)
        assertEquals("crystal", index.packs[1].styleId)
        assertEquals("com.alice.toast.ios6", officialPackageForStyle("crystal"))

        val catalogJson = """
            {
              "updatedAt": "2026-12-29T00:00:00Z",
              "packs": [
                {"id": "toast", "name": "吐司拟物", "shortName": "拟物", "mode": "full", "mainCount": 2},
                {"id": "ios6", "name": "吐司水晶", "shortName": "水晶", "mode": "on_demand", "mainCount": 1}
              ],
              "seriesGroups": [{"id": "video", "name": "影视", "count": 1}],
              "categories": [{"name": "社交", "count": 1}],
              "items": [
                {"id": "icon_wechat", "n": "微信", "c": "社交", "p": "com.tencent.mm", "m": 3},
                {"id": "icon_rare", "n": "小众应用", "c": "工具", "p": "com.example.rare", "m": 1, "s": ["video", "影视", "series_icon_rare", 1]}
              ]
            }
        """.trimIndent()

        val catalog = RemoteCatalogRepository.parseCatalog(catalogJson)
        assertEquals(2, catalog.packs.size)
        assertEquals(1, catalog.packBitIndex("crystal"))
        assertTrue(catalog.itemById["icon_wechat"]!!.hasMainIn(1))

        val mappingJson = """
            {
              "schemaVersion": 1,
              "updatedAt": "2026-12-29T00:00:00Z",
              "components": [["com.tencent.mm/com.tencent.mm.ui.LauncherUI", "icon_wechat_alias"]],
              "packages": [["com.example.rare", "icon_rare"]],
              "aliases": {"icon_wechat_alias": "icon_wechat"},
              "regionSeries": [["com.bmcc.ms.ui", "icon_cmcc", "京", "北京移动"]],
              "brandColors": {"icon_wechat": "#07C160"}
            }
        """.trimIndent()

        val mapping = RemoteCatalogRepository.parseMappingBundle(mappingJson)
        assertEquals("icon_wechat", mapping.resolveDrawable("com.tencent.mm/com.tencent.mm.ui.LauncherUI", "com.tencent.mm"))
        assertEquals("#07C160", mapping.brandColors["icon_wechat"])
        assertEquals("京", mapping.regionByPackage["com.bmcc.ms.ui"]?.badge)

        val installed = listOf(
            InstalledAppEntry("com.tencent.mm", "com.tencent.mm.ui.LauncherUI", "微信"),
            InstalledAppEntry("com.example.rare", "com.example.rare.Main", "小众应用"),
            InstalledAppEntry("com.unknown.app", "com.unknown.app.Main", "未知应用"),
        )
        val coverage = RemoteCatalogRepository.computeCoverage(installed, catalog, mapping)
        assertEquals(2, coverage["toast"]?.adaptedCount)
        assertEquals(66, coverage["toast"]?.percent)
        assertEquals(1, coverage["crystal"]?.adaptedCount)
        assertEquals(33, coverage["crystal"]?.percent)

        assertEquals(
            "toast_self",
            mapping.resolveDrawable("com.alice.tusi/com.alice.tusi.MainActivity", "com.alice.tusi"),
        )
        val selfCoverage = RemoteCatalogRepository.computeCoverage(
            installed + InstalledAppEntry("com.alice.tusi", "com.alice.tusi.MainActivity", "吐司图标"),
            catalog,
            mapping,
        )
        assertEquals(3, selfCoverage["toast"]?.adaptedCount)
        assertEquals(2, selfCoverage["crystal"]?.adaptedCount)
    }

    @Test
    fun conditionalFetchPersistsEtagReusesMemoryOn304AndUpdatesOn200() {
        val tempDir = Files.createTempDirectory("tusi-etag-test").toFile()
        try {
            val repo = RemoteCatalogRepository(baseDirOverride = tempDir)
            val cacheFile = File(tempDir, "sample.json")
            val sentEtags = mutableListOf<String?>()
            var parseCount = 0

            val first = repo.fetchCachedWithEtag(
                cacheFile = cacheFile,
                cachedInMemory = null,
                forceRefresh = true,
                loadCached = { cacheFile.takeIf { it.isFile }?.readText() },
                parse = { body ->
                    parseCount++
                    body
                },
                validate = { check(it.isNotEmpty()) },
                fetchRemote = { etag ->
                    sentEtags.add(etag)
                    HttpConditionalResponse.Modified("{\"v\":1}", "\"etag-v1\"")
                },
            )
            assertFalse(first.notModified)
            assertEquals("{\"v\":1}", first.value)
            assertNull(sentEtags[0])
            assertEquals(1, parseCount)
            assertEquals("\"etag-v1\"", File(tempDir, "sample.json.etag").readText())

            val second = repo.fetchCachedWithEtag(
                cacheFile = cacheFile,
                cachedInMemory = first.value,
                forceRefresh = true,
                loadCached = { cacheFile.takeIf { it.isFile }?.readText() },
                parse = { body ->
                    parseCount++
                    body
                },
                validate = { check(it.isNotEmpty()) },
                fetchRemote = { etag ->
                    sentEtags.add(etag)
                    HttpConditionalResponse.NotModified
                },
            )
            assertTrue(second.notModified)
            assertEquals("{\"v\":1}", second.value)
            assertEquals("\"etag-v1\"", sentEtags[1])
            assertEquals(1, parseCount)

            val third = repo.fetchCachedWithEtag(
                cacheFile = cacheFile,
                cachedInMemory = second.value,
                forceRefresh = true,
                loadCached = { cacheFile.takeIf { it.isFile }?.readText() },
                parse = { body ->
                    parseCount++
                    body
                },
                validate = { check(it.isNotEmpty()) },
                fetchRemote = { etag ->
                    sentEtags.add(etag)
                    HttpConditionalResponse.Modified("{\"v\":2}", "\"etag-v2\"")
                },
            )
            assertFalse(third.notModified)
            assertEquals("{\"v\":2}", third.value)
            assertEquals("\"etag-v1\"", sentEtags[2])
            assertEquals(2, parseCount)
            assertEquals("{\"v\":2}", cacheFile.readText())
            assertEquals("\"etag-v2\"", File(tempDir, "sample.json.etag").readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
