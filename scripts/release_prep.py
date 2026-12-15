#!/usr/bin/env python3
"""
Prosona one-click release helper, used by .github/workflows/release.yml (stdlib only, never touches the network except
an optional `git fetch` of origin/main in `notes`).

  prepare  Bump app/build.gradle.kts to --version (strictly above the current versionName; versionCode + 1), write the
           en-US/tr-TR fastlane changelogs for the new versionCode (<= 500 characters each) and, when absent,
           docs/releases/<tag>.md. Notes come from, per locale and in order:
             1. docs/releases/<tag>.md already in the tree,
             2. the --notes-en / --notes-tr inputs (tr-TR falls back to --notes-en),
             3. the git commits since the previous v* tag (noise and internal-only commit types left out).
           An existing changelog file for the new versionCode is kept as it is.
  notes    Assemble the GitHub Release title and body: docs/releases/<tag>.md (from the tree, else origin/main), else
           the fastlane changelogs; then the "#### Privacy & Build Verification" footer for the signed APK.

Inputs come as options or, as the workflow passes them, through the environment (VERSION_NAME, THEME, NOTES_EN,
NOTES_TR, RELEASE_TAG, VERSION_CODE, APK_*), so nothing user-typed is ever spliced into a shell command.
Run the tests with: python3 scripts/test_release_prep.py
"""

from __future__ import annotations

import argparse
import html
import os
import re
import secrets
import subprocess
import sys
from dataclasses import dataclass, field
from pathlib import Path

GRADLE_FILE = Path("app/build.gradle.kts")
DOCS_DIR = Path("docs/releases")
LOCALES = ("en-US", "tr-TR")
# Google Play and F-Droid cap a changelog at 500 characters; the file's trailing newline counts too.
CHANGELOG_MAX_CHARS = 500
SEMVER = re.compile(r"^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$")
VERSION_CODE_LINE = re.compile(r"^(?P<lead>[ \t]*versionCode[ \t]*=[ \t]*)(?P<value>[0-9]+)(?P<tail>.*)$", re.M)
VERSION_NAME_LINE = re.compile(r'^(?P<lead>[ \t]*versionName[ \t]*=[ \t]*")(?P<value>[^"]+)(?P<tail>".*)$', re.M)
TEMPLATE_PLACEHOLDERS = re.compile(r"vX\.Y\.Z|<Short Theme>|<Feature Area>|<Highlight>|<Özellik Alanı>|<Öne Çıkan>")

# Commit types that never reach users: left out of the generated notes (the compare link still lists them).
INTERNAL_TYPES = {"build", "chore", "ci", "docs", "refactor", "release", "style", "test", "tests", "wip"}
TYPE_GROUPS = (("feat", "New"), ("fix", "Fixed"), ("perf", "Faster"))
KNOWN_TYPES = INTERNAL_TYPES | {kind for kind, _ in TYPE_GROUPS} | {"revert"}
CONVENTIONAL = re.compile(r"^(?P<type>[A-Za-z]+)(?:\([^)]*\))?!?:\s*(?P<desc>.+)$")
NOISE = re.compile(
    r"^(Merge\b|Revert\b|(fixup|squash|amend)!|Initial commit$|Add files via upload$|(Update|Create|Delete|Rename) \S+$)",
    re.I,
)
PR_SUFFIX = re.compile(r"\s*\(#[0-9]+\)$")

MORE = {"en-US": " And more.", "tr-TR": " Ve daha fazlası."}
AUTO_LEAD = {"en-US": "", "tr-TR": "Bu sürümdeki değişiklikler: "}
MAINTENANCE = {
    "en-US": "Maintenance release: build, packaging and internal improvements, with no change to how the app works.",
    "tr-TR": "Bakım sürümü: derleme, paketleme ve iç iyileştirmeler; uygulamanın çalışma biçimi değişmedi.",
}


class ReleaseError(Exception):
    """A condition the maintainer has to fix; printed as a GitHub ::error:: annotation."""


# ---------------------------------------------------------------------------------------------------------- text utils


def plain(text: str) -> str:
    """Markdown inline text to plain text on one line."""
    text = re.sub(r"\[([^\]]+)\]\([^)]*\)", r"\1", text)
    text = text.replace("**", "").replace("__", "").replace("`", "")
    return re.sub(r"\s+", " ", text).strip()


def sentence(text: str) -> str:
    text = plain(text).rstrip()
    if not text:
        return ""
    text = text[0].upper() + text[1:]
    return text if text[-1] in ".!?…" else text + "."


def truncate_words(text: str, limit: int) -> str:
    """Cut text to at most `limit` characters at a word boundary, ending in an ellipsis."""
    if len(text) <= limit:
        return text
    cut = text[: limit - 1]
    if " " in cut:
        cut = cut[: cut.rindex(" ")]
    return cut.rstrip(" ,;:.-—") + "…"


def fit(units: list[str], limit: int, more: str, lead: str = "") -> str:
    """Join sentence units after `lead`, dropping whole units from the end (and saying so) until it fits `limit`."""
    units = [u for u in (x.strip() for x in units) if u]
    full = lead + " ".join(units)
    if len(full) <= limit:
        return full
    for keep in range(len(units) - 1, 0, -1):
        candidate = lead + " ".join(units[:keep]) + more
        if len(candidate) <= limit:
            return candidate
    return truncate_words(lead + units[0], limit) if units else truncate_words(lead, limit)


def changelog_text(units: list[str], locale: str, lead: str = "") -> str:
    text = fit(units, CHANGELOG_MAX_CHARS - 1, MORE[locale], lead)
    if not text.strip():
        raise ReleaseError(f"The generated {locale} changelog is empty.")
    return text


def input_units(text: str) -> list[str]:
    """Changelog sentences from a notes input: one per line, list and heading markers removed."""
    units = []
    for line in text.split("\n"):
        line = re.sub(r"^\s*(?:#{1,6}\s+|[*+-]\s+|[0-9]+[.)]\s+)", "", line)
        if plain(line):
            units.append(sentence(line))
    return units


def unescape_input(value: str) -> str:
    """workflow_dispatch text boxes are single-line: accept a literal \\n as a line break."""
    return value.replace("\r", "").replace("\\n", "\n").strip()


def emit_block(label: str, text: str) -> None:
    """Print untrusted text to the log; on Actions, with workflow commands switched off so it cannot issue any."""
    print(f"--- {label} ---")
    if os.environ.get("GITHUB_ACTIONS") == "true":
        token = secrets.token_hex(16)
        print(f"::stop-commands::{token}")
        print(text.rstrip("\n"))
        print(f"::{token}::")
    else:
        print(text.rstrip("\n"))


def set_outputs(**values: str) -> None:
    for key, value in values.items():
        if "\n" in value:
            raise ValueError(f"output {key} must be one line")
        print(f"{key}={value}")
    target = os.environ.get("GITHUB_OUTPUT")
    if target:
        with open(target, "a", encoding="utf-8") as fh:
            for key, value in values.items():
                fh.write(f"{key}={value}\n")


# ---------------------------------------------------------------------------------------------------------- git


def git(*args: str, check: bool = True) -> str:
    result = subprocess.run(["git", *args], capture_output=True, text=True)
    if check and result.returncode != 0:
        raise ReleaseError(f"git {' '.join(args)} failed: {result.stderr.strip()}")
    return result.stdout if result.returncode == 0 else ""


def previous_tag() -> str:
    """Nearest v* tag reachable from HEAD (empty when there is none)."""
    return git("describe", "--tags", "--abbrev=0", "--match", "v[0-9]*", "HEAD", check=False).strip()


@dataclass
class Commits:
    groups: dict[str, list[str]] = field(default_factory=dict)  # heading -> descriptions, in commit order

    @property
    def items(self) -> list[str]:
        return [d for descs in self.groups.values() for d in descs]


def user_facing_commits(since: str) -> Commits:
    """Subjects of non-merge commits since `since`, minus noise and internal-only types, grouped for the notes."""
    span = f"{since}..HEAD" if since else "HEAD"
    log = git("log", "--reverse", "--no-merges", "--format=%s", span)
    found: dict[str, list[str]] = {heading: [] for _, heading in TYPE_GROUPS}
    found["Other"] = []
    seen: set[str] = set()
    for subject in (s.strip() for s in log.splitlines()):
        if not subject or NOISE.match(subject):
            continue
        match = CONVENTIONAL.match(subject)
        if match and match.group("type").lower() in KNOWN_TYPES:
            kind = match.group("type").lower()
            if kind in INTERNAL_TYPES or kind == "revert":
                continue
            heading = dict(TYPE_GROUPS).get(kind, "Other")
            desc = match.group("desc")
        else:
            heading, desc = "Other", subject
        desc = desc.strip().rstrip(".")
        if not desc:
            continue
        desc = desc[0].upper() + desc[1:]
        key = PR_SUFFIX.sub("", desc).lower()
        if key in seen:
            continue
        seen.add(key)
        found[heading].append(desc)
    return Commits({heading: descs for heading, descs in found.items() if descs})


# ---------------------------------------------------------------------------------------------------------- release doc


def strip_comments(lines: list[str]) -> list[str]:
    """Drop every line from one holding <!-- to one holding --> (the workflow's original awk rule)."""
    kept, inside = [], False
    for line in lines:
        if "<!--" in line:
            inside = True
        if not inside:
            kept.append(line)
        if "-->" in line:
            inside = False
    return kept


@dataclass
class ReleaseDoc:
    title: str
    body: str  # everything but the title line and HTML comments, leading blank lines removed; ends with "\n"


def parse_doc(text: str, tag: str, label: str) -> ReleaseDoc:
    lines = text.replace("\r", "").split("\n")
    if lines and lines[-1] == "":
        lines.pop()
    title_index = next((i for i, line in enumerate(lines) if line.startswith("# ")), None)
    if title_index is None:
        raise ReleaseError(f"{label} has no '# ' title line.")
    title = lines[title_index][2:].lstrip(" ").rstrip()
    if title != tag and not title.startswith(tag + " "):
        raise ReleaseError(f"The title in {label} must start with {tag}.")
    body_lines = strip_comments(lines[:title_index] + lines[title_index + 1 :])
    while body_lines and not body_lines[0].strip():
        body_lines.pop(0)
    body = "".join(line + "\n" for line in body_lines)
    if not body.strip():
        raise ReleaseError(f"{label} has a title but no release notes.")
    if TEMPLATE_PLACEHOLDERS.search(title + "\n" + body):
        raise ReleaseError(f"{label} still holds _TEMPLATE.md placeholders.")
    return ReleaseDoc(title, body)


def doc_sections(body: str) -> dict[str, list[str]]:
    """Split a release doc body into its EN ("What's New") and TR ("Yenilikleri") sections."""
    sections: dict[str, list[str]] = {"en-US": [], "tr-TR": []}
    current = "en-US"
    for line in body.split("\n"):
        if line.startswith("### "):
            current = "tr-TR" if "yenilikleri" in line.lower() else "en-US"
            continue
        if line.strip() in ("---", "***", "___"):
            continue
        sections[current].append(line)
    return sections


@dataclass
class Area:
    name: str
    items: list[str] = field(default_factory=list)
    labelled: bool = True  # every item is a bold highlight label (joined with commas, not semicolons)


def summarize_section(lines: list[str]) -> list[str]:
    """One sentence per '#### ' area listing its highlight labels ('Area: A, B, C.'), else the bullets themselves."""
    areas: list[Area] = []
    name = ""
    for raw in lines:
        line = raw.strip()
        if not line or line.startswith("**Full changelog:**"):
            continue
        heading = re.match(r"^#{1,6}\s+(.*)$", line)
        if heading:
            name = plain(heading.group(1)).rstrip(":")
            continue
        if not areas or areas[-1].name != name:
            areas.append(Area(name))
        area = areas[-1]
        bullet = re.match(r"^(?:[*+-]|[0-9]+[.)])\s+(.*)$", line)
        text = bullet.group(1) if bullet else line
        label = re.match(r"^\*\*(.+?)\*\*\s*:?", text)
        if label and bullet:
            area.items.append(plain(label.group(1)).rstrip(":"))
        else:
            area.items.append(re.split(r"(?<=[.!?])\s+", plain(text), maxsplit=1)[0].rstrip("."))
            area.labelled = False
    units = []
    for area in areas:
        joined = (", " if area.labelled else "; ").join(i for i in area.items if i)
        if joined:
            units.append(sentence(f"{area.name}: {joined}" if area.name else joined))
    return units


def find_doc(tag: str, allow_origin_main: bool) -> tuple[str, str] | None:
    """(text, label) of docs/releases/<tag>.md from the tree, else from a refreshed origin/main."""
    path = DOCS_DIR / f"{tag}.md"
    if path.is_file():
        return path.read_text(encoding="utf-8"), f"{path} at {tag}"
    if not allow_origin_main:
        return None
    # The checkout holds full history, so a plain fetch refreshes origin/main; --depth=1 would make it shallow.
    fetched = subprocess.run(
        ["git", "fetch", "--no-tags", "--quiet", "origin", "+refs/heads/main:refs/remotes/origin/main"],
        capture_output=True,
    ).returncode == 0
    if fetched and subprocess.run(["git", "cat-file", "-e", f"origin/main:{path}"], capture_output=True).returncode == 0:
        return git("show", f"origin/main:{path}"), f"{path} on origin/main"
    return None


# ---------------------------------------------------------------------------------------------------------- prepare


def parse_semver(value: str, what: str) -> tuple[int, int, int]:
    match = SEMVER.match(value)
    if not match:
        raise ReleaseError(f"{what} '{value}' is not MAJOR.MINOR.PATCH (e.g. 1.7.0).")
    return int(match.group(1)), int(match.group(2)), int(match.group(3))


def normalize_version(raw: str) -> str:
    value = raw.strip()
    if value[:1] in ("v", "V"):
        value = value[1:]
    parse_semver(value, "Version")
    return value


def read_versions(gradle: str) -> tuple[int, str]:
    codes = VERSION_CODE_LINE.findall(gradle)
    names = VERSION_NAME_LINE.findall(gradle)
    if len(codes) != 1 or len(names) != 1:
        raise ReleaseError(f"Expected exactly one versionCode and one versionName in {GRADLE_FILE}.")
    return int(codes[0][1]), names[0][1]


def bump_gradle(gradle: str, code: int, name: str) -> str:
    gradle = VERSION_CODE_LINE.sub(lambda m: f"{m['lead']}{code}{m['tail']}", gradle, count=1)
    return VERSION_NAME_LINE.sub(lambda m: f"{m['lead']}{name}{m['tail']}", gradle, count=1)


def changelog_path(locale: str, code: int) -> Path:
    return Path("fastlane/metadata/android") / locale / "changelogs" / f"{code}.txt"


def check_changelog(path: Path) -> None:
    try:
        text = path.read_text(encoding="utf-8")
    except UnicodeDecodeError as exc:
        raise ReleaseError(f"{path} is not UTF-8.") from exc
    if not text.strip():
        raise ReleaseError(f"{path} is empty.")
    if len(text) > CHANGELOG_MAX_CHARS:
        raise ReleaseError(f"{path} has {len(text)} characters; the store limit is {CHANGELOG_MAX_CHARS}.")


def notes_section(heading: str, text: str) -> str:
    return f"### {heading}\n\n{text.strip()}\n"


def compare_link(prev: str, tag: str) -> str:
    server, repo = os.environ.get("GITHUB_SERVER_URL", ""), os.environ.get("GITHUB_REPOSITORY", "")
    if not (prev and server and repo):
        return ""
    return f"**Full changelog:** {server}/{repo}/compare/{prev}...{tag}\n"


def prepare(version: str, theme: str, notes_en: str, notes_tr: str) -> dict[str, str]:
    version = normalize_version(version)
    tag = f"v{version}"
    gradle = GRADLE_FILE.read_text(encoding="utf-8")
    code, current = read_versions(gradle)
    if parse_semver(current, f"Current versionName in {GRADLE_FILE}") >= parse_semver(version, "Version"):
        raise ReleaseError(f"{tag} must be above the current versionName {current} in {GRADLE_FILE}.")
    next_code = code + 1
    theme = " ".join(theme.split())
    notes_en, notes_tr = unescape_input(notes_en), unescape_input(notes_tr)

    doc_path = DOCS_DIR / f"{tag}.md"
    prev = previous_tag()
    commits: Commits | None = None

    def auto_commits() -> Commits:
        nonlocal commits
        if commits is None:
            commits = user_facing_commits(prev)
        return commits

    # Per-locale changelog units and where they came from.
    sources: dict[str, str] = {}
    units: dict[str, list[str]] = {}
    leads: dict[str, str] = {"en-US": "", "tr-TR": ""}
    if doc_path.is_file():
        doc = parse_doc(doc_path.read_text(encoding="utf-8"), tag, str(doc_path))
        sections = doc_sections(doc.body)
        en_units = summarize_section(sections["en-US"])
        tr_units = summarize_section(sections["tr-TR"]) or en_units
        units = {"en-US": en_units, "tr-TR": tr_units}
        sources = {locale: str(doc_path) for locale in LOCALES}
        if not en_units:
            raise ReleaseError(f"{doc_path} has no English notes to build the changelog from.")
    else:
        for locale, given in (("en-US", notes_en), ("tr-TR", notes_tr or notes_en)):
            if given:
                units[locale] = input_units(given)
                sources[locale] = "notes_tr input" if locale == "tr-TR" and notes_tr else "notes_en input"
            else:
                items = auto_commits().items
                units[locale] = [sentence(PR_SUFFIX.sub("", d)) for d in items] or [MAINTENANCE[locale]]
                leads[locale] = AUTO_LEAD[locale] if items else ""
                sources[locale] = f"commits since {prev or 'the first commit'}"

    # Work everything out and validate it before the first write.
    changelogs: dict[Path, str] = {}
    for locale in LOCALES:
        path = changelog_path(locale, next_code)
        if path.exists():
            check_changelog(path)
            print(f"Keeping the existing {path}")
            continue
        changelogs[path] = changelog_text(units[locale], locale, leads[locale])

    doc_text = ""
    if not doc_path.is_file():
        title = f"# {tag} — Prosona" + (f": {theme}" if theme else "")
        parts = [title + "\n"]
        if notes_en:
            parts.append(notes_section(f"What's New in {tag}", notes_en))
        else:
            found = auto_commits()
            if found.items:
                lines = []
                for heading, descs in found.groups.items():
                    lines.append(f"#### {heading}\n")
                    lines.extend(f"* {html.escape(desc, quote=False)}" for desc in descs)
                    lines.append("")
                text = "\n".join(lines)
            else:
                text = MAINTENANCE["en-US"]
            link = compare_link(prev, tag)
            parts.append(notes_section(f"What's New in {tag}", text + ("\n\n" + link if link else "")))
        if notes_tr:
            parts.append("---\n")
            parts.append(notes_section(f"{tag} Yenilikleri", notes_tr))
        doc_text = "\n".join(parts)
        parse_doc(doc_text, tag, str(doc_path))  # the notes step must be able to read what we write

    for path, text in changelogs.items():
        locale = path.parts[-3]
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text + "\n", encoding="utf-8")
        check_changelog(path)
        emit_block(f"{path} ({len(text) + 1} characters, from {sources[locale]})", text)
    if doc_text:
        doc_path.parent.mkdir(parents=True, exist_ok=True)
        doc_path.write_text(doc_text, encoding="utf-8")
        emit_block(f"{doc_path} (created)", doc_text)
    doc_created = bool(doc_text)

    GRADLE_FILE.write_text(bump_gradle(gradle, next_code, version), encoding="utf-8")
    if read_versions(GRADLE_FILE.read_text(encoding="utf-8")) != (next_code, version):
        raise ReleaseError(f"Could not bump {GRADLE_FILE}.")
    print(f"{GRADLE_FILE}: versionCode {code} -> {next_code}, versionName {current} -> {version}")
    outputs = {
        "version_name": version,
        "release_tag": tag,
        "previous_version_name": current,
        "previous_version_code": str(code),
        "next_version_code": str(next_code),
        "previous_tag": prev,
        "doc_created": "true" if doc_created else "false",
    }
    set_outputs(**outputs)
    return outputs


# ---------------------------------------------------------------------------------------------------------- notes


FOOTER = (
    "\n---\n\n#### Privacy & Build Verification\n"
    "* **F-Droid Ready:** Pure-Java `PdfBox-Android` (Apache-2.0), zero additional native `.so` libraries, zero "
    "`INTERNET` or broad storage permissions, and 16 KB page alignment verified.\n"
    "* **APK:** `{apk}` ({abi}, Android {min_android}+, 16 KB aligned)\n"
    "* **SHA-256:** `{sha}` (also attached as `{apk}.sha256`; check with `sha256sum -c {apk}.sha256`)\n"
    "* **Signing:** GitHub and F-Droid builds are signed with different keys, so neither installs as an update over "
    "the other. To switch, export a `.prosona.json` or `.prosona.zip` backup, uninstall, install the other build and "
    "import the backup.\n"
    "* **İmza:** GitHub ve F-Droid sürümleri farklı anahtarlarla imzalanır; biri diğerinin üzerine güncelleme olarak "
    "kurulamaz. Geçiş için `.prosona.json` ya da `.prosona.zip` yedeğini dışa aktarın, uygulamayı kaldırın, diğer "
    "sürümü kurun ve yedeği içe aktarın.\n"
)


def notes(tag: str, version_code: str, theme: str, apk: dict[str, str], out_dir: Path, allow_origin_main: bool) -> str:
    theme = " ".join(theme.split())
    found = find_doc(tag, allow_origin_main)
    if found:
        text, label = found
        print(f"Release notes: {label}")
        doc = parse_doc(text, tag, label)
        title, body = doc.title, doc.body
    else:
        en, tr = changelog_path("en-US", int(version_code)), changelog_path("tr-TR", int(version_code))
        if not en.is_file():
            raise ReleaseError(f"Neither {DOCS_DIR / (tag + '.md')} nor {en} exists.")
        print(f"::warning::No {DOCS_DIR / (tag + '.md')} on the tag or origin/main; using the fastlane changelogs.")
        title = f"{tag} — Prosona"
        body = f"### What's New in {tag}\n\n" + en.read_text(encoding="utf-8")
        if tr.is_file():
            body += f"\n---\n\n### {tag} Yenilikleri\n\n" + tr.read_text(encoding="utf-8")
    if theme:
        title = f"{tag} — Prosona: {theme}"
    for key in ("APK_NAME", "APK_ABI_LABEL", "APK_MIN_ANDROID", "APK_SHA256"):
        if not apk.get(key):
            raise ReleaseError(f"{key} is not set: the APK step must run first.")
    footer = FOOTER.format(
        apk=apk["APK_NAME"], abi=apk["APK_ABI_LABEL"], min_android=apk["APK_MIN_ANDROID"], sha=apk["APK_SHA256"]
    )
    release_notes = body + footer
    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / "release-title.txt").write_text(title, encoding="utf-8")
    (out_dir / "release-notes.md").write_text(release_notes, encoding="utf-8")
    emit_block("Title", title)
    emit_block("Body", release_notes)
    return title


# ---------------------------------------------------------------------------------------------------------- main


def main(argv: list[str] | None = None) -> int:
    env = os.environ.get
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="command", required=True)
    p = sub.add_parser("prepare", help="bump the version and write changelogs and release notes")
    p.add_argument("--version", default=env("VERSION_NAME", ""))
    p.add_argument("--theme", default=env("THEME", ""))
    p.add_argument("--notes-en", default=env("NOTES_EN", ""))
    p.add_argument("--notes-tr", default=env("NOTES_TR", ""))
    n = sub.add_parser("notes", help="write release-title.txt and release-notes.md for gh release create")
    n.add_argument("--tag", default=env("RELEASE_TAG", ""))
    n.add_argument("--version-code", default=env("VERSION_CODE", ""))
    n.add_argument("--theme", default=env("THEME", ""))
    n.add_argument("--out-dir", default=env("RUNNER_TEMP", "."))
    n.add_argument("--no-origin-main", action="store_true", help="do not fetch origin/main for a missing doc")
    args = parser.parse_args(argv)
    try:
        if args.command == "prepare":
            prepare(args.version, args.theme, args.notes_en, args.notes_tr)
        else:
            if not args.tag or not args.version_code.isdigit():
                raise ReleaseError("notes needs --tag and a numeric --version-code.")
            apk = {k: env(k, "") for k in ("APK_NAME", "APK_ABI_LABEL", "APK_MIN_ANDROID", "APK_SHA256")}
            notes(args.tag, args.version_code, args.theme, apk, Path(args.out_dir), not args.no_origin_main)
    except ReleaseError as exc:
        print(f"::error::{exc}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
