# Save actions audit

Status: audit and proposal only. No behaviour has changed. As of 2026-11-29 there are two
arrangements below — the original in “Proposed row menus”, and a revision in “Review 2026-11-29”
that keeps Play. The revision is the recommendation; neither is decided.

The goal is to move track Save out of Now Playing, keep every contextual row menu to at most
two actions, and find a home for the actions that no longer fit. The review at the end of this
document refuses both premises — Save staying where it is, and the two-action cap — so read the
goal as the audit’s opening position, not the agreed one.

## What exists today

| Item | Control | Location |
| --- | --- | --- |
| Track | Save / Saved toggle | Now Playing action bar (`NowPlayingScreen.kt`) — the only place |
| Album, playlist, show | Save tile | Item page header (`CollectionScreen.kt`, `PodcastScreens.kt`) |
| Song radio | Save tile | Radio page header |
| Artist | Follow tile | Artist page header (`ArtistScreen.kt`) |
| Add to playlist | Row action | Track rows only (`TrackRow.kt`) |

Track Save is in one weak position; Add to playlist is in one kind of position. Moving Save out of
Now Playing effectively swaps the two.

## Current row menus

| Row | Actions | Count |
| --- | --- | --- |
| Track · Search, Artist, Liked | Add to queue, Add to playlist | 2 |
| Track · album | Play, Add to queue, Add to playlist | 3 |
| Track · editable playlist | Play, Add to queue, Remove | 3 |
| Track · radio | Play, Add to queue, Add to playlist | 3 |
| Queue row | Move, Remove | 2 |
| History row | Add to queue, Remove | 2 |
| Episode row | Add to queue, Notes | 2 |
| Album, playlist, show, artist row | one action | 1 |

Adding Save to Search makes three, so Add to playlist has to leave the row menu.

## Proposed rule

A contextual row menu shows at most **two labelled actions**:

1. Save/Unsave/Follow for anything saveable.
2. The verb that belongs to that list, not to the item’s page.

## Proposed row menus

| Row | Action 1 | Action 2 |
| --- | --- | --- |
| Track · Search, Artist, album, radio, read-only playlist | Save / Unsave | Add to queue |
| Track · Liked Songs | Unsave (destructive) | Add to queue |
| Track · editable playlist | Save / Unsave | Remove from playlist |
| Track · Queue | Save / Unsave | Remove from queue |
| Track · History | Save / Unsave | Remove from history |
| Episode | Add to queue | Notes |
| Album, playlist, show row | Save / Unsave | Add to queue / Add latest |
| Artist row | Follow / Unfollow | Artist radio |

## What moves out

- **Add to playlist → Now Playing action bar**, replacing Save. It stays service-gated. The cost is
  that a track must be current before it can be added to a playlist.
- **Play → out of row menus.** The row tap still plays in context. What is lost is “play this one
  now without replacing the queue.”
- **Move → out of queue rows.** The queue already has a reorder mode; Move duplicated it.
- **Per-track Add to queue** leaves editable playlists, History and Queue. Page Options still adds
  the whole playlist or collection, and History entries can be replayed into the queue.

## Now Playing

- Remove the Save `toggleAction`.
- Put **Add to playlist** in the action bar beside Back, labelled if it fits, otherwise a
  `PlaylistAdd` square with a content description.
- Options stays Open queue, Song radio or Notes, Sleep timer. If the two-action cap also covers
  Options, drop Sleep timer from Now Playing; Queue already owns it. A playlist page’s
  Rename/Delete would then need another home, so capping row menus first is the smaller change.

## Save behaviour

- Add a one-way `saveTrack()` to `SavesController`; keep the existing toggle for Unsave. A row Save
  that calls the toggle could unsave a track whose saved state is still loading.
- Unsave removes the row and shows the existing **Restore track** bar with Undo, the same pattern
  History removal already uses.
- Save shows a success notice such as “Saved Night Signals to Liked Songs”, because the row menu
  closes and no visible tile changes. Failure keeps the existing optimistic rollback and notice.
- Call `onEnsureSaved()` when a gutter opens. It is already plumbed through every screen but is
  currently dead.

## Follow-up when implemented

- `TrackRowGutterTest` currently asserts Save does not exist; `RowActionBarTest` and
  `OptionsBuilderTest` pin the old three-square and Now Playing Save behaviour.
- `docs/menus.md` needs the two-action rule, the new owners for Save and Add to playlist, the
  changed row-tap/Play relationship, and an updated note on saving from History.
- Re-record screenshots for the Now Playing action bar and the affected row menus.

## Open decisions

These belong to the original proposal; the revision below dissolves the third and sharpens the
second.

- Does the two-action cap apply only to row menus, or also to the Options menu?
- Should album, playlist, show and artist rows carry Save/Follow, or keep those on their page
  tiles only?
- On collection pages, drop Play or drop per-track Add to queue? Dropping Play is recommended;
  keeping it preserves “play now without replacing the queue.”

## Review 2026-11-29: the row bar is the wrong shelf

No code has moved. The tree is unchanged from the audit above: **Save is still Now Playing-only**,
there is still no `saveTrack()` on `SavesController`, `onEnsureSaved` is still dead plumbing,
`TrackRowGutterTest` / `RowActionBarTest` / `OptionsBuilderTest` still pin today’s behaviour, and
`docs/menus.md` still describes the current app. This section records why the first proposal was
**not** adopted and what replaces it. It is a note to continue from, not a decision.

### The objection

Dropping Play from row menus is not acceptable. “Play this one now, with the queue resuming
where it was once the track ends” is a need users act on constantly, and the row tap does not
cover it — the tap plays in collection context, which is a different play on purpose (`menus.md`,
“A row tap and a row action are two different plays”).

### What the code actually constrains

- The contextual bar holds **at most three squares plus the close square** (`RowActionBar.kt`,
  `RowActionBarState`). Three is a document convention and a width judgement, not a hardware limit.
- Every row gutter is `squares = 1` today; `GutterRow` already takes an arbitrary `squares` count
  and sizes the gutter as `square * squares + gaps`. Nothing uses more than one.
- A gutter square that **is** an action, rather than opening the bar, already exists: the episode
  row’s square in `GutterMediaRow` is a direct Add to queue, green, no bar involved.
- `TrackRow.kt` states that leaving Save page-only was deliberate: “a membership toggle with a
destructive direction, and Now Playing already owns it.”

### The diagnosis

Row actions answer three different questions, and all three currently compete for one strip:

| Question | Actions |
| --- | --- |
| Playback now | Play |
| Membership | Save / Unsave, Follow |
| This list | Add to queue, Add to playlist, Remove, Move |

Adding Save to that strip forces something out, and Play is the wrong thing to lose. But the
premise can also be refused: Save does not have to come *out* of Now Playing. Now Playing Save is
saving the one track on screen, which is not a weak position. The real gap is that a row in Search
cannot be saved without opening its album or playing it — and that is an argument for **adding** a
path, not for moving one.

### The proposed arrangement (revision)

Two gutter squares on track rows; the bar keeps what it has.

| Zone | Holds | Kind |
| --- | --- | --- |
| Gutter · square 1 | Save / Unsave, direct, one press, state in tone **and** glyph | Membership |
| Gutter · square 2 | Meatball → the bar: Play, Add to queue, Add to playlist / Remove | Playback now + this list |
| Bar | unchanged from today | — |

What it changes: nothing leaves any menu, on any page; Add to playlist stays on rows as well as
Now Playing; a row Save costs one press instead of the two the first proposal implies; the
“at most two labelled actions” rule never has to exist; three-square rows keep their squares.

What it costs, and these are the reasons to think harder before adopting it:

1. **The keypad gains one focus stop per track row.** The gutter is one square and one stop by
   design; a second square means Right-arrow has two steps on every row and a swipe reveals a
   wider strip. For a keypad-first app this is the real price, not the row width.
2. Row content narrows by one square whenever the gutter is open, on every track row.
3. `menus.md`’s “a row has one gutter trigger … the row itself never grows a second square” is
   rewritten, and `TrackRowGutterTest` gains assertions rather than losing them.

### Alternatives considered and set aside

- **Four squares in the bar.** Cheapest code, but four glyph-only squares is a memory test and it
  throws away the readability the two-action cap was chasing. Fallback only, if a two-square gutter
  proves infeasible.
- **Page the bar** — meatball opens three, the last is More, a second page follows. Keeps the bar
  shape but invents a fourth meaning for a square in a vocabulary that deliberately gives the close
  square exactly one.

### What survives either arrangement

- One-way `saveTrack()`; the toggle stays for Unsave only.
- `onEnsureSaved()` when a gutter opens, still currently dead.
- Optimistic rollback and the failure notice.
- Unsave removes the row and shows **Restore track** with Undo; Save shows a success notice.
- `docs/menus.md`, `TrackRowGutterTest`, `RowActionBarTest`, `OptionsBuilderTest` and the affected
  screenshots all move whichever way this goes.

### Where to continue

- Decide between the original proposal and the revision above; if the revision wins, rewrite this
  document around it rather than appending a third section.
- The Options-cap question is untouched by the revision and still open.
- The collection/artist-row question gets sharper under the revision: with Save living in the
  gutter, an album, playlist or show row would carry a Save square rather than a Save entry, which
  costs the same keypad stop as a track row and buys the same one-press save.
- New question, if the revision wins: is Save a direct gutter square or a bar entry? The answer is
  what decides whether the keypad stop is worth paying.
