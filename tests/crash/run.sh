#!/bin/bash
# tests/crash (0.17): what went wrong last run.
#   bash tests/crash/run.sh
# 1. native/crashlog.c on the PC: real crashes in child processes (a bad write three calls deep, abort(), a divide by
#    zero, a frame pointer into nowhere); each report checked, and the child must still die of its own signal.
#    The deep one's frames are named with addr2line: deep3, deep2, deep1 must be there in that order.
# 2. CrashReport.java (the app's own file) on the PC's JVM: the trail, the Java handler, when a report is written, its
#    sections, the tombstone's readable parts, pruning.
set -e
HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
W=${MD_WORK:-$HOME/md-work}/crash
rm -rf "$W"; mkdir -p "$W/java"
clang -O1 -g -fno-omit-frame-pointer -o "$W/nativetest" "$HERE/nativetest.c" "$ROOT/native/crashlog.c"
"$W/nativetest" "$W/report.txt" > "$W/native.log" || { cat "$W/native.log"; echo "native: FAILED"; exit 1; }
grep -E '^(ok|FAIL)' "$W/native.log"
tail -1 "$W/native.log"
# the deep case on its own, its frames named by addr2line (offsets from the load address: what llvm-symbolizer takes for libmetroiddual.so)
cat > "$W/one.c" <<'EOF'
#include "crashlog.h"
#include <stdlib.h>
__attribute__((noinline)) void deep3(volatile int *p) { *p = 1; }
__attribute__((noinline)) void deep2(volatile int *p) { deep3(p); __asm__ volatile(""); }
__attribute__((noinline)) void deep1(volatile int *p) { deep2(p); __asm__ volatile(""); }
int main(int c, char **v) { crashlog_install(v[1]); deep1((volatile int *)16); return 0; }
EOF
clang -O1 -g -fno-omit-frame-pointer -I"$ROOT/native" -o "$W/one" "$W/one.c" "$ROOT/native/crashlog.c"
"$W/one" "$W/one.txt" 2>/dev/null || true
grep -o 'one+0x[0-9a-f]*' "$W/one.txt" | sed 's/one+//' | addr2line -f -e "$W/one" | grep -v '^/' | grep -v '^??' > "$W/names.txt" || true
names=$(tr '\n' ' ' < "$W/names.txt")
echo "deep case frames: $names"
case "$names" in *"deep3 deep2 deep1 main"*) echo "ok   frames by name: deep3 deep2 deep1 main";; *) echo "FAIL frames by name"; exit 1;; esac
# 2. Java
javac -nowarn -d "$W/java" "$ROOT/app/src/com/jack/metroiddual/CrashReport.java" "$HERE/CrashReportTest.java"
mkdir -p "$W/javadir"
java -cp "$W/java" com.jack.metroiddual.CrashReportTest "$W/javadir"
