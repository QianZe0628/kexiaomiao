package cn.edu.haust.campusassistant.feature.electives

import cn.edu.haust.campusassistant.feature.academics.RoundElectedCourseRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object ElectiveSessionStore {
    private val rounds = MutableStateFlow<List<RoundElectedCourseRef>>(emptyList())
    val roundElectedCourses = rounds.asStateFlow()

    fun replaceRound(profileId: String, courses: List<RoundElectedCourseRef>) {
        rounds.update { current -> current.filterNot { it.profileId == profileId } +
            courses.distinctBy { it.lessonId }.map { it.copy(profileId = profileId) } }
    }

    fun remove(profileId: String, lessonId: String) {
        rounds.update { current -> current.filterNot { it.profileId == profileId && it.lessonId == lessonId } }
    }

    fun clear() { rounds.value = emptyList() }
}
