package io.github.zzunsik.nextset.domain.rule

import io.github.zzunsik.nextset.domain.model.BodyPart
import io.github.zzunsik.nextset.domain.model.Equipment
import io.github.zzunsik.nextset.domain.model.Exercise
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Target
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.model.WorkoutExercise
import io.github.zzunsik.nextset.domain.model.WorkoutSet
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 운동 요약과 기록 상세의 새 값(docs/DESIGN.md "운동 요약", HIST-07, HIST-08). 값은 지어낸 것이다. */
class ReportRulesTest {
    private var nextId = 1L

    private fun wr(kg: Double, reps: Int) = SetValue(weight = Weight((kg * 1000).toInt()), reps = reps)
    private fun reps(reps: Int) = SetValue(reps = reps)
    private fun seconds(s: Int) = SetValue(durationSeconds = s)

    private fun at(minutes: Long): Instant = Instant.parse("2026-01-01T00:00:00Z").plusSeconds(minutes * 60)

    private data class S(val value: SetValue, val done: Boolean = true)

    private fun exercise(id: String, type: RecordType, vararg sets: S) = WorkoutExercise(
        id = nextId++,
        workoutId = 0,
        exercise = Exercise(id, "종목 $id", null, emptyList(), BodyPart.CHEST, null, Equipment.BARBELL, type, true, false, null),
        position = 0,
        recordType = type,
        note = null,
        target = Target.NONE,
        sets = sets.mapIndexed { index, set -> WorkoutSet(nextId++, 0, index, set.value, if (set.done) at(1) else null) },
    )

    private fun workout(start: Long, vararg exercises: WorkoutExercise, routineId: Long? = 1, finished: Boolean = true) = Workout(
        id = nextId++,
        routineId = routineId,
        routineName = routineId?.let { "루틴 $it" },
        startedAt = at(start),
        finishedAt = if (finished) at(start + 50) else null,
        note = null,
        exercises = exercises.mapIndexed { index, e -> e.copy(position = index) },
    )

    private fun bench(vararg sets: S) = exercise("bench", RecordType.WEIGHT_REPS, *sets)

    // ---- 이전 최고 기록 ----

    @Test
    fun previousBestLooksOnlyAtEarlierFinishedWorkoutsOfTheSameRecordType() {
        val first = workout(0, bench(S(wr(60.0, 10)), S(wr(62.5, 5))))
        val unfinished = workout(100, bench(S(wr(100.0, 1))), finished = false)
        val otherType = workout(200, exercise("bench", RecordType.REPS, S(reps(30))))
        val incomplete = workout(300, bench(S(wr(90.0, 3), done = false)))
        val now = workout(1_000, bench(S(wr(65.0, 5))))
        val later = workout(2_000, bench(S(wr(80.0, 5))))
        val all = listOf(first, unfinished, otherType, incomplete, now, later)

        assertEquals(wr(62.5, 5), now.previousBest("bench", RecordType.WEIGHT_REPS, all))
        assertNull("처음 한 종목", first.previousBest("bench", RecordType.WEIGHT_REPS, all))
        assertNull("다른 종목", now.previousBest("squat", RecordType.WEIGHT_REPS, all))
    }

    @Test
    fun workoutsStartedAtTheSameTimeAreNotEarlier() {
        val a = workout(0, bench(S(wr(60.0, 10))))
        val b = workout(0, bench(S(wr(70.0, 10))))
        assertNull(b.previousBest("bench", RecordType.WEIGHT_REPS, listOf(a, b)))
    }

    @Test
    fun sameWeightWithMoreRepsShowsThePreviousReps() {
        assertEquals(PreviousRecordValue.Reps(5), previousRecordValue(RecordType.WEIGHT_REPS, wr(62.5, 6), wr(62.5, 5)))
    }

    @Test
    fun heavierWeightShowsThePreviousWeight() {
        assertEquals(
            PreviousRecordValue.Kg(Weight(62_500)),
            previousRecordValue(RecordType.WEIGHT_REPS, wr(65.0, 5), wr(62.5, 8)),
        )
    }

    @Test
    fun repsAndDurationShowTheirOwnValue() {
        assertEquals(PreviousRecordValue.Reps(10), previousRecordValue(RecordType.REPS, reps(12), reps(10)))
        assertEquals(PreviousRecordValue.Duration(45), previousRecordValue(RecordType.DURATION, seconds(60), seconds(45)))
    }

    // ---- 최근 다섯 번 ----

    @Test
    fun recentVolumesKeepTheLastFiveUpToThisWorkoutOldestFirst() {
        val earlier = (1..6).map { i -> workout(i * 100L, bench(S(wr(10.0 * i, 10)))) }
        val now = workout(1_000, bench(S(wr(100.0, 10))))
        val later = workout(2_000, bench(S(wr(200.0, 10))))
        val otherRoutine = workout(900, bench(S(wr(300.0, 10))), routineId = 2)
        val volumes = now.recentRoutineVolumes(earlier + now + later + otherRoutine)
        // 앞선 여섯 건 가운데 뒤의 넷(30·40·50·60kg × 10)과 이번(100kg × 10).
        assertEquals(listOf(300_000L, 400_000L, 500_000L, 600_000L, 1_000_000L), volumes)
    }

    @Test
    fun routineWithFewerThanFiveRecordsShowsWhatItHas() {
        val before = workout(0, bench(S(wr(60.0, 10))))
        val now = workout(100, bench(S(wr(62.5, 10))))
        assertEquals(listOf(600_000L, 625_000L), now.recentRoutineVolumes(listOf(now, before)))
    }

    @Test
    fun noRecentVolumesForAnEmptyWorkoutOrTheFirstOfARoutine() {
        val empty = workout(100, bench(S(wr(60.0, 10))), routineId = null)
        val emptyBefore = workout(0, bench(S(wr(60.0, 10))), routineId = null)
        assertEquals(emptyList<Long>(), empty.recentRoutineVolumes(listOf(emptyBefore, empty)))
        val first = workout(0, bench(S(wr(60.0, 10))))
        assertEquals(emptyList<Long>(), first.recentRoutineVolumes(listOf(first)))
    }

    // ---- 종목별 볼륨 ----

    @Test
    fun exerciseVolumesCountCompletedWeightRepsSetsInOrder() {
        val w = workout(
            0,
            bench(S(wr(60.0, 10)), S(wr(62.5, 8)), S(wr(100.0, 10), done = false)),
            exercise("pull-up", RecordType.REPS, S(reps(12))),
            exercise("squat", RecordType.WEIGHT_REPS, S(wr(100.0, 5))),
        )
        val volumes = w.exerciseVolumes()
        assertEquals(listOf("종목 bench", "종목 squat"), volumes.map { it.name })
        assertEquals(listOf(1_100_000L, 500_000L), volumes.map { it.volumeGrams })
        assertEquals(w.stats().volumeGrams, volumes.sumOf { it.volumeGrams })
    }

    @Test
    fun workoutWithoutVolumeHasNoExerciseVolumes() {
        val w = workout(
            0,
            exercise("pull-up", RecordType.REPS, S(reps(12))),
            exercise("plank", RecordType.DURATION, S(seconds(60))),
            bench(S(wr(60.0, 10), done = false)),
        )
        assertEquals(0L, w.stats().volumeGrams)
        assertEquals(emptyList<ExerciseVolume>(), w.exerciseVolumes())
    }
}
