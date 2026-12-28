package cn.edu.haust.scraper.eams

import cn.edu.haust.scraper.model.ScrapeResult
import java.net.URI
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Serializable
data class CourseItem(
    val id: String,
    val name: String,
    val teacher: String,
    val room: String,
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weeks: List<Int>,
    val weeksText: String,
    val isExperiment: Boolean = false,
    val credits: Double? = null,
    val code: String = "",
    val category: String = "",
)

@Serializable
data class GradeItem(
    val courseCode: String,
    val courseName: String,
    val semester: String,
    val credits: Double,
    val scoreText: String,
    val numericScore: Double?,
    val gpa: Double?,
    val category: String = "",
    val passed: Boolean = true,
    val isRetake: Boolean = false,
)

@Serializable
data class GradesSummary(
    val items: List<GradeItem>,
    val totalCredits: Double,
    val weightedGpa: Double,
    val averageScore: Double?,
    val passedCount: Int,
    val failedCount: Int,
)

@Serializable
data class ExamItem(
    val id: String,
    val courseName: String,
    val dateText: String,
    val timeText: String,
    val room: String,
    val seatNumber: String,
    val status: String,
    val semester: String = "",
)

@Serializable
data class EamsMeta(
    val ids: String,
    val semesterId: String,
    val semesterName: String = "",
    val studentName: String = "",
    val studentId: String = "",
)

@Serializable
enum class EamsPageKind { EAMS, EXPIRED, NETWORK, UNEXPECTED }

/** HAUST's date-dependent bell schedule. Period numbers start at one. */
object PeriodSchedule {
    private fun periods(vararg times: String): List<Pair<LocalTime, LocalTime>> =
        times.map { LocalTime.parse(it.substringBefore('-')) to LocalTime.parse(it.substringAfter('-')) }

    private val mornings = periods("08:00-08:45", "08:55-09:40", "10:00-10:45", "10:55-11:40")
    private val summer = mornings + periods(
        "14:30-15:15", "15:20-16:05", "16:25-17:10", "17:20-18:05",
        "18:10-18:55", "19:30-20:15", "20:20-21:05", "21:10-21:55",
    )
    private val winter = mornings + periods(
        "14:00-14:45", "14:50-15:35", "15:55-16:40", "16:50-17:35",
        "17:40-18:25", "19:00-19:45", "19:50-20:35", "20:40-21:25",
    )

    val periodCount: Int get() = summer.size

    fun timesFor(period: Int, date: LocalDate): Pair<LocalTime, LocalTime>? =
        (if (date.monthValue in 5..9) summer else winter).getOrNull(period - 1)
}

@Serializable
data class ScheduledLiveSlot(
    val name: String,
    val room: String,
    val timeText: String,
    val remindAtMs: Long,
    val startAtMs: Long,
    val endAtMs: Long,
    val muteKey: String,
    val segments: List<Pair<Long, Long>>,
)

private val loginMessage = Regex("请(?:先|重新)登录|登录(?:状态)?已(?:失效|过期)|统一身份认证")
private val networkMessage = Regex("请不要过快点击|无法访问此网站|网页无法打开|Bad Gateway|Gateway Timeout|Service Unavailable", RegexOption.IGNORE_CASE)
private val semesterPattern = Regex("""20\d{2}\s*[-－–—]\s*20\d{2}\s*学年\s*第?\s*[一二三1-3]\s*学期""")
private val commonEmptyMessage = Regex("""(?:暂无|没有|无)(?:相关|任何)?(?:数据|记录)[。.!！]?""")

internal fun Document.semesterName(): String =
    semesterPattern.find(body().text())?.value?.filterNot(Char::isWhitespace).orEmpty()

internal fun isEmptyTableMessage(text: String): Boolean = commonEmptyMessage.matches(text)

internal fun Element.tableRows(): List<Element> =
    select("tr").filter { row -> row.parents().firstOrNull { it.normalName() == "table" } == this }

internal fun Element.cells(): List<Element> = children().filter { it.normalName() in setOf("td", "th") }

internal fun List<String>.field(vararg headers: String): Int = headers.firstNotNullOfOrNull { header ->
    indexOf(header).takeIf { it >= 0 }
} ?: -1

internal fun List<String>.valueAt(index: Int): String = getOrNull(index).orEmpty()

internal fun String.finiteNumber(): Double? = trim().toDoubleOrNull()?.takeIf(Double::isFinite)

internal fun parseError(stage: String, detail: String) = ScrapeResult.NetworkOrParseError(stage, detail)

internal inline fun <T> parseEamsPage(
    html: String,
    pageUrl: String?,
    stage: String,
    parse: (Document) -> ScrapeResult<T>,
): ScrapeResult<T> {
    val doc = Jsoup.parse(html)
    return when (classifyEamsPage(doc, pageUrl)) {
        EamsPageKind.EXPIRED -> ScrapeResult.AuthExpired("eams", "EAMS login required")
        EamsPageKind.NETWORK -> parseError(stage, "EAMS page could not be loaded")
        EamsPageKind.EAMS, EamsPageKind.UNEXPECTED -> parse(doc)
    }
}

internal fun classifyEamsPage(doc: Document, pageUrl: String?): EamsPageKind {
    val text = doc.text()
    val refresh = doc.select("meta[http-equiv]").firstOrNull { it.attr("http-equiv").equals("refresh", true) }
        ?.attr("content")?.substringAfter("url=", "")?.trim()?.trim('\'', '"')
    if (isLoginUrl(pageUrl) || isLoginUrl(refresh) ||
        doc.selectFirst("input[type=password]") != null || loginMessage.containsMatchIn(text) ||
        doc.select("form[action]").any { isLoginUrl(it.attr("action")) }
    ) return EamsPageKind.EXPIRED

    if (pageUrl != null && (
            pageUrl.isBlank() || pageUrl == "about:blank" ||
                pageUrl.startsWith("load-") || pageUrl.startsWith("chrome-error:")
            ) || networkMessage.containsMatchIn(text) || text.isBlank() && doc.selectFirst("script") == null
    ) return EamsPageKind.NETWORK

    return if (pageUrl?.contains("/eams/") == true) EamsPageKind.EAMS else EamsPageKind.UNEXPECTED
}

private fun isLoginUrl(url: String?): Boolean {
    val uri = url?.let { runCatching { URI(it) }.getOrNull() } ?: return false
    val host = uri.host.orEmpty().lowercase()
    val path = uri.path.orEmpty().trimEnd('/').lowercase()
    return path == "/cas/login" ||
        (host == "vpn.haust.edu.cn" || host == "webvpn.haust.edu.cn") &&
        path in setOf("", "/auth.htm", "/login", "/login.htm", "/login.html") ||
        path.startsWith("/eams/") && "login" in path.substringAfterLast('/')
}
