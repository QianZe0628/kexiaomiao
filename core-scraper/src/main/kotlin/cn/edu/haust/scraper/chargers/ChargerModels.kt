package cn.edu.haust.scraper.chargers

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

    fun favKeyOf(provider: String, rawName: String, areaId: String? = null): String {
        if (provider.isBlank() || rawName.isBlank()) return ""
        return "$provider|$rawName|${areaId.orEmpty()}"
    }

    fun parseStationListJson(rawJson: String): ChargerStationListResponse? = try {
        json.decodeFromString<ChargerStationListResponse>(rawJson)
    } catch (_: SerializationException) {
        null
    }

    fun parseSiteDetailJson(rawJson: String): ChargerSiteDetailResponse? = try {
        json.decodeFromString<ChargerSiteDetailResponse>(rawJson)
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
            val lat = group.firstNotNullOfOrNull { it.lat }
            val lng = group.firstNotNullOfOrNull { it.lng }
            val dist = if (userLat != null && userLng != null && lat != null && lng != null) {
                haversineMeters(userLat, userLng, lat, lng)
            } else {
                group.firstNotNullOfOrNull { it.distanceMeters?.roundToInt() }
            }
            ChargerSiteRow(
                key = key,
                provider = first.provider,
                providerName = providerLabel(first.provider),
                name = displayName(first.name),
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

    fun occupancyHint(row: ChargerSiteRow): String {
        if (row.totalPorts <= 0) return "离线 / 无端口"
        if (row.freePorts <= 0) {
            val max = row.maxElapsedMinutes
            return if (max != null && max > 0) "已满 · 最久已充 ${durationText(max)}" else "已满"
        }
        val pct = occupancyPercent(row.totalPorts, row.freePorts)
        return when {
            pct >= 90 -> "车位紧张"
            pct >= 65 -> "余位适中"
            else -> "空闲充足"
        }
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
