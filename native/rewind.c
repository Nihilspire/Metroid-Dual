/* rewind.c - REWIND for Metroid Dual 0.57 (Dual Playbook 05 "Combos": built into the core where it has none, as Portrait of
 * Ruin Dual 0.24 and Metroid Fusion Dual 0.12 did; this is Fusion Dual's rewind.c over FCEUmm's states).
 *
 * After every frame (or every `every` frames) nes_run() calls rw_take(): FCEUmm's own state (retro_serialize: the CPU, RAM,
 * the cartridge's work RAM, the PPU and the sound; no picture) is taken into memory. Metroid (USA) has no battery save, so
 * nothing in the state is a save the player wouldn't want undone. Only the newest is kept whole; for each older one the
 * history keeps what turns the state after it back into it: the bytes that differ, XORed, with the runs that don't as
 * lengths (Secret of Mana Dual's somrewind.inc). The oldest go once the history passes its budget.
 *
 * rw_step() takes the state one step back and loads it; the app then runs one frame with no buttons held to draw it, and
 * no state is taken after that frame. A load (a slot, CONTINUE, a quick load, UNDO LOAD), a reset, a new game and REWIND
 * off clear the history. Shared by the Android library and the desktop driver (drive.c), which proves it
 * (tests/rewind/rewind.sh). */
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include "nescore.h"

static int rwOn;
static size_t rwBudget = (size_t)32 << 20;
static int rwEvery = 1;
static size_t rwSize;                  /* a state's bytes, 0 until the first is taken */
static uint8_t *rwCur, *rwNew;         /* the newest state kept whole; the one being taken */
static int rwHave;                     /* rwCur holds a state */
typedef struct { uint8_t *d; size_t n; } Delta;
static Delta *rwRing;                  /* oldest first, from rwHead, rwN of them, in a ring of rwCap */
static size_t rwCap, rwHead, rwN;
static size_t rwBytes;                 /* the history's bytes */
static int rwCount;                    /* frames since the last state taken */
static int rwStepped;                  /* the frame being run is from a state stepped back to */
static int rwUs, rwUsSum, rwUsN, rwUsMean, rwLast = -1;
static uint8_t *rwScratch; static size_t rwScratchCap;

static void ring_free_all(void) {
  for (size_t i = 0; i < rwN; i++) free(rwRing[(rwHead + i) % rwCap].d);
  rwHead = rwN = 0; rwBytes = 0;
}
void rw_clear(void) { ring_free_all(); rwHave = 0; rwCount = 0; rwStepped = 0; rwLast = -1; }
static void rw_free(void) {
  rw_clear();
  free(rwRing); rwRing = NULL; rwCap = 0;
  free(rwCur); free(rwNew); rwCur = rwNew = NULL; rwSize = 0;
  free(rwScratch); rwScratch = NULL; rwScratchCap = 0;
}

static void push_newest(uint8_t *d, size_t n) {
  if (rwN == rwCap) {
    size_t nc = rwCap ? rwCap * 2 : 1024;
    Delta *r = malloc(nc * sizeof *r);
    if (!r) { free(d); return; }
    for (size_t i = 0; i < rwN; i++) r[i] = rwRing[(rwHead + i) % rwCap];
    free(rwRing); rwRing = r; rwCap = nc; rwHead = 0;
  }
  rwRing[(rwHead + rwN) % rwCap] = (Delta){ d, n };
  rwN++; rwBytes += n;
}
static void pop_oldest(void) {
  Delta *o = &rwRing[rwHead];
  rwBytes -= o->n; free(o->d);
  rwHead = (rwHead + 1) % rwCap; rwN--;
}

static size_t put_v(uint8_t *o, size_t v) { size_t k = 0; while (v >= 128) { o[k++] = (uint8_t)(v | 128); v >>= 7; } o[k++] = (uint8_t)v; return k; }
static size_t get_v(const uint8_t **p) { size_t v = 0; int s = 0; uint8_t b; do { b = *(*p)++; v |= (size_t)(b & 127) << s; s += 7; } while (b & 128); return v; }

/* The bytes of a and b that differ, XORed, as (bytes alike before, bytes in the run, the run) to the end; a run ends at 8
 * bytes alike in a row. Into rwScratch (at most n + n/8 * 20 bytes); returns the length. */
static size_t encode(const uint8_t *a, const uint8_t *b, size_t n) {
  size_t need = n + (n / 8 + 2) * 20;
  if (rwScratchCap < need) { free(rwScratch); rwScratch = malloc(need); rwScratchCap = rwScratch ? need : 0; if (!rwScratch) return (size_t)-1; }
  uint8_t *o = rwScratch; size_t k = 0, i = 0;
  while (i < n) {
    size_t z = i;
    while (z + 8 <= n) { uint64_t x, y; memcpy(&x, a + z, 8); memcpy(&y, b + z, 8); if (x != y) break; z += 8; }
    while (z < n && a[z] == b[z]) z++;
    if (z == n) break;
    size_t e = z + 1, same = 0;
    for (; e < n; e++) {
      if (a[e] != b[e]) same = 0;
      else if (++same == 8) { e -= 7; break; }
    }
    k += put_v(o + k, z - i); k += put_v(o + k, e - z);
    for (size_t q = z; q < e; q++) o[k++] = a[q] ^ b[q];
    i = e;
  }
  return k;
}
static void apply(uint8_t *s, const uint8_t *d, size_t n) {
  const uint8_t *p = d, *end = d + n; size_t i = 0;
  while (p < end) {
    i += get_v(&p);
    size_t l = get_v(&p);
    for (size_t k = 0; k < l; k++) s[i + k] ^= p[k];
    p += l; i += l;
  }
}

/* After every frame nes_run runs. */
void rw_take(void) {
  if (!rwOn) return;
  if (rwStepped) { rwStepped = 0; rwCount = 0; return; }
  if (++rwCount < rwEvery) return;
  rwCount = 0;
  struct timespec t0, t1; clock_gettime(CLOCK_MONOTONIC, &t0);
  if (!rwSize) {
    size_t n = nes_state_size();
    if (!n) return;
    rwCur = calloc(1, n); rwNew = calloc(1, n);
    if (!rwCur || !rwNew) { free(rwCur); free(rwNew); rwCur = rwNew = NULL; return; }
    rwSize = n; rwHave = 0;
  }
  if (!nes_state_save(rwNew, rwSize)) return;
  if (rwHave) {
    size_t k = encode(rwNew, rwCur, rwSize);
    if (k != (size_t)-1) {
      uint8_t *d = malloc(k ? k : 1);
      if (d) { memcpy(d, rwScratch, k); push_newest(d, k); }
      while (rwBytes > rwBudget && rwN) pop_oldest();
    }
  }
  uint8_t *t = rwCur; rwCur = rwNew; rwNew = t;
  rwHave = 1;
  clock_gettime(CLOCK_MONOTONIC, &t1);
  rwUs = (int)((t1.tv_sec - t0.tv_sec) * 1000000 + (t1.tv_nsec - t0.tv_nsec) / 1000);
  rwUsSum += rwUs; if (++rwUsN == 60) { rwUsMean = rwUsSum / 60; rwUsSum = 0; rwUsN = 0; }
}

void rw_set(int on, int mb, int every) {
  if (mb < 4) mb = 4; if (mb > 256) mb = 256;
  rwBudget = (size_t)mb << 20;
  rwEvery = every < 1 ? 1 : every > 4 ? 4 : every;
  if (rwOn != !!on) { rwOn = !!on; rw_free(); }
  while (rwBytes > rwBudget && rwN) pop_oldest();
}
void rw_every(int every) { rwEvery = every < 1 ? 1 : every > 4 ? 4 : every; }

/* One step back: the state before the newest loaded (the oldest again once there's none older). 1 = stepped back, 0 = at
 * the oldest, -1 = nothing kept (REWIND off, or no frame run since a load). Run one frame after it to draw it. */
int rw_step(void) {
  if (!rwOn || !rwHave) return rwLast = -1;
  int r = 0;
  if (rwN) {
    Delta *d = &rwRing[(rwHead + rwN - 1) % rwCap];
    apply(rwCur, d->d, d->n);
    rwBytes -= d->n; free(d->d); rwN--;
    r = 1;
  }
  if (!nes_raw_state_load(rwCur, rwSize)) { rw_clear(); return rwLast = -1; }
  rwStepped = 1; rwCount = 0;
  return rwLast = r;
}

/* The desktop driver's check (drive.c): the newest state as kept. */
const uint8_t *rw_newest(size_t *n) { *n = rwHave ? rwSize : 0; return rwCur; }

/* Tests and SHOW FPS: states held (the newest whole counts), history KB, a state's bytes, the last take's us, the mean over
 * 60 takes, the mean step's bytes, the budget's MB, on, the last step's result, every. */
void rw_info(int *o) {
  o[0] = (int)(rwN + (rwHave ? 1 : 0)); o[1] = (int)(rwBytes >> 10); o[2] = (int)rwSize; o[3] = rwUs; o[4] = rwUsMean;
  o[5] = rwN ? (int)(rwBytes / rwN) : 0; o[6] = (int)(rwBudget >> 20); o[7] = rwOn; o[8] = rwLast; o[9] = rwEvery;
}
