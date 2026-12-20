# Release notes

One file per version, named `<version>.md`. The release workflow publishes the matching file
verbatim as the GitHub release body and refuses to publish without it.

- Write for users, not contributors: what changed for them and why it matters.
- Never address the reader as "you" or "your". Describe what the app does and what it stopped
  doing, not what the reader does with it.
- No bold lead sentences. Each change reads as prose: where the change is, what changed, and
  if it matters in practice, how it influences use.
- Name things the way the screen shows them. A control only makes sense with its location
  attached — "the Previous and Next buttons on the Now Playing screen", not just "Previous and
  Next".
- No opening paragraph. The notes start at the first change section — no "this release is about
  X" summary, no theme framing. A release is a list of changes, not a statement of intent.
- Don't lean on project jargon or prior context.
- Add the same release to `app/src/main/res/raw/changelog.txt`; the About page reads only that file.
- A published note is history. Correct a factual error in place if necessary; otherwise let the
  next release carry the correction.

The full release process is in [`../dev/releasing.md`](../dev/releasing.md).
