package cn.edu.haust.campusassistant.core.tiles

import android.content.Context
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.campusassistant.data.ChargerRepository
import cn.edu.haust.campusassistant.feature.chargers.ChargeLiveIslandController
import cn.edu.haust.campusassistant.feature.chargers.campus
import cn.edu.haust.campusassistant.widget.CampusWidgetStore
import cn.edu.haust.scraper.campusmap.MapCampusId
import cn.edu.haust.scraper.chargers.ChargerCore
import cn.edu.haust.scraper.eams.PeriodSchedule
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.json.Json
import org.json.JSONObject

internal data class TileSummary(val label: String, val subtitle: String, val active: Boolean = false)

internal object TileSnapshotReader {
    val noChargerSnapshot = TileSummary("查看充电桩", "点击打开")
    val noCourseSnapshot = TileSummary("今日课表", "打开查看")
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

    fun readChargerTileSummary(context: Context, nowMs: Long = System.currentTimeMillis()): TileSummary {
        val prefs = context.getSharedPreferences(ChargerRepository.PREFS_NAME, Context.MODE_PRIVATE)
        return chargerSummary(
            stationsJson = prefs.getString(ChargerRepository.KEY_LAST_STATIONS_JSON, null),
            favoritesJson = prefs.getString(ChargerRepository.KEY_FAVORITES, null),
            campus = context.getSharedPreferences("haust_charger_ui", Context.MODE_PRIVATE).getString("campus", null),
            target = ChargeLiveIslandController.loadTarget(context, nowMs, readOnly = true),
            nowMs = nowMs,
        )
    }

    fun readNextCourseTileSummary(context: Context, nowMs: Long = System.currentTimeMillis()): TileSummary =
        courseSummary(CampusWidgetStore.readSnapshot(context), nowMs)

    fun chargerSummary(
        stationsJson: String?,
        favoritesJson: String?,
        campus: String?,
        target: ChargeLiveIslandController.LiveTarget?,
        nowMs: Long,
    ): TileSummary {
        if (target != null && target.isValid && target.isActiveAt(nowMs)) {
            val station = target.displayName.ifBlank { target.stationName.ifBlank { target.stationId } }
            val elapsed = target.computeElapsedMinutes(nowMs)
            val status = when (target.status) {
                "CHARGING" -> if (elapsed >= 0) "已充 ${ChargerCore.durationText(elapsed)}" else "正在充电"
                "AVAILABLE" -> "空闲可用"
                "FAULT" -> "故障"
                "OFFLINE" -> "离线"
                else -> "状态未知"
            }
            return TileSummary(station, "${ChargerCore.pinLabel(target.connectorId)} 号口 · $status", true)
        }

        val snapshot = stationsJson?.let(ChargerCore::parseStationListJson) ?: return noChargerSnapshot
        val rows = ChargerCore.groupStations(snapshot.items)
        val favorites = favoritesJson?.let { runCatching { Json.decodeFromString<Set<String>>(it) }.getOrNull() }.orEmpty()
        val favoriteFreePorts = rows.filter { it.key in favorites }.sumOf { it.freePorts }
        if (favoriteFreePorts > 0) return TileSummary("充电桩空口", "收藏 · $favoriteFreePorts 个空口", true)

        val selectedCampus = if (campus == "ALL") null else MapCampusId.entries.firstOrNull { it.name == campus }
            ?: MapCampusId.KAIYUAN
        val freePorts = if (selectedCampus == null && snapshot.totalPorts > 0) snapshot.freePorts.coerceAtLeast(0)
            else rows.filter { selectedCampus == null || it.campus() == selectedCampus }.sumOf { it.freePorts }
        val campusLabel = selectedCampus?.let { "${it.shortLabel}校区" } ?: "全校"
        return TileSummary("充电桩空口", "$campusLabel · $freePorts 个空口", freePorts > 0)
    }

    fun courseSummary(snapshot: JSONObject, nowMs: Long): TileSummary {
        val courses = snapshot.optJSONArray("courses")?.takeIf { it.length() > 0 } ?: return noCourseSnapshot
        val now = Instant.ofEpochMilli(nowMs).atZone(CampusZone)
        val weekday = now.dayOfWeek.value
        val date = now.toLocalDate()
        val today = (0 until courses.length()).mapNotNull { index ->
            val course = courses.optJSONObject(index) ?: return@mapNotNull null
            if (course.optInt("weekday") != weekday) return@mapNotNull null
            val name = course.optString("name").trim().takeUnless { it.isEmpty() || it == "null" } ?: return@mapNotNull null
            val officialStart = PeriodSchedule.timesFor(course.optInt("startPeriod"), date)?.first
            val officialEnd = PeriodSchedule.timesFor(course.optInt("endPeriod"), date)?.second
            val savedTime = course.optString("timeText").split('-', limit = 2)
            val start = officialStart ?: savedTime.firstOrNull()?.let(::parseTime) ?: return@mapNotNull null
            val end = officialEnd ?: savedTime.getOrNull(1)?.let(::parseTime) ?: return@mapNotNull null
            if (end <= start) return@mapNotNull null
            val room = course.optString("room").trim().takeUnless { it == "null" }.orEmpty()
            TileCourse(name, room, start, end)
        }.sortedBy { it.start }

        val time = now.toLocalTime()
        val ongoing = today.firstOrNull { time >= it.start && time < it.end }
        if (ongoing != null) {
            return TileSummary("正在上课", ongoing.line("${timeFormat.format(ongoing.end)} 下课"), true)
        }
        val next = today.firstOrNull { time < it.start }
        if (next != null) {
            return TileSummary("下节课", next.line("${timeFormat.format(next.start)} 上课"), true)
        }
        return if (today.isNotEmpty()) TileSummary("今日课程已结束", "打开查看")
            else TileSummary("今日课表", "今日无课")
    }

    private fun parseTime(text: String): LocalTime? = try {
        LocalTime.parse(text.trim())
    } catch (_: DateTimeException) {
        null
    }

    private data class TileCourse(val name: String, val room: String, val start: LocalTime, val end: LocalTime) {
        fun line(time: String): String = listOf(name, time, room).filter(String::isNotBlank).joinToString(" · ")
    }
}
