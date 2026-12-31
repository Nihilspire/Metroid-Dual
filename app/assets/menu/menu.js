/* menu.js - launcher and pause menu for Metroid Dual. Talks to MainActivity.Host (window.Host).
 * Drawn at NES resolution in the game's own font, styled after its title and password screens; laid out as Portrait of Ruin
 * Dual's menus are (0.58, Dual Playbook 05 "Launcher and pause"). */
(function () {
  'use strict';
  var G = NesGfx;
  var H0 = window.Host || {   // browser preview stub
    info: function () { return JSON.stringify({ version: 'dev', mode: 'launcher', rom: { present: false }, auto: false, settings: {}, slots: [], screens: {} }); },
    font: function () { return ''; }, binds: function () { return '[]'; }
  };
  var cv = document.getElementById('c'), ctx = cv.getContext('2d');
  var W = 256, H = 240, hidden = false, info = {}, page = 'main', sel = 0, scroll = 0, rows = [], tick = 0, toastMsg = '', toastT = 0;
  var thumbs = {}, binds = [], waiting = -1, devTime = 30;
  var touch = false;     // the last input was a finger: rows at least 48 dp apart, no button prompts
  var C = { white: G.css(0x30), blue: G.css(0x21), dblue: G.css(0x01), navy: G.css(0x02), orange: G.css(0x27), red: G.css(0x16),
            grey: G.css(0x00), lgrey: G.css(0x10), green: G.css(0x2A), yellow: G.css(0x28) };
  // Palette names as the FCEUmm core lists them, shortened to fit
  var PAL_NAMES = { 'default': 'DEFAULT', asqrealc: "ASQ'S REAL", 'restored-wii-vc': 'WII VC RESTORED', 'wii-vc': 'WII VC', rgb: 'RGB PPU',
    'yuv-v3': 'FBX YUV-V3', 'unsaturated-final': 'FBX UNSATURATED', 'sony-cxa2025as-us': 'SONY CXA2025AS', 'bmf-final2': 'BMF FINAL 2',
    'bmf-final3': 'BMF FINAL 3', 'smooth-fbx': 'FBX SMOOTH', 'composite-direct-fbx': 'FBX COMPOSITE', 'pvm-style-d93-fbx': 'FBX PVM D93',
    'ntsc-hardware-fbx': 'FBX NTSC', 'nes-classic-fbx-fs': 'NES CLASSIC', nescap: 'NESCAP', wavebeam: 'WAVEBEAM', 'digital-prime-fbx': 'FBX DIGITAL PRIME' };
  // The line under the buttons: what the picked one does. Keys: label, or page:label where a label means different things.
  var HELP = {
    'RESUME': 'BACK TO THE GAME', 'SAVE STATES': 'SAVE OR LOAD THE GAME IN ONE OF 4 SLOTS',
    'main:LINK PANEL': 'SLIDE THE LINK IN: STATUS, MAP AND WHERE TO GO NEXT',
    'SETTINGS': 'PICTURE, GAMEPLAY, THE LINK PANEL, BUTTONS', 'RESET GAME': 'RESTART AS IF THE NES WAS SWITCHED OFF AND ON',
    'QUIT TO TITLE': 'KEEP YOUR PLACE AND GO BACK TO THE LAUNCHER', 'CONTINUE': 'CARRY ON WHERE YOU LEFT OFF',
    'START GAME': 'START FROM THE TITLE SCREEN', 'PICK ROM': 'PICK YOUR METROID (USA) ROM FILE',
    'CHANGE ROM': 'PICK ANOTHER METROID (USA) ROM FILE', 'EXIT': 'CLOSE METROID DUAL',
    'PICTURE': 'SCREEN LAYOUT, 3D VIEW, SHAPE, COLORS, BORDERS', 'GAMEPLAY': 'SPEED, REWIND, SOUND, THE LAUNCHER',
    'settings:LINK PANEL': 'THE LINK: ON OR OFF, ITS TABS, GUIDE AND MAP', 'settings:TOUCH PAD': 'THE ON-SCREEN BUTTONS',
    'CONTROLLER BUTTONS': 'CHOOSE WHICH BUTTON DOES WHAT, AND THE COMBOS',
    'SIGNED CARDS': 'THE MISSION REPORTS YOU HAVE SIGNED',
    'TWO-SCREEN OPTIONS': 'SPLITTING ONE SCREEN, SWAPPING, A SECOND DISPLAY',
    'PICTURE SHAPE': '4:3 AS A TV SHOWED IT, SQUARE PIXELS (1:1), OR STRETCHED TO FILL', 'INTEGER SCALE': 'WHOLE-NUMBER SIZES ONLY: EVEN PIXELS, SMALLER PICTURE',
    'SMOOTH PICTURE': "SOFTENS THE EDGES OF THE 2D PICTURE'S PIXELS", 'COLORS': 'WHICH NES COLOR PALETTE TO USE',
    'picture:BORDERS': "FRAMES IN THE AREA'S STYLE BESIDE THE PICTURE", 'picture:3D VIEW': 'THE GAME REBUILT IN 3D, AND HOW IT LOOKS',
    'SHOW FPS': 'FRAME RATE AND SOUND BUFFER IN THE CORNER', 'SPLIT': 'HOW ONE SCREEN IS SHARED BY THE GAME AND THE LINK',
    'HINGE GAP': 'ROOM LEFT FOR A HINGE BETWEEN THE TWO HALVES', 'SWAP SCREENS': 'PUT THE GAME ON THE OTHER SCREEN',
    'LINK SIDE PANEL': 'THE LINK BESIDE THE GAME ON ONE SCREEN', 'SECOND DISPLAY': 'THE LINK ON A SECOND SCREEN OR TV',
    '3d:3D VIEW': 'THE 2D GAME OR THE 3D VIEW', 'CAMERA': 'WHERE THE 3D CAMERA LOOKS FROM', 'BLOCK DEPTH': 'HOW DEEP THE 3D BLOCKS ARE',
    'FILL SCREEN': 'THE ROOMS GO ON PAST THE NES SCREEN, EDGE TO EDGE', 'BACK WALL': 'HOW FAR BACK THE BACKGROUND TILES SIT',
    'BACKDROP': 'A DIM ROCK WALL BEHIND THE ROOM', 'LIGHT ON SAMUS': 'A LAMP THAT FOLLOWS SAMUS',
    '3d:BORDERS': "FRAMES BESIDE THE PICTURE WHEN IT DOESN'T FILL THE SCREEN", 'touch:TOUCH PAD': 'AUTO: HIDDEN WHILE A CONTROLLER IS CONNECTED',
    'PAD OPACITY': 'HOW SOLID THE TOUCH PAD LOOKS', 'SWAP OK/BACK': 'OFF: A CONFIRMS, B GOES BACK. ON: THE OTHER WAY ROUND',
    'GAME SOUND': "THE GAME'S MUSIC AND SOUND EFFECTS", 'MENU MUSIC': 'MUSIC ON THE LAUNCHER',
    'NO SLOWDOWN': 'EXTRA NES SPEED WHEN THE SCREEN GETS BUSY', 'PLAYTEST CODES': 'CHEATS FOR TESTING',
    'SKIP LAUNCHER': 'START STRAIGHT INTO YOUR LAST GAME', 'APP TOUR': 'A SHORT TOUR OF THE LAUNCHER', 'BACK TO DEFAULTS': 'EVERY BUTTON AND COMBO BACK AS IT WAS',
    'REWIND': 'HOLD REWIND IN PLAY TO GO BACK IN TIME: L3 AND X AT FIRST',      // 0.57
    'panel:LINK PANEL': 'OFF: THE GAME ALONE, WITH NO ARROW AND NO SECOND SCREEN', 'TAB SIZE': "HOW TALL THE LINK'S TABS ARE",
    'GUIDE': 'WHERE TO GO NEXT, UNDER THE MAP', 'MAP ITEMS': 'ITEMS ON THE MAP: WHERE YOU HAVE BEEN, ALL, OR NONE',
    'ALL ROOMS': 'THE WHOLE MAP, ROOMS YOU HAVE NOT SEEN TOO', 'MAP ZOOM': 'CLOSE TO SAMUS, OR THE WHOLE MAP',
    'INFINITE ENERGY': 'ENERGY STAYS FULL', 'INFINITE MISSILES': 'MISSILES STAY FULL', 'GIVE ALL ITEMS': 'EVERY POWER-UP, 6 TANKS, 255 MISSILES',
    'ICE / WAVE BEAM': 'SWAP THE BEAM', 'REFILL ENERGY + MISSILES': 'BOTH FULL, ONCE', 'KRAID DEFEATED': 'AS IF HE WAS DOWN', 'RIDLEY DEFEATED': 'AS IF HE WAS DOWN',
    'SET PLAY TIME': "THE ENDING GOES BY IT", 'START ESCAPE TIMER': 'THE COUNTDOWN AFTER MOTHER BRAIN', 'MISSION REPORT ON/OFF': 'THE ENDING CARD ON THE LINK',
    // RetroAchievements (0.50)
    'ACHIEVEMENTS': 'WHAT YOU HAVE UNLOCKED AND WHAT IS LEFT', 'settings:RETROACHIEVEMENTS': 'SOFTCORE ACHIEVEMENTS FROM RETROACHIEVEMENTS.ORG',
    'ra:RETROACHIEVEMENTS': 'ON: YOUR UNLOCKS GO TO RETROACHIEVEMENTS.ORG', 'LOG IN': 'YOUR RETROACHIEVEMENTS.ORG NAME AND PASSWORD',
    'LOG OUT': 'FORGET THE LOGIN ON THIS DEVICE', 'LOGGING IN...': 'WAITING FOR RETROACHIEVEMENTS.ORG'
  };
  // The line under the title on the pages below the first: where you are (DUAL on the launcher and the pause menu)
  var TITLES = { settings: 'SETTINGS', picture: 'SETTINGS > PICTURE', two: 'SETTINGS > PICTURE > TWO SCREENS', '3d': 'SETTINGS > PICTURE > 3D VIEW',
    play: 'SETTINGS > GAMEPLAY', dev: 'SETTINGS > GAMEPLAY > CODES', panel: 'SETTINGS > LINK PANEL', touch: 'SETTINGS > TOUCH PAD',
    buttons: 'SETTINGS > CONTROLLER BUTTONS', ra: 'SETTINGS > RETROACHIEVEMENTS', states: 'SAVE STATES', cards: 'SIGNED CARDS' };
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
  window.show = function (mode) {
    hidden = false; refreshInfo(); page = 'main'; sel = 0; scroll = 0; askRow = null; thumbs = {}; arm = null; stack = []; toastT = 0; wantSel = true;
    waiting = -1; build(); firstPick(); draw(); music();
  };
  /** A message from the app: in the line under the buttons, or on a page without one in a box near its foot. */
  window.toast = function (m) { toastMsg = m; toastT = tick + 60; draw(); };
  // CONTROLLER BUTTONS (0.57): the row changed; -1 cancelled (BACK); -2 refused (a combo's key the same as the COMBO KEY)
  window.onRebind = function (i) {
    waiting = -1; loadBinds(); build();
    if (i === -1) toast('NOT CHANGED'); else if (i === -2) toast('NOT CHANGED: THAT IS THE COMBO KEY');
    else if (binds[i]) toast(binds[i].name + ': ' + (binds[i].keys.length ? binds[i].keys.join(' / ') : 'NONE')); else draw();
  };

  var sized = false;
  function resize() {
    // a page that's hidden (LINK PANEL: OFF, the menu in play) is 0 x 0, and 256 / 0 rows would never end: the size stays as it was.
    // A sliver is held to a shape that can be drawn (River King Dual 0.27's fault, 0.58)
    if (!(innerWidth >= 1 && innerHeight >= 1) && sized) return;
    sized = true;
    var r = Math.max(0.25, Math.min(8, (innerWidth || 256) / (innerHeight || 240)));
    if (r >= 1) { H = 240; W = Math.max(256, Math.round(240 * r)); } else { W = 256; H = Math.round(256 / r); }
    cv.width = W; cv.height = H; ctx.imageSmoothingEnabled = false; wantSel = true;
    if (pv) {                                      // RA's pictures (0.50): over the menu, at the screen's own pixels
      var dpr = window.devicePixelRatio || 1;
      pv.width = Math.max(1, Math.round(innerWidth * dpr)); pv.height = Math.max(1, Math.round(innerHeight * dpr));
    }
    draw();
  }
  addEventListener('resize', resize);

  // ------------------------------------------------------------------ pages
  // 0.58: laid out as Portrait of Ruin Dual 0.58-0.60 is (the user: "Bring menu layout and options up to the new standard set
  // by PoR"; Dual Playbook 05 "Launcher and pause"). Every page is one column of buttons, all the same width, a setting as NAME: VALUE
  // (each press its next value), with the title above, where you are under it and one message under the column. The launcher
  // has six rows; everything else is on a page under SETTINGS, which has 8 rows at most: a new setting goes on one of its pages.
  function set(k, v) { H0.set(k, String(v)); info.settings[k] = v; }
  function cycle(k, list, dir) {
    var i = list.indexOf(String(info.settings[k] == null ? list[0] : info.settings[k])); i = (i + (dir || 1) + list.length) % list.length; set(k, list[i]);
  }
  function onoff(v) { return v ? 'ON' : 'OFF'; }
  function ls(k, d) { try { var v = JSON.parse(localStorage.getItem(k)); return v == null ? d : v; } catch (e) { return d; } }
  // The Link page's own settings (LINK PANEL, 0.58): the two pages share the file:// origin's store; the app passes each change on
  function linkOpts() {
    var o = ls('md.opts', {}), r = { reveal: false, markers: 'explored', guide: true, zoom: 'near', tabSize: 0 };
    for (var k in o) r[k] = o[k];
    return r;
  }
  function setLink(k, v) {
    var o = linkOpts(), m = { opts: {} }; o[k] = v; m.opts[k] = v;
    try { localStorage.setItem('md.opts', JSON.stringify(o)); } catch (e) {}
    if (H0.tellLink) H0.tellLink(JSON.stringify(m));
  }
  /** Two screens found: the app says (info.screens.two), or where Link is does; null when neither is known. */
  function twoScreens() {
    var sc = info.screens || {};
    return sc.two != null ? !!sc.two : sc.how ? sc.how === 'hinge' || sc.how === 'external' : null;
  }
  var LAYOUTS = { auto: 'AUTO', single: 'SINGLE SCREEN', second: 'SECOND SCREEN' };
  function layoutHelp(l) {
    var how = (info.screens || {}).how;
    if (l === 'single') return 'THE LINK SLIDES IN OVER THE GAME FROM AN ARROW ON THE RIGHT EDGE';
    if (l === 'second') return 'THE LINK ON A SCREEN OF ITS OWN. WITH NONE, PAUSE > LINK PANEL PUTS IT OVER THE GAME';
    if ((info.settings || {}).linkOn === false) return 'THE LINK PANEL IS OFF (SETTINGS > LINK PANEL)';
    if (how === 'split' || how === 'side') return 'THE LINK IS WHERE TWO-SCREEN OPTIONS PUT IT';
    if (how === 'panel' && twoScreens()) return 'SECOND DISPLAY IS OFF IN TWO-SCREEN OPTIONS: THE LINK SLIDES IN FROM AN ARROW';
    return twoScreens() ? 'TWO SCREENS FOUND: THE LINK HAS ONE TO ITSELF' : 'ONE SCREEN FOUND: THE LINK SLIDES IN FROM AN ARROW ON THE RIGHT EDGE';
  }

  function build() {
    var s = info.settings || {}, rom = info.rom || {}, lin = !!info.linux, pause = info.mode === 'pause';
    rows = [];
    // a row that does something; a setting (vals: every value it can show, so the buttons' width never changes); a page's row
    var act = function (label, fn, more) { var r = { label: label, fn: fn }; for (var k in more || {}) r[k] = more[k]; rows.push(r); };
    var opt = function (label, value, fn, vals, more) { var r = { label: label, value: value, fn: fn, vals: vals, step: true }; for (var k in more || {}) r[k] = more[k]; rows.push(r); };
    var flag = function (label, k, def, more) { var on = def ? s[k] !== false : !!s[k]; opt(label, onoff(on), function () { set(k, !on); }, ['OFF'], more); };
    var sub = function (label, p, value) { rows.push({ label: label, value: value || '', vals: value ? ['OFF'] : null, nav: true, fn: function () { go(p); } }); };
    var backRow = function () { rows.push({ label: 'BACK', fn: back }); };
    var noRom = rom.present ? '' : 'PICK YOUR ROM FIRST';
    if (page === 'main') {
      if (pause) {
        act('RESUME', function () { H0.resume(); });
        if (!info.linkShown && s.linkOn !== false) act('LINK PANEL', function () { H0.showLink(true); });
        act('SAVE STATES', function () { go('states'); });
        if (raSet()) act('ACHIEVEMENTS', openAch);                // 0.50: while a set is loaded
        if (hallList().length) act('SIGNED CARDS', openCards);    // 0.58: once a card is signed
        act('SETTINGS', function () { go('settings'); });
        act('QUIT TO TITLE', function () { H0.quit(); });
      } else {
        if (rom.present && info.auto) act('CONTINUE', function () { H0.start(true); });
        act('START GAME', function () { H0.start(false); }, { dim: noRom,
          ask: info.auto ? 'PRESS AGAIN TO START OVER, LOSING CONTINUE' : '' });
        act('SAVE STATES', function () { go('states'); }, { dim: noRom });     // the same page; SAVE is dim
        act(rom.present ? 'CHANGE ROM' : 'PICK ROM', function () { H0.pickRom(); });
        act('SETTINGS', function () { go('settings'); });
        act('EXIT', function () { H0.exit(); });
      }
    } else if (page === 'states') {             // the cards are drawn and driven by statesPage / statesPad
      (info.slots || []).forEach(function (sl) { rows.push({ label: 'SLOT ' + sl.n, slot: sl.n, time: sl.time }); });
      backRow();
    } else if (page === 'settings') {
      sub('PICTURE', 'picture');
      sub('GAMEPLAY', 'play');
      if (!lin) sub('LINK PANEL', 'panel');
      if (!lin) sub('TOUCH PAD', 'touch');
      act('CONTROLLER BUTTONS', function () { loadBinds(); go('buttons'); }, { nav: true });
      // 0.50: RetroAchievements, softcore, off at first (Dual Playbook 13); the row says whether it's on
      if (info.ra) sub('RETROACHIEVEMENTS', 'ra', onoff(info.ra.on));
      if (!pause && hallList().length) act('SIGNED CARDS', openCards, { nav: true });      // the pause menu has it on its first page
      backRow();
    } else if (page === 'ra') {
      // RETROACHIEVEMENTS (0.50, Wario Land 2 Dual's page): LOG IN opens the app's own box for the name and password
      // (the password never comes to this page); only the token RetroAchievements gives back is kept.
      var ra = info.ra || {};
      opt('RETROACHIEVEMENTS', onoff(ra.on), function () { H0.raOn(!ra.on); }, ['OFF']);
      if (ra.user) act('LOG OUT', function () { H0.raLogout(); });
      else act(ra.state === 'busy' ? 'LOGGING IN...' : 'LOG IN', function () { H0.raLogin(); }, { dim: ra.state === 'busy' ? 'WAITING FOR RETROACHIEVEMENTS.ORG' : '' });
      if (raSet()) act('ACHIEVEMENTS', openAch, { nav: true });
      backRow();
    } else if (page === 'picture') {
      // SCREEN LAYOUT (0.56's LAYOUT; AUTO, the default, from 0.58): where Link goes
      var lay0 = LAYOUTS[s.layout] ? s.layout : 'auto';
      if (!lin) opt('SCREEN LAYOUT', LAYOUTS[lay0], function (d) { cycle('layout', ['auto', 'single', 'second'], d); }, ['SECOND SCREEN'],
        { help: layoutHelp(lay0), helps: [layoutHelp('auto'), layoutHelp('single'), layoutHelp('second')] });
      if (lin) flag('SWAP SCREENS', 'swap');
      else if (lay0 !== 'single' && s.linkOn !== false) sub('TWO-SCREEN OPTIONS', 'two');     // SINGLE SCREEN uses none of them
      if (!info.no3d) sub('3D VIEW', '3d', onoff(s.dev3d));
      opt('PICTURE SHAPE', { '4:3': '4:3', pixel: 'PIXEL 1:1', stretch: 'STRETCH' }[s.aspect] || '4:3', function (d) { cycle('aspect', ['4:3', 'pixel', 'stretch'], d); }, ['PIXEL 1:1']);
      if (s.aspect === 'pixel' || lin) flag('INTEGER SCALE', 'integer');                      // it only works on square pixels
      if (!lin) flag('SMOOTH PICTURE', 'smooth');                                             // 0.58
      opt('COLORS', PAL_NAMES[s.palette || 'default'] || String(s.palette).toUpperCase(), function (d) { cycle('palette', PALETTES, d); }, ['FBX DIGITAL PRIME']);
      if (!lin) flag('BORDERS', 'bezels');
      flag('SHOW FPS', 'stats');
      backRow();
    } else if (page === 'two') {
      opt('SPLIT', { auto: 'AUTO', off: 'OFF', lr: 'SIDE BY SIDE', tb: 'TOP + BOTTOM' }[s.split] || 'AUTO', function (d) { cycle('split', ['auto', 'off', 'lr', 'tb'], d); }, ['TOP + BOTTOM']);
      if (s.split === 'lr' || s.split === 'tb') opt('HINGE GAP', (s.gap || 0) + 'DP', function (d) { cycle('gap', ['0', '16', '26', '34', '40'], d); });
      flag('SWAP SCREENS', 'swap');
      flag('LINK SIDE PANEL', 'side');
      flag('SECOND DISPLAY', 'useExternal');
      backRow();
    } else if (page === '3d') {
      flag('3D VIEW', 'dev3d');
      opt('CAMERA', String(s.cam3d || 'tilt').toUpperCase(), function (d) { cycle('cam3d', ['tilt', 'diorama', 'side', 'low', 'far'], d); }, ['DIORAMA']);
      opt('BLOCK DEPTH', String(s.depth3d || 16), function (d) {
        var v = (s.depth3d || 16) + 4 * (d || 1); if (v > 48) v = 4; if (v < 4) v = 48; set('depth3d', v); });
      flag('FILL SCREEN', 'wide3d', true);
      opt('BACK WALL', { near: 'NEAR', far: 'DEEP', off: 'OFF' }[s.back3d] || 'NEAR', function (d) { cycle('back3d', ['near', 'far', 'off'], d); }, ['NEAR']);
      flag('BACKDROP', 'cave3d');
      flag('LIGHT ON SAMUS', 'light3d');
      if (!lin) flag('BORDERS', 'border3d', true);
      backRow();
    } else if (page === 'play') {
      flag('NO SLOWDOWN', 'overclock', true);
      flag('REWIND', 'rewind', true);                                                         // 0.57: on at first
      flag('GAME SOUND', 'audio');
      if (window.Music && window.AudioContext) opt('MENU MUSIC', onoff(s.music !== false), function () { set('music', !(s.music !== false)); music(); }, ['OFF']);
      flag('SKIP LAUNCHER', 'skipLauncher');
      if (pause) act('RESET GAME', function () { H0.reset(); }, { ask: 'PRESS AGAIN TO RESET THE GAME. PLAY SINCE YOUR LAST SAVE IS LOST' });
      else act('APP TOUR', function () {                          // 0.56: back to the launcher, at the first step
        stack = []; page = 'main'; sel = 0; scroll = 0; wantSel = true; tourAsked = true; tourStep = 0; build(); });
      if (s.devUnlock) sub('PLAYTEST CODES', 'dev');
      backRow();
    } else if (page === 'panel') {
      // LINK PANEL (0.58, Portrait of Ruin Dual's): the Link itself on or off, then its page's own settings, which wait while it's off
      var lo = linkOpts(), off = s.linkOn === false ? 'THE LINK PANEL IS OFF' : '', w = { dim: off };
      flag('LINK PANEL', 'linkOn', true);
      opt('TAB SIZE', ['NORMAL', 'LARGE', 'LARGER'][lo.tabSize] || 'NORMAL', function (d) { setLink('tabSize', ((lo.tabSize || 0) + (d || 1) + 3) % 3); }, ['NORMAL'], w);
      opt('GUIDE', onoff(lo.guide), function () { setLink('guide', !lo.guide); }, ['OFF'], w);
      opt('MAP ITEMS', String(lo.markers).toUpperCase(), function (d) {
        var l = ['explored', 'all', 'off']; setLink('markers', l[(l.indexOf(lo.markers) + (d || 1) + 3) % 3]); }, ['EXPLORED'], w);
      opt('ALL ROOMS', onoff(lo.reveal), function () { setLink('reveal', !lo.reveal); }, ['OFF'], w);
      opt('MAP ZOOM', lo.zoom === 'whole' ? 'WHOLE' : 'CLOSE', function () { setLink('zoom', lo.zoom === 'whole' ? 'near' : 'whole'); }, ['WHOLE'], w);
      backRow();
    } else if (page === 'touch') {
      opt('TOUCH PAD', String(s.touch || 'auto').toUpperCase(), function (d) { cycle('touch', ['auto', 'on', 'off'], d); }, ['AUTO']);
      opt('PAD OPACITY', (s.padOpacity || 70) + '%', function (d) {
        var v = (s.padOpacity || 70) + 10 * (d || 1); if (v > 100) v = 20; if (v < 20) v = 100; set('padOpacity', v); }, ['100%']);
      backRow();
    } else if (page === 'dev') {
      flag('INFINITE ENERGY', 'codeEnergy');
      flag('INFINITE MISSILES', 'codeMissiles');
      var code = function (label, what) { act(label, function () { toast(H0.dev(what)); }); };
      code('GIVE ALL ITEMS', 'items');
      code('ICE / WAVE BEAM', 'ice');
      code('REFILL ENERGY + MISSILES', 'refill');
      code('KRAID DEFEATED', 'kraid');
      code('RIDLEY DEFEATED', 'ridley');
      opt('SET PLAY TIME', (devTime / 60 | 0) + ':' + ('0' + devTime % 60).slice(-2), function (d) {
        var l = [30, 58, 60, 147, 149, 324, 326, 1799, 1803], i = l.indexOf(devTime); devTime = l[(i + (d < 0 ? l.length - 1 : 1)) % l.length];
        toast(H0.dev('time:' + devTime)); }, ['30:03']);
      code('START ESCAPE TIMER', 'escape');
      code('MISSION REPORT ON/OFF', 'report');
      backRow();
    } else if (page === 'buttons') {
      // every function, then COMBOS: the COMBO KEY and each combo as 'L3 & L1' (0.57, Dual Playbook 05 'Remapping', 'Combos'), then
      // which button is OK in the menus. bind: the row's index in the app's list (Keymap's rows), which H0.rebind takes.
      var ck = '';
      binds.forEach(function (b, i) {
        if (b.head) { rows.push({ head: b.head }); ck = (b.keys || [])[0] || ''; }
        rows.push({ label: b.name, bind: i, combo: !!ck && !b.head, ck: ck, comboKey: !!b.head,
          value: waiting === i ? 'PRESS...' : (b.keys.length ? b.keys.join(' / ') : 'NONE'), fn: function () {
          waiting = i; H0.rebind(i); build();
        } });
      });
      if (!lin) { rows.push({ head: 'MENUS' }); flag('SWAP OK/BACK', 'swapOk'); }
      act('BACK TO DEFAULTS', function () { H0.resetBinds(); loadBinds(); build(); toast('DEFAULT BUTTONS BACK'); });
      backRow();
    }
    var first = firstSelectable(); if (sel < first || sel >= rows.length || rows[sel].head) sel = sel >= rows.length ? rows.length - 1 : first;
    if (sel < 0) sel = 0;
    if (askRow && !rows.some(function (r) { return r.label === askRow.label && r.ask; })) askRow = null;
  }
  function loadBinds() { try { binds = JSON.parse(H0.binds()); } catch (e) { binds = []; } }
  function firstSelectable() { for (var i = 0; i < rows.length; i++) if (!rows[i].head) return i; return 0; }
  /** The launcher before there's a ROM starts on PICK ROM. */
  function firstPick() { if (page === 'main' && info.mode !== 'pause' && !(info.rom || {}).present) pickRow('PICK ROM'); }
  function pickRow(label) { for (var i = 0; i < rows.length; i++) if (rows[i].label === label) { sel = i; return true; } return false; }
  var stack = [];
  function go(p) {
    stack.push([page, sel, rows[sel] ? rows[sel].label : '']); page = p; sel = 0; scroll = 0; wantSel = true; arm = null; stMsgT = 0; askRow = null;
    refreshInfo(); sf = p === 'states' && info.mode !== 'pause' ? 1 : 0; build();
  }
  /** Back to the page before, on the row that opened this one (gone, as SIGNED CARDS with its last card: the row at its place). */
  function back() {
    if (waiting >= 0) { waiting = -1; H0.cancelRebind(); build(); return; }
    if (askRow) { askRow = null; return; }
    if (!stack.length) { if (info.mode === 'pause') H0.resume(); return; }
    var s = stack.pop(); page = s[0]; sel = s[1]; scroll = 0; wantSel = true; refreshInfo(); build(); pickRow(s[2]);
  }
  // A row that asks first: the first press turns its button red (SURE?) and says what the second does; 5 s, a move or B lets it go. A
  // double tap isn't an answer.
  var askRow = null;
  function asking(r) { return !!(r && r.ask && askRow && askRow.label === r.label && askRow.until > tick); }
  function pressRow(i, d) {
    var r = rows[i]; if (!r || r.head) return;
    if (r.dim) { askRow = null; return; }
    if (r.ask) {
      if (!asking(r)) { askRow = { label: r.label, at: tick, until: tick + 100 }; return; }
      if (tick - askRow.at < 7) return;
      askRow = null;
    } else askRow = null;
    if (r.fn) r.fn(d || 1);
  }
  // ------------------------------------------------------------------ RetroAchievements (0.50, Dual Playbook 13)
  // Wario Land 2 Dual 0.15's pages in Metroid's colours: the RETROACHIEVEMENTS page under SETTINGS, and ACHIEVEMENTS. All
  // of RetroAchievements' words come made plain for the game's font (Ra.plain) and are drawn in capitals here: the font's
  // lower-case v is the menus' down arrow.
  function raSet() { var r = info.ra; return !!(r && r.on && r.game); }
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
    var r = info.ra || {}, l = [], n = msgCols();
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
    add('RCHEEVOS (MIT)', C.grey);                   // RetroAchievements' library (SYSTEM's line until 0.57)
    return l;
  }
  // Ra.say's line: the page's own lines say the same while it's open, so a toast elsewhere. One that won't fit (RA's own
  // words after it) is shortened to its start: the RETROACHIEVEMENTS page has the rest
  window.say = function (m) {
    m = up(m);
    var n = page === 'ach' || page === 'states' || page === 'cards' ? Math.max(8, Math.floor((W - 24) / 8)) : 120;      // the line under the buttons wraps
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
    if (!pics.length) return;
    var sx = pv.width / W, sy = pv.height / H;
    var tb = toastT > tick ? [W / 2 - (toastMsg.length * 8 + 24) / 2, H - 36 - footer.h, toastMsg.length * 8 + 24, 26] : null;
    pctx.imageSmoothingEnabled = true;
    if ('imageSmoothingQuality' in pctx) pctx.imageSmoothingQuality = 'high';
    pics.forEach(function (p) {
      var im = p.im || picImg(p.u), tall = p.t || p.s;
      if (!im) return;
      pctx.imageSmoothingEnabled = !p.im;                          // a signature's ink (SIGNED CARDS, 0.58) keeps its hard pixels
      if (tb && p.x < tb[0] + tb[2] && p.x + p.s > tb[0] && p.y < tb[1] + tb[3] && p.y + tall > tb[1]) return;   // under the toast
      pctx.save();
      if (p.clip) { pctx.beginPath(); pctx.rect(p.clip[0] * sx, p.clip[1] * sy, p.clip[2] * sx, p.clip[3] * sy); pctx.clip(); }
      var x = Math.round(p.x * sx), y = Math.round(p.y * sy), w = Math.round((p.x + p.s) * sx) - x, h = Math.round((p.y + tall) * sy) - y;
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
    if (page !== 'main' || info.mode === 'pause') { kon = 0; return false; }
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
    touch = false; wantSel = true;
    if (tourOn()) { tourPad(k); refreshInfo(); build(); draw(); return; }   // 0.56: the tour takes the pad while it's up
    toastT = 0;                                                             // the message has been read; what this press says comes after
    if (konami(k)) { askRow = null; refreshInfo(); build(); draw(); return; }      // the final A doesn't also pick a menu item
    if (waiting >= 0) { if (k === 'back') back(); draw(); return; }
    if (page === 'states') { statesPad(k); refreshInfo(); build(); draw(); return; }
    if (page === 'cards') { cardsPad(k); refreshInfo(); build(); draw(); return; }
    if (page === 'ach') { achPad(k); draw(); return; }                // 0.50: a pad move only moves the mark
    if (k === 'up' || k === 'down') {
      var d = k === 'up' ? -1 : 1, i = sel; askRow = null;
      do { i = (i + d + rows.length) % rows.length; } while (rows[i].head && i !== sel);
      sel = i;
    } else if (k === 'ok') pressRow(sel, 1);
    else if (k === 'left' || k === 'right') {
      // beside another column: across to it; in one column: the setting's value before or after
      var r = rows[sel], dd = k === 'left' ? -1 : 1;
      if (!sideways(dd) && r && r.step && !(lay && lay.cols > 1)) pressRow(sel, dd); else askRow = null;
    }
    else if (k === 'back') back();
    refreshInfo(); build(); draw();
  };
  /** Across to the column on that side, the row nearest the same height (from the last drawing); false if there is none. */
  function sideways(d) {
    var at = lay && lay.cells[sel], best = -1, far = 1e9;
    if (!at) return false;
    lay.cells.forEach(function (c, i) {
      if (!c || c.band !== at.band || c.c !== at.c + d || !rows[i] || rows[i].head) return;
      var dy = Math.abs(c.y - at.y); if (dy < far) { far = dy; best = i; }
    });
    if (best < 0) return false;
    sel = best; return true;
  }

  // Taps act when the finger is lifted, on what was under it as it landed (the first touch makes the rows taller); a drag scrolls.
  var hit = [], press0 = null;
  cv.addEventListener('pointerdown', function (e) {
    Mu.resume();
    var x = e.clientX * W / innerWidth, y = e.clientY * H / innerHeight, b = null;
    for (var i = hit.length - 1; i >= 0 && !b; i--) if (x >= hit[i].x && x < hit[i].x + hit[i].w && y >= hit[i].y && y < hit[i].y + hit[i].h) b = hit[i];
    press0 = { b: b, x: x, y0: e.clientY, x0: e.clientX, y: e.clientY, moved: false, id: e.pointerId };
    if (e.pointerType !== 'mouse' && !touch) { touch = true; wantSel = true; draw(); }
  });
  cv.addEventListener('pointermove', function (e) {
    var p = press0; if (!p || p.id !== e.pointerId) return;
    if (Math.abs(e.clientY - p.y0) > 10 || Math.abs(e.clientX - p.x0) > 10) p.moved = true;
    if (!p.moved) return;
    var dy = (e.clientY - p.y) * H / innerHeight;
    if (page === 'ach') { if (Math.abs(dy) >= 1) { achTop = Math.max(0, achTop - Math.round(dy)); p.y = e.clientY; draw(); } return; }   // by the pixel
    var step = lay && lay.scrolls ? lay.pitch : 0;
    if (step && Math.abs(dy) >= step) { scroll = Math.max(0, scroll - Math.trunc(dy / step)); p.y = e.clientY; draw(); }
  });
  cv.addEventListener('pointercancel', function () { press0 = null; });
  cv.addEventListener('pointerup', function (e) {
    var p = press0; press0 = null;
    if (!p || p.moved || !p.b) return;
    toastT = 0;
    p.b.fn(p.x - p.b.x < p.b.w / 4 ? -1 : 1); refreshInfo(); build(); draw();
  });
  // ------------------------------------------------------------------ drawing
  // The backdrop (0.50): the surface of Zebes at night in pixel art drawn here (scene.js, MScene; the user: "make a pixel
  // art launcher skin like the newer DUAL projects have", Dual Playbook 05). 0.1-0.49: random stars on black.
  function isLauncher() { return page === 'main' && info.mode !== 'pause'; }
  var LW = 136;                  // the launcher's buttons are at least this wide, so the scene's place beside them is the same on every page
  /** Where the scene's planet and spires go: right of the buttons, or between the title and them where a tall screen has the room. The
   *  same on every page, so the scene's still layer is drawn once a size. */
  function sceneBox() {
    if (W >= H * 1.2 || H < 340) { var x = Math.round(W / 2 + LW / 2 + 6); return { x: x, y: 4, w: W - x - 4, h: H - 20 }; }
    return { x: 4, y: 64, w: W - 8, h: Math.max(40, H - 196 - 64) };
  }
  function backdrop() {
    if (window.MScene) MScene.draw(ctx, W, H, tick, sceneBox());
    else { ctx.fillStyle = '#000'; ctx.fillRect(0, 0, W, H); }
  }
  /** A title over the sky: a dark drop under it so it reads. */
  function titleText(s, cx, y, col, sc) { G.textC(ctx, s, cx + 1, y + 1, '#000', sc); G.textC(ctx, s, cx, y, col, sc); }
  /** The title and what's under it: DUAL, or the page's place (TITLES). Size 2, or 1 where the page needs the room. */
  function headH(size) { return size === 2 ? (TITLES[page] ? 50 : 58) : 34; }
  function drawHead(size) {
    var cx = W / 2, t = TITLES[page];
    titleText('METROID', cx, size === 2 ? 9 : 4, C.orange, size + 1);
    if (t && t.length * 8 > W - 8) t = t.replace(/^SETTINGS > /, '');
    titleText(t || 'DUAL', cx, size === 2 ? 37 : 23, C.blue, t || size === 1 ? 1 : 2);
  }

  // The message under the buttons: [text, colour] lines. The launcher's first line is the ROM's.
  function msgCols() { return Math.floor((Math.min(W, 440) - 10) / 8); }
  function romLine() {
    var rom = info.rom || {};
    return !rom.present ? ['NO ROM SELECTED', C.red] : rom.ok ? ['METROID (USA) - OK', C.green] : ['UNKNOWN ROM ' + (rom.crc || '').toUpperCase(), C.yellow];
  }
  function helpOf(r) { return !r || r.head ? '' : page === 'buttons' && r.bind != null ? buttonsHelp(r) : r.dim || r.help || HELP[page + ':' + r.label] || HELP[r.label] || ''; }
  /** CONTROLLER BUTTONS' line: what to do with the picked row, and while it waits, what to press (0.57; 0.58's words are Portrait of
   *  Ruin Dual's). */
  function buttonsHelp(r, wait) {
    if (wait || waiting === r.bind) return (r.combo ? 'PRESS THE BUTTON TO USE WITH ' + r.ck + ' FOR ' + r.label : r.comboKey ? 'PRESS THE NEW COMBO KEY' : 'PRESS THE BUTTON FOR ' + r.label) + '. BACK CANCELS';
    return r.combo ? 'HOLD ' + r.ck + ', THEN PRESS THE OTHER. PICK ONE TO CHANGE IT' : r.comboKey ? 'HELD WITH ANOTHER BUTTON FOR A COMBO. PICK IT TO CHANGE IT'
                   : 'PICK ONE, THEN PRESS ITS NEW BUTTON. A BUTTON ALREADY IN USE SWAPS';
  }
  /** Lines that stay, under the message: RETROACHIEVEMENTS' (who's logged in, the set, what's sent), TWO-SCREEN OPTIONS' (the screen found). */
  function staticLines() {
    if (page === 'ra') return raLines().filter(function (l) { return l[0]; });
    if (page !== 'two') return [];
    var sc = info.screens || {}, how = { hinge: 'DUAL SCREEN', split: 'SPLIT', external: '2ND DISPLAY', side: 'SIDE PANEL', single: 'ONE SCREEN', panel: 'SLIDE-IN PANEL', alone: 'NO LINK' }[sc.how] || '';
    var l = []; if (sc.size) l.push([up(sc.model).substr(0, 18) + ' ' + sc.size, C.grey]);
    if (how) l.push(['NOW: ' + how + (sc.source ? ' (' + up(sc.source) + ')' : ''), C.grey]);
    return l;
  }
  var MSG_MAX = 3, msgNow = '';
  function message() {
    var r = rows[sel], n = msgCols(), out = isLauncher() ? [romLine()] : [], s, c = C.lgrey;
    if (toastT > tick) { s = toastMsg; c = C.yellow; }
    else if (asking(r)) { s = r.ask; c = C.orange; }
    else { s = helpOf(r); if (r && r.bind != null && waiting === r.bind) c = C.orange; }
    msgNow = s;
    wrapWords(s, n).slice(0, MSG_MAX).forEach(function (l) { out.push([l, c]); });
    return out;
  }
  /** The lines kept for it: the page's longest, so the buttons never move as the message changes. */
  function msgRoom() {
    var n = msgCols(), most = 1, fits = function (s) { if (s) most = Math.max(most, wrapWords(s, n).length); };
    rows.forEach(function (r) {
      if (r.head) return;
      fits(helpOf(r)); fits(r.ask); (r.helps || []).forEach(fits);
      if (r.bind != null) fits(buttonsHelp(r, true));
    });
    return Math.min(MSG_MAX, most) + (isLauncher() ? 1 : 0);
  }
  /** Draws it from y down: the message, then the lines that stay where `room` lines end. */
  function drawMessage(y, room, stay) {
    var m = message(), all = m.map(function (l, i) { return [l[0], l[1], i]; });
    stay.forEach(function (l, i) { all.push([l[0], l[1], room + i]); });
    all.forEach(function (l) {
      var w = l[0].length * 8 + 8, yy = y + l[2] * 10;
      ctx.fillStyle = isLauncher() ? 'rgba(6,10,40,0.8)' : 'rgba(4,6,24,0.5)'; ctx.fillRect(Math.round(W / 2 - w / 2), yy - 1, w, 10);
      G.textC(ctx, l[0], W / 2, yy, l[1]);
    });
    if (isLauncher() && m.length) { var rw = m[0][0].length * 8 + 12; tourBox.romLine = { x: Math.round(W / 2 - rw / 2), y: y - 2, w: rw, h: 12 }; }
  }

  // One column of buttons, all as wide as the widest, between the title and the message. A page that doesn't fit gets the smaller
  // title, then (where two fit across) two columns, then it scrolls.
  var lay = null, wantSel = true;
  function rowText(r, v) { return r.label + (v ? ': ' + v : ''); }
  function buttonW() {
    var most = 0;
    rows.forEach(function (r) { most = Math.max(most, rowText(r, r.value).length); (r.vals || []).forEach(function (v) { most = Math.max(most, rowText(r, v).length); }); });
    return Math.min(W - 8, Math.max(page === 'main' ? LW : 120, most * 8 + 24));
  }
  function fit(n, bw, under) {
    var P = touch ? Math.max(18, touchRow(18)) : 18, bottom = H - footer.h - under - 4, two = 2 * bw + 6 <= W - 8, f = null;
    var can = function (size, cols, pitch) {
      if (f) return;
      var per = Math.ceil(n / cols), top = headH(size);
      if (per * pitch <= bottom - top) f = { size: size, cols: cols, pitch: pitch, per: per, top: top, bottom: bottom, vis: per, scrolls: false };
    };
    can(2, 1, P); if (!touch) { can(2, 1, 17); can(2, 1, 16); }
    can(1, 1, P); if (!touch) { can(1, 1, 17); can(1, 1, 16); can(1, 1, 15); }
    if (two) { can(2, 2, P); can(1, 2, P); }
    if (f) return f;
    var pitch = touch ? P : 16, cols = two ? 2 : 1, top = headH(1) + 9;               // room for the arrows above and below
    return { size: 1, cols: cols, pitch: pitch, per: Math.ceil(n / cols), top: top, bottom: bottom - 9, vis: Math.max(1, Math.floor((bottom - 9 - top) / pitch)), scrolls: true };
  }
  /** Keeps the picked row in view after a pad move or a new page; a finger's drag scrolls freely. */
  function scrollTo(r, per, vis) {
    if (wantSel) { if (r < scroll) scroll = r; if (r >= scroll + vis) scroll = r - vis + 1; wantSel = false; }
    scroll = Math.max(0, Math.min(scroll, Math.max(0, per - vis)));
  }
  function button(r, i, x, y, w, h, hitY, hitH, edge) {
    var on = i === sel, ask = asking(r), ty = y + Math.floor((h - 7) / 2), label = ask ? 'SURE?' : rowText(r, r.value);
    ctx.fillStyle = ask ? RED : on ? 'rgba(12,20,80,0.95)' : 'rgba(6,10,40,0.86)'; ctx.fillRect(x, y, w, h);
    ctx.fillStyle = ask ? C.red : on ? C.orange : C.navy;
    ctx.fillRect(x, y, w, 1); ctx.fillRect(x, y + h - 1, w, 1); ctx.fillRect(x, y, 1, h); ctx.fillRect(x + w - 1, y, 1, h);
    if (label.length * 8 > w - 4) label = label.substr(0, Math.floor((w - 4) / 8));
    G.textC(ctx, label, x + w / 2, ty, r.dim ? C.grey : on || ask ? C.white : C.lgrey);
    if (on && !ask && !r.dim) {
      if (r.step && edge) { G.text(ctx, '<', x + 2, ty, C.orange); G.text(ctx, '>', x + w - 10, ty, C.orange); }     // it steps: LEFT / RIGHT, or a tap on that side
      else if ((tick >> 3) % 2 === 0) G.text(ctx, '>', x + 3, ty, C.orange);
    }
    hit.push({ x: x, y: hitY, w: w, h: hitH, i: i, fn: function (d) { var was = sel === i; sel = i; pressRow(i, d < 0 && was && r.step && edge ? -1 : 1); } });
  }
  var RED = '#7c0800';                        // a button that asks SURE? (NES colour $07)
  function columnPage() {
    var n = rows.length, bw = buttonW(), room = msgRoom(), stay = staticLines(), gap = 6;
    var f = fit(n, bw, room * 10 + 5);
    stay = stay.slice(0, Math.max(0, Math.floor((f.bottom - f.top - Math.min(f.per, f.vis) * f.pitch) / 10)));       // as many as there's room for
    var f2 = stay.length ? fit(n, bw, (room + stay.length) * 10 + 5) : f; if (!f2.scrolls || f.scrolls) f = f2;
    var shown = Math.min(f.per, f.vis), hgt = shown * f.pitch, spare = f.bottom - f.top - hgt;
    var y0 = f.top + (isLauncher() && H > W ? spare : Math.max(0, Math.floor(spare / 2)));         // tall: low, the scene above it
    scrollTo(sel % f.per, f.per, f.vis);
    if (!f.scrolls) scroll = 0;
    var bh = f.pitch - (touch ? 4 : 2), x0 = Math.round(W / 2 - (f.cols * bw + (f.cols - 1) * gap) / 2), cells = [];
    drawHead(f.size); tourBox.rows = {};
    rows.forEach(function (r, i) {
      var c = Math.floor(i / f.per), k = i % f.per - scroll, x = x0 + c * (bw + gap), y = y0 + k * f.pitch;
      cells.push({ x: x, y: y, w: bw, h: bh, c: c, band: 0, shown: k >= 0 && k < shown });
      if (k < 0 || k >= shown) return;
      if (r.label) tourBox.rows[r.label] = { x: x, y: y, w: bw, h: bh };
      button(r, i, x, y, bw, bh, y - 1, f.pitch, f.cols === 1 || touch);
    });
    if (scroll > 0) G.textC(ctx, '^', W / 2, y0 - 9, C.orange);
    if (scroll + shown < f.per) G.textC(ctx, 'v', W / 2, y0 + hgt, C.orange);
    lay = { cols: f.cols, pitch: f.pitch, size: f.size, scrolls: f.scrolls, cells: cells, room: room, msgY: y0 + hgt + 5 + (f.scrolls ? 7 : 0) };
    drawMessage(lay.msgY, room, stay);
  }
  // CONTROLLER BUTTONS (0.58: side by side, Portrait of Ruin Dual's): the functions and the COMBOS column in two columns where they fit
  // across, one long one elsewhere; BACK TO DEFAULTS and BACK in a row under them.
  function buttonsPage() {
    var n = rows.length - 2, room = msgRoom(), half = Math.ceil(n / 2), P = touchRow(14);
    if (half > 0 && rows[half - 1] && rows[half - 1].head) half--;
    var width = function (a, b) { var m = 20; for (var i = a; i < b; i++) if (!rows[i].head) m = Math.max(m, rows[i].label.length + 2 + Math.max((rows[i].value || '').length, rows[i].bind != null ? 8 : 3)); return m * 8 + 16; };
    var w0 = width(0, half), w1 = width(half, n), two = w0 + w1 + 8 <= W - 8, per = two ? Math.max(half, n - half) : n;
    var bh = touch ? touchRow(18) - 4 : 15, by = H - footer.h - room * 10 - 5 - bh, top = headH(1), avail = by - 3 - top;
    var pitch = touch ? P : Math.max(10, Math.min(14, Math.floor(avail / per))), vis = Math.max(1, Math.floor(avail / pitch)), scrolls = per > vis;
    if (scrolls) { top += 8; vis = Math.max(1, Math.floor((avail - 16) / pitch)); }
    var rowOf = function (i) { return i >= n ? -1 : two && i >= half ? i - half : i; };
    if (sel < n) scrollTo(rowOf(sel), per, vis); else { scroll = Math.max(0, Math.min(scroll, Math.max(0, per - vis))); wantSel = false; }
    var shown = Math.min(per, vis), w = two ? 0 : Math.min(W - 8, width(0, n)), x0 = Math.round(W / 2 - (two ? w0 + w1 + 8 : w) / 2), cells = [], cols = two ? [[0, half, x0, w0], [half, n, x0 + w0 + 8, w1]] : [[0, n, x0, w]];
    drawHead(1);
    cols.forEach(function (c, ci) {
      darkBox(c[2], top - 2, c[3], Math.min(shown, c[1] - c[0] - (two ? 0 : 0)) * pitch + 3);
      for (var i = c[0]; i < c[1]; i++) {
        var r = rows[i], k = i - c[0] - scroll, y = top + k * pitch, on = i === sel, ty = y + Math.floor((pitch - 8) / 2);
        cells[i] = { x: c[2] + 2, y: y, w: c[3] - 4, h: pitch, c: ci, band: 0, shown: k >= 0 && k < shown };
        if (k < 0 || k >= shown) continue;
        if (r.head) { G.text(ctx, r.head, c[2] + 10, ty, C.blue); ctx.fillStyle = C.navy; ctx.fillRect(c[2] + 14 + r.head.length * 8, ty + 3, c[3] - 24 - r.head.length * 8, 1); continue; }
        if (on) { ctx.fillStyle = '#0c1450'; ctx.fillRect(c[2] + 2, y, c[3] - 4, pitch - 1); G.text(ctx, '>', c[2] + 2, ty, C.orange); }
        G.text(ctx, r.label, c[2] + 10, ty, on ? C.white : C.lgrey);
        G.textR(ctx, r.value || '', c[2] + c[3] - 6, ty, r.bind != null && waiting === r.bind ? ((tick >> 3) % 2 ? C.orange : C.white) : C.blue);
        (function (idx) { hit.push({ x: c[2], y: y, w: c[3], h: pitch, i: idx, fn: function () { if (waiting >= 0) return; sel = idx; pressRow(idx, 1); } }); })(i);
      }
    });
    if (scroll > 0) G.textC(ctx, '^', W / 2, top - 11, C.orange);
    if (scroll + shown < per) G.textC(ctx, 'v', W / 2, top + shown * pitch + 2, C.orange);
    var wd = 16 * 8 + 26, wb = 4 * 8 + 28, bx = Math.round(W / 2 - (wd + wb + 6) / 2);
    button(rows[n], n, bx, by, wd, bh, by - 2, bh + 4, false); button(rows[n + 1], n + 1, bx + wd + 6, by, wb, bh, by - 2, bh + 4, false);
    cells[n] = { x: bx, y: by, w: wd, h: bh, c: 0, band: 1, shown: true }; cells[n + 1] = { x: bx + wd + 6, y: by, w: wb, h: bh, c: 1, band: 1, shown: true };
    lay = { cols: two ? 2 : 1, pitch: pitch, size: 1, scrolls: scrolls, cells: cells, room: room, msgY: by + bh + 4 };
    drawMessage(lay.msgY, room, []);
  }

  function draw() {
    hit = []; pics = []; lay = null;
    var launcher = isLauncher();
    backdrop();
    if (!launcher) { ctx.fillStyle = 'rgba(4,6,24,0.78)'; ctx.fillRect(0, 0, W, H); }   // the other pages: the scene dimmed
    footer = footerFor(rows[sel]);
    if (page === 'ach') { achPage(); toastBox(); drawPics(); return; }   // 0.50
    if (page === 'states') { drawHead(1); statesPage(38); footLine(); toastBox(); drawPics(); return; }
    if (page === 'cards') { cardsPage(); footLine(); drawPics(); return; }
    if (launcher) { tourMaybeStart(); tourCursor(); }
    if (page === 'buttons') buttonsPage(); else columnPage();
    footLine();
    if (tourOn()) drawTour();
    drawPics();
  }
  // Rows at least 48 dp (CSS px) apart while the menu is used by touch
  function touchRow(base) { var sc = innerHeight / Math.max(1, H); return touch ? Math.max(base, Math.ceil(48 / sc)) : base; }
  // The foot of the screen: the version, the core and its licence, and what screens there are; over it the buttons to press (not on a
  // touch screen, and not on Linux, whose buttons differ)
  var footer = { h: 0, keys: '' };
  function footerFor(r) {
    var f = { h: 12, keys: '' };
    if (!touch && !info.linux) {
      var sw = (info.settings || {}).swapOk, ok = sw ? 'B' : 'A', bk = sw ? 'A' : 'B', k = [];
      if (waiting >= 0) k.push('BACK:CANCEL');
      else {
        k.push(ok + ':OK');
        if (page !== 'main' || info.mode === 'pause') k.push(bk + ':BACK');
        if (r && r.step && page !== 'buttons') k.push('<>:CHANGE');
        if (page === 'ach') k = [];                // the page fills the screen; its BACK button says it
      }
      f.keys = k.join('  ');
      if (f.keys) f.h += 11;
    }
    return f;
  }
  function footLine() {
    var v = 'V' + (info.version || '') + (W >= 300 ? '  ' : ' ') + 'FCEUMM (GPL 2)', two = twoScreens();
    ctx.fillStyle = 'rgba(6,10,40,0.7)'; ctx.fillRect(0, H - footer.h, W, footer.h);
    if (footer.keys) G.textC(ctx, footer.keys, W / 2, H - 20, C.lgrey);
    G.text(ctx, v, 4, H - 9, C.grey);
    if (two !== null) G.textR(ctx, two ? 'TWO SCREENS' : 'ONE SCREEN', W - 4, H - 9, C.grey);
  }
  /** The app's message on a page without a line of its own. */
  function toastBox() {
    if (toastT <= tick) return;
    var m = toastMsg; if (m.length * 8 + 12 > W - 4) m = m.substr(0, Math.floor((W - 16) / 8));
    var tw = m.length * 8 + 12, toy = H - 30 - footer.h;
    ctx.fillStyle = C.navy; ctx.fillRect(Math.round(W / 2 - tw / 2), toy, tw, 14);
    G.textC(ctx, m, W / 2, toy + 3, C.white);
  }

  // ------------------------------------------------------------------ SIGNED CARDS (0.58, Portrait of Ruin Dual 0.54 and 0.58)
  // The mission reports signed on the Link screen (its own store, md.hall: link.js drawCard), one at a time, newest first, to look at and
  // to delete. LEFT / RIGHT: the card before or after; UP picks DELETE, DOWN picks BACK. DELETE is pressed twice (SURE?, 3 s); a double
  // tap isn't an answer. The Link page is told, so its OPTIONS > SIGNED CARDS loses the card too.
  var cardAt = 0, cardDel = false, cardArm = null, cardMsg = '', cardMsgT = 0, cardInk = {}, cardBox = null;
  function hallList() { var h = ls('md.hall', []); return Array.isArray(h) ? h.filter(function (c) { return c && typeof c === 'object'; }) : []; }
  /** A card's own name: when its ending was (cards from before 0.56 have only the words). */
  function cardId(c) { return c.t ? String(c.t) : [c.date, c.clock, c.secs].join(' '); }
  function cardList() { return hallList().reverse(); }
  function openCards() { go('cards'); cardAt = 0; cardDel = false; cardArm = null; cardMsgT = 0; }
  function cardArmed() { return !!(cardArm && cardArm.until > tick); }
  function cardStep(d) { var n = cardList().length, to = Math.max(0, Math.min(n - 1, cardAt + d)); cardArm = null; cardMsgT = 0; if (to !== cardAt) cardAt = to; }
  function deleteCard() {
    var c = cardList()[cardAt]; if (!c) return;
    var id = cardId(c); cardDel = true;
    if (!cardArmed() || cardArm.id !== id) { cardArm = { id: id, at: tick, until: tick + 60 }; cardMsgT = 0; return; }
    if (tick - cardArm.at < 7) return;
    cardArm = null; cardDel = false;                 // BACK picked again: a third press mustn't start on the next card
    var gone = false, left = hallList().filter(function (x) { if (!gone && cardId(x) === id) { gone = true; return false; } return true; });
    try { localStorage.setItem('md.hall', JSON.stringify(left)); cardMsg = 'CARD DELETED'; } catch (e) { cardMsg = 'COULD NOT DELETE IT'; }
    if (H0.tellLink) H0.tellLink(JSON.stringify({ dropCard: id }));
    cardMsgT = tick + 60; cardAt = Math.max(0, Math.min(cardAt, left.length - 1));
  }
  function cardsPad(k) {
    if (k === 'left') cardStep(-1);
    else if (k === 'right') cardStep(1);
    else if (k === 'up' || k === 'down') { cardDel = k === 'up' && cardList().length > 0; cardArm = null; }
    else if (k === 'ok') { if (cardDel) deleteCard(); else back(); }
    else if (k === 'back') { if (cardArmed()) cardArm = null; else back(); }
  }
  function hms(s) { s = Math.max(0, Math.floor(s || 0)); var p = function (n) { return (n < 10 ? '0' : '') + n; }; return Math.floor(s / 3600) + ':' + p(Math.floor(s / 60) % 60) + ':' + p(s % 60); }
  function plain(x, y, w, h, label, on, off, hot, fn) {            // a small button: lit, dim or red
    ctx.fillStyle = hot ? RED : on ? '#0c1450' : 'rgba(6,10,40,0.86)'; ctx.fillRect(x, y, w, h);
    ctx.fillStyle = hot ? C.red : on ? C.orange : C.navy; ctx.fillRect(x, y, w, 1); ctx.fillRect(x, y + h - 1, w, 1); ctx.fillRect(x, y, 1, h); ctx.fillRect(x + w - 1, y, 1, h);
    G.textC(ctx, label, x + w / 2, y + Math.floor((h - 7) / 2), off ? C.grey : on || hot ? C.white : C.lgrey);
    if (!off) hit.push({ x: x, y: y - 2, w: w, h: h + 4, fn: fn });
  }
  function cardsPage() {
    var list = cardList(), n = list.length, c = list[cardAt = Math.max(0, Math.min(cardAt, n - 1))], cx = W / 2;
    titleText('SIGNED CARDS', cx, 5, C.orange, 2);
    if (n) titleText((cardAt + 1) + ' OF ' + n + (n > 1 && !cardAt ? ', THE NEWEST' : ''), cx, 24, C.blue, 1);
    var bh = touchRow(18) - 3, by = H - footer.h - 4 - bh, msgH = 10 * wrapWords('LEFT / RIGHT: ANOTHER CARD. UP: DELETE', msgCols()).length, my = by - 4 - msgH;
    var m = cardArmed() ? 'PRESS AGAIN TO DELETE THIS CARD FOR GOOD' : cardMsgT > tick ? cardMsg : !n ? 'NO SIGNED CARDS YET' : touch || info.linux ? '' : (n > 1 ? 'LEFT / RIGHT: ANOTHER CARD. ' : '') + (cardDel ? 'DOWN: BACK' : 'UP: DELETE');
    msgNow = m;
    wrapWords(m, msgCols()).forEach(function (l, i) { G.textC(ctx, l, cx, my + i * 10, cardArmed() ? C.orange : C.lgrey); });
    var bb = 76, gap = 6, bx = Math.round(cx - (n > 1 ? 3 * bb + 2 * gap : bb) / 2);
    if (n > 1) plain(bx, by, bb, bh, '< NEWER', false, cardAt === 0, false, function () { cardDel = false; cardStep(-1); });
    plain(Math.round(cx - bb / 2), by, bb, bh, 'BACK', !cardDel, false, false, function () { back(); });
    if (n > 1) plain(bx + 2 * (bb + gap), by, bb, bh, 'OLDER >', false, cardAt === n - 1, false, function () { cardDel = false; cardStep(1); });
    cardBox = null;
    if (!c) return;
    var w = Math.min(W - 12, 420), x = Math.round(cx - w / 2), y = 36, h = Math.min(my - 5 - y, w); darkBox(x, y, w, h);        // a tall screen: no taller than wide
    var col = c.col || null, st = [['TIME', hms(c.secs), C.white], ['ENDING', (c.ending || 1) + '/5', c.ending >= 4 ? C.yellow : C.white], ['ITEMS', (col ? col.percent : c.percent || 0) + '%', C.yellow]];
    if (col) st.push(['E-TANKS', col.tanks + '/' + col.tanksTotal, C.blue], ['MISSILES', col.missiles + '/' + col.missilesTotal, C.orange], ['GEAR', col.gear + '/' + col.gearTotal, C.green]);
    var wide = w >= 290, sw = wide ? 132 : Math.floor((w - 32) / 2), ty = y + 7, fx, fy, fw, fh, dw = 64, dh = touch ? touchRow(18) - 3 : 17;
    st.forEach(function (s, i) {
      var sx = x + 8 + (wide ? 0 : (i % 2) * (sw + 16)), sy = ty + (wide ? i : i >> 1) * 12;
      G.text(ctx, s[0], sx, sy, C.lgrey); G.textR(ctx, s[1], sx + sw, sy, s[2]);
    });
    var after = ty + (wide ? st.length : Math.ceil(st.length / 2)) * 12;
    if (c.dev) { G.text(ctx, 'CODES USED', x + 8, after, C.red); after += 12; }
    if (wide) { fx = x + 8 + sw + 12; fy = y + 17; fw = x + w - 8 - fx; fh = y + h - 6 - dh - 5 - fy; } else { fx = x + 8; fy = after + 12; fw = w - 16; fh = y + h - 6 - dh - 5 - fy; }
    G.text(ctx, up(c.date), fx, fy - 11, C.white); G.textR(ctx, up(c.clock), fx + fw, fy - 11, C.white);
    ctx.fillStyle = '#05082a'; ctx.fillRect(fx, fy, fw, fh); ctx.fillStyle = C.navy; ctx.fillRect(fx, fy, fw, 1); ctx.fillRect(fx, fy + fh - 1, fw, 1); ctx.fillRect(fx, fy, 1, fh); ctx.fillRect(fx + fw - 1, fy, 1, fh);
    ctx.fillStyle = '#1c2460'; ctx.fillRect(fx + 8, fy + fh - 10, fw - 16, 1);          // signing line
    var id = cardId(c), im = cardInk[id];
    if (im === undefined && /^data:image\/png/.test(c.sig || '')) { cardInk[id] = null; var img = new Image(); img.onload = function () { cardInk[id] = img; draw(); }; img.src = c.sig; }
    if (im && im.width && im.height) {                // the ink, whole, as big as it was written or smaller, on the line; at the screen's own pixels
      var k = Math.min(1, (fw - 4) / im.width, (fh - 4) / im.height), iw = im.width * k, ih = im.height * k;
      pics.push({ im: im, x: fx + (fw - iw) / 2, y: fy + fh - 2 - ih, s: iw, t: ih });
    }
    plain(fx + fw - dw, y + h - 5 - dh, dw, dh, cardArmed() ? 'SURE?' : 'DELETE', cardDel, false, cardArmed(), function () { deleteCard(); });
    G.text(ctx, 'SIGNED', fx, y + h - 5 - dh + Math.floor((dh - 7) / 2), C.green);
    cardBox = { x: x, y: y, w: w, h: h, field: [fx, fy, fw, fh], del: [fx + fw - dw, y + h - 5 - dh, dw, dh] };
  }
  window._cards = function () { return { n: cardList().length, at: cardAt, del: cardDel, armed: cardArmed(), msg: msgNow, box: cardBox, ink: pics.filter(function (p) { return p.im; }).map(function (p) { return [p.x, p.y, p.s, p.t]; }) }; };
  // ------------------------------------------------------------------ the launcher's app tour (0.56, Dual Playbook 14; Metroid Fusion Dual 0.12's)
  // Once by itself the first time the launcher's main page shows (not while a button waits), then from APP TOUR under
  // SETTINGS > GAMEPLAY. Each step frames a row or line in gold, dims the rest and says what it does; the pad works it too (OK or RIGHT
  // goes on, BACK or LEFT goes back). The mark is in the menu's localStorage ('md.menuTour'; the Link screen's tour is 'md.tour': the
  // two pages share the file:// origin). Words in the game's capitals.
  var TOUR_KEY = 'md.menuTour', tourAsked = false, tourStep = -1, tourBox = { rows: {} }, tourCard = null, tourB = [];
  function tourSeen() { try { return !!localStorage.getItem(TOUR_KEY); } catch (e) { return false; } }
  function tourMark() { try { localStorage.setItem(TOUR_KEY, '1'); } catch (e) {} }
  function tourOn() { return tourStep >= 0 && isLauncher() && waiting < 0; }
  function tourMaybeStart() {
    if (tourAsked || tourStep >= 0 || !isLauncher() || waiting >= 0 || tourSeen()) return;
    tourAsked = true; tourStep = 0;
  }
  /** [title, words, frame] for each step, from the rows the launcher has and the ROM's state. A row's step has its label as the title. */
  function tourSteps() {
    var rom = info.rom || {}, has = function (l) { return rows.some(function (r) { return r.label === l; }); }, row = function (l) { return tourBox.rows[l] || null; };
    var ok = (info.settings || {}).swapOk ? 'B' : 'A';
    var s = [['WELCOME', 'METROID DUAL PLAYS METROID ON ONE SCREEN, WITH THE LINK SCREEN ON THE OTHER: THE MAP, SAMUS\'S STATUS, SAVE STATES AND WHERE TO GO NEXT.', null]];
    if (!rom.present) s.push(['NEEDS YOUR ROM', 'THE APP NEEDS YOUR OWN METROID (USA) ROM. NOTHING FROM THE GAME COMES WITH IT.', tourBox.romLine]);
    else if (!rom.ok) s.push(['UNKNOWN ROM', 'THIS FILE IS NOT THE METROID (USA) ROM THE APP WAS MADE FOR. PICK ANOTHER WITH CHANGE ROM.', tourBox.romLine]);
    else s.push(['YOUR ROM', 'YOUR ROM IS READY. CHANGE ROM PICKS ANOTHER.', tourBox.romLine]);
    if (has('CONTINUE')) s.push(['CONTINUE', 'CARRIES ON FROM WHERE YOU LAST LEFT THE GAME. THE APP KEEPS YOUR PLACE EACH TIME YOU LEAVE.', row('CONTINUE')]);
    if (rom.present && info.auto) s.push(['START GAME', 'STARTS FROM THE TITLE SCREEN, WHERE YOU CAN ALSO TYPE A PASSWORD. IT ASKS FIRST: CONTINUE\'S OLD PLACE IS REPLACED WHEN YOU LEAVE.', row('START GAME')]);
    else if (rom.present) s.push(['START GAME', 'STARTS THE GAME FROM ITS TITLE SCREEN, WHERE YOU CAN ALSO TYPE A PASSWORD.', row('START GAME')]);
    if (rom.present) s.push(['SAVE STATES', 'YOUR FOUR SAVE STATE SLOTS, EACH WITH A PICTURE. PRESS LOAD ON A SLOT, THEN LOAD AGAIN, TO START FROM IT.', row('SAVE STATES')]);
    if (has('PICK ROM')) s.push(['PICK ROM', 'PICK YOUR ROM FILE. START GAME AND SAVE STATES WORK ONCE IT IS PICKED.', row('PICK ROM')]);
    s.push(['SETTINGS', 'THE PICTURE, SOUND, THE LINK PANEL, THE CONTROLLER BUTTONS AND MORE. APP TOUR UNDER GAMEPLAY SHOWS THIS TOUR AGAIN.', row('SETTINGS')]);
    s.push(['IN PLAY', 'IN PLAY, PRESS BACK OR SELECT+START TO OPEN THE PAUSE MENU. HOLD L3 FOR COMBOS: L1 SAVES SLOT 1, L2 LOADS IT, X REWINDS. IN MENUS THE PAD MOVES AND ' + ok + ' PICKS.', null]);
    s.push(['THE LINK SCREEN', 'THE LINK SCREEN HAS ITS OWN TOUR. IT STARTS BY ITSELF THE FIRST TIME YOU PLAY, AND APP TOUR IN ITS OPTIONS TAB SHOWS IT AGAIN.', null]);
    return s;
  }
  /** Before the rows are drawn: the cursor on the row the step is about */
  function tourCursor() {
    if (!tourOn()) return;
    var st = tourSteps()[tourStep]; if (!st) return;
    rows.forEach(function (r, i) { if (r.label === st[0]) sel = i; });
  }
  function tourGo(n) {
    var N = tourSteps().length;
    if (n < 0) { tourStep = -1; return; }
    if (n >= N) { tourStep = -1; tourMark(); return; }
    tourStep = n;
  }
  function tourNext() { tourGo(tourStep + 1); }
  function tourBack() { if (tourStep === 0) { tourStep = -1; tourMark(); } else tourGo(tourStep - 1); }
  function tourPad(k) { if (k === 'ok' || k === 'right') tourNext(); else if (k === 'left' || k === 'back') tourBack(); }
  /** Words on lines of w pixels (8 a letter); a word longer than a line is cut */
  function tourWrap(s, w) {
    var n = Math.max(1, Math.floor(w / 8)), lines = [''];
    String(s).split(' ').forEach(function (wd) {
      if (wd.length > n) wd = wd.substr(0, n);
      var t = lines[lines.length - 1];
      if (t && (t + ' ' + wd).length > n) lines.push(wd); else lines[lines.length - 1] = t ? t + ' ' + wd : wd;
    });
    return lines;
  }
  /** Last in the draw: the dim, the gold frame, the catch-all, the card where it fits, then its two buttons */
  function drawTour() {
    var steps = tourSteps(), st = steps[tourStep];
    if (!st) { tourStep = -1; return; }
    var fr = st[2], part = null, lh = 10;
    if (fr) { var px0 = Math.max(3, fr.x), py0 = Math.max(3, fr.y), px1 = Math.min(W - 3, fr.x + fr.w), py1 = Math.min(H - 3, fr.y + fr.h);
              if (px1 > px0 && py1 > py0) part = { x: px0, y: py0, w: px1 - px0, h: py1 - py0 }; }
    ctx.fillStyle = 'rgba(0,0,0,0.6)';                                  // the dim: all but the part and 3 px round it
    if (part) {
      var hx = part.x - 3, hy = part.y - 3, hw = part.w + 6, hh = part.h + 6;
      ctx.fillRect(0, 0, W, hy); ctx.fillRect(0, hy + hh, W, H - hy - hh); ctx.fillRect(0, hy, hx, hh); ctx.fillRect(hx + hw, hy, W - hx - hw, hh);
      ctx.fillStyle = '#ffd23c';                                        // the frame: 2 px of gold just outside the part, inside the 3 px clamp
      ctx.fillRect(part.x - 3, part.y - 3, part.w + 6, 2); ctx.fillRect(part.x - 3, part.y + part.h + 1, part.w + 6, 2);
      ctx.fillRect(part.x - 3, part.y - 1, 2, part.h + 2); ctx.fillRect(part.x + part.w + 1, part.y - 1, 2, part.h + 2);
    } else ctx.fillRect(0, 0, W, H);
    hit.push({ x: 0, y: 0, w: W, h: H, fn: function () {} });          // taps reach only the card's buttons
    var bh = touchRow(13), cw = Math.min(W - 16, 256), lines = tourWrap(st[1], cw - 20), ch = 18 + lines.length * lh + 4 + bh + 6, cx = (W - cw) >> 1, cy, where;
    if (!part) { cy = Math.max(2, (H - ch) >> 1); where = 'middle'; }
    else {
      var above = part.y - 4 - 2, below = H - (part.y + part.h + 4) - 2;
      var fitA = above >= ch + 2, fitB = below >= ch + 2;
      if (fitA && (above >= below || !fitB)) { cy = Math.round((part.y - 4 - ch) / 2); cy = Math.max(2, Math.min(cy, part.y - 6 - ch)); where = 'above'; }
      else if (fitB) { var top = part.y + part.h + 4; cy = top + Math.round((H - top - ch) / 2); cy = Math.max(top + 2, Math.min(cy, H - 2 - ch)); where = 'below'; }
      else {                                                            // beside, the wider side first, level with the part's middle
        var left = part.x - 4 - 2, right = W - (part.x + part.w + 4) - 2, side = right >= left ? 'right' : 'left';
        cw = Math.max(120, Math.min(256, side === 'right' ? right - 2 : left - 2)); lines = tourWrap(st[1], cw - 20); ch = 18 + lines.length * lh + 4 + bh + 6;
        cx = side === 'right' ? part.x + part.w + 6 : part.x - 6 - cw; cy = Math.max(2, Math.min(H - 2 - ch, Math.round(part.y + part.h / 2 - ch / 2))); where = side;
      }
    }
    ctx.fillStyle = '#060a28'; ctx.fillRect(cx, cy, cw, ch);
    ctx.fillStyle = C.blue; ctx.fillRect(cx, cy, cw, 1); ctx.fillRect(cx, cy + ch - 1, cw, 1); ctx.fillRect(cx, cy, 1, ch); ctx.fillRect(cx + cw - 1, cy, 1, ch);
    G.text(ctx, st[0], cx + 10, cy + 6, C.yellow);
    G.textR(ctx, (tourStep + 1) + '/' + steps.length, cx + cw - 10, cy + 6, C.lgrey);
    lines.forEach(function (l, i) { G.text(ctx, l, cx + 10, cy + 18 + i * lh, C.white); });
    var bw = 48, by = cy + ch - 6 - bh, first = tourStep === 0, last = tourStep === steps.length - 1;
    tourB = [{ x: cx + 7, y: by, w: bw, h: bh, label: first ? 'SKIP' : 'BACK', fn: tourBack }, { x: cx + cw - 7 - bw, y: by, w: bw, h: bh, label: last ? 'DONE' : 'NEXT', fn: tourNext }];
    tourB.forEach(function (b, i) {
      ctx.fillStyle = i ? '#ffd23c' : C.blue; ctx.fillRect(b.x, b.y, b.w, b.h);
      ctx.fillStyle = i ? '#3a2800' : C.navy; ctx.fillRect(b.x + 1, b.y + 1, b.w - 2, b.h - 2);
      G.textC(ctx, b.label, b.x + b.w / 2, b.y + Math.floor((b.h - 7) / 2), i ? C.yellow : C.white);
      hit.push({ x: b.x, y: b.y, w: b.w, h: b.h, fn: function () { b.fn(); } });
    });
    tourCard = { step: tourStep, title: st[0], words: st[1], lines: lines, lh: lh, frame: part, card: { x: cx, y: cy, w: cw, h: ch }, where: where,
                 buttons: tourB.map(function (b) { return { x: b.x, y: b.y, w: b.w, h: b.h, label: b.label }; }), sel: rows[sel] ? rows[sel].label : '' };
  }
  // test hooks (Dual Playbook 14 "Test hooks")
  window._menuTour = function () { return { on: tourOn(), card: tourOn() ? tourCard : null, steps: tourSteps().map(function (s) { return [s[0], s[1], s[2]]; }), seen: tourSeen(), W: W, H: H }; };
  window._menuTourGo = function (n) { tourGo(n); refreshInfo(); build(); draw(); };
  window._menuRows = function () { return { page: page, sel: sel, label: rows[sel] ? rows[sel].label : '', rows: rows.map(function (r) { return r.label || r.head || ''; }), values: rows.map(function (r) { return r.value || ''; }),
    toast: toastT > tick ? toastMsg : '', help: msgNow, waiting: waiting,
    asking: askRow && askRow.until > tick ? askRow.label : '', dims: rows.map(function (r) { return !!r.dim; }), scroll: scroll, lay: lay, buttons: hit.filter(function (h) { return h.i != null; }).map(function (h) { return [h.i, h.x, h.y, h.w, h.h]; }) }; };
  window._menuTourReset = function () { try { localStorage.removeItem(TOUR_KEY); } catch (e) {} tourAsked = false; tourStep = -1; };
  // ------------------------------------------------------------------ SAVE STATES (DUAL PLAYBOOK 12-save-states.md)
  // Four cards, each with its picture, SLOT n, the date and SAVE / LOAD; under them BACK, and from 0.58 UNDO LOAD after a load (the
  // pause menu's row until then). SAVE on an empty slot saves at once; SAVE on a used one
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
  /** UNDO LOAD: the play from before the last load, once. The app closes the menu. */
  function undo() { arm = null; if (!(H0.undoLoad && H0.undoLoad())) { stMsg = 'NOTHING TO UNDO'; stMsgT = tick + 60; } }
  function statesPad(k) {
    var c = stGrid.cols, R = stGrid.rows;
    if (k === 'back') { if (arm && arm.until > tick) arm = null; else back(); return; }
    if (k === 'ok') { if (sf === 8) back(); else if (sf === 9) undo(); else press((sf >> 1) + 1, sf & 1 ? 'load' : 'save'); return; }
    if (sf === 9 && !info.undo) sf = 8;
    if (sf >= 8 && (k === 'left' || k === 'right')) { if (info.undo) sf = k === 'left' ? 9 : 8; return; }
    if (sf >= 8) { if (k === 'up') sf = Math.min(3, (R - 1) * c + stCol) * 2; else if (k === 'down') sf = Math.min(3, stCol) * 2; return; }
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
    var line = arm ? (arm.act === 'save' ? 'PRESS AGAIN TO SAVE OVER SLOT ' + arm.n : 'PRESS AGAIN TO LOAD SLOT ' + arm.n + '. PLAY SINCE THEN IS LOST')
                   : stMsgT > tick ? stMsg : '';
    var maxc = Math.floor((W - 16) / 8), lines = [], cur = '';
    line.split(' ').forEach(function (w) { if (!w) return; if (cur && (cur + ' ' + w).length > maxc) { lines.push(cur); cur = w; } else cur = cur ? cur + ' ' + w : w; });
    if (cur) lines.push(cur);
    var bh = touchRow(14), backH = touch ? touchRow(16) - 4 : 16, gap = 6, lineH = 2 + 10 * Math.ceil('PRESS AGAIN TO LOAD SLOT 1. PLAY SINCE THEN IS LOST'.length / Math.max(1, maxc - 3));   // room for the longest line
    var top = y - 4, bottom = H - footer.h - 4 - backH - 4 - lineH, aw = Math.min(W - 12, 640), ah = bottom - top;
    var c = aw / Math.max(1, ah) > 3.3 ? 4 : W / H < 0.8 ? 1 : 2, R = 4 / c;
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
        ctx.fillStyle = hot ? RED : off ? '#05081e' : C.navy; ctx.fillRect(bx, by, bw, bh);
        ctx.fillStyle = hot ? C.red : on ? C.orange : off ? '#141a40' : C.blue; ctx.fillRect(bx, by, bw, 1); ctx.fillRect(bx, by + bh - 1, bw, 1);
        if (on) { ctx.fillRect(bx, by, 1, bh); ctx.fillRect(bx + bw - 1, by, 1, bh); }
        G.textC(ctx, hot ? 'SURE?' : act.toUpperCase(), bx + bw / 2, by + Math.floor((bh - 7) / 2), off ? C.grey : C.white);
        (function (idx, nn, a) { hit.push({ x: bx, y: by, w: bw, h: bh, fn: function () { sf = idx; press(nn, a); } }); })(i * 2 + j, n, act);
      });
    }
    var ly = bottom + 2;
    lines.forEach(function (l, k) { G.textC(ctx, l, W / 2, ly + k * 10, arm ? C.orange : stMsg.indexOf('FAILED') >= 0 ? C.red : C.green); });
    var bw2 = 96, by2 = H - footer.h - 4 - backH, both = !!info.undo, bx2 = Math.round(W / 2 - (both ? bw2 + 3 : bw2 / 2));
    if (sf === 9 && !both) sf = 8;
    if (both) plain(bx2, by2, bw2, backH, 'UNDO LOAD', sf === 9, false, false, function () { sf = 9; undo(); });
    plain(both ? bx2 + bw2 + 6 : bx2, by2, bw2, backH, 'BACK', sf === 8, false, false, function () { sf = 8; arm = null; back(); });
  }
  window.statesTest = function () { return { sf: sf, arm: arm && arm.until > tick ? arm.act + arm.n : '', grid: stGrid.cols + 'x' + stGrid.rows, msg: stMsgT > tick ? stMsg : '' }; };

  refreshInfo(); build(); firstPick(); resize(); music();
  setInterval(function () {
    tick++;
    // the launcher's scene moves at 20 frames a second (0.50); other pages as before; nothing while the menu is hidden
    if (hidden) return;
    if (isLauncher() || tick % 4 === 0 || toastT >= tick || askRow || (page === 'states' && (arm || stMsgT >= tick)) || (page === 'cards' && (cardArm || cardMsgT >= tick))) draw();
  }, 50);
})();
