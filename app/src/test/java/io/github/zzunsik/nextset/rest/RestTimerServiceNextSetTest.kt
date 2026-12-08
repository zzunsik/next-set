package io.github.zzunsik.nextset.rest

import android.app.Notification
import android.app.NotificationManager
import android.os.Looper
import io.github.zzunsik.nextset.NextSetApplication
import io.github.zzunsik.nextset.domain.model.BodyPart
import io.github.zzunsik.nextset.domain.model.Equipment
import io.github.zzunsik.nextset.domain.model.ExerciseDraft
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Weight
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * 서비스는 저장소에서 읽은 다음 세트를 따라 휴식 중 알림을 고친다(LOG-22). 알림 버튼으로 서비스를 다시 띄우면
 * 다음 세트가 첫 알림보다 늦게 도착한다. 그때도 알림에 다음 세트와 '세트 완료'가 붙어야 한다. 종목과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
class RestTimerServiceNextSetTest {
    private val app = RuntimeEnvironment.getApplication() as NextSetApplication
    private val container = app.container
    private val manager = app.getSystemService(NotificationManager::class.java)

    private fun idleMain() = shadowOf(Looper.getMainLooper()).idle()

    private fun ongoing(): Notification = shadowOf(manager).getNotification(RestNotifications.ONGOING_ID)

    @Test
    fun ongoingNotificationPicksUpTheNextSetThatArrivesAfterTheServiceStarted() {
        val (workoutId, first) = runBlocking {
            val exerciseId = container.exerciseRepository.addCustomExercise(
                ExerciseDraft(nameKo = "지어낸 프레스", bodyPart = BodyPart.CHEST, equipment = Equipment.BARBELL, recordType = RecordType.WEIGHT_REPS),
            )
            val workoutId = container.workoutRepository.startEmpty(Instant.parse("2026-01-01T00:00:00Z"))
            val weId = container.workoutRepository.addExercise(workoutId, exerciseId, setCount = 2)
            val sets = container.workoutRepository.observeWorkout(workoutId).first()!!.exercises.single { it.id == weId }.sets
            sets.forEach { container.workoutRepository.updateSet(it.id, SetValue(weight = Weight(40_000), reps = 8)) }
            container.workoutRepository.completeSet(sets[0].id, Instant.parse("2026-01-01T00:05:00Z"))
            workoutId to sets[0].id
        }

        container.restTimer.start(workoutId, first, seconds = 60)
        val service = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        // 다음 세트를 저장소에서 읽어 오기 전에 첫 알림이 올라간다.
        runBlocking { withContext(Dispatchers.Default) { withTimeout(5_000) { container.restNextSet.first { it != null } } } }
        idleMain()

        val notification = ongoing()
        assertEquals("다음 지어낸 프레스 2/2세트 · 40kg × 8회", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(listOf("+15초", "건너뛰기", "세트 완료"), notification.actions.map { it.title.toString() })

        container.restTimer.skip()
        idleMain()
        service.destroy()
    }
}
