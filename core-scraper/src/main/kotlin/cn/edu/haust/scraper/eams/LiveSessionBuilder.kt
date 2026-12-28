package cn.edu.haust.scraper.eams

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

object LiveSessionBuilder {
    private const val MILLIS_PER_MINUTE = 60_000L
    private const val MAX_BREAK_MS = 30 * MILLIS_PER_MINUTE
    private val campusZone = ZoneId.of("Asia/Shanghai")

    /** Includes today and any remaining part of a session already in progress. */
    fun build(
        courses: List<CourseItem>,
        termStartMonday: LocalDate,
        nowMs: Long,
        remindLeadMinutes: Int,
        daysAhead: Int = 7,
        zoneId: ZoneId = campusZone,
    ): List<ScheduledLiveSlot> {
        require(termStartMonday.dayOfWeek == DayOfWeek.MONDAY) { "Term start must be a Monday" }
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val leadMs = remindLeadMinutes.coerceAtLeast(0) * MILLIS_PER_MINUTE
        val byDay = courses.groupBy(CourseItem::dayOfWeek)
        val slots = mutableListOf<ScheduledLiveSlot>()
        for (offset in 0 until daysAhead) {
            val date = today.plusDays(offset.toLong())
            val daysIntoTerm = ChronoUnit.DAYS.between(termStartMonday, date)
            if (daysIntoTerm < 0) continue
            val week = (daysIntoTerm / 7 + 1).toInt()
            val dayCourses = byDay[date.dayOfWeek.value].orEmpty()
                .filter { week in it.weeks }
                .sortedBy(CourseItem::startPeriod)
            slots += sessionsOn(date, dayCourses, leadMs, zoneId)
        }
        return slots.filter { it.endAtMs > nowMs }.sortedBy { it.startAtMs }
    }

    private fun sessionsOn(
        date: LocalDate,
        courses: List<CourseItem>,
        leadMs: Long,
        zone: ZoneId,
    ): List<ScheduledLiveSlot> {
        val slots = mutableListOf<ScheduledLiveSlot>()
        val seen = mutableSetOf<Pair<Triple<String, String, Boolean>, Int>>()
        var previousCourse: Triple<String, String, Boolean>? = null
        fun at(time: LocalTime): Long = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
        for (course in courses) {
            val identity = Triple(course.id, course.name, course.isExperiment)
            val lastPeriod = minOf(course.endPeriod, PeriodSchedule.periodCount)
            for (period in maxOf(1, course.startPeriod)..lastPeriod) {
                if (!seen.add(identity to period)) continue
                val (start, end) = PeriodSchedule.timesFor(period, date) ?: continue
                val startMs = at(start)
                val endMs = at(end)
                val previous = slots.lastOrNull()
                val segment = startMs to endMs
                if (previous != null && previousCourse == identity && startMs - previous.endAtMs in 0..MAX_BREAK_MS) {
                    slots[slots.lastIndex] = previous.copy(
                        endAtMs = endMs,
                        timeText = "${previous.timeText.substringBefore('-')}-$end",
                        room = previous.room.ifBlank { course.room },
                        segments = previous.segments + segment,
                    )
                } else {
                    slots += ScheduledLiveSlot(
                        name = course.name,
                        room = course.room,
                        timeText = "$start-$end",
                        remindAtMs = startMs - leadMs,
                        startAtMs = startMs,
                        endAtMs = endMs,
                        muteKey = "$date:$period:${course.name}",
                        segments = listOf(segment),
                    )
                }
                previousCourse = identity
            }
        }
        return slots
    }
}
