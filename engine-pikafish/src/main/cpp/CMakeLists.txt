# 弈阶：Pikafish 引擎构建（Android NDK 与宿主机共用）。
# 产物为独立可执行文件 `pikafish`；Android 端被重命名为 libpikafish.so 放入 jniLibs，
# 由应用从 nativeLibraryDir 以子进程方式启动（符合 Android 10+ W^X 约束）。
cmake_minimum_required(VERSION 3.18)
project(pikafish CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
if(NOT CMAKE_BUILD_TYPE)
  set(CMAKE_BUILD_TYPE Release)
endif()

file(GLOB_RECURSE PF_SOURCES CONFIGURE_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/pikafish/*.cpp)
add_executable(pikafish ${PF_SOURCES})

target_compile_definitions(pikafish PRIVATE NDEBUG IS_64BIT USE_PTHREADS USE_POPCNT ZSTD_DISABLE_ASM)
target_compile_options(pikafish PRIVATE -O3 -fno-exceptions -funroll-loops -Wno-unused-command-line-argument)

set(PF_ARCH "" CACHE STRING "host|arm64-v8a|x86_64 (Android 由 ANDROID_ABI 决定)")
if(ANDROID)
  set(PF_ARCH ${ANDROID_ABI})
endif()

if(PF_ARCH STREQUAL "arm64-v8a")
  target_compile_definitions(pikafish PRIVATE USE_NEON=8 USE_NEON_DOTPROD)
  target_compile_options(pikafish PRIVATE -march=armv8.2-a+dotprod)
elseif(PF_ARCH STREQUAL "x86_64")
  target_compile_definitions(pikafish PRIVATE USE_SSE41 USE_SSSE3 USE_SSE2)
  target_compile_options(pikafish PRIVATE -msse4.1 -mssse3 -mpopcnt)
elseif(PF_ARCH STREQUAL "host-avx2")
  target_compile_definitions(pikafish PRIVATE USE_AVX2 USE_SSE41 USE_SSSE3 USE_SSE2 USE_PEXT)
  target_compile_options(pikafish PRIVATE -mavx2 -mbmi -mbmi2 -msse4.1 -mssse3 -mpopcnt)
elseif(PF_ARCH STREQUAL "host-arm64")
  target_compile_definitions(pikafish PRIVATE USE_NEON=8)
endif()

if(ANDROID)
  # CMake 3.22 的 IPO 会为 NDK r27 注入已移除的 gold 链接器，这里直接使用 lld + ThinLTO
  target_compile_options(pikafish PRIVATE -flto=thin)
  target_link_options(pikafish PRIVATE -flto=thin -fuse-ld=lld)
else()
  set_property(TARGET pikafish PROPERTY INTERPROCEDURAL_OPTIMIZATION TRUE)
endif()
find_package(Threads REQUIRED)
target_link_libraries(pikafish PRIVATE Threads::Threads)
if(ANDROID)
  target_link_options(pikafish PRIVATE -static-libstdc++ -s -pie)
  target_link_libraries(pikafish PRIVATE log)
endif()
