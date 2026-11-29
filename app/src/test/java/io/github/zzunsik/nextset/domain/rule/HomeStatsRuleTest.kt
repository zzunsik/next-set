package io.github.zzunsik.nextset.domain.rule

import io.github.zzunsik.nextset.domain.model.*
import io.github.zzunsik.nextset.domain.model.Target
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

/** 날짜와 값은 모두 테스트용이다. 한국 시간 월요일 경계를 확인한다. */
class HomeStatsRuleTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val monday = Instant.parse("2026-11-22T15:00:00Z")
    private val now = monday.plusSeconds(6 * 86400)

    private fun workout(id: Long, start: Instant, kg: Int = 60, position: Int = 0): Workout {
        val exercise = Exercise("bench", "벤치", null, emptyList(), BodyPart.CHEST, null, Equipment.BARBELL, RecordType.WEIGHT_REPS, true, false, null)
        val block = WorkoutExercise(id, id, exercise, position, RecordType.WEIGHT_REPS, null, Target.NONE,
            listOf(WorkoutSet(id, id, 0, SetValue(Weight(kg * 1000), 10), start.plusSeconds(60))))
        return Workout(id, 1, "루틴", start, start.plusSeconds(3600), null, listOf(block))
    }

    @Test fun noFinishedWorkoutsHidesStats() {
        assertNull(homeStats(emptyList(), now, zone))
        assertNull(homeStats(listOf(workout(1, monday).copy(finishedAt = null)), now, zone))
    }

    @Test fun mondayBoundaryAndTwoWorkoutsOnOneDay() {
        val stats = homeStats(listOf(workout(1, monday.minusSeconds(1)), workout(2, monday), workout(3, monday.plusSeconds(7200))), now, zone)!!
        assertEquals(2, stats.count)
        assertEquals(setOf(DayOfWeek.MONDAY), stats.activeDays)
        assertEquals(listOf(1_200_000L, 0L, 0L, 0L, 0L, 0L, 0L), stats.dailyVolumeGrams)
    }

    @Test fun oldWorkoutsKeepZeroWeekAndNoFirstRecord() {
        val stats = homeStats(listOf(workout(1, monday.minusSeconds(86400))), now, zone)!!
        assertEquals(0, stats.count)
        assertEquals(0L, stats.volumeGrams)
        assertTrue(stats.activeDays.isEmpty())
        assertNull(stats.latestRecord)
    }

    @Test fun incompleteAndFutureWorkoutsAreExcluded() {
        val old = workout(1, monday)
        val futureEnd = workout(2, now.minusSeconds(10))
        val running = workout(3, monday.plusSeconds(7200)).copy(finishedAt = null)
        assertEquals(1, homeStats(listOf(old, futureEnd, running, workout(4, now.plusSeconds(1))), now, zone)!!.count)
    }

    @Test fun repsOnlyStillCountsButHasZeroVolume() {
        val base = workout(1, monday)
        val block = base.exercises.single().let { it.copy(recordType = RecordType.REPS, sets = it.sets.map { set -> set.copy(value = SetValue(reps = 10)) }) }
        val stats = homeStats(listOf(base.copy(exercises = listOf(block))), now, zone)!!
        assertEquals(1, stats.count)
        assertEquals(0L, stats.volumeGrams)
    }

    @Test fun recordUsesLatestFinishAndFirstExerciseThenBestSet() {
        val old = workout(1, monday.minusSeconds(86400))
        val latest = workout(2, monday, kg = 65)
        val first = latest.exercises.single().let { block -> block.copy(sets = block.sets + WorkoutSet(20, 2, 1, SetValue(Weight(70000), 5), monday.plusSeconds(120))) }
        val other = first.copy(id = 3, position = 1, sets = listOf(WorkoutSet(30, 3, 0, SetValue(Weight(80000), 5), monday.plusSeconds(120))))
        val stats = homeStats(listOf(old, latest.copy(exercises = listOf(other, first))), now, zone)!!
        assertEquals(SetValue(Weight(70000), 5), stats.latestRecord!!.value)
        assertEquals(latest.finishedAt, stats.latestRecord.finishedAt)
    }

    @Test fun recordHasNoWeekLimit() {
        val stats = homeStats(listOf(workout(1, monday.minusSeconds(3 * 86400)), workout(2, monday.minusSeconds(2 * 86400), 65)), now, zone)!!
        assertEquals(0, stats.count)
        assertNotNull(stats.latestRecord)
    }
}
