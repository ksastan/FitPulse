package com.fitpulse.app.data

import com.fitpulse.app.MUSCLE_GROUPS
import java.time.LocalDate

/** Preserve the order, rests and both sides of any retained superset. */
fun shortSession(full: List<ExerciseEntity>, duration: Int): List<ExerciseEntity> {
    if (duration <= 25) return full
    var budget = (full.sumOf { it.setsTarget } * 25 / duration).coerceAtLeast(1)
    val counts = IntArray(full.size)
    // Keep an exercise from each group before adding repeated movements.
    val order = (full.indices.distinctBy { full[it].muscleGroup } + full.indices).distinct()
    while (budget > 0) {
        val before = budget
        for (i in order) {
            if (budget > 0 && counts[i] < full[i].setsTarget) {
                counts[i]++
                budget--
            }
        }
        if (budget == before) break
    }
    val kept = full.indices.filter { counts[it] > 0 }
    val ids = kept.map { full[it].id }.toSet()
    return kept.map { full[it].copy(setsTarget = counts[it], partnerId = full[it].partnerId?.takeIf(ids::contains)) }
}

fun catalogGroup(name: String): String? =
    Training.catalog.entries.firstOrNull { (_, names) -> names.any { it.equals(name.trim(), true) } }?.key

private fun assists(group: String?, name: String): Set<String> {
    if (catalogGroup(name) != group) return emptySet()
    val key = name.lowercase()
    return when (group) {
        "Грудь" -> if (listOf("жим", "брусья", "отжим").any { key.startsWith(it) })
            setOf("Руки", "Плечи") else emptySet()
        "Спина" -> if ("нижнего" in key || "наклоне" in key) setOf("Руки", "Плечи") else setOf("Руки")
        "Плечи" -> if (key.startsWith("жим")) setOf("Руки") else emptySet()
        else -> emptySet()
    }
}

data class MuscleWork(val date: LocalDate, val name: String, val group: String?, val sets: Int) {
    val secondary = assists(group, name)
}

data class MuscleRow(
    val group: String, val primary: List<MuscleWork>, val indirect: Int, val trend: List<Int>
) {
    val days = primary.map { it.date }.distinct().sorted()
    val sets = primary.sumOf { it.sets }
}

data class MuscleReport(val rows: List<MuscleRow>, val unknown: Int) {
    val total = rows.sumOf { it.sets } + unknown
}

fun completedWork(sessions: List<WorkoutSessionEntity>, logs: List<SetLogEntity>): List<MuscleWork> {
    val dates = sessions.filter { it.finishedAt != null && !it.activitySport.cardio }
        .associate { it.id to LocalDate.parse(it.date) }
    return logs.mapNotNull { log ->
        val date = dates[log.sessionId] ?: return@mapNotNull null
        if (log.warmup || log.reps < 1) return@mapNotNull null
        val group = log.muscleGroup?.takeIf { it in MUSCLE_GROUPS } ?: catalogGroup(log.exerciseName)
        MuscleWork(date, log.exerciseName, group, 1)
    }
}

fun muscleReport(work: List<MuscleWork>, from: LocalDate, through: LocalDate): MuscleReport {
    val selected = work.filter { it.date in from..through }
    val rows = MUSCLE_GROUPS.map { group ->
        val direct = selected.filter { it.group == group }
        val indirect = selected.filter { group in it.secondary }.sumOf { it.sets }
        val trend = (3L downTo 0L).map { weeks ->
            val start = from.minusWeeks(weeks)
            val end = if (weeks == 0L) through else start.plusDays(6)
            work.sumOf { if (it.group == group && it.date in start..end) it.sets else 0 }
        }
        MuscleRow(group, direct, indirect, trend)
    }
    return MuscleReport(rows, selected.filter { it.group !in MUSCLE_GROUPS }.sumOf { it.sets })
}
