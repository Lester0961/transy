cmake_minimum_required(VERSION 3.22.1)
project(transyasr CXX)

if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(RUST_TARGET aarch64-linux-android)
else()
    set(RUST_TARGET x86_64-linux-android)
endif()

add_library(tinyasr STATIC IMPORTED)
set_target_properties(tinyasr PROPERTIES IMPORTED_LOCATION "${TINYASR_LIB_DIR}/${RUST_TARGET}/release/libtinyasr.a")

add_library(transyasr SHARED bridge.cpp)
target_include_directories(transyasr PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/../../../native/tinyasr/include")
target_link_libraries(transyasr tinyasr dl m log)
