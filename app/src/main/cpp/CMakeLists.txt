cmake_minimum_required(VERSION 3.22.1)
project(launo_jni LANGUAGES C CXX)

include(FetchContent)
set(LLAMA_CPP_REVISION "08b5e678f21599aaee453a555ee0007fb18d773e" CACHE STRING "Pinned llama.cpp revision")

set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)

# Android builds one CPU backend for the target ABI. Building all CPU
# variants requires GGML_BACKEND_DL, which is deliberately disabled here.
set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)

FetchContent_Declare(
    llama_cpp
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG ${LLAMA_CPP_REVISION}
    GIT_SHALLOW FALSE
)
FetchContent_MakeAvailable(llama_cpp)

add_library(launo_llama SHARED launo_llama.cpp)
target_compile_features(launo_llama PRIVATE cxx_std_17)
target_include_directories(launo_llama PRIVATE ${llama_cpp_SOURCE_DIR}/include)
find_library(log-lib log)
target_link_libraries(launo_llama PRIVATE llama ${log-lib})
