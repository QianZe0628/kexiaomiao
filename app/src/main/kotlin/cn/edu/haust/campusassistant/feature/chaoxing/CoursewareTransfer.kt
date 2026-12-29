package cn.edu.haust.campusassistant.feature.chaoxing

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.URLUtil
import androidx.core.content.FileProvider
import cn.edu.haust.scraper.chaoxing.ChaoxingDownloadRecord
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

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

internal fun upgradeChaoxingHttpIfAllowed(raw: String): String? {
    val parsed = raw.toHttpUrlOrNull() ?: return null
    if (!isAllowedChaoxingHost(parsed.host)) return null
    if (parsed.isHttps) return raw
    return parsed.newBuilder().scheme("https").apply { if (parsed.port == 80) port(443) }.build().toString()
}

private val invalidPart = Regex("""[\\/:*?"<>|\p{Cc}]""")

internal fun sanitizeDirName(raw: String): String =
    raw.replace("· 资料", "").replace(invalidPart, "_").take(40)
        .trim { it == '.' || it.isWhitespace() }.ifBlank { "学习通课件" }

internal fun coursewareName(raw: String): String {
    val name = raw.replace(invalidPart, "_").trim { it == '.' || it.isWhitespace() }.ifBlank { "课件.bin" }
    // Leave room for MediaStore's duplicate suffix on byte-limited filesystems.
    if (name.length <= 120 && name.toByteArray().size <= 220) return name
    val ext = name.substringAfterLast('.', "").takeIf { it.length in 1..12 }?.let { ".$it" }.orEmpty()
    var stem = name.removeSuffix(ext).take(120 - ext.length)
    while (stem.toByteArray().size + ext.toByteArray().size > 220) stem = stem.dropLast(1)
    return stem.trimEnd { it.isHighSurrogate() } + ext
}

internal fun resolveDownloadFileName(url: String, contentDisposition: String?, mimeType: String?): String {
    if (!contentDisposition.isNullOrBlank()) {
        val utf8 = Regex("""filename\*\s*=\s*(?:UTF-8''|utf-8'')([^;\r\n]+)""").find(contentDisposition)?.groupValues?.get(1)
        if (!utf8.isNullOrBlank()) {
            runCatching { URLDecoder.decode(utf8.trim().trim('"'), "UTF-8") }
                .getOrNull()?.takeIf { it.isNotBlank() }?.let { return coursewareName(it) }
        }
        val plain = Regex("""filename\s*=\s*"?([^";\r\n]+)"?""").find(contentDisposition)?.groupValues?.get(1)
        if (!plain.isNullOrBlank()) {
            runCatching { URLDecoder.decode(plain.trim(), "UTF-8") }
                .getOrNull()?.takeIf { it.isNotBlank() }?.let { return coursewareName(it) }
        }
    }
    return coursewareName(URLUtil.guessFileName(url, contentDisposition, mimeType))
}

/** The signed CDN hop may change hosts. Build each request afresh so no school headers follow it. */
internal suspend fun <T> withCoursewareResponse(
    downloadUrl: String,
    referer: String,
    userAgent: String?,
    client: OkHttpClient = downloadHttpClient,
    cookieFor: (String) -> String? = { url -> CookieManager.getInstance().getCookie(url) },
    consume: suspend (Response) -> T,
): T = coroutineScope {
    val owner = this
    var current = upgradeChaoxingHttpIfAllowed(downloadUrl)?.toHttpUrlOrNull()
        ?: throw IOException("不支持的课件地址")
    for (hop in 0 until 6) {
        ensureActive()
        val builder = Request.Builder().url(current)
        if (isCookieScopedChaoxingHost(current.host)) {
            builder.header("Referer", referer)
            val cookie = cookieFor(current.toString())
            if (!cookie.isNullOrBlank()) builder.header("Cookie", cookie)
        }
        if (!userAgent.isNullOrBlank()) builder.header("User-Agent", userAgent)
        val call = client.newCall(builder.build())
        // Also interrupt a blocking socket read if the dialog is closed.
        val abort = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                if (!owner.isActive) call.cancel()
            }
        }
        try {
            call.execute().use { response ->
                ensureActive()
                if (!response.isRedirect) {
                    if (!response.isSuccessful) throw IOException("课件下载失败")
                    return@coroutineScope consume(response)
                }
                current = response.header("Location")?.let(current::resolve)?.takeIf { it.isHttps }
                    ?: throw IOException("课件重定向不可用")
            }
        } finally {
            abort.cancel()
        }
    }
    throw IOException("课件重定向次数过多")
}

private suspend fun Response.writeCourseware(out: OutputStream, onProgress: (Float?) -> Unit): Long {
    val content = body ?: throw IOException("课件响应为空")
    val total = content.contentLength()
    val buf = ByteArray(16 * 1024)
    var written = 0L
    var lastEmit = -120L
    content.byteStream().use { input ->
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buf)
            if (read < 0) break
            out.write(buf, 0, read)
            written += read
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastEmit >= 120L) {
                lastEmit = now
                withContext(Dispatchers.Main) {
                    onProgress(if (total > 0) written.toFloat() / total else null)
                }
            }
        }
    }
    currentCoroutineContext().ensureActive()
    if (total >= 0 && total != written) throw IOException("下载不完整")
    return written
}

internal suspend fun downloadCoursewareFile(
    context: Context,
    downloadUrl: String,
    referer: String,
    userAgent: String?,
    fileName: String,
    mimeType: String,
    courseName: String,
    onProgress: (Float?) -> Unit,
): Result<ChaoxingDownloadRecord> = withContext(Dispatchers.IO) {
    try {
        val safeName = coursewareName(fileName)
        val safeCourse = sanitizeDirName(courseName)
        val record = withCoursewareResponse(downloadUrl, referer, userAgent) { response ->
            val resolvedMime = mimeType.ifBlank { response.header("Content-Type")?.substringBefore(';').orEmpty() }
                .ifBlank { "application/octet-stream" }
            val written: Long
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
                    written = resolver.openOutputStream(itemUri)?.use { response.writeCourseware(it, onProgress) }
                        ?: throw IOException("无法写入下载文件")
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    if (resolver.update(itemUri, values, null, null) == 0) throw IOException("保存课件失败")
                    itemUri
                } catch (e: Throwable) {
                    runCatching { resolver.delete(itemUri, null, null) }
                    throw e
                }
            } else {
                val dir = File(
                    context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir,
                    "科小喵/$safeCourse",
                ).apply { mkdirs() }
                val dest = File(dir, safeName)
                val temp = File.createTempFile("kxm-", ".part", dir)
                try {
                    written = temp.outputStream().use { response.writeCourseware(it, onProgress) }
                    if (!temp.renameTo(dest)) throw IOException("保存课件失败")
                } finally {
                    temp.delete()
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
        Result.success(record)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        currentCoroutineContext().ensureActive()
        Result.failure(error)
    }
}
