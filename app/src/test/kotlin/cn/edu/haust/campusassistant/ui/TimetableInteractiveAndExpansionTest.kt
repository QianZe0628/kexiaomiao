package cn.edu.haust.campusassistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.KeXiaoMiaoTheme
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidButtonFeedback
import cn.edu.haust.campusassistant.feature.chargers.ChargerPortDetailScreen
import cn.edu.haust.campusassistant.feature.schedule.GridSlot
import cn.edu.haust.campusassistant.feature.schedule.WeekTimetableCard
import cn.edu.haust.scraper.chargers.ChargerConnector
import cn.edu.haust.scraper.chargers.ChargerSiteRow
import cn.edu.haust.scraper.chargers.ChargerStationItem
import cn.edu.haust.scraper.eams.CourseItem
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class TimetableInteractiveAndExpansionTest {
    @get:Rule val rule = createComposeRule()

    private val courseA = CourseItem(
        id = "c1",
        name = "材料力学C",
        teacher = "张老师",
        room = "开元公教5-202",
        dayOfWeek = 2,
        startPeriod = 1,
        endPeriod = 2,
        weeks = listOf(14),
        weeksText = "14",
    )

    private val courseB = CourseItem(
        id = "c2",
        name = "习近平新时代中国特色社会主义思想概论",
        teacher = "李老师",
        room = "开元公教5-202",
        dayOfWeek = 1,
        startPeriod = 3,
        endPeriod = 4,
        weeks = listOf(14),
        weeksText = "14",
    )

    @Test
    fun emptySlotTapTriggersQuickAddWithSmartSpan() {
        var addedSlot: GridSlot? = null
        rule.setContent {
            KeXiaoMiaoTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize().background(IrisKeepsake.palette.ground).padding(12.dp)) {
                    WeekTimetableCard(
                        courses = listOf(courseA, courseB),
                        courseColors = emptyMap(),
                        today = LocalDate.of(2026, 12, 1),
                        termStart = LocalDate.of(2026, 8, 31),
                        week = 14,
                        dayCount = 5,
                        nowTime = LocalTime.of(10, 0),
                        canEdit = true,
                        onEmptySlotTap = { addedSlot = it },
                        onCourse = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        // Tap top-left empty Monday period 1 (x right of 40dp gutter, y below 54dp header)
        rule.onRoot().performTouchInput {
            click(Offset(x = 240f, y = 260f))
        }
        rule.waitForIdle()
        assertEquals(GridSlot(dayOfWeek = 1, startPeriod = 1, endPeriod = 2), addedSlot)
    }

    @Test
    fun longPressDragMovesCourseAndShowsSnapPreview() {
        var movedTarget: Pair<CourseItem, GridSlot>? = null
        rule.setContent {
            KeXiaoMiaoTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize().background(IrisKeepsake.palette.ground).padding(12.dp)) {
                    WeekTimetableCard(
                        courses = listOf(courseA, courseB),
                        courseColors = emptyMap(),
                        today = LocalDate.of(2026, 12, 1),
                        termStart = LocalDate.of(2026, 8, 31),
                        week = 14,
                        dayCount = 5,
                        nowTime = LocalTime.of(10, 0),
                        canEdit = true,
                        onMoveCourse = { c, slot -> movedTarget = c to slot },
                        onCourse = {},
                    )
                }
            }
        }
        rule.mainClock.autoAdvance = false
        rule.waitForIdle()

        val node = rule.onNodeWithContentDescription("材料力学C，开元公教5-202")
        node.performTouchInput {
            down(center)
        }
        // Hold past long-press timeout (~500ms)
        rule.mainClock.advanceTimeBy(700)
        rule.mainClock.advanceTimeByFrame()
        node.performTouchInput {
            moveBy(Offset(x = 220f, y = 390f))
        }
        repeat(4) { rule.mainClock.advanceTimeByFrame() }
        rule.onRoot().captureRoboImage("src/test/snapshots/images/motion7_schedule_drag_preview.png")

        node.performTouchInput {
            up()
        }
        repeat(4) { rule.mainClock.advanceTimeByFrame() }
        rule.waitForIdle()

        assertNotNull("Expected course move callback after long-press drag", movedTarget)
        assertEquals(courseA.id, movedTarget!!.first.id)
        assertEquals(3, movedTarget!!.second.dayOfWeek)
        assertEquals(3, movedTarget!!.second.startPeriod)
        assertEquals(4, movedTarget!!.second.endPeriod)
    }

    @Test
    fun morphingLiquidButtonsRenderAllFeedbackStates() {
        var state by mutableStateOf(LiquidButtonFeedback.IDLE)
        rule.setContent {
            KeXiaoMiaoTheme(darkTheme = false) {
                Column(
                    modifier = Modifier.fillMaxSize().background(IrisKeepsake.palette.ground).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    LiquidButton("提交选课", onClick = {}, feedback = LiquidButtonFeedback.IDLE, modifier = Modifier.fillMaxWidth())
                    LiquidButton("正在提交…", onClick = {}, feedback = LiquidButtonFeedback.LOADING, modifier = Modifier.fillMaxWidth())
                    LiquidButton("已成功选上", onClick = {}, feedback = LiquidButtonFeedback.SUCCESS, modifier = Modifier.fillMaxWidth())
                    LiquidButton("提交未完成", onClick = {}, feedback = LiquidButtonFeedback.FAILURE, modifier = Modifier.fillMaxWidth())
                    LiquidButton(
                        text = "动态切换按钮",
                        onClick = { state = LiquidButtonFeedback.SUCCESS },
                        feedback = state,
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("src/test/snapshots/images/motion7_morph_buttons.png")
        rule.runOnUiThread {
            state = LiquidButtonFeedback.SUCCESS
            Snapshot.sendApplyNotifications()
        }
        rule.waitForIdle()
    }

    @Test
    fun chargerPortDetailAnimatedProgressRendersInDarkMode() {
        val row = ChargerSiteRow(
            key = "shuangxin:s1",
            provider = "shuangxin",
            providerName = "双新电器",
            name = "公教楼02北区",
            rawName = "公教楼02北区",
            areaId = "kaiyuan",
            zoneLabel = "北区",
            deviceCount = 1,
            totalPorts = 20,
            freePorts = 9,
            chargingPorts = 11,
            maxElapsedMinutes = 240,
            distanceMeters = 100,
            lat = 34.6064,
            lng = 112.4235,
            full = false,
            stationIds = listOf("s1"),
        )
        val device = ChargerStationItem(
            provider = "shuangxin",
            stationId = "s1",
            name = "公教楼02北区-1号",
            freePorts = 9,
            totalPorts = 20,
            chargingPorts = 11,
            connectors = emptyList(),
        )
        val connector = ChargerConnector(
            connectorId = "3",
            status = "CHARGING",
            elapsedMinutes = 180.0,
            power = 160.0,
        )
        rule.setContent {
            KeXiaoMiaoTheme(darkTheme = true) {
                ChargerPortDetailScreen(
                    row = row,
                    device = device,
                    connector = connector,
                    onBack = {},
                )
            }
        }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("src/test/snapshots/images/motion7_port_progress_dark.png")
    }
}
