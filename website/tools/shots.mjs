import { chromium } from 'playwright';
const [base, out, ...pages] = process.argv.slice(2);
const b = await chromium.launch(process.env.CHROME ? { executablePath: process.env.CHROME } : {});
for (const [name, w, h] of [['mobile', 390, 844], ['bureau', 1440, 900]]) {
  const ctx = await b.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: 1, reducedMotion: 'reduce' });
  for (const p of pages) {
    const page = await ctx.newPage();
    await page.goto(base + p, { waitUntil: 'networkidle' });
    await page.evaluate(async () => { for (let y = 0; y < document.body.scrollHeight; y += 600) { scrollTo(0, y); await new Promise(r => setTimeout(r, 80)); } scrollTo(0, 0); });
    await page.waitForTimeout(400);
    await page.screenshot({ path: `${out}/${(p === '/' ? 'accueil' : p.slice(1).replace(/\//g, '-'))}-${name}.jpg`, fullPage: true, type: 'jpeg', quality: 70 });
    await page.close();
  }
  await ctx.close();
}
await b.close();
