package com.fitpulse.app

import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import com.fitpulse.app.data.LiveHr
import com.fitpulse.app.data.WorkoutSessionEntity
import com.fitpulse.app.health.HealthExport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class HealthExportTest {
    private val session = WorkoutSessionEntity(12, 5, "1970-01-01", 100, 60100, 1,
        exportKey = "session-a", exportState = HealthExport.PENDING)
    private val points = listOf(LiveHr(12, 60000, 148), LiveHr(12, 100, 132))

    @Test fun typesIntervalsAndOnlyOriginalSamples() {
        val records = HealthExport.records(session, points + points + listOf(
            LiveHr(12, 99, 123), LiveHr(12, 60100, 150), LiveHr(11, 120, 122), LiveHr(12, 130, 0)
        ), ZoneOffset.UTC)
        val workout = records[0] as ExerciseSessionRecord
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, workout.exerciseType)
        assertEquals(Instant.ofEpochMilli(100), workout.startTime)
        assertEquals(Instant.ofEpochMilli(60100), workout.endTime)
        val series = records[1] as HeartRateRecord
        assertEquals(listOf(132L, 148L), series.samples.map { it.beatsPerMinute })
        assertEquals(listOf(100L, 60000L), series.samples.map { it.time.toEpochMilli() })
        val tennis = HealthExport.records(session.copy(dayId = 2L, avgHr = 140), emptyList()).single()
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_TENNIS, (tennis as ExerciseSessionRecord).exerciseType)
    }

    @Test fun longSeriesWithStableIdsAndNoOverlaps() {
        val values = (100L..1200L).map { LiveHr(12, it, 105) }
        val records = HealthExport.records(session, values)
        assertEquals(4, records.size)
        val ids = records.map { it.metadata.clientRecordId }
        assertEquals(4, ids.distinct().size)
        assertEquals(ids, HealthExport.records(session, values.reversed()).map { it.metadata.clientRecordId })
        val groups = records.filterIsInstance<HeartRateRecord>()
        assertEquals(1101, groups.sumOf { it.samples.size })
        assertTrue(groups.zipWithNext().all { (a,b) -> a.endTime == b.startTime })
    }

    @Test fun noWritesWithoutBothGrantsWhenWatchSamplesExist() = runBlocking {
        for (access in listOf(emptySet(), setOf(HealthExport.exercise), setOf(HealthExport.pulse))) {
            assertEquals(HealthExport.DENIED, HealthExport.send(session, points, access) { fail() })
        }
        assertEquals(HealthExport.SESSION_ONLY, HealthExport.send(session, emptyList(),
            setOf(HealthExport.exercise)) { assertEquals(1, it.size) })
        assertEquals(HealthExport.SENT, HealthExport.send(session, points,
            HealthExport.permissions) { assertEquals(2, it.size) })
    }

    @Test fun avoidDuplicatesAndNeverReexportImportedPulse() = runBlocking {
        val busy = HealthExport.initialState(busy = true, hasSamples = false)
        assertEquals(HealthExport.BUSY, busy)
        assertEquals(HealthExport.PENDING, HealthExport.initialState(busy = true, hasSamples = true))
        for (state in listOf(busy, HealthExport.SENT, HealthExport.SESSION_ONLY)) {
            assertEquals(state, HealthExport.send(session.copy(exportState = state),
                points, HealthExport.permissions) { fail() })
        }
        assertFalse(HealthExport.retryable(null))
        assertTrue(HealthExport.retryable(HealthExport.FAILED))
        assertTrue(HealthExport.retryable(HealthExport.DENIED))
    }
}
