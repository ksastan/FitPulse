package com.fitpulse.app

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fitpulse.app.data.*
import com.fitpulse.app.health.PulseProfile
import com.fitpulse.app.health.Recovery
import com.google.gson.Gson
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JournalTest {
    @Test fun transferOnceOrRollback() {
        val db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,
            FitPulseDatabase::class.java).build()
        try {
            runBlocking {
                val pulse = PulseProfile(sets = mapOf(12L to Recovery(141, 110, null)))
                val session = WorkoutSessionEntity(7, 1, "2026-02-01", 100, 60100, 1,
                    exportKey = "old", exportState = "pending", pulseSummary = pulse.encode())
                val log = SetLogEntity(12, 7, "Жим", 1, 8, 50.0, 1000, exerciseId = 123, avgHr = 125)
                val weight = BodyWeightEntity(1, session.date, 70.0)
                fun file(logs: List<SetLogEntity>) = Gson().toJson(mapOf("format" to "fitpulse-history-1",
                    "sessions" to listOf(session), "logs" to logs, "weights" to listOf(weight))).byteInputStream()
                assertTrue(runCatching { db.importJournal(file(listOf(log, log))) }.isFailure)
                assertNull(db.sessionDao().byId(7))
                assertTrue(runCatching { db.importJournal(file(listOf(log.copy(sessionId = 42)))) }.isFailure)
                assertTrue(db.importJournal(file(listOf(log))).startsWith("Перенесено"))
                assertEquals(session.copy(exportState = null), db.sessionDao().byId(7))
                assertEquals(log.copy(exerciseId = null), db.sessionDao().logsForSession(7).single())
                assertEquals(weight, db.bodyWeightDao().allFlow().first().single())
                assertTrue(db.importJournal(file(listOf(log))).contains("пустой журнал"))
                assertEquals(1, db.sessionDao().finishedFlow().first().size)
            }
        } finally {
            db.close()
        }
    }
}
