package com.jack.metroiddual;

import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** SETTINGS > CONTROLS > CONTROLLER BUTTONS: which key does what, and the combos (0.57, Dual Playbook 05 "Remapping" and
 *  "Combos"; Metroid Fusion Dual 0.12's Keymap, after Portrait of Ruin Dual 0.21-0.24 and Secret of Mana Dual 0.23).
 *
 *  Any key; a key already in use swaps with the one it replaces; pad and keyboard keys are separate (a keyboard key added
 *  to a function leaves its pad key); BACK is never bound. One COMBO KEY (L3), and a key per combo pressed while it's held.
 *  The page's rows are the functions (0 to COUNT-1, Nes.BUTTON_NAMES), then the COMBO KEY, then a row a combo.
 *
 *  Stored by index, so new functions and combos go at the end: pref "keyBinds" is 0.56's JSON object {"keycode": index}
 *  (an older version still reads it), pref "comboBinds" is "comboKey|code:combo,...". Plain Java (only KeyEvent's
 *  constants, which javac copies in), so tests/keymap runs it on the PC. */
final class Keymap {
    static final int UP = 0, DOWN = 1, LEFT = 2, RIGHT = 3, B = 4, A = 5, SELECT = 6, START = 7, TURBO_B = 8, TURBO_A = 9,
            MENU = 10, FAST = 11, SAVE = 12, LOAD = 13, VIEW3D = 14, DEPTH_IN = 15, DEPTH_OUT = 16, PANEL = 17, REWIND = 18,
            COUNT = 19;
    /** The NES's own buttons, the ones that go to the game (the rest are the app's). */
    static boolean gameButton(int f) { return f >= 0 && f <= START; }

    /** 0.56's keys, and REWIND (0.57, held) with none: every pad button already does something; its combo is L3 & X.
     *  By position: the pad's bottom face button is the NES's B, the right one A, left TURBO B, top TURBO A. */
    static final int[][] DEFAULTS = {
            { KeyEvent.KEYCODE_DPAD_UP, UP }, { KeyEvent.KEYCODE_DPAD_DOWN, DOWN },
            { KeyEvent.KEYCODE_DPAD_LEFT, LEFT }, { KeyEvent.KEYCODE_DPAD_RIGHT, RIGHT },
            { KeyEvent.KEYCODE_BUTTON_A, B }, { KeyEvent.KEYCODE_BUTTON_B, A },
            { KeyEvent.KEYCODE_BUTTON_X, TURBO_B }, { KeyEvent.KEYCODE_BUTTON_Y, TURBO_A },
            { KeyEvent.KEYCODE_BUTTON_SELECT, SELECT }, { KeyEvent.KEYCODE_BUTTON_START, START },
            { KeyEvent.KEYCODE_BUTTON_MODE, MENU }, { KeyEvent.KEYCODE_BUTTON_R1, FAST },
            { KeyEvent.KEYCODE_BUTTON_L2, SAVE }, { KeyEvent.KEYCODE_BUTTON_R2, LOAD },
            { KeyEvent.KEYCODE_Z, B }, { KeyEvent.KEYCODE_X, A },
            { KeyEvent.KEYCODE_SHIFT_RIGHT, SELECT }, { KeyEvent.KEYCODE_ENTER, START },
            { KeyEvent.KEYCODE_ESCAPE, MENU }, { KeyEvent.KEYCODE_TAB, FAST },
            { KeyEvent.KEYCODE_F5, SAVE }, { KeyEvent.KEYCODE_F7, LOAD },
            { KeyEvent.KEYCODE_F2, VIEW3D }, { KeyEvent.KEYCODE_BUTTON_THUMBR, VIEW3D },
            { KeyEvent.KEYCODE_PAGE_UP, DEPTH_IN }, { KeyEvent.KEYCODE_PAGE_DOWN, DEPTH_OUT },
            { KeyEvent.KEYCODE_BUTTON_L1, PANEL }, { KeyEvent.KEYCODE_F4, PANEL },
    };

    /** The combos, in the playbook's order (their indices are stored). Slot 1 is the SAVE STATES page's first card. */
    static final String[] COMBO_NAMES = { "SAVE SLOT 1", "LOAD SLOT 1", "REWIND", "FAST FORWARD" };
    static final int C_SAVE1 = 0, C_LOAD1 = 1, C_REWIND = 2, C_FAST = 3;
    /** The page's rows after the functions: the COMBO KEY, then the combos. */
    static final int COMBO_KEY = COUNT, COMBO_FIRST = COUNT + 1, ROWS = COMBO_FIRST + COMBO_NAMES.length;
    /** The user's (Secret of Mana Dual 0.23): L3 held, and L1 saves slot 1, L2 loads it, X (the top face button) held
     *  rewinds, R1 turns fast forward on or off. L3 has no job of its own here, so on its own it does nothing. */
    static final int COMBO_KEY_DEFAULT = KeyEvent.KEYCODE_BUTTON_THUMBL;
    static final int[][] COMBO_DEFAULTS = {
            { KeyEvent.KEYCODE_BUTTON_L1, C_SAVE1 }, { KeyEvent.KEYCODE_BUTTON_L2, C_LOAD1 },
            { KeyEvent.KEYCODE_BUTTON_Y, C_REWIND }, { KeyEvent.KEYCODE_BUTTON_R1, C_FAST },
    };

    private final TreeMap<Integer, Integer> map = new TreeMap<Integer, Integer>();
    private int comboKey;
    private final TreeMap<Integer, Integer> combo = new TreeMap<Integer, Integer>();

    Keymap() { defaults(); }

    /** Every function's and combo's default keys (BACK TO DEFAULTS). */
    synchronized void defaults() {
        map.clear();
        for (int[] d : DEFAULTS) map.put(d[0], d[1]);
        comboDefaults();
    }

    private void comboDefaults() {
        comboKey = COMBO_KEY_DEFAULT;
        combo.clear();
        for (int[] d : COMBO_DEFAULTS) combo.put(d[0], d[1]);
    }

    /** From the pref ({"keycode": index, ...}); anything unreadable gives the defaults. An index past COUNT (a later
     *  version's, after a downgrade) is dropped, not the whole pref; a function the stored map has no key for (one added
     *  later, as 0.56's LINK PANEL was) gets its default keys where they're free. */
    synchronized void load(String s) {
        map.clear();
        for (int[] d : DEFAULTS) map.put(d[0], d[1]);
        if (s == null) return;
        s = s.trim();
        if (!s.startsWith("{") || !s.endsWith("}")) return;
        TreeMap<Integer, Integer> m = new TreeMap<Integer, Integer>();
        try {
            for (String part : s.substring(1, s.length() - 1).split(",")) {
                if (part.trim().isEmpty()) continue;
                String[] kv = part.split(":");
                int code = Integer.parseInt(kv[0].trim().replace("\"", "")), f = Integer.parseInt(kv[1].trim().replace("\"", ""));
                if (code <= 0 || code == KeyEvent.KEYCODE_BACK || f < 0 || f >= COUNT) continue;
                m.put(code, f);
            }
        } catch (Exception e) { return; }
        if (m.isEmpty()) return;
        map.clear();
        map.putAll(m);
        Set<Integer> missing = new HashSet<Integer>();
        for (int[] d : DEFAULTS) if (!map.containsValue(d[1])) missing.add(d[1]);
        for (int[] d : DEFAULTS)
            if (missing.contains(d[1]) && !map.containsKey(d[0])) map.put(d[0], d[1]);
    }

    synchronized String save() {
        StringBuilder b = new StringBuilder("{");
        for (Map.Entry<Integer, Integer> e : map.entrySet()) {
            if (b.length() > 1) b.append(',');
            b.append('"').append(e.getKey()).append("\":").append(e.getValue());
        }
        return b.append('}').toString();
    }

    /** The combos from their pref ("comboKey|code:combo,..."): anything unreadable gives their defaults; a combo the
     *  stored one has no key for (one added later) gets its default key where free. */
    synchronized void loadCombos(String s) {
        comboDefaults();
        if (s == null || s.isEmpty()) return;
        int ck;
        TreeMap<Integer, Integer> m = new TreeMap<Integer, Integer>();
        try {
            int bar = s.indexOf('|');
            if (bar < 0) return;
            ck = Integer.parseInt(s.substring(0, bar).trim());
            for (String part : s.substring(bar + 1).split(",")) {
                if (part.isEmpty()) continue;
                String[] kv = part.split(":");
                int code = Integer.parseInt(kv[0].trim()), c = Integer.parseInt(kv[1].trim());
                if (code <= 0 || code == KeyEvent.KEYCODE_BACK || code == ck || c < 0 || c >= COMBO_NAMES.length) continue;
                m.put(code, c);
            }
        } catch (Exception e) { return; }
        if (ck <= 0 || ck == KeyEvent.KEYCODE_BACK) return;
        comboKey = ck;
        combo.clear();
        combo.putAll(m);
        for (int[] d : COMBO_DEFAULTS)
            if (!combo.containsValue(d[1]) && !combo.containsKey(d[0]) && d[0] != comboKey) combo.put(d[0], d[1]);
    }

    synchronized String saveCombos() {
        StringBuilder b = new StringBuilder().append(comboKey).append('|');
        boolean first = true;
        for (Map.Entry<Integer, Integer> e : combo.entrySet()) {
            if (!first) b.append(',');
            first = false;
            b.append(e.getKey()).append(':').append(e.getValue());
        }
        return b.toString();
    }

    /** The function a key does, or -1. */
    synchronized int function(int code) {
        Integer f = map.get(code);
        return f == null ? -1 : f;
    }

    synchronized List<Integer> keys(int f) {
        List<Integer> k = new ArrayList<Integer>();
        for (Map.Entry<Integer, Integer> e : map.entrySet()) if (e.getValue() == f) k.add(e.getKey());
        return k;
    }

    synchronized int comboKey() { return comboKey; }

    /** The combo a key makes while the COMBO KEY is held, or -1. */
    synchronized int comboOf(int code) {
        if (code == comboKey) return -1;
        Integer c = combo.get(code);
        return c == null ? -1 : c;
    }

    synchronized List<Integer> comboKeys(int c) {
        List<Integer> k = new ArrayList<Integer>();
        for (Map.Entry<Integer, Integer> e : combo.entrySet()) if (e.getValue() == c) k.add(e.getKey());
        return k;
    }

    /** The key pressed for function f. If the key already does something, the two swap: the other function gets f's old
     *  key of the same kind (pad or keyboard). Otherwise f's old keys of that kind are let go. So every function that had a
     *  key still has one, unless it swapped with one that had none (REWIND at first), which the page shows as NONE. */
    synchronized void assign(int code, int f) {
        if (code <= 0 || code == KeyEvent.KEYCODE_BACK || f < 0 || f >= COUNT) return;
        Integer p = map.get(code);
        int prev = p == null ? -1 : p;
        if (prev == f) return;
        List<Integer> same = new ArrayList<Integer>();
        for (Map.Entry<Integer, Integer> e : map.entrySet())
            if (e.getValue() == f && isPadKey(e.getKey()) == isPadKey(code)) same.add(e.getKey());
        if (prev >= 0) {
            // swap, so the other function keeps a key (one of the other kind if f has none of this one)
            List<Integer> give = same.isEmpty() ? keys(f) : same;
            if (!give.isEmpty()) map.put(give.get(0), prev);
        } else {
            for (int k : same) map.remove(k);
        }
        map.put(code, f);
    }

    /** The key pressed for one of the page's rows: a function, the COMBO KEY or a combo. False when refused (BACK, key 0,
     *  a bad row, or a combo's key the same as the COMBO KEY: a combo is two keys). */
    synchronized boolean assignRow(int code, int row) {
        if (code <= 0 || code == KeyEvent.KEYCODE_BACK || row < 0 || row >= ROWS) return false;
        if (row < COUNT) { assign(code, row); return true; }
        if (row == COMBO_KEY) {
            if (code == comboKey) return true;
            // a key that made a combo becomes the COMBO KEY: the old COMBO KEY makes that combo instead
            Integer was = combo.remove(code);
            if (was != null) combo.put(comboKey, was);
            comboKey = code;
            return true;
        }
        int c = row - COMBO_FIRST;
        if (code == comboKey) return false;
        Integer p = combo.get(code);
        int prev = p == null ? -1 : p;
        if (prev == c) return true;
        List<Integer> same = new ArrayList<Integer>();
        for (Map.Entry<Integer, Integer> e : combo.entrySet())
            if (e.getValue() == c && isPadKey(e.getKey()) == isPadKey(code)) same.add(e.getKey());
        if (prev >= 0) {
            List<Integer> give = same.isEmpty() ? comboKeys(c) : same;
            if (!give.isEmpty()) combo.put(give.get(0), prev);
        } else {
            for (int k : same) combo.remove(k);
        }
        combo.put(code, c);
        return true;
    }

    /** A controller's key (the D-pad and gamepad buttons), not a keyboard's. */
    static boolean isPadKey(int k) {
        return (k >= KeyEvent.KEYCODE_DPAD_UP && k <= KeyEvent.KEYCODE_DPAD_CENTER)
                || (k >= KeyEvent.KEYCODE_BUTTON_A && k <= KeyEvent.KEYCODE_BUTTON_MODE)
                || (k >= KeyEvent.KEYCODE_BUTTON_1 && k <= KeyEvent.KEYCODE_BUTTON_16);
    }

    /** What the page shows for a key, or null for one the app names from Android (KeyEvent.keyCodeToString). The pad's
     *  face buttons by position, as a Nintendo-style pad prints them (Android's A, the bottom one, is B; its Y, the top
     *  one, is X), as Secret of Mana Dual 0.23 names them; the sticks' clicks L3 and R3. Only letters, numbers and the
     *  marks the menu's font has. */
    static String keyName(int k) {
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_UP: return "D-PAD UP";
            case KeyEvent.KEYCODE_DPAD_DOWN: return "D-PAD DOWN";
            case KeyEvent.KEYCODE_DPAD_LEFT: return "D-PAD LEFT";
            case KeyEvent.KEYCODE_DPAD_RIGHT: return "D-PAD RIGHT";
            case KeyEvent.KEYCODE_DPAD_CENTER: return "D-PAD CENTRE";
            case KeyEvent.KEYCODE_BUTTON_A: return "B";
            case KeyEvent.KEYCODE_BUTTON_B: return "A";
            case KeyEvent.KEYCODE_BUTTON_X: return "Y";
            case KeyEvent.KEYCODE_BUTTON_Y: return "X";
            case KeyEvent.KEYCODE_BUTTON_C: return "C";
            case KeyEvent.KEYCODE_BUTTON_Z: return "Z";
            case KeyEvent.KEYCODE_BUTTON_L1: return "L1";
            case KeyEvent.KEYCODE_BUTTON_R1: return "R1";
            case KeyEvent.KEYCODE_BUTTON_L2: return "L2";
            case KeyEvent.KEYCODE_BUTTON_R2: return "R2";
            case KeyEvent.KEYCODE_BUTTON_THUMBL: return "L3";
            case KeyEvent.KEYCODE_BUTTON_THUMBR: return "R3";
            case KeyEvent.KEYCODE_BUTTON_START: return "START";
            case KeyEvent.KEYCODE_BUTTON_SELECT: return "SELECT";
            case KeyEvent.KEYCODE_BUTTON_MODE: return "MODE";
            case KeyEvent.KEYCODE_ENTER: return "ENTER";
            case KeyEvent.KEYCODE_ESCAPE: return "ESC";
            case KeyEvent.KEYCODE_TAB: return "TAB";
            case KeyEvent.KEYCODE_SPACE: return "SPACE";
            case KeyEvent.KEYCODE_SHIFT_RIGHT: return "R SHIFT";
            case KeyEvent.KEYCODE_SHIFT_LEFT: return "L SHIFT";
            case KeyEvent.KEYCODE_PAGE_UP: return "PAGE UP";
            case KeyEvent.KEYCODE_PAGE_DOWN: return "PAGE DOWN";
            default:
                if (k >= KeyEvent.KEYCODE_BUTTON_1 && k <= KeyEvent.KEYCODE_BUTTON_16) return "BUTTON " + (k - KeyEvent.KEYCODE_BUTTON_1 + 1);
                if (k >= KeyEvent.KEYCODE_A && k <= KeyEvent.KEYCODE_Z) return "KEY " + (char) ('A' + k - KeyEvent.KEYCODE_A);
                if (k >= KeyEvent.KEYCODE_0 && k <= KeyEvent.KEYCODE_9) return "KEY " + (char) ('0' + k - KeyEvent.KEYCODE_0);
                if (k >= KeyEvent.KEYCODE_F1 && k <= KeyEvent.KEYCODE_F12) return "F" + (k - KeyEvent.KEYCODE_F1 + 1);
                return null;
        }
    }

    interface Namer { String name(int code); }

    private static String nameOf(int code, Namer fallback) {
        String n = keyName(code);
        if (n == null) n = fallback != null ? fallback.name(code) : null;
        return n == null ? "KEY " + code : n;
    }

    /** The menu page's list: [{"name":"UP","keys":["D-PAD UP"]}, ...], in row order: the functions, then
     *  {"name":"COMBO KEY","head":"COMBOS","keys":["L3"]} and each combo as {"name":"SAVE SLOT 1","keys":["L3 & L1"]}. */
    synchronized String describe(String[] names, Namer fallback) {
        StringBuilder b = new StringBuilder("[");
        for (int f = 0; f < COUNT; f++) {
            if (f > 0) b.append(',');
            b.append("{\"name\":").append(quote(names[f])).append(",\"keys\":[");
            List<Integer> ks = padFirst(keys(f));
            for (int i = 0; i < ks.size(); i++) {
                if (i > 0) b.append(',');
                b.append(quote(nameOf(ks.get(i), fallback)));
            }
            b.append("]}");
        }
        String ck = nameOf(comboKey, fallback);
        b.append(",{\"name\":\"COMBO KEY\",\"head\":\"COMBOS\",\"keys\":[").append(quote(ck)).append("]}");
        for (int c = 0; c < COMBO_NAMES.length; c++) {
            b.append(",{\"name\":").append(quote(COMBO_NAMES[c])).append(",\"keys\":[");
            List<Integer> ks = padFirst(comboKeys(c));
            for (int i = 0; i < ks.size(); i++) {
                if (i > 0) b.append(',');
                b.append(quote(ck + " & " + nameOf(ks.get(i), fallback)));
            }
            b.append("]}");
        }
        return b.append(']').toString();
    }

    /** A controller's keys before the keyboard's, each in code order: the page reads "B / KEY Z", not "KEY Z / B". */
    private static List<Integer> padFirst(List<Integer> ks) {
        List<Integer> o = new ArrayList<Integer>();
        for (int k : ks) if (isPadKey(k)) o.add(k);
        for (int k : ks) if (!isPadKey(k)) o.add(k);
        return o;
    }

    static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(' ');
            else b.append(c);
        }
        return b.append('"').toString();
    }
}
