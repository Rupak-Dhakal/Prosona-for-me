#!/usr/bin/env python3
"""Frames real phone captures for the README and for Google Play.

Reads the six captures in docs/screenshots/raw/ and writes two sets to docs/screenshots/dist/:

    readme/   each screen in a plain phone frame on a clear background, and a light and a dark pair for <picture>
    play/     1080x1920, a short caption above the framed screen

A capture that is missing is reported, never drawn. Run from the repository root (Python 3 and Pillow):

    python3 scripts/frame-screenshots.py --list
    python3 scripts/frame-screenshots.py --crop-top 130 --crop-bottom 140

docs/screenshots/README.md says how to take the captures.
"""

from __future__ import annotations

import argparse
import functools
import sys
from dataclasses import dataclass
from pathlib import Path

try:
    from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont
except ImportError:
    sys.exit("frame-screenshots.py needs Pillow. Install it with: python3 -m pip install Pillow")

ROOT = Path(__file__).resolve().parent.parent
RAW = ROOT / "docs/screenshots/raw"
DIST = ROOT / "docs/screenshots/dist"
CAPTION_FONT = ROOT / "app/src/main/res/font/literata_semibold.ttf"

Colour = tuple[int, int, int]

# The app's own Paper and Night colours, one step darker and lighter so the screen stands clear of the page.
PAPER: Colour = (236, 228, 214)
INK: Colour = (38, 34, 29)
BODY: Colour = (27, 25, 22)
RIM: Colour = (104, 97, 87)

MIN_WIDTH = 720
README_SCREEN_WIDTH = 480
SHOWCASE_SCREEN_WIDTH = 560
PLAY_SIZE = (1080, 1920)
PLAY_MARGIN = 80
PLAY_SCREEN_BOX = (760, 1440)
PLAY_CAPTION_CENTRE = 210
CAPTION_SIZE = 80
CAPTION_LEADING = 96
SMOOTH = 4  # masks are drawn this much larger, then reduced


@dataclass(frozen=True)
class Screen:
    name: str
    shows: str
    caption: tuple[str, str]
    dark: bool = False


SCREENS: tuple[Screen, ...] = (
    Screen("01-library-light", "Library tab, Paper app theme, as covers", ("Your EPUBs", "and PDFs, together")),
    Screen("01-library-dark", "the same Library tab, Night app theme", ("Paper, Night", "and AMOLED themes"), dark=True),
    Screen("02-reader-light", "a page of a book, Paper reader theme", ("Pages set", "like a book")),
    Screen("02-reader-dark", "the same page, Night reader theme", ("Dark pages", "for late reading"), dark=True),
    Screen("03-tts-player", "the reader in Listen mode, playing", ("Listen offline", "with local voices")),
    Screen("04-themes-fonts", "the Text & theme sheet over a page", ("Fourteen fonts,", "five reader themes")),
)
SHOWCASES: dict[str, tuple[str, ...]] = {
    "showcase-light": ("01-library-light", "02-reader-light"),
    "showcase-dark": ("01-library-dark", "02-reader-dark"),
}


class CaptureError(Exception):
    """A capture that cannot be framed; the message says what to do."""


@functools.cache
def caption_font() -> ImageFont.FreeTypeFont:
    return ImageFont.truetype(str(CAPTION_FONT), CAPTION_SIZE)


def rounded_mask(size: tuple[int, int], radius: float) -> Image.Image:
    big = Image.new("L", (size[0] * SMOOTH, size[1] * SMOOTH), 0)
    ImageDraw.Draw(big).rounded_rectangle((0, 0, big.width - 1, big.height - 1), radius * SMOOTH, fill=255)
    return big.resize(size, Image.Resampling.LANCZOS)


def load(path: Path, crop_top: int, crop_bottom: int) -> Image.Image:
    with Image.open(path) as opened:
        image = opened.convert("RGB")
    if image.width >= image.height:
        raise CaptureError(f"{path.name} is {image.width}x{image.height}: hold the phone upright, the capture must be portrait")
    if image.width < MIN_WIDTH:
        raise CaptureError(f"{path.name} is {image.width} px wide: it needs at least {MIN_WIDTH}, so capture it on the phone itself")
    if image.height - crop_top - crop_bottom < image.width:
        raise CaptureError(f"{path.name} is {image.height} px tall: --crop-top and --crop-bottom crop too much of it")
    return image.crop((0, crop_top, image.width, image.height - crop_bottom))


def phone(capture: Image.Image, screen_width: int) -> Image.Image:
    """The capture, resized and otherwise untouched, in a plain dark body with a thin rim that shows on dark pages."""
    screen = capture.resize((screen_width, round(capture.height * screen_width / capture.width)), Image.Resampling.LANCZOS)
    bezel, rim = max(6, round(screen_width * 0.022)), max(1, round(screen_width / 320))
    radius = screen_width * 0.085
    size = (screen.width + 2 * (bezel + rim), screen.height + 2 * (bezel + rim))
    body = Image.new("RGBA", size, (*RIM, 255))
    inner = (size[0] - 2 * rim, size[1] - 2 * rim)
    body.paste(Image.new("RGBA", inner, (*BODY, 255)), (rim, rim), rounded_mask(inner, radius + bezel))
    body.paste(screen, (rim + bezel, rim + bezel), rounded_mask(screen.size, radius))
    body.putalpha(rounded_mask(size, radius + bezel + rim))
    return body


def grounded(devices: list[Image.Image], gap: int, canvas: tuple[int, int] | None = None, top: int | None = None) -> Image.Image:
    """Phones side by side on a clear canvas, each with a wide soft shadow below it and a tight one where it rests."""
    width = devices[0].width
    pad = round(width * 0.09)
    row = sum(d.width for d in devices) + gap * (len(devices) - 1)
    height = max(d.height for d in devices)
    size = canvas or (row + 2 * pad, height + round(pad * 2.2))
    top = pad if top is None else top
    sheet = Image.new("RGBA", size, (0, 0, 0, 0))
    x = (size[0] - row) // 2
    places = []
    for device in devices:
        places.append((device, x))
        x += device.width + gap
    shade = Image.new("L", size, 0)
    for drop, blur, strength in ((0.045, 0.040, 0.30), (0.012, 0.010, 0.28)):
        layer = Image.new("L", size, 0)
        for device, left in places:
            layer.paste(device.getchannel("A").point(lambda a, s=strength: round(a * s)), (left, top + round(width * drop)))
        shade = ImageChops.lighter(shade, layer.filter(ImageFilter.GaussianBlur(width * blur)))
    sheet.putalpha(shade)
    for device, left in places:
        sheet.alpha_composite(device, (left, top))
    return sheet


def play_image(screen: Screen, capture: Image.Image) -> Image.Image:
    ground, ink = (INK, (242, 234, 220)) if screen.dark else (PAPER, (34, 30, 25))
    page = Image.new("RGBA", PLAY_SIZE, (*ground, 255))
    box = PLAY_SCREEN_BOX
    width = min(box[0], round(box[1] * capture.width / capture.height))
    device = phone(capture, width)
    page.alpha_composite(grounded([device], 0, PLAY_SIZE, PLAY_SIZE[1] - device.height - PLAY_MARGIN))
    draw = ImageDraw.Draw(page)
    first = PLAY_CAPTION_CENTRE - CAPTION_LEADING * (len(screen.caption) - 1) / 2
    for index, line in enumerate(screen.caption):
        draw.text((PLAY_SIZE[0] / 2, first + index * CAPTION_LEADING), line, font=caption_font(), fill=ink, anchor="mm")
    return page.convert("RGB")


def save(image: Image.Image, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path, optimize=True)
    try:
        shown = path.relative_to(ROOT)
    except ValueError:
        shown = path
    print(f"  {shown}  {image.width}x{image.height}  {path.stat().st_size // 1024} KB")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Frame real captures for the README and Google Play. Missing screens are reported, never drawn.")
    parser.add_argument("--set", choices=("readme", "play", "all"), default="all", help="which set to write (default: all)")
    parser.add_argument("--crop-top", type=int, default=0, metavar="PX", help="cut the status bar: capture pixels to drop from the top")
    parser.add_argument("--crop-bottom", type=int, default=0, metavar="PX", help="cut the navigation bar: capture pixels to drop from the bottom")
    parser.add_argument("--raw", type=Path, default=RAW, help="folder with the captures")
    parser.add_argument("--out", type=Path, default=DIST, help="folder for the framed images")
    parser.add_argument("--list", action="store_true", help="show which captures are there, and stop")
    args = parser.parse_args(argv)
    if args.crop_top < 0 or args.crop_bottom < 0:
        parser.error("--crop-top and --crop-bottom cannot be negative")

    missing = [s for s in SCREENS if not (args.raw / f"{s.name}.png").is_file()]
    if args.list:
        for screen in SCREENS:
            print(f"{'missing' if screen in missing else 'ready  '}  {screen.name}.png  {screen.shows}")
        return 0

    try:
        captures = {
            s.name: load(args.raw / f"{s.name}.png", args.crop_top, args.crop_bottom) for s in SCREENS if s not in missing
        }
    except CaptureError as error:
        sys.exit(str(error))

    if captures and args.set in ("readme", "all"):
        print("README set")
        for name, capture in captures.items():
            save(grounded([phone(capture, README_SCREEN_WIDTH)], 0), args.out / "readme" / f"{name}.png")
        for name, parts in SHOWCASES.items():
            if all(part in captures for part in parts):
                devices = [phone(captures[part], SHOWCASE_SCREEN_WIDTH) for part in parts]
                save(grounded(devices, round(SHOWCASE_SCREEN_WIDTH * 0.14)), args.out / "readme" / f"{name}.png")
    if captures and args.set in ("play", "all"):
        print("Google Play set")
        for screen in SCREENS:
            if screen.name in captures:
                save(play_image(screen, captures[screen.name]), args.out / "play" / f"{screen.name}.png")

    if missing:
        print(f"\n{len(missing)} of {len(SCREENS)} captures are missing, so nothing was written for them:", file=sys.stderr)
        for screen in missing:
            print(f"  {screen.name}.png: open {screen.shows}, then run", file=sys.stderr)
            print(f"    adb exec-out screencap -p > {(RAW / screen.name).relative_to(ROOT)}.png", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
