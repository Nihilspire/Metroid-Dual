/* Metroid Dual: RetroAchievements, softcore only, from 0.50 (the user: "add softcore RA support following the playbook";
 * Dual Playbook 13). rajni.c gives it to Java; tests/ra runs it on the PC against mock servers.
 *
 * rcheevos 12.3.0 (native/rcheevos, MIT, RetroAchievements.org) does the work. This is Wario Land 2 Dual 0.15's
 * native/ra.c (Secret of Mana Dual 0.34's, Portrait of Ruin Dual's, itself after upstream SeedlessDS's
 * app/src/main/cpp/ra_client.c, GPL-3.0-or-later) for the NES (RA console 7):
 *  - Memory is RA's NES map (rcheevos consoleinfo.c) as RetroArch's FCEUmm core fills it (libretro.c's memory
 *    descriptors, read through rcheevos' rc_libretro.c), since RA's sets are made and checked on that: the 2 KB of RAM at
 *    $0000-$07FF (rcheevos maps its mirrors at $0800-$1FFF onto it), the PPU's first four registers at $2000-$2003
 *    (FCEUmm's PPU[]; its descriptor stops there), and the cartridge's 8 KB of work RAM at $6000-$7FFF (Metroid's
 *    SNROM board; mmc1.c's FCEU_CheatAddRAM). Nothing else has a descriptor in RetroArch (the other PPU and APU
 *    registers, the expansion area, the cartridge ROM from $8000), so an achievement there is unsupported in both.
 *  - The ROM is hashed with rcheevos' own NES hash (the MD5 of what follows the iNES header): b2d2d9ed... is linked to
 *    RA's game 1487 (checked Dec 4 2026 with r=gameid).
 *  - md_ra_frame runs after each nes_run of the app's frame loop (nesjni.c runFrame) on the emulation thread, so every
 *    read sees a whole frame. Memory is read only there: anywhere else (a set loading, on the network's thread) the
 *    addresses answer zeros, which is all rc_client's check at load needs.
 *  - Progress goes with save states: nesjni.c's stateSave / stateLoad call md_ra_state_saved / _loaded, which keep
 *    "<state>.ra" beside each state. A state loaded before its set has come (CONTINUE) keeps its bytes until the set
 *    loads.
 *  - Nothing here calls Java: requests and events wait in queues the host takes them from. One lock round every
 *    rc_client call. Hardcore never: rc_client_set_hardcore_enabled(0) first (the Dual has save states, fast forward,
 *    playtest codes and NO SLOWDOWN; RA's server takes an unknown client's unlocks as softcore anyway).
 *  - The badge and icon names go out with the events and the list, for the pictures Ra.java fetches; RA's own warning
 *    entry is kept out of the list, the counts and the events.
 */
#include <errno.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "rc_client.h"
#include "rc_consoles.h"
#include "rc_hash.h"

#include "nescore.h"
#include "ra.h"

#ifdef ANDROID
#include <android/log.h>
#define RA_LOG(...) __android_log_print(ANDROID_LOG_INFO, "MetroidDualRA", __VA_ARGS__)
#else
#define RA_LOG(...) (fprintf(stderr, "ra: " __VA_ARGS__), fputc('\n', stderr))
#endif

#define FS "\x1f"

static rc_client_t *cl;
static pthread_mutex_t lk = PTHREAD_MUTEX_INITIALIZER;   /* every rc_client call, and the memory flags */
static int in_frame;                                      /* inside md_ra_frame: the core's memory is whole */
static int live;
static char game_hash[33];
/* A state's progress that loaded before its set had come (CONTINUE at the app's start loads its state at once; the set
 * comes over the network after, or later still if that fetch fails): kept here and put in when the set loads. A state
 * saved meanwhile gets these bytes beside it. Gone with a state loaded with the set there or without progress, a
 * reset, or the game's end (live 0). Not with an unload (0.15): Ra.ensure unloads to ask again for a set that failed
 * (offline at CONTINUE, then the menu), for the same game (Portrait of Ruin Dual 0.31, Wario Land 2 Dual 0.15). Under lk. */
static uint8_t *pend;
static size_t pend_n;

static void pend_clear(void) { free(pend); pend = NULL; pend_n = 0; }

/* ---- memory ---- */

/* One byte at RA's NES address a; -1: no such address (as in RetroArch's map, above). The caller holds lk. rc_client
 * checks every address when a set loads, which can be before a frame (and on the network's thread): the memory is
 * always there in the game, so outside a frame the addresses answer zeros rather than "no such address" (that would
 * disable those achievements for the session). */
static int byte_at(uint32_t a)
{
    if (a < 0x2000u) return in_frame ? nes_peek(a & 0x7FFu) : 0;          /* RAM and its mirrors */
    if (a < 0x2004u) return in_frame ? nes_ppu_reg(a - 0x2000u) : 0;      /* PPUCTRL, PPUMASK, PPUSTATUS, OAMADDR */
    if (a >= 0x6000u && a < 0x8000u) return in_frame ? nes_peek(a) : 0;   /* the cartridge's work RAM */
    return -1;
}

static uint32_t read_memory(uint32_t a, uint8_t *buf, uint32_t n, rc_client_t *c)
{
    (void)c;
    uint32_t done = 0;
    for (; done < n; done++) {
        int v = byte_at(a + done);
        if (v < 0) break;
        buf[done] = (uint8_t)v;
    }
    return done;
}

/* ---- the network: a queue of requests the host answers ---- */

typedef struct req {
    struct req *next;
    unsigned id;
    int taken;
    char *url, *post, *ctype;
    rc_client_server_callback_t cb;
    void *cbdata;
} req_t;

static pthread_mutex_t qk = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t qc = PTHREAD_COND_INITIALIZER;
static req_t *reqs;
static unsigned next_id = 1;

static char *dup_or_null(const char *s) { return s ? strdup(s) : NULL; }

static void server_call(const rc_api_request_t *r, rc_client_server_callback_t cb, void *data, rc_client_t *c)
{
    (void)c;
    req_t *q = (req_t *)calloc(1, sizeof *q);
    if (!q) { rc_api_server_response_t e = {NULL, 0, RC_API_SERVER_RESPONSE_RETRYABLE_CLIENT_ERROR}; cb(&e, data); return; }
    q->url = dup_or_null(r->url ? r->url : "");
    q->post = dup_or_null(r->post_data);
    q->ctype = dup_or_null(r->content_type);
    q->cb = cb;
    q->cbdata = data;
    pthread_mutex_lock(&qk);
    q->id = next_id++;
    req_t **t = &reqs;
    while (*t) t = &(*t)->next;
    *t = q;
    pthread_cond_broadcast(&qc);
    pthread_mutex_unlock(&qk);
}

int md_ra_next_request(md_ra_request_t *out, int wait_ms)
{
    struct timespec until;
    clock_gettime(CLOCK_REALTIME, &until);
    until.tv_sec += wait_ms / 1000;
    until.tv_nsec += (long)(wait_ms % 1000) * 1000000L;
    if (until.tv_nsec >= 1000000000L) { until.tv_sec++; until.tv_nsec -= 1000000000L; }
    pthread_mutex_lock(&qk);
    for (;;) {
        for (req_t *q = reqs; q; q = q->next) {
            if (q->taken) continue;
            q->taken = 1;
            out->id = q->id;
            out->url = q->url;
            out->post = q->post;
            out->content_type = q->ctype;
            pthread_mutex_unlock(&qk);
            return 1;
        }
        if (wait_ms <= 0 || pthread_cond_timedwait(&qc, &qk, &until) == ETIMEDOUT) break;
    }
    pthread_mutex_unlock(&qk);
    return 0;
}

int md_ra_pending(void)
{
    int n = 0;
    pthread_mutex_lock(&qk);
    for (req_t *q = reqs; q; q = q->next) n++;
    pthread_mutex_unlock(&qk);
    return n;
}

void md_ra_reply(unsigned id, int http_status, const char *body, size_t len)
{
    pthread_mutex_lock(&qk);
    req_t *q = NULL;
    for (req_t **p = &reqs; *p; p = &(*p)->next)
        if ((*p)->id == id) { q = *p; *p = q->next; break; }
    pthread_mutex_unlock(&qk);
    if (!q) return;
    rc_api_server_response_t resp;
    resp.body = body;
    resp.body_length = body ? len : 0;
    resp.http_status_code = http_status;
    pthread_mutex_lock(&lk);
    q->cb(&resp, q->cbdata);
    pthread_mutex_unlock(&lk);
    free(q->url);
    free(q->post);
    free(q->ctype);
    free(q);
}

/* ---- events: a ring the host polls ---- */

#define EV_N 64
#define EV_LEN 512
static char evq[EV_N][EV_LEN];
static unsigned ev_head, ev_tail;   /* under qk */

static unsigned long frames_seen;   /* frames rc_client has looked at (under lk) */

/* ---- RA's warning entry (0.34, Portrait of Ruin Dual 0.30's) ----
 * For a client it doesn't know, RA's server puts an entry of its own into the set: "Warning: Unknown Emulator"
 * ("Warning: Outdated Emulator (please update)" for an old one), 0 points, "Hardcore unlocks cannot be earned
 * using this emulator.", which unlocks itself a few seconds in. Its ID is RAWeb's Achievement::CLIENT_WARNING_ID.
 * It isn't one of the game's achievements, and the app is softcore only anyway, so it stays out of the list,
 * the counts and the cards. rc_client still keeps it (and sends its unlock), as the server expects. */
#define RA_CLIENT_WARNING_ID 101000001u

static int client_warning(const rc_client_achievement_t *a)
{
    return a && (a->id == RA_CLIENT_WARNING_ID ||
                 (a->points == 0 && a->title && !strncmp(a->title, "Warning: ", 9)));
}

typedef struct { unsigned unlocked, total, points, points_total, unsupported; } counts_t;

static unsigned less(unsigned v, unsigned by) { return v > by ? v - by : 0; }

/* the summary's counts without the warning entry; the caller holds lk */
static void game_counts(rc_client_t *c, counts_t *n)
{
    rc_client_user_game_summary_t s;
    memset(&s, 0, sizeof s);
    rc_client_get_user_game_summary(c, &s);
    n->unlocked = s.num_unlocked_achievements;
    n->total = s.num_core_achievements;
    n->points = s.points_unlocked;
    n->points_total = s.points_core;
    n->unsupported = s.num_unsupported_achievements;
    rc_client_achievement_list_t *l = rc_client_create_achievement_list(c, RC_CLIENT_ACHIEVEMENT_CATEGORY_CORE,
                                                                       RC_CLIENT_ACHIEVEMENT_LIST_GROUPING_LOCK_STATE);
    if (!l) return;
    for (uint32_t i = 0; i < l->num_buckets; i++)
        for (uint32_t j = 0; j < l->buckets[i].num_achievements; j++) {
            const rc_client_achievement_t *a = l->buckets[i].achievements[j];
            if (!client_warning(a)) continue;
            n->total = less(n->total, 1);
            n->points_total = less(n->points_total, a->points);
            /* the summary counts softcore unlocks (hardcore is never on here) */
            if (a->unlocked & RC_CLIENT_ACHIEVEMENT_UNLOCKED_SOFTCORE) {
                n->unlocked = less(n->unlocked, 1);
                n->points = less(n->points, a->points);
            }
            if (a->bucket == RC_CLIENT_ACHIEVEMENT_BUCKET_UNSUPPORTED) n->unsupported = less(n->unsupported, 1);
        }
    rc_client_destroy_achievement_list(l);
}

/* badge (0.34): the achievement's badge name on RA, or the game's (or a bonus set's) icon name; Ra.java fetches
 * the picture itself */
static void push_event(int type, unsigned id, unsigned points, const char *title, const char *desc, const char *badge)
{
    char e[EV_LEN];
    snprintf(e, sizeof e, "%d" FS "%u" FS "%u" FS "%s" FS "%s" FS "%lu" FS "%s", type, id, points, title ? title : "",
             desc ? desc : "", frames_seen, badge ? badge : "");
    pthread_mutex_lock(&qk);
    /* a measured count can move every frame: an update takes the place of the last one waiting for the same
     * achievement, so they never crowd an unlock out of the ring */
    char head[32];
    int hn = snprintf(head, sizeof head, "%d" FS "%u" FS, type, id);
    if (type == RC_CLIENT_EVENT_ACHIEVEMENT_PROGRESS_INDICATOR_UPDATE && ev_tail != ev_head &&
        !strncmp(evq[(ev_tail - 1) % EV_N], head, (size_t)hn)) {
        memcpy(evq[(ev_tail - 1) % EV_N], e, EV_LEN);
    } else {
        if (ev_tail - ev_head == EV_N) ev_head++;   /* full: the oldest goes */
        memcpy(evq[ev_tail % EV_N], e, EV_LEN);
        ev_tail++;
    }
    pthread_mutex_unlock(&qk);
    if (type != RC_CLIENT_EVENT_ACHIEVEMENT_PROGRESS_INDICATOR_UPDATE) {
        for (char *c = e; *c; c++) if (*c == 0x1f) *c = '|';
        RA_LOG("event %s", e);
    }
}

int md_ra_poll_event(char *out, size_t size)
{
    int got = 0;
    pthread_mutex_lock(&qk);
    if (ev_head != ev_tail) {
        snprintf(out, size, "%s", evq[ev_head % EV_N]);
        ev_head++;
        got = 1;
    }
    pthread_mutex_unlock(&qk);
    return got;
}

static void event_handler(const rc_client_event_t *ev, rc_client_t *c)
{
    (void)c;
    const rc_client_achievement_t *a = ev->achievement;
    if (client_warning(a)) {   /* no card for RA's warning entry */
        RA_LOG("event %d for the server's warning entry %u, not shown", (int)ev->type, a->id);
        return;
    }
    switch (ev->type) {
    case RC_CLIENT_EVENT_ACHIEVEMENT_TRIGGERED:
    case RC_CLIENT_EVENT_ACHIEVEMENT_CHALLENGE_INDICATOR_SHOW:
    case RC_CLIENT_EVENT_ACHIEVEMENT_CHALLENGE_INDICATOR_HIDE:
        if (a) push_event((int)ev->type, a->id, a->points, a->title, a->description, a->badge_name);
        break;
    case RC_CLIENT_EVENT_ACHIEVEMENT_PROGRESS_INDICATOR_SHOW:
    case RC_CLIENT_EVENT_ACHIEVEMENT_PROGRESS_INDICATOR_UPDATE:
        if (a) push_event((int)ev->type, a->id, a->points, a->title, a->measured_progress, a->badge_name);
        break;
    case RC_CLIENT_EVENT_SUBSET_COMPLETED:   /* the bonus set's own icon */
        push_event((int)ev->type, ev->subset ? ev->subset->id : 0, 0, ev->subset && ev->subset->title ? ev->subset->title : "",
                   "", ev->subset ? ev->subset->badge_name : "");
        break;
    case RC_CLIENT_EVENT_ACHIEVEMENT_PROGRESS_INDICATOR_HIDE:
    case RC_CLIENT_EVENT_GAME_COMPLETED:
    case RC_CLIENT_EVENT_DISCONNECTED:
    case RC_CLIENT_EVENT_RECONNECTED:
        push_event((int)ev->type, 0, 0, "", "", "");
        break;
    case RC_CLIENT_EVENT_SERVER_ERROR:
        push_event((int)ev->type, 0, 0, ev->server_error && ev->server_error->api ? ev->server_error->api : "",
                   ev->server_error && ev->server_error->error_message ? ev->server_error->error_message : "", "");
        break;
    default:   /* leaderboards do nothing in softcore; RESET comes only with hardcore */
        break;
    }
}

static void log_message(const char *m, const rc_client_t *c)
{
    (void)c;
    RA_LOG("rc %s", m);
}

/* ---- login and the game ---- */

static void login_cb(int result, const char *err, rc_client_t *c, void *ud)
{
    (void)ud;
    const rc_client_user_t *u = result == RC_OK ? rc_client_get_user_info(c) : NULL;
    push_event(MD_RA_EV_LOGIN, (unsigned)(result == RC_OK ? 0 : -result), u ? u->score_softcore : 0,
               u ? u->display_name : (err ? err : "login failed"), "", "");
}

static void load_cb(int result, const char *err, rc_client_t *c, void *ud)
{
    (void)ud;
    if (result != RC_OK) {
        push_event(MD_RA_EV_LOAD, (unsigned)-result, 0, err ? err : "no achievements for this game", game_hash, "");
        return;
    }
    if (pend) {   /* the state's progress, from before the set came (called under lk, from md_ra_reply) */
        int ok = rc_client_deserialize_progress_sized(c, pend, pend_n) == RC_OK;
        RA_LOG("progress from before the set: %zu bytes, %s", pend_n, ok ? "put in" : "refused");
        pend_clear();
    }
    const rc_client_game_t *g = rc_client_get_game_info(c);
    counts_t n;
    game_counts(c, &n);
    char d[64];
    snprintf(d, sizeof d, "%u/%u", n.unlocked, n.total);
    push_event(MD_RA_EV_LOAD, 0, g ? g->id : 0, g && g->title ? g->title : "", d, g ? g->badge_name : "");
}

void md_ra_set_host(const char *host)
{
    pthread_mutex_lock(&lk);
    if (cl) rc_client_set_host(cl, host ? host : "");   /* "" = the default; NULL would crash it */
    /* not rc_api_set_image_host: with only the image host set, rcheevos 12.3 reads its unset global web host
     * (strstr(NULL)) building each badge's URL. The app builds image URLs itself from the badge names (Ra.java). */
    pthread_mutex_unlock(&lk);
}

void md_ra_login(const char *user, const char *secret, int is_token)
{
    pthread_mutex_lock(&lk);
    if (cl) {
        if (is_token) rc_client_begin_login_with_token(cl, user, secret, login_cb, NULL);
        else rc_client_begin_login_with_password(cl, user, secret, login_cb, NULL);
    }
    pthread_mutex_unlock(&lk);
}

void md_ra_logout(void)
{
    pthread_mutex_lock(&lk);
    if (cl) rc_client_logout(cl);
    pthread_mutex_unlock(&lk);
}

void md_ra_load_game(const char *rom_path)
{
    char h[33] = {0};
    if (!rc_hash_generate_from_file(h, RC_CONSOLE_NINTENDO, rom_path)) {
        push_event(MD_RA_EV_LOAD, 1, 0, "could not read the ROM", "", "");
        return;
    }
    pthread_mutex_lock(&lk);
    memcpy(game_hash, h, sizeof game_hash);
    RA_LOG("rom hash %s", game_hash);
    if (cl) rc_client_begin_load_game(cl, game_hash, load_cb, NULL);
    pthread_mutex_unlock(&lk);
}

void md_ra_unload_game(void)
{
    pthread_mutex_lock(&lk);
    if (cl) rc_client_unload_game(cl);
    /* the waiting bytes stay (0.15, as PoR Dual 0.31 and Secret of Mana Dual 0.36): Ra.ensure unloads before it asks
     * again for a set that failed, and the state loaded before it is still the game's. They go with the game
     * (md_ra_live 0), a reset, or another state's load. */
    pthread_mutex_unlock(&lk);
}

void md_ra_live(int on)
{
    pthread_mutex_lock(&lk);
    live = on;
    if (!on) pend_clear();
    pthread_mutex_unlock(&lk);
}

void md_ra_reset(void)
{
    pthread_mutex_lock(&lk);
    if (cl) rc_client_reset(cl);
    pend_clear();
    pthread_mutex_unlock(&lk);
}

void md_ra_idle(void)
{
    pthread_mutex_lock(&lk);
    if (cl) rc_client_idle(cl);
    pthread_mutex_unlock(&lk);
}

size_t md_ra_user(char *out, size_t size)
{
    out[0] = 0;
    pthread_mutex_lock(&lk);
    const rc_client_user_t *u = cl ? rc_client_get_user_info(cl) : NULL;
    if (u) snprintf(out, size, "%s" FS "%s" FS "%u", u->username ? u->username : "", u->token ? u->token : "",
                    u->score_softcore);
    pthread_mutex_unlock(&lk);
    return strlen(out);
}

size_t md_ra_game(char *out, size_t size)
{
    out[0] = 0;
    pthread_mutex_lock(&lk);
    const rc_client_game_t *g = cl && rc_client_is_game_loaded(cl) ? rc_client_get_game_info(cl) : NULL;
    if (g) {
        counts_t n;
        game_counts(cl, &n);
        snprintf(out, size, "%u" FS "%s" FS "%u" FS "%u" FS "%s", g->id, g->title ? g->title : "",
                 n.unlocked, n.total, g->hash ? g->hash : "");
    }
    pthread_mutex_unlock(&lk);
    return strlen(out);
}

/* ---- the ACHIEVEMENTS page's list (Portrait of Ruin Dual 0.29's) ---- */

typedef struct { char *p; size_t n, cap; int bad; } sbuf_t;

static void sb_put(sbuf_t *b, const char *s, size_t n)
{
    if (b->bad) return;
    if (b->n + n + 1 > b->cap) {
        size_t cap = b->cap ? b->cap : 4096;
        while (b->n + n + 1 > cap) cap *= 2;
        char *p = (char *)realloc(b->p, cap);
        if (!p) { b->bad = 1; return; }
        b->p = p;
        b->cap = cap;
    }
    memcpy(b->p + b->n, s, n);
    b->n += n;
    b->p[b->n] = 0;
}

/* RA's text: the separators (and any control character) can't come through */
static void sb_text(sbuf_t *b, const char *s)
{
    if (!s) return;
    for (; *s; s++) {
        char c = (unsigned char)*s < 0x20 ? ' ' : *s;
        sb_put(b, &c, 1);
    }
}

static void sb_num(sbuf_t *b, const char *fmt, double v)
{
    char t[48];
    int n = snprintf(t, sizeof t, fmt, v);
    if (n > 0) sb_put(b, t, (size_t)n < sizeof t ? (size_t)n : sizeof t - 1);
}

static void sb_uint(sbuf_t *b, unsigned long long v)
{
    char t[24];
    int n = snprintf(t, sizeof t, "%llu", v);
    if (n > 0) sb_put(b, t, (size_t)n);
}

char *md_ra_list(size_t *len)
{
    sbuf_t b;
    memset(&b, 0, sizeof b);
    *len = 0;
    pthread_mutex_lock(&lk);
    const rc_client_game_t *g = cl && rc_client_is_game_loaded(cl) ? rc_client_get_game_info(cl) : NULL;
    if (g) {
        counts_t n;
        game_counts(cl, &n);
        sb_text(&b, g->title);
        unsigned v[5] = { n.unlocked, n.total, n.points, n.points_total, n.unsupported };
        for (int i = 0; i < 5; i++) { sb_put(&b, FS, 1); sb_uint(&b, v[i]); }
        sb_put(&b, FS, 1);
        sb_text(&b, g->badge_name);   /* the game's icon (0.34) */
        rc_client_achievement_list_t *l = rc_client_create_achievement_list(cl, RC_CLIENT_ACHIEVEMENT_CATEGORY_CORE,
                                                                           RC_CLIENT_ACHIEVEMENT_LIST_GROUPING_PROGRESS);
        if (l) {
            for (uint32_t i = 0; i < l->num_buckets; i++) {
                const rc_client_achievement_bucket_t *k = &l->buckets[i];
                for (uint32_t j = 0; j < k->num_achievements; j++) {
                    const rc_client_achievement_t *a = k->achievements[j];
                    if (client_warning(a)) continue;
                    sb_put(&b, "\x1e", 1);
                    sb_uint(&b, k->bucket_type); sb_put(&b, FS, 1);
                    sb_uint(&b, a->id); sb_put(&b, FS, 1);
                    sb_uint(&b, a->points); sb_put(&b, FS, 1);
                    sb_text(&b, a->title); sb_put(&b, FS, 1);
                    sb_text(&b, a->description); sb_put(&b, FS, 1);
                    sb_text(&b, a->measured_progress); sb_put(&b, FS, 1);
                    sb_num(&b, "%.1f", a->measured_percent); sb_put(&b, FS, 1);
                    sb_uint(&b, a->unlock_time > 0 ? (unsigned long long)a->unlock_time : 0); sb_put(&b, FS, 1);
                    sb_uint(&b, a->type); sb_put(&b, FS, 1);
                    sb_num(&b, "%.2f", a->rarity); sb_put(&b, FS, 1);
                    sb_text(&b, a->badge_name);   /* its badge (0.34) */
                }
            }
            rc_client_destroy_achievement_list(l);
        }
    }
    pthread_mutex_unlock(&lk);
    if (b.bad || !b.p) { free(b.p); return NULL; }
    *len = b.n;
    return b.p;
}

static rc_clock_t frame_clock(const rc_client_t *c)
{
    (void)c;
    return (rc_clock_t)(1000000 + frames_seen * 1000 / 60);   /* rc_client's retry and ping timing, in frames */
}

void md_ra_frame_clock(int on)
{
    pthread_mutex_lock(&lk);
    if (cl) rc_client_set_get_time_millisecs_function(cl, on ? frame_clock : NULL);
    pthread_mutex_unlock(&lk);
}

size_t md_ra_user_agent_clause(char *out, size_t size)
{
    out[0] = 0;
    pthread_mutex_lock(&lk);
    if (cl) rc_client_get_user_agent_clause(cl, out, size);
    pthread_mutex_unlock(&lk);
    return strlen(out);
}

/* ---- the frame and the states (emulation thread) ---- */

void md_ra_frame(void)
{
    pthread_mutex_lock(&lk);
    if (live && cl) {
        in_frame = 1;
        frames_seen++;
        rc_client_do_frame(cl);
        in_frame = 0;
    }
    pthread_mutex_unlock(&lk);
}

/* ---- "<state>.ra" beside each state (nesjni.c) ---- */

void md_ra_state_saved(const char *state)
{
    char p[1024], t[1040];
    snprintf(p, sizeof p, "%s.ra", state);
    snprintf(t, sizeof t, "%s.tmp", p);
    size_t n = md_ra_progress_size();
    uint8_t *b = n ? (uint8_t *)malloc(n) : NULL;
    if (b && md_ra_progress_save(b, n)) {
        FILE *f = fopen(t, "wb");
        int ok = f && fwrite(b, 1, n, f) == n;
        if (f) ok = fclose(f) == 0 && ok;
        if (ok && rename(t, p) == 0) { free(b); return; }
        remove(t);
    } else {
        /* no set loaded: a state loaded before the set came still has its progress waiting (pend), so that goes
         * beside the new state (nothing has counted since); else none, and an old file goes */
        pthread_mutex_lock(&lk);
        size_t pn = pend_n;
        uint8_t *pc = pn ? (uint8_t *)malloc(pn) : NULL;
        if (pc) memcpy(pc, pend, pn);
        pthread_mutex_unlock(&lk);
        if (pc) {
            FILE *f = fopen(t, "wb");
            int ok = f && fwrite(pc, 1, pn, f) == pn;
            if (f) ok = fclose(f) == 0 && ok;
            free(pc);
            if (ok && rename(t, p) == 0) { free(b); return; }
            remove(t);
        }
    }
    free(b);
    remove(p);
}

void md_ra_state_loaded(const char *state)
{
    char p[1024];
    snprintf(p, sizeof p, "%s.ra", state);
    FILE *f = fopen(p, "rb");
    uint8_t *b = NULL;
    long n = 0;
    if (f) {
        if (fseek(f, 0, SEEK_END) == 0 && (n = ftell(f)) > 0 && n < (8L << 20) && fseek(f, 0, SEEK_SET) == 0 &&
            (b = (uint8_t *)malloc((size_t)n)) != NULL && fread(b, 1, (size_t)n, f) != (size_t)n) { free(b); b = NULL; }
        fclose(f);
    }
    int ok = md_ra_progress_load(b, b ? (size_t)n : 0);
    RA_LOG("state progress: %s (%ld bytes), %s", b ? "kept" : "none", b ? n : 0L, ok ? "put in" : "not used");
    free(b);
}

size_t md_ra_progress_size(void)
{
    pthread_mutex_lock(&lk);
    size_t n = cl && rc_client_is_game_loaded(cl) ? rc_client_progress_size(cl) : 0;
    pthread_mutex_unlock(&lk);
    return n;
}

int md_ra_progress_save(uint8_t *buf, size_t n)
{
    pthread_mutex_lock(&lk);
    int ok = cl && rc_client_is_game_loaded(cl) && rc_client_serialize_progress_sized(cl, buf, n) == RC_OK;
    pthread_mutex_unlock(&lk);
    return ok;
}

int md_ra_progress_load(const uint8_t *buf, size_t n)
{
    pthread_mutex_lock(&lk);
    int ok = 0;
    pend_clear();
    if (cl && rc_client_is_game_loaded(cl))
        ok = rc_client_deserialize_progress_sized(cl, buf, buf ? n : 0) == RC_OK;
    else if (buf && n && (pend = (uint8_t *)malloc(n)) != NULL) {   /* the set isn't here yet: put in when it comes */
        memcpy(pend, buf, n);
        pend_n = n;
        ok = 1;
    }
    pthread_mutex_unlock(&lk);
    return ok;
}

int md_ra_init(void)
{
    pthread_mutex_lock(&lk);
    if (!cl) {
        cl = rc_client_create(read_memory, server_call);
        if (cl) {
            rc_client_set_hardcore_enabled(cl, 0);
            rc_client_set_encore_mode_enabled(cl, 0);
            rc_client_set_unofficial_enabled(cl, 0);
            rc_client_set_spectator_mode_enabled(cl, 0);
            rc_client_set_event_handler(cl, event_handler);
            const char *v = getenv("MD_RA_VERBOSE");
            rc_client_enable_logging(cl, v && *v ? RC_CLIENT_LOG_LEVEL_VERBOSE : RC_CLIENT_LOG_LEVEL_WARN,
                                     log_message);
        }
    }
    int ok = cl != NULL;
    pthread_mutex_unlock(&lk);
    return ok;
}
