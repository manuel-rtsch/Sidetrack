package io.github.manuelrtsch.sidetrack

import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.app.SidetrackViewModel
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.data.AuthInput
import io.github.manuelrtsch.sidetrack.data.ServerAddressRuntime
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.github.manuelrtsch.sidetrack.data.SpotifyMediaCatalog
import io.github.manuelrtsch.sidetrack.test.SilentServiceRuntime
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Signing out keeps only the server address for the next form. The username and password are never
 * remembered, and a failed attempt must not replace an address that used to work.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class LastServerUrlTest {
    private val dispatcher = StandardTestDispatcher()
    private val viewModels = mutableListOf<SidetrackViewModel>()
    private val saved = mutableListOf<String>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() {
        viewModels.forEach { it.viewModelScope.cancel() }
        viewModels.clear()
        Dispatchers.resetMain()
    }

    @Test fun `a password sign-in remembers only the server`() = runTest(dispatcher) {
        val vm = viewModel(SilentServiceRuntime())
        // Drain the wiring's first signedIn emission; see AccountSignInPendingTest.
        runCurrent()

        vm.signIn(" https://music.example.org ", "manuel", "hunter2")
        advanceUntilIdle()

        assertEquals(listOf("https://music.example.org"), saved)
    }

    @Test fun `signing out remembers the address of the current session`() = runTest(dispatcher) {
        val vm = viewModel(AddressedRuntime())
        runCurrent()

        vm.signOut()
        advanceUntilIdle()

        assertEquals(listOf("https://music.example.org"), saved)
    }

    @Test fun `a browser sign-in has no server to remember`() = runTest(dispatcher) {
        val vm = viewModel(SilentServiceRuntime())
        runCurrent()

        vm.signIn()
        advanceUntilIdle()

        assertTrue(saved.isEmpty())
    }

    @Test fun `a failed sign-in does not replace the last server`() = runTest(dispatcher) {
        val vm = viewModel(RejectingRuntime())
        runCurrent()

        vm.signIn("https://typo.example.org", "manuel", "hunter2")
        advanceUntilIdle()

        assertTrue(saved.isEmpty())
    }

    private fun viewModel(runtime: SilentServiceRuntime) = SidetrackViewModel(
        SpotifyMediaCatalog(MockSpotifyDataSource),
        session = runtime,
        openBrowser = {},
        saveLastServerUrl = { saved += it },
        simulatePlayback = false
    ).also { viewModels += it }

    private class AddressedRuntime :
        SilentServiceRuntime(),
        ServerAddressRuntime {
        override val serverAddress: String? = "https://music.example.org"
    }

    private class RejectingRuntime : SilentServiceRuntime() {
        override suspend fun signIn(input: AuthInput): Unit =
            throw ServiceException(ServiceFailure.Network, "Could not reach the server")
    }
}
