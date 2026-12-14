cmake_minimum_required(VERSION 3.22)
project("kiln_llama" LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED true)

# Pinned llama.cpp checkout (git submodule).
set(LLAMA_SRC ${CMAKE_CURRENT_LIST_DIR}/../../../../third_party/llama.cpp)
add_subdirectory(${LLAMA_SRC} build-llama)

add_library(kiln_llama SHARED kiln_llama.cpp)
target_include_directories(kiln_llama PRIVATE ${LLAMA_SRC}/include ${LLAMA_SRC}/ggml/include)
target_compile_options(kiln_llama PRIVATE -Wno-deprecated-declarations)
target_link_libraries(kiln_llama llama ggml android log)
