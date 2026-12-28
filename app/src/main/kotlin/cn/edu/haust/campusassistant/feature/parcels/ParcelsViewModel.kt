package cn.edu.haust.campusassistant.feature.parcels

import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.haust.campusassistant.NativePushReceiver
import cn.edu.haust.campusassistant.ParcelNotificationListener
import cn.edu.haust.campusassistant.core.push.AlarmDelivery
import cn.edu.haust.campusassistant.core.push.PushAlarms
import cn.edu.haust.campusassistant.core.push.PushContract
import cn.edu.haust.campusassistant.data.CampusRepository
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.campusassistant.data.termMonday
import cn.edu.haust.scraper.eams.PeriodSchedule
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import javax.inject.Inject

data class LocalParcel(
    val id: String,
    val code: String,
    val station: String,
    val picked: Boolean = false,
    val brand: String = "",
)

@HiltViewModel
internal class ParcelsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val campus: CampusRepository,
    private val alarms: PushAlarms,
) : ViewModel() {
    private val store = ParcelLocalStore(context)
    private val prefs = store.prefs
    private val entries = MutableStateFlow(store.readItems())
    private val reminders = MutableStateFlow(prefs.getBoolean("after_class_reminders", false))
    private val reminderStatus = MutableStateFlow("")
    private val resumeCount = MutableStateFlow(0)
    private val captureEnabledState = MutableStateFlow(store.captureEnabled)
    private val listenerGrantedState = MutableStateFlow(store.isListenerGranted())
    val items = entries.asStateFlow()
    val remindersEnabled = reminders.asStateFlow()
    val schedulingStatus = reminderStatus.asStateFlow()
    val captureEnabled = captureEnabledState.asStateFlow()
    val listenerGranted = listenerGrantedState.asStateFlow()
    val listenerConnected = ParcelNotificationListener.connected

    init {
        viewModelScope.launch { store.changes().collect { refreshItems() } }
        viewModelScope.launch {
            combine(entries, reminders, campus.data, campus.settings, resumeCount) { all, enabled, snapshot, settings, _ ->
                val pending = all.filterNot(LocalParcel::picked)
                val termStart = settings.termMonday()
                val now = Instant.now()
                val today = LocalDate.ofInstant(now, CampusZone)
                val ends = if (enabled && pending.isNotEmpty() && termStart != null) {
                    (0L..1L).flatMap { offset ->
                        val date = today.plusDays(offset)
                        if (date < termStart) return@flatMap emptyList()
                        val week = ChronoUnit.WEEKS.between(termStart, date).toInt() + 1
                        snapshot.courses.items.filter { course ->
                            course.dayOfWeek == date.dayOfWeek.value && (course.weeks.isEmpty() || week in course.weeks)
                        }.mapNotNull { course ->
                            PeriodSchedule.timesFor(course.endPeriod, date)?.second?.let { end ->
                                date.atTime(end).atZone(CampusZone).toInstant().minusSeconds(180).toEpochMilli()
                            }
                        }
                    }.distinct().filter { it > now.toEpochMilli() + 15_000 }.sorted().take(24)
                } else emptyList()
                schedule(ends, pending.size)
                reminderStatus.value = when {
                    !enabled -> "开启后依据本机课表安排提醒"
                    pending.isEmpty() -> "有待取包裹时才会安排提醒"
                    !NotificationManagerCompat.from(context).areNotificationsEnabled() -> "请在系统设置允许科小喵通知"
                    termStart == null || snapshot.courses.items.isEmpty() -> "同步课表并设置学期起始日期后可安排提醒"
                    ends.isEmpty() -> "未来两天暂无可安排的下课提醒"
                    !alarms.canUseExactAlarms() -> "已安排提醒，系统未允许精确定时"
                    else -> "已检查未来两天的下课提醒"
                }
            }.collect {}
        }
    }

    fun refresh(): Int {
        val added = refreshItems()
        resumeCount.value++
        return added
    }

    private fun refreshItems(): Int {
        val added = store.importPending()
        entries.value = store.readItems()
        reminders.value = prefs.getBoolean("after_class_reminders", false)
        captureEnabledState.value = store.captureEnabled
        listenerGrantedState.value = store.isListenerGranted()
        return added
    }

    fun setCaptureEnabled(enabled: Boolean) {
        store.setCaptureEnabled(enabled)
        refreshItems()
    }

    fun setReminders(enabled: Boolean) {
        prefs.edit().putBoolean("after_class_reminders", enabled).apply()
        reminders.value = enabled
    }

    fun importPaste(text: String): Int? {
        val parsed = ParcelParser.parsePaste(text)
        if (parsed.isEmpty()) return null
        return store.addItems(parsed).also { entries.value = store.readItems() }
    }

    fun togglePicked(id: String) {
        store.updateItems { items ->
            val updated = items.map { if (it.id == id) it.copy(picked = !it.picked) else it }
            val active = hashSetOf<Pair<String, String>>()
            updated.filter { it.picked || active.add(it.station to it.code) }
        }
        entries.value = store.readItems()
    }

    fun clearPicked() {
        store.updateItems { it.filterNot(LocalParcel::picked) }
        entries.value = store.readItems()
    }

    fun remove(id: String) {
        store.updateItems { items -> items.filterNot { it.id == id } }
        entries.value = store.readItems()
    }

    private fun schedule(triggers: List<Long>, pending: Int) {
        val notifications = NotificationManagerCompat.from(context)
        val active = if (notifications.areNotificationsEnabled()) triggers else emptyList()
        val oldCount = prefs.getInt("scheduled_alarm_count", 0).coerceIn(0, 24)
        active.forEachIndexed { index, at ->
            val id = 206_610_000 + index
            val intent = parcelAlarm().putExtra(PushContract.EXTRA_ID, id)
                .putExtra(PushContract.EXTRA_CHANNEL, PushContract.CHANNEL_COURSE)
                .putExtra(PushContract.EXTRA_TITLE, "下课顺路取件")
                .putExtra(PushContract.EXTRA_BODY, "还有 $pending 件包裹待取。打开科小喵查看驿站和取件码。")
            if (alarms.schedule(at, id, intent, alarmClock = true) == AlarmDelivery.UNAVAILABLE) {
                alarms.cancel(id, parcelAlarm())
            }
        }
        for (index in active.size until oldCount) {
            val id = 206_610_000 + index
            alarms.cancel(id, parcelAlarm())
            notifications.cancel(id)
        }
        prefs.edit().putInt("scheduled_alarm_count", active.size).apply()
    }

    private fun parcelAlarm() = Intent(context, NativePushReceiver::class.java)
        .setAction(PushContract.ACTION_FIRE_PUSH)
        .setData(android.net.Uri.parse("kexiaomiao:parcel-dismissal"))
}

