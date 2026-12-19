# Chapters: a provider evaluation

The question this document answers is narrow: **for each provider, does the API carry chapter data
for a piece of audio, and if so where does it arrive?** It is a survey, not a decision record — no
code changed and nothing here is agreed. Every claim was checked against the artifact the build
actually resolves (the `media3` 1.11.1 sources jar, `jellyfin-model`/`jellyfin-api` 1.9.4,
`innertubex-android` v0.14.0, and the pinned librespot checkout under
`~/.cargo/git/checkouts/librespot-1c4dd48dcc9203a4`), not against recollection.

## The verdict in one table

| Provider | Chapters in the API | Where they would arrive | Effort |
| --- | --- | --- | --- |
| Local (device library) | **Yes**, inside the files themselves | `ReplayGainTags`-shaped reader, or Media3 extractors | Low |
| Jellyfin | **Yes**, the SDK models them | `BaseItemDto.chapters` via `ItemFields.CHAPTERS` | Low–medium |
| Plex | **No** | — | — |
| Subsonic (Navidrome, …) | **No** | — | — |
| Spotify | **No** | — | — |
| YouTube Music | **No** | — | — |

Two of six can carry chapters. The four that cannot are not behind a flag we could flip — the data
is absent from the protocol.

## What "a chapter" has to be in this app

Before reading the providers, the shape a feature needs, because it decides which of the six are
even candidates:

- `MediaItem` (`core/.../MediaItems.kt`) has no chapter field. `Track` and `Episode` carry
  `durationMs` and nothing about interior structure.
- `ServiceCapabilities` (`core/.../MediaModels.kt`) has no chapter flag; the closest precedents are
  `supportsNormalization` and `supportsGapless`, both booleans on the matrix.
- `PlaybackSessionBinder.updateMetadata` publishes TITLE, ARTIST, ALBUM, DURATION and album art.
  There is no position-marker channel today.
- `MediaMetadata` in the **platform** jar has no `PositionMarkers` class at all (verified: zero
  matches in `android-37.2/android.jar`). Media3 has `PositionMarkers`, but Sidetrack's
  `MediaSession` is the platform one. So a chapter list cannot ride the existing metadata path;
  it needs its own plumbing into the UI, and the notification would have to carry it another way.
- `Media3ServiceRuntime.attachPlaybackFeatures` is the seam each provider already uses to bolt on
  playback extras (`JellyfinRuntime`, `PlexRuntime`), so there is a natural hook if chapters become
  a feature.

Worth saying plainly: only the **local** provider can read chapters without a server changing
anything, and it can only do so for files that were authored with chapters. That is an audiobook
and live-set population, not a pop library.

## Local: the one clear yes

The device library already reads embedded audio metadata — `provider-local/.../ReplayGainTags.kt`
is a hand-written, deliberately tolerant parser for ID3v2, Vorbis comments and Ogg pages. It reads
only the metadata region (`MAX_TAG_BYTES` 4 MB, `DEFAULT_READ_BYTES` 1 MB), never closes the stream,
and treats a malformed tag as "no gain" rather than an exception. That is the right precedent: a
chapter reader belongs beside it and should fail the same quietly.

What the containers actually offer:

- **MP3 / ID3v2** — `CHAP` plus `CTOC`. Media3's `Id3Decoder` decodes both
  (`decodeChapterFrame`, and a `CTOC` branch) and `ChapterFrame` carries id, start, end, byte
  offsets and a title from subframes. Sidetrack does not depend on `media3-extractor` today
  (`core` pulls only `media3-exoplayer`), but `ExoPlayer`'s own pipeline already surfaces these
  frames as `Chapter` metadata entries on the `Format`.
- **M4A / MP4** — two independent routes, both verified in `Mp4Extractor`: QuickTime's chapter
  track (`chap`/`chpl`, via `readQuickTimeChapters`) and Nero's `chpl` atom in `udta` (via
  `BoxParser.parseChpl`). iTunes audiobooks use the chapter track; note the extractor *replaces*
  any earlier `Chapter` entries with the QuickTime ones, so a file carrying both yields one list.
- **FLAC** — chapters are not a Vorbis comment. Media3's FLAC path parses Vorbis comments and
  picture frames only (`FlacStreamMetadata.getMetadataCopyWithAppendedVorbisComments`); there is no
  chapter parsing in `extractor/flac`. A FLAC with chapters would need the `CHAPTER` frame or a
  CUES sheet handled by hand.
- **Opus / Ogg** — no chapter support in Media3 either. Opus uses a `CHAPTERS` map in metadata
  blocks, which nothing here reads.
- **Matroska / OGA** — `MatroskaExtractor` does build `Chapter` entries from the chapter edition
  (`maybeAddChaptersMetadata`), so it is covered for free.

So the honest local story is: MP3, M4A and MKV are cheap; FLAC and Opus are a hand-written job
after that. And a phone music library mostly has no chapters at all.

## Jellyfin: the SDK already models it

This is the surprise. `jellyfin-model` 1.9.4 has `org.jellyfin.sdk.model.api.ChapterInfo`:

```kotlin
public data class ChapterInfo(
    @SerialName("StartPositionTicks") public val startPositionTicks: Long,
    @SerialName("Name") public val name: String? = null,
    @SerialName("ImagePath") public val imagePath: String? = null,
    @SerialName("ImageDateModified") public val imageDateModified: DateTime,
    @SerialName("ImageTag") public val imageTag: String? = null,
)
```

and `BaseItemDto` carries `chapters: List<ChapterInfo>?` under `SerialName("Chapters")`. The field
is opt-in per request: `LibraryApi.getItems` documents `Chapters` among its `fields`, and
`ItemFields.CHAPTERS` exists in the enum.

Two caveats that decide the effort:

1. **It is a video feature.** `ImagePath`, `ImageTag` and `ImageDateModified` are preview stills —
   the chapter marker on a movie timeline. `SdkJellyfinApi` fetches music with
   `fields = ITEM_FIELDS = listOf(CHILD_COUNT, RECURSIVE_ITEM_COUNT)`, so chapters never come back
   today, and a music item on a normal server will simply report `null`. Whether a music track ever
   has chapters depends on the server's own extraction, not on the SDK.
2. **Ticks, not milliseconds.** `StartPositionTicks` is 100 ns units, matching the
   `runTimeTicks` Jellyfin already uses elsewhere; conversion is straightforward but must not be
   confused with the ms-based `durationMs` in `Track`.

Also note `getPostedPlaybackInfo` (`SdkJellyfinApi.playback`) returns `MediaSourceInfo`, which has
**no** chapter field — chapters are item metadata, not stream metadata, so they would come from an
item fetch, not from the playback call.

## Plex: no

`PlexItem` (`provider-plex/.../PlexModels.kt`) is a flat list of fields read from
`/library/metadata` and `/library/metadata/…/children`, and none of them is chapter-like. Plex's
public REST API has no chapter or marker endpoint for audio; the concepts that exist nearby
(`Media` part keys, `Metadata` markers for video content types) are video-side. Nothing here can be
wired without a server-side change.

## Subsonic: no, and the spec is the reason

`SubsonicApi` speaks Subsonic REST at `v = 1.16.1` with `f=json`, MD5 token auth. The API has no
chapter, marker or segment concept — a `Child` is a title with a duration and nothing else.
OpenSubsonic adds extensions over the same wire format, but nothing in this tree references it
(a repo grep for `openSubsonic` is empty), and no extension in that family is about chapters. This
one belongs in each provider note's "Deliberately absent" section, not on a TODO.

## Spotify: no, and not by accident

Two paths were checked, because Spotify has two.

- **librespot** (the pinned fork under `native/sidetrack-spotify`): `metadata/src/track.rs`'s
  `Track` struct is id, name, album, artists, number, disc_number, duration, popularity, is_explicit,
  external_ids, restrictions, files, alternatives, sale_periods, previews, tags, timestamps,
  availability, licensor, ratings, original_title, version_title, artists_with_role. No chapters.
  The only chapter-ish fields in the whole crate are `Episode.is_audiobook_chapter` and
  `Show.is_audiobook` — which mark *an episode being a chapter of a show*, the reverse of what a
  chapter list means.
- **Web API fallback** (`SpotifyWebApi`, `https://api.spotify.com/v1`): the object model has no
  chapter list for a track. (This is from knowledge of the API surface rather than an artifact on
  disk, so treat it as the one line in this document not directly verified.)

Spotify does ship per-track *segments* — timestamps for loudness and tempo — but a segment is a
waveform measurement, not a named chapter, and turning one into a chapter list would mean inventing
titles. Not a chapter feature.

## YouTube Music: no

InnerTubeX v0.14.0's model package contains no chapter, marker or segment types (verified against
`innertubex-android-v0.14.0.aar`). YouTube Music's responses describe songs, albums, playlists and
videos; chapters as a first-class concept live on YouTube *videos*, which this provider deliberately
does not play — `Episode.playable` is `!video`. So even where the concept exists upstream, Sidetrack
never asks for it.

## If we ever build this

Not a plan, just the shape the evidence points at:

- The domain addition is one thing: a chapter list with a start, an end and a title, on the item or
  fetched alongside it. `MediaItem` is the natural home, mirroring how `artUrl` sits beside `artRes`.
- Two sources fill it, and they should not be coupled: a local reader in `provider-local` (extend
  `ReplayGainTags`' pattern, or read Media3's `Chapter` entries off the prepared `Format`), and a
  Jellyfin field fetch adding `ItemFields.CHAPTERS`.
- A capability flag follows the existing convention: `supportsChapters` on `ServiceCapabilities`,
  defaulting to false, set for Device and — if the survey of a real server says yes — Jellyfin.
  The UI keeps its button and mutes it, per `provider-capabilities.md`.
- The cost that is easy to miss is presentation, not parsing. There is no position-marker channel in
  the platform `MediaMetadata`, so chapter titles in a notification or a seek bar are new UI, and on
  the four providers that cannot answer, the row must not reflow.

## Where the honest line is

Chapters are an audiobook feature wearing a music app's clothes. Local files and Jellyfin's
video-era chapter extraction can supply them; Plex, Subsonic, Spotify and YouTube Music cannot, and
no amount of client cleverness changes that. If the goal is a chapter scrubber on the Now Playing
screen, only one provider — and only for audiobook-shaped files in it — can light it up.