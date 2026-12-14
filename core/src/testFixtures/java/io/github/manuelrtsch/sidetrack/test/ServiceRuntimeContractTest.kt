package io.github.manuelrtsch.sidetrack.test

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.manuelrtsch.sidetrack.AudioQuality
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.MediaType
import io.github.manuelrtsch.sidetrack.ServiceCapabilities
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.data.FilePositionStore
import io.github.manuelrtsch.sidetrack.data.PlaybackSettings
import io.github.manuelrtsch.sidetrack.data.ResumePoint
import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import io.github.manuelrtsch.sidetrack.data.cacheSizeBytes
import io.github.manuelrtsch.sidetrack.data.clearAudioCache
import io.github.manuelrtsch.sidetrack.data.setAudioQuality
import io.github.manuelrtsch.sidetrack.data.setGapless
import io.github.manuelrtsch.sidetrack.data.setNormalization
import io.github.manuelrtsch.sidetrack.storage.JsonStore
import java.io.File
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The account-scoped contract every [ServiceRuntime] must keep, whatever the service.
 *
 * These are the behaviours that used to be asserted once per provider in near-identical copies:
 * a signed-out runtime holds no account state, settings apply immediately, the queue, history and
 * resume point belong to the account and survive a rebuilt runtime, signing out clears all of it,
 * and the audio cache is the account's own. A provider extends this and supplies its factory, so
 * the contract cannot drift between services.
 *
 * Provider-specific behaviour — identity, sign-in kind, server quirks, mapping — stays in the
 * provider's own test class, which is also where the Robolectric runner is declared.
 */
abstract class ServiceRuntimeContractTest {
    protected val context: Context = ApplicationProvider.getApplicationContext()

    /** This account's store key, e.g. `jellyfin`; see [io.github.manuelrtsch.sidetrack.data.StoreNames]. */
    protected abstract val storeKey: String

    protected abstract val service: ServiceId

    protected abstract val capabilities: ServiceCapabilities

    /** A runtime over [store], as a relaunch would build it. */
    protected abstract fun runtime(store: JsonStore): ServiceRuntime

    /**
     * What this runtime's credential store holds once the account is signed in. A runtime whose
     * sign-in leaves no JSON behind — the device library's grant is the platform's, not a file —
     * keeps the empty default and seeds [seedSignedIn] instead.
     */
    protected open fun storedCredential(): JSONObject = JSONObject()

    /**
     * Puts [store] into the state a relaunch after sign-in would read. Overridden where the
     * credential is not a stored document: the device library is signed in while the platform
     * reports the media permission, and nothing is written for it.
     */
    protected open fun seedSignedIn(store: JsonStore) {
        store.write(storedCredential())
    }

    protected fun runtime(): ServiceRuntime = runtime(MemoryStore())

    /**
     * Account files land off the caller's thread (a conflated IO write), so a test that rebuilds
     * the runtime to read one back waits for the file to exist first. The write is an atomic
     * rename, so an existing file is a complete one; the deadline only ever fires on a bug.
     */
    private fun awaitStateFile(name: String) {
        val file = stateFile(name)
        val deadline = System.currentTimeMillis() + 5_000L
        while (!file.exists()) {
            check(System.currentTimeMillis() < deadline) { "$name was never written" }
            Thread.sleep(10L)
        }
    }

    protected fun track(id: String) = Track(
        id = id,
        title = "Track $id",
        artist = "Aurora",
        artistId = "artist-1",
        albumId = "album-1",
        artRes = 0,
        durationMs = 180_000L,
        service = service
    )

    /**
     * Where this runtime keeps [name]. Per-service by default; open because Spotify's queue,
     * history and resume files predate [StoreNames] and keep their unprefixed names so an existing
     * install does not lose them.
     */
    protected open fun stateFile(name: String) =
        File(context.filesDir, "sidetracks-$storeKey-$name.bin")

    @Before
    fun clearState() {
        listOf("queue", "history", "resume").forEach { stateFile(it).delete() }
    }

    @Test
    fun anEmptyCredentialStoreStartsSignedOutWithEmptyAccountState() {
        val runtime = runtime()

        assertFalse(runtime.signedIn.value)
        assertNull(runtime.resumePoint)
        assertNull(runtime.queue.snapshot.current)
        assertTrue(runtime.history.snapshot().isEmpty())
        assertEquals(service, runtime.service)
        assertEquals(capabilities, runtime.capabilities)
        assertEquals(PlaybackSettings(), runtime.settings.value)
    }

    @Test
    fun aStoredCredentialStartsTheRuntimeSignedIn() {
        val store = MemoryStore().also { seedSignedIn(it) }

        assertTrue(runtime(store).signedIn.value)
    }

    @Test
    fun settingsChangesApplyImmediately() {
        val runtime = runtime()
        runtime.setAutoplay(false)
        runtime.setAudioQuality(AudioQuality.Normal)
        runtime.setNormalization(true)
        runtime.setGapless(false)

        assertEquals(
            PlaybackSettings(
                audioQuality = AudioQuality.Normal,
                normalization = true,
                gapless = false,
                autoplay = false
            ),
            runtime.settings.value
        )
    }

    @Test
    fun theQueueSurvivesANewRuntimeForTheSameAccount() {
        runtime().queue.playItem(track("one"))
        awaitStateFile("queue")

        val second = runtime()

        assertEquals("one", second.queue.snapshot.current?.id)
        assertEquals(service, second.queue.snapshot.current?.key?.service)
    }

    @Test
    fun historySurvivesANewRuntimeForTheSameAccount() {
        runtime().history.record(track("one"), playedAtMs = 1_000L)
        awaitStateFile("history")

        assertEquals(listOf("one"), runtime().history.items().map { it.id })
    }

    // Test fixtures are dexed into the app's androidTest APK. Before DEX version 040 (API 30) D8
    // rejects a member name carrying a space, and an apostrophe anywhere, so every test name in
    // this file is a plain camelCase identifier rather than the usual backticked sentence. The
    // comment goes here because it is the one that used to carry punctuation.
    @Test
    fun theResumePointIsReadFromItsOwnAccountFile() {
        FilePositionStore(
            stateFile("resume")
        ).write(ResumePoint(MediaKey(service, MediaType.Track, "one"), 42_000L))

        val runtime = runtime()

        assertEquals(MediaKey(service, MediaType.Track, "one"), runtime.resumePoint?.key)
        assertEquals(42_000L, runtime.resumePoint?.positionMs)
    }

    @Test
    fun signingOutClearsTheSessionAndTheAccountState() {
        val store = MemoryStore().also { seedSignedIn(it) }
        val runtime = runtime(store)
        runtime.queue.playItem(track("one"))
        runtime.history.record(track("one"), playedAtMs = 1_000L)

        runtime.signOut()

        assertFalse(runtime.signedIn.value)
        assertNull(runtime.resumePoint)
        assertNull(runtime.queue.snapshot.current)
        assertTrue(runtime.history.snapshot().isEmpty())
        assertEquals(0, store.read().length())
    }

    @Test
    fun clearingTheAudioCacheRemovesCachedArtwork() = runTest {
        val artwork = File(context.cacheDir, "artwork").apply { mkdirs() }
        File(artwork, "cover").writeBytes(ByteArray(64))

        val runtime = runtime()

        assertTrue(runtime.cacheSizeBytes() >= 64L)
        runtime.clearAudioCache()
        assertEquals(0L, runtime.cacheSizeBytes())
    }
}
