package com.jack.metroiddual;

import java.nio.ByteBuffer;

/** JNI entry points into libmetroiddual.so (libretro-fceumm + glue in native/nesjni.c). */
public final class Native {
    static { System.loadLibrary("metroiddual"); }
    private Native() {}
    /** 0.56 (Dual Playbook 15): a native crash writes a short report to path (native/crashlog.c). Before init. */
    public static native void crashInstall(String path);
    public static native int init(String sysDir, String saveDir);
    public static native int load(String romPath);
    public static native void unload();
    public static native void reset();
    public static native double fps();
    public static native double rate();
    public static native void setPalette(String name);
    public static native void setOverclock(boolean on);
    /** Runs one frame; returns (w << 16 | h) when a new picture was copied into dst. */
    public static native int runFrame(int pad, ByteBuffer dst);
    public static native int audio(short[] out);
    public static native int peek(int addr);
    public static native void poke(int addr, int value);
    /** "6876:16,4F:2" -> hex string of the bytes, in order. */
    public static native String mem(String spec);
    /** PPU $0000-$3FFF into a 16 KB array. */
    public static native void ppu(byte[] out);
    /** RAM 0x800 | nametables 0x1000 | palette 0x20 | CHR 0x2000 (0x3820 bytes) for the 3D view. */
    public static native void snapshot(byte[] out);
    /** States; RetroAchievements' counts (0.50) go beside each as "<path>.ra" and come back with it (native/ra.c). */
    public static native int stateSave(String path);
    /** A load clears REWIND's history. */
    public static native int stateLoad(String path);
    /** REWIND (0.57, native/rewind.c): on/off (off frees it), budget MB, a state every n frames. */
    public static native void rewindSet(boolean on, int mb, int every);
    public static native void rewindEvery(int every);
    /** One step back, drawn by the next runFrame: 1 back, 0 at the oldest kept, -1 nothing kept. */
    public static native int rewindStep();
    /** states, history KB, a state's bytes, the last take's us, the mean, a step's mean bytes, budget MB, on, last step, every. */
    public static native void rewindInfo(int[] out10);

    // RetroAchievements, softcore only (0.50; native/ra.c, rajni.c; Ra.java drives them)
    public static native boolean raInit();
    /** user and secret in UTF-8; secret: the password once, or the token RA gave (token = true). */
    public static native void raLogin(byte[] user, byte[] secret, boolean token);
    public static native void raLogout();
    /** Hashes the ROM and asks for its set: off the UI thread (it reads the file). */
    public static native void raLoad(String romPath);
    public static native void raUnload();
    public static native void raReset();
    /** While no frames run (the menu, paused): rc_client's pings and retries. */
    public static native void raIdle();
    /** The next request rc_client wants sent, waiting up to waitMs: { id, url, post or null, content type or null }. */
    public static native String[] raNext(int waitMs);
    /** Its answer: the HTTP status (or -2: nothing came back) and the body. */
    public static native void raReply(int id, int status, byte[] body);
    /** The next event (type, id, points, title, description, frame, badge; 0x1F between), UTF-8, or null. */
    public static native byte[] raPoll();
    /** user, token, softcore points (0x1F between); empty when not logged in. */
    public static native byte[] raUser();
    /** game id, title, unlocked, total, hash (0x1F between); empty when no set is loaded. */
    public static native byte[] raGame();
    /** The ACHIEVEMENTS page's list (ra.h md_ra_list), empty when no set is loaded. */
    public static native byte[] raList();
    public static native String raUserAgent();
}
