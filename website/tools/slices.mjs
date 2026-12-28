// Cuts a full-page screenshot into screen-high slices laid side by side, to look at a long page in a few images.
//   node tools/slices.mjs <full.jpg> <out-prefix> <sliceHeight> <perSheet>
import sharp from 'sharp';
const [src, out, hs = '900', per = '4'] = process.argv.slice(2);
const h = +hs, n = +per;
const { width, height } = await sharp(src).metadata();
const count = Math.ceil(height / h);
for (let s = 0; s * n < count; s++) {
  const parts = [];
  for (let i = s * n; i < Math.min(count, (s + 1) * n); i++) {
    const hh = Math.min(h, height - i * h);
    parts.push({ input: await sharp(src).extract({ left: 0, top: i * h, width, height: hh }).toBuffer(), left: (i - s * n) * (width + 12), top: 0 });
  }
  await sharp({ create: { width: parts.length * (width + 12), height: h, channels: 3, background: '#ff00aa' } }).composite(parts).jpeg({ quality: 72 }).toFile(`${out}-${s}.jpg`);
}
console.log(count, 'slices', width, height);
