package io.github.zzunsik.nextset.domain.rest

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

/** 휴식 알림에 적는 끝낸 세트와 다음 종목(#171 A·B·F). 이름과 값은 지어낸 것이다. */
class RestNoticeTest {
    private var nextId = 1L

    private fun exercise(name: String) = Exercise(
        id = name, nameKo = name, nameEn = null, aliases = emptyList(), bodyPart = BodyPart.CHEST, subPart = null,
        equipment = Equipment.BARBELL, recordType = RecordType.WEIGHT_REPS, isBuiltin = true, isArchived = false, restSeconds = null,
    )

    private fun we(id: Long, name: String, position: Int, vararg doneAt: Long?) = WorkoutExercise(
        id = id, workoutId = 1, exercise = exercise(name), position = position, recordType = RecordType.WEIGHT_REPS,
        note = null, target = Target.NONE,
        sets = doneAt.mapIndexed { i, at -> WorkoutSet(nextId++, id, i, SetValue(Weight.kg(60), 10), at?.let(Instant::ofEpochSecond)) },
    )

    private fun workout(vararg exercises: WorkoutExercise, finishedAt: Instant? = null) =
        Workout(1, 7, "루틴", Instant.EPOCH, finishedAt, null, exercises.toList())

    @Test
    fun namesTheSetThatStartedTheRestAndTheNextOneOfTheSameExercise() {
        val bench = we(1, "벤치 프레스", 0, 10, 20, null, null, null)
        val notice = workout(bench).restNotice(bench.sets[1].id)!!
        assertEquals(NotificationSetLabel("벤치 프레스", 2, 5), notice.completed)
        assertEquals(bench.sets[2].id, notice.next!!.setId)
        assertFalse(notice.nextIsNewExercise)
    }

    @Test
    fun flagsANewExerciseWhenTheNextSetMovesOn() {
        val bench = we(1, "벤치 프레스", 0, 10, 20)
        val squat = we(2, "스쿼트", 1, null, null, null, null)
        val notice = workout(bench, squat).restNotice(bench.sets[1].id)!!
        assertEquals("스쿼트", notice.next!!.exerciseName)
        assertEquals(1, notice.next!!.setNumber)
        assertTrue(notice.nextIsNewExercise)
    }

    @Test
    fun followsTheOrderRuleWhenAnEarlierSetWasLeft() {
        // 벤치 3을 남기고 스쿼트 1을 끝냈다. 다음은 스쿼트 2다(F).
        val bench = we(1, "벤치 프레스", 0, 10, 20, null)
        val squat = we(2, "스쿼트", 1, 30, null)
        val notice = workout(bench, squat).restNotice(squat.sets[0].id)!!
        assertEquals(NotificationSetLabel("스쿼트", 1, 2), notice.completed)
        assertEquals(squat.sets[1].id, notice.next!!.setId)
        assertFalse(notice.nextIsNewExercise)
    }

    @Test
    fun deletedFinishedSetLeavesOnlyTheNextSet() {
        val bench = we(1, "벤치 프레스", 0, 10, null)
        val notice = workout(bench).restNotice(999)!!
        assertNull(notice.completed)
        assertEquals(bench.sets[1].id, notice.next!!.setId)
        assertFalse(notice.nextIsNewExercise)
    }

    @Test
    fun noNoticeForAFinishedWorkout() {
        assertNull(workout(we(1, "벤치 프레스", 0, 10), finishedAt = Instant.EPOCH).restNotice(1))
    }
}
