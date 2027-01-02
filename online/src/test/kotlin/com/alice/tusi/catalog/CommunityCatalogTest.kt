package com.alice.tusi.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunityCatalogTest {
    @Test
    fun parsesValidIndexAndEnforcesCommunityPolicyRules() {
        val validSha = "a".repeat(64)
        val json = """
            {
              "schemaVersion": 1,
              "updatedAt": "2026-12-29",
              "assetBaseUrl": "https://evil.example/community/",
              "styles": { "toast": "拟物", "glass": "玻璃", "../bad": "坏" },
              "authors": [
                { "id": "a1", "name": "小\u202E明\u0085", "avatar": "avatars/a1.png", "bio": "作者" },
                { "id": "BAD ID", "name": "坏作者", "avatar": "avatars/bad.png" }
              ],
              "icons": [
                {
                  "id": "i_ok",
                  "style": "toast",
                  "authorId": "a1",
                  "appName": "测试\u2066应用",
                  "packageName": "com.example.ok",
                  "component": "com.example.ok/.Main",
                  "iconPath": "icons/toast/ok.png",
                  "sha256": "$validSha",
                  "featured": true,
                  "popularity": 12
                },
                {
                  "id": "i_no_sha",
                  "style": "toast",
                  "authorId": "a1",
                  "appName": "缺哈希",
                  "packageName": "com.example.ok",
                  "iconPath": "icons/toast/no_sha.png"
                },
                {
                  "id": "i_bad_pkg",
                  "style": "toast",
                  "authorId": "a1",
                  "appName": "坏包名",
                  "packageName": "not_a_package",
                  "iconPath": "icons/toast/bad_pkg.png",
                  "sha256": "$validSha"
                },
                {
                  "id": "i_bad_query",
                  "style": "toast",
                  "authorId": "a1",
                  "appName": "查询注入",
                  "packageName": "com.example.ok",
                  "iconPath": "icons/toast/ok.png?x=1",
                  "sha256": "$validSha"
                },
                {
                  "id": "i_bad_traversal",
                  "style": "toast",
                  "authorId": "a1",
                  "appName": "越权测试",
                  "packageName": "com.example.ok",
                  "iconPath": "../secret.png",
                  "sha256": "$validSha"
                },
                {
                  "id": "i_bad_abs",
                  "style": "toast",
                  "authorId": "a1",
                  "appName": "绝对路径",
                  "packageName": "com.example.ok",
                  "iconPath": "/etc/passwd",
                  "sha256": "$validSha"
                }
              ]
            }
        """.trimIndent()

        val cat = CommunityCatalogRepository.parseCatalogJson(json)
        assertEquals(CommunityCatalogRepository.DEFAULT_ASSET_BASE_URL, cat.assetBaseUrl)
        assertEquals(2, cat.styles.size)
        assertEquals(1, cat.authors.size)
        assertEquals("小明", cat.authors["a1"]?.name)
        assertEquals(1, cat.icons.size)
        assertEquals("i_ok", cat.icons[0].id)
        assertEquals("测试应用", cat.icons[0].appName)
        assertEquals("小明", cat.icons[0].authorName)
        assertEquals("拟物", cat.icons[0].styleLabel)
        assertEquals(validSha, cat.icons[0].sha256)
        assertTrue(cat.icons[0].featured)

        assertFalse(CommunityCatalogRepository.isSafeRelativePath("../a.png"))
        assertFalse(CommunityCatalogRepository.isSafeRelativePath("/a.png"))
        assertFalse(CommunityCatalogRepository.isSafeRelativePath("icons/toast/a.png?x=1"))
        assertFalse(CommunityCatalogRepository.isSafeRelativePath("icons/toast/a.png#frag"))
        assertFalse(CommunityCatalogRepository.isSafeRelativePath("icons/%2e%2e/a.png"))
        assertFalse(CommunityCatalogRepository.isSafeRelativePath("icons//a.png"))
        assertFalse(CommunityCatalogRepository.isSafeRelativePath("icons/toast/a.jpg"))
        assertTrue(CommunityCatalogRepository.isSafeRelativePath("icons/toast/a.png"))
        assertTrue(CommunityCatalogRepository.isValidAssetBaseUrl("https://tusi.cc/community/"))
        assertTrue(CommunityCatalogRepository.isValidAssetBaseUrl("https://download.tusi.cc/community/"))
        assertFalse(CommunityCatalogRepository.isValidAssetBaseUrl("https://evil.example/community/"))

        val badSchema = runCatching {
            CommunityCatalogRepository.parseCatalogJson("""{"schemaVersion": 99, "icons": []}""")
        }
        assertTrue(badSchema.isFailure)
    }

    @Test
    fun buildCandidateUrlsPutsPublicMirrorsAndRawBeforeWorkerAndFiltersUnsafePrefixes() {
        val urls = CommunityCatalogRepository.buildCandidateUrls(
            relPath = "icons/toast/ok.png",
            mirrors = listOf(
                "https://gh-proxy.com/",
                "http://insecure.example/",
                "https://127.0.0.1/",
                "https://gh-proxy.org/",
                "https://gh-proxy.com/",
            ),
            fallbackAssetBaseUrl = "https://tusi.cc/community/",
        )
        assertEquals(
            listOf(
                "https://gh-proxy.com/https://raw.githubusercontent.com/Brhiza/tusi-community/main/icons/toast/ok.png",
                "https://gh-proxy.org/https://raw.githubusercontent.com/Brhiza/tusi-community/main/icons/toast/ok.png",
                "https://raw.githubusercontent.com/Brhiza/tusi-community/main/icons/toast/ok.png",
                "https://tusi.cc/community/icons/toast/ok.png",
                "https://download.tusi.cc/community/icons/toast/ok.png",
            ),
            urls,
        )
    }
}
