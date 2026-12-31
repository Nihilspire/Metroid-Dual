"""Link page checks for what 0.46 fixed: python3 tests/linkfaults.py ROM.nes [folder of the page, default app/assets/link]
The RAM values are the ones the game really goes through (traced frame by frame in the core). Reads the words the page draws, not
pixels. Needs Playwright. Exit code 1 if anything fails; 0.45's page fails every section."""
import base64, json, os, sys
from playwright.sync_api import sync_playwright
SEEN = "try { localStorage.setItem('md.tour', '1'); localStorage.setItem('md.menuTour', '1'); } catch (e) {}"   # 0.56: both app tours seen (Dual Playbook 14)
rom = open(sys.argv[1], 'rb').read(); HERE = os.path.dirname(os.path.abspath(__file__))
PAGE = os.path.abspath(sys.argv[2]) if len(sys.argv) > 2 else os.path.join(os.path.dirname(HERE), 'app', 'assets', 'link')
NATIVE = """
window.__r = {}; window.Native = { dual: function () { return true; }, version: function () { return 'test'; }, running: function () { return true; },
  mem: function (s) { return s.split(',').map(function (p) { var a = parseInt(p.split(':')[0], 16), n = +p.split(':')[1], o = '';
    for (var i = 0; i < n; i++) o += ('0' + ((window.__r[a + i] || 0) & 255).toString(16)).slice(-2); return o; }).join(''); },
  pal: function () { return ''; }, chr: function () { return ''; }, rom: function (o, l) { return btoa(atob('%s').substr(o, l)); }, overlay: function () { return false; },
  slots: function () { return '[]'; }, settings3d: function () { return '{}'; }, close: function () {}, menu: function () {} };
""" % base64.b64encode(rom).decode()
HOOK = """() => { var t = NesGfx.text; window.__t = []; NesGfx.text = function (c, s, x, y, col, k) { window.__t.push([String(s), x, y, k || 1]); return t(c, s, x, y, col, k); }; }"""
failed = []
def check(name, ok, got=''):
    print(('ok    ' if ok else 'FAIL  ') + name + ('' if ok else '   ' + str(got)))
    if not ok: failed.append(name)


class Page:
    def __init__(self, b, w=640, h=480):
        self.pg = b.new_page(viewport={'width': w, 'height': h}); self.err = []; self.pg.on('pageerror', lambda e: self.err.append(str(e)))
        self.pg.add_init_script(SEEN); self.pg.add_init_script(NATIVE); self.pg.clock.install(time='2026-11-23T12:00:00'); self.pg.goto('file://' + PAGE + '/index.html')
        self.pg.clock.pause_at('2026-11-23T12:00:05'); self.pg.evaluate(HOOK)
    def poll(self, **r):
        """one poll of the page with this RAM: the words it draws, as [text, x, y, scale]"""
        mem = {}
        def put(a, *v):
            for i, x in enumerate(v): mem[a + i] = x
        put(0x1D, *r.get('mode', (0, 3))); put(0x2D, r.get('frame', 5)); put(0x4F, *r.get('map', (0x0E, 0x03))); put(0x74, r.get('area', 0x10))
        put(0x106, *r.get('health', (0x90, 0x69))); put(0x10A, *r.get('escape', (0xFF, 0xFF)))
        put(0x6877, 6, r.get('gear', 0xBF), 100, r.get('maxmis', 105), r.get('kraid', 0), r.get('ridley', 0), *r.get('age', (20, 6, 0)))
        fill = r.get('fill')
        self.pg.evaluate('([m, fill]) => { window.__r = {}; if (fill != null) for (var i = 0; i < 0x10000; i++) window.__r[i] = fill; else window.__r = m; }', [{str(k): v for k, v in mem.items()}, fill])
        if fill is not None: self.pg.evaluate('(m) => { for (var k in m) window.__r[k] = m[k]; }', {str(0x1D): r['mode'][0], str(0x1E): r['mode'][1]})
        self.pg.evaluate('() => { window.__t = []; }'); self.pg.clock.run_for(66); return self.pg.evaluate('() => window.__t')
    def words(self, **r): return [t[0] for t in self.poll(**r)]
    def time(self, **r):
        t = self.poll(**r); y = [q[2] for q in t if q[0] == 'TIME']
        v = [q[0] for q in t if y and q[2] == y[0] and ':' in q[0]]
        h, m, s = v[0].split(':'); return int(h) * 3600 + int(m) * 60 + int(s)


with sync_playwright() as p:
    b = p.chromium.launch()
    print('page:', PAGE)
    # --- 1. a hint is never cut off, and nothing under the map overlaps, for every goal, at four shapes
    ESCAPE = dict(escape=(0x90, 0x99), area=0x13, map=(0x0B, 0x02), kraid=0x81, ridley=0x82)
    HINTS = ['LEFT OF THE START', 'OPEN RED DOORS', 'BEHIND A RED DOOR', 'NEEDED FOR TOURIAN', 'BOMB THE FLOOR', 'IN NORFAIR', "KRAID'S LAIR", "RIDLEY'S LAIR", 'STATUES RAISE THE BRIDGE',
             'BREAK THE ZEBETITES', 'GET OUT BEFORE TIME RUNS OUT'] + ['ELEVATOR TO ' + a for a in ('BRINSTAR', 'NORFAIR', 'KRAID', 'TOURIAN', 'RIDLEY')]
    GOALS = [dict(gear=0, maxmis=0), dict(gear=0x10, maxmis=0), dict(gear=0x10), dict(gear=0x14), dict(gear=0x15), dict(gear=0x95), dict(gear=0xB5), dict(gear=0xB7), dict(gear=0xBF),
             dict(kraid=0x81), dict(kraid=0x81, ridley=0x82), dict(kraid=0x81, ridley=0x82, area=0x13)]
    for name, w, h in (('4:3', 640, 480), ('3:2', 720, 480), ('16:9', 854, 480), ('portrait', 480, 640)):
        pg = Page(b, w, h); pg.poll(mode=(0, 3)); cut = []; over = []; seen = set()
        for g in GOALS + [ESCAPE]:
            for mx, my in ((0x19, 0x19), (0x03, 0x0E), (0x1E, 0x02), (0x01, 0x1D), (0x0B, 0x0F), (0x02, 0x0B)):
                for area in (0x10, 0x11, 0x12, 0x13, 0x14) if 'area' not in g else (g['area'],):
                    t = pg.poll(**dict(g, area=area, map=(my, mx) if 'escape' not in g else g['map']))
                    ny = [q[2] for q in t if q[0] == 'NEXT']
                    if not ny: continue
                    foot = [q for q in t if ny[0] <= q[2] < ny[0] + 34]; x0 = [q[1] for q in t if q[0] == 'NEXT'][0]; name_ = [q[0] for q in foot if q[2] == ny[0] and q[1] == x0 + 36][0]; seen.add(name_)
                    body = ' '.join(q[0] for q in sorted(foot, key=lambda q: q[2]) if q[1] == x0 and q[0] != 'NEXT' and not q[0].startswith('ROOMS'))
                    if body and body not in HINTS: cut.append(body)
                    for i, q in enumerate(foot):
                        for z in foot[i + 1:]:
                            if abs(q[2] - z[2]) < 8 and q[1] < z[1] + 8 * len(z[0]) and z[1] < q[1] + 8 * len(q[0]): over.append((q[0], z[0]))
        check('1 %s: no hint cut off (%d goals seen)' % (name, len(seen)), not cut, sorted(set(cut))[:4]); check('1 %s: no words on top of each other' % name, not over, sorted(set(over))[:4])
        check('1 %s: no page errors' % name, not pg.err, pg.err[:2]); pg.pg.close()
    # --- 2. the clock never goes back while playing
    pg = Page(b); last = -1; back = []
    def run(age, frames, mode=(0, 3)):
        global last
        for f in frames:
            s = pg.time(age=age, frame=f, mode=mode)
            if s < last: back.append((age, f, last, s))
            last = max(last, s)
    run((20, 6, 0), (180, 220, 250, 255, 0)); run((21, 6, 0), (1, 5, 120, 240, 255, 0)); run((22, 6, 0), (1, 60))
    check('2 TIME does not go back when FrameCount wraps before the age ticks', not back, back[:3]); back.clear()
    run((22, 6, 0), (240,)); run((22, 6, 0), (250, 40, 90), (0, 5)); run((22, 6, 0), (95, 130)); check('2 TIME does not go back after a pause', not back, back[:3])
    held = pg.time(age=(22, 6, 0), frame=200, mode=(0, 5)); check('2 TIME holds still while paused', pg.time(age=(22, 6, 0), frame=250, mode=(0, 5)) == held); back.clear()
    run((22, 6, 0), (235, 0)); run((23, 6, 0), (1, 100)); check('2 TIME goes on after it', not back and last > held, (held, last, back[:2]))
    s = pg.time(age=(3, 2, 0), frame=9); check('2 loading an earlier state takes TIME back', s < last - 1000, (last, s))
    # --- 3. a new game: RAM is all FF for a frame, then all 0, before Samus's entrance (routine 8)
    t = pg.words(mode=(1, 0)); check('3 the title shows the quiet page', 'PRESS START' in t, t)
    bad = []
    for r in (dict(mode=(0, 0), fill=0xFF), dict(mode=(0, 0), fill=0), dict(mode=(0, 1), fill=0), dict(mode=(0, 2), fill=0)):
        t = pg.words(**r)
        if 'PRESS START' not in t or any('ESCAPE' in x for x in t): bad.append((r, t))
    check('3 no ESCAPE, no empty status while RAM is cleared', not bad, bad[:1])
    new = dict(mode=(0, 8), gear=0, maxmis=0, health=(0x00, 0x03), area=0, age=(0, 0, 0), frame=60)
    t = pg.words(**new); check('3 the status is up at the entrance', 'NEXT' in t and ('MORPH BALL' in t or 'TAP TO SHOW' in t) and not any('ESCAPE' in x for x in t), t)   # 0.57: the step waits for a tap
    check("3 and shows the new game's TIME, not the last one's", pg.time(**new) <= 1, pg.time(**new))
    # --- 4. the map keeps its close-up through a jingle (routine 9), dying and the entrance
    for name, r in (('an item jingle or dying', dict(mode=(0, 9))), ('game over', dict(mode=(0, 4))), ("the ending's first frame", dict(mode=(0, 7))), ('the entrance', dict(mode=(0, 8)))):
        pg.poll(mode=(0, 3)); t = pg.words(**r); check('4 close-up kept: ' + name, 'TAP: WHOLE MAP' in t and '03,0E' in t, t)
    t = pg.words(mode=(0, 5)); check('4 paused still says so and keeps the close-up', 'TAP: WHOLE MAP' in t, t)
    t = pg.words(mode=(0, 3), escape=(0x90, 0x99), area=0x10); check("4 the playtest menu's escape shows in any area", 'ESCAPE' in t, t)
    t = pg.words(mode=(1, 4)); check('4 back at the title: quiet', 'PRESS START' in t, t)
    check('no page errors', not pg.err, pg.err[:2]); b.close()
print('FAILED: %d' % len(failed) if failed else 'all passed'); sys.exit(1 if failed else 0)
