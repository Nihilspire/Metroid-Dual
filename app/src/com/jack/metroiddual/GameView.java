package com.jack.metroiddual;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Draws the NES picture, plus area-themed borders in the space a 4:3 picture leaves on 16:9 screens. */
final class GameView extends View {
    final Object lock = new Object();
    Bitmap frame;                       // written by the emulation thread under lock
    String aspect = "4:3";              // "4:3" (8:7 pixels), "pixel" (square pixels), "stretch"
    boolean bezels = true, hud = true, integer = false, showStats = false, smooth = false;   // smooth: SMOOTH PICTURE (0.58)
    MainActivity host;
    volatile BezelTheme theme;
    /** Overlay mode (3D view): borders only, drawn over the GL view with a hole where the picture is. */
    GameView source;
    volatile String osd = "";
    volatile long osdUntil;
    RomGfx gfx;

    private final Paint pix = new Paint(), fill = new Paint();
    private final Rect src = new Rect();
    final RectF dst = new RectF();
    private BezelTheme shaderFor;
    private BitmapShader shader;
    private final Matrix m = new Matrix();
    private int hudTick;
    private String hudArea = "", hudTime = "";
    private int hudEn, hudTanks, hudFull, hudMs, hudMaxMs, hudEsc = -1, hudFrame;
    private boolean hudInGame;
    private long hudTicks = -1;

    GameView(Context c) {
        super(c);
        pix.setFilterBitmap(false);
        pix.setDither(false);
        setBackgroundColor(0xFF000000);
    }

    void layoutGame(int w, int h) {
        float W = getWidth(), H = getHeight();
        if (W <= 0 || H <= 0) return;
        if (aspect.equals("stretch")) { dst.set(0, 0, W, H); return; }
        float dispW = aspect.equals("pixel") ? w : w * 8f / 7f;
        float s = Math.min(W / dispW, H / (float) h);
        if (integer && s >= 1) {
            float si = (float) Math.floor(Math.min(W / w, H / (float) h));
            if (aspect.equals("pixel") && si >= 1) s = si;
        }
        float gw = dispW * s, gh = h * s;
        float x = (W - gw) / 2f, y = (H - gh) / 2f;
        dst.set(Math.round(x), Math.round(y), Math.round(x + gw), Math.round(y + gh));
    }

    @Override protected void onDraw(Canvas c) {
        if (source != null) { drawOverlay(c); return; }
        Bitmap f;
        float px;
        synchronized (lock) {
            f = frame;
            if (f == null) { c.drawColor(0xFF000000); return; }
            src.set(0, 0, f.getWidth(), f.getHeight());
            layoutGame(f.getWidth(), f.getHeight());
            px = dst.height() / f.getHeight();
            drawBezels(c, px);
            pix.setFilterBitmap(smooth);
            c.drawBitmap(f, src, dst, pix);
        }
        drawStats(c);
        drawOsd(c);
        drawCard(c, px);
    }

    // RetroAchievements' cards (0.50; Dual Playbook 13, Wario Land 2 Dual 0.15's): an unlock, the set loaded, offline and
    // back, one at a time for CARD_MS, at the foot of the picture (Metroid's energy and missiles are at its top): a dark
    // see-through box (the menus' navy) with a thin orange edge, the heading in the menus' blue, the title in their orange
    // (two lines at most), the description in white (three), in the game's capitals (Ra.plain: what the font has). RA's
    // badge, or the game's icon, at the card's left, 32 game pixels (RA's are 64), drawn smooth. The 2D view keeps the
    // queue; the 3D view's overlay draws the same cards (source's queue) over the 3D picture.
    static final long CARD_MS = 4500;
    private final java.util.ArrayDeque<String[]> cards = new java.util.ArrayDeque<String[]>();
    private String[] card;
    private long cardUntil;
    private final Paint cardEdge = new Paint();
    { cardEdge.setStyle(Paint.Style.STROKE); }
    private Bitmap cardImg;
    private final RectF cardImgAt = new RectF();
    private final Paint cardImgPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

    /** Any thread. At most 8 wait; more are dropped. image: a kept picture's path (Ra.imagePath), or null. */
    void showCard(String head, String title, String desc, String image) {
        GameView q = source != null ? source : this;
        synchronized (q.cards) {
            if (q.cards.size() < 8) q.cards.add(new String[] { Ra.plain(head).toUpperCase(java.util.Locale.ROOT),
                    Ra.plain(title).toUpperCase(java.util.Locale.ROOT), Ra.plain(desc).toUpperCase(java.util.Locale.ROOT), image });
        }
        q.postInvalidate();
        if (host != null && host.border3d != null) host.border3d.postInvalidate();
    }
    /** The card showing now (tests), or null. */
    String[] cardNow() { GameView q = source != null ? source : this; return q.card != null && android.os.SystemClock.uptimeMillis() < q.cardUntil ? q.card : null; }

    /** Words to lines of at most n letters (a longer word is cut), at most max lines, the last ending "..." if cut. */
    static java.util.List<String> wrapCols(String s, int n, int max) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        String line = "";
        for (String w : s.trim().split(" ")) {
            if (w.isEmpty()) continue;
            while (w.length() > n) { if (!line.isEmpty()) { out.add(line); line = ""; } out.add(w.substring(0, n)); w = w.substring(n); }
            String t = line.isEmpty() ? w : line + " " + w;
            if (t.length() <= n) { line = t; continue; }
            out.add(line);
            line = w;
        }
        if (!line.isEmpty()) out.add(line);
        if (out.size() > max) {
            java.util.List<String> cut = new java.util.ArrayList<String>(out.subList(0, max));
            String last = cut.get(max - 1);
            if (last.length() + 3 > n) last = last.substring(0, Math.max(0, n - 3)).trim();
            cut.set(max - 1, last + "...");
            return cut;
        }
        return out;
    }

    /** px: one game pixel on this view. The 2D view advances the queue; in 3D, the overlay does it for the 2D view. */
    private void drawCard(Canvas c, float px) {
        GameView q = source != null ? source : this;
        if (source == null && host != null && host.view3d) return;   // the 3D overlay shows it
        long now = android.os.SystemClock.uptimeMillis();
        if (q.card == null || now >= q.cardUntil) {
            synchronized (q.cards) { q.card = q.cards.poll(); }
            if (q.cardImg != null) { q.cardImg.recycle(); q.cardImg = null; }
            if (q.card == null) return;
            q.cardUntil = now + CARD_MS;
            if (q.card[3] != null) {   // decoded once per card; a file that won't decode: no picture
                try { q.cardImg = android.graphics.BitmapFactory.decodeFile(q.card[3]); } catch (Throwable e) { q.cardImg = null; }
            }
        }
        postInvalidateDelayed(q.cardUntil - now + 20);   // gone (or the next one up) even while no frame comes
        if (gfx == null || !gfx.ready() || dst.height() <= 0 || px <= 0) return;
        String[] k = q.card;
        Bitmap im = q.cardImg;
        float w = Math.min(dst.width() - 8 * px, 236 * px), pad = 5 * px, step = 9 * px;
        float img = im != null ? 32 * px : 0, gap = im != null ? 5 * px : 0;
        int cols = Math.max(8, (int) ((w - 2 * pad - img - gap) / (8 * px)));
        java.util.List<String> head = wrapCols(k[0], cols, 1), title = wrapCols(k[1], cols, 2), desc = wrapCols(k[2], cols, 3);
        float th = (head.size() + title.size() + desc.size()) * step - px;
        float h = 2 * pad + Math.max(th, img);
        float left = (dst.left + dst.right) / 2f - w / 2f, top = dst.bottom - 8 * px - h;
        fill.setColor(0xE0060A28);
        c.drawRect(left, top, left + w, top + h, fill);
        cardEdge.setColor(0xFFFC9838);
        cardEdge.setStrokeWidth(Math.max(1f, px));
        c.drawRect(left + px / 2, top + px / 2, left + w - px / 2, top + h - px / 2, cardEdge);
        if (im != null) {
            cardImgAt.set(left + pad, top + pad, left + pad + img, top + pad + img);
            c.drawBitmap(im, null, cardImgAt, cardImgPaint);
        }
        float x = left + pad + img + gap, y = top + pad;
        for (String s : head) { gfx.text(c, s, x, y, px, 0xFF3CBCFC); y += step; }
        for (String s : title) { gfx.text(c, s, x, y, px, 0xFFFC9838); y += step; }
        for (String s : desc) { gfx.text(c, s, x, y, px, 0xFFFCFCFC); y += step; }
    }

    /** 3D mode: the same themed borders, cut out around the 4:3 picture, so terrain the game is still loading at
     *  the screen edges stays hidden. Not while FILL SCREEN carries the rooms on past the picture. Also carries the stats
     *  line and on-screen messages in 3D mode. */
    private void drawOverlay(Canvas c) {
        int w = 256, h = 224;
        synchronized (source.lock) { if (source.frame != null) { w = source.frame.getWidth(); h = source.frame.getHeight(); } }
        layoutGame(w, h);
        float px = dst.height() / h;
        if (bezels && !(host.r3d.wide && host.r3d.filling)) {
            c.save();
            if (android.os.Build.VERSION.SDK_INT >= 26) c.clipOutRect(dst);
            else c.clipRect(dst, android.graphics.Region.Op.DIFFERENCE);
            drawBezels(c, px);
            c.restore();
        }
        drawStats(c);
        drawOsd(c);
        drawCard(c, px);
        if (System.currentTimeMillis() < osdUntil) postInvalidateDelayed(100);
    }

    private void drawStats(Canvas c) {
        if (showStats && host != null && host.emu != null) {
            float spx = Math.max(1, getHeight() / 240f);
            fill.setColor(0xB0000000);
            String st = host.emu.stats;
            c.drawRect(0, 0, (st.length() * 8 + 4) * spx, 12 * spx, fill);
            if (gfx != null && gfx.ready()) gfx.text(c, st, 2 * spx, 2 * spx, spx, 0xFF58F898);
            if (source != null) postInvalidateDelayed(500);
        }
    }

    /** Short message (e.g. "DEPTH 16") centred near the top of the picture. */
    void showOsd(String text) { osd = text; osdUntil = System.currentTimeMillis() + 1500; postInvalidate(); }
    private void drawOsd(Canvas c) {
        if (System.currentTimeMillis() >= osdUntil || gfx == null || !gfx.ready()) return;
        float spx = Math.max(1, Math.round(getHeight() / 224f));
        String t = osd;
        float tw = (t.length() * 8 + 8) * spx, x = (getWidth() - tw) / 2f, y = dst.top + 12 * spx;
        fill.setColor(0xC0000000);
        c.drawRect(x, y, x + tw, y + 12 * spx, fill);
        gfx.text(c, t, x + 4 * spx, y + 2 * spx, spx, 0xFFFC9838);
    }

    private void drawBezels(Canvas c, float px) {
        c.drawColor(0xFF000000);
        float W = getWidth(), H = getHeight();
        boolean space = dst.left > 2 * px || dst.top > 2 * px;
        if (!bezels || !space) return;
        BezelTheme th = source != null ? source.theme : theme;
        if (th != null && th.block != null) {
            if (shaderFor != th) {
                shader = new BitmapShader(th.block, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
                shaderFor = th;
            }
            m.reset();
            m.setScale(px, px);
            m.postTranslate(dst.left % (16 * px), dst.top % (16 * px));
            shader.setLocalMatrix(m);
            fill.setShader(shader);
            fill.setFilterBitmap(false);
            c.drawRect(0, 0, W, H, fill);
            fill.setShader(null);
            fill.setColor(0x9C000000);
            c.drawRect(0, 0, W, H, fill);
        }
        int accent = th != null ? th.accent : 0xFF3CBCFC;
        int shade = th != null ? th.shade : 0xFF0000A8;
        // Frame: shade, accent, black (in NES pixels) around the picture
        fill.setColor(shade);
        c.drawRect(dst.left - 4 * px, dst.top - 4 * px, dst.right + 4 * px, dst.bottom + 4 * px, fill);
        fill.setColor(accent);
        c.drawRect(dst.left - 3 * px, dst.top - 3 * px, dst.right + 3 * px, dst.bottom + 3 * px, fill);
        fill.setColor(0xFF000000);
        c.drawRect(dst.left - 1 * px, dst.top - 1 * px, dst.right + 1 * px, dst.bottom + 1 * px, fill);
        if (hud && gfx != null && gfx.ready() && dst.left > 50 * px) drawHud(c, px, accent);
    }

    /** Compact status in the side borders, used when there is no Link screen. */
    private void drawHud(Canvas c, float px, int accent) {
        if (hudTick++ % 10 == 0) readHud();
        if (!hudInGame) return;
        float lx = dst.left / 2f - 24 * px, y = dst.top + 24 * px;
        gfx.text(c, "EN", lx, y, px, 0xFF3CBCFC);
        gfx.text(c, two(hudEn), lx + 24 * px, y, px, 0xFFFCFCFC);
        float ty = y - 10 * px;
        for (int i = 0; i < hudTanks; i++) {
            fill.setColor(i < hudFull ? 0xFFFCFCFC : 0xFF24188C);
            float tx = lx + i * 8 * px;
            c.drawRect(tx, ty, tx + 6 * px, ty + 6 * px, fill);
        }
        if (hudMaxMs > 0) {
            gfx.text(c, "MS", lx, y + 16 * px, px, 0xFFFC9838);
            gfx.text(c, three(hudMs), lx + 24 * px, y + 16 * px, px, 0xFFFCFCFC);
        }
        float rx = dst.right + (getWidth() - dst.right) / 2f, room = (getWidth() - dst.right) / px - 4;
        if (hudArea.length() * 8 <= room) gfx.text(c, hudArea, rx - hudArea.length() * 4 * px, y, px, accent);
        gfx.text(c, hudTime, rx - hudTime.length() * 4 * px, y + 16 * px, px, 0xFFBCBCBC);
        if (hudEsc >= 0) {
            String t = "ESCAPE " + three(hudEsc);
            gfx.text(c, t, rx - t.length() * 4 * px, y + 32 * px, px, (hudTick / 15) % 2 == 0 ? 0xFFFC7460 : 0xFFFCFCFC);
        }
    }

    private void readHud() {
        hudInGame = Native.peek(Nes.GAME_MODE) == 0 && Native.peek(Nes.MAIN_ROUTINE) >= 3;
        int hi = Native.peek(Nes.HEALTH_HI), lo = Native.peek(Nes.HEALTH_LO);
        hudEn = (hi & 15) * 10 + (lo >> 4);
        hudFull = hi >> 4;
        hudTanks = Math.min(6, Native.peek(Nes.TANKS));
        hudMs = Native.peek(Nes.MISSILES);
        hudMaxMs = Native.peek(Nes.MAX_MISSILES);
        int a = Native.peek(Nes.IN_AREA) & 15;
        hudArea = a < Nes.AREA_NAMES.length ? Nes.AREA_NAMES[a] : "";
        long ticks = Native.peek(0x687F) * 256L * 208 + Native.peek(0x687E) * 208L + Native.peek(0x687D);
        int fc = Native.peek(0x2D);     // FrameCount: frames since the last age tick, never going back within one (see link.js clockFrame)
        if (ticks != hudTicks) { hudTicks = ticks; hudFrame = fc; } else if (fc > hudFrame) hudFrame = fc;
        long sec = (long) ((ticks * 256 + hudFrame) / 60.0988);
        hudTime = String.format("%d:%02d:%02d", sec / 3600, (sec / 60) % 60, sec % 60);
        int eh = Native.peek(0x10B), el = Native.peek(0x10A);
        hudEsc = eh == 0xFF ? -1 : (eh >> 4) * 100 + (eh & 15) * 10 + (el >> 4);
    }

    private static String two(int v) { return v < 10 ? "0" + v : String.valueOf(v); }
    private static String three(int v) { return v < 10 ? "00" + v : v < 100 ? "0" + v : String.valueOf(v); }
}
