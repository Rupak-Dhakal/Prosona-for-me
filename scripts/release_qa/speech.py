"""Text to audio, as the app does it: SherpaSupertonicEngine, SherpaPiperEngine, Pcm and CommaBreathStitcher in Python.

The strings, tempo, steps, seed and pauses all come from the app (SpeakTextExportTest); only the calls are repeated here.
"""

from __future__ import annotations

import json
import wave
from dataclasses import dataclass
from pathlib import Path

import numpy as np
import sherpa_onnx

from . import models

_SILENCE = 0.003  # Pcm.SILENCE_THRESHOLD
_PADDING_MS = 20  # Pcm.PADDING_MS
_ENDS = {ord("."), ord("?"), ord("!")}


@dataclass
class Segment:
    """One sentence as heard, without its trailing pause. `raw_calls` are the untrimmed buffers sherpa returned."""

    text: str
    spoken: str
    samples: np.ndarray
    raw_calls: list[np.ndarray]
    comma_pause_ms: int
    gap_ms: int


@dataclass
class Clip:
    lang: str
    engine: str
    voice: int
    probe: str
    sample_rate: int
    segments: list[Segment]

    @property
    def name(self) -> str:
        return f"{self.lang}-{self.engine}-v{self.voice}-{self.probe}"

    def audio(self) -> np.ndarray:
        parts: list[np.ndarray] = []
        for i, segment in enumerate(self.segments):
            parts.append(segment.samples)
            if i < len(self.segments) - 1:
                parts.append(np.zeros(self.sample_rate * segment.gap_ms // 1000, np.float32))
        return np.concatenate(parts) if parts else np.zeros(0, np.float32)


def _trim(samples: np.ndarray, rate: int) -> np.ndarray:
    loud = np.flatnonzero(np.abs(np.nan_to_num(samples)) > _SILENCE)
    if loud.size == 0:
        return np.zeros(0, np.float32)
    pad = rate * _PADDING_MS // 1000
    return samples[max(0, loud[0] - pad) : loud[-1] + 1 + pad]


def _join(parts: list[np.ndarray], rate: int, pause_ms: int) -> np.ndarray:
    parts = [p for p in parts if p.size]
    if not parts:
        return np.zeros(0, np.float32)
    breath = np.zeros(rate * pause_ms // 1000, np.float32)
    out = [parts[0]]
    for part in parts[1:]:
        out += [breath, part]
    return np.concatenate(out)


class _Engine:
    name: str
    sample_rate: int
    voices: int

    def _call(self, text: str, chunk: dict, voice: int) -> np.ndarray:
        raise NotImplementedError

    def speak(self, lang: str, probe: str, chunks: list[dict], voice: int = 0) -> Clip:
        segments = []
        for chunk in chunks:
            raw = [self._call(text, chunk, voice) for text in chunk[self.name]]
            samples = _join([_trim(r, self.sample_rate) for r in raw], self.sample_rate, chunk["commaPauseMs"])
            segments.append(Segment(chunk["display"], " ".join(chunk[self.name]), samples, raw, chunk["commaPauseMs"], chunk["gapMs"]))
        return Clip(lang, self.name, voice, probe, self.sample_rate, segments)


class Supertonic(_Engine):
    name = "supertonic"

    def __init__(self, threads: int) -> None:
        d = models.supertonic()
        find = lambda prefix: str(next(d.glob(f"{prefix}*.onnx")))
        self._tts = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
            supertonic=sherpa_onnx.OfflineTtsSupertonicModelConfig(
                duration_predictor=find("duration_predictor"), text_encoder=find("text_encoder"),
                vector_estimator=find("vector_estimator"), vocoder=find("vocoder"), tts_json=str(d / "tts.json"),
                unicode_indexer=str(d / "unicode_indexer.bin"), voice_style=str(d / "voice.bin"),
            ), num_threads=threads, provider="cpu")))
        self.sample_rate = self._tts.sample_rate
        self.voices = self._tts.num_speakers
        self.lang = "en"

    def _call(self, text: str, chunk: dict, voice: int) -> np.ndarray:
        config = sherpa_onnx.GenerationConfig()
        # "speed" is the planner's tempo; "supertonicSpeeds" is what the app's SupertonicGeneration makes of it, per call.
        speed = chunk["supertonicSpeeds"][chunk["supertonic"].index(text)]
        config.sid, config.speed, config.num_steps = voice, speed, chunk["numSteps"]
        # Assigned whole: `extra` reads back as a copy, so `config.extra["lang"] = ...` changes nothing, and Supertonic
        # then speaks every language as English with a random seed.
        extra = {"lang": self.lang, "seed": str(chunk["seed"])}
        config.extra = extra
        if dict(config.extra) != extra:
            raise RuntimeError(f"sherpa-onnx dropped {extra}: it holds {dict(config.extra)}")
        return np.asarray(self._tts.generate(text, config).samples, np.float32)

    def speak(self, lang: str, probe: str, chunks: list[dict], voice: int = 0) -> Clip:
        self.lang = lang
        return super().speak(lang, probe, chunks, voice)


class Piper(_Engine):
    name = "piper"

    def __init__(self, lang: str, espeak_voice: str, phonemizer: models.Phonemizer, threads: int) -> None:
        d = models.piper(lang)
        self._tts = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
            vits=sherpa_onnx.OfflineTtsVitsModelConfig(model=str(next(d.glob("*.onnx"))), tokens=str(d / "tokens.txt")),
            num_threads=threads, provider="cpu")))
        self.sample_rate = self._tts.sample_rate
        self.voices = max(1, self._tts.num_speakers)
        self._voice = self._tts.lang or espeak_voice
        self._phonemize = phonemizer
        # ModelManifest.Eco.readsLetters: this voice gets the app's PiperLetters instead of espeak's phonemes.
        config = json.loads(next(d.glob("*.onnx.json")).read_text(encoding="utf-8"))
        self._letters = config.get("phoneme_type") == "text"

    @staticmethod
    def _sentences(raw: list[list[int]]) -> list[list[int]]:
        """PiperSentences.prepare: a fragment without an end mark is joined to the next one."""
        out: list[list[int]] = []
        pending: list[int] | None = None
        for sentence in raw:
            if not sentence:
                continue
            joined = [*pending, ord(" "), *sentence] if pending else list(sentence)
            if joined[-1] in _ENDS:
                out.append(joined)
                pending = None
            else:
                pending = joined
        return out + [pending] if pending else out

    def _call(self, text: str, chunk: dict, voice: int) -> np.ndarray:
        parts = []
        if self._letters:
            sentences = [[ord(c) for c in s] for s in chunk["piperLetters"][chunk["piper"].index(text)]]
        else:
            sentences = self._sentences(self._phonemize(text, self._voice))
        for sentence in sentences:
            config = sherpa_onnx.GenerationConfig()
            config.sid, config.speed = voice, chunk["speed"]
            config.phoneme_codepoints = [sentence]
            parts.append(np.asarray(self._tts.generate("", config).samples, np.float32))
        return np.concatenate(parts) if parts else np.zeros(0, np.float32)


def write_wav(path: Path, samples: np.ndarray, rate: int) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(path), "wb") as out:
        out.setnchannels(1)
        out.setsampwidth(2)
        out.setframerate(rate)
        out.writeframes((np.clip(np.nan_to_num(samples), -1, 1) * 32767).astype("<i2").tobytes())
