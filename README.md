<p align="center">
  <img src="design/app-icon/sidetrack-icon-512-rounded.png" width="128" alt="Sidetrack icon">
</p>

<h1 align="center">Sidetrack</h1>

<p align="center"><strong>Music for the Sidephone SP-01, played from the keypad.</strong></p>

<p align="center">
  <a href="https://github.com/manuel-rtsch/Sidetrack/actions/workflows/ci.yml"><img src="https://github.com/manuel-rtsch/Sidetrack/actions/workflows/ci.yml/badge.svg" alt="CI status"></a>
  <a href="https://github.com/manuel-rtsch/Sidetrack/releases/latest"><img src="https://img.shields.io/github/v/release/manuel-rtsch/Sidetrack?label=release&color=1db954" alt="Latest release"></a>
  <a href="https://www.sidephone.com/"><img src="https://img.shields.io/badge/made%20for-Sidephone%20SP--01-1db954" alt="Made for Sidephone SP-01"></a>
  <img src="https://img.shields.io/badge/Android-9%2B-3ddc84" alt="Platform: Android 9+">
  <a href="LICENSE"><img src="https://img.shields.io/badge/licence-GPL--3.0--only-1db954" alt="Licence: GPL-3.0-only"></a>
  <a href="https://manuel-rtsch.github.io/sidetrack-pack/"><img src="https://img.shields.io/badge/app%20pack-SP--01%20Library-1db954" alt="Available as an SP-01 app pack"></a>
  <img src="https://img.shields.io/badge/built%20with-Kotlin%20%2F%20Compose-7F52FF" alt="Built with Kotlin and Jetpack Compose">
</p>

Sidetrack is a music player for the [Sidephone SP-01](https://www.sidephone.com/) with full keypad navigation. Every screen and control is reachable from the physical keys under your thumb, though touch controls work just as well whenever you want them.

**Bring your own audio:** Sidetrack connects to streaming services, self-hosted servers (like Plex or Jellyfin), podcasts, and local files. Running [Sidekit](https://github.com/HarlenPostill/Sidekit)? Sidetrack matches its colors and keybindings to feel like a native part of the phone.

> **Note:** Sidetrack is an independent project, not affiliated with or endorsed by Sidephone, Spotify, Plex, Jellyfin, or any other connected services.

## Screenshots

| Home | Library | Search |
| --- | --- | --- |
| ![Home](app/screenshots/sidetrack_home.png) | ![Library](app/screenshots/sidetrack_library.png) | ![Search](app/screenshots/sidetrack_search.png) |

| Artist | Podcast | Now Playing |
| --- | --- | --- |
| ![Artist](app/screenshots/sidetrack_artist.png) | ![Podcast show](app/screenshots/sidetrack_show.png) | ![Now Playing](app/screenshots/sidetrack_now_playing.png) |

| Queue | Keypad guide | Rendering on SP-01 |
| --- | --- | --- |
| ![Queue](app/screenshots/sidetrack_queue.png) | ![Keypad guide](app/screenshots/sidetrack_keypad_guide.png) | ![Rendering on SP-01](design/renders/sp01-sundial-library-orange.png) |

## Install

| App pack (SP-01) | Obtainium | APK |
| --- | --- | --- |
| <img src="https://manuel-rtsch.github.io/sidetrack-pack/fdroid/repo/index.png" width="120" alt="QR code that adds the Sidetrack app pack to the SP-01 Library"><br>Scan in `Library → Settings → App Packs → +`, then install from the Library. Updates arrive quietly, with no "unknown sources" prompt. | [Obtainium](https://github.com/ImranR98/Obtainium/releases/latest) watches this repository's releases and tells you when there is a new version. | Take the signed APK from the [latest release](https://github.com/manuel-rtsch/Sidetrack/releases/latest) and install it by hand. |

The pack's [install page](https://manuel-rtsch.github.io/sidetrack-pack/) carries the repository URL and the full signing fingerprint (`07E18BC4…FAE17488`) to compare against.

## Learn more

- [Using Sidetrack](docs/user/README.md) — first run, what each service can do, the keys, limits and troubleshooting.
- [Developer guide](docs/dev/README.md) — modules, build, test gates and the per-provider notes.
- [Release notes](docs/releases/README.md) — what changed in each version.
- [Documentation index](docs/README.md) — the whole map, including the open work.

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

Sidetrack is free software under the **GPL-3.0-only** (version 3, not later): [`LICENSE`](LICENSE).
Releases up to and including 0.4.6 also stay available under the MIT they were published under. The
notices for librespot, hyper-proxy2, InnerTubeX, Sidekit and the MIT-era grant are in
[`NOTICE.md`](NOTICE.md).
