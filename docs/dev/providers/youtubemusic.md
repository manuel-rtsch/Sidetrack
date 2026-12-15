# YouTube Music

`:provider-youtubemusic` serves YouTube Music through [InnerTubeX](https://github.com/MetrolistGroup/innertubex),
a Kotlin reimplementation of the InnerTube web client. There is **no public or documented API**: every
read walks the renderer tree a web response happens to carry, and every playback URL comes from a
player extraction the library performs for us. Search, playback and radio need no account; the
account is what opens the user's own library (see [Sign-in and storage](#sign-in-and-storage)). The capability answer is in
[`../provider-capabilities.md`](../provider-capabilities.md#youtube-music).

**Licence: this module is why Sidetrack is GPL-3.0-only.** InnerTubeX and its `quackjs` dependency
are GPL-3.0-only, so an APK that links them is a combined GPL-3.0-only work; `LICENSE` reads
GPL-3.0-only for the same reason, and the choice is recorded in
[`decisions.md`](../../todo/decisions.md#sidetrack-is-gpl-30-only). InnerTubeX offers no later-version
option, so the licence is `GPL-3.0-only`, never `-or-later`. Releases up to and including 0.4.6 stay
available under the MIT they were published under; [`NOTICE.md`](../../../NOTICE.md) carries that
grant.

## Sign-in and storage

- **Two ways in, one session type.** `SignInKind.Web` opens YouTube's own sign-in page in the app's
  web view; the screen also offers *No account*, because search and playback answer without
  one. Both end as one `YouTubeSession`: the account carries the cookies, the anonymous session
  carries none, and the runtime builds its client the same way either way.
- **The cookies are the credential.** There is no OAuth redirect to reuse, so the login is YouTube's
  normal web login — password, second factor, passkeys, whatever the account has — and what Sidetrack
  keeps is the cookie header the page left on `music.youtube.com`. `SAPISID` (or `__Secure-3PAPISID`)
  is what turns it into an authenticated request: InnerTubeX hashes it per request, and
  `hasSapCookieAuth()` is the only test of whether a session is real.
- **A captured session is verified before it is stored.** `InnerTubeAccountCheck` applies the cookies
  to a throwaway client and asks `account/accounts_list`, the endpoint the web player itself uses to
  switch channels — as the plain `WEB` client, because asked as `WEB_REMIX` the same call answers
  `200` with `selectText: "OK"` and no accounts, which is indistinguishable from a refused cookie.
  The answer that works arrives as a `channelSwitcherPageRenderer`: its `accountItemRenderer`s name the
  account in `simpleText` (the popup menu that lists the same account uses `runs`), and its selected
  channel usually offers only a `datasyncIdToken`, so that is the identity the session records. That answers both questions at once: whether YouTube accepts the cookies, and
  which account (personal or brand) they belong to. A refused cookie is `AuthenticationExpired` and
  nothing is written; a session that looks signed in and fails on the first library call is worse.
- **The page values are the provider's, not the app's.** `SignInKind.Web.pageValues` names three
  expressions the app evaluates on the signed-in page — `VISITOR_DATA`, `DATASYNC_ID` and
  `SESSION_INDEX` — because the API wants them beside the cookie. `SESSION_INDEX` becomes the
  `X-Goog-AuthUser` index, and `DATASYNC_ID` is what attributes a request to a brand account; both
  default (`"0"`, absent) when the page publishes neither. The app reads and passes them, and never
  interprets them.
- **What is stored** is one `{signedIn, session}` record in the encrypted store the other providers
  keep their credentials in: the cookie, the account index and tokens, and the account's display name
  for the label. A session is never printed or logged (`YouTubeSession.toString()` names only whether
  it carries an account), and `CredentialPersistenceException` is in the account path because losing
  a cookie costs a full sign-in, not one keypress.
- **An anonymous session is a marker, not a credential.** Skipping the page stores the signed-in flag
  and no cookie, so a keystore that refuses the write costs one keypress rather than an account.
- Store names come from `ServiceId.YouTubeMusic`, so the queue, history, resume point and settings
  files do not mix with another service's.
- **What the user sees.** The page is Google's, typed on the phone's own keyboard — on the SP-01 the
  keypad is the keyboard — and Google decides whether it will accept an embedded viewer at all. That
  is why *No account* sits beside the page rather than behind it: a refused sign-in must
  never be a screen a user cannot leave.
- **Without an account the UI hides the account's features.** The session is still live, so search,
  playback and radio stay; Library, likes, artist follow and every playlist write disappear rather
  than being offered and answered with `NotConnected`. The Library says *Your library needs an
  account* and puts *Connect account* in its action bar. The app derives this from the runtime's
  `accountLinked` flow (`ServiceCapabilities.forLinkedAccount`), so nothing is hidden for a service
  whose session *is* its account.
- **Connecting an account after skipping.** The session already exists, so this is not the picker's
  sign-in gate: `LinkableAccountRuntime` tells Settings that a live session carries no account, and
  the *Connect account* row opens the same `SignInKind.Web` page under a second route. The account is
  stored, `onSignedIn` rebuilds the InnerTube client, and the library sections fill in.
- **A refused cookie ends the account, not the session.** When YouTube answers 401 or 403 to a
  library read, the provider forgets the credential, keeps the session as the anonymous one and
  reports `AuthenticationExpired` once; a second read answers an empty page rather than the same
  failure, and Settings says *No account* with the page one press away. A 5xx or a dead connection is
  not an expiry and leaves the cookie alone. There is no refresh flow to try, because YouTube
  publishes none for cookies. See [Remaining work](#remaining-work).

## The library

- **One address per section.** `FEmusic_liked_videos` (liked songs), `FEmusic_liked_playlists`,
  `FEmusic_liked_albums` and `FEmusic_library_corpus_track_artists` (the artists of the songs in the
  library) are the addresses the web player itself uses. `MusicLibraryTree.browseIdOf` is the one
  place they are written down; a section without an address answers an empty page.
- **The Artists row means the artists of the library's songs, not the subscriptions.** YouTube's own
  Artists view is that list — each row carries a song count and opens the songs *in the library* —
  and a subscription is the separate Subscriptions section (`FEmusic_liked_artists`), which this app
  has no row for. `MPLAUC…` is what the section answers for a row: the library's list of that
  artist's songs, whose prefix `MusicRows` strips so the tap opens the artist page every other
  screen opens. Because nothing a user can follow here is visible here, `supportsFollowArtist` stays
  off even though `subscribeChannel` is wired behind it; the reasoning is in
  [`../../todo/decisions.md`](../../todo/decisions.md#youtube-musics-library-is-the-accounts-own-lists).
- **The container follows the section.** Liked songs and artists answer a `musicShelfRenderer` of
  list rows — the same renderer a search shelf uses, read by the same `MusicRows`. Saved albums and
  playlists answer a `gridRenderer` of `musicTwoRowItemRenderer` cards, and their continuation is a
  `gridContinuation` of the same cards. The section decides which walk runs, so a page that carries
  both kinds cannot be read as the wrong one.
- **A playlist card's page id is on its title run.** The card-level navigation is the play action; the
  `VL…` page address sits on the title's browse endpoint. When only a `watchEndpoint.playlistId`
  exists, the `VL` prefix is what turns it into a page address.
- **Anonymous sessions never ask.** The catalog answers an empty page without a request, because
  YouTube would answer a visitor's empty "library" and the UI would print that as if the account had
  nothing in it. The capability set follows `accountLinked`: an anonymous session removes the four
  library sections, so the Library shows its account-required page instead of four empty categories.
- **Not here yet:** a targeted read for save state. YouTube Music has no "is this liked" call, so
  `isSaved` answers null and the heart follows the liked-songs page the app already loaded. Following
  answers null for the same reason and stays unoffered: see above.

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
- **An artist's catalogue is a playlist.** The page's "Top songs" heading links a `VLOLAK5uy…`
  playlist holding every song the service carries for that artist; the shelf underneath is only ever
  five rows. So the artist screen offers *All songs* beside the shortlist, and both read the same
  walk: the shortlist is the page, the catalogue is a collection page.
- **Radio is the queue, not a playlist.** A station is `next` on a playlist id: `RDAMVM<videoId>` for
  a track, and for an artist whatever its page's radio button names (`startRadioButton →
  buttonRenderer.navigationEndpoint.watchEndpoint`, which also carries the seed `videoId` and a
  `params` of `wAEB`). No formula turns a channel id into an artist station — the button is the only
  place YouTube prints one, and an artist page without it has no radio.
- **The four library sections are on, and a signed-out session hides them.**
  `librarySections` names Liked, Playlists, Albums and Artists, so a connected session keeps them in
  place; an anonymous session removes them at the capability seam, and the Library shows a
  *Your library needs an account* page with a connect action instead of four empty categories. The
  catalog still answers an empty page without a request, because YouTube would answer a visitor's
  empty "library" and the UI would print that as if the account had nothing in it.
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
  transport `direct`, client `VISIONOS`, no required headers, and a lifetime of about six hours
  (~21 500 s). The same extraction from a desktop answered `audio/webm` `opus` 158 kbps, and an
  earlier run before the Songs filter existed answered `audio/mp4` `mp4a.40.2` 130 kbps — a `HEAD`
  on the media URL answered 200 in every case.
- Only an `http`/`https` URL becomes a `PlaybackSource`. That check is not defensive: when the
  extractor chooses SABR it hands back a **`sabr:` pseudo URL**, measured on the live endpoint, and
  the first version of this mapper passed it through as "direct" — so Media3 was asked to fetch a
  URL it can never open. `ExtractedAudio.toYouTubeStream` is a pure function with tests of its own,
  and the four answers are named rather than assumed: `HLS` (an `.m3u8` playlist Media3 can play),
  `direct (bounded range)` (`requireBoundedRange`, still a plain URL), `direct`, and
  `SABR (loopback)` — the `sabr:` answer served from a localhost URL, described below. A `sabr:`
  answer whose proxy could not be opened is still refused as `TrackUnavailable` with the reason.
- **SABR is served, not spoken.** When the extractor picks SABR there is no file to fetch: the answer
  is a `SabrBootstrap` and a flow indexed in milliseconds. `SabrPlayback` binds a socket on
  `127.0.0.1` and hands the player `http://127.0.0.1:<port>/sabr/<token>`, so ExoPlayer keeps its own
  extractor, loader, seek map and buffer — the same path every other provider's stream takes. The
  URL carries a random 128-bit token per play, and the socket is bound to the loopback address rather
  than to a name, so nothing off the device can address it.
- **The Range answer needs no byte↔time map.** `SabrByteStream` keeps the last 2 MB it read: an
  offset inside that window is copied out of memory, an offset further on is reached by reading and
  discarding, and an offset behind the window restarts the flow at zero and drops forward to the same
  offset. A seek is therefore never wrong, only slow at worst, and the window is bounded so a long
  track cannot pin the heap. Nothing is fetched until a request asks for a byte, so a paused track
  costs no traffic.
- **A play ages out instead of being torn down.** The playback contract has no stop callback to hang
  a socket on, so what bounds a play is demand and time: four plays are kept (a queue has a current
  and a next), a play nobody has asked about for three minutes drops its flow and its window while
  keeping its URL answerable, and `InnerTubeMusicApi.close()` — sign-out, a new account, an expired
  cookie — closes all of them. A resumed track past the idle window pays for a re-read from the
  start, which is the same trade a backward seek makes.
- **Measured on *Africa* (5 033 628 bytes),** by `SabrPlaybackIntegrationTest` against the live
  endpoint: `sabrFirst` answers `SABR (loopback)` at 145 kbps `audio/webm`, the whole body arrives
  with the length the extraction promised and starts with the WebM EBML header (`1a 45 df a3`), and
  `Range: bytes=2516814-…` answers `206` with the bytes that belong at that offset.
- **And heard on the SP-01.** With `resolve` temporarily asking for SABR first — the only way to
  reach this path, because the ordinary request answers `direct` — a build on the device opened three
  loopback proxies as tracks changed, reported `state=3` with the position advancing
  (13.3 s → 17.3 s) and played audibly. One connection ended as `Broken pipe`: that is a player
  walking away from a load, which the proxy logs at debug and does not report.
- **An extractor refusal keeps its reason.** InnerTubeX refuses by *throwing* — `StreamResolveException`,
  an `IllegalStateException` — so before `ExtractionFailure` mapped it, a withdrawn or age-gated track
  fell through the catalog's generic `catch` as `Network`: the user was told the service could not be
  reached, and a track that can never play read as one that might play later. `NETWORK` is now the
  only reason that stays retryable; every other reason is `TrackUnavailable` with the library's own
  words as the diagnostic. The library's list has no token member, so a PoToken failure arrives as
  `NO_PLAYABLE_STREAM` — which is why the PoToken trigger below is a diagnosis, not a flag.
- **Quality maps onto three requests, not three bitrates.** `AudioQuality.Normal` pins the extractor's
  `LOW`; `High` (the app's default) leaves the pick to the extractor (`AUTO`); `VeryHigh` pins `HIGH`,
  the top Opus tier YouTube serves. There is no 320 kbps stream, so `VeryHigh` and `High` can land on
  the same answer — measured in the live suite as 50.6 kbps for `Normal` and 145 kbps for both of the
  others — and that is the honest limit of the setting rather than a label promising a bitrate.

## Writes and playlists

- **A save is a like.** YouTube Music's library *is* the liked list, so `setSaved(track)` calls
  `like/like` or `like/removelike`. Only tracks are saved: the service has no album save, and a
  playlist is liked rather than saved, which is why a collection reports `saveable = false`.
- **Playlists are ordinary `browse/edit_playlist` writes.** Add, remove, rename and delete exist as
  four calls, and creating one is `playlist/create` followed by one add per seed. A created playlist
  is addressed with the `VL` prefix a listed one has, so the page it opens is the same page.
- **A removal takes an entry id, not a video id.** A playlist can hold the same song twice, and
  YouTube removes one *entry*: `playlistItemData`'s `setVideoId` is read off the page as the owner
  and kept with the row. An entry the open page never printed is refused with a "open it again"
  message instead of a guessed removal, and the row de-duplication keys on the entry, so two copies
  stay two rows.
- **The service reports no permissions.** Every playlist page answers
  `PlaylistActions.ServerDecides`, so the buttons are offered and a refusal arrives as
  `NotAllowed` with YouTube's own words. A write drops the cached page it changed, so re-opening a
  playlist reads the service rather than the rows from before the edit.
- **Every write needs the account, and no button is offered without one.** A visitor gets
  `NotConnected` if a write ever reaches the catalog, because YouTube answers a visitor's like with
  a refusal. The UI no longer reaches that point: an anonymous session removes save, follow and all
  playlist-edit capabilities, so the heart, Save to, the Save tile, New playlist and the editors
  are absent. The same rule covers collection rows in search (`canSaveCollection`), which otherwise
  would still show Save beside a row the account cannot write.

## Progress and scrobbling

Nothing is reported and both capabilities are off. YouTube Music's watch history is a server-side
feature of the web player, not a documented endpoint, so there is nothing honest to call. Resume,
history and the play position still work because they are the app's own stores.

## Deliberately absent

- **Podcasts / shows** — YouTube Music has no episode typing that survives the renderer walk.
- **Artist stations by id** — an artist page names its station, so radio works from the page; a
  channel id alone does not resolve to one, and this adapter will not guess a format for it.
- **Follow artist** — `subscribeChannel` works, but a subscription lands in YouTube's
  Subscriptions section, not in the Artists row this app reads, so the capability stays off: a
  button that changes nothing the app can show is worse than no button.
- **Loudness normalization and gapless** — see Playback. Quality selection is mapped onto the
  extractor's three requests.
- **Progress and scrobbling** — see above.
- **The debug screen is gone.** `YouTubeSpikeScreen` in `:app` was a `BuildConfig.DEBUG` harness that
  printed transport, client, headers and URL lifetime for one resolve. It was removed with its
  route and its Settings row: `InnerTubeMusicApiIntegrationTest` reports the same numbers and is
  the check that fails when they change.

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
- `MusicStreamTest` — hermetic: what may become a `PlaybackSource`, including the `sabr:` case and
  the loopback URL it may be replaced by.
- `SabrByteStreamTest` — hermetic, against a fake chunk flow: in-order reads, a forward offset that
  is read and dropped, a window hit, a window miss that restarts, the end of the stream, a read that
  spans chunks, a failed flow that stays a failure, and hibernation. This is the layer that decides
  whether a seek is right, so it is tested without a socket and without YouTube.
- `SabrProxyTest` — a real loopback socket and a real `HttpURLConnection`: the whole body, an `N-M`
  range, an open-ended range, two offsets on one play, `HEAD`, a token that is not this play, a range
  past the end, a refused method, and an unknown length that promises no ranges.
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
- `SabrPlaybackIntegrationTest` — opt-in, live, the same command with its own `--tests` filter: it
  extracts with `sabrFirst`, which is the only way to reach the proxy (the ordinary request answers
  a direct URL for this client), then fetches the whole body over loopback, checks it against the
  length the extraction promised, checks the WebM header, and seeks into its middle for a `206` whose
  bytes are the ones that belong at that offset. `YOUTUBE_MUSIC_VIDEO` names another track; the
  proxy's own port changes every run, so nothing is pinned to an address.

## Remaining work

The spike measured the two halves it was written for — the renderer walk and a URL Media3 can start
— and Slice A turns that into a provider. What is left, in the order it blocks:

### Slice A — a provider, not a spike *(on `main`)*

- [x] `ServiceId.YouTubeMusic`, `SignInKind.Anonymous`, `AuthInput.Anonymous` in `:core`.
- [x] `ServiceCapabilities.YouTubeMusic`: no library sections, no account, no writes.
- [x] `MusicApi` seam, `InnerTubeMusicApi`, `YouTubeMusicCatalog`, `YouTubeMusicAuth`,
      `YouTubeMusicProvider`, `YouTubeMusicRuntime`, store names.
- [x] Registered in `:app`: `KnownServices`, `AppSession.build`, the anonymous sign-in path.
- [x] Coverage floor, CPD list, docs.

### Slice B — paging and the pages a search points at *(on `main`)*

- [x] Continuations: the token is threaded through `MusicApi` and turned into an offset by the
      catalog's cursors, including the continuation-page renderers.
- [x] The renderers the destinations need: `musicShelfRenderer`, `musicPlaylistShelfRenderer`,
      `musicResponsiveHeaderRenderer`, `musicImmersiveHeaderRenderer`, `musicCarouselShelfRenderer`
      with `musicTwoRowItemRenderer`, and `playlistPanelRenderer` for the queue.
- [x] Browse ids: `MPREb…` (album), `VLPL…` (playlist), `UC…` (artist), `RDAMVM…`/`RDEM…` (stations).
- [x] `Artists`, `Albums` and `Playlists` search scopes and `supportsRadio`, each with its page.
- [x] The library browse ids (`FEmusic_liked_videos`, `FEmusic_liked_playlists`,
      `FEmusic_liked_albums`, `FEmusic_library_corpus_track_artists`) — the four sections, read by
      `MusicLibraryTree` in Slice C.
- [x] `supportsArtistSongs`: the artist page prints a five-song shortlist, and the rest of the
      catalogue is behind its own `VLOLAK5uy…` playlist. The shortlist's own heading is the only
      place that address appears, so `MusicBrowseTree.artistPage` reads it from
      `musicShelfRenderer.title`'s browse endpoint and `YouTubeMusicCatalog.artistSongs` pages the
      playlist on the same token chain as an album — no second walk, no offset. An artist page that
      names no such playlist answers emptily instead of repeating the shortlist.

### Slice C — the account

- [x] `SignInKind.Web`, the in-app sign-in page, cookie capture, verification against
      `account/accounts_list`, and the encrypted session record behind it.
- [x] *No account* beside the page, so a signed-out shell keeps search, playback and radio
      working — the session is a marker, not a missing one.
- [x] Settings → Account: connect (or replace) an account after skipping. `LinkableAccountRuntime`
      carries the `accountLinked` signal, the *Connect account* row opens the same web page on its own
      route, and the sign-in rebuilds the client for the new identity.
- [x] Cookie expiry: a 401/403 on a library read forgets the cookie, keeps the anonymous session and
      says so once. The read after it is an empty library, not a second failure.
- [x] Library sections: liked songs, saved playlists, saved albums, library artists — one browse
      address and one container shape each, paged on the same token chain as everything else.
- [x] Followed artists — **decided, nothing to build.** The one Artists row means the artists of
      the library's songs. That is YouTube's own Artists view (each row carries a song count and
      opens the songs saved to the library), while `FEmusic_liked_artists` is the separate
      Subscriptions section the app has no row for. Follow stays off; see
      [`../../todo/decisions.md`](../../todo/decisions.md#youtube-musics-library-is-the-accounts-own-lists).
- [x] Writes: `PlaylistTransport` (create, add, remove, rename, delete) and `setSaved` as a like,
      with the per-playlist permissions the service can report — it reports none, so
      `PlaylistActions.ServerDecides` is the honest default.

### Slice D — playback hardening

- [x] SABR — **a loopback proxy, not a `DataSource`** (`SabrByteStream`, `SabrProxy`,
      `SabrPlayback`). The shape is argued in [Playback](#playback): a 2 MB window over the flow,
      served on a tokenised `127.0.0.1` socket, with a restart-and-drop for a range it no longer
      holds. Only SABR takes it — `direct` and HLS keep their plain URL — and the live suite prints
      which transport it got. The audible check is done — heard on the SP-01, see
      [Playback](#playback) — and it needs a build whose `resolve` asks for SABR first, because
      extraction answers `direct` for the client the app uses; the live test does the same through
      `resolveWithSabr`.
- [ ] PoToken — **decided: not adopted, and the decision has a trigger.** Adopting it means a hidden
      WebView running Google's attestation JavaScript inside the app: a second browser stack and a
      fingerprinting surface in a music player. The measured VISIONOS path needs none, and a client
      that demands one already fails with a named refusal instead of a broken stream. Revisit only
      if `InnerTubeMusicApiIntegrationTest` starts reporting an extraction that failed for a token
      reason; the shape then is opt-in per service, a WebView alive only while minting, and the
      token kept in the session rather than per request.
- [x] `requireBoundedRange` and HLS each carry a live check in `InnerTubeMusicApiIntegrationTest`: the
      transport is printed, and the URL it names — manifest or media — is HEADed. A run that answers
      `direct` exercises neither, and says so by printing the transport it did get.
- [x] Quality selection, mapped honestly: `Normal` → `LOW`, `High` → `AUTO`, `VeryHigh` → `HIGH`.

### Always

- [x] A licence answer that permits distribution: Sidetrack is
      [GPL-3.0-only](../../todo/decisions.md#sidetrack-is-gpl-30-only), so shipping this module is
      what the repository's own licence now says.
