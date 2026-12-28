package cn.edu.haust.campusassistant.data

import android.content.Context
import cn.edu.haust.scraper.resources.CampusCatalog
import cn.edu.haust.scraper.resources.GpaCourseEntry
import cn.edu.haust.scraper.resources.HekehuiParser
import cn.edu.haust.scraper.resources.ResourceItem
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request

data class HekehuiSyncOutcome(
    val catalog: CampusCatalog,
    val note: String,
    val error: String? = null,
)

@Singleton
class HekehuiRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
) {
    private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Volatile
    private var lastSyncMs: Long = 0L

    private val _catalog = MutableStateFlow(loadInitialCatalog())
    val catalog: StateFlow<CampusCatalog> = _catalog.asStateFlow()

    private val _favorites = MutableStateFlow(readFavorites())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    private val _gpaCourses = MutableStateFlow(readGpaCourses())
    val gpaCourses: StateFlow<List<GpaCourseEntry>> = _gpaCourses.asStateFlow()

    fun shouldAutoSync(): Boolean = System.currentTimeMillis() - lastSyncMs >= SYNC_COOLDOWN_MS

    suspend fun syncCatalog(force: Boolean = false): HekehuiSyncOutcome = withContext(Dispatchers.IO) {
        val cachedEtag = prefs.getString(KEY_ETAG, null)
        val reqBuilder = Request.Builder()
            .url(HekehuiParser.CATALOG_ENDPOINT)
            .header("Accept", "application/json")
        if (!force && !cachedEtag.isNullOrBlank()) {
            reqBuilder.header("If-None-Match", cachedEtag)
        }
        val http = client.newBuilder()
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
        try {
            http.newCall(reqBuilder.build()).execute().use { resp ->
                lastSyncMs = System.currentTimeMillis()
                val nextEtag = resp.header("ETag") ?: cachedEtag
                if (resp.code == 304) {
                    if (!nextEtag.isNullOrBlank()) prefs.edit().putString(KEY_ETAG, nextEtag).apply()
                    return@withContext HekehuiSyncOutcome(_catalog.value, "已是最新")
                }
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val parsed = HekehuiParser.parseCatalogJson(body)
                    if (parsed != null) {
                        _catalog.value = parsed
                        prefs.edit()
                            .putString(KEY_CATALOG, body)
                            .apply { if (!nextEtag.isNullOrBlank()) putString(KEY_ETAG, nextEtag) }
                            .apply()
                        return@withContext HekehuiSyncOutcome(parsed, "已同步最新")
                    }
                }
                HekehuiSyncOutcome(_catalog.value, "离线缓存", "HTTP ${resp.code}")
            }
        } catch (e: IOException) {
            HekehuiSyncOutcome(_catalog.value, "离线缓存", e.message ?: "网络暂不可用，已展示缓存资料")
        }
    }

    suspend fun downloadDocumentToCache(resource: ResourceItem): Result<File> = withContext(Dispatchers.IO) {
        if (!HekehuiParser.isAllowedDocumentUrl(resource.r2Url)) {
            return@withContext Result.failure(IllegalArgumentException("不支持的文档来源地址"))
        }
        val dir = File(context.cacheDir, "hekehui_docs").apply { mkdirs() }
        val ext = resource.fileType.lowercase().takeIf { it == "pdf" || it == "docx" } ?: "pdf"
        val safeId = resource.id.replace(Regex("""[^a-zA-Z0-9_-]"""), "_").ifBlank { "doc" }
        val target = File(dir, "$safeId.$ext")
        if (target.exists() && target.length() > 0L) {
            return@withContext Result.success(target)
        }
        val http = client.newBuilder()
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
        runCatching {
            val req = Request.Builder().url(resource.r2Url).build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("文件拉取失败（HTTP ${resp.code}）")
                val body = resp.body ?: throw IOException("文档内容为空")
                val tmp = File(dir, "$safeId.$ext.tmp")
                try {
                    var written = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(tmp).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                written += read
                                if (written > MAX_DOC_BYTES) throw IOException("文档体积超过 50 MB 安全限制")
                                output.write(buf, 0, read)
                            }
                            output.fd.sync()
                        }
                    }
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                    }
                    pruneDocumentCache(dir, keep = target)
                    target
                } catch (e: Throwable) {
                    tmp.delete()
                    throw e
                }
            }
        }
    }

    fun toggleFavorite(id: String) {
        val next = _favorites.value.toMutableSet().apply {
            if (!add(id)) remove(id)
        }
        _favorites.value = next
        prefs.edit().putString(KEY_FAVORITES, json.encodeToString(next.toList())).apply()
    }

    fun addGpaCourse(name: String, credits: Double, score: Double) {
        val entry = GpaCourseEntry(
            id = "gpa-${System.currentTimeMillis()}",
            name = name,
            credits = credits,
            score = score,
        )
        val next = listOf(entry) + _gpaCourses.value
        _gpaCourses.value = next
        prefs.edit().putString(KEY_GPA_COURSES, json.encodeToString(next)).apply()
    }

    fun removeGpaCourse(id: String) {
        val next = _gpaCourses.value.filterNot { it.id == id }
        _gpaCourses.value = next
        prefs.edit().putString(KEY_GPA_COURSES, json.encodeToString(next)).apply()
    }

    private fun loadInitialCatalog(): CampusCatalog {
        prefs.getString(KEY_CATALOG, null)?.let { raw ->
            HekehuiParser.parseCatalogJson(raw)?.let { return it }
        }
        return runCatching {
            context.assets.open("hekehui/catalog.json").bufferedReader().use { it.readText() }
        }.getOrNull()?.let(HekehuiParser::parseCatalogJson) ?: CampusCatalog()
    }

    private fun readFavorites(): Set<String> = runCatching {
        prefs.getString(KEY_FAVORITES, null)?.let { json.decodeFromString<List<String>>(it).toSet() }
    }.getOrNull().orEmpty()

    private fun readGpaCourses(): List<GpaCourseEntry> = runCatching {
        prefs.getString(KEY_GPA_COURSES, null)?.let { json.decodeFromString<List<GpaCourseEntry>>(it) }
    }.getOrNull().orEmpty()

    private fun pruneDocumentCache(dir: File, keep: File) {
        val files = dir.listFiles()
            ?.filter { it.isFile && it != keep }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        var totalBytes = keep.length()
        files.forEachIndexed { idx, file ->
            totalBytes += file.length()
            if (idx >= MAX_CACHED_DOCS || totalBytes > MAX_CACHE_TOTAL_BYTES) {
                file.delete()
            }
        }
    }

    private companion object {
        const val PREFS_NAME = "kexiaomiao_hekehui_prefs"
        const val KEY_CATALOG = "catalog_json"
        const val KEY_ETAG = "catalog_etag"
        const val KEY_FAVORITES = "favorites_json"
        const val KEY_GPA_COURSES = "gpa_courses_json"
        const val SYNC_COOLDOWN_MS = 5 * 60_000L
        const val MAX_DOC_BYTES = 50L * 1024L * 1024L
        const val MAX_CACHED_DOCS = 25
        const val MAX_CACHE_TOTAL_BYTES = 150L * 1024L * 1024L
    }
}
