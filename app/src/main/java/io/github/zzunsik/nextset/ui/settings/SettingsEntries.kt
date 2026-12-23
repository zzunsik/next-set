package io.github.zzunsik.nextset.ui.settings

import io.github.zzunsik.nextset.ui.navigation.navigate
import io.github.zzunsik.nextset.ui.navigation.close
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.repository.LicenseRepository
import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.domain.update.UpdateCheckResult
import io.github.zzunsik.nextset.domain.update.UpdateChecker
import io.github.zzunsik.nextset.ui.update.UpdateDialog
import io.github.zzunsik.nextset.ui.update.rememberReleasePageOpener
import io.github.zzunsik.nextset.ui.update.subjectParticle
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.zzunsik.nextset.ui.navigation.LicenseDetailKey
import io.github.zzunsik.nextset.ui.navigation.LicensesKey
import io.github.zzunsik.nextset.ui.navigation.SettingsKey
import io.github.zzunsik.nextset.ui.rest.rememberNotificationPermissionState
import kotlinx.coroutines.launch

/**
 * 설정과 오픈소스 라이선스 화면을 [backStack]에 잇는다.
 *
 * [onManageExercises]는 종목 고르기를 관리로 연다(#21, `NextSetNavDisplay`가 넘긴다). [onBackup]은 백업 화면(#29, [backupEntries])을 연다.
 * null이면 그 행은 "준비 중이에요."를 보이고 누르는 요소가 아니다.
 * [onNotificationsAllowed]는 설정의 "알림 켜기"로 알림이 켜졌을 때 부른다. 휴식 중이면 알림을 다시 보낸다(#26).
 */
fun EntryProviderScope<NavKey>.settingsEntries(
    backStack: MutableList<NavKey>,
    settingsRepository: SettingsRepository,
    licenseRepository: LicenseRepository,
    onManageExercises: (() -> Unit)? = null,
    onBackup: (() -> Unit)? = null,
    onNotificationsAllowed: () -> Unit = {},
    updateChecker: UpdateChecker? = null,
) {
    entry<SettingsKey> {
        val viewModel = viewModel { SettingsViewModel(settingsRepository, updateChecker) }
        val notifications = rememberNotificationPermissionState(settingsRepository, onNotificationsAllowed)
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        val context = LocalContext.current
        val versionName = remember(context) {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        }
        val uriHandler = LocalUriHandler.current
        val snackbarHostState = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        val sourceCodeUrl = stringResource(R.string.settings_source_code_url)
        val openLinkFailed = stringResource(R.string.settings_open_link_failed)
        var updateDialog by rememberSaveable { mutableStateOf<String?>(null) }
        val openReleasePage = rememberReleasePageOpener()
        val latestMessage = stringResource(R.string.settings_update_latest)
        val failedMessage = stringResource(R.string.settings_update_failed)
        val availableAction = stringResource(R.string.settings_update_available_action)
        val availableTemplate = stringResource(R.string.settings_update_available)
        LaunchedEffect(viewModel) {
            viewModel.updateResult.collect { result ->
                // 새 결과가 오면 보이던 알림 줄을 닫고 바로 보인다. 알림 줄을 보이는 동안 다음 결과를 기다리지 않도록 따로 띄운다.
                snackbarHostState.currentSnackbarData?.dismiss()
                launch {
                    when (result) {
                        is UpdateCheckResult.Available -> {
                            val version = result.version.name
                            val shown = snackbarHostState.showSnackbar(
                                message = String.format(availableTemplate, version, subjectParticle(version)),
                                actionLabel = availableAction,
                            )
                            if (shown == SnackbarResult.ActionPerformed) updateDialog = version
                        }
                        UpdateCheckResult.UpToDate -> snackbarHostState.showSnackbar(latestMessage)
                        UpdateCheckResult.Failed -> snackbarHostState.showSnackbar(failedMessage)
                    }
                }
            }
        }
        SettingsScreen(
            state = state,
            versionName = versionName,
            onDefaultRestChange = viewModel::onDefaultRestChange,
            onThemeModeChange = viewModel::onThemeModeChange,
            onSetTimerAlertChange = viewModel::onSetTimerAlertChange,
            onRestEndSoundChange = viewModel::onRestEndSoundChange,
            onOpenLicenses = { backStack.navigate(SettingsKey, LicensesKey) },
            onOpenSourceCode = {
                // 기기의 브라우저로 연다(ACTION_VIEW). 앱이 직접 접속하지 않는다(DATA-02).
                // 열 앱이 없으면 AndroidUriHandler가 IllegalArgumentException을 던진다.
                try {
                    uriHandler.openUri(sourceCodeUrl)
                } catch (_: IllegalArgumentException) {
                    scope.launch { snackbarHostState.showSnackbar(openLinkFailed) }
                }
            },
            onManageExercises = onManageExercises,
            onBackup = onBackup,
            snackbarHostState = snackbarHostState,
            notificationsOff = notifications.showSettingsRow,
            onEnableNotifications = notifications::enableFromSettings,
            onUpdateCheckEnabledChange = viewModel::onUpdateCheckEnabledChange,
            onCheckUpdate = if (viewModel.canCheckUpdate) viewModel::onCheckUpdate else null,
        )
        updateDialog?.let { version ->
            UpdateDialog(
                version = version,
                onOpen = {
                    updateDialog = null
                    if (!openReleasePage(version)) scope.launch { snackbarHostState.showSnackbar(openLinkFailed) }
                },
                onDismiss = { updateDialog = null },
            )
        }
    }
    entry<LicensesKey> {
        val viewModel = viewModel { LicensesViewModel(licenseRepository) }
        val notices by viewModel.notices.collectAsStateWithLifecycle()
        LicensesScreen(
            notices = notices,
            onOpen = { backStack.navigate(LicensesKey, LicenseDetailKey(it.id)) },
            onBack = { backStack.close(LicensesKey) },
        )
    }
    entry<LicenseDetailKey> { key ->
        val viewModel = viewModel { LicenseDetailViewModel(licenseRepository, key.id) }
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        LicenseDetailScreen(state = state, onBack = { backStack.close(key) })
    }
}
