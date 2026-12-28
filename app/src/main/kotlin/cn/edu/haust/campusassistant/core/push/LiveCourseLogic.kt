package cn.edu.haust.campusassistant.core.push

import java.util.Calendar
import java.util.TimeZone

data class CourseSegment(val startAt: Long, val endAt: Long)

data class LiveCourseSession(
    val name: String,
    val startAt: Long,
    val endAt: Long,
    val remindAt: Long = startAt - 15 * MINUTE_MS,
    val room: String = "",
    val timeText: String = "",
    val muteKey: String = "$name:$startAt",
    val preview: Boolean = false,
    val segments: List<CourseSegment> = listOf(CourseSegment(startAt, endAt)),
)

data class LiveCourseConfig(
    val enabled: Boolean = false,
    val chipMode: String = "countdown",
    val showActions: Boolean = true,
    val duringClass: Boolean = true,
    val breakStatus: Boolean = true,
    val autoDnd: Boolean = false,
    val autoMuteMedia: Boolean = false,
    val soundMode: String = "silent",
    val quietLeadMinutes: Int = 0,
    val quietDelayRestoreMinutes: Int = 0,
)

data class BedtimeConfig(val enabled: Boolean = false, val time: String = "22:00")

internal const val MINUTE_MS = 60_000L
internal const val MUTE_DURATION_MS = 24 * 60 * MINUTE_MS

internal enum class CoursePhase { BEFORE_CLASS, IN_CLASS, BREAK, FINISHED }

internal object LiveCourseLogic {
    fun normalize(session: LiveCourseSession): LiveCourseSession? {
        val name = session.name.trim()
        if (name.isEmpty() || session.startAt <= 0 || session.endAt <= session.startAt) return null

        var previousEnd = session.startAt
        val valid = session.segments.filter { segment ->
            val accepted = segment.startAt >= previousEnd &&
                segment.endAt > segment.startAt && segment.endAt <= session.endAt
            if (accepted) previousEnd = segment.endAt
            accepted
        }
        val segments = if (valid.firstOrNull()?.startAt == session.startAt &&
            valid.lastOrNull()?.endAt == session.endAt
        ) valid else listOf(CourseSegment(session.startAt, session.endAt))
        return session.copy(
            name = name,
            room = session.room.trim(),
            timeText = session.timeText.trim(),
            remindAt = session.remindAt.takeIf { it in 1..session.startAt }
                ?: (session.startAt - 15 * MINUTE_MS),
            segments = segments,
        )
    }

    fun phaseAt(session: LiveCourseSession, now: Long): CoursePhase {
        if (now < session.startAt) return CoursePhase.BEFORE_CLASS
        for (segment in session.segments) {
            if (now < segment.startAt) return CoursePhase.BREAK
            if (now < segment.endAt) return CoursePhase.IN_CLASS
        }
        return CoursePhase.FINISHED
    }

    fun intervalAt(session: LiveCourseSession, now: Long): CourseSegment {
        var previousEnd = session.startAt
        for (segment in session.segments) {
            if (now < segment.startAt) return CourseSegment(previousEnd, segment.startAt)
            if (now < segment.endAt) return segment
            previousEnd = segment.endAt
        }
        return session.segments.last()
    }

    fun nextRefreshDelayMs(session: LiveCourseSession, now: Long): Long {
        val phase = phaseAt(session, now)
        if (phase == CoursePhase.FINISHED) return -1
        val target = if (phase == CoursePhase.BEFORE_CLASS) session.startAt else intervalAt(session, now).endAt
        val remaining = target - now
        if (session.preview) return remaining.coerceAtMost(1_000)
        val minuteBoundary = (remaining - 1) % MINUTE_MS + 1
        return minOf(remaining, maxOf(1_000, minuteBoundary))
    }

    fun activeSession(
        sessions: List<LiveCourseSession>,
        config: LiveCourseConfig,
        preview: LiveCourseSession?,
        now: Long,
    ): LiveCourseSession? {
        if (preview != null && now < preview.endAt) return preview
        if (!config.enabled) return null
        return sessions.asSequence().filter { session ->
            now >= session.remindAt && when (phaseAt(session, now)) {
                CoursePhase.BEFORE_CLASS -> true
                CoursePhase.IN_CLASS -> config.duringClass
                CoursePhase.BREAK -> config.breakStatus
                CoursePhase.FINISHED -> false
            }
        }.minByOrNull { it.startAt }
    }

    fun quietMinutes(minutes: Int): Int = if (minutes == 5 || minutes == 10) minutes else 0

    fun quietWindow(session: LiveCourseSession, config: LiveCourseConfig): CourseSegment =
        CourseSegment(
            session.startAt - quietMinutes(config.quietLeadMinutes) * MINUTE_MS,
            session.endAt + quietMinutes(config.quietDelayRestoreMinutes) * MINUTE_MS,
        )

    fun inQuietWindow(sessions: List<LiveCourseSession>, config: LiveCourseConfig, now: Long): Boolean =
        (config.autoDnd || config.autoMuteMedia) && sessions.any {
            val window = quietWindow(it, config)
            now >= window.startAt && now < window.endAt
        }

    fun nextBoundary(
        sessions: List<LiveCourseSession>,
        config: LiveCourseConfig,
        preview: LiveCourseSession?,
        now: Long,
    ): Long = sequence {
        if (preview != null) {
            yield(preview.startAt)
            yield(preview.endAt)
        }
        for (session in sessions) {
            if (config.enabled) {
                yield(session.remindAt)
                for (segment in session.segments) {
                    yield(segment.startAt)
                    yield(segment.endAt)
                }
            }
            if (config.autoDnd || config.autoMuteMedia) {
                val window = quietWindow(session, config)
                yield(window.startAt)
                yield(window.endAt)
            }
        }
    }.filter { it > now }.minOrNull() ?: 0
}

private val wallClockPattern = Regex("(?:[01]?\\d|2[0-3]):[0-5]\\d")

internal fun wallClockTime(value: String, default: String): String =
    value.trim().takeIf(wallClockPattern::matches) ?: default

internal fun nextDailyAlarm(
    now: Long,
    time: String,
    cutoffMs: Long = 0,
    zone: TimeZone = TimeZone.getDefault(),
): Long {
    val (hour, minute) = time.split(':').map(String::toInt)
    return Calendar.getInstance(zone).apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        if (timeInMillis <= now + cutoffMs) {
            add(Calendar.DATE, 1)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
        }
    }.timeInMillis
}
