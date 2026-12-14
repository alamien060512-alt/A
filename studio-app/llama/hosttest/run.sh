#!/usr/bin/env bash
# Builds llama.cpp + the Kiln JNI bridge for the host (Linux/macOS x86_64 or arm64)
# and runs HostTest against two small real models. Needs: cmake, a C++17 compiler,
# a JDK, curl, and `./gradlew :core:jar` run first.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
W=${WORK_DIR:-$ROOT/build/hosttest}
mkdir -p "$W/models" "$W/out"
L=$ROOT/third_party/llama.cpp
cmake -S "$L" -B "$W/llama-build" -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=ON \
  -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_TOOLS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_SERVER=OFF \
  -DLLAMA_BUILD_APP=OFF -DLLAMA_BUILD_COMMON=OFF -DLLAMA_OPENSSL=OFF -DLLAMA_CURL=OFF >/dev/null
cmake --build "$W/llama-build" -j >/dev/null
JH=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
OSINC=linux; [[ "$(uname)" == Darwin ]] && OSINC=darwin
c++ -std=c++17 -O2 -shared -fPIC -Wno-deprecated-declarations -I "$ROOT/llama/hosttest/shim" \
  -I "$JH/include" -I "$JH/include/$OSINC" -I "$L/include" -I "$L/ggml/include" \
  "$ROOT/llama/src/main/cpp/kiln_llama.cpp" -L "$W/llama-build/bin" -lllama -lggml -lggml-base \
  -Wl,-rpath,"$W/llama-build/bin" -o "$W/libkiln_llama.so"
[[ -f "$W/models/stories260K.gguf" ]] || curl -sSL -o "$W/models/stories260K.gguf" https://huggingface.co/ggml-org/models/resolve/main/tinyllamas/stories260K.gguf
[[ -f "$W/models/qwen05.gguf" ]] || curl -sSL -o "$W/models/qwen05.gguf" https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf
CORE=$ROOT/core/build/libs/core.jar
KSTD=$(find ~/.gradle -name "kotlin-stdlib-2.1.0.jar" | head -1)
javac -cp "$CORE:$KSTD" -d "$W/out" "$ROOT"/llama/hosttest/app/kiln/llama/*.java "$ROOT/llama/hosttest/HostTest.java"
java -cp "$W/out:$CORE:$KSTD" HostTest "$W"
