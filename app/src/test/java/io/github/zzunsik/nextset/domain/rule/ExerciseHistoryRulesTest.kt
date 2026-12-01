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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 종목별 기록(HIST-10~HIST-13). 값은 지어낸 것이다. */
class ExerciseHistoryRulesTest {
    private var nextId = 1L

    private fun wr(kg: Double, reps: Int) = SetValue(weight = Weight((kg * 1000).toInt()), reps = reps)
    private fun reps(reps: Int) = SetValue(reps = reps)

    private fun at(minutes: Long): Instant = Instant.parse("2026-01-01T00:00:00Z").plusSeconds(minutes * 60)

    private data class S(val value: SetValue, val done: Boolean = true)

    private fun exercise(id: String, type: RecordType, vararg sets: S) = WorkoutExercise(
        id = nextId++,
        workoutId = 0,
        exercise = Exercise(id, id, null, emptyList(), BodyPart.CHEST, null, Equipment.BARBELL, type, true, false, null),
        position = 0,
        recordType = type,
        note = null,
        target = Target.NONE,
        sets = sets.mapIndexed { index, set -> WorkoutSet(nextId++, 0, index, set.value, if (set.done) at(1) else null) },
    )

    private fun workout(start: Long, vararg exercises: WorkoutExercise, finished: Boolean = true) = Workout(
        id = nextId++,
        routineId = 1,
        routineName = "상체",
        startedAt = at(start),
        finishedAt = if (finished) at(start + 60) else null,
        note = null,
        exercises = exercises.mapIndexed { index, e -> e.copy(position = index) },
    )

    @Test
    fun entriesAreTheFinishedWorkoutsWithTheExerciseNewestFirst() {
        val old = workout(0, exercise("bench", RecordType.WEIGHT_REPS, S(wr(60.0, 10))))
        val other = workout(100, exercise("squat", RecordType.WEIGHT_REPS, S(wr(80.0, 5))))
        val new = workout(200, exercise("bench", RecordType.WEIGHT_REPS, S(wr(62.5, 8)), S(wr(70.0, 5), done = false)))
        val running = workout(300, exercise("bench", RecordType.WEIGHT_REPS, S(wr(90.0, 1))), finished = false)

        val history = exerciseHistory("bench", RecordType.WEIGHT_REPS, listOf(old, other, new, running))

        assertEquals(listOf(new.id, old.id), history.entries.map { it.workoutId })
        assertEquals("완료한 세트만 적는다", listOf(wr(62.5, 8)), history.entries.first().sets.map { it.value })
    }

    @Test
    fun twoBlocksOfTheSameExerciseAreOneEntry() {
        val w = workout(0, exercise("bench", RecordType.WEIGHT_REPS, S(wr(60.0, 10))), exercise("bench", RecordType.WEIGHT_REPS, S(wr(50.0, 12))))
        val entry = exerciseHistory("bench", RecordType.WEIGHT_REPS, listOf(w)).entries.single()
        assertEquals(listOf(wr(60.0, 10), wr(50.0, 12)), entry.sets.map { it.value })
    }

    @Test
    fun trendIsTheBestSetOfEachWorkoutOldestFirst() {
        val a = workout(0, exercise("bench", RecordType.WEIGHT_REPS, S(wr(60.0, 10)), S(wr(65.0, 5))))
        val b = workout(100, exercise("bench", RecordType.WEIGHT_REPS, S(wr(62.5, 8))))
        val history = exerciseHistory("bench", RecordType.WEIGHT_REPS, listOf(b, a))
        assertEquals(listOf(wr(65.0, 5), wr(62.5, 8)), history.trend.map { it.value })
        assertEquals(listOf(65_000, 62_500), history.trend.map { trendValue(RecordType.WEIGHT_REPS, it.value) })
    }

    @Test
    fun trendKeepsTheLatestPoints() {
        val workouts = (1..25).map { workout(it * 100L, exercise("pull-up", RecordType.REPS, S(reps(it)))) }
        val trend = exerciseHistory("pull-up", RecordType.REPS, workouts).trend
        assertEquals(EXERCISE_TREND_LIMIT, trend.size)
        assertEquals((6..25).toList(), trend.map { it.value.reps })
    }

    @Test
    fun theRecordIsTheFirstToReachTheBestValue() {
        val first = workout(0, exercise("bench", RecordType.WEIGHT_REPS, S(wr(70.0, 5))))
        workout(50, exercise("bench", RecordType.WEIGHT_REPS, S(wr(65.0, 8))))
        val same = workout(100, exercise("bench", RecordType.WEIGHT_REPS, S(wr(70.0, 5))))
        val history = exerciseHistory("bench", RecordType.WEIGHT_REPS, listOf(same, first))
        assertEquals(first.id, history.record?.workoutId)
        assertEquals(wr(70.0, 5), history.record?.value)
    }

    @Test
    fun trendAndRecordUseOnlyTheCurrentRecordType() {
        val asReps = workout(0, exercise("pull-up", RecordType.REPS, S(reps(15))))
        val weighted = workout(100, exercise("pull-up", RecordType.WEIGHT_REPS, S(wr(10.0, 6))))
        val history = exerciseHistory("pull-up", RecordType.WEIGHT_REPS, listOf(asReps, weighted))
        assertEquals("목록에는 방식이 달라도 넣는다", 2, history.entries.size)
        assertEquals(listOf(weighted.id), history.trend.map { it.workoutId })
        assertEquals(weighted.id, history.record?.workoutId)
    }

    @Test
    fun entriesMarkSetsThatBrokeTheRecordAtTheTime() {
        val a = workout(0, exercise("bench", RecordType.WEIGHT_REPS, S(wr(60.0, 10))))
        val b = workout(100, exercise("bench", RecordType.WEIGHT_REPS, S(wr(65.0, 5))))
        val c = workout(200, exercise("bench", RecordType.WEIGHT_REPS, S(wr(62.5, 8))))
        val entries = exerciseHistory("bench", RecordType.WEIGHT_REPS, listOf(a, b, c)).entries.associateBy { it.workoutId }
        assertFalse("처음 한 기록은 표시하지 않는다", entries.getValue(a.id).hasRecord)
        assertTrue(entries.getValue(b.id).hasRecord)
        assertFalse(entries.getValue(c.id).hasRecord)
    }

    @Test
    fun noRecordsGiveAnEmptyHistory() {
        val history = exerciseHistory("bench", RecordType.WEIGHT_REPS, emptyList())
        assertNull(history.record)
        assertTrue(history.trend.isEmpty())
        assertTrue(history.entries.isEmpty())
    }
}
