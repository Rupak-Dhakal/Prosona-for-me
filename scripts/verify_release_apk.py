#!/usr/bin/env python3
"""
Prosona release gate: after R8 and resource shrinking, every bundled font and the Media3 notification icon must still be
in the APK with their real content.

Resource shrinking may rename files (res/a1.ttf) and replaces unused files with tiny placeholders, so the check goes
through the resource table (`aapt2 dump resources`), not through file paths:

  * every res/font/<name>.(ttf|otf) of the source tree is a `font/<name>` resource whose APK file has exactly the
    source file's byte size (aapt2 copies fonts byte-for-byte) and the same SHA-256;
  * `drawable/media3_notification_small_icon` resolves (alias included) to a compiled vector that still has path data.

Usage: scripts/verify_release_apk.py <app-release.apk> [--aapt2 PATH] [--res app/src/main/res]
Exit code 0 when everything is present, 1 otherwise.
"""

from __future__ import annotations

import argparse
import hashlib
import os
import re
import subprocess
import sys
import zipfile
from pathlib import Path

ICON = "media3_notification_small_icon"


def default_aapt2() -> str:
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "/opt/android-sdk"
    tools = sorted((Path(sdk) / "build-tools").glob("*/aapt2"))
    return str(tools[-1]) if tools else "aapt2"


def dump_resources(aapt2: str, apk: Path) -> str:
    return subprocess.run([aapt2, "dump", "resources", str(apk)], check=True, capture_output=True, text=True).stdout


def parse_table(dump: str) -> tuple[dict[str, str], dict[str, str], dict[str, str]]:
    """Returns (name -> file path, name -> referenced id, id -> name) for every resource with a value line."""
    files: dict[str, str] = {}
    refs: dict[str, str] = {}
    ids: dict[str, str] = {}
    current: str | None = None
    for line in dump.splitlines():
        m = re.match(r"\s*resource (0x[0-9a-f]+) (\S+)", line)
        if m:
            current = m.group(2)
            ids[m.group(1)] = current
            continue
        if current is None:
            continue
        f = re.search(r"\(file\) (\S+)", line)
        if f and current not in files:
            files[current] = f.group(1)
        # aapt2 prints a reference by name ("@drawable/ic_stat_dinle") or, when unnamed, by id ("@0x7f040001").
        r = re.search(r"\(\) @(\S+)", line)
        if r and current not in refs and current not in files:
            refs[current] = r.group(1)
    return files, refs, ids


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--aapt2", default=default_aapt2())
    parser.add_argument("--res", type=Path, default=Path(__file__).resolve().parent.parent / "app/src/main/res")
    args = parser.parse_args()

    files, refs, ids = parse_table(dump_resources(args.aapt2, args.apk))
    failures: list[str] = []
    with zipfile.ZipFile(args.apk) as apk:
        fonts = sorted(p for p in (args.res / "font").iterdir() if p.suffix in (".ttf", ".otf"))
        print(f"{'resource':<44} {'source':>9} {'apk':>9}  apk path")
        for src in fonts:
            name = f"font/{src.stem}"
            path = files.get(name)
            if path is None:
                failures.append(f"{name}: missing from the resource table")
                print(f"{name:<44} {src.stat().st_size:>9} {'-':>9}  MISSING")
                continue
            data = apk.read(path)
            ok = len(data) == src.stat().st_size and sha256(data) == sha256(src.read_bytes())
            if not ok:
                failures.append(f"{name}: {path} is {len(data)} bytes, source is {src.stat().st_size} (or content differs)")
            print(f"{name:<44} {src.stat().st_size:>9} {len(data):>9}  {path}{'' if ok else '  MISMATCH'}")

        # The icon is an alias (values/drawables.xml) to a vector: follow references to a file.
        name = f"drawable/{ICON}"
        seen: set[str] = set()
        while name not in files and name in refs and name not in seen:
            seen.add(name)
            ref = refs[name]
            name = ids.get(ref, "") if ref.startswith("0x") else ref
        path = files.get(name)
        if path is None:
            failures.append(f"drawable/{ICON}: does not resolve to a file")
            print(f"drawable/{ICON:<35} MISSING")
        else:
            tree = subprocess.run(
                [args.aapt2, "dump", "xmltree", "--file", path, str(args.apk)], capture_output=True, text=True
            ).stdout
            size = apk.getinfo(path).file_size
            ok = "pathData" in tree and "vector" in tree
            if not ok:
                failures.append(f"drawable/{ICON}: {path} ({size} bytes) has no vector path data (shrunk placeholder?)")
            print(f"drawable/{ICON} -> {name} {size} bytes {path}{'' if ok else '  PLACEHOLDER'}")

    if failures:
        print("\nFAILED:")
        for f in failures:
            print(f"  - {f}")
        return 1
    print(f"\nOK: {len(fonts)} fonts byte-identical, notification icon intact.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
