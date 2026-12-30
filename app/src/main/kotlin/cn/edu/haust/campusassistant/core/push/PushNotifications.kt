package cn.edu.haust.campusassistant.core.push

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import cn.edu.haust.campusassistant.MainActivity
import cn.edu.haust.campusassistant.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class PushNotifications @Inject constructor(@ApplicationContext private val context: Context) {
    private val compat = NotificationManagerCompat.from(context)
    private val manager get() = context.getSystemService(NotificationManager::class.java)

    fun ensureChannels() {
        ensureChannels(context)
    }

    fun enabled(): Boolean = compat.areNotificationsEnabled()

    fun canPost(channel: String): Boolean =
        enabled() && manager?.getNotificationChannel(channel)?.importance != NotificationManager.IMPORTANCE_NONE

    fun post(id: Int, channel: String, title: String, body: String, route: String): Boolean {
        if (title.isBlank()) return false
        ensureChannels()
        val safeChannel = sanitizeChannel(channel)
        if (!canPost(safeChannel)) return false
        val category = when (safeChannel) {
            PushContract.CHANNEL_COURSE, PushContract.CHANNEL_EXAM, PushContract.CHANNEL_DDL ->
                NotificationCompat.CATEGORY_REMINDER
            PushContract.CHANNEL_WAKEUP_ALARM -> NotificationCompat.CATEGORY_ALARM
            else -> NotificationCompat.CATEGORY_STATUS
        }
        val notification = NotificationCompat.Builder(context, safeChannel)
            .setSmallIcon(R.drawable.ic_stat_kexiaomiao)
            .setLargeIcon(BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher))
            .setColor(0xFF5560F5.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setCategory(category)
            .setContentIntent(launchPendingIntent(context, id, route))
            .build()
        return postBuilt(id, notification)
    }

    fun postBuilt(id: Int, notification: Notification): Boolean = try {
        compat.notify(id, notification)
        true
    } catch (_: SecurityException) {
        false
    }

    fun cancel(id: Int) {
        compat.cancel(id)
    }

    fun cancelAll() {
        compat.cancelAll()
    }

    companion object {
        fun ensureChannels(context: Context) {
            val notifications = context.getSystemService(NotificationManager::class.java) ?: return
            fun create(
                id: String,
                name: String,
                descriptionText: String,
                importance: Int,
                silent: Boolean = false,
            ) {
                if (notifications.getNotificationChannel(id) != null) return
                notifications.createNotificationChannel(
                    NotificationChannel(id, name, importance).apply {
                        description = descriptionText
                        enableVibration(!silent && importance >= NotificationManager.IMPORTANCE_HIGH)
                        if (silent) setSound(null, null)
                        setShowBadge(!silent)
                    },
                )
            }
            create(PushContract.CHANNEL_COURSE, "上课提醒", "课前自动提醒课程名称、教室与开课时间", NotificationManager.IMPORTANCE_HIGH)
            create(PushContract.CHANNEL_EXAM, "考试与作业截止", "教务考试倒计时与学习通作业截止提醒", NotificationManager.IMPORTANCE_HIGH)
            create(PushContract.CHANNEL_POWER, "低电量预警", "宿舍电费或空调电费低于设定阈值时提醒", NotificationManager.IMPORTANCE_HIGH)
            create(PushContract.CHANNEL_DIGEST, "每日早报", "每日定时汇总今日课程安排与近期考试", NotificationManager.IMPORTANCE_DEFAULT)
            create(PushContract.CHANNEL_CHARGERS, "充电桩空闲提醒", "已订阅站点出现空闲插口时提醒", NotificationManager.IMPORTANCE_HIGH)
            create(
                PushContract.CHANNEL_WAKEUP_ALARM,
                "课表自动闹钟",
                "按课表与考试日程自动响铃叫醒（独立闹钟通道）",
                NotificationManager.IMPORTANCE_HIGH,
                silent = true,
            )
            create(PushContract.CHANNEL_DDL, "学习通 DDL 强提醒", "作业或章节测验截止前强提醒弹窗与锁屏通知", NotificationManager.IMPORTANCE_HIGH)
            create(
                PushContract.CHANNEL_CHARGE_LIVE,
                "充电实况与超级岛",
                "充电桩实时进度、流体云与超级岛状态卡片",
                NotificationManager.IMPORTANCE_DEFAULT,
                silent = true,
            )
            create(
                PushContract.CHANNEL_FOCUS,
                "自习专注计时",
                "番茄钟与自由专注的实时进度通知",
                NotificationManager.IMPORTANCE_LOW,
                silent = true,
            )
        }

        fun sanitizeChannel(channel: String?): String = when (channel) {
            PushContract.CHANNEL_COURSE, PushContract.CHANNEL_EXAM,
            PushContract.CHANNEL_POWER, PushContract.CHANNEL_DIGEST, PushContract.CHANNEL_CHARGERS,
            PushContract.CHANNEL_WAKEUP_ALARM, PushContract.CHANNEL_DDL, PushContract.CHANNEL_CHARGE_LIVE,
            PushContract.CHANNEL_FOCUS -> channel
            else -> PushContract.CHANNEL_COURSE
        }

        fun launchPendingIntent(context: Context, id: Int, route: String? = null): PendingIntent {
            val launch = Intent(context, MainActivity::class.java).setFlags(
                Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK,
            )
            if (route != null) launch.putExtra(PushContract.EXTRA_ROUTE, route)
            return PendingIntent.getActivity(context, id, launch, PushAlarms.UPDATE_FLAGS)
        }
    }
}
