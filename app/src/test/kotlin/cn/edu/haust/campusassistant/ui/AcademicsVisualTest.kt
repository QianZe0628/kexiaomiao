package cn.edu.haust.campusassistant.ui

import android.view.View
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.haust.campusassistant.data.CampusData
import cn.edu.haust.campusassistant.data.CampusSnapshot
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.campusassistant.feature.academics.AcademicsScreen
import cn.edu.haust.campusassistant.feature.academics.ExamDismissStore
import cn.edu.haust.campusassistant.feature.academics.ExamPhase
import cn.edu.haust.campusassistant.feature.academics.buildExamBoard
import cn.edu.haust.campusassistant.feature.academics.examOccurrences
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.ExamItem
import cn.edu.haust.scraper.eams.GradeItem
import cn.edu.haust.scraper.model.DataTrustLevel
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xhdpi")
class AcademicsVisualTest {
    @get:Rule val rule = createComposeRule()
    private val now = LocalDate.of(2026, 12, 10).atTime(8, 10).atZone(CampusZone).toInstant().toEpochMilli()
    private fun <T> snapshot(vararg rows: T) = CampusData(rows.toList(), DataTrustLevel.TRUSTED_LIVE, 1L)
    private fun exam(label: String, day: String, time: String) =
        ExamItem(label, label, day, time, "开元公教4-305", "06", "")
    private val data = CampusSnapshot(
        username = "sample",
        courses = snapshot(CourseItem("lab", "化学实验", "", "", 1, 1, 2, listOf(1), "1", credits = 3.0)),
        grades = snapshot(
            GradeItem("a", "高等数学", "2026–2027 第一学期", 3.0, "90", 90.0, 4.0, "必修"),
            GradeItem("b", "艺术鉴赏", "2025–2026 第二学期", 2.0, "80", 80.0, 3.0, "公选课-艺体教育"),
            GradeItem("c", "数据结构", "2026–2027 第一学期", 2.0, "未公布", null, null),
        ),
        exams = snapshot(
            exam("力学", "2026-12-01", "08:00-10:00"),
            exam("电路", "2026-12-10", "08:30-10:30"),
            exam("大学英语", "2026-12-15", "09:00-11:00"),
            exam("跨学科实践", "", ""),
        ),
    )
    private var dark by mutableStateOf(false)
    private var located = ""
    private fun render(exams: Boolean = false) {
        rule.setContent {
            var show by remember { mutableStateOf(exams) }
            TestPage(dark) {
                AcademicsScreen(data, now, false, show, { show = it }, 16.dp, {}, {}, onBack = {},
                    onOpenElectives = {}, onLocateRoom = { located = it })
            }
        }
    }
    private fun scrollTo(text: String) {
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text, substring = true))
    }

    @Test fun semesterFilterAndTrialAreReversible() {
        render()
        rule.onNodeWithText("4.08").assertIsDisplayed()
        rule.onNodeWithText("待公布 1 门", substring = true).assertIsDisplayed()
        rule.capturePage("grades_light")
        rule.onNodeWithText("计算方法").performClick()
        rule.onNodeWithText("必修/限选 ×1.2", substring = true).assertIsDisplayed()
        rule.onNodeWithText("收起").performClick()
        rule.onNodeWithText("全部学期").performClick()
        rule.onNodeWithText("2025–2026 第二学期").performClick()
        rule.onNodeWithText("3.00").assertIsDisplayed()
        rule.runOnIdle { dark = true }
        rule.capturePage("grades_dark")
        scrollTo("系数 ×1.0")
        rule.onNodeWithText("系数 ×1.0").performScrollTo().assertIsDisplayed().performClick()
        rule.onNodeWithText("系数 ×1.2").assertIsDisplayed()
        rule.onNodeWithText("计入 GPA").performScrollTo().assertIsDisplayed().performClick()
        rule.onNodeWithText("已排除试算").assertIsDisplayed()
        rule.capturePage("grades_group_dark")
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        rule.onNodeWithText("重置试算").assertIsDisplayed()
        rule.capturePage("grades_trial_dark")
        rule.onNodeWithText("重置试算").performClick()
        rule.onNodeWithText("3.00").assertIsDisplayed()
    }

    @Test fun forecastKeepsCaretInputAndSolves() {
        render()
        rule.onNodeWithText("推算").performClick()
        val target = rule.onNodeWithText("目标 GPA")
        target.performTextReplacement("003.")
        target.assertTextContains("3.")
        target.performTextReplacement("００３．５０")
        target.assertTextContains("3.50")
        target.performImeAction()
        rule.onNodeWithText("71.1 分", substring = true).assertIsDisplayed()
        rule.capturePage("forecast_light")
        target.performTextReplacement("6")
        rule.onNodeWithText("反推所需分数").performClick()
        rule.onNodeWithText("累计 GPA 最高", substring = true).assertIsDisplayed()
        rule.runOnIdle { dark = true }
        scrollTo("预计分")
        rule.onNodeWithText("预计分").performTextReplacement("00090")
        rule.onNodeWithText("预计分").assertTextContains("90")
        rule.capturePage("forecast_inputs_dark")
    }

    @Test fun forecastStaysAboveImeInsets() {
        lateinit var host: View
        var imeHeight = 0
        rule.setContent {
            TestPage(false) {
                host = LocalView.current
                imeHeight = WindowInsets.ime.getBottom(LocalDensity.current)
                AcademicsScreen(data, now, false, false, {}, 16.dp, {}, {}, onBack = {})
            }
        }
        rule.onNodeWithText("推算").performClick()
        val target = rule.onNodeWithText("目标 GPA")
        target.performClick()
        val cover = with(rule.density) { 320.dp.roundToPx() }
        // A focused text field may have a second root for its cursor handle.
        val page = rule.onNode(isRoot() and hasAnyDescendant(hasText("目标 GPA")))
        val rootBottom = page.fetchSemanticsNode().boundsInRoot.bottom
        rule.runOnIdle {
            val overlay = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, cover))
                .setVisible(WindowInsetsCompat.Type.ime(), true)
                .build()
            ViewCompat.dispatchApplyWindowInsets(host, overlay)
        }
        rule.waitForIdle()
        rule.runOnIdle { assertEquals(cover, imeHeight) }
        target.performTextReplacement("003.55")
        target.assertTextContains("3.55")
        page.captureRoboImage("src/test/snapshots/images/forecast_keyboard_insets.png")
        val field = target.fetchSemanticsNode().boundsInRoot
        assertTrue("field $field, keyboard top ${rootBottom - cover}", field.bottom <= rootBottom - cover + 1)
        assertTrue("input clipped by keyboard", field.height > with(rule.density) { 52.dp.toPx() })
    }

    @Test fun showNearestExamLocateRemoveAndRestore() {
        render(exams = true)
        rule.onNodeWithText("20 分钟后").assertIsDisplayed()
        rule.onAllNodesWithText("定位考场").onFirst().performClick()
        rule.runOnIdle { assertEquals("开元公教4-305", located) }
        rule.capturePage("exams_light")
        rule.runOnIdle { dark = true }
        scrollTo("移除已考完")
        rule.onNodeWithText("移除已考完").performClick()
        scrollTo("已移除 1 场考试")
        rule.onNodeWithText("展开").performClick()
        scrollTo("恢复")
        rule.capturePage("exams_removed_dark")
        rule.onNodeWithText("恢复").performClick()
        rule.onNodeWithText("已移除 1 场考试").assertDoesNotExist()
        scrollTo("移除已考完")
        rule.onNodeWithText("力学").assertIsDisplayed()
    }

    @Test fun onlyFinishedRowsCanBeHidden() {
        val rows = examOccurrences(data.exams.items + listOf(
            exam("只有开始", "2026-12-10", "07:30"),
            exam("仅日期", "2026-12-10", ""),
        ))
        val keys = rows.map { ExamDismissStore.dismissKey(it.exam) }.toSet()
        val board = buildExamBoard(rows, keys, now)
        assertEquals(listOf("力学"), board.dismissed.map { it.exam.courseName })
        assertEquals(ExamPhase.LIVE, board.visible.first().phase)
        assertTrue(board.visible.first().occurrence.isUpcoming(now))
        assertEquals("已开考，结束时间待定", board.visible.first().countdown)
        assertEquals(ExamPhase.UNKNOWN, board.visible.last().phase)
        val after = buildExamBoard(rows, keys, now + 80 * 60_000L)
        assertEquals(2, after.dismissed.size)
        assertFalse(after.visible.any { it.occurrence.exam.courseName == "只有开始" })
    }
}
