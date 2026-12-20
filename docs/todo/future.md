# Future work

Work that is not ready to schedule: no route chosen yet, or a change that needs a dependency this
build does not have. Actionable work lives in [`open.md`](open.md), and a settled choice moves into
the matching page under [`../dev/`](../dev/README.md).

## Report playback to Spotify

**Where:** `provider-spotify/.../data/`; provider context in
[`../dev/providers/spotify.md`](../dev/providers/spotify.md).

Sidetrack sends Spotify no progress and no scrobble request, so a play stays local: Spotify's own
"Recently played" never learns about it and another device's now-playing does not follow. What the
app does guarantee is local — resume position, queue, history, per-episode offsets.

`PlaybackReporter`, the machine Plex and Jellyfin drive, is **not** the route here. It reports a
start, throttled progress and one completion against a provider endpoint, and Spotify's Web API has
no progress or scrobble endpoint at all: its player surface is `/me/player` play, pause, seek,
volume, repeat, shuffle and transfer, and `/me/player/recently-played` is a read. What publishes
player state to Spotify is the Connect protocol, `librespot-connect`'s `spirc`/`ConnectState`, and
this build depends only on `librespot-core/-metadata/-playback/-protocol`
(`native/sidetrack-spotify/Cargo.toml`).

- [ ] Decide the dependency, not the reporter: take the Connect crate — a device wrapper that would
      compete with the app's own transport and another fork pin to carry — or accept that reporting
      stays absent while a native client plays.

## A local-only track facts page

- [ ] A "track facts" page scoped to the local provider only (format, bitrate, track number, year,
      ReplayGain state from `LocalLibrary.kt`/`ReplayGainTags.kt`, hidden elsewhere rather than shown
      empty), reached from one row action — not a cross-provider stats page; artist/album/year are
      already one tap away via the album and artist links.
