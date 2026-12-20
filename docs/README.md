# Documentation

Sidetrack's documentation is split by audience, so a reader can tell at a glance whether a page is
for using the app, changing it, or tracking work on it.

```
docs/
├── README.md        this index
├── user/            using the app: services, features, keys, limits, troubleshooting
├── dev/             building and changing the app: architecture, testing, conventions, providers
├── todo/            open work and work not ready to schedule
└── releases/        published release notes, one note per version plus an index
```

Root `README.md` is the project landing page and install guide. It links here for everything
deeper.

## The four areas

| Area | Who it is for | What belongs there |
| --- | --- | --- |
| [`user/`](user/README.md) | people running Sidetrack | first run, service support, features, keypad, limits, troubleshooting |
| [`dev/`](dev/README.md) | people building or changing Sidetrack | setup, architecture, playback, UI/list conventions, testing, release process, provider notes |
| [`todo/`](todo/open.md) | maintainers | open tasks ([`open.md`](todo/open.md)), and what is not ready to schedule ([`future.md`](todo/future.md)) |
| [`releases/`](releases/README.md) | users and maintainers | the published notes for each version |

Start with [`dev/README.md`](dev/README.md) if you are new to the codebase.

## Where a change goes

- **A user-visible change** updates `docs/releases/<version>.md` (the release body) and
  `app/src/main/res/raw/changelog.txt` (the in-app changelog). If the change alters how the app is
  used, also update [`user/README.md`](user/README.md).
- **A module, contract, persistence or data-flow change** updates [`dev/architecture.md`](dev/architecture.md).
- **A playback, audio-settings, sleep-fade or seek change** updates [`dev/playback.md`](dev/playback.md).
- **A loading/status, queue, row-marker, collection-fact or Library-order change** updates
  [`dev/ui.md`](dev/ui.md).
- **A test command, suite, coverage floor or shared-shape rule** updates [`dev/testing.md`](dev/testing.md).
- **A shared UI rule** — bar grammar, tone roles, prompts, the row gutter, keypad or touch
  behaviour — belongs to Sidekit's design contract, not this repository. Change it in
  [`Sidekit/docs/design/`](https://github.com/manuel-rtsch/Sidekit/tree/main/docs/design) and let
  Sidetrack follow.
- **A Sidetrack media action, row verb or Now Playing choice** updates [`dev/menus.md`](dev/menus.md).
- **How a list takes the D-pad, or where the focused row is placed** updates [`dev/focus.md`](dev/focus.md).
- **A user-facing string, key name or translation rule** updates [`dev/copy.md`](dev/copy.md).
- **A provider capability, playlist permission or shared provider rule** updates
  [`dev/providers/README.md`](dev/providers/README.md); a non-obvious wire decision goes in that
  provider's note under [`dev/providers/`](dev/providers/).
- **New work** goes in [`todo/open.md`](todo/open.md) as an unchecked item; an idea with no route
  yet goes in [`todo/future.md`](todo/future.md). When it is settled,
  move the durable decision and the route not taken into the matching page under `docs/dev/`
  (architecture, playback, UI, testing, menus or provider notes) and remove the open item.

## Conventions

- Every page starts with one `#` heading that names the thing, then one short paragraph saying what
  the page is for. No page is a scratchpad.
- Links inside `docs/` are relative to the page. Shell commands and workflow paths are **not**
  relative: `docs/releases/<version>.md` is a real repository path and must stay spelled that way.
- Release notes are the exception to every rule about prose: they are published verbatim as the
  GitHub release body, so write them for users, not for contributors.
- Two files are local-only and gitignored through `.git/info/exclude`: `/AGENTS.md` and
  `docs/dev/.adb-without-cable.md`. Never stage or commit them. If `git status` shows either, fix
  the exclude file rather than adding them to the repository.
- Do not create a new top-level directory under `docs/` without a second document to put in it. A
  single page belongs in `user/`, `dev/` or `todo/`.
