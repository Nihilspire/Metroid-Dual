"""SINGLE SCREEN's slide-in panel (0.56, Dual Playbook 05 #1): python3 tests/paneltest.py ROM.nes
1. PanelGeom.java on the PC's JVM: the panel's width and the arrow's size on ten screens (tests/panel/PanelGeomTest.java).
2. The Link page at the panel's size on those screens at their densities: whole screen pixels per page pixel (the font stays even),
   centred, in the window; taps by real pointer land on what's under them; BACK TO GAME slides the panel shut; outside the panel the
   page fills its window as before.
3. The menu: SETTINGS > PICTURE > SCREEN LAYOUT (AUTO / SINGLE SCREEN / SECOND SCREEN, 0.58), TWO-SCREEN OPTIONS gone in SINGLE SCREEN,
   none of it on Linux; the foot names FCEUmm's licence. LayoutPick.java on the JVM (tests/panel/LayoutPickTest.java): AUTO's choice.
4. The app's sources: LINK PANEL is button 17 with L1 and F4 (Keymap.java from 0.57), and the licence file is in the APK's assets. Exit code 1 on a failure."""
import json, os, re, subprocess, sys
from pagekit import LinkPage, MenuPage, check, done, ROOT
from playwright.sync_api import sync_playwright
rom = open(sys.argv[1], 'rb').read()
W0 = os.path.expanduser(os.environ.get('MD_WORK', '~/md-work')) + '/panel'
os.makedirs(W0, exist_ok=True)
src = ROOT + '/app/src/com/jack/metroiddual/'
r = subprocess.run(['javac', '-nowarn', '-d', W0, src + 'PanelGeom.java', ROOT + '/tests/panel/PanelGeomTest.java'], capture_output=True, text=True)
check('1 PanelGeom compiles on its own (no Android parts)', r.returncode == 0, r.stderr)
r = subprocess.run(['java', '-cp', W0, 'com.jack.metroiddual.PanelGeomTest'], capture_output=True, text=True)
check('1 panel widths leave the game showing; arrows big enough to hit', r.returncode == 0, r.stdout)
r2 = subprocess.run(['javac', '-nowarn', '-d', W0, src + 'LayoutPick.java', ROOT + '/tests/panel/LayoutPickTest.java'], capture_output=True, text=True)
check('1 LayoutPick compiles on its own (no Android parts)', r2.returncode == 0, r2.stderr)
r2 = subprocess.run(['java', '-cp', W0, 'com.jack.metroiddual.LayoutPickTest'], capture_output=True, text=True)
check('1 AUTO, SINGLE SCREEN and SECOND SCREEN with every mix of screens', r2.returncode == 0, r2.stdout)
geo = json.loads(r.stdout.strip().splitlines()[-1]) if r.stdout.strip() else {}
check('1 960x640 (AYANEO Konkr): a 720 px panel, a 52x88 arrow', geo.get('960x640') == [720, 52, 88], geo.get('960x640'))
DENS = { '960x640': [1.5, 2], '1920x1080': [2.625, 3], '1080x1920': [2.625], '1280x720': [1.5, 2], '2400x1080': [2.625], '1080x2400': [2.625, 3],
         '640x480': [1], '1920x1152': [2], '3840x2160': [3], '2560x1440': [3] }
OPTS = dict(mode=(0, 3))

with sync_playwright() as p:
    b = p.chromium.launch()
    for scr, (pw, aw, ah) in sorted(geo.items()):
        Hs = int(scr.split('x')[1])
        for d in DENS[scr]:
            name = '%s panel %d px @%s' % (scr, pw, d)
            pg = LinkPage(b, pw / d, Hs / d, d, rom, panel=True, store={'md.tour': '1'}); pg.js('window.onLayout()'); pg.poll(3, **OPTS)
            W, H = pg.size()
            g = pg.js('(() => { var c = document.getElementById("c"), r = c.getBoundingClientRect(); return { l: r.left, t: r.top, w: r.width, h: r.height, iw: innerWidth, ih: innerHeight, d: devicePixelRatio }; })()')
            n = round(g['w'] * d / W); q = d / 64 + 1e-6                 # Chrome lays boxes out in 1/64 CSS px
            check('2 %s: whole screen pixels per page pixel (%d), the same both ways' % (name, n), n >= 1 and abs(g['w'] * d - W * n) <= q and abs(g['h'] * d - H * n) <= q, (g, W, H))
            check('2 %s: in the window and centred' % name, g['l'] >= 0 and g['t'] >= 0 and g['l'] + g['w'] <= g['iw'] + 0.01 and g['t'] + g['h'] <= g['ih'] + 0.01
                  and abs(g['l'] - (g['iw'] - g['w']) / 2) <= 1 / d + 0.01 and abs(g['t'] - (g['ih'] - g['h']) / 2) <= 1 / d + 0.01, g)
            check('2 %s: at least the NES picture (256 x 240 page pixels)' % name, W >= 256 and H >= 240, (W, H))
            parts = pg.js('window._linkTour()')['parts']; t = parts.get('tab_options')
            if t: pg.click_page_px(t['x'] + t['w'] // 2, t['y'] + t['h'] // 2)
            check('2 %s: a real press on the OPTIONS tab opens it' % name, pg.js('window.__md.tab()') == 'options')
            pg.js('window.__md.scroll(-1e6)'); hit = False
            for i in range(80):
                bb = pg.button('BACK TO GAME')
                if bb: pg.click_page_px(bb['x'] + bb['w'] // 2, bb['y'] + bb['h'] // 2); hit = True; break
                pg.js('window.__md.scroll(8)')
            check('2 %s: BACK TO GAME by a real press slides the panel shut' % name, hit and 'panel false' in pg.calls(), pg.calls())
            check('2 %s: rows at least 48 px tall' % name, bb and bb['h'] * g['h'] / H >= 47.99, bb)
            check('2 %s: no page errors' % name, not pg.err, pg.err[:2]); pg.close()
    pg = LinkPage(b, 480, 640 / 1.5, 1.5, rom, panel=True, store={'md.tour': '1'}); pg.poll(3, **OPTS); pg.set(panel=False); pg.js('window.onLayout()')
    g = pg.js('(() => { var c = document.getElementById("c"); return [c.style.width, c.style.left, c.width, c.height]; })()')
    check('2 out of the panel the page fills its window again (no sizes set)', g[0] == '' and g[1] == '' and g[3] == 240, g)
    pg.close()
    pg = LinkPage(b, 640, 480, 1, rom, overlay=True, store={'md.tour': '1'}); pg.poll(3, **OPTS); pg.js('window.__md.setTab("options")'); pg.js('window.__md.scroll(-1e6)')
    for i in range(80):
        if pg.tap('BACK TO GAME'): break
        pg.js('window.__md.scroll(8)')
    check('2 over the game (two screens off): BACK TO GAME closes the overlay', pg.calls() == ['close'], pg.calls()); pg.close()

    # ---- 3. the menu
    def goto(mp, label):
        for i in range(30):
            if mp.js('window._menuRows()')['label'] == label: mp.words(['ok']); return True
            mp.words(['down'])
        return False
    mp = MenuPage(b, 900, 675, rom, settings={'split': 'lr'}, store={'md.menuTour': '1'}); ws = [q[0] for q in mp.words()]
    check("3 the foot names FCEUmm's licence", any('FCEUMM (GPL 2)' in x for x in ws), ws[-3:])
    goto(mp, 'SETTINGS'); goto(mp, 'PICTURE'); r = mp.js('window._menuRows()')
    check('3 PICTURE: SCREEN LAYOUT first, AUTO', r['rows'][:1] == ['SCREEN LAYOUT'] and r['values'][0] == 'AUTO', r)
    goto(mp, 'TWO-SCREEN OPTIONS'); r = mp.js('window._menuRows()'); two = ['SPLIT', 'HINGE GAP', 'SWAP SCREENS', 'LINK SIDE PANEL', 'SECOND DISPLAY']
    check('3 TWO-SCREEN OPTIONS: its rows', r['rows'] == two + ['BACK'], r['rows'])
    ws = [q[0] for q in mp.words()]; check('3 its line names where Link is: the panel', 'NOW: SLIDE-IN PANEL' in ws, [w for w in ws if 'NOW' in w])
    mp.words(['back']); goto(mp, 'SCREEN LAYOUT'); r = mp.js('window._menuRows()')
    check('3 OK on SCREEN LAYOUT: SINGLE SCREEN, saved; TWO-SCREEN OPTIONS gone', 'layout=single' in mp.sets() and r['values'][0] == 'SINGLE SCREEN' and 'TWO-SCREEN OPTIONS' not in r['rows'], (mp.sets(), r['rows']))
    check('3 no page errors', not mp.err, mp.err[:2]); mp.close()
    mp = MenuPage(b, 900, 675, rom, linux=True, store={'md.menuTour': '1'}); mp.words(); goto(mp, 'SETTINGS'); goto(mp, 'PICTURE')
    check('3 Linux: no SCREEN LAYOUT row', 'SCREEN LAYOUT' not in mp.js('window._menuRows()')['rows'], mp.js('window._menuRows()')['rows']); mp.close(); b.close()

# ---- 4. sources
nes = open(src + 'Nes.java').read(); act = open(src + 'MainActivity.java').read()
names = re.search(r'BUTTON_NAMES = \{([^}]*)\}', nes).group(1).split(','); bits = re.search(r'BUTTON_BITS = \{([^}]*)\}', nes).group(1).split(',')
check('4 LINK PANEL is button 17, every button has its bit', len(names) == len(bits) == 19 and names[17].strip() == '"LINK PANEL"', (len(names), len(bits)))   # 0.57: REWIND is 18
km = open(src + 'Keymap.java').read()   # 0.57: the defaults are in Keymap
check('4 L1 and F4 open the panel by default', re.search(r'KEYCODE_BUTTON_L1, PANEL \}', km) is not None and re.search(r'KEYCODE_F4, PANEL \}', km) is not None and re.search(r'\bPANEL = 17\b', km) is not None, '')
check("4 FCEUmm's licence in the assets", os.path.getsize(ROOT + '/app/assets/licenses/fceumm-GPL-2.0.txt') > 10000)
sys.exit(done())
