package com.fitpulse.app.health

import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import com.fitpulse.app.data.LiveHr
import com.fitpulse.app.data.WorkoutSessionEntity
import java.time.Instant
import java.time.ZoneId

/** Only phone workouts and the paired watch's original samples are eligible for export. */
object HealthExport {
    const val PENDING = "pending"
    const val DENIED = "permission"
    const val FAILED = "failed"
    const val SENT = "sent"
    const val SESSION_ONLY = "session_only"
    const val BUSY = "external"
    const val RETENTION = 7L * 24 * 60 * 60 * 1000

    val exercise = HealthPermission.getWritePermission(ExerciseSessionRecord::class)
    val pulse = HealthPermission.getWritePermission(HeartRateRecord::class)
    val permissions = setOf(exercise, pulse)

    fun retryable(state: String?) = state == PENDING || state == DENIED || state == FAILED

    fun initialState(busy: Boolean, hasSamples: Boolean) = if (busy && !hasSamples) BUSY else PENDING

    fun records(
        session: WorkoutSessionEntity,
        points: List<LiveHr>,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<Record> {
        val key = requireNotNull(session.exportKey)
        val start = Instant.ofEpochMilli(session.startedAt)
        val finish = requireNotNull(session.finishedAt)
        val end = Instant.ofEpochMilli(finish)
        val tennis = session.dayId == 2L // Stable template ID, including after a weekday move.
        val samples = points.asSequence().filter {
            it.sessionId == session.id && it.time in session.startedAt until finish && it.bpm in 1..300
        }.distinctBy { it.time }.sortedBy { it.time }.map {
            HeartRateRecord.Sample(Instant.ofEpochMilli(it.time), it.bpm.toLong())
        }.toList()

        fun metadata(suffix: String, device: Int) = Metadata(
            clientRecordId = "fitpulse-$key-$suffix", clientRecordVersion = 1,
            recordingMethod = Metadata.RECORDING_METHOD_ACTIVELY_RECORDED, device = Device(type = device)
        )
        return buildList {
            add(ExerciseSessionRecord(
                startTime = start, startZoneOffset = zone.rules.getOffset(start),
                endTime = end, endZoneOffset = zone.rules.getOffset(end),
                exerciseType = if (tennis) ExerciseSessionRecord.EXERCISE_TYPE_TENNIS
                    else ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
                title = if (tennis) "Теннис · FitPulse" else "Силовая тренировка · FitPulse",
                metadata = metadata("session", Device.TYPE_PHONE)
            ))
            // Bound individual series and keep their time ranges disjoint across retries.
            val groups = samples.chunked(500)
            groups.forEachIndexed { index, group ->
                val from = if (index == 0) start else group.first().time
                val until = groups.getOrNull(index + 1)?.first()?.time ?: end
                add(HeartRateRecord(from, zone.rules.getOffset(from), until, zone.rules.getOffset(until),
                    group, metadata("hr-$index", Device.TYPE_WATCH)))
            }
        }
    }

    suspend fun send(session: WorkoutSessionEntity, points: List<LiveHr>, granted: Set<String>,
                     insert: suspend (List<Record>) -> Unit): String {
        if (!retryable(session.exportState)) return requireNotNull(session.exportState)
        val batch = records(session, points)
        if (exercise !in granted || (batch.size > 1 && pulse !in granted)) return DENIED
        insert(batch)
        return if (batch.size > 1) SENT else SESSION_ONLY
    }
}
