package com.fitpulse.app.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class NightSleep(val nightDate: LocalDate, val minutes: Long)
data class WatchWorkout(val title: String, val startTime: Instant, val endTime: Instant, val avgHr: Int?, val calories: Int?)
data class HrStats(val min: Int, val avg: Int, val max: Int)

/**
 * Мост к Health Connect — официальному каналу данных Samsung Health.
 * Цепочка: Galaxy Watch 6 Classic -> Samsung Health (Bluetooth) -> Health Connect -> FitPulse.
 */
class HealthConnectManager(private val context: Context) {

    private var client: HealthConnectClient? = null

    private fun c(): HealthConnectClient =
        client ?: HealthConnectClient.getOrCreate(context).also { client = it }

    fun sdkStatus(): Int = try {
        HealthConnectClient.getSdkStatus(context)
    } catch (e: Exception) {
        HealthConnectClient.SDK_UNAVAILABLE
    }

    fun isAvailable(): Boolean = sdkStatus() == HealthConnectClient.SDK_AVAILABLE

    suspend fun grantedPermissions(): Set<String> = try {
        c().permissionController.getGrantedPermissions()
    } catch (e: Exception) {
        emptySet()
    }

    fun hasAllPermissions(granted: Set<String>): Boolean = granted.containsAll(PERMISSIONS)

    // ─────────── Пульс ───────────

    /** Последний зафиксированный пульс (за ~2 минуты). null — данных нет. */
    suspend fun currentHeartRate(): Int? {
        val now = Instant.now()
        val samples = hrSamples(now.minusSeconds(120), now)
        return samples.maxByOrNull { it.first }?.second
    }

    /** Статистика пульса за интервал — для итогов тренировки. */
    suspend fun hrStats(start: Instant, end: Instant): HrStats? {
        val samples = hrSamples(start, end)
        if (samples.isEmpty()) return null
        val bpm = samples.map { it.second }
        return HrStats(bpm.min(), bpm.average().toInt(), bpm.max())
    }

    suspend fun hrSamples(start: Instant, end: Instant): List<Pair<Instant, Int>> = try {
        val result = mutableListOf<Pair<Instant, Int>>()
        var token: String? = null
        do {
            val page = c().readRecords(
                ReadRecordsRequest(HeartRateRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(start, end), pageToken = token)
            )
            for (record in page.records) for (sample in record.samples) {
                if (sample.time >= start && sample.time < end && sample.beatsPerMinute > 0) {
                    result.add(sample.time to sample.beatsPerMinute.toInt())
                }
            }
            token = page.pageToken
        } while (token != null)
        result.distinctBy { it.first }
    } catch (e: Exception) {
        emptyList()
    }

    // ─────────── Шаги и калории за день ───────────

    data class DailyTotals(
        val steps: Long = 0,
        val activeCalories: Double = 0.0,
        val totalCalories: Double = 0.0
    )

    suspend fun dailyTotals(day: LocalDate): DailyTotals {
        val zone = ZoneId.systemDefault()
        val start = day.atStartOfDay(zone).toInstant()
        val range = TimeRangeFilter.between(start, start.plusSeconds(86_400))

        val steps = try {
            c().readRecords(ReadRecordsRequest(StepsRecord::class, timeRangeFilter = range))
                .records.sumOf { it.count }
        } catch (e: Exception) { 0L }

        val active = try {
            c().readRecords(ReadRecordsRequest(ActiveCaloriesBurnedRecord::class, timeRangeFilter = range))
                .records.sumOf { it.energy.inKilocalories }
        } catch (e: Exception) { 0.0 }

        val total = try {
            c().readRecords(ReadRecordsRequest(TotalCaloriesBurnedRecord::class, timeRangeFilter = range))
                .records.sumOf { it.energy.inKilocalories }
        } catch (e: Exception) { 0.0 }

        return DailyTotals(steps, active, total)
    }

    /** Шаги за последние n дней (по возрастанию даты) — для графика. */
    suspend fun stepsHistory(days: Int): List<Pair<LocalDate, Long>> {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val start = today.minusDays(days.toLong() - 1).atStartOfDay(zone).toInstant()
        val records = try {
            c().readRecords(
                ReadRecordsRequest(StepsRecord::class, timeRangeFilter = TimeRangeFilter.between(start, Instant.now()))
            ).records
        } catch (e: Exception) { emptyList() }

        val byDay = records.groupBy { it.startTime.atZone(zone).toLocalDate() }
            .mapValues { entry -> entry.value.sumOf { it.count } }

        return (0 until days).map { i ->
            val d = today.minusDays((days - 1 - i).toLong())
            d to (byDay[d] ?: 0L)
        }
    }

    // ─────────── Сон ───────────

    /** Сон за прошлую ночь (сессии, завершившиеся с 18:00 вчера). null — данных нет. */
    suspend fun lastNightSleep(): Long? {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val from = today.minusDays(1).atTime(18, 0).atZone(zone).toInstant()
        val records = try {
            c().readRecords(
                ReadRecordsRequest(SleepSessionRecord::class, timeRangeFilter = TimeRangeFilter.between(from, Instant.now()))
            ).records
        } catch (e: Exception) { return null }
        val total = records.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
        return if (total > 0) total else null
    }

    /** Сон по ночам за последние n ночей. Дата = утро пробуждения. */
    suspend fun sleepHistory(nights: Int): List<NightSleep> {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val from = today.minusDays(nights.toLong()).atTime(12, 0).atZone(zone).toInstant()
        val records = try {
            c().readRecords(
                ReadRecordsRequest(SleepSessionRecord::class, timeRangeFilter = TimeRangeFilter.between(from, Instant.now()))
            ).records
        } catch (e: Exception) { emptyList() }

        val byNight = records.groupBy { it.endTime.atZone(zone).toLocalDate() }
            .mapValues { entry -> entry.value.sumOf { r -> Duration.between(r.startTime, r.endTime).toMinutes() } }

        return (0 until nights).map { i ->
            val d = today.minusDays((nights - 1 - i).toLong())
            NightSleep(d, byNight[d] ?: 0L)
        }
    }

    // ─────────── Тренировки с часов / Samsung Health ───────────

    suspend fun exerciseSessions(days: Int): List<WatchWorkout> {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val from = today.minusDays(days.toLong()).atStartOfDay(zone).toInstant()
        val records = try {
            c().readRecords(
                ReadRecordsRequest(ExerciseSessionRecord::class, timeRangeFilter = TimeRangeFilter.between(from, Instant.now()))
            ).records
        } catch (e: Exception) { return emptyList() }

        return records.sortedByDescending { it.startTime }
            .take(15)
            .map { r ->
                WatchWorkout(
                    title = r.title ?: "Тренировка",
                    startTime = r.startTime,
                    endTime = r.endTime,
                    avgHr = hrStats(r.startTime, r.endTime)?.avg,
                    calories = activeCalories(r.startTime, r.endTime)
                )
            }
    }

    private suspend fun activeCalories(start: Instant, end: Instant): Int? = try {
        c().readRecords(
            ReadRecordsRequest(ActiveCaloriesBurnedRecord::class, timeRangeFilter = TimeRangeFilter.between(start, end))
        ).records.sumOf { it.energy.inKilocalories }.toInt()
    } catch (e: Exception) { null }

    companion object {
        /** Разрешения на чтение — ровно те, что объявлены в AndroidManifest. */
        val PERMISSIONS: Set<String> = setOf(
            HealthPermission.getReadPermission(HeartRateRecord::class),
            HealthPermission.getReadPermission(StepsRecord::class),
            HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class),
            HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class),
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(ExerciseSessionRecord::class)
        )
    }
}
