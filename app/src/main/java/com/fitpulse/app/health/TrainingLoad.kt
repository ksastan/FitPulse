package com.fitpulse.app.health

import androidx.health.connect.client.records.ExerciseSessionRecord as Exercise
import com.fitpulse.app.data.SetLogEntity
import com.google.gson.Gson
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

// 2024 Adult Compendium, representative activities. Unknown intensity is left unscored.
fun estimatedMet(type: Int): Double? = when (type) {
    Exercise.EXERCISE_TYPE_STRENGTH_TRAINING, Exercise.EXERCISE_TYPE_WEIGHTLIFTING -> 3.5
    Exercise.EXERCISE_TYPE_TENNIS -> 6.8
    Exercise.EXERCISE_TYPE_SQUASH -> 7.3
    Exercise.EXERCISE_TYPE_VOLLEYBALL -> 4.0
    Exercise.EXERCISE_TYPE_RUNNING, Exercise.EXERCISE_TYPE_RUNNING_TREADMILL -> 7.5
    Exercise.EXERCISE_TYPE_WALKING -> 3.8
    Exercise.EXERCISE_TYPE_BIKING -> 7.0
    Exercise.EXERCISE_TYPE_SOCCER -> 7.0
    Exercise.EXERCISE_TYPE_BADMINTON -> 5.5
    Exercise.EXERCISE_TYPE_TABLE_TENNIS -> 4.0
    Exercise.EXERCISE_TYPE_BASKETBALL -> 7.5
    Exercise.EXERCISE_TYPE_YOGA -> 2.3
    else -> null
}

val ActivityEntry.durationMs get() = Duration.between(start, end).toMillis()
val ActivityEntry.met get() = estimatedMet(external?.exerciseType ?: type)
val ActivityEntry.metMinutes get() = met?.times(durationMs / 60_000.0)
val ActivityEntry.sessionRpe get() = effort?.times(durationMs / 60_000.0)

const val RECOVERY_MS = 120_000L
const val SAMPLE_SLOP = 5_000L

data class Recovery(val atStop: Int, val at60: Int?, val at120: Int?) {
    val drop60 get() = at60?.let { atStop - it }
    val drop120 get() = at120?.let { atStop - it }
}

// Milliseconds per BPM, not a series of personal timestamps. Can be re-binned for any HRmax.
data class PulseProfile(
    val millis: Map<Int, Long> = emptyMap(),
    val recovery: Recovery? = null,
    val sets: Map<Long, Recovery> = emptyMap()
) {
    val coverage get() = millis.values.sum()
    fun encode(): String? = if (coverage == 0L && recovery == null && sets.isEmpty()) null else gson.toJson(this)

    fun supplementedBy(other: PulseProfile): PulseProfile {
        // Never add two overlapping timelines. Prefer the better-covered source.
        val current = recovery
        val extra = other.recovery
        val result = when {
            current == null -> extra
            extra == null || current.atStop != extra.atStop -> current
            else -> current.copy(at60 = current.at60 ?: extra.at60, at120 = current.at120 ?: extra.at120)
        }
        return PulseProfile(if (coverage >= other.coverage) millis else other.millis, result, other.sets + sets)
    }

    companion object {
        private val gson = Gson()
        fun decode(raw: String?): PulseProfile =
            raw?.let { runCatching { gson.fromJson(it, PulseProfile::class.java) }.getOrNull() } ?: PulseProfile()
    }
}

/** Ignore gaps, never estimate a zone from the average heart rate. */
fun pulseProfile(
    start: Long, end: Long, points: List<Pair<Instant, Int>>,
    logs: List<SetLogEntity> = emptyList(), until: Long = end + RECOVERY_MS + SAMPLE_SLOP
): PulseProfile {
    val samples = points.map { it.first.toEpochMilli() to it.second }
        .filter { it.first in start..until && it.second in 1..300 }
        .distinctBy { it.first }.sortedBy { it.first }
    val histogram = mutableMapOf<Int, Long>()
    for (i in 0 until samples.lastIndex) {
        val (time, bpm) = samples[i]
        val next = samples[i + 1].first
        if (time >= end) break
        if (next - time <= 10_000) {
            histogram[bpm] = (histogram[bpm] ?: 0L) + (minOf(next, end) - time)
        }
    }

    fun recovery(stop: Long, began: Long, limit: Long): Recovery? {
        val baseline = samples.lastOrNull { it.first in maxOf(began, stop - 10_000)..stop }?.second ?: return null
        fun after(delay: Long): Int? {
            val target = stop + delay
            if (target > limit) return null
            return samples.asSequence().filter { it.first in (target - SAMPLE_SLOP)..minOf(target + SAMPLE_SLOP, limit) }
                .minByOrNull { abs(it.first - target) }?.second
        }
        val one = after(60_000)
        val two = after(RECOVERY_MS)
        return if (one == null && two == null) null else Recovery(baseline, one, two)
    }
    val ordered = logs.sortedBy { it.timestamp }
    val sets = buildMap {
        ordered.forEachIndexed { index, log ->
            val next = ordered.getOrNull(index + 1)
            val limit = if (next == null) until else next.beganAt?.minus(1) ?: return@forEachIndexed
            val began = log.beganAt ?: return@forEachIndexed
            recovery(log.timestamp, began, minOf(limit, until))?.let { put(log.id, it) }
        }
    }
    return PulseProfile(histogram, recovery(end, start, until), sets)
}

data class Zones(val ms: List<Long>) {
    val coveredMs = ms.sum()
    val trimp = if (coveredMs == 0L) null else ms.indices.sumOf { ms[it] * it } / 60_000.0
}

fun zones(profiles: List<PulseProfile>, maxHr: Int): Zones {
    require(maxHr in 100..250)
    val times = MutableList(6) { 0L }
    for (profile in profiles) for ((bpm, millis) in profile.millis) {
        // Edwards, 50–60% HRmax scores one point per minute, 90% and above scores five.
        val zone = (bpm * 10 / maxHr - 4).coerceIn(0, 5)
        times[zone] += millis
    }
    return Zones(times)
}

fun boundary(maxHr: Int, zone: Int) = (maxHr * (zone + 4) + 9) / 10

data class LoadReport(val rows: List<ActivityEntry>, val profiles: List<PulseProfile>, val maxHr: Int?) {
    val estimates = rows.mapNotNull { it.metMinutes }
    val ratings = rows.mapNotNull { it.sessionRpe }
    val totalMs = rows.sumOf { it.durationMs }
    val breakdown = maxHr?.let { zones(profiles, it) }
    val coveredMs = profiles.sumOf { it.coverage }
    val coveragePercent = if (totalMs == 0L) 0 else (100.0 * coveredMs / totalMs).roundToInt()
    val recoveries = profiles.mapNotNull { it.recovery }
    val pauses = profiles.flatMap { it.sets.values }
}
