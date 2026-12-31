/* rooms3d.c - FILL SCREEN: what lies past the NES screen, for the 3D view. Included by gl3d.c; same as Rooms3D.java.
 *
 * The game only keeps the 256x224 picture, so a 16:9 window has nothing to draw at its sides. The rooms are in the
 * player's ROM though: the place on the world map is found by holding the decoded rooms against the tiles on screen,
 * and followed by the scroll from frame to frame (rooms repeat side by side, so one frame alone can't tell). All round
 * the screen every map cell of the same area is shown as its own room (0.52: through doors and closed walls too, so a
 * wall room is there before the game scrolls to it). Only where the map has no room of this area (an empty cell,
 * another area past an elevator) the nearest room's last block row or column is carried on, so walls, floors and lava
 * don't stop there. */
typedef struct { signed char ok, doorL, doorR; uint8_t t[960], p[960]; uint32_t top, bottom, left, right; } W3Room;   /* ok: 0 not read, 1 here, -1 none */
static W3Room w_rooms[5][64];
static int w_count[5], w_ready; static signed char w_area[1024]; static const uint8_t *w_rom; static size_t w_len;
static const int W_BANK[5] = { 1, 2, 4, 3, 5 };
static int w_rb(int o) { return o >= 0 && (size_t)o < w_len ? w_rom[o] : 0xFF; }
static int w_rw(int o) { return w_rb(o) | w_rb(o + 1) << 8; }
static int w_map(int x, int y) { return x < 0 || y < 0 || x > 31 || y > 31 ? 0xFF : w_rb(0x254E + y * 32 + x); }
static int w_open(int t) { return t == 0xFF || t >= 0xA0; }

/* A room of an area as tiles and palettes, the way the game builds it (SetupRoom/DrawStruct; mroom.js). NULL: no such room. */
static W3Room *w_room(int a, int n) {
  if (a < 0 || a > 4 || n < 0 || n >= w_count[a]) return NULL;
  W3Room *R = &w_rooms[a][n];
  if (R->ok) return R->ok > 0 ? R : NULL;
  int b = W_BANK[a], hdr = romoff(b, 0x9598), rooms = w_rw(hdr + 2), structs = w_rw(hdr + 4), macros = w_rw(hdr + 6);
  int p = romoff(b, w_rw(romoff(b, rooms) + n * 2)), pal = w_rb(p++) & 3;
  memset(R->t, 0xFF, 960); memset(R->p, pal, 960); R->doorL = R->doorR = -1;
  for (int g = 0; g < 200; g++) {
    int c = w_rb(p);
    if (c == 0xFF || c == 0xFD) break;
    if (c == 0xFE) { p++; continue; }
    int op = w_rb(p + 2) & 3, sp = romoff(b, w_rw(romoff(b, structs) + w_rb(p + 1) * 2)), at = (c >> 4) * 64 + (c & 15) * 2;
    for (int row = 0; row < 32; row++, at += 64) {
      int len = w_rb(sp); if (len == 0xFF) break;
      int cnt = (len & 15) ? len & 15 : 16, x = at + (len >> 4) * 2;
      for (int k = 0; k < cnt; k++) {
        if (x >= 960) { row = 32; break; }
        int mp = romoff(b, macros) + w_rb(sp + 1 + k) * 4;
        static const int O[4] = { 0, 1, 32, 33 };
        for (int i = 0; i < 4; i++) if (x + O[i] < 960) R->t[x + O[i]] = (uint8_t)w_rb(mp + i);
        if (op != pal) { int q = (x & 30) + ((x >> 5) & ~1) * 32; for (int i = 0; i < 4; i++) if (q + O[i] < 960) R->p[q + O[i]] = (uint8_t)op; }
        x += 2;
        if ((x & 31) == 0) break;               /* a row ends at the right edge */
      }
      sp += 1 + cnt;
    }
    p += 3;
  }
  if (w_rb(p) == 0xFD) {
    p++;
    for (int g = 0; g < 40 && w_rb(p) != 0xFF; g++) {
      int t = w_rb(p) & 15;
      if (t == 1) p += 3;
      else if (t == 2) { int d = w_rb(p + 1); if (d & 0x10) R->doorL = d & 3; else R->doorR = d & 3; p += 2; }
      else if (t == 4 || t == 7) p += 2;
      else if (t == 6) p++;
      else break;
    }
  }
  /* a door's own column of invisible solid tiles */
  for (int r = 10; r < 16; r++) { if (R->doorL >= 0) R->t[r * 32 + 2] = 0x4E; if (R->doorR >= 0) R->t[r * 32 + 29] = 0x4E; }
  R->top = R->bottom = R->left = R->right = 0;
  for (int c = 0; c < 32; c++) {
    if (w_open(R->t[c]) && w_open(R->t[32 + c])) R->top |= 1u << c;
    if (w_open(R->t[28 * 32 + c]) && w_open(R->t[29 * 32 + c])) R->bottom |= 1u << c;
  }
  for (int r = 0; r < 30; r++) { if (w_open(R->t[r * 32])) R->left |= 1u << r; if (w_open(R->t[r * 32 + 31])) R->right |= 1u << r; }
  R->ok = 1;
  return R;
}
/* Can one get from A to B, the room right of it (or below it)? Open edges that line up, or a door on each side. */
static int w_lead_x(const W3Room *A, const W3Room *B) { return A->doorR >= 0 ? B->doorL >= 0 : B->doorL < 0 && (A->right & B->left); }
static int w_lead_y(const W3Room *A, const W3Room *B) { return (A->bottom & B->top) != 0; }

/* Which area each world-map cell belongs to (-1: unknown): grown from the cells each area's special-items table names, first
 * along real connections, then by plain adjacency (MRoom.areaMap). */
static void w_grow(int strict, int *q, int qn) {
  static const int DX[4] = { 1, -1, 0, 0 }, DY[4] = { 0, 0, 1, -1 };
  for (int h = 0; h < qn; h++) {
    int i = q[h], a = w_area[i], x = i & 31, y = i >> 5; W3Room *A = w_room(a, w_map(x, y));
    if (strict && !A) continue;
    for (int d = 0; d < 4; d++) {
      int nx = x + DX[d], ny = y + DY[d], j = ny * 32 + nx;
      if (nx < 0 || ny < 0 || nx > 31 || ny > 31 || w_area[j] >= 0 || w_map(nx, ny) >= w_count[a]) continue;
      if (strict) {
        W3Room *B = w_room(a, w_map(nx, ny)); if (!B) continue;
        if (!(d == 0 ? w_lead_x(A, B) : d == 1 ? w_lead_x(B, A) : d == 2 ? w_lead_y(A, B) : w_lead_y(B, A))) continue;
      }
      w_area[j] = (signed char)a; q[qn++] = j;
    }
  }
}
static void w_load(const uint8_t *r, size_t len) {
  static int q[1024]; int qn = 0;
  w_rom = r; w_len = len; w_ready = 0; memset(w_rooms, 0, sizeof w_rooms); memset(w_area, -1, sizeof w_area); memset(w_count, 0, sizeof w_count);
  if (!r || len < 0x20010) return;
  for (int a = 0; a < 5; a++) {
    int b = W_BANK[a], hdr = romoff(b, 0x9598); w_count[a] = (w_rw(hdr + 4) - w_rw(hdr + 2)) >> 1;
    if (w_count[a] < 1 || w_count[a] > 64) { memset(w_count, 0, sizeof w_count); return; }     /* not the game these tables are for */
  }
  for (int a = 0; a < 5; a++) {
    int b = W_BANK[a], L = w_rw(romoff(b, 0x9598));
    for (int g1 = 0; g1 < 64 && L != 0xFFFF; g1++) {
      int lp = romoff(b, L), y = w_rb(lp), p = lp + 3; L = w_rw(lp + 1);
      for (int g2 = 0; g2 < 32; g2++) {
        int x = w_rb(p), nxt = w_rb(p + 1), i = y * 32 + x;
        if (x < 32 && y < 32 && w_map(x, y) < w_count[a] && w_area[i] < 0) { w_area[i] = (signed char)a; q[qn++] = i; }
        if (nxt == 0xFF) break;
        p += nxt;
      }
    }
  }
  w_grow(1, q, qn);
  qn = 0; for (int i = 0; i < 1024; i++) if (w_area[i] >= 0) q[qn++] = i;
  w_grow(0, q, qn);
  w_ready = 1;
}
static W3Room *w_cell(int a, int x, int y) { int n = w_map(x, y); return n == 0xFF ? NULL : w_room(a, n); }
/* Does the game scroll from cell x,y on to the one beside it (dx or dy +-1)? Not through a door. The fill used it up to 0.51;
 * now only the PC tests ask (md3d.c's v_joined). */
__attribute__((unused)) static int w_joined(int a, int x, int y, int dx, int dy) {
  W3Room *A = w_cell(a, x, y), *B = w_cell(a, x + dx, y + dy);
  if (!A || !B) return 0;
  int m = w_area[(y + dy) * 32 + x + dx]; if (m != a && m != -1) return 0;
  if (dx < 0 || dy < 0) { W3Room *t = A; A = B; B = t; }
  if (dx) return w_map(x, y) != 1 && w_map(x + dx, y) != 1 && A->doorR < 0 && B->doorL < 0 && (A->right & B->left);  /* room 1: an elevator's shaft, nothing beside it */
  return w_lead_y(A, B);
}

/* ---- the place on the map: cell x,y is at the screen's top left */
static struct { int has, a, x, y, inx, iny, sx, sy, vert; } w_pl;    /* vert: the game last scrolled up or down (a shaft), not sideways */
#define W_HAS_VERT 1
static int w_fa = -1, w_X, w_Y, w_ox, w_oy; static uint8_t w_win[960];
static int w_fit(int a, int x, int y) {          /* of the 960 tiles on screen, how many the rooms explain */
  int hit = 0, tx = (ox & 255) >> 3, ty = (oy % 240) >> 3; W3Room *c[2][2];
  for (int j = 0; j < 2; j++) for (int i = 0; i < 2; i++) c[j][i] = w_cell(a, x + i, y + j);
  for (int r = 0; r < 30; r++) for (int k = 0; k < 32; k++) {
    int u = tx + k, v = ty + r; W3Room *R = c[v >= 30][u >= 32];
    if (R && R->t[(v % 30) * 32 + (u & 31)] == w_win[r * 32 + k]) hit++;
  }
  return hit;
}
#define W_FIT 768                               /* 80%: rooms fit 98.8-100%; Mother Brain's after she dies 89.9%, the next best there 55% */
static int w_place(const uint8_t *f) {
  w_pl.has = 0;
  int a = f[0x74] & 15, mx = f[0x50] & 31, my = f[0x4F] & 31, bx = -99, by = 0;
  if (f[0x1D] != 0 || a > 4 || !w_ready) { w_fa = -1; return 0; }
  for (int r = 0; r < 30; r++) for (int k = 0; k < 32; k++) { ntTile(f, (ox & ~7) + k * 8, (oy & ~7) + r * 8); w_win[r * 32 + k] = (uint8_t)ntT; }
  int fh = -1;
  if (w_fa == a) {                               /* followed by the scroll (the four-screen plane turns over at some doors) */
    static const int AX[5] = { 0, 0, 0, 256, -256 }, AY[5] = { 0, 240, -240, 0, 0 };
    int X = w_X + fmodi(ox - w_ox + 256, 512) - 256, Y = w_Y + fmodi(oy - w_oy + 240, 480) - 240;
    for (int k = 0; k < 5 && bx == -99; k++) {
      int x = r_fdiv(X + AX[k], 256), y = r_fdiv(Y + AY[k], 240);
      if (abs(x - mx) <= 1 && abs(y - my) <= 1) { int h = w_fit(a, x, y); if (h >= W_FIT) { bx = x; by = y; fh = h; } }
    }
  }
  /* Around the map position too, every frame (0.53): after a new game or a loaded state in the same area the old place can still
   * fit 80% of a similar room next door (Brinstar's start fitted cell 4,14 for a second). The followed place stays on a tie. */
  {
    static const int DX[9] = { 0, -1, 0, 1, 0, -1, 1, -1, 1 }, DY[9] = { 0, 0, -1, 0, 1, -1, -1, 1, 1 }; int best = fh > W_FIT - 1 ? fh : W_FIT - 1;
    for (int k = 0; k < 9; k++) { int h = w_fit(a, mx + DX[k], my + DY[k]); if (h > best) { best = h; bx = mx + DX[k]; by = my + DY[k]; } }
  }
  if (bx == -99) { w_fa = -1; return 0; }
  w_pl.has = 1; w_pl.a = a; w_pl.x = bx; w_pl.y = by; w_pl.sx = ox & 255; w_pl.sy = oy % 240; w_pl.inx = w_pl.sx > 0; w_pl.iny = w_pl.sy > 0;
  if (w_pl.sy > 0) w_pl.vert = 1; else if (w_pl.sx > 0) w_pl.vert = 0;
  w_fa = a; w_X = bx * 256 + w_pl.sx; w_Y = by * 240 + w_pl.sy; w_ox = ox; w_oy = oy;
  return 1;
}
static int w_clamp(int v, int lo, int hi) { return v < lo ? lo : v > hi ? hi : v; }
/* The room in cell cx,cy counted from the place's: the screen's own cells as they are, any other only if the map has a room of
 * the same area there (else NULL). */
static W3Room *w_near(int cx, int cy) {
  int x = w_pl.x + cx, y = w_pl.y + cy;
  if (cx >= 0 && cx <= w_pl.inx && cy >= 0 && cy <= w_pl.iny) return w_cell(w_pl.a, x, y);
  if (x < 0 || y < 0 || x > 31 || y > 31 || w_area[y * 32 + x] != w_pl.a) return NULL;
  return w_cell(w_pl.a, x, y);
}
/* The tile and palette (ntT, ntP) at column u, row v counted from the top left of the cell the place names. */
static void w_tile(int u, int v) {
  int cx = r_fdiv(u, 32), cy = r_fdiv(v, 30), c = u - cx * 32, r = v - cy * 30, tx = cx, ty = cy;
  W3Room *R = w_near(cx, cy);
  if (!R) {                                      /* no room of this area there: the nearest one toward the screen, carried on. */
    /* Along the row first in a shaft, down the column first in a corridor: then the choice doesn't change as the screen
     * scrolls on (it would pop where a cell beside the screen becomes a corner). */
    int sx = w_clamp(cx, 0, w_pl.inx), sy = w_clamp(cy, 0, w_pl.iny);
    for (int k = 0; k < 2 && !R; k++) {
      if ((k == 0) == (w_pl.vert != 0)) { int hx = cx; while (hx != sx && !R) { hx += hx < sx ? 1 : -1; R = w_near(hx, cy); } if (R) tx = hx; }
      else { int vy = cy; while (vy != sy && !R) { vy += vy < sy ? 1 : -1; R = w_near(cx, vy); } if (R) ty = vy; }
    }
    if (!R) { tx = sx; ty = sy; R = w_near(sx, sy); }                                        /* the screen's own corner */
  }
  if (!R) { ntT = 0xFF; ntP = 0; return; }
  if (cx > tx) c = 30 + (c & 1); else if (cx < tx) c &= 1;                                   /* past it: its last blocks, carried on */
  if (cy > ty) r = 28 + (r & 1); else if (cy < ty) r &= 1;
  ntT = R->t[r * 32 + c]; ntP = R->p[r * 32 + c];
}
