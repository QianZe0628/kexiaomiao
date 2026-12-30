package cn.edu.haust.campusassistant.core.network

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

sealed interface HttpOutcome {
    data class Success(val body: String, val finalUrl: String, val statusCode: Int, val headers: Headers) : HttpOutcome
    data class AuthRequired(val loginUrl: String, val statusCode: Int) : HttpOutcome
    data class NetworkError(val cause: IOException, val statusCode: Int? = null, val finalUrl: String? = null) : HttpOutcome
}

@Singleton
class SchoolHttpClient(
    private val client: OkHttpClient,
    private val cookieJar: SyncedCookieJar,
    private val router: WebVpnRouter,
) {
    private data class Session(val generation: Long, val cookies: CookieJar)

    private val lock = Any()
    private val inFlight = mutableSetOf<Call>()
    private val preferredRoutes = mutableMapOf<CampusService, RouteMode>()
    private var generation = 0L

    suspend fun getText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        followRedirects: Boolean = true,
    ): HttpOutcome = execute(newRequest(url, headers).build(), newSession(), followRedirects)

    suspend fun postForm(
        url: String,
        formFields: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
    ): HttpOutcome {
        val session = newSession()
        val body = FormBody.Builder().apply { formFields.forEach { (name, value) -> add(name, value) } }.build()
        return execute(newRequest(url, headers).post(body).build(), session)
    }

    suspend fun fetchWithAutoRoute(
        service: CampusService,
        path: String,
        headers: Map<String, String> = emptyMap(),
        mode: RouteMode = RouteMode.AUTO,
    ): HttpOutcome {
        val defaultAutoRoute = when (service) {
            CampusService.EAMS, CampusService.PORTAL -> RouteMode.WEBVPN
            CampusService.CAS, CampusService.JWC -> RouteMode.DIRECT
        }
        val (session, firstRoute) = synchronized(lock) {
            newSession() to if (mode == RouteMode.AUTO) preferredRoutes[service] ?: defaultAutoRoute else mode
        }

        suspend fun fetch(route: RouteMode): HttpOutcome {
            val request = newRequest(router.resolveUrl(service, path, route), headers).build()
            val result = execute(request, session, fastConnect = mode == RouteMode.AUTO && route == RouteMode.DIRECT)
            synchronized(lock) {
                checkSession(session)
                if (mode == RouteMode.AUTO && result is HttpOutcome.Success) preferredRoutes[service] = route
            }
            return result
        }

        val first = fetch(firstRoute)
        if (mode != RouteMode.AUTO || first !is HttpOutcome.NetworkError || !isUnreachable(first.cause)) return first
        val alternateRoute = if (firstRoute == RouteMode.DIRECT) RouteMode.WEBVPN else RouteMode.DIRECT
        val alternate = fetch(alternateRoute)
        if (alternate is HttpOutcome.NetworkError && alternate.cause !== first.cause) {
            alternate.cause.addSuppressed(first.cause)
        }
        return alternate
    }

    fun lastWorkingRoute(service: CampusService): RouteMode? = synchronized(lock) {
        preferredRoutes[service]
    }

    fun cancelAllInFlight() = synchronized(lock) {
        generation++
        cookieJar.invalidateSessions()
        preferredRoutes.clear()
        inFlight.forEach(Call::cancel)
    }

    private fun newSession(): Session = synchronized(lock) { Session(generation, cookieJar.forSession()) }

    private fun checkSession(session: Session) {
        if (session.generation != generation) throw CancellationException("School HTTP session changed")
    }

    private fun newRequest(url: String, headers: Map<String, String>): Request.Builder =
        Request.Builder().url(url).apply {
            headers.forEach { (name, value) -> header(name, value) }
            header("User-Agent", USER_AGENT)
        }

    private suspend fun execute(
        request: Request,
        session: Session,
        followRedirects: Boolean = true,
        fastConnect: Boolean = false,
    ): HttpOutcome = withContext(Dispatchers.IO) {
        val requestClient = client.newBuilder().cookieJar(session.cookies)
            .followRedirects(followRedirects).apply {
                if (fastConnect) connectTimeout(2, TimeUnit.SECONDS)
            }.build()

        val call = synchronized(lock) {
            checkSession(session)
            requestClient.newCall(request).also { inFlight += it }
        }
        try {
            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { call.cancel() }
                continuation.resumeWith(runCatching {
                    val outcome = try {
                        call.execute().use { it.toOutcome(followRedirects) }
                    } catch (error: IOException) {
                        HttpOutcome.NetworkError(error)
                    }
                    synchronized(lock) { checkSession(session) }
                    outcome
                })
            }
        } finally {
            synchronized(lock) { inFlight -= call }
        }
    }

    private fun Response.toOutcome(followRedirects: Boolean): HttpOutcome {
        val url = request.url.toString()
        val location = if (isRedirect) header("Location")?.let(request.url::resolve) else null
        if (location != null && isAuthRedirect(location.toString(), "")) {
            return HttpOutcome.AuthRequired(location.toString(), code)
        }
        if (isAuthRedirect(url, "") || (code == 401 && request.url.isHttps && router.isAllowedAuthHost(request.url.host))) {
            return HttpOutcome.AuthRequired(url, code)
        }

        val text = body?.string().orEmpty()
        return when {
            isAuthRedirect(url, text) -> HttpOutcome.AuthRequired(url, code)
            isSuccessful || (!followRedirects && code in 300..399) -> HttpOutcome.Success(text, url, code, headers)
            else -> HttpOutcome.NetworkError(IOException("School HTTP request returned $code"), code, url)
        }
    }

    private fun isUnreachable(error: IOException): Boolean = error is UnknownHostException ||
        error is ConnectException || error is NoRouteToHostException || error is SocketTimeoutException

    companion object {
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"

        private val authRouter = WebVpnRouter()
        private val vpnLoginPath = Regex("/(?:auth\\.htm|login(?:\\.html?)?|portal(?:[/.-].*)?)?")
        private val eamsLoginPath = Regex("/eams/(?:login(?:ext)?|caslogin|sso/login)(?:\\.[a-z0-9]+)?")
        private val passwordInput = Regex("""<input\s+[^>]*\btype\s*=\s*["']?password\b""", RegexOption.IGNORE_CASE)
        private val casForm = Regex("""\b(?:name\s*=\s*["']?execution\b|id\s*=\s*["']?casLoginForm\b)""", RegexOption.IGNORE_CASE)
        private val vpnForm = Regex("""<form\s+[^>]*\baction\s*=\s*["'][^"']*/?auth\.htm(?:[?"'])""", RegexOption.IGNORE_CASE)

        fun isAuthRedirect(finalUrl: String, body: String): Boolean {
            val uri = parseUri(finalUrl) ?: return false
            val host = uri.host?.lowercase(Locale.ROOT) ?: return false
            if (!uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null ||
                !authRouter.isAllowedAuthHost(host)
            ) return false
            val path = uri.path.orEmpty().substringBefore(';').lowercase(Locale.ROOT).trimEnd('/').ifEmpty { "/" }

            when (host) {
                CampusService.CAS.directHost, CampusService.CAS.webVpnHost ->
                    if (path == "/cas/login" || path == "/authserver/login" || path == "/login") return true
                "vpn.haust.edu.cn", "webvpn.haust.edu.cn" -> if (vpnLoginPath.matches(path)) return true
                CampusService.EAMS.directHost, CampusService.EAMS.webVpnHost -> if (eamsLoginPath.matches(path)) return true
                "passport2.chaoxing.com" -> if (path == "/login" || path == "/fanyalogin" || path == "/mlogin") return true
            }
            return authRouter.isAllowedSchoolHost(host) && passwordInput.containsMatchIn(body) &&
                (casForm.containsMatchIn(body) || vpnForm.containsMatchIn(body))
        }
    }
}
