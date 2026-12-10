package io.github.manuelrtsch.sidetrack

import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.app.SidetrackViewModel
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.data.AuthInput
import io.github.manuelrtsch.sidetrack.data.SpotifyMediaCatalog
import io.github.manuelrtsch.sidetrack.test.SilentServiceRuntime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Sign-in pending is a projection of the task registry, not a flag a controller sets and forgets.
 *
 * The flag this replaced was written on every sign-in press and read by nothing, so the form stayed
 * on screen while a browser attempt was still waiting. These tests drive the controller through the
 * view model, because the key it registers is what the screen reads.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class AccountSignInPendingTest {
    private val dispatcher = StandardTestDispatcher()
    private val viewModels = mutableListOf<SidetrackViewModel>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() {
        viewModels.forEach { it.viewModelScope.cancel() }
        viewModels.clear()
        Dispatchers.resetMain()
    }

    /** A press registers the job, so the screen can say "Waiting for the browser…" instead of idle. */
    @Test fun `pending while the service is still signing in`() = runTest(dispatcher) {
        val runtime = GatedRuntime()
        val vm = viewModel(runtime)
        // Drain the wiring's first signedIn emission; see [viewModel].
        runCurrent()

        vm.signIn()
        runCurrent()

        assertTrue(vm.state.value.account.authPending)

        runtime.release()
        advanceUntilIdle()

        assertFalse("a settled attempt clears the state", vm.state.value.account.authPending)
        assertTrue(vm.state.value.signedIn)
    }

    /**
     * A second press restarts the job without dropping its key. That is the recovery path for a
     * loopback listener whose browser tab was closed: the press has to stay pending, not flicker
     * back to idle while the newer attempt is already running.
     */
    @Test fun `a second press keeps the state pending`() = runTest(dispatcher) {
        val runtime = GatedRuntime()
        val vm = viewModel(runtime)
        // Drain the wiring's first signedIn emission; see [viewModel].
        runCurrent()

        vm.signIn()
        runCurrent()
        vm.signIn()
        runCurrent()

        assertTrue(vm.state.value.account.authPending)
        runtime.release()
        advanceUntilIdle()

        assertFalse(vm.state.value.account.authPending)
        assertEquals(2, runtime.attempts.size)
    }

    /**
     * The wiring clears the account on the runtime's first `signedIn` emission, which is how a
     * sign-out arriving from outside the app resets the queue and the pages. In production that
     * emission is long past before anyone can press Sign in, so each test drains it first; its
     * `cancelAll` would otherwise swallow the press the test is about to make.
     */
    private fun viewModel(runtime: SilentServiceRuntime) = SidetrackViewModel(
        SpotifyMediaCatalog(MockSpotifyDataSource),
        session = runtime,
        openBrowser = {},
        simulatePlayback = false
    ).also { viewModels += it }

    /** Signs in only when the test lets it, so the pending window can be observed. */
    private class GatedRuntime : SilentServiceRuntime() {
        private val gate = CompletableDeferred<Unit>()
        val attempts = mutableListOf<AuthInput>()

        fun release() = gate.complete(Unit)

        override suspend fun signIn(input: AuthInput) {
            attempts += input
            gate.await()
        }
    }
}
