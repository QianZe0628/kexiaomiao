package cn.edu.haust.campusassistant.core.push

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

internal fun Context.pushPreferences(): SharedPreferences =
    getSharedPreferences(PushContract.PREFS_NAME, Context.MODE_PRIVATE)

internal fun SharedPreferences.jsonArray(key: String): JSONArray? =
    runCatching { JSONArray(getString(key, "[]")) }.getOrNull()

internal fun JSONArray.objects(): Sequence<JSONObject> =
    (0 until length()).asSequence().mapNotNull { optJSONObject(it) }

internal fun JSONObject.toLiveCourseSession(): LiveCourseSession? {
    val name = optString("name").trim()
    val startAt = optLong("startAt")
    return LiveCourseLogic.normalize(LiveCourseSession(
        name = name,
        room = optString("room"),
        timeText = optString("timeText"),
        remindAt = optLong("remindAt"),
        startAt = startAt,
        endAt = optLong("endAt"),
        muteKey = optString("muteKey", "$name:$startAt"),
        preview = optBoolean("preview"),
        segments = optJSONArray("segments")?.objects()?.map {
            CourseSegment(it.optLong("startAt"), it.optLong("endAt"))
        }?.toList().orEmpty(),
    ))
}

internal fun LiveCourseSession.toJson(): JSONObject = JSONObject()
    .put("name", name)
    .put("room", room)
    .put("timeText", timeText)
    .put("remindAt", remindAt)
    .put("startAt", startAt)
    .put("endAt", endAt)
    .put("muteKey", muteKey)
    .put("preview", preview)
    .put("segments", JSONArray(segments.map {
        JSONObject().put("startAt", it.startAt).put("endAt", it.endAt)
    }))
