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
- Long-form content that ships as an asset rather than as UI copy (the changelog, and the
  licence text in `res/raw/licence_gpl_3_0.txt`, which must stay verbatim).

If a provider currently assembles a sentence from service data (for example
`"${playlist.owner} · ${playlist.trackCount} tracks"`), the provider should expose the parts and the
UI should format them. A translated string must never be parsed with `split(" · ")`.

Provider exception messages are diagnostics, not copy: the app maps `ServiceFailure` to its own
resources and never renders the provider's sentence.

## Keys

Keys are `snake_case` and read `area_subject`, where `area` is the screen or shared surface:
`action_`, `a11y_`, `notice_`, `status_`, `screen_`, `field_`, `settings_`, `library_`, `search_`,
`queue_`, `now_playing_`, `podcast_`, `playback_`, `onboarding_`, `keypad_`, `about_`, `license_`.

- One sentence, one key. If the same English sentence appears on two screens, both call the same
  resource. Split a key only when a translation would need a different grammatical context, and
  leave a comment next to both keys saying why. The queue is the documented case: `action_queue`
  is the add action and `queue_title` the place, so English "Queue" is allowed twice and
  `UiCopyPolicyTest` names the pair.
- `action_` is for a visible button label. `a11y_` is for a key that is spoken rather than drawn:
  a `contentDescription`, `onClickLabel`, `stateDescription`, `describeAs`, or a toggle's
  `offLabel`/`onLabel`. Two shapes are spoken by construction — a label passed to `IconTile`,
  `SkipTile` or `SidekitIconItem` (the icon is the only visible part), and the description argument
  of `restoreAction`/`PendingRestore`. A spoken label that includes an item name keeps the `_for`
  suffix and takes a `%1$s` (`a11y_close_actions_for`).
- A key that is *also* drawn keeps its drawn prefix and is not renamed: the shared transport
  (`action_play`/`action_pause`/`action_next`/`action_previous`, which the media notification also
  draws), `action_queue`, `option_open_queue`, `now_playing`, `status_loading`, and
  `toggle_off`/`toggle_on` (drawn as a settings row's value, spoken as a category button's off
  label). The same sentence on a button and in a screen reader is one key, not two.
- `SpokenCopyNamingTest` reads the call sites in `app/src/main/java` and fails when a spoken-only
  key is not `a11y_`, or when an `a11y_` key is drawn. `UiCopyPolicyTest` cannot see usage, so the
  two split the rule: that one owns the resource file, this one owns the Kotlin.
- Prefer a noun that names the kind. The item's name travels in the accessibility label, not in
  the visible action, so a long title cannot push a bar's label out of its slot.

## Spelling

The copy is American English, in the resource file and everywhere else a reader meets a sentence:
the in-app changelog (`res/raw/changelog.txt`), the store listing under `fastlane/` and
`metadata/`, and the strings drawn by Compose. British spellings are not used, whichever side of
the Atlantic a word's etymology favours.

| Use | Not |
| --- | --- |
| license, licenses | licence, licences |
| customize, customization | customise, customisation |
| normalize, normalization | normalise, normalisation |
| center | centre |
| color | colour |
| labeled, canceled, traveled | labelled, cancelled, travelled |
| catalog | catalogue |
| favorite | favourite |
| gray | grey |

A key whose value changes spelling follows it: `keyboard_customize`, `keypad_key_center`,
`license_missing`. Identifiers in Kotlin (a class name, an enum entry, a test's own variable) are
not copy and are left alone.

## Formatting

- Use positional arguments (`%1$s`, `%2$d`); never assume the English word order survives.
- Use `<plurals>` for anything counted ("1 track", "12 tracks", "23 minutes").
- Do not concatenate translated fragments to build a sentence. A sentence is one resource.
- Keep the `%` sign, units and separators inside the resource where a translator can move them.
- Capability and refusal sentences stay whole. `This service cannot %1$s playlists` with a verb
  argument looks like one family, but the verbs differ in valency ("add to playlists" carries a
  preposition the others do not) and a bare-verb slot is a translation hazard: word order, aspect
  and formality all move with the locale. Each refusal is its own sentence and its own key.
- A footer that offers a retry is one whole sentence with ` · Try again` inside the resource
  (`save_to_load_failed`, `list_load_more_failed`). Never a shared suffix concatenated onto
  another sentence through a format argument — that is fragment concatenation, and the separator
  must stay where a translator can move it. The same rule applies to any new footer.
- A row's trailing value is a short state, never a sentence (`On`, `Off`, a bitrate, a service
  name). `SidetrackItem(secondary = …, secondaryToEnd = true)` gives the title `weight(1f)` and the
  value its intrinsic width; a sentence in that slot squeezes the label to zero. The label is already
  the instruction, so the value stays short.
- `Buffering…` and `Buffering` stay two keys: the ellipsis marks a drawn label that is still going,
  while the plain form is a spoken `stateDescription`. Same fact, two grammatical surfaces,
  pinned by `AccessibilitySemanticsTest`.
- The `library_*_loading` and `library_*_load_failed` family stays whole per category: carrying the
  noun in `%1$s` saves keys but costs translator clarity. Revisit only if the family grows again.
- An article belongs to the grammar of the surface, not to the noun. A drawn label and a short
  notice drop it (`Add to queue`, `Open queue`, `Added track to queue`); a spoken sentence names
  the container (`Add %1$s to the queue`, `Restore %1$s to the queue`).
- One word for an unavailable thing: the bare status is **Not available** (`filter_not_available`),
  and a sentence carries the scope (`Not available on this account`, `This service isn't available
  in this build`). Not `Unavailable` beside it. A row that has a specific reason says the reason
  instead of the bare word (`service_not_in_build`), because two rows cannot share one bare status
  without sharing one key.
- Store the sentence in its normal case and let the surface style it. An overline, a section
  label or a badge uppercases where it draws (`SectionLabel`, the Home tile's eyebrow); the
  resource never holds `NOW PLAYING` or `END OF TRACK`. Two surfaces that shout the same sentence
  therefore share one key instead of keeping a shouted copy each — which is also how the policy
  test can see the duplicate.

## Translations

A translation is `app/src/main/res/values-<language>/strings.xml` with the same keys as the
default file. Keep `app_name` out of a translation (it is a brand name), keep every format
argument, and use the locale's plural quantities (German, French and Spanish all use
`one`/`other` for integer counts). The gender of a noun that arrives through `%1$s` is unknown to
the resource, so a sentence that names a kind must avoid an article: `%1$s konnte nicht geladen
werden`, not `Dieses %1$s …`.

### German

German copy is informal (*du*), matches the length budget of the English line, and uses this
glossary:

| English | German |
| --- | --- |
| track | Titel |
| artist | Künstler |
| album | Album |
| playlist | Playlist |
| show | Sendung |
| liked songs | Lieblingssongs |
| queue | Warteschlange |
| shuffle | Zufallswiedergabe |
| keypad | Tastenfeld |
| now playing | Läuft gerade |
| history | Verlauf |
| sleep timer | Sleep-Timer |

Decisions worth keeping:

- `repeat_context` is **Wiederholen: alles**, not the jargon *Kontext*.
- `action_unfollow` is **Entfolgen**, chosen over the longer *Nicht mehr folgen*.
- `action_queue` is **Einreihen**, the action; the queue itself is **Warteschlange** and
  owns `queue_title`, because German separates the verb from the noun. English therefore
  defines `Queue` twice (`action_queue` and `queue_title`), which is the documented context
  split `UiCopyPolicyTest` allows. The spoken add form still names the container
  (*zur Warteschlange hinzufügen*).
- Restore buttons say **zurückholen**, not *wiederherstellen*: the shorter verb fits a button
  and is the ordinary German for taking an edit back.
- The Now Playing Options entry is **Queue öffnen** while the page and other labels keep
  **Warteschlange**. *Warteschlange* is one unbreakable 14-character word and truncates in the
  two-entry Options bar; the loanword is the only short form that still names the destination.
- `search_hint_done` says **Zum Suchen bestätigen** instead of naming a physical key, because
  the keypad's confirm key differs by module.
- A drawn German compound with an explicit hyphen carries a zero-width space (`&#8203;`) after
  the hyphen: *Künstler-Radio*, *Titel-Radio*, *Tastenfeld-Einstellungen*, *Sleep-Timer*. Without
  that break opportunity a narrow row splits the second word itself (*Rad-io*) or pushes the
  trailing On/Off value out of the row. The ZWSP is invisible and leaves the label unchanged.
- `collection_load_failed`, `status_not_available`, `notice_list_still_loading` and
  `notice_list_load_failed` begin with the `%1$s` kind noun and never add an article, because
  *Album* (neuter), *Playlist* (feminine), *Sendung* (feminine) and *Künstler* (masculine) take
  different ones.

### French

French copy is informal (*tu*), keeps the English line's length budget, and uses this glossary:

| English | French |
| --- | --- |
| track | titre |
| artist | artiste |
| album | album |
| playlist | playlist |
| show | émission |
| liked songs | Titres likés |
| queue | file d’attente |
| shuffle | lecture aléatoire |
| keypad | clavier |
| now playing | Lecture en cours |
| history | historique |
| sleep timer | minuteur de sommeil |

Decisions worth keeping:

- `action_queue` is **En file**, short enough for the row bar; the queue as a place is **File
  d’attente** (`queue_title`), and the spoken form says *ajouter … à la file d’attente*.
- The Now Playing Options entry is **Ouvrir la file**; *file d’attente* is too long for the
  two-entry bar.
- Restore buttons say **Restaurer**, matching the ordinary French verb for undoing a deletion.
- Unlike German, the `noun_*` resources carry their article (`l’album`, `la playlist`,
  `l’émission`, `l’artiste`, `la collection`) because every sentence that slots them in also has
  the right contraction (`de l’album`, `dans l’album`).
- `search_hint_done` says **Valide pour rechercher** instead of naming a physical key, because
  the keypad's confirm key differs by module.
- French counts use `one`/`other`; zero and one take the singular form.

### Spanish

Spanish copy is informal (*tú*), keeps the English line's length budget, and uses this glossary:

| English | Spanish |
| --- | --- |
| track | pista |
| song | canción |
| artist | artista |
| album | álbum |
| playlist | playlist |
| show | programa |
| liked songs | Canciones que te gustan |
| queue | cola |
| shuffle | aleatorio |
| keypad | teclado |
| now playing | Reproduciendo ahora |
| history | historial |
| sleep timer | temporizador de sueño |

Decisions worth keeping:

- English *track* and *song* stay distinct: **pista** for track, **canción** for song.
- `action_queue` is **A la cola**; the queue as a place is **Cola** (`queue_title`), and the
  Options entry is **Abrir cola**.
- `liked songs` is **Canciones que te gustan**, Spotify's familiar phrase, shortened to **Te gusta**
  for the spoken like state.
- The `noun_*` resources carry no article because *álbum* and *programa* are masculine, *playlist*
  and *colección* feminine, and *artista* can be either. The sentences around them avoid
  agreement: **Aún se está cargando %1$s**, **No se pudo cargar todo: %1$s**.
- `search_hint_done` says **Confirma para buscar** instead of naming a physical key, because
  the keypad's confirm key differs by module.
- Spanish counts use `one`/`other`; countdown phrases agree with *min* (**Queda %1$d min** /
  **Quedan %1$d min**).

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
