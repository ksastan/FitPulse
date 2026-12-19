package com.fitpulse.app

import com.fitpulse.app.ai.Coach
import com.fitpulse.app.data.*
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class TrainingTest {
    private val set = SetLogEntity(sessionId = 1, exerciseName = "Жим", setIndex = 1,
        reps = 8, weightKg = 50.0, beganAt = 100, timestamp = 200)

    @Test fun pulseExcludesRest() {
        val result = set.withPulse(listOf(99L to 70, 100L to 125, 199L to 135, 200L to 170)
            .map { Instant.ofEpochMilli(it.first) to it.second })
        assertEquals(130, result.avgHr)
        assertEquals(135, result.maxHr)
        assertEquals(2, result.samples)
        assertEquals(result, result.withPulse(emptyList()))
    }

    @Test fun noInventedPulse() {
        assertNull(set.copy(beganAt = null).withPulse(listOf(Instant.ofEpochMilli(110) to 140)).avgHr)
        assertNull(set.withPulse(emptyList()).maxHr)
    }

    @Test fun supersetOnlyWhenSecondIsDue() {
        assertTrue(nextInPair(1, 0, 2))
        assertFalse(nextInPair(1, 1, 2))
        assertFalse(nextInPair(3, 2, 2))
    }

    @Test fun template() {
        assertEquals(listOf(1L,5L), Training.week.map { it.dayId }.distinct())
        assertEquals(10, Training.week.size)
        Training.week.forEach { e ->
            val names = Training.alternatives(e).map { it.name }
            assertEquals(3, names.distinct().size)
            assertFalse(names.contains(e.name))
        }
    }

    private val day = """{"name":"Пн","exercises":[{"name":"Жим","muscle":"Грудь","equipment":"BARBELL","target":"3 × 6–8","superset":"","restSec":120,"note":""}]}"""
    private val friday = day.replace("Пн", "Пт")
    private val reply = """{"analysis":"Продолжай","correctedProgram":{"days":[$day,$friday]}}"""

    @Test fun planFromAI() {
        val result = Coach.parse(reply)
        assertEquals(listOf(1L, 5L), result.exercises.map { it.dayId })
        assertEquals(6, result.exercises.first().repsMin)
        assertEquals(120, result.exercises.last().restSec)
        assertTrue(Coach.parse("""{"analysis":"Без изменений","correctedProgram":null}""").exercises.isEmpty())
    }

    @Test fun promptExamplesAreImportable() {
        val example = Coach.formatFor(listOf("Пн", "Пт")).substringAfter("вместо null дай объект ").substringBefore("\n")
        assertEquals(listOf(1L,5L), Coach.parse("""{"analysis":"Ок","correctedProgram":$example}""").exercises.map { it.dayId })
        assertTrue(runCatching { Coach.parse(reply.replace("Пт", "Чт")) }.isFailure)
    }

    @Test fun importedSupersetLinksExactlyTwoRows() {
        val first = day.substringAfter("[").substringBeforeLast("]}")
        val pair = first.replace("\"superset\":\"\"", "\"superset\":\"Брусья\"") + "," +
            first.replace("Жим", "Брусья").replace("\"superset\":\"\"", "\"superset\":\"Жим\"")
        val rows = Coach.parse(reply.replaceFirst(first, pair)).exercises
        assertEquals(rows[1].id, rows[0].partnerId)
        assertNull(rows[1].partnerId)
        assertNull(rows[2].partnerId)
    }

    @Test fun rejectInvalidChanges() {
        listOf("{}",reply.replace("6–8","8–6"), reply.replace("120","-1"),
            reply.replace("Грудь","Неизвестно"),reply.replace("3 ×","30 ×"),
            reply.replace("$day,$friday", day),reply.replace("\"superset\":\"\"","\"superset\":\"Тяга\""))
            .forEach { assertTrue(runCatching { Coach.parse(it) }.isFailure) }
    }
}
