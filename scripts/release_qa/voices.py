"""Voice 0–9: ten different people, in every language.

Each voice says two different sentences. A speaker embedding turns each into a point; two voices have collapsed into one
when they are as close to each other as a voice is to itself. The comparison is made on the same sentence, where only the
speaker differs, and a bit-identical or time-shifted copy is caught as well, since its embedding is the same.
"""

from __future__ import annotations

import numpy as np
import sherpa_onnx

from . import models
from .speech import Clip

# Measured in English, Arabic and Hindi: one voice against itself on two sentences scores 0.70 to 0.86 (0.78 to 0.84 on
# average), and higher still on one sentence; the closest two different voices score 0.64.
MAX_SIMILARITY = 0.75


class VoicePrint:
    def __init__(self, threads: int) -> None:
        self._extractor = sherpa_onnx.SpeakerEmbeddingExtractor(
            sherpa_onnx.SpeakerEmbeddingExtractorConfig(model=str(models.speaker_model()), num_threads=threads))

    def __call__(self, clip: Clip) -> np.ndarray:
        stream = self._extractor.create_stream()
        stream.accept_waveform(clip.sample_rate, clip.audio())
        stream.input_finished()
        v = np.asarray(self._extractor.compute(stream))
        return v / np.linalg.norm(v)


def matrix(prints: np.ndarray) -> np.ndarray:
    """Voices × sentences × embedding → mean same-sentence cosine similarity of every pair of voices."""
    return np.mean([prints[:, s] @ prints[:, s].T for s in range(prints.shape[1])], axis=0)


def collapsed(similarity: np.ndarray) -> list[str]:
    n = len(similarity)
    return [f"Voice {i} and Voice {j} sound like one person: similarity {similarity[i, j]:.2f} (limit {MAX_SIMILARITY})"
            for i in range(n) for j in range(i + 1, n) if similarity[i, j] > MAX_SIMILARITY]
