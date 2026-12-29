package io.github.zzunsik.nextset.domain.rest

import io.github.zzunsik.nextset.domain.rule.pendingSetTimerCues
import io.github.zzunsik.nextset.domain.rule.setTimerCueAt
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * 시간 종목의 세트 타이머(LOG-18, LOG-19). 앱에 하나다. 휴식 타이머와 같은 단조 시계를 쓴다.
 * 상태는 저장하지 않는다. 세는 도중 앱이 꺼지면 타이머는 없어지고 세트는 미완료로 남는다(#114).
 */
interface SetTimer {
    /** 세고 있지 않으면 null이다. */
    val state: StateFlow<SetTimerState?>

    /** 0이 되어 완료한 세트. 운동 중 화면이 받아 최고 기록을 알린다(LOG-14). */
    val finished: Flow<SetTimerFinished>

    fun now(): Long

    /** [seconds]초부터 거꾸로 센다. 다른 세트를 세고 있었으면 그 타이머는 버린다. [alertSeconds]는 설정의 알림 시점이다. */
    fun start(workoutId: Long, setId: Long, seconds: Int, alertSeconds: Int)

    /** 도중에 멈춘다. 멈춘 타이머의 상태를 돌려주고, 세고 있지 않았으면 null이다. */
    fun stop(): SetTimerState?

    /** [setId]를 세고 있으면 신호 없이 버린다. 세트를 지우거나 완료를 바꿀 때 부른다. */
    fun stopForSet(setId: Long)

    /** 신호 없이 버린다. 운동을 끝내거나 버렸을 때 부른다. */
    fun cancel()
}

/**
 * 세트 타이머 하나. [endsAt]은 끝나는 시각, [totalMillis]는 세트 시간이다.
 * [alertSeconds]가 null이면 남은 시간 알림을 내지 않는다. [finished]는 끝 신호를 낸 뒤 세트를 완료하는 동안이다.
 */
data class SetTimerState(
    val workoutId: Long,
    val setId: Long,
    val endsAt: Long,
    val totalMillis: Long,
    val alertSeconds: Int?,
    val finished: Boolean = false,
) {
    fun remainingMillis(now: Long): Long = if (finished) 0 else (endsAt - now).coerceAtLeast(0)

    val totalSeconds: Int get() = (totalMillis / 1000).toInt()
}

/** 세트 타이머가 0이 되어 세트를 완료한 결과. */
data class SetTimerFinished(
    val workoutId: Long,
    val setId: Long,
    val exerciseName: String,
    val isNewRecord: Boolean,
    /** 거짓이면 운동의 마지막 세트라 휴식을 시작하지 않았다. */
    val restStarted: Boolean = true,
)

/** 세트 타이머의 신호(LOG-19). 남은 시간 알림, 5초 전부터 1초마다, 끝나는 순간이다. */
enum class SetTimerCue { ALERT, COUNTDOWN, END }

/**
 * 세트 타이머의 상태와 신호 시각. 안드로이드와 무관하다. 신호 시각은 [RestTimerEngine]처럼 끝나는 시각을 기준으로 매번 다시 계산한다.
 *
 * @param now 단조 시계(밀리초). 테스트는 가짜 시계를 넘긴다.
 */
class SetTimerEngine(private val now: () -> Long) {
    private val mutableState = MutableStateFlow<SetTimerState?>(null)
    val state: StateFlow<SetTimerState?> = mutableState.asStateFlow()

    fun now(): Long = now.invoke()

    fun start(workoutId: Long, setId: Long, seconds: Int, alertSeconds: Int?) {
        val total = seconds.coerceAtLeast(0) * 1000L
        mutableState.value = SetTimerState(workoutId, setId, now() + total, total, alertSeconds)
    }

    /** 끝 신호를 내기 전이면 멈추고 그 상태를 돌려준다. */
    fun stop(): SetTimerState? {
        var stopped: SetTimerState? = null
        mutableState.update { current ->
            if (current != null && !current.finished) {
                stopped = current
                null
            } else {
                current
            }
        }
        return stopped
    }

    fun stopForSet(setId: Long) {
        mutableState.update { if (it?.setId == setId && !it.finished) null else it }
    }

    fun cancel() {
        mutableState.update { if (it?.finished == true) it else null }
    }

    /**
     * 세는 동안 신호를 낸다. 끝나는 순간에는 끝 신호를 내고 [onFinished]를 부른 뒤 타이머를 지운다.
     * [onFinished]가 세트를 완료하고 휴식을 시작한다. 취소될 때까지 돈다.
     *
     * 신호 시점은 세트 시간으로 정한다. 지금 남은 시간으로 정하면 시작이 조금만 늦어도 3초 세트의 첫 신호(3초)가 빠진다.
     * 늦게 깨어나 다음 신호의 시각도 지났으면 앞의 신호는 버린다. 밀린 신호를 한꺼번에 내지 않으려는 것이다(#192).
     */
    suspend fun runCues(signal: suspend (SetTimerCue) -> Unit, onFinished: suspend (SetTimerState) -> Unit) {
        state.map { it?.let(::Timing) }.distinctUntilChanged().collectLatest { timing ->
            if (timing == null) return@collectLatest
            if (timing.finished) {
                mutableState.update { if (it != null && Timing(it) == timing) null else it }
                return@collectLatest
            }
            val cues = pendingSetTimerCues(timing.totalMillis, timing.alertSeconds)
            for ((index, seconds) in cues.withIndex()) {
                val wait = timing.endsAt - seconds * 1000L - now()
                if (wait > 0) delay(wait)
                if (seconds > 0) {
                    val missed = timing.endsAt - now() <= cues[index + 1] * 1000L
                    if (!missed) signal(setTimerCueAt(seconds))
                    continue
                }
                var finished: SetTimerState? = null
                mutableState.update { current ->
                    if (current != null && Timing(current) == timing) current.copy(finished = true).also { finished = it } else current
                }
                // 상태가 바뀌어 이 블록이 취소되므로 끝 신호와 세트 완료는 취소와 상관없이 끝까지 한다.
                finished?.let { done ->
                    withContext(NonCancellable) {
                        signal(SetTimerCue.END)
                        onFinished(done)
                    }
                }
            }
        }
    }

    private data class Timing(
        val workoutId: Long,
        val setId: Long,
        val endsAt: Long,
        val totalMillis: Long,
        val alertSeconds: Int?,
        val finished: Boolean,
    ) {
        constructor(state: SetTimerState) :
            this(state.workoutId, state.setId, state.endsAt, state.totalMillis, state.alertSeconds, state.finished)
    }
}
