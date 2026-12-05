package com.jack.metroiddual;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/** RetroAchievements, softcore only (Metroid Dual 0.50; the user: "add softcore RA support following the playbook",
 *  Dual Playbook 13). Wario Land 2 Dual 0.15's Ra.java (Secret of Mana Dual 0.34's, Portrait of Ruin Dual 0.29's), but
 *  for the words: the Dual draws its cards and menus in Metroid's own letters (the ROM's font: letters and digits, ? and
 *  -, plus the menus' drawn : / . ! % + > < ' , ( )), so RetroAchievements' text is made plain for them (plain()). RA's
 *  badges and the game's icon are fetched and kept as Portrait of Ruin Dual 0.29 does, for the cards and the
 *  ACHIEVEMENTS page.
 *  native/ra.c owns rcheevos' rc_client; this drives it: the network (each request rc_client makes, sent over HTTPS
 *  by a worker thread and answered), the login (a password typed by the player passes through once; only the token
 *  RetroAchievements gives back is kept), the set at each game, and the events as messages over the game.
 *  Plain Java apart from the Core, Store and Ui it's given, so tests/ra/jvm runs it on the PC's JVM over rajni.c.
 *  Everything but the network runs on the UI thread. */
final class Ra {
    /** The native side (Native.ra*), or a stand-in in the tests. */
    interface Core {
        boolean init();
        void login(byte[] user, byte[] secret, boolean token);
        void logout();
        void load(String romPath);
        void unload();
        void reset();
        void idle();
        String[] next(int waitMs);
        void reply(int id, int status, byte[] body);
        byte[] poll();
        byte[] user();
        byte[] game();
        /** The set's achievements (Native.raList), empty if none. */
        byte[] list();
        String agentClause();
    }
    /** The app's preferences: "raOn", "raUser", "raToken" (null removes). */
    interface Store {
        boolean flag(String k);
        void flag(String k, boolean v);
        String str(String k);
        void str(String k, String v);
    }
    /** Messages: a card over the game (only seen in play), a line on the menu, the menu drawn again. image (0.34): a
     *  kept picture's path (an RA badge or the game's icon) drawn at the card's left, or null. */
    interface Ui {
        void card(String head, String title, String desc, String image);
        void say(String msg);
        void refresh();
    }

    static final Charset UTF8 = Charset.forName("UTF-8");
    static final int TIMEOUT_MS = 15000;
    // rc_error.h
    static final int RC_INVALID_STATE = -25, RC_LOGIN_REQUIRED = -28, RC_NO_GAME_LOADED = -29, RC_ACCESS_DENIED = -33,
            RC_INVALID_CREDENTIALS = -34, RC_EXPIRED_TOKEN = -35;
    // rc_client.h events, and ra.h's own
    static final int EV_TRIGGERED = 1, EV_GAME_COMPLETED = 15, EV_SERVER_ERROR = 16, EV_DISCONNECTED = 17,
            EV_RECONNECTED = 18, EV_SUBSET_COMPLETED = 19, EV_LOGIN = 100, EV_LOAD = 101;

    static final int USER_NONE = 0, USER_LOGGING_IN = 1, USER_IN = 2, USER_FAILED = 3;
    static final int GAME_NONE = 0, GAME_LOADING = 1, GAME_IN = 2, GAME_NO_SET = 3, GAME_FAILED = 4;

    final Core core;
    final Store store;
    final Ui ui;
    final String agent;
    int user = USER_NONE, game = GAME_NONE;
    /** The last login's or load's error, as rc_client put it. */
    String userErr = "", gameErr = "";
    boolean byPassword;
    /** The ROM the set is loaded (or loading, or found to have none) for; the ROM in play while a game runs. */
    String gameRom = "", playRom = "", playPath = "";
    /** Said when a ROM has no set (Portrait of Ruin's USA ROM; Metroid (USA) has its set, RA game 1487, so none here). */
    String noSetHint = "";
    boolean playing;
    private Thread net;
    private ExecutorService pool;
    /** The User-Agent the requests go with, once the network has started (the pictures' too). */
    private volatile String ua;

    /** agent: "MetroidDual/<version> (Android <release>)"; rcheevos' own clause is added. */
    Ra(Core core, Store store, Ui ui, String agent) {
        this.core = core;
        this.store = store;
        this.ui = ui;
        this.agent = agent;
    }

    // ------------------------------------------------------------------ the player's side

    /** At the app's start: the client (no network), and the saved token's login if RetroAchievements is on. */
    void start() {
        core.init();
        if (on() && token() != null) loginToken();
    }

    boolean on() { return store.flag("raOn"); }
    String token() { return store.str("raToken"); }
    String savedName() { String u = store.str("raUser"); return u == null ? "" : u; }

    /** SETTINGS > RETROACHIEVEMENTS ON / OFF. Off: the set is put away (nothing more is looked at or sent). */
    void setOn(boolean v) {
        store.flag("raOn", v);
        if (v) {
            if (token() != null && (user == USER_NONE || user == USER_FAILED)) loginToken();
            if (playing) ensure(false);
        } else {
            core.unload();
            game = GAME_NONE;
            gameRom = "";
        }
        ui.refresh();
    }

    /** LOG IN: the name and password the player typed. The password goes to rc_client once (which sends it to
     *  RetroAchievements.org) and the arrays are wiped; only the token that comes back is kept. */
    void login(String name, char[] password) {
        if (user == USER_LOGGING_IN) return;
        byte[] u = name.trim().getBytes(UTF8), p = utf8(password);
        java.util.Arrays.fill(password, '\0');
        if (u.length == 0 || p.length == 0) { java.util.Arrays.fill(p, (byte) 0); return; }
        startNet();
        user = USER_LOGGING_IN;
        userErr = "";
        byPassword = true;
        core.login(u, p, false);
        java.util.Arrays.fill(p, (byte) 0);
        ui.say("LOGGING IN...");
    }

    /** LOG OUT: the token forgotten, the set put away. */
    void logout() {
        core.logout();
        store.str("raToken", null);
        store.str("raUser", null);
        user = USER_NONE;
        userErr = "";
        game = GAME_NONE;
        gameRom = "";
        ui.say("LOGGED OUT");
    }

    private void loginToken() {
        if (user == USER_LOGGING_IN) return;
        String t = token(), u = savedName();
        if (t == null || u.isEmpty()) return;
        startNet();
        user = USER_LOGGING_IN;
        userErr = "";
        byPassword = false;
        core.login(u.getBytes(UTF8), t.getBytes(UTF8), true);
    }

    // ------------------------------------------------------------------ the game's side

    /** A game starts (fresh: no state to load; a state's own progress comes back as it loads). romKey names the ROM in
     *  play (its file), so a set isn't asked for again for the same ROM. */
    void gameStart(String romPath, String romKey, boolean fresh, String hint) {
        playing = true;
        playPath = romPath;
        playRom = romKey;
        noSetHint = hint == null ? "" : hint;
        if (!on()) return;
        if (fresh && game == GAME_IN && gameRom.equals(romKey)) core.reset();
        ensure(true);
    }

    /** The game goes on after the menu: a set that couldn't be fetched (offline) is asked for again. */
    void resumed() { if (playing && on() && game == GAME_FAILED) ensure(false); }

    void gameOver() { playing = false; }

    /** Logged in (or logging in) with the set for the ROM in play asked for. */
    private void ensure(boolean starting) {
        if (user == USER_NONE || user == USER_FAILED) {
            if (token() == null) {
                if (starting) ui.card("RETROACHIEVEMENTS", "Not logged in",
                        "Log in under SETTINGS, RETROACHIEVEMENTS to earn achievements.", null);
                return;
            }
            loginToken();
        }
        if (game == GAME_LOADING) return;   // rc_client takes one load at a time; the next start checks again
        if (gameRom.equals(playRom) && (game == GAME_IN || game == GAME_NO_SET)) return;
        if (game != GAME_NONE) core.unload();
        game = GAME_LOADING;
        gameErr = "";
        gameRom = playRom;
        final String path = playPath;
        startNet();
        pool.execute(new Runnable() { public void run() { core.load(path); } });   // hashing reads the ROM
    }

    // ------------------------------------------------------------------ the loop

    /** Each tick while not in play (the menu, paused, no game): rc_client's pings and retries. */
    void idle() { if (user != USER_NONE) core.idle(); }

    /** The events waiting, as messages (UI thread, a few times a second); the menu drawn again as RA's pictures
     *  arrive (0.34). */
    void pump() {
        if (imgNew.get() && (imgBusy.isEmpty() || nowMs() - imgShown >= 1000)) {   // not once a picture
            imgNew.set(false);
            imgShown = nowMs();
            ui.refresh();
        }
        for (int i = 0; i < 16; i++) {
            byte[] b = core.poll();
            if (b == null) return;
            String[] f = new String(b, UTF8).split("\u001f", -1);
            if (f.length < 5) continue;
            try { event(Integer.parseInt(f[0]), Long.parseLong(f[1]), Integer.parseInt(f[2]), f[3], f[4], f.length > 6 ? f[6] : ""); }
            catch (NumberFormatException ignored) {}
        }
    }

    /** badge (0.34): the achievement's badge name; for EV_LOAD the game's icon name. */
    void event(int type, long id, int points, String title, String desc, String badge) {
        switch (type) {
        case EV_TRIGGERED:
            ui.card("ACHIEVEMENT UNLOCKED: " + points + (points == 1 ? " POINT" : " POINTS"), title, desc,
                    imagePath(BADGE, badge));
            ui.refresh();
            break;
        case EV_GAME_COMPLETED:
            ui.card("RETROACHIEVEMENTS", "Set complete", "Every achievement in the set is unlocked.", imagePath(ICON, gameIcon));
            break;
        case EV_SUBSET_COMPLETED:   // a bonus set, should RA have one for the ROM; the game's icon (the bonus set's own isn't fetched)
            ui.card("RETROACHIEVEMENTS", "Bonus set complete", "Every achievement in a bonus set is unlocked.", imagePath(ICON, gameIcon));
            break;
        case EV_DISCONNECTED:
            ui.card("RETROACHIEVEMENTS", "Offline", "Unlocks are kept and sent when the connection is back.", null);
            break;
        case EV_RECONNECTED:
            ui.card("RETROACHIEVEMENTS", "Back online", "The unlocks waiting have been sent.", null);
            break;
        case EV_SERVER_ERROR:
            ui.card("RETROACHIEVEMENTS", "Server error", (title.isEmpty() ? "" : title + ": ") + desc, null);
            break;
        case EV_LOGIN: loginDone((int) -id, title); break;
        case EV_LOAD: loadDone((int) -id, title, desc, badge); break;
        default: break;   // challenge and progress indicators: not shown
        }
    }

    private void loginDone(int rc, String nameOrErr) {
        if (rc == RC_INVALID_STATE) return;   // a second login while one was under way: that one answers
        if (rc == 0) {
            user = USER_IN;
            String[] u = new String(core.user(), UTF8).split("\u001f", -1);
            if (u.length >= 2 && !u[0].isEmpty() && !u[1].isEmpty()) {
                store.str("raUser", u[0]);
                store.str("raToken", u[1]);   // the token, never the password
            }
            if (byPassword) ui.say("LOGGED IN AS " + nameOrErr.toUpperCase(java.util.Locale.ROOT));
            byPassword = false;
            if (playing && on()) ensure(false);
        } else {
            user = USER_FAILED;
            userErr = nameOrErr;
            boolean refused = rc == RC_INVALID_CREDENTIALS || rc == RC_EXPIRED_TOKEN || rc == RC_ACCESS_DENIED;
            if (refused && !byPassword) {   // the token is no good any more: log in again
                store.str("raToken", null);
                user = USER_NONE;
            }
            String e = nameOrErr.toUpperCase(java.util.Locale.ROOT);
            String m = byPassword ? "LOGIN FAILED: " + e
                    : !refused ? "COULD NOT LOG IN: " + e
                    : e.contains("LOG IN AGAIN") ? e : "LOG IN AGAIN: " + e;   // RA's own words may say it
            ui.say(m);
            if (playing && on()) ui.card("RETROACHIEVEMENTS", refused ? "Not logged in" : "Could not log in", nameOrErr, null);
            byPassword = false;
            if (game == GAME_LOADING) { game = GAME_FAILED; gameErr = nameOrErr; }
        }
        ui.refresh();
    }

    private void loadDone(int rc, String titleOrErr, String desc, String icon) {
        if (rc == 0) {
            game = GAME_IN;
            gameIcon = icon;
            String[] g = desc.split("/");
            ui.card("RETROACHIEVEMENTS: SOFTCORE", titleOrErr,
                    g.length == 2 ? g[0] + " of " + g[1] + " achievements unlocked." : "", imagePath(ICON, icon));
            fetchImages(achievements(), true);   // 0.34: RA's pictures for the set, the first time it loads
        } else if (rc == RC_NO_GAME_LOADED) {
            game = GAME_NO_SET;
            gameErr = titleOrErr;
            ui.card("RETROACHIEVEMENTS", "No achievements for this ROM",
                    noSetHint.isEmpty() ? "RetroAchievements has no set for it." : noSetHint, null);
        } else if (rc == RC_LOGIN_REQUIRED) {
            game = GAME_FAILED;   // the login's own message says why; asked again once logged in
            gameErr = titleOrErr;
        } else {
            game = GAME_FAILED;
            gameErr = titleOrErr;
            ui.card("RETROACHIEVEMENTS", "Could not load the achievements",
                    titleOrErr + ". Tried again when you come back from the menu.", null);
        }
        ui.refresh();
    }

    // ------------------------------------------------------------------ the menu's view

    /** [name, softcore points] while logged in, else null. */
    String[] userInfo() {
        if (user != USER_IN) return null;
        String[] u = new String(core.user(), UTF8).split("\u001f", -1);
        return u.length >= 3 && !u[0].isEmpty() ? new String[] { u[0], u[2] } : null;
    }

    /** [title, unlocked, total] while a set is loaded, else null. */
    String[] gameInfo() {
        if (game != GAME_IN) return null;
        String[] g = new String(core.game(), UTF8).split("\u001f", -1);
        return g.length >= 4 && !g[0].isEmpty() ? new String[] { g[1], g[2], g[3] } : null;
    }

    /** One achievement on the ACHIEVEMENTS page. bucket: rc_client's group (B_*); progress "12/600" for a counted
     *  one; time: Unix seconds unlocked, 0 = locked; type: T_*; rarity: % of RA's players who have it. */
    static final class Ach {
        int bucket, points, type;
        long id, time;
        String title = "", desc = "", progress = "", badge = "";
        float percent, rarity;
    }
    /** The loaded set for the ACHIEVEMENTS page: its title, counts and every achievement in rc_client's order;
     *  icon: the game's picture's name on RA (0.34). */
    static final class AchSet {
        String title = "", icon = "";
        int unlocked, total, points, pointsTotal, unsupported;
        final java.util.List<Ach> list = new java.util.ArrayList<Ach>();
    }
    // rc_client.h RC_CLIENT_ACHIEVEMENT_BUCKET_* and _TYPE_*
    static final int B_LOCKED = 1, B_UNLOCKED = 2, B_UNSUPPORTED = 3, B_UNOFFICIAL = 4, B_RECENT = 5, B_CHALLENGE = 6,
            B_ALMOST = 7, B_UNSYNCED = 8;
    static final int T_STANDARD = 0, T_MISSABLE = 1, T_PROGRESSION = 2, T_WIN = 3;

    /** The ACHIEVEMENTS page's list (Portrait of Ruin's user: "We need a way to check the whole list of achivements on
     *  device as well"), or null while no set is loaded. */
    AchSet achievements() {
        if (game != GAME_IN) return null;
        byte[] b = core.list();
        if (b == null || b.length == 0) return null;
        String[] recs = new String(b, UTF8).split("\u001e", -1);
        String[] h = recs[0].split("\u001f", -1);
        if (h.length < 6) return null;
        AchSet s = new AchSet();
        s.title = h[0];
        s.unlocked = (int) num(h[1]);
        s.total = (int) num(h[2]);
        s.points = (int) num(h[3]);
        s.pointsTotal = (int) num(h[4]);
        s.unsupported = (int) num(h[5]);
        s.icon = h.length > 6 ? h[6] : "";
        for (int i = 1; i < recs.length; i++) {
            String[] f = recs[i].split("\u001f", -1);
            if (f.length < 10) continue;
            Ach a = new Ach();
            a.bucket = (int) num(f[0]);
            a.id = num(f[1]);
            a.points = (int) num(f[2]);
            a.title = f[3];
            a.desc = f[4];
            a.progress = f[5];
            a.percent = dec(f[6]);
            a.time = num(f[7]);
            a.type = (int) num(f[8]);
            a.rarity = dec(f[9]);
            a.badge = f.length > 10 ? f[10] : "";
            s.list.add(a);
        }
        return s;
    }

    /** achievements() as the menu page takes it: {"title", "icon", "unlocked", "total", "points", "pointsTotal",
     *  "unsupported", "list": [{"b", "id", "pts", "title", "desc", "prog", "pct", "time", "type", "rarity",
     *  "badge"}]}, or null. The text in the game's letters (plain()). icon / badge (0.34): the kept picture as a
     *  file:// URL, "" until it has been fetched (any still missing are asked for again here, a minute after a failed
     *  try). Plain Java (no org.json), so the PC test checks the very string the menu gets. */
    String achievementsJson() {
        AchSet s = achievements();
        if (s == null) return "null";
        fetchImages(s, false);
        StringBuilder j = new StringBuilder(256 + s.list.size() * 260);
        j.append("{\"title\":").append(quote(plain(s.title))).append(",\"icon\":").append(quote(imageUrl(ICON, s.icon)))
                .append(",\"unlocked\":").append(s.unlocked)
                .append(",\"total\":").append(s.total).append(",\"points\":").append(s.points)
                .append(",\"pointsTotal\":").append(s.pointsTotal).append(",\"unsupported\":").append(s.unsupported)
                .append(",\"list\":[");
        for (int i = 0; i < s.list.size(); i++) {
            Ach a = s.list.get(i);
            if (i > 0) j.append(',');
            j.append("{\"b\":").append(a.bucket).append(",\"id\":").append(a.id).append(",\"pts\":").append(a.points)
                    .append(",\"title\":").append(quote(plain(a.title))).append(",\"desc\":").append(quote(plain(a.desc)))
                    .append(",\"prog\":").append(quote(a.progress))
                    .append(",\"pct\":").append(String.format(java.util.Locale.ROOT, "%.1f", a.percent))
                    .append(",\"time\":").append(a.time).append(",\"type\":").append(a.type)
                    .append(",\"rarity\":").append(String.format(java.util.Locale.ROOT, "%.2f", a.rarity))
                    .append(",\"badge\":").append(quote(imageUrl(BADGE, a.badge))).append('}');
        }
        return j.append("]}").toString();
    }

    // ------------------------------------------------------------------ RA's pictures (0.34, Portrait of Ruin Dual 0.29's)

    /** The user: "Needs to match PoR RA implmemnetation, with the Icons from RA". When a set loads with
     *  RetroAchievements on, each achievement's badge and the game's icon are fetched once from RA's media host
     *  (/Badge/<name>.png, /Images/<name>.png) and kept in the app's own storage; the ACHIEVEMENTS page and the cards
     *  show them from there. Only RA's host is asked (the URL is built here from the name, never taken from the
     *  server's answer), only plain names are taken, and only a PNG under IMAGE_MAX is kept. Nothing of the game's
     *  is bundled: the pictures are RA's, fetched on the player's device. */
    static final String IMAGE_BASE = "https://media.retroachievements.org/";
    static final int IMAGE_MAX = 1 << 20;
    /** How long after a failed fetch a picture is asked for again (except at a set's load, which always asks). */
    static long imageRetryMs = 60000;
    static final int BADGE = 0, ICON = 1;
    private static final String[] IMG_DIR = { "Badge/", "Images/" }, IMG_PREFIX = { "b_", "g_" };
    private java.io.File imgDir;
    private String imgBase = IMAGE_BASE;
    private ExecutorService imgPool;
    private final java.util.Set<String> imgBusy = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
    private final java.util.Map<String, Long> imgFailed =
            java.util.Collections.synchronizedMap(new java.util.HashMap<String, Long>());
    private final java.util.concurrent.atomic.AtomicBoolean imgNew = new java.util.concurrent.atomic.AtomicBoolean();
    private long imgShown;
    /** The loaded game's icon name (EV_LOAD). */
    String gameIcon = "";

    /** Where the pictures are kept and the host they come from (the tests' server; else IMAGE_BASE). null dir: no
     *  pictures at all. */
    void images(java.io.File dir, String base) {
        imgDir = dir;
        imgBase = base.endsWith("/") ? base : base + "/";
    }

    /** RA's badge and icon names are digits ("12345", "012345"); anything else isn't fetched or looked for. */
    static boolean plainName(String n) {
        if (n == null || n.isEmpty() || n.length() > 32) return false;
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (!(c >= '0' && c <= '9' || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '_' || c == '-')) return false;
        }
        return true;
    }

    private java.io.File imageFile(int kind, String name) {
        return imgDir == null || !plainName(name) ? null : new java.io.File(imgDir, IMG_PREFIX[kind] + name + ".png");
    }

    /** The kept picture's path, or null if it isn't here (yet). */
    String imagePath(int kind, String name) {
        java.io.File f = imageFile(kind, name);
        return f != null && f.isFile() ? f.getAbsolutePath() : null;
    }

    /** The kept picture as the menu page's file:// URL, or "". */
    String imageUrl(int kind, String name) {
        String p = imagePath(kind, name);
        return p == null ? "" : "file://" + p.replace("%", "%25").replace(" ", "%20").replace("#", "%23");
    }

    /** Asks for the set's pictures not kept yet: at a load (atLoad: even one that failed a moment ago), or when the
     *  page reads the list. Two at a time on their own threads; a failed one is simply asked for again later. */
    void fetchImages(AchSet s, boolean atLoad) {
        if (s == null || imgDir == null) return;
        if (!imgDir.isDirectory() && !imgDir.mkdirs()) return;
        java.util.List<Object[]> want = new java.util.ArrayList<Object[]>();
        want.add(new Object[] { ICON, s.icon });
        for (Ach a : s.list) want.add(new Object[] { BADGE, a.badge });
        long now = nowMs();
        for (Object[] w : want) {
            int kind = (Integer) w[0];
            String name = (String) w[1];
            final java.io.File f = imageFile(kind, name);
            if (f == null || f.isFile()) continue;
            if (!atLoad) {
                Long t = imgFailed.get(f.getName());
                if (t != null && now - t < imageRetryMs) continue;
            }
            if (!imgBusy.add(f.getName())) continue;   // already on its way
            final String url = imgBase + IMG_DIR[kind] + name + ".png";
            synchronized (this) {
                if (imgPool == null) imgPool = Executors.newFixedThreadPool(2, new ThreadFactory() {
                    public Thread newThread(Runnable r) { Thread t = new Thread(r, "ra-img"); t.setDaemon(true); return t; }
                });
            }
            imgPool.execute(new Runnable() { public void run() { fetchImage(url, f); } });
        }
    }

    private void fetchImage(String url, java.io.File f) {
        boolean ok = false;
        java.io.File tmp = new java.io.File(f.getPath() + ".tmp");
        try {
            int[] st = new int[1];
            String u = ua;
            byte[] b = send(url, null, null, u != null ? u : agent, st);
            if (st[0] == 200 && b != null && b.length <= IMAGE_MAX && png(b)) {
                java.io.FileOutputStream o = new java.io.FileOutputStream(tmp);
                try { o.write(b); } finally { o.close(); }
                ok = tmp.renameTo(f);
            }
        } catch (Exception ignored) {
        } finally {
            if (!ok) tmp.delete();
            if (ok) imgFailed.remove(f.getName()); else imgFailed.put(f.getName(), nowMs());
            imgBusy.remove(f.getName());
            if (ok) imgNew.set(true);
        }
    }

    /** A PNG's signature. */
    static boolean png(byte[] b) {
        byte[] sig = { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n' };
        if (b.length < 33) return false;   // the signature and an IHDR at least
        for (int i = 0; i < sig.length; i++) if (b[i] != sig[i]) return false;
        return true;
    }

    /** Pictures being fetched now (the tests wait on it). */
    int imagesBusy() { return imgBusy.size(); }

    static long nowMs() { return System.nanoTime() / 1000000L; }

    /** A whole number from ra.c, 0 if it isn't one. */
    static long num(String s) {
        try { return Long.parseLong(s.trim()); } catch (NumberFormatException e) { return 0; }
    }

    /** A decimal from ra.c (printf's, so a locale's comma is possible), 0 if it isn't one or isn't finite. */
    static float dec(String s) {
        try {
            float f = Float.parseFloat(s.trim().replace(',', '.'));
            return Float.isNaN(f) || Float.isInfinite(f) ? 0 : f;
        } catch (NumberFormatException e) { return 0; }
    }

    /** A JSON string. */
    static String quote(String s) {
        StringBuilder q = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') q.append('\\').append(c);
            else if (c < 0x20 || c == 0x2028 || c == 0x2029) q.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
            else q.append(c);
        }
        return q.append('"').toString();
    }

    /** RetroAchievements' text in Metroid's letters (the Dual's cards and menus: RomGfx and nesgfx.js draw the ROM's
     *  font, letters, digits, ? and -, plus : / . ! % + > < ' , ( ) drawn by the app; both draw it in capitals): accents
     *  taken off, quotes, dashes and brackets put as the font has them, & as AND, # as NO., anything else it hasn't left
     *  out; spaces made single. The menus' # draws nothing and ^ v are their arrows, so none of those comes through
     *  (a lower-case v is drawn as a capital). */
    static String plain(String s) {
        if (s == null) return "";
        String t = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD);
        StringBuilder o = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.getType(c) == Character.NON_SPACING_MARK) continue;
            if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || ".,/':-%!?+()<> ".indexOf(c) >= 0) { o.append(c); continue; }
            switch (c) {
            case '[': case '{': o.append('('); break;
            case ']': case '}': o.append(')'); break;
            case '|': o.append('/'); break;
            case '~': case '=': o.append('-'); break;
            case '&': o.append(" and "); break;
            case '#': o.append("no."); break;
            case '@': o.append(" at "); break;
            case '\u00d7': o.append('x'); break;
            case '"': case '\u2018': case '\u2019': case '`': case '\u00b4': case '\u201c': case '\u201d': o.append('\''); break;
            case '\u2013': case '\u2014': case '\u2212': case '_': o.append('-'); break;
            case ';': o.append(','); break;
            case '\u2026': o.append("..."); break;
            case '\u00df': o.append("ss"); break;
            case '\u00e6': o.append("ae"); break;
            case '\u00c6': o.append("AE"); break;
            case '\u00f8': o.append('o'); break;
            case '\u00d8': o.append('O'); break;
            case '\t': case '\n': case '\r': case '\u00a0': o.append(' '); break;
            default: break;   // * $ ^ \\ and the rest: not in the font
            }
        }
        return o.toString().replaceAll(" +", " ").replace(" ,", ",").replace(" .", ".").trim();
    }

    // ------------------------------------------------------------------ the network

    /** One thread takes the requests; up to three are sent at once (an award needn't wait behind a slow ping). */
    void startNet() {
        if (net != null) return;
        ThreadFactory daemon = new ThreadFactory() { public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "ra-http");
            t.setDaemon(true);
            return t;
        } };
        pool = Executors.newFixedThreadPool(3, daemon);
        final String ua = agent + " " + core.agentClause();
        this.ua = ua;
        net = new Thread(new Runnable() { public void run() {
            for (;;) {
                final String[] r = core.next(1000);
                if (r == null) continue;
                pool.execute(new Runnable() { public void run() {
                    int[] status = new int[1];
                    byte[] body = send(r[1], r[2], r[3], ua, status);
                    int id;
                    try { id = Integer.parseInt(r[0]); } catch (NumberFormatException e) { return; }
                    core.reply(id, status[0], body);
                } });
            }
        } }, "ra-net");
        net.setDaemon(true);
        net.start();
    }

    /** One request: POST when there's a body. status[0]: the HTTP status, or -2 when nothing came back (no network,
     *  a timeout), which rc_client retries where it should. Never logs the body (a login's has the password). */
    static byte[] send(String url, String post, String ctype, String ua, int[] status) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", ua);
            if (post != null) {
                byte[] p = post.getBytes(UTF8);
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", ctype != null ? ctype : "application/x-www-form-urlencoded");
                // not setFixedLengthStreamingMode: in streaming mode a 401 (RA's answer to an expired token) throws
                // HttpRetryException instead of giving its status and body (Portrait of Ruin's tests/ra/jvm found it)
                OutputStream o = c.getOutputStream();
                try { o.write(p); } finally { o.close(); }
            }
            int s = c.getResponseCode();
            InputStream in = s >= 400 ? c.getErrorStream() : c.getInputStream();
            byte[] body = new byte[0];
            if (in != null) {
                try {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    for (int n; (n = in.read(buf)) > 0; ) {
                        bo.write(buf, 0, n);
                        if (bo.size() > (8 << 20)) throw new java.io.IOException("too long");
                    }
                    body = bo.toByteArray();
                } finally { in.close(); }
            }
            status[0] = s;
            return body;
        } catch (Exception e) {
            status[0] = -2;
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    static byte[] utf8(char[] cs) {
        java.nio.ByteBuffer b = UTF8.encode(java.nio.CharBuffer.wrap(cs));
        byte[] out = new byte[b.remaining()];
        b.get(out);
        if (b.hasArray()) java.util.Arrays.fill(b.array(), (byte) 0);
        return out;
    }
}
