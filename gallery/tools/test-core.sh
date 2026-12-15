#!/usr/bin/env bash
# Run the same Java projection code on a desktop CPU and keep the resulting PNGs for review.
set -euo pipefail
base="$(cd "$(dirname "$0")/../.." && pwd)"
out="${VR_TEST_OUTPUT:-$base/gallery/build/checks}"
cache="${VR_CACHE:-$base/gallery/build/downloads}"
mkdir -p "$out/classes" "$cache"
source "$base/gallery/tools/fetch-verified.sh"
fetch_central "$cache/ort124.jar" ca7664d1bec1527606629cdae0803beb124ef47cadd90e2f0201b092141ec107 \
  'com/microsoft/onnxruntime/onnxruntime/1.24.3/onnxruntime-1.24.3.jar'
model="${SHAFT_VR_MODEL:-$cache/da2-q4.onnx}"
if test -n "${SHAFT_VR_MODEL:-}"; then
  verified "$model" 5d55b02762e1907589158af3e366bd61ddf648155852a07bbf5e3a074639fcf8 || {
    echo "Supplied model is missing or failed its SHA-256 check" >&2; exit 1;
  }
else
  fetch_depth "$model"
fi
java -Djava.awt.headless=true "$base/gallery/tools/Postcards.java" "$out"
javac --release 17 -encoding UTF-8 -cp "$cache/ort124.jar" -d "$out/classes" \
  "$base"/gallery/src/io/xenon/shaftvr/{DepthEstimator,DepthMap,Parallax}.java \
  "$base/gallery/test/GalleryTest.java"
java -Djava.awt.headless=true -cp "$out/classes:$cache/ort124.jar" io.xenon.shaftvr.GalleryTest "$model" "$out"
