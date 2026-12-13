#!/usr/bin/env python3
"""Frame Prosona's README screenshots in a phone frame with a soft Paper/Ink shadow.

The gallery is a fixed manifest of nine v1.5.1 screens, laid out 3 x 3 in the README (run with --list to print it
with the adb command for each). For every screen the script looks for a capture in the raw folder, named after the
screen (for example raw/04-reader-paper.png; .png, .jpg, .jpeg and .webp are read), and writes framed/<name>.png:

  * the capture, optionally cropped (status bar, navigation bar), scaled and rounded;
  * a phone frame in Ink (#1E1B18) with a light rim, so it reads on GitHub's light and dark pages alike;
  * a soft Ink shadow on a transparent background, or on a Paper/Ink card with --card;
  * with --caption en|tr, the screen's title and subtitle under the phone (on a card), written as <name>-en.png or
    <name>-tr.png so both languages can sit side by side.

A screen with no capture gets a wireframe placeholder drawn with the app's own palettes and bundled fonts and
marked WIREFRAME, so the gallery keeps its shape until a real capture is dropped in. --no-placeholders skips them.

With --hero it frames the README's four theme showcase phones instead, from eight captures in the raw folder:

  * 04-reader-themes.png: raw-reader-paper, raw-reader-night and raw-reader-amoled (one reader page, three themes)
    stitched into equal vertical bands (left third Paper, middle Night, right AMOLED), with a thin divider and a
    round ◀ | ▶ handle at each band edge and a pill naming each band's theme;
  * 01-now-themes.png: the same split of raw-now-paper, raw-now-night and raw-now-amoled (the Now tab);
  * 02-library-night.png and 07-voice-cast-amoled.png: raw-library-night and raw-voice-cast-amoled, framed as is.

A hero whose captures are not all there yet is skipped, so its existing PNG is left as it is.

Usage (from the repository root):

    python3 scripts/frame_screenshots.py --crop-top 130 --crop-bottom 140
    python3 scripts/frame_screenshots.py --only 04-reader-paper --caption tr --card paper
    python3 scripts/frame_screenshots.py --list
    python3 scripts/frame_screenshots.py --hero --crop-top 130 --crop-bottom 140

The crop values above fit a 1220 x 2712 phone with 3-button navigation: 130 px of status bar, 140 px of navigation
bar. Requires Pillow (pip install Pillow). The crop flags apply to real captures only; placeholders are drawn
uncropped.
"""

from __future__ import annotations

import argparse
import calendar
import math
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Callable

try:
    from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont, ImageStat
except ImportError:  # pragma: no cover - the message is the point
    sys.exit("Pillow is required: pip install Pillow")

ROOT = Path(__file__).resolve().parent.parent
FONT_DIR = ROOT / "app" / "src" / "main" / "res" / "font"
INPUT_SUFFIXES = (".png", ".jpg", ".jpeg", ".webp")
SUPERSAMPLE = 4  # rounded masks are drawn this much larger, then reduced, for smooth antialiased corners

INK = (0x1E, 0x1B, 0x18)
PAPER_CARD = (0xF5, 0xF0, 0xE7)   # Paper surfaceContainerLow
INK_CARD = (0x22, 0x1E, 0x19)     # Night surfaceContainer
RIM = (0x5A, 0x52, 0x48)          # the frame's outer edge: visible on #0d1117 as well as on white


# --------------------------------------------------------------------------------------------------------------------
# The manifest
# --------------------------------------------------------------------------------------------------------------------

@dataclass(frozen=True)
class Screen:
    name: str
    title_en: str
    sub_en: str
    title_tr: str
    sub_tr: str
    how: str                       # what to have on screen before capturing
    wireframe: Callable[[], Image.Image]


# --------------------------------------------------------------------------------------------------------------------
# Wireframes: a 900 x 1808 canvas, the size of a 900 x 2000 capture without its status and navigation bars
# --------------------------------------------------------------------------------------------------------------------

WF_W, WF_H = 900, 1808
DP = 2.19  # px per dp on a 411 dp wide phone

THEMES = {
    "paper": dict(bg="#FAF6EF", ink="#231F1A", ink2="#5C544A", line="#DDD4C6", low="#F5F0E7", high="#EAE3D7",
                  primary="#9A3F24", on_primary="#FFFFFF", primary_c="#F6DACD", on_primary_c="#3B1306",
                  tertiary="#4A6636", hl="#F3DD9E", scrim=(35, 31, 26, 90)),
    "sepia": dict(bg="#F2E8D5", ink="#3A2E22", ink2="#66573F", line="#D9CBB0", low="#EDE2CC", high="#E3D7BF",
                  primary="#8E3B22", on_primary="#FFFFFF", primary_c="#F3D3C2", on_primary_c="#3B1306",
                  tertiary="#4A6636", hl="#E6C878", scrim=(58, 46, 34, 100)),
    "black": dict(bg="#000000", ink="#DCD4C8", ink2="#A99F91", line="#2E2924", low="#0F0D0B", high="#1A1714",
                  primary="#E89E80", on_primary="#4D1A09", primary_c="#5A2514", on_primary_c="#FFDBCC",
                  tertiary="#A8C48F", hl="#3A2F17", scrim=(0, 0, 0, 140)),
}

_font_cache: dict[tuple[str, int, int], ImageFont.FreeTypeFont | ImageFont.ImageFont] = {}


def font(kind: str, size: float, weight: int = 400) -> ImageFont.FreeTypeFont | ImageFont.ImageFont:
    """The app's bundled fonts: Source Sans 3 (variable) for UI, Literata for reading text."""
    key = (kind, round(size), weight)
    if key in _font_cache:
        return _font_cache[key]
    files = {
        "sans": "source_sans_3_variable.ttf",
        "serif": "literata_semibold.ttf" if weight >= 600 else "literata_regular.ttf",
        "serif-italic": "literata_italic.ttf",
    }
    try:
        f = ImageFont.truetype(str(FONT_DIR / files[kind]), round(size))
        if kind == "sans":
            f.set_variation_by_axes([weight])
    except OSError:  # run outside the repository: fall back to Pillow's own font
        f = ImageFont.load_default(round(size))
    _font_cache[key] = f
    return f


def tint(color: str, k: float) -> str:
    """[color] moved k of the way to Paper white, kept opaque: ImageDraw writes alpha into an RGBA canvas as is."""
    r, g, b = (int(color.lstrip("#")[i: i + 2], 16) for i in (0, 2, 4))
    return "#%02X%02X%02X" % tuple(round(v + (0xFF - v) * k) for v in (r, g, b))


class Canvas:
    def __init__(self, theme: str):
        self.t = THEMES[theme]
        self.img = Image.new("RGBA", (WF_W, WF_H), self.t["bg"])
        self.d = ImageDraw.Draw(self.img)

    # Text --------------------------------------------------------------------------------------------------------
    def text(self, xy, s, size, color=None, kind="sans", weight=400, anchor="ls"):
        self.d.text(xy, s, font=font(kind, size, weight), fill=color or self.t["ink"], anchor=anchor)

    def width(self, s, size, kind="sans", weight=400) -> float:
        return self.d.textlength(s, font=font(kind, size, weight))

    def paragraph(self, x, y, w, words, size, lh, color=None, kind="serif", hl=None) -> float:
        """Greedy wrap of (word, highlighted) pairs; highlighted runs get a rounded band. Returns the next baseline."""
        f = font(kind, size)
        space = self.d.textlength(" ", font=f)
        lines, line, lw = [], [], 0.0
        for word, mark in words:
            ww = self.d.textlength(word, font=f)
            if line and lw + space + ww > w:
                lines.append(line)
                line, lw = [], 0.0
            line.append((word, mark, x + lw + (space if line else 0), ww))
            lw += (space if len(line) > 1 else 0) + ww
        if line:
            lines.append(line)
        for ln in lines:
            marks = [(wx, ww) for _, m, wx, ww in ln if m]
            if marks and hl:
                x0 = marks[0][0] - 6
                x1 = marks[-1][0] + marks[-1][1] + 6
                self.d.rounded_rectangle((x0, y - size * 0.98, x1, y + size * 0.36), radius=8, fill=hl)
            for word, _, wx, _ in ln:
                self.d.text((wx, y), word, font=f, fill=color or self.t["ink"], anchor="ls")
            y += lh
        return y

    # Shapes ------------------------------------------------------------------------------------------------------
    def line(self, pts, color=None, width=4):
        self.d.line(pts, fill=color or self.t["ink"], width=width, joint="curve")
        for p in (pts[0], pts[-1]):
            r = width / 2
            self.d.ellipse((p[0] - r, p[1] - r, p[0] + r, p[1] + r), fill=color or self.t["ink"])

    def rrect(self, box, r, fill=None, outline=None, width=2):
        self.d.rounded_rectangle(box, radius=r, fill=fill, outline=outline, width=width)

    def circle(self, cx, cy, r, fill=None, outline=None, width=2):
        self.d.ellipse((cx - r, cy - r, cx + r, cy + r), fill=fill, outline=outline, width=width)

    # Icons, drawn as vectors so no icon font is needed ------------------------------------------------------------
    def back(self, cx, cy, color=None):
        self.line([(cx + 16, cy), (cx - 16, cy)], color, 5)
        self.line([(cx - 2, cy - 15), (cx - 17, cy), (cx - 2, cy + 15)], color, 5)

    def menu(self, cx, cy, color=None):
        for i, w in enumerate((36, 36, 24)):
            self.line([(cx - 18, cy - 12 + i * 12), (cx - 18 + w, cy - 12 + i * 12)], color, 4)

    def dots(self, cx, cy, color=None):
        for i in (-1, 0, 1):
            self.circle(cx, cy + i * 14, 4.5, fill=color or self.t["ink"])

    def play_triangle(self, cx, cy, s, color):
        self.d.polygon([(cx - s * 0.4, cy - s * 0.55), (cx + s * 0.6, cy), (cx - s * 0.4, cy + s * 0.55)], fill=color)

    def pause(self, cx, cy, s, color):
        for dx in (-s * 0.32, s * 0.32):
            self.rrect((cx + dx - s * 0.13, cy - s * 0.5, cx + dx + s * 0.13, cy + s * 0.5), 3, fill=color)

    def skip(self, cx, cy, s, color, forward=True):
        k = 1 if forward else -1
        self.d.polygon([(cx - k * s * 0.45, cy - s * 0.45), (cx + k * s * 0.3, cy), (cx - k * s * 0.45, cy + s * 0.45)],
                       fill=color)
        self.rrect((cx + k * s * 0.33 - 3, cy - s * 0.45, cx + k * s * 0.33 + 3, cy + s * 0.45), 2, fill=color)

    def sparkle(self, cx, cy, r, color):
        pts = []
        for i in range(8):
            a = math.radians(i * 45 - 90)
            rr = r if i % 2 == 0 else r * 0.32
            pts.append((cx + rr * math.cos(a), cy + rr * math.sin(a)))
        self.d.polygon(pts, fill=color)

    def moon(self, cx, cy, r, color, bg):
        self.circle(cx, cy, r, fill=color)
        self.circle(cx + r * 0.45, cy - r * 0.35, r * 0.85, fill=bg)

    def tune(self, cx, cy, color):
        for i, k in enumerate((0.65, 0.3, 0.75)):
            y = cy - 11 + i * 11
            self.line([(cx - 14, y), (cx + 14, y)], color, 3)
            self.circle(cx - 14 + 28 * k, y, 4.5, fill=color)

    def chevron_up(self, cx, cy, color):
        self.line([(cx - 13, cy + 7), (cx, cy - 6), (cx + 13, cy + 7)], color, 4)

    def chevron_down(self, cx, cy, color):
        self.line([(cx - 13, cy - 6), (cx, cy + 7), (cx + 13, cy - 6)], color, 4)

    def chevron_right(self, cx, cy, color):
        self.line([(cx - 6, cy - 14), (cx + 8, cy), (cx - 6, cy + 14)], color, 4)

    def gear(self, cx, cy, color):
        for i in range(8):
            a = math.radians(i * 45)
            self.line([(cx + 14 * math.cos(a), cy + 14 * math.sin(a)), (cx + 21 * math.cos(a), cy + 21 * math.sin(a))],
                      color, 7)
        self.circle(cx, cy, 14, outline=color, width=6)

    def wave(self, cx, cy, color):
        for i, h in enumerate((10, 24, 36, 24, 10)):
            x = cx - 18 + i * 9
            self.line([(x, cy - h / 2), (x, cy + h / 2)], color, 4)

    def search(self, cx, cy, color):
        self.circle(cx - 4, cy - 4, 13, outline=color, width=4)
        self.line([(cx + 6, cy + 6), (cx + 17, cy + 17)], color, 5)

    def share(self, cx, cy, color):
        a, b, d = (cx + 13, cy - 15), (cx - 13, cy), (cx + 13, cy + 15)
        self.line([a, b, d], color, 3)
        for x, y in (a, b, d):
            self.circle(x, y, 7, fill=color)

    def pencil(self, cx, cy, color):
        self.line([(cx - 12, cy + 12), (cx + 12, cy - 12)], color, 8)
        self.d.polygon([(cx - 19, cy + 19), (cx - 16, cy + 9), (cx - 9, cy + 16)], fill=color)

    def book_icon(self, cx, cy, color, filled=False):
        """The Now tab's open book."""
        for k in (-1, 1):
            box = (cx, cy - 14, cx + 20, cy + 14) if k > 0 else (cx - 20, cy - 14, cx, cy + 14)
            self.rrect(box, 3, fill=color if filled else None, outline=color, width=4)

    def shelf_icon(self, cx, cy, color, filled=False):
        """The Library tab's books on a shelf."""
        for x, h in ((-16, 28), (-3, 32), (10, 26)):
            self.rrect((cx + x - 5, cy + 16 - h, cx + x + 5, cy + 16), 2, fill=color if filled else None,
                       outline=color, width=3)

    def calendar_icon(self, cx, cy, color, filled=False):
        """The Journal tab's calendar."""
        self.rrect((cx - 18, cy - 14, cx + 18, cy + 18), 5, fill=color if filled else None, outline=color, width=4)
        self.line([(cx - 18, cy - 4), (cx + 18, cy - 4)], self.t["primary_c"] if filled else color, 3)
        for x in (-9, 9):
            self.line([(cx + x, cy - 20), (cx + x, cy - 10)], color, 4)

    # Shared app pieces -------------------------------------------------------------------------------------------
    def tab_header(self, title, actions=("wave", "gear")):
        """The top of the Now, Library and Journal tabs: a serif title and the tab's actions."""
        self.text((48, 92), title, 48, kind="serif", weight=600)
        x = WF_W - 150  # clear of the WIREFRAME ribbon in the corner
        for a in reversed(actions):
            getattr(self, a)(x, 74, self.t["ink"])
            x -= 92

    def nav_bar(self, selected):
        """The bottom navigation: Now, Library, Journal."""
        t = self.t
        y0 = WF_H - 170
        self.d.rectangle((0, y0, WF_W, WF_H), fill=t["low"])
        tabs = (("Now", self.book_icon), ("Library", self.shelf_icon), ("Journal", self.calendar_icon))
        for i, (label, icon) in enumerate(tabs):
            cx, cy = WF_W * (2 * i + 1) / 6, y0 + 56
            on = i == selected
            if on:
                self.rrect((cx - 64, cy - 32, cx + 64, cy + 32), 32, fill=t["primary_c"])
            icon(cx, cy, t["on_primary_c"] if on else t["ink2"], filled=on)
            self.text((cx, y0 + 130), label, 27, t["ink"] if on else t["ink2"], weight=700 if on else 500, anchor="ms")

    def mini_player(self, title, cover_color):
        """The mini-player above the navigation bar."""
        t = self.t
        y0 = WF_H - 170 - 128
        self.d.rectangle((0, y0, WF_W, y0 + 128), fill=t["high"])
        self.cover(40, y0 + 18, 62, 92, cover_color, title, label=False)
        self.text((130, y0 + 76), title, 32, kind="serif", weight=600)
        self.play_triangle(WF_W - 72, y0 + 64, 38, t["ink"])

    def cover(self, x, y, w, h, color, title, author=None, label=True):
        """A book cover: a coloured board with the title set in Literata."""
        self.rrect((x, y, x + w, y + h), max(4, w // 20), fill=color)
        if w < 80:
            self.rrect((x + 6, y + 8, x + w - 6, y + h - 8), 2, outline=tint(color, 0.25), width=2)
            return
        self.rrect((x + 10, y + 10, x + w - 10, y + h - 10), 4, outline=tint(color, 0.33), width=2)
        if not label:
            return
        size = max(16, round(w * 0.12))
        f = font("serif", size, 600)
        lines, line = [], ""
        for word in title.split():
            trial = f"{line} {word}".strip()
            if line and self.d.textlength(trial, font=f) > w - 40:
                lines.append(line)
                line = word
            else:
                line = trial
        lines.append(line)
        for i, ln in enumerate(lines[:4]):
            self.text((x + w / 2, y + 30 + size * 1.25 * (i + 1)), ln, size, "#FFF8EC", kind="serif", weight=600,
                      anchor="ms")
        if author:
            self.text((x + w / 2, y + h - 30), author, max(14, round(size * 0.62)), tint(color, 0.75), anchor="ms")

    def chip_row(self, x, y, labels, selected, size=29):
        """Filter chips in one row; the selected one is filled. Chips past the edge run off it, as on a phone."""
        t = self.t
        for i, label in enumerate(labels):
            w = 52 + self.width(label, size, weight=600)
            on = i == selected
            self.rrect((x, y, x + w, y + 70), 18, fill=t["primary_c"] if on else None,
                       outline=None if on else t["line"], width=3)
            self.text((x + w / 2, y + 46), label, size, t["on_primary_c"] if on else t["ink"], weight=600,
                      anchor="ms")
            x += w + 16

    def segmented(self, y, labels, selected, x0=48, x1=None, h=88, size=32):
        """A Material segmented button; the selected segment is filled and ticked."""
        t = self.t
        x1 = WF_W - 48 if x1 is None else x1
        seg = (x1 - x0) / len(labels)
        self.rrect((x0, y, x1, y + h), h // 2, outline=t["line"], width=3)
        for i, label in enumerate(labels):
            a, b = x0 + i * seg, x0 + (i + 1) * seg
            if i == selected:
                first, last = i == 0, i == len(labels) - 1
                self.d.rounded_rectangle((a, y, b, y + h), radius=h // 2 - 1, fill=t["primary_c"],
                                         corners=(first, last, last, first))
            if i:
                self.d.line((a, y, a, y + h), fill=t["line"], width=3)
            on = i == selected
            self.text(((a + b) / 2, y + h * 0.64), f"✓ {label}" if on else label, size,
                      t["on_primary_c"] if on else t["ink"], weight=700 if on else 600, anchor="ms")

    def ribbon(self):
        """A corner ribbon, so a placeholder is never mistaken for a capture."""
        band = Image.new("RGBA", (520, 64), (0, 0, 0, 0))
        bd = ImageDraw.Draw(band)
        bd.rectangle((0, 0, 520, 64), fill="#9A3F24")
        bd.text((260, 33), "WIREFRAME", font=font("sans", 30, 800), fill="#FFFFFF", anchor="mm")
        band = band.rotate(-45, resample=Image.BICUBIC, expand=True)
        self.img.alpha_composite(band, (WF_W - band.width + 150, -150))

    # Shared reader pieces ----------------------------------------------------------------------------------------
    def top_bar(self, title, subtitle=None, actions=("menu", "aa"), serif=True):
        t = self.t
        self.back(56, 70, t["ink"])
        if subtitle:
            self.text((118, 64), title, 44, kind="serif" if serif else "sans", weight=600)
            self.text((118, 106), subtitle, 29, t["ink2"])
        else:
            self.text((118, 84), title, 46, kind="serif" if serif else "sans", weight=600)
        x = WF_W - 150  # clear of the WIREFRAME ribbon in the corner
        for a in reversed(actions):
            if a == "menu":
                self.menu(x, 70, t["ink"])
            elif a == "aa":
                self.text((x, 82), "Aa", 38, weight=600, anchor="ms")
            elif a == "dots":
                self.dots(x, 70, t["ink"])
            elif a == "share":
                self.share(x, 70, t["ink"])
            elif a == "search":
                self.search(x, 70, t["ink"])
            x -= 92
        self.d.line((0, 140, WF_W, 140), fill=t["line"], width=2)

    def scrubber(self, y, back_to="12", page=42, pages=158):
        """The v1.5.1 compact page row: `‹ x  ───●───  x / y`, shared by Pages and Scroll."""
        t = self.t
        self.text((48, y + 11), f"‹ {back_to}", 31, t["ink2"], weight=600)
        right = f"{page} / {pages}"
        rw = self.width(right, 31, weight=600)
        self.text((WF_W - 48 - rw, y + 11), right, 31, t["ink2"], weight=600)
        x0, x1 = 176, WF_W - 92 - rw
        xs = x0 + (x1 - x0) * page / pages
        self.rrect((x0, y - 4, x1, y + 4), 4, fill=t["line"])
        self.rrect((x0, y - 4, xs, y + 4), 4, fill=t["primary"])
        self.circle(xs, y, 15, fill=t["primary"])

    def listen_bar(self, y0, progress=0.35, playing=True):
        t = self.t
        self.d.line((0, y0, WF_W, y0), fill=t["line"], width=3)
        self.d.line((0, y0, WF_W * progress, y0), fill=t["primary"], width=3)
        cy = y0 + 58
        x = 40
        for icon, label in (("sparkle", "Quality"), ("tune", "1.0×")):
            w = 96 + self.width(label, 30)
            self.rrect((x, cy - 34, x + w, cy + 34), 18, outline=t["line"], width=3)
            if icon == "sparkle":
                self.sparkle(x + 38, cy, 13, t["ink"])
            else:
                self.tune(x + 40, cy, t["ink"])
            self.text((x + 70, cy + 10), label, 30)
            x += w + 18
        w = 96 + self.width("Sleep", 30)
        xr = WF_W - 40 - w
        self.rrect((xr, cy - 34, WF_W - 40, cy + 34), 18, outline=t["line"], width=3)
        self.moon(xr + 38, cy, 13, t["ink"], t["bg"])
        self.text((xr + 70, cy + 10), "Sleep", 30)
        cy2 = y0 + 205
        self.skip(WF_W / 2 - 170, cy2, 40, t["ink"], forward=False)
        self.circle(WF_W / 2, cy2, 66, fill=t["primary"])
        if playing:
            self.pause(WF_W / 2, cy2, 46, t["on_primary"])
        else:
            self.play_triangle(WF_W / 2, cy2, 46, t["on_primary"])
        self.skip(WF_W / 2 + 170, cy2, 40, t["ink"])


def words(text: str, marked: bool = False) -> list[tuple[str, bool]]:
    return [(w, marked) for w in text.split()]


# Covers for the wireframe shelves: muted board colours in the app's Paper family.
COVERS = {"Hamlet": "#6E2E26", "Moby-Dick": "#2F4858", "Frankenstein": "#4A4A3C", "Dorian Gray": "#3E5641",
          "Gatsby": "#1F3A5F", "Pride and Prejudice": "#7A4E2D"}


def wf_now() -> Image.Image:
    c = Canvas("paper")
    t = c.t
    c.tab_header("Now")
    # Continue listening: the book in progress, time left in the chapter and the book.
    y = 160
    c.rrect((40, y, WF_W - 40, y + 360), 30, fill=t["low"])
    c.cover(76, y + 36, 120, 180, COVERS["Hamlet"], "Hamlet", label=False)
    c.text((228, y + 62), "Continue listening", 27, t["ink2"])
    c.text((228, y + 112), "Hamlet", 40, kind="serif", weight=600)
    c.text((228, y + 152), "Act III", 27, t["ink2"])
    x0, x1 = 228, WF_W - 156
    c.rrect((x0, y + 190, x1, y + 198), 4, fill=t["line"])
    c.rrect((x0, y + 190, x0 + (x1 - x0) * 0.41, y + 198), 4, fill=t["primary"])
    c.text((WF_W - 76, y + 204), "41%", 26, t["ink2"], anchor="rs")
    c.text((228, y + 250), "Chapter: 39 min left", 27, t["ink2"])
    c.text((228, y + 288), "Book: 2 h 7 min left", 27, t["ink2"])
    c.text((WF_W - 180, y + 318), "Open", 30, t["primary"], weight=700, anchor="rs")
    c.circle(WF_W - 110, y + 306, 40, fill=t["high"])
    c.play_triangle(WF_W - 108, y + 306, 32, t["ink"])
    # Today: the daily goal ring and the streak.
    y += 392
    c.rrect((40, y, WF_W - 40, y + 250), 30, fill=t["low"])
    c.circle(150, y + 125, 74, outline=t["primary"], width=16)
    c.text((150, y + 125), "20", 44, weight=700, anchor="mm")
    c.text((262, y + 78), "Today", 36, weight=600)
    c.text((262, y + 122), "20 / 20 min", 30, t["ink2"])
    c.text((262, y + 164), "Goal reached", 30, t["tertiary"], weight=700)
    c.text((262, y + 206), "1-day streak · Today counts toward your streak", 25, t["ink2"])
    # On your desk: the books you have open.
    y += 312
    c.text((48, y), "On your desk", 32, weight=700)
    y += 34
    desk = (("Moby-Dick; Or, The Whale", "Herman Melville", "30%", "Moby-Dick"),
            ("Frankenstein; or, The Modern Prometheus", "Mary Wollstonecraft Shelley", "44%", "Frankenstein"),
            ("The Picture of Dorian Gray", "Oscar Wilde", "38%", "Dorian Gray"),
            ("Pride and Prejudice", "Jane Austen", "New", "Pride and Prejudice"))
    for title, author, done, key in desk:
        if y + 130 > WF_H - 170:
            break
        c.cover(60, y, 76, 114, COVERS[key], title, label=False)
        c.text((168, y + 42), title if c.width(title, 31, "serif") < WF_W - 220 else title.split(";")[0], 31,
               kind="serif")
        c.text((168, y + 80), author, 26, t["ink2"])
        c.text((168, y + 112), done, 24, t["ink2"])
        y += 146
    c.nav_bar(0)
    c.ribbon()
    return c.img


def wf_library() -> Image.Image:
    c = Canvas("paper")
    t = c.t
    c.tab_header("Library", actions=("search", "wave", "gear"))
    c.chip_row(40, 140, ["All", "Reading", "Up Next", "Finished", "+ New shelf"], 0)
    shelf = (("The Great Gatsby", "F. Scott Fitzgerald", "New · EN", "Gatsby"),
             ("Pride and Prejudice", "Jane Austen", "New · EN", "Pride and Prejudice"),
             ("The Picture of Dorian Gray", "Oscar Wilde", "38% · EN", "Dorian Gray"),
             ("Frankenstein", "Mary Wollstonecraft Shelley", "44% · EN", "Frankenstein"),
             ("Hamlet", "William Shakespeare", "41% · EN", "Hamlet"),
             ("Moby-Dick", "Herman Melville", "30% · EN", "Moby-Dick"))
    w, h, gap = 244, 352, 24
    for i, (title, author, meta, key) in enumerate(shelf):
        x = 40 + (i % 3) * (w + gap)
        y = 250 + (i // 3) * 560
        c.cover(x, y, w, h, COVERS[key], title, author.split()[-1])
        ty = c.paragraph(x, y + h + 44, w, words(title), 28, 36, kind="serif")
        c.text((x, ty + 2), author if c.width(author, 25) < w else author[:16] + "…", 25, t["ink2"])
        c.text((x, ty + 40), meta, 23, t["ink2"])
    # The extended floating action button, over the shelf.
    fx0, fy0 = WF_W - 330, WF_H - 170 - 128 - 128
    c.rrect((fx0, fy0, WF_W - 40, fy0 + 104), 30, fill=t["primary_c"])
    c.text((fx0 + 50, fy0 + 66), "+", 40, t["on_primary_c"], weight=600)
    c.text((fx0 + 94, fy0 + 64), "Add book", 32, t["on_primary_c"], weight=700)
    c.mini_player("Hamlet", COVERS["Hamlet"])
    c.nav_bar(1)
    c.ribbon()
    return c.img


def wf_journal() -> Image.Image:
    c = Canvas("paper")
    t = c.t
    c.tab_header("Journal")
    # Streaks and time this month.
    y = 150
    c.rrect((40, y, WF_W - 40, y + 300), 30, fill=t["low"])
    stats = (("Current streak", "4 days"), ("Longest streak", "9 days"),
             ("Listening", "3 h 20 min"), ("Reading", "1 h 45 min"))
    for i, (label, value) in enumerate(stats):
        x = 80 + (i % 2) * 400
        sy = y + 62 + (i // 2) * 132
        c.text((x, sy), label, 26, t["ink2"])
        c.text((x, sy + 54), value, 40, kind="serif", weight=600)
    # The daily goal and the way into Bookmarks & Quotes.
    y += 324
    c.rrect((40, y, WF_W - 40, y + 124), 30, fill=t["low"])
    c.text((80, y + 52), "Daily goal", 26, t["ink2"])
    c.text((80, y + 96), "20 minutes a day", 32, weight=600)
    c.pencil(WF_W - 100, y + 62, t["ink"])
    y += 148
    c.rrect((40, y, WF_W - 40, y + 124), 30, fill=t["low"])
    c.text((80, y + 92), "“", 76, t["primary"], kind="serif", weight=600)
    c.text((150, y + 56), "Bookmarks & Quotes", 32, weight=600)
    c.text((150, y + 96), "3 saved", 26, t["ink2"])
    c.chevron_right(WF_W - 96, y + 62, t["ink2"])
    # Activity: a month of days, each shaded by the time spent that day.
    y += 186
    c.text((48, y), "Activity", 32, weight=700)
    y += 66
    c.chevron_right(WF_W - 80, y - 12, t["ink2"])
    c.line([(86, y - 26), (72, y - 12), (86, y + 2)], t["ink2"], 4)
    c.text((WF_W / 2, y), "December 2026", 32, weight=600, anchor="ms")
    y += 58
    cw, ch, g = 106, 80, 10
    x0 = (WF_W - 7 * cw - 6 * g) / 2
    for i, d in enumerate("MTWTFSS"):
        c.text((x0 + i * (cw + g) + cw / 2, y), d, 24, t["ink2"], anchor="ms")
    y += 22
    shades = {1: "high", 2: "high", 3: "primary_c", 5: "high", 6: "primary_c", 8: "primary_c", 9: "primary",
              10: "high", 11: "primary_c", 12: "primary"}
    for r, week in enumerate(calendar.monthcalendar(2026, 12)):
        for col, day in enumerate(week):
            if not day:
                continue
            bx, by = x0 + col * (cw + g), y + r * (ch + g)
            if by + ch > WF_H - 170 - 128 - 16:
                break
            key = shades.get(day)
            c.rrect((bx, by, bx + cw, by + ch), 12, fill=t[key] if key else None,
                    outline=None if key else t["line"], width=2)
    c.mini_player("Hamlet", COVERS["Hamlet"])
    c.nav_bar(2)
    c.ribbon()
    return c.img


def wf_reader_paper() -> Image.Image:
    c = Canvas("paper")
    c.top_bar("Frankenstein", "Chapter 12")
    body = (words("By degrees I made a discovery of still greater moment.")
            + words("I found that these people possessed a method of communicating their experience and feelings "
                    "to one another by articulate sounds.", True)
            + words("I perceived that the words they spoke sometimes produced pleasure or pain, smiles or sadness, "
                    "in the minds and countenances of the hearers. This was indeed a godlike science, and I ardently "
                    "desired to become acquainted with it."))
    y = c.paragraph(66, 226, WF_W - 132, body, 40, 66, hl=c.t["hl"])
    more = words("But I was baffled in every attempt I made for this purpose. Their pronunciation was quick, and the "
                 "words they uttered, not having any apparent connection with visible objects, I was unable to "
                 "discover any clue by which I could unravel the mystery of their reference.")
    c.paragraph(66, y + 34, WF_W - 132, more, 40, 66)
    c.d.rectangle((0, 1404, WF_W, WF_H), fill=c.t["bg"])
    c.scrubber(1466, back_to="12", page=3, pages=9)
    c.listen_bar(1524)
    c.ribbon()
    return c.img


def sun_auto(c: Canvas, cx: float, cy: float) -> None:
    """The v1.5.1 sun button's Auto face (SunIcon.kt): dark core, light ring, eight rays and a vector `A`."""
    light = c.t["ink"]
    core = 6.5 * DP
    c.circle(cx, cy, core, fill=c.t["bg"], outline=light, width=round(1.25 * DP))
    for i in range(8):
        a = math.radians(i * 45)
        r0, r1 = core + 1.5 * DP, core + 4 * DP
        c.line([(cx + r0 * math.cos(a), cy + r0 * math.sin(a)), (cx + r1 * math.cos(a), cy + r1 * math.sin(a))],
               light, round(1.5 * DP))
    h, w = 6.5 * DP, 5 * DP
    top, bottom = cy - h / 2, cy + h / 2
    bar = top + h * 0.62
    c.line([(cx - w / 2, bottom), (cx, top), (cx + w / 2, bottom)], light, round(1.35 * DP))
    c.line([(cx - w / 2 * 0.62, bar), (cx + w / 2 * 0.62, bar)], light, round(1.35 * DP))


def wf_reader_black() -> Image.Image:
    c = Canvas("black")
    c.top_bar("Hamlet", "Act III, Scene I")
    # The brightness strip sits under the top bar: the sun toggle, then the slider with its plain thumb.
    strip_y0, strip_y1 = 142, 142 + 48 * DP
    cy = (strip_y0 + strip_y1) / 2
    sun_auto(c, 24 * DP + 4, cy)
    x0, x1 = 120, WF_W - 120
    xs = x0 + (x1 - x0) * 0.42
    c.rrect((x0, cy - 5, x1, cy + 5), 5, fill=c.t["high"])
    c.rrect((x0, cy - 5, xs, cy + 5), 5, fill=c.t["primary"])
    c.circle(xs, cy, 10 * DP, fill=c.t["primary"])
    c.chevron_up(WF_W - 58, cy, c.t["ink2"])
    c.d.line((0, strip_y1, WF_W, strip_y1), fill=c.t["line"], width=2)

    c.text((66, strip_y1 + 92), "Enter Hamlet.", 40, c.t["ink2"], kind="serif-italic")
    body = (words("HAMLET. To be, or not to be, that is the question: Whether ’tis nobler in the mind to suffer The "
                  "slings and arrows of outrageous fortune, Or to take arms against a sea of troubles, And by "
                  "opposing end them?", True)
            + words("To die—to sleep, No more; and by a sleep to say we end The heart-ache and the thousand "
                    "natural shocks That flesh is heir to: ’tis a consummation Devoutly to be wish’d. To "
                    "die, to sleep; To sleep, perchance to dream—ay, there’s the rub."))
    c.paragraph(66, strip_y1 + 184, WF_W - 132, body, 40, 66, hl=c.t["hl"])
    c.d.rectangle((0, 1404, WF_W, WF_H), fill=c.t["bg"])
    c.scrubber(1466, back_to="58", page=61, pages=158)
    c.listen_bar(1524, progress=0.39)
    c.ribbon()
    return c.img


def wf_contents() -> Image.Image:
    c = Canvas("paper")
    t = c.t
    # The reader behind the sheet, dimmed by the scrim.
    c.top_bar("Hamlet", "The Tragedy of Hamlet")
    c.img.alpha_composite(Image.new("RGBA", (WF_W, WF_H), t["scrim"]))
    top = 180
    c.rrect((0, top, WF_W, WF_H + 60), 60, fill=t["low"])
    c.rrect((WF_W / 2 - 36, top + 22, WF_W / 2 + 36, top + 32), 5, fill=t["line"])
    c.text((48, top + 108), "Contents", 46, kind="serif", weight=600)
    c.segmented(top + 150, ["Chapters", "Bookmarks", "Quotes"], 0, size=30)
    y = top + 300

    def row(y, label, level=0, chevron=None, current=False, color=None, h=92):
        x = 60 + level * 50
        if current:
            c.rrect((40, y - 60, WF_W - 40, y + 30), 22, fill=t["high"])
        c.text((x, y), label, 31, color or t["ink"], weight=700 if current else 400)
        if chevron == "up":
            c.chevron_up(WF_W - 90, y - 12, t["ink2"])
        elif chevron == "down":
            c.chevron_down(WF_W - 90, y - 12, t["ink2"])
        return y + h

    # The book's own nested table of contents, as the EPUB lays it out.
    y = row(y, "THE TRAGEDY OF HAMLET,", color=t["primary"], h=44)
    c.wave(WF_W - 90, y - 56, t["primary"])
    y = row(y, "PRINCE OF DENMARK", color=t["primary"])
    y = row(y, "Contents", chevron="up")
    y = row(y, "Dramatis Personæ", level=1)
    y = row(y, "SCENE. Elsinore.", level=1)
    y = row(y, "ACT I", chevron="down")
    y = row(y, "ACT II", chevron="down")
    y = row(y, "ACT III", chevron="up")
    y = row(y, "SCENE I. A room in the Castle.", level=1, current=True)
    y = row(y, "SCENE II. A hall in the Castle.", level=1)
    y = row(y, "SCENE III. A room in the Castle.", level=1)
    y = row(y, "ACT IV", chevron="down")
    row(y, "ACT V", chevron="down")
    c.ribbon()
    return c.img


def wf_voice_cast() -> Image.Image:
    c = Canvas("paper")
    t = c.t
    c.top_bar("Voice cast", "Hamlet", actions=("dots",))
    # The book's mode: its own cast, one voice for everything, or whatever Settings says.
    c.segmented(176, ["Multi-voice", "Single voice", "Use default"], 2, x0=40, x1=WF_W - 40, size=29)
    c.text((48, 316), "The default comes from Settings: Multi-voice.", 27, t["ink2"])
    y = 356
    # Skip spoken character names, with its switch on.
    c.text((48, y + 34), "Skip spoken character names", 34, weight=600)
    c.text((48, y + 80), "In a play, the name before each line", 28, t["ink2"])
    c.text((48, y + 116), "is not read aloud.", 28, t["ink2"])
    c.rrect((WF_W - 160, y + 4, WF_W - 48, y + 66), 31, fill=t["primary"])
    c.circle(WF_W - 79, y + 35, 23, fill=t["on_primary"])
    y += 176

    def row(y, name, detail, voice):
        c.rrect((40, y, WF_W - 40, y + 142), 26, fill=t["low"])
        c.text((76, y + 60), name, 34)
        c.text((76, y + 104), detail, 28, t["ink2"])
        vw = c.width(voice, 30, weight=700)
        c.text((WF_W - 150 - vw, y + 82), voice, 30, t["primary"], weight=700)
        c.play_triangle(WF_W - 98, y + 72, 30, t["ink2"])
        return y + 158

    c.text((48, y + 30), "Narrator", 30, t["primary"], weight=700)
    y = row(y + 56, "Narrator", "Follows your default voice", "Voice 9")
    c.text((48, y + 44), "Characters", 30, t["primary"], weight=700)
    y += 70
    cast = [("Hamlet", "Male · Young · 358 lines · Your pick", "Voice 7"),
            ("King", "Male · Mature · 102 lines", "Voice 6"),
            ("Ophelia", "Female · Young · 58 lines", "Voice 0"),
            ("Queen", "Female · Mature · 69 lines", "Voice 2"),
            ("Polonius", "Male · Mature · 86 lines", "Voice 8"),
            ("Horatio", "Male · Adult · 108 lines", "Voice 5")]
    for name, detail, voice in cast:
        if y + 142 > WF_H - 40:
            break
        y = row(y, name, detail, voice)
    c.ribbon()
    return c.img


def wf_listening() -> Image.Image:
    c = Canvas("sepia")
    t = c.t
    # The reader behind the sheet, dimmed by the scrim.
    c.top_bar("Pride and Prejudice", "Chapter 1")
    c.paragraph(66, 226, WF_W - 132, words(
        "It is a truth universally acknowledged, that a single man in possession of a good fortune, must be in "
        "want of a wife."), 40, 66)
    c.img.alpha_composite(Image.new("RGBA", (WF_W, WF_H), t["scrim"]))
    top = 330
    c.rrect((0, top, WF_W, WF_H + 60), 60, fill=t["low"])
    c.rrect((WF_W / 2 - 36, top + 22, WF_W / 2 + 36, top + 32), 5, fill=t["line"])
    c.text((48, top + 108), "Listening", 46, kind="serif", weight=600)
    y = top + 178

    def section(y, label):
        c.text((48, y), label, 28, t["ink2"], weight=700)
        return y + 30

    y = section(y, "Voice engine")
    half = (WF_W - 96) / 2
    c.rrect((48, y, WF_W - 48, y + 88), 44, outline=t["line"], width=3)
    c.d.rounded_rectangle((48, y, 48 + half, y + 88), radius=43, fill=t["primary_c"], corners=(True, False, False, True))
    c.d.line((48 + half, y, 48 + half, y + 88), fill=t["line"], width=3)
    c.text((48 + half / 2, y + 56), "✓ Quality", 32, t["on_primary_c"], weight=700, anchor="ms")
    c.text((48 + half * 1.5, y + 56), "Eco", 32, weight=600, anchor="ms")
    c.text((48, y + 134), "The most natural voice. Uses more battery and warms the phone.", 26, t["ink2"])
    y += 196

    def chips(y, labels, selected):
        x = 48
        for i, label in enumerate(labels):
            w = 52 + c.width(label, 29, weight=600)
            if x + w > WF_W - 48:
                x, y = 48, y + 88
            on = i == selected
            c.rrect((x, y, x + w, y + 70), 18, fill=t["primary_c"] if on else None,
                    outline=None if on else t["line"], width=3)
            c.text((x + w / 2, y + 46), label, 29, t["on_primary_c"] if on else t["ink"], weight=600, anchor="ms")
            x += w + 16
        return y + 70

    y = section(y, "Voice")
    y = chips(y + 10, [f"Voice {i}" for i in range(10)], 8) + 44
    y = section(y, "Voices")
    y = chips(y + 10, ["Use default", "Multi-voice", "Single voice"], 1) + 30
    c.rrect((48, y, WF_W - 48, y + 100), 26, fill=t["high"])
    c.text((80, y + 44), "Voice cast", 32, weight=600)
    c.text((80, y + 80), "6 characters", 27, t["ink2"])
    c.line([(WF_W - 96, y + 34), (WF_W - 80, y + 50), (WF_W - 96, y + 66)], t["ink2"], 4)
    y += 150
    y = section(y, "Speed")
    c.text((WF_W - 48, y - 30), "1.0×", 30, weight=700, anchor="rs")
    x0, x1 = 60, WF_W - 60
    xs = x0 + (x1 - x0) * (1.0 - 0.8) / 0.7
    c.rrect((x0, y + 30, x1, y + 40), 5, fill=t["high"])
    c.rrect((x0, y + 30, xs, y + 40), 5, fill=t["primary"])
    c.circle(xs, y + 35, 22, fill=t["primary"])
    y += 106
    y = section(y, "Sleep timer")
    chips(y + 10, ["Off", "5 minutes", "15 minutes", "30 minutes", "End of chapter"], 4)
    c.ribbon()
    return c.img


def wf_quotes() -> Image.Image:
    c = Canvas("paper")
    t = c.t
    c.top_bar("Bookmarks & Quotes", actions=("share",), serif=True)
    c.rrect((40, 170, WF_W - 40, 262), 46, fill=t["high"])
    c.search(96, 216, t["ink2"])
    c.text((140, 228), "Search quotes, notes and titles", 30, t["ink2"])
    c.chip_row(40, 290, ["All", "Quotes", "Bookmarks"], 0)
    y = 404
    saved = (("Frankenstein; or, The Modern Prometheus", "Chapter 12",
              "This was indeed a godlike science, and I ardently desired to become acquainted with it.",
              "Where the creature learns that words can carry feeling."),
             ("Moby-Dick; Or, The Whale", "Chapter 39",
              "I know not all that may be coming, but be it what it will, I’ll go to it laughing.",
              "A defiant embrace of the unknown."),
             ("Hamlet", "Act III",
              "To be, or not to be, that is the question.",
              "Listen to this one in the Voice cast."))
    for book, where, quote, note in saved:
        if y > WF_H - 120:
            break
        c.text((60, y + 36), "“", 56, t["primary"], kind="serif", weight=600)
        c.text((106, y + 30), book, 28, weight=600)
        c.text((106, y + 68), where, 25, t["ink2"])
        c.dots(WF_W - 70, y + 30, t["ink2"])
        qy = c.paragraph(106, y + 138, WF_W - 190, words(quote), 34, 50)
        c.rrect((70, y + 98, 76, qy - 34), 3, fill=t["primary"])
        c.text((106, qy + 6), "Note", 25, t["ink2"], weight=700)
        c.text((106, qy + 46), note, 28)
        c.text((106, qy + 92), "Saved 12 Dec 2026", 24, t["ink2"])
        y = qy + 136
        c.d.line((40, y - 24, WF_W - 40, y - 24), fill=t["line"], width=2)
    c.ribbon()
    return c.img


SCREENS: tuple[Screen, ...] = (
    Screen("01-now", "Now", "Continue listening, daily goal, On your desk",
           "Şimdi", "Dinlemeye devam edin, günlük hedef, Masanızda",
           "Now tab with a book in progress: the Continue listening card, the Today goal ring and On your desk",
           wf_now),
    Screen("02-library", "Library", "Covers, status and shelf filters, mini-player",
           "Kitaplık", "Kapaklar, durum ve raf filtreleri, mini oynatıcı",
           "Library tab as covers, the All filter selected, a book playing in the mini-player", wf_library),
    Screen("03-journal", "Journal", "Streaks, listening and reading time, calendar",
           "Günlük", "Seriler, dinleme ve okuma süresi, takvim",
           "Journal tab: streaks, listening and reading time, daily goal and the Activity calendar", wf_journal),
    Screen("04-reader-paper", "Reader · Paper", "Literata, highlighted sentence, page scrubber",
           "Okuyucu · Kâğıt", "Literata, vurgulanan cümle, sayfa kaydırıcısı",
           "Paper theme, playing, controls shown: the highlighted sentence, the page scrubber and the listening bar",
           wf_reader_paper),
    Screen("05-reader-black", "Reader · Black", "AMOLED black, brightness strip, sun on Auto",
           "Okuyucu · Siyah", "AMOLED siyahı, parlaklık şeridi, Otomatik güneş",
           "Black theme, playing, controls shown, the brightness strip open with the sun toggle on Auto",
           wf_reader_black),
    Screen("06-contents", "Contents", "Chapters, Bookmarks, Quotes; expandable tree",
           "İçindekiler", "Bölümler, Yer İmleri, Alıntılar; açılır ağaç",
           "In the reader, Contents on the Chapters tab, a book with a nested table of contents partly expanded",
           wf_contents),
    Screen("07-voice-cast", "Voice cast", "Multi-voice: a voice for every character",
           "Ses kadrosu", "Çok sesli: her karaktere ayrı bir ses",
           "A play (Hamlet) analyzed, Listening → Voice cast: the mode row, Skip spoken character names, the cast",
           wf_voice_cast),
    Screen("08-listening", "Listening", "Quality or Eco, voices, speed, sleep timer",
           "Dinleme", "Kalite ya da Eko, sesler, hız, uyku zamanlayıcısı",
           "In the reader, the Quality chip opens the Listening sheet", wf_listening),
    Screen("09-quotes", "Bookmarks & Quotes", "Saved quotes with your own notes",
           "Yer İmleri ve Alıntılar", "Kaydedilen alıntılar ve kendi notlarınız",
           "Journal → Bookmarks & Quotes with two or three saved quotes and their notes", wf_quotes),
)


# --------------------------------------------------------------------------------------------------------------------
# Framing
# --------------------------------------------------------------------------------------------------------------------

def hex_rgb(value: str) -> tuple[int, int, int]:
    value = value.lstrip("#")
    if len(value) != 6:
        raise argparse.ArgumentTypeError(f"expected a #RRGGBB colour, got {value!r}")
    return tuple(int(value[i: i + 2], 16) for i in (0, 2, 4))  # type: ignore[return-value]


def rounded_mask(size: tuple[int, int], radius: float) -> Image.Image:
    """An antialiased 'L' mask: 255 inside a rounded rectangle of [size], 0 outside."""
    w, h = size
    big = Image.new("L", (w * SUPERSAMPLE, h * SUPERSAMPLE), 0)
    ImageDraw.Draw(big).rounded_rectangle(
        (0, 0, w * SUPERSAMPLE - 1, h * SUPERSAMPLE - 1), radius=round(radius * SUPERSAMPLE), fill=255
    )
    return big.resize(size, Image.LANCZOS)


def find_capture(raw: Path, name: str) -> Path | None:
    for suffix in INPUT_SUFFIXES:
        p = raw / f"{name}{suffix}"
        if p.is_file():
            return p
    return None


def prepare(shot: Image.Image, args: argparse.Namespace, crop: bool) -> Image.Image:
    shot = shot.convert("RGB")
    if crop:
        w, h = shot.size
        if args.crop_top + args.crop_bottom >= h:
            raise ValueError("the crop removes the whole image")
        shot = shot.crop((0, args.crop_top, w, h - args.crop_bottom))
    sw = args.width
    sh = round(shot.height * sw / shot.width)
    return shot.resize((sw, sh), Image.LANCZOS).convert("RGBA")


def device(shot: Image.Image, args: argparse.Namespace) -> Image.Image:
    """The capture inside a phone frame: Ink bezel, a light rim, a hairline between bezel and screen, side keys."""
    sw, sh = shot.size
    b, r = args.bezel, args.radius
    keys = 4  # the side keys stand this far out of the frame
    dw, dh = sw + 2 * b + keys, sh + 2 * b
    out = Image.new("RGBA", (dw, dh), (0, 0, 0, 0))
    d = ImageDraw.Draw(out)
    # Side keys (power, volume) on the right edge, under the frame.
    for top, length in ((0.18, 0.07), (0.30, 0.12)):
        d.rounded_rectangle((dw - keys - 6, dh * top, dw - 1, dh * (top + length)), radius=3, fill=RIM)
    body = Image.new("RGBA", (dw - keys, dh), (*RIM, 255))
    body.putalpha(rounded_mask(body.size, r + b))
    inner = Image.new("RGBA", (dw - keys - 3, dh - 3), (*INK, 255))
    inner.putalpha(rounded_mask(inner.size, r + b - 1.5))
    body.alpha_composite(inner, (1, 1))
    out.alpha_composite(body, (0, 0))
    # Screen, with a 1 px black hairline at its edge.
    edge = Image.new("RGBA", (sw + 2, sh + 2), (0, 0, 0, 255))
    edge.putalpha(rounded_mask(edge.size, r + 1))
    out.alpha_composite(edge, (b - 1, b - 1))
    screen = shot.copy()
    screen.putalpha(rounded_mask((sw, sh), r))
    out.alpha_composite(screen, (b, b))
    return out


def compose(phone: Image.Image, args: argparse.Namespace, caption: tuple[str, str] | None) -> Image.Image:
    m = args.margin
    cap_h = 0
    if caption:
        cap_h = 18 + round(args.width * 0.050) + 10 + round(args.width * 0.038) + 6
    cw, ch = phone.width + 2 * m, phone.height + 2 * m + args.shadow_offset + cap_h
    canvas = Image.new("RGBA", (cw, ch), (0, 0, 0, 0))
    card = args.card or ("paper" if caption else None)
    if card:
        fill = PAPER_CARD if card == "paper" else INK_CARD
        bg = Image.new("RGBA", (cw, ch), (*fill, 255))
        bg.putalpha(rounded_mask((cw, ch), args.card_radius))
        canvas.alpha_composite(bg)
    # Shadow: the phone's silhouette, blurred, in Ink.
    sil = Image.new("L", (cw, ch), 0)
    sil.paste(phone.getchannel("A"), (m, m + args.shadow_offset))
    sil = sil.filter(ImageFilter.GaussianBlur(args.shadow_blur)).point(lambda v: v * args.shadow_opacity // 100)
    shadow = Image.new("RGBA", (cw, ch), (*args.shadow, 0))
    shadow.putalpha(ImageChops.multiply(sil, canvas.getchannel("A")) if card else sil)
    canvas.alpha_composite(shadow)
    canvas.alpha_composite(phone, (m, m))
    if caption:
        d = ImageDraw.Draw(canvas)
        ink, ink2 = ((0x1E, 0x1B, 0x18), (0x5C, 0x54, 0x4A)) if card == "paper" else ((0xEC, 0xE4, 0xD8), (0xC2, 0xB7, 0xA7))
        t_size, s_size = round(args.width * 0.050), round(args.width * 0.038)
        y = phone.height + m + args.shadow_offset + 18
        d.text((cw / 2, y), caption[0], font=font("sans", t_size, 700), fill=ink, anchor="mt")
        d.text((cw / 2, y + t_size + 10), caption[1], font=font("sans", s_size, 400), fill=ink2, anchor="mt")
    return canvas


def save(image: Image.Image, dst: Path, colors: int) -> None:
    if colors > 0:
        # FASTOCTREE keeps the alpha channel; the shadow and the corners stay smooth at 256 colours.
        image = image.quantize(colors=colors, method=Image.Quantize.FASTOCTREE, dither=Image.Dither.FLOYDSTEINBERG)
    image.save(dst, "PNG", optimize=True)


# --------------------------------------------------------------------------------------------------------------------
# Hero showcase (v1.5.4): one reader page in three themes as a before/after split, plus two single-theme phones
# --------------------------------------------------------------------------------------------------------------------

@dataclass(frozen=True)
class Hero:
    name: str                      # written as <out>/<name>.png
    sources: tuple[str, ...]       # raw capture names: three make a split, one is framed as it is
    labels: tuple[str, ...]        # one pill per band of a split
    title_en: str
    sub_en: str
    title_tr: str
    sub_tr: str
    how: str


HEROES: tuple[Hero, ...] = (
    Hero("04-reader-themes", ("raw-reader-paper", "raw-reader-night", "raw-reader-amoled"),
         ("Paper", "Night", "AMOLED"),
         "Reader · 3 Themes", "Paper, Night & AMOLED, synced highlight",
         "Okuyucu · 3 Tema", "Kâğıt, Gece ve AMOLED, eşzamanlı vurgu",
         "the same reader page three times, only the theme changed: Paper, then Night, then AMOLED"),
    Hero("01-now-themes", ("raw-now-paper", "raw-now-night", "raw-now-amoled"),
         ("Paper", "Night", "AMOLED"),
         "Now · 3 App Themes", "Continue reading or listening, daily goal",
         "Şimdi · 3 Uygulama Teması", "Okumaya ve dinlemeye devam, günlük hedef",
         "the same Now tab three times, only the app theme changed: Paper, then Night, then AMOLED"),
    Hero("02-library-night", ("raw-library-night",), (),
         "Library · Night", "Covers, shelves, status filters, mini-player",
         "Kitaplık · Gece", "Kapaklar, raflar, durum filtreleri, mini oynatıcı",
         "Library tab in the Night app theme, as covers, a book playing in the mini-player"),
    Hero("07-voice-cast-amoled", ("raw-voice-cast-amoled",), (),
         "Voice cast · AMOLED", "Optional offline multi-voice audio",
         "Ses kadrosu · AMOLED", "İsteğe bağlı çevrimdışı çok sesli okuma",
         "a play's Voice cast (Listening → Voice cast) in the AMOLED app theme"),
)

DIVIDER = (0xFF, 0xFD, 0xF8)   # the split line and the handle: Paper white, readable on Paper as well as on black
PILL_LIGHT = (0xFA, 0xF6, 0xEF)


def band_cuts(width: int, bands: int) -> list[int]:
    """Band edges in screen px: [0, w/3, 2w/3, w] for three bands, rounded so the bands tile the width exactly."""
    return [round(width * i / bands) for i in range(bands + 1)]


def stitch(shots: list[Image.Image]) -> Image.Image:
    """Band i of the result is band i of shots[i]: left third from the first capture, and so on."""
    if len({s.size for s in shots}) != 1:
        raise ValueError(f"the captures differ in size: {[s.size for s in shots]}")
    w, h = shots[0].size
    cuts = band_cuts(w, len(shots))
    out = Image.new("RGBA", (w, h))
    for i, shot in enumerate(shots):
        out.paste(shot.crop((cuts[i], 0, cuts[i + 1], h)), (cuts[i], 0))
    return out


def pill_metrics(width: int) -> tuple[int, int, int, int]:
    """(font size, pill height, horizontal padding, distance from the screen edge) for a screen [width] px wide."""
    fs = max(11, round(width * 0.031))
    return fs, round(fs * 1.85), round(fs * 0.9), max(10, round(width * 0.035))


Box = tuple[int, int, int, int]


def pill_boxes(screen: Image.Image, cuts: list[int], labels: tuple[str, ...], y0: int) -> list[Box]:
    """Each band's pill, centred in its band, its top edge at [y0]."""
    fs, ph, pad, _ = pill_metrics(screen.width)
    f = font("sans", fs, 700)
    boxes = []
    for i, label in enumerate(labels):
        tw = math.ceil(f.getlength(label))
        x0 = round((cuts[i] + cuts[i + 1]) / 2 - tw / 2 - pad)
        boxes.append((x0, y0, x0 + tw + 2 * pad, y0 + ph))
    return boxes


def pill_top(screen: Image.Image, cuts: list[int], labels: tuple[str, ...], pos: str) -> int:
    """
    The pills' top edge. 'top' and 'bottom' hug that edge of the screen. 'auto' scans the top and bottom fifths for the
    strip where the pills cover the least detail (summed luminance spread under the three pills), so they land in a
    margin or between toolbar rows instead of on the reading text or a button. Ties go to the strip nearer an edge,
    then to the top.
    """
    h = screen.height
    _, ph, _, edge = pill_metrics(screen.width)
    top, bottom = edge, h - edge - ph
    if pos != "auto":
        return top if pos == "top" else bottom
    grey = screen.convert("L")
    zone = round(h * 0.20)
    step = max(2, ph // 6)
    candidates = list(range(top, zone - ph + 1, step)) + list(range(bottom, h - zone - 1, -step))

    def cost(y: int) -> tuple[float, int, bool]:
        detail = sum(ImageStat.Stat(grey.crop(b)).stddev[0] for b in pill_boxes(screen, cuts, labels, y))
        # Rounded, so float noise on two blank strips cannot decide between them.
        return round(detail, 1), min(y - top, bottom - y), y > h / 2

    return min(candidates, key=cost)


def split_overlay(
    screen: Image.Image, cuts: list[int], labels: tuple[str, ...], y0: int, handle_y: float
) -> Image.Image:
    """Dividers, ◀ | ▶ handles and band pills for [screen], drawn SUPERSAMPLE times larger, then reduced."""
    w, h = screen.size
    k = SUPERSAMPLE
    shadow = Image.new("RGBA", (w * k, h * k), (*INK, 0))
    marks = Image.new("RGBA", (w * k, h * k), (0, 0, 0, 0))
    ds, dm = ImageDraw.Draw(shadow), ImageDraw.Draw(marks)
    radius = max(12, round(w * 0.045))
    cy = h * handle_y
    for x in cuts[1:-1]:
        # A 2 px line over a soft Ink shadow: it reads on Paper (by its shadow) and on black (by its light).
        ds.rectangle(((x - 2) * k, 0, (x + 2) * k, h * k), fill=(*INK, 70))
        dm.rectangle(((x - 1) * k, 0, (x + 1) * k - 1, h * k), fill=(*DIVIDER, 235))
        ds.ellipse(((x - radius - 1) * k, (cy - radius + 1) * k, (x + radius + 1) * k, (cy + radius + 3) * k),
                   fill=(*INK, 110))
        dm.ellipse(((x - radius) * k, (cy - radius) * k, (x + radius) * k, (cy + radius) * k),
                   fill=(*DIVIDER, 255), outline=(*INK, 60), width=k)
        th, tw, gap = radius * 0.30, radius * 0.27, radius * 0.24
        for side in (-1, 1):
            tip, base = x + side * (gap + tw), x + side * gap
            dm.polygon([(tip * k, cy * k), (base * k, (cy - th) * k), (base * k, (cy + th) * k)], fill=(*INK, 235))
        dm.rectangle(((x - 0.5) * k, (cy - th * 1.15) * k, (x + 0.5) * k, (cy + th * 1.15) * k), fill=(*INK, 150))
    fs = pill_metrics(w)[0]
    f = font("sans", fs * k, 700)
    for label, box in zip(labels, pill_boxes(screen, cuts, labels, y0)):
        # High contrast against whatever the band shows there: an Ink pill on light pages, a Paper pill on dark ones.
        light_band = ImageStat.Stat(screen.convert("L").crop(box)).mean[0] >= 128
        fill, ink = ((*INK, 215), PILL_LIGHT) if light_band else ((*PILL_LIGHT, 235), INK)
        x0, y0, x1, y1 = (v * k for v in box)
        ds.rounded_rectangle((x0, y0 + k, x1, y1 + 2 * k), radius=(y1 - y0) / 2, fill=(*INK, 60))
        dm.rounded_rectangle((x0, y0, x1, y1), radius=(y1 - y0) / 2, fill=fill)
        dm.text(((x0 + x1) / 2, (y0 + y1) / 2), label, font=f, fill=(*ink, 255), anchor="mm")
    shadow = shadow.filter(ImageFilter.GaussianBlur(2 * k))
    shadow.alpha_composite(marks)
    # BOX averages each k x k block exactly: the pixel-aligned divider stays crisp (no LANCZOS ringing), curves smooth.
    return shadow.resize((w, h), Image.BOX)


def split_screen(shots: list[Image.Image], labels: tuple[str, ...], args: argparse.Namespace) -> Image.Image:
    """The before/after composite: equal vertical bands, dividers with handles at the band edges, a pill per band."""
    if len(labels) != len(shots):
        raise ValueError(f"{len(shots)} bands need {len(shots)} labels, got {list(labels)}")
    screen = stitch(shots)
    cuts = band_cuts(screen.width, len(shots))
    y0 = pill_top(screen, cuts, labels, args.label_pos)
    screen.alpha_composite(split_overlay(screen, cuts, labels, y0, args.handle_y))
    return screen


def frame_heroes(args: argparse.Namespace) -> int:
    """Frames each hero whose captures are all in --raw; a hero still waiting for one keeps its old PNG untouched."""
    framed = waiting = 0
    for hero in HEROES:
        if args.only and hero.name not in args.only:
            continue
        found = [find_capture(args.raw, n) if args.raw.is_dir() else None for n in hero.sources]
        missing = [n for n, path in zip(hero.sources, found) if path is None]
        if missing:
            print(f"{hero.name}: waiting for {', '.join(missing)} in {args.raw}; skipped")
            waiting += 1
            continue
        raws = []
        for path in found:
            with Image.open(path) as im:
                raws.append(im.copy())
        if len({im.size for im in raws}) != 1:
            sizes = ", ".join(f"{path.name} {im.size[0]}x{im.size[1]}" for path, im in zip(found, raws))
            print(f"{hero.name}: the captures must be the same size (one page, three themes): {sizes}", file=sys.stderr)
            return 1
        shots = [prepare(im, args, crop=True) for im in raws]
        screen = split_screen(shots, tuple(args.labels or hero.labels), args) if len(shots) > 1 else shots[0]
        caption = {"en": (hero.title_en, hero.sub_en), "tr": (hero.title_tr, hero.sub_tr)}.get(args.caption or "")
        image = compose(device(screen, args), args, caption)
        dst = args.out / (f"{hero.name}-{args.caption}.png" if args.caption else f"{hero.name}.png")
        save(image, dst, args.colors)
        print(f"{' + '.join(p.name for p in found)} -> {dst}  {image.width}x{image.height}  "
              f"{dst.stat().st_size / 1024:.0f} KB")
        framed += 1
    print(f"{framed} hero phones framed, {waiting} waiting for captures")
    return 0


def print_hero_manifest(raw: Path) -> None:
    print("The README showcase: eight captures make four phones. Capture each with the phone connected over adb:\n")
    for hero in HEROES:
        print(f"{hero.name}.png  {hero.title_en} / {hero.title_tr}")
        print(f"    on screen: {hero.how}")
        for n in hero.sources:
            have = find_capture(raw, n) if raw.is_dir() else None
            state = f"have {have.name}" if have else "missing"
            print(f"    adb exec-out screencap -p > {raw.as_posix()}/{n}.png   [{state}]")
        print()


def print_manifest(raw: Path) -> None:
    print("The nine README screens, in gallery order. Capture each with the phone connected over adb:\n")
    captured = 0
    for s in SCREENS:
        have = find_capture(raw, s.name) if raw.is_dir() else None
        captured += have is not None
        state = f"capture: {have.name}" if have else "no capture yet (a wireframe is used)"
        print(f"{s.name:<17} {s.title_en} / {s.title_tr}  [{state}]")
        print(f"    on screen: {s.how}")
        print(f"    adb exec-out screencap -p > {raw.as_posix()}/{s.name}.png\n")
    print(f"{captured} real captures, {len(SCREENS) - captured} wireframes")


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--raw", default=Path("docs/screenshots/raw"), type=Path, help="folder of captures")
    p.add_argument("--out", default=Path("docs/screenshots/framed"), type=Path, help="folder for framed PNGs")
    p.add_argument("--only", nargs="+", metavar="NAME", help="frame only these screens (e.g. 04-reader-paper)")
    p.add_argument("--list", action="store_true", help="print the nine screens and their adb commands, then stop")
    p.add_argument("--no-placeholders", action="store_true", help="skip screens that have no capture")
    p.add_argument("--caption", choices=("en", "tr"), help="write the title and subtitle under the phone")
    p.add_argument("--card", choices=("paper", "ink"), help="lay the phone on a Paper or Ink card (default: none, "
                   "transparent; captions imply paper)")
    p.add_argument("--width", type=int, default=476, help="screen width in the output, px (default 476)")
    p.add_argument("--crop-top", type=int, default=0, help="capture px to cut from the top (status bar)")
    p.add_argument("--crop-bottom", type=int, default=0, help="capture px to cut from the bottom (navigation bar)")
    p.add_argument("--radius", type=float, default=30, help="screen corner radius, px")
    p.add_argument("--bezel", type=int, default=12, help="frame thickness, px")
    p.add_argument("--margin", type=int, default=30, help="space around the phone for its shadow, px")
    p.add_argument("--card-radius", type=int, default=36, help="card corner radius, px")
    p.add_argument("--shadow", type=hex_rgb, default=hex_rgb("#1E1B18"), help="shadow colour (Ink)")
    p.add_argument("--shadow-opacity", type=int, default=34, help="shadow opacity, percent")
    p.add_argument("--shadow-blur", type=int, default=14, help="shadow blur radius, px")
    p.add_argument("--shadow-offset", type=int, default=10, help="shadow drop, px")
    p.add_argument("--colors", type=int, default=256, help="palette size for the PNG; 0 keeps full colour")
    p.add_argument("--hero", action="store_true", help="frame the README theme showcase instead of the gallery: "
                   "three-theme splits of the reader and the Now tab, Library · Night and Voice cast · AMOLED, from "
                   "the raw-*.png captures")
    p.add_argument("--labels", nargs=3, metavar=("LEFT", "MIDDLE", "RIGHT"),
                   help="hero split: the band pills (default: Paper Night AMOLED)")
    p.add_argument("--label-pos", choices=("auto", "top", "bottom"), default="auto",
                   help="hero split: where the pills sit; auto finds the calmest strip near the top or bottom "
                   "(default)")
    p.add_argument("--handle-y", type=float, default=0.5,
                   help="hero split: height of the ◀ | ▶ handles, as a fraction of the screen (default 0.5, centred)")
    args = p.parse_args(argv)

    if not 0.0 < args.handle_y < 1.0:
        p.error("--handle-y must be between 0 and 1")
    if args.list:
        (print_hero_manifest if args.hero else print_manifest)(args.raw)
        return 0
    names = {h.name for h in HEROES} if args.hero else {s.name for s in SCREENS}
    for n in args.only or ():
        if n not in names:
            p.error(f"unknown screen {n!r}; known: {', '.join(sorted(names))}")

    args.out.mkdir(parents=True, exist_ok=True)
    if args.hero:
        return frame_heroes(args)
    for s in SCREENS:
        if args.only and s.name not in args.only:
            continue
        src = find_capture(args.raw, s.name) if args.raw.is_dir() else None
        if src:
            shot, crop, origin = Image.open(src), True, src.name
        else:
            shot = None if args.no_placeholders else s.wireframe()
            if shot is None:
                why = "placeholders are off" if args.no_placeholders else "it has no wireframe"
                print(f"{s.name}: no capture in {args.raw} and {why}; skipped")
                continue
            crop, origin = False, "wireframe"
        caption = None
        if args.caption == "en":
            caption = (s.title_en, s.sub_en)
        elif args.caption == "tr":
            caption = (s.title_tr, s.sub_tr)
        image = compose(device(prepare(shot, args, crop), args), args, caption)
        dst = args.out / (f"{s.name}-{args.caption}.png" if args.caption else f"{s.name}.png")
        save(image, dst, args.colors)
        print(f"{origin} -> {dst}  {image.width}x{image.height}  {dst.stat().st_size / 1024:.0f} KB")
    return 0


if __name__ == "__main__":
    sys.exit(main())
