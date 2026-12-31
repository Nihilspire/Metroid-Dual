/* scene.js - the launcher's backdrop for Metroid Dual (0.50; DUAL PLAYBOOK 05 "Launcher: the pixel-scene backdrop").
 * The surface of planet Zebes at night, seen from far off: spires and crags of bubbly rock in silhouette, rimmed by the
 * light of a large planet low in the sky (SR388, the Metroids' home world), a sky full of stars, two far ridges, and a
 * faint lava glow from vents into the caverns. Drawn here from scratch: nothing taken or traced from the game.
 * NES limits: every colour is one of the NES master palette's (the same table as NesGfx.PAL). The still layer is the black
 * backdrop and four 3-colour background palettes (BG); what moves uses four 3-colour sprite palettes (SP). Hard pixels: no
 * blending, smoothing or alpha. Light and depth come from dither patterns where two shades meet, as on the console.
 *   MScene.draw(ctx, W, H, t, box)   ctx: the menu's canvas at NES resolution (W x H); t: the menu's tick (20 a second; the
 *   scene moves at 10); box {x, y, w, h}: where the planet and the spires go (menu.js keeps it clear of the menu).
 * The still layer is made once per size and box; the moving parts are drawn over it at each call. */
(function () {
  'use strict';
  var PAL = [0x747474,0x24188C,0x0000A8,0x44009C,0x8C0074,0xA80010,0xA40000,0x7C0800,0x402C00,0x004400,0x005000,0x003C14,0x183C5C,0,0,0,
    0xBCBCBC,0x0070EC,0x2038EC,0x8000F0,0xBC00BC,0xE40058,0xD82800,0xC84C0C,0x887000,0x009400,0x00A800,0x009038,0x008088,0,0,0,
    0xFCFCFC,0x3CBCFC,0x5C94FC,0xCC88FC,0xF478FC,0xFC74B4,0xFC7460,0xFC9838,0xF0BC3C,0x80D010,0x4CDC48,0x58F898,0x00E8D8,0x787878,0,0,
    0xFCFCFC,0xA8E4FC,0xC4D4FC,0xD4C8FC,0xFCC4FC,0xFCC4D8,0xFCBCB0,0xFCD8A8,0xFCE4A0,0xE0FCA0,0xA8F0BC,0xB0FCCC,0x9CFCF0,0xC4C4C4,0,0];
  var K = 0x0F;                                              // the shared backdrop: black
  // The still layer's four background palettes (NES colour numbers)
  var BG = [[0x01, 0x0C, 0x02],                              // 0 sky: indigo, slate, deep blue (bands, the far ridges, the halo)
            [0x07, 0x17, 0x27],                              // 1 the planet: rust, orange, light orange
            [0x01, 0x17, 0x06],                              // 2 the rock: bubble seams, the planet's light on its edges, vents
            [0x30, 0x21, 0x0C]];                             // 3 the stars: white, pale blue, dim
  // The moving parts' four sprite palettes
  var SP = [[0x30, 0x21, 0x0C],                              // 0 a star twinkling
            [0x06, 0x16, 0x27],                              // 1 a vent's glow
            [0x07, 0x17, 0x0C],                              // 2 mist over the planet and at the spires' feet
            [0x0F, 0x01, 0x07]];                             // 3 the fliers
  var BAYER = [0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5];   // 4x4 order for dither patterns

  function abgr(i) { var c = PAL[i & 63]; return (0xFF000000 | (c & 0xFF) << 16 | (c & 0xFF00) | (c >> 16 & 0xFF)) >>> 0; }
  var CSS = {};
  function css(i) { return CSS[i] || (CSS[i] = '#' + ('00000' + PAL[i & 63].toString(16)).slice(-6)); }
  var seed = 1;
  function rnd() { seed = (seed * 1103515245 + 12345) & 0x7fffffff; return seed / 0x7fffffff; }
  function hash(x, y) { var h = (x * 374761393 + y * 668265263) | 0; h = (h ^ (h >>> 13)) * 1274126177 | 0; return ((h ^ (h >>> 16)) >>> 0) / 4294967296; }
  function bay(x, y) { return BAYER[(y & 3) * 4 + (x & 3)]; }

  var still = null, key = '', L = null;

  /** The plan: the ground line under the subject, the planet, the ridges' and the ground's heights, the spires. */
  function build(W, H, box) {
    seed = 1986;
    var gy = Math.min(H - 10, Math.round(box.y + box.h * 0.86));
    var R = Math.max(13, Math.round(Math.min(box.w * 0.27, box.h * 0.23, 46)));
    var pcx = Math.round(box.x + box.w * 0.63), pcy = Math.round(Math.max(box.y + R + 7, box.y + box.h * 0.36));
    if (pcy + R > gy - 14) pcy = gy - 14 - R;
    L = { W: W, H: H, box: box, gy: gy, R: R, pcx: pcx, pcy: pcy, stars: [], vents: [], spires: [] };
    var N = W * H, px = new Uint32Array(N), rock = new Uint8Array(N), mark = new Uint8Array(N), planet = new Int8Array(N);
    var inBox = function (x) { return x >= box.x && x < box.x + box.w; };

    // the sky: flat bands, black high up, indigo, slate at the horizon, each pair meeting in three short dithered bands
    // (a quarter, a half, three quarters), as a console draws a sky from a few tiles
    var y1s = Math.round(gy * 0.40), y2s = Math.round(gy * 0.74), sh = Math.max(2, Math.round(gy / 48));
    for (var y = 0; y < H; y++) {
      var a = K, b = K, dd0 = 0;
      if (y >= y2s) { a = 0x0C; }
      else if (y >= y2s - 3 * sh) { a = 0x01; b = 0x0C; dd0 = 4 * (1 + Math.floor((y - (y2s - 3 * sh)) / sh)); }
      else if (y >= y1s) { a = 0x01; }
      else if (y >= y1s - 3 * sh) { a = K; b = 0x01; dd0 = 4 * (1 + Math.floor((y - (y1s - 3 * sh)) / sh)); }
      var ca = abgr(a), cb = abgr(b);
      for (var x = 0; x < W; x++) px[y * W + x] = bay(x, y) < dd0 ? cb : ca;
    }
    var bh = gy / 8;
    // stars: many and dim high up, fewer and paler toward the horizon; none on the planet or its halo
    var nStars = Math.round(W * gy / 120);
    for (var s = 0; s < nStars; s++) {
      var sx = Math.floor(rnd() * W), sy = Math.floor(rnd() * gy * 0.86), r0 = rnd(), r1 = rnd();
      if (r1 < sy / gy * 0.9) continue;                      // thinning out lower down
      if (Math.hypot(sx - pcx, sy - pcy) < R + 9) continue;
      var band = Math.floor(sy / bh), col = band < 4 ? (r0 < 0.62 ? 0x0C : r0 < 0.9 ? 0x21 : 0x30) : (r0 < 0.75 ? 0x21 : 0x30);
      px[sy * W + sx] = abgr(col);
      if (col !== 0x0C) L.stars.push([sx, sy, col]);
    }
    // a few big ones: a white point with pale arms
    for (var bs = 0; bs < Math.max(3, Math.round(W / 70)); bs++) {
      var bx = 2 + Math.floor(rnd() * (W - 4)), by2 = 2 + Math.floor(rnd() * gy * 0.45);
      if (Math.hypot(bx - pcx, by2 - pcy) < R + 12) continue;
      px[by2 * W + bx] = abgr(0x30);
      [[1, 0], [-1, 0], [0, 1], [0, -1]].forEach(function (d) { px[(by2 + d[1]) * W + bx + d[0]] = abgr(0x21); });
    }
    // the planet's halo, two steps: slate next to it, then slate dithered into the sky
    var x0 = Math.max(0, pcx - R - 8), x1 = Math.min(W, pcx + R + 9), y0 = Math.max(0, pcy - R - 8), y1 = Math.min(H, pcy + R + 9);
    for (y = y0; y < y1; y++) for (x = x0; x < x1; x++) {
      var d = Math.hypot(x - pcx + 0.5, y - pcy + 0.5);
      if (d > R && d <= R + 2.2) px[y * W + x] = abgr(0x0C);
      else if (d > R + 2.2 && d <= R + 5.5 && bay(x, y) < 8) px[y * W + x] = abgr(0x0C);
      else if (d > R + 5.5 && d <= R + 7.5 && bay(x, y) < 3) px[y * W + x] = abgr(0x0C);
    }
    // the planet: lit from the upper left, four steps (black, rust, orange, light orange) dithered where they meet; darker
    // seas and craters on its face
    var LX = -0.62, LY = -0.42, LZ = 0.66, ln = Math.hypot(LX, LY, LZ); LX /= ln; LY /= ln; LZ /= ln;
    var craters = [];
    for (var c = 0; c < 7; c++) craters.push([(rnd() - 0.5) * 1.4, (rnd() - 0.5) * 1.4, 0.12 + rnd() * 0.18]);
    var PC = [K, 0x07, 0x17, 0x27];
    for (y = y0; y < y1; y++) for (x = x0; x < x1; x++) {
      var u = (x - pcx + 0.5) / R, v = (y - pcy + 0.5) / R, rr = u * u + v * v;
      if (rr > 1) continue;
      var w = Math.sqrt(1 - rr), lit = u * LX + v * LY + w * LZ;
      var f = 0.10 * Math.sin(u * 5.1 + v * 2.3 + 1) + 0.07 * Math.sin(v * 9.3 - u * 1.7);     // seas and bands
      craters.forEach(function (k) { var dd = Math.hypot(u - k[0], v - k[1]); if (dd < k[2]) f -= 0.2 * Math.sqrt(1 - dd / k[2]); });
      var val = lit < 0 ? -1 : (lit + f) * 3.3 + (((x + y) & 1) ? 0.17 : -0.17);   // a checker only where two steps meet
      var lev = Math.max(0, Math.min(3, Math.floor(val)));
      if (lit < 0.04) lev = lit > -0.06 && bay(x, y) < 5 ? 1 : 0;             // the night side, a dithered edge to it
      px[y * W + x] = abgr(PC[lev]);
      planet[y * W + x] = lev;
    }
    // the far ridges: jagged peaks; the farthest indigo against the slate horizon, the nearer ones dark hills (part of the rock,
    // so they take its rim light). Lower outside the box, so the menu's side stays calm.
    function peaksOf(hIn, hOut, step, sd) {
      seed = sd;
      var peaks = [];
      for (var c2 = -30; c2 < W + 30; c2 += step * (0.6 + rnd() * 0.8)) peaks.push([c2, (inBox(c2) ? hIn : hOut) * (0.35 + rnd() * 0.65), 0.55 + rnd() * 0.7]);
      return function (xx) {
        var m = 0;
        peaks.forEach(function (p) { var hv = p[1] - Math.abs(xx - p[0]) * p[2]; if (hv > m) m = hv; });
        return m + (hash(xx >> 1, sd) < 0.3 ? 1 : 0) + (hash(xx, sd + 1) < 0.12 ? 1 : 0);   // a ragged skyline
      };
    }
    var far = peaksOf(box.h * 0.24, box.h * 0.11, 44, 501);
    for (x = 0; x < W; x++) {
      var ft = Math.round(gy - 8 - far(x));
      for (y = Math.max(0, ft); y < H; y++) { px[y * W + x] = abgr(y === ft && bay(x, y) < 8 ? 0x0C : 0x01); planet[y * W + x] = -1; }
    }
    var hills = peaksOf(box.h * 0.10, box.h * 0.05, 30, 733);

    // the rock: the near hills and the ground with its boulders, then the spires: tapering towers of Zebes' bubbly rock,
    // lumps all down their sides
    seed = 97;
    var discs = [];
    function groundY(xx) {
      return Math.round(gy + 2.5 * Math.sin(xx * 0.043 + 1.3) + 1.8 * Math.sin(xx * 0.11 + 0.4) + 1.2 * Math.sin(xx * 0.27) - (hash(xx >> 2, 7) < 0.22 ? 1 : 0));
    }
    for (x = 0; x < W; x++) {
      var top0 = Math.min(groundY(x), Math.round(gy - 1 - hills(x)));
      for (y = Math.max(0, top0); y < H; y++) { rock[y * W + x] = 1; mark[y * W + x] = 1; }
    }
    for (x = -6; x < W + 6; x += 7 + Math.floor(rnd() * 10)) {
      var br = (inBox(x) ? 3.2 : 2.6) + rnd() * (inBox(x) ? 4.5 : 3);
      discs.push([x + rnd() * 3, groundY(Math.max(0, Math.min(W - 1, x))) + br * 0.45, br, 0]);
    }
    var n = Math.max(2, Math.min(7, Math.round(box.w / 40)));
    var tallAt = pcx - R * 0.5, tallest = -1, best = 1e9, sp = [];
    for (var i = 0; i < n; i++) {
      var cx = box.x + box.w * (i + 0.5) / n + (rnd() - 0.5) * box.w / n * 0.45;
      sp.push(cx);
      if (Math.abs(cx - tallAt) < best) { best = Math.abs(cx - tallAt); tallest = i; }
    }
    sp[tallest] = Math.round(tallAt);
    var room = gy - box.y;
    for (i = 0; i < n; i++) {
      var d0 = Math.abs(i - tallest), h = room * (0.16 + rnd() * 0.22);
      if (d0 === 0) h = gy - (pcy - R * 0.1);
      else if (d0 === 1) h = Math.max(h, room * (0.36 + rnd() * 0.12));
      h = Math.min(h, room - 6);
      var hw0 = Math.max(4, Math.min(11, box.w / n * 0.24)) * (0.7 + h / room * 0.7), lean = (rnd() - 0.5) * 0.14, ph = rnd() * 6;
      var top = gy - h, bx0 = sp[i];
      var at = function (yy) {                                 // the tower's middle and half-width at a height
        var t = Math.max(0, Math.min(1, (gy - yy) / h));
        return [bx0 + lean * (gy - yy) + Math.sin(t * 5 + ph) * hw0 * 0.18, hw0 * Math.pow(1 - t, 0.75) * (1 + 0.15 * Math.sin(t * 17 + ph * 2)) + 0.7];
      };
      for (y = Math.floor(top); y <= gy + 4; y++) {
        if (y < 0 || y >= H) continue;
        var cw = at(y);
        for (x = Math.round(cw[0] - cw[1]); x <= Math.round(cw[0] + cw[1]); x++) if (x >= 0 && x < W) { rock[y * W + x] = 1; mark[y * W + x] = 1; }
      }
      var side = rnd() < 0.5 ? -1 : 1;
      for (y = gy - 2; y > top + 3; y -= Math.max(3, hw0 * (0.55 + rnd() * 0.4) * (0.5 + 0.5 * (gy - y) / h + 0.25))) {
        var cw2 = at(y), r = Math.max(1.4, cw2[1] * (0.45 + rnd() * 0.3));
        discs.push([cw2[0] + side * cw2[1] * (0.7 + rnd() * 0.25), y, r, 0]);           // a lump on the edge
        if (cw2[1] > 3 && rnd() < 0.3) discs.push([cw2[0] + (rnd() - 0.5) * cw2[1] * 0.8, y + 1, cw2[1] * (0.55 + rnd() * 0.25), 1]);   // a bubble's seam inside
        if (rnd() < 0.7) side = -side;
      }
      var tc = at(top + 1);
      discs.push([tc[0], top + 1.2, Math.max(1.6, hw0 * 0.22), 0]);                       // a knob on top
      L.spires.push({ x: Math.round(bx0), top: Math.round(top), h: Math.round(h), tall: i === tallest });
    }
    // the foreground: low boulders in the ground, only their tops catching the sky's light
    seed = 151;
    for (y = gy + 10; y < H + 6; y += 10 + Math.floor(rnd() * 8)) for (x = -4 + Math.floor(rnd() * 24); x < W + 6; x += 22 + Math.floor(rnd() * 34)) {
      if (rnd() < 0.45) continue;
      discs.push([x, y, 4 + rnd() * 5 * Math.min(1.6, 0.6 + (y - gy) / 60), 2]);
    }
    // paint the lumps in order (later ones in front): fill, and a ring at the edge facing the planet (a seam where it meets
    // another). Kind 1 marks a seam only, kind 2 only its top arc (the foreground).
    discs.forEach(function (dk) {
      var cx2 = dk[0], cy2 = dk[1], r2 = dk[2], kind = dk[3];
      var vx = pcx - cx2, vy = pcy - cy2, vl = Math.hypot(vx, vy) || 1; vx /= vl; vy /= vl;
      if (kind === 2) { vx = 0.25; vy = -1; }
      for (var yy = Math.floor(cy2 - r2); yy <= Math.ceil(cy2 + r2); yy++) {
        if (yy < 0 || yy >= H) continue;
        for (var xx = Math.floor(cx2 - r2); xx <= Math.ceil(cx2 + r2); xx++) {
          if (xx < 0 || xx >= W) continue;
          var dx = xx + 0.5 - cx2, dy = yy + 0.5 - cy2, dd = Math.hypot(dx, dy);
          if (dd > r2) continue;
          var o = yy * W + xx, ring = dd > r2 - 1.15 && (dx * vx + dy * vy) / (dd || 1) > (kind === 2 ? 0.55 : 0.4);
          if (kind === 0) { rock[o] = 1; mark[o] = ring ? 2 : 1; }
          else if (rock[o] && ring) mark[o] = kind === 2 ? 3 : 2;
        }
      }
    });
    // colour the rock: black; its outer edge lit by the planet (orange) where it faces it and it's near, else a cool indigo on
    // top edges; the seams between lumps indigo on the lit side; the foreground's boulder tops a dithered indigo
    for (y = 0; y < H; y++) for (x = 0; x < W; x++) {
      var o2 = y * W + x;
      if (!rock[o2]) continue;
      planet[o2] = -1;
      var isRock = function (xx, yy) { return xx < 0 || xx >= W || yy >= H || (yy >= 0 && rock[yy * W + xx]); };
      var dxp = pcx - x, dyp = pcy - y, dl = Math.hypot(dxp, dyp) || 1, nx = Math.round(x + dxp / dl * 1.4), ny = Math.round(y + dyp / dl * 1.4);
      var edge = !isRock(x, y - 1) || !isRock(x - 1, y) || !isRock(x + 1, y);
      var colr = K;
      if (edge) {
        var lit2 = !isRock(nx, ny), near = dl < R * 3.4;
        if (lit2 && near) colr = 0x17;
        else if (!isRock(x, y - 1) && (lit2 || bay(x, y) < 8)) colr = 0x01;
      } else if (mark[o2] === 2 && dl < R * 4.2 && bay(x, y) < 11) colr = 0x01;
      else if (mark[o2] === 3 && bay(x, y) < 8) colr = 0x01;
      px[o2] = abgr(colr);
    }
    // vents into the caverns: short slits in the rock near the spires' feet, dim red (they breathe: see moving())
    seed = 313;
    var nv = Math.max(2, Math.min(5, Math.round(box.w / 70)));
    for (var vI = 0; vI < nv; vI++) {
      var vx2 = Math.round(box.x + box.w * (vI + 0.3 + rnd() * 0.4) / nv), vy2 = groundY(Math.max(0, Math.min(W - 1, vx2))) + 4 + Math.floor(rnd() * 4);
      var vw = 3 + Math.floor(rnd() * 3), ok = vy2 < H - 2;
      for (var q = -1; q <= vw && ok; q++) for (var qy = -1; qy <= 1; qy++) { var xx2 = vx2 + q, yy2 = vy2 + qy; if (xx2 < 0 || xx2 >= W || !rock[yy2 * W + xx2] || px[yy2 * W + xx2] !== abgr(K)) ok = false; }
      if (!ok) continue;
      for (q = 0; q < vw; q++) px[vy2 * W + vx2 + q] = abgr(0x06);
      L.vents.push([vx2, vy2, vw, Math.floor(rnd() * 97)]);
    }
    L.rock = rock; L.planet = planet; L.px = px;
    var cv = document.createElement('canvas'); cv.width = W; cv.height = H;
    var cx3 = cv.getContext('2d'), img = cx3.createImageData(W, H);
    new Uint32Array(img.data.buffer).set(px);
    cx3.putImageData(img, 0, 0);
    still = cv;
  }

  function dot(ctx, c, x, y) { ctx.fillStyle = css(c); ctx.fillRect(x, y, 1, 1); }

  /** What moves, at 10 frames a second (T): a star twinkling (one at a time), thin mist drifting across the planet, mist
   *  wisps at the spires' feet, the vents' glow breathing now and then, and two or three fliers far off. */
  function moving(ctx, T) {
    var W = L.W, H = L.H, box = L.box, R = L.R, pcx = L.pcx, pcy = L.pcy, gy = L.gy, planet = L.planet, rock = L.rock;
    // a star twinkles, one at a time: brighter, a small cross, back
    if (L.stars.length) {
      var cyc = Math.floor(T / 7), ph = T % 7, st = L.stars[Math.floor(hash(cyc, 41) * L.stars.length)];
      var seq = [0x21, 0x30, 0x30, 0x30, 0x21, -1, -1][ph];
      if (seq >= 0) {
        dot(ctx, seq, st[0], st[1]);
        if (ph >= 1 && ph <= 3) [[1, 0], [-1, 0], [0, 1], [0, -1]].forEach(function (d) {
          var x = st[0] + d[0], y = st[1] + d[1];
          if (x >= 0 && y >= 0 && x < W && y < gy && !rock[y * W + x] && planet[y * W + x] !== -1) dot(ctx, ph === 2 ? 0x21 : 0x0C, x, y);
        });
      }
    }
    // thin mist drifting across the planet's face: long wisps a shade darker where they pass (sprites over its tiles), a
    // checker through the middle of each wisp and every fourth pixel at its ends
    var DARKER = [0, 0, 0x07, 0x17];
    for (var j = 0; j < 3; j++) {
      var my = Math.round(pcy - R * 0.5 + j * R * 0.42), off = Math.floor(T / (10 + j * 5)) * (j === 1 ? -1 : 1);
      for (var x = pcx - R; x <= pcx + R; x++) {
        if (x < 0 || x >= W) continue;
        var a = x - off, cell = Math.floor(a / 14), on = hash(cell, j * 7 + 3) < 0.5;
        if (!on) continue;
        var into = a - cell * 14, prevOn = hash(cell - 1, j * 7 + 3) < 0.5, nextOn = hash(cell + 1, j * 7 + 3) < 0.5;
        var end = (!prevOn && into < 4) || (!nextOn && into > 9);
        var y = my + (hash(cell, j + 11) < 0.5 ? 0 : 1);
        if (y < 0 || y >= H) continue;
        if (end ? (x & 3) !== 0 : ((x + y) & 1)) continue;
        var lev = planet[y * W + x];
        if (lev >= 2) dot(ctx, DARKER[lev], x, y);
      }
    }
    // mist wisps at the spires' feet, drifting right and round again
    for (var wI = 0; wI < 3; wI++) {
      var len = 22 + wI * 7, span = box.w + len * 2, wx = box.x - len + ((Math.floor(T / (5 + wI * 2)) + wI * 61) % span), wy = gy - 4 + wI * 3;
      for (var r2 = 0; r2 < 2; r2++) {
        var yy = wy + r2, half = len / 2 - r2 * 4;
        if (yy < 0 || yy >= H) continue;
        for (var xx = Math.round(wx - half); xx < wx + half; xx++) {
          if (xx < 0 || xx >= W || ((xx + yy + r2) & 1)) continue;
          if (Math.abs(xx - wx) > half - 3 && (xx & 2)) continue;   // thinning at the ends
          if (rock[yy * W + xx] || planet[yy * W + xx] === -1) dot(ctx, 0x0C, xx, yy);
        }
      }
    }
    // the vents breathe now and then: dim most of the time, a slow rise to orange and back
    L.vents.forEach(function (v, i) {
      var P = 80 + i * 17, b = ((T + v[3]) % P) / P, g = b < 0.14 ? b / 0.14 : b < 0.34 ? 1 - (b - 0.14) / 0.2 : 0;
      if (g <= 0.2) return;
      var x0 = v[0], y0 = v[1], w = v[2];
      for (var q = 0; q < w; q++) dot(ctx, g > 0.6 && q > 0 && q < w - 1 ? 0x27 : 0x16, x0 + q, y0);
      if (g > 0.45) for (q = -1; q <= w; q++) {
        if ((q + T) & 1) dot(ctx, 0x06, x0 + q, y0 - 1);
        if ((q + T + 1) & 1 && g > 0.7) dot(ctx, 0x06, x0 + q, y0 + 1);
      }
    });
    // fliers far off: small dark wings beating slowly, drifting over the planet and the horizon
    var nf = box.w > 150 ? 3 : 2;
    for (var f = 0; f < nf; f++) {
      var sp2 = box.w + 40, dir = f === 1 ? -1 : 1, step = Math.floor(T / (4 + f * 2)) + f * 71;
      var fx = dir > 0 ? box.x - 20 + (step % sp2) : box.x + box.w + 20 - (step % sp2);
      var fy = Math.round(pcy + R * 0.45 + f * 10 - 8 + 2 * Math.sin((T + f * 23) / 13));
      if (fy >= gy - 6) fy = gy - 6 - f * 3;
      var up = ((T >> 2) + f) & 1;
      var shape = up ? [[-2, -1], [2, -1], [-1, 0], [0, 0], [1, 0]] : [[-2, 0], [-1, 0], [0, 0], [1, 0], [2, 0], [0, 1]];
      shape.forEach(function (p) { var x = fx + p[0], y = fy + p[1]; if (x >= 0 && x < W && y >= 0 && y < H) dot(ctx, K, x, y); });
    }
  }

  window.MScene = {
    draw: function (ctx, W, H, t, box) {
      box = box || { x: 0, y: 0, w: W, h: H };
      var k = W + 'x' + H + ':' + box.x + ',' + box.y + ',' + box.w + ',' + box.h;
      if (!still || key !== k) { key = k; build(W, H, box); }
      ctx.drawImage(still, 0, 0);
      moving(ctx, (t || 0) >> 1);
    },
    sleep: function () {}, wake: function () {},               // menu.js drives every frame; nothing runs on its own
    // tests (tests/scenetest.py): the palettes, the still layer, the plan
    BG: BG, SP: SP, BLACK: K,
    _still: function () { return still; },
    _plan: function () { return L && { gy: L.gy, R: L.R, pcx: L.pcx, pcy: L.pcy, spires: L.spires, vents: L.vents.length, stars: L.stars.length }; }
  };
})();
