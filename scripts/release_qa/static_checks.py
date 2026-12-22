"""Checks that need neither a screen nor a voice: translated strings, and no way out to the network."""

from __future__ import annotations

import unicodedata
import xml.etree.ElementTree as ET
from collections import defaultdict
from pathlib import Path

from .models import ROOT
from .report import Row

RES = ROOT / "app/src/main/res"
MERGED_MANIFESTS = ROOT / "app/build/intermediates/merged_manifests"
_ANDROID = "{http://schemas.android.com/apk/res/android}"
_NETWORK = ("INTERNET", "ACCESS_NETWORK_STATE", "ACCESS_WIFI_STATE", "CHANGE_NETWORK_STATE")
# Labels a reader has to tell apart on one screen: two that differ in English must differ in every language.
_DISTINCT = {
    "ListenBar": ["engine_quality", "engine_eco"],
    "Reader modes": ["reader_mode_listen", "reader_mode_sync", "reader_mode_read"],
    "Tabs": ["tab_now", "tab_library", "tab_journal"],
}


def _strings(folder: Path) -> dict[str, str]:
    root = ET.parse(folder / "strings.xml").getroot()
    return {e.attrib["name"]: "".join(e.itertext()).strip() for e in root.findall("string")}


def repeated_phrase(text: str) -> str | None:
    """Two or more words said twice in a row: a translator's paste gone wrong. One word may be doubled on purpose."""
    # Vowel signs are marks, not \w: without them a Hindi word would fall apart.
    words = "".join(c if unicodedata.category(c)[0] in "LMN" else " " for c in text).split()
    for size in range(2, len(words) // 2 + 1):
        for i in range(len(words) - 2 * size + 1):
            phrase = words[i : i + size]
            if phrase == words[i + size : i + 2 * size] and not any(w.isdigit() for w in phrase):
                return " ".join(phrase)
    return None


def strings(langs: list[str]) -> list[Row]:
    base = _strings(RES / "values")
    rows = []
    for lang in langs:
        folder = RES / ("values" if lang == "en" else f"values-{'in' if lang == 'id' else lang}")
        own = _strings(folder)
        found = []
        for name, text in own.items():
            phrase = repeated_phrase(text)
            if phrase and not repeated_phrase(base.get(name, "")):
                found.append((name, f"says “{phrase}” twice: “{text}”"))
        for screen, names in _DISTINCT.items():
            same = defaultdict(list)
            for name in names:
                same[own.get(name, base.get(name, name)).casefold()].append(name)
            found += [(screen, f"{', '.join(n)} are all “{text}”") for text, n in same.items() if len(n) > 1]
        rows += [Row("static", "strings", lang, what, "FAIL", detail) for what, detail in found]
        if not found:
            rows.append(Row("static", "strings", lang, "strings.xml", "PASS"))
    return rows


def offline() -> list[Row]:
    """The merged manifests of the app that was just built: a test library must not bring a permission along."""
    found, seen = [], 0
    for manifest in MERGED_MANIFESTS.glob("debug/**/AndroidManifest.xml"):
        seen += 1
        for permission in ET.parse(manifest).getroot().iter("uses-permission"):
            name = permission.attrib.get(_ANDROID + "name", "")
            if name.rsplit(".", 1)[-1] in _NETWORK:
                found.append(f"{name} in {manifest.relative_to(ROOT)}")
    if not seen:
        return [Row("static", "offline", "all", "No network permission", "FAIL", "no merged debug manifest: the app was not built")]
    return [Row("static", "offline", "all", "No network permission", "FAIL" if found else "PASS", "; ".join(found) or "debug build; qa-gate.sh and the release workflow check the release")]
