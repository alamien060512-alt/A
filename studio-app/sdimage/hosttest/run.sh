#!/usr/bin/env bash
# Builds stable-diffusion.cpp + the Kiln JNI bridge for the host and runs HostTest with a real
# small image model (SDXS-512, 683 MB, downloaded once). Needs: cmake, a C++17 compiler, a JDK, curl.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
W=${WORK_DIR:-$ROOT/build/sdhosttest}
mkdir -p "$W/models" "$W/out"
cmake -S "$ROOT/sdimage/src/main/cpp" -B "$W/build" -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_CXX_FLAGS="-I$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")/include -I$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")/include/linux" >/dev/null
cmake --build "$W/build" --target kiln_sd -j 4 >/dev/null
cp "$W/build/libkiln_sd.so" "$W/libkiln_sd.so"
M=$W/models/sdxs.gguf
[[ -f "$M" ]] || curl -sSL -o "$M" https://huggingface.co/concedo/sdxs-512-tinySDdistilled-GGUF/resolve/main/sdxs-512-tinySDdistilled_Q8_0.gguf
javac -d "$W/out" "$ROOT"/sdimage/hosttest/app/kiln/sd/*.java "$ROOT/sdimage/hosttest/HostTest.java"
java -cp "$W/out" HostTest "$W" "$M" "${1:-256}" "${2:-1}"
