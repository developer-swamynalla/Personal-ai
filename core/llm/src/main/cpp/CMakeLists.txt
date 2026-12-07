cmake_minimum_required(VERSION 3.22.1)
project(agent_llm LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
# Static llama/ggml libraries are linked into a shared JNI library.
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# llama.cpp, pinned to an exact commit (tag v1.1.1). Fetched once at configure time from GitHub;
# the app itself never accesses the network. Set LLAMA_CPP_DIR to use a local checkout instead.
include(FetchContent)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

if(DEFINED LLAMA_CPP_DIR)
    add_subdirectory(${LLAMA_CPP_DIR} llama_cpp_build)
else()
    FetchContent_Declare(
        llama_cpp
        GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
        GIT_TAG 1579b02545274244eb159d204218d8dfab37baf0 # v1.1.1
        GIT_SHALLOW FALSE
    )
    FetchContent_MakeAvailable(llama_cpp)
endif()

add_library(agent_llm SHARED llama_jni.cpp)
target_include_directories(agent_llm PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_link_libraries(agent_llm PRIVATE llama)

if(ANDROID)
    target_link_libraries(agent_llm PRIVATE android log)
    # 16 KB page size support (required for Android 15+ devices with 16 KB pages).
    target_link_options(agent_llm PRIVATE "-Wl,-z,max-page-size=16384")
else()
    find_package(JNI REQUIRED)
    target_include_directories(agent_llm PRIVATE ${JNI_INCLUDE_DIRS})
endif()
