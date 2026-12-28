package cn.edu.haust.campusassistant.feature.schedule

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.PeriodSchedule
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 标准 RFC 5545 `.ics` 课表导出器（兼容系统日历、iOS/macOS/Windows 日历及飞书/钉钉导入）。
 */
object ScheduleIcsExporter {
    private val UTC_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)

    fun buildIcs(
        courses: List<CourseItem>,
        termStart: LocalDate,
        calendarName: String = "科小喵本学期课表",
        reminderMinutes: Int = 15,
    ): String {
        val dtstamp = UTC_FMT.format(Instant.now())
        val lines = mutableListOf(
            "BEGIN:VCALENDAR",
            "VERSION:2.0",
            "PRODID:-//KeXiaoMiao//HAUST Campus Assistant//CN",
            "CALSCALE:GREGORIAN",
            "METHOD:PUBLISH",
            "X-WR-CALNAME:${escapeIcs(calendarName)}",
            "X-WR-TIMEZONE:Asia/Shanghai",
        )

        var eventCount = 0
        for (week in 1..22) {
            courses.forEach { course ->
                if (course.dayOfWeek !in 1..7 || course.startPeriod <= 0) return@forEach
                if (course.weeks.isNotEmpty() && week !in course.weeks) return@forEach
                val date = termStart.plusDays((week - 1) * 7L + (course.dayOfWeek - 1).toLong())
                val startTime = PeriodSchedule.timesFor(course.startPeriod, date)?.first ?: return@forEach
                val endTime = PeriodSchedule.timesFor(course.endPeriod.coerceAtLeast(course.startPeriod), date)?.second
                    ?: return@forEach
                val startInstant = date.atTime(startTime).atZone(CampusZone).toInstant()
                val endInstant = date.atTime(endTime).atZone(CampusZone).toInstant()
                if (!endInstant.isAfter(startInstant)) return@forEach

                val title = cleanCourseName(course.name).ifBlank { "课程" }
                val periodSpan = if (course.endPeriod > course.startPeriod) {
                    "${course.startPeriod}-${course.endPeriod}"
                } else {
                    "${course.startPeriod}"
                }
                val description = buildList {
                    add("第 $week 周 · 第 $periodSpan 节")
                    if (course.teacher.isNotBlank()) add("教师：${course.teacher.trim()}")
                    if (course.weeksText.isNotBlank()) add("周次：${course.weeksText.trim()}")
                }.joinToString("\n")
                val uid = "course-w$week-d${course.dayOfWeek}-p${course.startPeriod}-${course.id.ifBlank { eventCount.toString() }}@kexiaomiao"

                lines.add("BEGIN:VEVENT")
                lines.add("UID:${escapeIcs(uid)}")
                lines.add("DTSTAMP:$dtstamp")
                lines.add("DTSTART:${UTC_FMT.format(startInstant)}")
                lines.add("DTEND:${UTC_FMT.format(endInstant)}")
                lines.add("SUMMARY:${escapeIcs(title)}")
                if (course.room.isNotBlank()) lines.add("LOCATION:${escapeIcs(course.room.trim())}")
                if (description.isNotBlank()) lines.add("DESCRIPTION:${escapeIcs(description)}")
                if (reminderMinutes >= 0) {
                    lines.add("BEGIN:VALARM")
                    lines.add("ACTION:DISPLAY")
                    lines.add("DESCRIPTION:${escapeIcs(title)}")
                    lines.add("TRIGGER:-PT${reminderMinutes}M")
                    lines.add("END:VALARM")
                }
                lines.add("END:VEVENT")
                eventCount++
            }
        }
        lines.add("END:VCALENDAR")
        return lines.joinToString("\r\n") + "\r\n"
    }

    fun exportAndShare(
        context: Context,
        courses: List<CourseItem>,
        termStart: LocalDate,
    ): Boolean {
        if (courses.isEmpty()) {
            Toast.makeText(context, "暂无可导出的课程", Toast.LENGTH_SHORT).show()
            return false
        }
        return runCatching {
            val ics = buildIcs(courses, termStart)
            val dir = File(context.cacheDir, "schedule_export").apply { mkdirs() }
            val file = File(dir, "kexiaomiao-schedule.ics")
            file.writeText(ics, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/calendar"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "科小喵课表 (.ics)")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(share, "导出标准 .ics 课表").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            true
        }.onFailure {
            Toast.makeText(context, "导出 .ics 失败，请重试", Toast.LENGTH_SHORT).show()
        }.getOrDefault(false)
    }

    private fun escapeIcs(raw: String): String = raw
        .replace("\\", "\\\\")
        .replace("\r\n", "\\n")
        .replace("\n", "\\n")
        .replace(";", "\\;")
        .replace(",", "\\,")
}
