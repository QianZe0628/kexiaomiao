package cn.edu.haust.campusassistant.core.push

import android.app.Application
import android.app.Notification
import android.provider.Settings
import cn.edu.haust.campusassistant.feature.chargers.ChargeLiveIslandController
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LiveIslandEnhancementTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val start = 1_800_000_000_000L
    private val session = LiveCourseSession("示例课程", start, start + 100 * MINUTE_MS, room = "公教 101",
        segments = listOf(CourseSegment(start, start + 45 * MINUTE_MS),
            CourseSegment(start + 55 * MINUTE_MS, start + 100 * MINUTE_MS)))

    @Test
    fun courseTimelineKeepsClassAndBreakSegmentsAndMilestones() {
        val timeline = courseProgressTimeline(session, start + 50 * MINUTE_MS)
        val courseColor = 0xFF5560F5.toInt()
        val breakColor = 0xFF34C759.toInt()
        assertEquals(50, timeline.progress)
        assertEquals(listOf(CourseProgressSegment(45, courseColor),
            CourseProgressSegment(10, breakColor), CourseProgressSegment(45, courseColor)), timeline.segments)
        assertEquals(listOf(CourseProgressPoint(45, courseColor), CourseProgressPoint(55, breakColor)), timeline.points)
        assertEquals(0, courseProgressTimeline(session, start - 1).progress)
        assertEquals(100, courseProgressTimeline(session, session.endAt + 1).progress)
        assertEquals(listOf(CourseProgressSegment(100, courseColor)),
            courseProgressTimeline(session.copy(segments = emptyList()), start).segments)
    }

    @Test
    fun onlyRealPreClassSessionsUseNativeCountdown() {
        assertEquals(start, countdownTarget(session, start - 1, 36))
        assertNull(countdownTarget(session, start, 36))
        assertNull(countdownTarget(session, start - 1, 35))
        assertNull(countdownTarget(session.copy(preview = true), start - 1, 36))
    }

    @Test
    fun chargingProgressIsCappedAndPowerFallsBackToDeviceNumber() {
        val target = ChargeLiveIslandController.LiveTarget("zzsx", "站点", "站点", "D1", "00",
            "CHARGING", 240, anchorAtMs = start, powerW = 620)
        val whenCharging = ChargeLiveIslandController.progressSpec(target, start)
        assertEquals(33, whenCharging.progress)
        assertEquals(listOf(33, 67), ChargeLiveIslandController.progressMilestones)
        assertEquals(0xFFFF9500.toInt(), whenCharging.color)
        assertEquals("实时功率 620 W", whenCharging.subtitle)
        assertEquals(100, ChargeLiveIslandController.progressSpec(target, start + 990 * MINUTE_MS).progress)
        assertEquals(0, ChargeLiveIslandController.progressSpec(target.copy(baseElapsedMinutes = -1), start).progress)
        val idle = ChargeLiveIslandController.progressSpec(target.copy(status = "AVAILABLE"), start)
        assertEquals(100, idle.progress)
        assertEquals(0xFF34C759.toInt(), idle.color)
        assertEquals("设备 D1", idle.subtitle)
        assertFalse(ChargeLiveIslandController.canPostPromotedNotifications(context))
    }

    @Test
    fun focusPayloadClampsProgressAndKeepsUnicodeCharactersIntact() {
        val title = "课".repeat(17) + "📚"
        fun payload(progress: Int, color: String) = JSONObject(XiaomiFocusIslandHelper.buildFocusParamJson(
            "kexiaomiao_course", "  ${title}额外  ", "文".repeat(33), "充".repeat(7), progress, color,
        )).getJSONObject("param_v2")
        val data = payload(190, " ")
        val base = data.getJSONObject("baseInfo")
        assertEquals(title, base.getString("title"))
        assertEquals("文".repeat(32), base.getString("content"))
        assertEquals("充".repeat(6), base.getString("subContent"))
        assertEquals(100, data.getJSONObject("progressInfo").getInt("progress"))
        assertEquals("#5560F5", data.getJSONObject("param_island").getString("highlightColor"))
        assertTrue(data.getJSONObject("param_island").has("bigIslandArea"))
        assertTrue(data.getJSONObject("param_island").has("smallIslandArea"))
        assertEquals(0, payload(-5, "#34C759").getJSONObject("progressInfo").getInt("progress"))
    }

    @Test
    fun courseNotificationOnHyperOsKeepsAndroidFallbackAndAddsXiaomiExtras() {
        val alarms = PushAlarms(context)
        val notifications = PushNotifications(context)
        notifications.ensureChannels()
        val live = LiveCourseController(context, alarms, notifications, CourseQuietController(context))
        ShadowBuild.setManufacturer("Google")
        val before = live.buildNotification(session, start - MINUTE_MS)
        assertFalse(before.extras.containsKey("miui.focus.param"))
        assertFalse(before.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        ShadowBuild.setManufacturer("Xiaomi")
        val onBreak = live.buildNotification(session, start + 50 * MINUTE_MS)
        val focus = JSONObject(onBreak.extras.getString("miui.focus.param")!!).getJSONObject("param_v2")
        assertEquals("kexiaomiao_course", focus.getString("business"))
        assertEquals("#34C759", focus.getJSONObject("progressInfo").getString("colorProgress"))
        assertTrue(onBreak.extras.getBundle("miui.focus.pics")!!.containsKey("miui.focus.pic_app"))
        assertEquals(100, onBreak.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
    }

    @Test
    fun promotionSettingsPrefersAndroid16ScreenWithNotificationFallback() {
        val packageName = context.packageName
        val modern = notificationSettingsIntents(packageName, PushSettings.PROMOTED_NOTIFICATIONS, 36)
        val legacy = notificationSettingsIntents(packageName, PushSettings.PROMOTED_NOTIFICATIONS, 35)
        assertEquals(listOf(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS, Settings.ACTION_APP_NOTIFICATION_SETTINGS),
            modern.map { it.action })
        assertEquals(listOf(Settings.ACTION_APP_NOTIFICATION_SETTINGS), legacy.map { it.action })
        assertTrue((modern + legacy).all { it.getStringExtra(Settings.EXTRA_APP_PACKAGE) == packageName })
    }

    @Test
    fun hyperOs3FallbackOnlySkipsFocusParamsWhenPromotedOngoingIsAllowed() {
        assertTrue(XiaomiFocusIslandHelper.shouldAttachXiaomiFocus(sdkInt = 35, isXiaomi = true, promotedAllowed = false))
        assertTrue(XiaomiFocusIslandHelper.shouldAttachXiaomiFocus(sdkInt = 35, isXiaomi = true, promotedAllowed = true))
        assertTrue(XiaomiFocusIslandHelper.shouldAttachXiaomiFocus(sdkInt = 36, isXiaomi = true, promotedAllowed = false))
        assertFalse(XiaomiFocusIslandHelper.shouldAttachXiaomiFocus(sdkInt = 36, isXiaomi = true, promotedAllowed = true))
        assertFalse(XiaomiFocusIslandHelper.shouldAttachXiaomiFocus(sdkInt = 36, isXiaomi = false, promotedAllowed = false))
    }

    @Test
    fun startPreviewCreatesActiveSegmentedInClassSession() {
        val alarms = PushAlarms(context)
        val notifications = PushNotifications(context)
        notifications.ensureChannels()
        val live = LiveCourseController(context, alarms, notifications, CourseQuietController(context))
        live.startPreview()
        val raw = context.pushPreferences().getString("live_preview_session_json", null)
        assertNotNull(raw)
        val json = JSONObject(raw!!)
        assertTrue(json.getBoolean("preview"))
        assertEquals(2, json.getJSONArray("segments").length())
        val now = System.currentTimeMillis()
        assertTrue(json.getLong("startAt") <= now)
        assertTrue(json.getLong("endAt") > now)
    }
}
