// Contact sheet of images, for looking at many captures at once: node tools/sheet.mjs out.jpg tile cols files...
import sharp from 'sharp';
const [out, t, c, ...files] = process.argv.slice(2);
const T = +t, C = +c, comps = [];
for (const [i, f] of files.entries()) comps.push({ input: await sharp(f).resize(T, T, { fit: 'inside' }).toBuffer(), left: (i % C) * T, top: Math.floor(i / C) * T });
await sharp({ create: { width: T * C, height: T * Math.ceil(files.length / C), channels: 3, background: '#333' } }).composite(comps).jpeg({ quality: 82 }).toFile(out);
files.forEach((f, i) => console.log(i, f));
