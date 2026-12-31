"""pagekit.py (0.56): what tests/paneltest.py, tourtest.py and endtest.py share. A fake app bridge for each page (the Link page's
window.Native, the menu's window.Host), RAM fed to the Link page as the game has it, and the words each page draws (NesGfx.text, which
textC and textR go through, so x is the left edge). Reads words and the pages' own test hooks, not pixels. Needs Playwright."""
import base64, json, os

HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.dirname(HERE)
failed = []
def check(name, ok, got=''):
    print(('ok    ' if ok else 'FAIL  ') + name + ('' if ok else '   ' + str(got)[:400]))
    if not ok: failed.append(name)
def done():
    print('FAILED: %d' % len(failed) if failed else 'all passed'); return 1 if failed else 0

HOOK = """() => { if (window.__hooked) return; window.__hooked = true; window.__t = []; var t = NesGfx.text;
  NesGfx.text = function (c, s, x, y, col, k) { window.__t.push([String(s), x, y, k || 1]); return t.apply(NesGfx, arguments); }; }"""

# ------------------------------------------------------------------ the Link page
def native(rom, panel=False, ra=False, store=None, overlay=False):
    """window.Native as MainActivity.LinkBridge gives it; window.__f holds the switches a test flips, window.__calls what the page asked"""
    st = json.dumps(store or {})
    return """
window.__r = {}; window.__calls = []; window.__f = { panel: %s, paused: false, visible: true, dev: false, overlay: %s };
if (!localStorage.getItem('__kit')) { localStorage.clear(); localStorage.setItem('__kit', '1'); var S = %s; for (var k in S) localStorage.setItem(k, S[k]); }
window.Native = { dual: function () { return true; }, version: function () { return '0.58'; }, running: function () { return true; },
  mem: function (s) { return s.split(',').map(function (p) { var a = parseInt(p.split(':')[0], 16), n = +p.split(':')[1], o = '';
    for (var i = 0; i < n; i++) o += ('0' + ((window.__r[a + i] || 0) & 255).toString(16)).slice(-2); return o; }).join(''); },
  pal: function () { return ''; }, chr: function () { return ''; }, rom: function (o, l) { return btoa(atob('%s').substr(o, l)); },
  overlay: function () { return __f.overlay; }, slots: function () { return '[]'; }, settings3d: function () { return '{}'; },
  close: function () { __calls.push('close'); }, menu: function () { __calls.push('menu'); }, thumb: function () { return ''; },
  saveSlot: function () { return true; }, loadSlot: function () { return true; }, set3d: function () {},
  panelOn: function () { return __f.panel; }, panel: function (o) { __calls.push('panel ' + o); }, paused: function () { return __f.paused; },
  visible: function () { return __f.visible; }, devUsed: function () { return __f.dev; } };
%s
""" % ('true' if panel else 'false', 'true' if overlay else 'false', st, base64.b64encode(rom).decode(),
       "Native.raStatus = function () { return ''; }; Native.raHost = function () { return ''; }; Native.raSetHost = function () {};" if ra else '')


def ram(mode=(0, 3), frame=5, map=(0x0E, 0x03), area=0x10, health=(0x90, 0x69), escape=(0xFF, 0xFF), gear=0xBF, maxmis=105,
        kraid=0, ridley=0, age=(20, 6, 0), ending=0, endType=0):
    m = {}
    def put(a, *v):
        for i, x in enumerate(v): m[str(a + i)] = x
    put(0x1D, *mode); put(0x2D, frame); put(0x4F, *map); put(0x74, area); put(0x106, *health); put(0x10A, *escape)
    put(0x6877, 6, gear, 100, maxmis, kraid, ridley, *age); put(0x6883, ending); put(0x6872, endType)
    return m


class LinkPage:
    def __init__(self, b, w=640, h=480, dpr=1, rom=b'', **kw):
        self.pg = b.new_page(viewport={'width': int(w), 'height': int(h)}, device_scale_factor=dpr); self.err = []
        self.pg.on('pageerror', lambda e: self.err.append(str(e)))
        self.pg.add_init_script(native(rom, **kw)); self.pg.clock.install(time='2026-12-09T12:00:00')
        self.pg.goto('file://' + ROOT + '/app/assets/link/index.html'); self.pg.clock.pause_at('2026-12-09T12:00:05'); self.pg.evaluate(HOOK)
        self.last = ram()
    def poll(self, n=1, **r):
        """n polls of the page with this RAM (the page polls every 66 ms); the words of the last, as [text, x, y, scale]"""
        if r or not hasattr(self, 'last'): self.last = ram(**r)
        self.pg.evaluate('(m) => { window.__r = {}; for (var k in m) window.__r[+k] = m[k]; }', self.last)
        for i in range(n):
            self.pg.evaluate('() => { window.__t = []; }'); self.pg.clock.run_for(66)
        return self.pg.evaluate('() => window.__t')
    def words(self, **r): return [t[0] for t in self.poll(**r)]
    def again(self):
        """draw again with the same RAM, the words"""
        self.pg.evaluate('() => { window.__t = []; window.__md.setTab(window.__md.tab()); }'); return self.pg.evaluate('() => window.__t')
    def set(self, **f): self.pg.evaluate('(f) => { for (var k in f) window.__f[k] = f[k]; }', f)
    def js(self, s, *a): return self.pg.evaluate(s, *a)
    def size(self): return self.pg.evaluate('window.__md.size()')
    def buttons(self): return self.pg.evaluate('window.__md.buttons()')
    def button(self, label):
        bs = [b for b in self.buttons() if b['label'] == label]; return bs[-1] if bs else None
    def tap(self, label):
        """taps the button through the page's own tap (its middle, in page pixels); False if it isn't there"""
        b = self.button(label)
        if not b: return False
        self.pg.evaluate('([x, y]) => window.__md.tap(x, y)', [b['x'] + b['w'] // 2, b['y'] + b['h'] // 2]); return True
    def click_page_px(self, x, y):
        """a real pointer press at page pixel (x, y), through the canvas's place on the screen"""
        r = self.pg.evaluate('(() => { var c = document.getElementById("c"), b = c.getBoundingClientRect(); return [b.left, b.top, b.width, b.height, c.width, c.height]; })()')
        self.pg.mouse.click(r[0] + (x + 0.5) * r[2] / r[4], r[1] + (y + 0.5) * r[3] / r[5])
    def calls(self): return self.pg.evaluate('window.__calls')
    def close(self): self.pg.close()


def overlaps(words):
    """words drawn over each other: pairs on the same 8 px band whose spans cross"""
    out = []
    for i, q in enumerate(words):
        for z in words[i + 1:]:
            if q[0].strip() and z[0].strip() and abs(q[2] - z[2]) < 8 * min(q[3], z[3]) and q[1] < z[1] + 8 * z[3] * len(z[0]) and z[1] < q[1] + 8 * q[3] * len(q[0]):
                out.append((q[0], z[0]))
    return out
def outside(words, W, H):
    return [(q[0], q[1], q[2]) for q in words if q[0].strip() and (q[1] < 0 or q[2] < 0 or q[1] + 8 * q[3] * len(q[0].rstrip()) > W or q[2] + 7 * q[3] > H)]


# ------------------------------------------------------------------ the menu
def host(rom, mode='launcher', present=True, ok=True, auto=True, linux=False, settings=None, how='panel', store=None, binds=None, two=None, undo=False, ra=None, size=None):
    s = dict(aspect='4:3', bezels=True, integer=False, palette='default', touch='auto', padOpacity=70, split='auto', swap=False, side=False,
             useExternal=True, skipLauncher=False, audio=True, music=False, layout='auto', linkOn=True, smooth=False)
    s.update(settings or {})
    # binds (0.57): CONTROLLER BUTTONS' list as Keymap.describe gives it; rebind, cancel and reset go into SETS
    return ("window.__binds = %s;\n" % json.dumps(binds or [])) + """window.SETS = []; var S = %s; window.__info = { mode: '%s', present: %s, ok: %s, auto: %s, how: '%s', two: %s, undo: %s, linkShown: true };
if (!localStorage.getItem('__kit')) { localStorage.clear(); localStorage.setItem('__kit', '1'); var ST = %s; for (var k in ST) localStorage.setItem(k, ST[k]); }
window.Host = { info: function () { var I = window.__info; return JSON.stringify({ version: '0.58', mode: I.mode, linux: %s, rom: { present: I.present, ok: I.ok, crc: I.ok ? '70080810' : '1234abcd' },
    auto: I.auto, settings: S, screens: { how: I.how, two: I.two, size: %s, model: 'Test' }, linkShown: I.linkShown, undo: I.undo, ra: %s, slots: [{ n: 1, time: 0 }, { n: 2, time: 0 }, { n: 3, time: 0 }, { n: 4, time: 0 }] }); },
  font: function () { return '%s'; }, thumb: function () { return ''; }, set: function (k, v) { SETS.push(k + '=' + v); S[k] = v === 'true' ? true : v === 'false' ? false : v; },
  binds: function () { return JSON.stringify(window.__binds); }, rebind: function (i) { SETS.push('rebind ' + i); },
  cancelRebind: function () { SETS.push('cancel'); }, resetBinds: function () { SETS.push('reset'); },
  resume: function () { SETS.push('resume'); }, start: function (c) { SETS.push('start ' + c); }, save: function () { return true; }, load: function () { return true; }, undoLoad: function () { SETS.push('undo'); return true; },
  tellLink: function (j) { SETS.push('tell ' + j); }, raOn: function () {}, raList: function () { return 'null'; },
  dev: function () { return ''; }, quit: function () { SETS.push('quit'); }, reset: function () { SETS.push('reset'); }, showLink: function () {}, pickRom: function () { SETS.push('pickRom'); }, exit: function () { SETS.push('exit'); } };
""" % (json.dumps(s), mode, *['true' if v else 'false' for v in (present, ok, auto)], how, json.dumps(two), json.dumps(undo), json.dumps(store or {}), 'true' if linux else 'false', json.dumps(size), json.dumps(ra),
       base64.b64encode(rom[0x1B4D0:0x1B4D0 + 0x400]).decode())


class MenuPage:
    def __init__(self, b, w=900, h=675, rom=b'', dpr=1, **kw):
        self.pg = b.new_page(viewport={'width': int(w), 'height': int(h)}, device_scale_factor=dpr); self.err = []
        self.pg.on('pageerror', lambda e: self.err.append(str(e)))
        self.pg.add_init_script(host(rom, **kw)); self.pg.goto('file://' + ROOT + '/app/assets/menu/index.html'); self.pg.wait_for_timeout(150)
        self.pg.evaluate(HOOK)
    def words(self, keys=()):
        for k in keys: self.pg.evaluate("pad('%s')" % k)
        self.pg.evaluate('window.__t = []; window.refresh()'); return self.pg.evaluate('window.__t')
    def size(self): return self.pg.evaluate('[document.getElementById("c").width, document.getElementById("c").height]')
    def click_page_px(self, x, y):
        W, H = self.size(); vw, vh = self.pg.evaluate('[innerWidth, innerHeight]')
        self.pg.mouse.click((x + 0.5) * vw / W, (y + 0.5) * vh / H); self.pg.wait_for_timeout(20)
    def info(self, **kw): self.pg.evaluate('(k) => { for (var n in k) window.__info[n] = k[n]; }', kw)
    def sets(self): return self.pg.evaluate('window.SETS')
    def js(self, s, *a): return self.pg.evaluate(s, *a)
    def close(self): self.pg.close()
