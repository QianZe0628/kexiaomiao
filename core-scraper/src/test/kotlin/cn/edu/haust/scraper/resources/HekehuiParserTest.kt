package cn.edu.haust.scraper.resources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HekehuiParserTest {
    @Test
    fun parsesCatalogAndValidatesDocumentUrls() {
        val raw = """
            {
              "schemaVersion": 1,
              "updatedAt": "2026-12-15T10:00:00Z",
              "resources": [
                {
                  "id": "r1",
                  "title": "高等数学期末真题",
                  "discipline": "高等数学与理化",
                  "course": "高等数学 A",
                  "materialType": "历年真题",
                  "fileType": "pdf",
                  "fileSizeBytes": 2097152,
                  "year": "2025",
                  "summary": "含详细解答",
                  "r2Url": "https://files.luoyangcampus.cn/docs/math.pdf"
                }
              ],
              "aiNews": [
                {
                  "id": "a1",
                  "title": "AI 文献阅读指南",
                  "category": "科研效率",
                  "summary": "实用工具汇总",
                  "keyPoints": ["快读摘要", "公式提取"],
                  "content": "正文",
                  "sourceName": "河科汇",
                  "publishedAt": "2026-12-14"
                }
              ]
            }
        """.trimIndent()
        val catalog = HekehuiParser.parseCatalogJson(raw)
        assertNotNull(catalog)
        assertEquals(1, catalog!!.resources.size)
        assertEquals("2.00 MB", HekehuiParser.formatBytes(catalog.resources[0].fileSizeBytes))
        assertTrue(HekehuiParser.isAllowedDocumentUrl(catalog.resources[0].r2Url))
        assertFalse(HekehuiParser.isAllowedDocumentUrl("https://evil.example.com/a.pdf"))
    }

    @Test
    fun calculatesHaustGpa5AndStandardGpa4() {
        assertEquals(0.0, HekehuiParser.scoreToGpa5(59.0), 1e-6)
        assertEquals(1.0, HekehuiParser.scoreToGpa5(60.0), 1e-6)
        assertEquals(3.6, HekehuiParser.scoreToGpa5(86.0), 1e-6)
        assertEquals(4.0, HekehuiParser.scoreToGpa4(91.0), 1e-6)
        val summary = HekehuiParser.summarizeGpa(HekehuiParser.DEFAULT_GPA_COURSES)
        assertEquals(12.0, summary.totalCredits, 1e-6)
        assertTrue(summary.gpa5 in 3.5..3.8)
    }
}
