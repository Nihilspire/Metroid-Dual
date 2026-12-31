package com.jack.metroiddual;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Display;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;

/** The Android half of CrashReport (0.56, Dual Playbook 15; Wario Land 2 Dual 0.17's): Android's record of how the last run
 *  ended, the device, the settings, the ROM, the app's own log lines, and the report saved in the app's folder. Off the UI
 *  thread, once per start. */
final class CrashCollect {
    /** The settings worth knowing about a crash. Never the RetroAchievements name or token, nor anything the player typed. */
    static final String[] SETTINGS = { "layout", "split", "swap", "gap", "side", "useExternal", "aspect", "bezels", "integer",
            "palette", "stats", "touch", "padOpacity", "swapOk", "skipLauncher", "audio", "music", "overclock", "dev3d", "cam3d",
            "depth3d", "back3d", "cave3d", "light3d", "border3d", "wide3d", "raOn", "devUnlock", "codeEnergy", "codeMissiles",
            "rewind", "linkOn", "smooth" };

    static CrashReport.Report run(Activity a, SharedPreferences prefs, File romFile) {
        CrashReport.Inputs in = new CrashReport.Inputs();
        in.version = MainActivity.VERSION;
        in.now = System.currentTimeMillis();
        in.lastTrail = CrashReport.read(CrashReport.lastTrail, 512 * 1024);
        in.javaCrash = CrashReport.read(CrashReport.javaFile, 256 * 1024);
        in.nativeCrash = CrashReport.read(CrashReport.nativeFile, 256 * 1024);
        if (Build.VERSION.SDK_INT >= 30) {
            try { exitInfo(a, prefs, in); } catch (Throwable t) { CrashReport.step("Android's exit record unreadable", t); }
        }
        if (CrashReport.build(in) == null) { clear(); return null; }      // ended well: nothing more to gather

        try { in.device = device(a); } catch (Throwable t) { in.device = "(unreadable: " + t + ")\n"; }
        try { in.settings = settings(prefs); } catch (Throwable t) { in.settings = "(unreadable: " + t + ")\n"; }
        try { in.rom = rom(prefs, romFile); } catch (Throwable t) { in.rom = "(unreadable: " + t + ")\n"; }
        try { in.log = log(prevPid(in.lastTrail)); } catch (Throwable t) { in.log = "(unreadable: " + t + ")\n"; }
        CrashReport.Report r = CrashReport.build(in);
        File d = a.getExternalFilesDir("reports");
        if (d == null) d = new File(a.getFilesDir(), "reports");
        d.mkdirs();
        File f = new File(d, r.fileName);
        try {
            CrashReport.write(f, r.text);
            r.saved = f;
            CrashReport.prune(d, 10);
        } catch (Exception e) { CrashReport.step("report not saved", e); }
        clear();
        return r;
    }

    /** The last run's crash files are in the report now (or it ended well). */
    private static void clear() { CrashReport.javaFile.delete(); CrashReport.nativeFile.delete(); }

    private static void exitInfo(Activity a, SharedPreferences prefs, CrashReport.Inputs in) throws Exception {
        ActivityManager am = (ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE);
        java.util.List<ApplicationExitInfo> l = am.getHistoricalProcessExitReasons(a.getPackageName(), 0, 5);
        int me = android.os.Process.myPid();
        ApplicationExitInfo x = null;
        for (ApplicationExitInfo e : l) if (e.getPid() != me) { x = e; break; }       // newest first
        if (x == null) return;
        long seen = prefs.getLong("crashExitSeen", 0);
        if (x.getTimestamp() <= seen || in.now - x.getTimestamp() > 7L * 24 * 3600 * 1000) return;
        prefs.edit().putLong("crashExitSeen", x.getTimestamp()).apply();
        in.exitReason = x.getReason();
        in.exitStatus = x.getStatus();
        in.exitTime = x.getTimestamp();
        in.exitDescription = x.getDescription();
        in.exitImportance = String.valueOf(x.getImportance()) + (x.getImportance() <= 100 ? " (on screen)"
                : x.getImportance() <= 200 ? " (visible)" : " (in the background)");
        in.exitMemory = "pss " + x.getPss() + " KB, rss " + x.getRss() + " KB, pid " + x.getPid();
        if (x.getReason() == 5 || x.getReason() == 6) {
            InputStream t = null;
            try { t = x.getTraceInputStream(); } catch (Throwable ignored) {}
            if (t != null) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[65536]; int n;
                while ((n = t.read(buf)) > 0 && o.size() < 4 << 20) o.write(buf, 0, n);
                t.close();
                if (x.getReason() == 6) {
                    String[] ls = o.toString("UTF-8").split("\n");
                    StringBuilder b = new StringBuilder("Android's ANR trace (first 400 lines):\n");
                    for (int i = 0; i < ls.length && i < 400; i++) b.append(ls[i]).append('\n');
                    in.exitTrace = b.toString();
                } else in.exitTrace = "Android's crash record (its readable parts):\n" + CrashReport.printable(o.toByteArray(), 500);
            }
        }
    }

    static String device(Activity a) throws Exception {
        StringBuilder b = new StringBuilder();
        b.append("device: ").append(Build.MANUFACTURER).append(" / ").append(Build.BRAND).append(" / ").append(Build.MODEL)
                .append(" (").append(Build.DEVICE).append(", ").append(Build.PRODUCT).append(")\n");
        b.append("hardware: ").append(Build.HARDWARE).append(", board ").append(Build.BOARD);
        if (Build.VERSION.SDK_INT >= 31) b.append(", chip ").append(Build.SOC_MANUFACTURER).append(' ').append(Build.SOC_MODEL);
        b.append('\n');
        b.append("Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append("), patch ")
                .append(Build.VERSION.SECURITY_PATCH).append(", build ").append(Build.DISPLAY).append('\n');
        b.append("ABIs: ").append(Arrays.toString(Build.SUPPORTED_ABIS)).append('\n');
        ActivityManager am = (ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        b.append("memory: ").append(mi.totalMem >> 20).append(" MB, free ").append(mi.availMem >> 20).append(" MB, app limit ")
                .append(am.getMemoryClass()).append(" MB\n");
        DisplayManager dm = (DisplayManager) a.getSystemService(Context.DISPLAY_SERVICE);
        for (Display d : dm.getDisplays()) {
            Point p = new Point(); d.getRealSize(p);
            DisplayMetrics m = new DisplayMetrics(); d.getRealMetrics(m);
            b.append("display ").append(d.getDisplayId()).append(": ").append(d.getName()).append(", ").append(p.x).append(" x ")
                    .append(p.y).append(", ").append(Math.round(d.getRefreshRate() * 10) / 10.0).append(" Hz, ")
                    .append(m.densityDpi).append(" dpi\n");
        }
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                PackageInfo w = android.webkit.WebView.getCurrentWebViewPackage();
                if (w != null) b.append("WebView: ").append(w.packageName).append(' ').append(w.versionName).append('\n');
            } catch (Throwable ignored) {}
        }
        try {
            PackageInfo me = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            b.append("app: ").append(me.versionName).append(" (code ").append(me.versionCode).append(")\n");
        } catch (Throwable ignored) {}
        return b.toString();
    }

    static String settings(SharedPreferences prefs) {
        Map<String, ?> all = prefs.getAll();
        TreeMap<String, Object> pick = new TreeMap<String, Object>();
        for (String k : SETTINGS) if (all.containsKey(k)) pick.put(k, all.get(k));
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Object> e : pick.entrySet()) b.append(e.getKey()).append(" = ").append(e.getValue()).append('\n');
        if (pick.isEmpty()) b.append("(all at their defaults)\n");
        b.append("RetroAchievements logged in: ").append(prefs.getString("raToken", null) != null ? "yes" : "no").append('\n');
        b.append("controller buttons changed: ").append(prefs.getString("keyBinds", "").isEmpty() ? "no" : "yes").append('\n');
        b.append("combos changed: ").append(prefs.getString("comboBinds", "").isEmpty() ? "no" : "yes").append('\n');
        return b.toString();
    }

    /** The ROM in use: its size, the iNES header and the CRC32 past it (the app takes only Metroid (USA), 70080810). */
    static String rom(SharedPreferences prefs, File romFile) throws Exception {
        if (!romFile.exists()) return "no ROM picked\n";
        CRC32 whole = new CRC32(), prg = new CRC32();
        byte[] head = new byte[16];
        FileInputStream in = new FileInputStream(romFile);
        byte[] buf = new byte[65536]; int n; long total = 0;
        while ((n = in.read(buf)) > 0) {
            int skip = 0;
            if (total < 16) { skip = (int) Math.min(n, 16 - total); System.arraycopy(buf, 0, head, (int) total, skip); }
            whole.update(buf, 0, n);
            if (n > skip) prg.update(buf, skip, n - skip);
            total += n;
        }
        in.close();
        StringBuilder h = new StringBuilder();
        for (byte x : head) h.append(String.format("%02X ", x & 255));
        return "file: " + prefs.getString("romName", "?") + ", " + total + " bytes\n"
                + "CRC32 past the header: " + String.format("%08X", prg.getValue())
                + (prg.getValue() == MainActivity.METROID_PRG_CRC ? " (the right file)" : " (NOT the file the app is made for, 70080810)") + "\n"
                + "CRC32 of the whole file: " + String.format("%08X", whole.getValue()) + "\n"
                + "iNES header: " + h.toString().trim() + "\n";
    }

    static int prevPid(String trail) {
        if (trail == null) return -1;
        Matcher m = Pattern.compile("pid (\\d+)").matcher(trail);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    /** The app's own log lines from the last run (Android lets an app read its own), and any crash lines. Last 400. */
    static String log(int pid) throws Exception {
        java.lang.Process p = Runtime.getRuntime().exec(new String[] { "logcat", "-d", "-v", "threadtime", "-b", "main", "-b", "system", "-b", "crash", "-t", "4000" });
        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
        ArrayDeque<String> keep = new ArrayDeque<String>();
        String line;
        String want = pid > 0 ? String.valueOf(pid) : null;
        while ((line = r.readLine()) != null) {
            String[] t = line.trim().split("\\s+", 4);                 // date, time, pid, tid ...
            boolean mine = want != null && t.length > 2 && t[2].equals(want);
            boolean crash = line.contains(" DEBUG ") || line.contains("crash_dump") || line.contains("Fatal signal") || line.contains("AndroidRuntime");
            if (!mine && !crash) continue;
            keep.add(line);
            if (keep.size() > 400) keep.removeFirst();
        }
        r.close();
        try { p.waitFor(); } catch (InterruptedException ignored) {}
        if (keep.isEmpty()) return "(no lines: the log had moved on, or this device doesn't let apps read their own)\n";
        StringBuilder b = new StringBuilder();
        for (String s : keep) b.append(s).append('\n');
        return b.toString();
    }
}
