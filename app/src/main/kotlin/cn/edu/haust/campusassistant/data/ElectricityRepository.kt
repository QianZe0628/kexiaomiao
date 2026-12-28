package cn.edu.haust.campusassistant.data

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import cn.edu.haust.campusassistant.core.database.AppPreferencesDataStore
import cn.edu.haust.campusassistant.core.network.SchoolAuthService
import cn.edu.haust.campusassistant.core.network.SchoolHttpClient
import cn.edu.haust.campusassistant.core.network.SyncedCookieJar
import cn.edu.haust.campusassistant.core.push.PushPrefsBridge
import cn.edu.haust.scraper.electricity.AirconBalance
import cn.edu.haust.scraper.electricity.AirconSelection
import cn.edu.haust.scraper.electricity.DormOption
import cn.edu.haust.scraper.electricity.DormPowerBalance
import cn.edu.haust.scraper.electricity.DormRoomSelection
import cn.edu.haust.scraper.electricity.ElectricityParser
import cn.edu.haust.scraper.electricity.ElectricityParser.AIRCON_BASE
import cn.edu.haust.scraper.electricity.ElectricityParser.CWPAY_APP_REFERER
import cn.edu.haust.scraper.electricity.ElectricityParser.CWPAY_CAS_LOGIN_URL
import cn.edu.haust.scraper.electricity.ElectricityParser.CWPAY_ORIGIN
import cn.edu.haust.scraper.electricity.OptionParseResult
import cn.edu.haust.scraper.model.ScrapeResult
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

@Singleton
class ElectricityRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val schoolAuth: SchoolAuthService,
    private val cookieJar: SyncedCookieJar,
    private val preferences: AppPreferencesDataStore,
    client: OkHttpClient,
) {
    enum class RoomStep { CAMPUS, BUILDING, FLOOR, ROOM }

    private val directClient = client.newBuilder().cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).retryOnConnectionFailure(false).build()
    private val dormClient = directClient.newBuilder().connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS).build()
    private val ssoClient = directClient.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
    private val airconClient = directClient.newBuilder().connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS).build()
    private val airconBootstrapClient = directClient.newBuilder().connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS).build()

    private val transaction = Mutex()
    private var account: String? = null
    private var csrfToken: String? = null
    private var airconSession: AirconSession? = null
    private var lastTokenFailure: Long? = null

    suspend fun ensureCwpaySession(): ScrapeResult<Unit> = transact(CWPAY_HOST, "宿舍照明认证") {
        establishCwpaySession(cookieJar.forSession())
        ScrapeResult.TrustedData(Unit, System.currentTimeMillis())
    }

    suspend fun fetchDormOptions(
        step: RoomStep,
        campusId: String = "-1",
        buildingId: String = "-1",
    ): ScrapeResult<List<DormOption>> = transact(CWPAY_HOST, "宿舍照明房间列表") {
        // The legacy GetOption endpoint has area, build and room keys only.
        if (step == RoomStep.FLOOR) return@transact ScrapeResult.TrustedEmpty(System.currentTimeMillis(), "照明电费按楼栋列出房间")
        val key = when (step) {
            RoomStep.CAMPUS -> "area"
            RoomStep.BUILDING -> "build"
            RoomStep.ROOM -> "room"
            RoomStep.FLOOR -> error("Floor handled above")
        }
        val option = dormRoomFields(
            if (step == RoomStep.CAMPUS) "-1" else campusId,
            if (step == RoomStep.ROOM) buildingId else "-1",
            "-1",
        )
        val raw = postDorm("$CWPAY_ORIGIN/xysf/api/user/ElecRoom/GetOption", JSONObject().put("key", key).put("option", option))
        ElectricityParser.parseDormOptions(raw).toResult(CWPAY_HOST)
    }

    suspend fun fetchDormBalance(room: DormRoomSelection): ScrapeResult<DormPowerBalance> =
        transact(CWPAY_HOST, "宿舍照明余额") {
            val rybh = dormRoomFields(room.campusId, room.buildingId, room.roomId).toString()
            val raw = postDorm(
                "$CWPAY_ORIGIN/xysf/aAppPage/index.aspx/GetRechargeInfo",
                JSONObject().put("rybh", rybh).put("category", "ElecRoom"),
            )
            val fetchedAt = System.currentTimeMillis()
            val balance = ElectricityParser.parseDormBalance(raw, room, fetchedAt)
            val envelope = raw.jsonObject()
            val model = envelope?.optJSONObject("d") ?: envelope
            when {
                balance != null && (balance.remainKwh != null || balance.remainYuan != null) -> {
                    PushPrefsBridge.maybeNotifyLowElectricity(
                        context = context,
                        meterKey = "dorm",
                        meterLabel = "宿舍照明电",
                        roomLabel = room.roomName.ifBlank { room.buildingName },
                        remainKwh = balance.remainKwh,
                    )
                    ScrapeResult.TrustedData(balance, fetchedAt)
                }
                model?.optString("RetCode") == "T" -> {
                    val content = model.optJSONObject("Content")
                    val detail = listOfNotNull(content?.optString("Info"), content?.optString("PayInfo"), model.optString("RetMsg"))
                        .map { HTML_TAG.replace(it, "").trim() }.firstOrNull(String::isNotEmpty)
                    ScrapeResult.TrustedEmpty(fetchedAt, detail ?: "电控系统未返回有效的剩余电量读数")
                }
                else -> ScrapeResult.NetworkOrParseError("宿舍照明余额", model?.optString("RetMsg").orEmpty()
                    .ifBlank { "宿舍电费查询失败，请重试" })
            }
        }

    suspend fun fetchAirconOptions(
        step: RoomStep,
        areaId: String = "1",
        buildingId: String = "0",
        floorId: String = "0",
    ): ScrapeResult<List<DormOption>> = transact(AIRCON_HOST, "宿舍空调房间列表") {
        val optype = when (step) {
            RoomStep.CAMPUS -> return@transact ScrapeResult.TrustedData(listOf(DormOption("1", "河南科技大学")), System.currentTimeMillis())
            RoomStep.BUILDING -> "2"
            RoomStep.FLOOR -> "3"
            RoomStep.ROOM -> "4"
        }
        val build = if (step == RoomStep.BUILDING) "0" else buildingId
        val level = if (step == RoomStep.ROOM) floorId else "0"
        if (!listOf(areaId, build, level).all(AIRCON_ID::matches)) {
            return@transact ScrapeResult.NetworkOrParseError("宿舍空调房间列表", "宿舍查询参数无效")
        }
        val url = airconEndpoint("getRoom.do")
            .addQueryParameter("optype", optype).addQueryParameter("areaid", areaId)
            .addQueryParameter("buildid", build).addQueryParameter("unitid", "0").addQueryParameter("levelid", level)
            .build()
        ElectricityParser.parseAirconOptions(queryAircon(url)).toResult(AIRCON_HOST)
    }

    suspend fun fetchAirconBalance(room: AirconSelection): ScrapeResult<AirconBalance> =
        transact(AIRCON_HOST, "宿舍空调余额") {
            val url = airconEndpoint("getRoomState.do").addQueryParameter("roomverify", room.roomId).build()
            val raw = queryAircon(url)
            val fetchedAt = System.currentTimeMillis()
            val balance = ElectricityParser.parseAirconBalance(raw, room, fetchedAt)
            val model = raw.jsonObject()
            when {
                balance != null && (balance.remainKwh != null || balance.remainYuan != null) -> {
                    PushPrefsBridge.maybeNotifyLowElectricity(
                        context = context,
                        meterKey = "aircon",
                        meterLabel = "宿舍空调电",
                        roomLabel = room.roomName.ifBlank { room.buildingName },
                        remainKwh = balance.remainKwh,
                    )
                    ScrapeResult.TrustedData(balance, fetchedAt)
                }
                model?.optString("returncode") == "100" -> ScrapeResult.TrustedEmpty(fetchedAt, "电控服务未返回有效的电量读数")
                else -> ScrapeResult.NetworkOrParseError("宿舍空调余额", airconError(raw) ?: "剩余电量查询失败，请重试")
            }
        }

    private suspend fun establishCwpaySession(cookies: CookieJar) {
        csrfToken = null
        val client = ssoClient.newBuilder().cookieJar(cookies).build()
        val token = obtainIdToken()
        if (token != null) {
            val service = URLEncoder.encode(CWPAY_CAS_LOGIN_URL, "UTF-8")
            val cas = "https://cas.haust.edu.cn/cas/login?service=$service".toHttpUrl()
            if (followCwpayLogin(client, cas, token)) return
        }
        // A CAS cookie from the regular school login can also redeem the service ticket.
        if (followCwpayLogin(client, CWPAY_CAS_LOGIN_URL.toHttpUrl())) return
        throw AuthExpired("请先登录教务账号，再查询宿舍照明电费")
    }

    private suspend fun followCwpayLogin(client: OkHttpClient, start: HttpUrl, token: String? = null): Boolean {
        var url = start
        repeat(10) { hop ->
            val request = Request.Builder().url(url).header("User-Agent", SchoolHttpClient.USER_AGENT).apply {
                if (hop == 0 && token != null) header("X-Id-Token", token)
            }.build()
            val response = client.read(request)
            val next = response.redirect
            if (next == null) {
                if (response.code >= 500) throw IOException("统一支付平台认证失败（HTTP ${response.code}）")
                return response.code in 200..299 && url.host == CWPAY_HOST && url.encodedPath.startsWith("/xysf/") &&
                    !DORM_LOGIN_PATH.containsMatchIn(url.encodedPath)
            }
            if (!next.isHttps || next.host !in CWPAY_SSO_HOSTS) return false
            url = next
        }
        return false
    }

    private suspend fun postDorm(url: String, data: JSONObject): String {
        val cookies = cookieJar.forSession()
        val client = dormClient.newBuilder().cookieJar(cookies).build()
        try {
            return postDormOnce(client, cookies, url, data)
        } catch (_: AuthExpired) {
            establishCwpaySession(cookies)
        }
        return postDormOnce(client, cookies, url, data)
    }

    private suspend fun postDormOnce(client: OkHttpClient, cookies: CookieJar, url: String, data: JSONObject): String {
        if (cookies.loadForRequest("$CWPAY_ORIGIN/xysf/".toHttpUrl()).isEmpty()) {
            csrfToken = null
            throw AuthExpired("统一支付平台登录已过期，请刷新重试")
        }
        if (csrfToken == null) {
            val raw = sendDormPost(client, "$CWPAY_ORIGIN/xysf/api/Token/Csrf", JSONObject(), null)
            val decoded = if (raw.trimStart().startsWith('"')) {
                try { JSONTokener(raw).nextValue() as? String } catch (_: JSONException) { null }
            } else null
            csrfToken = decoded?.trim()?.takeIf(String::isNotEmpty)
                ?: raw.trim().trim('"').takeIf { it.isNotEmpty() && it.length < 256 && !it.startsWith('<') }
                ?: throw IOException("统一支付平台未返回有效的 CSRF 令牌")
        }
        return sendDormPost(client, url, data, csrfToken)
    }

    private suspend fun sendDormPost(client: OkHttpClient, url: String, data: JSONObject, csrf: String?): String {
        val request = Request.Builder().url(url).post(data.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", SchoolHttpClient.USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Origin", CWPAY_ORIGIN).header("Referer", CWPAY_APP_REFERER)
            .apply { if (csrf != null) header("x-csrfToken", csrf) }.build()
        val response = client.read(request)
        val raw = response.body
        val envelope = raw.jsonObject()
        val model = envelope?.optJSONObject("d") ?: envelope
        if (response.code == 401 || response.code == 403 || response.code in 300..399 ||
            DORM_AUTH_BODY.containsMatchIn(raw) || model?.optString("RetCode") == "N" || model?.optString("code") == "2000"
        ) {
            csrfToken = null
            throw AuthExpired("统一支付平台登录已过期，请刷新重试")
        }
        if (response.code !in 200..299) throw IOException("统一支付平台请求失败（HTTP ${response.code}）")
        return raw
    }

    private suspend fun queryAircon(url: HttpUrl): String {
        var session = airconSession?.takeIf {
            SystemClock.elapsedRealtime() - it.activatedAt < AIRCON_SESSION_TTL && it.cookies.hasSession(url)
        } ?: establishAirconSession()
        var response = readCloudPayment(session.client, url)
        if (response.isAirconAuthError()) {
            session = establishAirconSession()
            response = readCloudPayment(session.client, url)
            if (response.isAirconAuthError()) {
                airconSession = null
                throw AuthExpired(airconError(response.body) ?: "云缴费登录已过期，请刷新重试")
            }
        }
        if (response.code != 200) throw IOException(airconError(response.body) ?: "电控请求失败（HTTP ${response.code}）")
        return response.body
    }

    private suspend fun establishAirconSession(): AirconSession {
        airconSession = null
        val token = obtainIdToken() ?: throw AuthExpired("请先登录教务并勾选“保存密码”，再查询空调电费")
        val start = "https://hub.17wanxiao.com/bsacs/light.action?flag=supwisdomapp_hnkjdxjf&ecardFunc=index&token=${Uri.encode(token)}"
        val bootstrapCookies = bootstrapAirconHttp(start).ifEmpty { bootstrapAirconWebView(start) }
        checkAccount()
        val cookies = CloudPaymentCookies()
        cookies.saveFromResponse(AIRCON_ACTIVATE, bootstrapCookies.mapNotNull {
            Cookie.parse(AIRCON_ACTIVATE, "$it; Path=/CloudPayment; Secure")
        })
        val authenticated = cookies.hasSession(AIRCON_ACTIVATE)
        val client = airconClient.newBuilder().cookieJar(cookies).build()
        val project = readCloudPayment(client, AIRCON_PROJECT, navigation = true)
        checkAirconSessionResponse(project, "selectPayProject")
        if (!cookies.hasSession(AIRCON_ACTIVATE)) throw IOException("云缴费未发放有效会话（selectPayProject）")
        if (!authenticated) {
            val activation = readCloudPayment(client, AIRCON_ACTIVATE)
            checkAirconSessionResponse(activation, "checkRoomCount")
            if (!cookies.hasSession(AIRCON_ACTIVATE)) throw IOException("云缴费会话未激活（checkRoomCount）")
        }
        checkAccount()
        return AirconSession(client, cookies, SystemClock.elapsedRealtime()).also { airconSession = it }
    }

    private suspend fun bootstrapAirconHttp(start: String): List<String> {
        var url = start.toHttpUrl()
        // The legacy bootstrap collects the first Set-Cookie pair per host before transferring CloudPayment cookies.
        val byHost = mutableMapOf<String, MutableMap<String, String>>()
        repeat(8) {
            if (!url.isWanxiaoAuthUrl()) return emptyList()
            val cookies = byHost.getOrPut(url.host) { linkedMapOf() }
            val request = airconRequest(url, navigation = true).apply {
                if (cookies.isNotEmpty()) header("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            }.build()
            val response = try { airconBootstrapClient.read(request, readBody = false) } catch (_: IOException) { return emptyList() }
            for (header in response.setCookies) {
                val pair = header.substringBefore(';')
                val name = pair.substringBefore('=', "").trim()
                val value = pair.substringAfter('=', "").trim()
                if (name.isNotEmpty()) {
                    if (value.isEmpty()) cookies.remove(name) else cookies[name] = value
                }
            }
            if (url.isCloudPaymentUrl() && cookies.keys.any { it in SESSION_COOKIE_NAMES }) {
                return cookies.entries.map { "${it.key}=${it.value}" }
            }
            url = response.redirect ?: return emptyList()
        }
        return emptyList()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun bootstrapAirconWebView(start: String): List<String> = withContext(Dispatchers.Main) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return@withContext emptyList()
        val jar = ProfileStore.getInstance().getOrCreateProfile("haust-cloudpayment-anonymous").cookieManager
        val view = WebView(context)
        try {
            WebViewCompat.setProfile(view, "haust-cloudpayment-anonymous")
            with(view.settings) {
                javaScriptEnabled = true
                domStorageEnabled = true
                blockNetworkImage = true
                userAgentString = AIRCON_UA
            }
            withTimeoutOrNull(18_000L) {
                suspendCancellableCoroutine<List<String>> { continuation ->
                    view.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                            request.isForMainFrame && request.url.toString().toHttpUrlOrNull()?.isWanxiaoAuthUrl() != true

                        override fun onPageFinished(view: WebView, url: String) {
                            if (url.toHttpUrlOrNull()?.isCloudPaymentUrl() != true) return
                            val readCookies = {
                                val pairs = jar.getCookie(AIRCON_ACTIVATE.toString()).orEmpty().split(';').map(String::trim)
                                if (continuation.isActive && pairs.any { it.substringBefore('=') in SESSION_COOKIE_NAMES }) {
                                    continuation.resume(pairs)
                                }
                            }
                            readCookies()
                            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                                if (continuation.isActive) readCookies()
                            }, 250)
                        }
                    }
                    jar.removeAllCookies { if (continuation.isActive) view.loadUrl(start) }
                }
            } ?: emptyList()
        } finally {
            view.stopLoading()
            view.destroy()
            jar.removeAllCookies(null)
        }
    }

    private suspend fun readCloudPayment(client: OkHttpClient, start: HttpUrl, navigation: Boolean = false): HttpReply {
        var url = start
        repeat(6) {
            val response = client.read(airconRequest(url, navigation).build())
            if (response.code !in REDIRECTS) return response
            val next = response.redirect ?: throw IOException("云缴费重定向地址无效")
            if (!next.isCloudPaymentUrl()) {
                if (next.isWanxiaoAuthUrl()) return response.copy(code = 401)
                throw IOException("云缴费重定向地址无效")
            }
            url = next
        }
        throw IOException("云缴费重定向次数过多")
    }

    private fun checkAirconSessionResponse(response: HttpReply, stage: String) {
        if (response.isAirconAuthError()) throw AuthExpired(airconError(response.body) ?: "云缴费登录已过期，请刷新重试")
        if (response.code !in 200..299) throw IOException("云缴费会话建立失败（$stage HTTP ${response.code}）")
    }

    private suspend fun obtainIdToken(): String? {
        val failureAt = lastTokenFailure
        if (failureAt != null && SystemClock.elapsedRealtime() - failureAt < TOKEN_FAILURE_COOLDOWN) return null
        val token = schoolAuth.obtainCasIdToken()
        checkAccount()
        lastTokenFailure = if (token.isNullOrBlank()) SystemClock.elapsedRealtime() else null
        return token?.takeIf(String::isNotBlank)
    }

    private suspend fun checkAccount() {
        currentCoroutineContext().ensureActive()
        if (preferences.settings.first().activeUsername != account) throw CancellationException("教务账号已切换")
    }

    private suspend fun <T> transact(domain: String, stage: String, block: suspend () -> ScrapeResult<T>): ScrapeResult<T> =
        withContext(Dispatchers.IO) {
            try {
                val username = preferences.settings.first().activeUsername
                transaction.withLock {
                    if (preferences.settings.first().activeUsername != username) throw CancellationException("教务账号已切换")
                    if (account != username) {
                        account = username
                        csrfToken = null
                        airconSession = null
                        lastTokenFailure = null
                    }
                    val result = block()
                    checkAccount()
                    result
                }
            } catch (error: AuthExpired) {
                ScrapeResult.AuthExpired(domain, error.detail)
            } catch (error: IOException) {
                ScrapeResult.NetworkOrParseError(stage, error.message ?: "网络请求失败，请重试")
            }
        }

    private class AuthExpired(val detail: String) : Exception()

    private data class AirconSession(val client: OkHttpClient, val cookies: CloudPaymentCookies, val activatedAt: Long)

    private class CloudPaymentCookies : CookieJar {
        private val cookies = mutableListOf<Cookie>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            for (cookie in cookies) {
                this.cookies.removeAll { it.name == cookie.name && it.path == cookie.path && it.domain == cookie.domain }
                if (cookie.value.isNotEmpty() && cookie.expiresAt > System.currentTimeMillis()) this.cookies += cookie
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            cookies.removeAll { it.expiresAt <= System.currentTimeMillis() }
            return cookies.filter { it.matches(url) }.sortedByDescending { it.path.length }
        }

        fun hasSession(url: HttpUrl) = loadForRequest(url).any { it.name in SESSION_COOKIE_NAMES }
    }

    private data class HttpReply(val code: Int, val body: String, val redirect: HttpUrl?, val setCookies: List<String>) {
        fun isAirconAuthError(): Boolean {
            val data = body.jsonObject()
            return code == 401 || code == 403 || AIRCON_TEXT_ERROR.containsMatchIn(body.trim()) ||
                data?.optString("code") == "ERROR" || data?.optString("returncode") == "ERROR"
        }
    }

    private companion object {
        const val CWPAY_HOST = "cwpay.haust.edu.cn"
        const val AIRCON_HOST = "h5cloud.17wanxiao.com"
        const val AIRCON_UA = "Mozilla/5.0 (Linux; Android 15; SM-G9900 Build/V417IR; wv) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Version/4.0 Chrome/110.0.5481.154 Mobile Safari/537.36 SuperApp"
        const val NAVIGATION_ACCEPT = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        const val AIRCON_SESSION_TTL = 20 * 60 * 1000L
        const val TOKEN_FAILURE_COOLDOWN = 10 * 60 * 1000L
        val AIRCON_PROJECT = ("$AIRCON_BASE/bill/selectPayProject.do?txcode=2&interurl=substituted_pay&payProId=4620&amtflag=0&payamt=100" +
            "&payproname=%E7%94%A8%E7%94%B5%E6%94%AF%E5%87%BA&img=https://payicons.59wanmei.com/cloudpayment/images/project/img-nav_2.png" +
            "&subPayProId=&fixamtlist=").toHttpUrl()
        val AIRCON_ACTIVATE = "$AIRCON_BASE/user/checkRoomCount.do?schoolCode=1007".toHttpUrl()
        val CWPAY_SSO_HOSTS = setOf("cas.haust.edu.cn", CWPAY_HOST)
        val REDIRECTS = setOf(301, 302, 303, 307, 308)
        val SESSION_COOKIE_NAMES = setOf("SESSION", "JSESSIONID")
        val JSON_MEDIA_TYPE = "application/json; charset=UTF-8".toMediaType()
        val DORM_LOGIN_PATH = Regex("login\\.aspx", RegexOption.IGNORE_CASE)
        val DORM_AUTH_BODY = Regex("login\\.aspx|统一身份认证|window\\.location\\.href|Object moved", RegexOption.IGNORE_CASE)
        val HTML_TAG = Regex("<[^>]+>")
        val AIRCON_ID = Regex("[a-z0-9-]{1,100}", RegexOption.IGNORE_CASE)
        val AIRCON_TEXT_ERROR = Regex("""^RspBaseVO\s*\[\s*code\s*=\s*ERROR\b""", RegexOption.IGNORE_CASE)
        val AIRCON_TEXT_MESSAGE = Regex("""^RspBaseVO\s*\[[\s\S]*?[,\[]\s*msg\s*=\s*([^\r\n]{1,160}?)(?=,\s*subCode\s*=|\]\s*$)""")

        fun dormRoomFields(area: String, building: String, room: String) = JSONObject().put("areaid", area)
            .put("buildid", building).put("roomid", room).put("IsLxr", false).put("IsDefault", false).put("IsFirst", false)

        fun airconEndpoint(path: String) = "$AIRCON_BASE/user/$path".toHttpUrl().newBuilder()
            .addQueryParameter("payProId", "4620").addQueryParameter("schoolcode", "1007").addQueryParameter("businesstype", "2")

        fun airconRequest(url: HttpUrl, navigation: Boolean) = Request.Builder().url(url)
            .header("User-Agent", AIRCON_UA).header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("Accept", if (navigation) NAVIGATION_ACCEPT else "application/json, text/javascript, */*; q=0.01")
            .apply {
                if (!navigation) header("Referer", AIRCON_PROJECT.toString()).header("X-Requested-With", "XMLHttpRequest")
            }

        fun HttpUrl.isCloudPaymentUrl() = isHttps && host == AIRCON_HOST && port == 18443 &&
            username.isEmpty() && password.isEmpty() && encodedPath.startsWith("/CloudPayment/")

        fun HttpUrl.isWanxiaoAuthUrl() = isHttps && username.isEmpty() && password.isEmpty() && when (host) {
            "hub.17wanxiao.com", "open.17wanxiao.com" -> true
            AIRCON_HOST -> port == 18443
            else -> false
        }

        fun String.jsonObject(): JSONObject? = try { JSONObject(this) } catch (_: JSONException) { null }

        fun airconError(raw: String): String? {
            val model = raw.jsonObject() ?: return AIRCON_TEXT_MESSAGE.find(raw.trim())?.groupValues?.get(1)?.trim()
            return sequenceOf("subMsg", "returnmsg", "msg").map { model.optString(it).trim() }
                .firstOrNull(String::isNotEmpty)?.take(160)
        }

        fun OptionParseResult.toResult(domain: String): ScrapeResult<List<DormOption>> = when (this) {
            is OptionParseResult.Ok -> if (options.isEmpty()) ScrapeResult.TrustedEmpty(System.currentTimeMillis(), "暂无可选房间")
                else ScrapeResult.TrustedData(options, System.currentTimeMillis())
            is OptionParseResult.AuthRequired -> ScrapeResult.AuthExpired(domain, message)
            is OptionParseResult.Failure -> ScrapeResult.NetworkOrParseError("宿舍房间列表", message)
        }

        suspend fun OkHttpClient.read(request: Request, readBody: Boolean = true): HttpReply =
            suspendCancellableCoroutine { continuation ->
                val call = newCall(request)
                continuation.invokeOnCancellation { call.cancel() }
                continuation.resumeWith(runCatching {
                    call.execute().use { response ->
                        HttpReply(
                            response.code,
                            if (readBody) response.body?.string().orEmpty() else "",
                            if (response.code in REDIRECTS) response.header("Location")?.let(request.url::resolve) else null,
                            response.headers("Set-Cookie"),
                        )
                    }
                })
            }
    }
}
