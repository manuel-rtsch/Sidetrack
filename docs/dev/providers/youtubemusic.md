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

- The seam is `MusicApi`: `search(query, scope, continuation)`, `collection(browseId, continuation)`,
  `artist(browseId)`, `radio(station, continuation)` and `resolve(videoId)`. `InnerTubeMusicApi` is
  the only class that touches InnerTubeX, so the walks and the catalog are tested against fixtures
  and a fake.
- **Three walks, one row reader.** `MusicSearchTree` reads a search shelf; `MusicBrowseTree` reads a
  collection page, an artist page and a radio queue; `MusicRows` reads the one renderer all of them
  share (`musicResponsiveListItemRenderer`) as four different things. It decides by *what a run
  links to* — a `UC…` channel is an artist, an `MPREb…` page is an album — rather than by column
  order, which is the part YouTube reorders first.
- **Paging is a token chain.** YouTube Music never answers "rows 20 to 40"; a shelf answers its rows
  plus a `nextContinuationData.continuation`, and a continuation request answers under
  `continuationContents.musicShelfContinuation` instead of the shelf renderer. `MediaCatalog`'s
  `offset` is therefore served by a cursor that keeps the rows fetched so far and the token that
  follows them: an offset inside the window is free, an offset past it walks the chain forward, and
  the walk is capped per call. A continuation is a *ranked stream*, not a window, so it can repeat a
  row it already sent — the cursor de-duplicates, because a list that shows a row twice paged wrong.
- **Four search scopes, each with its destination.** Songs play; album rows open `MPREb…` pages;
  artist rows open `UC…` pages; playlist rows open `VLPL…` pages. A scope ships with the page its
  rows point at, never before it.
- **Radio is the queue, not a playlist.** A station is `next` on a playlist id: `RDAMVM<videoId>` for
  a track, and for an artist whatever its page's radio button names (`startRadioButton →
  buttonRenderer.navigationEndpoint.watchEndpoint`, which also carries the seed `videoId` and a
  `params` of `wAEB`). No formula turns a channel id into an artist station — the button is the only
  place YouTube prints one, and an artist page without it has no radio.
- **No library sections.** `librarySections` is empty, so the Library row mutes every category and
  the home screen shows history only. That is the honest state for a signed-out catalog rather than
  an empty page behind a live button.
- `Track` is filled from what the row says: `videoId` is `id`, `artistId` is the row's `UC…` link and
  falls back to the name when the row has none, `albumId` is its `MPREb…` link (or the page's own id
  inside an album), `durationMs` is parsed back out of the `m:ss` run — the flex column on a search
  shelf, the fixed column on a collection page — `artUrl` is the largest thumbnail, and `playable`
  follows the row. A duration the row omits becomes 0, which the player treats as "unknown" rather
  than "instant".

## Playback

- `resolvePlaybackSource` runs one extraction: `InnerTubeExtractor.extract` with
  `ContentHints(wantVideo = false)` and `AudioQuality.HIGH`, then hands the URL and its headers to
  the shared Media3 path. It is called on every play and every resume, so a stale queue entry
  re-resolves instead of 403-ing.
- The measured answer on an SP-01 is a `googlevideo.com` URL, `audio/webm`, codec `opus`, ~146 kbps,
  transport `direct`, client `VISIONOS`, no required headers, and a lifetime of about six hours.
- Only an `http`/`https` URL becomes a `PlaybackSource`. That check is not defensive: when the
  extractor chooses SABR it hands back a **`sabr:` pseudo URL**, measured on the live endpoint, and
  the first version of this mapper passed it through as "direct" — so Media3 was asked to fetch a
  URL it can never open. `ExtractedAudio.toYouTubeStream` is now a pure function with tests of its
  own, and the other three answers are named rather than assumed: `HLS` (an `.m3u8` playlist Media3
  can play), `direct (bounded range)` (`requireBoundedRange`, still a plain URL), and SABR, which is
  refused as `TrackUnavailable` with the reason instead of being offered and failing at the player.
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
- **Artist stations by id** — an artist page names its station, so radio works from the page; a
  channel id alone does not resolve to one, and this adapter will not guess a format for it.
- **Follow artist** — a subscribe call exists; unmapped until sign-in.
- **Loudness normalization, gapless, quality selection** — see Playback.
- **Progress and scrobbling** — see above.
- **The debug screen** is not part of the provider: `YouTubeSpikeScreen` in `:app` is a
  `BuildConfig.DEBUG` measurement harness that reports transport, client, headers and URL lifetime
  for one resolve. It exists because those numbers are what the adapter is judged on.

## Tests

- `MusicSearchTreeTest` and `MusicBrowseTreeTest` — hermetic, against **recorded** answers. Every
  fixture under `src/test/resources/youtube` is a live response cut to two rows per shelf, so the
  tests assert what YouTube actually sends without keeping the rest of it.
- `FixtureCaptureIntegrationTest` — opt-in, live: re-records those fixtures. It is also how the
  renderer names and browse ids were found; `git diff src/test/resources` says what YouTube changed.
- `YouTubeMusicCatalogTest` — hermetic, against a fake `MusicApi`: the four mappings, the scope
  filter, the empty library answer, the token walk (including a repeated row and an offset past the
  window), album versus playlist collections, the remembered collection header, artist paging, both
  stations, and the `TrackUnavailable` refusal.
- `MusicStreamTest` — hermetic: what may become a `PlaybackSource`, including the `sabr:` case.
- `YouTubeMusicAuthTest` — the anonymous session round-trips through a fake store and a cleared
  store reads as signed out.
- `InnerTubeMusicApiIntegrationTest` — opt-in, live, never in the default gate:

```bash
./gradlew :provider-youtubemusic:testDebugUnitTest -PsidetrackIntegration \
  --tests '*InnerTubeMusicApiIntegrationTest*'
```

  It searches every scope and follows a continuation, opens the album, playlist and artist pages it
  finds, starts both stations, resolves a row and HEADs the media URL — because a URL Media3 cannot
  fetch is not a working adapter, and a page that opens with no rows is not a page.

## Remaining work

The spike measured the two halves it was written for — the renderer walk and a URL Media3 can start
— and Slice A turns that into a provider. What is left, in the order it blocks:

### Slice A — a provider, not a spike *(this branch)*

- [x] `ServiceId.YouTubeMusic`, `SignInKind.Anonymous`, `AuthInput.Anonymous` in `:core`.
- [x] `ServiceCapabilities.YouTubeMusic`: no library sections, no account, no writes.
- [x] `MusicApi` seam, `InnerTubeMusicApi`, `YouTubeMusicCatalog`, `YouTubeMusicAuth`,
      `YouTubeMusicProvider`, `YouTubeMusicRuntime`, store names.
- [x] Registered in `:app`: `KnownServices`, `AppSession.build`, the anonymous sign-in path.
- [x] Coverage floor, CPD list, docs.

### Slice B — paging and the pages a search points at *(this branch)*

- [x] Continuations: the token is threaded through `MusicApi` and turned into an offset by the
      catalog's cursors, including the continuation-page renderers.
- [x] The renderers the destinations need: `musicShelfRenderer`, `musicPlaylistShelfRenderer`,
      `musicResponsiveHeaderRenderer`, `musicImmersiveHeaderRenderer`, `musicCarouselShelfRenderer`
      with `musicTwoRowItemRenderer`, and `playlistPanelRenderer` for the queue.
- [x] Browse ids: `MPREb…` (album), `VLPL…` (playlist), `UC…` (artist), `RDAMVM…`/`RDEM…` (stations).
- [x] `Artists`, `Albums` and `Playlists` search scopes and `supportsRadio`, each with its page.
- [ ] The library browse ids (`FEmusic_liked_videos`, `FEmusic_library_albums`,
      `FEmusic_liked_playlists`) — they are the Library sections, so they belong to Slice C.
- [ ] `supportsArtistSongs`: the artist page prints a five-song shortlist, and the rest of the
      catalogue is behind its own `VLOLAK5uy…` playlist. Wiring that would turn the flag on; until
      then the artist page offers top songs only.

### Slice C — the account

- [ ] A `SignInKind` for cookie capture (or a TV device-code flow) and the credential store behind
      it: `sapisid`, expiry, refresh, and a signed-out shell that keeps search working.
- [ ] Then library sections: liked songs, saved playlists, saved albums, followed artists.
- [ ] Writes: `MediaLibraryWriter` + `PlaylistTransport` (like/unlike, create, add, remove, rename,
      delete) with the per-playlist permissions the service can actually report — it reports none,
      so `PlaylistActions.ServerDecides` is the honest default.

### Slice D — playback hardening

- [ ] SABR: a `DataSource` over `SabrAudioStream` (the library ships it) or a local proxy. Measured
      once in the live suite, so it is not hypothetical: without this, some resolutions are refusals.
- [ ] PoToken: some clients require one per track (`ClientPoTokenCapabilities`); decide whether to
      adopt a provider, and what happens when it is missing.
- [ ] `requireBoundedRange` and HLS each need one live check before the transport is called done.
- [ ] Quality selection, if the three-tier setting can be mapped honestly.

### Always

- [ ] A licence answer that permits distribution. Nothing above changes this.
