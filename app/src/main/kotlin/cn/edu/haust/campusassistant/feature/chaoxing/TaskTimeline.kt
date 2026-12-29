package cn.edu.haust.campusassistant.feature.chaoxing

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cn.edu.haust.scraper.chaoxing.ChaoxingActivity
import cn.edu.haust.scraper.chaoxing.ChaoxingExam
import cn.edu.haust.scraper.chaoxing.ChaoxingParser
import cn.edu.haust.scraper.chaoxing.ChaoxingTodo
import cn.edu.haust.scraper.chaoxing.ChaoxingTodoKind
import cn.edu.haust.scraper.chaoxing.ChaoxingWork
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.delay

internal const val MINUTE_MS = 60_000L
internal const val CRITICAL_DDL_MS = 3 * 60 * MINUTE_MS
private val ddlActivityType = Regex("测验|作业|考试|练习|答题|测试")
private val dottedDdlDate = Regex("""(\d{4})\.(\d{1,2})\.(\d{1,2})""")
private val shortDdlDate = Regex("""(\d{1,2})[-/月](\d{1,2})日?\s+(\d{1,2}):(\d{2})""")

internal data class TaskWindow(val start: Long? = null, val end: Long? = null) {
    fun next(now: Long): Long? = start?.takeIf { it > now } ?: end
    fun ended(now: Long) = end != null && end <= now
}

/** Relative deadlines always use the server snapshot time, never the last recomposition. */
internal class TaskTimeline(
    works: List<ChaoxingWork>,
    exams: List<ChaoxingExam>,
    activities: List<ChaoxingActivity>,
    fetchedAt: Long,
) {
    private val windows = buildMap {
        for (work in works) {
            if (!work.uncommitted || ChaoxingParser.isWorkExpired(work)) continue
            val end = resolveDdlDeadline(work.leftTime, fetchedAt) ?: continue
            put(ChaoxingParser.getWorkKey(work), TaskWindow(end = end))
        }
        for (exam in exams) {
            if (exam.finished || exam.expired) continue
            val window = ChaoxingParser.parseExamWindowMs(exam.timeLeft)
            val entry = if (window != null) TaskWindow(window.startMs, window.endMs) else {
                val target = resolveDdlDeadline(exam.timeLeft, fetchedAt) ?: continue
                if ("开考" in exam.timeLeft || "后开始" in exam.timeLeft) TaskWindow(start = target)
                else TaskWindow(end = target)
            }
            put(ChaoxingParser.getExamKey(exam), entry)
        }
        for (activity in activities) {
            if (!activity.ongoing || activity.finished) continue
            val raw = activity.endTime.trim()
            val end = raw.toLongOrNull()?.takeIf { raw.length in 10..13 }
                ?.let { if (raw.length == 10) it * 1000L else it }
                ?: resolveDdlDeadline(raw, fetchedAt) ?: continue
            put(ChaoxingParser.getActivityKey(activity), TaskWindow(end = end))
        }
    }

    fun expired(key: String, now: Long) = windows[key]?.ended(now) == true
    fun opening(key: String, now: Long) = windows[key]?.start?.let { it > now } == true

    fun nextTick(now: Long): Long {
        var wait = MINUTE_MS - now % MINUTE_MS
        for (window in windows.values) {
            val delta = (window.next(now) ?: continue) - now
            if (delta <= 0L) continue
            wait = minOf(wait, (delta - 1) % MINUTE_MS + 1)
        }
        return wait
    }

    fun active(items: List<ChaoxingTodo>, now: Long): List<ChaoxingTodo> =
        items.mapNotNull { item ->
            val window = windows[item.key] ?: return@mapNotNull item
            if (window.ended(now)) return@mapNotNull null
            val minutes = window.next(now)?.let {
                ((it - now + MINUTE_MS - 1) / MINUTE_MS).coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
            }
            item.copy(minutes = minutes, urgent = minutes != null && minutes <= 24 * 60)
        }.sortedBy { it.minutes ?: Int.MAX_VALUE }

    fun critical(item: ChaoxingTodo, now: Long): CriticalDdl? {
        if (item.kind == ChaoxingTodoKind.ACTIVITY && !ddlActivityType.containsMatchIn("${item.activityType} ${item.title}")) return null
        val time = windows[item.key]?.next(now) ?: return null
        if (time - now !in 1..CRITICAL_DDL_MS) return null
        return CriticalDdl(item, time, opening(item.key, now))
    }
}

internal data class CriticalDdl(val todo: ChaoxingTodo, val at: Long, val opens: Boolean)

/** A monotonic offset keeps deterministic previews and survives screen-off without ticking in the background. */
@Composable
internal fun rememberTaskTime(anchor: Long, timeline: TaskTimeline): Long {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val base = remember(anchor) { SystemClock.elapsedRealtime() }
    var time by remember(anchor) { mutableLongStateOf(anchor) }
    LaunchedEffect(anchor, timeline, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val tick = anchor + (SystemClock.elapsedRealtime() - base)
                time = tick
                delay(timeline.nextTick(tick))
            }
        }
    }
    return time
}

private fun resolveDdlDeadline(rawText: String, fetchedAt: Long): Long? {
    val text = rawText.trim()
    if (text.isEmpty()) return null
    val normalized = dottedDdlDate.replace(text) { match -> match.groupValues.drop(1).joinToString("-") }
    ChaoxingParser.parseExamWindowMs(normalized)?.let { return it.endMs ?: it.startMs }
    shortDdlDate.find(text)?.destructured?.let { (month, day, hour, minute) ->
        val zone = ZoneId.systemDefault()
        val reference = Instant.ofEpochMilli(fetchedAt).atZone(zone)
        val date = try {
            LocalDateTime.of(reference.year, month.toInt(), day.toInt(), hour.toInt(), minute.toInt()).atZone(zone)
        } catch (_: DateTimeException) {
            return null
        }
        val deadline = if (date.isBefore(reference.minusDays(180))) date.plusYears(1) else date
        return deadline.toInstant().toEpochMilli()
    }
    return ChaoxingParser.parseLeftTimeMinutes(text)?.takeIf { it > 0 }?.let { fetchedAt + it * MINUTE_MS }
}

internal data class ArchiveRow(
    val key: String,
    val title: String,
    val course: String,
    val status: String,
    val url: String,
    val reversible: Boolean = false,
)

internal data class Archive(val id: String, val title: String, val rows: List<ArchiveRow>)

internal fun taskArchives(
    filter: ChaoxingTodoFilter,
    manual: List<ChaoxingTodo>,
    timeline: TaskTimeline,
    now: Long,
    works: List<ChaoxingWork>,
    exams: List<ChaoxingExam>,
    activities: List<ChaoxingActivity>,
): List<Archive> = buildList {
    fun section(id: String, title: String, rows: List<ArchiveRow>) {
        if (rows.isNotEmpty()) add(Archive(id, title, rows.distinctBy { it.key }))
    }
    val marked = manual.filter {
        when (filter) {
            ChaoxingTodoFilter.ALL -> true
            ChaoxingTodoFilter.WORK -> it.kind == ChaoxingTodoKind.WORK
            ChaoxingTodoFilter.EXAM -> it.kind == ChaoxingTodoKind.EXAM
            ChaoxingTodoFilter.ACTIVITY -> it.kind == ChaoxingTodoKind.ACTIVITY
        }
    }.map { ArchiveRow(it.key, it.title, it.course, "本机完成", it.url, reversible = true) }
    section("manual", "已手动完成", marked)
    when (filter) {
        ChaoxingTodoFilter.ALL -> Unit
        ChaoxingTodoFilter.WORK -> {
            val expired = mutableListOf<ArchiveRow>()
            val submitted = mutableListOf<ArchiveRow>()
            for (work in works) {
                val key = ChaoxingParser.getWorkKey(work)
                if (!work.uncommitted) {
                    submitted += ArchiveRow(key, work.title, work.course, "已交", work.url)
                } else if (ChaoxingParser.isWorkExpired(work) || timeline.expired(key, now)) {
                    expired += ArchiveRow(key, work.title, work.course, "已截止", work.url)
                }
            }
            section("expired", "已截止作业", expired)
            section("submitted", "已交作业", submitted)
        }
        ChaoxingTodoFilter.EXAM -> section("exams", "已完成或过期的考试", exams.mapNotNull { exam ->
            val key = ChaoxingParser.getExamKey(exam)
            if (!exam.finished && !ChaoxingParser.isExamExpired(exam, now) && !timeline.expired(key, now)) return@mapNotNull null
            ArchiveRow(key, exam.title, exam.course, if (exam.finished) "已完成" else "已过期", exam.url)
        })
        ChaoxingTodoFilter.ACTIVITY -> section("activities", "已结束的活动", activities.mapNotNull { activity ->
            val key = ChaoxingParser.getActivityKey(activity)
            if (activity.ongoing && !timeline.expired(key, now)) return@mapNotNull null
            val url = ChaoxingParser.sanitizeActivityUrl(activity.url, activity.courseId, activity.clazzId)
            ArchiveRow(key, activity.title, activity.courseName, "已结束", url)
        })
    }
}
