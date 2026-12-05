cmake_minimum_required(VERSION 3.22)
project(VoiceDayWhisper LANGUAGES C CXX)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "Link Whisper into the Android microphone library" FORCE)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(WHISPER_BUILD_TESTS OFF)
set(WHISPER_BUILD_EXAMPLES OFF)
set(WHISPER_BUILD_SERVER OFF)
set(GGML_NATIVE OFF CACHE BOOL "Build portable Android CPU kernels" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "Use Whisper's built-in CPU threading" FORCE)
add_compile_options($<$<CONFIG:Debug>:-O3>)

include(FetchContent)
FetchContent_Declare(
    whisper_cpp
    URL "${CMAKE_CURRENT_SOURCE_DIR}/vendor/whisper.cpp-1.9.6.tar.gz"
    URL_HASH SHA256=7ab15dc88022d2425ad94dcffd8abbf1b6d7018089b4e48d6b40780738e0b445
)
FetchContent_MakeAvailable(whisper_cpp)

add_library(voiceday_whisper SHARED whisper_jni.cpp)
target_compile_features(voiceday_whisper PRIVATE cxx_std_17)
target_link_libraries(voiceday_whisper PRIVATE whisper android)
