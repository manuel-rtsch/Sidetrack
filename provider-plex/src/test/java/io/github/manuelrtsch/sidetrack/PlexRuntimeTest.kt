package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.auth.PlexAuth
import io.github.manuelrtsch.sidetrack.auth.PlexCredentialStore
import io.github.manuelrtsch.sidetrack.data.PlexProvider
import io.github.manuelrtsch.sidetrack.data.PlexRuntime
import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import io.github.manuelrtsch.sidetrack.data.SignInKind
import io.github.manuelrtsch.sidetrack.storage.JsonStore
import io.github.manuelrtsch.sidetrack.test.MemoryStore
import io.github.manuelrtsch.sidetrack.test.ServiceRuntimeContractTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The Plex runtime over the shared Media3 lifecycle. [ServiceRuntimeContractTest] pins the
 * account-scoped state every runtime keeps; the API mapping is covered by [PlexApiTest] and the
 * PIN flow by [PlexAuthTest]. What is left here is the provider identity.
 */
@RunWith(RobolectricTestRunner::class)
class PlexRuntimeTest : ServiceRuntimeContractTest() {
    override val storeKey: String = "plex"
    override val service: ServiceId = ServiceId.Plex
    override val capabilities: ServiceCapabilities = ServiceCapabilities.Plex

    override fun runtime(store: JsonStore): ServiceRuntime = PlexRuntime(
        context,
        // The client identifier is fixed so a stored session matches the one the test wrote.
        auth = PlexAuth(PlexCredentialStore(store), clientIdentifier = CLIENT_IDENTIFIER)
    )

    override fun storedCredential(): JSONObject = JSONObject()
        .put("server_url", "http://127.0.0.1:1")
        .put("access_token", "token")
        .put("client_identifier", CLIENT_IDENTIFIER)
        .put("user_name", "joe")

    @Test fun `the provider identity and sign-in kind come from the runtime`() {
        val runtime = runtime(MemoryStore()) as PlexRuntime
        val provider = PlexProvider(runtime)

        assertEquals(ServiceId.Plex, provider.id)
        assertEquals("Plex", provider.displayName)
        assertEquals(ServiceCapabilities.Plex, provider.capabilities)
        assertTrue(provider.signInKind is SignInKind.Browser)
        assertTrue(provider.createAuth() === runtime.auth)
    }

    private companion object {
        const val CLIENT_IDENTIFIER = "sidetrack-plex-test"
    }
}
