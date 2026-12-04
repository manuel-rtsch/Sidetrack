# Open work

Only actionable, unfinished work lives here. A settled choice and the route not taken move to
[`decisions.md`](decisions.md); completed implementation logs are left to git history. Each area
names the files it touches, so the item can be picked up without re-deriving the context.

## Relicense to GPL-3.0-only for the next release

**Where:** `LICENSE`, `README.md`, `CONTRIBUTING.md`,
`app/src/main/java/io/github/manuelrtsch/sidetrack/Licence.kt`,
`metadata/io.github.manuelrtsch.sidetrack.yml`, `fastlane/metadata/android/en-US/full_description.txt`,
`docs/dev/providers/youtubemusic.md`, `docs/dev/youtubemusic-spike.md`, `docs/todo/decisions.md`,
`app/src/main/res/raw/changelog.txt`, `docs/releases/<version>.md`

InnerTubeX and its `quackjs` dependency are GPL-3.0-only, so an APK that links them must be
GPL-3.0-only as a combined work. MIT is one-way compatible, so the code can be relicensed; the
MIT notices on Sidekit, librespot and the Harlen Postill contribution stay. Use **GPL-3.0-only**,
not `-or-later`: InnerTubeX does not offer a later-version option.

**Version:** default to `0.5.0`. Before the tag, decide whether the polish behind this release
justifies `1.0.0` as the maturity signal. Do not use `1.5.0`: it invents releases that never
existed. The version comes from the tag through `git describe`; a normal PR does not bump it.

- [ ] Replace `LICENSE` with the full GPL-3.0 text. Keep the third-party MIT notices (Sidekit
      fork, librespot, Harlen Postill) in a notices file so the permissive grants are preserved.
- [ ] Update the README badge and Licence section.
- [ ] Update `CONTRIBUTING.md`: contributions are accepted inbound under GPL-3.0-only, still with
      no CLA.
- [ ] Add Sidetrack, InnerTubeX and quackjs as GPL-3.0-only to the in-app `licences` list; keep
      librespot, Sidekit, Jellyfin SDK, AndroidX and Kotlin entries.
- [ ] Set `License:` in the F-Droid recipe and update the licence sentence in the fastlane full
      description.
- [ ] Rewrite the "licence unresolved" wording in the YouTube Music provider note, the spike note,
      and the open/decision entries. Record the decision and the routes not taken (dual builds,
      clean-room client) in `decisions.md`.
- [ ] Remove the stale Sidespot exception in `CONTRIBUTING.md`. The auth path is already an
      independent clean-room implementation (see [`../dev/spotify-auth.md`](../dev/spotify-auth.md));
      keep any attribution and notice that still apply.
- [ ] Confirm About → Licences shows the GPL notice and the source link; interactive GPL notices
      must be visible in the app.
- [ ] Write the release notes with the relicence called out plainly, and add the same entry to
      `app/src/main/res/raw/changelog.txt`. Update the F-Droid recipe's version fields at the same
      time.
- [ ] Verify a clean clone at the release tag contains the complete corresponding source, including
      `native/`, and that no MIT-only wording remains outside third-party notices.
- [ ] Cut the tag per [`../dev/releasing.md`](../dev/releasing.md) once the version decision is made.

## Extract user-facing copy into translation files

**Where:** `app/src/main/res/values/strings.xml`, `UiText.kt`, `:core` display vocabulary, provider
sign-in failures, `UiCopyPolicyTest`. The conventions live in [`copy.md`](../dev/copy.md); the
settled shape is in [`decisions.md`](decisions.md), "Copy lives in resources".

- [x] Infrastructure: `UiText`, resource file, locale pin removed, policy tests, docs.
- [x] Core display vocabulary: `LibraryFilter`, `SearchScope`, `RepeatMode`, `AudioQuality`,
  sleep-timer wording; move the text tests to `:app`. Playlist/collection subtitles move with the
  structured collection metadata chunk.
- [x] Shared chrome: notices, `ServiceMessage`, playback notices, action/row builders, prompt
  bars, status screens.
- [x] Settings and About: Settings, audio quality, appearance, About, licences, changelog and the
  sleep-timer picker.
- [x] Navigation and account: service picker, sign-in, onboarding, keypad, artwork, routes and the
  remaining back labels.
- [x] Library and search: Home, Library, Search, collection, artist, Save to, playlist editors,
  queue, rows and gutters.
- [x] Playback: Now Playing, episode and podcast surfaces, radio, tiles, transport, notification.
- [x] Provider failures: the UI maps typed `ServiceFailure` values to app-owned resources.
  Provider exception messages are diagnostics and are never rendered.
- [x] Validation: no user-facing Kotlin literals left in `:app`, full tests, screenshots, coverage,
  Spotless, CPD.

## Unify the info strings on list rows

**Where:** `app/src/main/java/io/github/manuelrtsch/sidetrack/GutterRows.kt`,
`app/src/main/java/io/github/manuelrtsch/sidetrack/ListRows.kt`,
`app/src/main/java/io/github/manuelrtsch/sidetrack/ArtistScreen.kt`,
`app/src/main/java/io/github/manuelrtsch/sidetrack/SaveToScreen.kt`,
`core/src/main/java/io/github/manuelrtsch/sidetrack/MediaItems.kt` (`playlistSubtitle`),
plus the provider subtitles in `provider-*/src/main/java/**/data/*Catalog.kt` and `*Api.kt`.

The screen-top info line is being unified first (typed `Collection` metadata plus one `InfoLine`
composable). The same information appears one level down, inside list rows, in different orders
and with different completeness, so it is deferred to a second pass: the rows should share the
same formatter and vocabulary as the page header, and a row should not show more than the page it
opens.

- [ ] **Album rows.** `GutterRows.kt:159` renders `"artist · year"` (no track count) while
      `ArtistScreen.kt:174` renders `"year · N tracks"` (no artist) — both inverted against the
      album page's own order.
- [ ] **Playlist rows.** `GutterRows.kt:211` and `SaveToScreen.kt:235` call `playlistSubtitle`
      (`folder · owner · N tracks`), which shows more than the playlist page on providers whose
      page subtitle omits the count. Rows and pages must agree once the page carries typed fields.
- [ ] **Show rows.** `GutterRows.kt:258` shows the publisher alone; the show page adds the episode
      count.
- [ ] **Generic row.** `ListRows.kt:246-296` (`LibraryRow`, used by search results and library
      pages) prints the raw provider subtitle verbatim, the widest exposure of the format drift.
- [ ] **Title-adjacent lines (not list rows).** `NowPlayingScreen.kt:280-293` (artist under the
      track title) and `EpisodeNowPlaying.kt:125-136` (show under the episode title) were deferred
      with the rows rather than the header; fold them in if the same formatter fits, otherwise note
      why the Now Playing title block keeps its own treatment.
- [ ] Keep `LibraryStateRules.libraryItemFor` free of prose parsing. The page-side reverse parse is
      already gone (collections carry typed facts now); the rows still build their own secondary
      strings, so this pass should end with one formatter shared by both levels.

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

## Sleep-timer fade-out

**Where:** `core/playback/SleepTimerRunner.kt`, `SleepTimer.kt`, `PlaybackController.kt`,
`PlaybackEngine.kt`, `Media3PlaybackEngine.kt`, `ExoPlayerMedia3Player.kt`,
`LibrespotPlaybackEngine.kt` and `native/sidetrack-spotify/src/engine.rs`

The timer expires by calling `pause()` (`PlaybackController`'s `onExpire`), so a countdown that
runs out cuts whatever is sounding. The work is a short ramp to silence before that pause, and it
has to build on a real gain stage rather than on `player.volume`: the ReplayGain item above adds the
first per-item gain, and a fade that replaced it would undo the normalization while it ran. A ramp
that multiplies with that gain, and a multiply by one when nothing else sets it, is the shape.

- [ ] **A gain seam on the engine contract.** `PlaybackEngine` has no volume or fade command and
the `Media3Player` interface exposes no `volume`, so an abrupt pause is the only option today.
  librespot is further along: the native engine already holds a `Volume` atomic and emits
  `PlayerEvent::VolumeChanged`. Decide the unit (a 0..1 multiplier is enough) and put the ramp on
  the process-wide controller, not on a screen's scope — the timer outlives the activity.
- [ ] **Ramp, then pause.** Start the fade at the countdown's deadline rather than before it, so
  `SleepTimerState.Countdown.remainingMinutes` keeps measuring listening time and the state model
  does not change. Restore the gain to 1 whenever the timer is cleared, playback is paused, or the
  user restarts playback mid-ramp; a night that begins quietly because a fade was interrupted is
  worse than the abrupt pause. `Finished` keeps its "playback paused" wording.
- [ ] **Test what can be tested.** The ramp arithmetic and the cancel/restore transitions are unit
  tests in `:core`; whether the fade actually reaches silence before the player pauses is a device
  check on the SP-01, for the Media3 and librespot paths separately.
## YouTube Music adapter

**Where:** `provider-youtubemusic/`, [`dev/providers/youtubemusic.md`](../dev/providers/youtubemusic.md)

The adapter is a provider now — `ServiceId.YouTubeMusic`, an anonymous session, four search scopes,
album/artist/playlist pages, both stations and playback through the shared Media3 runtime — but it
is branch-only: InnerTubeX is GPL-3.0-only and Sidetrack is MIT, so the licence answer gates
anything reaching `main`. The remaining work is sliced in the provider note, which is the page to
keep current; this entry only tracks that the slices are open.

- [ ] Slice B's leftovers: the library browse ids belong to Slice C, and artist "All songs" needs the
      artist's own `VLOLAK5uy…` playlist before `supportsArtistSongs` can turn on.
- [ ] Slice C: the web sign-in and its encrypted session record are in; what is left is connecting
      an account from Settings after skipping, cookie expiry, then library sections and the playlist
      writes.
- [ ] Slice D: SABR, PoToken, bounded range and HLS, each live-checked before the transport is
      called done.
- [ ] The licence answer. Decided: relicense the app to GPL-3.0-only, tracked in
      [Relicense to GPL-3.0-only for the next release](#relicense-to-gpl-30-only-for-the-next-release).
      Nothing in Slice B–D changes it.

## Finish the test-suite rebalance

**Where:** `:app` Spotify tests, `SidetrackScreenshotTest`, shared fixtures. The per-test ledger —
what to delete, what to centralise in production code, what is the only channel for an invisible
surface, and what behaviour is missing — is in [`test-audit.md`](test-audit.md).

- [ ] Delete or move the `:app` Spotify tests that duplicate `:provider-spotify` behaviour
  (`SpotifyViewModelEventTest`, `SpotifyFallbackStateTest`, `SpotifyPaginationTest`).
  `SpotifyPersistenceTest` went with the suite split in `600e939`. Keep the view-model-only
  assertions.
- [ ] Cap the screenshot suite: keep one baseline per screen state that semantics tests cannot
  express, drop variants that only re-render a covered state. `2690b68` dropped the About
  baseline; the rest still stand.
- [ ] **The rest of the fixtures.** `MediaKeyFixtures`, `RecordingServiceRuntime` and `Previews`
  are still in `:app`'s test sources, so the playback tests that need them cannot move to `:core`.
  `FakeHttpStream` already moved to `core/src/testFixtures` as `TestAudioStream` (`4039c0b`).
  These have no drawable references, so an Android `testFixtures` source set on `:core` is still
  the right home.
- [ ] **Contract opt-in.** `core`'s `ServiceRuntimeContractTest` is only run by Jellyfin and
  Subsonic; Plex, Device/`Local` and Spotify still need either an opt-in or a note saying why the
  account-scoped contract does not fit them (see `test-audit.md`, later sections).

## Promo recording chain

**Where:** `maestro/flows/`, `maestro/README.md`

- [ ] Add `flows/utility/seed-fixture.yaml` (play N distinct fixture tracks, add two to the queue,
  return Home) so the account-mode recording chain does not depend on leftover state.
- [ ] `flows/utility/record-prepare.yaml` pins TOTO's *Africa*, so it cannot be reused with neutral
  content.
- [ ] Promo takes 02–04 still need the pacing work already applied to 01 (dead guards and long
  scroll hunts) to stay inside the 40 s clip.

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

## Publish Sidekit 1.13.7

**Where:** `gradle/libs.versions.toml` (`sidekit`), Sidekit's `gh-pages` branch

Sidetrack pins Sidekit **1.13.7**, which is tagged in the sibling checkout (`../Sidekit`, tag
`v1.13.7` on `12dd910a`) and published to the local Maven cache only. `Thumbnails.cropTo` is public
from that release, which is what `:core`'s `ArtworkImages` needs; on 1.13.6 it is `internal` and the
module does not compile.

- [ ] Push the `v1.13.7` tag so Sidekit's publish workflow puts the artifacts on GitHub Pages.
      Until it runs, `SidekitPages` cannot answer for 1.13.7 and a clean checkout (CI, another
      machine) fails to resolve it — this machine only builds because `mavenLocal` has the staging.
- [ ] Once the version is on Pages, delete this item: the pin then resolves the way every other
      release does.
