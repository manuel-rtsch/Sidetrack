# Open work

Only actionable, unfinished work lives here. A settled choice and the route not taken move to
[`decisions.md`](decisions.md); completed implementation logs are left to git history. Each area
names the files it touches, so the item can be picked up without re-deriving the context.

## Finish the test-suite rebalance

**Where:** `:app` Spotify tests, `SidetrackScreenshotTest`, shared fixtures. The per-test ledger —
what to delete, what to centralise in production code, what is the only channel for an invisible
surface, and what behaviour is missing — is in [`test-audit.md`](test-audit.md).

- [ ] Delete or move the `:app` Spotify tests that duplicate `:provider-spotify` behaviour
  (`SpotifyViewModelEventTest`, `SpotifyFallbackStateTest`). `SpotifyPaginationTest` went with
  `95a2d7b8`; `SpotifyPersistenceTest` went with the suite split in `600e939`. Keep the
  view-model-only assertions.
- [ ] Cap the screenshot suite: keep one baseline per screen state that semantics tests cannot
  express, drop variants that only re-render a covered state. `2690b68` dropped the About
  baseline; the rest still stand.

The fixture moves and the contract opt-in are done: `MediaKeyFixtures`, `RecordingServiceRuntime`
and `TestAudioStream` live in `core/src/testFixtures`, and the account-scoped
`ServiceRuntimeContractTest` is inherited by all five providers (Spotify, Jellyfin, Plex,
Subsonic, Local).

## Spotify playback resilience

**Where:** `provider-spotify/.../data/SpotifyStallRecovery.kt`, `SpotifySession.kt`,
`playback/SpotifyAudioSink.kt`, `core/.../playback/PlaybackController.kt`.

- [ ] Full session reconnect on repeated failures (partially done: stall recovery now retries once).
- [ ] Audio focus ducking/resume for notifications and calls (partially present: `AudioFocus`
  handles `LOSS` and `LOSS_TRANSIENT` by pausing; there is no duck-and-restore path).
- [ ] Report playback progress/scrobbles to Spotify. The `PlaybackReporter` machinery exists and
  Plex and Jellyfin wire their own reporters; Spotify has none.
- [ ] Playlist creation and writes while degraded (intentionally absent).

## The library claims rate limiting when there is no network at all

**Where:** `provider-spotify/.../data/SpotifyWebApi.kt` (the 429 → `SpotifyFailure.RateLimited`
mapping), `app/.../ServiceMessage.kt` (the notice copy), the notice lifecycle in
`SidetrackViewModel`, and `NativeSpotifyGateway.kt`'s `networkAvailable()` pre-checks.

Observed on the sidephone emulator (6 Dec): the guest had lost its route entirely (Wi-Fi dormant,
no default gateway, `Network is unreachable` from the native session), yet the library screen read
"rate limited". The genuine 429s from `api.spotify.com` — real, from the Web API fallback, while
the route was still flapping — put the notice up, and it stayed on screen after connectivity died
completely, so the app named the wrong failure for the state the phone was actually in.

- [ ] Decide which failure a notice should report when the two interleave: check connectivity
      before surfacing `RateLimited`, and prefer `Network` when the next request cannot even
      leave the device.
- [ ] Make a stale rate-limit notice yield: refresh or dismiss it on connectivity change, or on the
      following request failing with `Network`, instead of letting it sit until the next successful
      load.

## The Licences page shows no focus indicator

**Where:** `app/.../settings/LicencesScreen.kt` (the licence boxes carry `focusable` and take
focus on entry, as every list screen does).

The page's boxes are focus stops, but unlike every other list screen the focused box paints no
focus indicator, so on the Sidephone there is no way to see where the cursor sits.

- [ ] Give the boxes the app's standard focus treatment, matching whatever the other list screens
      use for their focused row.

## PlaybackController repeats its session rollback three times

**Where:** `core/.../playback/PlaybackController.kt` — `start()`'s catch block, `resume()`'s catch
block and `resume()`'s `!started` path.

All three are the same five statements: clear the playing flag, clear the expectation, abandon
audio focus, deactivate from the registry, publish. Extract one private helper (e.g.
`revertToIdle()`) and call it from all three sites.

A missed rollback leg here means held audio focus or a registry pointing at a silent owner —
exactly the "phantom active session" class of bug `resume()`'s own KDoc describes ("an engine that
cannot deliver audio has not earned the session or the focus request"). One teardown sequence, one
place to keep correct, instead of three copies a future fourth call site can diverge from.
`PlaybackRefusalTest` and the controller tests in `app/src/test` already exercise the failure paths.

- [ ] Extract the shared rollback into one helper and point the three sites at it.

## Upstream librespot: follow a retired Spotify entry to its canonical URI

**Where:** upstream `librespot-metadata` (`track.rs`, `audio/item.rs`) and `librespot-playback`
(`player.rs`); evidence gathered from `native/sidetrack-spotify/src/catalog.rs`

Sidetrack no longer needs this — `312cafa` reads `canonical_uri` in its own catalogue and plays the
replacement — but librespot itself still cannot. `optional string canonical_uri = 36` is declared in
`protocol/proto/metadata.proto` and referenced nowhere else in the tree (API crate included), while
`PlayerTrackLoader::find_available_alternative` decides: availability error → give up; files → play;
`alternatives` → try them; otherwise log "Track should be available, but no alternatives found". A
retired record with an empty `alternative` list therefore never plays even though Spotify names the
live release, and a restriction that matches the account catalogue (e.g. `premium` with an empty
allow-list) bails at the availability check before any replacement is considered — which is exactly
the case a relink exists to solve.

The app-side refusal is what made this visible: these records carry an empty `file` list, a
`STREAMING` restriction whose allow/catalogue lists are empty, and usually `alternatives=1`, so
librespot's own fallback would likely have played them. Only the UI's "any restriction means
unplayable" rule stood in the way. Upstreaming would still help other clients and the
no-`alternative` records.

- [ ] Open an issue with the log evidence (`1KXDbhj8PUnHnBbPHDZdBV` → `2ZoO0uLQRp2WhTlyIH8PJf`,
      `6nDKrPlXdpomGBgAlO7UdP` → `2x0RZdkZcD8QRI53XT4GI5`) before writing a PR; maintainers may
      consider `alternatives` sufficient.
- [ ] If accepted: expose `canonical_uri` on `librespot_metadata::Track`, carry it through
      `AudioItem`, and in the player try it when `files` is empty, before the availability bail and
      before `alternatives`. Test against a retired id.
- [ ] Do not treat a librespot release as the fix for the UI: rows and dimming come from Sidetrack's
      own parser, so a playback-only patch would leave listings lying.