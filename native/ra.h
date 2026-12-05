/* Metroid Dual: RetroAchievements, softcore only (ra.c), from 0.50. rajni.c gives it to Java (Native.ra*);
 * tests/ra runs it on the PC against mock servers. Wario Land 2 Dual 0.15's ra.h (Dual Playbook 13) for the NES. */
#ifndef MD_RA_H
#define MD_RA_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* Our own events, past rc_client's (RC_CLIENT_EVENT_*, 1-19). */
#define MD_RA_EV_LOGIN 100   /* id: 0 or rc_client's error; title: the user's name or the error */
#define MD_RA_EV_LOAD  101   /* id: 0 or the error; points: game id; title: the game or the error;
                                description: "unlocked/total"; badge: the game's icon name */

typedef struct {
    unsigned id;
    const char *url;          /* valid until md_ra_reply(id, ...) */
    const char *post;         /* NULL for a GET */
    const char *content_type; /* NULL: application/x-www-form-urlencoded */
} md_ra_request_t;

int md_ra_init(void);                        /* the client, softcore. 1 = ready */
void md_ra_set_host(const char *host);       /* NULL or "": RetroAchievements.org (the tests' mock only) */
void md_ra_login(const char *user, const char *secret, int is_token);
void md_ra_logout(void);
void md_ra_load_game(const char *rom_path);  /* hashes the ROM (rcheevos' own NES hash: the MD5 past the iNES header), then its set */
void md_ra_unload_game(void);
void md_ra_live(int live);                   /* 1: a game is loaded (nes_load); 0 before nes_unload */
void md_ra_reset(void);                      /* the game reset, or a new game without a state: counts start again */
void md_ra_idle(void);                       /* while paused: pings and retries */

/* Once after every nes_run() of the app's frame loop, on the emulation thread (fast-forward frames too). */
void md_ra_frame(void);

/* Progress beside a save state: the host keeps these bytes with the state and gives them back when it loads it
 * (none: every achievement's progress starts again, as for a state from before RA). 0 size: nothing to keep. */
size_t md_ra_progress_size(void);
int md_ra_progress_save(uint8_t *buf, size_t n);         /* 1 = OK */
int md_ra_progress_load(const uint8_t *buf, size_t n);   /* buf NULL: none; 1 = OK */
/* nesjni.c's state files: "<state>.ra" beside each state (.tmp + rename; none: an old one removed). */
void md_ra_state_saved(const char *state_path);
void md_ra_state_loaded(const char *state_path);

/* The network: the host takes each request, does it, and answers it. */
int md_ra_next_request(md_ra_request_t *out, int wait_ms);   /* 1 = a request in out */
void md_ra_reply(unsigned id, int http_status, const char *body, size_t len);
int md_ra_pending(void);                     /* requests not yet answered */

/* Events for the host's messages: "type\x1fid\x1fpoints\x1ftitle\x1fdescription\x1fframe\x1fbadge". 0 = none
 * waiting. badge: the achievement's badge name on RA; for the set's load the game's icon name; else "". RA's own
 * "Warning: Unknown Emulator" entry gives no event. */
int md_ra_poll_event(char *out, size_t size);

size_t md_ra_user(char *out, size_t size);   /* "user\x1ftoken\x1fsoftcore score" or "" */
size_t md_ra_game(char *out, size_t size);   /* "game id\x1ftitle\x1funlocked\x1ftotal\x1fhash" or "" */
/* The ACHIEVEMENTS page: the set's whole list, grouped as rc_client groups it for a player. malloc'd, the caller
 * frees; NULL when no set is loaded. Records split by \x1e, fields by \x1f (control characters become spaces):
 *   the set:  "title\x1funlocked\x1ftotal\x1fpoints unlocked\x1fpoints in all\x1funsupported\x1ficon"
 *   then one per achievement, in the list's order:
 *             "bucket\x1fid\x1fpoints\x1ftitle\x1fdescription\x1fprogress\x1fpercent\x1funlock time\x1ftype\x1frarity\x1fbadge"
 *   bucket: RC_CLIENT_ACHIEVEMENT_BUCKET_*; progress: "12/600" for a counted one, else ""; percent: 0-100;
 *   unlock time: Unix seconds, 0 = locked; type: RC_CLIENT_ACHIEVEMENT_TYPE_* (1 missable, 2 progression, 3 win);
 *   rarity: the share of RA's players who have it (softcore), 0 if the server didn't say. RA's warning entry is left
 *   out of the list and every count. */
char *md_ra_list(size_t *len);
size_t md_ra_user_agent_clause(char *out, size_t size);   /* "rcheevos/12.3" */
void md_ra_frame_clock(int on);              /* tests: rc_client's clock counts frames (60 a second) */

#ifdef __cplusplus
}
#endif
#endif
