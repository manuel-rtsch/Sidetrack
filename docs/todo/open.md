# Open work

Only actionable, unfinished work lives here. A settled choice and the route not taken move to
[`decisions.md`](decisions.md); completed implementation logs are left to git history. Each area
names the files it touches, so the item can be picked up without re-deriving the context.

## Relicense to GPL-3.0-only for the next release

**Where:** `LICENSE`, `README.md`, `CONTRIBUTING.md`,
`app/src/main/java/io/github/manuelrtsch/sidetrack/Licence.kt`,
`metadata/io.github.manuelrtsch.sidetrack.yml`, `fastlane/metadata/android/en-US/full_description.txt`,
`docs/dev/providers/youtubemusic.md`, `docs/todo/decisions.md`,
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
- [ ] Rewrite the "licence unresolved" wording in the YouTube Music provider note and the
      open/decision entries, including the "branch only" sentences that call the module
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

## Per-track loudness and gapless handoff for the device library

**Where:** `playback/ExoPlayerMedia3Player.kt`, `Media3PlaybackEngine.kt`,
`ReplayGainAudioProcessor.kt`, `ReplayGain.kt`, `Media3ServiceRuntime`, `LocalRuntime`,
`LocalReplayGainReader`, `ReplayGainTags`, `MediaModels.kt`

Both halves are implemented and `ServiceCapabilities.Device` now turns both flags on, so the two
Settings rows appear. The reader, the gain arithmetic and the engine's transition handling are
unit-tested; what remains is the audible check on the SP-01, which cannot be done from the build.

- [x] **Gapless.** `ExoPlayerMedia3Player` now holds a two-item queue: the current source plus the
  queue's next head, appended after every start and after every queue edit. At ExoPlayer's
  automatic transition the player reports the previous item as ended, so the queue, history and
  episode progress advance through the same path as an ordinary end; the start that follows is
  answered by the player instead of preparing the next item again. A preload carries the URI it
  belongs behind, so a start that wins a race cannot inherit the old queue's next track.
  Repeat-track and the last item deliberately have no preview. The seam itself is not adapted:
  whether two files join cleanly is a property of their encoder delay and padding.
- [x] **ReplayGain.** `ReplayGainTags` reads ID3v2 `TXXX` frames and the Vorbis comments in FLAC and
  Ogg (Vorbis or Opus); `LocalRuntime` reads the tag through the content resolver before preparing
  the source, and `ReplayGainAudioProcessor` applies the track gain (album gain as fallback) in the
  Media3 chain. A missing or unreadable tag plays at unity. The preference takes effect from the
  next item, not by reloading the track already sounding. The Spotify/librespot path is untouched.

- [ ] **Device check.** Play a quiet/loud pair from the device library with normalization on and
  hear the level come together; then play two tracks that a gapless encoder made to join and hear
  the seam. Toggling either row should take effect on the next track. Install as `Sidetrack-dev`,
  not over the main app.

## Sleep-timer fade-out

**Where:** `core/playback/SleepFade.kt`, `PlaybackController.kt`, `PlaybackEngine.kt`,
`Media3PlaybackEngine.kt`, `ExoPlayerMedia3Player.kt`, `LibrespotPlaybackEngine.kt`,
`provider-spotify/.../NativeSpotifyGateway.kt`, `bridge/NativeBridge.kt` and
`native/sidetrack-spotify/src/{engine,lib}.rs`

Both engines take a 0..1 output multiplier separate from the item's gain stage, so the sleep fade
multiplies with ReplayGain instead of replacing it. The ramp is implemented and unit-tested; the
audible result on each path remains a device check.

- [x] **A gain seam on the engine contract.** `PlaybackEngine.setVolume(multiplier)` defaults to a
  no-op. Media3 forwards it to `ExoPlayer.volume`, which is applied at the sink. librespot forwards
  it through the gateway to the native `Volume` atomic; because its getter squares the stored
  fraction, the setter stores `sqrt(multiplier)` so both engines fade on the same linear curve.
  The ramp lives on `PlaybackController`, whose scope outlives the activity.
- [x] **Ramp, then pause.** `SleepFade` starts at the countdown deadline, steps its curve every
  50 ms for fifteen seconds, holds silence for one more, and only then does the controller pause.
  The curve is linear in decibels, with a short quadratic ease-in so it does not begin at its full
  rate: an amplitude curve spends its first half only a few dB down and then vanishes, which is why
  a raised cosine reads as a five-second fade however long it is. It stops at −40 dB and lands from
  there to zero over its last 2%, because a fade is over where the ear stops following it: ramping
  the whole way to −60 dB spent seconds of silence with the ramp still, silently, running. The hold
  keeps the pause itself inaudible. `Countdown.remainingMinutes` keeps measuring listening time and `Finished` keeps
  its wording. A clear, an explicit pause, a stalled drain, or a resume cancels the ramp and
  restores unity before anything else happens; a start after the ramp also restores it, so an
  interrupted fade cannot leave the next night quiet. A track that advances during the ramp lets
  the ramp finish and pauses, rather than mistaking the queue's own hand-off for a user decision.
- [x] **A tail for the end-of-track mode.** The same ramp, timed by the item instead of by a
  deadline: once fifteen seconds or less are left, `PlaybackController` fades over exactly the time
  remaining, with no hold, and never pauses itself. The item's own end stays the pause point, so
  the end event still parks the queue instead of advancing it. A seek re-arms the tail at the new
  position; a user pause during it restores unity and does not re-arm, because the pause is a
  decision to keep hearing that item. Once the queue ends, `pauseAtQueueEnd()` pauses without
  restoring unity, so the last buffer cannot come back loud.
- [x] **Test what can be tested.** `SleepFadeTest` covers the curve's floor and clamping, its even
  decibel steps and eased start, the default duration and hold, the explicit duration that skips the
  hold, the completion callback and cancellation; the controller tests cover fade-then-pause,
  clearing, pausing or advancing mid-ramp, the resume that restores unity, the end-of-track tail and
  a short tail that fades over the time left. The gateway
  and engine forwarding have their own tests.
- [ ] **Device check.** On the SP-01, let a five-minute timer expire on a Media3 service and on
  Spotify, and confirm each ramp reaches silence before the pause, with no click at either end.
  Then arm **End of track** and confirm the last fifteen seconds fade into the boundary. Check that
  clearing the timer mid-ramp brings the volume back immediately, and that pausing during the
  end-of-track tail brings the level back and does not fade again on resume. Install as
  `Sidetrack-dev`, not over the main app.

## YouTube Music adapter

**Where:** `provider-youtubemusic/`, [`dev/providers/youtubemusic.md`](../dev/providers/youtubemusic.md)

Slices A, B and C are on `main` and built into the app: `ServiceId.YouTubeMusic`, four search
scopes, album/artist/playlist pages with the paging cursors, an artist's shortlist and its
`VLOLAK5uy…` catalogue, both stations, playback through the shared Media3 runtime, the web sign-in
whose cookie opens the account's liked songs, saved albums, playlists and library artists, the route
that connects that account to a session started without one, and the writes that account unlocks
(likes, playlist create/add/remove/rename/delete). The Artists row was the last open question there
and is settled: it means the artists of the library's songs, not the subscriptions, so Follow stays
off ([`decisions.md`](decisions.md#youtube-musics-library-is-the-accounts-own-lists)). What is left
is one playback path; the provider note is the page to keep current.

- [ ] Slice D: SABR. The shape is decided — a loopback proxy rather than a `DataSource`, because
      SABR is a sequential millisecond-indexed flow and Media3 asks a byte offset it can only answer
      from bytes already read. What is left is the code and an audible check on the SP-01, on a
      track that extraction actually resolves as SABR. PoToken is decided the other way: not
      adopted, until the live suite reports an extraction that failed for a token reason. Shipping
      the adapter at all still waits on the
      [relicence](#relicense-to-gpl-30-only-for-the-next-release), which is its own entry.

## Promo recording chain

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
