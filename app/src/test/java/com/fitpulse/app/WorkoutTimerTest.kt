package com.fitpulse.app

import com.fitpulse.link.Phase
import com.fitpulse.link.Reading
import com.fitpulse.link.WorkoutTimer
import org.junit.Assert.*
import org.junit.Test

class WorkoutTimerTest {
    private val session = 10_000L
    private val start = 80_000L
    private val rest = WorkoutTimer(session, Phase.REST, start, 90)

    @Test fun countUpForSetsAndUntimedRests() {
        val set = WorkoutTimer(session, Phase.SET, start)
        assertEquals("00:00", set.display(start - 10))
        assertEquals("01:05", set.display(start + 65_850))
        assertEquals("100:05", set.display(start + 6_005_000))
        assertSame(set, set.checkRest(start, Reading(start, 103)))
        val free = rest.copy(targetSec = 0)
        assertEquals("02:01", free.display(start + 121_000))
        assertNull(free.progress(start))
    }

    @Test fun countdownAndOvertimeDoNotTriggerPulseAlert() {
        assertEquals("01:30", rest.display(start))
        assertEquals("00:45", rest.display(start + 45_001))
        assertEquals(0.5f, rest.progress(start + 45_001))
        assertEquals("00:00", rest.display(start + 90_000))
        assertEquals("+00:03", rest.display(start + 93_000))
        assertEquals(1f, rest.progress(start + 93_000))
        assertSame(rest, rest.checkRest(start + 93_000, null))
    }

    @Test fun onlyFreshPulseDuringThisRestAndStrictlyBelowGoal() {
        val now = start + 1000
        listOf(Reading(start - 1, 90), Reading(now + 1, 99), Reading(now, 0),
            Reading(now, 120), Reading(now, 138)).forEach {
            assertSame(rest, rest.checkRest(now, it))
        }
        assertSame(rest, rest.checkRest(start + 10_001, Reading(start, 98)))
        assertEquals(120, WorkoutTimer.HR_TARGET)
    }

    @Test fun freezesResultAndNeverSignalsTwice() {
        val now = start + 34_000
        val ready = rest.checkRest(now, Reading(now, 119))
        assertEquals(Phase.READY, ready.phase)
        assertEquals(119, ready.readyBpm)
        assertEquals("00:34", ready.display(now + 30_000))
        assertSame(ready, ready.checkRest(now + 1, Reading(now + 1, 105)))
        val skipped = WorkoutTimer(session, Phase.IDLE, now)
        assertSame(skipped, skipped.checkRest(now, Reading(now, 90)))
    }

    @Test fun watchRejectsDuplicatesStaleSessionsAndOutOfOrderUpdates() {
        val now = start + 30_000
        val ready = rest.checkRest(now, Reading(now, 115))
        assertEquals(ready, WorkoutTimer.receive(ready.encode(), session, rest, now))
        assertNull(WorkoutTimer.receive(ready.encode(), session, ready, now + 100))
        assertNull(WorkoutTimer.receive(rest.encode(), session, ready, now + 100))
        assertNull(WorkoutTimer.receive(ready.encode(), session + 1, null, now))
        assertNull(WorkoutTimer.receive(ready.copy(readyBpm = 120).encode(), session, null, now))
        assertNull(WorkoutTimer.receive("10000/REST".toByteArray(), session, null, now))
    }
}
