package io.github.manuelrtsch.sidetrack

import android.app.Application
import io.github.manuelrtsch.sidetrack.auth.LocalAudioPermission
import io.github.manuelrtsch.sidetrack.auth.LocalServiceId
import io.github.manuelrtsch.sidetrack.data.LocalProvider
import io.github.manuelrtsch.sidetrack.data.LocalRuntime
import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import io.github.manuelrtsch.sidetrack.data.SignInKind
import io.github.manuelrtsch.sidetrack.storage.JsonStore
import io.github.manuelrtsch.sidetrack.test.ServiceRuntimeContractTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * The device library is a service like the others: the queue, history, resume point, settings,
 * sign-out and cache rules every runtime keeps are pinned by [ServiceRuntimeContractTest]. What is
 * different is the credential — a platform media grant instead of a stored account — so
 * [seedSignedIn] grants the permission the runtime checks, and nothing is written to a store.
 * Grouping and paging stay in [LocalCatalogTest].
 */
@RunWith(RobolectricTestRunner::class)
class LocalRuntimeTest : ServiceRuntimeContractTest() {
    override val storeKey: String = LocalServiceId.value
    override val service: ServiceId = LocalServiceId
    override val capabilities: ServiceCapabilities = ServiceCapabilities.Device

    override fun runtime(store: JsonStore): ServiceRuntime = LocalRuntime(context)

    /** Signing in to the device library is the grant; there is no session file to seed. */
    override fun seedSignedIn(store: JsonStore) {
        shadowOf(context as Application).grantPermissions(LocalAudioPermission)
    }

    @Test fun `the provider identity and sign-in kind come from the runtime`() {
        val runtime = LocalRuntime(context)
        val provider = LocalProvider(runtime)

        assertEquals(ServiceId.Device, provider.id)
        assertEquals("Local library", provider.displayName)
        assertEquals(ServiceCapabilities.Device, provider.capabilities)
        assertTrue(provider.signInKind is SignInKind.Device)
        assertTrue(provider.createAuth() === runtime.auth)
    }
}
