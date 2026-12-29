package cn.edu.haust.campusassistant.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS courses (
                id TEXT NOT NULL PRIMARY KEY,
                name TEXT NOT NULL,
                teacher TEXT NOT NULL,
                room TEXT NOT NULL,
                dayOfWeek INTEGER NOT NULL,
                startPeriod INTEGER NOT NULL,
                endPeriod INTEGER NOT NULL,
                weeksCsv TEXT NOT NULL,
                weeksText TEXT NOT NULL,
                isExperiment INTEGER NOT NULL,
                credits REAL,
                fetchedAtEpochMs INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS grades (
                id TEXT NOT NULL PRIMARY KEY,
                courseCode TEXT NOT NULL,
                courseName TEXT NOT NULL,
                semester TEXT NOT NULL,
                credits REAL NOT NULL,
                scoreText TEXT NOT NULL,
                numericScore REAL,
                gpa REAL,
                category TEXT NOT NULL,
                passed INTEGER NOT NULL,
                isRetake INTEGER NOT NULL,
                fetchedAtEpochMs INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS exams (
                id TEXT NOT NULL PRIMARY KEY,
                courseName TEXT NOT NULL,
                dateText TEXT NOT NULL,
                timeText TEXT NOT NULL,
                room TEXT NOT NULL,
                seatNumber TEXT NOT NULL,
                status TEXT NOT NULL,
                semester TEXT NOT NULL,
                fetchedAtEpochMs INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS account_meta (
                id INTEGER NOT NULL PRIMARY KEY,
                studentId TEXT NOT NULL,
                studentName TEXT NOT NULL,
                eamsIds TEXT NOT NULL,
                semesterId TEXT NOT NULL,
                semesterName TEXT NOT NULL,
                lastSyncEpochMs INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }
}

private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE courses ADD COLUMN code TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE courses ADD COLUMN category TEXT NOT NULL DEFAULT ''")
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): KeXiaoMiaoDatabase =
        Room.databaseBuilder(
            context,
            KeXiaoMiaoDatabase::class.java,
            "kexiaomiao_native.db",
        ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()

    @Provides
    fun provideDiagnosticCacheDao(db: KeXiaoMiaoDatabase): DiagnosticCacheDao =
        db.diagnosticCacheDao()

    @Provides
    fun provideCourseDao(db: KeXiaoMiaoDatabase): CourseDao = db.courseDao()

    @Provides
    fun provideGradeDao(db: KeXiaoMiaoDatabase): GradeDao = db.gradeDao()

    @Provides
    fun provideExamDao(db: KeXiaoMiaoDatabase): ExamDao = db.examDao()

    @Provides
    fun provideAccountMetaDao(db: KeXiaoMiaoDatabase): AccountMetaDao = db.accountMetaDao()
}
