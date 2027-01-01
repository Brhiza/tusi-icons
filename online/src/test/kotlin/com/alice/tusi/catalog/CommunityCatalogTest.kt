package com.alice.tusi.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunityCatalogTest {
    @Test
    fun parsesValidIndexAndRejectsPathTraversal() {
        val json = """
            {
              "schemaVersion": 1,
              "updatedAt": "2026-12-29",
              "assetBaseUrl": "https://tusi.cc/community/",
              "styles": { "toast": "拟物", "glass": "玻璃" },
              "authors": [
                { "id": "a1", "name": "小明", "avatar": "avatars/a1.png", "bio": "作者" }
              ],
              "icons": [
                {
                  "id": "i_ok",
                  "style": "toast",
                  "authorId": "a1",
                  "appName": "测试应用",
                  "packageName": "com.example.ok",
                  "component": "com.example.ok/.Main",
                  "iconPath": "icons/toast/ok.png",
                  "featured": true,
                  "popularity": 12
                },
                {
                  "id": "i_bad_traversal",
                  "style": "toast",
                  "authorId": "a1",
                  "appName": "越权测试",
                  "iconPath": "../secret.png"
                },
                {
                  "id": "i_bad_abs",
                  "style": "toast",
                  "authorId": "a1",
                  "appName": "绝对路径",
                  "iconPath": "/etc/passwd"
                }
              ]
            }
        """.trimIndent()

        val cat = CommunityCatalogRepository.parseCatalogJson(json)
        assertEquals("https://tusi.cc/community/", cat.assetBaseUrl)
        assertEquals(2, cat.styles.size)
        assertEquals(1, cat.icons.size)
        assertEquals("i_ok", cat.icons[0].id)
        assertEquals("小明", cat.icons[0].authorName)
        assertEquals("拟物", cat.icons[0].styleLabel)
        assertTrue(cat.icons[0].featured)
        assertFalse(CommunityCatalogRepository.isSafeRelativePath("../a.png"))
        assertFalse(CommunityCatalogRepository.isSafeRelativePath("/a.png"))
        assertTrue(CommunityCatalogRepository.isSafeRelativePath("icons/toast/a.png"))
    }
}
