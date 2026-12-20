# Providers

Sidetrack speaks to one service at a time through a provider-neutral domain model. The UI never
names a provider; it asks a service's `ServiceCapabilities` which features to show.

Sources of truth:

- `core/.../MediaModels.kt` — `ServiceCapabilities`, `ServiceId`, `PlaylistActions`.
- `MediaModels.kt` also defines which categories a service offers (`availableLibraryFilters`,
  `availableSearchScopes`), fed to the Library row and the search screens.
- `ServiceCapabilities.playlistActions(...)` combines the service-level flag with a playlist
  row's own answer; the result travels on `Playlist.actions` and `Collection.playlistActions`.
- Per-provider sets and overrides live in the provider modules.

Legend: ✅ supported & surfaced · ⚠️ implemented but not surfaced · ❌ not supported.

YouTube Music is in the app but kept out of this matrix; its row is [below](#youtube-music), because
a service that reaches the matrix is one a release can offer, and its GPL-3.0-only dependency is
what makes Sidetrack GPL-3.0-only itself — see [`../../../NOTICE.md`](../../../NOTICE.md). The capability
answers below are what the module reports today.

A capability that is off keeps its button in place but mutes it: no click, skipped under the
keypad, announced as "not available". The row never reflows between services, and no button
leads to an empty page.

The per-service notes record the decisions that are not obvious from the service's public API:
endpoints, floors, workarounds and rejected routes. The capability sections below say what each
service implements; the table links to each note.

## The template

Every provider note uses the same seven sections, in this order. If a service has nothing for a
section, say so in one sentence rather than dropping the heading: a reader comparing two services
should never have to hunt for the same fact in a different place.

1. **Sign-in and storage** — how the account is created, what is persisted and where, and any
   server-version floor.
2. **Catalog and search** — the API seam, which sections and scopes are served, and pagination.
3. **Playback** — how a playable source is resolved, which engine plays it, and quality handling.
4. **Writes and playlists** — saves, follows, playlist permissions and mutations.
5. **Progress and scrobbling** — what is reported to the service, and what stays local.
6. **Deliberately absent** — features the service cannot or does not offer, with the reason.
7. **Tests** — the offline suite, and any opt-in live-server suite with its variables.

Each page opens with one paragraph naming the module, the upstream API or SDK, the auth model and
what is unusual about the adapter. A non-obvious decision lives in the section it affects; a
rejected route belongs in the matching section or under "Deliberately absent".

## The notes

| Note | Service | Auth model |
| --- | --- | --- |
| [`spotify.md`](spotify.md) | Spotify | OAuth 2.0 + PKCE in the system browser, librespot for playback |
| [`subsonic.md`](subsonic.md) | Navidrome, Nextcloud Music, Subsonic and compatible servers | username/password against `/rest/ping` |
| [`jellyfin.md`](jellyfin.md) | Jellyfin 12.0+ | username/password against the Jellyfin SDK |
| [`plex.md`](plex.md) | Plex Media Server | PIN on plex.tv, server token from the account resource |
| [`local.md`](local.md) | the phone's own library | media-storage permission, no account |
| [`youtubemusic.md`](youtubemusic.md) | YouTube Music (ships in the app, and its GPL-3.0-only dependency is why Sidetrack is too) | YouTube's own web sign-in, account optional |

## Overview

| Capability | Spotify | Subsonic family | Jellyfin | Plex | Local library |
| --- | :---: | :---: | :---: | :---: | :---: |
| Library sections | Liked, Playlists, Albums, Artists, Shows | Liked, Playlists, Albums, Artists | Liked, Playlists, Albums, Artists, Audiobooks | Liked, Playlists, Albums, Artists | Liked, Playlists, Albums, Artists |
| Search scopes | Tracks, Playlists, Albums, Artists, Shows | Tracks, Playlists, Albums, Artists | Tracks, Playlists, Albums, Artists | Tracks, Playlists, Albums, Artists | Tracks, Playlists, Albums, Artists |
| Podcasts / shows | ✅ | ❌ | ❌ | ❌ | ❌ |
| Chapters | ❌ | ❌ | ✅ | ❌ | ❌ |
| Song radio | ✅ | ✅ | ✅ | ❌ | ❌ |
| Follow artist | ✅ | ❌ | ✅ | ❌ | ❌ |
| Artist "All songs" page | ✅ walked from albums | ❌ | ❌ | ❌ | ❌ |
| Playlist item edits | ✅ per playlist | ✅ owned playlists | ✅ offered unconfirmed | ✅ writable playlists | ✅ Sidetrack-owned files |
| Playlist creation | ❌ | ✅ | ✅ | ❌ | ✅ as `.m3u8` |
| Playlist rename / delete | ✅ owner only | ✅ owner only | offered unconfirmed | ✅ non-smart | ✅ Sidetrack-owned files |
| Loudness normalization | ✅ | ✅ | ❌ | ❌ | ✅ |
| Gapless playback | ✅ | ❌ | ❌ | ❌ | ✅ |
| Quality selection | ✅ | ✅ | ✅ | ❌ | ❌ |
| Progress reporting (resume) | ❌ | ❌ | ✅ | ✅ | ❌ (resume is local) |
| Scrobbling | ❌ | ❌ | ✅ | ✅ | ❌ |
| Sign-in | OAuth (PKCE) in browser | Username/password against a `ping` | Username/password against the SDK | PIN via plex.tv in browser | Media-storage permission |

Reporting is a reporter per service, not a capability flag: `PlexPlaybackReporter` and
`JellyfinPlaybackReporter` are wired through `attachPlaybackFeatures`, and no module sends a
progress or scrobble request without one. Subsonic and Spotify have none — Subsonic is an open
item ([`../../todo/open.md`](../../todo/open.md#subsonic-report-plays-to-the-server)), Spotify is
not actionable until it takes librespot's Connect crate ([`../../todo/future.md`](../../todo/future.md)).

Chapters need no capability flag: no button changes, because Previous and Next on Now Playing keep
their shape on every service and the playback layer decides per item — an item that carries chapters
steps one chapter per press, shows the current chapter number in the seek row's middle slot, and
offers End of chapter in the sleep timer; an item without chapters keeps the usual skip and
track-boundary timer. Only a service that delivers chapter metadata lands a ✅, and the UI never
learns which service it is. The shared chapter rules are in [`playback.md`](../playback.md#chapters).

## Playlist actions are per playlist, not just per service

`ServiceCapabilities.supportsPlaylistEdit` says a service has an item-edit transport. It does not
say whether the signed-in account may change a particular playlist. That answer is
`PlaylistActions`:

| Field | Meaning |
| --- | --- |
| `canAddItems` | Appending to this playlist is offered. |
| `canRemoveItems` | Removing an entry from this playlist is offered. |
| `canRename` | Renaming the playlist is offered (owner only on Spotify/Subsonic). |
| `canDelete` | Deleting the playlist is offered (owner only on Spotify/Subsonic). |
| `unconfirmed` | The service did not state permissions; the action is offered and a server refusal is reported. |

Add and remove stay separate because a service can grant one without the other. `Playlist.editable`
remains as a compatibility view (`canAddItems || canRemoveItems`); new UI reads the pair.
`Collection.playlistActions` is the same answer once a playlist page is open, so the row list and
the page cannot disagree.

Rename and delete are item permissions too. Spotify reports both only for playlists the account
owns; Subsonic derives them from the same owner rule as add/remove; Jellyfin offers them
unconfirmed; Plex offers them for every non-smart playlist. Spotify's delete is its library write
(remove from the account's library), since that is the only delete Spotify exposes.

| | Spotify | Subsonic family | Jellyfin | Plex |
| --- | --- | --- | --- | --- |
| Source of truth | playlist capabilities + owner | playlist `owner` vs signed-in username | no reliable server answer | `smart` flag |
| Owned playlist | add + remove + rename + delete | add + remove + rename + delete | offered unconfirmed | add + remove + rename + delete |
| Collaborative / foreign | `can_edit_items` grants add + remove; rename/delete stay owner-only | read-only | offered unconfirmed | add + remove + rename + delete |
| Followed, non-collaborative | read-only | read-only | offered unconfirmed | — |
| Smart / generated | — | — | — | read-only |
| Cannot report | read-only (`editable=false`) | offered unconfirmed | offered unconfirmed | — |
| Read-only fallback | Web API transport → all playlist capabilities off | — | — | `PlaylistActions.None` |

### Playlist item edits

`PlaylistActions` is computed for every playlist row and page. The row bar stays inside the
shared budget: at most two labelled actions, Membership then Local, never an icon-only square and
never a third entry. An action that does not fit moves to the page or the list's Options.

- **Create** — *New playlist* in Library → Playlists opens a form with a name and up to ten
  recently played tracks as an optional seed. Nothing is selected until tapped. On success the
  new playlist opens, empty or seeded in the order shown. A refused or failed create stays on the
  form and reports the service message; it never fails silently. Gated by
  `supportsPlaylistCreate`.
- **Save to** — a track row outside a playlist offers `Queue | Save to`. `Save to` opens
  the Save-to page: a two-tile header (the track's cover and a Liked Songs toggle) above only the
  playlists whose `canAddItems` is true. The Liked Songs tile toggles both ways, so a saved track
  can be unliked here, then reports that it is liked with a filled green tile; the bar offers the
  unliked track back as `Restore track`. The Liked Songs list offers the same `Queue | Save to`,
  with its Liked tile already on, so the page is also where a liked track is unliked. Liked is a real target on every shipped provider because
  every `MediaLibraryWriter` implements `setSaved`; a provider without a like write would have to
  drop the tile rather than fake it. Adding appends and the writer reports the index the service
  placed the row at; the bar says "Added track to playlist" and offers no Undo, because the add is
  a creation and Undo is reserved for destructive edits. The row shows a check for the rest of the
  visit, and pressing it again removes the occurrence the add placed there. A tap also asks the
  service through `MediaLibraryWriter.playlistContains` whether the playlist already holds the
  track, so a duplicate is never written: the row takes an "Already added" check and the tap writes
  nothing. The check rides the tap, never the page open — no bulk scan of the account — and a
  provider that cannot answer (`null`) keeps the plain add. Playlists opened this session are also
  pre-marked from the app's own cache, free. Episodes are excluded because
  playlists are track-only. Where `supportsPlaylistCreate` is true the page also offers a
  **New playlist** row directly under the heading, above the playlists: it opens the create form
  with this track already selected as a seed, so the new playlist is made with it. One row and not
  an entry in the bar, because a bar button would sit beside the page's own Back where the rest of
  the screen's destinations do not live.
- **Add** — the playlist editor's **Add songs** row, present when `canAddItems` is true, opens a
  picker over the recently played tracks. A row writes as it is pressed; a duplicate takes the
  checkmark without a second write, and the page keeps the playlist's draft while the picker is
  open. There is no Undo, because an add is a creation. The picker uses the recent history rather
  than the global Search state, so opening it cannot replace a search the user left behind.
- **Remove** — the playlist editor's rows hide their delete glyph until a row is focused or swiped
  left; the revealed gutter square asks in a `Cancel | Remove` confirmation when `canRemoveItems`
  is true. Confirming only stages the removal in the draft. The playlist's page is a playback
  surface, so its rows carry the same `Queue | Save to` bar as any other list.
- **Save** — commits the editor's draft: the name when `canRename` is true and every staged removal
  in one batch. The name field is finished by Done, not written; `Save` is the only write and there
  is no restore offer afterwards. Removals run from the end of the list backwards, so each index
  still names the occurrence it did in the draft and the paging offset stays aligned.
- **Rename** — the editor's name field when `canRename` is true; it is written by the same `Save`
  that commits the staged rows.
- **Delete** — the editor's Options entry, in the destructive red when `canDelete` is true. The
  write is deferred until the Undo window ends, so Undo cancels it. Refusing the offer, or leaving
  the editor, commits the deletion through the view model, which also closes the playlist's page.
- **Reordering** is not offered: Now Playing already sits at its three-option cap, and no
  provider has a reorder transport.

`MediaLibraryWriter.addToPlaylist` has no optional index, so a remove cannot be undone back into
its original position. That is why remove confirms instead of offering Undo.

## Spotify

`ServiceCapabilities.All`: every capability this build knows. See
[spotify.md](spotify.md) for the sign-in, transport and engine decisions.

- Library: liked/saved tracks, playlists, albums, artists, shows.
- Search across all five scopes.
- Artist page: top tracks are the service's fixed shortlist (no cursor on the endpoint), so the
  artist's catalogue sits behind its own "All songs" page, paged one page at a time by walking the
  albums and dropping repeats. See `ArtistSongPager`.
- Podcasts: show notes, episode numbers and dates, per-episode resume, ±30-second controls, no
  song-style shuffle or repeat.
- Playback: play/pause/skip/seek/shuffle/repeat/volume, queue with reorder and history,
  normalization, gapless, quality selection.
- Radio: song radio from any seed.
- Saving: like tracks, save albums and shows, follow artists, and add or remove playlist items on
  a playlist the account owns or collaborates on. A refused write is `ServiceFailure.NotAllowed`,
  not a network error.
- Progress and scrobbling.
- Playlist creation is off: the native bridge has no create endpoint.

**Normalization and gapless rebuild the engine.** Both are `PlayerConfig` fields that librespot
reads once in `Player::new`, and the 0.8.0 API exposes no runtime setter for either, so flipping
either toggle builds a new player. `LibrespotPlaybackEngine` waits until the sink is silent — the
next pause or stop, or the next item load, which hands the new player its source — so a playing
track is never cut; the toggle takes effect from that moment. For gapless that is exactly the right
boundary, because the flag only matters when one track hands over to the next. For normalization it
also means the current track keeps the gain it started with, which is what a listener wants
mid-song: a gain step under a held note is a defect, not a feature. Vendor-side runtime setters
exist as an option and are not taken; the shared rules are in
[`playback.md`](../playback.md#audio-settings-rebuild-the-player).

Spotify library and search need the native bridge; without it the Web API transport is read-only
and rate-limited. Only a transport that cannot reach the access point moves reads there: an answer
the service itself refuses (a 5xx gateway error, say) is reported as that request's failure instead,
and a degraded transport is probed again once a minute so a hiccup at launch does not cost the
process.

## Subsonic family (Navidrome, Nextcloud Music, Subsonic)

One adapter over the Subsonic/OpenSubsonic API. `SubsonicFamily` is the only thing that varies
between picker entries: `ServiceId`, display name, optional public demo, and the derived
credential/settings/queue/history store names. `AppSession.build` routes every unknown service id
through `SubsonicFamily.of(id)`, so another compatible server is one enum entry. Any entry
connects to any Subsonic server; the id keeps two servers on one device apart in `MediaKey`, the
credential store and the local files. Only Navidrome offers the public demo. See
[subsonic.md](subsonic.md) for the wire decisions.

Implemented:

- **Auth**: username/password against a `ping`, using the Subsonic token (MD5 salt + password);
  credentials in `SubsonicCredentialStore`.
- **Library**: starred tracks, playlists, albums, artists; album and playlist collections with
  pagination; artist detail, albums and top tracks.
- **Search**: `search3` mapped per scope.
- **Playback**: authenticated `stream` URL through the shared `PlaybackController` over Media3, so
  the media session, notification and audio focus behave as for every other service.
- **Writes**: star/unstar, create playlist, add to / remove from playlists. Removal takes the row
  the caller acted on (`index: Int? = null`): Subsonic removes by position, so with a duplicate
  track the named row decides; without one the last match goes. A row that no longer holds the
  item is ignored. `addToPlaylist` returns the appended row's 0-based position in the playlist's
  whole list (the previous size), never an index into the page the caller happens to hold; the
  controller hands it to `removeFromPlaylist`, which only honours it if that row holds the song.
- **Playlist permissions**: no per-playlist flag, so the adapter compares `owner` with the
  signed-in username. A foreign playlist is `PlaylistActions.None` and the writer refuses before
  sending `updatePlaylist`. An ownerless playlist is offered unconfirmed; a playlist the account
  just created is always editable.
- **Radio**: `similarSongs`, with `randomSongs` as fallback for servers without Last.fm.
- **Quality**: `AudioQuality` maps to `maxBitRate` on the stream URL. `High` leaves the server
  free to pick (so FLAC is not capped); `Normal` → 96 kbit/s, `Max` → 320 kbit/s. The ceiling
  applies to the next track.
- **Normalization**: `replayGain=true` when the toggle is on.
- **Progress and scrobbling**.
- **Isolation**: separate stores per entry.

Not supported:

- **Podcasts** — Navidrome registers the Subsonic podcast endpoints as HTTP 501 stubs; upstream
  support is unmerged, so there is nothing to read.
- **Follow artist** — `isFollowed` returns `null`, `setFollowed` is a no-op.
- **Gapless** — the device library's Media3 queue can hand over, but a server stream may be
  transcoded and its next URL is another request; the flag stays off, so the preference does not
  promise a seam the transport cannot guarantee.

## Jellyfin

Implemented through `org.jellyfin.sdk:jellyfin-core` 1.9.4 (LGPL-3.0), which speaks Jellyfin
12.x; music libraries and a books library's audiobooks. Servers older than 12.0 are refused at
sign-in by version, because 10.x accepts the sign-in and then fails every read inside the SDK. See
[jellyfin.md](jellyfin.md).

- **Auth**: `/Users/AuthenticateByName`, session token in `JellyfinCredentialStore`, SDK
  `AuthorizationHeaderBuilder` for header consistency. `restore` reads the token without a round
  trip; a revoked token becomes `AuthenticationExpired` on the first request.
- **API seam**: `JellyfinApi` reduces SDK DTOs to provider records; `SdkJellyfinApi` is the only
  class that touches the SDK.
- **Library**: favourite tracks, playlists, albums, favourite artists; album and playlist
  collections with pagination; artist detail, albums, top tracks; artwork URLs minted per call.
  A books library's `AudioBook` items fill the service-aware Audiobooks category, read as the
  tracks they are; Liked Songs and the Tracks search scope ask for them too.
- **Search**: `getSearchHints` split by scope; a hint's artwork uses the image item id it points
  at.
- **Playback**: `getPostedPlaybackInfo` with a music `DeviceProfile` decides direct play vs
  transcode; the resolved URL and headers go through the shared Media3 path. Quality maps to
  `maxStreamingBitrate`; `High` leaves the ceiling to the server. Artwork and audio carry
  `Authorization` via `ArtworkAccess` / `PlaybackSource`.
- **Writes**: favourite/unfavourite tracks, albums and artists (Jellyfin has no separate "saved"
  flag), create a playlist, add and remove items.
- **Playlist permissions**: unreliable on the server, so every playlist is
  `PlaylistActions.ServerDecides` (`unconfirmed`): the action is offered, the server can still
  refuse.
- **Radio**: `getInstantMixFromItem` from any seed.
- **Chapters**: list queries ask for `fields=Chapters`, so a track row carries the item's chapters
  without a second request; Previous and Next step chapter by chapter (falling through to the usual
  track skip at the first and last), the seek row shows the chapter number, and the sleep timer can
  stop at the end of the current chapter.
- **Progress**: `reportPlaybackStart` / `Progress` / `Stopped`, throttled to 10 seconds, with
  `markPlayedItem` only on the engine's end-of-track signal. A skip reports a stop but never a
  play. Resume is seeded from `getResumeItems` at sign-in.
- **Isolation**: separate stores per service.

Not supported: podcasts, loudness normalization (no ReplayGain parameter), gapless, Quick
Connect, and any server older than 12.0.

## Plex

Implemented against the Plex Media Server HTTP API; sign-in is a PIN on plex.tv, so Sidetrack
never sees the Plex password. Only `artist` sections are music, and the adapter reads the first
one. See [plex.md](plex.md) for the wire decisions.

- **Auth**: PIN flow on plex.tv, then the first reachable claimed server from
  `/api/v2/resources`. Session data lives in `PlexCredentialStore`; a revoked token becomes
  `AuthenticationExpired` on the first request.
- **API seam**: `PlexApi` reduces JSON `MediaContainer`s to provider records; `HttpPlexApi` is
  the only class that speaks the wire format.
- **Library**: liked tracks (`userRating>=8`), playlists, albums, artists; album and playlist
  collections with pagination; artist detail, albums and all tracks.
- **Search**: `/hubs/search` hubs split by scope in one request.
- **Playback**: the direct part URL with the token header, through the shared Media3 path.
  Artwork uses the owning item's thumb and the same token.
- **Writes**: favourite/unfavourite tracks, albums and artists by setting the five-star rating;
  add to and remove from writable playlists. Removal resolves the `playlistItemID` for the named
  row, so a duplicate removes the right copy.
- **Playlist permissions**: a smart playlist is `PlaylistActions.None`; every other playlist
  accepts item edits. Creation needs a non-empty `uri` seed, so the entry point stays off.
- **Progress**: `/:/timeline` on start, pause, resume and every 10 seconds, `/:/scrobble` only on
  the engine's end-of-track signal.
- **Isolation**: separate stores per service.

Not supported: podcasts, song radio (the server generation returns no mix), follow artist,
playlist creation, loudness normalization, gapless, quality selection (v1 plays the original
part).

## Local library

The music already on the phone, read through `MediaStore` rather than a directory walk: the media
database is the index over the music directory, it is what scoped storage lets an app read, and its
ids are the identity a queue and a resume point can persist across a rescan. Playback resolves to
`content://media/external/audio/media/<id>`, which Media3 plays like any other source, so the media
session, notification, audio focus, queue, history and resume point are the shared runtime's. See
[local.md](local.md) for the MediaStore and playlist-file decisions.

Implemented:

- **Sign-in**: `SignInKind.Device` — no account, no server, no stored secret. The screen asks for
  `READ_MEDIA_AUDIO` (Android 13+), `READ_EXTERNAL_STORAGE` (10–12) or `WRITE_EXTERNAL_STORAGE`
  (9, which the playlist files in the music folder need), and `LocalAuth` re-checks the
  grant, so a refused dialog reports the same way a refused password does. Signed out for the
  process only; the platform keeps the grant.
- **Library**: albums and artists are groupings of the same track rows (an album is its
  `ALBUM_ID`, an artist its name), so the sections cannot disagree while a rescan runs. Liked is a
  local id list — the device has no favourite flag — and liking an album likes its tracks.
- **Search**: one pass over the snapshot, filtered per requested scope. Playlist scope matches the
  playlist's name.
- **Playback**: the MediaStore row, through the shared Media3 path. Duration, title, artist, album
  and album art (`content://media/external/audio/albumart/<albumId>`) come from the database.
- **Playlists, read**: system playlists (`MediaStore.Audio.Playlists`) are listed as
  `store:<id>`, with `PlaylistActions.None`. Since Android 11 only the app that created a playlist
  row may change it, and membership writes vary by OEM, so this adapter does not pretend otherwise.
- **Playlists, written**: Sidetrack-owned `.m3u8` files in `Music/Sidetrack`, listed as
  `file:<id>` with `PlaylistActions.All` — create, add, remove, rename and delete. No write
  permission is needed because the app created those files. Each file carries a
  `#SIDETRACK-ID:` comment, so renaming keeps every open page and cached row pointing at the same
  playlist; every other player reads the file as a plain m3u8.
- **Isolation**: separate settings, queue, history and resume files, named for `device`.
- **Offline**: every item is a file on the phone, so the runtime reports online even in airplane
  mode; the UI must not offer "retry" for playback that never needed a network.

Not supported:

- **Radio** — there is no seed graph to walk. A local shuffle is not a station, and offering the
  flag would surface a page the adapter cannot fill.
- **Podcasts / shows** — MediaStore has no episode typing.
- **Follow artist** — nothing to follow.
- **Quality selection** — nothing transcodes; there is one original file.
- **Progress reporting and scrobbling** — there is no server to report to. Resume and history still
  work, because those are the app's own stores.

Loudness and the seam (also see [`playback.md`](../playback.md#device-library-loudness-and-gapless)):

- **Loudness normalization** is the file's own ReplayGain tag, read by `ReplayGainTags` from ID3v2
  `TXXX` frames and from the Vorbis comments in FLAC and Ogg (Vorbis or Opus). `LocalRuntime` reads
  it just before the source is prepared and puts the decibel value on `PlaybackSource`;
  `ReplayGainAudioProcessor` applies it in the Media3 chain. The track pair wins over the album
  pair, because a queue is not an album. A file without tags, or an unreadable one, plays at unity.
  Toggling the preference applies from the next item; it does not reload the track already sounding.
- **Gapless** is a two-item ExoPlayer queue: the current source plus the queue's next head, appended
  by `Media3ServiceRuntime` after every start and after every queue edit. At the automatic
  transition the player reports the previous item as ended, the queue advances exactly as it does
  for a normal end, and the start command that follows is answered from the player instead of
  preparing the item again. Whether two files actually join cleanly is a property of their encoder
  delay and padding, not of this code, so the seam is checked by ear on the device.

## YouTube Music

`:provider-youtubemusic` ships in the app, and its GPL-3.0-only dependency is why `LICENSE` reads
GPL-3.0-only; the row is still kept apart from the matrix because the matrix is a per-release
promise and this module's gaps are its own. The reason each ❌ is off is in
[youtubemusic.md](youtubemusic.md#deliberately-absent).

| Capability | YouTube Music |
| --- | :---: |
| Library sections | Liked, Playlists, Albums, Artists (an account; anonymous sessions see none) |
| Search scopes | Tracks, Playlists, Albums, Artists |
| Podcasts / shows | ❌ |
| Song radio | ✅ the queue around a track, and the one an artist page names |
| Follow artist | ❌ |
| Artist "All songs" page | ✅ the `VLOLAK5uy…` playlist the top-songs heading links |
| Playlist item edits | ✅ offered unconfirmed (the service reports no permissions) |
| Playlist creation | ✅ private; items are added one call each |
| Playlist rename / delete | ✅ offered unconfirmed |
| Loudness normalization | ❌ |
| Gapless | ❌ |
| Quality selection | ✅ three requests, not three bitrates: `Normal` low, `High` automatic, `VeryHigh` highest |
| Progress reporting (resume) | ❌ |
| Scrobbling | ❌ |
| Sign-in | YouTube's own page in an in-app web view; *No account* starts the anonymous session |

What is on, and what it means:

- **Search: all four scopes, each with its page.** Songs play, album rows open `MPREb…` tracklists,
  artist rows open `UC…` discographies, playlist rows open `VLPL…` tracklists. Every list pages by
  continuation token, so "Load more" asks for the next token rather than a row number YouTube does
  not offer.
- **Song radio is the queue `next` answers with**, for a track (`RDAMVM<videoId>`) and for an artist
  (the playlist its own page's radio button names).
- **Playback** is a real `PlaybackSource` through the shared Media3 path, so the media session,
  notification, audio focus, queue, history and resume point behave as they do for every other
  service. A SABR extraction is served through the loopback proxy described in
  [`youtubemusic.md`](youtubemusic.md#playback); a proxy that cannot open is
  refused as `TrackUnavailable`, and an extractor refusal keeps its reason: a failed request is
  `Network`, an unplayable track is `TrackUnavailable` and is not retried.
- **The Library row keeps all five categories and mutes the ones it cannot fill.** Liked,
  Playlists, Albums and Artists are on for a signed-in account; Shows is off, because YouTube Music
  has no episode typing that survives the renderer walk. An anonymous session removes all four
  through `forLinkedAccount(false)` and gets the *Your library needs an account* page instead of
  four categories that would only look empty. The catalog still answers an empty page without a
  request if anything reaches it.
- **Artists means the artists of the library's songs**, which is what YouTube's own Artists view
  lists; the subscription list is a separate section the app has no row for, so Follow artist is ❌
  even though the subscribe call exists. The same row means the artists you follow on Spotify, so
  Artists is a per-service promise, not one meaning across the app.
- **Sign-in is account-optional.** The web sign-in carries cookies; the anonymous session carries a
  marker and is what makes search, playback and radio work with no Google account. A cookie session
  is proved against `account/accounts_list` before it is stored, so a refused sign-in is
  `AuthenticationExpired` at the door rather than a session that looks signed in and fails later.
  Settings → Account connects one afterwards, and a cookie YouTube later refuses turns the session
  back into the anonymous one instead of ending it.
