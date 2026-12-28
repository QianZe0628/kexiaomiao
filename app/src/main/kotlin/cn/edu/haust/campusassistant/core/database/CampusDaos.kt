package cn.edu.haust.campusassistant.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
abstract class CourseDao {
    @Query("SELECT * FROM courses ORDER BY dayOfWeek, startPeriod, endPeriod, id")
    abstract fun observeAll(): Flow<List<CourseEntity>>

    @Insert
    protected abstract suspend fun insertAll(items: List<CourseEntity>)

    @Transaction
    open suspend fun replaceAll(items: List<CourseEntity>) {
        clearAll()
        insertAll(items)
    }

    @Query("DELETE FROM courses")
    abstract suspend fun clearAll()
}

@Dao
abstract class GradeDao {
    @Query("SELECT * FROM grades ORDER BY semester DESC, courseCode, id")
    abstract fun observeAll(): Flow<List<GradeEntity>>

    @Insert
    protected abstract suspend fun insertAll(items: List<GradeEntity>)

    @Transaction
    open suspend fun replaceAll(items: List<GradeEntity>) {
        clearAll()
        insertAll(items)
    }

    @Query("DELETE FROM grades")
    abstract suspend fun clearAll()
}

@Dao
abstract class ExamDao {
    @Query("SELECT * FROM exams ORDER BY dateText, timeText, id")
    abstract fun observeAll(): Flow<List<ExamEntity>>

    @Insert
    protected abstract suspend fun insertAll(items: List<ExamEntity>)

    @Transaction
    open suspend fun replaceAll(items: List<ExamEntity>) {
        clearAll()
        insertAll(items)
    }

    @Query("DELETE FROM exams")
    abstract suspend fun clearAll()
}

@Dao
abstract class AccountMetaDao {
    @Query("SELECT * FROM account_meta ORDER BY id")
    abstract fun observeAll(): Flow<List<AccountMetaEntity>>

    @Insert
    protected abstract suspend fun insertAll(items: List<AccountMetaEntity>)

    @Transaction
    open suspend fun replaceAll(items: List<AccountMetaEntity>) {
        clearAll()
        insertAll(items)
    }

    @Query("DELETE FROM account_meta")
    abstract suspend fun clearAll()
}
