package com.fitpulse.app.health

import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.request.AggregateRequest
import kotlinx.coroutines.CancellationException

import android.content.Context
import com.fitpulse.app.data.LiveHr
import com.fitpulse.app.data.WorkoutSessionEntity
import androidx.health.connect.client.HealthConnectClient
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
data class WatchWorkout(
    val title: String, val startTime: Instant, val endTime: Instant,
    val avgHr: Int?, val calories: Int?, val maxHr: Int?,
    val exerciseType: Int, val origin: String, val clientId: String?, val id: String
)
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

    suspend fun grantedPermissions(): Set<String> = c().permissionController.getGrantedPermissions()

    suspend fun export(session: WorkoutSessionEntity, points: List<LiveHr>): String {
        if (!isAvailable()) return HealthExport.FAILED
        return HealthExport.send(session, points, grantedPermissions()) { records ->
            c().insertRecords(records)
        }
    }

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
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    // ─────────── Шаги и калории за день ───────────

    data class DailyTotals(
        val steps: Long = 0,
        val activeCalories: Double = 0.0,
        val totalCalories: Double = 0.0
    )

    suspend fun dailyTotals(day: LocalDate, access: HealthAccess? = null): DailyTotals {
        val zone = ZoneId.systemDefault()
        val start = day.atStartOfDay(zone).toInstant()
        val range = TimeRangeFilter.between(start, start.plusSeconds(86_400))

        val steps = if (access != null && HealthMetric.STEPS !in access) 0L else try {
            c().readRecords(ReadRecordsRequest(StepsRecord::class, timeRangeFilter = range))
                .records.sumOf { it.count }
        } catch (e: Exception) { 0L }

        val active = if (access != null && HealthMetric.ACTIVE !in access) 0.0 else try {
            c().readRecords(ReadRecordsRequest(ActiveCaloriesBurnedRecord::class, timeRangeFilter = range))
                .records.sumOf { it.energy.inKilocalories }
        } catch (e: Exception) { 0.0 }

        val total = if (access != null && HealthMetric.TOTAL !in access) 0.0 else try {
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

    suspend fun exerciseSessions(days: Int, access: HealthAccess, details: Boolean = true): List<WatchWorkout> {
        if (HealthMetric.EXERCISE !in access) return emptyList()
        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val from = now.atZone(zone).toLocalDate().minusDays(days - 1L).atStartOfDay(zone).toInstant()
        val records = mutableListOf<ExerciseSessionRecord>()
        var token: String? = null
        do {
            val page = c().readRecords(ReadRecordsRequest(ExerciseSessionRecord::class,
                timeRangeFilter = TimeRangeFilter.between(from, now), pageToken = token))
            records.addAll(page.records)
            token = page.pageToken
        } while (token != null)

        val metrics = buildSet<AggregateMetric<*>> {
            if (HealthMetric.PULSE in access) {
                add(HeartRateRecord.BPM_AVG)
                add(HeartRateRecord.BPM_MAX)
            }
            if (HealthMetric.ACTIVE in access) add(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)
        }
        // Fetch all sessions first. Optional metrics must never hide an exercise.
        return records.filter { it.startTime >= from && it.endTime <= now }.sortedByDescending { it.startTime }.map { r ->
            val totals = if (details && metrics.isNotEmpty()) try {
                c().aggregate(AggregateRequest(metrics, TimeRangeFilter.between(r.startTime, r.endTime)))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { null } else null
            WatchWorkout(
                title = r.title?.takeIf { it.isNotBlank() } ?: activityLabel(r.exerciseType),
                startTime = r.startTime, endTime = r.endTime,
                avgHr = totals?.get(HeartRateRecord.BPM_AVG)?.toInt(),
                maxHr = totals?.get(HeartRateRecord.BPM_MAX)?.toInt(),
                calories = totals?.get(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)?.inKilocalories?.toInt(),
                exerciseType = r.exerciseType, origin = r.metadata.dataOrigin.packageName,
                clientId = r.metadata.clientRecordId, id = r.metadata.id
            )
        }
    }
}
