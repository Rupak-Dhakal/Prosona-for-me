#!/usr/bin/env python3
"""
Prosona supply-chain gate: every vendored binary in app/libs/ must be documented, 1:1, with its SHA-256 in
app/src/main/assets/licenses.md, the notice the app shows its users.

licenses.md records each vendored binary as its download URL, then the digest in parentheses: the URL's last path
segment is the file name, and "(SHA-256 " is followed by 64 lowercase hex digits and ")". For example:

    AAR: https://example.org/releases/v1.0/foo-1.0.aar (SHA-256 9f86d081...0f00a08)   [digest shortened here]

The check fails (exit 1) when
  * a binary in app/libs/ has no entry in licenses.md (undocumented provenance);
  * a binary's SHA-256 differs from the recorded digest (swapped or corrupted file);
  * licenses.md names a binary that app/libs/ does not hold (stale notice);
  * a "(SHA-256 ...)" mention in licenses.md does not parse, or one name carries two digests (parser drift);
  * app/libs/ holds binaries but nothing was parsed from licenses.md (parser drift).

Usage: scripts/verify-vendored-aars.py [--libs-dir app/libs] [--licenses app/src/main/assets/licenses.md]
Exit code 0 when every binary verifies, 1 on any mismatch, 2 when an input is missing.
Standard library only, so it runs on any CI runner without a setup step.
"""

from __future__ import annotations

import argparse
import hashlib
import os
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BINARY_SUFFIXES = (".aar", ".jar", ".so")

# The file name is the last path segment of the download URL, directly followed by the parenthesised digest.
ENTRY = re.compile(r"([^/\s()]+\.(?:aar|jar|so))\s+\(SHA-256\s+([0-9a-f]{64})\)")
# Any parenthesised digest mention at all; each must be matched by ENTRY, or the format drifted.
MENTION = re.compile(r"\(SHA-256\b")


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for block in iter(lambda: handle.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def annotate(message: str) -> None:
    # Surfaces the failure on the workflow run page as well as in the log.
    if os.environ.get("GITHUB_ACTIONS") == "true":
        print(f"::error title=Vendored binary provenance::{message}")


def parse_licenses(text: str, label: str) -> tuple[dict[str, str], list[str]]:
    documented: dict[str, str] = {}
    problems: list[str] = []
    for number, line in enumerate(text.splitlines(), start=1):
        entries = ENTRY.findall(line)
        if len(MENTION.findall(line)) != len(entries):
            problems.append(f"{label} line {number}: a '(SHA-256 ...)' mention does not match "
                            f"'NAME.aar|.jar|.so (SHA-256 HEX64)' with lowercase hex")
        for name, digest in entries:
            if name in documented and documented[name] != digest:
                problems.append(f"{label} line {number}: {name} is recorded with two different digests")
            documented[name] = digest
    return documented, problems


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0].strip())
    parser.add_argument("--libs-dir", type=Path, default=ROOT / "app" / "libs")
    parser.add_argument("--licenses", type=Path, default=ROOT / "app" / "src" / "main" / "assets" / "licenses.md")
    args = parser.parse_args()

    if not args.licenses.is_file():
        print(f"[FAIL] licenses file not found: {args.licenses}", file=sys.stderr)
        annotate(f"licenses file not found: {args.licenses}")
        return 2

    documented, problems = parse_licenses(args.licenses.read_text(encoding="utf-8"), args.licenses.name)
    on_disk: dict[str, Path] = {}
    if args.libs_dir.is_dir():
        for path in sorted(args.libs_dir.rglob("*")):
            if path.is_file() and path.name.endswith(BINARY_SUFFIXES):
                if path.name in on_disk:
                    problems.append(f"two binaries named {path.name} in {args.libs_dir}")
                on_disk[path.name] = path

    print(f"Vendored binaries in {args.libs_dir}: {len(on_disk)}; documented in {args.licenses.name}: {len(documented)}")
    if on_disk and not documented:
        problems.append(f"{len(on_disk)} binaries on disk but no 'NAME (SHA-256 HEX64)' entry parsed "
                        f"from {args.licenses.name}; did its format change?")

    rows: list[tuple[str, str, str]] = []
    for name in sorted(set(on_disk) | set(documented)):
        expected = documented.get(name)
        path = on_disk.get(name)
        if path is None:
            rows.append(("FAIL", name, "stale: documented in licenses.md but missing from app/libs/"))
            problems.append(f"{name} is documented in licenses.md but not present in {args.libs_dir}")
            continue
        actual = sha256(path)
        if expected is None:
            rows.append(("FAIL", name, f"{actual[:16]}…  undocumented: no licenses.md entry"))
            problems.append(f"{name} (SHA-256 {actual}) has no entry in licenses.md")
        elif actual != expected:
            rows.append(("FAIL", name, f"{actual[:16]}…  expected {expected[:16]}…"))
            problems.append(f"{name}: SHA-256 {actual} does not match licenses.md ({expected})")
        else:
            rows.append(("PASS", name, f"{actual[:16]}…"))

    width = max([len(name) for _, name, _ in rows] + [4])
    print(f"{'STATUS':<8}{'FILE':<{width + 2}}SHA-256")
    for status, name, detail in rows:
        print(f"[{status}]  {name:<{width + 2}}{detail}")

    if problems:
        print(f"\n{len(problems)} problem(s):", file=sys.stderr)
        for problem in problems:
            print(f"  - {problem}", file=sys.stderr)
            annotate(problem)
        return 1
    if not rows:
        print("No vendored binaries and no documented entries: nothing to verify.")
    else:
        print(f"\nAll {len(rows)} vendored binaries match licenses.md.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
