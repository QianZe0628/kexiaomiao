package cn.edu.haust.campusassistant.core.database

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase

@Entity(tableName = "diagnostic_cache")
data class DiagnosticCacheEntity(
    @PrimaryKey val key: String,
    val value: String,
    val updatedAtEpochMs: Long,
)

@Dao
interface DiagnosticCacheDao {
    @Query("SELECT * FROM diagnostic_cache WHERE `key` = :key LIMIT 1")
    suspend fun getByKey(key: String): DiagnosticCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: DiagnosticCacheEntity)

    @Query("DELETE FROM diagnostic_cache")
    suspend fun clearAll()
}

@Database(
    entities = [
        DiagnosticCacheEntity::class,
        CourseEntity::class,
        GradeEntity::class,
        ExamEntity::class,
        AccountMetaEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class KeXiaoMiaoDatabase : RoomDatabase() {
    abstract fun diagnosticCacheDao(): DiagnosticCacheDao
    abstract fun courseDao(): CourseDao
    abstract fun gradeDao(): GradeDao
    abstract fun examDao(): ExamDao
    abstract fun accountMetaDao(): AccountMetaDao
}
