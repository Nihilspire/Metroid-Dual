package com.jack.metroiddual;

import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Arrays;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Experimental 3D view (Dev settings). Rebuilds each emulated frame from memory: background tiles below $A0
 * (Metroid's solid tiles) become blocks, other tiles a back wall, sprites stand as cut-outs in the middle of the
 * block depth, HUD sprites stay flat in front. A dimmed wall of the area's own rock blocks (read from the ROM)
 * fills the empty space behind. With FILL SCREEN the rooms are carried on past the NES screen (Rooms3D).
 * Same logic as linux/gl3d.c; tools/viewer3d/metroid3d.html is the older, smaller one.
 */
final class Renderer3D implements GLSurfaceView.Renderer {
    static final int NT = 0x800, PAL = 0x1800, CHR = 0x1820;
    static final int WR = 0x3820;    // 0.54: the enemy slots, the cartridge's work RAM $6AF4-$6B53 (status, frame, name table, type)
    static final int PRV = 0x3880;   // 0.54: the scroll a frame before ($FC $FD $FF), then 1 if there was one
    static final int SNAP = 0x3884;

    // options (set from the UI thread)
    volatile String camPreset = "tilt", back = "near";
    volatile int depth = 16;
    volatile boolean cave = true, light = true;
    volatile boolean wide = true;          // FILL SCREEN: the rooms carried on past the NES screen (Rooms3D)
    volatile boolean filling;              // it's doing so now: the themed borders make way
    volatile Runnable onFilling;           // called (GL thread) when that changes
    volatile float hudLeft;                // px: the touch pad's menu button ends here; a filled picture's status line starts clear of it
    volatile byte[] rom;     // the player's ROM: the backdrop is built from the area's own blocks

    private final Object lock = new Object();
    private byte[] pending = new byte[SNAP], current = new byte[SNAP];
    private boolean fresh;

    void submit(byte[] snap) {
        synchronized (lock) { System.arraycopy(snap, 0, pending, 0, SNAP); fresh = true; }
    }

    // ------------------------------------------------------------------ GL state
    private int uMask, maskTex;
    private final ByteBuffer mask = ByteBuffer.allocateDirect(256 * 256);
    private int uAlpha, transStart, transCount;
    private int prog, aPos, aUv, aShade, aKind, uMvp, uTex, uCave, uBg, uEdge, uLight, uLightOn, uMode, uTint, uFog;
    private int atlasTex, caveTex, vbo;
    private final ByteBuffer atlas = ByteBuffer.allocateDirect(512 * 256 * 4).order(ByteOrder.nativeOrder());
    private final byte[] lastChr = new byte[0x2000], lastPal = new byte[0x20];
    private boolean atlasValid;
    private int W = 1, H = 1;
    private float pitch = 16, yaw = 0, zoom = 1;
    private float[] verts = new float[1 << 17];
    private int nv;
    private final Rooms3D around = new Rooms3D();
    private boolean fill;                  // this frame's picture is carried on past the NES screen
    private int fillMiss;
    private FloatBuffer fb = ByteBuffer.allocateDirect(verts.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();

    private static final String VS =
        "attribute vec3 aPos; attribute vec2 aUv; attribute float aShade; attribute float aKind;\n" +
        "uniform mat4 uMvp; varying vec2 vUv; varying float vShade; varying float vKind; varying vec3 vWorld;\n" +
        "void main(){ vUv=aUv; vShade=aShade; vKind=aKind; vWorld=aPos; gl_Position=uMvp*vec4(aPos,1.0); }";
    private static final String FS =
        "precision mediump float;\n" +
        "varying vec2 vUv; varying float vShade; varying float vKind; varying vec3 vWorld;\n" +
        "uniform sampler2D uTex; uniform sampler2D uCave; uniform vec3 uBg; uniform int uEdge; uniform vec2 uLight;\n" +
        "uniform float uLightOn; uniform int uMode; uniform vec3 uTint; uniform vec3 uFog;\n" +
        "uniform sampler2D uMask; uniform float uAlpha;\n" +
        "void main(){\n" +
        "  if (uMode == 1) {\n" +
        "    float k = 0.2;\n" +
        "    k = mix(k, mix(0.4, 0.08, smoothstep(20.0, 150.0, distance(vWorld.xy, uLight))), uLightOn);\n" +
        "    gl_FragColor = vec4(texture2D(uCave, vUv).rgb * k, 1.0); return;\n" +
        "  }\n" +
        "  vec4 c = texture2D(uTex, vUv);\n" +
        "  if (uMode == 2) { if (c.a < 0.5) discard; gl_FragColor = vec4(c.rgb, 1.0); return; }\n" +
        "  if (c.a < 0.5) { if (vKind < 0.5) c = vec4(uBg * 0.55, 1.0); else discard; }\n" +
        "  if (vKind > 4.5 && vKind < 5.5 && vWorld.x >= 0.0 && vWorld.x < 256.0 && vWorld.y <= 0.0 && vWorld.y > -240.0\n" +
        "      && texture2D(uMask, vec2((vWorld.x + 0.5) / 256.0, (-vWorld.y + 0.5) / 256.0)).r > 0.5) discard;\n" +   // past the screen (0.54): no mask
        "  float shade = vShade;\n" +
        "  shade *= mix(1.0, mix(1.15, 0.3, smoothstep(24.0, 160.0, distance(vWorld.xy, uLight))), uLightOn);\n" +
        "  vec3 col = c.rgb * shade; float a = 1.0;\n" +
        "  if (uEdge != 2) {\n" +
        "    float dx = max(max(-vWorld.x, vWorld.x - 256.0), 0.0), dy = max(max(vWorld.y + 8.0, -232.0 - vWorld.y), 0.0);\n" +
        "    float o = max(dx, dy);\n" +
        "    if (uEdge == 1 && o > 0.0) discard;\n" +
        "    if (uEdge == 0) { a = 1.0 - smoothstep(0.0, 24.0, o); if (a < 0.02) discard; }\n" +
        "  }\n" +
        "  gl_FragColor = vec4(mix(uFog, col, a), uAlpha);\n" +
        "}";

    @Override public void onSurfaceCreated(GL10 unused, EGLConfig cfg) {
        prog = GLES20.glCreateProgram();
        GLES20.glAttachShader(prog, shader(GLES20.GL_VERTEX_SHADER, VS));
        GLES20.glAttachShader(prog, shader(GLES20.GL_FRAGMENT_SHADER, FS));
        GLES20.glLinkProgram(prog);
        aPos = GLES20.glGetAttribLocation(prog, "aPos"); aUv = GLES20.glGetAttribLocation(prog, "aUv");
        aShade = GLES20.glGetAttribLocation(prog, "aShade"); aKind = GLES20.glGetAttribLocation(prog, "aKind");
        uMvp = GLES20.glGetUniformLocation(prog, "uMvp"); uTex = GLES20.glGetUniformLocation(prog, "uTex");
        uCave = GLES20.glGetUniformLocation(prog, "uCave"); uBg = GLES20.glGetUniformLocation(prog, "uBg");
        uEdge = GLES20.glGetUniformLocation(prog, "uEdge"); uLight = GLES20.glGetUniformLocation(prog, "uLight");
        uLightOn = GLES20.glGetUniformLocation(prog, "uLightOn"); uMode = GLES20.glGetUniformLocation(prog, "uMode");
        uTint = GLES20.glGetUniformLocation(prog, "uTint"); uFog = GLES20.glGetUniformLocation(prog, "uFog"); uAlpha = GLES20.glGetUniformLocation(prog, "uAlpha");
        uMask = GLES20.glGetUniformLocation(prog, "uMask");
        int[] t = new int[4];
        GLES20.glGenTextures(2, t, 0);
        atlasTex = t[0]; caveTex = t[1];
        GLES20.glGenTextures(1, t, 3);
        maskTex = t[3];
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, 256, 256, 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, mask);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glGenBuffers(1, t, 2);
        vbo = t[2];
        atlasValid = false; bdArea = -1;
    }

    private static int shader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        return s;
    }

    private static void tex(int id, int w, int h, ByteBuffer data, int wrap) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, data);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap);
    }

    @Override public void onSurfaceChanged(GL10 unused, int w, int h) { W = Math.max(1, w); H = Math.max(1, h); GLES20.glViewport(0, 0, W, H); }

    // ------------------------------------------------------------------ helpers
    private static int u8(byte b) { return b & 255; }
    private static int rgb(int i) { return Nes.PALETTE[i & 63]; }

    private int ox, oy, bgBase, spBase;
    private void view(byte[] f) {
        int ctrl = u8(f[0xFF]);
        ox = u8(f[0xFD]) + (ctrl & 1) * 256;
        oy = u8(f[0xFC]) + ((ctrl >> 1) & 1) * 240;
        bgBase = (ctrl & 0x10) != 0 ? 0x1000 : 0;
        spBase = (ctrl & 0x08) != 0 ? 0x1000 : 0;
    }
    private int ntT, ntP;
    /** Metroid's PPU strings waiting for the next vblank ($07A0: bytes used; from $07A1 an address, a control byte (bit 7 down
     *  a column, bit 6 one byte repeated, the rest the length, 0 = 64), the bytes; a 0 ends them). The scroll in RAM is already
     *  the next frame's, so the nametable is brought up to that frame too: else a strip the game has just sent shows the old
     *  room for one frame at the screen's edge (0.53). Each write also goes to the quarter of the plane that mirrors the one it
     *  names: $FA bit 3 (MirrorCntrl) set is horizontal mirroring (shafts), clear vertical (corridors); it agreed with the
     *  nametables on 5,408 of 5,412 frames where they show it (the contents can't tell when two rooms match). Once per new
     *  frame. The same as gl3d.c's r3d_pending. */
    private void pending(byte[] f) {
        java.util.Arrays.fill(ntSent, false);
        boolean h = (f[0xFA] & 8) != 0, v = !h;
        int i = 0x7A1, end = Math.min(0x800, 0x7A1 + u8(f[0x7A0]));
        if (i + 2 >= end) return;
        while (i + 2 < end && f[i] != 0) {
            int a = (u8(f[i]) << 8) | u8(f[i + 1]), c = u8(f[i + 2]), n = (c & 63) != 0 ? c & 63 : 64, inc = (c & 0x80) != 0 ? 32 : 1;
            boolean rep = (c & 0x40) != 0;
            i += 3;
            for (int j = 0; j < n; j++, a += inc) {
                int s = rep ? i : i + j; if (s >= 0x800) break;
                if (a < 0x2000 || a >= 0x3F00) continue;
                int o = (a - 0x2000) & 0xFFF, k = o >> 10, x = o & 0x3FF; byte b = f[s];
                f[NT + k * 0x400 + x] = b;
                if (v) f[NT + (k ^ 2) * 0x400 + x] = b;
                if (h) f[NT + (k ^ 1) * 0x400 + x] = b;
                if (x < 0x3C0) { ntSent[(k & 1) * 32 + (x & 31)] = true; if (h) ntSent[((k ^ 1) & 1) * 32 + (x & 31)] = true; }
            }
            i += rep ? 1 : n;
        }
    }
    private final boolean[] ntSent = new boolean[64];      // the plane's columns (0-63) the pending strings write tiles into
    private int prevOx = Integer.MIN_VALUE, staleC = -1;  // the last new frame's scroll; a screen column the game hasn't sent yet
    /** The column the screen has just scrolled onto, when the game hasn't sent it yet: its screen column (0 or the last), or -1.
     *  Moved less than a column since the last frame, a column that wasn't on screen then and that no pending string writes
     *  still holds the old room: the game sends it a frame late when a scroll starts at a room's edge (a door, leaving the start). */
    private int edgeUnsent() {
        if (prevOx == Integer.MIN_VALUE) return -1;
        int p = prevOx, dx = fmod(ox - p + 256, 512) - 256, cols = fdiv(ox + 255, 8) - fdiv(ox, 8) + 1;
        if (dx == 0 || dx >= 8 || dx <= -8) return -1;
        if (dx > 0 && fdiv(p + dx + 255, 8) > fdiv(p + 255, 8)) return ntSent[fmod(fdiv(ox + 255, 8), 64)] ? -1 : cols - 1;
        if (dx < 0 && fdiv(p + dx, 8) < fdiv(p, 8)) return ntSent[fmod(fdiv(ox, 8), 64)] ? -1 : 0;
        return -1;
    }
    private void ntTile(byte[] f, int wx, int wy) {
        wx = ((wx % 512) + 512) % 512; wy = ((wy % 480) + 480) % 480;
        int tbl = (wx >= 256 ? 1 : 0) + (wy >= 240 ? 2 : 0), x = (wx % 256) >> 3, y = (wy % 240) >> 3;
        ntT = u8(f[NT + tbl * 0x400 + y * 32 + x]);
        int a = u8(f[NT + tbl * 0x400 + 0x3C0 + (y >> 2) * 8 + (x >> 2)]);
        ntP = (a >> (((y & 2) << 1) | (x & 2))) & 3;
    }
    static final int[] STATUE_TILES = { 0xFA, 0xFB, 0xC5, 0xC6, 0xC7, 0xD5, 0xD6, 0xD7, 0xE5, 0xE6, 0xE7,
                                        0xC8, 0xC9, 0xEB, 0xD8, 0xD9, 0xEA, 0xE8, 0xE9 };
    static boolean isStatueTile(int t) { for (int v : STATUE_TILES) if (v == t) return true; return false; }
    private final boolean[] slab = new boolean[64], platform = new boolean[64];    // platform: the elevator's
    /** Marks OAM entries that are solid objects: door bubbles, the elevator platform (a row of 4 sprites
     *  $28 $38 $38 $28 on one line) and the Kraid/Ridley statues in Brinstar's statue room (no other Brinstar sprite uses
     *  their tiles; in Tourian the same ones are parts of a Metroid). */
    private void findSlabs(byte[] f, int area) {
        for (int s = 0; s < 64; s++) {
            int o = 0x200 + s * 4, y = u8(f[o]), t = u8(f[o + 1]);
            platform[s] = false;
            slab[s] = y < 0xEF && (isDoor(t) || (area == 0 && isStatueTile(t)));
        }
        for (int s = 0; s < 64; s++) {
            int o = 0x200 + s * 4, y = u8(f[o]), t = u8(f[o + 1]), x = u8(f[o + 3]);
            if (y >= 0xEF || t != 0x28) continue;
            int run = 0;                                       // count $28/$38 sprites to the right on the same line
            for (int k = 0; k < 64 && run < 3; k++) {
                int ok = 0x200 + k * 4;
                if (u8(f[ok]) == y && u8(f[ok + 3]) == x + 8 * (run + 1) && (u8(f[ok + 1]) == 0x38 || u8(f[ok + 1]) == 0x28)) { run++; k = -1; }
            }
            if (run == 3) for (int k = 0; k < 64; k++) {
                int ok = 0x200 + k * 4, kx = u8(f[ok + 3]);
                if (u8(f[ok]) == y && kx >= x && kx <= x + 24 && (u8(f[ok + 1]) == 0x38 || u8(f[ok + 1]) == 0x28)) slab[k] = platform[k] = true;
            }
        }
    }
    static boolean isDoor(int t) { return t == 0x0F || t == 0x1F || t == 0x2F || t == 0x6A || t == 0x6B || t == 0x6C; }
    static boolean isHud(int y, int t, int x) {
        // Rows of the status display: tanks $17, EN/health $21, missiles $2B (OAM y, +1 here). Exact rows so a
        // missile fired near the top-left (same tiles as the missile icon) isn't mistaken for the HUD.
        if ((y != 0x18 && y != 0x22 && y != 0x2C) || x >= 0x50) return false;
        return t == 0x5E || t == 0x5F || t == 0x76 || t == 0x7F || t == 0x3A || t == 0x6E || t == 0x6F || t == 0xFF
                || t == 0x58 || t == 0x59 || (t >= 0xA0 && t <= 0xA9);
    }

    private void buildAtlas(byte[] f) {
        boolean same = atlasValid;
        if (same) for (int i = 0; i < 0x20 && same; i++) same = f[PAL + i] == lastPal[i];
        if (same) for (int i = 0; i < 0x2000 && same; i++) same = f[CHR + i] == lastChr[i];
        if (same) return;
        System.arraycopy(f, PAL, lastPal, 0, 0x20);
        System.arraycopy(f, CHR, lastChr, 0, 0x2000);
        atlasValid = true;
        // Passable tiles that look exactly like a solid one ($A0+ with the pattern of a tile below $A0): hidden passages
        // and pipes Samus goes through. Drawn as see-through blocks so they're easy to spot.
        for (int t = 0; t < 256; t++) {
            passable[t] = false;
            if (t < 0xA2 || t == 0xFF || t == 0xF0 || t == 0xF1) continue;
            boolean blank = true;
            for (int i = 0; i < 16 && blank; i++) blank = f[CHR + bgBase + t * 16 + i] == 0;
            if (blank) continue;
            for (int u = 0; u < 0xA0 && !passable[t]; u++) {
                boolean eq = true;
                for (int i = 0; i < 16 && eq; i++) eq = f[CHR + bgBase + t * 16 + i] == f[CHR + bgBase + u * 16 + i];
                passable[t] = eq;
            }
        }
        for (int set = 0; set < 8; set++) {
            boolean spr = set >= 4; int pal = set & 3, base = spr ? spBase : bgBase;
            for (int t = 0; t < 256; t++) {
                int idx = set * 256 + t, ax = (idx % 64) * 8, ay = (idx / 64) * 8;
                for (int y = 0; y < 8; y++) {
                    int lo = u8(f[CHR + base + t * 16 + y]), hi = u8(f[CHR + base + t * 16 + y + 8]);
                    for (int x = 0; x < 8; x++) {
                        int c = ((lo >> (7 - x)) & 1) | (((hi >> (7 - x)) & 1) << 1), k = ((ay + y) * 512 + ax + x) * 4;
                        int col = rgb(u8(f[PAL + (spr ? 16 : 0) + pal * 4 + c]));
                        atlas.put(k, (byte) (col >> 16)); atlas.put(k + 1, (byte) (col >> 8)); atlas.put(k + 2, (byte) col);
                        atlas.put(k + 3, (byte) (c != 0 ? 255 : 0));
                    }
                }
            }
        }
        atlas.position(0);
        tex(atlasTex, 512, 256, atlas, GLES20.GL_CLAMP_TO_EDGE);
        bdDirty = true;
    }

    // ------------------------------------------------------------------ backdrop
    // The empty space behind the room is a dimmed wall of the area's own blocks: the 2x2-tile blocks ("macros") the
    // area's room structures are built from, taken from the ROM and weighted by how often the rooms use them, laid
    // out in 32 px clumps by a fixed hash. Drawn with the live pattern table and palette, so it always matches the
    // area. Scrolls at half speed, following only the smooth scroll movement: the scroll registers jump by half a
    // screen when the game swaps nametables at a room change, and following those made the old backdrop jump.
    private int bdArea = -1; private boolean bdDirty = true, bdOk; private byte[] bdRom, bdChr;
    private int[] bdPool = new int[0];         // per entry: t0 t1 t2 t3 pal weight
    private final ByteBuffer bd = ByteBuffer.allocateDirect(256 * 256 * 4).order(ByteOrder.nativeOrder());
    private float accX, accY; private int lastOx = Integer.MIN_VALUE, lastOy;
    private static final int[] AREA_BANK = { 1, 2, 4, 3, 5 };

    private static int romOff(int bank, int addr) { return 16 + bank * 0x4000 + ((addr - 0x8000) & 0x3FFF); }
    private static int romW(byte[] r, int o) { return u8(r[o]) | u8(r[o + 1]) << 8; }
    /** Solid blocks the area's rooms are built from, with how often each (block, palette) pair is placed. */
    static int[] macroPool(byte[] rom, int area) {
        if (rom == null || rom.length < 0x20010 || area < 0 || area > 4) return new int[0];
        try {
            int b = AREA_BANK[area], hdr = romOff(b, 0x9598);
            int rooms = romW(rom, hdr + 2), structs = romW(rom, hdr + 4), macros = romW(rom, hdr + 6), nRooms = (structs - rooms) >> 1;
            int[] count = new int[256 * 4];
            for (int n = 0; n < nRooms && n < 128; n++) {
                int p = romOff(b, romW(rom, romOff(b, rooms) + n * 2)) + 1;
                for (int g = 0; g < 200; g++) {
                    int c = u8(rom[p]);
                    if (c == 0xFF || c == 0xFD) break;
                    if (c == 0xFE) { p++; continue; }
                    int si = u8(rom[p + 1]), pal = u8(rom[p + 2]) & 3, sp = romOff(b, romW(rom, romOff(b, structs) + si * 2));
                    for (int row = 0; row < 32; row++) {
                        int len = u8(rom[sp]); if (len == 0xFF) break;
                        int cnt = (len & 15) != 0 ? len & 15 : 16;
                        for (int k = 0; k < cnt; k++) count[u8(rom[sp + 1 + k]) * 4 + pal]++;
                        sp += 1 + cnt;
                    }
                    p += 3;
                }
            }
            int[] out = new int[256 * 4 * 6]; int n = 0;
            for (int key = 0; key < 1024; key++) {
                if (count[key] == 0) continue;
                int mp = romOff(b, macros) + (key >> 2) * 4; boolean ok = true;
                for (int i = 0; i < 4 && ok; i++) ok = u8(rom[mp + i]) < 0xA0;
                if (!ok) continue;
                for (int i = 0; i < 4; i++) out[n * 6 + i] = u8(rom[mp + i]);
                out[n * 6 + 4] = key & 3; out[n * 6 + 5] = count[key]; n++;
            }
            return Arrays.copyOf(out, n * 6);
        } catch (RuntimeException e) { return new int[0]; }
    }
    // The pattern tables an area loads (MRoom.chr): the backdrop is only drawn while its blocks' live tiles still match
    // these. Anywhere else (title, password screen, ending credits) the same tile numbers hold other graphics.
    private static final int[][] GFX = { { 6,0x8000,0x0000,0x09A0 },{ 4,0x8D60,0x0000,0x0520 },{ 1,0x8D60,0x1000,0x0400 },{ 6,0x9DA0,0x1000,0x0150 },
    { 5,0x8D60,0x1200,0x0450 },{ 6,0x9EF0,0x1800,0x0800 },{ 1,0x9160,0x0C00,0x0400 },{ 6,0xA6F0,0x1000,0x0260 },{ 6,0xA950,0x1700,0x0070 },
    { 2,0x8D60,0x0C00,0x0400 },{ 6,0xA9C0,0x1000,0x02E0 },{ 6,0xACA0,0x1200,0x0600 },{ 6,0xB2A0,0x1900,0x0090 },{ 5,0x91B0,0x1D00,0x0300 },
    { 2,0x9160,0x0C00,0x0400 },{ 6,0xB330,0x1700,0x00C0 },{ 4,0x9360,0x1E00,0x0200 },{ 3,0x8D60,0x0C00,0x0400 },{ 6,0xB3F0,0x1700,0x00C0 },
    { 3,0x9160,0x0C00,0x0400 },{ 6,0x89A0,0x0C00,0x0100 },{ 6,0x8BE0,0x1400,0x0500 },{ 6,0x9980,0x1FC0,0x0040 },{ 6,0xB4C0,0x1000,0x0400 },
    { 6,0xB4C0,0x0A00,0x00A0 },{ 6,0x9980,0x0FC0,0x0040 },{ 6,0xB4C0,0x1D00,0x02A0 },{ 6,0x90E0,0x0000,0x07B0 },{ 6,0x9890,0x1F40,0x0010 } };
    private static final int[][] AREA_GFX = { { 0,3,4,5,6,0x19,0x16 }, { 0,4,5,7,8,9,0x19,0x16 }, { 0,4,5,0x0A,0x0F,0x10,0x11,0x19,0x16 },
    { 0,5,0x0A,0x0B,0x0C,0x0D,0x0E,0x1A,0x1C,0x19,0x16 }, { 0,4,5,0x0A,0x12,0x13,0x19,0x16 } };
    private static final int[] START_GFX = { 0x15,0,0x14,0x17,0x18,0x19,0x16 };
    static byte[] areaChr(byte[] rom, int area) {
        byte[] chr = new byte[0x2000];
        int[] a = AREA_GFX[area];
        for (int k = 0; k < START_GFX.length + a.length; k++) {
            int[] g = GFX[k < START_GFX.length ? START_GFX[k] : a[k - START_GFX.length]];
            int s = romOff(g[0], g[1]);
            for (int i = 0; i < g[3] && s + i < rom.length; i++) chr[(g[2] + i) & 0x1FFF] = rom[s + i];
        }
        return chr;
    }
    private static int bdHash(int x, int y, int s) {
        int h = x * 374761393 + y * 668265263 + s * 1274126177;
        h = (h ^ (h >>> 13)) * 1274126177;
        return (h ^ (h >>> 16)) & 0x7FFFFFFF;
    }
    private void buildBackdrop(byte[] f) {
        int area = u8(f[0x74]) & 15;
        byte[] r = rom;
        if (area != bdArea || r != bdRom) {
            bdPool = macroPool(r, area); bdChr = bdPool.length > 0 ? areaChr(r, area) : null; bdArea = area; bdRom = r; bdDirty = true;
        }
        if (!bdDirty) return;
        bdDirty = false;
        // entries whose tiles are all drawn in the current pattern table
        int total = 0; int[] w = new int[bdPool.length / 6];
        for (int e = 0; e < w.length; e++) {
            boolean ok = true;
            for (int i = 0; i < 4 && ok; i++) {
                int t = bdPool[e * 6 + i];
                ok = !emptyTile[t] && bgBase == 0x1000 && bdChr != null;
                for (int j = 0; j < 16 && ok; j++) ok = f[CHR + 0x1000 + t * 16 + j] == bdChr[0x1000 + t * 16 + j];
            }
            w[e] = ok ? bdPool[e * 6 + 5] : 0;
        }
        // only the area's 3 most-placed blocks (its main rock), so the backdrop reads as one wall, not a jumble
        for (int keep = 0, cut = Integer.MAX_VALUE; keep < 3; keep++) {
            int best = 0; for (int e = 0; e < w.length; e++) if (w[e] < cut && w[e] > best) best = w[e];
            if (best == 0) break; cut = best;
            if (keep == 2) for (int e = 0; e < w.length; e++) if (w[e] < best) w[e] = 0;
        }
        for (int e = 0; e < w.length; e++) total += w[e];
        bdOk = total > 0;
        if (!bdOk) return;
        for (int by = 0; by < 8; by++) for (int bx = 0; bx < 8; bx++) {
            int h = bdHash(bx, by, area + 1) % total, e = 0;
            while (h >= w[e]) { h -= w[e]; e++; }
            int pal = bdPool[e * 6 + 4];
            for (int q = 0; q < 16; q++) {                 // 2x2 blocks = 4x4 tiles per clump
                int tx = bx * 32 + (q & 3) * 8, ty = by * 32 + (q >> 2) * 8, t = bdPool[e * 6 + ((q >> 2) & 1) * 2 + (q & 1)];
                for (int y = 0; y < 8; y++) {
                    int lo = u8(f[CHR + bgBase + t * 16 + y]), hi = u8(f[CHR + bgBase + t * 16 + y + 8]);
                    for (int x = 0; x < 8; x++) {
                        int c = ((lo >> (7 - x)) & 1) | (((hi >> (7 - x)) & 1) << 1), k = ((ty + y) * 256 + tx + x) * 4;
                        int col = c == 0 ? 0 : rgb(u8(f[PAL + pal * 4 + c]));
                        bd.put(k, (byte) (col >> 16)); bd.put(k + 1, (byte) (col >> 8)); bd.put(k + 2, (byte) col); bd.put(k + 3, (byte) 255);
                    }
                }
            }
        }
        bd.position(0);
        tex(caveTex, 256, 256, bd, GLES20.GL_REPEAT);
    }
    private void followScroll() {
        if (lastOx != Integer.MIN_VALUE) {
            int dx = fmod(ox - lastOx + 256, 512) - 256, dy = fmod(oy - lastOy + 240, 480) - 240;
            if (Math.abs(dx) <= 16) accX = (accX + dx + 512) % 512;
            if (Math.abs(dy) <= 16) accY = (accY + dy + 512) % 512;
        }
        lastOx = ox; lastOy = oy;
    }

    private float u0, v0, u1, v1;
    private void uvRect(int set, int t) {
        int idx = set * 256 + t; float e = 0.02f;
        u0 = ((idx % 64) * 8 + e) / 512f; v0 = ((idx / 64) * 8 + e) / 256f;
        u1 = ((idx % 64) * 8 + 8 - e) / 512f; v1 = ((idx / 64) * 8 + 8 - e) / 256f;
    }

    private void push(float x, float y, float z, float u, float v, float shade, float kind) {
        if (nv * 7 + 7 > verts.length) verts = Arrays.copyOf(verts, verts.length * 2);
        int o = nv * 7;
        verts[o] = x; verts[o + 1] = y; verts[o + 2] = z; verts[o + 3] = u; verts[o + 4] = v; verts[o + 5] = shade; verts[o + 6] = kind;
        nv++;
    }
    /** Quad a,b,c,d (x,y,z each) with uv per corner. */
    private void quad(float ax, float ay, float az, float bx, float by, float bz, float cx, float cy, float cz, float dx, float dy, float dz,
                      float ua, float va, float ub, float vb, float uc, float vc, float ud, float vd, float shade, float kind) {
        push(ax, ay, az, ua, va, shade, kind); push(bx, by, bz, ub, vb, shade, kind); push(cx, cy, cz, uc, vc, shade, kind);
        push(ax, ay, az, ua, va, shade, kind); push(cx, cy, cz, uc, vc, shade, kind); push(dx, dy, dz, ud, vd, shade, kind);
    }

    private int caveStart, caveCount, hudStart, hudText, spriteStart;
    private boolean maskDirty;
    private final boolean[] emptyTile = new boolean[256], passable = new boolean[256], shapedTile = new boolean[256];
    static final int SHAPED_MIN = 24;     // see-through pixels (of 64) for a solid tile to be built as a cut-out stack
    // The cells drawn: a grid of tiles round the screen, one cell of border to look at neighbours.
    private static final int GC = 164, GR = 132, SOLID = 1, FULL = 2, LIQUID = 4, PASS = 8, ITEM = 16;
    private final byte[] gT = new byte[GR * GC], gP = new byte[GR * GC], gK = new byte[GR * GC];
    private final int[] gLo = new int[GR], gHi = new int[GR];      // the columns of each row the camera can see (FILL SCREEN)
    private final int[] transCells = new int[GR * GC * 2];
    private int nTrans;
    /** The stretch of x the camera can see along the line y,z (false: none). Every edge of the picture is one a*x+b >= 0. */
    private float segLo, segHi;
    private boolean lineSeen(float[] m, float y, float z, boolean upDown) {
        float w0 = m[3], w1 = m[7] * y + m[11] * z + m[15]; segLo = -1e6f; segHi = 1e6f;
        for (int e = 0; e < (upDown ? 4 : 2); e++) {
            int i = e >> 1; float sg = (e & 1) != 0 ? -1f : 1f;
            float a = w0 + sg * m[i], b = w1 + sg * (m[4 + i] * y + m[8 + i] * z + m[12 + i]);
            if (Math.abs(a) < 1e-9f) { if (b < 0) return false; }
            else if (a > 0) segLo = Math.max(segLo, -b / a); else segHi = Math.min(segHi, -b / a);
        }
        return segLo < segHi;
    }
    /** Columns rowLo..rowHi-1 (counted from tx0) of the row whose top is y0 that the camera can see; false: none. */
    private int rowLo, rowHi;
    private boolean rowSeen(float[] m, float y0, float zf, float zb, float x00) {
        float L = 1e6f, H = -1e6f; boolean any = false;
        for (int k = 0; k < 4; k++) {
            float y = y0 - (k & 1) * 8, z = (k & 2) != 0 ? zb : zf;
            any |= lineSeen(m, y, z, true);
            if (lineSeen(m, y, z, false)) { L = Math.min(L, segLo); H = Math.max(H, segHi); }
        }
        if (!any) return false;
        rowLo = (int) Math.floor((L - x00) / 8) - 1; rowHi = (int) Math.floor((H - x00) / 8) + 2;
        return true;
    }
    private float lightX = 128, lightY = -120, camDist = 400;
    private boolean hasLight;
    // Samus isn't always findable (the screw attack cycles her sprites through other palettes): the light stays where
    // she was last seen for a moment and fades in/out instead of switching, so the room never flashes to full light.
    private int lightMiss = 999; private float lightAmt;

    /** Lava: $F0 (surface) / $F1 (body), recognised by their pattern (Brinstar, Norfair, Kraid and Ridley all load the
     *  same lava graphics there). Drawn as a liquid volume through the block depth instead of on the back wall, so the
     *  cave backdrop never shows through it. Tourian's acid is $A6 / $A7. Solid tiles with lava's picture ($43 / $44: a
     *  secret floor under it) are drawn as lava too, or the 3D view would give the floor away. */
    private static final int[] LAVA_PAT = { 0x45,0xd7,0xff,0xff,0xfd,0xff,0xbf,0xfb,0,0,0,0,0x02,0,0x40,0x04,
                                            0xff,0xbb,0xff,0xff,0xef,0xff,0x7f,0xfd,0,0x44,0,0,0x10,0,0x80,0x02 };
    private static final int[] ACID_PAT = { 0x45,0xd7,0xff,0xbb,0xff,0xef,0x7f,0xdd,0,0,0,0x44,0x02,0x50,0x88,0x22,
                                            0xff,0x77,0xdd,0xf7,0xbe,0xef,0xbb,0x6e,0x24,0x88,0x22,0x48,0x45,0x10,0x46,0xb1 };
    private final int[] liquid = new int[256];     // 0, or the tile its flat surface is drawn with
    private boolean same(byte[] f, int tile, int[] pat, int from, int n) {
        for (int i = 0; i < n; i++) if (u8(f[CHR + bgBase + tile * 16 + i]) != pat[from + i]) return false;
        return true;
    }
    private void findLiquids(byte[] f) {
        Arrays.fill(liquid, 0);
        if (same(f, 0xF0, LAVA_PAT, 0, 32)) {
            liquid[0xF0] = liquid[0xF1] = 0xF1;
            for (int t = 0; t < 0xA0; t++) if (same(f, t, LAVA_PAT, 0, 16) || same(f, t, LAVA_PAT, 16, 16)) liquid[t] = 0xF1;
        }
        if ((f[0x74] & 15) == 3 && same(f, 0xA6, ACID_PAT, 0, 32)) liquid[0xA6] = liquid[0xA7] = 0xA7;
    }
    /** Item ball ($88 $89 / $8A $8B, the same tiles in every area): a power-up held by a Chozo statue. A ball looks the
     *  same from every side, so it's a flat picture turned to face the camera, centred in the block depth instead of a
     *  cube. Depth-tested, so the statue's hand in front still overlaps its lower edge. */
    private static final int[] BALL = { 0x88, 0x89, 0x8A, 0x8B };
    private void ball(float cx, float cy, int set, float x0, float y0) {
        double p = Math.toRadians(pitch), y = Math.toRadians(yaw);
        float rx = (float) Math.cos(y), rz = (float) -Math.sin(y);
        float ux = (float) (-Math.sin(p) * Math.sin(y)), uy = (float) Math.cos(p), uz = (float) (-Math.sin(p) * Math.cos(y));
        for (int i = 0; i < 4; i++) {
            float a0 = x0 + (i & 1) * 8 - cx, a1 = a0 + 8, b0 = y0 - (i >> 1) * 8 - cy, b1 = b0 - 8;
            uvRect(set, BALL[i]);
            quad(cx + rx * a0 + ux * b1, cy + uy * b1, rz * a0 + uz * b1,
                 cx + rx * a1 + ux * b1, cy + uy * b1, rz * a1 + uz * b1,
                 cx + rx * a1 + ux * b0, cy + uy * b0, rz * a1 + uz * b0,
                 cx + rx * a0 + ux * b0, cy + uy * b0, rz * a0 + uz * b0,
                 u0, v1, u1, v1, u1, v0, u0, v0, 1f, 2);
        }
    }

    private void buildScene(byte[] f, float[] mvp, float eyeX, float eyeY) {
        nv = 0;
        int D = depth;
        float zf = D / 2f, zb = -D / 2f;
        float backZ = back.equals("far") ? -D * 2.5f : zb - 0.01f;
        // Only the cells the NES screen shows (256x224) come from the game: it writes the next room strip just outside that
        // window while scrolling, so building more from it would show terrain drawing in. Its pending strips are already in
        // (pending()), and a column it hasn't sent at all yet comes from the room (staleC, FILL SCREEN only).
        int tx0 = fdiv(ox, 8), ty0 = fdiv(oy + 8, 8), cols = fdiv(ox + 255, 8) - tx0 + 1, rows = fdiv(oy + 231, 8) - ty0 + 1;
        // NES sprite priority: a "behind background" sprite pixel is hidden wherever the background pixel is opaque.
        // Screen-space mask of opaque background pixels (door frames excluded: they sit recessed behind sprites in 3D).
        for (int i = 0; i < 256 * 240; i++) mask.put(i, (byte) 0);
        for (int ty = fdiv(oy, 8); ty <= fdiv(oy + 239, 8); ty++) for (int tx = fdiv(ox, 8); tx <= fdiv(ox + 255, 8); tx++) {
            ntTile(f, tx * 8, ty * 8);
            int t = ntT;
            if (t == 0xFF || t == 0xA0 || t == 0xA1) continue;
            for (int py = 0; py < 8; py++) {
                int sy = ty * 8 + py - oy;
                if (sy < 0 || sy >= 240) continue;
                int bits = (u8(f[CHR + bgBase + t * 16 + py]) | u8(f[CHR + bgBase + t * 16 + py + 8]));
                if (bits == 0) continue;
                for (int px = 0; px < 8; px++) {
                    int sx = tx * 8 + px - ox;
                    if (sx >= 0 && sx < 256 && ((bits >> (7 - px)) & 1) != 0) mask.put(sy * 256 + sx, (byte) 255);
                }
            }
        }
        maskDirty = true;
        // tiles with no visible pixels (e.g. $4E, the invisible solid column behind a door bubble) never become blocks
        for (int t = 0; t < 256; t++) {
            boolean e = true;
            for (int i = 0; i < 16 && e; i++) e = f[CHR + bgBase + t * 16 + i] == 0;
            emptyTile[t] = e;
            // Solid tiles with many see-through pixels (round shapes, crescents, rings, bubbly rock) are built as a
            // stack of cut-out layers through the block depth, like the door bubbles, so only drawn pixels have volume.
            int holes = 0;
            for (int y = 0; y < 8; y++) { int b = u8(f[CHR + bgBase + t * 16 + y]) | u8(f[CHR + bgBase + t * 16 + y + 8]); holes += 8 - Integer.bitCount(b); }
            shapedTile[t] = t < 0xA0 && !e && holes >= SHAPED_MIN;
        }
        findLiquids(f);
        // Which cells: the screen's, and with FILL SCREEN as far past it as the camera sees. r, c count from ty0, tx0.
        int r0 = 0, r1 = rows, c0 = 0, c1 = cols;
        float x00 = tx0 * 8 - ox, y00 = -(ty0 * 8 - oy), zfar = Math.min(zb, backZ);
        if (fill) {
            int up = (GR - 2 - rows) / 2, side = (GC - 2 - cols) / 2;
            while (r0 > -up && rowSeen(mvp, y00 - (r0 - 1) * 8, zf, zfar, x00)) r0--;
            while (r1 < rows + up && rowSeen(mvp, y00 - r1 * 8, zf, zfar, x00)) r1++;
            for (int r = r0; r < r1; r++) {
                int lo = 0, hi = 0;
                if (rowSeen(mvp, y00 - r * 8, zf, zfar, x00)) { lo = rowLo; hi = rowHi; }
                if (r >= 0 && r < rows) { if (lo > 0) lo = 0; if (hi < cols) hi = cols; }
                if (lo < -side) lo = -side; if (hi > cols + side) hi = cols + side;
                gLo[r - r0] = lo; gHi[r - r0] = hi;
                if (lo < c0) c0 = lo; if (hi > c1) c1 = hi;
            }
        } else for (int r = r0; r < r1; r++) { gLo[r - r0] = c0; gHi[r - r0] = c1; }
        int u0c = (ox & 255) >> 3, v0r = fdiv(oy % 240 + 8, 8);          // the cell at r 0, c 0, counted from the place's corner
        for (int r = r0 - 1; r <= r1; r++) for (int c = c0 - 1; c <= c1; c++) {
            boolean on = r >= 0 && r < rows && c >= 0 && c < cols; int t, p, k = 0, g = (r - r0 + 1) * GC + c - c0 + 1;
            if (on && fill && c == staleC) { around.tile(u0c + c, v0r + r); t = around.outT; p = around.outP; }   // a column the game hasn't sent yet: the room's own
            else if (on || !fill) { ntTile(f, (tx0 + c) * 8, (ty0 + r) * 8); t = ntT; p = ntP; } else { around.tile(u0c + c, v0r + r); t = around.outT; p = around.outP; }
            if (on && fill && (r == 0 || r == rows - 1 || c == 0 || c == cols - 1)) {   // the screen's edge: the game sends a new strip's colours a
                around.tile(u0c + c, v0r + r); if (around.outT == t) p = around.outP;    // frame or two after its tiles, so where the tile is the room's own, its colour (0.53)
            }
            if (on || fill) {                                            // else the picture ends here: its edge blocks get a side of their own
                if (liquid[t] != 0) k = LIQUID;
                else if (t < 0xA0 && !emptyTile[t]) k = SOLID | (shapedTile[t] ? 0 : FULL);        // full: hides a neighbour's side face
                else if (passable[t]) k = PASS;
            }
            gT[g] = (byte) t; gP[g] = (byte) p; gK[g] = (byte) k;
        }
        for (int r = r0 - 1; r < r1; r++) for (int c = c0 - 1; c < c1; c++) {       // item balls
            int g = (r - r0 + 1) * GC + c - c0 + 1;
            if (u8(gT[g]) != 0x88 || u8(gT[g + 1]) != 0x89 || u8(gT[g + GC]) != 0x8A || u8(gT[g + GC + 1]) != 0x8B) continue;
            gK[g] = gK[g + 1] = gK[g + GC] = gK[g + GC + 1] = ITEM;
            float x0 = (tx0 + c) * 8 - ox, y0 = -((ty0 + r) * 8 - oy);
            ball(x0 + 8, y0 - 7.5f, gP[g], x0, y0);
        }
        boolean far = fill && (r1 - r0) * (c1 - c0) > 3000;              // DIORAMA and FAR: cut-out blocks off screen get half the layers
        boolean backOff = back.equals("off"), text = (f[0x74] & 15) == 3 && f[0x1D] == 0 && u8(f[0x10B]) != 0xFF;
        nTrans = 0;
        // A block's side is only built if it can face the eye (the rest would be culled anyway).
        // Where the picture ends (no FILL SCREEN) the edge blocks get a side of their own, just inside the cut.
        float ex0 = fill ? -1e6f : 0.02f, ex1 = fill ? 1e6f : 255.98f, ey0 = fill ? 1e6f : -8.02f, ey1 = fill ? -1e6f : -231.98f;
        for (int r = r0; r < r1; r++) for (int c = gLo[r - r0]; c < gHi[r - r0]; c++) {
            int g = (r - r0 + 1) * GC + c - c0 + 1, wx = (tx0 + c) * 8, wy = (ty0 + r) * 8, t = u8(gT[g]), p = gP[g], k = gK[g];
            if (t == 0xFF || k == ITEM) continue;
            float x0 = wx - ox, x1 = x0 + 8, y0 = -(wy - oy), y1 = y0 - 8;
            float sx0 = Math.max(x0, ex0), sx1 = Math.min(x1, ex1), sy0 = Math.min(y0, ey0), sy1 = Math.max(y1, ey1);     // where its sides stand
            int kU = gK[g - GC], kD = gK[g + GC], kL = gK[g - 1], kR = gK[g + 1];
            uvRect(p, t);
            if (k == LIQUID) {
                // liquid volume: front face (wave pixels cut out), flat surface 2 px into the wave tile, open sides
                quad(x0, y1, zf, x1, y1, zf, x1, y0, zf, x0, y0, zf, u0, v1, u1, v1, u1, v0, u0, v0, 1f, 2);
                float ys = kU == LIQUID ? y0 : Math.min(y0 - 2, sy0);
                if (kU != LIQUID) {
                    float ua = u0, va = v0, ub = u1, vb = v1;
                    uvRect(p, liquid[t]);
                    quad(x0, ys, zf, x1, ys, zf, x1, ys, zb, x0, ys, zb, u0, v1, u1, v1, u1, v0, u0, v0, 0.92f, 0);
                    u0 = ua; v0 = va; u1 = ub; v1 = vb;
                }
                if ((kL & (LIQUID | SOLID)) == 0 && eyeX < sx0) quad(sx0, y1, zb, sx0, y1, zf, sx0, ys, zf, sx0, ys, zb, u0, v1, u1, v1, u1, v0, u0, v0, 0.7f, 0);
                if ((kR & (LIQUID | SOLID)) == 0 && eyeX > sx1) quad(sx1, y1, zf, sx1, y1, zb, sx1, ys, zb, sx1, ys, zf, u0, v1, u1, v1, u1, v0, u0, v0, 0.7f, 0);
                continue;
            }
            if ((t == 0xA0 || t == 0xA1) && !emptyTile[t]) {
                // door frame (walkable): a frame set into the wall, shallow so Samus stays visible walking through
                float zt = zb + D * 0.4f;
                quad(x0, y1, zt, x1, y1, zt, x1, y0, zt, x0, y0, zt, u0, v1, u1, v1, u1, v0, u0, v0, 0.9f, 0);
                if ((kU & SOLID) == 0 && eyeY > sy0) quad(x0, sy0, zt, x1, sy0, zt, x1, sy0, zb, x0, sy0, zb, u0, v0, u1, v0, u1, v1, u0, v1, 0.78f, 0);
                if ((kD & SOLID) == 0 && eyeY < sy1) quad(x0, sy1, zb, x1, sy1, zb, x1, sy1, zt, x0, sy1, zt, u0, v1, u1, v1, u1, v0, u0, v0, 0.45f, 0);
                if ((kL & SOLID) == 0 && eyeX < sx0) quad(sx0, y1, zb, sx0, y1, zt, sx0, y0, zt, sx0, y0, zb, u0, v1, u1, v1, u1, v0, u0, v0, 0.6f, 0);
                if ((kR & SOLID) == 0 && eyeX > sx1) quad(sx1, y1, zt, sx1, y1, zb, sx1, y0, zb, sx1, y0, zt, u0, v1, u1, v1, u1, v0, u0, v0, 0.6f, 0);
                continue;
            }
            if (k == PASS) {
                // walk-through tile drawn like a solid one (hidden passages, pipes, but also bushes and other decor):
                // the tile itself on the back wall, as in 2D, plus a faint see-through block (drawn later)
                if (!backOff) quad(x0, y1, backZ, x1, y1, backZ, x1, y0, backZ, x0, y0, backZ, u0, v1, u1, v1, u1, v0, u0, v0, 0.62f, 1);
                transCells[nTrans * 2] = r - r0; transCells[nTrans * 2 + 1] = c - c0; nTrans++; continue;
            }
            if ((k & SOLID) == 0) {
                // TIME BOMB SET and the rest of the escape's text: at the front, at full brightness
                if (text && t >= 0xDA && t <= 0xF4) quad(x0, y1, zf, x1, y1, zf, x1, y0, zf, x0, y0, zf, u0, v1, u1, v1, u1, v0, u0, v0, 1f, 2);
                else if (!backOff && !emptyTile[t]) quad(x0, y1, backZ, x1, y1, backZ, x1, y0, backZ, x0, y0, backZ, u0, v1, u1, v1, u1, v0, u0, v0, 0.62f, 1);
                continue;
            }
            if (shapedTile[t]) {
                // 8 layers through the block (overdraw stays modest)
                float step = Math.max(1f, D / 8f) * (far && (r < -1 || r > rows || c < -1 || c > cols) ? 2 : 1);
                for (float zz = zb + step / 2; zz < zf; zz += step) quad(x0, y1, zz, x1, y1, zz, x1, y0, zz, x0, y0, zz, u0, v1, u1, v1, u1, v0, u0, v0, 0.72f, 2);
                quad(x0, y1, zf, x1, y1, zf, x1, y0, zf, x0, y0, zf, u0, v1, u1, v1, u1, v0, u0, v0, 1f, 2);
                continue;
            }
            quad(x0, y1, zf, x1, y1, zf, x1, y0, zf, x0, y0, zf, u0, v1, u1, v1, u1, v0, u0, v0, 1f, 0);
            if ((kU & FULL) == 0 && eyeY > sy0) quad(x0, sy0, zf, x1, sy0, zf, x1, sy0, zb, x0, sy0, zb, u0, v0, u1, v0, u1, v1, u0, v1, 0.86f, 0);
            if ((kD & FULL) == 0 && eyeY < sy1) quad(x0, sy1, zb, x1, sy1, zb, x1, sy1, zf, x0, sy1, zf, u0, v1, u1, v1, u1, v0, u0, v0, 0.45f, 0);
            if ((kL & FULL) == 0 && eyeX < sx0) quad(sx0, y1, zb, sx0, y1, zf, sx0, y0, zf, sx0, y0, zb, u0, v1, u1, v1, u1, v0, u0, v0, 0.66f, 0);
            if ((kR & FULL) == 0 && eyeX > sx1) quad(sx1, y1, zf, sx1, y1, zb, sx1, y0, zb, sx1, y0, zf, u0, v1, u1, v1, u1, v0, u0, v0, 0.66f, 0);
        }
        // solid objects (doors, elevator, statues): slabs through the block depth, depth-tested with the blocks
        findSlabs(f, u8(f[0x74]) & 15);
        for (int s = 0; s < 64; s++) {
            int o = 0x200 + s * 4, y = u8(f[o]) + 1, t = u8(f[o + 1]), at = u8(f[o + 2]), x = u8(f[o + 3]);
            if (y >= 240 || !slab[s] || isHud(y, t, x)) continue;
            uvRect(4 + (at & 3), t);
            float ua = (at & 0x40) != 0 ? u1 : u0, ub = (at & 0x40) != 0 ? u0 : u1, va = (at & 0x80) != 0 ? v1 : v0, vb = (at & 0x80) != 0 ? v0 : v1;
            float X0 = x, X1 = x + 8, Y0 = -y, Y1 = -y - 8;
            float cut = platform[s] ? 1 : 0, vc = va + (vb - va) * cut / 8, Yc = Y0 - cut;   // the platform's top line is a 1 px highlight: at the front only
            for (float zz = zb + 0.5f; zz < zf; zz += 1f)
                quad(X0, Y1, zz, X1, Y1, zz, X1, Yc, zz, X0, Yc, zz, ua, vb, ub, vb, ub, vc, ua, vc, 0.72f, 2);
            quad(X0, Y1, zf, X1, Y1, zf, X1, Y0, zf, X0, Y0, zf, ua, vb, ub, vb, ub, va, ua, va, 1f, 2);
        }
        // backdrop plane, half-speed parallax. Texels are scaled for the plane's depth so one texel shows at the size
        // of one game pixel. 256x256 repeating texture.
        caveStart = nv; caveCount = 0;
        if (cave && bdOk && f[0x1D] == 0) {       // not on the title, password, game over and ending screens
            float z = -D * 3 - 24, X0 = -1400, X1 = 1656, Yt = 900, Yb = -1300, k = 0.5f;
            float sc = (camDist - z) / camDist;
            float ua = (X0 - 128) / (256 * sc) + accX * k / 256f, ub = (X1 - 128) / (256 * sc) + accX * k / 256f;
            float va = (-Yt - 120) / (256 * sc) + accY * k / 256f, vb = (-Yb - 120) / (256 * sc) + accY * k / 256f;
            quad(X0, Yb, z, X1, Yb, z, X1, Yt, z, X0, Yt, z, ua, vb, ub, vb, ub, va, ua, va, 1, 3);
            caveCount = nv - caveStart;
        }
        // see-through blocks (passable tiles that look solid), drawn blended after the scene
        transStart = nv;
        for (int i = 0; i < nTrans; i++) {
            int r = transCells[i * 2] + r0, c = transCells[i * 2 + 1] + c0, g = (r - r0 + 1) * GC + c - c0 + 1;
            float x0 = (tx0 + c) * 8 - ox, x1 = x0 + 8, y0 = -((ty0 + r) * 8 - oy), y1 = y0 - 8;
            float sx0 = Math.max(x0, ex0), sx1 = Math.min(x1, ex1), sy0 = Math.min(y0, ey0), sy1 = Math.max(y1, ey1);
            uvRect(gP[g], u8(gT[g]));
            quad(x0, y1, zf, x1, y1, zf, x1, y0, zf, x0, y0, zf, u0, v1, u1, v1, u1, v0, u0, v0, 1.1f, 6);
            if ((gK[g - GC] & (FULL | PASS)) == 0) quad(x0, sy0, zf, x1, sy0, zf, x1, sy0, zb, x0, sy0, zb, u0, v0, u1, v0, u1, v1, u0, v1, 0.95f, 6);
            if ((gK[g + GC] & (FULL | PASS)) == 0) quad(x0, sy1, zb, x1, sy1, zb, x1, sy1, zf, x0, sy1, zf, u0, v1, u1, v1, u1, v0, u0, v0, 0.6f, 6);
            if ((gK[g - 1] & (FULL | PASS)) == 0) quad(sx0, y1, zb, sx0, y1, zf, sx0, y0, zf, sx0, y0, zb, u0, v1, u1, v1, u1, v0, u0, v0, 0.75f, 6);
            if ((gK[g + 1] & (FULL | PASS)) == 0) quad(sx1, y1, zf, sx1, y1, zb, sx1, y0, zb, sx1, y0, zf, u0, v1, u1, v1, u1, v0, u0, v0, 0.75f, 6);
        }
        transCount = nv - transStart;
        // Other sprites: cut-outs in the middle of the block depth, drawn last WITHOUT depth testing, so anything that
        // overlaps terrain in the original (crawlers on walls, items on pedestals) is never cut off by a block.
        spriteStart = nv;
        boolean found = false;
        {   // light: centre of Samus = the palette-0 sprites around the lowest-numbered one (was the top of one tile)
            int ax = -1, ay = 0, bx0 = 999, by0 = 999, bx1 = -999, by1 = -999;
            for (int s = 0; s < 64; s++) {
                int o = 0x200 + s * 4, y = u8(f[o]) + 1, t = u8(f[o + 1]), at = u8(f[o + 2]), x = u8(f[o + 3]);
                if (y >= 240 || (at & 3) != 0 || isHud(y, t, x) || slab[s]) continue;
                if (ax < 0) { ax = x; ay = y; }
                if (Math.abs(x - ax) > 24 || Math.abs(y - ay) > 40) continue;
                bx0 = Math.min(bx0, x); by0 = Math.min(by0, y); bx1 = Math.max(bx1, x + 8); by1 = Math.max(by1, y + 8);
            }
            int[] sam = samusOnScreen(f);
            float tx = lightX, ty = lightY;
            if (sam != null) { found = true; tx = sam[0]; ty = -sam[1]; }               // from the game's own RAM
            else if (ax >= 0) { found = true; tx = (bx0 + bx1) / 2f; ty = -(by0 + by1) / 2f; }
            // ease toward the target: Samus never moves far in a frame, so a stray detection can't strobe the room
            float k = lightAmt < 0.05f ? 1f : 0.35f;
            lightX += (tx - lightX) * k; lightY += (ty - lightY) * k;
            lightMiss = found ? 0 : Math.min(lightMiss + 1, 999);
            hasLight = lightMiss < 45;
            lightAmt += ((hasLight ? 1f : 0f) - lightAmt) * 0.08f;
        }
        // enemies, doors and power-ups past the screen, under the game's own sprites, in OAM's order: items under doors (door $B0 on
        // top) under enemies (slot $50 on top)
        if (fill) for (int j = 0; j < 12; j++) {
            EnSlot E = EN_ORD[j] < 6 ? en[EN_ORD[j]] : ob[EN_ORD[j] - 6];
            if (!E.show) continue;
            for (int k = E.n - 1; k >= 0; k--) {
                int at = E.a[k] & 255;
                uvRect(4 + (at & 3), E.t[k] & 255);
                float ua = (at & 0x40) != 0 ? u1 : u0, ub = (at & 0x40) != 0 ? u0 : u1, va = (at & 0x80) != 0 ? v1 : v0, vb = (at & 0x80) != 0 ? v0 : v1;
                float X0 = E.x[k], X1 = X0 + 8, Y0 = -E.y[k], Y1 = Y0 - 8;
                quad(X0, Y1, 0, X1, Y1, 0, X1, Y0, 0, X0, Y0, 0, ua, vb, ub, vb, ub, va, ua, va, 1f, (at & 0x20) != 0 ? 5 : 2);
            }
        }
        for (int s = 63; s >= 0; s--) {          // back to front, so lower OAM slots end up on top like the NES
            int o = 0x200 + s * 4, y = u8(f[o]) + 1, t = u8(f[o + 1]), at = u8(f[o + 2]), x = u8(f[o + 3]);
            if (y >= 240 || isHud(y, t, x) || slab[s]) continue;
            uvRect(4 + (at & 3), t);
            float ua = (at & 0x40) != 0 ? u1 : u0, ub = (at & 0x40) != 0 ? u0 : u1, va = (at & 0x80) != 0 ? v1 : v0, vb = (at & 0x80) != 0 ? v0 : v1;
            float X0 = x, X1 = x + 8, Y0 = -y, Y1 = -y - 8;
            quad(X0, Y1, 0, X1, Y1, 0, X1, Y0, 0, X0, Y0, 0, ua, vb, ub, vb, ub, va, ua, va, 1f, (at & 0x20) != 0 ? 5 : 2);
        }
        // HUD sprites in viewport pixels (drawn with an orthographic matrix)
        hudStart = nv;
        float asp = 256f * 8 / 7 / 224f, rw = W, rh = W / asp;
        if (rh > H) { rh = H; rw = H * asp; }
        float sx = rw / 256f, sy = rh / 224f, ry = fill ? 0 : (H - rh) / 2;
        int hudMin = 256;                                                     // the leftmost sprite of the status line
        for (int s = 0; s < 64; s++) { int o = 0x200 + s * 4, y = u8(f[o]) + 1, x = u8(f[o + 3]); if (y < 240 && isHud(y, u8(f[o + 1]), x)) hudMin = Math.min(hudMin, x); }
        float rx = fill ? Math.max(0, hudLeft + 4 * sx - (hudMin - 1) * sx) : (W - rw) / 2;    // filled: at the window's own corner, clear of any menu button
        for (int k = fill ? 0 : 4; k < 5; k++) {           // 0-3: its outline, in black, for bright walls behind it
            if (k == 4) hudText = nv;
            for (int s = 0; s < 64; s++) {
                int o = 0x200 + s * 4, y = u8(f[o]) + 1, t = u8(f[o + 1]), at = u8(f[o + 2]), x = u8(f[o + 3]);
                if (y >= 240 || !isHud(y, t, x) || t == 0xFF) continue;
                uvRect(4 + (at & 3), t);
                float ua = (at & 0x40) != 0 ? u1 : u0, ub = (at & 0x40) != 0 ? u0 : u1, va = (at & 0x80) != 0 ? v1 : v0, vb = (at & 0x80) != 0 ? v0 : v1;
                float X0 = rx + (x + HUD_DX[k]) * sx, X1 = X0 + 8 * sx, Y0 = ry + (y - 8 + HUD_DY[k]) * sy, Y1 = Y0 + 8 * sy;
                quad(X0, Y1, 0, X1, Y1, 0, X1, Y0, 0, X0, Y0, 0, ua, vb, ub, vb, ub, va, ua, va, k == 4 ? 1f : 0f, 4);
            }
        }
    }
    private static final int[] HUD_DX = { -1, 1, 0, 0, 0 }, HUD_DY = { 0, 0, -1, 1, 0 };
    private static final int[] EN_ORD = { 11, 10, 6, 7, 8, 9, 0, 1, 2, 3, 4, 5 };

    // ------------------------------------------------------------------ enemies past the screen (0.54)
    // The game draws an enemy only once all of it is on its screen (IsObjectVisible, bank 7 $DFDF), and one waiting to come on
    // (status 1 or 2, not drawn yet) stands still until then, so with FILL SCREEN enemies popped in at the old screen's edge. Each
    // enemy slot the game didn't draw this frame ($0405 bit 1 clear) is drawn here instead, from its RAM and the ROM's frame data
    // (the game's own sprite drawer, redone), where it stands in the room, once some of it is past the screen (then until the game
    // draws it). A waiting enemy has no frame yet: the first of its animation is used. Its place: its name table is the screen's, or
    // the other one, which is to the right (below in a shaft) mid-scroll; with the screen square on a room, on the side a room was
    // just loaded on (the map position moved), else the side the screen came from, kept; with nothing to go on, the side whose room
    // the other name table holds. Moved on by how far the screen scrolled since the game drew its enemies (the frame before's
    // scroll). One that leaves its slot past the screen is drawn 2 more frames (pipe bugs blink in and out every other frame).
    // Same as gl3d.c.
    private static final class EnSlot {
        int n, hold; boolean ours, show, game;          // game: the game drew it
        final short[] x = new short[48], y = new short[48]; final byte[] t = new byte[48], a = new byte[48];
    }
    private final EnSlot[] en = { new EnSlot(), new EnSlot(), new EnSlot(), new EnSlot(), new EnSlot(), new EnSlot() };
    /** 0.55: power-ups and door bubbles the same way. 0-3: the doors in object slots $80-$B0, 4-5: the two power-up items ($0748, $0750) */
    private final EnSlot[] ob = { new EnSlot(), new EnSlot(), new EnSlot(), new EnSlot(), new EnSlot(), new EnSlot() };
    private EnSlot enTmp = new EnSlot();
    private boolean sdHas;
    private int sdVert, sdS, sdCur, sdMp, enSide, enLastU = Integer.MIN_VALUE, enLastVert;
    private static final int[] EN_BANK = { 1, 2, 4, 3, 5 };
    private void enForget() {
        for (EnSlot e : en) { e.n = 0; e.hold = 0; e.ours = e.show = e.game = false; }
        for (EnSlot e : ob) { e.n = 0; e.hold = 0; e.ours = e.show = e.game = false; }
        sdHas = false; enSide = 0; enLastU = Integer.MIN_VALUE;
    }
    private static int enRb(byte[] r, int bank, int a) { int o = 16 + (a >= 0xC000 ? 7 : bank) * 0x4000 + (a & 0x3FFF); return r != null && o < r.length ? r[o] & 255 : 0xFF; }
    private static int enRw(byte[] r, int bank, int a) { return enRb(r, bank, a) | enRb(r, bank, a + 1) << 8; }
    private static int enSb(int v) { return v > 127 ? v - 256 : v; }
    /** ObjectCntrl as the game sets it for the slot (a frozen or a dropped item's palette; FrameCount moves on after the enemies are drawn) */
    private static int enOc(byte[] f, int x) {
        int fc = (u8(f[0x2D]) - 1) & 0xFF, st = u8(f[WR + x]), oc = 0;
        if (st == 4) { oc = 0xA1; if (u8(f[0x40D + x]) < 0x0B && (fc & 2) != 0) oc = (oc << 1) & 0xFF; }
        else if (st == 5) oc = 0xA0 | ((fc & 2) >> 1);
        if ((f[0x40F + x] & 0x80) != 0 && (oc & 0x80) == 0) oc = 0xA3;
        return oc;
    }
    /** a waiting enemy's first frame: the start of its animation, as the game will pick it */
    private static int enPredict(byte[] r, byte[] f, int bank, int x) {
        int fl = u8(f[0x405 + x]), bit = (fl & 0x80) != 0 ? (fl >> 2) & 1 : fl & 1, y = ((u8(f[WR + x + 0x0E]) << 1) | bit) & 0xFF;
        return enRb(r, bank, (u8(f[0x47]) | u8(f[0x48]) << 8) + enRb(r, bank, 0x963B + y));
    }
    /** an enemy's frame fr into E, with the enemy at ry, rx on screen; false: nothing to draw (or an explosion) */
    private static boolean enDecode(byte[] r, byte[] f, int bank, int fr, int oc, int ry, int rx, EnSlot E) {
        E.n = 0;
        if (fr == 0xF7) return false;
        int tbl = (fr & 0x80) != 0 ? u8(f[0x43]) | u8(f[0x44]) << 8 : u8(f[0x41]) | u8(f[0x42]) << 8;
        return enSprites(r, bank, enRw(r, bank, tbl + ((fr * 2) & 0xFF)), u8(f[0x45]) | u8(f[0x46]) << 8, true, oc, ry, rx, E);
    }
    /** the frame at fp's sprites into E (DrawSpriteObject, bank 7 $DF19), placed from the table at places, with the thing at ry, rx on
     * screen; enemy: placement 1 is nothing (the enemy drawer's rule) */
    private static boolean enSprites(byte[] r, int bank, int fp, int places, boolean enemy, int oc, int ry, int rx, EnSlot E) {
        E.n = 0;
        int C = enRb(r, bank, fp), a05 = ((C >> 4) & 3) | (C & 0xC0) | 0x20, c04 = C ^ ((oc & 0x10) << 2);
        if ((oc & 0x80) != 0) a05 = (C & 0xC0) | (oc & 0x7F);
        int pi = 2 * (C & 15); if (enemy && pi == 2) return false;
        int pp = enRw(r, bank, places + pi), i = 3, p = 0, dy = 0, dx = 0;
        for (int g = 0; g < 96; g++) {
            int t = enRb(r, bank, fp + i);
            if (t < 0xFC) {
                int py = enRb(r, bank, pp + p), px = enRb(r, bank, pp + p + 1);
                if ((py & 0xF0) == 0x80 || (px & 0xF0) == 0x80) { E.n = 0; return false; }
                int ddy = (c04 & 0x80) != 0 ? -enSb(py) - 8 : enSb(py), ddx = (c04 & 0x40) != 0 ? -enSb(px) - 8 : enSb(px);
                if (E.n < 48) { E.y[E.n] = (short) (ry + dy + ddy); E.x[E.n] = (short) (rx + dx + ddx); E.t[E.n] = (byte) t; E.a[E.n] = (byte) (a05 ^ ((oc << 2) & 0x40)); E.n++; }
                p += 2; i++;
            } else if (t == 0xFC) { dy += enSb(enRb(r, bank, fp + i + 1)); dx += enSb(enRb(r, bank, fp + i + 2)); i += 3; }
            else if (t == 0xFD) { int nb = enRb(r, bank, fp + i + 1); a05 = (oc & 0x80) != 0 ? (nb & 0xC0) | (oc & 0x7F) : nb; i += 2; }
            else if (t == 0xFE) { p += 2; i++; }
            else break;
        }
        return E.n > 0;
    }
    private static boolean enInside(EnSlot E) {
        for (int k = 0; k < E.n; k++) if (E.x[k] < 0 || E.x[k] + 8 > 256 || E.y[k] < 0 || E.y[k] + 8 > 240) return false;
        return true;
    }
    /** with nothing else to go on: the side whose room the other name table holds (at least half its tiles), else 0 */
    private int enFitSide(byte[] f, int vert) {
        int cur = f[0xFF] & 1, tbl = vert != 0 ? (cur ^ 1) * 2 : cur ^ 1, best = 480, side = 0;
        for (int s = -1; s <= 1; s += 2) {
            int hit = around.fitTable(f, tbl, vert != 0 ? 0 : s, vert != 0 ? s : 0);
            if (hit > best) { best = hit; side = s; }
        }
        return side;
    }
    /** once a frame (a fresh snapshot); placed: the place on the map was found this frame */
    private void enUpdate(byte[] f, boolean placed) {
        byte[] r = rom; int area = f[0x74] & 15;
        if (f[0x1D] != 0 || u8(f[0x1E]) != 3 || area > 4 || r == null) { enForget(); return; }
        int bank = EN_BANK[area], vert = (f[0xFA] >> 3) & 1, ring = vert != 0 ? 480 : 512, SY = u8(f[0xFC]), SX = u8(f[0xFD]), cur = f[0xFF] & 1;
        int S = vert != 0 ? SY : SX, mp = vert != 0 ? u8(f[0x4F]) : u8(f[0x50]);
        if (sdHas && sdVert != vert) { enSide = 0; sdHas = false; }
        if (S != 0) enSide = 1;
        else if (sdHas) {
            if (mp != sdMp) enSide = ((mp - sdMp) & 31) < 16 ? 1 : -1;
            else if (sdS != 0) enSide = sdCur != cur ? -1 : 1;
        }
        sdHas = true; sdVert = vert; sdS = S; sdCur = cur; sdMp = mp;
        if (enSide == 0 && placed) enSide = enFitSide(f, vert);
        int nowO = vert != 0 ? SY + cur * 240 : SX + cur * 256, pc = f[PRV + 2] & 1;
        int useO = f[PRV + 3] != 0 ? (vert != 0 ? u8(f[PRV]) + pc * 240 : u8(f[PRV + 1]) + pc * 256) : nowO;
        int delta = fmod(nowO - useO + ring / 2, ring) - ring / 2;
        boolean keep = enLastU != Integer.MIN_VALUE && enLastVert == vert;
        int shift = keep ? fmod(useO - enLastU + ring / 2, ring) - ring / 2 : 0;
        enLastU = useO; enLastVert = vert;
        for (int x = 0x50; x >= 0; x -= 0x10) {
            EnSlot E = en[x >> 4]; int st = u8(f[WR + x]), fr = u8(f[WR + x + 3]); boolean was = E.show || E.game;
            E.show = false; E.game = false;
            if (st != 0 && fr != 0xF7 && (f[0x405 + x] & 2) != 0) { E.n = 0; E.ours = false; E.hold = 0; E.game = true; continue; }    // the game drew it
            if (st != 0 && fr != 0xF7) {
                int ry = u8(f[0x400 + x]) - SY, rx = u8(f[0x401 + x]) - SX, other = (f[WR + x + 7] ^ cur) & 1, sd = enSide != 0 ? enSide : 1;
                if (vert != 0) { if (other != 0) ry += SY != 0 ? 240 : 240 * sd; ry += delta; }
                else { if (other != 0) rx += SX != 0 ? 256 : 256 * sd; rx += delta; }
                if (enDecode(r, f, bank, st == 1 ? enPredict(r, f, bank, x) : fr, enOc(f, x), ry, rx, enTmp)) {
                    // all on the screen: the game's to draw, but one shown the frame before (here or by the game) goes on being drawn
                    // here: the game draws an enemy only while its whole hit box is on screen, a little wider than its picture
                    en[x >> 4] = enTmp; enTmp = E; E = en[x >> 4];
                    E.ours = true; E.hold = 0; E.game = false; E.show = was || !enInside(E); continue;
                }
            }
            if (E.ours && st == 0 && !enInside(E)) E.hold = 2;
            E.ours = false;
            if (E.hold > 0 && keep) {
                for (int k = 0; k < E.n; k++) { if (vert != 0) E.y[k] = (short) (E.y[k] - shift); else E.x[k] = (short) (E.x[k] - shift); }
                E.hold--; E.show = true;
            } else { E.hold = 0; E.n = 0; }
        }
        // Doors and power-ups (0.55), the same way, but the game draws them after Samus scrolls the screen, so with this frame's
        // scroll. A door's own ObjectOnScreen ($030B) says whether the game drew it; an item's is worked out (IsObjectVisible, and the
        // game draws an item only where its room tile is clear, $A0 up). Doors are behind the background, as the game has them: past
        // the screen nothing hides them (on the NES screen the background hides almost none of a bubble). Nothing is held once it's gone.
        for (int i = 0; i < 6; i++) {
            EnSlot E = ob[i]; boolean was = E.show || E.game, here = false, game = false; int Y = 0, X = 0, nt = 0, fr = 0, oc = 0, orb = -1;
            E.show = false; E.game = false; E.hold = 0;
            if (i < 4) {
                int x = 0x80 + i * 16, t = u8(f[0x307 + x]);
                if (f[0x300 + x] != 0 && u8(f[0x303 + x]) != 0xF7) {
                    here = true; game = f[0x30B + x] != 0; Y = u8(f[0x30D + x]); X = u8(f[0x30E + x]); nt = u8(f[0x30C + x]); fr = u8(f[0x303 + x]);
                    oc = 0xA0 | (t == 3 ? 1 : t) | ((x & 0x10) ^ 0x10);          // its colour, and the right-hand ones mirrored (bank 1 $8BB1)
                }
            } else {
                int j = (i - 4) * 8, ty = u8(f[0x748 + j]);
                Y = u8(f[0x749 + j]); X = u8(f[0x74A + j]); nt = u8(f[0x74B + j]);
                if (ty != 0xFF && u8(f[NT + (vert != 0 ? (nt & 1) * 2 : nt & 1) * 0x400 + (Y >> 3) * 32 + (X >> 3)]) >= 0xA0) {
                    here = true; fr = (ty & 15) | 0x50; oc = 0x80 | ((((u8(f[0x2D]) - 1) & 0xFF) >> 1) & 3);   // UpdateItems, bank 7 $DB37
                    orb = ty == 7 ? 1 : (ty == 6 || ty == 2) ? 0 : -1;                                       // a beam's orb: its second sprite's own palette
                }
            }
            if (here && game) { E.n = 0; E.ours = false; E.game = true; continue; }
            if (here) {
                int ry = Y - SY, rx = X - SX, other = (nt ^ cur) & 1, sd = enSide != 0 ? enSide : 1;
                if (vert != 0) { if (other != 0) ry += SY != 0 ? 240 : 240 * sd; } else { if (other != 0) rx += SX != 0 ? 256 : 256 * sd; }
                int r9 = obDecode(r, bank, fr, oc, ry, rx, enTmp);
                if (r9 >= 0) {
                    if (i >= 4 && obGvis(f, Y, X, nt, r9)) { E.n = 0; E.ours = false; E.game = true; continue; }
                    if (orb >= 0 && enTmp.n > 1) enTmp.a[1] = (byte) orb;
                    ob[i] = enTmp; enTmp = E; E = ob[i];
                    E.ours = true; E.hold = 0; E.game = false; E.show = was || !enInside(E); continue;
                }
            }
            E.ours = false; E.n = 0;
        }
    }
    /** an object's frame (DrawFrame, bank 7 $DE4A: FramePtrTable $860B and PlacePtrTable $86DF, the same in every area bank) into E;
     * the radius IsObjectVisible tests, or -1: nothing to draw */
    private static int obDecode(byte[] r, int bank, int fr, int oc, int ry, int rx, EnSlot E) {
        E.n = 0;
        if (fr == 0xF7) return -1;
        int fp = enRw(r, bank, 0x860B + ((fr * 2) & 0xFF));
        return enSprites(r, bank, fp, 0x86DF, false, oc, ry, rx, E) ? enRb(r, bank, fp + 2) : -1;
    }
    /** IsObjectVisible (bank 7 $DFDF) with this frame's scroll: the game draws a thing only while this holds */
    private static boolean obGvis(byte[] f, int Y, int X, int nt, int r9) {
        int SY = u8(f[0xFC]), SX = u8(f[0xFD]), other = (nt ^ f[0xFF]) & 1, y10 = (Y - SY) & 0xFF, x0E = (X - SX) & 0xFF;
        if ((f[0x49] & 2) != 0) return other != 0 ? X < SX && r9 + x0E < 256 : X >= SX && r9 < x0E;
        if (other != 0) return Y < SY && ((r9 + ((y10 - 16) & 0xFF)) & 0xFF) < 0xF0;
        return Y >= SY && r9 < y10;
    }

    @Override public void onDrawFrame(GL10 unused) {
        boolean isNew;
        synchronized (lock) {
            isNew = fresh;
            if (fresh) { byte[] t = current; current = pending; pending = t; fresh = false; }
        }
        byte[] f = current;
        if (isNew) pending(f);
        view(f);
        buildAtlas(f);
        followScroll();
        if (isNew) { staleC = edgeUnsent(); prevOx = ox; }
        byte[] r = rom;
        if (r != null && r != around.loaded()) around.load(r);
        fill = wide && around.place(f, ox, oy);
        if (isNew) enUpdate(f, fill);
        if (fill) { fillMiss = 0; setFilling(true); }
        else if (!wide || f[0x1D] != 0 || ++fillMiss > 30) setFilling(false);      // not for the moment a room loads

        // camera eases toward the preset
        float[] pr = preset(camPreset);
        pitch += (pr[0] - pitch) * 0.12f; yaw += (pr[1] - yaw) * 0.12f; zoom += (pr[2] - zoom) * 0.12f;
        int bgc = rgb(u8(f[PAL]));
        float br = ((bgc >> 16) & 255) / 255f, bg = ((bgc >> 8) & 255) / 255f, bb = (bgc & 255) / 255f;
        float[] tint = tint(f);
        float fr = 0, fg = 0, fbb = 0;                       // fades go to NES black ($0F)
        GLES20.glClearColor(fr, fg, fbb, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glEnable(GLES20.GL_CULL_FACE);

        float fov = 32f, asp = W / (float) H;
        float halfH = Math.max(112f, 128f * 8 / 7 / asp) / zoom;
        float dist = halfH / (float) Math.tan(Math.toRadians(fov / 2)) + depth;
        camDist = dist;
        double p = Math.toRadians(pitch), y = Math.toRadians(yaw);
        float cx = 128, cy = -120;
        float ex = cx + (float) (dist * Math.sin(y) * Math.cos(p)), ey = cy + (float) (dist * Math.sin(p)), ez = (float) (dist * Math.cos(y) * Math.cos(p));
        float[] proj = new float[16], viewM = new float[16], stretch = new float[16], tmp = new float[16], mvp = new float[16];
        Matrix.perspectiveM(proj, 0, fov, asp, 10, 5000);
        Matrix.setLookAtM(viewM, 0, ex, ey, ez, cx, cy, 0, 0, 1, 0);
        Matrix.setIdentityM(stretch, 0);
        stretch[0] = 8f / 7f; stretch[12] = 128 - 128 * 8f / 7f;     // NES pixels are 8:7
        Matrix.multiplyMM(tmp, 0, viewM, 0, stretch, 0);
        Matrix.multiplyMM(mvp, 0, proj, 0, tmp, 0);
        buildScene(f, mvp, 128 + (ex - 128) * 7 / 8, ey);
        if (cave) buildBackdrop(f);    // after buildScene: uses its emptyTile[]; the plane shows from the next frame

        if (fb.capacity() < nv * 7) fb = ByteBuffer.allocateDirect(verts.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.clear(); fb.put(verts, 0, nv * 7); fb.position(0);
        GLES20.glUseProgram(prog);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, nv * 7 * 4, fb, GLES20.GL_STREAM_DRAW);
        int stride = 7 * 4;
        GLES20.glEnableVertexAttribArray(aPos); GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, stride, 0);
        GLES20.glEnableVertexAttribArray(aUv); GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, stride, 12);
        GLES20.glEnableVertexAttribArray(aShade); GLES20.glVertexAttribPointer(aShade, 1, GLES20.GL_FLOAT, false, stride, 20);
        GLES20.glEnableVertexAttribArray(aKind); GLES20.glVertexAttribPointer(aKind, 1, GLES20.GL_FLOAT, false, stride, 24);
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0);
        GLES20.glUniform3f(uBg, br, bg, bb);
        GLES20.glUniform1i(uEdge, fill ? 2 : 1);              // clip to the NES screen window, unless it's carried on past it
        GLES20.glUniform1f(uLightOn, light ? lightAmt : 0);
        GLES20.glUniform2f(uLight, lightX, lightY);
        GLES20.glUniform3f(uTint, tint[0], tint[1], tint[2]);
        GLES20.glUniform3f(uFog, fr, fg, fbb);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, atlasTex); GLES20.glUniform1i(uTex, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, caveTex); GLES20.glUniform1i(uCave, 1);
        if (maskDirty) {
            mask.position(0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE2); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex);
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, 256, 240, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, mask);
            maskDirty = false;
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex); GLES20.glUniform1i(uMask, 2);
        GLES20.glUniform1i(uMode, 0); GLES20.glUniform1f(uAlpha, 1f);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, caveStart);
        if (caveCount > 0) { GLES20.glUniform1i(uMode, 1); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, caveStart, caveCount); }
        if (transCount > 0) {   // see-through blocks: blended, no depth writes
            GLES20.glUniform1i(uMode, 0); GLES20.glUniform1f(uAlpha, 0.42f);
            GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            GLES20.glDepthMask(false);
            GLES20.glCullFace(GLES20.GL_FRONT); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, transStart, transCount);    // their far insides first, or they look open
            GLES20.glCullFace(GLES20.GL_BACK); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, transStart, transCount);
            GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND); GLES20.glUniform1f(uAlpha, 1f);
        }
        if (hudStart > spriteStart) {   // sprites (after the see-through blocks, so Samus shows clearly inside them)
            GLES20.glUniform1i(uMode, 0);
            GLES20.glDisable(GLES20.GL_DEPTH_TEST);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, spriteStart, hudStart - spriteStart);
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        }
        if (nv > hudStart) {    // HUD: orthographic, viewport pixels, no depth
            float[] ortho = new float[16];
            Matrix.orthoM(ortho, 0, 0, W, H, 0, -1, 1);
            GLES20.glDisable(GLES20.GL_DEPTH_TEST);
            GLES20.glDisable(GLES20.GL_CULL_FACE);
            GLES20.glUniformMatrix4fv(uMvp, 1, false, ortho, 0);
            if (hudText > hudStart) { GLES20.glUniform1i(uMode, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, hudStart, hudText - hudStart); }
            GLES20.glUniform1i(uMode, 2);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, hudText, nv - hudText);
        }
    }

    private void setFilling(boolean on) {
        if (filling == on) return;
        filling = on;
        Runnable r = onFilling;
        if (r != null) r.run();
    }

    private static float[] preset(String n) {
        switch (n) {
            case "diorama": return new float[] { 30, -24, 0.92f };
            case "side": return new float[] { 0, 0, 1 };
            case "low": return new float[] { -10, 18, 1.05f };
            case "far": return new float[] { 22, 0, 0.62f };
            default: return new float[] { 16, 0, 1 };
        }
    }

    private static float[] tint(byte[] f) {
        float[] best = { .5f, .5f, .5f }; int bl = -1;
        for (int i = 1; i < 4; i++) {
            int c = rgb(u8(f[PAL + i])), l = ((c >> 16) & 255) * 3 + ((c >> 8) & 255) * 6 + (c & 255);
            if (l > bl) { bl = l; best = new float[] { ((c >> 16) & 255) / 255f, ((c >> 8) & 255) / 255f, (c & 255) / 255f }; }
        }
        return best;
    }

    /** Samus's centre on screen from RAM (object slot $0300: $0300 action, $030C nametable, $030D Y, $030E X), or
     *  null outside normal play. Colour matching alone also caught frozen enemies and beam shots. $030C is the
     *  nametable along the room's scroll direction, so take whichever reading puts her on the screen. */
    private int[] samusOnScreen(byte[] f) {
        int mode = u8(f[0x1E]);                        // 3 = in play, 8 = Samus's entrance
        if (u8(f[0x1D]) != 0 || (mode != 3 && mode != 8) || u8(f[0x300]) == 0) return null;
        int h = u8(f[0x30C]) & 1, X = u8(f[0x30E]), Y = u8(f[0x30D]);
        // h is the nametable along the scroll direction. In side-scrolling rooms the vertical nametable bit can be
        // set while the screen doesn't scroll vertically (mirrored), so the height is also tried modulo 240.
        for (int k = 0; k < 4; k++) {
            int sx = fmod(X + ((k & 1) == 0 ? 256 * h : 0) - ox, 512);
            int sy = fmod(Y + ((k & 1) == 1 ? 240 * h : 0) - oy, 480);
            if (k >= 2) sy %= 240;
            if (sx < 256 && sy < 240) return new int[] { sx, sy };
        }
        return null;
    }
    static int fmod(int a, int b) { int m = a % b; return m < 0 ? m + b : m; }      // Math.floorMod needs Android 7
    static int fdiv(int a, int b) { int q = a / b; if ((a % b != 0) && ((a < 0) != (b < 0))) q--; return q; }
}
