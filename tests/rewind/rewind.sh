#!/bin/bash
# REWIND (0.57, native/rewind.c) on the PC with the desktop driver (native/drive.c), as Dual Playbook 05 asks:
#  - every step back rebuilds exactly the state taken (its hash), over a walk, a branch (walk B after going back) and back
#    through both;
#  - going back then replaying walk A from there ends on the same memory and picture as walk A did;
#  - REWIND on with nothing held changes nothing (the same walk with it off ends the same);
#  - a slot load clears the history (nothing to step back to after it);
#  - the cost: microseconds a state, bytes a frame, memory;
#  - a load then a save: the bytes FCEUmm rebuilds on load, counted apart, the same after a REWIND step as after a slot load.
# Usage: bash tests/rewind/rewind.sh ROM   (FCEUMM=path to libretro-fceumm; about 20 seconds)
set -u
ROM=${1:?rom}
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
FCEUMM=${FCEUMM:-/home/claude/md3ds/src/fceumm}
(cd "$ROOT/native" && make -s TARGET=host FCEUMM="$FCEUMM" host 2>&1 | grep -iE "error|warning: impl" )
D=$ROOT/out/host/drive
T=$(mktemp -d); cd "$T"
fail=0; ok() { echo "ok   $1"; }; bad() { echo "FAIL $1"; fail=$((fail+1)); }

# into the game from power on: the title, START, START again, and the "START" tune; Samus stands in Brinstar
cat > s.txt <<EOF
run 90
tap T
run 40
tap T
run 600
peek 1D 2
save start.st
EOF
$D "$ROM" s.txt 2>/dev/null > s.out
grep -q "001D: 00 03" s.out && ok "a start state in play (game mode 0, routine 3)" || { bad "no start state in play: $(cat s.out)"; }

cat > a.txt <<EOF
load start.st
run 2
rw 1 32
walk 300 1 0
ramhash A_end
rwinfo
back 100
walk 200 2 0
rwinfo
back 200
step1
walk 101 1 199
ramhash A_replayed
back 400
rwinfo
EOF
$D "$ROM" a.txt 2>/dev/null > a.out
cat a.out | sed 's/^/     /'
n=$(grep -c "rebuilt wrong 0" a.out); [ "$n" = 4 ] && ok "every step back rebuilt the state taken (4 runs back)" || bad "a step back rebuilt the wrong state"
A1=$(awk '/ramhash A_end /{print $3}' a.out); A2=$(awk '/ramhash A_replayed /{print $3}' a.out)
[ -n "$A1" ] && [ "$A1" = "$A2" ] && ok "back then walk A again: the same memory and picture ($A1)" || bad "replay differs: $A1 vs $A2"
grep -q "back 400: .* at oldest [1-9]" a.out && ok "going past the oldest stops there (NO FURTHER BACK)" || bad "never reached the oldest"

# ON with nothing held changes nothing: the same walk with REWIND off
cat > b.txt <<EOF
load start.st
run 2
walk 300 1 0
ramhash A_end
EOF
B1=$($D "$ROM" b.txt 2>/dev/null | awk '/ramhash A_end /{print $3}')
[ "$A1" = "$B1" ] && ok "REWIND on, nothing held: the same as off ($B1)" || bad "REWIND on changed play: $A1 vs $B1"

# a slot load clears the history
cat > c.txt <<EOF
load start.st
run 2
rw 1 32
walk 120 3 0
load start.st
rwinfo
step1
EOF
$D "$ROM" c.txt 2>/dev/null > c.out
grep -q "rwinfo states 0 " c.out && grep -q "rw_step -1" c.out && ok "a load clears the history" || bad "a load kept the history: $(cat c.out)"

# cost: 3600 frames (a minute) of play
cat > d.txt <<EOF
load start.st
run 2
rw 1 32
walk 3600 5 0
rwinfo
EOF
cost=$( { /usr/bin/time -f "%e s %M KB" $D "$ROM" d.txt 2>&1 >&3 | grep " s "; } 3>&1 | tr '\n' ' ')
echo "     on:  $cost"
cat > e.txt <<EOF
load start.st
run 2
walk 3600 5 0
EOF
echo "     off: $( { /usr/bin/time -f "%e s %M KB" $D "$ROM" e.txt 2>&1 >/dev/null; } | grep " s ")"

# A load then a save: FCEUmm keeps the triangle wave's step counter (TRIS) unmasked while it plays and masks it to its 5 bits
# on a load, so a state loaded and saved again can differ there, and nowhere else. The same after a REWIND step (rwdiff:
# what differs from the state kept) as after a slot load.
cat > f.txt <<EOF
load start.st
run 2
walk 300 1 0
save x.st
load x.st
save y.st
EOF
$D "$ROM" f.txt >/dev/null 2>&1
cat > g.txt <<EOF
load start.st
run 2
rw 1 32
walk 300 1 0
back 5
step1
rwdiff
EOF
$D "$ROM" g.txt 2>/dev/null | grep rwdiff > g.out
python3 - x.st y.st g.out <<'PY' && ok "a load then a save differs only in TRIS, after a REWIND step as after a slot load" || bad "a load then a save differs outside TRIS"
import sys
x = open(sys.argv[1], 'rb').read(); y = open(sys.argv[2], 'rb').read()
t = x.find(b'TRIS') + 8; tris = range(t, t + 4)
slot = [i for i in range(len(x)) if x[i] != y[i]]
rw = [int(w.split(':')[0], 16) for w in open(sys.argv[3]).read().split()[1:] if ':' in w]
print('     slot load then save: %d bytes differ of %d %s; REWIND step: %d %s; TRIS at %x' % (len(slot), len(x), [hex(i) for i in slot], len(rw), [hex(i) for i in rw], t))
sys.exit(0 if all(i in tris for i in slot + rw) else 1)
PY

rm -rf "$T"
[ $fail = 0 ] && echo "rewind: all ok" || echo "rewind: $fail FAILED"
exit $fail
