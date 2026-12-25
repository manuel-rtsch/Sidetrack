# Spotify

`:provider-spotify` is the only provider with its own playback engine. Sign-in is OAuth 2.0
Authorization Code with PKCE in the system browser; browsing and playback ride on librespot through
the JNI bridge in `native/sidetrack-spotify`, with a read-only Spotify Web API fallback for catalog
reads when the access point is unreachable. The capability matrix is in
[`README.md`](README.md).

## Sign-in and storage

- The flow is RFC 8252's native-app pattern: a loopback redirect bound to `127.0.0.1` on an
  OS-picked port, PKCE verifier and state, no client secret and no embedded browser. The listener
  is open **before** the browser, because the redirect URI carries the port the OS chose.
- The authorization endpoint is `https://accounts.spotify.com/authorize`; the token endpoint is
  `https://accounts.spotify.com/api/token`. A sign-in gives the browser five minutes to return
  before it reports a timeout.
- The client ID is librespot's desktop client, so the session and its player present the same
  client. Scopes cover streaming and remote control, playlist and library editing, artist follow,
  profile and listening history.
- Credentials (access token, refresh token, expiry, scope, token type) live in
  `EncryptedSpotifyCredentialStore` under `sidetracks_spotify`, backed by `GuardedEncryptedStore`.
  The file name and JSON keys are legacy: renaming either would sign every existing install out.
- **Refresh is serialized.** The catalog, the gateway and the now-playing bar can ask for a token
  at the same moment; without one mutex they would spend the same refresh token and all but one
  could be refused as reused.
- `hasCredentials()` treats a store it cannot read as signed out, so a device that lost its keystore
  key still opens and offers sign-in.
- **The auth package is a clean-room implementation** from RFC 6749 (authorization code grant),
  RFC 7636 (PKCE), RFC 8252 (native apps) and Spotify's public authorization and token documentation.
  When changing it, work from those sources and the call sites rather than an older implementation
  in git or editor history; the package owes nothing to the GPLv3 implementation it replaced. The
  tree is GPL-3.0-only, so the clean room decides provenance rather than the licence.

## Auth invariants

- **PKCE and callback.** The verifier is 64 random bytes Base64-URL encoded without padding (86
  characters); the challenge is Base64-URL SHA-256; the callback path is exactly `/login`.
  `error` is checked before `state`, a missing or empty code fails, duplicate query keys take the
  last value, and malformed percent escapes decode as raw text rather than throwing. The callback
  timeout is five minutes and the loopback listener opens before the browser.
- **Token client.** Both grants are form-encoded POSTs to the token URL with a 15-second timeout:
  exchange sends `grant_type`, `code`, `redirect_uri`, `client_id`, `code_verifier`; refresh sends
  `grant_type`, `refresh_token`, `client_id`. A non-JSON response, non-2xx status or missing access
  token becomes an `IOException`; a non-2xx uses Spotify's `error_description` when present. A
  rotated refresh token replaces the old one, an absent one keeps it; missing scope is `""`, missing
  token type is `Bearer`, missing or negative `expires_in` is `0`.
- **Refresh and store.** `accessToken()` is serialized by a mutex. A failed refresh returns `null`
  and leaves the store untouched; a save failure after a successful refresh still returns the new
  token; an unreadable store reads as signed out; `clear()` is total and never throws. The legacy
  file name `sidetracks_spotify` and JSON keys `access_token`, `refresh_token`, `expires_at_ms`,
  `scope` and `token_type` must not change. A sign-in save that throws a non-
  `CredentialPersistenceException` is wrapped in one with the `SAVE_FAILED` text.
- **Landing page and test seam.** The page the browser lands on is self-contained dark HTML (no
  external assets) with the record mark, a result-specific title and hint, one `Open Sidetrack`
  link to `<authScheme>://auth`, and no motion under `prefers-reduced-motion`. `callbackTimeoutMs`
  is the last constructor parameter, defaulting to five minutes, and exists as a test seam.

## Catalog and search

- `NativeSpotifyCatalog` reads through the same access point that plays audio. The library has all
  five sections — liked tracks, playlists, albums, artists and shows — and search covers all five
  scopes.
- The artist page's top tracks are the service's fixed shortlist, with no cursor on the endpoint.
  `ArtistSongPager` walks the artist's albums in service order, one page at a time, and drops
  repeated track ids to build the **All songs** page.
- **A playlist borrows its first track's cover.** Spotify leaves a self-owned playlist's cover
  empty and draws it as a mosaic of its first tracks. The rootlist rows and the playlist page both
  take the first track's album cover as the single-image fallback — in the native bridge and in
  the Web API — so an opened playlist cannot fall back to the placeholder while its row has art.
- **`ResilientSpotifyCatalog` keeps browsing alive** when librespot cannot reach `ap-*.spotify.com:4070`
  while ordinary HTTPS still works. Reads switch to the read-only `SpotifyWebApi`
  (`https://api.spotify.com/v1`) and stay there for the process; one read every 60 seconds takes
  the native transport again. A service answer such as a 5xx is that request's failure, not a
  fallback trigger, and no network at all has no fallback because the Web API shares it.
- While degraded, the writer is null and the UI hides save, follow and playlist actions instead of
  failing them one by one.

## Playback

- **librespot comes from a pinned commit of the downstream fork**, not from crates.io or a branch:
  upstream's last release trails `dev` by months of merged fixes. `github.com/manuel-rtsch/librespot`
  at one `rev` in `native/sidetrack-spotify/Cargo.toml` serves as a tracking fork — its `sidetrack`
  branch is upstream `dev` plus one patch commit per downstream fix, and
  `native/sidetrack-spotify/README.md` names the pin, every patch and the upstream PR that retires it.
  Ask upstream first before adding a patch; the `canonical_uri` work in
  [`../../todo/open.md`](../../todo/open.md) is the first candidate. `native/vendor/hyper-proxy2`
  stays a small vendored dependency bump because it has no other patches or upstream PR to wait on.
- `LibrespotPlaybackEngine` drives the native gateway and the PCM sink. It is deliberately only a
  transport: the media session, notification, audio focus and sleep timer stay in
  `PlaybackController`.
- **The plan is a local read.** `playbackEntitled` decides whether a refusal is about the item or
  about the account. librespot parses the login `ProductInfo` packet and keeps the attributes on
  the session, so the bridge answers `accountType()` without a request. `GET /me` remains only as
  the fallback for a session that has not received that packet: it is a separate, rate-limited
  quota, and asking it first made a 429 the first line of every session's log.
- `AudioQuality` maps to the bitrate handed to the native player: `Normal` 96, `High` 160, `Max`
  320 kbit/s. The native audio cache is capped at 1 GiB and evicts least-recently-used entries.
- **Normalization and gapless rebuild the player.** Both are `PlayerConfig` fields that librespot
  reads once in `Player::new`, and the 0.8.0 API exposes no runtime setter, so either toggle creates
  a new player. The rebuild waits until the sink is silent — the next pause or stop, or the next
  item load, which gives the new player its source — so a playing track is never cut. Gapless then
  takes effect at exactly the handover it describes; normalization leaves the current track on the
  gain it started with, because a gain step under a held note is a defect.
- **An audio-key refusal stops with its own reason.** Spotify can refuse the legacy audio-key
  request per account, which no amount of reconnecting or cache clearing fixes (upstream
  librespot #1649). librespot's `Unavailable` event carries no cause, so the bridge attaches
  `reason=audio_key` from the `librespot_core::audio_key` error log emitted just before it, and
  playback stops without rewinding instead of retrying the queue. The PlayPlay decryption path is
  not taken: its working implementations are closed source (Spotify Soloist needs a developer
  API key; go-librespot ships only a stub plugin), so there is nothing to adopt in the fork.
- Without the native bridge there is no player: the provider browses through the Web API and cannot
  play, which is why release builds refuse to package without the bridge.

## Writes and playlists

- Like tracks, save albums and shows, and follow artists.
- Add and remove playlist items on a playlist the account owns or collaborates on; rename and
  delete are offered to the owner only. A refused write maps to `SpotifyFailure.NotAllowed`, so the
  UI can say the playlist is read-only instead of blaming the network.
- **Playlist creation is absent.** The native bridge has no create endpoint, and the Web API
  transport used here is read-only.
- While reads are degraded to the Web API, `writer` is null: no playlist mutation is offered.

## Progress and scrobbling

The Kotlin adapter sends no progress or scrobble request. What the app itself guarantees is local:
resume position, the queue and history, per-episode offsets and episode metadata are files under the
app's `filesDir` (`sidetracks-queue.bin`, `sidetracks-history.bin`, `sidetracks-resume.bin`,
`sidetracks-episode-progress.bin`, `sidetracks-episode-meta.bin`). librespot sends no progress or
scrobble request either, so both stay local. There is no Web API endpoint to report to — that route
is the Connect protocol, [`../../todo/future.md`](../../todo/future.md) has the decision it needs.

## Deliberately absent

- **Playlist creation** — no create endpoint on the native bridge, and the Web API is read-only
  here.
- **Any write while degraded** — the fallback transport does not write, so the actions are hidden
  rather than offered and failed.
- **Playback without the bridge** — there is no Web API playback path; a bridge-less build browses
  but does not play.
- **A live-service integration suite** — a real account's library is not reproducible in CI, so the
  native paths are driven through fakes instead.

## Tests

`provider-spotify` runs offline unit tests:

```sh
./gradlew :provider-spotify:testDebugUnitTest
```

The suite covers the auth flow (`SpotifyPkceTest`, `SpotifyAuthTest`, `SpotifyTokenClientTest`,
`EncryptedSpotifyCredentialStoreTest`), the Web API and its HTTP seam, the native bridge and
gateway through `SilentSpotifyNative` and other fakes, the catalog and its resilient fallback,
`ArtistSongPager`, the session and its cache, and the playback engine and audio sink. A change that
only passes the module's own tests is not finished: the whole-app gate is in
[`../testing.md`](../testing.md).

The Rust side in `native/sidetrack-spotify` has its own tests; run them with `cargo test` in that
directory.
