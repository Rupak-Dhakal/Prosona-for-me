# Screenshots

The README gallery shows nine v1.5.1 screens in a 3 × 3 grid, all real phone captures. The captures go in
[`raw/`](raw/). [`scripts/frame_screenshots.py`](../../scripts/frame_screenshots.py) writes the framed PNGs that both
READMEs embed to [`framed/`](framed/).

| # | File | Screen | What it shows |
|---|---|---|---|
| 1 | `01-now` | Now tab | *Continue listening* card with time left, the *Today* daily goal ring and streak, *On your desk* |
| 2 | `02-library` | Library tab | Covers, status filters (*Reading*, *Up Next*, *Finished*), *New shelf*, the mini-player |
| 3 | `03-journal` | Journal tab | Current and longest streak, listening and reading time, daily goal, *Bookmarks & Quotes*, the *Activity* calendar |
| 4 | `04-reader-paper` | Reader · Paper | Literata, the highlighted sentence, the compact page row `‹ x ───●─── x / y`, the listening bar |
| 5 | `05-reader-black` | Reader · Black | AMOLED black, the brightness strip with the v1.5.1 vector sun toggle on Auto, the page row |
| 6 | `06-contents` | Contents sheet | *Chapters*, *Bookmarks* and *Quotes* tabs over the EPUB's own nested, expandable table of contents |
| 7 | `07-voice-cast` | Voice cast | *Multi-voice*, *Single voice*, *Use default*; *Skip spoken character names*; one voice per character with gender, age and line badges |
| 8 | `08-listening` | Listening sheet | *Quality* or *Eco*, voice picker, *Multi-voice* or *Single voice*, *Voice cast* count, speed, sleep timer |
| 9 | `09-quotes` | Bookmarks & Quotes | Saved quotes with their notes and dates |

When `raw/` has no capture for a screen, the script draws a wireframe instead. The wireframe uses the app's own
palettes and bundled fonts and carries a **WIREFRAME** ribbon, so the gallery keeps its shape. Every screen in the
list has a wireframe. Today all nine screens are real captures.

## Capturing

Turn on USB debugging and connect the phone. Set up each screen as described, then run its command from the
repository root. Use a book you are free to show, such as one from Project Gutenberg.

1. **Now** tab with a book in progress: the *Continue listening* card, the *Today* goal ring and *On your desk*:

   ```bash
   adb exec-out screencap -p > docs/screenshots/raw/01-now.png
   ```

2. **Library** tab as covers, the *All* filter selected, a book playing in the mini-player:

   ```bash
   adb exec-out screencap -p > docs/screenshots/raw/02-library.png
   ```

3. **Journal** tab: streaks, listening and reading time, daily goal and the *Activity* calendar:

   ```bash
   adb exec-out screencap -p > docs/screenshots/raw/03-journal.png
   ```

4. **Reader, Paper theme**, playing, controls shown. The highlighted sentence, the page row and the listening bar
   must be visible:

   ```bash
   adb exec-out screencap -p > docs/screenshots/raw/04-reader-paper.png
   ```

5. **Reader, Black theme**, playing, controls shown, the brightness strip open with the sun toggle on Auto:

   ```bash
   adb exec-out screencap -p > docs/screenshots/raw/05-reader-black.png
   ```

6. **Contents** sheet: in the reader, tap Contents and stay on the *Chapters* tab. Use a book with a nested table
   of contents, such as a play, and expand part of it:

   ```bash
   adb exec-out screencap -p > docs/screenshots/raw/06-contents.png
   ```

7. **Voice cast** of a play (for example *Hamlet*), after it has been analyzed: Listening → Voice cast:

   ```bash
   adb exec-out screencap -p > docs/screenshots/raw/07-voice-cast.png
   ```

8. **Listening sheet**: in the reader, tap the Quality chip:

   ```bash
   adb exec-out screencap -p > docs/screenshots/raw/08-listening.png
   ```

9. **Journal → Bookmarks & Quotes** with two or three saved quotes and their notes:

   ```bash
   adb exec-out screencap -p > docs/screenshots/raw/09-quotes.png
   ```

Keep the file names, because the script finds each capture by its name. If a `.png` and a `.webp` share a name,
the `.png` is used, so delete the old `.webp` when you replace it. `python3 scripts/frame_screenshots.py --list`
prints this list, marks each screen as a capture or a wireframe, and ends with the count of each.

## Framing

Needs Python 3 and Pillow (`pip install Pillow`):

```bash
python3 scripts/frame_screenshots.py --crop-top 130 --crop-bottom 140
```

`--crop-top` and `--crop-bottom` cut the status bar and the navigation bar from real captures. Both are in capture
pixels. The values 130 and 140 fit a **1220 × 2712** display with 3-button navigation: the status bar ends at row
129 and the navigation bar starts at row 2572. Rows 130 to 2571 are kept, so no system bar is left in the frame.
For another phone, open one capture and measure both bars. Wireframes are never cropped.

Each output is a 564 × 1047 PNG, or 564 × 1050 for a wireframe. The screen is 476 px wide, in an Ink (`#1E1B18`)
phone frame with a light rim, over a soft Ink shadow on a transparent background. It reads well on GitHub's light
and dark pages. Other options:

| Option | Effect |
|---|---|
| `--only 04-reader-paper 08-listening` | frame just these screens |
| `--caption en` / `--caption tr` | write the screen's title and subtitle under the phone, on a card, saved as `<name>-en.png` / `<name>-tr.png` |
| `--card paper` / `--card ink` | lay the phone on a Paper (`#F5F0E7`) or Ink (`#221E19`) card |
| `--no-placeholders` | skip screens that have no capture |
| `--colors 0` | keep full colour instead of a 256-colour palette |

`python3 scripts/frame_screenshots.py --help` lists every option.

## Hero showcase (v1.5.4)

The three phones at the top of both READMEs come from five captures. The first phone is one reader page shown in
three themes at once, as a before/after split: the left third is Paper, the middle third Night and the right third
AMOLED. A thin divider with a round `◀ | ▶` handle marks each band edge, and a small pill names each band's theme.
The other two phones are single captures, *Library · Night* and *Voice cast · AMOLED*. All three use the gallery's
phone frame and shadow, so they line up with the rest of the screenshots.

| Output in `framed/` | Captures in `raw/` | What to have on screen |
|---|---|---|
| `04-reader-themes.png` | `raw-reader-paper.png`, `raw-reader-night.png`, `raw-reader-amoled.png` | The **same** reader page three times. Change only the theme between captures (*Text & theme*: Paper, then Night, then AMOLED/Black), and don't scroll, turn the page, or toggle the controls |
| `02-library-night.png` | `raw-library-night.png` | Library tab in the Night app theme, as covers, a book playing in the mini-player |
| `07-voice-cast-amoled.png` | `raw-voice-cast-amoled.png` | A play's *Voice cast* (Listening → Voice cast) in the AMOLED app theme |

Capture the five screens:

```bash
adb exec-out screencap -p > docs/screenshots/raw/raw-reader-paper.png
```

```bash
adb exec-out screencap -p > docs/screenshots/raw/raw-reader-night.png
```

```bash
adb exec-out screencap -p > docs/screenshots/raw/raw-reader-amoled.png
```

```bash
adb exec-out screencap -p > docs/screenshots/raw/raw-library-night.png
```

```bash
adb exec-out screencap -p > docs/screenshots/raw/raw-voice-cast-amoled.png
```

Then frame all three phones with one command:

```bash
python3 scripts/frame_screenshots.py --hero --crop-top 130 --crop-bottom 140
```

The script prints one line per phone and ends with `3 hero phones framed, 0 waiting for captures`. If a phone is
missing a capture, the script skips it and leaves that phone's PNG in `framed/` unchanged, so you can capture the
screens a few at a time. The three reader captures must be the same size, because the bands are cut at the same
pixels. Captures of different sizes stop the run with an error. `--hero --list` shows which of the five captures are
present. These options adjust the split:

| Option | Effect |
|---|---|
| `--label-pos auto` / `top` / `bottom` | where the pills sit. `auto` (the default) finds the emptiest strip in the top or bottom fifth of the page, so the pills don't cover the reading text or a button |
| `--handle-y 0.5` | height of the `◀ \| ▶` handles, as a fraction of the screen (default: centred) |
| `--labels Kâğıt Gece AMOLED` | other pill names, for example Turkish ones (write them to another folder with `--out`) |
| `--caption en` / `--caption tr` | the phone's title and subtitle under it, as for the gallery |

The composer is tested on synthetic captures, which it writes to a temporary folder and nowhere in the repository:

```bash
python3 scripts/test_frame_screenshots.py
```

Once the three hero PNGs exist, point the first table in `README.md` at them. In `README.tr.md`, translate the
captions:

```html
<td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/04-reader-themes.png" width="260" alt="One reader page in three themes, split into vertical thirds: Paper on the left, Night in the middle, AMOLED on the right, with before/after handles on the dividers"><br><sub><b>Reader · Paper, Night, AMOLED</b><br>One page, three themes</sub></td>
<td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/02-library-night.png" width="260" alt="The Library tab in the Night theme: book covers, status filters and the mini-player"><br><sub><b>Library · Night</b><br>Covers, shelves, status filters, mini-player</sub></td>
<td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/07-voice-cast-amoled.png" width="260" alt="The voice cast of a play in the AMOLED theme: each character with its own voice"><br><sub><b>Voice cast · AMOLED</b><br>Offline multi-voice audio for plays & novels</sub></td>
```

Until then, both READMEs keep showing `04-reader-paper.png`, `02-library.png` and `07-voice-cast.png`.

## Embedding

Both READMEs use a 3 × 3 table. Each image is set to `width="260"` and has a two-line caption:

```html
<td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/04-reader-paper.png" width="260" alt="…"><br><sub><b>Reader · Paper</b><br>Literata, highlighted sentence, page scrubber</sub></td>
```

The captions are the titles and subtitles in the script's manifest. In `README.tr.md` captions, use the Turkish UI
names from `app/src/main/res/values-tr/strings.xml`.
