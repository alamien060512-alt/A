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
target_link_libraries(kiln_llama llama ggml mtmd android log)

# Hexagon (NPU) skeleton libraries are built by ExternalProjects, which Gradle does not
# package. Copy them where the module's jniLibs pick them up.
if (GGML_HEXAGON AND KILN_HTP_OUT)
    foreach(V v73 v75 v79 v81 v85)
        add_custom_command(TARGET kiln_llama POST_BUILD
            COMMAND ${CMAKE_COMMAND} -E make_directory ${KILN_HTP_OUT}
            COMMAND ${CMAKE_COMMAND} -E copy_if_different
                ${CMAKE_BINARY_DIR}/build-llama/ggml/src/ggml-hexagon/libggml-htp-${V}.so ${KILN_HTP_OUT}/)
    endforeach()
    # Gradle builds only named targets, so the ExternalProjects must be pulled in explicitly.
    add_dependencies(kiln_llama ggml-hexagon htp-v73 htp-v75 htp-v79 htp-v81 htp-v85)
endif()
