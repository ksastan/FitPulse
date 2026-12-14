package com.fitpulse.app

import androidx.health.connect.client.records.ExerciseSessionRecord as Exercise
import com.fitpulse.app.data.*
import com.fitpulse.app.health.*
import com.fitpulse.link.Command
import com.fitpulse.link.Sport
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class ActivityTest {
    private val now = Instant.parse("2026-03-30T12:00:00Z")
    private val zone = ZoneId.of("Europe/Berlin")
    private val start = now.minusSeconds(7200)
    private val local = WorkoutSessionEntity(1, 2, "2026-03-30", start.toEpochMilli(),
        start.plusSeconds(3600).toEpochMilli(), 60, sport = "SQUASH", exportKey = "abc", effort = 7)

    private fun external(id: String, time: Instant = start, sport: Sport = Sport.SQUASH) =
        WatchWorkout("Игра", time, time.plusSeconds(3600), 131, null, 163, sport.healthType, "health", null, id)

    private fun summary(vararg rows: WatchWorkout, sessions: List<WorkoutSessionEntity> = listOf(local)) =
        activitySummary(sessions, rows.toList(), 7, now, zone)

    @Test fun cardioTypesPersistAndExport() {
        val days = (1L..7L).map { PlanDayEntity(it, "REST", "Отдых", 0) }
        val empty = ProgramDraft(days, emptyList())
        for (sport in Sport.cardioTypes) {
            val plan = empty.assign(days[2], sport.name)
            assertTrue(plan.valid())
            assertTrue(plan.days[2].isCardio)
            val row = local.copy(sport = sport.name, gameNote = "Личная заметка")
            val exercise = HealthExport.records(row, emptyList()).first() as Exercise
            assertEquals(sport.healthType, exercise.exerciseType)
            assertNull(exercise.notes)
        }
        assertEquals(Exercise.EXERCISE_TYPE_VOLLEYBALL, Sport.VOLLEYBALL.healthType)
        assertEquals(Exercise.EXERCISE_TYPE_SQUASH, Sport.SQUASH.healthType)
        assertEquals(Sport.TENNIS, local.copy(sport = null).activitySport)
        assertEquals(Sport.TENNIS, Command.parse("8/tennis".toByteArray())?.sport)
        assertEquals(Sport.GYM, Command.parse("8/strength".toByteArray())?.sport)
    }

    @Test fun ownExportExcludedEvenAfterLocalEdit() {
        val own = external("1", start.minusSeconds(86400)).copy(clientId = "fitpulse-abc-session")
        val result = summary(own)
        assertEquals(1, result.entries.size)
        assertEquals(60, result.minutes)
        assertEquals(420, result.load)
        assertEquals(0, summary(own, sessions = listOf(local.copy(startedAt = start.minusSeconds(864000).toEpochMilli()))).minutes)
    }

    @Test fun simultaneousSourcesMergeOnlyCloseSameSport() {
        val samsung = external("1", start.plusSeconds(35))
        val result = summary(samsung, samsung, external("2", start, Sport.TENNIS), external("3", start.minusSeconds(3700)))
        assertEquals(3, result.entries.size)
        assertEquals(1, result.activeDays)
        assertEquals(180, result.minutes)
        assertEquals(2, result.bySport.getValue("Сквош").size)
        assertEquals(163, result.entries.single { it.external == null }.maxHr)
        assertEquals(1, result.rated.size)
        assertEquals(2, summary(external("4", start.plusSeconds(110))).entries.size)
        assertEquals(1, summary(samsung, samsung.copy(id = "5", origin = "mirror"), sessions = emptyList()).entries.size)
    }

    @Test fun localCalendarIncludesTodayAndSixPreviousDatesAcrossDst() {
        val boundary = Instant.parse("2026-03-23T23:00:00Z")
        val rows = listOf(external("a", boundary), external("b", boundary.minusSeconds(1)), external("c", now))
        val result = activitySummary(listOf(local, local.copy(finishedAt = null)), rows, 7, now, zone)
        assertEquals(2, result.entries.size)
        assertEquals(2, result.activeDays)
        assertEquals(3, activitySummary(listOf(local), rows, 30, now, zone).entries.size)
    }

    @Test fun noLimitOrPulseRequirement() {
        val rows = (1L..25L).map { external("$it", start.minusSeconds(4000 * it), Sport.VOLLEYBALL)
            .copy(avgHr = null, maxHr = null) }
        val result = activitySummary(emptyList(), rows, 7, now, zone)
        assertEquals(1500, result.minutes)
        assertEquals(25, result.bySport.getValue("Волейбол").size)
        assertTrue(result.rated.isEmpty())
        assertNull(result.entries.first().avgHr)
    }
}
