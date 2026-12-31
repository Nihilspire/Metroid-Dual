package com.jack.metroiddual;

import java.io.File;

/** tests/crash: CrashReport.java (the app's own file) on the PC's JVM (0.17). run.sh compiles the two together. */
public class CrashReportTest {
    static int checks, fails;
    static void check(boolean ok, String what) { checks++; if (!ok) fails++; System.out.println((ok ? "ok   " : "FAIL ") + what); }

    static CrashReport.Inputs in(String trail) {
        CrashReport.Inputs i = new CrashReport.Inputs();
        i.version = "0.56"; i.now = 1765200000000L; i.lastTrail = trail;
        i.device = "device: test\n"; i.settings = "layout = single\n"; i.rom = "CRC32 past the header: 70080810\n"; i.log = "a log line\n";
        return i;
    }
    static String trail(String... lines) {
        StringBuilder b = new StringBuilder("12:00:00.000 [main] start: Metroid Dual 0.17, pid 4321\n");
        for (String l : lines) b.append("12:00:01.000 [main] ").append(l).append('\n');
        return b.toString();
    }

    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]);
        // ---- the trail: one per process, the last run's kept
        CrashReport.write(new File(dir, "trail.txt"), "old run\n");
        check(CrashReport.begin(dir, "start: test, pid 99"), "begin: first time in a process");
        check("old run\n".equals(CrashReport.read(CrashReport.lastTrail, 1000)), "begin: the last run's trail is kept");
        check(!CrashReport.begin(dir, "again"), "begin: not twice in one process");
        CrashReport.step(CrashReport.FG);
        String t = CrashReport.read(CrashReport.trail, 10000);
        check(t != null && t.contains("start: test, pid 99") && t.contains("the screen was made again") && t.endsWith(CrashReport.FG + "\n"), "step: lines in order");

        // ---- Java errors on any thread
        final boolean[] passed = { false };
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread th, Throwable e) { passed[0] = true; }
        });
        CrashReport.installJavaHandler();
        Thread th = new Thread(new Runnable() { public void run() { throw new IllegalStateException("AudioTrack not ready"); } }, "emu");
        th.start(); th.join();
        String j = CrashReport.read(CrashReport.javaFile, 100000);
        check(j != null && j.startsWith("thread emu\n") && j.contains("IllegalStateException: AudioTrack not ready") && j.contains("at com.jack.metroiddual.CrashReportTest"), "Java handler: thread, error and stack written");
        check(passed[0], "Java handler: the earlier handler still runs (Android ends the app)");
        check(CrashReport.read(CrashReport.trail, 10000).contains("UNCAUGHT java.lang.IllegalStateException"), "Java handler: in the trail");

        // ---- when there is a report
        check(CrashReport.build(in(trail(CrashReport.FG, "menu closed", CrashReport.BG, CrashReport.CLOSED))) == null, "ended well (closed): no report");
        CrashReport.Inputs i = in(trail(CrashReport.FG, CrashReport.BG)); i.exitReason = 13;
        check(CrashReport.build(i) == null, "killed in the background by the system: no report");
        i = in(trail(CrashReport.FG, "START pressed")); i.exitReason = 10;
        check(CrashReport.build(i) == null, "stopped by the user: no report");
        i = in(trail(CrashReport.FG, "START pressed")); i.exitReason = 16;
        check(CrashReport.build(i) == null, "updated while on screen: no report");
        i = in(trail(CrashReport.FG, "START pressed", "loading the ROM"));
        CrashReport.Report r = CrashReport.build(i);
        check(r != null && r.headline.contains("on screen, with no error caught"), "gone while on screen, nothing caught (old Android): reported");
        check(r != null && r.text.contains("Last step: loading the ROM"), "  the last step named");
        i = in(trail(CrashReport.FG, "START pressed")); i.exitReason = 2; i.exitDescription = "killed";
        r = CrashReport.build(i);
        check(r != null && r.headline.contains("stopped by a signal"), "signalled while on screen: reported with Android's reason");
        i = in(trail(CrashReport.FG, CrashReport.BG)); i.exitReason = 6; i.exitTime = 1765190000000L; i.exitTrace = "\"main\" prio=5\n";
        r = CrashReport.build(i);
        check(r != null && r.headline.contains("not responding") && r.text.contains("\"main\" prio=5"), "ANR even in the background: reported with its trace");
        check(r != null && r.fileName.equals("Metroid Dual crash " + new java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss").format(new java.util.Date(1765190000000L)) + ".txt"), "  file named by Android's time");

        i = in(trail(CrashReport.FG, "START pressed", "sound: AudioTrack 32768 Hz")); i.javaCrash = j;
        r = CrashReport.build(i);
        check(r != null && r.headline.equals("a Java error: java.lang.IllegalStateException: AudioTrack not ready"), "Java crash: headline");
        check(r != null && r.text.contains("--- Java error ---\nthread emu"), "Java crash: the stack in its section");
        check(r != null && r.text.contains("--- The last steps ---") && r.text.contains("sound: AudioTrack 32768 Hz"), "Java crash: the last steps");
        check(r != null && r.text.contains("--- Device ---\ndevice: test") && r.text.contains("--- Settings ---") && r.text.contains("--- ROM ---") && r.text.contains("--- The app's log from the last run ---"), "sections: device, settings, ROM, log");
        check(r != null && !r.text.contains("raToken") && r.text.contains("no passwords"), "no account details");

        i = in(trail(CrashReport.FG, "START pressed"));
        i.nativeCrash = "signal 11 (SIGSEGV, a bad memory access)\ncode 1\nfault address 0x0\nthread emu (tid 5)\ndoing loading the ROM\nframes run 0\nbacktrace:\n  #00 0x1  libmetroiddual.so+0x1234\nend\n";
        i.exitReason = 5; i.exitTrace = "Android's crash record (its readable parts):\nbacktrace\n";
        r = CrashReport.build(i);
        check(r != null && r.headline.equals("a crash in the app's native code (SIGSEGV, a bad memory access)"), "native crash: headline");
        check(r != null && r.text.contains("Native code was: loading the ROM"), "native crash: what native code was doing");
        check(r != null && r.text.contains("libmetroiddual.so+0x1234") && r.text.contains("Android's crash record"), "native crash: its frames and Android's record");

        i = in(null); i.exitReason = 5;
        r = CrashReport.build(i);
        check(r != null && r.text.contains("older than 0.56"), "a crash of the version before (no trail): reported, and says so");

        // ---- the tombstone's readable parts
        byte[] tomb = "\u0001\u0002libmetroiddual.so\u0000\u0007x\u0003Java_com_jack_metroiddual_Native_load\u0000\u0000ab\u0000libmetroiddual.so\u0000".getBytes("ISO-8859-1");
        String p = CrashReport.printable(tomb, 10);
        check(p.equals("libmetroiddual.so\nJava_com_jack_metroiddual_Native_load\nlibmetroiddual.so\n"), "printable: runs of 4 or more, in order");

        // ---- pruning the report folder
        File rd = new File(dir, "reports"); rd.mkdirs();
        for (int k = 0; k < 13; k++) { File f = new File(rd, "r" + k + ".txt"); CrashReport.write(f, "x"); f.setLastModified(1000000L * (k + 1)); }
        CrashReport.prune(rd, 10);
        check(rd.list().length == 10 && !new File(rd, "r0.txt").exists() && new File(rd, "r12.txt").exists(), "prune: the 10 newest kept");

        System.out.println(checks + " checks, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }
}
