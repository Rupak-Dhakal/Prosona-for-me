"""The report a person reads: one matrix, then only what failed."""

from __future__ import annotations

import json
from collections import defaultdict
from dataclasses import asdict, dataclass
from pathlib import Path

# Report columns, in order, with the suite names that feed them.
COLUMNS: dict[str, tuple[str, ...]] = {
    "Layout + a11y": ("layout",),
    "Anchors": ("anchors",),
    "Search": ("search",),
    "BiDi": ("bidi", "bidi-strings"),
    "PDF": ("pdf",),
    "Strings": ("strings",),
    "Audio (DSP)": ("dsp",),
    "Voices 0–9": ("voices",),
    "ASR": ("asr",),
}


MARKS = {"PASS": "✅", "FAIL": "❌", "SKIP": "⏭️ not run:"}


@dataclass(frozen=True)
class Row:
    host: str
    suite: str
    lang: str
    what: str
    status: str
    detail: str = ""
    file: str = ""


def save(rows: list[Row], path: Path) -> None:
    path.write_text(json.dumps([asdict(r) for r in rows], ensure_ascii=False, indent=0))


def load(path: Path) -> list[Row]:
    return [Row(**r) for r in json.loads(path.read_text())]


def _cell(rows: list[Row]) -> str:
    if not rows:
        return "–"
    failed = len({(r.host, r.what) for r in rows if r.status == "FAIL"})
    if failed:
        return f"❌ {failed}"
    return "✅" if any(r.status == "PASS" for r in rows) else "skip"


def _clean(text: str) -> str:
    return text.replace("|", "\\|").replace("\n", " ")


def write(rows: list[Row], out: Path, notes: list[str]) -> bool:
    """Writes release-qa-report.md to [out]; true when nothing failed."""
    failed = [r for r in rows if r.status == "FAIL"]
    checks = {(r.host, r.suite, r.lang, r.what): 0 for r in rows if r.status != "SKIP"}
    skipped = sorted({(r.host, r.lang, r.what, r.detail) for r in rows if r.status == "SKIP"})
    broken = {(r.host, r.suite, r.lang, r.what) for r in failed}
    lines = [
        "# Prosona release QA", "",
        f"**{'FAIL' if failed else 'PASS'}**: {len(checks) - len(broken)} of {len(checks)} checks clean, {len(broken)} to look at, {len(skipped)} not run.", "",
        *(f"- {n}" for n in notes), "",
    ]
    general = [r for r in rows if r.lang == "all"]
    if general:
        lines += ["## Whole app", "", *(f"- {MARKS[r.status]} {r.what}: {_clean(r.detail)}" for r in general), ""]
    by = defaultdict(list)
    for r in rows:
        if r.lang != "all":
            by[r.lang, next((c for c, s in COLUMNS.items() if r.suite in s), "")].append(r)
    columns = [c for c in COLUMNS if any(k[1] == c for k in by)]
    if columns:
        lines += ["## Matrix", "", "| | " + " | ".join(columns) + " |", "|---" * (len(columns) + 1) + "|"]
        for lang in sorted({k[0] for k in by}):
            lines.append(f"| **{lang}** | " + " | ".join(_cell(by[lang, c]) for c in columns) + " |")
        lines.append("")
    # The same fault in several languages or states is one thing to look at.
    groups: dict[tuple[str, str], list[Row]] = defaultdict(list)
    for r in failed:
        if r.lang != "all":
            groups[r.suite, r.lang].append(r)
    if groups:
        lines += ["## Failures", ""]
        for (suite, lang), found in sorted(groups.items()):
            lines += [f"### {lang} · {suite}", ""]
            merged: dict[tuple[str, str], list[str]] = defaultdict(list)
            for r in found:
                merged[r.what, r.detail].append(f"[{r.host}]({r.file.replace(' ', '%20')})" if r.file else r.host)
            lines += [f"- {what}: {_clean(detail)} ({', '.join(dict.fromkeys(links))})" for (what, detail), links in merged.items()] + [""]
    if skipped:
        lines += ["## Not run", "", *(f"- {lang} · {what} ({host}): {_clean(why)}" for host, lang, what, why in skipped), ""]
    out.mkdir(parents=True, exist_ok=True)
    # A first take that failed and was then outvoted leaves a recording nobody has to hear.
    wanted = {r.file for r in failed}
    for file in [*out.glob("clips/*.wav"), *out.glob("screens/*.png")]:
        if str(file.relative_to(out)) not in wanted:
            file.unlink()
    (out / "release-qa-report.md").write_text("\n".join(lines))
    return not failed
