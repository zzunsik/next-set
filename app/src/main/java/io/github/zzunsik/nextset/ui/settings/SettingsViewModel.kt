package io.github.zzunsik.nextset.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.zzunsik.nextset.domain.model.RestEndSound
import io.github.zzunsik.nextset.domain.model.Settings
import io.github.zzunsik.nextset.domain.model.ThemeMode
import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.domain.rule.SetTimerAlert
import io.github.zzunsik.nextset.domain.update.UpdateCheckResult
import io.github.zzunsik.nextset.domain.update.UpdateChecker
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 설정 화면에 보일 값. */
data class SettingsUiState(
    val defaultRestSeconds: Int,
    val themeMode: ThemeMode,
    /** 세트 타이머의 남은 시간 알림 시점(SET-04). 0은 끄기다. */
    val setTimerAlertSeconds: Int = SetTimerAlert.DEFAULT_SECONDS,
    /** 휴식 끝 소리(SET-05). */
    val restEndSound: RestEndSound = RestEndSound.FOLLOW_RINGER,
    /** 앱을 열 때 새 버전을 확인한다(UPD-02). */
    val updateCheckEnabled: Boolean = true,
    /** "새 버전 확인"을 눌러 확인하는 중이다. */
    val checkingUpdate: Boolean = false,
)

/**
 * 설정 화면의 상태(SET-01, SET-02, SET-04, SET-05, UPD-02). 고른 값은 바로 저장하고, 저장한 값이 다시 상태로 돌아온다.
 *
 * @param updateChecker "새 버전 확인"에 쓴다. 없으면 새 버전 행을 보이지 않는다.
 */
class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val updateChecker: UpdateChecker? = null,
) : ViewModel() {
    private val checking = MutableStateFlow(false)
    private val updateResults = Channel<UpdateCheckResult>(Channel.BUFFERED)

    /** 설정에서 직접 확인한 결과. 화면이 알림 줄로 보인다. */
    val updateResult: Flow<UpdateCheckResult> = updateResults.receiveAsFlow()

    /** 새 버전 행을 보인다. */
    val canCheckUpdate: Boolean get() = updateChecker != null

    /** 저장소에서 값을 읽기 전에는 null이다. */
    val uiState: StateFlow<SettingsUiState?> = combine(settingsRepository.observeSettings(), checking) { settings, checking ->
        SettingsUiState(
            defaultRestSeconds = settings.defaultRestSeconds,
            themeMode = settings.themeMode,
            setTimerAlertSeconds = settings.setTimerAlertSeconds,
            restEndSound = settings.restEndSound,
            updateCheckEnabled = settings.updateCheckEnabled,
            checkingUpdate = checking,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    /** 고를 수 있는 값이 아니면 무시한다. 화면은 고를 수 있는 값만 보인다. */
    fun onDefaultRestChange(seconds: Int) {
        if (!Settings.isValidDefaultRest(seconds)) return
        viewModelScope.launch { settingsRepository.setDefaultRestSeconds(seconds) }
    }

    fun onThemeModeChange(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun onSetTimerAlertChange(seconds: Int) {
        if (!SetTimerAlert.isValid(seconds)) return
        viewModelScope.launch { settingsRepository.setSetTimerAlertSeconds(seconds) }
    }

    fun onRestEndSoundChange(sound: RestEndSound) {
        viewModelScope.launch { settingsRepository.setRestEndSound(sound) }
    }

    fun onUpdateCheckEnabledChange(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setUpdateCheckEnabled(enabled) }
    }

    /** "새 버전 확인". 확인하는 동안 다시 누르면 무시한다(UPD-02). */
    fun onCheckUpdate() {
        val checker = updateChecker ?: return
        if (!checking.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try {
                updateResults.send(checker.checkNow())
            } finally {
                checking.value = false
            }
        }
    }

    private companion object {
        /** 화면 회전처럼 잠깐 구독이 끊길 때는 저장소 구독을 유지한다. */
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
