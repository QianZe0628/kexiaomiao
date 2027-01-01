package cn.edu.haust.campusassistant.core.push

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import kotlin.math.roundToInt
import androidx.core.content.ContextCompat
import cn.edu.haust.campusassistant.LiveCourseActionReceiver
import cn.edu.haust.campusassistant.LiveCourseForegroundService
import cn.edu.haust.campusassistant.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import org.json.JSONArray
import org.json.JSONObject

data class LiveCourseStatus(
    val enabled: Boolean,
    val sessionCount: Int,
    val sessionsReadable: Boolean,
    val active: Boolean,
    val preview: Boolean,
    val promotedUpdatesAllowed: Boolean,
    val autoDnd: Boolean,
    val autoMuteMedia: Boolean,
    val quietWindowActive: Boolean,
    val dndAccessGranted: Boolean,
    val dndOn: Boolean,
    val bedtimeEnabled: Boolean,
    val bedtimeTrigger: Long,
    val lastPromotableCharacteristics: Boolean? = null,
)

enum class LivePreviewResult { FOREGROUND_REQUESTED, NOTIFICATION_FALLBACK, UNAVAILABLE }

@Singleton
internal class LiveCourseController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val alarms: PushAlarms,
    private val notifications: PushNotifications,
    private val quiet: CourseQuietController,
) {
    private val prefs = context.pushPreferences()

    private fun config(): LiveCourseConfig = quiet.readConfig(LiveCourseConfig(
        enabled = prefs.getBoolean(ENABLED, false),
        chipMode = prefs.getString(CHIP_MODE, "countdown") ?: "countdown",
        showActions = prefs.getBoolean(SHOW_ACTIONS, true),
        duringClass = prefs.getBoolean(DURING_CLASS, true),
        breakStatus = prefs.getBoolean(BREAK_STATUS, true),
    ))

    private fun storedSessions(): List<LiveCourseSession>? = prefs.jsonArray(SESSIONS)?.objects()
        ?.mapNotNull { it.toLiveCourseSession() }?.filterNot { it.preview }?.toList()

    private fun preview(now: Long): LiveCourseSession? {
        val raw = prefs.getString(PREVIEW, null) ?: return null
        val session = runCatching { JSONObject(raw).toLiveCourseSession() }.getOrNull()
        return session?.takeIf { it.preview && now < it.endAt }
    }

    private fun unmuted(sessions: List<LiveCourseSession>, now: Long): List<LiveCourseSession> {
        val muted = mutedKeys()
        return sessions.filterNot {
            val at = muted.optLong(it.muteKey)
            it.muteKey.isNotEmpty() && at > 0 && now - at < MUTE_DURATION_MS
        }
    }

    private fun mutedKeys(): JSONObject =
        runCatching { JSONObject(prefs.getString(MUTED_KEYS, null) ?: "{}") }.getOrElse { JSONObject() }

    fun saveConfig(
        editor: SharedPreferences.Editor,
        config: LiveCourseConfig,
        bedtime: BedtimeConfig,
        sessions: List<LiveCourseSession>,
    ) {
        val chipMode = config.chipMode.takeIf { it == "room" || it == "course" } ?: "countdown"
        val clean = sessions.take(80).mapNotNull(LiveCourseLogic::normalize).filterNot { it.preview }
        quiet.saveConfig(editor, config)
        editor.putBoolean(ENABLED, config.enabled)
            .putString(CHIP_MODE, chipMode)
            .putBoolean(SHOW_ACTIONS, config.showActions)
            .putBoolean(DURING_CLASS, config.duringClass)
            .putBoolean(BREAK_STATUS, config.breakStatus)
            .putBoolean(BEDTIME_ENABLED, bedtime.enabled)
            .putString(BEDTIME_TIME, wallClockTime(bedtime.time, "22:00"))
            .putString(SESSIONS, JSONArray(clean.map { it.toJson() }).toString())
    }

    fun clearConfig(editor: SharedPreferences.Editor) {
        quiet.saveConfig(editor, LiveCourseConfig())
        editor.putBoolean(ENABLED, false)
            .putBoolean(BEDTIME_ENABLED, false)
            .putString(SESSIONS, "[]")
            .remove(PREVIEW)
            .remove(MUTED_KEYS)
    }

    fun status(now: Long): LiveCourseStatus {
        val config = config()
        val stored = storedSessions()
        val sessions = unmuted(stored.orEmpty(), now)
        val active = LiveCourseLogic.activeSession(sessions, config, preview(now), now)
        val promoted = Build.VERSION.SDK_INT >= 36 &&
            context.getSystemService(NotificationManager::class.java)?.canPostPromotedNotifications() == true
        val lastPromotable = if (Build.VERSION.SDK_INT >= 36 && prefs.contains(LAST_PROMOTABLE)) {
            prefs.getBoolean(LAST_PROMOTABLE, false)
        } else {
            null
        }
        return LiveCourseStatus(
            enabled = config.enabled,
            sessionCount = if (config.enabled) stored.orEmpty().count { it.endAt > now } else 0,
            sessionsReadable = stored != null,
            active = active != null,
            preview = active?.preview == true,
            promotedUpdatesAllowed = promoted,
            autoDnd = config.autoDnd,
            autoMuteMedia = config.autoMuteMedia,
            quietWindowActive = LiveCourseLogic.inQuietWindow(sessions, config, now),
            dndAccessGranted = quiet.hasPolicyAccess(),
            dndOn = quiet.isDndOn(),
            bedtimeEnabled = prefs.getBoolean(BEDTIME_ENABLED, false),
            bedtimeTrigger = prefs.getLong(PushContract.BEDTIME_TRIGGER, 0),
            lastPromotableCharacteristics = lastPromotable,
        )
    }

    fun isLiveOrQuietEnabled(): Boolean {
        val config = config()
        return config.enabled || config.autoDnd || config.autoMuteMedia || prefs.contains(PREVIEW) ||
            quiet.ownsQuietState()
    }

    fun startPreview(): LivePreviewResult {
        notifications.ensureChannels()
        if (!notifications.canPost(PushContract.CHANNEL_COURSE)) return LivePreviewResult.UNAVAILABLE
        val now = System.currentTimeMillis()
        // 直接从进行中的两段课程 + 课间分段开始，便于立即在 Android 16 / HyperOS 验证原生 ProgressStyle 与实时胶囊
        val session = LiveCourseSession(
            name = "高等数学（实况预览）",
            room = "开元公教1-201",
            timeText = "08:00-09:40",
            remindAt = now - 60_000L,
            startAt = now - 30_000L,
            endAt = now + 150_000L,
            muteKey = "preview:$now",
            preview = true,
            segments = listOf(
                CourseSegment(now - 30_000L, now + 50_000L),
                CourseSegment(now + 70_000L, now + 150_000L),
            ),
        )
        prefs.edit().putString(PREVIEW, session.toJson().toString()).apply()
        return refresh()
    }

    fun muteSession(muteKey: String?) {
        if (muteKey.isNullOrEmpty()) return
        val now = System.currentTimeMillis()
        if (muteKey.startsWith("preview:")) {
            if (preview(now)?.muteKey == muteKey) prefs.edit().remove(PREVIEW).apply()
        } else {
            val muted = mutedKeys()
            val keys = muted.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (now - muted.optLong(key) >= MUTE_DURATION_MS) keys.remove()
            }
            muted.put(muteKey, now)
            prefs.edit().putString(MUTED_KEYS, muted.toString()).apply()
        }
        refresh()
    }

    fun toggleManualDnd() {
        quiet.toggleManualDnd()
        refresh()
    }

    fun sessionForService(now: Long): LiveCourseSession? {
        val config = config()
        val sessions = unmuted(storedSessions().orEmpty(), now)
        quiet.update(config, LiveCourseLogic.inQuietWindow(sessions, config, now))
        return LiveCourseLogic.activeSession(sessions, config, preview(now), now)
            ?.takeIf { notifications.canPost(PushContract.CHANNEL_COURSE) }
    }

    fun refresh(allowForegroundStart: Boolean = true): LivePreviewResult {
        notifications.ensureChannels()
        val now = System.currentTimeMillis()
        val config = config()
        val sessions = unmuted(storedSessions().orEmpty(), now)
        val preview = preview(now)
        if (preview == null && prefs.contains(PREVIEW)) prefs.edit().remove(PREVIEW).apply()
        val active = LiveCourseLogic.activeSession(sessions, config, preview, now)
        quiet.update(config, LiveCourseLogic.inQuietWindow(sessions, config, now))

        var fallbackAt = 0L
        val result = if (active != null && notifications.canPost(PushContract.CHANNEL_COURSE)) {
            val foregroundRequested = allowForegroundStart && runCatching {
                ContextCompat.startForegroundService(context, serviceIntent(PushContract.LIVE_START_OR_UPDATE))
            }.isSuccess
            if (foregroundRequested) {
                LivePreviewResult.FOREGROUND_REQUESTED
            } else {
                val posted = notifications.postBuilt(PushContract.LIVE_NOTIFICATION_ID, buildNotification(active, now))
                val delay = LiveCourseLogic.nextRefreshDelayMs(active, now)
                if (delay > 0) fallbackAt = now + maxOf(15_000, delay)
                if (posted) LivePreviewResult.NOTIFICATION_FALLBACK else LivePreviewResult.UNAVAILABLE
            }
        } else {
            runCatching { context.stopService(serviceIntent(PushContract.LIVE_STOP)) }
            notifications.cancel(PushContract.LIVE_NOTIFICATION_ID)
            LivePreviewResult.UNAVAILABLE
        }

        val boundary = actionIntent(PushContract.ACTION_LIVE_BOUNDARY)
        val next = LiveCourseLogic.nextBoundary(sessions, config, preview, now)
        val trigger = listOf(next, fallbackAt).filter { it > now }.minOrNull()
        if (trigger != null) {
            alarms.schedule(trigger, PushContract.BOUNDARY_ALARM_REQ, boundary, alarmClock = true)
        } else {
            alarms.cancel(PushContract.BOUNDARY_ALARM_REQ, boundary)
        }
        if (config.enabled || config.autoDnd || config.autoMuteMedia || quiet.ownsQuietState()) {
            alarms.schedule(now + 6 * 60 * MINUTE_MS, PushContract.RECOVERY_ALARM_REQ, boundary, alarmClock = false)
        } else {
            alarms.cancel(PushContract.RECOVERY_ALARM_REQ, boundary)
        }
        return result
    }

    fun scheduleBedtime(now: Long = System.currentTimeMillis()) {
        val intent = actionIntent(PushContract.ACTION_BEDTIME)
        if (!prefs.getBoolean(BEDTIME_ENABLED, false)) {
            alarms.cancel(PushContract.BEDTIME_ALARM_REQ, intent)
            prefs.edit().remove(PushContract.BEDTIME_TRIGGER).apply()
            return
        }
        val time = wallClockTime(prefs.getString(BEDTIME_TIME, "22:00").orEmpty(), "22:00")
        val trigger = nextDailyAlarm(now, time)
        prefs.edit().putLong(PushContract.BEDTIME_TRIGGER, trigger).apply()
        alarms.schedule(
            trigger, PushContract.BEDTIME_ALARM_REQ,
            intent.putExtra(PushContract.BEDTIME_TRIGGER, trigger), alarmClock = true,
        )
    }

    fun onBedtimeAlarm(trigger: Long) {
        val now = System.currentTimeMillis()
        if (!prefs.getBoolean(BEDTIME_ENABLED, false) || trigger <= 0 || trigger > now ||
            trigger != prefs.getLong(PushContract.BEDTIME_TRIGGER, 0)
        ) return
        scheduleBedtime(now)

        val day = Calendar.getInstance().apply {
            timeInMillis = trigger
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DATE, 1)
        }
        val tomorrow = day.timeInMillis
        if (now >= tomorrow) return
        day.add(Calendar.DATE, 1)
        val courses = storedSessions().orEmpty().filter { it.startAt >= tomorrow && it.startAt < day.timeInMillis }
        val first = courses.minByOrNull { it.startAt } ?: return
        val firstTime = SimpleDateFormat("HH:mm", Locale.ROOT).format(first.startAt)
        val room = first.room.takeIf { it.isNotEmpty() }?.let { "（$it）" }.orEmpty()
        notifications.post(
            PushContract.BEDTIME_NOTIFICATION_ID, PushContract.CHANNEL_DIGEST, "明日课程睡前提醒",
            "明日有 ${courses.size} 节课 · 首节 $firstTime ${first.name}$room，记得定闹钟", "schedule",
        )
    }

    fun buildNotification(session: LiveCourseSession, now: Long): Notification {
        val config = config()
        val phase = LiveCourseLogic.phaseAt(session, now)
        val interval = LiveCourseLogic.intervalAt(session, now)
        val beforeClass = phase == CoursePhase.BEFORE_CLASS
        val target = if (beforeClass) session.startAt else interval.endAt
        val minutes = (target - now).coerceAtLeast(1).let { (it - 1) / MINUTE_MS + 1 }
        val status = when (phase) {
            CoursePhase.BEFORE_CLASS -> "还有 $minutes 分钟上课"
            CoursePhase.BREAK -> "课间休息 · 还有 $minutes 分钟上课"
            else -> "上课中 · 还有 $minutes 分钟下课"
        }
        val chip = when {
            session.preview -> "${((target - now).coerceAtLeast(1) + 999) / 1_000}秒"
            beforeClass && config.chipMode == "room" && session.room.isNotEmpty() -> session.room.take(7)
            beforeClass && config.chipMode == "course" -> session.name.take(7)
            else -> "${minutes}分钟"
        }
        val subtitle = if (session.timeText.isEmpty()) status else "$status · ${session.timeText}"
        val expanded = if (session.room.isEmpty()) subtitle else "$subtitle\n教室：${session.room}"
        val mute = PendingIntent.getBroadcast(
            context, PushContract.LIVE_NOTIFICATION_ID + 10,
            actionIntent(PushContract.ACTION_LIVE_MUTE).putExtra(PushContract.EXTRA_MUTE_KEY, session.muteKey),
            PushAlarms.UPDATE_FLAGS,
        )
        val builder = Notification.Builder(context, PushContract.CHANNEL_COURSE)
            .setSmallIcon(R.drawable.ic_stat_kexiaomiao)
            .setLargeIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
            .setColor(0xFF5560F5.toInt())
            .setContentTitle(session.name)
            .setContentText(if (session.preview && beforeClass) "还有 $chip 上课 · ${session.timeText}" else subtitle)
            .setContentIntent(PushNotifications.launchPendingIntent(context, PushContract.LIVE_NOTIFICATION_ID, "schedule"))
            .setDeleteIntent(mute)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setUsesChronometer(false)
            .setCategory(if (beforeClass) Notification.CATEGORY_EVENT else Notification.CATEGORY_PROGRESS)

        val modern = Build.VERSION.SDK_INT >= 36
        val inBreak = phase == CoursePhase.BREAK
        val currentIntervalProgress = progressPercent(now, interval.startAt, interval.endAt)
        if (beforeClass) {
            builder.setStyle(Notification.BigTextStyle().bigText(
                if (session.preview) "还有 $chip 上课 · ${session.timeText}\n教室：${session.room}" else expanded,
            ))
            countdownTarget(session, now, Build.VERSION.SDK_INT)?.let {
                builder.setWhen(it)
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
            }
        } else if (modern) {
            if (session.room.isNotBlank()) builder.setSubText(session.room)
            builder.setColor(if (inBreak) COURSE_BREAK_COLOR else COURSE_CLASS_COLOR)
            builder.setStyle(buildCourseProgressStyle(context, session, now))
        } else {
            builder.setProgress(100, currentIntervalProgress, false)
            builder.setStyle(Notification.BigTextStyle().bigText(expanded))
        }

        if (config.showActions) addActions(builder, mute)
        val promotedAllowed = modern &&
            context.getSystemService(NotificationManager::class.java)?.canPostPromotedNotifications() == true
        if (modern) {
            builder.setShortCriticalText(chip)
            builder.extras.putBoolean("android.requestPromotedOngoing", true)
        }
        XiaomiFocusIslandHelper.attachFocusParams(
            ctx = context,
            builder = builder,
            business = "kexiaomiao_course",
            title = session.name,
            content = if (session.preview && beforeClass) "还有 $chip 上课" else subtitle,
            shortChip = chip,
            progress = if (beforeClass) progressPercent(now, session.remindAt, target) else currentIntervalProgress,
            accentColorHex = if (inBreak) "#34C759" else "#5560F5",
            promotedAllowed = promotedAllowed,
        )
        val built = builder.build()
        if (modern) {
            val promotable = runCatching { built.hasPromotableCharacteristics() }.getOrDefault(false)
            prefs.edit().putBoolean(LAST_PROMOTABLE, promotable).apply()
        }
        return built
    }

    private fun addActions(builder: Notification.Builder, mute: PendingIntent) {
        val icon = Icon.createWithResource(context, R.drawable.ic_stat_kexiaomiao)
        builder.addAction(Notification.Action.Builder(icon, "取消本次提醒", mute).build())
        val dnd: PendingIntent
        val label: String
        if (quiet.hasPolicyAccess()) {
            label = if (quiet.isDndOn()) "关闭勿扰" else "开启勿扰"
            dnd = PendingIntent.getBroadcast(
                context, PushContract.LIVE_NOTIFICATION_ID + 11, actionIntent(PushContract.ACTION_LIVE_TOGGLE_DND),
                PushAlarms.UPDATE_FLAGS,
            )
        } else {
            label = "授权勿扰"
            dnd = PendingIntent.getActivity(
                context, PushContract.LIVE_NOTIFICATION_ID + 12,
                Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PushAlarms.UPDATE_FLAGS,
            )
        }
        builder.addAction(Notification.Action.Builder(icon, label, dnd).build())
    }

    private fun serviceIntent(action: String) = Intent(context, LiveCourseForegroundService::class.java).setAction(action)

    private fun actionIntent(action: String) = Intent(context, LiveCourseActionReceiver::class.java).setAction(action)

    private companion object {
        const val ENABLED = "live_enabled"
        const val CHIP_MODE = "live_chip_mode"
        const val SHOW_ACTIONS = "live_show_actions"
        const val DURING_CLASS = "live_during_class"
        const val BREAK_STATUS = "live_break_status"
        const val SESSIONS = "live_sessions_json"
        const val MUTED_KEYS = "live_muted_keys_json"
        const val PREVIEW = "live_preview_session_json"
        const val BEDTIME_ENABLED = "bedtime_enabled"
        const val BEDTIME_TIME = "bedtime_time"
        const val LAST_PROMOTABLE = "live_last_promotable_characteristics"
    }
}


private val COURSE_CLASS_COLOR = 0xFF5560F5.toInt()
private val COURSE_BREAK_COLOR = 0xFF34C759.toInt()

internal data class CourseProgressSegment(val length: Int, val color: Int)
internal data class CourseProgressPoint(val position: Int, val color: Int)
internal data class CourseProgressTimeline(
    val progress: Int,
    val segments: List<CourseProgressSegment>,
    val points: List<CourseProgressPoint>,
)

private fun progressPercent(at: Long, start: Long, end: Long): Int {
    val duration = end - start
    if (duration <= 0L) return 0
    return ((at - start).coerceIn(0L, duration) * 100.0 / duration).roundToInt()
}

internal fun courseProgressTimeline(session: LiveCourseSession, now: Long): CourseProgressTimeline {
    val points = mutableListOf<CourseProgressPoint>()
    val segments = mutableListOf<CourseProgressSegment>()
    var cursor = 0
    fun append(end: Int, color: Int) {
        if (end <= cursor) return
        segments += CourseProgressSegment(end - cursor, color)
        if (end < 100) points += CourseProgressPoint(end, color)
        cursor = end
    }

    val normalized = LiveCourseLogic.normalize(session)
    for (part in normalized?.segments.orEmpty()) {
        append(progressPercent(part.startAt, session.startAt, session.endAt), COURSE_BREAK_COLOR)
        append(progressPercent(part.endAt, session.startAt, session.endAt), COURSE_CLASS_COLOR)
    }
    append(100, COURSE_CLASS_COLOR)
    return CourseProgressTimeline(progressPercent(now, session.startAt, session.endAt), segments, points)
}

@RequiresApi(36)
internal fun buildCourseProgressStyle(context: Context, session: LiveCourseSession, now: Long): Notification.ProgressStyle {
    val timeline = courseProgressTimeline(session, now)
    return Notification.ProgressStyle()
        .setProgressSegments(timeline.segments.map { Notification.ProgressStyle.Segment(it.length).setColor(it.color) })
        .setProgressPoints(timeline.points.map { Notification.ProgressStyle.Point(it.position).setColor(it.color) })
        .setStyledByProgress(true)
        .setProgressTrackerIcon(Icon.createWithResource(context, R.drawable.ic_live_dot))
        .setProgress(timeline.progress)
}

internal fun countdownTarget(session: LiveCourseSession, now: Long, sdk: Int): Long? =
    session.startAt.takeIf { sdk >= 36 && !session.preview && now < it }
