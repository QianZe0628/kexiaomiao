package cn.edu.haust.campusassistant.feature.academics

import cn.edu.haust.scraper.eams.GradeItem
import kotlin.math.floor

data class ProjectedGrade(val id: String, val name: String, val credits: Double, val score: Double, val factor: Double, val enabled: Boolean = true)
data class TermGradeSummary(val term: String, val totalCredits: Double, val haustGpa: Double)
data class GradeSummary(
    val count: Int, val passedCount: Int, val failedCount: Int, val totalCredits: Double,
    val earnedCredits: Double, val totalCreditPoints: Double, val termSummaries: List<TermGradeSummary>,
    val haustGpa: Double, val weightedScore: Double, val gpa5: Double, val gpa4: Double,
)

object GradesSummaryCalculator {
    private val elective = Regex("选修|公选|任选|限选|通识|人文社科|人文社会科学|自然科学|艺体教育|艺术教育|艺术体育|艺体类|就业指导|创新创业|心理健康")
    private val levelScoreEntries = listOf(
        "不及格" to 0.0,
        "不合格" to 0.0,
        "未通过" to 0.0,
        "旷考" to 0.0,
        "缺考" to 0.0,
        "作弊" to 0.0,
        "违纪" to 0.0,
        "优秀" to 95.0,
        "优" to 95.0,
        "良好" to 85.0,
        "良" to 85.0,
        "中等" to 75.0,
        "中" to 75.0,
        "及格" to 65.0,
        "合格" to 75.0,
        "通过" to 75.0,
        "免修" to 85.0,
    )

    fun levelScoreOf(scoreText: String): Double? {
        val s = scoreText.replace(Regex("\\s+"), " ").trim()
        if (s.isEmpty() || s == "--" || s == "-" || s == "—") return null
        return levelScoreEntries.firstOrNull { (k, _) -> s == k || s.contains(k) }?.second
    }

    fun isElectiveCategory(category: String?) = elective.containsMatchIn(category.orEmpty())
    fun getCourseWeightFactor(category: String?, override: Double? = null) =
        if (override == 1.0 || override == 1.2) override else if (isElectiveCategory(category)) 1.0 else 1.2

    // The native parser's grade rows do not contain the TS UI's row ID.
    fun gradeId(grade: GradeItem, index: Int) = "${grade.semester}|${grade.courseCode}|${grade.courseName}|$index"

    fun gradeScoreToGpa5(score: Double): Double =
        if (!score.isFinite() || score < 60) 0.0 else decimal((score - 50) / 10).coerceIn(1.0, 5.0)
    fun gradeScoreToGpa4(score: Double): Double {
        if (!score.isFinite()) return 0.0
        return when {
            score >= 90 -> 4.0
            score >= 85 -> 3.7
            score >= 82 -> 3.3
            score >= 78 -> 3.0
            score >= 75 -> 2.7
            score >= 72 -> 2.3
            score >= 68 -> 2.0
            score >= 64 -> 1.5
            score >= 60 -> 1.0
            else -> 0.0
        }
    }
    private fun rounded(value: Double) = floor((value + 1e-9) * 100 + 0.5) / 100
    private fun decimal(value: Double) =
        java.math.BigDecimal(value).setScale(2, java.math.RoundingMode.HALF_UP).toDouble()
    private data class Term(var credits: Double = 0.0, var points: Double = 0.0)

    fun summarizeGrades(
        records: List<GradeItem>, term: String? = null, excludedIds: Set<String> = emptySet(),
        factorOverrides: Map<String, Double> = emptyMap(), projectedCourses: List<ProjectedGrade> = emptyList(),
        idOf: (GradeItem, Int) -> String = ::gradeId,
    ): GradeSummary {
        val filter = term?.takeUnless { it.isEmpty() || it == "all" }
        val terms = linkedMapOf<String, Term>()
        var count = 0
        var passedCount = 0
        var earned = 0.0
        var scoreCredits = 0.0
        var scores = 0.0
        var points5 = 0.0
        var points4 = 0.0
        fun add(term: String, credits: Double, score: Double?, gpa: Double?, passed: Boolean, factor: Double) {
            count++
            if (passed) {
                passedCount++
                earned += credits
            }
            if (credits <= 0) return
            val g5 = gpa ?: score?.let(::gradeScoreToGpa5)
            if (g5 != null) {
                val g4 = score?.let(::gradeScoreToGpa4) ?: decimal((g5 / 5) * 4).coerceIn(0.0, 4.0)
                val bucket = terms.getOrPut(term, ::Term)
                bucket.credits += credits
                bucket.points += credits * g5 * factor
                points5 += credits * g5
                points4 += credits * g4
            }
            if (score != null) {
                scoreCredits += credits
                scores += credits * score
            }
        }
        records.forEachIndexed { index, grade ->
            if (filter != null && grade.semester != filter) return@forEachIndexed
            val id = idOf(grade, index)
            if (id !in excludedIds) add(grade.semester, grade.credits, grade.numericScore ?: levelScoreOf(grade.scoreText), grade.gpa, grade.passed,
                getCourseWeightFactor(grade.category, factorOverrides[id]))
        }
        for (projected in projectedCourses) {
            if (!projected.enabled || !projected.credits.isFinite() || projected.credits <= 0 ||
                !projected.score.isFinite() || projected.score < 0) continue
            val score = projected.score.coerceAtMost(100.0)
            add(filter ?: "预计学期", projected.credits, score, null, score >= 60, projected.factor)
        }
        val credits = terms.values.sumOf { it.credits }
        val termSummaries = terms.map { (name, value) -> TermGradeSummary(name, value.credits, rounded(value.points / value.credits)) }
        fun weighted(points: Double) = if (credits > 0) rounded(points / credits) else 0.0
        return GradeSummary(count, passedCount, count - passedCount, rounded(credits), rounded(earned),
            rounded(terms.values.sumOf { it.points }), termSummaries,
            weighted(termSummaries.sumOf { it.haustGpa * it.totalCredits }),
            if (scoreCredits > 0) rounded(scores / scoreCredits) else 0.0, weighted(points5), weighted(points4))
    }
}
