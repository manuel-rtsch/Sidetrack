# Local library

`:provider-local` serves the music already on the phone through `MediaStore`. There is no server and
no account: sign-in is a permission grant, and playback resolves to `content://` rows through the
shared Media3 runtime, so the media session, notification, audio focus, queue, history and resume
point work as they do for every other service. The capability matrix is in
[`README.md`](README.md).

## Sign-in and storage

- Sign-in is `SignInKind.Device`: the screen has no fields and asks only for the audio permission.
  `LocalAuth` re-checks the grant, so a refused dialog reports the same way a refused password does.
- The permission depends on the platform: `READ_MEDIA_AUDIO` on Android 13+, `READ_EXTERNAL_STORAGE`
  on Android 10–12, and `WRITE_EXTERNAL_STORAGE` on Android 9 because the playlist files live in the
  shared music folder there.
- **Nothing is stored.** The platform remembers the grant across launches; the signed-out flag lasts
  only for the process. Signing out means "stop using this library now", not revoking access.
- Store names are derived from `ServiceId.Device`, so the queue, history, resume and settings files
  do not mix with the last server account.

## Catalog and search

- The catalog is a snapshot of MediaStore: albums and artists are groupings of the same track rows
  (an album by `ALBUM_ID`, an artist by name), so the sections cannot disagree while a rescan runs.
- **Liked** is a local id list in `sidetrack-device-liked.txt`; the device has no favourite flag.
  Liking an album likes its tracks.
- **Search** is one pass over the snapshot, filtered per requested scope. The playlist scope matches
  the playlist's name.
- **Playlists, read**: system playlists (`MediaStore.Audio.Playlists`) are listed as `store:<id>`
  with `PlaylistActions.None`. Since Android 11 only the app that created a playlist row may change
  it, and membership writes vary by OEM, so this adapter does not pretend otherwise.
- **Playlists, written**: Sidetrack-owned `.m3u8` files in `Music/Sidetrack`, listed as `file:<id>`
  with `PlaylistActions.All`. The format is plain UTF-8 m3u8 (`#EXTM3U`, `#EXTINF`, one absolute
  path per entry) plus a `#SIDETRACK-ID:` comment, so renaming keeps every open page and cached row
  pointing at the same playlist while other players still read a plain playlist.

## Playback

- The source is the MediaStore row itself, `content://media/external/audio/media/<id>`, played by the
  shared Media3 path. Duration, title, artist, album and album art
  (`content://media/external/audio/albumart/<albumId>`) come from the database.
- Every item is a file on the phone, so `isOnline` is always true: airplane mode changes nothing and
  the UI must not offer a retry for playback that never needed a network.
- A track that disappeared between the snapshot and the play request becomes
  `TrackUnavailable` ("… is no longer on this device"), not a generic failure.
- **Loudness normalization** (shared rules in [`../playback.md#device-library-loudness-and-gapless`](../playback.md#device-library-loudness-and-gapless))
  is the file's own ReplayGain tag, read by `ReplayGainTags` from ID3v2
  `TXXX` frames and Vorbis comments in FLAC, Ogg Vorbis and Opus. `ReplayGainAudioProcessor` applies
  the track pair (album pair as fallback) in the Media3 chain; a missing or malformed tag means
  unity, and the preference applies from the next item.
- **Gapless** is a two-item ExoPlayer queue: the current source plus the queue's next head, appended
  by `Media3ServiceRuntime` after every start and queue edit. The automatic transition is answered
  from the player rather than preparing the item again. Whether two files join cleanly still depends
  on their encoder delay and padding.

## Writes and playlists

- Save and unsave tracks through the local id list; saving an album saves its tracks.
- Create, add to, remove from, rename and delete Sidetrack-owned `.m3u8` playlists. No write
  permission is needed on Android 10+, because the app owns the files through MediaStore.
- Removal uses the same row rule as the server providers: the named index wins while it still holds
  the track, otherwise the last match goes.
- Following an artist is a no-op: there is nothing to follow.

## Progress and scrobbling

There is no server to report to, so the module sends no progress or scrobble request. Resume,
history and the play position are the app's own stores and still work; that is why the capability
set turns reporting and scrobbling off for this service.

## Deliberately absent

- **Radio** — there is no seed graph to walk. A local shuffle is not a station, and offering the flag
  would surface a page the adapter cannot fill.
- **Podcasts/shows** — MediaStore has no episode typing.
- **Follow artist** — nothing to follow.
- **Quality selection** — nothing transcodes; there is one original file.
- **Chapters** — MediaStore carries no chapter metadata and no local chapter reader is wired yet.
- **Progress reporting and scrobbling** — there is no server to report to.

## Tests

`provider-local` runs offline unit tests: `LocalCatalogTest` covers grouping, paging and search;
`LocalPlaylistFormatTest` and `FilePlaylistFilesTest` cover the `.m3u8` format and file operations;
`FileLocalFavoritesTest` covers the liked list. There is no live-server suite, because there is no
server; the fixtures in `LocalLibraryFixtures.kt` provide a synthetic MediaStore library.
