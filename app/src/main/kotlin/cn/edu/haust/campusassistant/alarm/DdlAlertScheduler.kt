package cn.edu.haust.campusassistant.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import cn.edu.haust.campusassistant.DdlAlertActivity
import cn.edu.haust.campusassistant.DdlAlertReceiver
import cn.edu.haust.campusassistant.core.push.PushAlarms
import cn.edu.haust.campusassistant.core.push.PushContract
import cn.edu.haust.campusassistant.core.push.PushNotifications
import cn.edu.haust.scraper.chaoxing.ChaoxingParser
import cn.edu.haust.scraper.chaoxing.ChaoxingWork
import org.json.JSONArray
import org.json.JSONObject

/**
 * 学习通作业/章节测验截止前 3 小时 / 1 小时原生强提醒调度器（opt-in 默认关闭，退出账号全量清理）。
 * 共享 `kxm_ddl_alert_prefs`，与「我的 → 学习通 DDL 强提醒」面板 1:1 联动。
 */
object DdlAlertScheduler {
    const val PREFS_NAME = "kxm_ddl_alert_prefs"
    private const val KEY_SCHEDULED = "scheduled_ddl_json"
    private const val BASE_REQUEST_CODE = 43000

    private data class ScheduledDdl(
        val requestCode: Int,
        val triggerAt: Long,
        val title: String,
        val body: String,
        val leadLabel: String,
    )

    fun sync(
        context: Context,
        works: List<ChaoxingWork>,
        fetchedAtEpochMs: Long,
        ignoredCourses: Set<String>,
        manualDone: Set<String>,
        now: Long = System.currentTimeMillis(),
    ): Int {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean("enabled", false)
        cancelExistingAlarms(app, prefs)
        if (!enabled || fetchedAtEpochMs <= 0L) {
            prefs.edit().remove(KEY_SCHEDULED).apply()
            return 0
        }

        val leadIndex = prefs.getInt("lead_index", 0).coerceIn(0, 1)
        val leadHours = if (leadIndex == 1) 1 else 3
        val leadLabel = if (leadIndex == 1) "截止前 1 小时" else "截止前 3 小时"
        val leadMs = leadHours * 3_600_000L

        val filtered = ChaoxingParser.filterByIgnoredCourses(works, ignoredCourses) { listOf(it.course) }
            .asSequence()
            .filter { it.uncommitted && !ChaoxingParser.isWorkExpired(it) }
            .distinctBy(ChaoxingParser::getWorkKey)
            .filterNot { ChaoxingParser.getWorkKey(it) in manualDone }
            .toList()

        val planned = mutableListOf<ScheduledDdl>()
        var idx = 0
        filtered.forEach { work ->
            val leftMinutes = ChaoxingParser.parseLeftTimeMinutes(work.leftTime) ?: return@forEach
            val deadlineMs = fetchedAtEpochMs + leftMinutes * 60_000L
            if (deadlineMs <= now + 60_000L) return@forEach
            val triggerAt = deadlineMs - leadMs
            if (triggerAt > now + 10_000L && planned.size < 24) {
                val coursePrefix = work.course.trim().takeIf { it.isNotEmpty() }?.let { "《$it》" }.orEmpty()
                val title = "距离截止不足 $leadHours 小时！"
                val body = "$coursePrefix${work.title.trim()}（剩余：${work.leftTime.trim().ifEmpty { "即将截止" }}）"
                planned.add(
                    ScheduledDdl(
                        requestCode = BASE_REQUEST_CODE + idx,
                        triggerAt = triggerAt,
                        title = title,
                        body = body,
                        leadLabel = leadLabel,
                    ),
                )
                idx++
            }
        }

        val arr = JSONArray()
        planned.forEach { item ->
            scheduleOne(app, item)
            arr.put(
                JSONObject()
                    .put("requestCode", item.requestCode)
                    .put("triggerAt", item.triggerAt)
                    .put("title", item.title)
                    .put("body", item.body)
                    .put("leadLabel", item.leadLabel),
            )
        }
        prefs.edit().putString(KEY_SCHEDULED, arr.toString()).apply()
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
                    ScheduledDdl(
                        requestCode = obj.optInt("requestCode", BASE_REQUEST_CODE + i),
                        triggerAt = triggerAt,
                        title = obj.optString("title", "距离截止不足 3 小时！"),
                        body = obj.optString("body", "检测到学习通作业临近截止，请尽快提交。"),
                        leadLabel = obj.optString("leadLabel", "截止前 3 小时"),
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
        runCatching { NotificationManagerCompat.from(app).cancel(PushContract.DDL_NOTIFICATION_ID) }
    }

    fun launchPreview(context: Context, leadLabel: String) {
        val intent = Intent(context, DdlAlertActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(PushContract.EXTRA_ID, PushContract.DDL_NOTIFICATION_ID)
            putExtra(PushContract.EXTRA_TITLE, "距离截止不足${leadLabel.removePrefix("截止前")}！")
            putExtra(PushContract.EXTRA_BODY, "【预览】《高等数学》章节测验将在${leadLabel.removePrefix("截止前")}后截止，请及时提交。")
            putExtra(PushContract.EXTRA_LEAD_LABEL, leadLabel)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun scheduleOne(context: Context, item: ScheduledDdl) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, DdlAlertReceiver::class.java).apply {
            action = PushContract.ACTION_DDL_ALERT_FIRE
            putExtra(PushContract.EXTRA_ID, item.requestCode)
            putExtra(PushContract.EXTRA_TITLE, item.title)
            putExtra(PushContract.EXTRA_BODY, item.body)
            putExtra(PushContract.EXTRA_LEAD_LABEL, item.leadLabel)
        }
        val pi = PendingIntent.getBroadcast(context, item.requestCode, intent, PushAlarms.UPDATE_FLAGS)
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (canExact) {
            runCatching {
                val show = PushNotifications.launchPendingIntent(context, PushContract.ALARM_CLOCK_SHOW_REQ, "chaoxing")
                am.setAlarmClock(AlarmManager.AlarmClockInfo(item.triggerAt, show), pi)
                return
            }
        }
        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.triggerAt, pi) }
    }

    private fun cancelExistingAlarms(context: Context, prefs: android.content.SharedPreferences) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val baseIntent = Intent(context, DdlAlertReceiver::class.java).setAction(PushContract.ACTION_DDL_ALERT_FIRE)
        val codes = mutableSetOf<Int>()
        runCatching {
            val arr = JSONArray(prefs.getString(KEY_SCHEDULED, "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val code = arr.optJSONObject(i)?.optInt("requestCode", 0) ?: 0
                if (code > 0) codes.add(code)
            }
        }
        for (i in 0 until 24) codes.add(BASE_REQUEST_CODE + i)
        codes.add(PushContract.DDL_NOTIFICATION_ID)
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
