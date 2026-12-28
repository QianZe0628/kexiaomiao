package cn.edu.haust.scraper.chaoxing

import java.math.BigDecimal
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

object ChaoxingParser {
    const val LOGIN_URL = "https://passport2.chaoxing.com/login?fid=&newversion=true&refer=https%3A%2F%2Fi.chaoxing.com"
    const val WORK_URL = "https://mooc1-api.chaoxing.com/work/stu-work"
    const val EXAM_URL = "https://mooc1-api.chaoxing.com/exam-ans/exam/phone/examcode"
    const val EXAM_TABLE_URL = "https://mooc1.chaoxing.com/exam-ans/exam/test/examcode/examlist?edition=1&nohead=0&fid="
    const val COURSE_LIST_URL = "https://mooc1-api.chaoxing.com/mycourse/backclazzdata?view=json&mcode="
    const val MOBILE_ORIGIN = "https://mobilelearn.chaoxing.com"
    const val STATS_ORIGIN = "https://stat2-ans.chaoxing.com"
    const val MOOC2_ORIGIN = "https://mooc2-ans.chaoxing.com"

    private const val JS_SPACE = """\u0009-\u000d\u0020\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000\ufeff"""
    private const val MINUTE_MS = 60_000L
    private val listOrigin = URI("https://mooc1-api.chaoxing.com/")
    private val tableOrigin = URI("https://mooc1.chaoxing.com/")
    private val mobileOriginUri = URI("$MOBILE_ORIGIN/")
    private val whitespace = Regex("[$JS_SPACE]+")
    private val edgeWhitespace = Regex("""\A[$JS_SPACE]+|[$JS_SPACE]+\z""")
    private val loginText = Regex(
        """登录学习通|学习通登录|超星(?:用户)?登录|超星通行证|请先登录|登录后(?:查看|访问)|登录(?:已)?过期|请重新登录|手机号/超星号""",
    )
    private val workExpired = Regex("已过期|已截止|已结束|超时|逾期|无法提交|不能提交")
    private val workExpiredClass = Regex("expired|overdue|timeout", RegexOption.IGNORE_CASE)
    private val workCommitted = Regex("已提交|已完成|待批阅|已批阅|已互评")
    private val workPending = Regex("未交|未提交|待提交|待完成|未完成|重做")
    private val workTimeUnits = Regex("天|小时|分钟|分")
    private val examFinished = Regex("已完成|待批阅|已提交|已批阅")
    private val examExpired = Regex("已过期|已结束")
    private val examNotStarted = Regex("未开始|尚未开始|待开始|未开考|距(?:离)?(?:开考|开始)")
    private val examInProgress = Regex("进行中|答题中|考试中")
    private val untilStart = Regex("""距(?:离)?(?:开考|开始)(?:还有)?[$JS_SPACE]*([^$JS_SPACE,，。]+)""")
    private val remainingPrefix = Regex("^剩余[：:]?")
    private val duration = Regex("""(?:([0-9]+)天)?(?:([0-9]+)个?小时)?(?:([0-9]+)分钟?)?""")
    private val dateTime = Regex("""([0-9]{4}[-/][0-9]{1,2}[-/][0-9]{1,2})[$JS_SPACE]+([0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?)""")
    private val sameDayEnd = Regex("""^[$JS_SPACE]*[-~～至到][$JS_SPACE]*([0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?)""")
    private val tableLink = Regex("""\bgo\([$JS_SPACE]*(['"])(.*?)\1[$JS_SPACE]*\)""")
    private val truncatedName = Regex("""(?:\.{3}|…)[》〉]?$""")
    private val jsonNumber = Regex("""-?(?:0|[1-9][0-9]*)(?:\.[0-9]+)?(?:[eE][+-]?[0-9]+)?""")
    private val courseAngleBrackets = Regex("[《》〈〉]")
    private val courseEllipsis = Regex("""\.{3,}$""")
    private val courseTermDecorations = Regex("""[《》〈〉【】\[\]()（）]""")
    private val courseTermYear = Regex("""\b20\d{2}\s*[-—~]\s*20\d{2}\s*[-—]?\s*[12]\b""")
    private val courseGradeYear = Regex("""\b20\d{2}级\b""")
    private val courseSemesterWords = Regex("""(?:第?[一二三四1234]学期|上学期|下学期|秋季|春季)""")
    private val courseSeparators = Regex("""[\s·\-_—]+""")
    private val apiPathPattern = Regex("""/(?:v\d+/)?apis?(?:/|$)""", RegexOption.IGNORE_CASE)
    private val progressCountsPattern = Regex("""(?:已完成|任务点完成数)\s*[：:]?\s*(\d+)\s*(?:个)?\s*[/／]\s*(\d+)""")
    private val pEncInputPattern = Regex("""<input\b(?=[^>]*\s(?:id|name)\s*=\s*(?:"pEnc"|'pEnc'|pEnc(?=[\s>])))[^>]*>""", RegexOption.IGNORE_CASE)
    private val inputValuePattern = Regex("""\svalue\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE)
    private val pEncAssignPattern = Regex("""\bpEnc['"]?\s*[:=]\s*['"]([^'"]+)['"]""")
    private val unixTimestampPattern = Regex("""^\d{10,13}$""")

    private val activityTypes = mapOf(
        "2" to "签到",
        "4" to "抢答",
        "5" to "主题讨论",
        "11" to "选人",
        "14" to "问卷",
        "17" to "直播",
        "35" to "分组任务",
        "42" to "随堂测验",
        "43" to "投票",
        "45" to "通知",
        "48" to "资料",
        "57" to "测验",
        "77" to "练习",
    )
    private val nonTaskActivityCodes = setOf("2", "4", "11", "17", "43", "45", "48")
    private val nonTaskActivityLabels = setOf("签到", "抢答", "选人", "直播", "投票", "通知", "资料")

    fun isLoginUrl(url: String): Boolean {
        val uri = resolveUrl(url) ?: return false
        return uri.isHttp() && uri.host.equals("passport2.chaoxing.com", ignoreCase = true)
    }

    fun isLoginHtml(html: String): Boolean {
        val doc = parseHtml(html)
        return loginText.containsMatchIn(doc.domText().normalizeText()) ||
            ("登录" in doc.textOf("title") && doc.selectFirst("input[type=password]") != null)
    }

    fun parseLeftTimeMinutes(text: String): Int? {
        val remaining = text.replace(whitespace, "").replace(remainingPrefix, "")
        if (remaining.isEmpty()) return null
        val (days, hours, minutes) = duration.matchEntire(remaining)?.destructured ?: return null
        val dayCount = days.ifEmpty { "0" }.toIntOrNull() ?: return null
        val hourCount = hours.ifEmpty { "0" }.toIntOrNull() ?: return null
        val minuteCount = minutes.ifEmpty { "0" }.toIntOrNull() ?: return null
        val total = dayCount * 1440L + hourCount * 60L + minuteCount
        return total.takeIf { it <= Int.MAX_VALUE }?.toInt()
    }

    fun isWorkExpired(work: ChaoxingWork): Boolean {
        if (!work.uncommitted) return false
        if (work.expired) return true
        val status = work.status.trimLegacy()
        val leftTime = work.leftTime.trimLegacy()
        if (workExpired.containsMatchIn(status) || workExpired.containsMatchIn(leftTime)) return true
        if (workTimeUnits.containsMatchIn(leftTime)) {
            val mins = parseLeftTimeMinutes(leftTime)
            if (mins != null && mins <= 0) return true
        }
        return false
    }

    fun isExamExpired(exam: ChaoxingExam, now: Long = System.currentTimeMillis()): Boolean {
        if (exam.expired) return true
        val status = exam.status.trimLegacy()
        val timeLeft = exam.timeLeft.trimLegacy()
        if (workExpired.containsMatchIn(status) || workExpired.containsMatchIn(timeLeft)) return true
        val window = parseExamWindowMs(timeLeft)
        if (window?.endMs != null && now > window.endMs) return true
        return false
    }

    fun parseExamWindowMs(text: String, zone: ZoneId = ZoneId.systemDefault()): ExamWindow? {
        val matches = dateTime.findAll(text).iterator()
        if (!matches.hasNext()) return null
        val first = matches.next()
        val (date, time) = first.destructured
        val start = localTimeMillis(date, time, zone)
        val end = if (matches.hasNext()) {
            val (endDate, endTime) = matches.next().destructured
            localTimeMillis(endDate, endTime, zone)
        } else {
            sameDayEnd.find(text.substring(first.range.last + 1))?.let {
                localTimeMillis(date, it.groupValues[1], zone)
            }
        }
        return ExamWindow(start, end)
    }

    fun formatCountdown(
        minutes: Int?,
        fallbackText: String = "",
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): CountdownBadge? {
        var resolvedMinutes = minutes
        val window = parseExamWindowMs(fallbackText, zone)
        if (window != null) {
            if (now < window.startMs) {
                val waitMins = max(1, ceil((window.startMs - now).toDouble() / MINUTE_MS).toInt())
                if (waitMins < 60) {
                    return CountdownBadge(waitMins.toString(), "分后开考", "${waitMins}分后开考", CountdownLevel.SOON)
                }
                if (waitMins < 24 * 60) {
                    val h = waitMins / 60
                    return CountdownBadge(h.toString(), "小时后", "${h}h 后开考", CountdownLevel.SOON)
                }
                val days = waitMins / 1440
                if (days <= 3) {
                    return CountdownBadge(days.toString(), "天后开考", "${days}天后开考", CountdownLevel.NORMAL)
                }
                val d = Instant.ofEpochMilli(window.startMs).atZone(zone).toLocalDate()
                val md = "${d.monthValue}/${d.dayOfMonth}"
                return CountdownBadge(md, "开考", "$md 开考", CountdownLevel.NORMAL)
            }
            if (window.endMs != null && resolvedMinutes == null) {
                resolvedMinutes = max(0, ceil((window.endMs - now).toDouble() / MINUTE_MS).toInt())
            }
        }
        if (resolvedMinutes == null) {
            val clean = fallbackText.replace(remainingPrefix, "").trimLegacy()
            if (clean.isEmpty()) return null
            val compact = if (clean.length > 10) "${clean.take(9)}…" else clean
            return CountdownBadge(compact.take(6), "", compact, CountdownLevel.NORMAL)
        }
        if (resolvedMinutes <= 0) {
            return CountdownBadge("即将", "截止", "即将截止", CountdownLevel.URGENT)
        }
        if (resolvedMinutes < 60) {
            return CountdownBadge(resolvedMinutes.toString(), "分钟", "剩 $resolvedMinutes 分钟", CountdownLevel.URGENT)
        }
        if (resolvedMinutes < 24 * 60) {
            val h = resolvedMinutes / 60
            val m = resolvedMinutes % 60
            return CountdownBadge(
                main = h.toString(),
                unit = if (m >= 30) "小时+" else "小时",
                short = if (m > 0) "剩 ${h}h ${m}m" else "剩 $h 小时",
                level = CountdownLevel.URGENT,
            )
        }
        val days = resolvedMinutes / 1440
        val remH = (resolvedMinutes % 1440) / 60
        if (days <= 3) {
            return CountdownBadge(
                main = days.toString(),
                unit = "天后",
                short = if (remH > 0) "$days 天 ${remH}h" else "$days 天后",
                level = CountdownLevel.SOON,
            )
        }
        return CountdownBadge(days.toString(), "天后", "$days 天后", CountdownLevel.NORMAL)
    }

    fun getWorkKey(work: ChaoxingWork): String = "work:${work.courseId}:${work.workId.ifBlank { work.title.trim() }}"

    fun getExamKey(exam: ChaoxingExam): String = "exam:${exam.courseId}:${exam.examId.ifBlank { exam.title.trim() }}"

    fun getActivityKey(activity: ChaoxingActivity): String =
        "activity:${activity.courseId}:${activity.activeId.ifBlank { activity.title.trim() }}"

    fun isNonTaskActivity(activity: ChaoxingActivity): Boolean {
        val code = activity.activeType.trim()
        if (code.isNotEmpty()) return code in nonTaskActivityCodes
        return activity.type.trim() in nonTaskActivityLabels
    }

    fun normalizeCourseForFilter(name: String): String =
        Normalizer.normalize(name, Normalizer.Form.NFKC)
            .replace(courseAngleBrackets, "")
            .replace(whitespace, " ")
            .trim()
            .lowercase()

    fun <T> filterByIgnoredCourses(
        items: List<T>,
        ignoredCourses: Collection<String>,
        getCourseNames: (T) -> List<String>,
    ): List<T> {
        val ignored = ignoredCourses.map(::normalizeCourseForFilter).filter(String::isNotEmpty)
        if (ignored.isEmpty()) return items
        return items.filter { item ->
            val names = getCourseNames(item).map(::normalizeCourseForFilter).filter(String::isNotEmpty)
            names.none { name ->
                val prefix = name.replace(courseEllipsis, "").trim()
                ignored.any { entry ->
                    if (entry == name) return@any true
                    val ignoredPrefix = entry.replace(courseEllipsis, "").trim()
                    (ignoredPrefix.isNotEmpty() && ignoredPrefix != entry && name.startsWith(ignoredPrefix)) ||
                        (prefix.isNotEmpty() && prefix != name && entry.startsWith(prefix))
                }
            }
        }
    }

    fun matchCourseToTimetable(chaoxingName: String, timetableNames: Collection<String>): Boolean {
        fun strip(raw: String): String = Normalizer.normalize(raw, Normalizer.Form.NFKC)
            .replace(courseTermDecorations, " ")
            .replace(courseTermYear, " ")
            .replace(courseGradeYear, " ")
            .replace(courseSemesterWords, " ")
            .replace(courseSeparators, "")
            .trim()
            .lowercase()

        val target = strip(chaoxingName)
        if (target.length < 2) return false
        for (raw in timetableNames) {
            val candidate = strip(raw)
            if (candidate.length < 2) continue
            if (target == candidate) return true
            if (target.length >= 3 && candidate.length >= 3 && (target.contains(candidate) || candidate.contains(target))) {
                return true
            }
        }
        return false
    }

    fun buildTodos(
        works: List<ChaoxingWork>,
        exams: List<ChaoxingExam>,
        activities: List<ChaoxingActivity> = emptyList(),
        hideNonTaskActivities: Boolean = true,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<ChaoxingTodo> {
        val out = mutableListOf<ChaoxingTodo>()
        for (w in works) {
            if (!w.uncommitted || isWorkExpired(w)) continue
            val minutes = parseLeftTimeMinutes(w.leftTime)
            out += ChaoxingTodo(
                key = getWorkKey(w),
                kind = ChaoxingTodoKind.WORK,
                title = w.title,
                course = w.course,
                courseId = w.courseId,
                rawTimeText = w.leftTime,
                status = w.status,
                url = w.url,
                minutes = minutes,
                urgent = minutes != null && minutes <= 24 * 60,
            )
        }
        for (e in exams) {
            if (e.finished || isExamExpired(e, now)) continue
            var minutes = parseLeftTimeMinutes(e.timeLeft)
            var urgent = minutes != null && minutes <= 24 * 60
            if (minutes == null) {
                val window = parseExamWindowMs(e.timeLeft, zone)
                if (window != null) {
                    if (now < window.startMs) {
                        minutes = max(1, ceil((window.startMs - now).toDouble() / MINUTE_MS).toInt())
                        urgent = minutes <= 24 * 60
                    } else if (window.endMs != null) {
                        minutes = max(0, ceil((window.endMs - now).toDouble() / MINUTE_MS).toInt())
                        urgent = minutes <= 24 * 60
                    }
                }
            }
            out += ChaoxingTodo(
                key = getExamKey(e),
                kind = ChaoxingTodoKind.EXAM,
                title = e.title,
                course = e.course,
                courseId = e.courseId,
                rawTimeText = e.timeLeft,
                status = e.status,
                url = e.url,
                minutes = minutes,
                urgent = urgent,
            )
        }
        for (a in activities) {
            if (!a.ongoing) continue
            if (hideNonTaskActivities && isNonTaskActivity(a)) continue
            val endTs = parseActivityEndTimeMs(a.endTime, zone)
            val minutes = endTs?.let { max(0, ceil((it - now).toDouble() / MINUTE_MS).toInt()) }
            out += ChaoxingTodo(
                key = getActivityKey(a),
                kind = ChaoxingTodoKind.ACTIVITY,
                title = a.title,
                course = a.courseName,
                courseId = a.courseId,
                rawTimeText = a.status,
                status = a.status,
                url = sanitizeActivityUrl(a.url, a.courseId, a.clazzId),
                minutes = minutes,
                urgent = minutes != null && minutes <= 1440,
                activityType = a.type,
            )
        }
        return out.sortedBy { it.minutes ?: Int.MAX_VALUE }
    }

    private fun parseActivityEndTimeMs(endTime: String, zone: ZoneId): Long? {
        val trimmed = endTime.trim()
        if (trimmed.isEmpty()) return null
        if (unixTimestampPattern.matches(trimmed)) {
            val raw = trimmed.toLongOrNull() ?: return null
            return if (trimmed.length == 10) raw * 1000L else raw
        }
        return parseExamWindowMs(trimmed, zone)?.startMs
    }

    fun activityListUrl(courseId: String, clazzId: String, nowMs: Long = System.currentTimeMillis()): String =
        "$MOBILE_ORIGIN/v2/apis/active/student/activelist?fid=0&courseId=${enc(courseId)}&classId=${enc(clazzId)}&showNotStartedActive=0&_=$nowMs"

    fun activityPageUrl(courseId: String, clazzId: String): String =
        "$MOBILE_ORIGIN/widget/pcpick/stu/index?courseId=${enc(courseId)}&jclassId=${enc(clazzId)}"

    fun sanitizeActivityUrl(rawUrl: String, courseId: String, clazzId: String): String {
        val fallback = activityPageUrl(courseId, clazzId)
        val candidate = rawUrl.trim()
        if (candidate.isEmpty()) return fallback
        val uri = resolveUrl(candidate, mobileOriginUri) ?: return fallback
        val host = uri.host?.lowercase() ?: return fallback
        if (!uri.isHttp() || !host.endsWith(".chaoxing.com") || uri.port >= 0 || !uri.rawUserInfo.isNullOrEmpty()) {
            return fallback
        }
        if (apiPathPattern.containsMatchIn(uri.rawPath.orEmpty())) return fallback
        return uri.httpsUrl()
    }

    fun courseMaterialsUrl(
        courseId: String,
        clazzId: String,
        cpi: String = "",
        folderId: String = "",
        folderEnc: String = "",
    ): String = buildString {
        append("$MOOC2_ORIGIN/mooc2-ans/coursedata/stu-datalist?courseid=${enc(courseId)}&clazzid=${enc(clazzId)}&cpi=${enc(cpi)}&ut=s")
        if (folderId.isNotEmpty()) append("&dataId=${enc(folderId)}")
        if (folderEnc.isNotEmpty()) append("&enc=${enc(folderEnc)}")
    }

    fun progressIndexUrl(course: ChaoxingCourse): String {
        val base = "$STATS_ORIGIN/study-data/index?courseid=${enc(course.courseId)}&clazzid=${enc(course.clazzId)}&cpi=${enc(course.cpi)}&ut=s"
        return if (course.enc.isNotEmpty()) "$base&stuenc=${enc(course.enc)}" else base
    }

    fun progressJobUrl(course: ChaoxingCourse, pEnc: String): String =
        "$STATS_ORIGIN/stat2/study-data/job?courseid=${enc(course.courseId)}&clazzid=${enc(course.clazzId)}&cpi=${enc(course.cpi)}&ut=s&pEnc=${enc(pEnc)}"

    fun parseActivityListJson(rawJson: String, course: ChaoxingCourse): List<ChaoxingActivity> {
        val root = try {
            Json.parseToJsonElement(rawJson)
        } catch (_: SerializationException) {
            return emptyList()
        }
        val rootObj = root as? JsonObject
        if (rootObj != null) {
            if (rootObj["result"] == JsonPrimitive(false) || rootObj["success"] == JsonPrimitive(false)) {
                return emptyList()
            }
        }
        val dataObj = rootObj?.get("data") as? JsonObject
        val list = listOfNotNull(
            dataObj?.get("activeList") as? JsonArray,
            dataObj?.get("list") as? JsonArray,
            dataObj?.get("data") as? JsonArray,
            rootObj?.get("activeList") as? JsonArray,
            rootObj?.get("data") as? JsonArray,
            root as? JsonArray,
        ).firstOrNull() ?: return emptyList()

        return list.mapNotNull { entry ->
            val item = entry as? JsonObject ?: return@mapNotNull null
            val activeId = (item.value("id") ?: item["activeId"]).field()
            val title = (item.value("nameOne") ?: item.value("name") ?: item["title"]).field()
            if (activeId.isEmpty() || title.isEmpty()) return@mapNotNull null
            val statusNum = item["status"].field().toIntOrNull()
            val ongoing = statusNum == 1
            val finished = statusNum == 2
            val activeType = item["activeType"].field()
            ChaoxingActivity(
                activeId = activeId,
                activeType = activeType,
                title = title,
                courseId = course.courseId,
                clazzId = course.clazzId,
                courseName = course.courseName,
                ongoing = ongoing,
                finished = finished,
                type = activityTypes[activeType] ?: "课堂活动",
                status = when {
                    ongoing -> "进行中"
                    finished -> "已结束"
                    else -> "未开始"
                },
                endTime = (item.value("endTime") ?: item["endTimeStamp"]).field(),
                url = sanitizeActivityUrl(item["url"].field(), course.courseId, course.clazzId),
            )
        }
    }

    data class ProgressPageScan(
        val completed: Int? = null,
        val total: Int? = null,
        val pEnc: String = "",
        val loginRequired: Boolean = false,
    )

    fun parseProgressPageHtml(html: String): ProgressPageScan {
        val text = html
            .replace(Regex("""<(script|style)\b[^>]*>[\s\S]*?</\1>""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""<[^>]+>"""), "")
            .replace(Regex("""&nbsp;|&#160;""", RegexOption.IGNORE_CASE), " ")
        if (loginText.containsMatchIn(text)) return ProgressPageScan(loginRequired = true)
        progressCountsPattern.find(text)?.let { match ->
            val done = match.groupValues[1].toIntOrNull()
            val total = match.groupValues[2].toIntOrNull()
            if (done != null && total != null && done in 0..total) {
                return ProgressPageScan(completed = done, total = total)
            }
        }
        val inputTag = pEncInputPattern.find(html)?.value
        val inputValue = inputTag?.let { inputValuePattern.find(it) }?.let { m ->
            m.groupValues[1].ifEmpty { m.groupValues[2] }.ifEmpty { m.groupValues[3] }
        }.orEmpty().trim()
        val assignValue = pEncAssignPattern.find(html)?.groupValues?.get(1).orEmpty().trim()
        return ProgressPageScan(pEnc = inputValue.ifEmpty { assignValue })
    }

    fun parseProgressJobJson(rawJson: String): Pair<Int, Int>? {
        val root = try {
            Json.parseToJsonElement(rawJson) as? JsonObject
        } catch (_: SerializationException) {
            null
        } ?: return null
        if (root["status"] != JsonPrimitive(true)) return null
        val data = root["data"] as? JsonObject ?: return null
        val completed = data["job"].field().toIntOrNull() ?: return null
        val total = data["publishJobNum"].field().toIntOrNull() ?: return null
        if (completed < 0 || completed > total) return null
        return completed to total
    }

    fun buildCourseProgress(course: ChaoxingCourse, completed: Int, total: Int): ChaoxingCourseProgress =
        ChaoxingCourseProgress(
            courseId = course.courseId,
            clazzId = course.clazzId,
            courseName = course.courseName,
            teacherName = course.teacher,
            completedTasks = completed,
            totalTasks = total,
            percent = if (total > 0) ((completed.toDouble() / total) * 100.0).roundToInt() else null,
            url = "$STATS_ORIGIN/study-data/index?courseid=${enc(course.courseId)}&clazzid=${enc(course.clazzId)}&cpi=${enc(course.cpi)}&ut=s",
        )

    fun isExamInProgress(exam: ChaoxingExam): Boolean =
        isExamInProgress(exam, System.currentTimeMillis())

    fun hasActiveExam(exams: List<ChaoxingExam>, manualDoneKeys: Set<String> = emptySet(), now: Long = System.currentTimeMillis()): Boolean =
        exams.any { exam ->
            if (getExamKey(exam) in manualDoneKeys) return@any false
            isExamInProgress(exam, now)
        }

    fun isExamInProgress(exam: ChaoxingExam, now: Long): Boolean {
        if (exam.finished || isExamExpired(exam, now)) return false
        val status = exam.status.trimLegacy()
        val timeLeft = exam.timeLeft.trimLegacy()
        val window = parseExamWindowMs(timeLeft)
        if (window != null) {
            val start = window.startMs
            val end = window.endMs
            if (now < start - 30 * MINUTE_MS) return false
            if (end == null) return true
            return now <= end && (end - start <= 360 * MINUTE_MS || end - now <= 180 * MINUTE_MS)
        }

        val combined = "$status $timeLeft"
        untilStart.find(combined)?.let {
            val minutes = parseLeftTimeMinutes(it.groupValues[1])
            return minutes != null && minutes <= 30
        }
        if (examNotStarted.containsMatchIn(combined)) return false
        if (examInProgress.containsMatchIn(status) || "剩余" in timeLeft) {
            val minutes = parseLeftTimeMinutes(timeLeft)
            return minutes == null || minutes <= 180
        }
        return false
    }

    private fun localTimeMillis(date: String, time: String, zone: ZoneId): Long {
        val (year, month, day) = date.split('-', '/').map(String::toInt)
        val clock = time.split(':').map(String::toLong)
        // JavaScript Date normalizes out-of-range fields and interprets years 00–99 as 1900–1999.
        return LocalDate.of(if (year < 100) year + 1900 else year, 1, 1)
            .plusMonths(month - 1L).plusDays(day - 1L).atStartOfDay()
            .plusHours(clock[0]).plusMinutes(clock[1]).plusSeconds(clock.getOrElse(2) { 0L })
            .atZone(zone).toInstant().toEpochMilli()
    }

    fun parseWorkListHtml(html: String): List<ChaoxingWork> =
        parseHtml(html).listRows("ul.nav").mapNotNull { row ->
            val raw = row.listLink()
            val option = row.selectFirst("div[role=option]") ?: row
            val title = option.textOf("p").ifEmpty { option.textOf(".tit") }.ifEmpty { option.textOf("h3") }
            if (title.isEmpty() || (raw.isEmpty() && option === row && option.selectFirst("span") == null)) {
                return@mapNotNull null
            }
            val link = resolveUrl(raw, listOrigin)?.takeIf { raw.isNotEmpty() && it.isChaoxingLink() }
            val params = link.parameters()
            val state = option.selectFirst("span.status, span[class*=status]") ?: option.selectFirst("span:nth-of-type(1)")
            val status = state?.domText().orEmpty().normalizeText()
            val stateClass = state?.className().orEmpty()
            val leftTime = option.textOf(".fr").ifEmpty { option.textOf(".time") }
            val expired = workExpired.containsMatchIn("$status $leftTime") ||
                workExpiredClass.containsMatchIn("$stateClass " + row.className())
            val uncommitted = !workCommitted.containsMatchIn(status) &&
                ("status" in stateClass || workPending.containsMatchIn(status))
            ChaoxingWork(
                workId = params.firstValue("taskrefId", "workId", "examId"),
                courseId = params.firstValue("courseId", "courseid"),
                clazzId = params.firstValue("clazzId", "classId"),
                title = title,
                course = option.textOf("span:nth-of-type(2)"),
                leftTime = leftTime,
                status = status.ifEmpty { if (expired) "已过期" else if (uncommitted) "待提交" else "已提交" },
                uncommitted = uncommitted,
                expired = expired,
                url = link?.httpsUrl() ?: WORK_URL,
            )
        }

    fun parseExamListHtml(html: String): List<ChaoxingExam> {
        val doc = parseHtml(html)
        val exams = if (doc.selectFirst("ul.ks_list") != null) {
            doc.listRows("ul.ks_list").mapNotNull(::readMobileExam)
        } else {
            doc.selectFirst("table.dataTable")?.select("tr.dataTr").orEmpty().mapNotNull(::readTableExam)
        }
        val now = System.currentTimeMillis()
        return exams.map { it.copy(inProgress = isExamInProgress(it, now)) }
    }

    private fun readMobileExam(row: Element): ChaoxingExam? {
        val raw = row.listLink()
        val title = row.textOf("dl > dt").ifEmpty { row.textOf("p") }.ifEmpty { row.textOf(".tit") }
        if (title.isEmpty() || (raw.isEmpty() && row.selectFirst("dl, .ks_state, .status") == null)) return null
        val link = resolveUrl(raw, listOrigin)?.takeIf { raw.isNotEmpty() && it.isChaoxingLink() }
        val params = link.parameters()
        val status = row.textOf("span.ks_state").ifEmpty { row.textOf(".status") }
        val image = row.selectFirst("div.ks_pic > img")?.attr("src").orEmpty()
        val finished = examFinished.containsMatchIn(status)
        val expired = "ks_02" in image || examExpired.containsMatchIn(status)
        return ChaoxingExam(
            examId = params.firstValue("taskrefId", "workId", "examId"),
            courseId = params.firstValue("courseId", "courseid"),
            classId = params.firstValue("classId", "clazzId"),
            title = title,
            course = row.attr("data-course-name").ifEmpty { row.textOf(".course-name") }.ifEmpty {
                params["courseName"].orEmpty()
            },
            timeLeft = row.textOf("dl > dd").ifEmpty { row.textOf(".fr") },
            status = status.ifEmpty { if (finished) "已完成" else if (expired) "已过期" else "进行中" },
            finished = finished,
            expired = expired,
            url = link?.httpsUrl() ?: EXAM_URL,
        )
    }

    private fun readTableExam(row: Element): ChaoxingExam? {
        val cells = row.select("td")
        if (cells.size < 6) return null
        val title = cells[1].domText().trimLegacy()
        if (title.isEmpty()) return null
        val examStatus = cells[4].domText().trimLegacy()
        val answerStatus = cells[5].domText().trimLegacy()
        val last = cells[cells.size - 1]
        val onclick = last.select("[onclick]").firstOrNull { it !== last }?.attr("onclick").orEmpty()
            .ifEmpty { last.attr("onclick") }
        val raw = tableLink.find(onclick)?.groupValues?.get(2).orEmpty()
        val link = resolveUrl(raw.ifEmpty { EXAM_TABLE_URL }, tableOrigin)?.takeIf { it.isChaoxingLink() }
        val params = link.parameters()
        val refer = resolveUrl(params["refer"].orEmpty().ifEmpty { "/" }, tableOrigin).parameters()
        fun param(vararg names: String) = names.firstNotNullOfOrNull { name ->
            refer[name].orEmpty().ifEmpty { params[name].orEmpty() }.takeIf(String::isNotEmpty)
        }.orEmpty()
        return ChaoxingExam(
            examId = param("examId"),
            courseId = param("courseId", "courseid", "moocId"),
            classId = param("classId", "clazzId", "clazzid"),
            title = title,
            course = row.attr("data-course-name").ifEmpty { param("courseName") },
            timeLeft = cells[2].domText().trimLegacy(),
            status = answerStatus.ifEmpty { examStatus },
            finished = examFinished.containsMatchIn(answerStatus),
            expired = examExpired.containsMatchIn(examStatus),
            url = link?.httpsUrl() ?: EXAM_TABLE_URL,
        )
    }

    fun mergeExams(primary: List<ChaoxingExam>, secondary: List<ChaoxingExam>): List<ChaoxingExam> {
        val unique = linkedMapOf<String, ChaoxingExam>()
        for (exam in primary.asSequence() + secondary.asSequence()) {
            val key = exam.examId.ifEmpty { exam.title }
            val previous = unique[key]
            unique[key] = previous?.copy(
                course = previous.course.ifEmpty { exam.course },
                courseId = previous.courseId.ifEmpty { exam.courseId },
                classId = previous.classId.ifEmpty { exam.classId },
                url = if (previous.url == EXAM_URL) exam.url else previous.url,
            ) ?: exam
        }
        return unique.values.toList()
    }

    fun parseCourseListJson(rawJson: String): List<ChaoxingCourse> {
        val root = try {
            Json.parseToJsonElement(rawJson) as? JsonObject
        } catch (_: SerializationException) {
            null
        }
        val channels = root?.get("channelList") as? JsonArray ?: return emptyList()
        val courses = linkedMapOf<Pair<String, String>, ChaoxingCourse>()
        for (entry in channels) {
            val channel = entry as? JsonObject ?: continue
            if (channel["cataid"] != JsonPrimitive("100000002")) continue
            val content = channel["content"] as? JsonObject ?: continue
            val items = (content["course"] as? JsonObject)?.get("data") as? JsonArray ?: continue
            val clazzData = (content["clazz"] as? JsonObject)?.get("data") as? JsonArray
            val clazz = clazzData?.firstOrNull() as? JsonObject
            val clazzId = (clazz.value("id") ?: content.value("clazzId") ?: content.value("id") ?: channel["key"]).field()
            for (entryItem in items) {
                val item = entryItem as? JsonObject ?: continue
                val courseId = (item.value("id") ?: item["courseId"]).field()
                val alternateName = item["courseName"].field()
                val fullName = item["fullCourseName"].field()
                val courseName = item["name"].field().ifEmpty { alternateName }.ifEmpty { fullName }
                if (courseId.isEmpty() || clazzId.isEmpty() || courseName.isEmpty()) continue
                val alias = listOf(fullName, alternateName).firstOrNull { it.isNotEmpty() && it != courseName }.orEmpty()
                courses.putIfAbsent(
                    courseId to clazzId,
                    ChaoxingCourse(
                        courseId = courseId,
                        clazzId = clazzId,
                        courseName = courseName,
                        teacher = (item.value("teacherfactor") ?: item["teacherName"]).field(),
                        cpi = (content.value("cpi") ?: clazz.value("cpi") ?: item["cpi"]).field(),
                        enc = (content.value("enc") ?: clazz.value("enc") ?: item["enc"]).field(),
                        pEnc = (content.value("pEnc") ?: clazz.value("pEnc") ?: item["pEnc"]).field(),
                        fullCourseName = alias,
                    ),
                )
            }
        }
        return courses.values.toList()
    }

    fun enrichCourseNames(
        works: List<ChaoxingWork>,
        exams: List<ChaoxingExam>,
        courses: List<ChaoxingCourse>,
    ): Pair<List<ChaoxingWork>, List<ChaoxingExam>> {
        fun needsName(name: String) = name.isEmpty() || truncatedName.containsMatchIn(name)
        val names = works.filter { it.courseId.isNotEmpty() && !needsName(it.course) }
            .associate { it.courseId to it.course }.toMutableMap()
        fun needsCatalog(courseId: String, name: String) =
            courseId.isNotEmpty() && needsName(name) && courseId !in names
        if (works.any { needsCatalog(it.courseId, it.course) } || exams.any { needsCatalog(it.courseId, it.course) }) {
            for (course in courses) names[course.courseId] = course.courseName
        }
        return works.map { it.copy(course = names[it.courseId].orEmpty().ifEmpty { it.course }) } to
            exams.map {
                if (needsName(it.course)) it.copy(course = names[it.courseId].orEmpty().ifEmpty { it.course }) else it
            }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun parseHtml(html: String): Document = Jsoup.parse(html).also {
        it.select("script, style, noscript, template, [hidden]").remove()
    }

    private fun Element.listRows(selector: String): List<Element> {
        val lists = select(selector)
        val list = lists.firstOrNull { it.selectFirst("li[data], li[data-url], [role=option], .ks_state") != null }
            ?: lists.firstOrNull() ?: return emptyList()
        return list.children().filter { row ->
            row.normalName() == "li" && (
                row.hasAttr("data") || row.hasAttr("data-url") || row.selectFirst("[role=option], .ks_state") != null ||
                    (!row.`is`(".loading, .loadmore, .placeholder, .empty") && row.domText().normalizeText().isNotEmpty())
                )
        }
    }

    private fun Element.listLink(): String = attr("data").ifEmpty { attr("data-url") }
        .ifEmpty { selectFirst("a[href]")?.attr("href").orEmpty() }.trimLegacy()

    private fun Element.domText(): String = buildString {
        forEachNode { if (it is TextNode) append(it.wholeText) }
    }

    private fun Element.textOf(selector: String): String =
        selectFirst(selector)?.domText().orEmpty().normalizeText()

    private fun String.normalizeText(): String = replace(whitespace, " ").trim(' ')

    private fun String.trimLegacy(): String = replace(edgeWhitespace, "")

    private fun resolveUrl(value: String, origin: URI? = null): URI? = try {
        val input = value.trim { it <= ' ' }.replace("\t", "").replace("\r", "").replace("\n", "")
            .replace(" ", "%20").replace("{", "%7B").replace("}", "%7D")
        val uri = URI(input)
        (origin?.resolve(uri) ?: uri).normalize()
    } catch (_: URISyntaxException) {
        null
    }

    private fun URI.isHttp(): Boolean = scheme.equals("https", true) || scheme.equals("http", true)

    private fun URI.isChaoxingLink(): Boolean =
        isHttp() && host?.endsWith(".chaoxing.com", ignoreCase = true) == true && rawUserInfo.isNullOrEmpty()

    private fun URI.httpsUrl(): String = buildString {
        append("https://").append(host.lowercase())
        if (port >= 0 && port != 443 && (port != 80 || scheme.equals("https", true))) append(':').append(port)
        append(rawPath.ifEmpty { "/" })
        rawQuery?.let { append('?').append(it) }
        rawFragment?.let { append('#').append(it) }
    }.let { URI(it).toASCIIString() }

    private fun URI?.parameters(): Map<String, String> = buildMap {
        for (part in this@parameters?.rawQuery.orEmpty().split('&')) {
            if (part.isEmpty()) continue
            val key = URLDecoder.decode(part.substringBefore('='), "UTF-8")
            val value = URLDecoder.decode(part.substringAfter('=', ""), "UTF-8")
            putIfAbsent(key, value)
        }
    }

    private fun Map<String, String>.firstValue(vararg names: String): String =
        names.firstNotNullOfOrNull { get(it)?.takeIf(String::isNotEmpty) }.orEmpty()

    private fun JsonObject?.value(key: String): JsonElement? = this?.get(key)?.takeUnless { it == JsonNull }

    private fun JsonElement?.field(): String {
        val value = this as? JsonPrimitive ?: return ""
        if (value.isString) return value.content.trimLegacy()
        if (!jsonNumber.matches(value.content)) return ""
        val number = value.content.toDoubleOrNull()?.takeIf(Double::isFinite) ?: return ""
        val decimal = BigDecimal.valueOf(number).stripTrailingZeros()
        return if (number == 0.0 || abs(number) in 1e-6..<1e21) decimal.toPlainString() else decimal.toString().lowercase()
    }
}
