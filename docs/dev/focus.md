# Keypad focus in a list

Sidetrack is driven by a D-pad. Every list in the app answers the same three questions the same
way, and answers them in one place: `ui/ListCursor.kt`.

## The cursor

`ListCursorState` is a list's cursor. It holds

- `places` — the layout indices the keys may stand on, in the order the keys walk them, declared by
  the list;
- `index` — where the key actually is, published by the items, never guessed;
- `focused` — whether anything in the list holds the key;
- `parking` — false while another owner moves the list (a reorder lift).

A list wires it up in three lines:

```kotlin
val cursor = rememberListCursor(padding, listState, listOf(gutters))
cursor.declare(places)                       // 0..last for the common case
SidekitList(padding, Modifier.listCursorKeys(cursor), state = listState, focusScroll = false) {
    itemsIndexed(rows) { index, row ->
        MediaRow(row, Modifier.then(rememberListItemModifier(cursor, index)), …)
    }
}
```

`rememberListItemModifier` does two things per item: it reports the item's focus back to the cursor
(`placed`) and gives the cursor a `FocusRequester` to reach the item by. An item whose focus is
hand-rolled (a filter chip, a pagination footer) binds its own requester with `ListItemRequester`.

## The rules

**Keys are handled at the list, not at the items.** `Modifier.listCursorKeys` intercepts Up/Down
before the focused row sees them, so focus search never runs inside a list: no geometrically
nearest button is chosen for the user, and no scroll moves for a key the list did not handle.

**A step is a place, not an index.** `places` skips whatever is not a place — a section header, the
end-of-list egg — so the key walks the rows the eye sees. Off the end the step stops: the list is
clamped and the key never walks out upward, because nothing above a list may take it.

**The edges differ by press.** A hold and a fresh press mean different things at both ends, and the
same way at each: a hold stops on the first row and on the last, so a run reads as one motion
through the rows; a fresh press at either end is the one that leaves — down to the action bar, and
up onto the chrome above the rows (`topChrome`): the library's category row, a page's header tiles,
a credit line that leads somewhere. Chrome is a place like any other, but it is not part of the run:
a hold never crosses into it and never crosses out of it, so the whole skim stays inside the rows.
The top edge always claims the key either way, so no key can walk the cursor out of a list upward.

**One placement rule.** The item that holds the key is put in its slot: the second slot for a row —
the slot the screen's title leaves free — and the list's own top for the first place, the chrome
that leads the list. A deliberate
step animates there in one beat (`FOCUS_STEP_MS`) so the motion belongs to the row that moved; the
steps of a held key park in the measure pass instead, so the key can never outrun the list.

**Nothing chases a key that left the list.** Parking runs when `index` changes *and* something holds
the key. Focus moving out — back to the bar, up to the top bar after a detail page — parks nothing,
which is what keeps a row from being dragged off the top of the screen after the key has already
gone somewhere else.

**One beat.** `ui/Timing.kt` holds the durations: `FOCUS_STEP_MS` is the step and the glide,
`SETTLE_MS` is how long a row must rest before its gutter square opens, `FOCUS_ANIM_MS` the ring.
A held D-pad repeats slower than one beat and faster than two, which is what separates a scrub from
a deliberate step.

## Reordering

A reorder lift is the one other owner of the list. It sets `parking = false` while the mode is open —
the cursor keeps reporting focus so the row chrome stays right, but it neither takes keys nor parks
rows — and `ReorderLiftScroll` keeps the lifted row on screen. Every reorderable screen calls it: the
lift is the mode's focus target, and a row the list has not built cannot hold the key, so a held
arrow would otherwise walk the row out of the viewport. The cursor comes back with the mode, on the
row that was moved.

## What pins this

| Test | Pins |
| --- | --- |
| `ListCursorTest` | the slot, the glide of a deliberate step, the park of a held run, a hold that stops on the first row and the fresh press that climbs onto the chrome above it, and a list that does not move for a key it does not hold |
| `ListEdgeHoldTest` | both ends of a plain list: a hold stops on the first/last row, a fresh press at the top stays in the list and at the bottom reaches the bar |
| `QueueReorderFocusTest` | the cursor through a reorder mode: entering it, a step inside it, placing and cancelling |
| `LibraryReorderTest` | the library's reorder mode: Order offered only when a list can move, Done, Cancel and Reset, and a run of keys walking the lifted row with the list |

Tests open with `createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))`: Compose
1.13's parameterless rule starts a test in touch mode, where a D-pad press has no focus to move.
