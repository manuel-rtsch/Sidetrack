# Open work

Only actionable, unfinished work lives here. A settled choice and the route not taken move into
the matching page under [`../dev/`](../dev/README.md); completed implementation logs are left to git
history. Each area names the files it touches, so the item can be picked up without re-deriving
the context. What is not ready to schedule is in [`future.md`](future.md).

## Spotify playback resilience

**Where:** `provider-spotify/.../data/SpotifyStallRecovery.kt`, `SpotifySession.kt`,
`playback/SpotifyAudioSink.kt`, `playback/SpotifyAudioTrack.kt`,
`core/.../playback/PlaybackController.kt`; provider context in
[`../dev/providers/spotify.md`](../dev/providers/spotify.md).

The split is deliberate: a short drought must be survived by the buffer, and only a pipeline that
is really gone may spend an attempt. The sink's `AudioTrack` holds 1.5 s of PCM while a track still
starts after 250 ms, its playing stall budget (6 s) is longer than that cushion, and the recovery
budget stops playback visibly instead of walking the queue.

- [ ] Know about a dead access point before the audio runs dry. librespot shuts the session down
      without reconnecting it ("TODO: Optionally reconnect" in `core/src/session.rs`), and nothing
      watches the session while audio plays: `setAccessToken` is the only reader of
      `Session::is_invalid()`, and it runs on the next connect attempt. The fix is small — the event
      pump already polls every 300 ms while playing (`EVENT_POLL_ACTIVE_MS`), the bridge already
      holds the session, and `is_invalid()` is public, so a `sessionInvalid` event (or a query on
      the existing `poll_event` path) needs no fork bump. It is early only for a connection that
      closed: `shutdown()` runs at once on "Connection to server closed.", but a black-holed
      access point is noticed only when `PING_TIMEOUT` (80 s) expires, far past the cushion. That
      case stays the playing starve budget's (6 s), and both need a device check.
- [ ] Audio focus ducking for notifications. `LOSS` and `LOSS_TRANSIENT` pause, and the transient
      one resumes on `GAIN`, but the request holds permanent `AUDIOFOCUS_GAIN` and
      `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` has no branch: a notification that asks to duck is
      ignored and the music keeps full volume over it, so the KDoc's "ducking is left to the
      system" is not something a held `GAIN` request allows. The gain has one writer today —
      `SleepTimerPlan`'s fade through `applyGain` — so a duck needs a composed gain (fade × duck),
      not a second `engine.setVolume` caller.

## Subsonic: report plays to the server

**Where:** `provider-subsonic/.../data/SubsonicApi.kt` (one `call(method, params)` for every endpoint),
`SubsonicRuntime.kt` (it extends `Media3ServiceRuntime`, so `attachPlaybackFeatures` is the hook
Jellyfin and Plex already use), `core/.../data/PlaybackReporter.kt` (the machine),
`JellyfinPlaybackReporter.kt` (the closest shape); provider context in
[`../dev/providers/subsonic.md`](../dev/providers/subsonic.md).

Nothing is reported: `SubsonicApi` has no `scrobble` call, so a server never learns a track was
played. Resume, history and the position are the app's own stores and work regardless, but
Navidrome's play counts, its recently-played list and the play-derived part of its "similar songs"
stay empty for this account.

- [ ] Add `scrobble(id, timeMs, submission)` (`/rest/scrobble?id=…&time=…&submission=false|true`, the
      family's usual JSON `call`) and a `SubsonicPlaybackReporter : PlaybackReporter` wired in
      `SubsonicRuntime.attachPlaybackFeatures`. D12 applies unchanged: `submission=false` while the
      item plays, `submission=true` only when the engine reports a real end, and a skip sends
      nothing. Then cover it: unit tests over a fake api like `PlexPlaybackReporterTest`, and
      `SubsonicIntegrationTest` (skips itself without env vars) to see a play count appear on a real
      server.

## The Licences page shows no focus indicator

**Where:** `app/.../settings/LicencesScreen.kt` (the licence boxes carry `focusable` and take
focus on entry, as every list screen does).

The page's boxes are focus stops, but unlike every other list screen the focused box paints no
focus indicator, so on the Sidephone there is no way to see where the cursor sits.

- [ ] Give the boxes the app's standard focus treatment, matching whatever the other list screens
      use for their focused row.

## The About page's cards do not follow the list fade

**Where:** Sidetrack's `Modifier.listFade` call sites in `app/.../settings/SidetrackAboutScreen.kt`
(the Author and Built with Sidekit cards); the root cause is in Sidekit's
`sidekit/.../design/components/SidekitList.kt` (`Modifier.listFade`, `object ListFade`), pinned here
at `sidekit = "1.15.0"` in `gradle/libs.versions.toml`.

Every other list is uniform `itemHeight` rows, so the fade reads as one step per row. On About the
tall cards break it: the Author card comes out *brighter* than the Source code row above it, and the
Built with Sidekit card stays near full opacity under the header while the Licenses row below it is
at 0.2. `ListFade` is per *item*, not per page:

- `pitch = item.size + info.mainAxisItemSpacing` — a tall item steps down 0.2 across its own
  height, so it fades slower than the page's row step.
- `ListFade.alpha` returns `1f` when `offsetPx <= 0` — a tall item whose top has scrolled above the
  viewport is never faded at all, however far down its visible part sits.

Measured by rendering the page (Robolectric, `@GraphicsMode(NATIVE)`, 480×640, canvas 18, full row
63, so `alpha ≈ (v - 18) / 45`):

| page state | rows |
| --- | --- |
| at rest | Version 1.00, Changelog 0.80, Source code 0.58, **Author card 0.64** |
| scrolled to the end | **Author card bottom 1.00**, Built with Sidekit card **0.91**, Licenses 0.38 |

The Licences page has the same fault in miniature on its two-line "Sidekit fork (Harlen Postill)"
box (0.43 where a uniform step would give 0.40). Any card-sized item in any list is affected.

- [ ] Fix it in the SDK, which is the only fix that covers every page: base the fade on a constant
      `pitch` (`SidekitTheme.spacing.itemHeight + itemOuterGap`) instead of `item.size`, and drop
      the `offset <= 0` early return so the fade is a gradient down the viewport. Costs a Sidekit
      bump and republish, then a `libs.versions.toml` update here.
- [ ] Or keep it app-side: a `listFade`-equivalent in `core/ui` with a constant pitch, used by About
      (and Licences). Duplicates ~20 lines of design-system logic until the SDK fix lands.
- [ ] Or drop the cards: turn Author and Built with Sidekit into uniform `SidetrackItem` rows with
      their body lines as secondary text, as Settings does. Smallest diff, changes the page's look.

## Upstream librespot: follow a retired Spotify entry to its canonical URI

**Where:** upstream `librespot-metadata` (`track.rs`, `audio/item.rs`) and `librespot-playback`
(`player.rs`); evidence gathered from `native/sidetrack-spotify/src/catalog.rs`

Sidetrack no longer needs this — its own catalogue reads `canonical_uri` and plays the replacement —
but librespot itself still cannot. `optional string canonical_uri = 36` is declared in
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
