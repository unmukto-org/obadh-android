# SPDX-License-Identifier: GPL-3.0-only
# libobadh_voice.so: Obadh's JNI shim with sherpa-onnx's C API, its C++ dependencies
# and ONNX Runtime linked in statically. Driven by scripts/build-sherpa-onnx-android.sh,
# which builds SHERPA_PREFIX first.
cmake_minimum_required(VERSION 3.22)
project(obadh_voice CXX)

if(NOT SHERPA_PREFIX)
  message(FATAL_ERROR "Pass -DSHERPA_PREFIX=<sherpa-onnx install prefix>")
endif()
file(GLOB SHERPA_ARCHIVES "${SHERPA_PREFIX}/lib/*.a")
if(NOT SHERPA_ARCHIVES)
  message(FATAL_ERROR "No static libraries in ${SHERPA_PREFIX}/lib")
endif()

add_library(obadh_voice SHARED obadh_voice_jni.cc)
set_target_properties(obadh_voice PROPERTIES CXX_STANDARD 17 CXX_VISIBILITY_PRESET hidden)
target_include_directories(obadh_voice PRIVATE "${SHERPA_PREFIX}/include")
target_compile_options(obadh_voice PRIVATE -Os -ffunction-sections -fdata-sections)
target_link_libraries(obadh_voice PRIVATE
  -Wl,--start-group ${SHERPA_ARCHIVES} -Wl,--end-group log)
target_link_options(obadh_voice PRIVATE
  # Both LOAD and RELRO boundaries must work on 16 KB Android kernels.
  -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384
  -Wl,--gc-sections -Wl,--exclude-libs,ALL
  -Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/exports.map
  -Wl,--build-id=none)
