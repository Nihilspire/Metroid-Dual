"""passwordtest.py ROM.nes [STATES] (0.59): the Link page's PASSWORD tab. Its view was drawn from 0.45 on, but no layout listed the tab.
1. At eight screen shapes, in a game: the tab is there (PASS where four tabs leave no room), a real press opens it, the password's four
   groups are drawn, KEEP and NEW are finger-size, KEEP keeps it (KEPT for a moment) and NEW spells it another way, and nothing leaves
   the page or lands on another word. In Metroid Link too.
2. The title (the Link shows TITLE SCREEN, no tabs), then a game again: the tab still works.
3. The password itself, against the game's own: each save state in STATES (a folder; default /home/claude/md3ds: start.st,
   area10-14.st, all in a game) is loaded in the desktop driver (out/host/drive), sent to the game's GAME OVER routine ($1E = 4),
   which works out the password, and metroid.js's from that memory must be the game's, byte for byte. Skipped, and said so,
   without states or the driver."""
import json, os, subprocess, sys, tempfile
from pagekit import LinkPage, ROOT, check, done, overlaps, outside
from playwright.sync_api import sync_playwright
rom = open(sys.argv[1], 'rb').read()
STATES = sys.argv[2] if len(sys.argv) > 2 else '/home/claude/md3ds'
SHAPES = (('4:3', 640, 480, 1), ('16:9', 854, 480, 1), ('portrait', 480, 640, 1), ('square (four tabs)', 500, 480, 1), ('Konkr 960x640', 640, 426, 1.5),
          ('Duo half', 500, 540, 2), ('small 4:3 @1', 320, 240, 1), ('phone portrait', 412, 915, 2.6))
TOUR = {'md.tour': '1'}

def open_tab(lp, name):
    """a real press on the tab's name, where it's drawn (Metroid Link keeps no tour marks)"""
    ty = lp.js('window.__md.layout().tabY'); w = [q for q in lp.again() if q[2] > ty and q[0] in ('PASSWORD', 'PASS')]
    if not w: return False
    lp.click_page_px(w[0][1] + 4 * len(w[0][0]), w[0][2] + 3); lp.poll(1); return lp.js('window.__md.tab()') == 'password'

with sync_playwright() as p:
    b = p.chromium.launch(args=['--allow-file-access-from-files'])
    # ---------------------------------------------------------------- 1. in a game
    for name, w, h, d in SHAPES:
        for ra in (False, True):
            tag = '1 %s%s' % (name, ' (Metroid Link)' if ra else '')
            lp = LinkPage(b, w, h, d, rom, store=TOUR, ra=ra); t = lp.poll(3)
            W, H = lp.size(); ty = lp.js('window.__md.layout().tabY')
            tabw = [q[0] for q in t if q[2] > ty]
            check(tag + ': the PASSWORD tab', 'PASSWORD' in tabw or 'PASS' in tabw, tabw)
            check(tag + ': a real press opens it', open_tab(lp, 'password'), lp.js('window.__md.tab()'))
            t = lp.again(); words = [q[0] for q in t]
            groups = [q for q in t if len(q[0]) == 6 and q[0] not in ('STATUS', 'TIME') and q[2] < ty and q[0] != 'RIDLEY']
            check(tag + ': the title and four groups of six', 'PASSWORD' in words and len([g for g in groups if g[0] != 'PASSWO']) >= 4, words[:30])
            check(tag + ': where it resumes', any(x.startswith('RESUMES IN ') for x in words), words[:30])
            sc = lp.js('innerHeight') / H
            keep, new = lp.button('KEEP'), lp.button('NEW')
            check(tag + ': KEEP and NEW, at least 48 px tall', keep and new and keep['h'] * sc >= 47.5 and new['h'] * sc >= 47.5, (keep, new, sc))
            o = overlaps([q for q in t if q[2] < ty]); out = outside(t, W, H)
            check(tag + ': nothing over another word or off the page', not o and not out, (o, out))
            before = [g[0] for g in groups]
            lp.tap('KEEP'); t2 = lp.again(); kept = json.loads(lp.js("localStorage.getItem('md.passwords')") or '[]')
            check(tag + ': KEEP keeps it, and says KEPT', len(kept) == 1 and kept[0]['pw'].replace(' ', '')[:6] == before[0].replace(' ', '')[:6] and 'KEPT' in [q[0] for q in t2], (kept[:1], before[:2]))
            lp.poll(40); lp.tap('NEW'); t3 = lp.again()
            after = [q[0] for q in t3 if len(q[0]) == 6 and q[2] < ty and q[0] not in ('STATUS', 'TIME', 'RIDLEY', 'PASSWO')]
            check(tag + ': NEW spells it another way', after[:4] != before[:4], (before[:4], after[:4]))
            out = outside(t3, W, H); check(tag + ': the kept one listed, inside the page', not out and not lp.err, (out, lp.err[:1]))
            lp.close()
    # ---------------------------------------------------------------- 2. not in a game
    lp = LinkPage(b, 640, 480, 1, rom, store=TOUR); lp.poll(3); open_tab(lp, 'password')
    words = [q[0] for q in lp.poll(3, mode=(1, 0))]
    check('2 the title: PRESS START, no KEEP', 'PRESS START' in words and not lp.button('KEEP'), words[:20])
    words = [q[0] for q in lp.poll(3, mode=(0, 3))]
    check('2 a game again: the PASSWORD tab as it was', lp.js('window.__md.tab()') == 'password' and any(x.startswith('RESUMES IN ') for x in words) and lp.button('KEEP') and not lp.err, (words[:20], lp.err[:1]))
    lp.close(); b.close()

# -------------------------------------------------------------------- 3. the game's own password
drive = os.path.join(ROOT, 'out/host/drive')
states = sorted(os.path.join(STATES, f) for f in os.listdir(STATES) if f == 'start.st' or (f.startswith('area') and f.endswith('.st'))) if os.path.isdir(STATES) else []
if not (states and os.path.exists(drive)):
    print('skipped 3: no save states in %s, or no desktop driver (%s)' % (STATES, drive))
for st in states:
    tmp = tempfile.mkdtemp(); sc = os.path.join(tmp, 'pw.txt'); dump = os.path.join(tmp, 'pw.bin')
    open(sc, 'w').write('load %s\npoke 1E 04\nrun 400\ndump %s\n' % (st, dump))
    subprocess.run([drive, sys.argv[1], sc], capture_output=True, timeout=60)
    r = json.loads(subprocess.run(['node', os.path.join(ROOT, 'tests/pwcheck.js'), sys.argv[1], dump], capture_output=True, text=True, timeout=60).stdout)
    check('3 %s: the password is the game\'s own, byte for byte (%s)' % (os.path.basename(st), r['text'][1]), r['same'] and r['game'].strip('0 '), r)
sys.exit(done())
