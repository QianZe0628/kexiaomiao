package cn.edu.haust.campusassistant.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import cn.edu.haust.campusassistant.CampusStatusWidgetProvider
import cn.edu.haust.campusassistant.MainActivity
import cn.edu.haust.campusassistant.R
import cn.edu.haust.campusassistant.TodayScheduleWidgetProvider
import cn.edu.haust.campusassistant.WeekScheduleWidgetProvider
import cn.edu.haust.campusassistant.core.database.AppSettings
import cn.edu.haust.campusassistant.core.push.PushContract
import cn.edu.haust.campusassistant.data.CampusSnapshot
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.campusassistant.data.termMonday
import cn.edu.haust.campusassistant.feature.academics.examOccurrences
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.PeriodSchedule
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/**
 * 科小喵安卓桌面小组件统一存储与 100% 原生矢量 RemoteViews 渲染器：
 * - 背景、卡片、色条与文字全部走 XML drawable/drawable-night 与 @color/values-night，切换系统深浅色 1 帧同步变色；
 * - 与 v0.4.3 共享 SharedPreferences 键名，老用户无缝升级保留样式与透明度设置。
 */
object CampusWidgetStore {
    const val PREFS_NAME = "haust_campus_widgets_v1"
    private const val KEY_SNAPSHOT = "snapshot_json"
    private const val KEY_STYLE = "appearance_style"
    private const val KEY_OPACITY = "appearance_opacity"
    private const val KEY_SHOW_WEEKEND = "appearance_show_weekend"
    private const val KEY_CHAOXING_TODO = "chaoxing_todo_count"
    private const val KEY_WEEK_OFFSET = "week_view_offset"

    private val WEEKDAY_CN = arrayOf("", "周一", "周二", "周三", "周四", "周五", "周六", "周日")
    private val WEEK_SLOT_IDS = intArrayOf(
        R.id.week_slot_1,
        R.id.week_slot_2,
        R.id.week_slot_3,
        R.id.week_slot_4,
        R.id.week_slot_5,
    )
    private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

    private val CARD_DRAWABLES = intArrayOf(
        R.drawable.widget_card_0,
        R.drawable.widget_card_1,
        R.drawable.widget_card_2,
        R.drawable.widget_card_3,
        R.drawable.widget_card_4,
        R.drawable.widget_card_5,
    )
    private val BAR_DRAWABLES = intArrayOf(
        R.drawable.widget_bar_0,
        R.drawable.widget_bar_1,
        R.drawable.widget_bar_2,
        R.drawable.widget_bar_3,
        R.drawable.widget_bar_4,
        R.drawable.widget_bar_5,
    )
    private val WEEK_ROW_IDS = intArrayOf(
        R.id.week_row_1,
        R.id.week_row_2,
        R.id.week_row_3,
        R.id.week_row_4,
        R.id.week_row_5,
    )

    fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveSnapshot(ctx: Context, snapshotJson: String) {
        prefs(ctx).edit().putString(KEY_SNAPSHOT, snapshotJson).apply()
    }

    fun readSnapshot(ctx: Context): JSONObject = runCatching {
        val raw = prefs(ctx).getString(KEY_SNAPSHOT, "").orEmpty().trim()
        if (raw.isNotEmpty()) JSONObject(raw) else JSONObject()
    }.getOrElse { JSONObject() }

    fun saveAppearance(ctx: Context, style: String, opacity: Int, showWeekend: Boolean) {
        val safeStyle = if (style == "card") "card" else "glass"
        val safeOpacity = opacity.coerceIn(35, 100)
        prefs(ctx).edit()
            .putString(KEY_STYLE, safeStyle)
            .putInt(KEY_OPACITY, safeOpacity)
            .putBoolean(KEY_SHOW_WEEKEND, showWeekend)
            .apply()
        refreshAllWidgets(ctx)
    }

    fun getStyle(ctx: Context): String = prefs(ctx).getString(KEY_STYLE, "glass") ?: "glass"

    fun getOpacity(ctx: Context): Int = prefs(ctx).getInt(KEY_OPACITY, 86).coerceIn(35, 100)

    fun getShowWeekend(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SHOW_WEEKEND, false)

    fun getWeekOffset(ctx: Context): Int = prefs(ctx).getInt(KEY_WEEK_OFFSET, 0).coerceIn(-25, 25)

    fun shiftWeekOffset(ctx: Context, delta: Int) {
        val next = (getWeekOffset(ctx) + delta).coerceIn(-25, 25)
        prefs(ctx).edit().putInt(KEY_WEEK_OFFSET, next).apply()
    }

    fun resetWeekOffset(ctx: Context) {
        prefs(ctx).edit().putInt(KEY_WEEK_OFFSET, 0).apply()
    }

    fun updateChaoxingTodoCount(ctx: Context, count: Int) {
        prefs(ctx).edit().putInt(KEY_CHAOXING_TODO, count).apply()
        val snap = readSnapshot(ctx)
        snap.put("chaoxingTodoCount", count)
        saveSnapshot(ctx, snap.toString())
        refreshAllWidgets(ctx)
    }

    fun clearForLogout(ctx: Context) {
        prefs(ctx).edit()
            .remove(KEY_SNAPSHOT)
            .putInt(KEY_CHAOXING_TODO, -1)
            .apply()
        refreshAllWidgets(ctx)
    }

    fun syncFromCampus(
        ctx: Context,
        snapshot: CampusSnapshot,
        settings: AppSettings,
        customCourses: List<CourseItem> = emptyList(),
    ) {
        val today = LocalDate.now(CampusZone)
        val monday = settings.termMonday()
        val currentWeek = monday?.let {
            if (today < it) 1 else (ChronoUnit.WEEKS.between(it, today).toInt() + 1).coerceIn(1, 30)
        } ?: 0

        val merged = (snapshot.courses.items + customCourses)
            .filter { it.dayOfWeek in 1..7 && it.startPeriod > 0 }
        val weekCourses = if (currentWeek > 0) {
            merged.filter { it.weeks.isEmpty() || currentWeek in it.weeks }
        } else {
            merged
        }

        fun courseToJson(course: CourseItem): JSONObject {
            val startTime = PeriodSchedule.timesFor(course.startPeriod, today)?.first
            val endTime = PeriodSchedule.timesFor(course.endPeriod, today)?.second
            val timeText = if (startTime != null && endTime != null) {
                "${TIME_FMT.format(startTime)}-${TIME_FMT.format(endTime)}"
            } else {
                "${course.startPeriod}-${course.endPeriod}节"
            }
            val weeksArr = JSONArray()
            course.weeks.forEach { weeksArr.put(it) }
            return JSONObject()
                .put("name", course.name.trim())
                .put("room", course.room.trim())
                .put("teacher", course.teacher.trim())
                .put("weekday", course.dayOfWeek)
                .put("startPeriod", course.startPeriod.coerceAtLeast(1))
                .put("endPeriod", course.endPeriod.coerceAtLeast(course.startPeriod.coerceAtLeast(1)))
                .put("timeText", timeText)
                .put("weeks", weeksArr)
        }

        val coursesArray = JSONArray()
        weekCourses.forEach { coursesArray.put(courseToJson(it)) }
        val allCoursesArray = JSONArray()
        merged.forEach { allCoursesArray.put(courseToJson(it)) }

        val nextExam = examOccurrences(snapshot.exams.items)
            .filter { occ -> occ.date?.let { !it.isBefore(today) } == true }
            .minByOrNull { occ -> occ.start ?: occ.date!!.atStartOfDay(CampusZone).toInstant().toEpochMilli() }

        val nextExamJson = nextExam?.let { occ ->
            val daysLeft = occ.date?.let { ChronoUnit.DAYS.between(today, it).toInt().coerceAtLeast(0) } ?: -1
            JSONObject()
                .put("name", occ.exam.courseName.trim())
                .put("daysLeft", daysLeft)
        }

        val dormRoomLabel = extractRoomLabel(settings.dormRoomJson).ifBlank {
            extractRoomLabel(settings.airconRoomJson)
        }
        val balance = settings.dormBalance ?: settings.airconBalance
        val balanceLabel = when {
            balance?.kwh != null -> String.format(Locale.ROOT, "%.1f 度", balance.kwh)
            balance?.yuan != null -> String.format(Locale.ROOT, "¥%.2f", balance.yuan)
            else -> ""
        }

        val todoCount = prefs(ctx).getInt(KEY_CHAOXING_TODO, -1)
        val payload = JSONObject()
            .put("currentWeek", currentWeek)
            .put("termMonday", monday?.toString().orEmpty())
            .put("courses", coursesArray)
            .put("allCourses", allCoursesArray)
            .put("chaoxingTodoCount", todoCount)
            .put("dormRoom", dormRoomLabel)
            .put("dormBalance", balanceLabel)
        if (nextExamJson != null) {
            payload.put("nextExam", nextExamJson)
        }

        saveSnapshot(ctx, payload.toString())
        refreshAllWidgets(ctx)
    }

    private fun extractRoomLabel(rawJson: String): String {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return ""
        return runCatching {
            val obj = JSONObject(trimmed)
            listOf(
                obj.optString("buildingName"),
                obj.optString("building"),
                obj.optString("roomName"),
                obj.optString("room"),
                obj.optString("label"),
            ).map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(2).joinToString(" ")
        }.getOrDefault("")
    }

    fun refreshAllWidgets(ctx: Context) {
        val app = ctx.applicationContext
        val mgr = AppWidgetManager.getInstance(app) ?: return
        updateProvider(app, mgr, TodayScheduleWidgetProvider::class.java, TodayScheduleWidgetProvider::updateWidget)
        updateProvider(app, mgr, WeekScheduleWidgetProvider::class.java, WeekScheduleWidgetProvider::updateWidget)
        updateProvider(app, mgr, CampusStatusWidgetProvider::class.java, CampusStatusWidgetProvider::updateWidget)
    }

    private fun updateProvider(
        ctx: Context,
        mgr: AppWidgetManager,
        cls: Class<*>,
        updater: (Context, AppWidgetManager, Int) -> Unit,
    ) {
        runCatching {
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, cls))
            ids?.forEach { id -> updater(ctx, mgr, id) }
        }
    }

    fun createLaunchIntent(ctx: Context, route: String, requestCode: Int): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(PushContract.EXTRA_ROUTE, route)
        }
        return PendingIntent.getActivity(
            ctx,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun todayWeekday1To7(): Int {
        val dow = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        return if (dow == Calendar.SUNDAY) 7 else (dow - 1)
    }

    private fun colorIndex(key: String): Int {
        if (key.isEmpty()) return 0
        return abs(key.hashCode()) % CARD_DRAWABLES.size
    }

    private fun applyAdaptiveBackdrop(ctx: Context, views: RemoteViews) {
        val style = getStyle(ctx)
        val opacityPct = getOpacity(ctx)
        val alpha = (255f * (opacityPct / 100f)).roundToInt().coerceIn(0, 255)
        views.setImageViewResource(
            R.id.widget_bg_image,
            if (style == "card") R.drawable.widget_bg_card else R.drawable.widget_bg_glass,
        )
        views.setInt(R.id.widget_bg_image, "setImageAlpha", alpha)
    }

    private data class WidgetCourseItem(
        val name: String,
        val room: String,
        val teacher: String,
        val weekday: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val timeText: String,
        val weeks: Set<Int> = emptySet(),
    )

    private fun parseCoursesArray(arr: JSONArray?): List<WidgetCourseItem> {
        if (arr == null) return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name", "").trim()
                if (name.isEmpty()) continue
                val weeksArr = o.optJSONArray("weeks")
                val weeks = if (weeksArr != null && weeksArr.length() > 0) {
                    buildSet(weeksArr.length()) {
                        for (j in 0 until weeksArr.length()) {
                            val w = weeksArr.optInt(j, -1)
                            if (w > 0) add(w)
                        }
                    }
                } else emptySet()
                add(
                    WidgetCourseItem(
                        name = name,
                        room = o.optString("room", "").trim(),
                        teacher = o.optString("teacher", "").trim(),
                        weekday = o.optInt("weekday", 1),
                        startPeriod = o.optInt("startPeriod", 1).coerceAtLeast(1),
                        endPeriod = o.optInt("endPeriod", 2).coerceAtLeast(1),
                        timeText = o.optString("timeText", "").trim(),
                        weeks = weeks,
                    ),
                )
            }
        }
    }

    private fun parseCourses(snap: JSONObject): List<WidgetCourseItem> =
        parseCoursesArray(snap.optJSONArray("courses"))

    private fun createWeekActionIntent(ctx: Context, action: String, reqCode: Int): PendingIntent {
        val intent = Intent(ctx, WeekScheduleWidgetProvider::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            ctx,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun buildTodayRemoteViews(ctx: Context, reqCode: Int): RemoteViews {
        val views = RemoteViews(ctx.packageName, R.layout.widget_today_schedule)
        applyAdaptiveBackdrop(ctx, views)
        views.setOnClickPendingIntent(R.id.widget_root, createLaunchIntent(ctx, "schedule", reqCode))

        val snap = readSnapshot(ctx)
        val currentWeek = snap.optInt("currentWeek", 0)
        val today = todayWeekday1To7()
        val all = parseCourses(snap)
        val todayList = all.filter { it.weekday == today }.sortedBy { it.startPeriod }

        views.setTextViewText(R.id.today_title, "今日课表 · ${WEEKDAY_CN[today]}")
        views.setTextViewText(
            R.id.today_meta,
            if (currentWeek > 0) "第 $currentWeek 周 · ${todayList.size} 节" else "科小喵",
        )

        views.removeAllViews(R.id.today_courses_container)
        if (todayList.isEmpty()) {
            views.setViewVisibility(R.id.today_empty_box, View.VISIBLE)
            views.setViewVisibility(R.id.today_courses_container, View.GONE)
            views.setViewVisibility(R.id.today_more_hint, View.GONE)
            views.setTextViewText(
                R.id.today_empty_title,
                if (all.isEmpty()) "打开科小喵同步课表" else "今日无课 · 好好休息",
            )
            views.setTextViewText(
                R.id.today_empty_sub,
                if (all.isEmpty()) "登录后桌面小组件会自动刷新本周课程" else "点击卡片查看整周课表与待办",
            )
            return views
        }

        views.setViewVisibility(R.id.today_empty_box, View.GONE)
        views.setViewVisibility(R.id.today_courses_container, View.VISIBLE)

        val maxRows = minOf(3, todayList.size)
        for (i in 0 until maxRows) {
            val item = todayList[i]
            val idx = colorIndex(item.name)
            val row = RemoteViews(ctx.packageName, R.layout.widget_today_course_row)
            row.setInt(R.id.course_row_card, "setBackgroundResource", CARD_DRAWABLES[idx])
            row.setInt(R.id.course_row_bar, "setBackgroundResource", BAR_DRAWABLES[idx])
            row.setTextViewText(R.id.course_row_name, item.name)
            row.setTextViewText(
                R.id.course_row_time,
                item.timeText.ifEmpty { "${item.startPeriod}-${item.endPeriod}节" },
            )
            row.setTextViewText(
                R.id.course_row_room,
                item.room.ifEmpty { "第 ${item.startPeriod}-${item.endPeriod} 节" },
            )
            views.addView(R.id.today_courses_container, row)
        }

        if (todayList.size > maxRows) {
            views.setViewVisibility(R.id.today_more_hint, View.VISIBLE)
            views.setTextViewText(R.id.today_more_hint, "还有 ${todayList.size - maxRows} 节课，点此查看全部")
        } else {
            views.setViewVisibility(R.id.today_more_hint, View.GONE)
        }
        return views
    }

    fun buildWeekRemoteViews(ctx: Context, reqCode: Int): RemoteViews {
        val views = RemoteViews(ctx.packageName, R.layout.widget_week_schedule)
        applyAdaptiveBackdrop(ctx, views)
        views.setOnClickPendingIntent(R.id.widget_root, createLaunchIntent(ctx, "schedule", reqCode))
        views.setOnClickPendingIntent(
            R.id.week_btn_prev,
            createWeekActionIntent(ctx, WeekScheduleWidgetProvider.ACTION_PREV_WEEK, reqCode + 1000),
        )
        views.setOnClickPendingIntent(
            R.id.week_btn_next,
            createWeekActionIntent(ctx, WeekScheduleWidgetProvider.ACTION_NEXT_WEEK, reqCode + 2000),
        )

        val snap = readSnapshot(ctx)
        val todayDate = LocalDate.now(CampusZone)
        val today = todayWeekday1To7()
        val termMonday = runCatching {
            val raw = snap.optString("termMonday", "").trim()
            if (raw.isNotEmpty()) LocalDate.parse(raw) else null
        }.getOrNull()
        val baseWeek = snap.optInt("currentWeek", 0).let { w ->
            if (w > 0) w else termMonday?.let {
                if (todayDate < it) 1 else (ChronoUnit.WEEKS.between(it, todayDate).toInt() + 1).coerceIn(1, 30)
            } ?: 0
        }
        val weekOffset = getWeekOffset(ctx)
        val displayWeek = if (baseWeek > 0) (baseWeek + weekOffset).coerceIn(1, 30) else 0
        val effectiveOffset = if (baseWeek > 0) displayWeek - baseWeek else weekOffset

        if (effectiveOffset != 0) {
            views.setOnClickPendingIntent(
                R.id.week_title,
                createWeekActionIntent(ctx, WeekScheduleWidgetProvider.ACTION_RESET_WEEK, reqCode + 3000),
            )
        } else {
            views.setOnClickPendingIntent(R.id.week_title, createLaunchIntent(ctx, "schedule", reqCode))
        }

        val allCourses = parseCoursesArray(snap.optJSONArray("allCourses"))
        val courses = when {
            allCourses.isNotEmpty() && displayWeek > 0 ->
                allCourses.filter { it.weeks.isEmpty() || displayWeek in it.weeks }
            allCourses.isNotEmpty() -> allCourses
            else -> parseCourses(snap)
        }

        val thisWeekMonday = todayDate.minusDays((today - 1).toLong())
        val displayWeekMonday = if (termMonday != null && displayWeek > 0) {
            termMonday.plusWeeks((displayWeek - 1).toLong())
        } else {
            thisWeekMonday.plusWeeks(effectiveOffset.toLong())
        }

        val hasWeekendCourse = courses.any { it.weekday >= 6 }
        val dayCols = if (getShowWeekend(ctx) || hasWeekendCourse) 7 else 5

        val titleText = when {
            displayWeek > 0 && effectiveOffset != 0 -> "第 $displayWeek 周 · 点此回本周"
            displayWeek > 0 -> "第 $displayWeek 周课表"
            else -> "本周课表"
        }
        views.setTextViewText(R.id.week_title, titleText)
        views.setTextViewText(R.id.week_meta, "${courses.size} 门")
        views.setTextViewText(R.id.week_month_label, "${displayWeekMonday.monthValue}月")

        // 左侧 5 大节时间（随夏/冬令时动态显示）
        for (r in 0 until 5) {
            val p1 = r * 2 + 1
            val p2 = r * 2 + 2
            val tStart = PeriodSchedule.timesFor(p1, displayWeekMonday)?.first
            val tEnd = PeriodSchedule.timesFor(p2, displayWeekMonday)?.second
            val slotLabel = if (tStart != null && tEnd != null) {
                "$p1-$p2\n${TIME_FMT.format(tStart)}\n${TIME_FMT.format(tEnd)}"
            } else {
                "$p1\n$p2"
            }
            views.setTextViewText(WEEK_SLOT_IDS[r], slotLabel)
        }

        views.removeAllViews(R.id.week_days_header)
        for (d in 1..dayCols) {
            val date = displayWeekMonday.plusDays((d - 1).toLong())
            val isToday = date == todayDate
            val dayCell = RemoteViews(ctx.packageName, R.layout.widget_week_day_header)
            dayCell.setTextViewText(R.id.week_day_text, WEEKDAY_CN[d])
            dayCell.setTextViewText(R.id.week_day_date, "${date.monthValue}/${date.dayOfMonth}")
            if (isToday) {
                dayCell.setInt(R.id.week_day_box, "setBackgroundResource", R.drawable.widget_week_today_pill)
                dayCell.setTextColor(R.id.week_day_text, Color.WHITE)
                dayCell.setTextColor(R.id.week_day_date, Color.WHITE)
            } else {
                dayCell.setInt(R.id.week_day_box, "setBackgroundResource", 0)
            }
            views.addView(R.id.week_days_header, dayCell)
        }

        val grid = Array(5) { arrayOfNulls<WidgetCourseItem>(dayCols) }
        courses.forEach { item ->
            if (item.weekday in 1..dayCols) {
                val col = item.weekday - 1
                val startBlock = ((item.startPeriod - 1) / 2).coerceIn(0, 4)
                val endBlock = ((item.endPeriod - 1) / 2).coerceIn(startBlock, 4)
                for (b in startBlock..endBlock) {
                    if (grid[b][col] == null) {
                        grid[b][col] = item
                    }
                }
            }
        }

        for (r in 0 until 5) {
            val rowId = WEEK_ROW_IDS[r]
            views.removeAllViews(rowId)
            for (c in 0 until dayCols) {
                val item = grid[r][c]
                val cell = RemoteViews(ctx.packageName, R.layout.widget_week_cell)
                if (item != null) {
                    val idx = colorIndex(item.name)
                    cell.setInt(R.id.week_cell_box, "setBackgroundResource", CARD_DRAWABLES[idx])
                    cell.setTextViewText(R.id.week_cell_name, item.name)
                    if (item.room.isNotEmpty()) {
                        cell.setViewVisibility(R.id.week_cell_room, View.VISIBLE)
                        cell.setTextViewText(R.id.week_cell_room, "@${item.room}")
                    } else {
                        cell.setViewVisibility(R.id.week_cell_room, View.GONE)
                    }
                    if (item.teacher.isNotEmpty()) {
                        cell.setViewVisibility(R.id.week_cell_teacher, View.VISIBLE)
                        cell.setTextViewText(R.id.week_cell_teacher, item.teacher)
                    } else {
                        cell.setViewVisibility(R.id.week_cell_teacher, View.GONE)
                    }
                } else {
                    cell.setInt(R.id.week_cell_box, "setBackgroundResource", 0)
                    cell.setTextViewText(R.id.week_cell_name, "")
                    cell.setViewVisibility(R.id.week_cell_room, View.GONE)
                    cell.setViewVisibility(R.id.week_cell_teacher, View.GONE)
                }
                views.addView(rowId, cell)
            }
        }

        return views
    }

    fun buildStatusRemoteViews(ctx: Context, reqCode: Int): RemoteViews {
        val views = RemoteViews(ctx.packageName, R.layout.widget_campus_status)
        applyAdaptiveBackdrop(ctx, views)
        views.setOnClickPendingIntent(R.id.widget_root, createLaunchIntent(ctx, "home", reqCode))

        val snap = readSnapshot(ctx)
        val exam = snap.optJSONObject("nextExam")
        val todoCount = snap.optInt("chaoxingTodoCount", -1)
        val dormBalance = snap.optString("dormBalance", "").trim()
        val dormRoom = snap.optString("dormRoom", "").trim()

        var examSub = "近期暂无考试"
        var examBadge = "安心"
        if (exam != null && exam.optString("name", "").trim().isNotEmpty()) {
            examSub = exam.optString("name", "").trim()
            val days = exam.optInt("daysLeft", -1)
            examBadge = if (days >= 0) {
                if (days == 0) "今天" else "${days}天"
            } else {
                "待考"
            }
        }
        views.setTextViewText(R.id.status_exam_badge, examBadge)
        views.setTextViewText(R.id.status_exam_sub, examSub)

        val todoSub = when {
            todoCount < 0 -> "打开同步学习通"
            todoCount == 0 -> "全部已完成"
            else -> "有未完成作业/考试"
        }
        val todoBadge = if (todoCount < 0) "未同步" else "$todoCount 项"
        views.setTextViewText(R.id.status_todo_badge, todoBadge)
        views.setTextViewText(R.id.status_todo_sub, todoSub)

        val elecSub = dormRoom.ifEmpty { "在我的页绑定寝室" }
        val elecBadge = dormBalance.ifEmpty { "未查询" }
        views.setTextViewText(R.id.status_elec_badge, elecBadge)
        views.setTextViewText(R.id.status_elec_sub, elecSub)

        return views
    }
}
