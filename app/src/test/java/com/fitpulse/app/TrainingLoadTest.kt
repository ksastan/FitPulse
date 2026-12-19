package com.fitpulse.app

import androidx.health.connect.client.records.ExerciseSessionRecord as Exercise
import com.fitpulse.app.data.*
import com.fitpulse.app.health.*
import com.fitpulse.link.Sport
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class TrainingLoadTest {
    private fun sample(s: Int, bpm: Int) = Instant.ofEpochSecond(s.toLong()) to bpm
    private fun set(id: Long, start: Long, end: Long) =
        SetLogEntity(id, 1, "Жим", 1, 8, 40.0, end * 1000, beganAt = start * 1000)
    private fun session(sport: Sport, minutes: Int, effort: Int?) =
        ActivityEntry(sport.healthType, Instant.EPOCH, Instant.ofEpochSecond(minutes * 60L),
            minutes, null, null, effort)

    @Test fun compendiumAndSubjectiveLoad() {
        val tennis = session(Sport.TENNIS, 60, 7)
        val lifting = session(Sport.GYM, 40, 6)
        assertEquals(408.0, tennis.metMinutes!!, 0.001)
        assertEquals(140.0, lifting.metMinutes!!, 0.001)
        assertEquals(7.3, estimatedMet(Exercise.EXERCISE_TYPE_SQUASH))
        assertEquals(4.0, estimatedMet(Exercise.EXERCISE_TYPE_VOLLEYBALL))
        val report = LoadReport(listOf(tennis, lifting, session(Sport.CARDIO, 90, null)), emptyList(), null)
        assertEquals(2, report.estimates.size)
        assertEquals(listOf(420.0, 240.0), report.ratings)
        assertNull(report.breakdown)
        assertEquals(3.5, tennis.copy(end = Instant.ofEpochSecond(30)).sessionRpe)
    }

    @Test fun zonesUseActualTimeAndRecalculateWithoutSamples() {
        val histogram = PulseProfile(mapOf(99 to 60000L, 100 to 60000L, 120 to 60000L,
            140 to 60000L, 160 to 60000L, 180 to 60000L, 205 to 60000L))
        val z = zones(listOf(histogram), 200)
        assertEquals(listOf(60000L,60000L,60000L,60000L,60000L,120000L), z.ms)
        assertEquals(20.0, z.trimp!!, 0.0001)
        assertEquals(91, boundary(181, 1))
        assertEquals(0L, zones(listOf(histogram), 181).ms[0])
        assertEquals(0.0, zones(listOf(PulseProfile(mapOf(90 to 60000L))), 200).trimp)
        assertNull(zones(emptyList(), 200).trimp)
    }

    @Test fun gapsDuplicatesAndPostWorkoutTimeAreExcluded() {
        val data = listOf(sample(60, 110), sample(0, 160), sample(0, 170), sample(10, 180),
            sample(11, 0), sample(55, 120), sample(65, 98), sample(66, 116), sample(12, 135))
        val profile = pulseProfile(0, 60_000, data)
        assertEquals(mapOf(160 to 10000L, 180 to 2000L, 120 to 5000L), profile.millis)
        assertEquals(17000L, profile.coverage)
        assertNull(pulseProfile(0, 60_000, listOf(sample(1, 140))).encode())
    }

    @Test fun recoveryIsRelativeToStopAndKeepsSignedChanges() {
        val profile = pulseProfile(0, 120_000, listOf(sample(10, 189), sample(118, 150),
            sample(175, 140), sample(181, 124), sample(239, 154)))
        assertEquals(26, profile.recovery?.drop60)
        assertEquals(-4, profile.recovery?.drop120)
        assertNull(pulseProfile(0,120_000,listOf(sample(104,150),sample(180,120))).recovery)
        assertNull(pulseProfile(0,120_000,listOf(sample(120,150),sample(186,120))).recovery)
        assertNull(pulseProfile(0,120_000,listOf(sample(120,150),sample(179,120)), until = 179000).recovery)
    }

    @Test fun setsNeverBorrowPulseFromNextSet() {
        val logs = listOf(set(1, 0, 30), set(2, 75, 120), set(3, 210, 250))
        val profile = pulseProfile(0, 250_000, listOf(sample(30, 170), sample(90, 142),
            sample(120, 157), sample(180, 118), sample(240, 145), sample(250, 162),
            sample(310, 127), sample(370, 119)), logs)
        assertNull(profile.sets[1L])
        assertEquals(39, profile.sets[2L]?.drop60)
        assertNull(profile.sets[2L]?.drop120)
        assertEquals(43, profile.sets[3L]?.drop120)
        assertEquals(35, profile.recovery?.drop60)
        assertEquals(profile, PulseProfile.decode(profile.encode()))
    }

    @Test fun supplementalPulseNeverCountsSameTimelineTwice() {
        val watch = PulseProfile(mapOf(120 to 10_000L), Recovery(150, 128, null))
        val health = PulseProfile(mapOf(122 to 20_000L), Recovery(150, 125, 115))
        val full = watch.supplementedBy(health)
        assertEquals(20_000L, full.coverage)
        assertEquals(22, full.recovery?.drop60)
        assertEquals(35, full.recovery?.drop120)
        assertEquals(watch.recovery, watch.supplementedBy(health.copy(recovery = Recovery(165, 119, 105))).recovery)
    }

    @Test fun healthCopyAndUnratedExternalStayDistinct() {
        val local = WorkoutSessionEntity(10, 1, "2026-02-01", 1000, 601000, 10,
            exportKey = "match", sport = "GYM", effort = 5)
        val own = WatchWorkout("FitPulse", Instant.ofEpochSecond(1), Instant.ofEpochSecond(601),
            120, null, 150, Sport.GYM.healthType, "app", "fitpulse-match-session", "a")
        val external = own.copy(id = "b", origin = "samsung", clientId = null, exerciseType = Sport.SQUASH.healthType,
            startTime = Instant.ofEpochSecond(700), endTime = Instant.ofEpochSecond(1300))
        val rows = activitySummary(listOf(local), listOf(own, external), 7, Instant.ofEpochSecond(1400), ZoneOffset.UTC).entries
        assertEquals(2, rows.size)
        assertEquals(10L, rows.last().localId)
        val report = LoadReport(rows, emptyList(), 190)
        assertEquals(108.0, report.estimates.sum(), 0.001)
        assertEquals(listOf(50.0), report.ratings)
        assertNull(report.breakdown?.trimp)
    }
}
