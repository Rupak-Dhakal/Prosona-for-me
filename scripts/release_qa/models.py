"""Models and the native phonemizer: downloaded and built on the host, under one cache directory, never in the app.

Every archive is pinned by SHA-256. sherpa-onnx is pinned to the version of the AAR in app/libs, and Piper text goes
through piper-phonemize built from the very commit the app's AAR comes from: the PyPI phonemizers split "Dr. Smith" and
"p.m." differently, so they would judge speech the app never produces.
"""

from __future__ import annotations

import ctypes
import hashlib
import os
import re
import shutil
import subprocess
import tarfile
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RELEASES = "https://github.com/k2-fsa/sherpa-onnx/releases/download"

SUPERTONIC = ("sherpa-onnx-supertonic-3-tts-int8-2026-05-11", "82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427")
WHISPER_ONNX = ("sherpa-onnx-whisper-turbo", "b11acbbcd660b44a8e0df33724feb5aaa709cf65668f2823d59f656312544f22")
SPEAKER_MODEL = ("wespeaker_en_voxceleb_resnet34_LM.onnx", "ce2c5db3fb2c438f1d58de35577c951bc27ea0d41ef74968de4a480a1a59e39b")

# One pack per language Piper has a voice for (Croatian has none, as in the app).
PIPER: dict[str, tuple[str, str]] = {
    "ar": ("vits-piper-ar_JO-kareem-medium", "9ebbcea30e0fbd588f7b2cb45ee897d6aeb1bf5791cbc037a7b5a3f641e3dbce"),
    "cs": ("vits-piper-cs_CZ-jirka-medium", "321aafd83dd89b3d5b2c36c5898e0710d4f472f3c191cb7f73901a89b7f8539f"),
    "da": ("vits-piper-da_DK-talesyntese-medium", "f2e2cbcdb2b21e76f93635b35105d07b37997ace434d7289d04b689a97c19bd0"),
    "de": ("vits-piper-de_DE-thorsten-medium", "50487d9c95fdf2191f31d2588569381063ba1591dcd4c7d4bdd30f12b2191714"),
    "en": ("vits-piper-en_US-lessac-medium", "9e3febfacf0abf4270172d2958bcec246032b7e88efc2720840cc80c93de334e"),
    "es": ("vits-piper-es_ES-davefx-medium", "a3f6beb54a9cb893279f72978a22f807a4d9fc9c7848157b524d5cc7b7f58b22"),
    "fi": ("vits-piper-fi_FI-harri-medium", "a7fd608e73983c366a5e0bcd13382e6529a6749f67efc406b5a7f9021e3a8b1d"),
    "fr": ("vits-piper-fr_FR-siwis-medium", "375909aa30842b3a4efa10b1beb1d761af792960ae6873b4d53889f96c66195b"),
    "hi": ("vits-piper-hi_IN-pratham-medium", "2084d321e1d2752f2b64ed3012ba27751df01a80da46f52920098cdcb7e35648"),
    "hu": ("vits-piper-hu_HU-anna-medium", "c67b13e57b71eca19098fe499afc35ebce8f63a0b524017c786af2025821216a"),
    "id": ("vits-piper-id_ID-news_tts-medium", "634b0169fe41c368e9fafe128f30647f9e0301e852ce503cd78146db524f1f12"),
    "it": ("vits-piper-it_IT-paola-medium", "7541f75778afa164e44e34baaef63befad7698595df26a95ca944b63ef1a16b4"),
    "nl": ("vits-piper-nl_NL-ronnie-medium", "d2cc688abf46054eba1d47b3b1406c742ccf66732cd47998a3ee727c1b96c09f"),
    "pl": ("vits-piper-pl_PL-gosia-medium", "75bd34dcbdc4dd98d763954756b4b34b4208100497c836381542e4d73dcefa9c"),
    "pt": ("vits-piper-pt_BR-faber-medium", "7add3f923ad6bc25ca8a192805fd1a64d1b3893e4611c4a9719545a825039a83"),
    "ro": ("vits-piper-ro_RO-mihai-medium", "cfbee3cdc25cf063339f69e189f4d93cc3be6610d267567537323ced3cf87f4d"),
    "ru": ("vits-piper-ru_RU-irina-medium", "1fc0f54e5e084fe287c07909f2f6e0ba6d857864cf800e3ab80286a4e8233008"),
    "sv": ("vits-piper-sv_SE-nst-medium", "5aed0f5ab75135fc3ba6a4f3567e171d72df753305b08a01ca42f79411587f67"),
    "tr": ("vits-piper-tr_TR-fettah-medium", "314a9910616fb17be882c77f0bcf76796a1914d4d606f3c984f9094cb9abf1e5"),
    "uk": ("vits-piper-uk_UA-ukrainian_tts-medium", "92be6ff21ebb1cbcc0c71121a6437db8d060cee5785287aaa6a19a2548f59c03"),
    "vi": ("vits-piper-vi_VN-vais1000-medium", "fa1367710767d36ed5cf13b4a449e20c35ffd12791c2e47c2e64142bfa55551a"),
}

PIPER_PHONEMIZE_REPO = "https://github.com/csukuangfj/piper-phonemize"
ESPEAK_REPO = "https://github.com/csukuangfj/espeak-ng"
ESPEAK_SHA = "ed530aa113046142eb5115cf2fc9157854d0ffe1"  # piper-phonemize v1.6.1's own pin


def cache_dir() -> Path:
    path = Path(os.environ.get("PROSONA_QA_CACHE") or Path.home() / ".cache/prosona-release-qa").expanduser()
    if ROOT == path or ROOT in path.parents:
        raise SystemExit(f"PROSONA_QA_CACHE must be outside the repository: {path}")
    path.mkdir(parents=True, exist_ok=True)
    return path


def check_versions() -> None:
    """The host has to speak with the app's own sherpa-onnx."""
    import sherpa_onnx

    aar = next((ROOT / "app/libs").glob("sherpa-onnx-*.aar")).stem.removeprefix("sherpa-onnx-")
    if sherpa_onnx.__version__.split("+")[0] != aar:
        raise SystemExit(f"sherpa-onnx {sherpa_onnx.__version__} on the host, {aar} in the app: pip install sherpa-onnx=={aar}")


def _download(url: str, sha256: str, target: Path) -> None:
    part = target.with_suffix(target.suffix + ".part")
    print(f"downloading {url}", flush=True)
    digest = hashlib.sha256()
    with urllib.request.urlopen(url, timeout=60) as response, part.open("wb") as out:
        while block := response.read(1 << 20):
            digest.update(block)
            out.write(block)
    if digest.hexdigest() != sha256:
        part.unlink()
        raise SystemExit(f"{url}: SHA-256 is {digest.hexdigest()}, expected {sha256}")
    part.rename(target)


def _archive(tag: str, pin: tuple[str, str]) -> Path:
    name, sha256 = pin
    models = cache_dir() / "models"
    target = models / name
    if target.is_dir():
        return target
    models.mkdir(exist_ok=True)
    packed = models / f"{name}.tar.bz2"
    _download(f"{RELEASES}/{tag}/{name}.tar.bz2", sha256, packed)
    staging = models / f".{name}.staging"
    shutil.rmtree(staging, ignore_errors=True)
    with tarfile.open(packed) as tar:
        tar.extractall(staging, filter="data")
    (staging / name).rename(target)
    shutil.rmtree(staging)
    packed.unlink()
    return target


def supertonic() -> Path:
    return _archive("tts-models", SUPERTONIC)


def piper(lang: str) -> Path:
    return _archive("tts-models", PIPER[lang])


def whisper_onnx() -> Path:
    return _archive("asr-models", WHISPER_ONNX)


def speaker_model() -> Path:
    name, sha256 = SPEAKER_MODEL
    target = cache_dir() / "models" / name
    if not target.is_file():
        target.parent.mkdir(exist_ok=True)
        # The release tag is spelled this way upstream.
        _download(f"{RELEASES}/speaker-recongition-models/{name}", sha256, target)
    return target


def _pinned_phonemizer() -> tuple[str, str]:
    """Tag and commit of the app's AAR, from the F-Droid source build: one place to bump."""
    script = (ROOT / "scripts/fdroid-fetch-sources.sh").read_text()
    return re.search(r"^PIPER_TAG=(\S+)", script, re.M)[1], re.search(r"^PIPER_SHA=(\w+)", script, re.M)[1]


def _checkout(repo: str, ref: str, sha: str, target: Path) -> None:
    if not target.is_dir():
        subprocess.run(["git", "init", "-q", target], check=True)
    subprocess.run(["git", "-C", target, "fetch", "-q", "--depth", "1", repo, ref], check=True)
    subprocess.run(["git", "-C", target, "checkout", "-q", "FETCH_HEAD"], check=True)
    head = subprocess.run(["git", "-C", target, "rev-parse", "HEAD"], check=True, capture_output=True, text=True).stdout.strip()
    if head != sha:
        raise SystemExit(f"{repo} {ref} is {head}, expected {sha}")


def phonemizer_library() -> Path:
    tag, sha = _pinned_phonemizer()
    base = cache_dir() / "native" / f"piper-phonemize-{sha[:12]}"
    built = base / "build/lib/libpiper_phonemize_core.so"
    if built.is_file():
        return built
    print(f"building piper-phonemize {tag}", flush=True)
    base.mkdir(parents=True, exist_ok=True)
    _checkout(PIPER_PHONEMIZE_REPO, tag, sha, base / "src")
    _checkout(ESPEAK_REPO, ESPEAK_SHA, ESPEAK_SHA, base / "espeak-ng")
    subprocess.run(
        ["cmake", "-S", base / "src", "-B", base / "build", f"-DFETCHCONTENT_SOURCE_DIR_ESPEAK_NG={base / 'espeak-ng'}", "-DCMAKE_BUILD_TYPE=Release"],
        check=True, stdout=subprocess.DEVNULL,
    )
    subprocess.run(["cmake", "--build", base / "build", "-j", str(os.cpu_count() or 2)], check=True, stdout=subprocess.DEVNULL)
    return built


class Phonemizer:
    """EspeakPhonemizer.kt over the same C++ code: one int list per clause group, as the JNI call returns them."""

    def __init__(self, espeak_data: Path) -> None:
        lib = ctypes.CDLL(str(phonemizer_library()))
        lib.PiperPhonemizeText.restype = ctypes.c_void_p
        lib.PiperPhonemizeText.argtypes = [ctypes.c_char_p, ctypes.c_char_p]
        lib.PiperPhonemizeResultGetNumSentences.argtypes = [ctypes.c_void_p]
        lib.PiperPhonemizeResultGetNumPhonemes.argtypes = [ctypes.c_void_p, ctypes.c_int32]
        lib.PiperPhonemizeResultGetPhonemes.argtypes = [ctypes.c_void_p, ctypes.c_int32]
        lib.PiperPhonemizeResultGetPhonemes.restype = ctypes.POINTER(ctypes.c_int32)
        lib.PiperPhonemizeDestroyResult.argtypes = [ctypes.c_void_p]
        if lib.PiperPhonemizeInitialize(str(espeak_data).encode()) < 0:
            raise RuntimeError(f"espeak-ng failed to initialise from {espeak_data}")
        self._lib = lib

    def __call__(self, text: str, voice: str) -> list[list[int]]:
        result = self._lib.PiperPhonemizeText(text.encode(), voice.encode())
        if not result:
            raise RuntimeError(f"espeak-ng could not phonemize for voice {voice!r}")
        try:
            out = []
            for i in range(self._lib.PiperPhonemizeResultGetNumSentences(result)):
                count = self._lib.PiperPhonemizeResultGetNumPhonemes(result, i)
                out.append(self._lib.PiperPhonemizeResultGetPhonemes(result, i)[:count])
            return out
        finally:
            self._lib.PiperPhonemizeDestroyResult(result)
