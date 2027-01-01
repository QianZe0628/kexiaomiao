package cn.edu.haust.campusassistant.feature.chargers

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import cn.edu.haust.campusassistant.ChargeLiveActionReceiver
import cn.edu.haust.campusassistant.ChargeLiveIslandService
import cn.edu.haust.campusassistant.MainActivity
import cn.edu.haust.campusassistant.R
import cn.edu.haust.campusassistant.core.push.PushAlarms
import cn.edu.haust.campusassistant.core.push.PushContract
import cn.edu.haust.campusassistant.core.push.PushNotifications
import cn.edu.haust.campusassistant.core.push.XiaomiFocusIslandHelper
import cn.edu.haust.campusassistant.data.ChargerRepository
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * 充电灵动岛 / 超级岛实况控制器：
 * - Android 16 (API 36+) 使用 Notification.ProgressStyle + setRequestPromotedOngoing(true) + setShortCriticalText
 * - HyperOS 2/3 设备自动附加焦点通知/超级岛 param_v2；其他设备降级为高可见度常驻进度通知
 * - 仅传匿名设备凭证至 https://charge.qianze.top/api/v1，禁止重定向、不携带校园 Cookie
 * - 遵守插口原号（不补零、不 +1）与 12 小时封顶进度规范
 */
object ChargeLiveIslandController {
    private const val TAG = "ChargeLiveIsland"
    const val CHANNEL_LIVE_ISLAND = PushContract.CHANNEL_CHARGE_LIVE
    const val LIVE_NOTIFICATION_ID = 2_100_000_001
    const val DONE_ALERT_NOTIFICATION_ID = 2_100_000_002

    const val ACTION_STOP_LIVE = "cn.edu.haust.campusassistant.CHARGE_LIVE_STOP"
    const val ACTION_REFRESH_LIVE = "cn.edu.haust.campusassistant.CHARGE_LIVE_REFRESH"

    private const val STAGE3_PREFS = "charge_stage3_prefs"
    private const val DEVICE_PREFS = "kexiaomiao_charge_device"
    private const val KEY_LIVE_TARGET = "live_target_json"
    private const val KEY_LIVE_GENERATION = "live_target_gen"
    private const val CAP_MINUTES = 720
    internal const val MAX_WATCH_DURATION_MS = 24L * 60L * 60L * 1000L
    internal const val BACKEND_SYNC_INTERVAL_MS = 5L * 60L * 1000L

    private const val API_BASE = "https://charge.qianze.top/api/v1"
    private const val TRUSTED_HOST = "charge.qianze.top"

    data class LiveTarget(
        val provider: String,
        val stationName: String,
        val displayName: String,
        val stationId: String,
        val connectorId: String,
        val status: String,
        val baseElapsedMinutes: Int = -1,
        val anchorAtMs: Long = System.currentTimeMillis(),
        val startedWatchAtMs: Long = System.currentTimeMillis(),
        val powerW: Int = -1,
        val lastSyncAtMs: Long = 0L,
    ) {
        val isValid: Boolean get() = provider.isNotBlank() && stationId.isNotBlank() && connectorId.isNotBlank()

        internal fun isActiveAt(nowMs: Long): Boolean = nowMs - startedWatchAtMs <= MAX_WATCH_DURATION_MS

        fun computeElapsedMinutes(nowMs: Long): Int {
            if (status != "CHARGING" || baseElapsedMinutes < 0) return -1
            val deltaMin = ((nowMs - anchorAtMs) / 60_000L).coerceAtLeast(0L)
            return (baseElapsedMinutes.toLong() + deltaMin).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }

        fun toJson(): JSONObject = JSONObject()
            .put("provider", provider)
            .put("stationName", stationName)
            .put("displayName", displayName)
            .put("stationId", stationId)
            .put("connectorId", connectorId)
            .put("status", status)
            .put("baseElapsedMinutes", baseElapsedMinutes)
            .put("anchorAtMs", anchorAtMs)
            .put("startedWatchAtMs", startedWatchAtMs)
            .put("powerW", powerW)
            .put("lastSyncAtMs", lastSyncAtMs)

        companion object {
            fun fromJson(raw: String?): LiveTarget? {
                if (raw.isNullOrBlank()) return null
                return runCatching {
                    val o = JSONObject(raw)
                    val stationName = o.optString("stationName", "").trim()
                    val displayName = o.optString("displayName", "").trim().ifEmpty { stationName }
                    LiveTarget(
                        provider = o.optString("provider", "").trim(),
                        stationName = stationName,
                        displayName = displayName,
                        stationId = o.optString("stationId", "").trim(),
                        connectorId = o.optString("connectorId", "").trim(),
                        status = o.optString("status", "CHARGING").trim().uppercase(Locale.ROOT).ifEmpty { "CHARGING" },
                        baseElapsedMinutes = o.optInt("baseElapsedMinutes", -1),
                        anchorAtMs = o.optLong("anchorAtMs", System.currentTimeMillis()),
                        startedWatchAtMs = o.optLong("startedWatchAtMs", System.currentTimeMillis()),
                        powerW = o.optInt("powerW", -1),
                        lastSyncAtMs = o.optLong("lastSyncAtMs", 0L),
                    ).takeIf { it.isValid }
                }.getOrNull()
            }
        }
    }

    private val _activeTarget = MutableStateFlow<LiveTarget?>(null)
    val activeTarget = _activeTarget.asStateFlow()

    private fun stagePrefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(STAGE3_PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun loadTarget(ctx: Context): LiveTarget? =
        loadTarget(ctx, System.currentTimeMillis(), readOnly = false)

    @Synchronized
    internal fun loadTarget(ctx: Context, nowMs: Long, readOnly: Boolean): LiveTarget? {
        val target = LiveTarget.fromJson(stagePrefs(ctx).getString(KEY_LIVE_TARGET, null))
        val active = target?.takeIf { it.isActiveAt(nowMs) }
        if (!readOnly) {
            if (target != null && active == null) clearTarget(ctx) else _activeTarget.value = active
        }
        return active
    }

    @Synchronized
    fun saveTarget(ctx: Context, target: LiveTarget?) {
        val p = stagePrefs(ctx)
        val nextGen = p.getLong(KEY_LIVE_GENERATION, 0L) + 1L
        if (target == null || !target.isValid) {
            p.edit().remove(KEY_LIVE_TARGET).putLong(KEY_LIVE_GENERATION, nextGen).apply()
            _activeTarget.value = null
        } else {
            p.edit().putString(KEY_LIVE_TARGET, target.toJson().toString())
                .putLong(KEY_LIVE_GENERATION, nextGen).apply()
            _activeTarget.value = target
        }
    }

    @Synchronized
    private fun saveTargetIfGenerationMatches(ctx: Context, expectedGen: Long, updated: LiveTarget): Boolean {
        val p = stagePrefs(ctx)
        if (p.getLong(KEY_LIVE_GENERATION, 0L) != expectedGen) return false
        if (!p.contains(KEY_LIVE_TARGET)) return false
        p.edit().putString(KEY_LIVE_TARGET, updated.toJson().toString()).apply()
        _activeTarget.value = updated
        return true
    }

    @Synchronized
    fun clearTarget(ctx: Context) {
        val p = stagePrefs(ctx)
        val nextGen = p.getLong(KEY_LIVE_GENERATION, 0L) + 1L
        p.edit().remove(KEY_LIVE_TARGET).putLong(KEY_LIVE_GENERATION, nextGen).apply()
        _activeTarget.value = null
    }

    @Synchronized
    internal fun completeIfCurrent(ctx: Context, expectedGeneration: Long): Boolean {
        val prefs = stagePrefs(ctx)
        if (prefs.getLong(KEY_LIVE_GENERATION, 0L) != expectedGeneration || !prefs.contains(KEY_LIVE_TARGET)) return false
        clearTarget(ctx)
        return true
    }

    @Synchronized
    fun startOrUpdate(ctx: Context, target: LiveTarget): Boolean {
        if (!target.isValid || !NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return false
        PushNotifications.ensureChannels(ctx)
        val previous = loadTarget(ctx)
        saveTarget(ctx, target)
        val svc = Intent(ctx, ChargeLiveIslandService::class.java)
            .setAction(ChargeLiveIslandService.ACTION_START_OR_UPDATE)
        return runCatching {
            ContextCompat.startForegroundService(ctx, svc)
            true
        }.onFailure {
            saveTarget(ctx, previous)
            Log.w(TAG, "startForegroundService failed: ${it.javaClass.simpleName}")
        }.getOrDefault(false)
    }

    fun stop(ctx: Context) {
        clearTarget(ctx)
        runCatching { ctx.stopService(Intent(ctx, ChargeLiveIslandService::class.java)) }
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(LIVE_NOTIFICATION_ID) }
    }

    /**
     * 后台线程同步 /api/v1/site；插口由充电变为可用时发送空闲提醒并自动退出实况。
     */
    fun syncTargetFromBackend(ctx: Context): Boolean {
        val genBefore = stagePrefs(ctx).getLong(KEY_LIVE_GENERATION, 0L)
        val current = loadTarget(ctx) ?: return false
        if (current.stationName.isEmpty()) return true
        if (ChargerRepository.isStoredDeviceRevoked(ctx)) {
            clearTarget(ctx)
            return false
        }
        val token = ChargerRepository.readStoredDeviceToken(ctx).orEmpty()
        if (token.isBlank()) return true

        return runCatching {
            val url = "$API_BASE/site?name=${URLEncoder.encode(current.stationName, StandardCharsets.UTF_8.name())}" +
                "&provider=${URLEncoder.encode(current.provider, StandardCharsets.UTF_8.name())}&poll=1"
            val (status, body) = requestGet(url, token)
            if (status == 401 || status == 403) {
                val code = runCatching { JSONObject(body).optString("code", "") }.getOrDefault("")
                if (code == "DEVICE_REVOKED") {
                    ChargerRepository.markStoredDeviceRevoked(ctx)
                    clearTarget(ctx)
                    return@runCatching false
                }
                return@runCatching true
            }
            if (status !in 200..299 || body.isBlank()) return@runCatching true

            val devices = JSONObject(body).optJSONArray("devices") ?: return@runCatching true
            val now = System.currentTimeMillis()
            for (i in 0 until devices.length()) {
                val dev = devices.optJSONObject(i) ?: continue
                if (dev.optString("stationId", "").trim() != current.stationId) continue
                val conns = dev.optJSONArray("connectors") ?: continue
                for (j in 0 until conns.length()) {
                    val c = conns.optJSONObject(j) ?: continue
                    if (c.optString("connectorId", "").trim() != current.connectorId) continue
                    val nextStatus = c.optString("status", current.status).trim().uppercase(Locale.ROOT)
                    if (current.status == "CHARGING" && nextStatus == "AVAILABLE") {
                        if (!completeIfCurrent(ctx, genBefore)) return@runCatching loadTarget(ctx) != null
                        val doneTitle = "${current.displayName} · ${current.connectorId} 号口已空闲"
                        val doneBody = "设备 ${current.stationId} 的 ${current.connectorId} 号口已结束充电并变为可用。"
                        postIdleAlert(ctx, DONE_ALERT_NOTIFICATION_ID, doneTitle, doneBody)
                        return@runCatching false
                    }
                    val nextElapsed = if (c.isNull("elapsedMinutes")) current.computeElapsedMinutes(now) else c.optInt("elapsedMinutes", -1)
                    val nextPower = if (c.isNull("power")) current.powerW else c.optDouble("power", -1.0).roundToInt()
                    val updated = current.copy(
                        status = nextStatus,
                        baseElapsedMinutes = nextElapsed,
                        anchorAtMs = now,
                        powerW = nextPower,
                        lastSyncAtMs = now,
                    )
                    return@runCatching saveTargetIfGenerationMatches(ctx, genBefore, updated) || loadTarget(ctx) != null
                }
            }
            true
        }.getOrDefault(true)
    }

    @JvmStatic
    fun canPostPromotedNotifications(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= 36 && ctx.getSystemService(NotificationManager::class.java)?.canPostPromotedNotifications() == true

    internal data class ChargeProgressSpec(val progress: Int, val color: Int, val subtitle: String)

    internal fun progressSpec(target: LiveTarget, nowMs: Long): ChargeProgressSpec {
        val elapsed = target.computeElapsedMinutes(nowMs)
        val progress = when (target.status) {
            "CHARGING" -> (elapsed.coerceIn(0, CAP_MINUTES) * 100f / CAP_MINUTES).roundToInt()
            "AVAILABLE" -> 100
            else -> 12
        }
        val color = when (target.status) {
            "CHARGING" -> 0xFFFF9500.toInt()
            "AVAILABLE" -> 0xFF34C759.toInt()
            else -> 0xFF8E8E93.toInt()
        }
        val subtitle = if (target.status == "CHARGING" && target.powerW >= 0) "实时功率 ${target.powerW} W"
            else "设备 ${target.stationId}"
        return ChargeProgressSpec(progress, color, subtitle)
    }

    internal val progressMilestones = listOf(33, 67)

    @RequiresApi(36)
    private fun buildProgressStyle(ctx: Context, spec: ChargeProgressSpec): Notification.ProgressStyle =
        Notification.ProgressStyle()
            .setProgressTrackerIcon(Icon.createWithResource(ctx, R.drawable.ic_live_dot))
            .setProgressSegments((listOf(0) + progressMilestones + 100).zipWithNext { start, end ->
                Notification.ProgressStyle.Segment(end - start).setColor(spec.color)
            })
            .setProgressPoints(progressMilestones.map { Notification.ProgressStyle.Point(it).setColor(spec.color) })
            .setStyledByProgress(true)
            .setProgress(spec.progress)

    fun buildLiveNotification(ctx: Context, target: LiveTarget, nowMs: Long): Notification {
        PushNotifications.ensureChannels(ctx)

        val title = "${target.displayName} · ${target.connectorId} 号口"
        val elapsed = target.computeElapsedMinutes(nowMs)
        val charging = target.status == "CHARGING"
        val progress = progressSpec(target, nowMs)
        val subtitle: String
        val shortChip: String

        if (charging) {
            if (elapsed >= 0) {
                if (elapsed > CAP_MINUTES) {
                    subtitle = "已充 ${durationText(elapsed)}（已超过 12 小时）"
                    shortChip = "超12h"
                } else {
                    val remain = (CAP_MINUTES - elapsed).coerceAtLeast(0)
                    subtitle = "已充 ${durationText(elapsed)} · 预计最多剩 ${durationText(remain)}"
                    shortChip = compactChip(elapsed)
                }
            } else {
                subtitle = "正在充电 · 预计最多充 12 小时"
                shortChip = "充电中"
            }
        } else {
            subtitle = "${statusLabel(target.status)} · 设备 ${target.stationId} · 实况盯口中"
            shortChip = statusChip(target.status)
        }

        val expanded = buildString {
            append(subtitle)
            append("\n设备 ").append(target.stationId)
            if (target.powerW >= 0) append(" · 实时功率 ").append(target.powerW).append(" W")
        }

        val launch = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(PushContract.EXTRA_ROUTE, "chargers")
        }
        val contentIntent = PendingIntent.getActivity(ctx, LIVE_NOTIFICATION_ID, launch, PushAlarms.UPDATE_FLAGS)
        val stopPi = PendingIntent.getBroadcast(
            ctx,
            LIVE_NOTIFICATION_ID + 1,
            Intent(ctx, ChargeLiveActionReceiver::class.java).setAction(ACTION_STOP_LIVE),
            PushAlarms.UPDATE_FLAGS,
        )
        val refreshPi = PendingIntent.getBroadcast(
            ctx,
            LIVE_NOTIFICATION_ID + 2,
            Intent(ctx, ChargeLiveActionReceiver::class.java).setAction(ACTION_REFRESH_LIVE),
            PushAlarms.UPDATE_FLAGS,
        )

        val builder = Notification.Builder(ctx, CHANNEL_LIVE_ISLAND)
            .setSmallIcon(R.drawable.ic_stat_kexiaomiao)
            .setLargeIcon(Icon.createWithResource(ctx, R.mipmap.ic_launcher))
            .setColor(progress.color)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(contentIntent)
            .setDeleteIntent(stopPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setUsesChronometer(false)
            .setCategory(Notification.CATEGORY_PROGRESS)

        if (Build.VERSION.SDK_INT >= 36) {
            builder.setStyle(buildProgressStyle(ctx, progress)).setSubText(progress.subtitle)
        } else {
            builder.setProgress(100, progress.progress, false)
            builder.setStyle(Notification.BigTextStyle().bigText(expanded))
        }

        val actionIcon = Icon.createWithResource(ctx, R.drawable.ic_stat_kexiaomiao)
        builder.addAction(Notification.Action.Builder(actionIcon, "立即刷新", refreshPi).build())
        builder.addAction(Notification.Action.Builder(actionIcon, "关闭实况", stopPi).build())

        val promotedAllowed = canPostPromotedNotifications(ctx)
        if (Build.VERSION.SDK_INT >= 36) {
            builder.setShortCriticalText(shortChip)
            builder.extras.putBoolean("android.requestPromotedOngoing", true)
        }

        XiaomiFocusIslandHelper.attachFocusParams(
            ctx = ctx,
            builder = builder,
            business = "kexiaomiao_charge",
            title = title,
            content = subtitle,
            shortChip = shortChip,
            progress = progress.progress,
            accentColorHex = when (target.status) {
                "CHARGING" -> "#FF9500"
                "AVAILABLE" -> "#34C759"
                else -> "#8E8E93"
            },
            promotedAllowed = promotedAllowed,
        )
        return builder.build()
    }

    fun postIdleAlert(ctx: Context, notificationId: Int, title: String, body: String): Boolean {
        PushNotifications.ensureChannels(ctx)
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return false
        val notif = NotificationCompat.Builder(ctx, PushContract.CHANNEL_CHARGERS)
            .setSmallIcon(R.drawable.ic_stat_kexiaomiao)
            .setLargeIcon(BitmapFactory.decodeResource(ctx.resources, R.mipmap.ic_launcher))
            .setColor(0xFF34C759.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(PushNotifications.launchPendingIntent(ctx, notificationId, "chargers"))
            .build()
        return runCatching {
            nm.notify(notificationId, notif)
            true
        }.getOrDefault(false)
    }

    private fun requestGet(urlString: String, bearerToken: String): Pair<Int, String> {
        val url = URL(urlString)
        if (!url.protocol.equals("https", ignoreCase = true) || !url.host.equals(TRUSTED_HOST, ignoreCase = true)) {
            throw SecurityException("Untrusted charge host")
        }
        val conn = url.openConnection() as HttpsURLConnection
        return try {
            conn.requestMethod = "GET"
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 8_000
            conn.readTimeout = 10_000
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Authorization", "Bearer $bearerToken")
            conn.setRequestProperty("User-Agent", "KeXiaoMiao/1.0.0 (Android)")
            conn.setRequestProperty("X-Client-Source", "kexiaomiao-android")
            conn.setRequestProperty("X-Poll", "1")
            val status = conn.responseCode
            val stream = if (status >= 400) conn.errorStream else conn.inputStream
            val body = stream?.use { s ->
                BufferedReader(InputStreamReader(s, StandardCharsets.UTF_8)).readText()
            }.orEmpty()
            status to body
        } finally {
            conn.disconnect()
        }
    }

    private fun durationText(minutes: Int): String {
        val m = minutes.coerceAtLeast(0)
        if (m < 60) return "${m} 分钟"
        val h = m / 60
        val rest = m % 60
        return if (rest == 0) "${h} 小时" else "${h} 小时 ${rest} 分钟"
    }

    private fun compactChip(minutes: Int): String {
        val m = minutes.coerceAtLeast(0)
        if (m < 60) return "充${m}分"
        val h = m / 60
        val rest = m % 60
        if (rest == 0) return "充${h}h"
        val text = "充${h}h${rest}m"
        return if (text.length <= 7) text else "充${h}h+"
    }

    private fun statusLabel(status: String): String = when (status) {
        "AVAILABLE" -> "空闲可用"
        "FAULT" -> "故障"
        "OFFLINE" -> "离线"
        else -> "状态未知"
    }

    private fun statusChip(status: String): String = when (status) {
        "AVAILABLE" -> "已空闲"
        "FAULT" -> "故障"
        "OFFLINE" -> "离线"
        else -> "盯口中"
    }
}
