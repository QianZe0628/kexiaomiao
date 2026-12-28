package cn.edu.haust.campusassistant

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationManagerCompat
import cn.edu.haust.campusassistant.core.push.PushNotifications
import cn.edu.haust.campusassistant.feature.chargers.ChargeLiveIslandController
import java.util.concurrent.Executors

/**
 * 充电灵动岛实况前台服务：
 * - 按分钟边界刷新已充时长与 12 小时封顶进度条
 * - 每 5 分钟（或用户点「立即刷新」）在后台线程同步 /api/v1/site，插口变空闲时发送提醒并自动停止
 * - 最长运行 24 小时自动止损退出
 */
class ChargeLiveIslandService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val syncExecutor = Executors.newSingleThreadExecutor()
    private val tickRunnable = Runnable { refreshTick(false) }

    @Volatile
    private var syncing = false

    @Volatile
    private var destroyed = false
    private var promotedToForeground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START_OR_UPDATE
        if (action == ACTION_STOP) {
            ensureMinimalForegroundBeforeStop()
            stopAndClear()
            return START_NOT_STICKY
        }
        refreshTick(forceBackendSync = action == ACTION_REFRESH)
        return START_NOT_STICKY
    }

    private fun ensureMinimalForegroundBeforeStop() {
        if (promotedToForeground) return
        runCatching {
            PushNotifications.ensureChannels(this)
            val placeholder = Notification.Builder(this, ChargeLiveIslandController.CHANNEL_LIVE_ISLAND)
                .setSmallIcon(R.drawable.ic_stat_kexiaomiao)
                .setContentTitle("充电实况")
                .setContentText("正在结束实况")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    ChargeLiveIslandController.LIVE_NOTIFICATION_ID,
                    placeholder,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(ChargeLiveIslandController.LIVE_NOTIFICATION_ID, placeholder)
            }
            promotedToForeground = true
        }
    }

    private fun refreshTick(forceBackendSync: Boolean) {
        if (destroyed) return
        handler.removeCallbacks(tickRunnable)
        val now = System.currentTimeMillis()
        val target = ChargeLiveIslandController.loadTarget(this)
        if (target == null || !NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            ensureMinimalForegroundBeforeStop()
            stopAndClear()
            return
        }

        val notification = ChargeLiveIslandController.buildLiveNotification(this, target, now)
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    ChargeLiveIslandController.LIVE_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(ChargeLiveIslandController.LIVE_NOTIFICATION_ID, notification)
            }
            promotedToForeground = true
            true
        }.getOrDefault(false)
        if (!started) {
            stopAndClear()
            return
        }

        val shouldSync = forceBackendSync || (now - target.lastSyncAtMs >= ChargeLiveIslandController.BACKEND_SYNC_INTERVAL_MS)
        if (shouldSync && !syncing) {
            syncing = true
            syncExecutor.execute {
                val keepRunning = try {
                    ChargeLiveIslandController.syncTargetFromBackend(applicationContext)
                } finally {
                    syncing = false
                }
                if (destroyed) return@execute
                handler.post {
                    if (destroyed) return@post
                    if (!keepRunning) {
                        stopAndClear()
                    } else {
                        val updated = ChargeLiveIslandController.loadTarget(this)
                        if (updated == null) {
                            stopAndClear()
                            return@post
                        }
                        if (NotificationManagerCompat.from(this).areNotificationsEnabled()) {
                            val next = ChargeLiveIslandController.buildLiveNotification(
                                this,
                                updated,
                                System.currentTimeMillis(),
                            )
                            runCatching {
                                NotificationManagerCompat.from(this)
                                    .notify(ChargeLiveIslandController.LIVE_NOTIFICATION_ID, next)
                            }
                        }
                    }
                }
            }
        }

        val delayMs = (60_000L - (now % 60_000L) + 250L).coerceIn(5_000L, 61_000L)
        handler.postDelayed(tickRunnable, delayMs)
    }

    private fun stopAndClear() {
        handler.removeCallbacksAndMessages(null)
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        runCatching {
            NotificationManagerCompat.from(this).cancel(ChargeLiveIslandController.LIVE_NOTIFICATION_ID)
        }
        stopSelf()
    }

    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        syncExecutor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_OR_UPDATE = "cn.edu.haust.campusassistant.CHARGE_LIVE_SVC_START"
        const val ACTION_REFRESH = "cn.edu.haust.campusassistant.CHARGE_LIVE_SVC_REFRESH"
        const val ACTION_STOP = "cn.edu.haust.campusassistant.CHARGE_LIVE_SVC_STOP"
    }
}
