package com.fitpulse.app

import com.fitpulse.app.health.PulseProfile
import com.fitpulse.app.health.pulseProfile
import com.fitpulse.app.health.activitySummary
import com.fitpulse.app.ui.AnalyticsScreen
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.Modifier
import androidx.compose.material3.Surface
import java.time.Instant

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
                        if (activity != null) {
                            // Disposable CI emulator. Test early completion of the optional observation window.
                            val end = System.currentTimeMillis()
                            withContext(Dispatchers.Main) {
                                vm.finishWorkout(end, 7, null, measureRecovery = true)
                                assertEquals(end + 125_000, workout.value?.recoveryUntil)
                            }
                            dao.addPulse(listOf(LiveHr(session, end + 1, 200)))
                            withContext(Dispatchers.Main) { vm.finishRecovery() }
                            workout.first { it == null }
                            val finished = requireNotNull(dao.byId(session))
                            assertEquals(end, finished.finishedAt)
                            assertEquals(7, finished.effort)
                            assertEquals(146, finished.maxHr)
                            assertTrue(dao.pulse(session, end, end + 100).isEmpty())
                            assertTrue(PulseProfile.decode(finished.pulseSummary).coverage > 0)

                            val matchEnd = end - 7_200_000L
                            val matchStart = matchEnd - 3_600_000L
                            val points = (0..720).map { i ->
                                Instant.ofEpochMilli(matchStart + i * 5000L) to
                                    listOf(113, 127, 144, 156, 173, 151)[minOf(5, i / 120)]
                            } + listOf(Instant.ofEpochMilli(matchEnd + 60_000) to 127,
                                Instant.ofEpochMilli(matchEnd + 120_000) to 109)
                            val profile = pulseProfile(matchStart, matchEnd, points)
                            dao.insertSession(WorkoutSessionEntity(dayId = 2, date = "2026-12-14",
                                startedAt = matchStart, finishedAt = matchEnd, durationMin = 60,
                                sport = "TENNIS", effort = 7, pulseSummary = profile.encode()))
                            val saved = vm.sessions.first { it.size == 2 }
                            val entries = activitySummary(saved, emptyList(), 7).entries
                            val profiles = vm.analyticsProfiles(entries, saved, emptyList(), allowPulse = false)
                            assertEquals(24, profiles.getValue(entries.last()).recovery?.drop60)
                            assertEquals(42, profiles.getValue(entries.last()).recovery?.drop120)
                            val list = LazyListState()
                            withContext(Dispatchers.Main) {
                                vm.settings.maxHr.value = 190
                                vm.refreshHealth()
                                activity.setContent {
                                    FitPulseTheme {
                                        Surface(Modifier.systemBarsPadding()) { AnalyticsScreen(vm, list) }
                                    }
                                }
                            }
                            vm.healthUi.first { it.loaded && !it.checking && !it.loading }
                            snapshot("analytics")
                            withContext(Dispatchers.Main) { list.scrollToItem(2) }
                            snapshot("zones")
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
