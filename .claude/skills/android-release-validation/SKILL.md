---
name: android-release-validation
description: >-
  Gate for anything that changes what Prosona ships or how it is built and signed. Trigger on: release prep, version
  bumps, dependency or gradle/libs.versions.toml edits, AGP / Kotlin / KSP / Gradle wrapper changes,
  app/build.gradle.kts, proguard-rules.pro, AndroidManifest.xml permission or component changes, vendored app/libs
  AARs, .github/workflows (ci, release, fdroid-source-build, supply-chain-audit, android-integration),
  scripts/qa-gate.sh, release_prep.py, verify_release_apk.py, verify-vendored-aars.py, fastlane metadata or
  changelogs, docs/fdroid/app.prosona.yml, F-Droid / IzzyOnDroid builds, or Google Play .aab preparation. Symptoms:
  a qa-gate or supply-chain failure, a permission appearing in the merged manifest, a missing font or .so in the
  release APK, a changelog over 500 characters. Do NOT trigger on: playback or synthesis logic (use
  android-audio-engineering / prosona-tts-playback); Compose UI or strings (use prosona-compose-ui-l10n).
---

# Android Release Validation (Prosona)

Prosona ships one codebase to three channels: signed GitHub Releases, an unsigned F-Droid source build, and a Google
Play bundle. Each channel re-checks the same promises: offline, arm64 only, reproducible, documented binaries.
A change that passes `:app:assembleDebug` can still break all three. This skill lists the promises and where each is
enforced.

## Workflow

1. **Find the enforcer.** For each invariant your diff can affect, note the script or workflow step below that
   checks it. Done when every touched invariant has a named check.
2. **Run the local gate:** `./scripts/qa-gate.sh --base origin/main` (add `--lock-room 5` when touching Room).
3. **Build release locally** when Gradle, R8, manifest or `app/libs` changed: `./gradlew :app:assembleRelease`, then
   `python3 scripts/verify_release_apk.py app/build/outputs/apk/release/app-release-unsigned.apk`.
4. **Report** anything only CI or a device can check (signing, 16 KB ELF alignment) as NEEDS-CI / NEEDS-DEVICE.

## 1. Identity and packaging

- `applicationId = "app.prosona"`, Kotlin `namespace = "app.dinle"` (`app/build.gradle.kts`). The namespace never
  moves: R, BuildConfig and manifest component names depend on it. qa-gate check 1.1.
- Debug installs side by side as `app.prosona.debug` (`applicationIdSuffix = ".debug"`, label from
  `app/src/debug/res`) and adds `x86_64` for the emulator. Release is `arm64-v8a` only.
- `versionCode` / `versionName` change only in a release commit made by `scripts/release_prep.py` (via
  `release.yml`); feature PRs never bump them.
- Room `DinleDatabase` is `version = 5`; a schema change needs a migration and `MigrationTest`.
- Backups: export writes `.prosona.json` / `.prosona.zip`; import must keep reading Dinle-era `.dinle.json` /
  `.dinle.zip` by header bytes (`BackupIo`). `android:allowBackup="false"`.

## 2. Offline privacy lock

- Manifest requests exactly `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK`,
  `POST_NOTIFICATIONS`. Library-merged `ACCESS_NETWORK_STATE` is stripped with `tools:node="remove"`.
- Never `INTERNET`, `ACCESS_NETWORK_STATE`, `READ/WRITE/MANAGE_EXTERNAL_STORAGE` or `READ_MEDIA_*`. Enforced by
  qa-gate 1.2 (source manifest), `release.yml` (`aapt2 dump permissions` on the signed APK) and
  `fdroid-source-build.yml` (network ban plus the four required permissions). A new dependency that merges a
  permission must be stripped or rejected.
- `dependenciesInfo { includeInApk = false; includeInBundle = false }`: no Google-encrypted metadata block.

## 3. Binary and signing invariants

- Native code comes only from the two vendored AARs (`app/libs/sherpa-onnx-2.0.3.aar`,
  `app/libs/piper-phonemize-v1.6.1.aar`); qa-gate 1.5 bans tracked loose `.so` files.
- F-Droid CI asserts `libonnxruntime.so`, `libsherpa-onnx-jni.so`, `libpiper-phonemize-jni.so` under
  `lib/arm64-v8a/`, no other ABI, and every `.so` LOAD segment aligned to `0x4000` (16 KB).
- APK zip alignment: `zipalign -c -P 16 4` (both `release.yml` and `fdroid-source-build.yml`).
- R8 on: `isMinifyEnabled = true`, `isShrinkResources = true`. JNI keep rules in `app/proguard-rules.pro` (see
  android-audio-engineering §3). Shrinking must not drop fonts or the Media3 icon: `verify_release_apk.py`.
- Signing is env-gated: Gradle signs only when all four `RELEASE_KEYSTORE_FILE`, `RELEASE_KEYSTORE_PASSWORD`,
  `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` are set; otherwise it writes `app-release-unsigned.apk`.
- `release.yml` uses the newest installed build-tools, runs `apksigner verify --print-certs` and fails unless the
  release key is the **only** signer.

## 4. Channels

- **GitHub Releases** (`.github/workflows/release.yml`): `release_prep.py prepare` writes changelogs and notes,
  runs `./scripts/qa-gate.sh --no-daemon`, builds `:app:assembleRelease`, signs/verifies, names the APK
  `Prosona-<tag>-arm64-v8a.apk` with a `.sha256`, then pushes commit and tag (needs the `RELEASE_PUSH_TOKEN` secret).
- **F-Droid / IzzyOnDroid** (`.github/workflows/fdroid-source-build.yml`, recipe `docs/fdroid/app.prosona.yml`):
  rebuilds the AARs from source (`scripts/fdroid-fetch-sources.sh`, `scripts/fdroid-build-libs.sh`), runs
  `:core:test :app:testDebugUnitTest :app:lintDebug :app:assembleRelease` with no signing env vars, and uploads the
  unsigned APK. Never add a signing step or a prebuilt binary to this path.
- **Google Play** (`.github/workflows/play-bundle.yml`, `workflow_dispatch` on an existing tag): builds
  `:app:bundleRelease`, checks signer, version, permissions, ABI and the split APKs (pinned bundletool), and keeps the
  `.aab` as a 3-day workflow artifact. Uploading it to Play Console is manual; it never goes on the GitHub release.
  - Play **app signing key** = the existing GitHub release key (RSA 2048), so GitHub and Play installs can update each
    other.
  - Play **upload key** = a separate key, used only by `play-bundle.yml` (`PLAY_UPLOAD_*` secrets). Never upload with
    the GitHub release key.
  - `bundle { language { enableSplit = false } }` stays: with language splits, the in-app picker offers languages the
    phone never downloaded. `includeInBundle = false` stays too. A new dependency needs a PLAN reference.

## 5. Supply chain and metadata

- `app/src/main/assets/licenses.md` records each vendored AAR's URL and SHA-256. Replacing an AAR means updating
  that line in the same commit; `scripts/verify-vendored-aars.py` (supply-chain-audit workflow) fails on drift.
- `app/src/main/res/font` holds 40 fonts; `verify_release_apk.py` checks each survives shrinking byte-for-byte.
- Fastlane changelogs (`fastlane/metadata/android/en-US` and `tr-TR`) are capped at 500 characters including the
  trailing newline (`CHANGELOG_MAX_CHARS` in `release_prep.py`; tests: `python3 scripts/test_release_prep.py`).
- Dependencies come only from `gradle/libs.versions.toml`.

## Verification

- `./scripts/qa-gate.sh --base origin/main` (invariants, then `:core:test :app:testDebugUnitTest :app:lintDebug`).
- `./gradlew :app:assembleRelease` and `python3 scripts/verify_release_apk.py <apk>` for build changes.
- Instrumented tests (`app/src/androidTest`): `./gradlew :app:connectedDebugAndroidTest`. In CI,
  `.github/workflows/android-integration.yml` runs them on an x86_64 emulator, path-filtered (androidTest, `data`,
  `backup`, `importer`, `app/schemas`, `core`, `app/build.gradle.kts`, `gradle/`): API 36 on PR and push, API 26 +
  36 (minSdk + targetSdk) on the Sunday schedule or a `matrix` dispatch. Touching Room, backup or PDF import without
  a green run there is NEEDS-CI.
- `python3 scripts/verify-vendored-aars.py` when `app/libs` or `licenses.md` changed.
- NEEDS-CI: signing, `apksigner` signer count, ELF 16 KB alignment (needs NDK `llvm-readelf`).
- NEEDS-DEVICE: install the release APK over the previous release (`adb install -r`) and confirm data survives;
  install debug beside it; confirm both engines play on the R8 build.
