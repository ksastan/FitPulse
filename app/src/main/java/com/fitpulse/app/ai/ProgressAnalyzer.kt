package com.fitpulse.app.ai

import com.fitpulse.app.data.activitySport
import com.fitpulse.app.data.BodyWeightDao
import com.fitpulse.app.data.ExerciseDao
import com.fitpulse.app.data.SessionDao
import com.fitpulse.app.data.SettingsStorage
import com.fitpulse.app.health.HealthConnectManager
import kotlinx.coroutines.flow.first
import com.fitpulse.app.health.HealthAccess
import com.fitpulse.app.health.HealthMetric
import com.fitpulse.app.health.activitySummary
import java.util.Locale

import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ProgressAnalyzer(
    private val exerciseDao: ExerciseDao,
    private val sessionDao: SessionDao,
    private val bodyWeightDao: BodyWeightDao,
    private val health: HealthConnectManager,
    private val settings: SettingsStorage
) {

    suspend fun localSuggestions(): String = buildString {
        appendLine("Проверка двойной прогрессии и восстановления:")
        appendLine()
        val gymDays = exerciseDao.allDays().filter { it.type == "GYM" }
        var any = false
        gymDays.forEach { day ->
            exerciseDao.exercisesForDay(day.id).forEach { e ->
                val last = lastSessionLogs(e.name)
                if (last.isEmpty()) {
                    appendLine("• ${e.name}: ещё нет записей — начни с лёгкого рабочего веса и зафиксируй подходы.")
                    any = true
                    return@forEach
                }
                val w = last.last().weightKg
                val top = last.maxOf { it.reps }
                val progressed = last.size >= e.setsTarget &&
                        last.takeLast(e.setsTarget).all { it.weightKg == w && it.reps >= e.repsMax }
                if (progressed) {
                    appendLine("• ${e.name}: все подходы по ${e.repsMax}+ повторений с ${fmt(w)} кг — на следующей тренировке бери ${fmt(w + e.progressionStepKg)} кг.")
                } else if (top < e.repsMin) {
                    appendLine("• ${e.name}: повторения ниже плана ($top < ${e.repsMin}) — оставь вес ${fmt(w)} кг и добей технику.")
                } else {
                    appendLine("• ${e.name}: держи вес ${fmt(w)} кг, цель — ${e.setsTarget}×${e.repsMin}–${e.repsMax}.")
                }
                any = true
            }
        }
        if (!any) appendLine("• План пуст — добавь упражнения во вкладке «План».")

        val sessions = sessionDao.finishedFlow().first().take(4)
        if (sessions.isEmpty()) {
            appendLine("• Пока нет завершённых тренировок — начни первую во вкладке «Тренировка».")
        }
        sessions.firstOrNull { !it.activitySport.cardio }?.let { s ->
            val limit = gymDays.firstOrNull { it.id == s.dayId }?.durationMin
            if (limit != null && s.durationMin > limit) {
                appendLine("• Последняя тренировка длилась ${s.durationMin} мин — дольше плана ($limit мин), пересмотри число подходов.")
            }
            s.avgHr?.let { if (it > 150) appendLine("• Средний пульс тренировки $it — высоко. Отдыхай между подходами до пульса < 120.") }
        }

        if (health.isAvailable()) {
            runCatching {
                val steps = health.stepsHistory(7)
                val avgSteps = steps.map { it.second }.average().toLong()
                appendLine(
                    "• Средние шаги за 7 дней: $avgSteps/день" +
                            (if (avgSteps < 6000) " — стоит добавить активность вне зала." else ".")
                )
                val sleep = health.sleepHistory(7)
                val avgSleep = sleep.map { it.minutes }.average()
                appendLine(
                    "• Средний сон: ${String.format(Locale.US, "%.1f", avgSleep / 60)} ч" +
                            (if (avgSleep < 7 * 60) " — меньше 7 часов, это тормозит восстановление." else ".")
                )
            }
        }
    }

    suspend fun prepare(days: Int, includeHealth: Boolean): Review = withContext(Dispatchers.IO) {
        require(days in setOf(30, 90, 365))
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val from = now.atZone(zone).toLocalDate().minusDays(days - 1L).atStartOfDay(zone).toInstant()
        val sessions = sessionDao.reviewSessions(from.toEpochMilli(), now.toEpochMilli())
        val logs = sessionDao.reviewLogs(from.toEpochMilli(), now.toEpochMilli())
        val schedule = settings.schedule()
        val week = exerciseDao.allDays().sortedBy { schedule.weekday(it.id) }
        val plan = buildString {
            appendLine("ПЛАН на текущую неделю")
            for (day in week) {
                val label = dayName(schedule.weekday(day.id))
                appendLine("$label · ${day.name.label()} (${day.type}, ${day.durationMin} мин)")
                if (day.type != "GYM") continue
                val rows = exerciseDao.exercisesForDay(day.id)
                for (e in rows) {
                    append("  ${e.name.label()} · ${e.muscleGroup}, ${e.equipment}, ${e.setsTarget}×${e.repsMin}–${e.repsMax}, шаг ${fmt(e.progressionStepKg)} кг")
                    e.restSec?.let { append(", отдых $it с") }
                    rows.find { it.id == e.partnerId }?.let { append(", суперсет с ${it.name.label()}") }
                    val alts = exerciseDao.alternativesFor(e.id)
                    if (alts.isNotEmpty()) append(", замены " + alts.joinToString { it.name.label() })
                    appendLine()
                }
            }
        }
        val access = if (includeHealth && health.isAvailable())
            runCatching { HealthAccess(health.grantedPermissions()) }.getOrNull() else null
        val external = if (access != null && HealthMetric.EXERCISE in access)
            runCatching { health.exerciseSessions(30, access, details = false) }.getOrNull() else null
        val summary = buildString {
            if (includeHealth) {
                bodyWeightDao.allFlow().first().lastOrNull()?.let {
                    appendLine("Вес тела ${fmt(it.weightKg)} кг, измерение ${it.date}.")
                }
                if (access != null && HealthMetric.STEPS in access)
                    appendLine("Шаги за 7 дней " + health.stepsHistory(7).joinToString { "${it.first} · ${it.second}" })
                if (access != null && HealthMetric.SLEEP in access)
                    appendLine("Сон, мин " + health.sleepHistory(7).joinToString { "${it.nightDate} · ${it.minutes}" })
            }
            appendLine("Итоги ${if (external == null) "только FitPulse" else "FitPulse и Health Connect"}. Периоды пересекаются.")
            for (period in listOf(7, 30)) {
                val report = activitySummary(sessions, external.orEmpty(), period, now, zone)
                appendLine("$period дней · занятий ${report.entries.size}, активных дней ${report.activeDays}, ${report.minutes} мин.")
                report.bySport.forEach { (name, rows) -> appendLine("$name · ${rows.size}, ${rows.sumOf { it.minutes }} мин") }
                if (report.rated.isNotEmpty()) appendLine("Session RPE ${report.load} за ${report.rated.size} оценённых занятий.")
            }
        }
        val format = Coach.formatFor(week.filter { it.type == "GYM" }.map { dayName(schedule.weekday(it.id)) })
        weeklyReview(days, includeHealth, plan, summary, format, sessions, logs)
    }

    /** Подходы последней тренировки для упражнения. */
    private suspend fun lastSessionLogs(name: String): List<com.fitpulse.app.data.SetLogEntity> {
        val recent = sessionDao.lastLogsForName(name, 24)
        if (recent.isEmpty()) return emptyList()
        return recent.filter { it.sessionId == recent.first().sessionId }.sortedBy { it.timestamp }
    }

    private fun dayName(iso: Long): String = when (iso.toInt()) {
        1 -> "Пн"; 2 -> "Вт"; 3 -> "Ср"; 4 -> "Чт"; 5 -> "Пт"; 6 -> "Сб"; 7 -> "Вс"; else -> "?"
    }

    private fun fmt(v: Double): String =
        if (v == Math.floor(v)) v.toInt().toString() else String.format(Locale.US, "%.1f", v)
}
