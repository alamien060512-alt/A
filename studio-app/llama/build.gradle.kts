plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

/*
 * Qualcomm accelerators (Snapdragon devices such as the Xiaomi Pad 8):
 *  - GPU (Adreno) through llama.cpp's OpenCL backend, with Adreno-tuned kernels.
 *  - NPU (Hexagon HTP) through llama.cpp's Hexagon backend.
 * Both need the Snapdragon toolchain (NDK with OpenCL headers + Hexagon SDK), see
 * docs/BUILDING.md. Point `kiln.snapdragonRoot` (gradle.properties, -P, or the
 * KILN_SNAPDRAGON_ROOT env var) at its /opt directory. Without it the build is CPU only,
 * and the app says so; it never claims an accelerator it cannot use.
 */
val snapdragonRoot: File? = (findProperty("kiln.snapdragonRoot") as String? ?: System.getenv("KILN_SNAPDRAGON_ROOT") ?: "/root/sdk-snapdragon/root/opt")
    .let { file(it) }.takeIf { File(it, "hexagon").isDirectory && File(it, "android-ndk-r29").isDirectory }
val hexagonSdk = snapdragonRoot?.let { File(it, "hexagon").listFiles()?.filter { d -> d.isDirectory }?.maxByOrNull { d -> d.name } }
val hexagonTools = hexagonSdk?.let { File(it, "tools/HEXAGON_Tools").listFiles()?.filter { d -> d.isDirectory }?.maxByOrNull { d -> d.name } }
val accelerated = snapdragonRoot != null && hexagonSdk != null && hexagonTools != null
if (!accelerated) logger.warn("Kiln: Snapdragon toolchain not found, building the CPU-only engine (no Adreno GPU / Hexagon NPU).")

android {
    namespace = "app.kiln.llama"
    compileSdk = 35
    if (accelerated) { ndkPath = File(snapdragonRoot, "android-ndk-r29").path; ndkVersion = "29.0.14206865" } else ndkVersion = "27.2.12479018"

    defaultConfig {
        minSdk = 29
        consumerProguardFiles("consumer-rules.pro")
        ndk { abiFilters += listOf("arm64-v8a") }
        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DCMAKE_BUILD_TYPE=Release",
                    "-DBUILD_SHARED_LIBS=ON",
                    "-DLLAMA_BUILD_APP=OFF",
                    "-DLLAMA_BUILD_COMMON=OFF",
                    "-DLLAMA_BUILD_TESTS=OFF",
                    "-DLLAMA_BUILD_TOOLS=OFF",
                    "-DLLAMA_BUILD_EXAMPLES=OFF",
                    "-DLLAMA_BUILD_SERVER=OFF",
                    "-DLLAMA_OPENSSL=OFF",
                    "-DLLAMA_CURL=OFF",
                    // libmtmd: image and audio input for vision/audio models (projector GGUFs).
                    "-DLLAMA_BUILD_MTMD=ON",
                    "-DLLAMA_SUBPROCESS=OFF",
                    // CPU backend is built in several variants (armv8.0 .. armv9 + i8mm/SVE)
                    // and the best one for the actual chip is picked at runtime.
                    "-DGGML_NATIVE=OFF",
                    "-DGGML_BACKEND_DL=ON",
                    "-DGGML_CPU_ALL_VARIANTS=ON",
                    "-DGGML_LLAMAFILE=OFF",
                    "-DGGML_OPENMP=OFF",
                ) + (if (accelerated) listOf(
                    "-DGGML_OPENCL=ON",
                    "-DGGML_OPENCL_USE_ADRENO_KERNELS=ON",
                    "-DGGML_OPENCL_EMBED_KERNELS=ON",
                    "-DGGML_HEXAGON=ON",
                    "-DHEXAGON_SDK_ROOT=${hexagonSdk!!.path}",
                    "-DHEXAGON_TOOLS_ROOT=${hexagonTools!!.path}",
                    "-DPREBUILT_LIB_DIR=android_aarch64",
                    "-DKILN_HTP_OUT=${layout.buildDirectory.dir("htp/arm64-v8a").get().asFile.path}",
                ) else emptyList())
                cppFlags += listOf("-O3")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    // The NPU's own libraries (Hexagon DSP code, loaded by FastRPC from the app's native
    // library directory). They are not ARM code, so they are packaged unstripped.
    sourceSets["main"].jniLibs.srcDir(layout.buildDirectory.dir("htp"))
    packaging.jniLibs.keepDebugSymbols += "**/libggml-htp-*.so"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    api(project(":core"))
    implementation(libs.kotlinx.coroutines.android)
}

// The Hexagon skels are produced by the native build; package them only after it ran.
afterEvaluate {
    listOf("Debug", "Release").forEach { v ->
        tasks.findByName("merge${v}JniLibFolders")?.dependsOn("externalNativeBuild$v")
    }
}
