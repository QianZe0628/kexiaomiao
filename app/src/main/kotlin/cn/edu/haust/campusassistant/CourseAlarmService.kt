package cn.edu.haust.campusassistant

import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import cn.edu.haust.campusassistant.core.push.PushAlarms
import cn.edu.haust.campusassistant.core.push.PushContract
import cn.edu.haust.campusassistant.core.push.PushNotifications
import java.lang.ref.WeakReference

/**
 * 科小喵 · 每日课表自动真响铃闹钟前台服务。
 * 使用 Android 独立 USAGE_ALARM 闹钟音频通道渐强响铃 + 持续震动，
 * 并通过 FullScreenIntent 自动点亮锁屏拉起 CourseAlarmActivity。
 */
class CourseAlarmService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var currentAlarmId = PushContract.WAKEUP_NOTIFICATION_ID
    private var currentTitle = "课表闹钟 · 该起床啦"
    private var currentBody = "即将开课，请及时起床准备"
    private var currentSnoozeMinutes = 5
    private var rampStep = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopEverythingAndFinish()
            return START_NOT_STICKY
        }
        when (intent.action) {
            ACTION_DISMISS -> {
                stopEverythingAndFinish()
                return START_NOT_STICKY
            }
            ACTION_SNOOZE -> {
                scheduleSnooze()
                stopEverythingAndFinish()
                return START_NOT_STICKY
            }
        }

        ringing = true
        currentAlarmId = intent.getIntExtra(PushContract.EXTRA_ID, PushContract.WAKEUP_NOTIFICATION_ID)
        intent.getStringExtra(PushContract.EXTRA_TITLE)?.trim()?.takeIf { it.isNotEmpty() }?.let {
            currentTitle = it
        }
        intent.getStringExtra(PushContract.EXTRA_BODY)?.trim()?.takeIf { it.isNotEmpty() }?.let {
            currentBody = it
        }
        currentSnoozeMinutes = intent.getIntExtra(PushContract.EXTRA_SNOOZE_MINUTES, 5).coerceIn(3, 30)

        PushNotifications.ensureChannels(this)
        acquireWakeLock()

        val notification = buildRingingNotification()
        runCatching {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    PushContract.WAKEUP_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(PushContract.WAKEUP_NOTIFICATION_ID, notification)
            }
        }.onFailure { Log.w(TAG, "startForeground failed: ${it.message}") }

        startAlarmSoundAndVibration()
        launchFullScreenActivityIfAllowed()

        mainHandler.removeCallbacks(autoTimeoutRunnable)
        mainHandler.postDelayed(autoTimeoutRunnable, AUTO_STOP_TIMEOUT_MS)
        return START_NOT_STICKY
    }

    private val autoTimeoutRunnable = Runnable {
        val missedTitle = "未关闭的课表闹钟 · $currentTitle"
        val missedBody = currentBody
        stopEverythingAndFinish()
        postMissedNotification(applicationContext, missedTitle, missedBody)
    }

    private fun buildRingingNotification(): Notification {
        val fullScreenPi = PendingIntent.getActivity(
            this,
            PushContract.WAKEUP_NOTIFICATION_ID,
            buildActivityIntent(),
            PushAlarms.UPDATE_FLAGS,
        )
        val dismissPi = PendingIntent.getService(
            this,
            PushContract.WAKEUP_NOTIFICATION_ID + 10,
            Intent(this, CourseAlarmService::class.java).setAction(ACTION_DISMISS),
            PushAlarms.UPDATE_FLAGS,
        )
        val snoozePi = PendingIntent.getService(
            this,
            PushContract.WAKEUP_NOTIFICATION_ID + 11,
            Intent(this, CourseAlarmService::class.java).setAction(ACTION_SNOOZE),
            PushAlarms.UPDATE_FLAGS,
        )

        val builder = NotificationCompat.Builder(this, PushContract.CHANNEL_WAKEUP_ALARM)
            .setSmallIcon(R.drawable.ic_stat_kexiaomiao)
            .setLargeIcon(BitmapFactory.decodeResource(resources, R.mipmap.ic_launcher))
            .setColor(0xFF007AFF.toInt())
            .setContentTitle(currentTitle)
            .setContentText(currentBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(currentBody))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(true)
            .setContentIntent(fullScreenPi)
            .addAction(0, "关闭闹钟", dismissPi)
            .addAction(0, "再睡 $currentSnoozeMinutes 分钟", snoozePi)

        runCatching { builder.setFullScreenIntent(fullScreenPi, true) }
        return builder.build()
    }

    private fun buildActivityIntent(): Intent = Intent(this, CourseAlarmActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(PushContract.EXTRA_ID, currentAlarmId)
        putExtra(PushContract.EXTRA_TITLE, currentTitle)
        putExtra(PushContract.EXTRA_BODY, currentBody)
        putExtra(PushContract.EXTRA_SNOOZE_MINUTES, currentSnoozeMinutes)
    }

    private fun launchFullScreenActivityIfAllowed() {
        runCatching {
            val pm = getSystemService(PowerManager::class.java)
            val screenInteractive = pm?.isInteractive == true
            val canOverlay = Settings.canDrawOverlays(this)
            if (!screenInteractive || canOverlay) {
                startActivity(buildActivityIntent())
            }
        }.onFailure { Log.w(TAG, "direct launch CourseAlarmActivity skipped: ${it.message}") }
    }

    private fun startAlarmSoundAndVibration() {
        stopAudioAndVibration()
        runCatching {
            audioManager = getSystemService(AudioManager::class.java)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            audioManager?.let { am ->
                focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attrs)
                    .build()
                am.requestAudioFocus(focusRequest!!)
            }

            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

            if (alarmUri != null) {
                mediaPlayer = MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    setDataSource(this@CourseAlarmService, alarmUri)
                    isLooping = true
                    setVolume(0.28f, 0.28f)
                    prepare()
                    start()
                }
                rampStep = 0
                mainHandler.postDelayed(volumeRampRunnable, RAMP_STEP_MS)
            }
        }.onFailure { Log.w(TAG, "alarm ringtone playback failed: ${it.message}") }

        runCatching {
            val pattern = longArrayOf(0L, 500L, 350L, 500L, 700L)
            vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Vibrator::class.java)
            }
            if (vibrator?.hasVibrator() == true) {
                val vibAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0), vibAttrs)
            }
        }.onFailure { Log.w(TAG, "alarm vibration failed: ${it.message}") }
    }

    private val volumeRampRunnable = object : Runnable {
        override fun run() {
            val mp = mediaPlayer ?: return
            runCatching {
                if (!mp.isPlaying) return
                rampStep++
                val t = (rampStep / RAMP_STEPS.toFloat()).coerceAtMost(1f)
                val vol = 0.28f + 0.72f * t
                mp.setVolume(vol, vol)
                if (rampStep < RAMP_STEPS) {
                    mainHandler.postDelayed(this, RAMP_STEP_MS)
                }
            }
        }
    }

    private fun scheduleSnooze() {
        runCatching {
            val am = getSystemService(AlarmManager::class.java)
            if (am != null) {
                val triggerAt = System.currentTimeMillis() + currentSnoozeMinutes * 60_000L
                val fireIntent = Intent(this, CourseAlarmReceiver::class.java).apply {
                    action = PushContract.ACTION_COURSE_ALARM_FIRE
                    putExtra(PushContract.EXTRA_ID, PushContract.WAKEUP_NOTIFICATION_ID)
                    putExtra(PushContract.EXTRA_TITLE, currentTitle)
                    putExtra(PushContract.EXTRA_BODY, currentBody)
                    putExtra(PushContract.EXTRA_SNOOZE_MINUTES, currentSnoozeMinutes)
                }
                val pi = PendingIntent.getBroadcast(
                    this,
                    PushContract.WAKEUP_NOTIFICATION_ID,
                    fireIntent,
                    PushAlarms.UPDATE_FLAGS,
                )
                val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
                if (canExact) {
                    val show = PushNotifications.launchPendingIntent(this, PushContract.ALARM_CLOCK_SHOW_REQ, "schedule")
                    am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, show), pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                }
            }
            mainHandler.post {
                Toast.makeText(
                    applicationContext,
                    "科小喵闹钟将在 $currentSnoozeMinutes 分钟后再响",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }.onFailure { Log.w(TAG, "scheduleSnooze failed: ${it.message}") }
    }

    private fun stopAudioAndVibration() {
        mainHandler.removeCallbacks(volumeRampRunnable)
        mediaPlayer?.let { mp ->
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
        mediaPlayer = null
        audioManager?.let { am ->
            focusRequest?.let { req -> runCatching { am.abandonAudioFocusRequest(req) } }
        }
        focusRequest = null
        vibrator?.let { v -> runCatching { v.cancel() } }
        vibrator = null
    }

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) return
            val pm = applicationContext.getSystemService(PowerManager::class.java)
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Kexiaomiao:CourseAlarmRing")?.apply {
                setReferenceCounted(false)
                acquire(AUTO_STOP_TIMEOUT_MS + 15_000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    private fun stopEverythingAndFinish() {
        ringing = false
        mainHandler.removeCallbacksAndMessages(null)
        stopAudioAndVibration()
        closeActiveActivity()
        releaseWakeLock()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        runCatching { NotificationManagerCompat.from(this).cancel(PushContract.WAKEUP_NOTIFICATION_ID) }
        stopSelf()
    }

    override fun onDestroy() {
        ringing = false
        mainHandler.removeCallbacksAndMessages(null)
        stopAudioAndVibration()
        releaseWakeLock()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "CourseAlarmService"
        const val ACTION_START_RING = "cn.edu.haust.campusassistant.ACTION_COURSE_ALARM_RING"
        const val ACTION_DISMISS = "cn.edu.haust.campusassistant.ACTION_COURSE_ALARM_DISMISS"
        const val ACTION_SNOOZE = "cn.edu.haust.campusassistant.ACTION_COURSE_ALARM_SNOOZE"

        private const val AUTO_STOP_TIMEOUT_MS = 120_000L
        private const val RAMP_STEP_MS = 500L
        private const val RAMP_STEPS = 18

        @Volatile
        private var activeActivityRef = WeakReference<CourseAlarmActivity>(null)

        @Volatile
        private var ringing = false

        fun registerActiveActivity(activity: CourseAlarmActivity) {
            activeActivityRef = WeakReference(activity)
        }

        fun unregisterActiveActivity(activity: CourseAlarmActivity) {
            if (activeActivityRef.get() === activity) {
                activeActivityRef.clear()
            }
        }

        fun startRinging(
            context: Context,
            alarmId: Int,
            title: String,
            body: String,
            snoozeMinutes: Int,
        ) {
            val intent = Intent(context, CourseAlarmService::class.java).apply {
                action = ACTION_START_RING
                putExtra(PushContract.EXTRA_ID, alarmId)
                putExtra(PushContract.EXTRA_TITLE, title)
                putExtra(PushContract.EXTRA_BODY, body)
                putExtra(PushContract.EXTRA_SNOOZE_MINUTES, snoozeMinutes.coerceIn(3, 30))
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure {
                Log.w(TAG, "startForegroundService failed: ${it.message}")
                postMissedNotification(context, title.ifBlank { "科小喵课表闹钟" }, body)
            }
        }

        fun dismiss(context: Context) {
            if (!ringing && activeActivityRef.get() == null) {
                runCatching { NotificationManagerCompat.from(context).cancel(PushContract.WAKEUP_NOTIFICATION_ID) }
                return
            }
            runCatching {
                context.startService(Intent(context, CourseAlarmService::class.java).setAction(ACTION_DISMISS))
            }.onFailure {
                ringing = false
                closeActiveActivity()
                runCatching { NotificationManagerCompat.from(context).cancel(PushContract.WAKEUP_NOTIFICATION_ID) }
            }
        }

        fun snooze(context: Context) {
            runCatching {
                context.startService(Intent(context, CourseAlarmService::class.java).setAction(ACTION_SNOOZE))
            }.onFailure { closeActiveActivity() }
        }

        private fun closeActiveActivity() {
            val act = activeActivityRef.get()
            if (act != null && !act.isFinishing) {
                act.runOnUiThread { act.finishSafely() }
            }
        }

        private fun postMissedNotification(context: Context, title: String, body: String) {
            PushNotifications.ensureChannels(context)
            val notif = NotificationCompat.Builder(context, PushContract.CHANNEL_COURSE)
                .setSmallIcon(R.drawable.ic_stat_kexiaomiao)
                .setLargeIcon(BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher))
                .setColor(0xFF5560F5.toInt())
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(PushNotifications.launchPendingIntent(context, PushContract.WAKEUP_NOTIFICATION_ID + 1, "schedule"))
                .build()
            runCatching {
                NotificationManagerCompat.from(context).notify(PushContract.WAKEUP_NOTIFICATION_ID + 1, notif)
            }
        }
    }
}
