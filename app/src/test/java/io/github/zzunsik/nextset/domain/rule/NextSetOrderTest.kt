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

/**
 * 다음 세트를 고르는 순서(#171 F). 방금 완료한 세트(가장 나중에 완료한 세트) 뒤에서 순서대로 완료하지 않은 첫 세트를 고르고,
 * 뒤에 없으면 앞으로 돌아가 남겨 둔 세트를 고른다. 완료한 세트가 없으면 위에서부터다. 이름과 값은 지어낸 것이다.
 */
class NextSetOrderTest {
    private var nextId = 1L

    private fun exercise(id: String) = Exercise(
        id = id, nameKo = id, nameEn = null, aliases = emptyList(), bodyPart = BodyPart.CHEST, subPart = null,
        equipment = Equipment.BARBELL, recordType = RecordType.WEIGHT_REPS, isBuiltin = true, isArchived = false, restSeconds = null,
    )

    /** [doneAt]은 세트마다 완료한 시각(초). null이면 완료하지 않았다. */
    private fun we(id: Long, position: Int, vararg doneAt: Long?) = WorkoutExercise(
        id = id, workoutId = 1, exercise = exercise("e$id"), position = position, recordType = RecordType.WEIGHT_REPS,
        note = null, target = Target.NONE,
        sets = doneAt.mapIndexed { i, at -> WorkoutSet(nextId++, id, i, SetValue(Weight.kg(60), 10), at?.let(Instant::ofEpochSecond)) },
    )

    private fun workout(vararg exercises: WorkoutExercise) = Workout(1, 7, "루틴", Instant.EPOCH, null, null, exercises.toList())

    @Test
    fun movesForwardFromTheJustCompletedSetPastASkippedOne() {
        // 벤치 1·2 완료, 3 남김 → 스쿼트 1 완료. 다음은 벤치 3이 아니라 스쿼트 2다.
        val bench = we(1, 0, 10, 20, null)
        val squat = we(2, 1, 30, null, null)
        assertEquals(squat.sets[1], workout(bench, squat).nextSet()!!.set)
    }

    @Test
    fun crossesToTheNextExerciseAfterTheLastSetOfOne() {
        val bench = we(1, 0, 10, null)
        val squat = we(2, 1, 20, 30)
        val row = we(3, 2, null, null)
        assertEquals("스쿼트를 다 끝내면 뒤의 로우로 간다", row.sets[0], workout(bench, squat, row).nextSet()!!.set)
    }

    @Test
    fun wrapsToTheEarlierSkippedSetWhenNothingIsLeftBehind() {
        val bench = we(1, 0, 10, 20, null)
        val squat = we(2, 1, 30, 40, 50)
        val next = workout(bench, squat).nextSet()!!
        assertEquals(bench, next.exercise)
        assertEquals(bench.sets[2], next.set)
    }

    @Test
    fun startsFromTheTopWithoutAReferenceSet() {
        val bench = we(1, 0, null, null)
        val squat = we(2, 1, null)
        assertEquals(bench.sets[0], workout(bench, squat).nextSet()!!.set)
    }

    @Test
    fun theReferenceIsTheLatestCompletionNotTheLowestPosition() {
        // 스쿼트 1을 먼저 하고 나중에 벤치 1을 했다. 기준은 벤치 1이라 다음은 벤치 2다.
        val bench = we(1, 0, 40, null)
        val squat = we(2, 1, 30, null)
        assertEquals(bench.sets[1], workout(bench, squat).nextSet()!!.set)
    }

    @Test
    fun noNextSetOnceEverySetIsDone() {
        assertNull(workout(we(1, 0, 10, 20), we(2, 1, 30)).nextSet())
    }
}
