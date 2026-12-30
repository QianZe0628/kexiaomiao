package cn.edu.haust.campusassistant.data

import android.content.Context
import android.text.Html
import androidx.annotation.MainThread
import cn.edu.haust.campusassistant.core.database.AppPreferencesDataStore
import cn.edu.haust.campusassistant.core.network.SchoolHttpClient
import cn.edu.haust.campusassistant.core.network.SyncedCookieJar
import cn.edu.haust.campusassistant.core.push.DailyNoticeDigestController
import cn.edu.haust.campusassistant.core.push.NativePushManager
import cn.edu.haust.campusassistant.core.push.NoticeDigestCollege
import cn.edu.haust.campusassistant.core.push.NoticeDigestConfig
import cn.edu.haust.campusassistant.core.push.NoticeDigestItem
import cn.edu.haust.campusassistant.core.push.jsonArray
import cn.edu.haust.campusassistant.core.push.objects
import cn.edu.haust.campusassistant.core.push.pushPreferences
import cn.edu.haust.scraper.model.ScrapeResult
import cn.edu.haust.scraper.notices.CollegeCatalog
import cn.edu.haust.scraper.notices.CollegeSource
import cn.edu.haust.scraper.notices.NoticeBody
import cn.edu.haust.scraper.notices.NoticeListItem
import cn.edu.haust.scraper.notices.NoticeParser
import cn.edu.haust.scraper.notices.NoticeSourceKind
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

internal const val MAX_NOTICE_COLLEGES = 5

@Singleton
class NoticeRepository @Inject internal constructor(
    private val httpClient: OkHttpClient,
    private val cookieJar: SyncedCookieJar,
    private val preferences: AppPreferencesDataStore,
    private val pushManager: NativePushManager,
    private val digest: DailyNoticeDigestController,
    @ApplicationContext context: Context,
) {
    private data class Page(val text: String, val url: HttpUrl)
    private class AuthRequired(val host: String) : IOException()

    private val appContext = context.applicationContext
    private val pushPreferences = context.pushPreferences()
    val settings = preferences.settings
    internal val digestEnabled get() = digest.enabled
    internal val digestTime get() = digest.time

    suspend fun setSubscribedCollegeIds(ids: Set<String>) = preferences.setSubscribedCollegeIds(
        ids.asSequence().filter { CollegeCatalog.findById(it) != null }.take(MAX_NOTICE_COLLEGES).toSet(),
    )

    suspend fun setSubscribedKeywords(keywords: Set<String>) {
        val clean = keywords.map(cn.edu.haust.campusassistant.feature.notices.NoticeKeywordMatcher::normalizeKeyword)
            .filter(String::isNotBlank)
            .distinct()
            .take(cn.edu.haust.campusassistant.feature.notices.NoticeKeywordMatcher.MAX_KEYWORDS)
            .toSet()
        preferences.setSubscribedNoticeKeywords(clean)
        cn.edu.haust.campusassistant.feature.notices.NoticeKeywordAlertStore.mirrorKeywords(appContext, clean)
    }

    fun checkKeywordAlerts(notices: List<NoticeListItem>, keywords: Set<String>) {
        cn.edu.haust.campusassistant.feature.notices.NoticeKeywordAlertStore.onNoticesFetched(appContext, notices, keywords)
    }

    suspend fun fetchNotices(subscribedColleges: List<CollegeSource>): ScrapeResult<List<NoticeListItem>> = coroutineScope {
        val client = sessionClient()
        val colleges = subscribedColleges.distinctBy(CollegeSource::id).take(MAX_NOTICE_COLLEGES)
        val sources = listOf(
            async { attempt { fetchJwc(client) } },
            async { attempt { fetchPortal(client, NoticeParser.COLUMN_SCHOOL, NoticeSourceKind.SCHOOL, "全校通知") } },
            async { attempt { fetchPortal(client, NoticeParser.COLUMN_NEWS, NoticeSourceKind.NEWS, "校园新闻") } },
        ) + colleges.map { college ->
            async { attempt { fetchHtmlList(client, college.listUrl, 6_000, college) } }
        }

        val results = sources.awaitAll()
        val items = NoticeParser.sortAndDedupe(results.flatMap { it.getOrNull().orEmpty() })
        val now = System.currentTimeMillis()
        when {
            items.isNotEmpty() -> ScrapeResult.TrustedData(items, now)
            results.all { it.isSuccess } -> ScrapeResult.TrustedEmpty(now)
            else -> ScrapeResult.NetworkOrParseError(
                "notice_list",
                if (results.any { it.exceptionOrNull() is AuthRequired }) {
                    "暂未获取到通知，部分来源需要登录科大 VPN，请登录后重试。"
                } else {
                    "暂未获取到通知，请检查网络后重试。"
                },
            )
        }
    }

    suspend fun fetchBody(item: NoticeListItem): ScrapeResult<NoticeBody> {
        val client = sessionClient()
        val fallback = item.fallbackUrl.ifBlank { NoticeParser.toWebVpnUrl(item.url) }
        val candidates = listOf(item.url, fallback).filter(String::isNotBlank).distinct()
        var authHost: String? = null
        for (url in candidates) {
            val result = attempt { fetchArticle(client, item, url) }
            result.getOrNull()?.let { return ScrapeResult.TrustedData(it, System.currentTimeMillis()) }
            (result.exceptionOrNull() as? AuthRequired)?.let { authHost = it.host }
        }
        return authHost?.let { ScrapeResult.AuthExpired(it, "请登录科大 VPN 后查看这条通知。") }
            ?: ScrapeResult.NetworkOrParseError(
                "notice_body",
                if (candidates.isEmpty()) "这条通知没有可用链接。" else "暂时无法读取正文，请重试或在浏览器打开原文。",
            )
    }

    @MainThread
    fun syncDigestColleges(
        enabled: Boolean,
        timeHm: String,
        colleges: List<CollegeSource>,
        fallbackItems: List<NoticeListItem>,
    ) {
        val subscribedIds = colleges.mapTo(mutableSetOf(), CollegeSource::id)
        val fallback = fallbackItems.asSequence()
            .filter { it.sourceKind != NoticeSourceKind.COLLEGE || it.sourceId in subscribedIds }
            .take(DIGEST_FALLBACK_LIMIT)
            .map { NoticeDigestItem(it.key, it.sourceName, it.title, it.date) }
            .toList()
        saveDigestConfig(enabled, timeHm, colleges, fallback)
    }

    @MainThread
    internal fun syncDigestColleges(enabled: Boolean, timeHm: String, colleges: List<CollegeSource>) {
        val subscribedIds = colleges.mapTo(mutableSetOf(), CollegeSource::id)
        val fallback = pushPreferences.jsonArray("notice_digest_fallback_json")?.objects()
            ?.mapNotNull { row ->
                val key = row.optString("key")
                val college = CollegeCatalog.findById(key.substringBefore(':'))
                if (college != null && college.id !in subscribedIds) null
                else NoticeDigestItem(key, row.optString("sourceName"), row.optString("title"), row.optString("date"))
            }?.take(DIGEST_FALLBACK_LIMIT)?.toList().orEmpty()
        saveDigestConfig(enabled, timeHm, colleges, fallback)
    }

    @MainThread
    private fun saveDigestConfig(
        enabled: Boolean,
        timeHm: String,
        colleges: List<CollegeSource>,
        fallback: List<NoticeDigestItem>,
    ) {
        val config = NoticeDigestConfig(
            enabled = enabled,
            time = timeHm,
            colleges = colleges.distinctBy(CollegeSource::id).take(MAX_NOTICE_COLLEGES).map {
                NoticeDigestCollege(it.id, it.shortName, it.listUrl)
            },
            fallbackNotices = fallback,
        )
        val editor = pushPreferences.edit()
        digest.saveConfig(editor, config)
        editor.apply()
        digest.configChanged()
        pushManager.stateChanged()
    }

    private suspend fun fetchJwc(client: OkHttpClient): List<NoticeListItem> {
        val direct = attempt { fetchHtmlList(client, NoticeParser.JWC_LIST_DIRECT, 5_000) }.getOrNull()
        if (!direct.isNullOrEmpty()) return direct
        val vpn = attempt { fetchHtmlList(client, NoticeParser.JWC_LIST_WEBVPN, 6_000) }
        return vpn.getOrNull() ?: direct ?: vpn.getOrThrow()
    }

    private suspend fun fetchHtmlList(
        client: OkHttpClient,
        url: String,
        timeoutMs: Long,
        college: CollegeSource? = null,
    ): List<NoticeListItem> = withContext(Dispatchers.IO) {
        val page = getPage(client, url, timeoutMs)
        require(page.url.host == (college?.host ?: url.toHttpUrl().host))
        val items = if (college == null) NoticeParser.parseJwcListHtml(page.text, page.url.toString())
        else NoticeParser.parseCollegeListHtml(page.text, page.url.toString(), college)
        if (items.isEmpty()) {
            val text = Html.fromHtml(page.text, Html.FROM_HTML_MODE_LEGACY)
            if (loginText.containsMatchIn(text)) throw AuthRequired(page.url.host)
            require(emptyListText.containsMatchIn(text))
        }
        items
    }

    private suspend fun fetchPortal(
        client: OkHttpClient,
        columnId: String,
        kind: NoticeSourceKind,
        name: String,
    ): List<NoticeListItem> = withContext(Dispatchers.IO) {
        val page = getPage(client, NoticeParser.portalColumnUrl(columnId), 8_000, NoticeParser.PORTAL_REFERER, "application/json")
        if (page.text.trimStart().startsWith('<') && portalLoginHtml.containsMatchIn(page.text)) {
            throw AuthRequired(page.url.host)
        }
        val json = JSONObject(page.text)
        if (json.optInt("code") in authCodes || json.optInt("status") in authCodes ||
            portalLoginMessage.containsMatchIn(json.optString("message", json.optString("msg")))) {
            throw AuthRequired(page.url.host)
        }
        val contents = json.getJSONObject("data").getJSONArray("allContents")
        NoticeParser.parsePortalColumnJson(page.text, kind, name).also {
            require(contents.length() == 0 || it.isNotEmpty())
        }
    }

    private suspend fun fetchArticle(client: OkHttpClient, item: NoticeListItem, url: String): NoticeBody =
        withContext(Dispatchers.IO) {
            val host = url.toHttpUrl().host
            val viaVpn = webVpnHost.matches(host)
            val referer = when {
                item.sourceKind == NoticeSourceKind.COLLEGE -> null
                item.sourceKind == NoticeSourceKind.JWC && host == NoticeParser.JWC_LIST_DIRECT.toHttpUrl().host ->
                    NoticeParser.JWC_LIST_DIRECT
                item.sourceKind == NoticeSourceKind.JWC && host == NoticeParser.JWC_LIST_WEBVPN.toHttpUrl().host ->
                    NoticeParser.JWC_LIST_WEBVPN
                else -> NoticeParser.PORTAL_REFERER
            }
            val page = getPage(client, url, if (viaVpn) 6_000 else 4_500, referer)
            val body = NoticeParser.parseNoticeBodyHtml(page.text, page.url.toString(), item.title, item.date, item.sourceName)
            require(body.paragraphs.any(String::isNotBlank) || body.imageUrls.isNotEmpty() || body.attachments.isNotEmpty())
            val original = body.originalUrl.ifBlank { page.url.toString() }
            if (webVpnHost.matches(page.url.host)) {
                body.copy(
                    originalUrl = original,
                    imageUrls = body.imageUrls.map(NoticeParser::toWebVpnUrl),
                    attachments = body.attachments.map { it.copy(url = NoticeParser.toWebVpnUrl(it.url)) },
                )
            } else body.copy(originalUrl = original)
        }

    private suspend fun getPage(
        client: OkHttpClient,
        url: String,
        timeoutMs: Long,
        referer: String? = null,
        accept: String? = null,
    ): Page {
        val request = Request.Builder().url(url).header("User-Agent", SchoolHttpClient.USER_AGENT).apply {
            referer?.let { header("Referer", it) }
            accept?.let { header("Accept", it) }
        }.build()
        val call = client.newBuilder().connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS).build().newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            try {
                val page = call.execute().use { response ->
                    val landed = response.request.url
                    val redirect = response.header("Location")?.takeIf { response.isRedirect }?.let(landed::resolve)
                    if (response.code == 401 || isLoginUrl(landed) || redirect?.let(::isLoginUrl) == true ||
                        (response.isRedirect && redirect == null && webVpnHost.matches(landed.host))) {
                        throw AuthRequired(landed.host)
                    }
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val text = response.body?.string().orEmpty()
                    if (passwordInput.containsMatchIn(text)) throw AuthRequired(landed.host)
                    Page(text, landed)
                }
                continuation.resumeWith(Result.success(page))
            } catch (error: Exception) {
                continuation.resumeWithException(error)
            }
        }
    }

    private fun sessionClient(): OkHttpClient {
        val sessionCookies = cookieJar.forSession()
        return httpClient.newBuilder().cookieJar(object : CookieJar {
            override fun loadForRequest(url: HttpUrl): List<Cookie> =
                if (isCampusUrl(url)) sessionCookies.loadForRequest(url) else emptyList()

            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                if (isCampusUrl(url)) sessionCookies.saveFromResponse(url, cookies)
            }
        }).build()
    }

    private fun isCampusUrl(url: HttpUrl): Boolean = url.isHttps && url.host.endsWith(".haust.edu.cn")

    private fun isLoginUrl(url: HttpUrl): Boolean = loginHost.containsMatchIn(url.host) ||
        loginPath.containsMatchIn(url.encodedPath) ||
        (url.host == "vpn.haust.edu.cn" && vpnLandingPath.containsMatchIn(url.encodedPath))

    private inline fun <T> attempt(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Result.failure(error)
    }

    private companion object {
        const val DIGEST_FALLBACK_LIMIT = 30
        val authCodes = setOf(302, 401)
        val webVpnHost = Regex("[a-z0-9-]+-haust-edu-cn-s\\.haust\\.edu\\.cn")
        val loginHost = Regex("^(?:cas|sso|passport\\d*)(?:[.-]|$)", RegexOption.IGNORE_CASE)
        val loginPath = Regex("/(?:login(?:Ext)?|cas|auth\\.htm)(?:[/._-]|$)", RegexOption.IGNORE_CASE)
        val vpnLandingPath = Regex("^/(?:portal(?:[/.-]|$)|$)", RegexOption.IGNORE_CASE)
        val passwordInput = Regex("""<input\s+[^>]*\btype\s*=\s*["']?password\b""", RegexOption.IGNORE_CASE)
        val loginText = Regex("统一身份认证|统一认证|VPN\\s*登录|用户登录|请先登录|登录后查看")
        val portalLoginHtml = Regex("统一身份认证|请先登录|登录已过期|wengine_vpn_ticket")
        val portalLoginMessage = Regex("请先登录|未登录|登录已过期")
        val emptyListText = Regex("暂无(?:相关)?(?:通知|公告|记录|数据|内容)|没有(?:相关)?(?:记录|数据)|共\\s*0\\s*条")
    }
}
