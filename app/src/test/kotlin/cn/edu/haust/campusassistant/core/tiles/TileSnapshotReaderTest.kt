package cn.edu.haust.campusassistant.core.tiles

import android.app.Application
import android.content.Context
import cn.edu.haust.campusassistant.data.ChargerRepository
import cn.edu.haust.campusassistant.feature.chargers.ChargeLiveIslandController
import cn.edu.haust.campusassistant.widget.CampusWidgetStore
import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TileSnapshotReaderTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private fun at(time: String) = Instant.parse("2026-12-21T${time}+08:00").toEpochMilli()
    private val stations = """
        {"items":[
          {"provider":"zzsx","stationId":"1","name":"乾园8号楼","areaId":"A","totalPorts":10,"freePorts":2},
          {"provider":"zzsx","stationId":"2","name":"乾园8号楼","areaId":"A","totalPorts":10,"freePorts":3},
          {"provider":"zzsx","stationId":"3","name":"西苑南院","areaId":"B","totalPorts":10,"freePorts":4}
        ],"totalPorts":30,"freePorts":9}
    """.trimIndent()

    @Test
    fun groupedFavoritesWinThenSelectedCampusAndAllSchoolTotals() {
        fun summary(campus: String?, favorites: String? = null) =
            TileSnapshotReader.chargerSummary(stations, favorites, campus, null, at("09:00:00"))
        assertEquals("收藏 · 5 个空口", summary("XIYUAN", """["zzsx|乾园8号楼|A"]""").subtitle)
        assertEquals("西苑校区 · 4 个空口", summary("XIYUAN").subtitle)
        assertEquals("开元校区 · 5 个空口", summary("unexpected", "broken").subtitle)
        assertEquals("全校 · 9 个空口", summary("ALL").subtitle)
        val empty = TileSnapshotReader.chargerSummary("""{"items":[]}""", null, "ALL", null, at("09:00:00"))
        assertFalse(empty.active)
        assertEquals("全校 · 0 个空口", empty.subtitle)
        assertEquals(TileSnapshotReader.noChargerSnapshot,
            TileSnapshotReader.chargerSummary("bad json", null, null, null, at("09:00:00")))
    }

    @Test
    fun liveTargetWinsAndExpiredReadLeavesPreferencesAlone() {
        val now = at("09:00:00")
        val target = ChargeLiveIslandController.LiveTarget("zzsx", "乾园8号楼", "乾园8号楼", "1", "00",
            "CHARGING", 45, now - 20 * 60_000, now - 20 * 60_000)
        ChargeLiveIslandController.saveTarget(context, target)
        val prefs = context.getSharedPreferences("charge_stage3_prefs", Context.MODE_PRIVATE)
        val before = prefs.all
        val live = TileSnapshotReader.readChargerTileSummary(context, now)
        assertTrue(live.active)
        assertEquals("乾园8号楼", live.label)
        assertEquals("00 号口 · 已充 1 小时 5 分钟", live.subtitle)
        assertEquals("00 号口 · 离线", TileSnapshotReader.chargerSummary(
            null, null, null, target.copy(status = "OFFLINE"), now).subtitle)
        assertEquals(TileSnapshotReader.noChargerSnapshot,
            TileSnapshotReader.readChargerTileSummary(context, now + 25 * 60 * 60_000L))
        assertEquals(before, prefs.all)
    }

    @Test
    fun readsTheSameCacheAsTheChargerScreen() {
        context.getSharedPreferences(ChargerRepository.PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(ChargerRepository.KEY_LAST_STATIONS_JSON, stations)
            .putString(ChargerRepository.KEY_FAVORITES, "[]").commit()
        context.getSharedPreferences("haust_charger_ui", Context.MODE_PRIVATE).edit().putString("campus", "XIYUAN").commit()
        assertEquals("西苑校区 · 4 个空口", TileSnapshotReader.readChargerTileSummary(context, at("09:00:00")).subtitle)
    }

    @Test
    fun currentAndNextCoursesUseCampusTimeAndExactEndBoundary() {
        val snapshot = JSONObject("""
            {"courses":[
              {"name":"午间课程","weekday":1,"room":"","timeText":"11:00-12:00"},
              {"name":"早课","weekday":1,"room":"公教 101","timeText":"08:00-09:00"},
              {"name":"损坏条目","weekday":1,"timeText":"08:00-invalid"},
              {"name":"周二课程","weekday":2,"timeText":"06:00-21:00"}
            ]}
        """.trimIndent())
        fun summary(time: String) = TileSnapshotReader.courseSummary(snapshot, at(time))
        assertEquals(TileSummary("下节课", "早课 · 08:00 上课 · 公教 101", true), summary("07:59:59"))
        assertEquals(TileSummary("正在上课", "早课 · 09:00 下课 · 公教 101", true), summary("08:00:00"))
        assertEquals(TileSummary("下节课", "午间课程 · 11:00 上课", true), summary("09:00:00"))
        assertEquals(TileSummary("今日课程已结束", "打开查看"), summary("12:00:00"))
    }

    @Test
    fun readsWidgetSnapshotAndFallsBackAfterLogout() {
        val now = at("09:00:00")
        CampusWidgetStore.saveSnapshot(context, """{"courses":[{"weekday":1,"name":"样例课","timeText":"09:00-10:00"}]}""")
        assertTrue(TileSnapshotReader.readNextCourseTileSummary(context, now).active)
        CampusWidgetStore.clearForLogout(context)
        assertEquals(TileSnapshotReader.noCourseSnapshot, TileSnapshotReader.readNextCourseTileSummary(context, now))
        assertEquals(TileSnapshotReader.noCourseSnapshot, TileSnapshotReader.courseSummary(JSONObject("""{"courses":[]}"""), now))
    }
}
