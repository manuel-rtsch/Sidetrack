# YouTube Music

`:provider-youtubemusic` serves YouTube Music through [InnerTubeX](https://github.com/MetrolistGroup/innertubex),
a Kotlin reimplementation of the InnerTube web client. There is **no public or documented API**: every
read walks the renderer tree a web response happens to carry, and every playback URL comes from a
player extraction the library performs for us. Sign-in is anonymous today — search and playback need
no account — so this is the only service Sidetrack speaks to without one. The capability answer is in
[`../provider-capabilities.md`](../provider-capabilities.md#youtube-music-branch-only).

**Licence, unresolved.** InnerTubeX and its `quackjs` dependency are GPL-3.0-only. Sidetrack is MIT
and ships an in-app [licence list](../../../app/src/main/java/io/github/manuelrtsch/sidetrack/Licence.kt),
so nothing from this module can reach `main` until that is settled. The decision is parked, not
taken: see [`../../todo/decisions.md`](../../todo/decisions.md). Everything below is branch work.

## Sign-in and storage

- Sign-in is `SignInKind.Anonymous`: there is no account, no browser, no field and no secret. The
  screen's primary action reads *Continue*, the provider answers with a `ServiceAccount` named
  "YouTube Music", and the session is remembered across launches.
- What is stored is one marker, in the encrypted store the other providers keep their credentials
  in. It is a flag, not a credential: losing it costs one keypress, which is why
  `CredentialPersistenceException` is not in the path.
- Store names come from `ServiceId.YouTubeMusic`, so the queue, history, resume point and settings
  files do not mix with another service's.
- **A real library needs a session**, and that is the open design question: InnerTubeX can carry one
  (`sapisid` resolution, `appendDelegatedSession`, and the like/subscribe/playlist bodies), but the
  only non-OAuth way in is capturing YouTube's cookies from a WebView, which no existing
  `SignInKind` describes. See [Remaining work](#remaining-work).

## Catalog and search

- The seam is `MusicApi`: `search(query, limit)` returns `YouTubeTrack` rows and `resolve(videoId)`
  returns a `YouTubeStream`. `InnerTubeMusicApi` is the only class that touches InnerTubeX, so the
  mapping layer and the catalog are tested against a fake.
- `MusicSearchTree` walks the renderer tree. It collects every `musicResponsiveListItemRenderer`,
  reads the flex columns (title, then `artist • album • duration` as separate runs, HTML-escaped),
  takes the video id from `playlistItemData` or the play button's watch endpoint, drops rows without
  one, and keeps the first of a duplicate. It also reads the continuation token; **the catalog does
  not use it yet**, so every search answers with the first page only and reports `hasMore = false`.
- **Search scope: Tracks only.** The other scopes are filter parameters the API accepts today, but
  their rows point at album, artist and playlist pages that do not exist yet, and a scope whose rows
  lead nowhere is the muted-button rule in reverse. They arrive with their destination pages.
- **No library sections.** `librarySections` is empty, so the Library row mutes every category and
  the home screen shows history only. That is the honest state for a signed-out catalog rather than
  an empty page behind a live button.
- `Track` is filled from what the row says: `videoId` is `id`, the artist name is also `artistId`
  (there is no channel id in a row), the album's browse id is unknown so `albumId` is empty,
  `durationMs` is parsed back out of the `m:ss` run, `artUrl` is the thumbnail with a size suffix,
  and `playable` follows the row's own flag. A duration the row omits becomes 0, which the player
  treats as "unknown" rather than "instant".

## Playback

- `resolvePlaybackSource` runs one extraction: `InnerTubeExtractor.extract` with
  `ContentHints(wantVideo = false)` and `AudioQuality.HIGH`, then hands the URL and its headers to
  the shared Media3 path. It is called on every play and every resume, so a stale queue entry
  re-resolves instead of 403-ing.
- The measured answer on an SP-01 is a `googlevideo.com` URL, `audio/webm`, codec `opus`, ~146 kbps,
  transport `direct`, client `VISIONOS`, no required headers, and a lifetime of about six hours.
- Three answers are not "direct": `HLS` (an `.m3u8` playlist Media3 can play), `direct (bounded
  range)` (`requireBoundedRange`, still a plain URL), and **SABR-only**, where the extraction offers
  no URL at all. SABR needs a `DataSource` over `SabrAudioStream`; until that exists the item is
  refused as `TrackUnavailable` with the reason, not offered and then failed at the player.
- Quality selection is off: `AudioQuality.HIGH` is fixed. Mapping the user's setting onto the
  extractor's quality enum is a separate decision, because YouTube's "high" is 256 kbps Opus rather
  than the three tiers the settings screen offers.

## Writes and playlists

None yet, and the runtime exposes no writer, so `Save to` is not offered anywhere. The transport
exists in the library — like/unlike, subscribe, `createPlaylist`, `editPlaylist`, add/remove items,
`deletePrivatelyOwnedEntity` — but every one of them needs the account described above, so writes
and sign-in land together.

## Progress and scrobbling

Nothing is reported and both capabilities are off. YouTube Music's watch history is a server-side
feature of the web player, not a documented endpoint, so there is nothing honest to call. Resume,
history and the play position still work because they are the app's own stores.

## Deliberately absent

- **Podcasts / shows** — YouTube Music has no episode typing that survives the renderer walk.
- **Radio** — reachable as `next` on an `RDAMVM<videoId>` playlist, but it is Slice B: the row walk
  for a station is a different renderer, and `supportsRadio` must stay off until it answers.
- **Follow artist** — a subscribe call exists; unmapped until sign-in.
- **Loudness normalization, gapless, quality selection** — see Playback.
- **Progress and scrobbling** — see above.
- **The debug screen** is not part of the provider: `YouTubeSpikeScreen` in `:app` is a
  `BuildConfig.DEBUG` measurement harness that reports transport, client, headers and URL lifetime
  for one resolve. It exists because those numbers are what the adapter is judged on.

## Tests

- `MusicSearchTreeTest` — hermetic. Pins the walk against hand-cut fixtures (columns, entities,
  duplicate and unplayable rows, continuation, a response that is not a search).
- `YouTubeMusicCatalogTest` — hermetic, against a fake `MusicApi`: the `Track` mapping, the empty
  library answer, the scope filter and the `TrackUnavailable` refusal for a stream with no URL.
- `YouTubeMusicAuthTest` — the anonymous session round-trips through a fake store and a cleared
  store reads as signed out.
- `InnerTubeMusicApiIntegrationTest` — opt-in, live, never in the default gate:

```bash
./gradlew :provider-youtubemusic:testDebugUnitTest -PsidetrackIntegration \
  --tests '*InnerTubeMusicApiIntegrationTest*'
```

  It searches (`YOUTUBE_MUSIC_QUERY`, default `boards of canada roygbiv`), resolves the first row,
  and HEADs the media URL, because a URL Media3 cannot fetch is not a working adapter.

## Remaining work

The spike measured the two halves it was written for — the renderer walk and a URL Media3 can start
— and Slice A turns that into a provider. What is left, in the order it blocks:

### Slice A — a search-only provider *(this branch)*

- [x] `ServiceId.YouTubeMusic`, `SignInKind.Anonymous`, `AuthInput.Anonymous` in `:core`.
- [x] `ServiceCapabilities.YouTubeMusic`: no library sections, `Tracks` only, every flag off.
- [x] `MusicApi` seam, `InnerTubeMusicApi`, `YouTubeMusicCatalog`, `YouTubeMusicAuth`,
      `YouTubeMusicProvider`, `YouTubeMusicRuntime`, store names.
- [x] Registered in `:app`: `KnownServices`, `AppSession.build`, the anonymous sign-in path.
- [x] Coverage floor, CPD list, docs.

### Slice B — paging and the pages a search points at

- [ ] Thread continuations: `MusicSearchTree` already returns the token, so `MusicApi` takes one and
      `MediaCatalog`'s `offset`/`limit` become a token walk. Until then every list is one page.
- [ ] The renderers each destination needs: `musicShelfRenderer`, `musicTwoColumnItemRenderer` (the
      album/artist grids), `musicCardShelfRenderer`, `musicResponsiveHeaderRenderer` (artist, album
      and playlist headers), `musicPlaylistShelfRenderer`.
- [ ] Browse ids: `FEmusic_liked_videos`, `FEmusic_library_albums`, `FEmusic_liked_playlists`,
      `VLPL…` (playlist), `MPREb…` (album), `UC…`/`MPLAUC…` (artist).
- [ ] Turn on `Artists`, `Albums`, `Playlists` in `searchScopes` together with the pages above, and
      `supportsRadio` with the `RDAMVM` station walk.

### Slice C — the account

- [ ] A `SignInKind` for cookie capture (or a TV device-code flow) and the credential store behind
      it: `sapisid`, expiry, refresh, and a signed-out shell that keeps search working.
- [ ] Then library sections: liked songs, saved playlists, saved albums, followed artists.
- [ ] Writes: `MediaLibraryWriter` + `PlaylistTransport` (like/unlike, create, add, remove, rename,
      delete) with the per-playlist permissions the service can actually report — it reports none,
      so `PlaylistActions.ServerDecides` is the honest default.

### Slice D — playback hardening

- [ ] SABR: a `DataSource` over `SabrAudioStream` (the library ships it) or a local proxy.
- [ ] PoToken: some clients require one per track (`ClientPoTokenCapabilities`); decide whether to
      adopt a provider, and what happens when it is missing.
- [ ] `requireBoundedRange` and HLS each need one live check before the transport is called done.
- [ ] Quality selection, if the three-tier setting can be mapped honestly.

### Always

- [ ] A licence answer that permits distribution. Nothing above changes this.
