# YouTube Music spike

**Branch only, not on `main`.** This is the measurement record: what a YouTube Music adapter cost,
observed against InnerTubeX rather than guessed. The adapter has since become a provider on this
branch — see [`providers/youtubemusic.md`](providers/youtubemusic.md) for its decisions and the
remaining work — but the numbers below are what the estimate rests on, so they stay.

## The blocker, first

[InnerTubeX](https://github.com/MetrolistGroup/innertubex) is **GPL-3.0-only**, and it depends on
[quackjs](https://github.com/MetrolistGroup/quackjs) (the player-cipher backend), also
**GPL-3.0-only**. Sidetrack is MIT.

MIT is one-way compatible with GPLv3, so this links legally — but the combined work becomes GPLv3,
and every existing MIT user loses their licence. `README.md` already carries one pending GPLv3
exception (the Spotify auth package); this would be a different thing entirely: the whole app.

Nothing here should go into `main` until that is decided. The alternatives are a clean-room
InnerTube client in the provider (no cipher, no PO tokens, breaks when YouTube asks for either) or a
relicence to GPLv3.

## What was measured

`provider-youtubemusic` searches YouTube Music anonymously and resolves one video id to a
`PlaybackSource`:

```bash
./gradlew :provider-youtubemusic:testDebugUnitTest -PsidetrackIntegration \
  --tests '*InnerTubeMusicApiIntegrationTest*' --console=plain -i
```

Measured on 2026-05, one run:

| Step | Result |
| --- | --- |
| `search(WEB_REMIX, "boards of canada roygbiv", Songs)` | 5 rows: title, artist, album, duration |
| `extract(videoId, wantVideo = false, HIGH)` | direct URL, client `VISIONOS`, `audio/webm` `opus` 158 kbps |
| earlier run, no filter | direct URL, client `VISIONOS`, `audio/mp4` `mp4a.40.2` 130 kbps |
| headers on the media URL | none |
| URL lifetime | ~21 500 s (6 h) |
| `HEAD` on the media URL | 200 |
| the same resolve on the SP-01, through the provider | direct, `VISIONOS`, `audio/webm` `opus` 146 kbps, 5 h 58 min, no headers |

Two findings that change the earlier estimate:

1. **`PlaybackSource` fits.** A `PlaybackSource` is a URL plus headers, and extraction returns
   exactly that for both AAC and Opus. No `SabrAudioStream` `DataSource` is needed on this path —
   but the library will pick SABR when it scores better, so the provider still has to detect that
   case and decide between a local proxy, a custom `DataSource`, or refusing the item.
2. **Search needs the filter param.** Without `params`, `WEB_REMIX` answers with a mixed shelf of
   videos and songs, and a song row's detail column then reads `Video • channel`. The Songs filter
   (`EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D`) is what makes the rows songs. The filters are opaque base64
   protobuf and YouTube can change them.

Also learned the hard way: runs carry HTML entities (`&amp;`), and separator runs are `•`/`&`, so
neither can be treated as text.

## What it did not measure

These were true when the spike was written; the provider note says which are still open.

- **Sign-in.** No auth existed when the spike was written. It does now: `SignInKind.Web` puts
  YouTube's own page in an in-app web view and keeps the cookies, verified against
  `account/accounts_list` (see [the provider note](providers/youtubemusic.md#sign-in-and-storage)).
  The spike's guess between a TV device-code flow and WebView cookie capture went the second way.
- **Library, playlists, writes.** `InnerTube.browse` and the playlist bodies are there, but no
  renderer walk for albums, artists or playlists has been written. This is the largest unknown, and
  the spike says the walk itself is cheap per renderer but there are many.
- **SABR.** Never forced. `InnerTubeExtractor` chose direct every time.
- **Paging.** The walk reads the continuation token and the catalog discards it, so every search is
  one page.
- **The keypad as a music surface.** The debug screen only presses rows. The provider is reachable
  from the picker and the search screen, which is the real test of that; see below.

## Shape of the module

| File | What it is |
| --- | --- |
| `youtube/MusicApi.kt` | the seam: `YouTubeTrack`, `YouTubeStream`, `MusicApi` |
| `youtube/InnerTubeMusicApi.kt` | the only class that touches InnerTubeX; `search`, `resolve`, the `PlaybackSource` mapping |
| `youtube/MusicSearchTree.kt` | the renderer walk: rows, flex columns, thumbnails, continuation token |
| `youtube/YouTubeMusicCatalog.kt` | the `MediaCatalog`: search over `Tracks`, playback, and the neutral answers for everything it cannot fill |
| `youtube/YouTubeMusicAuth.kt` | the anonymous session and its one stored marker |
| `youtube/YouTubeMusicRuntime.kt` | the runtime over `Media3ServiceRuntime`, and the `MusicServiceProvider` |
| `test/.../MusicSearchTreeTest.kt` | hermetic: pins the walk against hand-cut fixtures |
| `test/.../YouTubeMusicCatalogTest.kt` | hermetic: the mapping, the refusals, the error categories |
| `test/.../YouTubeMusicAuthTest.kt` | hermetic: the marker, the refusals, a store that will not write |
| `test/.../InnerTubeMusicApiIntegrationTest.kt` | opt-in live check, `-PsidetrackIntegration` |
| `app/.../YouTubeSpikeScreen.kt` | the measurement harness on the phone, debug builds only |

## Run it on the phone

Two ways in, and they answer different questions:

```bash
./gradlew :app:installDebug
```

**The provider.** Pick *YouTube Music* in the picker, press *Continue*, then search. This is the
real path: search rows, a queue, Now Playing, the media session and the notification all go through
the same code every other service uses.

**The measurement harness.** Settings → YouTube Music · Spike (behind `BuildConfig.DEBUG`, as is its
route, so `dev`, `profile`, `demo` and release builds have neither). Four terms the integration test
measured; a row resolves that video id; the third page reports transport, client, MIME, codecs,
bitrate, URL lifetime, headers and the media URL itself. Back steps up one page before it leaves the
screen.

Both exist because they answer different questions: the provider answers "does the app work", the
harness answers "what exactly did the extractor hand back", and no product screen carries the second.
