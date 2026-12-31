"""The end report and signed cards (0.56, Dual Playbook 05 "End report"): python3 tests/endtest.py ROM.nes
The whole ending is fed to the Link page as the game has it in RAM ($6883 = 1 through the ending and credits). Checks, at six shapes
(two of them SINGLE SCREEN's panel at whole-pixel scale): the card's date and time sit beside the signature field and everything is in
view with nothing drawn over anything; CLOSE holds until the ending is over; a card closed unsigned waits as END CARD in OPTIONS; a
signature started keeps its card past the ending; SIGNED CARDS shows the hall read-only, newest first. Exit code 1 on a failure."""
import sys
from pagekit import LinkPage, check, done, overlaps, outside
from playwright.sync_api import sync_playwright
rom = open(sys.argv[1], 'rb').read()
SHAPES = [('4:3', 640, 480, 1, False), ('16:9', 854, 480, 1, False), ('portrait', 480, 640, 1, False), ('square (tabs only)', 500, 480, 1, False),
          ('panel 960x640 @1.5', 480, 640 / 1.5, 1.5, True), ('panel 1080x2400 @2.625', 945 / 2.625, 2400 / 2.625, 2.625, True)]
PLAY = dict(mode=(0, 3)); END = dict(mode=(0, 3), ending=1, endType=4); TITLE = dict(mode=(1, 0))

def opt_tap(pg, label):
    """scrolls OPTIONS from the top until the row is drawn, then taps it"""
    pg.js('window.__md.setTab("options")'); pg.js('window.__md.scroll(-1e6)')
    for i in range(60):
        if pg.tap(label): return True
        pg.js('window.__md.scroll(8)')
    return False
def opt_words(pg):
    pg.js('window.__md.setTab("options")'); pg.js('window.__md.scroll(-1e6)'); seen = set()
    for i in range(60):
        seen |= {t[0] for t in pg.again()}; pg.js('window.__md.scroll(8)')
    pg.js('window.__md.scroll(-1e6)'); return seen

with sync_playwright() as p:
    b = p.chromium.launch()
    for name, w, h, d, panel in SHAPES:
        pg = LinkPage(b, w, h, d, rom, panel=panel, store={'md.tour': '1'}); W, H = pg.size()
        pg.poll(3, **PLAY); t = pg.poll(**END); ws = [q[0] for q in t]; c = pg.js('window.__md.cards()')
        check('%s (%dx%d): the ending brings the card' % (name, W, H), 'MISSION REPORT' in ws and c['report'] is not None, ws[:12])
        date = [q for q in t if q[0] == '2026-12-09']; clock = [q for q in t if q[0] == '12:00']; sig = c['sig']
        check('%s: the date and time are on the card' % name, len(date) == 1 and len(clock) == 1, [q[0] for q in t])
        if date and clock and sig:
            right = sig['x'] + sig['w']
            check('%s: the date and time sit beside the field, at its top' % name,
                  date[0][1] >= right and clock[0][1] >= right and sig['y'] <= date[0][2] < clock[0][2] < sig['y'] + 24, (date, clock, sig))
        bs = {bb['label']: bb for bb in pg.buttons()}
        check('%s: CLEAR, SAVE and CLOSE beside the field' % name, all(k in bs for k in ('CLEAR', 'SAVE', 'CLOSE')), list(bs))
        off = [k for k in ('CLEAR', 'SAVE', 'CLOSE') if k in bs and not (bs[k]['x'] >= sig['x'] + sig['w'] and bs[k]['y'] + bs[k]['h'] <= H and bs[k]['x'] + bs[k]['w'] <= W)]
        check('%s: the buttons are in view' % name, not off, [(k, bs[k]) for k in off])
        check('%s: the field is in view and at least 48 px tall' % name, sig and sig['y'] + sig['h'] <= H and sig['x'] + sig['w'] <= W and sig['h'] >= 48, sig)
        check('%s: no words over each other or past an edge' % name, not overlaps(t) and not outside(t, W, H), (overlaps(t)[:3], outside(t, W, H)[:3]))
        # SAVE does nothing without a signature; with one it goes in the hall
        pg.tap('SAVE'); c = pg.js('window.__md.cards()')
        check('%s: SAVE without a signature does nothing' % name, c['hall'] == 0 and not c['report']['saved'], c)
        pg.js('window.__md.sign()'); pg.tap('SAVE'); c = pg.js('window.__md.cards()'); ws = [q[0] for q in pg.again()]
        check('%s: signed and saved: in the hall, the end marked signed' % name, c['hall'] == 1 and c['report']['saved'] and c['lastEnd']['saved'] and 'SIGNED' in ws, c)
        check('%s: once saved only CLOSE is left' % name, [bb['label'] for bb in pg.buttons() if bb['label'] in ('CLEAR', 'SAVE', 'CLOSE')] == ['CLOSE'], pg.buttons())
        pg.tap('CLOSE'); ws = pg.words(**END); c = pg.js('window.__md.cards()')
        check('%s: CLOSE holds through the rest of the ending' % name, c['closed'] and c['report'] is None and 'MISSION REPORT' not in ws and 'CARD SIGNED' in ws, ws)
        ws = [q[0] for q in pg.poll(20, **END)]; check('%s: ...for as long as it lasts' % name, 'MISSION REPORT' not in ws, ws)
        pg.poll(3, **TITLE); check('%s: the latch is let go at the title' % name, not pg.js('window.__md.cards()')['closed'])
        check('%s: no page errors' % name, not pg.err, pg.err[:2]); pg.close()

    # ---- closed unsigned: END CARD in OPTIONS, signed later
    pg = LinkPage(b, 640, 480, 1, rom, store={'md.tour': '1'})
    pg.poll(3, **PLAY); pg.poll(**END); pg.tap('CLOSE'); ws = pg.words(**END)
    check('closed unsigned: says the card waits in OPTIONS', 'YOUR CARD WAITS IN OPTIONS' in ws, ws)
    pg.poll(3, **TITLE); pg.poll(3, **PLAY); ow = opt_words(pg)
    check('closed unsigned: END CARD in OPTIONS, no SIGNED CARDS yet', 'END CARD' in ow and 'SIGNED CARDS' not in ow, sorted(ow))
    check('closed unsigned: END CARD brings the same card back', opt_tap(pg, 'END CARD') and pg.js('window.__md.cards()')['report']['manual'] and 'MISSION REPORT' in [q[0] for q in pg.again()])
    t = pg.poll(5, **PLAY); check('closed unsigned: it stays up while the game runs', 'MISSION REPORT' in [q[0] for q in t])
    check('closed unsigned: its date is the ending\'s', [q for q in t if q[0] == '2026-12-09'] != [])
    pg.js('window.__md.sign()'); pg.tap('SAVE'); pg.tap('CLOSE'); c = pg.js('window.__md.cards()'); ow = opt_words(pg)
    check('closed unsigned: signed from END CARD, it joins the hall', c['hall'] == 1 and c['lastEnd']['saved'] and c['report'] is None, c)
    check('closed unsigned: END CARD gone, SIGNED CARDS there', 'END CARD' not in ow and 'SIGNED CARDS' in ow, sorted(ow))

    # ---- a second ending: SIGNED CARDS newest first, read-only, OLDER and NEWER
    pg.poll(**dict(END, endType=2)); pg.js('window.__md.sign()'); pg.tap('SAVE'); pg.tap('CLOSE'); pg.poll(3, **TITLE); pg.poll(3, **PLAY)
    check('two cards in the hall', pg.js('window.__md.cards()')['hall'] == 2)
    opt_tap(pg, 'SIGNED CARDS'); t = pg.again(); ws = [q[0] for q in t]; c = pg.js('window.__md.cards()')
    check('SIGNED CARDS: the newest first, 1/2', c['cardAt'] == 0 and '1/2' in ws and 'SIGNED' in ws and '2/5' in ws, ws)
    labels = [bb['label'] for bb in pg.buttons()]
    check('SIGNED CARDS: read-only (no CLEAR or SAVE, no field to sign)', 'CLEAR' not in labels and 'SAVE' not in labels and c['sig'] is None and 'OLDER' in labels and 'NEWER' not in labels, labels)
    pg.tap('OLDER'); ws = [q[0] for q in pg.again()]; labels = [bb['label'] for bb in pg.buttons()]
    check('SIGNED CARDS: OLDER shows the first ending, 2/2', '2/2' in ws and '4/5' in ws and 'NEWER' in labels and 'OLDER' not in labels, ws)
    pg.tap('NEWER'); check('SIGNED CARDS: NEWER goes back', '1/2' in [q[0] for q in pg.again()])
    pg.tap('CLOSE'); t = pg.poll(**PLAY); check('SIGNED CARDS: CLOSE goes back to the page', pg.js('window.__md.cards()')['cardAt'] == -1 and 'MISSION REPORT' not in [q[0] for q in t])
    check('the hall is kept', pg.js('JSON.parse(localStorage.getItem("md.hall")).length') == 2)
    check('no page errors', not pg.err, pg.err[:2]); pg.close()

    # ---- a signature started keeps its card past the ending; an empty card goes
    pg = LinkPage(b, 640, 480, 1, rom, store={'md.tour': '1'})
    pg.poll(3, **PLAY); pg.poll(**END); pg.js('window.__md.sign()'); ws = pg.words(**TITLE); c = pg.js('window.__md.cards()')
    check('signed, not saved: the card stays after the ending', 'MISSION REPORT' in ws and c['report'] and c['report']['manual'] and c['report']['inked'], c)
    pg.tap('SAVE'); check('...and saves', pg.js('window.__md.cards()')['hall'] == 1); pg.tap('CLOSE')
    pg.poll(3, **PLAY); pg.poll(**END); ws = pg.words(**TITLE); pg.poll(3, **PLAY)
    check('not signed: the card goes with the ending, and waits as END CARD', 'MISSION REPORT' not in ws and 'END CARD' in opt_words(pg), ws)
    # ---- a card signed before 0.56 (only the percent kept) still shows
    pg.close()
    old = '[{"dev":false,"sig":"","date":"2026-11-01","clock":"","secs":7200,"ending":3,"percent":64,"t":1}]'
    pg = LinkPage(b, 640, 480, 1, rom, store={'md.tour': '1', 'md.hall': old}); pg.poll(3, **PLAY); opt_tap(pg, 'SIGNED CARDS'); ws = [q[0] for q in pg.again()]
    check('an old card: its date, ending and items', '2026-11-01' in ws and '3/5' in ws and '64%' in ws, ws)
    check('no page errors', not pg.err, pg.err[:2]); pg.close(); b.close()
sys.exit(done())
