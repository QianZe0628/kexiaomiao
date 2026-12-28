package cn.edu.haust.campusassistant.core.analytics

import android.content.Context
import android.content.res.Resources
import android.os.Build
import android.os.SystemClock
import cn.edu.haust.campusassistant.BuildConfig
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * 科小喵 · 匿名日活（DAU）与核心功能热度统计（Umami Cloud）
 *
 * 隐私边界：
 * - 仅上报匿名页面路径、白名单功能名、版本号 tag 与逻辑屏幕尺寸
 * - 绝不采集学号、姓名、Cookie、GPS 坐标、搜索词或设备硬件号
 * - 独立无 Cookie 的 OkHttpClient，与学校/学习通会话完全隔离
 * - 受「我的 → 关于应用 → 隐私与安全声明 → 匿名使用统计」开关统一控制，关闭后零请求
 */
object AnonymousDauTracker {
    private const val UMAMI_ENDPOINT = "https://cloud.umami.is/api/send"
    private const val UMAMI_WEBSITE_ID = "ff2f33c4-5a34-4789-b055-b695148e5eb8"
    private const val UMAMI_HOSTNAME = "kexiaomiao.app"

    private const val PREFS_NAME = "haust_anonymous_dau_v1"
    private const val KEY_ENABLED = "dau_enabled"
    private const val KEY_LAST_DAY = "dau_last_day"
    private const val KEY_CACHE_DAY = "dau_cache_day"
    private const val KEY_CACHE_TOKEN = "dau_cache_token"
    private const val KEY_EVENTS_DAY = "dau_events_day"
    private const val KEY_EVENTS_SET = "dau_events_set"

    private const val RETRY_COOLDOWN_MS = 60_000L
    private const val REQUEST_TIMEOUT_SEC = 8L

    enum class Event(val url: String, val title: String, val customEvent: String? = null) {
        TAB_HOME("/home", "首页地图"),
        TAB_DASHBOARD("/dashboard", "学习通"),
        TAB_RESOURCES("/resources", "河科汇资料"),
        TAB_CHARGERS("/chargers", "充电桩"),
        TAB_PROFILE("/profile", "我的"),
        OPEN_FASTCODE("/tool/fastcode", "取件快码", "取件快码"),
        OPEN_CLASSROOMS("/tool/classrooms", "空闲教室", "空闲教室"),
        OPEN_SCHEDULE("/tool/schedule", "课程表", "课程表"),
        OPEN_NOTICES("/tool/notices", "校园通知", "校园通知"),
        OPEN_EXAM("/tool/exam", "考试安排", "考试安排"),
        OPEN_CARD("/tool/card", "校园卡", "校园卡"),
        OPEN_MENTORS("/tool/mentors", "导师查询", "导师查询"),
        HK_PREVIEW("/resources/preview", "资料在线预览", "资料在线预览"),
        HK_AI("/resources/ai", "AI 专区", "AI 专区"),
        HK_GPA("/resources/gpa", "GPA 计算器", "GPA 计算器"),
        HK_UGC_SUBMIT("/resources/ugc", "资料投稿", "资料投稿"),
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pingInFlight = AtomicBoolean(false)
    @Volatile
    private var lastPingAttemptElapsedMs = 0L
    private val eventFailCooldown = ConcurrentHashMap<Event, Long>()
    private val sessionTrackedEvents = ConcurrentHashMap.newKeySet<Event>()
    @Volatile
    private var sessionTrackedDay = ""

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(REQUEST_TIMEOUT_SEC, TimeUnit.SECONDS)
            .readTimeout(REQUEST_TIMEOUT_SEC, TimeUnit.SECONDS)
            .writeTimeout(REQUEST_TIMEOUT_SEC, TimeUnit.SECONDS)
            .build()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        val editor = prefs(context).edit().putBoolean(KEY_ENABLED, enabled)
        if (!enabled) {
            editor
                .remove(KEY_LAST_DAY)
                .remove(KEY_CACHE_DAY)
                .remove(KEY_CACHE_TOKEN)
                .remove(KEY_EVENTS_DAY)
                .remove(KEY_EVENTS_SET)
            sessionTrackedEvents.clear()
            eventFailCooldown.clear()
            lastPingAttemptElapsedMs = 0L
        }
        editor.apply()
    }

    /** 每日启动匿名心跳（带 60s 失败退避，绝不阻塞 UI） */
    fun reportDailyActive(context: Context, delayMs: Long = 0L) {
        val appCtx = context.applicationContext
        if (!isEnabled(appCtx)) return
        val day = LocalDate.now().toString()
        if (prefs(appCtx).getString(KEY_LAST_DAY, null) == day) return
        val now = SystemClock.elapsedRealtime()
        if (lastPingAttemptElapsedMs > 0L && now - lastPingAttemptElapsedMs < RETRY_COOLDOWN_MS) return
        if (!pingInFlight.compareAndSet(false, true)) return
        lastPingAttemptElapsedMs = now

        scope.launch {
            try {
                if (delayMs > 0L) delay(delayMs)
                if (!isEnabled(appCtx)) return@launch
                if (prefs(appCtx).getString(KEY_LAST_DAY, null) == day) return@launch
                val ok = sendUmami(appCtx, day, url = "/launch", title = "应用启动", customName = "应用启动")
                if (ok && isEnabled(appCtx)) {
                    prefs(appCtx).edit().putString(KEY_LAST_DAY, day).apply()
                }
            } finally {
                pingInFlight.set(false)
            }
        }
    }

    /** 记录一次白名单页面浏览或功能点击（按日持久化去重） */
    fun trackEvent(context: Context, event: Event) {
        val appCtx = context.applicationContext
        if (!isEnabled(appCtx)) return
        val day = LocalDate.now().toString()
        val p = prefs(appCtx)
        if (sessionTrackedDay != day) {
            sessionTrackedDay = day
            sessionTrackedEvents.clear()
            if (p.getString(KEY_EVENTS_DAY, null) == day) {
                val persisted = p.getStringSet(KEY_EVENTS_SET, emptySet()).orEmpty()
                for (name in persisted) {
                    runCatching { Event.valueOf(name) }.getOrNull()?.let(sessionTrackedEvents::add)
                }
            }
        }
        if (sessionTrackedEvents.contains(event)) return
        val failedAt = eventFailCooldown[event] ?: 0L
        val now = SystemClock.elapsedRealtime()
        if (failedAt > 0L && now - failedAt < RETRY_COOLDOWN_MS) return
        if (!sessionTrackedEvents.add(event)) return

        scope.launch {
            val ok = sendUmami(appCtx, day, url = event.url, title = event.title, customName = event.customEvent)
            if (ok && isEnabled(appCtx)) {
                eventFailCooldown.remove(event)
                val existing = if (p.getString(KEY_EVENTS_DAY, null) == day) {
                    p.getStringSet(KEY_EVENTS_SET, emptySet()).orEmpty().toMutableSet()
                } else {
                    mutableSetOf()
                }
                existing.add(event.name)
                p.edit()
                    .putString(KEY_EVENTS_DAY, day)
                    .putStringSet(KEY_EVENTS_SET, existing)
                    .apply()
            } else {
                sessionTrackedEvents.remove(event)
                if (!ok) eventFailCooldown[event] = SystemClock.elapsedRealtime()
            }
        }
    }

    private fun sendUmami(
        context: Context,
        day: String,
        url: String,
        title: String,
        customName: String?,
    ): Boolean {
        if (!isEnabled(context)) return false
        val p = prefs(context)
        val cacheToken = if (p.getString(KEY_CACHE_DAY, null) == day) {
            p.getString(KEY_CACHE_TOKEN, "").orEmpty()
        } else {
            ""
        }
        val metrics = Resources.getSystem().displayMetrics
        val density = metrics.density.coerceAtLeast(1f)
        val screen = "${(metrics.widthPixels / density).toInt()}x${(metrics.heightPixels / density).toInt()}"
        val versionTag = "v${BuildConfig.VERSION_NAME.removePrefix("v").removePrefix("V").take(20)}"

        val payloadJson = JSONObject().apply {
            put("website", UMAMI_WEBSITE_ID)
            put("hostname", UMAMI_HOSTNAME)
            put("language", "zh-CN")
            put("screen", screen)
            put("url", url)
            put("title", title)
            put("tag", versionTag)
            if (!customName.isNullOrBlank()) put("name", customName)
        }
        val bodyJson = JSONObject().apply {
            put("type", "event")
            put("payload", payloadJson)
        }

        val ua = "Mozilla/5.0 (Linux; Android ${Build.VERSION.RELEASE}; Mobile) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Mobile Safari/537.36"
        val request = Request.Builder()
            .url(UMAMI_ENDPOINT)
            .header("Content-Type", "application/json")
            .header("User-Agent", ua)
            .apply { if (cacheToken.isNotBlank()) header("x-umami-cache", cacheToken) }
            .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        return runCatching {
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful || !isEnabled(context)) return@use false
                val text = resp.body?.string().orEmpty()
                val newCache = runCatching { JSONObject(text).optString("cache", "") }.getOrDefault("")
                if (newCache.isNotBlank()) {
                    p.edit()
                        .putString(KEY_CACHE_DAY, day)
                        .putString(KEY_CACHE_TOKEN, newCache)
                        .apply()
                }
                true
            }
        }.getOrDefault(false)
    }
}
