package com.jack.metroiddual;

import java.util.Arrays;

/**
 * FILL SCREEN: what lies past the NES screen, for the 3D view (same as linux/rooms3d.c).
 *
 * The game only keeps the 256x224 picture, so a 16:9 window has nothing to draw at its sides. The rooms are in the
 * player's ROM though: the place on the world map is found by holding the decoded rooms against the tiles on screen,
 * and followed by the scroll from frame to frame (rooms repeat side by side, so one frame alone can't tell). All round
 * the screen every map cell of the same area is shown as its own room (0.52: through doors and closed walls too, so a
 * wall room is there before the game scrolls to it). Only where the map has no room of this area (an empty cell,
 * another area past an elevator) the nearest room's last block row or column is carried on, so walls, floors and lava
 * don't stop there. Used on the GL thread only.
 */
final class Rooms3D {
    private static final class Room {
        final byte[] t = new byte[960], p = new byte[960];
        int doorL = -1, doorR = -1, top, bottom, left, right;
    }
    private static final int[] BANK = { 1, 2, 4, 3, 5 }, O4 = { 0, 1, 32, 33 };
    private final Room[][] rooms = new Room[5][64];
    private final int[] count = new int[5];
    private final byte[] area = new byte[1024];
    private byte[] rom = new byte[0];
    private boolean ready;

    private static int off(int bank, int addr) { return 16 + bank * 0x4000 + ((addr - 0x8000) & 0x3FFF); }
    private int rb(int o) { return o >= 0 && o < rom.length ? rom[o] & 255 : 0xFF; }
    private int rw(int o) { return rb(o) | rb(o + 1) << 8; }
    private int map(int x, int y) { return x < 0 || y < 0 || x > 31 || y > 31 ? 0xFF : rb(0x254E + y * 32 + x); }
    private static boolean open(int t) { return t == 0xFF || t >= 0xA0; }

    /** A room of an area as tiles and palettes, the way the game builds it (SetupRoom/DrawStruct; mroom.js). Null: no such room. */
    private Room room(int a, int n) {
        if (a < 0 || a > 4 || n < 0 || n >= count[a]) return null;
        if (rooms[a][n] != null) return rooms[a][n];
        Room R = new Room();
        int b = BANK[a], hdr = off(b, 0x9598), list = rw(hdr + 2), structs = rw(hdr + 4), macros = rw(hdr + 6);
        int p = off(b, rw(off(b, list) + n * 2)), pal = rb(p++) & 3;
        Arrays.fill(R.t, (byte) 0xFF); Arrays.fill(R.p, (byte) pal);
        for (int g = 0; g < 200; g++) {
            int c = rb(p);
            if (c == 0xFF || c == 0xFD) break;
            if (c == 0xFE) { p++; continue; }
            int op = rb(p + 2) & 3, sp = off(b, rw(off(b, structs) + rb(p + 1) * 2)), at = (c >> 4) * 64 + (c & 15) * 2;
            for (int row = 0; row < 32; row++, at += 64) {
                int len = rb(sp); if (len == 0xFF) break;
                int cnt = (len & 15) != 0 ? len & 15 : 16, x = at + (len >> 4) * 2;
                for (int k = 0; k < cnt; k++) {
                    if (x >= 960) { row = 32; break; }
                    int mp = off(b, macros) + rb(sp + 1 + k) * 4;
                    for (int i = 0; i < 4; i++) if (x + O4[i] < 960) R.t[x + O4[i]] = (byte) rb(mp + i);
                    if (op != pal) { int q = (x & 30) + ((x >> 5) & ~1) * 32; for (int i = 0; i < 4; i++) if (q + O4[i] < 960) R.p[q + O4[i]] = (byte) op; }
                    x += 2;
                    if ((x & 31) == 0) break;               // a row ends at the right edge
                }
                sp += 1 + cnt;
            }
            p += 3;
        }
        if (rb(p) == 0xFD) {
            p++;
            for (int g = 0; g < 40 && rb(p) != 0xFF; g++) {
                int t = rb(p) & 15;
                if (t == 1) p += 3;
                else if (t == 2) { int d = rb(p + 1); if ((d & 0x10) != 0) R.doorL = d & 3; else R.doorR = d & 3; p += 2; }
                else if (t == 4 || t == 7) p += 2;
                else if (t == 6) p++;
                else break;
            }
        }
        // a door's own column of invisible solid tiles
        for (int r = 10; r < 16; r++) { if (R.doorL >= 0) R.t[r * 32 + 2] = 0x4E; if (R.doorR >= 0) R.t[r * 32 + 29] = 0x4E; }
        for (int c = 0; c < 32; c++) {
            if (open(R.t[c] & 255) && open(R.t[32 + c] & 255)) R.top |= 1 << c;
            if (open(R.t[28 * 32 + c] & 255) && open(R.t[29 * 32 + c] & 255)) R.bottom |= 1 << c;
        }
        for (int r = 0; r < 30; r++) { if (open(R.t[r * 32] & 255)) R.left |= 1 << r; if (open(R.t[r * 32 + 31] & 255)) R.right |= 1 << r; }
        return rooms[a][n] = R;
    }
    /** Can one get from A to B, the room right of it (or below it)? Open edges that line up, or a door on each side. */
    private static boolean leadX(Room A, Room B) { return A.doorR >= 0 ? B.doorL >= 0 : B.doorL < 0 && (A.right & B.left) != 0; }
    private static boolean leadY(Room A, Room B) { return (A.bottom & B.top) != 0; }

    private static final int[] DX = { 1, -1, 0, 0 }, DY = { 0, 0, 1, -1 };
    /** Which area each world-map cell belongs to (-1: unknown): grown from the cells each area's special-items table names,
     *  first along real connections, then by plain adjacency (MRoom.areaMap). */
    private void grow(boolean strict, int[] q, int qn) {
        for (int h = 0; h < qn; h++) {
            int i = q[h], a = area[i], x = i & 31, y = i >> 5; Room A = room(a, map(x, y));
            if (strict && A == null) continue;
            for (int d = 0; d < 4; d++) {
                int nx = x + DX[d], ny = y + DY[d], j = ny * 32 + nx;
                if (nx < 0 || ny < 0 || nx > 31 || ny > 31 || area[j] >= 0 || map(nx, ny) >= count[a]) continue;
                if (strict) {
                    Room B = room(a, map(nx, ny)); if (B == null) continue;
                    if (!(d == 0 ? leadX(A, B) : d == 1 ? leadX(B, A) : d == 2 ? leadY(A, B) : leadY(B, A))) continue;
                }
                area[j] = (byte) a; q[qn++] = j;
            }
        }
    }
    byte[] loaded() { return rom; }
    void load(byte[] r) {
        rom = r; ready = false; fa = -1;
        for (Room[] l : rooms) Arrays.fill(l, null);
        Arrays.fill(area, (byte) -1); Arrays.fill(count, 0);
        if (r.length < 0x20010) return;
        for (int a = 0; a < 5; a++) {
            int hdr = off(BANK[a], 0x9598); count[a] = (rw(hdr + 4) - rw(hdr + 2)) >> 1;
            if (count[a] < 1 || count[a] > 64) { Arrays.fill(count, 0); return; }     // not the game these tables are for
        }
        int[] q = new int[1024]; int qn = 0;
        for (int a = 0; a < 5; a++) {
            int b = BANK[a], L = rw(off(b, 0x9598));
            for (int g1 = 0; g1 < 64 && L != 0xFFFF; g1++) {
                int lp = off(b, L), y = rb(lp), p = lp + 3; L = rw(lp + 1);
                for (int g2 = 0; g2 < 32; g2++) {
                    int x = rb(p), nxt = rb(p + 1), i = y * 32 + x;
                    if (x < 32 && y < 32 && map(x, y) < count[a] && area[i] < 0) { area[i] = (byte) a; q[qn++] = i; }
                    if (nxt == 0xFF) break;
                    p += nxt;
                }
            }
        }
        grow(true, q, qn);
        qn = 0; for (int i = 0; i < 1024; i++) if (area[i] >= 0) q[qn++] = i;
        grow(false, q, qn);
        ready = true;
    }
    private Room cell(int a, int x, int y) { int n = map(x, y); return n == 0xFF ? null : room(a, n); }

    // ------------------------------------------------------------------ the place on the map: cell X,Y is at the screen's top left
    int placeA, placeX, placeY;
    private int inx, iny, fa = -1, wX, wY, wOx, wOy;
    private boolean vert;                    // the game last scrolled up or down (a shaft), not sideways (a corridor)
    private final byte[] win = new byte[960];
    private final Room[] four = new Room[4];
    private static final int FIT = 768;      // of 960 tiles, 80%: rooms fit 98.8-100%; Mother Brain's after she dies 89.9%, the next best there 55%
    private static final int[] AX = { 0, 0, 0, 256, -256 }, AY = { 0, 240, -240, 0, 0 };
    private static final int[] SX = { 0, -1, 0, 1, 0, -1, 1, -1, 1 }, SY = { 0, 0, -1, 0, 1, -1, -1, 1, 1 };

    /** Of the 960 tiles on screen, how many the rooms explain with cell x,y at the top left. */
    private int fit(int a, int x, int y, int ox, int oy) {
        int hit = 0, tx = (ox & 255) >> 3, ty = (oy % 240) >> 3;
        for (int j = 0; j < 2; j++) for (int i = 0; i < 2; i++) four[j * 2 + i] = cell(a, x + i, y + j);
        for (int r = 0; r < 30; r++) for (int k = 0; k < 32; k++) {
            int u = tx + k, v = ty + r; Room R = four[(v >= 30 ? 2 : 0) + (u >= 32 ? 1 : 0)];
            if (R != null && R.t[(v % 30) * 32 + (u & 31)] == win[r * 32 + k]) hit++;
        }
        return hit;
    }
    /** Finds the place for this frame (Renderer3D's snapshot); false if the screen isn't a room. */
    boolean place(byte[] f, int ox, int oy) {
        int a = f[0x74] & 15, mx = f[0x50] & 31, my = f[0x4F] & 31, bx = -99, by = 0;
        if (f[0x1D] != 0 || a > 4 || !ready) { fa = -1; return false; }
        for (int r = 0; r < 30; r++) for (int k = 0; k < 32; k++) {
            int wx = ((ox & ~7) + k * 8) % 512, wy = ((oy & ~7) + r * 8) % 480;
            win[r * 32 + k] = f[Renderer3D.NT + ((wx >= 256 ? 1 : 0) + (wy >= 240 ? 2 : 0)) * 0x400 + ((wy % 240) >> 3) * 32 + ((wx & 255) >> 3)];
        }
        int fh = -1;
        if (fa == a) {                           // followed by the scroll (the four-screen plane turns over at some doors)
            int X = wX + Renderer3D.fmod(ox - wOx + 256, 512) - 256, Y = wY + Renderer3D.fmod(oy - wOy + 240, 480) - 240;
            for (int k = 0; k < 5 && bx == -99; k++) {
                int x = Renderer3D.fdiv(X + AX[k], 256), y = Renderer3D.fdiv(Y + AY[k], 240);
                if (Math.abs(x - mx) <= 1 && Math.abs(y - my) <= 1) { int h = fit(a, x, y, ox, oy); if (h >= FIT) { bx = x; by = y; fh = h; } }
            }
        }
        // Around the map position too, every frame (0.53): after a new game or a loaded state in the same area the old place can
        // still fit 80% of a similar room next door (Brinstar's start fitted cell 4,14 for a second). The followed place stays on a tie.
        int best = Math.max(FIT - 1, fh);
        for (int k = 0; k < 9; k++) { int h = fit(a, mx + SX[k], my + SY[k], ox, oy); if (h > best) { best = h; bx = mx + SX[k]; by = my + SY[k]; } }
        if (bx == -99) { fa = -1; return false; }
        int sx = ox & 255, sy = oy % 240;
        placeA = a; placeX = bx; placeY = by; inx = sx > 0 ? 1 : 0; iny = sy > 0 ? 1 : 0;
        if (sy > 0) vert = true; else if (sx > 0) vert = false;
        fa = a; wX = bx * 256 + sx; wY = by * 240 + sy; wOx = ox; wOy = oy;
        return true;
    }
    /** How many of name table tbl's 960 tiles the room in cell placeX+dx, placeY+dy explains; -1: no room there. For the enemies
     *  past the screen (0.54): which side the other name table is on, when nothing else tells. */
    int fitTable(byte[] f, int tbl, int dx, int dy) {
        Room R = cell(placeA, placeX + dx, placeY + dy); if (R == null) return -1;
        int hit = 0; for (int k = 0; k < 960; k++) if (R.t[k] == f[Renderer3D.NT + tbl * 0x400 + k]) hit++;
        return hit;
    }
    private static int clamp(int v, int lo, int hi) { return v < lo ? lo : v > hi ? hi : v; }
    /** The room in cell cx,cy counted from the place's: the screen's own cells as they are, any other only if the map has
     *  a room of the same area there (else null). */
    private Room near(int cx, int cy) {
        int x = placeX + cx, y = placeY + cy;
        if (cx >= 0 && cx <= inx && cy >= 0 && cy <= iny) return cell(placeA, x, y);
        if (x < 0 || y < 0 || x > 31 || y > 31 || area[y * 32 + x] != placeA) return null;
        return cell(placeA, x, y);
    }
    int outT, outP;
    /** The tile and palette (outT, outP) at column u, row v counted from the top left of the cell the place names. */
    void tile(int u, int v) {
        int cx = Renderer3D.fdiv(u, 32), cy = Renderer3D.fdiv(v, 30), c = u - cx * 32, r = v - cy * 30, tx = cx, ty = cy;
        Room R = near(cx, cy);
        if (R == null) {                         // no room of this area there: the nearest one toward the screen, carried on.
            // Along the row first in a shaft, down the column first in a corridor: then the choice doesn't change as the
            // screen scrolls on (it would pop where a cell beside the screen becomes a corner).
            int sx = clamp(cx, 0, inx), sy = clamp(cy, 0, iny);
            for (int k = 0; k < 2 && R == null; k++) {
                if ((k == 0) == vert) { int hx = cx; while (hx != sx && R == null) { hx += hx < sx ? 1 : -1; R = near(hx, cy); } if (R != null) tx = hx; }
                else { int vy = cy; while (vy != sy && R == null) { vy += vy < sy ? 1 : -1; R = near(cx, vy); } if (R != null) ty = vy; }
            }
            if (R == null) { tx = sx; ty = sy; R = near(sx, sy); }                               // the screen's own corner
        }
        if (R == null) { outT = 0xFF; outP = 0; return; }
        if (cx > tx) c = 30 + (c & 1); else if (cx < tx) c &= 1;                                   // past it: its last blocks, carried on
        if (cy > ty) r = 28 + (r & 1); else if (cy < ty) r &= 1;
        outT = R.t[r * 32 + c] & 255; outP = R.p[r * 32 + c];
    }
}
