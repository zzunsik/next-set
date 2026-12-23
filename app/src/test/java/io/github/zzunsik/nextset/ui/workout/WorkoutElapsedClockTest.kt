package io.github.zzunsik.nextset.ui.workout

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkoutElapsedClockTest {
    private val start = Instant.parse("2026-01-01T00:00:00Z")

    @Test fun elapsedClockChangesToHoursAtOneHour() {
        assertEquals("0:00", workoutElapsedClock(start, start))
        assertEquals("32:10", workoutElapsedClock(start, start.plusSeconds(1930)))
        assertEquals("59:59", workoutElapsedClock(start, start.plusSeconds(3599)))
        assertEquals("1:00:00", workoutElapsedClock(start, start.plusSeconds(3600)))
        assertEquals("1:02:10", workoutElapsedClock(start, start.plusSeconds(3730)))
    }

    @Test fun timeBeforeStartDoesNotProduceNegativeElapsedTime() {
        assertEquals("0:00", workoutElapsedClock(start, start.minusSeconds(1)))
    }
}
