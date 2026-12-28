package cn.edu.haust.scraper.resources

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
data class FeaturedItem(
    val id: String = "",
    val tag: String = "",
    val title: String = "",
    val subtitle: String = "",
    val targetType: String = "",
    val targetId: String = "",
    val accentHint: String = "",
    val publishedAt: String = "",
)

@Serializable
data class AnnouncementItem(
    val id: String = "",
    val title: String = "",
    val department: String = "",
    val category: String = "",
    val summary: String = "",
    val content: String = "",
    val pinned: Boolean = false,
    val publishedAt: String = "",
    val sourceUrl: String = "",
)

@Serializable
data class ResourceImageItem(
    val url: String = "",
    val caption: String = "",
    val sizeBytes: Long = 0L,
)

@Serializable
data class ResourceItem(
    val id: String = "",
    val title: String = "",
    val discipline: String = "",
    val course: String = "",
    val materialType: String = "",
    val fileType: String = "pdf",
    val fileSizeBytes: Long = 0L,
    val year: String = "",
    val summary: String = "",
    val r2Url: String = "",
    val publishedAt: String = "",
    val aliases: List<String> = emptyList(),
    val examRelevant: Boolean = false,
    val contributor: String = "",
    val sourceType: String = "",
    val images: List<ResourceImageItem> = emptyList(),
)

@Serializable
data class JobItem(
    val id: String = "",
    val title: String = "",
    val company: String = "",
    val tier: String = "",
    val isVacationSpecial: Boolean = false,
    val salaryText: String = "",
    val settlement: String = "",
    val location: String = "",
    val workTime: String = "",
    val summary: String = "",
    val requirements: String = "",
    val contact: String = "",
    val licenseImageUrl: String = "",
    val auditNote: String = "",
    val publishedAt: String = "",
)

@Serializable
data class AiNewsItem(
    val id: String = "",
    val title: String = "",
    val category: String = "",
    val summary: String = "",
    val keyPoints: List<String> = emptyList(),
    val content: String = "",
    val sourceName: String = "",
    val sourceUrl: String = "",
    val publishedAt: String = "",
)

@Serializable
data class CampusCatalog(
    val schemaVersion: Int = 1,
    val updatedAt: String = "",
    val featured: List<FeaturedItem> = emptyList(),
    val announcements: List<AnnouncementItem> = emptyList(),
    val resources: List<ResourceItem> = emptyList(),
    val jobs: List<JobItem> = emptyList(),
    val aiNews: List<AiNewsItem> = emptyList(),
)

@Serializable
data class GpaCourseEntry(
    val id: String,
    val name: String,
    val credits: Double,
    val score: Double,
)

data class GpaSummary(
    val totalCredits: Double,
    val avgScore: Double,
    val gpa5: Double,
    val gpa4: Double,
)

object HekehuiParser {
    const val CATALOG_ENDPOINT = "https://files.luoyangcampus.cn/catalog.json"

    val STUDY_DISCIPLINES = listOf(
        "高等数学与理化",
        "计算机与软件",
        "机械与车辆",
        "电子与电气",
        "外语与四六级",
        "思政与人文通识",
        "经管与法学",
        "医学与农林",
        "考研与学科竞赛",
    )

    val AI_CATEGORIES = listOf("全部", "模型动态", "科研效率", "编程工具", "校园实践")

    val DEFAULT_GPA_COURSES = listOf(
        GpaCourseEntry("gpa-1", "高等数学 A", 5.5, 86.0),
        GpaCourseEntry("gpa-2", "大学英语", 3.5, 84.0),
        GpaCourseEntry("gpa-3", "程序设计基础", 3.0, 91.0),
    )

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val allowedDocPrefix = Regex("""^https://files\.luoyangcampus\.cn/""", RegexOption.IGNORE_CASE)

    fun isAllowedDocumentUrl(url: String): Boolean = allowedDocPrefix.containsMatchIn(url.trim())

    fun parseCatalogJson(rawJson: String): CampusCatalog? = try {
        val parsed = json.decodeFromString<CampusCatalog>(rawJson)
        parsed.takeIf { it.schemaVersion > 0 && it.updatedAt.isNotBlank() }
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "未知大小"
        if (bytes < 1024L) return "$bytes B"
        if (bytes < 1024L * 1024L) return String.format("%.1f KB", bytes / 1024.0)
        return String.format("%.2f MB", bytes / (1024.0 * 1024.0))
    }

    fun scoreToGpa5(score: Double): Double {
        if (!score.isFinite() || score < 60.0) return 0.0
        return ((score - 50.0) / 10.0).coerceIn(1.0, 5.0)
    }

    fun scoreToGpa4(score: Double): Double {
        if (!score.isFinite() || score < 60.0) return 0.0
        return when {
            score >= 90.0 -> 4.0
            score >= 85.0 -> 3.7
            score >= 82.0 -> 3.3
            score >= 78.0 -> 3.0
            score >= 75.0 -> 2.7
            score >= 72.0 -> 2.3
            score >= 68.0 -> 2.0
            score >= 64.0 -> 1.5
            else -> 1.0
        }
    }

    fun summarizeGpa(courses: List<GpaCourseEntry>): GpaSummary {
        var totalCredits = 0.0
        var weightedScore = 0.0
        var weightedGpa5 = 0.0
        var weightedGpa4 = 0.0
        for (c in courses) {
            if (c.credits <= 0.0) continue
            totalCredits += c.credits
            weightedScore += c.score * c.credits
            weightedGpa5 += scoreToGpa5(c.score) * c.credits
            weightedGpa4 += scoreToGpa4(c.score) * c.credits
        }
        return GpaSummary(
            totalCredits = totalCredits,
            avgScore = if (totalCredits > 0.0) weightedScore / totalCredits else 0.0,
            gpa5 = if (totalCredits > 0.0) weightedGpa5 / totalCredits else 0.0,
            gpa4 = if (totalCredits > 0.0) weightedGpa4 / totalCredits else 0.0,
        )
    }
}
