package cn.edu.haust.campusassistant.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import cn.edu.haust.campusassistant.CourseAlarmReceiver
import cn.edu.haust.campusassistant.CourseAlarmService
import cn.edu.haust.campusassistant.core.database.AppSettings
import cn.edu.haust.campusassistant.core.push.PushAlarms
import cn.edu.haust.campusassistant.core.push.PushContract
import cn.edu.haust.campusassistant.core.push.PushNotifications
import cn.edu.haust.campusassistant.data.CampusSnapshot
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.campusassistant.data.termMonday
import cn.edu.haust.campusassistant.feature.academics.examOccurrences
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.PeriodSchedule
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * 每日课表自动真响铃闹钟调度器（opt-in 默认关闭，退出账号自动全量清理）。
 * 共享 `kxm_course_alarm_prefs`，与 Profile 「课表闹钟」面板 1:1 同步规则。
 */
object CourseAlarmScheduler {
    const val PREFS_NAME = "kxm_course_alarm_prefs"
    const val KEY_TONE_MODE = "tone_mode"
    private const val KEY_SCHEDULED = "scheduled_alarms_json"
    private const val BASE_REQUEST_CODE = 42000
    private const val TEST_DELAY_REQUEST_CODE = 42099
    private val CLOCK_FMT = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).withZone(CampusZone)

    private data class Candidate(
        val startMs: Long,
        val name: String,
        val room: String,
        val isExam: Boolean,
    )

    private data class ScheduledAlarm(
        val requestCode: Int,
        val triggerAt: Long,
        val title: String,
        val body: String,
        val snoozeMinutes: Int,
    )

    fun sync(
        context: Context,
        snapshot: CampusSnapshot,
        settings: AppSettings?,
        now: Long = System.currentTimeMillis(),
    ): Int {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean("enabled", false)
        cancelExistingAlarms(app, prefs)
        if (!enabled) {
            prefs.edit().remove(KEY_SCHEDULED).apply()
            CourseAlarmService.dismiss(app)
            return 0
        }

        val mode = prefs.getInt("mode", 0).coerceIn(0, 2)
        val earlyLead = prefs.getInt("early_lead_minutes", 40).coerceIn(25, 60)
        val normalLead = prefs.getInt("normal_lead_minutes", 30).coerceIn(15, 45)
        val snoozeEnabled = prefs.getBoolean("snooze", true)
        val includeExams = prefs.getBoolean("include_exams", true)
        val skipWeekends = prefs.getBoolean("skip_weekends", false)
        val snoozeMinutes = if (snoozeEnabled) 5 else 3

        val termStart = settings?.termMonday()
        val today = Instant.ofEpochMilli(now).atZone(CampusZone).toLocalDate()
        val examsByDate = if (includeExams) examOccurrences(snapshot.exams.items).groupBy { it.date } else emptyMap()

        val planned = mutableListOf<ScheduledAlarm>()
        var idx = 0
        for (offset in 0 until 7) {
            val date = today.plusDays(offset.toLong())
            val weekendSkipped = skipWeekends && date.dayOfWeek.value >= 6
            val week = termStart?.let { start ->
                if (date < start) null else (ChronoUnit.WEEKS.between(start, date).toInt() + 1).takeIf { it in 1..52 }
            }
            val candidates = buildList {
                examsByDate[date].orEmpty().forEach { occ ->
                    occ.start?.takeIf { it > now }?.let { startMs ->
                        add(Candidate(startMs, occ.exam.courseName, occ.exam.room, isExam = true))
                    }
                }
                if (week != null && !weekendSkipped) {
                    snapshot.courses.items
                        .asSequence()
                        .filter { it.dayOfWeek == date.dayOfWeek.value && week in it.weeks }
                        .distinctBy(CourseItem::startPeriod)
                        .forEach { course ->
                            PeriodSchedule.timesFor(course.startPeriod, date)?.first?.let { time ->
                                val startMs = date.atTime(time).atZone(CampusZone).toInstant().toEpochMilli()
                                add(Candidate(startMs, course.name, course.room, isExam = false))
                            }
                        }
                }
            }.sortedWith(compareBy<Candidate> { it.startMs }.thenByDescending { it.isExam })

            val picked = pickCandidates(candidates, mode)
            picked.forEach { item ->
                val hour = Instant.ofEpochMilli(item.startMs).atZone(CampusZone).hour
                val lead = if (item.isExam || hour < 9) earlyLead else normalLead
                val ringAt = item.startMs - lead * 60_000L
                if (ringAt > now + 10_000L && planned.size < 28) {
                    val startClock = CLOCK_FMT.format(Instant.ofEpochMilli(item.startMs))
                    val prefix = if (item.isExam) "考试闹钟" else "课表闹钟"
                    val title = "$prefix · ${item.name}"
                    val roomPart = item.room.trim().takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()
                    val body = "${startClock} 开始$roomPart（已提前 ${lead} 分钟叫醒）"
                    planned.add(
                        ScheduledAlarm(
                            requestCode = BASE_REQUEST_CODE + idx,
                            triggerAt = ringAt,
                            title = title,
                            body = body,
                            snoozeMinutes = snoozeMinutes,
                        ),
                    )
                    idx++
                }
            }
        }

        val jsonArr = JSONArray()
        planned.forEach { alarm ->
            scheduleOne(app, alarm)
            jsonArr.put(
                JSONObject()
                    .put("requestCode", alarm.requestCode)
                    .put("triggerAt", alarm.triggerAt)
                    .put("title", alarm.title)
                    .put("body", alarm.body)
                    .put("snoozeMinutes", alarm.snoozeMinutes),
            )
        }
        prefs.edit().putString(KEY_SCHEDULED, jsonArr.toString()).apply()
        return planned.size
    }

    fun restoreFromStorage(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("enabled", false)) return
        val raw = prefs.getString(KEY_SCHEDULED, null).orEmpty()
        if (raw.isBlank()) return
        val now = System.currentTimeMillis()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val triggerAt = obj.optLong("triggerAt", 0L)
                if (triggerAt <= now + 5_000L) continue
                scheduleOne(
                    app,
                    ScheduledAlarm(
                        requestCode = obj.optInt("requestCode", BASE_REQUEST_CODE + i),
                        triggerAt = triggerAt,
                        title = obj.optString("title", "课表闹钟 · 该起床啦"),
                        body = obj.optString("body", "即将开课，请及时准备"),
                        snoozeMinutes = obj.optInt("snoozeMinutes", 5).coerceIn(3, 30),
                    ),
                )
            }
        }
    }

    fun clearForLogout(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        cancelExistingAlarms(app, prefs)
        prefs.edit().remove(KEY_SCHEDULED).apply()
        CourseAlarmService.dismiss(app)
    }

    fun triggerTestRing(context: Context) {
        CourseAlarmService.startRinging(
            context = context.applicationContext,
            alarmId = PushContract.WAKEUP_NOTIFICATION_ID,
            title = "课表闹钟 · 响铃试听",
            body = "独立闹钟通道渐强响铃测试（点击下方按钮关闭）",
            snoozeMinutes = 5,
            launchUiDirectly = true,
        )
    }

    fun scheduleDelayedTestRing(context: Context, delaySeconds: Int = 5): Boolean {
        val app = context.applicationContext
        val am = app.getSystemService(AlarmManager::class.java) ?: return false
        val triggerAt = System.currentTimeMillis() + delaySeconds.coerceIn(3, 30) * 1000L
        val intent = Intent(app, CourseAlarmReceiver::class.java).apply {
            action = PushContract.ACTION_COURSE_ALARM_FIRE
            putExtra(PushContract.EXTRA_ID, TEST_DELAY_REQUEST_CODE)
            putExtra(PushContract.EXTRA_TITLE, "课表闹钟 · 锁屏真响铃测试")
            putExtra(PushContract.EXTRA_BODY, "已通过独立闹钟通道自动叫醒（点击下方按钮关闭）")
            putExtra(PushContract.EXTRA_SNOOZE_MINUTES, 5)
        }
        val pi = PendingIntent.getBroadcast(app, TEST_DELAY_REQUEST_CODE, intent, PushAlarms.UPDATE_FLAGS)
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        return runCatching {
            if (canExact) {
                val show = PushNotifications.launchPendingIntent(app, PushContract.ALARM_CLOCK_SHOW_REQ, "schedule")
                am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, show), pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
            true
        }.getOrDefault(false)
    }

    private fun pickCandidates(candidates: List<Candidate>, mode: Int): List<Candidate> = when (mode) {
        0 -> candidates.take(1)
        1 -> {
            val morning = candidates.filter { it.isExam || Instant.ofEpochMilli(it.startMs).atZone(CampusZone).hour < 12 }
            val first = morning.firstOrNull()
            if (first == null) emptyList()
            else listOf(first) + morning.drop(1).filter { it.isExam && it.startMs - first.startMs >= 45 * 60_000L }
        }
        else -> buildList {
            candidates.forEach { candidate ->
                val last = lastOrNull()
                if (last == null || candidate.startMs - last.startMs >= 30 * 60_000L) add(candidate)
            }
        }
    }

    private fun scheduleOne(context: Context, alarm: ScheduledAlarm) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, CourseAlarmReceiver::class.java).apply {
            action = PushContract.ACTION_COURSE_ALARM_FIRE
            putExtra(PushContract.EXTRA_ID, alarm.requestCode)
            putExtra(PushContract.EXTRA_TITLE, alarm.title)
            putExtra(PushContract.EXTRA_BODY, alarm.body)
            putExtra(PushContract.EXTRA_SNOOZE_MINUTES, alarm.snoozeMinutes)
        }
        val pi = PendingIntent.getBroadcast(context, alarm.requestCode, intent, PushAlarms.UPDATE_FLAGS)
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (canExact) {
            runCatching {
                val show = PushNotifications.launchPendingIntent(context, PushContract.ALARM_CLOCK_SHOW_REQ, "schedule")
                am.setAlarmClock(AlarmManager.AlarmClockInfo(alarm.triggerAt, show), pi)
                return
            }
        }
        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, alarm.triggerAt, pi) }
    }

    private fun cancelExistingAlarms(context: Context, prefs: android.content.SharedPreferences) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val baseIntent = Intent(context, CourseAlarmReceiver::class.java).setAction(PushContract.ACTION_COURSE_ALARM_FIRE)
        val codes = mutableSetOf<Int>()
        runCatching {
            val arr = JSONArray(prefs.getString(KEY_SCHEDULED, "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val code = arr.optJSONObject(i)?.optInt("requestCode", 0) ?: 0
                if (code > 0) codes.add(code)
            }
        }
        for (i in 0 until 28) codes.add(BASE_REQUEST_CODE + i)
        codes.add(PushContract.WAKEUP_NOTIFICATION_ID)
        codes.forEach { code ->
            val pi = PendingIntent.getBroadcast(
                context,
                code,
                baseIntent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            ) ?: return@forEach
            am.cancel(pi)
            pi.cancel()
        }
    }
}
