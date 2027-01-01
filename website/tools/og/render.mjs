// Renders the favicons and the Open Graph image (public/) from SVG with the preinstalled Chromium.
// Run from website/: node tools/og/render.mjs
import { readFileSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
let chromium;
try { ({ chromium } = require('playwright')); } catch { ({ chromium } = require('@playwright/test')); }

const mark = readFileSync('src/assets/brand/voltnav-mark.svg', 'utf8');
const logo = readFileSync('src/assets/brand/voltnav-logo-dark.svg', 'utf8').replace(/width="\d+" height="\d+"/, 'width="439" height="128"');
const font = readFileSync('public/fonts/roboto-flex-latin.woff2').toString('base64');

const hex = (x, y, s = 1) => `<g transform="translate(${x} ${y}) scale(${s})"><path d="M0 -22 19 -11v22L0 22l-19 -11v-22Z" fill="#22D3FF" stroke="#04101F" stroke-width="3"/><path d="M2.4 -13.2 -7.2 2h6.8l-2 11.6 10-15.8h-6.8z" fill="#04101F"/></g>`;
const og = `<!doctype html><html><head><style>
@font-face{font-family:RF;src:url(data:font/woff2;base64,${font}) format('woff2');font-weight:400 800;font-stretch:75% 100%}
body{margin:0;width:1200px;height:630px;background:#0B1220;font-family:RF;color:#EEF3F9;overflow:hidden;position:relative}
.t{position:absolute;left:84px;top:250px;font-size:76px;font-weight:700;letter-spacing:-0.025em;line-height:1.05;width:640px}
.s{position:absolute;left:84px;top:370px;font-size:26px;color:#A9B7CA;width:560px;line-height:1.4}
.l{position:absolute;left:78px;top:84px}
.f{position:absolute;left:84px;bottom:56px;font-size:20px;color:#8796AC;letter-spacing:.02em}
svg.r{position:absolute;right:0;top:0}
</style></head><body>
<div class="l">${logo.replace('<svg', '<svg style="height:76px;width:auto"')}</div>
<div class="t">À combien j’arrive<span style="color:#22d3ff">&nbsp;?</span></div>
<div class="s">VoltNav estime la batterie à l’arrivée et prévoit vos recharges en chemin.</div>
<div class="f">volt.hexoria.fr</div>
<svg class="r" width="520" height="630" viewBox="0 0 520 630">
  <path d="M120 -10 C 150 90, 300 110, 310 200 S 190 330, 230 420 S 420 520, 400 640" fill="none" stroke="#04101F" stroke-width="16" stroke-linecap="round"/>
  <path d="M120 -10 C 150 90, 300 110, 310 200 S 190 330, 230 420 S 420 520, 400 640" fill="none" stroke="#22D3FF" stroke-width="9" stroke-linecap="round"/>
  ${hex(309, 196)}${hex(232, 424)}
</svg>
</body></html>`;

const browser = await chromium.launch({ executablePath: process.env.CHROMIUM_PATH ?? '/opt/pw-browsers/chromium' });
const shot = async (html, w, h, out) => {
  const p = await browser.newPage({ viewport: { width: w, height: h }, deviceScaleFactor: 1 });
  await p.setContent(html, { waitUntil: 'load' });
  await p.waitForTimeout(150);
  writeFileSync(out, await p.screenshot({ type: 'png', omitBackground: false }));
  await p.close();
};
const icon = (size) => `<!doctype html><html><body style="margin:0;background:transparent">${mark.replace(/width="128" height="128"/, `width="${size}" height="${size}"`)}</body></html>`;
await shot(og, 1200, 630, 'public/og/voltnav-1200x630.png');
for (const [s, f] of [[32, 'favicon-32.png'], [180, 'apple-touch-icon.png'], [192, 'icon-192.png'], [512, 'icon-512.png']]) await shot(icon(s), s, s, `public/${f}`);
await browser.close();
console.log('ok');
