package io.github.zzunsik.nextset.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.zzunsik.nextset.domain.model.Exercise
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.repository.ExerciseRepository
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rule.ExerciseBest
import io.github.zzunsik.nextset.domain.rule.ExerciseHistorySet
import io.github.zzunsik.nextset.domain.rule.exerciseHistory
import io.github.zzunsik.nextset.domain.rule.trendValue
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** 종목별 기록 목록의 한 줄(docs/DESIGN.md "종목별 기록"). */
data class ExerciseHistoryRowUi(
    val workoutId: Long,
    val date: LocalDate,
    val routineName: String?,
    val sets: List<ExerciseHistorySet>,
    val hasRecord: Boolean,
)

/** 그래프의 점 하나. [value]는 그래프에 그릴 값(무게는 그램, 횟수, 초)이다. */
data class TrendPointUi(val date: LocalDate, val value: Int)

/** 최고 기록 면. */
data class ExerciseRecordUi(val value: SetValue, val date: LocalDate, val routineName: String?)

data class ExerciseHistoryUiState(
    val loading: Boolean = true,
    /** 보여 줄 종목. 종목이 지워져 기록에도 없으면 null이다. */
    val exercise: Exercise? = null,
    val recordType: RecordType = RecordType.WEIGHT_REPS,
    val record: ExerciseRecordUi? = null,
    val trend: List<TrendPointUi> = emptyList(),
    val rows: List<ExerciseHistoryRowUi> = emptyList(),
    val today: LocalDate = LocalDate.MIN,
)

/**
 * 종목별 기록(HIST-10~HIST-13). 끝난 운동 전부에서 [exerciseId]의 기록을 모은다. 따로 저장한 것이 없다.
 * 종목은 숨기지 않은 종목 목록에서 찾고, 없으면(지워서 숨긴 종목) 기록에 남은 종목으로 보인다.
 */
class ExerciseHistoryViewModel(
    exerciseRepository: ExerciseRepository,
    workoutRepository: WorkoutRepository,
    private val exerciseId: String,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val today: () -> LocalDate = { LocalDate.now(zone) },
) : ViewModel() {
    val uiState: StateFlow<ExerciseHistoryUiState> = combine(
        exerciseRepository.observeExercises(),
        workoutRepository.observeFinishedWorkouts(),
    ) { exercises, workouts ->
        val exercise = exercises.firstOrNull { it.id == exerciseId }
            ?: workouts.asSequence().flatMap { it.exercises }.map { it.exercise }.firstOrNull { it.id == exerciseId }
            ?: return@combine ExerciseHistoryUiState(loading = false)
        val history = exerciseHistory(exerciseId, exercise.recordType, workouts)
        ExerciseHistoryUiState(
            loading = false,
            exercise = exercise,
            recordType = exercise.recordType,
            record = history.record?.toRecordUi(),
            trend = history.trend.mapNotNull { best ->
                trendValue(exercise.recordType, best.value)?.let { TrendPointUi(best.startedAt.atZone(zone).toLocalDate(), it) }
            },
            rows = history.entries.map { entry ->
                ExerciseHistoryRowUi(entry.workoutId, entry.startedAt.atZone(zone).toLocalDate(), entry.routineName, entry.sets, entry.hasRecord)
            },
            today = today(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExerciseHistoryUiState())

    private fun ExerciseBest.toRecordUi() = ExerciseRecordUi(value, startedAt.atZone(zone).toLocalDate(), routineName)
}
