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

/** 홈의 새 버전 안내(UPD-04, UPD-05). 마지막 확인 결과를 저장한 설정에서 만든다. */
@RunWith(RobolectricTestRunner::class)
class HomeUpdateNoticeTest {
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

    private fun viewModel(installed: String? = "0.1.0"): HomeViewModel {
        val factory = viewModelFactory {
            initializer {
                HomeViewModel(
                    db.workouts, db.routines, db.settings, "새 루틴",
                    clock = { at(600) }, zone = ZoneOffset.UTC, installedVersionName = installed,
                )
            }
        }
        return viewModelJobs.track(ViewModelProvider.create(store, factory)["vm-${created++}", HomeViewModel::class])
    }

    private fun <T> await(flow: Flow<T>, predicate: (T) -> Boolean): T = runBlocking {
        withContext(Dispatchers.Default) { withTimeout(5_000) { flow.first(predicate) } }
    }

    private fun HomeViewModel.awaitState(predicate: (HomeUiState) -> Boolean) = await(uiState) { !it.loading && predicate(it) }

    private fun record(latest: String) = runBlocking { db.settings.recordUpdateCheck(at(0), latest) }

    @Test
    fun noNoticeBeforeAnyCheck() {
        assertNull(viewModel().awaitState { true }.update)
    }

    @Test
    fun showsANewerStableRelease() {
        record("0.2.0")
        assertEquals("0.2.0", viewModel().awaitState { it.update != null }.update)
    }

    @Test
    fun noNoticeForTheInstalledOrAnOlderVersion() {
        record("0.1.0")
        assertNull(viewModel().awaitState { true }.update)
        assertNull(viewModel(installed = "0.3.0").awaitState { true }.update)
    }

    @Test
    fun skippingHidesTheNoticeUntilANewerVersion() {
        record("0.2.0")
        val vm = viewModel()
        vm.awaitState { it.update == "0.2.0" }

        vm.skipUpdate("0.2.0")
        vm.awaitState { it.update == null }

        record("0.3.0")
        assertEquals("0.3.0", vm.awaitState { it.update != null }.update)
    }

    @Test
    fun withoutAnInstalledVersionTheNoticeIsOff() {
        record("9.0.0")
        assertNull(viewModel(installed = null).awaitState { true }.update)
    }
}
