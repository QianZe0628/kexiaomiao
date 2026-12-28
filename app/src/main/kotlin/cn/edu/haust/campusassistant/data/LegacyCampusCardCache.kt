package cn.edu.haust.campusassistant.data

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener

/** Reads the Capacitor v0.4.3 balance after an in-place upgrade. */
@SuppressLint("SetJavaScriptEnabled")
internal suspend fun readLegacyCampusCardBalance(context: Context, username: String): Double? =
    withContext(Dispatchers.Main.immediate) {
        val view = WebView(context)
        try {
            view.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                blockNetworkLoads = true
            }
            val readBalance = """
                (() => {
                    try {
                        if (localStorage.getItem('haust.school.session-account') !== ${JSONObject.quote(username)}) return null;
                        const card = JSON.parse(localStorage.getItem('haust.cache.card'));
                        return card && typeof card.balance === 'string' ? card.balance : null;
                    } catch (_) { return null; }
                })()
            """.trimIndent()
            withTimeoutOrNull(3_000L) {
                suspendCancellableCoroutine { result ->
                    view.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) {
                            if (!result.isActive || url != LEGACY_ORIGIN) return
                            view.evaluateJavascript(readBalance) { raw ->
                                if (!result.isActive) return@evaluateJavascript
                                val balance = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
                                result.resume(balance?.toDoubleOrNull()?.takeIf(Double::isFinite))
                            }
                        }
                    }
                    // The inline page uses the old WebView origin without loading a URL.
                    view.loadDataWithBaseURL(LEGACY_ORIGIN, "<!doctype html><title></title>", "text/html", "utf-8", null)
                }
            }
        } finally {
            view.destroy()
        }
    }

private const val LEGACY_ORIGIN = "https://localhost/"
