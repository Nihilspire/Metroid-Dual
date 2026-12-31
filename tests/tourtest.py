"""Both app tours (0.56, Dual Playbook 14): python3 tests/tourtest.py ROM.nes
The Link screen's: starts by itself after 3 s of calm play with the page in view, never in Metroid Link (RetroArch), hides while
paused or the page is out of view and comes back at the same step, walks every step at six shapes (two of them SINGLE SCREEN's panel)
with its card in view and off the part it frames, SKIP and DONE mark it seen and give back the player's tab, APP TOUR in OPTIONS
shows it again, a tap outside the card does nothing, a real pointer press works it. The launcher's: starts the first time the launcher
shows (never on the pause menu), its steps follow the ROM's state, every card in view at four shapes, the pad and taps work it, it
stays seen, APP TOUR under SETTINGS > GAMEPLAY (launcher only) shows it again. Exit code 1 on a failure."""
import sys
from pagekit import LinkPage, MenuPage, check, done
from playwright.sync_api import sync_playwright
rom = open(sys.argv[1], 'rb').read()
PLAY = dict(mode=(0, 3))

def inside(r, W, H): return r['x'] >= 0 and r['y'] >= 0 and r['x'] + r['w'] <= W and r['y'] + r['h'] <= H
def apart(a, b, m=3): return a['x'] + a['w'] + m <= b['x'] or b['x'] + b['w'] + m <= a['x'] or a['y'] + a['h'] + m <= b['y'] or b['y'] + b['h'] + m <= a['y']
def card_ok(name, c, W, H, frame):
    k = c['card']; bad = []
    if not inside(k, W, H): bad.append(('card off screen', k))
    if frame and not inside(frame, W, H): bad.append(('frame off screen', frame))
    if frame and not apart(k, frame): bad.append(('card over the part', k, frame))
    if any(len(l) * 8 > k['w'] - 20 for l in c['lines']): bad.append(('a line too long', c['lines']))
    if 18 + len(c['lines']) * 10 > c['buttons'][0]['y'] - k['y']: bad.append(('words over the buttons', c['lines']))
    if len(c['title']) * 8 + 10 + 5 * 8 + 10 > k['w']: bad.append(('title too long', c['title']))
    if not all(inside(bb, W, H) and bb['x'] >= k['x'] and bb['x'] + bb['w'] <= k['x'] + k['w'] and bb['y'] + bb['h'] <= k['y'] + k['h'] for bb in c['buttons']): bad.append(('buttons', c['buttons']))
    if c['buttons'][0]['x'] + c['buttons'][0]['w'] > c['buttons'][1]['x']: bad.append(('buttons overlap', c['buttons']))
    return bad

with sync_playwright() as p:
    b = p.chromium.launch()
    # ================================================================ the Link screen's tour
    SHAPES = [('4:3', 640, 480, 1, False), ('16:9', 854, 480, 1, False), ('portrait', 480, 640, 1, False), ('square (tabs only)', 500, 480, 1, False),
              ('panel 960x640 @1.5', 480, 640 / 1.5, 1.5, True), ('panel 1080x2400 @2.625', 945 / 2.625, 2400 / 2.625, 2.625, True)]
    for name, w, h, d, panel in SHAPES:
        pg = LinkPage(b, w, h, d, rom, panel=panel); W, H = pg.size()
        pg.poll(30, **PLAY); t = pg.js('window._linkTour()')
        check('link %s: not before 3 s of calm play' % name, t['step'] < 0 and not t['shown'], t['calm'])
        pg.poll(20, **PLAY); t = pg.js('window._linkTour()')
        check('link %s: starts by itself after 3 s' % name, t['shown'] and t['step'] == 0, (t['step'], t['calm']))
        ids = [s[0] for s in t['steps']]
        check('link %s: its steps' % name, ids == ['tabs', 'status', 'progress', 'map', 'next', 'states', 'options'] + (['panel'] if panel else []), ids)
        bad = []; framed = []
        for i in range(len(ids)):
            t = pg.js('window._linkTour()'); c = t['card']
            if not c or c['step'] != i: bad.append((i, 'no card', t['step'])); break
            if c['tab'] != t['steps'][i][3]: bad.append((i, 'tab', c['tab']))
            bad += [(i, c['id']) + x for x in card_ok(name, c, W, H, c['frame'])]
            framed.append(c['part'])
            words = [q[0] for q in pg.again()]
            if c['title'] not in words or (str(i + 1) + '/' + str(len(ids))) not in words: bad.append((i, 'card words', c['title']))
            pg.tap('TOUR ' + c['buttons'][1]['label'])
        check('link %s: every card in view, off its part, words fitting' % name, not bad, bad[:4])
        check('link %s: every step frames a part' % name, all(framed), list(zip(ids, framed)))
        t = pg.js('window._linkTour()'); check('link %s: DONE marks it seen and gives the map tab back' % name, t['seen'] and t['step'] < 0 and t['tab'] == 'map', t)
        check('link %s: no page errors' % name, not pg.err, pg.err[:2]); pg.close()

    # ---- pause, out of view, SKIP, the catch-all, APP TOUR, a real pointer
    pg = LinkPage(b, 640, 480, 1, rom); pg.set(visible=False); pg.poll(60, **PLAY)
    check('link: no start while the page is out of view', pg.js('window._linkTour()')['step'] < 0)
    pg.set(visible=True); pg.set(paused=True); pg.poll(60, **PLAY)
    check('link: no start while the game is paused', pg.js('window._linkTour()')['step'] < 0)
    pg.set(paused=False); pg.poll(50, **PLAY); check('link: starts once both are clear', pg.js('window._linkTour()')['shown'])
    pg.js('window._linkTourGo(3)'); pg.set(paused=True); pg.poll(**PLAY); t = pg.js('window._linkTour()')
    check('link: hidden while paused, the step kept', not t['shown'] and t['step'] == 3, t)
    pg.set(paused=False); pg.poll(**PLAY); t = pg.js('window._linkTour()'); check('link: back at the same step', t['shown'] and t['step'] == 3, t)
    pg.poll(**dict(PLAY, ending=1, endType=3)); t = pg.js('window._linkTour()'); check('link: the ending card hides it', not t['shown'] and t['step'] == 3)
    pg.tap('CLOSE'); pg.poll(3, mode=(1, 0)); pg.poll(3, **PLAY); t = pg.js('window._linkTour()'); check('link: after the ending it comes back', t['shown'] and t['step'] == 3, t)
    pg.js('window.__md.tap(1, 1)'); t = pg.js('window._linkTour()'); check('link: a tap outside the card does nothing', t['step'] == 3 and t['tab'] == 'map', t)
    c = t['card']['buttons'][1]; pg.click_page_px(c['x'] + c['w'] // 2, c['y'] + c['h'] // 2); pg.poll(**PLAY)
    check('link: a real press on NEXT goes on', pg.js('window._linkTour()')['step'] == 4)
    c = pg.js('window._linkTour()')['card']['buttons'][0]; pg.click_page_px(c['x'] + c['w'] // 2, c['y'] + c['h'] // 2); pg.poll(**PLAY)
    check('link: a real press on BACK goes back', pg.js('window._linkTour()')['step'] == 3)
    pg.js('window._linkTourGo(0)'); pg.tap('TOUR SKIP'); t = pg.js('window._linkTour()'); check('link: SKIP marks it seen', t['seen'] and t['step'] < 0, t)
    pg.js('window.__md.setTab("options")'); pg.js('window.__md.scroll(-1e6)'); found = False
    for i in range(60):
        if pg.tap('APP TOUR'): found = True; break
        pg.js('window.__md.scroll(8)')
    t = pg.js('window._linkTour()'); check('link: APP TOUR in OPTIONS starts it again at the first step', found and t['shown'] and t['step'] == 0 and t['tab'] == 'map', t)
    pg.js('window._linkTourGo(-1)'); check('link: leaving gives OPTIONS back', pg.js('window._linkTour()')['tab'] == 'options')
    check('link: no page errors', not pg.err, pg.err[:2]); pg.close()
    pg = LinkPage(b, 640, 480, 1, rom, ra=True); pg.poll(60, **PLAY); t = pg.js('window._linkTour()')
    pg.js('window.__md.setTab("options")'); ow = set()
    for i in range(60): ow |= {q[0] for q in pg.again()}; pg.js('window.__md.scroll(8)')
    check('link: none in Metroid Link (RetroArch), and no APP TOUR row', t['step'] < 0 and not t['parts'] and 'APP TOUR' not in ow, (t['step'], list(t['parts'])))
    check('link (RetroArch): no page errors', not pg.err, pg.err[:2]); pg.close()

    # ================================================================ the launcher's tour
    for name, w, h, d in (('4:3', 900, 675, 1), ('16:9', 1280, 720, 1), ('phone portrait', 412, 915, 2.6), ('Konkr 3:2', 960, 640, 1)):
        for rname, kw, want in (('continue', {}, ['WELCOME', 'YOUR ROM', 'CONTINUE', 'START GAME', 'SAVE STATES', 'SETTINGS', 'IN PLAY', 'THE LINK SCREEN']),
                                ('no ROM', dict(present=False), ['WELCOME', 'NEEDS YOUR ROM', 'PICK ROM', 'SETTINGS', 'IN PLAY', 'THE LINK SCREEN']),
                                ('wrong ROM', dict(ok=False), ['WELCOME', 'UNKNOWN ROM', 'CONTINUE', 'START GAME', 'SAVE STATES', 'SETTINGS', 'IN PLAY', 'THE LINK SCREEN']),
                                ('first start', dict(auto=False), ['WELCOME', 'YOUR ROM', 'START GAME', 'SAVE STATES', 'SETTINGS', 'IN PLAY', 'THE LINK SCREEN'])):
            mp = MenuPage(b, w, h, rom, d, **kw); mp.words(); W, H = mp.size(); t = mp.js('window._menuTour()')
            titles = [s[0] for s in t['steps']]
            check('menu %s, %s: starts by itself, these steps' % (name, rname), t['on'] and t['card']['step'] == 0 and titles == want, titles)
            bad = []
            for i, ti in enumerate(titles):
                mp.words(); c = mp.js('window._menuTour()')['card']
                if not c or c['step'] != i: bad.append((i, 'no card')); break
                bad += [(i, ti) + x for x in card_ok(name, c, W, H, c['frame'])]
                if ti in ('CONTINUE', 'START GAME', 'SAVE STATES', 'PICK ROM', 'SETTINGS'):
                    if c['sel'] != ti: bad.append((i, 'cursor', c['sel']))
                    if not c['frame']: bad.append((i, 'no frame'))
                if ti in ('YOUR ROM', 'NEEDS YOUR ROM', 'UNKNOWN ROM') and not c['frame']: bad.append((i, 'no frame on the ROM line'))
                mp.words(['ok'])
            check('menu %s, %s: every card in view, off its part, on its row' % (name, rname), not bad, bad[:4])
            t = mp.js('window._menuTour()'); check('menu %s, %s: the last OK ends it, seen' % (name, rname), not t['on'] and t['seen'], t)
            check('menu %s, %s: nothing started underneath' % (name, rname), not [s for s in mp.sets() if s.startswith(('start', 'pickRom'))], mp.sets())
            check('menu %s, %s: no page errors' % (name, rname), not mp.err, mp.err[:2]); mp.close()

    mp = MenuPage(b, 900, 675, rom); mp.words(); mp.words(['ok', 'ok']); check('menu: OK twice: step 3', mp.js('window._menuTour()')['card']['step'] == 2)
    mp.words(['back']); check('menu: BACK goes back', mp.js('window._menuTour()')['card']['step'] == 1)
    mp.words(['right']); mp.words(['left', 'left']); check('menu: RIGHT and LEFT too', mp.js('window._menuTour()')['card']['step'] == 0)
    c = mp.js('window._menuTour()')['card']; nb = c['buttons'][1]; mp.click_page_px(nb['x'] + nb['w'] // 2, nb['y'] + nb['h'] // 2)
    check('menu: a tap on NEXT goes on', mp.js('window._menuTour()')['card']['step'] == 1)
    mp.words(); c = mp.js('window._menuTour()')['card']; mp.click_page_px(2 if c['card']['x'] > 4 else W - 3, 2)
    check('menu: a tap outside the card does nothing', mp.js('window._menuTour()')['card']['step'] == 1 and not mp.sets(), mp.sets())
    mp.words(); c = mp.js('window._menuTour()')['card']; bb = c['buttons'][0]; mp.click_page_px(bb['x'] + bb['w'] // 2, bb['y'] + bb['h'] // 2)
    check('menu: a tap on BACK goes back', mp.js('window._menuTour()')['card']['step'] == 0)
    mp.words(['back']); t = mp.js('window._menuTour()'); check('menu: BACK on the first step skips, seen', not t['on'] and t['seen'], t)
    mp.pg.reload(); mp.pg.wait_for_timeout(150); mp.words(); check('menu: seen, it stays away after a restart', not mp.js('window._menuTour()')['on'])
    def goto(label):
        for i in range(30):
            if mp.js('window._menuRows()')['label'] == label: mp.words(['ok']); return True
            mp.words(['down'])
        return False
    ok = goto('SETTINGS') and goto('GAMEPLAY'); r = mp.js('window._menuRows()')
    check('menu: APP TOUR under SETTINGS > GAMEPLAY on the launcher', ok and 'APP TOUR' in r['rows'], r)
    goto('APP TOUR'); t = mp.js('window._menuTour()'); r = mp.js('window._menuRows()')
    check('menu: APP TOUR goes back to the launcher at the first step', t['on'] and t['card']['step'] == 0 and r['page'] == 'main', (t['on'], r['page']))
    check('menu: no page errors', not mp.err, mp.err[:2]); mp.close()
    mp = MenuPage(b, 900, 675, rom, mode='pause'); mp.words(); check('menu: never on the pause menu', not mp.js('window._menuTour()')['on'])
    ok = goto('SETTINGS') and goto('GAMEPLAY'); check('menu: no APP TOUR under the pause menu\'s GAMEPLAY', ok and 'APP TOUR' not in mp.js('window._menuRows()')['rows'], mp.js('window._menuRows()'))
    check('menu (pause): no page errors', not mp.err, mp.err[:2]); mp.close(); b.close()
sys.exit(done())
