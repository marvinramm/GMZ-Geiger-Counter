#!/usr/bin/env bash
# SPDX-License-Identifier: CC-BY-NC-SA-4.0
# Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
#
# Builds GeigerOS and the factory test with arduino-cli and makes all files of a firmware release.
# GitHub Actions uses this script too, so the ESP32 core and library versions are only defined here.
#
#   firmware/tools/build_release.sh [folder]    default: firmware/release
#   firmware/tools/build_release.sh --setup     downloads the ESP32 core and the libraries
set -euo pipefail

CORE=3.3.10
LIBRARIES=(lvgl@9.6.1 NimBLE-Arduino@2.3.6 ArduinoJson@7.4.2)
FQBN=esp32:esp32:esp32:PartitionScheme=custom,FlashSize=16M,FlashMode=qio,FlashFreq=80,CPUFreq=240
INDEX=https://espressif.github.io/arduino-esp32/package_esp32_index.json

CLI=${ARDUINO_CLI:-arduino-cli}
PYTHON=${PYTHON:-python3}
FIRMWARE=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
SKETCH=$FIRMWARE/GeigerOS
TOOLS=$FIRMWARE/tools

if [ "${1:-}" = "--setup" ]; then
  "$CLI" core update-index --additional-urls "$INDEX"
  "$CLI" core install "esp32:esp32@$CORE" --additional-urls "$INDEX"
  "$CLI" lib install "${LIBRARIES[@]}"
  exit
fi

OUT=${1:-$FIRMWARE/release}
BUILD=${BUILD:-$FIRMWARE/build}
mkdir -p "$OUT" "$BUILD"
OUT=$(cd "$OUT" && pwd)
BUILD=$(cd "$BUILD" && pwd)

define() { sed -n "s/^#define[[:space:]]\{1,\}$1[[:space:]]\{1,\}\"\([^\"]*\)\".*/\1/p" "$SKETCH/src/core/Version.h"; }
VERSION=$(define GEIGEROS_VERSION)
MODEL=$(define GMZ_HW_MODEL)
[ -n "$VERSION" ] && [ -n "$MODEL" ] || { echo "error: GEIGEROS_VERSION or GMZ_HW_MODEL not found in Version.h" >&2; exit 1; }

echo "== Web interface"
"$PYTHON" "$TOOLS/make_web.py"
# Without this file the firmware compiles too, but with an empty page
[ -s "$SKETCH/src/net/WebPage.h" ] || { echo "error: make_web.py didn't write src/net/WebPage.h" >&2; exit 1; }

echo "== GeigerOS $VERSION for $MODEL"
"$CLI" compile --fqbn "$FQBN" --build-path "$BUILD/geigeros" "$SKETCH"
echo "== Factory test $VERSION for $MODEL"
"$CLI" compile --fqbn "$FQBN" --build-path "$BUILD/factory" --build-property "compiler.cpp.extra_flags=-DGMZ_FACTORY_TEST=1" "$SKETCH"

echo "== Packages"
PACKAGE=GeigerOS-$VERSION-$MODEL
FACTORY=$MODEL-FactoryTest-${VERSION}_full.bin
rm -f "$OUT/firmware.json"
"$PYTHON" "$TOOLS/make_package.py" "$BUILD/geigeros/GeigerOS.ino.bin" -o "$OUT/$PACKAGE.gmz" --header "$SKETCH/src/core/Version.h" \
  --manifest "$OUT/firmware.json"
"$PYTHON" "$TOOLS/make_full_image.py" --build "$BUILD/geigeros" -o "$OUT/${PACKAGE}_full.bin"
"$PYTHON" "$TOOLS/make_full_image.py" --build "$BUILD/factory" -o "$OUT/$FACTORY"
if cmp -s "$OUT/${PACKAGE}_full.bin" "$OUT/$FACTORY"; then
  echo "error: GeigerOS and the factory test are identical, GMZ_FACTORY_TEST has no effect" >&2
  exit 1
fi
"$PYTHON" "$TOOLS/make_package.py" --verify "$OUT/$PACKAGE.gmz" --manifest "$OUT/firmware.json"
(cd "$OUT" && sha256sum "$PACKAGE.gmz" "${PACKAGE}_full.bin" "$FACTORY" firmware.json > SHA256SUMS.txt && cat SHA256SUMS.txt)
