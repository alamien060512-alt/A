cmake_minimum_required(VERSION 3.22)
project("kiln_sd" LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED true)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# stable-diffusion.cpp carries its own copy of ggml, a different version from the one the chat
# engine (llama.cpp) uses. To keep the two from ever resolving each other's symbols, everything
# here is built static with hidden visibility and linked into ONE shared library that exports
# only the JNI entry points.
set(CMAKE_C_VISIBILITY_PRESET hidden)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)
set(CMAKE_VISIBILITY_INLINES_HIDDEN ON)

set(SD_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(SD_BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
if (ANDROID)
    # Every arm64 phone since ~2018 has dot-product and fp16 arithmetic; it makes q8 matmuls ~2x faster.
    set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
endif()

set(SD_SRC ${CMAKE_CURRENT_LIST_DIR}/../../../../third_party/stable-diffusion.cpp)
add_subdirectory(${SD_SRC} build-sd EXCLUDE_FROM_ALL)

add_library(kiln_sd SHARED kiln_sd.cpp)
target_include_directories(kiln_sd PRIVATE ${SD_SRC})
target_compile_options(kiln_sd PRIVATE -O3 -Wno-deprecated-declarations)
target_link_libraries(kiln_sd PRIVATE stable-diffusion)
if (ANDROID)
    target_link_libraries(kiln_sd PRIVATE log)
    # --strip-all: the app module does not strip libraries that come from this module.
    target_link_options(kiln_sd PRIVATE -Wl,--exclude-libs,ALL -Wl,-Bsymbolic -Wl,-z,max-page-size=16384 -Wl,--strip-all)
else()
    target_link_options(kiln_sd PRIVATE -Wl,--exclude-libs,ALL -Wl,-Bsymbolic)
endif()
