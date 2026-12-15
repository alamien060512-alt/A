# Building Kiln

## CPU-only build
Android SDK (platform 35, build-tools 35), NDK 27.2.12479018, CMake 3.31.6, JDK 17+.

    git submodule update --init
    ./gradlew assembleRelease

## Build with the Snapdragon GPU and NPU (recommended for the Xiaomi Pad 8)
The Adreno GPU (llama.cpp OpenCL backend) and Hexagon NPU (llama.cpp Hexagon backend)
need the Snapdragon toolchain: NDK r29 with OpenCL headers, and Hexagon SDK 6.7.0.0.
Both come in the `ghcr.io/snapdragon-toolchain/arm64-android:v0.8` image. Copy its `/opt`
directory out (with Docker: `docker create`, then `docker cp <id>:/opt ./snapdragon-opt`),
then point the build at it:

    ./gradlew assembleRelease -Pkiln.snapdragonRoot=/path/to/snapdragon-opt
    # or: export KILN_SNAPDRAGON_ROOT=/path/to/snapdragon-opt

Without it, Gradle prints a warning and builds the CPU-only engine. The app then reports
the GPU and NPU as detected but unsupported. It never claims an accelerator it cannot use.

What the accelerated APK contains:
- `libggml-opencl.so`: the GPU backend. It loads only if the vendor exposes `libOpenCL.so` to apps.
- `libggml-hexagon.so`: the NPU host side. It opens `libcdsprpc.so` at runtime.
- `libggml-htp-v73/75/79/81/85.so`: NPU-side code for each Hexagon generation. These are
  Hexagon ELF files; FastRPC loads them from the app's native library directory.

At runtime, Settings > Hardware > Compute device lists only the devices llama.cpp actually
registered. Each reply's metadata shows where it really ran, from llama.cpp's own
"offloaded N/M layers" report.


## Picture engine (stable-diffusion.cpp)

`:sdimage` builds `third_party/stable-diffusion.cpp` (a git submodule, pinned to the Sept 2025 commit `dc46993`, which has the
stable `new_sd_ctx` / `generate_image` API) as its own library. It carries its own ggml, built static with hidden
visibility, so it cannot clash with the chat engine's. `git submodule update --init --recursive` fetches it.

Host test with a real model (about 2 GB download, x86 or arm64 Linux/macOS):

```bash
./sdimage/hosttest/run.sh            # SDXS (unsupported by this pin) is only used to check failures; use SD-Turbo:
WORK_DIR=build/sdhosttest java -cp build/sdhosttest/out HostTest "$PWD/build/sdhosttest" "$PWD/build/sdhosttest/models/sdturbo.gguf" 512 2
```

The checkpoint is `Green-Sky/SD-Turbo-GGUF` `sd_turbo-f16-q8_0.gguf` (2,023,745,376 bytes, SHA-256 d50be765...1580).
