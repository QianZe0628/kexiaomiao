package cn.edu.haust.campusassistant.feature.schedule

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.CalendarViewWeek
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import cn.edu.haust.campusassistant.core.designsystem.HapticKind
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.LiquidMorphMenuButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidMorphMenuItem
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.core.designsystem.PredictiveBackContainer
import cn.edu.haust.campusassistant.core.designsystem.rememberNativeHaptics
import cn.edu.haust.campusassistant.data.CampusData
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.campusassistant.feature.main.DataStatus
import cn.edu.haust.campusassistant.feature.main.weekDate
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.PeriodSchedule
import cn.edu.haust.scraper.model.DataTrustLevel
import com.itos.coui.shape.CouiShape
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val shortWeekdays = listOf("一", "二", "三", "四", "五", "六", "日")
private val fullWeekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val shortDayFmt = DateTimeFormatter.ofPattern("M/d")
private val periodHeight = 64.dp
private val timeGutterWidth = 38.dp
private val courseShape = CouiShape(12.dp, 2.5f)
private val dayCardShape = CouiShape(16.dp, 2.5f)
private val controlCardShape = CouiShape(20.dp, 2.5f)
private val weekCellShape = CouiShape(12.dp, 2.5f)
private val dayPillShape = CouiShape(15.dp, 2.5f)
private val htmlTagRegex = Regex("<[^>]+>")
private val eamsSectionCodeRegex = Regex("""\s*[(\uFF08]\s*(?:[A-Za-z0-9_-]*\d+\.\d+[A-Za-z0-9_.-]*|[A-Za-z]?\d{5,})\s*[)\uFF09]\s*$""")

private val CuratedCoursePalette = listOf(
    Color(0xFF64B5F6),
    Color(0xFFF48FB1),
    Color(0xFF81C784),
    Color(0xFFFFD166),
    Color(0xFFB39DDB),
    Color(0xFF4DD0E1),
    Color(0xFFFFAB91),
    Color(0xFF9FA8DA),
)

internal fun cleanCourseName(raw: String): String {
    val normalized = raw.replace(htmlTagRegex, " ").replace(Regex("\\s+"), " ").trim()
    val stripped = normalized.replace(eamsSectionCodeRegex, "").trim()
    return stripped.ifBlank { normalized }
}

internal fun formatWeeksRange(weeks: List<Int>, fallback: String = ""): String {
    val sorted = weeks.filter { it > 0 }.distinct().sorted()
    if (sorted.isEmpty()) return fallback.trim()
    if (sorted.size == 1) return "第 ${sorted.first()} 周"
    if (sorted.size >= 3 && sorted.zipWithNext().all { (a, b) -> b - a == 2 }) {
        val parity = if (sorted.first() % 2 == 1) "单" else "双"
        return "第 ${sorted.first()}–${sorted.last()} 周（$parity）"
    }
    val ranges = mutableListOf<String>()
    var start = sorted.first()
    var prev = start
    for (i in 1 until sorted.size) {
        val current = sorted[i]
        if (current == prev + 1) {
            prev = current
        } else {
            ranges.add(if (start == prev) "$start" else "$start–$prev")
            start = current
            prev = current
        }
    }
    ranges.add(if (start == prev) "$start" else "$start–$prev")
    return "第 ${ranges.joinToString("、")} 周"
}

private fun bellTableFooterLabel(date: LocalDate): String =
    if (date.monthValue in 5..9) "第一套 · 夏季 05/01–09/30" else "第二套 · 冬季 10/01–04/30"

private fun setSystemAlarmForCourse(context: Context, course: CourseItem, date: LocalDate) {
    val start = PeriodSchedule.timesFor(course.startPeriod, date)?.first
    if (start == null) {
        Toast.makeText(context, "该课程缺少有效上课时间", Toast.LENGTH_SHORT).show()
        return
    }
    val alarmTime = date.atTime(start).minusMinutes(20)
    val weekday = alarmTime.dayOfWeek.value % 7 + Calendar.SUNDAY
    val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
        putExtra(AlarmClock.EXTRA_HOUR, alarmTime.hour)
        putExtra(AlarmClock.EXTRA_MINUTES, alarmTime.minute)
        putExtra(AlarmClock.EXTRA_MESSAGE, "${cleanCourseName(course.name)}（${start}上课）")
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

private fun courseCardPerceptualDistance(first: Color, second: Color): Double {
    fun linear(channel: Float): Double {
        val value = channel.toDouble()
        return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
    }
    fun lab(color: Color): DoubleArray {
        val r = linear(color.red)
        val g = linear(color.green)
        val b = linear(color.blue)
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return doubleArrayOf(
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
        )
    }
    val a = lab(first)
    val b = lab(second)
    return sqrt((a[0] - b[0]).pow(2) + (a[1] - b[1]).pow(2) + (a[2] - b[2]).pow(2))
}

private fun readableAccentColor(accent: Color, background: Color, minimumContrast: Float = 4.5f): Color {
    val opaque = accent.copy(alpha = 1f)
    fun contrast(color: Color): Float {
        val first = color.luminance()
        val second = background.luminance()
        return (maxOf(first, second) + 0.05f) / (minOf(first, second) + 0.05f)
    }
    if (contrast(opaque) >= minimumContrast) return opaque
    val target = if (contrast(Color.Black) >= contrast(Color.White)) Color.Black else Color.White
    var low = 0f
    var high = 1f
    repeat(14) {
        val middle = (low + high) / 2f
        if (contrast(lerp(opaque, target, middle)) >= minimumContrast) high = middle else low = middle
    }
    return lerp(opaque, target, high)
}

private fun vividAccentInkColor(seed: Color, background: Color, minimumContrast: Float = 4.5f): Color {
    val bgArgb = background.copy(alpha = 1f).toArgb()
    val hct = FloatArray(3)
    ColorUtils.colorToM3HCT(seed.copy(alpha = 1f).toArgb(), hct)
    val hue = hct[0]
    val sourceChroma = hct[1]
    if (sourceChroma < 8f) {
        return readableAccentColor(seed, background, minimumContrast)
    }
    val brighten = ColorUtils.calculateLuminance(bgArgb) < 0.18
    val targetChroma = maxOf(sourceChroma * 1.15f, 58f).coerceAtMost(84f)
    val lowBound = if (brighten) 52f else 0f
    val highBound = if (brighten) 100f else 68f
    val seedTone = hct[2].coerceIn(lowBound, highBound)
    val preferred = ColorUtils.M3HCTToColor(hue, targetChroma, seedTone)
    if (ColorUtils.calculateContrast(preferred, bgArgb) >= minimumContrast) {
        val edge = if (brighten) lowBound else highBound
        val edgeCandidate = ColorUtils.M3HCTToColor(hue, targetChroma, edge)
        if (ColorUtils.calculateContrast(edgeCandidate, bgArgb) >= minimumContrast) {
            return Color(edgeCandidate)
        }
        var lo = if (brighten) lowBound else seedTone
        var hi = if (brighten) seedTone else highBound
        repeat(16) {
            val mid = (lo + hi) * 0.5f
            val ok = ColorUtils.calculateContrast(ColorUtils.M3HCTToColor(hue, targetChroma, mid), bgArgb) >= minimumContrast
            if (brighten) {
                if (ok) hi = mid else lo = mid
            } else {
                if (ok) lo = mid else hi = mid
            }
        }
        return Color(ColorUtils.M3HCTToColor(hue, targetChroma, if (brighten) hi else lo))
    }
    val limit = if (brighten) highBound else lowBound
    var lo = if (brighten) seedTone else limit
    var hi = if (brighten) limit else seedTone
    repeat(16) {
        val mid = (lo + hi) * 0.5f
        val ok = ColorUtils.calculateContrast(ColorUtils.M3HCTToColor(hue, targetChroma, mid), bgArgb) >= minimumContrast
        if (brighten) {
            if (ok) hi = mid else lo = mid
        } else {
            if (ok) lo = mid else hi = mid
        }
    }
    return Color(ColorUtils.M3HCTToColor(hue, targetChroma, if (brighten) hi else lo))
}

private fun assignCourseColors(courses: List<CourseItem>): Map<String, Color> {
    if (courses.isEmpty()) return emptyMap()
    val named = courses.map { cleanCourseName(it.name) to it }
    val neighbors = mutableMapOf<String, MutableSet<String>>()
    for (i in named.indices) {
        val (nameA, a) = named[i]
        neighbors.getOrPut(nameA) { mutableSetOf() }
        for (j in i + 1 until named.size) {
            val (nameB, b) = named[j]
            if (nameA == nameB) continue
            val sameDayAdjacent = a.dayOfWeek == b.dayOfWeek &&
                a.endPeriod + 1 >= b.startPeriod && b.endPeriod + 1 >= a.startPeriod
            val sideBySide = abs(a.dayOfWeek - b.dayOfWeek) == 1 &&
                a.startPeriod <= b.endPeriod && b.startPeriod <= a.endPeriod
            if (sameDayAdjacent || sideBySide) {
                neighbors.getOrPut(nameA) { mutableSetOf() }.add(nameB)
                neighbors.getOrPut(nameB) { mutableSetOf() }.add(nameA)
            }
        }
    }
    val orderedNames = named
        .sortedWith(compareBy<Pair<String, CourseItem>> { it.second.dayOfWeek }.thenBy { it.second.startPeriod }.thenBy { it.first })
        .map { it.first }
        .distinct()
    val assigned = mutableMapOf<String, Color>()
    val usageCounts = IntArray(CuratedCoursePalette.size)
    for (name in orderedNames) {
        val neighborColors = neighbors[name].orEmpty().mapNotNull { assigned[it] }
        val preferredIdx = abs(name.hashCode()) % CuratedCoursePalette.size
        var bestIdx = preferredIdx
        var bestScore = Double.NEGATIVE_INFINITY
        for (offset in CuratedCoursePalette.indices) {
            val idx = (preferredIdx + offset) % CuratedCoursePalette.size
            val candidate = CuratedCoursePalette[idx]
            val minDist = if (neighborColors.isEmpty()) {
                1.0
            } else {
                neighborColors.minOf { courseCardPerceptualDistance(candidate, it) }
            }
            val score = minDist * 100.0 - usageCounts[idx] * 6.0 - offset * 0.01
            if (score > bestScore) {
                bestScore = score
                bestIdx = idx
            }
        }
        assigned[name] = CuratedCoursePalette[bestIdx]
        usageCounts[bestIdx]++
    }
    return assigned
}

private fun currentTimePeriodPosition(now: LocalTime, date: LocalDate, periodCount: Int): Float? {
    val slots = (1..periodCount).mapNotNull { period ->
        PeriodSchedule.timesFor(period, date)?.let { (start, end) -> Triple(period, start, end) }
    }
    if (slots.isEmpty()) return null
    val nowSec = now.toSecondOfDay()
    if (nowSec < slots.first().second.toSecondOfDay() || nowSec > slots.last().third.toSecondOfDay()) {
        return null
    }
    for (i in slots.indices) {
        val (period, start, end) = slots[i]
        val startSec = start.toSecondOfDay()
        val endSec = end.toSecondOfDay()
        if (nowSec in startSec..endSec) {
            val span = (endSec - startSec).coerceAtLeast(1)
            return (period - 1) + (nowSec - startSec).toFloat() / span.toFloat()
        }
        val next = slots.getOrNull(i + 1)
        if (next != null && nowSec > endSec && nowSec < next.second.toSecondOfDay()) {
            return period.toFloat()
        }
    }
    return null
}

@Serializable
private data class ScheduleEdits(
    val custom: List<CourseItem> = emptyList(),
    val overrides: Map<String, CourseItem> = emptyMap(),
)

private fun CourseItem.slotKey(): String = Json.encodeToString(
    listOf(id, dayOfWeek.toString(), startPeriod.toString(), endPeriod.toString(), room, weeks.sorted().joinToString(",")),
)

private fun readScheduleEdits(raw: String): ScheduleEdits = runCatching {
    if (raw.trimStart().startsWith("[")) ScheduleEdits(custom = Json.decodeFromString<List<CourseItem>>(raw))
    else Json.decodeFromString<ScheduleEdits>(raw)
}.getOrDefault(ScheduleEdits())

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ScheduleScreen(
    data: CampusData<CourseItem>,
    username: String,
    today: LocalDate,
    termStart: LocalDate?,
    currentWeek: Int?,
    busy: Boolean,
    bottomPadding: Dp,
    onLogin: () -> Unit,
    onRefresh: () -> Unit,
    onBack: (() -> Unit)? = null,
    onLocateRoom: ((String) -> Unit)? = null,
    navigation: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    val context = LocalContext.current
    val haptics = rememberNativeHaptics()
    val storage = remember(context) { SchoolLocalStorage.from(context) }
    val owner = storage?.owner?.collectAsState()?.value?.takeIf { it.username == username }
    var edits by remember(owner) {
        mutableStateOf(storage?.readSchedule(owner)?.let(::readScheduleEdits) ?: ScheduleEdits())
    }
    var edit by remember(username, owner) { mutableStateOf<CourseItem?>(null) }
    var originalEdit by remember(username, owner) { mutableStateOf<CourseItem?>(null) }
    var chooseCalendarCourse by remember(username, owner) { mutableStateOf(false) }
    var showCalendarSyncSheet by remember(username, owner) { mutableStateOf(false) }
    var showAlarmSheet by remember(username, owner) { mutableStateOf(false) }
    var weeksOpen by rememberSaveable { mutableStateOf(false) }
    val schedulePrefs = remember(context) { context.getSharedPreferences("haust_schedule_ui_v1", Context.MODE_PRIVATE) }
    var weekView by rememberSaveable { mutableStateOf(schedulePrefs.getBoolean("week_view", true)) }
    var selectedWeek by rememberSaveable(username) { mutableStateOf<Int?>(null) }
    var selectedDay by rememberSaveable(username) { mutableStateOf<Int?>(null) }
    var forceSevenDays by rememberSaveable {
        mutableStateOf(
            when (schedulePrefs.getInt("week_days_pref", 0)) {
                5 -> false
                7 -> true
                else -> null
            },
        )
    }
    var detail by remember(username, owner) { mutableStateOf<CourseItem?>(null) }

    val referenceWeek = (currentWeek ?: 1).coerceIn(1, 20)
    val week = selectedWeek ?: referenceWeek
    val day = selectedDay ?: today.dayOfWeek.value
    val isCurrentWeek = week == referenceWeek
    val calendarStart = termStart ?: today.minusDays((today.dayOfWeek.value - 1).toLong())
        .minusWeeks((referenceWeek - 1).toLong())
    val weekMonday = today.weekDate(calendarStart, week, 1)
    val weekSunday = today.weekDate(calendarStart, week, 7)
    val headerSubtitle = "${weekMonday.format(shortDayFmt)} – ${weekSunday.format(shortDayFmt)}" +
        if (isCurrentWeek) " · 本周" else ""

    val originals = remember(data.items, edits) {
        data.items.associateBy { edits.overrides[it.slotKey()] ?: it }
    }
    val allCourses = remember(originals, edits.custom) { (originals.keys + edits.custom).toList() }
    val weekCourses = remember(originals, edits.custom, week) {
        (originals.keys + edits.custom).filter { week in it.weeks }
    }
    val hasWeekendCourses = remember(weekCourses) { weekCourses.any { it.dayOfWeek in 6..7 } }
    val showSevenDays = forceSevenDays ?: hasWeekendCourses
    val dayCount = if (showSevenDays) 7 else 5
    val scheduled = weekCourses.filter { it.dayOfWeek in 1..7 && it.startPeriod > 0 }
    val timetableCourses = scheduled.filter { it.dayOfWeek <= dayCount }
    val dayCourses = scheduled.filter { it.dayOfWeek == day }.sortedBy(CourseItem::startPeriod)
    val calendarCourses = (if (weekView) timetableCourses else dayCourses)
        .sortedWith(compareBy(CourseItem::dayOfWeek, CourseItem::startPeriod))
    val courseColors = remember(scheduled) { assignCourseColors(scheduled) }
    val nowTime = remember(today) { LocalTime.now(CampusZone) }
    val loggedIn = username.isNotBlank()
    val hasScheduleContent = data.hasSnapshot || edits.custom.isNotEmpty()

    fun editLocally(next: ScheduleEdits): Boolean {
        if (storage?.writeSchedule(owner, Json.encodeToString(next)) != true) return false
        haptics.perform(HapticKind.CONFIRM)
        edits = next
        edit = null
        originalEdit = null
        return true
    }

    fun syncToCalendar(course: CourseItem) {
        haptics.perform(HapticKind.CONFIRM)
        openSystemCalendar(context, course, today.weekDate(calendarStart, week, course.dayOfWeek))
    }

    SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
    LiquidDetailScaffold(
        title = "课表",
        subtitle = headerSubtitle,
        onBack = onBack,
        actions = {
            LiquidCircleButton(
                onClick = {
                    when {
                        !loggedIn -> onLogin()
                        owner != null -> edit = newScheduleEvent(day, week)
                    }
                },
                size = 42.dp,
                contentDescription = "添加日程",
            ) {
                Icon(
                    Icons.Rounded.Add,
                    contentDescription = null,
                    tint = iris.ink,
                    modifier = Modifier.align(Alignment.Center).size(20.dp),
                )
            }
            LiquidMorphMenuButton(
                buttonSize = 42.dp,
                badgeDot = busy || (!showSevenDays && hasWeekendCourses),
                items = listOf(
                    LiquidMorphMenuItem(
                        label = "添加个人日程",
                        icon = Icons.Rounded.Add,
                        onClick = {
                            when {
                                !loggedIn -> onLogin()
                                owner != null -> edit = newScheduleEvent(day, week)
                            }
                        },
                    ),
                    LiquidMorphMenuItem(
                        label = "同步日历 / 导出 .ics",
                        icon = Icons.Outlined.Event,
                        onClick = { showCalendarSyncSheet = true },
                    ),
                    LiquidMorphMenuItem(
                        label = "课表闹钟",
                        icon = Icons.Outlined.Alarm,
                        onClick = { showAlarmSheet = true },
                    ),
                    LiquidMorphMenuItem(
                        label = if (showSevenDays) "切换为 5 天视图" else "切换为 7 天视图",
                        icon = Icons.Outlined.CalendarViewWeek,
                        badge = if (showSevenDays) "7天" else "5天",
                        dividerBefore = true,
                        onClick = {
                            val next = !showSevenDays
                            forceSevenDays = next
                            schedulePrefs.edit().putInt("week_days_pref", if (next) 7 else 5).apply()
                        },
                    ),
                    LiquidMorphMenuItem(
                        label = if (!loggedIn) "登录教务同步课表" else "刷新教务课表",
                        icon = Icons.Outlined.Refresh,
                        badge = if (busy) "同步中" else null,
                        enabled = !busy,
                        onClick = { if (!loggedIn) onLogin() else onRefresh() },
                    ),
                ),
            )
        },
        headerExtra = navigation,
    ) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 12.dp,
                top = insets.calculateTopPadding() + 8.dp,
                end = 12.dp,
                bottom = bottomPadding + 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Unified Control Card right below header (v0.4.3 1:1)
            item {
                ScheduleControlCard(
                    week = week,
                    referenceWeek = referenceWeek,
                    isCurrentWeek = isCurrentWeek,
                    weeksOpen = weeksOpen,
                    weekView = weekView,
                    showSevenDays = showSevenDays,
                    hasWeekendCourses = hasWeekendCourses,
                    onToggleWeeks = { weeksOpen = !weeksOpen },
                    onSelectWeek = { target ->
                        haptics.perform(HapticKind.TICK)
                        selectedWeek = target.coerceIn(1, 20)
                        weeksOpen = false
                    },
                    onResetWeek = {
                        haptics.perform(HapticKind.TICK)
                        selectedWeek = referenceWeek
                        selectedDay = today.dayOfWeek.value
                        weeksOpen = false
                    },
                    onToggleSevenDays = {
                        haptics.perform(HapticKind.CLICK)
                        val next = !showSevenDays
                        forceSevenDays = next
                        schedulePrefs.edit().putInt("week_days_pref", if (next) 7 else 5).apply()
                    },
                    onSelectView = { isWeek ->
                        haptics.perform(HapticKind.CLICK)
                        weekView = isWeek
                        schedulePrefs.edit().putBoolean("week_view", isWeek).apply()
                    },
                    onAddCustom = {
                        when {
                            !loggedIn -> onLogin()
                            owner != null -> edit = newScheduleEvent(day, week)
                        }
                    },
                    onOpenCalendarSync = { showCalendarSyncSheet = true },
                    onOpenAlarm = { showAlarmSheet = true },
                )
            }

            if (loggedIn && (!data.hasSnapshot || data.trust != DataTrustLevel.TRUSTED_LIVE)) {
                item { DataStatus(data, true, busy, onLogin, onRefresh) }
            }

            if (!weekView) {
                // Day Mode: 7 tall vertical rounded day pills
                item {
                    DaySelectorRow(
                        week = week,
                        selectedDay = day,
                        today = today,
                        calendarStart = calendarStart,
                        scheduled = scheduled,
                        onSelectDay = { selectedDay = it },
                    )
                }

                // Date heading row (e.g. 1月4日 周一)
                val selectedDate = today.weekDate(calendarStart, week, day)
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${selectedDate.monthValue}月${selectedDate.dayOfMonth}日 ${fullWeekdays[day - 1]}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = iris.ink,
                        )
                        if (dayCourses.isNotEmpty()) {
                            Text(
                                text = "${dayCourses.size} 门课程",
                                style = MaterialTheme.typography.labelMedium,
                                color = iris.grey,
                            )
                        }
                    }
                }

                if (!hasScheduleContent) {
                    item {
                        ScheduleEmptyCard(
                            loggedIn = loggedIn,
                            hasTable = data.hasSnapshot,
                            title = if (!loggedIn) "还没登录教务" else "课表还没拉下来",
                            subtitle = if (!loggedIn) "登录后这里会显示你的课表。" else "点右上角刷新重试一次。",
                            onLogin = onLogin,
                        )
                    }
                } else if (dayCourses.isEmpty()) {
                    item {
                        ScheduleEmptyCard(
                            loggedIn = loggedIn,
                            hasTable = data.hasSnapshot,
                            title = "${fullWeekdays[day - 1]}没有课",
                            subtitle = "安排点自己的事吧。",
                            onLogin = onLogin,
                        )
                    }
                } else {
                    val isSelectedToday = selectedDate == today
                    val nextUpcomingId = if (isSelectedToday) {
                        dayCourses.firstOrNull { course ->
                            val start = PeriodSchedule.timesFor(course.startPeriod, selectedDate)?.first
                            start != null && start.isAfter(nowTime)
                        }?.id
                    } else null

                    items(dayCourses, key = { "${it.id}_${it.dayOfWeek}_${it.startPeriod}_${it.endPeriod}" }) { course ->
                        val name = cleanCourseName(course.name)
                        val seed = courseColors[name] ?: CuratedCoursePalette[abs(name.hashCode()) % CuratedCoursePalette.size]
                        val startClock = PeriodSchedule.timesFor(course.startPeriod, selectedDate)?.first
                        val endClock = PeriodSchedule.timesFor(course.endPeriod, selectedDate)?.second
                        val isLive = isSelectedToday && startClock != null && endClock != null &&
                            !nowTime.isBefore(startClock) && nowTime.isBefore(endClock)
                        val isEnded = isSelectedToday && endClock != null && !nowTime.isBefore(endClock)
                        val isNext = !isLive && course.id == nextUpcomingId
                        val overlapCount = dayCourses.count { other ->
                            other != course && other.startPeriod <= course.endPeriod && other.endPeriod >= course.startPeriod
                        }

                        DayCourseCard(
                            course = course,
                            cleanName = name,
                            seedColor = seed,
                            startText = startClock?.toString() ?: "第${course.startPeriod}节",
                            endText = endClock?.toString() ?: "第${course.endPeriod}节",
                            isLive = isLive,
                            isNext = isNext,
                            isEnded = isEnded,
                            overlapCount = overlapCount,
                            dark = dark,
                            onClick = {
                                haptics.perform(HapticKind.CLICK)
                                detail = course
                            },
                        )
                    }
                }
            } else {
                // Week Mode
                if (!hasScheduleContent) {
                    item {
                        ScheduleEmptyCard(
                            loggedIn = loggedIn,
                            hasTable = data.hasSnapshot,
                            title = if (!loggedIn) "还没登录教务" else "课表还没拉下来",
                            subtitle = if (!loggedIn) "登录后这里会显示你的课表。" else "点右上角刷新重试一次。",
                            onLogin = onLogin,
                        )
                    }
                } else if (timetableCourses.isEmpty()) {
                    item {
                        ScheduleEmptyCard(
                            loggedIn = loggedIn,
                            hasTable = data.hasSnapshot,
                            title = if (scheduled.isEmpty()) "这一周没有课" else "当前显示日期没有课程",
                            subtitle = if (scheduled.isEmpty()) "安排点自己的事吧。" else "本周课程在周末，可点击上方切换 7 天视图。",
                            onLogin = onLogin,
                        )
                    }
                } else {
                    item {
                        V034WeekTimetableCard(
                            courses = timetableCourses,
                            courseColors = courseColors,
                            today = today,
                            termStart = calendarStart,
                            week = week,
                            dayCount = dayCount,
                            sharedTransitionScope = this@SharedTransitionLayout,
                            detailSlotKey = detail?.slotKey(),
                            onCourse = {
                                haptics.perform(HapticKind.CLICK)
                                detail = it
                            },
                        )
                    }
                }
            }

            // Unscheduled experiments / practical sessions
            val unscheduled = weekCourses.filter { it.dayOfWeek !in 1..7 || it.startPeriod <= 0 }
            if (unscheduled.isNotEmpty()) {
                item {
                    Text(
                        text = "本周实践 / 无固定节次实验",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = iris.ink,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                items(unscheduled) { course ->
                    IrisCard(Modifier.fillMaxWidth(), shape = courseShape, onClick = { detail = course }) {
                        Text(
                            text = cleanCourseName(course.name),
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.titleSmall,
                            color = iris.ink,
                        )
                    }
                }
            }

            // Footer: exact v0.4.3 bell-time reference note
            item {
                Text(
                    text = "作息：${bellTableFooterLabel(today)}（通用参考，非教务下发）",
                    style = MaterialTheme.typography.labelSmall,
                    color = iris.grey,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp),
                )
            }
        }
    }

    if (showCalendarSyncSheet) {
        ScheduleCalendarSyncSheet(
            canSyncCalendar = calendarCourses.isNotEmpty(),
            canExportIcs = allCourses.isNotEmpty(),
            onDismiss = { showCalendarSyncSheet = false },
            onSyncCalendar = {
                showCalendarSyncSheet = false
                val onlyCourse = calendarCourses.singleOrNull()
                if (onlyCourse != null) syncToCalendar(onlyCourse) else chooseCalendarCourse = true
            },
            onExportIcs = {
                showCalendarSyncSheet = false
                ScheduleIcsExporter.exportAndShare(context, allCourses, calendarStart)
            },
        )
    }

    if (showAlarmSheet) {
        ScheduleAlarmHelperSheet(
            courses = scheduled.sortedWith(compareBy(CourseItem::dayOfWeek, CourseItem::startPeriod)),
            week = week,
            today = today,
            nowTime = nowTime,
            calendarStart = calendarStart,
            onDismiss = { showAlarmSheet = false },
            onSetAlarm = { course, date ->
                haptics.perform(HapticKind.CONFIRM)
                showAlarmSheet = false
                setSystemAlarmForCourse(context, course, date)
            },
        )
    }

    val activeDetail = detail
    val activeDetailKey = remember(activeDetail, weekView) {
        activeDetail?.let { "schedule_${if (weekView) "grid" else "day"}_${it.slotKey()}" }
    }
    AnimatedVisibility(
        visible = activeDetail != null,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(150)),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.42f))
                .clickable(onClick = { detail = null }),
            contentAlignment = Alignment.BottomCenter,
        ) {
            if (activeDetail != null) {
                val course = activeDetail
                val conflicts = scheduled.filter { other ->
                    other != course && course.startPeriod > 0 && other.dayOfWeek == course.dayOfWeek &&
                        other.startPeriod <= course.endPeriod && other.endPeriod >= course.startPeriod
                }
                val detailCourse = course.copy(
                    teacher = sanitizeTeacherText(course.teacher).ifBlank { "未标注" },
                    weeksText = formatWeeksRange(course.weeks, course.weeksText),
                )
                val date = today.weekDate(calendarStart, week, course.dayOfWeek)
                val start = PeriodSchedule.timesFor(detailCourse.startPeriod, date)?.first
                val end = PeriodSchedule.timesFor(detailCourse.endPeriod, date)?.second
                val hasTime = start != null && end != null && end > start
                val weekday = fullWeekdays.getOrNull(detailCourse.dayOfWeek - 1)?.let { " · $it" }.orEmpty()
                val detailSharedMod = if (activeDetailKey != null) {
                    with(this@SharedTransitionLayout) {
                        Modifier.sharedBounds(
                            sharedContentState = rememberSharedContentState(key = activeDetailKey),
                            animatedVisibilityScope = this@AnimatedVisibility,
                        )
                    }
                } else Modifier

                PredictiveBackContainer(
                    enabled = true,
                    onBack = { detail = null },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 12.dp)
                        .animateEnterExit(
                            enter = slideInVertically(tween(240)) { it / 2 },
                            exit = slideOutVertically(tween(190)) { it / 2 },
                        ),
                ) { _ ->
                    IrisCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(detailSharedMod)
                            .clickable(enabled = true, onClick = {}),
                        shape = CouiShape(28.dp, 2.5f),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .size(width = 36.dp, height = 4.dp)
                                    .clip(CircleShape)
                                    .background(iris.hairline),
                            )
                            val kind = when {
                                detailCourse.isExperiment -> "实验课"
                                course !in originals -> "自定义日程"
                                else -> "课程详情"
                            }
                            Text("$kind · 第 $week 周$weekday", style = MaterialTheme.typography.labelLarge, color = iris.iris)
                            Text(
                                text = cleanCourseName(detailCourse.name),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = iris.ink,
                            )
                            ScheduleDetailInfoRow(
                                label = "上课时间",
                                value = if (hasTime) "第 ${detailCourse.startPeriod}–${detailCourse.endPeriod} 节 · $start–$end" else "待定",
                            )
                            if (detailCourse.room.isNotBlank()) ScheduleDetailInfoRow("地点", detailCourse.room)
                            if (detailCourse.teacher.isNotBlank()) {
                                ScheduleDetailInfoRow(if (course !in originals) "教师 / 备注" else "教师", detailCourse.teacher)
                            }
                            if (detailCourse.weeksText.isNotBlank()) ScheduleDetailInfoRow("周次", detailCourse.weeksText)
                            if (conflicts.isNotEmpty()) {
                                Text("同一时段还有 ${conflicts.size} 门课", style = MaterialTheme.typography.labelLarge, color = iris.hueRose)
                                conflicts.forEach { conflict ->
                                    LiquidButton(
                                        cleanCourseName(conflict.name),
                                        {
                                            haptics.perform(HapticKind.CLICK)
                                            detail = conflict
                                        },
                                        Modifier.fillMaxWidth(),
                                        primary = false,
                                    )
                                }
                            }
                            onLocateRoom?.takeIf { detailCourse.room.isNotBlank() }?.let { locate ->
                                LiquidButton("定位楼栋", { detail = null; locate(detailCourse.room) }, Modifier.fillMaxWidth())
                            }
                            if (hasTime) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LiquidButton(
                                        "设为系统闹钟",
                                        {
                                            haptics.perform(HapticKind.CONFIRM)
                                            setSystemAlarmForCourse(context, detailCourse, date)
                                        },
                                        Modifier.weight(1f),
                                        primary = false,
                                        contentPadding = PaddingValues(horizontal = 8.dp),
                                    )
                                    LiquidButton(
                                        "同步日历",
                                        { syncToCalendar(detailCourse) },
                                        Modifier.weight(1f),
                                        primary = false,
                                        contentPadding = PaddingValues(horizontal = 8.dp),
                                    )
                                }
                            }
                            if (owner != null && !course.isExperiment && course in scheduled) {
                                LiquidButton(
                                    if (course !in originals) "编辑自定义日程" else "编辑 / 调课",
                                    {
                                        haptics.perform(HapticKind.CLICK)
                                        detail = null
                                        originalEdit = originals[course]
                                        edit = course
                                    },
                                    Modifier.fillMaxWidth(),
                                    primary = false,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
        }
    }

    if (chooseCalendarCourse) {
        ScheduleCalendarPicker(
            courses = calendarCourses,
            onDismiss = { chooseCalendarCourse = false },
            onSelect = {
                chooseCalendarCourse = false
                syncToCalendar(it)
            },
        )
    }

    edit?.let { course ->
        val originalKey = originalEdit?.slotKey()
        val exists = edits.custom.any { it.id == course.id }
        ScheduleEventSheet(
            course = course,
            existing = exists,
            official = originalKey != null,
            overridden = originalKey != null && originalKey in edits.overrides,
            week = week,
            dateForDay = { today.weekDate(calendarStart, week, it) },
            onDismiss = { edit = null; originalEdit = null },
            onSave = { edited ->
                val next = when {
                    originalKey != null -> edits.copy(overrides = edits.overrides + (originalKey to edited))
                    exists -> edits.copy(custom = edits.custom.map { if (it.id == edited.id) edited else it })
                    else -> edits.copy(custom = edits.custom + edited)
                }
                editLocally(next)
            },
            onDelete = {
                val next = if (originalKey != null) edits.copy(overrides = edits.overrides - originalKey)
                else edits.copy(custom = edits.custom.filterNot { it.id == course.id })
                editLocally(next)
            },
        )
    }
}

@Composable
private fun ScheduleControlCard(
    week: Int,
    referenceWeek: Int,
    isCurrentWeek: Boolean,
    weeksOpen: Boolean,
    weekView: Boolean,
    showSevenDays: Boolean,
    hasWeekendCourses: Boolean,
    onToggleWeeks: () -> Unit,
    onSelectWeek: (Int) -> Unit,
    onResetWeek: () -> Unit,
    onToggleSevenDays: () -> Unit,
    onSelectView: (Boolean) -> Unit,
    onAddCustom: () -> Unit,
    onOpenCalendarSync: () -> Unit,
    onOpenAlarm: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    val chevronRotation by animateFloatAsState(
        targetValue = if (weeksOpen) 180f else 0f,
        label = "weekChevronRotation",
    )

    IrisCard(modifier = Modifier.fillMaxWidth(), shape = controlCardShape) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Row 1: < 第 N 周 ⌄ > + 回本周 | 5天/7天 + 日|周
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Unified < 第 N 周 ⌄ > capsule pill
                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(CircleShape)
                        .background(iris.chip),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .width(30.dp)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .clickable(enabled = week > 1, role = Role.Button) { onSelectWeek(week - 1) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                            contentDescription = "上一周",
                            tint = if (week > 1) iris.iris else iris.iris.copy(alpha = 0.34f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onToggleWeeks)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "第 $week 周",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = iris.ink,
                            maxLines = 1,
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = if (weeksOpen) "收起周次" else "展开周次",
                            tint = iris.grey,
                            modifier = Modifier.size(16.dp).rotate(chevronRotation),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(30.dp)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .clickable(enabled = week < 20, role = Role.Button) { onSelectWeek(week + 1) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            contentDescription = "下一周",
                            tint = if (week < 20) iris.iris else iris.iris.copy(alpha = 0.34f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // 回本周 soft-tinted pill
                if (!isCurrentWeek) {
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(iris.irisTint)
                            .clickable(role = Role.Button, onClick = onResetWeek)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "回本周",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = iris.iris,
                            maxLines = 1,
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                // 5 天 / 7 天 toggle pill (in week mode)
                if (weekView) {
                    Box {
                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(CircleShape)
                                .background(if (showSevenDays) iris.irisTint else iris.chip)
                                .clickable(role = Role.Button, onClick = onToggleSevenDays)
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (showSevenDays) "7 天" else "5 天",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (showSevenDays) iris.iris else iris.grey,
                                maxLines = 1,
                            )
                        }
                        if (!showSevenDays && hasWeekendCourses) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = (-2).dp, y = 2.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(iris.hueRose),
                            )
                        }
                    }
                }

                // 日 | 周 segmented capsule toggle
                LiquidSegmentedControl(
                    items = listOf("日", "周"),
                    selectedIndex = if (weekView) 1 else 0,
                    onSelect = { onSelectView(it == 1) },
                    modifier = Modifier.width(84.dp),
                )
            }

            // Expandable 20-Week 5x4 Grid inside Control Card
            AnimatedVisibility(
                visible = weeksOpen,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = iris.hairline,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                    (1..20).chunked(5).forEach { rowWeeks ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            rowWeeks.forEach { target ->
                                val isSelected = target == week
                                val isRealCurrent = target == referenceWeek
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .clip(weekCellShape)
                                        .background(
                                            if (isSelected) iris.irisTint
                                            else iris.chip.copy(alpha = if (dark) 0.55f else 0.72f),
                                        )
                                        .then(
                                            if (isSelected) Modifier.border(1.5.dp, iris.iris, weekCellShape)
                                            else Modifier,
                                        )
                                        .clickable(role = Role.Button) { onSelectWeek(target) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Text(
                                            text = "$target",
                                            fontSize = 13.5.sp,
                                            lineHeight = 16.sp,
                                            fontWeight = if (isSelected || isRealCurrent) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) iris.iris else iris.ink,
                                        )
                                        if (isRealCurrent) {
                                            Text(
                                                text = "本周",
                                                fontSize = 9.sp,
                                                lineHeight = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = iris.iris,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlActionPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    Row(
        modifier = Modifier
            .height(32.dp)
            .clip(CircleShape)
            .background(iris.irisTint)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iris.iris,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = iris.iris,
            maxLines = 1,
        )
    }
}

@Composable
private fun DaySelectorRow(
    week: Int,
    selectedDay: Int,
    today: LocalDate,
    calendarStart: LocalDate,
    scheduled: List<CourseItem>,
    onSelectDay: (Int) -> Unit,
) {
    val iris = IrisKeepsake.palette
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (d in 1..7) {
            val date = today.weekDate(calendarStart, week, d)
            val isSelected = d == selectedDay
            val isToday = date == today
            val courseCount = scheduled.count { it.dayOfWeek == d }
            val borderColor = when {
                isSelected -> Color.Transparent
                isToday -> iris.iris.copy(alpha = 0.45f)
                else -> iris.hairline
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(66.dp)
                    .clip(dayPillShape)
                    .background(if (isSelected) iris.iris else iris.card)
                    .then(
                        if (!isSelected) Modifier.border(0.75.dp, borderColor, dayPillShape)
                        else Modifier,
                    )
                    .clickable(role = Role.Button) { onSelectDay(d) },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = shortWeekdays[d - 1],
                        fontSize = 11.sp,
                        fontWeight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Medium,
                        color = when {
                            isSelected -> Color.White.copy(alpha = 0.85f)
                            isToday -> iris.iris
                            else -> iris.grey
                        },
                    )
                    Text(
                        text = date.dayOfMonth.toString(),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            isSelected -> Color.White
                            isToday -> iris.iris
                            else -> iris.ink
                        },
                    )
                    // Today indicator dot (when not selected) or course count dots
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.height(6.dp),
                    ) {
                        when {
                            isToday && !isSelected -> {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(iris.iris),
                                )
                            }
                            courseCount > 0 -> {
                                repeat(minOf(3, courseCount)) {
                                    Box(
                                        modifier = Modifier
                                            .size(3.5.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isSelected) Color.White.copy(alpha = 0.85f)
                                                else iris.iris.copy(alpha = 0.48f),
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCourseCard(
    course: CourseItem,
    cleanName: String,
    seedColor: Color,
    startText: String,
    endText: String,
    isLive: Boolean,
    isNext: Boolean,
    isEnded: Boolean,
    overlapCount: Int,
    dark: Boolean,
    onClick: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val pillBg = seedColor.copy(alpha = if (dark) 0.22f else 0.14f)
    val effectiveBg = Color(ColorUtils.compositeColors(pillBg.toArgb(), iris.card.toArgb()))
    val accentInk = vividAccentInkColor(seedColor, effectiveBg, minimumContrast = 4.5f)
    val contentAlpha = if (isEnded) 0.58f else 1f
    val periodLabel = if (course.endPeriod > course.startPeriod) {
        "第 ${course.startPeriod}–${course.endPeriod} 节"
    } else {
        "第 ${course.startPeriod} 节"
    }

    IrisCard(modifier = Modifier.fillMaxWidth(), shape = dayCardShape, onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.width(46.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                Text(
                    text = startText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = iris.ink.copy(alpha = contentAlpha),
                )
                Text(
                    text = endText,
                    style = MaterialTheme.typography.labelSmall,
                    color = iris.grey.copy(alpha = contentAlpha),
                )
            }
            Box(
                modifier = Modifier
                    .size(width = 4.dp, height = 44.dp)
                    .clip(CircleShape)
                    .background(seedColor.copy(alpha = contentAlpha)),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = periodLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = accentInk,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(pillBg)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                    if (course.isExperiment) {
                        Text(
                            text = "实验",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = iris.courseLab,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(iris.courseLab.copy(alpha = 0.14f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    if (isLive) {
                        Text(
                            text = "上课中",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = iris.powerTo,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(iris.powerTo.copy(alpha = 0.15f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    } else if (isNext) {
                        Text(
                            text = "下一节",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = iris.iris,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(iris.irisTint)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = cleanName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = iris.ink.copy(alpha = contentAlpha),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.LocationOn,
                            contentDescription = null,
                            tint = iris.grey,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = course.room.ifBlank { "教室待定" },
                            style = MaterialTheme.typography.bodySmall,
                            color = iris.body.copy(alpha = contentAlpha),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Person,
                            contentDescription = null,
                            tint = iris.grey,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = sanitizeTeacherText(course.teacher).ifBlank { "未标注" },
                            style = MaterialTheme.typography.bodySmall,
                            color = iris.body.copy(alpha = contentAlpha),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (overlapCount > 0) {
                    Text(
                        text = "同时段还有 $overlapCount 门课",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = iris.hueRose,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScheduleEmptyCard(
    loggedIn: Boolean,
    hasTable: Boolean,
    title: String,
    subtitle: String,
    onLogin: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    IrisCard(modifier = Modifier.fillMaxWidth(), shape = controlCardShape) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = iris.ink,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = iris.grey,
                textAlign = TextAlign.Center,
            )
            if (!loggedIn && !hasTable) {
                Spacer(Modifier.height(4.dp))
                LiquidButton(
                    text = "登录教务",
                    onClick = onLogin,
                    leadingIcon = Icons.Outlined.Person,
                    height = 40.dp,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleCalendarSyncSheet(
    canSyncCalendar: Boolean,
    canExportIcs: Boolean,
    onDismiss: () -> Unit,
    onSyncCalendar: () -> Unit,
    onExportIcs: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = CouiShape(30.dp, 2.5f),
        containerColor = iris.card,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "同步日历 / 导出课表",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = iris.ink,
            )
            Text(
                text = "将本周课程写入系统日历，或导出全学期标准 .ics 文件导入至其他日历应用。",
                style = MaterialTheme.typography.bodySmall,
                color = iris.grey,
            )
            LiquidButton(
                text = "一键同步系统日历",
                onClick = onSyncCalendar,
                enabled = canSyncCalendar,
                leadingIcon = Icons.Outlined.Event,
                modifier = Modifier.fillMaxWidth(),
            )
            LiquidButton(
                text = "导出 .ics 文件",
                onClick = onExportIcs,
                enabled = canExportIcs,
                primary = false,
                leadingIcon = Icons.Outlined.FileDownload,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleAlarmHelperSheet(
    courses: List<CourseItem>,
    week: Int,
    today: LocalDate,
    nowTime: LocalTime,
    calendarStart: LocalDate,
    onDismiss: () -> Unit,
    onSetAlarm: (CourseItem, LocalDate) -> Unit,
) {
    val iris = IrisKeepsake.palette
    val datedCourses = remember(courses, week, calendarStart) {
        courses.map { it to today.weekDate(calendarStart, week, it.dayOfWeek) }
    }
    val nextCoursePair = remember(datedCourses, today, nowTime) {
        datedCourses.firstOrNull { (course, date) ->
            val start = PeriodSchedule.timesFor(course.startPeriod, date)?.first
            when {
                date.isAfter(today) -> true
                date == today && start != null -> start.isAfter(nowTime)
                else -> false
            }
        } ?: datedCourses.firstOrNull()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = CouiShape(30.dp, 2.5f),
        containerColor = iris.card,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "课表闹钟",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = iris.ink,
            )
            Text(
                text = "默认在上课前 20 分钟响铃，调用系统闹钟设置，不驻留后台。",
                style = MaterialTheme.typography.bodySmall,
                color = iris.grey,
            )
            if (nextCoursePair != null) {
                val (nextCourse, nextDate) = nextCoursePair
                val nextStart = PeriodSchedule.timesFor(nextCourse.startPeriod, nextDate)?.first?.toString().orEmpty()
                val dayLabel = fullWeekdays.getOrNull(nextCourse.dayOfWeek - 1).orEmpty()
                IrisCard(modifier = Modifier.fillMaxWidth(), shape = courseShape) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "下一节推荐 · $dayLabel $nextStart",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = iris.iris,
                        )
                        Text(
                            text = cleanCourseName(nextCourse.name),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = iris.ink,
                        )
                        if (nextCourse.room.isNotBlank()) {
                            Text(
                                text = nextCourse.room,
                                style = MaterialTheme.typography.bodySmall,
                                color = iris.body,
                            )
                        }
                        LiquidButton(
                            text = "为下一节课设闹钟",
                            onClick = { onSetAlarm(nextCourse, nextDate) },
                            leadingIcon = Icons.Outlined.Alarm,
                            modifier = Modifier.fillMaxWidth(),
                            height = 42.dp,
                        )
                    }
                }
            } else {
                Text(
                    text = "本周暂无可设置闹钟的固定节次课程。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = iris.grey,
                )
            }

            if (datedCourses.size > 1) {
                Text(
                    text = "选择第 $week 周其他课程",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = iris.grey,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    datedCourses.take(12).forEach { (course, date) ->
                        val startText = PeriodSchedule.timesFor(course.startPeriod, date)?.first?.toString().orEmpty()
                        val dayLabel = fullWeekdays.getOrNull(course.dayOfWeek - 1).orEmpty()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(courseShape)
                                .background(iris.chip.copy(alpha = 0.6f))
                                .clickable(role = Role.Button) { onSetAlarm(course, date) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Alarm,
                                contentDescription = null,
                                tint = iris.iris,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = cleanCourseName(course.name),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = iris.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "$dayLabel · 第 ${course.startPeriod}–${course.endPeriod} 节" +
                                        if (startText.isNotBlank()) " · $startText" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = iris.grey,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun sanitizeTeacherText(raw: String): String {
    val t = raw.trim()
    if (t.isBlank() || t.contains(".join(") || t.equals("actTeacherName", ignoreCase = true)) return ""
    return t
}

private data class PositionedCourse(
    val course: CourseItem,
    val lane: Int,
    val clusterLanes: Int,
    val hiddenOverflowCount: Int = 0,
)

/**
 * Per-cluster overlap positioning (Apple Calendar / SleepDown style):
 * - Non-overlapping courses ALWAYS get full column width (`clusterLanes = 1`).
 * - Courses in the same overlapping time cluster compute their own local `clusterLanes`.
 */
private fun positionCourses(courses: List<CourseItem>): List<PositionedCourse> {
    if (courses.isEmpty()) return emptyList()
    val sorted = courses.sortedWith(compareBy<CourseItem> { it.startPeriod }.thenByDescending { it.endPeriod })
    val clusters = mutableListOf<MutableList<CourseItem>>()
    var currentCluster = mutableListOf<CourseItem>()
    var clusterEnd = -1
    for (course in sorted) {
        if (currentCluster.isEmpty() || course.startPeriod <= clusterEnd) {
            currentCluster.add(course)
            clusterEnd = maxOf(clusterEnd, course.endPeriod)
        } else {
            clusters.add(currentCluster)
            currentCluster = mutableListOf(course)
            clusterEnd = course.endPeriod
        }
    }
    if (currentCluster.isNotEmpty()) clusters.add(currentCluster)

    val result = mutableListOf<PositionedCourse>()
    for (cluster in clusters) {
        val laneEnds = mutableListOf<Int>()
        val assigned = cluster.map { course ->
            val lane = laneEnds.indexOfFirst { it < course.startPeriod }
            if (lane == -1) {
                laneEnds.add(course.endPeriod)
                course to laneEnds.lastIndex
            } else {
                laneEnds[lane] = course.endPeriod
                course to lane
            }
        }
        val totalLanes = laneEnds.size.coerceAtLeast(1)
        assigned.forEach { (course, lane) ->
            result.add(PositionedCourse(course, lane, totalLanes))
        }
    }
    return result
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun V034WeekTimetableCard(
    courses: List<CourseItem>,
    courseColors: Map<String, Color>,
    today: LocalDate,
    termStart: LocalDate?,
    week: Int,
    dayCount: Int,
    sharedTransitionScope: SharedTransitionScope? = null,
    detailSlotKey: String? = null,
    onCourse: (CourseItem) -> Unit,
) {
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    val positioned = remember(courses) { courses.groupBy(CourseItem::dayOfWeek).mapValues { positionCourses(it.value) } }
    val periodCount = maxOf(PeriodSchedule.periodCount, courses.maxOfOrNull(CourseItem::endPeriod) ?: 12)
    val nowTime = remember(today) { LocalTime.now(CampusZone) }
    val todayColumn = today.dayOfWeek.value.takeIf { day ->
        day <= dayCount && today.weekDate(termStart, week, day) == today
    }
    val redLinePeriodPos = remember(nowTime, today, periodCount, todayColumn) {
        if (todayColumn != null) currentTimePeriodPosition(nowTime, today, periodCount) else null
    }
    val gridLineColor = iris.hairline.copy(alpha = if (dark) 0.45f else 0.55f)

    IrisCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            // Header row: 节次 + 一 12/14 .. 五 12/18
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(timeGutterWidth).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Text("节次", style = MaterialTheme.typography.labelSmall, color = iris.grey, fontWeight = FontWeight.Medium)
                }
                for (index in 0 until dayCount) {
                    val day = index + 1
                    val date = termStart?.let { today.weekDate(it, week, day) }
                    val isToday = date != null && date == today
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(if (isToday) iris.irisTint else Color.Transparent),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = shortWeekdays[index],
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                            color = if (isToday) iris.iris else iris.ink,
                        )
                        if (date != null) {
                            Text(
                                text = date.format(shortDayFmt),
                                fontSize = 10.sp,
                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                color = if (isToday) iris.iris else iris.grey,
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.4.dp, color = gridLineColor)

            // Timetable body
            Box(Modifier.fillMaxWidth().height(periodHeight * periodCount)) {
                Row(Modifier.fillMaxSize()) {
                    // Left time gutter (period number + start time)
                    Column(Modifier.width(timeGutterWidth).fillMaxHeight()) {
                        for (period in 1..periodCount) {
                            val startClock = PeriodSchedule.timesFor(period, today)?.first?.toString().orEmpty()
                            Box(
                                modifier = Modifier.fillMaxWidth().height(periodHeight),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "$period",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = iris.ink,
                                    )
                                    if (startClock.isNotBlank()) {
                                        Text(
                                            text = startClock,
                                            fontSize = 8.5.sp,
                                            color = iris.grey,
                                        )
                                    }
                                }
                                if (period < periodCount) {
                                    HorizontalDivider(
                                        modifier = Modifier.align(Alignment.BottomCenter),
                                        thickness = 0.4.dp,
                                        color = gridLineColor,
                                    )
                                }
                            }
                        }
                    }

                    // Day columns
                    for (index in 0 until dayCount) {
                        val day = index + 1
                        val cards = positioned[day].orEmpty()
                        val tint = if (todayColumn == day) iris.iris.copy(alpha = if (dark) 0.08f else 0.035f) else Color.Transparent
                        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().background(tint)) {
                            // Soft hairline grid lines
                            Column(Modifier.fillMaxSize()) {
                                repeat(periodCount) { rowIndex ->
                                    Box(Modifier.fillMaxWidth().height(periodHeight)) {
                                        if (rowIndex < periodCount - 1) {
                                            HorizontalDivider(
                                                modifier = Modifier.align(Alignment.BottomCenter),
                                                thickness = 0.4.dp,
                                                color = gridLineColor,
                                            )
                                        }
                                    }
                                }
                            }
                            // In narrow 7-day columns, if splitting into lanes would squeeze cards < 34dp
                            // (causing 1-char vertical strips), show lane 0 at full width with a "+N" badge.
                            val colWidth = maxWidth
                            val seenSlotKeys = mutableSetOf<String>()
                            cards.forEach { (course, lane, clusterLanes) ->
                                val squeeze = clusterLanes > 1 && (colWidth / clusterLanes) < 34.dp
                                if (squeeze && lane > 0) return@forEach
                                val effectiveLanes = if (squeeze) 1 else clusterLanes
                                val laneWidth = colWidth / effectiveLanes
                                val overflowBadgeCount = if (squeeze) clusterLanes - 1 else 0
                                val cleanName = cleanCourseName(course.name)
                                val seed = courseColors[cleanName]
                                    ?: CuratedCoursePalette[abs(cleanName.hashCode()) % CuratedCoursePalette.size]
                                val blockBg = seed.copy(alpha = if (dark) 0.24f else 0.16f)
                                val effectiveBg = Color(ColorUtils.compositeColors(blockBg.toArgb(), iris.card.toArgb()))
                                val titleColor = vividAccentInkColor(seed, effectiveBg, minimumContrast = 4.5f)
                                val roomText = course.room.removePrefix("开元").removePrefix("西苑").trim()
                                val span = (course.endPeriod - course.startPeriod + 1).coerceAtLeast(1)
                                val titleMaxLines = when {
                                    roomText.isNotBlank() && span == 1 -> 2
                                    roomText.isNotBlank() && span == 2 -> 4
                                    roomText.isNotBlank() -> 6
                                    span == 1 -> 3
                                    span == 2 -> 5
                                    else -> 8
                                }
                                val roomMaxLines = if (span == 1) 1 else 2
                                val slotKey = course.slotKey()
                                val isUniqueShared = seenSlotKeys.add(slotKey)
                                val blockSharedKey = "schedule_grid_$slotKey"

                                Surface(
                                    onClick = { onCourse(course) },
                                    modifier = Modifier
                                        .offset(x = laneWidth * (if (squeeze) 0 else lane), y = periodHeight * (course.startPeriod - 1))
                                        .width(laneWidth)
                                        .height(periodHeight * span)
                                        .padding(1.5.dp)
                                        .let { mod ->
                                            if (sharedTransitionScope != null && isUniqueShared && detailSlotKey != slotKey) {
                                                with(sharedTransitionScope) {
                                                    mod.sharedElementWithCallerManagedVisibility(
                                                        sharedContentState = rememberSharedContentState(key = blockSharedKey),
                                                        visible = true,
                                                    )
                                                }
                                            } else mod
                                        },
                                    color = blockBg,
                                    contentColor = titleColor,
                                    shape = courseShape,
                                ) {
                                    Box(Modifier.fillMaxSize()) {
                                        Column(
                                            modifier = Modifier.fillMaxSize().padding(horizontal = 4.5.dp, vertical = 4.5.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(
                                                text = cleanName,
                                                fontSize = 11.sp,
                                                lineHeight = 13.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = titleColor,
                                                maxLines = titleMaxLines,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (roomText.isNotBlank()) {
                                                Text(
                                                    text = roomText,
                                                    fontSize = 9.sp,
                                                    lineHeight = 11.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = titleColor.copy(alpha = if (dark) 0.80f else 0.74f),
                                                    maxLines = roomMaxLines,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        if (overflowBadgeCount > 0) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(3.dp)
                                                    .clip(CircleShape)
                                                    .background(titleColor.copy(alpha = 0.18f))
                                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                                            ) {
                                                Text(
                                                    text = "+$overflowBadgeCount",
                                                    fontSize = 8.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = titleColor,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Current-time indicator line computed from actual PeriodSchedule bell times
                if (redLinePeriodPos != null) {
                    val yDp = (periodHeight * redLinePeriodPos - 3.5.dp).coerceIn(0.dp, periodHeight * periodCount - 7.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = timeGutterWidth - 3.5.dp)
                            .offset(y = yDp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(iris.hueRose))
                        Box(Modifier.weight(1f).height(1.5.dp).background(iris.hueRose.copy(alpha = 0.78f)))
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleDetailInfoRow(label: String, value: String) {
    val iris = IrisKeepsake.palette
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = iris.grey)
        Text(value, Modifier.weight(3f), style = MaterialTheme.typography.bodyMedium, color = iris.body)
    }
}
