package cn.edu.haust.campusassistant.feature.electricity

import android.content.Context
import androidx.core.content.edit
import cn.edu.haust.campusassistant.data.CampusZone
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ElectricitySample(
    val timestampMs: Long,
    val kwh: Double? = null,
    val yuan: Double? = null,
) {
    fun primaryValue(): Double? = kwh?.takeIf(Double::isFinite) ?: yuan?.takeIf(Double::isFinite)
    fun usesKwh(): Boolean = kwh?.isFinite() == true
}

enum class ElectricityTrendUrgency {
    UNKNOWN,
    NORMAL,
    SOON,
    CRITICAL,
}

data class ElectricityChartPoint(
    val timestampMs: Long,
    val value: Double,
    val isRechargeJump: Boolean = false,
)

data class ElectricityTrendSummary(
    val unitLabel: String,
    val currentValue: Double,
    val dailyUsage: Double?,
    val daysRemaining: Double?,
    val predictedRunOutDateLabel: String?,
    val recent7dUsage: Double?,
    val rechargeCount: Int,
    val sampleCount: Int,
    val urgency: ElectricityTrendUrgency,
    val points: List<ElectricityChartPoint>,
)

/**
 * 纯本地宿舍电费耗电速率与断电天数预测引擎：
 * - 自动过滤充值造成的余额跳升区间（不把充值算成负耗电）；
 * - 按有效消耗时段加权计算日均耗电（优先近 14 天，自动兜底近 30 天）；
 * - 零云端依赖，全量离线数学计算。
 */
object ElectricityTrendCalculator {
    private const val MIN_SEGMENT_HOURS = 0.5
    private const val RECHARGE_EPSILON = 0.15
    private const val DAY_MS = 24L * 3600_000L
    private val runOutFmt = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)

    fun analyze(
        rawSamples: List<ElectricitySample>,
        nowMs: Long = System.currentTimeMillis(),
    ): ElectricityTrendSummary? {
        val sorted = rawSamples
            .filter { it.timestampMs > 0L && it.primaryValue() != null }
            .sortedBy { it.timestampMs }
            .takeLast(45)
        if (sorted.isEmpty()) return null

        val preferKwh = sorted.last().usesKwh()
        val unitLabel = if (preferKwh) "度" else "元"
        val valid = sorted.mapNotNull { s ->
            val v = if (preferKwh) s.kwh?.takeIf(Double::isFinite) else s.yuan?.takeIf(Double::isFinite)
            if (v != null && v >= 0.0) s.timestampMs to v else null
        }
        if (valid.isEmpty()) return null

        var rechargeCount = 0
        val chartPoints = mutableListOf<ElectricityChartPoint>()
        var weightedUsed14d = 0.0
        var weightedHours14d = 0.0
        var totalUsedAll = 0.0
        var totalHoursAll = 0.0
        var recent7dUsed = 0.0
        val cutoff14d = nowMs - 14L * DAY_MS
        val cutoff7d = nowMs - 7L * DAY_MS

        valid.forEachIndexed { idx, (ts, value) ->
            if (idx == 0) {
                chartPoints += ElectricityChartPoint(ts, value, isRechargeJump = false)
                return@forEachIndexed
            }
            val (prevTs, prevVal) = valid[idx - 1]
            val deltaVal = prevVal - value
            val isRecharge = (value - prevVal) > RECHARGE_EPSILON
            if (isRecharge) rechargeCount++
            chartPoints += ElectricityChartPoint(ts, value, isRechargeJump = isRecharge)

            val dtHours = (ts - prevTs).toDouble() / 3_600_000.0
            if (!isRecharge && dtHours >= MIN_SEGMENT_HOURS && deltaVal >= 0.0) {
                totalUsedAll += deltaVal
                totalHoursAll += dtHours
                if (ts >= cutoff14d) {
                    weightedUsed14d += deltaVal
                    weightedHours14d += dtHours
                }
                if (ts >= cutoff7d) {
                    recent7dUsed += deltaVal
                }
            }
        }

        val dailyUsage = when {
            weightedHours14d >= 4.0 -> (weightedUsed14d / weightedHours14d) * 24.0
            totalHoursAll >= 1.0 -> (totalUsedAll / totalHoursAll) * 24.0
            else -> null
        }?.takeIf { it.isFinite() && it >= 0.0 }

        val currentValue = valid.last().second
        val daysRemaining = if (dailyUsage != null && dailyUsage > 0.05) {
            (currentValue / dailyUsage).coerceIn(0.0, 999.0)
        } else null

        val predictedDate = daysRemaining?.takeIf { it <= 180.0 }?.let { days ->
            val runOutMs = nowMs + (days * DAY_MS).roundToLong()
            runOutFmt.format(Instant.ofEpochMilli(runOutMs).atZone(CampusZone).toLocalDate())
        }

        val urgency = when {
            daysRemaining == null -> ElectricityTrendUrgency.UNKNOWN
            daysRemaining <= 2.0 -> ElectricityTrendUrgency.CRITICAL
            daysRemaining <= 4.5 -> ElectricityTrendUrgency.SOON
            else -> ElectricityTrendUrgency.NORMAL
        }

        return ElectricityTrendSummary(
            unitLabel = unitLabel,
            currentValue = currentValue,
            dailyUsage = dailyUsage,
            daysRemaining = daysRemaining,
            predictedRunOutDateLabel = predictedDate,
            recent7dUsage = recent7dUsed.takeIf { totalHoursAll >= 1.0 },
            rechargeCount = rechargeCount,
            sampleCount = valid.size,
            urgency = urgency,
            points = chartPoints.takeLast(24),
        )
    }
}

/**
 * 账号 + 电表 + 房间隔离的本机电费历史采样库（零上传，退登/切号/清缓存自动彻底删除）。
 */
object ElectricityTrendStore {
    private const val PREFS_NAME = "haust_electricity_trend_v1"
    private const val KEY_OWNER = "owner"
    private const val DEDUPE_WINDOW_MS = 15L * 60_000L
    private const val MAX_SAMPLES = 60
    private const val MAX_AGE_MS = 45L * 24L * 3600_000L

    private val json = Json { ignoreUnknownKeys = true }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun bucketKey(kind: ElectricityKind, roomJson: String): String =
        "samples_${kind.name.lowercase(Locale.ROOT)}_${roomJson.hashCode()}"

    fun readSamples(
        context: Context,
        username: String,
        kind: ElectricityKind,
        roomJson: String,
    ): List<ElectricitySample> {
        if (username.isBlank() || roomJson.isBlank()) return emptyList()
        val p = prefs(context)
        if (p.getString(KEY_OWNER, "") != username) return emptyList()
        val raw = p.getString(bucketKey(kind, roomJson), null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<ElectricitySample>>(raw) }.getOrDefault(emptyList())
    }

    fun recordSample(
        context: Context,
        username: String,
        kind: ElectricityKind,
        roomJson: String,
        kwh: Double?,
        yuan: Double?,
        nowMs: Long = System.currentTimeMillis(),
    ): List<ElectricitySample> {
        if (username.isBlank() || roomJson.isBlank()) return emptyList()
        val safeKwh = kwh?.takeIf { it.isFinite() && it >= 0.0 }
        val safeYuan = yuan?.takeIf { it.isFinite() && it >= 0.0 }
        if (safeKwh == null && safeYuan == null) return emptyList()

        val p = prefs(context)
        if (p.getString(KEY_OWNER, "") != username) {
            p.edit {
                clear()
                putString(KEY_OWNER, username)
            }
        }
        val key = bucketKey(kind, roomJson)
        val existing = readSamples(context, username, kind, roomJson)
            .filter { nowMs - it.timestampMs in 0..MAX_AGE_MS }
            .toMutableList()
        val incoming = ElectricitySample(nowMs, safeKwh, safeYuan)
        val last = existing.lastOrNull()
        val withinDedupe = last != null && (nowMs - last.timestampMs) in 0 until DEDUPE_WINDOW_MS
        val sameReading = last != null &&
            abs((last.primaryValue() ?: 0.0) - (incoming.primaryValue() ?: 0.0)) < 0.05
        if (withinDedupe && sameReading) {
            existing[existing.lastIndex] = incoming
        } else {
            existing += incoming
        }
        val trimmed = existing.takeLast(MAX_SAMPLES)
        p.edit {
            putString(KEY_OWNER, username)
            putString(key, json.encodeToString(trimmed))
        }
        return trimmed
    }

    fun clearForLogout(context: Context) {
        prefs(context).edit { clear() }
    }
}
