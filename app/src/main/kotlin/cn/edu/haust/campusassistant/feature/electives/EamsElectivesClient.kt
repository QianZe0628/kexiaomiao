package cn.edu.haust.campusassistant.feature.electives

import android.webkit.CookieManager
import cn.edu.haust.campusassistant.core.network.RouteMode
import cn.edu.haust.campusassistant.core.network.SchoolHttpClient
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveCalculator
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Cookie
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import cn.edu.haust.campusassistant.feature.academics.RoundElectedCourseRef
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

data class ElectiveProfile(
    val id: String,
    val name: String,
    val term: String,
    val timeRange: String,
    val notice: String,
    val open: Boolean,
    val enterUrl: String,
)

data class ElectiveProfilesResponse(
    val ok: Boolean,
    val profiles: List<ElectiveProfile> = emptyList(),
    val message: String = "",
    val authRequired: Boolean = false,
    val status: String = if (ok) "ok" else if (authRequired) "auth_required" else "error",
)

data class ElectiveDataResponse(
    val ok: Boolean,
    val profileId: String,
    val profileName: String = "",
    val courses: List<ElectiveCourse> = emptyList(),
    val message: String = "",
    val authRequired: Boolean = false,
    val captchaRequired: Boolean = false,
    val status: String = if (ok) "ok" else if (authRequired) "auth_required" else if (captchaRequired) "captcha_required" else "error",
    val electedIds: List<String> = emptyList(),
    val preElectedIds: List<String> = emptyList(),
    val otherElectedCourses: List<ElectiveCourse> = emptyList(),
    val termCreditLimit: Double? = null,
    val termCreditsElected: Double? = null,
    val queryStdCountUrl: String? = null,
    val projectId: String? = null,
    val semesterId: String? = null,
    val hisCourseStates: Map<String, String> = emptyMap(),
    val courseSubstitutions: Map<String, Set<String>> = emptyMap(),
    val checkTimeConflict: Boolean? = null,
    val noRetake: Boolean = false,
    val limitGradeByLesson: Map<String, String> = emptyMap(),
    val limitMajorsByLesson: Map<String, String> = emptyMap(),
    val limitAdminclassesByLesson: Map<String, String> = emptyMap(),
)

data class ElectiveOperateResponse(
    val ok: Boolean,
    val message: String,
    val authRequired: Boolean = false,
    val captchaRequired: Boolean = false,
    val status: String = if (ok) "ok" else if (authRequired) "auth_required" else if (captchaRequired) "captcha_required" else "error",
)

/**
 * 教务直连选课客户端（对齐 PR #40 隐私与安全红线）：
 * - 零落盘（纯内存计算）；
 * - 仅允许直连学校教务域名（WebVPN `jwgl-haust-edu-cn-s.haust.edu.cn/eams/` 与校内直连 `jwgl.haust.edu.cn/eams/`），
 *   严格禁用校外重定向，仅允许校内同源 `/eams/` 安全跳转；
 * - 写入间隔 1200ms，补齐 defaultPage 同源 Referer 与 X-Requested-With: XMLHttpRequest；
 * - 使用安全字面量扫描器解析 lessonJSONs 与 lessonId2Counts，绝不执行远端脚本。
 */
object EamsElectivesClient {
    const val BASE = "https://jwgl-haust-edu-cn-s.haust.edu.cn/eams/"
    const val DIRECT_BASE = "https://jwgl.haust.edu.cn/eams/"
    const val PORTAL_URL = "${BASE}stdElectCourse.action"
    internal val ALLOWED_BASES = listOf(BASE, DIRECT_BASE)


    private val authPattern = Regex("<input\\b[^>]*type=[\"']?password\\b|统一身份认证|请重新登录|会话已(?:过期|失效)|loginForm", RegexOption.IGNORE_CASE)
    private val captchaPattern = Regex("<input\\b[^>]*(?:name|id)=[\"']?(?:captcha|verifyCode|validCode|randCode|verificationCode)\\b|请(?:先)?输入验证码|验证码(?:错误|不正确)", RegexOption.IGNORE_CASE)
    private val notOpenPattern = Regex("不在选课时间|不在开放时间|(?:选课|轮次)(?:尚未开始|未开始|已结束|未开放)|暂无(?:开放的)?选课(?:轮次|批次)|没有可用的选课")
    private val ratePattern = Regex("请不要过快点击|操作(?:过于)?频繁|请求过于频繁")
    private val validIdRegex = Regex("^\\d{1,20}$")
    private val termRegex = Regex("\\d{4}\\s*[-–/]\\s*\\d{4}(?:\\s*(?:学年)?\\s*第?\\s*[12一二]\\s*(?:学期)?|\\s*-\\s*[12])?")
    private val dateRangeRegex = Regex("\\d{4}[-/.年]\\d{1,2}[-/.月]\\d{1,2}[^\\r\\n<]{0,48}?(?:[~～—–至-]\\s*\\d{4}[-/.年]\\d{1,2}[-/.月]\\d{1,2}[^\\r\\n<]{0,20}|日[^\\r\\n<]{0,24})?")
    private val genericActionRegex = Regex("^(?:\\d+|(?:点击)?(?:进入选课|开始选课|立即选课|进入|选课|查看|开放|未开放|关闭|已结束|已关闭|暂未开放|操作)[>\\s»→›!！]*)$")
    private val genericNoticeHeadingRegex = Regex("^(?:注意事项|选课须知|温馨提示|提示|说明|公告|选课说明|选课限制|选课时间|开放时间|退课时间|选课范围|选课对象|选课要求|选课规则|面向对象(?:及要求)?|基本信息|选课公告|学生选课|网上选课|我的选课|选课入口|选课列表|开放轮次|轮次列表)[:：]?$")
    private val scriptBlockRegex = Regex("""<script\b[^>]*>[\s\S]*?</script>""", RegexOption.IGNORE_CASE)
    private val cardOpenRegex = Regex("""<(?:div|section|fieldset|table)\b[^>]*(?:id|class)=["'][^"']*(?:electIndexNotice|ajax_container|elect_?box|profile|panel|card|notice_?box)[^"']*["'][^>]*>|<fieldset\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val headingTagRegex = Regex("""<(h[1-5]|legend|th)\b[^>]*>([\s\S]*?)</\1>""", RegexOption.IGNORE_CASE)
    private val titleClassTagRegex = Regex("""<(div|span|p|b|strong)\b[^>]*class=["'][^"']*(?:title|head|name)[^"']*["'][^>]*>([\s\S]*?)</\1>""", RegexOption.IGNORE_CASE)
    private val boldCellRegex = Regex("""<(b|strong|td)\b[^>]*>([\s\S]*?)</\1>""", RegexOption.IGNORE_CASE)
    private val leadingDateRegex = Regex("""^\d{4}[-/.年]\d{1,2}[-/.月]\d{1,2}""")
    private val namedRoundRegex = Regex("""^(?:轮次名称|选课名称|选课批次)[:：]\s*(.+)$""")
    private val roundKeywordRegex = Regex("""选课|公选|通识|专业|重修|补退选|正选|预选|体育|轮次|批次|学期""")
    private val countdownRegex = Regex("""electIndexNotice\d+|checkBegin|stdElectCourse!defaultPage\.action""", RegexOption.IGNORE_CASE)


    @Volatile var recoverSession: (suspend () -> Boolean)? = null
    @Volatile var routeModeProvider: (() -> RouteMode)? = null
    @Volatile var activeRouteHint: (() -> RouteMode?)? = null
    private val identityGate = Any()
    private val backgroundSyncMutex = Mutex()
    @Volatile private var lastBackgroundSyncMs = 0L
    private val http = EamsSchoolHttp(
        routeModeProvider = { routeModeProvider?.invoke() ?: RouteMode.AUTO },
        activeRouteHint = { activeRouteHint?.invoke() },
    )
    private val service = ElectiveService(http, {
        (recoverSession?.invoke() == true).also { if (it) http.adoptBrowserIdentity() }
    }, http::reset)

    fun resetElectiveMemoryState() {
        lastBackgroundSyncMs = 0L
        service.reset(clearSessionStore = true)
    }

    fun onAuthSessionRefreshed() {
        lastBackgroundSyncMs = 0L
        synchronized(identityGate) {
            service.reset(clearSessionStore = false)
            http.adoptBrowserIdentity()
        }
    }

    suspend fun syncPublicElectiveSelectionsInMemory(force: Boolean = false): Boolean =
        backgroundSyncMutex.withLock {
            val now = System.nanoTime() / 1_000_000
            if (!force && ElectiveSessionStore.roundElectedCourses.value.isNotEmpty() &&
                lastBackgroundSyncMs > 0L && now - lastBackgroundSyncMs < 60_000L
            ) {
                return@withLock true
            }
            val profilesRes = fetchProfiles(force = false)
            if (!profilesRes.ok || profilesRes.profiles.isEmpty()) return@withLock false
            val publicRegex = Regex("公选|通识")
            val wholeSchoolRegex = Regex("全校课表|全校")
            val target = profilesRes.profiles.firstOrNull { it.open && publicRegex.containsMatchIn(it.name) }
                ?: profilesRes.profiles.firstOrNull { publicRegex.containsMatchIn(it.name) }
                ?: profilesRes.profiles.firstOrNull { it.open && !wholeSchoolRegex.containsMatchIn(it.name) }
                ?: return@withLock false
            val dataRes = fetchProfileCourses(target.id, force = force, reuseCatalog = true)
            if (dataRes.ok) {
                lastBackgroundSyncMs = System.nanoTime() / 1_000_000
            }
            dataRes.ok
        }


    fun activePortalUrl(fallbackUrl: String = PORTAL_URL): String {
        val base = http.currentActiveBase()
        return runCatching { remapEamsBase(fallbackUrl, base) }.getOrDefault("${base}stdElectCourse.action")
    }
    suspend fun fetchProfiles(force: Boolean = false): ElectiveProfilesResponse {
        invalidateIfIdentityChanged()
        return service.fetchProfiles(force)
    }

    suspend fun fetchProfileCourses(profileId: String, force: Boolean = false, reuseCatalog: Boolean = false): ElectiveDataResponse {
        invalidateIfIdentityChanged()
        return service.fetchProfileCourses(profileId, force, reuseCatalog)
    }

    suspend fun operateCourse(profileId: String, lessonId: String, elect: Boolean): ElectiveOperateResponse {
        invalidateIfIdentityChanged()
        return service.operateCourse(profileId, lessonId, elect)
    }

    private fun invalidateIfIdentityChanged() = synchronized(identityGate) {
        if (http.adoptBrowserIdentity()) service.reset(clearSessionStore = false)
    }

    internal fun urlFor(action: String, param: String, id: String): String {
        require(validIdRegex.matches(id)) { "选课编号无效" }
        return "${BASE}stdElectCourse!$action.action?$param=$id"
    }

    private val rateLimitFastRegex = Regex("请不要过快点击|操作(?:过于)?频繁|请求过于频繁")
    private val evalHintRegex = Regex("""((?:请先完成|尚未完成|未完成)[^。；\n]{0,48}评教[^。；\n]{0,12})""")
    private val termCreditsLimitRegex = Regex("""本学期学分上限\s*[:：]?\s*(\d+(?:\.\d+)?)""")
    private val termCreditsElectedIdRegex = Regex("""id=['"]plan-termCreditsCons-elected['"][^>]*>\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
    private val termCreditsElectedFallbackRegex = Regex("""本学期学分上限[^(\n]{0,20}[(（]\s*已选\s*[:：]\s*(\d+(?:\.\d+)?)""")

    internal fun failure(response: EamsHttpResponse): Pair<String, String>? {
        val body = response.body
        return when {
            eamsRateLimited(response) -> "rate_limited" to "教务提示点击过快，请稍后再试"
            eamsAuthRequired(response) -> "auth_required" to "教务登录已过期，请重新登录"
            "评教" in body -> {
                val combined = (listOf(eamsVisibleText(body)) + eamsAlerts(body)).joinToString(" ")
                val evaluation = evalHintRegex.find(combined)?.value
                when {
                    evaluation != null -> "eval_required" to evaluation
                    captchaPattern.containsMatchIn(body) -> "captcha_required" to "请在官方原页完成验证码"
                    response.code !in 200..299 -> "error" to "教务接口返回 HTTP ${response.code}"
                    notOpenPattern.containsMatchIn(body) && notOpenPattern.containsMatchIn(eamsVisibleText(body)) ->
                        "not_open" to "该轮次当前不在选课开放时间"
                    else -> null
                }
            }
            captchaPattern.containsMatchIn(body) -> "captcha_required" to "请在官方原页完成验证码"
            response.code !in 200..299 -> "error" to "教务接口返回 HTTP ${response.code}"
            notOpenPattern.containsMatchIn(body) && notOpenPattern.containsMatchIn(eamsVisibleText(body)) ->
                "not_open" to "该轮次当前不在选课开放时间"
            else -> null
        }
    }

    internal fun parseOperation(body: String, elect: Boolean): ElectiveOperateResponse {
        val plain = (listOf(eamsVisibleText(body)) + eamsAlerts(body)).joinToString(" ")
        failure(EamsHttpResponse(200, plain))?.let { (status, message) ->
            return operateFailure(status, message)
        }
        if (Regex("失败|不能|未成功|重复|人数已满|无余量|不可|不允许|已选过|未选中|(?:选课|退课).*冲突").containsMatchIn(plain))
            return operateFailure("rejected", plain.replace(Regex("""\d{8,}"""), "").trim().take(120))
        val success = if (elect) Regex("""(?:选课|选中|选择|预选|操作)\s*(?:操作\s*)?成功""")
            else Regex("""(?:退课|退选|取消选课|操作)\s*(?:操作\s*)?成功""")
        return if (success.containsMatchIn(plain)) ElectiveOperateResponse(true, if (elect) "选课成功" else "退课成功")
        else operateFailure("error", "教务未明确返回结果，请刷新列表确认是否生效")
    }

    internal fun operateFailure(status: String, message: String) = ElectiveOperateResponse(false, message,
        authRequired = status == "auth_required", captchaRequired = status == "captcha_required",
        status = if (status == "not_open") "rejected" else status)

    private fun visibleText(html: String) = eamsVisibleText(html)

    private fun extractProfileId(block: String): String? =
        Regex("(?:electionProfile\\.id|profileId)\\s*=\\s*(\\d{1,20})(?!\\d)", RegexOption.IGNORE_CASE).find(block)?.groupValues?.get(1)
            ?: Regex("(?:electCourse|enterElectCourse|enterProfile|openProfile)\\s*\\(\\s*['\"]?(\\d{1,20})(?!\\d)", RegexOption.IGNORE_CASE).find(block)?.groupValues?.get(1)

    private fun isNoiseTitle(value: String, timeRange: String, term: String): Boolean {
        val s = value.replace(Regex("\\s+"), " ").trim()
        return s.isEmpty() ||
            s.length > 60 ||
            genericActionRegex.matches(s) ||
            genericNoticeHeadingRegex.matches(s) ||
            s == timeRange ||
            s == term ||
            s.endsWith(":") ||
            s.endsWith("：") ||
            leadingDateRegex.containsMatchIn(s)
    }

    private fun pickCardTitle(beforeHtml: String, timeRange: String, term: String): String? {
        val lastCard = cardOpenRegex.findAll(beforeHtml).lastOrNull()
        val cardBefore = if (lastCard != null) beforeHtml.substring(lastCard.range.first) else beforeHtml

        val headingCandidates = (headingTagRegex.findAll(cardBefore) + titleClassTagRegex.findAll(cardBefore))
            .sortedBy { it.range.first }
        for (match in headingCandidates) {
            val candidate = visibleText(match.groupValues[2])
            if (!isNoiseTitle(candidate, timeRange, term)) return candidate
        }
        for (match in boldCellRegex.findAll(cardBefore)) {
            val candidate = visibleText(match.groupValues[2])
            val normalized = namedRoundRegex.find(candidate)?.groupValues?.get(1)?.trim() ?: candidate
            if (!isNoiseTitle(normalized, timeRange, term)) return normalized
        }
        val lines = cardBefore
            .replace(Regex("""<(script|style)\b[^>]*>[\s\S]*?</\1>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""</?(?:div|p|br|li|tr|td|h[1-6]|legend|fieldset|table)\b[^>]*>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]*>"), " ")
            .split(Regex("\\r?\\n"))
            .map { decodeEamsHtml(it).replace(Regex("\\s+"), " ").trim() }
            .filter { !isNoiseTitle(it, timeRange, term) }
        return lines.firstOrNull { roundKeywordRegex.containsMatchIn(it) }
    }

    internal fun hasCountdownProfiles(html: String): Boolean = countdownRegex.containsMatchIn(html)

    internal fun parseProfilesHtml(html: String): List<ElectiveProfile> {
        val cleanHtml = scriptBlockRegex.replace(html, " ")
        val map = LinkedHashMap<String, ElectiveProfile>()

        // 1. Scan <tr> rows first
        for (m in Regex("""<tr\b[^>]*>[\s\S]*?</tr>""", RegexOption.IGNORE_CASE).findAll(cleanHtml)) {
            val block = m.value
            val id = extractProfileId(block) ?: continue
            if (id in map) continue
            val cells = Regex("""<td\b[^>]*>([\s\S]*?)</td>""", RegexOption.IGNORE_CASE)
                .findAll(block).map { visibleText(it.groupValues[1]) }.toList()
            val displayed = visibleText(block)
            val term = termRegex.find(displayed)?.value.orEmpty()
            val timeRange = cells.firstOrNull { leadingDateRegex.containsMatchIn(it) || dateRangeRegex.containsMatchIn(it) }.orEmpty()
            val openTagAttr = eamsAttributes(block.substringBefore('>'))["title"].orEmpty()
            val rawName = openTagAttr.takeIf { it.isNotBlank() && !genericActionRegex.matches(it) }
                ?: cells.firstOrNull {
                    it.isNotBlank() && !genericActionRegex.matches(it) &&
                        (term.isEmpty() || !it.contains(term)) && it != timeRange
                }
                ?: displayed.takeIf { it.isNotBlank() && !genericActionRegex.matches(it) }
                ?: if (term.isNotEmpty()) "$term 选课轮次 ${map.size + 1}" else "选课轮次 ${map.size + 1}"
            val notice = cells.filter { it != rawName && it != timeRange && it != term && !genericActionRegex.matches(it) }.joinToString(" ")
            val open = !notOpenPattern.containsMatchIn(displayed) && !Regex("未开放|已结束|未开始|已关闭").containsMatchIn(displayed) &&
                !Regex("\\sdisabled(?:\\s|[=>])", RegexOption.IGNORE_CASE).containsMatchIn(block)
            map[id] = ElectiveProfile(
                id = id,
                name = rawName,
                term = term,
                timeRange = timeRange,
                notice = notice,
                open = open,
                enterUrl = urlFor("defaultPage", "electionProfile.id", id),
            )
        }

        // 2. Scan standalone <a>/<button> anchors outside <script> tags
        data class AnchorHit(val id: String, val start: Int, val end: Int, val block: String)
        val anchors = mutableListOf<AnchorHit>()
        for (m in Regex("<(a|button)\\b[^>]*>[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE).findAll(cleanHtml)) {
            val block = m.value
            val id = extractProfileId(block) ?: continue
            if (id in map || anchors.any { it.id == id }) continue
            anchors += AnchorHit(id, m.range.first, m.range.last + 1, block)
        }
        anchors.forEachIndexed { index, anchor ->
            val prevEnd = if (index > 0) anchors[index - 1].end else 0
            val nextStart = if (index + 1 < anchors.size) anchors[index + 1].start else cleanHtml.length
            val winStart = maxOf(prevEnd, anchor.start - 2500)
            val winEnd = minOf(nextStart, anchor.end + 500)
            val beforeHtml = cleanHtml.substring(winStart, anchor.start)
            val windowText = visibleText(cleanHtml.substring(winStart, winEnd))
            val term = termRegex.find(windowText)?.value.orEmpty()
            val timeRange = dateRangeRegex.find(windowText)?.value?.trim().orEmpty()
            val order = map.size + 1
            val attrTitle = eamsAttributes(anchor.block.substringBefore('>'))["title"].orEmpty()
            val picked = attrTitle.takeIf { it.isNotBlank() && !genericActionRegex.matches(it) }
                ?: pickCardTitle(beforeHtml, timeRange, term)
                ?: if (term.isNotEmpty()) "$term 选课轮次 $order" else "选课轮次 $order"
            val notice = if (timeRange.isNotEmpty()) windowText.replace(picked, "").trim().take(120) else ""
            val open = !notOpenPattern.containsMatchIn(windowText) && !Regex("未开放|已结束|未开始|已关闭").containsMatchIn(windowText) &&
                !Regex("\\sdisabled(?:\\s|[=>])", RegexOption.IGNORE_CASE).containsMatchIn(anchor.block)
            map[anchor.id] = ElectiveProfile(
                id = anchor.id,
                name = picked,
                term = term,
                timeRange = timeRange,
                notice = notice,
                open = open,
                enterUrl = urlFor("defaultPage", "electionProfile.id", anchor.id),
            )
        }
        return map.values.toList()
    }


    internal fun parseJsLiteral(literal: String): JsonElement = EamsLiteral(literal).let { parser ->
        val value = parser.value()
        require(parser.atEnd()) { "教务数据字面量后含额外内容" }
        value
    }

    private fun assigned(source: String, names: String): JsonElement? =
        assignedClean(stripEamsJsComments(source), names)

    private fun assignedClean(script: String, names: String): JsonElement? {
        val found = Regex("""(?:^|[^\w$])(?:$names)\s*=\s*(?!=)""").find(script) ?: return null
        val tail = script.drop(found.range.last + 1)
        val reader = EamsLiteral(tail)
        val value = reader.value()
        val after = tail.drop(reader.offset)
        require(after.isBlank() || after.trimStart().startsWith(';') || after.trimStart().startsWith("</script") ||
            Regex("""^[ \t]*\r?\n[ \t]*(?:var|let|const)\s""").containsMatchIn(after)) { "教务数据字面量边界不完整" }
        return value
    }

    private fun assignedIds(source: String): List<String> =
        assignedIdsClean(stripEamsJsComments(source))

    private fun assignedIdsClean(script: String): List<String> {
        val literal = runCatching { assignedClean(script, "electedIds|electedLessonIds|electedLessonJSONs|selectedLessonIds") }.getOrNull()
        val direct = when (literal) {
            is JsonArray -> literal.map { if (it is JsonObject) it.optString("id").ifBlank { it.optString("lessonId") }
                else (it as? JsonPrimitive)?.contentOrNull.orEmpty() }
            is JsonObject -> literal.filterValues { it is JsonPrimitive && it.contentOrNull in setOf("true", "1") }.keys.map { it.removePrefix("l") }
            is JsonPrimitive -> literal.contentOrNull.orEmpty().split(Regex("[,;\\s]+"))
            else -> emptyList()
        }
        return (direct + indexedIdsClean(script, "electedIds", false)).filter(validIdRegex::matches).distinct()
    }

    private fun indexedIds(source: String, key: String, pre: Boolean): List<String> =
        indexedIdsClean(stripEamsJsComments(source), key, pre)

    private fun indexedIdsClean(script: String, key: String, pre: Boolean): List<String> {
        if (key !in script) return emptyList()
        val pattern = Regex("""\b$key\s*\[\s*['"]?l?(\d{1,20})['"]?\s*\]\s*=\s*(true|\d+)\s*(?=;|$|</script>)""")
        return pattern.findAll(script).filter { pre || it.groupValues[2] in setOf("true", "1") }
            .map { it.groupValues[1] }.distinct().toList()
    }

    private fun embeddedRows(html: String, key: String): JsonArray =
        embeddedRowsClean(stripEamsJsComments(html), key)

    private fun embeddedRowsClean(script: String, key: String): JsonArray {
        val node = runCatching { assignedClean(script, key) }.getOrNull()
        return when (node) {
            is JsonArray -> node
            is JsonPrimitive -> runCatching { parseJsLiteral(node.content) as? JsonArray }.getOrNull()
            else -> null
        } ?: JsonArray(emptyList())
    }

    private val limitMapRegex = Regex("""\blimit(Grade|Majors|Adminclass)Map\s*\[\s*['"](\d{1,20})['"]\s*\]\s*=\s*['"]([^'"]*)['"]""")
    private val hisCourseRegex = Regex("""\bhisCourses\s*\[\s*['"]c?(\d{1,20})['"]\s*\]\s*=\s*['"](true|false|TAKING)['"]""", RegexOption.IGNORE_CASE)
    private val roundFlagsRegex = Regex("""\}\s*,\s*(\{[^}]*conflictTimeCount[^}]*\}|true|false)\s*,\s*(true|false)\s*,\s*hisCourses\b""")
    private val csvSplitRegex = Regex("[,，、]")
    private val courseKeyIdRegex = Regex("""^c?(\d{1,20})$""", RegexOption.IGNORE_CASE)

    private fun normalizeCsvField(raw: String): String =
        raw.split(csvSplitRegex).map(String::trim).filter(String::isNotBlank).distinct().joinToString(",")

    internal fun parseLimitMaps(html: String): Triple<Map<String, String>, Map<String, String>, Map<String, String>> =
        parseLimitMapsClean(stripEamsJsComments(html))

    private fun parseLimitMapsClean(clean: String): Triple<Map<String, String>, Map<String, String>, Map<String, String>> {
        val grades = linkedMapOf<String, String>()
        val majors = linkedMapOf<String, String>()
        val adminclasses = linkedMapOf<String, String>()
        for (match in limitMapRegex.findAll(clean)) {
            val id = match.groupValues[2]
            val value = normalizeCsvField(decodeEamsHtml(match.groupValues[3]))
            if (value.isEmpty()) continue
            when (match.groupValues[1]) {
                "Grade" -> grades[id] = value
                "Majors" -> majors[id] = value
                "Adminclass" -> adminclasses[id] = value
            }
        }
        return Triple(grades, majors, adminclasses)
    }

    internal fun parseHisCourses(html: String): Map<String, String> =
        parseHisCoursesClean(stripEamsJsComments(html))

    private fun parseHisCoursesClean(clean: String): Map<String, String> {
        if ("hisCourses" !in clean) return emptyMap()
        val out = linkedMapOf<String, String>()
        for (match in hisCourseRegex.findAll(clean)) {
            val rawState = match.groupValues[2]
            val normalized = when {
                rawState.equals("true", ignoreCase = true) -> "true"
                rawState.equals("false", ignoreCase = true) -> "false"
                else -> "TAKING"
            }
            out[match.groupValues[1]] = normalized
        }
        return out
    }

    internal fun parseCourseSubstitutions(html: String): Map<String, Set<String>> =
        parseCourseSubstitutionsClean(stripEamsJsComments(html))

    private fun parseCourseSubstitutionsClean(clean: String): Map<String, Set<String>> {
        if ("courseSubstitutions" !in clean) return emptyMap()
        val arr = runCatching { assignedClean(clean, "courseSubstitutions") as? JsonArray }.getOrNull() ?: return emptyMap()
        val out = linkedMapOf<String, MutableSet<String>>()
        for (item in arr) {
            val obj = item as? JsonObject ?: continue
            val origins = (obj["origins"] as? JsonObject)?.keys.orEmpty()
                .mapNotNull { courseKeyIdRegex.find(it)?.groupValues?.get(1) }
            val substitutes = (obj["substitutes"] as? JsonObject)?.keys.orEmpty()
                .mapNotNull { courseKeyIdRegex.find(it)?.groupValues?.get(1) }
            if (origins.isEmpty() || substitutes.isEmpty()) continue
            for (origin in origins) {
                out.getOrPut(origin) { linkedSetOf() }.addAll(substitutes)
            }
        }
        return out
    }

    internal fun parseRoundFlags(html: String): Pair<Boolean?, Boolean> =
        parseRoundFlagsClean(stripEamsJsComments(html))

    private fun parseRoundFlagsClean(clean: String): Pair<Boolean?, Boolean> {
        if ("hisCourses" !in clean) return null to false
        val match = roundFlagsRegex.find(clean) ?: return null to false
        val conflictRaw = match.groupValues[1].trim()
        val checkTimeConflict = when {
            conflictRaw.equals("false", ignoreCase = true) -> false
            conflictRaw.equals("true", ignoreCase = true) || conflictRaw.startsWith("{") -> true
            else -> null
        }
        val noRetake = match.groupValues[2].equals("true", ignoreCase = true)
        return checkTimeConflict to noRetake
    }

    internal fun parseDefaultPage(html: String, profileId: String): ElectiveDataResponse {
        val cleanScript = stripEamsJsComments(html)
        val scripts = Regex("""<script\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(html)
            .map { eamsAttributes(it.value) }.filter { it["src"]?.contains("stdElectCourse!queryStdCount.action") == true }
            .sortedBy { if (it["id"] == "qr_script") 0 else 1 }
        val inlineUrl = (runCatching { assignedClean(cleanScript, "qrScriptSrc") }.getOrNull() as? JsonPrimitive)?.contentOrNull
        val query = (scripts.mapNotNull { it["src"] } + listOfNotNull(inlineUrl)).firstNotNullOfOrNull { source ->
            runCatching {
                val resolved = urlFor("defaultPage", "electionProfile.id", profileId).toHttpUrl().resolve(source)
                    ?: return@runCatching null
                checkedEamsUrl(resolved.toString()).takeIf { url ->
                    url.encodedPath == "/eams/stdElectCourse!queryStdCount.action" &&
                        url.queryParameter("profileId").let { it == null || it == profileId }
                }
            }.getOrNull()
        }
        val inputs = Regex("""<input\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(html).map { eamsAttributes(it.value) }.toList()
        fun param(name: String, alias: String): String? = query?.queryParameter(name)
            ?: inputs.firstOrNull { it["name"] in setOf(name, alias) }?.get("value")
            ?: Regex("""(?:\b$name|\b${Regex.escape(alias)})['"]?\s*[:=]\s*['"]?(\d{1,20})(?!\d)""").find(html)?.groupValues?.get(1)
        val (limitGrades, limitMajors, limitAdminclasses) = parseLimitMapsClean(cleanScript)
        val hisCourseStates = parseHisCoursesClean(cleanScript)
        val courseSubstitutions = parseCourseSubstitutionsClean(cleanScript)
        val (checkTimeConflict, noRetake) = parseRoundFlagsClean(cleanScript)
        val pre = indexedIdsClean(cleanScript, "preElectIds", true)
        val elected = (assignedIdsClean(cleanScript) + pre).distinct()
        val own = parseRows(embeddedRowsClean(cleanScript, "takedLessonsStr"), elected.toMutableSet()).map {
            it.copy(
                elected = true,
                preElected = it.lessonId in pre,
                limitGrade = limitGrades[it.lessonId].orEmpty().ifBlank { it.limitGrade },
                limitMajors = limitMajors[it.lessonId].orEmpty().ifBlank { it.limitMajors },
                limitAdminclasses = limitAdminclasses[it.lessonId].orEmpty().ifBlank { it.limitAdminclasses },
            )
        }
        val other = parseRows(embeddedRowsClean(cleanScript, "otherTakedLessonsStr"), mutableSetOf()).map {
            it.copy(
                elected = true,
                fromOtherRound = true,
                preElected = it.lessonId in pre,
                limitGrade = limitGrades[it.lessonId].orEmpty().ifBlank { it.limitGrade },
                limitMajors = limitMajors[it.lessonId].orEmpty().ifBlank { it.limitMajors },
                limitAdminclasses = limitAdminclasses[it.lessonId].orEmpty().ifBlank { it.limitAdminclasses },
            )
        }
        val title = Regex("""<h[1-3]\b[^>]*>([\s\S]*?)</h[1-3]>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)?.let(::visibleText).orEmpty()
        val limitIdx = html.indexOf("本学期学分上限")
        val limitWindow = if (limitIdx >= 0) {
            visibleText(html.substring(limitIdx, (limitIdx + 240).coerceAtMost(html.length)))
        } else ""
        val limit = termCreditsLimitRegex.find(limitWindow)?.groupValues?.get(1)?.toDoubleOrNull()
            ?: termCreditsLimitRegex.find(html)?.groupValues?.get(1)?.toDoubleOrNull()
        val used = termCreditsElectedIdRegex.find(html)?.groupValues?.get(1)?.toDoubleOrNull()
            ?: termCreditsElectedFallbackRegex.find(limitWindow)?.groupValues?.get(1)?.toDoubleOrNull()
        return ElectiveDataResponse(
            ok = true,
            profileId = profileId,
            profileName = title,
            courses = own,
            electedIds = (elected + own.map { it.lessonId }).distinct(),
            preElectedIds = pre,
            otherElectedCourses = other,
            termCreditLimit = limit,
            termCreditsElected = used,
            queryStdCountUrl = query?.toString(),
            projectId = param("projectId", "project.id"),
            semesterId = param("semesterId", "semester.id"),
            hisCourseStates = hisCourseStates,
            courseSubstitutions = courseSubstitutions,
            checkTimeConflict = checkTimeConflict,
            noRetake = noRetake,
            limitGradeByLesson = limitGrades,
            limitMajorsByLesson = limitMajors,
            limitAdminclassesByLesson = limitAdminclasses,
        )
    }

    private fun decodeWeekState(state: String): Set<Int> {
        if (state.length != 53 || state.any { it != '0' && it != '1' }) return emptySet()
        return buildSet {
            for (w in 1..52) if (state[w] == '1') add(w)
        }
    }

    private fun fastVisibleText(raw: String): String =
        if ('<' !in raw && '&' !in raw) raw.trim() else visibleText(raw)

    internal fun parseElectiveDataScript(source: String): Pair<List<ElectiveCourse>, List<String>> {
        val clean = stripEamsJsComments(source)
        val rows = assignedClean(clean, "lessonJSONs") as? JsonArray ?: throw IOException("无法识别教务课程列表")
        val elected = assignedIdsClean(clean).toMutableSet()
        val courses = parseRows(rows, elected)
        require(rows.isEmpty() || courses.isNotEmpty()) { "无法识别教务课程字段" }
        return courses to elected.toList()
    }

    private fun parseRows(arr: JsonArray, elected: MutableSet<String>): List<ElectiveCourse> {
        val list = mutableListOf<ElectiveCourse>()
        for (value in arr) {
            val row = value as? JsonObject ?: continue
            val id = row.optString("id").ifBlank { row.optString("lessonId") }
            val courseObj = (row["course"] as? JsonObject)
            val baseName = fastVisibleText(row.optString("courseName").ifBlank { courseObj?.optString("name").orEmpty() }.ifBlank { row.optString("name") })
            if (!validIdRegex.matches(id) || baseName.isBlank()) continue
            val subName = fastVisibleText(row.optString("subCourseName"))
            val name = if (subName.isNotEmpty() && !baseName.contains(subName)) "$baseName · $subName" else baseName
            val code = row.optString("courseCode").ifBlank { courseObj?.optString("code").orEmpty() }.ifBlank { row.optString("code") }.trim()
            val category = readLabel(row, "courseTypeName", "courseType", "courseCategory", "category")
                .ifBlank { courseObj?.optString("category").orEmpty() }
            val bucket = PublicElectiveCalculator.normalizeBucket(category)
            val isPublic = bucket != null || category.contains("公选") || category.contains("公共选修")
            val credits = row.optDouble("credits", Double.NaN).takeIf { it.isFinite() && it >= 0 }
                ?: courseObj?.optDouble("credits", Double.NaN)?.takeIf { it.isFinite() && it >= 0 } ?: row.optDouble("credit", 0.0).coerceAtLeast(0.0)
            val teachers = readPeople(row["teachers"] ?: row["teacherName"] ?: row["teacher"])
            val campus = readLabel(row, "campus", "campusName", "schoolDistrict")
            val remark = row.optString("remark").ifBlank { row.optString("lessonRemark") }.ifBlank { row.optString("notes") }.trim()
            val weeks = row.optString("weeks").ifBlank { row.optString("weekText") }
            val teachClass = readLabel(row, "teachClass", "teachClassName")
            val slots = parseSlots((row["arrangeInfo"] ?: row["activities"] ?: row["slots"]) as? JsonArray, weeks)
            val scheduleText = row.optString("scheduleText").ifBlank { row.optString("arrangeText") }.ifBlank {
                slots.joinToString("；") { s ->
                    val wd = "周" + "一二三四五六日".getOrElse(s.weekday - 1) { '?' }
                    val ps = if (s.periods.isNotEmpty()) "${s.periods.first()}-${s.periods.last()}节" else ""
                    listOf(wd, ps, s.room).filter(String::isNotBlank).joinToString(" ")
                }
            }
            val rooms = slots.map { it.room } + listOf(readLabel(row, "room", "roomName"))
            val (isOnline, onlineLabel) = HaustOnlineElectives.detectOnline(
                code = code,
                name = name,
                category = category,
                remark = remark,
                scheduleText = scheduleText,
                rooms = rooms,
                hasSlots = slots.isNotEmpty(),
                teachers = teachers,
                teachClass = teachClass,
                isPublicElective = isPublic,
                scheduled = (row["scheduled"] as? JsonPrimitive)?.booleanOrNull,
            )
            val isElected = id in elected || row.optBoolean("elected", false)
            if (isElected) elected.add(id)
            val limit = row.optInt("limitCount", -1).takeIf { it >= 0 }
                ?: row.optInt("maxStdCount", -1).takeIf { it >= 0 }
                ?: row.optInt("capacity", -1).takeIf { it >= 0 }
                ?: row.optInt("lc", -1).takeIf { it >= 0 }
            val std = row.optInt("stdCount", -1).takeIf { it >= 0 }
                ?: row.optInt("studentCount", -1).takeIf { it >= 0 }
                ?: row.optInt("sc", -1).takeIf { it >= 0 }
            val courseId = row.optString("courseId").ifBlank { courseObj?.optString("id").orEmpty() }.trim()
            val limitGrade = normalizeCsvField(row.optString("limitGrade"))
            val limitMajors = normalizeCsvField(row.optString("limitMajors"))
            val limitAdminclasses = normalizeCsvField(row.optString("limitAdminclasses"))
            list += ElectiveCourse(
                lessonId = id,
                no = row.optString("no").ifBlank { row.optString("lessonNo") }.ifBlank { row.optString("lessonCode") },
                code = code,
                name = name,
                credits = credits,
                teachers = teachers,
                category = category,
                publicBucket = bucket,
                isPublicElective = isPublic,
                campus = campus,
                remark = remark,
                scheduleText = scheduleText,
                slots = slots,
                isOnline = isOnline,
                onlineLabel = onlineLabel,
                limitCount = limit,
                stdCount = std,
                elected = isElected,
                scheduled = (row["scheduled"] as? JsonPrimitive)?.booleanOrNull,
                teachClass = teachClass,
                weeks = weeks,
                courseId = courseId,
                limitGrade = limitGrade,
                limitMajors = limitMajors,
                limitAdminclasses = limitAdminclasses,
            )
        }
        return list.distinctBy { it.lessonId }
    }


    internal fun parseCountsScript(source: String): Map<String, Pair<Int, Int?>> {
        val clean = stripEamsJsComments(source)
        val out = linkedMapOf<String, Pair<Int, Int?>>()
        fun record(id: String, value: JsonElement) {
            if (!validIdRegex.matches(id)) return
            val selected = when (value) {
                is JsonObject -> value.optInt("sc", value.optInt("stdCount", value.optInt("studentCount", -1)))
                is JsonPrimitive -> value.contentOrNull?.toIntOrNull() ?: -1
                else -> -1
            }
            if (selected < 0) return
            val capacity = (value as? JsonObject)?.let { it.optInt("lc", it.optInt("limitCount", it.optInt("maxStdCount", it.optInt("capacity", -1)))).takeIf { n -> n >= 0 } }
            out[id] = selected to capacity
        }
        (runCatching { assignedClean(clean, "lessonId2Counts") }.getOrNull() as? JsonObject)?.forEach(::record)
        val indexed = Regex("""\blessonId2Counts\s*\[\s*['"]?l?(\d{1,20})['"]?\s*\]\s*=\s*(?!=)""")
        if ('[' in clean && "lessonId2Counts[" in clean || "lessonId2Counts [" in clean) {
            for (match in indexed.findAll(clean)) {
                val tail = clean.drop(match.range.last + 1)
                val reader = EamsLiteral(tail)
                val value = runCatching { reader.value() }.getOrNull() ?: continue
                val remaining = tail.drop(reader.offset).trimStart()
                if (remaining.isEmpty() || remaining.startsWith(';') || remaining.startsWith("</script"))
                    record(match.groupValues[1], value)
            }
        }
        return out
    }

    private fun parseSlots(arr: JsonArray?, fallbackWeeks: String): List<ElectiveSlot> {
        if (arr == null) return emptyList()
        return buildList {
            for (item in arr) {
                val obj = item as? JsonObject ?: continue
                val wd = obj.optInt("weekDay", obj.optInt("weekday", obj.optInt("day", 0)))
                val start = obj.optInt("startUnit", obj.optInt("startPeriod", 0))
                val end = obj.optInt("endUnit", obj.optInt("endPeriod", start))
                val periods = (obj["periods"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.toIntOrNull() }
                    ?.filter { it in 1..24 }?.distinct()?.sorted().orEmpty()
                    .ifEmpty { if (start in 1..24 && end in start..24) (start..end).toList() else emptyList() }
                if (wd !in 1..7 || periods.isEmpty()) continue
                val weeks = decodeWeekState(obj.optString("weekState")).ifEmpty {
                    ElectivesEngine.parseWeeksSet(obj.optString("weeks").ifBlank { obj.optString("weekText") }.ifBlank { obj.optString("weekStateDigest") }.ifBlank { fallbackWeeks })
                }
                val room = readLabel(obj, "room", "roomName", "classroom").ifBlank { readPeople(obj["rooms"]) }
                add(ElectiveSlot(wd, periods, weeks, room))
            }
        }
    }

    private fun readLabel(obj: JsonObject, vararg keys: String): String {
        for (k in keys) {
            val v = obj[k] ?: continue
            val s = when (v) {
                is JsonObject -> v.optString("name")
                is JsonPrimitive -> v.contentOrNull.orEmpty()
                else -> v.toString()
            }.trim()
            if (s.isNotEmpty() && s != "null") return s
        }
        return ""
    }

    private fun readPeople(raw: JsonElement?): String = when (raw) {
        is JsonArray -> raw.map(::readPeople).filter(String::isNotBlank).joinToString("、")
        is JsonObject -> raw.optString("name").trim()
        is JsonPrimitive -> raw.contentOrNull.orEmpty().trim()
        else -> ""
    }
}


internal data class EamsHttpResponse(
    val code: Int,
    val body: String,
    val location: String? = null,
    val finalUrl: String? = null,
)
internal fun interface EamsTransport {
    suspend fun request(url: String, form: Map<String, String>?, referer: String?, xhr: Boolean): EamsHttpResponse
}

internal fun checkedEamsUrl(url: String): HttpUrl {
    val parsed = url.toHttpUrl()
    val parsedStr = parsed.toString()
    val inAllowedBase = EamsElectivesClient.ALLOWED_BASES.any { base ->
        url.startsWith(base) && parsedStr.startsWith(base)
    }
    require(
        inAllowedBase &&
            parsed.isHttps &&
            parsed.port == 443 &&
            parsed.username.isEmpty() &&
            parsed.password.isEmpty() &&
            !Regex("%2f|%5c", RegexOption.IGNORE_CASE).containsMatchIn(parsed.encodedPath),
    ) { "地址不在学校教务系统内" }
    return parsed
}

internal fun mergeEamsCookieHeader(browserHeader: String, moduleCookies: List<Cookie>): String {
    val browserPairs = browserHeader.split(';').mapNotNull { part ->
        val index = part.indexOf('=')
        if (index < 1) null else part.take(index).trim() to part.drop(index + 1).trim()
    }.toMutableList()
    val gsessionValue = browserPairs.firstOrNull { it.first.equals("GSESSIONID", ignoreCase = true) }?.second
    if (!gsessionValue.isNullOrEmpty()) {
        val firstJsidIdx = browserPairs.indexOfFirst { it.first.equals("JSESSIONID", ignoreCase = true) }
        if (firstJsidIdx >= 0 && browserPairs[firstJsidIdx].second != gsessionValue) {
            val matchingIdx = browserPairs.indexOfFirst {
                it.first.equals("JSESSIONID", ignoreCase = true) && it.second == gsessionValue
            }
            if (matchingIdx > firstJsidIdx) {
                val tmp = browserPairs[firstJsidIdx]
                browserPairs[firstJsidIdx] = browserPairs[matchingIdx]
                browserPairs[matchingIdx] = tmp
            }
        }
    }
    val moduleOverrides = linkedMapOf<String, String>()
    for (cookie in moduleCookies.sortedByDescending { it.path.length }) {
        moduleOverrides.putIfAbsent(cookie.name, cookie.value)
    }
    val overriddenOnce = mutableSetOf<String>()
    val finalPairs = mutableListOf<Pair<String, String>>()
    for ((name, value) in browserPairs) {
        val override = moduleOverrides[name]
        if (override != null && overriddenOnce.add(name)) {
            finalPairs += name to override
        } else {
            finalPairs += name to value
        }
    }
    for ((name, value) in moduleOverrides) {
        if (name !in overriddenOnce) finalPairs += name to value
    }
    return finalPairs.joinToString("; ") { "${it.first}=${it.second}" }
}

internal fun remapEamsBase(url: String, targetBase: String): String {
    val parsed = checkedEamsUrl(url)
    val targetRoot = checkedEamsUrl(targetBase)
    if (parsed.host.equals(targetRoot.host, ignoreCase = true)) return parsed.toString()
    return parsed.newBuilder()
        .scheme("https")
        .host(targetRoot.host)
        .port(443)
        .build()
        .toString()
}

internal fun resolveSafeSameOriginRedirect(current: HttpUrl, location: String?): HttpUrl? {
    val raw = location?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val resolved = current.resolve(raw) ?: return null
    val upgraded = if (
        !resolved.isHttps &&
        resolved.scheme.equals("http", ignoreCase = true) &&
        resolved.port == 80 &&
        resolved.host.equals(current.host, ignoreCase = true) &&
        resolved.encodedPath.startsWith("/eams/")
    ) {
        resolved.newBuilder().scheme("https").port(443).build()
    } else {
        resolved
    }
    val verified = runCatching { checkedEamsUrl(upgraded.toString()) }.getOrNull() ?: return null
    return verified.takeIf { it.host.equals(current.host, ignoreCase = true) }
}

private fun describeEamsIoFailure(e: IOException): String = when (e) {
    is UnknownHostException -> "无法解析教务域名，请检查网络连接"
    is SocketTimeoutException -> "连接教务系统超时，请稍后重试或切换线路"
    is SSLException -> "教务安全连接异常，请检查校园网或网络代理"
    is ConnectException, is NoRouteToHostException -> "无法连接教务系统，请检查校园网或 WebVPN 线路"
    else -> "教务连接失败，请稍后重试"
}

private fun isRouteFailoverCandidate(e: IOException): Boolean =
    e is UnknownHostException ||
        e is ConnectException ||
        e is NoRouteToHostException ||
        e is SocketTimeoutException ||
        e is SSLException

internal class EamsSchoolHttp(
    private val routeModeProvider: () -> RouteMode = { RouteMode.AUTO },
    private val activeRouteHint: () -> RouteMode? = { null },
    private val browserCookies: (String) -> String = { CookieManager.getInstance().getCookie(it).orEmpty() },
) : EamsTransport {
    private val cookies = linkedMapOf<String, Cookie>()
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).connectTimeout(12, TimeUnit.SECONDS).readTimeout(35, TimeUnit.SECONDS).build()

    private var activeBrowserIdentity: String? = null
    private var generation = 0L

    @Volatile
    private var lastWorkingBase: String? = null

    private fun extractSessionCookie(base: String): String = browserCookies(base)
        .split(';').map(String::trim).filter { pair ->
            val name = pair.substringBefore('=')
            name.equals("JSESSIONID", ignoreCase = true) ||
                name.equals("GSESSIONID", ignoreCase = true) ||
                name.equals("sdp_user_token", ignoreCase = true)
        }.joinToString(";")

    private fun readBrowserIdentity(): String = EamsElectivesClient.ALLOWED_BASES.joinToString("|") { base ->
        val session = extractSessionCookie(base)
        if (session.isEmpty()) "" else "$base=$session"
    }.trim('|')

    fun currentActiveBase(): String {
        val mode = routeModeProvider()
        if (mode == RouteMode.DIRECT) return EamsElectivesClient.DIRECT_BASE
        if (mode == RouteMode.WEBVPN) return EamsElectivesClient.BASE
        lastWorkingBase?.let { return it }
        return when (activeRouteHint()) {
            RouteMode.DIRECT -> EamsElectivesClient.DIRECT_BASE
            RouteMode.WEBVPN -> EamsElectivesClient.BASE
            else -> {
                val hasDirect = extractSessionCookie(EamsElectivesClient.DIRECT_BASE).isNotEmpty()
                val hasWebVpn = extractSessionCookie(EamsElectivesClient.BASE).isNotEmpty()
                if (hasDirect && !hasWebVpn) EamsElectivesClient.DIRECT_BASE else EamsElectivesClient.BASE
            }
        }
    }

    private fun candidateBases(allowFailover: Boolean): List<String> {
        val mode = routeModeProvider()
        if (mode == RouteMode.DIRECT) return listOf(EamsElectivesClient.DIRECT_BASE)
        if (mode == RouteMode.WEBVPN) return listOf(EamsElectivesClient.BASE)
        val primary = currentActiveBase()
        if (!allowFailover) return listOf(primary)
        val secondary = if (primary == EamsElectivesClient.BASE) EamsElectivesClient.DIRECT_BASE else EamsElectivesClient.BASE
        return listOf(primary, secondary)
    }

    /** The browser login belongs to the app account. Module response cookies live only in this client. */
    fun adoptBrowserIdentity(): Boolean = synchronized(cookies) {
        val identity = readBrowserIdentity()
        val changed = activeBrowserIdentity?.let { it != identity } ?: false
        activeBrowserIdentity = identity
        if (changed) reset()
        changed
    }

    override suspend fun request(url: String, form: Map<String, String>?, referer: String?, xhr: Boolean): EamsHttpResponse {
        checkedEamsUrl(url)
        if (referer != null) checkedEamsUrl(referer)
        val bases = candidateBases(allowFailover = form == null)
        var lastError: IOException? = null
        var firstAuthResponse: EamsHttpResponse? = null

        for ((index, base) in bases.withIndex()) {
            val mappedUrl = remapEamsBase(url, base)
            val mappedReferer = referer?.let { remapEamsBase(it, base) }
            val fastConnect = index == 0 && bases.size > 1 && base == EamsElectivesClient.DIRECT_BASE
            try {
                val response = executeWithSameOriginRedirects(mappedUrl, form, mappedReferer, xhr, fastConnect)
                if (eamsAuthRequired(response)) {
                    if (firstAuthResponse == null) firstAuthResponse = response
                    val nextBase = bases.getOrNull(index + 1)
                    if (form == null && nextBase != null && extractSessionCookie(nextBase).isNotEmpty()) {
                        continue
                    }
                    return response
                }
                if (response.code in 200..299) {
                    lastWorkingBase = base
                }
                return response
            } catch (e: IOException) {
                lastError = e
                if (index + 1 < bases.size && isRouteFailoverCandidate(e)) {
                    continue
                }
                if (firstAuthResponse != null) return firstAuthResponse
                throw IOException(describeEamsIoFailure(e), e)
            }
        }
        return firstAuthResponse ?: throw IOException(lastError?.let(::describeEamsIoFailure) ?: "教务连接失败", lastError)
    }

    private suspend fun executeWithSameOriginRedirects(
        url: String,
        form: Map<String, String>?,
        referer: String?,
        xhr: Boolean,
        fastConnect: Boolean,
    ): EamsHttpResponse {
        var currentUrl = url
        var currentReferer = referer
        repeat(4) { hop ->
            val response = executeSingleHop(
                url = currentUrl,
                form = if (hop == 0) form else null,
                referer = currentReferer,
                xhr = xhr,
                fastConnect = fastConnect && hop == 0,
            )
            val isRedirect = response.code in setOf(301, 302, 303, 307, 308)
            if (form != null || !isRedirect || eamsAuthRequired(response)) {
                return response
            }
            val next = resolveSafeSameOriginRedirect(checkedEamsUrl(currentUrl), response.location)
                ?: return response
            if (next.toString() == currentUrl) return response
            currentReferer = currentUrl
            currentUrl = next.toString()
        }
        return executeSingleHop(currentUrl, null, currentReferer, xhr, fastConnect = false)
    }

    private suspend fun executeSingleHop(
        url: String,
        form: Map<String, String>?,
        referer: String?,
        xhr: Boolean,
        fastConnect: Boolean,
    ): EamsHttpResponse {
        val target = checkedEamsUrl(url)
        val browserIdentity = synchronized(cookies) {
            activeBrowserIdentity ?: readBrowserIdentity().also { activeBrowserIdentity = it }
        }
        if (readBrowserIdentity() != browserIdentity) throw CancellationException("教务会话已变化")
        val request = Request.Builder().url(target)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Cache-Control", "no-store")
            .header("User-Agent", SchoolHttpClient.USER_AGENT)
        val current = browserCookies(target.toString())
        val (matchingModuleCookies, epoch) = synchronized(cookies) {
            if (activeBrowserIdentity != browserIdentity || readBrowserIdentity() != browserIdentity)
                throw CancellationException("教务会话已变化")
            val now = System.currentTimeMillis()
            cookies.values.filter { it.expiresAt > now && it.matches(target) } to generation
        }
        val cookieHeader = mergeEamsCookieHeader(current, matchingModuleCookies)
        if (cookieHeader.isNotEmpty()) request.header("Cookie", cookieHeader)
        request.header("Referer", checkedEamsUrl(referer ?: EamsElectivesClient.PORTAL_URL).toString())
        if (xhr) request.header("X-Requested-With", "XMLHttpRequest")
        if (form != null) request.post(FormBody.Builder(Charsets.UTF_8).apply { form.forEach { (k, v) -> add(k, v) } }.build())
        val hopClient = if (fastConnect) {
            client.newBuilder().connectTimeout(3, TimeUnit.SECONDS).build()
        } else {
            client
        }
        return suspendCancellableCoroutine { continuation ->
            val call = hopClient.newCall(request.build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
                override fun onResponse(call: Call, response: Response) {
                    response.use { result ->
                        if (!continuation.isActive) return
                        try {
                            val body = result.body?.string().orEmpty()
                            if (readBrowserIdentity() != browserIdentity) {
                                continuation.cancel(CancellationException("教务会话已变化"))
                                return
                            }
                            val eamsResp = EamsHttpResponse(result.code, body, result.header("Location"), finalUrl = target.toString())
                            if (result.code in 200..299 && !eamsAuthRequired(eamsResp)) {
                                synchronized(cookies) {
                                    if (generation == epoch && activeBrowserIdentity == browserIdentity && continuation.isActive) {
                                        Cookie.parseAll(target, result.headers).forEach { cookie ->
                                            val key = cookie.name + "|" + cookie.path + "|" + cookie.domain
                                            if (cookie.expiresAt <= System.currentTimeMillis()) cookies.remove(key) else cookies[key] = cookie
                                        }
                                    }
                                }
                            }
                            continuation.resume(eamsResp)
                        } catch (_: IOException) {
                            if (continuation.isActive) continuation.resumeWithException(IOException("读取教务响应失败"))
                        }
                    }
                }
            })
        }
    }

    fun reset() = synchronized(cookies) {
        generation++
        cookies.clear()
        lastWorkingBase = null
    }
}

internal fun decodeEamsHtml(text: String): String =
    Regex("""&(#x[\da-fA-F]+|#\d+|amp|lt|gt|quot|apos|nbsp);""").replace(text) {
        when (val name = it.groupValues[1]) {
            "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "
            else -> (if (name.startsWith("#x")) name.drop(2).toIntOrNull(16) else name.drop(1).toIntOrNull())
                ?.takeIf(Character::isValidCodePoint)?.let { cp -> String(Character.toChars(cp)) } ?: it.value
        }
    }

internal fun eamsVisibleText(html: String) = decodeEamsHtml(html
    .replace(Regex("""<(script|style)\b[^>]*>[\s\S]*?</\1>""", RegexOption.IGNORE_CASE), " ")
    .replace(Regex("<[^>]*>"), " ")).replace(Regex("\\s+"), " ").trim()

internal fun eamsAttributes(tag: String): Map<String, String> = Regex("""([\w.:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
    .findAll(tag).associate { m -> m.groupValues[1].lowercase() to decodeEamsHtml((m.groups[2] ?: m.groups[3] ?: m.groups[4])!!.value) }

internal fun eamsAuthRequired(response: EamsHttpResponse) = response.code == 401 || response.code == 403 ||
    (response.code in 300..399 && Regex("cas|login|sso|authserver|webvpn|vpn\\.haust\\.edu\\.cn|wengine|auth\\.htm", RegexOption.IGNORE_CASE).containsMatchIn(response.location.orEmpty())) ||
    Regex("""<input\b[^>]*type=["']?password\b|<form\b[^>]*action=["'][^"']*auth\.htm|统一身份认证|请(?:先|重新)登录|(?:会话|登录)已(?:过期|失效)|已在其他(?:地方|设备|处)登录|异地登录|被迫下线|强制下线|loginForm""", RegexOption.IGNORE_CASE).containsMatchIn(response.body)

internal fun eamsAlerts(html: String): List<String> =
    Regex("""\balert\(\s*(['"])([^'"\\]*)\1\s*\)""").findAll(html)
        .map { decodeEamsHtml(it.groupValues[2]) }.toList()

private val eamsRateLimitRegex = Regex("请不要过快点击|操作(?:过于)?频繁|请求过于频繁")

internal fun eamsRateLimited(response: EamsHttpResponse): Boolean {
    if (response.code == 429) return true
    if (!eamsRateLimitRegex.containsMatchIn(response.body)) return false
    return eamsRateLimitRegex.containsMatchIn((listOf(eamsVisibleText(response.body)) + eamsAlerts(response.body)).joinToString(" "))
}

private fun JsonObject.optString(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun JsonObject.optInt(key: String, default: Int) = (get(key) as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: default
private fun JsonObject.optDouble(key: String, default: Double) = (get(key) as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() ?: default
private fun JsonObject.optBoolean(key: String, default: Boolean) = when (optString(key)) {
    "true", "1" -> true
    "false", "0" -> false
    else -> default
}

/** Recursively reads literals only. Object maps have no executable prototype and reserved keys are discarded. */
private class EamsLiteral(private val input: String) {
    var offset = 0
        private set

    private fun whitespace() {
        while (offset < input.length) {
            when {
                input[offset].isWhitespace() -> offset++
                input.startsWith("//", offset) -> offset = input.indexOf('\n', offset + 2).let { if (it < 0) input.length else it + 1 }
                input.startsWith("/*", offset) -> offset = input.indexOf("*/", offset + 2).let { require(it >= 0); it + 2 }
                else -> return
            }
        }
    }
    private fun take(c: Char): Boolean {
        whitespace()
        if (input.getOrNull(offset) != c) return false
        offset++
        return true
    }
    private fun quoted(): String {
        val quote = input[offset++]
        val start = offset
        var scan = start
        while (scan < input.length) {
            val c = input[scan]
            if (c == quote) {
                offset = scan + 1
                return input.substring(start, scan)
            }
            if (c == '\\' || c == '\r' || c == '\n') break
            scan++
        }
        val result = StringBuilder(scan - start + 8)
        result.append(input, start, scan)
        offset = scan
        while (offset < input.length) {
            val c = input[offset++]
            if (c == quote) return result.toString()
            require(c != '\r' && c != '\n')
            if (c != '\\') { result.append(c); continue }
            require(offset < input.length)
            when (val escaped = input[offset++]) {
                'u', 'x' -> {
                    val length = if (escaped == 'u') 4 else 2
                    require(offset + length <= input.length)
                    result.append(input.substring(offset, offset + length).toInt(16).toChar())
                    offset += length
                }
                'n' -> result.append('\n')
                'r' -> result.append('\r')
                't' -> result.append('\t')
                'b' -> result.append('\b')
                'f' -> result.append('\u000c')
                'v' -> result.append('\u000b')
                '0' -> { require(input.getOrNull(offset)?.isDigit() != true); result.append('\u0000') }
                '\n' -> Unit
                '\r' -> if (input.getOrNull(offset) == '\n') offset++ else Unit
                else -> { require(!escaped.isDigit()); result.append(escaped) }
            }
        }
        throw IllegalArgumentException("教务字面量缺少结束引号")
    }

    private fun bare(): String {
        val start = offset
        val first = input.getOrNull(offset) ?: throw IllegalArgumentException("教务数据包含非字面量表达式")
        if (first in 'A'..'Z' || first in 'a'..'z' || first == '_' || first == '$') {
            offset++
            while (offset < input.length) {
                val c = input[offset]
                if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '_' || c == '$') offset++ else break
            }
            return input.substring(start, offset)
        }
        if (first == '-' || first in '0'..'9') {
            if (first == '-') offset++
            val d0 = input.getOrNull(offset) ?: throw IllegalArgumentException("教务数据包含非字面量表达式")
            require(d0 in '0'..'9') { "教务数据包含非字面量表达式" }
            if (d0 == '0') {
                offset++
            } else {
                while (offset < input.length && input[offset] in '0'..'9') offset++
            }
            if (input.getOrNull(offset) == '.') {
                offset++
                val fd = input.getOrNull(offset) ?: throw IllegalArgumentException("教务数据包含非字面量表达式")
                require(fd in '0'..'9') { "教务数据包含非字面量表达式" }
                while (offset < input.length && input[offset] in '0'..'9') offset++
            }
            val exp = input.getOrNull(offset)
            if (exp == 'e' || exp == 'E') {
                offset++
                val sign = input.getOrNull(offset)
                if (sign == '+' || sign == '-') offset++
                val ed = input.getOrNull(offset) ?: throw IllegalArgumentException("教务数据包含非字面量表达式")
                require(ed in '0'..'9') { "教务数据包含非字面量表达式" }
                while (offset < input.length && input[offset] in '0'..'9') offset++
            }
            return input.substring(start, offset)
        }
        throw IllegalArgumentException("教务数据包含非字面量表达式")
    }

    fun value(depth: Int = 0): JsonElement {
        require(depth < 64) { "教务字面量嵌套过深" }
        whitespace()
        return when (input.getOrNull(offset)) {
            '\'', '"' -> JsonPrimitive(quoted())
            '[' -> {
                offset++
                val items = mutableListOf<JsonElement>()
                while (!take(']')) {
                    items += value(depth + 1)
                    if (take(']')) break
                    require(take(','))
                }
                JsonArray(items)
            }
            '{' -> {
                offset++
                val fields = linkedMapOf<String, JsonElement>()
                while (!take('}')) {
                    val key = if (input.getOrNull(offset) in listOf('\'', '"')) quoted() else bare()
                    require(take(':'))
                    val field = value(depth + 1)
                    if (key !in reserved) fields[key] = field
                    if (take('}')) break
                    require(take(','))
                }
                JsonObject(fields)
            }
            else -> when (val token = bare()) {
                "null" -> JsonNull
                "true" -> JsonPrimitive(true)
                "false" -> JsonPrimitive(false)
                else -> {
                    val n = token.toLongOrNull() ?: token.toDoubleOrNull()?.takeIf(Double::isFinite)
                    require(n != null) { "教务数据包含非字面量表达式" }
                    JsonPrimitive(n)
                }
            }
        }
    }

    fun atEnd(): Boolean { whitespace(); return offset == input.length }

    companion object {
        private val tokenRegex = Regex("""-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?|[A-Za-z_$][\w$]*""")
        private val reserved = setOf("__proto__", "constructor", "prototype")
    }
}

// Remove line comments while preserving strings (including URLs with //).
private fun stripEamsJsComments(source: String): String {
    val result = StringBuilder(source.length)
    var offset = 0
    var quote: Char? = null
    while (offset < source.length) {
        val c = source[offset++]
        when {
            quote != null -> {
                result.append(c)
                if (c == '\\' && offset < source.length) result.append(source[offset++])
                else if (c == quote) quote = null
            }
            c in "'\"" -> { quote = c; result.append(c) }
            c == '/' && source.getOrNull(offset) == '/' -> {
                offset = source.indexOf('\n', offset).let { if (it < 0) source.length else it }
                result.append(' ')
            }
            c == '/' && source.getOrNull(offset) == '*' -> {
                offset = source.indexOf("*/", offset + 1).let { if (it < 0) source.length else it + 2 }
                result.append(' ')
            }
            else -> result.append(c)
        }
    }
    return result.toString()
}



private data class Catalog(val courses: List<ElectiveCourse>, val electedIds: List<String>, val inlineCounts: Map<String, Pair<Int, Int?>>)
private data class Cached<T>(val value: T, val at: Long) {
    fun fresh(now: Long, ttl: Long): Boolean = now - at in 0 until ttl
}

internal class ElectiveService(
    private val transport: EamsTransport,
    private val recover: suspend () -> Boolean = { false },
    private val clearTransport: () -> Unit = {},
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val wait: suspend (Long) -> Unit = { delay(it) },
) {
    private val gate = Any()
    private val writeLock = Mutex()
    private var session = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastPostAt: Long? = null
    private var profilesCache: Cached<ElectiveProfilesResponse>? = null
    private var profilesCall: Deferred<ElectiveProfilesResponse>? = null
    private val dataCache = mutableMapOf<String, Cached<ElectiveDataResponse>>()
    private val dataCalls = mutableMapOf<String, Deferred<ElectiveDataResponse>>()
    private val catalogCache = mutableMapOf<String, Cached<Catalog>>()
    private val profileTerms = mutableMapOf<String, String>()

    fun reset(clearSessionStore: Boolean = true) {
        synchronized(gate) {
            session.cancel()
            clearTransport()
            profilesCache = null
            profilesCall = null
            dataCalls.clear()
            dataCache.clear()
            catalogCache.clear()
            profileTerms.clear()
            if (clearSessionStore) ElectiveSessionStore.clear()
            session = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        }
    }

    private suspend fun read(url: String, referer: String? = null, xhr: Boolean = false): EamsHttpResponse {
        val target = checkedEamsUrl(url).toString()
        var response = transport.request(target, null, referer, xhr)
        repeat(2) {
            if (!eamsRateLimited(response)) return response
            wait(2200)
            response = transport.request(target, null, referer, xhr)
        }
        return response
    }

    private suspend fun recoverIfNeeded(read: suspend () -> EamsHttpResponse): EamsHttpResponse {
        val initial = read()
        if (!eamsAuthRequired(initial)) return initial
        clearTransport()
        return if (recover()) read() else initial
    }

    suspend fun fetchProfiles(force: Boolean): ElectiveProfilesResponse {
        val pending = synchronized(gate) {
            if (!force) profilesCache?.takeIf { it.fresh(clock(), 120_000) }?.let { return it.value }
            profilesCall?.takeUnless { it.isCompleted } ?: run {
                val owner = session
                owner.async {
                    val result = try {
                        val response = recoverIfNeeded { read(EamsElectivesClient.PORTAL_URL) }
                        val parsedProfiles = if (response.code in 200..299 && !eamsAuthRequired(response)) {
                            EamsElectivesClient.parseProfilesHtml(response.body)
                        } else emptyList()
                        val directProfile = if (parsedProfiles.isEmpty() && response.code in 200..299 && !eamsAuthRequired(response)) {
                            response.finalUrl?.let { finalUrl ->
                                val id = Regex("(?:electionProfile\\.id|profileId)=(\\d{1,20})", RegexOption.IGNORE_CASE)
                                    .find(finalUrl)?.groupValues?.getOrNull(1)
                                id?.let { profileId ->
                                    val title = Regex("""<h[1-3]\b[^>]*>([\s\S]*?)</h[1-3]>""", RegexOption.IGNORE_CASE)
                                        .find(response.body)?.groupValues?.get(1)?.let(::eamsVisibleText)
                                        ?.takeIf(String::isNotBlank) ?: "当前选课轮次"
                                    val term = Regex("\\d{4}\\s*[-–/]\\s*\\d{4}(?:\\s*(?:学年)?\\s*第?\\s*[12一二]\\s*(?:学期)?|\\s*-\\s*[12])?")
                                        .find(eamsVisibleText(response.body))?.value.orEmpty()
                                    ElectiveProfile(
                                        id = profileId,
                                        name = title,
                                        term = term,
                                        timeRange = "",
                                        notice = "",
                                        open = true,
                                        enterUrl = EamsElectivesClient.urlFor("defaultPage", "electionProfile.id", profileId),
                                    )
                                }
                            }
                        } else null
                        val profiles = parsedProfiles.ifEmpty { listOfNotNull(directProfile) }
                        val failure = EamsElectivesClient.failure(response)
                        when {
                            profiles.isNotEmpty() -> ElectiveProfilesResponse(true, profiles, status = if (profiles.any { it.open }) "ok" else "not_open")
                            failure?.first == "not_open" -> ElectiveProfilesResponse(true, message = failure.second, status = "not_open")
                            failure != null -> ElectiveProfilesResponse(false, message = failure.second, authRequired = failure.first == "auth_required", status = failure.first)
                            EamsElectivesClient.hasCountdownProfiles(response.body) -> ElectiveProfilesResponse(true, emptyList(), message = "当前没有开放的选课轮次", status = "not_open")
                            else -> ElectiveProfilesResponse(false, message = "未识别到选课轮次，请打开官方原页")
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (e: IOException) {
                        ElectiveProfilesResponse(false, message = e.message?.takeIf(String::isNotBlank) ?: "无法连接教务系统，请检查网络后重试")
                    }
                    catch (_: Exception) { ElectiveProfilesResponse(false, message = "无法读取选课轮次，请重试或打开官方原页") }
                    synchronized(gate) {
                        if (session === owner && result.ok) {
                            profilesCache = Cached(result, clock())
                            result.profiles.forEach { profileTerms[it.id] = it.term }
                        }
                    }
                    result
                }.also { profilesCall = it }
            }
        }
        return pending.await()
    }

    private class ReadFailure(val status: String, val hint: String) : IOException()
    private fun requireRead(response: EamsHttpResponse): String {
        EamsElectivesClient.failure(response)?.let { throw ReadFailure(it.first, it.second) }
        return response.body
    }

    suspend fun fetchProfileCourses(profileId: String, force: Boolean, reuseCatalog: Boolean): ElectiveDataResponse {
        if (!Regex("""\d{1,20}""").matches(profileId)) return ElectiveDataResponse(false, profileId, message = "选课轮次编号无效")
        val pending = synchronized(gate) {
            if (!force) dataCache[profileId]?.takeIf { it.fresh(clock(), 45_000) }?.let { return it.value }
            dataCalls[profileId]?.takeUnless { it.isCompleted } ?: run {
                val owner = session
                val previousCatalog = if (reuseCatalog) catalogCache[profileId]?.takeIf { it.fresh(clock(), 300_000) }?.value else null
                owner.async(start = CoroutineStart.LAZY) {
                    val self = currentCoroutineContext().job
                    val result = try {
                        try {
                            readProfile(profileId, previousCatalog)
                        } catch (err: ReadFailure) {
                            if (err.status != "auth_required") throw err
                            clearTransport()
                            if (!recover()) throw err
                            readProfile(profileId, null)
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (e: ReadFailure) {
                        ElectiveDataResponse(false, profileId, message = e.hint, authRequired = e.status == "auth_required",
                            captchaRequired = e.status == "captcha_required", status = e.status)
                    } catch (e: IOException) {
                        ElectiveDataResponse(false, profileId, message = e.message?.takeIf(String::isNotBlank) ?: "无法连接教务系统，请稍后重试")
                    } catch (_: Exception) {
                        ElectiveDataResponse(false, profileId, message = "无法读取教务选课数据")
                    }
                    synchronized(gate) {
                        if (session === owner && dataCalls[profileId] === self && result.ok) {
                            dataCache[profileId] = Cached(result, clock())
                            val term = profileTerms[profileId].orEmpty().ifBlank { result.profileName }
                            val selectedRefs = (result.courses.filter { it.elected || it.preElected } + result.otherElectedCourses)
                                .distinctBy { it.lessonId }
                                .map { RoundElectedCourseRef(it.code, it.name, it.category, it.credits, term, it.lessonId, profileId) }
                            ElectiveSessionStore.replaceRound(profileId, selectedRefs)
                        }
                    }
                    result
                }.also { dataCalls[profileId] = it; it.start() }
            }
        }
        return pending.await()
    }

    private suspend fun readProfile(profileId: String, previousCatalog: Catalog?): ElectiveDataResponse = coroutineScope {
        val client = EamsElectivesClient
        val defaultUrl = client.urlFor("defaultPage", "electionProfile.id", profileId)
        val html = requireRead(read(defaultUrl))
        val page = client.parseDefaultPage(html, profileId)
        val data = async {
            previousCatalog ?: requireRead(read(client.urlFor("data", "profileId", profileId), defaultUrl, true)).let { source ->
                val (courses, electedIds) = client.parseElectiveDataScript(source)
                val inlineCounts = if ("lessonId2Counts" in source) client.parseCountsScript(source) else emptyMap()
                Catalog(courses, electedIds, inlineCounts)
            }
        }
        val counts = async {
            val inline = if ("lessonId2Counts" in html) client.parseCountsScript(html) else emptyMap()
            if (inline.isNotEmpty()) return@async inline
            val candidates = buildList {
                page.queryStdCountUrl?.let(::add)
                if (page.projectId?.all(Char::isDigit) == true && page.semesterId?.all(Char::isDigit) == true)
                    add(client.urlFor("queryStdCount", "profileId", profileId) +
                        "&projectId=${page.projectId}&semesterId=${page.semesterId}")
                if (page.projectId?.matches(Regex("""\d{1,20}""")) == true) add(client.urlFor("queryStdCount", "projectId", page.projectId))
                add(client.urlFor("queryStdCount", "profileId", profileId))
            }.distinct().take(2)
            for (url in candidates) {
                try {
                    val parsed = client.parseCountsScript(requireRead(read(url, defaultUrl, true)))
                    if (parsed.isNotEmpty()) return@async parsed
                } catch (e: CancellationException) { throw e }
                catch (e: ReadFailure) {
                    if (e.status in setOf("auth_required", "eval_required", "captcha_required", "not_open")) throw e
                    if (e.status == "rate_limited") break
                } catch (_: IOException) { /* Try the alternative count route. */ }
            }
            emptyMap()
        }
        val catalog = data.await()
        val remaining = counts.await().ifEmpty { catalog.inlineCounts }
        val elected = (page.electedIds + catalog.electedIds + page.preElectedIds).toSet()
        val rows = (catalog.courses + page.courses).distinctBy { it.lessonId }
        val courses = rows.map { course ->
            val count = remaining[course.lessonId]
            course.copy(
                stdCount = count?.first ?: course.stdCount,
                limitCount = count?.second ?: course.limitCount,
                elected = course.lessonId in elected,
                preElected = course.lessonId in page.preElectedIds,
                limitGrade = page.limitGradeByLesson[course.lessonId].orEmpty().ifBlank { course.limitGrade },
                limitMajors = page.limitMajorsByLesson[course.lessonId].orEmpty().ifBlank { course.limitMajors },
                limitAdminclasses = page.limitAdminclassesByLesson[course.lessonId].orEmpty().ifBlank { course.limitAdminclasses },
            )
        }
        val current = currentCoroutineContext()
        synchronized(gate) {
            current.ensureActive()
            if (previousCatalog == null) catalogCache[profileId] = Cached(catalog, clock())
        }
        val catalogIds = rows.mapTo(hashSetOf()) { it.lessonId }
        val other = page.otherElectedCourses.filter { it.lessonId !in catalogIds }.map { course ->
            val count = remaining[course.lessonId]
            course.copy(
                stdCount = count?.first ?: course.stdCount,
                limitCount = count?.second ?: course.limitCount,
                limitGrade = page.limitGradeByLesson[course.lessonId].orEmpty().ifBlank { course.limitGrade },
                limitMajors = page.limitMajorsByLesson[course.lessonId].orEmpty().ifBlank { course.limitMajors },
                limitAdminclasses = page.limitAdminclassesByLesson[course.lessonId].orEmpty().ifBlank { course.limitAdminclasses },
            )
        }
        page.copy(courses = courses, electedIds = elected.toList(), otherElectedCourses = other,
            message = if (courses.isNotEmpty() && courses.all { it.stdCount == null || it.limitCount == null }) "教务暂未返回实时余量，可打开官方原页核对" else "")
    }

    suspend fun operateCourse(profileId: String, lessonId: String, elect: Boolean): ElectiveOperateResponse {
        val client = EamsElectivesClient
        if (!Regex("""\d{1,20}""").matches(profileId) || !Regex("""\d{1,20}""").matches(lessonId))
            return client.operateFailure("error", "选课操作参数无效")
        if (!writeLock.tryLock()) return client.operateFailure("rate_limited", "已有选退课请求正在处理")
        val owner = synchronized(gate) { invalidateData(profileId); session }
        try {
            return owner.async {
                val defaultUrl = client.urlFor("defaultPage", "electionProfile.id", profileId)
                val submitUrl = client.urlFor("batchOperator", "profileId", profileId)
                val form = buildMap {
                    put("optype", elect.toString())
                    put("operator0", "$lessonId:${if (elect) "true:0" else "false"}")
                    put("lesson0", lessonId)
                    if (elect) put("schLessonGroup_$lessonId", "undefined")
                }
                suspend fun send(): EamsHttpResponse {
                    val gap = lastPostAt?.let { 1200 - (clock() - it) } ?: 0L
                    if (gap > 0) wait(gap)
                    lastPostAt = clock()
                    return transport.request(checkedEamsUrl(submitUrl).toString(), form, defaultUrl, true)
                }
                try {
                    requireRead(recoverIfNeeded { read(defaultUrl) })
                    var response = send()
                    if (eamsAuthRequired(response)) {
                        clearTransport()
                        if (recover()) {
                            requireRead(read(defaultUrl))
                            response = send()
                        }
                    }
                    if (eamsRateLimited(response)) {
                        wait(2200)
                        response = send()
                    }
                    val error = client.failure(response)
                    val result = if (error != null) client.operateFailure(error.first, error.second)
                    else client.parseOperation(response.body, elect)
                    synchronized(gate) {
                        if (session === owner && result.ok) {
                            if (!elect) ElectiveSessionStore.remove(profileId, lessonId)
                            catalogCache.remove(profileId)
                        }
                    }
                    result
                } catch (e: CancellationException) { throw e }
                catch (e: ReadFailure) { client.operateFailure(e.status, e.hint) }
                catch (_: Exception) { client.operateFailure("error", "无法确认操作结果，请先刷新已选课程") }
            }.awaitMutation()
        } finally {
            synchronized(gate) { if (session === owner) invalidateData(profileId) }
            writeLock.unlock()
        }
    }

    private fun invalidateData(profileId: String) {
        dataCalls.remove(profileId)?.cancel()
        dataCache.remove(profileId)
    }
}

internal suspend fun <T> Deferred<T>.awaitMutation(): T = try {
    await()
} finally {
    if (!isCompleted) withContext(NonCancellable) { cancelAndJoin() }
}

fun resetElectiveMemoryState() = EamsElectivesClient.resetElectiveMemoryState()
