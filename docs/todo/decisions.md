# Decisions

Settled choices and the routes not taken. Open work is in [`open.md`](open.md); completed
implementation steps are in git history. When a decision here is overturned, the commit that
overturns it updates this page — otherwise the same proposal comes back.

## Menus and the two-slot row bar

The Save-to page and the two-action row bar landed, and the open questions around them were
answered rather than given a third slot.

- **"Remove from this playlist" is the playlist's Local verb.** The playlist is the membership
  target already, so the remaining verb is the collection's own, and `rowActions` sorts it last.
- **`TrackRows.onSave` is gone.** The dead callback was removed from `TrackRows`,
  `rememberTrackRows`, `CollectionScreen`, `ArtistPageShared`, `SearchScreen` and their graph
  lambdas. The Liked list's `onUnsave` uses `onToggleSavedTrack`, which is a live path.
- **The Liked Songs list can unsave directly.** Its rows read `Queue | Unsave` and the bar offers
  `Restore track`, so removal no longer needs the Save-to page. The page keeps its own restore for
  the Liked tile.
- **The row tap keeps the queue; the page Play tile is the anchor.** Tracks, episodes and radio
  rows call `playFirst`; the Play tile calls `playCollection`/`play` and raises `Restore queue`.
- **Identifiers say SaveTo.** `SaveToScreen`, `SaveToTiles`, `onSaveTo`, `openSaveTo`,
  `saveToAction`, route `SAVE_TO`, test and screenshot names.
- **`SwipeRevealFocusTest` uses a synthetic action** ("Action" with a generic glyph), so a Sidekit
  component test no longer tracks the app's label or glyph vocabulary.
- **Three play gestures, one meaning each.** The row tap is `playNow` everywhere (it used to be
  `playNow` on Home, History, Library and Search and `playFirst` on collection pages, with
  different history and origin rules); "play from here" is `play`, only on the page Play tile, and
  seeds history with the rows above the start; `Queue` appends. A replaced track always goes to
  history, whether a row tap or a page start interrupted it, so Next never replays it and Previous
  always returns to it. `Restore queue` is offered whenever a tail or a history was lost, not only
  a tail.
- **"Play from here" has no home on a row.** The two-slot bar cannot hold a third verb, and a
  per-row Options surface exists nowhere else, so the entry would cost a surface for one gesture.
  Starting at row 5 takes the row tap, which keeps the queue, and `Queue` for what follows — two
  steps, but nothing can be replaced by accident. Revisit only if a row-level surface earns a
  second reason to exist.
- **The page Options `Queue` is not redundant.** It is the only *non-destructive* whole-page append
  (the Play tile replaces the queue and offers it back, a row tap plays now, a row's `Queue` adds
  one item). Dropping it would trade a gesture for two wider labels on edits a user makes once.
  Rename and Delete remain squares.
- **The heart means Liked Songs and the bookmark means a saved collection, on every screen.** Now
  Playing's Save wrote Liked Songs behind a bookmark while the Save-to tile and both row actions
  used the heart, so the glyph said "library" about a like. The heart now covers all four. Sidekit
  ships no outline heart, so the square keeps one glyph for both states and says on or off with
  tint and description, as the sleep timer and Shuffle already do.
- **Now Playing keeps the like toggle instead of leading to the Save-to page.** The bar beside Back
  holds controls, not destinations; a like is the one gesture a player needs in one press, and the
  page exists to choose among playlists. Pairing the square with a `Save to` entry would restore
  the two Membership paths on one item that the page was built to remove. Playlist targets stay at
  Options → `Open queue` → the current row's gutter, and Now Playing's Options stays two entries.

See [`menus.md`](../dev/menus.md) for the rules themselves.

## Copy is English literals

Sidetrack draws every string as a Kotlin literal and keeps four entries in
`app/src/main/res/values/strings.xml`: `app_name`, `keypad_service_label`,
`keypad_service_description`, `keypad_service_summary`. Nothing else goes there.

- **Only what Android asks for by name.** The launcher label travels as the `appLabel` manifest
  placeholder, and the keypad accessibility service's label, description and summary are read from
  `AndroidManifest.xml` and `res/xml/keypad_accessibility.xml`. Those are the only consumers that
  cannot take a Kotlin literal. Every Sidetrack text API — `SidekitText`, `SideAction.label`,
  `RowActionSquare` — takes a plain `String`, so `stringResource()` would add a lookup and a
  resource id for no behavioural gain.
- **English only, and the packaged locales say so.** `androidResources.localeFilters` is pinned to
  `en` in `app/build.gradle.kts`. Sidekit ships its own translations (87 German strings), it
  attaches the app's `Resources` in `SidekitTheme`, and it falls back to the English literal only
  when a resource is missing — so without the pin a German device would render a Sidekit default in
  German under English Sidetrack copy. This is the failure mode `menus.md` warns about; it is now a
  build setting, not a habit. Sidetrack also calls `KeypadModule.label` (the hardcoded name) rather
  than `displayLabel()` for the same reason.
- **The template is compositional, which is why it is not extracted.** `"Based on ${artist.name} ·
  ${tracks.size} tracks"` and `"Tracks · ${visible.size} of $remainingTotal"` would become format
  strings plus a `pluralStringResource` per count, threaded through every composable that takes a
  `String`. Extraction buys nothing until a second language exists, and there is no translation
  pipeline, no locale screenshot coverage and no per-locale test data.
- **The one constraint extraction was supposed to protect is about length, not storage, so it is
  enforced directly.** A prompt's label names the kind, never the item; a notice's message does the
  same, because `SideAction.notice` puts it in the visible label slot (`Deleted playlist`, not
  `Deleted ${collection.title}`, which can be 100 characters). Names still travel in
  `contentDescription`/`onClickLabel`, where they are spoken, cost no width, and are what tells a
  screen reader user which row the action belongs to.
- **`UiCopyPolicyTest` is the guard.** It fails when a fifth resource string appears, when a
  resource string is not consumed by the manifest or its service config, when a `values-xx`
  directory appears, when a notice interpolates anything but the kind or the catalog failure
  sentence, and when a visible label interpolates anything that is not one of the documented spoken
  labels. The allow-lists in that test are the whole budget; extending one is the review moment.

See [`menus.md`](../dev/menus.md) for the prompt rules, and `strings.xml` for the four names.

## Audio settings are applied by rebuilding the player

`SpotifyPlayback.reconfigure()` and `LibrespotPlaybackEngine.rebuildWhileSilent` build a new
librespot `Player`. `PlayerConfig` is consumed by `Player::new` and stored in `PlayerInternal`, and
the only runtime mutation the 0.8.0 API exposes is `set_auto_normalise_as_album`.

The rebuild waits for a silent moment — the next pause or stop, or the next item load, which hands
the new player its source — so it never cuts into a playing track. A toggle therefore does not
reach the current track, and that is the behaviour the product wants: gapless is a property of the
handover, so the next track boundary is the only moment it can mean anything, and a normalization
change mid-track would step the gain under a held note.

**Option B, not taken:** vendor `librespot-playback` (the repo already vendors `librespot-core`
through `[patch.crates-io]`) and add runtime setters:

- `PlayerCommand::SetNormalisation(bool)` and `SetGapless(bool)` that assign `self.config.*` in the
  player loop, plus `Player::set_normalisation` and `Player::set_gapless`.
- `gapless` is read only in `handle_command_load`, so flipping the flag is enough.
- `normalisation` is read per audio packet, but the gain factor is computed at load from the
  track's normalisation data, so a mid-track change steps the gain from the next packet — no
  silence, no reload.

`SpotifySession.applyAudioSettings()` would then call the setters instead of
`playback.reconfigure()`, and the deferral in `SpotifyPlayback` could go away. The tests in
`SpotifyPlaybackTest` that cover the deferral would move to the gateway. The cost is a second
vendored crate to keep in step with librespot upgrades.

## Loading and status surfaces

Fourteen pending flags and six error slots were replaced by one registry and one renderer. The
behavioural fixes that rode on the migration are part of the decision, not decoration.

- **One task record.** `TaskKey` names each unit of work and `TaskRegistry` owns the jobs, as the
  only writer of `SidetrackUiState.runningTasks`. `start` refuses a second job for a running key,
  `restart` supersedes one without dropping the key, and owner tokens keep a superseded job's
  `finally` away from the newer record. **Errors are deliberately not part of the record:** a
  failed page is retried from its cached entry (`LibraryPage.error`, `collectionErrors`, …), while
  a cancelled job is simply gone.
- **Single-request domains** (`authPending`, `searchPending`, `searchMorePending`, `radioPending`,
  `artistRadioPending`, `playlistChoicesLoading`) are projections of `runningTasks` in `UiSlices.kt`;
  their ad-hoc `Job` fields and `isActive` guards are gone.
- **Paged domains** (`Library`/`LibraryMore`, `Collection`/`CollectionMore`,
  `Artist`/`ArtistMore`) are the last six keys the registry starts. Sign-out is
  `tasks.cancelAll()`; the old flags survived a cancellation whose block never ran.
- **Radio stops inferring.** Station screens read `RadioUiState.songStation(seed)` and
  `artistStation(id)` instead of `pending || error == null`. The seed stamped on a request is the
  attempt's identity, and a station built for another artist stays off this artist's screen.
- **Section prefetch is not a surface.** `librarySectionsLoading`, `librarySectionsError` and the
  `catch` that stored them are gone. A failed preview reports through the notice, including the
  all-failed case that used to be silent. Re-add a progress line only if the prefetch becomes
  visible work.
- **One renderer.** `LoadSurface` owns the loading/error/empty switch; Library, Search,
  Add-to-playlist and the missing-collection screen route through it. A null `emptyTitle` keeps
  Add-to-playlist's transient nothing-yet state blank. Retry stays in the action bar.
- **Load-more failures keep the list.** A failed page becomes a retry row
  (`Couldn't load more · Try again`) instead of ending the list; `hasMore` is cleared only when the
  catalog says the page is the last. Retry only on a click, never on scroll, so a dead endpoint
  cannot loop. The failure lives in `SidetrackUiState.taskFailures` until `start` retires it.
- **Search first load uses the record.** The query is the title; the category row and text-only
  loading message are gone. Empty results keep the plain row, because that is a settled state.
- **Artwork retry.** A failed remote fetch offers Try again and bumps a reload key; a known-missing
  cover keeps Back as the only action because there is nothing to retry.
- **Sign-in pending** renders "Waiting for <service>…", "Signing in…" or "Waiting for access…" and
  clears back to the form with values kept. The action bar stays live because a second press
  deliberately supersedes a stale browser attempt.
- **Slow hint, no artificial delay.** `LoadSurface` swaps to "Still loading…" after 8 s. Sign-in
  keeps its more useful hint ("Finish in the browser"). No minimum display time.
- **Writes reuse the record.** `TaskKey.Action(kind, target)` + `TaskRegistry.submit` make Create,
  Add, Rename and Delete refuse a second press while the first is with the service. Saves and
  follows use `restart`, because their state has already flipped twice. `WritesUiState` projects
  the record for screens. Sidekit's published `SideAction` has no disabled state, so the pending
  label plus the registry's refusal is the guard.
- **`runOptimistic`** in `SavesController` owns flip → call → rollback + notice for track,
  collection and artist toggles. The lambda renders the value it is given, so a rollback cannot
  drift from the move it undoes. `PlaylistController.add` patches the count only after the service
  confirms, so it has nothing to roll back.
- **Clear cache has a failure path.** It runs under `Action(ClearCache)`: a throwing directory
  becomes "Couldn't clear the cache" instead of a crash, a second press is refused, and the size is
  re-read in `finally` because a failed clear may still have removed part of the cache.
- **`Transport`** is `Idle | Starting | Buffering | Playing | Paused | Failed(message)`, stored
  once. A 20 s watchdog turns a start that never becomes audio into `Failed("Couldn't start
  playback")`. `isPlaying` and `isBuffering` are read-only projections for screens that have not
  moved. The notification needed no change: it publishes `playing` only through player events.
- **Semantics.** A status block is one node (`clearAndSetSemantics`), loading is a polite live
  region, a failure is announced and a settled empty page stays silent. The seek bar exposes
  "Buffering" while it waits, matching its label.

Not taken:

- **No skeletons for lists.** The record and the footer spinner are the two loading languages; a
  third would need its own baselines and still say no more than "working".
- **Per-row artwork keeps its silent placeholder.** `RemoteArtworkImage` cannot report failure, and
  replacing it row-by-row costs a bitmap state per row. Revisit if Sidekit exposes an `onState`
  callback.
- **No global connectivity banner.** Catalog failures already become page errors with retry or a
  notice with the provider's message; a banner would duplicate both.

## Queue screen

- **Shared gutter and undo.** `QueueScreen` goes through `RowGutterState` and
  `RowActionBarState.restore` like every other row list, so it no longer has a second copy of the
  gutter, the undo offer, its five-second window or the cursor's way back.
- **`QueueRowHost` is remembered on its collaborators only.** `bind` writes what the screen
  recomputes as snapshot state the rows read, so a transport tick or focus move re-reads only the
  rows that show it. The lambdas stay plain fields because only gesture and key handlers read them.
- **"Load more" abandons a lift by content, not by count.** `ReorderLift` captures the playing item
  and the upcoming occurrence keys the lift started on. An append adds keys past that prefix, so
  "Load more" is transparent to a reorder in progress; a removal, an insert above the lift or a new
  current item still ends the mode. The occurrence key is what keeps two copies of one track apart.
- **No Compose focus harness for this screen.** The identity rules live in `StableRowKeys` and are
  unit-tested there; the rest is focus behaviour a `createComposeRule` fixture would only
  re-assert.

## Code duplication

PMD CPD is the measure: 80 tokens, `--ignore-identifiers --ignore-literals`, budget
`sidetrack.cpd.maxDuplicateLines` in `gradle.properties`, **0** today and passing with no groups.
`./gradlew cpd` writes the blocks to `build/reports/cpd/`; `cpdCheck` fails when the total passes
the budget, and CI runs it on every push. Every retired block was retired by removing a copy, not
by raising the number: a new group means a helper, not a budget bump. Lower the budget in the same
commit that lands a deduplication, or it will not stop the next one.

Blocks already retired, and the shape that removed them:

- `catalog.rs` playlist-change retry → one `playlist_change` helper; protobuf readers share
  `read_bytes`/`skip_field`.
- Playlist mutations across providers → `ClientPlaylistWriter` over a client's
  `PlaylistTransport`; `JellyfinApi` and `SubsonicApi` implement it, Plex and the device library
  keep `MediaLibraryWriter` because they write different things.
- Artist routes → `sidetrackArtistRoute`, `MissingArtistScreen`, `RadioCollectionScreen`.
- Server address normalisation → `normalizeServerUrl` in `:core`; provider helpers are one-liners
  over it.
- UI state slices → the six paging flags are projections instead of restated fields.
- `lib.rs` JNI entry points → `uri_args` and `uri_list_call`.
- Episode metadata → `EpisodeFileFrame` holds the magic/version/count frame and atomic replace.
- Demo packs → data-only `FictionalPack`/`RealPack` over `DemoLibrary` + `PackedCatalog`;
  `sharedShows(uri)` for the five invented shows.
- Test and screenshot fixtures → `ScreenFixtures`, `ScreenshotFixtures`, `SilentSpotifyNative`,
  and `:core`'s `testFixtures` (`SilentServiceRuntime`, `SilentMediaCatalog`,
  `SilentMedia3Player`, `PlaybackReporterFixture`).
- `FakeCatalog.kt` → one file compiled into the `demo` and `test` source sets via `kotlin.srcDir`
  (the Kotlin plugin does not take Android source sets' `java` directories). It cannot move to
  `:core`: the rows name `:app`'s `R.drawable.cover_*`.
- `MockSpotifyDataSource` → it is now only the difference the catalogue does not describe: the two
  shows, and a track factory over `FakeCatalog.library("Aurora Vale")`. Rewriting its lists or
  giving it a fixtures source set of its own is not a route; the rows come from `FakeCatalog`.
- Test-local render and setup blocks → `CollectionShot` in `ScreenFixtures` for the playlist page's
  no-op callbacks, and `PlaylistControllerTest.cachedTarget(items, writer)` for the cached target
  playlist. Both are parameters of the one test that varies them, not copies of the call.

The `ArtistScreen` ↔ `ArtistSongsScreen` entry was stale by the time the budget was last measured;
the block had already gone.

## Build and tooling

- **Sidekit comes from the published GitHub Pages Maven** as the source of truth. The sibling
  checkout is only used with `-PsidetrackLocalSidekit=true`, so a release is never silently built
  against it. The published `sidekit-sdk` 1.13.2 declares `minSdkVersion 28`, the same floor as
  Sidetrack (Android 9), so the local checkout is a development shortcut, not a requirement.
- **The native Spotify bridge is mandatory for release** and optional for debug, dev, profile and
  demo. `verifySpotifyNative`, `verifyReleaseApk` and `scripts/verify-apk.sh` are the three gates;
  see [`releasing.md`](../dev/releasing.md).
- **A release ships one APK per phone ABI, never a universal APK.** `scripts/release.sh` packages
  `arm64-v8a` (every SP-01) and `armeabi-v7a` (the 32-bit phones that still need it) as two
  assets; the app pack's `apps.json` names the `*-arm64-v8a.apk` glob because an F-Droid index
  holds one file per `versionCode`. A universal APK stays buildable locally without
  `-PsidetrackAbis`, but it is not published: it carries every bridge for a download no phone can
  use in full. The 32-bit bridge is a normal librespot build — same crate, same features — so
  Spotify is native on armv7 rather than falling back to the rate-limited Web API.
- **Screenshots verify by default.** Recording is opt-in with `-PsidetrackScreenshotsRecord`; a
  suite that records on every run can never fail.
