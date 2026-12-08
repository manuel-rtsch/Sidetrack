# Open work

Only actionable, unfinished work lives here. A settled choice and the route not taken move to
[`decisions.md`](decisions.md); completed implementation logs are left to git history. Each area
names the files it touches, so the item can be picked up without re-deriving the context.

## Field reports: four causes found, the reports still open

**Where:** `app/.../PlaybackDriver.kt`, `core/.../Media3PlaybackEngine.kt`,
`provider-spotify/.../SpotifySession.kt`, `provider-youtubemusic/.../YouTubeMusicCatalog.kt`

Three reports against 0.5.0 described one symptom each, and together they had four causes in the
code: the refusal path rebuilt nothing (so one dead access point skipped the whole queue), every
Media3 error was reported as a refusal (so a dropped connection cost the user their place), a seek
with no player attached threw inside a `viewModelScope` launch (so the app died), and a signed URL
was reused until it 403'd. Each is fixed and pinned by a test; what is still open is whether *these*
reports were those bugs.

- [ ] Ask the next reporter whether a force-stop (or a reboot) lets the same queue play. Yes pins
      the fault to in-process session and player state, which is what the fixes above repair; no
      means the account or the content, which needs the trace instead of a fix.
- [ ] Ask for the two files About now shares. A refusal leaves a line naming the service, the URI,
      whether it was transient and whether the account was entitled, and a crash leaves the build,
      the device and the last 240 log lines. That distinguishes the four causes without a guess.
- [ ] Confirm on a device that a Spotify refusal now reconnects once and then stops with
      "Playback stopped" instead of walking the queue, and that YouTube Music survives a pause long
      enough for its signed URL to expire. Neither has been reproduced against the real services.
- [ ] `notice_playback_needs_premium` is only reachable with a free account, which no dev device
      here has. Read `/me` output from a free account once before trusting the message.

## The published Sidekit is behind the checked-in code

**Where:** `gradle/libs.versions.toml:37`, `settings.gradle.kts:23`, and five `:app` files

`main` at `5275454d` does not compile against the published `sidekit-design` 1.14.0:
`FormField.kt` calls `contentPadding` and `startTypingOnFocus`, `NowPlayingTile.kt` and
`NowPlayingBackdrop.kt` read `LocalActionBarHeight`, and `SidetrackActivity.kt` overrides
`adaptiveActionBar`. None of them exist in the artifact on SidekitPages, and the AAR there is
byte-identical to the cached one, so this is not a stale download. They exist on Sidekit's
`origin/main` (5d3f98f3, 6f76637a), which was never released.

Consequence: `./gradlew testDebugUnitTest` fails at the compile step for anyone who does not have a
sibling Sidekit checkout on that branch, and a release cut from `main` would too. This work was
built and tested with `-PsidetrackLocalSidekit=true` against `Sidekit` `origin/main` at `97ac6c9d`.

- [ ] Cut and publish a Sidekit release with the action-bar height and the text-field parameters,
      then bump `sidekit` in `gradle/libs.versions.toml` and drop this section.
- [ ] Decide whether the reproduction should be recorded: a composite build is the only way the
      gate runs today, and nothing in the repo says so.

## Promo recording chain## Promo recording chain

**Where:** `maestro/flows/`, `maestro/README.md`

- [x] `flows/utility/seed-fixture.yaml` seeds the account-mode fixture additively (playlist,
  seven Next steps, two queued recent tracks, end on Home), so the chain no longer depends on
  leftover state.
- [x] `flows/utility/record-prepare.yaml` runs `seed-fixture.yaml` and no longer pins TOTO's
  *Africa*.
- [x] Promo takes 02–04 fit the 40 s clip: fixed category navigation, restore labels, removed dead
  guards and trimmed detours (02 ≈ 26 s, 03 ≈ 39 s, 04 ≈ 33 s after launch).
- [ ] Re-record `maestro/recordings/01…04` and rebuild `design/promo/4x9`; the flows changed after
  the last capture.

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
  `6nDKrPlXdpomGBgAlO7UdP` → `2x0RZdkZcD8QRI53XT4GI5`) before writing a PR; maintainers may consider
  `alternatives` sufficient.
- [ ] If accepted: expose `canonical_uri` on `librespot_metadata::Track`, carry it through
  `AudioItem`, and in the player try it when `files` is empty, before the availability bail and
  before `alternatives`. Test against a retired id.
- [ ] Do not treat a librespot release as the fix for the UI: rows and dimming come from
  Sidetrack's own parser, so a playback-only patch would leave listings lying.

## Duplication and formatting gates

Both are green again; the history is kept so the next red run knows where to look. The duplication
failure also stood on a stashed HEAD, so it was not a regression from the provider unification,
while `testDebugUnitTest` plus `cpd` passed at `20f76af1` across 1508 tests. `:provider-youtubemusic`'s
coverage gate was the other red one and is fixed: the module had drifted to 79.19 % line / 65.24 %
branch because the search filter and the sign-in page expressions arrived uncovered, not because the
floor moved. `SearchFilterTest` pins both; measured 80.8 % / 65.8 %.

- [x] `cpdCheck` reported 5 groups / 66 lines in `:app` after the sync, one more than the 4 / 48
      recorded before it. The zero-duplication budget in `gradle.properties` is met by every
      provider, so this was the app's own copy and the budget could not absorb it. Cleared by
      extracting `SettingsPage` and `ScreenRows` (in `SettingsPageChrome.kt`) for the
      `AudioQuality`/`Playback`/`Account`/`Settings` scaffold and list preamble, and
      `PlaylistRoute` for the edit/add playlist lookup in `SidetrackLibraryGraph`.
- [x] `spotlessCheck` was red at `5275454d` on four files that `spotlessApply` rewraps:
      `app/.../SidetrackAppearanceScreen.kt`, `app/.../ui/InfoLine.kt`,
      `provider-plex/.../PlexCatalog.kt` and `provider-plex/.../PlexTransportTest.kt` (plus
      `core/.../MusicService.kt`, which drifted since). `spotlessApply` was run once; commit those
      rewraps on their own, apart from a feature.

## Integration-test rough edges

**Where:** `provider-plex/.../PlexIntegrationTest.kt:24`

- [x] `PlexIntegrationTest.kt:24` documents `:provider-plex:test`, which rejects `--tests` with
      `Unknown command-line option`. The form that works is `:provider-plex:testDebugUnitTest`; the
      KDoc now names it.
- [x] Read the result XML, never the exit code. These tests `assumeTrue` themselves away when their
      environment is missing, so a skipped suite prints `BUILD SUCCESSFUL`, and Gradle's cache will
      re-serve an old `<tests>` block after `--stop`. Force it with `--rerun` and confirm
      `skipped="0"` and a fresh `timestamp=` in `build/test-results/testDebugUnitTest/*.xml`. This is
      now written down in `docs/dev/testing.md` next to the integration run command.
