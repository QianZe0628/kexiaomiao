package cn.edu.haust.campusassistant.feature.chargers

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import cn.edu.haust.campusassistant.ChargePollJobService
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URL
import java.nio.charset.StandardCharsets
import javax.net.ssl.HttpsURLConnection
import org.json.JSONArray
import org.json.JSONObject

/**
 * 15 分钟后台轮询充电空位提醒调度器：
 * - 仅请求 https://charge.qianze.top/api/v1，禁止重定向、不带学校 Cookie
 * - 使用匿名设备凭证（kexiaomiao_charge_device），401/403 DEVICE_REVOKED 立即终止轮询
 * - 无通知权限或投递失败时不 ACK，防止吞事件
 */
object ChargePollScheduler {
    private const val TAG = "ChargePollScheduler"
    private const val JOB_ID = 20260955
    private const val PERIOD_MS = 15L * 60L * 1000L
    private const val API_BASE = "https://charge.qianze.top/api/v1"
    private const val TRUSTED_HOST = "charge.qianze.top"
    private const val MAX_BATCH = 5
    private const val CHARGE_ID_BASE = 2_000_000_000
    private const val CHARGE_ID_MOD = 100_000_000

    private const val STAGE3_PREFS = "charge_stage3_prefs"
    private const val DEVICE_PREFS = "kexiaomiao_charge_device"
    private const val KEY_BG_POLL_ENABLED = "bg_poll_enabled"
    private const val KEY_LAST_POLL_AT = "last_poll_at"
    private const val KEY_LAST_POLL_DELIVERED = "last_poll_delivered"
    private const val KEY_LAST_POLL_STATUS = "last_poll_status"

    private fun stagePrefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(STAGE3_PREFS, Context.MODE_PRIVATE)

    fun isPeriodicEnabled(ctx: Context): Boolean = stagePrefs(ctx).getBoolean(KEY_BG_POLL_ENABLED, false)

    fun setPeriodicEnabled(ctx: Context, enabled: Boolean) {
        val app = ctx.applicationContext
        stagePrefs(app).edit().putBoolean(KEY_BG_POLL_ENABLED, enabled).apply()
        val scheduler = app.getSystemService(JobScheduler::class.java) ?: return
        if (!enabled) {
            scheduler.cancel(JOB_ID)
            return
        }
        val job = JobInfo.Builder(JOB_ID, ComponentName(app, ChargePollJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(PERIOD_MS)
            .setPersisted(true)
            .build()
        runCatching { scheduler.schedule(job) }
    }

    fun restoreIfEnabled(ctx: Context) {
        if (isPeriodicEnabled(ctx)) setPeriodicEnabled(ctx, true)
    }

    /** Returns true if JobScheduler should retry with backoff (e.g. transient network error / 5xx). */
    fun executePollSync(ctx: Context): Boolean {
        val app = ctx.applicationContext
        val now = System.currentTimeMillis()
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) {
            recordResult(app, now, 0, "no_permission")
            return false
        }
        val devPrefs = app.getSharedPreferences(DEVICE_PREFS, Context.MODE_PRIVATE)
        if (devPrefs.getBoolean("device_revoked", false)) {
            setPeriodicEnabled(app, false)
            recordResult(app, now, 0, "revoked")
            return false
        }
        val token = devPrefs.getString("device_token", null).orEmpty()
        if (token.isBlank()) {
            recordResult(app, now, 0, "no_token")
            return false
        }

        return try {
            val (status, body) = requestJson("GET", "$API_BASE/notify/pending", token, null)
            if (status == 401 || status == 403) {
                val code = runCatching { JSONObject(body).optString("code", "") }.getOrDefault("")
                if (code == "DEVICE_REVOKED") {
                    devPrefs.edit().putBoolean("device_revoked", true).remove("device_token").apply()
                    setPeriodicEnabled(app, false)
                    recordResult(app, now, 0, "revoked")
                } else {
                    recordResult(app, now, 0, "auth_error")
                }
                return false
            }
            if (status == 429 || status >= 500) {
                recordResult(app, now, 0, "retry_$status")
                return true
            }
            if (status !in 200..299) {
                recordResult(app, now, 0, "http_$status")
                return false
            }

            val items = JSONObject(body.ifBlank { "{}" }).optJSONArray("items")
            if (items == null || items.length() == 0) {
                recordResult(app, now, 0, "ok")
                return false
            }

            val batchByNotifyId = linkedMapOf<Int, JSONObject>()
            for (i in 0 until items.length()) {
                if (batchByNotifyId.size >= MAX_BATCH) break
                val ev = items.optJSONObject(i) ?: continue
                val eventId = ev.optLong("id", -1L)
                if (eventId <= 0L) continue
                val notifyId = CHARGE_ID_BASE + (eventId % CHARGE_ID_MOD).toInt()
                batchByNotifyId.putIfAbsent(notifyId, ev)
            }

            val deliveredIds = mutableListOf<Long>()
            batchByNotifyId.forEach { (notifyId, ev) ->
                val eventId = ev.optLong("id", -1L)
                val title = ev.optString("title", "").trim().ifEmpty { "有插口空出来了" }
                val stationName = ev.optString("stationName", "").trim()
                val connectorId = if (ev.isNull("connectorId")) "" else ev.optString("connectorId", "").trim()
                val msgBody = ev.optString("body", "").trim().ifEmpty {
                    (stationName.ifEmpty { "充电桩" }) +
                        (if (connectorId.isEmpty()) "" else " $connectorId 号口") +
                        " 现在空闲"
                }
                if (ChargeLiveIslandController.postIdleAlert(app, notifyId, title, msgBody)) {
                    deliveredIds.add(eventId)
                }
            }

            if (deliveredIds.isNotEmpty()) {
                val ackIds = JSONArray()
                deliveredIds.forEach { ackIds.put(it) }
                val payload = JSONObject().put("ids", ackIds).toString()
                requestJson("POST", "$API_BASE/notify/pending/ack", token, payload)
            }
            recordResult(app, now, deliveredIds.size, "ok")
            false
        } catch (e: Exception) {
            Log.w(TAG, "background poll failed: ${e.javaClass.simpleName}")
            recordResult(app, now, 0, "network_retry")
            true
        }
    }

    private fun recordResult(ctx: Context, atMs: Long, delivered: Int, status: String) {
        stagePrefs(ctx).edit()
            .putLong(KEY_LAST_POLL_AT, atMs)
            .putInt(KEY_LAST_POLL_DELIVERED, delivered)
            .putString(KEY_LAST_POLL_STATUS, status)
            .apply()
    }

    private fun requestJson(method: String, urlString: String, bearerToken: String, jsonBody: String?): Pair<Int, String> {
        val url = URL(urlString)
        if (!url.protocol.equals("https", ignoreCase = true) || !url.host.equals(TRUSTED_HOST, ignoreCase = true)) {
            throw SecurityException("Untrusted charge backend host")
        }
        val conn = url.openConnection() as HttpsURLConnection
        return try {
            conn.requestMethod = method
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 8_000
            conn.readTimeout = 10_000
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Authorization", "Bearer $bearerToken")
            conn.setRequestProperty("User-Agent", "KeXiaoMiao/1.0.0 (Android)")
            conn.setRequestProperty("X-Client-Source", "kexiaomiao-android")
            conn.setRequestProperty("X-Poll", "1")
            if (jsonBody != null) {
                val bytes = jsonBody.toByteArray(StandardCharsets.UTF_8)
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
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
}
