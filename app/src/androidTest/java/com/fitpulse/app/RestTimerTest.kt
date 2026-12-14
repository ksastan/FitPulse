package com.fitpulse.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import com.fitpulse.app.ui.FitPulseTheme

import android.app.Application
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fitpulse.app.data.*
import com.fitpulse.app.vm.AppViewModel
import com.fitpulse.link.Phase
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RestTimerTest {
    @Test fun pulseCompletesOnlyTheActiveRest() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val capture = InstrumentationRegistry.getArguments().getString("captureTimers") == "true"
        val activity = if (capture) instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity else null
        suspend fun snapshot(name: String) {
            if (activity == null) return
            delay(1500)
            val image = instrumentation.uiAutomation.takeScreenshot()
            context.openFileOutput("timer-$name.png", Context.MODE_PRIVATE).use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            image.recycle()
        }
        val db = Room.inMemoryDatabaseBuilder(context, FitPulseDatabase::class.java).build()
        try {
            runBlocking {
                SeedData.seedIfEmpty(db.exerciseDao())
                val dao = db.sessionDao()
                val first = db.exerciseDao().exercisesForDay(1).first()
                db.exerciseDao().updateExercise(first.copy(restSec = 60))
                val session = dao.insertSession(WorkoutSessionEntity(dayId = 1, date = "2026-12-14",
                    startedAt = System.currentTimeMillis() - 60_000, sport = "GYM"))
                val vm = withContext(Dispatchers.Main) { AppViewModel(context.applicationContext as Application, db) }
                try {
                    withTimeout(60_000) {
                        val workout = vm.workout
                        workout.first { it != null }
                        withContext(Dispatchers.Main) {
                            activity?.setContent {
                                FitPulseTheme { FitPulseApp(vm, {}, {}, {}, initialTab = "workout") }
                            }
                            vm.beginSet(0)
                            assertEquals(Phase.SET, workout.value?.timer?.phase)
                        }
                        dao.addPulse(listOf(LiveHr(session, System.currentTimeMillis(), 146)))
                        workout.first { it?.currentHr == 146 }
                        snapshot("set")
                        withContext(Dispatchers.Main) { vm.logSet(0, 8, 40.0) }
                        val rest = workout.first { it?.timer?.phase == Phase.REST }!!.timer
                        assertEquals(60, rest.targetSec)
                        dao.addPulse(listOf(LiveHr(session, rest.since - 1, 105), LiveHr(session, rest.since, 120)))
                        workout.first { it?.currentHr == 120 }
                        assertEquals(Phase.REST, workout.value?.timer?.phase)
                        snapshot("rest")
                        dao.addPulse(listOf(LiveHr(session, System.currentTimeMillis(), 114)))
                        val ready = workout.first { it?.timer?.phase == Phase.READY }!!.timer
                        assertEquals(114, ready.readyBpm)
                        dao.addPulse(listOf(LiveHr(session, System.currentTimeMillis(), 110)))
                        workout.first { it?.currentHr == 110 }
                        assertEquals(ready, workout.value?.timer)
                        snapshot("ready")
                        withContext(Dispatchers.Main) {
                            vm.beginSet(1)
                            assertEquals(Phase.SET, workout.value?.timer?.phase)
                            vm.cancelSet()
                            assertEquals(Phase.IDLE, workout.value?.timer?.phase)
                        }
                    }
                } finally {
                    vm.viewModelScope.coroutineContext.job.cancelAndJoin()
                }
            }
        } finally {
            activity?.finish()
            db.close()
        }
    }
}
