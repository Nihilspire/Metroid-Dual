/* Metroid Dual 0.50: the JNI for RetroAchievements (ra.c), package com.jack.metroiddual, class Native. Wario Land 2
 * Dual 0.15's rajni.c (Secret of Mana Dual 0.34's, Portrait of Ruin Dual 0.29's). Apart from nesjni.c so a test can build
 * it with ra.c and rcheevos for the PC's JVM. nesjni.c calls md_ra_frame after each frame, sets md_ra_live round each
 * game and keeps progress beside the states. */
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "ra.h"

#define J(name) Java_com_jack_metroiddual_Native_##name
#define EXPORT __attribute__((visibility("default")))

/* ---- RetroAchievements, softcore only (ra.c). Nothing here calls Java: the app's network thread takes each request
 * (raNext), does it over HTTPS and answers it (raReply); the UI polls the events (raPoll). Text from rcheevos (titles,
 * names) comes back as UTF-8 bytes, so any character survives. ---- */

static jbyteArray bytes_of(JNIEnv *env, const char *s, size_t n)
{
    jbyteArray b = (*env)->NewByteArray(env, (jsize)n);
    if (b && n) (*env)->SetByteArrayRegion(env, b, 0, (jsize)n, (const jbyte *)s);
    return b;
}

/* A Java byte[] (UTF-8) as a C string in buf; "" if it doesn't fit. */
static void cstr_of(JNIEnv *env, jbyteArray a, char *buf, size_t size)
{
    buf[0] = 0;
    if (!a) return;
    jsize n = (*env)->GetArrayLength(env, a);
    if (n <= 0 || (size_t)n >= size) return;
    (*env)->GetByteArrayRegion(env, a, 0, n, (jbyte *)buf);
    buf[n] = 0;
}

EXPORT jboolean JNICALL J(raInit)(JNIEnv *env, jclass c)
{
    (void)env; (void)c;
    return md_ra_init() ? JNI_TRUE : JNI_FALSE;
}

/* The password (token = false) only passes through: rc_client sends it once and keeps the token it gets. */
EXPORT void JNICALL J(raLogin)(JNIEnv *env, jclass c, jbyteArray user, jbyteArray secret, jboolean token)
{
    (void)c;
    char u[256], s[512];
    cstr_of(env, user, u, sizeof u);
    cstr_of(env, secret, s, sizeof s);
    if (u[0] && s[0]) md_ra_login(u, s, token ? 1 : 0);
    memset(s, 0, sizeof s);
}

EXPORT void JNICALL J(raLogout)(JNIEnv *env, jclass c) { (void)env; (void)c; md_ra_logout(); }
EXPORT void JNICALL J(raUnload)(JNIEnv *env, jclass c) { (void)env; (void)c; md_ra_unload_game(); }
EXPORT void JNICALL J(raReset)(JNIEnv *env, jclass c) { (void)env; (void)c; md_ra_reset(); }
EXPORT void JNICALL J(raIdle)(JNIEnv *env, jclass c) { (void)env; (void)c; md_ra_idle(); }

/* Hashes the ROM (the MD5 past its iNES header), then asks for its set: call it off the UI thread. */
EXPORT void JNICALL J(raLoad)(JNIEnv *env, jclass c, jstring rom)
{
    (void)c;
    const char *p = (*env)->GetStringUTFChars(env, rom, NULL);
    if (!p) return;
    md_ra_load_game(p);
    (*env)->ReleaseStringUTFChars(env, rom, p);
}

/* The next request to send, waiting up to waitMs: { id, url, post or null, content type or null }, or null. */
EXPORT jobjectArray JNICALL J(raNext)(JNIEnv *env, jclass c, jint wait_ms)
{
    (void)c;
    md_ra_request_t r;
    if (!md_ra_next_request(&r, wait_ms)) return NULL;
    jclass sc = (*env)->FindClass(env, "java/lang/String");
    jobjectArray a = sc ? (*env)->NewObjectArray(env, 4, sc, NULL) : NULL;
    if (!a) { md_ra_reply(r.id, -2, NULL, 0); return NULL; }   /* rc_client tries it again */
    char id[16];
    snprintf(id, sizeof id, "%u", r.id);
    const char *v[4] = { id, r.url, r.post, r.content_type };
    for (int i = 0; i < 4; i++)
        if (v[i]) (*env)->SetObjectArrayElement(env, a, i, (*env)->NewStringUTF(env, v[i]));
    return a;
}

/* status: the HTTP status, or -2 when nothing came back (rc_client retries what it should). */
EXPORT void JNICALL J(raReply)(JNIEnv *env, jclass c, jint id, jint status, jbyteArray body)
{
    (void)c;
    jsize n = body ? (*env)->GetArrayLength(env, body) : 0;
    char *b = NULL;
    if (n > 0 && (b = (char *)malloc((size_t)n + 1)) != NULL) {
        (*env)->GetByteArrayRegion(env, body, 0, n, (jbyte *)b);
        b[n] = 0;
    }
    md_ra_reply((unsigned)id, b || n == 0 ? status : -2, b, b ? (size_t)n : 0);
    free(b);
}

/* The next event, "type\x1fid\x1fpoints\x1ftitle\x1fdescription\x1fframe\x1fbadge" in UTF-8, or null. */
EXPORT jbyteArray JNICALL J(raPoll)(JNIEnv *env, jclass c)
{
    (void)c;
    char e[600];
    if (!md_ra_poll_event(e, sizeof e)) return NULL;
    return bytes_of(env, e, strlen(e));
}

/* "user\x1ftoken\x1fsoftcore points", empty if not logged in. */
EXPORT jbyteArray JNICALL J(raUser)(JNIEnv *env, jclass c)
{
    (void)c;
    char u[512];
    size_t n = md_ra_user(u, sizeof u);
    jbyteArray b = bytes_of(env, u, n);
    memset(u, 0, sizeof u);
    return b;
}

/* "game id\x1ftitle\x1funlocked\x1ftotal\x1fhash", empty if no set is loaded. */
EXPORT jbyteArray JNICALL J(raGame)(JNIEnv *env, jclass c)
{
    (void)c;
    char g[600];
    return bytes_of(env, g, md_ra_game(g, sizeof g));
}

/* The ACHIEVEMENTS page: the set's list (ra.h md_ra_list) in UTF-8, empty if no set is loaded. */
EXPORT jbyteArray JNICALL J(raList)(JNIEnv *env, jclass c)
{
    (void)c;
    size_t n = 0;
    char *s = md_ra_list(&n);
    jbyteArray b = bytes_of(env, s ? s : "", s ? n : 0);
    free(s);
    return b;
}

EXPORT jstring JNICALL J(raUserAgent)(JNIEnv *env, jclass c)
{
    (void)c;
    char ua[64];
    md_ra_user_agent_clause(ua, sizeof ua);
    return (*env)->NewStringUTF(env, ua);
}
