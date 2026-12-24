# Brand studies

Open [`brand-preview.html`](brand-preview.html) in a browser. It needs no server and no network. It shows the
earlier icon, three concepts for a new one and two layouts for the Google Play feature graphic.

**Locked: concept B and layout 2 (halftone).** The app icon and `docs/assets/logo.svg` use concept B; new
store images use both. Concepts A and C and layout 1 stay only as a record.

| Concept | Idea |
|---|---|
| `concept-a` | An open spread on ink. The gutter and one curve leave a P between the pages. |
| `concept-b` | A bound cover in charcoal. Its terracotta ribbon is the tallest bar of a waveform. |
| `concept-c` | The earlier open book as a linoprint. Its lines bend into arcs around a copper centre. |

## Export

This writes `play-icon-512.png` and `feature-graphic-1024x500.png`, with their SVGs, to `design/export/concept-b/`, which
Git ignores:

```bash
scripts/export-brand-assets.sh concept-b
```

The feature graphic is layout 2 unless `--feature 1` asks for the title page; `--feature 2-tr` is layout 2 in Turkish. The script uses `rsvg-convert`, `resvg`,
Inkscape or Playwright, whichever it finds, and says what to install if there is none.

The artwork is in `brand-preview.html` itself: the shapes in the SVG with the id `masters`, the colours in the JSON with
the id `tokens`. Change it there, and the page and the exports follow. The lettering is outlined, so changing the words
means outlining them again.

## Concept B in the app

The launcher icon is concept B, drawn on the 108 dp canvas with everything inside the 66 dp circle that no mask cuts:

- `ic_launcher_background.xml` and `ic_launcher_foreground.xml` in `app/src/main/res/drawable/` carry the page's paths
  and colours. `ic_launcher_monochrome.xml`, for themed icons, is the cover with the bookmark and the waveform cut out.
- `ic_launcher.png` and `ic_launcher_round.png` in `mipmap-mdpi` to `mipmap-xxxhdpi` are the same art, for tools that
  want a bitmap. Android 8 and later, all the app supports, uses the adaptive icon in `mipmap-anydpi`.

These are copies: a change to concept B on the page has to be made in them too.

The notification icon, `ic_stat_dinle.xml`, is a simpler cut of the monochrome one: four thinner bars and the bookmark,
spaced so that they stay apart at 24 dp.

The colours are in the app's Paper and Night palettes (`Color.kt`):

| Colour | Paper (light) | Night (dark) |
|---|---|---|
| Parchment `#E9E0CF` | raised containers, text on dark | text, inverse surface |
| Charcoal `#292521` | text, inverse surface | raised containers, text on the accent |
| Terracotta `#CF5F33` | deepened to `#9D4725` | lightened to `#E3845F` |

Terracotta itself is 3.0:1 on parchment and 3.9:1 on charcoal, under the 4.5:1 that text needs. It stays as it is only in
the artwork. Sepia and AMOLED keep their own colours.

## The store images

`icon.png` and `featureGraphic.png` in `fastlane/metadata/android/en-US/images/` and `tr-TR/images/` are the exports above:
the same icon in both, and layout 2 in each language. After a change on the page, export both and copy them there:

```bash
scripts/export-brand-assets.sh concept-b --out design/export/en
```

```bash
scripts/export-brand-assets.sh concept-b --feature 2-tr --out design/export/tr
```
