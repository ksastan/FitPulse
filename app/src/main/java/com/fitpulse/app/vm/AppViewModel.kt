package com.fitpulse.app.vm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fitpulse.app.Fmt
import com.fitpulse.app.ai.ProgressAnalyzer
import com.fitpulse.app.data.BodyWeightEntity
import com.fitpulse.app.data.ExerciseAlternativeEntity
import com.fitpulse.app.data.ExerciseEntity
import com.fitpulse.app.data.FitPulseDatabase
import com.fitpulse.app.data.PlanDayEntity
import com.fitpulse.app.data.SeedData
import com.fitpulse.app.data.SessionDao
import com.fitpulse.app.data.SetLogEntity
import com.fitpulse.app.data.SettingsStorage
import com.fitpulse.app.data.WorkoutSessionEntity
import com.fitpulse.app.health.HealthConnectManager
import com.fitpulse.app.health.NightSleep
import com.fitpulse.app.health.WatchWorkout
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val db = FitPulseDatabase.get(app)
    private val exerciseDao = db.exerciseDao()
    private val sessionDao = db.sessionDao()
    private val bodyWeightDao = db.bodyWeightDao()

    val settings = SettingsStorage(app)
    val health = HealthConnectManager(app)
    private val analyzer = ProgressAnalyzer(exerciseDao, sessionDao, bodyWeightDao, health, settings)

    // ─────────────────────────── План ───────────────────────────

    data class PlanItem(val day: PlanDayEntity, val exercises: List<ExerciseEntity>)

    private val _plan = MutableStateFlow<List<PlanItem>>(emptyList())
    val plan: StateFlow<List<PlanItem>> = _plan.asStateFlow()

    fun refreshPlan() {
        viewModelScope.launch { refreshPlanSuspend() }
    }

    private suspend fun refreshPlanSuspend() {
        SeedData.seedIfEmpty(exerciseDao)
        _plan.value = exerciseDao.allDays().map { PlanItem(it, exerciseDao.exercisesForDay(it.id)) }
    }

    suspend fun alternativesFor(exerciseId: Long): List<ExerciseAlternativeEntity> =
        exerciseDao.alternativesFor(exerciseId)

    suspend fun addExerciseSuspend(e: ExerciseEntity) {
        val order = exerciseDao.exercisesForDay(e.dayId).size
        exerciseDao.insertExercise(e.copy(orderIndex = order))
        refreshPlanSuspend()
    }

    suspend fun updateExerciseSuspend(e: ExerciseEntity) {
        exerciseDao.updateExercise(e)
        refreshPlanSuspend()
    }

    suspend fun deleteExerciseSuspend(e: ExerciseEntity) {
        exerciseDao.deleteExercise(e)
        refreshPlanSuspend()
    }

    suspend fun addAlternativeSuspend(exerciseId: Long, name: String, equipment: String, stepKg: Double) {
        exerciseDao.insertAlternative(
            ExerciseAlternativeEntity(exerciseId = exerciseId, name = name, equipment = equipment, progressionStepKg = stepKg)
        )
        rebuildWorkoutAlternatives()
    }

    suspend fun deleteAlternativeSuspend(a: ExerciseAlternativeEntity) {
        exerciseDao.deleteAlternative(a)
        rebuildWorkoutAlternatives()
    }

    /** Обновляет списки альтернатив в идущей тренировке после правки плана. */
    private suspend fun rebuildWorkoutAlternatives() {
        val w = _workout.value ?: return
        _workout.value = w.copy(
            exercises = w.exercises.map { it.copy(alternatives = exerciseDao.alternativesFor(it.original.id)) }
        )
    }

    // ─────────────────────── Активная тренировка ───────────────────────

    data class ActiveExercise(
        val original: ExerciseEntity,
        val name: String,               // текущее имя (может быть альтернативой)
        val equipment: String,
        val stepKg: Double,
        val alternatives: List<ExerciseAlternativeEntity>,
        val logs: List<SetLogEntity>,
        val suggestedWeightKg: Double,
        val suggestionNote: String
    ) {
        val setsTarget: Int get() = original.setsTarget
        val repsMin: Int get() = original.repsMin
        val repsMax: Int get() = original.repsMax
        val muscleGroup: String get() = original.muscleGroup
    }

    data class WorkoutState(
        val sessionId: Long,
        val dayName: String,
        val startedAt: Long,
        val exercises: List<ActiveExercise>,
        val currentHr: Int? = null,
        val resting: Boolean = false,
        val restSecondsElapsed: Int = 0,
        val restHrTarget: Int = 120
    )

    private val _workout = MutableStateFlow<WorkoutState?>(null)
    val workout: StateFlow<WorkoutState?> = _workout.asStateFlow()

    init {
        refreshPlan()
        viewModelScope.launch { restoreActiveSession() }
        startTicker()
    }

    private suspend fun restoreActiveSession() {
        val s = sessionDao.activeSession() ?: return
        _workout.value = buildWorkout(s)
    }

    fun startWorkout(dayId: Long) {
        viewModelScope.launch {
            val active = sessionDao.activeSession()
            if (active != null) {
                _workout.value = buildWorkout(active)
                return@launch
            }
            exerciseDao.dayById(dayId) ?: return@launch
            val id = sessionDao.insertSession(
                WorkoutSessionEntity(dayId = dayId, date = LocalDate.now().toString(), startedAt = System.currentTimeMillis())
            )
            _workout.value = sessionDao.byId(id)?.let { buildWorkout(it) }
        }
    }

    private suspend fun buildWorkout(session: WorkoutSessionEntity): WorkoutState? {
        val day = exerciseDao.dayById(session.dayId) ?: return null
        val logs = sessionDao.logsForSession(session.id)

        val exercises = exerciseDao.exercisesForDay(session.dayId).map { e ->
            val exLogs = logs.filter { it.exerciseName == e.name }.sortedBy { it.timestamp }
            val last = lastSessionLogs(e.name)
            val progressed = last.size >= e.setsTarget &&
                    last.takeLast(e.setsTarget).all { it.weightKg == last.last().weightKg && it.reps >= e.repsMax }
            ActiveExercise(
                original = e,
                name = e.name,
                equipment = e.equipment,
                stepKg = e.progressionStepKg,
                alternatives = exerciseDao.alternativesFor(e.id),
                logs = exLogs,
                suggestedWeightKg = exLogs.lastOrNull()?.weightKg ?: last.lastOrNull()?.weightKg ?: 0.0,
                suggestionNote = when {
                    exLogs.isNotEmpty() -> ""
                    last.isEmpty() -> "Новое упражнение — введи рабочий вес"
                    progressed -> "В прошлый раз все подходы ≥ ${e.repsMax} — бери ${Fmt.kg(last.last().weightKg + e.progressionStepKg)} кг"
                    else -> "В прошлый раз: ${Fmt.kg(last.last().weightKg)} кг"
                }
            )
        }

        // Подходы, записанные под альтернативами (если приложение перезапустили во время тренировки)
        val covered = exercises.flatMap { ex -> listOf(ex.original.name) + ex.logs.map { it.exerciseName } }.toSet()
        val extras = logs.filter { it.exerciseName !in covered }
            .groupBy { l -> exercises.indexOfFirst { ex -> ex.alternatives.any { a -> a.name == l.exerciseName } } }

        val finalExercises = exercises.mapIndexed { i, ex ->
            val extra = extras[i] ?: return@mapIndexed ex
            val merged = (ex.logs + extra).sortedBy { it.timestamp }
            val latestName = merged.lastOrNull()?.exerciseName
            if (extra.isNotEmpty() && latestName != null && latestName != ex.original.name) {
                val alt = ex.alternatives.firstOrNull { it.name == latestName }
                ex.copy(
                    name = latestName,
                    equipment = alt?.equipment ?: ex.equipment,
                    stepKg = alt?.progressionStepKg ?: ex.stepKg,
                    logs = merged
                )
            } else {
                ex.copy(logs = merged)
            }
        }

        return WorkoutState(sessionId = session.id, dayName = day.name, startedAt = session.startedAt, exercises = finalExercises)
    }

    /** Подходы последней тренировки для имени упражнения. */
    private suspend fun lastSessionLogs(name: String): List<SetLogEntity> {
        val recent = sessionDao.lastLogsForName(name, 24)
        if (recent.isEmpty()) return emptyList()
        val newest = recent.maxOf { it.timestamp }
        return recent.filter { it.timestamp >= newest - 6 * 3_600_000L }.sortedBy { it.timestamp }
    }

    fun logSet(exIndex: Int, reps: Int, weightKg: Double) {
        val w = _workout.value ?: return
        val ex = w.exercises.getOrNull(exIndex) ?: return
        viewModelScope.launch {
            val log = SetLogEntity(
                sessionId = w.sessionId,
                exerciseName = ex.name,
                setIndex = ex.logs.size + 1,
                reps = reps,
                weightKg = weightKg,
                timestamp = System.currentTimeMillis()
            )
            val id = sessionDao.insertSetLog(log)
            val updated = ex.copy(logs = ex.logs + log.copy(id = id))
            _workout.value = w.copy(
                exercises = w.exercises.toMutableList().also { it[exIndex] = updated },
                resting = true,
                restSecondsElapsed = 0
            )
        }
    }

    /** Замена упражнения на альтернативу (alternativeId == -1L — вернуться к оригиналу плана). */
    fun swapExercise(exIndex: Int, alternativeId: Long) {
        val w = _workout.value ?: return
        val ex = w.exercises.getOrNull(exIndex) ?: return
        viewModelScope.launch {
            val updated = if (alternativeId == -1L) {
                val last = lastSessionLogs(ex.original.name)
                ex.copy(
                    name = ex.original.name,
                    equipment = ex.original.equipment,
                    stepKg = ex.original.progressionStepKg,
                    suggestedWeightKg = last.lastOrNull()?.weightKg ?: 0.0
                )
            } else {
                val alt = exerciseDao.alternativeById(alternativeId) ?: return@launch
                val last = lastSessionLogs(alt.name)
                ex.copy(
                    name = alt.name,
                    equipment = alt.equipment,
                    stepKg = alt.progressionStepKg,
                    suggestedWeightKg = last.lastOrNull()?.weightKg ?: ex.suggestedWeightKg
                )
            }
            _workout.value = w.copy(
                exercises = w.exercises.toMutableList().also { it[exIndex] = updated }
            )
        }
    }

    /** Подсказка двойной прогрессии: показывается, когда все целевые подходы выполнены по верху. */
    fun progressionHint(ex: ActiveExercise): String? {
        if (ex.logs.size < ex.setsTarget) return null
        val lastSets = ex.logs.takeLast(ex.setsTarget)
        val w0 = lastSets.first().weightKg
        if (lastSets.any { it.weightKg != w0 }) return null
        return if (lastSets.all { it.reps >= ex.repsMax })
            "Все ${ex.setsTarget} подхода по ${ex.repsMax}+ повторений с ${Fmt.kg(w0)} кг — в следующий раз ${Fmt.kg(w0 + ex.stepKg)} кг"
        else null
    }

    fun skipRest() {
        _workout.value = _workout.value?.copy(resting = false)
    }

    fun finishWorkout() {
        val w = _workout.value ?: return
        viewModelScope.launch {
            val end = System.currentTimeMillis()
            val stats = if (health.isAvailable()) {
                runCatching { health.hrStats(Instant.ofEpochMilli(w.startedAt), Instant.ofEpochMilli(end)) }.getOrNull()
            } else null
            val s = sessionDao.byId(w.sessionId)
            if (s != null) {
                sessionDao.updateSession(
                    s.copy(
                        finishedAt = end,
                        durationMin = ((end - w.startedAt) / 60_000).toInt(),
                        minHr = stats?.min,
                        avgHr = stats?.avg,
                        maxHr = stats?.max
                    )
                )
            }
            _workout.value = null
        }
    }

    /** Тикер: секунды отдыха + опрос пульса каждые ~15 секунд, пока идёт тренировка. */
    private fun startTicker() {
        viewModelScope.launch {
            var tick = 0
            while (true) {
                delay(1_000)
                val w = _workout.value ?: continue
                var nw = w
                if (w.resting) nw = nw.copy(restSecondsElapsed = w.restSecondsElapsed + 1)
                tick++
                if (tick % 15 == 0 && health.isAvailable()) {
                    val hr = runCatching { health.currentHeartRate() }.getOrNull()
                    nw = nw.copy(currentHr = hr)
                    // Пульс опустился ниже 120 — отдых завершён, можно следующий подход
                    if (nw.resting && hr != null && hr < nw.restHrTarget) {
                        nw = nw.copy(resting = false)
                    }
                }
                _workout.value = nw
            }
        }
    }

    // ─────────────────────────── Прогресс ───────────────────────────

    val sessions: StateFlow<List<WorkoutSessionEntity>> =
        sessionDao.finishedFlow().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val allLogs: StateFlow<List<SetLogEntity>> =
        sessionDao.allLogsFlow().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val bodyWeight = bodyWeightDao.allFlow().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    fun logBodyWeight(kg: Double) {
        viewModelScope.launch {
            bodyWeightDao.insert(BodyWeightEntity(date = LocalDate.now().toString(), weightKg = kg))
        }
    }

    // ────────────────────── Часы (Health Connect) ──────────────────────

    data class HealthUi(
        val loaded: Boolean = false,
        val available: Boolean = false,
        val needPermissions: Boolean = true,
        val todaySteps: Long = 0,
        val todayActiveCalories: Double = 0.0,
        val lastNightSleepMinutes: Long? = null,
        val stepsHistory: List<Pair<LocalDate, Long>> = emptyList(),
        val sleepHistory: List<NightSleep> = emptyList(),
        val workouts: List<WatchWorkout> = emptyList()
    )

    private val _healthUi = MutableStateFlow(HealthUi())
    val healthUi: StateFlow<HealthUi> = _healthUi.asStateFlow()

    fun refreshHealth() {
        viewModelScope.launch {
            if (!health.isAvailable()) {
                _healthUi.value = HealthUi(loaded = true, available = false)
                return@launch
            }
            val granted = health.grantedPermissions()
            if (!health.hasAllPermissions(granted)) {
                _healthUi.value = HealthUi(loaded = true, available = true, needPermissions = true)
                return@launch
            }
            val today = runCatching { health.dailyTotals(LocalDate.now()) }.getOrNull()
            _healthUi.value = HealthUi(
                loaded = true,
                available = true,
                needPermissions = false,
                todaySteps = today?.steps ?: 0,
                todayActiveCalories = today?.activeCalories ?: 0.0,
                lastNightSleepMinutes = runCatching { health.lastNightSleep() }.getOrNull(),
                stepsHistory = runCatching { health.stepsHistory(14) }.getOrNull() ?: emptyList(),
                sleepHistory = runCatching { health.sleepHistory(7) }.getOrNull() ?: emptyList(),
                workouts = runCatching { health.exerciseSessions(30) }.getOrNull() ?: emptyList()
            )
        }
    }

    // ─────────────────────────── ИИ ───────────────────────────

    private val _aiBusy = MutableStateFlow(false)
    val aiBusy: StateFlow<Boolean> = _aiBusy.asStateFlow()

    private val _aiResult = MutableStateFlow<String?>(null)
    val aiResult: StateFlow<String?> = _aiResult.asStateFlow()

    private val _aiError = MutableStateFlow<String?>(null)
    val aiError: StateFlow<String?> = _aiError.asStateFlow()

    private val _localSuggestions = MutableStateFlow<String?>(null)
    val localSuggestions: StateFlow<String?> = _localSuggestions.asStateFlow()

    fun loadLocalSuggestions() {
        viewModelScope.launch {
            _localSuggestions.value = runCatching { analyzer.localSuggestions() }.getOrNull()
        }
    }

    fun requestAiAnalysis() {
        if (_aiBusy.value) return
        viewModelScope.launch {
            _aiBusy.value = true
            _aiError.value = null
            try {
                _aiResult.value = analyzer.analyzeWithGlm()
            } catch (e: Exception) {
                _aiError.value = e.message ?: "Не удалось выполнить запрос"
            } finally {
                _aiBusy.value = false
            }
        }
    }
}
