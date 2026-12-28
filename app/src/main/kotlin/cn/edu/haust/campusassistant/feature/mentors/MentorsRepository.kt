package cn.edu.haust.campusassistant.feature.mentors

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.json.JSONArray

@Serializable
data class MentorCollege(
    val id: String = "",
    val name: String = "",
    val shortName: String = "",
    val group: String = "",
    val listUrl: String = "",
)

@Serializable
data class MentorItem(
    val id: String = "",
    val name: String = "",
    val collegeId: String = "",
    val collegeName: String = "",
    val collegeShort: String = "",
    val title: String = "",
    val degreeType: String = "",
    val directions: List<String> = emptyList(),
    val email: String = "",
    val homepageUrl: String = "",
    val hasProfile: Boolean = true,
)

@Serializable
data class MentorDataset(
    val updatedAt: String = "",
    val colleges: List<MentorCollege> = emptyList(),
    val mentors: List<MentorItem> = emptyList(),
)

object MentorsRepository {
    private const val PREFS_NAME = "kxm_mentors_prefs"
    private const val KEY_FAV_MENTORS = "fav_mentor_ids"
    private const val KEY_FAV_COLLEGES = "fav_college_ids"
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    @Volatile
    private var cachedDataset: MentorDataset? = null

    suspend fun load(context: Context): MentorDataset {
        cachedDataset?.let { return it }
        return withContext(Dispatchers.IO) {
            cachedDataset?.let { return@withContext it }
            val parsed = runCatching {
                context.applicationContext.assets.open("mentors.json").bufferedReader().use {
                    json.decodeFromString<MentorDataset>(it.readText())
                }
            }.getOrDefault(MentorDataset())
            cachedDataset = parsed
            parsed
        }
    }

    fun readFavMentors(context: Context): Set<String> = readSet(context, KEY_FAV_MENTORS)

    fun readFavColleges(context: Context): Set<String> = readSet(context, KEY_FAV_COLLEGES)

    fun toggleFavMentor(context: Context, id: String): Set<String> = toggleSet(context, KEY_FAV_MENTORS, id)

    fun toggleFavCollege(context: Context, id: String): Set<String> = toggleSet(context, KEY_FAV_COLLEGES, id)

    private fun readSet(context: Context, key: String): Set<String> = runCatching {
        val raw = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(key, null) ?: return emptySet()
        val arr = JSONArray(raw)
        buildSet(arr.length()) {
            for (i in 0 until arr.length()) {
                val value = arr.optString(i).trim()
                if (value.isNotEmpty()) add(value)
            }
        }
    }.getOrDefault(emptySet())

    private fun toggleSet(context: Context, key: String, id: String): Set<String> {
        val next = readSet(context, key).toMutableSet().apply {
            if (!add(id)) remove(id)
        }
        val arr = JSONArray()
        next.forEach { arr.put(it) }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(key, arr.toString()).apply()
        return next
    }
}
