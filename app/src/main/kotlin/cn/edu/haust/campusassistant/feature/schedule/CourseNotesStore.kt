package cn.edu.haust.campusassistant.feature.schedule

import kotlinx.serialization.json.Json

/**
 * 课程单科本地笔记（借由 SchoolLocalStorage 按账号隔离存储，切号/退登自动清除）。
 */
internal object CourseNotesCodec {
    private const val STORAGE_KEY = "course_notes_v1"
    private val json = Json { ignoreUnknownKeys = true }

    fun noteKey(courseName: String): String = cleanCourseName(courseName).trim()

    fun readAll(storage: SchoolLocalStorage?, owner: SchoolLocalStorage.Owner?): Map<String, String> {
        val raw = storage?.read(owner, STORAGE_KEY) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
    }

    fun writeAll(
        storage: SchoolLocalStorage?,
        owner: SchoolLocalStorage.Owner?,
        notes: Map<String, String>,
    ): Boolean {
        val clean = notes
            .mapKeys { it.key.trim() }
            .mapValues { it.value.trim().take(500) }
            .filter { it.key.isNotBlank() && it.value.isNotBlank() }
        return storage?.write(owner, STORAGE_KEY, json.encodeToString(clean)) == true
    }
}
