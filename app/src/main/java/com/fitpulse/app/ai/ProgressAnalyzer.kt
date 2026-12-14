package com.fitpulse.app.ai

import com.fitpulse.app.data.BodyWeightDao
import com.fitpulse.app.data.ExerciseDao
import com.fitpulse.app.data.SessionDao
import com.fitpulse.app.data.SettingsStorage
import com.fitpulse.app.health.HealthConnectManager
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.util.Locale

/**
 * Формирует сводку прогресса из базы и Health Connect и:
 * 1) даёт локальные подсказки по двойной прогрессии без ИИ;
 * 2) отправляет сводку в GLM и возвращает готовые рекомендации по плану.
 */
class ProgressAnalyzer(
    private val exerciseDao: ExerciseDao,
    private val sessionDao: SessionDao,
    private val bodyWeightDao: BodyWeightDao,
    private val health: HealthConnectManager,
    private val settings: SettingsStorage
) {

    // ─────────── Запрос к GLM ───────────

    suspend fun analyzeWithGlm(): String {
        if (settings.apiKey.value.isBlank()) {
            throw IllegalStateException("Не задан API-ключ GLM — заполни настройки во вкладке «ИИ»")
        }
        val service = GlmApi.create(settings.apiUrl.value, settings.apiKey.value)
        val response = service.chatCompletions(
            ChatRequest(
                model = settings.model.value,
                messages = listOf(
                    ChatMessage("system", SYSTEM_PROMPT),
                    ChatMessage("user", buildPrompt())
                )
            )
        )
        return response.choices.firstOrNull()?.message?.content?.trim()
            ?: throw IllegalStateException("Модель вернула пустой ответ")
    }

    // ─────────── Подсказки без ИИ ───────────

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
        sessions.firstOrNull { it.dayId != 2L }?.let { s ->
            if (s.durationMin > 40) {
                appendLine("• Последняя тренировка длилась ${s.durationMin} мин — дольше лимита 40 минут, пересмотри число подходов.")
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

    // ─────────── Промпт для GLM ───────────

    suspend fun buildPrompt(): String = buildString {
        appendLine("Я тренируюсь по приложению FitPulse. Проанализируй мои данные и скорректируй план.")
        appendLine()
        appendLine("ПЛАН (текущая неделя). Дни JSON являются кодами силовых шаблонов. Пн = ${dayName(settings.schedule().weekday(1))}, Пт = ${dayName(settings.schedule().weekday(5))}.")
        val schedule = settings.schedule()
        exerciseDao.allDays().sortedBy { schedule.weekday(it.id) }.forEach { d ->
            appendLine("— ${dayName(schedule.weekday(d.id))}: ${d.name}" + if (d.durationMin > 0) " (${d.durationMin} мин)" else "")
            if (d.type == "GYM") {
                exerciseDao.exercisesForDay(d.id).forEach { e ->
                    val alts = exerciseDao.alternativesFor(e.id).joinToString(", ") { it.name }
                    appendLine("   • ${e.name} — ${e.setsTarget}×${e.repsMin}–${e.repsMax}, шаг прогрессии +${fmt(e.progressionStepKg)} кг (${e.equipment}), суперсет с ${e.partnerId?.let { exerciseDao.byId(it)?.name } ?: "—"}; альтернативы: $alts")
                }
            }
        }
        appendLine()
        val sessions = sessionDao.finishedFlow().first().take(6)
        if (sessions.isEmpty()) appendLine("Завершённых тренировок пока нет.")
        sessions.sortedBy { it.startedAt }.forEach { s ->
            val hr = s.avgHr?.let { ", пульс ${s.minHr}/${it}/${s.maxHr} (мин/ср/макс)" } ?: ""
            appendLine("ТРЕНИРОВКА ${if (s.dayId == 2L) "теннис" else "силовая"} ${s.date}, длительность ${s.durationMin} мин$hr")
            sessionDao.logsForSession(s.id).forEach { l ->
                appendLine("   ${l.exerciseName}: ${fmt(l.weightKg)} кг × ${l.reps} (подход ${l.setIndex}, пульс ср/макс ${l.avgHr ?: "—"}/${l.maxHr ?: "—"}, пауза до подхода ${l.restBeforeSec ?: "—"} с)")
            }
        }
        appendLine()
        bodyWeightDao.allFlow().first().lastOrNull()?.let {
            appendLine("Вес тела: ${fmt(it.weightKg)} кг (последнее измерение ${it.date}).")
        }
        if (health.isAvailable()) {
            runCatching {
                val steps = health.stepsHistory(7)
                appendLine("Шаги за 7 дней по дням: " + steps.joinToString { "${it.first}: ${it.second}" })
                val sleep = health.sleepHistory(7)
                appendLine("Сон в минутах по ночам: " + sleep.joinToString { "${it.nightDate}: ${it.minutes}" })
                val tennis = health.exerciseSessions(7)
                    .filter { it.title.contains("еннис", true) || it.title.contains("ennis", true) }
                if (tennis.isNotEmpty()) {
                    val total = tennis.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
                    appendLine("Теннис за неделю: ${tennis.size} сессии(й), суммарно $total мин.")
                }
            }
        }
        appendLine()
        appendLine(
            "ЗАДАЧА: 1) оцени восстановление и нагрузку; " +
                    "2) по двойной прогрессии назови точный вес для каждого упражнения на следующую тренировку " +
                    "(штанга +2,5 кг, гантели +2 кг — только если все подходы достигли верха повторений); " +
                    "3) предложи изменения плана с учётом приоритета груди (2 силовые в неделю, по расписанию выше, каждая ≤ 40 минут) " +
                    "и тенниса по плану; 4) дай рекомендации по отдыху (между подходами — до пульса < 120) и сну. " +
                    "Отвечай по-русски, конкретно, без общих слов."
        )
    }

    // ─────────── Вспомогательные ───────────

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

    companion object {
        private const val SYSTEM_PROMPT =
            "Ты — опытный персональный тренер по силовым тренировкам. Отвечай по-русски, " +
                    "структурированно и по делу: без приветствий и общих слов, только конкретный анализ " +
                    "и рекомендации по плану, весам, подходам, отдыху и восстановлению."
    }
}
