package com.fitpulse.app.data

import com.fitpulse.link.Sport

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** День недельного плана. id = номер дня недели по ISO (1 = понедельник). */
@Entity(tableName = "plan_days")
data class PlanDayEntity(
    @PrimaryKey val id: Long,
    val type: String,                 // Sport.name | REST
    val name: String,
    val durationMin: Int
)

/** Упражнение плана. Принадлежит дню недели (dayId). */
@Entity(tableName = "exercises")
data class ExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dayId: Long,
    val name: String,
    val muscleGroup: String,          // Грудь, Спина, Плечи, Руки, Ноги, Пресс
    val equipment: String,            // BARBELL | DUMBBELL | CABLE | MACHINE | BODYWEIGHT
    val setsTarget: Int,
    val repsMin: Int,
    val repsMax: Int,
    val progressionStepKg: Double,    // двойная прогрессия: штанга +2,5 / гантели +2
    val orderIndex: Int = 0,
    val notes: String = "",
    val partnerId: Long? = null,
    val restSec: Int? = null
)

/**
 * Альтернативное упражнение на ту же мышечную группу (2–3 у каждого упражнения).
 * Выручает, когда тренажёр занят: во время тренировки переключаешься одним касанием,
 * при этом сам план не меняется.
 */
@Entity(tableName = "exercise_alternatives")
data class ExerciseAlternativeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val exerciseId: Long,
    val name: String,
    val equipment: String,
    val progressionStepKg: Double
)

/** Завершённая (или идущая) тренировка. */
@Entity(tableName = "workout_sessions")
data class WorkoutSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dayId: Long,
    val date: String,                  // LocalDate.toString(), например "2026-12-12"
    val startedAt: Long,              // epoch millis
    val finishedAt: Long? = null,
    val durationMin: Int = 0,
    val minHr: Int? = null,           // пульс за тренировку (с часов, Health Connect)
    val avgHr: Int? = null,
    val maxHr: Int? = null,
    val exportKey: String? = null,
    val exportState: String? = null,
    val sport: String? = null,
    val planName: String? = null,
    val effort: Int? = null,
    val gameNote: String? = null,
    val pulseSummary: String? = null,
    val shortMinutes: Int? = null
)

val WorkoutSessionEntity.activitySport: Sport
    get() = Sport.from(sport) ?: if (sport == null && dayId == 2L) Sport.TENNIS else Sport.GYM

val PlanDayEntity.isCardio get() = Sport.from(type)?.cardio == true

/** Записанный подход. Хранит снимок имени упражнения (учитывает замену на альтернативу). */
@Entity(tableName = "set_logs")
data class SetLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val exerciseName: String,
    val setIndex: Int,
    val reps: Int,
    val weightKg: Double,
    val timestamp: Long,
    val exerciseId: Long? = null,
    val beganAt: Long? = null,
    val restBeforeSec: Int? = null,
    val avgHr: Int? = null,
    val maxHr: Int? = null,
    val samples: Int? = null,
    val muscleGroup: String? = null,
    @androidx.room.ColumnInfo(defaultValue = "0") val warmup: Boolean = false
)

@Entity(tableName = "body_weight")
data class BodyWeightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String,
    val weightKg: Double
)

@Entity(tableName = "previous_plan")
data class PreviousPlan(@PrimaryKey val id: Int = 1, val payload: String)

@Dao
interface ExerciseDao {
    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun backup(plan: PreviousPlan)

    @Query("SELECT * FROM previous_plan WHERE id=1")
    suspend fun backup(): PreviousPlan?

    @Query("DELETE FROM exercise_alternatives WHERE exerciseId = :id")
    suspend fun clearAlternatives(id: Long)

    @Query("SELECT * FROM plan_days ORDER BY id")
    suspend fun allDays(): List<PlanDayEntity>

    @Query("SELECT * FROM plan_days WHERE id = :id")
    suspend fun dayById(id: Long): PlanDayEntity?

    @Insert
    suspend fun insertDay(day: PlanDayEntity)

    @Update
    suspend fun updateDay(day: PlanDayEntity)

    @Query("SELECT COUNT(*) FROM exercises")
    suspend fun count(): Int

    @Query("SELECT * FROM exercises WHERE dayId = :dayId ORDER BY orderIndex")
    suspend fun exercisesForDay(dayId: Long): List<ExerciseEntity>

    @Query("SELECT * FROM exercises WHERE id = :id")
    suspend fun byId(id: Long): ExerciseEntity?

    @Insert
    suspend fun insertExercise(e: ExerciseEntity): Long

    @Update
    suspend fun updateExercise(e: ExerciseEntity)

    @Delete
    suspend fun deleteExercise(e: ExerciseEntity)

    @Query("SELECT * FROM exercise_alternatives WHERE exerciseId = :exerciseId ORDER BY id")
    suspend fun alternativesFor(exerciseId: Long): List<ExerciseAlternativeEntity>

    @Query("SELECT * FROM exercise_alternatives WHERE id = :id")
    suspend fun alternativeById(id: Long): ExerciseAlternativeEntity?

    @Insert
    suspend fun insertAlternative(a: ExerciseAlternativeEntity): Long

    @Update
    suspend fun updateAlternative(a: ExerciseAlternativeEntity)

    @Delete
    suspend fun deleteAlternative(a: ExerciseAlternativeEntity)
}

// Буфер активной тренировки. После расчёта итогов сохраняются только агрегаты.
@Entity(tableName = "live_hr", primaryKeys = ["sessionId", "time"])
data class LiveHr(val sessionId: Long, val time: Long, val bpm: Int)

@Dao
interface SessionDao {
    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun addPulse(points: List<LiveHr>)

    @Query("SELECT * FROM live_hr WHERE sessionId=:id AND time>=:start AND time<:end ORDER BY time")
    suspend fun pulse(id: Long, start: Long, end: Long): List<LiveHr>

    @Query("SELECT * FROM live_hr WHERE sessionId=:id ORDER BY time DESC LIMIT 1")
    suspend fun latestPulse(id: Long): LiveHr?

    @Query("UPDATE live_hr SET time = time + :shift WHERE sessionId = :id")
    suspend fun shiftPulse(id: Long, shift: Long)

    @Query("DELETE FROM live_hr WHERE sessionId IN (SELECT id FROM workout_sessions WHERE finishedAt < :before)")
    suspend fun expirePulse(before: Long)

    @Query("DELETE FROM live_hr WHERE sessionId=:id AND time>=:end")
    suspend fun clearRecovery(id: Long, end: Long)

    @Query("DELETE FROM live_hr WHERE sessionId=:id")
    suspend fun clearPulse(id: Long)

    @Query("DELETE FROM set_logs WHERE sessionId=:id")
    suspend fun removeLogs(id: Long)

    @Query("DELETE FROM workout_sessions WHERE id=:id AND finishedAt IS NOT NULL")
    suspend fun removeFinished(id: Long)

    @Insert
    suspend fun insertSession(s: WorkoutSessionEntity): Long

    @Update
    suspend fun updateSession(s: WorkoutSessionEntity)

    @Query("SELECT * FROM workout_sessions WHERE id = :id")
    suspend fun byId(id: Long): WorkoutSessionEntity?

    @Query("SELECT * FROM workout_sessions WHERE finishedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    suspend fun activeSession(): WorkoutSessionEntity?

    @Query("SELECT * FROM workout_sessions WHERE startedAt >= :since AND finishedAt <= :untilTime ORDER BY startedAt DESC")
    suspend fun reviewSessions(since: Long, untilTime: Long): List<WorkoutSessionEntity>

    @Query("SELECT l.* FROM set_logs l JOIN workout_sessions s ON l.sessionId = s.id " +
        "WHERE s.startedAt >= :since AND s.finishedAt <= :untilTime AND l.warmup = 0 ORDER BY l.timestamp")
    suspend fun reviewLogs(since: Long, untilTime: Long): List<SetLogEntity>

    @Query("SELECT * FROM workout_sessions WHERE finishedAt IS NOT NULL ORDER BY startedAt DESC")
    fun finishedFlow(): Flow<List<WorkoutSessionEntity>>

    @Insert
    suspend fun insertSetLog(l: SetLogEntity): Long

    @Update
    suspend fun updateLogs(logs: List<SetLogEntity>)

    @Query("SELECT * FROM set_logs WHERE sessionId = :sessionId ORDER BY timestamp")
    suspend fun logsForSession(sessionId: Long): List<SetLogEntity>

    @Query("SELECT * FROM set_logs WHERE exerciseName = :name AND warmup = 0 ORDER BY timestamp DESC LIMIT :limit")
    suspend fun lastLogsForName(name: String, limit: Int): List<SetLogEntity>

    @Query("SELECT * FROM set_logs ORDER BY timestamp")
    fun allLogsFlow(): Flow<List<SetLogEntity>>
}

@Dao
interface BodyWeightDao {
    @Insert
    suspend fun insert(w: BodyWeightEntity)

    @Query("SELECT * FROM body_weight ORDER BY date")
    fun allFlow(): Flow<List<BodyWeightEntity>>
}

@Database(
    entities = [
        LiveHr::class,
        PreviousPlan::class,
        PlanDayEntity::class,
        ExerciseEntity::class,
        ExerciseAlternativeEntity::class,
        WorkoutSessionEntity::class,
        SetLogEntity::class,
        BodyWeightEntity::class
    ],
    version = 8,
    exportSchema = false
)
abstract class FitPulseDatabase : RoomDatabase() {
    abstract fun exerciseDao(): ExerciseDao
    abstract fun sessionDao(): SessionDao
    abstract fun bodyWeightDao(): BodyWeightDao

    companion object {
        @Volatile private var INSTANCE: FitPulseDatabase? = null

        fun get(context: Context): FitPulseDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FitPulseDatabase::class.java,
                    "fitpulse.db"
                )
                    .addMigrations(object : androidx.room.migration.Migration(1, 2) {
                        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                            db.execSQL("UPDATE plan_days SET type='GYM', name=(SELECT name FROM plan_days WHERE id=4), durationMin=40 WHERE id=5")
                            db.execSQL("UPDATE plan_days SET type='REST', name='Отдых', durationMin=0 WHERE id=4")
                            db.execSQL("UPDATE exercises SET dayId=5 WHERE dayId=4")
                            db.execSQL("UPDATE workout_sessions SET dayId=5 WHERE dayId=4 AND finishedAt IS NULL")
                            db.execSQL("ALTER TABLE exercises ADD COLUMN partnerId INTEGER")
                            db.execSQL("ALTER TABLE exercises ADD COLUMN restSec INTEGER")
                            db.execSQL("CREATE TABLE previous_plan (id INTEGER NOT NULL PRIMARY KEY, payload TEXT NOT NULL)")
                            for (column in listOf("exerciseId", "beganAt", "restBeforeSec", "avgHr", "maxHr", "samples")) {
                                db.execSQL("ALTER TABLE set_logs ADD COLUMN $column INTEGER")
                            }
                        }
                    })
                    .addMigrations(object : androidx.room.migration.Migration(2, 3) {
                        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                            db.execSQL("CREATE TABLE live_hr (sessionId INTEGER NOT NULL, time INTEGER NOT NULL, bpm INTEGER NOT NULL, PRIMARY KEY(sessionId, time))")
                        }
                    })
                    .addMigrations(object : androidx.room.migration.Migration(3, 4) {
                        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                            db.execSQL("ALTER TABLE workout_sessions ADD COLUMN exportKey TEXT")
                            db.execSQL("ALTER TABLE workout_sessions ADD COLUMN exportState TEXT")
                        }
                    })
                    .addMigrations(object : androidx.room.migration.Migration(4, 5) {
                        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                            db.execSQL("ALTER TABLE workout_sessions ADD COLUMN sport TEXT")
                            db.execSQL("ALTER TABLE workout_sessions ADD COLUMN planName TEXT")
                            db.execSQL("UPDATE workout_sessions SET sport=CASE WHEN dayId=2 THEN 'TENNIS' ELSE 'GYM' END, planName=CASE WHEN dayId=4 THEN 'Силовая · Б' ELSE (SELECT name FROM plan_days WHERE id=workout_sessions.dayId) END")
                        }
                    })
                    .addMigrations(object : androidx.room.migration.Migration(5, 6) {
                        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                            db.execSQL("ALTER TABLE workout_sessions ADD COLUMN effort INTEGER")
                            db.execSQL("ALTER TABLE workout_sessions ADD COLUMN gameNote TEXT")
                        }
                    })
                    .addMigrations(object : androidx.room.migration.Migration(6, 7) {
                        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                            db.execSQL("ALTER TABLE workout_sessions ADD COLUMN pulseSummary TEXT")
                        }
                    })
                    .addMigrations(object : androidx.room.migration.Migration(7, 8) {
                        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                            db.execSQL("ALTER TABLE workout_sessions ADD COLUMN shortMinutes INTEGER")
                            db.execSQL("ALTER TABLE set_logs ADD COLUMN muscleGroup TEXT")
                            db.execSQL("ALTER TABLE set_logs ADD COLUMN warmup INTEGER NOT NULL DEFAULT 0")
                        }
                    })
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
