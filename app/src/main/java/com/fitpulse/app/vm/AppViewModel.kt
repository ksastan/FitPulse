package com.fitpulse.app.vm

import com.fitpulse.app.health.PulseProfile
import com.fitpulse.app.health.pulseProfile
import com.fitpulse.app.health.ActivityEntry
import com.fitpulse.app.health.RECOVERY_MS
import com.fitpulse.app.health.SAMPLE_SLOP
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import com.fitpulse.link.WorkoutTimer
import com.fitpulse.link.Phase
import com.fitpulse.link.signalRestComplete

import com.fitpulse.link.Sport
import com.fitpulse.app.data.activitySport

import android.app.Application
import androidx.room.withTransaction
import com.fitpulse.app.data.HistoryEdit
import com.fitpulse.app.data.importJournal
import com.fitpulse.app.data.partnersFor
import com.fitpulse.app.health.WatchLink
import com.fitpulse.link.Reading
import com.fitpulse.app.data.shortSession
import com.fitpulse.app.data.Training
import com.fitpulse.app.data.ProgramStore
import com.fitpulse.app.data.ProgramDraft
import com.fitpulse.app.data.nextInPair
import com.fitpulse.app.data.withPulse
import com.fitpulse.app.ai.Coach
import com.fitpulse.app.ai.Review
import com.fitpulse.app.ai.WorkersAi
import com.fitpulse.app.data.WorkersCredentials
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
import com.fitpulse.app.health.HealthAccess
import com.fitpulse.app.health.HealthExport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import com.fitpulse.app.health.HealthMetric
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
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

class AppViewModel @JvmOverloads constructor(
    app: Application, private val db: FitPulseDatabase = FitPulseDatabase.get(app)
) : AndroidViewModel(app) {

    private val exerciseDao = db.exerciseDao()
    private val sessionDao = db.sessionDao()
    private val bodyWeightDao = db.bodyWeightDao()

    val settings = SettingsStorage(app)
    val health = HealthConnectManager(app)
    private val analyzer = ProgressAnalyzer(exerciseDao, sessionDao, bodyWeightDao, health, settings)

    // ─────────────────────────── План ───────────────────────────

    data class PlanItem(val day: PlanDayEntity, val exercises: List<ExerciseEntity>, val weekday: Long)

    fun move(id: Long, target: Long, weekly: Boolean) {
        if (_workout.value != null) return
        settings.move(id, target, weekly)
        refreshPlan()
    }

    suspend fun pair(id: Long, partner: Long?) {
        db.withTransaction {
            if (sessionDao.activeSession() != null) return@withTransaction
            val row = exerciseDao.byId(id) ?: return@withTransaction
            val options = exerciseDao.exercisesForDay(row.dayId).partnersFor(id)
            if (partner == null || options.any { it.id == partner }) {
                exerciseDao.updateExercise(row.copy(partnerId = partner))
            }
        }
        refreshPlanSuspend()
    }

    private val _plan = MutableStateFlow<List<PlanItem>>(emptyList())
    val plan: StateFlow<List<PlanItem>> = _plan.asStateFlow()

    private fun strengthDays() = plan.value.filter { it.day.type == "GYM" }
        .associate { Fmt.dow(it.weekday) to it.day.id }

    fun parseAdvice(input: String) = Coach.parse(input, strengthDays())

    suspend fun reorder(id: Long, direction: Int) {
        db.withTransaction {
            if (sessionDao.activeSession() != null) return@withTransaction
            val row = exerciseDao.byId(id) ?: return@withTransaction
            val list = exerciseDao.exercisesForDay(row.dayId).toMutableList()
            val index = list.indexOf(row)
            if (index + direction !in list.indices) return@withTransaction
            list.add(index + direction, list.removeAt(index))
            list.forEachIndexed { order, e -> exerciseDao.updateExercise(e.copy(orderIndex = order)) }
        }
        refreshPlanSuspend()
    }

    suspend fun promoteAlternative(id: Long) {
        db.withTransaction {
            if (sessionDao.activeSession() != null) return@withTransaction
            val alternative = exerciseDao.alternativeById(id) ?: return@withTransaction
            val original = exerciseDao.byId(alternative.exerciseId) ?: return@withTransaction
            exerciseDao.updateExercise(original.copy(name = alternative.name, equipment = alternative.equipment,
                progressionStepKg = alternative.progressionStepKg))
            exerciseDao.updateAlternative(alternative.copy(name = original.name, equipment = original.equipment,
                progressionStepKg = original.progressionStepKg))
        }
        refreshPlanSuspend()
    }

    suspend fun editAlternative(a: ExerciseAlternativeEntity) {
        exerciseDao.updateAlternative(a)
        rebuildWorkoutAlternatives()
    }

    fun replaceProgram(rows: List<ExerciseEntity>? = null, restore: Boolean = false, draft: ProgramDraft? = null) {
        viewModelScope.launch {
            val ok = ProgramStore(db).replace(rows, restore, draft)
            refreshPlanSuspend()
            val message = if (ok) "Программа обновлена" else "Заверши тренировку или проверь наличие предыдущей версии"
            android.widget.Toast.makeText(getApplication(), message, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    fun refreshPlan() {
        viewModelScope.launch { refreshPlanSuspend() }
    }

    private suspend fun refreshPlanSuspend() {
        db.withTransaction { SeedData.seedIfEmpty(exerciseDao) }
        val schedule = settings.schedule()
        _plan.value = exerciseDao.allDays().map {
            PlanItem(it, exerciseDao.exercisesForDay(it.id), schedule.weekday(it.id))
        }.sortedBy { it.weekday }
    }

    suspend fun alternativesFor(exerciseId: Long): List<ExerciseAlternativeEntity> =
        exerciseDao.alternativesFor(exerciseId)

    suspend fun addExerciseSuspend(e: ExerciseEntity) {
        db.withTransaction {
            val order = (exerciseDao.exercisesForDay(e.dayId).maxOfOrNull { it.orderIndex } ?: -1) + 1
            val id = exerciseDao.insertExercise(e.copy(orderIndex = order))
            Training.alternatives(e.copy(id = id)).forEach { exerciseDao.insertAlternative(it) }
        }
        refreshPlanSuspend()
    }

    suspend fun updateExerciseSuspend(e: ExerciseEntity) {
        db.withTransaction {
            if (exerciseDao.byId(e.id)?.muscleGroup != e.muscleGroup) {
                exerciseDao.clearAlternatives(e.id)
                Training.alternatives(e).forEach { exerciseDao.insertAlternative(it) }
            } else {
                exerciseDao.alternativesFor(e.id).filter { it.name.equals(e.name, true) }
                    .forEach { exerciseDao.deleteAlternative(it) }
            }
            exerciseDao.updateExercise(e)
        }
        refreshPlanSuspend()
    }

    suspend fun deleteExerciseSuspend(e: ExerciseEntity) {
        db.withTransaction {
            exerciseDao.exercisesForDay(e.dayId).filter { it.partnerId == e.id }.forEach {
                exerciseDao.updateExercise(it.copy(partnerId = null))
            }
            exerciseDao.clearAlternatives(e.id)
            exerciseDao.deleteExercise(e)
        }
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
        val alternatives = w.exercises.associate { it.original.id to exerciseDao.alternativesFor(it.original.id) }
        val live = _workout.value?.takeIf { it.sessionId == w.sessionId } ?: return
        _workout.value = live.copy(exercises = live.exercises.map {
            it.copy(alternatives = alternatives[it.original.id].orEmpty())
        })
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
        val targetMinutes: Int,
        val startedAt: Long,
        val exercises: List<ActiveExercise>,
        val sport: Sport,
        val currentHr: Int? = null,
        val timer: WorkoutTimer = WorkoutTimer(startedAt),
        val activeIndex: Int? = null,
        val nextIndex: Int? = null,
        val recoveryUntil: Long? = null,
        val saving: Boolean = false
    )

    private val _workout = MutableStateFlow<WorkoutState?>(null)
    val workout: StateFlow<WorkoutState?> = _workout.asStateFlow()

    init {
        refreshPlan()
        viewModelScope.launch {
            sessionDao.expirePulse(System.currentTimeMillis() - HealthExport.RETENTION)
            restoreActiveSession()
        }
        startTicker()
    }

    private suspend fun restoreActiveSession() {
        val s = sessionDao.activeSession() ?: return
        _workout.value = buildWorkout(s)
    }

    fun startWorkout(dayId: Long, choice: Sport? = null, short: Boolean = false) {
        viewModelScope.launch {
            val session = db.withTransaction {
                sessionDao.activeSession()?.let { return@withTransaction it }
                val day = exerciseDao.dayById(dayId) ?: return@withTransaction null
                if (day.type == "REST" || (day.type == "GYM" && exerciseDao.exercisesForDay(dayId).isEmpty())) return@withTransaction null
                val planned = Sport.from(day.type) ?: return@withTransaction null
                val sport = choice ?: planned
                if (sport.cardio != planned.cardio) return@withTransaction null
                val brief = short && !sport.cardio && day.durationMin > 25
                val name = if (brief) day.name + " · 25 мин" else if (sport == planned) day.name else sport.title
                val id = sessionDao.insertSession(WorkoutSessionEntity(dayId = dayId, sport = sport.name, planName = name,
                    shortMinutes = if (brief) 25 else null,
                    date = LocalDate.now().toString(), startedAt = System.currentTimeMillis()))
                sessionDao.byId(id)
            } ?: return@launch
            if (_workout.value == null) {
                _workout.value = buildWorkout(session)
                reconnectWatch()
            }
        }
    }

    val watchStatus = WatchLink.status.asStateFlow()
    fun reconnectWatch() {
        if (_workout.value != null) WatchLink.open(getApplication())
    }

    private suspend fun buildWorkout(session: WorkoutSessionEntity): WorkoutState? {
        val day = exerciseDao.dayById(session.dayId) ?: return null
        val logs = sessionDao.logsForSession(session.id)

        val full = exerciseDao.exercisesForDay(session.dayId)
        val rows = if (session.shortMinutes == 25) shortSession(full, day.durationMin) else full
        val exercises = rows.map { e ->
            val exLogs = logs.filter { it.exerciseId == e.id || (it.exerciseId == null && it.exerciseName == e.name) }.sortedBy { it.timestamp }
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
        val extras = logs.filter { it.exerciseId == null && it.exerciseName !in covered }
            .groupBy { l -> exercises.indexOfFirst { ex -> ex.alternatives.any { a -> a.name == l.exerciseName } } }

        val finalExercises = exercises.mapIndexed { i, ex ->
            val extra = extras[i].orEmpty()
            val merged = (ex.logs + extra).sortedBy { it.timestamp }
            val latestName = merged.lastOrNull()?.exerciseName
            if (latestName != null && latestName != ex.original.name) {
                val alt = ex.alternatives.firstOrNull { it.name == latestName }
                ex.copy(
                    name = latestName,
                    suggestedWeightKg = merged.last().weightKg,
                    equipment = alt?.equipment ?: ex.equipment,
                    stepKg = alt?.progressionStepKg ?: ex.stepKg,
                    logs = merged
                )
            } else {
                ex.copy(logs = merged)
            }
        }

        return WorkoutState(sessionId = session.id, dayName = session.planName ?: day.name, targetMinutes = session.shortMinutes ?: day.durationMin, startedAt = session.startedAt, exercises = finalExercises, sport = session.activitySport)
    }

    /** Подходы последней тренировки для имени упражнения. */
    private suspend fun lastSessionLogs(name: String): List<SetLogEntity> {
        val recent = sessionDao.lastLogsForName(name, 24)
        if (recent.isEmpty()) return emptyList()
        return recent.filter { it.sessionId == recent.first().sessionId }.sortedBy { it.timestamp }
    }

    private fun changeTimer(state: WorkoutState, timer: WorkoutTimer) {
        val previous = state.timer
        _workout.value = state.copy(timer = timer)
        if (timer == previous) return
        WatchLink.updateTimer(getApplication(), timer)
        if (previous.phase == Phase.REST && timer.phase == Phase.READY) {
            getApplication<Application>().signalRestComplete()
        }
    }

    fun beginSet(index: Int) {
        val w = _workout.value ?: return
        if (!w.saving && w.activeIndex == null && index in w.exercises.indices) {
            changeTimer(w.copy(activeIndex = index, nextIndex = null, currentHr = null),
                WorkoutTimer(w.startedAt, Phase.SET, System.currentTimeMillis()))
        }
    }

    fun cancelSet() {
        val w = _workout.value ?: return
        if (!w.saving && w.activeIndex != null) changeTimer(w.copy(activeIndex = null),
            WorkoutTimer(w.startedAt, Phase.IDLE, System.currentTimeMillis()))
    }

    fun logSet(exIndex: Int, reps: Int, weightKg: Double) {
        val w = _workout.value ?: return
        val ex = w.exercises.getOrNull(exIndex) ?: return
        val start = w.timer.since
        if (w.saving || w.activeIndex != exIndex) return
        val end = System.currentTimeMillis()
        val previous = w.exercises.flatMap { it.logs }.maxOfOrNull { it.timestamp }
        val log = SetLogEntity(sessionId = w.sessionId, exerciseName = ex.name,
            setIndex = ex.logs.size + 1, reps = reps, weightKg = weightKg, timestamp = end,
            exerciseId = ex.original.id, muscleGroup = ex.muscleGroup, beganAt = start,
            restBeforeSec = previous?.let { ((start - it).coerceAtLeast(0) / 1000).toInt() })
        _workout.value = w.copy(saving = true)
        viewModelScope.launch {
            val measured = log.withPulse(sessionDao.pulse(w.sessionId, start, end).map {
                Instant.ofEpochMilli(it.time) to it.bpm
            })
            val id = sessionDao.insertSetLog(measured)
            val updated = ex.copy(logs = ex.logs + measured.copy(id = id))
            val partner = w.exercises.indexOfFirst { it.original.id == ex.original.partnerId }
            val next = partner.takeIf { it >= 0 && nextInPair(updated.logs.size,
                w.exercises[it].logs.size, w.exercises[it].setsTarget) }
            val timer = if (next == null) WorkoutTimer(w.startedAt, Phase.REST, end, ex.original.restSec ?: 0)
                else WorkoutTimer(w.startedAt, Phase.IDLE, end)
            changeTimer(w.copy(
                exercises = w.exercises.toMutableList().also { it[exIndex] = updated },
                nextIndex = next, activeIndex = null, currentHr = null), timer)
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
                    suggestedWeightKg = last.lastOrNull()?.weightKg ?: 0.0
                )
            }
            val live = _workout.value ?: return@launch
            if (live.sessionId != w.sessionId || live.activeIndex != null || live.saving) return@launch
            _workout.value = live.copy(exercises = live.exercises.toMutableList().also {
                it[exIndex] = updated.copy(suggestionNote = "")
            })
        }
    }

    /** Подсказка двойной прогрессии: показывается, когда все целевые подходы выполнены по верху. */
    fun progressionHint(ex: ActiveExercise): String? {
        if (ex.logs.size < ex.setsTarget) return null
        val lastSets = ex.logs.takeLast(ex.setsTarget)
        val w0 = lastSets.first().weightKg
        if (lastSets.any { it.weightKg != w0 || it.exerciseName != ex.name }) return null
        return if (lastSets.all { it.reps >= ex.repsMax })
            "Все ${ex.setsTarget} подхода по ${ex.repsMax}+ повторений с ${Fmt.kg(w0)} кг — в следующий раз ${Fmt.kg(w0 + ex.stepKg)} кг"
        else null
    }

    fun skipRest() {
        val w = _workout.value ?: return
        if (!w.saving && (w.timer.phase == Phase.REST || w.timer.phase == Phase.READY)) {
            changeTimer(w, WorkoutTimer(w.startedAt, Phase.IDLE, System.currentTimeMillis()))
        }
    }

    private var recoveryWait: CompletableDeferred<Unit>? = null

    fun finishRecovery() {
        recoveryWait?.complete(Unit)
    }

    fun finishWorkout(end: Long, effort: Int?, gameNote: String?, measureRecovery: Boolean = false) {
        val w = _workout.value ?: return
        if (w.activeIndex != null || w.saving) return
        val until = end + RECOVERY_MS + SAMPLE_SLOP
        val wait = if (measureRecovery && System.currentTimeMillis() < until) CompletableDeferred<Unit>() else null
        recoveryWait = wait
        changeTimer(w.copy(saving = true, recoveryUntil = wait?.let { until }),
            WorkoutTimer(w.startedAt, Phase.IDLE, end))
        viewModelScope.launch {
            if (wait != null) {
                withTimeoutOrNull((until - System.currentTimeMillis()).coerceAtLeast(1)) { wait.await() }
                recoveryWait = null
            }
            WatchLink.stop(getApplication(), w.startedAt)
            if (sessionDao.latestPulse(w.sessionId) != null) delay(1500)
            val finished = db.withTransaction {
                val session = sessionDao.byId(w.sessionId) ?: return@withTransaction null
                val points = sessionDao.pulse(w.sessionId, w.startedAt, until + 1).map { Instant.ofEpochMilli(it.time) to it.bpm }
                val state = HealthExport.initialState(session.exportState == HealthExport.BUSY, points.any { it.first.toEpochMilli() < end })
                val done = session.copy(finishedAt = end,
                    effort = effort?.takeIf { it in 1..10 },
                    gameNote = gameNote?.trim()?.take(240)?.takeIf { w.sport.cardio && it.isNotEmpty() }, durationMin = ((end - w.startedAt) / 60000).toInt(),
                    exportKey = UUID.randomUUID().toString(), exportState = state)
                val result = savePulse(done, points)
                sessionDao.clearRecovery(w.sessionId, end)
                if (state == HealthExport.BUSY) sessionDao.clearPulse(w.sessionId)
                result
            }
            _workout.value = null
            if (finished != null) {
                exportWorkout(finished.id)
                if (finished.avgHr == null) syncPulse(finished)
            }
        }
    }

    private val historyLock = Mutex()
    val exporting = MutableStateFlow<Long?>(null)

    fun retryExport(id: Long) {
        viewModelScope.launch { exportWorkout(id) }
    }

    private suspend fun exportWorkout(id: Long) = historyLock.withLock {
        val session = sessionDao.byId(id) ?: return@withLock
        val end = session.finishedAt ?: return@withLock
        if (!HealthExport.retryable(session.exportState)) return@withLock
        exporting.value = id
        try {
            sessionDao.expirePulse(System.currentTimeMillis() - HealthExport.RETENTION)
            val points = sessionDao.pulse(id, session.startedAt, end)
            val state = try {
                withTimeoutOrNull(12_000) { health.export(session, points) } ?: HealthExport.FAILED
            } catch (e: CancellationException) {
                throw e
            } catch (_: SecurityException) {
                HealthExport.DENIED
            } catch (_: Exception) {
                HealthExport.FAILED
            }
            db.withTransaction {
                val current = sessionDao.byId(id) ?: return@withTransaction
                sessionDao.updateSession(current.copy(exportState = state))
                if (!HealthExport.retryable(state)) sessionDao.clearPulse(id)
            }
        } finally {
            exporting.value = null
        }
    }

    private suspend fun savePulse(session: WorkoutSessionEntity, points: List<Pair<Instant, Int>>): WorkoutSessionEntity {
        val end = requireNotNull(session.finishedAt)
        val bpm = points.filter { it.first.toEpochMilli() < end }.map { it.second }
        val logs = sessionDao.logsForSession(session.id)
        val profile = PulseProfile.decode(session.pulseSummary).supplementedBy(
            pulseProfile(session.startedAt, end, points, logs))
        val updated = session.copy(pulseSummary = profile.encode())
        val result = if (bpm.isEmpty() || session.avgHr != null) updated else
            updated.copy(minHr = bpm.min(), avgHr = bpm.average().toInt(), maxHr = bpm.max())
        sessionDao.updateLogs(logs.map { if (session.avgHr != null && it.avgHr != null) it else it.withPulse(points) })
        sessionDao.updateSession(result)
        return result
    }

    private suspend fun syncPulse(session: WorkoutSessionEntity): Boolean {
        val end = session.finishedAt ?: return false
        if (!health.isAvailable()) return false
        val points = health.hrSamples(Instant.ofEpochMilli(session.startedAt), Instant.ofEpochMilli(end))
        if (points.isEmpty()) return false
        return db.withTransaction {
            if (sessionDao.byId(session.id) != session) return@withTransaction false
            savePulse(session, points)
            true
        }
    }

    val syncMessage = MutableStateFlow("")
    fun refreshPulse() {
        if (syncMessage.value == "Синхронизация…") return
        syncMessage.value = "Синхронизация…"
        viewModelScope.launch {
            val count = sessions.value.take(12).count { syncPulse(it) }
            syncMessage.value = if (count > 0) "Получен пульс для тренировок: $count"
                else "Нет измерений. Проверь синхронизацию Samsung Health и доступ к пульсу."
        }
    }

    private fun startTicker() {
        viewModelScope.launch {
            var date = LocalDate.now()
            while (true) {
                delay(1000)
                if (date != LocalDate.now()) {
                    date = LocalDate.now()
                    refreshPlan()
                }
                val id = _workout.value?.sessionId ?: continue
                val point = sessionDao.latestPulse(id)
                val w = _workout.value?.takeIf { it.sessionId == id && (!it.saving || it.recoveryUntil != null) } ?: continue
                val now = System.currentTimeMillis()
                val sample = point?.let { Reading(it.time, it.bpm) }
                val hr = sample?.current(now, w.timer.since)
                changeTimer(w.copy(currentHr = hr), w.timer.checkRest(now, sample))
            }
        }
    }

    val importMessage = MutableStateFlow("")

    fun importHistory(uri: android.net.Uri) {
        viewModelScope.launch {
            importMessage.value = "Проверяю журнал…"
            importMessage.value = try {
                withContext(Dispatchers.IO) {
                    val stream = getApplication<Application>().contentResolver.openInputStream(uri)
                    requireNotNull(stream).use { db.importJournal(it) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "Не удалось перенести журнал. Проверьте файл FitPulse, его размер и доступ к нему."
            }
        }
    }

    fun deleteHistory(id: Long) {
        viewModelScope.launch {
            historyLock.withLock {
                db.withTransaction {
                    if (sessionDao.byId(id)?.finishedAt == null) return@withTransaction
                    sessionDao.removeLogs(id)
                    sessionDao.clearPulse(id)
                    sessionDao.removeFinished(id)
                }
            }
        }
    }

    fun saveHistory(edit: HistoryEdit) {
        viewModelScope.launch {
            historyLock.withLock {
                db.withTransaction {
                    val old = sessionDao.byId(edit.session.id) ?: return@withTransaction
                    if (old.finishedAt == null) return@withTransaction
                    val logs = sessionDao.logsForSession(old.id).associateBy { it.id }
                    val shift = edit.session.startedAt - old.startedAt
                    if (shift != 0L) sessionDao.shiftPulse(old.id, shift)
                    sessionDao.updateSession(old.copy(effort = edit.session.effort, gameNote = edit.session.gameNote,
                        pulseSummary = old.pulseSummary.takeIf { old.durationMin == edit.session.durationMin },
                        date = edit.session.date, durationMin = edit.session.durationMin,
                        startedAt = edit.session.startedAt, finishedAt = edit.session.finishedAt))
                    sessionDao.updateLogs(edit.logs.map { row ->
                        val original = logs.getValue(row.id)
                        row.copy(avgHr = original.avgHr, maxHr = original.maxHr, samples = original.samples)
                    })
                }
            }
        }
    }

    // ─────────────────────────── Прогресс ───────────────────────────

    val sessions: StateFlow<List<WorkoutSessionEntity>> =
        sessionDao.finishedFlow().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val allLogs: StateFlow<List<SetLogEntity>> =
        sessionDao.allLogsFlow().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val bodyWeight = bodyWeightDao.allFlow().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // External records are read on demand. Nothing from this query is written to Room.
    suspend fun analyticsProfiles(
        entries: List<ActivityEntry>, local: List<WorkoutSessionEntity>, logs: List<SetLogEntity>,
        allowPulse: Boolean
    ): Map<ActivityEntry, PulseProfile> = withContext(Dispatchers.IO) {
        val byId = local.associateBy { it.id }
        val bySession = logs.groupBy { it.sessionId }
        val now = System.currentTimeMillis()
        entries.associateWith { row ->
            ensureActive()
            val id = row.localId
            val start = row.start.toEpochMilli()
            val end = row.end.toEpochMilli()
            val next = entries.asSequence().filter { it.start > row.start }.minOfOrNull { it.start.toEpochMilli() }
            val until = minOf(now, end + RECOVERY_MS + SAMPLE_SLOP, next?.minus(1) ?: Long.MAX_VALUE).coerceAtLeast(end)
            val sets = bySession[id].orEmpty()
            var profile = PulseProfile.decode(byId[id]?.pulseSummary)
            if (id != null && profile.coverage == 0L) {
                val points = sessionDao.pulse(id, start, end).map { Instant.ofEpochMilli(it.time) to it.bpm }
                profile = profile.supplementedBy(pulseProfile(start, end, points, sets, until))
            }
            val incomplete = profile.coverage < (end - start) * 0.9
            val needsRecovery = (until >= end + 60_000 && profile.recovery?.at60 == null) ||
                (until >= end + RECOVERY_MS && profile.recovery?.at120 == null)
            if (allowPulse && (incomplete || needsRecovery)) {
                val points = health.hrSamples(row.start, Instant.ofEpochMilli(until + 1))
                profile = profile.supplementedBy(pulseProfile(start, end, points, sets, until))
            }
            profile
        }
    }

    fun logBodyWeight(kg: Double) {
        viewModelScope.launch {
            bodyWeightDao.insert(BodyWeightEntity(date = LocalDate.now().toString(), weightKg = kg))
        }
    }

    // ────────────────────── Часы (Health Connect) ──────────────────────

    data class HealthUi(
        val loaded: Boolean = false,
        val available: Boolean = false,
        val access: HealthAccess = HealthAccess(),
        val checking: Boolean = false,
        val loading: Boolean = false,
        val error: String? = null,
        val pulse: Int? = null,
        val todaySteps: Long = 0,
        val todayActiveCalories: Double = 0.0,
        val lastNightSleepMinutes: Long? = null,
        val stepsHistory: List<Pair<LocalDate, Long>> = emptyList(),
        val sleepHistory: List<NightSleep> = emptyList(),
        val workouts: List<WatchWorkout> = emptyList(),
        val workoutsFailed: Boolean = false
    )

    private val _healthUi = MutableStateFlow(HealthUi())
    val healthUi: StateFlow<HealthUi> = _healthUi.asStateFlow()

    private var refreshJob: Job? = null
    private var lastRequestDenied = false

    fun permissionResult(granted: Set<String>) {
        lastRequestDenied = granted.isEmpty()
        refreshHealth()
    }

    fun healthLaunchFailed(message: String) {
        refreshJob?.cancel()
        _healthUi.value = _healthUi.value.copy(error = message, checking = false, loading = false)
    }

    fun refreshHealth() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            if (!health.isAvailable()) {
                _healthUi.value = HealthUi(loaded = true)
                return@launch
            }
            _healthUi.value = _healthUi.value.copy(checking = true)
            val granted = withTimeoutOrNull(8000) {
                runCatching { health.grantedPermissions() }.getOrNull()
            }
            ensureActive()
            if (granted == null) {
                _healthUi.value = HealthUi(loaded = true, available = true,
                    error = "Не удалось проверить разрешения. Открой Health Connect и проверь доступ для FitPulse.")
                return@launch
            }
            val access = HealthAccess(granted)
            if (access.complete && granted.containsAll(HealthExport.permissions)) lastRequestDenied = false
            val state = HealthUi(
                loaded = true, available = true, access = access,
                error = if (lastRequestDenied) "Новых разрешений нет. Если системное окно не появляется, выбери FitPulse в настройках Health Connect." else null
            )
            if (access.enabled.isEmpty()) {
                _healthUi.value = state
                return@launch
            }
            _healthUi.value = state.copy(loading = true)
            val pulse = if (HealthMetric.PULSE in access) health.currentHeartRate() else null
            ensureActive()
            _healthUi.value = state.copy(loading = true, pulse = pulse)
            val today = if (HealthMetric.STEPS in access || HealthMetric.ACTIVE in access)
                health.dailyTotals(LocalDate.now(), access) else null
            val workouts = try {
                health.exerciseSessions(30, access)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) { null }
            val data = state.copy(
                pulse = pulse,
                todaySteps = today?.steps ?: 0,
                todayActiveCalories = today?.activeCalories ?: 0.0,
                lastNightSleepMinutes = if (HealthMetric.SLEEP in access) health.lastNightSleep() else null,
                stepsHistory = if (HealthMetric.STEPS in access) health.stepsHistory(14) else emptyList(),
                sleepHistory = if (HealthMetric.SLEEP in access) health.sleepHistory(7) else emptyList(),
                workouts = workouts.orEmpty(), workoutsFailed = workouts == null
            )
            ensureActive()
            _healthUi.value = data
        }
    }

    // ─────────────────────────── ИИ ───────────────────────────

    private val credentials = WorkersCredentials(app)
    private val _connected = MutableStateFlow(credentials.configured())
    val connected = _connected.asStateFlow()
    private val _review = MutableStateFlow<Review?>(null)
    val review = _review.asStateFlow()

    private val _localSuggestions = MutableStateFlow<String?>(null)
    val localSuggestions: StateFlow<String?> = _localSuggestions.asStateFlow()

    fun loadLocalSuggestions() {
        viewModelScope.launch {
            _localSuggestions.value = runCatching { analyzer.localSuggestions() }.getOrNull()
        }
    }

    private val _aiBusy = MutableStateFlow<String?>(null)
    val aiBusy = _aiBusy.asStateFlow()
    private val _aiResult = MutableStateFlow<String?>(null)
    val aiResult = _aiResult.asStateFlow()
    private val _aiError = MutableStateFlow<String?>(null)
    val aiError = _aiError.asStateFlow()

    private fun aiTask(label: String, run: suspend () -> Unit) {
        if (_aiBusy.value != null) return
        _aiBusy.value = label
        _aiError.value = null
        viewModelScope.launch {
            try {
                run()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _aiError.value = WorkersAi.explain(e)
            } finally {
                _aiBusy.value = null
            }
        }
    }

    fun configureWorkers(account: String, token: String) = aiTask("Сохраняю подключение…") {
        try {
            withContext(Dispatchers.IO) {
                if (account.isEmpty() && token.isEmpty()) credentials.clear()
                else credentials.save(account, token)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw com.fitpulse.app.ai.AnalysisFailure("Не удалось обновить настройки на телефоне. Проверь хранилище ключей.")
        } finally {
            _connected.value = credentials.configured()
        }
    }

    fun prepareReview(days: Int, health: Boolean) = aiTask("Собираю сводку…") {
        _aiResult.value = null
        _review.value = analyzer.prepare(days, health)
    }

    fun clearReview() {
        if (_aiBusy.value != null) return
        _review.value = null
        _aiResult.value = null
        _aiError.value = null
    }

    fun sendReview(snapshot: Review) {
        if (snapshot !== _review.value || _aiResult.value != null || !_connected.value) return
        aiTask("Жду ответ GPT-OSS…") {
            val (account, token) = withContext(Dispatchers.IO) { credentials.read() }
            _aiResult.value = WorkersAi.request(account, token, snapshot.text)
        }
    }
}
