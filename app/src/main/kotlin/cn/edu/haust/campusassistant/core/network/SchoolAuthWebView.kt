package cn.edu.haust.campusassistant.core.network

import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.annotation.MainThread
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.ByteArrayInputStream
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

sealed interface SchoolAuthResult {
    data class Completed(val url: String) : SchoolAuthResult
    data object Cancelled : SchoolAuthResult
    data class Failed(val message: String) : SchoolAuthResult
}

/** Owns only the WebView of the current auth session. */
@MainThread
class SchoolAuthWebViewController(private val router: WebVpnRouter, private val cookieJar: SyncedCookieJar) {
    private var active: Session? = null

    fun cancel() {
        active?.finish(SchoolAuthResult.Cancelled)
    }

    internal inner class Session(
        private val startUrl: String,
        private val cookieUrl: String?,
        private val isCompletionUrl: (String) -> Boolean,
        private val isCompletionCookiePresent: ((List<Cookie>) -> Boolean)?,
        private val automate: Boolean = false,
        private val credentials: SavedCredentials? = null,
        private val idToken: String? = null,
        private val silentOnly: Boolean = false,
        private val manual: Boolean = false,
        private val desktopUserAgent: Boolean = false,
        private val onStatusText: (String) -> Unit = {},
        private val onReveal: (Boolean) -> Unit = {},
        private val onResult: (SchoolAuthResult) -> Unit,
    ) {
        private val handler = Handler(Looper.getMainLooper())
        private var container: FrameLayout? = null
        private var webView: WebView? = null
        private var finished = false
        private var deadline = 0L
        private var document = 0
        private var evaluating = false
        private val tokenTriedKeys = mutableSetOf<String>()
        private var attempts = 0
        private var retryAt = 0L
        private var revealed = false
        private var lastStatus = ""
        private var pendingErrorCheck: Runnable? = null
        private var consecutiveErrors = 0
        private var startedAt = 0L
        private var urlStuckSince = 0L
        private var lastStageKey = ""
        private var revealedForStall = false
        private var landingAttempts = 0
        private var lastLandingActionAt = 0L

        private val poll = object : Runnable {
            override fun run() {
                val view = webView ?: return
                if (automate) advance(view) else checkCompletion(view, pageReady = view.progress == 100)
                if (!finished) handler.postDelayed(this, if (automate) 300 else 350)
            }
        }

        @SuppressLint("SetJavaScriptEnabled")
        fun attach(host: FrameLayout, hidden: Boolean = false) {
            if (finished) return
            webView?.let {
                moveToHost(it, host, hidden)
                return
            }
            active?.finish(SchoolAuthResult.Cancelled, notify = false)
            active = this
            if (!router.isAllowedAuthUrl(startUrl) || (cookieUrl != null && !router.isAllowedAuthUrl(cookieUrl))) {
                handler.post { finish(SchoolAuthResult.Failed("认证地址不受信任")) }
                return
            }
            try {
                val view = WebView(host.context)
                webView = view
                with(view.settings) {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    setSupportZoom(true)
                    builtInZoomControls = true
                    displayZoomControls = false
                    if (desktopUserAgent) {
                        userAgentString = SchoolHttpClient.USER_AGENT
                    }
                }
                view.webViewClient = authClient()
                val cookieManager = android.webkit.CookieManager.getInstance()
                cookieManager.setAcceptCookie(true)
                cookieManager.setAcceptThirdPartyCookies(view, true)
                moveToHost(view, host, hidden)
                cookieJar.observeWebViewUrl(startUrl)
                val now = SystemClock.elapsedRealtime()
                startedAt = now
                urlStuckSince = now
                deadline = now + if (manual) VERIFICATION_TIMEOUT_MS else AUTOMATION_TIMEOUT_MS
                view.loadUrl(startUrl)
                handler.post(poll)
            } catch (_: RuntimeException) {
                handler.post { finish(SchoolAuthResult.Failed("无法打开认证页面")) }
            }
        }

        private fun moveToHost(view: WebView, host: FrameLayout, hidden: Boolean) {
            container?.removeView(view)
            container = host
            // Preserve a usable DOM viewport while the parent occupies only 1 dp.
            val display = host.resources.displayMetrics
            val params = if (hidden) FrameLayout.LayoutParams(display.widthPixels, display.heightPixels)
            else FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            host.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
            host.alpha = if (hidden) 0f else 1f
            if (hidden) {
                host.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                host.descendantFocusability = FrameLayout.FOCUS_BLOCK_DESCENDANTS
            } else {
                host.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                host.descendantFocusability = FrameLayout.FOCUS_AFTER_DESCENDANTS
            }
            view.visibility = View.VISIBLE
            host.addView(view, params)
        }

        private fun authClient() = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val targetUrl = request.url.toString()
                if (request.isForMainFrame) {
                    upgradeCleartextChaoxingUrl(targetUrl)?.let { upgraded ->
                        view.loadUrl(upgraded)
                        return true
                    }
                }
                val allowed = router.isAllowedAuthUrl(targetUrl)
                if (!allowed && request.isForMainFrame) blockNavigation()
                return !allowed
            }

            // WebView skips shouldOverrideUrlLoading for form POSTs.
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (!request.isForMainFrame || router.isAllowedAuthUrl(request.url.toString())) return null
                blockNavigation()
                return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                document++
                evaluating = false
                consecutiveErrors = 0
                pendingErrorCheck?.let { handler.removeCallbacks(it) }
                pendingErrorCheck = null
                if (!isEamsLandingPath(url.toHttpUrlOrNull()?.encodedPath.orEmpty())) {
                    landingAttempts = 0
                }
                if (!router.isAllowedAuthUrl(url)) blockNavigation()
                else cookieJar.observeWebViewUrl(url)
            }

            override fun onPageFinished(view: WebView, url: String) {
                consecutiveErrors = 0
                pendingErrorCheck?.let { handler.removeCallbacks(it) }
                pendingErrorCheck = null
                if (url == view.url) {
                    if (automate) advance(view) else checkCompletion(view, pageReady = true)
                }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!request.isForMainFrame) return
                val desc = error.description?.toString().orEmpty()
                if (error.errorCode == WebViewClient.ERROR_UNSUPPORTED_SCHEME ||
                    desc.contains("ERR_ABORTED", ignoreCase = true)
                ) {
                    return
                }
                consecutiveErrors++
                val errorDoc = document
                val errorCode = error.errorCode
                pendingErrorCheck?.let { handler.removeCallbacks(it) }
                if (consecutiveErrors >= 2) {
                    finish(SchoolAuthResult.Failed("认证页面加载失败（$errorCode）"))
                    return
                }
                val check = Runnable {
                    if (!finished && document == errorDoc) {
                        finish(SchoolAuthResult.Failed("认证页面加载失败（$errorCode）"))
                    }
                }
                pendingErrorCheck = check
                handler.postDelayed(check, 1_200L)
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                finish(SchoolAuthResult.Failed("认证页面已关闭"), rendererGone = true)
                return true
            }
        }

        private fun upgradeCleartextChaoxingUrl(url: String): String? {
            val parsed = url.toHttpUrlOrNull() ?: return null
            if (parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
            if (!parsed.host.endsWith(".chaoxing.com", ignoreCase = true)) return null
            val upgraded = parsed.newBuilder()
                .scheme("https")
                .apply { if (parsed.port == 80) port(443) }
                .build()
                .toString()
            return upgraded.takeIf(router::isAllowedAuthUrl)
        }

        private fun blockNavigation() {
            handler.post { finish(SchoolAuthResult.Failed("认证页面尝试跳转到不受信任的地址")) }
        }

        private fun advance(view: WebView) {
            val now = SystemClock.elapsedRealtime()
            val currentUrl = view.url?.takeIf(router::isAllowedAuthUrl)
            val url = currentUrl?.toHttpUrlOrNull()?.takeIf { it.port == 443 }
            val casLogin = url?.isCasLogin() == true
            val eamsLanding = url != null && url.host in EAMS_HOSTS && isEamsLandingPath(url.encodedPath)
            val isEamsSsoRedirect = url != null && url.host in EAMS_HOSTS &&
                url.encodedPath.substringBefore(';').equals("/eams/sso/login.action", ignoreCase = true)
            if (now >= deadline) {
                val stage = when {
                    url == null -> "页面加载"
                    url.host in GATEWAY_HOSTS -> "校园网关校验"
                    casLogin -> "统一身份认证"
                    eamsLanding -> "教务登录入口"
                    url.host in EAMS_HOSTS -> "教务首页加载"
                    else -> "认证跳转"
                }
                finish(SchoolAuthResult.Failed("教务认证超时（卡在$stage），请重试"))
                return
            }
            if (currentUrl == null || url == null) return
            val stageKey = "${url.host}|${url.encodedPath.substringBefore(';')}|${url.fragment.orEmpty()}"
            if (stageKey != lastStageKey) {
                lastStageKey = stageKey
                urlStuckSince = now
            }
            val reachedEamsApp = url.host in EAMS_HOSTS && url.encodedPath.startsWith("/eams/") &&
                !eamsLanding && !isEamsSsoRedirect && url.queryParameter("ticket") == null
            if (!manual && revealed) {
                val shouldConceal = (!revealedForStall && !casLogin) || (revealedForStall && reachedEamsApp)
                if (shouldConceal) {
                    revealed = false
                    revealedForStall = false
                    urlStuckSince = now
                    startedAt = now
                    deadline = now + AUTOMATION_TIMEOUT_MS
                    onReveal(false)
                }
            }
            val stuckOnPage = now - urlStuckSince >= STALL_REVEAL_MS
            val totalTooLong = now - startedAt >= TOTAL_STALL_REVEAL_MS
            if (!silentOnly && !manual && !revealed && !(reachedEamsApp && view.progress < 100) &&
                (stuckOnPage || totalTooLong)
            ) {
                revealedForStall = true
                requestVerification(view, statusMessage = "请完成校园认证")
                return
            }
            when {
                url.host in GATEWAY_HOSTS -> status("正在通过校园网关安全校验…")
                casLogin -> {
                    if (manual) return
                    if (!revealed) status("正在自动认证统一身份…")
                    val casKey = "${url.host}|${url.queryParameter("service").orEmpty()}"
                    if (!revealed && idToken != null && tokenTriedKeys.size < 2 && tokenTriedKeys.add(casKey)) {
                        retryAt = now + 2_200
                        view.loadUrl(currentUrl, mapOf("X-Id-Token" to idToken))
                    } else if (!revealed && tokenTriedKeys.contains(casKey) && attempts == 0 && now < retryAt) {
                        return
                    } else {
                        evaluate(view, CAS_PAGE_JS) { state ->
                            handleCasState(view, state)
                        }
                    }
                }
                url.host in EAMS_HOSTS && url.encodedPath.startsWith("/eams/") -> {
                    status("正在进入教务系统…")
                    if (eamsLanding) {
                        if (!manual && !revealed && now - lastLandingActionAt >= 1_800L) {
                            lastLandingActionAt = now
                            landingAttempts++
                            if (landingAttempts == 1) {
                                evaluate(view, LANDING_CLICK_JS) { }
                            } else {
                                val ssoUrl = "https://${url.host}/eams/sso/login.action"
                                if (router.isAllowedAuthUrl(ssoUrl)) view.loadUrl(ssoUrl)
                            }
                        }
                    } else if (!isEamsSsoRedirect && (url.queryParameter("ticket") == null || view.progress == 100)) {
                        evaluate(view, LOGGED_IN_JS) { state ->
                            if (state == "logged-in") finish(SchoolAuthResult.Completed(currentUrl))
                        }
                    }
                }
            }
        }

        private fun handleCasState(view: WebView, state: String?) {
            val error = when (state) {
                "locked" -> "教务账号已被锁定或冻结"
                "credentials" -> "教务账号或密码错误"
                "rate-limit" -> "登录请求过于频繁，请稍后再试"
                "unsafe" -> "认证表单的提交地址不受信任"
                else -> null
            }
            if (error != null) {
                finish(SchoolAuthResult.Failed(error))
                return
            }
            if (revealed) return
            val now = SystemClock.elapsedRealtime()
            when {
                state == "risk" -> requestVerification(view)
                now < retryAt -> Unit
                attempts >= MAX_ATTEMPTS || (state == "ready" && credentials == null) -> {
                    if (state == "ready" || state == "missing") requestVerification(view)
                }
                state == "ready" && credentials != null -> {
                    attempts++
                    retryAt = now + 2_200
                    evaluate(view, casPageJs(credentials, submit = true)) { result ->
                        handleCasState(view, result)
                    }
                }
            }
        }

        private fun requestVerification(view: WebView, statusMessage: String = "请完成安全验证") {
            if (silentOnly) {
                finish(SchoolAuthResult.Cancelled)
                return
            }
            revealed = true
            deadline = SystemClock.elapsedRealtime() + VERIFICATION_TIMEOUT_MS
            status(statusMessage)
            // Leave the challenge for the user and fill any visible CAS credentials first.
            if (credentials != null && view.url?.toHttpUrlOrNull()?.isCasLogin() == true) {
                evaluate(view, casPageJs(credentials, submit = false)) { }
            }
            onReveal(true)
        }

        private fun status(message: String) {
            if (lastStatus == message) return
            lastStatus = message
            onStatusText(message)
        }

        private fun evaluate(view: WebView, script: String, onValue: (String?) -> Unit) {
            if (evaluating) return
            val page = document
            val url = view.url
            evaluating = true
            view.evaluateJavascript(script) { value ->
                if (finished || page != document) return@evaluateJavascript
                evaluating = false
                if (view.url == url) onValue(value?.removeSurrounding("\""))
            }
        }

        private fun checkCompletion(view: WebView, pageReady: Boolean) {
            if (finished) return
            val url = view.url?.takeIf(router::isAllowedAuthUrl) ?: return
            val urlComplete = pageReady && isCompletionUrl(url)
            if (urlComplete || hasCompletionCookies(cookieUrl ?: url)) {
                finish(SchoolAuthResult.Completed(url))
            }
        }

        private fun hasCompletionCookies(url: String): Boolean {
            val predicate = isCompletionCookiePresent ?: return false
            val probe = url.toHttpUrlOrNull() ?: return false
            return predicate(cookieJar.loadForRequest(probe))
        }

        fun finish(result: SchoolAuthResult, notify: Boolean = true, rendererGone: Boolean = false) {
            if (finished) return
            finished = true
            handler.removeCallbacksAndMessages(null)
            if (active === this) active = null
            val view = webView
            webView = null
            var outcome = result
            if (view != null) {
                val landingUrl = if (rendererGone) null else view.url?.takeIf(router::isAllowedAuthUrl)
                try {
                    if (!rendererGone) view.stopLoading()
                    cookieJar.flush()
                    listOfNotNull(landingUrl, cookieUrl, startUrl).distinct().forEach { url ->
                        url.toHttpUrlOrNull()?.let(cookieJar::loadForRequest)
                    }
                } catch (_: RuntimeException) {
                    if (result is SchoolAuthResult.Completed) outcome = SchoolAuthResult.Failed("无法同步认证 Cookie")
                } finally {
                    container?.removeView(view)
                    container = null
                    try {
                        if (!rendererGone) {
                            view.webViewClient = WebViewClient()
                            view.loadUrl("about:blank")
                        }
                        view.removeAllViews()
                    } catch (_: RuntimeException) {
                        // The renderer may have shut down during cleanup.
                    } finally {
                        view.destroy()
                    }
                }
            }
            if (notify) onResult(outcome)
        }
    }
}

/** Compose only while an interactive login is requested. Either completion predicate may end the session. */
@Composable
fun SchoolAuthWebViewDialog(
    controller: SchoolAuthWebViewController,
    startUrl: String,
    onResult: (SchoolAuthResult) -> Unit,
    cookieUrl: String? = null,
    isCompletionUrl: (String) -> Boolean = { false },
    isCompletionCookiePresent: ((List<Cookie>) -> Boolean)? = null,
) {
    val currentOnResult by rememberUpdatedState(onResult)
    val currentIsCompletionUrl by rememberUpdatedState(isCompletionUrl)
    val currentIsCompletionCookiePresent by rememberUpdatedState(isCompletionCookiePresent)
    var open by remember(controller, startUrl, cookieUrl) { mutableStateOf(true) }
    if (!open) return

    val watchCookies = isCompletionCookiePresent != null
    val session = remember(controller, startUrl, cookieUrl, watchCookies) {
        val cookiePredicate: ((List<Cookie>) -> Boolean)? =
            if (watchCookies) ({ currentIsCompletionCookiePresent?.invoke(it) == true }) else null
        controller.Session(startUrl, cookieUrl, { currentIsCompletionUrl(it) }, cookiePredicate) {
            open = false
            currentOnResult(it)
        }
    }
    DisposableEffect(session) {
        onDispose { session.finish(SchoolAuthResult.Cancelled, notify = false) }
    }
    val cancel = { session.finish(SchoolAuthResult.Cancelled) }
    Dialog(
        onDismissRequest = cancel,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.95f).fillMaxHeight(0.90f),
            shape = MaterialTheme.shapes.large,
        ) {
            Column(Modifier.fillMaxWidth().fillMaxHeight()) {
                Text("登录认证", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
                key(session) {
                    AndroidView(
                        factory = { context -> FrameLayout(context).also { session.attach(it) } },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                }
                LiquidButton(primary = false, height = 38.dp, onClick = cancel, modifier = Modifier.padding(horizontal = 8.dp)) { Text("取消") }
            }
        }
    }
}

@Composable
fun SchoolAuthWebViewHost(
    controller: SchoolAuthWebViewController,
    startUrl: String,
    credentials: SavedCredentials? = null,
    idToken: String? = null,
    silentOnly: Boolean = false,
    manual: Boolean = false,
    onStatusText: (String) -> Unit = {},
    onResult: (SchoolAuthResult) -> Unit,
) {
    val currentOnResult by rememberUpdatedState(onResult)
    val currentOnStatus by rememberUpdatedState(onStatusText)
    var open by remember(controller, startUrl, credentials, idToken, silentOnly) { mutableStateOf(true) }
    var revealed by remember(controller, startUrl, credentials, idToken, silentOnly, manual) { mutableStateOf(manual) }
    val session = remember(controller, startUrl, credentials, idToken, silentOnly, manual) {
        controller.Session(
            startUrl = startUrl,
            cookieUrl = null,
            isCompletionUrl = { false },
            isCompletionCookiePresent = null,
            automate = true,
            credentials = credentials,
            idToken = idToken,
            silentOnly = silentOnly,
            manual = manual,
            desktopUserAgent = !manual,
            onStatusText = { currentOnStatus(it) },
            onReveal = { revealed = it },
        ) {
            open = false
            currentOnResult(it)
        }
    }
    DisposableEffect(session) {
        onDispose { session.finish(SchoolAuthResult.Cancelled, notify = false) }
    }
    if (!open) return

    val cancel = { session.finish(SchoolAuthResult.Cancelled) }
    if (revealed) {
        Dialog(
            onDismissRequest = cancel,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(0.95f).fillMaxHeight(0.90f),
                shape = MaterialTheme.shapes.large,
            ) {
                Column(Modifier.fillMaxWidth().fillMaxHeight()) {
                    Text(
                        if (manual) "手动统一认证" else "请完成校园认证",
                        Modifier.padding(16.dp),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    AndroidView(
                        factory = { context -> FrameLayout(context).also { session.attach(it) } },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                    LiquidButton(primary = false, height = 38.dp, onClick = cancel, modifier = Modifier.padding(horizontal = 8.dp)) { Text("取消") }
                }
            }
        }
    } else {
        Box(Modifier.fillMaxSize()) {
            AndroidView(
                factory = { context ->
                    FrameLayout(context).apply {
                        visibility = View.INVISIBLE
                        alpha = 0f
                        isClickable = false
                        isFocusable = false
                        session.attach(this, hidden = true)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private const val AUTOMATION_TIMEOUT_MS = 50_000L
private const val VERIFICATION_TIMEOUT_MS = 120_000L
private const val STALL_REVEAL_MS = 12_000L
private const val TOTAL_STALL_REVEAL_MS = 18_000L
private const val MAX_ATTEMPTS = 2
private val CAS_HOSTS = setOf(CampusService.CAS.directHost, CampusService.CAS.webVpnHost)
private val EAMS_HOSTS = setOf(CampusService.EAMS.directHost, CampusService.EAMS.webVpnHost)
private val GATEWAY_HOSTS = setOf("vpn.haust.edu.cn", "webvpn.haust.edu.cn")

private fun HttpUrl.isCasLogin(): Boolean = host in CAS_HOSTS && isCasLoginPath(encodedPath)

private fun Set<String>.jsHosts(): String = joinToString(prefix = "[", postfix = "]") { JSONObject.quote(it) }

private val EAMS_ORIGIN_CHECK = """
    if (location.protocol !== 'https:' || location.port || !${EAMS_HOSTS.jsHosts()}.includes(location.hostname) ||
        !location.pathname.startsWith('/eams/')) return null;
""".trimIndent()

private val LOGGED_IN_JS = """
    (() => {
      $EAMS_ORIGIN_CHECK
      if (/^\/eams\/(?:loginExt|login|sso\/login|.*login[^/]*\.action)/i.test(location.pathname)) return null;
      const collectText = (doc) => {
        if (!doc || !doc.body) return '';
        let out = (doc.body.innerText || '') + '\n' + (doc.body.textContent || '');
        try {
          const frames = doc.querySelectorAll('iframe, frame');
          for (let i = 0; i < frames.length; i++) {
            try {
              const fdoc = frames[i].contentDocument;
              if (fdoc && fdoc.body) out += '\n' + (fdoc.body.innerText || '') + '\n' + (fdoc.body.textContent || '');
            } catch (_) {}
          }
        } catch (_) {}
        return out;
      };
      const visiblePwd = (doc) => {
        if (!doc) return false;
        try {
          return [...doc.querySelectorAll('input[type=password]')].some(el => el.getClientRects().length > 0 && getComputedStyle(el).visibility !== 'hidden');
        } catch (_) { return false; }
      };
      const t = collectText(document);
      const innerLen = (document.body && document.body.innerText ? document.body.innerText.trim().length : 0);
      const textLen = (document.body && document.body.textContent ? document.body.textContent.trim().length : 0);
      const hasNav = /退出|安全退出|注销|个人信息|课表查询|我的课表|考试安排|成绩查询|我的成绩|我的课程|选课|学籍|评教|教学周|学生主页/.test(t) ||
        Boolean(document.querySelector('a[href*="stdDetail"],a[href*="courseTable"],a[href*="logout"],a[href*="homeExt"],#menu,.nav_bar,.menu_list'));
      const isHomePath = /^\/eams\/(?:home|homeExt|index|stdDetail|courseTableForStd|security\/my)\.action/i.test(location.pathname || '');
      const hasLogin = visiblePwd(document) || (!hasNav && /统一身份认证|用户登录|用户名|忘记密码|已在其他(?:地方|设备|处)登录|异地登录|被迫下线|强制下线|会话已(?:过期|失效)/.test(t));
      return !hasLogin && (hasNav || (isHomePath && Math.max(innerLen, textLen) >= 60)) ? 'logged-in' : null;
    })()
""".trimIndent()

private val LANDING_CLICK_JS = """
    (() => {
      $EAMS_ORIGIN_CHECK
      if (!/^\/eams\/(?:loginExt|login)(?:\.action)?(?:;[^/?#]*)?$/i.test(location.pathname)) return null;
      const root = document.documentElement;
      if (!root) return null;
      const prev = Number(root.dataset.schoolAuthLandingAt || '0');
      if (Date.now() - prev < 2200) return null;
      const directLink = document.querySelector('button[onclick*="/eams/sso/login"],a[href*="/eams/sso/login"],a[href*="/cas/login"],a[href*="casLogin"],a[href*="ssoLogin"]');
      const matches = el => el.offsetParent !== null && !el.disabled &&
        /(?:统一身份认证|统一认证|师生登录|教务登录|立即登录|^登录$)/.test((el.innerText || el.value || '').replace(/\s+/g, ''));
      const button = (directLink && directLink.offsetParent !== null ? directLink : null) ||
        [...document.querySelectorAll('button,a,input[type=submit],input[type=button],.el-button,[role=button]')]
          .find(matches) || [...document.querySelectorAll('div,span')].filter(matches).pop();
      if (!button) return null;
      root.dataset.schoolAuthLandingAt = String(Date.now());
      button.click();
      return 'clicked';
    })()
""".trimIndent()

private val CAS_PAGE_JS = casPageJs()

private fun casPageJs(credentials: SavedCredentials? = null, submit: Boolean = false): String = """
    (() => {
      const casHosts = ${CAS_HOSTS.jsHosts()};
      if (location.protocol !== 'https:' || location.port || !casHosts.includes(location.hostname) ||
          !/^\/(?:cas|authserver)\/login(?:;[^/]*)?\/?$/i.test(location.pathname) || document.readyState === 'loading') return null;
      const visible = el => !!el && el.getClientRects().length > 0 &&
        getComputedStyle(el).visibility === 'visible' && !el.closest('[hidden],[aria-hidden="true"]');
      const all = selector => [...document.querySelectorAll(selector)].filter(visible);
      const textOf = el => el.innerText || el.value || el.getAttribute('aria-label') || '';
      const compact = text => text.replace(/\s+/g, '');
      const body = compact(document.body?.innerText || '');
      const errors = compact(all('[role=alert],#msg,#errorMsg,#errMsg,#errorTip,#err-txt,#err-txt2,#phoneMsg,#pwdMsg,#vercodeMsg,.err-tip,.err-txt,.error,.error-msg,.errorMsg,.login-error,.layui-layer-content,.toast,.tips-error').map(textOf).join(' '));
      const text = errors + ' ' + body;
      if (/(?:账号|账户|用户)(?:已被|已经被|已|被)?锁(?:定|住)|(?:账号|账户)(?:已)?被冻结/.test(text)) return 'locked';
      if (/(?:用户名|学号|账号|账户|手机号)(?:或|\/|和)密码(?:错误|不正确|有误|不匹配)|密码(?:输入)?(?:错误|不正确|有误)|(?:账号|账户|用户|手机号)(?:不存在|未注册)|(?:无效|错误)的凭据/.test(text)) return 'credentials';
      if (/(?:操作|请求|发送|验证)(?:过于|太)?频繁|发送次数(?:过多|已达上限)|请勿频繁操作/.test(text)) return 'rate-limit';

      const hints = el => [el.id,el.name,el.placeholder,el.title,el.className].join(' ');
      const inputs = all('input').filter(el => !el.disabled && !el.readOnly);
      const isChallengeInput = el => el.type !== 'password' &&
        /sms|phonecode|mobilecode|msgcode|messagecode|vercode|captcha|validatecode|validcode|verifycode|randcode|checkcode|yzm|验证码/i.test(hints(el));
      const risk = inputs.some(isChallengeInput) ||
        all('.geetest_panel,.geetest_popup_wrap,.geetest_box,.geetest_holder,.geetest_slider,.captcha-box,.nc_wrapper,.slider-captcha,[id*="slider" i],[class*="drag-verify" i],iframe[src*="captcha" i],iframe[src*="geetest" i]')
          .some(el => el.clientHeight >= 25 && el.clientWidth >= 80) ||
        /请(?:完成|进行)(?:安全|人机|身份)验证|拖动滑块|拼图验证|点击下方按钮进行验证|请输入(?:短信|手机|图形)?验证码|验证码(?:输入)?(?:错误|无效|已过期)/.test(text);
      const password = inputs.find(el => el.type === 'password');
      const form = password?.form;
      const accounts = inputs.filter(el => !isChallengeInput(el) && /^(text|tel|email|number|search)$/.test(el.type) &&
        (!form || el.form === form));
      const account = accounts.find(el => /user|account|phone|mobile|student|学号|手机号|工号/i.test(hints(el))) || accounts[0];
      const buttons = all('button,a,input[type=button],input[type=submit],[role=button]')
        .filter(el => !el.disabled && el.getAttribute('aria-disabled') !== 'true');
      const button = buttons.find(el => el.form === form && form && el.type === 'submit') ||
        buttons.find(el => /^(?:登录|立即登录|确认登录|统一身份认证登录)$/.test(compact(textOf(el)))) ||
        buttons.find(el => el.matches('#loginBtn,#loginButton'));
      if (!account || !password) return risk ? 'risk' : 'missing';
      const trusted = action => {
        const target = new URL(action, location.href);
        return target.protocol === 'https:' && !target.port && !target.username && !target.password &&
          casHosts.includes(target.hostname);
      };
      const safeAction = () => (!form || trusted(form.action)) &&
        (!button?.hasAttribute('formaction') || trusted(button.formAction));
      if (!safeAction()) return 'unsafe';

      const username = ${credentials?.let { JSONObject.quote(it.username) } ?: "null"};
      const secret = ${credentials?.let { JSONObject.quote(it.password) } ?: "null"};
      if (username !== null) {
        const set = (el, value) => {
          if (el.value === value) return;
          Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(el, value);
          for (const event of ['input','change','keyup']) el.dispatchEvent(new Event(event, { bubbles: true }));
        };
        set(account, username);
        set(password, secret);
        if ($submit && !risk && button && safeAction()) {
          button.click();
          return 'submitted';
        }
      }
      return risk ? 'risk' : button ? 'ready' : 'missing';
    })()
""".trimIndent()
