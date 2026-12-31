package cn.edu.haust.campusassistant.feature.focus

import android.content.Context
import androidx.core.content.edit
import cn.edu.haust.campusassistant.data.CampusZone
import java.time.Instant
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class FocusSessionRecord(
    val endedAtMs: Long,
    val durationMinutes: Int,
    val tag: String,
    val mode: String = "pomodoro",
)

data class FocusSummary(
    val todayMinutes: Int = 0,
    val totalMinutes: Int = 0,
    val sessionCount: Int = 0,
    val streakDays: Int = 0,
    val favoriteTag: String? = null,
    val recentSessions: List<FocusSessionRecord> = emptyList(),
)

object FocusStatsCalculator {
    fun summarize(
        records: List<FocusSessionRecord>,
        today: LocalDate = LocalDate.now(CampusZone),
    ): FocusSummary {
        val clean = records
            .filter { it.durationMinutes > 0 && it.endedAtMs > 0L }
            .sortedByDescending { it.endedAtMs }
        if (clean.isEmpty()) return FocusSummary()

        val datesWithFocus = clean.map { rec ->
            Instant.ofEpochMilli(rec.endedAtMs).atZone(CampusZone).toLocalDate()
        }.toSet()
        val todayMinutes = clean
            .filter { Instant.ofEpochMilli(it.endedAtMs).atZone(CampusZone).toLocalDate() == today }
            .sumOf { it.durationMinutes }
        val totalMinutes = clean.sumOf { it.durationMinutes }

        var streak = 0
        var cursor = if (today in datesWithFocus) today else today.minusDays(1)
        while (cursor in datesWithFocus) {
            streak++
            cursor = cursor.minusDays(1)
        }

        val favoriteTag = clean
            .filter { it.tag.isNotBlank() }
            .groupBy { it.tag }
            .maxByOrNull { (_, list) -> list.sumOf { it.durationMinutes } }
            ?.key

        return FocusSummary(
            todayMinutes = todayMinutes,
            totalMinutes = totalMinutes,
            sessionCount = clean.size,
            streakDays = streak,
            favoriteTag = favoriteTag,
            recentSessions = clean.take(6),
        )
    }
}

/**
 * 账号隔离的本机自习专注记录库（退登/切号彻底清空，零上传）。
 */
object FocusSessionStore {
    private const val PREFS_NAME = "haust_focus_sessions_v1"
    private const val KEY_OWNER = "owner"
    private const val KEY_RECORDS = "records_json"
    private const val MAX_RECORDS = 200
    private val json = Json { ignoreUnknownKeys = true }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun readRecords(context: Context, username: String): List<FocusSessionRecord> {
        val p = prefs(context)
        val ownerKey = username.ifBlank { "_guest_" }
        if (p.getString(KEY_OWNER, "") != ownerKey) return emptyList()
        val raw = p.getString(KEY_RECORDS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<FocusSessionRecord>>(raw) }.getOrDefault(emptyList())
    }

    fun readSummary(
        context: Context,
        username: String,
        today: LocalDate = LocalDate.now(CampusZone),
    ): FocusSummary = FocusStatsCalculator.summarize(readRecords(context, username), today)

    fun recordCompleted(
        context: Context,
        username: String,
        durationMinutes: Int,
        tag: String,
        mode: String,
        endedAtMs: Long = System.currentTimeMillis(),
    ): FocusSummary {
        val mins = durationMinutes.coerceIn(1, 360)
        val ownerKey = username.ifBlank { "_guest_" }
        val p = prefs(context)
        val current = if (p.getString(KEY_OWNER, "") == ownerKey) {
            readRecords(context, username)
        } else {
            emptyList()
        }
        val next = (listOf(FocusSessionRecord(endedAtMs, mins, tag.trim().ifBlank { "自习专注" }, mode)) + current)
            .take(MAX_RECORDS)
        p.edit {
            putString(KEY_OWNER, ownerKey)
            putString(KEY_RECORDS, json.encodeToString(next))
        }
        return FocusStatsCalculator.summarize(next)
    }

    fun clearForLogout(context: Context) {
        prefs(context).edit { clear() }
    }
}
