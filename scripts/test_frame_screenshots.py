#!/usr/bin/env python3
"""Tests for the README hero mode of frame_screenshots.py, on synthetic captures only (nothing is written to the repo).

Run from the repository root (Python 3 and Pillow):

    python3 scripts/test_frame_screenshots.py
"""

from __future__ import annotations

import argparse
import contextlib
import io
import sys
import tempfile
import unittest
from pathlib import Path

from PIL import Image, ImageDraw, ImageStat

sys.path.insert(0, str(Path(__file__).resolve().parent))
import frame_screenshots as fs  # noqa: E402

W, H = 1220, 2712                       # the phone the README captures come from
CROP_TOP, CROP_BOTTOM = 130, 140
PAPER, NIGHT, AMOLED = (0xFA, 0xF6, 0xEF), (0x1C, 0x19, 0x15), (0x00, 0x00, 0x00)
TEXT = {PAPER: (0x23, 0x1F, 0x1A), NIGHT: (0xE8, 0xDF, 0xD2), AMOLED: (0xD9, 0xD0, 0xC3)}
CALM_TOP = (CROP_TOP + 40, CROP_TOP + 260)  # capture rows left empty under the status bar: where the pills belong
TEXT_ROWS = range(CROP_TOP + 300, H - CROP_BOTTOM - 120, 64)


def capture(bg: tuple[int, int, int], size: tuple[int, int] = (W, H)) -> Image.Image:
    """A fake reader page: status bar, an empty top margin, then 'lines of text' as bars down to the bottom."""
    im = Image.new("RGB", size, bg)
    d = ImageDraw.Draw(im)
    d.rectangle((0, 0, size[0], CROP_TOP - 1), fill=(90, 90, 90))                 # status bar, cropped away
    d.rectangle((0, size[1] - CROP_BOTTOM, size[0], size[1]), fill=(90, 90, 90))  # navigation bar, cropped away
    for y in TEXT_ROWS:
        for x in range(60, size[0] - 60, 140):
            d.rectangle((x, y, x + 110, y + 26), fill=TEXT[bg])
    return im


def args(**over) -> argparse.Namespace:
    base = dict(width=476, crop_top=CROP_TOP, crop_bottom=CROP_BOTTOM, label_pos="auto", handle_y=0.5)
    base.update(over)
    return argparse.Namespace(**base)


def lum(px) -> float:
    return 0.299 * px[0] + 0.587 * px[1] + 0.114 * px[2]


def run(*argv: str) -> int:
    with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
        return fs.main(list(argv))


class SplitScreenTest(unittest.TestCase):
    def setUp(self) -> None:
        a = args()
        self.shots = [fs.prepare(capture(bg), a, crop=True) for bg in (PAPER, NIGHT, AMOLED)]
        self.screen = fs.split_screen([s.copy() for s in self.shots], ("Paper", "Night", "AMOLED"), a)
        self.w, self.h = self.screen.size
        self.cuts = fs.band_cuts(self.w, 3)
        # A screen row between two text bars, well away from the handles (centre) and the pills (top).
        first = (TEXT_ROWS[-3] + 40 - CROP_TOP) * self.w / W
        self.gap_y = round(first)

    def test_three_equal_bands_in_order(self) -> None:
        self.assertEqual(self.shots[0].size, self.screen.size)
        self.assertEqual([0, 159, 317, 476], self.cuts)
        for i, bg in enumerate((PAPER, NIGHT, AMOLED)):
            x = (self.cuts[i] + self.cuts[i + 1]) // 2
            px = self.screen.getpixel((x, self.gap_y))
            self.assertTrue(all(abs(a - b) <= 3 for a, b in zip(px[:3], bg)), f"band {i} at x={x}: {px} != {bg}")

    def test_dividers_are_crisp_light_lines_at_the_thirds(self) -> None:
        for cut in self.cuts[1:-1]:
            for x in (cut - 1, cut):
                self.assertGreater(lum(self.screen.getpixel((x, self.gap_y))), 225, f"divider pixel x={x}")
            # Right of the line is a dark band again within a few px: a crisp line, not a smear.
            self.assertLess(lum(self.screen.getpixel((cut + 5, self.gap_y))), 60, f"right of divider at {cut}")

    def test_handles_are_round_with_dark_arrows(self) -> None:
        cy = round(self.h * 0.5)
        radius = max(12, round(self.w * 0.045))
        for cut in self.cuts[1:-1]:
            # Light disc above and below the arrows, inside the circle; dark beyond it in the Night/AMOLED band.
            self.assertGreater(lum(self.screen.getpixel((cut + radius // 2, cy - radius // 2 - 2))), 200)
            self.assertLess(lum(self.screen.getpixel((cut + radius + 6, cy - radius))), 60)
            # The ◀ and ▶ glyphs: dark pixels left and right of the centre line.
            for side in (-1, 1):
                x = round(cut + side * radius * (0.24 + 0.27 * 0.4))
                self.assertLess(lum(self.screen.getpixel((x, cy))), 110, f"arrow at x={x}")

    def test_pills_contrast_with_their_band_and_sit_in_the_calm_margin(self) -> None:
        # Placement is decided on the bare stitched page (the finished screen already has the pills on it).
        y0 = fs.pill_top(fs.stitch(self.shots), self.cuts, ("Paper", "Night", "AMOLED"), "auto")
        lo, hi = ((v - CROP_TOP) * self.w / W for v in CALM_TOP)
        self.assertTrue(lo <= y0 and y0 + fs.pill_metrics(self.w)[1] <= hi, f"pills at y={y0}, calm strip {lo}..{hi}")
        boxes = fs.pill_boxes(self.screen, self.cuts, ("Paper", "Night", "AMOLED"), y0)
        for i, box in enumerate(boxes):
            self.assertTrue(self.cuts[i] < box[0] and box[2] < self.cuts[i + 1], f"pill {i} leaves its band: {box}")
            stat = ImageStat.Stat(self.screen.convert("L").crop(box))
            self.assertGreater(stat.stddev[0], 20, f"pill {i} has no visible label")
        paper_pill = ImageStat.Stat(self.screen.convert("L").crop(boxes[0])).median[0]
        night_pill = ImageStat.Stat(self.screen.convert("L").crop(boxes[1])).median[0]
        self.assertLess(paper_pill, 110, "an Ink pill on the Paper band")
        self.assertGreater(night_pill, 150, "a Paper pill on the Night band")

    def test_labels_must_match_the_bands(self) -> None:
        with self.assertRaises(ValueError):
            fs.split_screen([s.copy() for s in self.shots], ("Paper", "Night"), args())

    def test_captures_of_different_sizes_are_refused(self) -> None:
        odd = fs.prepare(capture(AMOLED, (1080, 2400)), args(), crop=True)
        with self.assertRaises(ValueError):
            fs.stitch([self.shots[0], self.shots[1], odd])


class HeroModeTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        root = Path(self.tmp.name)
        self.raw, self.out = root / "raw", root / "framed"
        self.raw.mkdir()
        self.out.mkdir()

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def write_all_eight(self) -> None:
        for name, bg in (("raw-reader-paper", PAPER), ("raw-reader-night", NIGHT), ("raw-reader-amoled", AMOLED),
                         ("raw-now-paper", PAPER), ("raw-now-night", NIGHT), ("raw-now-amoled", AMOLED),
                         ("raw-library-night", NIGHT), ("raw-voice-cast-amoled", AMOLED)):
            capture(bg).save(self.raw / f"{name}.png")

    def hero(self) -> int:
        return run("--hero", "--raw", str(self.raw), "--out", str(self.out),
                   "--crop-top", str(CROP_TOP), "--crop-bottom", str(CROP_BOTTOM))

    def test_one_command_frames_four_phones_like_the_gallery(self) -> None:
        self.write_all_eight()
        self.assertEqual(0, self.hero())
        capture(PAPER).save(self.raw / "01-now.png")
        self.assertEqual(0, run("--raw", str(self.raw), "--out", str(self.out), "--only", "01-now",
                                "--crop-top", str(CROP_TOP), "--crop-bottom", str(CROP_BOTTOM)))
        with Image.open(self.out / "01-now.png") as gallery:
            gallery_size = gallery.size
        for name in ("04-reader-themes", "01-now-themes", "02-library-night", "07-voice-cast-amoled"):
            with Image.open(self.out / f"{name}.png") as im:
                self.assertEqual("PNG", im.format)
                self.assertEqual(gallery_size, im.size, f"{name}: same bezel and shadow box as the gallery")
                self.assertEqual((564, 1047), im.size)
                rgba = im.convert("RGBA")
                self.assertEqual(0, rgba.getpixel((0, 0))[3], "transparent around the shadow")
                self.assertEqual(255, rgba.getpixel((im.width // 2, im.height // 2))[3], "an opaque screen")

    def test_a_hero_waiting_for_captures_keeps_its_old_png(self) -> None:
        self.write_all_eight()
        (self.raw / "raw-reader-amoled.png").unlink()
        old = self.out / "04-reader-themes.png"
        old.write_bytes(b"existing framed image")
        self.assertEqual(0, self.hero())
        self.assertEqual(b"existing framed image", old.read_bytes())
        self.assertTrue((self.out / "01-now-themes.png").is_file())
        self.assertTrue((self.out / "02-library-night.png").is_file())
        self.assertTrue((self.out / "07-voice-cast-amoled.png").is_file())

    def test_split_captures_of_different_sizes_fail(self) -> None:
        self.write_all_eight()
        capture(AMOLED, (1080, 2400)).save(self.raw / "raw-reader-amoled.png")
        self.assertEqual(1, self.hero())
        self.assertFalse((self.out / "04-reader-themes.png").exists())


if __name__ == "__main__":
    unittest.main(verbosity=2)
