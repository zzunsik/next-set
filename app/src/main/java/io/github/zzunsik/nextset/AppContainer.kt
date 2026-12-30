package io.github.zzunsik.nextset

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import io.github.zzunsik.nextset.data.backup.BackupApp
import io.github.zzunsik.nextset.data.backup.RoomBackupRepository
import io.github.zzunsik.nextset.data.db.NextSetDatabase
import io.github.zzunsik.nextset.data.repository.AssetLicenseRepository
import io.github.zzunsik.nextset.data.repository.RoomExerciseRepository
import io.github.zzunsik.nextset.data.repository.RoomRoutineRepository
import io.github.zzunsik.nextset.data.repository.RoomSettingsRepository
import io.github.zzunsik.nextset.data.repository.RoomWorkoutRepository
import io.github.zzunsik.nextset.data.seed.BuiltinExerciseSeeder
import io.github.zzunsik.nextset.data.update.GitHubReleaseRepository
import io.github.zzunsik.nextset.domain.update.UpdateChecker
import io.github.zzunsik.nextset.domain.repository.BackupRepository
import io.github.zzunsik.nextset.domain.repository.ExerciseRepository
import io.github.zzunsik.nextset.domain.repository.LicenseRepository
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rest.RestTimerEngine
import io.github.zzunsik.nextset.rest.AndroidRestTimerEffects
import io.github.zzunsik.nextset.rest.RestTimerController
import io.github.zzunsik.nextset.domain.rest.SetTimerEngine
import io.github.zzunsik.nextset.rest.AndroidSetTimerEffects
import io.github.zzunsik.nextset.rest.SetTimerCompletion
import io.github.zzunsik.nextset.rest.SetTimerController
import io.github.zzunsik.nextset.rest.NotificationSetActions
import io.github.zzunsik.nextset.domain.rest.NotificationNextSet
import io.github.zzunsik.nextset.domain.rest.RestNotice
import io.github.zzunsik.nextset.domain.rest.WorkoutFinisher
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutReminder
import io.github.zzunsik.nextset.rest.AndroidForgottenWorkoutEffects
import io.github.zzunsik.nextset.rest.ForgottenWorkoutStore
import io.github.zzunsik.nextset.domain.rest.restNotice
import io.github.zzunsik.nextset.rest.RestNotifications
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 앱이 쓰는 객체를 만드는 곳. 의존성 주입 라이브러리 없이 여기서 직접 만들어 넘긴다
 * (docs/architecture.md "의존성 주입"). 화면 상태는 저장소 인터페이스만 받는다.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /**
     * 처음 쓸 때 연다. 첫 화면이 화면 모드를 읽고, API 31 이상에서는 `SystemNightModeSync`도 앱 시작 때 읽는다(#54).
     */
    private val database: NextSetDatabase by lazy { NextSetDatabase.build(appContext) }

    /** 내장 종목은 종목을 처음 읽을 때 반영한다. */
    private val seeder: BuiltinExerciseSeeder by lazy {
        BuiltinExerciseSeeder(database) {
            withContext(Dispatchers.IO) {
                appContext.assets.open(BuiltinExerciseSeeder.ASSET_NAME).bufferedReader().use { it.readText() }
            }
        }
    }

    val exerciseRepository: ExerciseRepository by lazy { RoomExerciseRepository(database, seeder) }
    val routineRepository: RoutineRepository by lazy { RoomRoutineRepository(database) }
    val workoutRepository: WorkoutRepository by lazy { RoomWorkoutRepository(database) }
    val settingsRepository: SettingsRepository by lazy { RoomSettingsRepository(database) }

    private val packageInfo by lazy { appContext.packageManager.getPackageInfo(appContext.packageName, 0) }

    /** 설치된 앱의 versionName. */
    val versionName: String get() = packageInfo.versionName.orEmpty()

    /** 처음 설치한 뒤 업데이트한 적이 없다(WN-02). 첫 설치 시각과 마지막 업데이트 시각이 같으면 그렇다. */
    val isFreshInstall: Boolean get() = packageInfo.firstInstallTime == packageInfo.lastUpdateTime

    /** 백업 파일 내보내기와 가져오기(DATA-03, DATA-04). */
    val backupRepository: BackupRepository by lazy {
        RoomBackupRepository(
            database = database,
            seeder = seeder,
            appVersion = BackupApp(
                versionName = versionName,
                versionCode = PackageInfoCompat.getLongVersionCode(packageInfo),
            ),
        )
    }

    /** 새 버전 확인(UPD-01~UPD-06). 네트워크에 접속하는 곳은 [GitHubReleaseRepository] 하나다(DATA-02). */
    val updateChecker: UpdateChecker by lazy {
        UpdateChecker(settingsRepository, GitHubReleaseRepository(), versionName)
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 앱을 열 때 부른다. 화면 회전으로 끊기지 않도록 앱 범위에서 돈다. 결과는 설정 저장소를 거쳐 홈에 보인다. */
    fun checkForUpdateIfDue() {
        appScope.launch { updateChecker.checkIfDue() }
    }

    /**
     * 휴식 타이머(REST-01~REST-09). 앱에 하나다. 처음 쓸 때 남겨 둔 휴식을 되살리고 신호를 내기 시작한다.
     * 신호는 앱이 살아 있는 동안 도는 범위에서 낸다. 프로세스가 끝나면 함께 끝난다.
     */
    val restTimer: RestTimerController by lazy {
        RestTimerController(
            engine = RestTimerEngine(SystemClock::elapsedRealtime),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            effects = AndroidRestTimerEffects(
                appContext,
                notice = { restNotice.value },
            ),
        )
    }

    /**
     * 휴식 중인 운동의 알림 내용(LOG-22, #171): 휴식을 시작한 세트(끝 알림의 제목)와 다음 세트(다음 세트 줄과 버튼).
     * 화면이 없어도 저장소를 따라가므로 알림 버튼으로 세트를 완료하면 알림이 다음 세트로 바뀐다. 휴식이 없으면 null이다.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val restNotice: StateFlow<RestNotice?> by lazy {
        restTimer.state.map { rest -> rest?.let { it.workoutId to it.setId } }.distinctUntilChanged()
            .flatMapLatest { key ->
                key?.let { (workoutId, setId) -> workoutRepository.observeWorkout(workoutId).map { workout -> workout?.restNotice(setId) } }
                    ?: flowOf(null)
            }
            .stateIn(appScope, SharingStarted.Eagerly, null)
    }

    /** 휴식 중인 운동의 다음 세트(LOG-22). 휴식 중 알림의 다음 세트 줄과 버튼이 쓴다. */
    val restNextSet: StateFlow<NotificationNextSet?> by lazy {
        restNotice.map { it?.next }.stateIn(appScope, SharingStarted.Eagerly, null)
    }

    /** 알림의 '세트 완료', '타이머 시작'(LOG-22), '운동 끝내기'(#171). */
    val notificationSetActions: NotificationSetActions by lazy {
        NotificationSetActions(
            workoutRepository, settingsRepository, restTimer, setTimer,
            finisher = WorkoutFinisher(workoutRepository, routineRepository),
            notices = RestNotifications(appContext),
            forgotten = forgottenWorkouts,
        )
    }

    /** 끝내기를 잊은 운동 알리기(LOG-23, REST-10, #255). 앱이 켜질 때부터 진행 중인 운동을 따라간다. */
    val forgottenWorkouts: ForgottenWorkoutReminder by lazy {
        ForgottenWorkoutReminder(
            workouts = workoutRepository,
            memory = ForgottenWorkoutStore(appContext),
            effects = AndroidForgottenWorkoutEffects(appContext),
            setTimer = setTimer.state,
        )
    }

    /** 알림 버튼처럼 화면 밖에서 시작한 일을 앱 범위에서 돌리고 끝나면 [onDone]을 부른다. */
    fun launchInApp(onDone: () -> Unit, block: suspend () -> Unit) {
        appScope.launch {
            try {
                block()
            } finally {
                onDone()
            }
        }
    }

    /**
     * 시간 종목의 세트 타이머(LOG-18, LOG-19). 앱에 하나다. 상태를 저장하지 않으므로 프로세스가 끝나면 타이머도 없어진다.
     * 0이 되면 세트를 완료하고 휴식 타이머를 시작한다.
     */
    val setTimer: SetTimerController by lazy {
        SetTimerController(
            engine = SetTimerEngine(SystemClock::elapsedRealtime),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            effects = AndroidSetTimerEffects(appContext, appVisible = { restTimer.isAppVisible }),
            complete = { state ->
                setTimerCompletion(state)?.also { done ->
                    notificationSetActions.onSetTimerCompleted(done, appVisible = restTimer.isAppVisible)
                }
            },
        )
    }

    private val setTimerCompletion by lazy { SetTimerCompletion(workoutRepository, settingsRepository, restTimer) }

    /** 오픈소스 라이선스(SET-03). `assets/licenses/`의 파일만 읽는다. */
    val licenseRepository: LicenseRepository by lazy {
        AssetLicenseRepository { fileName ->
            withContext(Dispatchers.IO) {
                appContext.assets.open("licenses/$fileName").bufferedReader().use { it.readText() }
            }
        }
    }
}
