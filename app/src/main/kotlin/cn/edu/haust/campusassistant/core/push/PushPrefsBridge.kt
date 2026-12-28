package cn.edu.haust.campusassistant.core.push

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.util.Locale

/**
 * 统一「推送与提醒」设置与底层原生引擎（NativePushManager / CourseQuietController /
 * DailyNoticeDigestController / 低电费预警）的单一数据源，全部存放在 haust_native_push_v1。
 *
 * 严格遵循 v0.4.3 安全默认：总开关、自动勿扰、明日晚报、午间汇总、考试提醒、学习通提醒、低电费均默认关闭，按需开启。
 */
object PushPrefsBridge {
    const val KEY_MASTER_ENABLED = "push_master_enabled"
    const val KEY_AUTO_DND = "live_auto_dnd"
    const val KEY_AUTO_MUTE_MEDIA = "live_auto_mute_media"
    const val KEY_SOUND_MODE = "live_sound_mode"
    const val KEY_BEDTIME_ENABLED = "bedtime_enabled"
    const val KEY_BEDTIME_TIME = "bedtime_time"
    const val KEY_NOTICE_DIGEST_ENABLED = "notice_digest_enabled"
    const val KEY_NOTICE_DIGEST_TIME = "notice_digest_time"
    const val KEY_EXAM_COUNTDOWN = "exam_countdown_enabled"
    const val KEY_CHAOXING_HOMEWORK = "chaoxing_homework_enabled"
    const val KEY_LOW_POWER_ENABLED = "low_power_alert_enabled"
    const val KEY_LOW_POWER_THRESHOLD_KWH = "low_power_threshold_kwh"

    private const val POWER_COOLDOWN_PREFIX = "power_alert_last_"
    private const val POWER_COOLDOWN_MS = 24L * 60L * 60L * 1000L
    const val DEFAULT_LOW_POWER_KWH = 15

    fun prefs(context: Context): SharedPreferences = context.pushPreferences()

    fun isMasterEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_MASTER_ENABLED, false)

    fun isExamCountdownEnabled(prefs: SharedPreferences): Boolean =
        isMasterEnabled(prefs) && prefs.getBoolean(KEY_EXAM_COUNTDOWN, false)

    fun isLowPowerEnabled(prefs: SharedPreferences): Boolean =
        isMasterEnabled(prefs) && prefs.getBoolean(KEY_LOW_POWER_ENABLED, false)

    fun lowPowerThresholdKwh(prefs: SharedPreferences): Int =
        prefs.getInt(KEY_LOW_POWER_THRESHOLD_KWH, DEFAULT_LOW_POWER_KWH).coerceIn(5, 50)

    /**
     * 电费刷新成功后检查低电量预警：仅在用户开启总开关+低电费预警且剩余电量 <= 阈值时触发，
     * 同一电表 24 小时冷却一次，避免重复打扰。
     */
    fun maybeNotifyLowElectricity(
        context: Context,
        meterKey: String,
        meterLabel: String,
        roomLabel: String,
        remainKwh: Double?,
    ) {
        if (remainKwh == null || !remainKwh.isFinite() || remainKwh < 0.0) return
        val appContext = context.applicationContext
        val p = prefs(appContext)
        if (!isLowPowerEnabled(p)) return
        val threshold = lowPowerThresholdKwh(p).toDouble()
        if (remainKwh > threshold) return
        val now = System.currentTimeMillis()
        val lastKey = "$POWER_COOLDOWN_PREFIX$meterKey"
        val lastSent = p.getLong(lastKey, 0L)
        if (lastSent > 0L && now - lastSent < POWER_COOLDOWN_MS) return

        val notifications = PushNotifications(appContext)
        notifications.ensureChannels()
        if (!notifications.canPost(PushContract.CHANNEL_POWER)) return

        val formatted = String.format(Locale.SIMPLIFIED_CHINESE, "%.1f", remainKwh)
        val roomPart = roomLabel.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
        val title = "${meterLabel}电量偏低：$formatted 度"
        val body = "${meterLabel}${roomPart}当前剩余 $formatted 度，低于 ${threshold.toInt()} 度预警线，建议及时充值。"
        val id = if (meterKey == "aircon") 20260971 else 20260972
        if (notifications.post(id, PushContract.CHANNEL_POWER, title, body, "home")) {
            p.edit { putLong(lastKey, now) }
        }
    }

    /** 登出/切号时清除低电费冷却标记，防止残留上一账号状态。 */
    fun clearPowerCooldown(context: Context) {
        prefs(context.applicationContext).edit {
            remove("${POWER_COOLDOWN_PREFIX}aircon")
            remove("${POWER_COOLDOWN_PREFIX}dorm")
        }
    }
}
