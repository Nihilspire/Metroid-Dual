"""RetroAchievements in the menus, and the launcher's scene (0.50), in headless Chromium with a mock Host. After Wario Land 2
Dual's tests/ramenutest.py.
 - The pause menu's ACHIEVEMENTS row (only with a set), SETTINGS' RETROACHIEVEMENTS row (after CONTROLLER BUTTONS, its ON/OFF not
   stepped by left/right), the RETROACHIEVEMENTS page in each state MainActivity.raJson gives (off, not logged in, logging
   in, failed, token expired, logged in with a set, fetching, no set, could not load): its words, in the font's letters
   and inside the screen, its rows, and what OK asks the app for.
 - The ACHIEVEMENTS page from tests/ra/jvm's saved list (run tests/ra/jvm/jvm.sh first; $MD_WORK/ra/jvm/list_almost.json)
   with made-up pictures served at /ra-test/ (the page only takes file:/// ones, or those over HTTP): its groups in
   rc_client's order, every word in the font, the pictures placed, down to BACK and back to the pause menu.
 - The launcher: the scene drawn (MScene) and at 20 frames a second, asleep while the menu is hidden (musicStop) and
   awake again (musicStart, show); its buttons in one centred column, clear of the planet beside them on wide screens and
   under it on tall ones (0.58); every word inside the screen.
Several screen sizes. No ROM font (the page's stand-in letters), so the pictures it writes hold nothing of the game's:
$MD_WORK/menu/ra. Reads the words the pages draw (NesGfx.text), not pixels. Exit code 1 on a failure.
Run: wsl -u nihilspire -- python3 ~/md-build/metroid-dual/tests/ramenutest.py"""
import http.server, json, os, struct, sys, threading, zlib
from playwright.sync_api import sync_playwright
SEEN = "try { localStorage.setItem('md.tour', '1'); localStorage.setItem('md.menuTour', '1'); } catch (e) {}"   # 0.56: both app tours seen (Dual Playbook 14)

WORK = os.environ.get('MD_WORK', os.path.expanduser('~/md-work'))
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = WORK + '/menu/ra'
PICS = OUT + '/ra-test'
os.makedirs(PICS, exist_ok=True)
LETTERS = set("ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789 .,/':-%!?+()<>")
fails = checks = 0


def check(ok, what):
    global fails, checks
    checks += 1
    fails += not ok
    print(('PASS ' if ok else 'FAIL ') + what)


def png(path, seed):
    """A made-up 64 x 64 picture: rings in two colours (nothing of RA's or the game's)."""
    rows = b''
    for y in range(64):
        rows += b'\0' + b''.join(bytes(((seed * 40 + 60) & 255, (x * 4) & 255, 200 - (seed * 30 & 127))) if ((x - 32) ** 2 + (y - 32) ** 2) // 90 % 2
                                 else bytes((30, 40 + seed * 20 & 255, 90)) for x in range(64))
    def chunk(t, d): return struct.pack('>I', len(d)) + t + d + struct.pack('>I', zlib.crc32(t + d) & 0xffffffff)
    open(path, 'wb').write(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', 64, 64, 8, 2, 0, 0, 0))
                           + chunk(b'IDAT', zlib.compress(rows)) + chunk(b'IEND', b''))


# the ACHIEVEMENTS list: the JVM test's (Ra.achievementsJson) with its pictures moved to /ra-test/, and a long one added
LIST = json.load(open(WORK + '/ra/jvm/list_almost.json', encoding='utf-8'))
for i, r in enumerate(LIST['list']):
    if r['badge']:
        r['badge'] = '/ra-test/b%d.png' % i
        png(PICS + '/b%d.png' % i, i)
LIST['icon'] = '/ra-test/icon.png'
png(PICS + '/icon.png', 7)
LIST['list'].insert([r['b'] for r in LIST['list']].index(3), {'b': 1, 'id': 900099, 'pts': 25, 'title': 'A VERY LONG TITLE THAT GOES ON PAST THE LINE ITS IN',
                     'desc': 'A description long enough to need three lines or more on the smallest screen the menu is drawn on, '
                             'and cut at the end if it runs past them all',
                     'prog': '', 'pct': 0, 'time': 0, 'type': 3, 'rarity': 0.5, 'badge': '/ra-test/b0.png'})
LIST['total'] += 1

RA_STATES = {
    'off':       {'on': False, 'user': '', 'points': '', 'saved': '', 'state': 'none', 'err': ''},
    'nologin':   {'on': True, 'user': '', 'points': '', 'saved': '', 'state': 'none', 'err': ''},
    'busy':      {'on': True, 'user': '', 'points': '', 'saved': 'TestUser', 'state': 'busy', 'err': ''},
    'failed':    {'on': True, 'user': '', 'points': '', 'saved': '', 'state': 'failed', 'err': 'Invalid User/Password combination. Please try again'},
    'expired':   {'on': True, 'user': '', 'points': '', 'saved': '', 'state': 'none', 'err': 'The access token has expired. Please log in again.'},
    'set':       {'on': True, 'user': 'TestUser', 'points': '1234', 'saved': 'TestUser', 'state': 'in', 'err': '',
                  'game': "MOCK SET (not RA's)", 'unlocked': '2', 'total': '7'},
    'loading':   {'on': True, 'user': 'TestUser', 'points': '1234', 'saved': 'TestUser', 'state': 'in', 'err': '', 'loading': True},
    'noset':     {'on': True, 'user': 'TestUser', 'points': '1234', 'saved': 'TestUser', 'state': 'in', 'err': '', 'noSet': True},
    'gameerr':   {'on': True, 'user': 'TestUser', 'points': '1234', 'saved': 'TestUser', 'state': 'in', 'err': '',
                  'gameErr': 'No response from the server, it might be down for maintenance'},
}


class Handler(http.server.SimpleHTTPRequestHandler):
    def translate_path(self, path):
        p = path.split('?')[0]
        if p.startswith('/ra-test/'):
            return os.path.join(PICS, os.path.basename(p))
        return os.path.join(ROOT, p.lstrip('/'))

    def log_message(self, *a):
        pass


srv = http.server.ThreadingHTTPServer(('127.0.0.1', 0), Handler)
threading.Thread(target=srv.serve_forever, daemon=True).start()
URL = 'http://127.0.0.1:%d/app/assets/menu/index.html' % srv.server_address[1]

HOOK = """() => { window.__t = []; ['text'].forEach(function (f) { var o = NesGfx[f]; NesGfx[f] = function (c, s, x, y, col, k) {
  window.__t.push([String(s), x, y, k || 1]); return o.apply(NesGfx, arguments); }; });
  window.__scene = 0; var d = MScene.draw; MScene.draw = function () { window.__scene++; return d.apply(MScene, arguments); }; }"""


def init(mode, ra):
    return """
var S={aspect:'4:3',bezels:true,integer:false,palette:'default',touch:'auto',padOpacity:70,split:'auto',swap:false,side:false,
  useExternal:true,skipLauncher:false,audio:true,overclock:true,music:false,dev3d:false,devUnlock:false};
window.__calls = []; window.RA = %s; window.LIST = %s;
window.Host={ info:function(){return JSON.stringify({version:'0.50',mode:'%s',rom:{present:true,ok:true,crc:'70080810'},auto:true,settings:S,
  screens:{how:'hinge'},linkShown:true,ra:RA,slots:[{n:1,time:Date.now()-3600e3},{n:2,time:0},{n:3,time:0},{n:4,time:0}]});},
  font:function(){return '';}, thumb:function(n){return '';}, set:function(k,v){__calls.push('set '+k+'='+v); S[k]=v==='true'?true:v==='false'?false:v;},
  binds:function(){return '[]';}, rebind:function(){}, cancelRebind:function(){}, resume:function(){}, start:function(){}, save:function(){return true;}, load:function(){return true;},
  quit:function(){}, reset:function(){}, showLink:function(){}, dev:function(){return '';}, pickRom:function(){}, exit:function(){},
  raOn:function(v){__calls.push('raOn '+v); RA.on=!!v;}, raLogin:function(){__calls.push('raLogin');}, raLogout:function(){__calls.push('raLogout');},
  raList:function(){return RA.game ? JSON.stringify(LIST) : 'null';} };
""" % (json.dumps(ra), json.dumps(LIST), mode)


def to_row(pg, label):
    """From the top of a page, down to the row labelled `label` (notes come after BACK on these pages), then OK."""
    rows = pg.evaluate('_achState().rows0')
    if label not in rows:
        return False
    for _ in range(rows.index(label)):
        pg.evaluate("pad('down')")
    pg.evaluate("pad('ok')")
    pg.wait_for_timeout(150)
    return True


def drawn(pg):
    """The words of one fresh draw: [text, x, y, scale]."""
    pg.evaluate('window.__t = []; window.refresh()')
    return pg.evaluate('window.__t')


def canvas(pg):
    return pg.evaluate('[document.getElementById("c").width, document.getElementById("c").height]')


def inside(t, W, H):
    return [x for x in t if x[0] and (x[1] < 0 or x[1] + len(x[0]) * 8 * x[3] > W + 0.5 or x[2] < 0 or x[2] + 8 > H + 0.5)]


SIZES = ((900, 600, '900x600'), (512, 448, '256x224'), (1920, 1080, '1920x1080'), (832, 468, 'retroid'), (600, 900, 'portrait'), (360, 640, 'small'))

with sync_playwright() as p:
    b = p.chromium.launch()
    for vw, vh, sz in SIZES:
        # the pause menu with a set: ACHIEVEMENTS under SAVE STATES; SETTINGS' row; the RETROACHIEVEMENTS page per state
        for st, ra in RA_STATES.items():
            pg = b.new_page(viewport={'width': vw, 'height': vh}); errs = []
            pg.on('pageerror', lambda e: errs.append(str(e)))
            pg.add_init_script(SEEN); pg.add_init_script(init('pause', ra))
            pg.goto(URL); pg.wait_for_timeout(400); pg.evaluate(HOOK)
            W, H = canvas(pg); n = (min(W, 440) - 10) // 8
            rows = pg.evaluate('_achState().rows0')
            if st == 'set':
                check(rows[:3] == ['RESUME', 'SAVE STATES', 'ACHIEVEMENTS'], f'{sz}: pause menu, ACHIEVEMENTS under SAVE STATES ({rows[:4]})')
            elif st in ('off', 'nologin'):
                check('ACHIEVEMENTS' not in rows, f'{sz} {st}: no ACHIEVEMENTS row without a set')
            to_row(pg, 'SETTINGS')
            rows = pg.evaluate('_achState().rows0')
            check('RETROACHIEVEMENTS' in rows and rows.index('RETROACHIEVEMENTS') == rows.index('CONTROLLER BUTTONS') + 1,
                  f'{sz} {st}: SETTINGS has RETROACHIEVEMENTS after CONTROLLER BUTTONS')
            if st == 'off':
                for _ in range(rows.index('RETROACHIEVEMENTS')): pg.evaluate("pad('down')")
                pg.evaluate("pad('right')"); pg.evaluate("pad('left')")
                t = drawn(pg)
                check(pg.evaluate('_achState().page') == 'settings' and pg.evaluate('__calls') == [] and not any(x[0] == '<' for x in t) and any(x[0] == 'RETROACHIEVEMENTS: OFF' for x in t),
                      f'{sz}: its ON/OFF is a way in, not stepped by left/right ({pg.evaluate("__calls")})')
                check(any('SOFTCORE ACHIEVEMENTS' in x[0] for x in t), f'{sz}: its help line')
                if sz == '900x600': pg.screenshot(path=f'{OUT}/{sz}_settings.png')
                pg.evaluate("window.show('pause')"); to_row(pg, 'SETTINGS')
            to_row(pg, 'RETROACHIEVEMENTS')
            s = pg.evaluate('_achState()')
            lines = [l[0] for l in s['raLines'] if l[0]]
            words = all(set(l) <= LETTERS and len(l) <= n for l in lines) and all(set(r) <= LETTERS for r in s['rows0'])
            check(s['page'] == 'ra' and words, f'{sz} {st}: RETROACHIEVEMENTS page, words in the font, within {n} letters: {lines}')
            want = {'off': ('OFF: NOTHING',), 'nologin': ('NOT LOGGED IN', 'SOFTCORE ONLY'), 'busy': ('LOGGING IN AS TESTUSER...',),
                    'failed': ('COULD NOT LOG IN',), 'expired': ('LOG IN AGAIN',), 'set': ('LOGGED IN AS TESTUSER, 1234 POINTS', "MOCK SET (NOT RA'S): 2 OF 7"),
                    'loading': ('FETCHING THE ACHIEVEMENTS...',), 'noset': ('RETROACHIEVEMENTS HAS NO SET FOR THIS ROM',),
                    'gameerr': ('NO ACHIEVEMENTS THIS GAME',)}[st]
            text = ' '.join(lines)
            check(all(w in text for w in want), f'{sz} {st}: says {want}')
            r0 = s['rows0']
            check(('LOG OUT' in r0) == bool(ra['user']) and (('ACHIEVEMENTS' in r0) == bool(ra.get('game')))
                  and (('LOGGING IN...' in r0) == (st == 'busy')), f'{sz} {st}: rows {[r for r in r0 if r and r[0] != " "][:5]}')
            t = drawn(pg)
            out = inside(t, W, H)
            shown = ' '.join(x[0] for x in t)
            check(not out and all(w.split(' ')[0] in shown for w in want), f'{sz} {st}: drawn inside the {W}x{H} screen {out[:3]}')
            if st in ('set', 'failed', 'off'): pg.screenshot(path=f'{OUT}/{sz}_ra_{st}.png')
            if st == 'off':
                pg.evaluate("pad('ok')"); pg.wait_for_timeout(100)
                check(pg.evaluate('__calls') == ['raOn true'], f'{sz}: OK on the first row turns it on')
            if st == 'nologin':
                pg.evaluate("pad('down')"); pg.evaluate("pad('ok')")
                check(pg.evaluate('__calls') == ['raLogin'], f'{sz}: LOG IN asks the app for its box')
            if st == 'set':
                pg.evaluate("pad('down')"); pg.evaluate("pad('ok')")
                check(pg.evaluate('__calls') == ['raLogout'], f'{sz}: LOG OUT asks the app')
            if st == 'busy':
                pg.evaluate("pad('down')"); pg.evaluate("pad('ok')")
                check(pg.evaluate('__calls') == [], f'{sz}: LOGGING IN... does nothing')
            pg.evaluate("say('Logged in as TestUser')"); pg.wait_for_timeout(50)
            check(not errs, f'{sz} {st}: no page errors {errs}')
            pg.close()

        # ACHIEVEMENTS from the pause menu: the list, its groups, the pictures, scrolled to the end and BACK
        pg = b.new_page(viewport={'width': vw, 'height': vh}); errs = []
        pg.on('pageerror', lambda e: errs.append(str(e)))
        pg.add_init_script(SEEN); pg.add_init_script(init('pause', RA_STATES['set']))
        pg.goto(URL); pg.wait_for_timeout(400); pg.evaluate(HOOK)
        W, H = canvas(pg)
        to_row(pg, 'ACHIEVEMENTS'); pg.wait_for_timeout(600)
        pg.evaluate('refresh()'); pg.wait_for_timeout(200)   # drawn again once the pictures have come, as the app does
        s = pg.evaluate('_achState()')
        heads = [r['text'] for r in s['rows'] if r['kind'] == 'head']
        check(s['page'] == 'ach' and s['n'] == len(LIST['list']), f'{sz}: ACHIEVEMENTS, {s["n"]} listed')
        check([h.split(':')[0] for h in heads] == ['RECENTLY UNLOCKED', 'ALMOST THERE', 'LOCKED', 'NOT CHECKED BY THIS APP'],
              f'{sz}: the groups in rc_client\'s order {heads}')
        texts = []
        for r in s['rows']:
            for k in ('text', 'title', 'desc', 'st', 'pts'):
                v = r.get(k)
                if isinstance(v, list): texts += [str(x) for x in v]
                elif v: texts.append(str(v))
        check(all(set(t) <= LETTERS for t in texts), f'{sz}: every word in the font, in capitals {[t for t in texts if not set(t) <= LETTERS][:3]}')
        t = drawn(pg)
        check(not inside(t, W, H), f'{sz}: the page inside the {W}x{H} screen {inside(t, W, H)[:3]}')
        shown = [q for q in s['pics'] if q['shown']]
        check(len(shown) >= 2 and all(q['u'].startswith('/ra-test/') for q in s['pics']), f'{sz}: pictures drawn ({len(shown)} of {len(s["pics"])} placed)')
        pg.screenshot(path=f'{OUT}/{sz}_ach.png')
        for _ in range(s['n']): pg.evaluate("pad('down')")   # the last down lands on BACK (it wraps after)
        pg.wait_for_timeout(300)
        s2 = pg.evaluate('_achState()')
        check(s2['sel'] == s2['n'] and (s2['top'] > 0 or sz in ('portrait', 'small')), f'{sz}: down to BACK (scrolled to {s2["top"]}; view {s2["view"]})')
        pg.evaluate("pad('ok')"); pg.wait_for_timeout(150)
        check(pg.evaluate('_achState().page') == 'main', f'{sz}: BACK to the pause menu')
        check(pg.evaluate('document.getElementById("pics").getContext("2d").getImageData(0,0,4,4).data[3]') == 0 and
              pg.evaluate('_achState().pics.length') == 0, f'{sz}: the pictures gone with the page')
        check(not errs, f'{sz} ACHIEVEMENTS: no page errors {errs}')
        pg.close()

        # the launcher: the scene, its rate, asleep while hidden; the column on wide screens
        pg = b.new_page(viewport={'width': vw, 'height': vh}); errs = []
        pg.on('pageerror', lambda e: errs.append(str(e)))
        pg.add_init_script(SEEN); pg.add_init_script(init('launcher', RA_STATES['off']))
        pg.goto(URL); pg.wait_for_timeout(400); pg.evaluate(HOOK)
        W, H = canvas(pg)
        pg.evaluate('window.__scene = 0'); pg.wait_for_timeout(1000); fps = pg.evaluate('window.__scene')
        check(fps >= 14, f'{sz}: the launcher\'s scene drawn about 20 times a second ({fps})')
        pg.evaluate('musicStop()'); pg.wait_for_timeout(100); pg.evaluate('window.__scene = 0'); pg.wait_for_timeout(600)
        asleep = pg.evaluate('window.__scene')
        pg.evaluate('musicStart()'); pg.evaluate('window.__scene = 0'); pg.wait_for_timeout(500)
        awake = pg.evaluate('window.__scene')
        check(asleep == 0 and awake >= 6, f'{sz}: asleep while hidden ({asleep}), awake again ({awake})')
        t = drawn(pg)
        words = [x[0] for x in t]
        check('METROID' in words and 'DUAL' in words and 'CONTINUE' in words and 'METROID (USA) - OK' in words, f'{sz}: the launcher\'s words')
        check(not inside(t, W, H), f'{sz}: the launcher inside the {W}x{H} screen {inside(t, W, H)[:3]}')
        m = pg.evaluate('_menuRows()'); bs = m['buttons']; pl = pg.evaluate('MScene._plan()'); R = pl['R']
        check(len(bs) == 6 and len({x[3] for x in bs}) == 1 and all(abs(x[1] + x[3] / 2 - W / 2) <= 1 for x in bs), f'{sz}: six buttons, one width, one centred column {bs[:2]}')
        if W >= H * 1.2 or H < 340:
            check(max(x[1] + x[3] for x in bs) <= pl['pcx'] - R, f'{sz}: wide, the planet whole beside the buttons ({max(x[1] + x[3] for x in bs)} to {pl["pcx"] - R})')
        else:
            check(min(x[2] for x in bs) >= pl['pcy'] + R, f'{sz}: tall, the planet whole above the buttons ({pl["pcy"] + R} to {min(x[2] for x in bs)})')
        for _ in range(4): pg.evaluate("pad('down')")
        pg.evaluate("pad('ok')")                         # SETTINGS
        t = drawn(pg)
        check('SETTINGS' in [x[0] for x in t] and 'RETROACHIEVEMENTS: OFF' in [x[0] for x in t] and not inside(t, W, H), f'{sz}: SETTINGS from the launcher, over the dimmed scene')
        pg.evaluate("window.show('launcher')"); pg.wait_for_timeout(700)
        pg.screenshot(path=f'{OUT}/{sz}_launcher.png')
        check(not errs, f'{sz} launcher: no page errors {errs}')
        pg.close()
    b.close()
srv.shutdown()
print('ALL PASS (%d checks)' % checks if not fails else '%d of %d FAILED' % (fails, checks))
print('pictures in', OUT)
sys.exit(1 if fails else 0)
