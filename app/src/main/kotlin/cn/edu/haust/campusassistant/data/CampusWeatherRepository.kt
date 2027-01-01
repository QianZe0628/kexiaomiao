package cn.edu.haust.campusassistant.data

import android.os.Build
import cn.edu.haust.campusassistant.core.designsystem.TrustedAmbientWeather
import cn.edu.haust.campusassistant.core.designsystem.TrustedWeatherKind
import cn.edu.haust.scraper.campusmap.MapCampusId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 解析 Open-Meteo `current.weather_code` WMO 天气码：
 * 仅在拿到可识别的真实天气码时返回 `TrustedAmbientWeather(..., trusted = true)`，
 * 任何缺失、异常或未知码均返回 `null`，绝不伪造天气。
 */
internal fun parseOpenMeteoWeather(json: String): TrustedAmbientWeather? = runCatching {
    val root = Json.parseToJsonElement(json).jsonObject
    val current = root["current"]?.jsonObject ?: return null
    val code = current["weather_code"]?.jsonPrimitive?.intOrNull ?: return null
    val kind = when (code) {
        0, 1 -> TrustedWeatherKind.CLEAR
        2, 3, 45, 48 -> TrustedWeatherKind.CLOUDY
        in 51..67, in 80..82, in 95..99 -> TrustedWeatherKind.RAIN
        in 71..77, 85, 86 -> TrustedWeatherKind.SNOW
        else -> return null
    }
    TrustedAmbientWeather(kind = kind, trusted = true)
}.getOrNull()

/**
 * 河南科技大学双校区轻量实时天气源（免 Key Open-Meteo）：
 * - 不携带任何用户凭据或 Cookie，仅请求校区公开经纬度当前 WMO 天气码；
 * - 30 分钟内存 TTL 缓存，网络异常/超时/测试环境一律静默返回 `null`；
 * - 绝不阻塞首页或伪造天气状态。
 */
object CampusWeatherRepository {
    private const val CACHE_TTL_MS = 30L * 60L * 1000L

    private data class CacheEntry(
        val weather: TrustedAmbientWeather?,
        val fetchedAtMs: Long,
    )

    private val cache = ConcurrentHashMap<MapCampusId, CacheEntry>()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    private fun coordinatesFor(campus: MapCampusId): Pair<Double, Double> = when (campus) {
        MapCampusId.KAIYUAN -> 34.6064 to 112.4235
        MapCampusId.XIYUAN -> 34.6512 to 112.4095
    }

    suspend fun fetchCampusWeather(
        campus: MapCampusId,
        nowMs: Long = System.currentTimeMillis(),
    ): TrustedAmbientWeather? {
        if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) return null
        val cached = cache[campus]
        if (cached != null && nowMs - cached.fetchedAtMs < CACHE_TTL_MS) {
            return cached.weather
        }
        return withContext(Dispatchers.IO) {
            val (lat, lon) = coordinatesFor(campus)
            val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=weather_code"
            val result = runCatching {
                val request = Request.Builder().url(url).get().build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val body = response.body?.string() ?: return@use null
                    parseOpenMeteoWeather(body)
                }
            }.getOrNull()
            // Cache successful weather for 30 min; avoid caching transient null for long so next visit retries cleanly.
            if (result != null) {
                cache[campus] = CacheEntry(result, nowMs)
            }
            result
        }
    }

    internal fun clearCacheForTest() {
        cache.clear()
    }
}
