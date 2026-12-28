package cn.edu.haust.campusassistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.KeXiaoMiaoTheme
import cn.edu.haust.campusassistant.data.CampusData
import cn.edu.haust.campusassistant.data.CampusSnapshot
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveCalculator
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveCard
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveCardMode
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveEngine
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveSource
import cn.edu.haust.campusassistant.feature.academics.RoundElectedCourseRef
import cn.edu.haust.campusassistant.feature.electives.ElectiveTimetableCellUi
import cn.edu.haust.campusassistant.feature.electives.ElectiveTimetableCourseUi
import cn.edu.haust.campusassistant.feature.electives.ElectiveTimetableGridUi
import cn.edu.haust.campusassistant.feature.electives.ElectiveTimetableSection
import cn.edu.haust.campusassistant.feature.electives.buildElectiveTimetableUnits
import cn.edu.haust.campusassistant.feature.evaluation.EvaluationRowUi
import cn.edu.haust.campusassistant.feature.evaluation.EvaluationRulesUi
import cn.edu.haust.campusassistant.feature.evaluation.EvaluationScreen
import cn.edu.haust.campusassistant.feature.evaluation.EvaluationUiState
import cn.edu.haust.campusassistant.feature.evaluation.EvaluationUiStatus
import cn.edu.haust.campusassistant.feature.evaluation.validateEvaluationUiDraft
import cn.edu.haust.campusassistant.feature.resources.ResourcesContent
import cn.edu.haust.campusassistant.feature.resources.ResourcesHubTab
import cn.edu.haust.campusassistant.feature.resources.ResourcesUiState
import cn.edu.haust.campusassistant.core.database.AccountMetaEntity
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.GradeItem
import cn.edu.haust.scraper.model.DataTrustLevel
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ElectivesAndEvaluationVisualParityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleGradesSnapshot(): CampusSnapshot {
        val grades = listOf(
            GradeItem(
                semester = "2026-2027 1",
                courseCode = "1011032",
                courseName = "概率论与数理统计D",
                credits = 2.5,
                category = "基础教育课程平台",
                scoreText = "81",
                numericScore = 81.0,
                gpa = 3.1,
                passed = true,
            ),
            GradeItem(
                semester = "2026-2027 1",
                courseCode = "0411099",
                courseName = "网络空间安全概论",
                credits = 2.0,
                category = "自然科学类",
                scoreText = "0",
                numericScore = 0.0,
                gpa = 0.0,
                passed = false,
            ),
            GradeItem(
                semester = "2025-2026 2",
                courseCode = "0611025",
                courseName = "大学生心理健康与创业心理",
                credits = 2.0,
                category = "创新创业类",
                scoreText = "良好",
                numericScore = 85.0,
                gpa = 3.5,
                passed = true,
            ),
            GradeItem(
                semester = "2025-2026 2",
                courseCode = "1011032B",
                courseName = "Python程序设计",
                credits = 2.0,
                category = "自然科学类",
                scoreText = "92",
                numericScore = 92.0,
                gpa = 4.2,
                passed = true,
            ),
        )
        val enrolled = listOf(
            CourseItem(
                id = "c1",
                name = "电影音乐",
                teacher = "陈老师",
                room = "公教5-101",
                dayOfWeek = 2,
                startPeriod = 10,
                endPeriod = 11,
                weeks = (1..16).toList(),
                weeksText = "1-16周",
                category = "艺体教育类",
                credits = 2.0,
            ),
        )
        return CampusSnapshot(
            username = "202500000000",
            account = AccountMetaEntity(
                studentId = "202500000000",
                studentName = "测试同学",
                eamsIds = "",
                semesterId = "1",
                semesterName = "2026-2027 1",
                lastSyncEpochMs = 1798434000000L,
            ),
            grades = CampusData(
                items = grades,
                trust = DataTrustLevel.TRUSTED_LIVE,
                fetchedAt = 1798434000000L,
            ),
            courses = CampusData(items = enrolled, trust = DataTrustLevel.TRUSTED_LIVE),
        )
    }

    @Test
    fun gradesPanelWithData_darkTheme() {
        val snap = sampleGradesSnapshot()
        composeRule.setContent {
            KeXiaoMiaoTheme(darkTheme = true) {
                Box(Modifier.fillMaxSize().background(IrisKeepsake.palette.ground)) {
                    ResourcesContent(
                        state = ResourcesUiState(),
                        initialTab = ResourcesHubTab.GPA,
                        campusData = snap,
                        schoolSignedIn = true,
                    )
                }
            }
        }
        composeRule.onNodeWithText("公选课毕业学分进度").assertIsDisplayed()
        composeRule.onNodeWithText("勾选试算").assertIsDisplayed()
        composeRule.onNodeWithText("仅看公选 (3)").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("src/test/snapshots/images/grades_panel_dark.png")
    }

    @Test
    fun evaluationScreen_darkThemeWithPreset() {
        val state = EvaluationUiState(
            status = EvaluationUiStatus.OK,
            term = "2026-2027 第1学期",
            loggedIn = true,
            rows = listOf(
                EvaluationRowUi(1, "s1", "c1", "结构力学（1）", "张老师", "必修", "0101"),
                EvaluationRowUi(2, "s2", "c2", "房屋建筑学A", "李老师", "必修", "0102"),
                EvaluationRowUi(3, "s3", "c3", "土木工程材料", "王老师", "必修", "0103"),
                EvaluationRowUi(4, "s4", "c4", "工程地质A", "赵老师", "必修", "0104"),
                EvaluationRowUi(5, "s5", "c5", "科技应用英语", "刘老师", "限选", "0105"),
            ),
        )
        composeRule.setContent {
            KeXiaoMiaoTheme(darkTheme = true) {
                EvaluationScreen(state = state)
            }
        }
        composeRule.onNodeWithText("终结性评教").assertIsDisplayed()
        composeRule.onNodeWithText("高分好评梯度").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("全部规则已通过，可提交").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("src/test/snapshots/images/evaluation_dark.png")
    }

    @Test
    fun electiveTimetable_lightTheme() {
        val units = buildElectiveTimetableUnits(includeNoon = true)
        val cells = linkedMapOf<String, ElectiveTimetableCellUi>()
        cells["1-1"] = ElectiveTimetableCellUi.Block(
            weekday = 1,
            startUnit = 1,
            endUnit = 2,
            rowSpan = 2,
            scheduled = listOf(
                ElectiveTimetableCourseUi("l1", "土木工程材料", 3.0, "王老师", "开元校区", "必修", "周一 1-2节", preElected = true),
            ),
        )
        cells["1-2"] = ElectiveTimetableCellUi.Spanned
        cells["3-5"] = ElectiveTimetableCellUi.Block(
            weekday = 3,
            startUnit = 5,
            endUnit = 6,
            rowSpan = 2,
            scheduled = listOf(
                ElectiveTimetableCourseUi("l2", "房屋建筑学A", 2.5, "李老师", "开元校区", "必修", "周三 5-6节", preElected = false),
            ),
        )
        cells["3-6"] = ElectiveTimetableCellUi.Spanned
        cells["2-10"] = ElectiveTimetableCellUi.Block(
            weekday = 2,
            startUnit = 10,
            endUnit = 11,
            rowSpan = 2,
            candidates = List(14) { idx ->
                ElectiveTimetableCourseUi(
                    "c$idx",
                    "选修课${idx + 1}",
                    2.0,
                    "教师${idx + 1}",
                    "开元校区",
                    "人文社科类",
                    "周二 10-11节",
                    fillsMissingBucket = idx < 3,
                    isOnline = idx % 2 == 0,
                    seatText = "余 12/60",
                )
            },
        )
        cells["2-11"] = ElectiveTimetableCellUi.Spanned

        val grid = ElectiveTimetableGridUi(
            units = units,
            cells = cells,
            unscheduledScheduled = listOf(
                ElectiveTimetableCourseUi("o1", "大学英语四级实践", 2.0, isOnline = true),
                ElectiveTimetableCourseUi("o2", "创新创业思维", 2.0, isOnline = true, preElected = true),
            ),
            unscheduledCandidateCount = 18,
            termCredits = 30.0,
            termCreditLimit = 40.0,
        )

        composeRule.setContent {
            KeXiaoMiaoTheme(darkTheme = false) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(IrisKeepsake.palette.ground)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                ) {
                    ElectiveTimetableSection(grid = grid, onViewOnlineCandidates = {})
                }
            }
        }
        composeRule.onNodeWithText("本学期学分上限：40（已选 30）").assertIsDisplayed()
        composeRule.onNodeWithText("土木工程材料").assertIsDisplayed()
        composeRule.onNodeWithText("14").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("src/test/snapshots/images/elective_timetable_light.png")
    }

    @Test
    fun publicElectiveCardExpanded_lightTheme() {
        val snap = sampleGradesSnapshot()
        val audit = PublicElectiveCalculator.compute(
            grades = snap.grades.items,
            enrolledCourses = snap.courses.items,
            currentTerm = "2026-2027 1",
        )
        composeRule.setContent {
            KeXiaoMiaoTheme(darkTheme = false) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(IrisKeepsake.palette.ground)
                        .padding(16.dp),
                ) {
                    PublicElectiveCard(
                        audit = audit,
                        mode = PublicElectiveCardMode.EXPANDED,
                        onOpenElectivesForBucket = {},
                    )
                }
            }
        }
        composeRule.onNodeWithText("公选课毕业学分进度").assertIsDisplayed()
        composeRule.onNodeWithText("去选课中心补齐缺口").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("src/test/snapshots/images/public_elective_expanded_light.png")
    }

    @Test
    fun publicElectiveCardWithElectedCourses_showsElectedAndZeroGap() {
        val snap = sampleGradesSnapshot()
        val elected = listOf(
            RoundElectedCourseRef("0511039", "看电影学经济", "人文社科类", 2.0, "2026-2027 2", "101", "p1", PublicElectiveSource.ELECTED),
            RoundElectedCourseRef("0611030", "大学生职业发展与就业指导", "就业指导类", 2.0, "2026-2027 2", "102", "p1", PublicElectiveSource.ELECTED),
            RoundElectedCourseRef("1511001", "大学生心理健康教育", "心理健康类", 2.0, "2026-2027 2", "103", "p1", PublicElectiveSource.ELECTED),
        )
        val audit = PublicElectiveEngine.compute(
            grades = snap.grades.items,
            enrolledCourses = snap.courses.items,
            currentTerm = "2026-2027 1",
            roundElectedCourses = elected,
        )
        org.junit.Assert.assertTrue(audit.missingBuckets.isEmpty())
        composeRule.setContent {
            KeXiaoMiaoTheme(darkTheme = true) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(IrisKeepsake.palette.ground)
                        .padding(16.dp),
                ) {
                    PublicElectiveCard(
                        audit = audit,
                        mode = PublicElectiveCardMode.EXPANDED,
                        onOpenElectivesForBucket = {},
                    )
                }
            }
        }
        composeRule.onNodeWithText("在修/已选可齐").assertIsDisplayed()
        composeRule.onNodeWithText("已选 · 看电影学经济 (2分)").assertIsDisplayed()
        composeRule.onNodeWithText("已选 · 大学生职业发展与就业指导 (2分)").assertIsDisplayed()
        composeRule.onNodeWithText("已选 · 大学生心理健康教育 (2分)").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("src/test/snapshots/images/public_elective_elected_dark.png")
    }

    @Test
    fun evaluationRules_respectInclusiveVsExclusiveThreshold() {
        val rows = listOf(
            EvaluationRowUi(1, "s1", "c1", "课程1", "师1"),
            EvaluationRowUi(2, "s2", "c2", "课程2", "师2"),
            EvaluationRowUi(3, "s3", "c3", "课程3", "师3"),
            EvaluationRowUi(4, "s4", "c4", "课程4", "师4"),
            EvaluationRowUi(5, "s5", "c5", "课程5", "师5"),
        )
        val scores = mapOf("s1" to "95", "s2" to "94", "s3" to "90", "s4" to "86", "s5" to "84")
        val exclusive = validateEvaluationUiDraft(rows, scores, EvaluationRulesUi(inclusiveHighThreshold = false))
        val inclusive = validateEvaluationUiDraft(rows, scores, EvaluationRulesUi(inclusiveHighThreshold = true))
        org.junit.Assert.assertEquals(2, exclusive.highCount)
        org.junit.Assert.assertTrue(exclusive.valid)
        org.junit.Assert.assertEquals(3, inclusive.highCount)
        org.junit.Assert.assertFalse(inclusive.valid)
    }
}
