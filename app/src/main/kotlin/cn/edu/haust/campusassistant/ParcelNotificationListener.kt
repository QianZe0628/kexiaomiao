package cn.edu.haust.campusassistant

import android.app.Notification
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import cn.edu.haust.campusassistant.feature.parcels.ParcelLocalStore
import cn.edu.haust.campusassistant.feature.parcels.ParcelParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class ParcelNotificationListener : NotificationListenerService() {
    private val store by lazy { ParcelLocalStore(applicationContext) }

    override fun onListenerConnected() {
        connection.value = true
    }

    override fun onListenerDisconnected() {
        connection.value = false
        if (!store.isListenerGranted()) store.setCaptureEnabled(false)
    }

    override fun onNotificationPosted(posted: StatusBarNotification) {
        if (!connection.value || posted.user != Process.myUserHandle()) return
        val source = when (posted.packageName) {
            "com.cainiao.wireless" -> "cainiao"
            "com.taobao.taobao" -> "taobao"
            else -> return
        }
        if (!store.captureEnabled || !store.isListenerGranted()) return
        val notification = posted.notification
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 ||
            notification.category == Notification.CATEGORY_MESSAGE
        ) return

        // Read only whitelisted notifications. Persist only parsed pickup fields.
        try {
            val extras = notification.extras ?: return
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val body = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
                .ifBlank { extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty() }
            val parcels = buildList {
                addAll(ParcelParser.parseNotification(posted.packageName, "$title\n$body"))
                extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.take(10)?.forEach { line ->
                    addAll(ParcelParser.parseNotification(posted.packageName, "$title\n$line"))
                }
            }
            store.enqueue(source, parcels)
        } catch (_: RuntimeException) {
            // Third-party extras can be malformed and exception details can include notification text.
        }
    }

    companion object {
        private val connection = MutableStateFlow(false)
        internal val connected = connection.asStateFlow()
    }
}
