# Open work

Only actionable, unfinished work lives here. A settled choice and the route not taken move to
[`decisions.md`](decisions.md); completed implementation logs are left to git history. Each area
names the files it touches, so the item can be picked up without re-deriving the context.

## Field reports: six causes found, the reports still open

**Where:** `app/.../PlaybackDriver.kt`, `app/.../Transport.kt`, `core/.../Media3PlaybackEngine.kt`,
`provider-spotify/.../SpotifySession.kt`, `provider-youtubemusic/.../YouTubeMusicCatalog.kt`

Three reports against 0.5.0 named three symptoms — a track "Skipped — this track isn't available",
a Home pill reading "Couldn't play" above a screen stuck on "Buffering…", and a crash on skipping
ahead — and together they had six causes in the code: the refusal path rebuilt nothing (so one dead
access point walked the whole queue), every Media3 error was reported as a refusal (so a dropped
connection cost the user their place), a seek with no player attached threw inside a
`viewModelScope` launch (so the app died), a signed URL was reused until it 403'd, a refused *start*
was final (so pressing play ended on "Couldn't play" with nothing left to try), and entering
buffering handed the only watchdog away (so a fetch that never arrived had no bound and no message).
All six are fixed and pinned by a test, and the pill now shows the failure's own message, so a
screenshot names its cause. What is still open is whether *these* reports were those bugs.

- [ ] Ask the next reporter whether a force-stop (or a reboot) lets the same queue play. Yes pins
      the fault to in-process session and player state, which is what the fixes above repair; no
      means the account or the content, which needs the trace instead of a fix.
- [ ] Ask for the two files About now shares. A refusal leaves a line naming the service, the URI,
      whether it was transient, whether the account was entitled and, for a start, which failure it
      was; a crash leaves the build, the device and the last 240 log lines. That distinguishes the
      six causes without a guess.
- [ ] Confirm on a device what no test can: that a Spotify refusal reconnects once and then stops
      with "Playback stopped" instead of walking the queue; that a refused start retries once and
      then names its reason; that a fetch that never arrives ends in "Playback stalled"; and that
      YouTube Music survives a pause long enough for its signed URL to expire.
- [ ] `notice_playback_needs_premium` is only reachable with a free account, which no dev device
      here has. Read `/me` output from a free account once before trusting the message.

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
- [ ] If it lands here before upstream takes it, it becomes a commit on the fork's `sidetrack`
  branch with a row in `native/sidetrack-spotify/README.md`; do not re-introduce a copy under
  `native/vendor/` (see [`decisions.md`](decisions.md#librespot-is-pinned-to-a-fork-commit-not-to-a-release)).
