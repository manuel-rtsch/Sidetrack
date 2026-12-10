# Manual Library order

**Status:** Phase 3 complete except the device check; Phase 4 in progress
**Base:** `release/0.5.2` (`8ed916ed`)  
**Branch/worktree:** `feature/library-order` in `Sidetrack-library-order`

## Goal

Let the user choose the order in which rows appear inside a Library category: Liked songs,
Playlists, Albums, Artists and Shows. The order is local to Sidetrack, provider-neutral and
best-effort: it never writes an order back to a service, and provider rows the user has not placed
still follow the service's own order.

This is **row order inside a category**, not:

- the order of the five category buttons (that row is shared with Search and pinned by
  `CategoryOrderTest`),
- the order of tracks inside a playlist, album or show (that is provider-owned content order),
- search-result relevance,
- the playback queue.

## Findings

### The local order mask is the right primitive

No provider has a reorder transport for library rows. The provider capability note already says so
(`docs/dev/provider-capabilities.md`). A persistent local order overlay is therefore the only
provider-neutral way to offer manual order.

The order must be keyed by a stable item identity and applied after the provider has answered. It
must not be applied inside provider modules: providers continue to return their own order.

### The current pagination model cannot carry a reordered list unchanged

The library currently assumes that the visible list is a prefix of the provider stream.

- `LibraryController.open()` collapses an expanded category with
  `page.collapsed(CATALOG_PAGE_SIZE)` (`app/.../LibraryController.kt`).
- `LibraryPage.collapsed()` drops every row past 32 (`app/.../LibraryPage.kt`).
- `LibraryController.loadMoreLibrary()` uses `page.items.size` as the next provider offset.
- `LibraryPage.isExpanded` is derived from `items.size > CATALOG_PAGE_SIZE`.

If a user moves a row from provider page 2 to the top, leaves the category and returns, the first
32 displayed rows can contain that page-2 row while one provider row from page 1 is dropped. The
next Load more then asks for offset `32`, skipping the dropped provider row permanently.

The page size must stay a transport detail. Manual order must not be tied to page boundaries.

### Recommended model: retained source list plus a visible prefix

```text
provider pages -> loaded source list -> order projection -> visible prefix
                  (raw item order)      (mask)            (collapse / Load more)
```

Keep all loaded rows in `LibraryPage.items` in provider order. Add a separate visible count (or
equivalent display projection) and make Load more use the source size, never the displayed size.
Collapsing on entry changes only the visible prefix. Applying the order mask is a pure transform
over the source list.

This allows a row loaded from page 2 to stay visible after re-entry without losing an unseen
provider row, and it keeps the existing "Load more" semantics.

There are two possible implementations:

1. **Preferred:** split `items` (all loaded source rows) from `visibleCount` (32 on entry, grows
   with Load more). `SidetrackUiState.libraryItems` returns the ordered, limited projection.
2. **Smaller first pass:** do not collapse a category while it has a saved order. This preserves
   the offset invariant because every loaded row stays in the display list, but it weakens the
   existing "a list reopens on its first page" policy. It is acceptable only as a temporary
   implementation choice.

### Order semantics for known and unknown items

The mask stores an ordered list of `LibraryEntry.key.encode()` values per category.

When applying the mask to a source list:

- every known item is emitted in mask order;
- every unknown item is attached to its nearest **previous known item in provider order**;
- unknown items before the first known item go to the head;
- if the mask is empty, the provider order is unchanged;
- mask entries that no longer exist in the source are ignored.

This avoids the bad "new items always sink to the bottom" behaviour. With a recency-ordered
provider such as Spotify, a newly saved item should still appear near the top when the service
puts it there.

When the user commits a reorder, regenerate the full order for the currently loaded source list and
save that. Rows loaded later are unknown and use the rule above until the user reorders again.

Best-effort limitations to document:

- a service can reorder its own results between requests;
- an item added on another client may appear near its provider position rather than exactly where
  the user would want it;
- an item removed and re-added can return to its old rank;
- YouTube Music continuation streams can re-rank and repeat rows; de-duplication stays necessary;
- the order is local to Sidetrack and is not visible to the service or another client.

### Row identity must use `LibraryEntry.key`

`mediaRowKey()` only special-cases `MediaItem`; `Album`, `Playlist`, `Artist` and `Show` are
`LibraryEntry` but not `MediaItem`, so they currently fall through to `toString()` in
`app/.../RowKeys.kt`. That is not a stable persisted identity.

Use `(item as? LibraryEntry)?.key?.encode()` for the order mask. Fixing `mediaRowKey()` to handle
`LibraryEntry` first is worth doing in the same change so Compose keys, viewport keys and reorder
lifts all use the same stable identity.

### Account scoping

A mask keyed only by `ServiceId` mixes users if someone signs out of one account and into another
on the same service (especially Jellyfin, Plex and the Subsonic family). Prefer a scope of:

```text
service + server address (when present) + authenticated user id + LibraryFilter
```

If account scoping is too invasive for the first pass, clear the saved order on account change the
same way `AccountController.clear()` clears library pages. Persisting an order across sign-out is
nice, but never at the cost of showing one account's order on another.

### UI reuse is real but not drop-in

`QueueReorderState`, `queueReorderGestures`, `QueueReorderAutoScroll`, the row-band logic and the
keypad bindings are mostly generic. Queue-specific assumptions to remove:

- the current track and Up-next header determine the first reorderable row;
- `StableRowKeys` is built for `MediaItem` rows;
- `ReorderLift` includes the current playback item;
- row translation is drawn in `QueueRow`;
- Options/Cancel/Done wiring lives in `QueueScreen`.

The Library integration also has to decide what happens to:

- the category row at list index 0;
- the Load more footer while reorder mode is active;
- switching category during reorder mode;
- the existing reading position and focus restore;
- touch long-press versus the row's swipe/gutter gestures.

### Scope boundaries

Apply the overlay only to the Library category rows.

Do **not** apply it to:

- Search results, where the service's relevance order is the product;
- collection pages and playlist track lists, where display order and playback order would diverge;
- the category button row, which is shared with Search;
- the queue, which owns its own live order and persistence.

## Open decisions

These need an explicit answer before or during the first implementation chunk. Recommended defaults
are marked.

1. **Account scope.** Use a real account key from the runtime, or clear the order whenever the
   account changes? *Recommended: real account key; clear-on-change as fallback.*
2. **Storage location and format.** Preferences, JSON file or binary `AtomicFile`? *Recommended:
   versioned JSON/binary file under app storage, written atomically, with one namespace per account
   and category.*
3. **Order commit timing.** Persist on every drag step, or keep an in-memory draft and persist on
   Done? *Recommended: draft in memory, persist on Done, restore the previous order on Cancel.*
4. **Reset.** One category reset, reset all, or both? *Recommended: a Reset order action in the
   Library Options while a category has a saved order; no global reset needed initially.*
5. **Unknown-item placement.** Attach unknowns after their provider predecessor, append at the end,
   or put new items at the top? *Recommended: provider predecessor rule above.*
6. **Collapse policy.** Implement the source/visible split, or temporarily skip collapsing ordered
   categories? *Recommended: source/visible split.*
7. **Reorder entry point.** A list-wide Options action, a row action, long press, or both Options
   and long press? *Recommended: Options "Reorder" as the discoverable/keypad path, plus the shared
   long-press gesture if it does not conflict with row swipes.*
8. **Category switching while reordering.** Cancel the mode, commit it, or hide/disable the category
   row? *Recommended: end reorder mode on category switch, with Cancel semantics; do not silently
   commit.*
9. **Load more while reordering.** Disable the footer, or allow append-only loading? *Recommended:
   disable Load more during reorder mode; it reduces index-shift and draft-merge edge cases.*
10. **Refresh while an order exists.** Does a background revalidation keep the saved order and
    reapply it? *Recommended: yes; revalidation changes source rows, never the mask.*
11. **Provider capability flag.** Is this feature always on, or capability-gated? *Recommended:
    always on for supported library sections; it is local UI behaviour, not a service feature.*
12. **Playback consequence.** If a future Library-wide Play action is added, does it follow the
    manual order? *Recommended: yes, because the user sees that order; define it when such an action
    exists.*

## Implementation checklist

Each checkbox is intended to be a reviewable chunk. Do not combine phases unless the change is
purely mechanical.

### Phase 1 — Generalize the reorder UI primitives

Files likely touched: `app/.../ui/QueueReorder.kt`, `app/.../QueueScreen.kt`,
`app/.../QueueRow.kt`, `app/.../QueueReorderBand.kt`, `app/.../RowKeys.kt`, their tests.

- [x] **1.1 Extract a provider-neutral list reorder state.** Rename or wrap `QueueReorderState` so
      it does not assume a queue: the caller supplies the first reorderable list index, the count,
      the row key function and the pitch. Keep queue behaviour unchanged.
- [x] **1.2 Generalize the gesture and auto-scroll modifiers.** Expose list reorder gestures and
      keypad handling without queue-specific names. Verify the long-press threshold and the
      Initial-pass gesture claim still work on a list with row swipes.
- [x] **1.3 Generalize the row-band helper.** It should work with any `firstItem`, not just the
      queue's current-row/header offset. Keep the focus and glide behaviour.
- [x] **1.4 Generalize stable row keys for LibraryEntry rows.** Use `LibraryEntry.key.encode()` for
      `Album`, `Playlist`, `Artist` and `Show`; keep occurrence ranking for lists that legitimately
      contain duplicates. Add a test proving keys are stable when a collection's metadata changes.
- [x] **1.5 Generalize the lift guard.** Make the "reorder may continue" check expressible as a set
      of row keys plus an optional playback identity, or add a library-only lift shape. Queue tests
      must keep their current meaning.
- [x] **1.6 Extract the row draw translation.** Make it possible for any media row wrapper to
      follow `drawTranslation(key)` without moving the queue's translation code into the Library.
- [x] **1.7 Add a shared reorder-mode bar shape.** Cancel/Done, keypad bindings, Back handling and
      focus return should be reusable; the queue keeps its shuffle-commit behaviour as a callback.
- [x] **1.8 Run the queue reorder tests unchanged.** This phase is complete only when the queue
      behaves exactly as before and the new primitives have focused tests.

### Phase 2 — Data model, persistence and pagination

Files likely touched: `core/.../MediaItems.kt` if a new model lives there,
`app/.../LibraryPage.kt`, `app/.../LibraryController.kt`, `app/.../SidetrackUiState.kt`,
`app/.../LibraryStateRules.kt`, a new `LibraryOrderStore`/repository, tests.

- [x] **2.1 Define the order model.** A category order is a list of encoded `LibraryEntry` keys,
      versioned for persistence. Add pure functions for:
      - apply order + provider source -> display order;
      - insert unknown rows by provider predecessor;
      - move a row within the loaded source list;
      - ignore stale keys and detect duplicates.
- [x] **2.2 Define the account/category scope key.** Name the runtime data needed to separate
      accounts and fall back safely when a provider cannot supply an account identity.
- [x] **2.3 Add the store.** Atomic write, corrupt/missing file fallback, version field, and a
      namespace per account and category. Keep the store free of Compose and Android UI types.
- [x] **2.4 Add the source/visible split to `LibraryPage`.** Keep all loaded source rows; make the
      visible count the only thing collapse changes. Update `isExpanded`, `collapsed`, preview
      warming and `withLibrarySaved`/add/remove rules as needed.
- [x] **2.5 Make Load more use the source size.** `loadMoreLibrary()` must request the next provider
      offset from the retained source list, not from the displayed projection. Add a regression
      test for the page-2-row-to-top + leave/return + Load more case.
- [x] **2.6 Apply the order in one projection point.** `SidetrackUiState.libraryItems` (or its
      replacement) returns the ordered visible rows. Provider modules must not change.
      `librarySections`/previews should use the same projection when they are displayed again.
- [x] **2.7 Connect the store to the view model/session.** Load the account's order before the
      first Library paint, update the in-memory draft during reorder mode, persist on Done and
      discard on Cancel. A failed load must fall back to provider order with no user-facing failure.
- [x] **2.8 Handle library membership changes.** Saving an item adds it under the unknown-item rule;
      unsaving removes its key from the mask; a provider removal leaves a stale key that is ignored
      and eventually pruned. Add tests for add/remove while a saved order exists.
- [x] **2.9 Decide and implement reset.** Reset clears one category's mask, returns to provider
      order and persists the clear.
- [x] **2.10 Controller tests.** Cover: no mask, partial mask, new item at provider head, new item
      between known items, stale key, collapse/re-entry, load more after reorder, refresh after
      reorder, sign-out/account change.

### Phase 3 — Library UI integration

Files likely touched: `app/.../LibraryScreen.kt`, `app/.../CategoryMediaList.kt`,
`app/.../SidetrackLibraryGraph.kt`, `app/.../SidetrackViewModel.kt`,
`app/.../CategoryViewports.kt`, new shared reorder-mode pieces, screenshot/UI tests.

- [x] **3.1 Add the entry point.** Put "Reorder" in Library Options when the category has at least
      two rows. Keep it out of the per-row action bar; the order is a list property.
- [x] **3.2 Wire reorder mode.** On entry, capture the draft order, hide/disable category switching
      and Load more, and replace the action bar with Cancel/Done. On Done persist; on Cancel restore
      the captured order.
- [x] **3.3 Apply the row transform.** The lifted row follows the finger using the shared
      `drawTranslation`; other rows move through the list without renaming their keys. Do not
      translate the category row or the footer.
- [x] **3.4 Handle the category-row offset.** Pass the correct first reorderable index; ensure
      long-press and keypad never lift the category row or the footer.
- [x] **3.5 Preserve focus and reading position.** Reuse the queue's focus-return rules: after Done
      or Cancel, focus the placed/original row; a lift that becomes stale ends the mode. Test with
      the keypad, not only touch.
- [x] **3.6 Handle re-entry and category switches.** A saved order is reapplied on return. The
      category row is disabled while the mode is open, so a switch cannot take the draft to another
      list. The existing `rememberReopened` behaviour and viewport restoration keep working.
- [x] **3.7 Handle provider updates while reordering.** Load more is hidden during the mode. A
      background refresh reaches the draft through its key projection, so placed rows keep their
      slots and appended rows follow the unknown-item rule; a lift whose row disappears ends the
      mode with what was already placed.
- [x] **3.8 Add UI tests/screenshot coverage.** At minimum: reorder entry, a moved row surviving
      re-entry, Cancel restoring the order, and a category with a saved order after an app restart
      (or the closest state-level equivalent). `LibraryReorderTest` covers entry, Done, Cancel,
      Reset and the footer; the persisted order is covered by the Phase 2 controller/store tests;
      `sidetrack_library_reorder.png` is the mode's baseline.
- [ ] **3.9 Device check.** Install as Sidetrack-dev on the attached phone, per AGENTS.md, and
      leave UI verification to the user.

### Phase 4 — Documentation and validation

- [x] **4.1 Add this task's settled decisions to `docs/todo/decisions.md`** as they are made, and
      update the open-work pointer when implementation starts/finishes.
- [x] **4.2 Update `docs/dev/architecture.md`** with the source/visible/order projection if the
      data flow changes. The projection is app-side and already described by the decisions page;
      the architecture overview's module flow did not change.
- [x] **4.3 Update the user documentation** with the local-only nature, reset action and
      best-effort limitations.
- [x] **4.4 Update `docs/dev/provider-capabilities.md`** only if a genuinely provider-visible
      capability is added; this feature should not require one. It does not: no provider changes.
- [ ] **4.5 Add release notes/changelog only when the feature is user-visible.**
- [ ] **4.6 Run the full validation set:** unit tests, screenshot tests, coverage floor, Spotless,
      CPD. No duplication-budget bump; extract a helper instead.

## Test plan

### Pure/unit tests

- empty mask returns provider order;
- full mask reorders exactly;
- partial mask preserves provider order for unknowns;
- unknown before first known, between knowns and after the last known;
- stale and duplicate mask keys;
- move within loaded source list, including an index from page 2;
- store round-trip, corrupt file, version migration and account/category isolation;
- library add/remove while a mask exists.

### Controller/integration tests

- reorder, leave, return: no row disappears;
- reorder a page-2 row to the top, then Load more: provider rows are not skipped;
- refresh keeps the mask and the provider source;
- account change does not show another account's order;
- cancel restores the exact previous mask.

### UI tests

- Options entry only when the list can reorder;
- keypad Up/Down moves the draft; Confirm commits; Back cancels;
- touch long-press lifts a Library row, not the category row or footer;
- focus returns to the placed row after Done and the original row after Cancel;
- category switch ends the mode safely;
- screenshot baseline for the reorder-mode action bar and one moved-row state.

## Risks and things to watch

- **Offset drift:** the single largest correctness risk. Keep source size separate from display
  size and test the page-2-to-top case explicitly.
- **Identity changes:** `Album`/`Playlist` row equality includes their whole metadata payload; never
  use `toString()` or full-object equality for persistence.
- **Account leakage:** test signing into a second account on the same service.
- **Gesture conflict:** long press versus swipe rows and the queue's own gesture code; test touch,
  not only the keypad.
- **Focus churn:** reordering changes LazyList slots; keys must stay stable or the lift and cursor
  are lost.
- **Stale masks:** old keys should not grow forever. Define a prune policy, at minimum when the user
  resets, when an item is unsaved, or when a full category has been loaded.
- **Provider drift:** do not promise exact positions for rows added by another client.

## Definition of done

- A user can enter reorder mode on any populated Library category, move rows with the keypad or
  touch, commit with Done and cancel with Back/Cancel.
- The order survives leaving and re-entering the Library, app restart and (with the chosen account
  scope) signing in again.
- Reordering across loaded pages never causes a provider row to be skipped or silently lost.
- Rows the user has not placed still follow provider order under a documented rule.
- Search, collections, playlists, the queue and the category-button row are unchanged.
- Reset order exists and is documented.
- The queue reorder tests still pass unchanged, and the new order/pagination tests cover the
  failure cases listed above.
