/* link.js - Metroid Link screen: status, auto-map, live password. Reads RAM through window.Native
 * (MainActivity.LinkBridge). Draws at NES resolution and lets CSS scale it up with nearest-neighbour. */
(function () {
  'use strict';
  var G = NesGfx, M = Metroid;
  var DUAL = !!(window.Native && Native.dual);
  var RA = !!(window.Native && Native.raStatus);     // Metroid Link fork: the game runs in RetroArch (network commands)
  var cv = document.getElementById('c'), ctx = cv.getContext('2d');
  var W = 256, H = 240, layout = {}, tabs = [], tab = 'map', buttons = [];
  var ROW = 14;            // option rows and tabs: at least 48 dp (CSS px) tall, for fingers
  var BEAM_BIT = { 2: 0x04, 6: 0x40, 7: 0x80 };   // long, wave, ice beam: SamusGear ($6878) bits
  var beams = [];
  var rom = null, items = null, worldMap = null, spr = null, liveChr = null, totals = { tanks: 0, missiles: 0 };
  var ram = null, inGame = false, tickN = 0, lastChr = 0, pal = null;
  var store = window.localStorage || { getItem: function () { return null; }, setItem: function () {} };
  var opts = { reveal: false, markers: 'explored', guide: true }, kept = load('md.opts', {});       // the menu writes them too (0.58): any left out keeps its default
  for (var ok in kept) if (kept[ok] != null) opts[ok] = kept[ok];
  var visited = (store.getItem('md.visited') || '').split('');
  if (visited.length !== 1024) { visited = []; for (var i = 0; i < 1024; i++) visited.push('.'); }
  var saved = load('md.passwords', []);
  var shift = 1 + Math.floor(Math.random() * 15), pwCache = '', confirmClear = 0;

  // Area colours (NES palette indices): fill, edge
  var AREA_COL = [[0x12, 0x21], [0x16, 0x27], [0x1A, 0x2A], [0x1C, 0x2C], [0x14, 0x24]];
  var C = { white: G.css(0x30), blue: G.css(0x21), dblue: G.css(0x01), navy: G.css(0x02), orange: G.css(0x27), red: G.css(0x16),
            grey: G.css(0x00), lgrey: G.css(0x10), green: G.css(0x2A), yellow: G.css(0x28), pink: G.css(0x25), black: '#000' };

  function load(k, d) { try { var v = JSON.parse(store.getItem(k)); return v == null ? d : v; } catch (e) { return d; } }
  function save(k, v) { try { store.setItem(k, JSON.stringify(v)); } catch (e) {} }

  // ------------------------------------------------------------------ ROM data
  function loadRom() {
    if (!window.Native) return;
    var font = G.b64(Native.rom(M.ROM.font, 0x400));
    if (font.length === 0x400) G.setFont(font);
    var head = G.b64(Native.rom(0, 0x20010));                  // whole ROM: the map reads room data from every area
    if (head.length < 0x8010) head = G.b64(Native.rom(0, 0x8010));
    if (head.length < 0x8010) return;
    rom = head; shapes = {}; areaGuess = null; strictMap = null;
    items = M.items(rom);
    worldMap = M.worldMap(rom);
    spr = G.b64(Native.rom(M.ROM.sprites, 0x1000));
    totals = { tanks: 0, missiles: 0 };
    cleanVisited();
    items.slice(0, 59).forEach(function (it) { if (it.type === 8) totals.tanks++; if (it.type === 9) totals.missiles++; });
    // Beams aren't in the item table (they can be picked up again), so take them from each area's special items
    beams = [];
    if (window.MRoom) for (var a = 0; a < 5; a++) try {
      MRoom.spec(rom, a).forEach(function (e) { e.powerups.forEach(function (pu) { if (BEAM_BIT[pu.type]) beams.push({ type: pu.type, x: e.x, y: e.y }); }); });
    } catch (err) {}
  }
  window.onRom = function () { loadRom(); draw(); };
  window.onSession = function () { shift = 1 + Math.floor(Math.random() * 15); };
  window.onLayout = function () { resize(); };
  window.onDev = function () { draw(); };
  /** What the menu changed (0.58): SETTINGS > LINK PANEL's rows, or a card deleted in SIGNED CARDS. Both pages keep them in the same
   *  store; this page holds its own copies. */
  window.onMenu = function (m) {
    if (m.opts) {
      for (var k in m.opts) opts[k] = m.opts[k];
      if ('zoom' in m.opts) mapPan.x = mapPan.y = 0;
      save('md.opts', opts); resize();
    }
    if (m.dropCard != null) {
      for (var i = 0; i < hall.length; i++) if (cardId(hall[i]) === String(m.dropCard)) { hall.splice(i, 1); break; }
      save('md.hall', hall); if (cardAt >= hall.length) cardAt = hall.length - 1;
      draw();
    }
  };
  function cardId(c) { return c.t ? String(c.t) : [c.date, c.clock, c.secs].join(' '); }        // as menu.js has it

  // ------------------------------------------------------------------ layout
  function panelOn() { return DUAL && !RA && !!Native.panelOn && Native.panelOn(); }
  var sized = false;
  function resize() {
    // a page that's hidden (LINK PANEL: OFF, the menu in play) is 0 x 0, and 256 / 0 rows would never end: the size stays as it was.
    // A sliver is held to a shape that can be drawn (River King Dual 0.27's fault, 0.58)
    if (!(innerWidth >= 1 && innerHeight >= 1) && sized) return;
    sized = true;
    var r = Math.max(0.25, Math.min(8, (innerWidth || 256) / (innerHeight || 240)));
    if (panelOn() && innerWidth * innerHeight > 64 * 64) {        // SINGLE SCREEN's panel (0.56): whole screen pixels per page pixel, centred, so the font stays even
      var d = window.devicePixelRatio || 1, pw = Math.round(innerWidth * d), ph = Math.round(innerHeight * d);
      var n = Math.max(1, Math.min(Math.floor(ph / 240), Math.floor(pw / 256)));
      W = Math.floor(pw / n); H = Math.floor(ph / n);
      cv.style.width = (W * n / d) + 'px'; cv.style.height = (H * n / d) + 'px';
      cv.style.left = Math.floor((pw - W * n) / 2) / d + 'px'; cv.style.top = Math.floor((ph - H * n) / 2) / d + 'px';
    } else {
      cv.style.width = cv.style.height = cv.style.left = cv.style.top = '';
      if (r >= 1) { H = 240; W = Math.max(256, Math.round(240 * r)); } else { W = 256; H = Math.round(256 / r); }
    }
    cv.width = W; cv.height = H;
    ctx.imageSmoothingEnabled = false;
    var sc = cv.getBoundingClientRect().height / Math.max(1, H) || innerHeight / Math.max(1, H);
    ROW = Math.max(14, Math.ceil(48 / sc));
    var tabH = Math.round(ROW * ([1, 1.4, 1.8][opts.tabSize] || 1));     // TAB SIZE (0.58, the menu's LINK PANEL page)
    layout = { tabY: H - tabH };
    if (W >= 300) {                       // landscape: status column on the left
      layout.a = { x: 4, y: 4 }; layout.b = { x: 4, y: 88 };
      layout.pane = { x: 136, y: 2, w: W - 138, h: H - tabH - 4 };
      tabs = ['map', 'password', 'options'];
    } else if (H >= 300) {                // portrait: status across the top
      layout.a = { x: 0, y: 4 }; layout.b = { x: 130, y: 4 };
      layout.pane = { x: 0, y: 88, w: W, h: H - tabH - 90 };
      tabs = ['map', 'password', 'options'];
    } else {                              // small: everything behind tabs
      layout.a = { x: 64, y: 8 }; layout.b = { x: 64, y: 96 };
      layout.pane = { x: 0, y: 2, w: W, h: H - tabH - 4 };
      tabs = ['status', 'map', 'password', 'options'];
      layout.small = true;
    }
    if (tabs.indexOf(tab) < 0) tab = tabs[0];
    draw();
  }
  addEventListener('resize', resize);

  // ------------------------------------------------------------------ polling
  function tick() {
    tickN++;
    if (!rom && window.Native && tickN % 15 === 1) loadRom();
    var hex = window.Native && Native.running() ? Native.mem(M.specString()) : '';
    ram = hex ? M.parse(hex) : null;
    // A game is loaded from its first routine past the RAM clear (8, Samus's entrance; 3 when the page opens mid-game) until the
    // title. Before that RAM is junk for a few frames (all FF, then all 0: the escape timer reads 000). After it everything counts:
    // 9 is an item's jingle and Samus dying, 4 to 7 game over, the password and the ending's first frame.
    if (!ram || ram.mode[0] !== 0) { inGame = false; clockHold = clk = null; }
    else if (ram.mode[1] >= 3) inGame = true;
    if (ram && inGame && ram.mode[1] === 3) {
      var idx = (ram.map[0] & 31) * 32 + (ram.map[1] & 31), a = String(ram.area[0] & 15);
      // Only mark a cell for the area it really belongs to: when an elevator switches area, Samus is still in the old
      // area's shaft for a moment, and marking that cell with the new area made a phantom room on the map.
      var sure = strictArea(idx);
      if (visited[idx] !== a && (ram.area[0] & 15) < 5 && (sure < 0 || String(sure) === a)) { visited[idx] = a; store.setItem('md.visited', visited.join('')); }
    }
    if (ram && tickN - lastChr > 20) {
      lastChr = tickN;
      var p = Native.pal(); if (p && p.length === 64) { pal = []; for (var i = 0; i < 32; i++) pal.push(parseInt(p.substr(i * 2, 2), 16)); }
      var c = Native.chr(); if (c) liveChr = G.b64(c);
    }
    tourTick();
    draw();
  }

  // ------------------------------------------------------------------ drawing
  function draw() {
    ctx.fillStyle = '#000'; ctx.fillRect(0, 0, W, H);
    buttons = []; mapBox = null; sigBox = null; optPane = null; tourBox = {}; tourShown = false;
    if (!ram || !rom) { idle(); return; }
    // The ending (0.56, Dual Playbook 05 "End report"): its card through the ending and credits; CLOSE holds until they're over
    var ending = ram.ending[0] === 1;
    if (!ending) {
      reportClosed = false;
      if (report && !report.manual) { if (report.inked && !report.saved) report.manual = true; else report = null; }   // a signature started keeps it
    } else if (!report && !reportClosed) { report = newReport(); cardAt = -1; }
    if (report) { drawCard(report, false); return; }
    if (ending) { idle('MISSION COMPLETE', lastEnd && !lastEnd.saved ? 'YOUR CARD WAITS IN OPTIONS' : 'CARD SIGNED'); return; }
    if (cardAt >= 0 && cardAt < hall.length) { drawCard(hall[hall.length - 1 - cardAt], true); return; }   // SIGNED CARDS
    cardAt = -1;
    if (!inGame) { var q = quietScreen(); idle(q[0], q[1]); return; }     // RAM holds no game yet
    tourApply();
    var whole = tab === 'options' && statesView && !RA;           // the SAVE STATES page takes the whole page; the status waits
    if (!whole && (!layout.small || tab === 'status')) {
      blockA(layout.a.x, layout.a.y); blockB(layout.b.x, layout.b.y);
      mark('status', layout.a.x, layout.a.y, 128, 76); mark('progress', layout.b.x, layout.b.y, 128, 84);
    }
    if (tab !== 'status') {
      var p = whole ? { x: 0, y: 2, w: W, h: layout.tabY - 4 } : layout.pane;
      if (!layout.small) frameBox(p.x, p.y, p.w, p.h);
      if (tab === 'map') drawMap(p);
      else if (tab === 'password') drawPassword(p);
      else if (tab === 'options') drawOptions(p);
    }
    drawTabs();
    if (tourLive()) drawTour();
  }

  var stars = [];
  for (var s = 0; s < 60; s++) stars.push([Math.random(), Math.random(), Math.floor(Math.random() * 4)]);
  function idle(msgOverride, subOverride) {
    stars.forEach(function (st, i) {
      var tw = (tickN + i * 7) % 40 < 20;
      ctx.fillStyle = [C.blue, C.white, C.orange, C.pink][st[2]];
      if (tw || i % 3) ctx.fillRect(Math.floor(st[0] * W), Math.floor(st[1] * H), 1, 1);
    });
    var cy = Math.floor(H / 2) - 24;
    G.textC(ctx, 'METROID', W / 2, cy, C.orange, 2);
    G.textC(ctx, 'LINK', W / 2, cy + 20, C.blue);
    var msg = msgOverride || (!rom ? 'INSERT GAME PAK' : 'NO SIGNAL');
    if ((tickN >> 3) % 2 === 0) G.textC(ctx, msg, W / 2, cy + 44, C.white);
    var sub = subOverride || (!rom ? (RA ? 'TAP TO CHOOSE YOUR ROM' : 'CHOOSE THE ROM IN THE MENU') : 'START THE GAME');
    if (!rom && RA && Native.pickRom) buttons.push({ x: 0, y: 0, w: W, h: H, fn: function () { Native.pickRom(); } });
    if (!subOverride && rom && RA) { var st = Native.raStatus().split('|'); sub = st[0]; if (st[1]) G.textC(ctx, st[1], W / 2, cy + 76, C.grey); }
    G.textC(ctx, sub, W / 2, cy + 60, C.lgrey);
  }

  // What the game shows while no game runs: $1D 1 is the title mode, $1F its routine (17-18 the password entry), and $1E 4
  // after a game over, while it shows the password (1C, 19, 1A; START then carries on).
  function quietScreen() {
    var m = ram.mode;
    if (m[0] === 1 && m[1] === 4 && (m[2] === 0x19 || m[2] === 0x1A || m[2] === 0x1C)) return ['GAME OVER', 'PRESS START TO CONTINUE'];
    if (m[0] === 1 && (m[2] === 0x17 || m[2] === 0x18)) return ['PASSWORD', 'TYPE IT IN ON THE GAME'];
    return ['TITLE SCREEN', 'PRESS START'];
  }

  function frameBox(x, y, w, h) {
    var a = ram ? (ram.area[0] & 15) % 5 : 0, col = G.css(AREA_COL[a][1]), dk = G.css(AREA_COL[a][0]);
    ctx.fillStyle = dk; ctx.fillRect(x, y, w, 1); ctx.fillRect(x, y + h - 1, w, 1); ctx.fillRect(x, y, 1, h); ctx.fillRect(x + w - 1, y, 1, h);
    ctx.fillStyle = col;
    [[x, y], [x + w - 3, y], [x, y + h - 3], [x + w - 3, y + h - 3]].forEach(function (c) { ctx.fillRect(c[0], c[1], 3, 3); });
  }

  function sprPal(n) {
    var p = pal || [0x0F, 0, 0, 0, 0x0F, 0, 0, 0, 0x0F, 0, 0, 0, 0x0F, 0, 0, 0, 0x0F, 0x16, 0x1A, 0x27, 0x0F, 0x12, 0x30, 0x21, 0x0F, 0x27, 0x2A, 0x3C, 0x0F, 0x15, 0x21, 0x38];
    return [null, G.css(p[16 + n * 4 + 1]), G.css(p[16 + n * 4 + 2]), G.css(p[16 + n * 4 + 3])];
  }
  var DIM = [null, '#121a52', '#121a52', '#121a52'];

  function pad(n, w) { n = String(n); while (n.length < w) n = '0' + n; return n; }
  function hms(sec) { sec = Math.max(0, Math.floor(sec)); return Math.floor(sec / 3600) + ':' + pad(Math.floor(sec / 60) % 60, 2) + ':' + pad(sec % 60, 2); }

  function blockA(x, y) {
    var st = M.status(ram), en = M.energy(ram), a = (ram.area[0] & 15);
    var areaName = a < 5 ? M.AREAS[a] : '';
    var picked = nameOfLast(st);
    if (picked) G.text(ctx, picked, x + 2, y, (tickN >> 2) % 2 ? C.yellow : C.white);
    else if (inGame) G.text(ctx, areaName, x + 2, y, G.css(AREA_COL[a % 5][1]));
    if (inGame && ram.mode[1] === 5 && (tickN >> 3) % 2) G.textR(ctx, 'PAUSE', x + 126, y, C.orange);
    // Samus, facing forward (frame 7), from live sprite memory so suit/suitless match the game
    var chr = liveChr && liveChr.length >= 0x1000 ? liveChr : spr, fr = M.frame(rom, 7), sp = sprPal(0);
    fr.forEach(function (t) { G.drawTile(ctx, G.decode(chr, t.tile * 16), x + 12 + t.x, y + 30 + t.y, sp, t.hflip, t.vflip); });
    // Tanks + EN like the in-game HUD
    for (var i = 0; i < en.tanks; i++) {
      ctx.fillStyle = i < en.full ? C.white : C.dblue;
      ctx.fillRect(x + 30 + i * 8, y + 13, 7, 6);
      if (i >= en.full) { ctx.fillStyle = '#000'; ctx.fillRect(x + 31 + i * 8, y + 14, 5, 4); }
    }
    G.text(ctx, 'EN', x + 30, y + 22, C.blue);
    G.text(ctx, pad(en.en, 2), x + 50, y + 22, en.en < 10 && en.full === 0 && (tickN >> 2) % 2 ? C.red : C.white);
    // Missiles
    var ip = sprPal(1);
    if (st.maxMissiles > 0) {
      G.meta(ctx, spr, M.MISSILE_TILES, x + 28, y + 34, ip);
      G.text(ctx, pad(st.missiles, 3) + '/' + pad(st.maxMissiles, 3), x + 46, y + 38, C.white);
    } else G.text(ctx, 'NO MISSILES', x + 30, y + 38, C.grey);
    // Gear row
    M.GEAR.forEach(function (g, k) {
      var own = (st.gear & g.bit) !== 0;
      G.meta(ctx, spr, g.tiles, x + k * 16, y + 58, own ? ip : DIM);
    });
  }
  var lastGear = -1, lastName = '', lastAt = 0, clockHold = null, clk = null;
  // FrameCount within an age tick, never going back. It wraps to 0 a frame before the age ticks, and it runs on without the age
  // while the game waits (a pause, a jingle), so after one it can be behind where the clock already was. Each tick starts anew.
  function clockFrame(age, frame) {
    var t = age.join();
    if (!clk || clk.t !== t) clk = { t: t, f: frame }; else if (frame > clk.f) clk.f = frame;
    return clk.f;
  }
  function nameOfLast(st) {
    if (lastGear >= 0 && st.gear !== lastGear) {
      var gained = st.gear & ~lastGear;
      M.GEAR.forEach(function (g) { if (gained & g.bit) { lastName = g.name; lastAt = tickN; } });
    }
    lastGear = st.gear;
    return tickN - lastAt < 150 ? lastName : '';
  }

  function blockB(x, y) {
    var st = M.status(ram), got = M.collected(ram, items);
    var mb = !!got[58], kraid = M.kraidDown(st), ridley = M.ridleyDown(st);
    function row(name, dead, statue, yy) {
      G.text(ctx, name, x, yy, C.white);
      G.textR(ctx, dead ? 'DOWN' : 'ALIVE', x + 124, yy, dead ? C.green : C.red);
      if (statue !== undefined && dead) G.textR(ctx, statue ? 'S' : '', x + 84, yy, C.yellow);
    }
    row('KRAID', kraid, (st.kraid & 0x80) !== 0, y);
    row('RIDLEY', ridley, (st.ridley & 0x80) !== 0, y + 10);
    row('M.BRAIN', mb, undefined, y + 20);
    var zeb = 0; for (var z = 53; z <= 57; z++) if (got[z]) zeb++;
    if (zeb && !mb) { G.text(ctx, 'ZEBETITE', x, y + 30, C.lgrey); G.textR(ctx, zeb + '/5', x + 124, y + 30, C.orange); }
    var tanks = 0, ms = 0;
    for (var k in got) { var it = items[k]; if (it && it.type === 8) tanks++; if (it && it.type === 9) ms++; }
    G.text(ctx, 'E-TANKS', x, y + 42, C.blue); G.textR(ctx, tanks + '/' + totals.tanks, x + 124, y + 42, C.white);
    G.text(ctx, 'MISSILES', x, y + 52, C.orange); G.textR(ctx, ms + '/' + totals.missiles, x + 124, y + 52, C.white);
    var esc = ram.escape[1];
    if (esc !== 0xFF) {
      var t = (esc >> 4) * 100 + (esc & 15) * 10 + (ram.escape[0] >> 4);
      var col = (tickN >> 2) % 2 ? C.red : C.white;
      G.text(ctx, 'ESCAPE', x, y + 66, col); G.textR(ctx, pad(t, 3), x + 124, y + 66, col);
    } else {
      // The clock runs from the age counter + FrameCount; it holds still while the game is paused or not running
      // (FrameCount keeps counting there but the age doesn't).
      var running = inGame && ram.mode[1] === 3;
      if (running || clockHold == null) {
        var cf = clockFrame(st.age, ram.frame[0]);
        clockHold = { secs: M.playSeconds(st.age, cf), end: M.ending(st.age, cf) };
      }
      var secs = clockHold.secs, end = clockHold.end;
      G.text(ctx, 'TIME', x, y + 64, C.lgrey); G.textR(ctx, hms(secs), x + 124, y + 64, C.white);
      G.text(ctx, 'ENDING ' + end.rank, x, y + 74, end.rank >= 4 ? C.yellow : C.lgrey);
      if (end.secondsLeft != null) G.textR(ctx, hms(end.secondsLeft), x + 124, y + 74, C.grey);
    }
  }


  // ------------------------------------------------------------------ mission report (ending)
  // Shown while the game's ending plays ($6883 AtEnding = 1). The date/time and stats are captured once when the
  // ending starts. Beside the report's stats is a signature field the player draws their name in with a finger; strokes
  // are kept at the page's logical resolution so they look like NES pixels. SAVE stores the run with the signature
  // (a small PNG) in localStorage (md.hall).
  // 0.56 (Dual Playbook 05, "End report"; Metroid Fusion Dual 0.12's card): the date and time sit beside the signature with
  // CLEAR, SAVE and CLOSE under them, all in view at every shape; the field never changes size (that would clear it).
  // CLOSE holds until the ending is over (reportClosed), so the next poll doesn't open a blank card; the page goes quiet
  // meanwhile. A signature that's been started keeps its card after the ending until it's saved or closed. Each ending's
  // card is kept unsigned (md.lastEnd) until it's signed, so one missed in the credits comes back from OPTIONS > END CARD
  // (River King Dual's). Signed cards are under OPTIONS > SIGNED CARDS, read-only and newest first (cardAt), as the
  // playbook asks of any list that's kept.
  var report = null, reportClosed = false, hall = load('md.hall', []), lastEnd = load('md.lastEnd', null), sigBox = null, drawing = null;
  var cardAt = -1, cardImg = {};
  if (!Array.isArray(hall)) hall = [];
  function newReport() {
    var st = M.status(ram), now = new Date();
    var e = { date: now.getFullYear() + '-' + pad(now.getMonth() + 1, 2) + '-' + pad(now.getDate(), 2),
              clock: pad(now.getHours(), 2) + ':' + pad(now.getMinutes(), 2), t: now.getTime(), secs: M.playSeconds(st.age, 0),
              ending: ram.endType[0] || M.ending(st.age).rank, col: M.collection(ram, items),
              dev: !!(window.Native && Native.devUsed && Native.devUsed()), saved: false };
    lastEnd = e; save('md.lastEnd', lastEnd);
    return cardOf(e, false);
  }
  function cardOf(e, manual) {
    return { date: e.date, clock: e.clock, t: e.t, secs: e.secs, ending: e.ending, col: e.col, dev: !!e.dev, manual: manual,
             saved: false, inked: false, sig: null, sw: 0, sh: 0 };
  }
  function closeReport() {
    if (report && !report.manual && ram && ram.ending[0] === 1) reportClosed = true;
    report = null; drawing = null; sigBox = null;
  }
  /** The card: the live report (or one from END CARD), or with past set a signed one from the hall, read-only. */
  function drawCard(r, past) {
    var cx = W / 2, y = 6, col = r.col || null;
    stars.forEach(function (st, i) {
      if ((tickN + i * 7) % 40 < 26) { ctx.fillStyle = [C.blue, C.white, C.orange, C.pink][st[2]]; ctx.fillRect(Math.floor(st[0] * W), Math.floor(st[1] * H), 1, 1); }
    });
    G.textC(ctx, 'MISSION REPORT', cx, y, C.orange); y += 14;
    // stats: two columns when the screen is wide enough (4:3 landscape), one otherwise. Cards signed before 0.56 kept only the percent.
    var rows = [['TIME', hms(r.secs || 0), C.white], ['ENDING', r.ending + '/5', r.ending >= 4 ? C.yellow : C.white],
                ['ITEMS', (col ? col.percent : r.percent || 0) + '%', C.yellow]];
    if (col) rows.push(['E-TANKS', col.tanks + '/' + col.tanksTotal, C.blue], ['MISSILES', col.missiles + '/' + col.missilesTotal, C.orange],
                       ['GEAR', col.gear + '/' + col.gearTotal, C.green]);
    var cols = W >= 300 ? 2 : 1, colW = Math.floor((W - 16) / cols), per = Math.ceil(rows.length / cols);
    rows.forEach(function (row, i) {
      var c = Math.floor(i / per), rr = i % per, x0 = 8 + c * colW + (c ? 6 : 0), x1 = 8 + (c + 1) * colW - (c ? 0 : 6);
      G.text(ctx, row[0], x0, y + rr * 11, C.lgrey); G.textR(ctx, row[1], x1, y + rr * 11, row[2]);
    });
    y += per * 11 + 2;
    if (r.dev) { G.textC(ctx, 'DEV CODES USED', cx, y, C.red); y += 10; }
    y += 2;
    var signed = past || r.saved;
    G.text(ctx, signed ? 'SIGNED' : 'SIGN YOUR NAME', 8, y, signed ? C.green : C.orange);
    if (past) G.textR(ctx, (cardAt + 1) + '/' + hall.length, W - 8, y, C.lgrey);
    y += 11;
    // the field, and beside it the date, the time and the buttons, all in view
    var sideW = Math.max(56, String(r.date).length * 8 + 6), bx = 8, bw = W - 16 - sideW - 4, by = y, bh = Math.max(48, H - 4 - y), sideX = W - 8 - sideW;
    ctx.fillStyle = '#05082a'; ctx.fillRect(bx, by, bw, bh);
    ctx.fillStyle = C.navy; ctx.fillRect(bx, by, bw, 1); ctx.fillRect(bx, by + bh - 1, bw, 1); ctx.fillRect(bx, by, 1, bh); ctx.fillRect(bx + bw - 1, by, 1, bh);
    ctx.fillStyle = '#1c2460'; ctx.fillRect(bx + 8, by + bh - 10, bw - 16, 1);          // signing line
    if (past) {
      // signed on another screen shape, maybe: at 1:1, on the signing line, centred, cut to the field
      var im = cardImg[r.t];
      if (im === undefined && r.sig) { cardImg[r.t] = null; var img = new Image(); img.onload = function () { cardImg[r.t] = img; draw(); }; img.src = r.sig; }
      if (im) {
        var iw = Math.min(im.width, bw - 2), ih = Math.min(im.height, bh - 2);
        ctx.drawImage(im, Math.floor((im.width - iw) / 2), im.height - ih, iw, ih, bx + 1 + Math.floor((bw - 2 - iw) / 2), by + bh - 1 - ih, iw, ih);
      }
    } else {
      if (!r.sig || r.sw !== bw || r.sh !== bh) { r.sig = new Uint8Array(bw * bh); r.sw = bw; r.sh = bh; r.inked = false; }
      sigBox = r.saved ? null : { x: bx, y: by, w: bw, h: bh };
      ctx.fillStyle = C.white;
      for (var i = 0; i < r.sig.length; i++) if (r.sig[i]) ctx.fillRect(bx + (i % bw), by + Math.floor(i / bw), 1, 1);
    }
    G.textC(ctx, r.date, sideX + sideW / 2, by + 2, C.white);
    G.textC(ctx, r.clock, sideX + sideW / 2, by + 12, C.white);
    var btnH = Math.max(13, Math.min(ROW, Math.floor((bh - 24) / 3) - 4)), ty = by + 24;
    var side = function (label, fn) { bigButton(label, sideX, ty, sideW, btnH, false, fn); ty += btnH + 4; };
    if (past) {
      side('CLOSE', function () { cardAt = -1; });
      if (cardAt < hall.length - 1) side('OLDER', function () { cardAt++; });
      if (cardAt > 0) side('NEWER', function () { cardAt--; });
      return;
    }
    if (!r.saved) {
      side('CLEAR', function () { r.sig.fill(0); r.inked = false; });
      side('SAVE', function () {
        if (!r.inked) return;
        var oc = document.createElement('canvas'); oc.width = bw; oc.height = bh;
        var ox = oc.getContext('2d'); ox.fillStyle = '#fff';
        for (var k = 0; k < r.sig.length; k++) if (r.sig[k]) ox.fillRect(k % bw, Math.floor(k / bw), 1, 1);
        hall.push({ dev: !!r.dev, sig: oc.toDataURL('image/png'), date: r.date, clock: r.clock, secs: r.secs, ending: r.ending,
                    percent: col ? col.percent : 0, col: col, t: r.t });
        hall = hall.slice(-20); save('md.hall', hall); r.saved = true; sigBox = null;
        if (lastEnd && lastEnd.t === r.t) { lastEnd.saved = true; save('md.lastEnd', lastEnd); }
      });
    }
    side('CLOSE', closeReport);
  }
  function sigPlot(x0, y0, x1, y1) {           // Bresenham line in logical pixels, 1 px pen
    var r = report, b = sigBox; if (!r || !b) return;
    var dx = Math.abs(x1 - x0), dy = -Math.abs(y1 - y0), sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, err = dx + dy;
    for (var n = 0; n < 2000; n++) {
      var px = x0 - b.x, py = y0 - b.y;
      if (px >= 1 && py >= 1 && px < b.w - 1 && py < b.h - 1) { r.sig[py * b.w + px] = 1; r.inked = true; }
      if (x0 === x1 && y0 === y1) break;
      var e2 = 2 * err;
      if (e2 >= dy) { err += dy; x0 += sx; }
      if (e2 <= dx) { err += dx; y0 += sy; }
    }
  }
  // page pixels under a touch; the canvas is smaller than the window in the SINGLE SCREEN panel (0.56)
  function pageXY(e) { var b = cv.getBoundingClientRect(); return [(e.clientX - b.left) * W / Math.max(1, b.width), (e.clientY - b.top) * H / Math.max(1, b.height)]; }
  function logical(e) { var p = pageXY(e); return [Math.floor(p[0]), Math.floor(p[1])]; }
  cv.addEventListener('pointerdown', function (e) {
    var p = logical(e), b = sigBox;
    if (report && b && p[0] >= b.x && p[0] < b.x + b.w && p[1] >= b.y && p[1] < b.y + b.h) {
      drawing = { id: e.pointerId, x: p[0], y: p[1] }; sigPlot(p[0], p[1], p[0], p[1]);
      try { cv.setPointerCapture(e.pointerId); } catch (err) {}
      e.stopImmediatePropagation(); draw();
    }
  }, true);
  cv.addEventListener('pointermove', function (e) {
    if (!drawing || e.pointerId !== drawing.id) return;
    var p = logical(e); sigPlot(drawing.x, drawing.y, p[0], p[1]); drawing.x = p[0]; drawing.y = p[1]; draw();
  });
  ['pointerup', 'pointercancel'].forEach(function (ev) { cv.addEventListener(ev, function () { drawing = null; }); });
  cv.addEventListener('pointercancel', function () { mapDrag = null; });

  // ------------------------------------------------------------------ map
  // Zero Mission style: every room is a filled cell, walls are white lines wherever two cells don't connect, doors
  // are coloured bars in the wall. Connections come from the room data in the ROM (MRoom): side by side when
  // there's no door between them and both edges are open, above/below when the floor of one meets an open ceiling.
  var shapes = {}, areaGuess = null;
  function roomShape(a, n) {
    var k = a * 256 + n;
    if (shapes[k] !== undefined) return shapes[k];
    var sh = null;
    try {
      if (window.MRoom && rom && rom.length >= 0x18010 && n < MRoom.area(rom, a).roomCount) {
        var r = MRoom.room(rom, a, n), nt = r.nt, open = function (row, col) { var t = nt[row * 32 + col]; return t === 0xFF || t >= 0xA0; };
        sh = { top: [], bottom: [], left: [], right: [], doorL: -1, doorR: -1 };
        for (var c = 0; c < 32; c++) { sh.top.push(open(0, c) && open(1, c)); sh.bottom.push(open(28, c) && open(29, c)); }
        for (var rr = 0; rr < 30; rr++) { sh.left.push(open(rr, 0)); sh.right.push(open(rr, 31)); }
        r.doors.forEach(function (d) { if (d.left) sh.doorL = d.kind; else sh.doorR = d.kind; });
      }
    } catch (e) { sh = null; }
    return (shapes[k] = sh);
  }
  var strictMap = null;
  /** The area a cell surely belongs to (rooms reached through real connections), or -1. */
  function strictArea(i) {
    if (!strictMap && window.MRoom && rom && rom.length >= 0x18010) { try { strictMap = MRoom.areaMap(rom, true); } catch (e) { strictMap = new Int8Array(1024).fill(-1); } }
    return strictMap ? strictMap[i] : -1;
  }
  /** Clears map marks a phantom could have left (cells marked for an area they don't belong to, empty cells). */
  function cleanVisited() {
    var changed = false;
    for (var i = 0; i < 1024; i++) {
      if (visited[i] === '.') continue;
      var sa = strictArea(i);
      if (worldMap[i] === 0xFF || (sa >= 0 && String(sa) !== visited[i])) { visited[i] = '.'; changed = true; }
    }
    if (changed) store.setItem('md.visited', visited.join(''));
  }
  function cellArea(i) {
    if (visited[i] !== '.') return +visited[i];
    if (!areaGuess && window.MRoom && rom && rom.length >= 0x18010) { try { areaGuess = MRoom.areaMap(rom); } catch (e) { areaGuess = new Int8Array(1024).fill(-1); } }
    return areaGuess ? areaGuess[i] : -1;
  }
  function cellShape(i) { var a = cellArea(i); return a >= 0 && worldMap[i] !== 0xFF ? roomShape(a, worldMap[i]) : null; }
  function overlap(a, b) { for (var i = 0; i < a.length; i++) if (a[i] && b[i]) return true; return false; }
  /** do cells i and j (j right of / below i) connect without a wall? */
  function linked(i, j, down) {
    var A = cellShape(i), B = cellShape(j);
    if (!A || !B || cellArea(i) !== cellArea(j)) return false;
    if (down) return overlap(A.bottom, B.top);
    return A.doorR < 0 && B.doorL < 0 && overlap(A.right, B.left);
  }
  var DOOR_COL = [0x16, 0x21, 0x27, 0x21];
  var ZM = { bg: '#04210f', grid: '#0b3a1e', fill: '#1830d8', fillHere: '#3858f8', known: '#2a3038', wall: '#fcfcfc', dim: '#9cb4c8' };
  // Close-up map: drag to look around (panX/Y in canvas pixels, kept while you stay in close-up); a tap still
  // switches to the whole map, and coming back from it re-centres on Samus.
  var mapBox = null, mapPan = { x: 0, y: 0 }, mapDrag = null;
  function toggleZoom() {
    opts.zoom = opts.zoom === 'whole' ? 'near' : 'whole'; opts.tapped = true; save('md.opts', opts);
    mapPan.x = mapPan.y = 0;
  }
  // NEXT (0.57, Dual Playbook 05 "NEXT guide": spoilers hidden until tapped, as Metroid Fusion Dual 0.12 has it): the step
  // tapped open, by its name; the next step hides again, and a tap hides it. Metroid Dual only: Metroid Link shows it at once.
  var NEXT_TAP = DUAL && !RA, nextShown = '';
  function drawMap(p) {
    var textH = 34, areaH = p.h - textH - 4, gdAll = opts.guide ? M.guide(ram, items) : null;
    var gd0 = gdAll && (!NEXT_TAP || nextShown === gdAll.name) ? gdAll : null;     // the guide as drawn: only once tapped open
    var near = opts.zoom !== 'whole' && inGame;
    var x0 = 31, y0 = 31, x1 = 0, y1 = 0, any = false, cell, mx, my;
    var addCell = function (x, y) { any = true; if (x < x0) x0 = x; if (y < y0) y0 = y; if (x > x1) x1 = x; if (y > y1) y1 = y; };
    if (near) {
      // zoomed in around Samus: about 11 rooms across
      cell = Math.max(8, Math.min(18, Math.floor((p.w - 6) / 11)));
      var sx0 = (ram.map[1] & 31) * cell + cell / 2, sy0 = (ram.map[0] & 31) * cell + cell / 2;
      mx = Math.round(p.x + p.w / 2 - sx0); my = Math.round(p.y + 1 + areaH / 2 - sy0);
      // pan, kept so the map's edge can't go past the middle of the view
      var bx = mx, by = my;
      mx = Math.max(p.x + p.w / 2 - 32 * cell, Math.min(p.x + p.w / 2, mx + Math.round(mapPan.x)));
      my = Math.max(p.y + areaH / 2 - 32 * cell, Math.min(p.y + areaH / 2, my + Math.round(mapPan.y)));
      mapPan.x = mx - bx; mapPan.y = my - by;
      x0 = Math.max(0, Math.floor((p.x - mx) / cell)); x1 = Math.min(31, Math.ceil((p.x + p.w - mx) / cell));
      y0 = Math.max(0, Math.floor((p.y - my) / cell)); y1 = Math.min(31, Math.ceil((p.y + areaH - my) / cell));
    } else {
      // whole map: everything explored, Samus and the guide target (or all 32x32 with ALL ROOMS)
      if (opts.reveal) { x0 = 0; y0 = 0; x1 = 31; y1 = 31; any = true; }
      else {
        for (var i = 0; i < 1024; i++) if (visited[i] !== '.') addCell(i % 32, i >> 5);
        if (inGame) addCell(ram.map[1] & 31, ram.map[0] & 31);
        if (gd0 && gd0.target) addCell(gd0.target.x, gd0.target.y);
        if (!any) { x0 = 0; y0 = 0; x1 = 31; y1 = 31; }
        x0 = Math.max(0, x0 - 1); y0 = Math.max(0, y0 - 1); x1 = Math.min(31, x1 + 1); y1 = Math.min(31, y1 + 1);
      }
      var bw = x1 - x0 + 1, bh = y1 - y0 + 1;
      cell = Math.max(3, Math.min(14, Math.floor(Math.min((p.w - 6) / bw, areaH / bh))));
      mx = p.x + Math.floor((p.w - bw * cell) / 2) - x0 * cell; my = p.y + 3 + Math.floor((areaH - bh * cell) / 2) - y0 * cell;
    }
    ctx.save(); ctx.beginPath(); ctx.rect(p.x + 1, p.y + 1, p.w - 2, areaH + 2); ctx.clip();
    ctx.fillStyle = ZM.bg; ctx.fillRect(p.x + 1, p.y + 1, p.w - 2, areaH + 2);
    if (cell >= 6) { ctx.fillStyle = ZM.grid;
      for (var gx = x0; gx <= x1 + 1; gx++) ctx.fillRect(mx + gx * cell, p.y + 1, 1, areaH + 2);
      for (var gy = y0; gy <= y1 + 1; gy++) ctx.fillRect(p.x + 1, my + gy * cell, p.w - 2, 1); }
    var got = M.collected(ram, items), here = inGame ? (ram.map[0] & 31) * 32 + (ram.map[1] & 31) : -1;
    var shown = function (i) { return i >= 0 && i < 1024 && worldMap[i] !== 0xFF && (visited[i] !== '.' || opts.reveal); };
    var wt = cell >= 12 ? 2 : 1;
    // fills
    for (var y = y0; y <= y1; y++) for (var x = x0; x <= x1; x++) {
      var ci = y * 32 + x; if (!shown(ci)) continue;
      var ar = cellArea(ci);   // area colours as before: darker fill, the room Samus is in in the area's light colour
      ctx.fillStyle = visited[ci] === '.' ? ZM.known : ar >= 0 ? G.css(AREA_COL[ar % 5][ci === here ? 1 : 0]) : ZM.fill;
      ctx.fillRect(mx + x * cell, my + y * cell, cell, cell);
    }
    // walls + doors
    var doors = [];
    for (y = y0; y <= y1; y++) for (x = x0; x <= x1; x++) {
      ci = y * 32 + x; if (!shown(ci)) continue;
      var px = mx + x * cell, py = my + y * cell, sh = cellShape(ci);
      ctx.fillStyle = ZM.wall;
      if (!(y > 0 && shown(ci - 32) && linked(ci - 32, ci, true))) ctx.fillRect(px, py, cell, wt);
      if (!(y < 31 && shown(ci + 32) && linked(ci, ci + 32, true))) ctx.fillRect(px, py + cell - wt, cell, wt);
      if (!(x > 0 && shown(ci - 1) && linked(ci - 1, ci, false))) ctx.fillRect(px, py, wt, cell);
      if (!(x < 31 && shown(ci + 1) && linked(ci, ci + 1, false))) ctx.fillRect(px + cell - wt, py, wt, cell);
      if (sh && cell >= 5) {
        // a door is one solid bar set into the wall line between the two rooms (drawn after all the walls)
        var dh = Math.max(2, Math.round(cell * 0.45)), dy = py + Math.floor((cell - dh) / 2);
        if (sh.doorL >= 0) doors.push([px - wt, dy, wt * 2, dh, sh.doorL]);
        if (sh.doorR >= 0) doors.push([px + cell - wt, dy, wt * 2, dh, sh.doorR]);
      }
    }
    doors.forEach(function (d) { ctx.fillStyle = G.css(DOOR_COL[d[4] & 3]); ctx.fillRect(d[0], d[1], d[2], d[3]); });
    // items
    if (opts.markers !== 'off') items.slice(0, 59).forEach(function (it) {
      if (!(it.x || it.y) || it.type === 10) return;
      var v = visited[it.y * 32 + it.x];
      if (opts.markers === 'explored' && v === '.') return;
      var have = !!got[it.i], c = Math.max(1, Math.floor(cell / 3)), px = mx + it.x * cell + Math.floor((cell - c) / 2), py = my + it.y * cell + Math.floor((cell - c) / 2);
      var col = it.type === 8 ? C.white : it.type === 9 ? C.orange : C.yellow;
      if (have) { ctx.fillStyle = '#000'; ctx.fillRect(px, py, c, c); }
      else if ((tickN >> 3) % 2 || cell < 5) { ctx.fillStyle = col; ctx.fillRect(px, py, c, c); }
      else { ctx.fillStyle = col; ctx.fillRect(px, py, c, c); ctx.fillStyle = '#000'; if (c > 2) ctx.fillRect(px + 1, py + 1, c - 2, c - 2); }
    });
    // beams: light blue, shown as taken while Samus has that beam (the game doesn't record beam pickups)
    if (opts.markers !== 'off') beams.forEach(function (b) {
      var v = visited[b.y * 32 + b.x];
      if (opts.markers === 'explored' && v === '.') return;
      var have = !!(ram && ram.stats[1] & BEAM_BIT[b.type]), c = Math.max(1, Math.floor(cell / 3));
      var px = mx + b.x * cell + Math.floor((cell - c) / 2), py = my + b.y * cell + Math.floor((cell - c) / 2);
      if (have) { ctx.fillStyle = '#000'; ctx.fillRect(px, py, c, c); }
      else if ((tickN >> 3) % 2 || cell < 5) { ctx.fillStyle = C.blue; ctx.fillRect(px, py, c, c); }
      else { ctx.fillStyle = C.blue; ctx.fillRect(px, py, c, c); ctx.fillStyle = '#000'; if (c > 2) ctx.fillRect(px + 1, py + 1, c - 2, c - 2); }
    });
    // Samus
    if (inGame) {
      var sx = mx + (ram.map[1] & 31) * cell, sy = my + (ram.map[0] & 31) * cell, m = Math.max(2, Math.floor(cell / 3));
      if ((tickN >> 2) % 2) { ctx.fillStyle = C.orange; ctx.fillRect(sx + (cell - m) / 2 | 0, sy + (cell - m) / 2 | 0, m, m); }
    }
    // next-location guide: target room blinks, dotted line from Samus
    var gd = gd0;
    if (gd && gd.target) {
      var gx2 = mx + gd.target.x * cell, gy2 = my + gd.target.y * cell;
      if ((tickN >> 3) % 2 === 0) {
        ctx.fillStyle = C.yellow;
        ctx.fillRect(gx2 - 1, gy2 - 1, cell + 2, 1); ctx.fillRect(gx2 - 1, gy2 + cell, cell + 2, 1);
        ctx.fillRect(gx2 - 1, gy2 - 1, 1, cell + 2); ctx.fillRect(gx2 + cell, gy2 - 1, 1, cell + 2);
      }
      if (inGame) {
        var ax = mx + (ram.map[1] & 31) * cell + cell / 2, ay = my + (ram.map[0] & 31) * cell + cell / 2;
        var bx2 = gx2 + cell / 2, by2 = gy2 + cell / 2, dist = Math.hypot(bx2 - ax, by2 - ay), steps = Math.floor(dist / 3);
        ctx.fillStyle = C.yellow;
        for (var k = 1; k < steps; k++) if ((k + (tickN >> 2)) % 3 === 0) ctx.fillRect(Math.round(ax + (bx2 - ax) * k / steps), Math.round(ay + (by2 - ay) * k / steps), 1, 1);
      }
    }
    ctx.restore();
    // tap the map to switch between the close-up and the whole map
    mapBox = { x: p.x, y: p.y, w: p.w, h: areaH + 2, near: near };   // taps and drags here: see the pointer handlers
    mark('map', p.x + 1, p.y + 1, p.w - 2, areaH + 2);
    if (inGame && !opts.tapped) G.textR(ctx, 'TAP: WHOLE MAP', p.x + p.w - 4, p.y + areaH - 8, ZM.dim);   // until the first tap
    var ly = p.y + p.h - textH, dir = '';
    if (gdAll && ly + 8 <= p.y + p.h) {
      var nh = Math.min(22, p.y + p.h - ly + 1), stepName = gdAll.name;
      mark('next', p.x + 2, ly - 2, p.w - 4, nh);
      if (NEXT_TAP) buttons.push({ x: p.x + 2, y: ly - 2, w: p.w - 4, h: nh, label: 'NEXT',
        fn: function () { nextShown = nextShown === stepName ? '' : stepName; } });
    }
    if (gdAll && !gd && ly + 8 <= p.y + p.h) {                   // hidden: the step's name and the way stay a tap away
      G.text(ctx, 'NEXT', p.x + 4, ly, C.orange);
      G.text(ctx, 'TAP TO SHOW', p.x + 40, ly, C.lgrey);
      ly += 10;
    }
    if (gd && ly + 8 <= p.y + p.h) {
      G.text(ctx, 'NEXT', p.x + 4, ly, C.orange);
      G.text(ctx, gd.name, p.x + 40, ly, C.yellow);
      if (gd.target && inGame) {
        var dx = gd.target.x - (ram.map[1] & 31), ddy = gd.target.y - (ram.map[0] & 31);
        dir = (dx ? (dx > 0 ? '>' : '<') + Math.abs(dx) : '') + (dx && ddy ? ' ' : '') + (ddy ? (ddy > 0 ? 'v' : '^') + Math.abs(ddy) : '');
        if (!dx && !ddy) dir = 'HERE';
      }
      // the direction goes on the first line with room for it (at 4:3 a long name fills its own)
      var putDir = function (end) {
        if (!dir || p.x + p.w - 4 - dir.length * 8 < end) return;
        G.textR(ctx, dir, p.x + p.w - 4, ly, C.white); dir = '';
      };
      putDir(p.x + 40 + gd.name.length * 8);
      ly += 10;
      var hint = gd.hint;
      if (inGame && gd.area >= 0 && gd.area !== ((ram.area[0] & 15) % 5)) hint = 'ELEVATOR TO ' + M.AREAS[gd.area];
      wrap(hint, Math.floor((p.w - 8) / 8)).forEach(function (t) {         // a second line takes the place of ROOMS
        if (ly + 8 > p.y + p.h) return;
        G.text(ctx, t, p.x + 4, ly, C.lgrey); putDir(p.x + 12 + t.length * 8); ly += 10;
      });
    }
    if (ly + 8 <= p.y + p.h) {
      var n = 0; for (i = 0; i < 1024; i++) if (visited[i] !== '.') n++;
      G.text(ctx, 'ROOMS ' + n, p.x + 4, ly, C.lgrey);
      if (dir) G.textR(ctx, dir, p.x + p.w - 4, ly, C.white);
      else if (inGame) G.textR(ctx, pad((ram.map[1] & 31).toString(16).toUpperCase(), 2) + ',' + pad((ram.map[0] & 31).toString(16).toUpperCase(), 2), p.x + p.w - 4, ly, C.grey);
    }
  }
  /** s in lines of up to n letters, broken between words */
  function wrap(s, n) {
    var out = [], line = '';
    (s || '').split(' ').forEach(function (w) {
      if (line && line.length + 1 + w.length > n) { out.push(line); line = w; } else line = line ? line + ' ' + w : w;
    });
    if (line) out.push(line);
    return out;
  }
  function isOpen(x, y) { return x >= 0 && y >= 0 && x < 32 && y < 32 && visited[y * 32 + x] !== '.'; }

  // ------------------------------------------------------------------ password
  // The password the game would give you now (CalculatePassword, ported in metroid.js), in the game's letters.
  // KEEP adds it to a list (8 at most), NEW spells the same game another way (the game's shift byte). A tab since 0.59.
  var pwMsgT = 0;
  function drawPassword(p) {
    var cx = p.x + p.w / 2, y = p.y + 8;
    ctx.save(); ctx.beginPath(); ctx.rect(p.x + 1, p.y + 1, p.w - 2, p.h - 2); ctx.clip();
    G.textC(ctx, 'PASSWORD', cx, y, C.orange);
    var ly;
    if (!inGame || !items) {
      G.textC(ctx, 'IT SHOWS HERE', cx, y + 22, C.lgrey);
      G.textC(ctx, 'WHILE YOU PLAY', cx, y + 34, C.lgrey);
      ly = y + 56;
    } else {
      var pw = M.password(ram, items, shift), txt = M.pwText(pw.chars);
      pwCache = txt;
      var sc = p.w >= 230 ? 2 : 1;
      var rowW = 13 * 8 * sc, x0 = Math.round(cx - rowW / 2);
      for (var r = 0; r < 2; r++) {
        G.text(ctx, txt.substr(r * 12, 6), x0, y + 16 + r * 14 * sc, C.green, sc);
        G.text(ctx, txt.substr(r * 12 + 6, 6), x0 + 7 * 8 * sc, y + 16 + r * 14 * sc, C.green, sc);
      }
      var a = ram.area[0] & 15;
      var yy = y + 18 + 28 * sc;
      G.textC(ctx, 'RESUMES IN ' + (M.AREAS[a] || '?'), cx, yy, C.lgrey);
      if (got58()) G.textC(ctx, 'TOURIAN RESETS', cx, yy + 10, C.red);
      var by = yy + (got58() ? 22 : 14), bw = Math.min(72, Math.floor((p.w - 24) / 2));
      bigButton(pwMsgT > tickN ? 'KEPT' : 'KEEP', cx - bw - 4, by, bw, ROW, pwMsgT > tickN, function () {
        saved.unshift({ pw: pwCache, area: M.AREAS[a] || '', t: Date.now() });
        saved = saved.slice(0, 8); save('md.passwords', saved); pwMsgT = tickN + 30;
      });
      bigButton('NEW', cx + 4, by, bw, ROW, false, function () { shift = shift % 15 + 1; });
      ly = by + ROW + 8;
    }
    saved.forEach(function (s, i) {
      if (ly + 17 > p.y + p.h - 2) return;
      G.text(ctx, s.pw.substr(0, 6) + ' ' + s.pw.substr(6, 6), p.x + 4, ly, C.white);
      G.text(ctx, s.pw.substr(12, 6) + ' ' + s.pw.substr(18, 6), p.x + 4, ly + 9, C.white);
      G.textR(ctx, s.area.substr(0, 4), p.x + p.w - 4, ly, C.lgrey);
      var d = new Date(s.t); G.textR(ctx, pad(d.getHours(), 2) + ':' + pad(d.getMinutes(), 2), p.x + p.w - 4, ly + 9, C.grey);
      ly += 22;
    });
    ctx.restore();
  }
  function got58() { return !!M.collected(ram, items)[58]; }

  // ------------------------------------------------------------------ options
  // OPTIONS: save states, map, 3D. Longer than the pane on small screens, so it scrolls (drag); taps run on release.
  var optScroll = 0, optContentH = 0, optPane = null, slotArm = null, optMsg = '', optMsgT = 0, statesView = false;
  function drawOptions(p) {
    optPane = p;
    if (statesView && !RA) { drawStates(p); return; }
    if (optContentH && optScroll > Math.max(0, optContentH - p.h + 8)) optScroll = Math.max(0, optContentH - p.h + 8);   // the last draw's length
    ctx.save(); ctx.beginPath(); ctx.rect(p.x + 1, p.y + 1, p.w - 2, p.h - 2); ctx.clip();
    var x = p.x + 8, y0 = p.y + 8 - optScroll, y = y0;
    var vis = function (yy) { return yy > p.y && yy + 8 < p.y + p.h; };
    // --- save states
    var slots = [];
    if (DUAL && !RA) {                    // the Dual: one row opens the SAVE STATES page (DUAL PLAYBOOK 12-save-states.md)
      optionV(vis, 'SAVE STATES', '>', x, y, p.w, function () { statesView = true; slotArm = null; optScroll = 0; });
      mark('states', x - 4, y - 3, p.w - 8, ROW); y += ROW;
    } else {
      G.text(ctx, 'SAVE STATES', x, y, C.orange);
      if (optMsgT > tickN) G.textR(ctx, optMsg, x + p.w - 16, y, C.green);
      y += 14;
      if (DUAL && Native.slots) { try { slots = JSON.parse(Native.slots()); } catch (e) {} }
    }
    // 2x2 cards: screenshot, slot number + time, then big SAVE / LOAD buttons (one column on narrow panes)
    var cols = p.w >= 170 ? 2 : 1, gap = 6, cw = Math.floor((p.w - 16 - gap * (cols - 1)) / cols);
    var tw = cw - 4, th = Math.round(tw * 0.75), bh = Math.max(18, ROW), ch = th + 14 + bh + 8;
    slots.forEach(function (sl, i) {
      var cx = x - 4 + (i % cols) * (cw + gap), cy = y + Math.floor(i / cols) * (ch + gap);
      var d = sl.time ? new Date(sl.time) : null;
      var today = d && d.toDateString() === new Date().toDateString();
      var when = !d ? 'EMPTY' : today ? pad(d.getHours(), 2) + ':' + pad(d.getMinutes(), 2) : (d.getMonth() + 1) + '/' + d.getDate();
      if (d && cw >= 116) when = (d.getMonth() + 1) + '/' + d.getDate() + ' ' + pad(d.getHours(), 2) + ':' + pad(d.getMinutes(), 2);
      var armed = function (act) { return slotArm && slotArm.n === sl.n && slotArm.act === act && slotArm.until > tickN; };
      var hot = slotArm && slotArm.n === sl.n && slotArm.until > tickN;
      ctx.fillStyle = '#060a28'; ctx.fillRect(cx, cy, cw, ch);
      ctx.fillStyle = hot ? C.orange : C.navy;
      ctx.fillRect(cx, cy, cw, 1); ctx.fillRect(cx, cy + ch - 1, cw, 1); ctx.fillRect(cx, cy, 1, ch); ctx.fillRect(cx + cw - 1, cy, 1, ch);
      var im = sl.time ? slotThumb(sl) : null;
      if (im) ctx.drawImage(im, cx + 2, cy + 2, tw, th);
      else { ctx.fillStyle = '#000'; ctx.fillRect(cx + 2, cy + 2, tw, th); G.textC(ctx, sl.time ? '...' : 'EMPTY', cx + cw / 2, cy + 2 + th / 2 - 4, C.grey); }
      G.text(ctx, String(sl.n), cx + 4, cy + th + 5, C.orange);
      if (sl.time) G.textR(ctx, when, cx + cw - 3, cy + th + 5, C.white);
      var by = cy + th + 18, bw = sl.time ? Math.floor((cw - 10) / 2) : cw - 8;
      if (vis(by) && vis(by + bh - 8)) {
        bigButton(armed('save') ? 'SURE?' : 'SAVE', cx + 4, by, bw, bh, armed('save'), function () {
          if (sl.time && !armed('save')) { slotArm = { n: sl.n, act: 'save', until: tickN + 45 }; return; }
          slotArm = null; var ok = Native.saveSlot(sl.n); optMsg = ok ? 'SAVED ' + sl.n : 'FAILED'; optMsgT = tickN + 40;
        });
        if (sl.time) bigButton(armed('load') ? 'SURE?' : 'LOAD', cx + cw - 4 - bw, by, bw, bh, armed('load'), function () {
          if (!armed('load')) { slotArm = { n: sl.n, act: 'load', until: tickN + 45 }; return; }
          slotArm = null; var ok = Native.loadSlot(sl.n); optMsg = ok ? 'LOADED ' + sl.n : 'FAILED'; optMsgT = tickN + 40;
        });
      }
    });
    y += Math.ceil(slots.length / cols) * (ch + gap);
    y += 6;
    // --- map
    var mapY = y;
    G.text(ctx, 'MAP', x, y, C.orange); y += 14;
    optionV(vis, 'ALL ROOMS', opts.reveal ? 'ON' : 'OFF', x, y, p.w, function () { opts.reveal = !opts.reveal; save('md.opts', opts); }); y += ROW;
    optionV(vis, 'GUIDE', opts.guide ? 'ON' : 'OFF', x, y, p.w, function () { opts.guide = !opts.guide; save('md.opts', opts); }); y += ROW;
    optionV(vis, 'MAP ZOOM', opts.zoom === 'whole' ? 'WHOLE' : 'CLOSE', x, y, p.w, function () { opts.zoom = opts.zoom === 'whole' ? 'near' : 'whole'; mapPan.x = mapPan.y = 0; save('md.opts', opts); }); y += ROW;
    optionV(vis, 'ITEMS', opts.markers.toUpperCase(), x, y, p.w, function () {
      opts.markers = { explored: 'all', all: 'off', off: 'explored' }[opts.markers]; save('md.opts', opts);
    }); y += ROW;
    optionV(vis, confirmClear > tickN ? 'TAP AGAIN' : 'CLEAR MAP', '', x, y, p.w, function () {
      if (confirmClear > tickN) { for (var i = 0; i < 1024; i++) visited[i] = '.'; store.setItem('md.visited', visited.join('')); confirmClear = 0; }
      else confirmClear = tickN + 45;
    }); y += ROW;
    mark('maprows', x - 4, mapY - 3, p.w - 8, y - mapY);
    // --- 3D
    if (DUAL && Native.settings3d) {
      var s3 = {}; try { s3 = JSON.parse(Native.settings3d()); } catch (e) {}
      var set3 = function (k, v) { Native.set3d(k, String(v)); };
      y += 6; G.text(ctx, '3D VIEW', x, y, C.orange); y += 14;
      optionV(vis, '3D', s3.dev3d ? 'ON' : 'OFF', x, y, p.w, function () { set3('dev3d', !s3.dev3d); }); y += ROW;
      optionV(vis, 'CAMERA', String(s3.cam3d || 'tilt').toUpperCase(), x, y, p.w, function (d) {
        var l = ['tilt', 'diorama', 'side', 'low', 'far'], i = l.indexOf(s3.cam3d || 'tilt');
        set3('cam3d', l[(i + (d < 0 ? l.length - 1 : 1)) % l.length]); }); y += ROW;
      optionV(vis, 'DEPTH  - +', String(s3.depth3d || 16), x, y, p.w, function (d) {
        set3('depth3d', Math.max(4, Math.min(48, (s3.depth3d || 16) + (d < 0 ? -4 : 4)))); }); y += ROW;
      optionV(vis, 'FILL SCREEN', s3.wide3d !== false ? 'ON' : 'OFF', x, y, p.w, function () { set3('wide3d', !(s3.wide3d !== false)); }); y += ROW;
      optionV(vis, 'BORDERS', s3.border3d !== false ? 'ON' : 'OFF', x, y, p.w, function () { set3('border3d', !(s3.border3d !== false)); }); y += ROW;
      optionV(vis, 'BACKDROP', s3.cave3d !== false ? 'ON' : 'OFF', x, y, p.w, function () { set3('cave3d', !(s3.cave3d !== false)); }); y += ROW;
    }
    y += 6;
    if (RA) {
      y += 6; G.text(ctx, 'RETROARCH', x, y, C.orange); y += 14;
      var host = Native.raHost();
      if (Native.raSetHost) { optionV(vis, 'HOST', host.length > 16 ? host.substr(0, 16) : host, x, y, p.w, function () { Native.raSetHost(); }); y += ROW; }
      else { G.text(ctx, 'HOST', x, y, C.white); G.textR(ctx, host, x + p.w - 16, y, C.blue); y += 14; }
      if (Native.pickRom) { optionV(vis, 'CHANGE ROM', '', x, y, p.w, function () { Native.pickRom(); }); y += ROW; }
    }
    // --- the ending's cards (0.56): the last ending's, until it's signed (one missed in the credits isn't lost), and those signed
    if (lastEnd && !lastEnd.saved) { optionV(vis, 'END CARD', '>', x, y, p.w, function () { report = cardOf(lastEnd, true); cardAt = -1; }); y += ROW; }
    if (hall.length) { optionV(vis, 'SIGNED CARDS', String(hall.length), x, y, p.w, function () { cardAt = 0; }); y += ROW; }
    if (DUAL && !RA) { optionV(vis, 'APP TOUR', '', x, y, p.w, function () { tourBegin(); }); y += ROW; }       // 0.56: the Link tour again
    if (DUAL) { optionV(vis, RA ? 'RETROARCH MENU' : 'PAUSE GAME', '', x, y, p.w, function () { Native.menu(); }); y += ROW; }
    if (DUAL && Native.overlay && Native.overlay()) { optionV(vis, 'BACK TO GAME', '', x, y, p.w, function () { Native.close(); }); y += ROW; }
    else if (panelOn() && Native.panel) { optionV(vis, 'BACK TO GAME', '', x, y, p.w, function () { Native.panel(false); }); if (vis(y + ((ROW - 14) >> 1))) mark('back', x - 4, y - 3, p.w - 8, ROW); y += ROW; }
    G.text(ctx, (RA ? 'METROID LINK ' : 'METROID DUAL ') + (DUAL ? Native.version() : ''), x, y + 4, C.grey);
    y += 16;
    optContentH = y - y0;
    ctx.restore();
    // scroll bar
    var maxS = Math.max(0, optContentH - p.h + 8);
    if (optScroll > maxS) optScroll = maxS;
    if (maxS > 0) {
      var th = Math.max(12, (p.h - 4) * (p.h - 4) / (optContentH + 8)), ty = p.y + 2 + (p.h - 4 - th) * optScroll / maxS;
      ctx.fillStyle = C.navy; ctx.fillRect(p.x + p.w - 4, p.y + 2, 2, p.h - 4);
      ctx.fillStyle = C.blue; ctx.fillRect(p.x + p.w - 4, Math.round(ty), 2, Math.round(th));
    }
  }
  // An option row: the band y-3 .. y-3+ROW is its touch target, the words centred in it
  function optionV(vis, label, value, x, y, w, fn) {
    var ty = y + ((ROW - 14) >> 1);
    if (vis(ty)) option(label, value, x, y, w, fn); else { G.text(ctx, label, x, ty, C.white); if (value) G.textR(ctx, value, x + w - 16, ty, C.blue); }
  }
  function option(label, value, x, y, w, fn) {
    var ty = y + ((ROW - 14) >> 1);
    G.text(ctx, label, x, ty, C.white);
    if (value) G.textR(ctx, value, x + w - 16, ty, C.blue);
    buttons.push({ x: x - 4, y: y - 3, w: w - 8, h: ROW, fn: fn, label: label });
  }
  function bigButton(label, x, y, w, h, hot, fn) {
    ctx.fillStyle = hot ? '#3a1800' : C.navy; ctx.fillRect(x, y, w, h);
    ctx.fillStyle = hot ? C.orange : C.blue; ctx.fillRect(x, y, w, 1); ctx.fillRect(x, y + h - 1, w, 1);
    G.textC(ctx, label, x + w / 2, y + Math.floor((h - 7) / 2), C.white);
    buttons.push({ x: x, y: y, w: w, h: h, fn: fn, label: label });
  }
  // save-state screenshots, cached by slot + save time so a fresh save reloads its picture
  var thumbCache = {};
  function slotThumb(sl) {
    var k = sl.n + ':' + sl.time, c = thumbCache[k];
    if (c !== undefined) return c;
    thumbCache[k] = null;
    var url = DUAL && Native.thumb ? Native.thumb(sl.n) : '';
    if (url) { var img = new Image(); img.onload = function () { thumbCache[k] = img; draw(); }; img.src = url; }
    return null;
  }
  function button(label, x, y, w, fn) {
    ctx.fillStyle = C.navy; ctx.fillRect(x, y - 3, w, 13);
    ctx.fillStyle = C.blue; ctx.fillRect(x, y - 3, w, 1); ctx.fillRect(x, y + 9, w, 1);
    G.textC(ctx, label, x + w / 2, y, C.white);
    buttons.push({ x: x, y: y - 3, w: w, h: 13, fn: fn });
  }

  // ------------------------------------------------------------------ tabs
  var TAB_NAMES = { status: 'STATUS', map: 'MAP', password: 'PASSWORD', options: 'OPTIONS' };
  var TAB_SHORT = { password: 'PASS' };          // four tabs on a small Link screen: PASSWORD doesn't fit (0.59)
  // SAVE STATES in the Dual: four cards that fit the pane (2x2; one row on a pane over 3:1, one column on a narrow portrait one),
  // each with its picture, SLOT n, the date, SAVE and LOAD; the same rules as the pause menu. BACK returns to OPTIONS.
  var MONTHS = ['JAN', 'FEB', 'MAR', 'APR', 'MAY', 'JUN', 'JUL', 'AUG', 'SEP', 'OCT', 'NOV', 'DEC'];
  function when(t) {
    if (!t) return 'EMPTY';
    var d = new Date(t), now = new Date(), yd = new Date(now.getTime() - 864e5), hm = d.getHours() + ':' + pad(d.getMinutes(), 2);
    if (d.toDateString() === now.toDateString()) return 'TODAY ' + hm;
    if (d.toDateString() === yd.toDateString()) return 'YESTERDAY ' + hm;
    return MONTHS[d.getMonth()] + ' ' + d.getDate() + ' ' + hm;
  }

  // One card's picture and words. Wide cards put the picture left of SLOT n, the date (on two rows if need be) and the buttons;
  // others put the picture on top; very narrow ones lay SLOT n and the date over the picture. The picture keeps the NES frame's
  // 4:3; a used slot without one shows the game's logo, dimmed (never a blank box). Returns where the two buttons go.
  function cardBody(x, y, cw, ch, n, t, im, bh, focus) {
    var date = when(t), sp = date.lastIndexOf(' '), day = date.substr(0, sp), hm = date.substr(sp + 1), px, py, pw, ph;
    var dc = t ? C.white : C.lgrey, sc = focus ? C.orange : C.lgrey, BTNS = 92;      // two buttons of SURE? and their gap
    var picture = function () {
      if (ph < 8 || pw < 8) return;
      ctx.fillStyle = '#000'; ctx.fillRect(px, py, pw, ph);
      if (im) { ctx.drawImage(im, px, py, pw, ph); return; }
      var col = t ? G.css(0x17) : C.grey, cx = px + pw / 2, cy = py + ph / 2;
      if (!t) G.textC(ctx, 'EMPTY', cx, cy - 4, col);
      else if (pw >= 60) G.textC(ctx, 'METROID', cx, cy - 4, col);
      else { G.textC(ctx, 'MET', cx, cy - 9, col); G.textC(ctx, 'ROID', cx, cy + 1, col); }        // the logo on two rows in a small picture
    };
    var maxPw = Math.round((ch - 6) * 4 / 3), whole = Math.max(92, Math.max(6, date.length) * 8 + 6), split = Math.max(BTNS, Math.max(6, day.length, hm.length) * 8 + 6);
    var pw1 = Math.min(maxPw, cw - 9 - whole), pw2 = Math.min(maxPw, cw - 9 - split);
    if (cw >= ch * 1.6 && (pw1 >= 40 || pw2 >= 40)) {                       // picture left, words and buttons right
      var two = pw1 >= 40 || !t; pw = two ? pw1 : pw2; ph = Math.round(pw * 3 / 4); px = x + 3; py = y + Math.round((ch - ph) / 2); picture();
      var tx = px + pw + 6;
      G.text(ctx, 'SLOT ' + n, tx, y + 4, sc);
      if (two) G.text(ctx, date, tx, y + 14, dc); else { G.text(ctx, day, tx, y + 14, dc); G.text(ctx, hm, tx, y + 24, dc); }
      return { bx: tx, bw: x + cw - 3 - tx, by: y + ch - 3 - bh };
    }
    var room = Math.floor((cw - 8) / 8);
    if (cw >= 84) {                                                          // picture on top, then SLOT n and the date
      var lines = 6 + 1 + date.length <= room ? 1 : date.length <= room ? 2 : 3;
      ph = Math.max(0, ch - 3 - lines * 10 - bh - 6); pw = Math.round(ph * 4 / 3);
      if (pw > cw - 6) { pw = cw - 6; ph = Math.round(pw * 3 / 4); }
      px = x + Math.round((cw - pw) / 2); py = y + 3; picture();
      var ty = py + ph + 3;
      G.text(ctx, 'SLOT ' + n, x + 4, ty, sc);
      if (lines === 1) G.textR(ctx, date, x + cw - 4, ty, dc);
      else if (lines === 2) G.text(ctx, date, x + 4, ty + 10, dc);
      else { G.text(ctx, day, x + 4, ty + 10, dc); G.text(ctx, hm, x + 4, ty + 20, dc); }
      return { bx: x + 3, bw: cw - 6, by: y + ch - 3 - bh };
    }
    var ah = ch - bh - 9;                                                    // very narrow: the words over the picture
    pw = Math.min(cw - 6, Math.round(ah * 4 / 3)); ph = Math.round(pw * 3 / 4); px = x + Math.round((cw - pw) / 2); py = y + 3 + Math.round((ah - ph) / 2); picture();
    var band = function (s, yy, col) { ctx.fillStyle = 'rgba(0,0,0,0.75)'; ctx.fillRect(x + 2, yy - 1, cw - 4, 10); G.textR(ctx, s, x + cw - 4, yy, col); };
    ctx.fillStyle = 'rgba(0,0,0,0.75)'; ctx.fillRect(x + 2, y + 3, cw - 4, 10); G.text(ctx, 'SLOT ' + n, x + 4, y + 4, sc);
    if (t) { if (date.length <= room) band(date, y + 3 + ah - 9, dc); else { band(day, y + 3 + ah - 19, dc); band(hm, y + 3 + ah - 9, dc); } }
    return { bx: x + 3, bw: cw - 6, by: y + ch - 3 - bh };
  }
  function drawStates(p) {
    var slots = []; try { slots = JSON.parse(Native.slots()); } catch (e) {}
    var armedOf = function (n, act) { return slotArm && slotArm.n === n && slotArm.act === act && slotArm.until > tickN; };
    if (slotArm && slotArm.until <= tickN) slotArm = null;
    var x = p.x + 4, y = p.y + 4, w = p.w - 8, gap = 4;
    G.text(ctx, 'SAVE STATES', x + 2, y + 2, C.orange); y += 14;
    var line = slotArm ? (slotArm.act === 'save' ? 'TAP AGAIN TO SAVE OVER SLOT ' + slotArm.n + '.' : 'TAP AGAIN TO LOAD SLOT ' + slotArm.n + '. PLAY SINCE THEN IS LOST.')
                       : optMsgT > tickN ? optMsg : '';
    var maxc = Math.floor(w / 8), lines = [], cur = '';
    line.split(' ').forEach(function (wd) { if (!wd) return; if (cur && (cur + ' ' + wd).length > maxc) { lines.push(cur); cur = wd; } else cur = cur ? cur + ' ' + wd : wd; });
    if (cur) lines.push(cur);
    var bh = ROW, backH = ROW, lineH = 2 + 10 * Math.ceil('TAP AGAIN TO LOAD SLOT 1. PLAY SINCE THEN IS LOST.'.length / Math.max(1, maxc - 3)), bottom = p.y + p.h - 4 - backH - 2 - lineH, ah = bottom - y;
    var c = w / Math.max(1, ah) > 3 ? 4 : p.w / p.h < 0.8 ? 1 : 2, R = 4 / c;
    var cw = Math.floor((w - gap * (c - 1)) / c), ch = Math.floor((ah - gap * (R - 1)) / R);
    [0, 1, 2, 3].forEach(function (i) {             // a function per card: its buttons keep their own slot
      var sl = slots[i] || { n: i + 1, time: 0 }, n = sl.n, cx = x + (i % c) * (cw + gap), cy = y + Math.floor(i / c) * (ch + gap), hot = slotArm && slotArm.n === n && slotArm.until > tickN;
      ctx.fillStyle = '#060a28'; ctx.fillRect(cx, cy, cw, ch);
      ctx.fillStyle = hot ? C.orange : C.navy;
      ctx.fillRect(cx, cy, cw, 1); ctx.fillRect(cx, cy + ch - 1, cw, 1); ctx.fillRect(cx, cy, 1, ch); ctx.fillRect(cx + cw - 1, cy, 1, ch);
      var place = cardBody(cx, cy, cw, ch, n, sl.time, sl.time ? slotThumb(sl) : null, bh, hot);
      var bx0 = place.bx, bw = Math.floor((place.bw - 4) / 2), by = place.by;
      ['save', 'load'].forEach(function (act, j) {
        var on = armedOf(n, act), off = act === 'load' && !sl.time, bx = bx0 + j * (bw + 4);
        ctx.fillStyle = on ? '#3a1800' : off ? '#05081e' : C.navy; ctx.fillRect(bx, by, bw, bh);
        ctx.fillStyle = on ? C.orange : off ? '#141a40' : C.blue; ctx.fillRect(bx, by, bw, 1); ctx.fillRect(bx, by + bh - 1, bw, 1);
        G.textC(ctx, on ? 'SURE?' : act.toUpperCase(), bx + bw / 2, by + Math.floor((bh - 7) / 2), on ? C.orange : off ? C.grey : C.white);
        buttons.push({ x: bx, y: by, w: bw, h: bh, fn: function () {
          if (off) return;
          if ((act === 'load' || sl.time) && !armedOf(n, act)) { slotArm = { n: n, act: act, until: tickN + 45 }; optMsgT = 0; return; }     // 45 ticks of 66 ms
          slotArm = null;
          var ok = act === 'save' ? Native.saveSlot(n) : Native.loadSlot(n);
          optMsg = ok ? (act === 'save' ? 'SAVED TO SLOT ' : 'LOADED SLOT ') + n : act === 'save' ? 'SAVE FAILED' : 'LOAD FAILED'; optMsgT = tickN + 45;
          if (act === 'save') delete thumbCache[n + ':' + sl.time];
        } });
      });
    });
    lines.forEach(function (l, k) { G.textC(ctx, l, p.x + p.w / 2, bottom + 2 + k * 10, slotArm ? C.orange : optMsg.indexOf('FAILED') >= 0 ? C.red : C.green); });
    var bw2 = Math.min(96, w), bx2 = Math.round(p.x + (p.w - bw2) / 2), by2 = p.y + p.h - 4 - backH;
    ctx.fillStyle = C.navy; ctx.fillRect(bx2, by2, bw2, backH);
    ctx.fillStyle = C.blue; ctx.fillRect(bx2, by2, bw2, 1); ctx.fillRect(bx2, by2 + backH - 1, bw2, 1);
    G.textC(ctx, 'BACK', bx2 + bw2 / 2, by2 + Math.floor((backH - 7) / 2), C.white);
    buttons.push({ x: bx2, y: by2, w: bw2, h: backH, fn: function () { slotArm = null; statesView = false; } });
  }

  function drawTabs() {
    var y = layout.tabY, w = Math.floor(W / tabs.length);
    ctx.fillStyle = C.navy; ctx.fillRect(0, y, W, 1);
    mark('tabs', 0, y, W, H - y);
    tabs.forEach(function (t, i) {
      var sel = t === tab, x = i * w;
      if (sel) { ctx.fillStyle = '#0c1450'; ctx.fillRect(x, y + 1, w, H - y - 1); ctx.fillStyle = C.orange; ctx.fillRect(x + 4, H - 2, w - 8, 1); }
      var name = TAB_NAMES[t];
      if (name.length * 8 > w - 4) name = TAB_SHORT[t] && TAB_SHORT[t].length * 8 <= w - 4 ? TAB_SHORT[t] : name.substr(0, Math.floor((w - 4) / 8));
      G.textC(ctx, name, x + w / 2, y + Math.floor((H - y - 7) / 2), sel ? C.white : C.lgrey);
      buttons.push({ x: x, y: y, w: w, h: H - y, fn: function () { tab = t; statesView = false; slotArm = null; } });
      mark('tab_' + t, x, y, w, H - y);
    });
  }

  var optDrag = null;
  function inOptions(x, y) { var p = optPane; return tab === 'options' && p && x >= p.x && x < p.x + p.w && y >= p.y && y < p.y + p.h; }
  function tapAt(x, y) {
    for (var i = buttons.length - 1; i >= 0; i--) {
      var b = buttons[i];
      if (x >= b.x && x < b.x + b.w && y >= b.y && y < b.y + b.h) { b.fn(x - b.x < b.w / 3 ? -1 : 1); draw(); return; }
    }
  }
  cv.addEventListener('pointermove', function (e) {
    if (!optDrag) return;
    var y = pageXY(e)[1], dy = y - optDrag.y;
    if (Math.abs(dy) > 4) optDrag.moved = true;
    if (optDrag.moved) { optScroll = Math.max(0, optDrag.s - dy); draw(); }
  });
  function inMap(x, y) { var b = mapBox; return b && x >= b.x && x < b.x + b.w && y >= b.y && y < b.y + b.h; }
  cv.addEventListener('pointermove', function (e) {
    if (!mapDrag || e.pointerId !== mapDrag.id) return;
    var q = pageXY(e), x = q[0], y = q[1], dx = x - mapDrag.x, dy = y - mapDrag.y;
    if (!mapDrag.moved && Math.abs(dx) + Math.abs(dy) > 5) mapDrag.moved = true;
    if (mapDrag.moved && mapDrag.near) { mapPan.x = mapDrag.px + dx; mapPan.y = mapDrag.py + dy; draw(); }
  });
  cv.addEventListener('pointerup', function (e) {
    if (mapDrag && e.pointerId === mapDrag.id) { var md = mapDrag; mapDrag = null; if (!md.moved) { toggleZoom(); draw(); } return; }
    if (!optDrag) return;
    var d = optDrag; optDrag = null;
    if (!d.moved) { var q = pageXY(e); tapAt(q[0], q[1]); }
  });
  cv.addEventListener('pointerdown', function (e) {
    var q = pageXY(e), x = q[0], y = q[1];
    if (tourShown) { tapAt(x, y); return; }                  // the tour's card takes every tap: no drags under it
    if (!report && cardAt < 0 && inOptions(x, y)) { optDrag = { y: y, s: optScroll, moved: false }; return; }
    if (!report && cardAt < 0 && inMap(x, y)) {
      mapDrag = { id: e.pointerId, x: x, y: y, px: mapPan.x, py: mapPan.y, moved: false, near: mapBox.near };
      try { cv.setPointerCapture(e.pointerId); } catch (err) {}
      return;
    }
    for (var i = buttons.length - 1; i >= 0; i--) {
      var b = buttons[i];
      if (x >= b.x && x < b.x + b.w && y >= b.y && y < b.y + b.h) { b.fn(x - b.x < b.w / 3 ? -1 : 1); draw(); return; }
    }
  });

  // ------------------------------------------------------------------ the Link screen's app tour (0.56, Dual Playbook 14; Metroid Fusion Dual 0.12's)
  // Starts by itself once a game has played calmly for 3 s with this page in view (in a room, not paused, no ending, no card up),
  // the first time; APP TOUR in OPTIONS shows it again. Each step shows its tab, frames the part it's about in gold (recorded by
  // mark() as the page draws it), dims the rest and says what the part does. The game keeps running: the pause menu, the ending,
  // a card or the title hides the tour, which comes back at the same step. At the end the player's tab and scroll come back.
  // Metroid Dual only (DUAL && !RA): in Metroid Link mark() keeps nothing and nothing of it is drawn. Seen mark: 'md.tour' (the
  // launcher's is 'md.menuTour'; the two pages share the file:// origin). Words in the game's capitals.
  var TOUR_OK = DUAL && !RA, TOUR_KEY = 'md.tour', TOUR_CALM = 45;
  var tourBox = {}, tourStep = -1, tourAsked = false, tourCalm = 0, tourShown = false, tourCard = null, tourSaved = null;
  function mark(k, x, y, w, h) { if (TOUR_OK) tourBox[k] = { x: x, y: y, w: w, h: h }; }
  function tourSeen() { try { return !!store.getItem(TOUR_KEY); } catch (e) { return false; } }
  function tourMark() { try { store.setItem(TOUR_KEY, '1'); } catch (e) {} }
  function nativePaused() { return !!(Native.paused && Native.paused()); }
  function tourCalmNow() {
    return TOUR_OK && !!ram && !!rom && inGame && ram.mode[1] === 3 && ram.ending[0] !== 1 && !report && cardAt < 0 && !nativePaused()
      && !(Native.visible && !Native.visible());
  }
  function tourLive() {
    return TOUR_OK && tourStep >= 0 && !!ram && !!rom && inGame && ram.ending[0] !== 1 && !report && cardAt < 0 && !nativePaused();
  }
  function tourTick() {
    if (!TOUR_OK) return;
    tourCalm = tourCalmNow() ? tourCalm + 1 : 0;
    if (tourStep < 0 && !tourAsked && tourCalm >= TOUR_CALM && !tourSeen()) { tourAsked = true; tourBegin(); }
  }
  function tourBegin() { tourSaved = { tab: tab, scroll: optScroll, states: statesView }; tourStep = 0; optScroll = 0; statesView = false; }
  function tourEnd(seen) {
    tourStep = -1;
    if (tourSaved) { if (tabs.indexOf(tourSaved.tab) >= 0) tab = tourSaved.tab; optScroll = tourSaved.scroll; statesView = tourSaved.states; tourSaved = null; }
    if (seen) tourMark();
  }
  /** [id, title, words, tab, parts] for each step, from the layout and what the page has: the first part that leaves room for the card is framed */
  function tourSteps() {
    var st = layout.small ? 'status' : 'map';
    var s = [['tabs', 'THE LINK SCREEN', 'THIS SCREEN FOLLOWS THE GAME AS YOU PLAY. TAP THE TABS AT THE BOTTOM TO SWITCH. THE GAME KEEPS RUNNING DURING THE TOUR.', 'map', ['tabs']]];
    s.push(['status', 'SAMUS', 'HER ENERGY AND TANKS, MISSILES AND GEAR, READ FROM THE GAME. EACH PIECE OF GEAR LIGHTS UP ONCE SHE HAS IT.', st, ['status', 'tab_status']]);
    s.push(['progress', 'PROGRESS', 'KRAID, RIDLEY AND MOTHER BRAIN, THE TANKS FOUND, THE PLAY TIME AND WHICH ENDING THAT TIME WOULD GIVE.', st, ['progress', 'tab_status']]);
    s.push(['map', 'THE MAP', 'EVERY ROOM YOU VISIT IS DRAWN AS YOU GO. SAMUS IS THE BLINKING SQUARE. TAP THE MAP FOR THE WHOLE MAP, AND DRAG THE CLOSE-UP TO LOOK AROUND.', 'map', ['map', 'tab_map']]);
    if (opts.guide) s.push(['next', 'NEXT', 'TAP IT TO SEE WHERE TO GO NEXT AND WHICH WAY, WITH A DOTTED LINE ON THE MAP. EACH NEW STEP HIDES AGAIN. TURN GUIDE OFF IN OPTIONS TO FIND YOUR OWN WAY.', 'map', ['next', 'map']]);
    s.push(['states', 'SAVE STATES', 'FOUR SLOTS, EACH WITH A PICTURE. TAP SAVE OR LOAD, THEN TAP IT AGAIN TO DO IT.', 'options', ['states', 'tab_options']]);
    s.push(['options', 'OPTIONS', 'THE MAP OPTIONS, THE 3D VIEW, PAUSE GAME AND APP TOUR, WHICH SHOWS THIS TOUR AGAIN. DRAG THE LIST TO SCROLL IT.', 'options', ['maprows', 'tab_options']]);
    if (panelOn()) s.push(['panel', 'THE PANEL', 'THE ARROW ON THE GAME\'S RIGHT EDGE SLIDES THIS PANEL IN AND OUT, AS DOES THE LINK PANEL BUTTON. BACK TO GAME SHUTS IT TOO.', 'options', ['back', 'tab_options']]);
    return s;
  }
  /** Before anything is drawn: the step's tab (not saved) */
  function tourApply() {
    if (!tourLive()) return;
    var st = tourSteps()[tourStep];
    if (!st) { tourEnd(true); return; }
    if (tabs.indexOf(st[3]) >= 0) tab = st[3];
    if (st[3] === 'options') { optScroll = st[0] === 'panel' ? 1e6 : 0; statesView = false; }   // the panel's step: the list's end, BACK TO GAME
  }
  function tourGo(n) { var N = tourSteps().length; if (n < 0) tourEnd(false); else if (n >= N) tourEnd(true); else tourStep = n; }
  function tourWrap(s, w) {                     // lines of at most w pixels (8 a letter); a longer word is cut
    var n = Math.max(1, Math.floor(w / 8)), lines = [''];
    String(s).split(' ').forEach(function (wd) {
      if (wd.length > n) wd = wd.substr(0, n);
      var t = lines[lines.length - 1];
      if (t && (t + ' ' + wd).length > n) lines.push(wd); else lines[lines.length - 1] = t ? t + ' ' + wd : wd;
    });
    return lines;
  }
  var TOUR_LH = 10;
  function tourH(lines, bh) { return 18 + lines.length * TOUR_LH + 4 + bh + 6; }
  /** Where the card goes round part p (null: the middle): the bigger space above or below, else the other, else beside, the wider side first */
  function tourPlace(p, words, bh) {
    var cw = Math.min(W - 16, 256), lines = tourWrap(words, cw - 20), ch = tourH(lines, bh);
    if (!p) return { x: (W - cw) >> 1, y: Math.max(2, (H - ch) >> 1), w: cw, h: ch, lines: lines, where: 'middle' };
    var above = p.y - 4 - 2, below = H - (p.y + p.h + 4) - 2, fa = above >= ch + 2, fb = below >= ch + 2;
    if (fa && (above >= below || !fb)) return { x: (W - cw) >> 1, y: Math.max(2, Math.min(Math.round((p.y - 4 - ch) / 2), p.y - 6 - ch)), w: cw, h: ch, lines: lines, where: 'above' };
    if (fb) { var top = p.y + p.h + 4; return { x: (W - cw) >> 1, y: Math.max(top + 2, Math.min(top + Math.round((H - top - ch) / 2), H - 2 - ch)), w: cw, h: ch, lines: lines, where: 'below' }; }
    var left = p.x - 6, right = W - (p.x + p.w + 4) - 2, side = right >= left ? 'right' : 'left', room = Math.min(256, (side === 'right' ? right : left) - 2);
    if (room < 120) return null;
    lines = tourWrap(words, room - 20); ch = tourH(lines, bh);
    if (ch > H - 4) return null;
    return { x: side === 'right' ? p.x + p.w + 6 : p.x - 6 - room, y: Math.max(2, Math.min(H - 2 - ch, Math.round(p.y + p.h / 2 - ch / 2))), w: room, h: ch, lines: lines, where: side };
  }
  function tourPart(k) {
    var b = tourBox[k]; if (!b) return null;
    var x0 = Math.max(3, b.x), y0 = Math.max(3, b.y), x1 = Math.min(W - 3, b.x + b.w), y1 = Math.min(H - 3, b.y + b.h);
    return x1 > x0 && y1 > y0 ? { x: x0, y: y0, w: x1 - x0, h: y1 - y0, key: k } : null;
  }
  /** Last in the draw: the dim, the frame, the catch-all, the card, its buttons */
  function drawTour() {
    var steps = tourSteps(), st = steps[tourStep];
    if (!st) return;
    var bh = Math.max(13, Math.min(ROW, 20)), part = null, card = null;
    for (var i = 0; i < st[4].length && !card; i++) { part = tourPart(st[4][i]); if (part) card = tourPlace(part, st[2], bh); }
    if (!card) { part = null; card = tourPlace(null, st[2], bh); }        // a part not drawn: the card in the middle
    ctx.fillStyle = 'rgba(0,0,0,0.6)';
    if (part) {
      var hx = part.x - 3, hy = part.y - 3, hw = part.w + 6, hh = part.h + 6;
      ctx.fillRect(0, 0, W, hy); ctx.fillRect(0, hy + hh, W, H - hy - hh); ctx.fillRect(0, hy, hx, hh); ctx.fillRect(hx + hw, hy, W - hx - hw, hh);
      ctx.fillStyle = '#ffd23c';                                    // 2 px of gold just outside the part, inside the 3 px clamp
      ctx.fillRect(part.x - 3, part.y - 3, part.w + 6, 2); ctx.fillRect(part.x - 3, part.y + part.h + 1, part.w + 6, 2);
      ctx.fillRect(part.x - 3, part.y - 1, 2, part.h + 2); ctx.fillRect(part.x + part.w + 1, part.y - 1, 2, part.h + 2);
    } else ctx.fillRect(0, 0, W, H);
    buttons.push({ x: 0, y: 0, w: W, h: H, fn: function () {}, label: 'TOUR' });      // the catch-all, before the card's buttons
    ctx.fillStyle = '#060a28'; ctx.fillRect(card.x, card.y, card.w, card.h);
    ctx.fillStyle = C.blue; ctx.fillRect(card.x, card.y, card.w, 1); ctx.fillRect(card.x, card.y + card.h - 1, card.w, 1);
    ctx.fillRect(card.x, card.y, 1, card.h); ctx.fillRect(card.x + card.w - 1, card.y, 1, card.h);
    G.text(ctx, st[1], card.x + 10, card.y + 6, C.yellow);
    G.textR(ctx, (tourStep + 1) + '/' + steps.length, card.x + card.w - 10, card.y + 6, C.lgrey);
    card.lines.forEach(function (l, j) { G.text(ctx, l, card.x + 10, card.y + 18 + j * TOUR_LH, C.white); });
    var bw = 48, by = card.y + card.h - 6 - bh, first = tourStep === 0, last = tourStep === steps.length - 1;
    var bs = [{ x: card.x + 7, label: first ? 'SKIP' : 'BACK', fn: function () { if (first) tourEnd(true); else tourGo(tourStep - 1); } },
              { x: card.x + card.w - 7 - bw, label: last ? 'DONE' : 'NEXT', fn: function () { tourGo(tourStep + 1); } }];
    bs.forEach(function (b, j) {
      ctx.fillStyle = j ? '#ffd23c' : C.blue; ctx.fillRect(b.x, by, bw, bh);
      ctx.fillStyle = j ? '#3a2800' : C.navy; ctx.fillRect(b.x + 1, by + 1, bw - 2, bh - 2);
      G.textC(ctx, b.label, b.x + bw / 2, by + Math.floor((bh - 7) / 2), j ? C.yellow : C.white);
      buttons.push({ x: b.x, y: by, w: bw, h: bh, fn: b.fn, label: 'TOUR ' + b.label });
    });
    tourShown = true;
    tourCard = { step: tourStep, id: st[0], title: st[1], words: st[2], lines: card.lines, tab: tab, frame: part, part: part ? part.key : null,
                 card: { x: card.x, y: card.y, w: card.w, h: card.h }, where: card.where, buttons: bs.map(function (b) { return { x: b.x, y: by, w: bw, h: bh, label: b.label }; }) };
  }
  // test hooks (Dual Playbook 14 "Test hooks")
  window._linkTour = function () { return { live: tourLive(), shown: tourShown, card: tourShown ? tourCard : null, step: tourStep, calm: tourCalm, seen: tourSeen(),
    tab: tab, steps: tourSteps().map(function (s) { return [s[0], s[1], s[2], s[3], s[4]]; }), parts: tourBox, W: W, H: H }; };
  window._linkTourGo = function (n) { if (n < 0) tourEnd(false); else { if (tourStep < 0) tourBegin(); tourGo(n); } draw(); };
  window._linkTourReset = function () { try { store.removeItem(TOUR_KEY); } catch (e) {} tourAsked = false; tourCalm = 0; };
  // tests: the page's size, its buttons, a tap in page pixels, the cards
  window.__md = { size: function () { return [W, H]; }, layout: function () { return layout; }, tab: function () { return tab; },
    setTab: function (t) { tab = t; draw(); }, tap: function (x, y) { tapAt(x, y); draw(); }, scroll: function (d) { optScroll = Math.max(0, optScroll + d); draw(); },
    buttons: function () { return buttons.map(function (b) { return { x: b.x, y: b.y, w: b.w, h: b.h, label: b.label || '' }; }); },
    cards: function () { return { report: report ? { manual: !!report.manual, saved: !!report.saved, inked: !!report.inked, date: report.date } : null,
      closed: reportClosed, sig: sigBox, lastEnd: lastEnd, hall: hall.length, cardAt: cardAt }; },
    sign: function () { if (sigBox) { sigPlot(sigBox.x + 10, sigBox.y + 10, sigBox.x + 40, sigBox.y + 30); draw(); } },
    next: function () { return { tap: NEXT_TAP, shown: nextShown }; } };
  resize();
  loadRom();
  setInterval(tick, 66);
})();
