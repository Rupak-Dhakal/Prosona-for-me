# Changelog

All notable changes to Prosona are listed here. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

This file starts with v1.8.0. Earlier notes are in [`docs/releases`](docs/releases) and on the
[GitHub Releases](https://github.com/order-afk/Prosona/releases) page.

## [1.8.1] - 2026-12-24

### Added

- Persona finds the characters in plays from Standard Ebooks. Plays already in the library are analysed again.

### Changed

- New app icon, themed icon and notification icon: a bound book whose bookmark is part of a waveform.
- The light and dark themes take the icon's parchment, charcoal and terracotta. Sepia and AMOLED keep their colours.
- Clearer voice screens: voice packs, voice cast, the Listening sheet and the no-voices banner.
- Store listings in all 22 languages describe the lighter voice as an automatic stand-in, not a mode to choose, and use
  the new icon and feature graphic.

### Fixed

- The Amber (Ochre) accent is darker in the light themes, so its text reaches a contrast of 4.5:1 in dialogs.

## [1.8.0] - 2026-12-23

### Added

- Twenty more book and voice languages, for 22 in total: Spanish, German, French, Portuguese, Indonesian, Vietnamese,
  Swedish, Danish, Finnish, Italian, Dutch, Polish, Czech, Hungarian, Croatian, Romanian, Ukrainian, Russian, Hindi and
  Arabic join English and Turkish. The main voice (Supertonic 3) reads all of them from the pack already installed.
  Lighter Piper voices are accepted for all but Croatian. Automatic Persona casting stays limited to English and Turkish.
- The app's interface in all 22 languages, with a searchable language picker, and store listings to match.
- Right-to-left support for Arabic: page direction, tap zones, page scrubber, highlights and cover follow the book, and
  the menus follow the app language. Arabic PDFs are read in the right order, and search ignores harakat and tatweel.
- Listen, Sync and Read modes in the reader.
- Cyrillic letters in the Literata font, and a note in the font picker when the phone's font fills in missing letters.
- An automated release QA suite, run by hand: screens at two font scales, right-to-left layout, TalkBack order, PDFs and
  recognised speech in 22 languages. CI checks its voice settings on every pull request.
- A manually started workflow that builds and verifies the Google Play bundle (`.aab`) of an existing tag. The bundle
  keeps all 22 interface languages in the base APK.

### Changed

- Skipping, Stop and the sleep timer silence the old sentence at once, without waiting for the running synthesis call.
- Preparing a sentence for speech skips the rules it cannot need. The resulting text is identical.
- CI actions run on Node 24, and a dependency snapshot is submitted on every push to `main`.

### Fixed

- The main voice garbled digits in 19 of the new languages; it now receives numbers as words.
- The Ukrainian lighter voice came out as noise because it was given phonemes; it now receives letters.
- The main voice stalled and repeated words in long Vietnamese sentences; its tempo is now corrected by text length.
- TalkBack reads Arabic rows and dialogs in right-to-left order.
- Labels in the player dock, Settings and segmented buttons are no longer cut or broken inside a word at large font
  sizes, and stacked segments keep 48 dp touch targets.

### Security

- Vulnerable build-time libraries (among them BouncyCastle, Guava and jose4j) are raised to fixed versions. They are not
  part of the app.

[1.8.1]: https://github.com/order-afk/Prosona/compare/v1.8.0...v1.8.1
[1.8.0]: https://github.com/order-afk/Prosona/compare/v1.7.1...v1.8.0
