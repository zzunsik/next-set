package io.github.zzunsik.nextset.ui.home

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.ui.ViewModelJobs
import io.github.zzunsik.nextset.ui.exercise.MainDispatcherRule
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 홈의 새 기능 카드(WN-01, WN-02). 카드를 본 버전을 설정 저장소에 남긴다. */
@RunWith(RobolectricTestRunner::class)
class HomeWhatsNewTest {
    @get:Rule
    val main = MainDispatcherRule()

    private lateinit var db: TestDb
    private val store = ViewModelStore()
    private val viewModelJobs = ViewModelJobs()
    private var created = 0

    @Before
    fun setUp() = runBlocking { db = TestDb().seed(); Unit }

    @After
    fun tearDown() {
        viewModelJobs.clearAndAwait(store)
        db.close()
    }

    private fun viewModel(installed: String? = "0.2.0", fresh: Boolean = false): HomeViewModel {
        val factory = viewModelFactory {
            initializer {
                HomeViewModel(
                    db.workouts, db.routines, db.settings, "새 루틴",
                    clock = { at(600) }, zone = ZoneOffset.UTC, installedVersionName = installed, isFreshInstall = fresh,
                )
            }
        }
        return viewModelJobs.track(ViewModelProvider.create(store, factory)["vm-${created++}", HomeViewModel::class])
    }

    private fun <T> await(flow: Flow<T>, predicate: (T) -> Boolean): T = runBlocking {
        withContext(Dispatchers.Default) { withTimeout(5_000) { flow.first(predicate) } }
    }

    private fun HomeViewModel.awaitState(predicate: (HomeUiState) -> Boolean) = await(uiState) { !it.loading && predicate(it) }

    private fun seen(): String? = await(db.settings.observeSettings()) { true }.whatsNewSeenVersion

    @Test
    fun anUpdatedAppShowsTheCard() {
        assertEquals("0.2.0", viewModel().awaitState { it.whatsNew != null }.whatsNew)
    }

    @Test
    fun closingTheCardKeepsItClosed() {
        val vm = viewModel()
        vm.awaitState { it.whatsNew == "0.2.0" }

        vm.dismissWhatsNew()
        vm.awaitState { it.whatsNew == null }

        assertEquals("0.2.0", await(db.settings.observeSettings()) { it.whatsNewSeenVersion != null }.whatsNewSeenVersion)
        assertNull(viewModel().awaitState { true }.whatsNew)
    }

    @Test
    fun updatingFromTheClosedVersionShowsTheNextCard() {
        val old = viewModel()
        old.awaitState { it.whatsNew == "0.2.0" }
        old.dismissWhatsNew()
        await(db.settings.observeSettings()) { it.whatsNewSeenVersion == "0.2.0" }

        val updated = viewModel(installed = "0.2.1")
        assertEquals("0.2.1", updated.awaitState { true }.whatsNew)

        updated.dismissWhatsNew()
        updated.awaitState { it.whatsNew == null }
        assertEquals("0.2.1", await(db.settings.observeSettings()) { it.whatsNewSeenVersion != "0.2.0" }.whatsNewSeenVersion)
    }

    @Test
    fun aFreshInstallShowsNoCardAndRecordsTheVersion() {
        assertNull(viewModel(fresh = true).awaitState { true }.whatsNew)
        assertEquals("0.2.0", await(db.settings.observeSettings()) { it.whatsNewSeenVersion != null }.whatsNewSeenVersion)
    }

    @Test
    fun withoutAnInstalledVersionTheCardIsOff() {
        assertNull(viewModel(installed = null).awaitState { true }.whatsNew)
        assertNull(seen())
    }
}
