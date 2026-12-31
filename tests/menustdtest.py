"""The menus' standard layout (0.58; Dual Playbook 05 "Launcher and pause", after Portrait of Ruin Dual 0.58-0.60): python3 tests/menustdtest.py ROM.nes
1. Every page at nine screens, by pad and by touch, on the launcher and paused: buttons all one width, inside the page and clear of the
   title, the message and the foot; every row shown when it's picked; every row's message drawn whole; nothing drawn over anything;
   touched, buttons 48 CSS px apart; SETTINGS and its pages' rows; back lands on the row that opened the page.
2. A row that asks (START GAME over a CONTINUE, RESET GAME): SURE?, a double tap isn't an answer, 5 s or a move lets it go.
3. SCREEN LAYOUT: AUTO / SINGLE SCREEN / SECOND SCREEN, what each says on one screen and on two, TWO-SCREEN OPTIONS, the foot's words.
4. LINK PANEL's page: off dims the rest; each change saved to the Link page's store and told to it; the Link page takes them (TAB SIZE, zoom).
5. SIGNED CARDS: newest first, DELETE pressed twice, the Link page told, the last card gone.
6. Touch: a drag scrolls and presses nothing; a tap acts on what was under it; the left side of a picked setting steps back.
7. A hidden page (0 x 0, as LINK PANEL: OFF leaves the Link page) and slivers: both pages answer at once and draw again at a real size.
Reads the words and the pages' own hooks, not pixels. Needs Playwright. Exit code 1 on a failure."""
import json, os, sys, tempfile
from pagekit import LinkPage, MenuPage, ROOT, check, done, host, native, overlaps, outside
from playwright.sync_api import sync_playwright
rom = open(sys.argv[1], 'rb').read()
BINDS = [{'name': n, 'keys': k} for n, k in (('UP', ['D-PAD UP']), ('DOWN', ['D-PAD DOWN']), ('LEFT', ['D-PAD LEFT']), ('RIGHT', ['D-PAD RIGHT']), ('B', ['B', 'KEY Z']),
         ('A', ['A', 'KEY X']), ('SELECT', ['SELECT', 'R SHIFT']), ('START', ['START', 'ENTER']), ('TURBO B', ['Y']), ('TURBO A', ['X']), ('PAUSE MENU', ['MODE', 'ESC']),
         ('FAST FORWARD', ['R1', 'TAB']), ('QUICK SAVE', ['L2', 'F5']), ('QUICK LOAD', ['R2', 'F7']), ('3D VIEW', ['R3', 'F2']), ('3D DEPTH +', ['PAGE UP']),
         ('3D DEPTH -', ['PAGE DOWN']), ('LINK PANEL', ['L1', 'F4']), ('REWIND', []))] + [{'name': 'COMBO KEY', 'keys': ['L3'], 'head': 'COMBOS'}] + \
        [{'name': n, 'keys': k} for n, k in (('SAVE SLOT 1', ['L3 & L1']), ('LOAD SLOT 1', ['L3 & L2']), ('REWIND', ['L3 & X']), ('FAST FORWARD', ['L3 & R1']))]
INK = """(() => { var c = document.createElement('canvas'); c.width = 120; c.height = 60; var x = c.getContext('2d'); x.fillStyle = '#fff'; x.fillRect(4, 30, 110, 3); return c.toDataURL('image/png'); })()"""
def card(n, sig, **kw):
    c = {'t': 1000 + n, 'date': 'DEC %d, 2026' % n, 'clock': '21:0%d' % n, 'secs': 3600 * n + 61, 'ending': n, 'percent': 10 * n, 'sig': sig,
         'col': {'percent': 10 * n, 'tanks': n, 'tanksTotal': 8, 'missiles': n, 'missilesTotal': 21, 'gear': n, 'gearTotal': 8}}
    c.update(kw); return c
RA = {'on': True, 'user': 'TestUser', 'points': '1234', 'saved': 'TestUser', 'state': 'in', 'err': '', 'game': 'MOCK SET', 'unlocked': '2', 'total': '7'}
SETT = {'split': 'lr', 'aspect': 'pixel', 'palette': 'digital-prime-fbx', 'devUnlock': True, 'cam3d': 'diorama'}        # every row there is, the longest words
SCREENS = (('16:9', 854, 480, 2), ('Pocket S 2560x1440 @3', 853, 480, 3), ('Konkr 960x640 @1.5', 640, 426, 1.5), ('4:3', 640, 480, 1.5), ('Duo half 1000x1080', 500, 540, 2),
           ('phone landscape', 915, 412, 2.6), ('phone portrait', 412, 915, 2.6), ('small portrait', 360, 640, 2), ('very wide', 1200, 480, 1))
PATHS = [['SETTINGS'], ['SETTINGS', 'PICTURE'], ['SETTINGS', 'PICTURE', 'TWO-SCREEN OPTIONS'], ['SETTINGS', 'PICTURE', '3D VIEW'], ['SETTINGS', 'GAMEPLAY'], ['SETTINGS', 'GAMEPLAY', 'PLAYTEST CODES'],
         ['SETTINGS', 'LINK PANEL'], ['SETTINGS', 'TOUCH PAD'], ['SETTINGS', 'RETROACHIEVEMENTS'], ['SETTINGS', 'CONTROLLER BUTTONS']]


def st(mp): return mp.js('window._menuRows()')
def pick(mp, label):
    for i in range(60):
        if st(mp)['label'] == label: return True
        mp.words(['down'])
    return False
def goto(mp, label):
    if not pick(mp, label): return False
    mp.words(['ok']); return True
def once(t):
    """each word once, without a title's drop shadow"""
    t = [list(x) for x in dict.fromkeys(tuple(q) for q in t)]
    return [q for q in t if not any(z[0] == q[0] and z[1] == q[1] - 1 and z[2] == q[2] - 1 for z in t)]
def finger(mp, kind, x, y):
    mp.js("""([k, x, y]) => document.getElementById('c').dispatchEvent(new PointerEvent(k, { pointerType: 'touch', pointerId: 7, clientX: x, clientY: y, bubbles: true }))""", [kind, x, y])
def css(mp, x, y):
    W, H = mp.size(); vw, vh = mp.js('[innerWidth, innerHeight]'); return (x * vw / W, y * vh / H)
def tap(mp, x, y):
    a, b = css(mp, x, y); finger(mp, 'pointerdown', a, b); finger(mp, 'pointerup', a, b)


def page_check(mp, touch):
    """Walks the page's rows: the list of what's wrong"""
    bad = []; W, H = mp.size(); sc = mp.js('innerHeight') / H; n = len(st(mp)['rows'])
    for k in range(n):
        if k: mp.words(['down'])
        if touch: mp.words(); finger(mp, 'pointerdown', 0, 0); finger(mp, 'pointerup', 0, 0)
        t = once(mp.js('(window.__t = [], window.refresh(), window.__t)')); r = st(mp); lay = r['lay']; c = lay['cells'][r['sel']]; lab = r['label']
        if not c or not c['shown']: bad.append((lab, 'picked but not shown')); continue
        o = overlaps([q for q in t if q[0] not in ('>', '<')]); out = outside(t, W, H)
        if o or out: bad.append((lab, 'over', o[:2], 'off', out[:2]))
        b = r['buttons']; ws = {x[3] for x in b}
        if r['page'] != 'buttons' and len(ws) != 1: bad.append((lab, 'widths', ws))
        if any(x[1] < 0 or x[1] + x[3] > W for x in b): bad.append((lab, 'a button off the side'))
        if r['page'] != 'buttons' and max(x[2] + x[4] for x in b) > lay['msgY'] + 2: bad.append((lab, 'buttons over the message', max(x[2] + x[4] for x in b), lay['msgY']))
        words = ' '.join(q[0] for q in t)
        if lab != 'BACK' and (not r['help'] or r['help'] not in words): bad.append((lab, 'message not whole', r['help']))
        foot = [q for q in t if q[0].startswith('V0.')]
        if not foot or lay['msgY'] + lay['room'] * 10 > H - (12 if touch else 23): bad.append((lab, 'message on the foot', lay['msgY'], lay['room'], H))
        if touch:
            ys = {}
            for x in b: ys.setdefault(x[1], []).append(x[2])
            gaps = [q - p_ for v in ys.values() for p_, q in zip(sorted(v), sorted(v)[1:])]
            if gaps and min(gaps) * sc < 47.5: bad.append((lab, 'rows too close', round(min(gaps) * sc, 1)))
    return bad


with sync_playwright() as p:
    b = p.chromium.launch(args=['--allow-file-access-from-files'])
    pg = b.new_page(); SIG = pg.evaluate(INK); pg.close()
    HALL = {'md.menuTour': '1', 'md.hall': json.dumps([card(1, SIG, t=None), card(2, SIG), card(3, SIG, dev=True)])}
    # ---------------------------------------------------------------- 1. every page, every screen
    for name, w, h, d in SCREENS:
        for touch in (False, True):
            tag = '1 %s%s' % (name, ' (touch)' if touch else ''); bad = []; landed = []
            for mode in ('launcher', 'pause'):
                mp = MenuPage(b, w, h, rom, d, mode=mode, settings=SETT, store=HALL, binds=BINDS, ra=RA, size='2560x1440')
                mp.words(); r = st(mp)
                want = ['CONTINUE', 'START GAME', 'SAVE STATES', 'CHANGE ROM', 'SETTINGS', 'EXIT'] if mode == 'launcher' else ['RESUME', 'SAVE STATES', 'ACHIEVEMENTS', 'SIGNED CARDS', 'SETTINGS', 'QUIT TO TITLE']
                if r['rows'] != want: bad.append((mode, r['rows']))
                bad += [(mode, 'main') + x for x in page_check(mp, touch)]
                for path in PATHS:
                    mp.js("window.show('%s')" % mode); ok = all(goto(mp, l) for l in path); r = st(mp)
                    if not ok: bad.append((mode, path, 'not found')); continue
                    if path == ['SETTINGS'] and len(r['rows']) > 8: bad.append((mode, 'SETTINGS has', len(r['rows'])))
                    if r['rows'][-1] != 'BACK': bad.append((mode, path, 'no BACK last'))
                    bad += [(mode, path[-1]) + x for x in page_check(mp, touch)]
                    mp.words(['back']); r = st(mp)
                    if r['label'] != path[-1]: landed.append((mode, path[-1], r['label']))
                if mp.err: bad.append((mode, 'page error', mp.err[:1]))
                mp.close()
            check('%s: every page fits, one width, whole messages' % tag, not bad, bad[:5])
            check('%s: back lands on the row that opened the page' % tag, not landed, landed[:4])

    # ---------------------------------------------------------------- 2. rows that ask
    mp = MenuPage(b, 854, 480, rom, 2, store=HALL); mp.words(); pick(mp, 'START GAME'); mp.words(['ok']); t = [q[0] for q in mp.words()]; r = st(mp)
    check('2 START GAME over a CONTINUE asks: SURE?, and what it loses', r['asking'] == 'START GAME' and 'SURE?' in t and r['help'].startswith('PRESS AGAIN TO START OVER') and not mp.sets(), (r['asking'], r['help'], mp.sets()))
    mp.js("window.show('launcher')"); pick(mp, 'START GAME'); mp.js("(pad('ok'), pad('ok'))"); check('2 a double tap is not an answer', not mp.sets() and st(mp)['asking'] == 'START GAME', mp.sets())
    mp.pg.wait_for_timeout(600); mp.words(['ok']); check('2 pressed again, it starts', mp.sets() == ['start false'], mp.sets())
    mp.js("window.show('launcher')"); pick(mp, 'START GAME'); mp.words(['ok', 'down', 'up']); r = st(mp); check('2 a move lets it go', r['label'] == 'START GAME' and r['asking'] == '', r['asking'])
    mp.words(['ok', 'back']); check('2 BACK lets it go', st(mp)['asking'] == '' and st(mp)['page'] == 'main')
    mp.words(['ok']); mp.pg.wait_for_timeout(5800); check('2 5 s lets it go', st(mp)['asking'] == '' and 'SURE?' not in [q[0] for q in mp.words()] and mp.sets() == ['start false'], mp.sets()); mp.close()
    mp = MenuPage(b, 854, 480, rom, 2, auto=False, store=HALL); mp.words(); goto(mp, 'START GAME'); check('2 with no CONTINUE, START GAME starts at once', mp.sets() == ['start false'] and 'CONTINUE' not in st(mp)['rows'], mp.sets()); mp.close()
    mp = MenuPage(b, 854, 480, rom, 2, mode='pause', store=HALL); mp.words(); goto(mp, 'SETTINGS'); goto(mp, 'GAMEPLAY'); goto(mp, 'RESET GAME'); r = st(mp)
    check('2 RESET GAME asks', r['asking'] == 'RESET GAME' and 'reset' not in mp.sets() and 'APP TOUR' not in r['rows'], (r['asking'], mp.sets()))
    mp.pg.wait_for_timeout(600); mp.words(['ok']); check('2 and resets on the second press', mp.sets() == ['reset'], mp.sets()); mp.close()
    mp = MenuPage(b, 854, 480, rom, 2, present=False, store=HALL); t = [q[0] for q in mp.words()]; r = st(mp)
    check('2 no ROM: starts on PICK ROM; START GAME and SAVE STATES dim', r['label'] == 'PICK ROM' and r['rows'] == ['START GAME', 'SAVE STATES', 'PICK ROM', 'SETTINGS', 'EXIT'] and r['dims'] == [True, True, False, False, False] and 'NO ROM SELECTED' in t, r)
    pick(mp, 'START GAME'); mp.words(['ok']); check('2 a dim row does nothing and says why', not mp.sets() and st(mp)['help'] == 'PICK YOUR ROM FIRST', (mp.sets(), st(mp)['help'])); mp.close()

    # ---------------------------------------------------------------- 3. SCREEN LAYOUT
    for how, two, say, foot in (('panel', False, 'ONE SCREEN FOUND: THE LINK SLIDES IN FROM AN ARROW ON THE RIGHT EDGE', 'ONE SCREEN'), ('hinge', True, 'TWO SCREENS FOUND: THE LINK HAS ONE TO ITSELF', 'TWO SCREENS'),
                                ('external', True, 'TWO SCREENS FOUND: THE LINK HAS ONE TO ITSELF', 'TWO SCREENS'), ('split', False, 'THE LINK IS WHERE TWO-SCREEN OPTIONS PUT IT', 'ONE SCREEN')):
        mp = MenuPage(b, 854, 480, rom, 2, how=how, two=two, store=HALL); t = [q[0] for q in mp.words()]
        check('3 %s: the foot says %s' % (how, foot), foot in t, t[-3:])
        goto(mp, 'SETTINGS'); goto(mp, 'PICTURE'); r = st(mp)
        check('3 %s: SCREEN LAYOUT first, AUTO, and what it found' % how, r['rows'][0] == 'SCREEN LAYOUT' and r['values'][0] == 'AUTO' and r['help'] == say, (r['rows'][0], r['values'][0], r['help'])); mp.close()
    for kw, say in ((dict(how='panel', two=True), 'SECOND DISPLAY IS OFF'), (dict(how='alone', two=True, settings={'linkOn': False}), 'THE LINK PANEL IS OFF')):
        mp = MenuPage(b, 854, 480, rom, 2, store=HALL, **kw); mp.words(); goto(mp, 'SETTINGS'); goto(mp, 'PICTURE'); r = st(mp)
        check('3 two screens, the Link on neither: AUTO says why (%s)' % say, r['help'].startswith(say), r['help']); mp.close()
    mp = MenuPage(b, 854, 480, rom, 2, how='panel', two=False, store=HALL); mp.words(); goto(mp, 'SETTINGS'); goto(mp, 'PICTURE')
    check('3 AUTO has TWO-SCREEN OPTIONS', 'TWO-SCREEN OPTIONS' in st(mp)['rows'], st(mp)['rows'])
    mp.words(['right']); r = st(mp); check('3 RIGHT: SINGLE SCREEN, saved, its message, no TWO-SCREEN OPTIONS', mp.sets() == ['layout=single'] and r['values'][0] == 'SINGLE SCREEN' and r['help'].startswith('THE LINK SLIDES IN') and 'TWO-SCREEN OPTIONS' not in r['rows'], (mp.sets(), r))
    mp.words(['ok']); r = st(mp); check('3 OK: SECOND SCREEN', mp.sets()[-1] == 'layout=second' and r['values'][0] == 'SECOND SCREEN' and r['help'].startswith('THE LINK ON A SCREEN OF ITS OWN'), r['help'])
    mp.words(['right']); check('3 and round to AUTO', mp.sets()[-1] == 'layout=auto'); mp.words(['left']); check('3 LEFT steps back', mp.sets()[-1] == 'layout=second'); mp.close()

    # ---------------------------------------------------------------- 4. LINK PANEL's page, and the Link page
    mp = MenuPage(b, 854, 480, rom, 2, mode='pause', store=dict(HALL, **{'md.opts': json.dumps({'guide': False, 'other': 5})})); mp.words(); goto(mp, 'SETTINGS'); goto(mp, 'LINK PANEL'); r = st(mp)
    check("4 its rows and the Link page's own values", r['rows'] == ['LINK PANEL', 'TAB SIZE', 'GUIDE', 'MAP ITEMS', 'ALL ROOMS', 'MAP ZOOM', 'BACK'] and r['values'][:6] == ['ON', 'NORMAL', 'OFF', 'EXPLORED', 'OFF', 'CLOSE'], (r['rows'], r['values']))
    told = []
    for lab, want, k, v in (('TAB SIZE', 'LARGE', 'tabSize', 1), ('GUIDE', 'ON', 'guide', True), ('MAP ITEMS', 'ALL', 'markers', 'all'), ('ALL ROOMS', 'ON', 'reveal', True), ('MAP ZOOM', 'WHOLE', 'zoom', 'whole')):
        goto(mp, lab); r = st(mp); i = r['rows'].index(lab); last = (mp.sets() or [''])[-1]; o = mp.js('JSON.parse(localStorage.getItem("md.opts"))')
        check('4 %s: %s, saved and told to the Link page' % (lab, want), r['values'][i] == want and o[k] == v and o['other'] == 5 and last == 'tell ' + json.dumps({'opts': {k: v}}, separators=(',', ':')), (r['values'], o, last)); told.append({k: v})
    goto(mp, 'LINK PANEL'); r = st(mp); check('4 off: linkOn=false, the rest dim', mp.sets()[-1] == 'linkOn=false' and r['dims'] == [False] + [True] * 5 + [False], (mp.sets()[-1], r['dims']))
    n = len(mp.sets()); goto(mp, 'GUIDE'); r = st(mp); check('4 a dim one does nothing and says why', len(mp.sets()) == n and r['help'] == 'THE LINK PANEL IS OFF', (mp.sets()[n:], r['help']))
    mp.words(['back', 'back']); mp.info(linkShown=False); mp.words(); check('4 off, the pause menu has no LINK PANEL', 'LINK PANEL' not in st(mp)['rows'], st(mp)['rows']); mp.close()
    lp = LinkPage(b, 640, 480, 1, rom, store={'md.tour': '1', 'md.hall': HALL['md.hall']}); lp.poll(3, mode=(0, 3)); W, H = lp.size(); h0 = H - lp.js('window.__md.layout().tabY')
    hs = []
    for v in (1, 2, 0): lp.js('(m) => window.onMenu(m)', {'opts': {'tabSize': v}}); lp.poll(2); hs.append(H - lp.js('window.__md.layout().tabY'))
    check('4 Link: TAB SIZE makes the tabs taller, and back', h0 < hs[0] < hs[1] and hs[2] == h0, (h0, hs))
    for w, h in ((640, 480), (854, 480), (480, 426), (412, 915)):
        q = LinkPage(b, w, h, 1, rom, store={'md.tour': '1', 'md.opts': json.dumps({'tabSize': 2})}); W, H = q.size(); q.poll(3, mode=(0, 3)); bad = []
        for tb in ('map', 'password', 'options'):
            q.js('(t) => window.__md.setTab(t)', tb); t = once(q.poll(1)); ty = q.js('window.__md.layout().tabY'); o = outside([z for z in t if z[2] < ty or z[0] in ('MAP', 'OPTIONS', 'STATUS')], W, H)       # below the tabs' top: a list's rows, scrolled out
            if o: bad.append((tb, o[:2]))
        check('4 Link %dx%d: LARGER tabs, everything inside the page' % (w, h), not bad and not q.err, (bad, q.err)); q.close()
    lp.js("window.__md.setTab('options')")
    for m in told: lp.js('(m) => window.onMenu(m)', {'opts': m})
    o = lp.js('JSON.parse(localStorage.getItem("md.opts"))'); check('4 Link: takes and keeps every one', all(o[k] == v for m in told for k, v in m.items()), o)
    lp.js('(m) => window.onMenu(m)', {'dropCard': '1003'}); c = lp.js('window.__md.cards()'); left = lp.js('JSON.parse(localStorage.getItem("md.hall")).length')
    check('4 Link: a card deleted in the menu goes here too', c['hall'] == 2 and left == 2, (c, left))
    lp.js('(m) => window.onMenu(m)', {'dropCard': 'no such'}); check('4 Link: one it does not have changes nothing', lp.js('window.__md.cards()')['hall'] == 2 and not lp.err, lp.err); lp.close()

    # ---------------------------------------------------------------- 5. SIGNED CARDS
    for name, w, h, d in SCREENS:
        mp = MenuPage(b, w, h, rom, d, mode='pause', store=HALL); mp.words(); goto(mp, 'SIGNED CARDS'); mp.pg.wait_for_timeout(150); bad = []; W, H = mp.size()
        def cards(): return mp.js('window._cards()')
        for i in range(3):
            mp.words(); mp.pg.wait_for_timeout(150); t = once(mp.words()); c = cards(); ws = [q[0] for q in t]; o = overlaps(t); out = outside(t, W, H)
            if c['at'] != i or o or out or ('DEC %d, 2026' % (3 - i)) not in ws or len(c['ink']) != 1: bad.append((i, c['at'], o[:2], out[:2], len(c['ink'])))
            if ('CODES USED' in ws) != (i == 0): bad.append((i, 'CODES USED'))
            fx = c['box']['field']
            for k in c['ink']:
                if k[0] < fx[0] or k[0] + k[2] > fx[0] + fx[2] or k[1] < fx[1] or k[1] + k[3] > fx[1] + fx[3]: bad.append((i, 'ink outside its field', k, fx))
            mp.words(['right'])
        check('5 %s: three cards, newest first, all in place' % name, not bad and cards()['at'] == 2, bad[:3])
        mp.words(['left', 'up', 'ok']); t = [q[0] for q in mp.words()]; c = cards()
        check('5 %s: DELETE asks' % name, c['armed'] and 'SURE?' in t and c['msg'] == 'PRESS AGAIN TO DELETE THIS CARD FOR GOOD' and c['n'] == 3, c)
        mp.words(['down']); mp.words(['up']); mp.js("(pad('ok'), pad('ok'))"); check('5 %s: a double tap deletes nothing' % name, cards()['n'] == 3 and cards()['armed'])
        mp.pg.wait_for_timeout(600); mp.words(['ok']); c = cards()
        check('5 %s: pressed again it goes, and the Link page is told' % name, c['n'] == 2 and c['msg'] == 'CARD DELETED' and not c['del'] and mp.sets() == ['tell {"dropCard":"1002"}'], (c, mp.sets()))
        check('5 %s: the two others stay' % name, [x['date'] for x in mp.js('JSON.parse(localStorage.getItem("md.hall"))')] == ['DEC 1, 2026', 'DEC 3, 2026']); check('5 %s: no page errors' % name, not mp.err, mp.err[:1])
        if name == '16:9':
            mp.words(['up', 'ok']); mp.words(['down']); check('5 DOWN lets DELETE go', not cards()['armed'] and not cards()['del'])
            mp.words(['up', 'ok']); mp.pg.wait_for_timeout(3800); check('5 3 s lets it go', not cards()['armed'] and cards()['n'] == 2)
            for i in range(2): mp.words(['up', 'ok']); mp.pg.wait_for_timeout(600); mp.words(['ok'])
            t = [q[0] for q in mp.words()]; check('5 the last one gone: says so, only BACK', cards()['n'] == 0 and 'BACK' in t and 'DELETE' not in t and 'CARD DELETED' in t, t)
            mp.pg.wait_for_timeout(3800); check('5 then NO SIGNED CARDS YET', 'NO SIGNED CARDS YET' in [q[0] for q in mp.words()])
            mp.words(['ok']); r = st(mp); check('5 and the row is gone from the pause menu', r['page'] == 'main' and 'SIGNED CARDS' not in r['rows'], r['rows'])
        mp.close()

    # ---------------------------------------------------------------- 6. touch
    mp = MenuPage(b, 640, 426, rom, 1.5, store=HALL, binds=BINDS); mp.words(); goto(mp, 'SETTINGS'); goto(mp, 'PICTURE'); finger(mp, 'pointerdown', 0, 0); finger(mp, 'pointerup', 0, 0); r = st(mp)
    check('6 PICTURE scrolls here', r['lay']['scrolls'] and r['scroll'] == 0, (r['lay']['scrolls'], r['scroll']))
    i, x, y, w, h = r['buttons'][3]; a, c = css(mp, x + w / 2, y + h / 2); s0 = mp.sets()
    finger(mp, 'pointerdown', a, c)
    for k in range(1, 14): finger(mp, 'pointermove', a, c - k * 8)
    finger(mp, 'pointerup', a, c - 104); r2 = st(mp); check('6 a drag up scrolls and presses nothing', r2['scroll'] > 0 and mp.sets() == s0 and r2['page'] == 'picture', (r2['scroll'], mp.sets(), r2['page']))
    mp.pg.wait_for_timeout(400); check('6 and it stays there', st(mp)['scroll'] == r2['scroll'], st(mp)['scroll'])
    for k in range(3):
        finger(mp, 'pointerdown', a, 100)
        for j in range(1, 14): finger(mp, 'pointermove', a, 100 + j * 12)
        finger(mp, 'pointerup', a, 260)
    check('6 a drag down scrolls back', st(mp)['scroll'] == 0, st(mp)['scroll'])
    def shape_row(): r = st(mp); return [z for z in r['buttons'] if r['rows'][z[0]] == 'PICTURE SHAPE'][0]
    q = shape_row(); tap(mp, q[1] + 6, q[2] + q[4] / 2); check('6 a tap on a setting steps it, the left side too the first time', mp.sets() == ['aspect=pixel'], mp.sets())
    q = shape_row(); tap(mp, q[1] + 6, q[2] + q[4] / 2); check('6 picked, the left side steps back', mp.sets()[-1] == 'aspect=4:3', mp.sets())
    q = shape_row(); tap(mp, q[1] + q[3] - 6, q[2] + q[4] / 2); check('6 and the right side on', mp.sets()[-1] == 'aspect=pixel', mp.sets()); mp.close()
    mp = MenuPage(b, 854, 480, rom, 2, store=HALL); mp.words(); r = st(mp); q = [z for z in r['buttons'] if r['rows'][z[0]] == 'EXIT'][0]; tap(mp, q[1] + q[3] / 2, q[2] + q[4] / 2)
    check('6 the first touch acts on what was under the finger, though the rows then move', mp.sets() == ['exit'] and st(mp)['label'] == 'EXIT', (mp.sets(), st(mp)['label']))
    check('6 no page errors', not mp.err, mp.err[:1]); mp.close()

    # ---------------------------------------------------------------- 7. no size: each page in a frame, so it really has none
    for which in ('menu', 'link'):
        pg = b.new_page(viewport={'width': 900, 'height': 600}); err = []; pg.on('pageerror', lambda e: err.append(str(e))); pg.set_default_timeout(8000)
        pg.add_init_script(host(rom, store=HALL) if which == 'menu' else native(rom, store={'md.tour': '1'}))
        html = os.path.join(tempfile.mkdtemp(), 'frame.html')
        open(html, 'w').write('<body style="margin:0"><iframe id=f style="border:0;width:0;height:0" src="file://%s/app/assets/%s/index.html"></iframe>' % (ROOT, which))
        bad = []
        try:
            pg.goto('file://' + html); pg.wait_for_timeout(400); fr = pg.frames[1]
            for w, h in ((0, 0), (0, 300), (300, 0), (1, 300), (300, 1), (0, 0), (640, 480), (0, 0), (412, 800)):
                pg.evaluate('([w, h]) => { var f = document.getElementById("f"); f.style.width = w + "px"; f.style.height = h + "px"; }', [w, h]); pg.wait_for_timeout(250)
                W, H, iw = fr.evaluate('() => [document.getElementById("c").width, document.getElementById("c").height, innerWidth]')
                if iw != w or not (0 < W <= 2400 and 0 < H <= 2400): bad.append((w, h, 'page', W, H, iw))
                if w >= 400 and abs(W / H - w / h) > 0.02: bad.append((w, h, 'not its shape again', W, H))
        except Exception as e: bad.append(str(e)[:120])
        check('7 the %s page at 0 x 0 and slivers: still answering, and its shape again after' % which, not bad and not err, (bad, err[:1])); pg.close()
    b.close()
sys.exit(done())
