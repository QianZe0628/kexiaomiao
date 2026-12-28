package cn.edu.haust.campusassistant.feature.schedule

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.PeriodSchedule
import com.itos.coui.shape.CouiShape
import java.text.Normalizer
import java.util.Calendar
import java.time.LocalDate
import java.util.UUID

internal fun newScheduleEvent(day: Int, week: Int) = CourseItem(
    id = "local:${UUID.randomUUID()}",
    name = "",
    teacher = "",
    room = "",
    dayOfWeek = day,
    startPeriod = 1,
    endPeriod = 2,
    weeks = listOf(week),
    weeksText = week.toString(),
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ScheduleEventSheet(
    course: CourseItem,
    existing: Boolean,
    official: Boolean,
    overridden: Boolean,
    week: Int,
    dateForDay: (Int) -> LocalDate,
    onDismiss: () -> Unit,
    onSave: (CourseItem) -> Boolean,
    onDelete: () -> Boolean,
) {
    var name by rememberSaveable(course.id) { mutableStateOf(course.name) }
    var room by rememberSaveable(course.id) { mutableStateOf(course.room) }
    var teacher by rememberSaveable(course.id) { mutableStateOf(course.teacher) }
    var day by rememberSaveable(course.id) { mutableStateOf(course.dayOfWeek.coerceIn(1, 7)) }
    var start by rememberSaveable(course.id) { mutableStateOf(course.startPeriod.coerceIn(1, PeriodSchedule.periodCount)) }
    var end by rememberSaveable(course.id) { mutableStateOf(course.endPeriod.coerceIn(course.startPeriod.coerceIn(1, PeriodSchedule.periodCount), PeriodSchedule.periodCount)) }
    var weeksText by rememberSaveable(course.id) { mutableStateOf(course.weeksText.ifBlank { week.toString() }) }
    var error by rememberSaveable(course.id) { mutableStateOf("") }
    var confirmDelete by rememberSaveable(course.id) { mutableStateOf(false) }
    val date = dateForDay(day)
    val first = PeriodSchedule.timesFor(start, date)?.first
    val last = PeriodSchedule.timesFor(end, date)?.second

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = CouiShape(30.dp, 2.5f),
        containerColor = IrisKeepsake.palette.card,
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                when {
                    official -> "编辑 / 调课"
                    existing -> "编辑自定义日程"
                    else -> "添加课程 / 个人日程"
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            if (official) Text("此调整仅保存在本机课表", style = MaterialTheme.typography.bodySmall, color = IrisKeepsake.palette.grey)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it; error = "" },
                label = { Text("名称") },
                placeholder = { Text("例如：高等数学 / 社团例会") },
                singleLine = true,
                shape = CouiShape(14.dp, 2.5f),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(room, { room = it }, Modifier.weight(1f), label = { Text("地点 / 教室") }, singleLine = true, shape = CouiShape(14.dp, 2.5f))
                OutlinedTextField(teacher, { teacher = it }, Modifier.weight(1f), label = { Text("教师 / 备注") }, singleLine = true, shape = CouiShape(14.dp, 2.5f))
            }
            val time = if (first != null && last != null) " · $first–$last" else ""
            Text("周" + eventWeekdays[day - 1] + time, style = MaterialTheme.typography.titleSmall)
            LiquidSegmentedControl(
                items = eventWeekdays, selectedIndex = day - 1, onSelect = { day = it + 1 },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PeriodPicker("开始", start, 1, Modifier.weight(1f)) {
                    start = it
                    end = end.coerceAtLeast(start)
                }
                PeriodPicker("结束", end, start, Modifier.weight(1f)) { end = it }
            }
            OutlinedTextField(
                weeksText, { weeksText = it; error = "" }, Modifier.fillMaxWidth(),
                label = { Text("周次") }, placeholder = { Text("例如：1-16(单)，18") }, singleLine = true, shape = CouiShape(14.dp, 2.5f),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("仅第 $week 周" to "$week", "1-16 周" to "1-16", "单周" to "1-16(单)", "双周" to "1-16(双)")
                    .forEach { (label, value) ->
                        LiquidChip(text = label, selected = weeksText == value, onClick = { weeksText = value; error = "" })
                    }
            }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiquidButton(
                    text = if (official) "保存调课" else "保存日程",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val weeks = parseEventWeeks(weeksText)
                        error = when {
                            name.isBlank() -> "请填写课程或日程名称"
                            weeks.isNullOrEmpty() -> "请输入第 1–20 周的有效周次"
                            onSave(course.copy(
                                name = name.trim(), room = room.trim(), teacher = teacher.trim(), dayOfWeek = day,
                                startPeriod = start, endPeriod = end, weeks = weeks, weeksText = weeksText.trim(),
                            )) -> ""
                            else -> "当前账号已切换，无法保存日程"
                        }
                    },
                )
                if (existing || overridden) {
                    LiquidButton(
                        text = when {
                            overridden -> if (confirmDelete) "确认恢复" else "恢复原课程"
                            confirmDelete -> "确认删除"
                            else -> "删除日程"
                        },
                        modifier = Modifier.weight(1f), primary = false,
                        accentColor = MaterialTheme.colorScheme.error,
                        onClick = {
                            if (confirmDelete && !onDelete()) error = if (overridden) "无法恢复原课程" else "无法删除日程"
                            confirmDelete = true
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PeriodPicker(label: String, period: Int, minimum: Int, modifier: Modifier, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        LiquidButton("$label · 第 $period 节", { open = true }, Modifier.fillMaxWidth(), primary = false)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (minimum..PeriodSchedule.periodCount).forEach { option ->
                DropdownMenuItem(text = { Text("第 $option 节") }, onClick = { onSelect(option); open = false })
            }
        }
    }
}

private val eventWeekdays = listOf("一", "二", "三", "四", "五", "六", "日")
private val weekRange = Regex("""(\d{1,2})(?:[-–—~至](\d{1,2}))?(?:\(([单双])\))?""")

private fun parseEventWeeks(text: String): List<Int>? {
    val normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).replace("周", "").filterNot(Char::isWhitespace)
    val weeks = sortedSetOf<Int>()
    for (part in normalized.split(',', '、')) {
        val (fromText, toText, parity) = weekRange.matchEntire(part)?.destructured ?: return null
        val from = fromText.toInt()
        val to = toText.toIntOrNull() ?: from
        if (from !in 1..20 || to !in from..20) return null
        weeks.addAll((from..to).filter {
            parity.isEmpty() || (it % 2 == 1) == (parity == "单")
        })
    }
    return weeks.toList()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduleCalendarPicker(
    courses: List<CourseItem>,
    onDismiss: () -> Unit,
    onSelect: (CourseItem) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, shape = CouiShape(30.dp, 2.5f), containerColor = IrisKeepsake.palette.card) {
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            item {
                Text("选择要同步的日程", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
            }
            items(courses) { course ->
                ListItem(
                    headlineContent = { Text(cleanCourseName(course.name)) },
                    supportingContent = {
                        Text("周${eventWeekdays[course.dayOfWeek - 1]} · 第 ${course.startPeriod}–${course.endPeriod} 节")
                    },
                    modifier = Modifier.clickable { onSelect(course) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduleCourseDetailSheet(
    course: CourseItem,
    week: Int,
    date: LocalDate,
    isLocal: Boolean,
    conflicts: List<CourseItem>,
    onSelectConflict: (CourseItem) -> Unit,
    onDismiss: () -> Unit,
    onLocate: (() -> Unit)?,
    onEdit: (() -> Unit)?,
    onCalendar: () -> Unit,
) {
    val context = LocalContext.current
    val iris = IrisKeepsake.palette
    val start = PeriodSchedule.timesFor(course.startPeriod, date)?.first
    val end = PeriodSchedule.timesFor(course.endPeriod, date)?.second
    val hasTime = start != null && end != null && end > start
    val weekday = eventWeekdays.getOrNull(course.dayOfWeek - 1)?.let { " · 周$it" }.orEmpty()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = CouiShape(30.dp, 2.5f), containerColor = iris.card,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val kind = when {
                course.isExperiment -> "实验课"
                isLocal -> "自定义日程"
                else -> "课程详情"
            }
            Text("$kind · 第 $week 周$weekday", style = MaterialTheme.typography.labelLarge, color = iris.iris)
            Text(cleanCourseName(course.name), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = iris.ink)
            if (hasTime) {
                DetailLine("上课时间", "第 " + course.startPeriod + "–" + course.endPeriod + " 节 · $start–$end")
            } else {
                DetailLine("上课时间", "待定")
            }
            if (course.room.isNotBlank()) DetailLine("地点", course.room)
            if (course.teacher.isNotBlank()) DetailLine(if (isLocal) "教师 / 备注" else "教师", course.teacher)
            if (course.weeksText.isNotBlank()) DetailLine("周次", course.weeksText)
            if (conflicts.isNotEmpty()) {
                Text("同一时段还有 " + conflicts.size + " 门课", style = MaterialTheme.typography.labelLarge, color = iris.hueRose)
                conflicts.forEach { conflict ->
                    LiquidButton(cleanCourseName(conflict.name), { onSelectConflict(conflict) }, Modifier.fillMaxWidth(), primary = false)
                }
            }
            if (onLocate != null) LiquidButton("定位楼栋", onLocate, Modifier.fillMaxWidth())
            if (hasTime) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiquidButton(
                        "设为系统闹钟", { openSystemCourseAlarm(context, course, date) },
                        Modifier.weight(1f), primary = false, contentPadding = PaddingValues(horizontal = 8.dp),
                    )
                    LiquidButton(
                        "同步日历", onCalendar, Modifier.weight(1f), primary = false,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    )
                }
            }
            if (onEdit != null) {
                LiquidButton(if (isLocal) "编辑自定义日程" else "编辑 / 调课", onEdit, Modifier.fillMaxWidth(), primary = false)
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    val iris = IrisKeepsake.palette
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = iris.grey)
        Text(value, Modifier.weight(3f), style = MaterialTheme.typography.bodyMedium, color = iris.body)
    }
}

private fun openSystemCourseAlarm(context: Context, course: CourseItem, date: LocalDate) {
    val start = PeriodSchedule.timesFor(course.startPeriod, date)?.first ?: return
    val alarmTime = date.atTime(start).minusMinutes(20)
    val weekday = alarmTime.dayOfWeek.value % 7 + Calendar.SUNDAY
    val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
        putExtra(AlarmClock.EXTRA_HOUR, alarmTime.hour)
        putExtra(AlarmClock.EXTRA_MINUTES, alarmTime.minute)
        putExtra(AlarmClock.EXTRA_MESSAGE, cleanCourseName(course.name) + "（" + start + "上课）")
        putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, arrayListOf(weekday))
        putExtra(AlarmClock.EXTRA_SKIP_UI, false)
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "未找到系统闹钟应用", Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(context, "无法打开系统闹钟", Toast.LENGTH_SHORT).show()
    }
}

internal fun openSystemCalendar(context: Context, course: CourseItem, date: LocalDate) {
    val start = PeriodSchedule.timesFor(course.startPeriod, date)?.first
    val end = PeriodSchedule.timesFor(course.endPeriod, date)?.second
    if (start == null || end == null || end <= start) {
        Toast.makeText(context, "缺少有效的节次时间，无法同步日历", Toast.LENGTH_SHORT).show()
        return
    }
    val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
        putExtra(CalendarContract.Events.TITLE, cleanCourseName(course.name))
        putExtra(CalendarContract.Events.EVENT_LOCATION, course.room)
        putExtra(CalendarContract.Events.DESCRIPTION, course.teacher)
        putExtra(CalendarContract.Events.EVENT_TIMEZONE, CampusZone.id)
        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, date.atTime(start).atZone(CampusZone).toInstant().toEpochMilli())
        putExtra(CalendarContract.EXTRA_EVENT_END_TIME, date.atTime(end).atZone(CampusZone).toInstant().toEpochMilli())
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "未找到可编辑日程的系统日历应用", Toast.LENGTH_SHORT).show()
    }
}
