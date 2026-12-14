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
   - Otherwise create a detached worktree:
     `git -C ~/dinle fetch origin && git -C ~/dinle worktree add --detach "$WORKTREE_DIR" "$TARGET_REF"`
3. **Read-Only Code Policy:** Never edit source, test, or config files to make a test pass.
4. **Comparison Baseline:** Always diff against `origin/main` (`origin/main...HEAD`), never local `main`.
5. **Non-Interactive Environment:** Before running Gradle in `WORKTREE_DIR`, export:

    export JAVA_HOME="/usr/lib/jvm/java-21-openjdk-amd64"
    export ANDROID_HOME="$HOME/Android/Sdk"
    export ANDROID_SDK_ROOT="$ANDROID_HOME"
    export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/build-tools/36.1.0:$PATH"

6. **Sequential Gradle Lock:** Run only one Gradle process at a time. Never run parallel builds.
7. **Android Device Safety:** NEVER install or run tests on a physical phone. Only execute `connectedDebugAndroidTest` if `adb devices` lists an authorized `emulator-*` serial; otherwise mark `SKIPPED (No Android emulator running)`.

## Execution Steps
1. **Run Mechanical Gate:** Execute `scripts/qa-gate.sh` (with any `OPTIONAL_LOCKS`) inside `WORKTREE_DIR` and capture exact exit codes and test counts.
   - If the target branch predates `scripts/qa-gate.sh`, run `~/dinle/scripts/qa-gate.sh` while `cd "$WORKTREE_DIR"`.
2. **Adversarial Diff Audit (`git diff origin/main...HEAD`):** Focus strictly on real bugs, data-loss risks, migration/backup regressions, OOM/infinite-loop risks, and invariant violations (no style nitpicks):
   - Backup and offset compatibility (`v1` backups merged or rehydrated onto newer books).
   - Edge cases in modified parsers, TTS normalization, or playback synchronization.
   - Verify no new permissions, dependencies, or F-Droid regressions (`v1.6.1` tag untouched).
3. **Cleanliness Check:** Confirm `git status --short` is clean in both `~/dinle` and `WORKTREE_DIR`.
4. **Write Report:** Save a concise, evidence-based **English** report to `~/Desktop/prosona-qa-report.md` using this exact structure:
   1. **OVERALL VERDICT:** `MERGE READY` | `MERGE WITH MINOR FOLLOW-UPS` | `BLOCKED — FIX REQUIRED` (with a 2-sentence executive summary; never classify an untested feature as `PASS`).
   2. **INVARIANTS & TEST MATRIX:** Markdown table with `PASS` / `FAIL` / `SKIPPED` status, exact exit codes, and exact test/lint counts.
   3. **CONFIRMED DEFECTS vs. SUSPECTED RISKS:** Separate these two categories strictly. For each item include exact file path, line number, concrete reproduction scenario, and severity (`Blocker` / `Medium` / `Low`).
   4. **3 MANUAL PHONE CHECKS:** Short checklist for physical device verification.
   5. **READY-TO-USE FIX PROMPT (Only if Blocker/Medium defects exist):** A self-contained, copy-paste-ready surgical prompt for the coder agent fixing ONLY verified issues while preserving all Prosona invariants.
