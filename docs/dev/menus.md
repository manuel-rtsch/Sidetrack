# Options and row action menus

Sidetrack has one menu primitive: the **Options bar**. A screen publishes a `List<SideAction>`
through `SidekitScaffold(options = …)`; Sidekit's `ChromeState` swaps the action bar to that list
when the user presses the keypad's Options key (or holds it to focus the bar). There are no
Material menus, dropdowns or sheets in the app.

Row gutters publish `RowAction`s into the same action bar. A row has **one** gutter square and
never two: the square opens the bar, and the bar holds the row's two actions, both labelled. The
square itself is `surfaceA4`: a gutter control is the row's affordance, not a state, and the row's
own `surfaceA3` would swallow it. It is the one place a neutral sits a step *lighter* than its
surface; the delete square beside a playlist row keeps the destructive red.

## Three kinds of row action

Every action belongs to exactly one category, decided by what it writes:

1. **Direct** — changes playback or navigation now and persists nothing. It is the **row tap**. The
   one allowed secondary Direct action is an episode's Notes.
2. **Membership** — changes whether the item belongs to one of the user's collections on the
   service: Save/Unsave, Follow/Unfollow, Save to (a track's Liked Songs or a playlist targets).
   Capability-gated by `PlaylistActions` and the service capabilities.
3. **Local** — changes only this app's state for the item: Queue, Move, Remove from queue,
   Remove from history. A playlist's own removal is not a row action: it belongs to the playlist
   editor, so an editable playlist's rows carry the same two verbs as every other list.

A row bar holds **at most two actions, both labelled**, in a fixed order: the **list's own verb
first** (Queue, Move, Notes) and the item's **Membership verb second** (Save, Save to, Follow).
Everyday use comes before management, so the keypad reaches the common action in one step and the
verb that changes a service collection is one step further. **A destructive action is always
last** (`rowActions` refuses a destructive-first bar), because it takes something away and the
focus ring must not land on it first. There is no nested, paged or "More" menu: an action that
does not fit moves to the page or the list's Options; it never gets a sub-level or a third slot.
`RowActionBarTest` pins the cap and the order.

## Rules

**Shape.** A destination is a wide button with its label and glyph, and **no Options entry is a
square**: pressing Options never asks the user to read a row of icons. A wide button is given two
lines, so a longer label wraps instead of truncating — "Open queue" and "Episode notes" both read
in full beside the close square. A square belongs to a *control*, not a choice: the stateful toggles
beside Back (Save, Shuffle, Now Playing's sleep timer) and the close square are the only squares in
the app. The entries that once needed a square are gone: the playlist page's Rename and Delete moved
to the playlist editor, whose Rename became the draft's Save and whose Delete keeps its label as the
bar's only entry.

That label is not negotiable, because it is the only non-destructive way to append a whole page:
the Play tile replaces the queue, a row tap plays that row now, and a row's `Queue` appends one item.
Trading the page's `Queue` for two wider labels would cost the gesture and buy nothing the squares'
content descriptions do not already say; Save and Delete are management edits a user makes once.

**No screen publishes `trailingActions`.** Sidekit appends that zone to whichever bar is showing, so
a screen's square reappears beside the Options close square and the bar shows two of them. The
search field's clear is the case that taught this: it was a grey `Close` square that discarded the
draft, sitting in a bar where that glyph and tone mean "this changes nothing". An edit that would
be a square in the bar is a labelled entry in Options instead — `Clear query`, red and last, next to
Now playing — and the keyboard's Backspace clears without leaving the field at all.

**Tone.** Accent for every live option that writes nothing — "an option is live wherever it leads",
so tone says what it does, never how far it travels. **One rule for every Membership action:** green
(`Secondary`) while the press **adds** the item to a collection, red (`Destructive`) while it
**removes** it. `Save`/`Unsave`, `Follow`/`Unfollow` and `Save to` are therefore one family: the
first two are the same act in its two directions, and `Save to` is the odd one only because it
opens a target list instead of writing on the press, so it takes no direction and stays accent in
both states. Grey is left to the close square, notices, undo and Cancel.

A screen-bar control (Shuffle, Save on Now Playing, the sleep timer) is a square beside Back and
keeps its own rule — green while **on** — because it stays on the screen and mirrors a state the
user can see. A row bar is the opposite: acting on it either writes a collection or removes the row,
so it is coloured by the press. Red never has to carry the "this can come back" message alone: the
undo window says it, and every membership removal the row bar offers is offered back the same way.

**Two classes, one green.** A bar and a container answer different questions, and that split is the
whole scheme. A bar (the screen bar, a row bar, a prompt) has no shape of its own to say "press
me", so its colour says what the press **does**: accent while live, green while it adds or while a
square is on, red when it takes something away, grey when it changes nothing. A container (a tile, a
chip, a settings row) is already obviously pressable, so its colour says only what it **is**:
`TileTone.Neutral` while off, `TileTone.Active` (green) while on, selected, saved or followed,
`TileTone.Muted` while disabled. A container does not use accent: a grey tile reads idle, not dead.
That is why an off Shuffle in the queue bar is accent while an off Save tile on a page is neutral —
different surfaces, different question. The one exception is Home's queue square: it is one of the
page's three anchors, sitting beside the accent Library/Search bar, so it wears the accent
(`TileTone.Accent`) rather than a state tone. No other container may; a second accent tile would
read as a second anchor.

The **Sign out** row on the Account page is the one container coloured by its press instead of its
state: `ItemColour.Destructive`, because it is the page's own destructive action and nothing else on
the page says so. It still asks in the bar before it writes. A list-wide maintenance edit stays a
menu entry instead (`Clear cache` in Settings' Options): the Account page's subject *is* signing
out, while Settings' subject is its preferences.

Green means one thing on both: the affirmative state, or the press that commits it. The play tile
(`TileTone.Play`) and an engaged Shuffle or Repeat (`TileTone.Active`) therefore share the same
green, and a transport toggle never invents a second "on" tone. Green is never a navigation
colour: the pagination footer (`More …`), a terminal row and Home's queue tile are destinations and
wear the ordinary row surface. The play tile is the one container that shows a role instead of a state, because it is
the player's commit; it stays green while paused.

A row bar has no state to show, only a press, and that is why its two directions are two colours.
The page tile an action mirrors keeps the state tone (`Saved`, `Following`, green) because it stays
in place while the value changes; the row bar asks "what happens if I press this?" and answers in
`Save`-green or `Unsave`-red. Neither surface borrows the other's rule.

**Order.** Destinations first, the list-wide control last, Now playing at the end. Destructive
entries sort last in both menus.

**One destination may sit beside Back.** A screen whose own next step is a *place* — Library's
`Search`, Settings' `About`, the artist pages' `Artist radio`, Search results' `Edit search`, the
podcast page's `Read full show notes`, the layout picker's `Keypad guide` — puts that destination
in the bar, wide and labelled, not in Options. The keypad then reaches the page's own step in one
press instead of two, which is the whole reason the button exists. Two rules keep it honest: it is
**one** destination, never a row of them (a bar of destinations is a menu, and menus are Options),
and it never displaces Back. A screen with no such step keeps Back alone rather than inventing a
second button: a deep settings page (Audio quality, Appearance, Keyboard, Keypad layout, About,
Licences, Changelog, the sleep timer) is a leaf, and a leaf's only true action is the way out.
`artistRadioAction`, `keypadGuideAction`, `showNotesAction` and `editSearchAction` are factories for
this bar, next to the Options ones. The button steps aside while a row bar is showing, because a
row bar replaces the screen bar rather than sharing it.

**Two buttons on a page that failed.** A screen showing a load failure keeps Back and swaps its own
action for `Try again`; it does not keep both. Three buttons would put a second dead end beside the
one being read — Search on a Library whose category did not load leads to an empty search — and the
keypad would have one more place to land that cannot help. The action returns with the page, so a
retry that works leaves the bar as it was. In-flight and empty are not failures: they keep their
normal bar, since both still have somewhere to go.

**The case colour is a page, not a row.** Nine swatches in a grid pushed every setting below them
off Appearance's first screen, so the grid is `SidetrackThemeScreen`, reached from the first row,
which names the active colour as its value (`Theme — Backdrop`) and is the only row a host-backed
install drops along with the write path. Side-by-side values are how Appearance names a choice of
two: the Now Playing layout row reads `Now Playing — Classic` or `Now Playing — Backdrop` instead of
an On/Off that leaves the reader to guess what "On" is.

**Now playing is the touch stand-in for the Y key.** The keypad opens Now Playing from every screen
with Y; a touch user has no such key, so a content screen offers the entry, and Options then the
entry is two taps without giving up the screen underneath. Keep it wherever that is the fastest
persistent way in. Drop it where the screen already leads there in one tap — Home's tile, the
queue's current row, song radio's Back and artwork. Settings-like screens do not offer it at all;
they are not music surfaces.

**A collection page is the one screen that drops the entry without that shortcut.** An album,
playlist or station page leads to Now Playing through the now-playing notice after any start and
through the queue's current row one Options away, so the slot buys nothing. It spends the slot on
`Play shuffled` instead — a start the page cannot otherwise express, because the Shuffle control in
the queue bar describes the queue the user built, not the list being read. `OptionsBuilderTest`
pins both entries.

**Toggle state** is expressed twice: tone change *and* label/content description. A colour-only
state is invisible — the sleep timer's square turns green *and* renames itself, so a reader who
cannot see the tint still hears that a countdown is running.

**Now Playing is two entries and three controls.** Options holds the queue and the item's own
shortcut, both labelled. The queue says **Open queue**, not `Queue`, because on every other screen
that word appends the page to the queue and here it opens the queue screen. The shortcut names what
it makes — `Song radio` for a track, `Episode notes` for an episode. The screen's own bar holds
Back, Save and the **sleep timer**, which is a control and never an entry: it is there whether or
not a timer is armed, its tint says on or off, and its description carries the sentence the screen
has no room to print ("Sleep timer, pauses in 23 minutes").

**Save is a toggle here, not a way into the Save-to page.** Both write the same thing, so only one
of them can be the bar's second slot: the square likes the playing track in place, while the page
exists to choose among playlists and would cost a navigation away from what is playing. A like on
Now Playing is the one gesture a player has to have in one press, and pairing the square with a
`Save to` entry would put the page's two Membership paths back on one item — the thing the page
replaced. Playlist targets stay reachable: Options → `Open queue` → the current row's gutter.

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

**Shared entries.** One builder per menu kind, one factory per shared entry, so label, icon, shape
and tone cannot drift per screen:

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
the queue's mode). The category row is the one noun that reuses the queue glyph:
a playlist *is* a list of tracks, and `PlaylistAdd`'s plus reads as "create" — a verb the cell does
not perform. `Shows` wears `Mic`, not the screen-with-a-play square: a show is heard, and
`SmartDisplay` read as a video player. The two glyphs name **what is saved**, not which screen is
showing: the heart (`Favorite`) is Liked Songs — the Save-to tile, a track's `Save to`, the Liked
list's `Unsave`, Now Playing's Save square and the `Liked songs` filter — and the bookmark
(`Bookmark`/`BookmarkBorder`) is a saved collection — an album, a playlist, a show, on their rows
and their pages. A like is never a bookmark.

A row or a tile may pair a glyph with its opposite (`Bookmark`/`BookmarkBorder`,
`Artist`/`ArtistBorder`); a control beside Back does not, because Sidekit ships no outline heart.
Now Playing's Save is therefore the heart in both states, and says on or off the way the sleep
timer and Shuffle do: tone, plus a description that names the state ("Add Afterglow to Liked
Songs" / "Afterglow is in Liked Songs"). `OptionsBuilderTest` pins the split.

**A playlist the account can edit has one management surface: its editor.** The page plays, the
editor changes. The page's third header tile is Edit rather than Save, because a playlist the
account owns is already in the library as an object it owns; a read-only playlist keeps Save, as an
album does. Options on the page is therefore just `Queue | Play shuffled`, and everything about the
playlist as an object lives one screen deeper:

- **Draft** — nothing on the page writes as it is pressed. The name and the rows staged for
  removal stay local until `Save` is pressed; leaving the page discards them.
- **Name** — a form field. Done leaves the field so the keypad can walk the rows; `Save` is the
  only press that writes it.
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

**A row bar is always labelled.** Two actions earn their space from the gesture that opened them,
so the bar never becomes a row of icons; the close square is the only square in it.

Playback has three gestures, and each of them is one function with one meaning everywhere. The
page's two starts — the Play tile and `Play shuffled` — are options on that page, not a fourth
gesture: both replace the queue and both are offered back.

**The row tap plays now and keeps the queue.** Every row — album, playlist, artist, radio, episode —
starts that item and keeps the tail the user built, so browsing cannot cost them their queue. The
item that was playing did play, so it moves to history: Next carries on with what was lined up
instead of replaying it, and Previous returns to it. The queue keeps the page it came from only
while the tapped row belongs to that page: tapping inside the album that is playing leaves its tile
showing Pause and Repeat context replaying the album, while a row picked from Search or the Library
starts a queue of its own and no page claims it. There is no separate Play row action: a second
"play this now" entry would be a third verb in a two-slot bar.

**Starting the page at a row has no entry.** `Play from here` would be that third verb, so it is not
offered anywhere: a page starts where its Play tile starts, and a row tap plays that row now.
`Play shuffled` is not that verb — it picks the row itself and replaces the page's successor list
with the whole page, so it never expresses "start at row 5 and keep what follows". The one
gesture neither covers — start at row 5 and keep the page's successors — takes the row tap for that
row and `Queue` for what follows, which is two steps but never replaces a queue by accident. A
per-row surface would be the only home the entry could have, and the app has none; revisit this
first if one is ever added for another reason.

**The page's Play tile plays from here.** It starts the page at its first row (or its latest
episode, or the station from the top), the rows after it become Up next and the rows above it become
the way back, most recent first, behind whatever played before. The bar offers it back as
`Restore queue`, and the offer now appears whenever something was lost — a tail *or* a history. A
tap never has to be offered back because it never takes anything away.

**`Play shuffled` is the page's other start.** It picks one row and puts every other row behind it
in random order, so an album or playlist can be shuffled from its own page instead of turning the
queue's mode on and hoping the next start uses it. It is offered on collection pages with more than
one row and never on a station (whose rows are already a mix) or a show (podcasts play in order).
It differs from the queue's Shuffle control in what it describes, not in what it does: the control
is a state of the queue, `Play shuffled` is a start for this page. Turning shuffle off afterwards
restores the page's own order, because the page is the backup. Like the Play tile it replaces the
queue, so it raises the same `Restore queue` offer; unlike it, the whole page is Up next, because a
shuffled list has no "rows above" to walk back up.

**Queue appends without playing.** A row's `Queue` appends that one item; a page's Options `Queue`
appends the whole page, resolving everything behind "See more" first so the queue matches the list
the user sees. Both are one batch commit and both confirm with what landed ("Added 12 tracks to
queue", "Added episode to queue"), because the player itself says nothing.

**A show is the one page whose Queue appends an item.** Its latest episode is all it holds, so both
the show's own row and its Options append that one episode -- and both still read `Queue`, like
every other row and page. The difference is stated where the user meets it: the row's description
names the latest episode, and the notice says an episode landed rather than a track. A second verb
(`Queue latest`) only asked the reader to learn a case the notice already explains.

**The Save-to page is one Membership target list.** A track row's `Save to` opens a page whose
first target is **Liked Songs**, followed by every playlist whose `PlaylistActions.canAddItems` is
true. Liked is a toggle in both directions: picking it on an already-liked track unlikes it, and
the bar offers that removal back as `Restore track`, like a History row. Where the service can
create a playlist, the heading is followed by a `New playlist` row before the playlists: it is the
one target that does not depend on the loaded page, so it stays offered when the list is empty,
failed or still loading, and it opens the create form with the track already selected as its seed.

Every track list offers the same `Queue | Save to`, the **Liked Songs** list included. Its rows are
all members already, so the page opens with the Liked tile on, and that tile is the way out: pressing
it unlikes the track and raises the same `Restore track` offer, which re-saves it through the same
ensure-saved path, and the row returns to the list if it is taken. A second row verb for that removal
would need a third slot and a second Membership entry, both of which the bar refuses. Adding to a
playlist is a creation and reports a notice instead. The page replaces both the old Like entry and
the old Add to playlist action; a track row therefore has exactly one Membership entry, not two.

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

The artist page carries `Artist radio` in its own bar (see "One destination may sit beside
Back"), and the catalogue page beside it does the same, so the artist row's `Artist radio` slot and
the page's button name the same station.

The artist row lost its first slot for a while, when artist radio was said to belong only to the
artist page. That left the one row whose bar was a single button wide, and radio was one destination
on the page but no verb on the row that leads there. `Radio | Follow` restores the shape every other
media row has, and `artistRadioRowAction` was still waiting for it. A service that builds no
stations keeps `Follow` alone (Album, playlist and show rows do the same when they cannot save), and
a service that can do neither leaves the row without a gutter rather than with an empty bar.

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

**Every prompt is one bar: a decision on the left, a close square on the right.** There are three
kinds, told apart by tone, all built in `PromptBars.kt`:

- **Restore** — the edit is applied and can be taken back. The theme accent
  (`ActionTone.Primary`), `SidekitIcon.Undo`, rising in place (`ActionMotion.Up`), labelled with
  the inverse: "Restore queue", "Restore track", "Restore playlist", "Restore history",
  "Restore search history". Never the bare word "Undo": Undo
  is the mechanism, the button says the act. One verb everywhere — what comes back is always
  *restored*, so the button only has to name its object.
  The label names the **kind of thing**, never the item: a track title long enough to fill the slot
  would either truncate mid-word or push the close square off, and the user already knows which row
  they just acted on. The content description carries the name ("Restore Night Signals to history"),
  because it is spoken to someone who is not looking at the list. The deferred playlist delete's
  description adds that the deletion is cancelled.
- **Confirm** — the edit can never be taken back, so it is asked *before*: `Clear cache?`,
  `Sign out?`. Red (`ActionTone.Destructive`), the action keeps its own glyph, and the question
  mark is where "are you sure" lives now that Cancel has lost its word.
- **Notice** — nothing to decide, only to read: `Added track to playlist`, `Removed search term`, or a
  failure. Never after a confirmation (see below). Grey wherever the kind is neutral, and the message is the slot.

Tone follows what the press does, never how loud the bar is: accent for the restore, red for the
confirmation that cannot be taken back, grey for notices and for the close square. Grey is not a
choice, so the bar never shows two buttons of equal weight — restoring must look unlike closing.

**The cursor comes back with the bar.** A prompt remembers the element the user was on before it
took the cursor, and returns there when it closes, whichever way it ended: refusing a restore, a
window running out, or answering a question. When the edit removed that row for good, the row that
took its place gets the cursor, so the keypad is never left on a bar that is gone. This is
`PromptBack`'s second job, and the reason `RowActionBarState` keeps a registry of row requesters by
list key (`RowFocusRegistry`).

The close square **never changes the world**. In a restore the edit stays; in a confirm nothing has
happened yet; in a notice it only goes away. That is why one glyph accepts in one bar and cancels in
the next: it always means "take this bar away". The cursor lands on it in all three, so Enter is
always the press that changes nothing, and Left is the one step to the decision — no walking the
list again. The Back key does the same and stays on the page; it never performs the prompt and never
leaves the screen. Labels come from Sidetrack's own resources, like every other sentence in the app,
so a Sidekit `SideAction` never supplies a default that could change language on its own. Adding a
`values-<language>` file translates the bar with the screen; see [`copy.md`](copy.md) and
[`decisions.md`](../todo/decisions.md), "Copy lives in resources".

**A confirmation answers itself.** The question already named the act and the list or the number
changes in front of the user, so nothing follows a confirmed red press: no `Cache cleared`, no
`Removed X from Y`. A second receipt for one act reads as doubt. Only the *failure* case still
speaks, because that is the one outcome the question could not promise.

**Restore is for destructive edits only.** Removing, clearing or deleting something the user can see
is offered back; creation is not. Adding a track to a playlist reports "Added track to playlist" as a
notice, because the way back would itself be a destructive action wearing a safety label.

The bar shows one prompt at a time. A restore window is five *visible* seconds (`UndoWindow`, paused
while the screen is away); the queue-replaced offer is the one exception at eight, because it
outlives the screen that raised it. A confirmation is not a bar occupant but a mode: it outranks a
notice and pauses a live restore window rather than letting it burn behind the question.

Two restore semantics exist and stay named as such: most edits are applied immediately and the
restore replays the inverse; the playlist delete is deferred, so "Restore playlist" cancels a write
that has not happened yet, and the close square commits it. Removing a row from a playlist cannot be
restored by any provider, so it is a confirmation, not an offer (`provider-capabilities.md`).

Two edits deliberately raise nothing. A **queue reorder** ends with Done, so the mode's own commit
is the confirmation: an offer after it would ask the user to doubt a decision they just made twice.
**Removing one search term** is a notice, not an offer: the term is one keystroke to type again, and
the bar has already said it went. A **playlist rename** raises no offer either: it is part of the
editor's draft until Save, so the page itself is the way back before the write happens.

**A replaced queue is offered back.** A page's Play tile and `Play shuffled` can throw away a
queue the user lined up, so `PlaybackDriver.play` keeps the outgoing queue for
`QUEUE_REPLACED_UNDO_MS` and the bar shows `Restore queue | ✕` (`queueReplacedActions`). It is the
offer's usual shape, and the label does what the scene cannot: the replaced queue is nowhere on
screen, so the button names it. Undo puts the snapshot back and resumes the item that was playing
at the offset it left off; the album track stays in the history it earned. The offer outranks the
now-playing confirmation, because it expires and the confirmation is decoration, and a notice still
outranks it both. It is withdrawn by any other play, by the close square, by Back, or when its
timer runs out, so a stale snapshot can never undo a newer choice. A play whose queue had nothing
upcoming has lost nothing and leaves the bar alone.

## Known gaps

- Some screens still publish no options and show the grey "No options here" button for a moment:
  Account, Audio quality, Playback, Appearance, Sleep timer, About, Keypad settings, Sign in, the
  service picker, New playlist, Save to, Notes, Artwork. Empty options are only defensible for
  transient states (nothing playing, queue reordering). Settings itself is no longer one of them:
  its Options bar holds the destructive `Clear cache (69 MB)` entry, labelled with the size it
  removes. The Account page spends its one action on a full-width `Sign out` row instead, so its
  Options is empty on purpose.
- "Now playing" is deliberately absent from Home (its tile is one tap), from the collection pages
  (whose Options slot is `Play shuffled`), and from every Settings-like screen. A deep settings page — Account, Audio quality, Playback, Appearance, Keypad, Keypad module, About — is
  therefore three or more touch taps from Now Playing, as are New playlist, Save to, Notes
  opened from a show, and Artwork. That is a known cost of keeping a music destination out of a
  form, and the keypad's Y key still covers it.
