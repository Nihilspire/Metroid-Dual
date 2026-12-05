/* tests/ra/jvm (0.50): the core's side of RetroAchievements, standing in, for a PC build of native/rajni.c + ra.c +
 * rcheevos that the PC's JVM loads as libmetroiddual.so. The app's Ra.java and Native.java run over it unchanged.
 * After Wario Land 2 Dual's tests/ra/jvm/testlib.c.
 *  - what ra.c takes from nescore: nes_peek (the CPU's view: RAM at $0000-$07FF and its mirrors, the cartridge's work
 *    RAM at $6000-$7FFF) and nes_ppu_reg (FCEUmm's PPU[4]), which the test pokes at RA's NES addresses;
 *  - RaJniTest's helpers: the server's address, rc_client's clock in frames, live, frames run (md_ra_frame once after
 *    each, as nesjni's runFrame does after nes_run), pokes, and the state hooks nesjni.c calls. */
#include <jni.h>
#include <stddef.h>
#include <stdint.h>
#include <string.h>

#include "nescore.h"
#include "ra.h"

static uint8_t cpu[0x10000], ppu[4];
int nes_peek(unsigned a)
{
    a &= 0xFFFF;
    if (a < 0x2000) return cpu[a & 0x7FF];
    if (a >= 0x6000) return cpu[a];
    return 0;
}
int nes_ppu_reg(unsigned i) { return ppu[i & 3]; }

#define T(name) Java_com_jack_metroiddual_RaJniTest_##name

JNIEXPORT void JNICALL T(host)(JNIEnv *env, jclass c, jstring url)
{
    (void)c;
    const char *u = (*env)->GetStringUTFChars(env, url, NULL);
    md_ra_set_host(u);
    (*env)->ReleaseStringUTFChars(env, url, u);
}

JNIEXPORT void JNICALL T(clock)(JNIEnv *env, jclass c, jboolean frames) { (void)env; (void)c; md_ra_frame_clock(frames ? 1 : 0); }
JNIEXPORT void JNICALL T(live)(JNIEnv *env, jclass c, jboolean on) { (void)env; (void)c; md_ra_live(on ? 1 : 0); }
JNIEXPORT jint JNICALL T(pending)(JNIEnv *env, jclass c) { (void)env; (void)c; return md_ra_pending(); }

/* n frames, as the emulation thread runs them */
JNIEXPORT void JNICALL T(frames)(JNIEnv *env, jclass c, jint n)
{
    (void)env; (void)c;
    for (int i = 0; i < n; i++) md_ra_frame();
}

/* One byte at RA's NES address, where the core has it: RAM at $0000-$07FF (its mirrors to $1FFF write the same byte),
 * PPU registers $2000-$2003, the cartridge's work RAM $6000-$7FFF. Nothing else. */
static void poke1(unsigned a, uint8_t v)
{
    if (a < 0x2000) cpu[a & 0x7FF] = v;
    else if (a < 0x2004) ppu[a - 0x2000] = v;
    else if (a >= 0x6000 && a < 0x8000) cpu[a] = v;
}

JNIEXPORT void JNICALL T(poke)(JNIEnv *env, jclass c, jint addr, jbyteArray b)
{
    (void)c;
    jsize n = (*env)->GetArrayLength(env, b);
    jbyte v[64];
    if (addr < 0 || n > 64) return;
    (*env)->GetByteArrayRegion(env, b, 0, n, v);
    for (jsize i = 0; i < n; i++) poke1((unsigned)addr + (unsigned)i, (uint8_t)v[i]);
}

/* nesjni.c's state hooks, after a state is written / loaded at path: "<path>.ra" beside it */
JNIEXPORT void JNICALL T(stateSaved)(JNIEnv *env, jclass c, jstring path)
{
    (void)c;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    md_ra_state_saved(p);
    (*env)->ReleaseStringUTFChars(env, path, p);
}

JNIEXPORT void JNICALL T(stateLoaded)(JNIEnv *env, jclass c, jstring path)
{
    (void)c;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    md_ra_state_loaded(p);
    (*env)->ReleaseStringUTFChars(env, path, p);
}
