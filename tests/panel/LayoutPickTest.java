package com.jack.metroiddual;

/** tests/paneltest.py's check of LayoutPick.java (0.58), the app's own file: SCREEN LAYOUT against every mix of screens. */
public class LayoutPickTest {
    static int fails = 0;
    static void is(String what, int got, int want) { if (got != want) { fails++; System.out.println("FAIL " + what + ": " + got + ", not " + want); } }
    public static void main(String[] a) {
        int AL = LayoutPick.ALONE, PN = LayoutPick.PANEL, PA = LayoutPick.PANE, DI = LayoutPick.DISPLAY, OV = LayoutPick.OVERLAY;
        // by pick: one screen, a split or hinge, a second display, both
        int[][] want = { { PN, PA, DI, PA }, { PN, PN, PN, PN }, { OV, PA, DI, PA } };
        String[] prefs = { "auto", "single", "second" };
        for (int p = 0; p < 3; p++) for (int s = 0; s < 4; s++) {
            boolean pane = (s & 1) != 0, disp = (s & 2) != 0;
            is(prefs[p] + (pane ? " pane" : "") + (disp ? " display" : ""), LayoutPick.where(prefs[p], true, pane, disp), want[p][s]);
            is(prefs[p] + " with the link off", LayoutPick.where(prefs[p], false, pane, disp), AL);
        }
        for (String old : new String[] { null, "", "dual", "AUTO" }) is("a pick it doesn't know (" + old + ") is AUTO", LayoutPick.where(old, true, false, false), PN);
        is("AUTO may use a display", LayoutPick.mayPresent("auto", true, true) ? 1 : 0, 1);
        is("SECOND may", LayoutPick.mayPresent("second", true, true) ? 1 : 0, 1);
        is("SINGLE may not", LayoutPick.mayPresent("single", true, true) ? 1 : 0, 0);
        is("off may not", LayoutPick.mayPresent("auto", false, true) ? 1 : 0, 0);
        is("SECOND DISPLAY off may not", LayoutPick.mayPresent("auto", true, false) ? 1 : 0, 0);
        System.out.println(fails == 0 ? "LayoutPick: all passed" : "LayoutPick: " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }
}
