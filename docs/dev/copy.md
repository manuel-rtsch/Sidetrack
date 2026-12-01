# Copy and translation

Sidetrack's user-facing copy lives in `app/src/main/res/values/strings.xml`. English is the
default locale; a translation is a `values-<language>/strings.xml` file with the same keys. No
build change is needed to add one.

## What belongs in resources

- Everything a screen, action bar, notice, notification or accessibility node says.
- Labels that name a kind of thing ("Playlist", "Audio quality"), including the labels on core enums.
- Sentences assembled from counts or content: use a format argument or a `<plurals>` resource.

What does **not** belong in resources:

- Service data: track titles, artist names, playlist owners, server names.
- Brand names: Spotify, Plex, Jellyfin, Navidrome, Sidetrack.
- Log tags, preference keys, routes, JSON field names and protocol constants.
- Long-form content that ships as an asset rather than as UI copy (the changelog and licences).

If a provider currently assembles a sentence from service data (for example
`"${playlist.owner} · ${playlist.trackCount} tracks"`), the provider should expose the parts and the
UI should format them. A translated string must never be parsed with `split(" · ")`.

Provider exception messages are diagnostics, not copy: the app maps `ServiceFailure` to its own
resources and never renders the provider's sentence.

## Keys

Keys are `snake_case` and read `area_subject`, where `area` is the screen or shared surface:
`action_`, `a11y_`, `notice_`, `status_`, `screen_`, `field_`, `settings_`, `library_`, `search_`,
`queue_`, `now_playing_`, `podcast_`, `playback_`, `onboarding_`, `keypad_`, `about_`, `licence_`.

- One sentence, one key. If the same English sentence appears on two screens, both call the same
  resource. Split a key only when a translation would need a different grammatical context, and
  leave a comment next to both keys saying why.
- `action_` is for a visible button label. `a11y_` is for a `contentDescription` or `onClickLabel`
  that is spoken rather than drawn. A label that includes an item name is `a11y_…_for` and takes a
  `%1$s` argument.
- Prefer a noun that names the kind. The item's name travels in the accessibility label, not in
  the visible action, so a long title cannot push a bar's label out of its slot.

## Formatting

- Use positional arguments (`%1$s`, `%2$d`); never assume the English word order survives.
- Use `<plurals>` for anything counted ("1 track", "12 tracks", "23 minutes").
- Do not concatenate translated fragments to build a sentence. A sentence is one resource.
- Keep the `%` sign, units and separators inside the resource where a translator can move them.

## Resolving in code

- **Compose:** `stringResource(R.string.…)` or `UiText.asString()`. A composable that builds a
  Sidekit action receives the resources and resolves the label at construction, because
  `SideAction.label` is a `String`.
- **View models and controllers:** carry `UiText` (see `UiText.kt`) rather than a resolved string.
  This keeps state locale-independent and testable without Android resources.
- **Services and notifications:** resolve with `UiText.resolve(resources)` at the point the
  notification is built.
- **Tests:** assert `UiText` values where the subject is the state; use Robolectric resources when
  the subject is the rendered English copy.

## Rules that stay

- A notice names the kind, never the item (see [`menus.md`](menus.md)).
- A destructive action is last and red; a live action wears the accent; a close square changes
  nothing.
- `translatable="false"` is reserved for brand names. `UiCopyPolicyTest` enforces the allow-list,
  the snake_case rule, and the one-sentence-one-key rule.
