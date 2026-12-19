# Jellyfin

Jellyfin is a provider in `:provider-jellyfin`, built on `org.jellyfin.sdk:jellyfin-core` 1.9.4
(LGPL-3.0). The SDK is a generated API client only — URL builders, models, WebSockets, discovery —
with no player, queue or cache, so playback stays on the shared Media3 engine. Music libraries and
a books library's audiobooks are served. The capability matrix is in
[`../provider-capabilities.md`](../provider-capabilities.md).

## Sign-in and storage

The server floor is **Jellyfin 12.0**. SDK 1.9.x is generated against API 12.4 and declares 12.0.0
as its minimum, but it does not refuse an older server by itself: on 10.9.11 the password sign-in
succeeds and the first `GET /Items` fails in deserialization (`UserItemDataDto` has no `ItemId`,
which the SDK requires). Every screen then fails on a session that looked fine.

`SdkJellyfinAuthenticator` therefore asks the anonymous `/System/Info/Public` **before** sending the
password and rejects an older server by name ("That server runs Jellyfin 10.9.11. Sidetrack needs
Jellyfin 12.0 or newer."). An unreadable version string (fork, proxy) is let through and its reads
fail honestly. This is a floor, not a preference; revisit only by adding a second client.

Sign-in posts to `/Users/AuthenticateByName`. The session token lives in `JellyfinCredentialStore`
(`auth/JellyfinAuth.kt`) on top of `GuardedEncryptedStore`; `restore` reads it without a round trip,
and a revoked token becomes `AuthenticationExpired` on the first request. The password field is
optional, so accounts without one can still sign in. Quick Connect is not implemented.

After sign-in the session calls `postFullCapabilities` once, so the server knows the client and its
device profile.

## Catalog and search

`data/JellyfinApi.kt` is the seam: it reduces SDK DTOs to provider records, and `SdkJellyfinApi` is
the only class that touches the SDK.

- **Library**: favourite tracks, playlists, albums and favourite artists; album and playlist
  collections with pagination; artist detail, albums and top tracks. Artwork URLs are minted per
  call rather than stored.
- **Audiobooks**: a Jellyfin books library holds `AudioBook` items — one audio file per book. They
  are their own `BaseItemKind`, so no query for `Audio` ever answers them; the dedicated
  Audiobooks category queries them, and they read as the tracks they are — a book plays, resumes
  and likes like one. Its tiles hide the duration (a 97-minute book is not a song row), and the
  Tracks search scope and Liked Songs ask for `AudioBook` too.
- **Chapters**: every list query asks for `fields=Chapters`, so a `Track` holds a book's chapters
  in start order (`ChapterInfo` ticks converted to milliseconds) without a second request. A
  chapter without a name keeps no title: the server's placeholders are not copy Sidetrack shows.
  Chapters only feed Previous and Next on Now Playing — one press steps one chapter, and the first
  and last chapters fall through to the usual track skip; nothing else reads them, and a service
  that answers no chapters simply behaves as before.
- **Search**: `getSearchHints` split by scope; a hint's artwork uses the image item id it points at.
- **Track artwork**: a track has no picture of its own — `/Items/{trackId}/Images/Primary` answers
  404 — so it is pointed at its album item via `imageItemId`, and the tag is the album's
  `AlbumPrimaryImageTag`. A track search hint states neither, only `AlbumId`, so that row asks the
  album endpoint without a tag. Fixing this is what takes track rows (album pages, artist top
  tracks, the queue, the notification) off the album placeholder; albums and playlists were never
  affected, which is why the cover above a broken track list looked fine.
- **Playlist permissions**: the server's answer is unreliable, so every playlist is
  `PlaylistActions.ServerDecides` (`unconfirmed`): the action is offered, and the server can still
  refuse.

## Playback

1. `mediaInfoApi.getPostedPlaybackInfo(itemId, PlaybackInfoDto(userId, maxStreamingBitrate,
   deviceProfile = musicProfile))`. Take `playSessionId` (needed for progress) and the first media
   source. Play `transcodingUrl` (relative to `api.baseUrl`) with `requiredHttpHeaders` plus the
   `Authorization` header.
2. No `transcodingUrl`: direct play is `…/Audio/{id}/stream?static=true`, which serves the original
   file with byte ranges, so FLAC stays FLAC and seeking is a `Range` request.
3. **Never** use `getUniversalAudioStreamUrl` as a fallback: without a container it answers 500 with
   an HTML body, and Media3 reports "none of the available extractors could read the stream". That
   was the Jellyfin playback bug the posted-info path exists to prevent.
4. `AudioQuality` maps to `maxStreamingBitrate`: `Normal` 96 kbit/s, `Max` 320 kbit/s, `High`
   uncapped. The music `DeviceProfile` must state the ceiling explicitly, including for `High`, or
   the server may transcode FLAC to MP3 silently. Every cap is a transcode.

### Artwork headers

The SDK's URL builders do not append a token, and Sidetrack does not put `ApiKey` in image URLs.
`RemoteArtwork`/`RemoteArtworkImage` take a `headers` map, the map is part of the memory and disk
cache key, and its values are hashed — never written to a file name or a log line. The signed-in
service's headers sit in `ArtworkAccess`, installed at sign-in and cleared at sign-out, so rows, the
now-playing backdrop and the media notification send the same `Authorization` as the audio stream.
Spotify and the Subsonic family pass an empty map.

## Writes and playlists

- Favourite/unfavourite tracks, albums and artists. Jellyfin has no separate "saved" flag, so both
  map onto the favourite state.
- Create a playlist, add items and remove items.
- Playlist rename and delete are offered unconfirmed along with the item edits; see the capability
  matrix for the per-playlist answer.

## Progress and scrobbling

- `reportPlaybackStart` on start, `reportPlaybackProgress` every ~10 seconds and on pause/seek, and
  `reportPlaybackStopped` on stop.
- `markPlayedItem` only when the engine emits its end-of-track signal: a skip stops but never counts
  as a play.
- `getResumeItems` seeds the local `ResumePoint` at sign-in; local state is authoritative after that.

## Deliberately absent

- **Podcasts/shows** — Jellyfin has no podcast item type; a podcast library does not exist.
  Audiobooks in a books library are the only non-music audio Sidetrack reads, as above.
- **Loudness normalization** — no ReplayGain or loudness parameter on any endpoint.
- **Gapless** — engine-level, like every non-Spotify service.
- **Quick Connect** — password sign-in only; the password field is optional, so accounts without
  one can still sign in.
- **WebSockets and SDK discovery** — a like made in another client is not reflected until the next
  refetch; the plain server-URL form is enough for v1.
- **Servers older than 12.0** — refused at sign-in by the version probe above.

## Tests

`provider-jellyfin` runs offline unit tests by default against `FakeJellyfinApi`, plus direct
DTO-mapper and playback-URL tests. The integration suite is opt-in:

```sh
JELLYFIN_TEST_URL=http://127.0.0.1:8096 \
JELLYFIN_TEST_USER=demo JELLYFIN_TEST_PASSWORD=demo \
./gradlew :provider-jellyfin:testDebugUnitTest -PsidetrackIntegration --tests '*JellyfinIntegrationTest'
```

It skips when the variables are absent and is read-only. A throwaway `jellyfin/jellyfin:12.x`
container is the reference; never point it at a real instance. Anything older is refused at sign-in
before the suite runs a single case, which is correct and also means an `10.10.x` container proves
nothing about these tests.

A case in that suite asserts a mapping, so its query has to be one the server ranks that way. An
album's name returns an `MusicAlbum` hint and no `Audio` one on a healthy library, so the track
mapping is exercised with a track title and the album mapping with the album's own name scoped to
`SearchScope.Albums`. Do not widen the assertion to `hints.isNotEmpty()`: it would then pass on a
wrong `JellyfinKind` and leave `JellyfinCatalog.search`'s per-kind filters unverified.
