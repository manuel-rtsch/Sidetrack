# Test-suite audit

Findings from auditing `:app`'s unit tests (88 `*Test.kt` files, 595 `@Test` methods) against one
question: **what plausible wrong change does this test fail on?** The passes are done — the first
three landed as `2d5391e` and `443b5eb`, the rebalance itself closed the rest; each section records
what landed and what the tree had already covered by the time the pass reached it. The decisions
that came out of it are in [`decisions.md`](decisions.md#the-test-suite-is-one-contract-one-witness-per-surface);
this page is the detailed ledger. Only the provider mappings (`:provider-jellyfin`,
`:provider-plex`, `:provider-subsonic`) are still unaudited.

Scope of this pass: `:app`. The other suites are listed at the end as later sections.

## The rule this audit applies

A test is worth its maintenance cost when it observes something no other channel can:

1. **Behaviour** — a press does what it says, a state machine moves one way and not the other, a
   write is refused, a page loads. Fails on a *bug*.
2. **An invariant over a set** — every option is labelled, no bar opens on the destructive entry,
   the cursor always has a row to land on. Fails when one call site drifts from the others.
3. **A contract on a surface no golden can see** — semantics text a screen reader reads, tone and
   glyph of a bar that is never photographed. Pixels cannot observe these, so a test is the only
   witness. Keep the ones whose exact wording is the contract, not every field of every factory.

A test that only restates a factory's own arguments, or recomputes the formula it just called, is a
**change detector**: it cannot fail on a regression, only on a deliberate edit. A wrong test is
worse than none, because it reports coverage it does not provide.

## Verdict summary

| Verdict | Count |
|---|---:|
| Delete (tautology or restatement) | 12 tests |
| Delete and replace with one invariant | 5 tests → 2 |
| Keep — behaviour or invariant | most of the suite |
| Keep — only channel for an invisible surface | ~20 tests, listed in §3 |
| Duplicate work between suites | 3 cases (§4) |
| Missing behaviour worth adding | 6 tests (§5) |

## 1. Delete: restatements and tautologies

**Done.** Every test in the table below is gone; §2 moved the relations they were sampling into
production code first, so nothing lost its only witness.

| Test | Why it cannot fail on a bug |
|---|---|
| `OptionsBuilderTest.theHeartIsTheLikeGlyphAndTheBookmarkIsNot` | Asserts three factory icons; all three change only when someone edits them, and Now Playing's heart is already in `sidetrack_now_playing.png`. A partial sample of a relation it claims in full. |
| `OptionsBuilderTest.saveAndShuffleAreTheSameControl` | After the heart change it asserts `save.square == shuffle.square`, `save.tone == shuffle.tone` and `shuffle.icon == SidekitIcon.Shuffle` — the last is true of the argument the test passed in. The two surviving relations belong in `aToggleInTheBarIsSquareAndNamesItsState`. |
| `OptionsBuilderTest.everyPageQueuesUnderOneLabel` | One `assertEquals("Queue", addToQueueOption {}.label)`. It names every page and checks one factory; the bar itself is never composed. |
| `OptionsBuilderTest.addToQueueWearsTheQueueGlyph` | Single-icon pin. The real rule ("no two entries in one bar share a glyph") is an invariant over a bar, not a constant (§2). |
| `PromptBarTest.\`the label states the inverse rather than a bare Undo\`` | Builds `offering("Restore Sultans of Swing")` and asserts the label is not `"Undo"`. It tests the literal it was handed. |
| `CategoryCellTest.\`five squares and four gaps fill the page exactly\`` | `categoryCell` *is* `(width - gap*(n-1))/n`; the assertion is that algebra. |
| `CategoryCellTest.\`the square is 89_6 and does not follow the row scale\`` | Pins 89.6 dp plus two bounds around it. The size is in `sidetrack_home.png`; the merge-if-you-unify case is regression §2 covers. |
| `CategoryCellTest.\`a cover-sized square would not fill the page\`` | Arithmetic on a hypothetical 77 dp cover that appears nowhere in production code. A test for a code comment. |
| `CompactRowsTest.\`four whole rows and a quarter fit the body\`` and `… five whole rows …` | Each measures the row, then restates the local `visibleRows` helper. The two height measurements are the behaviour; the fractions are arithmetic on them. |
| `MusicServiceTest` capability dumps (`the Subsonic family advertises the parity capabilities it can deliver`, `the device library advertises only what a file can deliver`, `Jellyfin advertises only what its API can deliver`, `Jellyfin mutes the categories it cannot answer`, `Plex advertises only what its API can deliver`, `a fully featured service keeps every category selectable`, `the Subsonic family mutes the categories its API cannot answer`) | Field-by-field comparison of `ServiceCapabilities` to literals. A wrong flag fails here only if the same edit did not also update the literal; the mutation is coordinated by definition, so the test can only fail on the coordinated edit. Keep the *derived* ones (what the picker offers, how the list sorts, what a muted category does) and keep `docs/dev/provider-capabilities.md` as the table's record. |
| `SidetrackLinksTest.\`the playback notification action asks for now playing\`` and `… unrelated intents are ignored` | Byte-for-byte duplicated by `SidetrackGraphTest.\`the notification action asks for now playing\`` and `any other action is ignored` / `a missing intent is ignored`. Keep one file. |

## 2. Change detectors with a real invariant inside them

These are not useless, but the fix is in **production code**, not in a longer test.

**The glyph vocabulary is scattered across seven call sites.** `SidekitIcon.Favorite` appears in
`SaveToScreen` (tile), `RowActionBar` (`saveTo`) and `ContentFilterRow` (filter);
`Bookmark`/`BookmarkBorder` in `RowActionBar` (`save`), `CollectionScreen` and `PodcastScreens`.
Nothing structural stops one site from wearing the other's glyph — which is exactly the bug the
last commit fixed (`NowPlayingScreen` used the bookmark for a like). A test per site can only catch
that if every site is asserted, and then it is a 7-line change detector.

- [x] `Glyphs.kt` holds `likeGlyph` and `savedCollectionGlyph(saved)`, and all eight sites read one
      of them (Now Playing, the Save-to tile, both track row actions, the library filter, both
      collection pages and the collection row action). The glyph tests are gone;
      `RowActionBarTest.a like never wears the library's bookmark` is the one assertion left.

**`CategoryCellTest` guards a size by asserting the number.** The stated risk is that a later
change "unifies" the 89.6 dp square with the artwork covers. That risk is not the number, it is the
accessibility floor and the exact fit.

- [x] `CategoryCellTest` is one test: at the 480 dp page width five squares still fill the row and
      each is at least a 48 dp touch target. It fails on the unification and ignores 89.6.

**`CompactRowsTest`** — [x] the two `rowHeight` measurements are kept (they compose a real row and
would catch a Sidekit tile that keeps its own height) and each now asserts its fraction in the same
test; the two separate fraction tests are gone.

**`OptionsBuilderTest` re-acquiring the same relation four times.** `aToggleIsTheOnlySquareTheBarShowsAndNeverAnOption`,
`aToggleInTheBarIsSquareAndNamesItsState` and `theSleepTimerIsAControlBesideBackAndSpellsItsStateOut`
all assert "a control is a square, an option is not". [x] Collapsed into
`aControlIsASquareAndAnOptionIsNotWhileToneNamesTheState`, which builds one screen's control bar and
one Options list and compares the two sets once.

## 3. Keep — the only channel for something invisible

Worth naming so a later "delete the pins" pass does not take them. These lose their value only if a
golden starts covering them.

- **Semantics** (`AccessibilitySemanticsTest`, `NowPlayingTileTest`, `SearchFieldStateDescriptionTest`,
  `SearchFieldLabelTest`, `SearchHintPolicyTest`, `PlaybackRowMarkersTest`, `PaginationFooterTest`,
  `NowPlayingControlsTest`, `SaveToScreenTest`): content descriptions, switch/radio state, headings,
  live regions and the "Starting playback" arc are never in a PNG.
- **Bars that are never photographed**: no baseline opens a row gutter bar (`RowActionBarTest`,
  `TrackRowGutterTest`, `AlbumGutterTest`, `ArtistGutterTest`, `PlaylistShowGutterTest`,
  `HistoryRowActionsTest`), a confirm bar or a restore bar (`PromptBarTest`, `QueueReplacedBarTest`).
  Their labels, tone and order are the contract; a unit test is the only witness.
- **Keypad behaviour** (`SidetrackMediaKeysTest`, `SearchSubmitKeyTest`, `KeypadBackNavigationTest`,
  `SearchKeyboardBranchTest`, `SearchFocusPolicyTest`): which key does what is not pixels.

Caveat for the future: these are all "keep *because no golden sees it*". If a screenshot suite ever
photographs the gutter bar, the corresponding assertions become change detectors and should shrink
to behaviour alone.

## 4. Duplication between suites, not within a file

- **`SidetrackLinksTest` ⊂ `SidetrackGraphTest`** — same two intents. [x] The smaller file is deleted.
- **`StoreScreenshotTest` is an asset generator, not a test.** It calls `captureRoboImage`
  unconditionally, so it can never fail; its output is gitignored (`/app/screenshots/store/`) and
  exists for the store listing. It should not run in the default gate, and its three shots are not
  coverage. **Already outside it:** the `*ScreenshotTest` filter skips it by name, and the
  `*StoreScreenshotTest` filter skips it while verifying, so it only runs under
  `-PsidetrackScreenshotsRecord`. No change needed.
- **`SidetrackScreenshotTest` variants** — already tracked in `open.md` ("Cap the screenshot
  suite"). The audit adds: `now_playing_notice` and `now_playing` differ only by the bar's notice,
  and the sleep-timer variant differs by one square's tint. Checked: the shot is a *Home* screen
  with the now-playing notice in the bar, and no semantics test pins `nowPlayingNoticeActions` (the
  description "Playing X. Open Now Playing", the art tile, the dismiss square), so the baseline is
  still the only witness. The sleep-timer variant is covered by `NowPlayingControlsTest`, which
  pins the timer's description and tone, so that baseline can go in the "cap the suite" pass.

## 5. Behaviour that no test covers

Found while looking for redundant ones. Each is a plausible bug with no witness:

- [x] `NowPlayingControlsTest`: `pressing save asks for the toggle exactly once` and
      `an episode has no save square`.
- [x] `SaveToScreenTest`: already covered by the time this pass ran —
      `a saved track shows a filled liked tile and can be unliked here` presses the saved tile and
      counts the write.
- [x] `OptionsBuilderTest`: the create-playlist entry is now tested through
      `playlistCreateOption`, the rule the screen applies, driven by `ServiceCapabilities.All`
      (Spotify, false) and `.Device` (true), plus `Albums` never offering it.
- [x] `RowActionBarTest`: the guard now exists in `RowAction.membership` + `rowActions`, and
      `aRowPublishesOneMembershipVerb` asserts the refusal of `saveToRowAction` beside
      `saveRowAction`.
- [x] `MusicServiceTest`: already covered — `LibraryFilterRowTest` and `SearchFilterRowTest`
      drive the muted category from `ServiceCapabilities.Subsonic` itself, so the seven capability
      dumps could go without losing the consequence.
- [x] `SidetrackScreenshotTest` fixture bug found while doing this: `ScreenshotFixtures` set
      `savedTrackIds = setOf(current.id)` with a raw id, while every screen compares `key.encode()`.
      **No baseline had ever rendered a saved state.** The fixture encodes the key now; the three
      Now Playing baselines were re-recorded and show the liked heart.

## 6. Coverage floors

`./gradlew coverage` passes on this tree. The deletions above removed assertions, not executions:
every deleted test calls a factory that other tests already call, so the numbers barely moved. The
floors were re-baselined and raised twice: **75% line / 52% branch** for the default gate (measures
75.48 / 52.90) and **78% / 55%** for the full suite (measures 79.19 / 55.15). The rebalance's
contract opt-in (Plex, Spotify, Device) is what carried them up from 72/49 and 77/52, which in turn
came from 62/42 and 71/45. Raise, never lower one to absorb a deletion.

## Later sections (not audited yet)

- [x] **`:core`** — 25 files. The five suspects all survive, which is the useful result: none of
      them restates a factory.
  - `StoreNamesTest` pins the file names shipped builds wrote to disk. The literals are a
    compatibility contract, not derivation: renaming one orphans a user's queue and history on
    upgrade, and no other channel can see a string that only exists on disk. Keep both tests.
  - `ServiceRuntimeExtensionsTest` pins the default-method forwarding for runtimes that do not
    implement `NativePlaybackRuntime`, `QualitySettingsRuntime` or `CacheRuntime` — a missing
    override would throw rather than return the neutral value, and the UI asks all runtimes the
    same questions.
  - `MediaFormatTest` is boundary behaviour (the 99-minute switch, the hour padding), not a
    restatement; `DrainPolicyTest` walks a timing state machine with the exact-cushion edges that
    only show up on a device; `AudioFocusTest` covers the transient/permanent loss machine.
      Keep. The rest (queue, history, progress, sleep timer) is behavioural and unchanged.
- [x] **`:provider-spotify`** — 23 files. The app-side question is settled in the other direction:
      `SpotifyViewModelEventTest` and `SpotifyFallbackStateTest` are **not** provider duplicates —
      every case goes through `SidetrackViewModel`/`PlaybackDriver`/`PlaybackClock`, which have no
      other witness, and each one pins a bug that commit added it with. `SpotifyPaginationTest` was
      the only real duplicate: it asserted `MockSpotifyDataSource`'s own slicing, a test fixture, and
      the provider's real paging is pinned by `NativeSpotifyCatalogTest` and `SpotifyWebApiHttpTest`.
      It is deleted. The account-scoped half of `SpotifySessionTest` now comes from
      `ServiceRuntimeContractTest`.
- [ ] **`:provider-jellyfin` (9), `:provider-plex` (6), `:provider-subsonic` (3),
      `:provider-local` (4)** — several look like ID-parsing and mapping restatements; the
      `*IntegrationTest` files are out of scope (they guard themselves with `Assume`).
- [x] **`app/src/androidTest`** (3 instrumented files) — **keep**, but it needed a fix first. The
      `instrumented-tests` job in `ci.yml` does run `:app:connectedDebugAndroidTest` on an API 31/36
      emulator matrix, so the premise that it never runs was wrong; what was true is that it could
      not build: `androidTestImplementation(testFixtures(project(":core")))` dexes
      `ServiceRuntimeContractTest`, whose backticked method names contain spaces, and D8 rejects
      those before DEX 040. The names are camelCase now and all five instrumented tests pass on an
      API 31 emulator. They are also the opposite of fold-into-device-checks material: each observes
      something Robolectric shadows — media-session metadata and pause, session handoff, headphone
      unplug, the foreground notification, and a real ExoPlayer streaming HTTP. `docs/dev/testing.md`
      documents the files, the command, the CI matrix, the fixtures naming rule and what belongs there.
- [x] **`core/src/testFixtures/.../ServiceRuntimeContractTest`** — **every runtime opts in.**
      `PlexRuntimeTest` and `LocalRuntimeTest` are new; `SpotifySessionTest` now extends it too. Two
      seams made that possible without stubbing the thing under test: `seedSignedIn` (the device
      library's credential is the platform's media grant, not a file) and an open `stateFile`
      (Spotify keeps its unprefixed queue/history/resume names so existing installs do not lose
      them). Opting Spotify in found a real drift the hand-copied tests had missed: its
      `clearAudioCache` dropped the audio files but left the artwork it also counts, so the Settings
      action reported a cache it had just emptied. It clears both now, like every other runtime.

## Order of work

1. [x] §1 deletions and the §2 consolidation (`2d5391e`).
2. [x] §4 dedupe (`SidetrackLinksTest`; `StoreScreenshotTest` was already out of the gate).
3. [x] §5 additions (`443b5eb`).
4. [x] §6 re-baseline and raised floors, then the later modules.
