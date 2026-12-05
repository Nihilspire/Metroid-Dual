package com.jack.metroiddual;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import java.io.File;
import java.io.FileInputStream;

/** Graphics read from the player's own ROM at runtime (nothing from the game ships in the APK). */
final class RomGfx {
    byte[] rom;
    private final Bitmap[] glyphs = new Bitmap[64];   // white-on-transparent font tiles
    private final Paint paint = new Paint();
    private final Rect src = new Rect(0, 0, 8, 8), dst = new Rect();

    boolean load(File f) {
        try {
            if (!f.exists()) return false;
            byte[] b = new byte[(int) f.length()];
            FileInputStream in = new FileInputStream(f);
            int n = 0; while (n < b.length) { int r = in.read(b, n, b.length - n); if (r < 0) break; n += r; }
            in.close();
            if (b.length < Nes.ROM_FONT + 0x400) return false;
            rom = b;
            for (int t = 0; t < 64; t++) glyphs[t] = tile(Nes.ROM_FONT + t * 16, new int[] { 0, -1, -1, -1 });
            paint.setFilterBitmap(false);
            return true;
        } catch (Exception e) { return false; }
    }

    boolean ready() { return rom != null; }

    /** Decodes one 2bpp tile at a ROM offset with ARGB colors per pixel value. */
    Bitmap tile(int off, int[] colors) {
        Bitmap bm = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < 8; y++) {
            int lo = rom[off + y] & 255, hi = rom[off + y + 8] & 255;
            for (int x = 0; x < 8; x++) {
                int v = ((lo >> (7 - x)) & 1) | (((hi >> (7 - x)) & 1) << 1);
                bm.setPixel(x, y, colors[v]);
            }
        }
        return bm;
    }

    static int code(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'A' && c <= 'Z') return c - 'A' + 10;
        if (c >= 'a' && c <= 'z') return c - 'a' + 36;
        if (c == '?') return 62;
        if (c == '-') return 63;
        return -1;
    }

    /** Draws text in the game's font; px is the size of one NES pixel on screen. */
    void text(Canvas c, String s, float x, float y, float px, int color) {
        if (!ready()) return;
        paint.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN));
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            int t = code(ch);
            Bitmap g = t >= 0 ? glyphs[t] : extra(ch);
            if (g != null) {
                dst.set(Math.round(x + i * 8 * px), Math.round(y), Math.round(x + (i + 1) * 8 * px), Math.round(y + 8 * px));
                c.drawBitmap(g, src, dst, paint);
            }
        }
        paint.setColorFilter(null);
    }

    /** Marks the ROM's font hasn't got, drawn here 8 x 8 as the menus draw them (nesgfx.js EXTRA), so the cards over the
     *  game (RetroAchievements, 0.50) and the menus use the same letters. A row's bits, left pixel highest. */
    private static final String EXTRA_CHARS = ":/.!%+><',()";
    private static final int[][] EXTRA_ROWS = {
        { 0, 0, 24, 24, 0, 24, 24, 0 }, { 2, 6, 12, 24, 48, 96, 64, 0 }, { 0, 0, 0, 0, 0, 24, 24, 0 },
        { 24, 24, 24, 24, 24, 0, 24, 0 }, { 98, 102, 12, 24, 48, 102, 70, 0 }, { 0, 24, 24, 126, 24, 24, 0, 0 },
        { 32, 48, 56, 60, 56, 48, 32, 0 }, { 4, 12, 28, 60, 28, 12, 4, 0 }, { 24, 24, 48, 0, 0, 0, 0, 0 },
        { 0, 0, 0, 0, 0, 24, 24, 48 }, { 12, 24, 48, 48, 48, 24, 12, 0 }, { 48, 24, 12, 12, 12, 24, 48, 0 } };
    private final Bitmap[] extras = new Bitmap[EXTRA_CHARS.length()];
    private Bitmap extra(char ch) {
        int k = EXTRA_CHARS.indexOf(ch);
        if (k < 0) return null;
        if (extras[k] == null) {
            Bitmap bm = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
            for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) if ((EXTRA_ROWS[k][y] >> (7 - x) & 1) != 0) bm.setPixel(x, y, -1);
            extras[k] = bm;
        }
        return extras[k];
    }
}
