#!/usr/bin/env python3
"""Tests that the release QA harness really hands sherpa-onnx the language and the seed.

Run from the repository root (needs scripts/release_qa/requirements.txt; downloads no model):

    python3 scripts/test_release_qa_speech.py
"""

from __future__ import annotations

import sys
import unittest
from pathlib import Path
from unittest import mock

sys.dont_write_bytecode = True  # leave no scripts/__pycache__ behind
sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from scripts.release_qa import corpus, speech  # noqa: E402

CHUNK = {"speed": 0.6, "supertonic": ["other", "text"], "supertonicSpeeds": [0.7, 0.96], "numSteps": 5, "seed": 42}


class RecordingTts:
    """Stands in for the native engine and keeps what each call was given."""

    def __init__(self) -> None:
        self.calls: list[tuple[str, object]] = []

    def generate(self, text: str, config: object) -> mock.Mock:
        self.calls.append((text, config))
        return mock.Mock(samples=[0.0])


class ForgetfulConfig:
    """A sherpa-onnx whose `extra` is a copy even when the whole map is assigned."""

    extra = property(lambda self: {}, lambda self, value: None)


class SupertonicConfigTest(unittest.TestCase):
    def engine(self) -> speech.Supertonic:
        engine = speech.Supertonic.__new__(speech.Supertonic)  # no model: only the call's settings are under test
        engine._tts = RecordingTts()
        engine.lang = "en"
        return engine

    def test_every_language_and_the_seed_reach_the_engine(self) -> None:
        engine = self.engine()
        for lang in corpus.LANGUAGES:
            engine.lang = lang
            engine._call("text", CHUNK, 3)
            config = engine._tts.calls[-1][1]
            self.assertEqual({"lang": lang, "seed": "42"}, dict(config.extra))
            self.assertEqual((3, 5), (config.sid, config.num_steps))
            self.assertAlmostEqual(0.96, config.speed, places=5)

    def test_a_dropped_write_stops_the_sweep(self) -> None:
        engine = self.engine()
        with mock.patch.object(speech.sherpa_onnx, "GenerationConfig", ForgetfulConfig):
            with self.assertRaisesRegex(RuntimeError, "dropped"):
                engine._call("text", CHUNK, 0)
        self.assertEqual([], engine._tts.calls)


if __name__ == "__main__":
    unittest.main()
