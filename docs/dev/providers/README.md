# Provider notes

What each service supports is in [`../provider-capabilities.md`](../provider-capabilities.md).
These pages record the decisions that are not obvious from the service's public API: endpoints,
floors, workarounds and the routes rejected.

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
