"""UI checks for what 0.48 changed: python3 tests/uitest.py ROM.nes [tree, default this one]
Menus: button prompts (none on touch or Linux), a help line for every row, rows at least 48 CSS px apart once touched, the OK/BACK
swap, UNDO LOAD, readable palette names, one name for BORDERS. Link page: option rows and tabs at least 48 CSS px, GAME OVER and
PASSWORD instead of TITLE SCREEN. Reads the words the pages draw (NesGfx.text), not pixels. Needs Playwright. Exit code 1 on a failure."""
import base64, json, os, sys
from playwright.sync_api import sync_playwright
rom = open(sys.argv[1], 'rb').read(); ROOT = os.path.abspath(sys.argv[2]) if len(sys.argv) > 2 else os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
failed = []
def check(name, ok, got=''):
    print(('ok    ' if ok else 'FAIL  ') + name + ('' if ok else '   ' + str(got)[:300]))
    if not ok: failed.append(name)

HOOK = """() => { window.__t = []; ['text', 'textC', 'textR'].forEach(function (f) { var o = NesGfx[f]; NesGfx[f] = function (c, s, x, y, col, k) {
  window.__t.push([String(s), x, y, f]); return o.apply(NesGfx, arguments); }; }); }"""
def host(settings, linux=False, undo=False):
    s = dict(aspect='4:3', bezels=True, integer=False, palette='composite-direct-fbx', touch='auto', padOpacity=70, split='auto', swap=False, side=False,
             useExternal=True, skipLauncher=False, audio=True, dev3d=True, cam3d='tilt', depth3d=16, back3d='near', cave3d=True, light3d=True, border3d=True, wide3d=True)
    s.update(settings)
    return """window.SETS = []; var S = %s;
window.Host = { info: function () { return JSON.stringify({ version: '0.48', mode: 'pause', linux: %s, undo: %s, rom: { present: true, ok: true, crc: '70080810' }, auto: true,
    settings: S, screens: { how: 'external', size: '1920x1080', model: 'Retroid Pocket' }, linkShown: true, slots: [{ n: 1, time: Date.now() }, { n: 2, time: 0 }, { n: 3, time: 0 }, { n: 4, time: 0 }] }); },
  font: function () { return '%s'; }, thumb: function () { return ''; }, set: function (k, v) { SETS.push(k + '=' + v); S[k] = v === 'true' ? true : v === 'false' ? false : v; },
  binds: function () { return JSON.stringify([{ name: 'UP', keys: ['DPAD UP'] }, { name: 'A', keys: ['B'] }]); }, rebind: function () {}, cancelRebind: function () {},
  resume: function () { SETS.push('resume'); }, start: function () {}, save: function () { return true; }, load: function () { return true; }, undoLoad: function () { SETS.push('undo'); return true; },
  dev: function () { return ''; }, quit: function () {}, reset: function () {}, showLink: function () {} };""" % (json.dumps(s), 'true' if linux else 'false', 'true' if undo else 'false',
    base64.b64encode(rom[0x1B4D0:0x1B4D0 + 0x400]).decode())

PAGES = ['DISPLAY', 'SCREENS', '3D VIEW', 'CONTROLS', 'SOUND', 'GAMEPLAY', 'SYSTEM']
def menu_checks(b):
    for name, w, h, dpr in (('Retroid top', 832, 468, 2.3), ('Retroid bottom', 640, 480, 2), ('phone portrait', 412, 915, 2.6)):
        pg = b.new_page(viewport={'width': w, 'height': h}, device_scale_factor=dpr); err = []; pg.on('pageerror', lambda e: err.append(str(e)))
        pg.add_init_script(host({}, undo=True)); pg.goto('file://' + ROOT + '/app/assets/menu/index.html'); pg.wait_for_timeout(300); pg.evaluate(HOOK)
        H = pg.evaluate('document.getElementById("c").height'); sc = h / H
        def words(keys=()):
            for k in keys: pg.evaluate("pad('%s')" % k)
            pg.evaluate('window.__t = []; window.refresh()'); return pg.evaluate('window.__t')
        def selected(t):
            sel = sorted([x for x in t if x[0] == '>' and x[3] == 'text'], key=lambda x: x[1])[:1]     # the cursor: the leftmost '>' (a value's '>' sits on the right)
            if not sel: return None
            return next((x[0] for x in t if abs(x[2] - sel[0][2]) < 1 and x[0] != '>' and x[3] in ('text', 'textC')), None)
        def choose(label):                                    # down until the cursor is on it, then OK
            for i in range(20):
                t = words()
                if selected(t) == label: words(['ok']); return True
                words(['down'])
            return False
        t = words(); ws = [x[0] for x in t]
        check('%s: pause has UNDO LOAD after a load' % name, 'UNDO LOAD' in ws, ws)
        check('%s: button prompts on the pause menu' % name, 'A:OK  B:BACK' in ws, [x for x in ws if ':' in x])
        nohelp = []; allwords = set(ws)
        for page in PAGES:
            pg.evaluate("window.show('pause')"); words(['down'] * 3 + ['ok'] + ['down'] * PAGES.index(page) + ['ok'])   # pause: RESUME, SAVE STATES, UNDO LOAD, SETTINGS
            for i in range(16):                               # every row: its help line, then the next
                t = words() if i == 0 else words(['down']); ws = [x[0] for x in t]; allwords |= set(ws)
                low = [x[0] for x in t if x[2] > H - 40 and x[3] == 'textC' and not x[0].startswith(('A:OK', 'B:OK')) and not x[0].startswith('V0')]
                label = selected(t)
                if label and label != 'BACK' and not low: nohelp.append((page, label, [(x[0], x[2], x[3]) for x in t if x[2] > H - 60][:6]))
            pg.evaluate("window.show('pause')")
        check('%s: every row has a help line' % name, not nohelp, nohelp)
        check('%s: one name for borders' % name, not ({'16:9 BORDERS', '3D BORDERS'} & allwords), sorted(allwords & {'16:9 BORDERS', '3D BORDERS'}))
        check('%s: readable palette name' % name, any('FBX COMPOSITE' in x for x in allwords), sorted(x for x in allwords if 'FBX' in x or 'COMPOSITE' in x))
        check('%s: OK/BACK swap row' % name, 'SWAP OK/BACK' in allwords)
        check('%s: device line under SYSTEM' % name, any('1920' in x for x in allwords))
        check('%s: arrows on a value that steps' % name, any(x.startswith('< ') and x.endswith(' >') for x in allwords), [x for x in allwords if '<' in x])
        # touch: no prompts, rows 48 CSS px apart
        pg.evaluate("window.show('pause')"); words(['down'] * 3 + ['ok', 'down', 'down', 'ok'])
        pg.mouse.click(5, 5); pg.wait_for_timeout(100)   # a tap in an empty corner (a mouse here; the page sees pointerType)
        pg.evaluate("""(function(){ var c = document.getElementById('c'); c.dispatchEvent(new PointerEvent('pointerdown', { pointerType: 'touch', clientX: 2, clientY: 2, bubbles: true })); })()""")
        t = words(); lx = min(x[1] for x in t if x[0] == '>' and x[3] == 'text') + 8; ys = sorted({x[2] for x in t if x[3] == 'text' and x[1] == lx})     # the labels' column
        gaps = [b2 - a2 for a2, b2 in zip(ys, ys[1:])]
        check('%s: touched, rows 48 CSS px apart or more' % name, gaps and min(gaps) * sc >= 47.5, [round(g * sc, 1) for g in gaps])
        check('%s: touched, no button prompts' % name, not any('OK' in x[0] and ':' in x[0] for x in t), [x[0] for x in t if ':' in x[0]])
        check('%s: no page errors' % name, not err, err[:2]); pg.close()
    # swapped buttons, and Linux (no prompts there: its buttons differ)
    pg = b.new_page(viewport={'width': 640, 'height': 480}); pg.add_init_script(host({'swapOk': True})); pg.goto('file://' + ROOT + '/app/assets/menu/index.html'); pg.wait_for_timeout(300); pg.evaluate(HOOK)
    pg.evaluate('window.__t = []; window.refresh()'); ws = [x[0] for x in pg.evaluate('window.__t')]; check('swapped: B:OK  A:BACK', 'B:OK  A:BACK' in ws, [x for x in ws if ':' in x]); pg.close()
    pg = b.new_page(viewport={'width': 640, 'height': 480}); pg.add_init_script(host({}, linux=True)); pg.goto('file://' + ROOT + '/app/assets/menu/index.html'); pg.wait_for_timeout(300); pg.evaluate(HOOK)
    pg.evaluate('window.__t = []; window.refresh()'); ws = [x[0] for x in pg.evaluate('window.__t')]; check('Linux: no prompts, no swap row', not any(':OK' in x for x in ws), ws); pg.close()

NATIVE = """
window.__r = {}; window.Native = { dual: function () { return true; }, version: function () { return 'test'; }, running: function () { return true; },
  mem: function (s) { return s.split(',').map(function (p) { var a = parseInt(p.split(':')[0], 16), n = +p.split(':')[1], o = '';
    for (var i = 0; i < n; i++) o += ('0' + ((window.__r[a + i] || 0) & 255).toString(16)).slice(-2); return o; }).join(''); },
  pal: function () { return ''; }, chr: function () { return ''; }, rom: function (o, l) { return btoa(atob('%s').substr(o, l)); }, overlay: function () { return false; },
  slots: function () { return '[{"n":1,"time":1},{"n":2,"time":0},{"n":3,"time":0},{"n":4,"time":0}]'; }, settings3d: function () { return '{"dev3d":true}'; }, set3d: function () {},
  saveSlot: function () { return true; }, loadSlot: function () { return true; }, thumb: function () { return ''; }, close: function () {}, menu: function () {} };
""" % base64.b64encode(rom).decode()
def link_checks(b):
    for name, w, h in (('Retroid bottom', 640, 480), ('phone portrait', 412, 915), ('phone landscape', 915, 412)):
        pg = b.new_page(viewport={'width': w, 'height': h}); err = []; pg.on('pageerror', lambda e: err.append(str(e)))
        pg.add_init_script(NATIVE); pg.goto('file://' + ROOT + '/app/assets/link/index.html'); pg.wait_for_timeout(500); pg.evaluate(HOOK)
        H = pg.evaluate('document.getElementById("c").height'); sc = h / H
        def poll(mode, extra=None):
            r = {0x1D: mode[0], 0x1E: mode[1], 0x1F: mode[2] if len(mode) > 2 else 0, 0x74: 0x10, 0x6877: 6, 0x106: 0x99, 0x107: 0x69, 0x10B: 0xFF, 0x50: 3, 0x4F: 14}
            r.update(extra or {}); pg.evaluate('window.__r = %s' % json.dumps({str(k): v for k, v in r.items()})); pg.wait_for_timeout(250)
            pg.evaluate('window.__t = []'); pg.wait_for_timeout(250); return pg.evaluate('window.__t')
        ws = [x[0] for x in poll((1, 4, 0x19))]; check('%s: game over says GAME OVER' % name, 'GAME OVER' in ws or 'PRESS START TO CONTINUE' in ws, ws)
        ws = [x[0] for x in poll((1, 0, 0x18))]; check('%s: password entry says PASSWORD' % name, 'TYPE IT IN ON THE GAME' in ws, ws)
        ws = [x[0] for x in poll((1, 0, 0x16))]; check('%s: the title still says TITLE SCREEN' % name, 'PRESS START' in ws, ws)
        t = poll((0, 3)); tabs = [x for x in t if x[0] == 'OPTIONS']
        check('%s: in a game, the tabs' % name, bool(tabs), [x[0] for x in t][:20])
        if tabs:
            cv = pg.evaluate("(function(){var c=document.getElementById('c'),r=c.getBoundingClientRect();return [r.left,r.top,r.width,r.height,c.width,c.height]})()")
            top = H - (pg.evaluate("(function(){return 0})()") or 0)
            tab_h = (H - tabs[0][2]) * 2 - 7                     # the name sits centred in the bar
            check('%s: tab bar 48 CSS px tall or more' % name, tab_h * sc >= 47, round(tab_h * sc, 1))
            pg.mouse.click(cv[0] + tabs[0][1] * cv[2] / cv[4], cv[1] + (tabs[0][2] + 3) * cv[3] / cv[5]); pg.wait_for_timeout(300)
            t = poll((0, 3)); rows = sorted({x[2] for x in t if x[0] in ('ALL ROOMS', 'GUIDE', 'MAP ZOOM', 'ITEMS', 'CLEAR MAP', '3D', 'CAMERA')})
            gaps = [b2 - a2 for a2, b2 in zip(rows, rows[1:])]
            check('%s: option rows 48 CSS px apart or more' % name, gaps and min(gaps) * sc >= 47.5, [round(g * sc, 1) for g in gaps])
        check('%s: no page errors' % name, not err, err[:2]); pg.close()

with sync_playwright() as p:
    b = p.chromium.launch(); menu_checks(b); link_checks(b); b.close()
print('all passed' if not failed else '%d failed' % len(failed)); sys.exit(1 if failed else 0)
