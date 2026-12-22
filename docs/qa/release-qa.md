# Release QA sweep

One command replaces the 22-language screenshots and the ear tests before a release:

```bash
scripts/release_qa_sweep.py --all
```

It writes `build/release-qa/release-qa-report.md`: a PASS/FAIL matrix, then only the failures, each with its screenshot
(`screens/`) or recording (`clips/`). Exit code 1 means there is something to look at.

| Option | Runs |
|---|---|
| `--ui` | Layout at 1.0× and 2.0×, TalkBack, saved places, search, BiDi, PDF, translated strings, no network permission |
| `--tts` | The app's `speakText` through sherpa-onnx: audio checks, Voice 0–9 matrix, speech back to text |
| `--langs ar,de` | Only these languages |
| `--device no` | Leaves out the emulator half (the report says so) |
| `--asr sherpa` | The same Whisper turbo from GitHub, where Hugging Face is out of reach |

On GitHub: Actions → **Prosona Release QA** → Run workflow. It needs no phone and no local set-up.

## What a local run needs

- JDK 21 and `ANDROID_HOME`. The first run downloads Robolectric's Android 16 jar (210 MB) to `~/.m2`.
- For the emulator half: KVM (`/dev/kvm`) and one running emulator, API 36, image `default`, `x86_64`. The suite sets the
  screen to 360 × 740 dp and puts size and font scale back afterwards. Use an emulator, not your own phone: Gradle
  uninstalls the app after the run, library included.
- For `--tts`: Python 3.10+ (3.12 or later is simplest), `git`, `cmake`, a C++ compiler, and

  ```bash
  pip install -r scripts/release_qa/requirements.txt
  ```

- About 5 GB in `~/.cache/prosona-release-qa` (`PROSONA_QA_CACHE` moves it). Voice packs, the speaker model and the
  phonemizer are pinned by SHA-256 or commit in `scripts/release_qa/models.py`; the app never sees them.

## How it judges

- The screens are the app's own, inside `MainActivity`; the same Kotlin suite (`app/src/sharedTest`) runs on Robolectric
  and on the emulator. Google's AccessibilityChecks, dialogs with a text field and the phone's own Naskh are emulator only.
- Compose's `hasVisualOverflow` is also true for text that fits, so a cut is confirmed on its lines (`ScreenAudit`).
- The strings spoken come from `SpeakTextExportTest`, so tempo, pauses, seed and abbreviations are the app's. Croatian has
  no Piper voice, as in the app.
- The limits are fixed per language in `dsp.py`, `voices.py` and `asr.py`. A clip that fails only ASR may be a recogniser
  slip: listen to it before opening a bug.
- Ordinary test runs leave the suite out; `-PreleaseQa` turns it on.

Still by hand: how a voice *feels*, heat and battery, Doze and wake locks, and memory on a real phone
(`.claude/skills/prosona-tts-playback/references/device-checks.md`).
