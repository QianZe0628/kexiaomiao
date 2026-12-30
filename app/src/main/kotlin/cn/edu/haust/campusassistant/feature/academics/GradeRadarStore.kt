package cn.edu.haust.campusassistant.feature.academics

import android.content.Context
import androidx.core.content.edit
import cn.edu.haust.campusassistant.core.push.PushContract
import cn.edu.haust.campusassistant.core.push.PushNotifications
import cn.edu.haust.campusassistant.core.push.PushPrefsBridge
import cn.edu.haust.scraper.eams.GradeItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class GradeRadarAlert(
    val key: String,
    val courseName: String,
    val scoreText: String,
    val semester: String,
    val credits: Double,
    val passed: Boolean,
    val discoveredAtMs: Long,
)

data class GradeRadarState(
    val enabled: Boolean = true,
    val baselineEstablished: Boolean = false,
    val lastCheckedMs: Long = 0L,
    val pendingAlerts: List<GradeRadarAlert> = emptyList(),
)

/**
 * 纯本地出分雷达算法：
 * - 用脱敏课程键（学期|课号|课名）与成绩文本对比基线，识别新出分或成绩更新；
 * - 首次同步仅静默建立基线，绝不历史刷屏弹窗。
 */
object GradeRadarEngine {
    fun courseKey(grade: GradeItem): String {
        val sem = grade.semester.trim()
        val code = grade.courseCode.trim()
        val name = grade.courseName.trim()
        return "$sem|$code|$name"
    }

    fun fingerprintMap(grades: List<GradeItem>): Map<String, String> =
        grades.associate { courseKey(it) to it.scoreText.trim() }

    fun diffNewGrades(
        previousFingerprints: Map<String, String>,
        currentGrades: List<GradeItem>,
        nowMs: Long = System.currentTimeMillis(),
    ): List<GradeRadarAlert> {
        if (previousFingerprints.isEmpty() || currentGrades.isEmpty()) return emptyList()
        return currentGrades.mapNotNull { grade ->
            val key = courseKey(grade)
            val newScore = grade.scoreText.trim()
            val oldScore = previousFingerprints[key]
            val isNewlyPublished = newScore.isNotBlank() && newScore != "未公布" && oldScore != newScore
            if (isNewlyPublished) {
                GradeRadarAlert(
                    key = key,
                    courseName = grade.courseName.trim().ifBlank { grade.courseCode },
                    scoreText = newScore,
                    semester = grade.semester.trim(),
                    credits = grade.credits,
                    passed = grade.passed,
                    discoveredAtMs = nowMs,
                )
            } else null
        }
    }
}

/**
 * 本机隔离存储的出分雷达（零云端、切号/退登自动全量清空）。
 */
object GradeRadarStore {
    private const val PREFS_NAME = "haust_grade_radar_v1"
    private const val KEY_OWNER = "owner"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_BASELINE_JSON = "baseline_json"
    private const val KEY_ALERTS_JSON = "alerts_json"
    private const val KEY_LAST_CHECKED = "last_checked_ms"

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun readState(context: Context, username: String): GradeRadarState {
        if (username.isBlank()) return GradeRadarState(enabled = true, baselineEstablished = false)
        val p = prefs(context)
        if (p.getString(KEY_OWNER, "") != username) {
            return GradeRadarState(enabled = p.getBoolean(KEY_ENABLED, true), baselineEstablished = false)
        }
        val baselineRaw = p.getString(KEY_BASELINE_JSON, null)
        val alerts = p.getString(KEY_ALERTS_JSON, null)?.let { raw ->
            runCatching { json.decodeFromString<List<GradeRadarAlert>>(raw) }.getOrNull()
        }.orEmpty()
        return GradeRadarState(
            enabled = p.getBoolean(KEY_ENABLED, true),
            baselineEstablished = !baselineRaw.isNullOrBlank(),
            lastCheckedMs = p.getLong(KEY_LAST_CHECKED, 0L),
            pendingAlerts = alerts,
        )
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_ENABLED, enabled) }
    }

    fun dismissAlerts(context: Context) {
        prefs(context).edit { remove(KEY_ALERTS_JSON) }
    }

    fun clearForLogout(context: Context) {
        val enabled = prefs(context).getBoolean(KEY_ENABLED, true)
        prefs(context).edit {
            clear()
            putBoolean(KEY_ENABLED, enabled)
        }
    }

    /**
     * 成绩可信同步后调用：
     * - 若该学号尚未建立基线，则仅保存基线不打扰；
     * - 若已有基线且发现新出分科目，保存待看提醒并在通知权限允许时推送本地通知。
     */
    fun onTrustedGradesSynced(
        context: Context,
        username: String,
        grades: List<GradeItem>,
        nowMs: Long = System.currentTimeMillis(),
    ): List<GradeRadarAlert> {
        if (username.isBlank()) return emptyList()
        val p = prefs(context)
        val ownerMatches = p.getString(KEY_OWNER, "") == username
        val previous = if (ownerMatches) {
            p.getString(KEY_BASELINE_JSON, null)?.let { raw ->
                runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrNull()
            }.orEmpty()
        } else {
            emptyMap()
        }

        val currentMap = GradeRadarEngine.fingerprintMap(grades)
        val discovered = if (previous.isNotEmpty() && grades.isNotEmpty()) {
            GradeRadarEngine.diffNewGrades(previous, grades, nowMs)
        } else {
            emptyList()
        }

        val existingAlerts = if (ownerMatches) {
            p.getString(KEY_ALERTS_JSON, null)?.let { raw ->
                runCatching { json.decodeFromString<List<GradeRadarAlert>>(raw) }.getOrNull()
            }.orEmpty()
        } else {
            emptyList()
        }
        val enabled = p.getBoolean(KEY_ENABLED, true)
        val mergedAlerts = (discovered.filter { enabled } + existingAlerts)
            .distinctBy { it.key }
            .take(12)

        p.edit {
            putString(KEY_OWNER, username)
            putLong(KEY_LAST_CHECKED, nowMs)
            if (!ownerMatches) remove(KEY_BASELINE_JSON)
            if (currentMap.isNotEmpty()) {
                putString(KEY_BASELINE_JSON, json.encodeToString(currentMap))
            }
            if (mergedAlerts.isNotEmpty()) {
                putString(KEY_ALERTS_JSON, json.encodeToString(mergedAlerts))
            } else if (!ownerMatches) {
                remove(KEY_ALERTS_JSON)
            }
        }

        if (discovered.isNotEmpty() && enabled) {
            postNewGradesNotification(context, discovered)
        }
        return discovered
    }

    private fun postNewGradesNotification(context: Context, alerts: List<GradeRadarAlert>) {
        val appContext = context.applicationContext
        val pushPrefs = PushPrefsBridge.prefs(appContext)
        if (!PushPrefsBridge.isMasterEnabled(pushPrefs)) return
        val notifications = PushNotifications(appContext)
        notifications.ensureChannels()
        if (!notifications.canPost(PushContract.CHANNEL_EXAM)) return

        // Keep course names and marks off the lock screen.
        val title = "出分雷达 · ${alerts.size} 门课程有新成绩"
        val body = "点击查看成绩与绩点"
        notifications.post(
            id = PushContract.GRADE_RADAR_NOTIFICATION_ID,
            channel = PushContract.CHANNEL_EXAM,
            title = title,
            body = body,
            route = "grades",
        )
    }
}
