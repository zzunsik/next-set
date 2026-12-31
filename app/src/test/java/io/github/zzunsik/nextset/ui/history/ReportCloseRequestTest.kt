package io.github.zzunsik.nextset.ui.history

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.ui.ViewModelJobs
import io.github.zzunsik.nextset.ui.exercise.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 기록 상세의 나가기를 마치기 전이나 마친 뒤에 다른 화면을 열었으면 나가지 않은 것이다(#236, #246). */
@RunWith(RobolectricTestRunner::class)
class ReportCloseRequestTest {
    @get:Rule
    val main = MainDispatcherRule()

    private lateinit var db: TestDb
    private val store = ViewModelStore()
    private val viewModelJobs = ViewModelJobs()

    /** 정리(`prune`)가 기록을 읽기를 기다리는 문. */
    private var prune = CompletableDeferred(Unit)

    /** 빈 기록 지우기의 결과. 부른 차례대로 하나씩 쓴다. */
    private val deletes = ArrayDeque<() -> Boolean>()

    @Before
    fun setUp() = runBlocking { db = TestDb().seed(); Unit }

    @After
    fun tearDown() {
        viewModelJobs.clearAndAwait(store)
        db.close()
    }

    private fun viewModel(isNew: Boolean): WorkoutReportViewModel {
        val id = runBlocking { db.workouts.addPastWorkout(at(5_000), at(5_060), null) }
        val workouts = object : WorkoutRepository by db.workouts {
            override suspend fun deleteRecordIfBlank(workoutId: Long) = deletes.removeFirst()()

            /** 정리할 것이 없는 기록. */
            override fun observeWorkout(id: Long): Flow<Workout?> = flow {
                prune.await()
                emit(null)
            }
        }
        val factory = viewModelFactory { initializer { WorkoutReportViewModel(workouts, id, isNew = isNew) } }
        return viewModelJobs.track(ViewModelProvider.create(store, factory)[WorkoutReportViewModel::class])
    }

    @Test
    fun openingAnotherScreenWithdrawsTheRequest() {
        val report = viewModel(isNew = false)
        report.leave()
        assertEquals("닫아 달라고 했다", true, report.closeRequest.value.value)
        report.onOpened()
        assertEquals("요청을 거뒀다", false, report.closeRequest.value.value)
    }

    /** 정리하는 사이에 다른 화면을 열었다. */
    @Test
    fun openingAnotherScreenWhilePruningCancelsTheLeave() {
        prune = CompletableDeferred()
        val report = viewModel(isNew = false)
        report.leave()
        report.onOpened()
        prune.complete(Unit)
        assertEquals("닫아 달라고 하지 않는다", false, report.closeRequest.value.value)
        report.leave()
        assertEquals("새로 나가면 닫아 달라고 한다", true, report.closeRequest.value.value)
    }

    /** 저장소가 지우기를 거부하면 화면이 남는다. 버튼이 다시 먹는다. */
    @Test
    fun refusedDeleteTakesBackTheClosingMark() {
        val report = viewModel(isNew = true)
        var whileDeleting: Boolean? = null
        deletes += {
            whileDeleting = report.isClosing
            throw IllegalArgumentException("지어낸 거부")
        }
        report.leave()
        assertEquals("지우는 동안에는 닫는 중이다", true, whileDeleting)
        assertEquals(false, report.isClosing)
        assertEquals(false, report.closeRequest.value.value)
    }

    /** 두 번째 나가기에는 지울 기록이 이미 없다. 닫히는 중인 화면의 버튼을 되살리지 않는다. */
    @Test
    fun secondLeaveKeepsTheClosingMark() {
        deletes += listOf({ true }, { false })
        val report = viewModel(isNew = true)
        report.leave()
        report.leave()
        assertEquals("두 번 다 지워 봤다", 0, deletes.size)
        assertEquals(true, report.isClosing)
    }
}
