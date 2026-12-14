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
