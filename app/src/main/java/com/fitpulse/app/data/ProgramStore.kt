package com.fitpulse.app.data

import com.fitpulse.link.Sport

import androidx.room.withTransaction
import com.google.gson.Gson

private data class Snapshot(
    val rows: List<ExerciseEntity>,
    val alternatives: List<ExerciseAlternativeEntity>,
    // Backups from 2.3 and earlier stored exercises only.
    val days: List<PlanDayEntity>? = null
)

/** Day IDs stay fixed when the user swaps weekdays. Draft-only exercises use negative IDs. */
data class ProgramDraft(val days: List<PlanDayEntity>, val rows: List<ExerciseEntity>) {
    fun forDay(id: Long) = rows.filter { it.dayId == id }

    fun change(day: PlanDayEntity) = copy(days = days.map { if (it.id == day.id) day else it })

    fun assign(day: PlanDayEntity, type: String): ProgramDraft {
        if (type == day.type) return this
        return change(when (type) {
            "GYM" -> PlanDayEntity(day.id, type, "Силовая", 40)
            "REST" -> PlanDayEntity(day.id, "REST", "Отдых", 0)
            else -> PlanDayEntity(day.id, type, Sport.from(type)?.title ?: return this, 60)
        })
    }

    fun add(row: ExerciseEntity): ProgramDraft {
        val id = minOf(rows.minOfOrNull { it.id } ?: 0L, 0L) - 1
        return copy(rows = rows + row.copy(id = id, partnerId = null))
    }

    fun remove(id: Long) = copy(rows = rows.filterNot { it.id == id }.map {
        if (it.partnerId == id) it.copy(partnerId = null) else it
    })

    // Keep hidden rows when going back a step, discard them only on confirmation.
    fun selectedRows() = days.filter { it.type == "GYM" }.flatMap { day ->
        forDay(day.id).mapIndexed { index, row -> row.copy(orderIndex = index) }
    }

    fun valid(): Boolean {
        if (days.map { it.id }.sorted() != (1L..7L).toList() || days.none { it.type != "REST" }) return false
        val selected = selectedRows()
        if (selected.distinctBy { it.id }.size != selected.size) return false
        val paired = mutableSetOf<Long>()
        return days.all { day ->
            val list = forDay(day.id)
            day.name.isNotBlank() && (day.type == "REST" || Sport.from(day.type) != null) &&
                (day.type == "REST" || day.durationMin in 5..240) &&
                (day.type != "GYM" || (list.isNotEmpty() && list.all { row ->
                    row.name.isNotBlank() && row.setsTarget > 0 && row.repsMin in 1..row.repsMax &&
                        (row.partnerId == null || (list.any { it.id == row.partnerId } &&
                            paired.add(row.id) && paired.add(row.partnerId)))
                }))
        }
    }
}

class ProgramStore(private val db: FitPulseDatabase) {
    private val dao = db.exerciseDao()
    private val gson = Gson()

    suspend fun replace(rows: List<ExerciseEntity>? = null, restore: Boolean = false,
                        draft: ProgramDraft? = null) = db.withTransaction {
        if (db.sessionDao().activeSession() != null) return@withTransaction false
        val days = dao.allDays()
        val old = days.flatMap { dao.exercisesForDay(it.id) }
        val snapshot = Snapshot(old, old.flatMap { dao.alternativesFor(it.id) }, days)
        val previous = if (restore) {
            val backup = dao.backup() ?: return@withTransaction false
            gson.fromJson(backup.payload, Snapshot::class.java)
        } else null
        val next = when {
            previous != null -> null
            draft != null -> draft
            rows != null -> ProgramDraft(days, rows)
            else -> return@withTransaction false
        }
        if (next != null && !next.valid()) return@withTransaction false
        dao.backup(PreviousPlan(payload = gson.toJson(snapshot)))
        old.forEach {
            dao.clearAlternatives(it.id)
            dao.deleteExercise(it)
        }
        if (previous != null) {
            previous.days?.forEach { dao.updateDay(it) }
            previous.rows.forEach { dao.insertExercise(it) }
            previous.alternatives.forEach { dao.insertAlternative(it) }
        } else {
            requireNotNull(next)
            next.days.forEach { dao.updateDay(it) }
            val selected = next.selectedRows()
            val ids = selected.associate { it.id to dao.insertExercise(it.copy(id = 0, partnerId = null)) }
            selected.forEach { row ->
                val saved = row.copy(id = ids.getValue(row.id), partnerId = row.partnerId?.let(ids::getValue))
                dao.updateExercise(saved)
                val original = old.firstOrNull { it.dayId == row.dayId && it.muscleGroup == row.muscleGroup &&
                    (if (draft == null) it.name == row.name else it.id == row.id) }
                val alts = if (original == null) Training.alternatives(saved)
                    else snapshot.alternatives.filter { it.exerciseId == original.id && !it.name.equals(row.name, true) }
                alts.forEach { dao.insertAlternative(it.copy(id = 0, exerciseId = saved.id)) }
            }
        }
        true
    }
}
