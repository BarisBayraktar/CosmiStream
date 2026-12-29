/*
 * CosmiStream TV - the cryptography between the TV and CosmiStream on the PC (TvCrypto.java is the other half).
 * Pairing is CPace (draft-irtf-cfrg-cpace, X25519 + SHA-512): both sides turn the PIN into a strong key without
 * sending it. Messages are sealed with ChaCha20-Poly1305 (RFC 8439). TVs back to 2018 have no WebCrypto for local
 * apps and no BigInt, so the primitives are here; field arithmetic follows the public domain TweetNaCl.
 * GPL-3.0-or-later.
 */
(function () {
  function utf8(s) { return new TextEncoder().encode(s); }
  function text(b) { return new TextDecoder('utf-8').decode(b); }

  function random(n) {
    var b = new Uint8Array(n);
    window.crypto.getRandomValues(b); // no fallback: a guessable key is worse than none
    return b;
  }

  function cat() {
    var n = 0, i, o = 0;
    for (i = 0; i < arguments.length; i++) n += arguments[i].length;
    var out = new Uint8Array(n);
    for (i = 0; i < arguments.length; i++) { out.set(arguments[i], o); o += arguments[i].length; }
    return out;
  }

  /** Each part with its length in front (LEB128). */
  function lvCat() {
    var parts = [];
    for (var i = 0; i < arguments.length; i++) {
      var n = arguments[i].length, len = [];
      while (n >= 128) { len.push(n & 127 | 128); n >>>= 7; }
      len.push(n);
      parts.push(new Uint8Array(len), arguments[i]);
    }
    return cat.apply(null, parts);
  }

  function equal(a, b) {
    if (a.length !== b.length) return false;
    var d = 0;
    for (var i = 0; i < a.length; i++) d |= a[i] ^ b[i];
    return d === 0;
  }

  // ---- SHA-512 / HMAC -----------------------------------------------------------------------------------------

  // Round constants: the fractions of the cube roots of the first 80 primes, as [high, low] pairs.
  var K512 = (
    '428a2f98d728ae227137449123ef65cdb5c0fbcfec4d3b2fe9b5dba58189dbbc3956c25bf348b53859f111f1b605d019923f82a4af194f9b' +
    'ab1c5ed5da6d8118d807aa98a303024212835b0145706fbe243185be4ee4b28c550c7dc3d5ffb4e272be5d74f27b896f80deb1fe3b1696b1' +
    '9bdc06a725c71235c19bf174cf692694e49b69c19ef14ad2efbe4786384f25e30fc19dc68b8cd5b5240ca1cc77ac9c652de92c6f592b0275' +
    '4a7484aa6ea6e4835cb0a9dcbd41fbd476f988da831153b5983e5152ee66dfaba831c66d2db43210b00327c898fb213fbf597fc7beef0ee4' +
    'c6e00bf33da88fc2d5a79147930aa72506ca6351e003826f142929670a0e6e7027b70a8546d22ffc2e1b21385c26c9264d2c6dfc5ac42aed' +
    '53380d139d95b3df650a73548baf63de766a0abb3c77b2a881c2c92e47edaee692722c851482353ba2bfe8a14cf10364a81a664bbc423001' +
    'c24b8b70d0f89791c76c51a30654be30d192e819d6ef5218d69906245565a910f40e35855771202a106aa07032bbd1b819a4c116b8d2d0c8' +
    '1e376c085141ab532748774cdf8eeb9934b0bcb5e19b48a8391c0cb3c5c95a634ed8aa4ae3418acb5b9cca4f7763e373682e6ff3d6b2b8a3' +
    '748f82ee5defb2fc78a5636f43172f6084c87814a1f0ab728cc702081a6439ec90befffa23631e28a4506cebde82bde9bef9a3f7b2c67915' +
    'c67178f2e372532bca273eceea26619cd186b8c721c0c207eada7dd6cde0eb1ef57d4f7fee6ed17806f067aa72176fba0a637dc5a2c898a6' +
    '113f9804bef90dae1b710b35131c471b28db77f523047d8432caab7b40c724933c9ebe0a15c9bebc431d67c49c100d4c4cc5d4becb3e42b6' +
    '597f299cfc657e2a5fcb6fab3ad6faec6c44198c4a475817').match(/.{8}/g).map(function (h) { return parseInt(h, 16) | 0; });

  function sha512(msg) {
    var H = [0x6a09e667, 0xf3bcc908, 0xbb67ae85, 0x84caa73b, 0x3c6ef372, 0xfe94f82b, 0xa54ff53a, 0x5f1d36f1,
      0x510e527f, 0xade682d1, 0x9b05688c, 0x2b3e6c1f, 0x1f83d9ab, 0xfb41bd6b, 0x5be0cd19, 0x137e2179];
    var n = msg.length, total = (n + 17 + 127) >> 7 << 7;
    var m = new Uint8Array(total);
    m.set(msg);
    m[n] = 0x80;
    var view = new DataView(m.buffer);
    view.setUint32(total - 8, Math.floor(n / 0x20000000));
    view.setUint32(total - 4, n << 3);
    var W = new Int32Array(160), s = new Int32Array(16), i, j;
    for (var off = 0; off < total; off += 128) {
      for (i = 0; i < 32; i++) W[i] = view.getInt32(off + i * 4);
      for (i = 32; i < 160; i += 2) {
        var ah = W[i - 30], al = W[i - 29], bh = W[i - 4], bl = W[i - 3];
        var s0h = (ah >>> 1 | al << 31) ^ (ah >>> 8 | al << 24) ^ (ah >>> 7);
        var s0l = (al >>> 1 | ah << 31) ^ (al >>> 8 | ah << 24) ^ (al >>> 7 | ah << 25);
        var s1h = (bh >>> 19 | bl << 13) ^ (bl >>> 29 | bh << 3) ^ (bh >>> 6);
        var s1l = (bl >>> 19 | bh << 13) ^ (bh >>> 29 | bl << 3) ^ (bl >>> 6 | bh << 26);
        var lo = (s0l >>> 0) + (s1l >>> 0) + (W[i - 13] >>> 0) + (W[i - 31] >>> 0);
        W[i] = s0h + s1h + W[i - 14] + W[i - 32] + Math.floor(lo / 4294967296);
        W[i + 1] = lo;
      }
      for (i = 0; i < 16; i++) s[i] = H[i];
      for (i = 0; i < 160; i += 2) {
        var eh = s[8], el = s[9], xh = s[0], xl = s[1];
        var S1h = (eh >>> 14 | el << 18) ^ (eh >>> 18 | el << 14) ^ (el >>> 9 | eh << 23);
        var S1l = (el >>> 14 | eh << 18) ^ (el >>> 18 | eh << 14) ^ (eh >>> 9 | el << 23);
        var t1l = (s[15] >>> 0) + (S1l >>> 0) + ((el & s[11] ^ ~el & s[13]) >>> 0) + (K512[i + 1] >>> 0) + (W[i + 1] >>> 0);
        var t1h = s[14] + S1h + (eh & s[10] ^ ~eh & s[12]) + K512[i] + W[i] + Math.floor(t1l / 4294967296) | 0;
        t1l = t1l >>> 0;
        var S0h = (xh >>> 28 | xl << 4) ^ (xl >>> 2 | xh << 30) ^ (xl >>> 7 | xh << 25);
        var S0l = (xl >>> 28 | xh << 4) ^ (xh >>> 2 | xl << 30) ^ (xh >>> 7 | xl << 25);
        var t2l = (S0l >>> 0) + ((xl & s[3] ^ xl & s[5] ^ s[3] & s[5]) >>> 0);
        var t2h = S0h + (xh & s[2] ^ xh & s[4] ^ s[2] & s[4]) + Math.floor(t2l / 4294967296) | 0;
        t2l = t2l >>> 0;
        var dl = (s[7] >>> 0) + t1l, al2 = t1l + t2l;
        var dh = s[6] + t1h + Math.floor(dl / 4294967296);
        for (j = 15; j > 1; j--) s[j] = s[j - 2];
        s[8] = dh; s[9] = dl;
        s[0] = t1h + t2h + Math.floor(al2 / 4294967296); s[1] = al2;
      }
      for (i = 0; i < 16; i += 2) {
        var sum = (H[i + 1] >>> 0) + (s[i + 1] >>> 0);
        H[i] = H[i] + s[i] + Math.floor(sum / 4294967296) | 0;
        H[i + 1] = sum | 0;
      }
    }
    var out = new Uint8Array(64), ov = new DataView(out.buffer);
    for (i = 0; i < 16; i++) ov.setInt32(i * 4, H[i]);
    return out;
  }

  function hmac(key, data) {
    if (key.length > 128) key = sha512(key);
    var a = new Uint8Array(128).fill(0x36), b = new Uint8Array(128).fill(0x5c);
    for (var i = 0; i < key.length; i++) { a[i] ^= key[i]; b[i] ^= key[i]; }
    return sha512(cat(b, sha512(cat(a, data))));
  }

  // ---- X25519 (field elements: 16 limbs of 16 bits, as in TweetNaCl) ----------------------------------------------

  function gf(small) { var r = new Float64Array(16); if (small) { r[0] = small & 0xffff; r[1] = Math.floor(small / 65536); } return r; }
  function carry(o) {
    var c = 1;
    for (var i = 0; i < 16; i++) { var v = o[i] + c + 65535; c = Math.floor(v / 65536); o[i] = v - c * 65536; }
    o[0] += c - 1 + 37 * (c - 1);
  }
  function add(a, b) { var o = gf(); for (var i = 0; i < 16; i++) o[i] = a[i] + b[i]; return o; }
  function sub(a, b) { var o = gf(); for (var i = 0; i < 16; i++) o[i] = a[i] - b[i]; return o; }
  function mul(a, b) {
    var t = new Float64Array(31), o = gf(), i, j;
    for (i = 0; i < 16; i++) for (j = 0; j < 16; j++) t[i + j] += a[i] * b[j];
    for (i = 0; i < 15; i++) t[i] += 38 * t[i + 16];
    for (i = 0; i < 16; i++) o[i] = t[i];
    carry(o); carry(o);
    return o;
  }
  function swap(p, q, bit) {
    for (var i = 0; i < 16; i++) { var t = bit * (p[i] - q[i]); p[i] -= t; q[i] += t; }
  }
  function unpack(b) {
    var o = gf();
    for (var i = 0; i < 16; i++) o[i] = b[2 * i] + b[2 * i + 1] * 256;
    o[15] = o[15] % 32768;
    return o;
  }
  function pack(n) {
    var t = Float64Array.from(n), m = gf(), out = new Uint8Array(32), i;
    carry(t); carry(t); carry(t);
    for (var j = 0; j < 2; j++) {
      m[0] = t[0] - 0xffed;
      for (i = 1; i < 15; i++) {
        m[i] = t[i] - 0xffff - (m[i - 1] < 0 ? 1 : 0);
        if (m[i - 1] < 0) m[i - 1] += 65536;
      }
      m[15] = t[15] - 0x7fff - (m[14] < 0 ? 1 : 0);
      if (m[14] < 0) m[14] += 65536;
      swap(t, m, m[15] < 0 ? 0 : 1);
    }
    for (i = 0; i < 16; i++) { out[2 * i] = t[i] & 0xff; out[2 * i + 1] = t[i] >> 8; }
    return out;
  }
  /** a^(p-2) for the inverse; a^((p-1)/2) tells whether a is a square. */
  function pow(a, clearBits, top) {
    var c = gf(1);
    for (var i = top; i >= 0; i--) { c = mul(c, c); if (clearBits.indexOf(i) < 0) c = mul(c, a); }
    return c;
  }
  function inverse(a) { return pow(a, [2, 4], 254); }

  function x25519(scalar, point) {
    var z = Uint8Array.from(scalar), x = unpack(point);
    z[0] &= 248;
    z[31] = z[31] & 127 | 64;
    var a = gf(1), b = Float64Array.from(x), c = gf(), d = gf(1), a24 = gf(121665);
    for (var i = 254; i >= 0; i--) {
      var bit = z[i >> 3] >> (i & 7) & 1;
      swap(a, b, bit); swap(c, d, bit);
      var e = add(a, c), aa = sub(a, c), cc = add(b, d), bb = sub(b, d);
      var dd = mul(e, e), f = mul(aa, aa);
      var da = mul(bb, e), cb = mul(cc, aa);
      var s = add(da, cb), t = sub(da, cb);
      var diff = sub(dd, f);
      b = mul(s, s);
      d = mul(mul(t, t), x);
      a = mul(dd, f);
      c = mul(diff, add(mul(diff, a24), dd));
      swap(a, b, bit); swap(c, d, bit);
    }
    var out = pack(mul(a, inverse(c)));
    if (equal(out, new Uint8Array(32))) throw new Error('bad point');
    return out;
  }

  // ---- CPace ----------------------------------------------------------------------------------------------------

  var DSI = 'CPace255';

  /** The base point both sides derive from the PIN (Elligator 2). */
  function generator(pin, context, sid) {
    var dsi = utf8(DSI);
    var pad = Math.max(0, 128 - lvCat(pin).length - lvCat(dsi).length - 1);
    var r = unpack(sha512(lvCat(dsi, pin, new Uint8Array(pad), context, sid)).subarray(0, 32));
    var A = gf(486662), one = gf(1), rr = mul(r, r);
    var v = mul(sub(gf(), A), inverse(add(one, add(rr, rr))));
    var rhs = add(mul(mul(v, v), add(v, A)), v);
    var e = pack(pow(rhs, [0, 3], 253)); // (p-1)/2 = 2^254 - 10
    var square = equal(e, pack(one)) || equal(e, new Uint8Array(32));
    return pack(square ? v : sub(sub(gf(), v), A));
  }

  function sharedKey(sid, k, ya, ada, yb, adb) {
    return sha512(cat(lvCat(utf8(DSI + '_ISK'), sid, k), lvCat(ya, ada), lvCat(yb, adb)));
  }

  // ---- ChaCha20-Poly1305 (RFC 8439) --------------------------------------------------------------------------------

  function words(b) { var v = new DataView(b.buffer, b.byteOffset, b.length), o = []; for (var i = 0; i < b.length; i += 4) o.push(v.getInt32(i, true)); return o; }

  function chacha(key, nonce, counter, data) {
    var st = new Int32Array([0x61707865, 0x3320646e, 0x79622d32, 0x6b206574].concat(words(key), [counter], words(nonce)));
    var x = new Int32Array(16), block = new Uint8Array(64), bv = new DataView(block.buffer), out = new Uint8Array(data.length);
    function q(a, b, c, d) {
      var t;
      x[a] += x[b]; t = x[d] ^ x[a]; x[d] = t << 16 | t >>> 16;
      x[c] += x[d]; t = x[b] ^ x[c]; x[b] = t << 12 | t >>> 20;
      x[a] += x[b]; t = x[d] ^ x[a]; x[d] = t << 8 | t >>> 24;
      x[c] += x[d]; t = x[b] ^ x[c]; x[b] = t << 7 | t >>> 25;
    }
    for (var off = 0; off < data.length; off += 64) {
      x.set(st);
      for (var i = 0; i < 10; i++) {
        q(0, 4, 8, 12); q(1, 5, 9, 13); q(2, 6, 10, 14); q(3, 7, 11, 15);
        q(0, 5, 10, 15); q(1, 6, 11, 12); q(2, 7, 8, 13); q(3, 4, 9, 14);
      }
      for (i = 0; i < 16; i++) bv.setInt32(i * 4, x[i] + st[i], true);
      for (i = 0; i < 64 && off + i < data.length; i++) out[off + i] = data[off + i] ^ block[i];
      st[12]++;
    }
    return out;
  }

  /** Poly1305 with ten 13-bit limbs, so products stay exact in doubles. */
  function poly1305(key, msg) {
    var r = new Float64Array(10), r5 = new Float64Array(10), h = new Float64Array(10), t = new Float64Array(10), m = new Float64Array(10);
    var pad = key.subarray(16, 32), block = new Uint8Array(16), i, j, c;
    function limbs(o, b, p, top) { // 16 bytes and a top bit, little-endian
      var w0 = b[p] | b[p + 1] << 8, w1 = b[p + 2] | b[p + 3] << 8, w2 = b[p + 4] | b[p + 5] << 8, w3 = b[p + 6] | b[p + 7] << 8;
      var w4 = b[p + 8] | b[p + 9] << 8, w5 = b[p + 10] | b[p + 11] << 8, w6 = b[p + 12] | b[p + 13] << 8, w7 = b[p + 14] | b[p + 15] << 8;
      o[0] = w0 & 8191;
      o[1] = (w0 >>> 13 | w1 << 3) & 8191;
      o[2] = (w1 >>> 10 | w2 << 6) & 8191;
      o[3] = (w2 >>> 7 | w3 << 9) & 8191;
      o[4] = (w3 >>> 4 | w4 << 12) & 8191;
      o[5] = w4 >>> 1 & 8191;
      o[6] = (w4 >>> 14 | w5 << 2) & 8191;
      o[7] = (w5 >>> 11 | w6 << 5) & 8191;
      o[8] = (w6 >>> 8 | w7 << 8) & 8191;
      o[9] = w7 >>> 5 | top << 11;
    }
    var rb = Uint8Array.from(key.subarray(0, 16));
    rb[3] &= 15; rb[7] &= 15; rb[11] &= 15; rb[15] &= 15;
    rb[4] &= 252; rb[8] &= 252; rb[12] &= 252;
    limbs(r, rb, 0, 0);
    for (i = 0; i < 10; i++) r5[i] = 5 * r[i];
    for (var off = 0; off < msg.length; off += 16) {
      if (msg.length - off >= 16) limbs(m, msg, off, 1);
      else {
        block.set(msg.subarray(off));
        block[msg.length - off] = 1;
        limbs(m, block, 0, 0);
      }
      for (i = 0; i < 10; i++) h[i] += m[i];
      for (i = 0; i < 10; i++) {
        var sum = 0;
        for (j = 0; j <= i; j++) sum += h[j] * r[i - j];
        for (; j < 10; j++) sum += h[j] * r5[i + 10 - j];
        t[i] = sum;
      }
      for (c = 0, i = 0; i < 10; i++) { t[i] += c; c = Math.floor(t[i] / 8192); h[i] = t[i] - c * 8192; }
      h[0] += c * 5;
      c = Math.floor(h[0] / 8192); h[0] -= c * 8192; h[1] += c;
    }
    for (j = 0; j < 3; j++) { for (c = 0, i = 0; i < 10; i++) { h[i] += c; c = Math.floor(h[i] / 8192); h[i] %= 8192; } h[0] += c * 5; }
    // h - p when h >= p
    var g = [];
    for (c = 5, i = 0; i < 10; i++) { var v = h[i] + c; c = Math.floor(v / 8192); g.push(v % 8192); }
    if (c > 0) h = g;
    var tag = new Uint8Array(16), acc2 = 0, bits2 = 0, k2 = 0, cy = 0;
    for (i = 0; i < 16; i++) {
      while (bits2 < 8 && k2 < 10) { acc2 += h[k2++] * Math.pow(2, bits2); bits2 += 13; }
      cy += acc2 % 256 + pad[i];
      acc2 = Math.floor(acc2 / 256); bits2 -= 8;
      tag[i] = cy & 255; cy = cy >> 8;
    }
    return tag;
  }

  function aeadTag(key, nonce, about, sealed) {
    var polyKey = chacha(key, nonce, 0, new Uint8Array(32));
    var pad = function (n) { return new Uint8Array((16 - n % 16) % 16); };
    var len = new Uint8Array(16), v = new DataView(len.buffer);
    v.setUint32(0, about.length, true);
    v.setUint32(8, sealed.length, true);
    return poly1305(polyKey, cat(about, pad(about.length), sealed, pad(sealed.length), len));
  }

  function once(key, use, salt) {
    var k = hmac(key, lvCat(utf8(use), salt));
    return { key: k.slice(0, 32), nonce: k.slice(32, 44) };
  }

  function seal(key, use, salt, about, plain) {
    var o = once(key, use, salt), c = chacha(o.key, o.nonce, 1, plain);
    return cat(c, aeadTag(o.key, o.nonce, about, c));
  }

  /** Throws when the message was not made with this key, or was changed. */
  function open(key, use, salt, about, sealed) {
    if (sealed.length < 16) throw new Error('message too short');
    var o = once(key, use, salt), c = sealed.subarray(0, sealed.length - 16);
    if (!equal(aeadTag(o.key, o.nonce, about, c), sealed.subarray(sealed.length - 16))) throw new Error('message not authentic');
    return chacha(o.key, o.nonce, 1, c);
  }

  // ---- base64 -------------------------------------------------------------------------------------------------------

  function toBase64(b) {
    var s = '';
    for (var i = 0; i < b.length; i += 8192) s += String.fromCharCode.apply(null, b.subarray(i, i + 8192));
    return window.btoa(s);
  }
  function fromBase64(s) {
    var raw = window.atob(s), b = new Uint8Array(raw.length);
    for (var i = 0; i < raw.length; i++) b[i] = raw.charCodeAt(i);
    return b;
  }

  CS.crypto = {
    utf8: utf8, text: text, random: random, cat: cat, lvCat: lvCat, equal: equal, sha512: sha512, hmac: hmac,
    x25519: x25519, generator: generator, sharedKey: sharedKey, chacha: chacha, poly1305: poly1305,
    seal: seal, open: open, toBase64: toBase64, fromBase64: fromBase64
  };
})();
