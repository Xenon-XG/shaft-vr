#!/usr/bin/env bash
# Shared, checksum-first download helper. Never use the app's Pixiv client for model/tool downloads.
verified() {
  local file="$1" hash="$2"
  test -s "$file" && echo "$hash  $file" | sha256sum -c --status -
}
fetch_verified() {
  local file="$1" hash="$2" staged url
  shift 2
  if verified "$file" "$hash"; then echo "Verified cache: $(basename "$file")"; return 0; fi
  mkdir -p "$(dirname "$file")"
  staged="$(mktemp "$(dirname "$file")/.vr-download-XXXXXX")"
  for url in "$@"; do
    echo "Fetching $(basename "$file") via $(cut -d/ -f3 <<< "$url")"
    if curl --fail --location --silent --show-error --retry 1 --retry-all-errors --retry-delay 2 \
      --connect-timeout 15 --max-time 180 --proto '=https' --proto-redir '=https' \
      "$url" -o "$staged" && verified "$staged" "$hash"; then
      mv "$staged" "$file"
      echo "Verified SHA-256: $(basename "$file")"
      return 0
    fi
    echo "Unavailable or failed checksum; trying the next pinned mirror." >&2
  done
  rm -f -- "$staged"
  echo "Unable to acquire a verified copy of $(basename "$file")" >&2
  return 1
}
fetch_central() {
  local file="$1" hash="$2" path="$3"
  fetch_verified "$file" "$hash" \
    "https://maven-central.storage-download.googleapis.com/maven2/$path" \
    "https://repo.maven.apache.org/maven2/$path" \
    "https://repo1.maven.org/maven2/$path"
}
fetch_depth() {
  local model="$1" sha=5d55b02762e1907589158af3e366bd61ddf648155852a07bbf5e3a074639fcf8
  local origin=https://huggingface.co/onnx-community/depth-anything-v2-small/resolve/f7421df0cc30f121782ab050d42f0a423291dcde/onnx
  fetch_verified "$model" "$sha" "$origin/model_q4.onnx"
}
