package com.fitpulse.app

import com.fitpulse.link.Sport

import com.fitpulse.app.data.*
import com.fitpulse.link.*
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class EditingTest {
    @Test fun moveFridayToWeekend() {
        val template = Schedule()
        val once = template.move(5, 6).move(5, 7)
        assertEquals(7L, once.weekday(5))
        assertEquals(5L, template.weekday(5))
        assertEquals(2L, once.weekday(2))
        assertEquals(once, Schedule.parse(once.order.joinToString(",")))
        assertNull(Schedule.parse("1,2,3,4,5,5,7"))
        val sunday = LocalDate.of(2026, 12, 13)
        assertEquals(Schedule.week(sunday.minusDays(2)), Schedule.week(sunday))
        assertNotEquals(Schedule.week(sunday), Schedule.week(sunday.plusDays(1)))
    }

    @Test fun swapOccupiedDays() {
        val order = Schedule().move(5, 2)
        assertEquals(2L, order.weekday(5))
        assertEquals(5L, order.weekday(2))
        assertEquals(Schedule(), order.move(5, 5))
    }

    @Test fun arbitraryPairsCannotOverlapOrCrossDays() {
        val rows = Training.week.mapIndexed { i, ex -> ex.copy(id = i + 1L) }
        assertEquals(listOf(2L, 3L, 4L, 5L), rows.partnersFor(1).map { it.id })
        val paired = rows.map { if (it.id == 1L) it.copy(partnerId = 4) else it }
        assertTrue(paired.partnersFor(4).isEmpty())
        assertTrue(paired.partnersFor(1).isEmpty())
        assertEquals(listOf(3L, 5L), paired.partnersFor(2).map { it.id })
    }

    private val session = WorkoutSessionEntity(10, 5, "1970-01-01", 100, 90100, 1, 100, 120, 151)
    private val row = SetLogEntity(1, 10, "Жим", 1, 10, 52.5, 65000, beganAt = 60000, avgHr = 140)

    @Test fun editDateKeepsPulseAndIntervals() {
        val edit = editHistory(session, LocalDate.ofEpochDay(1), 2, listOf(row), ZoneOffset.UTC)!!
        assertEquals(86400100L, edit.session.startedAt)
        assertEquals(120000L, edit.session.finishedAt!! - edit.session.startedAt)
        assertEquals(5000L, edit.logs.single().timestamp - edit.logs.single().beganAt!!)
        assertEquals(140, edit.logs.single().avgHr)
        assertEquals(151, edit.session.maxHr)
        assertEquals(session, editHistory(session, LocalDate.EPOCH, 1, listOf(row))!!.session)
    }

    @Test fun invalidChanges() {
        for (invalid in listOf(row.copy(weightKg = Double.NaN), row.copy(weightKg = -1.0), row.copy(reps = 0),
            row.copy(exerciseName = " "), row.copy(sessionId = 9))) {
            assertNull(editHistory(session, LocalDate.EPOCH, 2, listOf(invalid)))
        }
        assertNull(editHistory(session.copy(finishedAt = null), LocalDate.EPOCH, 2, listOf(row)))
        assertNull(editHistory(session, LocalDate.EPOCH, 0, listOf(row)))
    }

    @Test fun watchProtocol() {
        Sport.entries.forEach {
            val command = Command(99, it)
            assertEquals(command, Command.parse(command.encode()))
        }
        assertNull(Command.parse("9/unknown".toByteArray()))
        val point = Reading(110, 125)
        val data = Link.encode(100, listOf(point, Reading(99, 110), Reading(120, 0), Reading(8000, 130)))
        assertEquals(listOf(point), Link.decode(data, 100, 150))
        assertTrue(Link.decode(data, 101, 150).isEmpty())
        assertTrue(Link.decode(data.dropLast(1).toByteArray(), 100, 150).isEmpty())
        assertEquals(125, point.current(112, 110))
        assertNull(point.current(120, 115))
        assertNull(point.current(10111, 100))
    }
}
