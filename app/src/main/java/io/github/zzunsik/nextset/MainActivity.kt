package io.github.zzunsik.nextset

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.zzunsik.nextset.rest.RestTimerService
import io.github.zzunsik.nextset.ui.navigation.ExternalOpen
import io.github.zzunsik.nextset.ui.navigation.NextSetNavDisplay
import io.github.zzunsik.nextset.ui.settings.AppThemeViewModel
import io.github.zzunsik.nextset.ui.theme.DarkColors
import io.github.zzunsik.nextset.ui.theme.LightColors
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import io.github.zzunsik.nextset.ui.theme.isDark
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val container: AppContainer
        get() = (application as NextSetApplication).container

    private val appThemeViewModel: AppThemeViewModel by viewModels {
        viewModelFactory { initializer { AppThemeViewModel(container.settingsRepository) } }
    }

    /** 알림이 열어 달라고 한 화면(#171). 화면 이동이 처리하면 비운다. */
    private val externalOpen = MutableStateFlow<ExternalOpen?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 앱이 화면에 있으면 소리가 나지 않을 때도 음량 버튼이 타이머 소리의 음량(미디어)을 바꾼다(#214).
        volumeControlStream = AudioManager.STREAM_MUSIC
        // 앱을 열 때 새 버전을 확인한다(UPD-01). 화면을 다시 만들 때(회전 등)는 다시 부르지 않는다.
        if (savedInstanceState == null) {
            container.checkForUpdateIfDue()
            externalOpen.value = externalOpenOf(intent)
        }
        setContent {
            val themeMode by appThemeViewModel.themeMode.collectAsStateWithLifecycle()
            val open by externalOpen.collectAsStateWithLifecycle()
            // 저장한 화면 모드를 읽기 전에는 그리지 않는다. 그동안은 창 바탕(시스템 설정을 따르는 XML 테마)이 보인다.
            val mode = themeMode ?: return@setContent
            ApplySystemBars(dark = mode.isDark())
            NextSetTheme(themeMode = mode) {
                NextSetNavDisplay(
                    settingsRepository = container.settingsRepository,
                    licenseRepository = container.licenseRepository,
                    exerciseRepository = container.exerciseRepository,
                    workoutRepository = container.workoutRepository,
                    routineRepository = container.routineRepository,
                    backupRepository = container.backupRepository,
                    restTimer = container.restTimer,
                    setTimer = container.setTimer,
                    forgotten = container.forgottenWorkouts,
                    installedVersionName = container.versionName,
                    isFreshInstall = container.isFreshInstall,
                    updateChecker = container.updateChecker,
                    externalOpen = open,
                    onExternalOpenHandled = { externalOpen.value = null },
                )
            }
        }
    }

    /** 앱이 떠 있을 때 알림을 누르면 이 액티비티로 돌아온다(`FLAG_ACTIVITY_SINGLE_TOP`). 열어 달라는 화면을 넘긴다. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        externalOpenOf(intent)?.let { externalOpen.value = it }
    }

    /**
     * 앱이 보이면 휴식 타이머가 끝 알림을 지우고, 프로세스가 죽었다 살아났으면 서비스를 다시 띄운다(docs/rest-timer.md "되살리는 방법").
     * 앱이 보이는 동안이라 포그라운드 서비스를 시작할 수 있다.
     */
    override fun onStart() {
        super.onStart()
        container.restTimer.onAppVisible(serviceRunning = RestTimerService.running)
        container.launchInApp(onDone = {}) { container.forgottenWorkouts.onAppVisible() }
    }

    override fun onStop() {
        container.restTimer.onAppHidden()
        container.forgottenWorkouts.onAppHidden()
        super.onStop()
    }

    /**
     * 시스템 바 아이콘 색과 창 바탕을 앱의 화면 모드에 맞춘다(SET-02, NF-04).
     *
     * `enableEdgeToEdge()`의 기본값은 시스템 설정을 보고 아이콘 색을 정하므로, 시스템이 어두운데 앱을 밝게 고르면
     * 밝은 바탕 위에 밝은 아이콘이 그려진다. 여기서 앱의 모드로 다시 부른다.
     * 내비게이션 바의 바탕은 Android 8~9의 버튼 내비게이션에서만 보이고 `bg` 색으로 둔다. Android 10부터는 투명하고
     * 시스템이 대비를 맞춘다(`SystemBarStyle.auto`). 창 바탕도 `bg`로 바꿔 화면 전환 사이에 시스템 쪽 색이 비치지 않게 한다.
     */
    @Composable
    private fun ApplySystemBars(dark: Boolean) {
        DisposableEffect(dark) {
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                navigationBarStyle = SystemBarStyle.auto(LightColors.bg.toArgb(), DarkColors.bg.toArgb()) { dark },
            )
            window.setBackgroundDrawable((if (dark) DarkColors else LightColors).bg.toArgb().toDrawable())
            onDispose {}
        }
    }

    companion object {
        /** 알림에서 그 운동의 요약을 연다(#171 E "운동 완료"). */
        const val ACTION_OPEN_SUMMARY = "io.github.zzunsik.nextset.OPEN_SUMMARY"

        /** 알림에서 그 운동의 운동 중 화면을 열고 끝내기 물음을 이어 간다(#171 E, 루틴과 달라진 운동). */
        const val ACTION_FINISH_WORKOUT = "io.github.zzunsik.nextset.FINISH_WORKOUT"

        /** 알림에서 그 운동의 운동 중 화면을 열고 운동 시간을 고른다(#255). */
        const val ACTION_CHOOSE_FINISH_TIME = "io.github.zzunsik.nextset.CHOOSE_FINISH_TIME"
        const val EXTRA_WORKOUT_ID = "workout_id"
        private const val NO_ID = -1L

        /** 인텐트가 열어 달라는 화면. 알림에서 온 인텐트가 아니면 null이다. */
        fun externalOpenOf(intent: Intent?): ExternalOpen? {
            val workoutId = intent?.getLongExtra(EXTRA_WORKOUT_ID, NO_ID)?.takeIf { it != NO_ID } ?: return null
            return when (intent.action) {
                ACTION_OPEN_SUMMARY -> ExternalOpen.Summary(workoutId)
                ACTION_FINISH_WORKOUT -> ExternalOpen.FinishWorkout(workoutId)
                ACTION_CHOOSE_FINISH_TIME -> ExternalOpen.ChooseFinishTime(workoutId)
                else -> null
            }
        }

        fun summaryIntent(context: Context, workoutId: Long): PendingIntent = openIntent(context, ACTION_OPEN_SUMMARY, workoutId, REQUEST_SUMMARY)

        fun finishWorkoutIntent(context: Context, workoutId: Long): PendingIntent =
            openIntent(context, ACTION_FINISH_WORKOUT, workoutId, REQUEST_FINISH)

        fun chooseFinishTimeIntent(context: Context, workoutId: Long): PendingIntent =
            openIntent(context, ACTION_CHOOSE_FINISH_TIME, workoutId, REQUEST_CHOOSE_FINISH_TIME)

        /**
         * 알림을 누르면 이 액티비티를 연다. 이미 떠 있으면 새로 만들지 않고 [onNewIntent]로 받는다(`CLEAR_TOP`, `SINGLE_TOP`).
         * 내용을 바꿀 수 없다(`FLAG_IMMUTABLE`).
         */
        private fun openIntent(context: Context, action: String, workoutId: Long, requestCode: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .setAction(action)
                .putExtra(EXTRA_WORKOUT_ID, workoutId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        private const val REQUEST_SUMMARY = 10
        private const val REQUEST_FINISH = 11
        private const val REQUEST_CHOOSE_FINISH_TIME = 12
    }
}
