package com.fitpulse.app.data

import java.time.LocalDate

/** Stable template IDs keep the exercises, AI imports and past sessions independent of weekday. */
data class Schedule(val order: List<Long> = (1L..7L).toList()) {
    init { require(order.sorted() == (1L..7L).toList()) }

    fun weekday(id: Long) = order.indexOf(id) + 1L
    fun move(id: Long, target: Long): Schedule {
        val other = order[target.toInt() - 1]
        return Schedule(order.map { when (it) {
            id -> other
            other -> id
            else -> it
        } })
    }

    companion object {
        fun week(date: LocalDate): LocalDate = date.minusDays(date.dayOfWeek.value - 1L)
        fun parse(value: String?) = runCatching {
            Schedule(requireNotNull(value).split(",").map { it.toLong() })
        }.getOrNull()
    }
}

fun List<ExerciseEntity>.partnersFor(id: Long): List<ExerciseEntity> {
    val source = firstOrNull { it.id == id } ?: return emptyList()
    val taken = mapNotNull { it.partnerId }.toSet()
    if (source.partnerId != null || id in taken) return emptyList()
    return filter { it.id != id && it.dayId == source.dayId && it.partnerId == null && it.id !in taken }
}
