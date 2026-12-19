package com.fitpulse.app.health

import androidx.health.connect.client.records.ExerciseSessionRecord as Exercise
import com.fitpulse.link.Sport
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

const val MINUTE_MS = 60_000L
const val WHO_MINUTES = 150

data class Intensity(val moderate: Long, val vigorous: Long) {
    val equivalent get() = moderate + 2 * vigorous
    fun fits(ms: Long) = moderate in 0..ms && vigorous in 0..(ms - moderate)
}

data class CountedActivity(
    val row: ActivityEntry, val intensity: Intensity?, val manual: Boolean,
    val measuredMs: Long, val excludedMs: Long
)

data class WeeklyActivity(val cardio: List<CountedActivity>, val strengthDays: Set<LocalDate>,
                          val externalStrength: Int) {
    val moderate = cardio.sumOf { it.intensity?.moderate ?: 0L }
    val vigorous = cardio.sumOf { it.intensity?.vigorous ?: 0L }
    val minutes = (moderate + vigorous * 2) / MINUTE_MS
    val remaining = (WHO_MINUTES - minutes).coerceAtLeast(0)
    val incomplete = cardio.any { it.intensity == null || !it.manual && it.measuredMs < it.row.durationMs }
}

val ActivityEntry.aerobic get() = when (type) {
    Sport.GYM.healthType, Exercise.EXERCISE_TYPE_YOGA -> false
    Exercise.EXERCISE_TYPE_OTHER_WORKOUT -> localId != null
    else -> estimatedMet(type) != null || type in setOf(Exercise.EXERCISE_TYPE_SWIMMING_OPEN_WATER,
        Exercise.EXERCISE_TYPE_SWIMMING_POOL, Exercise.EXERCISE_TYPE_HIKING)
}

fun pulseIntensity(profile: PulseProfile?, maxHr: Int?): Intensity? {
    if (profile == null || profile.coverage == 0L || maxHr == null || maxHr !in 100..250) return null
    var moderate = 0L
    var vigorous = 0L
    for ((bpm, ms) in profile.millis) {
        if (bpm * 100 >= 77 * maxHr) vigorous += ms
        else if (bpm * 100 >= 64 * maxHr) moderate += ms
    }
    return Intensity(moderate, vigorous)
}

// One owner per time interval. Saved pulse histograms have no timestamps.
// Subtract the most intense minutes first if we cannot locate an overlap.
fun weeklyActivity(
    entries: List<ActivityEntry>, profiles: Map<ActivityEntry, PulseProfile>, maxHr: Int?,
    manual: Map<ActivityEntry, Intensity>, strengthWithSets: Set<Long>,
    monday: LocalDate, now: Instant, zone: ZoneId = ZoneId.systemDefault()
): WeeklyActivity {
    val from = monday.atStartOfDay(zone).toInstant()
    val until = minOf(now, monday.plusDays(7).atStartOfDay(zone).toInstant())
    val week = entries.filter { it.end > from && it.end <= now && it.start < until && it.end > it.start }
    val strength = week.filter { it.type == Sport.GYM.healthType && it.start >= from &&
        (it.external != null || it.localId in strengthWithSets) }
    val claimed = mutableListOf<LongRange>()
    val rows = week.filter { it.aerobic }.sortedWith(
        compareByDescending<ActivityEntry> { manual[it]?.fits(it.durationMs) == true }
            .thenByDescending { profiles[it]?.coverage ?: 0L }
            .thenByDescending { it.localId != null }
    ).map { row ->
        val profile = profiles[row]
        val adjusted = manual[row]?.takeIf { it.fits(row.durationMs) }
        val value = adjusted ?: pulseIntensity(profile, maxHr)?.takeIf { it.fits(row.durationMs) }
        val start = maxOf(from, row.start).toEpochMilli()
        val end = minOf(until, row.end).toEpochMilli()
        // claimed is a disjoint union of half-open intervals.
        val overlap = claimed.sumOf { (minOf(it.last + 1, end) - maxOf(it.first, start)).coerceAtLeast(0) }
        val excluded = row.durationMs - (end - start) + overlap
        if (value != null) {
            var a = start
            var b = end
            val iterator = claimed.iterator()
            while (iterator.hasNext()) {
                val range = iterator.next()
                if (range.first <= b && range.last + 1 >= a) {
                    a = minOf(a, range.first)
                    b = maxOf(b, range.last + 1)
                    iterator.remove()
                }
            }
            claimed.add(a until b)
        }
        val counted = value?.let {
            Intensity((it.moderate - (excluded - it.vigorous).coerceAtLeast(0)).coerceAtLeast(0),
                (it.vigorous - excluded).coerceAtLeast(0))
        }
        CountedActivity(row, counted, adjusted != null, profile?.coverage ?: 0L, excluded)
    }
    return WeeklyActivity(rows.sortedByDescending { it.row.start },
        strength.map { it.start.atZone(zone).toLocalDate() }.toSet(), strength.count { it.external != null })
}
