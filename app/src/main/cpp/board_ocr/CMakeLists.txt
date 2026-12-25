cmake_minimum_required(VERSION 3.18)
project(boardocr CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
if(NOT CMAKE_BUILD_TYPE)
  set(CMAKE_BUILD_TYPE Release)
endif()

add_library(boardocr SHARED board_ocr_jni.cpp)

target_compile_definitions(boardocr PRIVATE NDEBUG)
target_compile_options(boardocr PRIVATE
  -O3
  -fno-exceptions
  -fno-rtti
  -funroll-loops
  -fvisibility=hidden
  -ffunction-sections
  -fdata-sections
  -Wno-unused-command-line-argument
)

if(ANDROID)
  if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_compile_options(boardocr PRIVATE -march=armv8-a)
  elseif(ANDROID_ABI STREQUAL "x86_64")
    target_compile_options(boardocr PRIVATE -msse4.1)
  endif()
  target_link_options(boardocr PRIVATE
    -Wl,--gc-sections
    -Wl,-z,max-page-size=16384
    -s
  )
  target_link_libraries(boardocr PRIVATE m)
else()
  find_package(JNI REQUIRED)
  target_include_directories(boardocr PRIVATE ${JNI_INCLUDE_DIRS})
  target_link_libraries(boardocr PRIVATE pthread m)
endif()
