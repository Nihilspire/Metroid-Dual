#!/bin/bash
# SETTINGS > CONTROLS > CONTROLLER BUTTONS (0.57): Keymap.java on the PC (KeymapTest.java, the plain JVM), then the menu's page in headless
# Chromium fed the defaults' list (buttonstest.py). A few seconds. Metroid Fusion Dual 0.12's tests/keymap.
# Usage: bash tests/keymap/keymap.sh ROM   (the ROM for the menu's letters)
set -e
ROM=${1:?rom}
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
ANDROID_JAR=${ANDROID_JAR:-$HOME/src/platforms/android-33/android.jar}
O=$(mktemp -d)
trap 'rm -rf "$O"' EXIT
javac -nowarn --release 8 -encoding UTF-8 -cp "$ANDROID_JAR" -d "$O" \
  "$ROOT/app/src/com/jack/metroiddual/Keymap.java" "$ROOT/app/src/com/jack/metroiddual/Nes.java" "$ROOT/app/src/com/jack/metroiddual/Native.java" \
  "$ROOT/tests/keymap/KeymapTest.java"
# the plain JVM, no android.jar: Keymap and Nes must use nothing of Android's but constants (Nes's RAM reads go through Native, never
# called here, so its library is never loaded)
java -cp "$O" com.jack.metroiddual.KeymapTest "$O/describe.json"
cd "$ROOT/tests" && python3 keymap/buttonstest.py "$ROM" "$O/describe.json"
