#!/usr/bin/env python3
"""Prosona's release QA in one command. See docs/qa/release-qa.md.

    scripts/release_qa_sweep.py --all                  everything this machine can run
    scripts/release_qa_sweep.py --ui --langs ar,de     screens, search, BiDi and PDFs, two languages
    scripts/release_qa_sweep.py --tts                  the virtual ear
    scripts/release_qa_sweep.py --merge DIR...         one report from the parts of a CI run

Writes release-qa-report.md; exit code 1 when anything failed.
"""

from __future__ import annotations

import argparse
import os
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from scripts.release_qa import corpus, report, static_checks  # noqa: E402
from scripts.release_qa.report import Row  # noqa: E402

BUILD = ROOT / "app/build/release-qa"
PULLED = ROOT / "app/build/outputs/connected_android_test_additional_output"
DEVICE_RESULTS = ROOT / "app/build/outputs/androidTest-results"
UI_SUITES = {"layout", "anchors", "search", "bidi", "bidi-strings", "pdf"}


def gradle(*args: str) -> bool:
    print("./gradlew", *args, flush=True)
    return subprocess.run([ROOT / "gradlew", "-p", ROOT, *args]).returncode == 0


def device_ready() -> bool:
    adb = shutil.which("adb") or str(Path(os.environ.get("ANDROID_HOME", "")) / "platform-tools/adb")
    try:
        listed = subprocess.run([adb, "devices"], capture_output=True, text=True).stdout
    except OSError:
        return False
    return any(line.endswith("\tdevice") for line in listed.splitlines())


def crashes(results: Path) -> str:
    """What Gradle's own test results say about suites that died, as opposed to suites that reported findings."""
    found = []
    for xml in sorted(results.rglob("*.xml")):
        for case in ET.parse(xml).getroot().iter("testcase"):
            text = (case.findtext("failure") or case.findtext("error") or "").strip()
            if text and ".qa." in case.get("classname", "") and " findings in " not in text.partition("\n")[0]:
                found.append(f"{case.get('name')}: " + " ".join(text.split("\n")[:6])[:600])
    return "; ".join(found) or "see the Gradle test report"


def read_suites(directories: list[Path], host: str, finished: bool, out: Path, results: Path) -> list[Row]:
    """A suite that crashed leaves no file, which must never read as a pass."""
    rows, seen = [], set()
    for directory in directories:
        for tsv in sorted(directory.glob("*.tsv")):
            seen.add(tsv.stem)
            for line in tsv.read_text().splitlines():
                _, suite, lang, scale, surface, status, detail, shot = line.split("\t")
                kept = ""
                if shot:
                    (out / "screens").mkdir(parents=True, exist_ok=True)
                    kept = f"screens/{host}-{shot}"
                    shutil.copy(directory / shot, out / kept)
                rows.append(Row(host, suite, lang, f"{surface} {scale}×" if suite == "layout" else surface, status, detail, kept))
    for missing in sorted(UI_SUITES - seen):
        rows.append(Row(host, missing, "all", f"{host} suite “{missing}”", "FAIL", f"did not finish. {crashes(results)}"))
    if not finished and not any(r.status == "FAIL" for r in rows):
        rows.append(Row(host, "gradle", "all", f"{host} run", "FAIL", "Gradle failed without a finding: see its output"))
    return rows


def export(langs: list[str], ui: bool) -> bool:
    """The JVM half: the text of every probe as the app speaks it, and with [ui] the Robolectric suites."""
    for stale in (BUILD, static_checks.MERGED_MANIFESTS):
        shutil.rmtree(stale, ignore_errors=True)
    BUILD.mkdir(parents=True)
    probes = BUILD / "probes.tsv"
    probes.write_text("".join(f"{p.lang}\t{p.id}\t{p.text}\n" for p in corpus.probes()))
    only = [] if ui else ["--tests", "app.dinle.qa.SpeakTextExportTest"]
    return gradle(":app:testDebugUnitTest", *only, "-PreleaseQa", f"-PreleaseQa.probes={probes}", f"-PreleaseQa.langs={','.join(langs)}")


def ui_rows(args: argparse.Namespace, finished: bool, out: Path) -> list[Row]:
    rows = read_suites([BUILD / "robolectric"], "robolectric", finished, out, ROOT / "app/build/test-results/testDebugUnitTest")
    if args.device == "no" or (args.device == "auto" and not device_ready()):
        rows.append(Row("emulator", "device", "all", "Emulator half (AccessibilityChecks, dialogs, the phone's fonts)",
                        "SKIP" if args.device == "no" else "FAIL", "no device: start an emulator, or pass --device no to leave it to CI"))
        return rows
    shutil.rmtree(PULLED, ignore_errors=True)
    shutil.rmtree(DEVICE_RESULTS, ignore_errors=True)
    finished = gradle(":app:connectedDebugAndroidTest", "-PreleaseQa",
                      f"-Pandroid.testInstrumentationRunnerArguments.langs={','.join(args.langs)}")
    return rows + read_suites([p for p in PULLED.rglob("*") if p.is_dir()], "emulator", finished, out, DEVICE_RESULTS)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--all", action="store_true", help="--ui and --tts")
    parser.add_argument("--ui", action="store_true")
    parser.add_argument("--tts", action="store_true")
    parser.add_argument("--langs", default="", help="comma-separated, default: all 22")
    parser.add_argument("--device", choices=("auto", "yes", "no"), default="auto", help="the emulator half of --ui")
    parser.add_argument("--asr", choices=("faster-whisper", "sherpa"), default="faster-whisper",
                        help="sherpa: the same Whisper turbo from GitHub, where Hugging Face is out of reach")
    parser.add_argument("--asr-model", default="large-v3-turbo", help="any faster-whisper model; the limits are set for this one")
    parser.add_argument("--threads", type=int, default=os.cpu_count() or 4)
    parser.add_argument("--out", type=Path, default=ROOT / "build/release-qa")
    parser.add_argument("--merge", type=Path, nargs="+", metavar="DIR", help="join the output directories of several runs")
    args = parser.parse_args()
    known = list(corpus.LANGUAGES)
    args.langs = [x for x in args.langs.split(",") if x] or known
    if unknown := set(args.langs) - set(known):
        parser.error(f"unknown languages: {', '.join(sorted(unknown))}")
    ui, tts = args.ui or args.all, args.tts or args.all
    if not (ui or tts or args.merge):
        parser.error("choose --ui, --tts, --all or --merge")

    out, started = args.out.resolve(), time.monotonic()
    rows: list[Row] = []
    notes: list[str] = []
    if args.merge:
        sources = [d.resolve() for d in args.merge]
        if any(out == d or out in d.parents or d in out.parents for d in sources):
            parser.error("--out must lie apart from the directories to merge")
        parts = []
        for source in sources:
            # Either one run's output, or a directory of them as CI downloads it.
            for run in [source] if (source / "rows.json").is_file() else sorted(p for p in source.glob("*") if p.is_dir()) or [source]:
                if (run / "rows.json").is_file():
                    parts.append(run / "rows.json")
                    rows += report.load(run / "rows.json")
                else:
                    rows.append(Row("merge", "part", "all", f"Run {run.name}", "FAIL", "died before it wrote its results"))
        shutil.rmtree(out, ignore_errors=True)
        for part in parts:
            for kind in ("clips", "screens"):
                if (part.parent / kind).is_dir():
                    shutil.copytree(part.parent / kind, out / kind, dirs_exist_ok=True)
        notes.append(f"Joined from {len(parts)} runs")
    else:
        shutil.rmtree(out, ignore_errors=True)
        out.mkdir(parents=True)
        finished = export(args.langs, ui)
        if ui:
            rows += static_checks.strings(args.langs) + static_checks.offline() + ui_rows(args, finished, out)
            for row in rows:
                if row.status == "FAIL":
                    print(f"FAIL {row.host} {row.lang} {row.what}: {row.detail}")
        if tts:
            exported = BUILD / "speaktext.json"
            if not exported.is_file():
                raise SystemExit("the app's text pipeline did not run: see the Gradle output above")
            from scripts.release_qa.tts import Sweep

            sweep = Sweep(exported, out, args.asr, args.asr_model, args.threads)
            for row in sweep.run(args.langs):
                rows.append(row)
                if row.status == "FAIL":
                    print(f"FAIL {row.lang} {row.suite} {row.what}: {row.detail}", flush=True)
            notes.append(f"Speech judged by {sweep.recognizer}")
        notes.append(f"{len(args.langs)} languages in {(time.monotonic() - started) / 60:.0f} min")
    out.mkdir(parents=True, exist_ok=True)
    report.save(rows, out / "rows.json")
    clean = report.write(rows, out, notes) and bool(rows)
    print(f"{'PASS' if clean else 'FAIL'}: {out / 'release-qa-report.md'}")
    return 0 if clean else 1


if __name__ == "__main__":
    sys.exit(main())
