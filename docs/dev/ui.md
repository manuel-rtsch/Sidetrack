# Screen and list surfaces

Sidekit owns the shared bar, tone, prompt, gutter and focus grammar. This page records the
Sidetrack-specific patterns for loading and status surfaces, queue rows, row markers and collection
pages, and Manual Library order lives at the end. Playback state lives in
[`playback.md`](playback.md); action/menu wording lives in [`menus.md`](menus.md).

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
  given and centres the block there. The scrollable column holds the host's height as a minimum, so
  it centres while it fits and scrolls from the top when it does not. Screens do not wrap the surface
  in their own centring `Box`, and a load does not shift the block when it settles. A
  status block is never a `LazyColumn` item: an item measures with an unbounded height, so the block
  would pin itself to the top. Home's empty history and the queue's empty tail therefore render the
  rows above the block and give the block the rest of the page as its own region.
- A failed load-more page becomes a retry row and keeps the list. Retry on click only, never scroll.
- **A held Down stops at the list's last row.** The action bar is drawn over the bottom of the list,
  so without a guard the next focus search from the footer lands on Back: a hold walks past "Load
  more" onto it, and each further page costs an Up back to the footer and an OK. `stopHoldAtListEnd`
  (`ui/HoldAtListEnd.kt`) eats the repeat presses that carry the cursor onto the footer, so the page
  is one OK. A fresh press after the key comes up still enters the bar, because Down past the last
  row is the bar's one route from the bottom of a list. The hold is recognised from the event
  (repeat count, event time past its down time, or the same down time as the press before), never
  from a timer, because input sources differ in what they set. It is applied by `LoadMoreRow`
  always and by `SeeMoreRow` unless `endsList = false`: the artist page's "All songs" sits above its
  albums and must let the hold travel through. See also [`focus.md`](focus.md).
- Not taken: gating the row on a time window. It would swallow a fast second tap, and it cannot tell
  the first repeat of a 500 ms initial repeat delay from a new press.
- Writes run under `TaskKey.Action(kind, target)` and refuse a second press. `SideAction` has no
  disabled state, so the pending label plus that refusal is the guard.
- `runOptimistic` in `SavesController` owns flip → call → rollback + notice. Transport state is
  owned by `PlaybackDriver`; see [`playback.md`](playback.md#transport-state-and-seeks).
- A status block is one semantics node, loading is a polite live region, an empty page is silent.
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
  Not taken: extending the chip to history, the Save-to picker or collection pages without a batch
  membership lookup.
- **The glyph names the vocabulary**: a filled heart for a saved track, bookmark for a saved album,
  playlist or show, and artist for a followed artist (`FavoriteFill`, `BookmarkFill`,
  `ArtistFill`); row badges always use the filled variant because they only appear while the fact
  holds. One chip shape, one size for both corners, and the glyph at 60% of it.
- **The chip is silenced; the row says the word.** `SavedBadge` carries a `@StringRes` label and
  the tile's `stateDescription` speaks it (`Saved`/`Following`), joined with playback by
  `a11y_row_state` when the row is also playing. A row that is neither says nothing.
- **Search reads membership per page, never awaited.** `SearchController(lookUpMembership)` hands
  each landed page to `SavesController.lookUpMembership`, which dispatches by type into one
  `ensureMembership` lookup. It is fire-and-forget and idempotent, skips anything the state already
  answers or `SavedHints` says the user touched, and one 20-row page costs 20 service questions
  because `MusicService` has no batch `isSaved`. Not taken: a batch capability on the service
  contract.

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
  the name. Styling is in `ui/InfoLine.kt`, so album, playlist, show and radio pages cannot drift
  apart again.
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

## Manual Library order

Sidetrack lets a user choose the row order inside a Library category — Liked Songs, Playlists,
Albums, Artists or Shows — without writing that order back to the service. This section records the
model, persistence, mode rules and its deliberate limits. The user-facing description is in
[`../user/README.md`](../user/README.md#what-you-can-do).

### Scope

Manual order applies only to Library category rows. It is local to Sidetrack and best-effort:

- Not the five category buttons (shared with Search and pinned by `CategoryOrderTest`).
- Not tracks inside a playlist, album or show; that order is provider-owned content.
- Not Search results, collection pages, the queue or the category row.

No provider has a reorder transport, so a persistent local order overlay is the only
provider-neutral way to offer this. Providers keep returning their own order; the overlay is applied
in `:app` after the provider answers.

### Model and projection

```text
provider pages -> loaded source list -> order projection -> visible prefix
                  (raw item order)      (mask)            (collapse / Load more)
```

- **The page keeps a source list and a visible prefix.** `LibraryPage.items` is every loaded
  provider row in provider order; `visibleCount` is what the list draws. Entry collapse changes
  only the prefix, the order mask is applied to the full source and then cut to that prefix, and
  Load more takes its offset from the source size. A page-2 row can therefore move to the top
  without a provider row being skipped.
- **A row's identity is `LibraryEntry.key.encode()`.** `mediaRowKey` handles every library entry,
  including albums, playlists, artists and shows, before falling back to `toString()`, so
  collection metadata changes cannot rename a saved row. Occurrence ranking stays in
  `mediaRowKeys`/`StableRowKeys` for lists that can contain duplicates.
- **One reorder engine, used directly by the queue.** `ListReorderState`,
  `listReorderGestures`, `ListReorderAutoScroll`, `ListRowBand`, `listReorderKey` and
  `ReorderCursorReturn` are provider-neutral. The queue and the reorder tests call those names
  directly; there is no queue-only compatibility layer for the Library to diverge from.
- **The lift guard is content, not a queue length.** `ReorderLift` holds an optional identity plus
  the captured row keys. The queue supplies the playing item as that identity; a list with none
  uses `ReorderLift.forRows`, and an appended page still leaves the lift intact.
- **Drawing a lift is a modifier.** `Modifier.reorderLiftDraw(state, key)` reads the live layout
  translation, so any media row wrapper can follow the finger without copying the queue's graphics
  layer.

### Order semantics

The mask stores an ordered list of `LibraryEntry.key.encode()` values per category.

- Every known item is emitted in mask order.
- Every unknown item is attached to its nearest **previous known item in provider order**; unknown
  items before the first known item stay at the head.
- An empty mask leaves provider order untouched; stale keys are ignored, and a duplicate mask key
  never duplicates a row.
- **A no-op Done leaves an existing mask untouched.**
- **The draft is keys, not items.** The mode projects the live source through a draft key list, so
  a provider refresh cannot renumber the rows the user has placed. Done writes the full loaded
  source's order (not only the visible prefix).

### Persistence and account scope

- **The order is a versioned binary file with a service/server/category scope.** It is written
  atomically on Done or Reset, and a corrupt, missing or unknown-version file reads as no order.
  The store is synchronous and free of Compose/UI types.
- **The account is not in the key.** An account change clears the saved orders, the documented
  fallback for providers that expose no stable account identity synchronously. Two accounts on one
  device therefore never see each other's order.
- **Reset clears one category.** `LibraryController.resetOrder` removes that category's mask and
  persists the clear; there is no global reset. Inside the Order mode Reset is a draft edit, not an
  immediate write: Done commits the clear, Cancel restores the saved order.
- **The order is an Options entry, not a row verb.** A category needs at least two rows, so the
  entry appears only then; Reset order lives in the mode's Options because it is a property of the
  draft. A category switch or Load more is disabled while the mode is open, and a tap on a row body
  does not navigate.
- **Options has two slots in the Library.** Playlists spends one on New playlist, so when Order is
  also offered that category drops the Now Playing shortcut; every other category keeps Order and
  Now Playing. The Now Playing screen and the Y key are unaffected.

### The ordering mode

- **A long press is the in-mode pick-up, not the entry.** Holding a row outside the mode would
  lift it without the Cancel/Done contract, so the only entry is Options. Inside the mode a hold
  picks a row up, and a touch may take over a keypad lift; the screen keeps its own "changed" flag
  because the lift resets its own on takeover.
- **The mode opens unlifted, on the first row.** The first row takes the cursor without opening its
  gutter. Enter or a tap picks that row up and shows the queue's two bare arrows; Up/Down move it
  and Enter puts it down at its current slot without leaving the mode. Done commits the draft,
  while Cancel and Back abort it. The bottom bar stays a normal touch target, and the D-pad can
  still walk to it when nothing is lifted.
- **The Library says Order; the queue says Move.** The mode title reads `Order <category>` (Liked
  Songs shortens to `Order Songs` and Artists to `Order Artists`), the entry is Options → Order, and
  Done is read as "Finish ordering". The queue's row verb and Done stay Move / "Finish moving". The
  five category buttons are not shown while ordering.
- Focus and return behaviour reuse the list reorder primitives in [`focus.md`](focus.md#reordering).

### Limits worth remembering

- A service can reorder its own results between requests.
- An item added on another client appears near its provider position until the user arranges it
  again.
- An item removed and re-added can return to its old rank until pruned or reset.
- YouTube Music continuation streams can re-rank and repeat rows; row de-duplication stays
  necessary.
- The order is local to Sidetrack: another client will not see it, and signing out clears the saved
  orders.

### What pins it

- `LibraryOrderTest` / controller/store tests cover the pure projection, stale/duplicate keys,
  unknown-row placement, persistence round-trip, corrupt file, account isolation, collapse/re-entry
  and Load more after reorder.
- `LibraryReorderTest` covers the Options entry, keypad/touch lifting, Done, Cancel, Reset and the
  footer; `sidetrack_library_reorder.png` is the mode's baseline.
- `QueueReorderFocusTest` keeps the shared focus behaviour pinned for the queue.
