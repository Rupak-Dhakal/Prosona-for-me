"""Track B: speaks the corpus with the app's own strings and engines, and judges the audio."""

from __future__ import annotations

import json
from collections.abc import Iterator
from pathlib import Path

import numpy as np

from . import asr, corpus, dsp, models, voices
from .report import Row
from .speech import Clip, Piper, Supertonic, write_wav


class Sweep:
    def __init__(self, exported: Path, out: Path, backend: str, model: str, threads: int) -> None:
        models.check_versions()
        self._data = json.loads(exported.read_text())
        self._out = out
        self._threads = threads
        self._listen = asr.recognizer(backend, model, threads)
        self.recognizer = self._listen.name

    def run(self, langs: list[str]) -> Iterator[Row]:
        supertonic = Supertonic(self._threads)
        print_of = voices.VoicePrint(self._threads)
        phonemizer = models.Phonemizer(models.piper("en") / "espeak-ng-data")
        probes = {(p.lang, p.id): p for p in corpus.probes(langs)}
        chunks = {(p["lang"], p["id"]): p["chunks"] for p in self._data["probes"]}
        for lang in langs:
            info = self._data["languages"][lang]
            # An engine the app stops offering must not take its checks along in silence.
            for engine, expected in (("supertonic", True), ("piper", lang in models.PIPER)):
                if info[engine] != expected:
                    yield Row("tts", "voices", lang, engine, "FAIL", f"the app {'offers' if info[engine] else 'no longer offers'} this engine here")
            engines = [supertonic] if info["supertonic"] else []
            if info["piper"] and lang in models.PIPER:
                engines.append(Piper(lang, info["espeakVoice"], phonemizer, self._threads))
            for engine in engines:
                for key, probe in probes.items():
                    if key[0] == lang:
                        yield from self._spoken(engine, probe, chunks[key])
            if info["supertonic"]:
                yield from self._voices(supertonic, print_of, lang, info)

    def _spoken(self, engine: Supertonic | Piper, probe: corpus.Probe, chunks: list[dict]) -> Iterator[Row]:
        """Supertonic has a fixed seed. Piper draws new noise every time, so one bad take is no finding: two of three are."""
        takes = [list(self._judge(engine.speak(probe.lang, probe.id, chunks), probe))]
        failed = lambda rows: any(r.status == "FAIL" for r in rows)
        if engine.name == "piper" and failed(takes[0]):
            takes += [list(self._judge(engine.speak(probe.lang, probe.id, chunks), probe)) for _ in range(2)]
            verdict = sum(map(failed, takes)) >= 2
            takes = [t for t in takes if failed(t) == verdict]
        yield from takes[-1]

    def _voices(self, engine: Supertonic, print_of: voices.VoicePrint, lang: str, info: dict) -> Iterator[Row]:
        """Voice 0–9: each speaks the app's preview line and its voice-test line."""
        if engine.voices != 10:
            yield Row("tts", "voices", lang, "supertonic", "FAIL", f"{engine.voices} voices, the app offers 10")
            return
        prints = []
        for voice in range(engine.voices):
            pair = [engine.speak(lang, line, info[line], voice) for line in ("previewLine", "voiceTestLine")]
            prints.append([print_of(c) if c.audio().size else np.zeros(256) for c in pair])
            text = " ".join(c["display"] for c in info["previewLine"])
            yield from self._judge(pair[0], corpus.Probe(lang, "previewLine", text), f"voice {voice}")
            yield self._row("dsp", pair[1], dsp.check(pair[1]), f"voice {voice}")
        similarity = voices.matrix(np.array(prints))
        found = voices.collapsed(similarity)
        closest = np.max(similarity - np.eye(len(similarity)) * 2)
        yield Row("tts", "voices", lang, "supertonic", "FAIL" if found else "PASS", "; ".join(found) or f"closest pair {closest:.2f}")

    def _judge(self, clip: Clip, probe: corpus.Probe, voice: str = "") -> Iterator[Row]:
        yield self._row("dsp", clip, dsp.check(clip, probe.sentences if not voice else None), voice)
        audio = clip.audio()
        heard = self._listen(audio, clip.sample_rate, clip.lang) if audio.size else ""
        cer, wer, lost = asr.score(heard, probe)
        limit = asr.cer_limit(probe)
        found = [f"“{n}” was not heard" for n in lost]
        if cer > limit:
            found.append(f"CER {cer:.0%} (limit {limit:.0%}), WER {wer:.0%}")
        if found:
            found.append(f"expected “{probe.text}”, heard “{heard}”")
        yield self._row("asr", clip, found, voice, f"CER {cer:.0%}, WER {wer:.0%}")

    def _row(self, suite: str, clip: Clip, found: list[str], voice: str, note: str = "") -> Row:
        path = ""
        if found:
            wav = self._out / "clips" / f"{clip.name}.wav"
            write_wav(wav, clip.audio(), clip.sample_rate)
            path = str(wav.relative_to(self._out))
        name = f"{clip.engine} {voice or clip.probe}".strip()
        return Row("tts", suite, clip.lang, name, "FAIL" if found else "PASS", "; ".join(found) or note, path)
