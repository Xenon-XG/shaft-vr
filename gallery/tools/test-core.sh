#!/usr/bin/env bash
# Run the same Java projection code on a desktop CPU and keep the resulting PNGs for review.
set -euo pipefail
base="$(cd "$(dirname "$0")/../.." && pwd)"
out="${VR_TEST_OUTPUT:-$base/gallery/build/checks}"
cache="${VR_CACHE:-$base/gallery/build/downloads}"
mkdir -p "$out/classes" "$cache"
if ! test -f "$cache/ort124.jar"; then
  curl -fsSL --retry 3 --max-time 240 https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime/onnxruntime/1.24.3/onnxruntime-1.24.3.jar -o "$cache/ort124.jar"
fi
echo "ca7664d1bec1527606629cdae0803beb124ef47cadd90e2f0201b092141ec107  $cache/ort124.jar" | sha256sum -c -
model="${SHAFT_VR_MODEL:-$cache/da2-u8.onnx}"
if ! test -f "$model"; then
  curl -fsSL --retry 3 --max-time 240 https://huggingface.co/onnx-community/depth-anything-v2-small/resolve/f7421df0cc30f121782ab050d42f0a423291dcde/onnx/model_uint8.onnx -o "$model"
fi
echo "fcf51f1b230362b28690bb9d1809bf0431f29cad20534e3f589bd7285547f20d  $model" | sha256sum -c -
java -Djava.awt.headless=true "$base/gallery/tools/Postcards.java" "$out"
javac --release 17 -encoding UTF-8 -cp "$cache/ort124.jar" -d "$out/classes" \
  "$base"/gallery/src/io/xenon/shaftvr/{DepthEstimator,DepthMap,Parallax}.java \
  "$base/gallery/test/GalleryTest.java"
java -Djava.awt.headless=true -cp "$out/classes:$cache/ort124.jar" io.xenon.shaftvr.GalleryTest "$model" "$out"
