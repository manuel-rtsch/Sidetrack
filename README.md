<p align="center">
  <img src="design/app-icon/sidetrack-icon-512.png" width="128" alt="Sidetrack icon">
</p>

<h1 align="center">Sidetrack</h1>

<p align="center"><strong>A music player for the Sidephone, built around its keypad.</strong></p>

<p align="center">
  <a href="https://github.com/manuel-rtsch/Sidetrack/releases/latest"><img src="https://img.shields.io/github/v/release/manuel-rtsch/Sidetrack?label=release&color=1db954" alt="Latest release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/licence-GPL--3.0--only-1db954" alt="Licence: GPL-3.0-only"></a>
  <img src="https://img.shields.io/badge/platform-Android%209%2B-3ddc84" alt="Platform: Android 9+">
  <a href="https://www.sidephone.com/"><img src="https://img.shields.io/badge/made%20for-Sidephone%20SP--01-1db954" alt="Made for Sidephone SP-01"></a>
</p>

Sidetrack is a music player for Android 9 and later, built around the keypad of the [Sidephone SP-01](https://www.sidephone.com/).

It plays from Spotify, Plex, Jellyfin, any Subsonic-compatible server such as Navidrome, or the music already on the phone. Every action works from the keypad, and touch works equally well. If [Sidekit](https://github.com/HarlenPostill/Sidekit), a launcher for the SP-01, is installed, Sidetrack follows its theme, accent, input mode and key mappings.

> Sidetrack is an independent project, not made by or affiliated with Sidephone, Spotify, Plex, Jellyfin or any other service it connects to.

## Screenshots

| Home | Library | Now Playing |
| --- | --- | --- |
| ![Home](app/screenshots/sidetrack_home.png) | ![Library](app/screenshots/sidetrack_library.png) | ![Now Playing](app/screenshots/sidetrack_now_playing.png) |

| Queue | Search | Artist |
| --- | --- | --- |
| ![Queue](app/screenshots/sidetrack_queue.png) | ![Search](app/screenshots/sidetrack_search.png) | ![Artist](app/screenshots/sidetrack_artist.png) |

| Keypad guide | Make it yours | Podcast |
| --- | --- | --- |
| ![Keypad guide](app/screenshots/sidetrack_keypad_guide.png) | ![Make it yours](app/screenshots/sidetrack_make_it_yours.png) | ![Podcast show](app/screenshots/sidetrack_show.png) |

## Install

All three routes give you the same signed app.

**1. App pack (SP-01).** An app pack is a source of apps for the SP-01's Library. Add the Sidetrack pack, and Sidetrack installs from the Library with no "unknown sources" prompt and updates silently.

<p align="center">
  <img src="https://manuel-rtsch.github.io/sidetrack-pack/fdroid/repo/index.png" width="220"
    alt="QR code that adds the Sidetrack app pack to the SP-01 Library">
</p>

Open `Library → Settings → App Packs → +` and scan the code, or enter `https://manuel-rtsch.github.io/sidetrack-pack/fdroid/repo` by hand. The phone shows a signing fingerprint. It should read `07E18BC4…FAE17488`, and the full value is on the [pack's install page](https://manuel-rtsch.github.io/sidetrack-pack/).

**2. Obtainium.** [Obtainium](https://github.com/ImranR98/Obtainium/releases/latest) watches GitHub releases. Point it at this repository to get update notifications on any Android 9+ phone.

**3. APK.** Download the signed APK from the [latest release](https://github.com/manuel-rtsch/Sidetrack/releases/latest).

## Learn more

- [Using Sidetrack](docs/user/README.md) — first run, what each service can do, the keys, limits and troubleshooting.
- [Developer guide](docs/dev/README.md) — modules, build, test gates and the per-provider notes.
- [Documentation index](docs/README.md) — the whole map, including release notes and open work.

## Building from source

You need JDK 21 and the Android SDK. Spotify playback through librespot also needs the Android NDK and a Rust toolchain.

```sh
./gradlew :app:assembleProfile -PsidetrackNative=true
```

Release builds refuse to package without the bridge. The [developer guide](docs/dev/README.md) has
the full set of build and test commands.

## Contributing

Bug reports and feature requests each have a form, and they ask for the build, the service and the
keypad: a report without those usually cannot be reproduced. Building, the module boundaries, and the
gates a change has to pass are in [CONTRIBUTING.md](CONTRIBUTING.md). Participation is covered by the
[Code of Conduct](CODE_OF_CONDUCT.md).

## Licence

Sidetrack is free software under the **GNU General Public License, version 3 only**
(`GPL-3.0-only`, not "or later"): [`LICENSE`](LICENSE). The YouTube Music provider links InnerTubeX,
which is GPL-3.0-only, so an APK that contains it is a combined GPL-3.0-only work.

Releases up to and including 0.4.6 additionally stay available under the MIT they were published
under. The Spotify native bridge links librespot, and the notices for it, for hyper-proxy2, for
Sidekit and for the MIT-era grant are in [`NOTICE.md`](NOTICE.md).
