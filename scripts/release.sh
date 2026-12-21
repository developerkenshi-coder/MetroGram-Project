#!/usr/bin/env bash
# Builds the signed release APKs of MetroGram: release/MetroGram-<version>.apk (every processor), one -<abi>.apk for each, and their .sha256.
# Needs, both outside git (never commit them):
#   local.properties     telegram.api_id=... and telegram.api_hash=...   (my.telegram.org)
#   keystore.properties  storeFile=..., storePassword=..., keyAlias=..., keyPassword=...   (see docs/rilascio.md)
# Gradle signs the APK with that key (app/build.gradle.kts); this script checks it, names it and hashes it.
# Usage: scripts/release.sh
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
export ANDROID_HOME=$SDK
ABIS="arm64-v8a armeabi-v7a x86_64"

# The values are tested, never printed.
KP=keystore.properties; [ -f "$KP" ] || KP="$HOME/.metrogram/keystore.properties"
prop() { sed -n "s/^$2[[:space:]]*=[[:space:]]*//p" "$1" | tail -n 1 | tr -d '\r'; }
[ -f local.properties ] || { echo "missing local.properties (telegram.api_id, telegram.api_hash)"; exit 1; }
[ -n "$(prop local.properties telegram.api_id)" ] && [ -n "$(prop local.properties telegram.api_hash)" ] || { echo "local.properties lacks telegram.api_id or telegram.api_hash"; exit 1; }
[ -f "$KP" ] || { echo "missing keystore.properties: see docs/rilascio.md (an unsigned release is of no use)"; exit 1; }
for k in storeFile storePassword keyAlias keyPassword; do
  [ -n "$(prop "$KP" $k)" ] || { echo "$KP lacks $k"; exit 1; }
done
[ -f "$(prop "$KP" storeFile)" ] || [ -f "$ROOT/$(prop "$KP" storeFile)" ] || { echo "the keystore file named in keystore.properties does not exist"; exit 1; }

BT=$(ls "$SDK/build-tools" | sort -V | tail -n 1)
APKSIGNER=$SDK/build-tools/$BT/apksigner
AAPT2=$SDK/build-tools/$BT/aapt2
[ -x "$APKSIGNER" ] && [ -x "$AAPT2" ] || { echo "no apksigner or aapt2 in $SDK/build-tools"; exit 1; }

# TDLib: built from source by its own script when a library is missing.
missing=0
for a in $ABIS; do [ -f "app/src/main/jniLibs/$a/libtdjni.so" ] || missing=1; done
[ -f app/src/main/java/org/drinkless/tdlib/TdApi.java ] || missing=1
[ $missing = 0 ] || scripts/tdlib/build.sh
# The call library (tgcalls and WebRTC), after TDLib: it takes OpenSSL from there.
missing=0
for a in $ABIS; do [ -f "app/src/main/jniLibs/$a/libmetrocalls.so" ] || missing=1; done
[ -f app/src/main/java/org/webrtc/SurfaceViewRenderer.java ] || missing=1
[ $missing = 0 ] || scripts/calls/build.sh

./gradlew clean assembleRelease -PabiSplit --no-daemon -q
APK=app/build/outputs/apk/release/app-universal-release.apk
[ -f "$APK" ] || { echo "no $APK: the release was not signed (check keystore.properties)"; exit 1; }

# The APK must be signed by the release key (v2 or better), nothing else, and have both native libraries for every ABI.
CERTS=$("$APKSIGNER" verify --verbose --print-certs "$APK")
case "$CERTS" in *"scheme (APK Signature Scheme v2): true"*|*"scheme (APK Signature Scheme v3): true"*) ;; *) echo "no v2/v3 signature"; exit 1 ;; esac
case "$CERTS" in *"Number of signers: 1"*) ;; *) echo "not exactly one signer"; exit 1 ;; esac
LISTING=$(unzip -l "$APK")   # in a variable: "grep -q" on a pipe would close it early and fail under pipefail
for a in $ABIS; do for l in libtdjni libmetrocalls; do case "$LISTING" in *"lib/$a/$l.so"*) ;; *) echo "$l.so for $a is not in the APK"; exit 1 ;; esac; done; done
BADGING=$("$AAPT2" dump badging "$APK")
VERSION=$(echo "$BADGING" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p")
[ -n "$VERSION" ] || { echo "no versionName in the APK"; exit 1; }

mkdir -p release
OUT=release/MetroGram-$VERSION.apk
cp "$APK" "$OUT"
( cd release && shasum -a 256 "MetroGram-$VERSION.apk" > "MetroGram-$VERSION.apk.sha256" )
# One smaller APK for each processor, next to the universal one.
for a in $ABIS; do
  cp "app/build/outputs/apk/release/app-$a-release.apk" "release/MetroGram-$VERSION-$a.apk"
  "$APKSIGNER" verify "release/MetroGram-$VERSION-$a.apk"
  ( cd release && shasum -a 256 "MetroGram-$VERSION-$a.apk" > "MetroGram-$VERSION-$a.apk.sha256" )
done

echo
echo "$OUT"
cat "$OUT.sha256"
echo "$BADGING" | sed -n "s/^package: name='\([^']*\)' versionCode='\([^']*\)'.*/package \1, versionCode \2, versionName $VERSION/p"
# What the launcher checks the download against: the fingerprint of the signing certificate.
echo "Signing certificate SHA-256: $(echo "$CERTS" | sed -n -e 's/^Signer #1 certificate SHA-256 digest: //p' -e 's/^V[0-9.]* Signer: certificate SHA-256 digest: //p' | awk 'NR==1')"
