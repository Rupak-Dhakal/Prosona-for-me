#!/usr/bin/env bash
# F-Droid `prebuild` step: replace the two vendored AARs with pinned SOURCE checkouts, before `fdroid scanner` runs.
#
#   scripts/fdroid-fetch-sources.sh            # fetch into third_party_src/ (idempotent; re-verifies pins)
#
# Afterwards third_party_src/ holds only source: every git checkout is verified against its commit SHA, every
# archive against the SHA-256 (sherpa-onnx, piper-phonemize) or SHA-1 (onnxruntime's cmake/deps.txt) its upstream
# CMake pins, then extracted and deleted. scripts/fdroid-build-libs.sh builds from here with no network.
#
# Why archives are extracted into directories that keep the archive's file name: the upstream CMake looks for a
# pre-downloaded <name>.tar.gz / <name>.zip at a fixed path before it would download, and CMake's FetchContent
# accepts a local *directory* as URL (it copies it and still applies upstream's PATCH_COMMAND). That keeps every
# upstream CMakeLists.txt unpatched while leaving no .zip/.gz file for the scanner to flag.
#
# Needs: git, curl, cmake (≥ 3.28, for `cmake -E tar`), sha256sum, sha1sum, python3.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SRC="${PROSONA_THIRD_PARTY_SRC:-$ROOT/third_party_src}"
DL="$SRC/.download"

# ---- Pins (bump together with app/libs/*.aar names and docs/fdroid/app.prosona.yml) --------------------------------
ORT_TAG=v1.28.2
ORT_SHA=33ca9628233dc8f002435e868d4c2e9f82766ca1
SHERPA_TAG=v2.0.3
SHERPA_SHA=38016c6e0622e90bf417c35e8b47e0eb805af417
PIPER_TAG=v1.6.1
PIPER_SHA=5f92f0be450da6d26bf0321f814411b1369f1e49

# sherpa-onnx v2.0.3 FetchContent deps (cmake/<dep>.cmake): name-on-disk | URL | SHA-256.
# Only what an Android JNI build with TTS + speaker diarization configures; onnxruntime comes from source instead.
SHERPA_DEPS=(
  "kaldi-native-fbank-1.23.1.tar.gz|https://github.com/csukuangfj/kaldi-native-fbank/archive/refs/tags/v1.23.1.tar.gz|c9722d55bf791d591baf6f79c8db8c66b7eeacf3bec59a4ac37864eacf2e8f37"
  "kaldi_native_io-1.23.2.tar.gz|https://github.com/csukuangfj/kaldi_native_io/archive/refs/tags/v1.23.2.tar.gz|8c0eadd3aa2d9cafe62e82c2e3075a57bc41cac7e83f9553671413f07b070426"
  "kissfft-febd4caeed32e33ad8b2e0bb5ea77542c40f18ec.zip|https://github.com/mborgerding/kissfft/archive/febd4caeed32e33ad8b2e0bb5ea77542c40f18ec.zip|497103e664168ebe39580b757adbe616f6cf85a16572af581ca7bc42d0ab13fd"
  "openfst-1.8.5-2026-07-09.tar.gz|https://github.com/csukuangfj/openfst/archive/refs/tags/v1.8.5-2026-07-09.tar.gz|2ff712a32952fcb01d351121a6bc8ccf4fdc6b2aa06ce8df2b3095dedd518c0e"
  "utf8proc-2.12.0.tar.gz|https://github.com/JuliaStrings/utf8proc/archive/refs/tags/v2.12.0.tar.gz|f564011d38b2888d583d510b08e69ffa15aa117155db1b9b49ef1dfe1fa25111"
  "kaldifst-1.9.0.tar.gz|https://github.com/k2-fsa/kaldifst/archive/refs/tags/v1.9.0.tar.gz|225d8377d1d262e3aedab23558fead106b4cbc83462fb29f1c5e7d9e3b0c14dd"
  "kaldi-decoder-0.4.0.tar.gz|https://github.com/k2-fsa/kaldi-decoder/archive/refs/tags/v0.4.0.tar.gz|078f2ebb9927c19445096549f880b4ac6db14b7eeb263062f50697873901c955"
  "kaldi-hmm-gmm-1.2.1.tar.gz|https://github.com/csukuangfj/kaldi-hmm-gmm/archive/refs/tags/v1.2.1.tar.gz|8344681ef464373bab54d548877ffa1cc82c16097e4f0975ce7b497c2e5b6e33"
  "simple-sentencepiece-0.7.tar.gz|https://github.com/pkufool/simple-sentencepiece/archive/refs/tags/v0.7.tar.gz|1748a822060a35baa9f6609f84efc8eb54dc0e74b9ece3d82367b7119fdc75af"
  "json-3.12.0.tar.gz|https://github.com/nlohmann/json/archive/refs/tags/v3.12.0.tar.gz|4b92eb0c06d10683f7447ce9406cb97cd4b453be18d7279320f7b2f025c10187"
  "eigen-5.0.1.tar.gz|https://gitlab.com/libeigen/eigen/-/archive/5.0.1/eigen-5.0.1.tar.gz|e9c326dc8c05cd1e044c71f30f1b2e34a6161a3b6ecf445d56b53ff1669e3dec"
  "hclust-cpp-2026-02-25.tar.gz|https://github.com/csukuangfj/hclust-cpp/archive/refs/tags/2026-02-25.tar.gz|8f14e024c709d73afb40ae69cb22de4b73dba67cbce40f2e518813da8139ab56"
)

# piper-phonemize v1.6.1 CMakeLists.txt: espeak-ng (built statically into libpiper-phonemize-jni.so).
PIPER_DEPS=(
  "espeak-ng-ed530aa113046142eb5115cf2fc9157854d0ffe1.zip|https://github.com/csukuangfj/espeak-ng/archive/ed530aa113046142eb5115cf2fc9157854d0ffe1.zip|e4e262cbe34f7fe21f91f1ba3397f2728e1f30eafbae7853f2b753a9ed13f0dd"
)

# onnxruntime v1.28.2 cmake/deps.txt entries an Android arm64 CPU-only shared-library build configures. URL and SHA-1
# are read from deps.txt itself, so they are pinned by ORT_SHA. protoc_* (prebuilt binaries) are deliberately absent:
# fdroid-build-libs.sh builds protoc from the protobuf source below.
ORT_DEPS=(abseil_cpp date eigen flatbuffers json kleidiai microsoft_gsl mp11 onnx protobuf pytorch_cpuinfo re2 safeint)

# ---- Helpers ------------------------------------------------------------------------------------------------------
log() { printf '\n==> %s\n' "$*"; }
die() { printf 'ERROR: %b\n' "$*" >&2; exit 1; }

for tool in git curl cmake sha256sum sha1sum python3; do
  command -v "$tool" > /dev/null || die "missing tool: $tool"
done

# git_checkout <dir> <url> <tag> <sha>: shallow clone of a tag, refused unless HEAD is exactly <sha>.
git_checkout() {
  local dir=$1 url=$2 tag=$3 sha=$4 head
  if [ -d "$dir/.git" ] && [ "$(git -C "$dir" rev-parse HEAD)" = "$sha" ]; then
    echo "$dir already at $tag ($sha)"
    return
  fi
  rm -rf "$dir"
  git -c advice.detachedHead=false clone --quiet --depth 1 --branch "$tag" --no-tags "$url" "$dir"
  head=$(git -C "$dir" rev-parse HEAD)
  [ "$head" = "$sha" ] || die "$url $tag resolved to $head, expected $sha (tag moved?)"
  echo "$dir at $tag ($sha)"
}

# fetch_tree <dest-dir> <url> <algo> <hash>: download, verify, extract with the archive's top-level dir stripped,
# delete the archive. <dest-dir> keeps the archive's name (see the header comment).
fetch_tree() {
  local dest=$1 url=$2 algo=$3 want=$4 file got tmp
  if [ -f "$dest/.prosona-source-hash" ] && [ "$(cat "$dest/.prosona-source-hash")" = "$algo:$want" ]; then
    return
  fi
  mkdir -p "$DL"
  file="$DL/$(basename "$dest")"
  curl -fsSL --retry 5 --retry-delay 3 --retry-all-errors -o "$file" "$url"
  got=$("${algo}sum" "$file" | cut -d' ' -f1)
  [ "$got" = "$want" ] || die "$url: $algo $got, expected $want"
  tmp=$(mktemp -d "$DL/extract.XXXXXX")
  (cd "$tmp" && cmake -E tar xf "$file")
  rm -rf "$dest"
  mkdir -p "$(dirname "$dest")"
  # GitHub/GitLab archives hold exactly one top-level directory; CMake strips it the same way when it extracts.
  if [ "$(find "$tmp" -mindepth 1 -maxdepth 1 | wc -l)" -eq 1 ] && [ -d "$(find "$tmp" -mindepth 1 -maxdepth 1)" ]; then
    mv "$(find "$tmp" -mindepth 1 -maxdepth 1)" "$dest"
  else
    mv "$tmp" "$dest"
  fi
  rm -rf "$tmp" "$file"
  echo "$algo:$want" > "$dest/.prosona-source-hash"
  echo "$(basename "$dest")  <- $url"
}

# ---- 1. Drop the vendored binaries --------------------------------------------------------------------------------
log "Removing vendored AARs from app/libs/"
rm -fv "$ROOT/app/libs/sherpa-onnx-2.0.3.aar" "$ROOT/app/libs/piper-phonemize-v1.6.1.aar"

mkdir -p "$SRC" "$ROOT/app/libs"

# ---- 2. Upstream sources ------------------------------------------------------------------------------------------
log "onnxruntime $ORT_TAG"
git_checkout "$SRC/onnxruntime" https://github.com/microsoft/onnxruntime.git "$ORT_TAG" "$ORT_SHA"
log "sherpa-onnx $SHERPA_TAG"
git_checkout "$SRC/sherpa-onnx" https://github.com/k2-fsa/sherpa-onnx.git "$SHERPA_TAG" "$SHERPA_SHA"
log "piper-phonemize $PIPER_TAG"
git_checkout "$SRC/piper-phonemize" https://github.com/csukuangfj/piper-phonemize.git "$PIPER_TAG" "$PIPER_SHA"

# ---- 3. CMake FetchContent sources --------------------------------------------------------------------------------
log "sherpa-onnx FetchContent sources (into the source root, where its cmake/*.cmake look first)"
for entry in "${SHERPA_DEPS[@]}"; do
  IFS='|' read -r name url hash <<< "$entry"
  # Fail loudly if upstream's pin differs from ours (it would then try to download).
  grep -rqF "$hash" "$SRC/sherpa-onnx/cmake/" || die "sherpa-onnx cmake/ no longer pins $name ($hash)"
  fetch_tree "$SRC/sherpa-onnx/$name" "$url" sha256 "$hash"
done

log "piper-phonemize FetchContent sources"
for entry in "${PIPER_DEPS[@]}"; do
  IFS='|' read -r name url hash <<< "$entry"
  grep -qF "$hash" "$SRC/piper-phonemize/CMakeLists.txt" || die "piper-phonemize no longer pins $name ($hash)"
  fetch_tree "$SRC/piper-phonemize/$name" "$url" sha256 "$hash"
done

log "onnxruntime deps.txt sources (local mirror: <mirror>/<url without https://>)"
DEPS_TXT="$SRC/onnxruntime/cmake/deps.txt"
for dep in "${ORT_DEPS[@]}"; do
  line=$(grep -E "^${dep};" "$DEPS_TXT") || die "deps.txt has no entry '$dep'"
  IFS=';' read -r _ url sha1 <<< "$line"
  fetch_tree "$SRC/ort-deps-mirror/${url#https://}" "$url" sha1 "$sha1"
done
rm -rf "$DL"

# ---- 4. Strip anything `fdroid scanner` treats as a binary --------------------------------------------------------
# Same rules as fdroidserver's scanner.scan_source() (flagged extensions; extension-less files whose first KiB is not
# text), applied by deletion. Upstream test data, gradle wrappers and demo apps are never used by our build.
log "Stripping prebuilt binaries from $SRC"
python3 -I - "$SRC" << 'PY'
import os, re, sys

# fdroidserver scanner.py: these extensions are always flagged (plus Windows/macOS/object binaries nobody here needs).
FLAGGED = re.compile(r".*\.(so(\..+)*|a|aar|jar|class|dex|apk|zip|gz|tgz|wasm|dll|exe|lib|dylib|pyd|o|bin|out)$")
textchars = bytearray({7, 8, 9, 10, 12, 13, 27} | set(range(0x20, 0x100)) - {0x7f})
removed = []
for root, dirs, files in os.walk(sys.argv[1]):
    if ".git" in dirs:  # the scanner skips .git as well; the pinned commit lives there
        dirs.remove(".git")
    for name in files:
        path = os.path.join(root, name)
        if os.path.islink(path):
            continue
        binary = False
        if FLAGGED.match(name):
            binary = True
        elif os.path.splitext(name)[1] == "":
            with open(path, "rb") as f:
                binary = bool(f.read(1024).translate(None, textchars))
        if binary:
            os.remove(path)
            removed.append(os.path.relpath(path, sys.argv[1]))
for path in removed[:60]:
    print("  removed", path)
if len(removed) > 60:
    print(f"  ... and {len(removed) - 60} more")
print(f"  {len(removed)} file(s) removed")
PY

# ---- 5. Self-check -------------------------------------------------------------------------------------------------
left=$(find "$ROOT/app/libs" "$SRC" -name .git -prune -o -type f \( -name '*.aar' -o -name '*.so' -o -name '*.so.*' \
  -o -name '*.jar' -o -name '*.a' -o -name '*.zip' -o -name '*.gz' \) -print)
[ -z "$left" ] || die "binaries still present:\n$left"
log "Done. Sources are in $SRC ($(du -sh "$SRC" | cut -f1)); next: scripts/fdroid-build-libs.sh"
