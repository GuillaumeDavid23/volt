/** QR code of a short text (62 bytes at most): always version 4, level M, mask 0. Enough for an invitation link, and
 *  no third-party code nor outside service ever sees the invitation. Returns 33 rows of booleans. */
export function qr(text) {
  const bytes = [...new TextEncoder().encode(text)];
  if (bytes.length > 62) throw new Error('too long');
  const bits = [];
  const put = (v, n) => { for (let i = n - 1; i >= 0; i--) bits.push((v >> i) & 1); };
  put(4, 4);
  put(bytes.length, 8);
  bytes.forEach((b) => put(b, 8));
  put(0, Math.min(4, 512 - bits.length));
  while (bits.length % 8) bits.push(0);
  const data = [];
  for (let i = 0; i < bits.length; i += 8) data.push(parseInt(bits.slice(i, i + 8).join(''), 2));
  for (let pad = 0xec; data.length < 64; pad ^= 0xec ^ 0x11) data.push(pad);

  // Reed-Solomon over GF(256), 18 correction bytes for each of the two blocks of 32.
  const exp = [], log = [];
  for (let i = 0, x = 1; i < 255; i++) { exp[i] = x; log[x] = i; x = (x << 1) ^ (x & 128 ? 0x11d : 0); }
  const mul = (a, b) => (a && b ? exp[(log[a] + log[b]) % 255] : 0);
  let gen = [1];
  for (let i = 0; i < 18; i++) {
    const next = [...gen, 0];
    gen.forEach((g, k) => { next[k + 1] ^= mul(g, exp[i]); });
    gen = next;
  }
  const check = (block) => {
    const r = [...block, ...Array(18).fill(0)];
    for (let i = 0; i < 32; i++) { const f = r[i]; gen.forEach((g, k) => { r[i + k] ^= mul(g, f); }); }
    return r.slice(32);
  };
  const a = data.slice(0, 32), b = data.slice(32), ca = check(a), cb = check(b), all = [];
  for (let i = 0; i < 32; i++) all.push(a[i], b[i]);
  for (let i = 0; i < 18; i++) all.push(ca[i], cb[i]);

  const n = 33, m = Array.from({ length: n }, () => Array(n).fill(null));
  const square = (r, c, size, at) => {
    for (let y = 0; y < size; y++) for (let x = 0; x < size; x++) if (m[r + y]?.[c + x] !== undefined) m[r + y][c + x] = at(y, x);
  };
  for (const [r, c] of [[0, 0], [0, n - 7], [n - 7, 0]]) {
    square(r - 1, c - 1, 9, (y, x) => {
      const d = Math.max(Math.abs(y - 4), Math.abs(x - 4));
      return d === 3 || d <= 1;
    });
  }
  square(24, 24, 5, (y, x) => Math.max(Math.abs(y - 2), Math.abs(x - 2)) !== 1);
  for (let i = 8; i < n - 8; i++) m[6][i] = m[i][6] = i % 2 === 0;
  const format = 0b101010000010010, bit = (i) => ((format >> i) & 1) === 1;
  for (let i = 0; i < 15; i++) {
    m[i < 6 ? i : i < 8 ? i + 1 : n - 15 + i][8] = bit(i);
    m[8][i < 8 ? n - 1 - i : i < 9 ? 7 : 14 - i] = bit(i);
  }
  m[n - 8][8] = true;

  let k = 0;
  for (let right = n - 1, up = true; right > 0; right -= 2, up = !up) {
    if (right === 6) right = 5;
    for (let i = 0; i < n; i++) {
      const y = up ? n - 1 - i : i;
      for (const x of [right, right - 1]) {
        if (m[y][x] !== null) continue;
        const on = k < 800 && (all[k >> 3] >> (7 - (k & 7))) & 1;
        m[y][x] = Boolean(on) !== ((x + y) % 2 === 0);
        k++;
      }
    }
  }
  return m;
}
