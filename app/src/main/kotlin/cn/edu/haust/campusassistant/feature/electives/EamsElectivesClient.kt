package cn.edu.haust.campusassistant.feature.electives

import android.text.Html
import android.webkit.CookieManager
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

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
)

data class ElectiveDataResponse(
    val ok: Boolean,
    val profileId: String,
    val profileName: String = "",
    val courses: List<ElectiveCourse> = emptyList(),
    val message: String = "",
    val authRequired: Boolean = false,
    val captchaRequired: Boolean = false,
)

data class ElectiveOperateResponse(
    val ok: Boolean,
    val message: String,
    val authRequired: Boolean = false,
    val captchaRequired: Boolean = false,
)

/**
 * 教务直连选课客户端（对齐 PR #40 隐私与安全红线）：
 * - 零落盘（纯内存计算）；
 * - 仅允许直连 https://jwgl-haust-edu-cn-s.haust.edu.cn/eams/，禁用重定向；
 * - 串行节流 1200ms，补齐 defaultPage 同源 Referer 与 X-Requested-With: XMLHttpRequest；
 * - 使用安全字面量扫描器解析 lessonJSONs 与 lessonId2Counts，绝不执行远端脚本。
 */
object EamsElectivesClient {
    const val BASE = "https://jwgl-haust-edu-cn-s.haust.edu.cn/eams/"
    const val PORTAL_URL = "${BASE}stdElectCourse.action"

    private val queueMutex = Mutex()
    private var lastRequestAtMs = 0L

    private val authPattern = Regex("<input\\b[^>]*type=[\"']?password\\b|统一身份认证|请重新登录|会话已(?:过期|失效)|loginForm", RegexOption.IGNORE_CASE)
    private val captchaPattern = Regex("<input\\b[^>]*(?:name|id)=[\"']?(?:captcha|verifyCode|validCode|randCode|verificationCode)\\b|请(?:先)?输入验证码|验证码(?:错误|不正确)", RegexOption.IGNORE_CASE)
    private val notOpenPattern = Regex("不在选课时间|不在开放时间|(?:选课|轮次)(?:尚未开始|未开始|已结束|未开放)|暂无(?:开放的)?选课(?:轮次|批次)|没有可用的选课")
    private val ratePattern = Regex("请不要过快点击|操作(?:过于)?频繁|请求过于频繁")
    private val validIdRegex = Regex("^\\d{1,20}$")
    private val termRegex = Regex("\\d{4}\\s*[-–/]\\s*\\d{4}(?:\\s*(?:学年)?\\s*第?\\s*[12一二]\\s*(?:学期)?|\\s*-\\s*[12])?")
    private val dateRangeRegex = Regex("\\d{4}[-/.年]\\d{1,2}[-/.月]\\d{1,2}[^\\r\\n<]{0,48}?(?:[~～—–至-]\\s*\\d{4}[-/.年]\\d{1,2}[-/.月]\\d{1,2}[^\\r\\n<]{0,20}|日[^\\r\\n<]{0,24})?")
    private val genericActionRegex = Regex("^(?:\\d+|(?:点击)?(?:进入选课|开始选课|立即选课|进入|选课|查看|开放|未开放|关闭|已结束|已关闭|暂未开放|操作)[>\\s»→›!！]*)$")

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(object : CookieJar {
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                    val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return
                    cookies.forEach { cm.setCookie(url.toString(), it.toString()) }
                }

                override fun loadForRequest(url: HttpUrl): List<Cookie> {
                    val raw = runCatching { CookieManager.getInstance().getCookie(url.toString()) }.getOrNull().orEmpty()
                    if (raw.isBlank()) return emptyList()
                    return raw.split(';').mapNotNull { pair ->
                        val idx = pair.indexOf('=')
                        if (idx <= 0) null
                        else Cookie.Builder()
                            .name(pair.substring(0, idx).trim())
                            .value(pair.substring(idx + 1).trim())
                            .domain(url.host)
                            .build()
                    }
                }
            })
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .build()
    }

    private fun assertUrl(url: String): String {
        val parsed = url.toHttpUrl()
        if (!url.startsWith(BASE) || parsed.host != "jwgl-haust-edu-cn-s.haust.edu.cn" ||
            Regex("%2f|%5c", RegexOption.IGNORE_CASE).containsMatchIn(parsed.encodedPath)
        ) {
            throw IOException("选课地址不在教务系统内")
        }
        return url
    }

    private fun urlFor(action: String, param: String, id: String): String {
        require(validIdRegex.matches(id)) { "选课编号无效" }
        return "${BASE}stdElectCourse!$action.action?$param=${URLEncoder.encode(id, "UTF-8")}"
    }

    private suspend fun execute(
        url: String,
        postForm: Map<String, String>? = null,
        referer: String? = null,
        xhr: Boolean = false,
    ): Pair<Int, String> = queueMutex.withLock {
        val checked = assertUrl(url)
        val gap = 1200L - (System.currentTimeMillis() - lastRequestAtMs)
        if (gap > 0L) delay(gap)
        lastRequestAtMs = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            val builder = Request.Builder()
                .url(checked)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
            if (!referer.isNullOrBlank()) builder.header("Referer", assertUrl(referer))
            if (xhr) builder.header("X-Requested-With", "XMLHttpRequest")
            if (postForm != null) {
                val form = FormBody.Builder(Charsets.UTF_8)
                postForm.forEach { (k, v) -> form.add(k, v) }
                builder.post(form.build())
            } else {
                builder.get()
            }
            client.newCall(builder.build()).execute().use { resp ->
                resp.code to (resp.body?.string().orEmpty())
            }
        }
    }

    suspend fun fetchProfiles(): ElectiveProfilesResponse = runCatching {
        val (code, body) = execute(PORTAL_URL)
        if (code in 300..399 || code == 401 || code == 403 || authPattern.containsMatchIn(body)) {
            return ElectiveProfilesResponse(ok = false, authRequired = true, message = "请先登录教务系统后再进入选课中心")
        }
        if (code !in 200..299) {
            return ElectiveProfilesResponse(ok = false, message = "教务选课入口返回 HTTP $code，可点击右上角「官方原页」查看")
        }
        val profiles = parseProfilesHtml(body)
        if (profiles.isEmpty()) {
            val msg = if (notOpenPattern.containsMatchIn(visibleText(body))) {
                "当前暂无开放的选课轮次（非选课开放窗口期）"
            } else {
                "暂未识别到选课轮次，可点击右上角「官方原页」确认"
            }
            ElectiveProfilesResponse(ok = true, profiles = emptyList(), message = msg)
        } else {
            ElectiveProfilesResponse(ok = true, profiles = profiles)
        }
    }.getOrElse { err ->
        ElectiveProfilesResponse(ok = false, message = err.message ?: "无法连接教务选课入口，请检查网络或使用「官方原页」")
    }

    suspend fun fetchProfileCourses(profileId: String): ElectiveDataResponse = runCatching {
        val defaultUrl = urlFor("defaultPage", "electionProfile.id", profileId)
        val (pageCode, pageBody) = execute(defaultUrl)
        if (pageCode in 300..399 || pageCode == 401 || pageCode == 403 || authPattern.containsMatchIn(pageBody)) {
            return ElectiveDataResponse(ok = false, profileId = profileId, authRequired = true, message = "教务登录已过期，请重新登录")
        }
        if (captchaPattern.containsMatchIn(pageBody)) {
            return ElectiveDataResponse(ok = false, profileId = profileId, captchaRequired = true, message = "当前轮次需要验证码，请点击右上角「官方原页」完成")
        }
        if (notOpenPattern.containsMatchIn(visibleText(pageBody))) {
            return ElectiveDataResponse(ok = false, profileId = profileId, message = "该轮次当前不在选课开放时间")
        }
        val profileName = Regex("<h[1-3][^>]*>([\\s\\S]*?)</h[1-3]>", RegexOption.IGNORE_CASE)
            .find(pageBody)?.groupValues?.get(1)?.let(::visibleText).orEmpty()
        val pageElected = extractAssignedIds(pageBody, "electedIds|electedLessonIds|electedLessonJSONs|selectedLessonIds")

        val (dataCode, dataBody) = execute(urlFor("data", "profileId", profileId), referer = defaultUrl, xhr = true)
        if (dataCode !in 200..299 || authPattern.containsMatchIn(dataBody)) {
            return ElectiveDataResponse(ok = false, profileId = profileId, message = "未能读取本轮课程数据（HTTP $dataCode）")
        }
        val (courses, dataElected) = parseElectiveDataScript(dataBody)
        val allElected = (pageElected + dataElected).toSet()

        var note = ""
        val counts: Map<String, Pair<Int, Int?>> = runCatching {
            val (cntCode, cntBody) = execute(urlFor("queryStdCount", "profileId", profileId), referer = defaultUrl, xhr = true)
            if (cntCode in 200..299) parseCountsScript(cntBody) else emptyMap()
        }.getOrElse {
            note = "暂未取得最新余量，可稍后刷新"
            emptyMap()
        }

        val merged = courses.map { c ->
            val cnt = counts[c.lessonId]
            c.copy(
                stdCount = cnt?.first ?: c.stdCount,
                limitCount = cnt?.second ?: c.limitCount,
                elected = c.elected || c.lessonId in allElected,
            )
        }
        ElectiveDataResponse(ok = true, profileId = profileId, profileName = profileName, courses = merged, message = note)
    }.getOrElse { err ->
        ElectiveDataResponse(ok = false, profileId = profileId, message = err.message ?: "读取选课课程失败，请使用「官方原页」")
    }

    suspend fun operateCourse(profileId: String, lessonId: String, elect: Boolean): ElectiveOperateResponse = runCatching {
        val defaultUrl = urlFor("defaultPage", "electionProfile.id", profileId)
        val form = mapOf(
            "optype" to elect.toString(),
            "operator0" to "$lessonId:${if (elect) "true:0" else "false"}",
        )
        val (code, body) = execute(urlFor("batchOperator", "profileId", profileId), postForm = form, referer = defaultUrl, xhr = true)
        if (code in 300..399 || code == 401 || code == 403 || authPattern.containsMatchIn(body)) {
            return ElectiveOperateResponse(ok = false, authRequired = true, message = "教务登录已过期，请重新登录")
        }
        if (captchaPattern.containsMatchIn(body)) {
            return ElectiveOperateResponse(ok = false, captchaRequired = true, message = "请在右上角「官方原页」完成验证码后再提交")
        }
        val plain = visibleText(body)
        if (ratePattern.containsMatchIn(plain)) {
            return ElectiveOperateResponse(ok = false, message = "教务提示点击过快，请稍后再试")
        }
        if (Regex("失败|不能|未成功|重复|人数已满|无余量|不可|不允许|不在选课|已选过|未选中|(?:选课|退课).*冲突").containsMatchIn(plain)) {
            return ElectiveOperateResponse(ok = false, message = plain.take(90).ifBlank { "教务拒绝了本次操作，请前往「官方原页」确认原因" })
        }
        val okPattern = if (elect) Regex("(?:选课|选中|选择)(?:操作)?成功") else Regex("(?:退课|退选|取消选课)(?:操作)?成功")
        if (okPattern.containsMatchIn(plain)) {
            return ElectiveOperateResponse(ok = true, message = if (elect) "选课成功" else "退课成功")
        }
        ElectiveOperateResponse(ok = false, message = "教务未明确返回结果，请刷新列表确认是否生效")
    }.getOrElse { err ->
        ElectiveOperateResponse(ok = false, message = err.message ?: "提交选退课失败，请重试")
    }

    private fun visibleText(html: String): String {
        val stripped = html
            .replace(Regex("<(script|style)\\b[^>]*>[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<[^>]*>"), " ")
        return Html.fromHtml(stripped, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun extractProfileId(block: String): String? =
        Regex("(?:electionProfile\\.id|profileId)\\s*=\\s*(\\d{1,20})(?!\\d)", RegexOption.IGNORE_CASE).find(block)?.groupValues?.get(1)
            ?: Regex("(?:electCourse|enterElectCourse|enterProfile|openProfile)\\s*\\(\\s*['\"]?(\\d{1,20})(?!\\d)", RegexOption.IGNORE_CASE).find(block)?.groupValues?.get(1)

    private fun parseProfilesHtml(html: String): List<ElectiveProfile> {
        val map = LinkedHashMap<String, ElectiveProfile>()
        val anchors = Regex("<(a|button)\\b[^>]*>[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE).findAll(html).toList()
        anchors.forEach { m ->
            val block = m.value
            val id = extractProfileId(block) ?: return@forEach
            if (id in map) return@forEach
            val winStart = (m.range.first - 1400).coerceAtLeast(0)
            val winEnd = (m.range.last + 300).coerceAtMost(html.length)
            val windowHtml = html.substring(winStart, winEnd)
            val text = visibleText(windowHtml)
            val term = termRegex.find(text)?.value.orEmpty()
            val timeRange = dateRangeRegex.find(text)?.value?.trim().orEmpty()
            val heading = Regex("<(?:h[1-5]|legend|b|strong)[^>]*>([\\s\\S]*?)</(?:h[1-5]|legend|b|strong)>", RegexOption.IGNORE_CASE)
                .findAll(html.substring(winStart, m.range.first))
                .map { visibleText(it.groupValues[1]) }
                .lastOrNull { it.isNotBlank() && it.length <= 50 && !genericActionRegex.matches(it) && !it.endsWith("：") && !it.endsWith(":") }
            val name = heading ?: if (term.isNotEmpty()) "$term 选课轮次 ${map.size + 1}" else "选课轮次 ${map.size + 1}"
            val open = !notOpenPattern.containsMatchIn(text) && !Regex("未开放|已结束|未开始|已关闭").containsMatchIn(text) &&
                !Regex("\\sdisabled(?:\\s|[=>])", RegexOption.IGNORE_CASE).containsMatchIn(block)
            map[id] = ElectiveProfile(
                id = id,
                name = name,
                term = term,
                timeRange = timeRange,
                notice = text.replace(name, "").trim().take(100),
                open = open,
                enterUrl = urlFor("defaultPage", "electionProfile.id", id),
            )
        }
        return map.values.toList()
    }

    private fun extractAssignedJsonLiteral(source: String, varNames: String): String? {
        val m = Regex("(?:^|[^\\w$])(?:window\\s*\\.\\s*)?(?:$varNames)\\s*=\\s*(?!=)").find(source) ?: return null
        val tail = source.substring(m.range.last + 1).trimStart()
        val open = tail.firstOrNull() ?: return null
        if (open != '[' && open != '{') return null
        val close = if (open == '[') ']' else '}'
        var depth = 0
        var inSingle = false
        var inDouble = false
        var escaped = false
        val out = StringBuilder()
        var i = 0
        while (i < tail.length) {
            val ch = tail[i]
            if (escaped) {
                out.append(ch)
                escaped = false
                i++
                continue
            }
            if (inSingle) {
                if (ch == '\\') {
                    escaped = true
                    out.append(ch)
                } else if (ch == '\'') {
                    inSingle = false
                    out.append('"')
                } else if (ch == '"') {
                    out.append("\\\"")
                } else {
                    out.append(ch)
                }
                i++
                continue
            }
            if (inDouble) {
                if (ch == '\\') escaped = true
                else if (ch == '"') inDouble = false
                out.append(ch)
                i++
                continue
            }
            when (ch) {
                '\'' -> {
                    inSingle = true
                    out.append('"')
                }
                '"' -> {
                    inDouble = true
                    out.append('"')
                }
                open -> {
                    depth++
                    out.append(ch)
                }
                close -> {
                    depth--
                    out.append(ch)
                    if (depth == 0) return quoteUnquotedKeys(out.toString())
                }
                else -> out.append(ch)
            }
            i++
        }
        return null
    }

    private fun quoteUnquotedKeys(jsonLike: String): String =
        jsonLike.replace(Regex("([{,]\\s*)([A-Za-z_\$][\\w\$]*)(\\s*:)"), "$1\"$2\"$3")

    private fun extractAssignedIds(source: String, varNames: String): List<String> {
        val literal = extractAssignedJsonLiteral(source, varNames) ?: return emptyList()
        val arr = runCatching { JSONArray(literal) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val elem = arr.opt(i)
                val id = when (elem) {
                    is JSONObject -> elem.optString("id").ifBlank { elem.optString("lessonId") }
                    else -> elem?.toString().orEmpty()
                }
                if (validIdRegex.matches(id)) add(id)
            }
        }
    }

    private fun decodeWeekState(state: String): Set<Int> {
        if (state.length != 53 || state.any { it != '0' && it != '1' }) return emptySet()
        return buildSet {
            for (w in 1..52) if (state[w] == '1') add(w)
        }
    }

    private fun parseElectiveDataScript(source: String): Pair<List<ElectiveCourse>, List<String>> {
        val literal = extractAssignedJsonLiteral(source, "lessonJSONs") ?: throw IOException("无法识别教务课程列表")
        val arr = JSONArray(literal)
        val elected = extractAssignedIds(source, "electedIds|electedLessonIds|electedLessonJSONs|selectedLessonIds").toMutableSet()
        val list = mutableListOf<ElectiveCourse>()
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val id = row.optString("id").ifBlank { row.optString("lessonId") }
            val courseObj = row.optJSONObject("course")
            val name = row.optString("courseName").ifBlank { courseObj?.optString("name").orEmpty() }.ifBlank { row.optString("name") }.trim()
            if (!validIdRegex.matches(id) || name.isBlank()) continue
            val code = row.optString("courseCode").ifBlank { courseObj?.optString("code").orEmpty() }.ifBlank { row.optString("code") }.trim()
            val category = readLabel(row, "courseTypeName", "courseType", "courseCategory", "category")
                .ifBlank { courseObj?.optString("category").orEmpty() }
            val bucket = PublicElectiveCalculator.normalizeBucket(category)
            val isPublic = bucket != null || category.contains("公选") || category.contains("公共选修")
            val credits = row.optDouble("credits", Double.NaN).takeIf { it.isFinite() }
                ?: courseObj?.optDouble("credits", Double.NaN)?.takeIf { it.isFinite() } ?: 0.0
            val teachers = readPeople(row.opt("teachers") ?: row.opt("teacherName") ?: row.opt("teacher"))
            val campus = readLabel(row, "campus", "campusName", "schoolDistrict")
            val remark = row.optString("remark").ifBlank { row.optString("lessonRemark") }.trim()
            val slots = parseSlots(row.optJSONArray("arrangeInfo") ?: row.optJSONArray("activities"))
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
                isPublicElective = isPublic,
            )
            val isElected = id in elected || row.optBoolean("elected", false)
            if (isElected) elected.add(id)
            val limit = row.optInt("limitCount", -1).takeIf { it >= 0 }
                ?: row.optInt("maxStdCount", -1).takeIf { it >= 0 }
                ?: row.optInt("lc", -1).takeIf { it >= 0 }
            val std = row.optInt("stdCount", -1).takeIf { it >= 0 }
                ?: row.optInt("sc", -1).takeIf { it >= 0 }
            list += ElectiveCourse(
                lessonId = id,
                no = row.optString("no").ifBlank { row.optString("lessonNo") },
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
            )
        }
        return list to elected.toList()
    }

    private fun parseCountsScript(source: String): Map<String, Pair<Int, Int?>> {
        val out = mutableMapOf<String, Pair<Int, Int?>>()
        extractAssignedJsonLiteral(source, "lessonId2Counts")?.let { lit ->
            runCatching { JSONObject(lit) }.getOrNull()?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val id = keys.next()
                    if (!validIdRegex.matches(id)) continue
                    when (val v = obj.opt(id)) {
                        is JSONObject -> {
                            val sc = v.optInt("sc", -1).takeIf { it >= 0 } ?: v.optInt("stdCount", -1).takeIf { it >= 0 } ?: continue
                            val lc = v.optInt("lc", -1).takeIf { it >= 0 } ?: v.optInt("limitCount", -1).takeIf { it >= 0 }
                            out[id] = sc to lc
                        }
                        is Number -> out[id] = v.toInt() to null
                    }
                }
            }
        }
        val indexedRegex = Regex("lessonId2Counts\\s*\\[\\s*['\"]?(\\d{1,20})['\"]?\\s*\\]\\s*=\\s*(\\{[^{}]*\\}|['\"]?\\d+['\"]?)")
        indexedRegex.findAll(source).forEach { m ->
            val id = m.groupValues[1]
            val raw = m.groupValues[2].trim()
            if (raw.startsWith("{")) {
                runCatching { JSONObject(quoteUnquotedKeys(raw.replace('\'', '"'))) }.getOrNull()?.let { obj ->
                    val sc = obj.optInt("sc", -1).takeIf { it >= 0 } ?: obj.optInt("stdCount", -1).takeIf { it >= 0 }
                    val lc = obj.optInt("lc", -1).takeIf { it >= 0 } ?: obj.optInt("limitCount", -1).takeIf { it >= 0 }
                    if (sc != null) out[id] = sc to lc
                }
            } else {
                raw.trim('\'', '"').toIntOrNull()?.let { sc -> out[id] = sc to null }
            }
        }
        return out
    }

    private fun parseSlots(arr: JSONArray?): List<ElectiveSlot> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val wd = obj.optInt("weekDay", obj.optInt("weekday", obj.optInt("day", 0)))
                val start = obj.optInt("startUnit", obj.optInt("startPeriod", 0))
                val end = obj.optInt("endUnit", obj.optInt("endPeriod", start))
                if (wd !in 1..7 || start !in 1..20 || end < start) continue
                val weeks = decodeWeekState(obj.optString("weekState"))
                val room = readLabel(obj, "room", "roomName", "classroom")
                add(ElectiveSlot(wd, (start..end).toList(), weeks, room))
            }
        }
    }

    private fun readLabel(obj: JSONObject, vararg keys: String): String {
        for (k in keys) {
            val v = obj.opt(k) ?: continue
            val s = when (v) {
                is JSONObject -> v.optString("name")
                else -> v.toString()
            }.trim()
            if (s.isNotEmpty() && s != "null") return s
        }
        return ""
    }

    private fun readPeople(raw: Any?): String = when (raw) {
        is JSONArray -> (0 until raw.length()).mapNotNull { idx ->
            when (val item = raw.opt(idx)) {
                is JSONObject -> item.optString("name").trim().takeIf { it.isNotEmpty() }
                else -> item?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
            }
        }.joinToString("、")
        is JSONObject -> raw.optString("name").trim()
        else -> raw?.toString()?.trim()?.takeIf { it != "null" }.orEmpty()
    }
}
