/* menu.js - launcher and pause menu for Metroid Dual. Talks to MainActivity.Host (window.Host).
 * Drawn at NES resolution in the game's own font, styled after its title and password screens. */
(function () {
  'use strict';
  var G = NesGfx;
  var H0 = window.Host || {   // browser preview stub
    info: function () { return JSON.stringify({ version: 'dev', mode: 'launcher', rom: { present: false }, auto: false, settings: {}, slots: [], screens: {} }); },
    font: function () { return ''; }, binds: function () { return '[]'; }
  };
  var cv = document.getElementById('c'), ctx = cv.getContext('2d');
  var W = 256, H = 240, hidden = false, info = {}, page = 'main', sel = 0, scroll = 0, rows = [], tick = 0, toastMsg = '', toastT = 0;
  var thumbs = {}, binds = [], waiting = -1, confirm = null, devTime = 30;
  var touch = false;     // the last input was a finger: rows at least 48 dp apart, no button prompts
  var C = { white: G.css(0x30), blue: G.css(0x21), dblue: G.css(0x01), navy: G.css(0x02), orange: G.css(0x27), red: G.css(0x16),
            grey: G.css(0x00), lgrey: G.css(0x10), green: G.css(0x2A), yellow: G.css(0x28) };
  // Palette names as the FCEUmm core lists them, shortened to fit
  var PAL_NAMES = { 'default': 'DEFAULT', asqrealc: "ASQ'S REAL", 'restored-wii-vc': 'WII VC RESTORED', 'wii-vc': 'WII VC', rgb: 'RGB PPU',
    'yuv-v3': 'FBX YUV-V3', 'unsaturated-final': 'FBX UNSATURATED', 'sony-cxa2025as-us': 'SONY CXA2025AS', 'bmf-final2': 'BMF FINAL 2',
    'bmf-final3': 'BMF FINAL 3', 'smooth-fbx': 'FBX SMOOTH', 'composite-direct-fbx': 'FBX COMPOSITE', 'pvm-style-d93-fbx': 'FBX PVM D93',
    'ntsc-hardware-fbx': 'FBX NTSC', 'nes-classic-fbx-fs': 'NES CLASSIC', nescap: 'NESCAP', wavebeam: 'WAVEBEAM', 'digital-prime-fbx': 'FBX DIGITAL PRIME' };
  // One line on the selected row, under the list. Keys: label, or page:label where a label means different things.
  var HELP = {
    'RESUME': 'BACK TO THE GAME', 'SAVE STATES': 'SAVE OR LOAD THE GAME IN ONE OF 4 SLOTS', 'LOAD STATE': 'START FROM ONE OF YOUR 4 SAVE STATES',
    'UNDO LOAD': 'BACK TO WHERE YOU WERE BEFORE THE LAST LOAD', 'LINK SCREEN': 'SHOW THE LINK: STATUS, MAP AND SAVES',
    'SETTINGS': 'DISPLAY, SCREENS, 3D, CONTROLS AND MORE', 'RESET': 'RESTART THE GAME AS IF SWITCHED OFF AND ON',
    'QUIT TO TITLE': 'KEEP YOUR PLACE AND GO BACK TO THE LAUNCHER', 'CONTINUE': 'CARRY ON FROM WHERE YOU LEFT OFF',
    'NEW GAME': 'START FROM THE BEGINNING', 'START': 'START FROM THE BEGINNING', 'SELECT ROM': 'PICK YOUR METROID (USA) ROM FILE',
    'CHANGE ROM': 'PICK ANOTHER METROID (USA) ROM FILE', 'EXIT': 'CLOSE METROID DUAL',
    'settings:DISPLAY': 'PICTURE SHAPE, SCALING AND COLORS', 'settings:SCREENS': 'WHERE THE GAME AND THE LINK GO',
    'settings:3D VIEW': 'THE GAME REBUILT IN 3D, AND HOW IT LOOKS', 'settings:CONTROLS': 'TOUCH PAD AND CONTROLLER BUTTONS',
    'settings:SOUND': 'GAME SOUND AND MENU MUSIC', 'settings:GAMEPLAY': 'HOW THE GAME RUNS', 'settings:SYSTEM': 'ROM, LAUNCHER AND VERSION',
    'SHAPE': '4:3 AS A TV SHOWED IT, SQUARE PIXELS, OR STRETCHED TO FILL', 'INTEGER SCALE': 'WHOLE-NUMBER SIZES ONLY: EVEN PIXELS, SMALLER PICTURE',
    'COLORS': 'WHICH NES COLOR PALETTE TO USE', 'display:BORDERS': "FRAMES IN THE AREA'S STYLE BESIDE THE PICTURE",
    'SHOW FPS': 'FRAME RATE AND SOUND BUFFER IN THE CORNER', 'SPLIT': 'HOW ONE SCREEN IS SHARED BY THE GAME AND THE LINK',
    'HINGE GAP': 'ROOM LEFT FOR A HINGE BETWEEN THE TWO HALVES', 'SWAP SCREENS': 'PUT THE GAME ON THE OTHER SCREEN',
    'LINK SIDE PANEL': 'THE LINK BESIDE THE GAME ON ONE SCREEN', 'SECOND DISPLAY': 'THE LINK ON A SECOND SCREEN OR TV',
    '3d:3D VIEW': 'THE 2D GAME OR THE 3D VIEW', 'CAMERA': 'WHERE THE 3D CAMERA LOOKS FROM', 'BLOCK DEPTH': 'HOW DEEP THE 3D BLOCKS ARE',
    'FILL SCREEN': 'THE ROOMS GO ON PAST THE NES SCREEN, EDGE TO EDGE', 'BACK WALL': 'HOW FAR BACK THE BACKGROUND TILES SIT',
    'BACKDROP': 'A DIM ROCK WALL BEHIND THE ROOM', 'LIGHT ON SAMUS': 'A LAMP THAT FOLLOWS SAMUS',
    '3d:BORDERS': "FRAMES BESIDE THE PICTURE WHEN IT DOESN'T FILL THE SCREEN", 'TOUCH PAD': 'AUTO: HIDDEN WHILE A CONTROLLER IS CONNECTED',
    'PAD OPACITY': 'HOW SOLID THE TOUCH PAD LOOKS', 'SWAP OK/BACK': 'OFF: A CONFIRMS, B GOES BACK. ON: THE OTHER WAY ROUND',
    'CONTROLLER BUTTONS': 'CHOOSE WHICH BUTTON DOES WHAT', 'GAME SOUND': "THE GAME'S MUSIC AND SOUND EFFECTS",
    'MENU MUSIC': 'MUSIC ON THE LAUNCHER', 'NO SLOWDOWN': 'EXTRA NES SPEED WHEN THE SCREEN GETS BUSY', 'PLAYTEST CODES': 'CHEATS FOR TESTING',
    'SKIP LAUNCHER': 'START STRAIGHT INTO YOUR LAST GAME', 'RESET TO DEFAULT': 'PUT EVERY BUTTON BACK AS IT WAS',
    // RetroAchievements (0.50)
    'ACHIEVEMENTS': 'WHAT YOU HAVE UNLOCKED AND WHAT IS LEFT', 'settings:RETROACHIEVEMENTS': 'SOFTCORE ACHIEVEMENTS FROM RETROACHIEVEMENTS.ORG',
    'ra:RETROACHIEVEMENTS': 'ON: YOUR UNLOCKS GO TO RETROACHIEVEMENTS.ORG', 'LOG IN': 'YOUR RETROACHIEVEMENTS.ORG NAME AND PASSWORD',
    'LOG OUT': 'FORGET THE LOGIN ON THIS DEVICE', 'LOGGING IN...': 'WAITING FOR RETROACHIEVEMENTS.ORG'
  };
  var PALETTES = ['default', 'asqrealc', 'restored-wii-vc', 'wii-vc', 'rgb', 'yuv-v3', 'unsaturated-final', 'sony-cxa2025as-us',
                  'bmf-final2', 'bmf-final3', 'smooth-fbx', 'composite-direct-fbx', 'pvm-style-d93-fbx', 'ntsc-hardware-fbx',
                  'nes-classic-fbx-fs', 'nescap', 'wavebeam', 'digital-prime-fbx'];

  // launcher music (music.js): only on the launcher, never over the game or the pause menu
  var Mu = window.Music || { play: function () {}, stop: function () {}, resume: function () {} };
  function music() { if (info.mode === 'launcher' && (info.settings || {}).music !== false) Mu.play(); else Mu.stop(); }
  // The scene sleeps while the menu is hidden (the app calls musicStop as the menu closes and as it goes behind; show and
  // musicStart wake it), and while the page can't be seen.
  window.musicStop = function () { hidden = true; Mu.stop(); };
  window.musicStart = function () { hidden = false; refreshInfo(); music(); };
  document.addEventListener('visibilitychange', function () { if (document.hidden) hidden = true; });

  function refreshInfo() {
    try { info = JSON.parse(H0.info()); } catch (e) { info = {}; }
    if (!G.hasFont()) { var f = G.b64(H0.font()); if (f.length === 0x400) G.setFont(f); }
  }
  window.refresh = function () { refreshInfo(); if (page === 'ach') loadAch(); build(); draw(); music(); };
  window.show = function (mode) { hidden = false; refreshInfo(); page = 'main'; sel = 0; scroll = 0; confirm = null; thumbs = {}; arm = null; stack = []; build(); draw(); music(); };
  window.toast = function (m) { toastMsg = m; toastT = tick + 40; draw(); };
  window.onRebind = function () { waiting = -1; loadBinds(); build(); draw(); };

  function resize() {
    var r = innerWidth / Math.max(1, innerHeight);
    if (r >= 1) { H = 240; W = Math.max(256, Math.round(240 * r)); } else { W = 256; H = Math.round(256 / r); }
    cv.width = W; cv.height = H; ctx.imageSmoothingEnabled = false;
    if (pv) {                                      // RA's pictures (0.50): over the menu, at the screen's own pixels
      var dpr = window.devicePixelRatio || 1;
      pv.width = Math.max(1, Math.round(innerWidth * dpr)); pv.height = Math.max(1, Math.round(innerHeight * dpr));
    }
    draw();
  }
  addEventListener('resize', resize);

  // ------------------------------------------------------------------ pages
  function set(k, v) { H0.set(k, String(v)); info.settings[k] = v; }
  function cycle(k, list, dir) {
    var i = list.indexOf(String(info.settings[k] == null ? list[0] : info.settings[k])); i = (i + (dir || 1) + list.length) % list.length; set(k, list[i]);
  }
  function onoff(v) { return v ? 'ON' : 'OFF'; }
  function slotTime(t) {     // (kept for any old caller)
    if (!t) return '- EMPTY -';
    var d = new Date(t), p = function (n) { return n < 10 ? '0' + n : '' + n; };
    return (d.getMonth() + 1) + '/' + d.getDate() + ' ' + p(d.getHours()) + ':' + p(d.getMinutes());
  }

  function build() {
    var s = info.settings || {}, rom = info.rom || {};
    rows = [];
    var opt = function (label, value, fn) { rows.push({ label: label, value: value, fn: fn }); };
    var sub = function (label, p) { rows.push({ label: label, value: '>', fn: function () { go(p); } }); };
    var backRow = function () { rows.push({ label: 'BACK', fn: back }); };
    if (page === 'main') {
      var pause = info.mode === 'pause';
      if (pause) {
        rows.push({ label: 'RESUME', fn: function () { H0.resume(); } });
        rows.push({ label: 'SAVE STATES', fn: function () { go('states'); } });
        if (raSet()) rows.push({ label: 'ACHIEVEMENTS', fn: openAch });                // 0.50: while a set is loaded
        if (info.undo) rows.push({ label: 'UNDO LOAD', fn: function () { if (!(H0.undoLoad && H0.undoLoad())) toast('NOTHING TO UNDO'); } });
        if (!info.linkShown) rows.push({ label: 'LINK SCREEN', fn: function () { H0.showLink(true); } });
        rows.push({ label: 'SETTINGS', fn: function () { go('settings'); } });
        rows.push({ label: 'RESET', fn: function () { ask('RESET THE GAME?', function () { H0.reset(); }); } });
        rows.push({ label: 'QUIT TO TITLE', fn: function () { H0.quit(); } });
      } else {
        if (rom.present && info.auto) rows.push({ label: 'CONTINUE', fn: function () { H0.start(true); } });
        if (rom.present) rows.push({ label: info.auto ? 'NEW GAME' : 'START', fn: function () {
          if (info.auto) ask('START OVER? CONTINUE DATA STAYS', function () { H0.start(false); }); else H0.start(false);
        } });
        if (rom.present) rows.push({ label: 'LOAD STATE', fn: function () { go('states'); } });     // the same page; SAVE is dim
        else rows.push({ label: 'SELECT ROM', fn: function () { H0.pickRom(); } });
        rows.push({ label: 'SETTINGS', fn: function () { go('settings'); } });
        rows.push({ label: 'EXIT', fn: function () { H0.exit(); } });
      }
    } else if (page === 'states') {             // the cards are drawn and driven by statesPage / statesPad
      (info.slots || []).forEach(function (sl) { rows.push({ label: 'SLOT ' + sl.n, slot: sl.n, time: sl.time }); });
      backRow();
    } else if (page === 'settings') {             // categories
      sub('DISPLAY', 'display');
      sub('SCREENS', 'screens');
      if (!info.no3d) sub('3D VIEW', '3d');
      sub('CONTROLS', 'controls');
      sub('SOUND', 'sound');
      sub('GAMEPLAY', 'gameplay');
      // 0.50: RetroAchievements, softcore, off at first (Dual Playbook 13); the row says whether it's on
      if (info.ra) rows.push({ label: 'RETROACHIEVEMENTS', value: onoff(info.ra.on), nav: true, fn: function () { go('ra'); } });
      sub('SYSTEM', 'system');
      backRow();
    } else if (page === 'ra') {
      // RETROACHIEVEMENTS (0.50, Wario Land 2 Dual's page): LOG IN opens the app's own box for the name and password
      // (the password never comes to this page); only the token RetroAchievements gives back is kept.
      var ra = info.ra || {};
      opt('RETROACHIEVEMENTS', onoff(ra.on), function () { H0.raOn(!ra.on); });
      if (ra.user) rows.push({ label: 'LOG OUT', fn: function () { H0.raLogout(); } });
      else rows.push({ label: ra.state === 'busy' ? 'LOGGING IN...' : 'LOG IN', dim: ra.state === 'busy', fn: function () { if (ra.state !== 'busy') H0.raLogin(); } });
      if (raSet()) rows.push({ label: 'ACHIEVEMENTS', value: '>', fn: openAch });
      backRow();
      raLines().forEach(function (l) { rows.push({ head: l[0], note: true, c: l[1] }); });
    } else if (page === 'display') {
      opt('SHAPE', { '4:3': '4:3', pixel: 'SQUARE PIXELS', stretch: 'STRETCH' }[s.aspect] || '4:3', function (d) { cycle('aspect', ['4:3', 'pixel', 'stretch'], d); });
      opt('INTEGER SCALE', onoff(s.integer), function () { set('integer', !s.integer); });
      opt('COLORS', PAL_NAMES[s.palette || 'default'] || String(s.palette).toUpperCase(), function (d) { cycle('palette', PALETTES, d); });
      if (!info.linux) opt('BORDERS', onoff(s.bezels), function () { set('bezels', !s.bezels); });
      opt('SHOW FPS', onoff(s.stats), function () { set('stats', !s.stats); });
      backRow();
    } else if (page === 'screens') {
      if (!info.linux) opt('SPLIT', { auto: 'AUTO', off: 'OFF', lr: 'SIDE BY SIDE', tb: 'TOP + BOTTOM' }[s.split] || 'AUTO', function (d) { cycle('split', ['auto', 'off', 'lr', 'tb'], d); });
      if (!info.linux && (s.split === 'lr' || s.split === 'tb')) opt('HINGE GAP', (s.gap || 0) + 'DP', function (d) { cycle('gap', ['0', '16', '26', '34', '40'], d); });
      opt('SWAP SCREENS', onoff(s.swap), function () { set('swap', !s.swap); });
      if (!info.linux) opt('LINK SIDE PANEL', onoff(s.side), function () { set('side', !s.side); });
      if (!info.linux) opt('SECOND DISPLAY', onoff(s.useExternal), function () { set('useExternal', !s.useExternal); });
      backRow();
    } else if (page === '3d') {
      opt('3D VIEW', onoff(s.dev3d), function () { set('dev3d', !s.dev3d); });
      opt('CAMERA', String(s.cam3d || 'tilt').toUpperCase(), function (d) { cycle('cam3d', ['tilt', 'diorama', 'side', 'low', 'far'], d); });
      opt('BLOCK DEPTH', String(s.depth3d || 16), function (d) {
        var v = (s.depth3d || 16) + 4 * (d || 1); if (v > 48) v = 4; if (v < 4) v = 48; set('depth3d', v); });
      opt('FILL SCREEN', onoff(s.wide3d !== false), function () { set('wide3d', !(s.wide3d !== false)); });
      opt('BACK WALL', { near: 'NEAR', far: 'DEEP', off: 'OFF' }[s.back3d] || 'NEAR', function (d) { cycle('back3d', ['near', 'far', 'off'], d); });
      opt('BACKDROP', onoff(s.cave3d), function () { set('cave3d', !s.cave3d); });
      opt('LIGHT ON SAMUS', onoff(s.light3d), function () { set('light3d', !s.light3d); });
      if (!info.linux) opt('BORDERS', onoff(s.border3d !== false), function () { set('border3d', !(s.border3d !== false)); });
      backRow();
    } else if (page === 'controls') {
      if (!info.linux) opt('TOUCH PAD', String(s.touch || 'auto').toUpperCase(), function (d) { cycle('touch', ['auto', 'on', 'off'], d); });
      if (!info.linux) opt('PAD OPACITY', (s.padOpacity || 70) + '%', function (d) {
        var v = (s.padOpacity || 70) + 10 * (d || 1); if (v > 100) v = 20; if (v < 20) v = 100; set('padOpacity', v); });
      if (!info.linux) opt('SWAP OK/BACK', onoff(s.swapOk), function () { set('swapOk', !s.swapOk); });
      rows.push({ label: 'CONTROLLER BUTTONS', value: '>', fn: function () { loadBinds(); go('buttons'); } });
      backRow();
    } else if (page === 'sound') {
      opt('GAME SOUND', onoff(s.audio), function () { set('audio', !s.audio); });
      if (window.Music && window.AudioContext) opt('MENU MUSIC', onoff(s.music !== false), function () { set('music', !(s.music !== false)); music(); });
      backRow();
    } else if (page === 'gameplay') {
      opt('NO SLOWDOWN', onoff(s.overclock !== false), function () { set('overclock', !(s.overclock !== false)); });
      if (s.devUnlock) sub('PLAYTEST CODES', 'dev');
      backRow();
    } else if (page === 'system') {
      rows.push({ label: rom.present ? 'CHANGE ROM' : 'SELECT ROM', value: '>', fn: function () { H0.pickRom(); } });
      opt('SKIP LAUNCHER', onoff(s.skipLauncher), function () { set('skipLauncher', !s.skipLauncher); });
      rows.push({ head: 'METROID DUAL ' + (info.version || ''), note: true });
      rows.push({ head: 'RCHEEVOS (MIT)', note: true });            // 0.50: RetroAchievements' library
      var sc = info.screens || {}, how = { hinge: 'DUAL SCREEN', split: 'SPLIT', external: '2ND DISPLAY', side: 'SIDE PANEL', single: 'ONE SCREEN' }[sc.how] || '';
      if (sc.size) rows.push({ head: String(sc.model || '').toUpperCase().substr(0, 14) + ' ' + sc.size, note: true });
      if (how) rows.push({ head: how + (sc.source ? ' (' + String(sc.source).toUpperCase() + ')' : ''), note: true });
      backRow();
    } else if (page === 'dev') {
      rows.push({ head: 'CHEATS FOR TESTING', note: true });
      opt('INFINITE ENERGY', onoff(s.codeEnergy), function () { set('codeEnergy', !s.codeEnergy); });
      opt('INFINITE MISSILES', onoff(s.codeMissiles), function () { set('codeMissiles', !s.codeMissiles); });
      var act = function (label, what) { rows.push({ label: label, value: 'GO', fn: function () { toast(H0.dev(what)); } }); };
      act('GIVE ALL ITEMS', 'items');
      act('ICE / WAVE BEAM', 'ice');
      act('REFILL ENERGY + MISSILES', 'refill');
      act('KRAID DEFEATED', 'kraid');
      act('RIDLEY DEFEATED', 'ridley');
      opt('SET PLAY TIME', (devTime / 60 | 0) + ':' + ('0' + devTime % 60).slice(-2), function (d) {
        var l = [30, 58, 60, 147, 149, 324, 326, 1799, 1803], i = l.indexOf(devTime); devTime = l[(i + (d < 0 ? l.length - 1 : 1)) % l.length];
        toast(H0.dev('time:' + devTime)); });
      act('START ESCAPE TIMER', 'escape');
      act('MISSION REPORT ON/OFF', 'report');
      backRow();
    } else if (page === 'buttons') {
      binds.forEach(function (b, i) {
        rows.push({ label: b.name, value: waiting === i ? 'PRESS A BUTTON' : (b.keys.length ? b.keys.join(' ') : '-'), fn: function () {
          waiting = i; H0.rebind(i); build();
        } });
      });
      rows.push({ label: 'RESET TO DEFAULT', fn: function () { H0.resetBinds(); loadBinds(); build(); toast('DEFAULTS RESTORED'); } });
      rows.push({ label: 'BACK', fn: back });
    }
    var first = firstSelectable(); if (sel < first || sel >= rows.length || rows[sel].head) sel = first;
  }
  function loadBinds() { try { binds = JSON.parse(H0.binds()); } catch (e) { binds = []; } }
  function firstSelectable() { for (var i = 0; i < rows.length; i++) if (!rows[i].head) return i; return 0; }
  var stack = [];
  function go(p) { stack.push([page, sel]); page = p; sel = 0; scroll = 0; arm = null; stMsgT = 0; refreshInfo(); sf = p === 'states' && info.mode !== 'pause' ? 1 : 0; build(); }
  function back() {
    if (waiting >= 0) { waiting = -1; H0.cancelRebind(); build(); return; }
    if (confirm) { confirm = null; return; }
    if (!stack.length) { if (info.mode === 'pause') H0.resume(); return; }
    var s = stack.pop(); page = s[0]; sel = s[1]; refreshInfo(); build();
  }
  function ask(q, fn) { confirm = { q: q, fn: fn, sel: 1 }; }

  // ------------------------------------------------------------------ RetroAchievements (0.50, Dual Playbook 13)
  // Wario Land 2 Dual 0.15's pages in Metroid's colours: the RETROACHIEVEMENTS page under SETTINGS, and ACHIEVEMENTS. All
  // of RetroAchievements' words come made plain for the game's font (Ra.plain) and are drawn in capitals here: the font's
  // lower-case v is the menus' down arrow.
  function raSet() { var r = info.ra; return !!(r && r.on && r.game); }
  function listCols() { return Math.floor(Math.min(W - 16, 232) / 8); }   // the settings list's width in letters
  function up(s) { return String(s == null ? '' : s).toUpperCase(); }
  function wrapWords(s, n) {                                              // lines of at most n letters (a longer word is cut)
    var out = [], line = '';
    String(s || '').split(' ').forEach(function (w) {
      if (!w) return;
      while (w.length > n) { if (line) { out.push(line); line = ''; } out.push(w.substr(0, n)); w = w.substr(n); }
      var t = line ? line + ' ' + w : w;
      if (t.length <= n) line = t; else { out.push(line); line = w; }
    });
    if (line) out.push(line);
    return out;
  }
  function wrapMax(s, n, max) {                                           // at most max lines, the last ending "..." if cut
    var out = wrapWords(s, n);
    if (max && out.length > max) {
      out = out.slice(0, max);
      var last = out[max - 1];
      if (last.length + 3 > n) last = last.substr(0, Math.max(0, n - 3)).replace(/ +$/, '');
      out[max - 1] = last + '...';
    }
    return out;
  }
  /** The RETROACHIEVEMENTS page's lines under its rows, [text, colour]: who's logged in, the set, what's sent. */
  function raLines() {
    var r = info.ra || {}, l = [], n = listCols();
    var add = function (s, c, most) { wrapMax(up(s), n, most || 6).forEach(function (t) { l.push([t, c || C.white]); }); };
    var said = function (e) { return up(e).replace(/[ .]+$/, ''); };   // RetroAchievements' own words
    l.push(['', C.white]);
    if (r.user) add('LOGGED IN AS ' + up(r.user) + ', ' + up(r.points) + ' POINTS', C.orange, 2);
    else if (r.state === 'busy') add('LOGGING IN' + (r.saved ? ' AS ' + up(r.saved) : '') + '...', C.white, 2);
    else if (r.state === 'failed') add('COULD NOT LOG IN: ' + said(r.err) + '.', C.orange, 3);
    else if (r.err) add((/LOG IN AGAIN/.test(up(r.err)) ? '' : 'LOG IN AGAIN: ') + said(r.err) + '.', C.orange, 3);   // as Ra.loginDone
    else add('NOT LOGGED IN', C.lgrey);
    if (r.on) {
      if (r.game) add(up(r.game) + ': ' + r.unlocked + ' OF ' + r.total + ' UNLOCKED', C.orange, 2);
      else if (r.loading) add('FETCHING THE ACHIEVEMENTS...', C.white);
      else if (r.noSet) add('RETROACHIEVEMENTS HAS NO SET FOR THIS ROM', C.orange);
      else if (r.gameErr) add('NO ACHIEVEMENTS THIS GAME: ' + said(r.gameErr) + '. TRIED AGAIN WHEN YOU GO BACK TO THE GAME.', C.orange, 4);
      add('SOFTCORE ONLY. YOUR NAME, UNLOCKS AND THE GAME YOU PLAY GO TO RETROACHIEVEMENTS.ORG', C.lgrey);
    } else add('OFF: NOTHING IS SENT TO RETROACHIEVEMENTS.ORG', C.lgrey);
    return l;
  }
  // Ra.say's line: the page's own lines say the same while it's open, so a toast elsewhere. One that won't fit (RA's own
  // words after it) is shortened to its start: the RETROACHIEVEMENTS page has the rest
  window.say = function (m) {
    m = up(m);
    var n = Math.max(8, Math.floor((W - 24) / 8));
    if (m.length > n) m = /LOG IN AGAIN/.test(m) ? 'RETROACHIEVEMENTS: LOG IN' : m.indexOf(':') > 0 ? m.substr(0, m.indexOf(':')) : m;
    if (m.length > n) m = m.substr(0, n);
    refreshInfo(); build();
    if (page !== 'ra') toast(m); else draw();
  };

  /* ACHIEVEMENTS (0.50, Dual Playbook 13; Wario Land 2 Dual's page): the loaded set's every achievement (Host.raList,
   * Ra.achievementsJson), grouped as rc_client groups it for a player, in a window that scrolls (pad or finger). From the
   * pause menu and SETTINGS > RETROACHIEVEMENTS while a set is loaded. Up and down move a row (BACK after the last), left
   * and right a group, B goes back. Each: RA's badge (dark and grey while locked, an orange edge once won), the title
   * (orange once won) and its points, the description, then when it was unlocked or how far along, its kind, and how many
   * players have it (only once it's unlocked). A dark box (the save cards' navy) so the words read over the scene. */
  var ach = null, achSel = 0, achTop = 0, achWant = false, achLay = null, achView = null;
  var LH = 10, BADGE = 32;                      // a line's step; a badge's side in game pixels (RA's are 64)
  var BUCKETS = { 6: 'ACTIVE CHALLENGES', 5: 'RECENTLY UNLOCKED', 7: 'ALMOST THERE', 8: 'UNLOCKED, NOT SENT YET',
    1: 'LOCKED', 4: 'UNOFFICIAL', 3: 'NOT CHECKED BY THIS APP', 2: 'UNLOCKED' };
  var CORAL = G.css(0x26);
  function loadAch() {
    try { ach = H0.raList ? JSON.parse(H0.raList()) : null; } catch (e) { ach = null; }
    if (ach && !Array.isArray(ach.list)) ach = null;
    achLay = null;
  }
  function achN() { return ach ? ach.list.length : 0; }
  function openAch() { loadAch(); go('ach'); achSel = 0; achTop = 0; achWant = true; }
  function achGroups() {                        // the first row of each group
    var g = [];
    if (ach) ach.list.forEach(function (a, i) { if (!i || a.b !== ach.list[i - 1].b) g.push(i); });
    return g;
  }
  function achPad(k) {
    var n = achN(), g = achGroups();
    if (k === 'back') { back(); return; }
    if (k === 'ok') { if (achSel >= n) back(); return; }
    if (k === 'up') achSel = (achSel + n) % (n + 1);
    else if (k === 'down') achSel = (achSel + 1) % (n + 1);
    else if (k === 'right') { var nx = g.filter(function (i) { return i > achSel; })[0]; achSel = nx === undefined ? n : nx; }
    else if (k === 'left') { var pv0 = g.filter(function (i) { return i < achSel; }); achSel = pv0.length ? pv0[pv0.length - 1] : 0; }
    achWant = true;
  }
  /** An achievement's status parts: when it was unlocked or how far along, its kind, and (only once unlocked) how many
   *  players have it. */
  function achStatus(a) {
    var s = [], won = a.time > 0;
    if (won) { var d = new Date(a.time * 1000); s.push('UNLOCKED ' + d.getDate() + ' ' + MONTHS[d.getMonth()] + ' ' + d.getFullYear()); }
    else if (a.b === 3) s.push('THIS APP CAN\'T CHECK IT');
    else if (a.prog) s.push('PROGRESS ' + up(a.prog));
    else s.push('LOCKED');
    if (a.type === 1) s.push('MISSABLE');
    else if (a.type === 2) s.push('PROGRESSION');
    else if (a.type === 3) s.push('WIN CONDITION');
    if (won && a.rarity > 0) s.push((a.rarity >= 10 ? Math.round(a.rarity) : (+a.rarity).toFixed(1)) + '% OF PLAYERS HAVE IT');
    return s;
  }
  function wrapParts(parts, n, max) {           // a line broken only between the parts where each fits
    var out = [], line = '';
    parts.forEach(function (p, k) {
      var piece = p + (k < parts.length - 1 ? ',' : ''), t = line ? line + ' ' + piece : piece;
      if (!line || t.length <= n) line = t; else { out.push(line); line = piece; }
    });
    if (line) out.push(line);
    return out.some(function (l) { return l.length > n; }) || out.length > max ? wrapMax(parts.join(', '), n, max) : out;
  }
  /** Every row's place in the list (game pixels from its top) for a list iw wide. The points sit at the title's right,
   *  or first on the status line where that would leave the title under 12 letters a line. */
  function achLayout(iw) {
    if (achLay && achLay.iw === iw && achLay.ach === ach) return achLay;
    var rowsA = [], y = 0, count = {}, tx = BADGE + 2 + 6, tw = iw - tx - 4, n = Math.floor(tw / 8);
    if (ach) ach.list.forEach(function (a) { count[a.b] = (count[a.b] || 0) + 1; });
    if (ach) ach.list.forEach(function (a, i) {
      if (!i || a.b !== ach.list[i - 1].b) { rowsA.push({ kind: 'head', i: i, y: y, h: 13, text: (BUCKETS[a.b] || 'OTHER') + ': ' + count[a.b] }); y += 13; }
      var pts = (+a.pts || 0) + (a.pts === 1 ? ' POINT' : ' POINTS'), side = n - pts.length - 1 >= 12;
      var parts = achStatus(a);
      if (!side) parts.unshift(pts);
      var title = wrapMax(up(a.title), side ? n - pts.length - 1 : n, 2);
      var desc = wrapMax(up(a.desc), n, 4), st = wrapParts(parts, n, 3);
      var bar = a.prog && !(a.time > 0) ? 5 : 0;
      var h = Math.max(3 + BADGE + 2 + 3, 4 + LH * (title.length + desc.length + st.length) + bar + 2);
      rowsA.push({ kind: 'ach', i: i, y: y, h: h, title: title, desc: desc, st: st, pts: side ? pts : '', bar: bar, a: a });
      y += h + 2;
    });
    achLay = { iw: iw, ach: ach, rows: rowsA, total: y, tx: tx, tw: tw };
    return achLay;
  }
  /* RA's pictures: the kept files Ra.achievementsJson names (file:// URLs), loaded once each, drawn on #pics over the menu
   * at the screen's full resolution (the menu's canvas is 240 game pixels high, which would make a 64-pixel badge a
   * blur). Each is queued with its place in game pixels and the list's window as its clip; a picture not here yet leaves
   * its dark square. */
  var pv = document.getElementById('pics'), pctx = pv && pv.getContext ? pv.getContext('2d') : null, pics = [], picCache = {};
  function picImg(u) {
    // only the app's own kept pictures (file:///); on a page the tests serve over HTTP, their made-up /ra-test/ ones
    if (!/^file:\/\/\//.test(u || '') && !(location.protocol === 'http:' && /^\/ra-test\/[\w-]+\.png$/.test(u || ''))) return null;
    var im = picCache[u];
    if (im !== undefined) return im || null;
    picCache[u] = false;
    var img = new Image();
    img.onload = function () { picCache[u] = img; draw(); };
    img.src = u;
    return null;
  }
  /** A picture's square in game pixels: a 1-px edge (orange when won) round a dark well, the picture over it. */
  function pic(u, x, y, s, won, grey, clip) {
    ctx.fillStyle = won ? C.orange : C.grey; ctx.fillRect(x, y, s + 2, s + 2);
    ctx.fillStyle = '#05081e'; ctx.fillRect(x + 1, y + 1, s, s);
    if (u) pics.push({ u: u, x: x + 1, y: y + 1, s: s, grey: !!grey, clip: clip || null, shown: !!picImg(u) });
  }
  function drawPics() {
    if (!pctx) return;
    pctx.setTransform(1, 0, 0, 1, 0, 0);
    pctx.clearRect(0, 0, pv.width, pv.height);
    if (!pics.length || confirm) return;
    var sx = pv.width / W, sy = pv.height / H;
    var tb = toastT > tick ? [W / 2 - (toastMsg.length * 8 + 24) / 2, H - 40, toastMsg.length * 8 + 24, 28] : null;
    pctx.imageSmoothingEnabled = true;
    if ('imageSmoothingQuality' in pctx) pctx.imageSmoothingQuality = 'high';
    pics.forEach(function (p) {
      var im = picImg(p.u);
      if (!im) return;
      if (tb && p.x < tb[0] + tb[2] && p.x + p.s > tb[0] && p.y < tb[1] + tb[3] && p.y + p.s > tb[1]) return;   // under the toast
      pctx.save();
      if (p.clip) { pctx.beginPath(); pctx.rect(p.clip[0] * sx, p.clip[1] * sy, p.clip[2] * sx, p.clip[3] * sy); pctx.clip(); }
      var x = Math.round(p.x * sx), y = Math.round(p.y * sy), w = Math.round((p.x + p.s) * sx) - x, h = Math.round((p.y + p.s) * sy) - y;
      var canFilter = 'filter' in pctx;
      if (p.grey && canFilter) pctx.filter = 'grayscale(1) brightness(0.55)';
      pctx.drawImage(im, x, y, w, h);
      if (p.grey && !canFilter) { pctx.fillStyle = 'rgba(5,8,30,0.55)'; pctx.fillRect(x, y, w, h); }
      pctx.restore();
    });
  }
  /** A dark see-through box with a 1-px edge: the menu over the scene (Dual Playbook 05: "dark see-through boxes"). */
  function darkBox(x, y, w, h, edge) {
    ctx.fillStyle = 'rgba(6,10,40,0.86)'; ctx.fillRect(x, y, w, h);
    ctx.fillStyle = edge || C.navy;
    ctx.fillRect(x, y, w, 1); ctx.fillRect(x, y + h - 1, w, 1); ctx.fillRect(x, y, 1, h); ctx.fillRect(x + w - 1, y, 1, h);
  }
  function achPage() {
    var cx = W / 2, n = achN(), icon = ach && ach.icon ? ach.icon : '';
    var head = 'ACHIEVEMENTS', hs = head.length * 16 + (icon ? 30 : 0) <= W - 8 ? 2 : 1, hw = head.length * 8 * hs;
    var hx = Math.round(cx - (hw + (icon ? 30 : 0)) / 2) + (icon ? 30 : 0), hy = hs === 2 ? 6 : 10;
    if (icon) pic(icon, hx - 30, 2, 24, true, false, null);
    G.text(ctx, head, hx + 1, hy + 1, '#000', hs); G.text(ctx, head, hx, hy, C.orange, hs);
    var sum = ach ? [ach.unlocked + ' OF ' + ach.total + ' UNLOCKED', ach.points + ' OF ' + ach.pointsTotal + ' POINTS', 'SOFTCORE'] : [];
    var sy = 30, sl = sum.join(', ');
    if (sl.length * 8 > W - 8) sl = sum[0] + ', ' + sum[1];
    if (sl.length * 8 > W - 8) sl = sum[0];
    if (sl) G.textC(ctx, sl, cx, sy, C.white);
    var backH = touchRow(14), backY = H - 4 - backH;
    var bw = Math.min(W - 8, 400), bx = Math.round(cx - bw / 2), by = 44, bh = backY - 4 - by;
    darkBox(bx, by, bw, bh);
    var vx = bx + 5, vy = by + 5, vw = bw - 10, vh = bh - 10, iw = vw - 10;
    achView = { x: vx, y: vy, w: vw, h: vh };
    if (!n) {
      wrapWords('NO ACHIEVEMENTS LOADED: START A GAME WITH RETROACHIEVEMENTS ON', Math.floor(vw / 8)).forEach(function (l, k) { G.textC(ctx, l, cx, vy + 6 + LH * k, C.white); });
    } else {
      var lay = achLayout(iw);
      if (achWant && achSel < n) {                                   // the picked row (and its group's heading) in view
        var r0 = null, hd = null;
        lay.rows.forEach(function (r) { if (r.kind === 'ach' && r.i === achSel) r0 = r; if (r.kind === 'head' && r.i === achSel) hd = r; });
        if (r0) {
          var top = (hd || r0).y, bot = r0.y + r0.h;
          if (top < achTop) achTop = top;
          else if (bot > achTop + vh) achTop = Math.min(top, bot - vh);
        }
      }
      achWant = false;
      achTop = Math.max(0, Math.min(achTop, Math.max(0, lay.total - vh)));
      ctx.save(); ctx.beginPath(); ctx.rect(vx, vy, vw, vh); ctx.clip();
      lay.rows.forEach(function (r) {
        var y = vy + r.y - achTop;
        if (y + r.h < vy || y > vy + vh) return;
        if (r.kind === 'head') {
          G.text(ctx, r.text, vx + 2, y + 2, C.blue);
          ctx.fillStyle = C.navy; ctx.fillRect(vx + 2, y + 11, vw - 4, 1);
          return;
        }
        var a = r.a, on = r.i === achSel, won = a.time > 0, dim = a.b === 3, x = vx + 10, x0 = x + lay.tx;
        ctx.fillStyle = on ? '#0c1450' : 'rgba(12,20,80,0.35)'; ctx.fillRect(vx + 8, y, vw - 8, r.h);
        if (on) {
          ctx.strokeStyle = C.orange; ctx.lineWidth = 1; ctx.strokeRect(vx + 8.5, y + 0.5, vw - 9, r.h - 1);
          if ((tick >> 3) % 2 === 0) G.text(ctx, '>', vx, y + 4, C.orange);
        }
        pic(a.badge, x + 2, y + 3, BADGE, won, !won, [vx, vy, vw, vh]);
        var yy = y + 4;
        r.title.forEach(function (l, k) {
          G.text(ctx, l, x0, yy, won ? C.orange : dim ? C.lgrey : C.white);
          if (!k && r.pts) G.textR(ctx, r.pts, x0 + lay.tw, yy, C.blue);
          yy += LH;
        });
        r.desc.forEach(function (l) { G.text(ctx, l, x0, yy, dim ? C.grey : C.lgrey); yy += LH; });
        r.st.forEach(function (l) {
          G.text(ctx, l, x0, yy, won ? C.blue : C.grey);
          var m = l.indexOf('MISSABLE'); if (m >= 0) G.text(ctx, 'MISSABLE', x0 + m * 8, yy, CORAL);
          yy += LH;
        });
        if (r.bar) {
          var pct = Math.max(0, Math.min(100, +a.pct || 0)), bw2 = lay.tw - 2;
          ctx.fillStyle = C.navy; ctx.fillRect(x0, yy, bw2, 3);
          ctx.fillStyle = C.orange; ctx.fillRect(x0, yy, Math.round(bw2 * pct / 100), 3);
        }
        (function (idx, ty, th) {
          var t0 = Math.max(vy, ty), t1 = Math.min(vy + vh, ty + th);
          if (t1 > t0) hit.push({ x: vx, y: t0, w: vw, h: t1 - t0, id: 'ach' + idx, fn: function () { achSel = idx; } });
        })(r.i, y, r.h);
      });
      ctx.restore();
      if (achTop > 0) G.textC(ctx, '^', cx, by - 9 < sy + 9 ? by + 1 : by - 9, C.orange);
      if (achTop < lay.total - vh) G.textC(ctx, 'v', cx, by + bh - 4, C.orange);
    }
    var bw3 = 64, bx3 = Math.round(cx - bw3 / 2), bon = achSel >= n;
    ctx.fillStyle = bon ? '#0c1450' : '#000'; ctx.fillRect(bx3, backY, bw3, backH);
    ctx.fillStyle = bon ? C.orange : C.navy; ctx.fillRect(bx3, backY, bw3, 1); ctx.fillRect(bx3, backY + backH - 1, bw3, 1);
    G.textC(ctx, 'BACK', cx, backY + Math.floor((backH - 7) / 2), bon ? C.white : C.lgrey);
    hit.push({ x: bx3, y: backY, w: bw3, h: backH, id: 'back', fn: function () { achSel = n; back(); } });
  }
  // tests: the ACHIEVEMENTS list as loaded and laid out, the row picked, the scroll, the pictures queued
  window._achState = function () {
    return { page: page, n: achN(), sel: achSel, top: achTop, view: achView, ach: ach,
             rows: achLay ? achLay.rows.map(function (r) { return { kind: r.kind, i: r.i, y: r.y, h: r.h, text: r.text, title: r.title, desc: r.desc, st: r.st, pts: r.pts }; }) : [],
             pics: pics.map(function (p) { return { u: p.u, x: p.x, y: p.y, s: p.s, grey: p.grey, shown: !!picImg(p.u) }; }),
             raLines: raLines(), rows0: rows.map(function (r) { return r.label || r.head || ''; }) };
  };

  // ------------------------------------------------------------------ input
  // Konami code on the launcher's main screen (up up down down left right left right B A) shows or hides the playtest
  // codes. Hidden, they are also switched off.
  var KONAMI = ['up', 'up', 'down', 'down', 'left', 'right', 'left', 'right', 'back', 'ok'], kon = 0;
  function konami(k) {
    if (page !== 'main' || info.mode === 'pause' || confirm) { kon = 0; return false; }
    if (k === KONAMI[kon]) kon++; else kon = k === 'up' ? (kon === 2 ? 2 : 1) : 0;
    if (kon < KONAMI.length) return false;
    kon = 0;
    var on = !(info.settings || {}).devUnlock;
    set('devUnlock', on);
    if (!on) { set('codeEnergy', false); set('codeMissiles', false); }
    toast(on ? 'PLAYTEST CODES UNLOCKED' : 'PLAYTEST CODES HIDDEN');
    return true;
  }
  window.pad = function (k) {
    Mu.resume();
    touch = false;
    if (konami(k)) { refreshInfo(); build(); draw(); return; }      // the final A doesn't also pick a menu item
    if (confirm) {
      if (k === 'left' || k === 'right' || k === 'up' || k === 'down') confirm.sel ^= 1;
      else if (k === 'ok') { var c = confirm; confirm = null; if (c.sel === 0) c.fn(); }
      else if (k === 'back') confirm = null;
      draw(); return;
    }
    if (waiting >= 0) { if (k === 'back') back(); draw(); return; }
    if (page === 'states') { statesPad(k); refreshInfo(); build(); draw(); return; }
    if (page === 'ach') { achPad(k); draw(); return; }                // 0.50: a pad move only moves the mark
    if (k === 'up' || k === 'down') {
      var d = k === 'up' ? -1 : 1, i = sel;
      do { i = (i + d + rows.length) % rows.length; } while (rows[i].head && i !== sel);
      sel = i;
    } else if (k === 'ok') { var r = rows[sel]; if (r && r.fn) r.fn(1); }
    else if (k === 'left' || k === 'right') { var r2 = rows[sel]; if (r2 && r2.value && r2.value !== '>' && r2.value !== 'GO' && !r2.nav && r2.fn && page !== 'main') r2.fn(k === 'left' ? -1 : 1); }
    else if (k === 'back') back();
    refreshInfo(); build(); draw();
  };

  var hit = [];
  cv.addEventListener('pointerdown', function (e) {
    Mu.resume();
    if (e.pointerType !== 'mouse' && !touch) { touch = true; draw(); }
    var x = e.clientX * W / innerWidth, y = e.clientY * H / innerHeight;
    for (var i = hit.length - 1; i >= 0; i--) {
      var b = hit[i];
      if (x >= b.x && x < b.x + b.w && y >= b.y && y < b.y + b.h) { b.fn(x - b.x < b.w / 3 ? -1 : 1); refreshInfo(); build(); draw(); return; }
    }
  });
  var startY = null;
  cv.addEventListener('touchstart', function (e) { startY = e.touches[0].clientY; }, { passive: true });
  cv.addEventListener('touchmove', function (e) {
    if (startY == null) return;
    var dy = (e.touches[0].clientY - startY) * H / innerHeight;
    if (page === 'ach') { if (Math.abs(dy) >= 1) { achTop = Math.max(0, achTop - Math.round(dy)); startY = e.touches[0].clientY; draw(); } return; }   // by the pixel
    if (Math.abs(dy) > 12) { scroll = Math.max(0, scroll - Math.sign(dy)); startY = e.touches[0].clientY; draw(); }
  }, { passive: true });

  // ------------------------------------------------------------------ drawing
  // The backdrop (0.50): the surface of Zebes at night in pixel art drawn here (scene.js, MScene; the user: "make a pixel
  // art launcher skin like the newer DUAL projects have", Dual Playbook 05). 0.1-0.49: random stars on black.
  function isLauncher() { return page === 'main' && info.mode !== 'pause'; }
  /** The launcher's column: wide screens put the title, the ROM line and the list on the left, the scene on the right. */
  function mainCol() { return W >= H * 1.3 ? Math.max(184, Math.round(W * 0.4)) : W; }
  /** Where the scene's planet and spires go: right of the column on wide screens; between the ROM line and the list on
   *  others. The same on every page and fixed (not from the footer), so the scene's still layer is drawn once a size. */
  function sceneBox() {
    var col = mainCol();
    if (col < W) return { x: col, y: 4, w: W - col - 4, h: H - 20 };
    return { x: 4, y: 80, w: W - 8, h: Math.max(40, H - 130 - 80) };
  }
  function backdrop() {
    if (window.MScene) MScene.draw(ctx, W, H, tick, sceneBox());
    else { ctx.fillStyle = '#000'; ctx.fillRect(0, 0, W, H); }
  }
  /** A title over the sky: a dark drop under it so it reads. */
  function titleText(s, cx, y, col, sc) { G.textC(ctx, s, cx + 1, y + 1, '#000', sc); G.textC(ctx, s, cx, y, col, sc); }

  function draw() {
    hit = []; pics = [];
    var launcher = isLauncher(), col = launcher ? mainCol() : W;
    backdrop();
    if (!launcher) { ctx.fillStyle = 'rgba(4,6,24,0.88)'; ctx.fillRect(0, 0, W, H); }   // other pages: the scene dimmed
    footer = footerFor(rows[sel]);
    if (page === 'ach') { achPage(); finish(); drawPics(); return; }   // 0.50
    var cx = Math.round(col / 2), y = 14;
    if (launcher) {
      titleText('METROID', cx, y + 4, C.orange, 3);
      titleText('DUAL', cx, y + 32, C.blue, 2);
      y += 56;
      var rom = info.rom || {};
      var romLine = !rom.present ? 'NO ROM SELECTED' : rom.ok ? 'METROID (USA) - OK' : 'UNKNOWN ROM ' + (rom.crc || '').toUpperCase();
      var rw = Math.min(col - 4, romLine.length * 8 + 12);
      darkBox(Math.round(cx - rw / 2), y - 3, rw, 14);
      G.textC(ctx, romLine, cx, y, !rom.present ? C.red : rom.ok ? C.green : C.yellow);
      y += 16;
    } else {
      var title = { main: 'PAUSE', states: 'SAVE STATES', settings: 'SETTINGS', display: 'DISPLAY', screens: 'SCREENS',
                    '3d': '3D VIEW', controls: 'CONTROLS', buttons: 'CONTROLLER', sound: 'SOUND', gameplay: 'GAMEPLAY', system: 'SYSTEM',
                    dev: 'PLAYTEST CODES', ra: 'RETROACHIEVEMENTS' }[page] || '';
      var ts = title.length * 16 <= W - 8 ? 2 : 1;                 // RETROACHIEVEMENTS is too wide at 2 on 256
      titleText(title, cx, y + (ts === 1 ? 4 : 0), C.orange, ts);
      y += 26;
    }
    if (page === 'states') { statesPage(y); finish(); drawPics(); return; }
    var centered = page === 'main', base = centered ? 16 : 12;
    if (page === 'settings') base = 15;
    var rowH = touchRow(base), extra = rowH - base;
    var visible = Math.max(1, Math.floor((H - y - 16 - footer.h) / rowH));
    if (centered || page === 'settings') {        // short lists: centre the block in the space left (footer below)
      var foot = (launcher ? 16 : 10) + footer.h;
      if (launcher && col === W) y = Math.max(y, H - foot - 4 - rows.length * rowH);   // narrow: the list low, the scene above it
      else y = Math.max(y, Math.round(y + (H - foot - y - rows.length * rowH) / 2));
    }
    if (sel < scroll) scroll = sel;
    if (sel >= scroll + visible) scroll = sel - visible + 1;
    scroll = Math.max(0, Math.min(scroll, Math.max(0, rows.length - visible)));
    var listW = Math.min(col - 16, 232), x0 = Math.round(cx - listW / 2);
    if (launcher) {                                // the launcher's list on a dark see-through box
      var widest = 0;
      rows.forEach(function (r) { widest = Math.max(widest, (r.label || '').length); });
      var lw = Math.min(col - 8, widest * 8 + 56), shown = Math.min(rows.length - scroll, visible);
      darkBox(Math.round(cx - lw / 2), y - 6, lw, shown * rowH + 8);
    }
    for (var i = scroll; i < rows.length && i < scroll + visible; i++) {
      var r = rows[i], yy = y + (i - scroll) * rowH, on = i === sel, ty = yy + 2 + (extra >> 1);
      if (r.note) { G.textC(ctx, r.head, cx, ty, r.c || C.lgrey); continue; }
      if (r.head) { G.text(ctx, r.head, x0, ty, C.blue); ctx.fillStyle = C.navy; ctx.fillRect(x0 + r.head.length * 8 + 4, ty + 3, listW - r.head.length * 8 - 4, 1); continue; }
      if (centered) {
        if (on) {
          var bw = r.label.length * 8 + 32, bx = Math.round(cx - bw / 2);
          ctx.fillStyle = '#0c1450'; ctx.fillRect(bx, yy - 2, bw, rowH - 3);
          if (launcher) { ctx.fillStyle = C.orange; ctx.fillRect(bx, yy - 2, bw, 1); ctx.fillRect(bx, yy + rowH - 6, bw, 1); }   // the lit edge
        }
        G.textC(ctx, r.label, cx, ty, on ? C.white : C.lgrey);
        if (on && (tick >> 3) % 2 === 0) G.text(ctx, '>', Math.round(cx - r.label.length * 4) - 12, ty, C.orange);
      } else {
        if (on) { ctx.fillStyle = '#0c1450'; ctx.fillRect(x0 - 2, yy, listW + 4, rowH - 1); }
        G.text(ctx, r.label, x0 + 8, ty, r.dim ? C.grey : on ? C.white : C.lgrey);
        if (on) G.text(ctx, '>', x0, ty, C.orange);
        if (r.value) {
          var steps = on && changeable(r, i), v = r.value, maxc = Math.floor((listW - r.label.length * 8 - 24) / 8) - (steps ? 4 : 0);
          if (v.length > maxc) v = v.substr(0, Math.max(1, maxc));
          if (steps) v = '< ' + v + ' >';             // it can be stepped: LEFT / RIGHT, or tap its left or right side
          G.textR(ctx, v, x0 + listW, ty, waiting === i ? ((tick >> 3) % 2 ? C.orange : C.white) : C.blue);
        }
      }
      (function (idx, rr) { hit.push({ x: x0 - 4, y: yy, w: listW + 8, h: rowH, fn: function (d) { sel = idx; if (rr.fn) rr.fn(d); } }); })(i, r);
    }
    if (scroll > 0) G.textC(ctx, '^', cx, y - 10, C.lgrey);
    if (scroll + visible < rows.length) G.textC(ctx, 'v', cx, y + visible * rowH, C.lgrey);
    finish();
    drawPics();
  }
  // Rows at least 48 dp (CSS px) apart while the menu is used by touch
  function touchRow(base) { var sc = innerHeight / Math.max(1, H); return touch ? Math.max(base, Math.ceil(48 / sc)) : base; }
  function changeable(r, i) { return page !== 'main' && page !== 'buttons' && page !== 'states' && waiting !== i && r.value && r.value !== '>' && r.value !== 'GO' && !r.nav && !!r.fn; }
  // The footer: what the selected row does, then the buttons (not on a touch screen, and not on Linux, whose buttons differ)
  var footer = { h: 0, help: [], keys: '' };
  function footerFor(r) {
    var f = { h: 0, help: [], keys: '' };
    if (r && !r.head && page !== 'states' && page !== 'ach') {
      var t = HELP[page + ':' + r.label] || HELP[r.label] || (page === 'buttons' && r.label !== 'BACK' && r.label !== 'RESET TO DEFAULT' ? 'OK, THEN THE BUTTON YOU WANT FOR IT' : '');
      var maxc = Math.floor(((isLauncher() ? mainCol() : W) - 16) / 8), line = '';
      t.split(' ').forEach(function (w) { if (!w) return; if (line && (line + ' ' + w).length > maxc) { f.help.push(line); line = w; } else line = line ? line + ' ' + w : w; });
      if (line) f.help.push(line);
      f.help = f.help.slice(0, 2);
    }
    if (!touch && !info.linux && !confirm) {
      var sw = (info.settings || {}).swapOk, ok = sw ? 'B' : 'A', bk = sw ? 'A' : 'B', k = [];
      if (waiting >= 0) k.push(bk + ':CANCEL');
      else {
        k.push(ok + ':OK');
        if (page !== 'main' || info.mode === 'pause') k.push(bk + ':BACK');
        if (r && changeable(r, sel)) k.push('<>:CHANGE');
        if (page === 'states') k = [ok + ':TAP', bk + ':BACK'];
        if (page === 'ach') k = [];                // the page fills the screen; its BACK button says it
      }
      f.keys = k.join('  ');
    }
    f.h = (f.help.length ? f.help.length * 10 + 4 : 0) + (f.keys ? 12 : 0);
    return f;
  }
  function finish() {
    var launcher = isLauncher(), cx = launcher ? Math.round(mainCol() / 2) : W / 2;
    if (launcher) {                                // the footer in the column, on a dark band over the ground
      ctx.fillStyle = 'rgba(6,10,40,0.7)'; ctx.fillRect(0, H - 14 - footer.h, mainCol(), 14 + footer.h);
      G.text(ctx, 'V' + (info.version || ''), 4, H - 10, C.lgrey);     // the device line is under SYSTEM
    }
    var fy = H - 10;
    if (footer.keys) { G.textC(ctx, footer.keys, cx, fy, C.lgrey); fy -= 12; }
    for (var i = footer.help.length - 1; i >= 0; i--) { G.textC(ctx, footer.help[i], cx, fy, C.lgrey); fy -= 10; }
    if (confirm) drawConfirm();
    if (toastT > tick) {
      var tw = toastMsg.length * 8 + 12, toy = H - 30 - footer.h;
      ctx.fillStyle = C.navy; ctx.fillRect(cx - tw / 2, toy, tw, 14);
      G.textC(ctx, toastMsg, cx, toy + 3, C.white);
    }
  }

  // ------------------------------------------------------------------ SAVE STATES (DUAL PLAYBOOK 12-save-states.md)
  // Four cards, each with its picture, SLOT n, the date and SAVE / LOAD. SAVE on an empty slot saves at once; SAVE on a used one
  // and LOAD arm first (SURE?) and act on a second tap. One button armed at a time; BACK or 3 s disarms. LOAD on an empty slot,
  // and SAVE on the launcher (no game running), are dim. D-pad between the eight buttons and BACK, OK taps, BACK is BACK.
  var sf = 0, arm = null, stMsg = '', stMsgT = 0, stGrid = { cols: 2, rows: 2 }, stCol = 0;
  var MONTHS = ['JAN', 'FEB', 'MAR', 'APR', 'MAY', 'JUN', 'JUL', 'AUG', 'SEP', 'OCT', 'NOV', 'DEC'];
  function when(t) {
    if (!t) return 'EMPTY';
    var d = new Date(t), now = new Date(), yd = new Date(now.getTime() - 864e5), hm = d.getHours() + ':' + ('0' + d.getMinutes()).slice(-2);
    if (d.toDateString() === now.toDateString()) return 'TODAY ' + hm;
    if (d.toDateString() === yd.toDateString()) return 'YESTERDAY ' + hm;
    return MONTHS[d.getMonth()] + ' ' + d.getDate() + ' ' + hm;
  }
  function slotOf(n) { var l = info.slots || []; for (var i = 0; i < l.length; i++) if (l[i].n === n) return l[i]; return { n: n, time: 0 }; }
  function armed(n, act) { return arm && arm.n === n && arm.act === act && arm.until > tick; }
  function dim(n, act) { return act === 'save' ? info.mode !== 'pause' : !slotOf(n).time; }
  function press(n, act) {
    if (dim(n, act)) return;
    var used = !!slotOf(n).time;
    if ((act === 'load' || used) && !armed(n, act)) { arm = { n: n, act: act, until: tick + 60 }; stMsgT = 0; return; }     // 60 ticks of 50 ms
    arm = null;
    if (act === 'save') { var ok = H0.save(n); delete thumbs[n]; refreshInfo(); stMsg = ok ? 'SAVED TO SLOT ' + n : 'SAVE FAILED'; stMsgT = tick + 60; }
    else if (!H0.load(n)) { stMsg = 'LOAD FAILED'; stMsgT = tick + 60; }      // a load closes the menu; the game says LOADED SLOT n
  }
  function statesPad(k) {
    var c = stGrid.cols, R = stGrid.rows;
    if (k === 'back') { if (arm && arm.until > tick) arm = null; else back(); return; }
    if (k === 'ok') { if (sf === 8) back(); else press((sf >> 1) + 1, sf & 1 ? 'load' : 'save'); return; }
    if (sf === 8) { if (k === 'up') sf = Math.min(3, (R - 1) * c + stCol) * 2; else if (k === 'down') sf = Math.min(3, stCol) * 2; return; }
    var card = sf >> 1, cr = Math.floor(card / c), bx = (card % c) * 2 + (sf & 1);
    if (k === 'left' || k === 'right') { bx = Math.max(0, Math.min(2 * c - 1, bx + (k === 'left' ? -1 : 1))); card = cr * c + (bx >> 1); if (card < 4) sf = card * 2 + (bx & 1); }
    else if (k === 'up') { if (cr > 0) sf -= 2 * c; else { stCol = card % c; sf = 8; } }
    else if (k === 'down') { if (cr < R - 1 && card + c < 4) sf += 2 * c; else { stCol = card % c; sf = 8; } }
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
  function statesPage(y) {
    if (arm && arm.until <= tick) arm = null;
    var line = arm ? (arm.act === 'save' ? 'TAP AGAIN TO SAVE OVER SLOT ' + arm.n + '.' : 'TAP AGAIN TO LOAD SLOT ' + arm.n + '. PLAY SINCE THEN IS LOST.')
                   : stMsgT > tick ? stMsg : '';
    var maxc = Math.floor((W - 16) / 8), lines = [], cur = '';
    line.split(' ').forEach(function (w) { if (!w) return; if (cur && (cur + ' ' + w).length > maxc) { lines.push(cur); cur = w; } else cur = cur ? cur + ' ' + w : w; });
    if (cur) lines.push(cur);
    var bh = touchRow(14), backH = touchRow(16), gap = 6, lineH = 2 + 10 * Math.ceil('TAP AGAIN TO LOAD SLOT 1. PLAY SINCE THEN IS LOST.'.length / Math.max(1, maxc - 3));   // room for the longest line
    var top = y - 4, bottom = H - footer.h - 6 - backH - 4 - lineH, aw = Math.min(W - 12, 640), ah = bottom - top;
    var c = aw / Math.max(1, ah) > 3 ? 4 : W / H < 0.8 ? 1 : 2, R = 4 / c;
    stGrid = { cols: c, rows: R };
    var cw = Math.floor((aw - gap * (c - 1)) / c), ch = Math.floor((ah - gap * (R - 1)) / R), x0 = Math.round((W - (cw * c + gap * (c - 1))) / 2);
    for (var i = 0; i < 4; i++) {
      var n = i + 1, sl = slotOf(n), x = x0 + (i % c) * (cw + gap), yy = top + Math.floor(i / c) * (ch + gap), focus = sf >> 1 === i;
      ctx.fillStyle = focus ? '#0c1450' : '#060a28'; ctx.fillRect(x, yy, cw, ch);
      ctx.fillStyle = focus ? C.orange : C.navy;
      ctx.fillRect(x, yy, cw, 1); ctx.fillRect(x, yy + ch - 1, cw, 1); ctx.fillRect(x, yy, 1, ch); ctx.fillRect(x + cw - 1, yy, 1, ch);
      var im = sl.time ? thumbs[n] : null;
      if (sl.time && im === undefined) {
        thumbs[n] = null;
        var url = H0.thumb ? H0.thumb(n) : '';
        if (url) (function (k) { var img = new Image(); img.onload = function () { thumbs[k] = img; draw(); }; img.src = url; })(n);
      }
      var place = cardBody(x, yy, cw, ch, n, sl.time, im, bh, focus);
      // SAVE and LOAD
      var bx0 = place.bx, bw = Math.floor((place.bw - 4) / 2), by = place.by;
      ['save', 'load'].forEach(function (act, j) {
        var on = sf === i * 2 + j, hot = armed(n, act), off = dim(n, act), bx = bx0 + j * (bw + 4);
        ctx.fillStyle = hot ? '#3a1800' : off ? '#05081e' : C.navy; ctx.fillRect(bx, by, bw, bh);
        ctx.fillStyle = hot || on ? C.orange : off ? '#141a40' : C.blue; ctx.fillRect(bx, by, bw, 1); ctx.fillRect(bx, by + bh - 1, bw, 1);
        if (on) { ctx.fillRect(bx, by, 1, bh); ctx.fillRect(bx + bw - 1, by, 1, bh); }
        G.textC(ctx, hot ? 'SURE?' : act.toUpperCase(), bx + bw / 2, by + Math.floor((bh - 7) / 2), hot ? C.orange : off ? C.grey : C.white);
        (function (idx, nn, a) { hit.push({ x: bx, y: by, w: bw, h: bh, fn: function () { sf = idx; press(nn, a); } }); })(i * 2 + j, n, act);
      });
    }
    var ly = bottom + 2;
    lines.forEach(function (l, k) { G.textC(ctx, l, W / 2, ly + k * 10, arm ? C.orange : stMsg.indexOf('FAILED') >= 0 ? C.red : C.green); });
    var bw2 = 96, bx2 = Math.round((W - bw2) / 2), by2 = H - footer.h - 6 - backH, bon = sf === 8;
    ctx.fillStyle = bon ? '#0c1450' : '#000'; ctx.fillRect(bx2, by2, bw2, backH);
    ctx.fillStyle = bon ? C.orange : C.navy; ctx.fillRect(bx2, by2, bw2, 1); ctx.fillRect(bx2, by2 + backH - 1, bw2, 1);
    G.textC(ctx, 'BACK', W / 2, by2 + Math.floor((backH - 7) / 2), bon ? C.white : C.lgrey);
    hit.push({ x: bx2, y: by2, w: bw2, h: backH, fn: function () { sf = 8; arm = null; back(); } });
  }
  window.statesTest = function () { return { sf: sf, arm: arm && arm.until > tick ? arm.act + arm.n : '', grid: stGrid.cols + 'x' + stGrid.rows, msg: stMsgT > tick ? stMsg : '' }; };

  function drawConfirm() {
    hit.push({ x: 0, y: 0, w: W, h: H, fn: function () {} });
    var bh = touchRow(20), w = Math.min(W - 16, Math.max(confirm.q.length * 8 + 16, 120)), h = 24 + bh, x = Math.round((W - w) / 2), y = Math.round((H - h) / 2);
    ctx.fillStyle = '#000'; ctx.fillRect(x, y, w, h);
    ctx.fillStyle = C.orange; ctx.fillRect(x, y, w, 1); ctx.fillRect(x, y + h - 1, w, 1); ctx.fillRect(x, y, 1, h); ctx.fillRect(x + w - 1, y, 1, h);
    var q = confirm.q; if (q.length * 8 > w - 8) q = q.substr(0, Math.floor((w - 8) / 8));
    G.textC(ctx, q, W / 2, y + 8, C.white);
    var yes = confirm.sel === 0;
    var by = y + 20 + Math.floor((bh - 8) / 2);
    G.text(ctx, (yes ? '>' : ' ') + 'YES', x + w / 2 - 52, by, yes ? C.orange : C.lgrey);
    G.text(ctx, (!yes ? '>' : ' ') + 'NO', x + w / 2 + 12, by, !yes ? C.orange : C.lgrey);
    hit.push({ x: x, y: y + 20, w: w / 2, h: bh, fn: function () { var c = confirm; confirm = null; c.fn(); } });
    hit.push({ x: x + w / 2, y: y + 20, w: w / 2, h: bh, fn: function () { confirm = null; } });
  }

  refreshInfo(); build(); resize(); music();
  setInterval(function () {
    tick++;
    // the launcher's scene moves at 20 frames a second (0.50); other pages as before; nothing while the menu is hidden
    if (hidden) return;
    if (isLauncher() || tick % 4 === 0 || toastT >= tick || (page === 'states' && (arm || stMsgT >= tick))) draw();
  }, 50);
})();
