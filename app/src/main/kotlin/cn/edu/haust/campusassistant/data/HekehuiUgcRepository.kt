package cn.edu.haust.campusassistant.data

import android.content.Context
import cn.edu.haust.campusassistant.core.network.readResponse
import cn.edu.haust.campusassistant.core.network.recoverable
import cn.edu.haust.scraper.resources.ResourceItem
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class HekehuiUgcSubmission(
    val kind: String,
    val course: String,
    val discipline: String,
    val termYear: String,
    val materialType: String,
    val title: String,
    val courseCode: String? = null,
    val resourceLink: String? = null,
    val extractCode: String? = null,
    val aliases: List<String>? = null,
    val summary: String? = null,
    val contributor: String? = null,
)

@Serializable
data class HekehuiUgcReceipt(
    val submissionId: String = "",
    val status: String = "",
    val reason: String? = null,
    val resource: ResourceItem? = null,
    val error: String? = null,
    val editToken: String? = null,
)

@Serializable
data class LocalUgcRecord(
    val submissionId: String,
    val resourceId: String = "",
    val title: String = "",
    val course: String = "",
    val materialType: String = "",
    val contributor: String = "",
    val summary: String = "",
    val aliases: List<String> = emptyList(),
    val editToken: String = "",
    val status: String = "",
    val submittedAt: Long = 0L,
)

@Serializable
private data class UgcEditRequest(
    val resourceId: String,
    val editToken: String,
    val title: String,
    val summary: String,
    val contributor: String,
    val aliases: List<String>,
)

@Serializable
private data class UgcEditResponse(
    val ok: Boolean = false,
    val resource: ResourceItem? = null,
    val error: String? = null,
)

@Serializable
data class HekehuiUgcReportResult(
    val ok: Boolean = false,
    val quarantined: Boolean = false,
    val message: String = "",
    val error: String? = null,
)

@Serializable
private data class UgcReportRequest(
    val resourceId: String,
    val reason: String,
    val detail: String = "",
)

@Serializable
private data class UgcCatalog(val resources: List<ResourceItem>)

@Singleton
class HekehuiUgcRepository @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("kexiaomiao_hekehui_ugc", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    // This client has no school CookieJar, interceptors, or authenticator.
    private val http = OkHttpClient.Builder()
        .followRedirects(false)
        .callTimeout(60, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    private val cacheLock = Mutex()
    private val _resources = MutableStateFlow(
        prefs.getString("published", null)?.let {
            runCatching { json.decodeFromString<UgcCatalog>(it).resources }.getOrNull()
        }.orEmpty(),
    )
    val resources = _resources.asStateFlow()

    private val _mySubmissions = MutableStateFlow(
        prefs.getString("my_submissions_v1", null)?.let {
            runCatching { json.decodeFromString<List<LocalUgcRecord>>(it) }.getOrNull()
        }.orEmpty(),
    )
    val mySubmissions = _mySubmissions.asStateFlow()

    fun savedContributorNickname(): String = prefs.getString("contributor_nickname_v1", "").orEmpty()

    fun saveContributorNickname(name: String) {
        val clean = name.trim().take(24)
        if (clean.isNotEmpty()) {
            prefs.edit().putString("contributor_nickname_v1", clean).apply()
        }
    }

    suspend fun syncPublished(): Boolean = withContext(Dispatchers.IO) {
        cacheLock.withLock {
            recoverable {
                val request = Request.Builder()
                    .url("https://files.luoyangcampus.cn/ugc-catalog.json")
                    .header("Accept", "application/json")
                    .cacheControl(CacheControl.FORCE_NETWORK)
                    .build()
                val call = http.newCall(request)
                call.timeout().timeout(8, TimeUnit.SECONDS)
                val published = call.readResponse { response ->
                    when (response.code) {
                        200 -> json.decodeFromString<UgcCatalog>(response.body?.string().orEmpty()).resources
                        404 -> emptyList()
                        else -> throw IOException("投稿目录读取失败（HTTP ${response.code}）")
                    }
                }
                savePublished(published.filter(::isPublishedResource).distinctBy { it.id })
            }.isSuccess
        }
    }

    suspend fun submit(payload: HekehuiUgcSubmission): Result<HekehuiUgcReceipt> = withContext(Dispatchers.IO) {
        recoverable {
            val request = Request.Builder()
                .url("https://ugc.luoyangcampus.cn/api/ugc/submit")
                .post(json.encodeToString(payload).toRequestBody("application/json".toMediaType()))
                .build()
            val receipt = http.newCall(request).readResponse { response ->
                val parsed = runCatching { json.decodeFromString<HekehuiUgcReceipt>(response.body?.string().orEmpty()) }.getOrNull()
                if (!response.isSuccessful || parsed == null || parsed.submissionId.isBlank()) {
                    throw UgcSubmissionException(parsed?.error ?: "投稿提交失败（HTTP ${response.code}）")
                }
                parsed
            }
            payload.contributor?.takeIf { it.isNotBlank() }?.let { saveContributorNickname(it) }
            if (receipt.status == "published") {
                receipt.resource?.takeIf(::isPublishedResource)?.let { resource ->
                    cacheLock.withLock {
                        savePublished(listOf(resource) + _resources.value.filterNot { it.id == resource.id })
                    }
                }
            }
            if (receipt.status != "rejected") {
                val record = LocalUgcRecord(
                    submissionId = receipt.submissionId,
                    resourceId = receipt.resource?.id.orEmpty(),
                    title = receipt.resource?.title?.ifBlank { payload.title } ?: payload.title,
                    course = payload.course,
                    materialType = payload.materialType,
                    contributor = payload.contributor.orEmpty(),
                    summary = payload.summary.orEmpty(),
                    aliases = payload.aliases.orEmpty(),
                    editToken = receipt.editToken.orEmpty(),
                    status = receipt.status,
                    submittedAt = System.currentTimeMillis(),
                )
                saveMySubmissions((listOf(record) + _mySubmissions.value.filterNot { it.submissionId == record.submissionId }).take(50))
            }
            receipt
        }.recoverCatching { failure ->
            if (failure is IOException && failure !is UgcSubmissionException) {
                throw IOException("投稿服务暂不可用，请稍后重试或复制发群审核")
            }
            throw failure
        }
    }

    suspend fun reportResource(resourceId: String, reason: String, detail: String = ""): Result<HekehuiUgcReportResult> =
        withContext(Dispatchers.IO) {
            recoverable {
                val payload = UgcReportRequest(
                    resourceId = resourceId.trim(),
                    reason = reason.trim(),
                    detail = detail.trim().take(300),
                )
                val request = Request.Builder()
                    .url("https://ugc.luoyangcampus.cn/api/ugc/report")
                    .post(json.encodeToString(payload).toRequestBody("application/json".toMediaType()))
                    .build()
                http.newCall(request).readResponse { response ->
                    val raw = response.body?.string().orEmpty()
                    val parsed = runCatching { json.decodeFromString<HekehuiUgcReportResult>(raw) }.getOrNull()
                    if (!response.isSuccessful) {
                        throw UgcSubmissionException(parsed?.error ?: parsed?.message ?: "举报提交失败（HTTP ${response.code}）")
                    }
                    parsed ?: HekehuiUgcReportResult(ok = true, message = "已提交举报，感谢共同维护资料库")
                }
            }
        }

    suspend fun editPublished(
        resourceId: String,
        editToken: String,
        title: String,
        summary: String,
        contributor: String,
        aliases: List<String>,
    ): Result<ResourceItem?> = withContext(Dispatchers.IO) {
        recoverable {
            val payload = UgcEditRequest(
                resourceId = resourceId.trim(),
                editToken = editToken.trim(),
                title = title.trim(),
                summary = summary.trim(),
                contributor = contributor.trim(),
                aliases = aliases.map(String::trim).filter(String::isNotEmpty),
            )
            val request = Request.Builder()
                .url("https://ugc.luoyangcampus.cn/api/ugc/edit")
                .post(json.encodeToString(payload).toRequestBody("application/json".toMediaType()))
                .build()
            val updated = http.newCall(request).readResponse { response ->
                val raw = response.body?.string().orEmpty()
                val parsed = runCatching { json.decodeFromString<UgcEditResponse>(raw) }.getOrNull()
                if (!response.isSuccessful || parsed?.ok == false) {
                    throw UgcSubmissionException(parsed?.error ?: "编辑保存失败（HTTP ${response.code}）")
                }
                parsed?.resource
            }
            if (contributor.isNotBlank()) saveContributorNickname(contributor)
            if (updated != null && isPublishedResource(updated)) {
                cacheLock.withLock {
                    savePublished(listOf(updated) + _resources.value.filterNot { it.id == updated.id })
                }
            }
            val updatedRecords = _mySubmissions.value.map { rec ->
                if (rec.resourceId == resourceId) {
                    rec.copy(
                        title = updated?.title?.ifBlank { title } ?: title,
                        summary = summary.trim(),
                        contributor = contributor.trim(),
                        aliases = payload.aliases,
                    )
                } else rec
            }
            saveMySubmissions(updatedRecords)
            updated
        }
    }

    private fun saveMySubmissions(records: List<LocalUgcRecord>) {
        prefs.edit().putString("my_submissions_v1", json.encodeToString(records)).apply()
        _mySubmissions.value = records
    }

    private fun savePublished(resources: List<ResourceItem>) {
        prefs.edit().putString("published", json.encodeToString(UgcCatalog(resources))).apply()
        _resources.value = resources
    }

    private fun isAllowedUploadUrl(rawUrl: String): Boolean {
        val url = rawUrl.toHttpUrlOrNull() ?: return false
        val path = url.encodedPath.lowercase()
        return url.isHttps && url.host == "files.luoyangcampus.cn" && url.port == 443 &&
            url.username.isEmpty() && url.password.isEmpty() && path.startsWith("/uploads/") &&
            listOf("..", "%2e", "%5c", "/pending/", "/quarantine/").none { it in path }
    }

    private fun isPublishedResource(resource: ResourceItem): Boolean {
        if (resource.id.isBlank() || resource.title.isBlank()) return false
        val mainOk = isAllowedUploadUrl(resource.r2Url)
        val imagesOk = resource.images.isNotEmpty() && resource.images.all { isAllowedUploadUrl(it.url) }
        return mainOk || imagesOk
    }
}

private class UgcSubmissionException(message: String) : IOException(message)
