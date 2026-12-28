package cn.edu.haust.campusassistant.feature.parcels

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import cn.edu.haust.campusassistant.ParcelNotificationListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import org.json.JSONArray
import org.json.JSONObject

internal class ParcelLocalStore(private val context: Context) {
    val prefs = context.getSharedPreferences("haust_native_parcels_v1", Context.MODE_PRIVATE)
    private val inbox = context.getSharedPreferences("parcel_inbox_v1", Context.MODE_PRIVATE)

    val captureEnabled: Boolean get() = inbox.getBoolean("enabled", false)

    fun isListenerGranted(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        context.getSystemService(NotificationManager::class.java)?.isNotificationListenerAccessGranted(
            ComponentName(context, ParcelNotificationListener::class.java),
        ) == true
    } else {
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    }

    fun setCaptureEnabled(enabled: Boolean) = synchronized(lock) {
        if (enabled) inbox.edit().putBoolean("enabled", true).apply()
        else inbox.edit().remove("enabled").remove("pending").apply()
    }

    fun changes() = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key in setOf("items", "enabled", "pending", "after_class_reminders")) trySend(Unit)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        inbox.registerOnSharedPreferenceChangeListener(listener)
        trySend(Unit)
        awaitClose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
            inbox.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    fun readItems(): List<LocalParcel> = readRows(prefs, "items").mapNotNull { row ->
        val code = row.optString("code").takeIf(String::isNotBlank) ?: return@mapNotNull null
        LocalParcel(row.optString("id"), code, row.optString("station").ifBlank { "未标注驿站" },
            row.optBoolean("picked"), row.optString("brand"))
    }

    fun updateItems(update: (List<LocalParcel>) -> List<LocalParcel>) = synchronized(lock) {
        val items = readItems()
        val updated = update(items)
        if (updated != items) {
            val rows = JSONArray(updated.map { parcel ->
                JSONObject().put("id", parcel.id).put("code", parcel.code).put("station", parcel.station)
                    .put("picked", parcel.picked).put("brand", parcel.brand)
            })
            prefs.edit().putString("items", rows.toString()).apply()
        }
    }

    fun addItems(newItems: List<LocalParcel>): Int {
        var added = 0
        updateItems { items ->
            val existing = items.filterNot(LocalParcel::picked).mapTo(hashSetOf()) { it.station to it.code }
            val unique = newItems.filter { existing.add(it.station to it.code) }
            added = unique.size
            unique + items
        }
        return added
    }

    fun enqueue(source: String, parcels: List<LocalParcel>) = synchronized(lock) {
        if (parcels.isEmpty() || !captureEnabled || !isListenerGranted()) return@synchronized
        val now = System.currentTimeMillis()
        val rows = pendingRows(now)
        val seen = rows.mapTo(hashSetOf()) { it.optString("station") to it.getString("code") }
        val added = parcels.filter { seen.add(it.station to it.code) }.map { parcel ->
            JSONObject().put("id", parcel.id).put("source", source).put("code", parcel.code)
                .put("station", parcel.station).put("brand", parcel.brand).put("time", now)
        }
        if (added.isNotEmpty()) {
            inbox.edit().putString("pending", JSONArray((rows + added).takeLast(60)).toString()).apply()
        }
    }

    fun importPending(): Int = synchronized(lock) {
        if (!inbox.contains("pending")) return@synchronized 0
        val added = if (captureEnabled && isListenerGranted()) {
            val parcels = pendingRows(System.currentTimeMillis()).map { row ->
                val brand = row.optString("brand").ifBlank {
                    if (row.optString("source") == "taobao") "淘宝物流" else "菜鸟驿站"
                }
                LocalParcel(row.getString("id"), row.getString("code"), row.optString("station").ifBlank { brand }, brand = brand)
            }
            addItems(parcels)
        } else 0
        inbox.edit().remove("pending").apply()
        added
    }

    fun clearForLogout() = synchronized(lock) {
        setCaptureEnabled(false)
        prefs.edit().remove("items").remove("after_class_reminders").apply()
    }

    private fun pendingRows(now: Long) = readRows(inbox, "pending").filter {
        it.optString("id").isNotBlank() && it.optString("code").isNotBlank() &&
            it.optLong("time") in (now - 48L * 60 * 60 * 1000 + 1)..now
    }.takeLast(60)

    private fun readRows(store: SharedPreferences, key: String): List<JSONObject> = runCatching {
        val rows = JSONArray(store.getString(key, "[]"))
        (0 until rows.length()).mapNotNull(rows::optJSONObject)
    }.getOrDefault(emptyList())

    private companion object {
        // Service callbacks, the screen and account cleanup share these preferences.
        val lock = Any()
    }
}
