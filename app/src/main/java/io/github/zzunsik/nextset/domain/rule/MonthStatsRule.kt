package io.github.zzunsik.nextset.domain.rule

import io.github.zzunsik.nextset.domain.model.Workout
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/**
 * 기록 목록 위의 이번 달 숫자(HIST-09, docs/DESIGN.md "기록 목록"). 저장하지 않고 끝난 기록에서 계산한다.
 *
 * @property count 이번 달 1일 0시부터 지금까지 시작해 끝낸 운동의 수.
 * @property volumeGrams 그 운동들의 볼륨 합([stats]의 볼륨).
 * @property averageMinutes 운동 시간의 평균(분). 소수점 아래는 버린다. 운동이 없으면 null이다.
 * @property recordCount 그 운동들에서 최고 기록을 세운 종목 블록의 수. 운동 요약의 "최고 기록 n개"를 더한 값이다.
 */
data class MonthStats(
    val month: YearMonth,
    val count: Int,
    val volumeGrams: Long,
    val averageMinutes: Long?,
    val recordCount: Int,
)

/**
 * [workouts]는 끝난 운동 기록 전부다. 최고 기록은 기록 전체로 판정하고([recordSetIds]) 이번 달 운동의 것만 센다.
 * 끝나지 않은 운동과 [now]보다 뒤에 시작하거나 끝난 운동은 넣지 않는다. 달의 경계는 시작 시각으로 가른다.
 */
fun monthStats(workouts: List<Workout>, now: Instant, zone: ZoneId): MonthStats {
    val month = YearMonth.from(now.atZone(zone))
    val monthStart = month.atDay(1).atStartOfDay(zone).toInstant()
    val finished = workouts.filter { it.finishedAt?.let { end -> end <= now } == true && it.startedAt <= now }
    val thisMonth = finished.filter { it.startedAt >= monthStart }
    val stats = thisMonth.map { it.stats() }
    val records = recordSetIds(finished)
    return MonthStats(
        month = month,
        count = thisMonth.size,
        volumeGrams = stats.sumOf { it.volumeGrams },
        averageMinutes = if (stats.isEmpty()) null else stats.sumOf { it.minutes } / stats.size,
        recordCount = thisMonth.sumOf { workout -> workout.exercises.count { exercise -> exercise.sets.any { it.id in records } } },
    )
}
