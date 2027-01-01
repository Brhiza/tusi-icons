package com.alice.tusi.feedback

import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.RemoteCatalogRepository
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class UnifiedFeedbackTest {
    @Test
    fun matchesFeedbackSchemaAndDetectsArrivedWaitlistItems() {
        val dir = Files.createTempDirectory("feedback-test").toFile()
        try {
            val mgr = UnifiedFeedbackManager(baseDirOverride = dir)
            val entries = JSONArray().put(
                JSONObject()
                    .put("应用名", "测试应用")
                    .put("包名", "com.test.newapp")
                    .put("启动类", "com.test.newapp.MainActivity"),
            )
            val doc = UnifiedFeedbackManager.buildReportJson(
                assistantVersion = "1.0.0",
                styleDisplayName = "吐司拟物",
                styleKey = "toast",
                updateSlug = "toast-skeuomorphic",
                androidRelease = "15",
                brand = "vivo",
                entries = entries,
            )
            assertEquals("1.0.0", doc.getString("吐司版本"))
            assertEquals("吐司拟物", doc.getString("风格"))
            assertEquals("toast", doc.getString("风格键"))
            assertEquals("toast-skeuomorphic", doc.getString("更新标识"))
            assertEquals(1, doc.getJSONArray("入口").length())

            val pending = listOf(
                InstalledAppEntry("com.test.newapp", "com.test.newapp.MainActivity", "测试应用"),
                InstalledAppEntry("com.test.stillmissing", "com.test.stillmissing.Main", "仍未适配"),
            )
            val saved = mgr.addToWaitlist(pending, "toast")
            assertEquals(2, saved.size)
            assertTrue(saved.none { it.arrived })

            val catalog = RemoteCatalogRepository.parseCatalog(
                """
                {
                  "updatedAt": "2026-12-30T00:00:00Z",
                  "packs": [{"id": "toast", "name": "吐司拟物", "shortName": "拟物", "mode": "full", "mainCount": 1}],
                  "seriesGroups": [],
                  "categories": [],
                  "items": [{"id": "app_newapp", "n": "测试应用", "c": "工具", "p": "com.test.newapp", "m": 1}]
                }
                """.trimIndent(),
            )
            val mapping = RemoteCatalogRepository.parseMappingBundle(
                """
                {
                  "schemaVersion": 1,
                  "updatedAt": "2026-12-30T00:00:00Z",
                  "components": [["com.test.newapp/com.test.newapp.MainActivity", "app_newapp"]],
                  "packages": [],
                  "aliases": {},
                  "regionSeries": [],
                  "brandColors": {}
                }
                """.trimIndent(),
            )
            val reconciled = UnifiedFeedbackManager.reconcileWaitlist(saved, catalog, mapping)
            val newApp = reconciled.first { it.packageName == "com.test.newapp" }
            val missing = reconciled.first { it.packageName == "com.test.stillmissing" }
            assertTrue(newApp.arrived)
            assertFalse(missing.arrived)
        } finally {
            dir.deleteRecursively()
        }
    }
}
