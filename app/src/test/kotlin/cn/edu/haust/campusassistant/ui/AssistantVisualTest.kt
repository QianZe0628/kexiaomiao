package cn.edu.haust.campusassistant.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.haust.campusassistant.data.CampusData
import cn.edu.haust.campusassistant.data.CampusSnapshot
import cn.edu.haust.campusassistant.feature.assistant.AssistantContent
import cn.edu.haust.campusassistant.feature.chaoxing.ChaoxingUiState
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.model.DataTrustLevel
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xhdpi")
class AssistantVisualTest {
    @get:Rule val ui = createComposeRule()
    private val monday = LocalDate.of(2025, 3, 3)
    private val sample = CampusSnapshot(
        username = "fixture-A",
        courses = CampusData(
            listOf(
                CourseItem("a", "工程制图", "", "公教 3", 1, 1, 2, listOf(1), "", credits = 2.0),
                CourseItem("b", "理论力学", "", "公教 1", 2, 3, 6, listOf(1), "", credits = 3.0),
                CourseItem("c", "大学英语", "", "公教 2", 5, 5, 6, listOf(1), "", credits = 2.0),
            ), DataTrustLevel.TRUSTED_LIVE,
        ),
        exams = CampusData(trust = DataTrustLevel.TRUSTED_EMPTY),
    )

    @Test fun accountChangeClearsChatDraftAndCounts() {
        var data by mutableStateOf(sample)
        ui.setContent { TestPage(false) { AssistantContent(data, ChaoxingUiState(), monday, 1) } }
        ui.onNodeWithText("今天还有什么课").performClick()
        ui.onNodeWithText("工程制图", substring = true).assertIsDisplayed()
        ui.capturePage("assistant_local_light")
        ui.onNodeWithText("AI 对话").performClick()
        ui.onNodeWithText("今日课程 1 次 · 待考 0 场").assertIsDisplayed()
        val toggle = ui.onNodeWithContentDescription("附带本次统计数据")
        toggle.assertIsOff().performClick().assertIsOn()
        ui.runOnIdle { data = sample.copy(courses = CampusData(trust = DataTrustLevel.TRUSTED_EMPTY)) }
        toggle.assertIsOff()
        ui.onNodeWithText("今日课程 0 次 · 待考 0 场").assertIsDisplayed()
        ui.onNodeWithContentDescription("输入问题").performTextInput("未发送的问题")
        ui.runOnIdle { data = CampusSnapshot(username = "fixture-B") }
        ui.onNodeWithText("工程制图", substring = true).assertDoesNotExist()
        ui.onNodeWithText("AI 对话").performClick()
        ui.onNodeWithText("未发送的问题").assertDoesNotExist()
        ui.onNodeWithText("仅本次附带统计").assertDoesNotExist()
    }

    @Test fun openingAnUnconfiguredProviderNeverDropsOrSendsTheDraft() {
        ui.setContent { TestPage(true) { AssistantContent(sample, ChaoxingUiState(), monday, 1) } }
        ui.onNodeWithText("AI 对话").performClick()
        ui.assertFullText("配置模型", "仅本次附带统计")
        ui.onNodeWithContentDescription("输入问题").performTextInput("帮我列一份复习计划")
        ui.capturePage("assistant_ai_dark")
        ui.onNodeWithContentDescription("发送问题").performClick()
        ui.onNodeWithText("模型设置").assertIsDisplayed()
        ui.onNodeWithText("自定义").performClick()
        ui.onNodeWithText("保存配置").performClick()
        ui.waitUntil(6000L) {
            ui.onAllNodes(androidx.compose.ui.test.hasText("请填写 HTTPS", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNode(isDialog()).captureRoboImage("src/test/snapshots/images/assistant_config_dark.png")
        ui.onNodeWithContentDescription("关闭模型设置").performClick()
        ui.onNodeWithText("帮我列一份复习计划").assertIsDisplayed()
        ui.onNodeWithContentDescription("清空对话").assertDoesNotExist()
    }

    @Test fun examGradesAndExamDatesRouteToDifferentOfflineAnswers() {
        ui.setContent { TestPage(false) { AssistantContent(sample, ChaoxingUiState(), monday, 1) } }
        ui.onNodeWithContentDescription("输入问题").performTextInput("考试成绩")
        ui.onNodeWithContentDescription("发送问题").performClick()
        ui.onNodeWithText("成绩尚未同步。").assertIsDisplayed()
        ui.onNodeWithContentDescription("输入问题").performTextInput("下次考试")
        ui.onNodeWithContentDescription("发送问题").performClick()
        ui.onNodeWithText("已同步的教务考表暂无考试安排。").assertIsDisplayed()
    }

    @Test fun reportUsesCurrentTimetableAndPreservesUnknownGrades() {
        ui.setContent { TestPage(true) { AssistantContent(sample, ChaoxingUiState(), monday, 1) } }
        ui.onNodeWithText("学期回顾").performClick()
        ui.onNodeWithText("上一张").assertIsNotEnabled()
        ui.onNodeWithText("下一张").performClick()
        ui.onNodeWithText("周二").assertIsDisplayed()
        ui.onNodeWithText("课表按星期统计，共 8 节").assertIsDisplayed()
        ui.capturePage("assistant_week_dark")
        ui.onNodeWithText("下一张").performClick()
        ui.onNodeWithText("成绩尚未同步。").assertIsDisplayed()
        ui.onNodeWithText("上一张").performClick()
        ui.onNodeWithText("周二").assertIsDisplayed()
    }
}
