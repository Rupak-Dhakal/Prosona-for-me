#!/usr/bin/env python3
"""Tests for frame-screenshots.py. The captures here are flat colours in a temporary folder; nothing in this checkout changes.

Run from the repository root (Python 3, Pillow):

    python3 scripts/test_frame_screenshots.py
"""

from __future__ import annotations

import contextlib
import importlib.util
import io
import sys
import tempfile
import unittest
from pathlib import Path

from PIL import Image

sys.dont_write_bytecode = True  # leave no scripts/__pycache__ behind
_spec = importlib.util.spec_from_file_location("frame_screenshots", Path(__file__).with_name("frame-screenshots.py"))
fs = importlib.util.module_from_spec(_spec)
sys.modules[_spec.name] = fs
_spec.loader.exec_module(fs)

RED, GREEN, BLUE = (200, 30, 30), (30, 160, 60), (30, 60, 200)


class FrameTest(unittest.TestCase):
    def setUp(self) -> None:
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.raw, self.out = Path(folder.name, "raw"), Path(folder.name, "dist")
        self.raw.mkdir()

    def capture(self, name: str, size: tuple[int, int] = (1080, 2340), colour=GREEN) -> Path:
        """A capture with a red status bar (90 px) and a blue navigation bar (60 px)."""
        image = Image.new("RGB", size, colour)
        image.paste(RED, (0, 0, size[0], 90))
        image.paste(BLUE, (0, size[1] - 60, size[0], size[1]))
        path = self.raw / f"{name}.png"
        image.save(path)
        return path

    def capture_all(self) -> None:
        for screen in fs.SCREENS:
            self.capture(screen.name)

    def run_script(self, *args: str) -> tuple[int, str]:
        said = io.StringIO()
        with contextlib.redirect_stdout(said), contextlib.redirect_stderr(said):
            try:
                code = fs.main(["--raw", str(self.raw), "--out", str(self.out), *args])
            except SystemExit as stop:
                code = stop.code if isinstance(stop.code, int) else 1
                said.write("" if isinstance(stop.code, int) else str(stop.code))
        return code, said.getvalue()

    def written(self) -> set[str]:
        return {str(p.relative_to(self.out)) for p in self.out.rglob("*") if p.is_file()}

    def test_the_six_file_names_are_the_agreed_ones(self) -> None:
        self.assertEqual(
            [s.name for s in fs.SCREENS],
            ["01-library-light", "01-library-dark", "02-reader-light", "02-reader-dark", "03-tts-player", "04-themes-fonts"],
        )

    def test_a_full_run_writes_both_sets_and_the_showcases(self) -> None:
        self.capture_all()
        code, said = self.run_script()
        self.assertEqual(code, 0, said)
        names = {f"{s.name}.png" for s in fs.SCREENS}
        self.assertEqual(
            self.written(),
            {f"readme/{n}" for n in names} | {f"play/{n}" for n in names} | {"readme/showcase-light.png", "readme/showcase-dark.png"},
        )

    def test_play_images_are_opaque_1080_by_1920(self) -> None:
        self.capture_all()
        self.run_script("--set", "play")
        for path in (self.out / "play").iterdir():
            with Image.open(path) as image:
                self.assertEqual((image.size, image.mode), ((1080, 1920), "RGB"), path.name)

    def test_readme_images_have_a_clear_background_and_the_untouched_screen(self) -> None:
        self.capture("02-reader-light")
        self.run_script("--set", "readme")
        with Image.open(self.out / "readme/02-reader-light.png") as image:
            rgba = image.convert("RGBA")
            for corner in ((0, 0), (rgba.width - 1, 0), (0, rgba.height - 1)):
                self.assertEqual(rgba.getpixel(corner)[3], 0)
            self.assertEqual(rgba.getpixel((rgba.width // 2, rgba.height // 2)), (*GREEN, 255))

    def test_a_missing_capture_is_named_and_never_drawn(self) -> None:
        self.capture("01-library-light")
        code, said = self.run_script()
        self.assertEqual(code, 1)
        self.assertIn("02-reader-dark.png", said)
        self.assertIn("adb exec-out screencap -p", said)
        self.assertEqual(self.written(), {"readme/01-library-light.png", "play/01-library-light.png"})

    def test_no_captures_at_all_writes_nothing(self) -> None:
        code, _ = self.run_script()
        self.assertEqual(code, 1)
        self.assertFalse(self.out.exists())

    def test_cropping_takes_the_system_bars_off(self) -> None:
        self.capture("01-library-light")
        self.run_script("--crop-top", "90", "--crop-bottom", "60", "--set", "play")
        with Image.open(self.out / "play/01-library-light.png") as image:
            colours = {c for _, c in image.getcolors(1 << 24)}
        self.assertIn(GREEN, colours)
        self.assertFalse({RED, BLUE} & colours, "a system bar is still in the picture")

    def test_a_landscape_or_small_capture_is_refused(self) -> None:
        self.capture("01-library-light", (2340, 1080))
        code, said = self.run_script()
        self.assertEqual(code, 1)
        self.assertIn("portrait", said)
        self.capture("01-library-light", (360, 780))
        code, said = self.run_script()
        self.assertEqual(code, 1)
        self.assertIn("720", said)

    def test_a_crop_that_leaves_nothing_is_refused(self) -> None:
        self.capture("01-library-light")
        code, said = self.run_script("--crop-top", "2300")
        self.assertEqual(code, 1)
        self.assertIn("crop", said)

    def test_the_captures_are_only_read(self) -> None:
        path = self.capture("01-library-light")
        before = path.read_bytes()
        self.run_script("--crop-top", "90")
        self.assertEqual(path.read_bytes(), before)
        self.assertEqual([p.name for p in self.raw.iterdir()], [path.name])

    def test_captions_have_four_to_six_words_and_stay_inside_the_margin(self) -> None:
        for screen in fs.SCREENS:
            words = " ".join(screen.caption).split()
            self.assertTrue(4 <= len(words) <= 6, screen.caption)
            for line in screen.caption:
                left, _, right, _ = fs.caption_font().getbbox(line)
                self.assertLessEqual(right - left, fs.PLAY_SIZE[0] - 2 * fs.PLAY_MARGIN, line)

    def test_two_runs_write_the_same_bytes(self) -> None:
        self.capture("01-library-dark")
        self.run_script()
        first = {n: (self.out / n).read_bytes() for n in self.written()}
        self.run_script()
        self.assertEqual({n: (self.out / n).read_bytes() for n in self.written()}, first)


if __name__ == "__main__":
    unittest.main()
