# Prosona Autonomous QA Protocol (Antigravity Single Agent)

Use this protocol with **Single Agent — Gemini 4 Neon High** (escalate to **Neon Extra** for complex PDF layout, Room, or backup-migration audits).

## Inputs
- `TARGET_REF`: Remote branch to audit (e.g., `origin/claude/jolly-cannon-8cg6k0`)
- `WORKTREE_DIR`: Isolated worktree path (default: `~/dinle-qa-worktree`)
- `OPTIONAL_LOCKS`: Any branch-specific locks (e.g., `--lock-file app/src/main/java/app/dinle/ui/reader/ReaderScreen.kt --lock-room 5`)

## Hard Safety & Isolation Rules
1. **Original Repo Untouched:** Never switch branches, reset, stash, edit, or run Gradle inside `~/dinle`. Only run read-only `git fetch origin` and `git worktree add` there.
2. **Isolated Worktree:**
   - If `WORKTREE_DIR` already exists, do NOT delete or overwrite it; verify its commit and cleanliness. If dirty or mismatched, stop and report `BLOCKED`.
   - Otherwise create detached worktree:
     `git -C ~/dinle fetch origin && git -C ~/dinle worktree add --detach "$WORKTREE_DIR" "$TARGET_REF"`
3. **Read-Only Code Policy:** Never edit source/test/config files to make a test pass.
4. **Comparison Baseline:** Always diff against `origin/main` (`origin/main...HEAD`), never local `main`.
5. **Non-Interactive Environment:** Before running Gradle in `WORKTREE_DIR`, export:

    export JAVA_HOME="/usr/lib/jvm/java-21-openjdk-amd64"
    export ANDROID_HOME="$HOME/Android/Sdk"
    export ANDROID_SDK_ROOT="$ANDROID_HOME"
    export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/build-tools/36.1.0:$PATH"

6. **Sequential Gradle Lock:** Run only one Gradle process at a time. Never run parallel builds.
7. **Android Device Safety:** NEVER install or run tests on a physical phone. Only execute `connectedDebugAndroidTest` if `adb devices` lists an authorized `emulator-*` serial; otherwise mark `SKIPPED (No Android emulator running)`.

## Execution Steps
1. **Run Mechanical Gate:** Execute `scripts/qa-gate.sh` (with any `OPTIONAL_LOCKS`) inside `WORKTREE_DIR` and capture exact exit code and test counts.
   - If the target branch predates `scripts/qa-gate.sh`, run the copy from `~/dinle/scripts/qa-gate.sh` while `cd "$WORKTREE_DIR"`.
2. **Adversarial Diff Audit (`git diff origin/main...HEAD`):** Focus only on real bugs, data-loss risks, migration/backup regressions, OOM/infinite-loop risks, and invariant violations (no style nitpicks):
   - Backup & offset compatibility (`v1` backups merged/rehydrated onto newer books).
   - Edge cases in modified parsers, TTS normalization, or playback synchronization.
   - Verify no new permissions, dependencies, or F-Droid regressions (`v1.6.1` tag untouched).
3. **Cleanliness Check:** Confirm `git status --short` is clean in both `~/dinle` and `WORKTREE_DIR`.
4. **Write Report:** Save a concise **Turkish** report to `~/Desktop/prosona-qa-report.md` with:
   1. **GENEL KARAR:** `MERGE READY` | `MERGE WITH MINOR FOLLOW-UPS` | `BLOCKED — FIX REQUIRED`
   2. **SABİTLER & TEST MATRİSİ:** PASS / FAIL / SKIPPED table with exit codes and exact test/lint counts.
   3. **DOĞRULANMIŞ HATALAR vs. ŞÜPHELİ RİSKLER:** Separate strictly; include file path, line number, concrete scenario, and severity (`Bloker` / `Orta` / `Düşük`).
   4. **CİHAZDA MANUEL BAKILACAK 3 ŞEY:** Short checklist for physical phone verification.
   5. **HAZIR DÜZELTME PROMPTU (Only if Bloker/Orta defects exist):** Copy-paste-ready surgical prompt for the coder agent preserving all Prosona invariants.
