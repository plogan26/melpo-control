package com.arcflicker.schedule

import com.arcflicker.data.Schedule
import com.arcflicker.data.scheduleFromJson
import com.arcflicker.data.toJson
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class ScheduleTest {
    private val zone = ZoneId.of("America/New_York")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0) = ZonedDateTime.of(LocalDateTime.of(y, mo, d, h, mi), zone)
    private val weekdays6am = Schedule("a", "r1", 6, 0, Schedule.WEEKDAYS)

    @Test fun weekdaysAtSix() {
        // Wed 2026-12-23, 5:00 → same day 6:00
        assertEquals(at(2026, 12, 23, 6), weekdays6am.nextRun(at(2026, 12, 23, 5)))
        // Wed 6:00 exactly → Thursday (strictly after)
        assertEquals(at(2026, 12, 24, 6), weekdays6am.nextRun(at(2026, 12, 23, 6)))
        // Fri 7:00 → skips the weekend to Monday
        assertEquals(at(2026, 12, 28, 6), weekdays6am.nextRun(at(2026, 12, 25, 7)))
    }

    @Test fun weekendsAndSingleDay() {
        val sat = Schedule("b", "r1", 22, 30, setOf(DayOfWeek.SATURDAY))
        assertEquals(at(2026, 12, 26, 22, 30), sat.nextRun(at(2026, 12, 23, 12)))
        assertEquals(at(2027, 1, 2, 22, 30), sat.nextRun(at(2026, 12, 26, 23)))
    }

    @Test fun onceRunsOnlyOnItsDate() {
        val once = Schedule("c", "r1", 18, 0, emptySet(), LocalDate.of(2026, 12, 31))
        assertEquals(at(2026, 12, 31, 18), once.nextRun(at(2026, 12, 23, 12)))
        assertNull(once.nextRun(at(2026, 12, 31, 18)))
        assertNull(once.copy(enabled = false).nextRun(at(2026, 12, 23, 12)))
    }

    @Test fun offOrNoDaysNeverRuns() {
        assertNull(weekdays6am.copy(enabled = false).nextRun(at(2026, 12, 23, 5)))
        assertNull(weekdays6am.copy(days = emptySet()).nextRun(at(2026, 12, 23, 5)))
    }

    @Test fun keepsLocalTimeAcrossDaylightSaving() {
        // US clocks go forward on Sun 2027-03-14; Monday's 6:00 is still 6:00 local
        val next = weekdays6am.nextRun(at(2027, 3, 12, 7))!!
        assertEquals(LocalDateTime.of(2027, 3, 15, 6, 0), next.toLocalDateTime())
    }

    @Test fun soonestAndDue() {
        val evening = Schedule("e", "r2", 18, 0, Schedule.EVERY_DAY)
        val orphan = Schedule("o", "gone", 5, 0, Schedule.EVERY_DAY)
        val list = listOf(weekdays6am, evening, orphan)
        val routines = setOf("r1", "r2")
        // the orphan (routine deleted) at 5:00 is ignored
        assertEquals(at(2026, 12, 23, 6), Scheduler.next(list, routines, at(2026, 12, 23, 4)))
        assertEquals(listOf(weekdays6am), Scheduler.dueAt(list, routines, at(2026, 12, 23, 6)))
        assertEquals(listOf(evening), Scheduler.dueAt(list, routines, at(2026, 12, 26, 18))) // Saturday
        assertTrue(Scheduler.dueAt(list, routines, at(2026, 12, 23, 6, 1)).isEmpty())
    }

    @Test fun jsonRoundTrip() {
        val once = Schedule("c", "r1", 18, 5, emptySet(), LocalDate.of(2026, 12, 31), enabled = false)
        assertEquals(once, scheduleFromJson(once.toJson()))
        assertEquals(weekdays6am, scheduleFromJson(weekdays6am.toJson()))
    }
}
