# YouTube Music spike

**Branch only, not on `main`.** This records what a YouTube Music adapter would cost, measured
against InnerTubeX rather than guessed, and is kept rebased on the release branch so the numbers
stay current. Nothing here ships: no `ServiceId`, no `KnownServices` entry, no sign-in, no UI.

## The blocker, first

[InnerTubeX](https://github.com/MetrolistGroup/innertubex) is **GPL-3.0-only**, and it depends on
[quackjs](https://github.com/MetrolistGroup/quackjs) (the player-cipher backend), also
**GPL-3.0-only**. Sidetrack is MIT.

MIT is one-way compatible with GPLv3, so this links legally — but the combined work becomes GPLv3,
and every existing MIT user loses their licence. `README.md` already carries one pending GPLv3
exception (the Spotify auth package); this would be a different thing entirely: the whole app.

Nothing in this spike should go into `main` until that is decided. The alternatives are a clean-room
InnerTube client in the provider (no cipher, no PO tokens, breaks when YouTube asks for either) or a
relicence to GPLv3.

## What the spike proves

`provider-youtubemusic` — a module that is not wired into anything — searches YouTube Music
anonymously and resolves one video id to a `PlaybackSource`:

```bash
./gradlew :provider-youtubemusic:testDebugUnitTest -PsidetrackIntegration \
  --tests '*YouTubeMusicSpikeIntegrationTest*' --console=plain -i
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

## What it does not prove

- **Sign-in.** No auth exists. `SignInKind` has no mode for a YouTube session: there is no OAuth
  PKCE flow to reuse, so it is either a TV device-code flow or WebView cookie capture, plus a
  `:core` change and a new sign-in screen mode.
- **Library, playlists, writes.** `InnerTube.browse` and the playlist bodies are there, but no
  renderer walk for albums, artists or playlists has been written. This is the largest unknown, and
  the spike says the walk itself is cheap per renderer but there are many.
- **SABR.** Never forced. `InnerTubeExtractor` chose direct both times.
- **Media3.** The URL was fetched with `HttpURLConnection`, not started through
  `Media3PlaybackEngine`/`ExoPlayerMedia3Player`.
- **The keypad as a music surface.** There is a screen now (below), but it only presses rows:
  no capability row, no sign-in screen, no now-playing state, no screenshots, no tolerance for
  what a real player owes the list it is reading from.

## Shape of the module

| File | What it is |
| --- | --- |
| `youtube/MusicSearchTree.kt` | the renderer walk: rows, flex columns, continuation token |
| `youtube/YouTubeMusicSpike.kt` | the client, `search`, `resolve`, and the `PlaybackSource` mapping |
| `test/.../MusicSearchTreeTest.kt` | hermetic: pins the walk against hand-cut fixtures |
| `test/.../YouTubeMusicSpikeIntegrationTest.kt` | opt-in live check, `-PsidetrackIntegration` |
| `app/.../YouTubeSpikeScreen.kt` | the same two calls on the phone, in debug builds only |

## Run it on the phone

`:app` depends on the module, but only debug builds offer the way in: Settings carries a
“YouTube Music · Spike” row behind `BuildConfig.DEBUG`, and the route is registered under the same
condition, so a `dev`, `profile`, `demo` or release build has neither.

```bash
./gradlew :app:installDebug
```

Settings → YouTube Music gives four terms the integration test measured. A term searches
`SearchFilter.Songs`, a row resolves that video id, and the third page reports transport, client,
MIME, codecs, bitrate, URL lifetime, headers and the media URL itself. Back steps up one page
before it leaves the screen. There is deliberately no text field: the keypad is what has to prove
the walk and the extraction, and a field would add a keyboard, focus handling and a T9 path to a
page that only has to say whether InnerTubeX answers on this network.

It is a spike, so it is deliberately not shaped like a provider yet: `YouTubeMusicSpike` is a class
with two methods, `SpikeTrack` is not `Track`, and there is no `MediaCatalog`, no
`ServiceCapabilities`, no encrypted store and no `ServiceRuntime`.

## If this is continued

1. Settle the licence above. Parked for now, not decided; everything else is wasted work if the
   answer is "stay MIT and link it anyway".
2. Split `YouTubeMusicSpike` into the provider contracts: `YouTubeMusicApi` (the interface a fake
   implements), a mapping layer to `Track`/`Album`/`Artist`/`Playlist`, then `MediaCatalog`.
3. Add `ServiceId.YouTubeMusic` to `:core` and the `SignInKind` the auth needs.
4. Register in `:app`; the capability row will be mostly ❌ (no scrobbling, no progress reporting,
   no loudness normalization, no gapless).
5. Only then the SABR and URL-expiry story, which touches the shared Media3 engine.
