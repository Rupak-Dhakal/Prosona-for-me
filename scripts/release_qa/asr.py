"""Round trip: speech back to text in the target language, against what a listener should have heard."""

from __future__ import annotations

import re
import unicodedata
from pathlib import Path

import numpy as np

from . import models
from .corpus import Probe

# Character error rate a clip may have. Whisper itself is less sure of the languages in the lower rows, so a limit made for
# English would fail good speech there. These are limits for whisper large-v3-turbo.
MAX_CER = {
    **dict.fromkeys("en es de fr it pt nl".split(), 0.12),
    **dict.fromkeys("tr pl ru uk cs sv id vi ro hu fi da hr".split(), 0.18),
    **dict.fromkeys("ar hi".split(), 0.25),
}


# The Hugging Face commit the limits were checked with; any other model takes its newest one.
REVISIONS = {"large-v3-turbo": "0a363e9161cbc7ed1431c9597a8ceaf0c4f78fcf"}


def cer_limit(probe: Probe) -> float:
    return MAX_CER[probe.lang]


def normalize(text: str, lang: str) -> str:
    """Only what can be heard: no case, punctuation, or spelling a listener could not tell apart."""
    text = unicodedata.normalize("NFKC", text).lower()
    if lang == "ar":
        text = "".join(c for c in unicodedata.normalize("NFD", text) if not unicodedata.combining(c))
        text = text.translate(str.maketrans("أإآٱىة", "اااايه", "ـ"))
    if lang == "hi":
        # Nukta letters and chandrabindu/anusvara are written interchangeably.
        text = unicodedata.normalize("NFD", text).replace("\u093c", "").replace("\u0901", "\u0902")
    if lang == "ru":
        text = text.replace("ё", "е")
    if lang == "ro":
        text = text.replace("ş", "ș").replace("ţ", "ț")
    text = "".join(str(unicodedata.digit(c)) if unicodedata.category(c) == "Nd" else c for c in text)
    text = re.sub(r"(?<=\w)['’ʼ`](?=\w)", "", text)
    keep = (c if unicodedata.category(c)[0] in "LNM" else " " for c in text)
    return " ".join("".join(keep).split())


def canonical(text: str, probe: Probe) -> str:
    """Rewrites every accepted form of a number or abbreviation to its first, written one."""
    out = f" {normalize(text, probe.lang)} "
    for group in probe.same:
        first = normalize(group[0], probe.lang)
        for form in sorted((normalize(g, probe.lang) for g in group), key=len, reverse=True):
            # Whisper may write a compound number with or without its spaces.
            pattern = r"\s?".join(map(re.escape, form.replace(" ", "")))
            # Arabic writes "and" onto the next word.
            joined = "(و?)" if probe.lang == "ar" else "()"
            out = re.sub(rf"(?<=\s){joined}{pattern}(?=\s)", rf"\g<1> {first}", out)
    return " ".join(out.split())


def _distance(a: list[str] | str, b: list[str] | str) -> int:
    row = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        previous, row[0] = row[0], i
        for j, y in enumerate(b, 1):
            previous, row[j] = row[j], min(row[j] + 1, row[j - 1] + 1, previous + (x != y))
    return row[-1]


# "To be continued": what Whisper adds to Russian that ends in silence, learnt from subtitles.
_INVENTED = re.compile(r"\s*Продолжение следует\W*$")


def score(heard: str, probe: Probe) -> tuple[float, float, list[str]]:
    """(CER, WER, numbers that were not heard)."""
    want, got = canonical(probe.text, probe), canonical(_INVENTED.sub("", heard), probe)
    # Whisper sometimes writes a clip out twice. Speech that really repeats is twice as long, which the rate check catches.
    words = got.split()
    half = len(words) // 2
    if half > 2 and words[:half] == words[half:]:
        got = " ".join(words[:half])
    # Spaces are not audible: a compound written apart is no error for the character rate.
    cer = _distance(want.replace(" ", ""), got.replace(" ", "")) / max(1, len(want.replace(" ", "")))
    wer = _distance(want.split(), got.split()) / max(1, len(want.split()))
    return cer, wer, [m for m in probe.must if not _heard(normalize(m, probe.lang), got)]


def _heard(wanted: str, got: str) -> bool:
    if re.search(rf"(?<!\d){re.escape(wanted)}(?!\d)", got):
        return True
    if re.search(r"\d", wanted):
        return False
    # Recognisers run a title into its name ("Profionescu") and write "dot" for "dott". That is spelling, not speech.
    slack = 1 if len(wanted) > 3 else 0
    return any(_distance(wanted, w[:n]) <= slack for w in got.split() for n in (len(wanted) - slack, len(wanted)))


def _resample(samples: np.ndarray, rate: int, to: int = 16000) -> np.ndarray:
    """Band-limited: the spectrum above the new Nyquist frequency is dropped, so nothing folds back."""
    size = int(round(samples.size * to / rate))
    spectrum = np.fft.rfft(samples)
    kept = np.zeros(size // 2 + 1, spectrum.dtype)
    n = min(kept.size, spectrum.size)
    kept[:n] = spectrum[:n]
    return (np.fft.irfft(kept, size) * size / samples.size).astype(np.float32)


class FasterWhisper:
    def __init__(self, model: str, threads: int) -> None:
        from faster_whisper import WhisperModel, download_model

        path = download_model(model, cache_dir=str(models.cache_dir() / "faster-whisper"), revision=REVISIONS.get(model))
        self.name = f"faster-whisper {model} ({Path(path).name[:12]})"
        self._model = WhisperModel(path, device="cpu", compute_type="int8", cpu_threads=threads)

    def __call__(self, samples: np.ndarray, rate: int, lang: str) -> str:
        parts, _ = self._model.transcribe(
            _resample(samples, rate), language=lang, beam_size=5, temperature=0.0, condition_on_previous_text=False)
        return " ".join(p.text.strip() for p in parts)


class SherpaWhisper:
    """The same large-v3-turbo weights from sherpa-onnx's GitHub release, for hosts that cannot reach Hugging Face."""

    def __init__(self, threads: int) -> None:
        self.name = "sherpa-onnx whisper turbo"
        self._threads = threads
        self._lang = ""

    def __call__(self, samples: np.ndarray, rate: int, lang: str) -> str:
        import sherpa_onnx

        if lang != self._lang:
            d = models.whisper_onnx()
            self._recognizer = sherpa_onnx.OfflineRecognizer.from_whisper(
                encoder=str(d / "turbo-encoder.int8.onnx"), decoder=str(d / "turbo-decoder.int8.onnx"),
                tokens=str(d / "turbo-tokens.txt"), language=lang, task="transcribe", num_threads=self._threads)
            self._lang = lang
        stream = self._recognizer.create_stream()
        # The default of 6 cuts off scripts that take several tokens a letter.
        stream.set_option("max_tokens_per_second", "25")
        stream.accept_waveform(16000, _resample(samples, rate))
        self._recognizer.decode_stream(stream)
        return stream.result.text


def recognizer(backend: str, model: str, threads: int):
    if backend == "sherpa":
        return SherpaWhisper(threads)
    return FasterWhisper(model, threads)
