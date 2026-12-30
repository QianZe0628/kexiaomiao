package cn.edu.haust.campusassistant.core.push

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.webkit.CookieManager
import cn.edu.haust.campusassistant.LiveCourseActionReceiver
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject

data class NoticeDigestCollege(val id: String, val shortName: String, val listUrl: String)

data class NoticeDigestItem(val key: String, val sourceName: String, val title: String, val date: String)

data class NoticeDigestConfig(
    val enabled: Boolean = false,
    val time: String = "12:00",
    val colleges: List<NoticeDigestCollege> = emptyList(),
    val fallbackNotices: List<NoticeDigestItem> = emptyList(),
)

enum class NoticeDigestOutcome { SENT, NO_NEW_NOTICES, SOURCES_UNAVAILABLE, NOTIFICATIONS_BLOCKED }

data class NoticeDigestResult(val outcome: NoticeDigestOutcome, val count: Int = 0)

/** Configuration and delivery are serialized on the main thread. Source fetching runs on IO. */
@Singleton
internal class DailyNoticeDigestController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val alarms: PushAlarms,
    private val notifications: PushNotifications,
) {
    private val prefs = context.pushPreferences()
    private val http = OkHttpClient.Builder()
        .callTimeout(3_500, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .build()
    private val publicHttp = http.newBuilder().followRedirects(true).followSslRedirects(false).build()
    private var configRevision = 0L
    var lastResult: NoticeDigestResult? = null
        private set

    val enabled: Boolean get() = prefs.getBoolean(ENABLED, false)
    val time: String get() = wallClockTime(prefs.getString(TIME, DEFAULT_TIME).orEmpty(), DEFAULT_TIME)

    fun saveConfig(editor: SharedPreferences.Editor, config: NoticeDigestConfig) {
        editor.putBoolean(ENABLED, config.enabled)
            .putString(TIME, wallClockTime(config.time, DEFAULT_TIME))
            .putString(COLLEGES, JSONArray(config.colleges.map {
                JSONObject().put("id", it.id).put("shortName", it.shortName).put("listUrl", it.listUrl)
            }).toString())
            .putString(FALLBACK, JSONArray(config.fallbackNotices.map {
                JSONObject().put("key", it.key).put("sourceName", it.sourceName)
                    .put("title", it.title).put("date", it.date)
            }).toString())
    }

    fun clearConfig(editor: SharedPreferences.Editor) {
        editor.putBoolean(ENABLED, false).remove(FALLBACK).remove(PUSHED_KEYS)
    }

    fun configChanged() {
        configRevision++
        lastResult = null
        scheduleNext()
    }

    fun scheduleNext() {
        val intent = Intent(context, LiveCourseActionReceiver::class.java).setAction(PushContract.ACTION_DAILY_NOTICE_DIGEST)
        if (enabled) {
            val trigger = nextDailyAlarm(System.currentTimeMillis(), time, cutoffMs = 10_000)
            alarms.schedule(trigger, PushContract.DIGEST_ALARM_REQ, intent, alarmClock = true)
        } else {
            alarms.cancel(PushContract.DIGEST_ALARM_REQ, intent)
        }
    }

    suspend fun run(manual: Boolean): NoticeDigestResult? {
        if (!manual && !enabled) return null
        notifications.ensureChannels()
        if (!notifications.canPost(PushContract.CHANNEL_DIGEST)) {
            return record(NoticeDigestResult(NoticeDigestOutcome.NOTIFICATIONS_BLOCKED), manual)
        }

        val revision = configRevision
        val selectedColleges = readColleges()
        val fallback = readFallback()
        val sources = coroutineScope {
            val jobs = listOf(
                async(Dispatchers.IO) { fetchPortal("remote-1120073", "school", "全校通知") },
                async(Dispatchers.IO) { fetchPortal("remote-1120074", "news", "校园新闻") },
                async(Dispatchers.IO) { fetchJwc(JWC_URL, false) ?: fetchJwc(JWC_VPN_URL, true) },
            ) + selectedColleges.map { college -> async(Dispatchers.IO) { fetchCollege(college) } }
            jobs.awaitAll()
        }
        if (revision != configRevision || (!manual && !enabled)) return null

        val collected = (sources.filterNotNull().flatten() + fallback).distinctBy { it.key }
        val today = LocalDate.now()
        val dates = setOf(today.toString(), today.minusDays(1).toString())
        val recent = collected.filter { it.date in dates }
        val pushed = readPushedKeys()
        val fresh = recent.filterNot { it.key in pushed }
        val target = when {
            fresh.isNotEmpty() -> fresh
            manual && recent.isNotEmpty() -> recent
            manual -> collected
            else -> emptyList()
        }
        if (target.isEmpty()) {
            val outcome = if (sources.all { it == null }) NoticeDigestOutcome.SOURCES_UNAVAILABLE
            else NoticeDigestOutcome.NO_NEW_NOTICES
            if (manual) {
                val text = if (outcome == NoticeDigestOutcome.SOURCES_UNAVAILABLE) "暂时无法获取校园通知。"
                else "今日及昨日暂无新发布通知。"
                if (!post("校园通知午报测试", text)) return NoticeDigestResult(NoticeDigestOutcome.NOTIFICATIONS_BLOCKED)
            }
            return record(NoticeDigestResult(outcome), manual)
        }

        val keywords = cn.edu.haust.campusassistant.feature.notices.NoticeKeywordAlertStore.readMirroredKeywords(context)
        val sortedTarget = if (keywords.isEmpty()) target else target.sortedByDescending { item ->
            cn.edu.haust.campusassistant.feature.notices.NoticeKeywordMatcher
                .matchedKeywords(item.title, item.sourceName, keywords).isNotEmpty()
        }
        val shown = sortedTarget.take(5)
        val keywordHitCount = if (keywords.isEmpty()) 0 else sortedTarget.count { item ->
            cn.edu.haust.campusassistant.feature.notices.NoticeKeywordMatcher
                .matchedKeywords(item.title, item.sourceName, keywords).isNotEmpty()
        }
        val body = buildString {
            append(shown.joinToString("\n") { item ->
                val hits = cn.edu.haust.campusassistant.feature.notices.NoticeKeywordMatcher
                    .matchedKeywords(item.title, item.sourceName, keywords)
                val prefix = if (hits.isNotEmpty()) "★[${hits.first()}] " else ""
                "· $prefix[${item.sourceName}] ${item.title}"
            })
            if (sortedTarget.size > shown.size) append("\n… 等共 ${sortedTarget.size} 条通知，点击查看全部")
        }
        val title = when {
            keywordHitCount > 0 -> "校园通知午报 · 命中订阅 $keywordHitCount 条（共 ${sortedTarget.size} 条）"
            manual && fresh.isEmpty() -> "校园通知午报（预览最近 ${shown.size} 条）"
            else -> "校园通知午报 · 新增 ${sortedTarget.size} 条"
        }
        if (!post(title, body)) return record(NoticeDigestResult(NoticeDigestOutcome.NOTIFICATIONS_BLOCKED), manual)
        if (!manual) {
            val keys = (pushed + fresh.map { it.key }).toList().takeLast(200)
            prefs.edit().putString(PUSHED_KEYS, JSONArray(keys).toString()).apply()
        }
        return record(NoticeDigestResult(NoticeDigestOutcome.SENT, target.size), manual)
    }

    private fun record(result: NoticeDigestResult, manual: Boolean): NoticeDigestResult {
        if (!manual) lastResult = result
        return result
    }

    private fun post(title: String, text: String): Boolean = notifications.post(
        PushContract.DIGEST_NOTIFICATION_ID, PushContract.CHANNEL_DIGEST, title, text, "notices",
    )

    private fun readColleges(): List<NoticeDigestCollege> = prefs.jsonArray(COLLEGES)?.objects()
        ?.take(4)?.mapNotNull { row ->
            val id = row.optString("id").trim()
            val url = row.optString("listUrl").trim()
            if (id.isEmpty() || !url.startsWith("https://")) null
            else NoticeDigestCollege(id, row.optString("shortName", "学院通知").trim(), url)
        }?.toList().orEmpty()

    private fun readFallback(): List<NoticeDigestItem> = prefs.jsonArray(FALLBACK)?.objects()
        ?.mapNotNull { row ->
            val key = row.optString("key").trim()
            val title = cleanText(row.optString("title"))
            if (key.isEmpty() || title.isEmpty()) null
            else NoticeDigestItem(
                key, row.optString("sourceName", "校园通知").trim(), title, normalizeDate(row.optString("date")),
            )
        }?.toList().orEmpty()

    private fun readPushedKeys(): Set<String> {
        val array = prefs.jsonArray(PUSHED_KEYS) ?: return emptySet()
        return (0 until array.length()).map { array.optString(it) }.filter { it.isNotEmpty() }.toSet()
    }

    private fun fetchPortal(column: String, tag: String, name: String): List<NoticeDigestItem>? {
        val cookie = cookieFor("$PORTAL_BASE/") ?: return null
        val url = "$PORTAL_BASE/portal-api/v3/cms/content/getColumncontents?kw=&columnId=$column" +
            "&pageNo=1&pageSize=15&loadContent=false&loadPicContents=true&sf_request_type=ajax"
        val body = httpGet(url, cookie, "$PORTAL_BASE/main.html#/NewsCenter") ?: return null
        return runCatching {
            JSONObject(body).optJSONObject("data")?.optJSONArray("allContents")?.objects()?.mapNotNull { row ->
                val id = row.optString("id").trim()
                val title = cleanText(row.optString("title"))
                val date = normalizeDate(row.optString("releaseStartTime", row.optString("createTime")))
                if (id.isEmpty() || title.isEmpty()) null else NoticeDigestItem("$tag:$id", name, title, date)
            }?.toList()
        }.getOrNull()
    }

    private fun fetchJwc(url: String, authenticated: Boolean): List<NoticeDigestItem>? {
        val cookie = if (authenticated) cookieFor(url) ?: return null else null
        val html = httpGet(url, cookie, url) ?: return null
        return JWC_ITEM.findAll(html).mapNotNull { item ->
            val block = item.groupValues[1]
            val link = JWC_LINK.find(block) ?: return@mapNotNull null
            val id = link.groupValues[1]
            val title = htmlTitle(link.groupValues[2])
            if (title.length < 4) null else NoticeDigestItem("jwc:$id", "教务处", title, extractDate(block))
        }.toList().takeIf { it.isNotEmpty() }
    }

    private fun fetchCollege(college: NoticeDigestCollege): List<NoticeDigestItem>? {
        val html = httpGet(college.listUrl, null, college.listUrl) ?: return null
        return COLLEGE_LINK.findAll(html).mapNotNull { link ->
            val id = link.groupValues[1].ifEmpty { link.groupValues[2] }
            val title = htmlTitle(link.groupValues[3])
            if (title.length < 5) return@mapNotNull null
            val nearby = html.substring(
                (link.range.first - 80).coerceAtLeast(0), (link.range.last + 181).coerceAtMost(html.length),
            )
            NoticeDigestItem("${college.id}:$id", college.shortName, title, extractDate(nearby))
        }.distinctBy { it.key }.take(15).toList().takeIf { it.isNotEmpty() }
    }

    private fun cookieFor(url: String): String? =
        runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun httpGet(url: String, cookie: String?, referer: String): String? = runCatching {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Referer", referer)
        if (cookie != null) request.header("Cookie", cookie)
        // Use a separate client for authenticated feeds so redirects cannot forward the WebVPN cookie.
        val client = if (cookie == null) publicHttp else http
        client.newCall(request.build()).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val source = response.body?.source() ?: return@use null
            val buffer = Buffer()
            while (buffer.size < MAX_FEED_BYTES) {
                if (source.read(buffer, minOf(4_096, MAX_FEED_BYTES - buffer.size)) == -1L) break
            }
            buffer.readUtf8()
        }
    }.getOrNull()

    private fun htmlTitle(raw: String): String =
        cleanText(raw.replace(TAG, " ").replace("&nbsp;", " ").replace("&amp;", "&"))

    private fun cleanText(raw: String): String = raw.replace(WHITESPACE, " ").trim()

    private fun normalizeDate(raw: String): String = extractDate(raw).ifEmpty { raw.take(10) }

    private fun extractDate(raw: String): String {
        val date = CN_DATE.find(raw) ?: ISO_DATE.find(raw) ?: return ""
        val (year, month, day) = date.destructured
        return "$year-${month.padStart(2, '0')}-${day.padStart(2, '0')}"
    }

    private companion object {
        const val ENABLED = "notice_digest_enabled"
        const val TIME = "notice_digest_time"
        const val COLLEGES = "notice_digest_colleges_json"
        const val FALLBACK = "notice_digest_fallback_json"
        const val PUSHED_KEYS = "notice_digest_pushed_keys_json"
        const val DEFAULT_TIME = "12:00"
        const val MAX_FEED_BYTES = 512L * 1024
        const val PORTAL_BASE = "https://i-haust-edu-cn-s.haust.edu.cn"
        const val JWC_URL = "https://jwc.haust.edu.cn/tzgg.htm"
        const val JWC_VPN_URL = "https://jwc-haust-edu-cn-s.haust.edu.cn/tzgg.htm"
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"

        val JWC_ITEM = Regex("""<li[^>]*>([\s\S]*?)</li>""", RegexOption.IGNORE_CASE)
        val JWC_LINK = Regex("""href=["'][^"']*wbnewsid=(\d+)[^"']*["'][^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
        val COLLEGE_LINK = Regex(
            """<a[^>]+href=["'][^"']*(?:/info/\d+/(\d+)\.htm|wbnewsid=(\d+))[^"']*["'][^>]*>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE,
        )
        val CN_DATE = Regex("""(20\d\d)\s*年\s*(\d{1,2})\s*月\s*(\d{1,2})\s*日""")
        val ISO_DATE = Regex("""(20\d\d)[-/.](\d{1,2})[-/.](\d{1,2})""")
        val TAG = Regex("<[^>]+>")
        val WHITESPACE = Regex("""\s+""")
    }
}
