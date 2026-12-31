/* drive.c - desktop test driver. Usage: drive rom script
 * script lines:  run N [buttons]   (buttons: U D L R A B S T(start) E(select))
 *                shot out.ppm | dump out.bin (CPU $0000-$7FFF + PPU $0000-$3FFF) | save f | load f
 * REWIND (0.57, rewind.c; tests/rewind/rewind.sh): rw ON MB | walk N SEED [START] (N frames of a made-up walk, its buttons
 * from SEED and the frame's number, each state's hash kept) | back K (K steps back as the app takes them: a step, then a
 * frame with no buttons; each rebuilt state checked against the hash kept) | step1 (one step back, no frame) |
 * ramhash TAG (a hash of the memory and the picture) | rwdiff | rwinfo */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include "nescore.h"
#include "libretro.h"
void nes_log(const char *m) { fputs(m, stderr); }
static unsigned parse(const char *s);
static int16_t rtmp[8192];
static long rframes;
static void step(int n) { for (int i = 0; i < n; i++) { nes_run(); nes_audio(rtmp, 8192); rframes++; } }

/* ---- REWIND checks */
const uint8_t *rw_newest(size_t *n);
static uint64_t fnv(uint64_t h, const uint8_t *p, size_t n) { for (size_t i = 0; i < n; i++) { h ^= p[i]; h *= 1099511628211ULL; } return h; }
static uint64_t raw_hash(void) {
  static uint8_t *b; static size_t bn; size_t n = nes_state_size();
  if (bn < n) { free(b); b = calloc(1, n); bn = n; }
  nes_state_save(b, n); return fnv(1469598103934665603ULL, b, n);
}
static uint64_t ram_hash(void) {     /* RAM, the cartridge's work RAM, the PPU's memory, and the picture */
  uint64_t h = 1469598103934665603ULL; uint8_t v;
  for (unsigned a = 0; a < 0x800; a++) { v = nes_peek(a); h = fnv(h, &v, 1); }
  for (unsigned a = 0x6000; a < 0x8000; a++) { v = nes_peek(a); h = fnv(h, &v, 1); }
  for (unsigned a = 0; a < 0x4000; a++) { v = nes_ppu_peek(a); h = fnv(h, &v, 1); }
  int w, hh, f; const uint16_t *p = nes_frame(&w, &hh, &f); h = fnv(h, (const uint8_t *)p, (size_t)w * hh * 2);
  return h;
}
static uint64_t hstack[40000]; static int hn;      /* the hash of each state REWIND took, newest last */
static unsigned walk_pad(int seed, int a) {        /* a made-up walk: a move every 12 frames */
  static const char *moves[] = { "R", "R", "RA", "L", "LA", "B", "RB", "D", "U", "", "LB", "RA" };
  unsigned x = (unsigned)seed * 2654435761u ^ (unsigned)(a / 12) * 40503u; x ^= x >> 13; x *= 1274126177u; x ^= x >> 16;
  return parse(moves[x % 12]);
}
static int bad_rebuilt, bad_roundtrip, steps_back, at_oldest, just_stepped;   /* just_stepped: REWIND takes no state after a step */
static void back1(int frame_after) {
  int r = rw_step();
  if (r < 0) { printf("rw_step -1\n"); return; }
  if (r == 1 && hn > 1) hn--;
  if (r == 0) at_oldest++;
  steps_back++;
  size_t n; const uint8_t *cur = rw_newest(&n);
  uint64_t hc = fnv(1469598103934665603ULL, cur, n);
  if (hc != hstack[hn - 1]) bad_rebuilt++;
  if (raw_hash() != hc) bad_roundtrip++;
  if (frame_after) { nes_set_pad(0); step(1); } else just_stepped = 1;
}
static int rw_cmd(const char *line, const char *cmd, const char *a, const char *b) {
  if (!strcmp(cmd, "rw")) { rw_set(atoi(a), atoi(b), 1); hn = 0; }
  else if (!strcmp(cmd, "walk")) { char c[16], n[16], sd[16], st[16] = "0"; sscanf(line, "%15s %15s %15s %15s", c, n, sd, st);
    int N = atoi(n), S = atoi(sd), A0 = atoi(st);
    for (int i = 0; i < N; i++) { nes_set_pad(walk_pad(S, A0 + i)); step(1); if (just_stepped) just_stepped = 0; else if (hn < 40000) hstack[hn++] = raw_hash(); } }
  else if (!strcmp(cmd, "back")) { int K = atoi(a); bad_rebuilt = bad_roundtrip = steps_back = at_oldest = 0;
    for (int i = 0; i < K; i++) back1(1);
    printf("back %d: rebuilt wrong %d, load-save differs %d, at oldest %d\n", steps_back, bad_rebuilt, bad_roundtrip, at_oldest); }
  else if (!strcmp(cmd, "step1")) { bad_rebuilt = bad_roundtrip = steps_back = at_oldest = 0; back1(0);
    printf("step1: rebuilt wrong %d, load-save differs %d\n", bad_rebuilt, bad_roundtrip); }
  else if (!strcmp(cmd, "ramhash")) printf("ramhash %s %016llx\n", a, (unsigned long long)ram_hash());
  else if (!strcmp(cmd, "rwdiff")) {   /* where the newest state REWIND kept and a fresh one differ */
    size_t n; const uint8_t *cur = rw_newest(&n); uint8_t *b2 = calloc(1, n ? n : 1); nes_state_save(b2, n); int k = 0;
    printf("rwdiff:"); for (size_t i = 0; i < n; i++) if (cur[i] != b2[i]) { if (k++ < 24) printf(" %zx:%02x/%02x", i, cur[i], b2[i]); }
    printf(" (%d bytes)\n", k); free(b2); }
  else if (!strcmp(cmd, "rwinfo")) { int o[10]; rw_info(o);
    printf("rwinfo states %d history %d KB state %d B take %d us mean %d us step %d B budget %d MB on %d\n", o[0], o[1], o[2], o[3], o[4], o[5], o[6], o[7]); }
  else return 0;
  return 1;
}
static unsigned parse(const char *s) {
  unsigned b = 0;
  for (; s && *s; s++) switch (*s) {
    case 'U': b |= 1 << RETRO_DEVICE_ID_JOYPAD_UP; break;   case 'D': b |= 1 << RETRO_DEVICE_ID_JOYPAD_DOWN; break;
    case 'L': b |= 1 << RETRO_DEVICE_ID_JOYPAD_LEFT; break; case 'R': b |= 1 << RETRO_DEVICE_ID_JOYPAD_RIGHT; break;
    case 'A': b |= 1 << RETRO_DEVICE_ID_JOYPAD_A; break;    case 'B': b |= 1 << RETRO_DEVICE_ID_JOYPAD_B; break;
    case 'T': b |= 1 << RETRO_DEVICE_ID_JOYPAD_START; break; case 'E': b |= 1 << RETRO_DEVICE_ID_JOYPAD_SELECT; break; }
  return b;
}
int main(int argc, char **argv) {
  nes_init(".", ".");
  if (nes_load(argv[1])) { fprintf(stderr, "load failed\n"); return 1; }
  fprintf(stderr, "fps %.4f rate %.0f state %zu\n", nes_fps(), nes_rate(), nes_state_size());
  FILE *rec = NULL; unsigned char lastchr[0x2000]; int havechr = 0;
  FILE *sc = fopen(argv[2], "r"); char line[256]; long frames = 0; int16_t tmp[8192];
  while (fgets(line, sizeof line, sc)) {
    char cmd[32] = "", a[200] = "", b[64] = ""; sscanf(line, "%31s %199s %63s", cmd, a, b);
    if (rw_cmd(line, cmd, a, b)) continue;
    if (!strcmp(cmd, "recopen")) { rec = fopen(a, "wb"); havechr = 0; }
    else if (!strcmp(cmd, "recclose")) { fclose(rec); rec = NULL; }
    else if (!strcmp(cmd, "rec")) {   /* rec N buttons: run N frames, append each to the recording */
      int n = atoi(a); nes_set_pad(parse(b));
      for (int i = 0; i < n; i++) {
        nes_run(); nes_audio(tmp, 8192); frames++;
        unsigned char chr[0x2000]; for (int k = 0; k < 0x2000; k++) chr[k] = nes_ppu_peek(k);
        int chg = !havechr || memcmp(chr, lastchr, 0x2000);
        fputc(chg ? 1 : 0, rec);
        for (unsigned x = 0; x < 0x800; x++) fputc(nes_peek(x), rec);
        for (unsigned x = 0x2000; x < 0x3000; x++) fputc(nes_ppu_peek(x), rec);
        for (unsigned x = 0x3F00; x < 0x3F20; x++) fputc(nes_ppu_peek(x), rec);
        if (chg) { fwrite(chr, 1, 0x2000, rec); memcpy(lastchr, chr, 0x2000); havechr = 1; }
      }
    }
    else if (!strcmp(cmd, "run")) { int n = atoi(a); nes_set_pad(parse(b)); for (int i = 0; i < n; i++) { nes_run(); nes_audio(tmp, 8192); frames++; } }
    else if (!strcmp(cmd, "tap")) { for (int k = 0; k < 2; k++) { nes_set_pad(k ? 0 : parse(a)); for (int i = 0; i < 6; i++) { nes_run(); nes_audio(tmp, 8192); frames++; } } }
    else if (!strcmp(cmd, "shot")) { int w, h, f; const uint16_t *p = nes_frame(&w, &h, &f); FILE *o = fopen(a, "wb");
      fprintf(o, "P6 %d %d 255\n", w, h);
      for (int i = 0; i < w * h; i++) { uint16_t c = p[i]; fputc((c >> 11) << 3, o); fputc(((c >> 5) & 63) << 2, o); fputc((c & 31) << 3, o); }
      fclose(o); }
    else if (!strcmp(cmd, "dump")) { FILE *o = fopen(a, "wb"); for (unsigned x = 0; x < 0x8000; x++) fputc(nes_peek(x), o);
      for (unsigned x = 0; x < 0x4000; x++) fputc(nes_ppu_peek(x), o); fclose(o); }
    else if (!strcmp(cmd, "save")) { size_t n = nes_state_size(); void *buf = malloc(n); nes_state_save(buf, n); FILE *o = fopen(a, "wb"); fwrite(buf, 1, n, o); fclose(o); free(buf); }
    else if (!strcmp(cmd, "load")) { FILE *i = fopen(a, "rb"); fseek(i, 0, SEEK_END); size_t n = ftell(i); rewind(i); void *buf = malloc(n); fread(buf, 1, n, i); fclose(i); printf("load %d\n", nes_state_load(buf, n)); free(buf); }
    else if (!strcmp(cmd, "poke")) { nes_poke(strtoul(a, 0, 16), strtoul(b, 0, 16)); }
    else if (!strcmp(cmd, "peek")) { unsigned ad = strtoul(a, 0, 16); int n = b[0] ? atoi(b) : 1; printf("%04X:", ad); for (int i = 0; i < n; i++) printf(" %02X", nes_peek(ad + i)); printf("\n"); }
  }
  fprintf(stderr, "frames %ld\n", frames);
  return 0;
}
