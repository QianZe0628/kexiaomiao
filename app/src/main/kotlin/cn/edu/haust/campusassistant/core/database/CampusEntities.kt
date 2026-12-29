package cn.edu.haust.campusassistant.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "courses")
data class CourseEntity(
    @PrimaryKey val id: String,
    val name: String,
    val teacher: String,
    val room: String,
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weeksCsv: String,
    val weeksText: String,
    val isExperiment: Boolean,
    val credits: Double?,
    val fetchedAtEpochMs: Long,
    val code: String = "",
    val category: String = "",
)

@Entity(tableName = "grades")
data class GradeEntity(
    @PrimaryKey val id: String,
    val courseCode: String,
    val courseName: String,
    val semester: String,
    val credits: Double,
    val scoreText: String,
    val numericScore: Double?,
    val gpa: Double?,
    val category: String,
    val passed: Boolean,
    val isRetake: Boolean,
    val fetchedAtEpochMs: Long,
)

@Entity(tableName = "exams")
data class ExamEntity(
    @PrimaryKey val id: String,
    val courseName: String,
    val dateText: String,
    val timeText: String,
    val room: String,
    val seatNumber: String,
    val status: String,
    val semester: String,
    val fetchedAtEpochMs: Long,
)

@Entity(tableName = "account_meta")
data class AccountMetaEntity(
    @PrimaryKey val id: Int = 1,
    val studentId: String,
    val studentName: String,
    val eamsIds: String,
    val semesterId: String,
    val semesterName: String,
    val lastSyncEpochMs: Long,
) {
    init {
        require(id == 1) { "Only one account metadata row is supported" }
    }
}
