# Device render

One example render of the app on a Sidephone SP-01, used in the
[README](../../README.md). It is an **export**, not a source: the device body is
the CAD model, the screen is a captured UI.

| File | Keypad | Screen | Accent |
| --- | --- | --- | --- |
| `sp01-sundial-library-orange.png` | Sundial | Library | Orange `#FF8A00` |

Rendered at 1860×3000, 128 spp, on GPU by the SP-01 CAD and look-dev project
(`workspace/Renders`), then cropped to 3:4 to match the app screenshots it sits
beside and downscaled to 480×640 for this repository. The renderer's
`artifacts/renders/manifest.json` records the provenance:

| | |
| --- | --- |
| Renders commit | `44920b8` |
| Sidetrack commit of the captured screen | `27d1c85` |
| Rendered | 2026-12-03 |
| Capture source | `app/screenshots/portfolio/orange/sidetrack_library.png` |

Screen content comes from Sidetrack's own Roborazzi portfolio captures
(`PortfolioScreenshotTest`), so a UI change that should appear here needs
`make screens` in the renders project first, then `make renders`, then a
re-export.

The export is reproducible from the original:

```bash
magick sp01_sundial_library_orange_hero.png \
  -crop 1860x2480+0+256 +repage -resize 480x640 -strip \
  design/renders/sp01-sundial-library-orange.png
```

Do not edit the PNG by hand, and do not add the full-size renders: the originals
stay in the renders project's `artifacts/`.
