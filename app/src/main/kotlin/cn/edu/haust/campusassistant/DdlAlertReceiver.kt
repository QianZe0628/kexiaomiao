package cn.edu.haust.campusassistant

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import cn.edu.haust.campusassistant.core.push.PushAlarms
import cn.edu.haust.campusassistant.core.push.PushContract
import cn.edu.haust.campusassistant.core.push.PushNotifications

class DdlAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PushContract.ACTION_DDL_ALERT_FIRE) return
        PushAlarms.withShortWakeLock(context, "ddl_alert_fire", 6_000L) {
            val id = intent.getIntExtra(PushContract.EXTRA_ID, PushContract.DDL_NOTIFICATION_ID)
            val title = intent.getStringExtra(PushContract.EXTRA_TITLE).orEmpty().ifBlank { "学习通作业临近截止！" }
            val body = intent.getStringExtra(PushContract.EXTRA_BODY).orEmpty().ifBlank { "请立即前往提交作业或章节测验。" }
            val leadLabel = intent.getStringExtra(PushContract.EXTRA_LEAD_LABEL).orEmpty().ifBlank { "截止前 3 小时" }

            PushNotifications.ensureChannels(context)
            val activityIntent = Intent(context, DdlAlertActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(PushContract.EXTRA_ID, id)
                putExtra(PushContract.EXTRA_TITLE, title)
                putExtra(PushContract.EXTRA_BODY, body)
                putExtra(PushContract.EXTRA_LEAD_LABEL, leadLabel)
            }
            val fullScreenPi = PendingIntent.getActivity(context, id, activityIntent, PushAlarms.UPDATE_FLAGS)

            val notification = NotificationCompat.Builder(context, PushContract.CHANNEL_DDL)
                .setSmallIcon(R.drawable.ic_stat_kexiaomiao)
                .setLargeIcon(BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher))
                .setColor(0xFFE61C12.toInt())
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setContentIntent(fullScreenPi)
                .setFullScreenIntent(fullScreenPi, true)
                .build()
            runCatching { NotificationManagerCompat.from(context).notify(id, notification) }

            val pm = context.getSystemService(PowerManager::class.java)
            val screenOff = pm?.isInteractive != true
            val canOverlay = Settings.canDrawOverlays(context)
            if (screenOff || canOverlay) {
                runCatching { context.startActivity(activityIntent) }
            }
        }
    }
}
