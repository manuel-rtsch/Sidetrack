# Releasing

A release is a tag. Everything after that is automated. The one thing that must never happen
silently is shipping an APK without the native Spotify bridge.

## Why the bridge is mandatory

`assembleRelease` can legitimately build without `libsidetrack_spotify.so`: the Gradle task that
builds it is off by default because it needs a Rust toolchain and the NDK. Such a build does not
crash — Spotify falls back to the public Web API, which rate-limits the desktop client ID, so the
app looks fine and then stalls.

Three gates stand in the way:

| Gate | Where | What it proves |
| --- | --- | --- |
| `verifySpotifyNative` | Gradle, before packaging | the generated jni libs hold a real `libsidetrack_spotify.so` for every required ABI, above the size floor, exporting `NativeBridge_nativeConnect` |
| `verifyReleaseApk` | Gradle, after packaging | the packaged APK contains that `.so` for every ABI it ships |
| `scripts/verify-apk.sh` | release workflow / by hand | the artefact is signed with the Sidetrack release certificate, declares the expected package and version, and carries the bridge for exactly the advertised ABIs |

`verifySpotifyNative` and `verifyReleaseApk` hang off `assembleRelease`, so a native-less release
build fails on the machine that runs it. Debug, dev, profile and demo builds stay
native-optional.

## Cutting a release

1. Merge to `main` and wait for CI. The `Native Spotify bridge` job builds the bridge and packages
   a release APK, so a broken `native/` or a packaging regression fails there.
2. Write the notes to `docs/releases/<version>.md` (rules in
   [`../releases/README.md`](../releases/README.md)). This file becomes the release body verbatim;
   the workflow refuses to publish without it. Add the same release to the app's own changelog,
   `app/src/main/res/raw/changelog.txt`: the About page's Changelog reads only that file, so a
   release missing from it is one the app never mentions.
3. Tag and push:

   ```sh
   git tag -a v0.4.2 -m "Sidetrack 0.4.2"
   git push origin v0.4.2
   ```

4. The `Release` workflow checks the tag is on `main`, builds both APKs with
   `-PsidetrackNative=true`, verifies and publishes. Re-running it is safe: an existing release
   has its assets and notes replaced.

`workflow_dispatch` runs the same job for an existing tag, which is how a release is rebuilt after
a failure without force-pushing the tag.

## The app pack

SP-01 users can install Sidetrack from the
[app pack](https://manuel-rtsch.github.io/sidetrack-pack/), an F-Droid repository the
Library app adds as a source. It carries no code: it is rebuilt from these releases on every
run, and its signing key is separate from the APK key (it signs the index, not the app). The
pack's own README is the runbook. Its `scripts/smoke-test.sh` proves a deploy actually moved: it
polls the cache-busted live index until it reports the newest `versionCode` of the build just made,
then range-fetches the APK that index names. A green Pages deploy alone does not mean every URL
serves the new build.

The release workflow's last step asks the pack to rebuild via `repository_dispatch`. That step is
in the workflow rather than a release-triggered workflow because an event produced with
`GITHUB_TOKEN` does not start another workflow — the trigger would never fire. If
`APP_PACK_DISPATCH_TOKEN` is unset the step warns and exits, and the pack's weekly cron picks the
release up instead. A release is never failed by the pack.

A release carries **two** APKs, `Sidetrack-<version>-arm64-v8a.apk` and
`Sidetrack-<version>-armeabi-v7a.apk`, plus `SHA256SUMS.txt`. `scripts/release.sh` runs
`-PsidetrackAbis=<abi>` once per asset, so each APK holds one bridge instead of three: arm64-v8a is
every SP-01's ABI, armeabi-v7a is the 32-bit phone the app still runs on, and both are about a
third of the download a universal APK would be. The app pack's `apps.json` names the
`*-arm64-v8a.apk` glob, because an F-Droid index holds one file per `versionCode`, so the pack
serves the arm64 build and the armv7 asset is the GitHub release's. The universal build is not
published; an emulator or an x86_64 phone gets one from
`./gradlew :app:assembleRelease -PsidetrackNative=true` without `-PsidetrackAbis`.

## Repository secrets

| Secret | Contents |
| --- | --- |
| `SIDETRACK_KEYSTORE_BASE64` | the release `.jks`, `base64 -w0` |
| `SIDETRACK_STORE_PASSWORD` | `storePassword` |
| `SIDETRACK_KEY_ALIAS` | `keyAlias` |
| `SIDETRACK_KEY_PASSWORD` | `keyPassword` |
| `APP_PACK_DISPATCH_TOKEN` | fine-grained PAT, `contents: write` on `manuel-rtsch/sidetrack-pack` only |

The workflow writes `keystore.properties` (gitignored) from them, the same file
`app/build.gradle.kts` reads locally. The certificate is pinned in `scripts/verify-apk.sh`, so an
APK signed with a different key fails the release rather than shipping — Sidekit trusts the app as
a host only by that certificate.

## Building by hand

The workflow has no exclusive logic: it calls `scripts/release.sh`, and so can you.

```sh
scripts/release.sh 0.4.2
```

It requires `cargo`, `cargo-ndk`, the NDK and `ANDROID_HOME`, a clean tree, and `HEAD` to describe
exactly as `v<version>` (`versionName` comes from `git describe`). The output lands in
`build/release/` with `SHA256SUMS.txt`, and each APK has already been through
`scripts/verify-apk.sh`. Publishing by hand is then:

```sh
gh release create v0.4.6 \
  build/release/Sidetrack-0.4.6-arm64-v8a.apk \
  build/release/Sidetrack-0.4.6-armeabi-v7a.apk \
  build/release/SHA256SUMS.txt \
  --notes-file docs/releases/0.4.6.md
```

## Local iteration

`./gradlew :app:assembleDebug` (or `installDev`) builds without Rust or the NDK, which keeps the
loop fast. Add `-PsidetrackNative=true` when the change touches `native/` or the Spotify bridge.
