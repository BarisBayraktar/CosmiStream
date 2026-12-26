/*
 * CosmiStream TV - Theme-aware minimalist geometric backdrops for the profile / welcome screen.
 * Pure ES5 / Chromium 56 safe HTML5 Canvas 2D renderer matching Desktop and Android TV.
 * GPL-3.0-or-later.
 */
(function () {
  var DEFAULT_ID = 'astrolabe';
  var CATEGORIES = ['Astro & Cinema', 'Sci-Fi', 'Comic'];
  var OPTIONS = [
    // Astro & Cinema
    { id: 'astrolabe', label: 'Astrolabe', category: 'Astro & Cinema' },
    { id: 'black_hole', label: 'Black Hole', category: 'Astro & Cinema' },
    { id: 'milky_way', label: 'Milky Way', category: 'Astro & Cinema' },
    { id: 'ringed_planet', label: 'Ringed Planet', category: 'Astro & Cinema' },
    { id: 'classic', label: 'Classic (Original)', category: 'Astro & Cinema' },
    { id: 'solid', label: 'Solid', category: 'Astro & Cinema' },
    // Sci-Fi
    { id: 'warp_speed', label: 'Warp Speed', category: 'Sci-Fi' },
    { id: 'hyperspace', label: 'Hyperspace', category: 'Sci-Fi' },
    { id: 'monolith', label: 'Monolith', category: 'Sci-Fi' },
    { id: 'deep_radar', label: 'Deep Space Radar', category: 'Sci-Fi' },
    { id: 'desert_planet', label: 'Desert Planet', category: 'Sci-Fi' },
    { id: 'cyber_noir', label: 'Neon Rain', category: 'Sci-Fi' },
    { id: 'digital_rain', label: 'Digital Rain', category: 'Sci-Fi' },
    // Comic
    { id: 'comic_halftone', label: 'Comic Panels', category: 'Comic' },
    { id: 'night_signal', label: 'Night Signal', category: 'Comic' },
    { id: 'cosmic_web', label: 'Web Grid', category: 'Comic' },
    { id: 'multiverse_portal', label: 'Multiverse', category: 'Comic' }
  ];

  var THEMES = [
    { id: 'cosmic-gold', name: 'Cosmic Gold', bg: '#0A0D16', sidebar: '#0E1322', surface: '#151C2E', surface2: '#1C2540', acc: '#D4A353', accBright: '#F0B44C', sec: '#6092FF', txt: '#F5F7FC', muted: '#92A0BD', dim: '#5E6A85' },
    { id: 'event-horizon', name: 'Event Horizon', bg: '#05060B', sidebar: '#0A0C14', surface: '#151925', surface2: '#1E2436', acc: '#F0B44C', accBright: '#F7C978', sec: '#7C9CFF', txt: '#F4F6FB', muted: '#8C94A8', dim: '#5A6174' },
    { id: 'emerald-cinema', name: 'Emerald Cinema', bg: '#081213', sidebar: '#0D1A1C', surface: '#142629', surface2: '#1C3539', acc: '#34D399', accBright: '#6EE7B7', sec: '#60A5FA', txt: '#F0FDF9', muted: '#8FB3AC', dim: '#54736E' },
    { id: 'crimson-theater', name: 'Crimson Theater', bg: '#120A0E', sidebar: '#1A0F14', surface: '#26161E', surface2: '#36202B', acc: '#F43F5E', accBright: '#FB7185', sec: '#FB923C', txt: '#FFF1F2', muted: '#B8959D', dim: '#755A61' },
    { id: 'nuvio-midnight', name: 'Midnight Violet', bg: '#06070B', sidebar: '#0B0D14', surface: '#131622', surface2: '#1D2234', acc: '#8B5CF6', accBright: '#A78BFA', sec: '#38BDF8', txt: '#F8FAFC', muted: '#94A3B8', dim: '#5B677B' },
    { id: 'red-giant', name: 'Cosmic Epoch', bg: '#030306', sidebar: '#000000', surface: '#0B0C11', surface2: '#171922', acc: '#9E1B32', accBright: '#C72B47', sec: '#D9A93E', txt: '#F5F6FA', muted: '#8E95A5', dim: '#585E6B' },
    { id: 'oled-obsidian', name: 'OLED Obsidian', bg: '#06070A', sidebar: '#0A0B0F', surface: '#13151B', surface2: '#1C1F28', acc: '#D4A353', accBright: '#F0B44C', sec: '#6092FF', txt: '#F8FAFC', muted: '#94A3B8', dim: '#5C6678' },
    { id: 'cosmic-light', name: 'Cosmic Light', bg: '#FAF6EC', sidebar: '#F3ECDC', surface: '#FFFDF8', surface2: '#EAE0CA', acc: '#B8842E', accBright: '#9E6E20', sec: '#2563EB', txt: '#0E1629', muted: '#5A657D', dim: '#8A92A6' }
  ];

  function getTheme(id) {
    for (var i = 0; i < THEMES.length; i++) if (THEMES[i].id === id) return THEMES[i];
    return THEMES[0];
  }

  function applyTheme(id) {
    var t = getTheme(id);
    var r = document.documentElement.style;
    r.setProperty('--bg', t.bg);
    r.setProperty('--sidebar', t.sidebar);
    r.setProperty('--surface', t.surface);
    r.setProperty('--surface-2', t.surface2);
    r.setProperty('--gold', t.acc);
    r.setProperty('--gold-bright', t.accBright);
    r.setProperty('--indigo', t.sec);
    r.setProperty('--text', t.txt);
    r.setProperty('--muted', t.muted);
    r.setProperty('--dim', t.dim);
    r.setProperty('--ring', '0 0 0 0.1rem ' + t.acc);
    var light = isLightHex(t.bg);
    document.body.classList.toggle('theme-light', light);
    return t;
  }

  function resolveId(id) {
    if (id === 'stars') return 'classic';
    for (var i = 0; i < OPTIONS.length; i++) if (OPTIONS[i].id === id) return id;
    return DEFAULT_ID;
  }

  function parseHex(h) {
    var s = String(h || '#000000').replace('#', '');
    return [parseInt(s.slice(0, 2), 16) || 0, parseInt(s.slice(2, 4), 16) || 0, parseInt(s.slice(4, 6), 16) || 0];
  }

  function isLightHex(h) {
    var c = parseHex(h);
    return (0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2]) / 255 > 0.52;
  }

  function rgba(rgb, a) {
    var cl = Math.max(0, Math.min(1, a));
    return 'rgba(' + rgb[0] + ',' + rgb[1] + ',' + rgb[2] + ',' + cl.toFixed(3) + ')';
  }

  function blendRgb(a, b, t) {
    return [
      Math.round(a[0] * (1 - t) + b[0] * t),
      Math.round(a[1] * (1 - t) + b[1] * t),
      Math.round(a[2] * (1 - t) + b[2] * t)
    ];
  }

  function la(base, light) {
    return Math.min(0.92, Math.max(0, base * (light ? 1.35 : 1.22)));
  }

  // Deterministic PRNG (Mulberry32) so every redraw matches identically
  function makeRng(seed) {
    var a = seed >>> 0;
    return function () {
      a = (a + 0x6D2B79F5) >>> 0;
      var t = Math.imul(a ^ (a >>> 15), 1 | a);
      t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
  }

  function radialGlow(ctx, cx, cy, r, rgb, a, w, h) {
    if (r <= 1) return;
    var g = ctx.createRadialGradient(cx, cy, 0, cx, cy, r);
    g.addColorStop(0, rgba(rgb, a));
    g.addColorStop(1, rgba(rgb, 0));
    ctx.fillStyle = g;
    ctx.fillRect(0, 0, w, h);
  }

  function drawDiamond(ctx, cx, cy, sz, color) {
    var inner = sz * 0.18;
    ctx.beginPath();
    ctx.moveTo(cx, cy - sz);
    ctx.bezierCurveTo(cx + inner * 0.35, cy - inner, cx + inner, cy - inner * 0.35, cx + sz, cy);
    ctx.bezierCurveTo(cx + inner, cy + inner * 0.35, cx + inner * 0.35, cy + inner, cx, cy + sz);
    ctx.bezierCurveTo(cx - inner * 0.35, cy + inner, cx - inner, cy + inner * 0.35, cx - sz, cy);
    ctx.bezierCurveTo(cx - inner, cy - inner * 0.35, cx - inner * 0.35, cy - inner, cx, cy - sz);
    ctx.closePath();
    ctx.fillStyle = color;
    ctx.fill();
  }

  function drawBrackets(ctx, w, h, acc, light, lw) {
    var u = Math.min(w, h);
    var bpx = w * 0.055, bpy = h * 0.072, bLen = u * 0.030;
    ctx.lineWidth = lw * 1.15;
    ctx.strokeStyle = rgba(acc, la(0.24, light));
    var corners = [[bpx, bpy, 1, 1], [w - bpx, bpy, -1, 1], [bpx, h - bpy, 1, -1], [w - bpx, h - bpy, -1, -1]];
    for (var i = 0; i < corners.length; i++) {
      var c = corners[i];
      ctx.beginPath();
      ctx.moveTo(c[0], c[1] + c[3] * bLen);
      ctx.lineTo(c[0], c[1]);
      ctx.lineTo(c[0] + c[2] * bLen, c[1]);
      ctx.stroke();
    }
  }

  // ---- Astro & Cinema -------------------------------------------------------------------------------

  function paintAstrolabe(ctx, w, h, P) {
    var u = Math.min(w, h), scale = Math.max(0.45, u / 1080), lw1 = Math.max(0.85, 1.15 * scale);
    var cx = w * 0.5, cy = h * 0.5, PI2 = Math.PI * 2;
    ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h);
    radialGlow(ctx, cx, cy, Math.max(w, h) * 0.62, P.sec, P.light ? 0.047 : 0.063, w, h);

    var rInner = u * 0.43, rMid = u * 0.56, rOuter = u * 0.76;
    ctx.save();
    ctx.strokeStyle = rgba(P.txt, la(0.11, P.light)); ctx.lineWidth = lw1;
    if (ctx.setLineDash) ctx.setLineDash([4 * scale, 9 * scale]);
    ctx.beginPath(); ctx.arc(cx, cy, rInner, 0, PI2); ctx.stroke();
    ctx.restore();

    ctx.lineWidth = lw1;
    ctx.strokeStyle = rgba(P.sec, la(0.20, P.light)); ctx.beginPath(); ctx.arc(cx, cy, rMid, 0, PI2); ctx.stroke();
    ctx.strokeStyle = rgba(P.acc, la(0.16, P.light)); ctx.beginPath(); ctx.arc(cx, cy, rOuter, 0, PI2); ctx.stroke();

    var bases = [195, 15];
    for (var b = 0; b < bases.length; b++) {
      for (var deg = bases[b]; deg < bases[b] + 60; deg += 3) {
        var rad = deg * Math.PI / 180, major = (deg % 15 === 0), tLen = (major ? 10 : 5) * scale;
        ctx.strokeStyle = rgba(major ? P.acc : P.txt, la(major ? 0.36 : 0.15, P.light));
        ctx.beginPath();
        ctx.moveTo(cx + Math.cos(rad) * rMid, cy + Math.sin(rad) * rMid);
        ctx.lineTo(cx + Math.cos(rad) * (rMid + tLen), cy + Math.sin(rad) * (rMid + tLen));
        ctx.stroke();
      }
    }

    // Sweeping tilted orbital ellipse + 35mm ticks
    ctx.save(); ctx.translate(cx, cy); ctx.rotate(-16 * Math.PI / 180);
    var erx = Math.max(w, h) * 0.56, ery = u * 0.31;
    ctx.save(); ctx.scale(erx, ery); ctx.beginPath(); ctx.arc(0, 0, 1, 0, PI2); ctx.restore();
    ctx.lineWidth = lw1 * 1.2; ctx.strokeStyle = rgba(P.acc, la(0.30, P.light)); ctx.stroke();
    ctx.save(); ctx.scale(erx * 0.955, ery * 0.955); ctx.beginPath(); ctx.arc(0, 0, 1, 0, PI2); ctx.restore();
    ctx.lineWidth = lw1 * 0.85; ctx.strokeStyle = rgba(P.acc, la(0.15, P.light)); ctx.stroke();
    var tw = 5.5 * scale, th = 2.6 * scale;
    ctx.fillStyle = rgba(P.acc, la(0.28, P.light));
    for (var d = 0; d < 360; d += 5) {
      if ((d > 65 && d < 115) || (d > 245 && d < 295)) continue;
      var rr = d * Math.PI / 180;
      var mx = erx * 0.9775 * Math.cos(rr), my = ery * 0.9775 * Math.sin(rr);
      var ang = Math.atan2(ery * 0.9775 * Math.cos(rr), -erx * 0.9775 * Math.sin(rr));
      ctx.save(); ctx.translate(mx, my); ctx.rotate(ang);
      ctx.fillRect(-tw * 0.5, -th * 0.5, tw, th); ctx.restore();
    }
    ctx.restore();

    if (w >= 220) {
      var margin = Math.max(4, w * 0.022), railW = Math.max(4, w * 0.014), yTop = h * 0.14, yBot = h * 0.86;
      var sides = [margin, w - margin - railW];
      for (var si = 0; si < sides.length; si++) {
        var sx = sides[si];
        var lg = ctx.createLinearGradient(0, yTop, 0, yBot);
        lg.addColorStop(0, rgba(P.txt, 0)); lg.addColorStop(0.22, rgba(P.txt, la(0.12, P.light)));
        lg.addColorStop(0.78, rgba(P.txt, la(0.12, P.light))); lg.addColorStop(1, rgba(P.txt, 0));
        ctx.strokeStyle = lg; ctx.lineWidth = lw1 * 0.85;
        ctx.beginPath(); ctx.moveTo(sx, yTop); ctx.lineTo(sx, yBot); ctx.moveTo(sx + railW, yTop); ctx.lineTo(sx + railW, yBot); ctx.stroke();
        var step = Math.max(6, h * 0.032), sw = railW * 0.44, sh = step * 0.36;
        for (var y = h * 0.18; y < h * 0.82; y += step) {
          var ny = (y - h * 0.5) / (h * 0.34), fade = Math.max(0, 1 - ny * ny);
          ctx.strokeStyle = rgba(P.acc, la(0.20 * fade, P.light));
          ctx.strokeRect(sx + (railW - sw) * 0.5, y - sh * 0.5, sw, sh);
        }
      }
    }

    drawBrackets(ctx, w, h, P.acc, P.light, lw1);

    // Upper-left ringed planet
    var px = w * 0.175, py = h * 0.245, pr = u * 0.044;
    ctx.save(); ctx.translate(px, py); ctx.rotate(-22 * Math.PI / 180);
    ctx.save(); ctx.scale(pr * 2.25, pr * 0.62); ctx.beginPath(); ctx.arc(0, 0, 1, Math.PI, PI2); ctx.restore();
    ctx.lineWidth = lw1 * 1.25; ctx.strokeStyle = rgba(P.acc, la(0.36, P.light)); ctx.stroke(); ctx.restore();
    ctx.fillStyle = P.bgHex; ctx.beginPath(); ctx.arc(px, py, pr, 0, PI2); ctx.fill();
    ctx.save(); ctx.beginPath(); ctx.arc(px, py, pr, 0, PI2); ctx.clip();
    ctx.fillStyle = rgba(P.sec, la(0.11, P.light)); ctx.beginPath(); ctx.arc(px - pr * 0.34, py - pr * 0.16, pr * 1.02, 0, PI2); ctx.fill();
    ctx.strokeStyle = rgba(P.sec, la(0.18, P.light)); ctx.lineWidth = lw1 * 0.85;
    var dys = [-0.34, 0.28];
    for (var di = 0; di < dys.length; di++) {
      ctx.beginPath(); ctx.moveTo(px - pr, py + pr * dys[di]);
      ctx.bezierCurveTo(px - pr * 0.3, py + pr * (dys[di] + 0.14), px + pr * 0.3, py + pr * (dys[di] + 0.14), px + pr, py + pr * dys[di]);
      ctx.stroke();
    }
    ctx.restore();
    ctx.lineWidth = lw1 * 1.3; ctx.strokeStyle = rgba(P.acc, la(0.46, P.light)); ctx.beginPath(); ctx.arc(px, py, pr, 0, PI2); ctx.stroke();
    ctx.save(); ctx.translate(px, py); ctx.rotate(-22 * Math.PI / 180);
    ctx.save(); ctx.scale(pr * 2.25, pr * 0.62); ctx.beginPath(); ctx.arc(0, 0, 1, 0, Math.PI); ctx.restore();
    ctx.lineWidth = lw1 * 1.35; ctx.strokeStyle = rgba(P.acc, la(0.58, P.light)); ctx.stroke();
    ctx.save(); ctx.scale(pr * 1.92, pr * 0.53); ctx.beginPath(); ctx.arc(0, 0, 1, 0, Math.PI); ctx.restore();
    ctx.lineWidth = lw1 * 0.85; ctx.strokeStyle = rgba(P.acc, la(0.30, P.light)); ctx.stroke(); ctx.restore();

    // Upper-right crescent moon
    var mmx = w * 0.825, mmy = h * 0.245, mr = u * 0.030;
    ctx.lineWidth = lw1 * 0.9; ctx.strokeStyle = rgba(P.sec, la(0.20, P.light)); ctx.beginPath(); ctx.arc(mmx, mmy, mr * 1.65, 0, PI2); ctx.stroke();
    var satA = -38 * Math.PI / 180;
    ctx.fillStyle = rgba(P.acc, la(0.62, P.light)); ctx.beginPath(); ctx.arc(mmx + Math.cos(satA) * mr * 1.65, mmy + Math.sin(satA) * mr * 1.65, Math.max(1.5, 2.5 * scale), 0, PI2); ctx.fill();
    ctx.save(); ctx.beginPath(); ctx.arc(mmx, mmy, mr, 0, PI2); ctx.clip();
    ctx.fillStyle = rgba(P.acc, la(0.44, P.light)); ctx.fillRect(mmx - mr, mmy - mr, mr * 2, mr * 2);
    ctx.fillStyle = P.bgHex; ctx.beginPath(); ctx.arc(mmx - mr * 0.44, mmy - mr * 0.18, mr * 0.92, 0, PI2); ctx.fill(); ctx.restore();
    ctx.lineWidth = lw1 * 1.35; ctx.strokeStyle = rgba(P.acc, la(0.66, P.light)); ctx.beginPath(); ctx.arc(mmx, mmy, mr, -65 * Math.PI / 180, 105 * Math.PI / 180); ctx.stroke();

    // Lower-right 35mm cinema reel rosette
    var rx = w * 0.820, ry = h * 0.765, rr2 = u * 0.062;
    ctx.lineWidth = lw1 * 1.25; ctx.strokeStyle = rgba(P.acc, la(0.36, P.light)); ctx.beginPath(); ctx.arc(rx, ry, rr2, 0, PI2); ctx.stroke();
    ctx.lineWidth = lw1 * 0.85; ctx.strokeStyle = rgba(P.sec, la(0.24, P.light)); ctx.beginPath(); ctx.arc(rx, ry, rr2 * 0.88, 0, PI2); ctx.stroke();
    ctx.lineWidth = lw1 * 1.05; ctx.strokeStyle = rgba(P.acc, la(0.44, P.light)); ctx.beginPath(); ctx.arc(rx, ry, rr2 * 0.19, 0, PI2); ctx.stroke();
    ctx.fillStyle = rgba(P.acc, la(0.56, P.light)); ctx.beginPath(); ctx.arc(rx, ry, rr2 * 0.07, 0, PI2); ctx.fill();
    ctx.lineWidth = lw1; ctx.strokeStyle = rgba(P.acc, la(0.30, P.light));
    for (var k = 0; k < 5; k++) {
      var a = (k * 72 - 18) * Math.PI / 180;
      ctx.beginPath(); ctx.arc(rx + Math.cos(a) * rr2 * 0.53, ry + Math.sin(a) * rr2 * 0.53, rr2 * 0.21, 0, PI2); ctx.stroke();
    }

    // Lower-left play-triangle constellation
    var cPts = [[w * 0.135, h * 0.72], [w * 0.195, h * 0.765], [w * 0.145, h * 0.825], [w * 0.235, h * 0.845]];
    ctx.lineWidth = lw1 * 0.95; ctx.strokeStyle = rgba(P.sec, la(0.26, P.light));
    ctx.beginPath();
    for (var ci = 0; ci < cPts.length - 1; ci++) { ctx.moveTo(cPts[ci][0], cPts[ci][1]); ctx.lineTo(cPts[ci + 1][0], cPts[ci + 1][1]); }
    ctx.stroke();
    ctx.strokeStyle = rgba(P.sec, la(0.15, P.light)); ctx.beginPath(); ctx.moveTo(cPts[0][0], cPts[0][1]); ctx.lineTo(cPts[2][0], cPts[2][1]); ctx.stroke();
    for (var cj = 0; cj < cPts.length; cj++) {
      ctx.fillStyle = rgba(cj === 1 ? P.acc : P.sec, la(0.64, P.light));
      ctx.beginPath(); ctx.arc(cPts[cj][0], cPts[cj][1], (cj === 1 ? 2.6 : 2.0) * scale, 0, PI2); ctx.fill();
    }

    var dStars = [[0.285, 0.155, 11, 1, 0.68], [0.715, 0.145, 9, 0, 0.62], [0.115, 0.435, 8, 0, 0.52], [0.885, 0.445, 10, 1, 0.58], [0.275, 0.845, 9, 1, 0.56], [0.710, 0.855, 8, 0, 0.52], [0.495, 0.105, 7, 1, 0.52]];
    for (var ds = 0; ds < dStars.length; ds++) {
      var st = dStars[ds];
      drawDiamond(ctx, w * st[0], h * st[1], st[2] * scale, rgba(st[3] ? P.acc : P.sec, la(st[4], P.light)));
    }
    var rnd = makeRng(2026);
    for (var i = 0; i < 95; i++) {
      var sx2 = rnd() * w, sy2 = rnd() * h, rp = rnd(), ap = rnd(), cp = rnd();
      if (Math.abs(sx2 - cx) < w * 0.24 && Math.abs(sy2 - cy) < h * 0.20) continue;
      ctx.fillStyle = rgba(cp < 0.32 ? P.acc : (cp < 0.72 ? P.sec : P.txt), la(0.15 + ap * 0.36, P.light));
      ctx.beginPath(); ctx.arc(sx2, sy2, (0.7 + rp * 1.1) * scale, 0, PI2); ctx.fill();
    }
  }

  function paintBlackHole(ctx, w, h, P) {
    var u = Math.min(w, h), scale = Math.max(0.45, u / 1080), lw1 = Math.max(0.85, 1.15 * scale);
    var cx = w * 0.5, cy = h * 0.5, PI2 = Math.PI * 2;
    ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h);
    radialGlow(ctx, cx, cy, u * 0.65, P.acc, P.light ? 0.047 : 0.07, w, h);

    var bhR = u * 0.23;
    ctx.save(); ctx.translate(cx, cy); ctx.rotate(-12 * Math.PI / 180);
    for (var i = 0; i < 5; i++) {
      var rr = bhR * (1.14 + i * 0.12), al = 0.36 - i * 0.055;
      ctx.lineWidth = Math.max(0.75, (1.4 - i * 0.16) * scale);
      ctx.strokeStyle = rgba(i < 3 ? P.acc : P.sec, la(al, P.light));
      ctx.beginPath(); ctx.arc(0, 0, rr, -168 * Math.PI / 180, -12 * Math.PI / 180); ctx.stroke();
      ctx.strokeStyle = rgba(i >= 2 ? P.sec : P.acc, la(al * 0.72, P.light));
      ctx.beginPath(); ctx.arc(0, 0, rr * 0.94, 16 * Math.PI / 180, 164 * Math.PI / 180); ctx.stroke();
    }
    for (var j = 0; j < 7; j++) {
      var rx = bhR * (1.95 + j * 0.34), ry = bhR * (0.28 + j * 0.055);
      ctx.save(); ctx.scale(rx, ry); ctx.beginPath(); ctx.arc(0, 0, 1, Math.PI, PI2); ctx.restore();
      ctx.lineWidth = Math.max(0.75, (1.35 - j * 0.12) * scale);
      ctx.strokeStyle = rgba(j % 2 === 0 ? P.acc : P.sec, la(0.38 - j * 0.042, P.light)); ctx.stroke();
    }
    var er = bhR * 1.02;
    ctx.fillStyle = P.bgHex; ctx.beginPath(); ctx.arc(0, 0, er, 0, PI2); ctx.fill();
    ctx.lineWidth = 1.6 * scale; ctx.strokeStyle = rgba(P.acc, la(0.64, P.light)); ctx.beginPath(); ctx.arc(0, 0, er, 0, PI2); ctx.stroke();
    ctx.lineWidth = 0.85 * scale; ctx.strokeStyle = rgba(P.txt, la(0.24, P.light)); ctx.beginPath(); ctx.arc(0, 0, bhR * 1.07, 0, PI2); ctx.stroke();
    for (var k = 0; k < 7; k++) {
      var rx2 = bhR * (1.95 + k * 0.34), ry2 = bhR * (0.28 + k * 0.055);
      ctx.save(); ctx.scale(rx2, ry2); ctx.beginPath(); ctx.arc(0, 0, 1, 0, Math.PI); ctx.restore();
      ctx.lineWidth = Math.max(0.75, (1.45 - k * 0.12) * scale);
      ctx.strokeStyle = rgba(k < 4 ? P.acc : P.sec, la(0.50 - k * 0.052, P.light)); ctx.stroke();
    }
    var orx = bhR * 3.85, ory = bhR * 0.58, tw = 5.6 * scale, th = 2.4 * scale;
    ctx.fillStyle = rgba(P.acc, la(0.32, P.light));
    for (var deg = 10; deg < 170; deg += 8) {
      var rad = deg * Math.PI / 180;
      ctx.save(); ctx.translate(orx * Math.cos(rad), ory * Math.sin(rad));
      ctx.rotate(Math.atan2(ory * Math.cos(rad), -orx * Math.sin(rad)));
      ctx.fillRect(-tw * 0.5, -th * 0.5, tw, th); ctx.restore();
    }
    ctx.restore();
    drawBrackets(ctx, w, h, P.acc, P.light, lw1);
    var ds = [[0.14, 0.22, 10, 1], [0.85, 0.20, 9, 0], [0.16, 0.80, 8, 0], [0.84, 0.79, 10, 1]];
    for (var di = 0; di < ds.length; di++) drawDiamond(ctx, w * ds[di][0], h * ds[di][1], ds[di][2] * scale, rgba(ds[di][3] ? P.acc : P.sec, la(0.64, P.light)));
    var rnd = makeRng(101);
    for (var s = 0; s < 100; s++) {
      var sx = rnd() * w, sy = rnd() * h, rp = rnd(), ap = rnd(), cp = rnd();
      if (Math.sqrt((sx - cx) * (sx - cx) + (sy - cy) * (sy - cy)) < bhR * 1.15) continue;
      ctx.fillStyle = rgba(cp < 0.35 ? P.acc : (cp < 0.72 ? P.sec : P.txt), la(0.16 + ap * 0.38, P.light));
      ctx.beginPath(); ctx.arc(sx, sy, (0.65 + rp * 1.1) * scale, 0, PI2); ctx.fill();
    }
  }

  function paintMilkyWay(ctx, w, h, P) {
    var u = Math.min(w, h), scale = Math.max(0.45, u / 1080), lw1 = Math.max(0.85, 1.15 * scale);
    var cx = w * 0.5, cy = h * 0.5, PI2 = Math.PI * 2;
    ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h);
    for (var i = -4; i <= 4; i++) {
      var off = i * u * 0.042;
      ctx.lineWidth = (i === 0 ? 1.25 : 0.9) * scale;
      ctx.strokeStyle = rgba(i === 0 ? P.acc : P.sec, la(Math.max(0.08, 0.28 - Math.abs(i) * 0.04), P.light));
      ctx.beginPath(); ctx.moveTo(-w * 0.05, h * 0.88 + off);
      ctx.bezierCurveTo(w * 0.32, h * 0.68 + off * 0.85, w * 0.64, h * 0.34 + off * 0.85, w * 1.05, h * 0.12 + off);
      ctx.stroke();
    }
    var rnd = makeRng(777);
    for (var j = 0; j < 400; j++) {
      var t = rnd(), gx = t * w;
      var g1 = (rnd() + rnd() + rnd() - 1.5) * 0.75;
      var gy = h * (0.86 - 0.72 * t) + g1 * u * 0.24;
      var rp = rnd(), cp = rnd(), ap = rnd();
      if (gy < 0 || gy > h) continue;
      var inC = Math.abs(gx - cx) < w * 0.24 && Math.abs(gy - cy) < h * 0.20;
      ctx.fillStyle = rgba(cp < 0.38 ? P.acc : (cp < 0.80 ? P.sec : P.txt), la((0.18 + ap * 0.54) * (inC ? 0.38 : 1), P.light));
      ctx.beginPath(); ctx.arc(gx, gy, (0.6 + rp * rp * 1.8) * scale, 0, PI2); ctx.fill();
    }
    var consts = [[[0.11, 0.26], [0.18, 0.20], [0.26, 0.23], [0.21, 0.33], [0.14, 0.37]], [[0.74, 0.73], [0.81, 0.67], [0.89, 0.72], [0.83, 0.82], [0.76, 0.84]]];
    for (var c = 0; c < consts.length; c++) {
      var pts = consts[c];
      ctx.lineWidth = lw1 * 0.95; ctx.strokeStyle = rgba(P.sec, la(0.32, P.light));
      ctx.beginPath();
      for (var p = 0; p < pts.length - 1; p++) { ctx.moveTo(w * pts[p][0], h * pts[p][1]); ctx.lineTo(w * pts[p + 1][0], h * pts[p + 1][1]); }
      ctx.stroke();
      ctx.strokeStyle = rgba(P.sec, la(0.16, P.light)); ctx.beginPath(); ctx.moveTo(w * pts[1][0], h * pts[1][1]); ctx.lineTo(w * pts[3][0], h * pts[3][1]); ctx.stroke();
      for (var q = 0; q < pts.length; q++) {
        if (q === 1) drawDiamond(ctx, w * pts[q][0], h * pts[q][1], 9 * scale, rgba(P.acc, la(0.76, P.light)));
        else { ctx.fillStyle = rgba(q === 3 ? P.acc : P.sec, la(0.65, P.light)); ctx.beginPath(); ctx.arc(w * pts[q][0], h * pts[q][1], 2.3 * scale, 0, PI2); ctx.fill(); }
      }
    }
    var ds = [[0.16, 0.76, 11, 1], [0.31, 0.64, 8, 0], [0.69, 0.31, 10, 1], [0.84, 0.19, 12, 1], [0.78, 0.26, 7, 0]];
    for (var di = 0; di < ds.length; di++) drawDiamond(ctx, w * ds[di][0], h * ds[di][1], ds[di][2] * scale, rgba(ds[di][3] ? P.acc : P.sec, la(0.76, P.light)));
    drawBrackets(ctx, w, h, P.acc, P.light, lw1);
  }

  function paintRingedPlanet(ctx, w, h, P) {
    var u = Math.min(w, h), scale = Math.max(0.45, u / 1080), lw1 = Math.max(0.85, 1.15 * scale), PI2 = Math.PI * 2;
    ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h);
    var px = w * 0.76, py = h * 0.68, pr = u * 0.22;
    radialGlow(ctx, px, py, pr * 2.5, P.acc, P.light ? 0.043 : 0.063, w, h);
    var ringRadii = [1.42, 1.56, 1.72, 1.88, 2.12, 2.28, 2.42], tilt = -21 * Math.PI / 180;

    ctx.save(); ctx.translate(px, py); ctx.rotate(tilt);
    for (var i = 0; i < ringRadii.length; i++) {
      var rx = pr * ringRadii[i], ry = rx * 0.27, major = (i === 2 || i === 4);
      ctx.save(); ctx.scale(rx, ry); ctx.beginPath(); ctx.arc(0, 0, 1, Math.PI, PI2); ctx.restore();
      ctx.lineWidth = (major ? 1.35 : 0.9) * scale; ctx.strokeStyle = rgba(i < 4 ? P.acc : P.sec, la(major ? 0.36 : 0.22, P.light)); ctx.stroke();
    }
    ctx.restore();

    ctx.fillStyle = P.bgHex; ctx.beginPath(); ctx.arc(px, py, pr, 0, PI2); ctx.fill();
    ctx.save(); ctx.beginPath(); ctx.arc(px, py, pr, 0, PI2); ctx.clip();
    ctx.fillStyle = rgba(P.sec, la(0.10, P.light)); ctx.beginPath(); ctx.arc(px + pr * 0.34, py + pr * 0.24, pr * 1.02, 0, PI2); ctx.fill();
    var lats = [[-0.52, 0.14], [-0.22, 0.20], [0.06, 0.14], [0.34, 0.18]];
    ctx.lineWidth = 0.95 * scale;
    for (var li = 0; li < lats.length; li++) {
      ctx.strokeStyle = rgba(P.sec, la(lats[li][1], P.light));
      ctx.beginPath(); ctx.moveTo(px - pr, py + pr * lats[li][0]);
      ctx.bezierCurveTo(px - pr * 0.3, py + pr * (lats[li][0] + 0.14), px + pr * 0.3, py + pr * (lats[li][0] + 0.14), px + pr, py + pr * lats[li][0]);
      ctx.stroke();
    }
    ctx.restore();
    ctx.lineWidth = 1.35 * scale; ctx.strokeStyle = rgba(P.acc, la(0.46, P.light)); ctx.beginPath(); ctx.arc(px, py, pr, 0, PI2); ctx.stroke();
    ctx.lineWidth = 2.0 * scale; ctx.strokeStyle = rgba(P.acc, la(0.74, P.light)); ctx.beginPath(); ctx.arc(px, py, pr, 145 * Math.PI / 180, 285 * Math.PI / 180); ctx.stroke();

    ctx.save(); ctx.translate(px, py); ctx.rotate(tilt);
    for (var j = 0; j < ringRadii.length; j++) {
      var rx2 = pr * ringRadii[j], ry2 = rx2 * 0.27, mj = (j === 2 || j === 4);
      ctx.save(); ctx.scale(rx2, ry2); ctx.beginPath(); ctx.arc(0, 0, 1, 0, Math.PI); ctx.restore();
      ctx.lineWidth = (mj ? 1.5 : 0.95) * scale; ctx.strokeStyle = rgba(j < 4 ? P.acc : P.sec, la(mj ? 0.58 : 0.30, P.light)); ctx.stroke();
    }
    var rft = 2.0, tw = 6 * scale, th = 2.6 * scale;
    ctx.fillStyle = rgba(P.acc, la(0.40, P.light));
    for (var deg = 8; deg < 174; deg += 6) {
      var rad = deg * Math.PI / 180;
      ctx.save(); ctx.translate(pr * rft * Math.cos(rad), pr * rft * 0.27 * Math.sin(rad));
      ctx.rotate(Math.atan2(pr * rft * 0.27 * Math.cos(rad), -pr * rft * Math.sin(rad)));
      ctx.fillRect(-tw * 0.5, -th * 0.5, tw, th); ctx.restore();
    }
    ctx.restore();

    var mx = w * 0.16, my = h * 0.24, mr = u * 0.026;
    ctx.lineWidth = 0.9 * scale; ctx.strokeStyle = rgba(P.sec, la(0.22, P.light)); ctx.beginPath(); ctx.arc(mx, my, mr * 1.8, 0, PI2); ctx.stroke();
    ctx.lineWidth = 1.25 * scale; ctx.strokeStyle = rgba(P.acc, la(0.48, P.light)); ctx.beginPath(); ctx.arc(mx, my, mr, 0, PI2); ctx.stroke();
    drawBrackets(ctx, w, h, P.acc, P.light, lw1);
    var ds = [[0.27, 0.17, 10, 1], [0.12, 0.56, 8, 0], [0.85, 0.18, 11, 1], [0.64, 0.16, 7, 0], [0.22, 0.80, 9, 1]];
    for (var di = 0; di < ds.length; di++) drawDiamond(ctx, w * ds[di][0], h * ds[di][1], ds[di][2] * scale, rgba(ds[di][3] ? P.acc : P.sec, la(0.68, P.light)));
    var rnd = makeRng(303);
    for (var s = 0; s < 90; s++) {
      var sx = rnd() * w, sy = rnd() * h, rp = rnd(), ap = rnd(), cp = rnd();
      if (Math.sqrt((sx - px) * (sx - px) + (sy - py) * (sy - py)) < pr * 1.05) continue;
      ctx.fillStyle = rgba(cp < 0.34 ? P.acc : (cp < 0.68 ? P.sec : P.txt), la(0.16 + ap * 0.36, P.light));
      ctx.beginPath(); ctx.arc(sx, sy, (0.65 + rp * 1.05) * scale, 0, PI2); ctx.fill();
    }
  }

  function paintStarfield(ctx, w, h, P) {
    ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h);
    var glow = P.light ? blendRgb(P.bg, P.acc, 0.10) : blendRgb(P.bg, P.sec, 0.12);
    radialGlow(ctx, w * 0.5, h * 0.45, Math.max(w, h) * 0.6, glow, 0.75, w, h);
    radialGlow(ctx, w * 0.5, h * 1.1, Math.max(w, h) * 0.5, P.acc, P.light ? 0.12 : 0.16, w, h);
    var rnd = makeRng(7), star = P.light ? P.txt : [255, 255, 255], scale = Math.max(0.55, Math.min(w, h) / 1080);
    for (var i = 0; i < 180; i++) {
      var sx = rnd() * w, sy = rnd() * h, sr = (0.6 + rnd() * 1.2) * scale;
      ctx.fillStyle = rgba(star, (25 + Math.floor(rnd() * (P.light ? 60 : 150))) / 255);
      ctx.beginPath(); ctx.arc(sx, sy, sr, 0, Math.PI * 2); ctx.fill();
    }
  }

  // ---- Sci-Fi ---------------------------------------------------------------------------------------

  function paintWarpSpeed(ctx, w, h, P) {
    var u = Math.min(w, h), s = Math.max(0.45, u / 1080), cx = w * 0.5, cy = h * 0.5;
    ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h);
    var rnd = makeRng(1701);
    for (var i = 0; i < 110; i++) {
      var ang = rnd() * Math.PI * 2, r0 = u * (0.28 + rnd() * 0.38), len = u * (0.06 + rnd() * 0.24);
      var cp = rnd(), ap = rnd(), wp = rnd();
      var col = cp < 0.35 ? P.acc : (cp < 0.72 ? P.sec : P.txt), al = la(0.18 + ap * 0.34, P.light);
      var x0 = cx + Math.cos(ang) * r0, y0 = cy + Math.sin(ang) * r0;
      var x1 = cx + Math.cos(ang) * (r0 + len), y1 = cy + Math.sin(ang) * (r0 + len);
      var lg = ctx.createLinearGradient(x0, y0, x1, y1);
      lg.addColorStop(0, rgba(col, 0)); lg.addColorStop(0.35, rgba(col, al)); lg.addColorStop(1, rgba(col, al * 0.25));
      ctx.strokeStyle = lg; ctx.lineWidth = (0.9 + wp * 1.1) * s;
      ctx.beginPath(); ctx.moveTo(x0, y0); ctx.lineTo(x1, y1); ctx.stroke();
    }
    var pad = u * 0.055, cr = u * 0.065;
    ctx.lineCap = 'round'; ctx.lineJoin = 'round';
    ctx.lineWidth = 3 * s; ctx.strokeStyle = rgba(P.acc, la(0.40, P.light));
    ctx.beginPath(); ctx.moveTo(pad, h * 0.30); ctx.lineTo(pad, pad + cr); ctx.quadraticCurveTo(pad, pad, pad + cr, pad); ctx.lineTo(w * 0.26, pad); ctx.stroke();
    ctx.lineWidth = 4.5 * s; ctx.strokeStyle = rgba(P.sec, la(0.42, P.light)); ctx.beginPath(); ctx.moveTo(w * 0.28, pad); ctx.lineTo(w * 0.33, pad); ctx.stroke();
    ctx.strokeStyle = rgba(P.acc, la(0.32, P.light)); ctx.beginPath(); ctx.moveTo(w * 0.35, pad); ctx.lineTo(w * 0.38, pad); ctx.stroke();

    ctx.lineWidth = 3 * s; ctx.strokeStyle = rgba(P.sec, la(0.38, P.light));
    ctx.beginPath(); ctx.moveTo(w - pad, h * 0.70); ctx.lineTo(w - pad, h - pad - cr); ctx.quadraticCurveTo(w - pad, h - pad, w - pad - cr, h - pad); ctx.lineTo(w * 0.74, h - pad); ctx.stroke();
    ctx.lineWidth = 4.5 * s; ctx.strokeStyle = rgba(P.acc, la(0.42, P.light)); ctx.beginPath(); ctx.moveTo(w * 0.72, h - pad); ctx.lineTo(w * 0.66, h - pad); ctx.stroke();

    var dx = w * 0.14, dy = h * 0.80, ds = u * 0.065;
    ctx.lineWidth = 1.45 * s; ctx.strokeStyle = rgba(P.acc, la(0.42, P.light));
    ctx.beginPath(); ctx.moveTo(dx, dy - ds);
    ctx.bezierCurveTo(dx + ds * 0.35, dy - ds * 0.1, dx + ds * 0.55, dy + ds * 0.45, dx + ds * 0.62, dy + ds * 0.85);
    ctx.bezierCurveTo(dx + ds * 0.18, dy + ds * 0.42, dx - ds * 0.08, dy + ds * 0.36, dx - ds * 0.58, dy + ds * 0.85);
    ctx.bezierCurveTo(dx - ds * 0.48, dy + ds * 0.25, dx - ds * 0.25, dy - ds * 0.35, dx, dy - ds); ctx.stroke();
    drawDiamond(ctx, dx + ds * 0.04, dy + ds * 0.02, 8 * s, rgba(P.acc, la(0.65, P.light)));
    ctx.lineCap = 'butt';
  }

  function paintHyperspace(ctx, w, h, P) {
    var u = Math.min(w, h), s = Math.max(0.45, u / 1080), cx = w * 0.5, cy = h * 0.48, PI2 = Math.PI * 2;
    ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h);
    var rnd = makeRng(1977);
    for (var i = 0; i < 180; i++) {
      var ang = rnd() * PI2, r0 = u * (0.24 + rnd() * 0.45), r1 = r0 + u * (0.09 + rnd() * 0.34);
      var cp = rnd(), ap = rnd(), wp = rnd();
      var col = cp < 0.62 ? P.sec : (cp < 0.84 ? P.txt : P.acc), al = la(0.16 + ap * 0.38, P.light);
      var x0 = cx + Math.cos(ang) * r0, y0 = cy + Math.sin(ang) * r0;
      var x1 = cx + Math.cos(ang) * r1, y1 = cy + Math.sin(ang) * r1;
      var lg = ctx.createLinearGradient(x0, y0, x1, y1);
      lg.addColorStop(0, rgba(col, 0)); lg.addColorStop(0.85, rgba(col, al)); lg.addColorStop(1, rgba(col, 0));
      ctx.strokeStyle = lg; ctx.lineWidth = (0.8 + wp * 1.5) * s;
      ctx.beginPath(); ctx.moveTo(x0, y0); ctx.lineTo(x1, y1); ctx.stroke();
    }
    var sx = w * 0.84, sy = h * 0.22, sr = u * 0.088;
    ctx.fillStyle = P.bgHex; ctx.beginPath(); ctx.arc(sx, sy, sr, 0, PI2); ctx.fill();
    ctx.lineWidth = 1.25 * s; ctx.strokeStyle = rgba(P.sec, la(0.38, P.light)); ctx.beginPath(); ctx.arc(sx, sy, sr, 0, PI2); ctx.stroke();
    ctx.lineWidth = s; ctx.strokeStyle = rgba(P.acc, la(0.40, P.light));
    ctx.beginPath(); ctx.moveTo(sx - sr, sy - 2 * s); ctx.lineTo(sx + sr, sy - 2 * s); ctx.moveTo(sx - sr, sy + 2 * s); ctx.lineTo(sx + sr, sy + 2 * s); ctx.stroke();
    var dx = sx - sr * 0.32, dy = sy - sr * 0.34, dr = sr * 0.27;
    ctx.beginPath(); ctx.arc(dx, dy, dr, 0, PI2); ctx.stroke();
    ctx.strokeStyle = rgba(P.acc, la(0.48, P.light)); ctx.beginPath(); ctx.arc(dx, dy, dr * 0.32, 0, PI2); ctx.stroke();
    ctx.lineWidth = 1.3 * s; ctx.strokeStyle = rgba(P.acc, la(0.48, P.light)); ctx.beginPath(); ctx.arc(w * 0.13, h * 0.80, u * 0.036, 0, PI2); ctx.stroke();
    ctx.strokeStyle = rgba(P.sec, la(0.36, P.light)); ctx.beginPath(); ctx.arc(w * 0.195, h * 0.84, u * 0.024, 0, PI2); ctx.stroke();
    ctx.lineWidth = s; ctx.strokeStyle = rgba(P.acc, la(0.24, P.light)); ctx.beginPath(); ctx.moveTo(w * 0.06, h * 0.875); ctx.lineTo(w * 0.28, h * 0.875); ctx.stroke();
  }

  function paintMonolith(ctx, w, h, P) {
    var u = Math.min(w, h), s = Math.max(0.45, u / 1080), cx = w * 0.5, cy = h * 0.5, PI2 = Math.PI * 2;
    ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h);
    var R = w * 1.9;
    ctx.lineWidth = 1.6 * s; ctx.strokeStyle = rgba(P.sec, la(0.40, P.light));
    ctx.beginPath(); ctx.arc(cx, h * 0.86 + R, R, -115 * Math.PI / 180, -65 * Math.PI / 180); ctx.stroke();
    ctx.lineWidth = 1.25 * s; ctx.strokeStyle = rgba(P.acc, la(0.48, P.light)); ctx.beginPath(); ctx.arc(cx, h * 0.12, u * 0.048, 0, PI2); ctx.stroke();
    ctx.lineWidth = 0.85 * s; ctx.strokeStyle = rgba(P.txt, la(0.16, P.light));
    ctx.beginPath(); ctx.moveTo(cx, h * 0.02); ctx.lineTo(cx, h * 0.22); ctx.moveTo(cx, h * 0.78); ctx.lineTo(cx, h * 0.96); ctx.stroke();
    var mw = u * 0.075, mh = u * 0.34, mx = w * 0.14 - mw * 0.5, my = cy - mh * 0.5;
    ctx.fillStyle = rgba(P.txt, la(0.05, P.light)); ctx.fillRect(mx, my, mw, mh);
    ctx.lineWidth = 1.4 * s; ctx.strokeStyle = rgba(P.acc, la(0.50, P.light)); ctx.strokeRect(mx, my, mw, mh);
    ctx.lineWidth = 0.85 * s; ctx.strokeStyle = rgba(P.acc, la(0.24, P.light)); ctx.beginPath(); ctx.moveTo(mx, my + mh * 0.25); ctx.lineTo(mx + mw, my + mh * 0.25); ctx.stroke();
    var hx = w * 0.85, hr = u * 0.078, rings = [[1.0, 1.4, P.txt, 0.30], [0.82, 1.1, P.sec, 0.28], [0.58, 1.3, P.acc, 0.48], [0.30, 1.2, P.acc, 0.64]];
    for (var ri = 0; ri < rings.length; ri++) {
      ctx.lineWidth = rings[ri][1] * s; ctx.strokeStyle = rgba(rings[ri][2], la(rings[ri][3], P.light));
      ctx.beginPath(); ctx.arc(hx, cy, hr * rings[ri][0], 0, PI2); ctx.stroke();
    }
    ctx.fillStyle = rgba(P.acc, la(0.82, P.light)); ctx.beginPath(); ctx.arc(hx, cy, hr * 0.11, 0, PI2); ctx.fill();
    var rnd = makeRng(2001);
    for (var i = 0; i < 95; i++) {
      var sx = rnd() * w, sy = rnd() * h * 0.84, rp = rnd(), cp = rnd(), ap = rnd();
      if (Math.abs(sx - cx) < w * 0.24 && Math.abs(sy - cy) < h * 0.22) continue;
      ctx.fillStyle = rgba(cp < 0.35 ? P.acc : P.txt, la(0.16 + ap * 0.36, P.light));
      ctx.beginPath(); ctx.arc(sx, sy, (0.7 + rp * 1.1) * s, 0, PI2); ctx.fill();
    }
  }

  function paintDeepRadar(ctx, w, h, P) {
    var u = Math.min(w, h), s = Math.max(0.45, u / 1080), rx = w * 0.5, ry = h * 0.96, PI2 = Math.PI * 2;
    ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h);
    ctx.lineWidth = 0.7 * s; ctx.strokeStyle = rgba(P.txt, la(0.035, P.light));
    var step = Math.max(8, u * 0.014);
    ctx.beginPath(); for (var y = 0; y < h; y += step) { ctx.moveTo(0, y); ctx.lineTo(w, y); } ctx.stroke();
    for (var i = 1; i <= 6; i++) {
      ctx.lineWidth = (i % 2 === 0 ? 1.3 : 0.9) * s; ctx.strokeStyle = rgba(i === 4 ? P.acc : P.sec, la(i === 4 ? 0.30 : 0.16, P.light));
      ctx.beginPath(); ctx.arc(rx, ry, u * 0.20 * i, -165 * Math.PI / 180, -15 * Math.PI / 180); ctx.stroke();
    }
    var degs = [-150, -130, -110, -70, -50, -30];
    ctx.lineWidth = 0.85 * s; ctx.strokeStyle = rgba(P.sec, la(0.16, P.light));
    for (var di = 0; di < degs.length; di++) {
      var rad = degs[di] * Math.PI / 180;
      ctx.beginPath(); ctx.moveTo(rx + Math.cos(rad) * u * 0.18, ry + Math.sin(rad) * u * 0.18);
      ctx.lineTo(rx + Math.cos(rad) * u * 1.15, ry + Math.sin(rad) * u * 1.15); ctx.stroke();
    }
    var blips = [[w * 0.22, h * 0.28], [w * 0.78, h * 0.34]];
    for (var bi = 0; bi < blips.length; bi++) {
      ctx.fillStyle = rgba(P.acc, la(0.80, P.light)); ctx.beginPath(); ctx.arc(blips[bi][0], blips[bi][1], 4 * s, 0, PI2); ctx.fill();
      ctx.lineWidth = 1.1 * s;
      ctx.strokeStyle = rgba(P.acc, la(0.46, P.light)); ctx.beginPath(); ctx.arc(blips[bi][0], blips[bi][1], 14 * s, 0, PI2); ctx.stroke();
      ctx.strokeStyle = rgba(P.acc, la(0.24, P.light)); ctx.beginPath(); ctx.arc(blips[bi][0], blips[bi][1], 26 * s, 0, PI2); ctx.stroke();
    }
    var pad = u * 0.055;
    ctx.lineWidth = 1.1 * s; ctx.strokeStyle = rgba(P.acc, la(0.32, P.light));
    for (var ti = 0; ti < 10; ti++) {
      var tx = pad + ti * 14 * s, tl = (ti % 5 === 0 ? 12 : 6) * s;
      ctx.beginPath(); ctx.moveTo(tx, pad); ctx.lineTo(tx, pad + tl); ctx.moveTo(w - tx, h - pad); ctx.lineTo(w - tx, h - pad - tl); ctx.stroke();
    }
  }

  function paintDesertPlanet(ctx, w, h, P) {
    var u = Math.min(w, h), s = Math.max(0.45, u / 1080), PI2 = Math.PI * 2;
    ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h);
    var sx = w * 0.78, sy = h * 0.24, sr = u * 0.105, rings = [[1.0, 1.5, 0.54], [1.35, 1.0, 0.26], [1.75, 0.85, 0.14]];
    for (var i = 0; i < rings.length; i++) {
      ctx.lineWidth = rings[i][1] * s; ctx.strokeStyle = rgba(P.acc, la(rings[i][2], P.light));
      ctx.beginPath(); ctx.arc(sx, sy, sr * rings[i][0], 0, PI2); ctx.stroke();
    }
    ctx.lineWidth = 1.2 * s;
    ctx.strokeStyle = rgba(P.sec, la(0.38, P.light)); ctx.beginPath(); ctx.arc(w * 0.18, h * 0.22, u * 0.032, 0, PI2); ctx.stroke();
    ctx.strokeStyle = rgba(P.acc, la(0.44, P.light)); ctx.beginPath(); ctx.arc(w * 0.24, h * 0.18, u * 0.015, 0, PI2); ctx.stroke();
    var dunes = [[0.75, 0.67, 0.78, 0.71, 0.24, P.sec], [0.82, 0.74, 0.85, 0.79, 0.38, P.acc], [0.89, 0.84, 0.92, 0.86, 0.54, P.acc]];
    for (var di = 0; di < dunes.length; di++) {
      var d = dunes[di];
      ctx.beginPath(); ctx.moveTo(0, h * d[0]); ctx.bezierCurveTo(w * 0.30, h * d[1], w * 0.68, h * d[2], w, h * d[3]);
      ctx.lineTo(w, h); ctx.lineTo(0, h); ctx.closePath();
      ctx.fillStyle = rgba(d[5], la(d[4] * 0.12, P.light)); ctx.fill();
      ctx.beginPath(); ctx.moveTo(0, h * d[0]); ctx.bezierCurveTo(w * 0.30, h * d[1], w * 0.68, h * d[2], w, h * d[3]);
      ctx.lineWidth = 1.45 * s; ctx.strokeStyle = rgba(d[5], la(d[4], P.light)); ctx.stroke();
    }
    var rnd = makeRng(1965);
    for (var k = 0; k < 110; k++) {
      var px = rnd() * w, py = h * (0.15 + rnd() * 0.75), rp = rnd(), cp = rnd(), ap = rnd();
      if (Math.abs(px - w * 0.5) < w * 0.23 && Math.abs(py - h * 0.48) < h * 0.20) continue;
      ctx.fillStyle = rgba(cp < 0.7 ? P.acc : P.sec, la(0.18 + ap * 0.38, P.light));
      ctx.beginPath(); ctx.arc(px, py, (0.7 + rp * 1.2) * s, 0, PI2); ctx.fill();
    }
  }

  function paintCyberNoir(ctx, w, h, P) {
    var u = Math.min(w, h), s = Math.max(0.45, u / 1080), cx = w * 0.5, hy = h * 0.78;
    ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h);
    ctx.lineWidth = 0.95 * s; ctx.strokeStyle = rgba(P.sec, la(0.22, P.light));
    ctx.beginPath();
    for (var k = -9; k <= 9; k++) { ctx.moveTo(cx + k * w * 0.045, hy); ctx.lineTo(cx + k * w * 0.16, h); }
    ctx.stroke();
    for (var j = 1; j <= 5; j++) {
      var gy = hy + Math.pow(j / 5, 1.7) * (h - hy);
      ctx.strokeStyle = rgba(j === 1 ? P.acc : P.sec, la(j === 1 ? 0.38 : 0.20, P.light));
      ctx.beginPath(); ctx.moveTo(0, gy); ctx.lineTo(w, gy); ctx.stroke();
    }
    ctx.lineWidth = 1.2 * s; ctx.strokeStyle = rgba(P.acc, la(0.32, P.light));
    var towers = [[0.03, 0.05, 0.26], [0.09, 0.04, 0.19], [0.14, 0.06, 0.31], [0.21, 0.035, 0.14], [0.76, 0.04, 0.16], [0.81, 0.055, 0.29], [0.88, 0.045, 0.21], [0.93, 0.05, 0.25]];
    for (var ti = 0; ti < towers.length; ti++) ctx.strokeRect(w * towers[ti][0], hy - h * towers[ti][2], w * towers[ti][1], h * towers[ti][2]);
    var rnd = makeRng(2049);
    ctx.lineWidth = 0.95 * s;
    for (var r = 0; r < 90; r++) {
      var rx = rnd() * w, ry = rnd() * hy * 0.92, lp = rnd(), cp = rnd(), ap = rnd();
      if (Math.abs(rx - cx) < w * 0.25 && Math.abs(ry - h * 0.45) < h * 0.22) continue;
      var rl = u * (0.03 + lp * 0.07);
      ctx.strokeStyle = rgba(cp < 0.42 ? P.acc : P.sec, la(0.18 + ap * 0.28, P.light));
      ctx.beginPath(); ctx.moveTo(rx, ry); ctx.lineTo(rx - rl * 0.25, ry + rl); ctx.stroke();
    }
  }

  function paintDigitalRain(ctx, w, h, P) {
    var u = Math.min(w, h), s = Math.max(0.45, u / 1080), cx = w * 0.5, PI2 = Math.PI * 2;
    ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h);
    var rnd = makeRng(1999), cols = 42, stepX = w / cols, segH = u * 0.022, gw = 4.2 * s;
    ctx.lineWidth = 1.3 * s;
    for (var c = 0; c < cols; c++) {
      var x = (c + 0.5) * stepX, cd = Math.abs(x - cx) / (w * 0.5), fade = 0.22 + 0.78 * Math.pow(cd, 1.2);
      var yHead = (0.18 + rnd() * 0.76) * h, nSegs = 6 + Math.floor(rnd() * 11), baseCol = rnd() < 0.70 ? P.acc : P.sec;
      ctx.fillStyle = rgba(P.txt, la(0.58 * fade, P.light)); ctx.beginPath(); ctx.arc(x, yHead, 2.2 * s, 0, PI2); ctx.fill();
      for (var k = 1; k < nSegs; k++) {
        var yk = yHead - k * segH; if (yk < 0) break;
        ctx.strokeStyle = rgba(baseCol, la((1 - k / nSegs) * 0.44 * fade, P.light));
        var kind = (c * 13 + k * 7) & 3;
        if (kind === 0) { ctx.beginPath(); ctx.moveTo(x - gw, yk); ctx.lineTo(x + gw, yk); ctx.stroke(); }
        else if (kind === 1) ctx.strokeRect(x - gw * 0.65, yk - gw * 0.65, gw * 1.3, gw * 1.3);
        else if (kind === 2) { ctx.beginPath(); ctx.moveTo(x, yk - gw); ctx.lineTo(x, yk + gw); ctx.stroke(); }
        else { ctx.beginPath(); ctx.moveTo(x - gw * 0.7, yk - gw * 0.5); ctx.lineTo(x + gw * 0.7, yk - gw * 0.5); ctx.lineTo(x - gw * 0.7, yk + gw * 0.5); ctx.stroke(); }
      }
    }
  }

  // ---- Comic ----------------------------------------------------------------------------------------

  function paintComicHalftone(ctx, w, h, P) {
    var u = Math.min(w, h), s = Math.max(0.45, u / 1080), cx = w * 0.5, cy = h * 0.5, PI2 = Math.PI * 2;
    ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h);
    var dotStep = Math.max(12, u * 0.022), maxR = u * 0.46;
    var origins = [[0, 0, P.acc], [w, h, P.sec]];
    for (var oi = 0; oi < origins.length; oi++) {
      var o = origins[oi];
      for (var y = 0; y <= h; y += dotStep) {
        for (var x = 0; x <= w; x += dotStep) {
          var d = Math.sqrt((x - o[0]) * (x - o[0]) + (y - o[1]) * (y - o[1]));
          if (d < maxR) {
            var t = 1 - d / maxR;
            ctx.fillStyle = rgba(o[2], la(0.08 + 0.26 * t, P.light));
            ctx.beginPath(); ctx.arc(x, y, (0.8 + t * 3.4) * s, 0, PI2); ctx.fill();
          }
        }
      }
    }
    var m = u * 0.045;
    ctx.lineWidth = 1.6 * s; ctx.strokeStyle = rgba(P.txt, la(0.24, P.light)); ctx.strokeRect(m, m, w - m * 2, h - m * 2);
    ctx.lineWidth = 1.3 * s; ctx.strokeStyle = rgba(P.acc, la(0.32, P.light));
    ctx.beginPath(); ctx.moveTo(w * 0.22, m); ctx.lineTo(w * 0.14, h - m); ctx.moveTo(w * 0.86, m); ctx.lineTo(w * 0.78, h - m); ctx.stroke();
    var rnd = makeRng(1962);
    for (var i = 0; i < 72; i++) {
      var ang = rnd() * PI2, r0 = Math.max(w, h) * (0.36 + rnd() * 0.14), r1 = Math.max(w, h) * 0.72;
      ctx.lineWidth = (0.8 + rnd() * 1.1) * s; ctx.strokeStyle = rgba(rnd() < 0.45 ? P.acc : P.sec, la(0.18, P.light));
      ctx.beginPath(); ctx.moveTo(cx + Math.cos(ang) * r0, cy + Math.sin(ang) * r0); ctx.lineTo(cx + Math.cos(ang) * r1, cy + Math.sin(ang) * r1); ctx.stroke();
    }
  }

  function paintNightSignal(ctx, w, h, P) {
    var u = Math.min(w, h), s = Math.max(0.45, u / 1080), PI2 = Math.PI * 2;
    ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h);
    var ox = w * 0.16, oy = h * 0.82, tx = w * 0.78, ty = h * 0.22;
    var lg = ctx.createLinearGradient(ox, oy, tx, ty);
    lg.addColorStop(0, rgba(P.acc, la(0.18, P.light))); lg.addColorStop(0.85, rgba(P.acc, la(0.08, P.light))); lg.addColorStop(1, rgba(P.acc, 0));
    ctx.fillStyle = lg; ctx.beginPath();
    ctx.moveTo(ox - u * 0.015, oy); ctx.lineTo(tx - u * 0.07, ty - u * 0.07);
    ctx.lineTo(tx + u * 0.07, ty + u * 0.07); ctx.lineTo(ox + u * 0.015, oy); ctx.closePath(); ctx.fill();
    ctx.lineWidth = 1.15 * s; ctx.strokeStyle = rgba(P.acc, la(0.36, P.light));
    ctx.beginPath(); ctx.moveTo(ox - u * 0.015, oy); ctx.lineTo(tx - u * 0.055, ty - u * 0.055);
    ctx.moveTo(ox + u * 0.015, oy); ctx.lineTo(tx + u * 0.055, ty + u * 0.055); ctx.stroke();
    ctx.save(); ctx.translate(tx, ty); ctx.rotate(-42 * Math.PI / 180);
    ctx.save(); ctx.scale(u * 0.095, u * 0.068); ctx.beginPath(); ctx.arc(0, 0, 1, 0, PI2); ctx.restore();
    ctx.lineWidth = 1.45 * s; ctx.strokeStyle = rgba(P.acc, la(0.58, P.light)); ctx.stroke();
    ctx.save(); ctx.scale(u * 0.076, u * 0.052); ctx.beginPath(); ctx.arc(0, 0, 1, 0, PI2); ctx.restore();
    ctx.lineWidth = 0.9 * s; ctx.strokeStyle = rgba(P.sec, la(0.32, P.light)); ctx.stroke(); ctx.restore();
    drawDiamond(ctx, tx, ty, 14 * s, rgba(P.acc, la(0.68, P.light)));

    var sky = [[0.0, 0.86], [0.06, 0.86], [0.06, 0.74], [0.09, 0.74], [0.09, 0.68], [0.11, 0.68], [0.11, 0.74], [0.14, 0.74], [0.14, 0.82], [0.20, 0.82], [0.20, 0.90], [0.34, 0.90], [0.34, 0.87], [0.42, 0.87], [0.42, 0.92], [0.58, 0.92], [0.58, 0.87], [0.66, 0.87], [0.66, 0.90], [0.78, 0.90], [0.78, 0.78], [0.83, 0.78], [0.83, 0.66], [0.86, 0.62], [0.89, 0.66], [0.89, 0.78], [0.94, 0.78], [0.94, 0.85], [1.0, 0.85]];
    ctx.beginPath(); ctx.moveTo(0, h);
    for (var i = 0; i < sky.length; i++) ctx.lineTo(w * sky[i][0], h * sky[i][1]);
    ctx.lineTo(w, h); ctx.closePath(); ctx.fillStyle = rgba(P.sec, la(0.08, P.light)); ctx.fill();
    ctx.beginPath();
    for (var j = 0; j < sky.length; j++) { if (j === 0) ctx.moveTo(w * sky[j][0], h * sky[j][1]); else ctx.lineTo(w * sky[j][0], h * sky[j][1]); }
    ctx.lineWidth = 1.3 * s; ctx.strokeStyle = rgba(P.sec, la(0.40, P.light)); ctx.stroke();
  }

  function paintCosmicWeb(ctx, w, h, P) {
    var u = Math.min(w, h), s = Math.max(0.45, u / 1080), maxR = u * 0.66, spokes = 8;
    ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h);
    var webs = [[0, 0, 0, 95, P.acc, P.sec], [w, h, 180, 275, P.sec, P.acc]];
    for (var wi = 0; wi < webs.length; wi++) {
      var wb = webs[wi], angles = [];
      for (var i = 0; i < spokes; i++) angles.push((wb[2] + (wb[3] - wb[2]) * i / (spokes - 1)) * Math.PI / 180);
      ctx.lineWidth = 1.1 * s; ctx.strokeStyle = rgba(wb[4], la(0.30, P.light));
      ctx.beginPath();
      for (var j = 0; j < spokes; j++) { ctx.moveTo(wb[0], wb[1]); ctx.lineTo(wb[0] + Math.cos(angles[j]) * maxR, wb[1] + Math.sin(angles[j]) * maxR); }
      ctx.stroke();
      for (var ring = 1; ring <= 6; ring++) {
        var rr = maxR * Math.pow(ring / 6, 1.12);
        ctx.lineWidth = (1.15 - ring * 0.06) * s; ctx.strokeStyle = rgba(ring % 2 === 1 ? wb[4] : wb[5], la(0.36 - ring * 0.036, P.light));
        for (var k = 0; k < spokes - 1; k++) {
          var a0 = angles[k], a1 = angles[k + 1], am = 0.5 * (a0 + a1);
          ctx.beginPath(); ctx.moveTo(wb[0] + Math.cos(a0) * rr, wb[1] + Math.sin(a0) * rr);
          ctx.quadraticCurveTo(wb[0] + Math.cos(am) * rr * 0.88, wb[1] + Math.sin(am) * rr * 0.88, wb[0] + Math.cos(a1) * rr, wb[1] + Math.sin(a1) * rr);
          ctx.stroke();
        }
      }
    }
    var ds = [[0.82, 0.20, 11, 1], [0.74, 0.14, 7, 0], [0.18, 0.80, 10, 1], [0.26, 0.86, 7, 0]];
    for (var di = 0; di < ds.length; di++) drawDiamond(ctx, w * ds[di][0], h * ds[di][1], ds[di][2] * s, rgba(ds[di][3] ? P.acc : P.sec, la(0.70, P.light)));
  }

  function paintMultiverse(ctx, w, h, P) {
    var u = Math.min(w, h), s = Math.max(0.45, u / 1080), cx = w * 0.5, cy = h * 0.5, PI2 = Math.PI * 2;
    ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h);
    var r0 = u * 0.44, r1 = u * 0.50, r2 = u * 0.58;
    ctx.lineWidth = 1.4 * s; ctx.strokeStyle = rgba(P.acc, la(0.42, P.light)); ctx.beginPath(); ctx.arc(cx, cy, r0, 0, PI2); ctx.stroke();
    ctx.lineWidth = 1.15 * s; ctx.strokeStyle = rgba(P.acc, la(0.28, P.light)); ctx.beginPath(); ctx.arc(cx, cy, r1, 0, PI2); ctx.stroke();
    ctx.lineWidth = 0.9 * s; ctx.strokeStyle = rgba(P.sec, la(0.20, P.light)); ctx.beginPath(); ctx.arc(cx, cy, r2, 0, PI2); ctx.stroke();
    var sqs = [[0, P.acc, 0.24], [45, P.sec, 0.22]];
    for (var si = 0; si < sqs.length; si++) {
      ctx.save(); ctx.translate(cx, cy); ctx.rotate(sqs[si][0] * Math.PI / 180);
      ctx.lineWidth = s; ctx.strokeStyle = rgba(sqs[si][1], la(sqs[si][2], P.light));
      ctx.strokeRect(-r1, -r1, r1 * 2, r1 * 2); ctx.restore();
    }
    var rnd = makeRng(2016);
    for (var k = 0; k < 36; k++) {
      var ang = (k * 10 + (rnd() * 4 - 2)) * Math.PI / 180;
      var sx = cx + Math.cos(ang) * r0, sy = cy + Math.sin(ang) * r0, sl = u * (0.025 + rnd() * 0.055);
      ctx.lineWidth = (1.2 + rnd() * 0.8) * s; ctx.strokeStyle = rgba(k % 3 !== 0 ? P.acc : P.sec, la(0.30 + rnd() * 0.32, P.light));
      ctx.beginPath(); ctx.moveTo(sx, sy); ctx.lineTo(sx - Math.sin(ang) * sl, sy + Math.cos(ang) * sl); ctx.stroke();
    }
    var shards = [[[0.06, 0.14], [0.14, 0.11], [0.11, 0.22]], [[0.86, 0.12], [0.94, 0.19], [0.88, 0.25]], [[0.07, 0.82], [0.15, 0.78], [0.12, 0.90]], [[0.85, 0.80], [0.94, 0.76], [0.91, 0.89]]];
    ctx.lineWidth = 1.15 * s;
    for (var ti = 0; ti < shards.length; ti++) {
      var tr = shards[ti];
      ctx.strokeStyle = rgba(ti % 2 === 0 ? P.sec : P.acc, la(0.30, P.light));
      ctx.beginPath(); ctx.moveTo(w * tr[0][0], h * tr[0][1]); ctx.lineTo(w * tr[1][0], h * tr[1][1]); ctx.lineTo(w * tr[2][0], h * tr[2][1]); ctx.closePath(); ctx.stroke();
    }
  }

  function paint(canvas, id, themeId) {
    if (!canvas || !canvas.getContext) return;
    var w = canvas.width, h = canvas.height;
    if (w <= 0 || h <= 0) return;
    var ctx = canvas.getContext('2d');
    var t = getTheme(themeId || (CS.store ? CS.store.settings().theme : 'cosmic-gold'));
    var P = {
      bgHex: t.bg,
      bg: parseHex(t.bg),
      acc: parseHex(t.acc),
      sec: parseHex(t.sec),
      txt: parseHex(t.txt),
      light: isLightHex(t.bg)
    };
    ctx.save();
    switch (resolveId(id)) {
      case 'black_hole': paintBlackHole(ctx, w, h, P); break;
      case 'milky_way': paintMilkyWay(ctx, w, h, P); break;
      case 'ringed_planet': paintRingedPlanet(ctx, w, h, P); break;
      case 'classic': paintStarfield(ctx, w, h, P); break;
      case 'solid': ctx.fillStyle = P.bgHex; ctx.fillRect(0, 0, w, h); break;
      case 'warp_speed': paintWarpSpeed(ctx, w, h, P); break;
      case 'hyperspace': paintHyperspace(ctx, w, h, P); break;
      case 'monolith': paintMonolith(ctx, w, h, P); break;
      case 'deep_radar': paintDeepRadar(ctx, w, h, P); break;
      case 'desert_planet': paintDesertPlanet(ctx, w, h, P); break;
      case 'cyber_noir': paintCyberNoir(ctx, w, h, P); break;
      case 'digital_rain': paintDigitalRain(ctx, w, h, P); break;
      case 'comic_halftone': paintComicHalftone(ctx, w, h, P); break;
      case 'night_signal': paintNightSignal(ctx, w, h, P); break;
      case 'cosmic_web': paintCosmicWeb(ctx, w, h, P); break;
      case 'multiverse_portal': paintMultiverse(ctx, w, h, P); break;
      default: paintAstrolabe(ctx, w, h, P); break;
    }
    ctx.restore();
  }

  CS.backdrops = {
    DEFAULT_ID: DEFAULT_ID,
    CATEGORIES: CATEGORIES,
    OPTIONS: OPTIONS,
    THEMES: THEMES,
    getTheme: getTheme,
    applyTheme: applyTheme,
    resolveId: resolveId,
    paint: paint
  };
})();
