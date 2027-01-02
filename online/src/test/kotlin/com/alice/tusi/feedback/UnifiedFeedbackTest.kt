package com.alice.tusi.feedback

import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.RemoteCatalogRepository
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class UnifiedFeedbackTest {
    private fun sampleCatalog() = RemoteCatalogRepository.parseCatalog(
        """
        {
          "updatedAt": "2026-12-30T00:00:00Z",
          "packs": [
            {"id": "toast", "name": "吐司拟物", "shortName": "拟物", "mode": "full", "mainCount": 2},
            {"id": "crystal", "name": "水晶", "shortName": "水晶", "mode": "on_demand", "mainCount": 1}
          ],
          "seriesGroups": [],
          "categories": [],
          "items": [
            {"id": "app_newapp", "n": "测试应用", "c": "工具", "p": "com.test.newapp", "m": 1},
            {"id": "app_dual_main", "n": "双入口主", "c": "工具", "p": "com.test.dual", "m": 3}
          ]
        }
        """.trimIndent(),
    )

    private fun sampleMapping() = RemoteCatalogRepository.parseMappingBundle(
        """
        {
          "schemaVersion": 1,
          "updatedAt": "2026-12-30T00:00:00Z",
          "components": [
            ["com.test.newapp/com.test.newapp.MainActivity", "app_newapp"],
            ["com.test.dual/com.test.dual.Main", "app_dual_main"]
          ],
          "packages": [
            ["com.test.pkgonly", "app_newapp"]
          ],
          "aliases": {},
          "regionSeries": [],
          "brandColors": {}
        }
        """.trimIndent(),
    )

    @Test
    fun matchesFeedbackSchemaAndDetectsArrivedWaitlistItems() {
        val dir = Files.createTempDirectory("feedback-test").toFile()
        try {
            val mgr = UnifiedFeedbackManager(baseDirOverride = dir)
            val entries = JSONArray().put(
                UnifiedFeedbackManager.buildEntryJson(
                    label = "测试应用",
                    packageName = "com.test.newapp",
                    activityName = ".MainActivity",
                    version = "2.1.0",
                    versionCode = 210L,
                    appName = "测试应用主名",
                    aliasTarget = ".RealMainActivity",
                    isSystemApp = true,
                    siblingActivities = listOf("com.test.other.CrossPkgActivity", ".MainActivity", "com.test.newapp.MainActivity"),
                    matchStatus = "未适配",
                    isManual = false,
                ),
            )
            val redraws = JSONArray().put(
                JSONObject()
                    .put("图标ID", "ico_demo")
                    .put("图标名称", "示例")
                    .put("原因", JSONArray().put("比例偏小"))
                    .put("说明", "再大一点"),
            )
            val doc = UnifiedFeedbackManager.buildReportJson(
                assistantVersion = "1.0.0",
                styleDisplayName = "吐司拟物",
                styleKey = "toast",
                updateSlug = "toast-skeuomorphic",
                androidRelease = "15",
                brand = "vivo",
                entries = entries,
                redraws = redraws,
                sdkInt = 35,
                manufacturer = "vivo",
                deviceModel = "V2408A",
                romVersion = UnifiedFeedbackManager.buildRomVersionString("OS4.0.5", "OS4.0.5"),
                defaultLauncher = "com.bbk.launcher2",
            )
            assertEquals("1.0.0", doc.getString("吐司版本"))
            assertEquals("吐司拟物", doc.getString("风格"))
            assertEquals("toast", doc.getString("风格键"))
            assertEquals("toast-skeuomorphic", doc.getString("更新标识"))
            assertEquals(35, doc.getInt("SDK"))
            assertEquals("vivo", doc.getString("厂商"))
            assertEquals("V2408A", doc.getString("型号"))
            assertEquals("OS4.0.5", doc.getString("系统版本"))
            assertEquals("com.bbk.launcher2", doc.getString("默认桌面"))
            assertEquals(1, doc.getJSONArray("重绘建议").length())
            assertEquals("OS4.0.5 (123)", UnifiedFeedbackManager.buildRomVersionString("OS4.0.5", "123"))
            assertEquals("", UnifiedFeedbackManager.buildRomVersionString("", ""))
            assertEquals("inc1", UnifiedFeedbackManager.buildRomVersionString("", "inc1"))
            assertEquals("OS4.0.5.123", UnifiedFeedbackManager.buildRomVersionString("OS4.0.5.123", "123"))

            val entryObj = doc.getJSONArray("入口").getJSONObject(0)
            assertEquals("测试应用", entryObj.getString("应用"))
            assertFalse(entryObj.has("应用名"))
            assertEquals("com.test.newapp.MainActivity", entryObj.getString("启动类"))
            assertEquals("测试应用主名", entryObj.getString("应用名称"))
            assertEquals(210L, entryObj.getLong("版本码"))
            assertEquals("com.test.newapp.RealMainActivity", entryObj.getString("别名目标"))
            assertTrue(entryObj.getBoolean("系统应用"))
            assertEquals(2, entryObj.getInt("同包入口数"))
            assertEquals("com.test.newapp.MainActivity", entryObj.getJSONArray("同包入口").getString(0))
            assertEquals("com.test.other.CrossPkgActivity", entryObj.getJSONArray("同包入口").getString(1))
            assertEquals("未适配", entryObj.getString("主包匹配"))
            assertFalse(entryObj.getBoolean("手动指定"))
            assertFalse(entryObj.has("主包图标"))

            val singleEntry = UnifiedFeedbackManager.buildEntryJson(
                label = "单入口",
                packageName = "com.test.single",
                activityName = "com.test.single.Main",
                siblingActivities = listOf("com.test.single.Main", ".Main"),
                matchStatus = "按包名",
                matchedIconId = "ico_single",
                isManual = true,
            )
            assertFalse(singleEntry.has("同包入口"))
            assertFalse(singleEntry.has("同包入口数"))
            assertEquals("ico_single", singleEntry.getString("主包图标"))
            assertTrue(singleEntry.getBoolean("手动指定"))

            val pending = listOf(
                InstalledAppEntry("com.test.newapp", ".MainActivity", "测试应用"),
                InstalledAppEntry("com.test.stillmissing", "com.test.stillmissing.Main", "仍未适配"),
            )
            val saved = mgr.addToWaitlist(pending, "toast")
            assertEquals(2, saved.size)
            assertTrue(saved.none { it.arrived })

            val reconciled = UnifiedFeedbackManager.reconcileWaitlist(saved, sampleCatalog(), sampleMapping())
            val newApp = reconciled.first { it.packageName == "com.test.newapp" }
            val missing = reconciled.first { it.packageName == "com.test.stillmissing" }
            assertEquals("com.test.newapp.MainActivity", newApp.activityName)
            assertTrue(newApp.arrived)
            assertFalse(missing.arrived)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun normalizesComponentClassesAndResolvesToastSelfMatch() {
        assertEquals(
            "com.example.app.MainActivity",
            UnifiedFeedbackManager.normalizeComponentClass(" com.example.app ", " .MainActivity "),
        )
        assertEquals(
            "com.other.pkg.LaunchActivity",
            UnifiedFeedbackManager.normalizeComponentClass("com.example.app", "com.other.pkg.LaunchActivity"),
        )
        assertEquals("", UnifiedFeedbackManager.normalizeComponentClass("com.example.app", "  "))

        val mapping = sampleMapping()
        assertEquals(
            "已匹配启动类" to "toast_self",
            UnifiedFeedbackManager.resolveMainMatch("com.alice.tusi", ".MainActivity", mapping),
        )
        assertEquals(
            "已匹配启动类" to "toast_self",
            UnifiedFeedbackManager.resolveMainMatch("com.alice.tusi", "com.alice.tusi.MainActivity", null),
        )
        assertEquals(
            "已匹配启动类" to "app_newapp",
            UnifiedFeedbackManager.resolveMainMatch("com.test.newapp", ".MainActivity", mapping),
        )
        assertEquals(
            "按包名" to "app_newapp",
            UnifiedFeedbackManager.resolveMainMatch("com.test.pkgonly", ".Any", mapping),
        )
        assertEquals(
            "未适配" to null,
            UnifiedFeedbackManager.resolveMainMatch("com.test.unknown", ".Main", mapping),
        )

        val rows = UnifiedFeedbackManager.classifyInstalledApps(
            installedApps = listOf(
                InstalledAppEntry("com.alice.tusi", ".MainActivity", "吐司"),
                InstalledAppEntry("com.test.newapp", ".MainActivity", "测试"),
            ),
            styleId = "ios6",
            catalog = sampleCatalog(),
            mapping = mapping,
        )
        assertEquals(AppAdaptBucket.ADAPTED, rows[0].bucket)
        assertEquals("toast_self", rows[0].drawableId)
        assertEquals(AppAdaptBucket.MISSING_IN_CURRENT_STYLE, rows[1].bucket)
    }

    @Test
    fun deduplicatesEntriesValidatesRedrawIdsAndEnforcesReportItemLimits() {
        val apps = listOf(
            InstalledAppEntry("com.test.dup", ".Main", "应用A"),
            InstalledAppEntry("com.test.dup", "com.test.dup.Main", "应用A重复"),
            InstalledAppEntry("com.test.dup", ".Alt", "应用A副入口"),
            InstalledAppEntry("   ", ".Empty", "空包名"),
        )
        val dedupedApps = UnifiedFeedbackManager.deduplicateApps(apps)
        assertEquals(2, dedupedApps.size)
        assertEquals("com.test.dup.Main", dedupedApps[0].activityName)
        assertEquals("com.test.dup.Alt", dedupedApps[1].activityName)

        assertTrue(UnifiedFeedbackManager.isValidRedrawIconId("a"))
        assertTrue(UnifiedFeedbackManager.isValidRedrawIconId("A_1".repeat(40)))
        assertFalse(UnifiedFeedbackManager.isValidRedrawIconId(""))
        assertFalse(UnifiedFeedbackManager.isValidRedrawIconId("bad-id"))
        assertFalse(UnifiedFeedbackManager.isValidRedrawIconId("../etc"))
        assertFalse(UnifiedFeedbackManager.isValidRedrawIconId("a".repeat(121)))

        val dedupedRedraws = UnifiedFeedbackManager.deduplicateRedraws(
            listOf(
                RedrawFeedbackItem("ico_ok", "好图标", packageName = "com.test.dup", activityName = ".Main"),
                RedrawFeedbackItem("ico_ok", "重复", packageName = "com.test.dup", activityName = "com.test.dup.Main"),
                RedrawFeedbackItem("bad-id!", "非法ID", packageName = "com.test.dup", activityName = ".Main"),
                RedrawFeedbackItem("ico_ok", "无包名"),
                RedrawFeedbackItem("ico_ok", "无包名重复"),
            ),
        )
        assertEquals(2, dedupedRedraws.size)
        assertEquals("com.test.dup.Main", dedupedRedraws[0].activityName)
        assertEquals("", dedupedRedraws[1].packageName)

        assertEquals(1000, UnifiedFeedbackManager.MAX_REPORT_ITEMS)
        assertEquals(15_000_000L, UnifiedFeedbackManager.MAX_ZIP_BYTES)
        assertEquals(20_000_000L, UnifiedFeedbackManager.MAX_ZIP_UNCOMPRESSED)
        assertNull(UnifiedFeedbackManager.checkReportItemLimit(600, 400))
        val limitErr = UnifiedFeedbackManager.checkReportItemLimit(600, 401)
        assertNotNull(limitErr)
        assertTrue(limitErr!!.contains("分批"))

        assertEquals(listOf(256, 192, 128), UnifiedFeedbackManager.iconSizeCandidatesFor(50))
        assertEquals(listOf(192, 128), UnifiedFeedbackManager.iconSizeCandidatesFor(51))
    }

    @Test
    fun computesClampedFitCenterBoundsWithoutStretching() {
        assertArrayEquals(intArrayOf(0, 0, 16, 16), UnifiedFeedbackManager.computeFitCenterBounds(-1, -1, 4))
        assertArrayEquals(intArrayOf(0, 0, 512, 512), UnifiedFeedbackManager.computeFitCenterBounds(0, 100, 1024))
        assertArrayEquals(intArrayOf(0, 64, 256, 192), UnifiedFeedbackManager.computeFitCenterBounds(400, 200, 256))
        assertArrayEquals(intArrayOf(64, 0, 192, 256), UnifiedFeedbackManager.computeFitCenterBounds(100, 200, 256))
    }

    @Test
    fun waitlistSupportsDualEntriesStyleUpdatesUnknownStyleAndLegacyJson() {
        val dir = Files.createTempDirectory("feedback-waitlist-test").toFile()
        try {
            val mgr = UnifiedFeedbackManager(baseDirOverride = dir)
            val dualA = InstalledAppEntry("com.test.dual", ".Main", "主入口")
            val dualB = InstalledAppEntry("com.test.dual", "com.test.dual.Alt", "副入口")

            val added = mgr.addToWaitlist(listOf(dualA, dualB), "toast")
            assertEquals(2, added.size)

            val afterUpdateStyle = mgr.addToWaitlist(
                listOf(InstalledAppEntry("com.test.dual", "com.test.dual.Main", "主入口更新")),
                "ios6",
            )
            assertEquals(2, afterUpdateStyle.size)
            val updatedMain = afterUpdateStyle.first { it.activityName == "com.test.dual.Main" }
            val untouchedAlt = afterUpdateStyle.first { it.activityName == "com.test.dual.Alt" }
            assertEquals("crystal", updatedMain.requestedStyleId)
            assertEquals("主入口更新", updatedMain.label)
            assertFalse(updatedMain.arrived)
            assertEquals("toast", untouchedAlt.requestedStyleId)

            val afterRemoveOne = mgr.removeFromWaitlist("com.test.dual", ".Main")
            assertEquals(1, afterRemoveOne.size)
            assertEquals("com.test.dual.Alt", afterRemoveOne[0].activityName)

            val unknownStyleItems = listOf(
                WaitlistItem("com.test.newapp", "com.test.newapp.MainActivity", "测试", "nonexistent_style", 1L, true),
                WaitlistItem("com.alice.tusi", "com.alice.tusi.MainActivity", "吐司", "nonexistent_style", 1L, true),
            )
            val reconciledUnknown = UnifiedFeedbackManager.reconcileWaitlist(
                unknownStyleItems,
                sampleCatalog(),
                sampleMapping(),
            )
            assertTrue(reconciledUnknown.none { it.arrived })

            val reconciledValidSelf = UnifiedFeedbackManager.reconcileWaitlist(
                listOf(WaitlistItem("com.alice.tusi", ".MainActivity", "吐司", "toast", 1L, false)),
                sampleCatalog(),
                sampleMapping(),
            )
            assertTrue(reconciledValidSelf.single().arrived)

            val legacyFile = File(dir, "waitlist.json")
            legacyFile.writeText(
                """
                [
                  {"packageName": "com.legacy.app", "label": "旧记录", "requestedStyleId": "ios6", "requestedAtMs": 10, "arrived": false},
                  {"packageName": "com.legacy.dot", "activityName": ".Launch", "label": "旧点号", "requestedStyleId": "toast", "requestedAtMs": 20, "arrived": false},
                  {"packageName": "com.legacy.dot", "activityName": "com.legacy.dot.Launch", "label": "新展开", "requestedStyleId": "crystal", "requestedAtMs": 30, "arrived": false}
                ]
                """.trimIndent(),
                StandardCharsets.UTF_8,
            )
            val loadedLegacy = mgr.loadWaitlist()
            assertEquals(2, loadedLegacy.size)
            val legacyNoAct = loadedLegacy.first { it.packageName == "com.legacy.app" }
            val legacyMerged = loadedLegacy.first { it.packageName == "com.legacy.dot" }
            assertEquals("", legacyNoAct.activityName)
            assertEquals("crystal", legacyNoAct.requestedStyleId)
            assertEquals("com.legacy.dot.Launch", legacyMerged.activityName)
            assertEquals("crystal", legacyMerged.requestedStyleId)
            assertEquals("新展开", legacyMerged.label)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun waitlistHandlesConcurrentReadsAndWritesWithoutTempLeftovers() {
        val dir = Files.createTempDirectory("feedback-concurrency-test").toFile()
        try {
            val mgr = UnifiedFeedbackManager(baseDirOverride = dir)
            val catalog = sampleCatalog()
            val mapping = sampleMapping()
            val pool = Executors.newFixedThreadPool(4)
            val start = CountDownLatch(1)
            val failure = AtomicReference<Throwable?>(null)
            val futures = (0 until 4).map { worker ->
                pool.submit {
                    try {
                        start.await(5, TimeUnit.SECONDS)
                        repeat(25) { idx ->
                            val app = InstalledAppEntry("com.concurrent.w$worker", ".Act$idx", "W$worker-$idx")
                            when (idx % 4) {
                                0 -> mgr.addToWaitlist(listOf(app), if (idx % 8 == 0) "toast" else "ios6")
                                1 -> mgr.loadWaitlist()
                                2 -> mgr.reconcileAndSaveWaitlist(catalog, mapping)
                                else -> mgr.removeFromWaitlist(app.packageName, ".Act${idx - 1}")
                            }
                        }
                    } catch (t: Throwable) {
                        failure.compareAndSet(null, t)
                    }
                }
            }
            start.countDown()
            futures.forEach { it.get(15, TimeUnit.SECONDS) }
            pool.shutdownNow()

            assertNull("Unexpected concurrency failure: ${failure.get()}", failure.get())
            assertFalse(File(dir, "waitlist.json.tmp").exists())
            val finalList = mgr.loadWaitlist()
            assertTrue(finalList.isNotEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }
}
