package io.github.zzunsik.nextset.domain.rest

import io.github.zzunsik.nextset.domain.model.Workout

/** 알림에 적는 세트 하나의 이름. "벤치 프레스 2/5세트". [setNumber]는 1부터 센다. */
data class NotificationSetLabel(val exerciseName: String, val setNumber: Int, val setCount: Int)

/**
 * 휴식 알림에 적을 내용(#171). 화면이 아니라 저장소에서 읽은 운동으로 만든다.
 *
 * @property completed 방금 끝낸 세트, 곧 휴식을 시작한 세트. 지워졌으면 null이다.
 * @property next 다음 세트(LOG-06, LOG-22). 남은 세트가 없으면 null이다.
 * @property nextIsNewExercise 다음 세트가 [completed]와 다른 종목이다. 알림에 "다음 종목"으로 적는다.
 */
data class RestNotice(
    val workoutId: Long,
    val completed: NotificationSetLabel?,
    val next: NotificationNextSet?,
    val nextIsNewExercise: Boolean,
)

/** [completedSetId]로 시작한 휴식의 알림 내용. 운동이 끝났으면 null이다. */
fun Workout.restNotice(completedSetId: Long): RestNotice? {
    if (!isInProgress) return null
    val exercise = exercises.firstOrNull { item -> item.sets.any { it.id == completedSetId } }
    val completed = exercise?.let { item ->
        val sets = item.sets.sortedBy { it.position }
        NotificationSetLabel(item.exercise.nameKo, sets.indexOfFirst { it.id == completedSetId } + 1, sets.size)
    }
    val next = notificationNextSet()
    val nextExerciseId = next?.let { n -> exercises.firstOrNull { item -> item.sets.any { it.id == n.setId } }?.id }
    return RestNotice(
        workoutId = id,
        completed = completed,
        next = next,
        nextIsNewExercise = exercise != null && nextExerciseId != null && nextExerciseId != exercise.id,
    )
}
