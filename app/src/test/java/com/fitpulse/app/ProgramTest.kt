package com.fitpulse.app

import androidx.health.connect.client.records.ExerciseSessionRecord
import com.fitpulse.app.ai.Coach
import com.fitpulse.app.data.*
import com.fitpulse.app.health.HealthExport
import org.junit.Assert.*
import org.junit.Test

class ProgramTest {
    private val days = (1L..7L).map { PlanDayEntity(it, "REST", "Отдых", 0) }
    private val empty = ProgramDraft(days, emptyList())

    @Test fun startFromBlankAndSwitchTypes() {
        assertFalse(empty.valid())
        val tennis = empty.assign(days[4], "TENNIS")
        assertTrue(tennis.valid())
        val gym = tennis.assign(days[1], "GYM")
        assertFalse(gym.valid())
        val selected = gym.add(Training.exercise(2, "Ноги", 0, 2, 10, 12))
        assertTrue(selected.valid())
        val removed = selected.assign(selected.days[1], "REST")
        assertTrue(removed.selectedRows().isEmpty())
        assertEquals(1, removed.assign(removed.days[1], "GYM").selectedRows().size)
        assertTrue(empty.rows.isEmpty())
    }

    @Test fun targetsAndAlternatives() {
        val legs = Training.week.filter { it.muscleGroup == "Ноги" }
        assertEquals(listOf("Жим ногами", "Сгибание ног сидя в тренажёре"), legs.map { it.name })
        assertTrue(legs.all { it.dayId == 5L && it.setsTarget == 2 && it.equipment == "MACHINE" })
        assertTrue(Training.alternatives(legs.last()).all { it.name.startsWith("Сгибание") })
        val shoulder = Training.week.single { it.muscleGroup == "Плечи" }
        assertEquals("Подъём гантелей в стороны", shoulder.name)
        assertEquals(1L, shoulder.dayId)
        assertEquals(2, shoulder.setsTarget)
    }

    @Test fun pairIntegrity() {
        val gym = empty.assign(days[2], "GYM")
        val ex = Training.week.first().copy(dayId = 3, id = 100, partnerId = 101)
        val pair = gym.copy(rows = listOf(ex, ex.copy(id = 101, partnerId = null)))
        assertTrue(pair.valid())
        assertNull(pair.remove(101).rows.single().partnerId)
        assertFalse(gym.copy(rows = listOf(ex)).valid())
        assertFalse(pair.copy(rows = pair.rows + ex.copy(id = 102)).valid())
    }

    @Test fun aiUsesActualDays() {
        val keys = linkedMapOf("Вт" to 3L, "Ср" to 2L, "Сб" to 5L)
        val example = Coach.formatFor(keys.keys.toList()).substringAfter("вместо null дай объект ").substringBefore("\n")
        val response = """{"analysis":"Ок","correctedProgram":$example}"""
        assertEquals(keys.values.toList(), Coach.parse(response, keys).exercises.map { it.dayId })
        assertTrue(runCatching { Coach.parse(response.replace("Сб", "Пт"), keys) }.isFailure)
        assertFalse(Coach.formatFor(emptyList()).contains("вместо null"))
    }

    @Test fun historyKeepsSportIndependentOfTemplateId() {
        val session = WorkoutSessionEntity(12, 2, "2026-01-01", 100, 60100, 1, sport = "GYM", exportKey = "a")
        fun exported(row: WorkoutSessionEntity) =
            (HealthExport.records(row, emptyList()).first() as ExerciseSessionRecord).exerciseType
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, exported(session))
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_TENNIS, exported(session.copy(dayId = 4, sport = "TENNIS")))
    }
}
