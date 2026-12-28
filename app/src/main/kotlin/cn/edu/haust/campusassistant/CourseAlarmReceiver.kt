package cn.edu.haust.campusassistant

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cn.edu.haust.campusassistant.core.push.PushAlarms
import cn.edu.haust.campusassistant.core.push.PushContract

class CourseAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PushContract.ACTION_COURSE_ALARM_FIRE) return
        PushAlarms.withShortWakeLock(context, "course_alarm_fire", 8_000L) {
            val id = intent.getIntExtra(PushContract.EXTRA_ID, PushContract.WAKEUP_NOTIFICATION_ID)
            val title = intent.getStringExtra(PushContract.EXTRA_TITLE).orEmpty().ifBlank { "课表闹钟 · 该起床啦" }
            val body = intent.getStringExtra(PushContract.EXTRA_BODY).orEmpty().ifBlank { "即将开课，请及时准备" }
            val snooze = intent.getIntExtra(PushContract.EXTRA_SNOOZE_MINUTES, 5).coerceIn(3, 30)
            CourseAlarmService.startRinging(context, id, title, body, snooze)
        }
    }
}
