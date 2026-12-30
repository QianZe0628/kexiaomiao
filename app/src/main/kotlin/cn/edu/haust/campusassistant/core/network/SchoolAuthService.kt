package cn.edu.haust.campusassistant.core.network

import android.content.Context
import android.os.SystemClock
import androidx.room.withTransaction
import cn.edu.haust.campusassistant.BuildConfig
import cn.edu.haust.campusassistant.core.database.AppPreferencesDataStore
import cn.edu.haust.campusassistant.core.database.KeXiaoMiaoDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

sealed interface SchoolLoginOutcome {
    data class Success(val username: String, val viaSilentAutoLogin: Boolean) : SchoolLoginOutcome
    data class NeedsInteractiveAuth(
        val startUrl: String,
        val reason: String,
        val idToken: String? = null,
        internal val savedCredentials: SavedCredentials? = null,
    ) : SchoolLoginOutcome {
        override fun toString(): String = "NeedsInteractiveAuth(reason=$reason)"
    }
    data class InvalidCredentials(val message: String) : SchoolLoginOutcome
    data class AccountLocked(val message: String) : SchoolLoginOutcome
    data class NetworkError(val message: String) : SchoolLoginOutcome
}

@Singleton
class SchoolAuthService @Inject constructor(
    @ApplicationContext context: Context,
    private val httpClient: SchoolHttpClient,
    private val credentialsStore: CredentialsStore,
    private val cookieJar: SyncedCookieJar,
    private val router: WebVpnRouter,
    private val database: KeXiaoMiaoDatabase,
    private val preferences: AppPreferencesDataStore,
    private val okHttpClient: OkHttpClient,
) {
    private val guardPrefs = context.applicationContext.getSharedPreferences("haust_school_auth_guard_v1", Context.MODE_PRIVATE)
    private val loginMutex = Mutex()
    private val tokenMutex = Mutex()
    private val identityMutex = Mutex()
    private val identityGeneration = AtomicLong()

    @Volatile
    private var lastSilentAttemptElapsedMs: Long = 0L

    @Volatile
    private var lastSilentSucceeded: Boolean = false

    @Volatile
    private var consecutiveInvalidCount: Int = 0

    init {
        val lastVersion = guardPrefs.getInt(KEY_LAST_VERSION_CODE, -1)
        if (lastVersion != BuildConfig.VERSION_CODE) {
            guardPrefs.edit()
                .putInt(KEY_LAST_VERSION_CODE, BuildConfig.VERSION_CODE)
                .remove(KEY_LOCKOUT_UNTIL_MS)
                .apply()
            lastSilentAttemptElapsedMs = 0L
            consecutiveInvalidCount = 0
        }
    }

    private fun remainingLockoutSec(): Long {
        val until = guardPrefs.getLong(KEY_LOCKOUT_UNTIL_MS, 0L)
        val remainMs = until - System.currentTimeMillis()
        return if (remainMs > 0L) (remainMs + 999L) / 1000L else 0L
    }

    private fun triggerLockoutFuse() {
        guardPrefs.edit().putLong(KEY_LOCKOUT_UNTIL_MS, System.currentTimeMillis() + LOCKOUT_FUSE_MS).apply()
    }

    private fun clearAuthGuard() {
        consecutiveInvalidCount = 0
        lastSilentAttemptElapsedMs = 0L
        guardPrefs.edit().remove(KEY_LOCKOUT_UNTIL_MS).apply()
    }

    internal fun markInteractiveAuthSucceeded() {
        consecutiveInvalidCount = 0
        lastSilentAttemptElapsedMs = 0L
        lastSilentSucceeded = true
        guardPrefs.edit().remove(KEY_LOCKOUT_UNTIL_MS).apply()
    }

    private fun loadValidIdToken(username: String): String? {
        val now = System.currentTimeMillis()
        val existing = cachedIdToken
        if (!existing.isNullOrBlank() &&
            cachedIdTokenUsername == username &&
            now - cachedIdTokenAtMs < ID_TOKEN_CACHE_TTL_MS
        ) {
            return existing
        }
        val persisted = runCatching { credentialsStore.readCasIdToken() }.getOrNull() ?: return null
        if (persisted.username == username && now - persisted.savedAtMs in 0 until ID_TOKEN_CACHE_TTL_MS) {
            cachedIdToken = persisted.token
            cachedIdTokenUsername = persisted.username
            cachedIdTokenAtMs = persisted.savedAtMs
            return persisted.token
        }
        return null
    }

    private fun saveIdToken(username: String, token: String) {
        val now = System.currentTimeMillis()
        cachedIdToken = token
        cachedIdTokenUsername = username
        cachedIdTokenAtMs = now
        runCatching { credentialsStore.writeCasIdToken(username, token, now) }
    }

    private fun clearCachedIdToken() {
        cachedIdToken = null
        cachedIdTokenUsername = null
        cachedIdTokenAtMs = 0L
        runCatching { credentialsStore.clearCasIdToken() }
    }

    @Volatile
    private var activeLogin: Job? = null

    @Volatile
    private var cachedIdToken: String? = null

    @Volatile
    private var cachedIdTokenUsername: String? = null

    @Volatile
    private var cachedIdTokenAtMs: Long = 0L

    /**
     * Obtain a CAS X-Id-Token for direct campus services (idle-classroom, aircon electricity, etc.),
     * reusing remembered school credentials with 6-hour in-memory caching, serialized via tokenMutex
     * and protected by the same anti-lockout fuse as interactive/silent logins.
     */
    suspend fun obtainCasIdToken(forceRefresh: Boolean = false): String? = withContext(Dispatchers.IO) {
        if (remainingLockoutSec() > 0L) return@withContext null
        val saved = runCatching { credentialsStore.readSchool() }.getOrNull() ?: return@withContext null
        val savedUsername = saved.username.trim()
        if (!forceRefresh) {
            loadValidIdToken(savedUsername)?.let { return@withContext it }
        }
        tokenMutex.withLock {
            if (remainingLockoutSec() > 0L) return@withLock null
            if (!forceRefresh) {
                loadValidIdToken(savedUsername)?.let { return@withLock it }
            }
            val mode = runCatching { RouteMode.valueOf(preferences.settings.first().routeMode) }
                .getOrDefault(RouteMode.AUTO)
            val keyOutcome = httpClient.fetchWithAutoRoute(CampusService.CAS, PUBLIC_KEY_PATH, mode = mode)
            val keySuccess = keyOutcome as? HttpOutcome.Success ?: return@withLock null
            val route = when (keySuccess.finalUrl.toHttpUrlOrNull()?.host) {
                CampusService.CAS.directHost -> RouteMode.DIRECT
                CampusService.CAS.webVpnHost -> RouteMode.WEBVPN
                else -> mode
            }
            val encrypted = runCatching { encryptCasPassword(keySuccess.body, saved.password) }.getOrNull() ?: return@withLock null
            val authClient = okHttpClient.newBuilder()
                .cookieJar(cookieJar.forSession())
                .followRedirects(false)
                .retryOnConnectionFailure(false)
                .build()
            val form = FormBody.Builder()
                .add("username", savedUsername)
                .add("password", encrypted)
                .add("appId", "com.lantu.MobileCampus.haust")
                .add("geo", "")
                .add("deviceId", preferences.getOrCreateCasDeviceId())
                .add("osType", "android")
                .add("clientId", "")
                .build()
            val passwordUrl = router.resolveUrl(CampusService.CAS, PASSWORD_LOGIN_PATH, route).toHttpUrl()
            val resp = runCatching {
                authClient.request(passwordUrl) {
                    header("Accept", "application/json")
                    post(form)
                }
            }.getOrNull() ?: return@withLock null
            val payload = parseTokenResponse(resp.body)
            val data = payload?.get("data") as? JsonObject
            val token = data?.string("idToken") ?: payload?.string("idToken")
            if (resp.code in 200..299 && !token.isNullOrBlank()) {
                saveIdToken(savedUsername, token)
                clearAuthGuard()
                token
            } else {
                val errorFields = listOfNotNull(payload, data).flatMap { json ->
                    listOfNotNull(json.string("message"), json.string("msg"), json.string("error"), json.string("code"))
                }
                val msg = if (payload == null) resp.body else errorFields.joinToString(" ")
                when (classifyAuthError(msg, casLoginUrl(route), resp.code)) {
                    is SchoolLoginOutcome.AccountLocked,
                    is SchoolLoginOutcome.InvalidCredentials -> triggerLockoutFuse()
                    else -> Unit
                }
                null
            }
        }
    }

    suspend fun loginWithPassword(
        username: String,
        password: String,
        rememberPassword: Boolean = true,
        silent: Boolean = false,
    ): SchoolLoginOutcome = runLogin {
        authenticate(username.trim(), password, rememberPassword, silent)
    }

    suspend fun trySilentAutoLogin(force: Boolean = false, preferWebVpn: Boolean = false): SchoolLoginOutcome? = runLogin {
        val lockoutSec = remainingLockoutSec()
        if (lockoutSec > 0L) {
            return@runLogin SchoolLoginOutcome.AccountLocked("防锁号保护生效中，请 $lockoutSec 秒后再试或手动登录")
        }
        val elapsed = SystemClock.elapsedRealtime()
        val cooldownMs = if (lastSilentSucceeded) SILENT_SUCCESS_COOLDOWN_MS else SILENT_COOLDOWN_MS
        if (!force && lastSilentAttemptElapsedMs > 0L && elapsed - lastSilentAttemptElapsedMs < cooldownMs) {
            return@runLogin null
        }
        val saved = try {
            credentialsStore.readSchool()
        } catch (_: GeneralSecurityException) {
            return@runLogin SchoolLoginOutcome.NetworkError("无法读取记住的教务凭据，请重试")
        } ?: return@runLogin null
        lastSilentAttemptElapsedMs = elapsed
        val username = saved.username.trim()
        val outcome = authenticate(username, saved.password, rememberPassword = true, silent = true, preferWebVpn = preferWebVpn)
        lastSilentSucceeded = outcome is SchoolLoginOutcome.Success
        when (outcome) {
            is SchoolLoginOutcome.NeedsInteractiveAuth ->
                outcome.copy(savedCredentials = SavedCredentials(username, saved.password))
            else -> outcome
        }
    }

    suspend fun logoutAndSwitchIdentity(clearRememberedCredentials: Boolean) = identityMutex.withLock {
        withContext(NonCancellable + Dispatchers.IO) {
            identityGeneration.incrementAndGet()
            httpClient.cancelAllInFlight()
            activeLogin?.cancelAndJoin()
            clearIdentity(clearRememberedCredentials)
        }
    }

    private suspend fun <T : SchoolLoginOutcome?> runLogin(block: suspend () -> T): T =
        coroutineScope {
            val generation = identityGeneration.get()
            loginMutex.withLock {
                identityMutex.withLock {
                    if (generation != identityGeneration.get()) {
                        throw CancellationException("School identity changed")
                    }
                    activeLogin = coroutineContext.job
                }
                try {
                    withContext(Dispatchers.IO) { block() }
                } finally {
                    activeLogin = null
                }
            }
        }

    private suspend fun clearIdentity(clearRememberedCredentials: Boolean) {
        clearCachedIdToken()
        lastSilentSucceeded = false
        clearAuthGuard()
        cookieJar.clearDomainCookies("haust.edu.cn")
        cookieJar.clearDomainCookies("h5cloud.17wanxiao.com")
        database.withTransaction {
            database.courseDao().clearAll()
            database.gradeDao().clearAll()
            database.examDao().clearAll()
            database.accountMetaDao().clearAll()
        }
        preferences.setActiveUsername("")
        if (clearRememberedCredentials) credentialsStore.clearSchool()
    }

    private suspend fun authenticate(
        username: String,
        password: String,
        rememberPassword: Boolean,
        silent: Boolean,
        preferWebVpn: Boolean = false,
    ): SchoolLoginOutcome {
        if (username.isEmpty() || password.isEmpty()) {
            return SchoolLoginOutcome.InvalidCredentials("请输入教务账号和密码")
        }
        try {
            val settings = preferences.settings.first()
            if (settings.activeUsername.isNotEmpty() && settings.activeUsername != username) {
                if (silent) return SchoolLoginOutcome.InvalidCredentials("记住的账号与当前教务账号不一致")
                withContext(NonCancellable) {
                    httpClient.cancelAllInFlight()
                    clearIdentity(clearRememberedCredentials = false)
                }
            }

            currentCoroutineContext().ensureActive()
            val mode = RouteMode.valueOf(settings.routeMode)
            val targetEamsMode = if (preferWebVpn || mode != RouteMode.DIRECT) RouteMode.WEBVPN else RouteMode.DIRECT
            val home = eamsHome(targetEamsMode)
            val authClient = okHttpClient.newBuilder()
                .cookieJar(cookieJar.forSession())
                .followRedirects(false)
                .retryOnConnectionFailure(false)
                .build()

            // For silent re-login, try redeeming the cached (or persisted) CAS idToken first so we can
            // refresh expired EAMS/WebVPN cookies without resubmitting the password.
            val existingToken = if (silent) loadValidIdToken(username) else null
            if (!existingToken.isNullOrBlank()) {
                if (discoverAndRedeemCasTicket(authClient, home, existingToken) == null) {
                    currentCoroutineContext().ensureActive()
                    cookieJar.flush()
                    clearAuthGuard()
                    return SchoolLoginOutcome.Success(username, viaSilentAutoLogin = true)
                }
                clearCachedIdToken()
            }

            val key = when (val result = httpClient.fetchWithAutoRoute(CampusService.CAS, PUBLIC_KEY_PATH, mode = mode)) {
                is HttpOutcome.Success -> result
                is HttpOutcome.AuthRequired -> return interactiveForRedirect(result.loginUrl.toHttpUrlOrNull(), mode)
                is HttpOutcome.NetworkError -> return classifyAuthError("", casLoginUrl(mode), result.statusCode)
            }
            val keyUrl = key.finalUrl.toHttpUrlOrNull()
            val route = when (keyUrl?.host) {
                CampusService.CAS.directHost -> RouteMode.DIRECT
                CampusService.CAS.webVpnHost -> RouteMode.WEBVPN
                else -> mode
            }
            val loginUrl = casLoginUrl(route)
            val expectedKeyUrl = router.resolveUrl(CampusService.CAS, PUBLIC_KEY_PATH, route).toHttpUrl()
            if (keyUrl != expectedKeyUrl) {
                return interactiveForRedirect(keyUrl, route)
            }
            val encryptedPassword = try {
                encryptCasPassword(key.body, password)
            } catch (_: IllegalArgumentException) {
                return classifyAuthError(key.body, loginUrl, interactiveFallback = true)
            } catch (_: GeneralSecurityException) {
                return classifyAuthError(key.body, loginUrl, interactiveFallback = true)
            }

            // The token API reports failures in its response body, including on non-2xx responses.
            val form = FormBody.Builder()
                .add("username", username)
                .add("password", encryptedPassword)
                .add("appId", "com.lantu.MobileCampus.haust")
                .add("geo", "")
                .add("deviceId", preferences.getOrCreateCasDeviceId())
                .add("osType", "android")
                .add("clientId", "")
                .build()
            val passwordUrl = router.resolveUrl(CampusService.CAS, PASSWORD_LOGIN_PATH, route).toHttpUrl()
            val response = authClient.request(passwordUrl) {
                header("Accept", "application/json")
                post(form)
            }
            response.redirectTo?.let { return interactiveForRedirect(it, route) }
            val payload = parseTokenResponse(response.body)
            val data = payload?.get("data") as? JsonObject
            val idToken = data?.string("idToken") ?: payload?.string("idToken")
            if (response.code !in 200..299 || idToken.isNullOrEmpty() || idToken.any { it !in '!'..'~' }) {
                val errorFields = listOfNotNull(payload, data).flatMap { json ->
                    listOfNotNull(json.string("message"), json.string("msg"), json.string("error"), json.string("code"))
                }
                val message = if (payload == null) response.body else errorFields.joinToString(" ")
                val classified = classifyAuthError(message, loginUrl, response.code, interactiveFallback = true)
                when (classified) {
                    is SchoolLoginOutcome.AccountLocked -> triggerLockoutFuse()
                    is SchoolLoginOutcome.InvalidCredentials -> {
                        consecutiveInvalidCount++
                        if (silent || consecutiveInvalidCount >= 2) triggerLockoutFuse()
                    }
                    else -> Unit
                }
                return classified
            }

            saveIdToken(username, idToken)

            // Follow EAMS gateway redirects to discover the genuine whitelisted CAS login URL,
            // then redeem the one-time ticket using X-Id-Token only on the CAS host.
            discoverAndRedeemCasTicket(authClient, home, idToken)?.let {
                cookieJar.flush()
                return it
            }

            currentCoroutineContext().ensureActive()
            cookieJar.flush()
            clearAuthGuard()
            if (rememberPassword) credentialsStore.writeSchool(username, password)
            else credentialsStore.clearSchool()
            preferences.setSchoolLogin(username, rememberPassword)
            return SchoolLoginOutcome.Success(username, viaSilentAutoLogin = silent)
        } catch (_: IOException) {
            return SchoolLoginOutcome.NetworkError("无法连接统一身份认证或保存登录状态，请重试")
        } catch (_: GeneralSecurityException) {
            return SchoolLoginOutcome.NetworkError("无法保存教务凭据，请重试")
        }
    }

    private suspend fun discoverAndRedeemCasTicket(
        client: OkHttpClient,
        home: HttpUrl,
        idToken: String,
    ): SchoolLoginOutcome? {
        fun continueInWebView(reason: String) = SchoolLoginOutcome.NeedsInteractiveAuth(home.toString(), reason, idToken)
        var url = home
        // Allow up to 2 distinct CAS ticket redemptions (e.g., WebVPN gateway CAS + EAMS CAS)
        // while preventing redirect loops on the same host/service pair.
        val redeemedCasKeys = mutableSetOf<String>()
        val bridgedSteps = mutableSetOf<String>()
        repeat(20) {
            val isCasHost = url.isHttps &&
                (url.host == CampusService.CAS.directHost || url.host == CampusService.CAS.webVpnHost)
            val isCasLogin = isCasHost && url.port == 443 && isCasLoginPath(url.encodedPath)
            val casKey = if (isCasLogin) "${url.host}|${url.queryParameter("service").orEmpty()}" else ""
            val shouldRedeem = isCasLogin && redeemedCasKeys.size < MAX_CAS_REDEMPTIONS && redeemedCasKeys.add(casKey)
            val response = if (shouldRedeem) {
                client.request(url) { header("X-Id-Token", idToken) }
            } else {
                client.request(url)
            }
            if (isCasLogin && response.redirectTo == null) {
                return continueInWebView("正在自动认证统一身份…")
            }
            val next = response.redirectTo
            if (next == null) {
                if (response.code in 200..299 && url.isEamsUrl(home) &&
                    eamsAccountNav.containsMatchIn(response.body) &&
                    !SchoolHttpClient.isAuthRedirect(url.toString(), response.body)
                ) {
                    return null
                }
                // Bridge 200 HTML landing pages (e.g., EAMS /eams/loginExt.action or WebVPN portal)
                // directly to the next CAS SSO hop so OkHttp can finish dual-CAS silent relogin.
                if (response.code in 200..299) {
                    val bridged = resolveLandingBridgeUrl(url, home, response.body)
                    if (bridged != null && router.isAllowedAuthUrl(bridged.toString()) &&
                        bridgedSteps.add("${url.host}${url.encodedPath}->${bridged.host}${bridged.encodedPath}")
                    ) {
                        url = bridged
                        return@repeat
                    }
                }
                return continueInWebView(if (url.host in webVpnHosts) "正在通过校园网关安全校验…" else "正在进入教务系统…")
            }
            if (!router.isAllowedAuthUrl(next.toString())) {
                return continueInWebView("正在进入教务系统…")
            }
            url = next
        }
        return continueInWebView("正在进入教务系统…")
    }

    private fun resolveLandingBridgeUrl(current: HttpUrl, home: HttpUrl, body: String): HttpUrl? {
        // 1. After WebVPN gateway CAS succeeds, some sessions land on vpn.haust.edu.cn/portal/*.html.
        //    Jump directly to EAMS home so the EAMS session can be established.
        if (current.host in webVpnHosts && current.host != CampusService.CAS.webVpnHost &&
            !SchoolHttpClient.isAuthRedirect(current.toString(), body)
        ) {
            return home
        }
        // 2. EAMS /eams/loginExt.action (or login.action) returns 200 HTML with an SSO button/link.
        if (current.isEamsUrl(home) && isEamsLandingPath(current.encodedPath)) {
            val casMatch = casLinkInHtml.find(body)?.groupValues?.getOrNull(1)
            val resolvedFromHtml = casMatch?.let { raw ->
                val cleaned = raw.replace("&amp;", "&").trim()
                current.resolve(cleaned)
            }
            if (resolvedFromHtml != null && router.isAllowedAuthUrl(resolvedFromHtml.toString())) {
                return resolvedFromHtml
            }
            return "https://${current.host}$EAMS_SSO_LOGIN_PATH".toHttpUrlOrNull()
        }
        return null
    }

    private fun eamsHome(mode: RouteMode): HttpUrl =
        router.resolveUrl(CampusService.EAMS, EAMS_HOME_PATH, mode).toHttpUrl()

    private fun casLoginUrl(mode: RouteMode): String =
        eamsHome(if (mode == RouteMode.DIRECT) RouteMode.DIRECT else RouteMode.WEBVPN).toString()

    private fun interactiveForRedirect(location: HttpUrl?, mode: RouteMode): SchoolLoginOutcome {
        val target = eamsHome(if (mode == RouteMode.DIRECT) RouteMode.DIRECT else RouteMode.WEBVPN).toString()
        val needsVpn = location?.host in webVpnHosts
        return if (needsVpn) {
            SchoolLoginOutcome.NeedsInteractiveAuth(target, "请完成 WebVPN 登录验证")
        } else {
            SchoolLoginOutcome.NeedsInteractiveAuth(target, "请在统一身份认证页面继续登录")
        }
    }

    private companion object {
        const val PUBLIC_KEY_PATH = "/cas/jwt/publicKey"
        const val PASSWORD_LOGIN_PATH = "/token/password/passwordLogin"
        const val EAMS_HOME_PATH = "/eams/homeExt.action"
        const val EAMS_SSO_LOGIN_PATH = "/eams/sso/login.action"
        const val KEY_LOCKOUT_UNTIL_MS = "lockout_until_ms"
        const val KEY_LAST_VERSION_CODE = "last_version_code"
        const val LOCKOUT_FUSE_MS = 5L * 60L * 1000L
        const val SILENT_COOLDOWN_MS = 60_000L
        const val SILENT_SUCCESS_COOLDOWN_MS = 15_000L
        const val ID_TOKEN_CACHE_TTL_MS = 6L * 3600_000L
        const val MAX_CAS_REDEMPTIONS = 3
        val casLinkInHtml = Regex(
            """(?:href|location\.href)\s*=\s*["'](https://cas(?:-haust-edu-cn-s)?\.haust\.edu\.cn/(?:cas|authserver)/login[^"']*|/eams/(?:sso/login|casLogin|ssoLogin)[^"']*)["']""",
            RegexOption.IGNORE_CASE,
        )
        val webVpnHosts = setOf("vpn.haust.edu.cn", "webvpn.haust.edu.cn", CampusService.CAS.webVpnHost)
    }
}

private class AuthResponse(val code: Int, val body: String, val redirectTo: HttpUrl?)

private suspend fun OkHttpClient.request(
    url: HttpUrl,
    configure: Request.Builder.() -> Unit = {},
): AuthResponse = suspendCancellableCoroutine { continuation ->
    val request = Request.Builder().url(url)
        .header("User-Agent", SchoolHttpClient.USER_AGENT)
        .apply(configure)
        .build()
    val call = newCall(request)
    continuation.invokeOnCancellation { call.cancel() }
    continuation.resumeWith(runCatching {
        call.execute().use { response ->
            val redirectTo = if (response.isRedirect) response.header("Location")?.let(url::resolve) else null
            AuthResponse(response.code, response.body?.string().orEmpty(), redirectTo)
        }
    })
}

private fun HttpUrl.isEamsUrl(home: HttpUrl): Boolean =
    isHttps && host == home.host && port == home.port && username.isEmpty() && password.isEmpty() &&
        encodedPath.startsWith("/eams/")

private fun parseTokenResponse(body: String): JsonObject? = try {
    Json.parseToJsonElement(body) as? JsonObject
} catch (_: SerializationException) {
    null
}

private fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

internal fun encryptCasPassword(publicKeyPemOrBase64: String, password: String): String {
    val base64Key = publicKeyPemOrBase64
        .removePrefix("\uFEFF")
        .replace("-----BEGIN PUBLIC KEY-----", "")
        .replace("-----END PUBLIC KEY-----", "")
        .filterNot(Char::isWhitespace)
    val keyBytes = Base64.getDecoder().decode(base64Key)
    val publicKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
    val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
    cipher.init(Cipher.ENCRYPT_MODE, publicKey)
    return "__RSA__" + Base64.getEncoder().encodeToString(cipher.doFinal(password.toByteArray(Charsets.UTF_8)))
}

internal fun classifyAuthError(
    text: String,
    startUrl: String,
    statusCode: Int? = null,
    interactiveFallback: Boolean = false,
): SchoolLoginOutcome {
    val compact = text.replace(authWhitespace, "")
    return when {
        lockedError.containsMatchIn(compact) ->
            SchoolLoginOutcome.AccountLocked("教务账号已被锁定或冻结")
        credentialsError.containsMatchIn(compact) ->
            SchoolLoginOutcome.InvalidCredentials("教务账号或密码错误")
        statusCode == 429 || rateLimitError.containsMatchIn(compact) ->
            SchoolLoginOutcome.NetworkError("登录请求过于频繁，请稍后再试")
        statusCode == 408 || (statusCode != null && statusCode >= 500) || networkError.containsMatchIn(compact) ->
            SchoolLoginOutcome.NetworkError("无法连接统一身份认证，请检查网络后重试")
        interactiveError.containsMatchIn(compact) ->
            SchoolLoginOutcome.NeedsInteractiveAuth(startUrl, "请完成验证码、滑块或短信验证")
        interactiveFallback ->
            SchoolLoginOutcome.NeedsInteractiveAuth(startUrl, "请在统一身份认证页面继续登录")
        else -> SchoolLoginOutcome.NetworkError("无法连接统一身份认证，请检查网络后重试")
    }
}

internal fun isCasLoginPath(encodedPath: String): Boolean {
    val clean = encodedPath.substringBefore(';').trimEnd('/')
    return clean.equals("/cas/login", ignoreCase = true) ||
        clean.equals("/authserver/login", ignoreCase = true)
}

internal fun isEamsLandingPath(encodedPath: String): Boolean {
    val clean = encodedPath.substringBefore(';').trimEnd('/')
    return eamsLandingPathRegex.matches(clean)
}

private val eamsLandingPathRegex = Regex("^/eams/(?:loginExt|login)(?:\\.action)?$", RegexOption.IGNORE_CASE)

internal val eamsAccountNav = Regex("退出|安全退出|注销|个人信息|课表查询|我的课表|考试安排|成绩查询|我的成绩|我的课程|选课|学籍|评教|教学周|学生主页|stdDetail|courseTable|homeExt")

private val authWhitespace = Regex("\\s+")
private val lockedError = Regex(
    "(?:账号|账户|用户)(?:已被|已经被|已|被)?锁(?:定|住)|(?:账号|账户)(?:已)?被冻结|account[_-]?(?:is)?[_-]?locked",
    RegexOption.IGNORE_CASE,
)
private val credentialsError = Regex(
    "(?:用户名|学号|账号|账户|手机号)(?:或|/|和)密码(?:错误|不正确|有误|不匹配)|" +
        "密码(?:输入)?(?:错误|不正确|有误)|(?:账号|账户|用户|手机号)(?:不存在|未注册)|" +
        "(?:无效|错误)的凭据|invalid[_-]?credentials|bad[_-]?credentials|incorrect[_-]?password",
    RegexOption.IGNORE_CASE,
)
private val rateLimitError = Regex(
    "(?:操作|请求|发送|验证)(?:过于|太)?频繁|发送次数(?:过多|已达上限)|请勿频繁操作|请稍后再试|" +
        "too[_-]?many[_-]?requests|rate[_-]?limit",
    RegexOption.IGNORE_CASE,
)
private val networkError = Regex(
    "网络(?:连接失败|错误|异常)|无法访问此网站|网页无法打开|短信发送失败|" +
        "(?:登录|认证|会话|请求)(?:已)?(?:超时|过期)|network[_-]?error|timed?[_-]?out",
    RegexOption.IGNORE_CASE,
)
private val interactiveError = Regex(
    "验证码|滑块|拼图验证|请(?:完成|进行)(?:安全|人机|身份)验证|点击下方按钮进行验证|风控|风险验证|" +
        "captcha|slider|sms[_-]?(?:code|required|verification)|risk[_-]?control",
    RegexOption.IGNORE_CASE,
)
