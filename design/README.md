# Brand studies

Open [`brand-preview.html`](brand-preview.html) in a browser. It needs no server and no network. It shows today's icon,
three concepts for a new one and two layouts for the Google Play feature graphic.

| Concept | Idea |
|---|---|
| `concept-a` | An open spread on ink. The gutter and one curve leave a P between the pages. |
| `concept-b` | A bound cover in charcoal. Its terracotta ribbon is the tallest bar of a waveform. |
| `concept-c` | Today's open book as a linoprint. Its lines bend into arcs around a copper centre. |

## Export

This writes `play-icon-512.png` and `feature-graphic-1024x500.png`, with their SVGs, to `design/export/concept-b/`, which
Git ignores:

```bash
scripts/export-brand-assets.sh concept-b
```

`--feature 2` takes the second layout. The script uses `rsvg-convert`, `resvg`, Inkscape or Playwright, whichever it
finds, and says what to install if there is none.

The artwork is in `brand-preview.html` itself: the shapes in the SVG with the id `masters`, the colours in the JSON with
the id `tokens`. Change it there, and the page and the exports follow. The lettering is outlined, so changing the words
means outlining them again.

## Next: concept B in the app

Concept B is chosen, and `docs/assets/logo.svg`, which both READMEs show, already uses it. The app still has the old
icon. The switch is a pull request of its own:

1. `ic_launcher_background.xml` and `ic_launcher_foreground.xml`, plus the monochrome layer for themed icons. The
   concepts are drawn on the 108 dp canvas with everything inside the 66 dp circle, so the paths carry over.
2. `icon.png` and `featureGraphic.png` in `fastlane/metadata/android/en-US/images/` and `tr-TR/images/`. The Turkish
   feature graphic needs its own tagline.
