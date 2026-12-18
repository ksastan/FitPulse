package com.fitpulse.app.data

import androidx.room.withTransaction
import com.fitpulse.app.health.HealthExport
import com.fitpulse.app.health.PulseProfile
import com.google.gson.Gson
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.LocalDate
import kotlinx.coroutines.flow.first

private data class Journal(
    val format: String, val sessions: List<WorkoutSessionEntity>,
    val logs: List<SetLogEntity>, val weights: List<BodyWeightEntity>
)

suspend fun FitPulseDatabase.importJournal(input: InputStream): String {
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        require(bytes.size() + n <= 16 * 1024 * 1024)
        bytes.write(buffer, 0, n)
    }
    val gson = Gson()
    val data = gson.fromJson(bytes.toString("UTF-8"), Journal::class.java)
    require(data.format == "fitpulse-history-1" && (data.sessions.isNotEmpty() || data.weights.isNotEmpty()))
    val ids = data.sessions.map { it.id }.toSet()
    require(ids.size == data.sessions.size)
    val sessions = data.sessions.map { s ->
        LocalDate.parse(s.date)
        require(s.id in 1 until Long.MAX_VALUE && s.startedAt > 0 && requireNotNull(s.finishedAt) >= s.startedAt)
        require(s.durationMin >= 0 && (s.effort == null || s.effort in 1..10))
        val profile = s.pulseSummary?.let {
            val p = gson.fromJson(it, PulseProfile::class.java)
            require(p.millis.all { (hr, ms) -> hr in 1..500 && ms in 0..31536000000L })
            require(p.sets.values.all { r -> r.atStop in 1..500 })
            p.encode()
        }
        // Keep the duplicate detection key. Never enqueue old sessions for Health Connect.
        s.copy(pulseSummary = profile, exportState = s.exportState?.takeIf {
            it == HealthExport.SENT || it == HealthExport.SESSION_ONLY || it == HealthExport.BUSY
        })
    }
    data.logs.forEach {
        require(it.id in 1 until Long.MAX_VALUE && it.sessionId in ids && it.exerciseName.isNotBlank())
        require(it.weightKg.isFinite() && it.weightKg >= 0 && it.reps > 0 && it.setIndex > 0)
    }
    data.weights.forEach {
        LocalDate.parse(it.date)
        require(it.id in 1 until Long.MAX_VALUE && it.weightKg.isFinite() && it.weightKg > 0)
    }
    return withTransaction {
        val dao = sessionDao()
        if (dao.activeSession() != null || dao.finishedFlow().first().isNotEmpty() ||
            dao.allLogsFlow().first().isNotEmpty() || bodyWeightDao().allFlow().first().isNotEmpty()) {
            return@withTransaction "Перенос возможен только в пустой журнал без записей веса и активной тренировки."
        }
        sessions.forEach { dao.insertSession(it) }
        // Preserve log IDs for recovery summaries. Exercise IDs belong to the old plan.
        data.logs.forEach { dao.insertSetLog(it.copy(exerciseId = null)) }
        data.weights.forEach { bodyWeightDao().insert(it) }
        "Перенесено тренировок — ${sessions.size}, подходов — ${data.logs.size}, записей веса — ${data.weights.size}."
    }
}
