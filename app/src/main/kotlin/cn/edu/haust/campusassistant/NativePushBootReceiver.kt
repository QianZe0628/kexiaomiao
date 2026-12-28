package cn.edu.haust.campusassistant

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cn.edu.haust.campusassistant.alarm.CourseAlarmScheduler
import cn.edu.haust.campusassistant.alarm.DdlAlertScheduler
import cn.edu.haust.campusassistant.core.push.NativePushManager
import cn.edu.haust.campusassistant.core.push.PushAlarms
import cn.edu.haust.campusassistant.feature.chargers.ChargePollScheduler
import cn.edu.haust.campusassistant.widget.CampusWidgetStore
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class NativePushBootReceiver : BroadcastReceiver() {
    @Inject lateinit var push: NativePushManager

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                PushAlarms.withShortWakeLock(context, "push_recovery", 10_000) {
                    push.recover()
                    CourseAlarmScheduler.restoreFromStorage(context)
                    DdlAlertScheduler.restoreFromStorage(context)
                    ChargePollScheduler.restoreIfEnabled(context)
                    CampusWidgetStore.refreshAllWidgets(context)
                }
            }
        }
    }
}
