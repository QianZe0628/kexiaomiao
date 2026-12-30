package cn.edu.haust.scraper.chargers

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Instant

@Serializable
data class ChargerConnector(
    val connectorId: String = "",
    val status: String = "UNKNOWN",
    val power: Double? = null,
    val elapsedMinutes: Double? = null,
    val chargingSince: String? = null,
    val remainingMinutes: Double? = null,
)

@Serializable
data class ChargerJump(
    val name: String? = null,
    val appId: String? = null,
)

@Serializable
data class ChargerStationItem(
    val provider: String = "",
    val stationId: String = "",
    val name: String = "",
    val areaId: String? = null,
    val zone: String? = null,
    val totalPorts: Int? = null,
    val freePorts: Int? = null,
    val chargingPorts: Int? = null,
    val lat: Double? = null,
    val lng: Double? = null,
    val distanceMeters: Double? = null,
    val online: Boolean? = null,
    val syncedAt: String? = null,
    val connectors: List<ChargerConnector>? = null,
    val maxElapsedMinutes: Double? = null,
    val jump: ChargerJump? = null,
)

@Serializable
data class ChargerStationListResponse(
    val ageSec: Int? = null,
    val cachedAt: String? = null,
    val chargingPorts: Int = 0,
    val freePorts: Int = 0,
    val items: List<ChargerStationItem> = emptyList(),
    val stale: Boolean = false,
    val syncedAt: String? = null,
    val total: Int = 0,
    val totalPorts: Int = 0,
)

@Serializable
data class ChargerSiteDetailResponse(
    val name: String = "",
    val provider: String = "",
    val totalPorts: Int = 0,
    val freePorts: Int = 0,
    val chargingPorts: Int = 0,
    val generatedAt: String? = null,
    val devices: List<ChargerStationItem> = emptyList(),
)

data class ChargerSiteRow(
    val key: String,
    val provider: String,
    val providerName: String,
    val name: String,
    val rawName: String,
    val areaId: String,
    val zoneLabel: String?,
    val deviceCount: Int,
    val totalPorts: Int,
    val freePorts: Int,
    val chargingPorts: Int,
    val maxElapsedMinutes: Int?,
    val distanceMeters: Int?,
    val lat: Double?,
    val lng: Double?,
    val full: Boolean,
    val stationIds: List<String> = emptyList(),
    val jump: ChargerJump? = null,
)

@Serializable
data class ChargerAnnouncementItem(val title: String, val imageUrl: String = "", val linkUrl: String = "",
    val label: String = "notice", val campaignId: Long? = null, val adSlot: Int? = null)

@Serializable
data class ChargerSiteContentItem(
    val bannerImage: String = "", val bannerTitle: String = "", val rate: String = "",
    val rateDetails: List<String> = emptyList(), val noticeImage: String = "", val noticeTitle: String = "充电须知",
    val noticeLines: List<String> = emptyList(),
)

@Serializable
data class ChargerAppConfig(
    val announcements: List<ChargerAnnouncementItem> = emptyList(),
    val siteContent: ChargerSiteContentItem = ChargerSiteContentItem(),
    val siteContentByProvider: Map<String, ChargerSiteContentItem> = emptyMap(),
) {
    fun siteContentFor(provider: String): ChargerSiteContentItem = siteContentByProvider[provider] ?: siteContent
}

data class ChargeDescription(
    val minutes: Int?, val percent: Int, val overtime: Boolean, val elapsed: String, val remaining: String, val sub: String,
)

enum class ChargerSortMode(val label: String) {
    DISTANCE("距离"),
    FREE("空闲数"),
    ELAPSED("已充时长"),
}

object ChargerCore {
    const val API_BASE = "https://charge.qianze.top/api/v1"
    const val CAP_MINUTES = 720
    const val UNKNOWN_DISTANCE = 999_999

    val PROVIDER_ORDER = listOf("zzsx", "cdz", "leyaoyao", "isfdz")

    private val providerLabels = mapOf(
        "zzsx" to "双新电器",
        "cdz" to "充电桩平台",
        "leyaoyao" to "乐摇摇",
        "isfdz" to "大功率快充",
    )

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val ruleDorm1 = Regex("""^河科大开元校区(菁园|嘉园|乾园)(\d+)$""")
    private val ruleDorm2 = Regex("""^河科大(德园)(\d+)$""")
    private val ruleNorth = Regex("""^河科大(小北门)(大功率\d+)$""")
    private val ruleTeaching = Regex("""^河科大开元校区(致远楼|文科\d+号楼)(\d*)$""")
    private val ruleGeneric = Regex("""^河科大(?:开元校区)?(.+)$""")

    // Calibrated WGS-84 charger station centers aligned with android-kexiaomiao campus-map.ts (lat to lng).
    val CALIBRATED_CHARGER_CENTERS: Map<String, Pair<Double, Double>> = mapOf(
        "乾园1号楼" to (34.60305 to 112.42082),
        "乾园8号楼" to (34.60178 to 112.422179),
        "嘉园4号楼" to (34.605456 to 112.411112),
        "菁园1号楼" to (34.597912 to 112.411856),
        "菁园12号楼" to (34.598374 to 112.414658),
        "德园1号楼" to (34.611819 to 112.420791),
        "德园2号楼" to (34.611343 to 112.420031),
        "致远楼1" to (34.60162 to 112.41195),
        "致远楼2" to (34.60162 to 112.41230),
        "小北门大功率1" to (34.607294 to 112.410467),
        "小北门大功率2" to (34.607429 to 112.410655),
        "小北门大功率3" to (34.607584 to 112.410835),
    )

    fun providerLabel(provider: String): String = providerLabels[provider] ?: provider.ifBlank { "未知平台" }

    fun displayName(rawName: String): String {
        val name = rawName.trim()
        if (name.isEmpty()) return "未知点位"
        ruleDorm1.matchEntire(name)?.let { return "${it.groupValues[1]}${it.groupValues[2]}号楼" }
        ruleDorm2.matchEntire(name)?.let { return "${it.groupValues[1]}${it.groupValues[2]}号楼" }
        ruleNorth.matchEntire(name)?.let { return "${it.groupValues[1]}${it.groupValues[2]}" }
        ruleTeaching.matchEntire(name)?.let { return "${it.groupValues[1]}${it.groupValues[2]}" }
        ruleGeneric.matchEntire(name)?.let { return it.groupValues[1] }
        return name
    }

    fun zoneLabel(zone: String?): String? = when (zone) {
        "north" -> "北区"
        "south" -> "南区"
        else -> null
    }

    fun zoneDetailLabel(zone: String?): String? = when (zone) {
        "north" -> "北侧区"
        "south" -> "南侧区"
        else -> null
    }

    fun favKeyOf(provider: String, rawName: String, areaId: String? = null): String {
        if (provider.isBlank() || rawName.isBlank()) return ""
        return "$provider|$rawName|${areaId.orEmpty()}"
    }

    fun notifyPortKeyOf(provider: String, stationId: String, connectorId: String?): String =
        if (provider.isEmpty() || stationId.isEmpty() || connectorId.isNullOrEmpty()) ""
        else "port:$provider:$stationId:$connectorId"

    fun pinLabel(connectorId: Any?): String = connectorId?.toString()?.ifEmpty { "—" } ?: "—"

    fun describeCharge(connector: ChargerConnector?, nowMs: Long = System.currentTimeMillis()): ChargeDescription {
        val elapsed = connector?.elapsedMinutes
        val minutes = if (elapsed != null) elapsed.takeIf { it.isFinite() && it >= 0 }?.toInt()
        else connector?.chargingSince?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            ?.let { ((nowMs - it).coerceAtLeast(0L) / 60_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() }
        if (minutes == null) return ChargeDescription(null, 0, false, "时长未知", "", "预计最多充 12 小时")
        val overtime = minutes > CAP_MINUTES
        val remaining = durationText((CAP_MINUTES - minutes).coerceAtLeast(0))
        return ChargeDescription(minutes, capProgress(minutes.toDouble()), overtime, durationText(minutes),
            if (overtime) "" else remaining, if (overtime) "已超过预计的 12 小时" else "预计最多剩余 $remaining")
    }

    fun recommendPort(connectors: List<ChargerConnector>?): String =
        connectors.orEmpty().firstOrNull { it.status == "AVAILABLE" }?.let { pinLabel(it.connectorId) }.orEmpty()

    fun deviceLongestCharging(connectors: List<ChargerConnector>?, nowMs: Long = System.currentTimeMillis()): ChargeDescription? =
        connectors.orEmpty().asSequence().filter { it.status == "CHARGING" }.map { describeCharge(it, nowMs) }
            .filter { (it.minutes ?: 0) > 0 }.maxByOrNull { it.minutes ?: 0 }

    fun validCoordinates(lat: Double?, lng: Double?): Boolean =
        lat != null && lng != null && lat.isFinite() && lng.isFinite() &&
            lat in -90.0..90.0 && lng in -180.0..180.0 &&
            !(abs(lat) < 0.001 && abs(lng) < 0.001)

    // Backend charger coordinates are GCJ-02 (Gaode/Tencent/WeChat); convert to WGS-84 to match GPS and vector maps.
    fun gcj02ToWgs84(lat: Double?, lng: Double?): Pair<Double, Double>? {
        if (!validCoordinates(lat, lng)) return null
        val la = lat!!
        val lo = lng!!
        if (lo !in 72.004..137.8347 || la !in 0.8293..55.8271) return la to lo

        val x = lo - 105.0
        val y = la - 35.0
        val shared = (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        val dLat = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x)) +
            shared + (20.0 * sin(y * PI) + 40.0 * sin(y * PI / 3.0)) * 2.0 / 3.0 +
            (160.0 * sin(y * PI / 12.0) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
        val dLng = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x)) +
            shared + (20.0 * sin(x * PI) + 40.0 * sin(x * PI / 3.0)) * 2.0 / 3.0 +
            (150.0 * sin(x * PI / 12.0) + 300.0 * sin(x * PI / 30.0)) * 2.0 / 3.0
        val a = 6378245.0
        val ee = 0.00669342162296594323
        val radLat = la / 180.0 * PI
        val sinLat = sin(radLat)
        val magic = 1.0 - ee * sinLat * sinLat
        val sqrtMagic = sqrt(magic)
        val wgsLat = la - dLat * 180.0 / (a * (1.0 - ee) / (magic * sqrtMagic) * PI)
        val wgsLng = lo - dLng * 180.0 / (a / sqrtMagic * cos(radLat) * PI)
        return wgsLat to wgsLng
    }

    fun resolveStationWgs84(displayName: String, lat: Double?, lng: Double?): Pair<Double, Double>? {
        CALIBRATED_CHARGER_CENTERS[displayName.trim()]?.let { return it }
        return gcj02ToWgs84(lat, lng)
    }

    fun withDistances(rows: List<ChargerSiteRow>, lat: Double?, lng: Double?): List<ChargerSiteRow> {
        if (!validCoordinates(lat, lng)) return rows
        return rows.map { row ->
            val stationWgs = resolveStationWgs84(row.name, row.lat, row.lng)
            if (stationWgs != null) {
                row.copy(distanceMeters = haversineMeters(lat!!, lng!!, stationWgs.first, stationWgs.second))
            } else {
                row
            }
        }
    }

    fun checkedHttpsUrl(value: String, relativeImage: Boolean = false): String {
        val text = value.trim()
        val url = if (relativeImage && text.startsWith('/') && !text.startsWith("//")) "https://charge.qianze.top$text" else text
        val uri = runCatching { java.net.URI(url) }.getOrNull()
        return url.takeIf { uri?.scheme.equals("https", ignoreCase = true) && !uri?.host.isNullOrBlank() &&
            uri?.rawUserInfo == null && '\\' !in url }.orEmpty()
    }

    fun parseAppConfig(raw: String): ChargerAppConfig? {
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        fun JsonObject?.text(key: String) = (this?.get(key) as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
        fun JsonObject?.obj(key: String) = this?.get(key) as? JsonObject
        fun lines(text: String) = text.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        val carousel = root.obj("carousel")
        val items = if (carousel.text("enabled") == "true") (carousel?.get("items") as? JsonArray).orEmpty() else emptyList()
        val announcements = items.mapNotNull { node ->
            val item = node as? JsonObject ?: return@mapNotNull null
            val title = item.text("title")
            val image = checkedHttpsUrl(item.text("image"), true)
            if (title.isEmpty() && image.isEmpty()) return@mapNotNull null
            val link = checkedHttpsUrl(item.text("link"))
            val ad = item.text("label") == "ad"
            val campaign = item.text("campaignId").toLongOrNull()?.takeIf { ad && link.isNotEmpty() && it in 1L..9_007_199_254_740_991L }
            val slot = item.text("adSlot").toIntOrNull()?.takeIf { it in 1..3 && campaign != null }
            ChargerAnnouncementItem(title, image, link, if (ad) "ad" else "notice", campaign?.takeIf { slot != null }, slot)
        }.toMutableList()
        val legacy = root.obj("announcement").text("text")
        if (legacy.isNotEmpty() && announcements.none { it.title == legacy }) announcements += ChargerAnnouncementItem(legacy)
        val banner = root.obj("siteBanner")
        val notices = root.obj("chargeNotice")
        val banners = root.obj("siteBannerByProvider")
        val providerNotices = root.obj("chargeNoticeByProvider")
        fun content(b: JsonObject?, n: JsonObject?) = ChargerSiteContentItem(
            checkedHttpsUrl(b.text("url"), true), b.text("title"), b.text("rate"), lines(b.text("rateDetail")),
            checkedHttpsUrl(n.text("image"), true), n.text("title").ifBlank { "充电须知" }, lines(n.text("text")))
        val providers = (banners?.keys.orEmpty() + providerNotices?.keys.orEmpty()).associateWith { provider ->
            content(banners.obj(provider) ?: banner, providerNotices.obj(provider) ?: notices)
        }
        return ChargerAppConfig(announcements, content(banner, notices), providers)
    }

    fun parseStationListJson(rawJson: String): ChargerStationListResponse? = try {
        (json.parseToJsonElement(rawJson) as? JsonObject)?.takeIf { it["items"] is JsonArray }
            ?.let { json.decodeFromString<ChargerStationListResponse>(rawJson) }
    } catch (_: SerializationException) {
        null
    }

    fun parseSiteDetailJson(rawJson: String): ChargerSiteDetailResponse? = try {
        (json.parseToJsonElement(rawJson) as? JsonObject)?.takeIf { it["devices"] is JsonArray }
            ?.let { json.decodeFromString<ChargerSiteDetailResponse>(rawJson) }
    } catch (_: SerializationException) {
        null
    }

    fun groupStations(
        items: List<ChargerStationItem>,
        userLat: Double? = null,
        userLng: Double? = null,
    ): List<ChargerSiteRow> {
        val grouped = linkedMapOf<String, MutableList<ChargerStationItem>>()
        for (item in items) {
            if (item.stationId.isBlank()) continue
            val key = favKeyOf(item.provider, item.name, item.areaId).ifEmpty { "${item.provider}|${item.stationId}|" }
            grouped.getOrPut(key) { mutableListOf() }.add(item)
        }
        return grouped.map { (key, group) ->
            val first = group.first()
            val total = group.sumOf { it.totalPorts ?: it.connectors?.size ?: 0 }
            val free = group.sumOf { it.freePorts ?: it.connectors?.count { c -> c.status == "AVAILABLE" } ?: 0 }
            val charging = group.sumOf { it.chargingPorts ?: it.connectors?.count { c -> c.status == "CHARGING" } ?: 0 }
            val maxElapsed = group.mapNotNull { it.maxElapsedMinutes?.toInt() }.maxOrNull()
            val display = displayName(first.name)
            val coords = group.mapNotNull { item ->
                if (validCoordinates(item.lat, item.lng)) item.lat!! to item.lng!! else null
            }
            val (lat, lng) = when {
                coords.size >= 3 -> {
                    val sortedLat = coords.map { it.first }.sorted()
                    val sortedLng = coords.map { it.second }.sorted()
                    val mid = coords.size / 2
                    val medLat = if (coords.size % 2 == 1) sortedLat[mid] else (sortedLat[mid - 1] + sortedLat[mid]) / 2.0
                    val medLng = if (coords.size % 2 == 1) sortedLng[mid] else (sortedLng[mid - 1] + sortedLng[mid]) / 2.0
                    medLat to medLng
                }
                coords.isNotEmpty() -> coords.first()
                else -> null to null
            }
            val dist = if (validCoordinates(userLat, userLng)) {
                resolveStationWgs84(display, lat, lng)?.let { (wgsLat, wgsLng) ->
                    haversineMeters(userLat!!, userLng!!, wgsLat, wgsLng)
                }
            } else {
                group.mapNotNull { it.distanceMeters?.takeIf(Double::isFinite)?.roundToInt() }.minOrNull()
            }
            ChargerSiteRow(
                key = key,
                provider = first.provider,
                providerName = providerLabel(first.provider),
                name = display,
                rawName = first.name,
                areaId = first.areaId.orEmpty(),
                zoneLabel = zoneLabel(first.zone),
                deviceCount = group.size,
                totalPorts = total,
                freePorts = free,
                chargingPorts = charging,
                maxElapsedMinutes = maxElapsed,
                distanceMeters = dist,
                lat = lat,
                lng = lng,
                full = total > 0 && free <= 0,
                stationIds = group.map { it.stationId }.distinct(),
                jump = group.firstNotNullOfOrNull { it.jump },
            )
        }
    }

    fun sortRows(rows: List<ChargerSiteRow>, mode: ChargerSortMode): List<ChargerSiteRow> = when (mode) {
        ChargerSortMode.DISTANCE -> rows.sortedWith(
            compareBy<ChargerSiteRow> { it.distanceMeters ?: UNKNOWN_DISTANCE }
                .thenByDescending { it.freePorts }
                .thenBy { it.name },
        )
        ChargerSortMode.FREE -> rows.sortedWith(
            compareByDescending<ChargerSiteRow> { it.freePorts }
                .thenBy { it.distanceMeters ?: UNKNOWN_DISTANCE }
                .thenBy { it.name },
        )
        ChargerSortMode.ELAPSED -> rows.sortedWith(
            compareByDescending<ChargerSiteRow> { it.maxElapsedMinutes ?: -1 }
                .thenByDescending { it.freePorts }
                .thenBy { it.name },
        )
    }

    fun occupancyPercent(totalPorts: Int, freePorts: Int): Int {
        if (totalPorts <= 0) return 0
        val used = (totalPorts - freePorts).coerceIn(0, totalPorts)
        return ((used.toDouble() / totalPorts) * 100.0).roundToInt().coerceIn(0, 100)
    }

    fun fullStationHint(maxElapsedMinutes: Int?): String {
        if (maxElapsedMinutes == null || maxElapsedMinutes < 0) return "已满 · 无空闲口"
        if (maxElapsedMinutes == 0) return "有插口刚起充 · 预计最多再 12 小时"
        if (maxElapsedMinutes > CAP_MINUTES) return "最久已充 ${durationText(maxElapsedMinutes)}（已超过 12 小时）"
        val remain = (CAP_MINUTES - maxElapsedMinutes).coerceAtLeast(0)
        if (remain <= 0) return "有插口已充 12 小时 · 预计最多充 12 小时"
        return "最久已充 ${durationText(maxElapsedMinutes)} · 预计最多再 ${durationText(remain)}"
    }

    fun occupancyLabel(totalPorts: Int, freePorts: Int): String {
        if (totalPorts <= 0) return "未接入插口数据"
        if (freePorts <= 0) return "已满 · 无空闲口"
        val pct = occupancyPercent(totalPorts, freePorts)
        return when {
            pct >= 90 -> "${pct}% 紧张占用"
            pct < 60 -> "车位极充裕 · 推荐前往"
            else -> "${pct}% 占用"
        }
    }

    fun occupancyHint(row: ChargerSiteRow): String {
        if (row.totalPorts <= 0) return "未接入插口数据"
        if (row.freePorts <= 0) return fullStationHint(row.maxElapsedMinutes)
        return occupancyLabel(row.totalPorts, row.freePorts)
    }

    fun elapsedLabel(elapsedMinutes: Int?): String {
        if (elapsedMinutes == null || elapsedMinutes < 0) return "充电时长未知"
        if (elapsedMinutes > CAP_MINUTES) return "已充 ${durationText(elapsedMinutes)}（已超过 12 小时）"
        return "已充 ${durationText(elapsedMinutes)} · 预计最多充 12 小时"
    }

    fun shortDistanceLabel(meters: Int?): String {
        if (meters == null || meters < 0 || meters >= UNKNOWN_DISTANCE) return "—"
        if (meters < 1000) return "$meters m"
        return String.format(java.util.Locale.ROOT, "%.1f km", meters / 1000.0)
    }

    fun distanceLabel(meters: Int?): String {
        if (meters == null || meters < 0 || meters >= UNKNOWN_DISTANCE) return "距您 —"
        if (meters < 1000) return "${meters}m"
        return String.format("%.1fkm", meters / 1000.0)
    }

    fun capProgress(elapsedMinutes: Double?): Int {
        if (elapsedMinutes == null || !elapsedMinutes.isFinite() || elapsedMinutes <= 0.0) return 0
        return ((min(elapsedMinutes, CAP_MINUTES.toDouble()) / CAP_MINUTES) * 100.0).roundToInt().coerceIn(0, 100)
    }

    fun durationText(minutes: Int): String {
        if (minutes < 60) return "${minutes} 分钟"
        val h = minutes / 60
        val r = minutes % 60
        return if (r > 0) "${h} 小时 ${r} 分钟" else "${h} 小时"
    }

    fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Int {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return floor(r * c).toInt().coerceAtLeast(0)
    }
}
