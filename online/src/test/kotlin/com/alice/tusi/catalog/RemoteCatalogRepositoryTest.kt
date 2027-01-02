package com.alice.tusi.catalog

import kotlinx.coroutines.runBlocking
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

    @Test
    fun parsesNewIndexFieldsAndRoundTripsSerializationAndDeltaSyncPaths() = runBlocking {
        val rev1 = "111111111111"
        val rev2 = "222222222222"
        val indexJson = """
            {
              "schemaVersion": 1,
              "generatedAt": "2027-01-01T00:00:00Z",
              "mirrors": [],
              "dataRev": "$rev2",
              "catalogSha": "aaaaaaaaaaaa",
              "mappingSha": "bbbbbbbbbbbb",
              "catalogUrl": "https://tusi.cc/preview/data/catalog.json",
              "mappingUrl": "https://tusi.cc/preview/data/appfilter-bundle.json",
              "catalogHashedUrl": "https://tusi.cc/preview/data/v/catalog.aaaaaaaaaaaa.json",
              "mappingHashedUrl": "https://tusi.cc/preview/data/v/appfilter-bundle.bbbbbbbbbbbb.json",
              "deltas": {
                "$rev1": "https://tusi.cc/preview/data/deltas/$rev1-$rev2.json"
              },
              "imageBaseUrl": "https://tusi.cc/img/v2",
              "packs": []
            }
        """.trimIndent()
        val index = RemoteCatalogRepository.parseRemoteIndex(indexJson)
        assertEquals(rev2, index.dataRev)
        assertEquals("aaaaaaaaaaaa", index.catalogSha)
        assertEquals("https://tusi.cc/preview/data/v/catalog.aaaaaaaaaaaa.json", index.catalogHashedUrl)
        assertEquals("https://tusi.cc/preview/data/deltas/$rev1-$rev2.json", index.deltas[rev1])

        val baseCat = RemoteCatalogRepository.parseCatalog(
            """
            {
              "updatedAt": "2026-12-30T00:00:00Z",
              "packs": [{"id":"toast","name":"吐司拟物","shortName":"拟物","mode":"full","mainCount":2}],
              "seriesGroups": [{"id":"s1","name":"系列1","count":1}],
              "categories": [{"name":"社交","count":2}],
              "items": [
                {"id":"wechat","n":"微信","c":"社交","p":"com.tencent.mm","t":"T1","a":["vx"],"m":1,"s":["s1","系列1","ser_wc",1],"u":100},
                {"id":"old_id","n":"旧","c":"其他","p":"com.old","m":1,"u":90}
              ]
            }
            """.trimIndent(),
        )
        val baseMap = RemoteCatalogRepository.parseMappingBundle(
            """
            {
              "schemaVersion": 1,
              "updatedAt": "2026-12-30T00:00:00Z",
              "components": [["com.tencent.mm/ui.LauncherUI","wechat"],["com.old/Main","old_id"]],
              "packages": [["com.tencent.mm","wechat"],["com.old","old_id"]],
              "aliases": {"old_a":"wechat"},
              "regionSeries": [["com.hk","demo","HK","Demo HK"]],
              "brandColors": {"wechat":"#07C160","old_id":"#000000"}
            }
            """.trimIndent(),
        )

        // Serialization round-trip
        val rtCat = RemoteCatalogRepository.parseCatalog(RemoteCatalogRepository.serializeCatalog(baseCat))
        val rtMap = RemoteCatalogRepository.parseMappingBundle(RemoteCatalogRepository.serializeMappingBundle(baseMap))
        assertEquals(baseCat.items, rtCat.items)
        assertEquals(baseMap.componentToDrawable, rtMap.componentToDrawable)
        assertEquals(baseMap.regionByPackage, rtMap.regionByPackage)

        val deltaJson = """
            {
              "schemaVersion": 1,
              "fromRev": "$rev1",
              "toRev": "$rev2",
              "updatedAt": "2027-01-01T00:00:00Z",
              "catalog": {
                "packs": [{"id":"toast","name":"吐司拟物","shortName":"拟物","mode":"full","mainCount":2}],
                "seriesGroups": [{"id":"s1","name":"系列1","count":1}],
                "categories": [{"name":"社交","count":1}],
                "upsertItems": [{"id":"douyin","n":"抖音","c":"影音","p":"com.ss.android.ugc.aweme","t":"T1","m":1,"u":200}],
                "removeItemIds": ["old_id"]
              },
              "mapping": {
                "schemaVersion": 1,
                "upsertComponents": [["com.ss.android.ugc.aweme/splash.SplashActivity","douyin"]],
                "removeComponents": ["com.old/Main"],
                "upsertPackages": [["com.ss.android.ugc.aweme","douyin"]],
                "removePackages": ["com.old"],
                "upsertAliases": {"wx":"wechat"},
                "removeAliases": ["old_a"],
                "upsertRegions": [["com.hk","demo","HK","Demo 香港"]],
                "removeRegions": [],
                "upsertBrandColors": {"douyin":"#FE2C55"},
                "removeBrandColors": ["old_id"]
              }
            }
        """.trimIndent()

        val tempDir = Files.createTempDirectory("tusi-delta-test").toFile()
        try {
            val repo = RemoteCatalogRepository(baseDirOverride = tempDir)
            File(tempDir, "catalog.json").writeText(RemoteCatalogRepository.serializeCatalog(baseCat))
            File(tempDir, "appfilter-bundle.json").writeText(RemoteCatalogRepository.serializeMappingBundle(baseMap))
            File(tempDir, "catalog.json.etag").writeText("\"old-etag\"")
            File(tempDir, "data.rev").writeText(rev1)

            // 1. DELTA path
            var fullCalls = 0
            val deltaRes = repo.syncDataBundleInternal(
                index = index,
                cachedCatalog = baseCat,
                cachedMapping = baseMap,
                forceRefresh = true,
                fetchDeltaText = { deltaJson },
                fetchFullCatalog = {
                    fullCalls++
                    Result.success(ConditionalFetch(baseCat, notModified = false))
                },
                fetchFullMapping = {
                    fullCalls++
                    Result.success(ConditionalFetch(baseMap, notModified = false))
                },
            ).getOrThrow()
            assertEquals(SyncMode.DELTA, deltaRes.mode)
            assertFalse(deltaRes.notModified)
            assertEquals(0, fullCalls)
            assertEquals(rev2, repo.readLocalDataRev())
            assertFalse(File(tempDir, "catalog.json.etag").exists())
            assertEquals(listOf("wechat", "douyin"), deltaRes.catalog.items.map { it.id })
            assertEquals("Demo 香港", deltaRes.mapping.regionByPackage["com.hk"]?.displayName)
            assertEquals("wechat", deltaRes.mapping.aliases["wx"])
            assertNull(deltaRes.mapping.aliases["old_a"])

            // 2. CACHE_HIT path (zero remote calls)
            var deltaCalls = 0
            val hitRes = repo.syncDataBundleInternal(
                index = index,
                cachedCatalog = deltaRes.catalog,
                cachedMapping = deltaRes.mapping,
                forceRefresh = true,
                fetchDeltaText = {
                    deltaCalls++
                    error("should not fetch delta")
                },
                fetchFullCatalog = {
                    fullCalls++
                    error("should not fetch catalog")
                },
                fetchFullMapping = {
                    fullCalls++
                    error("should not fetch mapping")
                },
            ).getOrThrow()
            assertEquals(SyncMode.CACHE_HIT, hitRes.mode)
            assertTrue(hitRes.notModified)
            assertEquals(0, deltaCalls)
            assertEquals(0, fullCalls)

            // 3. Corrupt delta falls back cleanly to FULL
            File(tempDir, "data.rev").writeText(rev1)
            val fallbackRes = repo.syncDataBundleInternal(
                index = index,
                cachedCatalog = baseCat,
                cachedMapping = baseMap,
                forceRefresh = true,
                fetchDeltaText = { "{not-valid-json" },
                fetchFullCatalog = {
                    fullCalls++
                    Result.success(ConditionalFetch(deltaRes.catalog, notModified = false))
                },
                fetchFullMapping = {
                    fullCalls++
                    Result.success(ConditionalFetch(deltaRes.mapping, notModified = false))
                },
            ).getOrThrow()
            assertEquals(SyncMode.FULL, fallbackRes.mode)
            assertEquals(2, fullCalls)
            assertEquals(rev2, repo.readLocalDataRev())

            // 4. Reordered pack bitIndex in delta must fail delta and fall back to FULL
            File(tempDir, "data.rev").writeText(rev1)
            val twoPackCat = baseCat.copy(
                packs = listOf(
                    CatalogPackMeta("toast", "拟物", "拟物", "full", 1, 0, 0, "1.0", "", true, false, false, false, 0),
                    CatalogPackMeta("sugar", "方糖", "方糖", "full", 1, 0, 0, "1.0", "", true, false, false, false, 1),
                ),
            )
            val reorderedDelta = """
                {
                  "schemaVersion": 1,
                  "fromRev": "$rev1",
                  "toRev": "$rev2",
                  "catalog": {
                    "packs": [
                      {"id":"sugar","name":"方糖","shortName":"方糖","mode":"full","mainCount":1},
                      {"id":"toast","name":"拟物","shortName":"拟物","mode":"full","mainCount":1}
                    ],
                    "upsertItems": [],
                    "removeItemIds": []
                  },
                  "mapping": {
                    "schemaVersion": 1
                  }
                }
            """.trimIndent()
            assertTrue(
                runCatching {
                    RemoteCatalogRepository.applyDelta(
                        twoPackCat,
                        baseMap,
                        RemoteCatalogRepository.parseDataDelta(reorderedDelta),
                    )
                }.isFailure,
            )

            // 5. Commit failure must NOT advance data.rev
            val failCommitRes = repo.syncDataBundleInternal(
                index = index,
                cachedCatalog = baseCat,
                cachedMapping = baseMap,
                forceRefresh = true,
                fetchDeltaText = { "{bad" },
                fetchFullCatalog = { Result.success(ConditionalFetch(baseCat, notModified = false)) },
                fetchFullMapping = { Result.success(ConditionalFetch(baseMap, notModified = false)) },
                commitFull = { error("simulated disk failure") },
            )
            assertTrue(failCommitRes.isFailure)
            assertEquals(rev1, repo.readLocalDataRev())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun enforcesTrustedUrlsSha256SchemaVersionAndSafeAppId() = runBlocking {
        val evilIndex = """
            {
              "schemaVersion": 1,
              "mirrors": [
                {"name": "Local", "prefix": "https://127.0.0.1/"},
                {"name": "Ok", "prefix": "https://gh-proxy.com/"}
              ],
              "catalogUrl": "http://tusi.cc/preview/data/catalog.json",
              "mappingUrl": "https://evil.example/appfilter-bundle.json",
              "imageBaseUrl": "https://192.168.1.1/img",
              "catalogHashedUrl": "https://evil.example/catalog.json",
              "mappingHashedUrl": "https://user:pass@tusi.cc/mapping.json",
              "deltas": {
                "prev": "https://evil.example/delta.json",
                "good": "https://tusi.cc/preview/data/deltas/a-b.json"
              },
              "packs": []
            }
        """.trimIndent()
        val parsed = RemoteCatalogRepository.parseRemoteIndex(evilIndex)
        assertEquals(listOf("Ok"), parsed.mirrors.map { it.name })
        assertEquals(RemoteCatalogRepository.DEFAULT_CATALOG_URL, parsed.catalogUrl)
        assertEquals(RemoteCatalogRepository.DEFAULT_MAPPING_URL, parsed.mappingUrl)
        assertEquals(RemoteCatalogRepository.DEFAULT_IMAGE_BASE_URL, parsed.imageBaseUrl)
        assertEquals("", parsed.catalogHashedUrl)
        assertEquals("", parsed.mappingHashedUrl)
        assertEquals(setOf("good"), parsed.deltas.keys)

        assertTrue(runCatching { RemoteCatalogRepository.parseRemoteIndex("""{"schemaVersion":2}""") }.isFailure)
        assertTrue(runCatching { RemoteCatalogRepository.parseMappingBundle("""{"schemaVersion":2}""") }.isFailure)
        assertTrue(
            runCatching {
                RemoteCatalogRepository.parseDataDelta("""{"schemaVersion":2,"catalog":{},"mapping":{"schemaVersion":1}}""")
            }.isFailure,
        )
        assertTrue(
            runCatching {
                RemoteCatalogRepository.parseDataDelta("""{"schemaVersion":1,"catalog":{},"mapping":{"schemaVersion":2}}""")
            }.isFailure,
        )

        val tempDir = Files.createTempDirectory("tusi-sha-test").toFile()
        try {
            val repo = RemoteCatalogRepository(baseDirOverride = tempDir)
            val cacheFile = File(tempDir, "cat.json")
            val body = """{"ok":true}"""
            val prefix12 = SecurityIo.sha256Hex(body).take(12)
            assertTrue(
                runCatching {
                    repo.fetchCachedWithEtag(
                        cacheFile = cacheFile,
                        cachedInMemory = null,
                        forceRefresh = true,
                        loadCached = { null },
                        parse = { it },
                        validate = {},
                        fetchRemote = { HttpConditionalResponse.Modified(body, "\"e1\"") },
                        expectedSha256 = "000000000000",
                    )
                }.isFailure,
            )
            val ok = repo.fetchCachedWithEtag(
                cacheFile = cacheFile,
                cachedInMemory = null,
                forceRefresh = true,
                loadCached = { null },
                parse = { it },
                validate = {},
                fetchRemote = { HttpConditionalResponse.Modified(body, "\"e1\"") },
                expectedSha256 = prefix12,
            )
            assertEquals(body, ok.value)
            assertNull(repo.fetchLatestArtifact("../escape"))
            assertNull(repo.fetchLatestArtifact("bad?id=1"))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
