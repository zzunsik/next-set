package io.github.zzunsik.nextset.rest

import io.github.zzunsik.nextset.domain.rest.SetTimer
import io.github.zzunsik.nextset.domain.rest.SetTimerCue
import io.github.zzunsik.nextset.domain.rest.SetTimerEngine
import io.github.zzunsik.nextset.domain.rest.SetTimerFinished
import io.github.zzunsik.nextset.domain.rest.SetTimerState
import io.github.zzunsik.nextset.domain.rule.setTimerAlertSeconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 세트 타이머가 바깥에 시키는 일. 앱에서는 서비스와 신호이고 테스트는 기록만 한다. */
interface SetTimerEffects {
    /** 타이머를 곧 시작한다. 신호가 나기 전에 부르므로, 앞의 [startService]가 남긴 결과를 여기서 잊는다(#231). */
    fun prepareStart() = Unit

    /** 타이머가 시작됐다. 휴식 타이머의 포그라운드 서비스를 띄운다. 띄우지 못해도 앱 안의 타이머는 돈다. */
    fun startService()

    /**
     * 앱이 화면에 없어도 소리를 낼 수 있을 때까지 기다린다. 앱에서는 서비스가 포그라운드가 될 때까지다(#206).
     * 기다릴 이유가 없으면(앱이 화면에 있음, 서비스를 띄우지 못함) 바로 돌아온다.
     */
    suspend fun awaitReadyToSignal() = Unit

    fun signal(cue: SetTimerCue)

    /** 타이머가 없어졌다(끝, 멈춤, 취소). 나고 있던 짧은 소리를 멈춘다. 끝 신호의 소리는 끝까지 둔다. */
    fun released()
}

/**
 * 앱에 하나 있는 세트 타이머(LOG-18, LOG-19). 상태와 신호 시각은 [SetTimerEngine]이 갖고, 여기서는 바깥 일을 잇는다.
 *
 * 신호는 [scope]에서 낸다. 앱이 화면에 없을 때는 휴식 타이머의 포그라운드 서비스가 프로세스를 살려 둔다.
 * 0이 되면 [complete]가 세트를 완료하고 휴식을 시작한다. 화면이 없어도 같은 길로 완료한다.
 */
class SetTimerController(
    private val engine: SetTimerEngine,
    private val scope: CoroutineScope,
    private val effects: SetTimerEffects,
    private val complete: suspend (SetTimerState) -> SetTimerFinished?,
) : SetTimer {
    override val state: StateFlow<SetTimerState?> = engine.state

    private val finishedEvents = MutableSharedFlow<SetTimerFinished>(extraBufferCapacity = 8)

    override val finished: SharedFlow<SetTimerFinished> = finishedEvents.asSharedFlow()

    /** 사용자가 이 세트 타이머의 알림을 지웠다. 타이머가 없어진 뒤 서비스가 끝 소리를 기다리는 동안에도 남도록 새로 시작할 때만 푼다(#214). */
    @Volatile
    var ongoingDismissed: Boolean = false
        private set

    /** [start]를 부른 시각. 첫 신호가 서비스를 기다리는 시간은 여기서부터 잰다. */
    @Volatile
    private var startedAt = 0L

    /**
     * 시작을 한 번에 하나씩 한다(#231). 화면과 알림 버튼은 서로 다른 스레드에서 온다. 겹치면 앞 시작이 서비스를 거절당한 것이
     * 뒤 시작의 [SetTimerEffects.prepareStart] 다음에 도착해 뒤 타이머의 것으로 보인다.
     */
    private val startLock = Any()

    init {
        scope.launch {
            var previous: SetTimerState? = null
            engine.state.collect { current ->
                if (previous != null && current == null) effects.released()
                previous = current
            }
        }
        scope.launch {
            engine.runCues(
                signal = ::signalWhenReady,
                onFinished = { done -> complete(done)?.let { finishedEvents.emit(it) } },
            )
        }
    }

    /**
     * 5초 이하 세트의 첫 신호는 시작하자마자 난다. 프로세스가 없던 상태에서 알림으로 시작하면 서비스가 뜨기 전이라 Android 17이
     * 그 소리를 묵음으로 만든다(#206). 그래서 서비스를 기다렸다 낸다. 시작한 뒤 [SERVICE_WAIT_MILLIS]까지만 기다리고, 그래도 뜨지 않으면 그냥 낸다.
     * 끝나는 시각과 다음 신호의 시각은 시작할 때 정한 그대로다. 그 시간이 지난 뒤의 신호는 기다리지 않는다.
     */
    private suspend fun signalWhenReady(cue: SetTimerCue) {
        val left = startedAt + SERVICE_WAIT_MILLIS - engine.now()
        if (left > 0) withTimeoutOrNull(left) { effects.awaitReadyToSignal() }
        effects.signal(cue)
    }

    override fun now(): Long = engine.now()

    /** 세트 시간이 알림 시점보다 짧거나 같으면 남은 시간 알림 없이 센다(LOG-19). */
    override fun start(workoutId: Long, setId: Long, seconds: Int, alertSeconds: Int): Unit = synchronized(startLock) {
        ongoingDismissed = false
        startedAt = engine.now()
        // 타이머가 시작되면 신호 스레드가 바로 돌 수 있다. 서비스는 도는 타이머가 없으면 스스로 멈추므로 그 뒤에 띄운다.
        effects.prepareStart()
        engine.start(workoutId, setId, seconds, setTimerAlertSeconds(seconds, alertSeconds))
        effects.startService()
    }

    override fun stop(): SetTimerState? = engine.stop()

    override fun stopForSet(setId: Long) = engine.stopForSet(setId)

    override fun cancel() = engine.cancel()

    fun onOngoingDismissed() {
        ongoingDismissed = true
    }

    /** 서비스가 새로 시작한 타이머의 알림을 올렸다. 알림이 다시 보이므로 앞서 지운 것은 지난 일이다. */
    fun onOngoingShown() {
        ongoingDismissed = false
    }

    private companion object {
        /** 첫 신호가 서비스를 기다리는 가장 긴 시간. 다음 신호(1초 뒤)와 겹치지 않게 그보다 짧다. */
        const val SERVICE_WAIT_MILLIS = 700L
    }
}
