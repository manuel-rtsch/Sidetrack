# Developer guide

Sidetrack is an Android music player built around the Sidephone SP-01 keypad. The build is
multi-module: each service is a provider module behind a provider-neutral domain model, and `:app`
is the only module that knows every provider. This page is the entry point for building and
changing it.

## Prerequisites

- JDK 21 and the Android SDK for every build.
- The Android NDK and a Rust toolchain for the Spotify bridge (`native/sidetrack-spotify`). Without
  it, debug, dev, profile and demo builds still work, but release builds refuse to package.

## Modules

| Path | Holds |
| --- | --- |
| `app/` | UI, navigation, view models, picker, `AppSession` registry — the only module that knows every provider |
| `core/` | domain model, provider contracts, shared repositories, playback engines |
| `provider-{spotify,subsonic,jellyfin,plex,local,youtubemusic}/` | one service each, depending on `:core` only |
| `native/sidetrack-spotify/` | Rust/librespot bridge, needs the NDK |
| `design/`, `docs/`, `maestro/`, `scripts/`, `tools/`, `buildSrc/` | icons, docs, UI flows, probes, PMD, build logic |

Providers point at `:core` and never the reverse. `:core` names a service only through `ServiceId`.
[`architecture.md`](architecture.md) has the contracts and the rules for moving code across those
boundaries. [`copy.md`](copy.md) says where user-facing copy lives and how it is resolved.

## Build

```sh
./gradlew :app:assembleDebug                          # no Rust, no NDK
./gradlew :app:installDev                             # same, installed on the attached phone
./gradlew :app:assembleProfile -PsidetrackNative=true # with the Spotify bridge
```

`./gradlew :app:assembleRelease -PsidetrackNative=true` is the release build; it runs the native and
packaged-APK gates and fails without the bridge. The release process itself, including the app pack,
is in [`releasing.md`](releasing.md).

## Test

```sh
./gradlew testDebugUnitTest                            # default gate
./gradlew testDebugUnitTest -PsidetrackScreenshotsRecord   # rewrite baseline PNGs
./gradlew coverage                                     # tests plus every coverage floor
```

Screenshot tests verify by default and record only on request. Unit tests re-record
`app/screenshots/`; commit only screens changed by your work. Live-server tests are opt-in with
`-PsidetrackIntegration` and skip themselves without environment variables.

[`testing.md`](testing.md) covers the suite split, the coverage floors, the flags and how to pull a
playback log from the phone.

## Before you hand back a change

- Kotlin changes go through `./gradlew spotlessApply`.
- Run the default test gate; run `./gradlew coverage` when you touch tested code or a floor.
- Re-record screenshots only for screens you changed.
- If the change alters a media action, a menu entry or a row verb, follow [`menus.md`](menus.md).
- If the change alters how a list takes the D-pad, follow [`focus.md`](focus.md).
  If it alters the shared bar grammar, tone roles, prompt family or gutter contract, change
  Sidekit's design contract first; this repository does not own those rules.
- If it alters what a provider can do, update [`provider-capabilities.md`](provider-capabilities.md)
  and the provider note under [`providers/`](providers/).
- If it changes how the app is used, update [`../user/README.md`](../user/README.md); if it is
  user-visible, add the release note and the in-app changelog entry.

## Where to read next

| Page | What it answers |
| --- | --- |
| [`architecture.md`](architecture.md) | module boundaries, contracts, persistence, adding a provider |
| [`testing.md`](testing.md) | suites, coverage floors, device logs, where a test belongs |
| [`menus.md`](menus.md) | Sidetrack's media row verbs, playback gestures and Now Playing choices; the shared grammar is Sidekit's design contract |
| [`focus.md`](focus.md) | the list cursor: where the key stands, where the list puts it, what the edges do |
| [`spotify-auth.md`](spotify-auth.md) | the clean-room specification the Spotify sign-in package was written from, and its provenance |
| [`provider-capabilities.md`](provider-capabilities.md) | what each service implements, and what it deliberately does not |
| [`chapters-evaluation.md`](chapters-evaluation.md) | which service APIs can supply chapters for a track, and what each one actually returns |
| [`providers/`](providers/) | sign-in, catalog, playback and reporting for each service, in one template |
| [`releasing.md`](releasing.md) | the release workflow, the mandatory bridge, the app pack |
| [`../todo/open.md`](../todo/open.md) | open work and where it lives in the code |
| [`../todo/decisions.md`](../todo/decisions.md) | settled decisions and the routes not taken |

Device access without a cable is in the local-only
[`.adb-without-cable.md`](.adb-without-cable.md), which is never committed.
