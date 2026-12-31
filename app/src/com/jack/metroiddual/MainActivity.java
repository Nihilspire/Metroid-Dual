package com.jack.metroiddual;

import android.app.Activity;
import android.app.Presentation;
import android.content.Context;
import android.hardware.input.InputManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.zip.CRC32;

public class MainActivity extends Activity {
    static final String VERSION = "0.59";
    static final long METROID_PRG_CRC = 0x70080810L;   // Metroid (USA), CRC32 of everything after the iNES header
    static final int PICK_ROM = 1;

    SharedPreferences prefs;
    File romFile, stateDir;
    final RomGfx gfx = new RomGfx();
    final Handler ui = new Handler(Looper.getMainLooper());

    DualLayout root;
    FrameLayout gamePane, linkPane;
    GameView game, border3d;
    android.opengl.GLSurfaceView glView;
    final Renderer3D r3d = new Renderer3D();
    volatile boolean view3d;
    TouchPadView pad;
    WebView menu, link;
    Presentation presentation;
    DisplayManager displays;

    Emu emu;
    volatile boolean started; // a game session exists (launcher closed at least once)
    boolean menuOpen = true;
    boolean linkOverlay;
    volatile int keyBits, axisBits, specialBits;
    int rebindTarget = -1;
    boolean usingPad, hasPad;       // hasPad: a controller is connected (handhelds count their own)
    boolean swapOk;                 // menus: B confirms and A goes back
    volatile boolean undoReady;     // UNDO LOAD: undo.st holds the play from before the last load
    final Keymap keys = new Keymap();      // CONTROLLER BUTTONS and the combos (0.57)

    // ------------------------------------------------------------------ lifecycle

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        prefs = getSharedPreferences("metroiddual", MODE_PRIVATE);
        // 0.56 (Dual Playbook 15): what went wrong last run. A trail of this run's steps; a Java or native crash writes its own file
        final boolean freshRun = CrashReport.begin(new File(getFilesDir(), "crash"), "start: Metroid Dual " + VERSION
                + ", pid " + android.os.Process.myPid() + ", Android " + android.os.Build.VERSION.RELEASE + " (API " + android.os.Build.VERSION.SDK_INT
                + "), " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL);
        if (freshRun) CrashReport.installJavaHandler();
        romFile = new File(getFilesDir(), "rom.nes");
        File ext = getExternalFilesDir("states");
        stateDir = ext != null ? ext : new File(getFilesDir(), "states");
        stateDir.mkdirs();
        keys.load(prefs.getString("keyBinds", ""));
        keys.loadCombos(prefs.getString("comboBinds", ""));
        gfx.load(romFile);

        CrashReport.step("loading the native library");
        Native.crashInstall(CrashReport.nativeFile.getAbsolutePath());
        Native.init(getFilesDir().getAbsolutePath(), getFilesDir().getAbsolutePath());
        CrashReport.step("core started");
        Native.setPalette(prefs.getString("palette", "default"));
        Native.setOverclock(prefs.getBoolean("overclock", true));
        Native.rewindSet(prefs.getBoolean("rewind", true), REWIND_MB, 1);     // REWIND (0.57), on at first
        // RetroAchievements, softcore only, off until the player turns it on (0.50)
        ra = new Ra(raCore, raStore, raUi, "MetroidDual/" + VERSION + " (Android " + android.os.Build.VERSION.RELEASE + ")");
        ra.images(new File(getFilesDir(), "ra-badges"), Ra.IMAGE_BASE);   // RA's badges and the game's icon, kept
        ra.start();
        ui.post(raTick);

        root = new DualLayout(this);
        gamePane = new FrameLayout(this);
        linkPane = new FrameLayout(this);
        linkPane.setBackgroundColor(0xFF000000);
        game = new GameView(this);
        game.gfx = gfx;
        game.host = this;
        game.setFocusable(true);
        game.setFocusableInTouchMode(true);
        pad = new TouchPadView(this);
        pad.gfx = gfx;
        pad.listener = new TouchPadView.Listener() { public void onMenu() { openMenu(); } };
        pad.onSize = new Runnable() { public void run() { updatePadVisibility(); } };
        menu = web("file:///android_asset/menu/index.html", new Host(), "Host");
        link = web("file:///android_asset/link/index.html", new LinkBridge(), "Native");
        gamePane.addView(game, new FrameLayout.LayoutParams(-1, -1));
        glView = new android.opengl.GLSurfaceView(this);
        glView.setEGLContextClientVersion(2);
        glView.setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        glView.setPreserveEGLContextOnPause(true);
        glView.setRenderer(r3d);
        glView.setRenderMode(android.opengl.GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        glView.setVisibility(View.GONE);
        gamePane.addView(glView, new FrameLayout.LayoutParams(-1, -1));
        border3d = new GameView(this);
        border3d.source = game;
        border3d.gfx = gfx;
        border3d.host = this;
        border3d.setBackgroundColor(0);
        border3d.setVisibility(View.GONE);
        r3d.onFilling = new Runnable() { public void run() { border3d.postInvalidate(); } };
        gamePane.addView(border3d, new FrameLayout.LayoutParams(-1, -1));
        gamePane.addView(pad, new FrameLayout.LayoutParams(-1, -1));
        gamePane.addView(menu, new FrameLayout.LayoutParams(-1, -1));
        linkPane.addView(link, new FrameLayout.LayoutParams(-1, -1));
        panelArrow = new PanelArrow(this);                     // SINGLE SCREEN's tab (0.56)
        noFocusFrame(panelArrow);
        panelArrow.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { setPanel(!panelOpen, true); } });
        root.addView(gamePane);
        root.addView(linkPane);
        root.addView(panelArrow);
        setContentView(root);
        applySettings();

        displays = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        displays.registerDisplayListener(new DisplayManager.DisplayListener() {
            public void onDisplayAdded(int id) { CrashReport.step("display " + id + " added"); updatePresentation(); }
            public void onDisplayRemoved(int id) { CrashReport.step("display " + id + " removed"); updatePresentation(); }
            public void onDisplayChanged(int id) { root.requestLayout(); }
        }, ui);
        updatePresentation();
        // A controller connected (or built in, as on handhelds) hides the touch pad in AUTO; taking it away brings the pad back.
        InputManager inputs = (InputManager) getSystemService(Context.INPUT_SERVICE);
        inputs.registerInputDeviceListener(new InputManager.InputDeviceListener() {
            public void onInputDeviceAdded(int id) { checkPads(); }
            public void onInputDeviceRemoved(int id) { checkPads(); }
            public void onInputDeviceChanged(int id) { checkPads(); }
        }, ui);
        checkPads();

        emu = new Emu();
        emu.start();
        CrashReport.step("launcher ready: layout " + LayoutPick.pick(prefs.getString("layout", LayoutPick.AUTO)) + (secondDisplay ? ", a second display" : "") + ", ROM " + (romFile.exists() ? "present" : "none"));
        if (prefs.getBoolean("skipLauncher", false) && romFile.exists() && new File(stateDir, "auto.st").exists())
            ui.post(new Runnable() { public void run() { startGame(true); } });
        if (freshRun) checkLastRun();
    }

    // ------------------------------------------------------------------ what went wrong last run (0.56, Dual Playbook 15)
    static final int PICK_REPORT_DIR = 2;
    CrashReport.Report lastReport;

    /** Off the UI thread: the last run's report, if it ended badly; then saved beside the ROM or the player asked. */
    void checkLastRun() {
        new Thread(new Runnable() { public void run() {
            final CrashReport.Report r;
            try { r = CrashCollect.run(MainActivity.this, prefs, romFile); }
            catch (Throwable t) { CrashReport.step("the last run's report failed", t); return; }
            if (r == null) return;
            CrashReport.step("last run's report: " + r.fileName + " (" + r.headline + ")");
            ui.postDelayed(new Runnable() { public void run() { onCrashReport(r); } }, 700);
        } }, "crash-report").start();
    }

    void onCrashReport(CrashReport.Report r) {
        if (isFinishing()) return;
        lastReport = r;
        Uri tree = reportTree();
        if (tree != null) {
            String err = saveBesideRom(tree, r);
            if (err == null) { evalMenu("window.toast&&toast('CRASH REPORT SAVED BY THE ROM')"); return; }
            CrashReport.step("report not saved beside the ROM: " + err);
        }
        showCrashDialog(r);
    }

    void showCrashDialog(final CrashReport.Report r) {
        String where = r.saved != null ? "Android/data/" + getPackageName() + "/files/reports" : "the app's own storage";
        try {
            android.app.AlertDialog d = new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Metroid Dual closed unexpectedly")
                    .setMessage("Last time, the app stopped: " + r.headline + ".\n\nA report of what went wrong is saved in "
                            + where + ".\n\nSave a copy next to your ROM, where it's easy to find and send? Pick the folder "
                            + "your ROM is in; later reports will go there by themselves.")
                    .setPositiveButton("Save next to ROM", new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface di, int w) { pickReportFolder(); }
                    })
                    .setNegativeButton("Not now", null)
                    .create();
            d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
                public void onDismiss(android.content.DialogInterface di) { immersive(); if (menuOpen) menu.requestFocus(); else game.requestFocus(); }
            });
            d.show();
        } catch (Exception e) { CrashReport.step("crash dialog not shown", e); }
    }

    void pickReportFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        String rom = prefs.getString("romUri", null);
        if (rom != null && android.os.Build.VERSION.SDK_INT >= 26) i.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, Uri.parse(rom));
        try { startActivityForResult(i, PICK_REPORT_DIR); }
        catch (Exception e) {
            CrashReport.step("no folder picker", e);
            evalMenu("window.toast&&toast('NO FOLDER PICKER ON THIS DEVICE')");
        }
    }

    /** The folder the player picked for reports, while the app may still write there. */
    Uri reportTree() {
        String s = prefs.getString("reportTree", null);
        if (s == null) return null;
        Uri u = Uri.parse(s);
        for (android.content.UriPermission p : getContentResolver().getPersistedUriPermissions())
            if (p.getUri().equals(u) && p.isWritePermission()) return u;
        prefs.edit().remove("reportTree").apply();
        return null;
    }

    /** Null when written. */
    String saveBesideRom(Uri tree, CrashReport.Report r) {
        try {
            android.content.ContentResolver cr = getContentResolver();
            Uri dir = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree));
            Uri f = android.provider.DocumentsContract.createDocument(cr, dir, "text/plain", r.fileName);
            if (f == null) return "the folder refused a new file";
            OutputStream o = cr.openOutputStream(f);
            if (o == null) return "the new file can't be written";
            o.write(r.text.getBytes("UTF-8"));
            o.close();
            CrashReport.step("report saved beside the ROM");
            return null;
        } catch (Exception e) { return e.toString(); }
    }

    /** The folder for crash reports (the ROM's), kept for later ones. */
    void reportFolderPicked(int res, Intent data) {
        if (res != RESULT_OK || data == null || data.getData() == null) { CrashReport.step("report folder not picked"); return; }
        Uri tree = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(tree,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            prefs.edit().putString("reportTree", tree.toString()).apply();
        } catch (Exception e) { CrashReport.step("report folder not kept", e); }
        String err = lastReport != null ? saveBesideRom(tree, lastReport) : null;
        if (err != null) CrashReport.step("report not saved beside the ROM: " + err);
        evalMenu("window.toast&&toast('" + (err == null ? "CRASH REPORT SAVED BY THE ROM" : "COULD NOT SAVE IT THERE") + "')");
    }

    private WebView web(String url, Object bridge, String name) {
        WebView w = new WebView(this);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        w.setBackgroundColor(0xFF000000);
        w.setWebViewClient(new WebViewClient());
        w.setWebChromeClient(new WebChromeClient() {
            int errs;
            @Override public boolean onConsoleMessage(android.webkit.ConsoleMessage m) {      // 0.56: page errors in the trail
                if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR && errs++ < 30)
                    CrashReport.step("page error: " + m.message() + " (" + m.sourceId() + ":" + m.lineNumber() + ")");
                return false;
            }
        });
        w.setVerticalScrollBarEnabled(false);
        w.setFocusable(false);                    // controller focus lock: taps never move key focus here
        w.setFocusableInTouchMode(false);
        w.setHorizontalScrollBarEnabled(false);
        w.addJavascriptInterface(bridge, name);
        w.loadUrl(url);
        return w;
    }

    @Override protected void onResume() {
        super.onResume();
        CrashReport.step(CrashReport.FG);
        resumed = true;
        immersive();
        if (started && !menuOpen) emu.setPaused(false);
        // the menu in front again: its scene wakes (0.50; the music is the launcher's only, menu.js music())
        if (menuOpen) evalMenu("window.musicStart&&musicStart()");
    }

    @Override protected void onPause() {
        super.onPause();
        CrashReport.step(CrashReport.BG);
        resumed = false;
        letGo();
        emu.setPaused(true);
        evalMenu("window.musicStop&&musicStop()");
        if (started) emu.call(new Runnable() { public void run() { saveSlot("auto"); } }, 1500);
    }

    @Override protected void onDestroy() {
        CrashReport.step(CrashReport.CLOSED);
        if (presentation != null) presentation.dismiss();
        emu.quit();
        super.onDestroy();
    }

    @Override public void onWindowFocusChanged(boolean f) {
        super.onWindowFocusChanged(f);
        if (f) { immersive(); (menuOpen ? menu : game).requestFocus(); }
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        root.requestLayout();
        evalLink("window.onLayout&&onLayout()");
    }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    // ------------------------------------------------------------------ game control

    void startGame(final boolean cont) {
        CrashReport.step((cont ? "CONTINUE" : "START") + " pressed" + (!romFile.exists() ? " (no ROM)" : ""));
        if (!romFile.exists()) return;
        emu.call(new Runnable() { public void run() {
            CrashReport.step("loading the ROM");
            int lr = Native.load(romFile.getAbsolutePath());
            CrashReport.step("ROM loaded: " + (lr == 0 ? "ok" : "FAILED " + lr));
            if (lr != 0) return;
            emu.newSession();
            undoReady = false;
            ffOn = false;
            devUsed = codeEnergy || codeMissiles || codeInvincible;
            File auto = new File(stateDir, "auto.st");
            if (cont && auto.exists()) CrashReport.step("CONTINUE's state loaded: " + Native.stateLoad(auto.getAbsolutePath()));
        } }, 4000);
        // RetroAchievements (0.50): the set for this ROM (fresh: no state, so the counts start again; a state brings
        // back its own as it loads, nesjni.c "<state>.ra")
        ra.gameStart(romFile.getAbsolutePath(), romKey(), !(cont && new File(stateDir, "auto.st").exists()), "");
        CrashReport.step("RetroAchievements " + (ra.on() ? "on" : "off"));
        started = true;
        closeMenu();
        evalLink("window.onSession&&onSession()");
        CrashReport.step("game running, waiting for its first picture");
    }

    void openMenu() {
        if (menuOpen) return;
        CrashReport.step("pause menu opened");
        letGo();
        setPanel(false, false);     // the panel is above the menu
        emu.setPaused(true);
        menuOpen = true;
        syncPanel();
        menu.setVisibility(View.VISIBLE);
        menu.requestFocus();
        evalMenu("window.show&&show('pause')");
    }

    void closeMenu() {
        CrashReport.step("menu closed");
        menuOpen = false;
        menu.setVisibility(View.GONE);
        evalMenu("window.musicStop&&musicStop()");
        game.requestFocus();
        if (started) { emu.setPaused(false); ra.resumed(); }
        syncPanel();
    }

    // ------------------------------------------------------------------ SINGLE SCREEN (0.56, Wario Land 2 Dual's, after Shantae Dual 0.42)
    // Dual Playbook 05 "Single screen: the slide-in panel". The game fills the window; Link's page sits just past the right edge,
    // still running, so its map stays current; the arrow slides it in over the game. The game keeps running under it, and its
    // controller input stays with the game.
    PanelArrow panelArrow;
    boolean panelOpen;
    private float panelT;                       // 0 shut .. 1 open
    private android.animation.ValueAnimator panelAnim;

    /** The layout in force is the slide-in panel: SCREEN LAYOUT's SINGLE SCREEN, or AUTO (the default from 0.58) with one
     *  screen. Worked out by DualLayout.compute from the hinge, the second display and the settings; the Link page's
     *  bridge thread reads it too. */
    private volatile boolean single;
    boolean singleScreen() { return single; }
    /** LINK PANEL: ON / OFF (0.58, Portrait of Ruin Dual 0.60's): off, Link is nowhere and the game is alone. */
    boolean linkOn() { return prefs.getBoolean("linkOn", true); }
    /** A second display is there for Link, used or not (updatePresentation). */
    boolean secondDisplay;

    /** DualLayout, in a measure or layout pass: the panel or not, now. A change (a display plugged in or out, a fold spanned,
     *  a setting) starts with the panel shut, and both pages are told once the pass is over. */
    void layoutIs(boolean panel) {
        if (panel == single) return;
        single = panel;
        panelOpen = false; panelT = 0;
        if (panelAnim != null) { panelAnim.cancel(); panelAnim = null; }
        if (panel) linkOverlay = false;
        CrashReport.step("layout: " + (panel ? "one screen, the slide-in panel" : "Link " + (presentation != null ? "on the second display" : "not in the panel")));
        evalLink("window.onLayout&&onLayout()");
        evalMenu("window.refresh&&refresh()");
    }

    void setPanel(boolean open, boolean animate) {
        if (open && (!singleScreen() || !started || menuOpen)) return;
        if (open != panelOpen) CrashReport.step("Link panel " + (open ? "opened" : "shut"));
        panelOpen = open;
        setHud();
        if (panelAnim != null) { panelAnim.cancel(); panelAnim = null; }
        if (!animate) { panelT = open ? 1 : 0; syncPanel(); return; }
        panelAnim = android.animation.ValueAnimator.ofFloat(panelT, open ? 1 : 0);
        panelAnim.setDuration(260);
        panelAnim.setInterpolator(new android.view.animation.DecelerateInterpolator());
        panelAnim.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(android.animation.ValueAnimator a) { panelT = (Float) a.getAnimatedValue(); syncPanel(); }
        });
        panelAnim.start();
    }

    /** Puts the panel and arrow where panelT says, and shows the arrow only in play. */
    void syncPanel() {
        if (panelArrow == null || root == null) return;
        if (!singleScreen()) {
            panelOpen = false; panelT = 0;
            linkPane.setTranslationX(0); panelArrow.setTranslationX(0);
            if (panelArrow.getVisibility() != View.GONE) panelArrow.setVisibility(View.GONE);
            return;
        }
        int pw = root.panelW;
        linkPane.setTranslationX(pw * (1 - panelT));
        panelArrow.setTranslationX(-pw * panelT);
        panelArrow.setOpen(panelT);
        int vis = started && !menuOpen ? View.VISIBLE : View.GONE;
        if (panelArrow.getVisibility() != vis) panelArrow.setVisibility(vis);
    }

    /** Android frames the view that gets key focus while it isn't in touch mode; the arrow never wants that frame. */
    private static void noFocusFrame(View v) {
        if (android.os.Build.VERSION.SDK_INT >= 26) v.setDefaultFocusHighlightEnabled(false);
    }

    void quitToLauncher() {
        boolean was = started;
        undoReady = false;
        started = false;          // stop frames and RAM reads first, then save and unload between frames
        CrashReport.step("quit to the launcher");
        ffOn = false;
        letGo();
        ra.gameOver();
        setPanel(false, false);
        if (was) emu.call(new Runnable() { public void run() { saveSlot("auto"); Native.unload(); } }, 3000);
        synchronized (game.lock) { game.frame = null; }
        game.invalidate();
        evalMenu("window.show&&show('launcher')");
    }

    /** Runs on the emulation thread. */
    boolean saveSlot(String name) {
        int r = Native.stateSave(new File(stateDir, name + ".st").getAbsolutePath());
        Bitmap f = emu.lastFrame();
        if (r == 0 && f != null) {
            try {
                FileOutputStream o = new FileOutputStream(new File(stateDir, name + ".png"));
                f.compress(Bitmap.CompressFormat.PNG, 100, o);
                o.close();
            } catch (Exception ignored) {}
        }
        return r == 0;
    }

    /** Runs on the emulation thread: loads a state, keeping the play it replaces for UNDO LOAD. */
    boolean loadKeepingUndo(File f) {
        boolean kept = saveSlot("undo");
        boolean ok = Native.stateLoad(f.getAbsolutePath()) == 0;
        if (ok && kept) undoReady = true;
        return ok;
    }

    /** Slot screenshot as a data: URL for the menu and the Link screen ("" when there is none). */
    String slotThumb(int slot) {
        File f = new File(stateDir, "slot" + slot + ".png");
        if (!f.exists()) return "";
        try {
            byte[] b = new byte[(int) f.length()];
            InputStream in = new java.io.FileInputStream(f); int n = 0; while (n < b.length) n += in.read(b, n, b.length - n); in.close();
            return "data:image/png;base64," + Base64.encodeToString(b, Base64.NO_WRAP);
        } catch (Exception e) { return ""; }
    }

    void applySettings() {
        game.aspect = prefs.getString("aspect", "4:3");
        game.bezels = prefs.getBoolean("bezels", true);
        game.integer = prefs.getBoolean("integer", false);
        game.smooth = prefs.getBoolean("smooth", false);
        game.showStats = prefs.getBoolean("stats", false);
        loadCodes();
        view3d = prefs.getBoolean("dev3d", false);
        r3d.camPreset = prefs.getString("cam3d", "tilt");
        r3d.depth = prefs.getInt("depth3d", 16);
        r3d.back = prefs.getString("back3d", "near");
        r3d.cave = prefs.getBoolean("cave3d", true);
        r3d.rom = gfx.rom;
        r3d.light = prefs.getBoolean("light3d", true);
        r3d.wide = prefs.getBoolean("wide3d", true);
        swapOk = prefs.getBoolean("swapOk", false);
        glView.setVisibility(view3d ? View.VISIBLE : View.GONE);
        game.setVisibility(view3d ? View.INVISIBLE : View.VISIBLE);
        border3d.setVisibility(view3d ? View.VISIBLE : View.GONE);
        border3d.bezels = prefs.getBoolean("border3d", true);
        border3d.aspect = game.aspect.equals("stretch") ? "4:3" : game.aspect;
        border3d.integer = game.integer;
        border3d.showStats = game.showStats;
        border3d.hud = game.hud;
        border3d.invalidate();
        pad.opacity = prefs.getInt("padOpacity", 70);
        updatePadVisibility();
        root.requestLayout();
        game.invalidate();
    }

    void updatePadVisibility() {
        String mode = prefs.getString("touch", "auto");
        boolean show = mode.equals("on") || (mode.equals("auto") && !usingPad);
        pad.setVisibility(show ? View.VISIBLE : View.GONE);
        r3d.hudLeft = show ? pad.menuEdge() : 0;     // FILL SCREEN puts the status line in the corner: clear of the pad's menu button
    }

    /** Is a game controller connected? Built-in ones count: handhelds report theirs as a gamepad too. */
    void checkPads() {
        boolean any = false;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d == null || d.isVirtual()) continue;
            int s = d.getSources();
            boolean pad = (s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD || (s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
            if (pad && d.hasKeys(KeyEvent.KEYCODE_BUTTON_A)[0]) { any = true; break; }
        }
        if (any != hasPad) { hasPad = any; usingPad = any; updatePadVisibility(); }
    }

    static final int SLOTS = 4;
    static final int DEPTH_MIN = 4, DEPTH_MAX = 48;

    // ------------------------------------------------------------------ playtest codes (Dev settings)
    volatile boolean codeEnergy, codeMissiles, codeInvincible, devUsed;

    /** Runs on the emulation thread after every frame while an always-on code is enabled. */
    void applyCodes() {
        if (Native.peek(Nes.GAME_MODE) != 0) return;                        // only in the game itself
        if (codeEnergy) {                                                   // full tanks + 99
            int tanks = Math.min(6, Native.peek(Nes.TANKS));
            Native.poke(Nes.HEALTH_HI, (tanks << 4) | 0x09);
            Native.poke(Nes.HEALTH_LO, 0x99);
        }
        if (codeMissiles) {
            int max = Native.peek(Nes.MAX_MISSILES);
            if (max > 0) Native.poke(Nes.MISSILES, max);
        }
    }

    void loadCodes() {
        boolean unlocked = prefs.getBoolean("devUnlock", false);      // hidden and off unless unlocked (Konami code)
        codeEnergy = unlocked && prefs.getBoolean("codeEnergy", false);
        codeMissiles = unlocked && prefs.getBoolean("codeMissiles", false);
        codeInvincible = false;   // not offered: the game's NARPASSWORD flag also forces all gear (ice+wave), 30 energy, 5 missiles
        if (codeEnergy || codeMissiles || codeInvincible) devUsed = true;
    }

    /** One-shot playtest actions. Returns a short message for the menu. */
    String devAction(final String what) {
        if (!started) return "START A GAME FIRST";
        devUsed = true;
        final String[] msg = { "DONE" };
        emu.call(new Runnable() { public void run() {
            switch (what) {
                case "items":       // every power-up (wave beam), 6 tanks, 255 missiles
                    Native.poke(Nes.GEAR, 0x7F);
                    Native.poke(Nes.TANKS, 6);
                    Native.poke(Nes.MAX_MISSILES, 255);
                    Native.poke(Nes.MISSILES, 255);
                    Native.poke(Nes.HEALTH_HI, 0x69); Native.poke(Nes.HEALTH_LO, 0x99);
                    msg[0] = "ALL ITEMS"; break;
                case "ice":         // swap the beam between ice and wave
                    int g = Native.peek(Nes.GEAR);
                    Native.poke(Nes.GEAR, (g & 0x3F) | ((g & 0x80) != 0 ? 0x40 : 0x80));
                    msg[0] = (g & 0x80) != 0 ? "WAVE BEAM" : "ICE BEAM"; break;
                case "refill":
                    int t = Math.min(6, Native.peek(Nes.TANKS));
                    Native.poke(Nes.HEALTH_HI, (t << 4) | 0x09); Native.poke(Nes.HEALTH_LO, 0x99);
                    Native.poke(Nes.MISSILES, Native.peek(Nes.MAX_MISSILES));
                    msg[0] = "REFILLED"; break;
                case "kraid":  Native.poke(0x687B, Native.peek(0x687B) | 0x01); msg[0] = "KRAID DOWN"; break;
                case "ridley": Native.poke(0x687C, Native.peek(0x687C) | 0x02); msg[0] = "RIDLEY DOWN"; break;
                case "escape": Native.poke(0x10B, 0x09); Native.poke(0x10A, 0x90); msg[0] = "ESCAPE 099"; break;
                case "report":     // toggles the game's AtEnding flag so the Link screen shows the Mission Report
                    int on = Native.peek(0x6883) == 1 ? 0 : 1;
                    Native.poke(0x6883, on); msg[0] = on == 1 ? "REPORT ON" : "REPORT OFF"; break;
                default:
                    if (what.startsWith("time:")) {   // set Samus' age (play time) to N minutes
                        int min = Integer.parseInt(what.substring(5));
                        long ticks = (long) (min * 60 * 60.0988 / 256);
                        Native.poke(0x687D, (int) (ticks % 208));
                        Native.poke(0x687E, (int) ((ticks / 208) % 256));
                        Native.poke(0x687F, (int) (ticks / 208 / 256));
                        msg[0] = "TIME " + (min / 60) + ":" + String.format("%02d", min % 60);
                    }
            }
        } }, 1000);
        evalLink("window.onDev&&onDev()");
        return msg[0];
    }

    /** A short message over the game (the 2D view, or the 3D view's border overlay). */
    void gameOsd(String s) { (view3d ? border3d : game).showOsd(s); }

    void toggle3d() {
        boolean on = !prefs.getBoolean("dev3d", false);
        prefs.edit().putBoolean("dev3d", on).apply();
        applySettings();
        (on ? border3d : game).showOsd(on ? "3D VIEW" : "2D VIEW");
    }

    void changeDepth(int delta) {
        int d = Math.max(DEPTH_MIN, Math.min(DEPTH_MAX, prefs.getInt("depth3d", 16) + delta));
        prefs.edit().putInt("depth3d", d).apply();
        r3d.depth = d;
        if (view3d) border3d.showOsd("DEPTH " + d); else game.showOsd("3D DEPTH " + d);
    }

    /** Applies one 3D setting from the menu or the Link page. */
    void set3d(String k, String v) {
        SharedPreferences.Editor ed = prefs.edit();
        if (k.equals("depth3d")) ed.putInt(k, Math.max(DEPTH_MIN, Math.min(DEPTH_MAX, Integer.parseInt(v))));
        else if (v.equals("true") || v.equals("false")) ed.putBoolean(k, v.equals("true"));
        else ed.putString(k, v);
        ed.apply();
        applySettings();
    }

    String settings3d() {
        try {
            JSONObject s = new JSONObject();
            s.put("dev3d", prefs.getBoolean("dev3d", false));
            s.put("cam3d", prefs.getString("cam3d", "tilt"));
            s.put("depth3d", prefs.getInt("depth3d", 16));
            s.put("border3d", prefs.getBoolean("border3d", true));
            s.put("back3d", prefs.getString("back3d", "near"));
            s.put("cave3d", prefs.getBoolean("cave3d", true));
            s.put("light3d", prefs.getBoolean("light3d", true));
            s.put("wide3d", prefs.getBoolean("wide3d", true));
            return s.toString();
        } catch (Exception e) { return "{}"; }
    }

    void setHud() {
        boolean h = !linkVisibleSomewhere();
        game.hud = h;
        if (border3d != null) { border3d.hud = h; border3d.invalidate(); }
    }

    boolean linkVisibleSomewhere() {
        return presentation != null || root.split != 0 || root.side || linkOverlay || panelOpen;
    }

    // ------------------------------------------------------------------ second display (presentation)

    void updatePresentation() {
        Display target = null;
        Display mine = getWindowManager().getDefaultDisplay();
        for (Display d : displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION))
            if (d.getDisplayId() != mine.getDisplayId()) { target = d; break; }
        secondDisplay = target != null;
        // SINGLE SCREEN (0.56): Link stays in the panel; LINK PANEL: OFF (0.58): nowhere
        if (!LayoutPick.mayPresent(prefs.getString("layout", LayoutPick.AUTO), linkOn(), prefs.getBoolean("useExternal", true))) target = null;
        if (presentation != null && (target == null || presentation.getDisplay().getDisplayId() != target.getDisplayId())) {
            ((ViewGroup) link.getParent()).removeView(link);
            presentation.dismiss();
            presentation = null;
            linkPane.addView(link, new FrameLayout.LayoutParams(-1, -1));
        }
        if (target != null && presentation == null) {
            try {
                presentation = new LinkPresentation(this, target);
                // Controller focus lock: the Link display's window can be touched but never takes input focus,
                // so tapping it doesn't steal the controller from the game (Android moves focus to the last
                // touched display otherwise).
                presentation.getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
                ((ViewGroup) link.getParent()).removeView(link);
                FrameLayout box = new FrameLayout(presentation.getContext());
                box.setBackgroundColor(0xFF000000);
                box.addView(link, new FrameLayout.LayoutParams(-1, -1));
                presentation.setContentView(box);
                presentation.show();
            } catch (Exception e) {
                presentation = null;
                if (link.getParent() == null) linkPane.addView(link, new FrameLayout.LayoutParams(-1, -1));
            }
        }
        root.requestLayout();
        setHud();
    }

    /** Presentation that hands any key or stick input it receives straight back to the game. */
    final class LinkPresentation extends Presentation {
        LinkPresentation(Context c, Display d) { super(c, d); }
        @Override public boolean dispatchKeyEvent(KeyEvent e) { return MainActivity.this.dispatchKeyEvent(e); }
        @Override public boolean dispatchGenericMotionEvent(MotionEvent e) {
            return (e.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                    ? MainActivity.this.dispatchGenericMotionEvent(e) : super.dispatchGenericMotionEvent(e);
        }
    }

    // ------------------------------------------------------------------ input

    // 0.57 (Dual Playbook 05 "Remapping" and "Combos"; Metroid Fusion Dual 0.12's, after Portrait of Ruin Dual 0.21-0.24 and
    // Secret of Mana Dual 0.23-0.29): every function remappable (Keymap), BACK never bound, the L3 combos, FAST FORWARD a
    // toggle, REWIND held, triggers read as axes counting as the L2 and R2 keys. SELECT+START opens the pause menu (Emu).

    /** The key just bound: its release and repeats are swallowed, and a second press within 250 ms (a pad sending a trigger
     *  as a key and as an axis) too, so it doesn't also work the menu. */
    int swallowCode = -1;
    long swallowUntil;
    /** One-shot functions (menu, panel, 3D, quick save and load, fast): the last press, for the 250 ms rule. */
    final long[] shotAt = new long[Keymap.COUNT];

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_MUTE)
            return super.dispatchKeyEvent(e);
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (code == swallowCode) {
            // held on after binding, its repeats mustn't work the menu either
            if (!down) { swallowCode = -1; return true; }
            if (e.getRepeatCount() > 0 || android.os.SystemClock.uptimeMillis() < swallowUntil) return true;
            swallowCode = -1;
        }
        if (isGamepad(e) && !usingPad) { usingPad = true; updatePadVisibility(); }
        if (rebindTarget >= 0 && menuOpen) {
            // the next key pressed is the row's; BACK (and Esc) cancel. The OK press that asked ends here too.
            if (down && e.getRepeatCount() == 0) {
                if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
                    rebindTarget = -1;
                    swallow(code);
                    evalMenu("window.onRebind&&onRebind(-1)");
                } else capture(code);
            }
            return true;
        }
        if (comboKey(code, down, e.getRepeatCount())) return true;
        int f = keys.function(code);
        if (menuOpen) {
            if (!down) return true;
            String nav = null;
            if (f == Keymap.UP) nav = "up"; else if (f == Keymap.DOWN) nav = "down";
            else if (f == Keymap.LEFT) nav = "left"; else if (f == Keymap.RIGHT) nav = "right";
            else if (f == (swapOk ? Keymap.B : Keymap.A) || f == Keymap.START || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_DPAD_CENTER) nav = "ok";
            else if (f == (swapOk ? Keymap.A : Keymap.B) || f == Keymap.MENU || code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) nav = "back";
            // 0.58: a held A or B counts once (a question answered by the press that asked it); the d-pad repeats
            if (nav != null) { if (e.getRepeatCount() == 0 || f >= Keymap.UP && f <= Keymap.RIGHT) evalMenu("window.pad&&pad('" + nav + "')"); return true; }
            return code == KeyEvent.KEYCODE_BACK || super.dispatchKeyEvent(e);
        }
        if (linkOverlay && (code == KeyEvent.KEYCODE_BACK || f == Keymap.MENU)) {
            if (down) { linkOverlay = false; root.requestLayout(); setHud(); }
            return true;
        }
        if (code == KeyEvent.KEYCODE_BACK) {   // never bound: the panel first (SINGLE SCREEN, 0.56), then the menu
            if (down) { if (panelOpen) setPanel(false, true); else openMenu(); }
            return true;
        }
        if (f < 0) return super.dispatchKeyEvent(e);
        act(f, down, e.getRepeatCount());
        return true;
    }

    void swallow(int code) { swallowCode = code; swallowUntil = android.os.SystemClock.uptimeMillis() + 250; }

    /** The key pressed while CONTROLLER BUTTONS waits: bound, saved, the page told (onRebind(-2): refused, a combo's key
     *  the same as the COMBO KEY). */
    void capture(int code) {
        int row = rebindTarget;
        rebindTarget = -1;
        if (row < 0) return;
        swallow(code);
        boolean ok = keys.assignRow(code, row);
        prefs.edit().putString("keyBinds", keys.save()).putString("comboBinds", keys.saveCombos()).apply();
        keyBits = 0; specialBits = 0;
        evalMenu("window.onRebind&&onRebind(" + (ok ? row : -2) + ")");
    }

    /** A function's key went down or up, in play. The NES's buttons and the turbos are held; REWIND is held; the 3D depth
     *  keys repeat; the rest act once a press. */
    void act(int f, boolean down, int repeat) {
        int bit = Nes.bit(f), special = Nes.special(f);
        if (bit != 0 || special != 0) {
            if (down) { keyBits |= bit; specialBits |= special; } else { keyBits &= ~bit; specialBits &= ~special; }
            return;
        }
        if (f == Keymap.REWIND) {
            if (repeat != 0 || down == rwKey) return;
            rwKey = down;
            if (down) rewindStart();
            return;
        }
        if (!down) return;
        if (f == Keymap.DEPTH_IN || f == Keymap.DEPTH_OUT) { changeDepth(f == Keymap.DEPTH_IN ? 4 : -4); return; }
        if (repeat != 0) return;
        // a pad may send a trigger as a key and as an axis for one press: a second within 250 ms is that
        long t = android.os.SystemClock.uptimeMillis();
        if (t - shotAt[f] < 250) return;
        shotAt[f] = t;
        switch (f) {
            case Keymap.MENU: openMenu(); break;
            case Keymap.PANEL:                                         // LINK PANEL (0.56): only where it slides in
                if (!linkOn()) gameOsd("LINK PANEL IS OFF"); else setPanel(!panelOpen, true);
                break;
            case Keymap.FAST: toggleFast(); break;
            case Keymap.VIEW3D: toggle3d(); break;
            case Keymap.SAVE: quickSave(); break;
            case Keymap.LOAD: quickLoad(); break;
            default:
        }
    }

    /** QUICK SAVE and QUICK LOAD: their own hidden quick.st, never a slot, and never asking; they say what they did (0.57). */
    void quickSave() {
        if (!started) return;
        emu.call(new Runnable() { public void run() { gameOsd(saveSlot("quick") ? "QUICK SAVED" : "SAVE FAILED"); } }, 0);
    }
    void quickLoad() {
        if (!started) return;
        emu.call(new Runnable() { public void run() {
            File f = new File(stateDir, "quick.st");
            gameOsd(!f.exists() ? "NO QUICK SAVE YET" : Native.stateLoad(f.getAbsolutePath()) == 0 ? "QUICK LOADED" : "LOAD FAILED");
        } }, 0);
    }

    // Combos (0.57): while the COMBO KEY is held, a combo's key does the combo instead of its own job, until it's let go. The
    // COMBO KEY's own job (L3 has none at first) is done when it's let go with no combo made; one that is a NES button goes
    // to the game as ever. Only in play: in the menu a combo's key or the COMBO KEY let go only ends what it began.
    boolean comboHeld, comboUsed;
    final java.util.HashSet<Integer> comboDown = new java.util.HashSet<Integer>();
    /** The last time each combo was made: a pad may send a trigger as a key and as an axis for one press. */
    final long[] comboAt = new long[Keymap.COMBO_NAMES.length];

    /** A key or trigger went down or up, out of a rebind: true if the combos took it. */
    boolean comboKey(int code, boolean down, int repeat) {
        if (!down && comboDown.remove(code)) {                // a combo's key let go: it did only its combo
            if (keys.comboOf(code) == Keymap.C_REWIND) rwCombo = false;
            return true;
        }
        int ck = keys.comboKey();
        if (menuOpen) {
            if (!down && code == ck) { comboHeld = false; rwCombo = false; }
            return false;
        }
        if (code == ck) {
            int f = keys.function(code);
            boolean nesKey = Keymap.gameButton(f);
            if (down) {
                if (repeat == 0) { comboHeld = true; comboUsed = false; }
                return !nesKey;               // a NES button goes to the game; any other job waits for the release
            }
            boolean tap = comboHeld && !comboUsed;
            comboHeld = false;
            rwCombo = false;                  // REWIND's combo ends with either key
            if (nesKey) return false;
            // its own job, as a press of it would do (REWIND is held, so it has none done on a release)
            if (tap && f >= 0 && f != Keymap.REWIND) { act(f, true, 0); act(f, false, 0); }
            return true;
        }
        if (comboHeld && down) {
            int c = keys.comboOf(code);
            if (c >= 0) {
                if (repeat == 0) { comboUsed = true; comboDown.add(code); combo(c); }
                return true;
            }
        }
        return false;
    }

    /** A combo made (Keymap.C_*). Slot 1 is the SAVE STATES page's first card, saved over without asking. */
    void combo(int c) {
        // REWIND is held: quick taps to go back a little must each count
        if (c == Keymap.C_REWIND) { if (started) { rwCombo = true; rewindStart(); } return; }
        long t = android.os.SystemClock.uptimeMillis();
        if (t - comboAt[c] < 250) return;
        comboAt[c] = t;
        if (!started) return;
        if (c == Keymap.C_FAST) toggleFast();
        else if (c == Keymap.C_SAVE1) emu.call(new Runnable() { public void run() { gameOsd(saveSlot("slot1") ? "SAVED TO SLOT 1" : "SAVE FAILED"); } }, 0);
        else if (c == Keymap.C_LOAD1) emu.call(new Runnable() { public void run() {
            File f = new File(stateDir, "slot1.st");
            gameOsd(!f.exists() ? "SLOT 1 IS EMPTY" : Native.stateLoad(f.getAbsolutePath()) == 0 ? "LOADED SLOT 1" : "LOAD FAILED");
        } }, 0);
    }

    /** Fast forward on or off (0.57; Secret of Mana Dual 0.29: "make FF hotkey a toggle not hold"; "Button combo should
     *  toggle it as well"). x3, sound off. */
    volatile boolean ffOn;
    void toggleFast() { setFast(!ffOn); }
    void setFast(boolean on) {
        if (!started || on == ffOn) return;
        ffOn = on;
        CrashReport.step(on ? "fast forward on" : "fast forward off");
        gameOsd(on ? "FAST FORWARD" : "NORMAL SPEED");
    }

    // REWIND (0.57, native/rewind.c): held by its key (CONTROLLER BUTTONS, none at first) or its combo (L3 & X). While
    // held, each frame goes one state back with no buttons and no sound; play goes on from there when it's let go.
    /** REWIND's history budget: about 17 minutes of play at ~270 bytes a frame (tests/rewind/rewind.sh). */
    static final int REWIND_MB = 16;
    volatile boolean rwKey, rwCombo;

    boolean rewindOn() { return prefs.getBoolean("rewind", true); }
    boolean rewinding() { return (rwKey || rwCombo) && started && !menuOpen && rewindOn(); }
    void rewindStart() { if (started) gameOsd(rewindOn() ? "REWIND" : "REWIND IS OFF"); }

    /** The menu opening and onPause let go of everything held (a key's up may never come). */
    void letGo() {
        comboHeld = false; rwKey = false; rwCombo = false; comboDown.clear();
        keyBits = 0; specialBits = 0; axisBits = 0;
    }

    private static boolean isGamepad(KeyEvent e) {
        int s = e.getSource();
        return (s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD || (s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                || (s & InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD && e.getDevice() != null && !e.getDevice().isVirtual();
    }

    private int lastNav;
    boolean l2, r2;

    @Override public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK || e.getAction() != MotionEvent.ACTION_MOVE)
            return super.dispatchGenericMotionEvent(e);
        if (!usingPad) { usingPad = true; updatePadVisibility(); }
        float x = e.getAxisValue(MotionEvent.AXIS_HAT_X), y = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
        float sx = e.getAxisValue(MotionEvent.AXIS_X), sy = e.getAxisValue(MotionEvent.AXIS_Y);
        if (Math.abs(sx) > Math.abs(x)) x = sx;
        if (Math.abs(sy) > Math.abs(y)) y = sy;
        int b = 0;
        if (x < -0.5f) b |= Nes.LEFT; else if (x > 0.5f) b |= Nes.RIGHT;
        if (y < -0.5f) b |= Nes.UP; else if (y > 0.5f) b |= Nes.DOWN;
        if (menuOpen) {
            if (b != lastNav && b != 0) {
                String nav = (b & Nes.UP) != 0 ? "up" : (b & Nes.DOWN) != 0 ? "down" : (b & Nes.LEFT) != 0 ? "left" : "right";
                evalMenu("window.pad&&pad('" + nav + "')");
            }
            lastNav = b;
            axisBits = 0;
        } else axisBits = b;
        // 0.57: most pads report L2 and R2 as axes: they do what the L2 and R2 keys are bound to (QUICK SAVE and QUICK LOAD
        // by default), the combos first (L3 & L2 loads slot 1).
        boolean nl2 = Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE)) > 0.5f;
        boolean nr2 = Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS)) > 0.5f;
        if (rebindTarget >= 0 && menuOpen) {
            if (nl2 && !l2) capture(KeyEvent.KEYCODE_BUTTON_L2);
            else if (nr2 && !r2) capture(KeyEvent.KEYCODE_BUTTON_R2);
        } else if (!menuOpen) {
            if (nl2 != l2) trigger(KeyEvent.KEYCODE_BUTTON_L2, nl2);
            if (nr2 != r2) trigger(KeyEvent.KEYCODE_BUTTON_R2, nr2);
        } else {
            // in the menu a trigger let go still ends a combo it made, or the COMBO KEY's hold
            if (l2 && !nl2) comboKey(KeyEvent.KEYCODE_BUTTON_L2, false, 0);
            if (r2 && !nr2) comboKey(KeyEvent.KEYCODE_BUTTON_R2, false, 0);
        }
        l2 = nl2; r2 = nr2;
        return true;
    }

    /** A trigger read as an axis went down or up: as its key would (the combos first). */
    void trigger(int code, boolean down) {
        if (comboKey(code, down, 0)) return;
        int f = keys.function(code);
        if (f >= 0) act(f, down, 0);
    }

    static final Keymap.Namer KEY_NAMER = new Keymap.Namer() {
        public String name(int code) { return KeyEvent.keyCodeToString(code).replace("KEYCODE_", "").replace('_', ' '); }
    };

    // ------------------------------------------------------------------ JS helpers

    void evalMenu(final String js) { ui.post(new Runnable() { public void run() { menu.evaluateJavascript(js, null); } }); }
    void evalLink(final String js) { ui.post(new Runnable() { public void run() { link.evaluateJavascript(js, null); } }); }

    String romB64(int off, int len) {
        byte[] r = gfx.rom;
        if (r == null || off < 0 || off + len > r.length) return "";
        return Base64.encodeToString(r, off, len, Base64.NO_WRAP);
    }

    JSONObject romInfo() throws Exception {
        JSONObject o = new JSONObject();
        o.put("present", romFile.exists());
        if (romFile.exists() && gfx.rom != null) {
            CRC32 crc = new CRC32();
            crc.update(gfx.rom, 16, gfx.rom.length - 16);
            o.put("ok", crc.getValue() == METROID_PRG_CRC);
            o.put("crc", Long.toHexString(crc.getValue()));
            o.put("name", prefs.getString("romName", "rom.nes"));
        }
        return o;
    }

    // ------------------------------------------------------------------ ROM picking

    void pickRom() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try { startActivityForResult(i, PICK_ROM); } catch (Exception e) {
            Intent g = new Intent(Intent.ACTION_GET_CONTENT); g.setType("*/*"); g.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(g, PICK_ROM);
        }
    }

    /** The picked file's own name (the picker's DISPLAY_NAME), else the last part of its address. */
    String displayName(Uri u) {
        android.database.Cursor c = null;
        try {
            c = getContentResolver().query(u, new String[] { android.provider.OpenableColumns.DISPLAY_NAME }, null, null, null);
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (Exception ignored) {} finally { if (c != null) c.close(); }
        String name = u.getLastPathSegment();
        if (name != null && name.contains("/")) name = name.substring(name.lastIndexOf('/') + 1);
        return name;
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == PICK_REPORT_DIR) { reportFolderPicked(res, data); return; }
        if (req != PICK_ROM || res != RESULT_OK || data == null || data.getData() == null) { evalMenu("window.refresh&&refresh()"); return; }
        Uri u = data.getData();
        // 0.56 (Dual Playbook 05 "Should be standard" 1, Mario 2 Dual's rule): a wrong file never replaces a good one.
        // The file is read and checked in memory (CRC32 past the 16-byte iNES header); only Metroid (USA) goes in as rom.nes.
        try {
            InputStream in = getContentResolver().openInputStream(u);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[65536]; int n; long total = 0;
            while ((n = in.read(buf)) > 0) { bo.write(buf, 0, n); total += n; if (total > 0x100000) break; }
            in.close();
            byte[] rom = bo.toByteArray();
            String msg = null;
            if (total < 16 + 0x20000 || total > 0x100000) msg = "NOT A METROID ROM";
            else {
                CRC32 crc = new CRC32();
                crc.update(rom, 16, rom.length - 16);
                CrashReport.step("ROM picked: " + total + " bytes, CRC32 past the header " + String.format("%08X", crc.getValue()));
                if (crc.getValue() != METROID_PRG_CRC) msg = "NOT METROID (USA)";
            }
            if (msg != null) {
                evalMenu("window.toast&&toast('" + msg + "')");
                evalMenu("window.refresh&&refresh()");
                return;
            }
            File tmp = new File(getFilesDir(), "rom.tmp");
            OutputStream out = new FileOutputStream(tmp);
            out.write(rom); out.close();
            if (!tmp.renameTo(romFile)) { romFile.delete(); if (!tmp.renameTo(romFile)) throw new java.io.IOException("rename"); }
            String name = displayName(u);
            prefs.edit().putString("romName", name == null ? "rom.nes" : name).putString("romUri", u.toString()).apply();
            gfx.load(romFile); r3d.rom = gfx.rom;
            pad.invalidate();
            evalLink("window.onRom&&onRom()");
        } catch (Exception e) {
            CrashReport.step("ROM not read", e);
            evalMenu("window.toast&&toast('COULD NOT READ FILE')");
        }
        evalMenu("window.refresh&&refresh()");
    }

    // ------------------------------------------------------------------ bridges

    /** Bridge for the launcher / pause menu page (assets/menu). */
    final class Host {
        @JavascriptInterface public String info() {
            try {
                JSONObject o = new JSONObject();
                o.put("version", VERSION);
                o.put("mode", started ? "pause" : "launcher");
                o.put("rom", romInfo());
                o.put("auto", new File(stateDir, "auto.st").exists());
                o.put("undo", started && undoReady && new File(stateDir, "undo.st").exists());
                JSONObject s = new JSONObject();
                s.put("aspect", prefs.getString("aspect", "4:3"));
                s.put("bezels", prefs.getBoolean("bezels", true));
                s.put("integer", prefs.getBoolean("integer", false));
                s.put("palette", prefs.getString("palette", "default"));
                s.put("touch", prefs.getString("touch", "auto"));
                s.put("padOpacity", prefs.getInt("padOpacity", 70));
                s.put("split", prefs.getString("split", "auto"));
                s.put("swap", prefs.getBoolean("swap", false));
                s.put("gap", prefs.getInt("gap", 0));
                s.put("side", prefs.getBoolean("side", false));
                s.put("useExternal", prefs.getBoolean("useExternal", true));
                s.put("layout", LayoutPick.pick(prefs.getString("layout", LayoutPick.AUTO)));      // 0.56; AUTO 0.58
                s.put("linkOn", linkOn());                                  // 0.58
                s.put("smooth", prefs.getBoolean("smooth", false));
                s.put("skipLauncher", prefs.getBoolean("skipLauncher", false));
                s.put("audio", prefs.getBoolean("audio", true));
                s.put("overclock", prefs.getBoolean("overclock", true));
                s.put("rewind", prefs.getBoolean("rewind", true));          // 0.57
                s.put("music", prefs.getBoolean("music", true));
                s.put("stats", prefs.getBoolean("stats", false));
                s.put("dev3d", prefs.getBoolean("dev3d", false));
                s.put("cam3d", prefs.getString("cam3d", "tilt"));
                s.put("depth3d", prefs.getInt("depth3d", 16));
                s.put("back3d", prefs.getString("back3d", "near"));
                s.put("cave3d", prefs.getBoolean("cave3d", true));
                s.put("light3d", prefs.getBoolean("light3d", true));
                s.put("border3d", prefs.getBoolean("border3d", true));
                s.put("wide3d", prefs.getBoolean("wide3d", true));
                s.put("swapOk", prefs.getBoolean("swapOk", false));
                s.put("devUnlock", prefs.getBoolean("devUnlock", false));
                s.put("codeEnergy", prefs.getBoolean("codeEnergy", false));
                s.put("codeMissiles", prefs.getBoolean("codeMissiles", false));
                o.put("settings", s);
                o.put("devUsed", devUsed);
                o.put("screens", root.describe());
                o.put("linkShown", linkVisibleSomewhere());
                o.put("single", singleScreen());
                JSONArray slots = new JSONArray();
                for (int i = 1; i <= SLOTS; i++) {
                    File f = new File(stateDir, "slot" + i + ".st");
                    JSONObject sl = new JSONObject();
                    sl.put("n", i);
                    sl.put("time", f.exists() ? f.lastModified() : 0);
                    slots.put(sl);
                }
                o.put("slots", slots);
                o.put("ra", raJson());                                   // 0.50
                return o.toString();
            } catch (Exception e) { return "{}"; }
        }
        // RetroAchievements (0.50): ON / OFF, the login box (the password never comes to the page), log out; the
        // ACHIEVEMENTS page's list (Ra.achievementsJson), or "null"
        @JavascriptInterface public void raOn(final boolean on) { ui.post(new Runnable() { public void run() { ra.setOn(on); } }); }
        @JavascriptInterface public void raLogin() { ui.post(new Runnable() { public void run() { showRaLogin(); } }); }
        @JavascriptInterface public void raLogout() { ui.post(new Runnable() { public void run() { ra.logout(); } }); }
        @JavascriptInterface public String raList() { return ra == null ? "null" : ra.achievementsJson(); }
        @JavascriptInterface public String font() { return romB64(Nes.ROM_FONT, 0x400); }
        @JavascriptInterface public String rom(int off, int len) { return romB64(off, len); }
        @JavascriptInterface public void pickRom() { ui.post(new Runnable() { public void run() { MainActivity.this.pickRom(); } }); }
        @JavascriptInterface public void start(final boolean cont) { ui.post(new Runnable() { public void run() { startGame(cont); } }); }
        @JavascriptInterface public void resume() { ui.post(new Runnable() { public void run() { if (started) closeMenu(); } }); }
        @JavascriptInterface public void reset() {
            emu.call(new Runnable() { public void run() { Native.reset(); } }, 1000);
            ui.post(new Runnable() { public void run() { closeMenu(); } });
        }
        @JavascriptInterface public boolean save(final int slot) {
            final boolean[] ok = { false };
            emu.call(new Runnable() { public void run() { ok[0] = saveSlot("slot" + slot); } }, 3000);
            return ok[0];
        }
        @JavascriptInterface public boolean load(final int slot) {
            final File f = new File(stateDir, "slot" + slot + ".st");
            if (!f.exists()) return false;
            final boolean[] ok = { false };
            if (!started) {
                ui.post(new Runnable() { public void run() {
                    startGame(false);                    // the launcher: the game starts from that slot
                    final boolean[] ok2 = { false };
                    emu.call(new Runnable() { public void run() { ok2[0] = Native.stateLoad(f.getAbsolutePath()) == 0; } }, 3000);
                    gameOsd(ok2[0] ? "LOADED SLOT " + slot : "LOAD FAILED");
                } });
                return true;
            }
            emu.call(new Runnable() { public void run() { ok[0] = loadKeepingUndo(f); } }, 3000);
            if (ok[0]) ui.post(new Runnable() { public void run() { closeMenu(); gameOsd("LOADED SLOT " + slot); } });
            return ok[0];
        }
        /** Back to the play from before the last load (UNDO LOAD, once). */
        @JavascriptInterface public boolean undoLoad() {
            final File f = new File(stateDir, "undo.st");
            if (!started || !undoReady || !f.exists()) return false;
            final boolean[] ok = { false };
            emu.call(new Runnable() { public void run() { ok[0] = Native.stateLoad(f.getAbsolutePath()) == 0; } }, 3000);
            if (ok[0]) { undoReady = false; ui.post(new Runnable() { public void run() { closeMenu(); gameOsd("LOAD UNDONE"); } }); }
            return ok[0];
        }
        @JavascriptInterface public String thumb(int slot) { return slotThumb(slot); }
        @JavascriptInterface public void quit() { ui.post(new Runnable() { public void run() { quitToLauncher(); } }); }
        @JavascriptInterface public void exit() { ui.post(new Runnable() { public void run() { finish(); } }); }
        @JavascriptInterface public void set(final String k, final String v) {
            ui.post(new Runnable() { public void run() {
                SharedPreferences.Editor ed = prefs.edit();
                if (v.equals("true") || v.equals("false")) ed.putBoolean(k, v.equals("true"));
                else if (k.equals("padOpacity") || k.equals("gap") || k.equals("depth3d")) ed.putInt(k, Integer.parseInt(v));
                else ed.putString(k, v);
                ed.apply();
                CrashReport.step("setting " + k + " = " + v);
                if (k.equals("palette")) Native.setPalette(v);
                if (k.equals("overclock")) Native.setOverclock(v.equals("true"));
                if (k.equals("rewind")) {                                   // 0.57: OFF frees the history
                    final boolean on = v.equals("true"), fast = ffOn;
                    emu.call(new Runnable() { public void run() { Native.rewindSet(on, REWIND_MB, fast ? 3 : 1); } }, 0);
                }
                if (k.equals("touch")) usingPad = hasPad;
                if (k.equals("linkOn") && v.equals("false")) linkOverlay = false;
                if (k.equals("useExternal") || k.equals("layout") || k.equals("linkOn")) updatePresentation();
                if (k.equals("layout") || k.equals("linkOn")) setPanel(false, false);
                applySettings();
                setHud();
            } });
        }
        /** LINK PANEL's rows and SIGNED CARDS' DELETE (0.58): what the menu changed in the Link page's own store, as JSON. */
        @JavascriptInterface public void tellLink(String json) {
            try { evalLink("window.onMenu&&onMenu(" + new JSONObject(json).toString() + ")"); } catch (Exception e) { CrashReport.step("tellLink", e); }
        }
        /** CONTROLLER BUTTONS (0.57): every function, then the COMBO KEY and the combos (Keymap.describe). */
        @JavascriptInterface public String binds() { return keys.describe(Nes.BUTTON_NAMES, KEY_NAMER); }
        @JavascriptInterface public String dev(String what) { return prefs.getBoolean("devUnlock", false) ? devAction(what) : "LOCKED"; }
        @JavascriptInterface public void rebind(int idx) { rebindTarget = idx; }
        @JavascriptInterface public void cancelRebind() { rebindTarget = -1; }
        /** BACK TO DEFAULTS: the buttons and the combos. */
        @JavascriptInterface public void resetBinds() {
            keys.defaults();
            prefs.edit().remove("keyBinds").remove("comboBinds").apply();
        }
        @JavascriptInterface public void showLink(final boolean on) {
            ui.post(new Runnable() { public void run() {
                if (on && !linkOn()) return;
                if (singleScreen()) {                   // the slide-in panel (0.56): Pause > LINK PANEL
                    if (on) closeMenu();
                    setPanel(on, true);
                    return;
                }
                linkOverlay = on;
                root.requestLayout();
                setHud();
                if (on) closeMenu();
            } });
        }
    }

    /** Bridge for the Link page (assets/link). Same idea as the Link apps' window.Native, answered from emulator RAM. */
    final class LinkBridge {
        @JavascriptInterface public String version() { return VERSION; }
        @JavascriptInterface public boolean dual() { return true; }
        @JavascriptInterface public boolean running() { return started && Native.peek(0) >= 0; }
        @JavascriptInterface public String mem(String spec) { return started ? Native.mem(spec) : ""; }
        @JavascriptInterface public String pal() { return started ? emu.palHex : ""; }
        @JavascriptInterface public String rom(int off, int len) { return romB64(off, len); }
        /** Live sprite pattern table ($0000-$0FFF), refreshed about once a second while playing. */
        @JavascriptInterface public String chr() { return started ? emu.chrB64 : ""; }
        @JavascriptInterface public boolean overlay() { return linkOverlay; }
        /** SINGLE SCREEN (0.56): the page is in the slide-in panel. */
        @JavascriptInterface public boolean panelOn() { return singleScreen(); }
        /** The Link tour (0.56) waits while the game is paused (the pause menu, the launcher) and starts only while the page shows. */
        @JavascriptInterface public boolean paused() { return !started || menuOpen || !resumed; }
        @JavascriptInterface public boolean visible() { return linkVisibleSomewhere(); }
        @JavascriptInterface public void panel(final boolean open) {
            ui.post(new Runnable() { public void run() { setPanel(open, true); } });
        }
        @JavascriptInterface public void close() {
            ui.post(new Runnable() { public void run() { linkOverlay = false; root.requestLayout(); setHud(); } });
        }
        @JavascriptInterface public boolean devUsed() { return devUsed; }
        /** Save state slots 1-4, same files as the pause menu's SAVE/LOAD STATE. */
        @JavascriptInterface public String slots() {
            try {
                JSONArray a = new JSONArray();
                for (int i = 1; i <= SLOTS; i++) {
                    File f = new File(stateDir, "slot" + i + ".st");
                    JSONObject o = new JSONObject(); o.put("n", i); o.put("time", f.exists() ? f.lastModified() : 0); a.put(o);
                }
                return a.toString();
            } catch (Exception e) { return "[]"; }
        }
        @JavascriptInterface public boolean saveSlot(final int n) {
            if (!started || n < 1 || n > SLOTS) return false;
            final boolean[] ok = { false };
            emu.call(new Runnable() { public void run() { ok[0] = MainActivity.this.saveSlot("slot" + n); } }, 3000);
            return ok[0];
        }
        @JavascriptInterface public String thumb(int n) { return slotThumb(n); }
        @JavascriptInterface public boolean loadSlot(final int n) {
            final File f = new File(stateDir, "slot" + n + ".st");
            if (!started || !f.exists()) return false;
            final boolean[] ok = { false };
            emu.call(new Runnable() { public void run() { ok[0] = loadKeepingUndo(f); } }, 3000);
            if (ok[0]) ui.post(new Runnable() { public void run() {
                gameOsd("LOADED SLOT " + n);
                if (linkOverlay) { linkOverlay = false; root.requestLayout(); setHud(); }     // a load closes the Link sheet
                if (panelOpen) setPanel(false, true);                                          // and the panel (0.56)
            } });
            return ok[0];
        }
        @JavascriptInterface public String settings3d() { return MainActivity.this.settings3d(); }
        @JavascriptInterface public void set3d(final String k, final String v) {
            ui.post(new Runnable() { public void run() { MainActivity.this.set3d(k, v); } });
        }
        @JavascriptInterface public void menu() { ui.post(new Runnable() { public void run() { if (started) openMenu(); } }); }
    }

    // ------------------------------------------------------------------ emulation thread

    final class Emu extends Thread {
        private final Object pauseLock = new Object();
        private volatile boolean paused = true, quit;
        private final ConcurrentLinkedQueue<Runnable> jobs = new ConcurrentLinkedQueue<Runnable>();
        private final Bitmap[] bufs = new Bitmap[3];
        private int bufIdx, fw, fh;
        private Bitmap last;
        private final ByteBuffer px = ByteBuffer.allocateDirect(256 * 240 * 2).order(ByteOrder.nativeOrder());
        private final short[] samples = new short[8192];
        private AudioOut audio;
        final VSync vsync = new VSync();
        volatile String stats = "";
        private final byte[] ppu = new byte[0x4000];
        private final byte[] snap = new byte[Renderer3D.SNAP];
        // Every frame the core runs (the 3D view on or not): the scroll, kept a frame. The game draws its enemies before it scrolls,
        // so their sprites stand where the frame before's scroll put them (0.54, Renderer3D's enemies past the screen).
        private final byte[] tCur = new byte[3], tPrev = new byte[3];
        private int tN;
        private void scrollTick() {
            System.arraycopy(tCur, 0, tPrev, 0, 3);
            tCur[0] = (byte) Native.peek(0xFC); tCur[1] = (byte) Native.peek(0xFD); tCur[2] = (byte) Native.peek(0xFF);
            if (tN < 2) tN++;
        }
        volatile String palHex = "", chrB64 = "";
        private long frame;
        private boolean firstPicture;
        private boolean selStartHeld;                // SELECT+START opened the menu and are still held (0.57)
        private boolean rwFast, rwWas;               // the states taken every third frame (fast); REWIND held last refresh
        private String rwMsg = "";
        private long rwMsgAt;
        private int lastArea = -1, themeSamples;
        private final java.util.HashMap<Integer, BezelTheme> areaThemes = new java.util.HashMap<Integer, BezelTheme>(),
                candidates = new java.util.HashMap<Integer, BezelTheme>();
        private final java.util.HashMap<Integer, Integer> tally = new java.util.HashMap<Integer, Integer>();

        Emu() { super("emu"); }

        void setPaused(boolean p) {
            paused = p;
            if (p) vsync.stop(); else vsync.start();
            final AudioOut a = audio;
            if (a != null) { if (p) a.pause(); else { a.resync(); a.play(); } }
            synchronized (pauseLock) { pauseLock.notifyAll(); }
        }

        void quit() { quit = true; setPaused(true); }

        /** Runs r on this thread between frames, waiting up to timeoutMs for it to finish. */
        void call(final Runnable r, long timeoutMs) {
            final Object done = new Object();
            final boolean[] fin = { false };
            jobs.add(new Runnable() { public void run() {
                try { r.run(); } finally { synchronized (done) { fin[0] = true; done.notifyAll(); } }
            } });
            synchronized (pauseLock) { pauseLock.notifyAll(); }
            if (timeoutMs <= 0 || Thread.currentThread() == this) return;
            long end = System.currentTimeMillis() + timeoutMs;
            synchronized (done) {
                while (!fin[0]) {
                    long left = end - System.currentTimeMillis();
                    if (left <= 0) break;
                    try { done.wait(left); } catch (InterruptedException e) { break; }
                }
            }
        }

        void newSession() {
            frame = 0; lastArea = -1;
            game.theme = null;
            double rate = Native.rate();
            if (audio != null) { audio.release(); audio = null; }
            firstPicture = true;
            // 0.56 (Dual Playbook 15 rule 8): a refused AudioTrack is a line in the trail and no sound, not a closed app
            int hz = (int) Math.round(rate > 0 ? rate : 48000);
            CrashReport.step("starting the sound at " + hz + " Hz");
            try { audio = new AudioOut(hz); CrashReport.step("sound: buffer " + audio.bufFrames + " frames"); }
            catch (Throwable e) { audio = null; CrashReport.step("NO SOUND: the device refused the audio track", e); }
            if (!paused && audio != null) audio.play();
        }

        Bitmap lastFrame() { return last; }

        /*
         * Pacing: one emulated frame per display refresh (or per N refreshes on 120/144 Hz screens) when the
         * display is within 2% of the NES rate, so every frame is shown exactly once. Otherwise (e.g. 90 Hz) an
         * accumulator decides how many frames to run on each refresh. Audio is resampled to follow (AudioOut).
         * Without vsync ticks (window hidden) it falls back to a timer.
         */
        @Override public void run() {
            long seen = 0, next = System.nanoTime(), statT = System.nanoTime();
            double acc = 0;
            int statFrames = 0, vsyncsSinceRun = 0;
            while (!quit) {
                Runnable j;
                while ((j = jobs.poll()) != null) j.run();
                if (paused || !started) {
                    synchronized (pauseLock) {
                        if ((paused || !started) && jobs.isEmpty() && !quit) {
                            try { pauseLock.wait(200); } catch (InterruptedException ignored) {}
                        }
                    }
                    seen = vsync.count(); next = System.nanoTime(); acc = 0;
                    continue;
                }
                double coreFps = Native.fps(); if (coreFps <= 0) coreFps = 60.0988;
                double hz = vsync.hz();
                int runs;
                double effFps;
                long v = vsync.waitAfter(seen, 50);
                if (v < 0) {                                    // no vsync: timer pacing
                    next += (long) (1e9 / coreFps);
                    long wait = next - System.nanoTime();
                    if (wait > 0) { try { Thread.sleep(wait / 1000000, (int) (wait % 1000000)); } catch (InterruptedException ignored) {} }
                    else if (wait < -100000000) next = System.nanoTime();
                    runs = 1; effFps = coreFps;
                } else {
                    long ticks = Math.min(v - seen, 4);
                    seen = v;
                    next = System.nanoTime();
                    int m = (int) Math.round(hz / coreFps);
                    if (m >= 1 && Math.abs(hz / m - coreFps) / coreFps < 0.02) {
                        vsyncsSinceRun += ticks;
                        runs = vsyncsSinceRun / m;              // normally 1; 2 after a missed refresh
                        vsyncsSinceRun -= runs * m;
                        effFps = hz / m;
                    } else {
                        acc += ticks * coreFps / hz;
                        runs = (int) acc; acc -= runs;
                        effFps = coreFps;
                    }
                    if (runs > 2) runs = 2;
                }
                if (runs == 0) continue;
                boolean rew = rewinding();
                boolean fast = !rew && ffOn;                    // FAST FORWARD (0.57: a toggle)
                if (fast) runs *= 3;
                // REWIND: while fast, a state every third frame, so a refresh's three frames take one
                if (fast != rwFast) { rwFast = fast; Native.rewindEvery(fast ? 3 : 1); }
                if (rew != rwWas) { rwWas = rew; rwMsg = ""; }
                boolean audioOn = prefs.getBoolean("audio", true);
                int r = 0;
                for (int i = 0; i < runs; i++) {
                    if (rew) {                                  // a step back (rewind.c), drawn by a frame with no buttons
                        int s = Native.rewindStep();
                        if (s < 0) break;                       // nothing kept yet (just loaded)
                        int rr = Native.runFrame(0, px);
                        scrollTick();
                        if (rr != 0) r = rr;
                        frame++;
                        Native.audio(samples);                  // no sound going back
                        String m = s == 0 ? "NO FURTHER BACK" : "REWIND";
                        if (!m.equals(rwMsg) || frame - rwMsgAt >= 60) { rwMsg = m; rwMsgAt = frame; gameOsd(m); }
                        continue;
                    }
                    int turbo = ((frame >> 1) & 1) == 0 ? 0 : ((specialBits & 1) != 0 ? Nes.B : 0) | ((specialBits & 2) != 0 ? Nes.A : 0);
                    int bits = keyBits | axisBits | pad.bits | turbo;
                    // SELECT+START (0.57, Dual Playbook 05 "Opening the menu"): the pause menu, once per press; while they're
                    // still held the game sees neither
                    boolean both = (bits & (Nes.SELECT | Nes.START)) == (Nes.SELECT | Nes.START);
                    if (both && !selStartHeld) {
                        selStartHeld = true;
                        ui.post(new Runnable() { public void run() { if (started) openMenu(); } });
                        break;
                    }
                    if (!both) selStartHeld = false;
                    if (both) bits &= ~(Nes.SELECT | Nes.START);
                    int rr = Native.runFrame(bits, px);
                    scrollTick();
                    if (codeEnergy || codeMissiles || codeInvincible) applyCodes();
                    if (rr != 0) r = rr;
                    frame++;
                    int n = Native.audio(samples);
                    if (!fast && audioOn && audio != null) audio.write(samples, n, coreFps / effFps);
                    if (frame % 20 == 0) sampleTheme();
                }
                if (r != 0) publish(r >> 16, r & 0xFFFF);
                if (view3d) {
                    Native.snapshot(snap);
                    for (int i = 0; i < 0x60; i++) snap[Renderer3D.WR + i] = (byte) Native.peek(0x6AF4 + i);   // the enemy slots (0.54)
                    System.arraycopy(tPrev, 0, snap, Renderer3D.PRV, 3); snap[Renderer3D.PRV + 3] = (byte) (tN > 1 ? 1 : 0);
                    r3d.submit(snap); glView.requestRender();
                }
                statFrames += runs;
                long now = System.nanoTime();
                if (now - statT >= 1000000000L) {
                    stats = String.format("%.1f FPS  %.0f HZ  AUD %d%%", statFrames * 1e9 / (now - statT), hz,
                            audio != null ? (int) (audio.fill * 100) : 0);
                    statFrames = 0; statT = now;
                    if (game.showStats) game.postInvalidate();
                }
            }
            if (audio != null) audio.release();
            vsync.stop();
        }

        private void publish(int w, int h) {
            Bitmap b = bufs[bufIdx];
            if (b == null || fw != w || fh != h) {
                fw = w; fh = h;
                for (int i = 0; i < 3; i++) bufs[i] = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
                b = bufs[bufIdx];
            }
            px.rewind();
            b.copyPixelsFromBuffer(px);
            synchronized (game.lock) { game.frame = b; }
            if (firstPicture) { firstPicture = false; CrashReport.step("first picture " + w + " x " + h + " in a " + game.getWidth() + " x " + game.getHeight() + " view"); }
            last = b;
            bufIdx = (bufIdx + 1) % 3;
            game.postInvalidateOnAnimation();
        }

        private void sampleTheme() {
            Native.ppu(ppu);
            StringBuilder sb = new StringBuilder(64);
            for (int i = 0; i < 32; i++) sb.append(String.format("%02x", ppu[0x3F00 + i] & 255));
            palHex = sb.toString();
            if (!Nes.inGame()) return;
            if (frame % 60 == 0) chrB64 = Base64.encodeToString(ppu, 0, 0x1000, Base64.NO_WRAP);
            int area = Native.peek(Nes.IN_AREA) & 15;
            // One border theme per area: sample the first ~4 seconds in an area, lock in the most frequent pick and
            // reuse it whenever the player returns, so the border no longer changes from room to room.
            BezelTheme locked = areaThemes.get(area);
            if (locked != null) { showTheme(locked); return; }
            if (area != lastArea) { lastArea = area; tally.clear(); candidates.clear(); themeSamples = 0; }
            BezelTheme t = BezelTheme.build(ppu, area);
            if (t == null) return;
            Integer n = tally.get(t.key);
            tally.put(t.key, n == null ? 1 : n + 1);
            if (!candidates.containsKey(t.key)) candidates.put(t.key, t);
            BezelTheme cur = game.theme;
            if (cur == null || cur.area != area) showTheme(t);         // something area-appropriate right away
            if (++themeSamples >= 12) {
                int bestKey = t.key, bestN = -1;
                for (java.util.Map.Entry<Integer, Integer> e : tally.entrySet())
                    if (e.getValue() > bestN) { bestN = e.getValue(); bestKey = e.getKey(); }
                BezelTheme best = candidates.get(bestKey);
                areaThemes.put(area, best);
                showTheme(best);
            }
        }

        private void showTheme(BezelTheme t) {
            if (game.theme == t) return;
            game.theme = t;
            game.postInvalidate();
            border3d.postInvalidate();
        }
    }

    static String md5(byte[] b) {
        try {
            MessageDigest d = MessageDigest.getInstance("MD5");
            StringBuilder sb = new StringBuilder();
            for (byte x : d.digest(b)) sb.append(String.format("%02x", x & 255));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    Rect hingeRect() { return root.hinge; }

    // ------------------------------------------------------------------ RetroAchievements (0.50, softcore only)
    // The user: "add softcore RA support following the playbook" (Dual Playbook 13; Wario Land 2 Dual 0.15's way):
    // Ra.java drives native/ra.c (the login, the set at each game, the network, the messages); this gives it the native
    // calls, the preferences and the messages, and the login box. The frames are runFrame's own (nesjni.c), and
    // progress goes beside each state there ("<state>.ra").

    Ra ra;
    /** The Activity is in front (rc_client's pings and retries run from raTick while not in play). */
    volatile boolean resumed;

    /** The ROM in play: the Dual takes one ROM, so its file is enough (a new pick gets a new time), and a set isn't
     *  fetched again for the same file. */
    String romKey() { return romFile.length() + ":" + romFile.lastModified(); }

    final Ra.Core raCore = new Ra.Core() {
        public boolean init() { return Native.raInit(); }
        public void login(byte[] u, byte[] s, boolean token) { Native.raLogin(u, s, token); }
        public void logout() { Native.raLogout(); }
        public void load(String rom) { Native.raLoad(rom); }
        public void unload() { Native.raUnload(); }
        public void reset() { Native.raReset(); }
        public void idle() { Native.raIdle(); }
        public String[] next(int ms) { return Native.raNext(ms); }
        public void reply(int id, int status, byte[] body) { Native.raReply(id, status, body); }
        public byte[] poll() { return Native.raPoll(); }
        public byte[] user() { return Native.raUser(); }
        public byte[] game() { return Native.raGame(); }
        public byte[] list() { return Native.raList(); }
        public String agentClause() { return Native.raUserAgent(); }
    };

    final Ra.Store raStore = new Ra.Store() {
        public boolean flag(String k) { return prefs.getBoolean(k, false); }
        public void flag(String k, boolean v) { prefs.edit().putBoolean(k, v).apply(); }
        public String str(String k) { return prefs.getString(k, null); }
        public void str(String k, String v) {
            if (v == null) prefs.edit().remove(k).apply(); else prefs.edit().putString(k, v).apply();
        }
    };

    final Ra.Ui raUi = new Ra.Ui() {
        /** Cards over the game: only while a game runs (the menu says the rest). In 3D the overlay draws them. */
        public void card(String head, String title, String desc, String image) { if (started) game.showCard(head, title, desc, image); }
        public void say(String m) { evalMenu("window.say&&say(" + JSONObject.quote(Ra.plain(m).toUpperCase(java.util.Locale.ROOT)) + ")"); }
        public void refresh() { evalMenu("window.refresh&&refresh()"); }
    };

    /** Five times a second, the events as messages; once a second rc_client's pings and retries while no frames run
     *  (the menu, paused, the launcher, the app behind another). */
    int raTicks;
    final Runnable raTick = new Runnable() { public void run() {
        ra.pump();
        if (++raTicks % 5 == 0 && !(started && !menuOpen && resumed)) ra.idle();
        ui.postDelayed(this, 200);
    } };

    android.app.AlertDialog raDialog;

    /** SETTINGS > RETROACHIEVEMENTS > LOG IN: the player's RetroAchievements.org name and password, typed here (the
     *  password field never reaches the menu page). The password goes to Ra.login once and the field is cleared. */
    void showRaLogin() {
        if (raDialog != null) return;
        float dp = getResources().getDisplayMetrics().density;
        int padPx = (int) (20 * dp);
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setPadding(padPx, padPx / 2, padPx, 0);
        android.widget.TextView note = new android.widget.TextView(this);
        note.setText("Your RetroAchievements.org account. The password is sent once, to retroachievements.org, and "
                + "not kept: the app keeps the login token it gets back. Softcore only.");
        note.setPadding(0, 0, 0, padPx / 2);
        final android.widget.EditText name = new android.widget.EditText(this);
        name.setHint("User name");
        name.setSingleLine(true);
        name.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        if (android.os.Build.VERSION.SDK_INT >= 26) name.setAutofillHints(View.AUTOFILL_HINT_USERNAME);
        name.setText(ra.savedName());
        final android.widget.EditText pass = new android.widget.EditText(this);
        pass.setHint("Password");
        pass.setSingleLine(true);
        pass.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (android.os.Build.VERSION.SDK_INT >= 26) pass.setAutofillHints(View.AUTOFILL_HINT_PASSWORD);
        box.addView(note);
        box.addView(name);
        box.addView(pass);
        final android.app.AlertDialog d = new android.app.AlertDialog.Builder(this,
                android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("RetroAchievements")
                .setView(box)
                .setPositiveButton("Log in", null)
                .setNegativeButton("Cancel", null)
                .create();
        d.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            public void onShow(android.content.DialogInterface di) {
                d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        String n = name.getText().toString().trim();
                        android.text.Editable e = pass.getText();
                        if (n.isEmpty() || e.length() == 0) return;
                        char[] pw = new char[e.length()];
                        e.getChars(0, e.length(), pw, 0);
                        e.clear();
                        ra.login(n, pw);   // wipes pw
                        d.dismiss();
                    }
                });
                (name.length() == 0 ? name : pass).requestFocus();
            }
        });
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface di) {
                pass.getText().clear();
                raDialog = null;
                immersive();
                if (menuOpen) menu.requestFocus();
            }
        });
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        raDialog = d;
        d.show();
    }

    /** The menu's view of RetroAchievements (Host.info's "ra"), its text in the game's letters (Ra.plain). Any thread. */
    JSONObject raJson() throws Exception {
        JSONObject r = new JSONObject();
        if (ra == null) return r;
        r.put("on", ra.on());
        String[] u = ra.userInfo();
        r.put("user", u != null ? Ra.plain(u[0]) : "");
        r.put("points", u != null ? u[1] : "");
        r.put("saved", Ra.plain(ra.savedName()));
        r.put("state", ra.user == Ra.USER_LOGGING_IN ? "busy" : ra.user == Ra.USER_FAILED ? "failed"
                : ra.user == Ra.USER_IN ? "in" : "none");
        r.put("err", Ra.plain(ra.userErr));
        String[] g = ra.gameInfo();
        if (g != null) { r.put("game", Ra.plain(g[0])); r.put("unlocked", g[1]); r.put("total", g[2]); }
        r.put("loading", ra.game == Ra.GAME_LOADING);
        r.put("noSet", ra.game == Ra.GAME_NO_SET);
        r.put("gameErr", ra.game == Ra.GAME_FAILED ? Ra.plain(ra.gameErr) : "");
        return r;
    }
}
