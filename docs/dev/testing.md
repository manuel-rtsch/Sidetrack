# Testing

Sidetrack's unit tests run on the JVM through Robolectric and Roborazzi. The suites are split by
cost and by what they need, so the default loop stays fast and hermetic.

## Running the suites

| Command | What runs | Needs |
|---|---|---|
| `./gradlew testDebugUnitTest` | the default gate: every unit test except screenshots and live-server integration | nothing |
| `./gradlew coverage` | the default gate plus every coverage floor | nothing |
| `./gradlew testDebugUnitTest -PsidetrackScreenshots` | adds the Roborazzi baseline **verifications** | nothing |
| `./gradlew testDebugUnitTest -PsidetrackScreenshotsRecord` | rewrites the baseline PNGs instead of verifying | nothing |
| `./gradlew testDebugUnitTest -PsidetrackIntegration` | adds the live-server tests (`*IntegrationTest`) | reachable Navidrome/Jellyfin/Plex |
| `./gradlew :app:connectedDebugAndroidTest` | the instrumented suites (`app/src/androidTest`) | a device or booted emulator |

With `-PsidetrackScreenshots`, screenshot tests verify by default; recording is opt-in
(`-PsidetrackScreenshotsRecord`): a suite that records on every run can never fail.

`*IntegrationTest` classes are excluded from the default run and only execute with
`-PsidetrackIntegration`. Each one skips itself when its env vars are absent, so they can also be
run by name: see [providers/jellyfin.md](providers/jellyfin.md) and
[providers/plex.md](providers/plex.md) for the variables. The Subsonic suite reads
`NAVIDROME_TEST_URL`, `NAVIDROME_TEST_USER` and `NAVIDROME_TEST_PASSWORD`.

A skipped integration suite still prints `BUILD SUCCESSFUL`, so the exit code cannot say whether a
run proved anything. Read `build/test-results/testDebugUnitTest/*.xml` instead: `skipped="0"` and a
fresh `timestamp=` on the `<testsuite>` mean the suite actually ran. Gradle re-serves a cached
`<tests>` block after `--stop`, so add `--rerun` when the result has to be current.

## Live-server suites

Live tests are read-only and opt-in, and the documented containers use the versions the app claims:
Jellyfin `12.x` (10.10 is refused at sign-in before a case runs), a reachable Navidrome and Plex.

- **A live case pins only what its query can rank.** Jellyfin's `/Search/Hints` returns the album
  for an album name and the track for a track title; the Jellyfin suite therefore exercises the
  track mapping with a track title and the album mapping with the album's own name scoped to
  albums, rather than demanding a ranking the server does not owe.
- **Count the whole list, not one page.** A playlist of 202 tracks compared against a single
  `0..200` page reads as a server bug when the test truncated it; page to the end before counting or
  asserting on the list.

## Where tests live

| Module | Scope |
|---|---|
| `:core` | service-agnostic models, persistence, queue/history/progress repositories, playback controller, sleep timer, drain policy |
| `:app` | Compose screens, view model, navigation, service glue |
| `:provider-spotify` | Spotify auth, Web API mapping, native catalog/gateway, librespot engine and the controller it builds |
| `:provider-local` | Device catalog grouping, search, paging, `.m3u8` playlists, liked list |
| `:provider-subsonic` | Subsonic auth, API mapping, family entries |
| `:provider-jellyfin` | Jellyfin auth, API mapping, catalog, playback reporting |
| `:provider-plex` | Plex PIN auth, API mapping, catalog, playback reporting |
| `:provider-youtubemusic` | InnerTube renderer walks, catalog paging, stream mapping, the SABR proxy and its byte window, cookie session and the account probe |

Pure logic lives in `:core` and is tested there: no Compose rule, no Robolectric where avoidable,
so those tests run in seconds instead of minutes.

## Code duplication and shared shapes

PMD CPD runs at 80 tokens with `--ignore-identifiers --ignore-literals`; the budget in
`sidetrack.cpd.maxDuplicateLines` (`gradle.properties`) is **0**. `./gradlew cpd` writes the report
and CI runs `cpdCheck`. A new group means a helper, not a budget bump; lower the budget in the same
commit that lands a deduplication. CPD cannot see copies below 80 tokens, so the shared shapes below
are kept by convention as well as by the gate.

- **Two category lists, one body.** The Library category page and a search result set draw
  `CategoryMediaList`; items, `CategoryPageState`, the category row, the empty row and `showDuration`
  are shared. Row verbs travel as one `MediaRowActions` bundle from the graph through
  `MediaListRow`, while the changing row state stays separate. Not taken: one screen with an
  `isSearch` flag, which would bring back five result lists' branches.
- **Reading positions have one choreography and two policies.** `rememberCategoryViewport` records
  the category left, restores the one entered and returns the cursor to the row;
  `rememberLibraryViewport` saves positions across process death, `rememberSearchViewport` drops
  them per query and corrects the selection, and both return `CategoryViewportState<T>`.
- **The back stack has one return position, `rememberReturnPosition`.** It captures the scroll slot
  and focused row key as they settle and restores them on the returning composition. A destination
  reused for another page passes that page as its `identity` and starts at the top. Not taken: a
  registry of `LazyListState`s in the view model, which restores scroll but not the cursor.
- **A return to a category is not a visit.** `rememberLastFocusedRowKey` keeps the cursor saveably;
  a returning screen at its previous slot never scrolls to the top. `rememberReopened` tells an
  entry from a return, so an entry may shrink a paged list back to its first page while a return may
  not. The rendered length follows the same rule: History's page counter and the queue's shown-upcoming
  counter are saveable because a shorter list cannot restore the position it left.
- **Providers answer paging, refusal and encoding through `:core`.** `Page.windowed`, `Page.mapRows` /
  `asEntries`, `ServiceFailure.forHttpStatus`, `notConnected`, `requireOwnService` and `urlEncode`
  replace per-provider copies. What stays with a provider is what is genuinely not the same:
  Subsonic's response codes, Jellyfin's two sides of the sign-in line, and YouTube Music's InnerTube
  cursor.
- **Paged lists share `TaskRegistry.loadMorePage`.** A list that may not page passes `hasMore = false`;
  a page whose list is gone returns a null notice so a stale search page stays silent.

## Shared fixtures

`core/src/testFixtures` holds what more than one module's tests need, so a test does not have to
live in `:app` just to reach a helper:

| Fixture | What it is |
|---|---|
| `ServiceRuntimeContractTest` | the account-scoped contract every `ServiceRuntime` keeps (queue, history, resume, settings, sign-out, cache). Jellyfin, Subsonic, Plex, Spotify and Device extend it. A provider whose "credential" is not a stored document overrides `seedSignedIn` instead of `storedCredential` — the device library's grant is the platform's. |
| `SilentServiceRuntime`, `SilentMedia3Player`, `SilentMediaCatalog` | a runtime with no service behind it, for tests that drive the state holders |
| `RecordingServiceRuntime` | the silent runtime plus the transport calls it received, for the app-level owners |
| `MediaKeyFixtures` | `MediaKey.spotify(type, id)` |
| `TestAudioStream`, `MemoryStore`, `PlaybackReporterFixture` | HTTP audio, a `JsonStore` in memory, a playback reporter |

`app/src/test/.../Previews.kt` stays in `:app` on purpose: `@Preview` and `SidekitPreviewFrame`
need Compose and the Sidekit design module, which `:core` does not depend on. It is a developer
preview helper, not a playback fixture.

## One contract, one witness per surface

- **The account-scoped contract is the runtime test.** `ServiceRuntimeContractTest` pins queue,
  history, resume point, settings, sign-out and cache rules for every provider. Its two seams are
  `seedSignedIn` (a credential need not be a stored document — the device grant is the platform's)
  and `stateFile` (Spotify keeps its unprefixed queue/history/resume names so an upgrade does not
  lose them). Per-provider tests keep identity, sign-in flow, mapping and token handling.
- **A test that only asserts its own fixture is not a test.** Provider suites already pin the real
  paging and mapping; an app-side suite that asserted a mock data source's slicing was deleted.
- **A mapping test must transform something or pin a wire format.** A case earns its place when the
  input and answer have different shapes (SDK/JSON field moved onto the neutral model, ticks to
  milliseconds, fallback for a missing field) or when it pins bytes only that test can see (a query
  name, `static=true`, the Subsonic signature, an `.m3u8` line). Literal round-trips, capability
  dumps and interface reachability checks are change detectors; the capability table in
  [`providers/README.md`](providers/README.md) is the record. `*IntegrationTest` files are
  out of scope because they guard themselves with `Assume`.
- **A `:app` Spotify test that pins a view-model decision stays.** `SpotifyViewModelEventTest` and
  `SpotifyFallbackStateTest` are the only witnesses for `PlaybackDriver`, `PlaybackClock` and the
  skip-on-refusal rule. Their names are historical, not a sign they duplicate provider tests.
- **A baseline earns its place by showing what semantics cannot.** One drawn branch per state; drop
  a variant covered by a semantics test or by two already-covered states. The four portfolio colour
  sets are a capture source for the render pipeline, not coverage, and stay out of the ordinary
  suite with the store shots.

## Instrumented tests

Three suites live in `app/src/androidTest` and run on a device or emulator, not on the JVM:

| File | What only it can see |
|---|---|
| `Media3PlaybackInstrumentedTest` | a real ExoPlayer streams HTTP through the shared `PlaybackController` |
| `SpotifyPlaybackInstrumentedTest` | the media session publishes metadata and pause, a second owner pauses Sidetrack, a headphone unplug pauses |
| `SpotifyPlaybackServiceInstrumentedTest` | `PlaybackService` enters the foreground and posts a notification with its channel, transport actions and ongoing flag |

Robolectric shadows the notification service, audio focus, the media session and
`ACTION_AUDIO_BECOMING_NOISY`, so none of these can be a unit test. They are not optional: the
notification path has no unit-test substitute, so the suite runs in CI rather than on request.

```bash
./gradlew :app:connectedDebugAndroidTest          # needs a device or a booted emulator
```

The `instrumented-tests` job runs exactly that on API 28 (the `minSdk` installs run on) and API 36
(the target) and fails the build on a red test. Use the emulator target when touching the session,
the notification or the media3 sink: `./gradlew testDebugUnitTest` cannot fail on those regressions.

`androidTestImplementation(testFixtures(project(":core")))` puts `:core`'s fixtures in the
instrumented APK, so they are dexed: their test names must be plain camelCase identifiers, because
D8 before DEX 040 rejects spaces and always rejects apostrophes. A backticked fixture test name does
not fail in the unit suite; it fails later, while packaging the androidTest APK.

## Baseline profile

The profile ships as committed rules in `app/src/main/baselineProfiles/`: `baseline-prof.txt` for the
app and `startup-prof.txt` for the launch. Committing them keeps an ordinary build from needing a
phone on the desk, makes them reviewable in the diff and reproducible with the command below. They
are the difference between a fresh sideload's first scroll running JIT-compiled and running
ahead-of-time. Nothing in our distribution chain compiles an APK at install — install-time AOT from
cloud profiles is a Play feature — so the app has to bring the profile itself.

The producer is `:baselineprofile`, a `com.android.test` module. It drives `:app`'s `fixture` build
type: the demo catalogue, so a run needs no account for its content and repeats identically, and
unminified, so the collected rules name source symbols. The plugin generates its own
`nonMinified<Type>` and `benchmark<Type>` twins, which is why the app's producer target is called
`fixture` rather than `benchmark`. R8 rewrites the collected rules into the release's obfuscated
names while assembling, and every variant packages the result.

Generation needs a device that allows profile collection: **API 33 or newer, or a rooted API 28+
device** (`adb root`). The profile is commonly generated on a rooted API-31 emulator: rules are
dex-level, so `x86_64` records the same rules `arm64` applies, and the journeys' timings are not
what the run is for. Not taken: generating from `release`, which names obfuscated symbols and
depends on whose account is signed in. The fixture build also has to be signed in once — its
content is the demo pack, but the session is a real one:

```bash
./gradlew :app:installNonMinifiedFixture       # then sign in to Spotify on the device
ANDROID_SERIAL=<serial> ./gradlew :app:generateFixtureBaselineProfile \
    -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
```

The injected flag keeps the connected test task from uninstalling the app when it finishes, which
would take the account with it. A run takes about four minutes and rewrites both files; read the
diff before committing, because it moves whenever a journey changes.

## A fresh install stutters until dexopt

A sideloaded build is installed `[status=verify]`: hot code is JIT-compiled on first use, so the
first pass through the list glide lands inside the animation. It becomes `[status=speed-profile]`
only after background dexopt has had an idle, charging phone. A smoothness report that calls this a
regression has to name the state first:

```bash
adb shell dumpsys package <pkg> | sed -n '/Dexopt state/,/^$/p'
```

`[status=verify]` (or `[status=extract]`) means the comparison is against a cold build;
`cmd package compile -m speed -f <pkg>` puts the device in the other state without waiting for the
charger.

## Coverage

Coverage is measured with [Kover](https://kotlin.github.io/kotlinx-kover/gradle-plugin/) on the
`debug` variant. `:app` is the merging module, so `:app:koverVerifyDebug` measures **all** modules
together; the other modules verify their own tests against their own code.

```bash
./gradlew coverage                          # fast-suite gate
./gradlew coverage -PsidetrackScreenshots   # full-suite gate, higher floors
```

Reports land in `app/build/reports/kover/` (`report.xml`, `html/index.html`) and per module under
`<module>/build/reports/kover/`.

Floors are a **ratchet**: the values in the build files are the levels measured when Kover was
introduced, and they only ever move up. The product floor depends on the suite that ran because
the screenshot tests carry a large share of UI coverage.

| Gate | Line | Branch |
|---|---:|---:|
| `:app` product, default | 75 | 52 |
| `:app` product, full (`-PsidetrackScreenshots`) | 78 | 55 |
| `:core` | 63 | 51 |
| `:provider-spotify` | 77 | 61 |
| `:provider-jellyfin` | 92 | 62 |
| `:provider-local` | 61 | 43 |
| `:provider-subsonic` | 70 | 42 |
| `:provider-plex` | 64 | 36 |
| `:provider-youtubemusic` | 80 | 65 |

The floor is the gate, not the target. Re-measure after a suite change and raise the floor; never
lower one to absorb a regression.

## Capturing playback logs from a device

A playback bug reported from the phone needs `SidetrackDebug`'s rolling file, because logd keeps
only minutes of this app's lines once the Spotify bridge starts writing PCM counters. The file is
`logs/sidetrack.log` under the app's external files directory, capped at 1.5 MB with two backups:
an hour or two of playback, so pull it before the next repro rather than after the next week.

| Build | File log |
|---|---|
| `debug`, `dev` | on unconditionally — `installFileLog(always = true)` |
| `release`, `profile`, `demo` | off until the log tag is set: `adb shell setprop log.tag.SidetrackDebug DEBUG` |

`log.tag.*` is not a persisted property, so a release build stops logging after a reboot and the
capture silently produces nothing. Set the tag again, or capture on `dev`.

**The user does not need adb.** About → `Share diagnostics` copies the end of the log to
`Download/Sidetrack/sidetrack-log.txt` (last 512 KB) and offers it with the diagnostics and crash
files, so one tap on a `dev` build is the whole bug-report workflow. That is also why the first
line of the log is `start version=… build=… abi=… device=… pid=…`: a capture that arrives without
it cannot be placed against a release or split at a restart.

```bash
adb -s <serial> shell setprop log.tag.SidetrackDebug DEBUG   # release/profile/demo only
# … reproduce …
adb -s <serial> pull /sdcard/Android/data/<pkg>/files/logs/
```

A transport command logs its origin (`session command:`, `noisy:`, `transport toggle:`) and a
command the player never honoured logs `command unconfirmed after <n>ms`. Audio focus (every
`focus change=`, `focus request`, `focus abandoned`) and connectivity (`network online=`) are logged
too: a pause nobody asked for is usually one of those two, and neither was visible before.

A pause in the log without any of those lines came from somewhere the app was not told about: check
`dumpsys audio` for the focus commands and `A2DP` device log, which survive longer than logcat here.

## Adding a test

- Pure logic goes in `:core` — it is the cheapest place to run it.
- A test that needs `ApplicationProvider`, `Context` or Compose belongs in the module that owns the
  code, not `:app`, unless it exercises the app's own screens or view model.
- A test that needs a live server must be named `*IntegrationTest` and guard itself with
  `Assume`.
- A test that captures pixels must be named `*ScreenshotTest`, so it lands in the opt-in suite.
- A test that needs the notification service, the media session, audio focus or a real decoder goes
  in `app/src/androidTest`: Robolectric shadows all four, and a unit test there would pass while the
  device path stayed broken.
- A Compose test that walks a list with the D-pad opens with
  `createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))`: Compose 1.13's
  parameterless rule starts in touch mode, where the platform swallows the first key press. Other
  tests keep the default unless they specifically test touch input.
- A test in `:core`'s `src/testFixtures` is dexed into the instrumented APK, so its name is a plain
  identifier (`settingsChangesApplyImmediately`), never a backticked sentence.
- Prefer a provider module test over an `:app` test for provider-owned behaviour; `:app` should
  only cover its own glue.
