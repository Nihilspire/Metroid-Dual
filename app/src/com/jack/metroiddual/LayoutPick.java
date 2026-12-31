package com.jack.metroiddual;

/** SCREEN LAYOUT (0.58): where Link goes, from the player's pick and the screens there are. No Android parts, so
 *  tests/paneltest.py runs it on a desktop JVM.
 *  AUTO (the default): a device showing one screen gets the slide-in panel; one with two (a spanned fold, a second display)
 *  gives Link the second. A split or side panel the player set counts as a place of its own.
 *  SINGLE SCREEN: always the panel. SECOND SCREEN: never; with nowhere of its own, Link comes over the game from Pause. */
final class LayoutPick {
    private LayoutPick() {}

    static final String AUTO = "auto", SINGLE = "single", SECOND = "second";
    /** Link: nowhere (LINK PANEL: OFF) / the slide-in panel / a pane beside the game / a second display / nowhere of its own. */
    static final int ALONE = 0, PANEL = 1, PANE = 2, DISPLAY = 3, OVERLAY = 4;

    /** A stored pick, AUTO for none or one this version doesn't know. */
    static String pick(String pref) { return SINGLE.equals(pref) || SECOND.equals(pref) ? pref : AUTO; }

    /** @param linkOn LINK PANEL's ON / OFF   @param pane the window is split, at a hinge or as set, or has the side panel
     *  @param display Link is showing on a second display */
    static int where(String pref, boolean linkOn, boolean pane, boolean display) {
        String p = pick(pref);
        if (!linkOn) return ALONE;
        if (p.equals(SINGLE)) return PANEL;
        if (pane) return PANE;                  // a split holds Link even with a display attached, as before 0.58
        if (display) return DISPLAY;
        return p.equals(AUTO) ? PANEL : OVERLAY;
    }

    /** Whether Link may open on a second display: not in SINGLE SCREEN, nor with it off. */
    static boolean mayPresent(String pref, boolean linkOn, boolean useExternal) {
        return linkOn && useExternal && !pick(pref).equals(SINGLE);
    }
}