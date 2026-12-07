# Open work

Only actionable, unfinished work lives here. A settled choice and the route not taken move to
[`decisions.md`](decisions.md); completed implementation logs are left to git history. Each area
names the files it touches, so the item can be picked up without re-deriving the context.

## App pack: the 0.5.0 publish never reached Pages

**Where:** `manuel-rtsch/sidetrack-pack` — `scripts/fetch-apks.sh`, `.github/workflows/publish.yml`

The pack rebuilt on the 0.5.0 dispatch and failed at `Smoke-test the published pack`, but the build
was not at fault: the live index still carried 0.4.4–0.4.6 and every file on the site was the
Dec 2 deployment, so `deploy-pages` had returned success while nothing had gone live yet. The
smoke test used to read the APK name out of the *local* `repo/index-v2.json` and then fetch it from
the *hosted* site a second later, so it raced the deployment it had just made; a cache-busted
request minutes later still 404'd the new file. That race is fixed; what remains is the
re-dispatch, which is only honest after the promotion.

- [ ] Re-dispatch the pack once 0.5.0 is promoted from pre-release. Its fetch script drops
      `prerelease == false` releases only, so a run before the promotion rebuilds 0.4.x and would
      look like a fix.
- [x] Make the smoke test wait for the deployment instead of assuming it: `scripts/smoke-test.sh`
      polls the cache-busted live index until it reports the local build's newest `versionCode`,
      then reads the APK name out of that live index and range-fetches it. It replaces the inline
      step, which read the APK name from `repo/index-v2.json` before the site had moved.

## Promo recording chain

**Where:** `maestro/flows/`, `maestro/README.md`

- [x] `flows/utility/seed-fixture.yaml` seeds the account-mode fixture additively (playlist,
  seven Next steps, two queued recent tracks, end on Home), so the chain no longer depends on
  leftover state.
- [x] `flows/utility/record-prepare.yaml` runs `seed-fixture.yaml` and no longer pins TOTO's
  *Africa*.
- [x] Promo takes 02–04 fit the 40 s clip: fixed category navigation, restore labels, removed dead
  guards and trimmed detours (02 ≈ 26 s, 03 ≈ 39 s, 04 ≈ 33 s after launch).
- [ ] Re-record `maestro/recordings/01…04` and rebuild `design/promo/4x9`; the flows changed after
  the last capture.

## Upstream librespot: follow a retired Spotify entry to its canonical URI

**Where:** upstream `librespot-metadata` (`track.rs`, `audio/item.rs`) and `librespot-playback`
(`player.rs`); evidence gathered from `native/sidetrack-spotify/src/catalog.rs`

Sidetrack no longer needs this — `312cafa` reads `canonical_uri` in its own catalogue and plays the
replacement — but librespot itself still cannot. `optional string canonical_uri = 36` is declared in
`protocol/proto/metadata.proto` and referenced nowhere else in the tree (API crate included), while
`PlayerTrackLoader::find_available_alternative` decides: availability error → give up; files → play;
`alternatives` → try them; otherwise log "Track should be available, but no alternatives found". A
retired record with an empty `alternative` list therefore never plays even though Spotify names the
live release, and a restriction that matches the account catalogue (e.g. `premium` with an empty
allow-list) bails at the availability check before any replacement is considered — which is exactly
the case a relink exists to solve.

The app-side refusal is what made this visible: these records carry an empty `file` list, a
`STREAMING` restriction whose allow/catalogue lists are empty, and usually `alternatives=1`, so
librespot's own fallback would likely have played them. Only the UI's "any restriction means
unplayable" rule stood in the way. Upstreaming would still help other clients and the
no-`alternative` records.

- [ ] Open an issue with the log evidence (`1KXDbhj8PUnHnBbPHDZdBV` → `2ZoO0uLQRp2WhTlyIH8PJf`,
  `6nDKrPlXdpomGBgAlO7UdP` → `2x0RZdkZcD8QRI53XT4GI5`) before writing a PR; maintainers may consider
  `alternatives` sufficient.
- [ ] If accepted: expose `canonical_uri` on `librespot_metadata::Track`, carry it through
  `AudioItem`, and in the player try it when `files` is empty, before the availability bail and
  before `alternatives`. Test against a retired id.
- [ ] Do not treat a librespot release as the fix for the UI: rows and dimming come from
  Sidetrack's own parser, so a playback-only patch would leave listings lying.

## One gate is red before any of this work

**Where:** `./gradlew cpdCheck` (`:app`)

It fails on a stashed HEAD as well, so it is not a regression from the provider unification, and it
is not covered by a test that runs offline green: `testDebugUnitTest` plus `cpd` pass at `20f76af1`
across 1508 tests. `:provider-youtubemusic`'s coverage gate was the other red one and is fixed:
the module had drifted to 79.19 % line / 65.24 % branch because the search filter and the sign-in
page expressions arrived uncovered, not because the floor moved. `SearchFilterTest` pins both;
measured 80.8 % / 65.8 %.

- [ ] `cpdCheck` reports 4 groups / 48 lines in `:app`. The zero-duplication budget in
      `gradle.properties` is met by every provider, so this is the app's own copy, and lowering a
      budget is the only move the convention allows.

## Integration-test rough edges

**Where:** `provider-plex/.../PlexIntegrationTest.kt:24`

- [ ] `PlexIntegrationTest.kt:24` documents `:provider-plex:test`, which rejects `--tests` with
      `Unknown command-line option`. The form that works is `:provider-plex:testDebugUnitTest`.
- [ ] Read the result XML, never the exit code. These tests `assumeTrue` themselves away when their
      environment is missing, so a skipped suite prints `BUILD SUCCESSFUL`, and Gradle's cache will
      re-serve an old `<tests>` block after `--stop`. Force it with `--rerun` and confirm
      `skipped="0"` and a fresh `timestamp=` in `build/test-results/testDebugUnitTest/*.xml`.
