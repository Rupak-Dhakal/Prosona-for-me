#!/usr/bin/env python3
"""Regenerate the store images in fastlane/metadata/android/ (v1.5.2 spec §4): the 512 x 512 icon, the 1024 x 500
feature graphic (EN and TR) and the eight phone screenshots.

* icon.png: the launcher icon itself (app/src/main/res/drawable/ic_launcher_{background,foreground}.xml), cropped to
  the 72 dp a launcher shows of the 108 dp adaptive canvas. Full-bleed and opaque: stores apply their own mask.
* featureGraphic.png: the README banner's Paper/Ink/Ember design (scripts/readme_svgs) laid out for 1024 x 500.
* phoneScreenshots/1..8.png: the real v1.5.1 captures in docs/screenshots/raw/, alpha dropped (screencap's alpha is
  always opaque), pixels untouched. 03-journal is left out: its calendar is nearly empty and its quotes are 09's.
  tr-TR gets no screenshots of its own: every capture shows the English UI, and fastlane/F-Droid fall back to en-US.

SVGs are drawn with the app's bundled fonts (Literata, Source Sans 3), not the README's system font stacks, so every
machine renders the same pixels. Rasterizing needs Node with Playwright's Chromium (render.cjs); Pillow handles the
screenshots and the final check. From the repository root:

    python3 scripts/store_assets/build.py
"""
from __future__ import annotations

import subprocess
import sys
import tempfile
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts" / "readme_svgs"))

from banners import BANNER_COPY, page_card, waveform  # noqa: E402
from svgkit import ICON_BARS, ICON_PAGES, LIGHT, SERIF, esc, icon, rect, svg, text  # noqa: E402

META = ROOT / "fastlane" / "metadata" / "android"
RAW = ROOT / "docs" / "screenshots" / "raw"
FONTS = ROOT / "app" / "src" / "main" / "res" / "font"

ICON_SIZE = 512
FEATURE_W, FEATURE_H = 1024, 500

# Store order (spec §4.1): strongest first. 03-journal is the one left out (see the module docstring).
SCREENSHOTS = [
    "01-now", "02-library", "04-reader-paper", "05-reader-black",
    "06-contents", "07-voice-cast", "08-listening", "09-quotes",
]

# The README SVGs name system font stacks; CSS beats presentation attributes, so the page maps them to bundled fonts.
PAGE = """<!DOCTYPE html>
<html><head><meta charset="utf-8"><style>
@font-face {{ font-family: 'ProsonaSerif'; font-weight: 400; src: url('{fonts}/literata_regular.ttf'); }}
@font-face {{ font-family: 'ProsonaSerif'; font-weight: 600; src: url('{fonts}/literata_semibold.ttf'); }}
@font-face {{ font-family: 'ProsonaSans'; font-weight: 200 900; src: url('{fonts}/source_sans_3_variable.ttf'); }}
html, body {{ margin: 0; padding: 0; background: transparent; }}
svg {{ display: block; }}
svg text {{ font-family: 'ProsonaSans' !important; }}
svg text[font-family^="Literata"] {{ font-family: 'ProsonaSerif' !important; }}
</style></head><body>{svg}</body></html>
"""


def launcher_icon_svg() -> str:
    """The adaptive icon as a launcher draws it: Ember background, Speaking Book foreground, the central 72 dp."""
    body = [
        '<rect x="0" y="0" width="108" height="108" fill="#9A3F24"/>',
        f'<g fill="{LIGHT["icon_fg"]}"><path d="{ICON_PAGES}"/><path d="{ICON_BARS}"/></g>',
    ]
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{ICON_SIZE}" height="{ICON_SIZE}" viewBox="18 18 72 72">'
            + "".join(body) + "</svg>")


def feature_graphic_svg(lang: str) -> str:
    """The README banner (light: Paper, Ink, Ember) recomposed for 1024 x 500, full-bleed, nothing near the edges."""
    c = BANNER_COPY[lang]
    t = LIGHT
    W, H = FEATURE_W, FEATURE_H
    body = [rect(0, 0, W, H, 0, t["bg"])]
    body.append(icon(80, 104, 140))
    body.append(text(244, 124, esc(c["eyebrow"]), 12.5, t["ember_t"], weight="700", spacing=1.8))
    body.append(text(236, 222, esc(c["title"]), 104, t["ink"], family=SERIF, weight="600", spacing=-1.5))
    body.append(text(244, 262, esc(c["subtitle"]), 20, t["ink2"]))
    # page_card draws at the README banner's coordinates (x 904..1160, y 62..258); move it into this frame.
    body.append('<g transform="translate(-176 42)">')
    body += page_card(t)
    body.append("</g>")
    body += waveform(80, W - 80, 352, t)
    a, b, z = (esc(s) for s in c["tagline"])
    dot = f'<tspan fill="{t["ember_t"]}" font-weight="700">  ·  </tspan>'
    body.append(text(W / 2, 428, f'{a}{dot}{b}{dot}<tspan fill="{t["ember_t"]}" font-weight="600">{z}</tspan>', 21,
                     t["ink"], anchor="middle", extra='xml:space="preserve"'))
    return svg(W, H, c["title"], c["desc"], body)


def render(svg_text: str, out: Path, width: int, height: int, work: Path) -> None:
    page = work / (out.stem + f"-{out.parent.parent.name}.html")
    page.write_text(PAGE.format(fonts=FONTS.as_uri(), svg=svg_text), encoding="utf-8")
    out.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(["node", str(Path(__file__).with_name("render.cjs")), str(page), str(out), str(width), str(height)],
                   check=True)
    # Opaque RGB: no stray alpha channel, smaller files.
    Image.open(out).convert("RGB").save(out, optimize=True)


def copy_screenshot(src: Path, out: Path) -> None:
    im = Image.open(src)
    if im.mode == "RGBA" and im.getextrema()[3] != (255, 255):
        raise SystemExit(f"{src}: has transparent pixels; a screencap should be opaque")
    out.parent.mkdir(parents=True, exist_ok=True)
    im.convert("RGB").save(out, optimize=True)


def check(expected: dict[Path, tuple[int, int]]) -> int:
    bad = 0
    for path, size in expected.items():
        with Image.open(path) as im:
            ok = im.format == "PNG" and im.size == size
            print(f"{'OK  ' if ok else 'FAIL'} {path.relative_to(ROOT)}  {im.format} {im.size[0]}x{im.size[1]} {im.mode}  "
                  f"{path.stat().st_size // 1024} KiB  (expected {size[0]}x{size[1]})")
            bad += 0 if ok else 1
    return bad


def main() -> int:
    expected: dict[Path, tuple[int, int]] = {}
    with tempfile.TemporaryDirectory() as tmp:
        work = Path(tmp)
        for locale, lang in (("en-US", "en"), ("tr-TR", "tr")):
            images = META / locale / "images"
            render(launcher_icon_svg(), images / "icon.png", ICON_SIZE, ICON_SIZE, work)
            expected[images / "icon.png"] = (ICON_SIZE, ICON_SIZE)
            render(feature_graphic_svg(lang), images / "featureGraphic.png", FEATURE_W, FEATURE_H, work)
            expected[images / "featureGraphic.png"] = (FEATURE_W, FEATURE_H)
    shots = META / "en-US" / "images" / "phoneScreenshots"
    for i, name in enumerate(SCREENSHOTS, start=1):
        src = RAW / f"{name}.png"
        copy_screenshot(src, shots / f"{i}.png")
        with Image.open(src) as im:
            expected[shots / f"{i}.png"] = im.size
    bad = check(expected)
    print(f"{len(expected)} images, {bad} wrong")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
