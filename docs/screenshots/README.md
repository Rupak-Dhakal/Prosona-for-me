# Screenshots

`scripts/frame-screenshots.py` puts real captures of the app into a plain phone frame. It never draws a screen: a capture
that is missing is reported and left out.

- `raw/` holds your captures. Git ignores it.
- `dist/readme/` holds the framed screens and the light and dark pairs that both READMEs show.
- `dist/play/` holds the same screens at 1080 × 1920 with a short caption, for the Play listing.

## Where the current images come from

They show the real v1.8.0 interface, but they were not taken on a phone. The app's own activity, importer, database and
themes were run on a computer through the test harness in `app/src/sharedTest/java/app/dinle/qa`, which draws with
Android's own graphics code. The books are sample files with public-domain titles. The Supertonic 3 voice was only
registered, not installed, because no speech runs there, so the player is shown before playback starts and no sentence is
highlighted.

**Replace them with captures from a phone before you upload anything to Google Play.** Add your six files as described
below and run the script; nothing else has to change.

## 1. Capture

Turn on USB debugging and connect the phone. Set the app language to English, use a book you may show (a public-domain
one), and check that the six screens hold nothing private. Then run each command with its screen open, from the
repository root.

Library tab, as covers, **App theme: Paper**:

```bash
adb exec-out screencap -p > docs/screenshots/raw/01-library-light.png
```

The same tab, **App theme: Night**:

```bash
adb exec-out screencap -p > docs/screenshots/raw/01-library-dark.png
```

A page of the book, **reader theme: Paper**. Sync mode while it plays is the best choice, because it shows the
highlighted sentence:

```bash
adb exec-out screencap -p > docs/screenshots/raw/02-reader-light.png
```

The same page, **reader theme: Night**:

```bash
adb exec-out screencap -p > docs/screenshots/raw/02-reader-dark.png
```

The reader in **Listen** mode, while it plays:

```bash
adb exec-out screencap -p > docs/screenshots/raw/03-tts-player.png
```

The **Text & theme** sheet, open over a page:

```bash
adb exec-out screencap -p > docs/screenshots/raw/04-themes-fonts.png
```

See which files are there:

```bash
python3 scripts/frame-screenshots.py --list
```

## 2. Frame

The script needs Python 3 and Pillow:

```bash
python3 -m pip install Pillow
```

Write both sets:

```bash
python3 scripts/frame-screenshots.py --crop-top 130 --crop-bottom 140
```

The two crops take off the status bar and the navigation bar, in capture pixels. 130 and 140 fit a 1220 × 2712 phone with
three-button navigation. For another phone, open one capture and measure both bars.

| Option | Effect |
|---|---|
| `--set readme` or `--set play` | writes only one of the sets |
| `--raw DIR`, `--out DIR` | other folders |

The captions are in `SCREENS` at the top of the script. The test keeps them at four to six words and inside the margin:

```bash
python3 scripts/test_frame_screenshots.py
```

## 3. Upload to Google Play

Upload the files in `dist/play/` under **Store presence → Main store listing → Phone screenshots**. Play takes two to
eight. A good order is `02-reader-light`, `03-tts-player`, `01-library-light`, `04-themes-fonts`, `02-reader-dark`,
`01-library-dark`.

### Without frames

Play also takes the captures as they are, so you can skip step 2. Its
[rules](https://support.google.com/googleplay/android-developer/answer/9866151) ask for a JPEG or a 24-bit PNG without
alpha, sides between 320 and 3840 px, and a long side at most 2.3 times the short one. A 1080 × 2340 or 1220 × 2712
capture fits. `screencap` writes an alpha channel, so remove it first:

```bash
python3 -c "from pathlib import Path; from PIL import Image; [Image.open(p).convert('RGB').save(p) for p in Path('docs/screenshots/raw').glob('*.png')]"
```

Then upload the files from `raw/`. This keeps the status bar, so clear your notifications before you capture.

### Other stores

F-Droid and IzzyOnDroid read `fastlane/metadata/android/en-US/images/phoneScreenshots/`, numbered from `1.png`. To change
what they show, copy the new files there.
