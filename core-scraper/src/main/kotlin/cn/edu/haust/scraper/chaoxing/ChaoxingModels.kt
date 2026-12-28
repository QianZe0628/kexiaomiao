package cn.edu.haust.scraper.chaoxing

import kotlinx.serialization.Serializable

@Serializable
data class ChaoxingCourse(
    val courseId: String,
    val clazzId: String,
    val courseName: String,
    val teacher: String = "",
    val cpi: String = "",
    val url: String = "",
    val enc: String = "",
    val pEnc: String = "",
    val fullCourseName: String = "",
)

@Serializable
data class ChaoxingWork(
    val workId: String,
    val courseId: String,
    val clazzId: String,
    val title: String,
    val course: String,
    val leftTime: String,
    val status: String,
    val uncommitted: Boolean,
    val expired: Boolean = false,
    val url: String,
)

@Serializable
data class ChaoxingExam(
    val examId: String,
    val courseId: String,
    val classId: String,
    val title: String,
    val course: String,
    val timeLeft: String,
    val status: String,
    val finished: Boolean,
    val expired: Boolean,
    val inProgress: Boolean = false,
    val url: String,
)

@Serializable
data class ChaoxingActivity(
    val activeId: String,
    val activeType: String = "",
    val title: String,
    val courseId: String,
    val clazzId: String,
    val courseName: String,
    val ongoing: Boolean,
    val finished: Boolean,
    val type: String,
    val status: String,
    val endTime: String = "",
    val url: String,
)

@Serializable
data class ChaoxingCourseProgress(
    val courseId: String,
    val clazzId: String,
    val courseName: String,
    val teacherName: String = "",
    val completedTasks: Int,
    val totalTasks: Int,
    val percent: Int?,
    val url: String,
)

@Serializable
data class ChaoxingDownloadRecord(
    val id: String,
    val fileName: String,
    val courseName: String = "",
    val size: Long = 0L,
    val uri: String,
    val mimeType: String = "",
    val savedAt: Long = 0L,
)

enum class ChaoxingTodoKind { WORK, EXAM, ACTIVITY }

enum class CountdownLevel { URGENT, SOON, NORMAL }

data class CountdownBadge(
    val main: String,
    val unit: String,
    val short: String,
    val level: CountdownLevel,
)

data class ExamWindow(
    val startMs: Long,
    val endMs: Long?,
)

data class ChaoxingTodo(
    val key: String,
    val kind: ChaoxingTodoKind,
    val title: String,
    val course: String,
    val courseId: String,
    val rawTimeText: String,
    val status: String,
    val url: String,
    val minutes: Int?,
    val urgent: Boolean,
    val activityType: String = "",
)

@Serializable
data class ChaoxingDashboard(
    val works: List<ChaoxingWork>,
    val exams: List<ChaoxingExam>,
    val courses: List<ChaoxingCourse> = emptyList(),
    val activities: List<ChaoxingActivity> = emptyList(),
    val progress: List<ChaoxingCourseProgress> = emptyList(),
    val hasActiveExam: Boolean = false,
    val fetchedAtEpochMs: Long = 0L,
)
