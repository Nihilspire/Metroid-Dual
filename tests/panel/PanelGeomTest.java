package com.jack.metroiddual;

/** tests/paneltest.py's JVM half (0.56): PanelGeom.java (the app's own file) for the screens the panel has to work on. Prints one JSON
 *  line of {screen: [panel width, arrow w, arrow h]} and fails on a panel that hides the game or an arrow too small to hit. */
public class PanelGeomTest {
    public static void main(String[] a) {
        int[][] screens = { { 960, 640 }, { 1920, 1080 }, { 1080, 1920 }, { 1280, 720 }, { 2400, 1080 }, { 1080, 2400 }, { 640, 480 }, { 1920, 1152 }, { 3840, 2160 }, { 2560, 1440 } };
        StringBuilder b = new StringBuilder("{"); int fails = 0;
        for (int[] s : screens) {
            int W = s[0], H = s[1], pw = PanelGeom.width(W, H), aw = PanelGeom.arrowW(W, H), ah = PanelGeom.arrowH(W, H);
            if (pw < 256 || pw > W * 7 / 8 || (W > H && W - pw < W / 4)) { System.out.println("FAIL panel width " + W + "x" + H + " -> " + pw); fails++; }
            if (aw < 26 || ah < 44 || ah <= aw) { System.out.println("FAIL arrow " + W + "x" + H + " -> " + aw + "x" + ah); fails++; }
            b.append(b.length() > 1 ? ", " : "").append('"').append(W).append('x').append(H).append("\": [").append(pw).append(", ").append(aw).append(", ").append(ah).append(']');
        }
        System.out.println(b.append('}'));
        System.exit(fails == 0 ? 0 : 1);
    }
}
