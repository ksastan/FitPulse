package com.fitpulse.app

import com.fitpulse.app.health.HealthAccess
import com.fitpulse.app.health.HealthMetric
import com.fitpulse.app.health.activitySummary

import android.content.Intent
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fitpulse.app.data.LiveHr
import com.fitpulse.app.data.WorkoutSessionEntity
import com.fitpulse.app.health.HealthConnectManager
import com.fitpulse.app.health.HealthExport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.util.UUID

/** Disposable API 35 emulator. A real Health Connect provider, with synthetic pulse data. */
@RunWith(AndroidJUnit4::class)
class HealthRoundTripTest {
    @Test fun writeReadAndRetry() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            runBlocking {
                val manager = HealthConnectManager(context)
                val client = HealthConnectClient.getOrCreate(context)
                assertTrue(manager.grantedPermissions().containsAll(HealthExport.permissions))
                val now = System.currentTimeMillis() - 10_000
                val key = UUID.randomUUID().toString()
                val session = WorkoutSessionEntity(1, 2, "test", now - 60_000, now, 1,
                    exportKey = key, exportState = HealthExport.PENDING)
                val points = listOf(LiveHr(1, now - 40000, 117), LiveHr(1, now - 10000, 153))
                repeat(2) { assertEquals(HealthExport.SENT, manager.export(session, points)) }
                val time = TimeRangeFilter.between(Instant.ofEpochMilli(now - 70000), Instant.now())
                val workout = client.readRecords(ReadRecordsRequest(ExerciseSessionRecord::class,
                    timeRangeFilter = time)).records.single { it.metadata.clientRecordId == "fitpulse-$key-session" }
                assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_TENNIS, workout.exerciseType)
                assertEquals(60000L, workout.endTime.toEpochMilli() - workout.startTime.toEpochMilli())
                val access = HealthAccess(manager.grantedPermissions())
                assertTrue(manager.exerciseSessions(30, HealthAccess()).isEmpty())
                val read = manager.exerciseSessions(30, access).single { it.clientId == "fitpulse-$key-session" }
                assertEquals(context.packageName, read.origin)
                assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_TENNIS, read.exerciseType)
                assertEquals(135, read.avgHr)
                assertEquals(153, read.maxHr)
                assertEquals(1, activitySummary(listOf(session), listOf(read), 7).entries.size)
                val onlyExercise = HealthAccess(setOf(HealthMetric.EXERCISE.permission))
                val withoutPulse = manager.exerciseSessions(30, onlyExercise).single { it.clientId == read.clientId }
                assertNull(withoutPulse.avgHr)
                assertEquals(1, activitySummary(emptyList(), listOf(withoutPulse), 7).minutes)
                val heart = client.readRecords(ReadRecordsRequest(HeartRateRecord::class,
                    timeRangeFilter = time)).records.single { it.metadata.clientRecordId == "fitpulse-$key-hr-0" }
                assertEquals(points.map { it.time }, heart.samples.map { it.time.toEpochMilli() }.sorted())
                assertEquals(listOf(117L, 153L), heart.samples.map { it.beatsPerMinute }.sorted())
            }
        } finally {
            activity.finish()
        }
    }
}
