#!/usr/bin/env bash
# Build the offline, login-free renderer with SDK 36 + JDK 17. No Gradle, no account or upstream keys.
set -euo pipefail
base="$(cd "$(dirname "$0")/../.." && pwd)"
: "${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK installation}"
abi="${VR_ABI:-arm64-v8a}"
case "$abi" in arm64-v8a|x86_64) ;; *) echo "Expected arm64-v8a or x86_64" >&2; exit 1;; esac
out="${VR_OUTPUT:-$base/gallery/build}"
mkdir -p "$out"
out="$(cd "$out" && pwd)"
tmp="$(mktemp -d "$out/work-XXXXXX")"
trap 'rm -rf -- "$tmp"' EXIT
export PATH="$ANDROID_HOME/build-tools/36.0.0:$PATH"
android="$ANDROID_HOME/platforms/android-36/android.jar"
cache="${VR_CACHE:-$out/downloads}"
mkdir -p "$cache" "$tmp/classes" "$tmp/pack/lib/$abi" "$tmp/assets"
source "$base/gallery/tools/fetch-verified.sh"
fetch_central "$cache/ort-124.aar" 67397e4a970e75617f765d2015ceaf911917e1d822276cfb5792744e8085cbce \
  'com/microsoft/onnxruntime/onnxruntime-android/1.24.3/onnxruntime-android-1.24.3.aar'
fetch_central "$cache/meta.aar" d3598cf819cea84a72c00152898d63cac1dab7ed24b88e859df7554785466693 \
  'com/meta/metavr/metavr-os-jsdk/207/metavr-os-jsdk-207.aar'
fetch_depth "$cache/da2-u8.onnx"
unzip -q "$cache/ort-124.aar" classes.jar "jni/$abi/*" -d "$tmp/ort"
unzip -q "$cache/meta.aar" classes.jar -d "$tmp/meta"
cp "$tmp/ort/jni/$abi/"*.so "$tmp/pack/lib/$abi/"
cp "$cache/da2-u8.onnx" "$tmp/assets/depth-v2-small-uint8.onnx"
cp -R "$base/gallery/assets/." "$tmp/assets/"
cp "$base/LICENSE" "$tmp/assets/licenses/GPL-2.0.txt"
java -Djava.awt.headless=true "$base/gallery/tools/Postcards.java" "$tmp/assets"
javac --release 17 -encoding UTF-8 -cp "$android:$tmp/ort/classes.jar:$tmp/meta/classes.jar" \
  -d "$tmp/classes" "$base"/gallery/src/io/xenon/shaftvr/*.java
jar --create --file "$tmp/gallery.jar" -C "$tmp/classes" .
d8 --release --min-api 24 --lib "$android" --classpath "$tmp/meta/classes.jar" \
   --output "$tmp/pack" "$tmp/gallery.jar" "$tmp/ort/classes.jar"
aapt2 compile --dir "$base/gallery/preview/res" -o "$tmp/res.zip"
aapt2 link -I "$android" --manifest "$base/gallery/preview/AndroidManifest.xml" \
  -A "$tmp/assets" -o "$tmp/unsigned.apk" "$tmp/res.zip"
(cd "$tmp/pack" && zip -q -0 "$tmp/unsigned.apk" classes*.dex lib/"$abi"/*.so)
zipalign -f -P 16 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
# Private development-only key in ignored build output. Never distribute the keystore.
key="$out/gallery-debug.jks"
if ! test -f "$key"; then
  keytool -genkeypair -keystore "$key" -alias gallery-debug -storepass android -keypass android \
    -keyalg RSA -keysize 3072 -validity 3650 -dname "CN=Shaft VR Local Gallery Debug" -noprompt
fi
apk="$out/Shaft-VR-Gallery-$abi.apk"
apksigner sign --ks "$key" --ks-key-alias gallery-debug --ks-pass pass:android --key-pass pass:android \
  --v4-signing-enabled false --out "$apk" "$tmp/aligned.apk"
apksigner verify --verbose "$apk"
zipalign -c -P 16 4 "$apk"
aapt dump badging "$apk" | grep -E '^package:|^launchable-activity:|^native-code:'
if aapt dump permissions "$apk" | grep -q 'uses-permission:'; then
  echo "The standalone gallery must not request any permissions" >&2; exit 1
fi
sha256sum "$apk"
