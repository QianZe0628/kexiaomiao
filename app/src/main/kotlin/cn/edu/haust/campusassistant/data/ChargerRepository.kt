package cn.edu.haust.campusassistant.data

import android.content.Context
import android.os.Build
import cn.edu.haust.campusassistant.BuildConfig
import cn.edu.haust.campusassistant.core.network.readResponse
import cn.edu.haust.campusassistant.core.network.recoverable
import cn.edu.haust.scraper.chargers.ChargerCore
import cn.edu.haust.scraper.chargers.ChargerSiteDetailResponse
import cn.edu.haust.scraper.chargers.ChargerSiteRow
import cn.edu.haust.scraper.chargers.ChargerStationListResponse
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class ChargerAnnouncement(
    val label: String = "公告",
    val title: String,
    val imageUrl: String = "",
    val linkUrl: String = "",
)

data class ChargerSnapshot(
    val rows: List<ChargerSiteRow> = emptyList(),
    val totalStations: Int = 0,
    val totalDevices: Int = 0,
    val totalPorts: Int = 0,
    val freePorts: Int = 0,
    val chargingPorts: Int = 0,
    val ageSec: Int? = null,
    val syncedAt: String? = null,
    val stale: Boolean = false,
    val localCache: Boolean = false,
    val error: String? = null,
)

@Serializable
internal data class ChargerWatchEvent(val id: Long, val title: String, val body: String)

@Serializable
private data class ChargerWatchEvents(val items: List<ChargerWatchEvent>)

@Serializable
private data class ChargerWatchSubscription(val favKey: String)

@Serializable
private data class ChargerWatchSubscriptions(val items: List<ChargerWatchSubscription>)

@Serializable
private data class ChargerWatchPayload(
    val Key: String,
    val Provider: String,
    val Name: String,
    val AreaID: String,
    val StationIDs: List<String>,
    val Kind: String = "station",
    val StationID: String = "",
    val ConnectorID: String = "",
    val Threshold: Int = 1,
)

@Singleton
class ChargerRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
) {
    private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val authLock = Mutex()
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val http by lazy { buildHttp() }
    private val siteCache by lazy { ChargerSiteCache(File(context.cacheDir, "charge_sites")) }

    internal suspend fun cachedSite(rawName: String, provider: String): ChargerSiteDetailResponse? =
        withContext(Dispatchers.IO) { siteCache.read(provider, rawName) }

    private val _snapshot = MutableStateFlow(loadCachedSnapshot())
    val snapshot: StateFlow<ChargerSnapshot> = _snapshot.asStateFlow()

    private val _favorites = MutableStateFlow(readFavorites())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    private val _announcements = MutableStateFlow(loadCachedAnnouncements())
    val announcements: StateFlow<List<ChargerAnnouncement>> = _announcements.asStateFlow()

    fun toggleFavorite(key: String) {
        if (key.isBlank()) return
        val next = _favorites.value.toMutableSet().apply {
            if (!add(key)) remove(key)
        }
        _favorites.value = next
        prefs.edit().putString(KEY_FAVORITES, json.encodeToString(next.toList())).apply()
    }

    suspend fun fetchStations(
        userLat: Double? = null,
        userLng: Double? = null,
        poll: Boolean = false,
    ): ChargerSnapshot = withContext(Dispatchers.IO) {
        if (prefs.getBoolean(KEY_REVOKED, false)) {
            return@withContext _snapshot.value.copy(localCache = true, error = "设备授权已被吊销")
                .also { _snapshot.value = it }
        }
        try {
            val distributed = fetchDistributedStationsRaw(poll = poll)
            val (raw, parsed) = distributed ?: run {
                val path = if (poll) "/stations?slim=1&poll=1" else "/stations?slim=1"
                val source = authedGet(path, poll = poll)
                source to (stationList(source) ?: throw IOException("充电站数据格式异常"))
            }
            val snap = toSnapshot(parsed, userLat, userLng, localCache = false)
            if (parsed.items.isNotEmpty() && snap.rows.isEmpty()) throw IOException("站点不可用")
            currentCoroutineContext().ensureActive()
            _snapshot.value = snap
            prefs.edit().putString(KEY_LAST_STATIONS_JSON, raw).apply()
            snap
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            val fallback = _snapshot.value.copy(
                localCache = true,
                error = if (prefs.getBoolean(KEY_REVOKED, false)) "设备授权已被吊销" else "充电站暂时无法更新",
            )
            _snapshot.value = fallback
            fallback
        }
    }

    /** Keep valid zero counts. A missing response body is not evidence that all sites closed. */
    private fun stationList(raw: String): ChargerStationListResponse? {
        val parsed = ChargerCore.parseStationListJson(raw) ?: return null
        if (parsed.items.isEmpty() && (parsed.total > 0 || org.json.JSONObject(raw).optJSONArray("items") == null)) return null
        return parsed
    }

    suspend fun fetchSiteDetail(rawName: String, provider: String): Result<ChargerSiteDetailResponse> =
        withContext(Dispatchers.IO) {
            if (prefs.getBoolean(KEY_REVOKED, false)) {
                return@withContext Result.failure(IOException("设备授权已被吊销"))
            }
            recoverable {
                val encName = URLEncoder.encode(rawName, "UTF-8")
                val encProv = URLEncoder.encode(provider, "UTF-8")
                val raw = authedGet("/site?name=$encName&provider=$encProv", poll = false)
                val detail = ChargerCore.parseSiteDetailJson(raw) ?: throw IOException("站点详情解析失败")
                if (detail.devices.isEmpty() && org.json.JSONObject(raw).optJSONArray("devices") == null) {
                    throw IOException("未返回站点明细")
                }
                currentCoroutineContext().ensureActive()
                siteCache.write(provider, rawName, detail)
                detail
            }
        }

    suspend fun fetchAnnouncements(): List<ChargerAnnouncement> = withContext(Dispatchers.IO) {
        if (prefs.getBoolean(KEY_REVOKED, false)) return@withContext _announcements.value
        recoverable {
            val raw = authedGet("/app/config", poll = false)
            val items = parseAnnouncements(raw)
            _announcements.value = items
            prefs.edit().putString(KEY_LAST_ANNOUNCEMENTS, json.encodeToString(items)).apply()
            items
        }.getOrElse { _announcements.value }
    }

    private suspend fun fetchDistributedStationsRaw(poll: Boolean): Pair<String, ChargerStationListResponse>? {
        return recoverable {
            val routeRaw = authedGet("/station-read/route?slim=1", poll = poll)
            val obj = org.json.JSONObject(routeRaw)
            val url = obj.optString("url").trim()
            val ticket = obj.optString("ticket").trim()
            if (url !in STATION_READ_URLS || ticket.isBlank() || ticket.length > 640) return null
            val edgeHttp = client.newBuilder()
                .cookieJar(CookieJar.NO_COOKIES)
                .followRedirects(false)
                .connectTimeout(3500, TimeUnit.MILLISECONDS)
                .readTimeout(4000, TimeUnit.MILLISECONDS)
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("X-Station-Read-Grant", ticket)
                .get()
                .build()
            edgeHttp.newCall(req).readResponse { resp ->
                if (resp.code != 200) return@readResponse null
                val body = resp.body?.string().orEmpty()
                val ageSec = runCatching { org.json.JSONObject(body).optInt("ageSec", -1) }.getOrDefault(-1)
                if (ageSec < 0 || ageSec >= STATION_READ_MAX_AGE_SEC) return@readResponse null
                stationList(body)?.let { body to it }
            }
        }.getOrNull()
    }

    private fun parseAnnouncements(raw: String): List<ChargerAnnouncement> {
        val root = org.json.JSONObject(raw)
        val out = mutableListOf<ChargerAnnouncement>()
        val carousel = root.optJSONObject("carousel")
        if (carousel?.optBoolean("enabled", false) == true) {
            val arr = carousel.optJSONArray("items")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val title = item.optString("title").trim()
                    val image = sanitizeHttpsUrl(item.optString("image").trim())
                    val link = sanitizeHttpsUrl(item.optString("link").trim())
                    if (title.isEmpty() && image.isEmpty()) continue
                    val label = if (item.has("campaignId") && item.optLong("campaignId", 0L) > 0L) "活动" else "公告"
                    out += ChargerAnnouncement(label = label, title = title, imageUrl = image, linkUrl = link)
                }
            }
        }
        val notice = root.optJSONObject("announcement")
        val noticeText = notice?.optString("text")?.trim().orEmpty()
        if (noticeText.isNotEmpty()) {
            val noticeLink = sanitizeHttpsUrl(notice?.optString("link")?.trim().orEmpty())
            out.add(0, ChargerAnnouncement(label = "公告", title = noticeText, linkUrl = noticeLink))
        }
        return out.take(8)
    }

    private fun sanitizeHttpsUrl(url: String): String {
        if (url.isBlank()) return ""
        return if (url.startsWith("https://", ignoreCase = true)) url
        else if (url.startsWith("/")) "https://charge.qianze.top$url"
        else ""
    }

    private fun loadCachedAnnouncements(): List<ChargerAnnouncement> = runCatching {
        prefs.getString(KEY_LAST_ANNOUNCEMENTS, null)?.let {
            json.decodeFromString<List<ChargerAnnouncement>>(it)
        }
    }.getOrNull().orEmpty()

    internal suspend fun watchedStationKeys(): Result<Set<String>> = withContext(Dispatchers.IO) {
        recoverable { readWatchKeys() }
    }

    internal suspend fun setStationWatch(row: ChargerSiteRow, enable: Boolean): Result<Set<String>> =
        withContext(Dispatchers.IO) {
            recoverable {
                if (ChargerCore.favKeyOf(row.provider, row.rawName, row.areaId).isEmpty() || row.key.length > 255) {
                    throw IOException("该站点缺少有效标识，无法订阅提醒")
                }
                if (enable) {
                    val payload = ChargerWatchPayload(row.key, row.provider, row.rawName, row.areaId, row.stationIds)
                    authedRequest(WATCH_PATH, method = "POST", payload = json.encodeToString(payload).toRequestBody(jsonMedia))
                } else {
                    authedRequest("$WATCH_PATH?key=${URLEncoder.encode(row.key, "UTF-8")}", method = "DELETE")
                }
                readWatchKeys()
            }
        }

    internal suspend fun pendingWatchEvents(): List<ChargerWatchEvent> = withContext(Dispatchers.IO) {
        json.decodeFromString<ChargerWatchEvents>(authedGet("/notify/pending", poll = false)).items
            .filter { it.id > 0 && it.title.isNotBlank() }
    }

    internal suspend fun acknowledgeWatchEvents(ids: List<Long>) = withContext(Dispatchers.IO) {
        if (ids.isNotEmpty()) {
            val payload = json.encodeToString(mapOf("ids" to ids.take(100))).toRequestBody(jsonMedia)
            authedRequest("/notify/pending/ack", method = "POST", payload = payload)
        }
    }

    private suspend fun readWatchKeys(): Set<String> =
        json.decodeFromString<ChargerWatchSubscriptions>(authedGet(WATCH_PATH, poll = false))
            .items.map { it.favKey }.filter(String::isNotBlank).toSet()

    private suspend fun authedGet(path: String, poll: Boolean): String = authedRequest(path, poll = poll)

    private suspend fun authedRequest(
        path: String,
        poll: Boolean = false,
        method: String = "GET",
        payload: RequestBody? = null,
        retried: Boolean = false,
    ): String {
        if (prefs.getBoolean(KEY_REVOKED, false)) throw IOException("设备授权已被吊销")
        val token = ensureToken()
        val req = Request.Builder()
            .url("${ChargerCore.API_BASE}$path")
            .header("Accept", "application/json")
            .header("User-Agent", CLIENT_UA)
            .header("X-Client-Source", "kexiaomiao-android")
            .header("Authorization", "Bearer $token")
            .method(method, payload)
            .apply { if (poll) header("X-Poll", "1") }
            .build()
        val (status, body) = http.newCall(req).readResponse { it.code to it.body?.string().orEmpty() }
        if (status in 200..299) return body
        val code = extractErrorCode(body)
        if ((status == 401 || status == 403) && code == "DEVICE_REVOKED") {
            authLock.withLock { prefs.edit().putBoolean(KEY_REVOKED, true).remove(KEY_TOKEN).apply() }
            throw IOException("设备授权已被吊销")
        }
        if (!retried && status == 401 && (code == "DEVICE_TOKEN_REQUIRED" || code == "DEVICE_INVALID")) {
            authLock.withLock {
                val current = prefs.getString(KEY_TOKEN, null)
                if (current.isNullOrBlank() || current == token) {
                    prefs.edit().remove(KEY_TOKEN).apply()
                    registerDeviceLocked()
                }
            }
            return authedRequest(path, poll, method, payload, retried = true)
        }
        throw IOException("充电接口请求失败（HTTP $status）")
    }

    private suspend fun ensureToken(): String {
        prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() }?.let { return it }
        return authLock.withLock {
            prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() } ?: registerDeviceLocked()
        }
    }

    private suspend fun registerDeviceLocked(): String {
        if (prefs.getBoolean(KEY_REVOKED, false)) throw IOException("设备授权已被吊销")
        val uid = prefs.getString(KEY_UID, null)?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString().lowercase()
        val model = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(128).ifBlank { "Android" }
        val payload = """{"deviceUid":"$uid","platform":"android","deviceModel":"${model.replace("\"", "")}","appVersion":"${BuildConfig.VERSION_NAME}"}"""
        val req = Request.Builder()
            .url("${ChargerCore.API_BASE}/devices/register")
            .header("Accept", "application/json")
            .header("User-Agent", CLIENT_UA)
            .header("X-Client-Source", "kexiaomiao-android")
            .post(payload.toRequestBody(jsonMedia))
            .build()
        return http.newCall(req).readResponse { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("充电设备注册失败（HTTP ${resp.code}）")
            val obj = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            val token = (obj?.get("deviceToken") as? JsonPrimitive)?.content.orEmpty()
            if (token.isBlank()) throw IOException("充电设备凭证无效")
            if (prefs.getBoolean(KEY_REVOKED, false)) throw IOException("设备授权已被吊销")
            prefs.edit().putString(KEY_UID, uid).putString(KEY_TOKEN, token).apply()
            token
        }
    }

    private fun extractErrorCode(body: String): String = runCatching {
        val obj = Json.parseToJsonElement(body) as? JsonObject
        obj?.get("code")?.jsonPrimitive?.content.orEmpty()
    }.getOrDefault("")

    private fun toSnapshot(
        parsed: ChargerStationListResponse,
        userLat: Double?,
        userLng: Double?,
        localCache: Boolean,
    ): ChargerSnapshot {
        val rows = ChargerCore.groupStations(parsed.items, userLat, userLng)
        return ChargerSnapshot(
            rows = rows,
            totalStations = rows.size,
            totalDevices = parsed.items.size,
            totalPorts = if (parsed.totalPorts > 0) parsed.totalPorts else rows.sumOf { it.totalPorts },
            freePorts = if (parsed.freePorts > 0 || rows.isEmpty()) parsed.freePorts else rows.sumOf { it.freePorts },
            chargingPorts = if (parsed.chargingPorts > 0 || rows.isEmpty()) parsed.chargingPorts else rows.sumOf { it.chargingPorts },
            ageSec = parsed.ageSec,
            syncedAt = parsed.syncedAt ?: parsed.cachedAt,
            stale = parsed.stale,
            localCache = localCache,
        )
    }

    private fun loadCachedSnapshot(): ChargerSnapshot {
        val raw = prefs.getString(KEY_LAST_STATIONS_JSON, null) ?: return ChargerSnapshot()
        val parsed = ChargerCore.parseStationListJson(raw) ?: return ChargerSnapshot()
        return toSnapshot(parsed, null, null, localCache = true)
    }

    private fun readFavorites(): Set<String> = runCatching {
        prefs.getString(KEY_FAVORITES, null)?.let { json.decodeFromString<List<String>>(it).toSet() }
    }.getOrNull().orEmpty()

    private fun buildHttp(): OkHttpClient = client.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .build()

    private companion object {
        const val PREFS_NAME = "kexiaomiao_charge_device"
        const val KEY_UID = "device_uid"
        const val KEY_TOKEN = "device_token"
        const val KEY_REVOKED = "device_revoked"
        const val KEY_LAST_STATIONS_JSON = "last_stations_json"
        const val KEY_LAST_ANNOUNCEMENTS = "last_announcements_json"
        const val KEY_FAVORITES = "charge_favorites"
        const val WATCH_PATH = "/notify/subscriptions"
        const val STATION_READ_MAX_AGE_SEC = 300
        val STATION_READ_URLS = setOf(
            "https://charge-read-1160.qianze.top/v1/stations",
            "https://charge-read-1101.qianze.top/v1/stations",
            "https://charge-read-1307.qianze.top/v1/stations",
            "https://charge-read-9028.qianze.top/v1/stations",
        )
        val CLIENT_UA = "KeXiaoMiao/${BuildConfig.VERSION_NAME} (Android)"
    }
}
