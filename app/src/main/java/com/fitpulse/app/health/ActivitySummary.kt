package com.fitpulse.app.health

import kotlin.math.roundToInt

import androidx.health.connect.client.records.ExerciseSessionRecord as Exercise
import com.fitpulse.app.data.WorkoutSessionEntity
import com.fitpulse.app.data.activitySport
import com.fitpulse.link.Sport
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

val Sport.healthType get() = when (this) {
    Sport.GYM -> Exercise.EXERCISE_TYPE_STRENGTH_TRAINING
    Sport.TENNIS -> Exercise.EXERCISE_TYPE_TENNIS
    Sport.SQUASH -> Exercise.EXERCISE_TYPE_SQUASH
    Sport.VOLLEYBALL -> Exercise.EXERCISE_TYPE_VOLLEYBALL
    Sport.RUNNING -> Exercise.EXERCISE_TYPE_RUNNING
    Sport.BIKING -> Exercise.EXERCISE_TYPE_BIKING
    Sport.WALKING -> Exercise.EXERCISE_TYPE_WALKING
    Sport.CARDIO -> Exercise.EXERCISE_TYPE_OTHER_WORKOUT
}

private fun normalized(type: Int) = when (type) {
    Exercise.EXERCISE_TYPE_WEIGHTLIFTING -> Sport.GYM.healthType
    Exercise.EXERCISE_TYPE_RUNNING_TREADMILL -> Sport.RUNNING.healthType
    Exercise.EXERCISE_TYPE_BIKING_STATIONARY -> Sport.BIKING.healthType
    else -> type
}

fun activityLabel(type: Int): String = when (type) {
    Exercise.EXERCISE_TYPE_SWIMMING_OPEN_WATER, Exercise.EXERCISE_TYPE_SWIMMING_POOL -> "Плавание"
    Exercise.EXERCISE_TYPE_SOCCER -> "Футбол"
    Exercise.EXERCISE_TYPE_TABLE_TENNIS -> "Настольный теннис"
    Exercise.EXERCISE_TYPE_BADMINTON -> "Бадминтон"
    Exercise.EXERCISE_TYPE_YOGA -> "Йога"
    Exercise.EXERCISE_TYPE_HIKING -> "Поход"
    Exercise.EXERCISE_TYPE_BASKETBALL -> "Баскетбол"
    Exercise.EXERCISE_TYPE_OTHER_WORKOUT -> "Другая тренировка"
    else -> Sport.entries.find { it.healthType == normalized(type) }?.title ?: "Прочие занятия"
}

data class ActivityEntry(
    val type: Int, val start: Instant, val end: Instant, val minutes: Int,
    val avgHr: Int?, val maxHr: Int?, val effort: Int? = null,
    val external: WatchWorkout? = null, val localId: Long? = null
) {
    val label get() = if (external == null && type == Sport.CARDIO.healthType) Sport.CARDIO.title else activityLabel(type)

    // Only reconcile independent recordings with nearly identical boundaries and the same sport.
    fun matches(other: ActivityEntry): Boolean {
        if (type != other.type || external?.origin == other.external?.origin) return false
        val overlap = Duration.between(maxOf(start, other.start), minOf(end, other.end)).toMillis()
        val span = Duration.between(minOf(start, other.start), maxOf(end, other.end)).toMillis()
        return overlap > 0 && overlap >= span * 0.9 &&
            abs(Duration.between(start, other.start).toMillis()) <= 90_000 &&
            abs(Duration.between(end, other.end).toMillis()) <= 90_000
    }
}

data class ActivitySummary(val entries: List<ActivityEntry>, val activeDays: Int) {
    val minutes = entries.sumOf { it.minutes }
    val bySport = entries.groupBy { it.label }
    val rated = entries.filter { it.effort != null }
    val load = rated.sumOf { requireNotNull(it.sessionRpe) }.roundToInt()
}

fun activitySummary(
    sessions: List<WorkoutSessionEntity>, workouts: List<WatchWorkout>, days: Int,
    now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()
): ActivitySummary {
    require(days > 0)
    val from = now.atZone(zone).toLocalDate().minusDays(days - 1L).atStartOfDay(zone).toInstant()
    val exported = sessions.mapNotNull { it.exportKey?.let { key -> "fitpulse-$key-session" } }.toSet()
    val entries = sessions.mapNotNull { s ->
        val end = Instant.ofEpochMilli(s.finishedAt ?: return@mapNotNull null)
        val start = Instant.ofEpochMilli(s.startedAt)
        if (start < from || end > now || end <= start) return@mapNotNull null
        ActivityEntry(s.activitySport.healthType, start, end, s.durationMin, s.avgHr, s.maxHr, s.effort, localId = s.id)
    }.toMutableList()
    val seen = mutableSetOf<String>()
    for (w in workouts) {
        if (w.startTime < from || w.endTime > now || w.endTime <= w.startTime) continue
        if (w.clientId in exported || (w.id.isNotBlank() && !seen.add(w.id))) continue
        val candidate = ActivityEntry(normalized(w.exerciseType), w.startTime, w.endTime,
            Duration.between(w.startTime, w.endTime).toMinutes().toInt(), w.avgHr, w.maxHr, external = w)
        val index = entries.indexOfFirst { it.matches(candidate) }
        if (index < 0) entries.add(candidate) else {
            val first = entries[index]
            entries[index] = first.copy(avgHr = first.avgHr ?: w.avgHr, maxHr = first.maxHr ?: w.maxHr)
        }
    }
    return ActivitySummary(entries.sortedByDescending { it.start }, entries.map { it.start.atZone(zone).toLocalDate() }.distinct().size)
}
