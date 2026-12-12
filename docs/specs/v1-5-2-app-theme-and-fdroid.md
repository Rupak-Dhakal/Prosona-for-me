# Dinle v1.5.2 — App Theme (`AppTheme`) and IzzyOnDroid / F-Droid Readiness

**Target Version:** `v1.5.2` (`versionCode = 9`, tag: `v1.5.2`)  
**Recommended Branch:** `feat/v1-5-2-theme-and-fdroid` (branched after merging `docs/readme-v1-5-1` → `main`)  
**Scope:**
1. App-wide theme selection (`AppTheme`: System · Paper · Night · AMOLED Black) and `ReaderTheme.AUTO` integration.
2. IzzyOnDroid / F-Droid readiness (`dependenciesInfo`, `PRIVACY.md`, and `fastlane/metadata/android/` EN/TR metadata).

---

## 1. Preserved Architectural Invariants

The following components **must remain untouched** in this release:
* **Room Schema:** Remains at `v5` (no database migration).
* **Playback Core & `:core` Text Pipeline:** `PlaybackEngine`, `ResourceGovernor`, `SynthesisPipeline`, `PcmFeeder`, `Navigator`, and `TEXT_PIPELINE_VERSION = 1` remain unchanged.
* **Protected Code Block:** `ReaderScreen.kt` protected block hash (`eba9e317c7f9e0c6`) remains unchanged.
* **Permissions:** `AndroidManifest.xml` declares only `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK`, `POST_NOTIFICATIONS` (+ `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`); zero network and zero extra storage permissions are preserved.
* **Build & Packaging:** 16 KB page alignment (`zipalign -c -P 16 4`), all 40 bundled fonts preserved after R8, 0 lint errors (6 baseline warnings unchanged).

---

## 2. Feature 1: App Theme (`AppTheme`)

### 2.1. Data Model & DataStore
* New enum: `AppTheme { SYSTEM, PAPER, NIGHT, AMOLED }`
  * Default value: `AppTheme.SYSTEM` (existing users see no unexpected change after upgrading).
* DataStore key: `app_theme` (`stringPreferencesKey("app_theme")`); unknown or missing values safely fall back to `AppTheme.SYSTEM`.

### 2.2. Color Palette & `DinleTheme`
* `DinleTheme(appTheme: AppTheme, ...)` resolves the active color scheme as follows:
  * `SYSTEM` → `Night` or `Paper` based on `isSystemInDarkTheme()`.
  * `PAPER` → Light Paper color scheme.
  * `NIGHT` → Dark Night color scheme.
  * `AMOLED` → Pure black (`#000000`) variant of `Night` with subtle elevated surfaces (`#0D0D0D` / `#141414` for cards and bottom sheets); accent colors (Ember `#9A3F24` / light ember, Eco moss green) maintain WCAG AA contrast.

### 2.3. System Bars (Edge-to-Edge)
* Inside `MainActivity` or the root `DinleTheme` `SideEffect`, bind `WindowInsetsControllerCompat`'s `isAppearanceLightStatusBars` and `isAppearanceLightNavigationBars` to the **resolved `AppTheme` light state** (`resolvedTheme == PAPER`) rather than `isSystemInDarkTheme()`.
* This ensures status/navigation bar icons stay light when `Night`/`AMOLED` is selected on a light system, and dark when `Paper` is selected on a dark system.

### 2.4. `ReaderTheme.AUTO` & Brightness Memory Link
* When the reader theme is set to `ReaderTheme.AUTO`, it follows the **resolved `AppTheme`** instead of the raw system theme:
  * `AppTheme → PAPER` ⇒ Reader `Paper`
  * `AppTheme → NIGHT` ⇒ Reader `Night`
  * `AppTheme → AMOLED` ⇒ Reader `AMOLED Black`
* Because the reader's separate light/dark brightness memory already reads the effective reader theme's dark state, switching `AppTheme` while in `ReaderTheme.AUTO` automatically selects the matching brightness bucket.

### 2.5. Settings UI (`SettingsScreen`)
* Add an **Appearance** section in `SettingsScreen` with an **App theme** control (4-way segmented selector or selectable sheet/dialog).
* EN / TR string resources (`values/strings.xml`, `values-tr/strings.xml`):
  * `settings_section_appearance`: `Appearance` / `Görünüm`
  * `settings_app_theme`: `App theme` / `Uygulama teması`
  * `app_theme_system`: `System` / `Sistem`
  * `app_theme_paper`: `Paper` / `Paper`
  * `app_theme_night`: `Night` / `Night`
  * `app_theme_amoled`: `AMOLED` / `AMOLED`

### 2.6. Local Backup Compatibility (`BackupJson`)
* Add an optional `appTheme` field (`"SYSTEM" | "PAPER" | "NIGHT" | "AMOLED"`) to the preferences object in `.dinle.json` / `.dinle.zip`.
* **Backward Compatibility:** Older (`v1.3.0`–`v1.5.1`) backups without `appTheme` preserve the user's current preference or default to `SYSTEM`; unrecognized values safely fall back to `SYSTEM`.

### 2.7. Unit Tests
* `AppThemeResolutionTest`: All `SYSTEM/PAPER/NIGHT/AMOLED` × `systemDark (true/false)` combinations and `ReaderTheme.AUTO` mapping.
* `BackupJsonAppThemeTest`: `appTheme` serialization, restore round-trip, and legacy backup compatibility when the field is absent.

---

## 3. Feature 2: IzzyOnDroid / F-Droid Readiness

### 3.1. `app/build.gradle.kts` — `dependenciesInfo` Block
Exclude Google Play's proprietary encrypted dependency block from release APKs by adding the following inside `android { ... }`:

```kotlin
android {
    // ...
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}
```

### 3.2. `PRIVACY.md` (Repository Root)
Save the following as `PRIVACY.md` at the repository root and link it from both `README.md` and `README.tr.md`:

```markdown
# Privacy Policy — Dinle

**Last updated:** December 13, 2026

Dinle (`app.dinle`) is a 100% offline Android EPUB reader and neural text-to-speech audiobook player.

## Zero Network Access
* Dinle does **not** request `INTERNET` or `ACCESS_NETWORK_STATE` permissions.
* The app cannot connect to the internet, transmit data, download files, or contact any server.
* There is no analytics, telemetry, crash reporting, advertising, or account system.

## Local-Only Data & Storage
* All books, reading positions, bookmarks, quotes, pronunciation rules, voice cast assignments, and reading statistics are stored strictly on your device in a local database.
* Dinle does **not** request broad storage permissions (`READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, `MANAGE_EXTERNAL_STORAGE`).
* EPUB files, custom fonts (`.ttf`/`.otf`), offline TTS voice models, and local backups (`.dinle.json` / `.dinle.zip`) are accessed only when you explicitly pick them through Android's Storage Access Framework (SAF).

## Permissions Used
Dinle declares only four runtime/system permissions, each strictly required for offline audio playback:
1. `FOREGROUND_SERVICE` — keeps offline TTS playback running reliably in the background.
2. `FOREGROUND_SERVICE_MEDIA_PLAYBACK` — identifies the background service as media playback on Android 14+.
3. `WAKE_LOCK` — prevents the CPU from sleeping mid-sentence while synthesizing and playing audio; released immediately when paused.
4. `POST_NOTIFICATIONS` — displays the media playback notification and lock-screen controls on Android 13+.

## Contact
Dinle is free and open-source software licensed under GNU GPL v3.0. You can audit the source code or open an issue on GitHub.
```

---

## 4. `fastlane/metadata/android/` Store Metadata

### 4.1. Directory Layout
```text
fastlane/
└── metadata/
    └── android/
        ├── en-US/
        │   ├── title.txt
        │   ├── short_description.txt
        │   ├── full_description.txt
        │   ├── changelogs/
        │   │   └── 9.txt
        │   └── images/
        │       ├── icon.png                 (512×512 PNG — Concept A Speaking Book)
        │       ├── featureGraphic.png       (1024×500 PNG — Paper/Ink/Ember banner)
        │       └── phoneScreenshots/
        │           ├── 1.png                (01-now)
        │           ├── 2.png                (02-library)
        │           ├── 3.png                (04-reader-paper)
        │           ├── 4.png                (05-reader-black)
        │           ├── 5.png                (06-contents)
        │           ├── 6.png                (07-voice-cast)
        │           ├── 7.png                (08-listening)
        │           └── 8.png                (09-quotes)
        └── tr-TR/
            ├── title.txt
            ├── short_description.txt
            ├── full_description.txt
            ├── changelogs/
            │   └── 9.txt
            └── images/
                ├── icon.png
                ├── featureGraphic.png
                └── phoneScreenshots/        (max 8 PNGs)
```

### 4.2. English (`fastlane/metadata/android/en-US/`)

**`title.txt`** *(5 / 30 chars)*
```text
Dinle
```

**`short_description.txt`** *(69 / 80 chars)*
```text
100% offline EPUB reader & neural TTS audiobook player. Zero network.
```

**`full_description.txt`** *(plain text, ~1,450 / 4,000 chars)*
```text
Dinle is a 100% offline Android EPUB reader and neural text-to-speech audiobook player. It has zero network permissions, zero telemetry, and zero cloud dependencies.

Bring your own EPUB files (Dinle does not include preloaded books) and read or listen at your own pace with sentence-level synchronized highlighting.

Key Features:
- 100% Offline Neural TTS: Run Supertonic 3 (high quality) or Piper VITS (battery-friendly Eco mode) locally on your device via sherpa-onnx. No internet required after importing voice models.
- Offline Multi-Voice Cast: Automatically analyzes drama and prose books to assign distinct narrator and character voices with zero engine reloads.
- Comfortable Reading Experience: Switch between horizontal Pages and vertical Scroll modes, choose from 14 bundled fonts or import your own .ttf/.otf fonts, adjust in-reader brightness without system settings permissions, and pick from Paper, Sepia, Night, and AMOLED Black themes.
- Full Library & Journal: Organize books into custom shelves, track reading and listening time, save sentence bookmarks and annotated quotes, and export quotes to .txt or .md.
- Pronunciation Dictionary: Fix how names, abbreviations, and foreign terms are spoken globally or per book, plus contextual Roman numeral normalization.
- Local Backup & Restore: Export and restore your entire library state, quotes, stats, voice casts, and optionally EPUB files as .dinle.json or .dinle.zip.
- Privacy by Design: Zero INTERNET permission, zero broad storage permissions, and GNU GPL v3.0 open-source license.
```

**`changelogs/9.txt`** *(290 / 500 chars)*
```text
- Added App Theme setting (System, Paper, Night, AMOLED Black) with automatic Reader theme sync and proper edge-to-edge status/navigation bar contrast.
- Added app theme persistence to local backups (.dinle.json / .dinle.zip).
- Added F-Droid/IzzyOnDroid metadata, PRIVACY.md, and disabled Play dependenciesInfo block.
```

### 4.3. Turkish (`fastlane/metadata/android/tr-TR/`)

**`title.txt`** *(5 / 30 chars)*
```text
Dinle
```

**`short_description.txt`** *(65 / 80 chars)*
```text
%100 çevrimdışı EPUB okuyucu ve nöral TTS sesli kitap oynatıcısı.
```

**`full_description.txt`** *(plain text, ~1,480 / 4,000 chars)*
```text
Dinle, sıfır ağ izni ve sıfır ek depolama izniyle çalışan %100 çevrimdışı bir Android EPUB okuyucu ve nöral TTS sesli kitap oynatıcısıdır.

Kendi EPUB kitaplarınızı ekleyin (Dinle içinde hazır kitap bulunmaz), cümle bazlı canlı vurgu senkronizasyonuyla ister okuyun ister dinleyin.

Öne Çıkan Özellikler:
- %100 Çevrimdışı Nöral TTS: Supertonic 3 (yüksek kalite) ve Piper VITS (pil dostu Eco) motorlarını sherpa-onnx üzerinden doğrudan cihazınızda çalıştırın.
- Çevrimdışı Çoklu Ses Kadrosu: Tiyatro ve roman kitaplarındaki karakterleri çevrimdışı analiz edip anlatıcı ve karakterlere ayrı sesler atar.
- Rahat Okuma Deneyimi: Yatay Sayfalar ve dikey Kaydırma modları, 14 gömülü font + özel .ttf/.otf font desteği, sistem izni gerektirmeyen parlaklık çubuğu ve Paper, Sepia, Night, AMOLED Siyah temaları.
- Kütüphane ve Günlük: Özel raflar oluşturun, okuma ve dinleme sürelerinizi takip edin, cümle yer imleri ve notlu alıntılar kaydedip .txt/.md olarak dışa aktarın.
- Telaffuz Sözlüğü: İsim, kısaltma ve özel terimlerin okunuşunu genel veya kitaba özel olarak düzeltin; bağlamsal Roma rakamı desteğiyle doğal okuma elde edin.
- Yerel Yedekleme ve Geri Yükleme: Tüm kitaplık durumunu, alıntıları, ses kadrolarını ve isteğe bağlı olarak EPUB dosyalarını .dinle.json veya .dinle.zip olarak yedekleyin.
- Tasarımdan Gelen Gizlilik: Sıfır INTERNET izni, sıfır analitik ve GNU GPL v3.0 özgür yazılım lisansı.
```

**`changelogs/9.txt`** *(296 / 500 chars)*
```text
- Uygulama teması ayarı (Sistem, Paper, Night, AMOLED Siyah) eklendi; okuyucu Otomatik teması ve durum/gezinme çubuğu kontrastı uygulama temasıyla bağlandı.
- Uygulama teması yerel yedeklemelere (.dinle.json / .dinle.zip) eklendi.
- IzzyOnDroid/F-Droid metaverileri, PRIVACY.md ve dependenciesInfo ayarı eklendi.
```

---

## 5. Release & IzzyOnDroid Verification Checklist

1. Merge `docs/readme-v1-5-1` into `main`.
2. Implement `AppTheme`, `dependenciesInfo`, `PRIVACY.md`, and `fastlane/` files on `feat/v1-5-2-theme-and-fdroid`.
3. Run `./gradlew test lintDebug` — 0 errors, 6 baseline warnings unchanged.
4. Build a clean release APK with `versionCode = 9`, `versionName = "1.5.2"`, align to 16 KB (`zipalign -P 16 -f 4`), sign (`apksigner sign`), and verify (`zipalign -c -P 16 4` + `apksigner verify --verbose --print-certs`).
5. **On-Device Verification:**
   * With system in Light mode, select `AppTheme = NIGHT` and `AMOLED` → status bar icons turn light, and `ReaderTheme = AUTO` opens in Night/AMOLED.
   * With system in Dark mode, select `AppTheme = PAPER` → status bar icons turn dark, and `ReaderTheme = AUTO` opens in Paper.
   * Export `.dinle.json` → change theme → restore → previous theme is restored.
6. Tag `v1.5.2`, publish the signed APK + `.sha256` on GitHub Releases, and open the IzzyOnDroid submission issue.