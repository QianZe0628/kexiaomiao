package cn.edu.haust.campusassistant.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import cn.edu.haust.campusassistant.core.designsystem.DarkIrisPalette
import cn.edu.haust.campusassistant.core.designsystem.LightIrisPalette
import cn.edu.haust.campusassistant.core.designsystem.contrastRatio
import cn.edu.haust.campusassistant.data.CampusData
import cn.edu.haust.campusassistant.feature.schedule.ScheduleScreen
import cn.edu.haust.campusassistant.feature.schedule.WeekTimetableCard
import cn.edu.haust.campusassistant.feature.schedule.assignCourseColors
import cn.edu.haust.campusassistant.feature.schedule.courseSeeds
import cn.edu.haust.campusassistant.feature.schedule.courseSwatch
import cn.edu.haust.campusassistant.feature.schedule.currentTimePeriodPosition
import cn.edu.haust.campusassistant.feature.schedule.gridRoomLabel
import cn.edu.haust.campusassistant.feature.schedule.hasBellTimes
import cn.edu.haust.campusassistant.feature.schedule.hasPeriods
import cn.edu.haust.campusassistant.feature.schedule.rowKey
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.model.DataTrustLevel
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xhdpi")
class ScheduleVisualTest {
    @get:Rule val rule = createComposeRule()
    private val start = LocalDate.of(2026, 9, 7)
    private val today = start.plusDays(2)
    private fun course(id: String, day: Int, period: Int, name: String, room: String) =
        CourseItem(id, name, "任课教师", room, day, period, period + 1, (1..18).toList(), "1-18")
    private val courses = listOf(
        course("math", 1, 1, "高等数学", "开元公教1-302"),
        course("data", 2, 3, "数据结构", "工科2-301"),
        course("fluid", 3, 1, "流体力学", "公教4-305"),
        course("chem", 3, 1, "化学实验", "开元工科1-409").copy(isExperiment = true),
        course("a", 3, 5, "大学英语", "文科2-106"),
        course("lab", 4, 3, "电子技术基础", "工科3-308"),
        course("sport", 5, 1, "篮球", "体育馆"),
        course("music", 5, 4, "美育", "文科1-215").copy(endPeriod = 4),
        course("essay", 6, 2, "应用写作", "公教2-103"),
        course("art", 7, 5, "版画", "文科1-105"),
        course("open", 0, 0, "实践周", "").copy(endPeriod = 0),
    )

    @Test fun bellBoundariesAndInk() {
        val winter = today.plusMonths(1)
        fun pos(h: Int, m: Int, date: LocalDate = today) = currentTimePeriodPosition(LocalTime.of(h, m), date, 12)
        assertNull(pos(7, 59))
        assertEquals(0f, pos(8, 0))
        assertEquals(1f, pos(8, 49))
        assertEquals(4f, pos(14, 15))
        assertEquals(4f + 1f / 3, pos(14, 15, winter)!!, 0.001f)
        assertNull(pos(22, 0))
        assertFalse(courses.last().hasPeriods())
        val late = courses.first().copy(startPeriod = 13, endPeriod = 14)
        assertTrue(late.hasPeriods())
        assertFalse(late.hasBellTimes())
        assertFalse(late.copy(endPeriod = 21).hasPeriods())
        assertEquals("公教1\n302", gridRoomLabel("开元公教1-302", false))
        assertEquals("302", gridRoomLabel("开元公教1-302", true))
        assertNotEquals(courses[0].rowKey(), courses[0].copy(room = "另一教室").rowKey())
        for (dark in listOf(false, true)) {
            for (seed in courseSeeds) {
                val swatch = courseSwatch(seed, dark, if (dark) DarkIrisPalette.card else LightIrisPalette.card)
                assertTrue(contrastRatio(swatch.title, swatch.fill) >= 4.5f)
                assertTrue(contrastRatio(swatch.room, swatch.fill) >= 4.5f)
            }
        }
    }

    @Test fun clockAndOverlapsAtLargeScale() {
        val rows = courses.filter(CourseItem::hasPeriods)
        val palette = assignCourseColors(rows)
        var dark by mutableStateOf(false)
        var tapped = ""
        rule.setContent {
            TestPage(dark) {
                Box(Modifier.padding(12.dp)) {
                    WeekTimetableCard(rows, palette, today, start, 1, 7, LocalTime.of(8, 48)) { tapped = it.id }
                }
            }
        }
        rule.onNodeWithText("08:48").assertIsDisplayed()
        rule.onNodeWithText("+1").assertIsDisplayed()
        rule.capturePage("schedule_seven_light")
        rule.runOnIdle { dark = true }
        rule.capturePage("schedule_seven_dark")
        rule.onNodeWithText("流体力学").performClick()
        rule.runOnIdle { assertEquals("fluid", tapped) }
    }

    @Test fun guestHidesRowsFromAnOldSnapshot() {
        var login = false
        rule.setContent {
            TestPage(false) {
                ScheduleScreen(
                    CampusData(courses, DataTrustLevel.STALE_CACHE, 1L), "", today, start, 1, false,
                    16.dp, { login = true }, {}, onBack = {},
                )
            }
        }
        rule.onNodeWithText("日").performClick()
        rule.onNodeWithText("流体力学").assertDoesNotExist()
        rule.onNodeWithText("登录后查看课表").assertIsDisplayed()
        rule.capturePage("schedule_guest_light")
        rule.onNodeWithText("登录教务").performClick()
        rule.runOnIdle { assertTrue(login) }
        rule.onNode(hasText("周") and hasClickAction()).performClick()
        rule.onNodeWithTag("schedule-week-pager").assertDoesNotExist()
        rule.onNodeWithContentDescription("下一周").performClick()
        rule.onNodeWithText("第 2 周").assertIsDisplayed()
        rule.onNodeWithText("回本周").performClick()
        rule.onNodeWithText("第 1 周").assertIsDisplayed()
    }

    @Test fun dayDetailKeepsTheFollowingRowInPlaceAndReturnsToTheCourse() {
        rule.setContent {
            TestPage(false) {
                ScheduleScreen(
                    CampusData(courses, DataTrustLevel.TRUSTED_LIVE, 1L), "fixture", today, start, 1, false,
                    16.dp, {}, {}, onBack = {}, onLocateRoom = {},
                )
            }
        }
        rule.onNode(hasText("日") and hasClickAction()).performClick()
        val next = rule.onNode(hasText("化学实验") and hasAnyAncestor(hasScrollToIndexAction()))
        val before = next.fetchSemanticsNode().boundsInRoot.top
        rule.onNodeWithText("流体力学").performClick()
        rule.onNodeWithText("同一时段还有 1 门课").assertIsDisplayed()
        val locate = rule.onNodeWithText("定位楼栋").performScrollTo()
        rule.mainClock.autoAdvance = false
        locate.performClick()
        repeat(10) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
        assertEquals(before, next.fetchSemanticsNode().boundsInRoot.top, 1f)
        rule.mainClock.autoAdvance = true
        rule.onNodeWithText("流体力学").assertIsDisplayed()
        assertEquals(before, next.fetchSemanticsNode().boundsInRoot.top, 1f)
    }

    @Test fun movingACourseAnimatesFromItsOriginalGridCell() {
        val first = course("moved", 1, 1, "调课样例", "工科1-101")
        var row by mutableStateOf(first)
        rule.setContent {
            TestPage(false) {
                WeekTimetableCard(
                    listOf(row), assignCourseColors(listOf(first)), today, start, 1, 5, LocalTime.of(8, 48),
                    placementKey = { it.id }, onCourse = {},
                )
            }
        }
        val courseNode = rule.onNodeWithText("调课样例")
        val origin = courseNode.fetchSemanticsNode().boundsInRoot.center
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { row = first.copy(dayOfWeek = 4, startPeriod = 3, endPeriod = 4) }
        repeat(7) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
        val midway = courseNode.fetchSemanticsNode().boundsInRoot.center
        rule.mainClock.autoAdvance = true
        val destination = courseNode.fetchSemanticsNode().boundsInRoot.center
        assertTrue("Expected intermediate course coordinates", origin.x < midway.x && midway.x < destination.x)
        assertTrue(origin.y < midway.y && midway.y < destination.y)
    }

    @Test fun draggingWeekMovesDateAndCoursesTogether() {
        val first = course("first", 3, 1, "第一周课程", "工科1-101").copy(weeks = listOf(1))
        val second = course("second", 3, 1, "第二周课程", "工科2-202").copy(weeks = listOf(2))
        rule.setContent {
            TestPage(false) {
                ScheduleScreen(
                    CampusData(listOf(first, second), DataTrustLevel.TRUSTED_LIVE, 1L),
                    "fixture", today, start, 1, false, 16.dp, {}, {}, onBack = {},
                )
            }
        }
        val pager = rule.onNodeWithTag("schedule-week-pager")
        rule.onNodeWithText("第一周课程").assertIsDisplayed()
        pager.performTouchInput { swipe(Offset(right * .83f, height * .27f), Offset(right * .16f, height * .27f)) }
        rule.onNodeWithText("第二周课程").assertIsDisplayed()
        rule.onNodeWithText("第一周课程").assertDoesNotExist()
        rule.onNodeWithText("回本周").assertIsDisplayed()
        rule.capturePage("schedule_week_swipe")
        rule.onNodeWithText("回本周").performClick()
        rule.onNodeWithText("第一周课程").assertIsDisplayed()
        pager.performTouchInput { swipe(Offset(right * .17f, height * .27f), Offset(right * .83f, height * .27f)) }
        rule.onNodeWithText("第一周课程").assertIsDisplayed()
        rule.onNodeWithText("回本周").assertDoesNotExist()
    }

    @Test fun dayViewWeekPickerAndArrowsUpdateWithoutMountingTheWeekGrid() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("haust_schedule_ui_v1", Context.MODE_PRIVATE)
        val previousView = prefs.all["week_view"] as? Boolean
        prefs.edit().putBoolean("week_view", false).commit()
        try {
            val termStart = LocalDate.of(2026, 8, 31)
            val saturday = LocalDate.of(2027, 1, 2)
            val sample = listOf(
                course("w17", 6, 1, "第十七周周六课程", "工科1-101").copy(weeks = listOf(17)),
                course("w19", 6, 1, "第十九周周六课程", "工科2-202").copy(weeks = listOf(19)),
            )
            rule.setContent {
                TestPage(false) {
                    ScheduleScreen(
                        CampusData(sample, DataTrustLevel.TRUSTED_LIVE, 1L), "week-day-fixture",
                        saturday, termStart, 18, false, 16.dp, {}, {}, onBack = {},
                    )
                }
            }
            rule.onNodeWithTag("schedule-week-pager").assertDoesNotExist()
            rule.onNodeWithContentDescription("展开周次").performClick()
            rule.onNode(hasText("17") and hasClickAction()).performClick()
            rule.onNodeWithText("第 17 周").assertIsDisplayed()
            rule.onNodeWithText("12/21 – 12/27").assertIsDisplayed()
            rule.onNodeWithText("第十七周周六课程").assertIsDisplayed()
            rule.onNodeWithContentDescription("下一周").performClick()
            rule.onNodeWithText("第 18 周").assertIsDisplayed()
            rule.onNodeWithText("第十七周周六课程").assertDoesNotExist()
            rule.onNodeWithContentDescription("下一周").performClick()
            rule.onNodeWithText("第 19 周").assertIsDisplayed()
            rule.onNodeWithText("第十九周周六课程").assertIsDisplayed()
            rule.onNode(hasText("周") and hasClickAction()).performClick()
            rule.onNodeWithTag("schedule-week-pager").assertIsDisplayed()
            rule.onNodeWithText("第 19 周").assertIsDisplayed()
            rule.onNodeWithText("第十九周周六课程").assertIsDisplayed()
            rule.onNodeWithText("回本周").performClick()
            rule.onNodeWithText("第 18 周").assertIsDisplayed()
            rule.onNodeWithText("第十九周周六课程").assertDoesNotExist()
        } finally {
            val editor = prefs.edit()
            if (previousView == null) editor.remove("week_view") else editor.putBoolean("week_view", previousView)
            editor.commit()
        }
    }

    @Test fun switchWeekOpenConflictAndLocate() {
        var located = ""
        rule.setContent {
            TestPage(true) {
                ScheduleScreen(
                    CampusData(courses, DataTrustLevel.TRUSTED_LIVE, 1L), "fixture", today, start, 1, false,
                    16.dp, {}, {}, onBack = {}, onLocateRoom = { located = it },
                )
            }
        }
        rule.onNodeWithContentDescription("下一周").performClick()
        rule.onNodeWithText("回本周").assertIsDisplayed()
        rule.onNodeWithText("7 天").performClick()
        rule.onNodeWithText("5 天").assertIsDisplayed()
        rule.capturePage("schedule_five_dark")
        rule.onNodeWithText("流体力学").performClick()
        rule.onNodeWithText("同一时段还有 1 门课").assertIsDisplayed()
        rule.capturePage("schedule_sheet_dark")
        rule.onAllNodesWithText("化学实验").onLast().performScrollTo().performClick()
        rule.onNodeWithText("开元工科1-409").assertIsDisplayed()
        rule.onNodeWithText("定位楼栋").performScrollTo().performClick()
        rule.runOnIdle { assertEquals("开元工科1-409", located) }
        rule.onNodeWithText("日").performClick()
        rule.onNodeWithText("3 门课程").assertIsDisplayed()
        rule.capturePage("schedule_day_dark")
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("实践周"))
        rule.onNodeWithText("实践周").performClick()
        rule.onNodeWithText("待定").assertIsDisplayed()
        rule.onNodeWithText("同步日历").assertDoesNotExist()
        rule.onNodeWithText("设为系统闹钟").assertDoesNotExist()
    }
}
