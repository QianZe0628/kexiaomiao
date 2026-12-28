package cn.edu.haust.campusassistant.feature.chaoxing

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.scraper.chaoxing.ChaoxingDownloadRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.TimeUnit

private data class ActiveDownloadBanner(
    val fileName: String,
    val progress: Float?,
    val completedRecord: ChaoxingDownloadRecord? = null,
    val error: String? = null,
)

private val downloadHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
}

private fun isAllowedChaoxingHost(host: String?): Boolean {
    val h = host?.lowercase() ?: return false
    return h == "chaoxing.com" || h.endsWith(".chaoxing.com") ||
        h == "cldisk.com" || h.endsWith(".cldisk.com") ||
        h == "ananas.chaoxing.com" || h.endsWith(".superlib.net")
}

private fun isCookieScopedChaoxingHost(host: String?): Boolean {
    val h = host?.lowercase() ?: return false
    return h == "chaoxing.com" || h.endsWith(".chaoxing.com")
}

private fun upgradeChaoxingHttpIfAllowed(raw: String): String? {
    val parsed = raw.toHttpUrlOrNull() ?: return null
    if (!isAllowedChaoxingHost(parsed.host)) return null
    if (parsed.isHttps) return raw
    return parsed.newBuilder().scheme("https").apply { if (parsed.port == 80) port(443) }.build().toString()
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun ChaoxingBrowserDialog(
    url: String,
    title: String,
    courseName: String,
    onDownloadSaved: (ChaoxingDownloadRecord) -> Unit,
    onOpenDownload: (ChaoxingDownloadRecord) -> Unit,
    onOpenExternal: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val iris = IrisKeepsake.palette
    val scope = rememberCoroutineScope()
    var pageTitle by remember(url) { mutableStateOf(title.ifBlank { "学习通" }) }
    var loadProgress by remember(url) { mutableIntStateOf(10) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var banner by remember { mutableStateOf<ActiveDownloadBanner?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = iris.ground,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LiquidCircleButton(
                        onClick = {
                            val wv = webViewRef
                            if (wv != null && wv.canGoBack()) wv.goBack() else onDismiss()
                        },
                        size = 38.dp,
                        contentDescription = "返回",
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, Modifier.align(Alignment.Center).size(18.dp), tint = iris.ink)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = pageTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = iris.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (courseName.isNotBlank()) "课件将保存到 Download/科小喵/$courseName" else "支持双指缩放 · 点击课件直接保存",
                            style = MaterialTheme.typography.labelSmall,
                            color = iris.grey,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    LiquidCircleButton(
                        onClick = { onOpenExternal(webViewRef?.url ?: url) },
                        size = 38.dp,
                        contentDescription = "外部浏览器打开",
                    ) {
                        Icon(Icons.Outlined.OpenInBrowser, null, Modifier.align(Alignment.Center).size(18.dp), tint = iris.ink)
                    }
                    LiquidCircleButton(
                        onClick = onDismiss,
                        size = 38.dp,
                        contentDescription = "关闭页面",
                    ) {
                        Icon(Icons.Outlined.Close, null, Modifier.align(Alignment.Center).size(18.dp), tint = iris.ink)
                    }
                }

                if (loadProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { loadProgress / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.5.dp),
                        color = iris.iris,
                        trackColor = iris.chip,
                    )
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                settings.setSupportMultipleWindows(false)
                                CookieManager.getInstance().setAcceptCookie(true)
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        loadProgress = newProgress
                                    }

                                    override fun onReceivedTitle(view: WebView?, receivedTitle: String?) {
                                        if (!receivedTitle.isNullOrBlank()) pageTitle = receivedTitle
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                        val target = request?.url?.toString() ?: return true
                                        val upgraded = upgradeChaoxingHttpIfAllowed(target) ?: return true
                                        if (upgraded != target && request.isForMainFrame) {
                                            view?.loadUrl(upgraded)
                                            return true
                                        }
                                        return false
                                    }
                                }
                                setDownloadListener { downloadUrl, userAgent, contentDisposition, mimeType, _ ->
                                    val guessedName = resolveDownloadFileName(downloadUrl, contentDisposition, mimeType)
                                    val referer = this.url ?: url
                                    banner = ActiveDownloadBanner(fileName = guessedName, progress = 0f)
                                    scope.launch {
                                        val res = downloadCoursewareFile(
                                            context = context,
                                            downloadUrl = downloadUrl,
                                            referer = referer,
                                            userAgent = userAgent,
                                            fileName = guessedName,
                                            mimeType = mimeType.orEmpty(),
                                            courseName = courseName,
                                            onProgress = { ratio ->
                                                banner = ActiveDownloadBanner(fileName = guessedName, progress = ratio)
                                            },
                                        )
                                        res.onSuccess { record ->
                                            onDownloadSaved(record)
                                            banner = ActiveDownloadBanner(
                                                fileName = record.fileName,
                                                progress = 1f,
                                                completedRecord = record,
                                            )
                                            Toast.makeText(
                                                context,
                                                "已保存至 Download/科小喵/${sanitizeDirName(courseName)}",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }.onFailure { err ->
                                            banner = ActiveDownloadBanner(
                                                fileName = guessedName,
                                                progress = null,
                                                error = err.message ?: "课件下载失败",
                                            )
                                        }
                                    }
                                }
                                val safeInitialUrl = upgradeChaoxingHttpIfAllowed(url)
                                if (safeInitialUrl != null) {
                                    loadUrl(safeInitialUrl)
                                }
                                webViewRef = this
                            }
                        },
                    )

                    banner?.let { state ->
                        IrisCard(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(12.dp),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Outlined.Download, null, tint = iris.iris, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = state.fileName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = iris.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    LiquidCircleButton(onClick = { banner = null }, size = 28.dp, contentDescription = "关闭下载条") {
                                        Icon(Icons.Outlined.Close, null, Modifier.align(Alignment.Center).size(14.dp), tint = iris.grey)
                                    }
                                }
                                when {
                                    state.error != null -> {
                                        Text(state.error, style = MaterialTheme.typography.bodySmall, color = iris.hueRose)
                                    }
                                    state.completedRecord != null -> {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                "已保存至 Download/科小喵/${sanitizeDirName(courseName)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = iris.hueTeal,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            LiquidButton(
                                                text = "立即打开",
                                                onClick = { onOpenDownload(state.completedRecord) },
                                                height = 34.dp,
                                            )
                                        }
                                    }
                                    else -> {
                                        val pct = state.progress
                                        if (pct != null && pct >= 0f) {
                                            LinearProgressIndicator(
                                                progress = { pct.coerceIn(0f, 1f) },
                                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(99.dp)),
                                                color = iris.iris,
                                                trackColor = iris.chip,
                                            )
                                            Text(
                                                "正在下载 ${(pct * 100).toInt()}%…",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = iris.grey,
                                            )
                                        } else {
                                            LinearProgressIndicator(
                                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(99.dp)),
                                                color = iris.iris,
                                                trackColor = iris.chip,
                                            )
                                            Text("正在下载课件…", style = MaterialTheme.typography.labelSmall, color = iris.grey)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.destroy()
                webViewRef = null
            }
        }
    }
}

private fun sanitizeDirName(raw: String): String {
    val clean = raw.replace("· 资料", "").trim()
        .replace(Regex("""[\\/:*?"<>|]"""), "_")
        .take(40)
        .trim()
    return clean.ifBlank { "学习通课件" }
}

private fun resolveDownloadFileName(url: String, contentDisposition: String?, mimeType: String?): String {
    if (!contentDisposition.isNullOrBlank()) {
        val utf8 = Regex("""filename\*\s*=\s*(?:UTF-8''|utf-8'')([^;\r\n]+)""").find(contentDisposition)?.groupValues?.get(1)
        if (!utf8.isNullOrBlank()) {
            runCatching { URLDecoder.decode(utf8.trim().trim('"'), "UTF-8") }
                .getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        val plain = Regex("""filename\s*=\s*"?([^";\r\n]+)"?""").find(contentDisposition)?.groupValues?.get(1)
        if (!plain.isNullOrBlank()) {
            runCatching { URLDecoder.decode(plain.trim(), "UTF-8") }
                .getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        }
    }
    return URLUtil.guessFileName(url, contentDisposition, mimeType).ifBlank { "courseware_${System.currentTimeMillis()}" }
}

private suspend fun downloadCoursewareFile(
    context: Context,
    downloadUrl: String,
    referer: String,
    userAgent: String?,
    fileName: String,
    mimeType: String,
    courseName: String,
    onProgress: (Float?) -> Unit,
): Result<ChaoxingDownloadRecord> = withContext(Dispatchers.IO) {
    runCatching {
        val safeName = fileName.replace(Regex("""[\\/:*?"<>|]"""), "_").take(120).ifBlank { "课件.bin" }
        val safeCourse = sanitizeDirName(courseName)
        var currentUrl = upgradeChaoxingHttpIfAllowed(downloadUrl)?.toHttpUrlOrNull()
            ?: throw IOException("拒绝从不受信任的地址下载课件")
        var finalResponse: Response? = null
        repeat(6) {
            if (!currentUrl.isHttps) throw IOException("仅允许通过 HTTPS 下载课件")
            val reqBuilder = Request.Builder().url(currentUrl)
            if (isCookieScopedChaoxingHost(currentUrl.host)) {
                reqBuilder.header("Referer", referer)
                val cookie = runCatching { CookieManager.getInstance().getCookie(currentUrl.toString()) }.getOrNull()
                if (!cookie.isNullOrBlank()) reqBuilder.header("Cookie", cookie)
            }
            if (!userAgent.isNullOrBlank()) reqBuilder.header("User-Agent", userAgent)
            val resp = downloadHttpClient.newCall(reqBuilder.build()).execute()
            if (resp.isRedirect) {
                val location = resp.header("Location")?.let(currentUrl::resolve)
                resp.close()
                if (location == null || !location.isHttps) throw IOException("课件下载重定向地址不受信任")
                currentUrl = location
            } else {
                finalResponse = resp
                return@repeat
            }
        }
        val resp = finalResponse ?: throw IOException("课件下载重定向次数过多")
        resp.use { response ->
            if (!response.isSuccessful) throw IOException("服务器返回 HTTP ${response.code}")
            val body = response.body ?: throw IOException("下载响应为空")
            val total = body.contentLength()
            val resolvedMime = mimeType.ifBlank { response.header("Content-Type")?.substringBefore(';').orEmpty() }
                .ifBlank { "application/octet-stream" }

            var written = 0L
            val savedUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                    put(MediaStore.Downloads.MIME_TYPE, resolvedMime)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/科小喵/$safeCourse")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("无法在下载目录创建文件")
                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        body.byteStream().use { input ->
                            val buf = ByteArray(16 * 1024)
                            var lastEmit = 0L
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                out.write(buf, 0, read)
                                written += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= 120L) {
                                    lastEmit = now
                                    withContext(Dispatchers.Main) {
                                        onProgress(if (total > 0L) (written.toFloat() / total.toFloat()) else null)
                                    }
                                }
                            }
                        }
                    } ?: throw IOException("无法写入下载文件")
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(itemUri, values, null, null)
                    itemUri
                } catch (e: Throwable) {
                    runCatching { resolver.delete(itemUri, null, null) }
                    throw e
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir,
                    "科小喵/$safeCourse",
                ).apply { mkdirs() }
                val dest = File(dir, safeName)
                FileOutputStream(dest).use { out ->
                    body.byteStream().use { input ->
                        val buf = ByteArray(16 * 1024)
                        var lastEmit = 0L
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            written += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 120L) {
                                lastEmit = now
                                withContext(Dispatchers.Main) {
                                    onProgress(if (total > 0L) (written.toFloat() / total.toFloat()) else null)
                                }
                            }
                        }
                    }
                }
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
            }

            ChaoxingDownloadRecord(
                id = UUID.randomUUID().toString(),
                fileName = safeName,
                courseName = safeCourse,
                size = written,
                uri = savedUri.toString(),
                mimeType = resolvedMime,
                savedAt = System.currentTimeMillis(),
            )
        }
    }
}
