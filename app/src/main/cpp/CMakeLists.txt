cmake_minimum_required(VERSION 3.22.1)
project(luma_jpeg C)
include(ExternalProject)

# Pinned, unmodified upstream source. Building is offline after SDK/NDK installation.
set(JPEG_SOURCE "${CMAKE_CURRENT_BINARY_DIR}/jpeg-source")
set(JPEG_BUILD "${CMAKE_CURRENT_BINARY_DIR}/jpeg-build")
set(JPEG_SIMD ON)
if(ANDROID_ABI MATCHES "x86")
  # No host NASM dependency for Android Studio/emulator builds.
  set(JPEG_SIMD OFF)
endif()
ExternalProject_Add(jpeg_codec
  URL "${CMAKE_CURRENT_SOURCE_DIR}/vendor/libjpeg-turbo-3.1.3.tar.gz"
  URL_HASH SHA256=075920b826834ac4ddf97661cc73491047855859affd671d52079c6867c1c6c0
  SOURCE_DIR "${JPEG_SOURCE}"
  BINARY_DIR "${JPEG_BUILD}"
  CMAKE_ARGS
    -DCMAKE_TOOLCHAIN_FILE=${CMAKE_TOOLCHAIN_FILE}
    -DCMAKE_MAKE_PROGRAM=${CMAKE_MAKE_PROGRAM}
    -DANDROID_ABI=${ANDROID_ABI}
    -DANDROID_PLATFORM=android-29
    -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON
    -DCMAKE_BUILD_TYPE=Release
    -DCMAKE_POSITION_INDEPENDENT_CODE=ON
    -DENABLE_SHARED=OFF -DENABLE_STATIC=ON
    -DWITH_TURBOJPEG=OFF -DWITH_TOOLS=OFF -DWITH_TESTS=OFF
    -DWITH_SIMD=${JPEG_SIMD}
  BUILD_COMMAND ${CMAKE_COMMAND} --build <BINARY_DIR> --target jpeg-static --parallel 1
  INSTALL_COMMAND ""
  BUILD_BYPRODUCTS "${JPEG_BUILD}/libjpeg.a")

add_library(luma_jpeg SHARED jpeg_writer.c)
add_dependencies(luma_jpeg jpeg_codec)
target_include_directories(luma_jpeg PRIVATE "${JPEG_SOURCE}/src" "${JPEG_BUILD}")
target_link_libraries(luma_jpeg PRIVATE "${JPEG_BUILD}/libjpeg.a")
target_compile_options(luma_jpeg PRIVATE -Wall -Wextra -Werror -O2 -fvisibility=hidden)
target_link_options(luma_jpeg PRIVATE "-Wl,-z,max-page-size=16384")
