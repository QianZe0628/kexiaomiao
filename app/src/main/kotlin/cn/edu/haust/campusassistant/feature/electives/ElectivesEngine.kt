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

object ElectivesEngine {
    private data class Target(
        val id: String, val no: String, val code: String, val name: String, val source: ElectiveConflictSource,
        val slots: List<ElectiveSlot>,
    )
    private data class IndexedSlot(val order: Int, val target: Target, val slot: ElectiveSlot, val periods: Set<Int>)
    private val termKey = Regex("20\\d{2}-20\\d{2}-[123]")
    private val weekSegment = Regex("(\\d{1,2})(?:\\s*[-~—–至]\\s*(\\d{1,2}))?")
    private fun pureOnline(course: ElectiveCourse) = course.isOnline && course.onlineLabel != "线上线下"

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
                listOf(c.name, c.code, c.no, c.teachers, c.category, c.campus, c.teachClass).any { electiveIdentity(it).contains(query) }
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
