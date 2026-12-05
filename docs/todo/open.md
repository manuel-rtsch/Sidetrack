# Open work

Only actionable, unfinished work lives here. A settled choice and the route not taken move to
[`decisions.md`](decisions.md); completed implementation logs are left to git history. Each area
names the files it touches, so the item can be picked up without re-deriving the context.

## 0.5.0: what is left before the tag

**Where:** `docs/releases/0.5.0.md`, `app/src/main/res/raw/changelog.txt`,
`metadata/io.github.manuelrtsch.sidetrack.yml`

The release is written: the notes and the changelog entry are in for **0.5.0** (decided, not
`1.0.0`), the notes call the relicence out plainly, and the F-Droid recipe names
`versionName: 0.5.0` with `versionCode: 681`. Only fixes are expected between here and the tag.

- [ ] **Re-pin the recipe if anything lands.** `versionCode` is `git rev-list --count HEAD` at the
      tagged commit; any commit after this one makes 681 wrong, and F-Droid fails a build whose
      APK and recipe disagree. Bump it to the count at the tag, in `Builds` and `CurrentVersionCode`
      both.
- [ ] Confirm the release date in the changelog entry (`5 Dec 2026`) is still the day it ships.
- [ ] Verify a clean clone at the release tag contains the complete corresponding source, including
      `native/`, and that no MIT-only wording remains outside `NOTICE.md` and the third-party
      licence files.
- [ ] Cut the tag per [`../dev/releasing.md`](../dev/releasing.md).

## YouTube Music adapter

**Where:** `provider-youtubemusic/`, [`dev/providers/youtubemusic.md`](../dev/providers/youtubemusic.md)

Slices A, B and C are on `main` and built into the app: `ServiceId.YouTubeMusic`, four search
scopes, album/artist/playlist pages with the paging cursors, an artist's shortlist and its
`VLOLAK5uy…` catalogue, both stations, playback through the shared Media3 runtime, the web sign-in
whose cookie opens the account's liked songs, saved albums, playlists and library artists, the route
that connects that account to a session started without one, and the writes that account unlocks
(likes, playlist create/add/remove/rename/delete). The Artists row was the last open question there
and is settled: it means the artists of the library's songs, not the subscriptions, so Follow stays
off ([`decisions.md`](decisions.md#youtube-musics-library-is-the-accounts-own-lists)). What is left
is one playback path; the provider note is the page to keep current.

- [ ] Slice D: SABR. The shape is decided — a loopback proxy rather than a `DataSource`, because
      SABR is a sequential millisecond-indexed flow and Media3 asks a byte offset it can only answer
      from bytes already read. What is left is the code and an audible check on the SP-01, on a
      track that extraction actually resolves as SABR. PoToken is decided the other way: not
      adopted, until the live suite reports an extraction that failed for a token reason. The
      licence no longer gates the adapter: the tree is
      [GPL-3.0-only](decisions.md#sidetrack-is-gpl-30-only), which is what shipping it requires.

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
