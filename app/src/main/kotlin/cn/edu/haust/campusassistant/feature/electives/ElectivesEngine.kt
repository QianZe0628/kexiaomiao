package cn.edu.haust.campusassistant.feature.electives

import cn.edu.haust.campusassistant.feature.academics.*
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.GradeItem
import java.text.Collator
import java.util.Locale

enum class ElectiveSortMode { ONLINE_FIRST, CREDIT_DESC, NEED_FIRST, REMAIN_DESC, NO_CONFLICT }
enum class ElectiveTab { PUBLIC, MAJOR, ENROLLED }
enum class ElectiveDuplicateKind { NONE, ALREADY_PASSED, CURRENTLY_ENROLLED }
enum class ElectiveConflictSource { TIMETABLE, ELECTED }
data class ElectiveFilterState(
    val tab: ElectiveTab = ElectiveTab.PUBLIC, val bucket: PublicElectiveBucketId? = null,
    val onlyMissing: Boolean = false, val onlyOnline: Boolean = false, val hideConflicts: Boolean = false,
    val onlyAvailable: Boolean = false, val query: String = "", val sortMode: ElectiveSortMode = ElectiveSortMode.ONLINE_FIRST,
)
data class ElectiveConflict(
    val withCourseName: String, val withCourseCode: String, val source: ElectiveConflictSource,
    val weekday: Int, val overlapWeeks: List<Int>, val overlapPeriods: List<Int>,
) {
    val summary get() = "$withCourseName · 周${"一二三四五六日"[weekday - 1]}第${overlapPeriods.joinToString("、")}节"
}
data class AnnotatedElectiveCourse(
    val course: ElectiveCourse, val bucketProgress: PublicElectiveBucketResult?,
    val conflicts: List<ElectiveConflict>, val duplicateKind: ElectiveDuplicateKind, val remainingSeats: Int?,
) {
    val fillsMissingBucket get() = (bucketProgress?.remainingCredits ?: 0.0) > 0 && course.credits > 0
    val bucketStatus get() = bucketProgress?.status
    val hasConflict get() = conflicts.isNotEmpty()
    val isFull get() = remainingSeats == 0
    val isSelected get() = course.elected || course.preElected
}
data class ElectiveBucketGroup(val bucket: PublicElectiveBucketId?, val courses: List<AnnotatedElectiveCourse>)
data class ElectiveTimetableUnit(val unit: Int, val label: String)
enum class ElectiveTimetableKind { EMPTY, ELECTED, PRE_ELECTED, CANDIDATES, SPANNED }
data class ElectiveTimetableBlock(
    val weekday: Int, val startUnit: Int, val endUnit: Int, val rowSpan: Int, val kind: ElectiveTimetableKind,
    val scheduled: List<ElectiveCourse> = emptyList(), val candidates: List<AnnotatedElectiveCourse> = emptyList(),
)
data class ElectiveTimetableGrid(
    val units: List<ElectiveTimetableUnit>,
    val cells: Map<String, ElectiveTimetableBlock>,
    val unscheduledScheduled: List<ElectiveCourse>, val unscheduledCandidateCount: Int,
    val electedCount: Int, val preElectedCount: Int, val candidateCount: Int,
    val unscheduledOnline: List<ElectiveCourse>,
)

enum class RetakeStatus { PENDING, ELECTED_THIS_ROUND, IN_PROGRESS }
enum class RetakeMatchKind { EXACT_COURSE_ID, EXACT_CODE, SUBSTITUTION, NAME_FALLBACK }
data class RetakeCandidate(
    val annotated: AnnotatedElectiveCourse,
    val matchKind: RetakeMatchKind,
    val matchesMajor: Boolean,
    val matchesAdminclass: Boolean,
) {
    val isPreferredMajor get() = matchesMajor || matchesAdminclass
}
data class RetakeCoursePlan(
    val key: String,
    val courseCode: String,
    val courseId: String,
    val courseName: String,
    val credits: Double,
    val category: String,
    val failedSemester: String,
    val failedScoreText: String,
    val status: RetakeStatus,
    val candidates: List<RetakeCandidate>,
    val recommended: RetakeCandidate?,
    val electedLessonId: String? = null,
)
data class RetakePlanSummary(
    val inferredMajor: String,
    val activeMajorFilter: String,
    val items: List<RetakeCoursePlan>,
    val strictConflictCheck: Boolean,
    val noRetakeRound: Boolean,
) {
    val pendingCount get() = items.count { it.status == RetakeStatus.PENDING }
    val electedCount get() = items.count { it.status == RetakeStatus.ELECTED_THIS_ROUND }
    val batchTargets: List<Pair<RetakeCoursePlan, RetakeCandidate>>
        get() = items.mapNotNull { plan ->
            if (plan.status != RetakeStatus.PENDING) null
            else plan.recommended?.let { plan to it }
        }
}

object ElectivesEngine {
    private data class Target(
        val id: String, val no: String, val code: String, val name: String, val source: ElectiveConflictSource,
        val slots: List<ElectiveSlot>,
    )
    private data class IndexedSlot(val order: Int, val target: Target, val slot: ElectiveSlot, val periods: Set<Int>)
    private val termKey = Regex("20\\d{2}-20\\d{2}-[123]")
    private val weekSegment = Regex("(\\d{1,2})(?:\\s*[-~—–至]\\s*(\\d{1,2}))?")
    private val majorSplitRegex = Regex("[,，、]")
    private val majorStemSuffixRegex = Regex("(?:及自动化|与技术|工程|科学|专业|方向|类)$")
    private val genericMajors = setOf("全校", "不限", "全院")
    private val retakeProfileRegex = Regex("重修")
    private val wholeSchoolProfileRegex = Regex("全校课表|全校")
    private val majorProfileIncludeRegex = Regex("补退选|正选|专业课|班级课表")
    private val majorProfileExcludeRegex = Regex("公选|通识|体育")
    private fun pureOnline(course: ElectiveCourse) = course.isOnline && course.onlineLabel != "线上线下"

    fun isPublicElectiveCategory(category: String?): Boolean {
        val raw = category.orEmpty().trim()
        if (raw.isEmpty()) return false
        return PublicElectiveCalculator.normalizeBucket(raw) != null ||
            raw.contains("公选") || raw.contains("公共选修") || raw.contains("通识选修")
    }

    private fun splitMajorTokens(raw: String): List<String> =
        raw.split(majorSplitRegex).map(String::trim).filter { it.isNotBlank() && it !in genericMajors }.distinct()

    private fun majorStem(raw: String): String {
        val normalized = electiveIdentity(raw)
        if (normalized.length < 3) return normalized
        val stripped = normalized.replace(majorStemSuffixRegex, "")
        return if (stripped.length >= 2) stripped else normalized
    }

    fun inferStudentMajor(
        courses: List<ElectiveCourse>,
        otherElectedCourses: List<ElectiveCourse> = emptyList(),
        timetableCourses: List<CourseItem> = emptyList(),
    ): String {
        fun vote(pool: List<ElectiveCourse>): String {
            val scores = linkedMapOf<String, Double>()
            for (course in pool) {
                if (course.isPublicElective || course.limitMajors.isBlank()) continue
                val majors = splitMajorTokens(course.limitMajors)
                if (majors.isEmpty() || majors.size > 6) continue
                val weight = if (majors.size == 1) 2.0 else 1.0 / majors.size
                for (major in majors) {
                    scores[major] = (scores[major] ?: 0.0) + weight
                }
            }
            return scores.maxByOrNull { it.value }?.key.orEmpty()
        }

        val primaryPool = (courses.filter { it.elected || it.preElected } + otherElectedCourses)
            .distinctBy { it.lessonId }
        val primary = vote(primaryPool)
        if (primary.isNotBlank()) return primary

        val ttMatcher = ElectiveCourseMatcher()
        timetableCourses
            .filterNot { isPublicElectiveCategory(it.category) }
            .forEach { ttMatcher.add(it.code, it.name) }
        val fallbackPool = courses.filter { !it.isPublicElective && it.limitMajors.isNotBlank() && ttMatcher.contains(it.code, it.name) }
        return vote(fallbackPool)
    }

    fun findPreferredRetakeProfile(profiles: List<ElectiveProfile>, activeProfileId: String?): ElectiveProfile? {
        val active = profiles.firstOrNull { it.id == activeProfileId }
        if (active != null && retakeProfileRegex.containsMatchIn(active.name)) return null
        val others = profiles.filter { it.id != activeProfileId }
        val pool = others.filter { it.open }.ifEmpty { others }
        val explicitRetake = pool.firstOrNull { retakeProfileRegex.containsMatchIn(it.name) }
        if (explicitRetake != null) return explicitRetake
        if (active != null && wholeSchoolProfileRegex.containsMatchIn(active.name)) return null
        return pool.firstOrNull { wholeSchoolProfileRegex.containsMatchIn(it.name) }
            ?: pool.firstOrNull {
                majorProfileIncludeRegex.containsMatchIn(it.name) && !majorProfileExcludeRegex.containsMatchIn(it.name)
            }
    }

    private data class RetakeSeed(
        val key: String,
        val courseCode: String,
        val courseId: String,
        val courseName: String,
        val credits: Double,
        val category: String,
        val failedSemester: String,
        val failedScoreText: String,
    )

    fun buildRetakePlan(
        annotatedCourses: List<AnnotatedElectiveCourse>,
        grades: List<GradeItem>,
        timetableCourses: List<CourseItem> = emptyList(),
        otherElectedCourses: List<ElectiveCourse> = emptyList(),
        hisCourseStates: Map<String, String> = emptyMap(),
        courseSubstitutions: Map<String, Set<String>> = emptyMap(),
        targetTerm: String = "",
        timetableTerm: String = "",
        checkTimeConflict: Boolean? = null,
        profileNotice: String = "",
        noRetake: Boolean = false,
        manualMajorFilter: String = "",
    ): RetakePlanSummary {
        val passedMatcher = ElectiveCourseMatcher()
        grades.filter { it.passed }.forEach { passedMatcher.add(it.courseCode, it.courseName) }
        val passedCourseIds = hisCourseStates.filterValues { it.equals("true", ignoreCase = true) }.keys
        val failedCourseIds = hisCourseStates.filterValues { it.equals("false", ignoreCase = true) }.keys
        val takingCourseIds = hisCourseStates.filterValues { it.equals("TAKING", ignoreCase = true) }.keys

        val seeds = linkedMapOf<String, RetakeSeed>()
        for (grade in grades) {
            if (grade.passed || isPublicElectiveCategory(grade.category)) continue
            if (passedMatcher.contains(grade.courseCode, grade.courseName)) continue
            val normCode = electiveIdentity(grade.courseCode)
            val normName = electiveIdentity(stripCourseSectionSuffix(grade.courseName))
            val key = normCode.ifBlank { normName }
            if (key.isBlank()) continue
            val normTerm = PublicElectiveEngine.normalizeTerm(grade.semester)
            val existing = seeds[key]
            val existingTerm = existing?.let { PublicElectiveEngine.normalizeTerm(it.failedSemester) }.orEmpty()
            if (existing == null || (termKey.matches(normTerm) && (!termKey.matches(existingTerm) || normTerm >= existingTerm))) {
                seeds[key] = RetakeSeed(
                    key = key,
                    courseCode = grade.courseCode.trim(),
                    courseId = existing?.courseId.orEmpty(),
                    courseName = stripCourseSectionSuffix(grade.courseName),
                    credits = grade.credits,
                    category = grade.category,
                    failedSemester = grade.semester,
                    failedScoreText = grade.scoreText.ifBlank { "未通过" },
                )
            }
        }

        val nonPublicAnnotated = annotatedCourses.filter { !it.course.isPublicElective && it.course.courseId !in passedCourseIds }
        for (cid in failedCourseIds) {
            val matching = nonPublicAnnotated.filter { it.course.courseId == cid }
            val sample = matching.firstOrNull()?.course ?: continue
            val normCode = electiveIdentity(sample.code)
            val normName = electiveIdentity(stripCourseSectionSuffix(sample.name))
            val existingKey = seeds.entries.firstOrNull { (_, s) ->
                s.courseId == cid ||
                    (normCode.isNotBlank() && electiveIdentity(s.courseCode) == normCode) ||
                    (normCode.isBlank() && electiveIdentity(stripCourseSectionSuffix(s.courseName)) == normName)
            }?.key
            if (existingKey != null) {
                val cur = seeds.getValue(existingKey)
                if (cur.courseId.isBlank()) seeds[existingKey] = cur.copy(courseId = cid)
            } else if (!passedMatcher.contains(sample.code, sample.name)) {
                val key = normCode.ifBlank { "cid:$cid" }
                seeds[key] = RetakeSeed(
                    key = key,
                    courseCode = sample.code,
                    courseId = cid,
                    courseName = stripCourseSectionSuffix(sample.name),
                    credits = sample.credits,
                    category = sample.category,
                    failedSemester = "",
                    failedScoreText = "教务标记未通过",
                )
            }
        }

        val inferredMajor = inferStudentMajor(
            courses = annotatedCourses.map { it.course },
            otherElectedCourses = otherElectedCourses,
            timetableCourses = timetableCourses,
        )
        val activeMajorFilter = manualMajorFilter.trim().ifBlank { inferredMajor }
        val needle = electiveIdentity(activeMajorFilter)
        val stem = majorStem(activeMajorFilter)

        fun matchMajor(course: ElectiveCourse): Pair<Boolean, Boolean> {
            if (needle.isEmpty()) return false to false
            val majorMatch = splitMajorTokens(course.limitMajors).any { token ->
                val t = electiveIdentity(token)
                t == needle || (needle.length >= 2 && t.contains(needle)) || (t.length >= 2 && needle.contains(t))
            }
            val adminNorm = electiveIdentity(course.limitAdminclasses)
            val teachNorm = electiveIdentity(course.teachClass)
            val adminMatch = (needle.length >= 2 && (adminNorm.contains(needle) || teachNorm.contains(needle))) ||
                (stem.length >= 2 && (adminNorm.contains(stem) || teachNorm.contains(stem)))
            return majorMatch to adminMatch
        }

        val ttNormTerm = PublicElectiveEngine.normalizeTerm(timetableTerm)
        val ttMatcher = ElectiveCourseMatcher().also { matcher ->
            timetableCourses.filterNot { isPublicElectiveCategory(it.category) }
                .forEach { matcher.add(it.code, it.name) }
        }
        val otherMatcher = otherElectedCourses
        val collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE)

        val plans = seeds.values.map { seed ->
            val seedCode = electiveIdentity(seed.courseCode)
            val seedName = electiveIdentity(stripCourseSectionSuffix(seed.courseName))
            val substitutions = if (seed.courseId.isNotBlank()) courseSubstitutions[seed.courseId].orEmpty() else emptySet()

            val primaryCandidates = nonPublicAnnotated.mapNotNull { annotated ->
                val c = annotated.course
                val kind = when {
                    seed.courseId.isNotBlank() && c.courseId == seed.courseId -> RetakeMatchKind.EXACT_COURSE_ID
                    seedCode.isNotBlank() && electiveIdentity(c.code) == seedCode -> RetakeMatchKind.EXACT_CODE
                    c.courseId.isNotBlank() && c.courseId in substitutions -> RetakeMatchKind.SUBSTITUTION
                    else -> null
                } ?: return@mapNotNull null
                val (mMajor, mAdmin) = matchMajor(c)
                RetakeCandidate(annotated, kind, mMajor, mAdmin)
            }
            val candidates = (if (primaryCandidates.isNotEmpty()) primaryCandidates else nonPublicAnnotated.mapNotNull { annotated ->
                val c = annotated.course
                if (seedName.isBlank() || electiveIdentity(stripCourseSectionSuffix(c.name)) != seedName) return@mapNotNull null
                val (mMajor, mAdmin) = matchMajor(c)
                RetakeCandidate(annotated, RetakeMatchKind.NAME_FALLBACK, mMajor, mAdmin)
            }).sortedWith(
                compareBy<RetakeCandidate>(
                    { !it.annotated.isSelected },
                    { it.matchKind.ordinal },
                    { !it.isPreferredMajor },
                    { !it.matchesMajor },
                    { it.annotated.hasConflict },
                    { it.annotated.isFull },
                    { -(it.annotated.remainingSeats ?: -1) },
                    { it.annotated.course.no },
                ),
            )

            val resolvedCourseId = seed.courseId.ifBlank {
                candidates.firstOrNull { it.matchKind == RetakeMatchKind.EXACT_CODE && it.annotated.course.courseId.isNotBlank() }
                    ?.annotated?.course?.courseId.orEmpty()
            }

            val electedInRound = candidates.firstOrNull { it.annotated.isSelected }
            val electedOther = otherMatcher.firstOrNull { c ->
                (resolvedCourseId.isNotBlank() && c.courseId == resolvedCourseId) ||
                    (seedCode.isNotBlank() && electiveIdentity(c.code) == seedCode) ||
                    (seedCode.isBlank() && seedName.isNotBlank() && electiveIdentity(stripCourseSectionSuffix(c.name)) == seedName)
            }
            val failedNormTerm = PublicElectiveEngine.normalizeTerm(seed.failedSemester)
            val inTimetableLaterTerm = termKey.matches(ttNormTerm) && termKey.matches(failedNormTerm) &&
                ttNormTerm > failedNormTerm && ttMatcher.contains(seed.courseCode, seed.courseName)

            val status = when {
                electedInRound != null || electedOther != null -> RetakeStatus.ELECTED_THIS_ROUND
                resolvedCourseId.isNotBlank() && resolvedCourseId in takingCourseIds -> RetakeStatus.IN_PROGRESS
                inTimetableLaterTerm -> RetakeStatus.IN_PROGRESS
                else -> RetakeStatus.PENDING
            }
            val recommended = when (status) {
                RetakeStatus.ELECTED_THIS_ROUND -> electedInRound
                RetakeStatus.PENDING -> candidates.firstOrNull()
                RetakeStatus.IN_PROGRESS -> null
            }
            RetakeCoursePlan(
                key = seed.key,
                courseCode = seed.courseCode,
                courseId = resolvedCourseId,
                courseName = seed.courseName,
                credits = seed.credits,
                category = seed.category,
                failedSemester = seed.failedSemester,
                failedScoreText = seed.failedScoreText,
                status = status,
                candidates = candidates,
                recommended = recommended,
                electedLessonId = electedInRound?.annotated?.course?.lessonId ?: electedOther?.lessonId,
            )
        }.sortedWith { a, b ->
            fun statusRank(p: RetakeCoursePlan) = when {
                p.status == RetakeStatus.PENDING && p.candidates.isNotEmpty() -> 0
                p.status == RetakeStatus.PENDING -> 1
                p.status == RetakeStatus.IN_PROGRESS -> 2
                else -> 3
            }
            val r = statusRank(a) - statusRank(b)
            if (r != 0) r
            else {
                val c = b.credits.compareTo(a.credits)
                if (c != 0) c else collator.compare(a.courseName, b.courseName)
            }
        }

        val strictConflictCheck = checkTimeConflict ?: profileNotice.contains("冲突检查")
        return RetakePlanSummary(
            inferredMajor = inferredMajor,
            activeMajorFilter = activeMajorFilter,
            items = plans,
            strictConflictCheck = strictConflictCheck,
            noRetakeRound = noRetake,
        )
    }

    fun parseWeeksSet(raw: String): Set<Int> {
        val clean = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFKC).trim()
        if (clean.length == 53 && clean.all { it in "01" }) return (1..52).filterTo(linkedSetOf()) { clean[it] == '1' }
        if (clean == "全周" || clean == "每周") return (1..52).toSet()
        return buildSet {
            for (part in clean.split(',', '，', '、', ';', '；')) {
                for (m in weekSegment.findAll(part)) {
                    val first = m.groupValues[1].toInt().coerceAtLeast(1)
                    val last = (m.groupValues[2].toIntOrNull() ?: first).coerceAtMost(53)
                    for (week in first..last) {
                        if (('单' in part) == ('双' in part) || (week % 2 == 1) == ('单' in part)) add(week)
                    }
                }
            }
        }
    }

    fun annotateElectiveCourses(
        courses: List<ElectiveCourse>, audit: PublicElectiveAuditResult, grades: List<GradeItem>,
        timetableCourses: List<CourseItem>, targetTerm: String = "", timetableTerm: String = "",
        otherElectedCourses: List<ElectiveCourse> = emptyList(),
    ): List<AnnotatedElectiveCourse> {
        val selected = courses.filter { it.elected || it.preElected } + otherElectedCourses
        val target = PublicElectiveEngine.normalizeTerm(targetTerm)
        val timetable = PublicElectiveEngine.normalizeTerm(timetableTerm)
        val crossTerm = termKey.matches(target) && termKey.matches(timetable) && target != timetable
        val passed = ElectiveCourseMatcher()
        val failed = ElectiveCourseMatcher()
        val enrolled = ElectiveCourseMatcher()
        for (grade in grades) {
            if (grade.passed) passed.add(grade.courseCode, grade.courseName)
            else if (timetable.isNotBlank() && PublicElectiveEngine.normalizeTerm(grade.semester) == timetable) failed.add(grade.courseCode, grade.courseName)
        }
        for (course in timetableCourses) {
            if (!failed.contains(course.code, course.name)) enrolled.add(course.code, course.name)
        }
        selected.forEach { enrolled.add(it.code, it.name) }
        val weeksCache = mutableMapOf<String, Set<Int>>()
        val withinTerm = if (crossTerm) emptyList() else timetableCourses.filter {
            it.dayOfWeek in 1..7 && it.startPeriod in 1..24 && it.endPeriod in it.startPeriod..24
        }
        val targets = withinTerm.map {
            Target("", "", it.code, stripCourseSectionSuffix(it.name), ElectiveConflictSource.TIMETABLE, listOf(ElectiveSlot(it.dayOfWeek,
                (it.startPeriod..it.endPeriod).toList(), it.weeks.toSet().ifEmpty { weeksCache.getOrPut(it.weeksText) { parseWeeksSet(it.weeksText) } }, it.room)))
        } + selected.filterNot(::pureOnline).map {
            Target(it.lessonId, it.no, it.code, it.name, ElectiveConflictSource.ELECTED, it.slots.map { slot ->
                if (slot.weeks.isNotEmpty()) slot else slot.copy(weeks = weeksCache.getOrPut(it.weeks) { parseWeeksSet(it.weeks) })
            })
        }
        val byDay = targets.flatMapIndexed { order, entry ->
            entry.slots.map { IndexedSlot(order, entry, it, it.periods.toSet()) }
        }.groupBy { it.slot.weekday }
        val buckets = audit.buckets.associateBy { it.id }
        return courses.map { course ->
            val code = electiveIdentity(course.code)
            val name = electiveIdentity(course.name)
            val conflicts = if (pureOnline(course)) emptyList() else course.slots.flatMap { slot ->
                val slotWeeks = slot.weeks.ifEmpty { weeksCache.getOrPut(course.weeks) { parseWeeksSet(course.weeks) } }
                (byDay[slot.weekday] ?: emptyList()).mapNotNull entry@{ indexed ->
                    val other = indexed.target
                    val sameLesson = when {
                        other.id.isNotEmpty() -> other.id == course.lessonId
                        other.no.isNotEmpty() -> other.no == course.no
                        code.isNotEmpty() && other.code.isNotBlank() -> code == electiveIdentity(other.code)
                        else -> name.isNotEmpty() && name == electiveIdentity(other.name)
                    }
                    if (sameLesson) return@entry null
                    val weeks = slotWeeks.intersect(indexed.slot.weeks).sorted()
                    val periods = slot.periods.intersect(indexed.periods).sorted()
                    if (weeks.isEmpty() || periods.isEmpty()) return@entry null
                    indexed.order to ElectiveConflict(other.name, other.code, other.source, slot.weekday, weeks, periods)
                }
            }.sortedBy { it.first }.map { it.second }.distinctBy {
                listOf(it.withCourseCode.ifBlank { it.withCourseName }, it.weekday, it.overlapWeeks, it.overlapPeriods)
            }
            val room = course.limitCount?.let { limit -> course.stdCount?.let { (limit - it).coerceAtLeast(0) } }
            val duplicate = when {
                passed.contains(course.code, course.name) -> ElectiveDuplicateKind.ALREADY_PASSED
                enrolled.contains(course.code, course.name) -> ElectiveDuplicateKind.CURRENTLY_ENROLLED
                else -> ElectiveDuplicateKind.NONE
            }
            AnnotatedElectiveCourse(course, buckets[course.publicBucket], conflicts, duplicate, room)
        }
    }

    fun filterAndSortElectiveCourses(courses: List<AnnotatedElectiveCourse>, filter: ElectiveFilterState = ElectiveFilterState()): List<AnnotatedElectiveCourse> {
        val query = electiveIdentity(filter.query)
        val collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE)
        return courses.filter { a ->
            val c = a.course
            (when (filter.tab) {
                ElectiveTab.PUBLIC -> c.isPublicElective
                ElectiveTab.MAJOR -> !c.isPublicElective
                ElectiveTab.ENROLLED -> a.isSelected
            }) && (filter.bucket == null || c.publicBucket == filter.bucket) &&
                (!filter.onlyMissing || a.fillsMissingBucket) && (!filter.onlyOnline || c.isOnline) &&
                (!filter.hideConflicts || !a.hasConflict) && (!filter.onlyAvailable || (a.remainingSeats ?: 0) > 0) &&
                (query.isEmpty() || listOf(c.name, c.code, c.no, c.teachers, c.category, c.campus, c.teachClass, c.limitMajors, c.limitAdminclasses, c.limitGrade)
                    .any { electiveIdentity(it).contains(query) })
        }.sortedWith { a, b ->
            val tier = tier(a) - tier(b)
            val group = (a.course.publicBucket?.ordinal ?: 99) - (b.course.publicBucket?.ordinal ?: 99)
            val credit = b.course.credits.compareTo(a.course.credits)
            val online = b.course.isOnline.compareTo(a.course.isOnline)
            val full = a.isFull.compareTo(b.isFull)
            val compatible = a.hasConflict.compareTo(b.hasConflict)
            val remain = (b.remainingSeats ?: -1).compareTo(a.remainingSeats ?: -1)
            val gap = (b.bucketProgress?.remainingCredits ?: 0.0).compareTo(a.bucketProgress?.remainingCredits ?: 0.0)
            val ranks = when (filter.sortMode) {
                ElectiveSortMode.CREDIT_DESC -> listOf(tier, group, credit, online, full, compatible, remain)
                ElectiveSortMode.NEED_FIRST -> listOf(tier, gap, group, credit, online, full, compatible, remain)
                ElectiveSortMode.REMAIN_DESC -> listOf(remain, full, compatible, credit, online)
                ElectiveSortMode.NO_CONFLICT -> listOf(compatible, tier, group, credit, online, full, remain)
                ElectiveSortMode.ONLINE_FIRST -> listOf(tier, group, online, credit, full, compatible, remain)
            }
            ranks.firstOrNull { it != 0 } ?: collator.compare(a.course.name, b.course.name)
        }
    }
    private fun tier(course: AnnotatedElectiveCourse) = when (course.bucketStatus) {
        BucketProgressStatus.MISSING -> 0
        BucketProgressStatus.IN_PROGRESS -> 1
        BucketProgressStatus.DONE -> 2
        null -> 3
    }
    fun groupPublicElectiveCourses(courses: List<AnnotatedElectiveCourse>): List<ElectiveBucketGroup> =
        courses.filter { it.course.isPublicElective }.groupBy { it.course.publicBucket }
            .map { (bucket, rows) -> ElectiveBucketGroup(bucket, rows) }
            .sortedWith(compareBy({ tier(it.courses.first()) }, { it.bucket?.ordinal ?: 99 }))

    fun buildElectiveTimetableGrid(electableCourses: List<AnnotatedElectiveCourse>, otherElectedCourses: List<ElectiveCourse> = emptyList()): ElectiveTimetableGrid {
        val electedById = (otherElectedCourses + electableCourses.filter { it.isSelected }.map { it.course }).associateBy { it.lessonId }
        val elected = electedById.values
        val candidates = electableCourses.filter { it.course.lessonId !in electedById }.associateBy { it.course.lessonId }.values
        val noon = (elected + candidates.map { it.course }).any { c -> c.slots.any { s -> s.periods.any { it == 13 || it == 14 } } }
        val order = if (noon) (1..4).toList() + listOf(13, 14) + (5..12) else (1..12).toList()
        fun <T> index(rows: Collection<T>, course: (T) -> ElectiveCourse) = rows.flatMap { row ->
            course(row).slots.flatMap { slot -> slot.periods.map { (slot.weekday to it) to row } }
        }.groupBy({ it.first }, { it.second })
        val scheduledIndex = index(elected) { it }
        val candidateIndex = index(candidates) { it.course }
        val cells = linkedMapOf<String, ElectiveTimetableBlock>()
        data class Cell(val kind: ElectiveTimetableKind, val ids: List<String>)
        for (day in 1..7) {
            fun block(unit: Int): ElectiveTimetableBlock {
                val scheduled = scheduledIndex[day to unit].orEmpty().distinctBy { it.lessonId }
                val available = candidateIndex[day to unit].orEmpty().distinctBy { it.course.lessonId }
                val kind = when {
                    scheduled.any { it.preElected } -> ElectiveTimetableKind.PRE_ELECTED
                    scheduled.isNotEmpty() -> ElectiveTimetableKind.ELECTED
                    available.isNotEmpty() -> ElectiveTimetableKind.CANDIDATES
                    else -> ElectiveTimetableKind.EMPTY
                }
                return ElectiveTimetableBlock(day, unit, unit, 1, kind, scheduled, available)
            }
            fun signature(b: ElectiveTimetableBlock) = Cell(b.kind,
                (if (b.scheduled.isEmpty()) b.candidates.map { it.course.lessonId } else b.scheduled.map { it.lessonId }).sorted())
            val row = order.map(::block)
            var i = 0
            while (i < row.size) {
                val b = row[i]
                var end = i
                if (b.kind != ElectiveTimetableKind.EMPTY) {
                    val sig = signature(b)
                    while (end + 1 < row.size && signature(row[end + 1]) == sig) {
                        end++
                        cells["$day-${order[end]}"] = row[end].copy(kind = ElectiveTimetableKind.SPANNED, rowSpan = 0)
                    }
                }
                cells["$day-${b.startUnit}"] = b.copy(endUnit = order[end], rowSpan = end - i + 1)
                i = end + 1
            }
        }
        return ElectiveTimetableGrid(order.map { ElectiveTimetableUnit(it, when (it) { 13 -> "午1"; 14 -> "午2"; else -> it.toString() }) }, cells,
            elected.filter { it.slots.isEmpty() }, candidates.count { it.course.slots.isEmpty() }, elected.count { !it.preElected },
            elected.count { it.preElected }, candidates.size, (elected + candidates.map { it.course }).filter { it.isOnline && it.slots.isEmpty() })
    }
}
