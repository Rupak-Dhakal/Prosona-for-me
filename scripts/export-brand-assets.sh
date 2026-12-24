#!/usr/bin/env bash
set -euo pipefail

# Exports the Google Play icon (512 x 512) and feature graphic (1024 x 500) of one concept in design/brand-preview.html.
# That page holds the only copy of the artwork: edit it there, then run this again.

usage() {
  cat <<'TXT'
Usage: scripts/export-brand-assets.sh <concept-a|concept-b|concept-c> [options]

  --feature 1|2|2-tr   feature graphic layout: 1 title page, 2 halftone (default, the chosen one), 2-tr halftone in Turkish
  --out DIR            output folder (default: design/export/<concept>)
  --renderer NAME      rsvg-convert, resvg, inkscape or playwright (default: the first one installed)

Writes play-icon-512.png and feature-graphic-1024x500.png, each with the SVG it was drawn from.
TXT
}
die() { printf 'error: %b\n' "$1" >&2; exit "${2:-1}"; }

CONCEPT="" FEATURE=2 OUT="" RENDERER=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    -h|--help) usage; exit 0 ;;
    --feature|--out|--renderer)
      [[ $# -ge 2 ]] || die "$1 needs a value" 2
      case "$1" in --feature) FEATURE="$2" ;; --out) OUT="$2" ;; --renderer) RENDERER="$2" ;; esac
      shift 2 ;;
    -*) usage >&2; die "unknown option: $1" 2 ;;
    *) [[ -z "$CONCEPT" ]] || die "one concept at a time" 2; CONCEPT="$1"; shift ;;
  esac
done
[[ -n "$CONCEPT" ]] || { usage >&2; exit 2; }

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PAGE="$ROOT/design/brand-preview.html"
OUT="${OUT:-$ROOT/design/export/$CONCEPT}"

# --- Tools -----------------------------------------------------------------------------------------------------------
command -v python3 >/dev/null || die "python3 is required:\n  sudo apt install python3    (macOS: brew install python)"
python3 -c 'import PIL' 2>/dev/null || die "Pillow is required:\n  python3 -m pip install Pillow"

has_renderer() {
  case "$1" in
    rsvg-convert|resvg|inkscape) command -v "$1" >/dev/null ;;
    playwright) command -v node >/dev/null && node -e "require('playwright')" 2>/dev/null ;;
    *) die "unknown renderer: $1" 2 ;;
  esac
}
if [[ -n "$RENDERER" ]]; then
  has_renderer "$RENDERER" || die "$RENDERER is not installed"
else
  for r in rsvg-convert resvg inkscape playwright; do
    if has_renderer "$r"; then RENDERER="$r"; break; fi
  done
fi
[[ -n "$RENDERER" ]] || die "no SVG renderer found. Install any one of these:
  sudo apt install librsvg2-bin                                   (Debian, Ubuntu)
  brew install librsvg                                            (macOS)
  cargo install resvg
  npm install playwright && npx playwright install chromium"

# --- Two standalone SVGs out of the page -------------------------------------------------------------------------------
mkdir -p "$OUT"
python3 - "$PAGE" "$CONCEPT" "$FEATURE" "$OUT" <<'PY'
import json, re, sys
import xml.etree.ElementTree as ET
from pathlib import Path

page, concept, feature, out = Path(sys.argv[1]).read_text(encoding="utf-8"), sys.argv[2], sys.argv[3], Path(sys.argv[4])
SVG = "{http://www.w3.org/2000/svg}"
ET.register_namespace("", SVG[1:-1])

tokens = json.loads(re.search(r'<script type="application/json" id="tokens">(.*?)</script>', page, re.S)[1])
if concept not in tokens:
    sys.exit(f"error: unknown concept {concept!r}; the page has {', '.join(tokens)}")
masters = ET.fromstring(re.search(r'<svg id="masters".*?</defs>\s*</svg>', page, re.S)[0])
groups = {g.get("id"): g for g in masters.iter(SVG + "g") if g.get("id")}
if f"feature-{feature}" not in groups:
    sys.exit(f"error: no feature graphic {feature!r}; choose 1, 2 or 2-tr")


def standalone(width, height, box, body):
    mark = "".join(ET.tostring(child, encoding="unicode") for child in groups[concept])
    body = re.sub(r'<use [^>]*href="#mark"[^>]*/>', lambda _: f"<g>{mark}</g>", body)
    # Plain hex values: only browsers understand CSS variables.
    body = re.sub(r"var\(--([a-z-]+)\)", lambda m: tokens[concept][m[1]], body)
    body = body.replace(f' xmlns="{SVG[1:-1]}"', "")
    if "var(" in body or "href=" in body:
        sys.exit("error: the artwork refers to something this script does not resolve")
    return (f'<svg xmlns="{SVG[1:-1]}" width="{width}" height="{height}" viewBox="{box}">\n'
            f"<title>Prosona: EPUB &amp; TTS Reader</title>\n{body}\n</svg>\n")


ground = '<path style="fill:var(--ground)" d="M0,0 H108 V108 H0 Z"/>'
# Google Play masks the icon itself, so it gets the square 72 dp a launcher shows of the 108 dp canvas.
(out / "play-icon-512.svg").write_text(standalone(512, 512, "18 18 72 72", ground + '<use href="#mark"/>'), encoding="utf-8")
layout = "".join(ET.tostring(child, encoding="unicode") for child in groups[f"feature-{feature}"])
(out / "feature-graphic-1024x500.svg").write_text(standalone(1024, 500, "0 0 1024 500", layout), encoding="utf-8")
PY

# --- PNGs --------------------------------------------------------------------------------------------------------------
render() { # svg png width height
  case "$RENDERER" in
    rsvg-convert) rsvg-convert -w "$3" -h "$4" -o "$2" "$1" ;;
    resvg) resvg -w "$3" -h "$4" "$1" "$2" ;;
    inkscape) inkscape "$1" --export-type=png --export-filename="$2" -w "$3" -h "$4" >/dev/null 2>&1 ;;
    playwright)
      node - "$@" <<'JS'
const { chromium } = require('playwright');
const { readFileSync } = require('fs');
(async () => {
  const [, , svg, png, width, height] = process.argv;
  const browser = await chromium.launch();
  try {
    const page = await browser.newPage({ viewport: { width: +width, height: +height }, deviceScaleFactor: 1 });
    await page.setContent('<style>body{margin:0}svg{display:block}</style>' + readFileSync(svg, 'utf8'));
    await page.screenshot({ path: png });
  } finally {
    await browser.close();
  }
})().catch(e => { console.error(e); process.exit(1); });
JS
      ;;
  esac
}
render "$OUT/play-icon-512.svg" "$OUT/play-icon-512.png" 512 512
render "$OUT/feature-graphic-1024x500.svg" "$OUT/feature-graphic-1024x500.png" 1024 500

# Play Console wants a 32-bit icon and a feature graphic without an alpha channel; both must be opaque.
python3 - "$OUT" <<'PY'
import sys
from pathlib import Path
from PIL import Image

for name, size, mode in (("play-icon-512.png", (512, 512), "RGBA"), ("feature-graphic-1024x500.png", (1024, 500), "RGB")):
    path = Path(sys.argv[1]) / name
    with Image.open(path) as im:
        im = im.convert("RGBA")
    if im.size != size:
        sys.exit(f"error: {name} came out {im.size[0]} x {im.size[1]}, not {size[0]} x {size[1]}")
    if im.getchannel("A").getextrema() != (255, 255):
        sys.exit(f"error: {name} has transparent pixels")
    im.convert(mode).save(path, optimize=True)
    print(f"{path}  {size[0]} x {size[1]}  {path.stat().st_size // 1024} KiB")
PY
echo "Rendered with $RENDERER."
