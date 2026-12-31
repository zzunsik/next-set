package io.github.zzunsik.nextset.ui.workout

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.ui.ViewModelJobs
import io.github.zzunsik.nextset.ui.exercise.MainDispatcherRule
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 나가기를 마친 뒤 화면이 닫기 전에 다른 화면을 열었으면 나가지 않은 것이다(#236, #246). */
@RunWith(RobolectricTestRunner::class)
class WorkoutCloseRequestTest {
    @get:Rule
    val main = MainDispatcherRule()

    private lateinit var db: TestDb
    private val store = ViewModelStore()
    private val viewModelJobs = ViewModelJobs()

    /** 버리기의 결과. 부른 차례대로 하나씩 쓴다. */
    private val discards = ArrayDeque<Boolean>()

    @Before
    fun setUp() = runBlocking { db = TestDb().seed(); Unit }

    @After
    fun tearDown() {
        viewModelJobs.clearAndAwait(store)
        db.close()
    }

    private fun viewModel(): WorkoutViewModel {
        val id = runBlocking { db.workouts.startEmpty(at(0)) }
        val workouts = object : WorkoutRepository by db.workouts {
            override suspend fun discardWorkoutIfUntouched(workoutId: Long) = discards.removeFirst()
        }
        val factory = viewModelFactory { initializer { WorkoutViewModel(workouts, db.routines, id) } }
        return viewModelJobs.track(ViewModelProvider.create(store, factory)[WorkoutViewModel::class])
    }

    @Test
    fun openingAnotherScreenWithdrawsTheRequest() {
        discards += false
        val workout = viewModel()
        workout.onLeave()
        assertEquals("닫아 달라고 했다", true, workout.closeRequest.value.value)
        workout.onOpened()
        assertEquals("요청을 거뒀다", false, workout.closeRequest.value.value)
    }

    /** 두 번째 나가기에는 버릴 운동이 이미 없다. 닫히는 중인 화면의 버튼을 되살리지 않는다. */
    @Test
    fun secondLeaveKeepsTheClosingMark() {
        discards += listOf(true, false)
        val workout = viewModel()
        workout.onLeave()
        workout.onLeave()
        assertEquals("두 번 다 버려 봤다", 0, discards.size)
        assertEquals(true, workout.isClosing)
    }
}
