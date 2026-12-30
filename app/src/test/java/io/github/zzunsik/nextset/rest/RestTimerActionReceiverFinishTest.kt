package io.github.zzunsik.nextset.rest

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * "모든 세트 완료" 알림의 '운동 끝내기'가 리시버를 거쳐 운동을 끝내고 "운동 완료" 알림을 남기는가(#171 E).
 * 앱의 진짜 컨테이너와 리시버로 돌린다. 종목과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
class RestTimerActionReceiverFinishTest {
    private val app = RuntimeEnvironment.getApplication() as NextSetApplication
    private val container = app.container
    private val manager = app.getSystemService(NotificationManager::class.java)

    @Test
    fun finishButtonFinishesTheWorkoutAndLeavesTheFinishedNotice() {
        // 마지막 세트 뒤 20분이 지나면 알림에서 끝내지 않고 운동 시간을 고르게 한다(#255). 리시버는 실제 시각을 쓰므로 방금 완료한 것으로 둔다.
        val completedAt = Instant.now().minusSeconds(60)
        val workoutId = runBlocking {
            val exerciseId = container.exerciseRepository.addCustomExercise(
                ExerciseDraft(nameKo = "지어낸 프레스", bodyPart = BodyPart.CHEST, equipment = Equipment.BARBELL, recordType = RecordType.WEIGHT_REPS),
            )
            val workoutId = container.workoutRepository.startEmpty(completedAt.minusSeconds(300))
            container.workoutRepository.addExercise(workoutId, exerciseId, setCount = 1)
            val set = container.workoutRepository.observeWorkout(workoutId).first()!!.exercises.single().sets.single()
            container.workoutRepository.updateSet(set.id, SetValue(weight = Weight(40_000), reps = 8))
            container.workoutRepository.completeSet(set.id, completedAt)
            workoutId
        }

        app.sendBroadcast(
            Intent(app, RestTimerActionReceiver::class.java)
                .setAction(RestTimerActionReceiver.ACTION_FINISH_WORKOUT)
                .putExtra(RestTimerActionReceiver.EXTRA_WORKOUT_ID, workoutId),
        )
        shadowOf(Looper.getMainLooper()).idle()
        runBlocking {
            withContext(Dispatchers.Default) {
                withTimeout(5_000) { container.workoutRepository.observeWorkout(workoutId).first { it?.isInProgress == false } }
            }
        }
        // "운동 완료"는 운동을 끝낸 뒤에 띄운다. 그때까지 기다린다.
        val finished = runBlocking {
            withContext(Dispatchers.Default) {
                withTimeout(5_000) {
                    var notice: Notification? = null
                    while (notice == null) {
                        notice = shadowOf(manager).getNotification(RestNotifications.FINISHED_ID)
                        if (notice == null) delay(10)
                    }
                    notice
                }
            }
        }

        assertEquals("운동 완료", finished.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertTrue(finished.extras.getCharSequence(Notification.EXTRA_TEXT).toString().endsWith("1세트"))
    }
}
