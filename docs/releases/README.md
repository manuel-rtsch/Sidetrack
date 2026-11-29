# Release notes

One file per version, named `<version>.md`. The release workflow publishes the matching file
verbatim as the GitHub release body and refuses to publish without it.

- Write for users, not contributors: what changed for them and why it matters.
- Add the same release to `app/src/main/res/raw/changelog.txt`; the About page reads only that file.
- A published note is history. Correct a factual error in place if necessary; otherwise let the
  next release carry the correction.

The full release process is in [`../dev/releasing.md`](../dev/releasing.md).
