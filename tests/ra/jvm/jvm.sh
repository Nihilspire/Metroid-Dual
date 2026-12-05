#!/bin/bash
# tests/ra/jvm (0.50): the app's RetroAchievements on the PC, after Wario Land 2 Dual's (Dual Playbook 13). Ra.java and
# Native.java as in the APK, over native/rajni.c + ra.c + rcheevos built for the PC's JVM (testlib.c stands in for the
# core: RAM and its mirrors, the PPU's registers, the cartridge's work RAM), talking HTTP to mockserver.py (never RA's
# server) with tests/ra/mock's made-up set, under -Xcheck:jni. About a minute.
# Run: wsl -u nihilspire -- bash ~/md-build/metroid-dual/tests/ra/jvm/jvm.sh   Work: $MD_WORK/ra/jvm
set -e
HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
WORK=${MD_WORK:-$HOME/md-work}
W=${W:-$WORK/ra/jvm}
JDK=${JDK:-/usr/lib/jvm/java-25-openjdk-amd64}
ROM=${ROM:-/home/claude/md3ds/metroid.nes}
rm -rf "$W"; mkdir -p "$W/lib" "$W/classes"
RC="$ROOT/native/rcheevos"
mapfile -t RCS < <(find "$RC/src" -name '*.c' | sort)

echo "building libmetroiddual.so for the PC (rajni.c, ra.c, rcheevos, testlib.c)"
gcc -shared -fPIC -O1 -w -D_GNU_SOURCE -DRC_DISABLE_LUA=1 -DRC_HASH_NO_DISC -DRC_HASH_NO_ENCRYPTED -DRC_HASH_NO_ZIP \
  -Dmd5_init=rc_md5_init -Dmd5_append=rc_md5_append -Dmd5_finish=rc_md5_finish \
  -I"$JDK/include" -I"$JDK/include/linux" -I"$ROOT/native" -I"$RC/include" -I"$RC/src" \
  -o "$W/lib/libmetroiddual.so" "$ROOT/native/rajni.c" "$ROOT/native/ra.c" "$HERE/testlib.c" "${RCS[@]}" -lpthread -lm

echo "compiling Ra.java, Native.java, RaJniTest.java"
"$JDK/bin/javac" -nowarn --release 17 -encoding UTF-8 -d "$W/classes" \
  "$ROOT/app/src/com/jack/metroiddual/Ra.java" "$ROOT/app/src/com/jack/metroiddual/Native.java" "$HERE/RaJniTest.java"

python3 -I "$HERE/mockserver.py" "$ROOT/tests/ra/mock" "$W" "$W/port" &
MP=$!
trap 'kill $MP 2>/dev/null' EXIT
for i in $(seq 50); do [ -s "$W/port" ] && break; sleep 0.1; done
PORT=$(cat "$W/port")
echo "mock server on 127.0.0.1:$PORT"

set +e
MD_RA_VERBOSE=1 "$JDK/bin/java" -Xcheck:jni -Djava.library.path="$W/lib" -cp "$W/classes" com.jack.metroiddual.RaJniTest \
  "http://127.0.0.1:$PORT" "$W" "$ROM" 2> "$W/stderr.log"
R=$?
echo "requests: $(wc -l < "$W/requests.log"); rc_client's log: $W/stderr.log"
grep -iE "WARNING in native method|FATAL|Exception" "$W/stderr.log" | head -5
if grep -qiE "WARNING in native method|FATAL ERROR" "$W/stderr.log"; then echo "FAIL -Xcheck:jni complained"; R=1; fi

# the ACHIEVEMENTS page's JSON (Ra.achievementsJson) as the test saved it parses, with every field menu.js reads, the
# groups each achievement is in at that step, every word in the game's letters, and the icon and badges as file://
# URLs into the test's pictures folder, or "" (TEST MISSILES' "../x"; list_refetch.json is taken while b_90001.png is missing)
python3 -I - "$W" <<'EOF' || R=1
import json, os, sys
w, bad = sys.argv[1], 0
FONT = set("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789 .,/':-%!?+()<>")
want = {'title', 'icon', 'unlocked', 'total', 'points', 'pointsTotal', 'unsupported', 'list'}
row = {'b', 'id', 'pts', 'title', 'desc', 'prog', 'pct', 'time', 'type', 'rarity', 'badge'}
pics = 'file://' + os.path.join(os.path.abspath(w), 'badges') + '/'
nopic = {'list_loaded.json': {900003}, 'list_almost.json': {900003}, 'list_refetch.json': {900003, 900001}}
L, U, S, R5, A7 = 1, 2, 3, 5, 7
steps = (('list_loaded.json', {900001: L, 900002: L, 900003: L, 900004: L, 900005: L, 900006: S, 900101: L}),
         ('list_almost.json', {900001: L, 900002: R5, 900003: R5, 900004: A7, 900005: L, 900006: S, 900101: R5}),
         ('list_refetch.json', {900001: U, 900002: U, 900003: U, 900004: U, 900005: L, 900006: S, 900101: U}))
for name, buckets in steps:
    try:
        d = json.load(open(os.path.join(w, name), encoding='utf-8'))
        got = {r['id']: r['b'] for r in d['list']}
        ok = set(d) == want and all(set(r) == row for r in d['list']) and got == buckets
        words = all(set(r['title']) <= FONT and set(r['desc']) <= FONT for r in d['list']) and set(d['title']) <= FONT
        pic = d['icon'] == pics + 'g_90000.png' and all(
            r['badge'] == ('' if r['id'] in nopic[name] else pics + 'b_%d.png' % (r['id'] - 810000)) for r in d['list'])
    except Exception as e:
        ok, words, pic, got = False, False, False, e
    print(('PASS' if ok else 'FAIL') + ' the page JSON %s parses, groups %s' % (name, got))
    print(('PASS' if words else 'FAIL') + ' its words in the game\'s letters (%s)' % name)
    print(('PASS' if pic else 'FAIL') + ' its pictures as file:// URLs (%s)' % name)
    bad += (not ok) + (not words) + (not pic)
sys.exit(1 if bad else 0)
EOF
exit $R
