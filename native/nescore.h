#pragma once
#include <stdint.h>
#include <stddef.h>
void nes_log(const char *msg);                 /* provided by the frontend */
int nes_init(const char *sysdir, const char *savedir);
int nes_load(const char *path);
void nes_unload(void);
void nes_reset(void);
void nes_set_pad(unsigned bits);
void nes_run(void);
const uint16_t *nes_frame(int *w, int *h, int *fresh);
int nes_audio(int16_t *out, int max);
double nes_fps(void);
double nes_rate(void);
int nes_peek(unsigned a);
void nes_poke(unsigned a, unsigned v);
int nes_ppu_peek(unsigned a);
int nes_ppu_reg(unsigned i);                   /* $2000-$2003 as FCEUmm keeps them (PPU[]), for RetroAchievements (0.50) */
size_t nes_state_size(void);
int nes_state_save(void *buf, size_t n);
int nes_state_load(const void *buf, size_t n);  /* a load: REWIND's history starts again */
int nes_raw_state_load(const void *buf, size_t n);   /* REWIND's own step back: the history stays */
/* rewind.c: REWIND (0.57). rw_take after each frame (nes_run), rw_clear on a load, reset, new game or unload. */
void rw_take(void);
void rw_clear(void);
void rw_set(int on, int mb, int every);
void rw_every(int every);
int rw_step(void);                             /* 1 stepped back, 0 at the oldest, -1 nothing kept */
void rw_info(int *o10);
const char *nes_palette_name(void);
void nes_set_palette(const char *p);
void nes_set_overclock(int on);
