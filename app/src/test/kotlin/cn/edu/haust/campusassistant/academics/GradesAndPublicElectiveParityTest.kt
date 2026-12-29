package cn.edu.haust.campusassistant.academics

import cn.edu.haust.campusassistant.feature.academics.*
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.GradeItem
import org.junit.Assert.*
import org.junit.Test

class GradesAndPublicElectiveParityTest {
    private fun grade(code: String, term: String, category: String, credits: Double, gpa: Double, score: Double = 80.0) =
        GradeItem(code, "示例课程$code", term, credits, score.toString(), score, gpa, category, score >= 60)

    @Test
    fun weightsRoundedTermsWithExclusionsAndFactorOverrides() {
        val rows = listOf(grade("1", "A", "限选", 1.0, 3.02), grade("2", "A", "公选", 1.0, 3.03),
            grade("3", "B", "选修", 2.0, 4.0))
        val result = GradesSummaryCalculator.summarizeGrades(rows)
        assertEquals(listOf(TermGradeSummary("A", 2.0, 3.03), TermGradeSummary("B", 2.0, 4.0)), result.termSummaries)
        assertEquals(3.52, result.haustGpa, 0.0)
        assertEquals(3.51, result.gpa5, 0.0)
        assertEquals(3.0, result.gpa4, 0.0)
        val override = GradesSummaryCalculator.summarizeGrades(rows, excludedIds = setOf("2"),
            factorOverrides = mapOf("1" to 1.2), idOf = { row, _ -> row.courseCode })
        assertEquals(3.87, override.haustGpa, 0.0)
        assertEquals(3.03, GradesSummaryCalculator.summarizeGrades(rows, term = "A").haustGpa, 0.0)
    }

    @Test
    fun forecastsAndFailedCoursesRetainCreditAndScoreSemantics() {
        val rows = listOf(grade("1", "A", "必修", 5.5, 3.6, 86.0), grade("2", "A", "公选", 2.0, 4.0, 90.0),
            grade("3", "B", "必修", 3.0, 0.0, 52.0))
        val result = GradesSummaryCalculator.summarizeGrades(rows)
        assertEquals(31.76, result.totalCreditPoints, 0.0)
        assertEquals(7.5, result.earnedCredits, 0.0)
        assertEquals(10.5, result.totalCredits, 0.0)
        assertEquals(3, result.count)
        assertEquals(1, result.failedCount)
        assertEquals(77.05, result.weightedScore, 0.0)
        val projected = GradesSummaryCalculator.summarizeGrades(rows, projectedCourses =
            listOf(ProjectedGrade("p1", "预计课程", 4.0, 90.0, 1.2)))
        assertEquals(3.51, projected.haustGpa, 0.0)
    }

    @Test
    fun capsFiveBucketsAndDistinguishesPassedEnrolledAndNextRoundRetake() {
        val term = "2026-2027学年第1学期"
        fun timetable(code: String, category: String) =
            CourseItem(code, "示例课程$code", "", "", 1, 1, 2, listOf(1), "1周",
                credits = 2.0, code = code, category = category)
        val audit = PublicElectiveEngine.compute(
            listOf(grade("1", term, "人文社科类", 6.0, 3.0), grade("2", term, "艺体教育类", 2.0, 0.0, 50.0)),
            listOf(timetable("2", "艺体教育类"), timetable("3", "就业指导类")), "2026-2027-1",
            listOf(RoundElectedCourseRef("2", "示例课程2", "艺体教育类", 2.0, "2026-2027-2", "20", "5")),
        )
        assertEquals(5, audit.buckets.size)
        assertEquals(12.0, audit.requiredTotal, 0.0)
        assertEquals(6.0, audit.earnedRawTotal, 0.0)
        assertEquals(4.0, audit.earnedCappedTotal, 0.0)
        assertEquals(8.0, audit.projectedCappedTotal, 0.0)
        assertEquals(4.0, audit.remainingTotal, 0.0)
        assertEquals(PublicElectiveSource.PASSED, audit.doneBuckets.single().passedCourses.single().source)
        assertEquals(listOf(PublicElectiveSource.ELECTED, PublicElectiveSource.ENROLLED),
            audit.inProgressBuckets.flatMap { it.enrolledCourses }.map { it.source })
        assertEquals(1.0, GradesSummaryCalculator.getCourseWeightFactor("自然科学类"), 0.0)
        assertEquals(1.0, GradesSummaryCalculator.getCourseWeightFactor("创新创业类"), 0.0)
        assertEquals(1.0, GradesSummaryCalculator.getCourseWeightFactor("限选"), 0.0)
        assertEquals(1.2, GradesSummaryCalculator.getCourseWeightFactor("专业必修"), 0.0)
    }

    @Test
    fun mapsLevelScoresForWeightedAverageAndInfersTermForPublicElectives() {
        val levelRows = listOf(
            GradeItem("L1", "课程优", "2025-2026 1", 2.0, "优秀", null, 4.5, "集中实践教育教学平台", true),
            GradeItem("L2", "课程良", "2025-2026 1", 2.0, "良好", null, 3.5, "创新创业类", true),
            GradeItem("L3", "课程及格", "2025-2026 1", 1.0, "及格", null, 1.5, "基础教育课程平台", true),
            GradeItem("L4", "课程不及格", "2025-2026 1", 1.0, "不及格", null, 0.0, "基础教育课程平台", false),
        )
        assertEquals(95.0, GradesSummaryCalculator.levelScoreOf("优秀")!!, 0.0)
        assertEquals(85.0, GradesSummaryCalculator.levelScoreOf("良好")!!, 0.0)
        assertEquals(65.0, GradesSummaryCalculator.levelScoreOf("及格")!!, 0.0)
        assertEquals(0.0, GradesSummaryCalculator.levelScoreOf("不及格")!!, 0.0)
        val summary = GradesSummaryCalculator.summarizeGrades(levelRows)
        // (2*95 + 2*85 + 1*65 + 1*0) / 6 = 425 / 6 = 70.83
        assertEquals(70.83, summary.weightedScore, 0.0)

        val currentGrades = listOf(
            GradeItem("1011032", "Python程序设计", "2025-2026 2", 2.0, "91", 91.0, 4.1, "自然科学类", true),
            GradeItem("0611025", "创业心理", "2025-2026 2", 2.0, "良好", null, 3.5, "创新创业类", true),
            GradeItem("6111707", "网络空间安全概论", "2026-2027 1", 2.0, "0", 0.0, 0.0, "自然科学类", false),
            GradeItem("1012029", "概率论与数理统计D", "2026-2027 1", 2.5, "81", 81.0, 3.1, "基础教育课程平台", true),
        )
        val timetable = listOf(
            CourseItem("t1", "概率论与数理统计D(1012029.054)", "", "", 1, 1, 2, listOf(1), "1周", credits = 2.5, code = "1012029", category = "基础教育课程平台"),
            CourseItem("t2", "电影音乐(1511088.001)", "", "", 2, 10, 11, listOf(1), "1周", credits = 2.0, code = "1511088", category = "艺体教育类"),
            CourseItem("t3", "网络空间安全概论", "", "", 0, 0, 0, listOf(2), "2-14", credits = 2.0, code = "6111707", category = "自然科学类"),
        )
        val inferred = PublicElectiveEngine.inferTimetableTerm(explicitTerm = "", courses = timetable, grades = currentGrades)
        assertEquals("2026-2027-1", inferred)

        val audit = PublicElectiveEngine.compute(
            grades = currentGrades,
            enrolledCourses = timetable,
            currentTerm = inferred,
            roundElectedCourses = listOf(
                RoundElectedCourseRef("6111707", "网络空间安全概论", "自然科学类", 2.0, "2026-2027-2", "100", "2528"),
                RoundElectedCourseRef("0611030", "大学生职业发展与就业指导", "就业指导类", 2.0, "2026-2027-2", "101", "2528"),
            ),
        )
        assertEquals(BucketProgressStatus.IN_PROGRESS, audit.buckets.first { it.id == PublicElectiveBucketId.ARTS_PE }.status)
        assertEquals(PublicElectiveSource.ENROLLED, audit.buckets.first { it.id == PublicElectiveBucketId.ARTS_PE }.enrolledCourses.single().source)
        assertEquals(BucketProgressStatus.IN_PROGRESS, audit.buckets.first { it.id == PublicElectiveBucketId.HUMANITIES_SCIENCE }.status)
        assertEquals(PublicElectiveSource.ELECTED, audit.buckets.first { it.id == PublicElectiveBucketId.HUMANITIES_SCIENCE }.enrolledCourses.single().source)
        assertEquals(BucketProgressStatus.IN_PROGRESS, audit.buckets.first { it.id == PublicElectiveBucketId.CAREER }.status)
        assertEquals(BucketProgressStatus.DONE, audit.buckets.first { it.id == PublicElectiveBucketId.INNOVATION }.status)
        assertEquals(BucketProgressStatus.MISSING, audit.buckets.first { it.id == PublicElectiveBucketId.MENTAL_HEALTH }.status)
        assertEquals(2.0, audit.remainingTotal, 0.0)
    }
}
