package io.github.zzunsik.nextset.domain.rule

import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Workout
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** 저장하지 않고 끝난 기록에서 계산하는 홈 숫자(HOME-07~10). 요일 배열은 월요일부터다. */
data class HomeStats(
    val weekStart: LocalDate,
    val count: Int,
    val activeDays: Set<DayOfWeek>,
    val dailyVolumeGrams: List<Long>,
    val latestRecord: HomeRecord?,
) {
    val volumeGrams: Long get() = dailyVolumeGrams.sum()
}

data class HomeRecord(
    val exerciseName: String,
    val recordType: RecordType,
    val value: SetValue,
    val finishedAt: Instant,
)

/** 끝난 기록이 없으면 타일 전체를 숨긴다. 미래 기록과 진행 중 기록은 넣지 않는다. */
fun homeStats(workouts: List<Workout>, now: Instant, zone: ZoneId): HomeStats? {
    val finished = workouts.filter { it.finishedAt?.let { end -> end <= now } == true && it.startedAt <= now }
    if (finished.isEmpty()) return null
    val monday = now.atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val week = finished.filter { it.startedAt >= monday.atStartOfDay(zone).toInstant() }
    val daily = List(7) { day ->
        week.filter { it.startedAt.atZone(zone).dayOfWeek.value == day + 1 }.sumOf { it.stats().volumeGrams }
    }
    val records = recordSetIds(finished)
    val latest = finished.sortedWith(compareByDescending<Workout> { it.finishedAt }.thenByDescending { it.id })
        .firstNotNullOfOrNull { workout ->
            workout.exercises.sortedBy { it.position }.firstNotNullOfOrNull { exercise ->
                if (exercise.sets.none { it.id in records }) null else {
                    bestOf(exercise.recordType, exercise.sets.filter { it.isCompleted }.map { it.value })?.let { value ->
                        HomeRecord(exercise.exercise.nameKo, exercise.recordType, value, requireNotNull(workout.finishedAt))
                    }
                }
            }
        }
    return HomeStats(monday, week.size, week.map { it.startedAt.atZone(zone).dayOfWeek }.toSet(), daily, latest)
}
