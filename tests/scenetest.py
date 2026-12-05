"""The launcher's scene (app/assets/menu/scene.js) on its own: python3 tests/scenetest.py [out dir for review PNGs]
Draws MScene at the menu's shapes (16:9, 4:3, 20:9 with the menu column on the left; a phone in portrait with the menu below;
and full-width for the other pages) and checks the NES limits and the motion:
 - every pixel is a colour of the NES master palette (NesGfx.PAL), and one of the scene's declared palettes;
 - the still layer: black plus at most 4 background palettes of 3 (13 colours at most), only BG colours;
 - what moves: only the sprite palettes' colours, 12 at most;
 - nothing big flashes: from one scene frame to the next (two menu ticks) under 1% of the pixels change;
 - the subject is in the box it's given (the planet whole, the tallest spire), and the scene fills the canvas;
 - no page errors.
Needs Playwright (headless Chromium). Exit code 1 on a failure. The PNGs are drawn from scratch (no game art)."""
import base64, json, os, sys, tempfile
from playwright.sync_api import sync_playwright

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = sys.argv[1] if len(sys.argv) > 1 else None
failed = []
def check(name, ok, got=''):
    print(('ok    ' if ok else 'FAIL  ') + name + ('' if ok else '   ' + str(got)[:300]))
    if not ok: failed.append(name)

def wide_box(W, H):
    col = max(184, round(W * 0.4)); return {'x': col, 'y': 4, 'w': W - col - 4, 'h': H - 20}
def tall_box(W, H):
    below = 80; card = H - 130; return {'x': 4, 'y': below, 'w': W - 8, 'h': max(40, card - below)}
CASES = [('16x9', 427, 240, wide_box(427, 240)), ('4x3', 320, 240, wide_box(320, 240)), ('20x9', 533, 240, wide_box(533, 240)),
         ('portrait', 256, 455, tall_box(256, 455)), ('16x9 full', 427, 240, {'x': 0, 'y': 0, 'w': 427, 'h': 240}),
         ('portrait full', 256, 455, {'x': 0, 'y': 0, 'w': 256, 'h': 455})]

RUN = r"""(c) => {
  var W = c.W, H = c.H, box = c.box, cv = document.createElement('canvas'); cv.width = W; cv.height = H;
  var ctx = cv.getContext('2d'); ctx.imageSmoothingEnabled = false;
  var hex = function (r, g, b) { return (r << 16) | (g << 8) | b; };
  var t0 = performance.now(); MScene.draw(ctx, W, H, 0, box); var ms = performance.now() - t0;
  var t1 = performance.now(); for (var k = 0; k < 20; k++) MScene.draw(ctx, W, H, k * 2, box); var frameMs = (performance.now() - t1) / 20;
  var sd = MScene._still().getContext('2d').getImageData(0, 0, W, H).data, stillCols = {}, n = W * H;
  for (var i = 0; i < n; i++) stillCols[hex(sd[i * 4], sd[i * 4 + 1], sd[i * 4 + 2])] = 1;
  var alpha = true; for (i = 0; i < n; i++) if (sd[i * 4 + 3] !== 255) { alpha = false; break; }
  var moveCols = {}, allCols = {}, maxChange = 0, prev = null, moved = 0;
  for (var t = 0; t <= 1200; t += 2) {
    MScene.draw(ctx, W, H, t, box);
    var d = ctx.getImageData(0, 0, W, H).data, ch = 0;
    for (i = 0; i < n; i++) {
      var o = i * 4, col = hex(d[o], d[o + 1], d[o + 2]);
      if (t % 12 === 0) allCols[col] = 1;
      if (d[o] !== sd[o] || d[o + 1] !== sd[o + 1] || d[o + 2] !== sd[o + 2]) { moveCols[col] = 1; moved++; }
      if (prev && (d[o] !== prev[o] || d[o + 1] !== prev[o + 1] || d[o + 2] !== prev[o + 2])) ch++;
    }
    if (prev) maxChange = Math.max(maxChange, ch / n);
    prev = d;
  }
  MScene.draw(ctx, W, H, 40, box);
  var big = document.createElement('canvas'), S = c.scale; big.width = W * S; big.height = H * S;
  var bx = big.getContext('2d'); bx.imageSmoothingEnabled = false; bx.drawImage(cv, 0, 0, W * S, H * S);
  return { ms: ms, frameMs: frameMs, still: Object.keys(stillCols).map(Number), move: Object.keys(moveCols).map(Number),
           all: Object.keys(allCols).map(Number), maxChange: maxChange, moved: moved, opaque: alpha, plan: MScene._plan(),
           BG: MScene.BG, SP: MScene.SP, K: MScene.BLACK, PAL: NesGfx.PAL, png: big.toDataURL('image/png') };
}"""

MOCK = r"""(c) => {      // the launcher's left column over the scene, as menu.js will lay it out (system letters stand in for the ROM font)
  var W = c.W, H = c.H, box = c.box, cv = document.createElement('canvas'); cv.width = W; cv.height = H;
  var ctx = cv.getContext('2d'); ctx.imageSmoothingEnabled = false;
  MScene.draw(ctx, W, H, 40, box);
  var col = box.x, cx = Math.round(col / 2), css = NesGfx.css;
  NesGfx.textC(ctx, 'METROID', cx, 18, css(0x27), 3); NesGfx.textC(ctx, 'DUAL', cx, 46, css(0x21), 2);
  NesGfx.textC(ctx, 'METROID (USA) - OK', cx, 70, css(0x2A));
  var rows = ['CONTINUE', 'NEW GAME', 'LOAD STATE', 'SETTINGS', 'EXIT'], y = H - 26 - rows.length * 16 - 8;
  ctx.fillStyle = 'rgba(0,0,8,0.78)'; ctx.fillRect(cx - 70, y - 6, 140, rows.length * 16 + 10);
  rows.forEach(function (r, i) {
    if (!i) { ctx.fillStyle = '#0c1450'; ctx.fillRect(cx - r.length * 4 - 16, y + i * 16 - 2, r.length * 8 + 32, 13); NesGfx.text(ctx, '>', cx - r.length * 4 - 12, y + i * 16 + 2, css(0x27)); }
    NesGfx.textC(ctx, r, cx, y + i * 16 + 2, i ? css(0x10) : css(0x30));
  });
  NesGfx.text(ctx, 'V0.50', 4, H - 10, css(0x10));
  var big = document.createElement('canvas'), S = c.scale; big.width = W * S; big.height = H * S;
  var bx = big.getContext('2d'); bx.imageSmoothingEnabled = false; bx.drawImage(cv, 0, 0, W * S, H * S);
  return big.toDataURL('image/png');
}"""

def main():
    menu = os.path.join(ROOT, 'app', 'assets', 'menu')
    html = os.path.join(tempfile.mkdtemp(), 'scene.html')
    open(html, 'w').write('<!DOCTYPE html><html><body><script src="file://%s/nesgfx.js"></script><script src="file://%s/scene.js"></script></body></html>' % (menu, menu))
    if OUT: os.makedirs(OUT, exist_ok=True)
    with sync_playwright() as p:
        b = p.chromium.launch(args=['--allow-file-access-from-files'])
        pg = b.new_page(); err = []; pg.on('pageerror', lambda e: err.append(str(e)))
        pg.goto('file://' + html); pg.wait_for_timeout(200)
        check('scene.js loads as MScene', pg.evaluate('!!window.MScene && typeof MScene.draw === "function"'))
        for name, W, H, box in CASES:
            r = pg.evaluate(RUN, {'W': W, 'H': H, 'box': box, 'scale': 3})
            pal = set(r['PAL']); bg = set(r['PAL'][i] for p_ in r['BG'] for i in p_) | {r['PAL'][r['K']]}
            sp = set(r['PAL'][i] for p_ in r['SP'] for i in p_)
            fmt = lambda s: sorted('%06X' % c for c in s)
            check('%s: every colour is an NES colour' % name, set(r['all']) <= pal and set(r['move']) <= pal, fmt(set(r['all']) - pal))
            check('%s: the still layer uses only its 4 BG palettes and black (%d colours)' % (name, len(r['still'])),
                  set(r['still']) <= bg and len(r['still']) <= 13, fmt(set(r['still']) - bg))
            check('%s: what moves uses only the 4 sprite palettes (%d colours)' % (name, len(r['move'])),
                  set(r['move']) <= sp and len(r['move']) <= 12, fmt(set(r['move']) - sp))
            check('%s: something moves' % name, r['moved'] > 0)
            check('%s: nothing flashes (at most %.2f%% of pixels change a frame)' % (name, 100 * r['maxChange']), r['maxChange'] < 0.01, r['maxChange'])
            check('%s: opaque, every pixel' % name, r['opaque'])
            pl = r['plan']; R = pl['R']
            inside = box['x'] <= pl['pcx'] - R and pl['pcx'] + R <= box['x'] + box['w'] and box['y'] <= pl['pcy'] - R and pl['pcy'] + R <= box['y'] + box['h']
            check('%s: the planet is whole and in the box' % name, inside, (pl['pcx'], pl['pcy'], R, box))
            tall = [s for s in pl['spires'] if s['tall']]
            check('%s: the tallest spire stands in the box' % name, tall and box['x'] <= tall[0]['x'] < box['x'] + box['w'] and tall[0]['top'] >= box['y'], (tall, box))
            check('%s: drawn in time (first %.0f ms, then %.1f ms a frame)' % (name, r['ms'], r['frameMs']), r['ms'] < 400 and r['frameMs'] < 8)
            if OUT: open(os.path.join(OUT, 'scene %s.png' % name), 'wb').write(base64.b64decode(r['png'].split(',')[1]))
        if OUT:
            for name, W, H, box in (CASES[0], CASES[1]):
                png = pg.evaluate(MOCK, {'W': W, 'H': H, 'box': box, 'scale': 3})
                open(os.path.join(OUT, 'menu mock %s.png' % name), 'wb').write(base64.b64decode(png.split(',')[1]))
        check('no page errors', not err, err)
        b.close()
    print('%d failed' % len(failed) if failed else 'all passed')
    sys.exit(1 if failed else 0)

main()
