#!/usr/bin/env bash
set -euo pipefail

# Prosona Unified QA Gate — runs identically in local shell, GitHub Actions CI, and Antigravity QA.
# Usage:
#   scripts/qa-gate.sh [--no-daemon] [--skip-gradle] [--base origin/main] [--lock-file PATH]... [--lock-room VER]

GRADLE_FLAGS=()
SKIP_GRADLE=0
BASE_REF="origin/main"
LOCK_FILES=()
LOCK_ROOM=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --no-daemon) GRADLE_FLAGS+=("--no-daemon"); shift ;;
    --skip-gradle) SKIP_GRADLE=1; shift ;;
    --base) BASE_REF="$2"; shift 2 ;;
    --lock-file) LOCK_FILES+=("$2"); shift 2 ;;
    --lock-room) LOCK_ROOM="$2"; shift 2 ;;
    *) echo "Unknown flag: $1" >&2; exit 2 ;;
  esac
done

ROOT="$(git rev-parse --show-toplevel)"
cd "$ROOT"

FAIL=0
pass() { printf '[PASS] %s\n' "$1"; }
fail() { printf '[FAIL] %b\n' "$1" >&2; FAIL=1; }

echo "=== 1. PERMANENT PROSONA INVARIANTS ==="

# 1.1 Package ID, Kotlin namespace, dependenciesInfo
if grep -qE 'applicationId\s*=\s*"app\.prosona"' app/build.gradle.kts \
   && grep -qE 'namespace\s*=\s*"app\.dinle"' app/build.gradle.kts \
   && grep -q 'dependenciesInfo' app/build.gradle.kts; then
  pass "Identity locked (app.prosona / namespace app.dinle / dependenciesInfo present)"
else
  fail "Identity or dependenciesInfo check failed in app/build.gradle.kts"
fi

# 1.2 Offline-only manifest (XML-aware: allows tools:node="remove", forbids active network permissions)
if python3 - << 'PY'
import sys, xml.etree.ElementTree as ET
NS_ANDROID = "{http://schemas.android.com/apk/res/android}"
NS_TOOLS = "{http://schemas.android.com/tools}"
FORBIDDEN = {"android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE"}
root = ET.parse("app/src/main/AndroidManifest.xml").getroot()
bad = []
for el in root.findall("uses-permission"):
    name = el.attrib.get(NS_ANDROID + "name", "")
    node = el.attrib.get(NS_TOOLS + "node", "")
    if name in FORBIDDEN and node != "remove":
        bad.append(name)
if bad:
    print("Active forbidden permissions:", ", ".join(bad), file=sys.stderr)
    sys.exit(1)
PY
then
  pass "Manifest is offline-only (no active INTERNET or ACCESS_NETWORK_STATE)"
else
  fail "Forbidden network permission found in AndroidManifest.xml"
fi

# 1.3 :core module purity (zero android.* or com.tom_roush.*)
CORE_BAD="$(grep -rnE '^\s*import\s+(android\.|com\.tom_roush\.)' core/src/ || true)"
if [[ -z "$CORE_BAD" ]]; then
  pass ":core is pure Kotlin/JVM (zero android.* or PdfBox imports)"
else
  fail ":core contains forbidden imports:\n$CORE_BAD"
fi

# 1.4 PdfBox-Android isolated to PdfBoxDocumentReader.kt (+ PDFBoxResourceLoader init in DinleApp.kt)
PDFBOX_BAD="$(grep -rnl 'com\.tom_roush' app/src/main/ | grep -vE 'app/src/main/java/app/dinle/(importer/PdfBoxDocumentReader|DinleApp)\.kt$' || true)"
DINLEAPP_BAD="$(grep -n 'com\.tom_roush' app/src/main/java/app/dinle/DinleApp.kt 2>/dev/null | grep -v 'PDFBoxResourceLoader' || true)"
if [[ -z "$PDFBOX_BAD" && -z "$DINLEAPP_BAD" ]]; then
  pass "PdfBox-Android isolated to PdfBoxDocumentReader.kt (+ PDFBoxResourceLoader in DinleApp.kt)"
else
  fail "PdfBox-Android leaked outside allowed files:\n${PDFBOX_BAD}${DINLEAPP_BAD:+\nDinleApp.kt: $DINLEAPP_BAD}"
fi

# 1.5 No loose native .so files tracked in git
LOOSE_SO="$(git ls-files '*.so' '*.so.*' || true)"
if [[ -z "$LOOSE_SO" ]]; then
  pass "Zero loose .so binaries tracked in git"
else
  fail "Tracked .so binaries found:\n$LOOSE_SO"
fi

# 1.6 Optional branch-specific locks
if [[ -n "$LOCK_ROOM" ]]; then
  if grep -qE "version\s*=\s*${LOCK_ROOM}\b" app/src/main/java/app/dinle/data/db/DinleDatabase.kt; then
    pass "Room schema version locked at v${LOCK_ROOM}"
  else
    fail "Room schema version is NOT v${LOCK_ROOM}"
  fi
fi

if [[ ${#LOCK_FILES[@]} -gt 0 ]]; then
  if git rev-parse --verify "$BASE_REF" >/dev/null 2>&1; then
    for lf in "${LOCK_FILES[@]}"; do
      if [[ -z "$(git diff "${BASE_REF}...HEAD" -- "$lf")" ]]; then
        pass "Locked file untouched vs ${BASE_REF}: ${lf}"
      else
        fail "Locked file modified vs ${BASE_REF}: ${lf}"
      fi
    done
  else
    fail "Cannot verify --lock-file: base ref '${BASE_REF}' not found"
  fi
fi

if [[ "$FAIL" -ne 0 ]]; then
  echo "Invariant gate FAILED." >&2
  exit 1
fi

if [[ "$SKIP_GRADLE" -eq 1 ]]; then
  echo "=== GRADLE SKIPPED (--skip-gradle) ==="
  exit 0
fi

echo "=== 2. GRADLE TESTS & LINT ==="
LOG_FILE="/tmp/prosona-qa-gradle-$$.log"
set +e
./gradlew "${GRADLE_FLAGS[@]}" :core:test :app:testDebugUnitTest :app:lintDebug 2>&1 | tee "$LOG_FILE"
RC=${PIPESTATUS[0]}
set -e

if [[ "$RC" -ne 0 ]]; then
  if grep -qiE 'kspCaches|KspAATask|Snapshot|FileNotFoundException.*ksp' "$LOG_FILE"; then
    echo "=== CONFIRMED TRANSIENT KSP CACHE ERROR: preserving log & retrying ONCE ==="
    cp "$LOG_FILE" /tmp/prosona-qa-ksp-first-failure.log
    rm -rf app/build/kspCaches
    ./gradlew "${GRADLE_FLAGS[@]}" -Pksp.incremental=false :core:test :app:testDebugUnitTest :app:lintDebug
  else
    echo "Gradle failed (non-KSP). Log preserved at $LOG_FILE" >&2
    exit "$RC"
  fi
fi

echo "=== 3. JUNIT TEST SUMMARY ==="
python3 - << 'PY'
import glob, xml.etree.ElementTree as ET
for module in ("core", "app"):
    tests = failures = skipped = 0
    for f in glob.glob(f"{module}/build/test-results/**/*.xml", recursive=True):
        r = ET.parse(f).getroot()
        tests += int(r.get("tests", 0))
        skipped += int(r.get("skipped", 0))
        failures += int(r.get("failures", 0)) + int(r.get("errors", 0))
    print(f":{module}  tests={tests} failures={failures} skipped={skipped}")
PY

echo "=== QA GATE PASSED ==="
