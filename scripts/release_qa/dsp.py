"""Deterministic checks on the audio itself. Same input, same verdict: no model, no randomness."""

from __future__ import annotations

import unicodedata

import numpy as np

from .speech import Clip, Segment

FRAME_MS = 10
# Quieter than this under the clip's own loud level counts as silence.
SILENCE_DB = 35.0
MIN_SECONDS = 0.35
MAX_STALL_MS = 1000
MAX_SILENT_SHARE = 0.45
MIN_COMMA_PAUSE_MS = 50
CLIP_LEVEL = 0.999
MAX_CLIPPED_SHARE = 0.002
CLIP_RUN = 12
MIN_LOUD_RMS = 0.01
# Speech keeps its energy in formants; white noise has a flatness near 0.56 in every frame.
MAX_FLATNESS = 0.30
CUT_OFF_DB = 8.0
# Letters a second at the app's default pace. Devanagari and Arabic write few or no vowels, so they carry more per letter.
RATE = {"default": (7.0, 24.0), "hi": (5.0, 20.0), "ar": (5.0, 20.0), "vi": (6.0, 22.0)}
_INNER_MARKS = ",;:،؛"


def letters(text: str) -> int:
    """How much there is to say. A digit the voice reads itself is a word of about four letters."""
    return sum({"L": 1, "N": 4}.get(unicodedata.category(c)[0], 0) for c in text)


def _levels(samples: np.ndarray, rate: int) -> np.ndarray:
    """RMS of each 10 ms frame."""
    n = rate * FRAME_MS // 1000
    frames = samples[: samples.size // n * n].reshape(-1, n)
    return np.sqrt(np.mean(frames.astype(np.float64) ** 2, axis=1)) if frames.size else np.zeros(0)


def _loud_level(levels: np.ndarray) -> float:
    return float(np.percentile(levels, 90)) if levels.size else 0.0


def _runs(mask: np.ndarray) -> list[tuple[int, int]]:
    edges = np.flatnonzero(np.diff(np.concatenate([[0], mask.astype(np.int8), [0]])))
    return list(zip(edges[::2].tolist(), edges[1::2].tolist()))


def _flatness(samples: np.ndarray, rate: int) -> float:
    """Median spectral flatness of the loud frames, 100 Hz to 8 kHz."""
    n = 1024 if rate > 30000 else 512
    if samples.size < n * 4:
        return 0.0
    frames = np.lib.stride_tricks.sliding_window_view(samples, n)[:: n // 2]
    rms = np.sqrt(np.mean(frames**2, axis=1))
    frames = frames[rms > np.percentile(rms, 90) * 0.3] * np.hanning(n)
    freq = np.fft.rfftfreq(n, 1 / rate)
    power = np.abs(np.fft.rfft(frames, axis=1))[:, (freq > 100) & (freq < 8000)] ** 2 + 1e-12
    return float(np.median(np.exp(np.mean(np.log(power), axis=1)) / np.mean(power, axis=1)))


def _segment(segment: Segment, lang: str, rate: int) -> list[str]:
    x = segment.samples
    where = f"“{segment.text[:40]}”"
    if any(not np.isfinite(r).all() for r in segment.raw_calls):
        return [f"broken samples (NaN) in {where}"]
    empty = [i for i, r in enumerate(segment.raw_calls) if not np.any(np.abs(r) > 0.003)]
    if x.size == 0 or empty:
        return [f"empty audio for {where}"]
    found = []
    seconds = x.size / rate
    if seconds < MIN_SECONDS:
        found.append(f"truncated: {seconds:.2f} s for {where}")
    levels = _levels(x, rate)
    loud = _loud_level(levels)
    if loud < MIN_LOUD_RMS:
        found.append(f"nearly silent: level {loud:.4f} in {where}")
    silent = levels < loud * 10 ** (-SILENCE_DB / 20)
    gaps = [(b - a) * FRAME_MS for a, b in _runs(silent) if a > 0 and b < silent.size]
    if gaps and max(gaps) > MAX_STALL_MS:
        found.append(f"stall of {max(gaps)} ms inside {where}")
    if silent.mean() > MAX_SILENT_SHARE:
        found.append(f"{silent.mean():.0%} silence in {where}")
    # Speech has to die away. A buffer that stops at full voice was cut.
    for raw in segment.raw_calls:
        tail = np.sqrt(np.mean(raw[-rate // 100 :] ** 2))
        if tail > loud * 10 ** (-CUT_OFF_DB / 20):
            found.append(f"cut off at full voice in {where}")
    clipped = np.abs(x) >= CLIP_LEVEL
    longest = max((b - a for a, b in _runs(clipped)), default=0)
    if clipped.mean() > MAX_CLIPPED_SHARE or longest >= CLIP_RUN:
        found.append(f"clipping: {clipped.mean():.2%} of samples, longest run {longest}, in {where}")
    flatness = _flatness(x, rate)
    if flatness > MAX_FLATNESS:
        found.append(f"static: spectral flatness {flatness:.2f} in {where}")
    low, high = RATE.get(lang, RATE["default"])
    pace = letters(segment.spoken) / max(0.1, seconds - silent.sum() * FRAME_MS / 1000)
    if not low <= pace <= high:
        found.append(f"speaking rate {pace:.1f} letters/s (expected {low:.0f}–{high:.0f}) in {where}")
    return found


def inner_pause_ms(segment: Segment, rate: int) -> int:
    """The longest quiet stretch inside a sentence."""
    levels = _levels(segment.samples, rate)
    silent = levels < _loud_level(levels) * 10 ** (-25 / 20)
    return max(((b - a) * FRAME_MS for a, b in _runs(silent) if a > 0 and b < silent.size), default=0)


def check(clip: Clip, sentences: int | None = None) -> list[str]:
    found = [f for s in clip.segments for f in _segment(s, clip.lang, clip.sample_rate)]
    if sentences is not None and len(clip.segments) != sentences:
        found.append(f"{len(clip.segments)} sentences where the punctuation makes {sentences}: a pause is missing or invented")
    if clip.probe == "punctuation":
        for s in clip.segments:
            marks = sum(c in _INNER_MARKS for c in s.text[:-1])
            pause = inner_pause_ms(s, clip.sample_rate)
            if s is clip.segments[-1] and marks and pause < MIN_COMMA_PAUSE_MS:
                found.append(f"no pause at the comma: longest is {pause} ms in “{s.text[:60]}”")
    return found
