"""buttonstest.py ROM DESCRIBE.json (0.57): SETTINGS > CONTROLLER BUTTONS in headless Chromium, fed the list Keymap.describe
gives for the defaults (KeymapTest writes it). The rows are the functions in Keymap's order, a COMBOS heading, the COMBO KEY and the combos,
a MENUS heading with SWAP OK/BACK (0.58), then BACK TO DEFAULTS and BACK; a row's value is its keys joined ' / ' or NONE; choosing a row asks Host.rebind with its Keymap row (the
heading never counts) and says under the list what to press; BACK while waiting cancels; onRebind(-1) and (-2) say why nothing changed;
BACK TO DEFAULTS asks Host.resetBinds. The words fit and don't overlap at three window shapes, and the combo rows' '&' is drawn. Also the
standard wording (Dual Playbook 05): PICTURE SHAPE, and GAMEPLAY's REWIND row, on at first."""
import json, os, sys
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from playwright.sync_api import sync_playwright
from pagekit import MenuPage, check, done, overlaps, outside

ROM = open(sys.argv[1], 'rb').read()
binds = json.load(open(sys.argv[2]))
SEEN = "try { localStorage.setItem('md.tour', '1'); localStorage.setItem('md.menuTour', '1'); } catch (e) {}"

def rows(pg): return pg.js('window._menuRows()')
def walk(pg, label, start=0):
    m = rows(pg); i = m['rows'].index(label, start); n = 0
    while rows(pg)['sel'] != i and n < 80: pg.js("pad('down')"); n += 1
    pg.js("pad('ok')"); pg.pg.wait_for_timeout(30)
    return i

with sync_playwright() as p:
    b = p.chromium.launch(args=['--allow-file-access-from-files'])
    for shape, w, h in (('4:3', 900, 675), ('16:9', 854, 480), ('portrait', 480, 640)):
        pg = MenuPage(b, w, h, rom=ROM, mode='pause', binds=binds); pg.js(SEEN); pg.js('window.show("pause")')
        walk(pg, 'SETTINGS'); walk(pg, 'CONTROLLER BUTTONS')
        m = rows(pg)
        check('%s: on the CONTROLLER BUTTONS page' % shape, m['page'] == 'buttons', m['page'])
        want, wantv = [], []
        for x in binds:
            if x.get('head'): want.append(x['head']); wantv.append('')
            want.append(x['name']); wantv.append(' / '.join(x['keys']) if x['keys'] else 'NONE')
        want += ['MENUS', 'SWAP OK/BACK', 'BACK TO DEFAULTS', 'BACK']; wantv += ['', 'OFF', '', '']
        check('%s: rows in Keymap order with the COMBOS and MENUS headings' % shape, m['rows'] == want, m['rows'])
        check('%s: values' % shape, m['values'] == wantv, m['values'])
        R, V = m['rows'], m['values']; ck = R.index('COMBO KEY')
        check('%s: B / KEY Z, REWIND NONE, COMBO KEY L3, the combos L3 & L1 .. L3 & R1' % shape,
              V[R.index('B')] == 'B / KEY Z' and V[R.index('REWIND')] == 'NONE' and V[ck] == 'L3' and V[R.index('SAVE SLOT 1')] == 'L3 & L1'
              and V[R.index('REWIND', ck)] == 'L3 & X' and V[R.index('FAST FORWARD', ck)] == 'L3 & R1' and V[R.index('FAST FORWARD')] == 'R1 / TAB', V)
        # every row's label and value, scrolled through: nothing cut, nothing over anything else, nothing off the page
        W, H = pg.size(); seen = set(); bad = []
        for i in range(len(R) + 1):
            t = pg.words()
            t = [list(x) for x in dict.fromkeys(tuple(q) for q in t)]      # once each: the page's own timer may draw again between reads
            t = [q for q in t if not any(z[0] == q[0] and z[1] == q[1] - 1 and z[2] == q[2] - 1 for z in t)]   # a title's drop shadow
            for q in t: seen.add(q[0])
            o = overlaps(t); out = outside(t, W, H)
            if o or out: bad.append((rows(pg)['sel'], o, out))
            pg.js("pad('down')")
        check('%s: no row overlaps or leaves the page, scrolled through' % shape, not bad, bad[:3])
        n = 0
        while rows(pg)['sel'] != 0 and n < 80: pg.js("pad('up')"); n += 1
        cut = [v for v in V if v and v not in seen]
        check('%s: every value drawn whole' % shape, not cut, cut)
        # choosing rows: the Keymap row, never counting the heading; the line under the list says what to press
        for name, start, row, say in (('B', 0, 4, 'PRESS THE BUTTON FOR B'), ('REWIND', 0, 18, 'PRESS THE BUTTON FOR REWIND'),
                                      ('COMBO KEY', 0, 19, 'PRESS THE NEW COMBO KEY'),
                                      ('SAVE SLOT 1', 0, 20, 'PRESS THE BUTTON TO USE WITH L3 FOR SAVE SLOT 1'),
                                      ('FAST FORWARD', ck, 23, 'PRESS THE BUTTON TO USE WITH L3 FOR FAST FORWARD')):
            pg.js('window.SETS = []'); i = walk(pg, name, start); pg.words(); m = rows(pg)
            check('%s: %s asks rebind(%d), shows PRESS... and says %r' % (shape, name, row, say),
                  pg.sets() == ['rebind %d' % row] and m['values'][i] == 'PRESS...' and m['help'] == say + '. BACK CANCELS' and m['waiting'] == row,
                  (pg.sets(), m['values'][i], m['help'], m['waiting']))
            pg.js("pad('back')"); pg.pg.wait_for_timeout(20); m = rows(pg)
            check('%s: %s: BACK cancels and stays on the page' % (shape, name),
                  pg.sets()[-1:] == ['cancel'] and m['values'][i] == wantv[i] and m['page'] == 'buttons' and m['waiting'] == -1, (pg.sets(), m['values'][i]))
        i = R.index('SAVE SLOT 1'); n = 0
        while rows(pg)['sel'] != i and n < 80: pg.js("pad('up')"); n += 1
        pg.words(); check('%s: a combo row says what it wants' % shape, rows(pg)['help'] == 'HOLD L3, THEN PRESS THE OTHER. PICK ONE TO CHANGE IT', rows(pg)['help'])
        # the app's answers
        pg.js('onRebind(-1)'); check('%s: onRebind(-1): NOT CHANGED' % shape, rows(pg)['toast'] == 'NOT CHANGED', rows(pg)['toast'])
        pg.js('onRebind(-2)'); check('%s: onRebind(-2): NOT CHANGED: THAT IS THE COMBO KEY' % shape, rows(pg)['toast'] == 'NOT CHANGED: THAT IS THE COMBO KEY', rows(pg)['toast'])
        pg.js("window.__binds[4].keys = ['R3']; onRebind(4)")
        check('%s: onRebind(4) reads the list again' % shape, rows(pg)['values'][R.index('B')] == 'R3', rows(pg)['values'])
        pg.js("window.__binds[4].keys = ['B', 'KEY Z']")
        pg.js('window.SETS = []'); walk(pg, 'BACK TO DEFAULTS')
        check('%s: BACK TO DEFAULTS asks resetBinds' % shape, pg.sets() == ['reset'] and rows(pg)['toast'] == 'DEFAULT BUTTONS BACK', (pg.sets(), rows(pg)['toast']))
        # the '&' is a glyph the page draws (Metroid's own letters have none): its pixels
        ink = pg.js("""(() => { var c = document.createElement('canvas'); c.width = 8; c.height = 8; var x = c.getContext('2d');
            NesGfx.text(x, '&', 0, 0, '#fff'); var d = x.getImageData(0, 0, 8, 8).data, n = 0; for (var i = 3; i < d.length; i += 4) if (d[i]) n++; return n; })()""")
        check('%s: the & glyph has ink' % shape, ink >= 15, ink)
        # standard wording: PICTURE SHAPE; GAMEPLAY's REWIND, on at first
        pg.js("pad('back')"); walk(pg, 'PICTURE'); m = rows(pg); at = m['rows'].index('PICTURE SHAPE')
        while rows(pg)['sel'] != at: pg.js("pad('down')")
        check('%s: PICTURE: PICTURE SHAPE, no SHAPE' % shape, 'PICTURE SHAPE' in m['rows'] and 'SHAPE' not in m['rows'], m['rows'])
        shown = []
        for _ in range(3):
            pg.js("pad('right')"); ws = [q[0] for q in pg.words()]; v = rows(pg)['values'][at]
            shown.append(v if 'PICTURE SHAPE: ' + v in ws else 'CUT ' + v)
        check('%s: PICTURE SHAPE steps through its three values, each drawn whole' % shape, sorted(shown) == ['4:3', 'PIXEL 1:1', 'STRETCH'], shown)
        pg.js("pad('back')"); walk(pg, 'GAMEPLAY'); m = rows(pg)
        check('%s: GAMEPLAY: NO SLOWDOWN and REWIND ON' % shape, m['rows'][:2] == ['NO SLOWDOWN', 'REWIND'] and m['values'][1] == 'ON', (m['rows'], m['values']))
        pg.js('window.SETS = []'); walk(pg, 'REWIND')
        check('%s: REWIND turns off' % shape, pg.sets() == ['rewind=false'] and rows(pg)['values'][1] == 'OFF', (pg.sets(), rows(pg)['values']))
        check('%s: no page errors' % shape, not pg.err, pg.err)
        pg.close()
    b.close()
sys.exit(done())
