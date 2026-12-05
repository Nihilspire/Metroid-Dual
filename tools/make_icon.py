# The adaptive app icon of Metroid Dual, in the playbook's format (06 "Icons", the user's Pixel Icon Lab icons): a 54 x 54
# pixel grid (2 dp a pixel), pixel art of something from the game over a five-step banded background, DUAL in 7-row pixel
# letters on rows 31-37 (white, a one-pixel dark drop), a monochrome layer for themed icons, everything that matters within
# 16.5 px of the middle (the 66 dp circle). Four designs, all drawn here from scratch (no game art, nothing traced), in the
# NES master palette's colours, as the launcher scene uses:
#   metroid  the floating creature: a green membrane over red nuclei, four fangs below, on a purple glow
#   zebes    the launcher scene in small: bubbly rock spires rimmed by a rust planet's light, a night sky in diagonal bands
#   missile  a missile climbing on its flame, on teal rings
#   ball     the rolled-up ball on a row of blocks, a bomb set down ahead, on slate rings
#   python3 make_icon.py DESIGN RES_DIR            mipmap-*/ic_launcher* into RES_DIR (adaptive, plus the old square)
#   python3 make_icon.py DESIGN --lab DIR          a Pixel Icon Lab export (project file to open and edit there, all sizes)
#   python3 make_icon.py DESIGN --png FILE SIZE    the visible square (72 dp) as one picture
#   python3 make_icon.py --sheet FILE              all designs side by side: layers, circle, squircle, monochrome
#   python3 make_icon.py --glance FILE             all designs as a launcher shows them, large and at real size
#   ICON_WORD=LINK python3 make_icon.py ...        the same art with LINK
import json, math, os, sys
from PIL import Image, ImageDraw

N = 54
WORD = os.environ.get('ICON_WORD', 'DUAL')
INK, WHITE = '#000000', '#fcfcfc'
#         outline    dark       main       light      shine
GREEN = ('#005000', '#00a800', '#4cdc48', '#a8f0bc', '#fcfcfc')
RED = ('#7c0800', '#a40000', '#d82800', '#fc7460', '#fcbcb0')
ORANGE = ('#7c0800', '#c84c0c', '#fc9838', '#fcd8a8', '#fcfcfc')
GREY = ('#000000', '#747474', '#bcbcbc', '#fcfcfc', '#fcfcfc')
GOLD = ('#887000', '#f0bc3c', '#fce4a0')
INDIGO, LBLUE, PBLUE = '#24188c', '#3cbcfc', '#a8e4fc'
#         kind     outside    middle
BANDS = {'purple': ('rings', '#000000', '#44009c'), 'night': ('diag', '#0c0c3c', '#2c4c7c'),
         'teal': ('rings', '#00262e', '#008088'), 'slate': ('rings', '#000000', '#183c5c')}
RINGS = (26.2, 19.6, 13.2, 7)
GLYPH = {
    'D': ['1111.', '1...1', '1...1', '1...1', '1...1', '1...1', '1111.'], 'U': ['1...1'] * 6 + ['.111.'],
    'A': ['.111.', '1...1', '1...1', '11111', '1...1', '1...1', '1...1'], 'L': ['1....'] * 6 + ['11111'],
    'I': ['111', '.1.', '.1.', '.1.', '.1.', '.1.', '111'], 'N': ['1...1', '11..1', '11..1', '1.1.1', '1..11', '1..11', '1...1'],
    'K': ['1...1', '1..1.', '1.1..', '11...', '1.1..', '1..1.', '1...1']}


def rgb(s): return tuple(int(s[i:i + 2], 16) for i in (1, 3, 5))
def hexa(c): return '#%02x%02x%02x' % tuple(c[:3])
def lum(c): return sum(k * v for k, v in zip((.3, .59, .11), rgb(c)))


def background(name):
    kind, a, b = BANDS[name]; a, b = rgb(a), rgb(b); out = {}
    for y in range(N):
        for x in range(N):
            if kind == 'rings': k = sum(math.hypot(x + .5 - N / 2, y + .5 - N / 2) < r for r in RINGS) / len(RINGS)
            else: k = min(4, int(5 * (y + .5 + (x + .5) * .5) / (N * 1.5))) / 4      # dark at the top left
            out[x, y] = hexa([round(p + (q - p) * k) for p, q in zip(a, b)])
    return out


def disc(cx, cy, r, ry=None):
    ry = ry or r
    return {(x, y) for y in range(N) for x in range(N) if ((x + .5 - cx) / r) ** 2 + ((y + .5 - cy) / ry) ** 2 <= 1}


def box(x0, y0, x1, y1): return {(x, y) for y in range(y0, y1 + 1) for x in range(x0, x1 + 1)}
def mirror(px): return {(N - 1 - x, y) for (x, y) in px}


def paint(fg, px, col):
    for p in px: fg[p] = col


def ink(fg, shape, col=INK):
    """a one-pixel dark line round a shape (where nothing of the art is already)"""
    for (x, y) in list(shape):
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            q = (x + dx, y + dy)
            if q not in shape and q not in fg: fg[q] = col


def star(fg, x, y, col=WHITE, big=False):
    for d in ((0, 0),) + (((1, 0), (-1, 0), (0, 1), (0, -1)) if big else ()):
        q = (x + d[0], y + d[1])
        if q not in fg: fg[q] = col


def art_metroid(fg):
    out, dark, main, light, shine = GREEN
    cx, cy, rx, ry = 27, 21.5, 11.5, 10
    dome = {p for p in disc(cx, cy, rx, ry) if p[1] <= 23}
    paint(fg, dome, main)
    paint(fg, {p for p in dome if (p[0] + .5 - cx) / rx + (p[1] + .5 - cy) / ry < -1.0}, light)
    paint(fg, {p for p in dome if (p[0] + .5 - cx) / rx > .62 or p[1] == 23}, dark)
    # the nuclei seen through the membrane: one at the back, two at the sides, one in front
    for nx, ny, r in ((27, 15.6, 2.0), (21.5, 19, 2.7), (32.5, 19, 2.7), (27, 20, 3.0)):
        n = disc(nx, ny, r) & dome
        paint(fg, (disc(nx, ny, r + 1) & dome) - n, out)
        paint(fg, n, RED[2])
        paint(fg, {p for p in n if (p[0] + .5 - nx) + (p[1] + .5 - ny) > r * .5}, RED[1])
        paint(fg, {p for p in n if (p[0] + .5 - nx) + (p[1] + .5 - ny) < -r * .6}, RED[3])
        fg[int(nx - r * .45), int(ny - r * .45)] = RED[4]
    paint(fg, {(18, 18), (18, 17), (19, 16), (20, 15), (21, 14), (22, 14)}, shine)
    rim = box(17, 24, 36, 24); lip = box(20, 25, 33, 25)
    paint(fg, rim, dark); paint(fg, lip, out)
    fangs = set()
    for f in ([(17, 25), (18, 25), (17, 26), (18, 26), (18, 27), (19, 27), (19, 28), (20, 28), (21, 29)],
              [(22, 26), (23, 26), (22, 27), (23, 27), (23, 28), (24, 29)]):
        f = set(f); fangs |= f | mirror(f)
    paint(fg, fangs, ORANGE[3])
    for y in range(25, 30):                       # the inner side of each fang in shade
        row = sorted(x for (x, yy) in fangs if yy == y)
        for i, x in enumerate(row):
            end = i + 1 == len(row) or row[i + 1] != x + 1
            if x < 27 and end: fg[x, y] = ORANGE[2]
            if x >= 27 and (i == 0 or row[i - 1] != x - 1): fg[x, y] = ORANGE[2]
    ink(fg, dome | rim | lip | fangs)


def art_zebes(fg):
    pcx, pcy, pr = 29, 19, 7.5
    planet = disc(pcx, pcy, pr)
    t = lambda p: ((p[0] + .5 - pcx) + (p[1] + .5 - pcy)) / pr
    paint(fg, planet, ORANGE[1])
    paint(fg, {p for p in planet if t(p) < -.3}, ORANGE[2])
    paint(fg, {p for p in planet if t(p) < -1.05}, ORANGE[3])
    paint(fg, {p for p in planet if t(p) > .85}, ORANGE[0])
    darker = {ORANGE[3]: ORANGE[2], ORANGE[2]: ORANGE[1], ORANGE[1]: ORANGE[0], ORANGE[0]: ORANGE[0]}
    for cx, cy, r in ((25.5, 17.5, 1.6), (31, 22, 1.9), (32.5, 15, 1.1)):     # craters: a shaded bowl, a lit far rim
        for p in disc(cx, cy, r) & planet: fg[p] = darker[fg[p]]
        for p in (disc(cx + .8, cy + .8, r) - disc(cx, cy, r)) & planet:
            if fg[p] != ORANGE[0]: fg[p] = ORANGE[3]
    # the spires (stacks of bubbles in silhouette) and the ground they stand on
    rock = set()
    for sx, stack in ((16.5, ((27.5, 4.2), (24, 3.4), (20.5, 2.8), (17.5, 2.2), (15.3, 1.5))),
                      (31.5, ((28, 2.8), (25.8, 1.8))),
                      (39, ((27.5, 3.8), (24, 3), (21, 2.3), (18.8, 1.5)))):
        for k, (cy, r) in enumerate(stack): rock |= disc(sx + (.5 if k % 2 else -.3), cy, r)
    rock |= box(0, 29, N - 1, N - 1)
    for cx, cy, r in ((6, 29.5, 3.5), (23, 29, 2), (45, 29.3, 3)): rock |= disc(cx, cy, r)
    paint(fg, rock, INK)
    for p in rock:                                                            # the planet's light on the edges facing it
        vx, vy = pcx - (p[0] + .5), pcy - (p[1] + .5); m = math.hypot(vx, vy)
        q = (p[0] + round(vx / m), p[1] + round(vy / m))
        if q not in rock and q not in planet: fg[p] = ORANGE[1] if m < 12.5 else ORANGE[0]
    for x, y in ((11, 21), (21, 11), (43, 22), (45, 26), (9, 25), (37, 12)): star(fg, x, y)
    for x, y in ((14, 11), (42, 15), (10, 17)): star(fg, x, y, PBLUE)
    star(fg, 40, 12, WHITE, True)


def art_missile(fg):
    ox, oy, s = 23, 25.5, math.sqrt(.5)
    body, nose, fins, nozzle, flame, streak = set(), set(), set(), set(), {}, set()
    for y in range(N):
        for x in range(N):
            px, py = x + .5 - ox, y + .5 - oy
            u, v = (px - py) * s, (px + py) * s          # u along the missile (up and right), v across it (down and right)
            if 12 <= u <= 16.5 and abs(v) <= 3 * math.sqrt(max(0, 1 - ((u - 12) / 4.5) ** 2)): nose.add((x, y))
            elif 0 <= u < 12 and abs(v) <= 3: body.add((x, y))
            elif 0 <= u <= 4.5 and 3 < abs(v) <= 3 + (4.5 - u) * .8: fins.add((x, y))
            elif -1.5 <= u < 0 and abs(v) <= 2: nozzle.add((x, y))
            elif -6 <= u < -1.5 and abs(v) <= 2.3 * (u + 6) / 4.5: flame[x, y] = (u, abs(v) / max(.01, 2.3 * (u + 6) / 4.5))
            if (abs(v - 7.5) < .55 and 4 < u < 9) or (abs(v + 8.5) < .55 and 3 < u < 9): streak.add((x, y))
            if (x, y) in body:
                c = GREY[3] if v < -1.4 else GREY[1] if v > 1.2 else GREY[2]
                if 8.5 <= u < 10: c = RED[3] if v < -1.4 else RED[1] if v > 1.2 else RED[2]
                fg[x, y] = c
            elif (x, y) in nose: fg[x, y] = RED[3] if v < -1 else RED[1] if v > 1 else RED[2]
            elif (x, y) in fins: fg[x, y] = RED[2] if v < 0 else RED[1]
            elif (x, y) in nozzle: fg[x, y] = GREY[1] if v < 1 else INK
    for p, (u, w) in flame.items():
        fg[p] = WHITE if u > -3.6 and w < .45 else GOLD[1] if w < .8 and u > -5 else ORANGE[2] if u > -5.2 else RED[2]
    ink(fg, body | nose | fins | nozzle)
    paint(fg, {p for p in streak if p not in fg}, PBLUE)
    for x, y in ((14, 14), (39, 21), (13, 23), (41, 16)): star(fg, x, y)
    star(fg, 38, 26, WHITE, True)


def art_ball(fg):
    # a row of blocks, the ball rolling along it, a bomb set down ahead
    floor = box(9, 26, 44, 29)
    for (x, y) in floor:
        fg[x, y] = LBLUE if y == 26 else '#0000a8' if y == 29 or x % 6 == 2 else '#0070ec'
        if y == 26 and x % 6 == 2: fg[x, y] = '#0070ec'
    paint(fg, {(x, 27) for x in range(9, 45) if x % 6 == 3}, LBLUE)                   # each block's lit corner
    cx, cy, r = 24, 19.5, 6.5
    ball = disc(cx, cy, r)
    t = lambda p: ((p[0] + .5 - cx) + (p[1] + .5 - cy)) / r
    paint(fg, ball, ORANGE[2])
    paint(fg, {p for p in ball if t(p) < -.75}, ORANGE[3])
    paint(fg, {p for p in ball if t(p) > .5}, ORANGE[1])
    paint(fg, {p for p in ball if t(p) > 1.05}, ORANGE[0])
    for p in ball:                                                                     # a seam curving round as it rolls
        e = ((p[0] + .5 - cx - 1.5) / 3) ** 2 + ((p[1] + .5 - cy) / r) ** 2
        if p[0] + .5 > cx + 1.5 and .62 < e < 1.25: fg[p] = ORANGE[0] if t(p) > .5 else ORANGE[1]
    paint(fg, {p for p in ball if math.hypot(p[0] + .5 - 21.4, p[1] + .5 - 16.4) < 1.3}, WHITE)
    ink(fg, ball)
    bomb = disc(35.5, 23.5, 2.5)
    paint(fg, bomb, '#000000'); fg[34, 22] = '#747474'; fg[34, 21] = '#bcbcbc'
    paint(fg, {(36, 20), (37, 19)}, '#747474')                                          # the fuse
    for d in ((0, 0), (1, 0), (-1, 0), (0, 1), (0, -1)): fg[38 + d[0], 18 + d[1]] = WHITE if d == (0, 0) else GOLD[1]
    for y, x0, x1 in ((15, 13, 15), (19, 11, 15), (23, 13, 15)): paint(fg, {(x, y) for x in range(x0, x1 + 1) if (x, y) not in fg}, PBLUE)
    for x, y in ((40, 13), (14, 11), (33, 12)): star(fg, x, y)


# design: (drawing, background, which of its colours are white in the monochrome layer)
DESIGNS = {'metroid': (art_metroid, 'purple', lambda c: c not in (INK, GREEN[0])),
           'zebes': (art_zebes, 'night', lambda c: lum(c) > 90),
           'missile': (art_missile, 'teal', lambda c: lum(c) > 80),
           'ball': (art_ball, 'slate', lambda c: lum(c) > 135)}


def letters(y0=31):
    w = sum(len(GLYPH[c][0]) for c in WORD) + len(WORD) - 1; x = math.ceil(N / 2 - w / 2); pts = set()
    for c in WORD:
        pts |= {(x + k, y0 + r) for r, row in enumerate(GLYPH[c]) for k, ch in enumerate(row) if ch == '1'}
        x += len(GLYPH[c][0]) + 1
    return pts


def foreground(design):
    fg = {}; DESIGNS[design][0](fg); pts = letters()
    for (x, y) in pts:
        if (x, y + 1) not in pts: fg[x, y + 1] = INK
    for p in pts: fg[p] = WHITE
    return fg, pts


def layer(px, size=N):
    im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    for (x, y), c in px.items():
        if 0 <= x < N and 0 <= y < N: im.putpixel((x, y), rgb(c) + (255,))
    return im.resize((size, size), Image.NEAREST)


def mono(design, size):
    """white for the art's lit parts and the letters: the dark shades and the ink stay clear, so the shapes keep their lines"""
    fg, pts = foreground(design); lit = DESIGNS[design][2]
    halo = {(x + dx, y + dy) for (x, y) in pts for dx in (-1, 0, 1) for dy in (-1, 0, 1)}
    return layer({p: WHITE for p, c in fg.items() if p in pts or (lit(c) and p not in halo)}, size)


def full(design):
    im = layer(background(DESIGNS[design][1])); im.alpha_composite(layer(foreground(design)[0])); return im


MASKS = {}


def mask(shape):
    """576 x 576: a circle, or the squircle-ish rounded square most launchers use"""
    if shape not in MASKS:
        m = Image.new('L', (576, 576), 0); p = m.load(); r = 288 if shape == 'round' else 105
        for y in range(576):
            for x in range(576):
                if math.hypot(max(r - x - .5, x + .5 - (576 - r), 0), max(r - y - .5, y + .5 - (576 - r), 0)) <= r: p[x, y] = 255
        MASKS[shape] = m
    return MASKS[shape]


def square(design, size, shape=None):
    """the visible 72 dp (the middle 36 pixels), as a launcher without adaptive icons shows it"""
    big = full(design).crop((9, 9, 45, 45)).resize((576, 576), Image.NEAREST)
    if shape: big.putalpha(mask(shape))
    return big.resize((size, size), Image.BOX if 576 % size == 0 else Image.LANCZOS)


XML = '''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@mipmap/%(n)s_background"/>
    <foreground android:drawable="@mipmap/%(n)s_foreground"/>
    <monochrome android:drawable="@mipmap/%(n)s_monochrome"/>
</adaptive-icon>
'''


def resources(design, res, name='ic_launcher', rounds=False):
    fg, pts = foreground(design); bg = background(DESIGNS[design][1])
    for d, k in (('mdpi', 2), ('hdpi', 3), ('xhdpi', 4), ('xxhdpi', 6), ('xxxhdpi', 8)):
        out = os.path.join(res, 'mipmap-' + d); os.makedirs(out, exist_ok=True); s = N * k; old = 24 * k
        layer(bg, s).convert('RGB').save(os.path.join(out, name + '_background.png'), optimize=True)
        layer(fg, s).save(os.path.join(out, name + '_foreground.png'), optimize=True)
        mono(design, s).save(os.path.join(out, name + '_monochrome.png'), optimize=True)
        square(design, old, 'square').save(os.path.join(out, name + '.png'), optimize=True)
        if rounds: square(design, old, 'round').save(os.path.join(out, name + '_round.png'), optimize=True)
    out = os.path.join(res, 'mipmap-anydpi-v26'); os.makedirs(out, exist_ok=True)
    for f in [name] + ([name + '_round'] if rounds else []): open(os.path.join(out, f + '.xml'), 'w', newline='\n').write(XML % {'n': name})


def lab(design, out):
    name = 'metroid_dual' if WORD == 'DUAL' else 'metroid_link'; os.makedirs(out, exist_ok=True)
    resources(design, os.path.join(out, 'res'), name, True)
    square(design, 512).convert('RGB').save(os.path.join(out, name + '-playstore.png'), optimize=True)

    def packed(px):
        pal = []; d = []
        for y in range(N):
            for x in range(N):
                c = px.get((x, y))
                if c and c not in pal: pal.append(c)
                d.append(pal.index(c) + 1 if c else 0)
        return {'pal': pal, 'd': d}
    _, a, b = BANDS[DESIGNS[design][1]]
    proj = {'app': 'pixel-icon-lab', 'v': 1, 'n': N, 'fg': packed(foreground(design)[0]), 'bg': packed(background(DESIGNS[design][1])),
            'primary': WHITE, 'secondary': b, 'palette': 'endesga', 'monoMode': 'light', 'custom': [],
            'recent': [WHITE, INK, a, b, ORANGE[2], ORANGE[1], GREEN[2], RED[2]],
            'mask': 'circle', 'grid': True, 'guides': True, 'name': name, 'label': 'Metroid ' + WORD.title(), 'dimOther': False}
    json.dump(proj, open(os.path.join(out, 'project.pixelicon.json'), 'w'), separators=(',', ':'))


def sheet(path):
    """per design: the whole 108 dp grid with the 66 dp circle drawn, the icon in a circle and a squircle, small, monochrome"""
    names = list(DESIGNS); S = 324; pad = 24; col = S * 2 + pad
    im = Image.new('RGB', (pad + len(names) * (col + pad), S * 2 + 3 * pad + 40), (40, 40, 46)); d = ImageDraw.Draw(im)
    for i, n in enumerate(names):
        x0 = pad + i * (col + pad); y0 = pad + 30
        d.text((x0, pad), '%d  %s' % (i + 1, n.upper()), fill=(255, 255, 255))
        g = full(n).resize((S, S), Image.NEAREST); im.paste(g, (x0, y0))
        c = S / 2; r = 16.5 * S / N; d.ellipse([x0 + c - r, y0 + c - r, x0 + c + r, y0 + c + r], outline=(255, 255, 255))
        im.paste(square(n, S, 'round'), (x0 + S + pad, y0), square(n, S, 'round'))
        im.paste(square(n, S, 'square'), (x0, y0 + S + pad), square(n, S, 'square'))
        for k, sz in enumerate((96, 48)):
            sq = square(n, sz, 'round'); im.paste(sq, (x0 + S + pad, y0 + S + pad + k * 104), sq)
        m = mono(n, N).crop((9, 9, 45, 45)).resize((192, 192), Image.NEAREST)
        dark = Image.new('RGBA', (192, 192), (30, 50, 60, 255)); dark.alpha_composite(m)
        mk = Image.new('L', (192, 192), 0); ImageDraw.Draw(mk).ellipse([0, 0, 191, 191], fill=255)
        im.paste(dark, (x0 + S + pad + 112, y0 + S + pad), mk)
    im.save(path)


def glance(path):
    """each design as a launcher shows it: a big circle and squircle, then at about real size, on a plain wallpaper"""
    names = list(DESIGNS); B = 288; pad = 40; col = B + pad
    im = Image.new('RGB', (pad + len(names) * col, pad * 2 + B * 2 + 30 + 120), (52, 58, 70)); d = ImageDraw.Draw(im)
    for i, n in enumerate(names):
        x0 = pad + i * col; y0 = pad
        d.text((x0, y0 - 24), '%d  %s' % (i + 1, n.upper()), fill=(255, 255, 255))
        for k, shape in enumerate(('round', 'square')):
            sq = square(n, B, shape); im.paste(sq, (x0, y0 + k * (B + 20)), sq)
        for k, sz in enumerate((144, 72)):
            sq = square(n, sz, 'round'); im.paste(sq, (x0 + (0 if k == 0 else 160), y0 + 2 * (B + 20) + (0 if k == 0 else 36)), sq)
    im.save(path)


if __name__ == '__main__':
    if sys.argv[1] == '--sheet': sheet(sys.argv[2])
    elif sys.argv[1] == '--glance': glance(sys.argv[2])
    else:
        design = sys.argv[1].lower()
        if sys.argv[2] == '--lab': lab(design, sys.argv[3])
        elif sys.argv[2] == '--png': square(design, int(sys.argv[4])).save(sys.argv[3], optimize=True)
        else: resources(design, sys.argv[2])
    print('icon:', sys.argv[1:])
