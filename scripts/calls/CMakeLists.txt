# libmetrocalls.so: tgcalls, WebRTC and our JNI (metrocalls.cpp). Configured by build.sh, which passes CALLS_TREE, CALLS_SRC, CALLS_VPX and CALLS_OPENSSL.
cmake_minimum_required(VERSION 3.22.1)
project(metrocalls C CXX ASM)

set(TGCALLS_DEPS_DIR "${CALLS_TREE}/deps")
set(STUB_DIR "${CALLS_SRC}/tgx/app/jni/tgvoip/stub")
# The recipes of Telegram X refer to their own top folder.
set(CMAKE_HOME_DIRECTORY "${CALLS_SRC}/tgx/app/jni/tgvoip")

add_compile_options(-ffunction-sections -fdata-sections -fvisibility=hidden -fvisibility-inlines-hidden -ffile-prefix-map=${CALLS_SRC}/=)
add_compile_options($<$<COMPILE_LANGUAGE:CXX>:-fno-rtti>)
# The generated JNI headers of WebRTC silence a warning that the clang of this NDK does not know yet.
add_compile_options(-Wno-unknown-warning-option)

add_library(crypto STATIC IMPORTED)
set_target_properties(crypto PROPERTIES IMPORTED_LOCATION "${CALLS_OPENSSL}/lib/libcrypto.a" INTERFACE_INCLUDE_DIRECTORIES "${CALLS_OPENSSL}/include")
add_library(ssl STATIC IMPORTED)
set_target_properties(ssl PROPERTIES IMPORTED_LOCATION "${CALLS_OPENSSL}/lib/libssl.a" INTERFACE_INCLUDE_DIRECTORIES "${CALLS_OPENSSL}/include")
target_link_libraries(ssl INTERFACE crypto)

add_library(vpx STATIC IMPORTED)
set_target_properties(vpx PROPERTIES IMPORTED_LOCATION "${CALLS_VPX}/lib/libvpx.a" INTERFACE_INCLUDE_DIRECTORIES "${CALLS_VPX}/include")

add_subdirectory("${CALLS_SRC}/libyuv" yuv EXCLUDE_FROM_ALL)
target_include_directories(yuv PUBLIC "${CALLS_SRC}/libyuv/include")
set(OPUS_BUILD_PROGRAMS OFF)
add_subdirectory("${CALLS_SRC}/opus" opus EXCLUDE_FROM_ALL)

include(AndroidNdkModules)
android_ndk_import_module_cpufeatures()

foreach(recipe LibSRTP Absl Json11 RNNoise WebRTC TgCalls)
  include("${CALLS_TREE}/recipes/Build${recipe}.cmake")
endforeach()
include("${CALLS_TREE}/recipes/SdkSources.cmake")

add_library(metrocalls SHARED metrocalls.cpp ${SDK_SOURCES})
target_include_directories(metrocalls PRIVATE
  "${WEBRTC_DIR}" "${WEBRTC_DIR}/generated" "${TGCALLS_DEPS_DIR}" "${TGCALLS_DEPS_DIR}/abseil-cpp" "${CALLS_SRC}/libyuv/include" "${STUB_DIR}" "${TGCALLS_DEPS_DIR}/webrtc_deps")
target_compile_definitions(metrocalls PRIVATE ${WEBRTC_OPTIONS})
if(${ANDROID_ABI} STREQUAL "arm64-v8a")
  target_compile_definitions(metrocalls PRIVATE WEBRTC_ARCH_ARM64 WEBRTC_HAS_NEON)
elseif(${ANDROID_ABI} STREQUAL "armeabi-v7a")
  target_compile_definitions(metrocalls PRIVATE WEBRTC_ARCH_ARM WEBRTC_ARCH_ARM_V7 WEBRTC_HAS_NEON)
endif()
target_compile_options(metrocalls PRIVATE $<$<COMPILE_LANGUAGE:CXX>:-std=c++20>)
target_link_libraries(metrocalls tgcalls vpx yuv log jnigraphics GLESv2 EGL android cpufeatures)
# Only the JNI entry points are exported; 16 KB pages for Android 15 and later.
target_link_options(metrocalls PRIVATE "-Wl,--gc-sections" "-Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/exports.map" "-Wl,-z,max-page-size=16384")
