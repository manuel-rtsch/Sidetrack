# Open work

Only actionable, unfinished work lives here. A settled choice and the route not taken move to
[`decisions.md`](decisions.md); completed implementation logs are left to git history. Each area
names the files it touches, so the item can be picked up without re-deriving the context.

## App pack: the 0.5.0 publish never reached Pages

**Where:** `manuel-rtsch/sidetrack-pack` — `scripts/fetch-apks.sh`, `.github/workflows/publish.yml`

The pack rebuilt on the 0.5.0 dispatch and failed at `Smoke-test the published pack`, but the build
was not at fault: the live index still carried 0.4.4–0.4.6 and every file on the site was the
Dec 2 deployment, so `deploy-pages` had returned success while nothing had gone live yet. The
smoke test reads the APK name out of the *local* `repo/index-v2.json` and then fetches it from the
*hosted* site a second later, so it races the deployment it just made; a cache-busted request
minutes later still 404'd the new file.

- [ ] Re-dispatch the pack once 0.5.0 is promoted from pre-release. Its fetch script drops
      `prerelease == false` releases only, so a run before the promotion rebuilds 0.4.x and would
      look like a fix.
- [ ] Make the smoke test wait for the deployment instead of assuming it: poll the index for the
      version just built, or check the deployment status, before asserting on the APK URL.

## No baseline profile: a fresh install scrolls at JIT speed

**Where:** `app/build.gradle.kts`, a new Macrobenchmark module, `docs/dev/testing.md`

After Obtainium installed 0.5.0 (694) on the SP-01, the list glide was visibly steppy while the same
APK on the `Sidephone_SP-01` emulator was smooth. The dexopt state gave the reason:

```
io.github.manuelrtsch.sidetrack  arm64: [status=verify] [reason=install]
com.android.launcher3            arm64: [status=speed-profile] [reason=bg-dexopt]
```

`verify` means hot code is JIT-compiled at runtime; the app only reaches `speed-profile` once
background dexopt gets an idle, charging phone. `cmd package compile -m speed -f …` made the same
build smooth immediately, which settles it. Our distribution makes the window guaranteed rather than
incidental: install-time AOT from cloud profiles is a Play feature, so Obtainium and F-Droid installs
never get it, and the whole interaction model is one 180 ms `animateScrollBy`, so the warm-up lands on
the animation itself. Four Cortex-A53 cores at 480×640 show it; an emulator on a desktop CPU does not.

- [ ] Add the `androidx.baselineprofile` plugin and a Macrobenchmark target that scrolls a gutter
      list and steps the queue, then commit the generated profile.
- [ ] Write down in `docs/dev/testing.md` that a freshly installed build is expected to stutter until
      dexopt, so a smoothness report names the dexopt state before it names a regression:
      `adb shell dumpsys package <pkg> | sed -n '/Dexopt state/,/^$/p'`.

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
