#!/usr/bin/env bash
# Builds TDLib (and the OpenSSL it needs) from source for Android and installs the results in the app.
# Needs: NDK + CMake 3.22.1 in the Android SDK, git, curl, perl, make, gperf, and OpenSSL headers for the host (HOST_OPENSSL).
# See README.md. Usage: scripts/tdlib/build.sh   (re-run is cheap: finished steps are skipped)
set -euo pipefail

# --- pinned inputs ---
TD_VERSION=1.8.71
TD_COMMIT=f10611ee1f03f91ddae8185483a1ccfd3d664668   # "Update version to 1.8.71."; tdlib/td has no tags after v1.8.0
OPENSSL_VERSION=3.5.10                                # LTS series, supported until 2030-04
OPENSSL_SHA256=809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03   # equals the .sha256 published by the OpenSSL project
NDK_VERSION=27.2.12479018                             # the NDK TDLib is built with (Gradle builds no native code: the libraries are prebuilt by this script)
API=26                                                # minSdk of the app (app/build.gradle.kts)
ABIS="arm64-v8a armeabi-v7a x86_64"

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
CACHE=${TDLIB_CACHE:-$HOME/.cache/metrowin-tdlib}      # outside git, shared by worktrees
HOST_OPENSSL=${HOST_OPENSSL:-/opt/homebrew/opt/openssl@3}
JOBS=${JOBS:-4}

export ANDROID_NDK_ROOT=$SDK/ndk/$NDK_VERSION
export ANDROID_NDK_HOME=$ANDROID_NDK_ROOT
case "$(uname -s)" in Darwin) HOST_TAG=darwin-x86_64 ;; Linux) HOST_TAG=linux-x86_64 ;; *) echo "OS not supported"; exit 1 ;; esac
export PATH=$SDK/cmake/3.22.1/bin:$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/$HOST_TAG/bin:$PATH
TD=$CACHE/td-$TD_VERSION
for t in git curl perl make gperf cmake ninja clang; do command -v $t >/dev/null || { echo "missing tool: $t"; exit 1; }; done
[ -f "$HOST_OPENSSL/include/openssl/opensslv.h" ] || { echo "set HOST_OPENSSL to an OpenSSL install for this computer"; exit 1; }
mkdir -p "$CACHE"

# --- sources ---
if [ ! -d "$TD/.git" ]; then
  git init -q "$TD"
  git -C "$TD" fetch -q --depth 1 https://github.com/tdlib/td.git "$TD_COMMIT"
  git -C "$TD" checkout -q FETCH_HEAD
fi
[ "$(git -C "$TD" rev-parse HEAD)" = "$TD_COMMIT" ] || { echo "TDLib commit mismatch"; exit 1; }

OSSL_TGZ=$CACHE/openssl-$OPENSSL_VERSION.tar.gz
if [ ! -f "$OSSL_TGZ" ]; then
  curl -sfL -o "$OSSL_TGZ.part" "https://github.com/openssl/openssl/releases/download/openssl-$OPENSSL_VERSION/openssl-$OPENSSL_VERSION.tar.gz"
  mv "$OSSL_TGZ.part" "$OSSL_TGZ"
fi
echo "$OPENSSL_SHA256  $OSSL_TGZ" | shasum -a 256 -c - || { rm -f "$OSSL_TGZ"; exit 1; }
OSSL_SRC=$CACHE/openssl-$OPENSSL_VERSION
[ -d "$OSSL_SRC" ] || tar -xzf "$OSSL_TGZ" -C "$CACHE"

# --- OpenSSL (static) per ABI ---
for ABI in $ABIS; do
  OUT=$CACHE/openssl-out/$ABI
  [ -f "$OUT/lib/libcrypto.a" ] && continue
  case $ABI in
    arm64-v8a) T=android-arm64 EXTRA="" ;;
    armeabi-v7a) T=android-arm EXTRA="-D__ARM_MAX_ARCH__=8" ;;
    x86_64) T=android-x86_64 EXTRA="" ;;
  esac
  B=$CACHE/openssl-build/$ABI; rm -rf "$B"; mkdir -p "$B"
  (cd "$B" && LDFLAGS=-Wl,-z,max-page-size=16384 "$OSSL_SRC/Configure" $T no-shared no-tests no-docs \
      -U__ANDROID_API__ -D__ANDROID_API__=$API $EXTRA --prefix="$OUT" --libdir=lib \
    && make -j"$JOBS" build_libs && make install_dev)
  rm -rf "$B"
done

# --- Java binding: the generator runs on the host, the TDLib sources it writes are the ones the cross builds use ---
GEN=$TD/example/android
if [ ! -f "$GEN/org/drinkless/tdlib/TdApi.java" ]; then
  mkdir -p "$TD/build-host" && cd "$TD/build-host"
  # php off even where it is installed (the GitHub runners): with it TdApi.java gets javadoc, @IntDef and @Nullable, and Kotlin then refuses code that compiles without them
  cmake -GNinja -DPHP_EXECUTABLE:BOOL=OFF -DCMAKE_BUILD_TYPE=Release -DTD_GENERATE_SOURCE_FILES=ON -DOPENSSL_ROOT_DIR="$HOST_OPENSSL" "$GEN"
  cmake --build . -j "$JOBS"
  cmake --build . --target tl_generate_java
fi
[ -f "$GEN/org/drinkless/tdlib/TdApi.java" ] || { echo "TdApi.java not generated"; exit 1; }

# --- TDLib (JNI) per ABI ---
for ABI in $ABIS; do
  SO=$CACHE/tdjni-out/$ABI/libtdjni.so
  [ -f "$SO" ] && continue
  B=$CACHE/td-build/$ABI; rm -rf "$B"; mkdir -p "$B" "$(dirname "$SO")"
  (cd "$B" && cmake -GNinja -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_ROOT/build/cmake/android.toolchain.cmake" \
      -DOPENSSL_ROOT_DIR="$CACHE/openssl-out/$ABI" -DCMAKE_BUILD_TYPE=RelWithDebInfo -DANDROID_ABI=$ABI \
      -DANDROID_STL=c++_static -DANDROID_PLATFORM=android-$API -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
      -DTD_ENABLE_PCH:BOOL=ON "$GEN" \
    && cmake --build . --target tdjni -j "$JOBS")
  cp "$B/libtdjni.so" "$SO"   # POST_BUILD of tdjni already stripped it; the .debug twin stays in the build dir
  rm -rf "$B"
done

# --- install in the app ---
for ABI in $ABIS; do
  mkdir -p "$ROOT/app/src/main/jniLibs/$ABI"
  cp "$CACHE/tdjni-out/$ABI/libtdjni.so" "$ROOT/app/src/main/jniLibs/$ABI/"
done
J=$ROOT/app/src/main/java/org/drinkless/tdlib
mkdir -p "$J"
cp "$GEN/org/drinkless/tdlib/TdApi.java" "$TD/example/java/org/drinkless/tdlib/Client.java" "$J/"
echo "TDLib $TD_VERSION installed:"; ls -l "$ROOT"/app/src/main/jniLibs/*/libtdjni.so
