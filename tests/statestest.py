"""Save state page checks (DUAL PLAYBOOK 12-save-states.md, "Test it"): python3 tests/statestest.py ROM.nes [tree]
The pause menu's and launcher's SAVE STATES page and the Link page's, at every screen shape: the four cards and BACK fit, the eight
buttons are reached by d-pad; arming (a second tap acts, a tap elsewhere moves the arm, BACK and 3 s clear it), SAVE on an empty slot at
once, LOAD dim on an empty slot and SAVE dim on the launcher; the words (dates, EMPTY, the line under the cards, SAVED TO / LOADED / FAILED).
Reads the words the pages draw (NesGfx.text) and the page's test hook. Needs Playwright. Exit code 1 on a failure."""
import base64, json, os, sys, time
from playwright.sync_api import sync_playwright
SEEN = "try { localStorage.setItem('md.tour', '1'); localStorage.setItem('md.menuTour', '1'); } catch (e) {}"   # 0.56: both app tours seen (Dual Playbook 14)
rom = open(sys.argv[1], 'rb').read(); ROOT = os.path.abspath(sys.argv[2]) if len(sys.argv) > 2 else os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
failed = []
def check(name, ok, got=''):
    print(('ok    ' if ok else 'FAIL  ') + name + ('' if ok else '   ' + str(got)[:300]))
    if not ok: failed.append(name)
HOOK = """() => { window.__t = []; ['text', 'textC', 'textR'].forEach(function (f) { var o = NesGfx[f]; NesGfx[f] = function (c, s, x, y, col, k) {
  window.__t.push([String(s), x, y, f]); return o.apply(NesGfx, arguments); }; }); }"""
NOW = int(time.time() * 1000)
SLOTS = [{'n': 1, 'time': NOW - 60000}, {'n': 2, 'time': NOW - 86400000}, {'n': 3, 'time': NOW - 20 * 86400000}, {'n': 4, 'time': 0}]
# slot 3's month as the page writes it (0.59: was 'NOV ', true only when the test ran in December's first weeks)
MON3 = 'JAN FEB MAR APR MAY JUN JUL AUG SEP OCT NOV DEC'.split()[time.localtime((NOW - 20 * 86400000) / 1000).tm_mon - 1] + ' '
def host(mode, fail=False, undo=False):
    return """window.SETS = []; var S = {swapOk: false};
window.Host = { info: function () { return JSON.stringify({ version: 'test', mode: '%s', rom: { present: true, ok: true }, auto: true, settings: S, screens: {}, linkShown: true, undo: %s, slots: %s }); }, undoLoad: function () { SETS.push('undo'); return true; },
  font: function () { return '%s'; }, thumb: function () { return ''; }, set: function () {}, binds: function () { return '[]'; },
  resume: function () { SETS.push('resume'); }, start: function () {}, save: function (n) { SETS.push('save' + n); return %s; }, load: function (n) { SETS.push('load' + n); return %s; } };""" % (
        mode, json.dumps(undo), json.dumps(SLOTS), base64.b64encode(rom[0x1B4D0:0x1B4D0 + 0x400]).decode(), 'false' if fail else 'true', 'false' if fail else 'true')

def menu(b):
    for name, w, h, grid in (('16:9', 832, 468, '2x2'), ('4:3', 640, 480, '2x2'), ('phone portrait', 412, 915, '1x4'), ('very wide', 1600, 400, '4x1')):
        pg = b.new_page(viewport={'width': w, 'height': h}); err = []; pg.on('pageerror', lambda e: err.append(str(e)))
        pg.add_init_script(SEEN); pg.add_init_script(host('pause')); pg.goto('file://' + ROOT + '/app/assets/menu/index.html'); pg.wait_for_timeout(300); pg.evaluate(HOOK)
        W, H = pg.evaluate('[document.getElementById("c").width, document.getElementById("c").height]')
        def press(*keys):
            for k in keys: pg.evaluate("pad('%s')" % k)
            pg.evaluate('window.__t = []; window.refresh()'); return pg.evaluate('window.__t'), pg.evaluate('window.statesTest()')
        t, st = press('down', 'ok')                                    # pause: RESUME, SAVE STATES
        ws = [x[0] for x in t]
        check('%s: one SAVE STATES page' % name, 'SAVE STATES' in ws and st['grid'] == grid, (st, ws[:12]))
        btn = [x for x in t if x[0] in ('SAVE', 'LOAD') and x[3] == 'textC']
        on = [x for x in t if x[3] == 'textC' and x[0] in ('SAVE', 'LOAD', 'SURE?', 'BACK')]
        check('%s: 8 buttons and BACK on screen' % name, len(btn) == 8 and 'BACK' in ws and all(0 <= x[1] < W and 0 <= x[2] < H - 8 for x in on), (len(btn), [x for x in on if not (0 <= x[1] < W and 0 <= x[2] < H - 8)][:3]))
        check('%s: dates and EMPTY' % name, any(x.startswith('TODAY') for x in ws) and any(x.startswith('YESTERDAY') for x in ws) and any(x.startswith(MON3) for x in ws) and 'EMPTY' in ws, [x for x in ws if ':' in x or 'EMPTY' in x])
        seen = set()
        for k in ['right'] * 8 + ['down'] * 4 + ['left'] * 8 + ['up', 'right'] * 4 + ['up'] * 3 + ['down', 'left'] * 4:
            seen.add(press(k)[1]['sf'])
        check('%s: the d-pad reaches every button and BACK' % name, seen | {0} >= set(range(9)), sorted(seen))
        pg.evaluate("window.show('pause')"); press('down', 'ok')       # the page again, focus on SAVE of slot 1
        t, st = press('ok'); ws = [x[0] for x in t]
        check('%s: SAVE on a used slot arms it (SURE?, the line)' % name, st['arm'] == 'save1' and 'SURE?' in ws and any('PRESS AGAIN TO SAVE OVER SLOT 1' in ' '.join(ws) for _ in [0]), (st, ws[-8:]))
        t, st = press('ok')
        check('%s: the second tap saves, the page stays: SAVED TO SLOT 1' % name, 'save1' in pg.evaluate('SETS') and st['msg'] == 'SAVED TO SLOT 1' and st['arm'] == '', (pg.evaluate('SETS'), st))
        t, st = press('right', 'ok'); check('%s: LOAD arms too' % name, st['arm'] == 'load1', st)
        t, st = press('right', 'ok') if grid != '1x4' else press('down', 'ok'); check('%s: a tap on another button moves the arm' % name, st['arm'] in ('save2', 'load2'), st)
        t, st = press('back'); check('%s: BACK clears the arm, the page stays' % name, st['arm'] == '' and 'SAVE STATES' in [x[0] for x in t], st)
        press('ok'); t, st = press('ok') if pg.evaluate('window.statesTest()')['arm'] == '' else (None, None); pg.wait_for_timeout(3300); st = pg.evaluate('window.statesTest()'); check('%s: 3 s clear the arm' % name, st['arm'] == '', st)
        pg.evaluate("window.show('pause')"); press('down', 'ok')
        for k in ('down', 'right', 'right') if grid == '2x2' else ('down', 'down', 'down') if grid == '1x4' else ('right',) * 6: press(k)
        st = pg.evaluate('window.statesTest()'); sf = st['sf']
        n0 = len(pg.evaluate('SETS')); t, st = press('ok')
        check('%s: SAVE on the empty slot saves at once' % name, sf == 6 and pg.evaluate('SETS')[n0:] == ['save4'] and st['arm'] == '', (sf, pg.evaluate('SETS')[n0:], st))
        t, st = press('right', 'ok'); check('%s: LOAD on the empty slot is dim' % name, st['arm'] == '' and pg.evaluate('SETS')[-1:] == ['save4'], st)
        pg.evaluate("window.show('pause')"); press('down', 'ok', 'right', 'ok'); t, st = press('ok')
        check('%s: the second LOAD tap loads' % name, pg.evaluate('SETS')[-1] == 'load1', pg.evaluate('SETS'))
        check('%s: no page errors' % name, not err, err[:2]); pg.close()
    # UNDO LOAD (0.58: here, beside BACK; a row of the pause menu until then)
    for name, w, h in (('16:9', 832, 468), ('phone portrait', 412, 915), ('very wide', 1600, 400)):
        pg = b.new_page(viewport={'width': w, 'height': h}); pg.add_init_script(SEEN); pg.add_init_script(host('pause', undo=True)); pg.goto('file://' + ROOT + '/app/assets/menu/index.html'); pg.wait_for_timeout(300); pg.evaluate(HOOK)
        for k in ('down', 'ok'): pg.evaluate("pad('%s')" % k)
        pg.evaluate('window.__t = []; window.refresh()'); t = pg.evaluate('window.__t'); u = [x for x in t if x[0] == 'UNDO LOAD']; bk = [x for x in t if x[0] == 'BACK']
        check('%s: UNDO LOAD beside BACK after a load' % name, u and bk and u[0][2] == bk[0][2] and u[0][1] < bk[0][1], (u, bk))
        n = 0
        while pg.evaluate('window.statesTest()')['sf'] != 8 and n < 9: pg.evaluate("pad('down')"); n += 1
        pg.evaluate("pad('left')"); sf = pg.evaluate('window.statesTest()')['sf']; pg.evaluate("pad('right')"); sf2 = pg.evaluate('window.statesTest()')['sf']; pg.evaluate("pad('left')"); pg.evaluate("pad('ok')")
        check('%s: LEFT from BACK picks it, RIGHT goes back, OK undoes' % name, sf == 9 and sf2 == 8 and pg.evaluate('SETS') == ['undo'], (sf, sf2, pg.evaluate('SETS'))); pg.close()
    # the launcher: SAVE dim, focus on LOAD; failures
    pg = b.new_page(viewport={'width': 640, 'height': 480}); pg.add_init_script(SEEN); pg.add_init_script(host('launcher', fail=True)); pg.goto('file://' + ROOT + '/app/assets/menu/index.html'); pg.wait_for_timeout(300)
    for k in ('down', 'down', 'ok'): pg.evaluate("pad('%s')" % k)     # CONTINUE, START GAME, SAVE STATES
    st = pg.evaluate('window.statesTest()'); check('launcher: SAVE STATES opens the page on LOAD', st['sf'] == 1, st)
    pg.evaluate("pad('left')"); pg.evaluate("pad('ok')"); st = pg.evaluate('window.statesTest()'); check('launcher: SAVE is dim', st['arm'] == '' and pg.evaluate('SETS') == [], (st, pg.evaluate('SETS')))
    pg.evaluate("pad('right')"); pg.evaluate("pad('ok')"); pg.evaluate("pad('ok')"); st = pg.evaluate('window.statesTest()')
    check('launcher: a failed load says LOAD FAILED', st['msg'] == 'LOAD FAILED', st); pg.close()

NATIVE = """
window.__r = {0x1D: 0, 0x1E: 3, 0x74: 0x10, 0x6877: 6, 0x106: 0x99, 0x107: 0x69, 0x10B: 0xFF, 0x50: 3, 0x4F: 14}; window.SETS = [];
window.Native = { dual: function () { return true; }, version: function () { return 'test'; }, running: function () { return true; },
  mem: function (s) { return s.split(',').map(function (p) { var a = parseInt(p.split(':')[0], 16), n = +p.split(':')[1], o = '';
    for (var i = 0; i < n; i++) o += ('0' + ((window.__r[a + i] || 0) & 255).toString(16)).slice(-2); return o; }).join(''); },
  pal: function () { return ''; }, chr: function () { return ''; }, rom: function (o, l) { return btoa(atob('%s').substr(o, l)); }, overlay: function () { return false; },
  slots: function () { return '%s'; }, settings3d: function () { return '{"dev3d":true}'; }, set3d: function () {},
  saveSlot: function (n) { SETS.push('save' + n); return true; }, loadSlot: function (n) { SETS.push('load' + n); return true; }, thumb: function () { return ''; }, close: function () {}, menu: function () {} };
""" % (base64.b64encode(rom).decode(), json.dumps(SLOTS))
def link(b):
    for name, w, h in (('Retroid bottom', 640, 480), ('small layout', 400, 375), ('phone portrait', 412, 915), ('phone landscape', 915, 412)):
        pg = b.new_page(viewport={'width': w, 'height': h}); err = []; pg.on('pageerror', lambda e: err.append(str(e)))
        pg.add_init_script(SEEN); pg.add_init_script(NATIVE); pg.goto('file://' + ROOT + '/app/assets/link/index.html'); pg.wait_for_timeout(600); pg.evaluate(HOOK)
        W, H = pg.evaluate('[document.getElementById("c").width, document.getElementById("c").height]')
        def words():                                   # one frame's words (the page redraws every 66 ms)
            pg.evaluate('window.__t = []'); pg.wait_for_timeout(150); t = pg.evaluate('window.__t'); out = []
            for x in t:
                if x not in out: out.append(x)
            return out
        def tap(label, nth=0):
            t = words(); t = [x for x in t if x[0] == label and x[3] == 'textC'] or [x for x in t if x[0] == label]      # a button's centred word, else a row's
            if len(t) <= nth: return False
            x = t[nth]; pg.mouse.click((x[1] + (len(label) * 4 if x[3] != 'textC' else 0)) * w / W, (x[2] + 3) * h / H); pg.wait_for_timeout(200); return True
        tap('OPTIONS'); ok = tap('SAVE STATES', 0) if len([x for x in words() if x[0] == 'SAVE STATES']) else False
        t = words(); ws = [x[0] for x in t]; btn = [x for x in t if x[0] in ('SAVE', 'LOAD') and x[3] == 'textC']
        check('%s: Link SAVE STATES page' % name, ok and 'BACK' in ws, ws[:10])
        check('%s: Link 8 buttons fit, no scrolling' % name, len(btn) == 8 and all(0 <= x[2] < H - 10 for x in btn), (len(btn), [x[2] for x in btn]))
        check('%s: Link dates and EMPTY' % name, any(x.startswith('TODAY') for x in ws) and any(x.startswith('YESTERDAY') for x in ws) and 'EMPTY' in ws, [x for x in ws if ':' in x])
        tap('SAVE', 0); ws = [x[0] for x in words()]
        check('%s: Link SAVE on a used slot arms it' % name, 'SURE?' in ws and any('TAP AGAIN' in x for x in ws), ws[-6:])
        tap('SURE?'); ws = [x[0] for x in words()]
        check('%s: Link second tap saves: SAVED TO SLOT 1' % name, pg.evaluate('SETS')[-1:] == ['save1'] and 'SAVED TO SLOT 1' in ws, (pg.evaluate('SETS'), ws[-4:]))
        tap('LOAD', 0); tap('SAVE', 1); ws = [x[0] for x in words()]
        check('%s: Link one armed button at a time' % name, [x[0] for x in words() if x[3] == 'textC'].count('SURE?') == 1 and pg.evaluate('SETS')[-1:] == ['save1'], (ws.count('SURE?'), pg.evaluate('SETS')))
        pg.wait_for_timeout(3200); ws = [x[0] for x in words()]; check('%s: Link 3 s clear the arm' % name, 'SURE?' not in ws)
        n0 = len(pg.evaluate('SETS')); tap('SAVE', 3); check('%s: Link SAVE on the empty slot saves at once' % name, pg.evaluate('SETS')[n0:] == ['save4'], pg.evaluate('SETS')[n0:])
        tap('LOAD', 3); check('%s: Link LOAD on the empty slot is dim' % name, 'SURE?' not in [x[0] for x in words()])
        tap('LOAD', 0); tap('SURE?'); ws = [x[0] for x in words()]; check('%s: Link second LOAD tap: LOADED SLOT 1' % name, pg.evaluate('SETS')[-1] == 'load1' and 'LOADED SLOT 1' in ws, ws[-4:])
        tap('BACK'); ws = [x[0] for x in words()]; check('%s: Link BACK returns to OPTIONS' % name, 'ALL ROOMS' in ws or 'SAVE STATES' in ws, ws[:8])
        check('%s: Link no page errors' % name, not err, err[:2]); pg.close()

with sync_playwright() as p:
    b = p.chromium.launch(); menu(b); link(b); b.close()
print('all passed' if not failed else '%d failed' % len(failed)); sys.exit(1 if failed else 0)