# TODO

## Save-to page and the two-slot row bar

**Where:** `RowActionBar.kt`, `TrackRow.kt`, `GutterRows.kt`, `SaveToScreen.kt`, `docs/menus.md`,
`docs/provider-capabilities.md`

The 2-action bar and the Save-to page landed, and the open questions were answered rather than
given a third slot. One is left, and it is a product decision about collection pages.

- [x] **"Remove from this playlist" is the playlist's Local verb.** `menus.md` now files it under
  Local with the reason: the playlist is the membership target already, so the remaining verb is
  the collection's own and `rowActions` sorts it last.
- [x] **`TrackRows.onSave` is gone.** The dead callback was removed from `TrackRows`,
  `rememberTrackRows`, `CollectionScreen`, `ArtistPageShared`, `SearchScreen` and their graph
  lambdas. The Liked list's new `onUnsave` uses `onToggleSavedTrack`, which is a live path.
- [x] **The Liked Songs list can unsave directly.** Its rows read `Queue | Unsave` and the bar
  offers `Restore track`, so removal no longer needs the Save-to page. The page keeps its own
  restore for the Liked tile.
- [x] **The row tap keeps the queue; the page Play tile is the anchor.** Tracks, episodes and radio
  rows all call `playFirst`; the Play tile calls `playCollection`/`play` and raises
  `Restore queue`.
- [x] **Identifiers say SaveTo.** `SaveToScreen`, `SaveToTiles`, `onSaveTo`, `openSaveTo`,
  `saveToAction`, route `SAVE_TO`, test and screenshot names.
- [x] **`SwipeRevealFocusTest` uses a synthetic action.** "Action" with a generic glyph, so a
  Sidekit component test no longer tracks the app's label or glyph vocabulary.
- [x] **Three play gestures, one meaning each.** The row tap is `playNow` everywhere (it used to be
  `playNow` on Home, History, Library and Search and `playFirst` on collection pages, with
  different history and origin rules); "play from here" is `play`, only on the page Play tile, and
  now seeds history with the rows above the start; `Queue` appends. `Restore queue` is offered
  whenever a tail or a history was lost, not only a tail.
- [x] **"Play from here" has no home on a row.** Decided against one: the two-slot bar cannot
  hold a third verb, and a per-row Options surface exists nowhere else in the app, so the entry
  would cost a surface for one gesture. Starting at row 5 takes the row tap, which keeps the queue,
  and `Queue` for what follows — two steps, but nothing can be replaced by accident. The decision
  and the revisit trigger (a row-level surface earning a second reason to exist) are in
  `docs/menus.md`.
- [x] **The page Options `Queue` may be redundant now.** It is not: it is the only *non-destructive*
  whole-page append (the Play tile replaces the queue and offers it back, a row tap plays now, a
  row's `Queue` adds one item). Dropping it would trade a gesture for two wider labels on edits a
  user makes once. `docs/menus.md` now says why it stays and why Rename and Delete remain squares.

## Per-track loudness and gapless handoff for the device library

**Where:** `playback/ExoPlayerMedia3Player.kt`, `Media3ServiceRuntime`, `LocalCatalog`, `:core`
playback

Deferred whole, and deliberately: each half is a player change with an audible verification on the
phone, not a flag flip. `ServiceCapabilities.Device` keeps both flags off, so Settings keeps hiding
the two rows (`SettingsScreen` gates them on the capability) and nothing promises what the engine
cannot do; `docs/provider-capabilities.md` already states both gaps under "Not supported".

- [ ] **Gapless.** `ExoPlayerMedia3Player.prepare` loads one item at a time
  (`setMediaItem` + `prepare`), so ExoPlayer has no next item to hand over to and
  `setPauseAtEndOfMediaItems(false)` alone would change nothing. The work is a two-item player
  queue — the current track plus the upcoming one — and a handoff at the transition that leaves
  position, queue origin, history and episode progress meaning what they mean today. Then
  `supportsGapless` turns on for Device, and the seam is checked by ear on the SP-01: whether two
  files join cleanly is a property of their encoder delay and padding, not of this code.
- [ ] **ReplayGain.** No tag reader and no `AudioProcessor` in the render chain: `ExoPlayer.Builder`
  builds the default renderers factory, and `setNormalization` only persists the preference. Needs
  the gain read from the local file before the item is prepared (ID3 `TXXX` REPLAYGAIN_* frames, and
  the equivalent comments in FLAC and Ogg) and an `AudioProcessor` that applies it per item without a
  reload; the reader and the gain arithmetic are unit-testable, the audible result is a device
  check. Then `supportsNormalization` turns on for Device. The Spotify/librespot path already has
  its own loudness handling, so nothing here reaches it.

## Apply audio settings without rebuilding the player

**Decided: the rebuild stays, and the deferral is the design.** Recorded in
`docs/provider-capabilities.md`; this section keeps the reasoning and the route not taken.

**Where:** `SpotifyPlayback.reconfigure()`, `LibrespotPlaybackEngine.rebuildWhileSilent`,
`native/sidetrack-spotify/src/engine.rs`

Toggling Normalize volume or Gapless playback needs a new librespot `Player`: `PlayerConfig` is
consumed by `Player::new` and stored in `PlayerInternal`, and the only runtime config mutation the
0.8.0 API exposes is `set_auto_normalise_as_album`. Sidetrack therefore rebuilds the player, which
releases the AudioTrack and fetches the current item again.

That rebuild waits for a silent moment — the next pause or stop, or the next item load, which hands
the new player its source — so it never cuts into a playing track. The remaining difference is that
a toggle does not reach the current track, and on inspection that is the behaviour the product
wants: gapless is a property of the handover, so the next track boundary is the only moment it can
mean anything, and a normalization change mid-track would step the gain under a held note. The cost
of the alternative is a second vendored crate tracked against librespot upgrades, in exchange for
that one mid-track step.

**Option B, not taken:** vendor `librespot-playback` (the repo already vendors `librespot-core` through
`[patch.crates-io]`) and add runtime setters:

- `PlayerCommand::SetNormalisation(bool)` and `SetGapless(bool)` that assign `self.config.*` in the
  player loop, plus `Player::set_normalisation` and `Player::set_gapless`.
- `gapless` is read only in `handle_command_load`, so flipping the flag is enough.
- `normalisation` is read per audio packet, but the gain factor is computed at load from the
  track's normalisation data, so a mid-track change steps the gain from the next packet — no
  silence, no reload.

`SpotifySession.applyAudioSettings()` would then call the setters instead of
`playback.reconfigure()`, and the deferral in `SpotifyPlayback` could go away. The tests in
`SpotifyPlaybackTest` that cover the deferral would move to the gateway.

**Cost:** a second vendored crate to keep in step with librespot upgrades.

## Finish the test-suite rebalance

**Where:** `:app` Spotify tests, `SidetrackScreenshotTest`, shared fixtures

- Delete or move the `:app` Spotify tests that duplicate `:provider-spotify` behaviour
  (`SpotifyViewModelEventTest`, `SpotifyFallbackStateTest`, `SpotifyPersistenceTest`,
  `SpotifyPaginationTest`). Keep the view-model-only assertions; re-measure afterwards.
- Cap the screenshot suite: keep one baseline per screen state that semantics tests cannot
  express, drop variants that only re-render a covered state.
- [x] **Spotify fakes.** The catalogue rows the demo build and the screenshot suite both served
  are one file, `app/src/fixtures/java/.../fixtures/FakeCatalog.kt`, compiled into the `demo` and
  `test` source sets. It cannot move to `:core` as planned: the rows name `:app`'s
  `R.drawable.cover_*`. That took the duplication report to zero (`gradle.properties`).
- [ ] **The rest of the fixtures.** `MediaKeyFixtures`, `FakeHttpStream`,
  `RecordingServiceRuntime` and `Previews` are still in `:app`'s test sources, so the playback
  tests that need them cannot move to `:core`. These have no drawable references, so an Android
  `testFixtures` source set on `:core` is still the right home.
- Re-baseline the coverage floors once after the deletions, then raise them again. Do not lower a
  floor to absorb duplicate tests.

## Promo recording chain

**Where:** `maestro/flows/`, `maestro/README.md`

- Add `flows/utility/seed-fixture.yaml` (play N distinct fixture tracks, add two to the queue,
  return Home) so the account-mode recording chain does not depend on leftover state.
- `flows/utility/record-prepare.yaml` pins TOTO's *Africa*, so it cannot be reused with neutral
  content.
- Promo takes 02–04 still need the pacing work already applied to 01 (dead guards and long scroll
  hunts) to stay inside the 40 s clip.

## Loading and status surfaces

**Where:** `TaskKey.kt`, `TaskRegistry.kt`, `StatusScreens.kt`, `SignInScreen.kt`,
`LoadMoreFocusState.kt`, `SidetrackUiState.kt`, `UiSlices.kt`, all eight controllers,
`SidetrackGraph.kt`, `SidetrackLibraryGraph.kt`, `SidetrackPlaybackGraph.kt`,
`SidetrackSettingsGraph.kt`, `PlaybackDriver.kt`

Fourteen pending flags and six error slots (plus `LibraryPage.error`) originally described work in
flight by hand. All of them now come from one registry, the paged ones included. Each controller
still owns its notice policy, and four screens hand-write the same `loading → error → empty →
content` ladder. The inconsistencies were behavioural, not cosmetic:

- `authPending` was set on every sign-in and read by nothing (`AccountController.kt:79`); the
  screen now renders it (see *Sign-in pending state* below).
- `librarySectionsLoading` and `librarySectionsError` were written by the post-sign-in prefetch
  and were unreachable from any screen; both fields are gone.
- Search used to show a text-only `EmptyMessage` where every other first load shows the record;
  it now uses the shared surface.
- A failed load-more permanently dropped the rest of the list (`hasMore = false`) while a failed
  first page offered Try again; the footer now keeps the list and offers the page again.
- Playback has `isPlaying` and `isBuffering` but no "starting": the now-playing UI claims to play
  while `session.play` is still resolving a source (`PlaybackDriver.kt:524-550`), and buffering
  only replaces the elapsed-time label (`Seek.kt:188`).

Consolidate on one task record per unit of work and one renderer per surface kind. The behaviour
fixes ride on that, but stay separate commits so the mechanical moves can land as
no-visual-change reviews.

### One task record

- [x] **`TaskKey` and `TaskRegistry`** — `TaskKey` names each unit of work; the registry owns the
  jobs and is the only writer of `SidetrackUiState.runningTasks`. `start` refuses a second job for
  a running key, `restart` supersedes one without dropping the key (a retry must not flicker
  idle), and `cancel`/`cancelWhere`/`cancelAll` clear it. The owner token means a superseded job's
  `finally` leaves the newer job's record alone; the job is launched `LAZY` so it is registered
  before its block can run on a main-immediate dispatcher.
  Errors are deliberately **not** part of the record: a failed page is retried from its cached
  entry (`LibraryPage.error`, `collectionErrors`, …), which is the lifetime the screen needs, while
  a job is gone once it is cancelled. `startedAt` went away with the slow hint, now owned by
  `LoadSurface`.
- [x] **The single-request domains** — `authPending`, `searchPending`, `searchMorePending`,
  `radioPending`, `artistRadioPending` and `playlistChoicesLoading` are gone; the slice getters in
  `UiSlices.kt` project `runningTasks` back to the fields screens already read. `AccountController`,
  `SearchController`, `RadioController` and `PlaylistController` now start through the registry, so
  their ad-hoc `Job` fields and `isActive` guards are gone too. Covered by `TaskRegistryTest`.
- [x] **Migrate the paged domains** — `Library`/`LibraryMore`, `Collection`/`CollectionMore` and
  `Artist`/`ArtistMore` are the last six keys the registry starts. The six flag fields
  (`libraryPendingPages`, `libraryMorePendingPages`, `pendingCollections`, `collectionMorePending`,
  `pendingArtists`, `artistMorePending`) are gone from `SidetrackUiState`; the `LibraryUiState`
  slice keeps them as projections of `runningTasks`, so no screen changed shape. `QueueController`
  resolves a whole collection under `CollectionMore(key)` — the same work one page at a time — so
  its "still loading — try again" guard is now the registry's dedupe. Sign-out is
  `tasks.cancelAll()` alone: the old flags survived a cancellation whose block never ran, because
  only a store update inside the block cleared them.
- [x] **Radio stops inferring** — the station screens read `RadioUiState.songStation(seed)` and
  `artistStation(id)` instead of `pending || error == null`. The seed (or artist) a request stamps
  before it runs is the attempt's identity, so a stamped request with no station and no error is
  over rather than still working, and the screen settles on the missing state. A station and an
  error built for another artist stay off this artist's screen. Covered by `RadioStationStateTest`.
- [x] **Delete the section-prefetch fields** — the prefetch is a cache warmer whose failure the
  Library's own first page already surfaces. `librarySectionsLoading`, `librarySectionsError` and
  the `catch` that stored them are gone; a failed preview now reports through the notice, including
  the all-failed case that used to be stored silently. Re-add a progress line only if the prefetch
  ever becomes visible work.

### One renderer

- [x] **`MissingCollectionScreen` grows into `LoadSurface`** — `StatusScreens.kt` now owns the
  loading/error/empty switch, and `MissingCollectionScreen`, Library, Search and Add-to-playlist all
  route through it; a null `emptyTitle` keeps Add-to-playlist's transient nothing-yet state blank
  instead of claiming the account has no playlists. Retry stays in the action bar, not in the block.
  The collection route lost its old "Fetching" hint: no other first load carried one.
- [x] **Search first load uses the record** — the query is the title; the category row and the
  `EmptyMessage` loading case are gone. Empty results still keep the plain row, since that is a
  settled state. Covered by `SearchLoadingTest`.
- [x] **Load-more failures keep `hasMore`** — the footer becomes a retry row (`Couldn't load more ·
  Try again`) instead of ending the list. The record for it is `SidetrackUiState.taskFailures`,
  keyed by the same `TaskKey` as the work and written through `TaskRegistry.fail`: a failed first
  page still uses its cached entry, but a failed page has no entry to keep the message, so it lives
  beside the key until `start` retires it. Clearing `hasMore` stays for a catalog that says the
  page is the last one. Retry only on a click, never on scroll, so a dead endpoint cannot loop.
  The artist's two footers share one key, so one failed page marks both; either retry fetches the
  list it belongs to. Covered by `LoadMoreRetryTest` and `PaginationFooterTest`.
- [x] **Artwork screen** — a failed remote fetch now offers Try again in the bar. The retry keeps
  the URL and bumps a reload key, so the fetch effect runs again; a known-missing cover keeps Back
  as the only action because there is nothing to retry.
- [x] **Sign-in pending state** — `authPending` drives `LoadingScreen` with "Waiting for
  <service>…", "Signing in…" or "Waiting for access…" and clears back to the form (values kept)
  when the attempt settles. The action bar stays live because a second press deliberately supersedes
  a stale browser attempt (`AccountController.startSignIn`); disabling it would remove that
  recovery. Covered by `SignInPendingTest`.
- [x] **Slow hint, no artificial delay** — `LoadSurface` swaps its hint to "Still loading…" after
  8 s. Sign-in is the one screen with a more useful hint ("Finish in the browser") and calls
  `LoadingScreen` directly, so it keeps it. Do not delay the record: every first-load branch only
  renders when there is nothing cached, so there is no flash to hide. Do not add a minimum display
  time either; it would slow the common case to flatter the rare one.

### Writes and playback

- [x] **Writes reuse `TaskState`** — `TaskKey.Action(kind, target)` names each write, and
  `TaskRegistry.submit` runs it under that key and waits for the result, so a caller keeps the
  answer it had from the direct call. Create, add, rename and delete go through it: a second press
  while the first is with the service is refused instead of creating a second playlist or appending
  twice. Saves and follows use `restart` instead, because their state has already flipped twice:
  the newer write supersedes the older one and only it decides what the service ends up with.
  `WritesUiState` projects the record for screens: Create reads `CreatePlaylist` and says
  "Creating…", an add-to-playlist row reads its own `AddToPlaylist(key)` and says "Adding…".
  A `SideAction` has no disabled state in the published Sidekit, so the pending label plus the
  registry's refusal is the guard; the row tap returns early too. `ClearCache` is the one kind not
  wired yet, because that item below owns its failure path. Covered by `TaskRegistryTest` and the
  two double-submit cases in `PlaylistControllerTest`.
- [x] **`runOptimistic`** — `SavesController.optimistic` owns the flip → call → rollback + notice
  shape for the track, collection and artist toggles. The lambda renders the value it is given
  rather than coming in two halves, so a rollback cannot drift from the move it undoes; the notice
  wording stays the caller's. `PlaylistController.add` no longer has the shape: it patches the
  count only after the service confirms, so there is nothing to roll back. Covered by
  `SavesControllerTest`.
- [x] **Clear cache gets a failure path** — `SettingsController.clearCache` runs under
  `Action(ClearCache)`: a throwing directory becomes "Couldn't clear the cache" in the bar instead
  of a crash, a second press while it runs is refused, and the size is re-read in `finally` — a
  failed clear may still have removed part of the cache. The Settings row shows "Clearing…" in
  place of the size meanwhile, the same pending language Create and Add use. Covered by
  `ClearCacheFailureTest`.
- [x] **`PlaybackUiState.transport`** — `Transport` is `Idle | Starting | Buffering | Playing |
  Paused | Failed(message)`, stored once in `SidetrackUiState`; `isPlaying` and `isBuffering` are
  read-only projections for screens that have not moved. `TransportState` writes the phase and owns
  the only transition that is not a player event: a 20 s watchdog turns a start that never becomes
  audio into `Failed("Couldn't start playback")`, releasing the clock's hold and saying so in the
  bar. A `Playing` event, a buffering report or the first `Position` tick settles the start;
  `applyQueue(playing = …)` states the queue write's intent without inventing a phase when it has
  none. Covered by `TransportStateTest`.
- [x] **Read the phase everywhere** — the home `NowPlayingTile` says "STARTING" beside the record's
  arc instead of "NOW PLAYING", and "COULDN'T PLAY" for a failed start rather than falling back to
  PAUSED; the song and episode transport rows and `ContextPlayTile` swap their play/pause tile for
  `StartingTile` while a source resolves; `Seek` reads `transport == Buffering` for its label and
  state. The notification needed no change: it publishes `playing` only through `updateState`,
  which is fed by player events, and a start never calls it. The separate `isBuffering` reads are
  gone.

### Semantics and tests

- [x] **Announce the block once** — `StatusScreens.statusBlock` wraps the record, title and hint in
  `clearAndSetSemantics { contentDescription = title; stateDescription = hint }`, and the per-canvas
  descriptions are gone. TalkBack reads one node instead of the record's description followed by
  the same title as text. The block's text is no longer in the semantics tree, so the tests that
  read it by text now read the description and state (`SignInPendingTest`, `SearchLoadingTest`,
  `ArtworkScreenTest`).
- [x] **Loading and errors are live regions** — `LoadingScreen` is always polite, because a first
  load appears after the screen already has focus; `StatusScreen` is polite only for a failure
  (`LoadSurface` passes `announce = true` on its error branch). A settled empty page stays silent:
  it was already on screen, so nothing changed. The footer spinner is untouched, as the list is
  already moving there.
- [x] **Buffering is exposed** — the seek bar's `stateDescription` is "Buffering" while it waits,
  matching the visible label, instead of claiming a position nobody can vouch for. Covered by
  `AccessibilitySemanticsTest`.
- [x] **Tests** — `AccessibilitySemanticsTest` covers one announcement per status block, the
  live-region split and the buffering state, and `PlaylistControllerTest` covers the refused second
  Create/Add. `PaginationFooterTest` does hold the failed load-more case on its own
  (`aFailedPageOffersTheRetryWhereTheLabelWas`, `aRetryingFooterShowsTheSpinnerAgain`), distinct from
  the three list-level cases in `LoadMoreRetryTest`. The artwork retry is covered by the extracted
  `ArtworkLoadState` rather than through `ArtworkScreenTest`: `ArtworkImages` is an object with no
  seam a failing fetch could reach, so `ArtworkLoadStateTest` drives the retry and the key it bumps.
  Sign-in pending is covered by `AccountSignInPendingTest`, which presses through the view model
  because the key it registers is what the screen reads;
  `SidetrackSessionWiring` clears the account on the runtime's first `signedIn` emission, so the
  test drains that before pressing. `LibraryPageCacheTest` and `SearchPageCacheTest` still pass
  through the state move — they are the safety net for the collapse.
- [x] **Screenshots** — the sign-in pending baseline already exists from the sign-in commit
  (`SidetrackScreenshotTest.signInPending`, `app/screenshots/sidetrack_sign_in_pending.png`). The
  semantics move changes no pixels, so no baseline moved.
- [x] **CPD** — re-ran after the collapse: 32 Kotlin groups and 1 Rust group, 668 lines of a 668
  budget. The `UiSlices` ↔ `SidetrackUiState` clone the item expected to shrink is already gone (it
  was cleaned with the field collapse), so this move adds nothing to lower; the next drop needs one
  of the blocks in the duplication section, not a budget tweak.

### Decisions

- No skeletons for lists. The record and the footer spinner are the two loading languages; a third
  would need its own baselines and would still not say more than "working".
- Per-row artwork keeps its silent placeholder. `RemoteArtworkImage` cannot report failure, and
  replacing it row-by-row with the manual loader costs a bitmap state per row. Revisit if Sidekit
  exposes an `onState` callback; the artwork screen is fixed independently.
- No global connectivity banner. Catalog failures already become page errors with retry or a
  notice with the provider's message; a banner would duplicate both.

Two more slices have landed: the paged domains moved onto the registry, and the load-more retry
that migration made possible. Land the rest in this order, each shippable on its own: writes and
`transport`, then semantics and tests.

## Queue screen

**Where:** `QueueScreen.kt`, `QueueRow.kt`, `ui/QueueReorder.kt`

The gutter, the undo offer, its five-second window and the cursor's way back now go through
`RowGutterState` and `RowActionBarState.restore`, like every other row list, so the screen no longer
has a second copy of any of them. Two things were left on purpose:

- [x] **`QueueRowHost` is rebuilt on every recomposition.** The host is remembered on the
  collaborators alone and `bind` writes what the screen recomputes, as snapshot state the rows read:
  a transport tick or a focus move now re-reads `current`, `reorderMode`, `firstQueueItem` or
  `lastIndex` in the rows that show them, and a row that shows none of them skips. The lambdas stay
  plain fields because only gesture and key handlers read them. Rows keep their signature, so the
  keypad path is the one the device tests already knew — no device pass was needed for this half.
- [x] **"Load more" abandons a lift.** The guard now compares rows, not the count: `ReorderLift`
  captures the playing item and the upcoming occurrence keys the lift started on, and
  `stillHolds` asks whether that prefix is intact. An append adds keys past it, so "Load more" is
  transparent to a reorder in progress; a removal, an insert above the lift or a new current item
  moves a slot and still ends the mode. Covered by `ReorderLiftTest`, including the duplicate-row
  case where the occurrence key is what keeps two copies of one track apart.

No Compose focus harness for this screen: the identity rules live in `StableRowKeys` and are
unit-tested there, and the rest is focus behaviour a `createComposeRule` fixture would only
re-assert. The pruning worth doing is in *Finish the test-suite rebalance*.

## Code duplication

**Where:** the whole repo, measured by `./gradlew cpdCheck`

PMD CPD runs over the Kotlin and Rust sources at 80 tokens with `--ignore-identifiers
--ignore-literals`, so every hit below is a structural clone rather than two functions that happen
to share a shape. `./gradlew cpd` writes the full blocks to `build/reports/cpd/`; `cpdCheck` fails
when the total passes `sidetrack.cpd.maxDuplicateLines` in `gradle.properties` (0 today, from 824
when the budget was introduced). Lower that number in the same commit that lands one of these, or
the budget will not stop the next one.

The list is ordered by what the duplication risks, not by its size: duplicated retry logic is a bug
waiting to happen, duplicated test setup is mostly a patience tax.

### Production

- [x] **`catalog.rs` playlist-change retry scaffold** — one `playlist_change` helper now owns the
  read → build → post → retry-on-`is_revision_conflict` shape for rename, add and remove, with
  `ensure_editable` holding the capability check the two item paths shared. The protobuf readers in
  the same file share `read_bytes`/`skip_field`, so the collection parsers no longer repeat the
  field-skipping arms. Budget lowered from 800 to 740. Covered by
  `a_collection_page_skips_unknown_fields` and `a_truncated_collection_page_stops_at_the_bad_length`.
- [x] **Playlist mutations across the providers** — `ClientPlaylistWriter` now supplies the
  `MediaKey`/`MediaItem` quartet from a client's `PlaylistTransport`, which `JellyfinApi` and
  `SubsonicApi` implement, so those two catalogs hold one property instead of four copies of the
  same delegation. Plex and the device library keep `MediaLibraryWriter` directly: Plex names
  playlist entries rather than tracks, and the device library writes local files. The second cited
  pair was not the quartet but the `Collection` mapping of a playlist, now shared as
  `playlistCollection` by the four catalogs that mapped it field for field (Spotify keeps its
  own: its playlist subtitle carries the track count). Budget lowered from 740 to 700.
- [x] **DI wiring** — `sidetrackArtistRoute` now decodes the `{key}` argument, opens the artist and
  collects the four slices both artist routes read, and `MissingArtistScreen` holds the loading /
  error / missing fallback they were both spelling out; `RadioCollectionScreen` holds the collection
  body the song and artist stations share, which leaves each radio route with only its own play and
  artwork actions. Budget lowered from 700 to 676.
- [x] **Server address normalisation** — the socket scaffold was already shared by `httpFetch`, so
  the surviving clone was the address reader the three providers each spelled out: trim, add
  `http://` when the scheme is missing, refuse anything that is not an http(s) host, then fill in the
  provider's default port after the authority. `normalizeServerUrl` in `:core` owns that, and
  `normalizeJellyfinServerUrl`, `normalizePlexServerUrl` and `SubsonicCredentials.normalized` keep
  their names, their ports and their wording as one-liners over it. Jellyfin's and Plex's port rule
  was already the same condition written two ways: `http` without a port. Covered by
  `ServerUrlTest`. Budget lowered from 668 to 652.
- [x] **UI state slices** — the clone is gone from the report: the six paging flags no longer exist
  in `SidetrackUiState` to be re-listed, and `LibraryUiState` now projects them from the registry.
  Budget lowered from 676 to 668, which also absorbs the paging fakes the two list tests now share
  as `PagingCatalog`.
- [x] **`lib.rs` JNI entry points** — `uri_args` reads the `(id, uris)` pair every playlist mutation
  takes and `uri_list_call` runs the catalogue call inside the session and answers as a JSON result,
  so the four `*Contains`/`*Write`/`ItemsAdd`/`ItemsRemove` entry points are one closure each instead
  of the same six-line marshalling block. `CollectionWrite` answers a boolean rather than a result
  string, so it takes `uri_args` alone and keeps its own reply; the single-argument and name-taking
  entry points never read a pair. The Rust report is empty now; budget lowered from 652 to 640.
- [x] **`EpisodeMeta`/`EpisodeProgress` file envelope** — the magic/version/count frame, the atomic
  replace and the version-1 service fallback now live in `EpisodeFileFrame`; only the record body
  differs. Budget lowered from 824 to 800. Covered by `EpisodeMetaStoreTest`.

### Test and demo

- [x] **`ArtistScreen` ↔ `ArtistSongsScreen`** — the block no longer appears in the report; the two
  pages were pulled apart by later work rather than by the `ArtistHeader` split this item proposed.
- [x] **`SidetrackUiState` ↔ `UiSlices`** — the slice no longer restates the artist catalogue:
  `artistAlbums`, `artistTracks` and `artistSongs` were declared and populated on `LibraryUiState`
  with no reader on that side (the controller reads them from `SidetrackUiState`), so they are gone.
  Only `artistSongHasMore` travels with the slice, because the Artist songs footer reads it there.
- [x] **`FictionalPack.kt` ↔ `RealPack.kt`** — the two packs are now data only. `DemoLibrary` holds
  what a pack serves and `PackedCatalog` holds everything the fixture does with it — the paging, the
  lookups, radio, search, the library filters, the in-memory saves and the history/queue seed — so a
  behaviour cannot land in one pack and not the other. The five invented shows both packs carried
  are `sharedShows(uri)`, because only each pack's own first show and the URI its episodes play ever
  differed. `FictionalPack` and `RealPack` keep their titles, artwork, playback URIs and doc
  comments. Their own blocks are gone from the report; budget lowered from 640 to 420, which also
  covers the two providers' and native moves above.
- [ ] **The packs ↔ `MockSpotifyDataSource.kt`** — 595 tokens in four blocks, and the reason they are
  still there is that they cannot be shared yet: the packs live in `app/src/demo` and the mock in
  `app/src/test`, and no source set sees both (`src/test` compiles for `debug`, where the demo
  sources are not on the classpath, and the demo content must stay unreferenceable from `main`). The
  mock is the fictional pack with different durations, so the fix is to delete it, not to reformat
  it. That needs the mock's users — 23 test classes — to run as demo-variant unit tests, or a
  fixtures source set that carries the fictional catalogue and its cover drawables into both. Both
  are the test-fixture move in the rebalance above; do not rewrite the mock's lists in the meantime.
- [x] **Compose screen fixtures** — `ScreenFixtures.kt` renders the three screens those tests
  drove by hand: `showLibrary`, `showSearchResults` and `showSearchField`, each inside the theme on
  the canvas with every callback the test does not exercise already answered. The Library fixture
  also hoists the selected category and builds one page per category from the catalogue, so the
  four tests that spelled that out now share it, including the one that only wanted
  `show(LibraryFilter.Albums)`. The tests keep their own driver methods, so a screen change lands in
  one place and the assertions stay where they belong. Budget lowered from 420 to 298: the clones
  were larger than the estimate, and the search field pair (97) came with them.
- [x] **Screenshot harness** — the two suites differ only in the frame they render inside
  (`SidekitPreviewFrame` against the Lavender case in keypad mode), so the screens they shoot twice
  are now `HomeShot(state, sleepTimer)` and `LibraryShot(state)` in `ScreenshotFixtures.kt`. Both
  suites name the shot and the one thing it varies: six Home variants and the Library. The
  baselines did not move. Budget lowered from 298 to 227.
- [x] **Spotify native test fakes** — the four fakes in `NativeSpotifyGatewayTest`,
  `SpotifyAudioSinkTest`, `SpotifySessionNativeTest` and `NativeSpotifyCatalogTest` each implemented
  all thirty members of `SpotifyNative` to answer `null` and `true`, then overrode the two or three
  the test cared about. `SilentSpotifyNative` holds that floor now, so each fake is its fields plus
  the entry points it models. Budget lowered from 227 to 191.
- [x] **`RecordingServiceRuntime` ↔ `ServiceRuntimeExtensionsTest`** — :core already carries a
  `testFixtures` source set that :app's unit tests can see, so the floors the two modules kept
  separately live there now: `SilentServiceRuntime` (signed out, online, no writer, every transport
  call accepted), `SilentMediaCatalog` (every page empty) and `SilentMedia3Player` (never plays,
  reports idle). `RecordingServiceRuntime` extends the runtime and adds only its recording, the
  extensions test's `FakeRuntime` is one line over the same class, and `PlaylistControllerTest`'s
  FakeCatalog extends the catalogue. The third copy of the empty catalogue, in the core test, went
  with them. Budget lowered from 191 to 149.
- [x] **The pairs under 150 tokens** — `PlaybackControllerTest`'s four reconfigure cases share one
  `playingTrackA()`, `PlaylistControllerTest`'s rename and delete share one `cachedTarget()`,
  `SpotifyFallbackStateTest`'s radio cases share `lateNightRadio()` and its two paged-queue cases
  share `longPlaylist()`/`longPlaylistCatalog(all, offlineAfterFirstPage)`, and
  `PlaybackControllerSessionTest`'s two unconfirmed-resume cases share `startedTrackA()` with one
  clock they move. `PlaybackReporterTest` and `JellyfinPlaybackReporterTest` were the same five
  fields twice, so `PlaybackReporterFixture` in `:core`'s testFixtures holds them. Budget lowered
  from 149 to 74.
- [x] **What the 43 lines were** — the packs ↔ `MockSpotifyDataSource` overlap (33 + 5 + 5).
  `-PsidetrackLocalSidekit`-style source-set plumbing was not needed after all: the duplicated rows
  referenced `:app`'s `R.drawable.cover_*`, so they could never live in `:core` test fixtures. They
  are one file now, `app/src/fixtures/java/.../fixtures/FakeCatalog.kt`, which both the `demo` and
  the `test` source set compile (`kotlin.srcDir`, not `java.srcDir` — the Kotlin plugin does not
  take Android source sets' java directories). The two readers keep only what differs: the trio's
  display name, and a factory turning a row into a `Track` (fixed length with no URI for the
  screenshots, a donor's real URI and length for the demo build).

Budget lowered to 0 with it. Every earlier block was retired the same way — by removing a copy, not
by raising the number: the queue consolidation, the artist catalogue that `LibraryUiState` restated,
the utterance helpers, `PlaybackReporterFixture`, `GutterTestBase.unsaveAndExpectRestore`. The
`ArtistScreen` ↔ `ArtistSongsScreen` entry was stale by the time the budget was last measured; the
block had already gone.
