package com.fitpulse.app

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fitpulse.app.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProgramStoreTest {
    @Test fun replaceRestoreAndKeepHistory() {
        val db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,
            FitPulseDatabase::class.java).build()
        try {
            runBlocking {
                val dao = db.exerciseDao()
                val store = ProgramStore(db)
                SeedData.seedIfEmpty(dao)
                val days = dao.allDays()
                val rows = days.flatMap { dao.exercisesForDay(it.id) }
                val first = rows.first()
                dao.clearAlternatives(first.id)
                dao.insertAlternative(ExerciseAlternativeEntity(exerciseId = first.id, name = "Мой жим",
                    equipment = "MACHINE", progressionStepKg = 1.0))
                val old = WorkoutSessionEntity(1, 2, "2026-01-01", 100, 60100, 1, sport = "TENNIS", planName = "Теннис")
                db.sessionDao().insertSession(old)
                val draft = ProgramDraft(days, rows).assign(days[1], "GYM").assign(days[4], "REST")
                    .add(Training.exercise(2, "Ноги", 0, 2, 10, 12))
                assertTrue(store.replace(draft = draft))
                assertEquals("GYM", dao.dayById(2)?.type)
                assertEquals("Жим ногами", dao.exercisesForDay(2).single().name)
                assertTrue(dao.exercisesForDay(5).isEmpty())
                val monday = dao.exercisesForDay(1)
                assertEquals("Мой жим", dao.alternativesFor(monday.first().id).single().name)
                assertEquals(monday[3].id, monday[2].partnerId)
                assertEquals(old, db.sessionDao().byId(old.id))
                assertTrue(store.replace(restore = true))
                assertEquals(days, dao.allDays())
                assertEquals(rows, days.flatMap { dao.exercisesForDay(it.id) })
                assertEquals("Мой жим", dao.alternativesFor(first.id).single().name)
                db.sessionDao().insertSession(old.copy(id = 2, finishedAt = null))
                assertFalse(store.replace(draft = draft))
                assertEquals(days, dao.allDays())
            }
        } finally {
            db.close()
        }
    }
}
