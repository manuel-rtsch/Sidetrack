# Using Sidetrack

Sidetrack plays music from a service you already have, or from the music on the phone, using the
Sidephone SP-01's keypad. Touch works equally well. This page covers first run, what each service
can do, the keys, known limits and the failures worth knowing about.

For installing the app, see [Install](../../README.md#install) on the project page.

## First run

1. Install Sidetrack. [Sidekit](https://github.com/HarlenPostill/Sidekit/releases/latest), the
   SP-01 launcher, is optional but supplies the keypad mapping and appearance Sidetrack follows.
2. Choose a service. Plex finds your server from the account.
3. To try the app without a server, choose **Navidrome** and submit the blank sign-in form. It
   signs in to the shared demo at [demo.navidrome.org](https://demo.navidrome.org) (`demo` /
   `demo`).
4. Follow the three setup screens: **Keypad**, **Keypad guide** and **Make it yours**. The step is
   remembered if the app is closed mid-setup, and Help reuses the keypad guide.

Sidetrack remembers your service until you sign out. Each service entry keeps its own credentials,
queue and history, so two accounts on one phone never mix.

## Services

Spotify signs in through the browser. Server entries take a server address, a username and a
password. After you sign out, the last server address is filled in for you; the username and
password always start blank. **YouTube Music** signs in on YouTube's own page and works without an account, and
**Local library** asks for access to the phone's music library instead of an account.

Navidrome, Nextcloud Music and Subsonic are listed separately because that is the server you run;
any other Subsonic or OpenSubsonic server works through the **Subsonic** entry.

| | Spotify | Subsonic family | Jellyfin | Plex | YouTube Music | Local library |
| --- | --- | --- | --- | --- | --- | --- |
| Radio | Song radio from any seed | Similar songs | Instant Mix | — | The queue a track or an artist starts | — |
| Podcasts | ✅ | ❌ | ❌ | ❌ | ❌ | ❌ |
| Audiobooks | ❌ | ❌ | ✅ | ❌ | ❌ | ❌ |
| Chapters | ❌ | ❌ | ✅ | ❌ | ❌ | ❌ |
| Follow artists | ✅ | ❌ | ✅ | ❌ | ❌ | ❌ |
| Create playlists | ❌ | ✅ | ✅ | ❌ | ✅ (private) | ✅ |
| Edit playlists | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ (Sidetrack's own files) |
| Loudness normalisation | ✅ | ✅ | ❌ | ❌ | ❌ | ✅ (ReplayGain tags) |
| Gapless playback | ✅ | ❌ | ❌ | ❌ | ❌ | ✅ |
| Quality selection | ✅ | ✅ | ✅ | ❌ | ✅ | ❌ |

Requirements:

- **Spotify** needs a Premium account for playback.
- **Jellyfin** needs a 12.x server with a music library. Older servers are refused at sign-in,
  because they accept the login and then fail every read.
- **Plex** needs a claimed Plex Media Server.
- **YouTube Music** has no documented API, so Sidetrack speaks the web client's protocol through
  InnerTubeX. Without an account it searches, plays and starts radio; the library, likes and
  playlist edits need one. A track YouTube will not serve is reported as unavailable rather than
  retried, and Follow artist is off because that list is not what the app's Artists row shows.
- **Local library** reads what Android's MediaStore already indexes. Sidetrack's own playlists are
  `.m3u8` files in `Music/Sidetrack`; system playlists are read-only.

## What you can do

- Browse and search liked tracks, playlists, albums and artists; Jellyfin audiobooks have their
  own Library category and can be searched alongside tracks.
- Order a Library category by hand: **Options → Order**. The title names the category and the
  first row is focused; press Enter or tap a row to pick it up, move it with Up/Down, then press
  Enter again to put it down. **Done** saves the order, **Cancel**/Back restores it. **Options →
  Reset order** inside the mode puts the category back in the service's own order.
- Control playback with the phone's own keys, the lock screen or the notification.
- Queue tracks, move them and see what played before.
- Play one track from an album without losing your queue. If a tap replaces the queue,
  **Restore queue** offers it back for 8 seconds.
- Start a song radio from whatever is playing, except on Plex.
- Like tracks on Spotify and YouTube Music, save albums, and follow artists on Spotify and
  Jellyfin.
- Create, edit, rename and delete playlists where the service allows it.
- Follow Spotify podcasts with show notes and per-episode resume.
- Step through chapters on a chaptered book, with the current chapter shown in the seek row.
- Set a sleep timer, including at the end of the current track or chapter.

## Keys

Every action has a key as well as a touch target. The exact mapping follows the keypad module in
your hand and any custom mapping you have made, so the authoritative reference is in the app:
**Settings → Keypad settings → Keypad guide** (also shown during setup).

A few gestures are the same on every list:

| Gesture | Action |
| --- | --- |
| Options (X on the Gamepad, hold Enter on the Sundial) | Opens the current screen's Options bar |
| Hold Options | Moves focus into that bar |
| Held Enter | Focuses a bar: the screen's options when it has any, otherwise the main bar |
| Held ← / Held → (Sundial) | Opens Search / Playing Now |
| Centre (Sundial) | Play or pause; hold to confirm |
| Left / right edge (Sundial) | Previous / next track |
| Back (hold Tab on the Sundial, B on the Gamepad) | Leaves the screen, closes the bar, or steps back through setup |

Controls that a service cannot support stay in place but are muted: they are skipped under the
keypad and announced as "not available". The row never reflows between services.

## Limits

- **Spotify library and search need the native bridge**, a bundled librespot client. Without it,
  Spotify falls back to the public Web API, which rate-limits the shared client ID. Release APKs
  include the bridge; your own build needs `-PsidetrackNative=true`.
- **Jellyfin servers older than 12.0** are refused at sign-in.
- **Plex** does not offer radio.
- **Local library** loudness normalisation uses each file's own ReplayGain tags; files without
  tags play at unity. Gapless playback still depends on the files' encoder delay and padding.
- **A Library order is local to Sidetrack.** No service stores it, another client will not see it,
  and rows the service adds later keep the service's own position until you arrange them again.
  Signing out clears the saved orders.

## Troubleshooting

**A service will not sign in.** Check the server address and that the phone can reach it. Jellyfin
older than 12.0 and an unclaimed Plex server are refused on purpose; upgrade or claim the server
first.

**Spotify library or search is empty, but playback works.** The installed build has no native
bridge and is using the rate-limited Web API. Install a release APK, or rebuild with
`-PsidetrackNative=true`.

**The local library is empty.** Grant audio access when asked. On Android 12 and below this is the
storage permission; from Android 13 it is audio access only. If the phone's media index is still
building, wait and reopen the source.

**The playback notification never appears.** Android 13 and later ask for notification access the
first time something plays. If the answer was no, the music still plays and the lock screen keeps
its controls, but the shade has nothing: allow notifications for Sidetrack in the phone's app
settings.

**Nothing plays after the phone reconnects.** Buffered audio is kept across a lost connection; a
page that failed says what failed and offers a retry. Retry from the screen rather than restarting
the app.

**The keypad does more than expected.** A held key is a different gesture from a tap. The keypad
guide shows both, and **Settings → Keypad settings → Keypad layout** applies a module or fixes a
custom mapping.

If none of that explains it, open an issue on the repository with the service, the Android version
and what the screen said. For playback bugs, a log captured while the bug happens is worth more
than a description afterwards; the capture steps live in
[`dev/testing.md`](../dev/testing.md#capturing-playback-logs-from-a-device).

## Release notes

Every published version has a note under [`releases/`](../releases/). The [latest
release](https://github.com/manuel-rtsch/Sidetrack/releases/latest) is also listed on GitHub, and
the app's **About → Changelog** shows the same history.
