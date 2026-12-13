package com.fitpulse.app.data

import androidx.room.withTransaction
import com.google.gson.Gson

private data class Snapshot(val rows: List<ExerciseEntity>, val alternatives: List<ExerciseAlternativeEntity>)

class ProgramStore(private val db: FitPulseDatabase) {
    private val dao = db.exerciseDao()
    private val gson = Gson()

    suspend fun replace(rows: List<ExerciseEntity>?, restore: Boolean) = db.withTransaction {
        if (db.sessionDao().activeSession() != null) return@withTransaction false
        val old = listOf(1L, 5L).flatMap { dao.exercisesForDay(it) }
        val snapshot = Snapshot(old, old.flatMap { dao.alternativesFor(it.id) })
        val previous = if (restore) {
            val backup = dao.backup() ?: return@withTransaction false
            gson.fromJson(backup.payload, Snapshot::class.java)
        } else null
        dao.backup(PreviousPlan(payload = gson.toJson(snapshot)))
        old.forEach {
            dao.clearAlternatives(it.id)
            dao.deleteExercise(it)
        }
        when {
            previous != null -> {
                previous.rows.forEach { dao.insertExercise(it) }
                previous.alternatives.forEach { dao.insertAlternative(it) }
            }
            rows == null -> Training.install(dao)
            else -> {
                val ids = rows.associate { it.id to dao.insertExercise(it.copy(id = 0, partnerId = null)) }
                rows.forEach { row ->
                    val saved = row.copy(id = ids.getValue(row.id), partnerId = row.partnerId?.let(ids::getValue))
                    dao.updateExercise(saved)
                    Training.alternatives(saved).forEach { dao.insertAlternative(it) }
                }
            }
        }
        true
    }
}
