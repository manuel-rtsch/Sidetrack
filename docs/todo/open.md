# Open work

Only actionable, unfinished work lives here. A settled choice and the route not taken move to
[`decisions.md`](decisions.md); completed implementation logs are left to git history. Each area
names the files it touches, so the item can be picked up without re-deriving the context.

## The widget audit's one open candidate

**Where:** `app/.../playback/NowPlayingBackdrop.kt` (`ArtworkBackdrop`), whose only caller is
`playback/NowPlayingScreen.kt`.

The root-level widget audit — near-duplicate shapes, one-shot wrappers, hand-built action bars —
is settled and merged: its verdicts are in [`decisions.md`](decisions.md) ("The widget audit
closed with one open candidate") and its completed work in git history. One wrapper was left
undecided rather than judged:

- [ ] `ArtworkBackdrop` is a cross-file one-shot: keep it as the KDoc home it is, or inline it
      into `NowPlayingScreen`. Everything else the audit named either went (`QueueSectionHeader`,
      the three back-only bars, `searchAction`, the two `SideAction.delete` sites,
      `listEndPadding()`) or was judged fine in place.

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
`playback/SpotifyAudioSink.kt`, `playback/SpotifyAudioTrack.kt`,
`core/.../playback/PlaybackController.kt`.

The split is deliberate: a short drought must be survived by the buffer, and only a pipeline that
is really gone may spend an attempt. The sink's `AudioTrack` holds 1.5 s of PCM while a track still
starts after 250 ms, its playing stall budget (6 s) is longer than that cushion, and the recovery
budget stops playback visibly instead of walking the queue.

- [ ] Know about a dead access point before the audio runs dry. librespot shuts the session down on
      a missed keep-alive and never reconnects it itself ("TODO: Optionally reconnect" in
      `core/src/session.rs`); a session-disconnect signal would let the reconnect start while the
      cushion is still playing, which is the only way a short AP outage costs no audio at all. Needs
      the native bridge to forward it and a device check.
- [ ] Audio focus ducking/resume for notifications and calls (partially present: `AudioFocus`
      handles `LOSS` and `LOSS_TRANSIENT` by pausing; there is no duck-and-restore path).
- [ ] Report playback progress/scrobbles to Spotify. The `PlaybackReporter` machinery exists and
      Plex and Jellyfin wire their own reporters; Spotify has none.
- [ ] Playlist creation and writes while degraded (intentionally absent).

## Kotlin 2.5 return-value warnings

**Where:** the `subprojects` block in `build.gradle.kts`, and the call sites it covers across `:app`,
`:core` and every provider.

Kotlin 2.5 enables the unused-return-value checker by default. It flags 111 `runCatching` calls that
exist for their effect and drop the `Result` — 53 files, every module — so the root build script
turns the checker off with `-Xreturn-value-checker=disable` rather than leave the compile output
unreadable. The checker is worth having: the same pass found three real nits that are now fixed
(`LibraryOrder`'s redundant `!!`, `RowGutter`'s redundant `toLong()`, a dead `Unit` in `QueueScreen`).

- [ ] Give each discarded result an honest form (`runCatching { … }` used as a statement is the whole
  pattern; `try`/`catch` or an explicit `.onFailure` both read as intent) and delete the flag. Worth
  doing file by file when the surrounding code is touched, not as one mechanical sweep: several of
  these swallow a failure that the caller may want to see.
## Up from the search field does not leave it

**Where:** `app/.../search/SearchScreen.kt` (the field's `onPreviewKeyEvent`),
`app/src/test/.../SearchFieldExitTest.kt`.

`SearchFieldExitTest` asserts that Up and Down take the user out of the search field, which is what
its doc comment describes as the screen's contract. Down does and can be asserted: the key lands on
the keypad's typing strip. Up does not — Sidekit hands it to the keypad's focus bar, which gives it
back to the field it belongs to, so the field keeps focus and `assertIsNotFocused` fails once the
test runs in keyboard input mode, which is what a D-pad device is always in. The file therefore
stays on the rule's default touch mode, where the platform swallows the first key leaving touch mode
and the assertion passes without ever reaching the field.

This is not caused by the 1.13 bump: Robolectric reported `InputMode.Touch` under the old rule too
(probed on both BOMs), so the two Up tests never tested the field's own handling. 1.13 only made it
visible, because its parameterless rule now sets the input mode explicitly (see
[`decisions.md`](decisions.md), "Compose 1.13 re-sources the focus band").

- [ ] Decide whether Up must leave the field at all. If it must, take the key in the app's own
      `onPreviewKeyEvent` — it already owns the submit keys ahead of the field — and put this file
      back on `ComposeUiTestConfig(inputMode = InputMode.Keyboard)`.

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

## Possible future feature: a local-only track facts page

- [ ] A "track facts" page scoped to the local provider only (format, bitrate, track number, year,
      ReplayGain state from `LocalLibrary.kt`/`ReplayGainTags.kt`, hidden elsewhere rather than shown
      empty), reached from one row action — not a cross-provider stats page; artist/album/year are
      already one tap away via the album and artist links.
