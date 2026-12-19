# Media actions and menus

Sidetrack is a consumer of Sidekit. The action-bar grammar, tone roles, shape rules, the prompt
family (restore, confirm, notice) and the row-gutter contract are **Sidekit's design contract**, not
Sidetrack's: see [`Sidekit/docs/design/`](https://github.com/manuel-rtsch/Sidekit/tree/main/docs/design).
This page records only what a music player adds to that contract, and the Sidetrack-specific choices
that the contract leaves to the app. Where the two disagree, the contract wins and this page is the
bug.

Read the Sidekit pages for the rule itself:

| Question | Sidekit page |
| --- | --- |
| What does a tone mean? Which colours are containers? | [`tokens.md`](https://github.com/manuel-rtsch/Sidekit/blob/main/docs/design/tokens.md) |
| How many buttons, in what order, and what is Options for? | [`actions.md`](https://github.com/manuel-rtsch/Sidekit/blob/main/docs/design/actions.md) |
| How does a row open its actions? | [`rows.md`](https://github.com/manuel-rtsch/Sidekit/blob/main/docs/design/rows.md) |
| What does a failed or empty screen do? | [`screens.md`](https://github.com/manuel-rtsch/Sidekit/blob/main/docs/design/screens.md) |
| What reaches what from the keypad? | [`input.md`](https://github.com/manuel-rtsch/Sidekit/blob/main/docs/design/input.md) |

## What Sidetrack adds: the media row vocabulary

Sidekit's row contract applies unchanged: one gutter, one row bar of at most two labelled actions,
no third slot. Sidetrack names the three action classes for music:

1. **Direct** — changes playback or navigation now and persists nothing. It is the **row tap**.
   The one allowed secondary Direct action is an episode's Notes.
2. **Membership** — changes whether the item belongs to one of the user's collections on the
   service: Save/Unsave, Follow/Unfollow, Save to (a track's Liked Songs or a playlist targets).
   Capability-gated by `PlaylistActions` and the service capabilities.
3. **Local** — changes only this app's state for the item: Queue, Move, Remove from queue,
   Remove from history. A playlist's own removal is not a row action: it belongs to the playlist
   editor, so an editable playlist's rows carry the same two verbs as every other list.

A row bar holds **the list's own verb first** (Queue, Move, Notes) and the item's **Membership verb
second** (Save, Save to, Follow). Everyday use comes before management, so the keypad reaches the
common action in one step and the verb that changes a service collection is one step further. A
destructive action is always last, and there is no third slot or sub-level: an action that does not
fit moves to the page or the list's Options. `RowActionBarTest` pins the cap and the order.

**Every media row bar is two labelled slots: the item's own verb, then membership.** The same
optimistic toggles the page tiles use, so the label cannot disagree with the page:

| row | first slot | second slot |
|---|---|---|
| track | `Queue` | `Save to` |
| album / playlist / show | `Queue` | `Save` / `Unsave` |
| artist | `Artist radio` | `Follow` / `Unfollow` |

A membership toggle reads and colours the same way on all three: `Save`/`Follow` green,
`Unsave`/`Unfollow` red, and the bar offers the removal back — `Restore album`, `Restore playlist`,
`Restore show`, `Restore artist` — which runs the same toggle and puts the item back in the library.
The page tile stays a green `Saved`/`Following` toggle, because it changes in place; only the row,
whose offer has a deadline, carries the undo. A row that leaves the list is not the reason for the
red — a search result row stays on screen while its press unsaves — the press is.

The artist page carries `Artist radio` in its own bar (see "Shape and the two squares"), and the
catalogue page beside it does the same, so the artist row's `Artist radio` slot and the page's
button name the same station.

A service that builds no stations keeps `Follow` alone (album, playlist and show rows do the same
when they cannot save), and a service that can do neither leaves the row without a gutter rather
than with an empty bar.

**Category rows are the same five cells in the same order.** The Library and Search rows share
`ContentFilterRow` and draw their enums in declaration order, so the two orders are one decision:
flat track list first (`Liked songs`, `Tracks`), then `Playlists`, `Albums`, `Artists`, `Shows`.
The first cell is also each screen's default category, which is why the flat list leads.
`CategoryOrderTest` pins both orders against one another; a cell may not move on one screen alone.

**A queue row tap fast-forwards without losing the queue.** The picked track starts now and the
tracks the jump passed stay in Up next, in order, right behind it; only the track that was playing
becomes history, because it did play. Skipping is a way through a list the user built, not an edit
to it, so the tap needs no bar entry and the bar keeps Move and Remove. This is the one tap that is
not "play now": Up next is the list being read, so the rows above the pick have to stay queued
ahead of it rather than return to the head.

**A collection page is the one screen whose Options drops Now playing for `Play shuffled`.** An
album, playlist or station page leads to Now Playing through the now-playing notice after any start
and through the queue's current row one Options away, so the slot buys nothing. `Play shuffled` is
a start the page cannot otherwise express, because the Shuffle control in the queue bar describes
the queue the user built, not the list being read. `OptionsBuilderTest` pins both entries.

## Icons on labelled actions

The icon position carries the action's role, not the width of the bar:

- **Leading** identifies the thing or goes back: Back/Cancel arrows, every Options and row entry,
  and a destination with its own glyph (`About`/`Info`, Home's `Library`/`Album`, `Search`,
  `Artist radio`, `Keypad guide`, `Show notes`).
- **Trailing** marks forward motion or a commit: `SideAction.forward`'s arrow (`Continue`,
  `Sign in`, `Continue without an account`), and the check on `Save`, `Create` and `Done`.
- **Text-only** is deliberate where no glyph names the action: confirmations, notices, `Help`, and
  the muted `Skip setup` option.

A non-directional glyph never rides `SideAction.forward` just to be shown: that factory forces
`iconAtEnd`, so `About` is a raw `SideAction` with `motion = Forward` and a leading `Info` instead.
`OptionsBuilderTest` pins the leading placement of the shared factories.

## Shape and the two squares

The contract's shape rule is applied literally. What follows is only what Sidetrack's screens do
with it:

- **The squares in the app are** the stateful controls beside Back (Now Playing's Save square, which
  is the like or the Save-to door by account, Shuffle, the sleep timer), the prompt's close square,
  and a row's gutter. Nothing else.
- **Sidetrack publishes no `trailingActions`.** The search field's clear is the case that taught
  this: as a grey square in the bar it meant "this changes nothing". An edit that would be a square
  in the bar is a labelled Options entry instead — `Clear query`, red and last, next to Now
  playing — and Backspace clears without leaving the field.
- **The play tile is a container, not a bar action.** It stays green while paused because it shows
  the player's commit, not a transient state. It shares the one affirmative green with an engaged
  Shuffle or Repeat.

**Sidetrack's one-destination screens** are Library's `Search`, Settings' `About`, the artist
pages' `Artist radio`, Search results' `Edit`, the podcast page's `Read full show notes`, and
the layout picker's `Keypad guide`. A deep settings page is a leaf and keeps Back alone.
`artistRadioAction`, `keypadGuideAction`, `showNotesAction` and `editSearchAction` are the factories
for this bar, next to the Options ones. The button steps aside while a row bar is showing.

**Sidetrack's failure case:** Search on a Library whose category did not load would lead to an empty
search, so the page drops Search and keeps Back and `Try again`. The action returns with the page.

## Tone: where Sidetrack applies the contract

The contract's split is: on a bar, tone says what the press **does**; on a container, tone says what
the thing **is**. Sidetrack's applications:

- **Membership is one family.** Green while the press adds, red while it removes. `Save`/`Unsave`,
  `Follow`/`Unfollow` and `Save to` are therefore one family: the first two are the same act in its
  two directions, and `Save to` is the odd one only because it opens a target list instead of
  writing on the press, so it takes no direction and stays accent in both states.
- **A screen-bar control keeps the state rule.** Shuffle, the sleep timer and Now Playing's like
  square are squares beside Back and turn green while **on**, because they stay on the screen and
  mirror a state the user can see. Now Playing's Save-to square — the same bar's square for an
  account that can edit playlists — is the exception the membership family already made above: its
  press opens the target list instead of writing, so it takes no direction and stays accent in both
  states, saying the state in words. A row bar is the opposite: acting on it either writes a
  collection or removes the row, so it is coloured by the press.
- **Every membership removal the row bar offers is offered back** in the restore window, so red
  never has to carry "this can come back" alone.
- **One container exception each way.** Home's queue square is one of the page's three anchors,
  sitting beside the accent Library/Search bar, so it wears the accent (`TileTone.Accent`). No other
  container may; a second accent tile would read as a second anchor. The Account page's **Sign out**
  row is the one container coloured by its press instead of its state (`ItemColour.Destructive`),
  because it is the page's own destructive action and nothing else on the page says so. It still
  asks in the bar before it writes. A list-wide maintenance edit stays a menu entry instead
  (`Clear cache` in Settings' Options): the Account page's subject *is* signing out, while
  Settings' subject is its preferences.
- **The sleep timer says its state twice:** the square turns green *and* renames itself, so a
  reader who cannot see the tint still hears that a countdown is running.

**Options order in Sidetrack:** destinations first, the list-wide control last, Now playing at the
end, destructive always last.

## Prompts: where Sidetrack applies the contract

The three prompt kinds and the close-square rule are Sidekit's. Sidetrack's specifics:

- **Restore labels name the act and the kind**, never the item: `Restore queue`, `Restore track`,
  `Restore playlist`, `Restore history`, `Restore search history`. The content description carries
  the name ("Restore Night Signals to history"). The window is five *visible* seconds
  (`UndoWindow`, paused while the screen is away); the queue-replaced offer is the one exception at
  eight, because it outlives the screen that raised it. A confirmation pauses a live restore window
  rather than letting it burn behind the question.
- **Sidetrack's one creation case stays a notice.** Adding a track to a playlist reports "Added
  track to playlist" rather than offering a way back, because the way back would itself be a
  destructive action wearing a safety label.
- **Two restore semantics stay named.** Most edits are applied immediately and the restore replays
  the inverse; the playlist delete is deferred, so `Restore playlist` cancels a write that has not
  happened yet, and the close square commits it. Removing a row from a playlist cannot be restored
  by any provider, so it is a confirmation, not an offer (`provider-capabilities.md`).
- **Two edits deliberately raise nothing.** A queue reorder ends with Done, so the mode's own commit
  is the confirmation. Removing one search term is a notice, not an offer: the term is one keystroke
  to type again. A playlist rename raises no offer either: it is part of the editor's draft until
  Save.
- **A replaced queue is offered back.** A page's Play tile and `Play shuffled` can throw away a
  queue the user lined up, so `PlaybackDriver.play` keeps the outgoing queue for
  `QUEUE_REPLACED_UNDO_MS` and the bar shows `Restore queue | ✕` (`queueReplacedActions`). The
  offer expires; it is withdrawn by any other play, by the close square, by Back, or when its timer
  runs out, so a stale snapshot can never undo a newer choice. A play whose queue had nothing
  upcoming has lost nothing and leaves the bar alone.
- **The cursor's return is `PromptBack`'s second job**, and the reason `RowActionBarState` keeps a
  registry of row requesters by list key (`RowFocusRegistry`). When the edit removed that row for
  good, the row that took its place gets the cursor.
- **Labels come from Sidetrack's own resources**, like every other sentence in the app, so a
  Sidekit `SideAction` never supplies a default that could change language on its own. Adding a
  `values-<language>` file translates the bar with the screen; see [`copy.md`](copy.md) and
  [`decisions.md`](../todo/decisions.md), "Copy lives in resources".

## Now Playing is two options and three controls

Options holds the queue and the item's own shortcut, both labelled. The queue says **Open queue**,
not `Queue`, because on every other screen that word appends the page to the queue and here it
opens the queue screen. The shortcut names what it makes — `Song radio` for a track, `Episode
notes` for an episode. The screen's own bar holds Back, Save and the **sleep timer**, which is a
control and never an entry: it is there whether or not a timer is armed, its tint says on or off,
and its description carries the sentence the screen has no room to print ("Sleep timer, pauses in
23 minutes").

**Save is the like square where the account cannot edit playlists, and the Save-to square where it
can.** Both write Liked Songs first, so only one of them can be the bar's second slot. The old rule
made it the like, because a like on Now Playing is the one gesture a player has to have in one
press, and pairing the square with a `Save to` entry would have put the page's two Membership paths
back on one item — the thing the page replaced. But the like only ever wrote Liked Songs, and the
playlists waited two taps deep: Options → `Open queue` → the current row's gutter. An account that
can edit playlists now gets the square that opens the Save-to page itself — the Membership verb the
row and the page already use, accent in both states, its description saying whether the track is
already in Liked Songs — while an account that cannot keeps the one-press like, green while liked,
because for it the page does not exist.

The timer spent a while as words on the body — a status row, then a chip between the two times of
the seek row, which bought the cover a band of height and lost the words: at that size, in green, a
paragraph of countdown was decoration nobody read, and it competed with the times for the width a
long track spends. As a square beside Back it says less and says it reliably, and the countdown
itself is on the Sleep timer screen and on Home's overline, where the tile already carries "23 MIN
LEFT".

The album is the cover tile, and in the backdrop layout — where the cover is the background — the
album row between the two times of the seek row, which is also what keeps the album in the keypad's
reach. The slot is the one the timer left, so the row costs the screen no height of its own. The
artist is the creator line under the title in both.

**Now playing is the touch stand-in for the Y key.** The keypad opens Now Playing from every screen
with Y; a touch user has no such key, so a content screen offers the entry, and Options then the
entry is two taps without giving up the screen underneath. Keep it wherever that is the fastest
persistent way in. Drop it where the screen already leads there in one tap — Home's tile, the
queue's current row, song radio's Back and artwork. Settings-like screens do not offer it at all;
they are not music surfaces. Collection pages spend the slot on `Play shuffled` instead.

**The case colour is a page, not a row.** Nine swatches in a grid pushed every setting below them
off Appearance's first screen, so the grid is `SidetrackThemeScreen`, reached from the first row,
which names the active colour as its value (`Theme — Backdrop`) and is the only row a host-backed
install drops along with the write path. Side-by-side values are how Appearance names a choice of
two: the Now Playing layout row reads `Now Playing — Classic` or `Now Playing — Backdrop` instead of
an On/Off that leaves the reader to guess what "On" is.

## Playback has three gestures

Each is one function with one meaning everywhere. The page's two starts — the Play tile and
`Play shuffled` — are options on that page, not a fourth gesture: both replace the queue and both
are offered back.

**The row tap plays now and keeps the queue.** Every row — album, playlist, artist, radio, episode —
starts that item and keeps the tail the user built, so browsing cannot cost them their queue. The
item that was playing did play, so it moves to history: Next carries on with what was lined up
instead of replaying it, and Previous returns to it. The queue keeps the page it came from only
while the tapped row belongs to that page: tapping inside the album that is playing leaves its tile
showing Pause and Repeat context replaying the album, while a row picked from Search or the Library
starts a queue of its own and no page claims it. There is no separate Play row action: a second
"play this now" entry would be a third verb in a two-slot bar.

**Starting the page at a row has no entry.** `Play from here` would be that third verb, so it is
not offered anywhere: a page starts where its Play tile starts, and a row tap plays that row now.
`Play shuffled` is not that verb — it picks the row itself and replaces the page's successor list
with the whole page, so it never expresses "start at row 5 and keep what follows". The one gesture
neither covers — start at row 5 and keep the page's successors — takes the row tap for that row and
`Queue` for what follows, which is two steps but never replaces a queue by accident. A per-row
surface would be the only home the entry could have, and the app has none; revisit this first if one
is ever added for another reason.

**The page's Play tile plays from here.** It starts the page at its first row (or its latest
episode, or the station from the top), the rows after it become Up next and the rows above it become
the way back, most recent first, behind whatever played before. The bar offers it back as
`Restore queue`, and the offer now appears whenever something was lost — a tail *or* a history. A
tap never has to be offered back because it never takes anything away.

**`Play shuffled` is the page's other start.** It picks one row and puts every other row behind it
in random order, so an album or playlist can be shuffled from its own page instead of turning the
queue's mode on and hoping the next start uses it. It is offered on collection pages with more than
one row and never on a station (whose rows are already a mix) or a show (podcasts play in order). It
differs from the queue's Shuffle control in what it describes, not in what it does: the control is a
state of the queue, `Play shuffled` is a start for this page. Turning shuffle off afterwards
restores the page's own order, because the page is the backup. Like the Play tile it replaces the
queue, so it raises the same `Restore queue` offer; unlike it, the whole page is Up next, because a
shuffled list has no "rows above" to walk back up.

**Queue appends without playing.** A row's `Queue` appends that one item; a page's Options `Queue`
appends the whole page, resolving everything behind "See more" first so the queue matches the list
the user sees. Both are one batch commit and both confirm with what landed ("Added 12 tracks to
queue", "Added episode to queue"), because the player itself says nothing.

**A show is the one page whose Queue appends an item.** Its latest episode is all it holds, so both
the show's own row and its Options append that one episode — and both still read `Queue`, like
every other row and page. The difference is stated where the user meets it: the row's description
names the latest episode, and the notice says an episode landed rather than a track. A second verb
(`Queue latest`) only asked the reader to learn a case the notice already explains.

## The Save-to page is one Membership target list

A track row's `Save to` opens a page whose first target is **Liked Songs**, followed by every
playlist whose `PlaylistActions.canAddItems` is true. Liked is a toggle in both directions: picking
it on an already-liked track unlikes it, and the bar offers that removal back as `Restore track`,
like a History row. Where the service can create a playlist, the heading is followed by a
`New playlist` row before the playlists: it is the one target that does not depend on the loaded
page, so it stays offered when the list is empty, failed or still loading, and it opens the create
form with the track already selected as its seed.

Every track list offers the same `Queue | Save to`, the **Liked Songs** list included. Its rows are
all members already, so the page opens with the Liked tile on, and that tile is the way out:
pressing it unlikes the track and raises the same `Restore track` offer, which re-saves it through
the same ensure-saved path, and the row returns to the list if it is taken. A second row verb for
that removal would need a third slot and a second Membership entry, both of which the bar refuses.
Adding to a playlist is a creation and reports a notice instead. The page replaces both the old Like
entry and the old Add to playlist action; a track row therefore has exactly one Membership entry,
not two.

## A playlist the account can edit has one management surface: its editor

The page plays, the editor changes. The page's third header tile is Edit rather than Save, because a
playlist the account owns is already in the library as an object it owns; a read-only playlist keeps
Save, as an album does. Options on the page is therefore just `Queue | Play shuffled`, and
everything about the playlist as an object lives one screen deeper:

- **Draft** — nothing on the page writes as it is pressed. The name and the rows staged for removal
  stay local until `Save` is pressed; leaving the page discards them.
- **Name** — a form field. Done leaves the field so the keypad can walk the rows; `Save` is the only
  press that writes it.
- **Rows** — a row carries no delete glyph. Focusing it with the keypad, or swiping it left like any
  other list row, reveals one red delete gutter; pressing that square asks in the red confirm bar.
  Confirming only takes the row out of the draft, and the cursor lands on the row that took its
  place. Rows only appear when `canRemoveItems` is true.
- **Save** — the bar's forward action, present only while the draft differs from the playlist. It
  writes the name and every staged removal as one batch; a refused step leaves the rest of the
  draft in place. Removal cannot be restored into its original slot by any provider, so there is no
  Undo after Save.
- **Delete** — the editor's one Options entry, red and last. The offer bar holds it open; refusing
  the offer commits the deletion, and so does leaving the editor. A deleted playlist has no page
  left, so the editor closes the playlist's page too.

A playlist that can be renamed but not edited item-by-item shows no rows at all: an editor that
cannot act on them would be a list of inert taps.

## Shared entries and glyphs

One builder per menu kind, one factory per shared entry, so label, icon, shape and tone cannot drift
per screen:

- Options: `ActionBars.kt` — `sidetrackOptions(...)` plus one factory per entry
  (`nowPlayingOption`, `settingsOption`, `aboutOption`, `newPlaylistOption`, `addToQueueOption`,
  `playShuffledOption`, `artistRadioOption`, `openQueueOption`, `songRadioOption`,
  `episodeNotesOption`, `sleepTimerOption`, `deletePlaylistOption`). The screen bar's controls —
  `toggleAction`, `sleepTimerButton` — are squares by design and are not options.
- Row actions: `RowActionBar.kt` — `rowActions(...)` plus one factory per entry.

`OptionsBuilderTest` pins the rules.

**Glyph.** No two entries in the same bar share an icon. `Queue` carries the queue glyph
(`QueueMusic`), so `PlaylistAdd` only ever means a playlist (`New playlist`); the queue and the
track's `Save to` never borrow it. `Play shuffled` carries `Shuffle`, the queue control's glyph:
they never share a bar, and the shared glyph says the one thing they have in common — random order —
while their surfaces say what they act on (an entry starts this page; the square beside Back flips
the queue's mode). The category row is the one noun that reuses the queue glyph: a playlist *is* a
list of tracks, and `PlaylistAdd`'s plus reads as "create" — a verb the cell does not perform.
`Shows` wears `Mic`, not the screen-with-a-play square: a show is heard, and `SmartDisplay` read as
a video player.

**Style.** Action and button glyphs use Material Symbols Rounded **outlined**. The filled `*Fill`
variant is reserved for an active state mark or badge (`FavoriteFill`, `BookmarkFill`,
`ArtistFill`), or for the category/nav-row buttons, which are always filled; it never replaces an
action's outlined glyph just because the item is saved or followed. The two glyphs name **what is
saved**, not which screen is showing: the heart
(`Favorite`/`FavoriteFill`) is Liked Songs — the Save-to tile, a track's `Save to`, the Liked list's
`Unsave`, Now Playing's Save square and the `Liked songs` filter — and the bookmark
(`Bookmark`/`BookmarkFill`) is a saved collection — an album, a playlist, a show, on their rows and
their pages. A like is never a bookmark. A toggle tile fills in its on state
(`likedGlyph`, `savedCollectionGlyph`, `followGlyph`), while row actions and `Save to` stay
outlined; row badges always use the filled glyph because they only appear when the fact holds.
`OptionsBuilderTest` pins the split.

## Known gaps

- Some screens still publish no options and show the grey "No options here" button for a moment:
  Account, Audio quality, Playback, Appearance, Sleep timer, About, Keypad settings, Sign in, the
  service picker, New playlist, Save to, Notes, Artwork. Empty options are only defensible for
  transient states (nothing playing, queue reordering). Settings itself is no longer one of them:
  its Options bar holds the destructive `Clear cache (69 MB)` entry, labelled with the size it
  removes. The Account page spends its one action on a full-width `Sign out` row instead, so its
  Options is empty on purpose.
- "Now playing" is deliberately absent from Home (its tile is one tap), from the collection pages
  (whose Options slot is `Play shuffled`), and from every Settings-like screen. A deep settings page
  — Account, Audio quality, Playback, Appearance, Keypad, Keypad module, About — is therefore three
  or more touch taps from Now Playing, as are New playlist, Save to, Notes opened from a show, and
  Artwork. That is a known cost of keeping a music destination out of a form, and the keypad's Y
  key still covers it.
