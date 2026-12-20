# Subsonic family

`:provider-subsonic` is one adapter over the Subsonic/OpenSubsonic API at `/rest`, shared by the
picker entries **Navidrome**, **Nextcloud Music** and **Subsonic**. `SubsonicFamily` is the only
thing that varies between them: `ServiceId`, display name, the public demo, and the derived
credential and local-store names. Any entry connects to any compatible server; the entry is a label,
not a filter. The capability matrix is in [`README.md`](README.md).

## Sign-in and storage

- Sign-in is a server URL plus username and password, verified with a real `ping` before anything
  is persisted, so a typo lands on the form instead of becoming a stored session that cannot load.
- The password has to be kept: every request mints a fresh token from it. It lives in
  `SubsonicCredentialStore` (`auth/SubsonicAuth.kt`) on top of `GuardedEncryptedStore`, never in logs
  or UI state.
- **Token auth per request**: a random eight-byte salt, then `t = md5(password + salt)` with
  `u`, `s`, `v=1.16.1`, `c=Sidetrack` and `f=json` on the query string.
- The server address is normalised first (trim, add `http://` when the scheme is missing, reject
  anything that is not an http(s) host). Any family entry answers any Subsonic server.
- Store names are derived from the entry's `ServiceId` (`sidetracks_<id>`), so two servers on one
  device keep separate credentials, settings, queues and histories. `AppSession.build` routes every
  unknown service id through `SubsonicFamily.of(id)`, so another compatible product is one enum
  entry.
- Only Navidrome offers the public demo (`https://demo.navidrome.org`, `demo` / `demo`); the other
  entries leave the form literal.

## Catalog and search

- **Library**: starred tracks, albums and artists through `getStarred2`; playlists through
  `getPlaylists`; albums through `getAlbumList2?type=alphabeticalByName` with offset/size; artist
  detail, albums and top tracks through `getArtist`. Artwork URLs are minted per call from the
  `coverArt` id.
- **Search**: `search3` per requested scope. Subsonic has no playlist search scope, so the playlist
  scope filters the account's own playlist names locally, then applies offset and limit.
- Paging is offset/size on every list; the adapter reports `hasMore` from whether a full page came
  back.

## Playback

- The playable source is the authenticated `stream` endpoint, through the shared
  `PlaybackController` over Media3 — so the media session, notification, audio focus, queue and
  history behave as for every other Media3-backed service.
- `AudioQuality` maps to `maxBitRate`: `Normal` 96 kbit/s, `Max` 320 kbit/s, and `High` leaves the
  server free to pick (so FLAC is not capped). The ceiling applies to the next track.
- Loudness normalization adds `replayGain=true` when the toggle is on.
- Gapless is not enabled for this family: a server stream may be transcoded and its next URL is
  another request, so the preference stays off rather than promising a seam the transport cannot
  guarantee.

## Writes and playlists

- Star/unstar tracks, albums and artists; create a playlist; add and remove playlist items; rename
  and delete.
- **Removal takes the row the caller acted on** (`index: Int? = null`): Subsonic removes by
  position, so with a duplicate track the named row decides. Without a named row the last match
  goes. A row that no longer holds the item is ignored. `addToPlaylist` returns the appended row's
  0-based position in the playlist's whole list (the previous size), which
  `PlaylistController.add` passes straight to removal; it is never a page-local index.
- **Playlist permissions are derived, not reported.** There is no per-playlist flag, so the
  adapter compares the playlist's `owner` with the signed-in username. A foreign playlist is
  `PlaylistActions.None` and the writer refuses before sending `updatePlaylist`. An ownerless
  playlist is offered unconfirmed; a playlist the account just created is always editable.
- Rename and delete follow the same owner rule as add and remove.

## Progress and scrobbling

Resume, history and the play position are the app's own stores, so they work without the server.
This module sends no progress or scrobble request: `SubsonicApi` has no `scrobble` call and no
reporter is wired, so `/rest/scrobble` — and with it Navidrome's play counts and recently played —
stays untouched. [`../../todo/open.md`](../../todo/open.md#subsonic-report-plays-to-the-server)
has the route.

## Deliberately absent

- **Podcasts** — Navidrome registers the podcast endpoints as HTTP 501 stubs and upstream support is
  unmerged, so there is nothing to read.
- **Follow artist** — `isFollowed` returns `null` and `setFollowed` is a no-op.
- **Gapless** — a server stream may be transcoded and the next URL is another request; the
  preference stays off for this family.
- **A per-playlist edit flag** — the API does not provide one, so ownership is the best available
  answer.

## Tests

`provider-subsonic` runs offline unit tests by default: `SubsonicApiTest` covers URL and token
construction, response mapping and error codes; `SubsonicRuntimeTest` covers the runtime and its
stores. The integration suite is opt-in:

```sh
NAVIDROME_TEST_URL=https://demo.navidrome.org \
NAVIDROME_TEST_USER=demo NAVIDROME_TEST_PASSWORD=demo \
./gradlew :provider-subsonic:testDebugUnitTest -PsidetrackIntegration --tests '*SubsonicIntegrationTest'
```

It skips when the variables are absent and is read-only. Point it at a throwaway Navidrome or
another Subsonic-compatible server; never at an account whose library matters.
