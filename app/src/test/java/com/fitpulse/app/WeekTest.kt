package com.fitpulse.app

import com.fitpulse.app.data.*
import com.fitpulse.app.health.*
import com.fitpulse.link.Sport
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class WeekTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val monday = LocalDate.parse("2026-03-23")
    private val start = monday.atStartOfDay(zone).toInstant()
    private val now = monday.plusWeeks(1).atStartOfDay(zone).toInstant()
    private val minute = MINUTE_MS
    private fun entry(id: Long, at: Instant = start, sport: Sport = Sport.TENNIS) =
        ActivityEntry(sport.healthType, at, at.plusSeconds(3600), 60, 170, 190, localId = id)
    private fun week(vararg rows: ActivityEntry, profiles: Map<ActivityEntry, PulseProfile> = emptyMap(),
                     manual: Map<ActivityEntry, Intensity> = emptyMap(), working: Set<Long> = emptySet()) =
        weeklyActivity(rows.toList(), profiles, 200, manual, working, monday, now, zone)

    @Test fun noGuessFromPeakAverageOrSport() {
        val row = entry(1)
        assertNull(week(row).cardio.single().intensity)
        assertNull(pulseIntensity(PulseProfile(mapOf(152 to minute)), null))
        assertTrue(week(row).incomplete)
        assertEquals(0, week(row).minutes)
    }

    @Test fun classifyBeforeRoundingAndSkipGaps() {
        val profile = PulseProfile(mapOf(127 to minute, 128 to minute, 153 to minute, 154 to 30_000L))
        val row = entry(1)
        val report = week(row, profiles = mapOf(row to profile))
        assertEquals(3L, report.minutes)
        assertEquals(147L, report.remaining)
        assertEquals(2 * minute, report.moderate)
        assertTrue(report.incomplete)
        val points = listOf(start to 170, start.plusSeconds(10) to 170, start.plusSeconds(21) to 170)
        val sparse = pulseProfile(start.toEpochMilli(), row.end.toEpochMilli(), points)
        assertEquals(10_000L, pulseIntensity(sparse, 200)?.vigorous)
    }

    @Test fun manualOverridesReplacePulseAndRespectBreaks() {
        val row = entry(1)
        val profiles = mapOf(row to PulseProfile(mapOf(165 to 60 * minute)))
        fun result(a: Long, b: Long) = week(row, profiles = profiles, manual = mapOf(row to Intensity(a * minute, b * minute)))
        assertEquals(60L, result(30, 15).minutes)
        assertEquals(0L, result(0, 0).minutes)
        assertFalse(result(45, 16).cardio.single().manual)
        assertEquals(120L, result(-1, 0).minutes)
        assertEquals(90L, result(60, 0).remaining)
    }

    @Test fun overlappingSportsCountOnlyOnce() {
        val a = entry(1)
        val b = entry(2, start.plusSeconds(1800), Sport.RUNNING)
        val c = entry(3, start.plusSeconds(900), Sport.SQUASH)
        val result = week(a,b,c, manual = listOf(a,b,c).associateWith { Intensity(0, it.durationMs) })
        assertEquals(180L, result.minutes)
        assertEquals(0L, result.remaining)
        assertEquals(90 * minute, result.vigorous)
    }

    @Test fun localWeekWithDaylightSavingsAndOvernightBoundary() {
        assertEquals(167L, (now.epochSecond - start.epochSecond) / 3600)
        val a = entry(1, start.minusSeconds(1800))
        val b = entry(2, now.minusSeconds(3600))
        val c = entry(3, now)
        val result = week(a, b, c, manual = listOf(a,b,c).associateWith { Intensity(it.durationMs, 0) })
        assertEquals(90L, result.minutes)
        assertEquals(2, result.cardio.size)
    }

    @Test fun localGymRequiresWorkAndCountsDistinctDays() {
        val rows = listOf(entry(1, start, Sport.GYM), entry(2, start.plusSeconds(7200), Sport.GYM),
            entry(3, start.plusSeconds(86400), Sport.GYM))
        val report = week(*rows.toTypedArray(), profiles = rows.associateWith { PulseProfile(mapOf(170 to minute)) },
            working = setOf(1,2))
        assertEquals(setOf(monday), report.strengthDays)
        assertTrue(report.cardio.isEmpty())
    }

    @Test fun importedStrengthHasNoInventedSets() {
        val local = WorkoutSessionEntity(1,1,monday.toString(),start.toEpochMilli(), start.plusSeconds(3600).toEpochMilli(),
            sport = "GYM", exportKey = "abc")
        val own = WatchWorkout("Workout",start,start.plusSeconds(3600),null,null,null,Sport.GYM.healthType,
            "FitPulse","fitpulse-abc-session","one")
        val other = own.copy(startTime = start.plusSeconds(86400), endTime = start.plusSeconds(90000),
            origin = "Other", clientId = null, id = "two")
        val rows = activitySummary(listOf(local), listOf(own, other, other), 30, now, zone).entries
        val report = week(*rows.toTypedArray(), working = setOf(1))
        assertEquals(2, report.strengthDays.size)
        assertEquals(1, report.externalStrength)
        assertTrue(completedWork(listOf(local),emptyList()).isEmpty())
    }

    @Test fun snapshotSurvivesEditsAndWarmupsAreExcluded() {
        val session = WorkoutSessionEntity(1,1,monday.toString(),100,200,sport = "GYM")
        val log = SetLogEntity(1,1,"Моя замена",1,10,10.0,150,muscleGroup = "Плечи")
        val work = completedWork(listOf(session,session.copy(id = 2, finishedAt = null),session.copy(id = 3,sport = "SQUASH")),
            listOf(log, log.copy(sessionId = 2), log.copy(sessionId = 3), log.copy(warmup = true),
                log.copy(muscleGroup = null), log.copy(muscleGroup = null, exerciseName = "Жим штанги лёжа")))
        val report = muscleReport(work, monday, monday)
        assertEquals(3, report.total)
        assertEquals(1, report.unknown)
        assertEquals(1, report.rows.first { it.group == "Плечи" }.sets)
        assertEquals(1, report.rows.first { it.group == "Руки" }.indirect)
    }

    @Test fun rollingTrendAndPlanCounts() {
        val plan = Training.week.map { MuscleWork(monday.plusDays(it.dayId - 1), it.name,it.muscleGroup,it.setsTarget) }
        val report = muscleReport(plan, monday, monday.plusDays(6))
        assertEquals(25,report.total)
        assertEquals(11,report.rows.first { it.group == "Спина" }.sets)
        assertEquals(2,report.rows.first { it.group == "Спина" }.days.size)
        val past = listOf(3,2,1).map { MuscleWork(monday.minusWeeks(it.toLong()), "Жим ногами", "Ноги", it) }
        val legs = muscleReport(plan + past, monday, monday.plusDays(4)).rows.first { it.group == "Ноги" }
        assertEquals(listOf(3,2,1,4),legs.trend)
        assertEquals(1,legs.days.size)
    }

    @Test fun shortenedSessionNeverChangesPlanOrDanglingPartners() {
        val full = Training.week.filter { it.dayId == 1L }.mapIndexed { i, e ->
            e.copy(id = i + 1L, partnerId = if (i == 0) 4L else null)
        }
        val short = shortSession(full,40)
        assertEquals(7,short.sumOf { it.setsTarget })
        assertEquals(12,full.sumOf { it.setsTarget })
        assertEquals(full.map { it.restSec },short.map { it.restSec })
        assertEquals(4L,short.first().partnerId)
        assertNull(shortSession(full,240).single().partnerId)
        assertEquals(full,shortSession(full,20))
    }
}
