package io.github.zzunsik.nextset.domain.model

data class Routine(
    val id: Long,
    val name: String,
    /** 루틴 목록에서의 순서. 0부터 센다. */
    val position: Int,
)

/**
 * 목표(RTN-03). 기록 방식에 쓰지 않는 값은 비운다. 모두 비어 있어도 된다(RTN-04).
 *
 * 목표 횟수는 한 값이다(#153). 저장 형식(DB 열, 백업)은 하한·상한 두 값 그대로 두고 화면에서 적은 값을 둘 다에 넣는다.
 * 예전에 범위로 저장한 값은 [reps]가 하한을 돌려준다.
 */
data class Target(
    val weight: Weight? = null,
    val repsMin: Int? = null,
    val repsMax: Int? = null,
    val durationSeconds: Int? = null,
) {
    /** 목표 횟수 한 값. 하한이 있으면 하한, 없으면 상한이다. 종목 설정 칸, 목록·운동 중 표시, 미리 채우기가 모두 이 값을 쓴다. */
    val reps: Int? get() = repsMin ?: repsMax

    /** 목표 횟수를 한 값으로 맞춘다. 하한과 상한에 같은 값을 넣는다. */
    fun withReps(reps: Int?): Target = copy(repsMin = reps, repsMax = reps)

    companion object {
        val NONE = Target()
    }
}

data class RoutineExercise(
    val id: Long,
    val routineId: Long,
    val exercise: Exercise,
    val position: Int,
    val setCount: Int,
    val target: Target,
)

data class RoutineDetail(
    val routine: Routine,
    val exercises: List<RoutineExercise>,
)
