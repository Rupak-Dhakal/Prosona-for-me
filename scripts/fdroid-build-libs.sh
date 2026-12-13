#!/usr/bin/env bash
# F-Droid `build` step (after `fdroid scanner`, before gradle): build the two native AARs from third_party_src/.
#
#   scripts/fdroid-fetch-sources.sh && scripts/fdroid-build-libs.sh
#
# Produces, for arm64-v8a only, 16 KB page-aligned:
#   app/libs/sherpa-onnx-2.0.3.aar        libonnxruntime.so (1.28.2) + libsherpa-onnx-jni.so (2.0.3) + Kotlin API
#   app/libs/piper-phonemize-v1.6.1.aar   libpiper-phonemize-jni.so (1.6.1, espeak-ng linked in) + Kotlin API
# The file names stay those of the vendored AARs, so app/build.gradle.kts is unchanged.
#
# Every native step runs with an unreachable proxy: any attempt by CMake/FetchContent to download (a prebuilt
# onnxruntime, a protoc binary, a dep missing from third_party_src/) fails the build instead of passing silently.
#
# Needs: ANDROID_HOME (or ANDROID_SDK_ROOT), the NDK below (ANDROID_NDK_HOME / ANDROID_NDK_ROOT / ANDROID_NDK, else
# $ANDROID_HOME/ndk/<pin>), cmake ≥ 3.28, ninja, python3, patch, a host C/C++ compiler (for protoc), and Gradle
# (./gradlew, or `gradle` where `fdroid scanner` removed the wrapper).
# Tunables: PROSONA_BUILD_JOBS (default: min(nproc, MemAvailable / 2.5 GiB)), PROSONA_ALLOW_OTHER_NDK=1.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SRC="${PROSONA_THIRD_PARTY_SRC:-$ROOT/third_party_src}"
OUT="${PROSONA_THIRD_PARTY_BUILD:-$ROOT/third_party_build}"

ABI=arm64-v8a
# The app's minSdk. Below 27 on purpose: sherpa-onnx only references the NNAPI provider when __ANDROID_API__ >= 27,
# and this onnxruntime is built without NNAPI (Prosona runs every model on provider "cpu").
ANDROID_API=26
NDK_PIN=28.2.13676358 # r28c; keep equal to `ndk:` in docs/fdroid/app.prosona.yml and the CI workflow
PAGE_FLAGS="-Wl,-z,max-page-size=16384"

log() { printf '\n==> %s\n' "$*"; }
die() { printf 'ERROR: %b\n' "$*" >&2; exit 1; }
need() { command -v "$1" > /dev/null || die "missing tool: $1"; }

# ---- Toolchain -----------------------------------------------------------------------------------------------------
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[ -n "$SDK" ] && [ -d "$SDK" ] || die "set ANDROID_HOME to the Android SDK"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-${ANDROID_NDK:-$SDK/ndk/$NDK_PIN}}}"
[ -f "$NDK/source.properties" ] || die "no NDK at '$NDK' (install ndk;$NDK_PIN or set ANDROID_NDK_HOME)"
NDK_REV=$(sed -n 's/^Pkg.Revision *= *//p' "$NDK/source.properties" | tr -d '[:space:]')
if [ "$NDK_REV" != "$NDK_PIN" ]; then
  # Patch releases of one NDK major ship different LLVM builds, so a different revision means different bytes.
  [ "${PROSONA_ALLOW_OTHER_NDK:-0}" = 1 ] || die "NDK $NDK_REV at $NDK; this build is pinned to $NDK_PIN"
  echo "WARNING: NDK $NDK_REV instead of the pinned $NDK_PIN (PROSONA_ALLOW_OTHER_NDK=1)"
fi
TOOLCHAIN="$NDK/build/cmake/android.toolchain.cmake"
LLVM_BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
READELF="$LLVM_BIN/llvm-readelf"
STRIP="$LLVM_BIN/llvm-strip"

for tool in cmake ninja python3 patch c++; do need "$tool"; done
CMAKE_VERSION=$(cmake --version | sed -n 's/^cmake version //p')
[ "$(printf '%s\n3.28\n' "$CMAKE_VERSION" | sort -V | head -n1)" = 3.28 ] || die "cmake $CMAKE_VERSION < 3.28 (onnxruntime needs 3.28)"

for dir in onnxruntime sherpa-onnx piper-phonemize ort-deps-mirror; do
  [ -d "$SRC/$dir" ] || die "$SRC/$dir missing: run scripts/fdroid-fetch-sources.sh first"
done

# onnxruntime has translation units that need ~2 GB each at -O3; one job per 2.5 GiB of free RAM keeps an
# 8–16 GB VM out of the OOM killer (a 16 GB / 4-core runner still gets all 4 jobs).
if [ -z "${PROSONA_BUILD_JOBS:-}" ]; then
  mem_jobs=$(awk '/^MemAvailable:/ { j = int($2 / (2560 * 1024)); print (j < 1 ? 1 : j) }' /proc/meminfo)
  cpu_jobs=$(nproc)
  PROSONA_BUILD_JOBS=$((mem_jobs < cpu_jobs ? mem_jobs : cpu_jobs))
fi
JOBS=$PROSONA_BUILD_JOBS

# Runs "$@" with every proxy variable pointing at a closed port and no exemptions: no network for native builds.
offline() {
  env http_proxy=http://127.0.0.1:9 https_proxy=http://127.0.0.1:9 HTTP_PROXY=http://127.0.0.1:9 \
    HTTPS_PROXY=http://127.0.0.1:9 ALL_PROXY=http://127.0.0.1:9 all_proxy=http://127.0.0.1:9 no_proxy= NO_PROXY= "$@"
}

echo "NDK $NDK_REV ($NDK), cmake $CMAKE_VERSION, $JOBS parallel jobs, ABI $ABI, API $ANDROID_API"
mkdir -p "$OUT"
START=$SECONDS

# ---- 0. Host protoc, from the same protobuf source onnxruntime builds against ------------------------------------
# onnxruntime would otherwise download a prebuilt protoc binary when cross-compiling (cmake/deps.txt protoc_*).
log "Step 0/4: host protoc (protobuf v21.12 source)"
PROTOBUF_SRC="$SRC/ort-deps-mirror/github.com/protocolbuffers/protobuf/archive/refs/tags/v21.12.zip"
PROTOC="$OUT/host-protoc/protoc"
if [ ! -x "$PROTOC" ]; then
  offline cmake -S "$PROTOBUF_SRC" -B "$OUT/host-protoc" -G Ninja -DCMAKE_BUILD_TYPE=Release \
    -Dprotobuf_BUILD_TESTS=OFF -Dprotobuf_BUILD_SHARED_LIBS=OFF -Dprotobuf_WITH_ZLIB=OFF \
    -Dprotobuf_BUILD_LIBPROTOC=ON -Dprotobuf_BUILD_PROTOC_BINARIES=ON
  offline cmake --build "$OUT/host-protoc" --target protoc -j "$JOBS"
fi
"$PROTOC" --version

# 16 KB pages for every Android link below. CMake seeds CMAKE_*_LINKER_FLAGS from LDFLAGS on top of the NDK
# toolchain's own flags (NDK r28 already defaults to 16 KB; this makes it explicit and NDK-independent).
export LDFLAGS="$PAGE_FLAGS"

# ---- A. onnxruntime ------------------------------------------------------------------------------------------------
log "Step A/4: libonnxruntime.so (onnxruntime $(cat "$SRC/onnxruntime/VERSION_NUMBER"))"
ORT_ARGS=(
  --build_dir "$OUT/onnxruntime" --config Release --update --build --parallel "$JOBS"
  --cmake_generator Ninja --build_shared_lib --skip_tests --skip_submodule_sync --compile_no_warning_as_error
  --android --android_abi "$ABI" --android_api "$ANDROID_API" --android_sdk_path "$SDK" --android_ndk_path "$NDK"
  # Sources only: protoc from step 0, every FetchContent dep from the local mirror, never a system package.
  --path_to_protoc_exe "$PROTOC" --cmake_deps_mirror_dir "$SRC/ort-deps-mirror"
  --cmake_extra_defines FETCHCONTENT_TRY_FIND_PACKAGE_MODE=NEVER onnxruntime_BUILD_UNIT_TESTS=OFF
)
[ "$(id -u)" -ne 0 ] || ORT_ARGS+=(--allow_running_as_root)
offline python3 "$SRC/onnxruntime/tools/ci_build/build.py" "${ORT_ARGS[@]}"

STAGE="$OUT/stage"
rm -rf "$STAGE"
mkdir -p "$STAGE/ort/lib" "$STAGE/ort/include" "$STAGE/jni/sherpa-onnx/$ABI" "$STAGE/jni/piper-phonemize/$ABI"
cp "$OUT/onnxruntime/Release/libonnxruntime.so" "$STAGE/ort/lib/"
# The flat header layout of the official onnxruntime-android package, which sherpa-onnx's CMake expects.
cp "$SRC/onnxruntime/include/onnxruntime/core/session/"*.h \
  "$SRC/onnxruntime/include/onnxruntime/core/providers/cpu/cpu_provider_factory.h" "$STAGE/ort/include/"

# ---- B. sherpa-onnx ------------------------------------------------------------------------------------------------
# Same switches as upstream build-android-arm64-v8a.sh with the C API off (Prosona loads only the JNI library) and
# the websocket server off (binaries are off anyway; it only pulled header-only asio/websocketpp). ASR, VAD and
# speaker diarization stay compiled: they are core to libsherpa-onnx-jni.so, and the AAR's Kotlin classes for them
# keep the exact JNI symbol set of the vendored 2.0.3 AAR.
log "Step B/4: libsherpa-onnx-jni.so (sherpa-onnx 2.0.3)"
offline env SHERPA_ONNXRUNTIME_LIB_DIR="$STAGE/ort/lib" SHERPA_ONNXRUNTIME_INCLUDE_DIR="$STAGE/ort/include" \
  cmake -S "$SRC/sherpa-onnx" -B "$OUT/sherpa-onnx" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN" -DANDROID_ABI="$ABI" -DANDROID_PLATFORM="android-$ANDROID_API" \
  -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=ON -DCMAKE_INSTALL_PREFIX="$OUT/sherpa-onnx/install" \
  -DSHERPA_ONNX_ENABLE_JNI=ON -DSHERPA_ONNX_ENABLE_C_API=OFF -DSHERPA_ONNX_ENABLE_TTS=ON \
  -DSHERPA_ONNX_ENABLE_SPEAKER_DIARIZATION=ON -DSHERPA_ONNX_ENABLE_BINARY=OFF -DSHERPA_ONNX_ENABLE_WEBSOCKET=OFF \
  -DSHERPA_ONNX_ENABLE_PYTHON=OFF -DSHERPA_ONNX_ENABLE_TESTS=OFF -DSHERPA_ONNX_ENABLE_CHECK=OFF \
  -DSHERPA_ONNX_ENABLE_PORTAUDIO=OFF -DSHERPA_ONNX_ENABLE_RKNN=OFF -DSHERPA_ONNX_ENABLE_QNN=OFF \
  -DSHERPA_ONNX_LINK_LIBSTDCPP_STATICALLY=OFF -DFETCHCONTENT_TRY_FIND_PACKAGE_MODE=NEVER
offline cmake --build "$OUT/sherpa-onnx" --target sherpa-onnx-jni -j "$JOBS"
cp "$(find "$OUT/sherpa-onnx" -name libsherpa-onnx-jni.so -type f -not -path '*/install/*' | head -n1)" \
  "$STAGE/jni/sherpa-onnx/$ABI/"
cp "$STAGE/ort/lib/libonnxruntime.so" "$STAGE/jni/sherpa-onnx/$ABI/"

# ---- C. piper-phonemize + espeak-ng -------------------------------------------------------------------------------
# Upstream's android.yaml switches. espeak-ng-data is not built or packaged: Prosona copies it from each imported
# Piper voice package (app/build.gradle.kts already ignores the AAR's copy).
log "Step C/4: libpiper-phonemize-jni.so (piper-phonemize 1.6.1 + espeak-ng)"
offline cmake -S "$SRC/piper-phonemize" -B "$OUT/piper-phonemize" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN" -DANDROID_ABI="$ABI" -DANDROID_PLATFORM="android-$ANDROID_API" \
  -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=OFF -DBUILD_PIPER_PHONEMIZE_JNI=ON \
  -DBUILD_PIPER_PHONEMIZE_PYTHON=OFF -DBUILD_PIPER_PHONEMIZE_CORE_TESTS=OFF -DFETCHCONTENT_TRY_FIND_PACKAGE_MODE=NEVER
offline cmake --build "$OUT/piper-phonemize" --target piper-phonemize-jni -j "$JOBS"
cp "$OUT/piper-phonemize/lib/libpiper-phonemize-jni.so" "$STAGE/jni/piper-phonemize/$ABI/"

# ---- Verify the three libraries -----------------------------------------------------------------------------------
log "Verifying 16 KB alignment, linkage and JNI exports"
"$STRIP" --strip-unneeded "$STAGE"/jni/*/"$ABI"/*.so
fail=0
for so in "$STAGE"/jni/*/"$ABI"/*.so; do
  name=$(basename "$so")
  aligns=$("$READELF" -lW "$so" | awk '$1 == "LOAD" { print $NF }' | sort -u | tr '\n' ' ')
  machine=$("$READELF" -h "$so" | sed -n 's/^ *Machine: *//p')
  soname=$("$READELF" -d "$so" | sed -n 's/.*(SONAME).*\[\(.*\)\]/\1/p')
  needed=$("$READELF" -d "$so" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p' | tr '\n' ' ')
  printf '  %-28s %9s bytes  LOAD align: %s machine: %s\n      SONAME %s  NEEDED %s\n' \
    "$name" "$(stat -c %s "$so")" "$aligns" "$machine" "$soname" "$needed"
  [ "$aligns" = "0x4000 " ] || { echo "  FAIL: $name LOAD segments are not all 16 KB (0x4000) aligned"; fail=1; }
  [ "$machine" = AArch64 ] || { echo "  FAIL: $name is not AArch64"; fail=1; }
  [ "$soname" = "$name" ] || { echo "  FAIL: $name has SONAME '$soname' (the APK ships it as $name)"; fail=1; }
  case " $needed " in *" libc++_shared.so "*) echo "  FAIL: $name needs libc++_shared.so"; fail=1 ;; esac
done
exports() { "$READELF" -W --dyn-syms "$1" | awk '$7 != "UND" { print $8 }' | sed 's/@.*//' | sort -u; }
SHERPA_JNI="$STAGE/jni/sherpa-onnx/$ABI/libsherpa-onnx-jni.so"
PIPER_JNI="$STAGE/jni/piper-phonemize/$ABI/libpiper-phonemize-jni.so"
# What Prosona's tts/ code reaches: OfflineTts (SherpaSupertonicEngine, SherpaPiperEngine) and PiperPhonemize.
for sym in newFromFile newFromAsset delete getSampleRate getNumSpeakers getLang generateImpl \
  generateWithCallbackImpl generateWithConfigImpl; do
  exports "$SHERPA_JNI" | grep -qx "Java_com_k2fsa_sherpa_onnx_OfflineTts_$sym" || {
    echo "  FAIL: libsherpa-onnx-jni.so does not export OfflineTts.$sym"; fail=1; }
done
for sym in nativeGetVersionStr nativeInitialize nativeText nativeGetNumSentences nativeGetNumPhonemes \
  nativeGetPhonemes nativeDestroyResult; do
  exports "$PIPER_JNI" | grep -qx "Java_com_github_csukuangfj_piper_phonemize_PiperPhonemize_$sym" || {
    echo "  FAIL: libpiper-phonemize-jni.so does not export PiperPhonemize.$sym"; fail=1; }
done
# The vendored sherpa-onnx-2.0.3.aar exported 139 Java_* symbols; fewer means a feature was compiled out.
n_jni=$(exports "$SHERPA_JNI" | grep -c '^Java_')
echo "  libsherpa-onnx-jni.so exports $n_jni Java_* symbols (vendored 2.0.3 AAR: 139)"
[ "$n_jni" -ge 139 ] || { echo "  FAIL: fewer JNI exports than the vendored AAR"; fail=1; }
[ "$fail" -eq 0 ] || die "native library verification failed"

# ---- D. AARs ------------------------------------------------------------------------------------------------------
log "Step D/4: packaging AARs (Gradle sub-build scripts/fdroid-aar)"
cd "$ROOT"
if [ -x ./gradlew ]; then GRADLE=(./gradlew); else need gradle; GRADLE=(gradle); fi
"${GRADLE[@]}" --no-daemon -p scripts/fdroid-aar \
  -Pprosona.thirdPartySrc="$SRC" -Pprosona.jniStage="$STAGE/jni" \
  :sherpa-onnx:assembleRelease :piper-phonemize:assembleRelease
mkdir -p app/libs
cp scripts/fdroid-aar/sherpa-onnx/build/outputs/aar/sherpa-onnx-release.aar app/libs/sherpa-onnx-2.0.3.aar
cp scripts/fdroid-aar/piper-phonemize/build/outputs/aar/piper-phonemize-release.aar app/libs/piper-phonemize-v1.6.1.aar

for aar in app/libs/sherpa-onnx-2.0.3.aar app/libs/piper-phonemize-v1.6.1.aar; do
  echo "  $aar ($(stat -c %s "$aar") bytes):"
  python3 -I -c 'import sys, zipfile; [print("    " + n) for n in zipfile.ZipFile(sys.argv[1]).namelist() if not n.endswith("/")]' "$aar"
done
log "Done in $(((SECONDS - START) / 60)) min $(((SECONDS - START) % 60)) s"
