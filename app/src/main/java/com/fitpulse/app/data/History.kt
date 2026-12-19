package com.fitpulse.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class HistoryEdit(val session: WorkoutSessionEntity, val logs: List<SetLogEntity>)

fun editHistory(original: WorkoutSessionEntity, date: LocalDate, minutes: Int, logs: List<SetLogEntity>,
                zone: ZoneId = ZoneId.systemDefault()): HistoryEdit? {
    val end = original.finishedAt ?: return null
    if (minutes !in 0..10080 || logs.any {
            it.sessionId != original.id || it.exerciseName.isBlank() || it.reps < 1 ||
                !it.weightKg.isFinite() || it.weightKg < 0
        }) return null
    val days = ChronoUnit.DAYS.between(LocalDate.parse(original.date), date)
    val start = Instant.ofEpochMilli(original.startedAt).atZone(zone).plusDays(days).toInstant().toEpochMilli()
    val shift = start - original.startedAt
    val finish = if (original.durationMin == minutes) end + shift else start + minutes * 60_000L
    if (logs.any { it.timestamp + shift > finish }) return null
    return HistoryEdit(original.copy(date = date.toString(), durationMin = minutes, startedAt = start, finishedAt = finish),
        logs.map { it.copy(exerciseName = it.exerciseName.trim(), timestamp = it.timestamp + shift,
            beganAt = it.beganAt?.plus(shift)) })
}
