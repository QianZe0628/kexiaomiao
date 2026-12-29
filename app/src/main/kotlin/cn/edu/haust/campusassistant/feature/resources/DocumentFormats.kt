package cn.edu.haust.campusassistant.feature.resources

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import cn.edu.haust.campusassistant.core.network.readResponse
import cn.edu.haust.campusassistant.core.network.recoverable
import cn.edu.haust.scraper.resources.HekehuiParser
import cn.edu.haust.scraper.resources.ResourceItem
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

internal data class ReaderFrame(
    val page: Int,
    val count: Int,
    val bitmap: ImageBitmap,
    val original: ByteArray? = null,
)

internal data class PlainDocument(val text: String, val truncated: Boolean)

/** One file descriptor per open book, one active page at a time. Conflate fast taps. */
internal suspend fun readPdf(
    file: File,
    requests: StateFlow<Int>,
    widthPx: Int,
    onFrame: (ReaderFrame) -> Unit,
): Unit = withContext(Dispatchers.IO) {
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { renderer ->
            renderPages(requests, renderer.pageCount, onFrame) { index ->
                renderer.openPage(index).use { page ->
                    val width = page.width.coerceAtLeast(1)
                    val height = page.height.coerceAtLeast(1)
                    val scale = minOf(
                        widthPx.coerceIn(1080, 1800).toDouble() / width,
                        3000.0 / height,
                        sqrt(3_600_000.0 / width / height),
                    )
                    val bmp = Bitmap.createBitmap(
                        (width * scale).roundToInt().coerceAtLeast(1),
                        (height * scale).roundToInt().coerceAtLeast(1),
                        Bitmap.Config.ARGB_8888,
                    )
                    bmp.eraseColor(AndroidColor.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        }
    }
}

/** Run at most one render. A newer request supersedes any frame still on the worker. */
internal suspend fun renderPages(
    requests: StateFlow<Int>,
    count: Int,
    onFrame: (ReaderFrame) -> Unit,
    render: (Int) -> Bitmap,
): Unit = withContext(Dispatchers.IO) {
    if (count <= 0) throw IOException("文档中没有页面")
    requests.collect { requested ->
        currentCoroutineContext().ensureActive()
        val index = requested.coerceIn(0, count - 1)
        val bitmap = render(index)
        withContext(Dispatchers.Main.immediate) {
            if (requested == requests.value) onFrame(ReaderFrame(index, count, bitmap.asImageBitmap()))
            else bitmap.recycle() // Never handed to Compose.
        }
    }
}

private const val MAX_PARAGRAPHS = 260
private const val MAX_CHARS = 60_000

/** Read only the text part. Never open embedded media, macros or external relationships. */
internal suspend fun readDocx(file: File): PlainDocument = withContext(Dispatchers.IO) {
    ZipFile(file).use { zip ->
        val entry = zip.getEntry("word/document.xml")
            ?: zip.entries().asSequence().firstOrNull { it.name.equals("word/document.xml", ignoreCase = true) }
            ?: throw IOException("没有 DOCX 正文")
        if (entry.size > 12L * 1024 * 1024) throw IOException("正文过长")
        val text = StringBuilder()
        var paragraphs = 0
        var truncated = false
        zip.getInputStream(entry).buffered().use { stream ->
            val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
            parser.setInput(stream, "UTF-8")
            var event = parser.eventType
            var paragraphStart = 0
            while (event != XmlPullParser.END_DOCUMENT) {
                currentCoroutineContext().ensureActive()
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "t" -> {
                            val word = parser.nextText()
                            val free = MAX_CHARS - text.length
                            if (word.length > free || paragraphs >= MAX_PARAGRAPHS) {
                                if (paragraphs < MAX_PARAGRAPHS && free > 0) text.append(word, 0, free)
                                truncated = true
                                break
                            }
                            text.append(word)
                        }
                        "tab" -> text.append("  ")
                        "br" -> text.append('\n')
                    }
                } else if (event == XmlPullParser.END_TAG && parser.name == "p" && text.length > paragraphStart) {
                    paragraphs++
                    text.append("\n\n")
                    paragraphStart = text.length
                }
                if (text.length > MAX_CHARS) {
                    truncated = true
                    break
                }
                event = parser.next()
            }
        }
        if (text.isBlank()) throw IOException("暂无可预览的文字")
        PlainDocument(text.take(MAX_CHARS).trimEnd { it.isWhitespace() || it.isHighSurrogate() }.toString(), truncated)
    }
}

/** Reflow to the visible text width. The pages describe the text preview, not Word print layout. */
internal fun PlainDocument.pages(width: Int, height: Int, fontPx: Float, linePx: Float): List<String> {
    if (text.isEmpty()) return emptyList()
    val paint = TextPaint().apply { textSize = fontPx }
    val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
        .setIncludePad(false).build()
    val perPage = ((height - 2f) / linePx.coerceAtLeast(1f)).toInt().coerceAtLeast(1)
    return buildList {
        for (line in 0 until layout.lineCount step perPage) {
            val end = (line + perPage - 1).coerceAtMost(layout.lineCount - 1)
            val page = text.substring(layout.getLineStart(line), layout.getLineEnd(end))
            if (page.isNotBlank()) add(page.trim('\n'))
        }
    }
}

internal fun ResourceItem.documentMimeType(): String = when (fileType.lowercase()) {
    "pdf" -> "application/pdf"
    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    "zip" -> "application/zip"
    "image" -> "image/*"
    else -> "application/octet-stream"
}

private const val MAX_IMAGE_BYTES = 15L * 1024 * 1024
private const val MAX_PIXELS = 4_194_304L
private val imageHttp by lazy {
    OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false).build()
}

internal fun ResponseBody.readGalleryBytes(): ByteArray {
    val size = contentLength()
    if (size > MAX_IMAGE_BYTES || size == 0L) throw IOException("图片大小异常")
    val data = source()
    if (data.request(MAX_IMAGE_BYTES + 1)) throw IOException("图片超过 15 MB")
    val bytes = data.readByteArray()
    if (bytes.isEmpty() || (size >= 0 && size != bytes.size.toLong())) throw IOException("图片下载不完整")
    return bytes
}

internal fun previewSampleSize(width: Int, height: Int): Int {
    require(width > 0 && height > 0)
    var sample = 1
    while ((width.toLong() / sample) * (height.toLong() / sample) > MAX_PIXELS ||
        maxOf(width, height) / sample > 4096
    ) sample *= 2
    return sample
}

internal suspend fun fetchGalleryFrame(rawUrl: String, index: Int, count: Int): ReaderFrame = withContext(Dispatchers.IO) {
    if (!HekehuiParser.isAllowedDocumentUrl(rawUrl)) throw IOException("不支持的图片地址")
    val req = Request.Builder().url(rawUrl).header("User-Agent", "KeXiaoMiao/1.0.0 (Android)").build()
    val raw = imageHttp.newCall(req).readResponse { response ->
        if (!response.isSuccessful) throw IOException("图片加载失败")
        response.body?.readGalleryBytes() ?: throw IOException("图片为空")
    }
    currentCoroutineContext().ensureActive()
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(raw, 0, raw.size, opts)
    opts.inSampleSize = previewSampleSize(opts.outWidth, opts.outHeight)
    opts.inJustDecodeBounds = false
    val bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size, opts) ?: throw IOException("无法显示图片")
    ReaderFrame(index, count, bitmap.asImageBitmap(), raw)
}

internal suspend fun saveImageBytesToGallery(context: Context, bytes: ByteArray, rawPrefix: String): Boolean =
    withContext(Dispatchers.IO) {
        recoverable {
            val isPng = bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()
            val isWebp = bytes.size >= 12 && bytes[0] == 'R'.code.toByte() && bytes[8] == 'W'.code.toByte()
            val ext = when {
                isPng -> "png"
                isWebp -> "webp"
                else -> "jpg"
            }
            val mime = when (ext) {
                "png" -> "image/png"
                "webp" -> "image/webp"
                else -> "image/jpeg"
            }
            val safeName = rawPrefix.replace(Regex("""[^\p{L}\p{N}_-]+"""), "_").take(36).ifBlank { "kexiaomiao" }
            val fileName = "${safeName}_${System.currentTimeMillis()}.$ext"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, mime)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/科小喵")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@recoverable false
            try {
                resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: throw IOException("无法写入相册")
                currentCoroutineContext().ensureActive()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    if (resolver.update(uri, values, null, null) == 0) throw IOException("保存失败")
                }
                true
            } catch (error: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw error
            }
        }.getOrDefault(false)
    }
