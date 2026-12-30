package io.github.zzunsik.nextset.data.repository

import io.github.zzunsik.nextset.data.backup.backup
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.rule.exerciseHistory
import io.github.zzunsik.nextset.domain.rule.homeStats
import io.github.zzunsik.nextset.domain.rule.monthStats
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 완료한 세트가 없는 기록(#252)이 기록을 읽는 곳에서 어떻게 세어지는지. 운동으로는 세고 세트, 볼륨, 최고 기록에는 넣지 않는다. */
@RunWith(RobolectricTestRunner::class)
class UnfinishedRecordReadsTest {
    /** 메모와 종목 둘. 벤치는 무게만 적었다. */
    private suspend fun TestDb.unfinished(start: Long, routineId: Long? = null): Long {
        val id = workouts.addPastWorkout(at(start), at(start + 45), routineId)
        workouts.updateWorkoutNote(id, "지어낸 메모")
        workouts.addExercise(id, PULL_UP)
        val bench = workouts.addExercise(id, BENCH, setCount = 0)
        workouts.updateSet(workouts.addSet(bench), SetValue(weight = Weight(90_000)))
        return id
    }

    private suspend fun TestDb.finished(): List<Workout> = workouts.observeFinishedWorkouts().first()

    @Test
    fun aloneItCountsAsAWorkoutWithoutSets() = runTest {
        TestDb().seed().use { db ->
            db.unfinished(0)
            val workouts = db.finished()

            val month = monthStats(workouts, at(600), ZoneOffset.UTC)
            assertEquals(listOf(1L, 45L, 0L, 0L), listOf(month.count.toLong(), month.averageMinutes, month.volumeGrams, month.recordCount.toLong()))

            val home = homeStats(workouts, at(600), ZoneOffset.UTC)!!
            assertEquals(1, home.count)
            assertEquals(0L, home.volumeGrams)
            assertNull(home.latestRecord)

            val bench = exerciseHistory(BENCH, RecordType.WEIGHT_REPS, workouts)
            assertEquals(listOf(0, 0), listOf(bench.entries.size, bench.trend.size))
            assertNull(bench.record)
        }
    }

    /** 적다 만 90kg이 직전 기록이나 최고 기록이 되지 않는다. */
    @Test
    fun itDoesNotBecomeThePreviousOrBestRecord() = runTest {
        TestDb().seed().use { db ->
            db.finishedWorkout(at(0), mapOf(BENCH to listOf(wr(60_000, 10))))
            db.unfinished(1_000)
            assertEquals(listOf(wr(60_000, 10)), db.workouts.getPreviousSets(BENCH, RecordType.WEIGHT_REPS, at(2_000)))
            assertEquals(wr(60_000, 10), db.workouts.observePersonalRecord(BENCH).first()?.value)
            assertEquals(1, exerciseHistory(BENCH, RecordType.WEIGHT_REPS, db.finished()).entries.size)
        }
    }

    @Test
    fun homeShowsTheRoutineOfTheRecord() = runTest {
        TestDb().seed().use { db ->
            val routine = db.routines.addRoutine("지어낸 루틴")
            db.unfinished(0, routine)
            val home = db.routines.observeHome().first()
            assertEquals(listOf(45L), home.routines.map { it.lastMinutes })
            assertEquals(listOf(at(0)), home.routines.map { it.lastStartedAt })
        }
    }

    @Test
    fun exportAndImportKeepWhatWasTyped() = runTest {
        TestDb().seed().use { source ->
            source.unfinished(0)
            val text = source.backup().exportText(at(600))
            TestDb().seed().use { target ->
                target.backup().replaceAll(target.backup().check(text))
                val imported = target.finished().single()
                assertEquals("지어낸 메모", imported.note)
                assertEquals(
                    listOf(PULL_UP to listOf(SetValue.EMPTY), BENCH to listOf(SetValue(weight = Weight(90_000)))),
                    imported.exercises.map { exercise -> exercise.exercise.id to exercise.sets.map { it.value } },
                )
                assertEquals("가져온 기록은 빈 기록으로 보지 않는다", false, target.workouts.deleteRecordIfBlank(imported.id))
            }
        }
    }
}
