package cn.edu.haust.campusassistant.feature.academics

import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.GradeItem
import java.text.Normalizer
import kotlin.math.floor

enum class PublicElectiveSource { PASSED, ENROLLED, ELECTED }

data class RoundElectedCourseRef(
    val code: String, val name: String, val category: String, val credits: Double,
    val term: String = "", val lessonId: String = "", val profileId: String = "",
    val source: PublicElectiveSource = PublicElectiveSource.ELECTED,
)

data class PublicElectiveBucketResult(
    val id: PublicElectiveBucketId, val earnedCredits: Double, val inProgressCredits: Double,
    val projectedCredits: Double, val remainingCredits: Double, val remainingEarnedOnly: Double,
    val status: BucketProgressStatus, val passedCourses: List<RoundElectedCourseRef>, val enrolledCourses: List<RoundElectedCourseRef>,
) {
    val label get() = id.label
    val shortLabel get() = id.shortLabel
    val requiredCredits get() = id.requiredCredits
}
data class PublicElectiveAuditResult(
    val requiredTotal: Double, val earnedCappedTotal: Double, val projectedCappedTotal: Double,
    val earnedRawTotal: Double, val inProgressRawTotal: Double, val remainingTotal: Double,
    val buckets: List<PublicElectiveBucketResult>, val hasGradeHistory: Boolean,
) {
    val missingBuckets get() = buckets.filter { it.status == BucketProgressStatus.MISSING }
    val inProgressBuckets get() = buckets.filter { it.status == BucketProgressStatus.IN_PROGRESS }
    val doneBuckets get() = buckets.filter { it.status == BucketProgressStatus.DONE }
}

private val trailingSectionCode = Regex("""\s*[(（]\d{5,}(?:\.\d+)?[)）]\s*$""")
internal fun stripCourseSectionSuffix(name: String): String = name.replace(trailingSectionCode, "").trim()

internal fun electiveIdentity(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase().filterNot(Char::isWhitespace)

internal class ElectiveCourseMatcher {
    private val codes = mutableSetOf<String>()
    private val names = mutableSetOf<String>()
    private val namesWithoutCode = mutableSetOf<String>()
    fun add(code: String, name: String) {
        val normalizedName = electiveIdentity(stripCourseSectionSuffix(name))
        val normalizedCode = electiveIdentity(code)
        if (normalizedCode.isNotEmpty()) codes += normalizedCode
        if (normalizedName.isNotEmpty()) {
            names += normalizedName
            if (normalizedCode.isEmpty()) namesWithoutCode += normalizedName
        }
    }
    fun contains(code: String, name: String): Boolean {
        val normalizedCode = electiveIdentity(code)
        val normalizedName = electiveIdentity(stripCourseSectionSuffix(name))
        return if (normalizedCode.isEmpty()) normalizedName in names
        else normalizedCode in codes || normalizedName in namesWithoutCode
    }
}

object PublicElectiveEngine {
    private val canonicalTermRegex = Regex("^20\\d{2}-20\\d{2}-[123]$")
    fun normalizeBucket(category: String?) = PublicElectiveCalculator.normalizeBucket(category)
    fun normalizeTerm(term: String?) = PublicElectiveCalculator.normalizeTerm(term)
    private fun rounded(value: Double) = floor(value * 10000 + 0.5) / 10000

    fun inferTimetableTerm(
        explicitTerm: String = "",
        courses: List<CourseItem> = emptyList(),
        grades: List<GradeItem> = emptyList(),
        fetchedAtEpochMs: Long? = null,
    ): String {
        val explicit = normalizeTerm(explicitTerm)
        if (canonicalTermRegex.matches(explicit)) return explicit

        if (courses.isNotEmpty() && grades.isNotEmpty()) {
            val matcher = ElectiveCourseMatcher()
            courses.forEach { matcher.add(it.code, it.name) }
            val passedMatched = grades
                .filter { it.passed && matcher.contains(it.courseCode, it.courseName) }
                .map { normalizeTerm(it.semester) }
                .filter { canonicalTermRegex.matches(it) }
            if (passedMatched.isNotEmpty()) return passedMatched.max()
            val anyMatched = grades
                .filter { matcher.contains(it.courseCode, it.courseName) }
                .map { normalizeTerm(it.semester) }
                .filter { canonicalTermRegex.matches(it) }
            if (anyMatched.isNotEmpty()) return anyMatched.max()
        }

        if (fetchedAtEpochMs != null) {
            val date = java.time.Instant.ofEpochMilli(fetchedAtEpochMs)
                .atZone(java.time.ZoneId.of("Asia/Shanghai"))
                .toLocalDate()
            val y = date.year
            val m = date.monthValue
            return when {
                m >= 8 -> "$y-${y + 1}-1"
                m == 1 -> "${y - 1}-$y-1"
                else -> "${y - 1}-$y-2"
            }
        }
        return ""
    }
    fun compute(
        grades: List<GradeItem>, enrolledCourses: List<CourseItem> = emptyList(), currentTerm: String = "",
        roundElectedCourses: List<RoundElectedCourseRef> = emptyList(), hasGradeHistory: Boolean = grades.isNotEmpty(),
    ): PublicElectiveAuditResult {
        val passed = ElectiveCourseMatcher()
        val failed = mutableMapOf<String, ElectiveCourseMatcher>()
        for (grade in grades) {
            if (grade.passed && grade.credits.isFinite() && grade.credits > 0) passed.add(grade.courseCode, grade.courseName)
            if (!grade.passed) failed.getOrPut(normalizeTerm(grade.semester), ::ElectiveCourseMatcher).add(grade.courseCode, grade.courseName)
        }
        val accepted = mutableListOf<RoundElectedCourseRef>()
        val pending = mutableListOf<RoundElectedCourseRef>()
        val acceptedKeys = ElectiveCourseMatcher()
        val pendingKeys = ElectiveCourseMatcher()
        fun add(course: RoundElectedCourseRef) {
            if (normalizeBucket(course.category) == null || !course.credits.isFinite() || course.credits <= 0) return
            val isPassed = course.source == PublicElectiveSource.PASSED
            val matcher = if (isPassed) acceptedKeys else pendingKeys
            val term = normalizeTerm(course.term)
            if (!isPassed && (passed.contains(course.code, course.name) ||
                    (term.isNotEmpty() && failed[term]?.contains(course.code, course.name) == true))) return
            if (matcher.contains(course.code, course.name)) return
            matcher.add(course.code, course.name)
            (if (isPassed) accepted else pending).add(course)
        }
        grades.filter { it.passed }.forEach { add(RoundElectedCourseRef(it.courseCode, it.courseName, it.category,
            it.credits, term = it.semester, source = PublicElectiveSource.PASSED)) }
        enrolledCourses.forEach { add(RoundElectedCourseRef(it.code, it.name, it.category, it.credits ?: 0.0,
            term = currentTerm, source = PublicElectiveSource.ENROLLED)) }
        roundElectedCourses.forEach { add(it.copy(source = PublicElectiveSource.ELECTED)) }
        val buckets = PublicElectiveBucketId.entries.map { id ->
            val p = accepted.filter { normalizeBucket(it.category) == id }
            val e = pending.filter { normalizeBucket(it.category) == id }
            val earned = rounded(p.sumOf { it.credits })
            val progress = rounded(e.sumOf { it.credits })
            val projected = rounded(earned + progress)
            val earnedGap = rounded((id.requiredCredits - earned).coerceAtLeast(0.0))
            val gap = rounded((id.requiredCredits - projected).coerceAtLeast(0.0))
            PublicElectiveBucketResult(id, earned, progress, projected, gap, earnedGap, when {
                earnedGap == 0.0 -> BucketProgressStatus.DONE
                gap == 0.0 -> BucketProgressStatus.IN_PROGRESS
                else -> BucketProgressStatus.MISSING
            }, p, e)
        }
        return PublicElectiveAuditResult(buckets.sumOf { it.requiredCredits },
            rounded(buckets.sumOf { it.earnedCredits.coerceAtMost(it.requiredCredits) }),
            rounded(buckets.sumOf { it.projectedCredits.coerceAtMost(it.requiredCredits) }),
            rounded(accepted.sumOf { it.credits }), rounded(pending.sumOf { it.credits }),
            rounded(buckets.sumOf { it.requiredCredits - it.projectedCredits.coerceAtMost(it.requiredCredits) }), buckets, hasGradeHistory)
    }
}
