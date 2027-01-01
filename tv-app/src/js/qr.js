/*
 * CosmiStream TV - a small QR code encoder (ISO/IEC 18004: byte mode, error correction L), the same as the Android
 * app's QrCode.kt.
 * GPL-3.0-or-later.
 */
(function () {
  var ECC = [-1, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28,
    28, 28, 30, 30, 26, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30];
  var BLOCKS = [-1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8,
    8, 9, 9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 18, 19, 19, 20, 21, 22, 24, 25];

  function rawModules(v) {
    var r = (16 * v + 128) * v + 64;
    if (v >= 2) {
      var n = Math.floor(v / 7) + 2;
      r -= (25 * n - 10) * n - 55;
      if (v >= 7) r -= 36;
    }
    return r;
  }
  function dataLength(v) { return Math.floor(rawModules(v) / 8) - ECC[v] * BLOCKS[v]; }

  function mul(x, y) {
    var z = 0;
    for (var i = 7; i >= 0; i--) {
      z = (z << 1) ^ ((z >>> 7) * 0x11D);
      z ^= ((y >>> i) & 1) * x;
    }
    return z & 255;
  }
  function divisor(degree) {
    var r = [], root = 1, i, j;
    for (i = 0; i < degree; i++) r.push(0);
    r[degree - 1] = 1;
    for (i = 0; i < degree; i++) {
      for (j = 0; j < degree; j++) {
        r[j] = mul(r[j], root);
        if (j + 1 < degree) r[j] ^= r[j + 1];
      }
      root = mul(root, 2);
    }
    return r;
  }
  function remainder(data, div) {
    var r = div.map(function () { return 0; });
    data.forEach(function (b) {
      var f = b ^ r.shift();
      r.push(0);
      for (var i = 0; i < r.length; i++) r[i] ^= mul(div[i], f);
    });
    return r;
  }

  function codewords(bytes, v) {
    var bits = [], cap = dataLength(v) * 8, i;
    function put(value, n) { for (var b = n - 1; b >= 0; b--) bits.push((value >>> b) & 1); }
    put(4, 4);
    put(bytes.length, v <= 9 ? 8 : 16);
    bytes.forEach(function (b) { put(b, 8); });
    put(0, Math.min(4, cap - bits.length));
    put(0, (8 - bits.length % 8) % 8);
    for (var pad = 0xEC; bits.length < cap; pad ^= 0xEC ^ 0x11) put(pad, 8);
    var data = [];
    for (i = 0; i < bits.length; i += 8) data.push(parseInt(bits.slice(i, i + 8).join(''), 2));

    var count = BLOCKS[v], eccLen = ECC[v], raw = Math.floor(rawModules(v) / 8);
    var shortCount = count - raw % count, shortData = Math.floor(raw / count) - eccLen;
    var div = divisor(eccLen), blocks = [], at = 0, out = [], j;
    for (i = 0; i < count; i++) {
      var d = data.slice(at, at += shortData + (i < shortCount ? 0 : 1));
      blocks.push({ data: d, ecc: remainder(d, div) });
    }
    for (j = 0; j <= shortData; j++) blocks.forEach(function (b) { if (j < b.data.length) out.push(b.data[j]); });
    for (j = 0; j < eccLen; j++) blocks.forEach(function (b) { out.push(b.ecc[j]); });
    return out;
  }

  function alignment(v) {
    if (v === 1) return [];
    var n = Math.floor(v / 7) + 2, step = Math.floor((v * 8 + n * 3 + 5) / (n * 4 - 4)) * 2, r = [6];
    for (var i = n - 1, pos = v * 4 + 10; i >= 1; i--, pos -= step) r[i] = pos;
    return r;
  }

  var MASKS = [
    function (x, y) { return (x + y) % 2; },
    function (x, y) { return y % 2; },
    function (x) { return x % 3; },
    function (x, y) { return (x + y) % 3; },
    function (x, y) { return (Math.floor(x / 3) + Math.floor(y / 2)) % 2; },
    function (x, y) { return x * y % 2 + x * y % 3; },
    function (x, y) { return (x * y % 2 + x * y % 3) % 2; },
    function (x, y) { return ((x + y) % 2 + x * y % 3) % 2; }
  ];

  function penalty(m) {
    var size = m.length, result = 0, dark = 0, x, y;
    function line(get) {
      var s = '', run = 1;
      for (var i = 0; i < size; i++) {
        s += get(i) ? '1' : '0';
        if (i && s[i] === s[i - 1]) { run++; if (run === 5) result += 3; else if (run > 5) result++; } else run = 1;
      }
      for (i = 0; i + 11 <= size; i++) {
        var p = s.substr(i, 11);
        if (p === '10111010000' || p === '00001011101') result += 40;
      }
    }
    for (y = 0; y < size; y++) line(function (i) { return m[y][i]; });
    for (x = 0; x < size; x++) line(function (i) { return m[i][x]; });
    for (y = 0; y < size; y++) for (x = 0; x < size; x++) {
      if (m[y][x]) dark++;
      if (x + 1 < size && y + 1 < size && m[y][x] === m[y][x + 1] && m[y][x] === m[y + 1][x] && m[y][x] === m[y + 1][x + 1]) result += 3;
    }
    var total = size * size;
    return result + Math.max(0, Math.ceil(Math.abs(dark * 20 - total * 10) / total) - 1) * 10;
  }

  function build(v, words) {
    var size = v * 4 + 17, m = [], fixed = [], i, x, y;
    for (y = 0; y < size; y++) {
      m.push([]); fixed.push([]);
      for (x = 0; x < size; x++) { m[y].push(false); fixed[y].push(false); }
    }
    function set(px, py, dark) { m[py][px] = !!dark; fixed[py][px] = true; }
    for (i = 0; i < size; i++) { set(6, i, i % 2 === 0); set(i, 6, i % 2 === 0); }
    function square(cx, cy, r, isDark) {
      for (var dy = -r; dy <= r; dy++) for (var dx = -r; dx <= r; dx++) {
        var px = cx + dx, py = cy + dy;
        if (px >= 0 && px < size && py >= 0 && py < size) set(px, py, isDark(Math.max(Math.abs(dx), Math.abs(dy))));
      }
    }
    [[3, 3], [size - 4, 3], [3, size - 4]].forEach(function (c) { square(c[0], c[1], 4, function (d) { return d !== 2 && d !== 4; }); });
    var al = alignment(v), last = al.length - 1;
    al.forEach(function (ax, a) {
      al.forEach(function (ay, b) {
        if (a === 0 && b === 0 || a === 0 && b === last || a === last && b === 0) return;
        square(ax, ay, 2, function (d) { return d !== 1; });
      });
    });
    function format(mask) {
      var data = 1 << 3 | mask, rem = data, n;
      for (n = 0; n < 10; n++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
      var bits = (data << 10 | rem) ^ 0x5412;
      function bit(b) { return (bits >>> b) & 1; }
      for (n = 0; n <= 5; n++) set(8, n, bit(n));
      set(8, 7, bit(6)); set(8, 8, bit(7)); set(7, 8, bit(8));
      for (n = 9; n < 15; n++) set(14 - n, 8, bit(n));
      for (n = 0; n < 8; n++) set(size - 1 - n, 8, bit(n));
      for (n = 8; n < 15; n++) set(8, size - 15 + n, bit(n));
      set(8, size - 8, true);
    }
    format(0);
    if (v >= 7) {
      var rem = v;
      for (i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
      var info = v << 12 | rem;
      for (i = 0; i < 18; i++) {
        var a = size - 11 + i % 3, c = Math.floor(i / 3);
        set(a, c, (info >>> i) & 1); set(c, a, (info >>> i) & 1);
      }
    }
    i = 0;
    for (var right = size - 1; right >= 1; right -= 2) {
      if (right === 6) right = 5;
      for (var vert = 0; vert < size; vert++) for (var j = 0; j < 2; j++) {
        x = right - j;
        y = ((right + 1) & 2) === 0 ? size - 1 - vert : vert;
        if (!fixed[y][x] && i < words.length * 8) { m[y][x] = !!((words[i >>> 3] >>> (7 - (i & 7))) & 1); i++; }
      }
    }
    function apply(mask) {
      for (var my = 0; my < size; my++) for (var mx = 0; mx < size; mx++) {
        if (!fixed[my][mx] && MASKS[mask](mx, my) === 0) m[my][mx] = !m[my][mx];
      }
    }
    var best = 0, lowest = Infinity;
    for (var k = 0; k < 8; k++) {
      apply(k); format(k);
      var p = penalty(m);
      if (p < lowest) { best = k; lowest = p; }
      apply(k); // undone
    }
    apply(best); format(best);
    return m;
  }

  /** The code for a text, as rows of true (dark) and false. */
  function encode(text) {
    var bytes = unescape(encodeURIComponent(text)).split('').map(function (c) { return c.charCodeAt(0); });
    for (var v = 1; v <= 40; v++) {
      if (4 + (v <= 9 ? 8 : 16) + bytes.length * 8 <= dataLength(v) * 8) return build(v, codewords(bytes, v));
    }
    throw new Error('Text too long for a QR code');
  }

  CS.qr = {
    encode: encode,
    /** A canvas with the code and its white margin. */
    canvas: function (text) {
      var m = encode(text), scale = 6, n = m.length + 8;
      var c = CS.el('canvas.qr', { width: String(n * scale), height: String(n * scale) }), g = c.getContext('2d');
      g.fillStyle = '#FFFFFF';
      g.fillRect(0, 0, n * scale, n * scale);
      g.fillStyle = '#000000';
      m.forEach(function (row, y) { row.forEach(function (dark, x) { if (dark) g.fillRect((x + 4) * scale, (y + 4) * scale, scale, scale); }); });
      return c;
    }
  };
})();
