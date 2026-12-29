package cn.edu.haust.campusassistant.feature.academics

import android.content.Context
import androidx.core.content.edit
import cn.edu.haust.scraper.eams.ExamItem
import org.json.JSONArray
import java.text.Normalizer

/**
 * 已考完考试移除与恢复（对齐 PR #40）：
 * - 强制保护未开考与进行中考试，禁止误删；
 * - 本地仅保存不可逆 16 位去敏哈希键（ex_<16hex>），不存储明文课程名或个人信息；
 * - 退出登录、切号或清除缓存时全量清空。
 */
internal object ExamDismissStore {
    private const val PREFS = "haust_exam_dismissed_v1"
    private const val KEY_LIST = "dismissed_keys"
    private const val MAX_KEYS = 200
    private val spaces = Regex("\\s+")
    private val keyPattern = Regex("^ex_[0-9a-f]{16}$")

    fun isExamFinished(occ: ExamOccurrence, nowMs: Long = System.currentTimeMillis()): Boolean {
        val endMs = occ.end
        if (endMs != null) return endMs <= nowMs
        val startMs = occ.start
        if (startMs != null) return startMs + 2L * 3_600_000L <= nowMs
        val date = occ.date ?: return false
        val dayEndMs = date.plusDays(1).atStartOfDay(cn.edu.haust.campusassistant.data.CampusZone).toInstant().toEpochMilli() - 1L
        return dayEndMs <= nowMs
    }

    fun dismissKey(exam: ExamItem): String {
        val fields = listOf(exam.semester, exam.courseName, exam.dateText, exam.timeText, exam.room)
            .map { Normalizer.normalize(it, Normalizer.Form.NFKC).trim().lowercase().replace(spaces, " ") }
        val bytes = fields.joinToString("|").toByteArray(Charsets.UTF_8)
        var left = 0x811c9dc5.toInt()
        var right = 0x9e3779b9.toInt()
        for (i in bytes.indices) {
            left = (left xor (bytes[i].toInt() and 0xff)) * 0x01000193
            right = (right xor (bytes[bytes.size - 1 - i].toInt() and 0xff)) * 0x01000193
        }
        return "ex_%08x%08x".format(left, right)
    }

    fun readKeys(context: Context): Set<String> {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LIST, null) ?: return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            buildSet {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i)
                    if (keyPattern.matches(v)) add(v)
                }
            }
        }.getOrDefault(emptySet())
    }

    private fun writeKeys(context: Context, keys: Collection<String>): Set<String> {
        val clean = keys.asSequence().filter { keyPattern.matches(it) }.distinct().toList().takeLast(MAX_KEYS)
        val arr = JSONArray()
        clean.forEach { arr.put(it) }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(KEY_LIST, arr.toString())
        }
        return clean.toSet()
    }

    fun dismissOne(context: Context, occ: ExamOccurrence, nowMs: Long = System.currentTimeMillis()): Set<String> {
        val current = readKeys(context)
        if (!isExamFinished(occ, nowMs)) return current
        return writeKeys(context, current + dismissKey(occ.exam))
    }

    fun dismissAllFinished(context: Context, exams: List<ExamOccurrence>, nowMs: Long = System.currentTimeMillis()): Set<String> {
        val current = readKeys(context)
        val finishedKeys = exams.filter { isExamFinished(it, nowMs) }.map { dismissKey(it.exam) }
        if (finishedKeys.isEmpty()) return current
        return writeKeys(context, current + finishedKeys)
    }

    fun restoreOne(context: Context, key: String): Set<String> {
        val current = readKeys(context)
        return writeKeys(context, current - key)
    }

    fun restoreAll(context: Context): Set<String> {
        clearAll(context)
        return emptySet()
    }

    fun clearAll(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            remove(KEY_LIST)
        }
    }
}
