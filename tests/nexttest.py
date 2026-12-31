"""nexttest.py ROM (0.57): the Link page's NEXT guide hides its step until tapped (Dual Playbook 05 "NEXT guide": spoilers hidden
until tapped, as Metroid Fusion Dual 0.12 has it). Under the map NEXT says TAP TO SHOW, with no step, hint or way and no target on the
map; a tap shows them; another tap hides them; the next step hides again. Metroid Link (the RetroArch fork) shows it at once, as
before. At three window shapes. Reads the words the page draws (pagekit), not pixels."""
import sys
from playwright.sync_api import sync_playwright
from pagekit import LinkPage, check, done, overlaps, outside

ROM = open(sys.argv[1], 'rb').read()
SEEN = "try { localStorage.setItem('md.tour', '1'); localStorage.setItem('md.menuTour', '1'); } catch (e) {}"
KRAID = dict(kraid=0)                  # every gear and missiles: the next step is KRAID, from Brinstar "ELEVATOR TO KRAID"
RIDLEY = dict(kraid=1)                 # Kraid down: RIDLEY, "ELEVATOR TO RIDLEY" (the status block says KRAID and RIDLEY too)
def way(ws): return [x for x in ws if x and x[0] in '<>^v' and any(c.isdigit() for c in x)]
with sync_playwright() as p:
    b = p.chromium.launch(args=['--allow-file-access-from-files'])
    for name, w, h in (('4:3', 640, 480), ('16:9', 854, 480), ('portrait', 480, 640)):
        pg = LinkPage(b, w, h, rom=ROM); pg.pg.evaluate(SEEN); pg.js('window.__md.setTab("map")')
        t = pg.poll(3, **KRAID); ws = [q[0] for q in t]
        check('%s: NEXT and TAP TO SHOW under the map' % name, 'NEXT' in ws and 'TAP TO SHOW' in ws, ws)
        check('%s: hidden: no step, no hint, no way' % name, ws.count('KRAID') == 1 and 'ELEVATOR TO KRAID' not in ws and 'HERE' not in ws and not way(ws), ws)
        check('%s: a NEXT button over the line' % name, pg.button('NEXT') is not None, pg.buttons())
        check('%s: nothing shown yet' % name, pg.js('window.__md.next()') == {'tap': True, 'shown': ''}, pg.js('window.__md.next()'))
        pg.tap('NEXT'); t = pg.poll(**KRAID); ws = [q[0] for q in t]; W, H = pg.size()
        check('%s: tapped: the step, its hint and the way' % name, ws.count('KRAID') == 2 and 'ELEVATOR TO KRAID' in ws and way(ws) and 'TAP TO SHOW' not in ws, ws)
        under = [q for q in t if q[0] in ('NEXT', 'ELEVATOR TO KRAID', 'TAP TO SHOW') or q[0].startswith('ROOMS') or q in [z for z in t if way([z[0]])] or (q[0] == 'KRAID' and q[2] > H / 2)]
        check('%s: the lines under the map neither overlap nor leave the page' % name, not overlaps(under) and not outside(under, W, H), under)
        pg.tap('NEXT'); ws = pg.words(**KRAID)
        check('%s: tapped again: hidden' % name, 'TAP TO SHOW' in ws and 'ELEVATOR TO KRAID' not in ws and not way(ws), ws)
        pg.tap('NEXT'); ws = pg.words(**KRAID)
        check('%s: open again' % name, 'ELEVATOR TO KRAID' in ws, ws)
        ws = pg.words(**RIDLEY)
        check('%s: the next step (RIDLEY) starts hidden' % name, 'TAP TO SHOW' in ws and 'ELEVATOR TO RIDLEY' not in ws and ws.count('RIDLEY') == 1 and not way(ws), ws)
        pg.tap('NEXT'); ws = pg.words(**RIDLEY)
        check('%s: and opens with a tap' % name, 'ELEVATOR TO RIDLEY' in ws and ws.count('RIDLEY') == 2, ws)
        check('%s: no page errors' % name, not pg.err, pg.err)
        pg.close()
    # Metroid Link (the RetroArch fork, Native.raStatus): the step at once, no button
    pg = LinkPage(b, 640, 480, rom=ROM, ra=True); pg.pg.evaluate(SEEN); pg.js('window.__md.setTab("map")')
    ws = pg.words(**KRAID)
    check('Metroid Link: the step at once, as before', ws.count('KRAID') == 2 and 'ELEVATOR TO KRAID' in ws and 'TAP TO SHOW' not in ws, ws)
    check('Metroid Link: no NEXT button', pg.button('NEXT') is None and pg.js('window.__md.next()')['tap'] is False, pg.buttons())
    check('Metroid Link: no page errors', not pg.err, pg.err)
    pg.close()
    b.close()
sys.exit(done())
