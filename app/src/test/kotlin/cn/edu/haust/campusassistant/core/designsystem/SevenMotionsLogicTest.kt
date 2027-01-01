package cn.edu.haust.campusassistant.core.designsystem

import androidx.compose.ui.geometry.Offset
import cn.edu.haust.campusassistant.data.CampusData
import cn.edu.haust.campusassistant.data.CampusSnapshot
import cn.edu.haust.campusassistant.feature.assistant.KxmCatOneShotMemory
import cn.edu.haust.campusassistant.feature.assistant.resolveTrustedPendingTodoCount
import cn.edu.haust.campusassistant.feature.assistant.shouldTriggerClassesDoneRest
import cn.edu.haust.campusassistant.feature.chaoxing.ChaoxingUiState
import cn.edu.haust.scraper.chaoxing.ChaoxingDashboard
import cn.edu.haust.scraper.chaoxing.ChaoxingParser
import cn.edu.haust.scraper.chaoxing.ChaoxingWork
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.ExamItem
import cn.edu.haust.scraper.eams.GradeItem
import cn.edu.haust.scraper.model.DataTrustLevel
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SevenMotionsLogicTest {

    // 1. 科小喵事件去重 & 可信数据判定
    @Test
    fun catOneShotMemoryConsumesOnlyOnce() {
        KxmCatOneShotMemory.clearForTest()
        assertTrue(KxmCatOneShotMemory.tryConsume("event-1"))
        assertFalse(KxmCatOneShotMemory.tryConsume("event-1"))
        assertTrue(KxmCatOneShotMemory.isConsumed("event-1"))
        assertTrue(KxmCatOneShotMemory.tryConsume("event-2"))
        KxmCatOneShotMemory.clearForTest()
    }

    @Test
    fun classesDoneRestRequiresTrustedCoursesAndPastLatestEnd() {
        val monday = LocalDate.of(2026, 9, 7) // Monday
        val course = CourseItem("c1", "高等数学", "教师", "公教1-101", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = listOf(1), weeksText = "1-16")
        val untrusted = CampusSnapshot(username = "u1", courses = CampusData(listOf(course), DataTrustLevel.STALE_CACHE, 100L))
        assertFalse(shouldTriggerClassesDoneRest(untrusted, monday, 1, LocalTime.of(23, 0)))

        val trusted = CampusSnapshot(username = "u1", courses = CampusData(listOf(course), DataTrustLevel.TRUSTED_LIVE, 100L))
        assertFalse(shouldTriggerClassesDoneRest(trusted, monday, 1, LocalTime.of(8, 30)))
        assertFalse(shouldTriggerClassesDoneRest(trusted, monday, null, LocalTime.of(23, 0)))
        assertTrue(shouldTriggerClassesDoneRest(trusted, monday, 1, LocalTime.of(22, 0)))

        val emptyToday = CampusSnapshot(username = "u1", courses = CampusData(emptyList(), DataTrustLevel.TRUSTED_EMPTY, 100L))
        assertFalse(shouldTriggerClassesDoneRest(emptyToday, monday, 1, LocalTime.of(22, 0)))
    }

    @Test
    fun pendingTodoCountReturnsNullWhenUntrusted() {
        val now = 1_760_000_000_000L
        assertNull(resolveTrustedPendingTodoCount(ChaoxingUiState(), now))
        val expired = ChaoxingUiState(
            authExpired = true,
            dashboard = ChaoxingDashboard(works = emptyList(), exams = emptyList(), fetchedAtEpochMs = now),
        )
        assertNull(resolveTrustedPendingTodoCount(expired, now))

        val work = ChaoxingWork(
            workId = "w1", courseId = "c1", clazzId = "cl1",
            title = "习题一", course = "线性代数",
            leftTime = "剩余2天", status = "待提交", uncommitted = true, url = "https://example.com/w1",
        )
        val valid = ChaoxingUiState(
            dashboard = ChaoxingDashboard(works = listOf(work), exams = emptyList(), fetchedAtEpochMs = now),
        )
        assertEquals(1, resolveTrustedPendingTodoCount(valid, now))
        val completed = valid.copy(manualDone = mapOf(ChaoxingParser.getWorkKey(work) to now))
        assertEquals(0, resolveTrustedPendingTodoCount(completed, now))
    }

    // 2. 猫咪下拉刷新阻尼、迟滞阈值与真实结果判定
    @Test
    fun catPullDampingAndThresholdHysteresis() {
        assertEquals(0f, computeCatPullDampedPx(-10f, 100f), 0.0001f)
        assertEquals(0f, computeCatPullDampedPx(0f, 100f), 0.0001f)
        val mid = computeCatPullDampedPx(115f, 100f)
        assertTrue(mid in 50f..70f)
        val far = computeCatPullDampedPx(9999f, 100f)
        assertTrue(far in 95f..100f)

        assertFalse(evaluateCatPullThreshold(59f, 60f, wasArmed = false))
        assertTrue(evaluateCatPullThreshold(60f, 60f, wasArmed = false))
        assertTrue(evaluateCatPullThreshold(52f, 60f, wasArmed = true)) // hysteresis holds armed state
        assertFalse(evaluateCatPullThreshold(45f, 60f, wasArmed = true)) // pulls back cleanly disarms
    }

    @Test
    fun resolveRefreshOutcomeNeverFakesSuccess() {
        val before = CampusRefreshFingerprint(coursesFetchedAt = 100L, examsFetchedAt = 100L, gradesFetchedAt = 100L)
        val unchanged = CampusSnapshot(
            username = "u1",
            courses = CampusData<CourseItem>(emptyList(), DataTrustLevel.TRUSTED_LIVE, 100L),
            grades = CampusData<GradeItem>(emptyList(), DataTrustLevel.TRUSTED_EMPTY, 100L),
            exams = CampusData<ExamItem>(emptyList(), DataTrustLevel.TRUSTED_EMPTY, 100L),
        )
        assertEquals(CatRefreshOutcome.NEUTRAL_DONE, resolveCampusRefreshOutcome(before, unchanged))

        val fresh = unchanged.copy(
            courses = CampusData<CourseItem>(emptyList(), DataTrustLevel.TRUSTED_LIVE, 200L),
        )
        assertEquals(CatRefreshOutcome.SUCCESS, resolveCampusRefreshOutcome(before, fresh))

        val error = unchanged.copy(
            courses = CampusData<CourseItem>(emptyList(), DataTrustLevel.NETWORK_OR_PARSE_ERROR, 200L),
        )
        assertEquals(CatRefreshOutcome.FAILURE, resolveCampusRefreshOutcome(before, error))

        val expired = fresh.copy(
            exams = CampusData<ExamItem>(emptyList(), DataTrustLevel.AUTH_EXPIRED, 200L),
        )
        assertEquals(CatRefreshOutcome.FAILURE, resolveCampusRefreshOutcome(before, expired))
    }

    // 5. 主题圆形扩散最远角半径 & 控制器保护
    @Test
    fun farthestCornerRadiusCoversWholeScreen() {
        assertEquals(500f, computeFarthestCornerRadius(Offset(0f, 0f), 300f, 400f), 0.01f)
        assertEquals(500f, computeFarthestCornerRadius(Offset(300f, 400f), 300f, 400f), 0.01f)
        assertEquals(250f, computeFarthestCornerRadius(Offset(150f, 200f), 300f, 400f), 0.01f)
    }

    @Test
    fun themeRevealSkipsWhenMissingOriginOrSameTheme() {
        val controller = ThemeRevealController()
        controller.syncThemeState(darkTheme = false, systemDark = false)
        var applied = 0
        controller.requestThemeModeChange("light", Offset(100f, 100f)) { applied++ }
        assertEquals(1, applied)
        assertNull(controller.pendingRequest)

        controller.requestThemeModeChange("dark", originInScreenPx = null) { applied++ }
        assertEquals(2, applied)
        assertNull(controller.pendingRequest)

        controller.requestThemeModeChange("dark", Offset(100f, 100f)) { applied++ }
        assertEquals(2, applied) // waits for capture + animation host
        assertEquals(true, controller.pendingRequest?.targetDark)
    }

    // 6. 动态环境背景昼夜/季节/可信天气
    @Test
    fun ambientCircadianAndSeasonAndWeatherRules() {
        assertEquals(CircadianPhase.DAWN, resolveCircadianPhase(LocalTime.of(6, 0)))
        assertEquals(CircadianPhase.DAY, resolveCircadianPhase(LocalTime.of(12, 0)))
        assertEquals(CircadianPhase.DUSK, resolveCircadianPhase(LocalTime.of(17, 30)))
        assertEquals(CircadianPhase.NIGHT, resolveCircadianPhase(LocalTime.of(22, 0)))

        assertEquals(CampusSeason.SPRING, resolveCampusSeason(LocalDate.of(2026, 4, 1)))
        assertEquals(CampusSeason.SUMMER, resolveCampusSeason(LocalDate.of(2026, 7, 1)))
        assertEquals(CampusSeason.AUTUMN, resolveCampusSeason(LocalDate.of(2026, 10, 1)))
        assertEquals(CampusSeason.WINTER, resolveCampusSeason(LocalDate.of(2027, 1, 1)))

        val dayBase = resolveAmbientSkyPalette(CircadianPhase.DAY, CampusSeason.WINTER, darkTheme = false, weather = null)
        val untrustedRain = resolveAmbientSkyPalette(
            CircadianPhase.DAY, CampusSeason.WINTER, darkTheme = false,
            weather = TrustedAmbientWeather(TrustedWeatherKind.RAIN, trusted = false),
        )
        assertEquals(dayBase, untrustedRain)
        assertTrue(dayBase.topReadabilityScrim.alpha >= 0.72f)

        val trustedRain = resolveAmbientSkyPalette(
            CircadianPhase.DAY, CampusSeason.WINTER, darkTheme = false,
            weather = TrustedAmbientWeather(TrustedWeatherKind.RAIN, trusted = true),
        )
        assertFalse(trustedRain.showSunBeam)
        assertTrue(trustedRain.skyTop != dayBase.skyTop)
    }

    // 7. 滚动标题折叠计算
    @Test
    fun collapseProgressClampsAndHandlesNonZeroFirstItem() {
        assertEquals(0f, computeLazyListCollapseProgress(0, 0, 120f), 0.0001f)
        assertEquals(0.5f, computeLazyListCollapseProgress(0, 60, 120f), 0.0001f)
        assertEquals(1f, computeLazyListCollapseProgress(0, 240, 120f), 0.0001f)
        assertEquals(1f, computeLazyListCollapseProgress(1, 0, 120f), 0.0001f)
        assertEquals(0f, computeLazyListCollapseProgress(0, 50, 0f), 0.0001f)
        assertEquals(0.25f, computeScrollCollapseProgress(25, 100f), 0.0001f)
    }
}
