package cn.edu.haust.campusassistant.core.push

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import cn.edu.haust.campusassistant.NativePushReceiver
import cn.edu.haust.campusassistant.core.shortcuts.AppShortcutsManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class PushReminder(
    val id: Int,
    val triggerAt: Long,
    val channel: String,
    val title: String,
    val body: String = "",
    val route: String = "home",
)

data class NativePushStatus(
    val notificationsEnabled: Boolean,
    val notificationPermissionGranted: Boolean,
    val exactAlarmsAllowed: Boolean,
    val ignoringBatteryOptimizations: Boolean,
    val hideFromRecents: Boolean,
    val scheduledReminderCount: Int,
    val schedulesReadable: Boolean,
    val live: LiveCourseStatus,
    val digestEnabled: Boolean,
    val digestTime: String,
    val lastDigest: NoticeDigestResult?,
)

data class DelayedAlarmTest(val delivery: AlarmDelivery, val triggerAt: Long)

enum class PushSettings { NOTIFICATIONS, BATTERY, EXACT_ALARM, DND, PROMOTED_NOTIFICATIONS }

/** Native entry point for reminder scheduling and the system broadcast callbacks. */
@Singleton
@MainThread
class NativePushManager @Inject internal constructor(
    @ApplicationContext private val context: Context,
    private val alarms: PushAlarms,
    private val notifications: PushNotifications,
    private val live: LiveCourseController,
    private val digest: DailyNoticeDigestController,
) {
    private val prefs = context.pushPreferences()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val updates = MutableStateFlow(0L)
    private val routes = MutableStateFlow<String?>(null)
    val changes = updates.asStateFlow()
    val pendingRoute = routes.asStateFlow()

    private var recovered = false
    private var screenReceiverRegistered = false
    private var lastScreenHealMs = -3_000L
    private var digestJob: Job? = null
    val hideFromRecents: Boolean get() = prefs.getBoolean(PushContract.HIDE_FROM_RECENTS, false)

    fun status(): NativePushStatus {
        val now = System.currentTimeMillis()
        val reminders = storedReminders()
        return NativePushStatus(
            notificationsEnabled = notifications.enabled(),
            notificationPermissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            exactAlarmsAllowed = alarms.canUseExactAlarms(),
            ignoringBatteryOptimizations = ignoresBatteryOptimizations(),
            hideFromRecents = hideFromRecents,
            scheduledReminderCount = reminders.orEmpty().count { it.isValid() && it.triggerAt > now },
            schedulesReadable = reminders != null,
            live = live.status(now),
            digestEnabled = digest.enabled,
            digestTime = digest.time,
            lastDigest = digest.lastResult,
        )
    }

    fun setHideFromRecents(enabled: Boolean) {
        prefs.edit().putBoolean(PushContract.HIDE_FROM_RECENTS, enabled).apply()
        stateChanged()
    }

    fun syncSchedules(
        reminders: List<PushReminder>,
        liveConfig: LiveCourseConfig,
        sessions: List<LiveCourseSession>,
        bedtimeConfig: BedtimeConfig,
        noticeDigestConfig: NoticeDigestConfig,
    ) {
        notifications.ensureChannels()
        val now = System.currentTimeMillis()
        val old = storedReminders().orEmpty()
        val clean = reminders.take(120).map { reminder ->
            reminder.copy(
                title = reminder.title.trim(), body = reminder.body.trim(), route = reminder.route.trim(),
                channel = PushNotifications.sanitizeChannel(reminder.channel),
            )
        }.filter { it.isValid() && it.triggerAt > now + 5_000 }.associateBy { it.id }
        prefs.edit().also { editor ->
            editor.putString(PushContract.SCHEDULES, JSONArray(clean.values.map { it.toJson() }).toString())
            live.saveConfig(editor, liveConfig, bedtimeConfig, sessions)
            digest.saveConfig(editor, noticeDigestConfig)
        }.apply()
        old.filter { it.id > 0 && it.id !in clean }.forEach { cancelAlarm(it.id) }
        clean.values.forEach { scheduleAlarm(it) }
        live.refresh()
        live.scheduleBedtime()
        digest.configChanged()
        stateChanged()
    }

    fun cancelAll(clearDelivered: Boolean = true) {
        val reminders = storedReminders().orEmpty()
        prefs.edit().also { editor ->
            editor.putString(PushContract.SCHEDULES, "[]")
            live.clearConfig(editor)
            digest.clearConfig(editor)
        }.apply()
        reminders.filter { it.id > 0 }.forEach { cancelAlarm(it.id) }
        cancelAlarm(PushContract.TEST_NOTIFICATION_ID)
        live.refresh()
        live.scheduleBedtime()
        digest.configChanged()
        if (clearDelivered) notifications.cancelAll()
        stateChanged()
    }

    fun notifyNow(reminder: PushReminder): Boolean =
        notifications.post(reminder.id, reminder.channel, reminder.title.trim(), reminder.body.trim(), reminder.route)

    fun scheduleDelayedTest(): DelayedAlarmTest {
        notifications.ensureChannels()
        val trigger = System.currentTimeMillis() + 10_000
        if (!notifications.canPost(PushContract.CHANNEL_COURSE)) return DelayedAlarmTest(AlarmDelivery.UNAVAILABLE, 0)
        val delivery = scheduleAlarm(PushReminder(
            PushContract.TEST_NOTIFICATION_ID, trigger, PushContract.CHANNEL_COURSE,
            "科小喵定时闹钟测试", "10 秒定时测试已送达。", "schedule",
        ))
        return DelayedAlarmTest(delivery, if (delivery == AlarmDelivery.UNAVAILABLE) 0 else trigger)
    }

    fun startLivePreview(): LivePreviewResult = live.startPreview().also { stateChanged() }

    suspend fun previewNoticeDigest(): NoticeDigestResult? = withContext(Dispatchers.Main.immediate) {
        digest.run(manual = true)
    }

    fun captureNotificationRoute(intent: Intent) {
        val route = intent.getStringExtra(PushContract.EXTRA_ROUTE)?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (intent.action == Intent.ACTION_VIEW) AppShortcutsManager.reportUsed(context, route)
        intent.removeExtra(PushContract.EXTRA_ROUTE)
        routes.value = route
    }

    fun consumePendingRoute(): String? = routes.value.also { routes.value = null }

    fun openSettings(destination: PushSettings): Boolean {
        val appUri = Uri.fromParts("package", context.packageName, null)
        val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri)
        val candidates = when (destination) {
            PushSettings.NOTIFICATIONS, PushSettings.PROMOTED_NOTIFICATIONS ->
                notificationSettingsIntents(context.packageName, destination, Build.VERSION.SDK_INT) + appDetails
            PushSettings.BATTERY -> buildList {
                if (!ignoresBatteryOptimizations()) add(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, appUri))
                add(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                add(appDetails)
            }
            PushSettings.EXACT_ALARM -> buildList {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    add(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, appUri))
                }
                add(appDetails)
            }
            PushSettings.DND -> listOf(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
        return candidates.any {
            runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        }
    }

    fun onActivityResumed() {
        if (!recovered) recover()
        else if (live.isLiveOrQuietEnabled()) {
            live.refresh()
            stateChanged()
        }
    }

    fun registerScreenSelfHeal() {
        if (screenReceiverRegistered) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != Intent.ACTION_SCREEN_ON && intent.action != Intent.ACTION_USER_PRESENT) return
                val now = SystemClock.uptimeMillis()
                if (now - lastScreenHealMs < 3_000L || !live.isLiveOrQuietEnabled()) return
                lastScreenHealMs = now
                PushAlarms.withShortWakeLock(context, "screen_heal", 4_000) {
                    live.refresh()
                    stateChanged()
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        screenReceiverRegistered = runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }.isSuccess
    }

    internal fun recover() {
        restoreReminders()
        live.refresh()
        live.scheduleBedtime()
        digest.scheduleNext()
        recovered = true
        stateChanged()
    }

    internal fun onPushAlarm(intent: Intent) {
        val title = intent.getStringExtra(PushContract.EXTRA_TITLE).orEmpty()
        val id = intent.getIntExtra(PushContract.EXTRA_ID, (System.currentTimeMillis() and 0x7fff_ffffL).toInt())
        notifications.post(
            id,
            PushNotifications.sanitizeChannel(intent.getStringExtra(PushContract.EXTRA_CHANNEL)),
            title,
            intent.getStringExtra(PushContract.EXTRA_BODY).orEmpty(),
            intent.getStringExtra(PushContract.EXTRA_ROUTE) ?: "home",
        )
        val stored = prefs.jsonArray(PushContract.SCHEDULES) ?: return
        val now = System.currentTimeMillis()
        val remaining = stored.objects().filterNot { it.optInt("id") == id && it.optLong("triggerAt") <= now }.toList()
        if (remaining.size != stored.length()) {
            prefs.edit().putString(PushContract.SCHEDULES, JSONArray(remaining).toString()).apply()
        }
        stateChanged()
    }

    internal fun onLiveAction(intent: Intent) {
        when (intent.action) {
            PushContract.ACTION_LIVE_MUTE -> live.muteSession(intent.getStringExtra(PushContract.EXTRA_MUTE_KEY))
            PushContract.ACTION_LIVE_TOGGLE_DND -> live.toggleManualDnd()
            PushContract.ACTION_LIVE_BOUNDARY -> {
                restoreReminders()
                live.refresh()
            }
            PushContract.ACTION_BEDTIME -> live.onBedtimeAlarm(intent.getLongExtra(PushContract.BEDTIME_TRIGGER, 0))
        }
        stateChanged()
    }

    internal fun onDigestAlarm(finish: () -> Unit) {
        digest.scheduleNext()
        if (digestJob?.isActive == true) {
            finish()
            return
        }
        digestJob = scope.launch {
            try {
                PushAlarms.withShortWakeLock(context, "notice_digest", 15_000) { digest.run(manual = false) }
            } finally {
                finish()
                stateChanged()
            }
        }
    }

    internal fun stateChanged() {
        updates.update { it + 1 }
    }

    private fun restoreReminders() {
        notifications.ensureChannels()
        val now = System.currentTimeMillis()
        storedReminders().orEmpty().filter { it.isValid() && it.triggerAt > now }.forEach { scheduleAlarm(it) }
    }

    private fun scheduleAlarm(reminder: PushReminder): AlarmDelivery = alarms.schedule(
        reminder.triggerAt, reminder.id,
        pushIntent()
            .putExtra(PushContract.EXTRA_ID, reminder.id)
            .putExtra(PushContract.EXTRA_CHANNEL, reminder.channel)
            .putExtra(PushContract.EXTRA_TITLE, reminder.title)
            .putExtra(PushContract.EXTRA_BODY, reminder.body)
            .putExtra(PushContract.EXTRA_ROUTE, reminder.route),
        alarmClock = true,
    )

    private fun cancelAlarm(id: Int) = alarms.cancel(id, pushIntent())

    private fun pushIntent() = Intent(context, NativePushReceiver::class.java).setAction(PushContract.ACTION_FIRE_PUSH)

    private fun ignoresBatteryOptimizations(): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    private fun storedReminders(): List<PushReminder>? =
        prefs.jsonArray(PushContract.SCHEDULES)?.objects()?.map {
            PushReminder(
                id = it.optInt("id"),
                triggerAt = it.optLong("triggerAt"),
                channel = PushNotifications.sanitizeChannel(it.optString("channel")),
                title = it.optString("title"),
                body = it.optString("body"),
                route = it.optString("route", "home"),
            )
        }?.toList()

    private fun PushReminder.isValid(): Boolean = id > 0 && title.isNotBlank()

    private fun PushReminder.toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("triggerAt", triggerAt)
        .put("channel", channel)
        .put("title", title)
        .put("body", body)
        .put("route", route)
}


internal fun notificationSettingsIntents(packageName: String, destination: PushSettings, sdk: Int): List<Intent> =
    buildList {
        if (destination == PushSettings.PROMOTED_NOTIFICATIONS && sdk >= 36) {
            add(Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
        add(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    }
