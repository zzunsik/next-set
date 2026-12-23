package io.github.zzunsik.nextset.domain.rule

import io.github.zzunsik.nextset.domain.model.*
import io.github.zzunsik.nextset.domain.model.Target
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

/** 날짜와 값은 모두 테스트용이다. 한국 시간 1일 0시 경계를 확인한다. */
class MonthStatsRuleTest {
    private val zone = ZoneId.of("Asia/Seoul")

    /** 한국 시간 2026-12-01 00:00. */
    private val monthStart = Instant.parse("2026-11-30T15:00:00Z")
    private val now = monthStart.plusSeconds(10 * 86400)

    private val bench = Exercise("bench", "벤치", null, emptyList(), BodyPart.CHEST, null, Equipment.BARBELL, RecordType.WEIGHT_REPS, true, false, null)
    private val squat = bench.copy(id = "squat", nameKo = "스쿼트", bodyPart = BodyPart.LEGS)

    private fun workout(
        id: Long,
        start: Instant,
        kg: Int = 60,
        minutes: Long = 60,
        exercise: Exercise = bench,
        type: RecordType = RecordType.WEIGHT_REPS,
    ): Workout {
        val value = if (type == RecordType.WEIGHT_REPS) SetValue(Weight(kg * 1000), 10) else SetValue(reps = 10)
        val block = WorkoutExercise(id, id, exercise, 0, type, null, Target.NONE,
            listOf(WorkoutSet(id, id, 0, value, start.plusSeconds(60))))
        return Workout(id, 1, "루틴", start, start.plusSeconds(minutes * 60), null, listOf(block))
    }

    @Test fun monthBoundaryUsesStartTimeInZone() {
        val lastNight = workout(1, monthStart.minusSeconds(600), minutes = 30)
        val midnight = workout(2, monthStart, kg = 50)
        val stats = monthStats(listOf(lastNight, midnight), now, zone)
        assertEquals(YearMonth.of(2026, 12), stats.month)
        assertEquals(1, stats.count)
        assertEquals(500_000L, stats.volumeGrams)
        assertEquals(60L, stats.averageMinutes)
    }

    @Test fun firstDayOfMonthStartsFresh() {
        val stats = monthStats(listOf(workout(1, monthStart.minusSeconds(86400))), monthStart, zone)
        assertEquals(YearMonth.of(2026, 12), stats.month)
        assertEquals(0, stats.count)
    }

    @Test fun noWorkoutThisMonth() {
        val stats = monthStats(listOf(workout(1, monthStart.minusSeconds(86400))), now, zone)
        assertEquals(0, stats.count)
        assertEquals(0L, stats.volumeGrams)
        assertNull(stats.averageMinutes)
        assertEquals(0, stats.recordCount)
        assertEquals(0, monthStats(emptyList(), now, zone).count)
    }

    @Test fun zeroVolumeStillCountsWorkoutsAndMinutes() {
        val stats = monthStats(
            listOf(workout(1, monthStart.plusSeconds(3600), minutes = 20, type = RecordType.REPS)),
            now,
            zone,
        )
        assertEquals(1, stats.count)
        assertEquals(0L, stats.volumeGrams)
        assertEquals(20L, stats.averageMinutes)
    }

    @Test fun averageMinutesDropsFraction() {
        val stats = monthStats(
            listOf(workout(1, monthStart.plusSeconds(3600), minutes = 48), workout(2, monthStart.plusSeconds(86400), minutes = 49)),
            now,
            zone,
        )
        assertEquals(48L, stats.averageMinutes)
        assertEquals(1_200_000L, stats.volumeGrams)
    }

    @Test fun unfinishedAndFutureWorkoutsAreExcluded() {
        val running = workout(1, monthStart.plusSeconds(3600)).copy(finishedAt = null)
        val endsLater = workout(2, now.minusSeconds(60))
        val startsLater = workout(3, now.plusSeconds(60))
        assertEquals(0, monthStats(listOf(running, endsLater, startsLater), now, zone).count)
    }

    @Test fun recordCountSumsBlocksWithRecordsThisMonthOnly() {
        val lastMonth = workout(1, monthStart.minusSeconds(5 * 86400), kg = 50)
        // 지난달 기록을 넘은 이번 달 첫 운동: 벤치 한 블록. 스쿼트는 처음 한 종목이라 기록이 아니다.
        val first = workout(2, monthStart.plusSeconds(86400), kg = 60).let { w ->
            w.copy(exercises = w.exercises + workout(3, w.startedAt, exercise = squat).exercises.single().copy(position = 1))
        }
        // 같은 무게, 같은 횟수는 넘은 것이 아니다.
        val same = workout(4, monthStart.plusSeconds(2 * 86400), kg = 60)
        // 무게가 같고 횟수가 늘면 넘은 것이다.
        val moreReps = workout(5, monthStart.plusSeconds(3 * 86400), kg = 60).let { w ->
            val block = w.exercises.single()
            w.copy(exercises = listOf(block.copy(sets = block.sets.map { it.copy(value = SetValue(Weight(60_000), 12)) })))
        }
        val stats = monthStats(listOf(lastMonth, first, same, moreReps), now, zone)
        assertEquals(3, stats.count)
        assertEquals(2, stats.recordCount)
    }
}
