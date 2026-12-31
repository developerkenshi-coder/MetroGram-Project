#!/usr/bin/env bash
# Builds libmetrocalls.so (tgcalls + WebRTC, one-to-one and group calls) from source for Android and installs it in the app, with the Java classes of WebRTC.
# The CMake recipes are those of Telegram X (GPL-3.0, same licence as this app); every input is pinned to a git commit, which fixes its content.
# Needs: NDK + CMake 3.22.1 in the Android SDK, git, perl, make, and the OpenSSL built by scripts/tdlib/build.sh (run that first).
# See README.md. Usage: scripts/calls/build.sh   (re-run is cheap: finished steps are skipped)
set -euo pipefail

# --- pinned inputs (name url commit [sparse folders]) ---
NDK_VERSION=27.2.12479018
API=26
ABIS=${ABIS:-"arm64-v8a armeabi-v7a x86_64"}
PINS="
tgx         https://github.com/TGX-Android/Telegram-X                        ec7971cf821afc81822eb6e1bfb8d2e668f44e8a app/jni/tgvoip thirdparty/WebRTC
tgcalls     https://github.com/TGX-Android/tgcalls                           f27ba2ebfe24b0baab8e0a5c89650412dcc175de
webrtc      https://github.com/TGX-Android/webrtc                            a9720a84a423c78d1fd71f26c574172d4a793649
abseil-cpp  https://github.com/abseil/abseil-cpp                             d9b93ccc244c39cb02fc9a3413dbeeed0ac95e70
libsrtp     https://github.com/cisco/libsrtp                                 64e5ecf17f546428a3ecd23851489a959a8ba0dd
rnnoise     https://github.com/xiph/rnnoise                                  1cbdbcf1283499bbb2230a6b0f126eb9b236defd
libvpx      https://github.com/webmproject/libvpx                            6df3ec34557879fff673706f4a1d9fbd0f3a6f0e
libyuv      https://chromium.googlesource.com/libyuv/libyuv                  b56492e2dfc064f65ef27fed9c45d9bbfc2e2ad2
opus        https://github.com/xiph/opus                                     4e56a2e244036a11f341c2b72739f4840ee91f88
third_party https://chromium.googlesource.com/chromium/src/third_party       63d42f6e6a54c9463fcb599001ca81ff2fd3dc8e jni_zero pffft rnnoise
"

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
CACHE=${CALLS_CACHE:-$HOME/.cache/metrowin-calls}      # outside git, shared by worktrees
TDCACHE=${TDLIB_CACHE:-$HOME/.cache/metrowin-tdlib}
JOBS=${JOBS:-8}
NDK=$SDK/ndk/$NDK_VERSION
case "$(uname -s)" in Darwin) HOST_TAG=darwin-x86_64 ;; Linux) HOST_TAG=linux-x86_64 ;; *) echo "OS not supported"; exit 1 ;; esac
LLVM=$NDK/toolchains/llvm/prebuilt/$HOST_TAG
export PATH=$SDK/cmake/3.22.1/bin:$PATH
for t in git perl make cmake ninja; do command -v $t >/dev/null || { echo "missing tool: $t"; exit 1; }; done
for ABI in $ABIS; do [ -f "$TDCACHE/openssl-out/$ABI/lib/libcrypto.a" ] || { echo "run scripts/tdlib/build.sh first (OpenSSL for $ABI is missing)"; exit 1; }; done

# --- sources ---
SRC=$CACHE/src
mkdir -p "$SRC"
echo "$PINS" | while read -r name url commit folders; do
  [ -n "$name" ] || continue
  d=$SRC/$name
  [ -d "$d/.git" ] || { git init -q "$d"; git -C "$d" remote add origin "$url"; }
  [ "$(git -C "$d" rev-parse -q --verify HEAD || true)" = "$commit" ] && continue
  [ -z "$folders" ] || git -C "$d" sparse-checkout set --cone $folders
  git -C "$d" fetch -q --depth 1 --filter=blob:none origin "$commit" </dev/null
  git -C "$d" checkout -qf "$commit" </dev/null
  [ "$(git -C "$d" rev-parse HEAD)" = "$commit" ] || { echo "$name is not at $commit"; exit 1; }
done

# --- the tree the recipes expect (links) and the recipes without H.264 software codec, ffmpeg and Opus DRED ---
T=$CACHE/tree
rm -rf "$T"; mkdir -p "$T/deps/webrtc_deps" "$T/recipes"
for d in tgcalls webrtc abseil-cpp libsrtp rnnoise; do ln -s "$SRC/$d" "$T/deps/$d"; done
# Chromium's third_party, plus the libraries WebRTC includes as "third_party/<name>/..." and Chromium keeps in repositories of their own.
mkdir "$T/deps/webrtc_deps/third_party"
for d in "$SRC"/third_party/*/; do ln -s "${d%/}" "$T/deps/webrtc_deps/third_party/$(basename "$d")"; done
for d in libyuv libsrtp; do rm -f "$T/deps/webrtc_deps/third_party/$d"; ln -s "$SRC/$d" "$T/deps/webrtc_deps/third_party/$d"; done
ln -s "$SRC/tgx/app/jni/tgvoip/third_party/webrtc_deps/experiments" "$T/deps/webrtc_deps/experiments"
R=$SRC/tgx/app/jni/tgvoip
cp "$R"/Build{LibSRTP,Absl,Json11,RNNoise}.cmake "$T/recipes/"
# Calls work with VP8, VP9 (libvpx) and the H.264/H.265 of the phone (MediaCodec): no software H.264, no ffmpeg.
sed -E '/(openh264|avcodec|WEBRTC_USE_H264|WEBRTC_OPUS_SUPPORT_DRED|h264_decoder_impl|h264_encoder_impl|h264_color_space)/d' "$R/BuildWebRTC.cmake" > "$T/recipes/BuildWebRTC.cmake"
# -Werror goes too: the pinned sources warn with the clang of this NDK.
sed -E -e '/TGCALLS_ENABLE_OPUS_DRED/d' -e 's/ -Werror / /' "$R/BuildTgCalls.cmake" > "$T/recipes/BuildTgCalls.cmake"
# The JNI sources of the Java SDK of WebRTC, the same list Telegram X builds.
{ echo 'set(SDK_SOURCES'; grep -E '^\s*"\$\{(WEBRTC_DIR\}/sdk|TGCALLS_DEPS_DIR\}/webrtc_deps/third_party/jni_zero)' "$R/CMakeLists.txt"; echo ')'; } > "$T/recipes/SdkSources.cmake"

# --- libvpx and the library, per ABI ---
for ABI in $ABIS; do
  VPX=$CACHE/vpx-out/$ABI
  if [ ! -f "$VPX/lib/libvpx.a" ]; then
    EXTRA="--enable-neon" FLAGS="" AS_CMD=""
    case $ABI in
      arm64-v8a) TRIPLE=aarch64-linux-android TARGET=arm64-android-gcc ;;
      armeabi-v7a) TRIPLE=armv7a-linux-androideabi TARGET=armv7-android-gcc FLAGS="-march=armv7-a -mfloat-abi=softfp -mfpu=neon -mthumb -I$NDK/sources/android/cpufeatures" ;;
      x86_64) TRIPLE=x86_64-linux-android TARGET=x86_64-android-gcc EXTRA="--as=yasm" FLAGS="-march=x86-64 -msse4.2 -mpopcnt" AS_CMD=$LLVM/bin/yasm ;;
    esac
    B=$CACHE/vpx-build/$ABI; rm -rf "$B"; mkdir -p "$B"
    (
      cd "$B"
      export CC="$LLVM/bin/clang --target=$TRIPLE$API" CXX="$LLVM/bin/clang++ --target=$TRIPLE$API" AR=$LLVM/bin/llvm-ar NM=$LLVM/bin/llvm-nm RANLIB=$LLVM/bin/llvm-ranlib STRIP=$LLVM/bin/llvm-strip
      export LD="$CC" AS="${AS_CMD:-$CC -c}" CFLAGS="-O3 -fPIC -fvisibility=hidden -ffunction-sections -fdata-sections $FLAGS" PATH=$LLVM/bin:$PATH
      export CXXFLAGS="$CFLAGS -std=c++17" ASFLAGS="-D__ANDROID__"
      [ -z "$AS_CMD" ] || export ASFLAGS=""
      "$SRC/libvpx/configure" --target=$TARGET --prefix="$VPX" --libc="$LLVM/sysroot" $EXTRA --enable-runtime-cpu-detect --disable-docs --enable-pic --enable-static --enable-small \
        --enable-realtime-only --enable-vp8 --enable-vp9 --disable-webm-io --disable-examples --disable-tools --disable-debug --disable-unit-tests --disable-libyuv --size-limit=8192x8192 >configure.log
      make -j"$JOBS" >make.log && make install >>make.log
    )
    rm -rf "$B"
  fi

  B=$CACHE/calls-build/$ABI
  cmake -GNinja -S "$HERE" -B "$B" -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DCMAKE_BUILD_TYPE=Release -DANDROID_ABI=$ABI -DANDROID_STL=c++_static \
    -DANDROID_PLATFORM=android-$API -DCALLS_TREE="$T" -DCALLS_SRC="$SRC" -DCALLS_VPX="$VPX" -DCALLS_OPENSSL="$TDCACHE/openssl-out/$ABI"
  cmake --build "$B" --target metrocalls -j "$JOBS"
  mkdir -p "$ROOT/app/src/main/jniLibs/$ABI"
  "$LLVM/bin/llvm-strip" --strip-unneeded -o "$ROOT/app/src/main/jniLibs/$ABI/libmetrocalls.so" "$B/libmetrocalls.so"
done

# --- the Java classes of WebRTC the library calls (not in git, like the TDLib binding) ---
J=$ROOT/app/src/main/java
rm -rf "$J/org/webrtc" "$J/org/jni_zero"
W=$SRC/webrtc
for d in "$W/rtc_base/java/src" "$W/sdk/android/api" "$W/sdk/android/src/java" "$W/generated/java" "$SRC/third_party/jni_zero/java/src" "$SRC/tgx/thirdparty/WebRTC/src/java"; do
  [ -d "$d" ] || continue
  (cd "$d" && find org -name '*.java' ! -name JniResetterRule.java ! -name Dav1dDecoder.java ! -name LibaomAv1Encoder.java | while read -r f; do mkdir -p "$J/$(dirname "$f")"; cp "$f" "$J/$f"; done)
done

# Live captions: a copy of what goes to the speaker is handed to PlaybackTap (app code).
T_JAVA=$J/org/webrtc/audio/WebRtcAudioTrack.java
perl -pi -e 's/^(\s*)(int bytesWritten = audioTrack\.write\(byteBuffer, sizeInBytes, AudioTrack\.WRITE_BLOCKING\);)/$1org.telegram.messenger.voip.PlaybackTap.samples(byteBuffer, sizeInBytes, audioTrack.getSampleRate(), audioTrack.getChannelCount());\n$1$2/' "$T_JAVA"
grep -q PlaybackTap "$T_JAVA" || { echo "WebRtcAudioTrack changed: the captions tap did not apply" >&2; exit 1; }

# The same for the microphone, before WebRTC blanks a muted one: who talks, and "you are muted".
T_JAVA=$J/org/webrtc/audio/WebRtcAudioRecord.java
perl -pi -e 's/^(\s*)(if \(microphoneMute\) \{)/$1org.telegram.messenger.voip.PlaybackTap.recorded(byteBuffer, bytesRead);\n$1$2/' "$T_JAVA"
grep -q PlaybackTap "$T_JAVA" || { echo "WebRtcAudioRecord changed: the microphone tap did not apply" >&2; exit 1; }

echo "calls library installed:"; ls -l "$ROOT"/app/src/main/jniLibs/*/libmetrocalls.so
