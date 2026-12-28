// Responsive check of the built site: no horizontal overflow, one h1, no console error, at every width of the brief.
//   CHROME=… node tools/widths.mjs <base-url> <path…>
import { chromium } from 'playwright';
const [base, ...paths] = process.argv.slice(2);
const WIDTHS = [320, 360, 390, 412, 430, 768, 1024, 1440, 1920, 2560, 3440];
const b = await chromium.launch(process.env.CHROME ? { executablePath: process.env.CHROME } : {});
let bad = 0;
for (const p of paths) {
  const row = [];
  for (const w of WIDTHS) {
    const ctx = await b.newContext({ viewport: { width: w, height: w < 700 ? 800 : 1000 }, reducedMotion: 'reduce' });
    const page = await ctx.newPage();
    const errs = [];
    page.on('pageerror', (e) => errs.push(String(e).slice(0, 80)));
    page.on('console', (m) => { if (m.type() === 'error') errs.push(m.text().slice(0, 80)); });
    await page.goto(base + p, { waitUntil: 'networkidle' });
    const r = await page.evaluate(() => {
      const wide = [...document.querySelectorAll('body *')].filter((e) => { const b = e.getBoundingClientRect(); return b.width > 0 && b.right > innerWidth + 1 && getComputedStyle(e).position !== 'fixed' && !e.closest('[popover]'); });
      const tall = [...document.querySelectorAll('h1,h2,h3')].filter((h) => { const cs = getComputedStyle(h); return h.getBoundingClientRect().height > parseFloat(cs.lineHeight) * 2.4 && parseFloat(cs.fontSize) >= 24; }).map((h) => h.textContent.trim().slice(0, 40));
      return { over: document.documentElement.scrollWidth - innerWidth, h1: document.querySelectorAll('h1').length, first: wide[0] ? `${wide[0].tagName}.${wide[0].className}`.slice(0, 50) : '', tall };
    });
    const ok = r.over <= 0 && r.h1 === 1 && errs.length === 0 && r.tall.length === 0;
    if (!ok) { bad++; row.push(`${w}: over=${r.over} h1=${r.h1} ${r.first} tall=${JSON.stringify(r.tall)} ${errs.join(' | ')}`); }
    await ctx.close();
  }
  console.log(row.length ? `FAIL ${p}\n  ${row.join('\n  ')}` : `ok   ${p}`);
}
await b.close();
process.exit(bad ? 1 : 0);
