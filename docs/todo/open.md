# Open work

Only actionable, unfinished work lives here. A settled choice and the route not taken move to
[`decisions.md`](decisions.md); completed implementation logs are left to git history. Each area
names the files it touches, so the item can be picked up without re-deriving the context.

## Per-track loudness and gapless handoff for the device library

**Where:** `playback/ExoPlayerMedia3Player.kt`, `Media3ServiceRuntime`, `LocalCatalog`, `:core`
playback

Deferred whole, and deliberately: each half is a player change with an audible verification on the
phone, not a flag flip. `ServiceCapabilities.Device` keeps both flags off, so Settings keeps hiding
the two rows (`SettingsScreen` gates them on the capability) and nothing promises what the engine
cannot do; [`provider-capabilities.md`](../dev/provider-capabilities.md) already states both gaps
under "Not supported".

- [ ] **Gapless.** `ExoPlayerMedia3Player.prepare` loads one item at a time (`setMediaItem` +
  `prepare`), so ExoPlayer has no next item to hand over to and `setPauseAtEndOfMediaItems(false)`
  alone would change nothing. The work is a two-item player queue — the current track plus the
  upcoming one — and a handoff at the transition that leaves position, queue origin, history and
  episode progress meaning what they mean today. Then `supportsGapless` turns on for Device, and
  the seam is checked by ear on the SP-01: whether two files join cleanly is a property of their
  encoder delay and padding, not of this code.
- [ ] **ReplayGain.** No tag reader and no `AudioProcessor` in the render chain:
  `ExoPlayer.Builder` builds the default renderers factory, and `setNormalization` only persists the
  preference. Needs the gain read from the local file before the item is prepared (ID3 `TXXX`
  REPLAYGAIN_* frames, and the equivalent comments in FLAC and Ogg) and an `AudioProcessor` that
  applies it per item without a reload; the reader and the gain arithmetic are unit-testable, the
  audible result is a device check. Then `supportsNormalization` turns on for Device. The
  Spotify/librespot path already has its own loudness handling, so nothing here reaches it.

## Finish the test-suite rebalance

**Where:** `:app` Spotify tests, `SidetrackScreenshotTest`, shared fixtures

- [ ] Delete or move the `:app` Spotify tests that duplicate `:provider-spotify` behaviour
  (`SpotifyViewModelEventTest`, `SpotifyFallbackStateTest`, `SpotifyPersistenceTest`,
  `SpotifyPaginationTest`). Keep the view-model-only assertions; re-measure afterwards.
- [ ] Cap the screenshot suite: keep one baseline per screen state that semantics tests cannot
  express, drop variants that only re-render a covered state.
- [ ] **The rest of the fixtures.** `MediaKeyFixtures`, `FakeHttpStream`,
  `RecordingServiceRuntime` and `Previews` are still in `:app`'s test sources, so the playback
  tests that need them cannot move to `:core`. These have no drawable references, so an Android
  `testFixtures` source set on `:core` is still the right home.
- [ ] Re-baseline the coverage floors once after the deletions, then raise them again. Do not lower
  a floor to absorb duplicate tests.

## Promo recording chain

**Where:** `maestro/flows/`, `maestro/README.md`

- [ ] Add `flows/utility/seed-fixture.yaml` (play N distinct fixture tracks, add two to the queue,
  return Home) so the account-mode recording chain does not depend on leftover state.
- [ ] `flows/utility/record-prepare.yaml` pins TOTO's *Africa*, so it cannot be reused with neutral
  content.
- [ ] Promo takes 02–04 still need the pacing work already applied to 01 (dead guards and long
  scroll hunts) to stay inside the 40 s clip.

## Code duplication

**Where:** the whole repo, measured by `./gradlew cpdCheck`

PMD CPD runs over the Kotlin and Rust sources at 80 tokens with `--ignore-identifiers
--ignore-literals`, so every hit is a structural clone rather than two functions that happen to
share a shape. `./gradlew cpd` writes the full blocks to `build/reports/cpd/`; `cpdCheck` fails
when the total passes `sidetrack.cpd.maxDuplicateLines` in `gradle.properties` (0 today). Lower that
number in the same commit that lands the item below, or the budget will not stop the next one.

- [ ] **The packs ↔ `MockSpotifyDataSource.kt`** — 595 tokens in four blocks, and the reason they
  are still there is that they cannot be shared yet: the packs live in `app/src/demo` and the mock
  in `app/src/test`, and no source set sees both (`src/test` compiles for `debug`, where the demo
  sources are not on the classpath, and the demo content must stay unreferenceable from `main`).
  The mock is the fictional pack with different durations, so the fix is to delete it, not to
  reformat it. That needs the mock's users — 23 test classes — to run as demo-variant unit tests,
  or a fixtures source set that carries the fictional catalogue and its cover drawables into both.
  Both are the test-fixture move in the rebalance above; do not rewrite the mock's lists in the
  meantime.
