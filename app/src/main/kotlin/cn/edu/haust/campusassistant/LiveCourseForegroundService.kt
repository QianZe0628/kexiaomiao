package cn.edu.haust.campusassistant

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import cn.edu.haust.campusassistant.core.push.LiveCourseController
import cn.edu.haust.campusassistant.core.push.LiveCourseLogic
import cn.edu.haust.campusassistant.core.push.NativePushManager
import cn.edu.haust.campusassistant.core.push.PushContract
import cn.edu.haust.campusassistant.core.push.PushNotifications
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class LiveCourseForegroundService : Service() {
    @Inject internal lateinit var live: LiveCourseController
    @Inject internal lateinit var notifications: PushNotifications
    @Inject lateinit var push: NativePushManager

    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable { refreshTick() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == PushContract.LIVE_STOP) {
            stopAndClear()
            return START_NOT_STICKY
        }
        notifications.ensureChannels()
        return if (refreshTick()) START_STICKY else START_NOT_STICKY
    }

    private fun refreshTick(): Boolean {
        handler.removeCallbacks(tick)
        val startedAt = SystemClock.uptimeMillis()
        val now = System.currentTimeMillis()
        val session = live.sessionForService(now)
        if (session == null) {
            stopAndClear()
            return false
        }

        val started = runCatching {
            val notification = live.buildNotification(session, now)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(PushContract.LIVE_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(PushContract.LIVE_NOTIFICATION_ID, notification)
            }
        }.isSuccess
        if (!started) {
            stopAndClear()
            live.refresh(allowForegroundStart = false)
            push.stateChanged()
            return false
        }

        val delay = LiveCourseLogic.nextRefreshDelayMs(session, now)
        if (delay > 0) handler.postAtTime(tick, startedAt + delay)
        push.stateChanged()
        return true
    }

    private fun stopAndClear() {
        handler.removeCallbacks(tick)
        stopForeground(STOP_FOREGROUND_REMOVE)
        notifications.cancel(PushContract.LIVE_NOTIFICATION_ID)
        stopSelf()
        push.stateChanged()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }
}
