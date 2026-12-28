package cn.edu.haust.campusassistant.core.push

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

enum class AlarmDelivery { EXACT, INEXACT, UNAVAILABLE }

@Singleton
internal class PushAlarms @Inject constructor(@ApplicationContext private val context: Context) {
    private val manager get() = context.getSystemService(AlarmManager::class.java)

    fun canUseExactAlarms(): Boolean {
        val alarms = manager ?: return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
    }

    fun schedule(triggerAt: Long, requestCode: Int, intent: Intent, alarmClock: Boolean): AlarmDelivery {
        val alarms = manager ?: return AlarmDelivery.UNAVAILABLE
        val operation = PendingIntent.getBroadcast(context, requestCode, intent, UPDATE_FLAGS)
        if (alarmClock && canUseExactAlarms()) {
            try {
                val show = PushNotifications.launchPendingIntent(context, PushContract.ALARM_CLOCK_SHOW_REQ)
                alarms.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, show), operation)
                return AlarmDelivery.EXACT
            } catch (_: SecurityException) {
                // Exact alarm access can be revoked between the check and scheduling.
            }
        }
        return if (runCatching {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation)
            }.isSuccess
        ) AlarmDelivery.INEXACT else AlarmDelivery.UNAVAILABLE
    }

    fun cancel(requestCode: Int, intent: Intent) {
        val operation = PendingIntent.getBroadcast(
            context, requestCode, intent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        manager?.cancel(operation)
        operation.cancel()
    }

    companion object {
        const val UPDATE_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        inline fun <T> withShortWakeLock(context: Context, tag: String, timeoutMs: Long, block: () -> T): T {
            val wakeLock = runCatching {
                context.getSystemService(PowerManager::class.java)
                    ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Kexiaomiao:$tag")
                    ?.apply {
                        setReferenceCounted(false)
                        acquire(timeoutMs.coerceIn(1_000L, 20_000L))
                    }
            }.getOrNull()
            try {
                return block()
            } finally {
                runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
            }
        }
    }
}
