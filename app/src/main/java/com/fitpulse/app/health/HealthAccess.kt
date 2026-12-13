package com.fitpulse.app.health

import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord

enum class HealthMetric(val permission: String, val label: String) {
    PULSE(HealthPermission.getReadPermission(HeartRateRecord::class), "пульс"),
    STEPS(HealthPermission.getReadPermission(StepsRecord::class), "шаги"),
    ACTIVE(HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class), "активные калории"),
    TOTAL(HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class), "общие калории"),
    SLEEP(HealthPermission.getReadPermission(SleepSessionRecord::class), "сон"),
    EXERCISE(HealthPermission.getReadPermission(ExerciseSessionRecord::class), "тренировки")
}

data class HealthAccess(val granted: Set<String> = emptySet()) {
    operator fun contains(metric: HealthMetric) = metric.permission in granted
    val enabled = HealthMetric.entries.filter { it in this }
    val missing = HealthMetric.entries.filterNot { it in this }.map { it.permission }.toSet()
    val complete get() = missing.isEmpty()
}
