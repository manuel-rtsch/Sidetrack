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
      and the open/decision entries, including the "branch only" sentences that call the module
      unreachable from `main` (`provider-capabilities.md`, `decisions.md`, the `settings.gradle.kts`
      and `build.gradle.kts` comments). Record the decision and the routes not taken (dual builds,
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

## Finish the copy audit: families, naming and wording drift

**Where:** `app/src/main/res/values/strings.xml`, `docs/dev/copy.md`,
`app/src/main/java/io/github/manuelrtsch/sidetrack/QueueController.kt`, every composable that builds
a `contentDescription`. The duplicate families (tile overlines, `Notes`, the literal
`notice_collection_*` pair, `collection_load_failed_*`, `*_not_available`, and the second
`Now Playing` heading) were folded away already, and the weakly parameterised families were
settled in [`decisions.md`](decisions.md) (refusals and retry footers stay whole sentences);
what is left is key naming and wording.

Settled alongside the duplicates, so nothing here re-litigates it: **"Now Playing"** is the proper
noun for the destination and for anything naming it (option label, `onClickLabel`, settings
heading, tile overline), and an overline is uppercased where it is drawn, never in the resource
(see [`copy.md`](../dev/copy.md)). `status_fetching` was the last dead key and is gone.

### Key naming

- [ ] Either apply the `a11y_` prefix `copy.md` prescribes to the ~40 keys that are only ever a
      `contentDescription` (`action_clear_queue`, `now_playing_like`, `action_remove_from_queue`,
      `tile_state_failed`, …), or drop the rule from `copy.md`. Today there are zero `a11y_` keys and
      only three `_for` keys, so the documentation and the file disagree. The long spoken sentences
      are the hardest copy to find for exactly this reason.

### Wording drift

- [ ] Decide the article rule for the queue and apply it to the descriptions, not only the labels.
      Drawn labels drop it (`Add to queue`, `Remove from queue`, `Open queue`, `Restore queue`), the
      descriptions do not agree with each other: `Add %1$s to queue` and `Remove %1$s from queue`
      drop it, `Restore %1$s to the queue` keeps it.
- [ ] One word for an unavailable thing. `filter_not_available` says "Not available",
      `service_unavailable` says "Unavailable", `notice_not_on_account` says "Not available on this
      account". Pick one and let the sentence carry the scope.
- [ ] `seek_buffering` ("Buffering…") and `seek_buffering_state` ("Buffering") are one state in two
      spellings; keep the ellipsis only where the drawn label needs it and derive the spoken one.
- [ ] `filter_off` is "off" and `toggle_off` is "Off": the same word in two cases, on two surfaces
      that both read as a state (a filter row and a settings row). Pick one case.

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

Slices A and B and the library half of Slice C are on `main` and built into the app:
`ServiceId.YouTubeMusic`, four search scopes, album/artist/playlist pages with the paging cursors,
both stations, playback through the shared Media3 runtime, and the web sign-in whose cookie opens
the account's liked songs, saved albums, playlists and library artists. What is left is sliced in
the provider note, which is the page to keep current; this entry only tracks that the slices are
open.

- [ ] Slice B's leftovers: artist "All songs" needs the artist's own `VLOLAK5uy…` playlist before
      `supportsArtistSongs` can turn on.
- [ ] Slice C: connect or replace an account from Settings after skipping *No account*, then decide
      what a cookie YouTube later refuses does to the stored session. Followed artists wait on
      deciding whether the one "Artists" row means the library's songs' artists or
      `FEmusic_liked_artists`.
- [ ] Slice C writes: `MediaLibraryWriter` + `PlaylistTransport` (like/unlike, create, add, remove,
      rename, delete). The runtime has no writer, so `Save to` is offered nowhere and every
      capability reports `PlaylistActions.None`.
- [ ] Slice D: SABR, PoToken, bounded range and HLS, each live-checked before the transport is
      called done.
- [ ] The licence answer. Decided: relicense the app to GPL-3.0-only, tracked in
      [Relicense to GPL-3.0-only for the next release](#relicense-to-gpl-30-only-for-the-next-release).
      `LICENSE` is still MIT while the module ships in the app, so that entry gates the next
      release; nothing in Slice B–D changes it.
- [ ] Correct the "branch only" wording this work left behind: `dev/providers/youtubemusic.md`,
      `dev/provider-capabilities.md`, `decisions.md`, `dev/youtubemusic-spike.md` and the comment on
      the `:provider-youtubemusic` dependency all still say the module is unreachable from `main`.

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
