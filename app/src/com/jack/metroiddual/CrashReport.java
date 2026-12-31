package com.jack.metroiddual;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * What went wrong last run (0.56, Dual Playbook 15; Wario Land 2 Dual 0.17-0.18's file, the package renamed). Plain Java, no
 * Android classes, so tests/crash runs it on the PC; CrashCollect.java does the Android parts (device, displays, Android's own
 * record of how the app ended, the log) and saving.
 *
 * While the app runs it keeps a trail: one line per step that matters (START, the ROM loading, the sound starting, the first
 * picture, the menu, going to the background). A Java error on any thread writes java.txt; a native crash writes
 * native.txt (native/crashlog.c). At the next start the last run's trail and those files, with Android's record, become
 * one report when the run ended badly: a crash, or the app gone while it was on screen.
 */
final class CrashReport {
    static final String STATE = "[state] ";
    static final String FG = STATE + "foreground", BG = STATE + "background", CLOSED = STATE + "closed";

    static File dir, trail, lastTrail, javaFile, nativeFile;
    private static boolean begun;
    private static final SimpleDateFormat CLOCK = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    /** First thing at start. Once per process: the last run's trail becomes lastTrail, a new one starts. */
    static synchronized boolean begin(File crashDir, String firstLine) {
        if (begun) { step("the screen was made again (same run)"); return false; }
        begun = true;
        dir = crashDir; dir.mkdirs();
        trail = new File(dir, "trail.txt");
        lastTrail = new File(dir, "trail-last.txt");
        javaFile = new File(dir, "java.txt");
        nativeFile = new File(dir, "native.txt");
        lastTrail.delete();
        if (trail.exists()) trail.renameTo(lastTrail);
        step(firstLine);
        return true;
    }

    /** One line in this run's trail. Any thread; a few a second at most (not per frame). */
    static synchronized void step(String s) {
        if (trail == null) return;
        try {
            FileOutputStream o = new FileOutputStream(trail, true);
            o.write((CLOCK.format(new Date()) + " [" + Thread.currentThread().getName() + "] " + s + "\n").getBytes("UTF-8"));
            o.close();
        } catch (Exception ignored) {}
    }

    static void step(String s, Throwable t) { step(s + ": " + t); }

    /** Any thread's uncaught error: written to java.txt, then the usual handling (Android ends the app and records it). */
    static void installJavaHandler() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread th, Throwable e) {
                try {
                    StringWriter sw = new StringWriter();
                    PrintWriter pw = new PrintWriter(sw);
                    pw.println("thread " + th.getName());
                    pw.println("time " + System.currentTimeMillis());
                    e.printStackTrace(pw);
                    pw.flush();
                    FileOutputStream o = new FileOutputStream(javaFile);
                    o.write(sw.toString().getBytes("UTF-8"));
                    o.close();
                    step("UNCAUGHT " + e);
                } catch (Throwable ignored) {}
                if (prev != null) prev.uncaughtException(th, e);
                else System.exit(10);
            }
        });
    }

    // ------------------------------------------------------------------ the report

    /** What CrashCollect gathers. Strings may be null. */
    static final class Inputs {
        String version;                 // this run's
        long now;
        String lastTrail, javaCrash, nativeCrash;
        // Android's record of how the last run ended (Android 11+), or reason -1
        int exitReason = -1, exitStatus;
        long exitTime;
        String exitDescription, exitTrace, exitImportance, exitMemory;
        String device, settings, rom, log;
    }

    static final class Report {
        String text, fileName, headline;
        File saved;                     // the copy in the app's own folder
    }

    /** ApplicationExitInfo.REASON_*: ints, so older API levels compile and the PC test needs no Android. */
    static String reasonName(int r) {
        switch (r) {
            case 0: return "unknown";
            case 1: return "the app ended itself";
            case 2: return "stopped by a signal (killed)";
            case 3: return "the system ran low on memory";
            case 4: return "Java crash";
            case 5: return "native crash";
            case 6: return "not responding (ANR)";
            case 7: return "failed while starting";
            case 8: return "a permission changed";
            case 9: return "used too much of a resource";
            case 10: return "the user stopped it";
            case 11: return "the user stopped it (device setting)";
            case 12: return "something it depends on stopped";
            case 13: return "other (the system)";
            case 14: return "frozen";
            case 15: return "the app was disabled or changed";
            case 16: return "the app was updated";
        }
        return "reason " + r;
    }
    /** Ends that are always a fault. */
    static boolean faulty(int r) { return r == 4 || r == 5 || r == 6 || r == 7; }
    /** Ends that are never one: the user, the app itself, an update. */
    static boolean benign(int r) { return r == 1 || r == 8 || r == 10 || r == 11 || r == 15 || r == 16; }

    /** The last "[state]" line of a trail: FG, BG, CLOSED or null. */
    static String lastState(String trailText) {
        if (trailText == null) return null;
        String st = null;
        for (String l : trailText.split("\n")) {
            int i = l.indexOf(STATE);
            if (i >= 0) st = l.substring(i).trim();
        }
        return st;
    }

    /** Null when the last run ended well. */
    static Report build(Inputs in) {
        String state = lastState(in.lastTrail);
        boolean onScreen = FG.equals(state);
        boolean haveExit = in.exitReason >= 0;
        boolean bad = in.javaCrash != null || in.nativeCrash != null
                || (haveExit && faulty(in.exitReason))
                || (onScreen && !(haveExit && benign(in.exitReason)));
        if (!bad) return null;

        String what;
        if (in.nativeCrash != null) {
            String sig = field(in.nativeCrash, "signal ");            // "11 (SIGSEGV, a bad memory access)"
            int o = sig == null ? -1 : sig.indexOf('('), c = sig == null ? -1 : sig.lastIndexOf(')');
            what = "a crash in the app's native code (" + (o >= 0 && c > o ? sig.substring(o + 1, c) : sig) + ")";
        }
        else if (in.javaCrash != null) what = "a Java error: " + firstErrorLine(in.javaCrash);
        else if (haveExit && faulty(in.exitReason)) what = "Android says: " + reasonName(in.exitReason)
                + (in.exitDescription != null && !in.exitDescription.isEmpty() ? " (" + in.exitDescription + ")" : "");
        else if (haveExit) what = "the app stopped while on screen. Android says: " + reasonName(in.exitReason)
                + (in.exitDescription != null && !in.exitDescription.isEmpty() ? " (" + in.exitDescription + ")" : "");
        else what = "the app stopped while on screen, with no error caught";

        long when = in.exitTime > 0 ? in.exitTime : in.now;
        if (in.javaCrash != null) { long t = parseLong(field(in.javaCrash, "time ")); if (t > 0) when = t; }
        String doing = lastSteps(in.lastTrail, 1);
        String nativeDoing = in.nativeCrash != null ? field(in.nativeCrash, "doing ") : null;

        StringBuilder b = new StringBuilder(16384);
        String title = "Metroid Dual: what went wrong last time";
        b.append(title).append('\n').append(rep('=', title.length())).append("\n\n");
        b.append("The last run ended badly: ").append(what).append(".\n");
        b.append("When: ").append(date(when)).append(in.exitTime > 0 ? " (Android's record)" : in.javaCrash != null ? "" : " (found at the next start)").append('\n');
        if (doing != null) b.append("Last step: ").append(stripClock(doing)).append('\n');
        if (nativeDoing != null) b.append("Native code was: ").append(nativeDoing).append('\n');
        b.append("This report was written by version ").append(in.version).append(" at its next start, ").append(date(in.now)).append(".\n");
        if (in.lastTrail == null) b.append("(The run that ended was older than 0.56, so there is no trail of its steps.)\n");
        b.append("\nSend this whole file to the developer. It holds no passwords, account names or saves.\n");

        section(b, "The last steps", lastSteps(in.lastTrail, 25));
        section(b, "Java error", in.javaCrash);
        section(b, "Native crash (libmetroiddual.so offsets resolve with the build's unstripped library)", in.nativeCrash);
        if (haveExit) {
            StringBuilder e = new StringBuilder();
            e.append("reason: ").append(reasonName(in.exitReason)).append(" (").append(in.exitReason).append(")\n");
            if (in.exitDescription != null) e.append("description: ").append(in.exitDescription).append('\n');
            e.append("status: ").append(in.exitStatus).append('\n');
            e.append("time: ").append(date(in.exitTime)).append('\n');
            if (in.exitImportance != null) e.append("importance: ").append(in.exitImportance).append('\n');
            if (in.exitMemory != null) e.append("memory: ").append(in.exitMemory).append('\n');
            if (in.exitTrace != null) e.append("\n").append(in.exitTrace);
            section(b, "Android's record of how the app ended", e.toString());
        }
        section(b, "Device", in.device);
        section(b, "Settings", in.settings);
        section(b, "ROM", in.rom);
        section(b, "The whole trail of the last run", in.lastTrail);
        section(b, "The app's log from the last run", in.log);

        Report r = new Report();
        r.text = b.toString();
        r.fileName = "Metroid Dual crash " + new SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.US).format(new Date(when)) + ".txt";
        r.headline = what;
        return r;
    }

    // ------------------------------------------------------------------ helpers

    static String read(File f, int max) {
        if (f == null || !f.exists()) return null;
        try {
            FileInputStream in = new FileInputStream(f);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0 && o.size() < max) o.write(buf, 0, n);
            in.close();
            String s = o.toString("UTF-8");
            return s.isEmpty() ? null : s;
        } catch (Exception e) { return null; }
    }

    static void write(File f, String text) throws Exception {
        FileOutputStream o = new FileOutputStream(f);
        o.write(text.getBytes("UTF-8"));
        o.close();
    }

    /** Keeps the newest n files in d. */
    static void prune(File d, int n) {
        File[] fs = d.listFiles();
        if (fs == null || fs.length <= n) return;
        java.util.Arrays.sort(fs, new java.util.Comparator<File>() {
            public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
        });
        for (int i = n; i < fs.length; i++) fs[i].delete();
    }

    /** Runs of printable characters (4 or more) from bytes: the readable parts of Android's tombstone record. */
    static String printable(byte[] data, int maxLines) {
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        String last = null;
        for (int i = 0; i <= data.length && out.size() < maxLines; i++) {
            int c = i < data.length ? data[i] & 255 : 0;
            if (c >= 32 && c < 127) { cur.append((char) c); continue; }
            if (cur.length() >= 4) { String s = cur.toString(); if (!s.equals(last)) out.add(s); last = s; }
            cur.setLength(0);
        }
        StringBuilder b = new StringBuilder();
        for (String s : out) b.append(s).append('\n');
        return b.toString();
    }

    static String field(String text, String key) {
        for (String l : text.split("\n")) if (l.startsWith(key)) return l.substring(key.length()).trim();
        return null;
    }

    static String firstErrorLine(String java) {
        for (String l : java.split("\n")) if (!l.startsWith("thread ") && !l.startsWith("time ") && !l.trim().isEmpty()) return l.trim();
        return "?";
    }

    /** The last n lines of a trail. */
    static String lastSteps(String trailText, int n) {
        if (trailText == null) return null;
        String[] ls = trailText.split("\n");
        StringBuilder b = new StringBuilder();
        for (int i = Math.max(0, ls.length - n); i < ls.length; i++) b.append(ls[i]).append('\n');
        return n == 1 ? b.toString().trim() : b.toString();
    }

    static String stripClock(String line) {
        int i = line.indexOf("] ");
        return i >= 0 ? line.substring(i + 2) : line;
    }

    static long parseLong(String s) { try { return s == null ? 0 : Long.parseLong(s.trim()); } catch (Exception e) { return 0; } }
    static String date(long ms) { return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(ms)); }
    static String rep(char c, int n) { StringBuilder b = new StringBuilder(); for (int i = 0; i < n; i++) b.append(c); return b.toString(); }

    private static void section(StringBuilder b, String head, String body) {
        if (body == null || body.trim().isEmpty()) return;
        b.append("\n--- ").append(head).append(" ---\n").append(body);
        if (!body.endsWith("\n")) b.append('\n');
    }
}
