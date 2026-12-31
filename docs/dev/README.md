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

Sidekit comes from its published GitHub Pages Maven at `manuel-rtsch.github.io/Sidekit-SDK/maven`; only when changing Sidekit itself point the
build at a sibling checkout with `-PsidetrackLocalSidekit=true`.

Formatting is configured by `.editorconfig` alone: the root build forwards every `ktlint_*` key into
Spotless, and the whole tree is checked without `ratchetFrom`, so drift in untouched files is caught
too. `spotlessApply` rewrites what it can wrap; long strings, URLs and trailing-lambda openings are
wrapped by hand in the same pass.

## Test

```sh
./gradlew testDebugUnitTest                            # default gate
./gradlew testDebugUnitTest -PsidetrackScreenshotsRecord   # rewrite baseline PNGs
./gradlew coverage                                     # tests plus every coverage floor
```

Screenshot tests are opt-in with `-PsidetrackScreenshots`; when enabled they verify by default, and
`-PsidetrackScreenshotsRecord` rewrites `app/screenshots/` baselines. Commit only screens changed by
your work. Live-server tests are opt-in with `-PsidetrackIntegration` and skip themselves without
environment variables.

[`testing.md`](testing.md) covers the suite split, the coverage floors, the flags and how to pull a
playback log from the phone.

## Before you hand back a change

- Kotlin changes go through `./gradlew spotlessApply`.
- Run the default test gate; run `./gradlew coverage` when you touch tested code or a floor.
- Re-record screenshots only for screens you changed.
- If the change alters playback, audio settings, sleep fades or seek handling, follow
  [`playback.md`](playback.md).
- If the change alters a loading/status surface, queue, row marker, collection header or manual
  Library order, follow [`ui.md`](ui.md).
- If the change alters a media action, a menu entry or a row verb, follow [`menus.md`](menus.md).
- If the change alters how a list takes the D-pad, follow [`focus.md`](focus.md).
  If it alters the shared bar grammar, tone roles, prompt family or gutter contract, change
  Sidekit's design contract first; this repository does not own those rules.
- If the change adds or renames user-facing copy, follow [`copy.md`](copy.md).
- If it alters what a provider can do, update [`providers/README.md`](providers/README.md)
  and the provider note under [`providers/`](providers/).
- If it changes how the app is used, update [`../user/README.md`](../user/README.md); if it is
  user-visible, add the release note and the in-app changelog entry.

## Where to read next

| Page | What it answers |
| --- | --- |
| [`architecture.md`](architecture.md) | module boundaries, contracts, persistence, adding a provider |
| [`playback.md`](playback.md) | engine rebuilds, sleep fades, loudness/gapless, seeks, transport state, chapters |
| [`ui.md`](ui.md) | loading/status surfaces, queue rows, row markers, collection facts, manual Library order |
| [`menus.md`](menus.md) | Sidetrack's media row verbs, playback gestures and Now Playing choices; the shared grammar is Sidekit's design contract |
| [`focus.md`](focus.md) | the list cursor, focus glide and reordering |
| [`copy.md`](copy.md) | where user-facing copy lives, naming rules, spelling and translations |
| [`testing.md`](testing.md) | suites, shared shapes, coverage floors, device logs, where a test belongs |
| [`providers/README.md`](providers/README.md) | capability matrix, playlist permissions and what each service deliberately does not do |
| [`providers/`](providers/) | sign-in, catalog, playback and reporting notes for each service, plus Spotify auth invariants |
| [`releasing.md`](releasing.md) | the release workflow, the mandatory bridge, the app pack |
| [`../todo/open.md`](../todo/open.md) | open work and where it lives in the code |
| [`../todo/future.md`](../todo/future.md) | work that is not ready to schedule: no route yet, or a dependency this build does not have |

Device access without a cable is in the local-only
[`.adb-without-cable.md`](.adb-without-cable.md), which is never committed.
