# Decisions

Settled choices. Open work is in [`open.md`](open.md), implementation history in git. When a
decision here is overturned, the commit that overturns it updates this page.

## Menus and the two-slot row bar

The generic rules this section originally settled — shape says the class, tone says what the press
does, the menu order, the prompt family — now live in Sidekit's design contract
([`Sidekit/docs/design/`](https://github.com/manuel-rtsch/Sidekit/tree/main/docs/design)). This
section keeps only the choices that are Sidetrack's own. Where a rule below depends on the contract,
the contract wins.

- **Now Playing is two options and three controls.** Options: `Open queue` and the item's own
  shortcut (`Song radio` for a track, `Episode notes` for an episode). Bar: Back, Save, sleep timer.
- **Save is the Save-to square where the account can edit playlists, and the like square where it
  cannot.** The bar has room for one of the two, so the account decides: an editing account gets the
  square that opens the Save-to page — the Membership verb the row gutter and the page already use,
  accent in both states, its description saying whether the track is in Liked Songs — and the rest
  keep the one-press like, green while liked. This overturns "Save is the like square, not a way
  into Save-to", which left playlist targets two taps deep (Options → `Open queue` → the row's
  gutter) while the bar's one square stayed a second door to Liked Songs alone.
- **The sleep timer and song radio keep their places.** The timer is a control whose square says
  "armed" without a tap; radio is a destination and needs its label. Swapping them would put a
  state-free destination in the bar and move a running countdown behind Options.
- **Now playing is the touch stand-in for the Y key.** Keep the entry unless the screen already
  leads there in one tap. Collection pages spend the slot on `Play shuffled` instead, pinned by
  `OptionsBuilderTest`.
- **One shared factory per entry** in `ActionBars.kt` / `RowActionBar.kt`, so label, glyph, shape
  and tone cannot drift. Rules and glyph vocabulary: [`menus.md`](../dev/menus.md).
- **A labelled action's icon says which way it acts.** Leading icons identify the thing or go back
  (Back/Cancel, Options and row entries, destinations with their own glyph such as About, Library
  and Search); trailing icons mark forward motion or a commit (the `forward` arrow, Save/Create/Done
  checks, Send). Confirmations, notices, and choices with no matching glyph stay text-only. Not
  taken: anchoring every icon to a screen edge, which makes the glyph position depend on bar width
  instead of the action's meaning. The shared option and bar factories are pinned by
  `OptionsBuilderTest`.
- **Action icons are Material Symbols Rounded outlined; filled means active state.** The action
  glyph stays outlined in both states so the same press never changes weight; only a badge, a
  toggle tile's on state, or a category/nav-row button always uses the `*Fill` variant
  (`FavoriteFill`, `BookmarkFill`, `ArtistFill`, `AlbumFill`, `QueueMusicFill`, `MicFill`,
  `DocsFill`, `MusicNote2Fill`).
  `ArtistBorder`/`BookmarkBorder` go away because they mixed icon families and duplicated the
  state pair. Not taken: making action icons filled or keeping per-widget outline/fill pairs.

## Copy lives in resources

- Every user-facing sentence is in `app/src/main/res/values/strings.xml`. English is the default
  locale; a translation is a `values-<language>/strings.xml` with the same keys. Conventions and
  the content-vs-copy split are in [`copy.md`](../dev/copy.md).
- `androidResources.localeFilters` is gone. The old pin kept Sidekit's own translations from
  appearing under English Sidetrack copy; once a locale exists here both should speak it, and
  while only English exists the system falls back to the default resources.
- A label names the kind, never the item; names travel in `contentDescription`/`onClickLabel`,
  where they cost no width.
- **A row's trailing value is a short state, never a sentence.** `SidetrackItem(secondary = …,
  secondaryToEnd = true)` gives the title `weight(1f)` and the value its intrinsic width, which is
  what keeps "On", "Off", a bitrate or a service name in their slot while the label ellipsises
  around them. A sentence inverts that trade: *Opens your library, saves and playlists* and
  *Nothing recorded yet* took the row's width and squeezed the label to zero, so *Connect account*
  and *Share diagnostics* drew unlabelled. Both sentences are gone rather than moved — the label is
  the instruction, and Share diagnostics is absent while there is nothing to send, because a row
  that can neither act nor say why is not worth drawing. Not taken: weighting the value as well,
  which splits the row evenly and truncates short labels that had the room.
- One English sentence has one resource. `UiCopyPolicyTest` guards the naming rule, the
  one-sentence-one-key rule, the brand-name opt-outs and the manifest's four names.
- **Spoken-only copy takes the `a11y_` prefix.** A key that is only ever spoken — a
  `contentDescription`/`onClickLabel`/`stateDescription`/`describeAs`, a toggle's on/off label, an
  icon tile's label or a restore's description — is `a11y_*`, and one that carries an item name is
  `a11y_…_for` (the `_for` suffix moves with the prefix: `a11y_close_actions_for`). Drawn labels
  keep `action_`/`option_`/`tile_`, and a key that is both spoken and drawn keeps its drawn prefix
  rather than splitting in two: the shared transport keys (`action_play`/`pause`/`next`/`previous`,
  which the media notification also draws), `action_queue`, `option_open_queue`, `now_playing`,
  `toggle_off`/`toggle_on` (a settings row draws them, a category button speaks them). Not taken:
  drop the `a11y_` rule from `copy.md` to match the file as it stood.
  The guard is `SpokenCopyNamingTest`, which walks `app/src/main/java` and classifies each call
  site, because `UiCopyPolicyTest` never reads Kotlin usage.
- **Refusal sentences stay whole, not a verb template.** The five "This service cannot …
  playlists" notices could collapse to `This service cannot %1$s playlists` with a verb argument,
  but the verbs differ in valency ("add to" carries a preposition) and a bare-verb slot breaks in
  locales with different word order or aspect. Not taken: the template plus five verb resources.
- **Retry footers are whole sentences.** `save_to_load_failed` and `list_load_more_failed` both
  end ` · Try again`, but the suffix is not one shared resource: concatenating it through a format
  argument would join two translated fragments, which [`copy.md`](../dev/copy.md) forbids. Each
  footer owns its sentence, suffix included; new footers follow.
- **Wording settles with the folds, not after them.** The article before "queue" belongs to the
  surface: a drawn label and a short notice drop it (`Add to queue`, `Added track to queue`), a
  spoken sentence keeps it (`Add %1$s to the queue`, `Restore %1$s to the queue`). The bare status
  for an unavailable thing is "Not available", and the sentence carries the scope
  (`Not available on this account`); the service picker's row says its own reason instead
  ("Not in this build"), since `UiCopyPolicyTest` forbids two keys holding one sentence. Not
  taken: "Unavailable" beside "Not available", which is how one fact was spelled two ways.
- **A filter row says the same word as a settings row.** `filter_off` used to spell "off" where
  `toggle_off` spelled "Off" for the same state; the filter row is spoken-only, so the key is
  gone and both surfaces read `toggle_off`. Not taken: a case rule, which would have kept two keys
  saying one thing.
- **`Buffering…` and `Buffering` stay two keys.** The ellipsis is what a drawn label uses to say
  "still going"; spoken as a `stateDescription` in the seek bar's row it reads as a pause. Same
  fact, two grammatical surfaces, and `copy.md` already allows the split with a comment —
  `AccessibilitySemanticsTest` pins both spellings.
- **The `library_*_loading` / `library_*_load_failed` family stays whole.** The category noun could
  travel in `%1$s`, but that trades translator clarity for key count, and the family has not grown
  past five categories. Revisit only if it grows again.
- Not taken: keep English Kotlin literals and add a translation layer on top. Core carried display
  text in enums and pure functions, providers carried sign-in sentences, and neither could resolve
  a resource without leaking the UI into `:core` or duplicating every sentence.

## Audio settings are applied by rebuilding the player

- `PlayerConfig` is consumed at construction and librespot 0.8 exposes no runtime setter for
  gapless or normalisation. `SpotifyPlayback.reconfigure()` / `LibrespotPlaybackEngine` therefore
  build a new player at the next silent moment (pause, stop, or item load), so a toggle reaches the
  next track and never steps the gain mid-track.
- Not taken: vendor `librespot-playback` for `SetGapless` / `SetNormalisation` commands — a second
  crate to keep in step with librespot upgrades.

## The sleep fade is the engine's volume, not the item's gain

- `PlaybackEngine.setVolume(multiplier)` is a seam both engines honour: Media3 forwards it to
  `ExoPlayer.volume` at the sink, librespot to the native `Volume` atomic (storing `sqrt` because its
  getter squares). The ramp multiplies with ReplayGain instead of replacing it, and lives on
  `PlaybackController`, whose scope outlives the screen.
- **Fifteen seconds, linear in decibels, with a −40 dB floor and a 2% landing.** Amplitude curves
  were the first attempt and read as a five-second fade however long they ran: a raised cosine is
  already 6 dB down at its midpoint. Decibels are what an ear hears as even. The floor is the second
  correction, from listening: a −60 dB ramp spends its last seconds below anything a phone speaker
  puts in a room, so the fade was audibly over well before the pause. Silence is then held for one
  second so the pause itself cannot be heard.
- **End of track** is the same ramp timed by the item: once fifteen seconds or less remain it fades
  over exactly the time left, with no hold, and never pauses itself — the item's own end stays the
  pause point, so the queue parks instead of advancing. A seek re-arms the tail; a pause cancels it
  and does not re-arm, because the pause is a decision to keep hearing that item. Once the queue
  ends, the pause keeps the faded level rather than restoring unity under a buffer nobody will hear.
- Timed by the item's duration, the tail can outlive the audio by a second or two: librespot
  reported the end of a track ~1.7 s before its metadata duration during the device check. By then
  the ramp is near the floor, so the difference is inaudible; the alternative, reading the real
  stream length, is not available before the last buffer.
- Heard on the SP-01 over both librespot and Media3, countdown and end-of-track, including pause and
  clear mid-ramp.

## Device-library loudness and gapless

- `ReplayGainTags` reads ID3v2 `TXXX` and Vorbis comments itself (no platform API, no dependency) and
  `LocalRuntime` reads the tag before preparing the source, so a missing or malformed tag means
  unity rather than an exception. `ReplayGainAudioProcessor` applies track gain with album gain as
  fallback; the preference takes effect from the next item. The Spotify path is deliberately
  untouched — librespot normalises on its own.
- **Gapless is the player's queue, not a re-prepare.** `ExoPlayerMedia3Player` holds the current
  source plus the queue's next head, so at the boundary the player answers the start and the app's
  own start is a no-op path rather than a second preparation. Repeat-track and the last item carry
  no preview.
- A phone library's MP3s are only as gapless as their encoder delay and padding; the device check
  proved the handoff with a FLAC pair (no delay to declare), where the seam is sample-exact. A click
  heard on an MP3 pair is the fixture, not the queue — worth remembering before filing it as a bug.

## Loading and status surfaces

- **One task record.** `TaskKey` + `TaskRegistry` are the only writer of `runningTasks`; `start`
  refuses a duplicate key, `restart` supersedes one, owner tokens keep a superseded job's `finally`
  away. Errors are not part of the record: a failed page retries from its cached entry.
- Pending flags (single-request and paged) are projections in `UiSlices.kt`. Radio screens read
  `RadioUiState.songStation` / `artistStation`; a station seeded for another artist stays off.
- **One renderer.** `LoadSurface` owns loading/error/empty plus the 8 s "Still loading…" hint; retry
  lives in the action bar.
- **One layout, one centring policy.** `StatusLayout` draws the record, title and hint (one 128 dp
  record, one padding, one gap for loading and settled states) and always fills the space it is
  given and centres the block there. The scrollable column holds the host's height as a minimum,
  so it centres while it fits and scrolls from the top when it does not — screens no longer wrap
  the surface in their own centring `Box`, and a load no longer shifts the block when it settles.
  A status block is never a `LazyColumn` item: an item measures with an unbounded height, so the
  block would pin itself to the top. Home's empty history and the queue's empty tail therefore
  render the rows above the block and give the block the rest of the page as its own region.
- A failed load-more page becomes a retry row and keeps the list. Retry on click only, never scroll.
- **A held Down stops at the list's last row.** The action bar is drawn over the bottom of the
  list, so the next focus search from the footer used to land on it: a hold walked past "Load more"
  onto Back, and each further page cost an Up back to the footer and an OK. `stopHoldAtListEnd`
  (`ui/HoldAtListEnd.kt`) eats the repeat presses that carried the cursor onto the footer, so the
  page is one OK. A fresh press after the key comes up still enters the bar, because Down past the
  last row is the bar's one route from the bottom of a list. The hold is recognised from the event
  (repeat count, event time past its down time, or the same down time as the press before), never
  from a timer, because input sources differ in what they set. It is applied by `LoadMoreRow`
  always and by `SeeMoreRow` unless `endsList = false`: the artist page's "All songs" sits above
  its albums and must let the hold travel through.
- Not taken: gating the row on a time window. It would swallow a fast second tap, and it cannot
  tell the first repeat of a 500 ms initial repeat delay from a new press.
- Writes run under `TaskKey.Action(kind, target)` and refuse a second press. `SideAction` has no
  disabled state, so the pending label plus that refusal is the guard.
- `runOptimistic` in `SavesController` owns flip → call → rollback + notice. `Transport` is one
  state (`Idle | Starting | Buffering | Playing | Paused | Failed`) with a start watchdog longer than
  the slowest provider connect.
- A status block is one semantics node, loading is a polite live region, an empty page is silent.
- **A refill is not a pause.** ExoPlayer's `isPlaying` is false while it buffers, so a seek made the
  engine publish `Paused` and the transport button flipped to play for the 2–3 s of every refill.
  The engine now asks the player whether it still means to play (`playWhenReady`) and stays quiet
  when it does: `Buffering` is already the state the UI shows for waiting, and a real pause comes
  from the command that asked for it.
- **A run of seeks is bundled into the last one, in the driver.** Every entry point — the keypad,
  a drag on the bar, the notification, another client — ends in `PlaybackDriver.seekTo`, so one
  `SeekBundler` there covers every provider and every input. A player answers a seek by buffering
  again, so ten presses would buy ten refills and the sound would arrive long after the finger
  stopped; the first seek of a quiet spell still goes out at once, and only the ones that follow
  within the window collapse. The offset survives two ways: a pause or a resume flushes it (the
  player would otherwise stop, or start, somewhere the bar is not showing) and an item change
  cancels it (that offset belonged to the item being replaced). The screen keeps only what it
  needs for itself — the offset a run of presses is building from — so the keypad no longer holds
  a debounce of its own.
- **An answer to a seek the user replaced is dropped.** The player works through seeks in order, so
  a target superseded a second ago can be confirmed after the newer one already was — adopting it
  moved the bar back while the audio played on. `PlaybackClock` keeps the replaced targets for the
  confirm window and treats a position that matches one of them as stale; a position that matches
  nothing is news (a clamp to the end of the item, another client's seek) and is adopted. A refill
  that ends on the target also ends the hold, because Media3 sometimes confirms it that way only.
- Not taken: skeletons, per-row artwork failure states, a global connectivity banner.

## Queue screen

- **The current row names the track, not its state.** It shows the artist like every other row and
  omits the total duration: the progress line already marks playback and Now Playing owns the exact
  times, so the title gets the width. Tapping it opens Now Playing and carries that as its click
  label. With no current item the row is absent, and a non-empty tail simply starts at Up next.
- Shared gutter, undo offer and focus restore via `RowGutterState` / `RowActionBarState.restore`.
- A reorder lift ends by content (item plus upcoming keys), so "Load more" is transparent to it;
  occurrence keys keep two copies of a track apart.
- Row identity lives in `StableRowKeys` and is unit-tested there; focus behaviour has no Compose
  harness.

## Row markers: facts on the info line, states on the cover

- **The explicit chip opens the info line, with or without artwork.** It is static metadata like
  the artist and the year, not a state, so it belongs in the row's fact line; on the cover's
  lower-left corner it competed with the one element the eye scans first, and it borrowed the
  corner the playing chip reads as its own. The no-cover fallback already had this shape, so the
  two branches collapsed into one.
- **The info-line chip is three-quarters of the corner chip** (`inlineBadgeSize` /
  `inlineBadgeStyle`, 26 dp spacious and 21 dp compact, against `badgeSize`'s 34/28). At full size
  beside a caption it read as a button. Not taken: keeping it on the cover and only shrinking it
  there — the corner is the wrong place for a permanent fact.
- **One meaning per corner.** `PlaybackChip` keeps the cover's lower-left and the saved/followed
  chip takes the lower-right (`BadgeCorner` names the corner, so each leaves one square for the
  cover's arc). Each cover chip rounds only the one corner facing the artwork's center — top-right
  for the lower-left chip, top-left for the lower-right one — so it reads as a tab tucked into the
  corner rather than a rounded button floating over it; the other two corners stay hard. A
  numbered row has no cover, so both fact chips stand in the info line, explicit first, and keep
  the uniform radius because they have no center to face.
- **The saved chip is shown in search results only.** Search is the one list whose page cannot
  answer whether a row is saved; a library category is all-saved by definition and a collection
  page can run to hundreds of rows, where a per-item lookup becomes hundreds of requests. The
  flag is `showMembership`, from `SearchScreen` through `CategoryMediaList` to `MediaListRow`.
  Not taken: history, the save-to picker or collection pages in this phase.
- **The glyph names the vocabulary**: heart for a saved track, bookmark for a saved album,
  playlist or show, `SidekitIcon.Artist` for a followed artist. One chip shape, one size for both
  corners, and the glyph at 60% of it.
- **The chip is silenced; the row says the word.** `SavedBadge` carries a `@StringRes` label and
  the tile's `stateDescription` speaks it (`Saved`/`Following`), joined with playback by
  `a11y_row_state` when the row is also playing. A row that is neither says nothing.
- **Search reads membership per page, never awaited.** `SearchController(lookUpMembership)` hands
  each landed page to `SavesController.lookUpMembership`, which dispatches by type into one
  `ensureMembership` lookup. It is fire-and-forget and idempotent, skips anything the state already
  answers or `SavedHints` says the user touched, and one 20-row page costs 20 service questions
  because `MusicService` has no batch `isSaved`. Not taken: a batch capability on the service
  contract.

## Manual Library order

- **One reorder engine, used directly by the queue.** `ListReorderState`,
  `listReorderGestures`, `ListReorderAutoScroll`, `ListRowBand`, `listReorderKey` and
  `ReorderCursorReturn` are provider-neutral. The queue and the reorder tests call those names
  directly; there is no queue-only compatibility layer for the Library to diverge from.
- **A row's identity is `LibraryEntry.key.encode()`.** `mediaRowKey` handles every library entry,
  including albums, playlists, artists and shows, before falling back to `toString()`; collection
  metadata changes therefore cannot rename a saved row. Occurrence ranking stays in
  `mediaRowKeys`/`StableRowKeys` for lists that can contain duplicates.
- **The lift guard is content, not a queue length.** `ReorderLift` holds an optional identity plus
  the captured row keys. The queue supplies the playing item as that identity; a list with none
  uses `ReorderLift.forRows`, and an appended page still leaves the lift intact.
- **Drawing a lift is a modifier.** `Modifier.reorderLiftDraw(state, key)` reads the live layout
  translation, so any media row wrapper can follow the finger without copying the queue's graphics
  layer.
- **The page keeps a source list and a visible prefix.** `LibraryPage.items` is every loaded
  provider row in provider order; `visibleCount` is what the list draws. Entry collapses only the
  prefix, the order mask is applied to the full source and then cut to that prefix, and Load more
  takes its offset from the source size. A page-2 row can therefore move to the top without a
  provider row being skipped.
- **The order is a versioned binary file with a service/server/category scope.** It is written
  atomically on Done or Reset, and a corrupt, missing or unknown-version file reads as no order.
  The account is not in the key: an account change clears the saved orders, the documented
  fallback for providers that expose no stable account identity synchronously. The store is
  synchronous and free of Compose/UI types.
- **Unknown rows follow their provider predecessor.** A row the mask does not name stays with the
  nearest known row that preceded it in provider order; rows before the first known row stay at the
  head. An empty mask leaves provider order untouched, stale keys are ignored, and a duplicate mask
  key never duplicates a row.
- **Reset clears one category.** `LibraryController.resetOrder` removes that category's mask and
  persists the clear; there is no global reset in the first pass. In the Order mode Reset is a
  draft edit, not an immediate write: Done commits the clear, Cancel restores the saved order.
- **Order is an Options entry, not a row verb.** A category needs two rows, so the entry appears
  only then; Reset order lives in the mode's Options because it is a property of the draft. A
  category switch or Load more is disabled while the mode is open, and a tap on a row body no
  longer navigates. The list-wide control keeps the Options order: entries are destinations first,
  list-wide controls next, Now Playing last.
- **Options has two slots in the Library.** Playlists spends one on New playlist, so when Order
  is also offered that category drops the Now Playing shortcut; every other category keeps
  Order and Now Playing. The Now Playing screen and the Y key are unaffected.
- **A long press is the in-mode pick-up, not the entry.** Holding a row outside the mode would
  lift it without the Cancel/Done contract, so the only entry is Options. Inside the mode a hold
  picks a row up, and a touch may take over a keypad lift; the screen keeps its own "changed"
  flag because the lift resets its own on takeover.
- **The draft is keys, not items.** The mode projects the live source through a draft key list, so
  a provider refresh cannot renumber the rows the user has placed. Done writes the full loaded
  source's order (not only the visible prefix); a no-op Done leaves an existing mask untouched.
- **The Library says Order; the queue says Move.** The mode title reads `Order <category>` (Liked
  Songs shortens to `Order Songs` and Artists to `Order Artists`), the entry is Options → Order, and Done is read as
  "Finish ordering". The queue's row verb and Done stay Move / "Finish moving". The five category
  buttons are not shown while ordering.
- **The mode opens unlifted, on the first row.** The first row takes the cursor without opening its
  gutter. Enter or a tap picks that row up and shows the queue's two bare arrows; Up/Down move it
  and Enter puts it down at its current slot without leaving the mode. Done commits the draft,
  while Cancel and Back abort it. The bottom bar stays a normal touch target, and the D-pad can
  still walk to it when nothing is lifted.

## Code duplication

PMD CPD at 80 tokens, `--ignore-identifiers --ignore-literals`, budget
`sidetrack.cpd.maxDuplicateLines` in `gradle.properties`, **0** today. `./gradlew cpd` writes the
report; CI runs `cpdCheck`. A new group means a helper, not a budget bump; lower the budget in the
same commit that lands a deduplication.

- **Two category lists, one body.** The Library's category page and a search result set draw
  `CategoryMediaList`. What differs is data or a slot, never a copy: the items, the pagination
  (`CategoryPageState`, which names has-more/pending/failed without the cache shape behind it), the
  category row, the in-list empty row, and `showDuration`. Row verbs travel as one `MediaRowActions`
  bundle from the graph through `MediaListRow`; the state those rows read stays separate because it
  changes on every tick.
- **Not taken: one screen with a `isSearch` flag.** Five result lists at once, the Library's status
  block above the list against Search's empty row inside it, and the query-change scroll reset would
  all return as parameters and branches; each screen keeps its policy and its own early returns.
- **Reading positions have one choreography and two policies.** `rememberCategoryViewport` records
  the category being left, restores the one entered, and returns the cursor to the row. The screens
  supply only the policy: `rememberLibraryViewport` saves positions across process death,
  `rememberSearchViewport` drops them per query and corrects the selection. Both hand back the same
  `CategoryViewportState<T>`, so there is one state class, not one per screen.
- **The back stack has one reading position, `rememberReturnPosition`.** `NavHost` already keeps a
  destination's `rememberSaveable` state, so the list's slot came back on its own; each list's entry
  effect then focused its first row and scrolled the page to the top again. The helper captures the
  slot and the row key as they settle and, on the composition that returns, scrolls and asks the
  row for the cursor: the remembered row, the one in its slot when that row is gone, or none when
  the list never had a cursor. A first visit keeps the screen's own entry focus. A destination
  re-used for another page (a link, a podcast that changed under the route) passes that page as its
  `identity` and starts at the top. Not taken: a registry of `LazyListState`s keyed by route in the
  view model, which keeps the scroll but not the cursor — and a keypad that comes back with no row
  under it has to find its place again by hand.
- **A return to a category page is not a visit.** The Library and Search screens owned a reading
  position per category, but only for a switch within the screen, and their entry effect returned
  the cursor to the category row — the first list item, so reaching it scrolled the page to the top.
  `rememberCategoryViewport` now reads, once on the composition that returns, whether the list came
  back anywhere but its top, and that path never scrolls: the slot is already `NavHost`'s, and the
  cursor is the row `rememberLastFocusedRowKey` kept (saveable, and written as focus moves so a row
  whose action bar took the focus is still remembered). A page left at its top with no row under the
  cursor still answers with the category row, which is what a first visit does. Not taken: capturing
  the position in `DisposableEffect.onDispose`, which reads the live list but writes it after the
  state holder has already saved — the value came back null on every return.
- **Entry may shrink a paged list; a return may not.** Every paged list cut itself back to its first
  page when its screen composed — that was how a playlist paged to 300 rows reopened as the batch it
  opened with, and it is tested. It also deleted the very rows a returning screen's reading position
  names, so `rememberReopened` (the entry's own saveable state) tells an entry from a return and the
  screens ask the controller to open *or* only to ensure. The rendered length follows the same rule:
  History's page counter and the queue's "shown upcoming" counter are saveable, because a screen that
  draws fewer rows than it left cannot restore a position among them. Not taken: keeping the
  position in the view model so the collapse could stop just short of it — two owners of one
  invariant, and the list would still be a length the user never chose.
- **Providers answer paging, refusal and encoding through `:core`, not per module.** A server page
  arrives as "these rows, starting here, of that many", so `Page.windowed` reads has-more off the
  server's own window (`startIndex`/`total` for Jellyfin, `offset`/`total` for Plex, `offset`/`limit`
  for a requested window via `Page.of`) and `Page.mapRows`/`asEntries` map and widen it once; the
  four `JellyfinPage.toAlbums()`-shaped clones and Plex's `mapEntries` are gone. The same goes for the
  three answers every service gives the same way: `ServiceFailure.forHttpStatus` for a protocol that
  answers in HTTP's own meanings, `notConnected` for the sentence diagnostics carry, and
  `requireOwnService` for the foreign-row refusal a picker can deliver to any catalog. One `urlEncode`
  replaced six private encoders, five of which passed `Charsets.UTF_8.name()` and one `"UTF-8"`.
  What stays with the provider is the part that is *not* the same: Subsonic answers 200 with a code of
  its own and reads those, Jellyfin separates signing in from browsing and so may name a status
  differently on either side of that line, and YouTube Music's InnerTube cursor is a wire format.
  CPD cannot see this class of copy — each idiom is under the 80-token floor on its own — so the
  measurement here is copies removed, not groups: two `failureFor` tables, one `pageOf`, four page
  mappers, five encoders and four copies of one user-facing sentence.
- **Paged lists share `TaskRegistry.loadMorePage`.** A list that may not page passes `hasMore =
  false` instead of growing a guard (the library's first page still in flight is exactly that), and
  a page whose list is gone answers with a null notice, which is how a stale search page stays
  silent. The private `loadMoreArtistPage` this generalises from is gone with it.

## The test suite is one contract, one witness per surface

- **The account-scoped contract is the runtime test.** `ServiceRuntimeContractTest` (in
  `core/src/testFixtures`) pins the queue, history, resume point, settings, sign-out and cache rules
  every provider must keep, so they cannot drift between services. Jellyfin, Subsonic, Plex, Spotify
  and Device all extend it. Its two seams are `seedSignedIn` (a credential need not be a stored
  document — the device library's is the platform's media grant) and `stateFile` (Spotify keeps its
  unprefixed queue/history/resume names so an upgrade does not lose them). Per-provider tests are
  left with identity, sign-in flow, mapping and token handling.
- **A test that only asserts a test fixture is not a test.** The app-side Spotify paging suite
  asserted `MockSpotifyDataSource`'s own slicing; the provider's catalog and HTTP tests already pin
  the real paging, so it is deleted.
- **A provider mapping test must transform something or pin a wire format.** The provider suites
  were audited with the same question. A case earns its place when the input and the answer have
  different shapes — an SDK or JSON field moved onto the neutral model, ticks turned into
  milliseconds, a missing field taking a fallback — or when it pins bytes only that test can see (a
  query name, `static=true`, the Subsonic signature, an `.m3u8` line). A case that asserts the
  literal it was handed, compares a catalog's `ServiceCapabilities` to the constants that define
  it, or calls the interface it just implemented is a change detector: the capability table in
  [`../dev/provider-capabilities.md`](../dev/provider-capabilities.md) is the record, and the
  catalog's actual answer is the witness. The audit deleted a `toItem` mapping that
  `JellyfinSdkApiTest` already pins field for field, the Device and YouTube Music capability dumps
  and Plex's three capability literals, the `LocalPlaylistFiles` interface-reachability case and two
  duplicate display-name assertions; everything else was behaviour or a wire pin. The `*IntegrationTest` files are out of
  scope, because they guard themselves with `Assume`.
- **A `:app` Spotify test that pins a view-model decision stays.** `SpotifyViewModelEventTest` and
  `SpotifyFallbackStateTest` are the only witnesses for `PlaybackDriver`, `PlaybackClock` and the
  skip-on-refusal rule, and each case was added with the bug it pins. They are not provider
  duplicates; the names are historical.
- **A baseline earns its place by showing what semantics cannot.** One Home/Now Playing/screen state
  per distinct drawn branch. A variant covered by a semantics test (the armed sleep timer beside a
  green tint) goes; a combination that only re-renders two covered states goes. The four portfolio
  colour sets are a capture source for the render pipeline, not coverage, and stay out of the
  ordinary suite with the store shots.
- **Fixtures live where more than one module can see them.** Playback and runtime fixtures are in
  `core/src/testFixtures`. Compose preview helpers stay in `:app`, because `@Preview` and
  `SidekitPreviewFrame` need Compose and the Sidekit design module.

## A live-server suite asserts what its query can rank

- **`addToPlaylist` answers with the server's whole-list length.** Subsonic removes by index into
the full playlist, so the returned number is the 0-based position of the appended row *in that
list* — the previous size. It is deliberately not a position in whatever page the caller happens
to hold: `PlaylistController.add` hands it straight to `removeFromPlaylist`, which only honours it
if `tracks.getOrNull(index)` is the song, so a page-local index would remove the wrong entry.
- **The red Subsonic playlist cases were the test, not the write path.** `tracksOf` read one
  `0..200` page of the playlist and asserted on it, so a 202-track playlist compared 200 rows
  against the server's untruncated 202. Reproduced on a Navidrome 0.64.2 over 241 tracks: 202-track
  playlist → `expected:<200> but was:<202>`, 150-track playlist → green, and the fix is to page to
  the end. Nothing about the write path was wrong, and `addToPlaylist`'s index was never 1-based.
- **The imported-fixture caveat was a red herring.** Navidrome does treat a file-imported playlist
  as read-only until its `sync` flag is cleared, but the suite reproduces the failure on a playlist
  it creates through `createPlaylist`, so the entries were not the cause.
- **A live-server case pins the mapping its query can produce.** `JellyfinIntegrationTest` asserted
  an `Audio` hint for a query naming an album; a healthy library ranks that as the album, and
  `Search/Hints` on Jellyfin 12.4 answers exactly one `MusicAlbum` hint for it. The case now
  searches a track title for the track mapping and the album's own name scoped to albums for the
  album mapping, which pins the same two mappings without demanding a ranking the server does not
  owe.
- **The live suites run against the versions the app claims.** Jellyfin 10.10.7 cannot run the
  suite at all — the sign-in probe refuses anything under 12.0 — so a container for these
  documented runs has to be `jellyfin/jellyfin:12.x`.

## Build and tooling

- **Sidekit comes from the published GitHub Pages Maven.** The sibling checkout is opt-in with
  `-PsidetrackLocalSidekit=true`, so a release is never silently built against it.
- **`.editorconfig` is the single source of truth for formatting.** The root build forwards every
  `ktlint_*` key from it into Spotless, so a rule change is a one-file change with no Gradle edit.
  `spotlessApply` rewrites everything it can wrap; the lines it refuses — long strings, URLs,
  trailing-lambda openings — abort its own module and are wrapped by hand in the same pass.
  Descriptive backticked test names are whole sentences that no wrap can shorten, so
  `ktlint_ignore_back_ticked_identifier = true` (ktlint's own escape hatch, off by default) keeps
  them out of the column rule. The tree is checked whole, with no `ratchetFrom`: a ratchet only
  sees files changed since its base, and drift in untouched files never gets caught again.
- **The native Spotify bridge is mandatory for release**, optional for debug, dev, profile and
  demo (`verifySpotifyNative`, `verifyReleaseApk`, `scripts/verify-apk.sh`).
- **One APK per phone ABI** (`arm64-v8a`, `armeabi-v7a`), never a published universal APK.
- **Screenshots verify by default**; recording is opt-in with `-PsidetrackScreenshotsRecord`.
- **A coverage floor is met by a test, not by lowering it.** `:provider-youtubemusic` drifted to
  79.19 % line / 65.24 % branch after the search filter and the sign-in page expressions landed
  uncovered. The floor stayed at 80/65 and `SearchFilterTest` closed the gap (80.8 % / 65.8 %), as
  the module's build file records.
- **A green Pages deploy does not mean the site moved.** The 0.5.0 pack dispatch rebuilt fine and
  then failed its smoke test, because `deploy-pages` had returned success while every URL still
  answered with the previous deployment. The pack's `scripts/smoke-test.sh` now polls the
  cache-busted live index until it reports the newest `versionCode` of the build it just made, and
  only then range-fetches the APK that live index names — versionCode is what tells the two
  deployments apart, so "the index never reached it" reports as an undeployed build rather than as
  a missing APK. It also reads the APK name from the live index, not from `repo/`. That run is the
  publish that put 0.5.0 (versionCode 694, with 0.4.5/0.4.6 kept for stale clients) live.

## YouTube Music ships as a provider, and it set the licence

- **The adapter is a provider on `main`, not a spike.** `ServiceId.YouTubeMusic`,
  `SignInKind.Anonymous` and the runtime exist because a spike that never meets the real contracts
  cannot answer whether YouTube Music is cheap or expensive. They turned into a provider once the
  answer was yes, and the module is built into the app today. What it did cost was the licence:
  InnerTubeX and `quackjs` are GPL-3.0-only, so the app became GPL-3.0-only too — see
  [below](#sidetrack-is-gpl-30-only).
- **Sign-in is the service's own page, and the account is optional.** YouTube Music has no OAuth
  redirect to reuse, so `SignInKind.Web` puts YouTube's normal login in the app's web view and keeps
  the cookies it leaves; `account/accounts_list` proves them before anything is stored. The screen
  also offers *No account*, because search and playback answer anonymously and a service
  that cannot be used without Google is a worse product than one that can. Skipping is a decision,
  not a failure: it starts the same session a visitor gets, and connecting later is Slice C's
  Settings → Account route.
- **The app never interprets what it captures.** The provider names the page, the cookie page and
  the values to read; the screen reads them and hands them over. A second cookie service adds a
  `SignInKind.Web`, not a second screen.
- **A search scope is on only when its rows can be opened.** `Tracks` shipped alone; `Artists`,
  `Albums` and `Playlists` are filter parameters the API already accepts, and each turned on in
  Slice B together with the page its rows open. This is the "no button leads to an empty page" rule
  applied to a row that would otherwise lead to a dead end.
- **SABR is a loopback proxy and not a `DataSource`.** The stream is sequential and
  millisecond-indexed; Media3 asks for a byte offset, builds a fresh `DataSource` per load and seeks
  backwards on resume. A source cannot answer `open(offset)` honestly without a byte↔ms map, so it
  could only restart and discard — while a proxy the player fetches over HTTP leaves ExoPlayer's
  extractor, buffering and seek behaviour alone, which is why the library's own harness is one. Its
  Range answer needs no map: serve from the bytes already read, and when the range is not held
  restart the stream and drop bytes up to the offset. Slow at worst, never wrong, and the kept window
  is bounded. Not taken: a `DataSource` that gives up on backwards seeks, which would turn a scrub
  into a failure. The live check measures it: a whole track and a range in its middle, both answered
  with the bytes that belong there.
- **A SABR answer that cannot be served is refused, not degraded.** The proxy is opened per play on
  a socket that can fail to bind; when it does, `TrackUnavailable` with the reason still beats a row
  that plays silence.
- **PoToken is not adopted, and that has a trigger.** Adopting it means a hidden WebView running
  Google's attestation JavaScript in the app — a second browser stack and a fingerprinting surface —
  and the measured VISIONOS extraction needs none. Revisit only when the live suite reports an
  extraction that failed for a token reason; then the shape is opt-in per service, a WebView alive
  only while minting, and the token kept in the session.
- **Quality is three requests, not three bitrates.** `Normal` asks for the extractor's `LOW`, `High`
  leaves the choice to it, and `VeryHigh` pins its `HIGH`. YouTube Music serves no 320 tier, so the
  top two can answer the same stream; the live suite prints both bitrates so the setting is measured
  rather than assumed.
- **The debug screen went.** `YouTubeSpikeScreen` printed transport, client, MIME, bitrate, URL
  lifetime and headers for one resolve — the numbers the adapter is judged on. It was removed: the
  same numbers come from `InnerTubeMusicApiIntegrationTest`, which walks the real answer instead of
  a second screen that could drift from the provider.
- **Paging is a token chain, and the cursor remembers it.** YouTube Music has no offset: a shelf
  answers rows plus a token. The catalog keeps the rows fetched so far per (query, scope) and per
  collection, serves an offset inside that window from memory, walks the chain forward when it must,
  and caps the walk per call. `hasMore` is "there is a token left", not a guess from a row count.
- **A repeated row is dropped, because a continuation is ranked.** The live suite showed page two
  repeating rows from page one. A list that shows a row twice reads as a paging bug, so the cursor
  de-duplicates by the row's own id.
- **Only `http`/`https` becomes a `PlaybackSource`.** The extractor answers a SABR request with a
  `sabr:` pseudo URL rather than an empty one, and passing that through as "direct" asked Media3 to
  fetch something it can never open — caught by the live suite, not by review. The mapper is a pure
  function with its own tests, and the one URL it may substitute for a `sabr:` answer is the loopback
  proxy's: what Media3 is handed is always something it can fetch.
- **Artist radio comes from the artist page, never from a formula.** An artist station is a playlist
  id only that page prints (`startRadioButton`), together with the seed video and a `params`. No
  transform of a `UC…` channel id produces one, so an artist page without the button has no radio
  rather than a guess.

## YouTube Music's library is the account's own lists

- **The one Artists row means the artists of the library's songs.** `FEmusic_library_corpus_track_artists`
  is the address YouTube uses for its own Artists view: a shelf whose rows name the artist and the
  number of songs saved, opening the songs in the library. A subscription is a different list —
  YouTube's Subscriptions section, `FEmusic_liked_artists` — and the app has one Artists row, so the
  row keeps the meaning of YouTube's label rather than the meaning of Spotify's.
- **So Follow stays off, though `subscribeChannel` is wired.** Following changes what the video
  service shows the user; nothing in Sidetrack would move, because there is no Subscriptions row to
  move. A button whose effect is invisible in the app it sits in is a lie about what happened. Not
  taken: mapping the Artists row to the subscription list instead, which would leave the artists of
  a liked song unfindable as artists.
- **The row keeps the app's Artist, not YouTube's library list.** A library artist row's `MPLAUC…`
  address wraps the channel id, and `MusicRows` strips the prefix, so the tap opens the artist page
  every other screen opens (shortlist, albums, *All songs*) rather than a page private to the
  library. Two pages for one artist would be two answers to the same tap.

## An anonymous session hides the account's features, it does not mirror them locally

- **No local backup library for a remote account.** A local liked-songs list or local playlists of
  YouTube video ids would be a second library with no owner: connecting the account could not merge
  it, and every like would have to say whether it reached YouTube or only this device. Two sources
  of truth for the same word ("liked", "playlist") is a worse experience than an honest absence.
  Not taken: a device fallback inside the YouTube Music provider. A genuinely local library already
  exists as the Device provider, with its own files and its own capability set.
- **The capability set follows `accountLinked`.** Search, playback and radio answer a visitor, so
  they stay. Liked songs, saved albums and playlists, artist follow, Save to, playlist creation and
  every playlist edit are the account's, so an anonymous session removes them through
  `ServiceCapabilities.forLinkedAccount(false)`. The UI rule stays the same as for any other
  capability: a button that is drawn is one this session can honour.
- **The Library says why it is absent.** Instead of four empty categories, an anonymous linkable
  session gets *Your library needs an account* with the connect action in its bar. Back and Search
  stay, because the session itself is valid and the account is optional.

## Collection pages carry facts, not prose

- **The header renders typed metadata.** `Collection` gained `credit`, `year` and `creditKind`
  (`Artist`, `Owner`, `Publisher`, `Seed`); the page header reads those and `totalItems`, never the
  provider's `subtitle`. Every provider fills them — including the librespot bridge, whose Rust
  payload gained the same three fields.
- **`subtitle` stays, but only as a fallback.** The native bridge still carries it, and a payload
  from an older provider shows its prose rather than an empty line. It is not parsed for facts:
  `LibraryStateRules.libraryItemFor` builds album/playlist/show rows from the typed fields.
- **One `InfoLine` for every collection page.** Credit on the left, `year · count` right-aligned,
  the link arrow only when the credit is a destination (the album's artist). A station's credit is
  `Based on …`, a show's count is episodes, everything else tracks. Both labels are measured before
  they are laid out: when the credit does not fit beside its facts, the line becomes two columns —
  credit and facts stacked left-aligned, the arrow centred at the right — instead of ellipsising
  the name. Styling is in
  `ui/InfoLine.kt`, so album, playlist, show and radio pages cannot drift apart again.
- **A running time is a provider's own figure, never a sum.** `Collection.totalDurationMs` and
  `Playlist.durationMs` are filled only where the service states a total: Subsonic's playlist
  `duration` (printed in seconds), Plex's playlist composite `duration`, the prose a YouTube Music
  banner carries (`17 tracks • 1 hour, 44 minutes`, and on a short album `1 song • 4 minutes,
  50 seconds`), and the local snapshot, whose tracks are already in hand. Spotify and Jellyfin
  state none, and the page cannot stand in for them: it holds one `CATALOG_PAGE_SIZE` batch and
  grows on Load more, so a sum over what has arrived would name one page and read as the whole
  playlist. Null means "not stated" and the header leaves the fact out, exactly as it does for a
  missing year. `formatTotalDuration` keeps it secondless (`44m`, `1h 44m`) — a total read beside
  a count is an estimate, not a clock — and the third fact stays in the header: rows are two facts
  by design, so taking it into a row would cost the playlist's owner.
- **Rows are a second, two-fact level of the same vocabulary.** `ui/RowSubtext.kt` builds at most
  two facts in priority order and renders them with the row's secondary style; the page header can
  show a third fact, the row cannot. The list context decides what matters first: an album row in
  a library names its artist then the year, an artist's own page drops the artist and starts at
  the year then the track count. Playlists drop their library folder because the page does not
  show it. The count reuses the header's `info_tracks`/`info_episodes` plurals, so the two levels
  cannot drift in wording.

## Sidetrack is GPL-3.0-only

- **The licence follows the dependency.** `:provider-youtubemusic` links InnerTubeX and its `quackjs`
  cipher backend, both GPL-3.0-only, so the APK that contains them is a combined GPL-3.0-only work.
  MIT is one-way compatible with the GPL, so relicensing the tree settles it. `LICENSE` is the
  verbatim GPL-3.0 text; [`../../NOTICE.md`](../../NOTICE.md) is the one place that records the
  permissive grants that stay.
- **`GPL-3.0-only`, never `-or-later`.** InnerTubeX offers no later-version option, so a later
  version cannot be granted for the combined work, and one label on the whole tree is less to
  explain than two. Nothing here needs a later GPL.
- **What stays MIT.** The Sidekit fork, librespot and hyper-proxy2 keep their MIT notices, and every
  release tagged up to and including 0.4.6 stays available under the MIT it was published under: a
  permissive grant cannot be withdrawn. Older tags keep their own `LICENSE`; the current tree is
  GPL-3.0-only.
- **Contributions come in under the same licence.** Inbound = GPL-3.0-only, still with no CLA and no
  copyright assignment, and a dependency that is added brings its notice along
  (`NOTICE.md` and the in-app `licences` list move together).
- **The notice is visible in the app.** The GPL is a licence for an interactive program: About →
  Licences names the licence for every component Sidetrack ships, and the About page carries the
  source link, so "Appropriate Legal Notices" (§0) is answered on the phone rather than in a file
  nobody opens.
- **Not taken: dual builds.** A flavour without YouTube Music could have stayed MIT and shipped
  beside a GPL one. Rejected: two licence stories for one product, an app whose features depend on
  where it was downloaded, and an F-Droid recipe that would have to pick a side anyway.
- **Not taken: a clean-room InnerTube client.** Replacing InnerTubeX with an independent client
  would have kept MIT, but InnerTubeX is a whole InnerTube surface — renderer walks, a cipher
  backend, extraction — and the clean-room effort already spent on the Spotify auth path
  ([`../dev/spotify-auth.md`](../dev/spotify-auth.md)) shows what that costs for far less surface.
  The clean room stays a provenance record for that package; it is no longer what decides the
  licence.
- **The tests pin the part that is checkable.** `LicencesScreenTest` asserts one box per entry, and
  the notice file is reviewable; whether an APK ships the dependency is a build fact, not a claim.

## The baseline profile comes from a fixture build

- **The rules are committed, not built.** `app/src/main/baselineProfiles/` holds `baseline-prof.txt`
  and `startup-prof.txt`. Generating them needs a device and a signed-in session, so a build that
  produced them would be a build that sometimes needs a phone on the desk; a committed file is
  reviewable in the diff and reproducible by the command in
  [`../dev/testing.md`](../dev/testing.md).
- **A dedicated `fixture` build type, not the template's `benchmark`.** The app's producer target
  carries the demo catalogue, its own application id and `optimization { enable = false }`, because
  the collected rules are rewritten by R8 for the release and a minified target would record names
  only that build understands. It cannot be called `benchmark`: `androidx.baselineprofile` creates
  `benchmark<Type>` and `nonMinified<Type>` itself, and a user build type of either name collides.
- **Not taken: generating from `release`.** It names obfuscated symbols and needs an account with a
  library, so a run would depend on whose phone was plugged in. The fixture replaces the library,
  not the session: a device still has to be signed in once, because Home is behind sign-in.
- **The profile is generated on the rooted API-31 emulator.** Collection needs API 33+ or a rooted
  API 28+ device, and the SP-01 is a `user` build with no root. Rules are dex-level, so an
  `x86_64` emulator produces the same rules the `arm64` phone applies; the journeys' timings are
  not what the run is for.

## librespot is pinned to a fork commit, not to a release

- **The release is the lag, not the project.** Upstream tagged 0.8.0 in November 2025; `dev` is 40+
  commits and ~38 merged PRs ahead of it, with 116 PRs still open. Staying on the release meant
  hand-vendoring fixes that were already committed, and missing ones that were never released.
- **A pinned `rev`, never a branch.** All four librespot crates come from
  `github.com/manuel-rtsch/librespot` at one commit in `native/sidetrack-spotify/Cargo.toml`. A
  `branch = "dev"` dependency would move with someone else's push; a `rev` moves only when the
  fork is rebased and the lockfile is re-resolved in the same change.
- **The fork is a tracking fork.** Its `sidetrack` branch is upstream `dev` plus one commit per
  downstream patch, each naming the upstream PR that retires it. `native/sidetrack-spotify/README.md`
  holds the table of patch → drop condition. Nothing here is a permanent fork of librespot; it is
  the reviewable form of what used to be a copy under `native/vendor/librespot-core`.
- **`native/vendor/hyper-proxy2` stays a vendored crate.** It is one dependency bump inside a
  registry crate that has no other patches and no upstream PR this app can wait on; forking a second
  repository to carry four lines would be more to rebase, not less.
- **Not taken: an ever-growing patch set on 0.8.0.** Each vendored diff is invisible in review and
  asks the next person to re-apply it by hand; the README already warned about exactly that for
  `hyper-proxy2`.
- **Not taken: a hard fork with divergent history.** Sidetrack does not change librespot's
  behaviour, it consumes newer fixes. Diverging would make catching up a merge instead of a rebase,
  and the next release (whenever it comes) would be a conflict rather than a fast-forward.
- **Not taken: chasing every open PR.** Only the ones matching evidence in the app are candidates —
  audio-key retry (#1748, #1763), stalled-download retry (#1791), reconnect and queue preservation
  (#1765, #1782, #1783, #1789, #1790), versioned storage resolution (#1738). Crossfade, MPRIS and
  CLI work is not this app's problem.
- **Ask upstream first.** An issue offering to test a release candidate costs nothing; an upstream
  release deletes the fork. The `canonical_uri` work in [`open.md`](open.md) is the first patch that
  should be offered there before it lives here.

## Compose 1.13 re-sources the focus band

- **The glide reads the list's own layout, not the focused child's bounds.** `ListFocusGlide` took
  its geometry from `Modifier.onFocusedBoundsChanged`, which 1.13 deletes (declaration kept at
  `DeprecationLevel.ERROR` only to say it is gone). The replacement is
  `LazyListState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == focusKey }`, the same key-based
  lookup `ListReorderBand` already does, so the modifier needs no per-item callback and the eight
  call sites (`padding, listState, gutters`) keep their signature.
- **`LazyListItemInfo.offset` is scroll-position space**, so `beforeContentPadding` is added
  explicitly. Verified against the 1.12.1 sources; the property's KDoc is stale.
- **The focus key comes from `RowGutterState.focusedKey`, `firstNotNullOfOrNull` across the gutters**
  — one list can own rows from more than one gutter (`CategoryMediaList` passes `rows.focus` and
  `gutters`), so a single gutter would miss rows. When no row is focused the last key is kept, and
  `clock.last` is stamped only on a real focus move, so leaving the list for the bar does not glide
  it back.
- **Not taken: delegating `FocusTargetModifierNode.getFocusedRect()`.** 1.13 points at it, but a
  focus change is dispatched to the nearest ancestor `FocusTarget`, and `LazyColumn`'s own
  `scrollable` installs one (`Focusability.Never`) between the rows and any modifier on the list.
  The list-level observer only sees the first change.
- **Not taken: a `BringIntoViewSpec`.** It is consulted only when the focused child is not fully
  visible, and the glide exists to park a row that already is.
- **Not taken: carrying the row's bounds through `rowFocused`.** It would keep the old arithmetic
  but change the callback on all nine screens that build rows.
- **Not taken: polling the focused rect.** A `withFrameNanos` loop per list keeps the frame clock
  alive, so `waitForIdle` never returns.
- **D-pad tests now declare `InputMode.Keyboard`.** 1.13's parameterless `createComposeRule()` sets
  the initial input mode to `Touch` (`Idfb86`, b/504195741); under it the platform swallows the first
  key press leaving touch mode and clears focus, so every test that walks a list with the D-pad fails.
  The seventeen files that do walk one pass
  `ComposeUiTestConfig(inputMode = InputMode.Keyboard)`, which is also what the release note
  prescribes. The other files keep the default, and `SearchFieldExitTest` keeps it deliberately
  ([`open.md`](open.md), "Up from the search field does not leave it").

## Search history is global, not per service

- **One list of recent terms, shared across services.** `searchHistory` in `SidetrackLocalSettings`
  is a single key; the per-service settings beside it (`searchScopes`, `lastServerUrl`) are keyed by
  `service.value` and the history deliberately is not. A search term is user intent, not a
  configuration about a service: the same artist is looked for on Plex and Jellyfin alike, so
  per-service lists would duplicate every common term and split the sixteen-slot budget until
  switching services looked like the history had been lost. A stale suggestion that returns no
  results on the current service is a useless tap, not wrong data. Not taken: keying the history per
  service like the scopes — it needs a one-time migration of the old key and fragments a small list
  for a benefit the app's shape does not have.

## The widget audit closed with one open candidate

The near-duplicate and one-shot wrapper audit of `app/.../sidetrack` ran to verdicts; what it
settled, so the sweep does not happen twice:

- **`LoadSurface` and `StatusScreen` are two roles, not duplication.** `LoadSurface` owns the
  asynchronous region — its slow-load timer and loading/error/empty state — while the bare
  `StatusScreen` sites (`SaveToScreen`, `HomeScreen`, `QueueScreen`, `SidetrackArtworkScreen`)
  paint settled conditions their own branch already guards ("nothing played yet", "track gone",
  "no artwork", a terminal queue). Collapsing them would mean a fabricated title and a
  `loading = false` call, which is more ceremony, not less. Not taken: unifying on `LoadSurface`.
- **`EditPlaylistScreen`'s hand-rolled gutter row stays a copy.** Its verb is Remove, not
  Queue/Notes, and parameterizing the shared wrapper to accept an arbitrary gutter verb turns one
  honest copy of the focus/action ritual into a general-purpose row builder — the opposite of what
  these files do. The copy is the "no extra verbs" policy showing, not a leak of it. Its two
  destructive-action sites (`:268` a `confirmAction`, `:460` a tinted `RowActionSquare`) are
  different widgets wearing the same icon as the `SideAction.delete` sites, so they were left
  alone too.
- **Single-use helpers inside their own file are fine as-is.** `MediaListRow`,
  `SongTransportRow`, `ReorderArrow`, `SettledViewportEffect` and `PlayTile` each have one caller
  and stay where they are; a named shape earns its file by being the place its KDoc lives, not by
  reuse. `NowPlayingTile` is a weak cross-file one-shot and stays only while its file keeps that
  KDoc home. The audit's one undecided wrapper is in [`open.md`](open.md).
