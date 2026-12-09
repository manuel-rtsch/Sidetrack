# Open work

Only actionable, unfinished work lives here. A settled choice and the route not taken move to
[`decisions.md`](decisions.md); completed implementation logs are left to git history. Each area
names the files it touches, so the item can be picked up without re-deriving the context.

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

## Spotify playback resilience

**Where:** `provider-spotify/.../data/SpotifyStallRecovery.kt`, `SpotifySession.kt`,
`playback/SpotifyAudioSink.kt`, `playback/SpotifyAudioTrack.kt`,
`core/.../playback/PlaybackController.kt`.

The split is deliberate: a short drought must be survived by the buffer, and only a pipeline that
is really gone may spend an attempt. The sink's `AudioTrack` holds 1.5 s of PCM while a track still
starts after 250 ms, its playing stall budget (6 s) is longer than that cushion, and the recovery
budget stops playback visibly instead of walking the queue.

- [ ] Know about a dead access point before the audio runs dry. librespot shuts the session down on
a missed keep-alive and never reconnects it itself ("TODO: Optionally reconnect" in
`core/src/session.rs`); a session-disconnect signal would let the reconnect start while the
cushion is still playing, which is the only way a short AP outage costs no audio at all. Needs the
native bridge to forward it and a device check.
- [ ] Audio focus ducking/resume for notifications and calls (partially present in PlaybackController).
- [ ] Report playback progress/scrobbles to Spotify (currently none).
- [ ] Playlist creation and writes while degraded (intentionally absent).
